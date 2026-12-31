package com.osbin.butaca

import com.osbin.butaca.data.tmdb.TmdbApi
import com.osbin.butaca.data.tmdb.TmdbConfig
import com.osbin.butaca.data.tmdb.TmdbConnectionMode
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.UiState
import com.osbin.butaca.ui.catalog.CatalogViewModel
import com.osbin.butaca.ui.components.TmdbHomeSectionType
import com.osbin.butaca.ui.home.HomeViewModel
import com.osbin.butaca.ui.search.SearchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import java.util.concurrent.Executors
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
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class TmdbCatalogScreensTest {

    private lateinit var server: MockWebServer
    private lateinit var repo: TmdbRepository
    private val mainThread = Executors.newSingleThreadExecutor()
    private val mainDispatcher = mainThread.asCoroutineDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        server = MockWebServer()
        server.start()
        val cfg = TmdbConfig(
            mode = TmdbConnectionMode.DIRECT,
            baseUrl = server.url("/").toString(),
            apiKey = "test-key",
        )
        repo = TmdbRepository(TmdbApi.create(cfg), cfg)
    }

    @After
    fun tearDown() {
        server.shutdown()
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
    fun homeViewModelLoadsAllTmdbSectionsAndPreservesMediaTypes() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path.endsWith("/genre/movie/list") -> json("""{"genres":[{"id":28,"name":"Acción"}]}""")
                    path.endsWith("/trending/movie/week") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":550,"title":"Fight Club","poster_path":"/p1.jpg","backdrop_path":"/b1.jpg","release_date":"1999-10-15","vote_average":8.4,"genre_ids":[28]}]}"""
                    )
                    path.endsWith("/trending/tv/week") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":1396,"name":"Breaking Bad","poster_path":"/p2.jpg","backdrop_path":"/b2.jpg","first_air_date":"2008-01-20","vote_average":8.9,"genre_ids":[18]}]}"""
                    )
                    path.endsWith("/movie/popular") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":603,"title":"Matrix","poster_path":"/p3.jpg","release_date":"1999-03-30","vote_average":8.2}]}"""
                    )
                    path.endsWith("/tv/popular") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":1399,"name":"Game of Thrones","poster_path":"/p4.jpg","first_air_date":"2011-04-17","vote_average":8.4}]}"""
                    )
                    path.endsWith("/movie/top_rated") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":278,"title":"Shawshank","poster_path":"/p5.jpg","release_date":"1994-09-23","vote_average":8.7}]}"""
                    )
                    path.endsWith("/movie/now_playing") || path.endsWith("/movie/upcoming") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":999,"title":"Recent Film","poster_path":"/p6.jpg","release_date":"2026-12-01","vote_average":7.1}]}"""
                    )
                    path.endsWith("/tv/on_the_air") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":888,"name":"Ongoing Show","poster_path":"/p7.jpg","first_air_date":"2025-01-01","vote_average":7.9}]}"""
                    )
                    else -> json("{}", 404)
                }
            }
        }

        val vm = HomeViewModel(tmdbProvider = { repo }, appProvider = { null })
        awaitCondition { vm.state.value is UiState.Success }

        val feed = (vm.state.value as UiState.Success).data
        assertEquals(2, feed.hero.size)
        assertEquals(550, feed.hero[0].tmdbId)
        assertEquals(TmdbMediaType.MOVIE, feed.hero[0].mediaType)
        assertEquals(1396, feed.hero[1].tmdbId)
        assertEquals(TmdbMediaType.TV, feed.hero[1].mediaType)

        val types = feed.sections.map { it.sectionType }
        assertEquals(
            listOf(
                TmdbHomeSectionType.TRENDING_ALL,
                TmdbHomeSectionType.POPULAR_MOVIES,
                TmdbHomeSectionType.POPULAR_TV,
                TmdbHomeSectionType.TOP_RATED_MOVIES,
                TmdbHomeSectionType.UPCOMING_MOVIES,
                TmdbHomeSectionType.ON_THE_AIR_TV,
            ),
            types,
        )
        assertEquals(1, vm.genres.value.size)
        assertEquals("Acción", vm.genres.value[0].name)
    }

    @Test
    fun homeViewModelEmitsErrorWhenAllRequestsFail() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                json("""{"status_message":"Server error"}""", 500)
        }

        val vm = HomeViewModel(tmdbProvider = { repo }, appProvider = { null })
        awaitCondition { vm.state.value is UiState.Error }
        assertTrue(vm.state.value is UiState.Error)
    }

    @Test
    fun catalogViewModelFiltersAndPaginatesWithoutDuplicates() {
        val requests = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                requests.add("${url.encodedPath}?${url.encodedQuery.orEmpty()}")
                val path = url.encodedPath
                val page = url.queryParameter("page")?.toIntOrNull() ?: 1
                return when {
                    path.endsWith("/genre/movie/list") -> json("""{"genres":[{"id":28,"name":"Acción"}]}""")
                    path.endsWith("/genre/tv/list") -> json("""{"genres":[{"id":18,"name":"Drama"}]}""")
                    path.endsWith("/discover/movie") -> {
                        if (page == 1) {
                            json("""{"page":1,"total_pages":2,"total_results":2,"results":[{"id":101,"title":"Movie One","release_date":"2024-01-01","vote_average":7.5}]}""")
                        } else {
                            json("""{"page":2,"total_pages":2,"total_results":2,"results":[{"id":101,"title":"Movie One","release_date":"2024-01-01","vote_average":7.5},{"id":102,"title":"Movie Two","release_date":"2024-02-01","vote_average":8.1}]}""")
                        }
                    }
                    path.endsWith("/discover/tv") -> json(
                        """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":201,"name":"Series One","first_air_date":"2023-05-05","vote_average":8.6}]}"""
                    )
                    else -> json("{}", 404)
                }
            }
        }

        val vm = CatalogViewModel(tmdbProvider = { repo })
        vm.init("movie", "", "popularity.desc")
        awaitCondition { vm.state.value.items.size == 1 && !vm.state.value.loading }

        vm.loadMore()
        awaitCondition { vm.state.value.items.size == 2 && !vm.state.value.loading }
        assertEquals(listOf(101, 102), vm.state.value.items.map { it.tmdbId })

        vm.setFilter(type = "tv", genreId = 18, orderby = "release_date.desc")
        awaitCondition {
            vm.state.value.type == "tv" &&
                vm.state.value.items.size == 1 &&
                !vm.state.value.loading
        }
        assertEquals(201, vm.state.value.items[0].tmdbId)
        assertEquals(TmdbMediaType.TV, vm.state.value.items[0].mediaType)
        assertTrue(requests.any { it.contains("/discover/tv") && it.contains("with_genres=18") && it.contains("sort_by=first_air_date.desc") })
    }

    @Test
    fun searchViewModelDebouncesCancelsPaginatesAndRecoversOnRetry() {
        val searchQueries = CopyOnWriteArrayList<String>()
        var failNext = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val q = url.queryParameter("query").orEmpty()
                val page = url.queryParameter("page")?.toIntOrNull() ?: 1
                searchQueries.add("$q#$page")
                if (failNext) {
                    failNext = false
                    return json("""{"status_message":"Temporary failure"}""", 500)
                }
                return when (q) {
                    "dune" -> if (page == 1) {
                        json(
                            """{"page":1,"total_pages":2,"total_results":3,"results":[
                                {"id":438631,"media_type":"movie","title":"Dune","release_date":"2021-09-15","vote_average":7.8},
                                {"id":777,"media_type":"person","name":"Denis Villeneuve"},
                                {"id":999,"media_type":"unknown","name":"Ignored"}
                            ]}"""
                        )
                    } else {
                        json(
                            """{"page":2,"total_pages":2,"total_results":3,"results":[
                                {"id":438631,"media_type":"movie","title":"Dune","release_date":"2021-09-15","vote_average":7.8},
                                {"id":693134,"media_type":"tv","name":"Dune: Prophecy","first_air_date":"2024-11-17","vote_average":7.4}
                            ]}"""
                        )
                    }
                    else -> json("""{"page":1,"total_pages":1,"total_results":0,"results":[]}""")
                }
            }
        }

        val vm = SearchViewModel(tmdbProvider = { repo }, debounceMs = 40L)
        vm.query.value = "a"
        Thread.sleep(80)
        assertTrue(searchQueries.isEmpty())

        // Rapid changes: only final query should execute after debounce
        vm.query.value = "du"
        vm.query.value = "dun"
        vm.query.value = "dune"
        awaitCondition { vm.state.value.items.size == 2 && !vm.state.value.loading }

        assertEquals(listOf("dune#1"), searchQueries.toList())
        // MOVIE/TV prioritized before PERSON; UNKNOWN filtered out
        assertEquals(TmdbMediaType.MOVIE, vm.state.value.items[0].mediaType)
        assertEquals(438631, vm.state.value.items[0].tmdbId)
        assertEquals(TmdbMediaType.PERSON, vm.state.value.items[1].mediaType)

        vm.loadMore()
        awaitCondition { vm.state.value.items.size == 3 && !vm.state.value.loadingMore }
        assertTrue(vm.state.value.items.any { it.tmdbId == 693134 && it.mediaType == TmdbMediaType.TV })

        // Error and retry
        failNext = true
        vm.query.value = "matrix"
        awaitCondition { vm.state.value.error != null && !vm.state.value.loading }
        vm.retry()
        awaitCondition { vm.state.value.error == null && !vm.state.value.loading }
        assertFalse(vm.state.value.loading)
    }
}
