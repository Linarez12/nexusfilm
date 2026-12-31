package com.osbin.butaca.data.sources

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

data class ProviderSearchReport(
    val providerId: String,
    val providerName: String,
    val priority: Int,
    val foundCount: Int,
    val latencyMs: Long,
    val error: String? = null,
)

data class SourceSearchResult(
    val sources: List<NormalizedSource>,
    val reports: List<ProviderSearchReport>,
)

/**
 * Orquestador multiproveedor inspirado en Film Plus 1.4.7:
 * - Consulta proveedores habilitados ordenados por prioridad (WordPress prioridad 1).
 * - Aísla fallos y timeouts por proveedor para que uno defectuoso no bloquee a los demás.
 * - Conserva resultados de WordPress primero y también obtiene alternativas habilitadas.
 * - Deduplica enlaces repetidos preservando el proveedor de origen de mayor prioridad.
 */
class SourceSearchEngine(
    private val perProviderTimeoutMs: Long = 20_000L,
    private val cacheTtlMs: Long = 120_000L,
    private val adaptersProvider: suspend () -> List<Pair<ProviderConfig, MediaSourceAdapter>>,
) {
    private data class CacheEntry(val result: SourceSearchResult, val savedAtMs: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun searchMovieSources(
        query: SourceQuery,
        forceRefresh: Boolean = false,
        onProgress: (suspend (SourceSearchResult) -> Unit)? = null,
    ): SourceSearchResult {
        val origPart = query.originalTitle?.let { WordPressSourceAdapter.normalizeTitle(it) }.orEmpty()
        val cacheKey = "movie:${query.wpItemId ?: 0}:${query.tmdbId.orEmpty()}:${query.isSeries}:${query.releaseYear ?: 0}:${WordPressSourceAdapter.normalizeTitle(query.title)}:$origPart"
        if (!forceRefresh) {
            cache[cacheKey]?.let { entry ->
                if (System.currentTimeMillis() - entry.savedAtMs <= cacheTtlMs) {
                    onProgress?.invoke(entry.result)
                    return entry.result
                }
            }
        }
        val result = executeSearch(cacheKey, onProgress) { adapter -> adapter.findMovieSources(query) }
        if (result.sources.isNotEmpty()) {
            cache[cacheKey] = CacheEntry(result, System.currentTimeMillis())
        }
        return result
    }

    suspend fun searchEpisodeSources(
        query: SourceQuery,
        season: Int,
        episode: Int,
        forceRefresh: Boolean = false,
        onProgress: (suspend (SourceSearchResult) -> Unit)? = null,
    ): SourceSearchResult {
        val origPart = query.originalTitle?.let { WordPressSourceAdapter.normalizeTitle(it) }.orEmpty()
        val cacheKey = "ep:${query.wpItemId ?: 0}:${query.tmdbId.orEmpty()}:${query.releaseYear ?: 0}:${WordPressSourceAdapter.normalizeTitle(query.title)}:$origPart:s${season}e${episode}"
        if (!forceRefresh) {
            cache[cacheKey]?.let { entry ->
                if (System.currentTimeMillis() - entry.savedAtMs <= cacheTtlMs) {
                    onProgress?.invoke(entry.result)
                    return entry.result
                }
            }
        }
        val result = executeSearch(cacheKey, onProgress) { adapter -> adapter.findEpisodeSources(query, season, episode) }
        if (result.sources.isNotEmpty()) {
            cache[cacheKey] = CacheEntry(result, System.currentTimeMillis())
        }
        return result
    }

    fun clearCache() {
        cache.clear()
    }

    private suspend fun executeSearch(
        @Suppress("UNUSED_PARAMETER") cacheKey: String,
        onProgress: (suspend (SourceSearchResult) -> Unit)? = null,
        block: suspend (MediaSourceAdapter) -> List<NormalizedSource>,
    ): SourceSearchResult = withContext(Dispatchers.IO) {
        val enabled = adaptersProvider()
            .filter { (cfg, _) -> cfg.isActive }
            .sortedBy { (cfg, _) -> cfg.priority }

        if (enabled.isEmpty()) {
            return@withContext SourceSearchResult(emptyList(), emptyList())
        }

        val partialLock = Any()
        val partialSources = mutableListOf<Pair<Int, List<NormalizedSource>>>()
        val partialReports = mutableListOf<ProviderSearchReport>()

        // Ejecutar cada adaptador de forma aislada; emitir resultados parciales conforme responde cada uno
        val perProvider = coroutineScope {
            enabled.map { (cfg, adapter) ->
                async {
                    val t0 = System.nanoTime()
                    var errMsg: String? = null
                    val found = try {
                        withTimeoutOrNull(perProviderTimeoutMs) {
                            block(adapter)
                        } ?: run {
                            errMsg = "Tiempo agotado"
                            emptyList()
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        errMsg = t.message ?: t.javaClass.simpleName
                        emptyList()
                    }
                    val elapsed = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0L)
                    val normalized = found.map { it.copy(priority = cfg.priority) }
                    val report = ProviderSearchReport(
                        providerId = cfg.id,
                        providerName = cfg.name,
                        priority = cfg.priority,
                        foundCount = normalized.size,
                        latencyMs = elapsed,
                        error = errMsg,
                    )
                    if (onProgress != null) {
                        val snapshot = synchronized(partialLock) {
                            partialSources.add(cfg.priority to normalized)
                            partialReports.add(report)
                            val ordered = partialSources.sortedBy { it.first }.flatMap { it.second }
                            SourceSearchResult(
                                sources = deduplicate(ordered),
                                reports = partialReports.sortedBy { it.priority },
                            )
                        }
                        onProgress.invoke(snapshot)
                    }
                    normalized to report
                }
            }.awaitAll()
        }

        val orderedSources = perProvider
            .sortedBy { it.second.priority }
            .flatMap { it.first }
        val deduplicated = deduplicate(orderedSources)
        val reports = perProvider.map { it.second }.sortedBy { it.priority }

        SourceSearchResult(sources = deduplicated, reports = reports)
    }

    internal companion object {
        fun deduplicate(sources: List<NormalizedSource>): List<NormalizedSource> {
            val seen = LinkedHashMap<String, NormalizedSource>()
            for (src in sources) {
                val cleanUrl = src.url.trim().trimEnd('/')
                if (cleanUrl.isBlank()) continue
                val key = "${cleanUrl.lowercase()}|${src.serverName.trim().lowercase()}"
                val existing = seen[key]
                if (existing == null || src.priority < existing.priority) {
                    seen[key] = src
                }
            }
            return seen.values.toList()
        }

        fun createDefault(
            api: ButacaApi,
            providerManager: ProviderManager,
            linker: com.osbin.butaca.data.linking.TmdbWordPressLinker? = null,
        ): SourceSearchEngine = SourceSearchEngine {
            val configs = providerManager.enabledContentConfigsSorted()
            configs.mapNotNull { cfg ->
                if (cfg.isBuiltIn && cfg.id == ProviderManager.ID_WORDPRESS) {
                    cfg to WordPressSourceAdapter(
                        api = api,
                        displayName = cfg.name,
                        priorityProvider = { cfg.priority },
                        linker = linker,
                    )
                } else if (!cfg.isBuiltIn) {
                    cfg to JarContentSourceAdapter(
                        id = cfg.id,
                        displayName = cfg.name,
                        priorityProvider = { cfg.priority },
                        providerLoader = { providerManager.ensureContentLoaded(cfg).getOrNull() },
                    )
                } else {
                    null
                }
            }
        }
    }
}
