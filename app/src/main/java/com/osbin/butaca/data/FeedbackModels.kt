package com.osbin.butaca.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MovieRequestPayload(
    @SerialName("tmdb_id") val tmdbId: Int,
    @SerialName("media_type") val mediaType: String,
    val title: String,
    @SerialName("release_year") val releaseYear: Int = 0,
    @SerialName("poster_url") val posterUrl: String = "",
    val note: String = "",
)

@Serializable
data class ReportPayload(
    @SerialName("tmdb_id") val tmdbId: Int = 0,
    @SerialName("media_type") val mediaType: String = "movie",
    val title: String,
    val reason: String,
    val details: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    @SerialName("server_name") val serverName: String = "",
    @SerialName("provider_id") val providerId: String = "",
)

@Serializable
data class FeedbackApiResponse(
    val ok: Boolean = false,
    val id: Int = 0,
    @SerialName("already_requested") val alreadyRequested: Boolean = false,
    val message: String = "",
)
