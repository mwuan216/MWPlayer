package com.tmplayer.shortdrama

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
        ShortDramaSource.MotChillAi -> listOf(
            ShortDramaFilterOption("", "🔥 Mới cập nhật"),
            ShortDramaFilterOption("bang-xep-hang", "🏆 Bảng xếp hạng"),
            ShortDramaFilterOption("revenge", "⚔️ Báo Thù"),
            ShortDramaFilterOption("romance", "💕 Lãng Mạn"),
            ShortDramaFilterOption("ceo", "💼 Tổng Tài"),
            ShortDramaFilterOption("werewolf", "🐺 Người Sói / Kỳ Ảo"),
            ShortDramaFilterOption("betrayal", "💔 Phản Bội"),
            ShortDramaFilterOption("hidden-identity", "🎭 Thân Phận Ẩn"),
            ShortDramaFilterOption("fake-vs-real-heiress", "👑 Thiên Kim Thật Giả"),
            ShortDramaFilterOption("contract-vows", "📜 Hôn Nhân Hợp Đồng"),
            ShortDramaFilterOption("rebirth", "🔄 Trọng Sinh"),
            ShortDramaFilterOption("time-travel", "🌀 Xuyên Không"),
            ShortDramaFilterOption("fantasy", "✨ Huyền Huyễn"),
            ShortDramaFilterOption("campus-romance", "🎓 Học Đường"),
            ShortDramaFilterOption("history", "🕒 Đã xem"),
            ShortDramaFilterOption("watchlist", "⭐ Theo dõi")
        )
    }
}

object ShortDramaRepository {

    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private const val PHIMNGAN_ONLINE = "https://phimngan.online"
    private const val PHIMNGAN_API = "https://api.phimnganapi.com"
    private const val PHIMNGAN_NET_API = "https://api.phimngan.net"
    private const val MOTCHILL_AI = "https://motchillai.com"
    private const val PHIMMOI_AI = "https://phimmoiai.com"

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
        timeoutMs: Int = 10_000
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
                setRequestProperty("User-Agent", CHROME_UA)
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
            ShortDramaSource.MotChillAi -> fetchMotChillAiList(category, "", page)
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
                    ShortDramaSource.MotChillAi -> fetchMotChillAiList("", keyword, page)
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
            val hlsUrl = obj.optString("hls_url", "").trim()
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
    // 4. SOURCE 3: MOTCHILLAI.COM (SHORTDRAMA HLS + DIRECT SRT VIETSUB)
    // =========================================================================

    private suspend fun fetchMotChillAiList(
        category: String,
        keyword: String,
        page: Int
    ): Pair<List<ShortDramaItem>, Boolean> {
        val url = when {
            keyword.isNotBlank() -> {
                val enc = URLEncoder.encode(keyword, "UTF-8")
                "$MOTCHILL_AI/phim?q=$enc&page=$page"
            }
            category == "bang-xep-hang" -> "$MOTCHILL_AI/bang-xep-hang?page=$page"
            category.isNotBlank() -> "$MOTCHILL_AI/the-loai/$category?page=$page"
            else -> "$MOTCHILL_AI/phim?page=$page"
        }

        var usedBase = MOTCHILL_AI
        var html = httpGet(url, referer = "$MOTCHILL_AI/")
        if (html.isNullOrBlank()) {
            usedBase = PHIMMOI_AI
            val fallbackUrl = url.replace(MOTCHILL_AI, PHIMMOI_AI)
            html = httpGet(fallbackUrl, referer = "$PHIMMOI_AI/")
        }
        if (html.isNullOrBlank()) return emptyList<ShortDramaItem>() to false

        val items = parseMotChillHtml(html, usedBase)
        val hasNext = html.contains("page=${page + 1}") || items.size >= 18
        return items to hasNext
    }

    private fun parseMotChillHtml(html: String, baseHost: String): List<ShortDramaItem> {
        val list = mutableListOf<ShortDramaItem>()
        // Support both ph-wcard (motchillai) and ph-card (phimmoiai / grid)
        val blockRegex = Regex(
            """<article class="(?:ph-wcard|ph-card)"[^>]*>(.*?)</article>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val hrefRegex = Regex("""href="/phim/([^"/]+)"""")
        val imgRegex = Regex("""<img[^>]+src="([^"]+)"""")
        val tagRegex = Regex("""class="ph-(?:tag|card-badge)"[^>]*>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
        val titleRegex = Regex("""class="ph-wcard-title"[^>]*>\s*<a[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val altTitleRegex = Regex("""class="ph-card-title"[^>]*>(.*?)</""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val imgAltRegex = Regex("""alt="([^"]+)"""")

        for (m in blockRegex.findAll(html)) {
            val block = m.groupValues[1]
            val slug = hrefRegex.find(block)?.groupValues?.get(1)?.trim() ?: continue
            var img = imgRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            if (img.startsWith("/")) img = "$baseHost$img"
            val tagText = decodeHtml(tagRegex.find(block)?.groupValues?.get(1)?.replace(HTML_TAGS, "").orEmpty()).trim()
            val rawTitle = titleRegex.find(block)?.groupValues?.get(1)
                ?: altTitleRegex.find(block)?.groupValues?.get(1)
                ?: imgAltRegex.find(block)?.groupValues?.get(1)
                ?: slug.replace('-', ' ')
            val title = decodeHtml(rawTitle.replace(HTML_TAGS, "")).trim()
            if (title.isBlank()) continue

            val epCount = Regex("""/(\d+)""").find(tagText)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""(\d+)""").find(tagText)?.groupValues?.get(1)?.toIntOrNull()
                ?: 1

            list.add(
                ShortDramaItem(
                    id = slug,
                    title = title,
                    slug = slug,
                    posterUrl = img,
                    episodeLabel = tagText.ifBlank { "ShortDrama" },
                    totalEpisodes = epCount,
                    audioLabel = "Vietsub",
                    category = "ShortDrama",
                    tags = listOf("ShortDrama", "Vietsub"),
                    isAi = title.contains("AI", ignoreCase = true),
                    source = ShortDramaSource.MotChillAi
                )
            )
        }
        return list.distinctBy { it.slug }
    }

    private suspend fun fetchMotChillAiDetail(item: ShortDramaItem): ShortDramaDetail? {
        var usedBase = MOTCHILL_AI
        var html = httpGet("$MOTCHILL_AI/phim/${item.slug}", referer = "$MOTCHILL_AI/")
        if (html.isNullOrBlank()) {
            usedBase = PHIMMOI_AI
            html = httpGet("$PHIMMOI_AI/phim/${item.slug}", referer = "$PHIMMOI_AI/")
        }
        if (html.isNullOrBlank()) return null

        val descMatch = Regex("""<meta\s+property="og:description"\s+content="([^"]+)"""").find(html)
        val desc = decodeHtml(descMatch?.groupValues?.get(1).orEmpty())
            .ifBlank { item.description }

        val epRegex = Regex("""href="/phim/${Regex.escape(item.slug)}/tap-(\d+)"""")
        val epNums = epRegex.findAll(html).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().sorted().toList()
        val episodes = epNums.map { no ->
            ShortDramaEpisode(
                id = "${item.slug}:$no",
                number = no,
                title = "Tập $no",
                slug = "tap-$no",
                sourceUrl = "$usedBase/phim/${item.slug}/tap-$no",
                posterUrl = item.posterUrl
            )
        }
        if (episodes.isEmpty()) return null

        val related = parseMotChillHtml(html, usedBase).filter { it.slug != item.slug }.take(12)

        return ShortDramaDetail(
            item = item.copy(
                totalEpisodes = episodes.size,
                episodeLabel = "${episodes.size} Tập",
                description = desc
            ),
            description = desc,
            episodes = episodes,
            related = related
        )
    }

    private suspend fun resolveMotChillAiStream(
        item: ShortDramaItem,
        episode: ShortDramaEpisode
    ): ShortDramaStream? {
        val watchUrl = episode.sourceUrl.ifBlank { "$MOTCHILL_AI/phim/${item.slug}/tap-${episode.number}" }
        val baseHost = try {
            val u = URI(watchUrl)
            "${u.scheme}://${u.host}"
        } catch (_: Exception) {
            MOTCHILL_AI
        }
        val html = httpGet(watchUrl, referer = "$baseHost/phim/${item.slug}") ?: return null

        val videoProxyB64 = Regex("""data-src="/video-proxy\?u=([^"&]+)""").find(html)?.groupValues?.get(1) ?: return null
        val m3u8Url = decodeProxyUrl(videoProxyB64)
        if (m3u8Url.isBlank()) return null

        // Extract Vietnamese subtitle track (checking both attribute orders)
        val subB64 = Regex("""<track[^>]+src="/video-proxy\?u=([^"&]+)[^"]*"[^>]*srclang="vi"""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.get(1)
            ?: Regex("""<track[^>]+srclang="vi"[^>]*src="/video-proxy\?u=([^"&]+)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .find(html)?.groupValues?.get(1)

        val subUrl = if (!subB64.isNullOrBlank()) decodeProxyUrl(subB64) else ""
        val cues = if (subUrl.isNotBlank()) {
            val rawSrt = httpGet(subUrl, referer = "$baseHost/")
            if (!rawSrt.isNullOrBlank()) parseSrtOrVtt(rawSrt) else emptyList()
        } else {
            emptyList()
        }

        return ShortDramaStream(
            streamUrl = m3u8Url,
            referer = "$baseHost/",
            title = item.title,
            episodeTitle = episode.title,
            subtitleUrl = subUrl,
            cues = cues,
            isPortrait = true,
            audioLabel = if (cues.isNotEmpty()) "Vietsub" else item.audioLabel
        )
    }

    private fun decodeProxyUrl(encoded: String): String {
        return try {
            val urlDecoded = URLDecoder.decode(encoded, "UTF-8")
            val bytes = Base64.decode(urlDecoded, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            String(bytes, StandardCharsets.UTF_8).trim()
        } catch (_: Exception) {
            try {
                val urlDecoded = URLDecoder.decode(encoded, "UTF-8")
                val pad = "=".repeat((4 - urlDecoded.length % 4) % 4)
                val standard = urlDecoded.replace('-', '+').replace('_', '/') + pad
                String(Base64.decode(standard, Base64.DEFAULT), StandardCharsets.UTF_8).trim()
            } catch (_: Exception) {
                ""
            }
        }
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
            ShortDramaSource.MotChillAi -> fetchMotChillAiDetail(item)
        }
        if (fetched != null) {
            detailCache[key] = fetched
        }
        return fetched
    }

    suspend fun resolveStream(item: ShortDramaItem, episode: ShortDramaEpisode): ShortDramaStream? {
        val cacheKey = "${item.source.name}:${item.id}:${episode.id}:${episode.number}:${episode.audio}"
        val now = System.currentTimeMillis()
        streamCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < STREAM_CACHE_TTL_MS && cached.streamUrl.isNotBlank()) {
                return cached
            }
        }

        val resolved = when (item.source) {
            ShortDramaSource.PhimNganOnline -> resolvePhimNganOnlineStream(item, episode)
            ShortDramaSource.PhimNganNet -> resolvePhimNganNetStream(item, episode)
            ShortDramaSource.MotChillAi -> resolveMotChillAiStream(item, episode)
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
