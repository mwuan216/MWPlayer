package com.tmplayer.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.tmplayer.R
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ThemeChoice
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private enum class BrowserSheetMode {
    NONE,
    VIDEOS,
    TABS,
    LIBRARY,
    DOWNLOADS,
    ADBLOCK,
    MENU
}

private data class InlinePlayerOverlayRect(
    val leftNorm: Float,
    val topNorm: Float,
    val widthNorm: Float,
    val heightNorm: Float,
    val visible: Boolean = true
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BrowserPane(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val bottomChrome = LocalBottomChrome.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { BrowserStore.init(context) }

    val adBlockEnabled by BrowserStore.adBlockEnabledFlow.collectAsState()
    val darkWebEnabled by BrowserStore.darkWebEnabledFlow.collectAsState()
    val isAppDark = LocalDarkTheme.current
    val settingsStore = remember(context) { SettingsStore(context) }
    val themeChoice by settingsStore.themeChoice.collectAsState(initial = ThemeChoice.Default)
    val effectiveDarkWeb = isAppDark || darkWebEnabled
    val latestEffectiveDarkWeb by rememberUpdatedState(effectiveDarkWeb)
    val latestForceInvertWeb by rememberUpdatedState(darkWebEnabled)
    val desktopDefault by BrowserStore.desktopModeDefaultFlow.collectAsState()
    val autoPlayInApp by BrowserStore.autoPlayInAppFlow.collectAsState()
    val bypassBlockedSites by BrowserStore.bypassBlockedSitesFlow.collectAsState()
    val appBarVisible by BrowserStore.browserAppBarVisibleFlow.collectAsState()
    val searchEngine by BrowserStore.searchEngineFlow.collectAsState()
    val startupMode by BrowserStore.startupModeFlow.collectAsState()
    val totalBlockedAds by BrowserStore.totalBlockedAdsFlow.collectAsState()
    val dailyBlockedStats by BrowserStore.dailyBlockedStatsFlow.collectAsState()
    val adBlockerEngines by BrowserStore.adBlockerEnginesFlow.collectAsState()
    val shortcuts by BrowserStore.shortcutsFlow.collectAsState()
    val bookmarks by BrowserStore.bookmarksFlow.collectAsState()
    val history by BrowserStore.historyFlow.collectAsState()
    val markedVideos by BrowserStore.markedVideosFlow.collectAsState()
    val downloads by BrowserStore.downloadsFlow.collectAsState()

    val initialSession = remember {
        BrowserStore.init(context)
        BrowserStore.restoreInitialTabs(context, BrowserStore.desktopModeDefaultFlow.value)
    }
    val tabs = remember {
        mutableStateListOf<BrowserTabInfo>().apply { addAll(initialSession.first) }
    }
    var activeTabId by remember { mutableStateOf(initialSession.second) }
    val webViews = remember { mutableStateMapOf<String, WebView>() }

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    var urlBarText by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var isEditingUrl by remember { mutableStateOf(false) }
    var isImmersiveFullscreen by remember { mutableStateOf(false) }

    var activeSheet by remember { mutableStateOf(BrowserSheetMode.NONE) }
    var libraryTabIndex by remember { mutableIntStateOf(0) } // 0 = Marked Videos, 1 = Bookmarks, 2 = History
    var cloudPullTarget by remember { mutableStateOf<Pair<DetectedBrowserVideo, String>?>(null) }
    var editingShortcut by remember { mutableStateOf<BrowserShortcut?>(null) }
    var showAddShortcutDialog by remember { mutableStateOf(false) }

    var lastAutoLaunchAtMs by remember { mutableLongStateOf(0L) }
    var lastAutoLaunchUrl by remember { mutableStateOf("") }
    var inlinePlayerVideo by remember { mutableStateOf<DetectedBrowserVideo?>(null) }
    var inlinePlayerTabId by remember { mutableStateOf("") }
    var inlinePlayerPageUrl by remember { mutableStateOf("") }
    var inlinePlayerOpenedByUser by remember { mutableStateOf(false) }
    var inlinePlayerRects by remember { mutableStateOf<Map<String, InlinePlayerOverlayRect>>(emptyMap()) }
    var webBoxWidthPx by remember { mutableIntStateOf(0) }

    // Find in page
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }

    // Long-press link / download prompt
    var contextMenuTarget by remember { mutableStateOf<DetectedBrowserVideo?>(null) }
    var pendingDownloadPrompt by remember { mutableStateOf<DetectedBrowserVideo?>(null) }

    // HTML5 Fullscreen custom view
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activeTab.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                runCatching { webViews[activeTab.id]?.onResume() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun updateTab(tabId: String, transform: (BrowserTabInfo) -> BrowserTabInfo) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            tabs[idx] = transform(tabs[idx])
        }
    }

    fun recordDetectedVideo(tabId: String, video: DetectedBrowserVideo) {
        val cleanUrl = video.url.trim()
        val pageHost = runCatching { Uri.parse(video.pageUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (BrowserAdBlocker.isJunkVideoUrl(cleanUrl, pageHost)) return

        val isPrimary = video.score >= 100
        val computedScore = BrowserAdBlocker.scoreDetectedVideo(
            url = cleanUrl,
            mimeType = video.mimeType,
            qualityLabel = video.qualityLabel,
            fromPrimaryPlayer = isPrimary
        )
        val scoredVideo = video.copy(score = maxOf(video.score, computedScore))
        val newKey = BrowserAdBlocker.normalizeVideoDedupeKey(cleanUrl)

        updateTab(tabId) { tab ->
            val existing = tab.detectedVideos.firstOrNull {
                BrowserAdBlocker.normalizeVideoDedupeKey(it.url) == newKey
            }
            val mergedVideo = if (existing != null) {
                scoredVideo.copy(
                    title = scoredVideo.title.ifBlank { existing.title },
                    referer = if (scoredVideo.origin.isNotBlank() || existing.referer.isBlank()) scoredVideo.referer else existing.referer,
                    origin = scoredVideo.origin.ifBlank { existing.origin },
                    userAgent = scoredVideo.userAgent.ifBlank { existing.userAgent },
                    cookies = scoredVideo.cookies.ifBlank { existing.cookies },
                    mimeType = scoredVideo.mimeType.ifBlank { existing.mimeType },
                    qualityLabel = scoredVideo.qualityLabel.ifBlank { existing.qualityLabel },
                    thumbnailUrl = scoredVideo.thumbnailUrl.ifBlank { existing.thumbnailUrl },
                    score = maxOf(existing.score, scoredVideo.score)
                )
            } else {
                scoredVideo
            }

            val filtered = tab.detectedVideos.filterNot { item ->
                BrowserAdBlocker.normalizeVideoDedupeKey(item.url) == newKey
            }.toMutableList()

            // Náº¿u Ä‘Ã£ cÃ³ master/playlist m3u8 thÃ¬ khÃ´ng chÃ¨n thÃªm sub-variant chunklist cá»§a cÃ¹ng stream
            val hasMasterAlready = filtered.any {
                it.isHls && !BrowserAdBlocker.isSubVariantPlaylist(it.url)
            }
            if (hasMasterAlready && BrowserAdBlocker.isSubVariantPlaylist(cleanUrl) && !isPrimary) {
                return@updateTab tab
            }

            // Náº¿u video má»›i lÃ  master m3u8, loáº¡i bá» cÃ¡c sub-variant thá»«a
            val cleaned = if (mergedVideo.isHls && !BrowserAdBlocker.isSubVariantPlaylist(cleanUrl)) {
                filtered.filterNot { BrowserAdBlocker.isSubVariantPlaylist(it.url) }.toMutableList()
            } else {
                filtered
            }

            cleaned.add(mergedVideo)
            val ranked = cleaned
                .sortedWith(compareByDescending<DetectedBrowserVideo> { it.score }.thenByDescending { it.detectedAt })
                .take(12)
            tab.copy(detectedVideos = ranked)
        }
    }

    fun launchVideoInAppPlayer(tabId: String, directVideo: DetectedBrowserVideo?, requestFrameUrl: String) {
        val now = System.currentTimeMillis()
        if (now - lastAutoLaunchAtMs < 2400L) return

        fun performLaunch(chosen: DetectedBrowserVideo) {
            val ts = System.currentTimeMillis()
            if (ts - lastAutoLaunchAtMs < 2400L && chosen.url == lastAutoLaunchUrl) return
            lastAutoLaunchAtMs = ts
            lastAutoLaunchUrl = chosen.url
            val wv = webViews[tabId]
            BrowserWebViewRelay.attachWebView(wv)
            runCatching {
                wv?.evaluateJavascript(
                    "try{window.__tmSetInlinePlayerActive&&window.__tmSetInlinePlayerActive(true);window.__tmLocateAndAttachPlayer&&window.__tmLocateAndAttachPlayer(false);}catch(e){}",
                    null
                )
            }
            // Máº·c Ä‘á»‹nh má»Ÿ trÃ¬nh phÃ¡t tÃ­ch há»£p á»Ÿ cháº¿ Ä‘á»™ dá»c ghi Ä‘Ã¨ Ä‘Ãºng vá»‹ trÃ­ trÃ¬nh phÃ¡t web
            inlinePlayerOpenedByUser = false
            inlinePlayerVideo = chosen
            inlinePlayerTabId = tabId
            inlinePlayerPageUrl = tabs.firstOrNull { it.id == tabId }?.url.orEmpty()
        }

        fun pickExactPlayerVideo(candidates: List<DetectedBrowserVideo>, frameUrl: String): DetectedBrowserVideo? {
            if (candidates.isEmpty()) return null
            val frameHost = runCatching { Uri.parse(frameUrl).host?.lowercase().orEmpty() }.getOrDefault("")
            val sameFrame = if (frameUrl.isNotBlank()) {
                candidates.filter { v ->
                    v.referer.equals(frameUrl, ignoreCase = true) ||
                        (frameHost.isNotBlank() && runCatching { Uri.parse(v.referer).host?.lowercase() }.getOrNull() == frameHost)
                }
            } else emptyList()
            val pool = sameFrame.ifEmpty { candidates }
            return pool.firstOrNull { it.isHls && !BrowserAdBlocker.isSubVariantPlaylist(it.url) }
                ?: pool.firstOrNull { it.score >= 100 }
                ?: pool.first()
        }

        val currentTab = tabs.firstOrNull { it.id == tabId }
        if (directVideo != null && directVideo.url.startsWith("http", ignoreCase = true)) {
            val pageHost = runCatching { Uri.parse(directVideo.pageUrl).host?.lowercase().orEmpty() }.getOrDefault("")
            if (!BrowserAdBlocker.isJunkVideoUrl(directVideo.url, pageHost)) {
                val promoted = directVideo.copy(score = 300)
                recordDetectedVideo(tabId, promoted)
                val updated = tabs.firstOrNull { it.id == tabId }?.detectedVideos?.firstOrNull { it.url == directVideo.url } ?: promoted
                performLaunch(updated)
                return
            }
        }

        // MSE / blob stream: láº¥y Ä‘Ãºng luá»“ng thuá»™c frame cá»§a player gá»‘c trÃªn web
        val existing = pickExactPlayerVideo(currentTab?.detectedVideos.orEmpty(), requestFrameUrl)
        if (existing != null) {
            performLaunch(existing)
        } else {
            scope.launch {
                repeat(14) {
                    delay(160)
                    val ready = pickExactPlayerVideo(tabs.firstOrNull { it.id == tabId }?.detectedVideos.orEmpty(), requestFrameUrl)
                    if (ready != null) {
                        performLaunch(ready)
                        return@launch
                    }
                }
            }
        }
    }

    fun navigateTo(input: String, tabId: String = activeTab.id) {
        if (tabId == inlinePlayerTabId) {
            inlinePlayerVideo = null
        }
        inlinePlayerRects = inlinePlayerRects - tabId
        runCatching {
            webViews[tabId]?.evaluateJavascript(
                "try{window.__tmSetBypassHijack&&window.__tmSetBypassHijack(false,false);}catch(e){}",
                null
            )
        }
        val raw = input.trim()
        if (raw.isEmpty()) {
            updateTab(tabId) {
                it.copy(url = "", title = "Trang má»›i", isLoading = false, detectedVideos = emptyList(), blockedAdsCount = 0)
            }
            return
        }
        val targetUrl = resolveInputToUrl(raw, BrowserSearchEngine.Google)
        isEditingUrl = false
        focusManager.clearFocus()
        updateTab(tabId) {
            it.copy(url = targetUrl, isLoading = true, progress = 10, detectedVideos = emptyList(), blockedAdsCount = 0)
        }
        webViews[tabId]?.loadUrl(targetUrl)
    }

    fun openNewTab(initialUrl: String = "", incognito: Boolean = false) {
        val newTab = BrowserTabInfo(
            id = UUID.randomUUID().toString(),
            title = if (incognito) "Tab áº¨n danh" else "Trang má»›i",
            url = initialUrl,
            isIncognito = incognito,
            isDesktopMode = desktopDefault
        )
        tabs.add(newTab)
        activeTabId = newTab.id
        activeSheet = BrowserSheetMode.NONE
        if (initialUrl.isNotBlank()) {
            urlBarText = initialUrl
        }
    }

    fun closeTab(tabId: String) {
        webViews.remove(tabId)?.apply {
            stopLoading()
            loadUrl("about:blank")
            destroy()
        }
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            tabs.removeAt(idx)
        }
        if (tabs.isEmpty()) {
            val fresh = BrowserTabInfo(id = UUID.randomUUID().toString(), title = "Trang má»›i", url = "")
            tabs.add(fresh)
            activeTabId = fresh.id
        } else if (activeTabId == tabId) {
            activeTabId = tabs[idx.coerceAtMost(tabs.lastIndex)].id
        }
    }

    LaunchedEffect(activeTab.id, webViews[activeTab.id]) {
        BrowserWebViewRelay.attachWebView(webViews[activeTab.id])
    }

    val tabPersistSnapshot = remember(tabs.toList(), activeTabId) {
        activeTabId to tabs.map { "${it.id}|${it.url}|${it.title}|${it.isDesktopMode}|${it.isIncognito}" }
    }
    LaunchedEffect(tabPersistSnapshot) {
        delay(350)
        BrowserStore.saveTabsState(context, tabs.toList(), activeTabId)
    }

    // Cleanup all WebViews on dispose
    DisposableEffect(Unit) {
        onDispose {
            BrowserStore.saveTabsState(context, tabs.toList(), activeTabId)
            webViews.values.forEach { w ->
                runCatching {
                    w.stopLoading()
                    w.loadUrl("about:blank")
                    w.destroy()
                }
            }
            webViews.clear()
        }
    }

    // Intercept Back press when fullscreen, inline player, find bar open, app bar toggled, or WebView can go back
    val showInlinePlayer = inlinePlayerVideo != null && inlinePlayerTabId == activeTab.id && activeTab.url.isNotBlank()

    LaunchedEffect(activeTab.id, activeTab.url) {
        if (activeTab.id == inlinePlayerTabId && inlinePlayerVideo != null) {
            val prev = inlinePlayerPageUrl.substringBefore('#')
            val curr = activeTab.url.substringBefore('#')
            if (prev.isNotBlank() && curr.isNotBlank() && prev != curr) {
                inlinePlayerVideo = null
                inlinePlayerPageUrl = ""
                inlinePlayerRects = inlinePlayerRects - activeTab.id
            }
        }
    }

    // Äá»“ng bá»™ tráº¡ng thÃ¡i áº©n/hiá»‡n player cá»§a web vá»›i inline player
    LaunchedEffect(showInlinePlayer, activeTab.id) {
        val wv = webViews[activeTab.id]
        if (wv != null) {
            wv.evaluateJavascript(
                "try{window.__tmSetInlinePlayerActive&&window.__tmSetInlinePlayerActive($showInlinePlayer);${if (showInlinePlayer) "window.__tmLocateAndAttachPlayer&&window.__tmLocateAndAttachPlayer(true);" else ""}}catch(e){}",
                null
            )
        }
    }
    BackHandler(
        enabled = customFullscreenView != null ||
            showInlinePlayer ||
            isImmersiveFullscreen ||
            showFindBar ||
            appBarVisible ||
            activeTab.url.isNotBlank()
    ) {
        when {
            customFullscreenView != null -> {
                customViewCallback?.onCustomViewHidden()
                customFullscreenView = null
                customViewCallback = null
            }
            showInlinePlayer -> {
                inlinePlayerVideo = null
            }
            isImmersiveFullscreen -> {
                isImmersiveFullscreen = false
            }
            showFindBar -> {
                showFindBar = false
                findQuery = ""
                webViews[activeTab.id]?.clearMatches()
            }
            activeTab.url.isNotBlank() -> {
                val wv = webViews[activeTab.id]
                if (activeTab.id == inlinePlayerTabId) inlinePlayerVideo = null
                inlinePlayerRects = inlinePlayerRects - activeTab.id
                updateTab(activeTab.id) { it.copy(detectedVideos = emptyList()) }
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    navigateTo("")
                }
            }
            appBarVisible -> {
                BrowserStore.setBrowserAppBarVisible(false)
            }
        }
    }

    val activeDownloadCount = downloads.count {
        it.status == BrowserDownloadStatus.DOWNLOADING || it.status == BrowserDownloadStatus.QUEUED
    }
    val todayBlockedAds = dailyBlockedStats.lastOrNull()?.count ?: 0L
    val activeEnginesCount = adBlockerEngines.count { it.enabled }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tone.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (appBarVisible && !isImmersiveFullscreen) bottomChrome else 0.dp)
        ) {
            // 1. COMPACT TOP ADDRESS / SEARCH BAR (Single statusBarsPadding, no double top padding)
            if (!isImmersiveFullscreen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Tone.surface)
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // AdBlock Shield Pill -> Opens Samsung-style AdBlock Center
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (adBlockEnabled) Tone.accent.copy(alpha = 0.16f) else Tone.surfaceHigh
                                )
                                .border(
                                    0.6.dp,
                                    if (adBlockEnabled) Tone.accent.copy(alpha = 0.55f) else Tone.outline.copy(alpha = 0.3f),
                                    RoundedCornerShape(18.dp)
                                )
                                .clickable { activeSheet = BrowserSheetMode.ADBLOCK }
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(if (adBlockEnabled) "ðŸ›¡ï¸" else "âš ï¸", fontSize = 13.sp)
                            if (activeTab.blockedAdsCount > 0) {
                                Text(
                                    text = "${activeTab.blockedAdsCount}",
                                    color = if (adBlockEnabled) Tone.accent else Tone.muted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Address / Search Field
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (activeTab.isIncognito) Color(0xFF232030) else Tone.surfaceHigh)
                                .border(
                                    0.7.dp,
                                    if (activeTab.isIncognito) Color(0xFF9C7AFF).copy(alpha = 0.55f) else Tone.outline.copy(alpha = 0.38f),
                                    RoundedCornerShape(18.dp)
                                )
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                        if (activeTab.isIncognito) {
                            Text("ðŸ•µï¸", fontSize = 13.sp)
                        } else if (activeTab.url.startsWith("https://")) {
                            Icon(TmIcons.Lock, null, tint = Tone.accent, modifier = Modifier.size(14.dp))
                        } else {
                            Icon(TmIcons.Search, null, tint = Tone.muted, modifier = Modifier.size(15.dp))
                        }

                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (urlBarText.isEmpty()) {
                                Text(
                                    text = "Nháº­p URL hoáº·c tÃ¬m Google...",
                                    color = Tone.muted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = urlBarText,
                                onValueChange = {
                                    isEditingUrl = true
                                    urlBarText = it
                                },
                                singleLine = true,
                                textStyle = TextStyle(color = Tone.text, fontSize = 13.sp),
                                cursorBrush = SolidColor(Tone.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = { navigateTo(urlBarText) },
                                    onDone = { navigateTo(urlBarText) }
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (urlBarText.isNotEmpty() && isEditingUrl) {
                            Icon(
                                TmIcons.Close,
                                contentDescription = "XÃ³a",
                                tint = Tone.muted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { urlBarText = "" }
                            )
                        } else if (activeTab.url.isNotBlank()) {
                            val bookmarked = bookmarks.any { it.url.trimEnd('/') == activeTab.url.trimEnd('/') }
                            Icon(
                                imageVector = if (bookmarked) TmIcons.Star else TmIcons.StarOutline,
                                contentDescription = "Dáº¥u trang",
                                tint = if (bookmarked) Tone.accent else Tone.muted,
                                modifier = Modifier
                                    .size(17.dp)
                                    .clickable {
                                        val added = BrowserStore.toggleBookmark(context, activeTab.title, activeTab.url)
                                        Toast.makeText(
                                            context,
                                            if (added) "â­ ÄÃ£ lÆ°u dáº¥u trang" else "ÄÃ£ xÃ³a dáº¥u trang",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                            )
                        }
                    }

                        // Reload / Stop button
                        if (activeTab.url.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Tone.surfaceHigh)
                                    .clickable {
                                        val wv = webViews[activeTab.id]
                                        if (activeTab.isLoading) wv?.stopLoading() else wv?.reload()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (activeTab.isLoading) TmIcons.Close else TmIcons.Refresh,
                                    contentDescription = null,
                                    tint = Tone.text,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    // Find in page bar
                    if (showFindBar && activeTab.url.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Tone.surfaceHigh)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Tone.background)
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                if (findQuery.isEmpty()) {
                                    Text("TÃ¬m tá»« khÃ³a trÃªn trang...", color = Tone.muted, fontSize = 12.sp)
                                }
                                BasicTextField(
                                    value = findQuery,
                                    onValueChange = {
                                        findQuery = it
                                        webViews[activeTab.id]?.findAllAsync(it)
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Tone.text, fontSize = 12.sp),
                                    cursorBrush = SolidColor(Tone.accent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Icon(
                                TmIcons.ChevronUp,
                                null,
                                tint = Tone.text,
                                modifier = Modifier.size(22.dp).clickable { webViews[activeTab.id]?.findNext(false) }
                            )
                            Icon(
                                TmIcons.ChevronDown,
                                null,
                                tint = Tone.text,
                                modifier = Modifier.size(22.dp).clickable { webViews[activeTab.id]?.findNext(true) }
                            )
                            Icon(
                                TmIcons.Close,
                                null,
                                tint = Tone.muted,
                                modifier = Modifier.size(20.dp).clickable {
                                    showFindBar = false
                                    findQuery = ""
                                    webViews[activeTab.id]?.clearMatches()
                                }
                            )
                        }
                    }

                    // Loading progress bar
                    if (activeTab.isLoading && activeTab.progress in 1..99) {
                        LinearProgressIndicator(
                            progress = { activeTab.progress / 100f },
                            color = Tone.accent,
                            trackColor = Color.Transparent,
                            modifier = Modifier.fillMaxWidth().height(2.dp)
                        )
                    }
                }
            }

            // 2. MAIN CONTENT AREA (WebView or Start Page)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (activeTab.url.isBlank()) {
                    BrowserStartPage(
                        adBlockEnabled = adBlockEnabled,
                        todayBlockedAds = todayBlockedAds,
                        totalBlockedAds = totalBlockedAds,
                        activeEnginesCount = activeEnginesCount,
                        completedDownloadsCount = downloads.count { it.status == BrowserDownloadStatus.COMPLETED },
                        shortcuts = shortcuts,
                        bookmarks = bookmarks,
                        markedVideos = markedVideos,
                        onNavigate = { navigateTo(it) },
                        onPlayMarked = { mv ->
                            BrowserPlayerActivity.launch(context, listOf(mv.toDetectedVideo()), 0)
                        },
                        onOpenMarkedSheet = {
                            libraryTabIndex = 0
                            activeSheet = BrowserSheetMode.LIBRARY
                        },
                        onOpenDownloads = { activeSheet = BrowserSheetMode.DOWNLOADS },
                        onOpenAdBlockSheet = { activeSheet = BrowserSheetMode.ADBLOCK },
                        onAddShortcut = { showAddShortcutDialog = true },
                        onEditShortcut = { editingShortcut = it },
                        onDeleteShortcut = { BrowserStore.deleteShortcut(context, it.id) }
                    )
                } else {
                    val density = LocalDensity.current
                    val activeRect = inlinePlayerRects[activeTab.id]
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            .onSizeChanged { webBoxWidthPx = it.width }
                    ) {
                        // Render active WebView (kept per tab in webViews map)
                        key(activeTab.id, activeTab.isDesktopMode, activeTab.isIncognito) {
                            AndroidView(
                                factory = { ctx ->
                                    (webViews[activeTab.id]?.also { existing ->
                                        (existing.parent as? ViewGroup)?.removeView(existing)
                                    }) ?: createConfiguredWebView(
                                        context = ctx,
                                        tabId = activeTab.id,
                                        initialUrl = activeTab.url,
                                        isIncognito = activeTab.isIncognito,
                                        isDesktopMode = activeTab.isDesktopMode,
                                        adBlockEnabledProvider = { BrowserStore.adBlockEnabledFlow.value },
                                        darkWebEnabledProvider = { latestEffectiveDarkWeb },
                                        forceInvertWebProvider = { latestForceInvertWeb },
                                        autoPlayInAppProvider = { BrowserStore.autoPlayInAppFlow.value },
                                        inlinePlayerActiveProvider = {
                                            inlinePlayerVideo != null && inlinePlayerTabId == activeTab.id
                                        },
                                        onTabUpdate = { fn -> updateTab(activeTab.id, fn) },
                                        onVideoDetected = { vid -> recordDetectedVideo(activeTab.id, vid) },
                                        onVideoPlayRequested = { vid, frameUrl ->
                                            launchVideoInAppPlayer(activeTab.id, vid, frameUrl)
                                        },
                                        onPlayerRectChanged = { rect ->
                                            inlinePlayerRects = inlinePlayerRects + (activeTab.id to rect)
                                        },
                                        onAdBlocked = {
                                            BrowserStore.incrementBlockedAds(ctx)
                                            updateTab(activeTab.id) { it.copy(blockedAdsCount = it.blockedAdsCount + 1) }
                                        },
                                        onDownloadRequested = { dlVideo ->
                                            pendingDownloadPrompt = dlVideo
                                        },
                                        onLongPressUrl = { hitVideo ->
                                            contextMenuTarget = hitVideo
                                        },
                                        onOpenPopupUrl = { url -> openNewTab(url, activeTab.isIncognito) },
                                        onShowFullscreen = { v, cb ->
                                            customFullscreenView = v
                                            customViewCallback = cb
                                        },
                                        onHideFullscreen = {
                                            customFullscreenView = null
                                            customViewCallback = null
                                        },
                                        onUrlLoaded = { loadedUrl, loadedTitle ->
                                            if (!isEditingUrl) urlBarText = loadedUrl
                                            if (!activeTab.isIncognito) {
                                                BrowserStore.recordHistory(ctx, loadedTitle, loadedUrl)
                                            }
                                        }
                                    ).also { webViews[activeTab.id] = it }
                                },
                                update = { wv ->
                                    val targetUa = if (activeTab.isDesktopMode) DESKTOP_UA else MOBILE_UA
                                    if (wv.settings.userAgentString != targetUa) {
                                        wv.settings.userAgentString = targetUa
                                        wv.settings.useWideViewPort = true
                                        wv.settings.loadWithOverviewMode = activeTab.isDesktopMode
                                        wv.reload()
                                    }
                                    applyDarkWebSetting(wv, effectiveDarkWeb, darkWebEnabled)
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // TrÃ¬nh phÃ¡t dá»c tÃ­ch há»£p phá»§ trá»±c tiáº¿p lÃªn Ä‘Ãºng khung player cá»§a web (khÃ´ng tÃ¡ch rá»i, khÃ´ng duplicate)
                        val activeInlineVideo = inlinePlayerVideo
                        if (showInlinePlayer && activeInlineVideo != null) {
                            val hasMatchedSlot = activeRect != null &&
                                activeRect.visible &&
                                webBoxWidthPx > 0 &&
                                activeRect.widthNorm > 0.25f &&
                                activeRect.heightNorm > 0.12f

                            val overlayModifier = if (hasMatchedSlot && activeRect != null) {
                                val xPx = (activeRect.leftNorm * webBoxWidthPx).roundToInt()
                                val yPx = (activeRect.topNorm * webBoxWidthPx).roundToInt()
                                val wDp = with(density) { (activeRect.widthNorm * webBoxWidthPx).toDp() }
                                val hDp = with(density) { (activeRect.heightNorm * webBoxWidthPx).toDp() }
                                Modifier
                                    .offset { IntOffset(xPx, yPx) }
                                    .width(wDp)
                                    .height(hDp)
                            } else {
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                            }

                            InlineBrowserVideoPlayer(
                                video = activeInlineVideo,
                                markedVideos = markedVideos,
                                allowAutoWebFallback = !inlinePlayerOpenedByUser,
                                modifier = overlayModifier,
                                onToggleMark = { video ->
                                    val added = BrowserStore.toggleMarkVideo(context, video)
                                    Toast.makeText(
                                        context,
                                        if (added) "â­ ÄÃ£ Ä‘Ã¡nh dáº¥u video!" else "ÄÃ£ bá» Ä‘Ã¡nh dáº¥u",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onDownload = { video -> BrowserDownloader.startDownload(context, video) },
                                onPullTele = { video -> cloudPullTarget = video to "" },
                                onExpandFullscreen = { posMs ->
                                    val snap = activeInlineVideo
                                    val wv = webViews[activeTab.id]
                                    BrowserWebViewRelay.attachWebView(wv)
                                    inlinePlayerVideo = null
                                    wv?.evaluateJavascript(
                                        "try{window.__tmSetInlinePlayerActive&&window.__tmSetInlinePlayerActive(true);}catch(e){}",
                                        null
                                    )
                                    BrowserPlayerActivity.launch(
                                        context = context,
                                        videos = listOf(snap),
                                        initialIndex = 0,
                                        startPositionMs = posMs
                                    )
                                },
                                onFallbackToWebPlayer = { reason ->
                                    val wv = webViews[activeTab.id]
                                    inlinePlayerVideo = null
                                    wv?.evaluateJavascript(
                                        "try{window.__tmSetInlinePlayerActive&&window.__tmSetInlinePlayerActive(false);window.__tmSetBypassHijack&&window.__tmSetBypassHijack(true,true);}catch(e){}",
                                        null
                                    )
                                    val msg = if (reason == "thá»§ cÃ´ng") {
                                        "Äang phÃ¡t báº±ng trÃ¬nh phÃ¡t Web"
                                    } else {
                                        "Trang web cháº·n trÃ¬nh phÃ¡t ngoÃ i ($reason) â€¢ Äang phÃ¡t trÃªn trÃ¬nh phÃ¡t Web"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                },
                                onClose = {
                                    inlinePlayerVideo = null
                                    webViews[activeTab.id]?.evaluateJavascript(
                                        "try{window.__tmSetInlinePlayerActive&&window.__tmSetInlinePlayerActive(false);window.__tmSetBypassHijack&&window.__tmSetBypassHijack(true,false);}catch(e){}",
                                        null
                                    )
                                }
                            )
                        }
                    }
                }

                // Floating Detected Videos Pill (Sniffer) - áº©n khi trÃ¬nh phÃ¡t dá»c Ä‘ang má»Ÿ
                val detectedCount = activeTab.detectedVideos.size
                androidx.compose.animation.AnimatedVisibility(
                    visible = detectedCount > 0 && activeTab.url.isNotBlank() && !showInlinePlayer,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp, start = 16.dp, end = 16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(Tone.accent)
                            .clickable {
                                val firstVid = activeTab.detectedVideos.firstOrNull()
                                if (firstVid != null) {
                                    inlinePlayerOpenedByUser = true
                                    inlinePlayerVideo = firstVid
                                    inlinePlayerTabId = activeTab.id
                                    inlinePlayerPageUrl = activeTab.url
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(TmIcons.PlaySolid, null, tint = Tone.onAccent, modifier = Modifier.size(15.dp))
                        Text(
                            text = "PhÃ¡t báº±ng App Player â€¢ Mark / Táº£i",
                            color = Tone.onAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Restore bar pill when in immersive fullscreen mode
                if (isImmersiveFullscreen) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 8.dp, end = 10.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.65f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                            .clickable { isImmersiveFullscreen = false }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(TmIcons.FullscreenExit, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // 3. COMPACT BOTTOM BROWSER NAVIGATION BAR
            if (!isImmersiveFullscreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Tone.surface)
                        .border(0.5.dp, Tone.outline.copy(alpha = 0.22f))
                        .then(if (!appBarVisible) Modifier.navigationBarsPadding() else Modifier)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Toggle TMPlayer floating bottom tabs bar (Phim / Drama / AV / Chats)
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (appBarVisible) Tone.accent else Tone.surfaceHigh)
                            .clickable { BrowserStore.setBrowserAppBarVisible(!appBarVisible) }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (appBarVisible) "áº¨n Tabs" else "Tabs App",
                            color = if (appBarVisible) Tone.onAccent else Tone.text,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    BrowserToolbarBtn(
                        icon = TmIcons.ArrowBack,
                        enabled = activeTab.url.isNotBlank(),
                        onClick = {
                            val wv = webViews[activeTab.id]
                            if (activeTab.id == inlinePlayerTabId) inlinePlayerVideo = null
                            inlinePlayerRects = inlinePlayerRects - activeTab.id
                            updateTab(activeTab.id) { it.copy(detectedVideos = emptyList()) }
                            if (wv != null && wv.canGoBack()) {
                                wv.goBack()
                            } else {
                                navigateTo("")
                            }
                        }
                    )
                    BrowserToolbarBtn(
                        icon = TmIcons.ArrowForward,
                        enabled = activeTab.url.isNotBlank() && activeTab.canGoForward,
                        onClick = {
                            if (activeTab.id == inlinePlayerTabId) inlinePlayerVideo = null
                            inlinePlayerRects = inlinePlayerRects - activeTab.id
                            updateTab(activeTab.id) { it.copy(detectedVideos = emptyList()) }
                            webViews[activeTab.id]?.goForward()
                        }
                    )
                    BrowserToolbarBtn(
                        icon = TmIcons.Home,
                        enabled = true,
                        onClick = {
                            isEditingUrl = false
                            urlBarText = ""
                            navigateTo("")
                        }
                    )
                    // Tabs count pill
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.4.dp, Tone.text.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                            .clickable { activeSheet = BrowserSheetMode.TABS },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${tabs.size}",
                            color = Tone.text,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    BrowserToolbarBadgeBtn(
                        icon = TmIcons.MoreVert,
                        badgeCount = activeTab.detectedVideos.size.takeIf { it > 0 } ?: activeDownloadCount,
                        highlighted = activeTab.detectedVideos.isNotEmpty() || activeDownloadCount > 0,
                        onClick = { activeSheet = BrowserSheetMode.MENU }
                    )
                }
            }
        }

        // HTML5 Fullscreen video overlay
        if (customFullscreenView != null) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        val v = customFullscreenView!!
                        (v.parent as? ViewGroup)?.removeView(v)
                        addView(v, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    // ======================== SHEETS & DIALOGS ========================

    when (activeSheet) {
        BrowserSheetMode.VIDEOS -> {
            BrowserDetectedVideosSheet(
                videos = activeTab.detectedVideos,
                markedVideos = markedVideos,
                onPlay = { idx ->
                    activeSheet = BrowserSheetMode.NONE
                    val chosen = activeTab.detectedVideos.getOrNull(idx)
                    if (chosen != null) {
                        BrowserPlayerActivity.launch(context, listOf(chosen), 0)
                    }
                },
                onToggleMark = { video ->
                    val added = BrowserStore.toggleMarkVideo(context, video)
                    Toast.makeText(context, if (added) "â­ ÄÃ£ Ä‘Ã¡nh dáº¥u video!" else "ÄÃ£ bá» Ä‘Ã¡nh dáº¥u", Toast.LENGTH_SHORT).show()
                },
                onDownload = { video ->
                    BrowserDownloader.startDownload(context, video)
                },
                onPullTele = { video ->
                    activeSheet = BrowserSheetMode.NONE
                    cloudPullTarget = video to ""
                },
                onCopyUrl = { video ->
                    copyToClipboard(context, video.url)
                    Toast.makeText(context, "ÄÃ£ sao chÃ©p link video", Toast.LENGTH_SHORT).show()
                },
                onDismiss = { activeSheet = BrowserSheetMode.NONE }
            )
        }
        BrowserSheetMode.TABS -> {
            BrowserTabsSheet(
                tabs = tabs,
                activeTabId = activeTab.id,
                onSelectTab = { id ->
                    activeTabId = id
                    urlBarText = tabs.firstOrNull { it.id == id }?.url.orEmpty()
                    activeSheet = BrowserSheetMode.NONE
                },
                onCloseTab = { closeTab(it) },
                onNewNormalTab = { openNewTab("", incognito = false) },
                onNewIncognitoTab = { openNewTab("", incognito = true) },
                onDismiss = { activeSheet = BrowserSheetMode.NONE }
            )
        }
        BrowserSheetMode.LIBRARY -> {
            BrowserLibrarySheet(
                selectedTab = libraryTabIndex,
                onSelectTab = { libraryTabIndex = it },
                markedVideos = markedVideos,
                bookmarks = bookmarks,
                history = history,
                onPlayMarked = { mv ->
                    activeSheet = BrowserSheetMode.NONE
                    BrowserPlayerActivity.launch(context, listOf(mv.toDetectedVideo()), 0)
                },
                onDownloadMarked = { mv ->
                    BrowserDownloader.startDownload(context, mv.toDetectedVideo(), mv.title)
                },
                onPullMarkedTele = { mv ->
                    activeSheet = BrowserSheetMode.NONE
                    cloudPullTarget = mv.toDetectedVideo() to ""
                },
                onRemoveMarked = { mv -> BrowserStore.removeMarkedVideo(context, mv.videoUrl) },
                onOpenUrl = { url ->
                    activeSheet = BrowserSheetMode.NONE
                    navigateTo(url)
                },
                onRemoveBookmark = { bm -> BrowserStore.removeBookmark(context, bm.url) },
                onClearHistory = { BrowserStore.clearHistory(context) },
                onDismiss = { activeSheet = BrowserSheetMode.NONE }
            )
        }
        BrowserSheetMode.DOWNLOADS -> {
            BrowserDownloadsSheet(
                downloads = downloads,
                onPlayOffline = { item ->
                    activeSheet = BrowserSheetMode.NONE
                    val v = DetectedBrowserVideo(url = item.url, title = item.title, referer = item.referer)
                    BrowserPlayerActivity.launch(context, listOf(v), 0, localFilePath = item.filePath)
                },
                onPullTele = { item ->
                    activeSheet = BrowserSheetMode.NONE
                    val v = DetectedBrowserVideo(url = item.url, title = item.title, referer = item.referer)
                    cloudPullTarget = v to item.filePath
                },
                onCancel = { BrowserDownloader.cancelDownload(context, it.id) },
                onDelete = { BrowserDownloader.deleteDownload(context, it) },
                onDismiss = { activeSheet = BrowserSheetMode.NONE }
            )
        }
        BrowserSheetMode.ADBLOCK -> {
            BrowserAdBlockSheet(
                adBlockEnabled = adBlockEnabled,
                todayBlockedAds = todayBlockedAds,
                totalBlockedAds = totalBlockedAds,
                dailyStats = dailyBlockedStats,
                engines = adBlockerEngines,
                totalRuleCount = BrowserAdBlocker.getTotalActiveRuleCount(),
                onToggleMaster = {
                    BrowserStore.setAdBlockEnabled(context, !adBlockEnabled)
                    webViews[activeTab.id]?.reload()
                },
                onToggleEngine = { engId ->
                    BrowserStore.toggleAdBlockerEngine(context, engId)
                    Toast.makeText(context, "ÄÃ£ cáº­p nháº­t bá»™ lá»c quáº£ng cÃ¡o", Toast.LENGTH_SHORT).show()
                },
                onRefreshFilters = {
                    BrowserAdBlocker.initAndSync(context, forceRefresh = true)
                    Toast.makeText(context, "Äang táº£i má»›i dá»¯ liá»‡u cÃ¡c bá»™ lá»c...", Toast.LENGTH_SHORT).show()
                },
                onDismiss = { activeSheet = BrowserSheetMode.NONE }
            )
        }
        BrowserSheetMode.MENU -> {
            BrowserMenuSheet(
                themeChoice = themeChoice,
                adBlockEnabled = adBlockEnabled,
                activeEnginesCount = activeEnginesCount,
                totalBlockedAds = totalBlockedAds,
                autoPlayInApp = autoPlayInApp,
                bypassBlockedSites = bypassBlockedSites,
                isDesktopMode = activeTab.isDesktopMode,
                darkWebEnabled = darkWebEnabled,
                isImmersiveFullscreen = isImmersiveFullscreen,
                appBarVisible = appBarVisible,
                startupMode = startupMode,
                hasActivePage = activeTab.url.isNotBlank(),
                detectedVideosCount = activeTab.detectedVideos.size,
                markedCount = markedVideos.size,
                activeDownloadCount = activeDownloadCount,
                onSelectTheme = { choice ->
                    scope.launch {
                        settingsStore.setThemeChoice(choice)
                    }
                },
                onOpenAdBlockCenter = { activeSheet = BrowserSheetMode.ADBLOCK },
                onOpenDetectedVideos = {
                    if (activeTab.detectedVideos.isNotEmpty()) {
                        activeSheet = BrowserSheetMode.VIDEOS
                    } else {
                        Toast.makeText(context, "ChÆ°a phÃ¡t hiá»‡n link video trÃªn trang nÃ y", Toast.LENGTH_SHORT).show()
                    }
                },
                onToggleAutoPlayInApp = { BrowserStore.setAutoPlayInApp(context, !autoPlayInApp) },
                onToggleBypassBlocked = {
                    val next = !bypassBlockedSites
                    BrowserStore.setBypassBlockedSites(context, next)
                    Toast.makeText(
                        context,
                        if (next) "ðŸŒ ÄÃ£ báº­t VÆ°á»£t cháº·n nhÃ  máº¡ng (khÃ´ng cáº§n VPN)" else "ÄÃ£ táº¯t VÆ°á»£t cháº·n nhÃ  máº¡ng",
                        Toast.LENGTH_SHORT
                    ).show()
                    webViews[activeTab.id]?.reload()
                },
                onSelectStartupMode = { mode ->
                    BrowserStore.setStartupMode(context, mode)
                },
                onToggleDesktop = {
                    val next = !activeTab.isDesktopMode
                    updateTab(activeTab.id) { it.copy(isDesktopMode = next) }
                    BrowserStore.setDesktopModeDefault(context, next)
                    activeSheet = BrowserSheetMode.NONE
                },
                onToggleDarkWeb = {
                    val next = !darkWebEnabled
                    BrowserStore.setDarkWebEnabled(context, next)
                    webViews.values.forEach { applyDarkWebSetting(it, isAppDark || next, next) }
                },
                onToggleFullscreen = {
                    isImmersiveFullscreen = !isImmersiveFullscreen
                    activeSheet = BrowserSheetMode.NONE
                },
                onToggleAppBar = {
                    BrowserStore.setBrowserAppBarVisible(!appBarVisible)
                    activeSheet = BrowserSheetMode.NONE
                },
                onFindInPage = {
                    activeSheet = BrowserSheetMode.NONE
                    showFindBar = true
                },
                onOpenDownloads = { activeSheet = BrowserSheetMode.DOWNLOADS },
                onOpenLibrary = {
                    libraryTabIndex = 0
                    activeSheet = BrowserSheetMode.LIBRARY
                },
                onCopyPageUrl = {
                    if (activeTab.url.isNotBlank()) {
                        copyToClipboard(context, activeTab.url)
                        Toast.makeText(context, "ÄÃ£ sao chÃ©p Ä‘á»‹a chá»‰ trang", Toast.LENGTH_SHORT).show()
                    }
                    activeSheet = BrowserSheetMode.NONE
                },
                onClearCacheAndCookies = {
                    webViews.values.forEach { it.clearCache(true) }
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    Toast.makeText(context, "ðŸ§¹ ÄÃ£ xÃ³a cache & cookies trÃ¬nh duyá»‡t", Toast.LENGTH_SHORT).show()
                    activeSheet = BrowserSheetMode.NONE
                },
                onDismiss = { activeSheet = BrowserSheetMode.NONE }
            )
        }
        BrowserSheetMode.NONE -> {}
    }

    if (showAddShortcutDialog) {
        BrowserShortcutEditorDialog(
            initial = null,
            onSave = { title, url, emoji ->
                BrowserStore.addShortcut(context, title, url, emoji)
                showAddShortcutDialog = false
            },
            onDelete = null,
            onDismiss = { showAddShortcutDialog = false }
        )
    }

    editingShortcut?.let { target ->
        BrowserShortcutEditorDialog(
            initial = target,
            onSave = { title, url, emoji ->
                BrowserStore.updateShortcut(context, target.id, title, url, emoji)
                editingShortcut = null
            },
            onDelete = {
                BrowserStore.deleteShortcut(context, target.id)
                editingShortcut = null
            },
            onDismiss = { editingShortcut = null }
        )
    }

    // Long-press link / media context dialog
    contextMenuTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { contextMenuTarget = null },
            containerColor = Tone.surface,
            title = {
                Text(
                    text = target.title.ifBlank { "TÃ¹y chá»n liÃªn káº¿t" },
                    color = Tone.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.url, color = Tone.muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BrowserDialogAction("Má»Ÿ trong tab má»›i", TmIcons.OpenExternal) {
                        val u = target.url
                        contextMenuTarget = null
                        openNewTab(u, activeTab.isIncognito)
                    }
                    BrowserDialogAction("PhÃ¡t trong Video Player", TmIcons.PlaySolid) {
                        val v = target
                        contextMenuTarget = null
                        BrowserPlayerActivity.launch(context, listOf(v), 0)
                    }
                    BrowserDialogAction("â­ Mark video / lÆ°u link", TmIcons.Star) {
                        BrowserStore.toggleMarkVideo(context, target)
                        Toast.makeText(context, "â­ ÄÃ£ Ä‘Ã¡nh dáº¥u!", Toast.LENGTH_SHORT).show()
                        contextMenuTarget = null
                    }
                    BrowserDialogAction("â¬‡ Táº£i vá» mÃ¡y", TmIcons.Download) {
                        BrowserDownloader.startDownload(context, target)
                        contextMenuTarget = null
                    }
                    BrowserDialogAction("â˜ï¸ KÃ©o vá» Telegram", TmIcons.Send) {
                        val v = target
                        contextMenuTarget = null
                        cloudPullTarget = v to ""
                    }
                    BrowserDialogAction("Sao chÃ©p liÃªn káº¿t", TmIcons.Copy) {
                        copyToClipboard(context, target.url)
                        Toast.makeText(context, "ÄÃ£ sao chÃ©p", Toast.LENGTH_SHORT).show()
                        contextMenuTarget = null
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { contextMenuTarget = null }) {
                    Text("ÄÃ³ng", color = Tone.accent)
                }
            }
        )
    }

    // DownloadListener intercept dialog
    pendingDownloadPrompt?.let { dl ->
        AlertDialog(
            onDismissRequest = { pendingDownloadPrompt = null },
            containerColor = Tone.surface,
            title = { Text("Táº£i hoáº·c PhÃ¡t video?", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(dl.title.ifBlank { dl.url }, color = Tone.text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BrowserDialogAction("â–¶ PhÃ¡t ngay trong Player", TmIcons.PlaySolid) {
                        pendingDownloadPrompt = null
                        BrowserPlayerActivity.launch(context, listOf(dl), 0)
                    }
                    BrowserDialogAction("â¬‡ Táº£i xuá»‘ng mÃ¡y", TmIcons.Download) {
                        pendingDownloadPrompt = null
                        BrowserDownloader.startDownload(context, dl)
                    }
                    BrowserDialogAction("â˜ï¸ KÃ©o vá» Telegram Cloud", TmIcons.Send) {
                        pendingDownloadPrompt = null
                        cloudPullTarget = dl to ""
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingDownloadPrompt = null }) {
                    Text("Há»§y", color = Tone.muted)
                }
            }
        )
    }

    cloudPullTarget?.let { (video, localPath) ->
        BrowserCloudPullSheet(
            context = context,
            video = video,
            localFilePath = localPath,
            onDismiss = { cloudPullTarget = null }
        )
    }
}

// =========================================================================
// START PAGE & UI HELPERS
// =========================================================================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserStartPage(
    adBlockEnabled: Boolean,
    todayBlockedAds: Long,
    totalBlockedAds: Long,
    activeEnginesCount: Int,
    completedDownloadsCount: Int,
    shortcuts: List<BrowserShortcut>,
    bookmarks: List<BrowserBookmark>,
    markedVideos: List<MarkedBrowserVideo>,
    onNavigate: (String) -> Unit,
    onPlayMarked: (MarkedBrowserVideo) -> Unit,
    onOpenMarkedSheet: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenAdBlockSheet: () -> Unit,
    onAddShortcut: () -> Unit,
    onEditShortcut: (BrowserShortcut) -> Unit,
    onDeleteShortcut: (BrowserShortcut) -> Unit
) {
    var quickQuery by remember { mutableStateOf("") }
    var isEditingShortcuts by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("TrÃ¬nh duyá»‡t Web", color = Tone.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                // Quick search bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(23.dp))
                        .background(Tone.surfaceHigh)
                        .border(0.7.dp, Tone.outline.copy(alpha = 0.4f), RoundedCornerShape(23.dp))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(TmIcons.Search, null, tint = Tone.accent, modifier = Modifier.size(18.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (quickQuery.isEmpty()) {
                            Text(
                                "TÃ¬m kiáº¿m vá»›i Google hoáº·c nháº­p URL...",
                                color = Tone.muted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = quickQuery,
                            onValueChange = { quickQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Tone.text, fontSize = 14.sp),
                            cursorBrush = SolidColor(Tone.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                if (quickQuery.isNotBlank()) onNavigate(quickQuery)
                            }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (quickQuery.isNotBlank()) {
                        Text(
                            "Äi",
                            color = Tone.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { onNavigate(quickQuery) }
                        )
                    }
                }
            }
        }

        // AdBlock & Downloads status strip (EQUAL HEIGHT, NEVER STRETCH ON LONG TEXT)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tone.surface)
                        .border(0.6.dp, Tone.outline.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenAdBlockSheet)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(if (adBlockEnabled) "ðŸ›¡ï¸" else "âš ï¸", fontSize = 20.sp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (adBlockEnabled) "Cháº·n QC ($activeEnginesCount bá»™ lá»c)" else "Cháº·n QC: Táº¯t",
                            color = Tone.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "HÃ´m nay: $todayBlockedAds â€¢ Tá»•ng: $totalBlockedAds",
                            color = Tone.accent,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tone.surface)
                        .border(0.6.dp, Tone.outline.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenDownloads)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(TmIcons.Download, null, tint = Tone.accent, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Táº£i xuá»‘ng",
                            color = Tone.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (completedDownloadsCount > 0) "$completedDownloadsCount video Ä‘Ã£ táº£i" else "Xem & phÃ¡t offline",
                            color = Tone.muted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Editable Shortcuts grid (Truy cáº­p nhanh)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Truy cáº­p nhanh", color = Tone.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "+ ThÃªm",
                            color = Tone.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable(onClick = onAddShortcut)
                        )
                        Text(
                            text = if (isEditingShortcuts) "Xong" else "Chá»‰nh sá»­a",
                            color = if (isEditingShortcuts) Tone.accent else Tone.muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { isEditingShortcuts = !isEditingShortcuts }
                        )
                    }
                }

                val rows = shortcuts.chunked(4)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { sc ->
                                Box(modifier = Modifier.weight(1f)) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Tone.surface)
                                            .border(
                                                if (isEditingShortcuts) 0.8.dp else 0.dp,
                                                if (isEditingShortcuts) Tone.accent.copy(alpha = 0.5f) else Color.Transparent,
                                                RoundedCornerShape(14.dp)
                                            )
                                            .combinedClickable(
                                                onClick = {
                                                    if (isEditingShortcuts) onEditShortcut(sc) else onNavigate(sc.url)
                                                },
                                                onLongClick = { onEditShortcut(sc) }
                                            )
                                            .padding(vertical = 10.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(Tone.surfaceHigh),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            BrowserSiteFavicon(
                                                url = sc.url,
                                                fallbackEmoji = sc.iconEmoji,
                                                modifier = Modifier.size(28.dp).clip(CircleShape)
                                            )
                                        }
                                        Text(
                                            sc.title,
                                            color = Tone.text,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isEditingShortcuts) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(3.dp)
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(Tone.caution)
                                                .clickable { onDeleteShortcut(sc) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(TmIcons.Close, null, tint = Color.White, modifier = Modifier.size(11.dp))
                                        }
                                    }
                                }
                            }
                            repeat(4 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Marked videos quick access
        if (markedVideos.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("â­ Video Ä‘Ã£ Mark (${markedVideos.size})", color = Tone.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Xem táº¥t cáº£",
                            color = Tone.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable(onClick = onOpenMarkedSheet)
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(markedVideos.take(10), key = { it.id }) { mv ->
                            Column(
                                modifier = Modifier
                                    .width(175.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Tone.surface)
                                    .border(0.6.dp, Tone.outline.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                    .clickable { onPlayMarked(mv) }
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(TmIcons.PlaySolid, null, tint = Tone.accent, modifier = Modifier.size(15.dp))
                                    Text(mv.qualityLabel.ifBlank { "VIDEO" }, color = Tone.accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(mv.title, color = Tone.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val host = runCatching { Uri.parse(mv.pageUrl).host }.getOrNull().orEmpty()
                                if (host.isNotBlank()) {
                                    Text(host, color = Tone.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bookmarks
        if (bookmarks.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ðŸ”– Dáº¥u trang (${bookmarks.size})", color = Tone.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    bookmarks.take(10).forEach { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Tone.surface)
                                .clickable { onNavigate(bm.url) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(TmIcons.Bookmark, null, tint = Tone.accent, modifier = Modifier.size(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(bm.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(bm.url, color = Tone.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserToolbarBtn(icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = if (enabled) Tone.text else Tone.muted.copy(alpha = 0.4f), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun BrowserToolbarBadgeBtn(
    icon: ImageVector,
    badgeCount: Int,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = if (highlighted) Tone.accent else Tone.text, modifier = Modifier.size(20.dp))
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 2.dp)
                    .clip(CircleShape)
                    .background(Tone.accent)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text("$badgeCount", color = Tone.onAccent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun BrowserDialogAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Tone.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = Tone.accent, modifier = Modifier.size(18.dp))
        Text(label, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

// =========================================================================
// BOTTOM SHEETS: VIDEOS, TABS, LIBRARY, DOWNLOADS, MENU
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserDetectedVideosSheet(
    videos: List<DetectedBrowserVideo>,
    markedVideos: List<MarkedBrowserVideo>,
    onPlay: (Int) -> Unit,
    onToggleMark: (DetectedBrowserVideo) -> Unit,
    onDownload: (DetectedBrowserVideo) -> Unit,
    onPullTele: (DetectedBrowserVideo) -> Unit,
    onCopyUrl: (DetectedBrowserVideo) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("ðŸŽ¬ Video phÃ¡t hiá»‡n trÃªn trang (${videos.size})", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(videos) { idx, v ->
                    val isMarked = markedVideos.any { it.videoUrl == v.url }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Tone.surfaceHigh)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Tone.accent.copy(alpha = 0.2f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(v.formatBadge, color = Tone.accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                            }
                            if (v.qualityLabel.isNotBlank()) {
                                Text(v.qualityLabel, color = Tone.text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                text = v.title.ifBlank { "Video #${idx + 1}" },
                                color = Tone.text,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(v.url, color = Tone.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SheetActionChip("PhÃ¡t", TmIcons.PlaySolid, primary = true) { onPlay(idx) }
                            SheetActionChip(if (isMarked) "ÄÃ£ Mark" else "Mark", if (isMarked) TmIcons.Star else TmIcons.StarOutline, highlighted = isMarked) {
                                onToggleMark(v)
                            }
                            SheetActionChip("Táº£i vá»", TmIcons.Download) { onDownload(v) }
                            SheetActionChip("KÃ©o Tele", TmIcons.Send) { onPullTele(v) }
                            SheetActionChip("Copy", TmIcons.Copy) { onCopyUrl(v) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserTabsSheet(
    tabs: List<BrowserTabInfo>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewNormalTab: () -> Unit,
    onNewIncognitoTab: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Tone.accent)
                        .clickable(onClick = onNewNormalTab)
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("+ Tab má»›i", color = Tone.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF282338))
                        .border(0.8.dp, Color(0xFF9C7AFF).copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .clickable(onClick = onNewIncognitoTab)
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("ðŸ•µï¸ Tab áº¨n danh", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tabs, key = { it.id }) { tab ->
                    val active = tab.id == activeTabId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) Tone.accent.copy(alpha = 0.16f) else Tone.surfaceHigh)
                            .border(
                                if (active) 1.dp else 0.5.dp,
                                if (active) Tone.accent else Tone.outline.copy(alpha = 0.3f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectTab(tab.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(if (tab.isIncognito) "ðŸ•µï¸" else "ðŸŒ", fontSize = 16.sp)
                        Column(Modifier.weight(1f)) {
                            Text(tab.title.ifBlank { "Trang má»›i" }, color = if (active) Tone.accent else Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tab.url.ifBlank { "about:blank" }, color = Tone.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(
                            TmIcons.Close,
                            contentDescription = "ÄÃ³ng tab",
                            tint = Tone.muted,
                            modifier = Modifier.size(18.dp).clickable { onCloseTab(tab.id) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserLibrarySheet(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    markedVideos: List<MarkedBrowserVideo>,
    bookmarks: List<BrowserBookmark>,
    history: List<BrowserHistoryEntry>,
    onPlayMarked: (MarkedBrowserVideo) -> Unit,
    onDownloadMarked: (MarkedBrowserVideo) -> Unit,
    onPullMarkedTele: (MarkedBrowserVideo) -> Unit,
    onRemoveMarked: (MarkedBrowserVideo) -> Unit,
    onOpenUrl: (String) -> Unit,
    onRemoveBookmark: (BrowserBookmark) -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    var detailMarkedVideo by remember { mutableStateOf<MarkedBrowserVideo?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0 to "â­ Mark (${markedVideos.size})",
                    1 to "ðŸ”– Dáº¥u trang (${bookmarks.size})",
                    2 to "ðŸ•’ Lá»‹ch sá»­ (${history.size})"
                ).forEach { (idx, label) ->
                    val active = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Tone.accent else Tone.surfaceHigh)
                            .clickable { onSelectTab(idx) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = if (active) Tone.onAccent else Tone.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }

            if (selectedTab == 2 && history.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        "XÃ³a táº¥t cáº£ lá»‹ch sá»­",
                        color = Tone.caution,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(onClick = onClearHistory)
                    )
                }
            }

            LazyColumn(modifier = Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (selectedTab) {
                    0 -> {
                        if (markedVideos.isEmpty()) {
                            item { EmptySheetText("ChÆ°a cÃ³ video nÃ o Ä‘Æ°á»£c Mark.") }
                        } else {
                            items(markedVideos, key = { it.id }) { mv ->
                                val sourceLink = mv.pageUrl.ifBlank { mv.referer.ifBlank { mv.videoUrl } }
                                Column(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tone.surfaceHigh).padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        BrowserVideoThumbnail(
                                            url = mv.thumbnailUrl,
                                            modifier = Modifier
                                                .width(88.dp)
                                                .height(56.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Tone.surface)
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(mv.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(sourceLink, color = Tone.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Icon(
                                            imageVector = TmIcons.MoreVert,
                                            contentDescription = "Chi tiáº¿t",
                                            tint = Tone.muted,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .clickable { detailMarkedVideo = mv }
                                                .padding(2.dp)
                                        )
                                    }
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SheetActionChip("PhÃ¡t", TmIcons.PlaySolid, primary = true) { onPlayMarked(mv) }
                                        SheetActionChip("Táº£i", TmIcons.Download) { onDownloadMarked(mv) }
                                        SheetActionChip("KÃ©o Tele", TmIcons.Send) { onPullMarkedTele(mv) }
                                        if (mv.pageUrl.isNotBlank()) {
                                            SheetActionChip("Má»Ÿ trang", TmIcons.OpenExternal) { onOpenUrl(mv.pageUrl) }
                                        }
                                        SheetActionChip("XÃ³a", TmIcons.Delete) { onRemoveMarked(mv) }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (bookmarks.isEmpty()) {
                            item { EmptySheetText("ChÆ°a cÃ³ dáº¥u trang nÃ o.") }
                        } else {
                            items(bookmarks, key = { it.id }) { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Tone.surfaceHigh)
                                        .clickable { onOpenUrl(bm.url) }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(TmIcons.Bookmark, null, tint = Tone.accent, modifier = Modifier.size(18.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(bm.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(bm.url, color = Tone.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Icon(TmIcons.Delete, null, tint = Tone.muted, modifier = Modifier.size(18.dp).clickable { onRemoveBookmark(bm) })
                                }
                            }
                        }
                    }
                    else -> {
                        if (history.isEmpty()) {
                            item { EmptySheetText("Lá»‹ch sá»­ duyá»‡t web trá»‘ng.") }
                        } else {
                            items(history, key = { it.id }) { h ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Tone.surfaceHigh)
                                        .clickable { onOpenUrl(h.url) }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(TmIcons.History, null, tint = Tone.muted, modifier = Modifier.size(18.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(h.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(h.url, color = Tone.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val detail = detailMarkedVideo
    if (detail != null) {
        val ctx = LocalContext.current
        val dateText = remember(detail.markedAt) {
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(detail.markedAt))
        }
        AlertDialog(
            onDismissRequest = { detailMarkedVideo = null },
            containerColor = Tone.surface,
            titleContentColor = Tone.text,
            textContentColor = Tone.text,
            title = { Text("Chi tiáº¿t video Ä‘Ã£ Mark", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("TiÃªu Ä‘á»", color = Tone.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(detail.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text("Trang gá»‘c", color = Tone.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(detail.pageUrl.ifBlank { "(KhÃ´ng cÃ³)" }, color = Tone.accent, fontSize = 12.sp)
                    Text("Link stream", color = Tone.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(detail.videoUrl, color = Tone.text, fontSize = 11.5.sp)
                    if (detail.referer.isNotBlank() && detail.referer != detail.pageUrl) {
                        Text("Referer", color = Tone.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(detail.referer, color = Tone.muted, fontSize = 11.5.sp)
                    }
                    Text(
                        "Äá»‹nh dáº¡ng: ${detail.qualityLabel.ifBlank { detail.toDetectedVideo().formatBadge }} â€¢ ÄÃ£ lÆ°u: $dateText",
                        color = Tone.muted,
                        fontSize = 11.5.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { detailMarkedVideo = null }) {
                    Text("ÄÃ³ng", color = Tone.accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val urlToCopy = detail.pageUrl.ifBlank { detail.videoUrl }
                    copyToClipboard(ctx, urlToCopy)
                    Toast.makeText(ctx, "ÄÃ£ copy link trang gá»‘c", Toast.LENGTH_SHORT).show()
                }) {
                    Text("Copy link gá»‘c", color = Tone.text)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserDownloadsSheet(
    downloads: List<BrowserDownloadItem>,
    onPlayOffline: (BrowserDownloadItem) -> Unit,
    onPullTele: (BrowserDownloadItem) -> Unit,
    onCancel: (BrowserDownloadItem) -> Unit,
    onDelete: (BrowserDownloadItem) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("â¬‡ Táº£i xuá»‘ng tá»« Browser (${downloads.size})", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (downloads.isEmpty()) {
                EmptySheetText("ChÆ°a cÃ³ video nÃ o Ä‘Æ°á»£c táº£i tá»« Browser.")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(downloads, key = { it.id }) { item ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tone.surfaceHigh).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(item.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val statusText = when (item.status) {
                                BrowserDownloadStatus.QUEUED -> "Äang chá»..."
                                BrowserDownloadStatus.DOWNLOADING -> {
                                    val pct = (item.progressFraction * 100).toInt()
                                    val sizeStr = BrowserDownloader.formatSize(item.downloadedBytes)
                                    if (item.totalBytes > 0L) "Äang táº£i $pct% ($sizeStr / ${BrowserDownloader.formatSize(item.totalBytes)})"
                                    else "Äang táº£i ($sizeStr)..."
                                }
                                BrowserDownloadStatus.COMPLETED -> "âœ… HoÃ n táº¥t (${BrowserDownloader.formatSize(item.totalBytes)})"
                                BrowserDownloadStatus.FAILED -> "âŒ Tháº¥t báº¡i: ${item.errorMessage}"
                                BrowserDownloadStatus.CANCELLED -> "ÄÃ£ há»§y"
                            }
                            Text(statusText, color = if (item.status == BrowserDownloadStatus.COMPLETED) Tone.accent else Tone.muted, fontSize = 11.5.sp)
                            if (item.status == BrowserDownloadStatus.DOWNLOADING) {
                                LinearProgressIndicator(
                                    progress = { item.progressFraction.coerceIn(0f, 1f) },
                                    color = Tone.accent,
                                    modifier = Modifier.fillMaxWidth().height(3.dp)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (item.status == BrowserDownloadStatus.COMPLETED && item.filePath.isNotBlank() && File(item.filePath).exists()) {
                                    SheetActionChip("PhÃ¡t Offline", TmIcons.PlaySolid, primary = true) { onPlayOffline(item) }
                                    SheetActionChip("Gá»­i Tele", TmIcons.Send) { onPullTele(item) }
                                } else if (item.status == BrowserDownloadStatus.DOWNLOADING || item.status == BrowserDownloadStatus.QUEUED) {
                                    SheetActionChip("Há»§y", TmIcons.Close) { onCancel(item) }
                                }
                                SheetActionChip("XÃ³a", TmIcons.Delete) { onDelete(item) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserMenuSheet(
    themeChoice: ThemeChoice,
    adBlockEnabled: Boolean,
    activeEnginesCount: Int,
    totalBlockedAds: Long,
    autoPlayInApp: Boolean,
    bypassBlockedSites: Boolean,
    isDesktopMode: Boolean,
    darkWebEnabled: Boolean,
    isImmersiveFullscreen: Boolean,
    appBarVisible: Boolean,
    startupMode: BrowserStartupMode,
    hasActivePage: Boolean,
    detectedVideosCount: Int,
    markedCount: Int,
    activeDownloadCount: Int,
    onSelectTheme: (ThemeChoice) -> Unit,
    onOpenAdBlockCenter: () -> Unit,
    onOpenDetectedVideos: () -> Unit,
    onToggleAutoPlayInApp: () -> Unit,
    onToggleBypassBlocked: () -> Unit,
    onSelectStartupMode: (BrowserStartupMode) -> Unit,
    onToggleDesktop: () -> Unit,
    onToggleDarkWeb: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleAppBar: () -> Unit,
    onFindInPage: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLibrary: () -> Unit,
    onCopyPageUrl: () -> Unit,
    onClearCacheAndCookies: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Text("TÃ¹y chá»n TrÃ¬nh duyá»‡t", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            // Action buttons on top before settings toggles
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    BrowserDialogAction(
                        label = if (detectedVideosCount > 0) "Video trÃªn trang ($detectedVideosCount)" else "Video trÃªn trang",
                        icon = TmIcons.PlayCircle,
                        onClick = onOpenDetectedVideos
                    )
                }
                Box(Modifier.weight(1f)) {
                    BrowserDialogAction(
                        label = if (markedCount > 0) "Mark & Dáº¥u trang ($markedCount)" else "Mark & Dáº¥u trang",
                        icon = TmIcons.Star,
                        onClick = onOpenLibrary
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    BrowserDialogAction(if (isImmersiveFullscreen) "ThoÃ¡t Fullscreen" else "ToÃ n mÃ n hÃ¬nh", TmIcons.Fullscreen, onToggleFullscreen)
                }
                Box(Modifier.weight(1f)) {
                    BrowserDialogAction(
                        if (activeDownloadCount > 0) "Táº£i xuá»‘ng ($activeDownloadCount)" else "Táº£i xuá»‘ng",
                        TmIcons.Download,
                        onOpenDownloads
                    )
                }
            }

            BrowserDialogAction(if (appBarVisible) "áº¨n thanh tab TMPlayer" else "Hiá»‡n thanh tab TMPlayer", TmIcons.Home, onToggleAppBar)

            if (hasActivePage) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        BrowserDialogAction("TÃ¬m trong trang", TmIcons.Search, onFindInPage)
                    }
                    Box(Modifier.weight(1f)) {
                        BrowserDialogAction("Copy URL", TmIcons.Copy, onCopyPageUrl)
                    }
                }
            }

            BrowserDialogAction("ðŸ§¹ XÃ³a Cache & Cookies trÃ¬nh duyá»‡t", TmIcons.Delete, onClearCacheAndCookies)

            // App Theme picker: SÃ¡ng / Tá»‘i / Há»‡ thá»‘ng
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ðŸŽ¨ Giao diá»‡n á»©ng dá»¥ng (Theme)", color = Tone.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ThemeChoice.System to "Há»‡ thá»‘ng",
                        ThemeChoice.Light to "SÃ¡ng",
                        ThemeChoice.Dark to "Tá»‘i"
                    ).forEach { (choice, label) ->
                        val active = choice == themeChoice
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Tone.accent else Tone.surfaceHigh)
                                .clickable { onSelectTheme(choice) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) Tone.onAccent else Tone.text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Tone.accent.copy(alpha = 0.14f))
                    .border(0.6.dp, Tone.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenAdBlockCenter)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("ðŸ›¡ï¸ Bá»™ cháº·n quáº£ng cÃ¡o (${if (adBlockEnabled) "$activeEnginesCount cÃ´ng cá»¥ báº­t" else "Äang táº¯t"})", color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Quáº£n lÃ½ AdGuard, ABP, AdBlock, AdClear, Crystal, ABPVN â€¢ ÄÃ£ cháº·n $totalBlockedAds", color = Tone.accent, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(TmIcons.ChevronRight, null, tint = Tone.accent, modifier = Modifier.size(18.dp))
            }

            BrowserToggleRow("ðŸŒ VÆ°á»£t cháº·n nhÃ  máº¡ng (DoH + Anti-DPI, khÃ´ng cáº§n VPN)", bypassBlockedSites, onToggleBypassBlocked)
            BrowserToggleRow("ðŸŽ¬ PhÃ¡t video web máº·c Ä‘á»‹nh qua Player App", autoPlayInApp, onToggleAutoPlayInApp)
            BrowserToggleRow("ðŸ–¥ï¸ Cháº¿ Ä‘á»™ trang web cho mÃ¡y tÃ­nh (Desktop)", isDesktopMode, onToggleDesktop)
            BrowserToggleRow("ðŸŒ™ Ã‰p ná»n tá»‘i cho má»i trang web (Dark Web)", darkWebEnabled, onToggleDarkWeb)

            // Startup behavior picker: Má»Ÿ láº¡i trang cuá»‘i / Trang chá»§ (Home)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ðŸš€ Khi má»Ÿ trÃ¬nh duyá»‡t láº§n Ä‘áº§u", color = Tone.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrowserStartupMode.entries.forEach { mode ->
                        val active = mode == startupMode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Tone.accent else Tone.surfaceHigh)
                                .clickable { onSelectStartupMode(mode) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.displayName,
                                color = if (active) Tone.onAccent else Tone.text,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserToggleRow(title: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Tone.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Tone.text, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = { onClick() },
            colors = SwitchDefaults.colors(checkedThumbColor = Tone.onAccent, checkedTrackColor = Tone.accent)
        )
    }
}

@Composable
private fun SheetActionChip(
    label: String,
    icon: ImageVector,
    primary: Boolean = false,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                when {
                    primary -> Tone.accent
                    highlighted -> Tone.accent.copy(alpha = 0.2f)
                    else -> Tone.background
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, null, tint = if (primary) Tone.onAccent else if (highlighted) Tone.accent else Tone.text, modifier = Modifier.size(14.dp))
        Text(label, color = if (primary) Tone.onAccent else if (highlighted) Tone.accent else Tone.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EmptySheetText(msg: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
        Text(msg, color = Tone.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

// =========================================================================
// WEBVIEW ENGINE & SNIFFER
// =========================================================================

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
private fun createConfiguredWebView(
    context: Context,
    tabId: String,
    initialUrl: String,
    isIncognito: Boolean,
    isDesktopMode: Boolean,
    adBlockEnabledProvider: () -> Boolean,
    darkWebEnabledProvider: () -> Boolean,
    forceInvertWebProvider: () -> Boolean,
    autoPlayInAppProvider: () -> Boolean,
    inlinePlayerActiveProvider: () -> Boolean,
    onTabUpdate: ((BrowserTabInfo) -> BrowserTabInfo) -> Unit,
    onVideoDetected: (DetectedBrowserVideo) -> Unit,
    onVideoPlayRequested: (DetectedBrowserVideo?, String) -> Unit,
    onPlayerRectChanged: (InlinePlayerOverlayRect) -> Unit,
    onAdBlocked: () -> Unit,
    onDownloadRequested: (DetectedBrowserVideo) -> Unit,
    onLongPressUrl: (DetectedBrowserVideo) -> Unit,
    onOpenPopupUrl: (String) -> Unit,
    onShowFullscreen: (View, WebChromeClient.CustomViewCallback) -> Unit,
    onHideFullscreen: () -> Unit,
    onUrlLoaded: (String, String) -> Unit
): WebView {
    val wv = WebView(context)
    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(true)
    cookieManager.setAcceptThirdPartyCookies(wv, true)

    wv.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = !isIncognito
        mediaPlaybackRequiresUserGesture = false
        allowFileAccess = false
        builtInZoomControls = true
        displayZoomControls = false
        setSupportZoom(true)
        useWideViewPort = true
        loadWithOverviewMode = isDesktopMode
        setSupportMultipleWindows(true)
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        userAgentString = if (isDesktopMode) DESKTOP_UA else MOBILE_UA
    }

    wv.addJavascriptInterface(
        object {
            @JavascriptInterface
            fun isAdBlockEnabled(): Boolean = adBlockEnabledProvider()

            @JavascriptInterface
            fun isDarkWebEnabled(): Boolean = darkWebEnabledProvider()

            @JavascriptInterface
            fun isForceInvertWebEnabled(): Boolean = forceInvertWebProvider()

            @JavascriptInterface
            fun isAutoPlayInAppEnabled(): Boolean = autoPlayInAppProvider()

            @JavascriptInterface
            fun isInlinePlayerActive(): Boolean = inlinePlayerActiveProvider()

            @JavascriptInterface
            fun onPlayerRectChanged(leftNorm: Float, topNorm: Float, widthNorm: Float, heightNorm: Float, visible: Boolean) {
                wv.post {
                    onPlayerRectChanged(
                        InlinePlayerOverlayRect(
                            leftNorm = leftNorm,
                            topNorm = topNorm,
                            widthNorm = widthNorm,
                            heightNorm = heightNorm,
                            visible = visible
                        )
                    )
                }
            }

            @JavascriptInterface
            fun onVideoDetected(videoUrl: String, pageTitle: String, quality: String, mime: String, primary: Boolean, frameUrl: String = "", thumbnailUrl: String = "") {
                wv.post {
                    val curUrl = wv.url.orEmpty()
                    val cleanRef = frameUrl.trim().takeIf { it.startsWith("http", ignoreCase = true) } ?: curUrl
                    val cookies = runCatching {
                        val cm = CookieManager.getInstance()
                        cm.getCookie(videoUrl).orEmpty().ifBlank { cm.getCookie(cleanRef).orEmpty() }
                    }.getOrDefault("")
                    onVideoDetected(
                        DetectedBrowserVideo(
                            url = videoUrl,
                            title = pageTitle.ifBlank { wv.title.orEmpty() },
                            pageUrl = curUrl,
                            referer = cleanRef,
                            userAgent = wv.settings.userAgentString,
                            cookies = cookies,
                            mimeType = mime,
                            qualityLabel = quality,
                            thumbnailUrl = thumbnailUrl.trim(),
                            score = if (primary) 200 else 0
                        )
                    )
                }
            }

            @JavascriptInterface
            fun onVideoPlayRequested(videoUrl: String, pageTitle: String, quality: String, mime: String, frameUrl: String = "", thumbnailUrl: String = "") {
                wv.post {
                    if (!autoPlayInAppProvider()) return@post
                    val curUrl = wv.url.orEmpty()
                    val cleanRef = frameUrl.trim().takeIf { it.startsWith("http", ignoreCase = true) } ?: curUrl
                    val cookies = runCatching { CookieManager.getInstance().getCookie(cleanRef).orEmpty() }.getOrDefault("")
                    val v = if (videoUrl.startsWith("http", ignoreCase = true)) {
                        DetectedBrowserVideo(
                            url = videoUrl,
                            title = pageTitle.ifBlank { wv.title.orEmpty() },
                            pageUrl = curUrl,
                            referer = cleanRef,
                            userAgent = wv.settings.userAgentString,
                            cookies = cookies,
                            mimeType = mime,
                            qualityLabel = quality,
                            thumbnailUrl = thumbnailUrl.trim(),
                            score = 300
                        )
                    } else null
                    onVideoPlayRequested(v, cleanRef)
                }
            }

            @JavascriptInterface
            fun onAdBlocked(target: String) {
                wv.post { onAdBlocked() }
            }

            @JavascriptInterface
            fun onRelayFetchResult(
                reqId: String,
                status: Int,
                contentType: String,
                contentRange: String,
                totalLength: Long,
                base64Body: String,
                error: String
            ) {
                BrowserWebViewRelay.onRelayFetchResult(
                    reqId = reqId,
                    status = status,
                    contentType = contentType,
                    contentRange = contentRange,
                    totalLength = totalLength,
                    base64Body = base64Body,
                    error = error
                )
            }
        },
        "TMPlayerBrowserBridge"
    )

    // Inject document-start script across ALL frames (including cross-origin video iframes!)
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        runCatching {
            val docScript = BrowserAdBlocker.buildUnifiedDocumentScript(
                adBlockEnabled = adBlockEnabledProvider(),
                darkWebEnabled = darkWebEnabledProvider()
            )
            WebViewCompat.addDocumentStartJavaScript(wv, docScript, setOf("*"))
        }
    }

    wv.setDownloadListener(
        DownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            val curPage = wv.url.orEmpty()
            val cookies = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
            val guessName = contentDisposition
                ?.substringAfter("filename=", "")
                ?.trim('"', ' ', ';')
                ?.ifBlank { Uri.parse(url).lastPathSegment }
                ?: Uri.parse(url).lastPathSegment
                ?: "download"
            onDownloadRequested(
                DetectedBrowserVideo(
                    url = url,
                    title = guessName,
                    pageUrl = curPage,
                    referer = curPage,
                    userAgent = userAgent.ifBlank { wv.settings.userAgentString },
                    cookies = cookies,
                    mimeType = mimetype.orEmpty(),
                    sizeBytes = contentLength
                )
            )
        }
    )

    wv.setOnLongClickListener {
        val hit = wv.hitTestResult
        val extra = hit.extra ?: return@setOnLongClickListener false
        if (extra.startsWith("http://") || extra.startsWith("https://")) {
            val curPage = wv.url.orEmpty()
            val cookies = runCatching { CookieManager.getInstance().getCookie(extra).orEmpty() }.getOrDefault("")
            onLongPressUrl(
                DetectedBrowserVideo(
                    url = extra,
                    title = wv.title.orEmpty(),
                    pageUrl = curPage,
                    referer = curPage,
                    userAgent = wv.settings.userAgentString,
                    cookies = cookies
                )
            )
            true
        } else {
            false
        }
    }

    wv.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            onTabUpdate { it.copy(progress = newProgress, isLoading = newProgress < 100) }
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (!title.isNullOrBlank()) {
                onTabUpdate { it.copy(title = title) }
            }
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            if (!isUserGesture && adBlockEnabledProvider()) {
                onAdBlocked()
                return false
            }
            val href = view?.hitTestResult?.extra
            if (!href.isNullOrBlank()) {
                val pageHost = runCatching { Uri.parse(view.url.orEmpty()).host.orEmpty() }.getOrDefault("")
                if (adBlockEnabledProvider() && BrowserAdBlocker.isBlockedPopupNavigation(href, pageHost)) {
                    onAdBlocked()
                    return false
                }
                onOpenPopupUrl(href)
            }
            return false
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view != null && callback != null) {
                onShowFullscreen(view, callback)
            }
        }

        override fun onHideCustomView() {
            onHideFullscreen()
        }
    }

    wv.webViewClient = object : WebViewClient() {
        @Volatile
        private var currentPageUrl: String = initialUrl

        @Volatile
        private var currentPageHost: String = runCatching { Uri.parse(initialUrl).host?.lowercase().orEmpty() }.getOrDefault("")

        @Volatile
        private var currentPageTitle: String = ""

        @Volatile
        private var currentUserAgent: String = wv.settings.userAgentString

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val targetUrl = request.url.toString()
            if (adBlockEnabledProvider() && BrowserAdBlocker.isBlockedPopupNavigation(targetUrl, currentPageHost)) {
                view.post { onAdBlocked() }
                return true
            }
            val scheme = request.url.scheme?.lowercase().orEmpty()
            return scheme != "http" && scheme != "https"
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (!request.isForMainFrame && adBlockEnabledProvider() && BrowserAdBlocker.isAdUrl(url, currentPageHost)) {
                view.post { onAdBlocked() }
                return BrowserAdBlocker.emptyResponse()
            }
            val accept = request.requestHeaders["Accept"].orEmpty()
            if (BrowserAdBlocker.looksLikePlayableVideoUrl(url, accept, currentPageHost)) {
                val pageUrlSnap = currentPageUrl
                val titleSnap = currentPageTitle
                val uaSnap = request.requestHeaders["User-Agent"] ?: currentUserAgent
                val cookies = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
                view.post {
                    onVideoDetected(
                        DetectedBrowserVideo(
                            url = url,
                            title = titleSnap,
                            pageUrl = pageUrlSnap,
                            referer = request.requestHeaders["Referer"] ?: pageUrlSnap,
                            origin = request.requestHeaders["Origin"].orEmpty(),
                            userAgent = uaSnap,
                            cookies = cookies
                        )
                    )
                }
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            val prevBase = currentPageUrl.substringBefore('#')
            val nextBase = url.substringBefore('#')
            val pageChanged = prevBase != nextBase
            currentPageUrl = url
            currentPageHost = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
            currentUserAgent = view.settings.userAgentString
            applyDarkWebSetting(view, darkWebEnabledProvider(), forceInvertWebProvider())
            onTabUpdate {
                it.copy(
                    url = url,
                    isLoading = true,
                    canGoBack = view.canGoBack(),
                    canGoForward = view.canGoForward(),
                    detectedVideos = if (pageChanged) emptyList() else it.detectedVideos,
                    blockedAdsCount = if (pageChanged) 0 else it.blockedAdsCount
                )
            }
            onUrlLoaded(url, itOrFallbackTitle(view.title, url))
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            if (!isReload && url.substringBefore('#') != currentPageUrl.substringBefore('#')) {
                currentPageUrl = url
                currentPageHost = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
                onTabUpdate {
                    it.copy(
                        url = url,
                        canGoBack = view.canGoBack(),
                        canGoForward = view.canGoForward(),
                        detectedVideos = emptyList()
                    )
                }
                view.evaluateJavascript("try{window.__tmScanDom&&window.__tmScanDom();}catch(e){}", null)
                onUrlLoaded(url, itOrFallbackTitle(view.title, url))
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            BrowserWebViewRelay.attachWebView(view)
            currentPageUrl = url
            currentPageHost = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
            currentPageTitle = view.title.orEmpty()
            currentUserAgent = view.settings.userAgentString
            val darkOn = darkWebEnabledProvider()
            val forceInv = forceInvertWebProvider()
            val js = BrowserAdBlocker.buildUnifiedDocumentScript(adBlockEnabledProvider(), darkOn)
            view.evaluateJavascript(js, null)
            view.evaluateJavascript(BrowserAdBlocker.buildDarkWebToggleJs(darkOn, forceInv), null)
            onTabUpdate {
                it.copy(
                    url = url,
                    title = itOrFallbackTitle(view.title, url),
                    isLoading = false,
                    progress = 100,
                    canGoBack = view.canGoBack(),
                    canGoForward = view.canGoForward()
                )
            }
            onUrlLoaded(url, itOrFallbackTitle(view.title, url))
        }
    }

    applyDarkWebSetting(wv, darkWebEnabledProvider(), forceInvertWebProvider())
    if (initialUrl.isNotBlank()) {
        wv.loadUrl(initialUrl)
    }
    return wv
}

private fun applyDarkWebSetting(wv: WebView, enabled: Boolean, forceInvert: Boolean = false) {
    wv.setBackgroundColor(if (enabled) android.graphics.Color.parseColor("#12151E") else android.graphics.Color.WHITE)
    if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
        runCatching { WebSettingsCompat.setAlgorithmicDarkeningAllowed(wv.settings, enabled) }
    }
    wv.evaluateJavascript(BrowserAdBlocker.buildDarkWebToggleJs(enabled, forceInvert), null)
}

private fun itOrFallbackTitle(title: String?, url: String): String {
    val clean = title?.trim().orEmpty()
    if (clean.isNotBlank() && clean != "about:blank") return clean
    return runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: url
}

private fun resolveInputToUrl(raw: String, engine: BrowserSearchEngine): String {
    if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
        return raw
    }
    val looksLikeDomain = !raw.contains(' ') && raw.contains('.') && !raw.endsWith('.')
    return if (looksLikeDomain) {
        "https://$raw"
    } else {
        engine.searchUrlPrefix + URLEncoder.encode(raw, "UTF-8")
    }
}

private fun copyToClipboard(context: Context, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("url", text))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserAdBlockSheet(
    adBlockEnabled: Boolean,
    todayBlockedAds: Long,
    totalBlockedAds: Long,
    dailyStats: List<AdBlockDayStat>,
    engines: List<AdBlockerEngine>,
    totalRuleCount: Int,
    onToggleMaster: () -> Unit,
    onToggleEngine: (String) -> Unit,
    onRefreshFilters: () -> Unit,
    onDismiss: () -> Unit
) {
    val maxDayCount = (dailyStats.maxOfOrNull { it.count } ?: 1L).coerceAtLeast(1L)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Bá»™ cháº·n quáº£ng cÃ¡o", color = Tone.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "${engines.count { it.enabled }} cÃ´ng cá»¥ báº­t â€¢ $totalRuleCount quy táº¯c",
                            color = Tone.muted,
                            fontSize = 11.5.sp
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Tone.surfaceHigh)
                                .clickable(onClick = onRefreshFilters)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Cáº­p nháº­t", color = Tone.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        Switch(
                            checked = adBlockEnabled,
                            onCheckedChange = { onToggleMaster() },
                            colors = SwitchDefaults.colors(checkedThumbColor = Tone.onAccent, checkedTrackColor = Tone.accent)
                        )
                    }
                }
            }

            // Overview card with 7-day bar chart (Samsung Browser style)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Tone.surfaceHigh)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Tá»•ng quan", color = Tone.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text("HÃ´m nay Ä‘Ã£ cháº·n", color = Tone.muted, fontSize = 11.sp)
                            Text("$todayBlockedAds", color = Tone.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Tá»•ng cá»™ng Ä‘Ã£ cháº·n", color = Tone.muted, fontSize = 11.sp)
                            Text("$totalBlockedAds quáº£ng cÃ¡o", color = Tone.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // 7-day bar chart
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp)
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        dailyStats.forEachIndexed { idx, stat ->
                            val isToday = idx == dailyStats.lastIndex
                            val ratio = if (stat.count == 0L) 0.06f else (stat.count.toFloat() / maxDayCount.toFloat()).coerceIn(0.1f, 1f)
                            Column(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                Text(
                                    text = if (stat.count > 0) "${stat.count}" else "",
                                    color = if (isToday) Tone.accent else Tone.muted,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                Spacer(Modifier.height(2.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.55f)
                                        .weight(1f, fill = false)
                                        .height((50f * ratio).dp.coerceAtLeast(4.dp))
                                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                        .background(if (isToday) Tone.accent else Tone.accent.copy(alpha = 0.42f))
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stat.label,
                                    color = if (isToday) Tone.text else Tone.muted,
                                    fontSize = 9.5.sp,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text("CÃ´ng cá»¥ cháº·n quáº£ng cÃ¡o (BÃªn thá»© 3)", color = Tone.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }

            items(engines, key = { it.id }) { eng ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tone.surfaceHigh)
                        .clickable { onToggleEngine(eng.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(eng.badgeColorHex).copy(alpha = 0.22f))
                            .border(1.dp, Color(eng.badgeColorHex).copy(alpha = 0.7f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = eng.shortBadge,
                            color = Color(eng.badgeColorHex),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(eng.name, color = Tone.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (eng.isUpdating) {
                                Text("Äang táº£i...", color = Tone.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            } else if (eng.ruleCount > 0) {
                                Text("${eng.ruleCount} quy táº¯c", color = Tone.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Text(eng.description, color = Tone.muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(
                        checked = eng.enabled,
                        onCheckedChange = { onToggleEngine(eng.id) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Tone.onAccent, checkedTrackColor = Tone.accent)
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowserShortcutEditorDialog(
    initial: BrowserShortcut?,
    onSave: (title: String, url: String, emoji: String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var url by remember { mutableStateOf(initial?.url ?: "https://") }
    var emoji by remember { mutableStateOf(initial?.iconEmoji ?: "ðŸŒ") }
    val presets = listOf("ðŸŒ", "ðŸŽ¬", "ðŸ“º", "ðŸŒ¸", "ðŸŽµ", "ðŸ”", "â–¶ï¸", "â­", "ðŸ”¥", "ðŸ“˜", "ðŸ¤–", "ðŸ’Ž")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tone.surface,
        title = {
            Text(
                text = if (initial == null) "ThÃªm truy cáº­p nhanh" else "Sá»­a truy cáº­p nhanh",
                color = Tone.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Biá»ƒu tÆ°á»£ng", color = Tone.muted, fontSize = 11.5.sp)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { p ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (emoji == p) Tone.accent.copy(alpha = 0.28f) else Tone.surfaceHigh)
                                .border(
                                    if (emoji == p) 1.dp else 0.dp,
                                    if (emoji == p) Tone.accent else Color.Transparent,
                                    CircleShape
                                )
                                .clickable { emoji = p },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(p, fontSize = 16.sp)
                        }
                    }
                }

                Text("TÃªn hiá»ƒn thá»‹", color = Tone.muted, fontSize = 11.5.sp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Tone.surfaceHigh)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Tone.text, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(Tone.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Text("Äá»‹a chá»‰ URL", color = Tone.muted, fontSize = 11.5.sp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Tone.surfaceHigh)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = url,
                        onValueChange = { url = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Tone.text, fontSize = 13.sp),
                        cursorBrush = SolidColor(Tone.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("XÃ³a", color = Tone.caution)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Há»§y", color = Tone.muted)
                }
            }
        },
        confirmButton = {
                TextButton(
                onClick = {
                    if (url.trim().isNotBlank() && url.trim() != "https://") {
                        onSave(title, url, emoji)
                    }
                }
            ) {
                Text("LÆ°u", color = Tone.accent, fontWeight = FontWeight.Bold)
            }
        }
    )
}

// =========================================================================
// WEBSITE FAVICON LOADER & PORTRAIT INLINE APP PLAYER
// =========================================================================

private object BrowserFaviconCache {
    val cache = ConcurrentHashMap<String, Bitmap?>()
}

private object BrowserThumbnailCache {
    val cache = ConcurrentHashMap<String, Bitmap?>()
}

@Composable
private fun BrowserVideoThumbnail(
    url: String,
    modifier: Modifier = Modifier
) {
    val cleanUrl = remember(url) { url.trim() }
    var bitmap by remember(cleanUrl) { mutableStateOf(if (cleanUrl.isNotBlank()) BrowserThumbnailCache.cache[cleanUrl] else null) }

    LaunchedEffect(cleanUrl) {
        if (cleanUrl.isBlank() || !cleanUrl.startsWith("http", ignoreCase = true)) {
            bitmap = null
            return@LaunchedEffect
        }
        if (BrowserThumbnailCache.cache.containsKey(cleanUrl)) {
            bitmap = BrowserThumbnailCache.cache[cleanUrl]
            return@LaunchedEffect
        }
        val fetched = withContext(Dispatchers.IO) {
            try {
                val parsed = URL(cleanUrl)
                val proxy = BrowserBypassProxy.javaProxy()
                val conn = (if (proxy != null) parsed.openConnection(proxy) else parsed.openConnection()) as HttpURLConnection
                conn.connectTimeout = 6_000
                conn.readTimeout = 8_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", BROWSER_DEFAULT_UA)
                val bmp = if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } else null
                conn.disconnect()
                bmp
            } catch (_: Throwable) {
                null
            }
        }
        BrowserThumbnailCache.cache[cleanUrl] = fetched
        bitmap = fetched
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(TmIcons.PlayCircle, null, tint = Tone.muted, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun BrowserSiteFavicon(
    url: String,
    fallbackEmoji: String,
    modifier: Modifier = Modifier
) {
    val host = remember(url) { runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("") }
    var bitmap by remember(host) { mutableStateOf(if (host.isNotBlank()) BrowserFaviconCache.cache[host] else null) }

    LaunchedEffect(host) {
        if (host.isBlank() || BrowserFaviconCache.cache.containsKey(host)) {
            bitmap = BrowserFaviconCache.cache[host]
            return@LaunchedEffect
        }
        val fetched = withContext(Dispatchers.IO) {
            val encodedHost = URLEncoder.encode(host, "UTF-8")
            val candidates = listOf(
                "https://www.google.com/s2/favicons?sz=128&domain=$encodedHost",
                "https://$host/favicon.ico"
            )
            var result: Bitmap? = null
            for (u in candidates) {
                try {
                    val parsed = URL(u)
                    val proxy = if (!u.contains("google.com")) BrowserBypassProxy.javaProxy() else null
                    val conn = (if (proxy != null) parsed.openConnection(proxy) else parsed.openConnection()) as HttpURLConnection
                    conn.connectTimeout = 5_000
                    conn.readTimeout = 6_000
                    conn.instanceFollowRedirects = true
                    conn.setRequestProperty("User-Agent", BROWSER_DEFAULT_UA)
                    if (conn.responseCode in 200..299) {
                        val bytes = conn.inputStream.use { it.readBytes() }
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null && bmp.width >= 16 && bmp.height >= 16) {
                            result = bmp
                            conn.disconnect()
                            break
                        }
                    }
                    conn.disconnect()
                } catch (_: Throwable) {
                }
            }
            result
        }
        BrowserFaviconCache.cache[host] = fetched
        bitmap = fetched
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = host,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Text(fallbackEmoji, fontSize = 18.sp)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun InlineBrowserVideoPlayer(
    video: DetectedBrowserVideo,
    markedVideos: List<MarkedBrowserVideo>,
    allowAutoWebFallback: Boolean,
    modifier: Modifier = Modifier,
    onToggleMark: (DetectedBrowserVideo) -> Unit,
    onDownload: (DetectedBrowserVideo) -> Unit,
    onPullTele: (DetectedBrowserVideo) -> Unit,
    onExpandFullscreen: (Long) -> Unit,
    onFallbackToWebPlayer: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val currentVideo = video
    val latestVideo by rememberUpdatedState(currentVideo)
    val latestAllowAutoFallback by rememberUpdatedState(allowAutoWebFallback)
    val isMarked = remember(markedVideos, currentVideo.url) {
        markedVideos.any { it.videoUrl == currentVideo.url }
    }

    val exoBundle = remember { createBrowserExoBundle(context, currentVideo.userAgent) }
    val exoPlayer = exoBundle.player

    var isPlaying by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var retryStage by remember { mutableIntStateOf(0) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var activeVideoHeight by remember { mutableIntStateOf(0) }
    var qualityChoices by remember { mutableStateOf<List<VideoQualityChoice>>(emptyList()) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var doubleTapSide by remember { mutableStateOf<Int?>(null) }
    var doubleTapSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(currentVideo.url) {
        retryStage = 0
    }

    LaunchedEffect(currentVideo.url, retryTrigger, retryStage) {
        isLoading = true
        errorMessage = null
        activeVideoHeight = 0
        prepareBrowserExoStream(
            context = context,
            bundle = exoBundle,
            video = currentVideo,
            playUri = currentVideo.url,
            retryStage = retryStage
        )
    }

    LaunchedEffect(isPlaying, activeVideoHeight, currentVideo.url, retryStage) {
        if (isPlaying && activeVideoHeight == 0) {
            delay(2_600L)
            if (isPlaying && activeVideoHeight == 0 && retryStage < MAX_STREAM_RETRY_STAGE) {
                retryStage += 1
            }
        }
    }

    LaunchedEffect(currentVideo.url, retryTrigger, retryStage) {
        if (isLoading && errorMessage == null) {
            delay(15_000L)
            val st = exoPlayer.playbackState
            if (isLoading && errorMessage == null && !isPlaying &&
                (st == Player.STATE_BUFFERING || st == Player.STATE_IDLE) &&
                retryStage < MAX_STREAM_RETRY_STAGE
            ) {
                retryStage += 1
            }
        }
    }

    LaunchedEffect(lastInteraction, showControls, isPlaying) {
        if (showControls && isPlaying) {
            delay(4000)
            if (System.currentTimeMillis() - lastInteraction >= 3800 && isPlaying) {
                showControls = false
            }
        }
    }

    LaunchedEffect(doubleTapSeconds) {
        if (doubleTapSeconds != 0) {
            delay(750)
            doubleTapSide = null
            doubleTapSeconds = 0
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            currentPosition = exoPlayer.currentPosition.coerceAtLeast(0L)
            duration = exoPlayer.duration.coerceAtLeast(0L)
            delay(350)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.height > 0) {
                    activeVideoHeight = if (videoSize.width > 0) minOf(videoSize.width, videoSize.height) else videoSize.height
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                qualityChoices = extractVideoQualityChoices(tracks)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isLoading = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                if (retryStage < MAX_STREAM_RETRY_STAGE) {
                    retryStage += 1
                } else {
                    val detail = "${formatBrowserPlaybackError(error)} (S$retryStage)"
                    if (latestAllowAutoFallback && error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
                        onFallbackToWebPlayer(detail)
                    } else {
                        isLoading = false
                        errorMessage = "KhÃ´ng phÃ¡t Ä‘Æ°á»£c stream ($detail)"
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            BrowserStore.saveVideoResumeMs(
                context,
                latestVideo.url,
                exoPlayer.currentPosition.coerceAtLeast(0L),
                exoPlayer.duration.coerceAtLeast(0L)
            )
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val density = LocalDensity.current
    val widthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                        lastInteraction = System.currentTimeMillis()
                    },
                    onDoubleTap = { offset ->
                        lastInteraction = System.currentTimeMillis()
                        if (offset.x < widthPx * 0.35f) {
                            doubleTapSide = -1
                            doubleTapSeconds += 10
                            exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                        } else if (offset.x > widthPx * 0.65f) {
                            doubleTapSide = 1
                            doubleTapSeconds += 10
                            val d = exoPlayer.duration
                            val t = exoPlayer.currentPosition + 10_000L
                            exoPlayer.seekTo(if (d > 0) t.coerceAtMost(d) else t)
                        } else {
                            if (isPlaying) exoPlayer.pause() else exoPlayer.play()
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Tone.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
            }
        }

        if (doubleTapSide != null && doubleTapSeconds > 0) {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 24.dp),
                contentAlignment = if (doubleTapSide == -1) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(
                        if (doubleTapSide == -1) "Â« ${doubleTapSeconds}s" else "${doubleTapSeconds}s Â»",
                        color = Tone.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (errorMessage != null) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f))) {
                Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    InlineIconBtn(TmIcons.Close, onClick = onClose)
                }
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(errorMessage!!, color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Thá»­ láº¡i",
                            color = Tone.onAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Tone.accent).clickable {
                                retryStage = 0
                                retryTrigger += 1
                            }.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                        Text(
                            "PhÃ¡t báº±ng Web",
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.22f)).clickable {
                                onFallbackToWebPlayer("thá»§ cÃ´ng")
                            }.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showControls && errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                // TOP BAR (Close, Title, Mark, Download, KÃ©o Tele)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    InlineIconBtn(TmIcons.Close, onClick = onClose)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = currentVideo.title.ifBlank { "Browser Video" },
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val qInfo = if (activeVideoHeight > 0) "${currentVideo.formatBadge} â€¢ ${activeVideoHeight}p" else currentVideo.formatBadge
                        Text(qInfo, color = Tone.accent, fontSize = 10.sp, maxLines = 1)
                    }
                    InlineIconBtn(
                        icon = if (isMarked) TmIcons.Star else TmIcons.StarOutline,
                        tint = if (isMarked) Tone.accent else Color.White,
                        onClick = {
                            onToggleMark(currentVideo)
                            lastInteraction = System.currentTimeMillis()
                        }
                    )
                    InlineIconBtn(
                        icon = TmIcons.Download,
                        onClick = {
                            onDownload(currentVideo)
                            lastInteraction = System.currentTimeMillis()
                        }
                    )
                    InlineIconBtn(
                        icon = TmIcons.Send,
                        tint = Tone.accent,
                        onClick = {
                            onPullTele(currentVideo)
                            lastInteraction = System.currentTimeMillis()
                        }
                    )
                }

                // CENTER (Play/Pause)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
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
                        modifier = Modifier.size(24.dp)
                    )
                }

                // BOTTOM BAR (Seekbar + -10m/-1m left, +1m/+10m, speed, quality, fullscreen right)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatBrowserTimeMs(currentPosition), color = Color.White, fontSize = 10.5.sp)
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
                            modifier = Modifier.weight(1f).height(26.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = Tone.accent,
                                activeTrackColor = Tone.accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                            )
                        )
                        Text(formatBrowserTimeMs(duration), color = Color.White, fontSize = 10.5.sp)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            InlineMiniPill("-10m") {
                                exoPlayer.seekTo((exoPlayer.currentPosition - 600_000L).coerceAtLeast(0L))
                                lastInteraction = System.currentTimeMillis()
                            }
                            InlineMiniPill("-1m") {
                                exoPlayer.seekTo((exoPlayer.currentPosition - 60_000L).coerceAtLeast(0L))
                                lastInteraction = System.currentTimeMillis()
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            InlineMiniPill("+1m") {
                                val d = exoPlayer.duration
                                val t = exoPlayer.currentPosition + 60_000L
                                exoPlayer.seekTo(if (d > 0) t.coerceAtMost(d) else t)
                                lastInteraction = System.currentTimeMillis()
                            }
                            InlineMiniPill("+10m") {
                                val d = exoPlayer.duration
                                val t = exoPlayer.currentPosition + 600_000L
                                exoPlayer.seekTo(if (d > 0) t.coerceAtMost(d) else t)
                                lastInteraction = System.currentTimeMillis()
                            }
                            InlineMiniPill("${playbackSpeed}x") {
                                playbackSpeed = when (playbackSpeed) {
                                    1.0f -> 1.25f
                                    1.25f -> 1.5f
                                    1.5f -> 2.0f
                                    else -> 1.0f
                                }
                                exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                                lastInteraction = System.currentTimeMillis()
                            }
                            if (qualityChoices.size > 1) {
                                val q = qualityChoices.firstOrNull { it.isSelected }?.label ?: "Auto"
                                InlineMiniPill(q) {
                                    showQualityDialog = true
                                    lastInteraction = System.currentTimeMillis()
                                }
                            }
                            InlineIconBtn(
                                icon = TmIcons.Fullscreen,
                                onClick = {
                                    onExpandFullscreen(exoPlayer.currentPosition.coerceAtLeast(0L))
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            containerColor = Tone.surface,
            title = { Text("Chá»n cháº¥t lÆ°á»£ng", color = Tone.text, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BrowserDialogAction("Tá»± Ä‘á»™ng (Auto)", TmIcons.Settings) {
                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                        showQualityDialog = false
                    }
                    qualityChoices.forEach { q ->
                        BrowserDialogAction(if (q.isSelected) "${q.label} (Äang chá»n)" else q.label, TmIcons.Check) {
                            val grp = exoPlayer.currentTracks.groups.getOrNull(q.groupIndex)?.mediaTrackGroup
                            if (grp != null) {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(grp, q.trackIndex)).build()
                            }
                            showQualityDialog = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("ÄÃ³ng", color = Tone.muted) }
            }
        )
    }
}

@Composable
private fun InlineIconBtn(icon: ImageVector, tint: Color = Color.White, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.4f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun InlineMiniPill(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
