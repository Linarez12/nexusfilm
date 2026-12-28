package com.osbin.butaca.data.sources.extractor

import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.URI

enum class RuleHttpMethod {
    GET,
    POST_FORM,
    POST_JSON,
}

enum class ExpectedResponseType {
    AUTO,
    HTML,
    JSON,
}

/**
 * Regla declarativa local por dominio (sin descarga ni ejecución de scripts remotos).
 */
data class DomainExtractionRule(
    val id: String,
    val hostPatterns: List<Regex>,
    val method: RuleHttpMethod = RuleHttpMethod.GET,
    val targetUrlBuilder: (ExtractionContext) -> String? = { it.currentUrl },
    val headers: Map<String, String> = emptyMap(),
    val formParamsBuilder: (ExtractionContext) -> Map<String, String> = { emptyMap() },
    val jsonBodyBuilder: (ExtractionContext) -> String? = { null },
    val expectedResponse: ExpectedResponseType = ExpectedResponseType.AUTO,
    val customPatterns: List<Regex> = emptyList(),
    val nextStageUrlBuilder: ((ExtractionContext, String) -> String?)? = null,
    val requireVerifiedStream: Boolean = true,
) {
    fun matches(host: String): Boolean =
        host.isNotBlank() && hostPatterns.any { it.containsMatchIn(host.lowercase()) }
}

/**
 * Registro local de reglas declarativas.
 * Solo deben añadirse reglas comprobadas; para cualquier otro dominio se usa el flujo genérico.
 */
object DomainExtractionRules {
    val defaultRules: List<DomainExtractionRule> = emptyList()

    fun findMatchingRules(
        host: String,
        rules: List<DomainExtractionRule> = defaultRules,
    ): List<DomainExtractionRule> = rules.filter { it.matches(host) }
}

/**
 * Estrategia que ejecuta reglas declarativas locales (GET, POST form o POST JSON).
 */
class DomainRuleStrategy(
    private val rulesProvider: () -> List<DomainExtractionRule> = { DomainExtractionRules.defaultRules },
    private val httpClient: OkHttpClient = HttpGetHtmlJsonStrategy.defaultHttpClient,
    private val streamVerifier: (String, String, String, Map<String, String>, List<String>) -> IframeStreamExtractor.ExtractedStream? = { u, ref, ua, hdrs, subs ->
        IframeStreamExtractor.verifyStreamCandidate(u, ref, ua, hdrs, subs, isDurationVerifiedMp4 = false)
    },
) : ExtractionStrategy {

    override val name: String = "DomainRule"
    override val priority: Int = 15

    override fun supports(context: ExtractionContext): Boolean =
        DomainExtractionRules.findMatchingRules(context.domain, rulesProvider()).isNotEmpty()

    override suspend fun execute(context: ExtractionContext): ExtractionStepResult = withContext(Dispatchers.IO) {
        val matching = DomainExtractionRules.findMatchingRules(context.domain, rulesProvider())
        if (matching.isEmpty()) {
            return@withContext ExtractionStepResult.NoMatch("Sin regla declarativa para ${context.domain}")
        }

        var workingCtx = context
        for (rule in matching) {
            val targetUrl = rule.targetUrlBuilder(workingCtx)?.trim().orEmpty()
            if (targetUrl.isBlank()) continue
            workingCtx = workingCtx.withMergedHeaders(rule.headers)

            val response = when (rule.method) {
                RuleHttpMethod.GET -> HttpGetHtmlJsonStrategy.executeHttpGet(
                    httpClient,
                    workingCtx.copy(currentUrl = targetUrl).withMergedHeaders(rule.headers),
                )
                RuleHttpMethod.POST_FORM -> HttpGetHtmlJsonStrategy.executeHttpPost(
                    client = httpClient,
                    context = workingCtx,
                    targetUrl = targetUrl,
                    formParams = rule.formParamsBuilder(workingCtx),
                    jsonBody = null,
                    extraHeaders = rule.headers,
                )
                RuleHttpMethod.POST_JSON -> HttpGetHtmlJsonStrategy.executeHttpPost(
                    client = httpClient,
                    context = workingCtx,
                    targetUrl = targetUrl,
                    formParams = emptyMap(),
                    jsonBody = rule.jsonBodyBuilder(workingCtx) ?: "{}",
                    extraHeaders = rule.headers,
                )
            } ?: continue

            workingCtx = response.updatedContext
            if (response.statusCode in listOf(404, 410)) {
                return@withContext ExtractionStepResult.Unavailable("Regla ${rule.id}: HTTP ${response.statusCode}", response.statusCode)
            }
            if (response.statusCode !in 200..299) {
                continue
            }

            val customUrls = rule.customPatterns.flatMap { rx ->
                rx.findAll(response.body).map { m ->
                    (if (m.groupValues.size > 1) m.groupValues[1] else m.value).replace("\\/", "/")
                }.toList()
            }

            val analyzed = when (rule.expectedResponse) {
                ExpectedResponseType.JSON -> HttpGetHtmlJsonStrategy.analyzeJsonPayload(response.body, targetUrl)
                ExpectedResponseType.HTML -> HttpGetHtmlJsonStrategy.analyzeHtmlPayload(response.body, targetUrl)
                ExpectedResponseType.AUTO -> {
                    val ct = response.contentType.lowercase()
                    if (ct.contains("json") || response.body.trimStart().startsWith("{") || response.body.trimStart().startsWith("[")) {
                        HttpGetHtmlJsonStrategy.analyzeJsonPayload(response.body, targetUrl)
                    } else {
                        HttpGetHtmlJsonStrategy.analyzeHtmlPayload(response.body, targetUrl)
                    }
                }
            }

            workingCtx = workingCtx.withAddedSubtitles(analyzed.subtitles)
            val candidates = (customUrls + analyzed.streamCandidates).distinct()
            val reqHdrs = buildRequestHeaders(workingCtx)

            for (candidate in candidates) {
                if (rule.requireVerifiedStream) {
                    val verified = streamVerifier(
                        candidate,
                        workingCtx.referer.ifBlank { targetUrl },
                        workingCtx.userAgent,
                        reqHdrs,
                        workingCtx.subtitles,
                    )
                    if (verified != null) {
                        return@withContext ExtractionStepResult.Resolved(verified, workingCtx)
                    }
                } else {
                    val mime = IframeStreamExtractor.inferMimeType(candidate)
                    return@withContext ExtractionStepResult.Resolved(
                        IframeStreamExtractor.ExtractedStream(candidate, reqHdrs, workingCtx.subtitles, mime),
                        workingCtx,
                    )
                }
            }

            val nextUrl = rule.nextStageUrlBuilder?.invoke(workingCtx, response.body)
                ?: analyzed.iframeCandidates.firstOrNull { it !in workingCtx.visitedUrls }
            if (!nextUrl.isNullOrBlank() && nextUrl !in workingCtx.visitedUrls && workingCtx.stepIndex + 1 < workingCtx.maxSteps) {
                val origin = runCatching {
                    val u = URI(workingCtx.currentUrl)
                    "${u.scheme}://${u.host}"
                }.getOrDefault("")
                return@withContext ExtractionStepResult.ContinueWith(
                    nextUrl = nextUrl,
                    updatedContext = workingCtx.copy(
                        currentUrl = nextUrl,
                        domain = ExtractionContext.extractHost(nextUrl),
                        referer = targetUrl,
                        origin = origin,
                        stepIndex = workingCtx.stepIndex + 1,
                        visitedUrls = workingCtx.visitedUrls + nextUrl,
                    ),
                    note = "Siguiente etapa desde regla ${rule.id}",
                )
            }
        }

        ExtractionStepResult.NoMatch("Ninguna regla produjo un stream", workingCtx)
    }
}
