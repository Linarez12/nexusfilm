package com.osbin.butaca

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ItemDetail
import com.osbin.butaca.data.PagedResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** El JSON de prueba lo genera el propio tema (inc/helpers.php) */
class ModelsTest {
    private val detailJson = """{"id":7,"type":"serie","title":"Mi Serie & Co","poster":"https://s.com/wp-content/themes/butaca/assets/img/no-poster.svg","backdrop":"https://s.com/wp-content/themes/butaca/assets/img/no-poster.svg","year":2024,"rating":8.7,"quality":"HD","genres":["Acción"],"link":"https://s.com/series/mi-serie","synopsis":"Una sinopsis.","duration":"","status":"","director":"","cast":["Ana","Luis"],"genres_full":[{"id":3,"name":"Acción","slug":"accion"}],"trailer":"dQw4w9WgXcQ","video":"","video_type":"","seasons":[{"number":1,"title":"","episodes":[{"number":1,"title":"Piloto","video":"https://x.com/a.m3u8","video_type":"direct","duration":"24 min","thumb":""},{"number":2,"title":"","video":"","video_type":"","duration":"","thumb":""}]}],"related":[]}"""

    @Test fun decodesDetail() {
        val d = ButacaApi.json.decodeFromString(ItemDetail.serializer(), detailJson)
        assertEquals("Mi Serie & Co", d.title)
        assertEquals(8.7, d.rating, 0.001)
        assertEquals(listOf("Ana", "Luis"), d.cast)
        assertEquals("direct", d.seasons[0].episodes[0].videoType)
        val p = d.firstPlayable()
        assertNotNull(p)
        assertEquals("https://x.com/a.m3u8", p!!.url)
    }

    @Test fun decodesPagedWithMissingFields() {
        val r = ButacaApi.json.decodeFromString(PagedResponse.serializer(), """{"items":[{"id":1,"title":"X","year":null}],"total_pages":3}""")
        assertEquals(3, r.totalPages)
        assertEquals(0, r.items[0].year)
    }
}
