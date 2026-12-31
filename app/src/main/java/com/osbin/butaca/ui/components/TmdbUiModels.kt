package com.osbin.butaca.ui.components

import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbMovie
import com.osbin.butaca.data.tmdb.TmdbMultiSearchResult
import com.osbin.butaca.data.tmdb.TmdbTvShow

/**
 * Referencia tipada de un contenido TMDB para navegación segura entre pantallas
 * sin confundir tmdbId con IDs internos de WordPress.
 */
data class TmdbContentRef(
    val tmdbId: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Double = 0.0,
    val overview: String = "",
)

/**
 * Modelo de presentación unificado para tarjetas de TMDB en Home, Explorar y Buscar.
 */
data class TmdbCatalogCard(
    val tmdbId: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val year: Int?,
    val rating: Double,
    val overview: String,
    val badgeLabel: String,
    val originalTitle: String = "",
) {
    val stableKey: String get() = "${mediaType.name}_$tmdbId"

    fun toRef(): TmdbContentRef = TmdbContentRef(
        tmdbId = tmdbId,
        mediaType = mediaType,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        year = year,
        rating = rating,
        overview = overview,
    )
}

enum class TmdbHomeSectionType(
    val key: String,
    val title: String,
    val mediaType: String,
    val orderby: String,
) {
    TRENDING_ALL("trending_all", "Tendencias", "all", "trending"),
    POPULAR_MOVIES("popular_movies", "Películas populares", "movie", "popularity.desc"),
    POPULAR_TV("popular_tv", "Series populares", "tv", "popularity.desc"),
    TOP_RATED_MOVIES("top_rated_movies", "Películas mejor valoradas", "movie", "vote_average.desc"),
    UPCOMING_MOVIES("upcoming_movies", "Películas más recientes", "movie", "release_date.desc"),
    ON_THE_AIR_TV("on_the_air_tv", "Series en emisión", "tv", "on_the_air"),
    ;

    companion object {
        fun fromKey(key: String?): TmdbHomeSectionType? =
            entries.firstOrNull { it.key == key }
    }
}

data class TmdbHomeSection(
    val sectionType: TmdbHomeSectionType,
    val title: String,
    val items: List<TmdbCatalogCard>,
)

data class TmdbHomeFeed(
    val hero: List<TmdbCatalogCard>,
    val sections: List<TmdbHomeSection>,
)

fun TmdbMovie.toCatalogCard(): TmdbCatalogCard = TmdbCatalogCard(
    tmdbId = tmdbId,
    mediaType = TmdbMediaType.MOVIE,
    title = title,
    posterUrl = posterUrl,
    backdropUrl = backdropUrl,
    year = year,
    rating = rating,
    overview = overview,
    badgeLabel = "Película",
    originalTitle = originalTitle,
)

fun TmdbTvShow.toCatalogCard(): TmdbCatalogCard = TmdbCatalogCard(
    tmdbId = tmdbId,
    mediaType = TmdbMediaType.TV,
    title = title,
    posterUrl = posterUrl,
    backdropUrl = backdropUrl,
    year = year,
    rating = rating,
    overview = overview,
    badgeLabel = "Serie",
    originalTitle = originalTitle,
)

fun TmdbMultiSearchResult.toCatalogCard(): TmdbCatalogCard = TmdbCatalogCard(
    tmdbId = tmdbId,
    mediaType = mediaType,
    title = title,
    posterUrl = imageUrl,
    backdropUrl = backdropUrl,
    year = year,
    rating = rating,
    overview = overview,
    badgeLabel = when (mediaType) {
        TmdbMediaType.MOVIE -> "Película"
        TmdbMediaType.TV -> "Serie"
        TmdbMediaType.PERSON -> "Persona"
        TmdbMediaType.UNKNOWN -> ""
    },
)
