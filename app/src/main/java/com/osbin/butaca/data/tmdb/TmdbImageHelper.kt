package com.osbin.butaca.data.tmdb

/**
 * Construye URLs oficiales de imágenes de TMDB según tamaños válidos de la API v3,
 * evitando duplicar prefijos cuando el valor ya es una URL completa.
 */
object TmdbImageHelper {
    private const val IMAGE_BASE = "https://image.tmdb.org/t/p/"

    enum class PosterSize(val token: String) {
        W185("w185"),
        W342("w342"),
        W500("w500"),
        W780("w780"),
        ORIGINAL("original"),
    }

    enum class BackdropSize(val token: String) {
        W300("w300"),
        W780("w780"),
        W1280("w1280"),
        ORIGINAL("original"),
    }

    enum class ProfileSize(val token: String) {
        W185("w185"),
        H632("h632"),
        ORIGINAL("original"),
    }

    enum class StillSize(val token: String) {
        W185("w185"),
        W300("w300"),
        ORIGINAL("original"),
    }

    fun posterUrl(path: String?, size: PosterSize = PosterSize.W500): String? =
        build(path, size.token)

    fun backdropUrl(path: String?, size: BackdropSize = BackdropSize.W780): String? =
        build(path, size.token)

    fun profileUrl(path: String?, size: ProfileSize = ProfileSize.W185): String? =
        build(path, size.token)

    fun seasonPosterUrl(path: String?, size: PosterSize = PosterSize.W500): String? =
        build(path, size.token)

    fun stillUrl(path: String?, size: StillSize = StillSize.W300): String? =
        build(path, size.token)

    private fun build(rawPath: String?, sizeToken: String): String? {
        val clean = rawPath?.trim()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        if (clean.startsWith("https://", ignoreCase = true) || clean.startsWith("http://", ignoreCase = true)) {
            return clean
        }
        val normalized = if (clean.startsWith("/")) clean else "/$clean"
        return "$IMAGE_BASE$sizeToken$normalized"
    }
}
