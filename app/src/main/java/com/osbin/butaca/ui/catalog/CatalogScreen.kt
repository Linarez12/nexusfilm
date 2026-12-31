package com.osbin.butaca.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.availability.AvailabilityIndexStore
import com.osbin.butaca.data.tmdb.TmdbGenre
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.TmdbCatalogCard
import com.osbin.butaca.ui.components.TmdbContentRef
import com.osbin.butaca.ui.components.TmdbPosterGrid
import com.osbin.butaca.ui.friendly
import com.osbin.butaca.ui.components.toCatalogCard
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CatalogState(
    val type: String = "movie",
    val genreId: Int? = null,
    val orderby: String = "popularity.desc",
    val items: List<TmdbCatalogCard> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 1,
    val loading: Boolean = false,
    val error: String? = null,
)

class CatalogViewModel(
    private val tmdbProvider: () -> TmdbRepository = { ButacaApp.instance.tmdb },
    private val availabilityProvider: () -> AvailabilityIndexStore? = {
        if (ButacaApp.isInitialized()) ButacaApp.instance.availabilityIndex else null
    },
    private val activeProvidersProvider: suspend () -> Set<String> = {
        if (ButacaApp.isInitialized()) {
            ButacaApp.instance.providers.enabledContentConfigsSorted().map { it.id }.toSet()
        } else {
            setOf(ProviderManager.ID_WORDPRESS)
        }
    },
) : ViewModel() {

    val state = MutableStateFlow(CatalogState())
    val genres = MutableStateFlow<List<TmdbGenre>>(emptyList())
    val genresLoading = MutableStateFlow(false)

    private var job: Job? = null
    private var genresJob: Job? = null
    private var inited = false

    fun init(type: String, genre: String, orderby: String) {
        if (inited) return
        inited = true
        val normalizedType = normalizeType(type)
        val normalizedOrder = normalizeOrder(orderby)
        val parsedGenreId = genre.trim().toIntOrNull()
        state.value = CatalogState(
            type = normalizedType,
            genreId = parsedGenreId,
            orderby = normalizedOrder,
        )
        loadGenres(normalizedType)
        loadMore()
    }

    fun loadGenres(type: String = state.value.type) {
        genresJob?.cancel()
        genresJob = viewModelScope.launch {
            genresLoading.value = true
            val repo = tmdbProvider()
            runCatching {
                when (type) {
                    "tv" -> repo.getTvGenres().getOrThrow()
                    "all" -> coroutineScope {
                        val m = async { repo.getMovieGenres().getOrDefault(emptyList()) }
                        val t = async { repo.getTvGenres().getOrDefault(emptyList()) }
                        (m.await() + t.await()).distinctBy { it.id }
                    }
                    else -> repo.getMovieGenres().getOrThrow()
                }
            }.onSuccess { list ->
                genres.value = list
            }
            genresLoading.value = false
        }
    }

    fun setFilter(
        type: String = state.value.type,
        genreId: Int? = state.value.genreId,
        orderby: String = state.value.orderby,
    ) {
        val nextType = normalizeType(type)
        val nextOrder = normalizeOrder(orderby)
        val typeChanged = nextType != state.value.type
        val nextGenreId = if (typeChanged && genreId == state.value.genreId) null else genreId

        val cur = state.value
        if (cur.type == nextType && cur.genreId == nextGenreId && cur.orderby == nextOrder) return

        job?.cancel()
        state.value = CatalogState(type = nextType, genreId = nextGenreId, orderby = nextOrder)
        if (typeChanged) {
            loadGenres(nextType)
        }
        loadMore()
    }

    fun loadMore() {
        val s = state.value
        if (s.loading || s.page > s.totalPages) return
        val requestedPage = s.page
        val requestedType = s.type
        val requestedGenre = s.genreId
        val requestedOrder = s.orderby

        job = viewModelScope.launch {
            state.update { it.copy(loading = true, error = null) }
            val repo = tmdbProvider()
            val result = runCatching {
                fetchPage(
                    repo = repo,
                    type = requestedType,
                    genreId = requestedGenre,
                    orderby = requestedOrder,
                    page = requestedPage,
                )
            }
            val store = availabilityProvider()
            val activeIds = runCatching { activeProvidersProvider() }.getOrDefault(emptySet())
            val indexedRecords = store?.snapshot?.value?.records?.values?.toList().orEmpty()
            val availableKeys = indexedRecords.filter { it.isAvailableFor(activeIds) }.map { it.stableKey }.toSet()
            val unavailableKeys = indexedRecords
                .filter { store?.isKnownUnavailable(it.mediaType, it.tmdbId, activeIds) == true }
                .map { it.stableKey }
                .toSet()

            fun filterAvailable(cards: List<TmdbCatalogCard>): List<TmdbCatalogCard> =
                cards.filter { it.stableKey !in unavailableKeys }

            coroutineContext.ensureActive()
            result.fold(
                onSuccess = { (incoming, totalPages) ->
                    val filteredIncoming = filterAvailable(incoming)
                    state.update { current ->
                        val fallbackFromIndex = if (requestedPage == 1 && filteredIncoming.isEmpty() && availableKeys.isNotEmpty()) {
                            val mType = when (requestedType) {
                                "tv" -> TmdbMediaType.TV
                                "all" -> null
                                else -> TmdbMediaType.MOVIE
                            }
                            store?.getAvailableRecords(activeIds, mediaType = mType, genreId = requestedGenre)
                                ?.map { it.toCatalogCard() }
                                .orEmpty()
                        } else {
                            emptyList()
                        }
                        val merged = (current.items + filteredIncoming + fallbackFromIndex).distinctBy { it.stableKey }
                        current.copy(
                            items = merged,
                            page = requestedPage + 1,
                            totalPages = totalPages,
                            loading = false,
                        )
                    }
                },
                onFailure = { err ->
                    state.update { it.copy(loading = false, error = err.friendly()) }
                },
            )
        }
    }

    fun retry() {
        state.update { it.copy(error = null) }
        loadMore()
    }

    private suspend fun fetchPage(
        repo: TmdbRepository,
        type: String,
        genreId: Int?,
        orderby: String,
        page: Int,
    ): Pair<List<TmdbCatalogCard>, Int> {
        return when (type) {
            "tv" -> {
                val genres = listOfNotNull(genreId)
                val res = when (orderby) {
                    "trending" -> if (genreId == null) repo.getTrendingTv(page = page)
                    else repo.discoverTv(genreIds = genres, page = page, sortBy = "popularity.desc")
                    "on_the_air" -> if (genreId == null) repo.getOnTheAirTv(page = page)
                    else repo.discoverTv(genreIds = genres, page = page, sortBy = "popularity.desc")
                    "release_date.desc" -> repo.discoverTv(genreIds = genres, page = page, sortBy = "first_air_date.desc")
                    "vote_average.desc" -> repo.discoverTv(genreIds = genres, page = page, sortBy = "vote_average.desc")
                    else -> repo.discoverTv(genreIds = genres, page = page, sortBy = "popularity.desc")
                }.getOrThrow()
                res.items.map { it.toCatalogCard() } to res.totalPages
            }
            "all" -> coroutineScope {
                val genres = listOfNotNull(genreId)
                val moviesDef = async {
                    if (orderby == "trending" && genreId == null) repo.getTrendingMovies(page = page)
                    else {
                        val movieSort = if (orderby == "release_date.desc") "primary_release_date.desc" else orderby
                        repo.discoverMovies(genreIds = genres, page = page, sortBy = if (movieSort == "trending") "popularity.desc" else movieSort)
                    }.getOrThrow()
                }
                val tvDef = async {
                    if (orderby == "trending" && genreId == null) repo.getTrendingTv(page = page)
                    else {
                        val tvSort = if (orderby == "release_date.desc") "first_air_date.desc" else orderby
                        repo.discoverTv(genreIds = genres, page = page, sortBy = if (tvSort == "trending") "popularity.desc" else tvSort)
                    }.getOrThrow()
                }
                val m = moviesDef.await()
                val t = tvDef.await()
                val merged = interleave(m.items.map { it.toCatalogCard() }, t.items.map { it.toCatalogCard() })
                merged to maxOf(m.totalPages, t.totalPages)
            }
            else -> {
                val genres = listOfNotNull(genreId)
                val res = when (orderby) {
                    "trending" -> if (genreId == null) repo.getTrendingMovies(page = page)
                    else repo.discoverMovies(genreIds = genres, page = page, sortBy = "popularity.desc")
                    "upcoming" -> if (genreId == null) repo.getUpcomingMovies(page = page)
                    else repo.discoverMovies(genreIds = genres, page = page, sortBy = "primary_release_date.desc")
                    "release_date.desc" -> repo.discoverMovies(genreIds = genres, page = page, sortBy = "primary_release_date.desc")
                    "vote_average.desc" -> repo.discoverMovies(genreIds = genres, page = page, sortBy = "vote_average.desc")
                    else -> repo.discoverMovies(genreIds = genres, page = page, sortBy = "popularity.desc")
                }.getOrThrow()
                res.items.map { it.toCatalogCard() } to res.totalPages
            }
        }
    }

    private fun interleave(
        first: List<TmdbCatalogCard>,
        second: List<TmdbCatalogCard>,
    ): List<TmdbCatalogCard> {
        val out = ArrayList<TmdbCatalogCard>(first.size + second.size)
        val max = maxOf(first.size, second.size)
        for (i in 0 until max) {
            if (i < first.size) out.add(first[i])
            if (i < second.size) out.add(second[i])
        }
        return out
    }

    private fun normalizeType(raw: String): String = when (raw.lowercase()) {
        "tv", "serie", "series" -> "tv"
        "all", "todo", "" -> if (raw.equals("all", ignoreCase = true)) "all" else "movie"
        else -> "movie"
    }

    private fun normalizeOrder(raw: String): String = when (raw) {
        "trending", "upcoming", "on_the_air", "popularity.desc", "vote_average.desc", "release_date.desc" -> raw
        "rating" -> "vote_average.desc"
        "year", "latest" -> "release_date.desc"
        else -> "popularity.desc"
    }
}

private val TYPES = listOf(
    "movie" to "Películas",
    "tv" to "Series",
    "all" to "Todo",
)

private val ORDERS = listOf(
    "popularity.desc" to "Más populares",
    "vote_average.desc" to "Mejor calificadas",
    "release_date.desc" to "Más recientes",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    onItem: (TmdbContentRef) -> Unit,
    title: String? = null,
    initialType: String = "movie",
    initialGenre: String = "",
    initialOrder: String = "popularity.desc",
    onBack: (() -> Unit)? = null,
    vm: CatalogViewModel = viewModel(key = "tmdb-catalog-$title-$initialType-$initialGenre-$initialOrder"),
) {
    vm.init(initialType, initialGenre, initialOrder)
    val s by vm.state.collectAsState()
    val genres by vm.genres.collectAsState()
    var sortOpen by remember { mutableStateOf(false) }
    val fixedSection = !title.isNullOrBlank()
    val genresLoading by vm.genresLoading.collectAsState()
    var genresOpen by remember { mutableStateOf(false) }
    val currentGenre = genres.firstOrNull { it.id == s.genreId }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
            Text(
                text = title?.takeIf { it.isNotBlank() } ?: "Explorar",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f).padding(start = if (onBack == null) 8.dp else 0.dp),
            )
            Box {
                IconButton(onClick = { sortOpen = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Ordenar") }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    ORDERS.forEach { (key, label) ->
                        DropdownMenuItem(
                            text = { Text(label, color = if (key == s.orderby) Accent else Color.Unspecified) },
                            onClick = { sortOpen = false; vm.setFilter(orderby = key) },
                        )
                    }
                }
            }
        }

        if (!fixedSection) {
            PrimaryScrollableTabRow(
                selectedTabIndex = TYPES.indexOfFirst { it.first == s.type }.coerceAtLeast(0),
                containerColor = Bg,
                edgePadding = 8.dp,
                divider = {},
            ) {
                TYPES.forEach { (key, label) ->
                    Tab(selected = s.type == key, onClick = { vm.setFilter(type = key) }, text = { Text(label) })
                }
            }

            val chipColors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = Accent,
                selectedLabelColor = OnAccent,
                selectedLeadingIconColor = OnAccent,
                selectedTrailingIconColor = OnAccent,
            )
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = currentGenre != null,
                    onClick = {
                        if (genres.isEmpty()) vm.loadGenres()
                        genresOpen = true
                    },
                    label = { Text(currentGenre?.name ?: "Géneros") },
                    leadingIcon = { Icon(Icons.Filled.FilterList, null, Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (currentGenre != null) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Quitar género",
                                modifier = Modifier.size(18.dp).clickable { vm.setFilter(genreId = null) },
                            )
                        } else {
                            Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp))
                        }
                    },
                    colors = chipColors,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(genres.filter { it.id != s.genreId }.take(12), key = { it.id }) { g ->
                        FilterChip(
                            selected = false,
                            onClick = { vm.setFilter(genreId = g.id) },
                            label = { Text(g.name) },
                            colors = chipColors,
                        )
                    }
                }
            }
        }

        if (genresOpen) {
            TmdbGenreSheet(
                genres = genres,
                type = s.type,
                selectedId = s.genreId,
                loading = genresLoading,
                onRetry = { vm.loadGenres() },
                onPick = { pickedId ->
                    genresOpen = false
                    if (pickedId != s.genreId) vm.setFilter(genreId = pickedId)
                },
                onDismiss = { genresOpen = false },
            )
        }

        Box(Modifier.weight(1f)) {
            when {
                s.items.isEmpty() && s.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
                s.items.isEmpty() && s.error != null -> ErrorView(s.error!!, onRetry = vm::retry)
                s.items.isEmpty() -> EmptyView("No hay títulos con estos filtros")
                else -> TmdbPosterGrid(
                    items = s.items,
                    onItem = onItem,
                    modifier = Modifier.fillMaxSize(),
                    loadingMore = s.loading,
                    onLoadMore = vm::loadMore,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TmdbGenreSheet(
    genres: List<TmdbGenre>,
    type: String,
    selectedId: Int?,
    loading: Boolean,
    onRetry: () -> Unit,
    onPick: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    var q by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Surface1,
        contentColor = TextMain,
    ) {
        val typeName = TYPES.firstOrNull { it.first == type }?.second
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(
                if (typeName != null) "Géneros · $typeName" else "Géneros",
                style = MaterialTheme.typography.headlineSmall,
                color = TextMain,
            )
            when {
                genres.isEmpty() && loading -> Box(
                    Modifier.fillMaxWidth().padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(color = Accent) }
                genres.isEmpty() -> Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("No se pudieron cargar los géneros", color = TextMuted)
                    TextButton(onClick = onRetry) { Text("Reintentar", color = Accent) }
                }
                else -> {
                    if (genres.size > 10) {
                        OutlinedTextField(
                            value = q,
                            onValueChange = { q = it },
                            singleLine = true,
                            placeholder = { Text("Buscar género", color = TextMuted) },
                            leadingIcon = { Icon(Icons.Filled.Search, null, tint = TextMuted) },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Accent,
                                unfocusedBorderColor = Line,
                                cursorColor = Accent,
                                focusedTextColor = TextMain,
                                unfocusedTextColor = TextMain,
                            ),
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                    val filtered = remember(genres, q) {
                        val needle = q.trim()
                        if (needle.isEmpty()) genres
                        else genres.filter { it.name.contains(needle, ignoreCase = true) }
                    }
                    FlowRow(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(top = 12.dp, bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val colors = FilterChipDefaults.filterChipColors(
                            containerColor = Surface2,
                            labelColor = TextMain,
                            selectedContainerColor = Accent,
                            selectedLabelColor = OnAccent,
                        )
                        if (q.isBlank()) {
                            FilterChip(
                                selected = selectedId == null,
                                onClick = { onPick(null) },
                                label = { Text("Todos") },
                                colors = colors,
                            )
                        }
                        filtered.forEach { g ->
                            FilterChip(
                                selected = g.id == selectedId,
                                onClick = { onPick(g.id) },
                                label = { Text(g.name) },
                                colors = colors,
                            )
                        }
                        if (filtered.isEmpty()) {
                            Text("Ningún género se llama así", color = TextMuted, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    }
                }
            }
        }
    }
}
