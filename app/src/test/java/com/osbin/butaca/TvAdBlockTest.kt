package com.osbin.butaca

import com.osbin.butaca.ui.tv.isTvAdUrl
import com.osbin.butaca.ui.tv.shouldBlockTvNavigation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvAdBlockTest {
    @Test
    fun blocksPlayerAdAndTrackerUrlsButAllowsStreams() {
        assertTrue(isTvAdUrl("https://chamate.tv/script.js"))
        assertTrue(isTvAdUrl("https://cdn.profitablecpmratenetwork.com/banner.js"))
        assertTrue(isTvAdUrl("https://www.highrevenuegate.com/abc/invoke.js"))
        assertTrue(isTvAdUrl("https://cdn.acscdn.com/script/aclib.js"))
        assertTrue(isTvAdUrl("https://example.com/vast/preroll.xml"))
        assertTrue(isTvAdUrl("https://cdn.example.com/disable-devtool.min.js"))

        assertFalse(isTvAdUrl("https://nexusdeportes2.vercel.app/"))
        assertFalse(isTvAdUrl("https://cinefipop.blogspot.com/p/tv-en-vivo-root-bg-000-surface-0d0d0d.html"))
        assertFalse(isTvAdUrl("https://cdn.streamserver.example/live/ch1/master.m3u8"))
    }

    @Test
    fun blocksClickjackingInsideSportsPlayerIframesAndAllowsMainAppHosts() {
        // Sitios propios permitidos en el frame principal
        assertFalse(shouldBlockTvNavigation("https://nexusdeportes2.vercel.app/match/1", isForMainFrame = true, isRedirect = false))
        assertFalse(shouldBlockTvNavigation("https://cinefipop.blogspot.com/p/live.html", isForMainFrame = true, isRedirect = false))

        // Secuestro del frame principal o intent:// bloqueado
        assertTrue(shouldBlockTvNavigation("https://external-offer.xyz/win", isForMainFrame = true, isRedirect = false))
        assertTrue(shouldBlockTvNavigation("intent://open#Intent;end", isForMainFrame = false, isRedirect = false))

        // Clic publicitario dentro de un iframe del reproductor bloqueado aunque sea dominio desconocido
        assertTrue(shouldBlockTvNavigation("https://random-promo-redirect.click/offer", isForMainFrame = false, isRedirect = false))

        // Redirección HTTP legítima de carga inicial de iframe permitida si no es dominio de anuncios
        assertFalse(shouldBlockTvNavigation("https://stream-cdn.example/embed/live1", isForMainFrame = false, isRedirect = true))
        assertTrue(shouldBlockTvNavigation("https://bet365.com/offer", isForMainFrame = false, isRedirect = true))
    }
}
