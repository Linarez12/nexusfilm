package com.osbin.butaca.util

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.media3.common.MimeTypes
import com.osbin.butaca.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Extrae y verifica enlaces directos (.m3u8, .mp4, .mpd y manifiestos HLS disfrazados)
 * desde iframes/embeds usando WebView + bloqueo de publicidad + sonda HTTP de verificación.
 */
object IframeStreamExtractor {
    private const val TAG = "IframeExtractor"
    private const val TIMEOUT_MS = 13_000L
    private const val MIN_MP4_BYTES = 10_000_000L
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val headlessSlot = Semaphore(1)

    private val probeOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }

    val playerOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    data class ExtractedStream(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val subtitles: List<String> = emptyList(),
        val mimeType: String? = null,
    )

    sealed interface HeadlessOutcome {
        data class Stream(val stream: ExtractedStream) : HeadlessOutcome
        data class VerificationRequired(val reason: String) : HeadlessOutcome
        data object NotFound : HeadlessOutcome
    }

    /**
     * Detecta señales explícitas de verificación humana / antibot / CAPTCHA sin asumir que cualquier 403/503 lo es.
     * No intenta evadir ni resolver CAPTCHAs.
     */
    fun detectAntibotChallenge(url: String, html: String, statusCode: Int = 200): String? {
        val lowerUrl = url.lowercase()
        val lowerHtml = html.lowercase()
        val hasChallengeUrl = lowerUrl.contains("challenges.cloudflare.com") ||
            lowerUrl.contains("/cdn-cgi/challenge-platform") ||
            lowerUrl.contains("hcaptcha.com") ||
            lowerUrl.contains("recaptcha")
        val hasChallengeMarkers = lowerHtml.contains("cf-turnstile") ||
            lowerHtml.contains("cf-challenge") ||
            lowerHtml.contains("challenge-platform") ||
            lowerHtml.contains("g-recaptcha") ||
            lowerHtml.contains("h-captcha") ||
            lowerHtml.contains("verify you are human") ||
            lowerHtml.contains("are you a human") ||
            lowerHtml.contains("i am not a robot") ||
            lowerHtml.contains("no soy un robot") ||
            lowerHtml.contains("complete the security check") ||
            (lowerHtml.contains("just a moment") && (statusCode == 403 || statusCode == 503 || lowerHtml.contains("cloudflare")))
        return if (hasChallengeUrl || hasChallengeMarkers) {
            "Requiere verificación humana (CAPTCHA / antibot)"
        } else {
            null
        }
    }

    private fun logD(msg: String) {
        runCatching { Log.d(TAG, msg) }
    }

    val AD_DOMAINS = listOf(
        "doubleclick.net", "2mdn.net", "googleadservices.com", "googlesyndication.com",
        "google-analytics.com", "imasdk.googleapis.com", "securepubads", "pubads", "gampad",
        "adservice", "popads.net", "popcash.net", "propellerads.com", "adsterra.com",
        "exoclick.com", "juicyads.com", "yllix.com", "trafficstars.com", "plugrush.com",
        "scorecardresearch.com", "taboola.com", "outbrain.com", "omg10.com",
        "effectivegatecpm.com", "surefootedimplement.com", "bet365.com", "1xbet.com",
        "shorte.st", "adf.ly", "ad-maven.com", "monetag.com", "deloplen.com",
        "adskeeper.co.uk", "mgid.com", "clickadu.com", "hilltopads.com", "zeropark.com",
        "onclickads.net", "revenuehits.com", "buttingtempter.click", "xadsmart.com",
        "oundhertobeconsist.org", "vidoomy", "oyo4d.com", "adform", "adnxs", "popunder",
        "ukankingwithea.com", "antsyunboned.com", "innovid.com", "springserve",
        "teads.tv", "spotxchange.com", "spotx.tv", "criteo.com", "pubmatic.com",
        "rubiconproject.com", "tremorhub.com", "unrulymedia.com", "lkqd.net",
        "i.doodcdn.io/ads", "/ads/ad.js", "/push_open/", "acscdn.com", "amgload.net",
        "protrafficpromoter", "realsrv.com", "tsyndicate.com", "twinrdengine.com",
        "onclkds.com", "dtscout.com", "adspyglass", "popmyads", "popunderjs"
    )

    fun shouldBlockMainFrameNavigation(embedUrl: String, targetUrl: String): Boolean {
        if (targetUrl.isBlank() || targetUrl.startsWith("about:", ignoreCase = true)) return false
        if (isAdUrl(targetUrl)) return true
        val targetHost = runCatching { java.net.URI(targetUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (targetHost.isBlank()) return false
        if (targetHost.contains("cloudflare.com") ||
            targetHost.contains("google.com") ||
            targetHost.contains("gstatic.com") ||
            targetHost.contains("hcaptcha.com")
        ) return false
        val embedHost = runCatching { java.net.URI(embedUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (embedHost.isBlank()) return false
        val embedBase = embedHost.split('.').takeLast(2).joinToString(".")
        return !(targetHost == embedHost || targetHost.endsWith(".$embedBase") || targetHost == embedBase)
    }

    private val STREAM_WHITELIST_HOSTS = listOf(
        "streamwish", "filemoon", "vidhide", "fembed", "luluvdoo", "lulustream",
        "embed69", "voe", "dood", "vsembed", "allisonargueworker"
    )

    private val AD_VIDEO_MARKERS = listOf(
        "doubleclick", "2mdn.net", "googlesyndication", "imasdk", "gampad", "pubads",
        "securepubads", "innovid", "springserve", "teads", "spotx", "criteo",
        "pubmatic", "rubiconproject", "franecki.net", "preroll", "pre-roll",
        "/vast", "vast=", "vpaid", "/ads/", "/ad/", "_ad.", "-ad.", "/promo",
        "bumper", "commercial", "sponsor", "amsp", "outstream", "adbreak"
    )

    private val NON_MANIFEST_EXTENSIONS = listOf(
        ".js", ".mjs", ".css", ".svg", ".ico", ".woff", ".woff2", ".ttf", ".eot", ".otf",
        ".html", ".htm", ".xml", ".map", ".ts", ".m4s", ".aac", ".key",
        ".vtt", ".srt", ".ass", ".webp", ".gif"
    )

    private val DISGUISED_HLS_MARKERS = listOf(
        "/hls/", "/hls2/", "/hls3/", "/m3u8/", "master.txt", "playlist.txt", "index.txt",
        "chunklist", "/master", "/playlist", "/manifest", "type=m3u8", "format=hls"
    )

    private val LIKELY_PLAYER_FRAME_MARKERS = listOf(
        "/e/", "/f/", "/tviy", "vsembed", "streamwish", "filemoon", "vidhide",
        "fembed", "luluvdoo", "lulustream", "voe.", "dood", "allisonargueworker", "vimeus", "vimeos"
    )

    fun isLikelyPlayerFrame(url: String): Boolean {
        val lower = url.lowercase()
        if (isAdUrl(lower) || isDirectStreamUrl(lower) || isCandidateForProbe(lower, allowMp4 = true)) return false
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (NON_MANIFEST_EXTENSIONS.any { pathOnly.endsWith(it) } ||
            pathOnly.endsWith(".png") || pathOnly.endsWith(".jpg") || pathOnly.endsWith(".jpeg") || pathOnly.endsWith(".json")
        ) return false
        return LIKELY_PLAYER_FRAME_MARKERS.any { lower.contains(it) }
    }

    fun isAdUrl(url: String): Boolean {
        val lower = url.lowercase()
        val host = lower.substringAfter("://").substringBefore('/')
        if (STREAM_WHITELIST_HOSTS.any { host.contains(it) }) return false
        return AD_DOMAINS.any { lower.contains(it) }
    }

    fun isAdVideoUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (isAdUrl(lower)) return true
        return AD_VIDEO_MARKERS.any { lower.contains(it) }
    }

    fun isHlsOrDashUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (isAdVideoUrl(lower)) return false
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (NON_MANIFEST_EXTENSIONS.any { pathOnly.endsWith(it) } ||
            pathOnly.endsWith(".png") || pathOnly.endsWith(".jpg") || pathOnly.endsWith(".jpeg") || pathOnly.endsWith(".json")
        ) return false

        return pathOnly.endsWith(".m3u8") ||
            pathOnly.endsWith(".mpd") ||
            pathOnly.endsWith(".m3u") ||
            pathOnly.endsWith("master.txt") ||
            pathOnly.endsWith("playlist.txt") ||
            pathOnly.endsWith("index.txt") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mpd?") ||
            lower.contains("type=m3u8") ||
            lower.contains("format=hls") ||
            ((lower.contains("/hls/") || lower.contains("/hls2/") || lower.contains("/hls3/") || lower.contains("/m3u8/")) &&
                (lower.contains("master") || lower.contains("playlist") || lower.contains("index") || lower.contains("manifest") || lower.contains("chunklist")))
    }

    fun isCandidateForProbe(url: String, allowMp4: Boolean = true): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (isAdVideoUrl(lower)) return false
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (NON_MANIFEST_EXTENSIONS.any { pathOnly.endsWith(it) }) return false
        if (isHlsOrDashUrl(lower)) return true
        if (DISGUISED_HLS_MARKERS.any { lower.contains(it) } && !pathOnly.endsWith(".js")) return true
        if (!allowMp4) return false
        return pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mkv") ||
            lower.contains("/get_video")
    }

    fun isDirectStreamUrl(url: String, allowMp4: Boolean = true): Boolean {
        val lower = url.lowercase()
        if (isAdVideoUrl(lower)) return false
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        if (NON_MANIFEST_EXTENSIONS.any { pathOnly.endsWith(it) } ||
            pathOnly.endsWith(".png") || pathOnly.endsWith(".jpg") || pathOnly.endsWith(".jpeg") || pathOnly.endsWith(".json")
        ) return false

        if (isHlsOrDashUrl(lower)) return true
        if (!allowMp4) return false

        return pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mkv")
    }

    private val THUMBNAIL_VTT_MARKERS = listOf(
        "thumb", "thumbs", "thumbnail", "thumbnails", "sprite", "sprites", "storyboard", "preview", "seek"
    )

    fun isSubtitleUrl(url: String): Boolean {
        val lower = url.lowercase().substringBefore('?').substringBefore('#')
        val isSubExt = lower.endsWith(".vtt") ||
            lower.endsWith(".srt") ||
            lower.endsWith(".ass") ||
            lower.endsWith(".ssa") ||
            lower.endsWith(".ttml") ||
            lower.endsWith(".dfxp")
        if (!isSubExt) return false
        val fileName = lower.substringAfterLast('/')
        return THUMBNAIL_VTT_MARKERS.none { fileName.contains(it) }
    }

    fun inferSubtitleMimeType(url: String): String {
        val lower = url.lowercase().substringBefore('?').substringBefore('#')
        return when {
            lower.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
            lower.endsWith(".ass") || lower.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            lower.endsWith(".ttml") || lower.endsWith(".dfxp") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.TEXT_VTT
        }
    }

    fun inferSubtitleLabelAndLang(url: String, index: Int): Pair<String, String> {
        val lower = url.lowercase()
        val langHints = listOf(
            listOf("latino", "lat", "es-mx", "es_mx", "es-419") to ("es" to "Español Latino"),
            listOf("castellano", "es-es", "es_es") to ("es" to "Español España"),
            listOf("espanol", "español", "spanish", "_es.", "-es.", "/es/", "_spa.", "-spa.", ".spa.", ".es.") to ("es" to "Español"),
            listOf("english", "ingles", "_en.", "-en.", "/en/", "_eng.", "-eng.", ".eng.", ".en.") to ("en" to "Inglés"),
            listOf("portuguese", "portugues", "_pt.", "-pt.", "/pt/", "_por.", ".por.", ".pt.") to ("pt" to "Portugués"),
            listOf("french", "frances", "_fr.", "-fr.", "/fr/", ".fre.", ".fr.") to ("fr" to "Francés"),
        )
        for ((markers, info) in langHints) {
            if (markers.any { lower.contains(it) }) {
                return info.second to info.first
            }
        }
        return "Subtítulo ${index + 1}" to "es"
    }

    fun decodeIfNeeded(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            return trimmed
        }
        val urlDecoded = runCatching { URLDecoder.decode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        if (urlDecoded.startsWith("http://", true) || urlDecoded.startsWith("https://", true)) {
            return urlDecoded
        }
        return runCatching {
            val decoded = String(Base64.decode(urlDecoded, Base64.DEFAULT), Charsets.UTF_8)
            if (decoded.startsWith("http://", true) || decoded.startsWith("https://", true)) decoded else urlDecoded
        }.getOrDefault(urlDecoded)
    }

    fun siteBaseOrigin(): String {
        val raw = BuildConfig.SITE_URL.trim()
        return if (raw.startsWith("http") && !raw.contains("tusitio.com", ignoreCase = true)) {
            raw.trimEnd('/') + "/"
        } else {
            "https://embed69.org/"
        }
    }

    fun userAgentFor(url: String): String {
        val lower = url.lowercase()
        return if (lower.contains("vimeus") || lower.contains("vimeos")) {
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        } else {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        }
    }

    val ADBLOCK_AND_EXTRACT_JS = """
        (function() {
            try {
                window.open = function() { return null; };
                try {
                    Object.defineProperty(window, 'onbeforeunload', {
                        get: function() { return null; },
                        set: function() {}
                    });
                } catch(e) {}

                function cleanAds() {
                    var selectors = [
                        '[class*="popup"]', '[id*="popup"]', 'iframe[src*="doubleclick"]',
                        'iframe[src*="adservice"]', '.forced-ads', '#forced-ads', 'div[class^="dood"]',
                        'iframe.sPreload', 'a[target="_blank"][rel*="nofollow"]'
                    ];
                    selectors.forEach(function(s) {
                        try {
                            document.querySelectorAll(s).forEach(function(el) {
                                if (!el.closest('video')) el.style.display = 'none';
                            });
                        } catch(e) {}
                    });
                    document.querySelectorAll('div[style*="z-index"]').forEach(function(el) {
                        try {
                            var cls = (el.className || '').toString().toLowerCase();
                            var id = (el.id || '').toLowerCase();
                            if (cls.indexOf('jw-') !== -1 || cls.indexOf('vjs-') !== -1 || cls.indexOf('plyr') !== -1 || cls.indexOf('art-') !== -1 || cls.indexOf('player') !== -1 || id.indexOf('player') !== -1) return;
                            var z = parseInt(window.getComputedStyle(el).zIndex || '0', 10);
                            if (z > 900 && !el.querySelector('video')) el.style.display = 'none';
                        } catch(e) {}
                    });
                }
                cleanAds();
                setInterval(cleanAds, 1200);

                function isAdLike(u) {
                    var lower = (u || '').toLowerCase();
                    var bad = ['doubleclick', '2mdn.net', 'googlesyndication', 'imasdk', 'gampad', 'pubads', 'innovid', 'springserve', 'teads', 'spotx', 'criteo', 'pubmatic', 'rubiconproject', 'franecki.net', 'preroll', 'pre-roll', '/vast', 'vpaid', '/ads/', '/ad/', '_ad.', '-ad.', 'bumper', 'commercial', 'sponsor', 'amsp'];
                    for (var i = 0; i < bad.length; i++) {
                        if (lower.indexOf(bad[i]) !== -1) return true;
                    }
                    return false;
                }

                function resolveAbsUrl(u) {
                    try {
                        if (!u || typeof u !== 'string') return '';
                        if (u.indexOf('blob:') === 0 || u.indexOf('data:') === 0) return '';
                        return new URL(u, window.location.href).href;
                    } catch(e) {
                        return u || '';
                    }
                }

                function isSubLike(u) {
                    var clean = (u || '').toLowerCase().split('?')[0].split('#')[0];
                    if (!(clean.endsWith('.vtt') || clean.endsWith('.srt') || clean.endsWith('.ass') || clean.endsWith('.ssa') || clean.endsWith('.ttml'))) return false;
                    var fname = clean.substring(clean.lastIndexOf('/') + 1);
                    if (fname.indexOf('thumb') !== -1 || fname.indexOf('sprite') !== -1 || fname.indexOf('storyboard') !== -1 || fname.indexOf('preview') !== -1) return false;
                    return true;
                }

                function report(u, durationSec) {
                    if (!u || typeof u !== 'string') return;
                    var abs = resolveAbsUrl(u);
                    if (!abs || isAdLike(abs)) return;
                    var lower = abs.toLowerCase();
                    var dur = (typeof durationSec === 'number' && !isNaN(durationSec)) ? durationSec : -1;
                    var isLongVideoElement = dur >= 120;
                    if (isLongVideoElement ||
                        lower.indexOf('.m3u8') !== -1 || lower.indexOf('.mpd') !== -1 ||
                        lower.indexOf('master.txt') !== -1 || lower.indexOf('playlist.txt') !== -1 ||
                        lower.indexOf('/hls/') !== -1 || lower.indexOf('/hls2/') !== -1 ||
                        lower.indexOf('/m3u8/') !== -1 || lower.indexOf('.mp4') !== -1) {
                        if (window.NexusBridge && window.NexusBridge.onStreamDetected) {
                            window.NexusBridge.onStreamDetected(abs, window.location.href || '', dur);
                        }
                    }
                    if (isSubLike(abs)) {
                        if (window.NexusBridge && window.NexusBridge.onSubtitleDetected) {
                            window.NexusBridge.onSubtitleDetected(abs);
                        }
                    }
                }

                function isManifestLike(u) {
                    var lower = (u || '').toLowerCase();
                    return lower.indexOf('.m3u8') !== -1 || lower.indexOf('.mpd') !== -1 ||
                        lower.indexOf('master.txt') !== -1 || lower.indexOf('playlist.txt') !== -1 ||
                        lower.indexOf('/hls2/') !== -1 || lower.indexOf('/m3u8/') !== -1 ||
                        lower.indexOf('chunklist') !== -1 ||
                        (lower.indexOf('/hls/') !== -1 && lower.indexOf('.ts') === -1 && lower.indexOf('.js') === -1);
                }

                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(m, u) {
                    if (isManifestLike(u) || isSubLike(u)) {
                        report(u, -1);
                    }
                    return origOpen.apply(this, arguments);
                };

                if (window.fetch) {
                    var origFetch = window.fetch;
                    window.fetch = function(input) {
                        var u = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                        if (isManifestLike(u) || isSubLike(u)) {
                            report(u, -1);
                        }
                        return origFetch.apply(this, arguments);
                    };
                }

                function scanDom() {
                    try {
                        var html = document.documentElement ? document.documentElement.outerHTML : '';
                        var matches = html.match(/https?:\/\/[^\s"'<>\\]+(?:\.(?:m3u8|mpd|vtt|srt|ass|ssa|ttml)|(?:master|playlist)\.txt)[^\s"'<>\\]*/gi);
                        if (matches) matches.forEach(function(m) { report(m, -1); });
                        var relSubMatches = html.match(/["']((?:\/|\.\.?\/)[^"'<>\\]+\.(?:vtt|srt|ass|ssa)(?:\?[^"'<>\\]*)?)["']/gi);
                        if (relSubMatches) {
                            relSubMatches.forEach(function(raw) {
                                report(raw.slice(1, -1), -1);
                            });
                        }
                        document.querySelectorAll('video, source').forEach(function(el) {
                            if (el.closest('[class*="ima"], [id*="ima"], [class*="ad-"], [class*="ads-"], .jw-flag-ads, .vjs-ad-playing, [data-ad]')) return;
                            var videoEl = el.tagName === 'VIDEO' ? el : el.closest('video');
                            var dur = videoEl && typeof videoEl.duration === 'number' ? videoEl.duration : -1;
                            var src = el.currentSrc || el.src || el.getAttribute('src');
                            if (src) report(src, dur);
                        });
                        document.querySelectorAll('track').forEach(function(t) {
                            var s = t.src || t.getAttribute('src');
                            if (s) report(s, -1);
                        });
                        if (typeof window.jwplayer === 'function') {
                            try {
                                var jw = window.jwplayer();
                                var caps = jw && jw.getCaptionsList ? jw.getCaptionsList() : null;
                                if (Array.isArray(caps)) {
                                    caps.forEach(function(c) {
                                        if (c && c.file) report(c.file, -1);
                                        if (c && c.id && isSubLike(c.id)) report(c.id, -1);
                                    });
                                }
                                var plItem = jw && jw.getPlaylistItem ? jw.getPlaylistItem() : null;
                                if (plItem && Array.isArray(plItem.tracks)) {
                                    plItem.tracks.forEach(function(t) {
                                        if (t && t.file) report(t.file, -1);
                                    });
                                }
                            } catch(e) {}
                        }
                    } catch(e) {}
                }
                scanDom();
                setInterval(scanDom, 1500);

                function tryPlayClick() {
                    try {
                        var playing = document.querySelector('video');
                        if (playing && !playing.paused && !playing.ended) return;
                    } catch(e) {}
                    var selectors = ['.jw-display-icon-container', '.jw-icon-display', '.vjs-big-play-button', 'button', '.play-button', '.play-btn', '.btn-play', '[class*="play"]', '[id*="play"]', '[data-play]'];
                    for (var s = 0; s < selectors.length; s++) {
                        var els = document.querySelectorAll(selectors[s]);
                        for (var i = 0; i < els.length; i++) {
                            var el = els[i];
                            var txt = (el.textContent || '').toLowerCase();
                            var cls = (el.className || '').toString().toLowerCase();
                            if (cls.indexOf('jw-icon-playback') !== -1) continue;
                            var isPlayerBtn = cls.indexOf('jw-icon') !== -1 || cls.indexOf('jw-display') !== -1 || cls.indexOf('vjs-big-play') !== -1;
                            if ((el.offsetParent !== null || isPlayerBtn) && (isPlayerBtn || txt.includes('play') || txt.includes('reproducir') || txt.includes('▶') || cls.includes('play'))) {
                                try { el.click(); return; } catch(e) {}
                            }
                        }
                    }
                    try {
                        var v = document.querySelector('video');
                        if (v && v.paused && v.play) v.play().catch(function(){});
                    } catch(e) {}
                }
                [600, 1800, 3500].forEach(function(ms) { setTimeout(tryPlayClick, ms); });
            } catch(e) {}
        })();
    """.trimIndent()

    /**
     * Silencia exclusivamente el WebView headless (HTMLMediaElement y AudioContext)
     * para evitar reproducción de audio en segundo plano sin afectar Media3 ni EmbedPlayer visible.
     */
    val HEADLESS_MUTE_JS = """
        (function() {
            try {
                function muteMedia(el) {
                    if (!el) return;
                    try {
                        el.muted = true;
                        el.defaultMuted = true;
                        el.volume = 0;
                        if (!el.__butacaMuteHooked) {
                            el.__butacaMuteHooked = true;
                            el.addEventListener('volumechange', function() {
                                if (!el.muted || el.volume !== 0) {
                                    el.muted = true;
                                    el.volume = 0;
                                }
                            }, true);
                            el.addEventListener('play', function() {
                                el.muted = true;
                                el.volume = 0;
                            }, true);
                        }
                    } catch(e) {}
                }
                document.querySelectorAll('video, audio').forEach(muteMedia);
                if (typeof HTMLMediaElement !== 'undefined' && HTMLMediaElement.prototype && !HTMLMediaElement.prototype.__butacaSilentPlay) {
                    HTMLMediaElement.prototype.__butacaSilentPlay = true;
                    var origPlay = HTMLMediaElement.prototype.play;
                    HTMLMediaElement.prototype.play = function() {
                        muteMedia(this);
                        return origPlay.apply(this, arguments);
                    };
                }
                ['AudioContext', 'webkitAudioContext'].forEach(function(name) {
                    var Ctx = window[name];
                    if (typeof Ctx === 'function' && !Ctx.__butacaSilenced) {
                        var Wrapped = function() {
                            var instance = new Ctx();
                            try { if (instance.suspend) instance.suspend(); } catch(e) {}
                            try {
                                var origConnect = instance.destination && instance.destination.connect;
                                if (instance.suspend) setInterval(function() { try { if (instance.state === 'running') instance.suspend(); } catch(e) {} }, 300);
                            } catch(e) {}
                            return instance;
                        };
                        Wrapped.prototype = Ctx.prototype;
                        Wrapped.__butacaSilenced = true;
                        window[name] = Wrapped;
                    }
                });
                if (!window.__butacaMuteObserver && typeof MutationObserver !== 'undefined') {
                    window.__butacaMuteObserver = new MutationObserver(function(muts) {
                        for (var i = 0; i < muts.length; i++) {
                            var nodes = muts[i].addedNodes || [];
                            for (var j = 0; j < nodes.length; j++) {
                                var n = nodes[j];
                                if (!n || n.nodeType !== 1) continue;
                                if (n.tagName === 'VIDEO' || n.tagName === 'AUDIO') muteMedia(n);
                                if (n.querySelectorAll) n.querySelectorAll('video, audio').forEach(muteMedia);
                            }
                        }
                    });
                    var root = document.documentElement || document;
                    if (root) window.__butacaMuteObserver.observe(root, { childList: true, subtree: true });
                }
                if (window.NexusBridge && window.NexusBridge.onAntibotDetected) {
                    var txt = ((document.body && document.body.innerText) || '').toLowerCase();
                    var htmlLower = (document.documentElement ? document.documentElement.outerHTML : '').toLowerCase();
                    if (htmlLower.indexOf('cf-turnstile') !== -1 || htmlLower.indexOf('g-recaptcha') !== -1 ||
                        htmlLower.indexOf('h-captcha') !== -1 || txt.indexOf('verify you are human') !== -1 ||
                        txt.indexOf('are you a human') !== -1 || txt.indexOf('no soy un robot') !== -1 ||
                        txt.indexOf('i am not a robot') !== -1) {
                        window.NexusBridge.onAntibotDetected('Requiere verificación humana (CAPTCHA / antibot)');
                    }
                }
            } catch(e) {}
        })();
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(context: Context, rawUrl: String): ExtractedStream? {
        val targetUrl = decodeIfNeeded(rawUrl)
        if (targetUrl.isBlank()) return null
        if (isDirectStreamUrl(targetUrl)) {
            val mime = inferMimeType(targetUrl)
            return ExtractedStream(
                url = targetUrl,
                headers = mapOf("User-Agent" to userAgentFor(targetUrl)),
                mimeType = mime,
            )
        }

        // 1. Estrategia rápida previa por HTTP antes de levantar WebView headless
        val fastStream = tryFastHttpExtract(targetUrl)
        if (fastStream != null) {
            return fastStream
        }

        return extractHeadlessOnly(context, targetUrl)
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extractHeadlessOnly(context: Context, rawUrl: String): ExtractedStream? {
        return when (val out = extractHeadlessWithStatus(context, rawUrl)) {
            is HeadlessOutcome.Stream -> out.stream
            else -> null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extractHeadlessWithStatus(context: Context, rawUrl: String): HeadlessOutcome {
        val targetUrl = decodeIfNeeded(rawUrl)
        if (targetUrl.isBlank()) return HeadlessOutcome.NotFound
        if (isDirectStreamUrl(targetUrl)) {
            val mime = inferMimeType(targetUrl)
            return HeadlessOutcome.Stream(
                ExtractedStream(
                    url = targetUrl,
                    headers = mapOf("User-Agent" to userAgentFor(targetUrl)),
                    mimeType = mime,
                )
            )
        }

        return headlessSlot.withPermit {
            extractHeadlessWithStatusInternal(context, targetUrl)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun extractHeadlessWithStatusInternal(context: Context, targetUrl: String): HeadlessOutcome {

        val deferred = CompletableDeferred<HeadlessOutcome>()
        val mainHandler = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        val probedUrls = Collections.synchronizedSet(mutableSetOf<String>())
        val hostFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val subtitles = Collections.synchronizedList(mutableListOf<String>())
        val ua = userAgentFor(targetUrl)
        var latestSubframeUrl = targetUrl
        var webView: WebView? = null

        fun destroyWebView() {
            mainHandler.post {
                runCatching {
                    webView?.stopLoading()
                    webView?.destroy()
                    webView = null
                }
            }
        }

        fun completeWith(outcome: HeadlessOutcome) {
            if (finished.compareAndSet(false, true)) {
                val finalOutcome = if (outcome is HeadlessOutcome.Stream) {
                    val s = outcome.stream
                    val mergedSubs = (s.subtitles + subtitles.toList()).distinct()
                    val finalStream = if (mergedSubs == s.subtitles) s else s.copy(subtitles = mergedSubs)
                    HeadlessOutcome.Stream(finalStream)
                } else {
                    outcome
                }
                deferred.complete(finalOutcome)
                destroyWebView()
            }
        }

        fun submitCandidate(
            candidateUrl: String,
            requestReferer: String?,
            requestHeaders: Map<String, String>,
            isDurationVerifiedMp4: Boolean = false,
        ) {
            if (finished.get() || !probedUrls.add(candidateUrl)) return
            val host = runCatching { java.net.URI(candidateUrl).host?.lowercase().orEmpty() }.getOrDefault("")
            if (host.isNotBlank() && (hostFailures[host] ?: 0) >= 2) return
            val ref = requestReferer?.takeIf { it.startsWith("http", true) } ?: latestSubframeUrl
            probeScope.launch {
                val verified = verifyStreamCandidate(
                    candidateUrl = candidateUrl,
                    referer = ref,
                    ua = ua,
                    requestHeaders = requestHeaders,
                    subtitles = subtitles.toList(),
                    isDurationVerifiedMp4 = isDurationVerifiedMp4,
                )
                if (verified != null) {
                    if (subtitles.isEmpty()) {
                        mainHandler.post {
                            runCatching {
                                webView?.evaluateJavascript(HEADLESS_MUTE_JS, null)
                                webView?.evaluateJavascript(ADBLOCK_AND_EXTRACT_JS, null)
                            }
                        }
                        kotlinx.coroutines.delay(450L)
                    }
                    completeWith(HeadlessOutcome.Stream(verified))
                } else if (host.isNotBlank()) {
                    val count = hostFailures.merge(host, 1) { old, add -> old + add } ?: 1
                    if (count >= 2 && !finished.get()) {
                        // Da un breve margen por si aparece otro servidor alternativo antes de pasar a WebEmbed
                        kotlinx.coroutines.delay(1_200L)
                        completeWith(HeadlessOutcome.NotFound)
                    }
                }
            }
        }

        mainHandler.post {
            try {
                val wv = WebView(context.applicationContext).apply {
                    alpha = 0f
                    visibility = View.INVISIBLE
                    layoutParams = ViewGroup.LayoutParams(1280, 720)
                    measure(
                        View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                    )
                    layout(0, 0, 1280, 720)

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        userAgentString = ua
                        setSupportMultipleWindows(true)
                        javaScriptCanOpenWindowsAutomatically = false
                        // Evita autoplay audible en segundo plano; tryPlayClick() + HEADLESS_MUTE_JS inician silenciosamente cuando hace falta
                        mediaPlaybackRequiresUserGesture = true
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean = false
                    }

                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onStreamDetected(streamUrl: String, pageHref: String, durationSec: Double) {
                            val isManifestCandidate = isCandidateForProbe(streamUrl, allowMp4 = false)
                            val isVerifiedLongMp4 = durationSec >= 120.0 &&
                                streamUrl.startsWith("http", ignoreCase = true) &&
                                !isAdVideoUrl(streamUrl)
                            if (isManifestCandidate || isVerifiedLongMp4) {
                                val ref = pageHref.ifBlank { latestSubframeUrl }
                                submitCandidate(streamUrl, ref, emptyMap(), isDurationVerifiedMp4 = durationSec >= 120.0)
                            }
                        }

                        @JavascriptInterface
                        fun onSubtitleDetected(subUrl: String) {
                            if (isSubtitleUrl(subUrl) && !subtitles.contains(subUrl)) {
                                subtitles.add(subUrl)
                            }
                        }

                        @JavascriptInterface
                        fun onAntibotDetected(reason: String) {
                            completeWith(HeadlessOutcome.VerificationRequired(reason.ifBlank { "Requiere verificación humana" }))
                        }
                    }, "NexusBridge")

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val reqUrl = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                            if (isAdUrl(reqUrl)) {
                                return WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
                            }
                            if (isSubtitleUrl(reqUrl) && !subtitles.contains(reqUrl)) {
                                subtitles.add(reqUrl)
                            }
                            val reqHeaders = request?.requestHeaders ?: emptyMap()
                            val secDest = headerIgnoreCase(reqHeaders, "Sec-Fetch-Dest").orEmpty()
                            if (secDest == "iframe" || isLikelyPlayerFrame(reqUrl)) {
                                latestSubframeUrl = reqUrl
                                mainHandler.post { runCatching { webView?.evaluateJavascript(HEADLESS_MUTE_JS, null) } }
                            }
                            val isVideoDestCandidate = secDest.equals("video", ignoreCase = true) &&
                                reqUrl.startsWith("http", ignoreCase = true) &&
                                !isAdVideoUrl(reqUrl)
                            if (isVideoDestCandidate || isCandidateForProbe(reqUrl, allowMp4 = true)) {
                                submitCandidate(reqUrl, headerIgnoreCase(reqHeaders, "Referer"), reqHeaders, isDurationVerifiedMp4 = false)
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString() ?: return false
                            if (!u.startsWith("http")) return true
                            if (isAdUrl(u)) return true
                            return false
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            view?.evaluateJavascript(HEADLESS_MUTE_JS, null)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            view?.evaluateJavascript(HEADLESS_MUTE_JS, null)
                            view?.evaluateJavascript(ADBLOCK_AND_EXTRACT_JS, null)
                        }
                    }
                }
                webView = wv

                if (shouldWrapInIframe(targetUrl)) {
                    val escaped = targetUrl.replace("\"", "&quot;")
                    val html = """
                        <html><body style="margin:0;background:#000">
                        <iframe src="$escaped" allow="autoplay; fullscreen; encrypted-media; picture-in-picture" allowfullscreen style="border:0;width:100%;height:100%"></iframe>
                        </body></html>
                    """.trimIndent()
                    wv.loadDataWithBaseURL(iframeBaseOriginFor(targetUrl), html, "text/html", "utf-8", null)
                } else {
                    wv.loadUrl(targetUrl)
                }
            } catch (e: Exception) {
                runCatching { Log.e(TAG, "Error iniciando extractor: ${e.message}", e) }
                completeWith(HeadlessOutcome.NotFound)
            }
        }

        return try {
            val result = withTimeoutOrNull(TIMEOUT_MS) { deferred.await() } ?: HeadlessOutcome.NotFound
            if (result is HeadlessOutcome.NotFound) {
                completeWith(HeadlessOutcome.NotFound)
            }
            result
        } finally {
            if (finished.compareAndSet(false, true)) {
                deferred.complete(HeadlessOutcome.NotFound)
            }
            destroyWebView()
        }
    }

    /**
     * Descarga ligera del HTML del embed para detectar streams directos declarados en el marcado
     * sin levantar un WebView cuando no es necesario ejecutar JavaScript complejo.
     */
    internal suspend fun tryFastHttpExtract(
        targetUrl: String,
        htmlFetcher: ((String, String) -> String?)? = null,
    ): ExtractedStream? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        if (shouldSkipHeadlessExtraction(targetUrl)) return@withContext null
        val ua = userAgentFor(targetUrl)
        val html = if (htmlFetcher != null) {
            runCatching { htmlFetcher(targetUrl, ua) }.getOrNull()
        } else {
            runCatching {
                val req = Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", ua)
                    .header("Referer", iframeBaseOriginFor(targetUrl))
                    .header("Accept", "text/html,application/xhtml+xml,*/*")
                    .get()
                    .build()
                probeOkHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val ct = (resp.header("Content-Type") ?: "").lowercase()
                    if (ct.contains("mpegurl") || ct.contains("dash+xml") || ct.startsWith("video/")) {
                        return@use null
                    }
                    resp.body?.string()?.take(250_000)
                }
            }.getOrNull()
        } ?: return@withContext null

        val regex = Regex(
            """https?://[^\s"'<>\\]+(?:\.(?:m3u8|mpd|mp4|webm)|/(?:master|playlist)\.txt)(?:\?[^\s"'<>\\]*)?""",
            RegexOption.IGNORE_CASE,
        )
        val candidates = regex.findAll(html)
            .map { it.value.replace("\\/", "/") }
            .filter { isCandidateForProbe(it, allowMp4 = true) && !isAdVideoUrl(it) }
            .distinct()
            .take(4)
            .toList()

        for (candidate in candidates) {
            val verified = verifyStreamCandidate(
                candidateUrl = candidate,
                referer = targetUrl,
                ua = ua,
                isDurationVerifiedMp4 = false,
            )
            if (verified != null) return@withContext verified
        }
        null
    }

    fun shouldSkipHeadlessExtraction(url: String): Boolean {
        val lower = url.lowercase()
        // Contenedores multi-servidor o hosts cuyo CDN rechaza sondas HTTP fuera del navegador (p. ej. vimeos.zip 403):
        // se abren directo en EmbedPlayer con allowAutoSwitchToNative = true para evitar espera de 13s y doble carga.
        return lower.contains("embed69.org") || lower.contains("vimeus") || lower.contains("vimeos")
    }

    fun inferMimeType(url: String): String? {
        val lower = url.lowercase()
        return when {
            isHlsOrDashUrl(lower) && (lower.substringBefore('?').endsWith(".mpd") || lower.contains(".mpd?")) -> MimeTypes.APPLICATION_MPD
            isHlsOrDashUrl(lower) -> MimeTypes.APPLICATION_M3U8
            else -> null
        }
    }

    fun verifyCandidateAsync(
        candidateUrl: String,
        referer: String,
        ua: String,
        requestHeaders: Map<String, String>,
        subtitles: List<String>,
        isDurationVerifiedMp4: Boolean,
        onFailed: () -> Unit = {},
        onVerified: (ExtractedStream) -> Unit,
    ) {
        probeScope.launch {
            val stream = verifyStreamCandidate(
                candidateUrl = candidateUrl,
                referer = referer,
                ua = ua,
                requestHeaders = requestHeaders,
                subtitles = subtitles,
                isDurationVerifiedMp4 = isDurationVerifiedMp4,
            )
            if (stream != null) {
                onVerified(stream)
            } else {
                onFailed()
            }
        }
    }

    private sealed interface ProbeOutcome {
        data class Verified(val stream: ExtractedStream) : ProbeOutcome
        data object RetryableBlock : ProbeOutcome
        data object DefinitiveReject : ProbeOutcome
    }

    fun verifyStreamCandidate(
        candidateUrl: String,
        referer: String,
        ua: String,
        requestHeaders: Map<String, String> = emptyMap(),
        subtitles: List<String> = emptyList(),
        isDurationVerifiedMp4: Boolean = false,
    ): ExtractedStream? {
        if (isAdVideoUrl(candidateUrl)) return null
        val effRef = resolveEffectiveReferer(candidateUrl, referer)
        when (val firstAttempt = probeHttp(candidateUrl, effRef, ua, requestHeaders, subtitles, isDurationVerifiedMp4, includeFetchMetadata = true)) {
            is ProbeOutcome.Verified -> return firstAttempt.stream
            ProbeOutcome.DefinitiveReject -> return null
            ProbeOutcome.RetryableBlock -> Unit
        }

        // Reintento limpio sin Sec-Fetch-* ni cookies solo cuando el servidor bloqueó la petición (p. ej. HTTP 403)
        when (val cleanAttempt = probeHttp(candidateUrl, effRef, ua, requestHeaders, subtitles, isDurationVerifiedMp4, includeFetchMetadata = false)) {
            is ProbeOutcome.Verified -> return cleanAttempt.stream
            ProbeOutcome.DefinitiveReject -> return null
            ProbeOutcome.RetryableBlock -> Unit
        }

        // Reintento único con Origin raíz como Referer si el CDN bloqueó el path completo del iframe
        val originRef = originOf(effRef)?.let { "$it/" }
        if (!originRef.isNullOrBlank() && originRef != effRef) {
            val originAttempt = probeHttp(candidateUrl, originRef, ua, requestHeaders, subtitles, isDurationVerifiedMp4, includeFetchMetadata = false)
            if (originAttempt is ProbeOutcome.Verified) return originAttempt.stream
        }
        return null
    }

    private fun probeHttp(
        candidateUrl: String,
        referer: String,
        ua: String,
        requestHeaders: Map<String, String>,
        subtitles: List<String>,
        isDurationVerifiedMp4: Boolean,
        includeFetchMetadata: Boolean = true,
    ): ProbeOutcome {
        val pathOnly = candidateUrl.lowercase().substringBefore('?').substringBefore('#')
        val secDest = headerIgnoreCase(requestHeaders, "Sec-Fetch-Dest").orEmpty()
        val isProgressiveHint = isDurationVerifiedMp4 ||
            secDest.equals("video", ignoreCase = true) ||
            pathOnly.endsWith(".mp4") || pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mkv") || candidateUrl.lowercase().contains("/get_video")
        val headers = buildHeaders(
            streamUrl = candidateUrl,
            referer = referer,
            ua = ua,
            requestHeaders = requestHeaders,
            isManifest = !isProgressiveHint,
            includeFetchMetadata = includeFetchMetadata,
            includeCookies = includeFetchMetadata,
        )

        var currentUrl = candidateUrl
        for (hop in 0..4) {
            try {
                val reqBuilder = Request.Builder().url(currentUrl).get()
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                if (isProgressiveHint) {
                    reqBuilder.header("Range", "bytes=0-1023")
                }

                probeOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val code = resp.code
                    if (code in 300..399) {
                        val loc = resp.header("Location")?.trim()
                        if (loc.isNullOrBlank()) return ProbeOutcome.DefinitiveReject
                        currentUrl = java.net.URL(java.net.URL(currentUrl), loc).toString()
                        return@use
                    }
                    if (code !in 200..299) {
                        logD("Probe HTTP $code para $currentUrl (ref=$referer)")
                        return ProbeOutcome.RetryableBlock
                    }

                    val ct = (resp.header("Content-Type") ?: "").lowercase()
                    if (ct.contains("text/html") || ct.contains("javascript") || ct.contains("application/json")) {
                        logD("Probe descartado ct=$ct url=$currentUrl")
                        return ProbeOutcome.DefinitiveReject
                    }

                    val contentRange = resp.header("Content-Range") ?: ""
                    val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val totalBytes = contentRange.substringAfter('/', "").toLongOrNull() ?: contentLength

                    if (ct.startsWith("video/") || (ct.contains("application/octet-stream") && isProgressiveHint)) {
                        if (!isDurationVerifiedMp4 && totalBytes in 0 until MIN_MP4_BYTES) {
                            logD("Probe MP4 ignorado por tamaño pequeño ($totalBytes bytes, posible anuncio): $currentUrl")
                            return ProbeOutcome.DefinitiveReject
                        }
                        logD("Probe VIDEO verificado ($totalBytes bytes): $currentUrl")
                        val finalHeaders = buildHeaders(
                            currentUrl, referer, ua, requestHeaders,
                            isManifest = false,
                            includeFetchMetadata = includeFetchMetadata,
                            includeCookies = includeFetchMetadata,
                        )
                        return ProbeOutcome.Verified(ExtractedStream(currentUrl, finalHeaders, subtitles, mimeType = null))
                    }

                    val bodyBytes = resp.body?.byteStream()?.use { stream ->
                        val buf = ByteArray(2048)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (total < 2048) {
                            val n = stream.read(buf, 0, minOf(buf.size, 2048 - total))
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            total += n
                        }
                        out.toByteArray()
                    } ?: ByteArray(0)
                    val snippet = String(bodyBytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')

                    val isHtmlBody = snippet.startsWith("<!", ignoreCase = true) ||
                        snippet.startsWith("<html", ignoreCase = true) ||
                        snippet.contains("<head", ignoreCase = true)
                    if (isHtmlBody) {
                        logD("Probe descartado HTML sin contentType para $currentUrl")
                        return ProbeOutcome.DefinitiveReject
                    }

                    return when {
                        snippet.startsWith("#EXTM3U") || ct.contains("mpegurl") -> {
                            val finalHeaders = buildHeaders(
                                currentUrl, referer, ua, requestHeaders,
                                isManifest = true,
                                includeFetchMetadata = includeFetchMetadata,
                                includeCookies = includeFetchMetadata,
                            )
                            if (!verifyFirstHlsSegmentIfAvailable(currentUrl, snippet, finalHeaders)) {
                                logD("Probe HLS rechazado por segmento muerto/404: $currentUrl")
                                return ProbeOutcome.DefinitiveReject
                            }
                            logD("Probe HLS (#EXTM3U) verificado: $currentUrl")
                            ProbeOutcome.Verified(ExtractedStream(currentUrl, finalHeaders, subtitles, mimeType = MimeTypes.APPLICATION_M3U8))
                        }
                        snippet.contains("<MPD", ignoreCase = true) || ct.contains("dash+xml") -> {
                            logD("Probe DASH (<MPD) verificado: $currentUrl")
                            val finalHeaders = buildHeaders(
                                currentUrl, referer, ua, requestHeaders,
                                isManifest = true,
                                includeFetchMetadata = includeFetchMetadata,
                                includeCookies = includeFetchMetadata,
                            )
                            ProbeOutcome.Verified(ExtractedStream(currentUrl, finalHeaders, subtitles, mimeType = MimeTypes.APPLICATION_MPD))
                        }
                        else -> {
                            logD("Probe formato no reconocido ct=$ct url=$currentUrl")
                            ProbeOutcome.DefinitiveReject
                        }
                    }
                }
            } catch (e: Exception) {
                logD("Probe error ${e.javaClass.simpleName}: ${e.message} en $currentUrl")
                return ProbeOutcome.RetryableBlock
            }
        }
        return ProbeOutcome.DefinitiveReject
    }

    private fun verifyFirstHlsSegmentIfAvailable(
        manifestUrl: String,
        manifestSnippet: String,
        headers: Map<String, String>,
    ): Boolean {
        fun firstUriLine(text: String): Pair<Boolean, String?> {
            val isVariantMaster = text.contains("#EXT-X-STREAM-INF", ignoreCase = true)
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                return isVariantMaster to line
            }
            return isVariantMaster to null
        }

        fun resolveRel(base: String, rel: String): String? =
            runCatching { java.net.URL(java.net.URL(base), rel).toString() }.getOrNull()

        return runCatching {
            val (isMaster, firstEntry) = firstUriLine(manifestSnippet)
            if (firstEntry.isNullOrBlank()) return true
            var targetUrl = resolveRel(manifestUrl, firstEntry) ?: return true

            if (isMaster) {
                val req = okhttp3.Request.Builder().url(targetUrl).apply {
                    headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
                }.build()
                playerOkHttpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 404 || resp.code == 410) return false
                    if (!resp.isSuccessful) return true
                    val subText = resp.body?.string()?.take(4096).orEmpty()
                    val (_, segRel) = firstUriLine(subText)
                    if (segRel.isNullOrBlank()) return true
                    targetUrl = resolveRel(targetUrl, segRel) ?: return true
                }
            }

            val segReq = okhttp3.Request.Builder()
                .url(targetUrl)
                .apply {
                    headers.forEach { (k, v) -> if (v.isNotBlank()) header(k, v) }
                    header("Range", "bytes=0-511")
                }
                .build()
            playerOkHttpClient.newCall(segReq).execute().use { resp ->
                if (resp.code == 404 || resp.code == 410) return false
                if (!resp.isSuccessful) return true
                val bytes = resp.body?.bytes() ?: return true
                if (bytes.size < 256) {
                    val asText = String(bytes, Charsets.UTF_8)
                    val isWebp = bytes.size >= 12 &&
                        bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                        bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                        bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
                        bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
                    if (isWebp || asText.contains("<html", ignoreCase = true)) return false
                }
                true
            }
        }.getOrDefault(true)
    }

    fun shouldWrapInIframe(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("embed69.org") || lower.contains("vimeus") || lower.contains("vimeos")
    }

    fun iframeBaseOriginFor(url: String): String {
        val lower = url.lowercase()
        return if (lower.contains("vimeos")) "https://vimeus.net/" else siteBaseOrigin()
    }

    fun headerIgnoreCase(headers: Map<String, String>, key: String): String? =
        headers.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

    private fun registrableDomain(host: String): String {
        val parts = host.lowercase().trimEnd('.').split('.').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else host.lowercase()
    }

    private fun sameSiteHost(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        val ha = a.lowercase()
        val hb = b.lowercase()
        return ha == hb || registrableDomain(ha) == registrableDomain(hb)
    }

    private fun originOf(url: String): String? = runCatching {
        val uri = java.net.URI(url)
        if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
            "${uri.scheme}://${uri.host}"
        } else null
    }.getOrNull()

    private fun resolveEffectiveReferer(streamUrl: String, rawReferer: String): String {
        if (rawReferer.startsWith("http://", ignoreCase = true) || rawReferer.startsWith("https://", ignoreCase = true)) {
            return rawReferer
        }
        val lower = streamUrl.lowercase()
        return when {
            lower.contains("voe.sx") || lower.contains("edgeon-bandwidth") -> "https://voe.sx/"
            lower.contains("cloudatacdn") || lower.contains("dood") -> "https://dood.li/"
            lower.contains("vimeos") -> "https://vimeos.net/"
            else -> rawReferer
        }
    }

    fun buildHeaders(
        streamUrl: String,
        referer: String,
        ua: String,
        requestHeaders: Map<String, String> = emptyMap(),
        isManifest: Boolean? = null,
        includeFetchMetadata: Boolean = true,
        includeCookies: Boolean = true,
    ): Map<String, String> {
        val resolvedUa = headerIgnoreCase(requestHeaders, "User-Agent")?.takeIf { it.isNotBlank() } ?: ua
        val map = mutableMapOf(
            "User-Agent" to resolvedUa,
            "Accept-Language" to (headerIgnoreCase(requestHeaders, "Accept-Language")?.takeIf { it.isNotBlank() }
                ?: "es-ES,es;q=0.9,en;q=0.8"),
        )
        val manifestMode = isManifest ?: (inferMimeType(streamUrl) != null)
        map["Accept"] = headerIgnoreCase(requestHeaders, "Accept")?.takeIf { it.isNotBlank() }
            ?: if (manifestMode) "application/x-mpegURL, application/vnd.apple.mpegurl, */*" else "*/*"

        // Propagar cabeceras clave enviadas por el propio WebView si están disponibles
        headerIgnoreCase(requestHeaders, "Origin")?.takeIf { it.startsWith("http", true) }?.let { map["Origin"] = it }
        headerIgnoreCase(requestHeaders, "X-Requested-With")?.takeIf { it.isNotBlank() }?.let { map["X-Requested-With"] = it }

        val effRef = resolveEffectiveReferer(streamUrl, referer)
        if (effRef.startsWith("http", true)) {
            map["Referer"] = effRef
            if (!map.containsKey("Origin")) {
                originOf(effRef)?.let { map["Origin"] = it }
            }
        }

        val urlHost = runCatching { java.net.URI(streamUrl).host }.getOrNull().orEmpty()
        val refHost = if (effRef.startsWith("http", true)) {
            runCatching { java.net.URI(effRef).host }.getOrNull().orEmpty()
        } else ""

        if (includeFetchMetadata) {
            map["Sec-Fetch-Mode"] = "cors"
            map["Sec-Fetch-Dest"] = if (manifestMode) "empty" else "video"
            map["Sec-Fetch-Site"] = when {
                refHost.isBlank() -> "none"
                urlHost == refHost -> "same-origin"
                sameSiteHost(urlHost, refHost) -> "same-site"
                else -> "cross-site"
            }
        }

        if (includeCookies) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.flush()
                val c1 = cm.getCookie(streamUrl)
                // Solo adjuntar cookies del referer si pertenecen al mismo sitio (evita fugar cookies entre dominios distintos)
                val c2 = if (effRef.startsWith("http", true) && sameSiteHost(urlHost, refHost)) {
                    cm.getCookie(effRef)
                } else null
                val merged = (c1.orEmpty().split(";") + c2.orEmpty().split(";"))
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString("; ")
                if (merged.isNotBlank()) {
                    map["Cookie"] = merged
                }
            }
        }
        return map
    }
}
