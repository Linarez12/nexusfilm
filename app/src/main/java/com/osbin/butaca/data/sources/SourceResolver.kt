package com.osbin.butaca.data.sources

import android.content.Context
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.sources.extractor.ExtractionContext
import com.osbin.butaca.data.sources.extractor.ExtractionPipeline
import com.osbin.butaca.data.sources.extractor.PipelineOutcome
import com.osbin.butaca.util.IframeStreamExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

sealed interface ResolutionOutcome {
    data class Success(val media: ResolvedMedia) : ResolutionOutcome
    data class EmbedAvailable(val embedPlayable: Playable, val reason: String) : ResolutionOutcome
    data class HumanVerificationRequired(val embedPlayable: Playable, val reason: String) : ResolutionOutcome
    data class Failed(val source: NormalizedSource, val reason: String) : ResolutionOutcome
}

/**
 * Capa de resolución separada (inspirada en Film Plus 1.4.7):
 * - Valida URL y expiración de fuentes directas.
 * - Resuelve embeds autorizados usando [IframeStreamExtractor] cuando corresponde.
 * - Construye [Playable] conservando clave de historial, metadatos y posición de reproducción.
 */
object SourceResolver {
    private const val EXTRACTION_CACHE_TTL_MS = 10 * 60_000L
    private const val NON_DIRECT_CACHE_TTL_MS = 3 * 60_000L

    private data class CachedExtraction(
        val extracted: IframeStreamExtractor.ExtractedStream?,
        val nonDirectReason: String? = null,
        val requiresVerification: Boolean = false,
        val savedAtMs: Long,
        val expiresAtMs: Long,
        val sourceUrl: String,
    )

    private val extractedCache = ConcurrentHashMap<String, CachedExtraction>()
    private val defaultPipeline: ExtractionPipeline by lazy { ExtractionPipeline.createDefault() }

    fun clearCache() {
        extractedCache.clear()
    }

    fun buildCacheKey(source: NormalizedSource, continueMeta: ContinueWatchingMeta? = null): String {
        val cleanUrl = source.url.trim()
        val s = continueMeta?.season ?: -1
        val e = continueMeta?.episode ?: -1
        return "${source.providerId}|${source.contentId}|$s|$e|$cleanUrl"
    }

    fun invalidate(source: NormalizedSource, continueMeta: ContinueWatchingMeta? = null) {
        extractedCache.remove(buildCacheKey(source, continueMeta))
    }

    fun invalidateByUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        extractedCache.entries.removeIf { (_, v) ->
            v.sourceUrl == clean || v.extracted?.url?.trim() == clean
        }
    }

    fun isUrlExpired(url: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val rawQuery = runCatching { URI(url).rawQuery }.getOrNull() ?: return false
        var expStr: String? = null
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = pair.substring(0, idx).lowercase()
            if (k == "expires" || k == "x-expires" || k == "exp") {
                expStr = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()
                break
            }
        }
        val exp = expStr?.toLongOrNull() ?: return false
        val expMs = if (exp < 10_000_000_000L) exp * 1000L else exp
        return nowMs >= expMs
    }

    fun toPlayable(
        source: NormalizedSource,
        title: String,
        watchKey: String,
        continueMeta: ContinueWatchingMeta? = null,
        resumePositionMs: Long = 0L,
        alternatives: List<NormalizedSource> = emptyList(),
        extracted: IframeStreamExtractor.ExtractedStream? = null,
        skipPreExtract: Boolean = false,
    ): Playable {
        val finalUrl = extracted?.url ?: source.url
        val finalType = when {
            extracted != null -> "direct"
            source.mediaFormat == MediaFormat.YOUTUBE -> "youtube"
            source.isDirect() || IframeStreamExtractor.isDirectStreamUrl(finalUrl) -> "direct"
            else -> "embed"
        }
        val mergedHeaders = buildMap {
            putAll(source.headers)
            if (extracted != null) putAll(extracted.headers)
        }
        val mergedSubs = (source.subtitles + (extracted?.subtitles ?: emptyList())).distinct()
        val mime = extracted?.mimeType ?: source.mimeType ?: IframeStreamExtractor.inferMimeType(finalUrl)

        return Playable(
            url = finalUrl,
            type = finalType,
            title = title,
            key = watchKey,
            headers = mergedHeaders,
            subtitles = mergedSubs,
            mimeType = mime,
            sourceUrl = if (finalType == "embed" || extracted != null) source.url else "",
            continueMeta = continueMeta?.copy(
                serverName = source.serverName,
                serverLink = finalUrl,
                serverType = finalType,
                headers = mergedHeaders,
            ),
            resumePositionMs = resumePositionMs,
            alternativeSources = alternatives,
            skipPreExtract = skipPreExtract,
        )
    }

    suspend fun resolve(
        context: Context,
        source: NormalizedSource,
        title: String,
        watchKey: String,
        continueMeta: ContinueWatchingMeta? = null,
        resumePositionMs: Long = 0L,
        alternatives: List<NormalizedSource> = emptyList(),
        forceRefresh: Boolean = false,
        pipeline: ExtractionPipeline = defaultPipeline,
        extractor: (suspend (Context, String) -> IframeStreamExtractor.ExtractedStream?)? = null,
    ): ResolutionOutcome = withContext(Dispatchers.IO) {
        val cleanUrl = source.url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext ResolutionOutcome.Failed(source, "URL de fuente no válida")
        }

        if (source.isExpired() || isUrlExpired(cleanUrl)) {
            ServerPerformanceHistory.recordOutcome(source, ExtractionOutcomeKind.FAILED_OR_EXPIRED, System.currentTimeMillis())
            return@withContext ResolutionOutcome.Failed(
                source.copy(availability = SourceAvailability.EXPIRED),
                "El enlace temporal ha expirado",
            )
        }

        if (source.mediaFormat == MediaFormat.YOUTUBE || source.isDirect() || IframeStreamExtractor.isDirectStreamUrl(cleanUrl)) {
            val playable = toPlayable(
                source = source,
                title = title,
                watchKey = watchKey,
                continueMeta = continueMeta,
                resumePositionMs = resumePositionMs,
                alternatives = alternatives,
            )
            ServerPerformanceHistory.recordOutcome(source, classifyKind(playable.url, playable.mimeType))
            return@withContext ResolutionOutcome.Success(ResolvedMedia(source, playable))
        }

        val cacheKey = buildCacheKey(source, continueMeta)
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = extractedCache[cacheKey]
            if (cached != null) {
                val withinTtl = now < cached.expiresAtMs
                val cachedStream = cached.extracted
                if (withinTtl && cachedStream != null && !isUrlExpired(cachedStream.url, now)) {
                    val playable = toPlayable(
                        source = source,
                        title = title,
                        watchKey = watchKey,
                        continueMeta = continueMeta,
                        resumePositionMs = resumePositionMs,
                        alternatives = alternatives,
                        extracted = cachedStream,
                    )
                    ServerPerformanceHistory.recordOutcome(source, classifyKind(playable.url, playable.mimeType), now)
                    return@withContext ResolutionOutcome.Success(ResolvedMedia(source, playable))
                } else if (withinTtl && cachedStream == null) {
                    val embedPlayable = toPlayable(
                        source = source,
                        title = title,
                        watchKey = watchKey,
                        continueMeta = continueMeta,
                        resumePositionMs = resumePositionMs,
                        alternatives = alternatives,
                        skipPreExtract = true,
                    )
                    return@withContext if (cached.requiresVerification) {
                        ResolutionOutcome.HumanVerificationRequired(
                            embedPlayable,
                            cached.nonDirectReason ?: UserErrorMapper.fromResolutionReason("captcha"),
                        )
                    } else {
                        ResolutionOutcome.EmbedAvailable(
                            embedPlayable,
                            cached.nonDirectReason ?: "No se pudo obtener un enlace directo; listo para reproducir en modo web.",
                        )
                    }
                } else {
                    extractedCache.remove(cacheKey)
                    ServerPerformanceHistory.recordOutcome(source, ExtractionOutcomeKind.FAILED_OR_EXPIRED, now)
                }
            }
        }

        var verificationReason: String? = null
        val extracted: IframeStreamExtractor.ExtractedStream? = if (extractor != null) {
            if (IframeStreamExtractor.shouldSkipHeadlessExtraction(cleanUrl)) {
                null
            } else {
                runCatching { extractor(context, cleanUrl) }.getOrNull()
            }
        } else {
            val ctx = ExtractionContext(
                appContext = context,
                originalUrl = cleanUrl,
                currentUrl = cleanUrl,
                providerId = source.providerId,
                contentId = source.contentId,
                season = continueMeta?.season,
                episode = continueMeta?.episode,
                expectedFormat = source.mediaFormat,
                headers = source.headers,
                subtitles = source.subtitles,
                expiresAtMs = source.expiresAtMs,
            )
            when (val outcome = pipeline.run(ctx)) {
                is PipelineOutcome.StreamReady -> outcome.stream
                is PipelineOutcome.HumanVerificationRequired -> {
                    verificationReason = outcome.reason
                    null
                }
                is PipelineOutcome.Unavailable -> {
                    ServerPerformanceHistory.recordOutcome(source, ExtractionOutcomeKind.FAILED_OR_EXPIRED, now)
                    return@withContext ResolutionOutcome.Failed(source, outcome.reason)
                }
                is PipelineOutcome.RequiresWebView -> null
            }
        }

        if (extracted != null && extracted.url.isNotBlank() && !isUrlExpired(extracted.url, now)) {
            val ttlLimit = now + EXTRACTION_CACHE_TTL_MS
            val exp = source.expiresAtMs?.takeIf { it > now }?.let { minOf(it, ttlLimit) } ?: ttlLimit
            extractedCache[cacheKey] = CachedExtraction(
                extracted = extracted,
                savedAtMs = now,
                expiresAtMs = exp,
                sourceUrl = cleanUrl,
            )
            val playable = toPlayable(
                source = source,
                title = title,
                watchKey = watchKey,
                continueMeta = continueMeta,
                resumePositionMs = resumePositionMs,
                alternatives = alternatives,
                extracted = extracted,
            )
            ServerPerformanceHistory.recordOutcome(source, classifyKind(playable.url, playable.mimeType), now)
            return@withContext ResolutionOutcome.Success(ResolvedMedia(source, playable))
        }

        val embedPlayable = toPlayable(
            source = source,
            title = title,
            watchKey = watchKey,
            continueMeta = continueMeta,
            resumePositionMs = resumePositionMs,
            alternatives = alternatives,
            skipPreExtract = true,
        )
        if (verificationReason != null) {
            val friendly = UserErrorMapper.fromResolutionReason(verificationReason!!)
            extractedCache[cacheKey] = CachedExtraction(
                extracted = null,
                nonDirectReason = friendly,
                requiresVerification = true,
                savedAtMs = now,
                expiresAtMs = now + NON_DIRECT_CACHE_TTL_MS,
                sourceUrl = cleanUrl,
            )
            ServerPerformanceHistory.recordOutcome(source, ExtractionOutcomeKind.VERIFICATION_REQUIRED, now)
            return@withContext ResolutionOutcome.HumanVerificationRequired(
                embedPlayable,
                friendly,
            )
        }
        val webReason = if (IframeStreamExtractor.shouldSkipHeadlessExtraction(cleanUrl)) {
            "Este servidor requiere reproductor web interactivo."
        } else {
            "No se pudo obtener un enlace directo; listo para reproducir en modo web."
        }
        extractedCache[cacheKey] = CachedExtraction(
            extracted = null,
            nonDirectReason = webReason,
            requiresVerification = false,
            savedAtMs = now,
            expiresAtMs = now + NON_DIRECT_CACHE_TTL_MS,
            sourceUrl = cleanUrl,
        )
        ServerPerformanceHistory.recordOutcome(source, ExtractionOutcomeKind.WEBVIEW_REQUIRED, now)
        ResolutionOutcome.EmbedAvailable(embedPlayable, webReason)
    }

    internal fun classifyKind(url: String, mimeType: String?): ExtractionOutcomeKind {
        val lower = url.lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        return when {
            mimeType == "application/x-mpegURL" || IframeStreamExtractor.isHlsOrDashUrl(lower) && !path.endsWith(".mpd") ->
                ExtractionOutcomeKind.HLS_DIRECT
            mimeType == "application/dash+xml" || path.endsWith(".mpd") || lower.contains(".mpd?") ->
                ExtractionOutcomeKind.DASH_DIRECT
            path.endsWith(".mp4") || lower.contains(".mp4?") ->
                ExtractionOutcomeKind.MP4_DIRECT
            else -> ExtractionOutcomeKind.OTHER_DIRECT
        }
    }
}
