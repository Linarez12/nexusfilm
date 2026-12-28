package com.osbin.butaca.data.tmdb

import android.util.Log
import com.osbin.butaca.data.tmdb.TmdbMappers.toDomain
import com.osbin.butaca.data.tmdb.TmdbMappers.toDomainPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Repositorio central de TMDB (solo metadata y descubrimiento; nunca enlaces de reproducción).
 * - Caché en memoria con TTL diferenciado por tipo de contenido.
 * - Deduplicación de peticiones concurrentes sobre la misma clave.
 * - Manejo seguro de errores HTTP/red/parseo sin exponer claves ni tokens.
 */
class TmdbRepository(
    private val api: TmdbApi,
    private val config: TmdbConfig = TmdbConfig.fromBuildConfig(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class CacheEntry(val value: Any, val expiresAtMs: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Any>>()

    companion object {
        private const val TAG = "TmdbRepository"
        const val TTL_GENRES_MS = 24 * 60 * 60_000L
        const val TTL_DETAILS_MS = 60 * 60_000L
        const val TTL_FEED_MS = 10 * 60_000L
        const val TTL_SEARCH_MS = 5 * 60_000L
    }

    fun clearCache() {
        cache.clear()
    }

    fun invalidate(keyPrefix: String) {
        cache.keys.removeIf { it.startsWith(keyPrefix) }
    }

    // ==================== Películas ====================

    suspend fun getPopularMovies(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbMovie>> =
        cachedCall("mov:pop:$page", TTL_FEED_MS, forceRefresh) {
            api.popularMovies(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getTrendingMovies(
        timeWindow: String = "week",
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbMovie>> =
        cachedCall("mov:trend:$timeWindow:$page", TTL_FEED_MS, forceRefresh) {
            api.trendingMovies(timeWindow, config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getTopRatedMovies(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbMovie>> =
        cachedCall("mov:top:$page", TTL_FEED_MS, forceRefresh) {
            api.topRatedMovies(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getUpcomingMovies(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbMovie>> =
        cachedCall("mov:up:$page", TTL_FEED_MS, forceRefresh) {
            api.upcomingMovies(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getNowPlayingMovies(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbMovie>> =
        cachedCall("mov:now:$page", TTL_FEED_MS, forceRefresh) {
            api.nowPlayingMovies(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun discoverMovies(
        genreIds: List<Int> = emptyList(),
        page: Int = 1,
        sortBy: String = "popularity.desc",
        year: Int? = null,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbMovie>> {
        val genreParam = genreIds.distinct().takeIf { it.isNotEmpty() }?.joinToString(",")
        return cachedCall("mov:disc:${genreParam.orEmpty()}:$sortBy:${year ?: 0}:$page", TTL_FEED_MS, forceRefresh) {
            api.discoverMovies(config.language, page, genreParam, sortBy, year).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }
    }

    suspend fun searchMovies(
        query: String,
        page: Int = 1,
        year: Int? = null,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbMovie>> {
        val clean = query.trim()
        if (clean.isBlank()) return Result.success(TmdbPagedResult(1, 1, 0, emptyList()))
        return cachedCall("mov:search:${clean.lowercase()}:${year ?: 0}:$page", TTL_SEARCH_MS, forceRefresh) {
            api.searchMovies(clean, config.language, page, year = year).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }
    }

    suspend fun getMovieDetails(movieId: Int, forceRefresh: Boolean = false): Result<TmdbMovieDetails> =
        cachedCall("mov:det:$movieId", TTL_DETAILS_MS, forceRefresh) {
            api.movieDetails(movieId, config.language).toDomain()
        }

    suspend fun getMovieCredits(movieId: Int, forceRefresh: Boolean = false): Result<TmdbCredits> =
        cachedCall("mov:cred:$movieId", TTL_DETAILS_MS, forceRefresh) {
            api.movieCredits(movieId, config.language).toDomain()
        }

    suspend fun getMovieRecommendations(
        movieId: Int,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbMovie>> =
        cachedCall("mov:rec:$movieId:$page", TTL_DETAILS_MS, forceRefresh) {
            api.movieRecommendations(movieId, config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getMovieImages(movieId: Int, forceRefresh: Boolean = false): Result<TmdbImages> =
        cachedCall("mov:img:$movieId", TTL_DETAILS_MS, forceRefresh) {
            api.movieImages(movieId).toDomain()
        }

    suspend fun getMovieGenres(forceRefresh: Boolean = false): Result<List<TmdbGenre>> =
        cachedCall("mov:genres", TTL_GENRES_MS, forceRefresh) {
            api.movieGenres(config.language).genres.map { it.toDomain() }
        }

    // ==================== Series ====================

    suspend fun getPopularTv(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbTvShow>> =
        cachedCall("tv:pop:$page", TTL_FEED_MS, forceRefresh) {
            api.popularTv(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getTrendingTv(
        timeWindow: String = "week",
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbTvShow>> =
        cachedCall("tv:trend:$timeWindow:$page", TTL_FEED_MS, forceRefresh) {
            api.trendingTv(timeWindow, config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getTopRatedTv(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbTvShow>> =
        cachedCall("tv:top:$page", TTL_FEED_MS, forceRefresh) {
            api.topRatedTv(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getOnTheAirTv(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbTvShow>> =
        cachedCall("tv:onair:$page", TTL_FEED_MS, forceRefresh) {
            api.onTheAirTv(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getAiringTodayTv(page: Int = 1, forceRefresh: Boolean = false): Result<TmdbPagedResult<TmdbTvShow>> =
        cachedCall("tv:today:$page", TTL_FEED_MS, forceRefresh) {
            api.airingTodayTv(config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun discoverTv(
        genreIds: List<Int> = emptyList(),
        page: Int = 1,
        sortBy: String = "popularity.desc",
        year: Int? = null,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbTvShow>> {
        val genreParam = genreIds.distinct().takeIf { it.isNotEmpty() }?.joinToString(",")
        return cachedCall("tv:disc:${genreParam.orEmpty()}:$sortBy:${year ?: 0}:$page", TTL_FEED_MS, forceRefresh) {
            api.discoverTv(config.language, page, genreParam, sortBy, year).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }
    }

    suspend fun searchTv(
        query: String,
        page: Int = 1,
        year: Int? = null,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbTvShow>> {
        val clean = query.trim()
        if (clean.isBlank()) return Result.success(TmdbPagedResult(1, 1, 0, emptyList()))
        return cachedCall("tv:search:${clean.lowercase()}:${year ?: 0}:$page", TTL_SEARCH_MS, forceRefresh) {
            api.searchTv(clean, config.language, page, year = year).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }
    }

    suspend fun getTvDetails(seriesId: Int, forceRefresh: Boolean = false): Result<TmdbTvDetails> =
        cachedCall("tv:det:$seriesId", TTL_DETAILS_MS, forceRefresh) {
            api.tvDetails(seriesId, config.language).toDomain()
        }

    suspend fun getTvCredits(seriesId: Int, forceRefresh: Boolean = false): Result<TmdbCredits> =
        cachedCall("tv:cred:$seriesId", TTL_DETAILS_MS, forceRefresh) {
            api.tvCredits(seriesId, config.language).toDomain()
        }

    suspend fun getTvRecommendations(
        seriesId: Int,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbTvShow>> =
        cachedCall("tv:rec:$seriesId:$page", TTL_DETAILS_MS, forceRefresh) {
            api.tvRecommendations(seriesId, config.language, page).toDomainPage({ it.toDomain() }, { it.tmdbId })
        }

    suspend fun getTvImages(seriesId: Int, forceRefresh: Boolean = false): Result<TmdbImages> =
        cachedCall("tv:img:$seriesId", TTL_DETAILS_MS, forceRefresh) {
            api.tvImages(seriesId).toDomain()
        }

    suspend fun getTvGenres(forceRefresh: Boolean = false): Result<List<TmdbGenre>> =
        cachedCall("tv:genres", TTL_GENRES_MS, forceRefresh) {
            api.tvGenres(config.language).genres.map { it.toDomain() }
        }

    // ==================== Temporadas y episodios ====================

    suspend fun getSeasonDetails(
        seriesId: Int,
        seasonNumber: Int,
        forceRefresh: Boolean = false,
    ): Result<TmdbSeason> =
        cachedCall("tv:season:$seriesId:$seasonNumber", TTL_DETAILS_MS, forceRefresh) {
            api.seasonDetails(seriesId, seasonNumber, config.language).toDomain()
        }

    suspend fun getEpisodeDetails(
        seriesId: Int,
        seasonNumber: Int,
        episodeNumber: Int,
        forceRefresh: Boolean = false,
    ): Result<TmdbEpisode> =
        cachedCall("tv:ep:$seriesId:$seasonNumber:$episodeNumber", TTL_DETAILS_MS, forceRefresh) {
            api.episodeDetails(seriesId, seasonNumber, episodeNumber, config.language).toDomain()
        }

    suspend fun getEpisodeCredits(
        seriesId: Int,
        seasonNumber: Int,
        episodeNumber: Int,
        forceRefresh: Boolean = false,
    ): Result<TmdbCredits> =
        cachedCall("tv:epcred:$seriesId:$seasonNumber:$episodeNumber", TTL_DETAILS_MS, forceRefresh) {
            api.episodeCredits(seriesId, seasonNumber, episodeNumber, config.language).toDomain()
        }

    // ==================== Búsqueda multiformato ====================

    suspend fun searchMulti(
        query: String,
        page: Int = 1,
        forceRefresh: Boolean = false,
    ): Result<TmdbPagedResult<TmdbMultiSearchResult>> {
        val clean = query.trim()
        if (clean.isBlank()) return Result.success(TmdbPagedResult(1, 1, 0, emptyList()))
        return cachedCall("multi:${clean.lowercase()}:$page", TTL_SEARCH_MS, forceRefresh) {
            api.searchMulti(clean, config.language, page).toDomainPage(
                mapper = { it.toDomain() },
                idSelector = { it.tmdbId * 10 + it.mediaType.ordinal },
            )
        }
    }

    // ==================== Caché y deduplicación ====================

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cachedCall(
        key: String,
        ttlMs: Long,
        forceRefresh: Boolean,
        fetcher: suspend () -> T,
    ): Result<T> = withContext(Dispatchers.IO) {
        val now = clockMs()
        if (!forceRefresh) {
            cache[key]?.let { entry ->
                if (now < entry.expiresAtMs) {
                    return@withContext Result.success(entry.value as T)
                } else {
                    cache.remove(key, entry)
                }
            }
        }

        val existing = inFlight[key]
        if (existing != null && !existing.isCompleted) {
            return@withContext runCatching { existing.await() as T }.recoverCatching { throw mapException(it) }
        }

        val owned = CompletableDeferred<Any>()
        val racer = inFlight.putIfAbsent(key, owned)
        if (racer != null && !racer.isCompleted) {
            return@withContext runCatching { racer.await() as T }.recoverCatching { throw mapException(it) }
        }

        try {
            val value = fetcher()
            cache[key] = CacheEntry(value = value, expiresAtMs = clockMs() + ttlMs)
            owned.complete(value)
            Result.success(value)
        } catch (ce: CancellationException) {
            owned.cancel(ce)
            throw ce
        } catch (t: Throwable) {
            val mapped = mapException(t)
            runCatching { Log.w(TAG, "TMDB call failed [$key]: ${mapped.javaClass.simpleName} - ${mapped.message}") }
            owned.completeExceptionally(mapped)
            Result.failure(mapped)
        } finally {
            inFlight.remove(key, owned)
        }
    }

    private fun mapException(t: Throwable): TmdbException {
        if (t is TmdbException) return t
        return when (t) {
            is HttpException -> {
                val code = t.code()
                when (code) {
                    401, 403 -> TmdbAuthException(code, "Error de autenticación con TMDB (HTTP $code)")
                    404 -> TmdbNotFoundException("Contenido no encontrado en TMDB")
                    429 -> {
                        val retry = t.response()?.headers()?.get("Retry-After")?.toIntOrNull()
                        TmdbRateLimitException(retry, "Límite de solicitudes de TMDB alcanzado")
                    }
                    else -> TmdbHttpException(code, "Error del servicio TMDB (HTTP $code)")
                }
            }
            is IOException -> TmdbNetworkException("Error de conexión con TMDB", t)
            is SerializationException -> TmdbParseException("Respuesta inválida de TMDB", t)
            else -> TmdbNetworkException("Error consultando TMDB: ${t.javaClass.simpleName}", t)
        }
    }
}
