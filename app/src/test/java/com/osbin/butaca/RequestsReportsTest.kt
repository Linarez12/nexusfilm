package com.osbin.butaca

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ReportPayload
import com.osbin.butaca.data.availability.AvailabilityIndexStore
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.SourceAvailability
import com.osbin.butaca.data.tmdb.TmdbApi
import com.osbin.butaca.data.tmdb.TmdbConfig
import com.osbin.butaca.data.tmdb.TmdbConnectionMode
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.requests.RequestsViewModel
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

@OptIn(ExperimentalCoroutinesApi::class)
class RequestsReportsTest {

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
    fun requestsViewModelDetectsAlreadyAvailableAndSubmitsMissingRequest() = runBlocking {
        val postedBodies = CopyOnWriteArrayList<String>()
        tmdbServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return if (path.endsWith("/search/multi")) {
                    json(
                        """{"page":1,"total_pages":1,"total_results":2,"results":[
                            {"id":603,"media_type":"movie","title":"Matrix","release_date":"1999-03-30","vote_average":8.2},
                            {"id":99999,"media_type":"movie","title":"Película Pendiente","release_date":"2026-01-01","vote_average":7.0}
                        ]}"""
                    )
                } else {
                    json("{}", 404)
                }
            }
        }
        wpServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                val body = request.body.readUtf8()
                postedBodies.add("$path|$body")
                return when {
                    path.endsWith("/request") -> json("""{"ok":true,"id":42,"already_requested":false,"message":"Pedido enviado correctamente."}""")
                    path.endsWith("/report") -> json("""{"ok":true,"id":77,"message":"Reporte enviado."}""")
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

        val vm = RequestsViewModel(
            tmdbProvider = { tmdbRepo },
            wpApiProvider = { wpApi },
            availabilityProvider = { store },
            syncEngineProvider = { null },
            activeProvidersProvider = { setOf("gnula") },
            debounceMs = 20L,
        )

        vm.query.value = "matrix"
        awaitCondition { vm.state.value.results.size == 2 && !vm.state.value.loading }

        // Seleccionar Matrix -> detecta que YA está disponible
        val matrixCard = vm.state.value.results.first { it.tmdbId == 603 }
        vm.selectCandidate(matrixCard)
        awaitCondition { vm.state.value.selected?.checkingAvailability == false }
        assertTrue(vm.state.value.selected!!.isAvailableInApp)
        assertEquals(1, vm.state.value.selected!!.availableSourcesCount)

        // Seleccionar película sin servidores -> permite enviar pedido a WordPress
        val missingCard = vm.state.value.results.first { it.tmdbId == 99999 }
        vm.selectCandidate(missingCard)
        awaitCondition { vm.state.value.selected?.checkingAvailability == false }
        assertFalse(vm.state.value.selected!!.isAvailableInApp)

        vm.updateNote("En español latino por favor")
        vm.submitRequest()
        awaitCondition { vm.state.value.selected?.submitMessage != null }
        assertEquals("Pedido enviado correctamente.", vm.state.value.selected!!.submitMessage)
        assertTrue(postedBodies.any { it.contains("/request") && it.contains("\"tmdb_id\":99999") && it.contains("latino") })

        // Enviar reporte a WordPress
        val reportResp = wpApi.submitReport(
            ReportPayload(
                tmdbId = 603,
                mediaType = "movie",
                title = "Matrix",
                reason = "enlace_caido",
                details = "VOE caído",
            )
        )
        assertTrue(reportResp.ok)
        assertTrue(postedBodies.any { it.contains("/report") && it.contains("enlace_caido") })
    }
}
