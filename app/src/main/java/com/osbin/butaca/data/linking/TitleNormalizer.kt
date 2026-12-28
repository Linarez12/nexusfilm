package com.osbin.butaca.data.linking

import java.text.Normalizer
import java.util.Locale

/**
 * Normalizador de títulos para comparación segura entre TMDB y WordPress.
 * Conserva palabras clave y números (secuelas/años en el título) y elimina
 * diferencias superficiales de mayúsculas, acentos, puntuación y espacios.
 */
object TitleNormalizer {

    private val COMBINING_MARKS = Regex("\\p{M}+")
    private val NON_ALNUM_SPACE = Regex("[^a-z0-9\\s]")
    private val MULTI_SPACE = Regex("\\s+")

    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val withoutAccents = COMBINING_MARKS.replace(decomposed, "")
        return withoutAccents
            .lowercase(Locale.ROOT)
            .replace('&', ' ')
            .replace(NON_ALNUM_SPACE, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
    }
}
