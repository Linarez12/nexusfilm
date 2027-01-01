package com.osbin.butaca.data.sources.extractor

import android.webkit.CookieManager
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Sincronización controlada de cookies entre respuestas OkHttp, ExtractionContext y Android CookieManager.
 * - Restringe estrictamente por dominio, ruta, atributo Secure y expiración.
 * - No registra valores de cookies ni tokens en logs.
 */
object CookieBridge {

    fun parseSetCookieHeaders(requestUrl: String, setCookieHeaders: List<String>, nowMs: Long = System.currentTimeMillis()): List<ExtractionCookie> {
        if (setCookieHeaders.isEmpty()) return emptyList()
        val uri = runCatching { URI(requestUrl) }.getOrNull() ?: return emptyList()
        val reqHost = uri.host?.lowercase()?.trimEnd('.') ?: return emptyList()
        val defaultPath = uri.path?.substringBeforeLast('/')?.ifBlank { "/" } ?: "/"

        val parsed = mutableListOf<ExtractionCookie>()
        for (raw in setCookieHeaders) {
            val parts = raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            val nameVal = parts.first()
            val eqIdx = nameVal.indexOf('=')
            if (eqIdx <= 0) continue
            val name = nameVal.substring(0, eqIdx).trim()
            val value = nameVal.substring(eqIdx + 1).trim()
            if (name.isBlank()) continue

            var domain = reqHost
            var path = defaultPath
            var secure = false
            var httpOnly = false
            var expiresAtMs: Long? = null

            for (attr in parts.drop(1)) {
                val aEq = attr.indexOf('=')
                val attrName = (if (aEq >= 0) attr.substring(0, aEq) else attr).trim().lowercase()
                val attrVal = if (aEq >= 0) attr.substring(aEq + 1).trim() else ""
                when (attrName) {
                    "domain" -> {
                        val cleanDom = attrVal.lowercase().trimStart('.').trimEnd('.')
                        if (cleanDom.isNotBlank()) domain = cleanDom
                    }
                    "path" -> if (attrVal.startsWith("/")) path = attrVal
                    "secure" -> secure = true
                    "httponly" -> httpOnly = true
                    "max-age" -> {
                        attrVal.toLongOrNull()?.let { sec ->
                            expiresAtMs = if (sec <= 0L) nowMs - 1L else nowMs + sec * 1000L
                        }
                    }
                    "expires" -> {
                        parseHttpDateMs(attrVal)?.let { ts -> expiresAtMs = ts }
                    }
                }
            }

            // Protección anti-cookie-tossing: solo aceptar cookies cuyo dominio coincida o sea padre válido del host solicitante
            if (!domainMatches(reqHost, domain)) continue
            if (expiresAtMs != null && nowMs >= expiresAtMs) continue

            parsed.add(
                ExtractionCookie(
                    name = name,
                    value = value,
                    domain = domain,
                    path = path,
                    secure = secure,
                    httpOnly = httpOnly,
                    expiresAtMs = expiresAtMs,
                )
            )
        }
        return parsed
    }

    fun domainMatches(requestHost: String, cookieDomain: String): Boolean {
        val h = requestHost.lowercase().trimEnd('.')
        val d = cookieDomain.lowercase().trimStart('.').trimEnd('.')
        if (h.isBlank() || d.isBlank()) return false
        if (h == d) return true
        // Evitar TLD sueltos (ej. "com" o "net")
        if (!d.contains('.')) return false
        return h.endsWith(".$d")
    }

    fun buildCookieHeaderForUrl(
        targetUrl: String,
        contextCookies: List<ExtractionCookie>,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val uri = runCatching { URI(targetUrl) }.getOrNull() ?: return ""
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return ""
        val path = uri.path?.ifBlank { "/" } ?: "/"
        val isHttps = uri.scheme.equals("https", ignoreCase = true)

        val merged = LinkedHashMap<String, String>()

        // 1. Leer cookies existentes del WebView CookieManager para ese URL exacto
        runCatching {
            val cm = CookieManager.getInstance()
            val raw = cm.getCookie(targetUrl).orEmpty()
            raw.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { pair ->
                val idx = pair.indexOf('=')
                val k = pair.substring(0, idx).trim()
                val v = pair.substring(idx + 1).trim()
                if (k.isNotBlank()) merged[k] = v
            }
        }

        // 2. Superponer cookies válidas del contexto que cumplan dominio, ruta, Secure y expiración
        for (c in contextCookies) {
            if (c.isExpired(nowMs)) continue
            if (c.secure && !isHttps) continue
            if (!domainMatches(host, c.domain)) continue
            if (!path.startsWith(c.path)) continue
            merged[c.name] = c.value
        }

        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun syncToWebView(targetUrl: String, cookies: List<ExtractionCookie>, nowMs: Long = System.currentTimeMillis()) {
        if (cookies.isEmpty()) return
        val uri = runCatching { URI(targetUrl) }.getOrNull() ?: return
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return
        val isHttps = uri.scheme.equals("https", ignoreCase = true)
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            for (c in cookies) {
                if (c.isExpired(nowMs)) continue
                if (c.secure && !isHttps) continue
                if (!domainMatches(host, c.domain)) continue
                val cookieOrigin = "${if (isHttps) "https" else "http"}://${c.domain}"
                val header = buildString {
                    append(c.name).append('=').append(c.value)
                    append("; Path=").append(c.path)
                    append("; Domain=").append(c.domain)
                    if (c.secure) append("; Secure")
                    if (c.httpOnly) append("; HttpOnly")
                }
                cm.setCookie(cookieOrigin, header)
            }
            cm.flush()
        }
    }

    private fun parseHttpDateMs(raw: String): Long? {
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yyyy HH:mm:ss zzz",
            "EEE MMM dd HH:mm:ss yyyy",
        )
        for (p in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(p, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}

/**
 * Estrategia 1: Verifica si la URL actual ya es un stream directo válido para Media3.
 */
class DirectStreamStrategy(
    private val verifier: (String, String, String, Map<String, String>, List<String>) -> IframeStreamExtractor.ExtractedStream? = { u, ref, ua, hdrs, subs ->
        IframeStreamExtractor.verifyStreamCandidate(u, ref, ua, hdrs, subs, isDurationVerifiedMp4 = true)
    },
) : ExtractionStrategy {
    override val name: String = "DirectStream"
    override val priority: Int = 10

    override fun supports(context: ExtractionContext): Boolean =
        IframeStreamExtractor.isDirectStreamUrl(context.currentUrl)

    override suspend fun execute(context: ExtractionContext): ExtractionStepResult = withContext(Dispatchers.IO) {
        val ref = context.referer.ifBlank { IframeStreamExtractor.iframeBaseOriginFor(context.currentUrl) }
        val hdrs = buildRequestHeaders(context)
        val verified = verifier(context.currentUrl, ref, context.userAgent, hdrs, context.subtitles)
        if (verified != null) {
            ExtractionStepResult.Resolved(verified, context)
        } else {
            ExtractionStepResult.NoMatch("La URL directa no superó la verificación HTTP")
        }
    }
}

internal fun buildRequestHeaders(context: ExtractionContext): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    map.putAll(context.headers)
    map.putIfAbsent("User-Agent", context.userAgent)
    if (context.referer.startsWith("http", ignoreCase = true)) {
        map["Referer"] = context.referer
    }
    if (context.origin.startsWith("http", ignoreCase = true)) {
        map["Origin"] = context.origin
    }
    val cookieHeader = CookieBridge.buildCookieHeaderForUrl(context.currentUrl, context.cookies)
    if (cookieHeader.isNotBlank()) {
        map["Cookie"] = cookieHeader
    }
    return map
}

/**
 * Estrategia 2: Descarga HTML por HTTP GET (siguiendo redirecciones controladas),
 * analiza URLs multimedia, objetos JSON embebidos, Base64 seguro e iframes intermedios.
 */
class HttpGetHtmlJsonStrategy(
    private val httpClient: OkHttpClient = defaultHttpClient,
    private val streamVerifier: (String, String, String, Map<String, String>, List<String>) -> IframeStreamExtractor.ExtractedStream? = { u, ref, ua, hdrs, subs ->
        IframeStreamExtractor.verifyStreamCandidate(u, ref, ua, hdrs, subs, isDurationVerifiedMp4 = false)
    },
) : ExtractionStrategy {

    override val name: String = "HttpGetHtmlJson"
    override val priority: Int = 20

    override fun supports(context: ExtractionContext): Boolean =
        !IframeStreamExtractor.shouldSkipHeadlessExtraction(context.currentUrl) &&
            (context.currentUrl.startsWith("http://", true) || context.currentUrl.startsWith("https://", true))

    override suspend fun execute(context: ExtractionContext): ExtractionStepResult = withContext(Dispatchers.IO) {
        val fetched = executeHttpGet(httpClient, context)
            ?: return@withContext ExtractionStepResult.NoMatch("Error de red en HTTP GET")

        if (fetched.statusCode in listOf(404, 410)) {
            return@withContext ExtractionStepResult.Unavailable("El servidor devolvió HTTP ${fetched.statusCode}", fetched.statusCode)
        }
        val antibotReason = IframeStreamExtractor.detectAntibotChallenge(
            url = fetched.finalUrl,
            html = fetched.body,
            statusCode = fetched.statusCode,
        )
        if (antibotReason != null) {
            return@withContext ExtractionStepResult.VerificationRequired(antibotReason, fetched.updatedContext)
        }
        if (fetched.statusCode !in 200..299) {
            return@withContext ExtractionStepResult.NoMatch("HTTP ${fetched.statusCode}", fetched.updatedContext)
        }

        val updatedCtx = fetched.updatedContext
        val ct = fetched.contentType.lowercase()

        // Si el propio endpoint respondió directamente un manifiesto o JSON
        if (ct.contains("mpegurl") || fetched.body.trimStart().startsWith("#EXTM3U") ||
            ct.contains("dash+xml") || fetched.body.trimStart().startsWith("<MPD", ignoreCase = true)
        ) {
            val verified = streamVerifier(
                updatedCtx.currentUrl,
                updatedCtx.referer.ifBlank { context.currentUrl },
                updatedCtx.userAgent,
                buildRequestHeaders(updatedCtx),
                updatedCtx.subtitles,
            )
            if (verified != null) {
                return@withContext ExtractionStepResult.Resolved(verified, updatedCtx)
            }
        }

        val analysis = if (ct.contains("json") || fetched.body.trimStart().startsWith("{") || fetched.body.trimStart().startsWith("[")) {
            analyzeJsonPayload(fetched.body, updatedCtx.currentUrl)
        } else {
            analyzeHtmlPayload(fetched.body, updatedCtx.currentUrl)
        }

        val ctxWithSubs = updatedCtx.withAddedSubtitles(analysis.subtitles)
        val reqHeaders = buildRequestHeaders(ctxWithSubs)

        val candidates = analysis.streamCandidates.take(4)
        if (candidates.isNotEmpty()) {
            val verified = coroutineScope {
                candidates.map { candidate ->
                    async {
                        withTimeoutOrNull(4_000L) {
                            streamVerifier(
                                candidate,
                                ctxWithSubs.currentUrl,
                                ctxWithSubs.userAgent,
                                reqHeaders,
                                ctxWithSubs.subtitles,
                            )
                        }
                    }
                }.awaitAll().firstOrNull { it != null }
            }
            if (verified != null) {
                return@withContext ExtractionStepResult.Resolved(verified, ctxWithSubs)
            }
        }

        val nextIframe = analysis.iframeCandidates.firstOrNull { iframeUrl ->
            iframeUrl !in ctxWithSubs.visitedUrls &&
                !IframeStreamExtractor.isAdUrl(iframeUrl)
        }
        if (nextIframe != null && ctxWithSubs.stepIndex + 1 < ctxWithSubs.maxSteps) {
            val origin = runCatching {
                val u = URI(ctxWithSubs.currentUrl)
                "${u.scheme}://${u.host}"
            }.getOrDefault("")
            return@withContext ExtractionStepResult.ContinueWith(
                nextUrl = nextIframe,
                updatedContext = ctxWithSubs.copy(
                    currentUrl = nextIframe,
                    domain = ExtractionContext.extractHost(nextIframe),
                    referer = ctxWithSubs.currentUrl,
                    origin = origin,
                    stepIndex = ctxWithSubs.stepIndex + 1,
                    visitedUrls = ctxWithSubs.visitedUrls + nextIframe,
                ),
                note = "Iframe intermedio detectado en HTML",
            )
        }

        ExtractionStepResult.NoMatch("Sin stream directo ni iframe intermedio en HTML/JSON", ctxWithSubs)
    }

    internal data class HttpFetchResponse(
        val statusCode: Int,
        val finalUrl: String,
        val contentType: String,
        val body: String,
        val updatedContext: ExtractionContext,
    )

    internal data class PayloadAnalysis(
        val streamCandidates: List<String>,
        val subtitleUrls: List<String>,
        val iframeCandidates: List<String>,
    ) {
        val subtitles: List<String> get() = subtitleUrls
    }

    companion object {
        internal val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(true)
                .build()
        }

        private val MEDIA_URL_REGEX = Regex(
            """https?://[^\s"'<>\\`]+(?:\.(?:m3u8|mpd|mp4|webm|mkv)|/(?:master|playlist|index)\.txt)(?:\?[^\s"'<>\\`]*)?""",
            RegexOption.IGNORE_CASE,
        )
        private val SUBTITLE_REGEX = Regex(
            """https?://[^\s"'<>\\`]+\.(?:vtt|srt|ass|ssa|ttml)(?:\?[^\s"'<>\\`]*)?""",
            RegexOption.IGNORE_CASE,
        )
        private val IFRAME_SRC_REGEX = Regex(
            """<iframe[^>]+src\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        private val SOURCE_TAG_REGEX = Regex(
            """<(?:source|video)[^>]+src\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        private val JSON_FIELD_REGEX = Regex(
            """["']?(?:file|src|url|source|hls|stream|videoUrl|link)["']?\s*:\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        private val ATOB_BASE64_REGEX = Regex(
            """atob\(\s*["']([A-Za-z0-9+/=]{16,})["']\s*\)""",
            RegexOption.IGNORE_CASE,
        )

        internal fun executeHttpGet(client: OkHttpClient, context: ExtractionContext): HttpFetchResponse? {
            var url = context.currentUrl
            var curCtx = context
            for (hop in 0..4) {
                try {
                    val reqBuilder = Request.Builder().url(url).get()
                    val hdrs = buildRequestHeaders(curCtx.copy(currentUrl = url))
                    hdrs.forEach { (k, v) -> reqBuilder.header(k, v) }
                    reqBuilder.header("Accept", "text/html,application/xhtml+xml,application/json,*/*")
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        val incomingCookies = CookieBridge.parseSetCookieHeaders(url, resp.headers("Set-Cookie"))
                        if (incomingCookies.isNotEmpty()) {
                            curCtx = curCtx.withAddedCookies(incomingCookies)
                            CookieBridge.syncToWebView(url, incomingCookies)
                        }
                        if (resp.code in 300..399) {
                            val loc = resp.header("Location")?.trim()
                            if (loc.isNullOrBlank()) {
                                return HttpFetchResponse(resp.code, url, "", "", curCtx.copy(currentUrl = url))
                            }
                            url = URL(URL(url), loc).toString()
                            curCtx = curCtx.copy(
                                currentUrl = url,
                                domain = ExtractionContext.extractHost(url),
                                visitedUrls = curCtx.visitedUrls + url,
                            )
                            return@use
                        }
                        val ct = resp.header("Content-Type").orEmpty()
                        val body = resp.body?.string()?.take(350_000).orEmpty()
                        return HttpFetchResponse(
                            statusCode = resp.code,
                            finalUrl = url,
                            contentType = ct,
                            body = body,
                            updatedContext = curCtx.copy(
                                currentUrl = url,
                                domain = ExtractionContext.extractHost(url),
                            ),
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    return null
                }
            }
            return null
        }

        internal fun executeHttpPost(
            client: OkHttpClient,
            context: ExtractionContext,
            targetUrl: String,
            formParams: Map<String, String> = emptyMap(),
            jsonBody: String? = null,
            extraHeaders: Map<String, String> = emptyMap(),
        ): HttpFetchResponse? {
            return try {
                val body = if (jsonBody != null) {
                    jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())
                } else {
                    FormBody.Builder().apply {
                        formParams.forEach { (k, v) -> add(k, v) }
                    }.build()
                }
                val reqBuilder = Request.Builder().url(targetUrl).post(body)
                val hdrs = buildRequestHeaders(context.copy(currentUrl = targetUrl).withMergedHeaders(extraHeaders))
                hdrs.forEach { (k, v) -> reqBuilder.header(k, v) }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val incomingCookies = CookieBridge.parseSetCookieHeaders(targetUrl, resp.headers("Set-Cookie"))
                    var updated = context.copy(
                        currentUrl = targetUrl,
                        domain = ExtractionContext.extractHost(targetUrl),
                    )
                    if (incomingCookies.isNotEmpty()) {
                        updated = updated.withAddedCookies(incomingCookies)
                        CookieBridge.syncToWebView(targetUrl, incomingCookies)
                    }
                    val ct = resp.header("Content-Type").orEmpty()
                    val text = resp.body?.string()?.take(350_000).orEmpty()
                    HttpFetchResponse(resp.code, targetUrl, ct, text, updated)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
        }

        internal fun analyzeHtmlPayload(html: String, baseUrl: String): PayloadAnalysis {
            val streams = linkedSetOf<String>()
            val subs = linkedSetOf<String>()
            val iframes = linkedSetOf<String>()

            fun acceptUrl(raw: String) {
                val abs = resolveUrl(baseUrl, raw.replace("\\/", "/")) ?: return
                if (IframeStreamExtractor.isSubtitleUrl(abs)) {
                    subs.add(abs)
                } else if (IframeStreamExtractor.isCandidateForProbe(abs, allowMp4 = true) && !IframeStreamExtractor.isAdVideoUrl(abs)) {
                    streams.add(abs)
                }
            }

            MEDIA_URL_REGEX.findAll(html).forEach { acceptUrl(it.value) }
            SOURCE_TAG_REGEX.findAll(html).forEach { acceptUrl(it.groupValues[1]) }
            JSON_FIELD_REGEX.findAll(html).forEach { acceptUrl(it.groupValues[1]) }
            SUBTITLE_REGEX.findAll(html).forEach { acceptUrl(it.value) }

            ATOB_BASE64_REGEX.findAll(html).forEach { m ->
                val decoded = decodeBase64Safe(m.groupValues[1])
                if (decoded != null) {
                    if (decoded.startsWith("http://", true) || decoded.startsWith("https://", true)) {
                        acceptUrl(decoded)
                    } else {
                        MEDIA_URL_REGEX.findAll(decoded).forEach { acceptUrl(it.value) }
                    }
                }
            }

            IFRAME_SRC_REGEX.findAll(html).forEach { m ->
                val abs = resolveUrl(baseUrl, m.groupValues[1]) ?: return@forEach
                if (!IframeStreamExtractor.isAdUrl(abs) && abs != baseUrl) {
                    iframes.add(abs)
                }
            }

            // Extraer embeds JSON embebidos (p. ej. Vimeus <script type="text/json" id="data">{"embeds":[{"url":"..."}]}</script>)
            runCatching {
                val jsonScriptRegex = Regex(
                    """<script[^>]*id\s*=\s*["']data["'][^>]*>([\s\S]*?)</script>""",
                    RegexOption.IGNORE_CASE,
                )
                jsonScriptRegex.findAll(html).forEach { match ->
                    val rawJson = match.groupValues[1].trim()
                    if (rawJson.startsWith("{")) {
                        val obj = JSONObject(rawJson)
                        val embeds = obj.optJSONArray("embeds")
                        if (embeds != null) {
                            for (i in 0 until embeds.length()) {
                                val u = embeds.optJSONObject(i)?.optString("url").orEmpty().trim()
                                val abs = resolveUrl(baseUrl, u.replace("\\/", "/")) ?: continue
                                if (!IframeStreamExtractor.isAdUrl(abs) && abs != baseUrl) {
                                    iframes.add(abs)
                                }
                            }
                        }
                    }
                }
            }

            return PayloadAnalysis(
                streamCandidates = streams.toList(),
                subtitleUrls = subs.toList(),
                iframeCandidates = iframes.toList(),
            )
        }

        internal fun analyzeJsonPayload(jsonText: String, baseUrl: String): PayloadAnalysis {
            val streams = linkedSetOf<String>()
            val subs = linkedSetOf<String>()
            val iframes = linkedSetOf<String>()

            fun walk(node: Any?) {
                when (node) {
                    is JSONObject -> {
                        val keys = node.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = node.opt(k)
                            if (v is String) {
                                val abs = resolveUrl(baseUrl, v.replace("\\/", "/"))
                                if (abs != null) {
                                    when {
                                        IframeStreamExtractor.isSubtitleUrl(abs) -> subs.add(abs)
                                        IframeStreamExtractor.isCandidateForProbe(abs, allowMp4 = true) &&
                                            !IframeStreamExtractor.isAdVideoUrl(abs) -> streams.add(abs)
                                        k.contains("iframe", true) || k.contains("embed", true) -> {
                                            if (!IframeStreamExtractor.isAdUrl(abs)) iframes.add(abs)
                                        }
                                    }
                                }
                            } else {
                                walk(v)
                            }
                        }
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) {
                            walk(node.opt(i))
                        }
                    }
                }
            }

            val trimmed = jsonText.trim()
            runCatching {
                when {
                    trimmed.startsWith("{") -> walk(JSONObject(trimmed))
                    trimmed.startsWith("[") -> walk(JSONArray(trimmed))
                }
            }

            if (streams.isEmpty() && subs.isEmpty()) {
                val fallback = analyzeHtmlPayload(jsonText, baseUrl)
                streams.addAll(fallback.streamCandidates)
                subs.addAll(fallback.subtitleUrls)
                iframes.addAll(fallback.iframeCandidates)
            }

            return PayloadAnalysis(
                streamCandidates = streams.toList(),
                subtitleUrls = subs.toList(),
                iframeCandidates = iframes.toList(),
            )
        }

        internal fun decodeBase64Safe(raw: String): String? = runCatching {
            val bytes = Base64.getDecoder().decode(raw.trim())
            val text = String(bytes, Charsets.UTF_8)
            if (text.all { it.code in 9..126 || it.code >= 160 }) text else null
        }.getOrNull()

        private fun resolveUrl(baseUrl: String, raw: String): String? {
            val clean = raw.trim()
            if (clean.isBlank() || clean.startsWith("javascript:", true) || clean.startsWith("data:", true) || clean.startsWith("blob:", true)) {
                return null
            }
            return runCatching {
                val resolved = if (clean.startsWith("//")) {
                    val scheme = URI(baseUrl).scheme ?: "https"
                    "$scheme:$clean"
                } else {
                    URL(URL(baseUrl), clean).toString()
                }
                if (resolved.startsWith("http://", true) || resolved.startsWith("https://", true)) resolved else null
            }.getOrNull()
        }
    }
}
