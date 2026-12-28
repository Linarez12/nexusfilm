package com.osbin.butaca

import com.osbin.butaca.data.Episode
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.Season
import com.osbin.butaca.data.WatchEntry
import com.osbin.butaca.data.WatchKeys
import com.osbin.butaca.ui.detail.computeNextUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchTest {
    private fun ep(n: Int, withVideo: Boolean = true) = Episode(number = n, video = if (withVideo) "https://x/$n.mp4" else "")
    private val show = ItemDetail(
        id = 7, type = "serie", title = "Dark",
        seasons = listOf(
            Season(1, episodes = listOf(ep(1), ep(2), ep(3))),
            Season(2, episodes = listOf(ep(1), ep(2, withVideo = false))),
        ),
    )
    private fun k(s: Int, e: Int) = WatchKeys.episode(7, s, e)
    private fun seen(at: Long = 1) = WatchEntry(pos = 100, dur = 100, watched = true, at = at)

    @Test fun nadaVisto() = assertEquals("Ver T1 E1", computeNextUp(show, emptyMap())!!.label)

    @Test fun siguienteDespuesDelUltimoVisto() {
        val n = computeNextUp(show, mapOf(k(1, 1) to seen(), k(1, 2) to seen()))!!
        assertEquals("Siguiente: T1 E3", n.label)
    }

    @Test fun cruzaDeTemporada() {
        val n = computeNextUp(show, mapOf(k(1, 3) to seen()))!!
        assertEquals("Siguiente: T2 E1", n.label)
    }

    @Test fun aMediasTienePrioridad() {
        val partial = WatchEntry(pos = 600_000, dur = 1_500_000, at = 5)
        val n = computeNextUp(show, mapOf(k(1, 1) to seen(at = 1), k(1, 2) to partial))!!
        assertEquals("Continuar T1 E2", n.label)
    }

    @Test fun todoVistoVuelveAlInicio() {
        // T2 E2 no tiene video: no cuenta
        val all = mapOf(k(1, 1) to seen(), k(1, 2) to seen(), k(1, 3) to seen(), k(2, 1) to seen())
        assertEquals("Volver a ver T1 E1", computeNextUp(show, all)!!.label)
    }

    @Test fun peliculaNoUsaCapitulos() = assertNull(computeNextUp(show.copy(seasons = emptyList()), emptyMap()))

    @Test fun progresoYMinutos() {
        val e = WatchEntry(pos = 30 * 60_000L, dur = 45 * 60_000L)
        assertTrue(e.inProgress)
        assertEquals(15, e.remainingMin)
        assertEquals(0.666f, e.fraction, 0.01f)
    }
}
