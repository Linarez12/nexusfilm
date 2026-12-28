package com.osbin.butaca

import com.linarez.nexusfilm.provider.ContentProvider
import com.linarez.nexusfilm.provider.Episode as JarEpisode
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.linarez.nexusfilm.provider.VideoSource
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.Episode
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.PagedResponse
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.Season
import com.osbin.butaca.data.ServerSource
import com.osbin.butaca.data.sources.JarContentSourceAdapter
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.MediaSourceAdapter
import com.osbin.butaca.data.sources.ProviderHealth
import com.osbin.butaca.data.sources.SourceQuery
import com.osbin.butaca.data.sources.SourceSearchEngine
import com.osbin.butaca.data.sources.WordPressSourceAdapter
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

class SourceSearchEngineTest {

    private fun fakeApi(
        onItemCalls: AtomicInteger = AtomicInteger(0),
        detailToReturn: ItemDetail? = null,
    ): ButacaApi = Proxy.newProxyInstance(
        ButacaApi::class.java.classLoader,
        arrayOf(ButacaApi::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "item" -> {
                onItemCalls.incrementAndGet()
                detailToReturn ?: ItemDetail(id = 1, title = "Demo")
            }
            "search" -> PagedResponse()
            else -> throw UnsupportedOperationException(method.name)
        }
    } as ButacaApi

    @Test fun wordpressReusesProvidedItemDetailWithoutExtraHttpCalls() = runBlocking {
        val calls = AtomicInteger(0)
        val adapter = WordPressSourceAdapter(api = fakeApi(calls))
        val detail = ItemDetail(
            id = 55,
            type = "serie",
            title = "Mi Serie",
            seasons = listOf(
                Season(
                    number = 1,
                    episodes = listOf(
                        Episode(
                            number = 2,
                            title = "Ep 2",
                            videos = listOf(
                                ServerSource(url = "https://cdn.example/s1e2.m3u8", server = "Directo", lang = "Latino", quality = "1080p", type = "direct"),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val query = SourceQuery(title = "Mi Serie", wpItemId = 55, wpDetail = detail, isSeries = true)
        val sources = adapter.findEpisodeSources(query, season = 1, episode = 2)
        assertEquals(0, calls.get())
        assertEquals(1, sources.size)
        assertEquals(ProviderManager.ID_WORDPRESS, sources.first().providerId)
        assertEquals(MediaFormat.HLS, sources.first().mediaFormat)
    }

    @Test fun jarAdapterSupportsMovieWrapperAndEpisodes() = runBlocking {
        val jar = object : ContentProvider {
            override val name = "Gnula"
            override val baseUrl = "https://gnula.example"
            override suspend fun getHomepage() = Result.success(emptyList<MediaItem>())
            override suspend fun search(query: String) = Result.success(
                listOf(
                    MediaItem("Matrix", "", "/pelicula/matrix", isSeries = false),
                    MediaItem("Dark", "", "/serie/dark", isSeries = true),
                ),
            )
            override suspend fun getDetails(url: String): Result<MediaDetails> = when (url) {
                "/pelicula/matrix" -> Result.success(
                    MediaDetails(
                        title = "Matrix",
                        description = "",
                        posterUrl = "",
                        episodes = listOf(JarEpisode("Reproducir Película", "movie:/pelicula/matrix", 1, 1)),
                        isSeries = false,
                    ),
                )
                else -> Result.success(
                    MediaDetails(
                        title = "Dark",
                        description = "",
                        posterUrl = "",
                        episodes = listOf(JarEpisode("Ep 3", "/ver/dark-1x3", 1, 3)),
                        isSeries = true,
                    ),
                )
            }
            override suspend fun getSources(url: String): Result<List<VideoSource>> = when (url) {
                "movie:/pelicula/matrix" -> Result.success(listOf(VideoSource("https://voe.sx/e/abc", "Voe", "HD")))
                "/ver/dark-1x3" -> Result.success(listOf(VideoSource("https://streamwish.to/e/xyz", "Streamwish", "1080p")))
                else -> Result.success(emptyList())
            }
            override suspend fun getContentByCategory(category: String, page: Int) = Result.success(emptyList<MediaItem>())
        }

        val adapter = JarContentSourceAdapter("gnula", "Proveedor 1", { 2 }) { jar }
        val movieSources = adapter.findMovieSources(SourceQuery(title = "Matrix", isSeries = false))
        assertEquals(1, movieSources.size)
        assertEquals("gnula", movieSources.first().providerId)
        assertEquals("Voe", movieSources.first().serverName)

        val epSources = adapter.findEpisodeSources(SourceQuery(title = "Dark", isSeries = true), season = 1, episode = 3)
        assertEquals(1, epSources.size)
        assertEquals("Streamwish", epSources.first().serverName)

        val wrongSeason = adapter.findEpisodeSources(SourceQuery(title = "Dark", isSeries = true), season = 2, episode = 3)
        assertTrue(wrongSeason.isEmpty())
    }

    @Test fun engineRespectsPriorityIsolatesFailuresDeduplicatesAndKeepsAlternatives() = runBlocking {
        val wpCfg = ProviderConfig(ProviderManager.ID_WORDPRESS, "WordPress (Principal)", "", priority = 1, isBuiltIn = true, isActive = true)
        val p1Cfg = ProviderConfig("gnula", "Proveedor 1", "https://x/gnula.jar", priority = 2, isActive = true)
        val p2Cfg = ProviderConfig("cuevana3", "Proveedor 2", "https://x/cuevana3.jar", priority = 3, isActive = true)
        val p3Cfg = ProviderConfig("playhubmax", "Proveedor 3", "https://x/playhubmax.jar", priority = 4, isActive = false)

        val wpAdapter = WordPressSourceAdapter(api = fakeApi())
        val wpDetail = ItemDetail(
            id = 10,
            title = "Inception",
            videos = listOf(ServerSource("https://embed.example/shared", "Voe", "Latino", "HD", "embed")),
        )

        val failingAdapter = object : MediaSourceAdapter {
            override val id = "gnula"
            override val displayName = "Proveedor 1"
            override val isBuiltIn = false
            override suspend fun checkHealth() = ProviderHealth(id, false)
            override suspend fun findMovieSources(query: SourceQuery) = throw IllegalStateException("Timeout simulado")
            override suspend fun findEpisodeSources(query: SourceQuery, season: Int, episode: Int) = emptyList<com.osbin.butaca.data.sources.NormalizedSource>()
        }

        val altJar = object : ContentProvider {
            override val name = "Cuevana3"
            override val baseUrl = "https://c3.example"
            override suspend fun getHomepage() = Result.success(emptyList<MediaItem>())
            override suspend fun search(query: String) = Result.success(listOf(MediaItem("Inception", "", "/p/inception")))
            override suspend fun getDetails(url: String) = Result.success(MediaDetails("Inception", "", ""))
            override suspend fun getSources(url: String) = Result.success(
                listOf(
                    // Duplicado del de WP (debe ganar WP por prioridad 1) + uno exclusivo alternativo
                    VideoSource("https://embed.example/shared", "Voe", "HD"),
                    VideoSource("https://cdn.alt/inception.mp4", "Directo Alt", "1080p"),
                ),
            )
            override suspend fun getContentByCategory(category: String, page: Int) = Result.success(emptyList<MediaItem>())
        }
        val altAdapter = JarContentSourceAdapter("cuevana3", "Proveedor 2", { 3 }) { altJar }
        val disabledAdapter = object : MediaSourceAdapter {
            override val id = "playhubmax"
            override val displayName = "Proveedor 3"
            override val isBuiltIn = false
            override suspend fun checkHealth() = ProviderHealth(id, true)
            override suspend fun findMovieSources(query: SourceQuery) = error("No debe ejecutarse si está desactivado")
            override suspend fun findEpisodeSources(query: SourceQuery, season: Int, episode: Int) = emptyList<com.osbin.butaca.data.sources.NormalizedSource>()
        }

        val engine = SourceSearchEngine(perProviderTimeoutMs = 1_500L) {
            listOf(wpCfg to wpAdapter, p1Cfg to failingAdapter, p2Cfg to altAdapter, p3Cfg to disabledAdapter)
        }

        // Caso 1: WP encuentra fuente -> conserva WP primero y añade alternativas sin duplicar
        val res = engine.searchMovieSources(SourceQuery(title = "Inception", wpItemId = 10, wpDetail = wpDetail))
        assertEquals(2, res.sources.size)
        assertEquals(ProviderManager.ID_WORDPRESS, res.sources[0].providerId)
        assertEquals("cuevana3", res.sources[1].providerId)
        assertEquals(3, res.reports.size)
        assertTrue(res.reports.first { it.providerId == "gnula" }.error != null)

        // Caso 2: WP no tiene fuentes -> los alternativos proveen resultados
        val wpEmpty = ItemDetail(id = 11, title = "Inception")
        val fallbackRes = engine.searchMovieSources(SourceQuery(title = "Inception", wpItemId = 11, wpDetail = wpEmpty), forceRefresh = true)
        assertEquals(2, fallbackRes.sources.size)
        assertTrue(fallbackRes.sources.all { it.providerId == "cuevana3" })
    }

    @Test fun slowProviderTimesOutWithoutBlockingOthers() = runBlocking {
        val slowCfg = ProviderConfig("gnula", "Proveedor 1", "https://x/gnula.jar", priority = 1, isActive = true)
        val fastCfg = ProviderConfig("cuevana3", "Proveedor 2", "https://x/c3.jar", priority = 2, isActive = true)

        val slowAdapter = object : MediaSourceAdapter {
            override val id = "gnula"
            override val displayName = "Proveedor 1"
            override val isBuiltIn = false
            override suspend fun checkHealth() = ProviderHealth(id, false)
            override suspend fun findMovieSources(query: SourceQuery): List<com.osbin.butaca.data.sources.NormalizedSource> {
                delay(2_000L)
                return emptyList()
            }
            override suspend fun findEpisodeSources(query: SourceQuery, season: Int, episode: Int) = emptyList<com.osbin.butaca.data.sources.NormalizedSource>()
        }

        val fastJar = object : ContentProvider {
            override val name = "Cuevana3"
            override val baseUrl = "https://c3.example"
            override suspend fun getHomepage() = Result.success(emptyList<MediaItem>())
            override suspend fun search(query: String) = Result.success(listOf(MediaItem("Test", "", "/p/test")))
            override suspend fun getDetails(url: String) = Result.success(MediaDetails("Test", "", ""))
            override suspend fun getSources(url: String) = Result.success(listOf(VideoSource("https://cdn/test.m3u8", "HLS", "720p")))
            override suspend fun getContentByCategory(category: String, page: Int) = Result.success(emptyList<MediaItem>())
        }
        val fastAdapter = JarContentSourceAdapter("cuevana3", "Proveedor 2", { 2 }) { fastJar }

        val engine = SourceSearchEngine(perProviderTimeoutMs = 200L) {
            listOf(slowCfg to slowAdapter, fastCfg to fastAdapter)
        }
        val res = engine.searchMovieSources(SourceQuery(title = "Test"))
        assertEquals(1, res.sources.size)
        assertEquals("cuevana3", res.sources.first().providerId)
        assertEquals("Tiempo agotado", res.reports.first { it.providerId == "gnula" }.error)
    }
}
