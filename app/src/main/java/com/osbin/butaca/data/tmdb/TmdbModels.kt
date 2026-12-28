package com.osbin.butaca.data.tmdb

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ==================== DTOs crudos de TMDB API v3 ====================

@Serializable
data class TmdbGenreDto(
    val id: Int = 0,
    val name: String = "",
)

@Serializable
data class TmdbGenresResponseDto(
    val genres: List<TmdbGenreDto> = emptyList(),
)

@Serializable
data class TmdbPagedResponseDto<T>(
    val page: Int = 1,
    val results: List<T> = emptyList(),
    @SerialName("total_pages") val totalPages: Int = 1,
    @SerialName("total_results") val totalResults: Int = 0,
)

@Serializable
data class TmdbMovieSummaryDto(
    val id: Int = 0,
    val title: String? = null,
    @SerialName("original_title") val originalTitle: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    @SerialName("genre_ids") val genreIds: List<Int> = emptyList(),
    val popularity: Double = 0.0,
)

@Serializable
data class TmdbTvSummaryDto(
    val id: Int = 0,
    val name: String? = null,
    @SerialName("original_name") val originalName: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    @SerialName("genre_ids") val genreIds: List<Int> = emptyList(),
    val popularity: Double = 0.0,
)

@Serializable
data class TmdbMultiSearchItemDto(
    val id: Int = 0,
    @SerialName("media_type") val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    @SerialName("known_for_department") val knownForDepartment: String? = null,
)

@Serializable
data class TmdbCastMemberDto(
    val id: Int = 0,
    val name: String = "",
    val character: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
    val order: Int = 0,
)

@Serializable
data class TmdbCrewMemberDto(
    val id: Int = 0,
    val name: String = "",
    val job: String? = null,
    val department: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
)

@Serializable
data class TmdbCreditsDto(
    val id: Int = 0,
    val cast: List<TmdbCastMemberDto> = emptyList(),
    val crew: List<TmdbCrewMemberDto> = emptyList(),
)

@Serializable
data class TmdbImageAssetDto(
    @SerialName("file_path") val filePath: String = "",
    val width: Int = 0,
    val height: Int = 0,
    @SerialName("iso_639_1") val iso6391: String? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
)

@Serializable
data class TmdbImagesDto(
    val id: Int = 0,
    val backdrops: List<TmdbImageAssetDto> = emptyList(),
    val posters: List<TmdbImageAssetDto> = emptyList(),
    val stills: List<TmdbImageAssetDto> = emptyList(),
)

@Serializable
data class TmdbSeasonSummaryDto(
    val id: Int = 0,
    @SerialName("season_number") val seasonNumber: Int = 0,
    val name: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    @SerialName("episode_count") val episodeCount: Int = 0,
)

@Serializable
data class TmdbEpisodeDto(
    val id: Int = 0,
    @SerialName("episode_number") val episodeNumber: Int = 0,
    @SerialName("season_number") val seasonNumber: Int = 0,
    val name: String? = null,
    val overview: String? = null,
    @SerialName("still_path") val stillPath: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    val runtime: Int? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
)

@Serializable
data class TmdbSeasonDetailsDto(
    val id: Int = 0,
    @SerialName("season_number") val seasonNumber: Int = 0,
    val name: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    val episodes: List<TmdbEpisodeDto> = emptyList(),
)

@Serializable
data class TmdbCompanyDto(
    val id: Int = 0,
    val name: String = "",
)

@Serializable
data class TmdbCountryDto(
    @SerialName("iso_3166_1") val code: String = "",
    val name: String = "",
)

@Serializable
data class TmdbMovieDetailsDto(
    val id: Int = 0,
    val title: String? = null,
    @SerialName("original_title") val originalTitle: String? = null,
    @SerialName("original_language") val originalLanguage: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    val runtime: Int? = null,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    val status: String? = null,
    val tagline: String? = null,
    val genres: List<TmdbGenreDto> = emptyList(),
    @SerialName("production_countries") val productionCountries: List<TmdbCountryDto> = emptyList(),
    @SerialName("production_companies") val productionCompanies: List<TmdbCompanyDto> = emptyList(),
)

@Serializable
data class TmdbTvDetailsDto(
    val id: Int = 0,
    val name: String? = null,
    @SerialName("original_name") val originalName: String? = null,
    @SerialName("original_language") val originalLanguage: String? = null,
    val overview: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("last_air_date") val lastAirDate: String? = null,
    @SerialName("episode_run_time") val episodeRunTime: List<Int> = emptyList(),
    @SerialName("number_of_seasons") val numberOfSeasons: Int = 0,
    @SerialName("number_of_episodes") val numberOfEpisodes: Int = 0,
    @SerialName("vote_average") val voteAverage: Double = 0.0,
    val status: String? = null,
    val genres: List<TmdbGenreDto> = emptyList(),
    @SerialName("created_by") val createdBy: List<TmdbCrewMemberDto> = emptyList(),
    val seasons: List<TmdbSeasonSummaryDto> = emptyList(),
    @SerialName("production_countries") val productionCountries: List<TmdbCountryDto> = emptyList(),
    @SerialName("production_companies") val productionCompanies: List<TmdbCompanyDto> = emptyList(),
)

// ==================== Modelos de dominio TMDB (IDs separados de WP/Proveedores) ====================

enum class TmdbMediaType {
    MOVIE,
    TV,
    PERSON,
    UNKNOWN,
}

data class TmdbGenre(
    val id: Int,
    val name: String,
)

data class TmdbPagedResult<T>(
    val page: Int,
    val totalPages: Int,
    val totalResults: Int,
    val items: List<T>,
) {
    val hasMore: Boolean get() = page < totalPages
}

data class TmdbMovie(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseDate: String,
    val year: Int?,
    val rating: Double,
    val genreIds: List<Int>,
)

data class TmdbTvShow(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val firstAirDate: String,
    val year: Int?,
    val rating: Double,
    val genreIds: List<Int>,
)

data class TmdbMultiSearchResult(
    val tmdbId: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val overview: String,
    val imageUrl: String?,
    val backdropUrl: String?,
    val releaseDate: String,
    val year: Int?,
    val rating: Double,
)

data class TmdbCastMember(
    val id: Int,
    val name: String,
    val character: String,
    val profileUrl: String?,
)

data class TmdbCrewMember(
    val id: Int,
    val name: String,
    val job: String,
    val department: String,
    val profileUrl: String?,
)

data class TmdbCredits(
    val tmdbId: Int,
    val cast: List<TmdbCastMember>,
    val crew: List<TmdbCrewMember>,
) {
    val directors: List<TmdbCrewMember>
        get() = crew.filter { it.job.equals("Director", ignoreCase = true) }
}

data class TmdbImages(
    val tmdbId: Int,
    val posters: List<String>,
    val backdrops: List<String>,
    val stills: List<String>,
)

data class TmdbSeason(
    val tmdbId: Int,
    val seasonNumber: Int,
    val name: String,
    val overview: String,
    val posterUrl: String?,
    val airDate: String,
    val episodeCount: Int,
    val episodes: List<TmdbEpisode> = emptyList(),
)

data class TmdbEpisode(
    val tmdbId: Int,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val name: String,
    val overview: String,
    val stillUrl: String?,
    val airDate: String,
    val runtimeMinutes: Int?,
    val rating: Double,
)

data class TmdbMovieDetails(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseDate: String,
    val year: Int?,
    val runtimeMinutes: Int?,
    val rating: Double,
    val status: String,
    val tagline: String,
    val genres: List<TmdbGenre>,
    val originalLanguage: String = "",
    val productionCountries: List<String> = emptyList(),
    val productionCompanies: List<String> = emptyList(),
)

data class TmdbTvDetails(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val firstAirDate: String,
    val year: Int?,
    val episodeRuntimeMinutes: Int?,
    val numberOfSeasons: Int,
    val numberOfEpisodes: Int,
    val rating: Double,
    val status: String,
    val genres: List<TmdbGenre>,
    val creators: List<TmdbCrewMember>,
    val seasons: List<TmdbSeason>,
    val originalLanguage: String = "",
    val productionCountries: List<String> = emptyList(),
    val productionCompanies: List<String> = emptyList(),
)
