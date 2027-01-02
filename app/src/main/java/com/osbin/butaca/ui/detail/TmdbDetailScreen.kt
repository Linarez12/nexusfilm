package com.osbin.butaca.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ContinueWatchingMeta
import com.osbin.butaca.data.TmdbMyListEntry
import com.osbin.butaca.data.sources.ServerSelectionRequest
import com.osbin.butaca.data.sources.SourceQuery
import com.osbin.butaca.data.tmdb.TmdbCastMember
import com.osbin.butaca.data.tmdb.TmdbCredits
import com.osbin.butaca.data.tmdb.TmdbEpisode
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbMovieDetails
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.data.tmdb.TmdbSeason
import com.osbin.butaca.data.tmdb.TmdbTvDetails
import com.osbin.butaca.ui.UiState
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.components.ReportContentDialog
import com.osbin.butaca.ui.components.TmdbCatalogCard
import com.osbin.butaca.ui.components.TmdbContentRef
import com.osbin.butaca.ui.components.TmdbSectionRow
import com.osbin.butaca.ui.components.toCatalogCard
import com.osbin.butaca.ui.friendly
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Gold
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TmdbDetailData {
    data class Movie(
        val details: TmdbMovieDetails,
        val credits: TmdbCredits?,
        val recommendations: List<TmdbCatalogCard>,
    ) : TmdbDetailData

    data class Series(
        val details: TmdbTvDetails,
        val credits: TmdbCredits?,
        val recommendations: List<TmdbCatalogCard>,
        val selectedSeasonNumber: Int,
        val seasonsCache: Map<Int, TmdbSeason>,
        val seasonLoading: Boolean = false,
        val seasonError: String? = null,
    ) : TmdbDetailData
}

class TmdbDetailViewModel(
    private val tmdbProvider: () -> TmdbRepository = { ButacaApp.instance.tmdb },
) : ViewModel() {

    private val _state = MutableStateFlow<UiState<TmdbDetailData>>(UiState.Loading)
    val state: StateFlow<UiState<TmdbDetailData>> = _state.asStateFlow()

    private var currentKey: String = ""
    private var loadJob: Job? = null
    private var seasonJob: Job? = null

    fun load(ref: TmdbContentRef, forceRefresh: Boolean = false) {
        val key = "${ref.mediaType.name}_${ref.tmdbId}"
        if (currentKey == key && !forceRefresh && _state.value is UiState.Success) return
        currentKey = key
        loadJob?.cancel()
        seasonJob?.cancel()

        loadJob = viewModelScope.launch {
            _state.value = UiState.Loading
            val repo = tmdbProvider()
            val res = runCatching {
                when (ref.mediaType) {
                    TmdbMediaType.TV -> loadSeries(repo, ref.tmdbId)
                    else -> loadMovie(repo, ref.tmdbId)
                }
            }
            _state.value = res.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.friendly()) },
            )
        }
    }

    private suspend fun loadMovie(repo: TmdbRepository, movieId: Int): TmdbDetailData.Movie = coroutineScope {
        val detailsDef = async { repo.getMovieDetails(movieId) }
        val creditsDef = async { repo.getMovieCredits(movieId) }
        val recsDef = async { repo.getMovieRecommendations(movieId, page = 1) }

        val details = detailsDef.await().getOrThrow()
        val credits = creditsDef.await().getOrNull()
        val recs = recsDef.await().getOrNull()?.items.orEmpty().map { it.toCatalogCard() }
        TmdbDetailData.Movie(details = details, credits = credits, recommendations = recs)
    }

    private suspend fun loadSeries(repo: TmdbRepository, seriesId: Int): TmdbDetailData.Series = coroutineScope {
        val detailsDef = async { repo.getTvDetails(seriesId) }
        val creditsDef = async { repo.getTvCredits(seriesId) }
        val recsDef = async { repo.getTvRecommendations(seriesId, page = 1) }

        val details = detailsDef.await().getOrThrow()
        val credits = creditsDef.await().getOrNull()
        val recs = recsDef.await().getOrNull()?.items.orEmpty().map { it.toCatalogCard() }

        val initialSeasonNum = details.seasons
            .firstOrNull { it.seasonNumber > 0 }?.seasonNumber
            ?: details.seasons.firstOrNull()?.seasonNumber
            ?: 1

        val seasonRes = repo.getSeasonDetails(seriesId, initialSeasonNum)
        val initialCache = seasonRes.getOrNull()?.let { mapOf(initialSeasonNum to it) } ?: emptyMap()

        TmdbDetailData.Series(
            details = details,
            credits = credits,
            recommendations = recs,
            selectedSeasonNumber = initialSeasonNum,
            seasonsCache = initialCache,
            seasonError = seasonRes.exceptionOrNull()?.friendly(),
        )
    }

    fun selectSeason(seasonNumber: Int) {
        val current = (_state.value as? UiState.Success)?.data as? TmdbDetailData.Series ?: return
        if (current.seasonsCache.containsKey(seasonNumber)) {
            _state.value = UiState.Success(
                current.copy(selectedSeasonNumber = seasonNumber, seasonLoading = false, seasonError = null)
            )
            return
        }

        seasonJob?.cancel()
        _state.value = UiState.Success(
            current.copy(selectedSeasonNumber = seasonNumber, seasonLoading = true, seasonError = null)
        )
        seasonJob = viewModelScope.launch {
            val res = tmdbProvider().getSeasonDetails(current.details.tmdbId, seasonNumber)
            _state.update { ui ->
                val latest = (ui as? UiState.Success)?.data as? TmdbDetailData.Series ?: return@update ui
                res.fold(
                    onSuccess = { loaded ->
                        UiState.Success(
                            latest.copy(
                                selectedSeasonNumber = seasonNumber,
                                seasonsCache = latest.seasonsCache + (seasonNumber to loaded),
                                seasonLoading = false,
                                seasonError = null,
                            )
                        )
                    },
                    onFailure = { err ->
                        UiState.Success(
                            latest.copy(
                                selectedSeasonNumber = seasonNumber,
                                seasonLoading = false,
                                seasonError = err.friendly(),
                            )
                        )
                    },
                )
            }
        }
    }

    companion object {
        fun buildMovieSelectionRequest(details: TmdbMovieDetails): ServerSelectionRequest {
            val watchKey = "tmdb:movie:${details.tmdbId}"
            return ServerSelectionRequest(
                title = details.title,
                subtitle = details.year?.toString().orEmpty(),
                contentType = "pelicula",
                watchKey = watchKey,
                query = SourceQuery(
                    title = details.title,
                    tmdbId = details.tmdbId.toString(),
                    isSeries = false,
                    releaseYear = details.year,
                    originalTitle = details.originalTitle.takeIf { it.isNotBlank() },
                ),
                continueMetaTemplate = ContinueWatchingMeta(
                    slug = "tmdb_movie_${details.tmdbId}",
                    sourceKind = "tmdb",
                    title = details.title,
                    poster = details.posterUrl.orEmpty(),
                    type = "pelicula",
                    watchKey = watchKey,
                ),
                posterUrl = details.posterUrl.orEmpty().ifBlank { details.backdropUrl.orEmpty() },
            )
        }

        fun buildEpisodeSelectionRequest(
            details: TmdbTvDetails,
            episode: TmdbEpisode,
        ): ServerSelectionRequest {
            val watchKey = "tmdb:tv:${details.tmdbId}:s${episode.seasonNumber}:e${episode.episodeNumber}"
            return ServerSelectionRequest(
                title = details.title,
                subtitle = "T${episode.seasonNumber} E${episode.episodeNumber} · ${episode.name}",
                contentType = "serie",
                watchKey = watchKey,
                season = episode.seasonNumber,
                episode = episode.episodeNumber,
                query = SourceQuery(
                    title = details.title,
                    tmdbId = details.tmdbId.toString(),
                    isSeries = true,
                    releaseYear = details.year,
                    originalTitle = details.originalTitle.takeIf { it.isNotBlank() },
                ),
                continueMetaTemplate = ContinueWatchingMeta(
                    slug = "tmdb_tv_${details.tmdbId}",
                    sourceKind = "tmdb",
                    title = details.title,
                    poster = details.posterUrl.orEmpty(),
                    type = "serie",
                    season = episode.seasonNumber,
                    episode = episode.episodeNumber,
                    episodeTitle = episode.name,
                    watchKey = watchKey,
                ),
                posterUrl = details.posterUrl.orEmpty().ifBlank { details.backdropUrl.orEmpty() },
            )
        }
    }
}

@Composable
fun TmdbDetailScreen(
    ref: TmdbContentRef,
    onBack: () -> Unit,
    onSelectSources: (ServerSelectionRequest) -> Unit,
    onTmdbItem: (TmdbContentRef) -> Unit,
    vm: TmdbDetailViewModel = viewModel(key = "tmdb-detail-${ref.mediaType.name}-${ref.tmdbId}"),
) {
    LaunchedEffect(ref.tmdbId, ref.mediaType) {
        vm.load(ref)
    }
    val state by vm.state.collectAsState()
    val myListEntries by ButacaApp.instance.myList.entries.collectAsState()
    val isInMyList = myListEntries.any { it.tmdbId == ref.tmdbId && it.mediaType == ref.mediaType }
    var reportOpen by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    if (reportOpen) {
        ReportContentDialog(
            tmdbId = ref.tmdbId,
            mediaType = if (ref.mediaType == TmdbMediaType.TV) "tv" else "movie",
            title = ref.title,
            onDismiss = { reportOpen = false },
            onSubmitted = { msg ->
                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (val s = state) {
            is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
            is UiState.Error -> ErrorView(s.message, onRetry = { vm.load(ref, forceRefresh = true) })
            is UiState.Success -> when (val data = s.data) {
                is TmdbDetailData.Movie -> MovieDetailBody(
                    data = data,
                    isInMyList = isInMyList,
                    onToggleMyList = {
                        val d = data.details
                        ButacaApp.instance.myList.toggle(
                            TmdbMyListEntry(
                                tmdbId = d.tmdbId,
                                mediaType = TmdbMediaType.MOVIE,
                                title = d.title,
                                posterUrl = d.posterUrl,
                                backdropUrl = d.backdropUrl,
                                releaseYear = d.year,
                                rating = d.rating,
                                overview = d.overview,
                            )
                        )
                    },
                    onPlayClick = { onSelectSources(TmdbDetailViewModel.buildMovieSelectionRequest(data.details)) },
                    onDownloadClick = {
                        onSelectSources(
                            TmdbDetailViewModel.buildMovieSelectionRequest(data.details).copy(forDownload = true)
                        )
                    },
                    onReportClick = { reportOpen = true },
                    onTmdbItem = onTmdbItem,
                )
                is TmdbDetailData.Series -> SeriesDetailBody(
                    data = data,
                    isInMyList = isInMyList,
                    onToggleMyList = {
                        val d = data.details
                        ButacaApp.instance.myList.toggle(
                            TmdbMyListEntry(
                                tmdbId = d.tmdbId,
                                mediaType = TmdbMediaType.TV,
                                title = d.title,
                                posterUrl = d.posterUrl,
                                backdropUrl = d.backdropUrl,
                                releaseYear = d.year,
                                rating = d.rating,
                                overview = d.overview,
                            )
                        )
                    },
                    onSelectSeason = vm::selectSeason,
                    onEpisodeClick = { ep ->
                        onSelectSources(TmdbDetailViewModel.buildEpisodeSelectionRequest(data.details, ep))
                    },
                    onEpisodeDownload = { ep ->
                        onSelectSources(
                            TmdbDetailViewModel.buildEpisodeSelectionRequest(data.details, ep).copy(forDownload = true)
                        )
                    },
                    onReportClick = { reportOpen = true },
                    onTmdbItem = onTmdbItem,
                )
            }
        }

        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(12.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f)),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás", tint = Color.White)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MovieDetailBody(
    data: TmdbDetailData.Movie,
    isInMyList: Boolean,
    onToggleMyList: () -> Unit,
    onPlayClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onReportClick: () -> Unit,
    onTmdbItem: (TmdbContentRef) -> Unit,
) {
    val d = data.details
    val directors = data.credits?.directors.orEmpty().map { it.name }.filter { it.isNotBlank() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            DetailHeaderBanner(
                title = d.title,
                originalTitle = d.originalTitle.takeIf { it.isNotBlank() && it != d.title },
                badge = "Película",
                posterUrl = d.posterUrl,
                backdropUrl = d.backdropUrl,
                rating = d.rating,
                metaLine = listOfNotNull(
                    d.releaseDate.ifBlank { d.year?.toString() },
                    d.runtimeMinutes?.let { "$it min" },
                    d.status.takeIf { it.isNotBlank() },
                ).joinToString("  •  "),
            )
        }

        item {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GradientButton(onClick = onPlayClick, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = OnAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("Buscar servidores y reproducir", color = OnAccent, fontWeight = FontWeight.Bold)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        MyListActionButton(isInMyList = isInMyList, onClick = onToggleMyList)
                    }
                    Box(Modifier.weight(1f)) {
                        DownloadActionButton(onClick = onDownloadClick)
                    }
                    Box(Modifier.weight(1f)) {
                        ReportActionButton(onClick = onReportClick)
                    }
                }
            }
        }

        if (d.genres.isNotEmpty()) {
            item {
                FlowRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    d.genres.forEach { g ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Surface2)
                                .border(0.5.dp, Line, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(g.name, color = TextMain, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (d.overview.isNotBlank()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("Sinopsis", style = MaterialTheme.typography.titleMedium, color = TextMain, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(d.overview, color = TextMuted, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        }

        item {
            MetadataBlock(
                originalLanguage = d.originalLanguage,
                countries = d.productionCountries,
                companies = d.productionCompanies,
                directorsOrCreatorsLabel = "Dirección",
                directorsOrCreators = directors,
            )
        }

        val cast = data.credits?.cast.orEmpty().take(15)
        if (cast.isNotEmpty()) {
            item { CastRow(cast = cast) }
        }

        if (data.recommendations.isNotEmpty()) {
            item {
                TmdbSectionRow(
                    title = "Recomendadas",
                    items = data.recommendations,
                    onItem = onTmdbItem,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeriesDetailBody(
    data: TmdbDetailData.Series,
    isInMyList: Boolean,
    onToggleMyList: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onEpisodeClick: (TmdbEpisode) -> Unit,
    onEpisodeDownload: (TmdbEpisode) -> Unit,
    onReportClick: () -> Unit,
    onTmdbItem: (TmdbContentRef) -> Unit,
) {
    val d = data.details
    val creators = d.creators.map { it.name }.filter { it.isNotBlank() }
    val selectedSeason = data.seasonsCache[data.selectedSeasonNumber]
    val sortedSeasons = d.seasons.sortedWith(compareBy<TmdbSeason> { if (it.seasonNumber == 0) Int.MAX_VALUE else it.seasonNumber })

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            DetailHeaderBanner(
                title = d.title,
                originalTitle = d.originalTitle.takeIf { it.isNotBlank() && it != d.title },
                badge = "Serie",
                posterUrl = d.posterUrl,
                backdropUrl = d.backdropUrl,
                rating = d.rating,
                metaLine = listOfNotNull(
                    d.firstAirDate.ifBlank { d.year?.toString() },
                    "${d.numberOfSeasons} temp. · ${d.numberOfEpisodes} ep.",
                    d.status.takeIf { it.isNotBlank() },
                ).joinToString("  •  "),
            )
        }

        item {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    MyListActionButton(isInMyList = isInMyList, onClick = onToggleMyList)
                }
                ReportActionButton(onClick = onReportClick)
            }
        }

        if (d.genres.isNotEmpty()) {
            item {
                FlowRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    d.genres.forEach { g ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Surface2)
                                .border(0.5.dp, Line, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(g.name, color = TextMain, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (d.overview.isNotBlank()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("Sinopsis", style = MaterialTheme.typography.titleMedium, color = TextMain, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(d.overview, color = TextMuted, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        }

        item {
            MetadataBlock(
                originalLanguage = d.originalLanguage,
                countries = d.productionCountries,
                companies = d.productionCompanies,
                directorsOrCreatorsLabel = "Creadores",
                directorsOrCreators = creators,
            )
        }

        if (sortedSeasons.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = 10.dp)) {
                    Text(
                        "Temporadas y episodios",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextMain,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(sortedSeasons, key = { it.seasonNumber }) { season ->
                            val label = if (season.seasonNumber == 0) "Especiales" else season.name.ifBlank { "Temporada ${season.seasonNumber}" }
                            FilterChip(
                                selected = season.seasonNumber == data.selectedSeasonNumber,
                                onClick = { onSelectSeason(season.seasonNumber) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Surface2,
                                    labelColor = TextMain,
                                    selectedContainerColor = Accent,
                                    selectedLabelColor = OnAccent,
                                ),
                            )
                        }
                    }
                }
            }

            when {
                data.seasonLoading -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                }
                data.seasonError != null -> item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(data.seasonError, color = TextMuted, fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { onSelectSeason(data.selectedSeasonNumber) }) {
                            Text("Reintentar temporada", color = Accent)
                        }
                    }
                }
                selectedSeason == null || selectedSeason.episodes.isEmpty() -> item {
                    Box(Modifier.fillMaxWidth().height(120.dp)) {
                        EmptyView("No hay episodios disponibles en esta temporada")
                    }
                }
                else -> items(selectedSeason.episodes, key = { "s${it.seasonNumber}_e${it.episodeNumber}_${it.tmdbId}" }) { ep ->
                    EpisodeRowCard(
                        episode = ep,
                        onClick = { onEpisodeClick(ep) },
                        onDownload = { onEpisodeDownload(ep) },
                    )
                }
            }
        }

        val cast = data.credits?.cast.orEmpty().take(15)
        if (cast.isNotEmpty()) {
            item { CastRow(cast = cast) }
        }

        if (data.recommendations.isNotEmpty()) {
            item {
                TmdbSectionRow(
                    title = "Series recomendadas",
                    items = data.recommendations,
                    onItem = onTmdbItem,
                )
            }
        }
    }
}

@Composable
private fun DownloadActionButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(44.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Download,
            contentDescription = "Descargar",
            tint = TextMain,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text("Descargar", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ReportActionButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(44.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Flag,
            contentDescription = "Reportar",
            tint = TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text("Reportar", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MyListActionButton(
    isInMyList: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(44.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
    ) {
        Icon(
            imageVector = if (isInMyList) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            contentDescription = null,
            tint = if (isInMyList) Accent else TextMain,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (isInMyList) "En mi lista" else "Mi lista",
            color = if (isInMyList) Accent else TextMain,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailHeaderBanner(
    title: String,
    originalTitle: String?,
    badge: String,
    posterUrl: String?,
    backdropUrl: String?,
    rating: Double,
    metaLine: String,
) {
    Box(Modifier.fillMaxWidth().height(340.dp)) {
        val heroImage = backdropUrl ?: posterUrl.orEmpty()
        if (heroImage.isNotBlank()) {
            NetImage(heroImage, Modifier.fillMaxSize())
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.25f),
                    0.45f to Color.Black.copy(alpha = 0.55f),
                    1f to Bg,
                )
            )
        )
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(
                Modifier
                    .width(104.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, Line, RoundedCornerShape(12.dp))
                    .background(Surface2),
                contentAlignment = Alignment.Center,
            ) {
                if (!posterUrl.isNullOrBlank()) {
                    NetImage(posterUrl, Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Outlined.Movie, contentDescription = null, tint = TextMuted)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = badge.uppercase(),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = OnAccent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(AccentGradient)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
                Text(title, style = MaterialTheme.typography.headlineSmall, color = TextMain, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!originalTitle.isNullOrBlank()) {
                    Text(originalTitle, color = TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (rating > 0.0) {
                        Icon(Icons.Filled.Star, contentDescription = null, tint = Gold, modifier = Modifier.size(15.dp))
                        Text(" ${"%.1f".format(rating)}  ", color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    if (metaLine.isNotBlank()) {
                        Text(metaLine, color = TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataBlock(
    originalLanguage: String,
    countries: List<String>,
    companies: List<String>,
    directorsOrCreatorsLabel: String,
    directorsOrCreators: List<String>,
) {
    val lines = buildList {
        if (directorsOrCreators.isNotEmpty()) add(directorsOrCreatorsLabel to directorsOrCreators.joinToString(", "))
        if (originalLanguage.isNotBlank()) add("Idioma original" to originalLanguage.uppercase())
        if (countries.isNotEmpty()) add("País de producción" to countries.joinToString(", "))
        if (companies.isNotEmpty()) add("Productoras" to companies.take(4).joinToString(", "))
    }
    if (lines.isEmpty()) return
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface1)
            .border(0.5.dp, Line, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        lines.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth()) {
                Text("$label: ", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(value, color = TextMain, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CastRow(cast: List<TmdbCastMember>) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(
            "Reparto",
            style = MaterialTheme.typography.titleMedium,
            color = TextMain,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(cast, key = { "${it.id}_${it.name}" }) { member ->
                Column(Modifier.width(86.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Surface2)
                            .border(0.5.dp, Line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!member.profileUrl.isNullOrBlank()) {
                            NetImage(member.profileUrl, Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Filled.Person, contentDescription = null, tint = TextMuted)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(member.name, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (member.character.isNotBlank()) {
                        Text(member.character, color = TextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: TmdbEpisode,
    onClick: () -> Unit,
    onDownload: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface1)
            .border(0.5.dp, Line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(116.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(Surface2),
            contentAlignment = Alignment.Center,
        ) {
            if (!episode.stillUrl.isNullOrBlank()) {
                NetImage(episode.stillUrl, Modifier.fillMaxSize())
            }
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "E${episode.episodeNumber} · ${episode.name}",
                color = TextMain,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                episode.airDate.takeIf { it.isNotBlank() },
                episode.runtimeMinutes?.let { "$it min" },
                episode.rating.takeIf { it > 0.0 }?.let { "★ ${"%.1f".format(it)}" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, color = TextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (episode.overview.isNotBlank()) {
                Text(episode.overview, color = TextMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onDownload) {
            Icon(
                imageVector = Icons.Filled.Download,
                contentDescription = "Descargar episodio",
                tint = TextMuted.copy(alpha = 0.85f),
            )
        }
    }
}
