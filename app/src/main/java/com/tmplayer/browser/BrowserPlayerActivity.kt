package com.tmplayer.browser

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tmplayer.R
import com.tmplayer.movie.DisguisedTsDataSource
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

object BrowserPlayerSession {
    var playlist: List<DetectedBrowserVideo> = emptyList()
    var initialIndex: Int = 0
    var localFilePath: String = ""
}

/**
 * Trình phát video tích hợp cho tab Browser:
 * Đầy đủ cử chỉ & tính năng như OnlinePlayerActivity (vuốt sáng/âm lượng/tua, double tap +/-10s,
 * giữ 2.0x, khóa màn hình, PiP, tỉ lệ khung hình, xoay màn hình, tua -10m/-1m/+1m/+10m, chọn chất lượng)
 * + Mark Video, Download về máy, Kéo về Telegram Cloud.
 */
@OptIn(UnstableApi::class)
class BrowserPlayerActivity : ComponentActivity() {

    internal var exoPlayerInstance: ExoPlayer? = null

    companion object {
        private const val EXTRA_LOCAL_FILE = "local_file"

        fun launch(
            context: Context,
            videos: List<DetectedBrowserVideo>,
            initialIndex: Int = 0,
            localFilePath: String = ""
        ) {
            if (videos.isEmpty() && localFilePath.isBlank()) return
            BrowserPlayerSession.playlist = videos
            BrowserPlayerSession.initialIndex = initialIndex.coerceIn(0, (videos.size - 1).coerceAtLeast(0))
            BrowserPlayerSession.localFilePath = localFilePath
            val intent = Intent(context, BrowserPlayerActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_LOCAL_FILE, localFilePath)
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        hideSystemUI()

        setContent {
            TMPlayerTheme {
                BrowserPlayerScreen(
                    activity = this,
                    onClose = { finish() },
                    onToggleOrientation = { toggleOrientation() },
                    onEnterPip = { enterPip() }
                )
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && exoPlayerInstance?.isPlaying == true) {
            enterPip()
        }
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                enterPictureInPictureMode(PictureInPictureParams.Builder().build())
            }
        }
    }

    private fun hideSystemUI() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun toggleOrientation() {
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        exoPlayerInstance?.release()
        exoPlayerInstance = null
    }
}

private data class VideoQualityChoice(
    val label: String,
    val height: Int,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

@OptIn(UnstableApi::class)
@Composable
private fun BrowserPlayerScreen(
    activity: BrowserPlayerActivity,
    onClose: () -> Unit,
    onToggleOrientation: () -> Unit,
    onEnterPip: () -> Unit
) {
    val context = LocalContext.current
    val playlist = BrowserPlayerSession.playlist
    val localFilePath = BrowserPlayerSession.localFilePath

    if (playlist.isEmpty() && localFilePath.isBlank()) {
        onClose()
        return
    }

    LaunchedEffect(Unit) { BrowserStore.init(context) }

    var currentIndex by remember { mutableIntStateOf(BrowserPlayerSession.initialIndex) }
    val currentVideo = playlist.getOrNull(currentIndex) ?: DetectedBrowserVideo(
        url = localFilePath,
        title = File(localFilePath).name.ifBlank { "Video" }
    )
    val playUri = if (localFilePath.isNotBlank() && File(localFilePath).exists()) {
        File(localFilePath).toURI().toString()
    } else {
        currentVideo.url
    }

    val markedList by BrowserStore.markedVideosFlow.collectAsState()
    val isMarked = remember(markedList, currentVideo.url) {
        markedList.any { it.videoUrl == currentVideo.url }
    }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var isPlaying by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }

    var showControls by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isLocked by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var stripHeadersRetry by remember { mutableStateOf(false) }
    var preferSoftwareDecoder by remember { mutableStateOf(false) }

    var showQualitySheet by remember { mutableStateOf(false) }
    var showStreamsSheet by remember { mutableStateOf(false) }
    var showCloudPullSheet by remember { mutableStateOf(false) }
    var qualityChoices by remember { mutableStateOf<List<VideoQualityChoice>>(emptyList()) }
    var activeVideoHeight by remember { mutableIntStateOf(0) }

    // Gesture HUD states
    var brightnessLevel by remember { mutableFloatStateOf(-1f) }
    var volumeLevel by remember { mutableFloatStateOf(-1f) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubTargetMs by remember { mutableLongStateOf(0L) }
    var scrubDeltaMs by remember { mutableLongStateOf(0L) }
    var isHoldingSpeed by remember { mutableStateOf(false) }
    var doubleTapSeekSide by remember { mutableStateOf<Int?>(null) }
    var doubleTapSeekSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(brightnessLevel) {
        if (brightnessLevel >= 0f) {
            delay(1500)
            brightnessLevel = -1f
        }
    }
    LaunchedEffect(volumeLevel) {
        if (volumeLevel >= 0f) {
            delay(1500)
            volumeLevel = -1f
        }
    }
    LaunchedEffect(doubleTapSeekSeconds) {
        if (doubleTapSeekSeconds != 0) {
            delay(800)
            doubleTapSeekSide = null
            doubleTapSeekSeconds = 0
        }
    }
    LaunchedEffect(lastInteraction, showControls, isLocked, showQualitySheet, showStreamsSheet, showCloudPullSheet) {
        if (showControls && !isLocked && !showQualitySheet && !showStreamsSheet && !showCloudPullSheet) {
            delay(4500)
            if (System.currentTimeMillis() - lastInteraction >= 4000 && isPlaying) {
                showControls = false
            }
        }
    }

    val uaDefault = currentVideo.userAgent.ifBlank {
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }

    val httpSourceFactory = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(uaDefault)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
    }

    val cleanHttpSourceFactory = remember {
        DefaultHttpDataSource.Factory()
            .setUserAgent(uaDefault)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
    }

    val proxiedHttpFactory = remember { ProxiedBypassHttpDataSourceFactory(uaDefault) }

    val exoPlayer = remember {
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

        // NextRenderersFactory hỗ trợ cả giải mã phần cứng + FFmpeg software (H264 High@L5.1/High10, HEVC, AV1) tránh lỗi màn đen chỉ có tiếng
        val renderersFactory = NextRenderersFactory(context)
            .setExtensionRendererMode(
                if (preferSoftwareDecoder) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            )
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build().also {
                activity.exoPlayerInstance = it
            }
    }

    fun getScreenBrightness(): Float {
        val attr = activity.window.attributes.screenBrightness
        if (attr >= 0f) return attr
        return try {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (_: Exception) {
            0.5f
        }
    }

    fun setScreenBrightness(fraction: Float) {
        val clamped = fraction.coerceIn(0.02f, 1f)
        val lp = activity.window.attributes
        lp.screenBrightness = clamped
        activity.window.attributes = lp
        brightnessLevel = clamped
    }

    fun getScreenVolume(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return cur.toFloat() / max
    }

    fun setScreenVolume(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (clamped * max).roundToInt().coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        volumeLevel = clamped
    }

    LaunchedEffect(playUri, retryTrigger, stripHeadersRetry) {
        isLoading = true
        errorMessage = null
        activeVideoHeight = 0

        val ref = currentVideo.referer.ifBlank { currentVideo.pageUrl }
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "*/*"
        if (!stripHeadersRetry) {
            if (ref.isNotBlank()) {
                headers["Referer"] = ref
                runCatching {
                    val u = java.net.URI(ref)
                    headers["Origin"] = "${u.scheme}://${u.host}"
                }
            }
            if (currentVideo.cookies.isNotBlank()) {
                headers["Cookie"] = currentVideo.cookies
            }
        }
        val activeUa = currentVideo.userAgent.ifBlank { uaDefault }
        httpSourceFactory.setUserAgent(activeUa)
        cleanHttpSourceFactory.setUserAgent(activeUa)
        cleanHttpSourceFactory.setDefaultRequestProperties(mapOf("Accept" to "*/*"))
        httpSourceFactory.setDefaultRequestProperties(headers)
        proxiedHttpFactory.updateHeaders(activeUa, headers)

        val builder = MediaItem.Builder().setUri(playUri)
        when {
            currentVideo.isHls && !playUri.startsWith("file:") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            currentVideo.isDash && !playUri.startsWith("file:") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        val resumeMs = BrowserStore.getVideoResumeMs(context, currentVideo.url)
        if (resumeMs > 3_000L) {
            exoPlayer.setMediaItem(builder.build(), resumeMs)
        } else {
            exoPlayer.setMediaItem(builder.build())
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    // Tự phát hiện & khôi phục nếu audio chạy mà video bị màn đen (height == 0 sau 2.5s)
    LaunchedEffect(isPlaying, activeVideoHeight, playUri) {
        if (isPlaying && activeVideoHeight == 0 && localFilePath.isBlank()) {
            delay(2_600L)
            if (isPlaying && activeVideoHeight == 0) {
                val hasAnyVideoTrack = exoPlayer.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
                if (!hasAnyVideoTrack && currentIndex + 1 < playlist.size) {
                    currentIndex += 1
                } else if (!stripHeadersRetry) {
                    stripHeadersRetry = true
                    retryTrigger += 1
                }
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    BrowserStore.saveVideoResumeMs(
                        context,
                        currentVideo.url,
                        exoPlayer.currentPosition.coerceAtLeast(0L),
                        exoPlayer.duration.coerceAtLeast(0L)
                    )
                }
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.height > 0) {
                    activeVideoHeight = if (videoSize.width > 0) minOf(videoSize.width, videoSize.height) else videoSize.height
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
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
                qualityChoices = choices.distinctBy { it.height }.sortedByDescending { it.height }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isLoading = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED && currentIndex + 1 < playlist.size) {
                    currentIndex += 1
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isLoading = false
                errorMessage = "Không phát được video (${error.errorCodeName}). Có thể link hết hạn hoặc cần đổi luồng."
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            BrowserStore.saveVideoResumeMs(
                context,
                currentVideo.url,
                exoPlayer.currentPosition.coerceAtLeast(0L),
                exoPlayer.duration.coerceAtLeast(0L)
            )
            exoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isScrubbing) {
                currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            duration = exoPlayer.duration.coerceAtLeast(0L)
            delay(350)
        }
    }

    LaunchedEffect(isHoldingSpeed) {
        if (isHoldingSpeed) {
            delay(3000)
            isHoldingSpeed = false
            exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
        }
    }

    val config = LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screenWidthPx = with(density) { config.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)
    val screenHeightPx = with(density) { config.screenHeightDp.dp.toPx() }.coerceAtLeast(1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Video Surface + Gestures (identical to OnlinePlayerActivity)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isLocked) {
                    if (isLocked) return@pointerInput
                    var dragMode = 0
                    var initialSeekPos = 0L
                    detectDragGestures(
                        onDragStart = {
                            dragMode = 0
                            initialSeekPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        },
                        onDragEnd = {
                            if (dragMode == 3 && isScrubbing) {
                                exoPlayer.seekTo(scrubTargetMs)
                                currentPosition = scrubTargetMs
                            }
                            isScrubbing = false
                            dragMode = 0
                        },
                        onDragCancel = {
                            isScrubbing = false
                            dragMode = 0
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val (dx, dy) = dragAmount
                            val pos = change.position
                            if (dragMode == 0) {
                                if (abs(dx) > abs(dy) * 1.5f && abs(dx) > 12f) {
                                    dragMode = 3
                                    isScrubbing = true
                                } else if (abs(dy) > abs(dx) * 1.5f && abs(dy) > 12f) {
                                    dragMode = if (pos.x < screenWidthPx / 2f) 1 else 2
                                }
                            }
                            when (dragMode) {
                                1 -> {
                                    val delta = -dy / (screenHeightPx * 0.7f)
                                    setScreenBrightness(getScreenBrightness() + delta)
                                }
                                2 -> {
                                    val delta = -dy / (screenHeightPx * 0.7f)
                                    setScreenVolume(getScreenVolume() + delta)
                                }
                                3 -> {
                                    if (duration > 0L) {
                                        val baseRangeMs = (duration * 0.30f).coerceIn(180_000f, 2_700_000f)
                                        val velocityBoost = 1f + (abs(dx) / (screenWidthPx * 0.03f)).coerceIn(0f, 2.2f)
                                        val deltaMs = (dx / screenWidthPx * baseRangeMs * velocityBoost).toLong()
                                        initialSeekPos = (initialSeekPos + deltaMs).coerceIn(0L, duration)
                                        scrubTargetMs = initialSeekPos
                                        scrubDeltaMs = scrubTargetMs - currentPosition
                                        isScrubbing = true
                                    }
                                }
                            }
                        }
                    )
                }
                .pointerInput(isLocked) {
                    if (isLocked) return@pointerInput
                    detectTapGestures(
                        onTap = {
                            showControls = !showControls
                            lastInteraction = System.currentTimeMillis()
                        },
                        onDoubleTap = { offset ->
                            lastInteraction = System.currentTimeMillis()
                            when {
                                offset.x < screenWidthPx * 0.35f -> {
                                    doubleTapSeekSide = -1
                                    doubleTapSeekSeconds += 10
                                    val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                    exoPlayer.seekTo(target)
                                    currentPosition = target
                                }
                                offset.x > screenWidthPx * 0.65f -> {
                                    doubleTapSeekSide = 1
                                    doubleTapSeekSeconds += 10
                                    val dur = exoPlayer.duration
                                    val target = (exoPlayer.currentPosition + 10_000L).let { if (dur > 0) it.coerceAtMost(dur) else it }
                                    exoPlayer.seekTo(target)
                                    currentPosition = target
                                }
                                else -> if (isPlaying) exoPlayer.pause() else exoPlayer.play()
                            }
                        },
                        onLongPress = {
                            isHoldingSpeed = true
                            exoPlayer.playbackParameters = PlaybackParameters(2.0f)
                        }
                    )
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        this.resizeMode = resizeMode
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) view.player = exoPlayer
                    if (view.resizeMode != resizeMode) view.resizeMode = resizeMode
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Tone.accent, strokeWidth = 3.dp)
            }
        }

        // Brightness / Volume / Scrub / Double-Tap / 2.0x HUDs
        if (brightnessLevel >= 0f) {
            Box(
                Modifier.fillMaxHeight().align(Alignment.CenterStart).padding(start = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                BrowserLevelHud(TmIcons.Trailer, "${(brightnessLevel * 100).roundToInt()}%", brightnessLevel)
            }
        }
        if (volumeLevel >= 0f) {
            Box(
                Modifier.fillMaxHeight().align(Alignment.CenterEnd).padding(end = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                BrowserLevelHud(
                    if (volumeLevel <= 0f) TmIcons.VolumeOff else TmIcons.VolumeUp,
                    "${(volumeLevel * 100).roundToInt()}%",
                    volumeLevel
                )
            }
        }
        if (isScrubbing) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(formatBrowserTimeMs(scrubTargetMs), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    val sign = if (scrubDeltaMs >= 0) "+" else ""
                    Text(
                        "[$sign${formatBrowserTimeMs(abs(scrubDeltaMs))}] / ${formatBrowserTimeMs(duration)}",
                        color = Tone.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        if (doubleTapSeekSide != null && doubleTapSeekSeconds > 0) {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 48.dp),
                contentAlignment = if (doubleTapSeekSide == -1) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.28f)).padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Text(
                        if (doubleTapSeekSide == -1) "« $doubleTapSeekSeconds giây" else "$doubleTapSeekSeconds giây »",
                        color = Tone.accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        if (isHoldingSpeed) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text("2.0x  ▶▶", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Unlock button when locked
        if (isLocked) {
            AnimatedVisibility(
                visible = showControls,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.Black.copy(alpha = 0.75f))
                        .clickable {
                            isLocked = false
                            showControls = true
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(TmIcons.LockOpen, null, tint = Tone.accent, modifier = Modifier.size(18.dp))
                    Text("Chạm để mở khóa", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Error overlay
        if (errorMessage != null) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.88f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(TmIcons.Close, null, tint = Tone.caution, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(errorMessage!!, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BrowserPlayerPill("Thử lại", icon = TmIcons.Refresh) { retryTrigger += 1 }
                        if (playlist.size > 1) {
                            BrowserPlayerPill("Đổi luồng (${playlist.size})", icon = TmIcons.Episodes) { showStreamsSheet = true }
                        }
                    }
                }
            }
        }

        // Full Controls Overlay
        AnimatedVisibility(
            visible = showControls && !isLocked && errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.24f))) {
                // TOP BAR (Tối giản: Back + Tiêu đề bên trái; Khóa / PiP / Tỉ lệ / Xoay bên phải — không lặp nút bên dưới)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrowserPlayerBtn(icon = TmIcons.ArrowBack, size = 36.dp, onClick = onClose)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = currentVideo.title.ifBlank { "Browser Video" },
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subInfo = buildString {
                            append(currentVideo.formatBadge)
                            if (activeVideoHeight > 0) append(" • ${activeVideoHeight}p")
                            else if (currentVideo.qualityLabel.isNotBlank()) append(" • ${currentVideo.qualityLabel}")
                            val host = runCatching { android.net.Uri.parse(currentVideo.pageUrl).host }.getOrNull()
                            if (!host.isNullOrBlank()) append(" • $host")
                        }
                        Text(
                            text = subInfo,
                            color = Tone.accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Screen Lock
                    BrowserPlayerBtn(
                        icon = TmIcons.Lock,
                        size = 36.dp,
                        onClick = {
                            isLocked = true
                            showControls = false
                        }
                    )
                    Spacer(Modifier.width(8.dp))

                    // PiP
                    BrowserPlayerBtn(icon = TmIcons.PictureInPicture, size = 36.dp, onClick = onEnterPip)
                    Spacer(Modifier.width(8.dp))

                    // Aspect Ratio
                    BrowserPlayerBtn(
                        icon = TmIcons.AspectRatio,
                        size = 36.dp,
                        onClick = {
                            resizeMode = when (resizeMode) {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            lastInteraction = System.currentTimeMillis()
                        }
                    )
                    Spacer(Modifier.width(8.dp))

                    // Orientation
                    BrowserPlayerBtn(icon = TmIcons.Fullscreen, size = 36.dp, onClick = onToggleOrientation)
                }

                // CENTER CONTROLS
                val hasPrev = currentIndex > 0
                val hasNext = currentIndex + 1 < playlist.size
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (playlist.size > 1) {
                        BrowserPlayerBtn(
                            icon = TmIcons.SkipPrevious,
                            tint = if (hasPrev) Color.White else Color.White.copy(alpha = 0.35f),
                            size = 48.dp,
                            onClick = {
                                if (hasPrev) currentIndex -= 1
                                lastInteraction = System.currentTimeMillis()
                            }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.28f))
                            .border(1.dp, Color.White.copy(alpha = 0.32f), CircleShape)
                            .clickable {
                                if (isPlaying) exoPlayer.pause() else exoPlayer.play()
                                lastInteraction = System.currentTimeMillis()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) TmIcons.PauseSolid else TmIcons.PlaySolid,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    if (playlist.size > 1) {
                        BrowserPlayerBtn(
                            icon = TmIcons.SkipNext,
                            tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.35f),
                            size = 48.dp,
                            onClick = {
                                if (hasNext) currentIndex += 1
                                lastInteraction = System.currentTimeMillis()
                            }
                        )
                    }
                }

                // BOTTOM CONTROLS
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatBrowserTimeMs(currentPosition), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, modifier = Modifier.width(50.dp))
                        Slider(
                            value = if (duration > 0) (currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                            onValueChange = { frac ->
                                lastInteraction = System.currentTimeMillis()
                                if (duration > 0) {
                                    val target = (frac * duration).toLong()
                                    exoPlayer.seekTo(target)
                                    currentPosition = target
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Tone.accent,
                                activeTrackColor = Tone.accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                            )
                        )
                        Text(formatBrowserTimeMs(duration), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, modifier = Modifier.width(50.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrowserPlayerPill("-1m", drawableRes = R.drawable.ic_player_replay_1m) {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 60_000L).coerceAtLeast(0L))
                            lastInteraction = System.currentTimeMillis()
                        }
                        BrowserPlayerPill("+1m", drawableRes = R.drawable.ic_player_forward_1m) {
                            val dur = exoPlayer.duration
                            val target = exoPlayer.currentPosition + 60_000L
                            exoPlayer.seekTo(if (dur > 0) target.coerceAtMost(dur) else target)
                            lastInteraction = System.currentTimeMillis()
                        }

                        BrowserPlayerPill("${playbackSpeed}x") {
                            playbackSpeed = when (playbackSpeed) {
                                1.0f -> 1.25f
                                1.25f -> 1.5f
                                1.5f -> 2.0f
                                2.0f -> 0.75f
                                else -> 1.0f
                            }
                            exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                            lastInteraction = System.currentTimeMillis()
                        }

                        if (qualityChoices.size > 1) {
                            val activeQ = qualityChoices.firstOrNull { it.isSelected }?.label
                                ?: if (activeVideoHeight > 0) "${activeVideoHeight}p" else "Auto"
                            BrowserPlayerPill(activeQ, icon = TmIcons.Settings) {
                                showQualitySheet = true
                                lastInteraction = System.currentTimeMillis()
                            }
                        }

                        if (playlist.size > 1) {
                            BrowserPlayerPill("Luồng (${playlist.size})", icon = TmIcons.Episodes) {
                                showStreamsSheet = true
                                lastInteraction = System.currentTimeMillis()
                            }
                        }

                        BrowserPlayerPill(
                            text = if (isMarked) "Đã Mark" else "Mark",
                            icon = if (isMarked) TmIcons.Star else TmIcons.StarOutline
                        ) {
                            val marked = BrowserStore.toggleMarkVideo(context, currentVideo)
                            Toast.makeText(context, if (marked) "⭐ Đã đánh dấu video!" else "Đã bỏ đánh dấu", Toast.LENGTH_SHORT).show()
                            lastInteraction = System.currentTimeMillis()
                        }

                        if (localFilePath.isBlank()) {
                            BrowserPlayerPill("Tải về", icon = TmIcons.Download) {
                                BrowserDownloader.startDownload(context, currentVideo)
                                lastInteraction = System.currentTimeMillis()
                            }
                        }

                        BrowserPlayerPill("Kéo Tele", icon = TmIcons.Send) {
                            showCloudPullSheet = true
                            lastInteraction = System.currentTimeMillis()
                        }
                    }
                }
            }
        }

        // Quality selector sheet for multi-variant HLS/DASH
        if (showQualitySheet) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).clickable { showQualitySheet = false },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 360.dp).padding(24.dp).clickable(enabled = false) {},
                    color = Tone.surface,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Chọn chất lượng video", color = Tone.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Tone.surfaceHigh)
                                .clickable {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                        .build()
                                    showQualitySheet = false
                                }
                                .padding(12.dp)
                        ) {
                            Text("Tự động (Auto)", color = Tone.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        qualityChoices.forEach { q ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (q.isSelected) Tone.accent.copy(alpha = 0.18f) else Tone.surfaceHigh)
                                    .clickable {
                                        val grp = exoPlayer.currentTracks.groups.getOrNull(q.groupIndex)?.mediaTrackGroup
                                        if (grp != null) {
                                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                .buildUpon()
                                                .setOverrideForType(TrackSelectionOverride(grp, q.trackIndex))
                                                .build()
                                        }
                                        showQualitySheet = false
                                    }
                                    .padding(12.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(q.label, color = if (q.isSelected) Tone.accent else Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    if (q.isSelected) Icon(TmIcons.Check, null, tint = Tone.accent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Detected streams switcher sheet
        if (showStreamsSheet) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).clickable { showStreamsSheet = false },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 420.dp).heightIn(max = 420.dp).padding(24.dp).clickable(enabled = false) {},
                    color = Tone.surface,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Các luồng video trên trang (${playlist.size})", color = Tone.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(playlist) { idx, item ->
                                val active = idx == currentIndex
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) Tone.accent.copy(alpha = 0.18f) else Tone.surfaceHigh)
                                        .clickable {
                                            currentIndex = idx
                                            showStreamsSheet = false
                                        }
                                        .padding(10.dp)
                                ) {
                                    Column {
                                        Text(
                                            text = "${idx + 1}. ${item.title.ifBlank { item.formatBadge }} (${item.qualityLabel.ifBlank { item.formatBadge }})",
                                            color = if (active) Tone.accent else Tone.text,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.url,
                                            color = Tone.muted,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showCloudPullSheet) {
            BrowserCloudPullSheet(
                context = context,
                video = currentVideo,
                localFilePath = localFilePath,
                onDismiss = { showCloudPullSheet = false }
            )
        }
    }
}

@Composable
private fun BrowserLevelHud(icon: ImageVector, label: String, progress: Float) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = Tone.accent, modifier = Modifier.size(24.dp))
        Box(
            modifier = Modifier.width(6.dp).height(100.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(progress.coerceIn(0f, 1f)).background(Tone.accent))
        }
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BrowserPlayerBtn(
    icon: ImageVector,
    tint: Color = Color.White,
    size: Dp = 40.dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.25f))
            .border(0.8.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = tint.copy(alpha = tint.alpha * 0.9f), modifier = Modifier.size(size * 0.54f))
    }
}

@Composable
private fun BrowserPlayerPill(
    text: String,
    icon: ImageVector? = null,
    drawableRes: Int? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.26f))
            .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (drawableRes != null) {
            Icon(painterResource(drawableRes), null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(16.dp))
        } else if (icon != null) {
            Icon(icon, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(16.dp))
        }
        Text(text, color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

private fun formatBrowserTimeMs(timeMs: Long): String {
    if (timeMs <= 0L) return "00:00"
    val totalSec = timeMs / 1000L
    val sec = totalSec % 60L
    val min = (totalSec / 60L) % 60L
    val hrs = totalSec / 3600L
    return if (hrs > 0L) "%d:%02d:%02d".format(hrs, min, sec) else "%02d:%02d".format(min, sec)
}

/**
 * Định tuyến HTTP DataSource thông minh:
 * - Bỏ Referer/Origin khi tải segment từ Google/FIFE CDN (lh3.googleusercontent.com, ggpht.com...) để tránh HTTP 429/403.
 * - Các host khác nếu bật Vượt chặn nhà mạng (DoH + Anti-DPI) sẽ tự đi qua local bypass proxy để phát được CDN bị chặn (surrit.com, missav.ws...).
 */
@OptIn(UnstableApi::class)
private class HeaderRoutingDataSourceFactory(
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
private class HeaderRoutingDataSource(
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

    override fun getUri(): android.net.Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        active?.responseHeaders ?: emptyMap()

    override fun close() {
        runCatching { active?.close() }
        active = null
    }
}

@OptIn(UnstableApi::class)
private class ProxiedBypassHttpDataSourceFactory(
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
) : BaseDataSource(/* isNetwork = */ true) {

    private var connection: java.net.HttpURLConnection? = null
    private var inputStream: java.io.InputStream? = null
    private var currentDataSpec: DataSpec? = null
    private var opened = false
    private var bytesToRead: Long = C.LENGTH_UNSET.toLong()
    private var bytesRead: Long = 0L

    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        bytesRead = 0L
        transferInitializing(dataSpec)

        var url = java.net.URL(dataSpec.uri.toString())
        var redirects = 0
        var conn: java.net.HttpURLConnection
        while (true) {
            val proxy = BrowserBypassProxy.javaProxy()
            conn = (if (proxy != null) url.openConnection(proxy) else url.openConnection()) as java.net.HttpURLConnection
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
                if (loc.isNullOrBlank()) throw java.io.IOException("Redirect without Location ($code)")
                url = java.net.URL(url, loc)
                redirects++
            } else {
                break
            }
        }

        val code = conn.responseCode
        if (code < 200 || code >= 300) {
            conn.disconnect()
            throw java.io.IOException("HTTP $code for ${dataSpec.uri}")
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

    override fun getUri(): android.net.Uri? =
        connection?.url?.toString()?.let { android.net.Uri.parse(it) } ?: currentDataSpec?.uri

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
