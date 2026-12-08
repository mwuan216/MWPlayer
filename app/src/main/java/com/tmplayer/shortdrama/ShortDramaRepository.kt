package com.tmplayer.shortdrama

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object ShortDramaFilterData {
    fun categoriesFor(source: ShortDramaSource): List<ShortDramaFilterOption> = when (source) {
        ShortDramaSource.PhimNganOnline -> listOf(
            ShortDramaFilterOption("", "✨ Tất cả Phim AI"),
            ShortDramaFilterOption("hot", "🔥 Thịnh hành"),
            ShortDramaFilterOption("updated", "🆕 Mới cập nhật"),
            ShortDramaFilterOption("ongoing", "⏳ Đang ra tập mới"),
            ShortDramaFilterOption("cat:Não Động", "🧠 Não Động / AI"),
            ShortDramaFilterOption("cat:Đô Thị", "🏙️ Đô Thị"),
            ShortDramaFilterOption("cat:Niên Đại", "🕰️ Niên Đại / Thập niên"),
            ShortDramaFilterOption("cat:Nghịch Tập", "⚔️ Nghịch Tập"),
            ShortDramaFilterOption("cat:Tình cảm", "💕 Tình Cảm"),
            ShortDramaFilterOption("tag:Trọng sinh", "🔄 Trọng Sinh"),
            ShortDramaFilterOption("tag:Xuyên không", "🌀 Xuyên Không"),
            ShortDramaFilterOption("tag:Hào môn", "💎 Hào Môn / Tổng Tài"),
            ShortDramaFilterOption("tag:Nữ cường", "👑 Nữ Cường"),
            ShortDramaFilterOption("tag:Báo thù", "🔥 Báo Thù"),
            ShortDramaFilterOption("tag:Hài hước", "😂 Hài Hước"),
            ShortDramaFilterOption("tag:Thuyết minh", "🎙️ Thuyết Minh"),
            ShortDramaFilterOption("history", "🕒 Đã xem"),
            ShortDramaFilterOption("watchlist", "⭐ Theo dõi")
        )
        ShortDramaSource.PhimNganNet -> listOf(
            ShortDramaFilterOption("Phim AI", "✨ Phim AI (230+)"),
            ShortDramaFilterOption("", "🔥 Tổng hợp Hot"),
            ShortDramaFilterOption("Ngôn Tình", "💕 Ngôn Tình"),
            ShortDramaFilterOption("Đô Thị", "🏙️ Đô Thị"),
            ShortDramaFilterOption("Cổ Trang", "🏮 Cổ Trang"),
            ShortDramaFilterOption("Trọng Sinh", "🔄 Trọng Sinh"),
            ShortDramaFilterOption("Xuyên Không", "🌀 Xuyên Không"),
            ShortDramaFilterOption("Huyền Huyễn", "🐉 Huyền Huyễn"),
            ShortDramaFilterOption("Báo Thù", "⚔️ Báo Thù"),
            ShortDramaFilterOption("Tổng Tài", "💼 Tổng Tài"),
            ShortDramaFilterOption("Sảng Văn", "⚡ Sảng Văn"),
            ShortDramaFilterOption("Tiên Hiệp", "✨ Tiên Hiệp"),
            ShortDramaFilterOption("Khoa Học Viễn Tưởng", "🚀 Viễn Tưởng"),
            ShortDramaFilterOption("Hoạt Hình", "🎨 Hoạt Hình AI"),
            ShortDramaFilterOption("audio:thuyet_minh", "🎙️ Thuyết Minh"),
            ShortDramaFilterOption("history", "🕒 Đã xem"),
            ShortDramaFilterOption("watchlist", "⭐ Theo dõi")
        )
        ShortDramaSource.PhimAiOnline -> listOf(
            ShortDramaFilterOption("", "🔥 Mới cập nhật"),
            ShortDramaFilterOption("topview", "👁️ Xem nhiều nhất"),
            ShortDramaFilterOption("cat:trung", "🇨🇳 TQ Vietsub / Lồng Tiếng"),
            ShortDramaFilterOption("cat:hoathinh", "🎨 Hoạt Hình AI"),
            ShortDramaFilterOption("cat:fantasy", "🐉 Fantasy & Thần Thoại"),
            ShortDramaFilterOption("cat:scifi", "🚀 Viễn Tưởng Sci-Fi"),
            ShortDramaFilterOption("cat:ngan", "🎬 Phim Ngắn & Festival"),
            ShortDramaFilterOption("cat:kinhdi", "👻 Kinh Dị AI"),
            ShortDramaFilterOption("cat:vietnam", "🇻🇳 Phim AI Việt Nam"),
            ShortDramaFilterOption("cat:dai", "📺 Phim Dài / Trọn Mùa"),
            ShortDramaFilterOption("genre:xuyên không", "🌀 Xuyên Không"),
            ShortDramaFilterOption("genre:tu tiên", "✨ Tu Tiên"),
            ShortDramaFilterOption("genre:ngôn tình", "💕 Ngôn Tình"),
            ShortDramaFilterOption("genre:hệ thống", "⚙️ Hệ Thống"),
            ShortDramaFilterOption("genre:mạt thế", "☣️ Mạt Thế"),
            ShortDramaFilterOption("genre:trọng sinh", "🔄 Trọng Sinh"),
            ShortDramaFilterOption("genre:cổ trang", "🏮 Cổ Trang"),
            ShortDramaFilterOption("genre:tổng tài", "💼 Tổng Tài"),
            ShortDramaFilterOption("history", "🕒 Đã xem"),
            ShortDramaFilterOption("watchlist", "⭐ Theo dõi")
        )
    }
}

object ShortDramaRepository {

    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private const val YT_ANDROID_UA =
        "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
    private const val YT_IOS_UA =
        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

    private const val PHIMNGAN_ONLINE = "https://phimngan.online"
    private const val PHIMNGAN_API = "https://api.phimnganapi.com"
    private const val PHIMNGAN_NET_API = "https://api.phimngan.net"
    private const val PHIMAI_ONLINE = "https://phimai.online"

    private val detailCache = ConcurrentHashMap<String, ShortDramaDetail>()
    private val streamCache = ConcurrentHashMap<String, Pair<Long, ShortDramaStream>>()
    private const val STREAM_CACHE_TTL_MS = 4 * 60 * 1000L

    private val NON_ALPHANUM = Regex("[^a-z0-9]+")
    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val ZERO_WIDTH = Regex("[\u200B-\u200D\uFEFF]")
    private val HTML_TAGS = Regex("<[^>]+>")

    private suspend fun httpGet(
        url: String,
        referer: String = "",
        timeoutMs: Int = 10_000
    ): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val u = URI(url).toURL()
            conn = (u.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", CHROME_UA)
                setRequestProperty("Accept", "application/json, text/html, text/plain, */*")
                setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en;q=0.8")
                if (referer.isNotBlank()) {
                    setRequestProperty("Referer", referer)
                    try {
                        val ru = URI(referer)
                        setRequestProperty("Origin", "${ru.scheme}://${ru.host}")
                    } catch (_: Exception) {}
                }
            }
            if (conn.responseCode in 200..299) {
                readStream(conn.inputStream)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun httpPostJson(
        url: String,
        bodyJson: String,
        referer: String,
        timeoutMs: Int = 10_000,
        userAgent: String = CHROME_UA
    ): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val u = URI(url).toURL()
            conn = (u.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/json, */*")
                setRequestProperty("Content-Type", "application/json")
                if (referer.isNotBlank()) {
                    setRequestProperty("Referer", referer)
                    try {
                        val ru = URI(referer)
                        setRequestProperty("Origin", "${ru.scheme}://${ru.host}")
                    } catch (_: Exception) {}
                }
            }
            conn.outputStream.use { os ->
                os.write(bodyJson.toByteArray(StandardCharsets.UTF_8))
            }
            if (conn.responseCode in 200..299) {
                readStream(conn.inputStream)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readStream(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    // =========================================================================
    // 1. CATALOG / FILTER / COMPREHENSIVE SEARCH
    // =========================================================================

    suspend fun getList(
        source: ShortDramaSource,
        category: String = "",
        keyword: String = "",
        page: Int = 1
    ): Pair<List<ShortDramaItem>, Boolean> = coroutineScope {
        val cleanQuery = keyword.trim()
        if (cleanQuery.isNotBlank()) {
            return@coroutineScope searchComprehensive(source, cleanQuery, page)
        }
        when (source) {
            ShortDramaSource.PhimNganOnline -> fetchPhimNganOnlineList(category, "", page)
            ShortDramaSource.PhimNganNet -> fetchPhimNganNetList(category, "", page)
            ShortDramaSource.PhimAiOnline -> fetchPhimAiOnlineList(category, "", page)
        }
    }

    /**
     * Tìm kiếm tổng hợp đa nguồn: ưu tiên nguồn đang mở + tìm song song trên các nguồn còn lại
     * để kết quả Phim Ngắn AI & ShortDrama Vietsub luôn phong phú nhất.
     */
    private suspend fun searchComprehensive(
        primarySource: ShortDramaSource,
        keyword: String,
        page: Int
    ): Pair<List<ShortDramaItem>, Boolean> = coroutineScope {
        val sourcesOrder = listOf(primarySource) + ShortDramaSource.entries.filter { it != primarySource }
        val jobs = sourcesOrder.map { src ->
            async {
                when (src) {
                    ShortDramaSource.PhimNganOnline -> fetchPhimNganOnlineList("", keyword, page)
                    ShortDramaSource.PhimNganNet -> fetchPhimNganNetList("", keyword, page)
                    ShortDramaSource.PhimAiOnline -> fetchPhimAiOnlineList("", keyword, page)
                }
            }
        }
        val results = jobs.awaitAll()
        val hasMore = results.any { it.second }
        val merged = results.flatMap { it.first }
            .distinctBy { "${it.source.name}:${it.id.ifBlank { it.slug }}" }
        merged to hasMore
    }

    // =========================================================================
    // 2. SOURCE 1: PHIMNGAN.ONLINE (AI SERIES + AES-128 HLS + AES-GCM VIETSUB)
    // =========================================================================

    private suspend fun fetchPhimNganOnlineList(
        category: String,
        keyword: String,
        page: Int
    ): Pair<List<ShortDramaItem>, Boolean> {
        val url = if (keyword.isNotBlank()) {
            val enc = URLEncoder.encode(keyword, "UTF-8")
            "$PHIMNGAN_ONLINE/api/v1/search?q=$enc&page=$page"
        } else {
            val sb = StringBuilder("$PHIMNGAN_ONLINE/api/v1/series?page=$page&page_size=24")
            when {
                category == "hot" -> sb.append("&sort=hot")
                category == "updated" -> sb.append("&sort=updated")
                category == "ongoing" -> sb.append("&airing=ongoing&sort=updated")
                category.startsWith("cat:") -> {
                    val c = URLEncoder.encode(category.removePrefix("cat:"), "UTF-8")
                    sb.append("&category=$c&sort=hot")
                }
                category.startsWith("tag:") -> {
                    val t = URLEncoder.encode(category.removePrefix("tag:"), "UTF-8")
                    sb.append("&tag=$t")
                }
                else -> sb.append("&type=ai")
            }
            sb.toString()
        }

        val raw = httpGet(url, referer = "$PHIMNGAN_ONLINE/") ?: return emptyList<ShortDramaItem>() to false
        return try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("items") ?: return emptyList<ShortDramaItem>() to false
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val idInt = obj.optInt("id", 0)
                    val title = obj.optString("title", "").trim()
                    if (idInt <= 0 || title.isBlank()) continue
                    val totalEps = obj.optInt("episodes", 1).coerceAtLeast(1)
                    val tagsArr = obj.optJSONArray("tags")
                    val tags = buildList {
                        if (tagsArr != null) {
                            for (j in 0 until tagsArr.length()) {
                                val t = tagsArr.optString(j, "").trim()
                                if (t.isNotBlank()) add(t)
                            }
                        }
                    }
                    val slug = toSlug(title) + "-$idInt"
                    val isDub = tags.any { it.contains("thuyết minh", ignoreCase = true) }
                    val isAi = obj.optString("type").equals("ai", ignoreCase = true) ||
                        tags.any { it.contains("AI", ignoreCase = true) }
                    val score = obj.optDouble("score", 0.0)
                    val plays = obj.optInt("plays", 0)
                    val metric = when {
                        plays > 0 -> "${plays} lượt"
                        score > 0.0 -> "★ $score"
                        else -> ""
                    }
                    add(
                        ShortDramaItem(
                            id = idInt.toString(),
                            title = title,
                            slug = slug,
                            posterUrl = obj.optString("cover_url", ""),
                            year = obj.optInt("year", 2026).takeIf { it > 1900 }?.toString().orEmpty(),
                            episodeLabel = "$totalEps Tập",
                            totalEpisodes = totalEps,
                            audioLabel = if (isDub) "Thuyết minh" else "Vietsub",
                            category = obj.optString("category", "Phim AI"),
                            tags = tags,
                            isAi = isAi,
                            source = ShortDramaSource.PhimNganOnline,
                            scoreOrViews = metric,
                            seriesId = idInt.toString()
                        )
                    )
                }
            }
            val hasMore = root.optBoolean("has_more", false)
            list to hasMore
        } catch (_: Exception) {
            emptyList<ShortDramaItem>() to false
        }
    }

    private suspend fun fetchPhimNganOnlineDetail(item: ShortDramaItem): ShortDramaDetail? {
        val pathSlug = if (item.slug.endsWith("-${item.id}")) item.slug else "${item.slug}-${item.id}"
        val html = httpGet("$PHIMNGAN_ONLINE/phim/$pathSlug", referer = "$PHIMNGAN_ONLINE/") ?: return null

        // Parse episodes JSON from Next.js flight payload: "id":15800,"no":1
        val epRegex = Regex("""\\?"id\\?"\s*:\s*(\d+)\s*,\s*\\?"no\\?"\s*:\s*(\d+)""")
        val epsMap = linkedMapOf<Int, ShortDramaEpisode>()
        for (m in epRegex.findAll(html)) {
            val epId = m.groupValues[1]
            val epNo = m.groupValues[2].toIntOrNull() ?: continue
            if (!epsMap.containsKey(epNo)) {
                epsMap[epNo] = ShortDramaEpisode(
                    id = epId,
                    number = epNo,
                    title = "Tập $epNo",
                    slug = epId,
                    audio = "vietsub",
                    posterUrl = item.posterUrl
                )
            }
        }
        val episodes = epsMap.values.sortedBy { it.number }
        if (episodes.isEmpty()) return null

        val descMatch = Regex("""<meta\s+(?:name|property)="(?:og:)?description"\s+content="([^"]+)"""", RegexOption.IGNORE_CASE).find(html)
        val desc = decodeHtml(descMatch?.groupValues?.get(1).orEmpty())
            .ifBlank { item.description }
            .ifBlank { "${item.title} — Tuyển tập ${episodes.size} tập chuẩn ${item.audioLabel}." }

        return ShortDramaDetail(
            item = item.copy(
                totalEpisodes = episodes.size.coerceAtLeast(item.totalEpisodes),
                episodeLabel = "${episodes.size} Tập",
                description = desc
            ),
            description = desc,
            episodes = episodes
        )
    }

    private suspend fun resolvePhimNganOnlineStream(
        item: ShortDramaItem,
        episode: ShortDramaEpisode
    ): ShortDramaStream? {
        val raw = httpPostJson(
            url = "$PHIMNGAN_ONLINE/api/v1/episodes/${episode.id}/play",
            bodyJson = "{}",
            referer = "$PHIMNGAN_ONLINE/phim/${item.slug}"
        ) ?: return null

        return try {
            val obj = JSONObject(raw)
            var hlsUrl = obj.optString("hls_url", "").trim()
            val sourcesArr = obj.optJSONArray("sources") ?: obj.optJSONArray("qualities")
            if (sourcesArr != null && sourcesArr.length() > 0) {
                var bestResUrl = ""
                var bestResScore = -1
                for (i in 0 until sourcesArr.length()) {
                    val s = sourcesArr.optJSONObject(i) ?: continue
                    val u = s.optString("url", "").ifBlank { s.optString("src", "") }.ifBlank { s.optString("hls_url", "") }.trim()
                    if (u.isBlank()) continue
                    val labelDigits = Regex("""(\d{3,4})""").find(s.optString("label", "") + s.optString("quality", ""))?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val score = maxOf(s.optInt("height", 0), labelDigits)
                    if (score > bestResScore) {
                        bestResScore = score
                        bestResUrl = u
                    }
                }
                if (bestResUrl.isNotBlank()) hlsUrl = bestResUrl
            }
            if (hlsUrl.isBlank()) return null

            val w = obj.optInt("width", 720)
            val h = obj.optInt("height", 1280)
            val isPortrait = h >= w

            val subsArr = obj.optJSONArray("subtitles")
            var subSrc = ""
            if (subsArr != null && subsArr.length() > 0) {
                for (i in 0 until subsArr.length()) {
                    val sObj = subsArr.optJSONObject(i) ?: continue
                    val sUrl = sObj.optString("src", "").trim()
                    if (sUrl.isNotBlank()) {
                        subSrc = sUrl
                        if (sObj.optString("lang") == "vi") break
                    }
                }
            }

            val cues = if (subSrc.isNotBlank()) {
                decryptPhimNganOnlineSubtitles(subSrc)
            } else {
                emptyList()
            }

            ShortDramaStream(
                streamUrl = hlsUrl,
                referer = "$PHIMNGAN_ONLINE/",
                title = item.title,
                episodeTitle = episode.title,
                subtitleUrl = subSrc,
                cues = cues,
                isPortrait = isPortrait,
                audioLabel = if (cues.isNotEmpty()) "Vietsub" else item.audioLabel
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Giải mã phụ đề AES-256-GCM của phimngan.online:
     * SHA-256("pn.sub.v1:7f3a9c|<token>|<lang>"), AAD = "k<chunkIndex>"
     */
    private suspend fun decryptPhimNganOnlineSubtitles(subUrl: String): List<SubtitleCue> = withContext(Dispatchers.IO) {
        val match = Regex("""/play/([^/]+)/sub/([^/?#]+)""").find(subUrl) ?: return@withContext emptyList()
        val token = URLDecoder.decode(match.groupValues[1], "UTF-8")
        val lang = URLDecoder.decode(match.groupValues[2], "UTF-8")

        val keyMat = "pn.sub.v1:7f3a9c|$token|$lang".toByteArray(StandardCharsets.UTF_8)
        val keyBytes = MessageDigest.getInstance("SHA-256").digest(keyMat)
        val secretKey = SecretKeySpec(keyBytes, "AES")

        val cues = mutableListOf<SubtitleCue>()
        var k = 0
        var last = 0
        while (k <= last && k <= 20) {
            val chunkRaw = httpGet("$subUrl?k=$k", referer = "$PHIMNGAN_ONLINE/", timeoutMs = 6_000) ?: break
            try {
                val obj = JSONObject(chunkRaw)
                last = obj.optInt("last", k)
                val iv = Base64.decode(obj.getString("iv"), Base64.DEFAULT)
                val ct = Base64.decode(obj.getString("d"), Base64.DEFAULT)
                val chunkK = obj.optInt("k", k)
                val aad = "k$chunkK".toByteArray(StandardCharsets.UTF_8)

                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                cipher.updateAAD(aad)
                val pt = String(cipher.doFinal(ct), StandardCharsets.UTF_8)

                val arr = JSONArray(pt)
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONArray(i) ?: continue
                    if (row.length() >= 3) {
                        val startMs = (row.optDouble(0, 0.0) * 1000.0).toLong()
                        val endMs = (row.optDouble(1, 0.0) * 1000.0).toLong()
                        val text = row.optString(2, "")
                            .replace(ZERO_WIDTH, "")
                            .trim()
                        if (text.isNotBlank()) {
                            cues.add(SubtitleCue(startMs, endMs, text))
                        }
                    }
                }
            } catch (_: Exception) {
                break
            }
            k++
        }
        cues.sortedBy { it.startMs }
    }

    // =========================================================================
    // 3. SOURCE 2: PHIMNGAN.NET + PHIMNGANAPI.COM (1,200+ AI & SHORTDRAMA)
    // =========================================================================

    private suspend fun fetchPhimNganNetList(
        category: String,
        keyword: String,
        page: Int
    ): Pair<List<ShortDramaItem>, Boolean> {
        val url = if (keyword.isNotBlank()) {
            val enc = URLEncoder.encode(keyword, "UTF-8")
            "$PHIMNGAN_API/v1/search?q=$enc&page=$page&limit=24"
        } else {
            val sb = StringBuilder("$PHIMNGAN_API/v1/movies?page=$page&limit=24")
            when {
                category == "Phim AI" -> sb.append("&genre=${URLEncoder.encode("Phim AI", "UTF-8")}")
                category == "audio:thuyet_minh" -> sb.append("&audio=thuyet_minh")
                category.isNotBlank() -> sb.append("&genre=${URLEncoder.encode(category, "UTF-8")}")
            }
            sb.toString()
        }

        val raw = httpGet(url, referer = "https://phimnganapi.com/") ?: return emptyList<ShortDramaItem>() to false
        return try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("items") ?: return emptyList<ShortDramaItem>() to false
            val total = root.optInt("total", 0)
            val limit = root.optInt("limit", 24).coerceAtLeast(1)

            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val item = parsePhimNganApiItem(obj) ?: continue
                    add(item)
                }
            }
            // Đưa các mục phát trực tiếp ổn định (hen-* / tg-*) lên trước khi lọc tổng hợp
            val prioritized = list.sortedByDescending {
                it.id.startsWith("hen-") || it.id.startsWith("tg-")
            }
            val hasMore = page * limit < total
            prioritized to hasMore
        } catch (_: Exception) {
            emptyList<ShortDramaItem>() to false
        }
    }

    private fun parsePhimNganApiItem(obj: JSONObject): ShortDramaItem? {
        val id = obj.optString("id", "").trim()
        val slug = obj.optString("slug", "").trim()
        val title = obj.optString("name", "").trim()
        if ((id.isBlank() && slug.isBlank()) || title.isBlank()) return null

        val genresArr = obj.optJSONArray("genres")
        val tags = buildList {
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    val g = genresArr.optString(i, "").trim()
                    if (g.isNotBlank()) add(g)
                }
            }
        }
        val tracksArr = obj.optJSONArray("tracks")
        val tracks = buildList {
            if (tracksArr != null) {
                for (i in 0 until tracksArr.length()) {
                    add(tracksArr.optString(i, "").lowercase())
                }
            }
        }
        val contentType = obj.optString("content_type", "").lowercase()
        val isAi = contentType == "ai" ||
            id.startsWith("hen-") ||
            tags.any { it.contains("AI", ignoreCase = true) }
        val audio = when {
            tracks.any { it.contains("thuyet") } || title.contains("lồng tiếng", true) || title.contains("thuyết minh", true) -> "Thuyết minh"
            else -> "Vietsub"
        }
        val desc = obj.optString("content", "").ifBlank { obj.optString("short_content", "") }.trim()

        return ShortDramaItem(
            id = id.ifBlank { slug },
            title = title,
            originTitle = obj.optString("origin_name", ""),
            slug = slug.ifBlank { id },
            posterUrl = obj.optString("poster_url", ""),
            year = obj.optInt("year", 0).takeIf { it > 1900 }?.toString().orEmpty(),
            episodeLabel = if (obj.optString("series_title").isNotBlank()) "Nhiều phần" else "Full Bộ",
            totalEpisodes = 1,
            audioLabel = audio,
            category = tags.firstOrNull() ?: if (isAi) "Phim AI" else "ShortDrama",
            tags = tags,
            description = desc,
            isAi = isAi,
            source = ShortDramaSource.PhimNganNet,
            seriesId = obj.optString("series_id", "")
        )
    }

    private suspend fun fetchPhimNganNetDetail(item: ShortDramaItem): ShortDramaDetail? = coroutineScope {
        val apiDetailDeferred = async {
            httpGet("$PHIMNGAN_API/v1/movies/${item.slug}", referer = "https://phimnganapi.com/")
        }
        val netVideoDeferred = async {
            httpGet("$PHIMNGAN_NET_API/api/videos/${item.id}", referer = "https://phimngan.net/")
        }

        val apiRaw = apiDetailDeferred.await()
        val netRaw = netVideoDeferred.await()

        var description = item.description
        val relatedList = mutableListOf<ShortDramaItem>()
        var seriesId = item.seriesId
        val audioTracks = mutableListOf<String>()

        if (!apiRaw.isNullOrBlank()) {
            try {
                val root = JSONObject(apiRaw)
                val mv = root.optJSONObject("movie")
                if (mv != null) {
                    val c = mv.optString("content", "").ifBlank { mv.optString("short_content", "") }.trim()
                    if (c.isNotBlank()) description = c
                    if (seriesId.isBlank()) seriesId = mv.optString("series_id", "")
                    val epsArr = mv.optJSONArray("episodes")
                    if (epsArr != null) {
                        for (i in 0 until epsArr.length()) {
                            val epObj = epsArr.optJSONObject(i) ?: continue
                            val aud = epObj.optString("audio", "vietsub").trim()
                            if (aud.isNotBlank() && aud !in audioTracks) audioTracks.add(aud)
                        }
                    }
                }
                val relArr = root.optJSONArray("related")
                if (relArr != null) {
                    for (i in 0 until relArr.length()) {
                        relArr.optJSONObject(i)?.let { parsePhimNganApiItem(it) }?.let { relatedList.add(it) }
                    }
                }
            } catch (_: Exception) {}
        }

        if (!netRaw.isNullOrBlank()) {
            try {
                val vObj = JSONObject(netRaw)
                val c = vObj.optString("description", "").ifBlank { vObj.optString("synopsis_short", "") }.trim()
                if (c.isNotBlank() && description.isBlank()) description = c
                if (seriesId.isBlank()) seriesId = vObj.optString("series_id", "")
                if (vObj.optBoolean("has_vietsub", false) && "vietsub" !in audioTracks) audioTracks.add("vietsub")
                if (vObj.optBoolean("has_thuyet_minh", false) && "thuyet_minh" !in audioTracks) audioTracks.add("thuyet_minh")
            } catch (_: Exception) {}
        }

        val episodes = mutableListOf<ShortDramaEpisode>()
        if (seriesId.isNotBlank() && seriesId != "null") {
            val sRaw = httpGet("$PHIMNGAN_NET_API/api/series/$seriesId", referer = "https://phimngan.net/")
            if (!sRaw.isNullOrBlank()) {
                try {
                    val sObj = JSONObject(sRaw)
                    val partsArr = sObj.optJSONArray("parts")
                    if (partsArr != null) {
                        for (i in 0 until partsArr.length()) {
                            val pObj = partsArr.optJSONObject(i) ?: continue
                            val vid = pObj.optString("video_id", "").trim()
                            val partNo = pObj.optInt("part_number", i + 1)
                            val label = pObj.optString("part_label", "").ifBlank { "Phần $partNo" }
                            if (vid.isNotBlank()) {
                                episodes.add(
                                    ShortDramaEpisode(
                                        id = vid,
                                        number = partNo,
                                        title = label,
                                        slug = pObj.optString("slug", vid),
                                        audio = audioTracks.firstOrNull() ?: "vietsub",
                                        posterUrl = pObj.optString("poster_url", item.posterUrl)
                                    )
                                )
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        if (episodes.isEmpty()) {
            val preferredAudio = audioTracks.firstOrNull() ?: "vietsub"
            episodes.add(
                ShortDramaEpisode(
                    id = item.id,
                    number = 1,
                    title = "Full Bộ (${if (preferredAudio == "thuyet_minh") "Thuyết minh" else "Vietsub"})",
                    slug = item.slug,
                    audio = preferredAudio,
                    posterUrl = item.posterUrl
                )
            )
            if (audioTracks.size > 1) {
                val alt = audioTracks[1]
                episodes.add(
                    ShortDramaEpisode(
                        id = item.id,
                        number = 2,
                        title = "Bản ${if (alt == "thuyet_minh") "Thuyết minh" else "Vietsub"}",
                        slug = item.slug,
                        audio = alt,
                        posterUrl = item.posterUrl
                    )
                )
            }
        }

        val sortedEps = episodes.sortedBy { it.number }
        ShortDramaDetail(
            item = item.copy(
                totalEpisodes = sortedEps.size,
                episodeLabel = if (sortedEps.size > 1) "${sortedEps.size} Phần" else "Full Bộ",
                description = description
            ),
            description = description.ifBlank { "${item.title} — Phim ngắn tuyển chọn trên PhimNgắn Net." },
            episodes = sortedEps,
            related = relatedList
        )
    }

    private suspend fun resolvePhimNganNetStream(
        item: ShortDramaItem,
        episode: ShortDramaEpisode
    ): ShortDramaStream? {
        val audio = episode.audio.ifBlank { "vietsub" }
        val payload = JSONObject().apply {
            put("id", episode.id)
            put("audio", audio)
            put("position", 0)
        }.toString()

        val capRaw = httpPostJson(
            url = "$PHIMNGAN_NET_API/api/v1/video/fallback/playlist-capability",
            bodyJson = payload,
            referer = "https://phimngan.net/"
        )

        if (!capRaw.isNullOrBlank()) {
            try {
                val obj = JSONObject(capRaw)
                val streamUrl = obj.optString("cdn_url", "")
                    .ifBlank { obj.optString("worker_url", "") }
                    .ifBlank { obj.optString("url", "") }
                    .trim()
                if (streamUrl.isNotBlank()) {
                    // Check video metadata for subtitle track if any
                    var subUrl = ""
                    var cues: List<SubtitleCue> = emptyList()
                    val vRaw = httpGet("$PHIMNGAN_NET_API/api/videos/${episode.id}", referer = "https://phimngan.net/")
                    if (!vRaw.isNullOrBlank()) {
                        try {
                            val vObj = JSONObject(vRaw)
                            subUrl = vObj.optString("subtitle_url", "").trim()
                            if (subUrl.startsWith("/")) subUrl = "$PHIMNGAN_NET_API$subUrl"
                            if (subUrl.isNotBlank()) {
                                val subText = httpGet(subUrl, referer = "https://phimngan.net/")
                                if (!subText.isNullOrBlank()) cues = parseSrtOrVtt(subText)
                            }
                        } catch (_: Exception) {}
                    }

                    return ShortDramaStream(
                        streamUrl = streamUrl,
                        referer = "https://phimngan.net/",
                        title = item.title,
                        episodeTitle = episode.title,
                        subtitleUrl = subUrl,
                        cues = cues,
                        isPortrait = false, // Nhiều bộ Phim AI / Ngắn Net có khung hình chuẩn ngang hoặc 9:16, Fit mặc định để không bị cắt chữ!
                        audioLabel = if (audio == "thuyet_minh") "Thuyết minh" else "Vietsub"
                    )
                }
            } catch (_: Exception) {}
        }

        // Fallback: kiểm tra xem video có manifest_url hoặc direct_mp4 trực tiếp không
        val vRaw = httpGet("$PHIMNGAN_NET_API/api/videos/${episode.id}", referer = "https://phimngan.net/")
        if (!vRaw.isNullOrBlank()) {
            try {
                val vObj = JSONObject(vRaw)
                val direct = vObj.optString("manifest_url_vietsub", "")
                    .ifBlank { vObj.optString("direct_mp4_vietsub", "") }
                    .ifBlank { vObj.optString("manifest_url_thuyet_minh", "") }
                    .ifBlank { vObj.optString("direct_mp4_thuyet_minh", "") }
                    .trim()
                if (direct.isNotBlank()) {
                    return ShortDramaStream(
                        streamUrl = direct,
                        referer = "https://phimngan.net/",
                        title = item.title,
                        episodeTitle = episode.title,
                        isPortrait = false,
                        audioLabel = item.audioLabel
                    )
                }
            } catch (_: Exception) {}
        }

        // Cross-source rescue: nếu bản dw-* trên PhimNganNet không phát trực tiếp được, thử tìm trùng tên trên PhimNganOnline
        val cleanTitle = item.title
            .replace(Regex("""\(.*?\)"""), "")
            .replace(Regex("""\[.*?\]"""), "")
            .replace("Phim Ngắn Full Bộ", "", ignoreCase = true)
            .replace("-", " ")
            .trim()
        if (cleanTitle.length >= 4) {
            val altItems = fetchPhimNganOnlineList("", cleanTitle, 1).first
            val matched = altItems.firstOrNull { isSimilarTitle(it.title, cleanTitle) }
            if (matched != null) {
                val altDetail = getDetail(matched)
                val altEp = altDetail?.episodes?.firstOrNull()
                if (altEp != null) {
                    return resolvePhimNganOnlineStream(altDetail.item, altEp)
                }
            }
        }
        return null
    }

    // =========================================================================
    // 4. SOURCE 3: PHIMAI.ONLINE (10.000+ AI FILMS CATALOG + YOUTUBE EMBED)
    // =========================================================================

    private data class PhimAiEntry(
        val rank: Int,
        val id: String,
        val title: String,
        val titleSlug: String,
        val channel: String,
        val viewsNum: Long,
        val dur: String,
        val cat: String,
        val tool: String,
        val blurb: String,
        val genres: List<String>,
        val genresSlug: List<String>
    )

    private val PHIMAI_CAT_LABELS = mapOf(
        "fantasy" to "Fantasy & Thần thoại",
        "scifi" to "Viễn tưởng Sci-Fi",
        "kinhdi" to "Kinh dị AI",
        "vietnam" to "Việt Nam & Vietsub",
        "trung" to "TQ Vietsub / Lồng Tiếng",
        "dai" to "Phim dài",
        "ngan" to "Phim ngắn & Festival",
        "hoathinh" to "Hoạt hình AI"
    )

    private val phimAiMutex = Mutex()
    @Volatile
    private var phimAiCache: List<PhimAiEntry>? = null

    private suspend fun ensurePhimAiIndex(): List<PhimAiEntry> {
        phimAiCache?.let { return it }
        return phimAiMutex.withLock {
            phimAiCache?.let { return@withLock it }
            val raw = httpGet("$PHIMAI_ONLINE/data/search-index.json", referer = "$PHIMAI_ONLINE/", timeoutMs = 25_000)
                ?: return@withLock emptyList()
            val arr = try {
                JSONArray(raw)
            } catch (_: Exception) {
                return@withLock emptyList()
            }
            val parsed = ArrayList<PhimAiEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val row = arr.optJSONArray(i) ?: continue
                val id = row.optString(1, "").trim()
                val title = row.optString(2, "").trim()
                if (id.isBlank() || title.isBlank()) continue
                val rank = row.optInt(0, 0)
                val channel = row.optString(3, "").trim()
                val vRaw = row.opt(4)
                val viewsNum = when (vRaw) {
                    is Number -> vRaw.toLong()
                    is String -> vRaw.trim().toLongOrNull() ?: 0L
                    else -> 0L
                }
                val dur = row.optString(5, "").trim()
                val cat = row.optString(6, "").trim()
                val tool = row.optString(7, "").trim()
                val blurb = row.optString(8, "").trim()
                val gArr = row.optJSONArray(9)
                val genres = buildList {
                    if (gArr != null) {
                        for (j in 0 until gArr.length()) {
                            val g = gArr.optString(j, "").trim()
                            if (g.isNotBlank()) add(g)
                        }
                    }
                }
                parsed.add(
                    PhimAiEntry(
                        rank = rank,
                        id = id,
                        title = title,
                        titleSlug = toSlug("$title $channel $blurb"),
                        channel = channel,
                        viewsNum = viewsNum,
                        dur = dur,
                        cat = cat,
                        tool = tool,
                        blurb = blurb,
                        genres = genres,
                        genresSlug = genres.map { toSlug(it) }
                    )
                )
            }
            val sortedNewest = parsed.sortedByDescending { it.rank }
            phimAiCache = sortedNewest
            sortedNewest
        }
    }

    private fun formatPhimAiViews(views: Long): String {
        return when {
            views >= 1_000_000L -> String.format("%.1fM view", views / 1_000_000.0).replace(".0M", "M")
            views >= 1_000L -> "${views / 1_000L}K view"
            views > 0L -> "$views view"
            else -> ""
        }
    }

    private fun PhimAiEntry.toShortDramaItem(): ShortDramaItem {
        val catLabel = PHIMAI_CAT_LABELS[cat] ?: cat
        val tagsList = (listOfNotNull(catLabel.takeIf { it.isNotBlank() }) + genres).distinct().take(4)
        val audio = when {
            cat == "trung" || cat == "vietnam" -> "Vietsub"
            tool.isNotBlank() -> tool
            else -> "AI YouTube"
        }
        return ShortDramaItem(
            id = id,
            title = title,
            originTitle = channel,
            slug = id,
            posterUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            episodeLabel = dur.ifBlank { "Full" },
            totalEpisodes = 1,
            audioLabel = audio,
            category = catLabel,
            tags = tagsList,
            description = blurb,
            isAi = true,
            source = ShortDramaSource.PhimAiOnline,
            scoreOrViews = formatPhimAiViews(viewsNum),
            seriesId = cat
        )
    }

    private suspend fun fetchPhimAiOnlineList(
        category: String,
        keyword: String,
        page: Int
    ): Pair<List<ShortDramaItem>, Boolean> {
        val index = ensurePhimAiIndex()
        if (index.isEmpty()) return emptyList<ShortDramaItem>() to false

        val cleanKw = keyword.trim()
        val filtered: List<PhimAiEntry> = when {
            cleanKw.isNotBlank() -> {
                val kwSlug = toSlug(cleanKw)
                val kwTerms = kwSlug.split('-').filter { it.isNotBlank() }
                index.filter { entry ->
                    entry.titleSlug.contains(kwSlug) ||
                        (kwTerms.size > 1 && kwTerms.all { entry.titleSlug.contains(it) })
                }
            }
            category == "topview" -> index.sortedByDescending { it.viewsNum }
            category.startsWith("cat:") -> {
                val targetCat = category.removePrefix("cat:").trim()
                index.filter { it.cat.equals(targetCat, ignoreCase = true) }
            }
            category.startsWith("genre:") -> {
                val targetGenreSlug = toSlug(category.removePrefix("genre:"))
                index.filter { entry -> entry.genresSlug.any { it == targetGenreSlug || it.contains(targetGenreSlug) } }
            }
            else -> index
        }

        val pageSize = 30
        val start = ((page - 1).coerceAtLeast(0)) * pageSize
        if (start >= filtered.size) return emptyList<ShortDramaItem>() to false
        val end = (start + pageSize).coerceAtMost(filtered.size)
        val items = filtered.subList(start, end).map { it.toShortDramaItem() }
        return items to (end < filtered.size)
    }

    private suspend fun fetchPhimAiOnlineDetail(item: ShortDramaItem): ShortDramaDetail {
        val index = phimAiCache ?: ensurePhimAiIndex()
        val entry = index.firstOrNull { it.id == item.id || it.id == item.slug }
        val enriched = entry?.toShortDramaItem() ?: item
        val desc = enriched.description.ifBlank {
            listOfNotNull(enriched.originTitle.takeIf { it.isNotBlank() }, enriched.category.takeIf { it.isNotBlank() })
                .joinToString(" • ")
        }
        val epTitle = "Full • ${enriched.episodeLabel.ifBlank { "Phim AI" }}"
        val episode = ShortDramaEpisode(
            id = enriched.id,
            number = 1,
            title = epTitle,
            slug = enriched.slug,
            audio = enriched.audioLabel,
            sourceUrl = enriched.id,
            posterUrl = enriched.posterUrl
        )
        val related = if (index.isNotEmpty()) {
            index.asSequence()
                .filter { it.id != enriched.id && (it.cat == enriched.seriesId || it.channel == enriched.originTitle) }
                .take(12)
                .map { it.toShortDramaItem() }
                .toList()
        } else {
            emptyList()
        }
        return ShortDramaDetail(
            item = enriched,
            description = desc,
            episodes = listOf(episode),
            related = related
        )
    }

    private data class YoutubeDirectResult(
        val options: List<ShortDramaQualityOption>,
        val hlsUrl: String,
        val userAgent: String
    )

    private fun youtubeVideoCodecRank(mimeType: String): Int {
        val lower = mimeType.lowercase()
        return when {
            lower.contains("avc1") -> 3
            lower.contains("vp9") || lower.contains("vp09") -> 2
            lower.contains("av01") -> 1
            else -> 0
        }
    }

    private suspend fun requestYoutubePlayerJson(
        videoId: String,
        clientName: String,
        clientVersion: String,
        userAgent: String,
        androidSdkVersion: Int? = null
    ): JSONObject? {
        val client = JSONObject().apply {
            put("clientName", clientName)
            put("clientVersion", clientVersion)
            if (androidSdkVersion != null) put("androidSdkVersion", androidSdkVersion)
            put("hl", "vi")
            put("gl", "VN")
        }
        val payload = JSONObject().apply {
            put("context", JSONObject().put("client", client))
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }
        val raw = httpPostJson(
            url = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
            bodyJson = payload.toString(),
            referer = "",
            timeoutMs = 8_000,
            userAgent = userAgent
        ) ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    private fun extractYoutubeQualities(streaming: JSONObject): Pair<List<ShortDramaQualityOption>, String> {
        // 1. Muxed progressive formats (single-stream MP4, typically 360p itag=18, most reliable across devices)
        val formats = streaming.optJSONArray("formats")
        val muxedByHeight = LinkedHashMap<Int, ShortDramaQualityOption>()
        if (formats != null) {
            for (i in 0 until formats.length()) {
                val fmt = formats.optJSONObject(i) ?: continue
                val url = fmt.optString("url", "").trim()
                val mime = fmt.optString("mimeType", "")
                if (url.isNotBlank() && mime.startsWith("video/mp4", ignoreCase = true)) {
                    val w = fmt.optInt("width", 0)
                    val h = fmt.optInt("height", 0)
                    val res = if (w > 0 && h > 0) minOf(w, h) else h
                    if (res > 0) {
                        muxedByHeight[res] = ShortDramaQualityOption(
                            label = "${res}p",
                            height = res,
                            videoUrl = url,
                            audioUrl = "",
                            isMuxed = true
                        )
                    }
                }
            }
        }

        // 2. Adaptive DASH formats (144p..1080p video-only + separate audio tracks)
        val adaptive = streaming.optJSONArray("adaptiveFormats")
        var bestAudioUrl: String? = null
        var bestAudioRank = -1
        var bestAudioBitrate = -1L

        data class VideoPick(val url: String, val codecRank: Int, val bitrate: Long)
        val adaptiveByHeight = LinkedHashMap<Int, VideoPick>()

        if (adaptive != null) {
            for (i in 0 until adaptive.length()) {
                val fmt = adaptive.optJSONObject(i) ?: continue
                val url = fmt.optString("url", "").trim()
                if (url.isBlank()) continue
                val mime = fmt.optString("mimeType", "")
                val bitrate = fmt.optLong("bitrate", 0L)

                if (mime.startsWith("video/", ignoreCase = true)) {
                    val w = fmt.optInt("width", 0)
                    val h = fmt.optInt("height", 0)
                    val res = if (w > 0 && h > 0) minOf(w, h) else h
                    if (res <= 0 || res > 1080) continue
                    val codecRank = youtubeVideoCodecRank(mime)
                    val prev = adaptiveByHeight[res]
                    val isBetter = prev == null ||
                        codecRank > prev.codecRank ||
                        (codecRank == prev.codecRank && bitrate > prev.bitrate)
                    if (isBetter) {
                        adaptiveByHeight[res] = VideoPick(url, codecRank, bitrate)
                    }
                } else if (mime.startsWith("audio/", ignoreCase = true)) {
                    val audioTrack = fmt.optJSONObject("audioTrack")
                    val isDefaultTrack = audioTrack?.optBoolean("audioIsDefault", true) ?: true
                    val channels = fmt.optInt("audioChannels", 2)
                    val lowerMime = mime.lowercase()
                    val isStereoAac = lowerMime.startsWith("audio/mp4") && lowerMime.contains("mp4a") && channels <= 2
                    val isAnyAac = lowerMime.startsWith("audio/mp4") && lowerMime.contains("mp4a")
                    val isOpus = lowerMime.startsWith("audio/webm") && lowerMime.contains("opus")
                    val rank = (if (isDefaultTrack) 10 else 0) + when {
                        isStereoAac -> 3
                        isAnyAac -> 2
                        isOpus -> 1
                        else -> 0
                    }
                    if (rank > bestAudioRank || (rank == bestAudioRank && bitrate > bestAudioBitrate)) {
                        bestAudioRank = rank
                        bestAudioBitrate = bitrate
                        bestAudioUrl = url
                    }
                }
            }
        }

        val optionsMap = LinkedHashMap<Int, ShortDramaQualityOption>()
        // Always prefer muxed MP4 for heights that have one (e.g., 360p)
        muxedByHeight.forEach { (res, opt) -> optionsMap[res] = opt }
        if (!bestAudioUrl.isNullOrBlank()) {
            adaptiveByHeight.forEach { (res, pick) ->
                if (!optionsMap.containsKey(res)) {
                    optionsMap[res] = ShortDramaQualityOption(
                        label = "${res}p",
                        height = res,
                        videoUrl = pick.url,
                        audioUrl = bestAudioUrl!!,
                        isMuxed = false
                    )
                }
            }
        }

        val sortedOptions = optionsMap.values.sortedByDescending { it.height }
        val hlsManifest = streaming.optString("hlsManifestUrl", "").trim()
        return sortedOptions to hlsManifest
    }

    private suspend fun fetchYoutubeDirectStream(videoId: String): YoutubeDirectResult? {
        val clients = listOf(
            Triple("ANDROID", "20.10.38", YT_ANDROID_UA to 30),
            Triple("IOS", "20.10.4", YT_IOS_UA to null)
        )
        for ((name, ver, uaAndSdk) in clients) {
            val (ua, sdk) = uaAndSdk
            val root = requestYoutubePlayerJson(videoId, name, ver, ua, sdk) ?: continue
            val streaming = root.optJSONObject("streamingData") ?: continue
            val (options, hls) = extractYoutubeQualities(streaming)
            if (options.isNotEmpty() || hls.isNotBlank()) {
                return YoutubeDirectResult(options = options, hlsUrl = hls, userAgent = ua)
            }
        }
        return null
    }

    fun selectYoutubeQuality(
        stream: ShortDramaStream,
        preferredHeight: Int
    ): ShortDramaStream {
        val options = stream.qualityOptions
        if (options.isEmpty()) return stream
        val chosen = options.firstOrNull { it.height == preferredHeight && it.isMuxed }
            ?: options.firstOrNull { it.height == preferredHeight }
            ?: if (preferredHeight <= 360) {
                options.filter { it.isMuxed }.maxByOrNull { it.height }
                    ?: options.filter { it.height <= 360 }.maxByOrNull { it.height }
                    ?: options.last()
            } else {
                options.filter { it.height <= preferredHeight }.maxByOrNull { it.height }
                    ?: options.first()
            }

        val fallbacks = buildList {
            // Lower resolutions below chosen, preferring muxed MP4 if available
            options.filter { it.height < chosen.height }
                .sortedWith(compareByDescending<ShortDramaQualityOption> { it.isMuxed }.thenByDescending { it.height })
                .forEach { opt ->
                    add(ShortDramaStreamCandidate(opt.videoUrl, opt.audioUrl, opt.label, opt.height))
                }
            options.filter { it.isMuxed && it.videoUrl != chosen.videoUrl }
                .forEach { opt ->
                    add(ShortDramaStreamCandidate(opt.videoUrl, opt.audioUrl, opt.label, opt.height))
                }
        }.distinctBy { it.videoUrl to it.audioUrl }

        return stream.copy(
            streamUrl = chosen.videoUrl,
            audioStreamUrl = chosen.audioUrl,
            selectedQualityLabel = chosen.label,
            fallbackStreams = fallbacks
        )
    }

    private suspend fun resolvePhimAiOnlineStream(
        item: ShortDramaItem,
        episode: ShortDramaEpisode,
        preferredYoutubeHeight: Int = ShortDramaStore.DEFAULT_YT_QUALITY_HEIGHT
    ): ShortDramaStream? {
        val vid = episode.sourceUrl.ifBlank { item.id.ifBlank { item.slug } }.trim()
        if (vid.isBlank()) return null
        val direct = fetchYoutubeDirectStream(vid)
        if (direct != null && (direct.options.isNotEmpty() || direct.hlsUrl.isNotBlank())) {
            val base = ShortDramaStream(
                streamUrl = direct.hlsUrl,
                referer = "",
                title = item.title,
                episodeTitle = episode.title,
                isPortrait = false,
                audioLabel = item.audioLabel,
                youtubeVideoId = vid,
                useEmbedPlayer = false,
                userAgent = direct.userAgent,
                qualityOptions = direct.options,
                selectedQualityLabel = if (direct.options.isEmpty()) "Auto HD" else ""
            )
            return if (direct.options.isNotEmpty()) {
                selectYoutubeQuality(base, preferredYoutubeHeight)
            } else {
                base
            }
        }
        return ShortDramaStream(
            streamUrl = "https://www.youtube.com/watch?v=$vid",
            referer = "$PHIMAI_ONLINE/",
            title = item.title,
            episodeTitle = episode.title,
            isPortrait = false,
            audioLabel = item.audioLabel,
            youtubeVideoId = vid,
            useEmbedPlayer = true
        )
    }

    // =========================================================================
    // 5. UNIFIED DETAIL & STREAM RESOLUTION + SUBTITLE PARSER
    // =========================================================================

    suspend fun getDetail(item: ShortDramaItem): ShortDramaDetail? {
        val key = "${item.source.name}:${item.id.ifBlank { item.slug }}"
        detailCache[key]?.let { return it }

        val fetched = when (item.source) {
            ShortDramaSource.PhimNganOnline -> fetchPhimNganOnlineDetail(item)
            ShortDramaSource.PhimNganNet -> fetchPhimNganNetDetail(item)
            ShortDramaSource.PhimAiOnline -> fetchPhimAiOnlineDetail(item)
        }
        if (fetched != null) {
            detailCache[key] = fetched
        }
        return fetched
    }

    suspend fun resolveStream(
        item: ShortDramaItem,
        episode: ShortDramaEpisode,
        preferredYoutubeHeight: Int = ShortDramaStore.DEFAULT_YT_QUALITY_HEIGHT
    ): ShortDramaStream? {
        val cacheKey = "${item.source.name}:${item.id}:${episode.id}:${episode.number}:${episode.audio}"
        val now = System.currentTimeMillis()
        streamCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < STREAM_CACHE_TTL_MS && cached.streamUrl.isNotBlank()) {
                return if (!cached.useEmbedPlayer && cached.qualityOptions.isNotEmpty()) {
                    selectYoutubeQuality(cached, preferredYoutubeHeight)
                } else {
                    cached
                }
            }
        }

        val resolved = when (item.source) {
            ShortDramaSource.PhimNganOnline -> resolvePhimNganOnlineStream(item, episode)
            ShortDramaSource.PhimNganNet -> resolvePhimNganNetStream(item, episode)
            ShortDramaSource.PhimAiOnline -> resolvePhimAiOnlineStream(item, episode, preferredYoutubeHeight)
        }
        if (resolved != null && resolved.streamUrl.isNotBlank()) {
            streamCache[cacheKey] = now to resolved
        }
        return resolved
    }

    fun parseSrtOrVtt(raw: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        val blocks = normalized.split(Regex("\n{2,}"))
        val timeRegex = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})""")

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val timeIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeIdx < 0) continue
            val m = timeRegex.find(lines[timeIdx]) ?: continue

            val startMs = parseTimestampMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
            val endMs = parseTimestampMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
            val text = lines.drop(timeIdx + 1)
                .joinToString("\n")
                .replace(HTML_TAGS, "")
                .replace(ZERO_WIDTH, "")
                .trim()
            if (text.isNotBlank() && endMs > startMs) {
                cues.add(SubtitleCue(startMs, endMs, text))
            }
        }
        return cues
    }

    private fun parseTimestampMs(hStr: String, mStr: String, sStr: String, msStr: String): Long {
        val h = hStr.toLongOrNull() ?: 0L
        val m = mStr.toLongOrNull() ?: 0L
        val s = sStr.toLongOrNull() ?: 0L
        val ms = msStr.toLongOrNull() ?: 0L
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    private fun toSlug(text: String): String {
        val nfd = Normalizer.normalize(text.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
        return nfd.replace(DIACRITICS, "")
            .lowercase()
            .replace(NON_ALPHANUM, "-")
            .trim('-')
    }

    private fun isSimilarTitle(a: String, b: String): Boolean {
        val na = toSlug(a)
        val nb = toSlug(b)
        return na == nb || na.contains(nb) || nb.contains(na)
    }

    private fun decodeHtml(input: String): String {
        return input
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
    }
}
