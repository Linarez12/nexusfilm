package com.osbin.butaca

import com.linarez.nexusfilm.provider.ContentProvider
import com.linarez.nexusfilm.provider.Episode
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.linarez.nexusfilm.provider.VideoSource
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.linking.TmdbWordPressLinker
import com.osbin.butaca.data.sources.JarContentSourceAdapter
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ServerGrouper
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.sources.SourcePrioritizer
import com.osbin.butaca.data.sources.SourceQuery
import com.osbin.butaca.data.sources.SourceSearchEngine
import com.osbin.butaca.data.sources.SourceSearchResult
import com.osbin.butaca.data.sources.WordPressSourceAdapter
import com.osbin.butaca.data.tmdb.TmdbApi
import com.osbin.butaca.data.tmdb.TmdbConfig
import com.osbin.butaca.data.tmdb.TmdbConnectionMode
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.UiState
import com.osbin.butaca.ui.components.TmdbContentRef
import com.osbin.butaca.ui.detail.TmdbDetailData
import com.osbin.butaca.ui.detail.TmdbDetailViewModel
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class TmdbUnifiedFlowTest {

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
    fun tmdbDetailLoadsMovieAndSeriesMetadataSeasonsAndHandlesError() {
        tmdbServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/movie/603") -> json(
                        """{"id":603,"title":"Matrix","original_title":"The Matrix","original_language":"en","overview":"Neo","poster_path":"/m.jpg","backdrop_path":"/mb.jpg","release_date":"1999-03-30","runtime":136,"vote_average":8.2,"status":"Released","genres":[{"id":28,"name":"Acción"}],"production_countries":[{"iso_3166_1":"US","name":"United States"}],"production_companies":[{"id":79,"name":"Village Roadshow"}]}"""
                    )
                    path.endsWith("/movie/603/credits") -> json(
                        """{"id":603,"cast":[{"id":6384,"name":"Keanu Reeves","character":"Neo","order":0}],"crew":[{"id":9339,"name":"Lana Wachowski","job":"Director","department":"Directing"}]}"""
                    )
                    path.endsWith("/movie/603/recommendations") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":604,"title":"Matrix Reloaded","release_date":"2003-05-15","vote_average":7.1}]}"""
                    )
                    path.endsWith("/tv/1396") -> json(
                        """{"id":1396,"name":"Breaking Bad","original_name":"Breaking Bad","original_language":"en","overview":"Walter White","poster_path":"/bb.jpg","first_air_date":"2008-01-20","number_of_seasons":2,"number_of_episodes":20,"vote_average":8.9,"status":"Ended","genres":[{"id":18,"name":"Drama"}],"created_by":[{"id":66633,"name":"Vince Gilligan"}],"seasons":[{"id":1,"season_number":1,"name":"Temporada 1","episode_count":7},{"id":2,"season_number":2,"name":"Temporada 2","episode_count":13}],"production_countries":[{"iso_3166_1":"US","name":"United States"}],"production_companies":[{"id":2605,"name":"High Bridge"}]}"""
                    )
                    path.endsWith("/tv/1396/credits") -> json("""{"id":1396,"cast":[{"id":17419,"name":"Bryan Cranston","character":"Walter White","order":0}],"crew":[]}""")
                    path.endsWith("/tv/1396/recommendations") -> json("""{"page":1,"total_pages":1,"total_results":0,"results":[]}""")
                    path.endsWith("/tv/1396/season/1") -> json(
                        """{"id":1,"season_number":1,"name":"Temporada 1","episodes":[{"id":62085,"season_number":1,"episode_number":1,"name":"Piloto","overview":"Inicio","air_date":"2008-01-20","runtime":58,"vote_average":8.3}]}"""
                    )
                    path.endsWith("/tv/1396/season/2") -> json(
                        """{"id":2,"season_number":2,"name":"Temporada 2","episodes":[{"id":62092,"season_number":2,"episode_number":1,"name":"Seven Thirty-Seven","overview":"S2E1","air_date":"2009-03-08","runtime":47,"vote_average":8.5}]}"""
                    )
                    else -> json("{}", 500)
                }
            }
        }

        val movieVm = TmdbDetailViewModel(tmdbProvider = { tmdbRepo })
        movieVm.load(TmdbContentRef(tmdbId = 603, mediaType = TmdbMediaType.MOVIE, title = "Matrix"))
        awaitCondition { movieVm.state.value is UiState.Success }
        val movieData = (movieVm.state.value as UiState.Success).data as TmdbDetailData.Movie
        assertEquals("en", movieData.details.originalLanguage)
        assertEquals(listOf("United States"), movieData.details.productionCountries)
        assertEquals(listOf("Village Roadshow"), movieData.details.productionCompanies)
        assertEquals("Keanu Reeves", movieData.credits?.cast?.first()?.name)
        assertEquals("Lana Wachowski", movieData.credits?.directors?.first()?.name)
        assertEquals(604, movieData.recommendations.first().tmdbId)

        val movieReq = TmdbDetailViewModel.buildMovieSelectionRequest(movieData.details)
        assertEquals("603", movieReq.query.tmdbId)
        assertEquals("The Matrix", movieReq.query.originalTitle)
        assertEquals(1999, movieReq.query.releaseYear)
        assertFalse(movieReq.query.isSeries)

        val tvVm = TmdbDetailViewModel(tmdbProvider = { tmdbRepo })
        tvVm.load(TmdbContentRef(tmdbId = 1396, mediaType = TmdbMediaType.TV, title = "Breaking Bad"))
        awaitCondition { tvVm.state.value is UiState.Success }
        val tvData = (tvVm.state.value as UiState.Success).data as TmdbDetailData.Series
        assertEquals(1, tvData.selectedSeasonNumber)
        assertEquals("Piloto", tvData.seasonsCache[1]?.episodes?.first()?.name)

        tvVm.selectSeason(2)
        awaitCondition {
            val s = (tvVm.state.value as? UiState.Success)?.data as? TmdbDetailData.Series
            s != null && s.selectedSeasonNumber == 2 && s.seasonsCache.containsKey(2)
        }
        val tvData2 = (tvVm.state.value as UiState.Success).data as TmdbDetailData.Series
        val ep2 = tvData2.seasonsCache[2]!!.episodes.first()
        assertEquals("Seven Thirty-Seven", ep2.name)
        val epReq = TmdbDetailViewModel.buildEpisodeSelectionRequest(tvData2.details, ep2)
        assertEquals(2, epReq.season)
        assertEquals(1, epReq.episode)
        assertEquals("1396", epReq.query.tmdbId)
        assertTrue(epReq.query.isSeries)

        val errVm = TmdbDetailViewModel(tmdbProvider = { tmdbRepo })
        errVm.load(TmdbContentRef(tmdbId = 99999, mediaType = TmdbMediaType.MOVIE, title = "Error"))
        awaitCondition { errVm.state.value is UiState.Error }
        assertTrue(errVm.state.value is UiState.Error)
    }

    @Test
    fun multiProviderSearchRunsAllEnabledRespectsDisabledAndStreamsProgress() = runBlocking {
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/search") -> json("""{"items":[{"id":333,"type":"pelicula","title":"Matrix","year":1999}],"page":1,"total_pages":1,"total":1}""")
                    path.endsWith("/item/333") -> {
                        Thread.sleep(60) // WordPress más lento que proveedor externo
                        json("""{"id":333,"type":"pelicula","title":"Matrix","year":1999,"videos":[{"url":"https://wp.test/matrix.m3u8","server":"VOE","lang":"Latino","quality":"1080p","type":"hls"}]}""")
                    }
                    else -> json("{}", 404)
                }
            }
        }

        val disabledCalls = AtomicInteger(0)
        val gnulaProvider = fakeJarProvider(
            items = listOf(MediaItem(title = "The Matrix", posterUrl = "", url = "g://matrix", isSeries = false)),
            sources = listOf(
                VideoSource(name = "VOE", url = "https://gnula.test/matrix.m3u8", quality = "1080p", headers = mapOf("Referer" to "https://gnula.test/", "Cookie" to "sid=abc")),
                VideoSource(name = "VOE", url = "https://wp.test/matrix.m3u8", quality = "1080p"), // duplicado de WP
            ),
        )
        val failingProvider = object : ContentProvider {
            override val name = "Cuevana3"
            override val baseUrl = "https://cuevana.test"
            override suspend fun getHomepage() = Result.failure<List<MediaItem>>(RuntimeException("Down"))
            override suspend fun search(query: String) = Result.failure<List<MediaItem>>(RuntimeException("Timeout"))
            override suspend fun getDetails(url: String) = Result.failure<MediaDetails>(RuntimeException("Timeout"))
            override suspend fun getSources(url: String) = Result.failure<List<VideoSource>>(RuntimeException("Timeout"))
            override suspend fun getContentByCategory(category: String, page: Int) = Result.failure<List<MediaItem>>(RuntimeException("Timeout"))
        }
        val disabledProvider = fakeJarProvider(
            items = emptyList(),
            sources = emptyList(),
            onSearch = { disabledCalls.incrementAndGet() },
        )

        val linker = TmdbWordPressLinker(wpApi)
        val wpCfg = ProviderConfig(id = ProviderManager.ID_WORDPRESS, name = "WordPress", remoteUrl = "", isActive = true, priority = 1, isBuiltIn = true)
        val gnulaCfg = ProviderConfig(id = "gnula", name = "Gnula", remoteUrl = "https://a.test/g.jar", isActive = true, priority = 2)
        val cuevanaCfg = ProviderConfig(id = "cuevana3", name = "Cuevana3", remoteUrl = "https://a.test/c.jar", isActive = true, priority = 3)
        val disabledCfg = ProviderConfig(id = "playhubmax", name = "PlayHubMax", remoteUrl = "https://a.test/p.jar", isActive = false, priority = 4)

        val progressSnapshots = CopyOnWriteArrayList<SourceSearchResult>()
        val engine = SourceSearchEngine {
            listOf(
                wpCfg to WordPressSourceAdapter(wpApi, priorityProvider = { 1 }, linker = linker),
                gnulaCfg to JarContentSourceAdapter("gnula", "Gnula", { 2 }) { gnulaProvider },
                cuevanaCfg to JarContentSourceAdapter("cuevana3", "Cuevana3", { 3 }) { failingProvider },
                disabledCfg to JarContentSourceAdapter("playhubmax", "PlayHubMax", { 4 }) { disabledProvider },
            )
        }

        val res = engine.searchMovieSources(
            SourceQuery(title = "Matrix", tmdbId = "603", releaseYear = 1999, originalTitle = "The Matrix"),
            onProgress = { progressSnapshots.add(it) },
        )

        assertEquals(0, disabledCalls.get())
        assertTrue(progressSnapshots.size >= 2)
        // Duplicado exacto eliminado, alternativas distintas conservadas (WP + Gnula)
        assertEquals(2, res.sources.size)
        assertEquals("https://wp.test/matrix.m3u8", res.sources[0].url)
        assertEquals("https://gnula.test/matrix.m3u8", res.sources[1].url)
        assertEquals("https://gnula.test/", res.sources[1].headers["Referer"])
        assertEquals("sid=abc", res.sources[1].headers["Cookie"])
    }

    @Test
    fun jarAdapterRejectsWrongTypeOrWrongYearAndHandlesEpisodesSafely() = runBlocking {
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                json("""{"items":[],"page":1,"total_pages":1,"total":0}""")
        }

        val seriesOnlyProvider = fakeJarProvider(
            items = listOf(MediaItem(title = "Fargo", posterUrl = "", url = "s://fargo", isSeries = true)),
            episodes = listOf(Episode(name = "E1", url = "ep://1", seasonNumber = 1, episodeNumber = 1)),
            sources = listOf(VideoSource(name = "FileMoon", url = "https://fm.test/s1e1.mp4", quality = "720p")),
        )

        val linker = TmdbWordPressLinker(wpApi)
        val wpCfg = ProviderConfig(id = ProviderManager.ID_WORDPRESS, name = "WordPress", remoteUrl = "", isActive = true, priority = 1, isBuiltIn = true)
        val jarCfg = ProviderConfig(id = "gnula", name = "Gnula", remoteUrl = "https://a.test/g.jar", isActive = true, priority = 2)

        val engine = SourceSearchEngine {
            listOf(
                wpCfg to WordPressSourceAdapter(wpApi, priorityProvider = { 1 }, linker = linker),
                jarCfg to JarContentSourceAdapter("gnula", "Gnula", { 2 }) { seriesOnlyProvider },
            )
        }

        // Búsqueda como película no debe devolver la serie Fargo ni fallar si WP no tiene coincidencia
        val movieRes = engine.searchMovieSources(SourceQuery(title = "Fargo", tmdbId = "275", isSeries = false, releaseYear = 1996))
        assertTrue(movieRes.sources.isEmpty())

        // Episodio existente T1E1 sí responde desde proveedor externo aunque WP no tenga coincidencia
        val epValid = engine.searchEpisodeSources(SourceQuery(title = "Fargo", tmdbId = "60622", isSeries = true, releaseYear = 2014), season = 1, episode = 1)
        assertEquals(1, epValid.sources.size)
        assertEquals("https://fm.test/s1e1.mp4", epValid.sources[0].url)

        // Temporada / episodio inexistente devuelve vacío
        val epWrong = engine.searchEpisodeSources(SourceQuery(title = "Fargo", tmdbId = "60622", isSeries = true, releaseYear = 2014), season = 3, episode = 9)
        assertTrue(epWrong.sources.isEmpty())
    }

    @Test
    fun serverGrouperAndPrioritizerPreserveLanguageHeadersAndOrder() {
        val sources = listOf(
            NormalizedSource(
                id = "1",
                providerId = "gnula",
                providerName = "Gnula",
                contentId = "c1",
                sourceId = "s1",
                serverName = "VOE TBR",
                language = "Latino",
                url = "https://voe.test/embed/1",
                mediaFormat = MediaFormat.EMBED,
                availability = SourceAvailability.NEEDS_RESOLUTION,
                headers = mapOf("Referer" to "https://voe.test/"),
                subtitles = listOf("https://subs.test/es.vtt"),
                priority = 2,
            ),
            NormalizedSource(
                id = "2",
                providerId = "wordpress",
                providerName = "WordPress",
                contentId = "c1",
                sourceId = "s2",
                serverName = "VOE",
                language = "Español Latino",
                url = "https://voe.test/master.m3u8",
                mediaFormat = MediaFormat.HLS,
                availability = SourceAvailability.AVAILABLE,
                headers = mapOf("Referer" to "https://voe.test/", "Cookie" to "token=1"),
                priority = 1,
            ),
            NormalizedSource(
                id = "3",
                providerId = "cuevana3",
                providerName = "Cuevana3",
                contentId = "c1",
                sourceId = "s3",
                serverName = "VOE",
                language = "English",
                url = "https://voe.test/en.mp4",
                mediaFormat = MediaFormat.MP4,
                availability = SourceAvailability.AVAILABLE,
                priority = 3,
            ),
        )

        val groups = ServerGrouper.groupSources(sources, "pelicula")
        // Latino y English deben permanecer separados aunque sean ambos VOE
        assertEquals(2, groups.size)
        val latinoGroup = groups.first { it.key.language == "Latino" }
        assertEquals(2, latinoGroup.sources.size)
        // HLS directo debe ir antes que EMBED
        val sorted = SourcePrioritizer.sortSources(latinoGroup.sources)
        assertEquals(MediaFormat.HLS, sorted[0].mediaFormat)
        assertEquals(MediaFormat.EMBED, sorted[1].mediaFormat)
        assertEquals(listOf("https://subs.test/es.vtt"), sorted[1].subtitles)
    }

    private fun fakeJarProvider(
        items: List<MediaItem>,
        sources: List<VideoSource>,
        episodes: List<Episode> = emptyList(),
        onSearch: () -> Unit = {},
    ): ContentProvider = object : ContentProvider {
        override val name = "FakeJar"
        override val baseUrl = "https://fake.test"
        override suspend fun getHomepage() = Result.success(items)
        override suspend fun search(query: String): Result<List<MediaItem>> {
            onSearch()
            return Result.success(items)
        }
        override suspend fun getDetails(url: String): Result<MediaDetails> {
            val isSeries = items.firstOrNull { it.url == url }?.isSeries ?: false
            return Result.success(
                MediaDetails(
                    title = items.firstOrNull()?.title.orEmpty(),
                    description = "",
                    posterUrl = "",
                    episodes = episodes,
                    isSeries = isSeries,
                )
            )
        }
        override suspend fun getSources(url: String) = Result.success(sources)
        override suspend fun getContentByCategory(category: String, page: Int) = Result.success(emptyList<MediaItem>())
    }
}
