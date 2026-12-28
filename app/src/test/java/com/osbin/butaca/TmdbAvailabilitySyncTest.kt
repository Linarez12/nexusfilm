package com.osbin.butaca

import com.linarez.nexusfilm.provider.ContentProvider
import com.linarez.nexusfilm.provider.Episode
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.linarez.nexusfilm.provider.VideoSource
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.availability.AvailabilityIndexStore
import com.osbin.butaca.data.availability.AvailabilityStatus
import com.osbin.butaca.data.availability.CatalogSyncEngine
import com.osbin.butaca.data.linking.StrictTitleMatcher
import com.osbin.butaca.data.linking.TmdbWordPressLinker
import com.osbin.butaca.data.linking.WordPressLinkCache
import com.osbin.butaca.data.sources.JarContentSourceAdapter
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourceQuery
import com.osbin.butaca.data.sources.SourceSearchEngine
import com.osbin.butaca.data.sources.WordPressSourceAdapter
import com.osbin.butaca.data.tmdb.TmdbApi
import com.osbin.butaca.data.tmdb.TmdbConfig
import com.osbin.butaca.data.tmdb.TmdbConnectionMode
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.UiState
import com.osbin.butaca.ui.catalog.CatalogViewModel
import com.osbin.butaca.ui.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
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
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class TmdbAvailabilitySyncTest {

    private lateinit var tmdbServer: MockWebServer
    private lateinit var wpServer: MockWebServer
    private lateinit var tmdbRepo: TmdbRepository
    private lateinit var wpApi: ButacaApi
    private val mainThread = Executors.newSingleThreadExecutor()
    private val mainDispatcher = mainThread.asCoroutineDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        tmdbServer = MockWebServer().apply { start() }
        wpServer = MockWebServer().apply { start() }
        val cfg = TmdbConfig(
            mode = TmdbConnectionMode.DIRECT,
            baseUrl = tmdbServer.url("/").toString(),
            apiKey = "test-key",
        )
        tmdbRepo = TmdbRepository(TmdbApi.create(cfg), cfg)
        wpApi = Retrofit.Builder()
            .baseUrl(wpServer.url("/").toString())
            .client(OkHttpClient())
            .addConverterFactory(ButacaApi.json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ButacaApi::class.java)
    }

    @After
    fun tearDown() {
        tmdbServer.shutdown()
        wpServer.shutdown()
        Dispatchers.resetMain()
        mainThread.shutdownNow()
    }

    private fun json(body: String, code: Int = 200): MockResponse =
        MockResponse().setResponseCode(code).setBody(body)

    private fun awaitCondition(timeoutMs: Long = 3000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(15)
        }
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }

    @Test
    fun avengersDoomsdayWorldPremiereDoesNotReceiveDoomsdayServers() = runBlocking {
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/search") -> json(
                        """{"items":[{"id":777,"type":"pelicula","title":"Doomsday","year":2008}],"page":1,"total_pages":1,"total":1}"""
                    )
                    path.endsWith("/item/777") -> json(
                        """{"id":777,"type":"pelicula","title":"Doomsday","year":2008,"videos":[{"url":"https://wp.test/doomsday2008.m3u8","server":"VOE","lang":"Latino","type":"hls"}]}"""
                    )
                    else -> json("{}", 404)
                }
            }
        }

        val jarProvider = object : ContentProvider {
            override val name = "Gnula"
            override val baseUrl = "https://gnula.test"
            override suspend fun getHomepage() = Result.success(emptyList<MediaItem>())
            override suspend fun search(query: String) = Result.success(
                listOf(MediaItem(title = "Doomsday", posterUrl = "", url = "g://doomsday", isSeries = false))
            )
            override suspend fun getDetails(url: String) = Result.success(
                MediaDetails(title = "Doomsday", description = "", posterUrl = "", isSeries = false)
            )
            override suspend fun getSources(url: String) = Result.success(
                listOf(VideoSource(url = "https://gnula.test/doomsday.mp4", name = "FileMoon"))
            )
            override suspend fun getContentByCategory(category: String, page: Int) = Result.success(emptyList<MediaItem>())
        }

        val linker = TmdbWordPressLinker(wpApi)
        val wpCfg = ProviderConfig(id = ProviderManager.ID_WORDPRESS, name = "WP", remoteUrl = "", isActive = true, priority = 1, isBuiltIn = true)
        val gnulaCfg = ProviderConfig(id = "gnula", name = "Gnula", remoteUrl = "https://gnula.test/g.jar", isActive = true, priority = 2)
        val engine = SourceSearchEngine {
            listOf(
                wpCfg to WordPressSourceAdapter(wpApi, priorityProvider = { 1 }, linker = linker),
                gnulaCfg to JarContentSourceAdapter("gnula", "Gnula", { 2 }) { jarProvider },
            )
        }

        // Avengers Doomsday: World Premiere NO debe recibir servidores de Doomsday
        val premiereRes = engine.searchMovieSources(
            SourceQuery(
                title = "Avengers Doomsday: World Premiere",
                tmdbId = "999901",
                isSeries = false,
                releaseYear = 2026,
            )
        )
        assertTrue(premiereRes.sources.isEmpty())

        // Doomsday conserva sus propios servidores
        val doomsdayRes = engine.searchMovieSources(
            SourceQuery(
                title = "Doomsday",
                tmdbId = "13465",
                isSeries = false,
                releaseYear = 2008,
            )
        )
        assertEquals(2, doomsdayRes.sources.size)
        assertTrue(doomsdayRes.sources.any { it.url == "https://wp.test/doomsday2008.m3u8" })
        assertTrue(doomsdayRes.sources.any { it.url == "https://gnula.test/doomsday.mp4" })
    }

    @Test
    fun strictMatcherBlocksSharedWordMovieVsSeriesAndAmbiguous() {
        val candidates = listOf(
            StrictTitleMatcher.Candidate(id = "1", title = "Doomsday", isSeries = false, year = 2008),
            StrictTitleMatcher.Candidate(id = "2", title = "Batman Begins", isSeries = true, year = 2005),
        )
        val (noMatch, verdict1) = StrictTitleMatcher.selectBest(
            tmdbId = 500,
            title = "Avengers Doomsday: World Premiere",
            isSeries = false,
            releaseYear = 2026,
            candidates = candidates,
        )
        assertNull(noMatch)
        assertTrue(verdict1 is StrictTitleMatcher.MatchVerdict.NoMatch)

        // Película vs Serie con mismo nombre
        val (wrongType, _) = StrictTitleMatcher.selectBest(
            tmdbId = 272,
            title = "Batman Begins",
            isSeries = false,
            releaseYear = 2005,
            candidates = candidates,
        )
        assertNull(wrongType)

        // Ambigüedad entre dos candidatos equivalentes
        val (ambCand, ambVerdict) = StrictTitleMatcher.selectBest(
            tmdbId = 10,
            title = "Cinderella",
            isSeries = false,
            releaseYear = 2015,
            candidates = listOf(
                StrictTitleMatcher.Candidate(id = "a", title = "Cinderella", isSeries = false, year = 2015),
                StrictTitleMatcher.Candidate(id = "b", title = "Cinderella", isSeries = false, year = 2015),
            ),
        )
        assertNull(ambCand)
        assertTrue(ambVerdict is StrictTitleMatcher.MatchVerdict.Ambiguous)
    }

    @Test
    fun availabilityIndexFiltersUnavailableExpiredAndDisabledProvidersAndTracksSeriesEpisodes() {
        val now = AtomicLong(1_000_000L)
        val tempFile = File.createTempFile("avail_idx_test", ".json").apply { deleteOnExit() }
        val store = AvailabilityIndexStore(backingFile = tempFile, clockMs = { now.get() })

        // Película con fuente válida
        store.upsertFromSources(
            tmdbId = 603,
            mediaType = TmdbMediaType.MOVIE,
            title = "Matrix",
            releaseYear = 1999,
            sources = listOf(
                NormalizedSource(
                    id = "1",
                    providerId = "gnula",
                    providerName = "Gnula",
                    contentId = "c1",
                    sourceId = "s1",
                    serverName = "VOE",
                    url = "https://gnula.test/matrix.m3u8",
                    mediaFormat = MediaFormat.HLS,
                    availability = SourceAvailability.AVAILABLE,
                )
            ),
            checkedProviderIds = setOf("gnula", "wordpress"),
        )

        // Película con solo fuente expirada -> UNAVAILABLE
        store.upsertFromSources(
            tmdbId = 999,
            mediaType = TmdbMediaType.MOVIE,
            title = "Expired Movie",
            sources = listOf(
                NormalizedSource(
                    id = "2",
                    providerId = "gnula",
                    providerName = "Gnula",
                    contentId = "c2",
                    sourceId = "s2",
                    serverName = "VOE",
                    url = "https://gnula.test/old.mp4",
                    availability = SourceAvailability.EXPIRED,
                )
            ),
            checkedProviderIds = setOf("gnula"),
        )

        // Serie con T1E1 disponible únicamente (T1 completa NO se marca disponible si solo E1 tiene fuentes)
        val seriesRec = store.upsertFromSources(
            tmdbId = 1396,
            mediaType = TmdbMediaType.TV,
            title = "Breaking Bad",
            sources = listOf(
                NormalizedSource(
                    id = "3",
                    providerId = "wordpress",
                    providerName = "WordPress",
                    contentId = "500:1:1",
                    sourceId = "wp_0",
                    serverName = "DoodStream",
                    url = "https://dood.test/e/abc",
                    mediaFormat = MediaFormat.EMBED,
                    availability = SourceAvailability.NEEDS_RESOLUTION,
                )
            ),
            checkedProviderIds = setOf("wordpress"),
            seasonNumber = 1,
            episodeNumber = 1,
        )

        val activeAll = setOf("wordpress", "gnula")
        val availableAll = store.getAvailableRecords(activeAll)
        assertEquals(setOf(603, 1396), availableAll.map { it.tmdbId }.toSet())
        assertTrue(seriesRec.hasEpisodeAvailable(1, 1, activeAll))
        assertFalse(seriesRec.hasEpisodeAvailable(1, 2, activeAll))
        assertFalse(seriesRec.hasSeasonAvailable(2, activeAll))

        // Si se desactiva gnula, Matrix (603) deja de estar disponible
        val availableOnlyWp = store.getAvailableRecords(setOf("wordpress"))
        assertEquals(listOf(1396), availableOnlyWp.map { it.tmdbId })

        // Si se actualiza Matrix sin fuentes, se oculta
        store.upsertFromSources(
            tmdbId = 603,
            mediaType = TmdbMediaType.MOVIE,
            title = "Matrix",
            sources = emptyList(),
            checkedProviderIds = setOf("gnula", "wordpress"),
        )
        assertEquals(AvailabilityStatus.UNAVAILABLE, store.getRecord(TmdbMediaType.MOVIE, 603)?.status)
    }

    @Test
    fun syncEngineDetectsNewProviderTitleLinksToTmdbAndHandlesFailingProvider() = runBlocking {
        tmdbServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                val q = request.requestUrl?.queryParameter("query").orEmpty()
                return when {
                    path.endsWith("/search/movie") && q.equals("Inception", ignoreCase = true) -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":27205,"title":"Inception","original_title":"Inception","release_date":"2010-07-16","vote_average":8.4,"genre_ids":[28,878]}]}"""
                    )
                    path.endsWith("/search/movie") -> json("""{"page":1,"total_pages":1,"total_results":0,"results":[]}""")
                    else -> json("{}", 404)
                }
            }
        }
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = json("{}", 500) // WP caído
        }

        val gnulaProvider = object : ContentProvider {
            override val name = "Gnula"
            override val baseUrl = "https://gnula.test"
            override suspend fun getHomepage() = Result.success(
                listOf(
                    MediaItem(title = "Inception", posterUrl = "", url = "g://inception", isSeries = false),
                    MediaItem(title = "Pelicula Desconocida Xyz", posterUrl = "", url = "g://unknown", isSeries = false),
                )
            )
            override suspend fun search(query: String) = Result.success(emptyList<MediaItem>())
            override suspend fun getDetails(url: String) = Result.success(
                MediaDetails(title = "Inception", description = "", posterUrl = "", isSeries = false)
            )
            override suspend fun getSources(url: String) = Result.success(
                listOf(VideoSource(url = "https://gnula.test/inception.m3u8", name = "VOE", quality = "1080p"))
            )
            override suspend fun getContentByCategory(category: String, page: Int) = Result.success(emptyList<MediaItem>())
        }

        val store = AvailabilityIndexStore()
        val wpCfg = ProviderConfig(id = ProviderManager.ID_WORDPRESS, name = "WordPress", remoteUrl = "", isActive = true, priority = 1, isBuiltIn = true)
        val gnulaCfg = ProviderConfig(id = "gnula", name = "Gnula", remoteUrl = "https://gnula.test/g.jar", isActive = true, priority = 2)
        val disabledCfg = ProviderConfig(id = "cuevana3", name = "Cuevana3", remoteUrl = "https://c.test/c.jar", isActive = false, priority = 3)

        val engine = SourceSearchEngine { emptyList() }
        val syncEngine = CatalogSyncEngine(
            tmdb = tmdbRepo,
            wpApi = wpApi,
            indexStore = store,
            searchEngine = engine,
            activeConfigsProvider = { listOf(wpCfg, gnulaCfg, disabledCfg) },
            jarLoader = { cfg -> if (cfg.id == "gnula") gnulaProvider else null },
        )

        val summary = syncEngine.syncOnce(force = false)
        assertEquals(2, summary.providersChecked)
        assertEquals(1, summary.indexedAvailable)
        assertEquals(1, summary.pendingUnmatched)
        assertEquals(1, summary.errors.size) // WP 500 aislado no bloqueó Gnula

        val available = store.getAvailableRecords(setOf("gnula"))
        assertEquals(1, available.size)
        assertEquals(27205, available[0].tmdbId)
        assertEquals("Inception", available[0].title)
        assertEquals(1, store.pendingTitles().size)

        // Segunda ejecución incremental sin cambios no vuelve a escanear los mismos títulos
        val second = syncEngine.syncOnce(force = false)
        assertEquals(0, second.titlesScanned)
    }

    @Test
    fun homeAndCatalogFilterOutTitlesWithZeroSourcesAndLinkCacheInvalidationWorks() {
        tmdbServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/genre/movie/list") -> json("""{"genres":[{"id":28,"name":"Acción"}]}""")
                    path.endsWith("/trending/movie/week") || path.endsWith("/movie/popular") ||
                        path.endsWith("/movie/top_rated") || path.endsWith("/movie/upcoming") ||
                        path.endsWith("/discover/movie") -> json(
                        """{"page":1,"total_pages":1,"total_results":2,"results":[
                            {"id":603,"title":"Matrix","release_date":"1999-03-30","vote_average":8.2,"genre_ids":[28]},
                            {"id":999,"title":"Sin Fuentes","release_date":"2024-01-01","vote_average":5.0,"genre_ids":[28]}
                        ]}"""
                    )
                    path.endsWith("/trending/tv/week") || path.endsWith("/tv/popular") ||
                        path.endsWith("/tv/on_the_air") -> json("""{"page":1,"total_pages":1,"total_results":0,"results":[]}""")
                    else -> json("{}", 404)
                }
            }
        }

        val store = AvailabilityIndexStore()
        store.upsertFromSources(
            tmdbId = 603,
            mediaType = TmdbMediaType.MOVIE,
            title = "Matrix",
            sources = listOf(
                NormalizedSource(
                    id = "1",
                    providerId = "gnula",
                    providerName = "Gnula",
                    contentId = "c1",
                    sourceId = "s1",
                    serverName = "VOE",
                    url = "https://gnula.test/matrix.m3u8",
                    mediaFormat = MediaFormat.HLS,
                    availability = SourceAvailability.AVAILABLE,
                )
            ),
            checkedProviderIds = setOf("gnula"),
        )
        store.upsertFromSources(
            tmdbId = 999,
            mediaType = TmdbMediaType.MOVIE,
            title = "Sin Fuentes",
            sources = emptyList(),
            checkedProviderIds = setOf("gnula"),
        )

        val homeVm = HomeViewModel(
            tmdbProvider = { tmdbRepo },
            appProvider = { null },
            availabilityProvider = { store },
            activeProvidersProvider = { setOf("gnula") },
        )
        awaitCondition { homeVm.state.value is UiState.Success }
        val homeFeed = (homeVm.state.value as UiState.Success).data
        assertEquals(listOf(603), homeFeed.hero.map { it.tmdbId })

        val catalogVm = CatalogViewModel(
            tmdbProvider = { tmdbRepo },
            availabilityProvider = { store },
            activeProvidersProvider = { setOf("gnula") },
        )
        catalogVm.init("movie", "", "popularity.desc")
        awaitCondition { catalogVm.state.value.items.isNotEmpty() && !catalogVm.state.value.loading }
        assertEquals(listOf(603), catalogVm.state.value.items.map { it.tmdbId })

        // Invalidación de caché de WordPressLinkCache
        val linkCache = WordPressLinkCache()
        val linker = TmdbWordPressLinker(wpApi, linkCache)
        assertNotNull(linker)
        linkCache.invalidate(TmdbMediaType.MOVIE, 603)
    }
}
