package com.tmplayer.shortdrama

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
 * Lưu trữ cục bộ cho màn ShortDrama & Phim ngắn AI:
 * - Watchlist (Theo dõi)
 * - Lịch sử xem tối đa 50 bộ gần nhất (lưu tập đang xem & vị trí tua)
 */
object ShortDramaStore {
    private const val PREFS_NAME = "mwplayer_shortdrama_prefs"
    private const val KEY_WATCHLIST = "sd_watchlist"
    private const val KEY_HISTORY = "sd_history"
    private const val KEY_YT_QUALITY_HEIGHT = "sd_yt_quality_height"
    private const val MAX_HISTORY = 50
    const val DEFAULT_YT_QUALITY_HEIGHT = 360

    private val _watchlistFlow = MutableStateFlow<List<ShortDramaItem>>(emptyList())
    val watchlistFlow: StateFlow<List<ShortDramaItem>> = _watchlistFlow.asStateFlow()

    private val _historyFlow = MutableStateFlow<List<ShortDramaProgress>>(emptyList())
    val historyFlow: StateFlow<List<ShortDramaProgress>> = _historyFlow.asStateFlow()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var initialized = false

    fun itemKey(item: ShortDramaItem): String = "${item.source.name}:${item.id.ifBlank { item.slug }}"

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        loadAll(context.applicationContext)
    }

    private fun getPrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    private fun loadAll(context: Context) {
        val prefs = getPrefs(context)
        try {
            val raw = prefs.getString(KEY_WATCHLIST, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val list = mutableListOf<ShortDramaItem>()
                for (i in 0 until arr.length()) {
                    itemFromJson(arr.optJSONObject(i))?.let { list.add(it) }
                }
                _watchlistFlow.value = list
            }
        } catch (_: Exception) {}

        try {
            val raw = prefs.getString(KEY_HISTORY, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val list = mutableListOf<ShortDramaProgress>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val item = itemFromJson(obj.optJSONObject("item")) ?: continue
                    list.add(
                        ShortDramaProgress(
                            key = obj.optString("key", itemKey(item)),
                            item = item,
                            episodeNumber = obj.optInt("ep", 1).coerceAtLeast(1),
                            positionMs = obj.optLong("pos", 0L),
                            durationMs = obj.optLong("dur", 0L),
                            updatedAt = obj.optLong("updatedAt", 0L)
                        )
                    )
                }
                _historyFlow.value = list.sortedByDescending { it.updatedAt }.take(MAX_HISTORY)
            }
        } catch (_: Exception) {}
    }

    fun isInWatchlist(item: ShortDramaItem): Boolean {
        val k = itemKey(item)
        return _watchlistFlow.value.any { itemKey(it) == k }
    }

    @Synchronized
    fun toggleWatchlist(context: Context, item: ShortDramaItem): Boolean {
        init(context)
        val k = itemKey(item)
        val current = _watchlistFlow.value.toMutableList()
        val existsIdx = current.indexOfFirst { itemKey(it) == k }
        val added: Boolean
        if (existsIdx >= 0) {
            current.removeAt(existsIdx)
            added = false
        } else {
            current.add(0, item)
            added = true
        }
        _watchlistFlow.value = current
        saveWatchlist(context, current)
        return added
    }

    fun getProgress(item: ShortDramaItem): ShortDramaProgress? {
        val k = itemKey(item)
        return _historyFlow.value.firstOrNull { it.key == k }
    }

    @Synchronized
    fun recordProgress(
        context: Context,
        item: ShortDramaItem,
        episodeNumber: Int,
        positionMs: Long,
        durationMs: Long
    ) {
        init(context)
        val k = itemKey(item)
        val current = _historyFlow.value.toMutableList()
        current.removeAll { it.key == k }
        current.add(
            0,
            ShortDramaProgress(
                key = k,
                item = item,
                episodeNumber = episodeNumber.coerceAtLeast(1),
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                updatedAt = System.currentTimeMillis()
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
        ioScope.launch {
            getPrefs(context).edit().remove(KEY_HISTORY).apply()
        }
    }

    fun getYoutubePreferredHeight(context: Context): Int =
        getPrefs(context).getInt(KEY_YT_QUALITY_HEIGHT, DEFAULT_YT_QUALITY_HEIGHT)
            .takeIf { it > 0 } ?: DEFAULT_YT_QUALITY_HEIGHT

    fun setYoutubePreferredHeight(context: Context, height: Int) {
        if (height <= 0) return
        getPrefs(context).edit().putInt(KEY_YT_QUALITY_HEIGHT, height).apply()
    }

    private fun saveWatchlist(context: Context, list: List<ShortDramaItem>) {
        val appCtx = context.applicationContext
        val snapshot = list.toList()
        ioScope.launch {
            try {
                val arr = JSONArray()
                snapshot.forEach { arr.put(itemToJson(it)) }
                getPrefs(appCtx).edit().putString(KEY_WATCHLIST, arr.toString()).apply()
            } catch (_: Exception) {}
        }
    }

    private fun saveHistory(context: Context, list: List<ShortDramaProgress>) {
        val appCtx = context.applicationContext
        val snapshot = list.toList()
        ioScope.launch {
            try {
                val arr = JSONArray()
                snapshot.forEach { p ->
                    val obj = JSONObject().apply {
                        put("key", p.key)
                        put("item", itemToJson(p.item))
                        put("ep", p.episodeNumber)
                        put("pos", p.positionMs)
                        put("dur", p.durationMs)
                        put("updatedAt", p.updatedAt)
                    }
                    arr.put(obj)
                }
                getPrefs(appCtx).edit().putString(KEY_HISTORY, arr.toString()).apply()
            } catch (_: Exception) {}
        }
    }

    private fun itemToJson(item: ShortDramaItem): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("title", item.title)
        put("originTitle", item.originTitle)
        put("slug", item.slug)
        put("posterUrl", item.posterUrl)
        put("year", item.year)
        put("episodeLabel", item.episodeLabel)
        put("totalEpisodes", item.totalEpisodes)
        put("audioLabel", item.audioLabel)
        put("category", item.category)
        put("tags", JSONArray(item.tags))
        put("description", item.description)
        put("isAi", item.isAi)
        put("source", item.source.name)
        put("scoreOrViews", item.scoreOrViews)
        put("seriesId", item.seriesId)
    }

    private fun itemFromJson(obj: JSONObject?): ShortDramaItem? {
        if (obj == null) return null
        val rawSource = obj.optString("source", "")
        if (rawSource.equals("MotChillAi", ignoreCase = true)) return null
        val slug = obj.optString("slug", "").trim()
        val id = obj.optString("id", "").trim()
        if (slug.isBlank() && id.isBlank()) return null
        val tagsArr = obj.optJSONArray("tags")
        val tags = buildList {
            if (tagsArr != null) {
                for (i in 0 until tagsArr.length()) {
                    val t = tagsArr.optString(i, "").trim()
                    if (t.isNotBlank()) add(t)
                }
            }
        }
        return ShortDramaItem(
            id = id,
            title = obj.optString("title", "Phim ngắn"),
            originTitle = obj.optString("originTitle", ""),
            slug = slug,
            posterUrl = obj.optString("posterUrl", ""),
            year = obj.optString("year", ""),
            episodeLabel = obj.optString("episodeLabel", ""),
            totalEpisodes = obj.optInt("totalEpisodes", 1).coerceAtLeast(1),
            audioLabel = obj.optString("audioLabel", "Vietsub"),
            category = obj.optString("category", ""),
            tags = tags,
            description = obj.optString("description", ""),
            isAi = obj.optBoolean("isAi", false),
            source = ShortDramaSource.fromString(obj.optString("source")),
            scoreOrViews = obj.optString("scoreOrViews", ""),
            seriesId = obj.optString("seriesId", "")
        )
    }
}
