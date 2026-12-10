package com.tmplayer.browser

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.tmplayer.movie.DisguisedTsDataSource
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

internal const val BROWSER_DEFAULT_UA =
    "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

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
    val proxiedHttpFactory: ProxiedBypassHttpDataSourceFactory
)

@OptIn(UnstableApi::class)
internal fun createBrowserExoBundle(context: Context, initialUa: String): BrowserExoBundle {
    val ua = initialUa.ifBlank { BROWSER_DEFAULT_UA }
    val httpSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(ua)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
        .setAllowCrossProtocolRedirects(true)

    val cleanHttpSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(ua)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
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

    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(30_000, 120_000, 1_500, 3_000)
        .setBackBuffer(60_000, true)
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
        proxiedHttpFactory = proxiedHttpFactory
    )
}

@OptIn(UnstableApi::class)
internal fun prepareBrowserExoStream(
    context: Context,
    bundle: BrowserExoBundle,
    video: DetectedBrowserVideo,
    playUri: String,
    stripHeadersRetry: Boolean = false,
    explicitStartPosMs: Long = -1L
) {
    val ref = video.referer.ifBlank { video.pageUrl }
    val headers = LinkedHashMap<String, String>()
    headers["Accept"] = "*/*"
    if (!stripHeadersRetry) {
        if (ref.isNotBlank()) {
            headers["Referer"] = ref
            runCatching {
                val u = URI(ref)
                headers["Origin"] = "${u.scheme}://${u.host}"
            }
        }
        if (video.cookies.isNotBlank()) {
            headers["Cookie"] = video.cookies
        }
    }
    val activeUa = video.userAgent.ifBlank { BROWSER_DEFAULT_UA }
    bundle.httpSourceFactory.setUserAgent(activeUa)
    bundle.cleanHttpSourceFactory.setUserAgent(activeUa)
    bundle.cleanHttpSourceFactory.setDefaultRequestProperties(mapOf("Accept" to "*/*"))
    bundle.httpSourceFactory.setDefaultRequestProperties(headers)
    bundle.proxiedHttpFactory.updateHeaders(activeUa, headers)

    val builder = MediaItem.Builder().setUri(playUri)
    when {
        video.isHls && !playUri.startsWith("file:") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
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
    override fun createDataSource(): DataSource = HeaderRoutingDataSource(
        withReferer = withRefererFactory.createDataSource(),
        clean = cleanFactory.createDataSource(),
        proxied = proxiedFactory.createDataSource()
    )
}

@OptIn(UnstableApi::class)
internal class HeaderRoutingDataSource(
    private val withReferer: DataSource,
    private val clean: DataSource,
    private val proxied: DataSource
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
    }

    override fun open(dataSpec: DataSpec): Long {
        val host = dataSpec.uri.host.orEmpty()
        val chosen = when {
            shouldStripReferer(host) -> clean
            BrowserStore.bypassBlockedSitesFlow.value && BrowserBypassProxy.isRunning() -> proxied
            else -> withReferer
        }
        active = chosen
        return chosen.open(dataSpec)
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

        var url = URL(dataSpec.uri.toString())
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            val proxy = BrowserBypassProxy.javaProxy()
            conn = (if (proxy != null) url.openConnection(proxy) else url.openConnection()) as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.requestMethod = when (dataSpec.httpMethod) {
                DataSpec.HTTP_METHOD_HEAD -> "HEAD"
                DataSpec.HTTP_METHOD_POST -> "POST"
                else -> "GET"
            }
            conn.setRequestProperty("User-Agent", factory.userAgent)
            factory.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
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
        if (code < 200 || code >= 300) {
            conn.disconnect()
            throw IOException("HTTP $code for ${dataSpec.uri}")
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

    override fun getResponseHeaders(): Map<String, List<String>> {
        val raw = connection?.headerFields ?: return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        raw.forEach { (k, v) -> if (k != null) out[k] = v }
        return out
    }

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
