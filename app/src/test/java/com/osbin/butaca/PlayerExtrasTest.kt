package com.osbin.butaca

import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.Episode
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.Season
import com.osbin.butaca.data.ServerSource
import com.osbin.butaca.ui.player.PlayerExtras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerExtrasTest {
    private fun ep(n: Int, vararg servers: String) = Episode(
        number = n, title = "Cap $n",
        videos = servers.map { ServerSource(url = "https://v/$n/$it.m3u8", server = it, type = "direct") },
    )
    private val show = ItemDetail(
        id = 7, title = "Serie",
        seasons = listOf(
            Season(2, episodes = listOf(ep(1, "A"), ep(2, "A", "B"))),
            Season(1, episodes = listOf(ep(2, "A", "B"), ep(1, "A"), ep(3))), // sin servidor → se salta
        ),
    )

    @Test fun nextInSameSeasonKeepsServer() {
        val meta = ContinueWatchingMeta(slug = "serie", title = "Serie", season = 1, episode = 1, serverName = "B", watchKey = "7:1:1")
        val n = PlayerExtras.nextEpisode(show, "7:1:1", "B", meta)!!
        assertEquals("7:1:2", n.playable.key)
        assertEquals("https://v/2/B.m3u8", n.playable.url)
        assertEquals("Serie · T1 E2", n.playable.title)
        assertEquals(2, n.playable.continueMeta?.episode)
        assertEquals("7:1:2", n.playable.continueMeta?.watchKey)
    }

    @Test fun jumpsSeasonAndSkipsEmpty() {
        val n = PlayerExtras.nextEpisode(show, "7:1:2")!!
        assertEquals("7:2:1", n.playable.key)
        assertNull(PlayerExtras.nextEpisode(show, "7:2:2"))
        assertNull(PlayerExtras.nextEpisode(show, "8:1:1"))
        assertNull(PlayerExtras.nextEpisode(show, "7"))
    }

    @Test fun boostAndFormat() {
        assertEquals(0, PlayerExtras.boostGainMb(100))
        assertEquals(602, PlayerExtras.boostGainMb(200))
        assertEquals("1:05", PlayerExtras.formatRemaining(65_400))
    }
}
