package com.osbin.butaca.data.tmdb

import com.osbin.butaca.data.ButacaApi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface TmdbApi {

    // ==================== Películas ====================

    @GET("movie/popular")
    suspend fun popularMovies(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("trending/movie/{time_window}")
    suspend fun trendingMovies(
        @Path("time_window") timeWindow: String = "week",
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("movie/top_rated")
    suspend fun topRatedMovies(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("movie/upcoming")
    suspend fun upcomingMovies(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("movie/now_playing")
    suspend fun nowPlayingMovies(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("discover/movie")
    suspend fun discoverMovies(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
        @Query("with_genres") withGenres: String? = null,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("primary_release_year") year: Int? = null,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("search/movie")
    suspend fun searchMovies(
        @Query("query") query: String,
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
        @Query("include_adult") includeAdult: Boolean = false,
        @Query("primary_release_year") year: Int? = null,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("movie/{movie_id}")
    suspend fun movieDetails(
        @Path("movie_id") movieId: Int,
        @Query("language") language: String = "es-MX",
    ): TmdbMovieDetailsDto

    @GET("movie/{movie_id}/credits")
    suspend fun movieCredits(
        @Path("movie_id") movieId: Int,
        @Query("language") language: String = "es-MX",
    ): TmdbCreditsDto

    @GET("movie/{movie_id}/recommendations")
    suspend fun movieRecommendations(
        @Path("movie_id") movieId: Int,
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbMovieSummaryDto>

    @GET("movie/{movie_id}/images")
    suspend fun movieImages(
        @Path("movie_id") movieId: Int,
        @Query("include_image_language") includeImageLanguage: String = "es,en,null",
    ): TmdbImagesDto

    @GET("genre/movie/list")
    suspend fun movieGenres(
        @Query("language") language: String = "es-MX",
    ): TmdbGenresResponseDto

    // ==================== Series ====================

    @GET("tv/popular")
    suspend fun popularTv(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("trending/tv/{time_window}")
    suspend fun trendingTv(
        @Path("time_window") timeWindow: String = "week",
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("tv/top_rated")
    suspend fun topRatedTv(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("tv/on_the_air")
    suspend fun onTheAirTv(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("tv/airing_today")
    suspend fun airingTodayTv(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("discover/tv")
    suspend fun discoverTv(
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
        @Query("with_genres") withGenres: String? = null,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("first_air_date_year") year: Int? = null,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("search/tv")
    suspend fun searchTv(
        @Query("query") query: String,
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
        @Query("include_adult") includeAdult: Boolean = false,
        @Query("first_air_date_year") year: Int? = null,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("tv/{series_id}")
    suspend fun tvDetails(
        @Path("series_id") seriesId: Int,
        @Query("language") language: String = "es-MX",
    ): TmdbTvDetailsDto

    @GET("tv/{series_id}/credits")
    suspend fun tvCredits(
        @Path("series_id") seriesId: Int,
        @Query("language") language: String = "es-MX",
    ): TmdbCreditsDto

    @GET("tv/{series_id}/recommendations")
    suspend fun tvRecommendations(
        @Path("series_id") seriesId: Int,
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
    ): TmdbPagedResponseDto<TmdbTvSummaryDto>

    @GET("tv/{series_id}/images")
    suspend fun tvImages(
        @Path("series_id") seriesId: Int,
        @Query("include_image_language") includeImageLanguage: String = "es,en,null",
    ): TmdbImagesDto

    @GET("genre/tv/list")
    suspend fun tvGenres(
        @Query("language") language: String = "es-MX",
    ): TmdbGenresResponseDto

    // ==================== Temporadas y episodios ====================

    @GET("tv/{series_id}/season/{season_number}")
    suspend fun seasonDetails(
        @Path("series_id") seriesId: Int,
        @Path("season_number") seasonNumber: Int,
        @Query("language") language: String = "es-MX",
    ): TmdbSeasonDetailsDto

    @GET("tv/{series_id}/season/{season_number}/episode/{episode_number}")
    suspend fun episodeDetails(
        @Path("series_id") seriesId: Int,
        @Path("season_number") seasonNumber: Int,
        @Path("episode_number") episodeNumber: Int,
        @Query("language") language: String = "es-MX",
    ): TmdbEpisodeDto

    @GET("tv/{series_id}/season/{season_number}/episode/{episode_number}/credits")
    suspend fun episodeCredits(
        @Path("series_id") seriesId: Int,
        @Path("season_number") seasonNumber: Int,
        @Path("episode_number") episodeNumber: Int,
        @Query("language") language: String = "es-MX",
    ): TmdbCreditsDto

    // ==================== Búsqueda multiformato ====================

    @GET("search/multi")
    suspend fun searchMulti(
        @Query("query") query: String,
        @Query("language") language: String = "es-MX",
        @Query("page") page: Int = 1,
        @Query("include_adult") includeAdult: Boolean = false,
    ): TmdbPagedResponseDto<TmdbMultiSearchItemDto>

    companion object {
        fun create(
            config: TmdbConfig = TmdbConfig.fromBuildConfig(),
            baseClient: OkHttpClient? = null,
        ): TmdbApi {
            val client = (baseClient?.newBuilder() ?: OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS))
                .addInterceptor { chain ->
                    val orig = chain.request()
                    val builder = orig.newBuilder().header("Accept", "application/json")
                    if (config.mode == TmdbConnectionMode.DIRECT) {
                        if (config.readAccessToken.isNotBlank()) {
                            builder.header("Authorization", "Bearer ${config.readAccessToken}")
                        } else if (config.apiKey.isNotBlank() && orig.url.queryParameter("api_key") == null) {
                            val newUrl = orig.url.newBuilder()
                                .addQueryParameter("api_key", config.apiKey)
                                .build()
                            builder.url(newUrl)
                        }
                    }
                    chain.proceed(builder.build())
                }
                .build()

            return Retrofit.Builder()
                .baseUrl(config.baseUrl.trimEnd('/') + "/")
                .client(client)
                .addConverterFactory(ButacaApi.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(TmdbApi::class.java)
        }
    }
}
