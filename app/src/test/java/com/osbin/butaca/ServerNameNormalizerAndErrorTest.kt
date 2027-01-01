package com.osbin.butaca

import androidx.media3.common.PlaybackException
import com.osbin.butaca.data.sources.MediaFormat
import com.osbin.butaca.data.sources.NormalizedSource
import com.osbin.butaca.data.sources.ServerNameNormalizer
import com.osbin.butaca.data.sources.UserErrorMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ServerNameNormalizerAndErrorTest {

    private fun src(
        id: String,
        server: String,
        url: String,
        lang: String = "",
        quality: String = "",
        providerId: String = "wordpress",
        providerName: String = "WordPress (Principal)",
        format: MediaFormat = MediaFormat.EMBED,
    ) = NormalizedSource(
        id = id,
        providerId = providerId,
        providerName = providerName,
        contentId = "10",
        sourceId = id,
        serverName = server,
        language = lang,
        quality = quality,
        url = url,
        mediaFormat = format,
    )

    @Test fun normalizesKnownAndGenericServerNamesWithoutModifyingUrlsOrIds() {
        val voe = src("id_1", "VOE TBR", "https://voe.sx/e/abc", lang = "lat", quality = "HD")
        val sw = src("id_2", "streamwish_vip", "https://streamwish.to/e/xyz", providerId = "gnula", providerName = "Proveedor 1")
        val dood = src("id_3", "doodstream", "https://my3cloud.com/e/123", lang = "subtitulado", providerId = "cuevana3", providerName = "Proveedor 2")
        val direct = src("id_4", "Principal", "https://cdn.example.com/movie.m3u8", format = MediaFormat.HLS)
        val unknown = src("id_5", "iframe", "https://unknown.example/e/99", providerId = "playhubmax", providerName = "Proveedor 3")

        val labels = ServerNameNormalizer.formatChipLabels(listOf(voe, sw, dood, direct, unknown))

        assertEquals("VOE · Latino · HD · Principal", labels[0])
        assertEquals("StreamWish · Prov. 1", labels[1])
        assertEquals("DoodStream · Subtitulado · Prov. 2", labels[2])
        assertEquals("Directo HLS · Principal", labels[3])
        assertEquals("Servidor 5 · Prov. 3", labels[4])

        // Conserva intactos URL e identificadores originales
        assertEquals("https://voe.sx/e/abc", voe.url)
        assertEquals("id_1", voe.id)
        assertEquals("wordpress", voe.providerId)
    }

    @Test fun disambiguatesDuplicateNormalizedLabels() {
        val a = src("1", "VOE TBR", "https://voe.sx/e/1", lang = "Latino")
        val b = src("2", "VOE VIP", "https://voe.sx/e/2", lang = "Latino")
        val labels = ServerNameNormalizer.formatChipLabels(listOf(a, b))

        assertEquals("VOE · Latino · Principal", labels[0])
        assertEquals("VOE · Latino · Principal #2", labels[1])
    }

    @Test fun translatesTechnicalErrorsToFriendlySpanishMessages() {
        assertEquals(
            "No se pudo conectar con el servidor. Revisá tu conexión.",
            UserErrorMapper.fromResolutionReason("Unable to resolve host", UnknownHostException("host")),
        )
        assertEquals(
            "El servidor tardó demasiado en responder. Intentá nuevamente.",
            UserErrorMapper.fromResolutionReason("timeout", SocketTimeoutException("read timed out")),
        )
        assertEquals(
            "Este servidor no está disponible en este momento.",
            UserErrorMapper.fromResolutionReason("Regla x: HTTP 404"),
        )
        assertEquals(
            "Este enlace ha caducado. Probá con otro servidor.",
            UserErrorMapper.fromResolutionReason("El enlace temporal ha expirado"),
        )
        assertEquals(
            "Este servidor necesita una verificación antes de reproducir.",
            UserErrorMapper.fromResolutionReason("Requiere verificación humana (CAPTCHA / antibot)"),
        )
        assertEquals(
            "No se pudo reproducir el video. Probá con otra fuente.",
            UserErrorMapper.fromPlaybackErrorCode(
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                "ERROR_CODE_DECODING_FAILED",
                "decoder failed",
            ),
        )
        val generic = UserErrorMapper.fromPlaybackErrorCode(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            "ERROR_CODE_IO_BAD_HTTP_STATUS",
            "HTTP 403",
        )
        assertEquals("Este servidor no está disponible en este momento.", generic)
        assertFalse(generic.contains("ERROR_CODE"))
        assertTrue(generic.isNotBlank())
    }

    @Test fun preservesOptionNamesForUnknownServersWhileKeepingKnownServers() {
        val opt0 = src("o0", "Opción 0", "https://ahetxy.org/e/0ntppph6c5qx", lang = "lat")
        val opt1 = src("o1", "Opcion 1", "https://ahetxy.org/e/abc123", lang = "sub")
        val optVoe = src("o2", "Opción 2", "https://voe.sx/e/xyz", lang = "lat")

        val labels = ServerNameNormalizer.formatChipLabels(listOf(opt0, opt1, optVoe))

        assertEquals("Opción 0 · Latino · Principal", labels[0])
        assertEquals("Opción 1 · Subtitulado · Principal", labels[1])
        assertEquals("VOE · Latino · Principal", labels[2])
    }
}
