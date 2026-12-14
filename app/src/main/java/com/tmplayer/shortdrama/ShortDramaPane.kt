package com.tmplayer.shortdrama

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tmplayer.movie.MovieImageLoader
import com.tmplayer.ui.components.LocalBottomChrome
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToLong

internal class ShortDramaCatalogCache {
    var loaded by mutableStateOf(false)
    var items by mutableStateOf<List<ShortDramaItem>>(emptyList())
    var page by mutableIntStateOf(1)
    var hasMore by mutableStateOf(true)
    var isLoading by mutableStateOf(false)
    var isLoadingMore by mutableStateOf(false)
}

internal object ShortDramaCatalogState {
    var activeSource by mutableStateOf(ShortDramaSource.PhimNganOnline)
    var selectedCategory by mutableStateOf("")
    var searchQuery by mutableStateOf("")
    var submittedSearch by mutableStateOf("")
    val caches = mutableStateMapOf<String, ShortDramaCatalogCache>()
}

private sealed interface ShortDramaPlayerSession {
    data class Series(
        val detail: ShortDramaDetail,
        val initialEpisodeIndex: Int = 0,
        val initialSeekMs: Long = 0L
    ) : ShortDramaPlayerSession

    data class ReelsFeed(
        val items: List<ShortDramaItem>,
        val initialIndex: Int = 0
    ) : ShortDramaPlayerSession
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortDramaPane(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val bottomChrome = LocalBottomChrome.current

    LaunchedEffect(Unit) {
        ShortDramaStore.init(context)
    }

    val watchlist by ShortDramaStore.watchlistFlow.collectAsState()
    val history by ShortDramaStore.historyFlow.collectAsState()

    var activeSource by ShortDramaCatalogState::activeSource
    var selectedCategory by ShortDramaCatalogState::selectedCategory
    var searchQuery by ShortDramaCatalogState::searchQuery
    var submittedSearch by ShortDramaCatalogState::submittedSearch

    val activeKey = "${activeSource.name}|$selectedCategory|${submittedSearch.trim()}"
    val activeCatalog = ShortDramaCatalogState.caches.getOrPut(activeKey) { ShortDramaCatalogCache() }

    var detailTargetItem by remember { mutableStateOf<ShortDramaItem?>(null) }
    var detailData by remember { mutableStateOf<ShortDramaDetail?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }

    var activePlayerSession by remember { mutableStateOf<ShortDramaPlayerSession?>(null) }
    var isPullRefreshing by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val pullState = rememberPullToRefreshState()

    val isLocalMode = submittedSearch.isBlank() && (selectedCategory == "history" || selectedCategory == "watchlist")

    fun loadCatalog(forceRefresh: Boolean) {
        if (isLocalMode) return
        val targetSource = activeSource
        val targetCat = selectedCategory
        val targetSearch = submittedSearch.trim()
        val key = "${targetSource.name}|$targetCat|$targetSearch"
        val bucket = ShortDramaCatalogState.caches.getOrPut(key) { ShortDramaCatalogCache() }

        if (!forceRefresh && bucket.loaded && bucket.items.isNotEmpty()) {
            isPullRefreshing = false
            return
        }
        scope.launch {
            if (!forceRefresh || bucket.items.isEmpty()) {
                bucket.isLoading = true
            }
            try {
                val (list, more) = ShortDramaRepository.getList(
                    source = targetSource,
                    category = targetCat,
                    keyword = targetSearch,
                    page = 1
                )
                bucket.items = list
                bucket.page = 1
                bucket.hasMore = more
                bucket.loaded = true
            } finally {
                bucket.isLoading = false
                isPullRefreshing = false
            }
        }
    }

    fun loadMore() {
        if (isLocalMode || !activeCatalog.hasMore || activeCatalog.isLoading || activeCatalog.isLoadingMore) return
        val nextPage = activeCatalog.page + 1
        val targetSource = activeSource
        val targetCat = selectedCategory
        val targetSearch = submittedSearch.trim()
        val bucket = activeCatalog

        scope.launch {
            bucket.isLoadingMore = true
            try {
                val (moreItems, hasMore) = ShortDramaRepository.getList(
                    source = targetSource,
                    category = targetCat,
                    keyword = targetSearch,
                    page = nextPage
                )
                if (moreItems.isNotEmpty()) {
                    val existing = bucket.items.mapTo(HashSet()) { "${it.source.name}:${it.id}" }
                    val unique = moreItems.filter { "${it.source.name}:${it.id}" !in existing }
                    bucket.items = bucket.items + unique
                    bucket.page = nextPage
                }
                bucket.hasMore = hasMore && moreItems.isNotEmpty()
            } finally {
                bucket.isLoadingMore = false
            }
        }
    }

    fun openDetail(item: ShortDramaItem) {
        detailTargetItem = item
        detailData = null
        isLoadingDetail = true
        scope.launch {
            try {
                detailData = ShortDramaRepository.getDetail(item)
            } finally {
                isLoadingDetail = false
            }
        }
    }

    fun openSeriesDirectly(item: ShortDramaItem, episodeIndex: Int? = null, positionMs: Long? = null) {
        scope.launch {
            val detail = ShortDramaRepository.getDetail(item)
            if (detail != null && detail.episodes.isNotEmpty()) {
                val saved = ShortDramaStore.getProgress(item)
                val targetEpIdx = (episodeIndex ?: ((saved?.episodeNumber ?: 1) - 1))
                    .coerceIn(0, detail.episodes.lastIndex)
                val targetEpNum = detail.episodes.getOrNull(targetEpIdx)?.number ?: (targetEpIdx + 1)
                val rawSeek = positionMs ?: if (saved != null && saved.episodeNumber == targetEpNum) {
                    saved.positionMs
                } else {
                    0L
                }
                val seekMs = if (saved != null && saved.durationMs > 0L && rawSeek >= saved.durationMs - 2_000L) {
                    0L
                } else {
                    rawSeek.coerceAtLeast(0L)
                }
                activePlayerSession = ShortDramaPlayerSession.Series(
                    detail = detail,
                    initialEpisodeIndex = targetEpIdx,
                    initialSeekMs = seekMs
                )
            } else {
                Toast.makeText(context, "Không tìm thấy tập phim khả dụng", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(activeKey) {
        if (!isLocalMode) {
            loadCatalog(forceRefresh = false)
        }
    }

    // Infinite scroll trigger
    val shouldLoadMore by remember(activeCatalog) {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val total = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 4
        }
    }
    LaunchedEffect(shouldLoadMore, activeCatalog.items.size) {
        if (shouldLoadMore) loadMore()
    }

    val displayedItems: List<ShortDramaItem> = when {
        submittedSearch.isBlank() && selectedCategory == "history" -> history.map { it.item }
        submittedSearch.isBlank() && selectedCategory == "watchlist" -> watchlist
        else -> activeCatalog.items
    }

    val isHomeDefault = submittedSearch.isBlank() && selectedCategory.isBlank()
    val heroItems = if (isHomeDefault) displayedItems.take(6) else emptyList()
    val gridItems = if (heroItems.isNotEmpty() && displayedItems.size > 6) {
        displayedItems
    } else {
        displayedItems
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tone.background)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // =================================================================
            // 1. HEADER BAR: Brand + Reels Mode Button + Source Pills
            // =================================================================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Tone.background)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ShortDrama AI",
                            color = Tone.text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Tone.accent.copy(alpha = 0.18f))
                                .border(0.6.dp, Tone.accent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "VIETSUB",
                                color = Tone.accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Nút Lướt Reels (mở ngay màn trình phát dọc TikTok-style)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Tone.accent)
                            .clickable(enabled = displayedItems.isNotEmpty()) {
                                if (displayedItems.isNotEmpty()) {
                                    activePlayerSession = ShortDramaPlayerSession.ReelsFeed(
                                        items = displayedItems,
                                        initialIndex = 0
                                    )
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = TmIcons.PlaySolid,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Lướt Reels",
                            color = Color.Black,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Source Switcher Pills (3 nguồn AI & ShortDrama đa dạng)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ShortDramaSource.entries.forEach { src ->
                        val selected = activeSource == src
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (selected) Tone.accent else Tone.surfaceHigh)
                                .border(
                                    0.6.dp,
                                    if (selected) Tone.accent else Tone.outline.copy(alpha = 0.35f),
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    if (activeSource != src) {
                                        activeSource = src
                                        selectedCategory = if (src == ShortDramaSource.PhimNganNet) "Phim AI" else ""
                                        submittedSearch = ""
                                        searchQuery = ""
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = src.displayName,
                                color = if (selected) Color.Black else Tone.text.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                // Search Bar (Tìm kiếm tổng hợp đa nguồn)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Tone.surfaceHigh)
                        .border(0.6.dp, Tone.outline.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = TmIcons.Search,
                        contentDescription = null,
                        tint = Tone.muted,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Tìm phim AI, tổng tài, trọng sinh, xuyên không...",
                                color = Tone.muted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Tone.text, fontSize = 13.sp),
                            cursorBrush = SolidColor(Tone.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    submittedSearch = searchQuery.trim()
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                submittedSearch = ""
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = TmIcons.Close,
                                contentDescription = "Xóa tìm kiếm",
                                tint = Tone.muted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // =================================================================
            // 2. FILTER CHIPS ROW
            // =================================================================
            val filterOptions = remember(activeSource) {
                ShortDramaFilterData.categoriesFor(activeSource)
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filterOptions, key = { it.slug + it.label }) { opt ->
                    val selected = submittedSearch.isBlank() && selectedCategory == opt.slug
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) Tone.accent.copy(alpha = 0.22f) else Tone.surfaceHigh)
                            .border(
                                0.8.dp,
                                if (selected) Tone.accent else Tone.outline.copy(alpha = 0.25f),
                                RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                submittedSearch = ""
                                searchQuery = ""
                                selectedCategory = opt.slug
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = opt.label,
                            color = if (selected) Tone.accent else Tone.text.copy(alpha = 0.85f),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // =================================================================
            // 3. MAIN CATALOG CONTENT WITH PULL TO REFRESH
            // =================================================================
            PullToRefreshBox(
                isRefreshing = isPullRefreshing,
                onRefresh = {
                    if (!isLocalMode) {
                        isPullRefreshing = true
                        loadCatalog(forceRefresh = true)
                    }
                },
                state = pullState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullState,
                        isRefreshing = isPullRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter),
                        color = Tone.accent
                    )
                },
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    activeCatalog.isLoading && displayedItems.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Tone.accent, modifier = Modifier.size(36.dp))
                                Spacer(Modifier.height(10.dp))
                                Text("Đang tải kho Phim Ngắn AI...", color = Tone.muted, fontSize = 13.sp)
                            }
                        }
                    }
                    displayedItems.isEmpty() -> {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("🎬", fontSize = 42.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = when {
                                        submittedSearch.isNotBlank() -> "Không tìm thấy kết quả cho \"$submittedSearch\""
                                        selectedCategory == "history" -> "Bạn chưa xem bộ ShortDrama nào"
                                        selectedCategory == "watchlist" -> "Danh sách theo dõi đang trống"
                                        else -> "Chưa tải được dữ liệu từ nguồn này"
                                    },
                                    color = Tone.text,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(12.dp))
                                if (!isLocalMode) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Tone.accent)
                                            .clickable { loadCatalog(forceRefresh = true) }
                                            .padding(horizontal = 16.dp, vertical = 8.dp)
                                    ) {
                                        Text("Thử tải lại", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val gridColumns = if (activeSource == ShortDramaSource.PhimAiOnline) 2 else 3
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(gridColumns),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 8.dp,
                                bottom = bottomChrome + 24.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(if (gridColumns == 2) 10.dp else 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            // Hero Carousel
                            if (heroItems.isNotEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    ShortDramaHeroCarousel(
                                        items = heroItems,
                                        onPlayNow = { openSeriesDirectly(it) },
                                        onOpenDetail = { item ->
                                            if (ShortDramaStore.getProgress(item) != null) {
                                                openSeriesDirectly(item)
                                            } else {
                                                openDetail(item)
                                            }
                                        }
                                    )
                                }
                            }

                            // Continue Watching Row on Home
                            if (isHomeDefault && history.isNotEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    ShortDramaContinueRow(
                                        records = history.take(10),
                                        onResume = { prog ->
                                            openSeriesDirectly(prog.item, prog.episodeNumber - 1, prog.positionMs)
                                        },
                                        onClear = { ShortDramaStore.clearHistory(context) }
                                    )
                                }
                            }

                            // Section Header
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = when {
                                            submittedSearch.isNotBlank() -> "Kết quả: \"$submittedSearch\" (${displayedItems.size})"
                                            selectedCategory == "history" -> "Đã xem gần đây (${displayedItems.size})"
                                            selectedCategory == "watchlist" -> "Đang theo dõi (${displayedItems.size})"
                                            else -> "${activeSource.displayName} · Tuyển chọn"
                                        },
                                        color = Tone.text,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = activeSource.badge,
                                        color = Tone.accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            // Grid Items
                            items(
                                items = gridItems,
                                key = { "${it.source.name}:${it.id}:${it.slug}" }
                            ) { item ->
                                val itemKey = ShortDramaStore.itemKey(item)
                                val itemProgress = remember(itemKey, history) {
                                    history.firstOrNull { it.key == itemKey }
                                }
                                ShortDramaGridCard(
                                    item = item,
                                    progress = itemProgress,
                                    onClick = {
                                        if (itemProgress != null) {
                                            openSeriesDirectly(item, itemProgress.episodeNumber - 1, itemProgress.positionMs)
                                        } else {
                                            openDetail(item)
                                        }
                                    }
                                )
                            }

                            // Loading more spinner
                            if (activeCatalog.isLoadingMore) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(color = Tone.accent, modifier = Modifier.size(26.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // =====================================================================
        // 4. DETAIL SHEET OVERLAY (Thông tin, Danh sách tập, Xem ngay)
        // =====================================================================
        val currentTarget = detailTargetItem
        if (currentTarget != null) {
            ShortDramaDetailSheet(
                fallbackItem = currentTarget,
                detail = detailData,
                isLoading = isLoadingDetail,
                isFollowed = ShortDramaStore.isInWatchlist(currentTarget) || watchlist.any {
                    ShortDramaStore.itemKey(it) == ShortDramaStore.itemKey(currentTarget)
                },
                progress = ShortDramaStore.getProgress(currentTarget),
                onToggleFollow = {
                    val added = ShortDramaStore.toggleWatchlist(context, detailData?.item ?: currentTarget)
                    Toast.makeText(
                        context,
                        if (added) "Đã thêm vào Theo dõi" else "Đã bỏ Theo dõi",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onPlayEpisode = { detail, epIndex, seekMs ->
                    detailTargetItem = null
                    activePlayerSession = ShortDramaPlayerSession.Series(detail, epIndex, seekMs)
                },
                onSelectRelated = { rel ->
                    openDetail(rel)
                },
                onDismiss = {
                    detailTargetItem = null
                    detailData = null
                }
            )
        }

        // =====================================================================
        // 5. FULLSCREEN VERTICAL SHORTDRAMA PLAYER (TikTok / DramaBox Mode)
        // =====================================================================
        val session = activePlayerSession
        if (session != null) {
            ShortDramaPlayerDialog(
                session = session,
                onSwitchToSeries = { detail ->
                    activePlayerSession = ShortDramaPlayerSession.Series(detail, 0)
                },
                onClose = { activePlayerSession = null }
            )
        }
    }
}

// =============================================================================
// HERO CAROUSEL & CONTINUE ROW & GRID CARD
// =============================================================================

@Composable
private fun ShortDramaHeroCarousel(
    items: List<ShortDramaItem>,
    onPlayNow: (ShortDramaItem) -> Unit,
    onOpenDetail: (ShortDramaItem) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { items.size })

    LaunchedEffect(pagerState, items.size) {
        if (items.size > 1) {
            while (true) {
                delay(5000)
                if (!pagerState.isScrollInProgress) {
                    val next = (pagerState.currentPage + 1) % items.size
                    pagerState.animateScrollToPage(next)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Tone.surfaceHigh)
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onOpenDetail(item) }
            ) {
                AsyncShortDramaImage(
                    url = item.posterUrl,
                    contentScale = ContentScale.Crop,
                    targetWidth = 600,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.92f)
                                )
                            )
                        )
                )

                // Top badge (episode count / duration only)
                if (item.episodeLabel.isNotBlank()) {
                    SmallPill(
                        text = item.episodeLabel,
                        bg = Tone.accent.copy(alpha = 0.92f),
                        fg = Color.Black,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    )
                }

                // Bottom title + CTA
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = item.title,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.tags.isNotEmpty() || item.category.isNotBlank()) {
                            Text(
                                text = item.tags.take(3).joinToString(" · ").ifBlank { item.category },
                                color = Color.White.copy(alpha = 0.75f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Tone.accent)
                            .clickable { onPlayNow(item) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(TmIcons.PlaySolid, null, tint = Color.Black, modifier = Modifier.size(14.dp))
                        Text("Xem ngay", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Page dots
        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(items.size) { idx ->
                    Box(
                        modifier = Modifier
                            .size(if (pagerState.currentPage == idx) 14.dp else 6.dp, 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (pagerState.currentPage == idx) Tone.accent else Color.White.copy(alpha = 0.4f)
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun ShortDramaContinueRow(
    records: List<ShortDramaProgress>,
    onResume: (ShortDramaProgress) -> Unit,
    onClear: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Tiếp tục xem", color = Tone.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "Xóa lịch sử",
                color = Tone.muted,
                fontSize = 11.sp,
                modifier = Modifier.clickable(onClick = onClear).padding(4.dp)
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(records, key = { it.key }) { prog ->
                val isLandscapeThumb = prog.item.source == ShortDramaSource.PhimAiOnline
                Box(
                    modifier = Modifier
                        .width(if (isLandscapeThumb) 176.dp else 105.dp)
                        .aspectRatio(if (isLandscapeThumb) 16f / 9f else 9f / 14f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Tone.surfaceHigh)
                        .clickable { onResume(prog) }
                ) {
                    AsyncShortDramaImage(
                        url = prog.item.posterUrl,
                        contentScale = ContentScale.Crop,
                        targetWidth = if (isLandscapeThumb) 480 else 360,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Tone.accent)
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text("Tập ${prog.episodeNumber}", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = prog.item.title,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 7.dp, end = 7.dp, bottom = 9.dp)
                    )
                    if (prog.durationMs > 0L) {
                        val frac = (prog.positionMs.toFloat() / prog.durationMs.toFloat()).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color.White.copy(alpha = 0.25f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(frac)
                                    .background(Tone.accent)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortDramaGridCard(
    item: ShortDramaItem,
    progress: ShortDramaProgress? = null,
    onClick: () -> Unit
) {
    val isLandscapeThumb = item.source == ShortDramaSource.PhimAiOnline
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (isLandscapeThumb) 16f / 9f else 9f / 14f)
                .clip(RoundedCornerShape(10.dp))
                .background(Tone.surfaceHigh)
                .border(0.5.dp, Tone.outline.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
        ) {
            AsyncShortDramaImage(
                url = item.posterUrl,
                contentScale = ContentScale.Crop,
                targetWidth = if (isLandscapeThumb) 480 else 360,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isLandscapeThumb) 38.dp else 52.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))
                    )
            )

            // Top-left watch progress badge (when resumed)
            if (progress != null) {
                SmallPill(
                    text = "Tập ${progress.episodeNumber}",
                    bg = Tone.accent,
                    fg = Color.Black,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                )
            }

            // Bottom-right episode count or duration badge only
            if (item.episodeLabel.isNotBlank()) {
                SmallPill(
                    text = item.episodeLabel,
                    bg = Tone.accent.copy(alpha = 0.92f),
                    fg = Color.Black,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = 5.dp,
                            bottom = if (progress != null && progress.durationMs > 0L) 7.dp else 5.dp
                        )
                )
            }
            if (progress != null && progress.durationMs > 0L) {
                val frac = (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(frac)
                            .background(Tone.accent)
                    )
                }
            }
        }

        Text(
            text = item.title,
            color = Tone.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 15.sp
        )
    }
}

@Composable
private fun SmallPill(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =============================================================================
// DETAIL BOTTOM SHEET
// =============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortDramaDetailSheet(
    fallbackItem: ShortDramaItem,
    detail: ShortDramaDetail?,
    isLoading: Boolean,
    isFollowed: Boolean,
    progress: ShortDramaProgress?,
    onToggleFollow: () -> Unit,
    onPlayEpisode: (ShortDramaDetail, Int, Long) -> Unit,
    onSelectRelated: (ShortDramaItem) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val item = detail?.item ?: fallbackItem
    val episodes = detail?.episodes.orEmpty()
    val related = detail?.related.orEmpty()
    val resumeEpIdx = ((progress?.episodeNumber ?: 1) - 1).coerceIn(0, (episodes.size - 1).coerceAtLeast(0))

    // Chunk episodes by 30 for smooth UI when series has 100+ episodes
    val chunkSize = 30
    val totalChunks = ((episodes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
    var selectedChunk by remember(item.id, episodes.size) {
        mutableIntStateOf((resumeEpIdx / chunkSize).coerceIn(0, totalChunks - 1))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Tone.surface,
        contentColor = Tone.text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Tone.muted) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Poster + Title + Meta
            val isLandscapePoster = item.source == ShortDramaSource.PhimAiOnline
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(if (isLandscapePoster) 156.dp else 108.dp)
                        .aspectRatio(if (isLandscapePoster) 16f / 9f else 9f / 14f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Tone.surfaceHigh)
                ) {
                    AsyncShortDramaImage(
                        url = item.posterUrl,
                        contentScale = ContentScale.Crop,
                        targetWidth = if (isLandscapePoster) 480 else 360,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.title,
                        color = Tone.text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.originTitle.isNotBlank()) {
                        Text(
                            text = item.originTitle,
                            color = Tone.muted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SmallPill(item.source.badge, Tone.accent.copy(alpha = 0.2f), Tone.accent)
                        SmallPill(item.audioLabel, Tone.surfaceHigh, Tone.text)
                        if (item.episodeLabel.isNotBlank()) {
                            SmallPill(item.episodeLabel, Tone.surfaceHigh, Tone.text)
                        }
                    }
                    if (item.tags.isNotEmpty()) {
                        Text(
                            text = item.tags.take(5).joinToString(" · "),
                            color = Tone.muted,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Primary Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (detail != null && episodes.isNotEmpty()) Tone.accent else Tone.surfaceHigh)
                        .clickable(enabled = detail != null && episodes.isNotEmpty()) {
                            detail?.let {
                                val resumePos = if (progress != null && progress.episodeNumber == (resumeEpIdx + 1)) {
                                    if (progress.durationMs > 0L && progress.positionMs >= progress.durationMs - 2_000L) 0L else progress.positionMs
                                } else 0L
                                onPlayEpisode(it, resumeEpIdx, resumePos)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(color = Tone.accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(TmIcons.PlaySolid, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (progress != null) "Xem tiếp Tập ${progress.episodeNumber}" else "Xem ShortDrama",
                                color = Color.Black,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isFollowed) Tone.accent.copy(alpha = 0.2f) else Tone.surfaceHigh)
                        .border(
                            0.8.dp,
                            if (isFollowed) Tone.accent else Tone.outline.copy(alpha = 0.35f),
                            RoundedCornerShape(12.dp)
                        )
                        .clickable(onClick = onToggleFollow)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = TmIcons.Favorite,
                            contentDescription = null,
                            tint = if (isFollowed) Tone.accent else Tone.text,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isFollowed) "Đang theo dõi" else "Theo dõi",
                            color = if (isFollowed) Tone.accent else Tone.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Synopsis
            val desc = detail?.description?.ifBlank { item.description }.orEmpty()
            if (desc.isNotBlank()) {
                Text(
                    text = desc,
                    color = Tone.text.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }

            // Episodes List
            if (episodes.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Danh sách tập (${episodes.size})",
                        color = Tone.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (totalChunks > 1) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            repeat(totalChunks) { cIdx ->
                                val start = cIdx * chunkSize + 1
                                val end = ((cIdx + 1) * chunkSize).coerceAtMost(episodes.size)
                                val active = cIdx == selectedChunk
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) Tone.accent else Tone.surfaceHigh)
                                        .clickable { selectedChunk = cIdx }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "$start-$end",
                                        color = if (active) Color.Black else Tone.text,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                val sliceStart = selectedChunk * chunkSize
                val sliceEnd = ((selectedChunk + 1) * chunkSize).coerceAtMost(episodes.size)
                val slice = episodes.subList(sliceStart, sliceEnd)

                // Grid 5 columns using Rows
                val rows = slice.chunked(5)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEachIndexed { rowIdx, rowEps ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowEps.forEachIndexed { colIdx, ep ->
                                val globalIdx = sliceStart + rowIdx * 5 + colIdx
                                val isCurrent = progress?.episodeNumber == ep.number
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isCurrent) Tone.accent.copy(alpha = 0.25f) else Tone.surfaceHigh)
                                        .border(
                                            0.8.dp,
                                            if (isCurrent) Tone.accent else Tone.outline.copy(alpha = 0.25f),
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            detail?.let {
                                                val epSeek = if (isCurrent && progress != null) progress.positionMs else 0L
                                                onPlayEpisode(it, globalIdx, epSeek)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (episodes.size == 1) "Full" else "${ep.number}",
                                        color = if (isCurrent) Tone.accent else Tone.text,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            repeat(5 - rowEps.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else if (!isLoading) {
                Text(
                    text = "Chưa lấy được danh sách tập từ máy chủ. Vui lòng thử lại hoặc đổi nguồn.",
                    color = Tone.muted,
                    fontSize = 12.sp
                )
            }

            // Related Dramas
            if (related.isNotEmpty()) {
                Text("Phim tương tự", color = Tone.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(related, key = { it.slug + it.id }) { rel ->
                        val isRelLandscape = rel.source == ShortDramaSource.PhimAiOnline
                        Box(modifier = Modifier.width(if (isRelLandscape) 168.dp else 100.dp)) {
                            ShortDramaGridCard(item = rel, onClick = { onSelectRelated(rel) })
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// FULLSCREEN VERTICAL SHORTDRAMA PLAYER (TikTok / DramaBox / ReelShort)
// =============================================================================

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ShortDramaPlayerDialog(
    session: ShortDramaPlayerSession,
    onSwitchToSeries: (ShortDramaDetail) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = {
            (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            onClose()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val lifecycleOwner = LocalLifecycleOwner.current

        var isLandscapeFullscreen by remember { mutableStateOf(false) }
        var autoScrollEnabled by remember { mutableStateOf(true) }

        BackHandler {
            if (isLandscapeFullscreen) {
                isLandscapeFullscreen = false
            } else {
                onClose()
            }
        }

        val isSeriesMode = session is ShortDramaPlayerSession.Series
        val seriesDetail = (session as? ShortDramaPlayerSession.Series)?.detail
        val reelsItems = (session as? ShortDramaPlayerSession.ReelsFeed)?.items.orEmpty()

        val pageCount = if (isSeriesMode) {
            seriesDetail?.episodes?.size?.coerceAtLeast(1) ?: 1
        } else {
            reelsItems.size.coerceAtLeast(1)
        }
        val initialPage = when (session) {
            is ShortDramaPlayerSession.Series -> session.initialEpisodeIndex.coerceIn(0, pageCount - 1)
            is ShortDramaPlayerSession.ReelsFeed -> session.initialIndex.coerceIn(0, pageCount - 1)
        }
        val pagerState = rememberPagerState(initialPage = initialPage) { pageCount }
        val latestPageCount by rememberUpdatedState(pageCount)
        val latestAutoScroll by rememberUpdatedState(autoScrollEnabled)

        LaunchedEffect(session) {
            pagerState.scrollToPage(initialPage)
        }

        // Handle Landscape / Portrait orientation & immersive system bars cleanly
        LaunchedEffect(isLandscapeFullscreen) {
            val activity = context as? Activity
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            dialogWindow?.let { w ->
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                w.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
            }
            if (isLandscapeFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                listOfNotNull(activity?.window, dialogWindow).forEach { w ->
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                        w.attributes = w.attributes.apply {
                            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                    WindowCompat.getInsetsController(w, w.decorView).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsetsCompat.Type.systemBars())
                    }
                }
            } else {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                listOfNotNull(activity?.window, dialogWindow).forEach { w ->
                    WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }

        var currentStream by remember { mutableStateOf<ShortDramaStream?>(null) }
        var resolvedReelDetail by remember { mutableStateOf<ShortDramaDetail?>(null) }
        var isResolving by remember { mutableStateOf(true) }
        var playerError by remember { mutableStateOf<String?>(null) }
        var retrySignal by remember { mutableIntStateOf(0) }

        var isPlaying by remember { mutableStateOf(true) }
        var isBuffering by remember { mutableStateOf(true) }
        var isYtStarted by remember { mutableStateOf(false) }
        var currentPosMs by remember { mutableLongStateOf(0L) }
        var durationMs by remember { mutableLongStateOf(0L) }
        var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
        var isHoldingSpeed by remember { mutableStateOf(false) }
        var isMuted by remember { mutableStateOf(false) }
        var showSubtitles by remember { mutableStateOf(true) }
        var useZoomCrop by remember { mutableStateOf(!isSeriesMode) } // Reels fills 9:16; Series respects video ratio or user toggle
        var showControls by remember { mutableStateOf(true) }
        var lastControlInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var showEpisodesSheet by remember { mutableStateOf(false) }
        var showSettingsSheet by remember { mutableStateOf(false) }
        var doubleTapFeedback by remember { mutableStateOf<String?>(null) }
        var centerSwipeHint by remember { mutableStateOf<String?>(null) }
        var isGestureScrubbing by remember { mutableStateOf(false) }
        var gestureScrubTargetMs by remember { mutableLongStateOf(0L) }
        var gestureScrubDeltaMs by remember { mutableLongStateOf(0L) }
        var isPausedByLifecycle by remember { mutableStateOf(false) }
        var activeVideoHeight by remember { mutableIntStateOf(0) }
        var pendingInitialSeekMs by remember(session) {
            mutableLongStateOf((session as? ShortDramaPlayerSession.Series)?.initialSeekMs ?: 0L)
        }
        var pendingSeekForPage by remember { mutableLongStateOf(0L) }
        var loadedEpisodeKey by remember(session) { mutableStateOf("") }
        var loadedItemForPlayer by remember(session) { mutableStateOf<ShortDramaItem?>(null) }
        var loadedEpisodeForPlayer by remember(session) { mutableStateOf<ShortDramaEpisode?>(null) }

        fun bumpControlsInteraction() {
            lastControlInteractionMs = System.currentTimeMillis()
        }

        val hasYoutubeId = !currentStream?.youtubeVideoId.isNullOrBlank()
        val isYouTubeMode = currentStream?.useEmbedPlayer == true && hasYoutubeId
        val latestCurrentStream by rememberUpdatedState(currentStream)
        val watchlist by ShortDramaStore.watchlistFlow.collectAsState()

        // Single ExoPlayer instance reused smoothly across vertical page swipes, always favoring highest resolution
        val httpFactory = remember {
            DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
                .setAllowCrossProtocolRedirects(true)
        }

        val mediaSourceFactory = remember(httpFactory) {
            DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
        }

        val exoPlayer = remember {
            val trackSelector = DefaultTrackSelector(context).apply {
                parameters = buildUponParameters()
                    .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                    .setMaxVideoBitrate(Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(true)
                    .build()
            }
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 60_000, 1_000, 2_000)
                .setBackBuffer(30_000, true)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
            val renderersFactory = DefaultRenderersFactory(context)
                .setEnableDecoderFallback(true)
            ExoPlayer.Builder(context, renderersFactory)
                .setTrackSelector(trackSelector)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
                .apply {
                    playWhenReady = true
                }
        }

        fun prepareExoPlayerStream(targetStream: ShortDramaStream, seekMs: Long) {
            val ua = targetStream.userAgent.ifBlank {
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
            }
            httpFactory.setUserAgent(ua)
            if (targetStream.referer.isNotBlank()) {
                val ref = targetStream.referer
                val origin = ref.trimEnd('/').substringBefore("/phim").let {
                    if (it.startsWith("http")) it else ref.trimEnd('/')
                }
                httpFactory.setDefaultRequestProperties(
                    mapOf(
                        "Referer" to ref,
                        "Origin" to origin,
                        "Accept" to "*/*"
                    )
                )
            } else {
                httpFactory.setDefaultRequestProperties(mapOf("Accept" to "*/*"))
            }

            val mediaItemBuilder = MediaItem.Builder().setUri(targetStream.streamUrl)
            if (targetStream.streamUrl.contains(".m3u8", ignoreCase = true) ||
                targetStream.streamUrl.contains("playlist", ignoreCase = true) ||
                targetStream.streamUrl.contains("hls_playlist", ignoreCase = true)
            ) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            val videoItem = mediaItemBuilder.build()
            if (targetStream.audioStreamUrl.isNotBlank()) {
                val videoSource = mediaSourceFactory.createMediaSource(videoItem)
                val audioSource = mediaSourceFactory.createMediaSource(MediaItem.fromUri(targetStream.audioStreamUrl))
                val mergedSource = MergingMediaSource(videoSource, audioSource)
                exoPlayer.setMediaSource(mergedSource, if (seekMs > 1_000L) seekMs else 0L)
            } else {
                exoPlayer.setMediaItem(videoItem, if (seekMs > 1_000L) seekMs else 0L)
            }
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }

        // Current active item & episode (must be declared early so lifecycle/dispose can persist progress)
        val activePage = pagerState.settledPage
        val activeItem: ShortDramaItem? = if (isSeriesMode) {
            seriesDetail?.item
        } else {
            reelsItems.getOrNull(activePage)
        }
        val activeEpisode: ShortDramaEpisode? = if (isSeriesMode) {
            seriesDetail?.episodes?.getOrNull(activePage)
        } else {
            resolvedReelDetail?.episodes?.firstOrNull()
        }
        val latestActiveItem by rememberUpdatedState(activeItem)
        val latestActiveEpisode by rememberUpdatedState(activeEpisode)
        val latestIsYouTubeMode by rememberUpdatedState(isYouTubeMode)
        val latestPosMs by rememberUpdatedState(currentPosMs)
        val latestDurMs by rememberUpdatedState(durationMs)

        fun persistProgressNow(item: ShortDramaItem? = loadedItemForPlayer, ep: ShortDramaEpisode? = loadedEpisodeForPlayer) {
            if (item == null || ep == null) return
            val expectedKey = "${ShortDramaStore.itemKey(item)}:${ep.number}"
            if (loadedEpisodeKey != expectedKey) return
            val pos = if (latestIsYouTubeMode) latestPosMs else exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = if (latestIsYouTubeMode) latestDurMs else exoPlayer.duration.coerceAtLeast(0L)
            if (pos >= 1_000L) {
                ShortDramaStore.recordProgress(context, item, ep.number, pos, dur)
            } else {
                val existing = ShortDramaStore.getProgress(item)
                if (existing == null || existing.episodeNumber != ep.number) {
                    ShortDramaStore.recordProgress(context, item, ep.number, 0L, dur)
                }
            }
        }

        // Keep screen on during playback & cleanly restore orientation/bars/player on exit
        DisposableEffect(Unit) {
            val activity = context as? Activity
            val window = activity?.window
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            fun fallbackToNextCandidate(reason: String? = null, errorCodeName: String? = null) {
                val streamNow = latestCurrentStream
                if (streamNow != null && !streamNow.useEmbedPlayer && streamNow.fallbackStreams.isNotEmpty()) {
                    val next = streamNow.fallbackStreams.first()
                    val nextStream = streamNow.copy(
                        streamUrl = next.videoUrl,
                        audioStreamUrl = next.audioUrl,
                        selectedQualityLabel = next.label.ifBlank { streamNow.selectedQualityLabel },
                        fallbackStreams = streamNow.fallbackStreams.drop(1)
                    )
                    val resumeAt = exoPlayer.currentPosition.coerceAtLeast(pendingSeekForPage)
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    activeVideoHeight = next.height
                    playerError = null
                    isBuffering = true
                    currentStream = nextStream
                    if (next.height > 0) {
                        ShortDramaStore.setYoutubePreferredHeight(context, next.height)
                    }
                    if (!reason.isNullOrBlank()) {
                        Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                    }
                    prepareExoPlayerStream(nextStream, resumeAt)
                } else if (streamNow != null && streamNow.youtubeVideoId.isNotBlank() && !streamNow.useEmbedPlayer) {
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    playerError = null
                    isYtStarted = false
                    isBuffering = true
                    currentStream = streamNow.copy(
                        streamUrl = "https://www.youtube.com/watch?v=${streamNow.youtubeVideoId}",
                        referer = "https://phimai.online/",
                        useEmbedPlayer = true,
                        audioStreamUrl = "",
                        fallbackStreams = emptyList()
                    )
                } else if (!errorCodeName.isNullOrBlank()) {
                    playerError = "Không phát được video ($errorCodeName). Thử lại hoặc chuyển tập."
                    isBuffering = false
                }
            }

            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                    if (!playing) {
                        persistProgressNow()
                    }
                }
                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                    if (videoSize.height > 0) {
                        activeVideoHeight = if (videoSize.width > 0) {
                            minOf(videoSize.width, videoSize.height)
                        } else {
                            videoSize.height
                        }
                    }
                }
                override fun onTracksChanged(tracks: Tracks) {
                    val streamNow = latestCurrentStream ?: return
                    if (streamNow.useEmbedPlayer || streamNow.audioStreamUrl.isBlank()) return
                    val videoGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                    val audioSelected = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                    if (videoGroups.isNotEmpty() && videoGroups.none { it.isSelected } && audioSelected) {
                        fallbackToNextCandidate(
                            reason = "Thiết bị không hỗ trợ phát chất lượng này, chuyển về chất lượng ổn định hơn"
                        )
                    }
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    isBuffering = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) {
                        val seekTarget = pendingSeekForPage
                        if (seekTarget > 1_000L) {
                            pendingSeekForPage = 0L
                            if (abs(exoPlayer.currentPosition - seekTarget) > 2_500L) {
                                exoPlayer.seekTo(seekTarget)
                                currentPosMs = seekTarget
                            }
                        }
                    }
                    if (playbackState == Player.STATE_ENDED && latestAutoScroll) {
                        val nextPage = pagerState.currentPage + 1
                        if (nextPage < latestPageCount) {
                            scope.launch { pagerState.animateScrollToPage(nextPage) }
                        }
                    }
                }
                override fun onPlayerError(error: PlaybackException) {
                    fallbackToNextCandidate(errorCodeName = error.errorCodeName)
                }
            }
            exoPlayer.addListener(listener)
            onDispose {
                persistProgressNow()
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                window?.let { w ->
                    w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
                }
                exoPlayer.removeListener(listener)
                exoPlayer.release()
            }
        }

        // Persist outgoing episode/reel progress whenever activePage changes
        DisposableEffect(activePage) {
            val itemForPage = activeItem
            val epForPage = activeEpisode
            onDispose {
                persistProgressNow(itemForPage, epForPage)
            }
        }

        // Lifecycle pause/resume
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> {
                        persistProgressNow()
                        if (exoPlayer.isPlaying) {
                            isPausedByLifecycle = true
                            exoPlayer.pause()
                        }
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        if (isPausedByLifecycle) {
                            isPausedByLifecycle = false
                            exoPlayer.play()
                        }
                    }
                    else -> {}
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        // Auto-hide controls after 3.5s while playing
        LaunchedEffect(showControls, lastControlInteractionMs, isPlaying, isResolving, isGestureScrubbing, showSettingsSheet, showEpisodesSheet, isYouTubeMode) {
            if (showControls && isPlaying && !isResolving && !isGestureScrubbing && !showSettingsSheet && !showEpisodesSheet && !isYouTubeMode) {
                delay(3_500L)
                if (System.currentTimeMillis() - lastControlInteractionMs >= 3_300L &&
                    isPlaying && !isGestureScrubbing && !showSettingsSheet && !showEpisodesSheet
                ) {
                    showControls = false
                }
            }
        }

        // Resolve & load stream whenever activePage changes
        LaunchedEffect(session, activePage, retrySignal) {
            // Clear loaded episode tracking BEFORE stopping ExoPlayer so onIsPlayingChanged(false)
            // cannot write the previous episode's currentPosition under the incoming episode number.
            loadedEpisodeKey = ""
            loadedItemForPlayer = null
            loadedEpisodeForPlayer = null
            pendingSeekForPage = 0L
            isResolving = true
            playerError = null
            currentStream = null
            resolvedReelDetail = null
            isYtStarted = false
            activeVideoHeight = 0
            currentPosMs = 0L
            durationMs = 0L
            exoPlayer.stop()
            exoPlayer.clearMediaItems()

            val targetItem = activeItem
            if (targetItem == null) {
                isResolving = false
                playerError = "Không tìm thấy phim"
                return@LaunchedEffect
            }

            val epToPlay: ShortDramaEpisode?
            val itemForPlay: ShortDramaItem
            if (isSeriesMode) {
                itemForPlay = targetItem
                epToPlay = seriesDetail?.episodes?.getOrNull(activePage)
            } else {
                val det = ShortDramaRepository.getDetail(targetItem)
                resolvedReelDetail = det
                itemForPlay = det?.item ?: targetItem
                epToPlay = det?.episodes?.firstOrNull()
            }

            if (epToPlay == null) {
                isResolving = false
                playerError = "Tập phim này hiện chưa có nguồn phát."
                return@LaunchedEffect
            }

            val preferredYtHeight = ShortDramaStore.getYoutubePreferredHeight(context)
            val stream = ShortDramaRepository.resolveStream(itemForPlay, epToPlay, preferredYtHeight)
            if (stream == null || stream.streamUrl.isBlank()) {
                isResolving = false
                playerError = "Máy chủ không trả về link phát hợp lệ."
                return@LaunchedEffect
            }

            // Compute resume position: explicit session initialSeekMs takes priority once, else check saved progress for this episode
            val savedProg = ShortDramaStore.getProgress(itemForPlay)
            val resumeSeekMs = when {
                pendingInitialSeekMs > 1_000L -> {
                    val v = pendingInitialSeekMs
                    pendingInitialSeekMs = 0L
                    v
                }
                savedProg != null && savedProg.episodeNumber == epToPlay.number && savedProg.positionMs > 1_000L -> {
                    pendingInitialSeekMs = 0L
                    if (savedProg.durationMs > 0L && savedProg.positionMs >= savedProg.durationMs - 2_000L) 0L else savedProg.positionMs
                }
                else -> {
                    pendingInitialSeekMs = 0L
                    0L
                }
            }
            pendingSeekForPage = resumeSeekMs
            if (resumeSeekMs > 0L) {
                currentPosMs = resumeSeekMs
            }

            currentStream = stream
            useZoomCrop = stream.isPortrait && !isSeriesMode
            showControls = true
            bumpControlsInteraction()

            if (stream.useEmbedPlayer && stream.youtubeVideoId.isNotBlank()) {
                loadedItemForPlayer = itemForPlay
                loadedEpisodeForPlayer = epToPlay
                loadedEpisodeKey = "${ShortDramaStore.itemKey(itemForPlay)}:${epToPlay.number}"
                isResolving = false
                isBuffering = true
                isPlaying = true
                ShortDramaStore.recordProgress(context, itemForPlay, epToPlay.number, resumeSeekMs, savedProg?.durationMs ?: 0L)
                return@LaunchedEffect
            }

            loadedItemForPlayer = itemForPlay
            loadedEpisodeForPlayer = epToPlay
            loadedEpisodeKey = "${ShortDramaStore.itemKey(itemForPlay)}:${epToPlay.number}"
            prepareExoPlayerStream(stream, resumeSeekMs)
            isResolving = false

            ShortDramaStore.recordProgress(context, itemForPlay, epToPlay.number, resumeSeekMs, savedProg?.durationMs ?: 0L)
        }

        // Sync playback speed & mute
        LaunchedEffect(playbackSpeed, isHoldingSpeed) {
            exoPlayer.setPlaybackSpeed(if (isHoldingSpeed) 2.0f else playbackSpeed)
        }
        LaunchedEffect(isMuted) {
            exoPlayer.volume = if (isMuted) 0f else 1f
        }

        // Poll progress + record history periodically
        LaunchedEffect(exoPlayer, activePage, currentStream) {
            var lastSavedAt = 0L
            while (true) {
                val s = currentStream
                val itemLoaded = loadedItemForPlayer
                val epLoaded = loadedEpisodeForPlayer
                val isCurrentEpisodeLoaded = itemLoaded != null && epLoaded != null &&
                    loadedEpisodeKey == "${ShortDramaStore.itemKey(itemLoaded)}:${epLoaded.number}" &&
                    !isResolving
                if (isCurrentEpisodeLoaded && s != null && (!s.useEmbedPlayer || s.youtubeVideoId.isBlank())) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    if (!isGestureScrubbing) {
                        currentPosMs = pos
                    }
                    durationMs = dur
                    val now = System.currentTimeMillis()
                    if (pos > 1_500L && now - lastSavedAt > 3_000L) {
                        lastSavedAt = now
                        ShortDramaStore.recordProgress(context, itemLoaded!!, epLoaded!!.number, pos, dur)
                    }
                }
                delay(200L)
            }
        }

        LaunchedEffect(doubleTapFeedback) {
            if (doubleTapFeedback != null) {
                delay(800)
                doubleTapFeedback = null
            }
        }

        // Current synced subtitle cue
        val activeSubtitleText = remember(currentPosMs, currentStream, showSubtitles) {
            if (!showSubtitles) return@remember null
            val cues = currentStream?.cues.orEmpty()
            cues.firstOrNull { currentPosMs in it.startMs..it.endMs }?.text
        }

        val centerSwipeThresholdPx = with(density) { 56.dp.toPx() }
        val pageBgColor = if (isYouTubeMode) Color.Transparent else Color.Black

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(pageBgColor)
        ) {
            val renderPage: @Composable (Int) -> Unit = { page ->
                val pageItem = if (isSeriesMode) seriesDetail?.item else reelsItems.getOrNull(page)
                val isCurrentPage = page == activePage

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(pageBgColor)
                        .pointerInput(isCurrentPage, isYouTubeMode) {
                            if (!isCurrentPage || isYouTubeMode) return@pointerInput
                            detectTapGestures(
                                onTap = {
                                    showControls = !showControls
                                    if (showControls) bumpControlsInteraction()
                                },
                                onDoubleTap = { offset ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    when {
                                        offset.x < w * 0.35f -> {
                                            val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                            exoPlayer.seekTo(target)
                                            currentPosMs = target
                                            doubleTapFeedback = "⏪ -10s"
                                        }
                                        offset.x > w * 0.65f -> {
                                            val dur = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                            val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(dur)
                                            exoPlayer.seekTo(target)
                                            currentPosMs = target
                                            doubleTapFeedback = "⏩ +10s"
                                        }
                                        else -> {
                                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                            bumpControlsInteraction()
                                        }
                                    }
                                },
                                onLongPress = {
                                    isHoldingSpeed = true
                                },
                                onPress = {
                                    tryAwaitRelease()
                                    if (isHoldingSpeed) isHoldingSpeed = false
                                }
                            )
                        }
                        .pointerInput(isCurrentPage, isYouTubeMode, durationMs) {
                            if (!isCurrentPage || isYouTubeMode) return@pointerInput
                            var dragStartPosMs = 0L
                            var accumDx = 0f
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    val dur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                                    if (dur <= 0L) return@detectHorizontalDragGestures
                                    dragStartPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                                    accumDx = 0f
                                    gestureScrubTargetMs = dragStartPosMs
                                    gestureScrubDeltaMs = 0L
                                    isGestureScrubbing = true
                                    bumpControlsInteraction()
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    val dur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                                    if (dur <= 0L) return@detectHorizontalDragGestures
                                    change.consume()
                                    accumDx += dragAmount
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val spanMs = (dur.toFloat() * 0.65f).coerceIn(45_000f, 1_800_000f)
                                    val rawDelta = (accumDx / w * spanMs).toLong()
                                    val target = (dragStartPosMs + rawDelta).coerceIn(0L, dur)
                                    gestureScrubTargetMs = target
                                    gestureScrubDeltaMs = target - dragStartPosMs
                                    currentPosMs = target
                                    bumpControlsInteraction()
                                },
                                onDragEnd = {
                                    if (isGestureScrubbing) {
                                        val target = gestureScrubTargetMs
                                        exoPlayer.seekTo(target)
                                        currentPosMs = target
                                        val deltaSec = gestureScrubDeltaMs / 1000L
                                        if (abs(deltaSec) >= 1L) {
                                            val sign = if (deltaSec > 0) "+" else ""
                                            doubleTapFeedback = "${if (deltaSec >= 0) "⏩" else "⏪"} ${formatShortTime(target)} (${sign}${deltaSec}s)"
                                        }
                                        persistProgressNow()
                                    }
                                    isGestureScrubbing = false
                                    accumDx = 0f
                                },
                                onDragCancel = {
                                    isGestureScrubbing = false
                                    accumDx = 0f
                                }
                            )
                        }
                        .pointerInput(isCurrentPage, isLandscapeFullscreen, activePage, pageCount) {
                            if (!isCurrentPage || !isLandscapeFullscreen) return@pointerInput
                            var inCenter = false
                            var dragY = 0f
                            detectVerticalDragGestures(
                                onDragStart = { start ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    inCenter = start.x in (w * 0.20f)..(w * 0.80f) &&
                                        start.y in (h * 0.12f)..(h * 0.84f)
                                    dragY = 0f
                                    centerSwipeHint = null
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    if (!inCenter) return@detectVerticalDragGestures
                                    change.consume()
                                    dragY += dragAmount
                                    centerSwipeHint = if (kotlin.math.abs(dragY) >= centerSwipeThresholdPx) {
                                        if (activePage + 1 < pageCount) {
                                            "⏭ Thả để chuyển Tập ${activePage + 2}"
                                        } else {
                                            "Đã là tập cuối"
                                        }
                                    } else {
                                        null
                                    }
                                },
                                onDragEnd = {
                                    centerSwipeHint = null
                                    if (inCenter && kotlin.math.abs(dragY) >= centerSwipeThresholdPx) {
                                        val nextPage = activePage + 1
                                        if (nextPage < pageCount) {
                                            scope.launch { pagerState.animateScrollToPage(nextPage) }
                                            doubleTapFeedback = "⏭ Tập ${nextPage + 1}"
                                        } else {
                                            doubleTapFeedback = "Đã hết danh sách tập"
                                        }
                                    }
                                    inCenter = false
                                    dragY = 0f
                                },
                                onDragCancel = {
                                    centerSwipeHint = null
                                    inCenter = false
                                    dragY = 0f
                                }
                            )
                        }
                ) {
                    if (isCurrentPage) {
                        val activeYtId = currentStream?.youtubeVideoId.orEmpty()
                        if (isYouTubeMode && activeYtId.isNotBlank() && playerError == null) {
                            ShortDramaYouTubeEmbedPlayer(
                                videoId = activeYtId,
                                retrySignal = retrySignal,
                                initialStartSec = (pendingSeekForPage / 1000L).toInt().coerceAtLeast(0),
                                isMuted = isMuted,
                                playbackSpeed = if (isHoldingSpeed) 2.0f else playbackSpeed,
                                onPlaying = {
                                    isYtStarted = true
                                    isPlaying = true
                                    isBuffering = false
                                    pendingSeekForPage = 0L
                                },
                                onPaused = {
                                    isPlaying = false
                                    persistProgressNow()
                                },
                                onBuffering = { isBuffering = true },
                                onTimeUpdate = { pos, dur ->
                                    currentPosMs = pos
                                    if (dur > 0L) durationMs = dur
                                },
                                onEnded = {
                                    if (latestAutoScroll) {
                                        val nextPage = pagerState.currentPage + 1
                                        if (nextPage < latestPageCount) {
                                            scope.launch { pagerState.animateScrollToPage(nextPage) }
                                        }
                                    }
                                },
                                onFailed = {
                                    playerError = "Video YouTube này không hỗ trợ phát nhúng trực tiếp (Error 101/150/153)."
                                    isBuffering = false
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (!isYouTubeMode) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        player = exoPlayer
                                        resizeMode = if (useZoomCrop) {
                                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        } else {
                                            AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        }
                                    }
                                },
                                update = { view ->
                                    if (view.player !== exoPlayer) view.player = exoPlayer
                                    val targetMode = if (useZoomCrop) {
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    } else {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                    if (view.resizeMode != targetMode) {
                                        view.resizeMode = targetMode
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else if (pageItem != null) {
                        // Preview poster on adjacent pages while swiping
                        AsyncShortDramaImage(
                            url = pageItem.posterUrl,
                            contentScale = ContentScale.Crop,
                            targetWidth = 600,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                    }

                    // Loading / Poster fallback before first video frame
                    val isWaitingFirstFrame = isCurrentPage && playerError == null &&
                        (isResolving || (isYouTubeMode && !isYtStarted) || (!isYouTubeMode && isBuffering && currentPosMs < 300L))
                    if (isWaitingFirstFrame) {
                        if (pageItem != null) {
                            AsyncShortDramaImage(
                                url = pageItem.posterUrl,
                                contentScale = if (hasYoutubeId) ContentScale.Fit else ContentScale.Crop,
                                targetWidth = 600,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                        }
                        CircularProgressIndicator(
                            color = Tone.accent,
                            modifier = Modifier.align(Alignment.Center).size(44.dp)
                        )
                    } else if (isCurrentPage && playerError != null) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.85f))
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(playerError!!, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Tone.accent)
                                        .clickable { retrySignal += 1 }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Text("Thử lại", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                if (hasYoutubeId && !currentStream?.youtubeVideoId.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFFFF0000).copy(alpha = 0.85f))
                                            .clickable { openYouTubeVideo(context, currentStream!!.youtubeVideoId) }
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                    ) {
                                        Text("▶ Mở YouTube", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                                if (page + 1 < pageCount) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.2f))
                                            .clickable { scope.launch { pagerState.animateScrollToPage(page + 1) } }
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                    ) {
                                        Text("Chuyển tiếp", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    } else if (isCurrentPage && !isYouTubeMode && !isGestureScrubbing && (showControls || !isPlaying) && !isBuffering) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.48f))
                                .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                .clickable {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    bumpControlsInteraction()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) TmIcons.PauseSolid else TmIcons.PlaySolid,
                                contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                                tint = Color.White.copy(alpha = 0.94f),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            }

            if (pageCount <= 1) {
                renderPage(0)
            } else {
                // VerticalPager for smooth TikTok/ShortDrama swiping (auto-scroll works in both Portrait & Landscape)
                VerticalPager(
                    state = pagerState,
                    userScrollEnabled = !isLandscapeFullscreen,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    renderPage(page)
                }
            }

            // Bottom gradient scrim for readable text & controls (auto-hides with controls)
            AnimatedVisibility(
                visible = !isYouTubeMode && showControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f)))
                        )
                )
            }

            // Minimal Top Bar (auto-hides while playing, reveals on tap)
            AnimatedVisibility(
                visible = showControls || isHoldingSpeed,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isLandscapeFullscreen) Modifier.displayCutoutPadding().padding(top = 8.dp) else Modifier.statusBarsPadding().padding(top = 10.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showControls) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .border(0.6.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                    .clickable {
                                        if (isLandscapeFullscreen) {
                                            isLandscapeFullscreen = false
                                            bumpControlsInteraction()
                                        } else {
                                            persistProgressNow()
                                            onClose()
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(TmIcons.ArrowBack, "Đóng", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            if (isLandscapeFullscreen && activePage > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                        .clickable {
                                            bumpControlsInteraction()
                                            scope.launch { pagerState.animateScrollToPage(activePage - 1) }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(TmIcons.SkipPrevious, "Tập trước", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (isSeriesMode && seriesDetail != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.Black.copy(alpha = 0.52f))
                                        .clickable(enabled = pageCount > 1) {
                                            bumpControlsInteraction()
                                            showEpisodesSheet = true
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "Tập ${activePage + 1} / $pageCount",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Tone.accent.copy(alpha = 0.9f))
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "Reels AI (${activePage + 1}/$pageCount)",
                                        color = Color.Black,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                            if (isLandscapeFullscreen && activePage + 1 < pageCount) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                        .clickable {
                                            bumpControlsInteraction()
                                            scope.launch { pagerState.animateScrollToPage(activePage + 1) }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(TmIcons.SkipNext, "Tập sau", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isHoldingSpeed) {
                            SmallPill("⚡ 2.0x", Tone.accent, Color.Black)
                        }
                        if (isLandscapeFullscreen && showControls) {
                            LandscapeMiniPill(
                                icon = TmIcons.FullscreenExit,
                                label = "Dọc",
                                tint = Tone.accent,
                                onClick = {
                                    isLandscapeFullscreen = false
                                    bumpControlsInteraction()
                                }
                            )
                            LandscapeMiniPill(
                                icon = TmIcons.Settings,
                                label = "Cài đặt",
                                tint = Color.White,
                                onClick = {
                                    bumpControlsInteraction()
                                    showSettingsSheet = true
                                }
                            )
                        }
                    }
                }
            }

            // Live Scrub / Seek / Center-Swipe HUD badge
            val scrubHudText = if (isGestureScrubbing && durationMs > 0L) {
                val deltaSec = gestureScrubDeltaMs / 1000L
                val sign = if (deltaSec >= 0) "+" else ""
                val arrow = if (deltaSec >= 0) "⏩" else "⏪"
                "$arrow ${formatShortTime(gestureScrubTargetMs)} / ${formatShortTime(durationMs)} (${sign}${deltaSec}s)"
            } else null
            val activeHudText = scrubHudText ?: centerSwipeHint ?: doubleTapFeedback
            AnimatedVisibility(
                visible = activeHudText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center).padding(bottom = if (isLandscapeFullscreen) 48.dp else 130.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(0.6.dp, Tone.accent.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(activeHudText.orEmpty(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Minimal Portrait Right Action Rail (max 4 buttons: Favorite, Episodes, Fullscreen, Settings)
            AnimatedVisibility(
                visible = !isLandscapeFullscreen && showControls && activeItem != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 10.dp, bottom = 92.dp)
            ) {
                if (activeItem != null) {
                    val isFollowed = watchlist.any {
                        ShortDramaStore.itemKey(it) == ShortDramaStore.itemKey(activeItem)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RailActionIcon(
                            icon = TmIcons.Favorite,
                            label = if (isFollowed) "Đã thích" else "Thích",
                            tint = if (isFollowed) Color(0xFFFF4D6D) else Color.White,
                            onClick = {
                                bumpControlsInteraction()
                                ShortDramaStore.toggleWatchlist(context, activeItem)
                            }
                        )

                        if (isSeriesMode || (resolvedReelDetail?.episodes?.size ?: 0) > 1) {
                            val totalEps = if (isSeriesMode) pageCount else (resolvedReelDetail?.episodes?.size ?: 1)
                            RailActionIcon(
                                icon = TmIcons.Episodes,
                                label = "$totalEps tập",
                                tint = Tone.accent,
                                onClick = {
                                    bumpControlsInteraction()
                                    if (isSeriesMode) {
                                        showEpisodesSheet = true
                                    } else {
                                        resolvedReelDetail?.let { onSwitchToSeries(it) }
                                    }
                                }
                            )
                        }

                        RailActionIcon(
                            icon = TmIcons.Fullscreen,
                            label = "Toàn màn",
                            tint = Color.White,
                            onClick = {
                                isLandscapeFullscreen = true
                                bumpControlsInteraction()
                            }
                        )

                        RailActionIcon(
                            icon = TmIcons.Settings,
                            label = "Cài đặt",
                            tint = Color.White,
                            onClick = {
                                bumpControlsInteraction()
                                showSettingsSheet = true
                            }
                        )
                    }
                }
            }

            // Bottom Overlay: Always-visible Subtitles + Auto-hiding Title & Scrubber
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = 10.dp,
                        bottom = if (isYouTubeMode) (if (isLandscapeFullscreen) 48.dp else 56.dp) else 10.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Live synced Vietsub Caption (stays visible even when UI controls auto-hide)
                if (!activeSubtitleText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.68f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = activeSubtitleText,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showControls && activeItem != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (activeItem != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = if (isLandscapeFullscreen) 12.dp else 62.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (activeItem.isAi) {
                                        SmallPill("PHIM AI", Tone.accent, Color.Black)
                                    }
                                    SmallPill(
                                        text = currentStream?.audioLabel ?: activeItem.audioLabel,
                                        bg = Color.White.copy(alpha = 0.2f),
                                        fg = Color.White
                                    )
                                    Text(
                                        text = activeEpisode?.title ?: activeItem.episodeLabel,
                                        color = Tone.accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Text(
                                    text = activeItem.title,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = if (isYouTubeMode) 1 else 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (!isSeriesMode && resolvedReelDetail != null && resolvedReelDetail!!.episodes.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Tone.accent)
                                            .clickable {
                                                bumpControlsInteraction()
                                                resolvedReelDetail?.let { onSwitchToSeries(it) }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "▶ Xem trọn bộ (${resolvedReelDetail!!.episodes.size} tập)",
                                            color = Color.Black,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        // Progress Scrubber (YouTube mode uses built-in YouTube embed controls)
                        if (!isYouTubeMode) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = formatShortTime(currentPosMs),
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 11.sp
                                )
                                val durFloat = durationMs.coerceAtLeast(1L).toFloat()
                                Slider(
                                    value = (currentPosMs.toFloat() / durFloat).coerceIn(0f, 1f),
                                    onValueChange = { frac ->
                                        bumpControlsInteraction()
                                        if (durationMs > 0L) {
                                            val seekTo = (frac * durationMs).toLong()
                                            currentPosMs = seekTo
                                            exoPlayer.seekTo(seekTo)
                                        }
                                    },
                                    onValueChangeFinished = {
                                        persistProgressNow()
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = Tone.accent,
                                        activeTrackColor = Tone.accent,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier.weight(1f).height(24.dp)
                                )
                                Text(
                                    text = formatShortTime(durationMs),
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            // Quick Settings Menu Sheet (Speed, Auto-Scroll, Aspect, Mute, Subtitles, Quality, YouTube)
            if (showSettingsSheet) {
                ShortDramaSettingsSheet(
                    playbackSpeed = playbackSpeed,
                    autoScrollEnabled = autoScrollEnabled,
                    useZoomCrop = useZoomCrop,
                    isMuted = isMuted,
                    showSubtitles = showSubtitles,
                    hasSubtitles = !currentStream?.cues.isNullOrEmpty(),
                    isYouTubeMode = isYouTubeMode,
                    youtubeVideoId = currentStream?.youtubeVideoId.orEmpty(),
                    activeVideoHeight = activeVideoHeight,
                    selectedQualityLabel = currentStream?.selectedQualityLabel.orEmpty(),
                    qualityOptions = currentStream?.qualityOptions.orEmpty(),
                    onSelectQuality = { opt ->
                        val base = currentStream ?: return@ShortDramaSettingsSheet
                        ShortDramaStore.setYoutubePreferredHeight(context, opt.height)
                        val updated = ShortDramaRepository.selectYoutubeQuality(base, opt.height)
                        val resumeAt = exoPlayer.currentPosition.coerceAtLeast(0L)
                        exoPlayer.stop()
                        exoPlayer.clearMediaItems()
                        pendingSeekForPage = resumeAt
                        activeVideoHeight = opt.height
                        playerError = null
                        isBuffering = true
                        currentStream = updated
                        prepareExoPlayerStream(updated, resumeAt)
                        showSettingsSheet = false
                        bumpControlsInteraction()
                        Toast.makeText(context, "Đang chuyển chất lượng: ${opt.label}", Toast.LENGTH_SHORT).show()
                    },
                    onChangeSpeed = {
                        playbackSpeed = it
                        bumpControlsInteraction()
                    },
                    onToggleAutoScroll = {
                        autoScrollEnabled = !autoScrollEnabled
                        bumpControlsInteraction()
                    },
                    onToggleZoomCrop = {
                        useZoomCrop = !useZoomCrop
                        bumpControlsInteraction()
                    },
                    onToggleMute = {
                        isMuted = !isMuted
                        bumpControlsInteraction()
                    },
                    onToggleSubtitles = {
                        showSubtitles = !showSubtitles
                        bumpControlsInteraction()
                    },
                    onOpenYouTube = { vid ->
                        showSettingsSheet = false
                        openYouTubeVideo(context, vid)
                    },
                    onDismiss = {
                        showSettingsSheet = false
                        bumpControlsInteraction()
                    }
                )
            }

            // Quick Episode Drawer while inside Series Player
            if (showEpisodesSheet && seriesDetail != null) {
                ShortDramaEpisodesQuickModal(
                    detail = seriesDetail,
                    currentIndex = activePage,
                    onSelectIndex = { idx ->
                        showEpisodesSheet = false
                        bumpControlsInteraction()
                        scope.launch { pagerState.scrollToPage(idx) }
                    },
                    onDismiss = {
                        showEpisodesSheet = false
                        bumpControlsInteraction()
                    }
                )
            }
        }
    }
}

@Composable
private fun LandscapeMiniPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String?,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.52f))
            .border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (label != null) 9.dp else 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(16.dp))
        if (!label.isNullOrBlank()) {
            Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun RailActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.52f))
                .border(0.6.dp, Color.White.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortDramaSettingsSheet(
    playbackSpeed: Float,
    autoScrollEnabled: Boolean,
    useZoomCrop: Boolean,
    isMuted: Boolean,
    showSubtitles: Boolean,
    hasSubtitles: Boolean,
    isYouTubeMode: Boolean,
    youtubeVideoId: String,
    activeVideoHeight: Int,
    selectedQualityLabel: String,
    qualityOptions: List<ShortDramaQualityOption>,
    onSelectQuality: (ShortDramaQualityOption) -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onToggleAutoScroll: () -> Unit,
    onToggleZoomCrop: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onOpenYouTube: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Tone.surface,
        contentColor = Tone.text
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cài đặt phát",
                    color = Tone.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                val qLabel = when {
                    selectedQualityLabel.isNotBlank() -> selectedQualityLabel
                    activeVideoHeight > 0 -> "${activeVideoHeight}p"
                    else -> "Auto HD"
                }
                SmallPill(qLabel, Tone.accent.copy(alpha = 0.18f), Tone.accent)
            }

            // YouTube-style Quality selector
            if (!isYouTubeMode && qualityOptions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Chất lượng video", color = Tone.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        qualityOptions.forEach { opt ->
                            val active = selectedQualityLabel == opt.label ||
                                (selectedQualityLabel.isBlank() && activeVideoHeight == opt.height)
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) Tone.accent else Tone.surfaceHigh)
                                    .clickable { if (!active) onSelectQuality(opt) }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = opt.label,
                                    color = if (active) Color.Black else Tone.text,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Speed selection chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tốc độ phát", color = Tone.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                        val active = playbackSpeed == spd
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Tone.accent else Tone.surfaceHigh)
                                .clickable { onChangeSpeed(spd) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${spd}x",
                                color = if (active) Color.Black else Tone.text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Toggle options
            ShortDramaSettingToggleRow(
                icon = TmIcons.Repeat,
                title = "Tự động chuyển tập tiếp theo",
                checked = autoScrollEnabled,
                onClick = onToggleAutoScroll
            )

            if (!isYouTubeMode) {
                ShortDramaSettingToggleRow(
                    icon = TmIcons.AspectRatio,
                    title = if (useZoomCrop) "Khung hình: Lấp đầy (Fill)" else "Khung hình: Vừa khung (Fit)",
                    checked = useZoomCrop,
                    onClick = onToggleZoomCrop
                )
            }

            ShortDramaSettingToggleRow(
                icon = if (isMuted) TmIcons.VolumeOff else TmIcons.VolumeUp,
                title = if (isMuted) "Âm thanh: Đang tắt tiếng" else "Âm thanh: Đang bật",
                checked = !isMuted,
                onClick = onToggleMute
            )

            if (hasSubtitles) {
                ShortDramaSettingToggleRow(
                    icon = TmIcons.Subtitles,
                    title = "Phụ đề (Vietsub CC)",
                    checked = showSubtitles,
                    onClick = onToggleSubtitles
                )
            }

            if (youtubeVideoId.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFFF0000).copy(alpha = 0.14f))
                        .border(0.6.dp, Color(0xFFFF0000).copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable { onOpenYouTube(youtubeVideoId) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(TmIcons.OpenExternal, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp))
                    Text("Mở bằng ứng dụng YouTube", color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ShortDramaSettingToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Tone.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, null, tint = if (checked) Tone.accent else Tone.muted, modifier = Modifier.size(18.dp))
            Text(title, color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        Switch(
            checked = checked,
            onCheckedChange = { onClick() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = Tone.accent
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortDramaEpisodesQuickModal(
    detail: ShortDramaDetail,
    currentIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val episodes = detail.episodes
    val chunkSize = 30
    val totalChunks = ((episodes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
    var chunkIdx by remember { mutableIntStateOf((currentIndex / chunkSize).coerceIn(0, totalChunks - 1)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Tone.surface,
        contentColor = Tone.text
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Chọn tập (${episodes.size} tập)",
                color = Tone.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            if (totalChunks > 1) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    repeat(totalChunks) { c ->
                        val s = c * chunkSize + 1
                        val e = ((c + 1) * chunkSize).coerceAtMost(episodes.size)
                        val active = c == chunkIdx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) Tone.accent else Tone.surfaceHigh)
                                .clickable { chunkIdx = c }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text("$s-$e", color = if (active) Color.Black else Tone.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            val sliceStart = chunkIdx * chunkSize
            val sliceEnd = ((chunkIdx + 1) * chunkSize).coerceAtMost(episodes.size)
            val rows = episodes.subList(sliceStart, sliceEnd).chunked(5)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEachIndexed { rIdx, rowEps ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowEps.forEachIndexed { cIdx, ep ->
                            val idx = sliceStart + rIdx * 5 + cIdx
                            val isSelected = idx == currentIndex
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) Tone.accent else Tone.surfaceHigh)
                                    .clickable { onSelectIndex(idx) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${ep.number}",
                                    color = if (isSelected) Color.Black else Tone.text,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        repeat(5 - rowEps.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AsyncShortDramaImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetWidth: Int = 360
) {
    val context = LocalContext.current
    var bitmap by remember(url, targetWidth) { mutableStateOf(MovieImageLoader.peek(url, targetWidth)) }

    LaunchedEffect(url, targetWidth) {
        if (bitmap == null && url.isNotBlank()) {
            bitmap = MovieImageLoader.load(context, url, targetWidth)
        }
    }

    val img = bitmap
    if (img != null) {
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(Tone.surfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = TmIcons.PlayCircle,
                contentDescription = null,
                tint = Tone.text.copy(alpha = 0.16f),
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

private fun formatShortTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format("%02d:%02d", m, s)
}

private fun openYouTubeVideo(context: android.content.Context, videoId: String) {
    val safeId = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    if (safeId.isBlank()) return
    val watchUri = Uri.parse("https://www.youtube.com/watch?v=$safeId")
    val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$safeId")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val webIntent = Intent(Intent.ACTION_VIEW, watchUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(appIntent) }
        .onFailure { runCatching { context.startActivity(webIntent) } }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun ShortDramaYouTubeEmbedPlayer(
    videoId: String,
    retrySignal: Int,
    initialStartSec: Int = 0,
    isMuted: Boolean,
    playbackSpeed: Float,
    onPlaying: () -> Unit,
    onPaused: () -> Unit,
    onBuffering: () -> Unit,
    onTimeUpdate: (posMs: Long, durMs: Long) -> Unit = { _, _ -> },
    onEnded: () -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnPlaying by rememberUpdatedState(onPlaying)
    val latestOnPaused by rememberUpdatedState(onPaused)
    val latestOnBuffering by rememberUpdatedState(onBuffering)
    val latestOnTimeUpdate by rememberUpdatedState(onTimeUpdate)
    val latestOnEnded by rememberUpdatedState(onEnded)
    val latestOnFailed by rememberUpdatedState(onFailed)

    var started by remember(videoId, retrySignal) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(videoId, retrySignal) {
        started = false
        delay(15_000L)
        if (!started) latestOnFailed()
    }

    LaunchedEffect(isMuted, started, webViewRef) {
        if (started) {
            val js = if (isMuted) "if(window.__tmYt&&__tmYt.mute)__tmYt.mute();" else "if(window.__tmYt&&__tmYt.unMute)__tmYt.unMute();"
            webViewRef?.evaluateJavascript(js, null)
        }
    }

    LaunchedEffect(playbackSpeed, started, webViewRef) {
        if (started) {
            webViewRef?.evaluateJavascript("if(window.__tmYt&&__tmYt.setPlaybackRate)__tmYt.setPlaybackRate($playbackSpeed);", null)
        }
    }

    key(videoId, retrySignal) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(AndroidColor.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = object : WebChromeClient() {
                        override fun getDefaultVideoPoster(): Bitmap =
                            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    }
                    webViewClient = ShortDramaH264Client(settings.userAgentString)
                    val web = this
                    webViewRef = web
                    addJavascriptInterface(
                        ShortDramaYtBridge { event ->
                            web.post {
                                when {
                                    event == "playing" -> {
                                        started = true
                                        latestOnPlaying()
                                    }
                                    event == "paused" -> latestOnPaused()
                                    event == "buffering" -> latestOnBuffering()
                                    event == "ended" -> latestOnEnded()
                                    event == "failed" -> if (!started) latestOnFailed()
                                    event.startsWith("time:") -> {
                                        val parts = event.removePrefix("time:").split("/")
                                        val posMs = (parts.getOrNull(0)?.toDoubleOrNull() ?: 0.0).toLong() * 1000L
                                        val durMs = (parts.getOrNull(1)?.toDoubleOrNull() ?: 0.0).toLong() * 1000L
                                        latestOnTimeUpdate(posMs, durMs)
                                    }
                                }
                            }
                        },
                        YT_BRIDGE_NAME
                    )
                    loadDataWithBaseURL(YT_EMBED_ORIGIN, buildYouTubeEmbedHtml(videoId, initialStartSec), "text/html", "utf-8", null)
                }
            },
            modifier = modifier
        )

        DisposableEffect(Unit) {
            onDispose {
                webViewRef?.apply {
                    removeJavascriptInterface(YT_BRIDGE_NAME)
                    loadUrl("about:blank")
                    destroy()
                }
                webViewRef = null
            }
        }
    }
}

private class ShortDramaYtBridge(private val onEvent: (String) -> Unit) {
    @JavascriptInterface
    fun post(event: String) = onEvent(event)
}

private class ShortDramaH264Client(private val userAgent: String) : WebViewClient() {
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        val isEmbed = url.startsWith(YT_EMBED_URL_PREFIX) || url.startsWith(YT_EMBED_URL_ALT_PREFIX)
        if (request.method != "GET" || !isEmbed) return null
        return runCatching {
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", userAgent)
                request.requestHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                if (request.requestHeaders.keys.none { it.equals("Referer", ignoreCase = true) }) {
                    setRequestProperty("Referer", "$YT_EMBED_ORIGIN/")
                }
                setRequestProperty("Accept-Encoding", "identity")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val html = conn.inputStream.bufferedReader().use { it.readText() }
                val headMatch = YT_HEAD_TAG_REGEX.find(html) ?: return@runCatching null
                val insertAt = headMatch.range.last + 1
                val patched = html.substring(0, insertAt) + "<script>$YT_NO_VP9_JS</script>" + html.substring(insertAt)
                WebResourceResponse("text/html", "utf-8", patched.byteInputStream())
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}

private const val YT_EMBED_ORIGIN = "https://tmplayer.org"
private const val YT_EMBED_URL_PREFIX = "https://www.youtube-nocookie.com/embed/"
private const val YT_EMBED_URL_ALT_PREFIX = "https://www.youtube.com/embed/"
private const val YT_BRIDGE_NAME = "TMPlayerShortYt"
private val YT_HEAD_TAG_REGEX = Regex("<head(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
private const val YT_NO_VP9_JS = """(function(){var no=/vp0?9|vp8|av0?1/i;
function patchMs(M){if(M&&M.isTypeSupported){var t=M.isTypeSupported.bind(M);M.isTypeSupported=function(x){return no.test(x)?false:t(x);};}}
patchMs(window.MediaSource);patchMs(window.ManagedMediaSource);
var P=HTMLMediaElement.prototype,c=P.canPlayType;P.canPlayType=function(x){return no.test(x)?'':c.call(this,x);};
if(navigator.mediaCapabilities&&navigator.mediaCapabilities.decodingInfo){var d=navigator.mediaCapabilities.decodingInfo.bind(navigator.mediaCapabilities);
navigator.mediaCapabilities.decodingInfo=function(cfg){var ct=(cfg&&cfg.video&&cfg.video.contentType)||'';
if(no.test(ct))return Promise.resolve({supported:false,smooth:false,powerEfficient:false});return d(cfg);};}
if(window.VideoDecoder&&window.VideoDecoder.isConfigSupported){var v=window.VideoDecoder.isConfigSupported.bind(window.VideoDecoder);
window.VideoDecoder.isConfigSupported=function(cfg){var cdc=(cfg&&cfg.codec)||'';
if(no.test(cdc))return Promise.resolve({supported:false,config:cfg});return v(cfg);};}})();"""

private fun buildYouTubeEmbedHtml(videoId: String, initialStartSec: Int = 0): String {
    val safe = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    val startParam = if (initialStartSec > 1) ",start:$initialStartSec" else ""
    return """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p,iframe{border:0;width:100%;height:100%}</style>
        </head><body><div id="p"></div>
        <script>
        function say(e){try{$YT_BRIDGE_NAME.post(e)}catch(x){}}
        var tag=document.createElement('script');tag.src='https://www.youtube.com/iframe_api';
        tag.onerror=function(){say('failed')};document.head.appendChild(tag);
        function onYouTubeIframeAPIReady(){
          window.__tmYt=new YT.Player('p',{host:'https://www.youtube-nocookie.com',videoId:'$safe',
            playerVars:{autoplay:1,playsinline:1,rel:0,modestbranding:1,vq:'hd1080',cc_load_policy:1,cc_lang_pref:'vi',hl:'vi',origin:'$YT_EMBED_ORIGIN'$startParam},
            events:{
              onReady:function(e){try{e.target.setPlaybackQuality('hd1080')}catch(x){};e.target.playVideo();setInterval(function(){try{if(window.__tmYt&&__tmYt.getCurrentTime&&__tmYt.getDuration){say('time:'+Math.floor(__tmYt.getCurrentTime())+'/'+Math.floor(__tmYt.getDuration()));}}catch(x){}},2000);},
              onStateChange:function(e){
                if(e.data===1){try{e.target.setPlaybackQuality('hd1080')}catch(x){};say('playing');}
                else if(e.data===2)say('paused');
                else if(e.data===3)say('buffering');
                else if(e.data===0)say('ended');
              },
              onError:function(){say('failed')}
            }});
        }
        </script>
        </body></html>
    """.trimIndent()
}
