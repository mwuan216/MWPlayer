package com.tmplayer.browser

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-engine Content Blocker (AdGuard, EasyList/ABP, HaGeZi/AdBlock, AdClear, Crystal, ABPVN),
 * Cosmetic DOM/Popup blocker, HTML5 Video Auto-Play Hijack hook & Smart Video Sniffer Filter.
 */
object BrowserAdBlocker {

    private const val FILTER_CACHE_DIR = "adblock_filters"
    private const val REFRESH_INTERVAL_MS = 3L * 24 * 60 * 60 * 1000L // 3 days
    private const val MAX_RULES_PER_ENGINE = 120_000

    private val EMPTY_RESPONSE_BYTES = ByteArray(0)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(EMPTY_RESPONSE_BYTES))

    // Compiled rule sets merged from all currently enabled third-party engines
    private val perEngineBlockedDomains = ConcurrentHashMap<String, HashSet<String>>()
    private val perEngineAllowedDomains = ConcurrentHashMap<String, HashSet<String>>()

    @Volatile
    private var dynamicBlockedDomains: HashSet<String> = HashSet()

    @Volatile
    private var dynamicAllowedDomains: HashSet<String> = HashSet()

    @Volatile
    private var totalLoadedRulesCount: Int = 0

    // Always allow anti-bot challenge domains, DoH endpoints & known video stream CDNs
    private val BUILT_IN_ALLOW_DOMAINS = hashSetOf(
        "challenges.cloudflare.com",
        "hcaptcha.com",
        "recaptcha.net",
        "dns.google",
        "1.1.1.1",
        "1.0.0.1",
        "8.8.8.8",
        "surrit.com",
        "nineyu.com"
    )

    // Instant built-in ad/tracker/livecam/popunder domain list (always active even offline)
    private val BUILT_IN_AD_DOMAINS = hashSetOf(
        // Google & major global ad/analytics networks
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "ade.googlesyndication.com",
        "ads.youtube.com",
        "adnxs.com",
        "adsystem.com",
        "amazon-adsystem.com",
        "adsrvr.org",
        "adroll.com",
        "adform.net",
        "advertising.com",
        "adcolony.com",
        "applovin.com",
        "appnexus.com",
        "bidswitch.net",
        "bidvertiser.com",
        "casalemedia.com",
        "chartbeat.com",
        "clickadu.com",
        "criteo.com",
        "criteo.net",
        "demdex.net",
        "effectivemeasure.net",
        "emxdgt.com",
        "exoclick.com",
        "exosrv.com",
        "exdynsrv.com",
        "realsrv.com",
        "magsrv.com",
        "orbsrv.com",
        "pemsrv.com",
        "whitetrafsa.com",
        "greentrafsa.com",
        "redtrafsa.com",
        "bluetrafsa.com",
        "trafsrv.com",
        "nettrck.store",
        "tscprts.com",
        "tsprts.com",
        "tstrikes.com",
        "sexbjcam.com",
        "dispatchvirginityblueberry.com",
        "chaturbate.com",
        "stripchat.com",
        "bongacams.com",
        "livejasmin.com",
        "camsoda.com",
        "cam4.com",
        "myfreecams.com",
        "jerkmate.com",
        "flirt4free.com",
        "imlive.com",
        "xlovecam.com",
        "exponential.com",
        "facebook.net",
        "connect.facebook.net",
        "flurry.com",
        "hilltopads.net",
        "hotjar.com",
        "indexww.com",
        "inmobi.com",
        "ironsource.com",
        "juicyads.com",
        "krxd.net",
        "liadm.com",
        "lijit.com",
        "liveintent.com",
        "mathtag.com",
        "media.net",
        "mgid.com",
        "mixpanel.com",
        "moatads.com",
        "mobfox.com",
        "monetag.com",
        "mookie1.com",
        "narrativ.com",
        "newrelic.com",
        "onclickalgo.com",
        "onclickmax.com",
        "openx.net",
        "outbrain.com",
        "outbrainimg.com",
        "parsely.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerclick.com",
        "pubmatic.com",
        "quantserve.com",
        "revcontent.com",
        "rlcdn.com",
        "rubiconproject.com",
        "scorecardresearch.com",
        "segment.io",
        "sharethis.com",
        "smartadserver.com",
        "sonobi.com",
        "spotxchange.com",
        "taboola.com",
        "tapad.com",
        "teads.tv",
        "tidaltv.com",
        "trafficfactory.biz",
        "trafficjunky.net",
        "trafficjunky.com",
        "trafficstars.com",
        "tribalfusion.com",
        "tsyndicate.com",
        "turn.com",
        "undertone.com",
        "unityads.unity3d.com",
        "vungle.com",
        "mc.yandex.ru",
        "yieldmo.com",
        "zemanta.com",
        "adsterra.com",
        "adsterratech.com",
        "highperformanceformat.com",
        "topcreativeformat.com",
        "effectivegatecpm.com",
        "profitabledisplaynetwork.com",
        "admaven.com",
        "adskeeper.co.uk",
        "adskeeper.com",
        "adtng.com",
        "a-ads.com",
        "betterbanners.org",
        "bidgear.com",
        "admicro.vn",
        "vcmedia.vn",
        "eclick.vn",
        "ants.vn",
        "anthill.vn",
        "polyad.net",
        "novanet.vn",
        "ambient-platform.com",
        "innity.com",
        "coinhive.com",
        "histats.com",
        "whos.amung.us",
        "acscdn.com",
        "dtscout.com",
        "al5sm.com",
        "pushwhy.com",
        "pushame.com",
        "notifpush.com",
        "galaksion.com",
        "richpush.co",
        "richads.com",
        "evadav.com",
        "rollerads.com",
        "plugrush.com",
        "ero-advertising.com"
    )

    private val AD_HOST_KEYWORDS = listOf(
        "doubleclick",
        "googlesyndication",
        "googleadservices",
        "adservice.",
        "adserver.",
        "adsserver.",
        "popunder",
        "popads",
        "popcash",
        "propeller",
        "exoclick",
        "exosrv",
        "exdynsrv",
        "magsrv",
        "orbsrv",
        "pemsrv",
        "realsrv",
        "whitetrafsa",
        "greentrafsa",
        "nettrck",
        "tscprts",
        "tsprts",
        "sexbjcam",
        "juicyads",
        "trafficjunky",
        "trafficstars",
        "adsterra",
        "admaven",
        "clickadu",
        "hilltopads",
        "monetag",
        "admicro",
        "pagead",
        "smartpop",
        "chaturbate",
        "stripchat",
        "bongacams",
        "livejasmin",
        "analytics",
        "telemetry",
        "tracker."
    )

    private val AD_PATH_REGEX = Regex(
        """(?:/(?:pagead|adserver|ad-provider|smartpop|popunder|vast\.xml|vmap\.xml|prebid|adsense|adframe|adx/|advert/|images/ads/|widgets/v\d+/universal|sponsor(?:ed)?[-_]ads?)(?:[/?#.]|$)|banner[-_]?gif|728x90|350x350)""",
        RegexOption.IGNORE_CASE
    )

    private val MEDIA_URL_REGEX = Regex(
        """\.(?:m3u8|mpd|mp4|m4v|webm|mkv|mov|flv|avi)(?:[?#]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val IGNORED_SEGMENT_REGEX = Regex(
        """\.(?:ts|m4s|aac|vtt|srt|png|jpe?g|gif|webp|css|js|woff2?|svg|ico|json|bif)(?:[?#]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val JUNK_VIDEO_PATH_REGEX = Regex(
        """(?:preview|teaser|thumb(?:nail)?s?|sprite|storyboard|animated|avatar|sticker|mini[-_]?vid|/ads?/|/promo/|/banner/|/widget|/livecam|/cam[-_]|smartpop|whitetrafsa|greentrafsa|sexbjcam|nettrck|tscprts|magsrv|orbsrv|exoclick|juicyads|trafficstars|seg[-_]?\d|chunk[-_]?\d|init\.mp4)""",
        RegexOption.IGNORE_CASE
    )

    private val SUB_PLAYLIST_VARIANT_REGEX = Regex(
        """(?:chunklist|index[-_]?v\d|prog_index|level[_-]?\d|[_-](?:144|180|240|360|480|720|1080|1440|2160)p\.m3u8|/(?:144|180|240|360|480|720|1080|1440|2160)p/(?:video|index)\.m3u8|/video/video\.m3u8$|/audio(?:[-_]?\w*)?\.m3u8|/audio/track)""",
        RegexOption.IGNORE_CASE
    )

    fun getTotalActiveRuleCount(): Int = BUILT_IN_AD_DOMAINS.size + totalLoadedRulesCount

    fun initAndSync(context: Context, forceRefresh: Boolean = false) {
        val appCtx = context.applicationContext
        ioScope.launch {
            val cacheDir = File(appCtx.filesDir, FILTER_CACHE_DIR).apply { mkdirs() }
            val engines = BrowserStore.adBlockerEnginesFlow.value
            val now = System.currentTimeMillis()

            // First load any cached files right away
            engines.forEach { eng ->
                val f = File(cacheDir, "${eng.id}.txt")
                if (f.exists() && f.length() > 64L && !perEngineBlockedDomains.containsKey(eng.id)) {
                    val (blocked, allowed) = parseFilterFile(f)
                    perEngineBlockedDomains[eng.id] = blocked
                    perEngineAllowedDomains[eng.id] = allowed
                    BrowserStore.updateAdBlockerEngineMeta(appCtx, eng.id, ruleCount = blocked.size + allowed.size)
                }
            }
            rebuildMergedSets()

            // Download missing or stale enabled lists in parallel
            engines.filter { it.enabled }.forEach { eng ->
                val f = File(cacheDir, "${eng.id}.txt")
                val stale = forceRefresh || !f.exists() || f.length() < 64L || (now - eng.lastUpdatedMs > REFRESH_INTERVAL_MS)
                if (stale) {
                    launch {
                        downloadAndLoadEngine(appCtx, cacheDir, eng)
                    }
                }
            }
        }
    }

    fun onEnginesChanged(context: Context) {
        val appCtx = context.applicationContext
        ioScope.launch {
            rebuildMergedSets()
            val cacheDir = File(appCtx.filesDir, FILTER_CACHE_DIR).apply { mkdirs() }
            BrowserStore.adBlockerEnginesFlow.value
                .filter { it.enabled && !perEngineBlockedDomains.containsKey(it.id) }
                .forEach { eng ->
                    val f = File(cacheDir, "${eng.id}.txt")
                    if (f.exists() && f.length() > 64L) {
                        val (b, a) = parseFilterFile(f)
                        perEngineBlockedDomains[eng.id] = b
                        perEngineAllowedDomains[eng.id] = a
                        rebuildMergedSets()
                        BrowserStore.updateAdBlockerEngineMeta(appCtx, eng.id, ruleCount = b.size + a.size)
                    } else {
                        downloadAndLoadEngine(appCtx, cacheDir, eng)
                    }
                }
        }
    }

    private fun downloadAndLoadEngine(context: Context, cacheDir: File, eng: AdBlockerEngine) {
        BrowserStore.updateAdBlockerEngineMeta(context, eng.id, isUpdating = true)
        val tmpFile = File(cacheDir, "${eng.id}.tmp")
        val targetFile = File(cacheDir, "${eng.id}.txt")
        val urls = listOfNotNull(eng.filterUrl.takeIf { it.isNotBlank() }, eng.fallbackUrl.takeIf { it.isNotBlank() })
        var downloaded = false

        for (u in urls) {
            try {
                val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    setRequestProperty("User-Agent", "Mozilla/5.0 TMPlayer-AdBlock/2.0")
                }
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { inp ->
                        tmpFile.outputStream().use { out ->
                            val buf = ByteArray(16_384)
                            var totalBytes = 0L
                            while (true) {
                                val r = inp.read(buf)
                                if (r <= 0) break
                                out.write(buf, 0, r)
                                totalBytes += r
                                if (totalBytes > 12L * 1024 * 1024) break // cap single list at 12MB
                            }
                        }
                    }
                    if (tmpFile.exists() && tmpFile.length() > 128L) {
                        tmpFile.copyTo(targetFile, overwrite = true)
                        tmpFile.delete()
                        downloaded = true
                        break
                    }
                }
                conn.disconnect()
            } catch (_: Throwable) {
                runCatching { tmpFile.delete() }
            }
        }

        if (downloaded && targetFile.exists()) {
            val (blocked, allowed) = parseFilterFile(targetFile)
            perEngineBlockedDomains[eng.id] = blocked
            perEngineAllowedDomains[eng.id] = allowed
            rebuildMergedSets()
            BrowserStore.updateAdBlockerEngineMeta(
                context,
                eng.id,
                ruleCount = blocked.size + allowed.size,
                lastUpdatedMs = System.currentTimeMillis(),
                isUpdating = false
            )
        } else {
            BrowserStore.updateAdBlockerEngineMeta(context, eng.id, isUpdating = false)
        }
    }

    private fun parseFilterFile(file: File): Pair<HashSet<String>, HashSet<String>> {
        val blocked = HashSet<String>(8192)
        val allowed = HashSet<String>(256)
        runCatching {
            BufferedReader(InputStreamReader(file.inputStream())).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    if (blocked.size >= MAX_RULES_PER_ENGINE) break
                    val raw = line?.trim() ?: continue
                    if (raw.isEmpty() || raw.startsWith("!") || raw.startsWith("#") || raw.startsWith("[")) continue

                    // Handle exception rules @@||domain^
                    if (raw.startsWith("@@||")) {
                        extractDomainToken(raw.removePrefix("@@||"))?.let { allowed.add(it) }
                        continue
                    }
                    // Skip cosmetic element hiding rules (`##`) or regex rules (`/regex/`) during host indexing
                    if (raw.contains("##") || raw.contains("#@#") || raw.contains("#?#")) continue

                    // ABP domain rule: ||domain.tld^ (only pure unconditional domain blocks; skip path/wildcard/modifier rules like $popup, $third-party, /ads/)
                    if (raw.startsWith("||")) {
                        val body = raw.removePrefix("||")
                        val modIdx = body.indexOf('$')
                        val pattern = if (modIdx >= 0) body.substring(0, modIdx) else body
                        val modifiers = if (modIdx >= 0) body.substring(modIdx + 1).lowercase() else ""
                        val isPureDomain = !pattern.contains('/') && !pattern.contains('*') && !pattern.contains('?')
                        val isUnconditional = modifiers.isEmpty() || modifiers == "all"
                        if (isPureDomain && isUnconditional) {
                            extractDomainToken(pattern)?.let { blocked.add(it) }
                        }
                        continue
                    }

                    // Hosts format: 0.0.0.0 domain.com / 127.0.0.1 domain.com
                    if (raw.startsWith("0.0.0.0 ") || raw.startsWith("127.0.0.1 ")) {
                        val rest = raw.substringAfter(' ').substringBefore('#').trim().lowercase()
                        if (rest.isNotBlank() && rest != "localhost" && isValidHost(rest)) {
                            blocked.add(rest)
                        }
                        continue
                    }

                    // Plain wildcard domain list: *.domain.com or domain.com (must not contain path/modifier/wildcard chars)
                    if (!raw.contains('/') && !raw.contains('$') && !raw.contains('?') && !raw.contains('=')) {
                        val cleaned = raw.removePrefix("*.").removeSuffix("^").trim().lowercase()
                        if (isValidHost(cleaned)) {
                            blocked.add(cleaned)
                        }
                    }
                }
            }
        }
        return blocked to allowed
    }

    private fun extractDomainToken(rest: String): String? {
        val end = rest.indexOfAny(charArrayOf('^', '/', '$', '*', ':', '?', '&'))
        val token = (if (end >= 0) rest.substring(0, end) else rest).trim().lowercase().removePrefix("*.")
        return if (isValidHost(token)) token else null
    }

    private fun isValidHost(h: String): Boolean {
        if (h.length < 4 || h.length > 180 || !h.contains('.')) return false
        for (c in h) {
            if (!(c in 'a'..'z' || c in '0'..'9' || c == '.' || c == '-' || c == '_')) return false
        }
        return !h.startsWith('.') && !h.endsWith('.')
    }

    @Synchronized
    private fun rebuildMergedSets() {
        val activeIds = BrowserStore.adBlockerEnginesFlow.value.filter { it.enabled }.map { it.id }.toHashSet()
        val mergedBlocked = HashSet<String>(16384)
        val mergedAllowed = HashSet<String>(512)
        for (id in activeIds) {
            perEngineBlockedDomains[id]?.let { mergedBlocked.addAll(it) }
            perEngineAllowedDomains[id]?.let { mergedAllowed.addAll(it) }
        }
        dynamicBlockedDomains = mergedBlocked
        dynamicAllowedDomains = mergedAllowed
        totalLoadedRulesCount = mergedBlocked.size + mergedAllowed.size
    }

    fun isAdUrl(url: String, pageHost: String = ""): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.trim() ?: return false
        if (host.isBlank()) return false

        if (isHostInSet(host, BUILT_IN_ALLOW_DOMAINS)) return false
        if (isHostInSet(host, dynamicAllowedDomains)) return false
        if (isHostInSet(host, BUILT_IN_AD_DOMAINS)) return true

        val sameOrigin = pageHost.isNotBlank() && (host == pageHost || host.endsWith(".$pageHost"))
        if (!sameOrigin && isHostInSet(host, dynamicBlockedDomains)) return true
        if (!sameOrigin && AD_HOST_KEYWORDS.any { host.contains(it) }) {
            return true
        }

        val pathAndQuery = (uri.path.orEmpty() + "?" + uri.query.orEmpty())
        if (!MEDIA_URL_REGEX.containsMatchIn(url) && AD_PATH_REGEX.containsMatchIn(pathAndQuery)) {
            return true
        }
        return false
    }

    fun isBlockedPopupNavigation(targetUrl: String, currentPageHost: String): Boolean {
        val uri = runCatching { Uri.parse(targetUrl) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme in setOf("intent", "market", "itms-apps", "tel", "sms")) return true
        if (isAdUrl(targetUrl, currentPageHost)) return true
        return false
    }

    private fun isHostInSet(host: String, set: HashSet<String>): Boolean {
        if (set.isEmpty()) return false
        if (host in set) return true
        var idx = host.indexOf('.')
        while (idx > 0 && idx < host.length - 1) {
            val parent = host.substring(idx + 1)
            if (parent in set) return true
            idx = host.indexOf('.', idx + 1)
        }
        return false
    }

    /**
     * Lọc rác video cực gắt: loại preview livecam, ad clip, thumbnail loop, segment nhỏ...
     */
    fun isJunkVideoUrl(url: String, pageHost: String = ""): Boolean {
        val lower = url.lowercase().trim()
        if (lower.isBlank() || lower.startsWith("blob:") || lower.startsWith("data:")) return true
        if (isAdUrl(url, pageHost)) return true
        if (JUNK_VIDEO_PATH_REGEX.containsMatchIn(lower)) return true
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (pathOnly.contains("/audio/") && pathOnly.endsWith(".m3u8")) return true
        if (pathOnly.endsWith("/audio.m3u8") || pathOnly.endsWith("_audio.m3u8") || pathOnly.endsWith("-audio.m3u8")) return true
        return false
    }

    fun looksLikePlayableVideoUrl(url: String, mimeType: String = "", pageHost: String = ""): Boolean {
        if (url.isBlank() || url.startsWith("blob:", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) {
            return false
        }
        if (isJunkVideoUrl(url, pageHost)) return false
        val lower = url.lowercase()
        val lowerMime = mimeType.lowercase()
        if (IGNORED_SEGMENT_REGEX.containsMatchIn(lower) && !lower.contains("m3u8") && !lower.contains("mp4")) {
            return false
        }
        if (lowerMime.startsWith("video/") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("dash+xml")
        ) {
            return true
        }
        if (MEDIA_URL_REGEX.containsMatchIn(lower)) return true
        if (lower.contains("googlevideo.com/videoplayback") ||
            lower.contains("master.m3u8") ||
            lower.contains("playlist.m3u8") ||
            lower.contains("index.m3u8") ||
            (lower.contains("/hls/") && lower.contains("m3u8"))
        ) {
            return true
        }
        return false
    }

    fun isSubVariantPlaylist(url: String): Boolean =
        SUB_PLAYLIST_VARIANT_REGEX.containsMatchIn(url)

    fun scoreDetectedVideo(
        url: String,
        mimeType: String = "",
        qualityLabel: String = "",
        fromPrimaryPlayer: Boolean = false
    ): Int {
        val lower = url.lowercase()
        var s = 0
        if (fromPrimaryPlayer) s += 120
        if (lower.contains("master.m3u8") || lower.contains("playlist.m3u8") || lower.contains("index.m3u8")) {
            s += 110
        } else if (lower.contains(".m3u8") || mimeType.contains("mpegurl", ignoreCase = true)) {
            s += if (isSubVariantPlaylist(lower)) 35 else 85
        } else if (lower.contains(".mp4") || lower.contains(".mkv") || lower.contains(".webm")) {
            s += 90
        }
        val q = qualityLabel.lowercase()
        when {
            q.contains("2160") || q.contains("4k") -> s += 35
            q.contains("1080") -> s += 30
            q.contains("720") -> s += 20
            q.contains("480") -> s += 10
        }
        return s
    }

    fun normalizeVideoDedupeKey(url: String): String {
        return runCatching {
            val uri = Uri.parse(url)
            val path = uri.path.orEmpty()
            // Normalize HLS sub-variants under their directory if inside same stream folder? Keep exact non-transient query
            val host = uri.host?.lowercase().orEmpty()
            val transientKeys = setOf("t", "_", "cb", "rnd", "ts", "time")
            val keptQuery = uri.queryParameterNames
                .filterNot { it.lowercase() in transientKeys }
                .sorted()
                .joinToString("&") { k -> "$k=${uri.getQueryParameter(k).orEmpty()}" }
            if (keptQuery.isBlank()) "$host$path" else "$host$path?$keptQuery"
        }.getOrDefault(url)
    }

    private const val DARK_WEB_CSS =
        ":root,html{color-scheme:dark!important;filter:invert(0.90) hue-rotate(180deg)!important;background-color:#ffffff!important;min-height:100vh!important;}" +
            "body{background-color:#ffffff!important;}" +
            "img,video,picture,canvas,svg image,iframe,[style*='background-image']{filter:invert(1) hue-rotate(180deg)!important;}"

    private const val LIGHT_WEB_CSS =
        ":root,html{color-scheme:light!important;}"

    fun buildDarkWebToggleJs(isDarkMode: Boolean, forceInvert: Boolean = false): String {
        val darkCssEscaped = DARK_WEB_CSS.replace("'", "\\'")
        val lightCssEscaped = LIGHT_WEB_CSS.replace("'", "\\'")
        return """
            (function(){
              if(window!==window.top)return;
              var dId='__tm_browser_dark_css';
              var lId='__tm_browser_light_css';
              var curDark=document.getElementById(dId);
              var curLight=document.getElementById(lId);
              function isBgDark(el){
                if(!el)return false;
                try{
                  var bg=getComputedStyle(el).backgroundColor||'';
                  var m=bg.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)(?:\s*,\s*([\d.]+))?\s*\)/i);
                  if(!m)return false;
                  var a=m[4]!==undefined?parseFloat(m[4]):1;
                  if(a<0.15)return false;
                  var lum=(0.299*parseInt(m[1],10)+0.587*parseInt(m[2],10)+0.114*parseInt(m[3],10));
                  return lum<128;
                }catch(e){return false;}
              }
              if(${isDarkMode}){
                if(curLight)curLight.remove();
                try{document.documentElement.style.colorScheme='dark';}catch(e){}
                var alreadyDark=isBgDark(document.body)||isBgDark(document.documentElement);
                if(${forceInvert}&&!alreadyDark){
                  if(!curDark){
                    curDark=document.createElement('style');
                    curDark.id=dId;
                    (document.head||document.documentElement).appendChild(curDark);
                  }
                  curDark.textContent='$darkCssEscaped';
                }else if(curDark){
                  curDark.remove();
                }
              }else{
                if(curDark)curDark.remove();
                try{document.documentElement.style.colorScheme='light';}catch(e){}
                if(!curLight){
                  curLight=document.createElement('style');
                  curLight.id=lId;
                  (document.head||document.documentElement).appendChild(curLight);
                }
                curLight.textContent='$lightCssEscaped';
              }
            })();
        """.trimIndent()
    }

    /**
     * Unified JS chạy ở mọi frame (kể cả cross-origin iframe qua WebViewCompat.addDocumentStartJavaScript)
     * - Chặn quảng cáo DOM, banner livecam, iframe data-link, invisible overlay, window.open popunder
     * - Áp dụng Dark Web động theo TMPlayerBrowserBridge.isDarkWebEnabled() (không cần inject lại)
     * - Chặn & tự động chuyển phát <video> sang App Player khi tính năng Auto-Play App Player đang bật
     * - Quét JWPlayer / Video.js / HLS / fetch / XHR / DOM <video>
     */
    fun buildUnifiedDocumentScript(adBlockEnabled: Boolean, darkWebEnabled: Boolean): String {
        val adCss = if (adBlockEnabled) {
            """
            ins.adsbygoogle,ins.eas6a97888e,.adsbygoogle,[data-zoneid],
            [id^="google_ads"],[id*="taboola"],[id*="outbrain"],[id*="exo"],[class*="exoclick"],
            .happy-header,.happy-header-mobile,.happy-under-player,.under-player-desktop,
            .happy-footer,.happy-footer-mobile,.sidebar-ads,
            .c-ads,.cat-fish,.cat-fish-pc,.cat-fish-mobile,#catfish_content,#pc-catfish,
            .catfish-bottom,.catfish-hide,.close-catfish,.sticky-footer,.banner-preload,
            .ads_popup,.float-ck-center-lt,.movie-ads,.right-box-ads,.entry-footer-ads,
            [class*="body-bottom-ads"],[class*="ad-banner"],[class*="ads-banner"],[class*="popup-ad"],[class*="floating-ad"],
            [class*="sticky-ad"],[id*="popunder"],[id*="ad_overlay"],
            img[src*="728x90"],img[src*="350x350"],img[src*="banner_gif"],img[src*="/images/ads/"],
            iframe[data-link*="nettrck"],iframe[data-link*="trafs"],iframe[data-link*="magsrv"],
            iframe[src*="doubleclick"],iframe[src*="googlesyndication"],iframe[src*="adsterra"],
            iframe[src*="exoclick"],iframe[src*="whitetrafsa"],iframe[src*="greentrafsa"],
            iframe[src*="nettrck"],iframe[src*="magsrv"],iframe[src*="orbsrv"],iframe[src*="tscprts"],
            a[href*="doubleclick.net"],a[href*="popads.net"],a[href*="adsterra"],
            a[href*="sexbjcam"],a[href*="trafs"],a[href*="tscprts"],a[href*="chaturbate"],
            a[href*="stripchat"],a[href*="bongacams"],a[href*="dispatchvirginity"],
            a[href*="qq88" i],a[href*="hi88" i],a[href*="vsbet" i],a[href*="ok9" i],
            a[href*="11win" i],a[href*="9bet" i],a[href*="mubet" i],a[href*="tx88" i],
            a[href*="du88" i],a[href*="vua88" i],a[href*="vicclub" i]
            {display:none!important;visibility:hidden!important;height:0!important;width:0!important;max-height:0!important;overflow:hidden!important;pointer-events:none!important;}
            """.trimIndent().replace("\n", " ")
        } else ""

        val inlineHideCss =
            ".__tm-inline-hidden,.__tm-inline-hidden *{opacity:0!important;visibility:hidden!important;pointer-events:none!important;}"

        return """
            (function(){
              if(window.__tmBrowserDocInjected)return;
              window.__tmBrowserDocInjected=true;

              function isAdOn(){
                try{if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.isAdBlockEnabled)return !!TMPlayerBrowserBridge.isAdBlockEnabled();}catch(e){}
                return ${adBlockEnabled};
              }
              function isDarkOn(){
                try{if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.isDarkWebEnabled)return !!TMPlayerBrowserBridge.isDarkWebEnabled();}catch(e){}
                return ${darkWebEnabled};
              }
              function isForceInvertOn(){
                try{if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.isForceInvertWebEnabled)return !!TMPlayerBrowserBridge.isForceInvertWebEnabled();}catch(e){}
                return false;
              }
              function isHijackOn(){
                try{if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.isAutoPlayInAppEnabled)return !!TMPlayerBrowserBridge.isAutoPlayInAppEnabled();}catch(e){}
                return true;
              }
              function isInlineActive(){
                try{if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.isInlinePlayerActive)return !!TMPlayerBrowserBridge.isInlinePlayerActive();}catch(e){}
                return !!window.__tmInlineActiveLocal;
              }

              function applyCss(){
                try{
                  var hideId='__tm_inline_hide_css';
                  if(!document.getElementById(hideId)){
                    var hs=document.createElement('style');
                    hs.id=hideId;
                    hs.textContent='$inlineHideCss';
                    (document.head||document.documentElement).appendChild(hs);
                  }
                  var styleId='__tm_browser_css';
                  var css=`$adCss`;
                  if(isAdOn()&&css.trim()&&!document.getElementById(styleId)){
                    var st=document.createElement('style');
                    st.id=styleId;
                    st.textContent=css;
                    (document.head||document.documentElement).appendChild(st);
                  }
                  if(window===window.top){
                    var dId='__tm_browser_dark_css';
                    var lId='__tm_browser_light_css';
                    var dEl=document.getElementById(dId);
                    var lEl=document.getElementById(lId);
                    function _isBgDark(el){
                      if(!el)return false;
                      try{
                        var bg=getComputedStyle(el).backgroundColor||'';
                        var m=bg.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)(?:\s*,\s*([\d.]+))?\s*\)/i);
                        if(!m)return false;
                        var a=m[4]!==undefined?parseFloat(m[4]):1;
                        if(a<0.15)return false;
                        return (0.299*parseInt(m[1],10)+0.587*parseInt(m[2],10)+0.114*parseInt(m[3],10))<128;
                      }catch(e){return false;}
                    }
                    if(isDarkOn()){
                      if(lEl)lEl.remove();
                      try{document.documentElement.style.colorScheme='dark';}catch(e){}
                      var alreadyD=_isBgDark(document.body)||_isBgDark(document.documentElement);
                      if(isForceInvertOn()&&!alreadyD){
                        if(!dEl){
                          dEl=document.createElement('style');
                          dEl.id=dId;
                          dEl.textContent=`$DARK_WEB_CSS`;
                          (document.head||document.documentElement).appendChild(dEl);
                        }
                      }else if(dEl){
                        dEl.remove();
                      }
                    }else{
                      if(dEl)dEl.remove();
                      try{document.documentElement.style.colorScheme='light';}catch(e){}
                      if(!lEl){
                        lEl=document.createElement('style');
                        lEl.id=lId;
                        lEl.textContent=`$LIGHT_WEB_CSS`;
                        (document.head||document.documentElement).appendChild(lEl);
                      }
                    }
                  }
                }catch(e){}
              }

              function purgeAds(){
                if(!isAdOn())return;
                try{
                  var sel='ins.eas6a97888e,ins.adsbygoogle,[data-zoneid],iframe[data-link*="nettrck"],iframe[src*="trafs"],iframe[src*="nettrck"],iframe[src*="magsrv"],iframe[src*="orbsrv"],iframe[src*="tscprts"],iframe[src*="adsterra"],iframe[src*="exoclick"],.happy-header,.happy-header-mobile,.happy-under-player,.happy-footer,.happy-footer-mobile,.sidebar-ads,.c-ads,.cat-fish,.cat-fish-pc,.cat-fish-mobile,#catfish_content,#pc-catfish,.catfish-bottom,.catfish-hide,.close-catfish,.sticky-footer,.banner-preload,.ads_popup,.float-ck-center-lt,.movie-ads,.right-box-ads,.entry-footer-ads,img[src*="728x90"],img[src*="350x350"],img[src*="banner_gif"],img[src*="/images/ads/"],a[href*="sexbjcam"],a[href*="dispatchvirginity"],a[href*="qq88" i],a[href*="hi88" i],a[href*="vsbet" i],a[href*="ok9" i],a[href*="11win" i],a[href*="9bet" i],a[href*="mubet" i],a[href*="tx88" i],a[href*="du88" i],a[href*="vua88" i],a[href*="vicclub" i]';
                  var els=document.querySelectorAll(sel);
                  for(var i=0;i<els.length;i++){
                    var el=els[i];
                    if(!el.__tmRemoved){
                      el.__tmRemoved=true;
                      try{el.remove();}catch(e){el.style.setProperty('display','none','important');}
                      try{if(window.TMPlayerBrowserBridge)TMPlayerBrowserBridge.onAdBlocked(el.tagName||'dom');}catch(e){}
                    }
                  }
                }catch(e){}
              }

              if(isAdOn()){
                try{
                  window.open=function(u){
                    try{if(window.TMPlayerBrowserBridge)TMPlayerBrowserBridge.onAdBlocked(String(u||'popup'));}catch(e){}
                    return null;
                  };
                }catch(e){}
              }

              var seen={};
              var junkRe=/(preview|teaser|thumb|sprite|storyboard|animated|avatar|sticker|mini[-_]?vid|\/ads\/|\/promo\/|\/banner\/|\/widget|livecam|sexbjcam|whitetrafsa|greentrafsa|nettrck|tscprts|magsrv|orbsrv|exoclick|chaturbate|stripchat|bongacams|\/audio\/track|[_-]audio\.m3u8|\/audio\.m3u8)/i;
              var segRe=/\.(ts|m4s|aac|vtt|srt|png|jpe?g|gif|webp|css|js|woff2?|svg|ico|bif)(\?|#|$)/i;

              function extractThumbnail(el){
                try{
                  if(el){
                    var p=el.getAttribute('poster')||el.poster||'';
                    if(p){try{return new URL(p,location.href).href;}catch(e){}}
                  }
                  if(window.jwplayer){
                    var jw=window.jwplayer();
                    if(jw&&jw.getPlaylist){
                      var pl=jw.getPlaylist()||[];
                      if(pl[0]&&pl[0].image){try{return new URL(pl[0].image,location.href).href;}catch(e){}}
                    }
                  }
                  var meta=document.querySelector('meta[property="og:image"],meta[name="twitter:image"],meta[itemprop="image"]');
                  var mc=meta&&meta.getAttribute('content');
                  if(mc){try{return new URL(mc,location.href).href;}catch(e){}}
                }catch(e){}
                return '';
              }

              function reportVideo(u,q,m,primary,thumb){
                if(!u||typeof u!=='string')return;
                u=u.trim();
                if(!u||u.indexOf('blob:')===0||u.indexOf('data:')===0)return;
                try{if(u.indexOf('http')!==0)u=new URL(u,location.href).href;}catch(e){}
                if(u.indexOf('http')!==0)return;
                if(junkRe.test(u)||segRe.test(u))return;
                var ml=String(m||'').toLowerCase();
                var isMimeStream=ml.indexOf('mpegurl')>=0||ml.indexOf('m3u8')>=0||ml.indexOf('dash+xml')>=0||ml.indexOf('video/')===0;
                if(!/\.(m3u8|mp4|mpd|webm|mkv|mov)(\?|#|$)/i.test(u)&&u.indexOf('videoplayback')<0&&!isMimeStream)return;
                if(seen[u]&&!primary)return;
                seen[u]=true;
                var th=thumb||extractThumbnail(null);
                try{
                  if(window.TMPlayerBrowserBridge){
                    TMPlayerBrowserBridge.onVideoDetected(u,document.title||'',String(q||''),String(m||''),!!primary,String(location.href||''),String(th||''));
                  }
                }catch(e){}
              }

              function extractPlayerLibrarySources(){
                try{
                  if(window.jwplayer){
                    var jw=window.jwplayer();
                    if(jw&&jw.getPlaylist){
                      var pl=jw.getPlaylist()||[];
                      for(var i=0;i<pl.length;i++){
                        var sources=(pl[i]&&pl[i].sources)||[];
                        for(var j=0;j<sources.length;j++){
                          if(sources[j]&&sources[j].file)reportVideo(sources[j].file,sources[j].label||'',sources[j].type||'',true);
                        }
                      }
                    }
                  }
                }catch(e){}
                try{
                  if(window.videojs&&window.videojs.getPlayers){
                    var players=window.videojs.getPlayers();
                    for(var k in players){
                      if(players[k]&&players[k].currentSrc){
                        reportVideo(players[k].currentSrc(),'','',true);
                      }
                    }
                  }
                }catch(e){}
              }

              function bestUrlForElement(el){
                var cand=[];
                if(el.currentSrc&&el.currentSrc.indexOf('http')===0)cand.push(el.currentSrc);
                if(el.src&&el.src.indexOf('http')===0)cand.push(el.src);
                var ds=el.getAttribute('data-src');
                if(ds&&ds.indexOf('http')===0)cand.push(ds);
                var srcs=el.querySelectorAll('source');
                for(var i=0;i<srcs.length;i++){
                  var su=srcs[i].src||srcs[i].getAttribute('src')||srcs[i].getAttribute('data-src');
                  if(su&&su.indexOf('http')===0)cand.push(su);
                }
                for(var c=0;c<cand.length;c++){
                  if(!junkRe.test(cand[c]))return cand[c];
                }
                return '';
              }

              function isMainPlayableVideo(el){
                if(!el||el.tagName!=='VIDEO')return false;
                try{
                  if(el.closest('.happy-header,.happy-footer,.sidebar-ads,[class*="ad-"],[id*="ad_"],ins,.thumbnail,.thumb,.video-preview,.card,[class*="preview"],[class*="hover-"]'))return false;
                  var r=el.getBoundingClientRect?el.getBoundingClientRect():null;
                  if(r&&r.width>0&&r.height>0&&(r.width<150||r.height<90))return false;
                  if(el.muted&&el.loop)return false;
                  if(el.duration&&isFinite(el.duration)&&el.duration>0&&el.duration<10)return false;
                  var u=el.currentSrc||el.src||'';
                  if(u&&junkRe.test(u))return false;
                }catch(e){}
                return true;
              }

              // Track & suppress web player container so native portrait player overlays 1:1 without duplication
              var activeContainer=null;
              var lastRectKey='';
              var rectSyncRaf=0;
              var resizeObs=null;

              function findPlayerContainer(el){
                if(!el)return null;
                var vr=el.getBoundingClientRect?el.getBoundingClientRect():null;
                var cur=el.parentElement;
                var best=(vr&&vr.width>=120&&vr.height>=70)?el:null;
                var steps=0;
                while(cur&&steps<6&&cur!==document.body&&cur!==document.documentElement){
                  steps++;
                  var cls=(cur.className&&typeof cur.className==='string')?cur.className:'';
                  var id=cur.id||'';
                  var isBox=/(\bplyr\b|\bvideo-js\b|\bjwplayer\b|\bdplayer\b|\bartplayer|\bxgplayer|player[-_]?wrap|player[-_]?box|player[-_]?container|video[-_]?player|video[-_]?wrapper|embed[-_]?container)/i.test(cls+' '+id);
                  var r=cur.getBoundingClientRect?cur.getBoundingClientRect():null;
                  if(r&&r.width>=150&&r.height>=80&&r.height<=Math.max((vr?vr.height*1.65:0),580)){
                    if(isBox||!best)best=cur;
                  }
                  cur=cur.parentElement;
                }
                return best||el;
              }

              function findBestFallbackContainer(){
                var vids=document.querySelectorAll('video');
                var bestV=null, bestArea=0;
                for(var i=0;i<vids.length;i++){
                  var v=vids[i];
                  if(!isMainPlayableVideo(v))continue;
                  var r=v.getBoundingClientRect();
                  var area=r.width*r.height;
                  if(area>bestArea){bestArea=area;bestV=v;}
                }
                if(bestV)return findPlayerContainer(bestV);

                if(window===window.top){
                  var sels=document.querySelectorAll('.plyr,.video-js,.jwplayer,.dplayer,[class*="video-player"],[id*="player"] iframe,iframe');
                  var bestF=null, bestFA=0;
                  for(var j=0;j<sels.length;j++){
                    var el=sels[j];
                    if(el.closest('.happy-header,.happy-footer,.sidebar-ads,[class*="ad-"],ins'))continue;
                    var sr=(el.getAttribute('src')||el.getAttribute('data-link')||'').toLowerCase();
                    if(sr&&/(doubleclick|googlesyndication|exoclick|magsrv|nettrck|trafs|tscprts|adsterra|chaturbate|stripchat|bongacams)/i.test(sr))continue;
                    var fr=el.getBoundingClientRect();
                    if(fr.width>=200&&fr.height>=110&&fr.height<=660){
                      var fa=fr.width*fr.height;
                      if(fa>bestFA){bestFA=fa;bestF=el;}
                    }
                  }
                  if(bestF)return bestF;
                }
                return null;
              }

              function setElementHidden(el, hide){
                if(!el||!el.classList)return;
                try{
                  if(hide)el.classList.add('__tm-inline-hidden');
                  else el.classList.remove('__tm-inline-hidden');
                }catch(e){}
              }

              function pauseAllVideosInFrame(){
                try{
                  var vs=document.querySelectorAll('video');
                  for(var i=0;i<vs.length;i++){
                    try{origPause.call(vs[i]);vs[i].muted=true;}catch(e){}
                  }
                }catch(e){}
              }

              function emitRectForElement(el){
                if(!el||!el.getBoundingClientRect)return;
                var r=el.getBoundingClientRect();
                if(r.width<100||r.height<60)return;
                if(window===window.top){
                  var vv=window.visualViewport;
                  var vw=(vv&&vv.width)?vv.width:(window.innerWidth||document.documentElement.clientWidth||360);
                  var ox=(vv&&vv.offsetLeft)?vv.offsetLeft:0;
                  var oy=(vv&&vv.offsetTop)?vv.offsetTop:0;
                  if(vw<=0)vw=360;
                  var ln=(r.left-ox)/vw;
                  var tn=(r.top-oy)/vw;
                  var wn=r.width/vw;
                  var hn=r.height/vw;
                  var key=ln.toFixed(4)+','+tn.toFixed(4)+','+wn.toFixed(4)+','+hn.toFixed(4);
                  if(key===lastRectKey)return;
                  lastRectKey=key;
                  try{
                    if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.onPlayerRectChanged){
                      TMPlayerBrowserBridge.onPlayerRectChanged(ln,tn,wn,hn,true);
                    }
                  }catch(e){}
                } else {
                  try{
                    window.parent.postMessage({__tmPlayerRect:true,left:r.left,top:r.top,width:r.width,height:r.height},'*');
                  }catch(e){}
                }
              }

              function attachContainer(el){
                if(!el)return;
                if(activeContainer&&activeContainer!==el){
                  setElementHidden(activeContainer,false);
                }
                activeContainer=el;
                if(isInlineActive()){
                  setElementHidden(activeContainer,true);
                  pauseAllVideosInFrame();
                }
                if(window.ResizeObserver&&!resizeObs){
                  try{
                    resizeObs=new ResizeObserver(function(){scheduleRectSync();});
                  }catch(e){}
                }
                if(resizeObs){
                  try{resizeObs.disconnect();resizeObs.observe(activeContainer);}catch(e){}
                }
                emitRectForElement(activeContainer);
              }

              function scheduleRectSync(){
                if(!activeContainer)return;
                if(rectSyncRaf)return;
                rectSyncRaf=requestAnimationFrame(function(){
                  rectSyncRaf=0;
                  if(activeContainer&&activeContainer.isConnected){
                    emitRectForElement(activeContainer);
                  }
                });
              }

              if(window===window.top){
                window.__tmLocateAndAttachPlayer=function(scrollIfNeeded){
                  applyCss();
                  var target=activeContainer&&activeContainer.isConnected?activeContainer:findBestFallbackContainer();
                  if(target){
                    if(scrollIfNeeded&&target.getBoundingClientRect){
                      var r=target.getBoundingClientRect();
                      if(r.bottom<=20||r.top>=window.innerHeight-20){
                        try{target.scrollIntoView({block:'center',behavior:'instant'});}catch(e){}
                      }
                    }
                    lastRectKey='';
                    attachContainer(target);
                  }
                  try{
                    var frms=document.querySelectorAll('iframe');
                    for(var i=0;i<frms.length;i++){
                      try{frms[i].contentWindow&&frms[i].contentWindow.postMessage({__tmFindPlayer:true},'*');}catch(e){}
                    }
                  }catch(e){}
                };

                window.__tmSetBypassHijack=function(bypass,autoPlay){
                  window.__tmBypassHijackLocal=!!bypass;
                  if(bypass){
                    window.__tmInlineActiveLocal=false;
                    if(activeContainer)setElementHidden(activeContainer,false);
                    var hidden=document.querySelectorAll('.__tm-inline-hidden');
                    for(var i=0;i<hidden.length;i++)setElementHidden(hidden[i],false);
                    if(autoPlay){
                      try{
                        var vs=document.querySelectorAll('video');
                        for(var k=0;k<vs.length;k++){
                          if(isMainPlayableVideo(vs[k])){
                            vs[k].muted=false;
                            origPlay.call(vs[k]);
                          }
                        }
                      }catch(e){}
                    }
                  }
                  try{
                    var frms=document.querySelectorAll('iframe');
                    for(var j=0;j<frms.length;j++){
                      try{frms[j].contentWindow&&frms[j].contentWindow.postMessage({__tmBypassHijack:!!bypass,autoPlay:!!autoPlay},'*');}catch(e){}
                    }
                  }catch(e){}
                };

                window.__tmSetInlinePlayerActive=function(active){
                  window.__tmInlineActiveLocal=!!active;
                  applyCss();
                  if(active){
                    pauseAllVideosInFrame();
                    if(!activeContainer||!activeContainer.isConnected){
                      activeContainer=findBestFallbackContainer();
                    }
                    if(activeContainer){
                      setElementHidden(activeContainer,true);
                      lastRectKey='';
                      attachContainer(activeContainer);
                    }
                  } else {
                    if(activeContainer)setElementHidden(activeContainer,false);
                    var hidden=document.querySelectorAll('.__tm-inline-hidden');
                    for(var i=0;i<hidden.length;i++)setElementHidden(hidden[i],false);
                    lastRectKey='';
                  }
                  try{
                    var frms=document.querySelectorAll('iframe');
                    for(var j=0;j<frms.length;j++){
                      try{frms[j].contentWindow&&frms[j].contentWindow.postMessage({__tmSetInlineActive:!!active},'*');}catch(e){}
                    }
                  }catch(e){}
                };
              }

              function _relaySendResult(reqId,status,ct,cr,totalLen,b64,err){
                try{
                  if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.onRelayFetchResult){
                    TMPlayerBrowserBridge.onRelayFetchResult(reqId,status,ct||'',cr||'',totalLen,b64||'',err||'');
                    return;
                  }
                }catch(e){}
                try{
                  if(window!==window.top){
                    window.top.postMessage({__tmRelayFetchRes:true,reqId:reqId,status:status,ct:ct||'',cr:cr||'',totalLen:totalLen,b64:b64||'',err:err||''},'*');
                  }
                }catch(e){}
              }

              function _relayDoFetch(reqId,url,rangeHeader,onFailFallback){
                function encodeAndSend(res){
                  var ct=res.headers.get('content-type')||'';
                  var cr=res.headers.get('content-range')||'';
                  var cl=parseInt(res.headers.get('content-length')||'-1',10);
                  return res.arrayBuffer().then(function(ab){
                    var bytes=new Uint8Array(ab);
                    var chunks=[];
                    for(var i=0;i<bytes.length;i+=0x4000){
                      chunks.push(String.fromCharCode.apply(null,bytes.subarray(i,i+0x4000)));
                    }
                    var b64=btoa(chunks.join(''));
                    _relaySendResult(reqId,res.status,ct,cr,isNaN(cl)?bytes.length:cl,b64,'');
                  });
                }
                function runFetch(cred){
                  var opts={method:'GET',credentials:cred};
                  if(rangeHeader)opts.headers={'Range':rangeHeader};
                  return fetch(url,opts);
                }
                function finishHttpErr(st,ct,cr){
                  if(onFailFallback){
                    onFailFallback('HTTP '+st,st,ct||'',cr||'');
                    return;
                  }
                  _relaySendResult(reqId,st,ct||'',cr||'',-1,'','HTTP '+st);
                }
                try{
                  runFetch('same-origin').then(function(res){
                    if(res.status===401||res.status===403){
                      return runFetch('include').then(function(res2){
                        if(!res2.ok){
                          finishHttpErr(res2.status,res2.headers.get('content-type')||'',res2.headers.get('content-range')||'');
                          return;
                        }
                        return encodeAndSend(res2);
                      },function(){
                        finishHttpErr(res.status,res.headers.get('content-type')||'',res.headers.get('content-range')||'');
                      });
                    }
                    if(!res.ok){
                      finishHttpErr(res.status,res.headers.get('content-type')||'',res.headers.get('content-range')||'');
                      return;
                    }
                    return encodeAndSend(res);
                  }).catch(function(err){
                    return runFetch('omit').then(function(res3){
                      if(!res3.ok){
                        finishHttpErr(res3.status,res3.headers.get('content-type')||'',res3.headers.get('content-range')||'');
                        return;
                      }
                      return encodeAndSend(res3);
                    },function(err2){
                      if(onFailFallback){
                        onFailFallback(String(err2||err||'fetch_error'),0,'','');
                      } else {
                        _relaySendResult(reqId,0,'','',-1,'',String(err2||err||'fetch_error'));
                      }
                    });
                  });
                }catch(e){
                  if(onFailFallback)onFailFallback(String(e||'fetch_throw'),0,'','');
                  else _relaySendResult(reqId,0,'','',-1,'',String(e||'fetch_throw'));
                }
              }

              if(window===window.top){
                var _relayClaimed={};
                var _relayRemaining={};
                var _relayBestErr={};
                function _dispatchRelayToIframes(reqId,url,rangeHeader,errMsg,errStatus,errCt,errCr){
                  var frms=document.querySelectorAll('iframe');
                  var cands=[];
                  for(var k=0;k<frms.length;k++){
                    try{
                      var sr=(frms[k].getAttribute('src')||'').toLowerCase();
                      if(sr&&/(doubleclick|googlesyndication|exoclick|magsrv|nettrck|trafs|tscprts|adsterra|chaturbate|stripchat|bongacams)/i.test(sr))continue;
                      var fr=frms[k].getBoundingClientRect();
                      if(fr.width<120||fr.height<70)continue;
                      if(frms[k].contentWindow)cands.push(frms[k]);
                    }catch(e){}
                  }
                  if(cands.length===0){
                    _relaySendResult(reqId,errStatus||0,errCt||'',errCr||'',-1,'',errMsg||'no_relay_frame');
                    return;
                  }
                  _relayRemaining[reqId]=cands.length;
                  if(errStatus>0){
                    _relayBestErr[reqId]={reqId:reqId,status:errStatus,ct:errCt||'',cr:errCr||'',totalLen:-1,b64:'',err:errMsg||('HTTP '+errStatus)};
                  }
                  for(var j=0;j<cands.length;j++){
                    try{
                      cands[j].contentWindow.postMessage({
                        __tmRelayFetchForce:true,
                        reqId:reqId,
                        url:url,
                        rangeHeader:rangeHeader||''
                      },'*');
                    }catch(e){
                      _relayRemaining[reqId]--;
                    }
                  }
                  if(_relayRemaining[reqId]<=0){
                    delete _relayRemaining[reqId];
                    delete _relayBestErr[reqId];
                    _relaySendResult(reqId,errStatus||0,errCt||'',errCr||'',-1,'',errMsg||'frame_post_err');
                  }
                }
                window.__tmRelayFetch=function(reqId,url,rangeHeader,targetReferer){
                  var targetHost='';
                  try{if(targetReferer)targetHost=new URL(targetReferer).host.toLowerCase();}catch(e){}
                  var topHost=String(location.host||'').toLowerCase();
                  var activeFrm=(activeContainer&&activeContainer.tagName==='IFRAME')
                    ? activeContainer
                    : (activeContainer&&activeContainer.querySelector?activeContainer.querySelector('iframe'):null);
                  var isActiveIframe=!!(activeFrm&&activeFrm.contentWindow);
                  if(isActiveIframe&&(!targetHost||targetHost===topHost)){
                    _relayClaimed[reqId]=true;
                    try{
                      activeFrm.contentWindow.postMessage({
                        __tmRelayFetchForce:true,
                        reqId:reqId,
                        url:url,
                        rangeHeader:rangeHeader||''
                      },'*');
                      return;
                    }catch(e){delete _relayClaimed[reqId];}
                  }
                  if((!targetHost||targetHost===topHost)&&!isActiveIframe){
                    _relayDoFetch(reqId,url,rangeHeader,function(errMsg,errSt,errCt,errCr){
                      _dispatchRelayToIframes(reqId,url,rangeHeader,errMsg,errSt,errCt,errCr);
                    });
                    return;
                  }
                  var frms=document.querySelectorAll('iframe');
                  if(frms.length===0){
                    _relayDoFetch(reqId,url,rangeHeader);
                    return;
                  }
                  for(var i=0;i<frms.length;i++){
                    try{
                      frms[i].contentWindow&&frms[i].contentWindow.postMessage({
                        __tmRelayFetchReq:true,
                        reqId:reqId,
                        url:url,
                        rangeHeader:rangeHeader||'',
                        targetHost:targetHost
                      },'*');
                    }catch(e){}
                  }
                  setTimeout(function(){
                    if(_relayClaimed[reqId]){
                      delete _relayClaimed[reqId];
                      return;
                    }
                    if(isActiveIframe){
                      try{
                        _relayClaimed[reqId]=true;
                        activeFrm.contentWindow.postMessage({
                          __tmRelayFetchForce:true,
                          reqId:reqId,
                          url:url,
                          rangeHeader:rangeHeader||''
                        },'*');
                        return;
                      }catch(e){delete _relayClaimed[reqId];}
                    }
                    _relayDoFetch(reqId,url,rangeHeader,function(errMsg,errSt,errCt,errCr){
                      _dispatchRelayToIframes(reqId,url,rangeHeader,errMsg,errSt,errCt,errCr);
                    });
                  },220);
                };
              }

              window.addEventListener('message',function(ev){
                var d=ev&&ev.data;
                if(!d||typeof d!=='object')return;
                if(d.__tmRelayClaim&&window===window.top){
                  _relayClaimed[d.reqId]=true;
                  return;
                }
                if(d.__tmRelayFetchRes&&window===window.top){
                  var ok=d.status>=200&&d.status<300;
                  if(!ok&&_relayRemaining[d.reqId]>1){
                    _relayRemaining[d.reqId]--;
                    if(d.status>0&&(!_relayBestErr[d.reqId]||_relayBestErr[d.reqId].status<=0)){
                      _relayBestErr[d.reqId]=d;
                    }
                    return;
                  }
                  var finalRes=d;
                  if(!ok&&(!d.status||d.status<=0)&&_relayBestErr[d.reqId]){
                    finalRes=_relayBestErr[d.reqId];
                  }
                  delete _relayRemaining[d.reqId];
                  delete _relayBestErr[d.reqId];
                  _relaySendResult(finalRes.reqId,finalRes.status,finalRes.ct,finalRes.cr,finalRes.totalLen,finalRes.b64,finalRes.err);
                  return;
                }
                if(d.__tmRelayFetchForce&&window!==window.top){
                  _relayDoFetch(d.reqId,d.url,d.rangeHeader);
                  return;
                }
                if(d.__tmRelayFetchReq&&window!==window.top){
                  var myHost=String(location.host||'').toLowerCase();
                  if(d.targetHost&&myHost===d.targetHost){
                    try{window.top.postMessage({__tmRelayClaim:true,reqId:d.reqId},'*');}catch(e){}
                    _relayDoFetch(d.reqId,d.url,d.rangeHeader);
                    return;
                  }
                  var subR=document.querySelectorAll('iframe');
                  for(var rIdx=0;rIdx<subR.length;rIdx++){
                    try{subR[rIdx].contentWindow&&subR[rIdx].contentWindow.postMessage(d,'*');}catch(e){}
                  }
                  return;
                }
                if(d.__tmPlayerRect){
                  var frms=document.querySelectorAll('iframe');
                  var srcFrame=null;
                  for(var i=0;i<frms.length;i++){
                    if(frms[i].contentWindow===ev.source){srcFrame=frms[i];break;}
                  }
                  if(srcFrame){
                    attachContainer(srcFrame);
                  }
                  return;
                }
                if(d.__tmFindPlayer){
                  var v=findBestFallbackContainer();
                  if(v)attachContainer(v);
                  try{
                    var sub=document.querySelectorAll('iframe');
                    for(var k=0;k<sub.length;k++){
                      sub[k].contentWindow&&sub[k].contentWindow.postMessage({__tmFindPlayer:true},'*');
                    }
                  }catch(e){}
                  return;
                }
                if(typeof d.__tmBypassHijack==='boolean'){
                  window.__tmBypassHijackLocal=d.__tmBypassHijack;
                  if(d.__tmBypassHijack){
                    window.__tmInlineActiveLocal=false;
                    if(activeContainer)setElementHidden(activeContainer,false);
                    var h2=document.querySelectorAll('.__tm-inline-hidden');
                    for(var p=0;p<h2.length;p++)setElementHidden(h2[p],false);
                    if(d.autoPlay){
                      try{
                        var vs2=document.querySelectorAll('video');
                        for(var q=0;q<vs2.length;q++){
                          if(isMainPlayableVideo(vs2[q])){
                            vs2[q].muted=false;
                            origPlay.call(vs2[q]);
                          }
                        }
                      }catch(e){}
                    }
                  }
                  try{
                    var sub3=document.querySelectorAll('iframe');
                    for(var r=0;r<sub3.length;r++){
                      sub3[r].contentWindow&&sub3[r].contentWindow.postMessage({__tmBypassHijack:d.__tmBypassHijack,autoPlay:!!d.autoPlay},'*');
                    }
                  }catch(e){}
                  return;
                }
                if(typeof d.__tmSetInlineActive==='boolean'){
                  window.__tmInlineActiveLocal=d.__tmSetInlineActive;
                  applyCss();
                  if(d.__tmSetInlineActive){
                    pauseAllVideosInFrame();
                    if(!activeContainer||!activeContainer.isConnected)activeContainer=findBestFallbackContainer();
                    if(activeContainer)setElementHidden(activeContainer,true);
                  } else {
                    if(activeContainer)setElementHidden(activeContainer,false);
                    var hs=document.querySelectorAll('.__tm-inline-hidden');
                    for(var m=0;m<hs.length;m++)setElementHidden(hs[m],false);
                  }
                  try{
                    var sub2=document.querySelectorAll('iframe');
                    for(var n=0;n<sub2.length;n++){
                      sub2[n].contentWindow&&sub2[n].contentWindow.postMessage({__tmSetInlineActive:d.__tmSetInlineActive},'*');
                    }
                  }catch(e){}
                }
              });

              window.addEventListener('scroll',scheduleRectSync,{passive:true,capture:true});
              document.addEventListener('scroll',scheduleRectSync,{passive:true,capture:true});
              window.addEventListener('resize',scheduleRectSync,{passive:true});
              if(window.visualViewport){
                try{
                  window.visualViewport.addEventListener('scroll',scheduleRectSync,{passive:true});
                  window.visualViewport.addEventListener('resize',scheduleRectSync,{passive:true});
                }catch(e){}
              }

              var origPause=HTMLMediaElement.prototype.pause;
              var origPlay=HTMLMediaElement.prototype.play;
              var lastHijackAt=0;

              function notifyAppPlayer(u,q,thumb){
                try{
                  if(window.TMPlayerBrowserBridge&&TMPlayerBrowserBridge.onVideoPlayRequested){
                    TMPlayerBrowserBridge.onVideoPlayRequested(u||'',document.title||'',q,'',String(location.href||''),String(thumb||''));
                    return true;
                  }
                }catch(e){}
                return false;
              }

              function hijackVideoPlay(el){
                if(!el||el.tagName!=='VIDEO')return false;
                if(window.__tmBypassHijackLocal)return false;
                if(isInlineActive()){
                  try{origPause.call(el);el.muted=true;}catch(e){}
                  var c=findPlayerContainer(el);
                  if(c)attachContainer(c);
                  return true;
                }
                if(!isHijackOn())return false;
                if(!isMainPlayableVideo(el))return false;
                extractPlayerLibrarySources();
                var cont=findPlayerContainer(el);
                if(cont)attachContainer(cont);
                var u=bestUrlForElement(el);
                var q=el.videoHeight?(el.videoHeight+'p'):'';
                var th=extractThumbnail(el);
                if(u)reportVideo(u,q,'',true,th);
                var now=Date.now();
                if(now-lastHijackAt<1800)return true;
                lastHijackAt=now;
                if(u){
                  try{origPause.call(el);el.muted=true;}catch(e){}
                  if(cont)setElementHidden(cont,true);
                  return notifyAppPlayer(u,q,th);
                } else {
                  // MSE/blob stream (e.g., HLS.js/JWPlayer): mute and briefly wait for .m3u8 fetch before pausing
                  try{el.muted=true;}catch(e){}
                  setTimeout(function(){
                    try{origPause.call(el);el.muted=true;}catch(e){}
                    if(cont)setElementHidden(cont,true);
                    extractPlayerLibrarySources();
                    var u2=bestUrlForElement(el);
                    var th2=extractThumbnail(el);
                    if(u2)reportVideo(u2,q,'',true,th2);
                    notifyAppPlayer(u2||'',q,th2);
                  }, 420);
                  return false;
                }
              }

              try{
                HTMLMediaElement.prototype.play=function(){
                  if(this&&this.tagName==='VIDEO'){
                    var blocked=hijackVideoPlay(this);
                    if(blocked)return Promise.resolve();
                  }
                  return origPlay.apply(this,arguments);
                };
              }catch(e){}

              document.addEventListener('play',function(ev){
                var t=ev&&ev.target;
                if(t&&t.tagName==='VIDEO')hijackVideoPlay(t);
              },true);

              document.addEventListener('playing',function(ev){
                var t=ev&&ev.target;
                if(t&&t.tagName==='VIDEO')hijackVideoPlay(t);
              },true);

              function scanDom(){
                applyCss();
                purgeAds();
                extractPlayerLibrarySources();
                try{
                  var vids=document.querySelectorAll('video');
                  for(var i=0;i<vids.length;i++){
                    var el=vids[i];
                    if(!isMainPlayableVideo(el))continue;
                    var u=bestUrlForElement(el);
                    var l=el.getAttribute('label')||el.getAttribute('size')||(el.videoHeight?el.videoHeight+'p':'');
                    if(u)reportVideo(u,l,'',true,extractThumbnail(el));
                    var cont=findPlayerContainer(el);
                    if(cont)attachContainer(cont);
                  }
                }catch(e){}
              }

              window.__tmScanDom=function(){seen={};scanDom();};
              if(document.readyState==='loading'){
                document.addEventListener('DOMContentLoaded',scanDom);
              } else {
                scanDom();
              }
              try{
                var mo=new MutationObserver(function(){scanDom();});
                mo.observe(document.documentElement||document,{childList:true,subtree:true,attributes:true,attributeFilter:['src','data-src']});
              }catch(e){}

              try{
                var origFetch=window.fetch;
                if(origFetch){
                  window.fetch=function(input,init){
                    var reqUrl=typeof input==='string'?input:(input&&input.url)||'';
                    var p=origFetch.apply(this,arguments);
                    if(p&&p.then&&reqUrl&&!segRe.test(reqUrl)){
                      p.then(function(res){
                        try{
                          if(!res||(res.status&&res.status>=400))return;
                          var ct=(res.headers&&res.headers.get&&res.headers.get('content-type'))||'';
                          var finalUrl=res.url||reqUrl;
                          if(/(mpegurl|m3u8|dash\+xml|video\/)/i.test(ct)){
                            reportVideo(finalUrl,'',ct,false);
                          } else {
                            reportVideo(finalUrl,'','',false);
                          }
                        }catch(e){}
                      },function(){});
                    }
                    return p;
                  };
                }
              }catch(e){}

              try{
                var origOpen=XMLHttpRequest.prototype.open;
                var origSend=XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open=function(method,url){
                  this.__tmReqUrl=String(url||'');
                  return origOpen.apply(this,arguments);
                };
                XMLHttpRequest.prototype.send=function(){
                  var xhr=this;
                  try{
                    if(!xhr.__tmHookedLoad){
                      xhr.__tmHookedLoad=true;
                      xhr.addEventListener('readystatechange',function(){
                        if(xhr.readyState!==4)return;
                        try{
                          if(xhr.status&&xhr.status>=400)return;
                          var u=xhr.responseURL||xhr.__tmReqUrl||'';
                          if(!u||segRe.test(u))return;
                          var ct=xhr.getResponseHeader('content-type')||'';
                          if(/(mpegurl|m3u8|dash\+xml|video\/)/i.test(ct)){
                            reportVideo(u,'',ct,false);
                          } else if((!xhr.responseType||xhr.responseType==='text')&&xhr.responseText&&xhr.responseText.slice(0,16).indexOf('#EXTM3U')===0){
                            reportVideo(u,'','application/vnd.apple.mpegurl',false);
                          } else {
                            reportVideo(u,'','',false);
                          }
                        }catch(e){}
                      });
                    }
                  }catch(e){}
                  return origSend.apply(this,arguments);
                };
              }catch(e){}
            })();
        """.trimIndent()
    }
}
