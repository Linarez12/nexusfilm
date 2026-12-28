package com.osbin.butaca.ui.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.osbin.butaca.data.Playable
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TvMode(val routeValue: String, val label: String) {
    LiveTv("livetv", "TV en Vivo"),
    Sports("sports", "Deportes"),
    ;

    companion object {
        fun fromRoute(value: String?): TvMode =
            entries.firstOrNull { it.routeValue.equals(value, ignoreCase = true) } ?: LiveTv
    }
}

private const val LIVE_TV_URL = "https://cinefipop.blogspot.com/p/tv-en-vivo-root-bg-000-surface-0d0d0d.html"
private const val SPORTS_URL = "https://nexusdeportes2.vercel.app/"

private val TV_EXTRA_AD_DOMAINS = listOf(
    "profitablecpmratenetwork.com",
    "highperformanceformat.com",
    "highrevenuegate.com",
    "topcreativeformat.com",
    "effectiveperformanceformat.com",
    "chamate.tv",
    "adora.com",
    "acscdn.com",
    "bmf0812.com",
    "wpadmngr.com",
    "tsyndicate.com",
    "realsrv.com",
    "magsrv.com",
    "exosrv.com",
    "twinrdsrv.com",
    "bidgear.com",
    "adcash.com",
    "propu.sh",
    "pushub.net",
    "pushame.com",
    "pushwhy.com",
    "notix.io",
    "alwingulla.com",
    "glimtors.net",
    "histats.com",
    "dtscout.com",
    "dtscdn.com",
    "amung.us",
    "statcounter.com",
    "clksite.com",
    "adsco.re",
    "onclickalgo",
    "onclkds",
    "onclickperformance",
    "onmarshtomorp",
    "popmyads",
    "betteradsystem",
    "a-ads.com",
    "coinzilla",
    "bitmedia.io",
    "ufpcdn.com",
    "adsrvr.org",
    "openx.net",
    "smartadserver",
    "casalemedia",
    "yieldmo.com",
    "mc.yandex.ru",
    "yandex.ru/metrika",
    "1win.",
    "betano.",
    "caliente.mx",
    "codere.",
    "melbet",
    "mostbet",
    "22bet",
    "parimatch",
    "stake.com",
    "disable-devtool",
    "onclick",
    "popup",
    "/popunder",
    "/pop.js",
    "/pops.js",
)

private val TV_ALLOWED_MAIN_HOSTS = listOf(
    "blogspot.com",
    "vercel.app",
)

internal fun isTvAdUrl(url: String): Boolean {
    if (IframeStreamExtractor.isAdVideoUrl(url)) return true
    val lower = url.lowercase()
    return TV_EXTRA_AD_DOMAINS.any { lower.contains(it) }
}

internal fun shouldBlockTvNavigation(
    navUrl: String,
    isForMainFrame: Boolean,
    isRedirect: Boolean,
): Boolean {
    if (!navUrl.startsWith("http", ignoreCase = true)) return true
    if (isTvAdUrl(navUrl)) return true
    if (TV_ALLOWED_MAIN_HOSTS.any { navUrl.contains(it, ignoreCase = true) }) return false
    if (isForMainFrame) return true
    // En iframes del reproductor de deportes, solo se permiten redirecciones HTTP 302 legítimas;
    // cualquier clic sobre capas transparentes o navegación por JS queda bloqueada como en Nexus.
    return !isRedirect
}

private const val TV_CLEANUP_JS = """
    (function() {
        try {
            window.open = function() { return null; };
            try {
                Object.defineProperty(window, 'onbeforeunload', {
                    get: function() { return null; },
                    set: function() {}
                });
            } catch(e) {}
            function cleanDoc(doc) {
                if (!doc) return;
                var adSelectors = [
                    '#container-fba523eadae8afcbbf37653f4c0ccfdf',
                    'div[id^="container-"]',
                    'iframe[src*="ad"]',
                    'iframe[src*="pop"]',
                    'iframe[src*="propeller"]',
                    'iframe[src*="chamate"]',
                    'iframe[src*="acscdn"]',
                    'iframe[src*="highrevenuegate"]',
                    'script[src*="chamate"]',
                    'script[src*="acscdn"]',
                    'script[src*="highrevenuegate"]',
                    'script[src*="effectiveperformanceformat"]',
                    'script[src*="profitablecpmratenetwork"]',
                    'script[src*="disable-devtool"]',
                    '.adsbygoogle',
                    '.ad-container',
                    'div[class*="ad-"]',
                    'div[id*="ad-"]',
                    'ins.adsbygoogle',
                    '.modal-backdrop',
                    '#native-ad',
                    'div[class*="banner"]'
                ];
                adSelectors.forEach(function(selector) {
                    try {
                        doc.querySelectorAll(selector).forEach(function(el) {
                            var cls = (el.className || '').toString().toLowerCase();
                            var id = (el.id || '').toLowerCase();
                            if (!el.querySelector('video') &&
                                !el.querySelector('iframe[src*="player"]') &&
                                !cls.includes('player') &&
                                !id.includes('player')) {
                                el.remove();
                            }
                        });
                    } catch(e) {}
                });
                doc.querySelectorAll('a[target="_blank"]').forEach(function(a) {
                    try {
                        var rect = a.getBoundingClientRect();
                        if ((rect.width > 120 && rect.height > 120) && !a.querySelector('img')) {
                            a.removeAttribute('href');
                            a.removeAttribute('target');
                            a.style.pointerEvents = 'none';
                        }
                    } catch(e) {}
                });
                var allDivs = doc.getElementsByTagName('div');
                for (var i = 0; i < allDivs.length; i++) {
                    try {
                        var div = allDivs[i];
                        var style = window.getComputedStyle(div);
                        var zIndex = parseInt(style.zIndex || '0', 10);
                        if (zIndex > 50) {
                            var cls = (div.className || '').toString().toLowerCase();
                            var id = (div.id || '').toLowerCase();
                            var isPlayer = div.querySelector('video') ||
                                div.querySelector('iframe') ||
                                cls.includes('player') ||
                                id.includes('player') ||
                                cls.includes('video');
                            if (!isPlayer && (style.position === 'fixed' || style.position === 'absolute')) {
                                var w = parseInt(style.width || '0', 10);
                                var h = parseInt(style.height || '0', 10);
                                if ((w > 100 && h > 100) || style.opacity === '0') {
                                    div.style.setProperty('display', 'none', 'important');
                                    div.style.setProperty('pointer-events', 'none', 'important');
                                }
                            }
                        }
                    } catch(e) {}
                }
                doc.querySelectorAll('iframe').forEach(function(f) {
                    try { cleanDoc(f.contentDocument); } catch(e) {}
                });
            }
            cleanDoc(document);
            if (!window.__nexusTvCleaner) {
                window.__nexusTvCleaner = setInterval(function() { cleanDoc(document); }, 1500);
            }
        } catch(e) {}
    })();
"""

@Composable
fun TVScreen(
    initialMode: TvMode = TvMode.LiveTv,
    onBack: () -> Unit,
    onPlayLiveTv: (Playable) -> Unit,
) {
    var mode by rememberSaveable(initialMode) { mutableStateOf(initialMode) }
    var isLoading by remember(mode) { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var lastLaunchedUrl by remember { mutableStateOf("") }
    var lastLaunchedAt by remember { mutableStateOf(0L) }

    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Al volver desde el reproductor nativo, permite elegir otro canal (o el mismo) de inmediato
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                lastLaunchedUrl = ""
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Pantalla completa horizontal cuando un canal/partido entra en fullscreen HTML5
    DisposableEffect(customView) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldOrientation = activity?.requestedOrientation
        if (customView != null) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (customView != null) {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity?.requestedOrientation = oldOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    BackHandler {
        when {
            customView != null -> {
                runCatching { customViewCallback?.onCustomViewHidden() }
                customView = null
                customViewCallback = null
            }
            webViewRef?.canGoBack() == true -> webViewRef?.goBack()
            else -> onBack()
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize()) {
            // Cabecera compacta estilo NexusFilm con selector rápido TV / Deportes
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Surface1)
                    .border(1.dp, Line)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = TextMain)
                }
                Text(
                    text = mode.label,
                    color = TextMain,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Surface2)
                        .border(1.dp, Line, RoundedCornerShape(50))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TvModeChip(
                        label = "TV",
                        icon = Icons.Filled.LiveTv,
                        selected = mode == TvMode.LiveTv,
                        onClick = {
                            if (mode != TvMode.LiveTv) {
                                lastLaunchedUrl = ""
                                mode = TvMode.LiveTv
                            }
                        },
                    )
                    TvModeChip(
                        label = "Deportes",
                        icon = Icons.Filled.SportsSoccer,
                        selected = mode == TvMode.Sports,
                        onClick = {
                            if (mode != TvMode.Sports) {
                                lastLaunchedUrl = ""
                                mode = TvMode.Sports
                            }
                        },
                    )
                }
                Spacer(Modifier.width(4.dp))
            }

            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                val targetUrl = if (mode == TvMode.LiveTv) LIVE_TV_URL else SPORTS_URL
                TvWebViewContainer(
                    url = targetUrl,
                    detectHls = mode == TvMode.LiveTv,
                    onLoadingStateChange = { isLoading = it },
                    onPlayLiveTv = { streamUrl, channelTitle, referer, ua ->
                        val now = System.currentTimeMillis()
                        if (streamUrl != lastLaunchedUrl || now - lastLaunchedAt > 2_500L) {
                            lastLaunchedUrl = streamUrl
                            lastLaunchedAt = now
                            val headers = buildMap {
                                put("User-Agent", ua)
                                if (referer.startsWith("http", ignoreCase = true)) {
                                    put("Referer", referer)
                                }
                            }
                            onPlayLiveTv(
                                Playable(
                                    url = streamUrl,
                                    type = "direct",
                                    title = channelTitle.ifBlank { "TV en Vivo" },
                                    key = "tv:${streamUrl.hashCode()}",
                                    headers = headers,
                                    mimeType = IframeStreamExtractor.inferMimeType(streamUrl),
                                )
                            )
                        }
                    },
                    onWebViewCreated = { webViewRef = it },
                    onCustomViewRequest = { view, callback ->
                        customView = view
                        customViewCallback = callback
                    },
                    onHideCustomViewRequest = {
                        customView = null
                        customViewCallback = null
                    },
                )

                if (isLoading) {
                    CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center))
                }
            }
        }

        if (customView != null) {
            AndroidView(
                factory = { customView!! },
                modifier = Modifier.fillMaxSize().background(Color.Black),
            )
        }
    }
}

@Composable
private fun TvModeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (selected) Color.White else TextMuted,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            color = if (selected) Color.White else TextMuted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TvWebViewContainer(
    url: String,
    detectHls: Boolean,
    onLoadingStateChange: (Boolean) -> Unit,
    onPlayLiveTv: (streamUrl: String, title: String, referer: String, ua: String) -> Unit,
    onWebViewCreated: (WebView) -> Unit,
    onCustomViewRequest: (View, WebChromeClient.CustomViewCallback) -> Unit,
    onHideCustomViewRequest: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val ua = remember {
        "Mozilla/5.0 (Linux; Android 13; Pixel 7 Build/TQ3A.230705.001) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }
    var webView by remember { mutableStateOf<WebView?>(null) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.BLACK)

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    setSupportMultipleWindows(true)
                    javaScriptCanOpenWindowsAutomatically = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    userAgentString = ua
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                        onLoadingStateChange(true)
                    }

                    override fun onPageFinished(view: WebView?, pageUrl: String?) {
                        onLoadingStateChange(false)
                        view?.evaluateJavascript(TV_CLEANUP_JS, null)
                    }

                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val requestUrl = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)

                        if (isTvAdUrl(requestUrl)) {
                            return WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
                        }

                        if (detectHls && IframeStreamExtractor.isHlsOrDashUrl(requestUrl)) {
                            val ref = IframeStreamExtractor.headerIgnoreCase(
                                request.requestHeaders ?: emptyMap(),
                                "Referer",
                            ).orEmpty().ifBlank { url }
                            coroutineScope.launch {
                                withContext(Dispatchers.Main) {
                                    view?.evaluateJavascript(
                                        "(document.getElementById('playerTitle') && document.getElementById('playerTitle').innerText) || document.title || 'TV en Vivo'"
                                    ) { rawName ->
                                        val cleanName = rawName
                                            ?.trim()
                                            ?.removeSurrounding("\"")
                                            ?.takeIf { it.isNotBlank() && it != "null" }
                                            ?: "TV en Vivo"
                                        onPlayLiveTv(requestUrl, cleanName, ref, ua)
                                    }
                                }
                            }
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val navUrl = request?.url?.toString() ?: return false
                        return shouldBlockTvNavigation(
                            navUrl = navUrl,
                            isForMainFrame = request.isForMainFrame,
                            isRedirect = request.isRedirect,
                        )
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: android.os.Message?,
                    ): Boolean = false

                    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                        if (view != null && callback != null) {
                            onCustomViewRequest(view, callback)
                        }
                    }

                    override fun onHideCustomView() {
                        onHideCustomViewRequest()
                    }
                }

                onWebViewCreated(this)
                webView = this
                tag = url
                loadUrl(url)
            }
        },
        update = { wv ->
            if (wv.tag != url) {
                wv.tag = url
                wv.loadUrl(url)
            }
        },
    )

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webView?.stopLoading()
                webView?.destroy()
            }
            webView = null
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
