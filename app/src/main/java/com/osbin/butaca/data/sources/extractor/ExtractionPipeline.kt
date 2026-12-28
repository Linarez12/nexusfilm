package com.osbin.butaca.data.sources.extractor

import android.util.Log
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Orquestador multi-etapa para la extracción de streams directos.
 * - Ejecuta estrategias en orden de prioridad.
 * - Encadena etapas intermedias (ContinueWith) conservando encabezados, cookies y subtítulos.
 * - Deduplica ejecuciones concurrentes sobre la misma clave de fuente.
 * - Respeta cancelación y timeouts sin acumular esperas innecesarias.
 */
class ExtractionPipeline(
    private val strategies: List<ExtractionStrategy>,
    private val perStrategyTimeoutMs: Long = 14_000L,
    private val totalPipelineTimeoutMs: Long = 20_000L,
) {
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<PipelineOutcome>>()

    private fun logD(msg: String) {
        runCatching { Log.d("ExtractionPipeline", msg) }
    }

    suspend fun run(initialContext: ExtractionContext): PipelineOutcome {
        val flightKey = buildString {
            append(initialContext.providerId).append('|')
            append(initialContext.contentId).append('|')
            append(initialContext.season ?: -1).append('|')
            append(initialContext.episode ?: -1).append('|')
            append(initialContext.originalUrl.trim())
        }

        val existing = inFlight[flightKey]
        if (existing != null && !existing.isCompleted) {
            return existing.await()
        }

        val owned = CompletableDeferred<PipelineOutcome>()
        val racer = inFlight.putIfAbsent(flightKey, owned)
        if (racer != null && !racer.isCompleted) {
            return racer.await()
        }

        val startNs = System.nanoTime()
        return try {
            val outcome = withTimeoutOrNull(totalPipelineTimeoutMs) {
                executeMultiStage(initialContext, startNs)
            } ?: PipelineOutcome.RequiresWebView(
                reason = "Tiempo límite de extracción agotado",
                context = initialContext,
                totalDurationMs = elapsedMs(startNs),
            )
            owned.complete(outcome)
            outcome
        } catch (ce: CancellationException) {
            owned.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val fallback = PipelineOutcome.RequiresWebView(
                reason = t.message ?: "Error durante la extracción",
                context = initialContext,
                totalDurationMs = elapsedMs(startNs),
            )
            owned.complete(fallback)
            fallback
        } finally {
            inFlight.remove(flightKey, owned)
        }
    }

    private fun elapsedMs(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

    private suspend fun executeMultiStage(startContext: ExtractionContext, pipelineStartNs: Long): PipelineOutcome {
        val ordered = strategies.sortedBy { it.priority }
        val timings = mutableListOf<StrategyTiming>()
        var ctx = startContext

        while (ctx.stepIndex < ctx.maxSteps) {
            var advancedToNextStage = false
            var lastUnavailable: ExtractionStepResult.Unavailable? = null

            for (strategy in ordered) {
                if (!strategy.supports(ctx)) continue

                val stepStartNs = System.nanoTime()
                val stepRes = try {
                    withTimeoutOrNull(perStrategyTimeoutMs) {
                        strategy.execute(ctx)
                    } ?: ExtractionStepResult.NoMatch("Timeout en ${strategy.name}")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    logD("Error en estrategia ${strategy.name}: ${t.javaClass.simpleName}")
                    ExtractionStepResult.NoMatch("Error en ${strategy.name}")
                }
                val stepMs = elapsedMs(stepStartNs)
                timings.add(
                    StrategyTiming(
                        strategyName = strategy.name,
                        stepIndex = ctx.stepIndex,
                        durationMs = stepMs,
                        outcome = stepRes.javaClass.simpleName,
                    )
                )

                when (stepRes) {
                    is ExtractionStepResult.Resolved -> {
                        val totalMs = elapsedMs(pipelineStartNs)
                        logD("Resolved via ${strategy.name} in ${totalMs}ms (steps=${timings.size})")
                        return PipelineOutcome.StreamReady(
                            stream = stepRes.stream,
                            strategyName = strategy.name,
                            context = stepRes.updatedContext,
                            timings = timings.toList(),
                            totalDurationMs = totalMs,
                        )
                    }
                    is ExtractionStepResult.ContinueWith -> {
                        ctx = stepRes.updatedContext
                        advancedToNextStage = true
                        break
                    }
                    is ExtractionStepResult.NoMatch -> {
                        stepRes.updatedContext?.let { ctx = it }
                    }
                    is ExtractionStepResult.VerificationRequired -> {
                        return PipelineOutcome.HumanVerificationRequired(
                            reason = stepRes.reason,
                            context = stepRes.updatedContext,
                            timings = timings.toList(),
                            totalDurationMs = elapsedMs(pipelineStartNs),
                        )
                    }
                    is ExtractionStepResult.Unavailable -> {
                        lastUnavailable = stepRes
                    }
                }
            }

            if (lastUnavailable != null && !advancedToNextStage) {
                return PipelineOutcome.Unavailable(
                    reason = lastUnavailable.reason,
                    statusCode = lastUnavailable.statusCode,
                    timings = timings.toList(),
                    totalDurationMs = elapsedMs(pipelineStartNs),
                )
            }
            if (!advancedToNextStage) {
                break
            }
        }

        val totalMs = elapsedMs(pipelineStartNs)
        logD("RequiresWebView after ${totalMs}ms (steps=${timings.size})")
        return PipelineOutcome.RequiresWebView(
            reason = if (IframeStreamExtractor.shouldSkipHeadlessExtraction(ctx.currentUrl)) {
                "Este servidor requiere reproductor WebView interactivo"
            } else {
                "No se pudo extraer un enlace directo compatible"
            },
            context = ctx,
            timings = timings.toList(),
            totalDurationMs = totalMs,
        )
    }

    companion object {
        fun createDefault(
            rulesProvider: () -> List<DomainExtractionRule> = { DomainExtractionRules.defaultRules },
            headlessStrategy: ExtractionStrategy = HeadlessWebViewStrategy(),
        ): ExtractionPipeline = ExtractionPipeline(
            strategies = listOf(
                DirectStreamStrategy(),
                DomainRuleStrategy(rulesProvider = rulesProvider),
                HttpGetHtmlJsonStrategy(),
                headlessStrategy,
            ),
        )
    }
}

/**
 * Estrategia que envuelve el WebView headless existente de IframeStreamExtractor
 * cuando las estrategias HTTP previas no consiguieron extraer un stream directo.
 */
class HeadlessWebViewStrategy(
    private val statusExtractor: suspend (ExtractionContext) -> IframeStreamExtractor.HeadlessOutcome = { ctx ->
        IframeStreamExtractor.extractHeadlessWithStatus(ctx.appContext, ctx.currentUrl)
    },
) : ExtractionStrategy {

    override val name: String = "HeadlessWebView"
    override val priority: Int = 50

    override fun supports(context: ExtractionContext): Boolean =
        !IframeStreamExtractor.shouldSkipHeadlessExtraction(context.currentUrl)

    override suspend fun execute(context: ExtractionContext): ExtractionStepResult {
        CookieBridge.syncToWebView(context.currentUrl, context.cookies)
        return when (val out = statusExtractor(context)) {
            is IframeStreamExtractor.HeadlessOutcome.Stream -> {
                val extracted = out.stream
                val mergedSubs = (context.subtitles + extracted.subtitles).distinct()
                val mergedHeaders = buildMap {
                    putAll(context.headers)
                    putAll(extracted.headers)
                }
                ExtractionStepResult.Resolved(
                    stream = extracted.copy(headers = mergedHeaders, subtitles = mergedSubs),
                    updatedContext = context.withAddedSubtitles(mergedSubs),
                )
            }
            is IframeStreamExtractor.HeadlessOutcome.VerificationRequired -> {
                ExtractionStepResult.VerificationRequired(out.reason, context)
            }
            IframeStreamExtractor.HeadlessOutcome.NotFound -> {
                ExtractionStepResult.NoMatch("WebView headless no detectó stream directo", context)
            }
        }
    }
}
