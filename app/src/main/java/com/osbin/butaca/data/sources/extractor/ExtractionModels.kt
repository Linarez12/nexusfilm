package com.osbin.butaca.data.sources.extractor

import android.content.Context
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.util.IframeStreamExtractor

/**
 * Cookie estructurada capturada durante etapas HTTP para sincronización controlada.
 */
data class ExtractionCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val secure: Boolean = false,
    val httpOnly: Boolean = false,
    val expiresAtMs: Long? = null,
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs != null && expiresAtMs > 0L && nowMs >= expiresAtMs
}

/**
 * Contexto compartido que viaja y se enriquece entre estrategias y etapas de extracción.
 */
data class ExtractionContext(
    val appContext: Context,
    val originalUrl: String,
    val currentUrl: String = originalUrl,
    val domain: String = extractHost(currentUrl),
    val providerId: String = "",
    val contentId: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val expectedFormat: MediaFormat = MediaFormat.UNKNOWN,
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = IframeStreamExtractor.userAgentFor(originalUrl),
    val headers: Map<String, String> = emptyMap(),
    val cookies: List<ExtractionCookie> = emptyList(),
    val subtitles: List<String> = emptyList(),
    val variables: Map<String, String> = emptyMap(),
    val expiresAtMs: Long? = null,
    val stepIndex: Int = 0,
    val maxSteps: Int = 4,
    val visitedUrls: Set<String> = setOf(originalUrl.trim()),
) {
    fun withMergedHeaders(extra: Map<String, String>): ExtractionContext {
        if (extra.isEmpty()) return this
        val merged = LinkedHashMap<String, String>(headers.size + extra.size)
        merged.putAll(headers)
        extra.forEach { (k, v) ->
            if (v.isNotBlank()) merged[k] = v
        }
        return copy(headers = merged)
    }

    fun withAddedCookies(incoming: List<ExtractionCookie>): ExtractionContext {
        if (incoming.isEmpty()) return this
        val byKey = LinkedHashMap<String, ExtractionCookie>()
        cookies.forEach { byKey["${it.domain.lowercase()}|${it.path}|${it.name}"] = it }
        incoming.forEach { c ->
            if (!c.isExpired()) {
                byKey["${c.domain.lowercase()}|${c.path}|${c.name}"] = c
            }
        }
        return copy(cookies = byKey.values.toList())
    }

    fun withAddedSubtitles(subs: List<String>): ExtractionContext {
        if (subs.isEmpty()) return this
        return copy(subtitles = (subtitles + subs).distinct())
    }

    companion object {
        fun extractHost(url: String): String =
            runCatching { java.net.URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
    }
}

sealed interface ExtractionStepResult {
    /** Se obtuvo un stream directo validado y listo para Media3. */
    data class Resolved(
        val stream: IframeStreamExtractor.ExtractedStream,
        val updatedContext: ExtractionContext,
    ) : ExtractionStepResult

    /** Se obtuvo una URL intermedia (ej. iframe o endpoint) para la siguiente etapa. */
    data class ContinueWith(
        val nextUrl: String,
        val updatedContext: ExtractionContext,
        val note: String = "",
    ) : ExtractionStepResult

    /** La estrategia no aplica o no encontró nada concluyente; probar siguiente estrategia. */
    data class NoMatch(
        val reason: String,
        val updatedContext: ExtractionContext? = null,
    ) : ExtractionStepResult

    /** El servidor requiere verificación humana / antibot (no evadir; abrir en WebView visible). */
    data class VerificationRequired(
        val reason: String,
        val updatedContext: ExtractionContext,
    ) : ExtractionStepResult

    /** El servidor o enlace es inválido/no disponible de forma definitiva. */
    data class Unavailable(
        val reason: String,
        val statusCode: Int = 0,
    ) : ExtractionStepResult
}

interface ExtractionStrategy {
    val name: String
    val priority: Int

    fun supports(context: ExtractionContext): Boolean

    suspend fun execute(context: ExtractionContext): ExtractionStepResult
}

data class StrategyTiming(
    val strategyName: String,
    val stepIndex: Int,
    val durationMs: Long,
    val outcome: String,
)

sealed interface PipelineOutcome {
    data class StreamReady(
        val stream: IframeStreamExtractor.ExtractedStream,
        val strategyName: String,
        val context: ExtractionContext,
        val timings: List<StrategyTiming> = emptyList(),
        val totalDurationMs: Long = 0L,
    ) : PipelineOutcome

    data class RequiresWebView(
        val reason: String,
        val context: ExtractionContext,
        val timings: List<StrategyTiming> = emptyList(),
        val totalDurationMs: Long = 0L,
    ) : PipelineOutcome

    data class HumanVerificationRequired(
        val reason: String,
        val context: ExtractionContext,
        val timings: List<StrategyTiming> = emptyList(),
        val totalDurationMs: Long = 0L,
    ) : PipelineOutcome

    data class Unavailable(
        val reason: String,
        val statusCode: Int = 0,
        val timings: List<StrategyTiming> = emptyList(),
        val totalDurationMs: Long = 0L,
    ) : PipelineOutcome
}
