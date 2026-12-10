package com.tmplayer.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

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
    MENU
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BrowserPane(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val bottomChrome = LocalBottomChrome.current

    LaunchedEffect(Unit) { BrowserStore.init(context) }

    val adBlockEnabled by BrowserStore.adBlockEnabledFlow.collectAsState()
    val darkWebEnabled by BrowserStore.darkWebEnabledFlow.collectAsState()
    val desktopDefault by BrowserStore.desktopModeDefaultFlow.collectAsState()
    val searchEngine by BrowserStore.searchEngineFlow.collectAsState()
    val totalBlockedAds by BrowserStore.totalBlockedAdsFlow.collectAsState()
    val bookmarks by BrowserStore.bookmarksFlow.collectAsState()
    val history by BrowserStore.historyFlow.collectAsState()
    val markedVideos by BrowserStore.markedVideosFlow.collectAsState()
    val downloads by BrowserStore.downloadsFlow.collectAsState()

    val tabs = remember {
        mutableStateListOf(
            BrowserTabInfo(id = UUID.randomUUID().toString(), title = "Trang mới", url = "")
        )
    }
    var activeTabId by remember { mutableStateOf(tabs.first().id) }
    val webViews = remember { mutableStateMapOf<String, WebView>() }

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    var urlBarText by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var isEditingUrl by remember { mutableStateOf(false) }

    var activeSheet by remember { mutableStateOf(BrowserSheetMode.NONE) }
    var libraryTabIndex by remember { mutableIntStateOf(0) } // 0 = Marked Videos, 1 = Bookmarks, 2 = History
    var cloudPullTarget by remember { mutableStateOf<Pair<DetectedBrowserVideo, String>?>(null) }

    // Find in page
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }

    // Long-press link / download prompt
    var contextMenuTarget by remember { mutableStateOf<DetectedBrowserVideo?>(null) }
    var pendingDownloadPrompt by remember { mutableStateOf<DetectedBrowserVideo?>(null) }

    // HTML5 Fullscreen custom view
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    fun updateTab(tabId: String, transform: (BrowserTabInfo) -> BrowserTabInfo) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) {
            tabs[idx] = transform(tabs[idx])
        }
    }

    fun recordDetectedVideo(tabId: String, video: DetectedBrowserVideo) {
        updateTab(tabId) { tab ->
            if (tab.detectedVideos.any { it.url == video.url }) {
                tab
            } else {
                tab.copy(detectedVideos = listOf(video) + tab.detectedVideos.take(29))
            }
        }
    }

    fun navigateTo(input: String, tabId: String = activeTab.id) {
        val raw = input.trim()
        if (raw.isEmpty()) {
            updateTab(tabId) {
                it.copy(url = "", title = "Trang mới", isLoading = false, detectedVideos = emptyList(), blockedAdsCount = 0)
            }
            return
        }
        val targetUrl = resolveInputToUrl(raw, searchEngine)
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
            title = if (incognito) "Tab Ẩn danh" else "Trang mới",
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
            val fresh = BrowserTabInfo(id = UUID.randomUUID().toString(), title = "Trang mới", url = "")
            tabs.add(fresh)
            activeTabId = fresh.id
        } else if (activeTabId == tabId) {
            activeTabId = tabs[idx.coerceAtMost(tabs.lastIndex)].id
        }
    }

    // Cleanup all WebViews on dispose
    DisposableEffect(Unit) {
        onDispose {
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

    // Intercept Back press when WebView can go back, find bar is open, or fullscreen video is active
    BackHandler(enabled = customFullscreenView != null || showFindBar || (activeTab.url.isNotBlank() && activeTab.canGoBack)) {
        when {
            customFullscreenView != null -> {
                customViewCallback?.onCustomViewHidden()
                customFullscreenView = null
                customViewCallback = null
            }
            showFindBar -> {
                showFindBar = false
                findQuery = ""
                webViews[activeTab.id]?.clearMatches()
            }
            activeTab.canGoBack -> {
                webViews[activeTab.id]?.goBack()
            }
        }
    }

    val activeDownloadCount = downloads.count {
        it.status == BrowserDownloadStatus.DOWNLOADING || it.status == BrowserDownloadStatus.QUEUED
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tone.background)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomChrome)
        ) {
            // 1. TOP ADDRESS / SEARCH BAR
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Tone.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // AdBlock Shield Pill
                    Row(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(
                                if (adBlockEnabled) Tone.accent.copy(alpha = 0.16f) else Tone.surfaceHigh
                            )
                            .border(
                                0.6.dp,
                                if (adBlockEnabled) Tone.accent.copy(alpha = 0.55f) else Tone.outline.copy(alpha = 0.3f),
                                RoundedCornerShape(19.dp)
                            )
                            .clickable {
                                val next = !adBlockEnabled
                                BrowserStore.setAdBlockEnabled(context, next)
                                Toast.makeText(
                                    context,
                                    if (next) "🛡️ Đã bật chặn quảng cáo" else "Đã tạm tắt chặn quảng cáo",
                                    Toast.LENGTH_SHORT
                                ).show()
                                webViews[activeTab.id]?.reload()
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(if (adBlockEnabled) "🛡️" else "⚠️", fontSize = 13.sp)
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
                            .height(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (activeTab.isIncognito) Color(0xFF232030) else Tone.surfaceHigh)
                            .border(
                                0.7.dp,
                                if (activeTab.isIncognito) Color(0xFF9C7AFF).copy(alpha = 0.55f) else Tone.outline.copy(alpha = 0.38f),
                                RoundedCornerShape(20.dp)
                            )
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (activeTab.isIncognito) {
                            Text("🕵️", fontSize = 13.sp)
                        } else if (activeTab.url.startsWith("https://")) {
                            Icon(TmIcons.Lock, null, tint = Tone.accent, modifier = Modifier.size(14.dp))
                        } else {
                            Icon(TmIcons.Search, null, tint = Tone.muted, modifier = Modifier.size(15.dp))
                        }

                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (urlBarText.isEmpty()) {
                                Text(
                                    text = "Nhập URL hoặc tìm ${searchEngine.displayName}...",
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
                                contentDescription = "Xóa",
                                tint = Tone.muted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { urlBarText = "" }
                            )
                        } else if (activeTab.url.isNotBlank()) {
                            val bookmarked = bookmarks.any { it.url.trimEnd('/') == activeTab.url.trimEnd('/') }
                            Icon(
                                imageVector = if (bookmarked) TmIcons.Star else TmIcons.StarOutline,
                                contentDescription = "Dấu trang",
                                tint = if (bookmarked) Tone.accent else Tone.muted,
                                modifier = Modifier
                                    .size(17.dp)
                                    .clickable {
                                        val added = BrowserStore.toggleBookmark(context, activeTab.title, activeTab.url)
                                        Toast.makeText(
                                            context,
                                            if (added) "⭐ Đã lưu dấu trang" else "Đã xóa dấu trang",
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
                                .size(38.dp)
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
                                modifier = Modifier.size(18.dp)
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
                                Text("Tìm từ khóa trên trang...", color = Tone.muted, fontSize = 12.sp)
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

            // 2. MAIN CONTENT AREA (WebView or Start Page)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (activeTab.url.isBlank()) {
                    BrowserStartPage(
                        searchEngine = searchEngine,
                        adBlockEnabled = adBlockEnabled,
                        totalBlockedAds = totalBlockedAds,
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
                        onOpenDownloads = { activeSheet = BrowserSheetMode.DOWNLOADS }
                    )
                } else {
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
                                    darkWebEnabledProvider = { BrowserStore.darkWebEnabledFlow.value },
                                    onTabUpdate = { fn -> updateTab(activeTab.id, fn) },
                                    onVideoDetected = { vid -> recordDetectedVideo(activeTab.id, vid) },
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
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Floating Detected Videos Pill (Sniffer)
                val detectedCount = activeTab.detectedVideos.size
                androidx.compose.animation.AnimatedVisibility(
                    visible = detectedCount > 0 && activeTab.url.isNotBlank(),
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
                            .clickable { activeSheet = BrowserSheetMode.VIDEOS }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(TmIcons.PlaySolid, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Phát hiện $detectedCount video • Phát / Mark / Tải / Tele",
                            color = Color.Black,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 3. BOTTOM BROWSER NAVIGATION BAR
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Tone.surface)
                    .border(0.5.dp, Tone.outline.copy(alpha = 0.25f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrowserToolbarBtn(
                    icon = TmIcons.ArrowBack,
                    enabled = activeTab.url.isNotBlank() && activeTab.canGoBack,
                    onClick = { webViews[activeTab.id]?.goBack() }
                )
                BrowserToolbarBtn(
                    icon = TmIcons.ArrowForward,
                    enabled = activeTab.url.isNotBlank() && activeTab.canGoForward,
                    onClick = { webViews[activeTab.id]?.goForward() }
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
                // Detected Videos / Downloads quick button with badge
                BrowserToolbarBadgeBtn(
                    icon = TmIcons.PlayCircle,
                    badgeCount = activeTab.detectedVideos.size,
                    highlighted = activeTab.detectedVideos.isNotEmpty(),
                    onClick = {
                        if (activeTab.detectedVideos.isNotEmpty()) {
                            activeSheet = BrowserSheetMode.VIDEOS
                        } else {
                            Toast.makeText(context, "Chưa phát hiện link video trên trang này", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                BrowserToolbarBadgeBtn(
                    icon = TmIcons.Star,
                    badgeCount = markedVideos.size,
                    highlighted = false,
                    onClick = { activeSheet = BrowserSheetMode.LIBRARY }
                )
                // Tabs count pill
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .border(1.5.dp, Tone.text.copy(alpha = 0.85f), RoundedCornerShape(9.dp))
                        .clickable { activeSheet = BrowserSheetMode.TABS },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${tabs.size}",
                        color = Tone.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                BrowserToolbarBadgeBtn(
                    icon = TmIcons.MoreVert,
                    badgeCount = activeDownloadCount,
                    highlighted = activeDownloadCount > 0,
                    onClick = { activeSheet = BrowserSheetMode.MENU }
                )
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
                    BrowserPlayerActivity.launch(context, activeTab.detectedVideos, idx)
                },
                onToggleMark = { video ->
                    val added = BrowserStore.toggleMarkVideo(context, video)
                    Toast.makeText(context, if (added) "⭐ Đã đánh dấu video!" else "Đã bỏ đánh dấu", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(context, "Đã sao chép link video", Toast.LENGTH_SHORT).show()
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
        BrowserSheetMode.MENU -> {
            BrowserMenuSheet(
                adBlockEnabled = adBlockEnabled,
                totalBlockedAds = totalBlockedAds,
                isDesktopMode = activeTab.isDesktopMode,
                darkWebEnabled = darkWebEnabled,
                searchEngine = searchEngine,
                hasActivePage = activeTab.url.isNotBlank(),
                activeDownloadCount = activeDownloadCount,
                onToggleAdBlock = {
                    BrowserStore.setAdBlockEnabled(context, !adBlockEnabled)
                    webViews[activeTab.id]?.reload()
                },
                onToggleDesktop = {
                    val next = !activeTab.isDesktopMode
                    updateTab(activeTab.id) { it.copy(isDesktopMode = next) }
                    BrowserStore.setDesktopModeDefault(context, next)
                    activeSheet = BrowserSheetMode.NONE
                },
                onToggleDarkWeb = {
                    BrowserStore.setDarkWebEnabled(context, !darkWebEnabled)
                    webViews[activeTab.id]?.reload()
                },
                onSelectSearchEngine = { eng -> BrowserStore.setSearchEngine(context, eng) },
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
                        Toast.makeText(context, "Đã sao chép địa chỉ trang", Toast.LENGTH_SHORT).show()
                    }
                    activeSheet = BrowserSheetMode.NONE
                },
                onClearCacheAndCookies = {
                    webViews.values.forEach { it.clearCache(true) }
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    Toast.makeText(context, "🧹 Đã xóa cache & cookies trình duyệt", Toast.LENGTH_SHORT).show()
                    activeSheet = BrowserSheetMode.NONE
                },
                onDismiss = { activeSheet = BrowserSheetMode.NONE }
            )
        }
        BrowserSheetMode.NONE -> {}
    }

    // Long-press link / media context dialog
    contextMenuTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { contextMenuTarget = null },
            containerColor = Tone.surface,
            title = {
                Text(
                    text = target.title.ifBlank { "Tùy chọn liên kết" },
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
                    BrowserDialogAction("Mở trong tab mới", TmIcons.OpenExternal) {
                        val u = target.url
                        contextMenuTarget = null
                        openNewTab(u, activeTab.isIncognito)
                    }
                    BrowserDialogAction("Phát trong Video Player", TmIcons.PlaySolid) {
                        val v = target
                        contextMenuTarget = null
                        BrowserPlayerActivity.launch(context, listOf(v), 0)
                    }
                    BrowserDialogAction("⭐ Mark video / lưu link", TmIcons.Star) {
                        BrowserStore.toggleMarkVideo(context, target)
                        Toast.makeText(context, "⭐ Đã đánh dấu!", Toast.LENGTH_SHORT).show()
                        contextMenuTarget = null
                    }
                    BrowserDialogAction("⬇ Tải về máy", TmIcons.Download) {
                        BrowserDownloader.startDownload(context, target)
                        contextMenuTarget = null
                    }
                    BrowserDialogAction("☁️ Kéo về Telegram", TmIcons.Send) {
                        val v = target
                        contextMenuTarget = null
                        cloudPullTarget = v to ""
                    }
                    BrowserDialogAction("Sao chép liên kết", TmIcons.Copy) {
                        copyToClipboard(context, target.url)
                        Toast.makeText(context, "Đã sao chép", Toast.LENGTH_SHORT).show()
                        contextMenuTarget = null
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { contextMenuTarget = null }) {
                    Text("Đóng", color = Tone.accent)
                }
            }
        )
    }

    // DownloadListener intercept dialog
    pendingDownloadPrompt?.let { dl ->
        AlertDialog(
            onDismissRequest = { pendingDownloadPrompt = null },
            containerColor = Tone.surface,
            title = { Text("Tải hoặc Phát video?", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(dl.title.ifBlank { dl.url }, color = Tone.text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BrowserDialogAction("▶ Phát ngay trong Player", TmIcons.PlaySolid) {
                        pendingDownloadPrompt = null
                        BrowserPlayerActivity.launch(context, listOf(dl), 0)
                    }
                    BrowserDialogAction("⬇ Tải xuống máy", TmIcons.Download) {
                        pendingDownloadPrompt = null
                        BrowserDownloader.startDownload(context, dl)
                    }
                    BrowserDialogAction("☁️ Kéo về Telegram Cloud", TmIcons.Send) {
                        pendingDownloadPrompt = null
                        cloudPullTarget = dl to ""
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingDownloadPrompt = null }) {
                    Text("Hủy", color = Tone.muted)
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

@Composable
private fun BrowserStartPage(
    searchEngine: BrowserSearchEngine,
    adBlockEnabled: Boolean,
    totalBlockedAds: Long,
    bookmarks: List<BrowserBookmark>,
    markedVideos: List<MarkedBrowserVideo>,
    onNavigate: (String) -> Unit,
    onPlayMarked: (MarkedBrowserVideo) -> Unit,
    onOpenMarkedSheet: () -> Unit,
    onOpenDownloads: () -> Unit
) {
    var quickQuery by remember { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Trình duyệt Web", color = Tone.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                // Quick search bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Tone.surfaceHigh)
                        .border(0.7.dp, Tone.outline.copy(alpha = 0.4f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(TmIcons.Search, null, tint = Tone.accent, modifier = Modifier.size(18.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (quickQuery.isEmpty()) {
                            Text("Tìm kiếm với ${searchEngine.displayName} hoặc nhập URL...", color = Tone.muted, fontSize = 13.5.sp)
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
                            "Đi",
                            color = Tone.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { onNavigate(quickQuery) }
                        )
                    }
                }
            }
        }

        // AdBlock & Downloads status strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tone.surface)
                        .border(0.6.dp, Tone.outline.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(if (adBlockEnabled) "🛡️" else "⚠️", fontSize = 20.sp)
                    Column {
                        Text(
                            text = if (adBlockEnabled) "Chặn quảng cáo: Bật" else "Chặn quảng cáo: Tắt",
                            color = Tone.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text("Đã chặn $totalBlockedAds quảng cáo", color = Tone.accent, fontSize = 11.sp)
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Tone.surface)
                        .border(0.6.dp, Tone.outline.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenDownloads)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(TmIcons.Download, null, tint = Tone.accent, modifier = Modifier.size(20.dp))
                    Text("Tải xuống", color = Tone.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Shortcuts grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Truy cập nhanh", color = Tone.muted, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().height(172.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    userScrollEnabled = false
                ) {
                    items(BrowserStore.defaultShortcuts) { sc ->
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Tone.surface)
                                .clickable { onNavigate(sc.url) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Tone.surfaceHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(sc.iconEmoji, fontSize = 18.sp)
                            }
                            Text(sc.title, color = Tone.text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        Text("⭐ Video đã Mark (${markedVideos.size})", color = Tone.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Xem tất cả",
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
                    Text("🔖 Dấu trang (${bookmarks.size})", color = Tone.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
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
                Text("$badgeCount", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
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
            Text("🎬 Video phát hiện trên trang (${videos.size})", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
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
                            SheetActionChip("Phát", TmIcons.PlaySolid, primary = true) { onPlay(idx) }
                            SheetActionChip(if (isMarked) "Đã Mark" else "Mark", if (isMarked) TmIcons.Star else TmIcons.StarOutline, highlighted = isMarked) {
                                onToggleMark(v)
                            }
                            SheetActionChip("Tải về", TmIcons.Download) { onDownload(v) }
                            SheetActionChip("Kéo Tele", TmIcons.Send) { onPullTele(v) }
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
                    Text("+ Tab mới", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
                    Text("🕵️ Tab Ẩn danh", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
                        Text(if (tab.isIncognito) "🕵️" else "🌐", fontSize = 16.sp)
                        Column(Modifier.weight(1f)) {
                            Text(tab.title.ifBlank { "Trang mới" }, color = if (active) Tone.accent else Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tab.url.ifBlank { "about:blank" }, color = Tone.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(
                            TmIcons.Close,
                            contentDescription = "Đóng tab",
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
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0 to "⭐ Mark (${markedVideos.size})",
                    1 to "🔖 Dấu trang (${bookmarks.size})",
                    2 to "🕒 Lịch sử (${history.size})"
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
                        Text(label, color = if (active) Color.Black else Tone.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }

            if (selectedTab == 2 && history.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        "Xóa tất cả lịch sử",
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
                            item { EmptySheetText("Chưa có video nào được Mark.") }
                        } else {
                            items(markedVideos, key = { it.id }) { mv ->
                                Column(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tone.surfaceHigh).padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(mv.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(mv.videoUrl, color = Tone.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SheetActionChip("Phát", TmIcons.PlaySolid, primary = true) { onPlayMarked(mv) }
                                        SheetActionChip("Tải", TmIcons.Download) { onDownloadMarked(mv) }
                                        SheetActionChip("Kéo Tele", TmIcons.Send) { onPullMarkedTele(mv) }
                                        if (mv.pageUrl.isNotBlank()) {
                                            SheetActionChip("Mở trang", TmIcons.OpenExternal) { onOpenUrl(mv.pageUrl) }
                                        }
                                        SheetActionChip("Xóa", TmIcons.Delete) { onRemoveMarked(mv) }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (bookmarks.isEmpty()) {
                            item { EmptySheetText("Chưa có dấu trang nào.") }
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
                            item { EmptySheetText("Lịch sử duyệt web trống.") }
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
            Text("⬇ Tải xuống từ Browser (${downloads.size})", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (downloads.isEmpty()) {
                EmptySheetText("Chưa có video nào được tải từ Browser.")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(downloads, key = { it.id }) { item ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tone.surfaceHigh).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(item.title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val statusText = when (item.status) {
                                BrowserDownloadStatus.QUEUED -> "Đang chờ..."
                                BrowserDownloadStatus.DOWNLOADING -> {
                                    val pct = (item.progressFraction * 100).toInt()
                                    val sizeStr = BrowserDownloader.formatSize(item.downloadedBytes)
                                    if (item.totalBytes > 0L) "Đang tải $pct% ($sizeStr / ${BrowserDownloader.formatSize(item.totalBytes)})"
                                    else "Đang tải ($sizeStr)..."
                                }
                                BrowserDownloadStatus.COMPLETED -> "✅ Hoàn tất (${BrowserDownloader.formatSize(item.totalBytes)})"
                                BrowserDownloadStatus.FAILED -> "❌ Thất bại: ${item.errorMessage}"
                                BrowserDownloadStatus.CANCELLED -> "Đã hủy"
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
                                    SheetActionChip("Phát Offline", TmIcons.PlaySolid, primary = true) { onPlayOffline(item) }
                                    SheetActionChip("Gửi Tele", TmIcons.Send) { onPullTele(item) }
                                } else if (item.status == BrowserDownloadStatus.DOWNLOADING || item.status == BrowserDownloadStatus.QUEUED) {
                                    SheetActionChip("Hủy", TmIcons.Close) { onCancel(item) }
                                }
                                SheetActionChip("Xóa", TmIcons.Delete) { onDelete(item) }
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
    adBlockEnabled: Boolean,
    totalBlockedAds: Long,
    isDesktopMode: Boolean,
    darkWebEnabled: Boolean,
    searchEngine: BrowserSearchEngine,
    hasActivePage: Boolean,
    activeDownloadCount: Int,
    onToggleAdBlock: () -> Unit,
    onToggleDesktop: () -> Unit,
    onToggleDarkWeb: () -> Unit,
    onSelectSearchEngine: (BrowserSearchEngine) -> Unit,
    onFindInPage: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLibrary: () -> Unit,
    onCopyPageUrl: () -> Unit,
    onClearCacheAndCookies: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Tone.surface, contentColor = Tone.text) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Tùy chọn Trình duyệt", color = Tone.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)

            BrowserToggleRow("🛡️ Chặn quảng cáo & Popup (đã chặn $totalBlockedAds)", adBlockEnabled, onToggleAdBlock)
            BrowserToggleRow("🖥️ Chế độ trang web cho máy tính (Desktop)", isDesktopMode, onToggleDesktop)
            BrowserToggleRow("🌙 Chế độ nền tối cho trang web (Dark Web)", darkWebEnabled, onToggleDarkWeb)

            // Search engine picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Công cụ tìm kiếm", color = Tone.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrowserSearchEngine.entries.forEach { eng ->
                        val active = eng == searchEngine
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Tone.accent else Tone.surfaceHigh)
                                .clickable { onSelectSearchEngine(eng) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(eng.displayName, color = if (active) Color.Black else Tone.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    BrowserDialogAction("Mark & Dấu trang", TmIcons.Star, onOpenLibrary)
                }
                Box(Modifier.weight(1f)) {
                    BrowserDialogAction(
                        if (activeDownloadCount > 0) "Tải xuống ($activeDownloadCount)" else "Tải xuống",
                        TmIcons.Download,
                        onOpenDownloads
                    )
                }
            }

            if (hasActivePage) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        BrowserDialogAction("Tìm trong trang", TmIcons.Search, onFindInPage)
                    }
                    Box(Modifier.weight(1f)) {
                        BrowserDialogAction("Copy URL", TmIcons.Copy, onCopyPageUrl)
                    }
                }
            }

            BrowserDialogAction("🧹 Xóa Cache & Cookies trình duyệt", TmIcons.Delete, onClearCacheAndCookies)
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
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Tone.accent)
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
        Icon(icon, null, tint = if (primary) Color.Black else if (highlighted) Tone.accent else Tone.text, modifier = Modifier.size(14.dp))
        Text(label, color = if (primary) Color.Black else if (highlighted) Tone.accent else Tone.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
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
    onTabUpdate: ((BrowserTabInfo) -> BrowserTabInfo) -> Unit,
    onVideoDetected: (DetectedBrowserVideo) -> Unit,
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
            fun onVideoDetected(videoUrl: String, pageTitle: String, quality: String, mime: String) {
                wv.post {
                    val curUrl = wv.url.orEmpty()
                    val cookies = runCatching { CookieManager.getInstance().getCookie(curUrl).orEmpty() }.getOrDefault("")
                    onVideoDetected(
                        DetectedBrowserVideo(
                            url = videoUrl,
                            title = pageTitle.ifBlank { wv.title.orEmpty() },
                            pageUrl = curUrl,
                            referer = curUrl,
                            userAgent = wv.settings.userAgentString,
                            cookies = cookies,
                            mimeType = mime,
                            qualityLabel = quality
                        )
                    )
                }
            }

            @JavascriptInterface
            fun onAdBlocked(target: String) {
                wv.post { onAdBlocked() }
            }
        },
        "TMPlayerBrowserBridge"
    )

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
            if (adBlockEnabledProvider() && BrowserAdBlocker.isAdUrl(url, currentPageHost)) {
                view.post { onAdBlocked() }
                return BrowserAdBlocker.emptyResponse()
            }
            val accept = request.requestHeaders["Accept"].orEmpty()
            if (BrowserAdBlocker.looksLikePlayableVideoUrl(url, accept)) {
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
                            userAgent = uaSnap,
                            cookies = cookies
                        )
                    )
                }
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            currentPageUrl = url
            currentPageHost = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
            currentUserAgent = view.settings.userAgentString
            onTabUpdate {
                it.copy(
                    url = url,
                    isLoading = true,
                    canGoBack = view.canGoBack(),
                    canGoForward = view.canGoForward()
                )
            }
            onUrlLoaded(url, itOrFallbackTitle(view.title, url))
        }

        override fun onPageFinished(view: WebView, url: String) {
            currentPageUrl = url
            currentPageHost = runCatching { Uri.parse(url).host?.lowercase().orEmpty() }.getOrDefault("")
            currentPageTitle = view.title.orEmpty()
            currentUserAgent = view.settings.userAgentString
            val js = BrowserAdBlocker.buildCosmeticAndSnifferJs(adBlockEnabledProvider(), darkWebEnabledProvider())
            view.evaluateJavascript(js, null)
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

    if (initialUrl.isNotBlank()) {
        wv.loadUrl(initialUrl)
    }
    return wv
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
