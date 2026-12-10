package com.tmplayer.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.tmplayer.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Trình tải video trực tiếp (MP4/WebM/MKV) & HLS (.m3u8 + AES-128) từ Browser về máy.
 */
object BrowserDownloader {

    private const val CHANNEL_ID = "mwplayer_browser_downloads"
    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    fun startDownload(context: Context, video: DetectedBrowserVideo, customTitle: String = "") {
        BrowserStore.init(context)
        val appCtx = context.applicationContext
        val rawTitle = customTitle.ifBlank { video.title }.ifBlank { "browser_video_${System.currentTimeMillis()}" }
        val safeBase = sanitizeFileName(rawTitle)
        val ext = when {
            video.isHls -> "ts"
            video.url.contains(".webm", ignoreCase = true) -> "webm"
            video.url.contains(".mkv", ignoreCase = true) -> "mkv"
            else -> "mp4"
        }
        val fileName = "${safeBase}_${System.currentTimeMillis() % 10000}.$ext"
        val id = UUID.randomUUID().toString()

        val initialItem = BrowserDownloadItem(
            id = id,
            title = rawTitle,
            url = video.url,
            referer = video.referer.ifBlank { video.pageUrl },
            fileName = fileName,
            status = BrowserDownloadStatus.QUEUED
        )
        BrowserStore.upsertDownload(appCtx, initialItem)

        scope.launch(Dispatchers.Main) {
            Toast.makeText(appCtx, "⬇ Đang tải: $rawTitle", Toast.LENGTH_SHORT).show()
        }

        val job = scope.launch {
            val outDir = File(appCtx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Browser").apply {
                mkdirs()
            }
            val outFile = File(outDir, fileName)
            var currentItem = initialItem.copy(
                filePath = outFile.absolutePath,
                status = BrowserDownloadStatus.DOWNLOADING
            )
            BrowserStore.upsertDownload(appCtx, currentItem)

            try {
                if (video.isHls) {
                    downloadHls(
                        context = appCtx,
                        video = video,
                        outFile = outFile,
                        onProgress = { doneBytes, frac ->
                            currentItem = currentItem.copy(
                                downloadedBytes = doneBytes,
                                progressFraction = frac,
                                status = BrowserDownloadStatus.DOWNLOADING
                            )
                            BrowserStore.upsertDownload(appCtx, currentItem)
                        }
                    )
                } else {
                    downloadDirect(
                        video = video,
                        outFile = outFile,
                        onProgress = { doneBytes, totalBytes ->
                            val frac = if (totalBytes > 0L) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
                            currentItem = currentItem.copy(
                                downloadedBytes = doneBytes,
                                totalBytes = totalBytes,
                                progressFraction = frac,
                                status = BrowserDownloadStatus.DOWNLOADING
                            )
                            BrowserStore.upsertDownload(appCtx, currentItem)
                        }
                    )
                }

                exportToPublicDownloads(appCtx, outFile, fileName, if (ext == "ts") "video/mp2t" else "video/$ext")

                val finalLen = outFile.length()
                val doneItem = currentItem.copy(
                    downloadedBytes = finalLen,
                    totalBytes = finalLen,
                    progressFraction = 1f,
                    status = BrowserDownloadStatus.COMPLETED
                )
                BrowserStore.upsertDownload(appCtx, doneItem)
                postNotification(appCtx, rawTitle, "Tải xong (${formatSize(finalLen)})")
                withContext(Dispatchers.Main) {
                    Toast.makeText(appCtx, "✅ Đã tải xong: $rawTitle", Toast.LENGTH_SHORT).show()
                }
            } catch (_: CancellationException) {
                runCatching { outFile.delete() }
                BrowserStore.upsertDownload(
                    appCtx,
                    currentItem.copy(status = BrowserDownloadStatus.CANCELLED)
                )
            } catch (e: Exception) {
                runCatching { outFile.delete() }
                val err = e.message ?: "Lỗi tải file"
                BrowserStore.upsertDownload(
                    appCtx,
                    currentItem.copy(status = BrowserDownloadStatus.FAILED, errorMessage = err)
                )
                postNotification(appCtx, rawTitle, "Tải thất bại: $err")
                withContext(Dispatchers.Main) {
                    Toast.makeText(appCtx, "❌ Tải thất bại: $err", Toast.LENGTH_SHORT).show()
                }
            } finally {
                activeJobs.remove(id)
            }
        }
        activeJobs[id] = job
    }

    fun cancelDownload(context: Context, id: String) {
        activeJobs.remove(id)?.cancel()
        val existing = BrowserStore.downloadsFlow.value.firstOrNull { it.id == id }
        if (existing != null) {
            BrowserStore.upsertDownload(context, existing.copy(status = BrowserDownloadStatus.CANCELLED))
        }
    }

    fun deleteDownload(context: Context, item: BrowserDownloadItem) {
        activeJobs.remove(item.id)?.cancel()
        if (item.filePath.isNotBlank()) {
            runCatching { File(item.filePath).delete() }
        }
        BrowserStore.removeDownload(context, item.id)
    }

    private suspend fun downloadDirect(
        video: DetectedBrowserVideo,
        outFile: File,
        onProgress: (Long, Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val conn = openConn(video.url, video.referer.ifBlank { video.pageUrl }, video.userAgent, video.cookies)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val total = conn.contentLengthLong.coerceAtLeast(0L)
            var downloaded = 0L
            var lastReport = 0L
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (isActive) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 450L) {
                            lastReport = now
                            onProgress(downloaded, total)
                        }
                    }
                    if (!isActive) throw CancellationException()
                }
            }
            onProgress(downloaded, if (total > 0L) total else downloaded)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun downloadHls(
        context: Context,
        video: DetectedBrowserVideo,
        outFile: File,
        onProgress: (Long, Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        val referer = video.referer.ifBlank { video.pageUrl }
        val ua = video.userAgent
        val cookies = video.cookies

        val masterText = fetchText(video.url, referer, ua, cookies)
        val mediaPlaylistUrl = pickBestVariantUrl(video.url, masterText) ?: video.url
        val mediaText = if (mediaPlaylistUrl == video.url) masterText else fetchText(mediaPlaylistUrl, referer, ua, cookies)

        val segments = mutableListOf<String>()
        var currentKeyUrl: String? = null
        var currentKeyIv: ByteArray? = null
        val keyCache = HashMap<String, ByteArray>()

        val lines = mediaText.lines()
        val keyUriRegex = Regex("""URI="([^"]+)"""")
        val ivRegex = Regex("""IV=0x([0-9a-fA-F]+)""")

        data class HlsSeg(val url: String, val keyUrl: String?, val iv: ByteArray?)
        val segList = ArrayList<HlsSeg>()

        var seq = 0
        for (line in lines) {
            val t = line.trim()
            if (t.isEmpty()) continue
            if (t.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                seq = t.substringAfter(':').trim().toIntOrNull() ?: 0
            } else if (t.startsWith("#EXT-X-KEY:")) {
                if (t.contains("METHOD=NONE", ignoreCase = true)) {
                    currentKeyUrl = null
                    currentKeyIv = null
                } else if (t.contains("METHOD=AES-128", ignoreCase = true)) {
                    val uriMatch = keyUriRegex.find(t)?.groupValues?.get(1)
                    currentKeyUrl = uriMatch?.let { resolveRelative(mediaPlaylistUrl, it) }
                    val ivHex = ivRegex.find(t)?.groupValues?.get(1)
                    currentKeyIv = ivHex?.let { hexToBytes(it) }
                }
            } else if (!t.startsWith("#")) {
                val segUrl = resolveRelative(mediaPlaylistUrl, t)
                val iv = currentKeyIv ?: seqToIv(seq)
                segList.add(HlsSeg(segUrl, currentKeyUrl, iv))
                segments.add(segUrl)
                seq++
            }
        }

        if (segList.isEmpty()) {
            throw IllegalStateException("Không tìm thấy phân đoạn HLS trong playlist")
        }

        var totalBytes = 0L
        FileOutputStream(outFile).use { fos ->
            segList.forEachIndexed { idx, seg ->
                if (!isActive) throw CancellationException()
                var bytes = fetchBytes(seg.url, referer, ua, cookies)
                if (seg.keyUrl != null) {
                    val keyBytes = keyCache.getOrPut(seg.keyUrl) {
                        fetchBytes(seg.keyUrl, referer, ua, cookies)
                    }
                    if (keyBytes.size == 16 && seg.iv != null) {
                        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(seg.iv))
                        bytes = cipher.doFinal(bytes)
                    }
                }
                val clean = stripDisguisedHeader(bytes)
                fos.write(clean)
                totalBytes += clean.size
                if (idx % 3 == 0 || idx == segList.lastIndex) {
                    onProgress(totalBytes, (idx + 1).toFloat() / segList.size.toFloat())
                }
            }
        }
    }

    private fun stripDisguisedHeader(bytes: ByteArray): ByteArray {
        if (bytes.size < 377) return bytes
        if (bytes[0] == 0x47.toByte() && bytes[188] == 0x47.toByte() && bytes[376] == 0x47.toByte()) {
            return bytes
        }
        val limit = minOf(bytes.size - 376, 4096)
        for (i in 1 until limit) {
            if (bytes[i] == 0x47.toByte() && bytes[i + 188] == 0x47.toByte() && bytes[i + 376] == 0x47.toByte()) {
                return bytes.copyOfRange(i, bytes.size)
            }
        }
        return bytes
    }

    private fun pickBestVariantUrl(baseUrl: String, m3u8: String): String? {
        if (!m3u8.contains("#EXT-X-STREAM-INF")) return null
        val lines = m3u8.lines()
        var bestUrl: String? = null
        var bestBw = -1L
        val bwRegex = Regex("""BANDWIDTH=(\d+)""")
        for (i in lines.indices) {
            val l = lines[i].trim()
            if (l.startsWith("#EXT-X-STREAM-INF")) {
                val bw = bwRegex.find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val nextUrl = lines.drop(i + 1).firstOrNull { it.trim().isNotEmpty() && !it.trim().startsWith("#") }?.trim()
                if (!nextUrl.isNullOrBlank() && bw >= bestBw) {
                    bestBw = bw
                    bestUrl = resolveRelative(baseUrl, nextUrl)
                }
            }
        }
        return bestUrl
    }

    private fun resolveRelative(base: String, rel: String): String {
        return try {
            URI(base).resolve(rel).toString()
        } catch (_: Exception) {
            rel
        }
    }

    private fun openConn(url: String, referer: String, ua: String, cookies: String): HttpURLConnection {
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        val isGoogleCdn = host.endsWith("googleusercontent.com") ||
            host.endsWith("ggpht.com") ||
            host.endsWith("googlevideo.com")
        val proxy = if (!isGoogleCdn) BrowserBypassProxy.javaProxy() else null
        val u = URL(url)
        val conn = (if (proxy != null) u.openConnection(proxy) else u.openConnection()) as HttpURLConnection
        return conn.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", ua.ifBlank { CHROME_UA })
            setRequestProperty("Accept", "*/*")
            if (!isGoogleCdn) {
                if (referer.isNotBlank()) {
                    setRequestProperty("Referer", referer)
                    runCatching {
                        val refUri = URI(referer)
                        setRequestProperty("Origin", "${refUri.scheme}://${refUri.host}")
                    }
                }
                if (cookies.isNotBlank()) {
                    setRequestProperty("Cookie", cookies)
                }
            }
        }
    }

    private fun fetchText(url: String, referer: String, ua: String, cookies: String): String =
        String(fetchBytes(url, referer, ua, cookies), Charsets.UTF_8)

    private fun fetchBytes(url: String, referer: String, ua: String, cookies: String): ByteArray {
        val conn = openConn(url, referer, ua, cookies)
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun exportToPublicDownloads(context: Context, srcFile: File, fileName: String, mimeType: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TMPlayer")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
            resolver.openOutputStream(uri)?.use { out: OutputStream ->
                srcFile.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    }

    private fun postNotification(context: Context, title: String, text: String) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Tải xuống từ Browser", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            nm.notify(title.hashCode(), n)
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.padStart(32, '0').takeLast(32)
        return ByteArray(16) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun seqToIv(seq: Int): ByteArray {
        val iv = ByteArray(16)
        iv[12] = ((seq shr 24) and 0xFF).toByte()
        iv[13] = ((seq shr 16) and 0xFF).toByte()
        iv[14] = ((seq shr 8) and 0xFF).toByte()
        iv[15] = (seq and 0xFF).toByte()
        return iv
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_").trim().take(60).ifBlank { "video" }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> "%.2f GB".format(gb)
            mb >= 1.0 -> "%.1f MB".format(mb)
            else -> "%.0f KB".format(kb)
        }
    }
}
