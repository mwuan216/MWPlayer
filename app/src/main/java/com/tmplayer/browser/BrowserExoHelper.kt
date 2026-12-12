package com.tmplayer.browser

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.webkit.WebView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.tmplayer.movie.DisguisedTsDataSource
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import org.json.JSONObject
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal const val BROWSER_DEFAULT_UA =
    "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

internal const val BROWSER_IOS_SAFARI_UA =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"

internal const val MAX_STREAM_RETRY_STAGE = 5

internal data class VideoQualityChoice(
    val label: String,
    val height: Int,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

internal data class BrowserExoBundle @OptIn(UnstableApi::class) constructor(
    val player: ExoPlayer,
    val httpSourceFactory: DefaultHttpDataSource.Factory,
    val cleanHttpSourceFactory: DefaultHttpDataSource.Factory,
    val proxiedHttpFactory: ProxiedBypassHttpDataSourceFactory,
    val routingHttpFactory: HeaderRoutingDataSourceFactory
)

@OptIn(UnstableApi::class)
internal fun createBrowserExoBundle(context: Context, initialUa: String): BrowserExoBundle {
    val ua = initialUa.ifBlank { BROWSER_DEFAULT_UA }
    val httpSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(ua)
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(true)

    val cleanHttpSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(ua)
        .setConnectTimeoutMs(8_000)
        .setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(true)

    val proxiedHttpFactory = ProxiedBypassHttpDataSourceFactory(ua)

    val extractorsFactory = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)
        .setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS or
                DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS
        )
        .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE)

    val routingHttpFactory = HeaderRoutingDataSourceFactory(
        withRefererFactory = httpSourceFactory,
        cleanFactory = cleanHttpSourceFactory,
        proxiedFactory = proxiedHttpFactory
    )
    val cleanHttpFactory = DisguisedTsDataSource.Factory(routingHttpFactory)
    val dataSourceFactory = DefaultDataSource.Factory(context, cleanHttpFactory)
    val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(1))

    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(20_000, 90_000, 1_000, 2_500)
        .setBackBuffer(45_000, true)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    val trackSelector = DefaultTrackSelector(context).apply {
        parameters = buildUponParameters()
            .setExceedVideoConstraintsIfNecessary(true)
            .setExceedRendererCapabilitiesIfNecessary(true)
            .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            .setMaxVideoBitrate(Int.MAX_VALUE)
            .build()
    }

    val renderersFactory = NextRenderersFactory(context)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true)

    val exo = ExoPlayer.Builder(context, renderersFactory)
        .setTrackSelector(trackSelector)
        .setLoadControl(loadControl)
        .setMediaSourceFactory(mediaSourceFactory)
        .build()

    return BrowserExoBundle(
        player = exo,
        httpSourceFactory = httpSourceFactory,
        cleanHttpSourceFactory = cleanHttpSourceFactory,
        proxiedHttpFactory = proxiedHttpFactory,
        routingHttpFactory = routingHttpFactory
    )
}

/**
 * Stages:
 * 0 = Full captured headers (Referer + Origin + Cookie + Accept-Language) + smart proxy/direct routing
 * 1 = Root-origin Referer + Origin WITHOUT Cookie + iOS Safari UA + Force Direct (MissAV/surrit.com recipe)
 * 2 = WebView Chromium Fetch Relay (bypasses Cloudflare TLS JA3 / HTTP2 / 403 WAF & inherits page session)
 * 3 = Referer + Cookie WITHOUT Origin + smart routing
 * 4 = Strip Referer/Origin/Cookie + smart routing
 * 5 = Strip Referer/Origin/Cookie + Force Direct
 */
@OptIn(UnstableApi::class)
internal fun prepareBrowserExoStream(
    context: Context,
    bundle: BrowserExoBundle,
    video: DetectedBrowserVideo,
    playUri: String,
    retryStage: Int = 0,
    explicitStartPosMs: Long = -1L
) {
    val rawRef = video.referer.ifBlank { video.pageUrl }
    val rootOrigin = runCatching {
        val u = URI(rawRef)
        if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else ""
    }.getOrDefault("")
    val useRootOriginProfile = retryStage == 1
    val forceWebViewRelay = retryStage == 2
    val stripHeaders = retryStage == 4 || retryStage == 5
    val includeOrigin = retryStage == 0 || retryStage == 1
    val forceDirect = retryStage == 1 || retryStage == 5

    val ref = if (useRootOriginProfile && rootOrigin.isNotBlank()) "$rootOrigin/" else rawRef
    val headers = LinkedHashMap<String, String>()
    headers["Accept"] = "*/*"
    if (!stripHeaders) {
        headers["Accept-Language"] = "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7"
        if (includeOrigin) {
            headers["Sec-Fetch-Dest"] = "empty"
            headers["Sec-Fetch-Mode"] = "cors"
            headers["Sec-Fetch-Site"] = "cross-site"
        }
        if (ref.isNotBlank()) {
            headers["Referer"] = ref
            if (includeOrigin) {
                val originVal = if (useRootOriginProfile) {
                    rootOrigin
                } else {
                    video.origin.ifBlank { rootOrigin }
                }
                if (originVal.isNotBlank()) {
                    headers["Origin"] = originVal
                }
            }
        }
        if (!useRootOriginProfile && video.cookies.isNotBlank()) {
            headers["Cookie"] = video.cookies
        }
    }

    val activeUa = if (useRootOriginProfile) {
        BROWSER_IOS_SAFARI_UA
    } else {
        video.userAgent.ifBlank { BROWSER_DEFAULT_UA }
    }
    bundle.httpSourceFactory.setUserAgent(activeUa)
    bundle.cleanHttpSourceFactory.setUserAgent(activeUa)
    bundle.cleanHttpSourceFactory.setDefaultRequestProperties(mapOf("Accept" to "*/*"))
    bundle.httpSourceFactory.setDefaultRequestProperties(headers)
    bundle.proxiedHttpFactory.updateHeaders(activeUa, headers)
    if (!forceWebViewRelay && retryStage > 2) {
        bundle.routingHttpFactory.clearRelayCache()
    }
    bundle.routingHttpFactory.forceDirect = forceDirect
    bundle.routingHttpFactory.forceWebViewRelay = forceWebViewRelay
    bundle.routingHttpFactory.targetReferer = rawRef

    val isHlsStream = video.isHls ||
        playUri.contains(".m3u8", ignoreCase = true) ||
        playUri.contains("surrit.com", ignoreCase = true)
    val builder = MediaItem.Builder().setUri(playUri)
    when {
        isHlsStream && !playUri.startsWith("file:") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        video.isDash && !playUri.startsWith("file:") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
    }

    val targetPos = if (explicitStartPosMs >= 0L) explicitStartPosMs else BrowserStore.getVideoResumeMs(context, video.url)
    if (targetPos > 2_000L) {
        bundle.player.setMediaItem(builder.build(), targetPos)
    } else {
        bundle.player.setMediaItem(builder.build())
    }
    bundle.player.prepare()
    bundle.player.playWhenReady = true
}

internal fun extractVideoQualityChoices(tracks: Tracks): List<VideoQualityChoice> {
    val choices = mutableListOf<VideoQualityChoice>()
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type == C.TRACK_TYPE_VIDEO) {
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                val h = fmt.height.takeIf { it > 0 } ?: continue
                val w = fmt.width
                val eff = if (w > 0) minOf(w, h) else h
                choices.add(
                    VideoQualityChoice(
                        label = "${eff}p",
                        height = eff,
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        isSelected = group.isTrackSelected(tIdx)
                    )
                )
            }
        }
    }
    return choices.distinctBy { it.height }.sortedByDescending { it.height }
}

internal fun formatBrowserPlaybackError(error: PlaybackException): String {
    var cur: Throwable? = error.cause
    var depth = 0
    while (cur != null && depth < 6) {
        if (cur is HttpDataSource.InvalidResponseCodeException) {
            return "HTTP ${cur.responseCode}"
        }
        cur = cur.cause
        depth++
    }
    return error.errorCodeName
}

internal fun formatBrowserTimeMs(timeMs: Long): String {
    if (timeMs <= 0L) return "00:00"
    val totalSec = timeMs / 1000L
    val sec = totalSec % 60L
    val min = (totalSec / 60L) % 60L
    val hrs = totalSec / 3600L
    return if (hrs > 0L) "%d:%02d:%02d".format(hrs, min, sec) else "%02d:%02d".format(min, sec)
}

@OptIn(UnstableApi::class)
internal class HeaderRoutingDataSourceFactory(
    private val withRefererFactory: DataSource.Factory,
    private val cleanFactory: DataSource.Factory,
    private val proxiedFactory: DataSource.Factory
) : DataSource.Factory {
    @Volatile var forceDirect: Boolean = false
    @Volatile var forceWebViewRelay: Boolean = false
    @Volatile var targetReferer: String = ""
    private val hostRouteCache = ConcurrentHashMap<String, Int>() // 1 = direct, 2 = proxied, 3 = webview relay

    fun clearRelayCache() {
        hostRouteCache.entries.removeIf { it.value == 3 }
    }

    override fun createDataSource(): DataSource = HeaderRoutingDataSource(
        withReferer = withRefererFactory.createDataSource(),
        clean = cleanFactory.createDataSource(),
        proxied = proxiedFactory.createDataSource(),
        webViewRelay = WebViewRelayDataSource(this),
        factory = this,
        hostRouteCache = hostRouteCache
    )
}

@OptIn(UnstableApi::class)
internal class HeaderRoutingDataSource(
    private val withReferer: DataSource,
    private val clean: DataSource,
    private val proxied: DataSource,
    private val webViewRelay: DataSource,
    private val factory: HeaderRoutingDataSourceFactory,
    private val hostRouteCache: ConcurrentHashMap<String, Int>
) : DataSource {

    private var active: DataSource? = null

    private fun shouldStripReferer(host: String): Boolean {
        val h = host.lowercase()
        return h.endsWith("googleusercontent.com") ||
            h.endsWith("ggpht.com") ||
            h.endsWith("googlevideo.com")
    }

    override fun addTransferListener(transferListener: TransferListener) {
        withReferer.addTransferListener(transferListener)
        clean.addTransferListener(transferListener)
        proxied.addTransferListener(transferListener)
        webViewRelay.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val host = dataSpec.uri.host?.lowercase().orEmpty()
        if (shouldStripReferer(host)) {
            active = clean
            return clean.open(dataSpec)
        }

        if (factory.forceWebViewRelay && BrowserWebViewRelay.isAvailable()) {
            active = webViewRelay
            val res = webViewRelay.open(dataSpec)
            hostRouteCache[host] = 3
            return res
        }

        val proxyActive = BrowserStore.bypassBlockedSitesFlow.value && BrowserBypassProxy.isRunning()
        if (factory.forceDirect || !proxyActive) {
            active = withReferer
            return withReferer.open(dataSpec)
        }

        val cachedRoute = hostRouteCache[host]
        val primary = when {
            cachedRoute == 3 && BrowserWebViewRelay.isAvailable() -> webViewRelay
            cachedRoute == 1 -> withReferer
            else -> proxied
        }
        val secondary = if (primary === withReferer) proxied else withReferer

        try {
            active = primary
            val res = primary.open(dataSpec)
            hostRouteCache[host] = when (primary) {
                webViewRelay -> 3
                withReferer -> 1
                else -> 2
            }
            return res
        } catch (err: IOException) {
            // Only auto-failover transport on connection/proxy/TLS errors (not HTTP 4xx auth/not-found from server)
            if (err is HttpDataSource.InvalidResponseCodeException && err.responseCode in 400..499) {
                throw err
            }
            runCatching { primary.close() }
            active = secondary
            val res = secondary.open(dataSpec)
            hostRouteCache[host] = if (secondary === withReferer) 1 else 2
            return res
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: -1

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        active?.responseHeaders ?: emptyMap()

    override fun close() {
        runCatching { active?.close() }
        active = null
    }
}

@OptIn(UnstableApi::class)
internal class ProxiedBypassHttpDataSourceFactory(
    initialUa: String
) : DataSource.Factory {
    @Volatile var userAgent: String = initialUa
    @Volatile var headers: Map<String, String> = emptyMap()

    fun updateHeaders(ua: String, props: Map<String, String>) {
        userAgent = ua
        headers = LinkedHashMap(props)
    }

    override fun createDataSource(): DataSource = ProxiedBypassHttpDataSource(this)
}

@OptIn(UnstableApi::class)
private class ProxiedBypassHttpDataSource(
    private val factory: ProxiedBypassHttpDataSourceFactory
) : BaseDataSource(true) {

    private var connection: HttpURLConnection? = null
    private var inputStream: java.io.InputStream? = null
    private var currentDataSpec: DataSpec? = null
    private var opened = false
    private var bytesToRead: Long = C.LENGTH_UNSET.toLong()
    private var bytesRead: Long = 0L

    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        bytesRead = 0L
        transferInitializing(dataSpec)

        var lastError: IOException? = null
        // Retry once only on pooled keep-alive EOF/reset errors; fail fast on connect/timeout errors
        for (attempt in 0..1) {
            try {
                return openInternal(dataSpec, forceCloseConnection = attempt > 0)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                runCatching { connection?.disconnect() }
                connection = null
                val msg = e.message?.lowercase().orEmpty()
                val isKeepAliveReset = e is java.io.EOFException ||
                    msg.contains("eof") ||
                    msg.contains("reset") ||
                    msg.contains("unexpected end of stream")
                if (!isKeepAliveReset) break
            }
        }
        throw lastError ?: HttpDataSource.HttpDataSourceException(
            "Proxy open failed",
            dataSpec,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN
        )
    }

    private fun openInternal(dataSpec: DataSpec, forceCloseConnection: Boolean): Long {
        var url = URL(dataSpec.uri.toString())
        val initialHost = url.host.orEmpty()
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            val currentHost = url.host.orEmpty()
            val crossHostRedirect = redirects > 0 && !currentHost.equals(initialHost, ignoreCase = true)
            val proxy = BrowserBypassProxy.javaProxy()
            conn = (if (proxy != null) url.openConnection(proxy) else url.openConnection()) as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            conn.useCaches = false
            conn.requestMethod = when (dataSpec.httpMethod) {
                DataSpec.HTTP_METHOD_HEAD -> "HEAD"
                DataSpec.HTTP_METHOD_POST -> "POST"
                else -> "GET"
            }
            conn.setRequestProperty("User-Agent", factory.userAgent)
            // Crucial: prevent HttpURLConnection transparent gzip decompression breaking Content-Length
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (forceCloseConnection) {
                conn.setRequestProperty("Connection", "close")
            }
            factory.headers.forEach { (k, v) ->
                if (!crossHostRedirect || (!k.equals("Cookie", ignoreCase = true) && !k.equals("Origin", ignoreCase = true))) {
                    conn.setRequestProperty(k, v)
                }
            }
            dataSpec.httpRequestHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (dataSpec.position != 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
                val range = buildString {
                    append("bytes=").append(dataSpec.position).append('-')
                    if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                        append(dataSpec.position + dataSpec.length - 1L)
                    }
                }
                conn.setRequestProperty("Range", range)
            }
            conn.connect()
            val code = conn.responseCode
            if (code in 300..399 && redirects < 6) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Redirect without Location ($code)")
                url = URL(url, loc)
                redirects++
            } else {
                break
            }
        }

        val code = conn.responseCode
        val msg = conn.responseMessage
        val respHeaders = extractHeaders(conn)
        if (code < 200 || code >= 300) {
            val errorBody = runCatching { conn.errorStream?.readBytes() }.getOrNull() ?: ByteArray(0)
            conn.disconnect()
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                msg,
                null,
                respHeaders,
                dataSpec,
                errorBody
            )
        }

        connection = conn
        inputStream = conn.inputStream
        opened = true
        val contentLength = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
        bytesToRead = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            contentLength >= 0L -> contentLength
            else -> C.LENGTH_UNSET.toLong()
        }
        transferStarted(dataSpec)
        return bytesToRead
    }

    private fun extractHeaders(conn: HttpURLConnection?): Map<String, List<String>> {
        val raw = conn?.headerFields ?: return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        raw.forEach { (k, v) -> if (k != null) out[k] = v }
        return out
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesToRead != C.LENGTH_UNSET.toLong() && bytesRead >= bytesToRead) {
            return C.RESULT_END_OF_INPUT
        }
        val toRead = if (bytesToRead != C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), bytesToRead - bytesRead).toInt()
        } else length
        val stream = inputStream ?: return C.RESULT_END_OF_INPUT
        val read = stream.read(buffer, offset, toRead)
        if (read == -1) return C.RESULT_END_OF_INPUT
        bytesRead += read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? =
        connection?.url?.toString()?.let { Uri.parse(it) } ?: currentDataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = extractHeaders(connection)

    override fun close() {
        currentDataSpec = null
        try {
            inputStream?.close()
        } finally {
            inputStream = null
            runCatching { connection?.disconnect() }
            connection = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}

internal object BrowserWebViewRelay {
    data class FetchResult(
        val status: Int,
        val contentType: String,
        val contentRange: String,
        val totalLength: Long,
        val bytes: ByteArray,
        val error: String
    )

    private class PendingFetch {
        val latch = CountDownLatch(1)
        @Volatile var result: FetchResult? = null
    }

    @Volatile
    private var activeWebViewRef: WeakReference<WebView>? = null
    private val seq = AtomicLong(1L)
    private val pending = ConcurrentHashMap<String, PendingFetch>()

    fun attachWebView(wv: WebView?) {
        activeWebViewRef = if (wv != null) WeakReference(wv) else null
    }

    fun isAvailable(): Boolean = activeWebViewRef?.get() != null

    fun onRelayFetchResult(
        reqId: String,
        status: Int,
        contentType: String,
        contentRange: String,
        totalLength: Long,
        base64Body: String,
        error: String
    ) {
        val p = pending.remove(reqId) ?: return
        val bytes = if (base64Body.isNotEmpty()) {
            runCatching { Base64.decode(base64Body, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
        } else {
            ByteArray(0)
        }
        p.result = FetchResult(status, contentType, contentRange, totalLength, bytes, error)
        p.latch.countDown()
    }

    fun fetch(url: String, rangeHeader: String?, targetReferer: String, timeoutMs: Long = 16_000L): FetchResult? {
        val wv = activeWebViewRef?.get() ?: return null
        val reqId = "r_${seq.getAndIncrement()}"
        val holder = PendingFetch()
        pending[reqId] = holder
        val uLit = JSONObject.quote(url)
        val rLit = JSONObject.quote(rangeHeader.orEmpty())
        val refLit = JSONObject.quote(targetReferer)
        val idLit = JSONObject.quote(reqId)
        val posted = wv.post {
            runCatching {
                wv.evaluateJavascript(
                    "try{if(window.__tmRelayFetch){window.__tmRelayFetch($idLit,$uLit,$rLit,$refLit);}else{TMPlayerBrowserBridge.onRelayFetchResult($idLit,0,'','',-1,'','no_relay_hook');}}catch(e){try{TMPlayerBrowserBridge.onRelayFetchResult($idLit,0,'','',-1,'',String(e||'js_err'));}catch(_){}}",
                    null
                )
            }.onFailure {
                pending.remove(reqId)
                holder.latch.countDown()
            }
        }
        if (!posted) {
            pending.remove(reqId)
            return null
        }
        holder.latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        pending.remove(reqId)
        return holder.result
    }
}

@OptIn(UnstableApi::class)
private class WebViewRelayDataSource(
    private val factory: HeaderRoutingDataSourceFactory
) : BaseDataSource(true) {

    private var currentDataSpec: DataSpec? = null
    private var opened = false
    private var buf: ByteArray = ByteArray(0)
    private var bufPos = 0
    private var nextFetchOffset = 0L
    private var totalRemaining = C.LENGTH_UNSET.toLong()
    private var totalBytesRead = 0L
    private var chunkedStream = false
    private var respHeaders: Map<String, List<String>> = emptyMap()

    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        buf = ByteArray(0)
        bufPos = 0
        totalBytesRead = 0L
        chunkedStream = false
        transferInitializing(dataSpec)

        val uriStr = dataSpec.uri.toString()
        val pathLower = uriStr.lowercase().substringBefore('?')
        val isProgressiveLarge = dataSpec.length == C.LENGTH_UNSET.toLong() &&
            (pathLower.endsWith(".mp4") || pathLower.endsWith(".webm") || pathLower.endsWith(".mkv"))

        val chunkSize = 2_097_152L
        val rangeHeader = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> {
                "bytes=${dataSpec.position}-${dataSpec.position + dataSpec.length - 1L}"
            }
            isProgressiveLarge -> {
                chunkedStream = true
                "bytes=${dataSpec.position}-${dataSpec.position + chunkSize - 1L}"
            }
            dataSpec.position > 0L -> "bytes=${dataSpec.position}-"
            else -> null
        }

        val res = BrowserWebViewRelay.fetch(uriStr, rangeHeader, factory.targetReferer)
            ?: throw IOException("WebView relay unavailable for $uriStr")

        if (res.status <= 0) {
            throw IOException(res.error.ifBlank { "WebView relay fetch error" })
        }
        if (res.status < 200 || res.status >= 300) {
            throw HttpDataSource.InvalidResponseCodeException(
                res.status,
                res.error.ifBlank { "HTTP ${res.status}" },
                null,
                emptyMap(),
                dataSpec,
                res.bytes
            )
        }

        respHeaders = if (res.contentType.isNotBlank()) {
            mapOf("Content-Type" to listOf(res.contentType))
        } else emptyMap()

        buf = res.bytes
        bufPos = 0
        opened = true

        val parsedTotalFromRange = parseContentRangeTotal(res.contentRange)
        if (chunkedStream && parsedTotalFromRange > 0L && res.status == 206) {
            totalRemaining = (parsedTotalFromRange - dataSpec.position).coerceAtLeast(buf.size.toLong())
            nextFetchOffset = dataSpec.position + buf.size
        } else {
            chunkedStream = false
            totalRemaining = buf.size.toLong()
        }

        transferStarted(dataSpec)
        return totalRemaining
    }

    private fun parseContentRangeTotal(contentRange: String): Long {
        val slash = contentRange.lastIndexOf('/')
        if (slash < 0) return -1L
        return contentRange.substring(slash + 1).trim().toLongOrNull() ?: -1L
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (totalRemaining != C.LENGTH_UNSET.toLong() && totalBytesRead >= totalRemaining) {
            return C.RESULT_END_OF_INPUT
        }
        if (bufPos >= buf.size) {
            if (!chunkedStream) return C.RESULT_END_OF_INPUT
            val uriStr = currentDataSpec?.uri?.toString() ?: return C.RESULT_END_OF_INPUT
            val chunkEnd = nextFetchOffset + 2_097_151L
            val nextRes = BrowserWebViewRelay.fetch(
                uriStr,
                "bytes=$nextFetchOffset-$chunkEnd",
                factory.targetReferer
            ) ?: return C.RESULT_END_OF_INPUT
            if (nextRes.status !in 200..299 || nextRes.bytes.isEmpty()) {
                return C.RESULT_END_OF_INPUT
            }
            buf = nextRes.bytes
            bufPos = 0
            nextFetchOffset += buf.size
        }

        val toCopy = minOf(length, buf.size - bufPos)
        System.arraycopy(buf, bufPos, buffer, offset, toCopy)
        bufPos += toCopy
        totalBytesRead += toCopy
        bytesTransferred(toCopy)
        return toCopy
    }

    override fun getUri(): Uri? = currentDataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = respHeaders

    override fun close() {
        currentDataSpec = null
        buf = ByteArray(0)
        bufPos = 0
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}
