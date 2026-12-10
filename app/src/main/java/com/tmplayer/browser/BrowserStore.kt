package com.tmplayer.browser

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lưu trữ cục bộ cho tab Browser:
 * - Bookmarks (Dấu trang)
 * - Marked Videos (Video đã đánh dấu từ các trang web)
 * - Lịch sử duyệt web
 * - Danh sách tải về từ Browser
 * - Cài đặt AdBlock, Dark Web, Desktop Mode, Search Engine & Resume Position
 */
object BrowserStore {

    private const val PREFS_NAME = "mwplayer_browser_prefs"
    private const val KEY_BOOKMARKS = "br_bookmarks"
    private const val KEY_HISTORY = "br_history"
    private const val KEY_MARKED_VIDEOS = "br_marked_videos"
    private const val KEY_DOWNLOADS = "br_downloads"
    private const val KEY_ADBLOCK = "br_adblock_enabled"
    private const val KEY_DARK_WEB = "br_dark_web"
    private const val KEY_DESKTOP = "br_desktop_default"
    private const val KEY_SEARCH_ENGINE = "br_search_engine"
    private const val KEY_BLOCKED_TOTAL = "br_blocked_total"
    private const val KEY_RESUME_MAP = "br_video_resume"
    private const val MAX_HISTORY = 120
    private const val MAX_MARKED = 200

    private val _bookmarksFlow = MutableStateFlow<List<BrowserBookmark>>(emptyList())
    val bookmarksFlow: StateFlow<List<BrowserBookmark>> = _bookmarksFlow.asStateFlow()

    private val _historyFlow = MutableStateFlow<List<BrowserHistoryEntry>>(emptyList())
    val historyFlow: StateFlow<List<BrowserHistoryEntry>> = _historyFlow.asStateFlow()

    private val _markedVideosFlow = MutableStateFlow<List<MarkedBrowserVideo>>(emptyList())
    val markedVideosFlow: StateFlow<List<MarkedBrowserVideo>> = _markedVideosFlow.asStateFlow()

    private val _downloadsFlow = MutableStateFlow<List<BrowserDownloadItem>>(emptyList())
    val downloadsFlow: StateFlow<List<BrowserDownloadItem>> = _downloadsFlow.asStateFlow()

    private val _adBlockEnabledFlow = MutableStateFlow(true)
    val adBlockEnabledFlow: StateFlow<Boolean> = _adBlockEnabledFlow.asStateFlow()

    private val _darkWebEnabledFlow = MutableStateFlow(false)
    val darkWebEnabledFlow: StateFlow<Boolean> = _darkWebEnabledFlow.asStateFlow()

    private val _desktopModeDefaultFlow = MutableStateFlow(false)
    val desktopModeDefaultFlow: StateFlow<Boolean> = _desktopModeDefaultFlow.asStateFlow()

    private val _searchEngineFlow = MutableStateFlow(BrowserSearchEngine.Google)
    val searchEngineFlow: StateFlow<BrowserSearchEngine> = _searchEngineFlow.asStateFlow()

    private val _totalBlockedAdsFlow = MutableStateFlow(0L)
    val totalBlockedAdsFlow: StateFlow<Long> = _totalBlockedAdsFlow.asStateFlow()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false

    val defaultShortcuts = listOf(
        BrowserShortcut("Google", "https://www.google.com", "🔍"),
        BrowserShortcut("YouTube", "https://m.youtube.com", "▶️"),
        BrowserShortcut("PhimMoi", "https://www.google.com/search?q=xem+phim+hd", "🎬"),
        BrowserShortcut("Anime", "https://www.google.com/search?q=anime+vietsub", "🌸"),
        BrowserShortcut("TikTok", "https://www.tiktok.com", "🎵"),
        BrowserShortcut("Facebook", "https://m.facebook.com", "📘"),
        BrowserShortcut("Reddit", "https://www.reddit.com", "🤖"),
        BrowserShortcut("Archive", "https://archive.org/details/movies", "🏛️")
    )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val p = prefs(context)
        _adBlockEnabledFlow.value = p.getBoolean(KEY_ADBLOCK, true)
        _darkWebEnabledFlow.value = p.getBoolean(KEY_DARK_WEB, false)
        _desktopModeDefaultFlow.value = p.getBoolean(KEY_DESKTOP, false)
        _searchEngineFlow.value = BrowserSearchEngine.fromString(p.getString(KEY_SEARCH_ENGINE, null))
        _totalBlockedAdsFlow.value = p.getLong(KEY_BLOCKED_TOTAL, 0L)

        runCatching {
            val raw = p.getString(KEY_BOOKMARKS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val list = ArrayList<BrowserBookmark>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url", "").trim()
                    if (url.isBlank()) continue
                    list.add(
                        BrowserBookmark(
                            id = o.optString("id", url),
                            title = o.optString("title", url),
                            url = url,
                            createdAt = o.optLong("createdAt", 0L)
                        )
                    )
                }
                _bookmarksFlow.value = list
            }
        }

        runCatching {
            val raw = p.getString(KEY_HISTORY, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val list = ArrayList<BrowserHistoryEntry>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url", "").trim()
                    if (url.isBlank()) continue
                    list.add(
                        BrowserHistoryEntry(
                            id = o.optString("id", url),
                            title = o.optString("title", url),
                            url = url,
                            visitedAt = o.optLong("visitedAt", 0L)
                        )
                    )
                }
                _historyFlow.value = list
            }
        }

        runCatching {
            val raw = p.getString(KEY_MARKED_VIDEOS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val list = ArrayList<MarkedBrowserVideo>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val videoUrl = o.optString("videoUrl", "").trim()
                    if (videoUrl.isBlank()) continue
                    list.add(
                        MarkedBrowserVideo(
                            id = o.optString("id", videoUrl),
                            title = o.optString("title", "Video Web"),
                            videoUrl = videoUrl,
                            pageUrl = o.optString("pageUrl", ""),
                            referer = o.optString("referer", ""),
                            userAgent = o.optString("userAgent", ""),
                            cookies = o.optString("cookies", ""),
                            mimeType = o.optString("mimeType", ""),
                            qualityLabel = o.optString("qualityLabel", ""),
                            markedAt = o.optLong("markedAt", 0L)
                        )
                    )
                }
                _markedVideosFlow.value = list
            }
        }

        runCatching {
            val raw = p.getString(KEY_DOWNLOADS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val list = ArrayList<BrowserDownloadItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url", "").trim()
                    if (url.isBlank()) continue
                    val rawStatus = o.optString("status", "COMPLETED")
                    val st = runCatching { BrowserDownloadStatus.valueOf(rawStatus) }
                        .getOrDefault(BrowserDownloadStatus.COMPLETED)
                    val fixedStatus = if (st == BrowserDownloadStatus.DOWNLOADING || st == BrowserDownloadStatus.QUEUED) {
                        BrowserDownloadStatus.CANCELLED
                    } else st
                    list.add(
                        BrowserDownloadItem(
                            id = o.optString("id", url),
                            title = o.optString("title", "video"),
                            url = url,
                            referer = o.optString("referer", ""),
                            filePath = o.optString("filePath", ""),
                            fileName = o.optString("fileName", ""),
                            downloadedBytes = o.optLong("downloadedBytes", 0L),
                            totalBytes = o.optLong("totalBytes", 0L),
                            progressFraction = o.optDouble("progress", 0.0).toFloat(),
                            status = fixedStatus,
                            errorMessage = o.optString("error", ""),
                            createdAt = o.optLong("createdAt", 0L)
                        )
                    )
                }
                _downloadsFlow.value = list
            }
        }
    }

    fun isBookmarked(url: String): Boolean {
        val clean = url.trim().trimEnd('/')
        return _bookmarksFlow.value.any { it.url.trim().trimEnd('/') == clean }
    }

    @Synchronized
    fun toggleBookmark(context: Context, title: String, url: String): Boolean {
        init(context)
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return false
        val normalized = cleanUrl.trimEnd('/')
        val current = _bookmarksFlow.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.url.trim().trimEnd('/') == normalized }
        val added: Boolean
        if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            added = false
        } else {
            current.add(
                0,
                BrowserBookmark(
                    id = cleanUrl.hashCode().toString(),
                    title = title.ifBlank { cleanUrl },
                    url = cleanUrl
                )
            )
            added = true
        }
        _bookmarksFlow.value = current
        saveBookmarks(context, current)
        return added
    }

    @Synchronized
    fun removeBookmark(context: Context, url: String) {
        init(context)
        val normalized = url.trim().trimEnd('/')
        val updated = _bookmarksFlow.value.filterNot { it.url.trim().trimEnd('/') == normalized }
        _bookmarksFlow.value = updated
        saveBookmarks(context, updated)
    }

    @Synchronized
    fun recordHistory(context: Context, title: String, url: String) {
        init(context)
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank() || cleanUrl.startsWith("about:")) return
        val current = _historyFlow.value.toMutableList()
        current.removeAll { it.url == cleanUrl }
        current.add(
            0,
            BrowserHistoryEntry(
                id = "${cleanUrl.hashCode()}_${System.currentTimeMillis()}",
                title = title.ifBlank { cleanUrl },
                url = cleanUrl
            )
        )
        val trimmed = current.take(MAX_HISTORY)
        _historyFlow.value = trimmed
        saveHistory(context, trimmed)
    }

    @Synchronized
    fun clearHistory(context: Context) {
        init(context)
        _historyFlow.value = emptyList()
        ioScope.launch { prefs(context).edit().remove(KEY_HISTORY).apply() }
    }

    fun isVideoMarked(videoUrl: String): Boolean =
        _markedVideosFlow.value.any { it.videoUrl == videoUrl.trim() }

    @Synchronized
    fun toggleMarkVideo(context: Context, video: DetectedBrowserVideo, customTitle: String = ""): Boolean {
        init(context)
        val cleanUrl = video.url.trim()
        if (cleanUrl.isBlank()) return false
        val current = _markedVideosFlow.value.toMutableList()
        val idx = current.indexOfFirst { it.videoUrl == cleanUrl }
        val marked: Boolean
        if (idx >= 0) {
            current.removeAt(idx)
            marked = false
        } else {
            val resolvedTitle = customTitle.ifBlank { video.title }.ifBlank { "Video (${video.formatBadge})" }
            current.add(
                0,
                MarkedBrowserVideo(
                    id = cleanUrl.hashCode().toString(),
                    title = resolvedTitle,
                    videoUrl = cleanUrl,
                    pageUrl = video.pageUrl,
                    referer = video.referer,
                    userAgent = video.userAgent,
                    cookies = video.cookies,
                    mimeType = video.mimeType,
                    qualityLabel = video.qualityLabel.ifBlank { video.formatBadge }
                )
            )
            marked = true
        }
        val trimmed = current.take(MAX_MARKED)
        _markedVideosFlow.value = trimmed
        saveMarkedVideos(context, trimmed)
        return marked
    }

    @Synchronized
    fun removeMarkedVideo(context: Context, videoUrl: String) {
        init(context)
        val updated = _markedVideosFlow.value.filterNot { it.videoUrl == videoUrl }
        _markedVideosFlow.value = updated
        saveMarkedVideos(context, updated)
    }

    @Synchronized
    fun upsertDownload(context: Context, item: BrowserDownloadItem) {
        init(context)
        val current = _downloadsFlow.value.toMutableList()
        val idx = current.indexOfFirst { it.id == item.id }
        if (idx >= 0) {
            current[idx] = item
        } else {
            current.add(0, item)
        }
        val trimmed = current.take(100)
        _downloadsFlow.value = trimmed
        saveDownloads(context, trimmed)
    }

    @Synchronized
    fun removeDownload(context: Context, id: String) {
        init(context)
        val updated = _downloadsFlow.value.filterNot { it.id == id }
        _downloadsFlow.value = updated
        saveDownloads(context, updated)
    }

    fun setAdBlockEnabled(context: Context, enabled: Boolean) {
        init(context)
        _adBlockEnabledFlow.value = enabled
        prefs(context).edit().putBoolean(KEY_ADBLOCK, enabled).apply()
    }

    fun incrementBlockedAds(context: Context, delta: Long = 1L) {
        val next = _totalBlockedAdsFlow.value + delta
        _totalBlockedAdsFlow.value = next
        if (next % 5L == 0L) {
            prefs(context).edit().putLong(KEY_BLOCKED_TOTAL, next).apply()
        }
    }

    fun setDarkWebEnabled(context: Context, enabled: Boolean) {
        init(context)
        _darkWebEnabledFlow.value = enabled
        prefs(context).edit().putBoolean(KEY_DARK_WEB, enabled).apply()
    }

    fun setDesktopModeDefault(context: Context, enabled: Boolean) {
        init(context)
        _desktopModeDefaultFlow.value = enabled
        prefs(context).edit().putBoolean(KEY_DESKTOP, enabled).apply()
    }

    fun setSearchEngine(context: Context, engine: BrowserSearchEngine) {
        init(context)
        _searchEngineFlow.value = engine
        prefs(context).edit().putString(KEY_SEARCH_ENGINE, engine.name).apply()
    }

    fun getVideoResumeMs(context: Context, videoUrl: String): Long {
        if (videoUrl.isBlank()) return 0L
        return runCatching {
            val raw = prefs(context).getString(KEY_RESUME_MAP, null) ?: return 0L
            JSONObject(raw).optLong(videoUrl.hashCode().toString(), 0L)
        }.getOrDefault(0L)
    }

    fun saveVideoResumeMs(context: Context, videoUrl: String, posMs: Long, durMs: Long) {
        if (videoUrl.isBlank() || posMs < 3_000L) return
        val appCtx = context.applicationContext
        ioScope.launch {
            runCatching {
                val raw = prefs(appCtx).getString(KEY_RESUME_MAP, null)
                val obj = if (!raw.isNullOrBlank()) JSONObject(raw) else JSONObject()
                val key = videoUrl.hashCode().toString()
                if (durMs > 0L && posMs >= durMs - 15_000L) {
                    obj.remove(key)
                } else {
                    obj.put(key, posMs)
                }
                prefs(appCtx).edit().putString(KEY_RESUME_MAP, obj.toString()).apply()
            }
        }
    }

    private fun saveBookmarks(context: Context, list: List<BrowserBookmark>) {
        val appCtx = context.applicationContext
        val snap = list.toList()
        ioScope.launch {
            runCatching {
                val arr = JSONArray()
                snap.forEach {
                    arr.put(JSONObject().apply {
                        put("id", it.id)
                        put("title", it.title)
                        put("url", it.url)
                        put("createdAt", it.createdAt)
                    })
                }
                prefs(appCtx).edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
            }
        }
    }

    private fun saveHistory(context: Context, list: List<BrowserHistoryEntry>) {
        val appCtx = context.applicationContext
        val snap = list.toList()
        ioScope.launch {
            runCatching {
                val arr = JSONArray()
                snap.forEach {
                    arr.put(JSONObject().apply {
                        put("id", it.id)
                        put("title", it.title)
                        put("url", it.url)
                        put("visitedAt", it.visitedAt)
                    })
                }
                prefs(appCtx).edit().putString(KEY_HISTORY, arr.toString()).apply()
            }
        }
    }

    private fun saveMarkedVideos(context: Context, list: List<MarkedBrowserVideo>) {
        val appCtx = context.applicationContext
        val snap = list.toList()
        ioScope.launch {
            runCatching {
                val arr = JSONArray()
                snap.forEach {
                    arr.put(JSONObject().apply {
                        put("id", it.id)
                        put("title", it.title)
                        put("videoUrl", it.videoUrl)
                        put("pageUrl", it.pageUrl)
                        put("referer", it.referer)
                        put("userAgent", it.userAgent)
                        put("cookies", it.cookies)
                        put("mimeType", it.mimeType)
                        put("qualityLabel", it.qualityLabel)
                        put("markedAt", it.markedAt)
                    })
                }
                prefs(appCtx).edit().putString(KEY_MARKED_VIDEOS, arr.toString()).apply()
            }
        }
    }

    private fun saveDownloads(context: Context, list: List<BrowserDownloadItem>) {
        val appCtx = context.applicationContext
        val snap = list.toList()
        ioScope.launch {
            runCatching {
                val arr = JSONArray()
                snap.forEach {
                    arr.put(JSONObject().apply {
                        put("id", it.id)
                        put("title", it.title)
                        put("url", it.url)
                        put("referer", it.referer)
                        put("filePath", it.filePath)
                        put("fileName", it.fileName)
                        put("downloadedBytes", it.downloadedBytes)
                        put("totalBytes", it.totalBytes)
                        put("progress", it.progressFraction.toDouble())
                        put("status", it.status.name)
                        put("error", it.errorMessage)
                        put("createdAt", it.createdAt)
                    })
                }
                prefs(appCtx).edit().putString(KEY_DOWNLOADS, arr.toString()).apply()
            }
        }
    }
}
