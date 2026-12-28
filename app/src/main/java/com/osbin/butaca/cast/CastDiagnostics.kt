package com.osbin.butaca.cast

import android.util.Log
import com.osbin.butaca.util.IframeStreamExtractor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

enum class CastFailureReason(val userMessage: String) {
    INVALID_URL("El enlace del video no es válido"),
    ACCESS_DENIED("El servidor denegó el acceso al video (403/401)"),
    TOKEN_EXPIRED("El enlace temporal expiró; vuelve a cargar el video"),
    REFERER_ERROR("El servidor exige un Referer autorizado"),
    CORS_ERROR("El servidor bloquea la reproducción remota por CORS"),
    INCOMPATIBLE_FORMAT("Formato de video no compatible con este televisor"),
    CONNECTIVITY("Error de red al conectar con el servidor del video"),
    HLS_SEGMENT_ERROR("Error al descargar segmentos del stream HLS"),
    RECEIVER_ERROR("El receptor Chromecast no pudo iniciar la reproducción"),
}

enum class CastStrategy {
    DIRECT,
    PROXY_FULL_HEADERS,
    PROXY_CLEAN_HEADERS,
    PROXY_ORIGIN_REFERER,
}

enum class HlsPlaylistKind {
    NONE,
    MASTER,
    MEDIA,
}

data class CastAnalysisResult(
    val finalUrl: String,
    val resolvedMime: String,
    val strategy: CastStrategy,
    val hlsKind: HlsPlaylistKind = HlsPlaylistKind.NONE,
    val hasVariants: Boolean = false,
    val hasFmp4: Boolean = false,
    val hasAltAudio: Boolean = false,
    val hasDisguisedSegments: Boolean = false,
    val httpCode: Int = 200,
    val redirectCount: Int = 0,
    val failureReason: CastFailureReason? = null,
)

object CastDiagnostics {
    private const val TAG = "ButacaCastDiag"

    private val probeClient: OkHttpClient by lazy {
        IframeStreamExtractor.playerOkHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val sensitiveQueryParams = setOf(
        "token", "sig", "signature", "x-signature", "expires", "x-expires",
        "key", "auth", "authorization", "lk3s", "pt", "pg", "hdnea", "hmac",
        "policy", "key-pair-id", "md5", "hash",
    )

    fun redactUrl(rawUrl: String): String {
        if (rawUrl.isBlank()) return ""
        return runCatching {
            val qIdx = rawUrl.indexOf('?')
            if (qIdx < 0) return@runCatching rawUrl
            val base = rawUrl.substring(0, qIdx)
            val query = rawUrl.substring(qIdx + 1)
            val redacted = query.split('&').joinToString("&") { pair ->
                val eq = pair.indexOf('=')
                if (eq <= 0) pair
                else {
                    val k = pair.substring(0, eq)
                    if (k.lowercase() in sensitiveQueryParams || k.lowercase().contains("token") || k.lowercase().contains("sig")) {
                        "$k=***"
                    } else {
                        pair
                    }
                }
            }
            "$base?$redacted"
        }.getOrDefault(rawUrl.substringBefore('?'))
    }

    fun redactHeaders(headers: Map<String, String>): String =
        headers.keys.joinToString(", ") { k ->
            if (k.equals("Cookie", true) || k.equals("Authorization", true)) "$k=[REDACTED]" else k
        }

    fun classifyHttpFailure(code: Int, headers: Map<String, String> = emptyMap()): CastFailureReason = when (code) {
        401 -> CastFailureReason.ACCESS_DENIED
        403 -> {
            val hasRef = headers.keys.any { it.equals("Referer", true) }
            if (!hasRef) CastFailureReason.REFERER_ERROR else CastFailureReason.ACCESS_DENIED
        }
        410 -> CastFailureReason.TOKEN_EXPIRED
        404 -> CastFailureReason.TOKEN_EXPIRED
        415 -> CastFailureReason.INCOMPATIBLE_FORMAT
        else -> CastFailureReason.CONNECTIVITY
    }

    fun analyzeStream(
        url: String,
        hintMime: String?,
        headers: Map<String, String>,
        hasSubtitles: Boolean,
    ): CastAnalysisResult {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return CastAnalysisResult(
                finalUrl = url,
                resolvedMime = CastMime.resolve(url, hintMime),
                strategy = CastStrategy.DIRECT,
                httpCode = 0,
                failureReason = CastFailureReason.INVALID_URL,
            )
        }

        val effectiveHeaders = buildMap {
            putAll(headers)
            if (keys.none { it.equals("User-Agent", true) }) {
                put("User-Agent", IframeStreamExtractor.userAgentFor(url))
            }
        }

        var currentUrl = url
        var redirects = 0
        var lastCode = 0
        var lastCt = ""
        var corsAllowed = false
        var snippetText = ""

        try {
            var done = false
            for (hop in 0..5) {
                if (done) break
                val rb = Request.Builder().url(currentUrl).get()
                effectiveHeaders.forEach { (k, v) ->
                    if (v.isNotBlank() && !k.equals("Host", true) && !k.equals("Range", true)) {
                        rb.header(k, v)
                    }
                }
                rb.header("Range", "bytes=0-4095")

                probeClient.newCall(rb.build()).execute().use { resp ->
                    lastCode = resp.code
                    if (lastCode in 300..399) {
                        val loc = resp.header("Location")?.trim()
                        if (loc.isNullOrBlank()) {
                            return CastAnalysisResult(
                                finalUrl = currentUrl,
                                resolvedMime = CastMime.resolve(currentUrl, hintMime),
                                strategy = CastStrategy.PROXY_FULL_HEADERS,
                                httpCode = lastCode,
                                redirectCount = redirects,
                                failureReason = CastFailureReason.CONNECTIVITY,
                            )
                        }
                        currentUrl = java.net.URL(java.net.URL(currentUrl), loc).toString()
                        redirects++
                        return@use
                    }

                    lastCt = (resp.header("Content-Type") ?: "").lowercase()
                    val acao = resp.header("Access-Control-Allow-Origin")?.trim().orEmpty()
                    corsAllowed = acao == "*" || acao.startsWith("http", true)

                    if (lastCode !in 200..299) {
                        val reason = classifyHttpFailure(lastCode, effectiveHeaders)
                        runCatching { Log.w(TAG, "Probe HTTP $lastCode ($reason) en ${redactUrl(currentUrl)}") }
                        return CastAnalysisResult(
                            finalUrl = currentUrl,
                            resolvedMime = CastMime.resolve(currentUrl, hintMime),
                            strategy = CastStrategy.PROXY_FULL_HEADERS,
                            httpCode = lastCode,
                            redirectCount = redirects,
                            failureReason = reason,
                        )
                    }

                    val bodyBytes = resp.body?.byteStream()?.use { stream ->
                        val buf = ByteArray(4096)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (total < 4096) {
                            val n = stream.read(buf, 0, minOf(buf.size, 4096 - total))
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            total += n
                        }
                        out.toByteArray()
                    } ?: ByteArray(0)
                    snippetText = String(bodyBytes, Charsets.UTF_8)
                    done = true
                }
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Probe error ${e.javaClass.simpleName}: ${e.message} en ${redactUrl(currentUrl)}") }
            return CastAnalysisResult(
                finalUrl = currentUrl,
                resolvedMime = CastMime.resolve(currentUrl, hintMime),
                strategy = CastStrategy.PROXY_FULL_HEADERS,
                httpCode = lastCode,
                redirectCount = redirects,
                failureReason = CastFailureReason.CONNECTIVITY,
            )
        }

        val trimmed = snippetText.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val isHls = trimmed.startsWith("#EXTM3U") || lastCt.contains("mpegurl")
        val isDash = trimmed.contains("<MPD", ignoreCase = true) || lastCt.contains("dash+xml")

        val resolvedMime = when {
            isHls -> "application/x-mpegURL"
            isDash -> "application/dash+xml"
            else -> CastMime.resolve(currentUrl, lastCt.ifBlank { hintMime })
        }

        val hlsKind = when {
            !isHls -> HlsPlaylistKind.NONE
            trimmed.contains("#EXT-X-STREAM-INF", ignoreCase = true) -> HlsPlaylistKind.MASTER
            else -> HlsPlaylistKind.MEDIA
        }
        val hasVariants = hlsKind == HlsPlaylistKind.MASTER
        val hasFmp4 = isHls && trimmed.contains("#EXT-X-MAP", ignoreCase = true)
        val hasAltAudio = isHls && trimmed.contains("#EXT-X-MEDIA:TYPE=AUDIO", ignoreCase = true)
        val hasDisguisedSegments = isHls && (
            trimmed.contains(".image", ignoreCase = true) ||
                trimmed.contains(".png", ignoreCase = true) ||
                trimmed.contains("tiktokcdn", ignoreCase = true)
            )

        val needsProxy = headers.isNotEmpty() ||
            hasSubtitles ||
            isHls ||
            isDash ||
            !corsAllowed ||
            redirects > 0 ||
            hasDisguisedSegments

        val strategy = if (needsProxy) CastStrategy.PROXY_FULL_HEADERS else CastStrategy.DIRECT

        runCatching {
            Log.d(
                TAG,
                "Diagnóstico: url=${redactUrl(currentUrl)} mime=$resolvedMime hls=$hlsKind " +
                    "variants=$hasVariants fmp4=$hasFmp4 cors=$corsAllowed redirects=$redirects " +
                    "headers=[${redactHeaders(effectiveHeaders)}] -> strategy=$strategy",
            )
        }

        return CastAnalysisResult(
            finalUrl = currentUrl,
            resolvedMime = resolvedMime,
            strategy = strategy,
            hlsKind = hlsKind,
            hasVariants = hasVariants,
            hasFmp4 = hasFmp4,
            hasAltAudio = hasAltAudio,
            hasDisguisedSegments = hasDisguisedSegments,
            httpCode = lastCode.takeIf { it > 0 } ?: 200,
            redirectCount = redirects,
            failureReason = null,
        )
    }

    fun nextFallbackStrategy(current: CastStrategy): CastStrategy? = when (current) {
        CastStrategy.DIRECT -> CastStrategy.PROXY_FULL_HEADERS
        CastStrategy.PROXY_FULL_HEADERS -> CastStrategy.PROXY_CLEAN_HEADERS
        CastStrategy.PROXY_CLEAN_HEADERS -> CastStrategy.PROXY_ORIGIN_REFERER
        CastStrategy.PROXY_ORIGIN_REFERER -> null
    }
}
