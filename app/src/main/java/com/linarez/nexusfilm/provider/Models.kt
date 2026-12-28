package com.linarez.nexusfilm.provider

data class MediaItem @JvmOverloads constructor(
    val title: String,
    val posterUrl: String,
    val url: String,
    val isSeries: Boolean = false,
    val tmdbId: String? = null,
) {
    var animeType: String? = null
    var animeStatus: String? = null
}

data class MediaDetails @JvmOverloads constructor(
    val title: String,
    val description: String,
    val posterUrl: String,
    val bannerUrl: String? = null,
    val releaseDate: String? = null,
    val episodes: List<Episode> = emptyList(),
    val isSeries: Boolean = false,
) {
    var tmdbId: String? = null
    var internalId: String? = null
    var slug: String? = null
    var rating: Double? = null
    var status: String? = null
}

data class Episode @JvmOverloads constructor(
    val name: String,
    val url: String,
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    val image: String? = null,
)

data class VideoSource @JvmOverloads constructor(
    val url: String,
    val name: String,
    val quality: String = "Auto",
    val headers: Map<String, String> = emptyMap(),
)
