package com.osbin.butaca.data.tmdb

object TmdbMappers {

    private fun extractYear(date: String?): Int? =
        date?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1888..2100 }

    fun TmdbGenreDto.toDomain(): TmdbGenre = TmdbGenre(
        id = id,
        name = name.trim(),
    )

    fun TmdbMovieSummaryDto.toDomain(): TmdbMovie = TmdbMovie(
        tmdbId = id,
        title = title?.takeIf { it.isNotBlank() } ?: originalTitle.orEmpty(),
        originalTitle = originalTitle.orEmpty(),
        overview = overview.orEmpty(),
        posterUrl = TmdbImageHelper.posterUrl(posterPath),
        backdropUrl = TmdbImageHelper.backdropUrl(backdropPath),
        releaseDate = releaseDate.orEmpty(),
        year = extractYear(releaseDate),
        rating = voteAverage,
        genreIds = genreIds,
    )

    fun TmdbTvSummaryDto.toDomain(): TmdbTvShow = TmdbTvShow(
        tmdbId = id,
        title = name?.takeIf { it.isNotBlank() } ?: originalName.orEmpty(),
        originalTitle = originalName.orEmpty(),
        overview = overview.orEmpty(),
        posterUrl = TmdbImageHelper.posterUrl(posterPath),
        backdropUrl = TmdbImageHelper.backdropUrl(backdropPath),
        firstAirDate = firstAirDate.orEmpty(),
        year = extractYear(firstAirDate),
        rating = voteAverage,
        genreIds = genreIds,
    )

    fun TmdbMultiSearchItemDto.toDomain(): TmdbMultiSearchResult {
        val mType = when (mediaType?.lowercase()) {
            "movie" -> TmdbMediaType.MOVIE
            "tv" -> TmdbMediaType.TV
            "person" -> TmdbMediaType.PERSON
            else -> TmdbMediaType.UNKNOWN
        }
        val date = releaseDate?.takeIf { it.isNotBlank() } ?: firstAirDate.orEmpty()
        val img = when (mType) {
            TmdbMediaType.PERSON -> TmdbImageHelper.profileUrl(profilePath)
            else -> TmdbImageHelper.posterUrl(posterPath)
        }
        return TmdbMultiSearchResult(
            tmdbId = id,
            mediaType = mType,
            title = title?.takeIf { it.isNotBlank() } ?: name.orEmpty(),
            overview = overview.orEmpty(),
            imageUrl = img,
            backdropUrl = TmdbImageHelper.backdropUrl(backdropPath),
            releaseDate = date,
            year = extractYear(date),
            rating = voteAverage,
        )
    }

    fun TmdbMovieDetailsDto.toDomain(): TmdbMovieDetails = TmdbMovieDetails(
        tmdbId = id,
        title = title?.takeIf { it.isNotBlank() } ?: originalTitle.orEmpty(),
        originalTitle = originalTitle.orEmpty(),
        overview = overview.orEmpty(),
        posterUrl = TmdbImageHelper.posterUrl(posterPath),
        backdropUrl = TmdbImageHelper.backdropUrl(backdropPath),
        releaseDate = releaseDate.orEmpty(),
        year = extractYear(releaseDate),
        runtimeMinutes = runtime?.takeIf { it > 0 },
        rating = voteAverage,
        status = status.orEmpty(),
        tagline = tagline.orEmpty(),
        genres = genres.map { it.toDomain() },
        originalLanguage = originalLanguage.orEmpty(),
        productionCountries = productionCountries.mapNotNull { it.name.trim().takeIf { n -> n.isNotBlank() } },
        productionCompanies = productionCompanies.mapNotNull { it.name.trim().takeIf { n -> n.isNotBlank() } },
    )

    fun TmdbSeasonSummaryDto.toDomain(): TmdbSeason = TmdbSeason(
        tmdbId = id,
        seasonNumber = seasonNumber,
        name = name?.takeIf { it.isNotBlank() } ?: "Temporada $seasonNumber",
        overview = overview.orEmpty(),
        posterUrl = TmdbImageHelper.seasonPosterUrl(posterPath),
        airDate = airDate.orEmpty(),
        episodeCount = episodeCount,
    )

    fun TmdbEpisodeDto.toDomain(): TmdbEpisode = TmdbEpisode(
        tmdbId = id,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        name = name?.takeIf { it.isNotBlank() } ?: "Episodio $episodeNumber",
        overview = overview.orEmpty(),
        stillUrl = TmdbImageHelper.stillUrl(stillPath),
        airDate = airDate.orEmpty(),
        runtimeMinutes = runtime?.takeIf { it > 0 },
        rating = voteAverage,
    )

    fun TmdbSeasonDetailsDto.toDomain(): TmdbSeason = TmdbSeason(
        tmdbId = id,
        seasonNumber = seasonNumber,
        name = name?.takeIf { it.isNotBlank() } ?: "Temporada $seasonNumber",
        overview = overview.orEmpty(),
        posterUrl = TmdbImageHelper.seasonPosterUrl(posterPath),
        airDate = airDate.orEmpty(),
        episodeCount = episodes.size,
        episodes = episodes.map { it.toDomain() },
    )

    fun TmdbTvDetailsDto.toDomain(): TmdbTvDetails = TmdbTvDetails(
        tmdbId = id,
        title = name?.takeIf { it.isNotBlank() } ?: originalName.orEmpty(),
        originalTitle = originalName.orEmpty(),
        overview = overview.orEmpty(),
        posterUrl = TmdbImageHelper.posterUrl(posterPath),
        backdropUrl = TmdbImageHelper.backdropUrl(backdropPath),
        firstAirDate = firstAirDate.orEmpty(),
        year = extractYear(firstAirDate),
        episodeRuntimeMinutes = episodeRunTime.firstOrNull { it > 0 },
        numberOfSeasons = numberOfSeasons,
        numberOfEpisodes = numberOfEpisodes,
        rating = voteAverage,
        status = status.orEmpty(),
        genres = genres.map { it.toDomain() },
        creators = createdBy.map { it.toDomain() },
        seasons = seasons.map { it.toDomain() },
        originalLanguage = originalLanguage.orEmpty(),
        productionCountries = productionCountries.mapNotNull { it.name.trim().takeIf { n -> n.isNotBlank() } },
        productionCompanies = productionCompanies.mapNotNull { it.name.trim().takeIf { n -> n.isNotBlank() } },
    )

    fun TmdbCastMemberDto.toDomain(): TmdbCastMember = TmdbCastMember(
        id = id,
        name = name.trim(),
        character = character.orEmpty(),
        profileUrl = TmdbImageHelper.profileUrl(profilePath),
    )

    fun TmdbCrewMemberDto.toDomain(): TmdbCrewMember = TmdbCrewMember(
        id = id,
        name = name.trim(),
        job = job.orEmpty(),
        department = department.orEmpty(),
        profileUrl = TmdbImageHelper.profileUrl(profilePath),
    )

    fun TmdbCreditsDto.toDomain(): TmdbCredits = TmdbCredits(
        tmdbId = id,
        cast = cast.sortedBy { it.order }.map { it.toDomain() },
        crew = crew.map { it.toDomain() },
    )

    fun TmdbImagesDto.toDomain(): TmdbImages = TmdbImages(
        tmdbId = id,
        posters = posters.mapNotNull { TmdbImageHelper.posterUrl(it.filePath) }.distinct(),
        backdrops = backdrops.mapNotNull { TmdbImageHelper.backdropUrl(it.filePath) }.distinct(),
        stills = stills.mapNotNull { TmdbImageHelper.stillUrl(it.filePath) }.distinct(),
    )

    inline fun <DTO, DOM> TmdbPagedResponseDto<DTO>.toDomainPage(
        crossinline mapper: (DTO) -> DOM,
        crossinline idSelector: (DOM) -> Int,
    ): TmdbPagedResult<DOM> {
        val mapped = results.map(mapper).distinctBy(idSelector)
        return TmdbPagedResult(
            page = page.coerceAtLeast(1),
            totalPages = totalPages.coerceAtLeast(1),
            totalResults = totalResults.coerceAtLeast(mapped.size),
            items = mapped,
        )
    }

    fun <T> mergePages(
        current: List<T>,
        incoming: TmdbPagedResult<T>,
        idSelector: (T) -> Int,
    ): List<T> = (current + incoming.items).distinctBy(idSelector)
}
