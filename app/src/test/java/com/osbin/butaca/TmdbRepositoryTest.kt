package com.osbin.butaca

import com.osbin.butaca.data.tmdb.TmdbApi
import com.osbin.butaca.data.tmdb.TmdbAuthException
import com.osbin.butaca.data.tmdb.TmdbConfig
import com.osbin.butaca.data.tmdb.TmdbConnectionMode
import com.osbin.butaca.data.tmdb.TmdbImageHelper
import com.osbin.butaca.data.tmdb.TmdbMappers
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbNotFoundException
import com.osbin.butaca.data.tmdb.TmdbRateLimitException
import com.osbin.butaca.data.tmdb.TmdbRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class TmdbRepositoryTest {

    private fun createRepo(
        server: MockWebServer,
        mode: TmdbConnectionMode = TmdbConnectionMode.DIRECT,
        clock: () -> Long = { System.currentTimeMillis() },
    ): TmdbRepository {
        val cfg = TmdbConfig(
            mode = mode,
            baseUrl = server.url("/").toString(),
            apiKey = if (mode == TmdbConnectionMode.DIRECT) "dev_key" else "",
        )
        return TmdbRepository(TmdbApi.create(cfg), cfg, clock)
    }

    @Test fun parsesMoviesPaginationDeduplicatesAndBuildsImageUrls() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "page": 1,
                      "total_pages": 3,
                      "total_results": 50,
                      "results": [
                        {"id": 101, "title": "Inception", "poster_path": "/p1.jpg", "backdrop_path": "/b1.jpg", "release_date": "2010-07-16", "vote_average": 8.4, "genre_ids": [28, 878]},
                        {"id": 102, "title": null, "original_title": "Fallback Title", "poster_path": null, "release_date": null}
                      ]
                    }
                    """.trimIndent()
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "page": 2,
                      "total_pages": 3,
                      "total_results": 50,
                      "results": [
                        {"id": 101, "title": "Inception"},
                        {"id": 103, "title": "Interstellar", "poster_path": "https://cdn.custom/inter.jpg", "release_date": "2014-11-07"}
                      ]
                    }
                    """.trimIndent()
                )
            )

            val repo = createRepo(server)
            val p1 = repo.getPopularMovies(page = 1).getOrThrow()
            assertEquals(1, p1.page)
            assertTrue(p1.hasMore)
            assertEquals(2, p1.items.size)
            assertEquals(101, p1.items[0].tmdbId)
            assertEquals(2010, p1.items[0].year)
            assertEquals("https://image.tmdb.org/t/p/w500/p1.jpg", p1.items[0].posterUrl)
            assertEquals("https://image.tmdb.org/t/p/w780/b1.jpg", p1.items[0].backdropUrl)
            assertEquals("Fallback Title", p1.items[1].title)
            assertNull(p1.items[1].posterUrl)

            val p2 = repo.getPopularMovies(page = 2).getOrThrow()
            val merged = TmdbMappers.mergePages(p1.items, p2) { it.tmdbId }
            assertEquals(listOf(101, 102, 103), merged.map { it.tmdbId })
            assertEquals("https://cdn.custom/inter.jpg", merged[2].posterUrl)

            val req1 = server.takeRequest()
            assertEquals("dev_key", req1.requestUrl?.queryParameter("api_key"))
        } finally {
            server.shutdown()
        }
    }

    @Test fun parsesTvDetailsSeasonsEpisodesCreditsAndMultiSearch() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "id": 1396,
                      "name": "Breaking Bad",
                      "first_air_date": "2008-01-20",
                      "number_of_seasons": 5,
                      "number_of_episodes": 62,
                      "genres": [{"id": 18, "name": "Drama"}],
                      "seasons": [{"id": 3572, "season_number": 1, "name": "Temporada 1", "poster_path": "/s1.jpg", "episode_count": 7}]
                    }
                    """.trimIndent()
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "id": 3572,
                      "season_number": 1,
                      "name": "Temporada 1",
                      "episodes": [
                        {"id": 62085, "season_number": 1, "episode_number": 1, "name": "Piloto", "still_path": "/ep1.jpg", "runtime": 58}
                      ]
                    }
                    """.trimIndent()
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "page": 1,
                      "total_pages": 1,
                      "results": [
                        {"id": 1396, "media_type": "tv", "name": "Breaking Bad", "poster_path": "/bb.jpg"},
                        {"id": 500, "media_type": "person", "name": "Bryan Cranston", "profile_path": "/bc.jpg"}
                      ]
                    }
                    """.trimIndent()
                )
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"genres":[{"id":28,"name":"Acción"},{"id":18,"name":"Drama"}]}"""
                )
            )

            val repo = createRepo(server)
            val tv = repo.getTvDetails(1396).getOrThrow()
            assertEquals(1396, tv.tmdbId)
            assertEquals(1, tv.seasons.size)

            val season = repo.getSeasonDetails(1396, 1).getOrThrow()
            assertEquals(1, season.episodes.size)
            assertEquals(58, season.episodes[0].runtimeMinutes)
            assertEquals("https://image.tmdb.org/t/p/w300/ep1.jpg", season.episodes[0].stillUrl)

            val multi = repo.searchMulti("Breaking").getOrThrow()
            assertEquals(TmdbMediaType.TV, multi.items[0].mediaType)
            assertEquals(TmdbMediaType.PERSON, multi.items[1].mediaType)
            assertEquals("https://image.tmdb.org/t/p/w185/bc.jpg", multi.items[1].imageUrl)

            val genres = repo.getMovieGenres().getOrThrow()
            assertEquals(listOf("Acción", "Drama"), genres.map { it.name })
        } finally {
            server.shutdown()
        }
    }

    @Test fun cachesResponsesDeduplicatesConcurrentCallsAndMapsHttpErrors() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val now = AtomicLong(1_000_000L)
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":550,"title":"Fight Club"}"""))
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"status_message":"Invalid API key"}"""))
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"status_message":"Not found"}"""))
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "10").setBody("{}"))

            val repo = createRepo(server, mode = TmdbConnectionMode.PROXY, clock = { now.get() })

            // Dos llamadas concurrentes -> 1 sola petición HTTP real
            val results = listOf(
                async { repo.getMovieDetails(550) },
                async { repo.getMovieDetails(550) },
            ).awaitAll()
            assertTrue(results.all { it.isSuccess })
            assertEquals(1, server.requestCount)
            val req = server.takeRequest()
            // En modo PROXY no adjunta api_key de desarrollo
            assertNull(req.requestUrl?.queryParameter("api_key"))

            // Dentro del TTL sigue sirviendo desde caché
            now.addAndGet(60_000L)
            assertTrue(repo.getMovieDetails(550).isSuccess)
            assertEquals(1, server.requestCount)

            // Errores HTTP mapeados de forma segura
            val authErr = repo.getMovieDetails(999).exceptionOrNull()
            assertTrue(authErr is TmdbAuthException)
            val notFoundErr = repo.getMovieDetails(998).exceptionOrNull()
            assertTrue(notFoundErr is TmdbNotFoundException)
            val rateErr = repo.getMovieDetails(997).exceptionOrNull()
            assertTrue(rateErr is TmdbRateLimitException)
            assertEquals(10, (rateErr as TmdbRateLimitException).retryAfterSec)
        } finally {
            server.shutdown()
        }
    }

    @Test fun imageHelperHandlesNullsAndNoDuplicatePrefixes() {
        assertNull(TmdbImageHelper.posterUrl(null))
        assertNull(TmdbImageHelper.posterUrl("  "))
        assertEquals("https://image.tmdb.org/t/p/w500/abc.jpg", TmdbImageHelper.posterUrl("abc.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w1280/bg.jpg", TmdbImageHelper.backdropUrl("/bg.jpg", TmdbImageHelper.BackdropSize.W1280))
        assertEquals("https://already.full/img.jpg", TmdbImageHelper.profileUrl("https://already.full/img.jpg"))
        assertFalse(TmdbImageHelper.stillUrl("/st.jpg")!!.contains("/w300//"))
    }
}
