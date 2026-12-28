package com.osbin.butaca

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.Genre
import com.osbin.butaca.data.availableFor
import com.osbin.butaca.data.matching
import org.junit.Assert.assertEquals
import org.junit.Test

class GenreFilterTest {
    private val nuevos = ButacaApi.json.decodeFromString<List<Genre>>(
        """[{"id":2,"name":"Terror","slug":"terror","count":5,"types":{"pelicula":5}},
            {"id":1,"name":"Acción","slug":"accion","count":9,"types":{"pelicula":7,"serie":2}},
            {"id":3,"name":"Épico","slug":"epico","count":1,"types":{"anime":1}}]""",
    )

    @Test fun filtraPorTipoYOrdena() {
        assertEquals(listOf("Acción", "Épico", "Terror"), nuevos.availableFor("").map { it.name })
        assertEquals(listOf("accion"), nuevos.availableFor("serie").map { it.slug })
        assertEquals(2, nuevos.first { it.slug == "accion" }.countFor("serie"))
    }

    @Test fun temaAnteriorSinTiposMuestraTodos() {
        val viejos = ButacaApi.json.decodeFromString<List<Genre>>("""[{"id":1,"name":"Drama","slug":"drama","count":3}]""")
        assertEquals(1, viejos.availableFor("anime").size)
        assertEquals(3, viejos[0].countFor("anime"))
    }

    @Test fun buscaSinTildes() {
        assertEquals(listOf("accion"), nuevos.matching(" ACCION").map { it.slug })
        assertEquals(3, nuevos.matching("").size)
    }
}
