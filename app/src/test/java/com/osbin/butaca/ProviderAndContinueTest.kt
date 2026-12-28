package com.osbin.butaca

import com.linarez.nexusfilm.provider.Episode
import com.linarez.nexusfilm.provider.MediaDetails
import com.linarez.nexusfilm.provider.MediaItem
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ContinueWatchingEntry
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.NavTransferStore
import com.osbin.butaca.data.Playable
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.ui.providerdetail.isProviderMovieWrapper
import com.osbin.butaca.ui.providerdetail.isProviderSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderAndContinueTest {
    @Test
    fun continueWatchingFormattingAndSerialization() {
        val serieEntry = ContinueWatchingEntry(
            slug = "wp:42",
            sourceKind = "wp",
            wpId = 42,
            title = "Breaking Bad",
            type = "serie",
            season = 2,
            episode = 5,
            episodeTitle = "Breakage",
            lastPositionMs = 600_000L,
            durationMs = 2_400_000L,
            serverLink = "https://example.com/embed",
        )
        assertTrue(serieEntry.isSeriesLike)
        assertEquals(0.25f, serieEntry.progressFraction, 0.001f)
        assertEquals("T2 E5 • Breakage", serieEntry.subtitleLabel())

        val movieEntry = ContinueWatchingEntry(
            slug = "prov:gnula:https://gnula.example/peli",
            sourceKind = "provider",
            providerId = "gnula",
            contentUrl = "https://gnula.example/peli",
            title = "Matrix",
            type = "pelicula",
            lastPositionMs = 1_200_000L,
            durationMs = 7_200_000L,
        )
        assertFalse(movieEntry.isSeriesLike)
        assertEquals("Película • quedan 100 min", movieEntry.subtitleLabel())

        val encoded = ButacaApi.json.encodeToString(ContinueWatchingEntry.serializer(), serieEntry)
        val decoded = ButacaApi.json.decodeFromString(ContinueWatchingEntry.serializer(), encoded)
        assertEquals(serieEntry, decoded)
    }

    @Test
    fun navTransferStoreRoundTrip() {
        val item = MediaItem("One Piece", "https://img/op.jpg", "https://jkanime.net/one-piece/", true)
        val itemToken = NavTransferStore.putMediaItem(item)
        assertEquals("One Piece", NavTransferStore.getMediaItem(itemToken)?.title)

        val meta = ContinueWatchingMeta(
            slug = "anime:https://jkanime.net/one-piece/",
            sourceKind = "anime",
            providerId = "jkanime",
            contentUrl = "https://jkanime.net/one-piece/",
            title = "One Piece",
            type = "anime",
            season = 1,
            episode = 10,
        )
        val playable = Playable(
            url = "https://cdn.example/master.m3u8",
            type = "direct",
            title = "One Piece · T1 E10",
            key = "anime:1:1:10",
            headers = mapOf("Referer" to "https://jkanime.net/"),
            continueMeta = meta,
            resumePositionMs = 123_000L,
        )
        val pToken = NavTransferStore.putPlayable(playable)
        val restored = NavTransferStore.getPlayable(pToken)
        assertNotNull(restored)
        assertEquals("https://jkanime.net/", restored!!.headers["Referer"])
        assertEquals(123_000L, restored.resumePositionMs)
        assertEquals("anime", restored.continueMeta?.sourceKind)
    }

    @Test
    fun providerConfigDefaultsShape() {
        val cfg = ProviderConfig(
            id = "jkanime",
            name = "Proveedor 1",
            remoteUrl = "https://linarez12.github.io/app/jkanime.jar",
            type = ProviderManager.TYPE_ANIME,
            isActive = true,
        )
        val json = ButacaApi.json.encodeToString(ProviderConfig.serializer(), cfg)
        val parsed = ButacaApi.json.decodeFromString(ProviderConfig.serializer(), json)
        assertEquals(cfg, parsed)
    }

    @Test
    fun detectsSingleEpisodeMovieWrapperFromProvider() {
        val item = MediaItem("November 1963", "https://img/p.jpg", "https://prov3/nov-1963", isSeries = false)
        val details = MediaDetails(
            title = "November 1963",
            description = "...",
            posterUrl = "https://img/p.jpg",
            episodes = listOf(Episode(name = "Reproducir Película", url = "https://prov3/watch/123", seasonNumber = 1, episodeNumber = 1)),
            isSeries = false,
        )
        assertTrue(isProviderMovieWrapper(item, details))
        assertFalse(isProviderSeries(item, details))

        val realSeriesItem = MediaItem("Serie X", "https://img/s.jpg", "https://prov3/serie-x", isSeries = true)
        val realSeriesDetails = MediaDetails(
            title = "Serie X",
            description = "...",
            posterUrl = "https://img/s.jpg",
            episodes = listOf(
                Episode(name = "Episodio 1", url = "https://prov3/ep/1", seasonNumber = 1, episodeNumber = 1),
                Episode(name = "Episodio 2", url = "https://prov3/ep/2", seasonNumber = 1, episodeNumber = 2),
            ),
            isSeries = true,
        )
        assertFalse(isProviderMovieWrapper(realSeriesItem, realSeriesDetails))
        assertTrue(isProviderSeries(realSeriesItem, realSeriesDetails))
    }
}
