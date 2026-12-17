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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Lưu trữ cục bộ cho tab Browser:
 * - Bookmarks (Dấu trang)
 * - Marked Videos (Video đã đánh dấu từ các trang web)
 * - Lịch sử duyệt web
 * - Truy cập nhanh có thể thêm / sửa / xóa
 * - Danh sách tải về từ Browser
 * - Multi-engine AdBlock, thống kê theo ngày, tự động phát qua Player của app & hiển thị App bar
 */
object BrowserStore {

    private const val PREFS_NAME = "mwplayer_browser_prefs"
    private const val KEY_BOOKMARKS = "br_bookmarks"
    private const val KEY_HISTORY = "br_history"
    private const val KEY_MARKED_VIDEOS = "br_marked_videos"
    private const val KEY_DOWNLOADS = "br_downloads"
    private const val KEY_SHORTCUTS = "br_shortcuts_v2"
    private const val KEY_ADBLOCK = "br_adblock_enabled"
    private const val KEY_DARK_WEB = "br_dark_web"
    private const val KEY_DESKTOP = "br_desktop_default"
    private const val KEY_AUTOPLAY_IN_APP = "br_autoplay_in_app"
    private const val KEY_BYPASS_BLOCKED = "br_bypass_blocked"
    private const val KEY_SEARCH_ENGINE = "br_search_engine"
    private const val KEY_STARTUP_MODE = "br_startup_mode"
    private const val KEY_SAVED_TABS = "br_saved_tabs"
    private const val KEY_ACTIVE_TAB_ID = "br_active_tab_id"
    private const val KEY_BLOCKED_TOTAL = "br_blocked_total"
    private const val KEY_BLOCKED_DAILY = "br_blocked_daily"
    private const val KEY_ADBLOCK_ENGINES = "br_adblock_engines"
    private const val KEY_RESUME_MAP = "br_video_resume"
    private const val MAX_HISTORY = 120
    private const val MAX_MARKED = 200
    private const val MAX_SHORTCUTS = 20
    private const val MAX_SAVED_TABS = 25

    private val _bookmarksFlow = MutableStateFlow<List<BrowserBookmark>>(emptyList())
    val bookmarksFlow: StateFlow<List<BrowserBookmark>> = _bookmarksFlow.asStateFlow()

    private val _historyFlow = MutableStateFlow<List<BrowserHistoryEntry>>(emptyList())
    val historyFlow: StateFlow<List<BrowserHistoryEntry>> = _historyFlow.asStateFlow()

    private val _markedVideosFlow = MutableStateFlow<List<MarkedBrowserVideo>>(emptyList())
    val markedVideosFlow: StateFlow<List<MarkedBrowserVideo>> = _markedVideosFlow.asStateFlow()

    private val _downloadsFlow = MutableStateFlow<List<BrowserDownloadItem>>(emptyList())
    val downloadsFlow: StateFlow<List<BrowserDownloadItem>> = _downloadsFlow.asStateFlow()

    val defaultShortcuts = listOf(
        BrowserShortcut("Google", "https://www.google.com", "🔍", "sc_google"),
        BrowserShortcut("YouTube", "https://m.youtube.com", "▶️", "sc_youtube"),
        BrowserShortcut("PhimMoi", "https://www.google.com/search?q=xem+phim+hd", "🎬", "sc_phim"),
        BrowserShortcut("Anime", "https://www.google.com/search?q=anime+vietsub", "🌸", "sc_anime"),
        BrowserShortcut("TikTok", "https://www.tiktok.com", "🎵", "sc_tiktok"),
        BrowserShortcut("Facebook", "https://m.facebook.com", "📘", "sc_fb"),
        BrowserShortcut("Reddit", "https://www.reddit.com", "🤖", "sc_reddit"),
        BrowserShortcut("Archive", "https://archive.org/details/movies", "🏛️", "sc_archive")
    )

    private val defaultAdBlockerEngines = listOf(
        AdBlockerEngine(
            id = "adguard",
            name = "AdGuard Content Blocker",
            shortBadge = "AG",
            badgeColorHex = 0xFF66B97D,
            description = "Bộ lọc AdGuard toàn cầu: chặn banner, popunder & video ads",
            filterUrl = "https://adguardteam.github.io/AdGuardSDNSFilter/Filters/filter.txt",
            fallbackUrl = "https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/filters/filter_2_Base/filter.txt",
            enabled = true
        ),
        AdBlockerEngine(
            id = "abp",
            name = "ABP (EasyList)",
            shortBadge = "ABP",
            badgeColorHex = 0xFFDD4B39,
            description = "Bộ quy tắc EasyList chuẩn quốc tế cho trình duyệt di động",
            filterUrl = "https://v.firebog.net/hosts/Easylist.txt",
            fallbackUrl = "https://easylist-downloads.adblockplus.org/easylist_noelemhide.txt",
            enabled = true
        ),
        AdBlockerEngine(
            id = "adblock",
            name = "AdBlock (HaGeZi Multi)",
            shortBadge = "AB",
            badgeColorHex = 0xFFE53935,
            description = "Chặn mạng quảng cáo, popup chuyển hướng & domain rác",
            filterUrl = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/light.txt",
            fallbackUrl = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
            enabled = true
        ),
        AdBlockerEngine(
            id = "adclear",
            name = "AdClear Content Blocker",
            shortBadge = "AC",
            badgeColorHex = 0xFF42A5F5,
            description = "Chặn tracker ẩn, script theo dõi hành vi & quảng cáo nổi",
            filterUrl = "https://v.firebog.net/hosts/Easyprivacy.txt",
            fallbackUrl = "https://someonewhocares.org/hosts/hosts",
            enabled = true
        ),
        AdBlockerEngine(
            id = "crystal",
            name = "Crystal (Pop & Adult Ads)",
            shortBadge = "CR",
            badgeColorHex = 0xFFAB47BC,
            description = "Chặn mạnh livecam, ExoClick, Trafsa, popunder web phim/18+",
            filterUrl = "https://small.oisd.nl/domainswild",
            fallbackUrl = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
            enabled = true
        ),
        AdBlockerEngine(
            id = "abpvn",
            name = "ABPVN (Chặn QC Việt Nam)",
            shortBadge = "VN",
            badgeColorHex = 0xFFEF6C00,
            description = "Bộ lọc cộng đồng chuyên biệt cho website & web phim Việt Nam",
            filterUrl = "https://raw.githubusercontent.com/ABPVN/ABPVN/master/filter/abpvn.txt",
            fallbackUrl = "https://abpvn.com/android/abpvn.txt",
            enabled = true
        )
    )

    private val _shortcutsFlow = MutableStateFlow(defaultShortcuts)
    val shortcutsFlow: StateFlow<List<BrowserShortcut>> = _shortcutsFlow.asStateFlow()

    private val _adBlockEnabledFlow = MutableStateFlow(true)
    val adBlockEnabledFlow: StateFlow<Boolean> = _adBlockEnabledFlow.asStateFlow()

    private val _darkWebEnabledFlow = MutableStateFlow(false)
    val darkWebEnabledFlow: StateFlow<Boolean> = _darkWebEnabledFlow.asStateFlow()

    private val _desktopModeDefaultFlow = MutableStateFlow(false)
    val desktopModeDefaultFlow: StateFlow<Boolean> = _desktopModeDefaultFlow.asStateFlow()

    private val _autoPlayInAppFlow = MutableStateFlow(true)
    val autoPlayInAppFlow: StateFlow<Boolean> = _autoPlayInAppFlow.asStateFlow()

    private val _bypassBlockedSitesFlow = MutableStateFlow(true)
    val bypassBlockedSitesFlow: StateFlow<Boolean> = _bypassBlockedSitesFlow.asStateFlow()

    private val _browserAppBarVisibleFlow = MutableStateFlow(false)
    val browserAppBarVisibleFlow: StateFlow<Boolean> = _browserAppBarVisibleFlow.asStateFlow()

    private val _searchEngineFlow = MutableStateFlow(BrowserSearchEngine.Google)
    val searchEngineFlow: StateFlow<BrowserSearchEngine> = _searchEngineFlow.asStateFlow()

    private val _startupModeFlow = MutableStateFlow(BrowserStartupMode.LAST_PAGE)
    val startupModeFlow: StateFlow<BrowserStartupMode> = _startupModeFlow.asStateFlow()

    @Volatile
    private var hasAppliedInitialStartupThisProcess = false

    @Volatile
    private var cachedSavedTabs: List<BrowserTabInfo> = emptyList()

    @Volatile
    private var cachedSavedActiveTabId: String = ""

    private val _totalBlockedAdsFlow = MutableStateFlow(0L)
    val totalBlockedAdsFlow: StateFlow<Long> = _totalBlockedAdsFlow.asStateFlow()

    private val _dailyBlockedStatsFlow = MutableStateFlow<List<AdBlockDayStat>>(emptyList())
    val dailyBlockedStatsFlow: StateFlow<List<AdBlockDayStat>> = _dailyBlockedStatsFlow.asStateFlow()

    private val _adBlockerEnginesFlow = MutableStateFlow(defaultAdBlockerEngines)
    val adBlockerEnginesFlow: StateFlow<List<AdBlockerEngine>> = _adBlockerEnginesFlow.asStateFlow()

    private val dailyCounts = linkedMapOf<String, Long>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun init(context: Context) {
        if (initialized) {
            publishDailyStats()
            return
        }
        initialized = true
        val p = prefs(context)
        _adBlockEnabledFlow.value = p.getBoolean(KEY_ADBLOCK, true)
        _darkWebEnabledFlow.value = p.getBoolean(KEY_DARK_WEB, false)
        _desktopModeDefaultFlow.value = p.getBoolean(KEY_DESKTOP, false)
        _autoPlayInAppFlow.value = p.getBoolean(KEY_AUTOPLAY_IN_APP, true)
        _bypassBlockedSitesFlow.value = p.getBoolean(KEY_BYPASS_BLOCKED, true)
        BrowserBypassProxy.syncWebViewProxy(_bypassBlockedSitesFlow.value)
        _searchEngineFlow.value = BrowserSearchEngine.Google
        _startupModeFlow.value = BrowserStartupMode.fromString(p.getString(KEY_STARTUP_MODE, null))
        cachedSavedActiveTabId = p.getString(KEY_ACTIVE_TAB_ID, "").orEmpty()
        runCatching {
            val rawTabs = p.getString(KEY_SAVED_TABS, null)
            if (!rawTabs.isNullOrBlank()) {
                val arr = JSONArray(rawTabs)
                val restored = ArrayList<BrowserTabInfo>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim().ifBlank { UUID.randomUUID().toString() }
                    val url = o.optString("url", "").trim()
                    val title = o.optString("title", "").trim().ifBlank {
                        if (url.isBlank()) "Trang mới" else url
                    }
                    restored.add(
                        BrowserTabInfo(
                            id = id,
                            title = title,
                            url = url,
                            isIncognito = false,
                            isDesktopMode = o.optBoolean("desktop", false)
                        )
                    )
                }
                cachedSavedTabs = restored.take(MAX_SAVED_TABS)
            }
        }
        _totalBlockedAdsFlow.value = p.getLong(KEY_BLOCKED_TOTAL, 0L)

        runCatching {
            val raw = p.getString(KEY_SHORTCUTS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val list = ArrayList<BrowserShortcut>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title", "").trim()
                    val url = o.optString("url", "").trim()
                    if (url.isBlank()) continue
                    list.add(
                        BrowserShortcut(
                            title = title.ifBlank { url },
                            url = url,
                            iconEmoji = o.optString("icon", "🌐").ifBlank { "🌐" },
                            id = o.optString("id", UUID.randomUUID().toString())
                        )
                    )
                }
                if (list.isNotEmpty()) _shortcutsFlow.value = list
            }
        }

        runCatching {
            val raw = p.getString(KEY_ADBLOCK_ENGINES, null)
            if (!raw.isNullOrBlank()) {
                val obj = JSONObject(raw)
                _adBlockerEnginesFlow.value = defaultAdBlockerEngines.map { def ->
                    val saved = obj.optJSONObject(def.id)
                    if (saved != null) {
                        def.copy(
                            enabled = saved.optBoolean("enabled", def.enabled),
                            ruleCount = saved.optInt("ruleCount", def.ruleCount),
                            lastUpdatedMs = saved.optLong("lastUpdatedMs", 0L)
                        )
                    } else def
                }
            }
        }

        runCatching {
            val raw = p.getString(KEY_BLOCKED_DAILY, null)
            if (!raw.isNullOrBlank()) {
                val obj = JSONObject(raw)
                obj.keys().forEach { key ->
                    dailyCounts[key] = obj.optLong(key, 0L).coerceAtLeast(0L)
                }
            }
        }
        publishDailyStats()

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
                            thumbnailUrl = o.optString("thumbnailUrl", ""),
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

        // Load cached filter lists immediately and sync outdated/missing third-party lists
        BrowserAdBlocker.initAndSync(context)
    }

    // ---- Shortcuts CRUD ----

    @Synchronized
    fun addShortcut(context: Context, title: String, url: String, iconEmoji: String) {
        init(context)
        val cleanUrl = normalizeShortcutUrl(url)
        if (cleanUrl.isBlank()) return
        val item = BrowserShortcut(
            title = title.trim().ifBlank { cleanUrl },
            url = cleanUrl,
            iconEmoji = iconEmoji.trim().ifBlank { "🌐" },
            id = "sc_${UUID.randomUUID()}"
        )
        val updated = (_shortcutsFlow.value + item).take(MAX_SHORTCUTS)
        _shortcutsFlow.value = updated
        saveShortcuts(context, updated)
    }

    @Synchronized
    fun updateShortcut(context: Context, id: String, title: String, url: String, iconEmoji: String) {
        init(context)
        val cleanUrl = normalizeShortcutUrl(url)
        if (cleanUrl.isBlank()) return
        val updated = _shortcutsFlow.value.map { sc ->
            if (sc.id == id) {
                sc.copy(
                    title = title.trim().ifBlank { cleanUrl },
                    url = cleanUrl,
                    iconEmoji = iconEmoji.trim().ifBlank { "🌐" }
                )
            } else sc
        }
        _shortcutsFlow.value = updated
        saveShortcuts(context, updated)
    }

    @Synchronized
    fun deleteShortcut(context: Context, id: String) {
        init(context)
        val updated = _shortcutsFlow.value.filterNot { it.id == id }
        _shortcutsFlow.value = updated
        saveShortcuts(context, updated)
    }

    @Synchronized
    fun resetShortcuts(context: Context) {
        init(context)
        _shortcutsFlow.value = defaultShortcuts
        saveShortcuts(context, defaultShortcuts)
    }

    private fun normalizeShortcutUrl(raw: String): String {
        val t = raw.trim()
        if (t.isBlank()) return ""
        return if (t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true)) t
        else "https://$t"
    }

    private fun saveShortcuts(context: Context, list: List<BrowserShortcut>) {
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
                        put("icon", it.iconEmoji)
                    })
                }
                prefs(appCtx).edit().putString(KEY_SHORTCUTS, arr.toString()).apply()
            }
        }
    }

    // ---- AdBlocker Engines & Daily Stats ----

    @Synchronized
    fun toggleAdBlockerEngine(context: Context, engineId: String) {
        init(context)
        val updated = _adBlockerEnginesFlow.value.map { eng ->
            if (eng.id == engineId) eng.copy(enabled = !eng.enabled) else eng
        }
        _adBlockerEnginesFlow.value = updated
        saveAdBlockerEngines(context, updated)
        BrowserAdBlocker.onEnginesChanged(context)
    }

    @Synchronized
    fun updateAdBlockerEngineMeta(
        context: Context,
        engineId: String,
        ruleCount: Int? = null,
        lastUpdatedMs: Long? = null,
        isUpdating: Boolean? = null
    ) {
        val updated = _adBlockerEnginesFlow.value.map { eng ->
            if (eng.id == engineId) {
                eng.copy(
                    ruleCount = ruleCount ?: eng.ruleCount,
                    lastUpdatedMs = lastUpdatedMs ?: eng.lastUpdatedMs,
                    isUpdating = isUpdating ?: eng.isUpdating
                )
            } else eng
        }
        _adBlockerEnginesFlow.value = updated
        if (ruleCount != null || lastUpdatedMs != null) {
            saveAdBlockerEngines(context, updated)
        }
    }

    private fun saveAdBlockerEngines(context: Context, list: List<AdBlockerEngine>) {
        val appCtx = context.applicationContext
        val snap = list.toList()
        ioScope.launch {
            runCatching {
                val obj = JSONObject()
                snap.forEach { eng ->
                    obj.put(eng.id, JSONObject().apply {
                        put("enabled", eng.enabled)
                        put("ruleCount", eng.ruleCount)
                        put("lastUpdatedMs", eng.lastUpdatedMs)
                    })
                }
                prefs(appCtx).edit().putString(KEY_ADBLOCK_ENGINES, obj.toString()).apply()
            }
        }
    }

    private fun dayKeyFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private fun publishDailyStats() {
        val fmt = dayKeyFormat()
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -6)
        val list = ArrayList<AdBlockDayStat>(7)
        val dayShortFmt = SimpleDateFormat("dd/MM", Locale.US)
        for (i in 0..6) {
            val d = cal.time
            val key = fmt.format(d)
            val label = if (i == 6) "Hôm nay" else dayShortFmt.format(d)
            list.add(AdBlockDayStat(key, label, dailyCounts[key] ?: 0L))
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        _dailyBlockedStatsFlow.value = list
    }

    @Synchronized
    fun incrementBlockedAds(context: Context, delta: Long = 1L) {
        val next = _totalBlockedAdsFlow.value + delta
        _totalBlockedAdsFlow.value = next
        val todayKey = dayKeyFormat().format(Date())
        dailyCounts[todayKey] = (dailyCounts[todayKey] ?: 0L) + delta
        publishDailyStats()

        val appCtx = context.applicationContext
        val dailySnap = dailyCounts.toMap()
        ioScope.launch {
            runCatching {
                val obj = JSONObject()
                // Keep only last 14 entries
                dailySnap.entries.toList().takeLast(14).forEach { (k, v) -> obj.put(k, v) }
                prefs(appCtx).edit()
                    .putLong(KEY_BLOCKED_TOTAL, next)
                    .putString(KEY_BLOCKED_DAILY, obj.toString())
                    .apply()
            }
        }
    }

    // ---- Bookmarks, History, Marks, Downloads, Toggles ----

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
                    qualityLabel = video.qualityLabel.ifBlank { video.formatBadge },
                    thumbnailUrl = video.thumbnailUrl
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

    fun setAutoPlayInApp(context: Context, enabled: Boolean) {
        init(context)
        _autoPlayInAppFlow.value = enabled
        prefs(context).edit().putBoolean(KEY_AUTOPLAY_IN_APP, enabled).apply()
    }

    fun setBypassBlockedSites(context: Context, enabled: Boolean) {
        init(context)
        _bypassBlockedSitesFlow.value = enabled
        prefs(context).edit().putBoolean(KEY_BYPASS_BLOCKED, enabled).apply()
        BrowserBypassProxy.syncWebViewProxy(enabled)
    }

    fun setBrowserAppBarVisible(visible: Boolean) {
        _browserAppBarVisibleFlow.value = visible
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
                        put("thumbnailUrl", it.thumbnailUrl)
                        put("markedAt", it.markedAt)
                    })
                }
                prefs(appCtx).edit().putString(KEY_MARKED_VIDEOS, arr.toString()).apply()
            }
        }
    }

    fun setStartupMode(context: Context, mode: BrowserStartupMode) {
        init(context)
        _startupModeFlow.value = mode
        prefs(context).edit().putString(KEY_STARTUP_MODE, mode.name).apply()
    }

    @Synchronized
    fun restoreInitialTabs(context: Context, desktopDefault: Boolean): Pair<List<BrowserTabInfo>, String> {
        init(context)
        val saved = cachedSavedTabs
        val isFirstLaunch = !hasAppliedInitialStartupThisProcess
        hasAppliedInitialStartupThisProcess = true

        if (saved.isEmpty()) {
            val fresh = BrowserTabInfo(
                id = UUID.randomUUID().toString(),
                title = "Trang mới",
                url = "",
                isDesktopMode = desktopDefault
            )
            return listOf(fresh) to fresh.id
        }

        if (isFirstLaunch && _startupModeFlow.value == BrowserStartupMode.HOME) {
            val existingBlank = saved.firstOrNull { it.url.isBlank() }
            if (existingBlank != null) {
                return saved to existingBlank.id
            }
            val homeTab = BrowserTabInfo(
                id = UUID.randomUUID().toString(),
                title = "Trang mới",
                url = "",
                isDesktopMode = desktopDefault
            )
            val combined = (saved + homeTab).takeLast(MAX_SAVED_TABS)
            return combined to homeTab.id
        }

        val activeId = cachedSavedActiveTabId.takeIf { id -> saved.any { it.id == id } }
            ?: saved.first().id
        return saved to activeId
    }

    @Synchronized
    fun saveTabsState(context: Context, tabs: List<BrowserTabInfo>, activeTabId: String) {
        init(context)
        val persistable = tabs.filterNot { it.isIncognito }.takeLast(MAX_SAVED_TABS)
        val resolvedActiveId = if (persistable.any { it.id == activeTabId }) {
            activeTabId
        } else {
            persistable.firstOrNull()?.id.orEmpty()
        }
        cachedSavedTabs = persistable
        cachedSavedActiveTabId = resolvedActiveId
        val appCtx = context.applicationContext
        ioScope.launch {
            runCatching {
                val arr = JSONArray()
                persistable.forEach { tab ->
                    arr.put(JSONObject().apply {
                        put("id", tab.id)
                        put("title", tab.title)
                        put("url", tab.url)
                        put("desktop", tab.isDesktopMode)
                    })
                }
                prefs(appCtx).edit()
                    .putString(KEY_SAVED_TABS, arr.toString())
                    .putString(KEY_ACTIVE_TAB_ID, resolvedActiveId)
                    .apply()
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
