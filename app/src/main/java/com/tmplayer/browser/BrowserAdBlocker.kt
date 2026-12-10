package com.tmplayer.browser

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Bộ chặn quảng cáo, tracker, popunder & trình bắt link video đa tầng cho Browser tab.
 */
object BrowserAdBlocker {

    private val EMPTY_RESPONSE_BYTES = ByteArray(0)

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(EMPTY_RESPONSE_BYTES))

    private val AD_DOMAINS = hashSetOf(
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
        "exponential.com",
        "facebook.net",
        "connect.facebook.net",
        "flurry.com",
        "hilltopads.net",
        "hotjar.com",
        "indexww.com",
        "inmobi.com",
        "ironSource.com",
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
        "realsrv.com",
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
        "tribalfusion.com",
        "tsyndicate.com",
        "turn.com",
        "undertone.com",
        "unityads.unity3d.com",
        "vungle.com",
        "yandex.ru",
        "mc.yandex.ru",
        "yieldmo.com",
        "zemanta.com",
        // Popups / Streaming / Adult / Betting ad networks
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
        "jsecoin.com",
        "histats.com",
        "whos.amung.us",
        "acscdn.com",
        "dtscout.com",
        "al5sm.com",
        "d3iz6lralvg779.cloudfront.net",
        "pushwhy.com",
        "pushame.com",
        "notifpush.com",
        "galaksion.com",
        "richpush.co",
        "richads.com",
        "evadav.com",
        "rollerads.com",
        "onlinesbxs.com",
        "tsyndicate.com",
        "trafficstars.com",
        "plugrush.com",
        "ero-advertising.com",
        "exdynsrv.com",
        "syndication.exdynsrv.com",
        "a.magsrv.com",
        "s.magsrv.com",
        "a.pemsrv.com",
        "s.pemsrv.com"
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
        "juicyads",
        "trafficjunky",
        "adsterra",
        "admaven",
        "clickadu",
        "hilltopads",
        "monetag",
        "admicro",
        "pagead",
        "analytics",
        "telemetry",
        "tracker."
    )

    private val AD_PATH_REGEX = Regex(
        """/(?:pagead|adserver|popunder|vast\.xml|vmap\.xml|prebid|adsense|adframe|adx/|advert/|sponsor(?:ed)?[-_]ads?)(?:[/?#.]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val MEDIA_URL_REGEX = Regex(
        """\.(?:m3u8|mpd|mp4|m4v|webm|mkv|mov|flv|avi)(?:[?#]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val IGNORED_SEGMENT_REGEX = Regex(
        """\.(?:ts|m4s|aac|vtt|srt|png|jpe?g|gif|webp|css|js|woff2?|svg|ico|json)(?:[?#]|$)""",
        RegexOption.IGNORE_CASE
    )

    fun isAdUrl(url: String, pageHost: String = ""): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.trim() ?: return false
        if (host.isBlank()) return false

        // Never block video segments or manifest URLs on first-party or video CDNs unless clearly an ad domain
        if (isDomainMatch(host)) return true

        // Allow same-domain resources unless explicit ad path
        val sameOrigin = pageHost.isNotBlank() && (host == pageHost || host.endsWith(".$pageHost"))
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
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank()) return false
        if (isAdUrl(targetUrl, currentPageHost)) return true
        return false
    }

    private fun isDomainMatch(host: String): Boolean {
        if (host in AD_DOMAINS) return true
        var idx = host.indexOf('.')
        while (idx > 0 && idx < host.length - 1) {
            val parent = host.substring(idx + 1)
            if (parent in AD_DOMAINS) return true
            idx = host.indexOf('.', idx + 1)
        }
        return false
    }

    fun looksLikePlayableVideoUrl(url: String, mimeType: String = ""): Boolean {
        if (url.isBlank() || url.startsWith("blob:", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) {
            return false
        }
        if (isAdUrl(url)) return false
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
            lower.contains("/hls/") && lower.contains("m3u8")
        ) {
            return true
        }
        return false
    }

    fun buildCosmeticAndSnifferJs(adBlockEnabled: Boolean, darkWebEnabled: Boolean): String {
        val darkCss = if (darkWebEnabled) {
            "html{filter:invert(0.92) hue-rotate(180deg)!important;background:#111!important;}img,video,picture,canvas,iframe,[style*='background-image']{filter:invert(1) hue-rotate(180deg)!important;}"
        } else ""
        val adCss = if (adBlockEnabled) {
            """
            ins.adsbygoogle,.adsbygoogle,[id^="google_ads"],[id*="taboola"],[id*="outbrain"],
            [class*="ad-banner"],[class*="ads-banner"],[class*="popup-ad"],[class*="floating-ad"],
            [class*="sticky-ad"],[id*="popunder"],[id*="ad_overlay"],iframe[src*="doubleclick"],
            iframe[src*="googlesyndication"],iframe[src*="adsterra"],iframe[src*="exoclick"],
            a[href*="doubleclick.net"],a[href*="popads.net"],a[href*="adsterra"]
            {display:none!important;visibility:hidden!important;height:0!important;width:0!important;pointer-events:none!important;}
            """.trimIndent()
        } else ""

        return """
            (function(){
              if(window.__tmBrowserInjected)return;
              window.__tmBrowserInjected=true;
              var styleId='__tm_browser_css';
              var css=`$adCss $darkCss`;
              if(css.trim()&&!document.getElementById(styleId)){
                var st=document.createElement('style');
                st.id=styleId;
                st.textContent=css;
                (document.head||document.documentElement).appendChild(st);
              }
              ${if (adBlockEnabled) """
              try{
                window.open=function(u){
                  try{if(window.TMPlayerBrowserBridge){TMPlayerBrowserBridge.onAdBlocked(String(u||'popup'));}}catch(e){}
                  return null;
                };
              }catch(e){}
              """ else ""}
              var seen={};
              function reportVideo(u,q,m){
                if(!u||typeof u!=='string')return;
                u=u.trim();
                if(!u||u.indexOf('blob:')===0||u.indexOf('data:')===0)return;
                if(seen[u])return;
                if(!/\.(m3u8|mp4|mpd|webm|mkv|mov)(\?|#|$)/i.test(u)&&u.indexOf('videoplayback')<0&&!(m&&m.indexOf('video/')===0))return;
                seen[u]=true;
                try{
                  if(window.TMPlayerBrowserBridge){
                    TMPlayerBrowserBridge.onVideoDetected(u,document.title||'',String(q||''),String(m||''));
                  }
                }catch(e){}
              }
              function scanDom(){
                try{
                  var vids=document.querySelectorAll('video,source');
                  for(var i=0;i<vids.length;i++){
                    var el=vids[i];
                    var s=el.currentSrc||el.src||el.getAttribute('src')||el.getAttribute('data-src');
                    var t=el.getAttribute('type')||'';
                    var l=el.getAttribute('label')||el.getAttribute('size')||(el.videoHeight?el.videoHeight+'p':'');
                    if(s)reportVideo(s,l,t);
                  }
                }catch(e){}
              }
              scanDom();
              try{
                var mo=new MutationObserver(function(){scanDom();});
                mo.observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['src','data-src']});
              }catch(e){}
              try{
                var origFetch=window.fetch;
                if(origFetch){
                  window.fetch=function(input,init){
                    try{
                      var url=typeof input==='string'?input:(input&&input.url)||'';
                      reportVideo(url,'','');
                    }catch(e){}
                    return origFetch.apply(this,arguments);
                  };
                }
              }catch(e){}
              try{
                var origOpen=XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open=function(method,url){
                  try{reportVideo(String(url||''),'','');}catch(e){}
                  return origOpen.apply(this,arguments);
                };
              }catch(e){}
            })();
        """.trimIndent()
    }
}
