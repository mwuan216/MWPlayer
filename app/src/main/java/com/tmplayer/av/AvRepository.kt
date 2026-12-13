package com.tmplayer.av

import com.tmplayer.movie.FilterOption
import com.tmplayer.movie.MovieDetail
import com.tmplayer.movie.MovieEpisode
import com.tmplayer.movie.MovieItem
import com.tmplayer.movie.MovieServer
import com.tmplayer.movie.MovieSource
import com.tmplayer.movie.MovieStream
import com.tmplayer.movie.MovieWatchProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

object AvFilterData {
    fun categoriesFor(source: MovieSource): List<FilterOption> = when (source) {
        MovieSource.MissAV -> listOf(
            FilterOption("", "Tất cả"),
            FilterOption("for-you", "✨ Đề xuất cho bạn"),
            FilterOption("history", "Xem gần đây"),
            FilterOption("watchlist", "Theo dõi"),
            FilterOption("new", "Mới phát hành"),
            FilterOption("today-hot", "Hot hôm nay"),
            FilterOption("weekly-hot", "Hot tuần"),
            FilterOption("monthly-hot", "Hot tháng"),
            FilterOption("uncensored-leak", "Uncensored Leak"),
            FilterOption("uncensored", "Không che (Uncensored)"),
            FilterOption("censored", "Có che (Censored)"),
            FilterOption("siro", "Amateur / SIRO / FC2"),
            FilterOption("english-subtitle", "Engsub / Phụ đề"),
            FilterOption("chinese-subtitle", "Subtitled"),
            FilterOption("madou", "Chinese AV")
        )
        MovieSource.XXVN -> listOf(
            FilterOption("", "Tất cả"),
            FilterOption("for-you", "✨ Đề xuất cho bạn"),
            FilterOption("history", "Xem gần đây"),
            FilterOption("watchlist", "Theo dõi"),
            FilterOption("vietsub", "JAV Vietsub"),
            FilterOption("khong-che", "AV Không che"),
            FilterOption("jav", "JAV HD"),
            FilterOption("vung-trom", "Vụng trộm"),
            FilterOption("hoc-sinh", "Học sinh"),
            FilterOption("loan-luan", "Loạn luân"),
            FilterOption("chau-au", "Âu Mỹ"),
            FilterOption("phim-sex-hay", "Phim hay chọn lọc"),
            FilterOption("nhat-ban", "Nhật Bản"),
            FilterOption("viet-nam", "Việt Nam"),
            FilterOption("trung-quoc", "Trung Quốc"),
            FilterOption("hentai-18", "Hentai 18+")
        )
        else -> listOf(
            FilterOption("", "Tất cả"),
            FilterOption("for-you", "✨ Đề xuất cho bạn"),
            FilterOption("history", "Xem gần đây"),
            FilterOption("watchlist", "Theo dõi"),
            FilterOption("2", "Không che (Uncensored)"),
            FilterOption("3", "Rò rỉ (Uncensored Leak)"),
            FilterOption("1", "Có che (Censored)"),
            FilterOption("4", "Nghiệp dư (Amateur/FC2)"),
            FilterOption("7", "Engsub / Phụ đề"),
            FilterOption("5", "Trung Quốc (Chinese AV)"),
            FilterOption("6", "Hentai 18+")
        )
    }
}

object AvRepository {

    const val IOS_SAFARI_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1"

    const val CHROME_UA = IOS_SAFARI_UA

    private val detailCache = ConcurrentHashMap<String, MovieDetail>()
    private val allDetailsBySlug = ConcurrentHashMap<String, MovieDetail>()
    private val resolvedStreamCache = ConcurrentHashMap<String, Pair<Long, MovieStream>>()
    private val vlxxPathById = ConcurrentHashMap<String, String>()

    @Volatile
    private var activeMissAvDomain: String = "https://missav01.com"

    fun activeMissAvReferer(): String = "${activeMissAvDomain.trimEnd('/')}/"

    @Volatile
    private var activeVlxxDomain: String = "https://vlxx.rich"

    fun activeVlxxReferer(): String = "${activeVlxxDomain.trimEnd('/')}/"

    private val VLXX_DOMAINS = listOf(
        "https://vlxx.rich",
        "https://vlxx.net"
    )

    private fun orderedVlxxDomains(): List<String> {
        val cur = activeVlxxDomain
        return listOf(cur) + VLXX_DOMAINS.filterNot { it.equals(cur, ignoreCase = true) }
    }

    private val VLXX_LIVE_DOMAIN_REGEX = Regex("""<span class="video-link">([a-z0-9.-]+)/\d+</span>""", RegexOption.IGNORE_CASE)

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val FC2_CODE_REGEX = Regex("""FC2-PPV-\d{5,8}""")
    private val STD_JAV_CODE_REGEX = Regex("""\b[A-Z]{2,7}-\d{2,6}\b""")
    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val DFPLAYER_DID_REGEX = Regex("""[?&]did=([^&#]+)""")
    private val DFPLAYER_ID_REGEX = Regex("""[?&]id=([^&#]+)""")
    private val SURRIT_URL_REGEX = Regex("""https?://surrit\.com/[0-9a-fA-F-]{36}/playlist\.m3u8""")
    private val PACKER_EVAL_REGEX = Regex(
        """eval\(function\(p,a,c,k,e,[dr]\)\{.*?\}\(\s*'((?:\\.|[^'])*)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'((?:\\.|[^'])*)'\.split\('\|'\)""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val WORD_BOUNDARY_REGEX = Regex("""\b\w+\b""")
    private val UUID_REGEX = Regex("""[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}""")
    private val PLAYER_CONFIG_REGEX = Regex("""window\.PLAYER_CONFIG\s*=\s*(\{.*?\});""", RegexOption.DOT_MATCHES_ALL)
    private val M3U8_JSON_REGEX = Regex(""""m3u8"\s*:\s*"([^"]+)"""")
    private val GENERIC_M3U8_REGEX = Regex("""https?://[^\s"'\\<>]+\.(?:m3u8|vl)(?:[^\s"'\\<>]*)?""")
    private val VLXX_VIDEO_ID_SLUG_REGEX = Regex("""^vlxx-(\d+)(?:-(.+))?$""")
    private val VLXX_ITEM_BLOCK_REGEX = Regex(
        """<div id="video-(\d+)" class="video-item">(.*?)<div class="video-name">""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val VLXX_LINK_IMG_REGEX = Regex(
        """<a[^>]+href="(/video/([^/]+)/\d+/)"[^>]*>.*?<img[^>]+src="([^"]+)"[^>]*>(?:\s*<div class="ribbon">([^<]*)</div>)?""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val VLXX_TITLE_ATTR_REGEX = Regex("""title="([^"]+)"""")
    private val VLXX_ALT_ATTR_REGEX = Regex("""alt="([^"]+)"""")
    private val VLXX_IFRAME_REGEX = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val U18_IFRAME_REGEX = Regex("""<iframe[^>]+id=["']u18f["'][^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val VLXX_SRC_FILE_REGEX = Regex(""""file"\s*:\s*"([^"]+)"""")
    private val XHUB_HLS_URL_REGEX = Regex("""hls_url\s*:\s*"([^"]+)"""")
    private val XHUB_CDN_STREAM_REGEX = Regex("""cdn_streaming_url\s*:\s*"([^"]+)"""")
    private val XHUB_STORAGE_URL_REGEX = Regex("""storage_url\s*:\s*"([^"]+)"""")
    private val XHUB_FALLBACK_URL_REGEX = Regex("""hls_fallback_url\s*:\s*"([^"]+)"""")
    private val XHUB_IFRAME_REGEX = Regex("""(?:data-src|src)=["'](https?://(?:xhub\.network|embed\.streamxx\.net)/[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val MISSAV_CARD_REGEX = Regex(
        """<div[^>]*class="thumbnail group"[^>]*>(.*?)(?=<div[^>]*class="thumbnail group"|<nav|</main>|</body>)""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val MISSAV_LINK_IMG_REGEX = Regex(
        """<a[^>]+href="(https?://[^/]+/(?:dm\d+/)?(?:vi|en)/([^"/?#]+))"[^>]*>.*?<img[^>]+data-src="([^"]+)"[^>]*alt="([^"]*)"[^>]*>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val MISSAV_LINK_IMG_ALT_ORDER_REGEX = Regex(
        """<a[^>]+href="(https?://[^/]+/(?:dm\d+/)?(?:vi|en)/([^"/?#]+))"[^>]*>.*?<img[^>]+alt="([^"]*)"[^>]*data-src="([^"]+)"[^>]*>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val MISSAV_DURATION_REGEX = Regex("""<span[^>]*bottom-1 right-1[^>]*>\s*([^<\s]+)\s*</span>""", RegexOption.IGNORE_CASE)

    fun invalidateStreamCache(episode: MovieEpisode?) {
        if (episode == null) {
            resolvedStreamCache.clear()
            return
        }
        val suffix = ":${episode.linkM3u8}:${episode.linkEmbed}"
        resolvedStreamCache.keys.removeIf { it.endsWith(suffix) }
    }

    private fun cacheDetail(source: MovieSource, detail: MovieDetail) {
        detailCache["${source.name}:${detail.movie.slug}"] = detail
        allDetailsBySlug[detail.movie.slug.lowercase()] = detail
    }

    fun getCachedDetail(slug: String): MovieDetail? {
        return allDetailsBySlug[slug.lowercase()]
    }

    private suspend fun fetchUrl(
        url: String,
        referer: String? = null,
        timeoutMs: Int = 10_000,
        userAgent: String = IOS_SAFARI_UA
    ): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val uri = URI(url).toURL()
            conn = (uri.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/json, text/html, text/plain, */*")
                setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7")
                if (referer != null) {
                    setRequestProperty("Referer", referer)
                }
            }
            val code = conn.responseCode
            if (code in 200..299) {
                readString(conn.inputStream)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun postFormUrl(
        url: String,
        formBody: String,
        referer: String? = null,
        timeoutMs: Int = 10_000,
        userAgent: String = IOS_SAFARI_UA
    ): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val uri = URI(url).toURL()
            conn = (uri.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                setRequestProperty("Accept", "application/json, text/html, text/plain, */*")
                if (referer != null) {
                    setRequestProperty("Referer", referer)
                }
            }
            conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code in 200..299) {
                readString(conn.inputStream)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun probeStreamReachable(
        url: String,
        referer: String? = null,
        timeoutMs: Int = 5_000,
        userAgent: String = IOS_SAFARI_UA
    ): Boolean = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val uri = URI(url).toURL()
            conn = (uri.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "*/*")
                if (referer != null) {
                    setRequestProperty("Referer", referer)
                }
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun readString(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun normalizeSearchText(input: String): String {
        if (input.isBlank()) return ""
        val nfd = Normalizer.normalize(input.lowercase(), Normalizer.Form.NFD)
        return nfd
            .replace(DIACRITICS_REGEX, "")
            .replace('đ', 'd')
            .replace('[', ' ')
            .replace(']', ' ')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun extractJavCode(query: String): String? {
        val clean = query.uppercase().replace('_', '-')
        val fc2Match = FC2_CODE_REGEX.find(clean)
        if (fc2Match != null) return fc2Match.value
        val stdMatch = STD_JAV_CODE_REGEX.find(clean)
        return stdMatch?.value
    }

    /**
     * Tìm kiếm tức thì trong toàn bộ danh sách phim đã tải về bộ nhớ đệm (kể cả các kệ trên màn hình chính,
     * danh mục, AVDB, XXVN) theo tên phim, mã JAV, tên diễn viên, thể loại hoặc nội dung mô tả.
     */
    private fun searchLocalCache(targetSource: MovieSource, rawQuery: String): List<MovieItem> {
        val qNorm = normalizeSearchText(rawQuery)
        if (qNorm.isBlank()) return emptyList()
        val qCompact = qNorm.replace(" ", "")
        val qTokens = qNorm.split(' ').filter { it.isNotBlank() }
        val codeToken = extractJavCode(rawQuery)?.lowercase()

        val scored = mutableListOf<Pair<Int, MovieItem>>()
        val seenSlugs = HashSet<String>()

        val candidates = (detailCache.values + allDetailsBySlug.values)
        for (detail in candidates) {
            val slugKey = detail.movie.slug.lowercase()
            if (!seenSlugs.add(slugKey)) continue

            val nameNorm = normalizeSearchText(detail.movie.name)
            val originNorm = normalizeSearchText(detail.movie.originName)
            val slugNorm = normalizeSearchText(detail.movie.slug)
            val slugCompact = slugNorm.replace(" ", "")
            val actorsNorm = detail.actor.map { normalizeSearchText(it) }
            val catsNorm = detail.categories.map { normalizeSearchText(it) }
            val contentNorm = normalizeSearchText(detail.content)

            var score = 0
            if (codeToken != null && (detail.movie.slug.lowercase().contains(codeToken) || detail.movie.name.lowercase().contains(codeToken))) {
                score = maxOf(score, 100)
            }
            if (slugCompact == qCompact || slugNorm.contains(qNorm) || slugCompact.contains(qCompact)) {
                score = maxOf(score, 95)
            }
            if (nameNorm.contains(qNorm) || originNorm.contains(qNorm)) {
                score = maxOf(score, 88)
            }
            if (actorsNorm.any { it.contains(qNorm) || qNorm.contains(it) && it.length >= 3 }) {
                score = maxOf(score, 85)
            }
            if (catsNorm.any { it.contains(qNorm) }) {
                score = maxOf(score, 70)
            }
            if (score == 0 && qTokens.size > 1) {
                val combined = "$nameNorm $originNorm $slugNorm ${actorsNorm.joinToString(" ")} ${catsNorm.joinToString(" ")} $contentNorm"
                if (qTokens.all { token -> combined.contains(token) }) {
                    score = 65
                }
            }
            if (score == 0 && contentNorm.contains(qNorm)) {
                score = 50
            }

            if (score > 0) {
                val sourceBonus = if (detail.movie.source == targetSource) 5 else 0
                val adaptedItem = if (detail.movie.source == targetSource) {
                    detail.movie
                } else {
                    detail.movie.copy(source = targetSource).also {
                        detailCache["${targetSource.name}:${it.slug}"] = detail.copy(movie = it)
                    }
                }
                scored.add((score + sourceBonus) to adaptedItem)
            }
        }

        return scored
            .sortedByDescending { it.first }
            .map { it.second }
    }

    // =========================================================================
    // 1. LATEST, CATEGORY, SEARCH, RELATED & RECOMMENDATIONS
    // =========================================================================

    suspend fun getLatest(source: MovieSource, page: Int = 1): List<MovieItem> {
        return filterAv(source = source, category = "", keyword = "", page = page).first
    }

    suspend fun getCategory(source: MovieSource, category: String, page: Int = 1): List<MovieItem> {
        return filterAv(source = source, category = category, keyword = "", page = page).first
    }

    suspend fun filterAv(
        source: MovieSource,
        category: String = "",
        keyword: String = "",
        page: Int = 1
    ): Pair<List<MovieItem>, Int> = coroutineScope {
        if (keyword.isNotBlank()) {
            return@coroutineScope searchAvComprehensive(source, keyword.trim(), page)
        }
        when (source) {
            MovieSource.XXVN -> fetchXxvnList(category = category, keyword = "", page = page)
            MovieSource.MissAV -> fetchMissAvList(category = category, keyword = "", page = page)
            else -> fetchAvdbList(source = MovieSource.AVDB, typeId = category, keyword = "", page = page)
        }
    }

    /**
     * Tìm kiếm đa tầng ổn định cho cả 3 nguồn (AVDB, XXVN, MissAV):
     * 1. Tìm ngay trong bộ nhớ đệm cục bộ (đảm bảo mọi phim đang hiển thị trong danh sách phát đều khớp 100%).
     * 2. Tìm song song theo Mã phim / Tên phim (`wd`), Diễn viên (`actor`), và fallback sang `ac=list` nếu `ac=detail` bị quá tải.
     * 3. Hỗ trợ tìm chéo tiếng Việt / tiếng Anh / Romaji để luôn trả về kết quả chính xác nhất.
     */
    private suspend fun searchAvComprehensive(
        source: MovieSource,
        rawKeyword: String,
        page: Int
    ): Pair<List<MovieItem>, Int> = coroutineScope {
        val localMatches = if (page == 1) searchLocalCache(source, rawKeyword) else emptyList()

        val cleanedKeyword = rawKeyword
            .replace('[', ' ')
            .replace(']', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        val extractedCode = extractJavCode(rawKeyword)

        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<MovieItem>>>()

        // Job 1: Nguồn hiện tại
        jobs.add(async {
            when (source) {
                MovieSource.XXVN -> fetchXxvnList(category = "", keyword = cleanedKeyword, page = page).first
                MovieSource.MissAV -> fetchMissAvList(category = "", keyword = cleanedKeyword, page = page).first
                else -> fetchAvdbList(source = MovieSource.AVDB, typeId = "", keyword = cleanedKeyword, page = page).first
            }
        })

        // Job 2: Nếu người dùng copy cả tên dài kèm mã JAV (VD: "[FC2-PPV-4834713] 12 năm..."), tìm thêm theo riêng mã JAV
        if (extractedCode != null && !extractedCode.equals(cleanedKeyword, ignoreCase = true)) {
            jobs.add(async {
                if (source == MovieSource.MissAV) {
                    fetchMissAvList(category = "", keyword = extractedCode, page = page).first
                } else {
                    fetchAvdbList(source = source, typeId = "", keyword = extractedCode, page = page).first
                }
            })
        }

        // Job 3: Tìm theo tên diễn viên (Actor) trên AVDB OpenAPI (vì tham số `wd` của AVDB không tìm trong cột `actor`)
        if (extractedCode == null && cleanedKeyword.none { it.isDigit() }) {
            jobs.add(async {
                fetchAvdbByActor(source = source, actorName = cleanedKeyword, page = page)
            })
        }

        // Job 4: Tìm bổ sung từ AVDB (nếu đang ở XXVN) hoặc từ XXVN (nếu từ khóa có dấu tiếng Việt)
        if (source == MovieSource.XXVN) {
            jobs.add(async {
                fetchAvdbList(source = MovieSource.XXVN, typeId = "", keyword = cleanedKeyword, page = page).first
            })
        } else if (cleanedKeyword.any { it.code > 127 } || page == 1) {
            jobs.add(async {
                fetchXxvnList(category = "", keyword = cleanedKeyword, page = page).first.map { item ->
                    item.copy(source = source).also { adapted ->
                        allDetailsBySlug[item.slug.lowercase()]?.let { d ->
                            detailCache["${source.name}:${adapted.slug}"] = d.copy(movie = adapted)
                        }
                    }
                }
            })
        }

        val remoteLists = jobs.awaitAll().flatten()

        // Nếu vẫn ít kết quả ở trang 1, kiểm tra lại bộ nhớ đệm sau khi các job mạng đã nạp thêm dữ liệu
        val postFetchLocal = if (page == 1) searchLocalCache(source, rawKeyword) else emptyList()

        val merged = (localMatches + remoteLists + postFetchLocal)
            .distinctBy { it.slug.lowercase() }

        merged to (if (merged.size >= 16) page + 1 else page)
    }

    /**
     * Đề xuất các phim tương tự (Related Movies) chuẩn phong cách hiện đại:
     * Kết hợp phim cùng diễn viên, cùng hãng/nhãn (FC2, SONE, IPZZ...), và cùng thể loại.
     */
    suspend fun getRelatedMovies(detail: MovieDetail): List<MovieItem> = coroutineScope {
        val source = detail.movie.source
        val currentSlug = detail.movie.slug.lowercase()
        val primaryActress = detail.actor.firstOrNull { it.isNotBlank() && !it.equals("Updating", ignoreCase = true) }
        val codePrefix = AvStore.extractCodePrefix(detail.movie.slug, detail.movie.name)

        // 1. Tìm nhanh các phim tương đồng đã có trong cache
        val cachedRelated = allDetailsBySlug.values
            .asSequence()
            .filter { it.movie.slug.lowercase() != currentSlug }
            .mapNotNull { cand ->
                var score = 0
                if (primaryActress != null && cand.actor.any { it.equals(primaryActress, ignoreCase = true) }) {
                    score += 50
                }
                if (codePrefix.isNotBlank() &&
                    AvStore.extractCodePrefix(cand.movie.slug, cand.movie.name).equals(codePrefix, ignoreCase = true)
                ) {
                    score += 35
                }
                val sharedCats = cand.categories.count { c -> detail.categories.any { it.equals(c, ignoreCase = true) } }
                score += sharedCats * 10
                if (score > 0) score to cand.movie else null
            }
            .sortedByDescending { it.first }
            .map { it.second }
            .take(16)
            .toList()

        // 2. Gọi song song API theo Diễn viên và theo Nhãn/Prefix (VD: FC2-PPV, SONE, IPZZ...)
        val actressDef = async {
            if (!primaryActress.isNullOrBlank()) {
                fetchAvdbByActor(source, primaryActress, 1)
            } else emptyList()
        }
        val prefixDef = async {
            if (codePrefix.isNotBlank()) {
                fetchAvdbList(source, typeId = "", keyword = codePrefix, page = 1).first
            } else emptyList()
        }

        val remoteActress = actressDef.await()
        val remotePrefix = prefixDef.await()

        val combined = (remoteActress + remotePrefix + cachedRelated)
            .filter { !it.slug.equals(detail.movie.slug, ignoreCase = true) }
            .distinctBy { it.slug.lowercase() }
            .take(24)

        if (combined.size >= 6) {
            combined
        } else {
            val fallback = getLatest(source, 1)
                .filter { !it.slug.equals(detail.movie.slug, ignoreCase = true) }
            (combined + fallback).distinctBy { it.slug.lowercase() }.take(20)
        }
    }

    fun extractRecentKeywords(
        history: List<MovieWatchProgress>,
        watchlist: List<MovieItem>,
        maxKeywords: Int = 10
    ): List<String> {
        val keywords = LinkedHashSet<String>()
        // 1. Duyệt theo thứ tự xem gần đây nhất trong lịch sử
        for (rec in history) {
            val prefix = AvStore.extractCodePrefix(rec.slug, rec.name)
            if (prefix.isNotBlank() && prefix.length >= 2) {
                keywords.add(prefix)
                if (keywords.size >= maxKeywords) return keywords.toList()
            }
            val detail = allDetailsBySlug[rec.slug.lowercase()]
            if (detail != null) {
                for (actress in detail.actor) {
                    val clean = actress.trim()
                    if (clean.isNotBlank() && !clean.equals("Updating", ignoreCase = true) && clean.length >= 2) {
                        keywords.add(clean)
                        if (keywords.size >= maxKeywords) return keywords.toList()
                    }
                }
                for (cat in detail.categories) {
                    val clean = cat.trim()
                    if (clean.isNotBlank() && clean.length >= 3 && clean != "JAV" && clean != "Single") {
                        keywords.add(clean)
                        if (keywords.size >= maxKeywords) return keywords.toList()
                    }
                }
            } else if (rec.originName.isNotBlank() && !rec.originName.equals(prefix, ignoreCase = true) && rec.originName.length >= 3) {
                keywords.add(rec.originName.trim())
                if (keywords.size >= maxKeywords) return keywords.toList()
            }
        }

        // 2. Nếu chưa đủ 10 từ khóa, bổ sung thêm từ danh sách theo dõi
        for (item in watchlist) {
            val prefix = AvStore.extractCodePrefix(item.slug, item.name)
            if (prefix.isNotBlank()) {
                keywords.add(prefix)
                if (keywords.size >= maxKeywords) return keywords.toList()
            }
            val detail = allDetailsBySlug[item.slug.lowercase()]
            if (detail != null) {
                for (actress in detail.actor) {
                    val clean = actress.trim()
                    if (clean.isNotBlank() && !clean.equals("Updating", ignoreCase = true)) {
                        keywords.add(clean)
                        if (keywords.size >= maxKeywords) return keywords.toList()
                    }
                }
            }
        }
        return keywords.take(maxKeywords).toList()
    }

    /**
     * "✨ Đề xuất cho bạn" (Personalized Recommendations dựa trên các phim xem gần đây nhất, tối đa 10 keyword):
     * Phân tích mã JAV, diễn viên và thể loại từ các phim xem gần nhất để gợi ý các phim tương đồng nhất.
     */
    suspend fun getRecommendationsForYou(
        source: MovieSource,
        history: List<MovieWatchProgress>,
        watchlist: List<MovieItem>,
        preferredActresses: List<String> = emptyList(),
        preferredPrefixes: List<String> = emptyList()
    ): List<MovieItem> = coroutineScope {
        val watchedSlugs = history.map { it.slug.lowercase() }.toSet()
        val recentKeywords = extractRecentKeywords(history, watchlist, maxKeywords = 10)

        val jobs = mutableListOf<kotlinx.coroutines.Deferred<List<MovieItem>>>()

        for (kw in recentKeywords) {
            jobs.add(async {
                val isActress = kw.none { it.isDigit() } && kw.contains(" ")
                if (isActress) {
                    fetchAvdbByActor(source, kw, 1)
                } else {
                    fetchAvdbList(source, typeId = "", keyword = kw, page = 1).first
                }
            })
        }

        // Nếu người dùng mới mở chưa có lịch sử, gợi ý các dòng phim hot nhất theo từng nguồn
        if (jobs.isEmpty()) {
            when (source) {
                MovieSource.MissAV -> {
                    jobs.add(async { fetchMissAvList(category = "today-hot", keyword = "", page = 1).first })
                    jobs.add(async { fetchMissAvList(category = "uncensored-leak", keyword = "", page = 1).first })
                }
                MovieSource.XXVN -> {
                    jobs.add(async { fetchXxvnList(category = "vietsub", keyword = "", page = 1).first })
                    jobs.add(async { fetchXxvnList(category = "phim-sex-hay", keyword = "", page = 1).first })
                }
                else -> {
                    jobs.add(async { fetchAvdbList(source, typeId = "2", keyword = "", page = 1).first })
                    jobs.add(async { fetchAvdbList(source, typeId = "1", keyword = "", page = 1).first })
                }
            }
        }

        val fetchedLists = jobs.awaitAll()
        // Đan xen (interleave) kết quả từ các từ khóa khác nhau để kệ đề xuất đa dạng
        val interleaved = mutableListOf<MovieItem>()
        val maxLen = fetchedLists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in fetchedLists) {
                if (i < list.size) {
                    interleaved.add(list[i])
                }
            }
        }

        // Khớp thêm các phim trong bộ nhớ đệm khớp với 10 keyword gần nhất
        val cachedMatches = allDetailsBySlug.values
            .filter { cand ->
                cand.movie.slug.lowercase() !in watchedSlugs &&
                recentKeywords.any { kw ->
                    cand.movie.name.contains(kw, ignoreCase = true) ||
                    cand.movie.slug.contains(kw, ignoreCase = true) ||
                    cand.actor.any { it.contains(kw, ignoreCase = true) }
                }
            }
            .map { it.movie }

        val unwatched = (interleaved + cachedMatches)
            .filter { it.slug.lowercase() !in watchedSlugs }
            .distinctBy { it.slug.lowercase() }

        if (unwatched.size >= 8) {
            unwatched.take(24)
        } else {
            val extra = getLatest(source, 1).filter { it.slug.lowercase() !in watchedSlugs }
            (unwatched + extra).distinctBy { it.slug.lowercase() }.take(24)
        }
    }

    // =========================================================================
    // 2. AVDB OPENAPI (https://avdbapi.com/api.php/provide/vod)
    // =========================================================================

    private suspend fun fetchAvdbByActor(
        source: MovieSource,
        actorName: String,
        page: Int = 1
    ): List<MovieItem> {
        val enc = URLEncoder.encode(actorName.trim(), "UTF-8")
        val url = "https://avdbapi.com/api.php/provide/vod?ac=detail&pg=$page&actor=$enc"
        val raw = fetchUrl(url, referer = "https://avdbapi.com/") ?: return emptyList()
        return parseAvdbResponse(raw, source).first
    }

    private suspend fun fetchAvdbList(
        source: MovieSource,
        typeId: String = "",
        keyword: String = "",
        page: Int = 1
    ): Pair<List<MovieItem>, Int> {
        val url = buildString {
            append("https://avdbapi.com/api.php/provide/vod?ac=detail&pg=$page")
            if (typeId.isNotBlank() && typeId.all { it.isDigit() }) {
                append("&t=$typeId")
            }
            if (keyword.isNotBlank()) {
                val enc = URLEncoder.encode(keyword.trim(), "UTF-8")
                append("&wd=$enc")
            }
        }
        val raw = fetchUrl(url, referer = "https://avdbapi.com/")
        if (!raw.isNullOrBlank()) {
            val parsed = parseAvdbResponse(raw, source)
            if (parsed.first.isNotEmpty()) return parsed
        }

        // Fallback nhẹ qua ac=list -> ac=detail&ids=... nếu truy vấn ac=detail&wd=... bị Cloudflare 521 timeout
        if (keyword.isNotBlank()) {
            val enc = URLEncoder.encode(keyword.trim(), "UTF-8")
            val listUrl = "https://avdbapi.com/api.php/provide/vod?ac=list&pg=$page&wd=$enc"
            val listRaw = fetchUrl(listUrl, referer = "https://avdbapi.com/")
            if (!listRaw.isNullOrBlank()) {
                try {
                    val root = JSONObject(listRaw)
                    val arr = root.optJSONArray("list")
                    if (arr != null && arr.length() > 0) {
                        val ids = mutableListOf<String>()
                        for (i in 0 until minOf(arr.length(), 20)) {
                            val id = arr.optJSONObject(i)?.optString("id", "").orEmpty()
                            if (id.isNotBlank()) ids.add(id)
                        }
                        if (ids.isNotEmpty()) {
                            val detailByIdsUrl = "https://avdbapi.com/api.php/provide/vod?ac=detail&ids=${ids.joinToString(",")}"
                            val detailRaw = fetchUrl(detailByIdsUrl, referer = "https://avdbapi.com/")
                            if (!detailRaw.isNullOrBlank()) {
                                return parseAvdbResponse(detailRaw, source)
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        return emptyList<MovieItem>() to 1
    }

    private fun parseAvdbResponse(jsonStr: String, source: MovieSource): Pair<List<MovieItem>, Int> {
        return try {
            val root = JSONObject(jsonStr)
            val totalPages = root.optInt("pagecount", 1).coerceAtLeast(1)
            val arr = root.optJSONArray("list") ?: return emptyList<MovieItem>() to 1
            val items = mutableListOf<MovieItem>()

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val detail = parseAvdbDetailObject(obj, source) ?: continue
                cacheDetail(source, detail)
                items.add(detail.movie)
            }
            items to totalPages
        } catch (_: Exception) {
            emptyList<MovieItem>() to 1
        }
    }

    private fun parseAvdbDetailObject(obj: JSONObject, source: MovieSource): MovieDetail? {
        val slug = obj.optString("slug").takeIf { it.isNotBlank() } ?: return null
        val rawName = decodeHtmlEntities(obj.optString("name", slug))
        val movieCode = obj.optString("movie_code", "").trim().ifBlank { slug.uppercase() }
        val poster = obj.optString("poster_url", "").ifBlank { obj.optString("thumb_url", "") }
        val typeName = obj.optString("type_name", "JAV")
        val time = obj.optString("time", "").trim()
        val year = obj.optString("year", "").trim()
        val quality = obj.optString("quality", "HD").ifBlank { "HD" }

        val displayTitle = if (rawName.startsWith(movieCode, ignoreCase = true) ||
            rawName.startsWith("[$movieCode]", ignoreCase = true)
        ) {
            rawName
        } else {
            "$movieCode $rawName"
        }

        val actors = mutableListOf<String>()
        val actorArr = obj.optJSONArray("actor")
        if (actorArr != null) {
            for (i in 0 until actorArr.length()) {
                val a = decodeHtmlEntities(actorArr.optString(i, "")).trim()
                if (a.isNotBlank() && !a.equals("Updating", ignoreCase = true)) actors.add(a)
            }
        }

        val categories = mutableListOf<String>()
        if (typeName.isNotBlank()) categories.add(typeName)
        val catArr = obj.optJSONArray("category")
        if (catArr != null) {
            for (i in 0 until catArr.length()) {
                val c = decodeHtmlEntities(catArr.optString(i, "")).trim()
                if (c.isNotBlank() && c !in categories) categories.add(c)
            }
        }

        val countries = mutableListOf<String>()
        val countryArr = obj.optJSONArray("country")
        if (countryArr != null) {
            for (i in 0 until countryArr.length()) {
                val c = decodeHtmlEntities(countryArr.optString(i, "")).trim()
                if (c.isNotBlank()) countries.add(c)
            }
        }

        val servers = mutableListOf<MovieServer>()
        val epObj = obj.optJSONObject("episodes")
        if (epObj != null) {
            val sName = epObj.optString("server_name", "VIP #1")
            val sData = epObj.optJSONObject("server_data")
            val eps = mutableListOf<MovieEpisode>()
            if (sData != null) {
                val keys = sData.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val eItem = sData.optJSONObject(key) ?: continue
                    val linkEmbed = eItem.optString("link_embed", "")
                    val linkM3u8 = eItem.optString("link_m3u8", "")
                    if (linkEmbed.isNotBlank() || linkM3u8.isNotBlank()) {
                        eps.add(
                            MovieEpisode(
                                name = key.ifBlank { "Full" },
                                slug = eItem.optString("slug", "full"),
                                linkM3u8 = linkM3u8,
                                linkEmbed = linkEmbed
                            )
                        )
                    }
                }
            }
            if (eps.isNotEmpty()) {
                servers.add(MovieServer(sName, eps))
            }
        }

        val item = MovieItem(
            name = displayTitle,
            originName = actors.firstOrNull() ?: movieCode,
            slug = slug,
            thumbUrl = poster, // Trong AVDB poster_url là ảnh ngang 16:9 cực nét
            posterUrl = poster,
            year = year,
            quality = quality,
            lang = typeName,
            type = "single",
            episodeCurrent = time.ifBlank { movieCode },
            rating = movieCode,
            source = source
        )

        val desc = decodeHtmlEntities(obj.optString("description", ""))
            .replace(Regex("<[^>]*>"), "")
            .trim()
            .ifBlank { displayTitle }

        return MovieDetail(
            movie = item,
            content = desc,
            time = time,
            episodeTotal = "Full",
            director = emptyList(),
            actor = actors,
            categories = categories,
            countries = countries.ifEmpty { listOf("Nhật Bản") },
            servers = servers
        )
    }

    // =========================================================================
    // 3. XXVN SOURCE (VLXX.NET + XXVN.XYZ)
    // =========================================================================

    private val XXVN_XYZ_CAT_IDS = mapOf(
        "nhat-ban" to 3286,
        "viet-nam" to 1732,
        "trung-quoc" to 725,
        "hentai-18" to 813,
        "amateur" to 746,
        "au-my" to 767,
        "viet-sub" to 833,
        "khong-che" to 772
    )

    private fun slugifyForVlxxSearch(input: String): String {
        val nfd = Normalizer.normalize(input.lowercase(), Normalizer.Form.NFD)
        return nfd
            .replace(DIACRITICS_REGEX, "")
            .replace('đ', 'd')
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
    }

    private suspend fun fetchXxvnList(
        category: String = "",
        keyword: String = "",
        page: Int = 1
    ): Pair<List<MovieItem>, Int> = coroutineScope {
        if (keyword.isNotBlank()) {
            val vlxxJob = async { fetchVlxxList(category = "", keyword = keyword, page = page) }
            val xyzJob = async { fetchXxvnXyzList(category = "", keyword = keyword, page = page) }
            val vlxxItems = vlxxJob.await().first
            val xyzItems = xyzJob.await().first
            val combined = (vlxxItems + xyzItems).distinctBy { it.slug.lowercase() }
            return@coroutineScope combined to (if (combined.size >= 16) page + 1 else page)
        }

        if (category in listOf("nhat-ban", "viet-nam", "trung-quoc", "hentai-18", "amateur")) {
            val xyzRes = fetchXxvnXyzList(category = category, keyword = "", page = page)
            if (xyzRes.first.isNotEmpty()) return@coroutineScope xyzRes
        }

        val vlxxRes = fetchVlxxList(category = category, keyword = "", page = page)
        if (vlxxRes.first.isNotEmpty()) return@coroutineScope vlxxRes

        val fallbackCat = if (category.isBlank() || category == "vietsub") "viet-sub" else category
        fetchXxvnXyzList(category = fallbackCat, keyword = "", page = page)
    }

    private suspend fun fetchVlxxList(
        category: String = "",
        keyword: String = "",
        page: Int = 1
    ): Pair<List<MovieItem>, Int> {
        val relPath = when {
            keyword.isNotBlank() -> {
                val kwSlug = slugifyForVlxxSearch(keyword)
                if (kwSlug.isBlank()) return emptyList<MovieItem>() to 1
                "/search/$kwSlug/$page/"
            }
            category.isNotBlank() -> {
                val cleanCat = category.trim('/')
                if (page <= 1) "/$cleanCat/" else "/$cleanCat/$page/"
            }
            else -> {
                if (page <= 1) "/" else "/new/$page/"
            }
        }

        for (domain in orderedVlxxDomains()) {
            val html = fetchUrl("$domain$relPath", referer = "$domain/") ?: continue
            val items = parseVlxxListHtml(html)
            if (items.isNotEmpty()) {
                activeVlxxDomain = domain
                return items to (if (items.size >= 20) page + 1 else page)
            }
        }
        return emptyList<MovieItem>() to 1
    }

    private fun parseVlxxListHtml(html: String): List<MovieItem> {
        val list = mutableListOf<MovieItem>()
        val seen = HashSet<String>()
        for (blockMatch in VLXX_ITEM_BLOCK_REGEX.findAll(html)) {
            val id = blockMatch.groupValues[1].trim()
            val body = blockMatch.groupValues[2]
            val linkMatch = VLXX_LINK_IMG_REGEX.find(body) ?: continue
            val relPath = linkMatch.groupValues[1].trim()
            val urlSlug = linkMatch.groupValues[2].trim()
            val img = linkMatch.groupValues[3].trim()
            val ribbon = decodeHtmlEntities(linkMatch.groupValues[4].trim()).ifBlank { "Vietsub" }
            val rawTitle = VLXX_TITLE_ATTR_REGEX.find(body)?.groupValues?.get(1)
                ?: VLXX_ALT_ATTR_REGEX.find(body)?.groupValues?.get(1)
                ?: urlSlug.replace('-', ' ')
            val title = decodeHtmlEntities(rawTitle.trim())
            if (id.isBlank() || title.isBlank()) continue

            vlxxPathById[id] = relPath
            val fullSlug = "vlxx-$id-$urlSlug"
            if (!seen.add(fullSlug.lowercase())) continue
            val item = MovieItem(
                name = title,
                originName = ribbon,
                slug = fullSlug,
                thumbUrl = img,
                posterUrl = img,
                year = "2026",
                quality = "HD",
                lang = ribbon,
                type = "single",
                episodeCurrent = ribbon,
                rating = "",
                source = MovieSource.XXVN
            )
            list.add(item)
        }
        return list
    }

    private suspend fun fetchVlxxDetail(slug: String): MovieDetail? {
        val m = VLXX_VIDEO_ID_SLUG_REGEX.find(slug) ?: return null
        val id = m.groupValues[1]
        val urlSlug = m.groupValues[2].ifBlank { "" }
        val relPath = vlxxPathById[id] ?: if (urlSlug.isNotBlank()) "/video/$urlSlug/$id/" else return null

        var html: String? = null
        var usedDomain = activeVlxxDomain
        for (domain in orderedVlxxDomains()) {
            val fetched = fetchUrl("$domain$relPath", referer = "$domain/")
            if (!fetched.isNullOrBlank()) {
                html = fetched
                usedDomain = domain
                break
            }
        }
        html ?: return null

        val liveHost = VLXX_LIVE_DOMAIN_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (liveHost.isNotBlank() && "." in liveHost) {
            activeVlxxDomain = "https://$liveHost"
        } else {
            activeVlxxDomain = usedDomain
        }

        val rawTitle = Regex("""<meta property="og:title" content="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?: Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
            ?: urlSlug.replace('-', ' ')
        val title = decodeHtmlEntities(rawTitle)
            .replace(Regex("""\s*-\s*VLXX\.COM.*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val thumb = Regex("""<meta property="og:image" content="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?: "${activeVlxxDomain}/img/$id.jpg"
        val code = Regex("""<span class="video-code">([^<]+)</span>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.trim().orEmpty()
        val descHtml = Regex("""<div class="video-description">(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.get(1).orEmpty()
        val desc = decodeHtmlEntities(descHtml.replace("<br />", "\n").replace("<br>", "\n").replace(HTML_TAG_REGEX, ""))
            .trim()
            .ifBlank { title }

        val categories = mutableListOf<String>()
        val catSection = Regex("""<div class="category-tag">(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.get(1).orEmpty()
        for (catMatch in Regex("""<a[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE).findAll(catSection)) {
            val c = decodeHtmlEntities(catMatch.groupValues[1]).trim()
            if (c.isNotBlank() && c !in categories) categories.add(c)
        }
        if (categories.isEmpty()) categories.add("JAV Vietsub")

        val servers = mutableListOf(
            MovieServer(
                serverName = "VLXX #1",
                episodes = listOf(
                    MovieEpisode(
                        name = "Full HD",
                        slug = "s1",
                        linkEmbed = "vlxx://$id/1"
                    )
                )
            )
        )
        if ("server(2," in html || "id=\"server2\"" in html) {
            servers.add(
                MovieServer(
                    serverName = "VLXX #2",
                    episodes = listOf(
                        MovieEpisode(
                            name = "Full HD",
                            slug = "s2",
                            linkEmbed = "vlxx://$id/2"
                        )
                    )
                )
            )
        }

        val displayTitle = if (code.isNotBlank() && !title.contains(code, ignoreCase = true)) {
            "$code $title"
        } else {
            title
        }

        val item = MovieItem(
            name = displayTitle,
            originName = code.ifBlank { "Vietsub" },
            slug = slug,
            thumbUrl = thumb,
            posterUrl = thumb,
            year = "2026",
            quality = "HD",
            lang = "Vietsub",
            type = "single",
            episodeCurrent = code.ifBlank { "Vietsub" },
            rating = code,
            source = MovieSource.XXVN
        )

        return MovieDetail(
            movie = item,
            content = desc,
            time = "HD",
            episodeTotal = "Full",
            director = emptyList(),
            actor = emptyList(),
            categories = categories,
            countries = listOf("Nhật Bản"),
            servers = servers
        ).also { cacheDetail(MovieSource.XXVN, it) }
    }

    private suspend fun fetchXxvnXyzList(
        category: String = "",
        keyword: String = "",
        page: Int = 1
    ): Pair<List<MovieItem>, Int> {
        val url = buildString {
            append("https://xxvn.xyz/wp-json/wp/v2/posts?_embed&per_page=18&page=$page")
            if (keyword.isNotBlank()) {
                append("&search=").append(URLEncoder.encode(keyword.trim(), "UTF-8"))
            } else if (category.isNotBlank()) {
                val catId = XXVN_XYZ_CAT_IDS[category]
                if (catId != null) append("&categories=$catId")
            }
        }
        val raw = fetchUrl(url, referer = "https://xxvn.xyz/") ?: return emptyList<MovieItem>() to 1
        return try {
            val arr = org.json.JSONArray(raw)
            val items = mutableListOf<MovieItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val realSlug = obj.optString("slug").takeIf { it.isNotBlank() } ?: continue
                val title = decodeHtmlEntities(obj.optJSONObject("title")?.optString("rendered", realSlug).orEmpty())
                    .replace(HTML_TAG_REGEX, "")
                    .trim()
                if (title.isBlank()) continue
                val thumb = obj.optJSONObject("_embedded")
                    ?.optJSONArray("wp:featuredmedia")
                    ?.optJSONObject(0)
                    ?.optString("source_url", "")
                    .orEmpty()
                val code = extractJavCode(title).orEmpty()
                val isVietsub = category == "viet-sub" || category == "vietsub" ||
                    title.contains("vietsub", ignoreCase = true) || code.isNotBlank()
                val langLabel = if (isVietsub) "Vietsub" else "HD"

                val item = MovieItem(
                    name = title,
                    originName = code.ifBlank { langLabel },
                    slug = "xxvnxyz-$realSlug",
                    thumbUrl = thumb,
                    posterUrl = thumb,
                    year = "2026",
                    quality = "HD",
                    lang = langLabel,
                    type = "single",
                    episodeCurrent = code.ifBlank { langLabel },
                    rating = code,
                    source = MovieSource.XXVN
                )
                items.add(item)
            }
            items to (if (items.size >= 18) page + 1 else page)
        } catch (_: Exception) {
            emptyList<MovieItem>() to 1
        }
    }

    private suspend fun fetchXxvnXyzDetail(slug: String): MovieDetail? {
        val realSlug = slug.removePrefix("xxvnxyz-")
        val html = fetchUrl("https://xxvn.xyz/$realSlug/", referer = "https://xxvn.xyz/") ?: return null

        val rawTitle = Regex("""<meta property="og:title" content="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?: Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
            ?: realSlug.replace('-', ' ')
        val title = decodeHtmlEntities(rawTitle).trim()
        val thumb = Regex("""<meta property="og:image" content="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1).orEmpty()
        val desc = decodeHtmlEntities(
            Regex("""<meta property="og:description" content="([^"]+)"""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1) ?: title
        ).trim()

        val embedUrls = XHUB_IFRAME_REGEX.findAll(html)
            .map { it.groupValues[1].trim() }
            .distinct()
            .toList()
        if (embedUrls.isEmpty()) return null

        val servers = embedUrls.mapIndexed { idx, emb ->
            MovieServer(
                serverName = "XXVN #${idx + 1}",
                episodes = listOf(
                    MovieEpisode(
                        name = "Full HD",
                        slug = "s${idx + 1}",
                        linkEmbed = emb
                    )
                )
            )
        }
        val code = extractJavCode(title).orEmpty()
        val item = MovieItem(
            name = title,
            originName = code.ifBlank { "XXVN" },
            slug = slug,
            thumbUrl = thumb,
            posterUrl = thumb,
            year = "2026",
            quality = "HD",
            lang = if (code.isNotBlank()) "Vietsub" else "HD",
            type = "single",
            episodeCurrent = code.ifBlank { "HD" },
            rating = code,
            source = MovieSource.XXVN
        )

        return MovieDetail(
            movie = item,
            content = desc,
            time = "HD",
            episodeTotal = "Full",
            director = emptyList(),
            actor = emptyList(),
            categories = listOf("XXVN"),
            countries = listOf("Châu Á"),
            servers = servers
        ).also { cacheDetail(MovieSource.XXVN, it) }
    }

    // =========================================================================
    // 4. MISSAV SCRAPER + DEAN EDWARDS UNPACKER + SMART FALLBACK
    // =========================================================================

    private val MISSAV_DOMAINS = listOf(
        "https://missav01.com",
        "https://thisav2.com",
        "https://missav888.com",
        "https://123av.org",
        "https://missav789.com",
        "https://kizzew.com"
    )

    private fun orderedMissAvDomains(): List<String> {
        val cur = activeMissAvDomain
        return listOf(cur) + MISSAV_DOMAINS.filterNot { it.equals(cur, ignoreCase = true) }
    }

    private suspend fun fetchMissAvList(
        category: String = "",
        keyword: String = "",
        page: Int = 1
    ): Pair<List<MovieItem>, Int> {
        val path = when {
            keyword.isNotBlank() -> {
                val enc = URLEncoder.encode(keyword.trim(), "UTF-8")
                "/vi/search/$enc?page=$page"
            }
            category.isBlank() || category == "new" -> "/vi/new?page=$page"
            else -> "/vi/$category?page=$page"
        }

        for (domain in orderedMissAvDomains()) {
            val html = fetchUrl("$domain$path", referer = "$domain/vi", timeoutMs = 5_000)
            if (!html.isNullOrBlank() && ("thumbnail group" in html || "d.surrit.com" in html)) {
                val parsed = parseMissAvHtmlList(html)
                if (parsed.isNotEmpty()) {
                    activeMissAvDomain = domain
                    return parsed to 50
                }
            }
        }

        val mappedTypeId = when (category) {
            "uncensored-leak" -> "3"
            "uncensored" -> "2"
            "censored" -> "1"
            "siro", "fc2" -> "4"
            "english-subtitle" -> "7"
            "chinese-subtitle" -> "7"
            "madou", "chinese-av" -> "5"
            "hentai" -> "6"
            else -> ""
        }
        return fetchAvdbList(
            source = MovieSource.MissAV,
            typeId = mappedTypeId,
            keyword = keyword,
            page = page
        )
    }

    private fun parseMissAvHtmlList(html: String): List<MovieItem> {
        val list = mutableListOf<MovieItem>()
        val seen = HashSet<String>()
        for (cardMatch in MISSAV_CARD_REGEX.findAll(html)) {
            val block = cardMatch.groupValues[1]
            val match1 = MISSAV_LINK_IMG_REGEX.find(block)
            val slug: String
            val img: String
            val rawTitle: String
            if (match1 != null) {
                slug = match1.groupValues[2].trim()
                img = match1.groupValues[3].trim()
                rawTitle = match1.groupValues[4].trim()
            } else {
                val match2 = MISSAV_LINK_IMG_ALT_ORDER_REGEX.find(block) ?: continue
                slug = match2.groupValues[2].trim()
                rawTitle = match2.groupValues[3].trim()
                img = match2.groupValues[4].trim()
            }
            if (slug.isBlank() || !seen.add(slug.lowercase())) continue

            val title = decodeHtmlEntities(rawTitle).ifBlank { slug.uppercase() }
            val dur = MISSAV_DURATION_REGEX.find(block)?.groupValues?.get(1).orEmpty()
            val code = extractJavCode(slug)?.ifBlank { null }
                ?: extractJavCode(title)
                ?: slug.uppercase()

            val fullTitle = if (title.startsWith(code, ignoreCase = true) ||
                title.startsWith("[$code]", ignoreCase = true)
            ) {
                title
            } else {
                "$code $title"
            }

            list.add(
                MovieItem(
                    name = fullTitle,
                    originName = code,
                    slug = slug,
                    thumbUrl = img,
                    posterUrl = img,
                    year = "2026",
                    quality = "FHD",
                    lang = if ("uncensored" in slug.lowercase() || "fc2" in slug.lowercase()) "Không kiểm duyệt" else "MissAV",
                    type = "single",
                    episodeCurrent = dur.ifBlank { code },
                    rating = code,
                    source = MovieSource.MissAV
                )
            )
        }
        return list
    }

    /**
     * Giải nén thuật toán Dean Edwards Packer: eval(function(p,a,c,k,e,d){...}('payload', radix, count, 'keywords'.split('|')))
     * để trích xuất trực tiếp link HLS https://surrit.com/{uuid}/playlist.m3u8 từ trang web nhúng.
     */
    fun unpackDeanEdwards(html: String): String? {
        val directSurrit = SURRIT_URL_REGEX.find(html)
        if (directSurrit != null) return directSurrit.value

        for (m in PACKER_EVAL_REGEX.findAll(html)) {
            val payload = m.groupValues[1]
            val radix = m.groupValues[2].toIntOrNull() ?: 36
            val symtab = m.groupValues[4].split('|')

            val unpacked = WORD_BOUNDARY_REGEX.replace(payload) { wordMatch ->
                val word = wordMatch.value
                val idx = word.toIntOrNull(radix)
                if (idx != null && idx in symtab.indices && symtab[idx].isNotEmpty()) {
                    symtab[idx]
                } else {
                    word
                }
            }
            val surritMatch = SURRIT_URL_REGEX.find(unpacked.replace("\\/", "/"))
            if (surritMatch != null) return surritMatch.value

            val uuidMatch = UUID_REGEX.find(unpacked)
            if (uuidMatch != null) {
                return "https://surrit.com/${uuidMatch.value}/playlist.m3u8"
            }
        }
        return null
    }

    // =========================================================================
    // 5. DETAIL FETCHING
    // =========================================================================

    suspend fun getDetail(source: MovieSource, slug: String): MovieDetail? {
        detailCache["${source.name}:$slug"]?.let { return it }
        if (source != MovieSource.MissAV && source != MovieSource.XXVN) {
            allDetailsBySlug[slug.lowercase()]?.let { cached ->
                val adapted = cached.copy(movie = cached.movie.copy(source = source))
                detailCache["${source.name}:$slug"] = adapted
                return adapted
            }
        }

        if (slug.startsWith("vlxx-")) {
            return fetchVlxxDetail(slug)?.let { d ->
                if (d.movie.source == source) d else d.copy(movie = d.movie.copy(source = source))
            }
        }
        if (slug.startsWith("xxvnxyz-")) {
            return fetchXxvnXyzDetail(slug)?.let { d ->
                if (d.movie.source == source) d else d.copy(movie = d.movie.copy(source = source))
            }
        }

        return when (source) {
            MovieSource.XXVN -> fetchAvdbDetailBySlug(source, slug)
            MovieSource.MissAV -> {
                for (domain in orderedMissAvDomains()) {
                    val html = fetchUrl("$domain/vi/$slug", referer = "$domain/vi", timeoutMs = 5_000)
                    if (!html.isNullOrBlank()) {
                        val m3u8 = unpackDeanEdwards(html)
                        if (!m3u8.isNullOrBlank()) {
                            activeMissAvDomain = domain
                            val titleMatch = Regex("""<meta property="og:title" content="([^"]+)"""").find(html)
                            val imgMatch = Regex("""<meta property="og:image" content="([^"]+)"""").find(html)
                            val descMatch = Regex("""<meta property="og:description" content="([^"]+)"""").find(html)
                            val title = decodeHtmlEntities(titleMatch?.groupValues?.get(1) ?: slug.uppercase()).trim()
                            val img = imgMatch?.groupValues?.get(1).orEmpty()
                            val desc = decodeHtmlEntities(descMatch?.groupValues?.get(1) ?: title).trim()

                            val actors = Regex("""/actresses/[^"]+"[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE)
                                .findAll(html)
                                .map { decodeHtmlEntities(it.groupValues[1]).trim() }
                                .filter { it.isNotBlank() && !it.equals("ranking", true) && !it.contains("Diễn viên", true) && !it.contains("xếp hạng", true) }
                                .distinct()
                                .take(8)
                                .toList()

                            val categories = Regex("""/genres/[^"]+" class="text-nord13[^"]*">([^<]+)</a>""", RegexOption.IGNORE_CASE)
                                .findAll(html)
                                .map { decodeHtmlEntities(it.groupValues[1]).trim() }
                                .filter { it.isNotBlank() }
                                .distinct()
                                .take(12)
                                .toList()

                            val code = extractJavCode(slug) ?: extractJavCode(title) ?: slug.uppercase()
                            val item = MovieItem(
                                name = title,
                                originName = actors.firstOrNull() ?: code,
                                slug = slug,
                                thumbUrl = img,
                                posterUrl = img,
                                year = "2026",
                                quality = "FHD",
                                lang = if ("uncensored" in slug.lowercase() || "fc2" in slug.lowercase()) "Không kiểm duyệt" else "MissAV",
                                episodeCurrent = code,
                                rating = code,
                                source = MovieSource.MissAV
                            )
                            val detail = MovieDetail(
                                movie = item,
                                content = desc,
                                time = "FHD",
                                episodeTotal = "Full",
                                actor = actors,
                                categories = categories.ifEmpty { listOf("MissAV") },
                                countries = listOf("Nhật Bản"),
                                servers = listOf(
                                    MovieServer(
                                        serverName = "MissAV Surrit CDN",
                                        episodes = listOf(
                                            MovieEpisode(
                                                name = "Full HD",
                                                slug = "full",
                                                linkM3u8 = m3u8,
                                                linkEmbed = "$domain/vi/$slug"
                                            )
                                        )
                                    )
                                )
                            )
                            cacheDetail(source, detail)
                            return detail
                        }
                    }
                }
                fetchAvdbDetailBySlug(source, slug)
            }
            else -> fetchAvdbDetailBySlug(source, slug)
        }
    }

    private suspend fun fetchAvdbDetailBySlug(source: MovieSource, slug: String): MovieDetail? {
        val queries = listOf(slug, slug.replace('-', ' ')).distinct()
        for (q in queries) {
            val enc = URLEncoder.encode(q, "UTF-8")
            val url = "https://avdbapi.com/api.php/provide/vod?ac=detail&wd=$enc"
            val raw = fetchUrl(url, referer = "https://avdbapi.com/") ?: continue
            try {
                val root = JSONObject(raw)
                val arr = root.optJSONArray("list") ?: continue
                var firstDetail: MovieDetail? = null
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val detail = parseAvdbDetailObject(obj, source) ?: continue
                    cacheDetail(source, detail)
                    if (firstDetail == null) firstDetail = detail
                    if (detail.movie.slug.equals(slug, ignoreCase = true)) {
                        return detail
                    }
                }
                if (firstDetail != null) return firstDetail
            } catch (_: Exception) {}
        }
        return null
    }

    // =========================================================================
    // 6. STREAM RESOLUTION FOR AV SOURCES
    // =========================================================================

    private fun extractM3u8FromUpload18Html(html: String): String {
        val cfgMatch = PLAYER_CONFIG_REGEX.find(html)
        if (cfgMatch != null) {
            try {
                val cfg = JSONObject(cfgMatch.groupValues[1])
                val m3u8 = cfg.optString("m3u8", "")
                    .replace("\\/", "/")
                    .replace("\\u0026", "&")
                    .trim()
                if (m3u8.isNotBlank()) return m3u8
            } catch (_: Exception) {}
        }
        val regexFallback = M3U8_JSON_REGEX.find(html)
        if (regexFallback != null) {
            return regexFallback.groupValues[1]
                .replace("\\/", "/")
                .replace("\\u0026", "&")
                .trim()
        }
        return ""
    }

    private fun extractXhubStreamUrl(html: String): String {
        fun clean(raw: String?): String = raw.orEmpty()
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .trim()

        val hls = clean(XHUB_HLS_URL_REGEX.find(html)?.groupValues?.get(1))
        if (hls.isNotBlank()) return hls

        val cdnStream = clean(XHUB_CDN_STREAM_REGEX.find(html)?.groupValues?.get(1))
        if (cdnStream.isNotBlank()) return cdnStream

        val storage = clean(XHUB_STORAGE_URL_REGEX.find(html)?.groupValues?.get(1))
        if (storage.isNotBlank()) return storage

        return clean(XHUB_FALLBACK_URL_REGEX.find(html)?.groupValues?.get(1))
    }

    private fun extractHostOrigin(url: String, defaultOrigin: String): String {
        return try {
            val u = URI(url)
            "${u.scheme}://${u.host}/"
        } catch (_: Exception) {
            defaultOrigin
        }
    }

    suspend fun resolveAvStream(
        source: MovieSource,
        movieTitle: String,
        server: MovieServer,
        episode: MovieEpisode
    ): MovieStream = withContext(Dispatchers.IO) {
        val cacheKey = "${source.name}:${episode.linkM3u8}:${episode.linkEmbed}"
        val now = System.currentTimeMillis()
        resolvedStreamCache[cacheKey]?.let { (ts, cached) ->
            if (now - ts < 5 * 60 * 1000L && cached.streamUrl.isNotBlank()) {
                return@withContext cached
            }
        }

        val embed = episode.linkEmbed.trim()

        // 1. VLXX AJAX -> play.vlstream.net -> .vl HLS
        if (embed.startsWith("vlxx://")) {
            val parts = embed.removePrefix("vlxx://").split("/")
            val vid = parts.getOrNull(0).orEmpty()
            val srv = parts.getOrNull(1) ?: "1"
            if (vid.isNotBlank()) {
                for (domain in orderedVlxxDomains()) {
                    val ajaxJson = postFormUrl(
                        url = "$domain/ajax.php",
                        formBody = "vlxx_server=1&id=$vid&server=$srv",
                        referer = "$domain/"
                    ) ?: postFormUrl(
                        url = "$domain/ajax.php",
                        formBody = "vlxx_server=2&id=$vid&server=$srv",
                        referer = "$domain/"
                    )
                    if (ajaxJson.isNullOrBlank()) continue
                    try {
                        val playerHtml = JSONObject(ajaxJson).optString("player", "").replace("\\/", "/")
                        val iframeUrl = VLXX_IFRAME_REGEX.find(playerHtml)?.groupValues?.get(1)?.trim().orEmpty()
                        if (iframeUrl.isNotBlank()) {
                            val embedHtml = fetchUrl(iframeUrl, referer = "$domain/")
                            if (!embedHtml.isNullOrBlank()) {
                                val rawFile = VLXX_SRC_FILE_REGEX.find(embedHtml)?.groupValues?.get(1)
                                    ?: GENERIC_M3U8_REGEX.find(embedHtml.replace("\\/", "/"))?.value
                                val fileUrl = rawFile
                                    ?.replace("\\/", "/")
                                    ?.replace("\\u0026", "&")
                                    ?.trim()
                                    .orEmpty()
                                if (fileUrl.isNotBlank()) {
                                    activeVlxxDomain = domain
                                    val stream = MovieStream(
                                        streamUrl = fileUrl,
                                        referer = extractHostOrigin(iframeUrl, "https://play.vlstream.net/"),
                                        movieTitle = movieTitle,
                                        episodeName = episode.name,
                                        serverName = server.serverName,
                                        source = source
                                    )
                                    resolvedStreamCache[cacheKey] = now to stream
                                    return@withContext stream
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        }

        // 2. XXVN.XYZ xhub.network / streamxx.net embed
        if ("xhub.network" in embed || "streamxx.net" in embed) {
            val embedHtml = fetchUrl(embed, referer = "https://xxvn.xyz/")
            if (!embedHtml.isNullOrBlank()) {
                val streamUrl = extractXhubStreamUrl(embedHtml)
                if (streamUrl.isNotBlank()) {
                    val stream = MovieStream(
                        streamUrl = streamUrl,
                        referer = extractHostOrigin(embed, "https://xhub.network/"),
                        movieTitle = movieTitle,
                        episodeName = episode.name,
                        serverName = server.serverName,
                        source = source
                    )
                    resolvedStreamCache[cacheKey] = now to stream
                    return@withContext stream
                }
            }
        }

        // 3. Direct .m3u8 / surrit.com / helvid.com
        if (episode.linkM3u8.isNotBlank() && (".m3u8" in episode.linkM3u8 || "helvid.com" in episode.linkM3u8 || "surrit.com" in episode.linkM3u8)) {
            val normalizedM3u8 = episode.linkM3u8
            val ref = when {
                "surrit.com" in normalizedM3u8 -> activeMissAvReferer()
                "helvid.com" in normalizedM3u8 -> "https://playrandom.click/"
                else -> "https://avdbapi.com/"
            }
            val reachable = if ("surrit.com" in normalizedM3u8) {
                probeStreamReachable(normalizedM3u8, referer = ref)
            } else true

            if (reachable) {
                val stream = MovieStream(
                    streamUrl = normalizedM3u8,
                    referer = ref,
                    movieTitle = movieTitle,
                    episodeName = episode.name,
                    serverName = server.serverName,
                    source = source
                )
                resolvedStreamCache[cacheKey] = now to stream
                return@withContext stream
            } else if (source == MovieSource.MissAV) {
                // Surrit bucket returned 403 UserDisable -> fallback transparently to AVDB if available
                val slugHint = embed.trimEnd('/').substringAfterLast('/').ifBlank {
                    extractJavCode(movieTitle)?.lowercase().orEmpty()
                }
                if (slugHint.isNotBlank()) {
                    val avdbBackup = fetchAvdbDetailBySlug(source, slugHint)
                    val backupSrv = avdbBackup?.servers?.firstOrNull()
                    val backupEp = backupSrv?.episodes?.firstOrNull()
                    if (backupSrv != null && backupEp != null && backupEp.linkEmbed != embed) {
                        val resolved = resolveAvStream(source, movieTitle, backupSrv, backupEp)
                        if (resolved.streamUrl.isNotBlank()) {
                            resolvedStreamCache[cacheKey] = now to resolved
                            return@withContext resolved
                        }
                    }
                }
            }
        }

        // 4. Extract from AVDB embed players (playrandom.click -> u18f iframe -> playfree.*, upload18.*, or packed pages)
        if (embed.isNotBlank()) {
            val embedHost = extractHostOrigin(embed, "https://playrandom.click/")
            val html = fetchUrl(embed, referer = "https://avdbapi.com/", userAgent = IOS_SAFARI_UA)
                ?: fetchUrl(embed, referer = embedHost, userAgent = IOS_SAFARI_UA)
            if (!html.isNullOrBlank()) {
                val extracted = extractStreamFromEmbedHtml(html, embed)
                if (extracted != null) {
                    val (resolvedUrl, resolvedReferer) = extracted
                    val stream = MovieStream(
                        streamUrl = resolvedUrl,
                        referer = resolvedReferer,
                        movieTitle = movieTitle,
                        episodeName = episode.name,
                        serverName = server.serverName,
                        source = source
                    )
                    resolvedStreamCache[cacheKey] = now to stream
                    return@withContext stream
                }
            }
        }

        MovieStream(
            streamUrl = episode.linkM3u8.takeIf { it.isNotBlank() }.orEmpty(),
            referer = "https://playrandom.click/",
            movieTitle = movieTitle,
            episodeName = episode.name,
            serverName = server.serverName,
            source = source
        )
    }

    /** Extracts `(streamUrl, referer)` from embed HTML, following nested player iframes (e.g. `u18f`). */
    private suspend fun extractStreamFromEmbedHtml(
        html: String,
        pageUrl: String,
        depth: Int = 0
    ): Pair<String, String>? {
        val pageOrigin = extractHostOrigin(pageUrl, "https://playrandom.click/")

        val upload18M3u8 = extractM3u8FromUpload18Html(html)
        if (upload18M3u8.isNotBlank()) {
            return upload18M3u8 to pageOrigin
        }

        val unpackedM3u8 = unpackDeanEdwards(html)
        if (!unpackedM3u8.isNullOrBlank()) {
            val referer = if ("surrit.com" in unpackedM3u8) activeMissAvReferer() else pageOrigin
            return unpackedM3u8 to referer
        }

        val xhubM3u8 = extractXhubStreamUrl(html)
        if (xhubM3u8.isNotBlank()) {
            return xhubM3u8 to pageOrigin
        }

        val genericM3u8 = GENERIC_M3U8_REGEX.find(html.replace("\\/", "/"))?.value?.trim().orEmpty()
        if (genericM3u8.isNotBlank()) {
            return genericM3u8 to pageOrigin
        }

        if (depth >= 2) return null

        val rawIframeSrc = (
            U18_IFRAME_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?: VLXX_IFRAME_REGEX.find(html)?.groupValues?.getOrNull(1)
        ).orEmpty()
        val decodedIframeSrc = decodeHtmlEntities(rawIframeSrc).trim()
        if (decodedIframeSrc.isBlank() || decodedIframeSrc.startsWith("about:", ignoreCase = true)) {
            return null
        }

        val resolvedIframeUrl = try {
            URI(pageUrl).resolve(decodedIframeSrc).toString()
        } catch (_: Exception) {
            decodedIframeSrc
        }
        if (resolvedIframeUrl.isBlank() || resolvedIframeUrl == pageUrl) {
            return null
        }

        val innerHtml = fetchUrl(resolvedIframeUrl, referer = pageOrigin, userAgent = IOS_SAFARI_UA)
            ?: fetchUrl(resolvedIframeUrl, referer = pageUrl, userAgent = IOS_SAFARI_UA)
            ?: return null

        return extractStreamFromEmbedHtml(innerHtml, resolvedIframeUrl, depth + 1)
    }

    private fun decodeHtmlEntities(input: String): String {
        if (input.isBlank() || !input.contains('&')) return input
        return input
            .replace("&#039;", "'")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
    }
}
