package com.osbin.butaca

import com.linarez.nexusfilm.provider.ContentProvider
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.linarez.nexusfilm.provider.VideoSource
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.TmdbMyListEntry
import com.osbin.butaca.data.TmdbMyListStore
import com.osbin.butaca.data.availability.AvailabilityIndexStore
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
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class Fase6Test {

    private lateinit var tmdbServer: MockWebServer
    private lateinit var wpServer: MockWebServer
    private lateinit var tmdbRepo: TmdbRepository
    private lateinit var wpApi: ButacaApi

    @Before
    fun setUp() {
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
    }

    private fun json(body: String, code: Int = 200): MockResponse =
        MockResponse().setResponseCode(code).setBody(body)

    @Test
    fun providerPriorityToggleAndWordPressDisabledDoNotBreakTmdbOrOtherProviders() = runBlocking {
        tmdbServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                json("""{"id":603,"title":"Matrix","original_title":"The Matrix","release_date":"1999-03-30","vote_average":8.2}""")
        }
        val wpCalls = AtomicInteger(0)
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                wpCalls.incrementAndGet()
                return json("""{"items":[{"id":10,"type":"pelicula","title":"Matrix","year":1999}],"page":1,"total_pages":1,"total":1}""")
            }
        }

        val gnulaProvider = fakeJar("gnula", "Matrix", "https://gnula.test/matrix.m3u8")
        val cuevanaProvider = fakeJar("cuevana3", "Matrix", "https://cuevana.test/matrix.m3u8")
        val playhubCalls = AtomicInteger(0)
        val playhubProvider = fakeJar("playhubmax", "Matrix", "https://playhub.test/matrix.m3u8") {
            playhubCalls.incrementAndGet()
        }

        // WordPress desactivado, Cuevana3 prioridad 1, Gnula prioridad 2, PlayHubMax desactivado
        val configs = listOf(
            ProviderConfig(id = ProviderManager.ID_WORDPRESS, name = "WordPress", remoteUrl = "", isActive = false, priority = 4, isBuiltIn = true),
            ProviderConfig(id = "cuevana3", name = "Cuevana3", remoteUrl = "https://c.test/c.jar", isActive = true, priority = 1),
            ProviderConfig(id = "gnula", name = "Gnula", remoteUrl = "https://g.test/g.jar", isActive = true, priority = 2),
            ProviderConfig(id = "playhubmax", name = "PlayHubMax", remoteUrl = "https://p.test/p.jar", isActive = false, priority = 3),
        )

        val engine = SourceSearchEngine {
            configs.map { cfg ->
                when (cfg.id) {
                    ProviderManager.ID_WORDPRESS -> cfg to WordPressSourceAdapter(wpApi, priorityProvider = { cfg.priority })
                    "cuevana3" -> cfg to JarContentSourceAdapter("cuevana3", "Cuevana3", { cfg.priority }) { cuevanaProvider }
                    "gnula" -> cfg to JarContentSourceAdapter("gnula", "Gnula", { cfg.priority }) { gnulaProvider }
                    else -> cfg to JarContentSourceAdapter("playhubmax", "PlayHubMax", { cfg.priority }) { playhubProvider }
                }
            }
        }

        // TMDB sigue funcionando con WordPress desactivado
        val tmdbDetails = tmdbRepo.getMovieDetails(603)
        assertTrue(tmdbDetails.isSuccess)
        assertEquals("Matrix", tmdbDetails.getOrThrow().title)

        // Búsqueda multiproveedor respeta prioridad (Cuevana3 antes que Gnula) y no consulta desactivados
        val res = engine.searchMovieSources(SourceQuery(title = "Matrix", tmdbId = "603", releaseYear = 1999))
        assertEquals(0, wpCalls.get())
        assertEquals(0, playhubCalls.get())
        assertEquals(listOf("cuevana3", "gnula"), res.sources.map { it.providerId })
    }

    @Test
    fun myListAddMovieSeriesDeduplicateRemovePersistOfflineAndIndependentOfProviders() {
        val tempFile = File.createTempFile("tmdb_mylist_test", ".json").apply { deleteOnExit() }
        val store = TmdbMyListStore(backingFile = tempFile, clockMs = { 123456L })

        val movie = TmdbMyListEntry(
            tmdbId = 603,
            mediaType = TmdbMediaType.MOVIE,
            title = "Matrix",
            posterUrl = "https://image.tmdb.org/t/p/w500/m.jpg",
            releaseYear = 1999,
        )
        val series = TmdbMyListEntry(
            tmdbId = 1396,
            mediaType = TmdbMediaType.TV,
            title = "Breaking Bad",
            posterUrl = "https://image.tmdb.org/t/p/w500/bb.jpg",
            releaseYear = 2008,
        )

        assertTrue(store.add(movie))
        assertTrue(store.add(series))
        // Intentar agregar dos veces el mismo título no duplica
        assertFalse(store.add(movie))
        assertEquals(2, store.entries.value.size)

        // Abrir ficha desde Mi lista conserva tmdbId y mediaType
        val movieRef = store.entries.value.first { it.tmdbId == 603 }.toContentRef()
        assertEquals(TmdbMediaType.MOVIE, movieRef.mediaType)
        assertEquals(603, movieRef.tmdbId)

        val seriesRef = store.entries.value.first { it.tmdbId == 1396 }.toContentRef()
        assertEquals(TmdbMediaType.TV, seriesRef.mediaType)
        assertEquals(1396, seriesRef.tmdbId)

        // Simular reinicio recargando desde disco (sin red)
        val reloaded = TmdbMyListStore(backingFile = tempFile)
        assertEquals(2, reloaded.entries.value.size)
        assertTrue(reloaded.contains(TmdbMediaType.MOVIE, 603))
        assertTrue(reloaded.contains(TmdbMediaType.TV, 1396))

        // Desactivar un proveedor / limpiar índice de disponibilidad NO borra elementos de Mi lista
        val availStore = AvailabilityIndexStore()
        availStore.upsertFromSources(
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
                    url = "https://gnula.test/m.m3u8",
                    mediaFormat = MediaFormat.HLS,
                    availability = SourceAvailability.AVAILABLE,
                )
            ),
            checkedProviderIds = setOf("gnula"),
        )
        assertTrue(availStore.getAvailableRecords(emptySet()).isEmpty())
        assertTrue(reloaded.contains(TmdbMediaType.MOVIE, 603))

        // Quitar un título
        assertTrue(reloaded.remove(TmdbMediaType.MOVIE, 603))
        val afterRemove = TmdbMyListStore(backingFile = tempFile)
        assertEquals(1, afterRemove.entries.value.size)
        assertFalse(afterRemove.contains(TmdbMediaType.MOVIE, 603))
        assertTrue(afterRemove.contains(TmdbMediaType.TV, 1396))
    }

    @Test
    fun legacyFavoritesMigrateSafelyWithoutConfusingWpIdWithTmdbId() = runBlocking {
        tmdbServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val q = request.requestUrl?.queryParameter("query").orEmpty()
                return when {
                    q.equals("Inception", ignoreCase = true) -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":27205,"title":"Inception","release_date":"2010-07-16","vote_average":8.4}]}"""
                    )
                    else -> json("""{"page":1,"total_pages":1,"total_results":0,"results":[]}""")
                }
            }
        }

        val tempFile = File.createTempFile("tmdb_mylist_mig", ".json").apply { deleteOnExit() }
        val store = TmdbMyListStore(backingFile = tempFile)
        val legacy = listOf(
            ItemSummary(id = 4444, type = "pelicula", title = "Inception", year = 2010),
            ItemSummary(id = 5555, type = "pelicula", title = "Exclusiva Sin TMDB", year = 2020),
        )

        val migrated = store.migrateLegacyFavorites(legacy, tmdbRepo)
        assertEquals(1, migrated)
        // Se usa el TMDB ID real (27205), NUNCA el wpId (4444)
        assertTrue(store.contains(TmdbMediaType.MOVIE, 27205))
        assertFalse(store.contains(TmdbMediaType.MOVIE, 4444))
        assertEquals(4444, store.entries.value.first().migratedFromWpId)
        assertFalse(store.contains(TmdbMediaType.MOVIE, 5555))
    }

    private fun fakeJar(
        id: String,
        title: String,
        url: String,
        onSearch: () -> Unit = {},
    ): ContentProvider = object : ContentProvider {
        override val name = id
        override val baseUrl = "https://$id.test"
        override suspend fun getHomepage() = Result.success(emptyList<MediaItem>())
        override suspend fun search(query: String): Result<List<MediaItem>> {
            onSearch()
            return Result.success(listOf(MediaItem(title = title, posterUrl = "", url = "$id://1", isSeries = false)))
        }
        override suspend fun getDetails(url: String) = Result.success(
            MediaDetails(title = title, description = "", posterUrl = "", isSeries = false)
        )
        override suspend fun getSources(urlStr: String) = Result.success(
            listOf(VideoSource(url = url, name = "VOE", quality = "1080p"))
        )
        override suspend fun getContentByCategory(category: String, page: Int) = Result.success(emptyList<MediaItem>())
    }
}
