package com.osbin.butaca.download

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.osbin.butaca.data.Playable
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

data class PendingDownload(
    val playable: Playable,
    val poster: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
)

@Composable
fun rememberDownloadLauncher(): (PendingDownload) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<PendingDownload?>(null) }

    pending?.let { target ->
        DownloadEmbedDialog(
            target = target,
            onDismiss = { pending = null },
            onStreamDetected = { stream ->
                pending = null
                scope.launch {
                    val ok = DownloadUtil.enqueueExtractedDownload(
                        context = context,
                        playable = target.playable,
                        extracted = stream,
                        poster = target.poster,
                        season = target.season,
                        episode = target.episode,
                        episodeTitle = target.episodeTitle,
                    )
                    if (!ok) {
                        Toast.makeText(context, "No se pudo iniciar la descarga", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    return remember(context, scope) {
        { req: PendingDownload ->
            val rawUrl = IframeStreamExtractor.decodeIfNeeded(req.playable.url).trim()
            if (rawUrl.isBlank()) {
                Toast.makeText(context, "Enlace no válido", Toast.LENGTH_SHORT).show()
            } else if (req.playable.type == "direct" || IframeStreamExtractor.isDirectStreamUrl(rawUrl)) {
                Toast.makeText(context, "Preparando descarga...", Toast.LENGTH_SHORT).show()
                scope.launch {
                    DownloadUtil.enqueueDownload(
                        context = context,
                        playable = req.playable.copy(url = rawUrl),
                        poster = req.poster,
                        season = req.season,
                        episode = req.episode,
                        episodeTitle = req.episodeTitle,
                    )
                }
            } else {
                pending = req.copy(playable = req.playable.copy(url = rawUrl))
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DownloadEmbedDialog(
    target: PendingDownload,
    onDismiss: () -> Unit,
    onStreamDetected: (IframeStreamExtractor.ExtractedStream) -> Unit,
) {
    val url = target.playable.url
    var webView by remember { mutableStateOf<WebView?>(null) }
    var isLoading by remember(url) { mutableStateOf(true) }
    var hasLoadedOnce by remember(url) { mutableStateOf(false) }
    var currentMainUrl by remember(url) { mutableStateOf(url) }
    var detectedAlready by remember(url) { mutableStateOf(false) }
    var disposed by remember(url) { mutableStateOf(false) }
    var latestSubframeUrl by remember(url) { mutableStateOf(url) }
    val probedUrls = remember(url) { Collections.synchronizedSet(mutableSetOf<String>()) }
    val hostFailures = remember(url) { ConcurrentHashMap<String, Int>() }
    val subtitles = remember(url) { Collections.synchronizedList(mutableListOf<String>()) }
    val ua = remember(url) { IframeStreamExtractor.userAgentFor(url) }

    fun submitCandidate(
        wv: WebView?,
        candidateUrl: String,
        reqReferer: String?,
        requestHeaders: Map<String, String>,
        isDurationVerifiedMp4: Boolean,
    ) {
        if (detectedAlready || disposed || !probedUrls.add(candidateUrl)) return
        val host = runCatching { java.net.URI(candidateUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isNotBlank() && (hostFailures[host] ?: 0) >= 2) return
        val ref = reqReferer?.takeIf { it.startsWith("http", true) } ?: latestSubframeUrl
        val cookieStr = runCatching { CookieManager.getInstance().getCookie(candidateUrl) }.getOrNull()
        val mergedHeaders = if (!cookieStr.isNullOrBlank() && IframeStreamExtractor.headerIgnoreCase(requestHeaders, "Cookie") == null) {
            requestHeaders + ("Cookie" to cookieStr)
        } else {
            requestHeaders
        }
        IframeStreamExtractor.verifyCandidateAsync(
            candidateUrl = candidateUrl,
            referer = ref,
            ua = ua,
            requestHeaders = mergedHeaders,
            subtitles = subtitles.toList(),
            isDurationVerifiedMp4 = isDurationVerifiedMp4,
            onFailed = {
                if (host.isNotBlank()) {
                    hostFailures[host] = (hostFailures[host] ?: 0) + 1
                }
            },
        ) { verified ->
            wv?.post {
                if (!disposed && !detectedAlready) {
                    detectedAlready = true
                    wv.stopLoading()
                    val mergedSubs = (verified.subtitles + subtitles.toList()).distinct()
                    onStreamDetected(if (mergedSubs == verified.subtitles) verified else verified.copy(subtitles = mergedSubs))
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(20.dp))
                .background(Surface1)
                .border(1.dp, Line, RoundedCornerShape(20.dp))
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Preparando descarga",
                        color = TextMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Si lo pide, pulsa Play o verifica que no eres un robot",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, "Cerrar", tint = TextMuted)
                }
            }

            Spacer(Modifier.height(10.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(android.graphics.Color.BLACK)
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            isClickable = true
                            isFocusable = true
                            isFocusableInTouchMode = true
                            isLongClickable = true

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                builtInZoomControls = false
                                displayZoomControls = false
                                setSupportZoom(false)
                                allowFileAccess = true
                                allowContentAccess = true
                                mediaPlaybackRequiresUserGesture = false
                                setSupportMultipleWindows(true)
                                javaScriptCanOpenWindowsAutomatically = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                userAgentString = ua
                            }
                            runCatching {
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            }

                            val currentWebView = this
                            addJavascriptInterface(object {
                                @JavascriptInterface
                                fun onStreamDetected(streamUrl: String, pageHref: String, durationSec: Double) {
                                    if (detectedAlready) return
                                    val isManifestCandidate = IframeStreamExtractor.isCandidateForProbe(streamUrl, allowMp4 = false)
                                    val isVerifiedLongMp4 = durationSec >= 120.0 && IframeStreamExtractor.isCandidateForProbe(streamUrl, allowMp4 = true)
                                    if (isManifestCandidate || isVerifiedLongMp4) {
                                        submitCandidate(
                                            wv = currentWebView,
                                            candidateUrl = streamUrl,
                                            reqReferer = pageHref.ifBlank { latestSubframeUrl },
                                            requestHeaders = emptyMap(),
                                            isDurationVerifiedMp4 = durationSec >= 120.0,
                                        )
                                    }
                                }

                                @JavascriptInterface
                                fun onSubtitleDetected(subUrl: String) {
                                    if (IframeStreamExtractor.isSubtitleUrl(subUrl) && !subtitles.contains(subUrl)) {
                                        subtitles.add(subUrl)
                                    }
                                }
                            }, "NexusBridge")

                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean = false
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                                    isLoading = true
                                    if (!pageUrl.isNullOrBlank() && pageUrl.startsWith("http", true)) {
                                        currentMainUrl = pageUrl
                                    }
                                }

                                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                                    isLoading = false
                                    hasLoadedOnce = true
                                    if (!pageUrl.isNullOrBlank() && pageUrl.startsWith("http", true)) {
                                        currentMainUrl = pageUrl
                                    }
                                    view?.post {
                                        view.requestFocus()
                                        view.requestFocusFromTouch()
                                        view.evaluateJavascript(IframeStreamExtractor.ADBLOCK_AND_EXTRACT_JS, null)
                                    }
                                }

                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                                    if (IframeStreamExtractor.isAdUrl(reqUrl)) {
                                        if (request.isForMainFrame) return null
                                        return WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
                                    }
                                    if (IframeStreamExtractor.isSubtitleUrl(reqUrl) && !subtitles.contains(reqUrl)) {
                                        subtitles.add(reqUrl)
                                    }
                                    val reqHeaders = request.requestHeaders ?: emptyMap()
                                    if (IframeStreamExtractor.headerIgnoreCase(reqHeaders, "Sec-Fetch-Dest") == "iframe" ||
                                        IframeStreamExtractor.isLikelyPlayerFrame(reqUrl)
                                    ) {
                                        latestSubframeUrl = reqUrl
                                    }
                                    if (!detectedAlready && IframeStreamExtractor.isCandidateForProbe(reqUrl, allowMp4 = false)) {
                                        submitCandidate(
                                            wv = view,
                                            candidateUrl = reqUrl,
                                            reqReferer = IframeStreamExtractor.headerIgnoreCase(reqHeaders, "Referer"),
                                            requestHeaders = reqHeaders,
                                            isDurationVerifiedMp4 = false,
                                        )
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val reqUrl = request?.url?.toString() ?: return false
                                    if (!reqUrl.startsWith("http")) return true
                                    if (IframeStreamExtractor.isAdUrl(reqUrl)) return true
                                    if (request.isForMainFrame && hasLoadedOnce && !request.isRedirect &&
                                        IframeStreamExtractor.shouldBlockMainFrameNavigation(currentMainUrl, reqUrl)
                                    ) {
                                        return true
                                    }
                                    return false
                                }
                            }

                            val escaped = url.replace("\"", "&quot;")
                            val html = """
                                <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                                <style>html,body{margin:0;background:#000;height:100%;overflow:hidden}iframe{border:0;width:100%;height:100%}</style>
                                </head><body><iframe src="$escaped" allow="autoplay; fullscreen; encrypted-media; picture-in-picture" allowfullscreen></iframe></body></html>
                            """.trimIndent()
                            loadDataWithBaseURL(IframeStreamExtractor.iframeBaseOriginFor(url), html, "text/html", "utf-8", null)
                            webView = this
                        }
                    },
                )
                if (isLoading) {
                    CircularProgressIndicator(color = Accent, modifier = Modifier.align(Alignment.Center))
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                CircularProgressIndicator(color = Accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Buscando enlace directo...",
                    color = TextMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onDismiss) {
                    Text("Cancelar", color = TextMuted)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed = true
            webView?.destroy()
        }
    }
}
