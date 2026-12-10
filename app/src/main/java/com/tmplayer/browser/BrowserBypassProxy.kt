package com.tmplayer.browser

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

/**
 * Local DoH (DNS-over-HTTPS) + TLS ClientHello Fragmentation HTTP/CONNECT Proxy (127.0.0.1).
 * Giúp WebView, ExoPlayer và BrowserDownloader truy cập trực tiếp các website bị nhà mạng chặn DNS/SNI
 * (như missav.ws...) mà không cần bật app VPN ngoài.
 */
object BrowserBypassProxy {

    private const val DNS_CACHE_TTL_MS = 10 * 60 * 1000L

    private data class CachedDns(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val dnsCache = ConcurrentHashMap<String, CachedDns>()
    private val workerPool = Executors.newCachedThreadPool()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { runnable ->
        if (Looper.myLooper() == Looper.getMainLooper()) runnable.run() else mainHandler.post(runnable)
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var localPort: Int = -1

    @Volatile
    private var enabled: Boolean = false

    fun isRunning(): Boolean = enabled && localPort > 0

    fun javaProxy(): Proxy? {
        val p = localPort
        return if (enabled && p > 0) Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", p)) else null
    }

    @SuppressLint("RequiresFeature")
    @Synchronized
    fun syncWebViewProxy(enable: Boolean) {
        enabled = enable
        if (enable) {
            ensureStarted()
            mainExecutor.execute {
                val p = localPort
                if (p > 0 && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                    runCatching {
                        val cfg = ProxyConfig.Builder()
                            .addProxyRule("127.0.0.1:$p")
                            .addBypassRule("127.0.0.1")
                            .addBypassRule("localhost")
                            .addBypassRule("<local>")
                            .build()
                        ProxyController.getInstance().setProxyOverride(cfg, mainExecutor) {}
                    }
                }
            }
        } else {
            mainExecutor.execute {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                    runCatching {
                        ProxyController.getInstance().clearProxyOverride(mainExecutor) {}
                    }
                }
            }
        }
    }

    @Synchronized
    private fun ensureStarted() {
        val existing = serverSocket
        if (existing != null && !existing.isClosed && localPort > 0) return
        runCatching {
            val srv = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            serverSocket = srv
            localPort = srv.localPort
            val acceptThread = Thread {
                while (!srv.isClosed) {
                    try {
                        val client = srv.accept()
                        workerPool.execute { handleClient(client) }
                    } catch (_: Throwable) {
                        if (srv.isClosed) break
                    }
                }
            }.apply {
                isDaemon = true
                name = "TMPlayerBypassProxyAccept"
            }
            acceptThread.start()
        }
    }

    private fun handleClient(client: Socket) {
        var upstream: Socket? = null
        try {
            client.soTimeout = 30_000
            client.tcpNoDelay = true
            val clientIn = BufferedInputStream(client.getInputStream(), 16_384)
            val clientOut = client.getOutputStream()

            val headerBytes = readHttpHeaderBlock(clientIn) ?: return
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull()?.trim().orEmpty()
            val parts = requestLine.split(' ', limit = 3)
            if (parts.size < 2) return

            val method = parts[0].uppercase()
            val target = parts[1]

            if (method == "CONNECT") {
                val hostPort = target.substringBefore('/').trim()
                val host = hostPort.substringBeforeLast(':')
                val port = hostPort.substringAfterLast(':', "443").toIntOrNull() ?: 443
                upstream = connectWithDoH(host, port)
                if (upstream == null) {
                    clientOut.write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    clientOut.flush()
                    return
                }
                clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.US_ASCII))
                clientOut.flush()

                upstream.soTimeout = 60_000
                client.soTimeout = 60_000
                relayBiDirectional(client, upstream, clientIn, clientOut, upstream.getInputStream(), upstream.getOutputStream(), fragmentTls = (port == 443))
            } else {
                // Plain HTTP request: http://host[:port]/path
                val parsed = runCatching { URL(target) }.getOrNull() ?: return
                val host = parsed.host ?: return
                val port = if (parsed.port > 0) parsed.port else 80
                val pathAndQuery = buildString {
                    append(parsed.path.takeIf { !it.isNullOrEmpty() } ?: "/")
                    if (!parsed.query.isNullOrEmpty()) append("?").append(parsed.query)
                }

                upstream = connectWithDoH(host, port) ?: return
                val upOut = upstream.getOutputStream()
                val version = parts.getOrNull(2)?.ifBlank { "HTTP/1.1" } ?: "HTTP/1.1"
                val rewrittenHeaders = buildString {
                    append("$method $pathAndQuery $version\r\n")
                    for (i in 1 until lines.size) {
                        val ln = lines[i]
                        if (ln.isEmpty()) break
                        if (ln.startsWith("Proxy-Connection:", ignoreCase = true) ||
                            ln.startsWith("Proxy-Authenticate:", ignoreCase = true)
                        ) continue
                        append(ln).append("\r\n")
                    }
                    append("\r\n")
                }
                upOut.write(rewrittenHeaders.toByteArray(Charsets.ISO_8859_1))
                upOut.flush()

                upstream.soTimeout = 60_000
                client.soTimeout = 60_000
                relayBiDirectional(client, upstream, clientIn, clientOut, upstream.getInputStream(), upOut, fragmentTls = false)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private fun readHttpHeaderBlock(input: InputStream): ByteArray? {
        val baos = ByteArrayOutputStream(1024)
        var state = 0 // looking for \r\n\r\n
        var count = 0
        while (count < 65_536) {
            val b = input.read()
            if (b < 0) return if (baos.size() > 0) baos.toByteArray() else null
            baos.write(b)
            count++
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return baos.toByteArray() else if (b == '\r'.code) 1 else 0
                else -> 0
            }
        }
        return null
    }

    private fun relayBiDirectional(
        client: Socket,
        upstream: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        upIn: InputStream,
        upOut: OutputStream,
        fragmentTls: Boolean
    ) {
        val t = workerPool.submit {
            try {
                val buf = ByteArray(32_768)
                while (true) {
                    val n = upIn.read(buf)
                    if (n <= 0) break
                    clientOut.write(buf, 0, n)
                    clientOut.flush()
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { clientOut.flush() }
                runCatching { client.shutdownOutput() }
                runCatching { upstream.shutdownInput() }
            }
        }
        try {
            val buf = ByteArray(32_768)
            var isFirstChunk = true
            while (true) {
                val n = clientIn.read(buf)
                if (n <= 0) break
                if (isFirstChunk) {
                    isFirstChunk = false
                    if (fragmentTls && n > 6 && (buf[0].toInt() and 0xFF) == 0x16) {
                        // Split TLS ClientHello across TCP segments to defeat ISP SNI DPI RST
                        val split1 = 2
                        upOut.write(buf, 0, split1)
                        upOut.flush()
                        runCatching { Thread.sleep(2) }
                        if (n > 28) {
                            val split2 = (split1 + (n - split1) / 3).coerceAtMost(24)
                            upOut.write(buf, split1, split2 - split1)
                            upOut.flush()
                            runCatching { Thread.sleep(1) }
                            upOut.write(buf, split2, n - split2)
                        } else {
                            upOut.write(buf, split1, n - split1)
                        }
                        upOut.flush()
                        continue
                    }
                }
                upOut.write(buf, 0, n)
                upOut.flush()
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { upstream.shutdownOutput() }
            runCatching { client.close() }
            runCatching { upstream.close() }
            runCatching { t.get() }
        }
    }

    private fun connectWithDoH(host: String, port: Int): Socket? {
        val addrs = resolveViaDoH(host)
        for (addr in addrs) {
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(addr, port), 8_000)
                return s
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun resolveViaDoH(host: String): List<InetAddress> {
        val clean = host.trim().lowercase()
        if (clean.isBlank()) return emptyList()

        // Numeric IP or local host -> direct without DoH
        if (isIpLiteral(clean) || !clean.contains('.') || clean.endsWith(".local")) {
            return runCatching { InetAddress.getAllByName(clean).toList() }.getOrDefault(emptyList())
        }

        val now = System.currentTimeMillis()
        val cached = dnsCache[clean]
        if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
            return cached.addresses
        }

        // Direct DoH endpoints by IPv4 (completely immune to ISP DNS poisoning)
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val dohEndpoints = listOf(
            "https://1.1.1.1/dns-query?name=$encoded&type=A",
            "https://1.0.0.1/dns-query?name=$encoded&type=A",
            "https://8.8.8.8/resolve?name=$encoded&type=A"
        )
        for (ep in dohEndpoints) {
            val ips = queryDoHJson(ep)
            if (ips.isNotEmpty()) {
                dnsCache[clean] = CachedDns(ips, now + DNS_CACHE_TTL_MS)
                return ips
            }
        }

        // Last resort fallback to system DNS
        val sys = runCatching { InetAddress.getAllByName(clean).toList() }.getOrDefault(emptyList())
        if (sys.isNotEmpty()) {
            dnsCache[clean] = CachedDns(sys, now + 60_000L)
        }
        return sys
    }

    private fun queryDoHJson(endpoint: String): List<InetAddress> {
        return runCatching {
            val conn = (URL(endpoint).openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
                connectTimeout = 3_500
                readTimeout = 4_000
                setRequestProperty("Accept", "application/dns-json")
                setRequestProperty("User-Agent", "TMPlayer-DoH/1.0")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return emptyList()
            }
            val json = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val obj = JSONObject(json)
            val ans = obj.optJSONArray("Answer") ?: return emptyList()
            val result = ArrayList<InetAddress>(ans.length())
            for (i in 0 until ans.length()) {
                val item = ans.optJSONObject(i) ?: continue
                val type = item.optInt("type", -1)
                val data = item.optString("data", "").trim()
                if (type == 1 && isIpv4Literal(data)) {
                    runCatching { InetAddress.getByName(data) }.getOrNull()?.let { result.add(it) }
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun isIpLiteral(s: String): Boolean = isIpv4Literal(s) || s.contains(':')

    private fun isIpv4Literal(s: String): Boolean {
        val parts = s.split('.')
        if (parts.size != 4) return false
        return parts.all { p ->
            val n = p.toIntOrNull()
            n != null && n in 0..255
        }
    }
}
