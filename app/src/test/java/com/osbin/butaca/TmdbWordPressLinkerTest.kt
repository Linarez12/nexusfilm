package com.osbin.butaca

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.linking.ContentLinkStatus
import com.osbin.butaca.data.linking.ContentMatcher
import com.osbin.butaca.data.linking.MatchStatus
import com.osbin.butaca.data.linking.TmdbMatchInput
import com.osbin.butaca.data.linking.TmdbWordPressLinker
import com.osbin.butaca.data.linking.WordPressLinkCache
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.MediaSourceAdapter
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ProviderHealth
import com.osbin.butaca.data.sources.SourceQuery
import com.osbin.butaca.data.sources.SourceSearchEngine
import com.osbin.butaca.data.sources.WordPressSourceAdapter
import com.osbin.butaca.data.tmdb.TmdbApi
import com.osbin.butaca.data.tmdb.TmdbConfig
import com.osbin.butaca.data.tmdb.TmdbConnectionMode
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import okhttp3.MediaType.Companion.toMediaType
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class TmdbWordPressLinkerTest {

    private lateinit var wpServer: MockWebServer
    private lateinit var wpApi: ButacaApi

    @Before
    fun setUp() {
        wpServer = MockWebServer()
        wpServer.start()
        wpApi = Retrofit.Builder()
            .baseUrl(wpServer.url("/").toString())
            .client(OkHttpClient())
            .addConverterFactory(ButacaApi.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ButacaApi::class.java)
    }

    @After
    fun tearDown() {
        wpServer.shutdown()
    }

    private fun json(body: String, code: Int = 200): MockResponse =
        MockResponse().setResponseCode(code).setBody(body)

    @Test
    fun exactMatchByExternalTmdbIdAndPreservesBothIds() {
        val input = TmdbMatchInput(tmdbId = 550, mediaType = TmdbMediaType.MOVIE, title = "El Club de la Pelea", releaseYear = 1999)
        val candidates = listOf(
            ItemSummary(id = 9001, type = "pelicula", title = "Fight Club", year = 1999, tmdbId = 550),
        )
        val res = ContentMatcher.match(input, candidates)
        assertEquals(MatchStatus.EXACT_MATCH, res.reference.matchStatus)
        assertEquals(550, res.reference.tmdbId)
        assertEquals(9001, res.reference.wordpressId)
        assertEquals(ContentLinkStatus.LINKED_TO_TMDB, res.reference.linkStatus)
        assertTrue(res.reference.isAutoLinked)
    }

    @Test
    fun exactMatchByNormalizedTitleAccentsAndSpecialChars() {
        val input = TmdbMatchInput(
            tmdbId = 120,
            mediaType = TmdbMediaType.MOVIE,
            title = "El Señor de los Anillos: ¡La Comunidad!",
            releaseYear = 2001,
        )
        val candidates = listOf(
            ItemSummary(id = 301, type = "pelicula", title = "El Senor de los Anillos La Comunidad", year = 2001),
        )
        val res = ContentMatcher.match(input, candidates)
        assertEquals(MatchStatus.EXACT_MATCH, res.reference.matchStatus)
        assertEquals(301, res.reference.wordpressId)
        assertEquals(120, res.reference.tmdbId)
    }

    @Test
    fun matchByOriginalTitleAndYearTolerance() {
        val input = TmdbMatchInput(
            tmdbId = 603,
            mediaType = TmdbMediaType.MOVIE,
            title = "Matrix",
            originalTitle = "The Matrix",
            releaseYear = 1999,
        )
        val candidates = listOf(
            ItemSummary(id = 405, type = "pelicula", title = "The Matrix", year = 2000),
        )
        val res = ContentMatcher.match(input, candidates)
        assertEquals(MatchStatus.HIGH_CONFIDENCE, res.reference.matchStatus)
        assertEquals(405, res.reference.wordpressId)
        assertTrue(res.reference.isAutoLinked)
    }

    @Test
    fun sameTitleDifferentYearsDoesNotAutoLink() {
        val input = TmdbMatchInput(
            tmdbId = 438631,
            mediaType = TmdbMediaType.MOVIE,
            title = "Dune",
            releaseYear = 2021,
        )
        val candidates = listOf(
            ItemSummary(id = 77, type = "pelicula", title = "Dune", year = 1984),
        )
        val res = ContentMatcher.match(input, candidates)
        assertEquals(MatchStatus.NO_MATCH, res.reference.matchStatus)
        assertNull(res.reference.wordpressId)
        assertFalse(res.reference.isAutoLinked)
    }

    @Test
    fun movieVsSeriesSameTitleDoesNotMatch() {
        val input = TmdbMatchInput(
            tmdbId = 1001,
            mediaType = TmdbMediaType.MOVIE,
            title = "Fargo",
            releaseYear = 2014,
        )
        val candidates = listOf(
            ItemSummary(id = 88, type = "serie", title = "Fargo", year = 2014),
        )
        val res = ContentMatcher.match(input, candidates)
        assertEquals(MatchStatus.NO_MATCH, res.reference.matchStatus)
        assertNull(res.reference.wordpressId)
    }

    @Test
    fun multipleViableCandidatesMarkedAmbiguousAndNotAutoLinked() {
        val input = TmdbMatchInput(
            tmdbId = 2002,
            mediaType = TmdbMediaType.MOVIE,
            title = "Cinderella",
            releaseYear = 2015,
        )
        val candidates = listOf(
            ItemSummary(id = 11, type = "pelicula", title = "Cinderella", year = 2015),
            ItemSummary(id = 12, type = "pelicula", title = "Cinderella", year = 2015),
        )
        val res = ContentMatcher.match(input, candidates)
        assertEquals(MatchStatus.AMBIGUOUS, res.reference.matchStatus)
        assertEquals(ContentLinkStatus.AMBIGUOUS, res.reference.linkStatus)
        assertNull(res.reference.wordpressId)
        assertFalse(res.reference.isAutoLinked)
    }

    @Test
    fun wordpressExclusiveContentPreservedWithoutInventingTmdbMetadata() {
        val linker = TmdbWordPressLinker(wpApi)
        val exclusive = ItemSummary(id = 5555, type = "pelicula", title = "Película Exclusiva Local", year = 2018)
        val ref = linker.classifyWordPressItem(exclusive)
        assertNull(ref.tmdbId)
        assertEquals(5555, ref.wordpressId)
        assertEquals(ContentLinkStatus.WORDPRESS_EXCLUSIVE, ref.linkStatus)
        assertEquals("Película Exclusiva Local", ref.title)
    }

    @Test
    fun positiveAndNegativeCacheAndInvalidationAndDiskPersistence() = runBlocking {
        val calls = AtomicInteger(0)
        val now = AtomicLong(1_000_000L)
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                calls.incrementAndGet()
                val q = request.requestUrl?.queryParameter("q").orEmpty()
                return when (q) {
                    "Inception" -> json("""{"items":[{"id":701,"type":"pelicula","title":"Inception","year":2010}],"page":1,"total_pages":1,"total":1}""")
                    else -> json("""{"items":[],"page":1,"total_pages":1,"total":0}""")
                }
            }
        }

        val tempFile = File.createTempFile("wp_link_cache_test", ".json").apply { deleteOnExit() }
        val cache = WordPressLinkCache(backingFile = tempFile, clockMs = { now.get() })
        val linker = TmdbWordPressLinker(wpApi, cache, clockMs = { now.get() })

        // Positiva
        val first = linker.resolve(TmdbMatchInput(27205, TmdbMediaType.MOVIE, "Inception", releaseYear = 2010))
        assertFalse(first.fromCache)
        assertEquals(701, first.reference.wordpressId)
        assertEquals(1, calls.get())

        val second = linker.resolve(TmdbMatchInput(27205, TmdbMediaType.MOVIE, "Inception", releaseYear = 2010))
        assertTrue(second.fromCache)
        assertEquals(1, calls.get())

        // Recarga desde disco en nueva instancia de cache
        val reloadedCache = WordPressLinkCache(backingFile = tempFile, clockMs = { now.get() })
        assertNotNull(reloadedCache.get(TmdbMediaType.MOVIE, 27205))

        // Negativa
        val miss1 = linker.resolve(TmdbMatchInput(99999, TmdbMediaType.MOVIE, "Inexistente", releaseYear = 2022))
        assertEquals(MatchStatus.NO_MATCH, miss1.reference.matchStatus)
        assertEquals(2, calls.get())

        val miss2 = linker.resolve(TmdbMatchInput(99999, TmdbMediaType.MOVIE, "Inexistente", releaseYear = 2022))
        assertTrue(miss2.fromCache)
        assertEquals(2, calls.get())

        // Invalidación
        linker.invalidate(TmdbMediaType.MOVIE, 27205)
        val afterInv = linker.resolve(TmdbMatchInput(27205, TmdbMediaType.MOVIE, "Inception", releaseYear = 2010))
        assertFalse(afterInv.fromCache)
        assertEquals(3, calls.get())
    }

    @Test
    fun transientWordPressErrorIsNotCachedAndTmdbWorksIndependently() = runBlocking {
        var failWp = true
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (failWp) json("{}", 500)
                else json("""{"items":[{"id":808,"type":"pelicula","title":"Interstellar","year":2014}],"page":1,"total_pages":1,"total":1}""")
        }

        val linker = TmdbWordPressLinker(wpApi)
        val failed = linker.resolve(TmdbMatchInput(157336, TmdbMediaType.MOVIE, "Interstellar", releaseYear = 2014))
        assertNotNull(failed.transientError)
        assertNull(failed.reference.wordpressId)

        // El error temporal NO fue cacheado: al recuperarse WP, el reintento sí vincula
        failWp = false
        val recovered = linker.resolve(TmdbMatchInput(157336, TmdbMediaType.MOVIE, "Interstellar", releaseYear = 2014))
        assertNull(recovered.transientError)
        assertEquals(808, recovered.reference.wordpressId)

        // Error de TMDB aislado
        val tmdbBadServer = MockWebServer()
        tmdbBadServer.start()
        try {
            tmdbBadServer.enqueue(MockResponse().setResponseCode(500))
            val cfg = TmdbConfig(mode = TmdbConnectionMode.DIRECT, baseUrl = tmdbBadServer.url("/").toString(), apiKey = "k")
            val tmdbRepo = TmdbRepository(TmdbApi.create(cfg), cfg)
            assertTrue(tmdbRepo.getPopularMovies().isFailure)
            assertEquals(808, recovered.reference.wordpressId)
        } finally {
            tmdbBadServer.shutdown()
        }
    }

    @Test
    fun concurrentRequestsDeduplicateInFlightSearch() = runBlocking {
        val hits = AtomicInteger(0)
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                hits.incrementAndGet()
                Thread.sleep(50)
                return json("""{"items":[{"id":910,"type":"pelicula","title":"Avatar","year":2009}],"page":1,"total_pages":1,"total":1}""")
            }
        }

        val linker = TmdbWordPressLinker(wpApi)
        val input = TmdbMatchInput(19995, TmdbMediaType.MOVIE, "Avatar", releaseYear = 2009)
        val results = (1..5).map { async { linker.resolve(input) } }.awaitAll()
        assertEquals(1, hits.get())
        assertTrue(results.all { it.reference.wordpressId == 910 })
    }

    @Test
    fun seriesEpisodeLinkValidatesSeasonAndEpisodeExplicitly() = runBlocking {
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/search") -> json("""{"items":[{"id":500,"type":"serie","title":"Breaking Bad","year":2008}],"page":1,"total_pages":1,"total":1}""")
                    path.endsWith("/item/500") -> json(
                        """{"id":500,"type":"serie","title":"Breaking Bad","year":2008,"seasons":[
                            {"number":1,"title":"T1","episodes":[{"number":1,"title":"Piloto","video":"https://cdn.test/s1e1.m3u8","video_type":"hls"}]}
                        ]}"""
                    )
                    else -> json("{}", 404)
                }
            }
        }

        val linker = TmdbWordPressLinker(wpApi)
        val seriesRes = linker.resolve(TmdbMatchInput(1396, TmdbMediaType.TV, "Breaking Bad", releaseYear = 2008))
        assertEquals(500, seriesRes.reference.wordpressId)

        val validEp = linker.resolveEpisodeLink(seriesRes.reference, seasonNumber = 1, episodeNumber = 1, tmdbEpisodeId = 62085)
        assertTrue(validEp.wordpressEpisodeAvailable)
        assertEquals(500, validEp.wordpressSeriesId)
        assertEquals(1396, validEp.tmdbSeriesId)
        assertEquals(62085, validEp.tmdbEpisodeId)

        val missingEp = linker.resolveEpisodeLink(seriesRes.reference, seasonNumber = 2, episodeNumber = 5)
        assertFalse(missingEp.wordpressEpisodeAvailable)
        assertEquals(MatchStatus.NO_MATCH, missingEp.matchStatus)
    }

    @Test
    fun integratesWithSourceSearchEngineUsingTmdbReferenceAndFallbackProviders() = runBlocking {
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/search") -> json("""{"items":[{"id":333,"type":"pelicula","title":"Matrix","year":1999}],"page":1,"total_pages":1,"total":1}""")
                    path.endsWith("/item/333") -> json("""{"id":333,"type":"pelicula","title":"Matrix","year":1999,"videos":[{"url":"https://wp.test/matrix.m3u8","server":"VOE","lang":"Latino","quality":"1080p","type":"hls"}]}""")
                    else -> json("{}", 404)
                }
            }
        }

        val linker = TmdbWordPressLinker(wpApi)
        val wpConfig = ProviderConfig(id = ProviderManager.ID_WORDPRESS, name = "WordPress", remoteUrl = "", isActive = true, priority = 1, isBuiltIn = true)
        val jarConfig = ProviderConfig(id = "gnula", name = "Proveedor 1", remoteUrl = "https://example.com/gnula.jar", isActive = true, priority = 2, isBuiltIn = false)

        val wpAdapter = WordPressSourceAdapter(wpApi, priorityProvider = { 1 }, linker = linker)
        val fakeJarAdapter = object : MediaSourceAdapter {
            override val id = "gnula"
            override val displayName = "Proveedor 1"
            override val isBuiltIn = false
            override suspend fun checkHealth() = ProviderHealth(id, true)
            override suspend fun findMovieSources(query: SourceQuery) = listOf(
                NormalizedSource(
                    id = "gnula:1",
                    providerId = id,
                    providerName = displayName,
                    contentId = "g-matrix",
                    sourceId = "g_0",
                    serverName = "FileMoon",
                    language = "Latino",
                    url = "https://gnula.test/matrix.mp4",
                    mediaFormat = MediaFormat.MP4,
                    priority = 2,
                )
            )
            override suspend fun findEpisodeSources(query: SourceQuery, season: Int, episode: Int) = emptyList<NormalizedSource>()
        }

        val engine = SourceSearchEngine { listOf(wpConfig to wpAdapter, jarConfig to fakeJarAdapter) }
        val result = engine.searchMovieSources(
            SourceQuery(
                title = "Matrix",
                tmdbId = "603",
                releaseYear = 1999,
                originalTitle = "The Matrix",
            )
        )

        assertEquals(2, result.sources.size)
        assertEquals(ProviderManager.ID_WORDPRESS, result.sources[0].providerId)
        assertEquals("https://wp.test/matrix.m3u8", result.sources[0].url)
        assertEquals("gnula", result.sources[1].providerId)
    }
}
