package com.osbin.butaca.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.availability.AvailabilityIndexStore
import com.osbin.butaca.data.availability.CatalogSyncEngine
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
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val items: List<TmdbCatalogCard> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 1,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val hasSearched: Boolean = false,
)

@OptIn(FlowPreview::class)
class SearchViewModel(
    private val tmdbProvider: () -> TmdbRepository = { ButacaApp.instance.tmdb },
    private val debounceMs: Long = 400L,
    private val availabilityProvider: () -> AvailabilityIndexStore? = {
        if (ButacaApp.isInitialized()) ButacaApp.instance.availabilityIndex else null
    },
    private val syncEngineProvider: () -> CatalogSyncEngine? = {
        if (ButacaApp.isInitialized()) ButacaApp.instance.syncEngine else null
    },
    private val activeProvidersProvider: suspend () -> Set<String> = {
        if (ButacaApp.isInitialized()) {
            ButacaApp.instance.providers.enabledContentConfigsSorted().map { it.id }.toSet()
        } else {
            setOf(ProviderManager.ID_WORDPRESS)
        }
    },
) : ViewModel() {

    val query = MutableStateFlow("")
    val state = MutableStateFlow(SearchUiState())
    private val retryTrigger = MutableStateFlow(0)
    private var loadMoreJob: Job? = null

    init {
        viewModelScope.launch {
            query
                .map { it.trim() }
                .debounce(debounceMs)
                .distinctUntilChanged()
                .collectLatest { q ->
                    executeSearch(q)
                }
        }
        viewModelScope.launch {
            retryTrigger.collectLatest { tick ->
                if (tick > 0) {
                    executeSearch(query.value.trim())
                }
            }
        }
    }

    private suspend fun executeSearch(q: String) {
        loadMoreJob?.cancel()
        if (q.length < 2) {
            state.value = SearchUiState()
            return
        }
        state.value = SearchUiState(loading = true, hasSearched = true)
        val res = tmdbProvider().searchMulti(query = q, page = 1)
        kotlin.coroutines.coroutineContext.ensureActive()
        state.value = res.fold(
            onSuccess = { pageRes ->
                val rawCards = pageRes.items
                    .filter { it.mediaType != TmdbMediaType.UNKNOWN }
                    .sortedBy { if (it.mediaType == TmdbMediaType.PERSON) 1 else 0 }
                    .map { it.toCatalogCard() }
                    .distinctBy { it.stableKey }
                val cards = filterByRealAvailability(q, rawCards)
                SearchUiState(
                    items = cards,
                    page = 2,
                    totalPages = pageRes.totalPages,
                    loading = false,
                    hasSearched = true,
                )
            },
            onFailure = { err ->
                SearchUiState(
                    loading = false,
                    error = err.friendly(),
                    hasSearched = true,
                )
            },
        )
    }

    fun loadMore() {
        val q = query.value.trim()
        val s = state.value
        if (q.length < 2 || s.loading || s.loadingMore || s.page > s.totalPages) return

        val requestedPage = s.page
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            state.update { it.copy(loadingMore = true) }
            val res = tmdbProvider().searchMulti(query = q, page = requestedPage)
            coroutineContext.ensureActive()
            res.fold(
                onSuccess = { pageRes ->
                    val rawIncoming = pageRes.items
                        .filter { it.mediaType != TmdbMediaType.UNKNOWN }
                        .sortedBy { if (it.mediaType == TmdbMediaType.PERSON) 1 else 0 }
                        .map { it.toCatalogCard() }
                    val incoming = filterByRealAvailability(q, rawIncoming)
                    state.update { cur ->
                        cur.copy(
                            items = (cur.items + incoming).distinctBy { it.stableKey },
                            page = requestedPage + 1,
                            totalPages = pageRes.totalPages,
                            loadingMore = false,
                        )
                    }
                },
                onFailure = {
                    state.update { it.copy(loadingMore = false) }
                },
            )
        }
    }

    private suspend fun filterByRealAvailability(
        query: String,
        cards: List<TmdbCatalogCard>,
    ): List<TmdbCatalogCard> {
        val store = availabilityProvider() ?: return cards
        val syncEngine = syncEngineProvider()
        val activeIds = runCatching { activeProvidersProvider() }.getOrDefault(emptySet())
        val indexedMatches = store.getAvailableRecords(activeIds, query = query).map { it.toCatalogCard() }

        if (syncEngine == null) {
            val unavailableKeys = store.snapshot.value.records.values
                .filter { !it.isAvailableFor(activeIds) }
                .map { it.stableKey }
                .toSet()
            return (indexedMatches + cards.filter { it.stableKey !in unavailableKeys })
                .distinctBy { it.stableKey }
        }

        val mediaCards = cards.filter { it.mediaType == TmdbMediaType.MOVIE || it.mediaType == TmdbMediaType.TV }.take(12)
        val verified = coroutineScope {
            mediaCards.map { card ->
                async {
                    val cached = store.getRecord(card.mediaType, card.tmdbId)
                    val rec = if (cached != null && cached.isAvailableFor(activeIds)) {
                        cached
                    } else {
                        syncEngine.verifyAndIndexTmdbItem(
                            tmdbId = card.tmdbId,
                            mediaType = card.mediaType,
                            title = card.title,
                            originalTitle = card.originalTitle,
                            posterUrl = card.posterUrl,
                            backdropUrl = card.backdropUrl,
                            releaseYear = card.year,
                            rating = card.rating,
                            overview = card.overview,
                        ) ?: cached
                    }
                    if (rec != null && rec.isAvailableFor(activeIds)) card else null
                }
            }.awaitAll().filterNotNull()
        }
        return (indexedMatches + verified).distinctBy { it.stableKey }
    }

    fun retry() {
        retryTrigger.value += 1
    }
}

@Composable
fun SearchScreen(
    onItem: (TmdbContentRef) -> Unit,
    onBack: (() -> Unit)? = null,
    vm: SearchViewModel = viewModel(),
) {
    val q by vm.query.collectAsState()
    val s by vm.state.collectAsState()

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás", tint = TextMain)
                }
            }
            OutlinedTextField(
                value = q,
                onValueChange = { vm.query.value = it },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                placeholder = { Text("Buscar películas, series o personas…", color = TextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextMuted) },
                trailingIcon = {
                    if (q.isNotEmpty()) {
                        IconButton(onClick = { vm.query.value = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Limpiar", tint = TextMuted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Surface1,
                    unfocusedContainerColor = Surface1,
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Line,
                    focusedTextColor = TextMain,
                    unfocusedTextColor = TextMain,
                    cursorColor = Accent,
                ),
            )
        }

        Box(Modifier.weight(1f)) {
            when {
                !s.hasSearched && !s.loading -> EmptyView("Escribe para buscar en TMDB")
                s.loading && s.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
                s.error != null && s.items.isEmpty() -> ErrorView(s.error!!, onRetry = vm::retry)
                s.items.isEmpty() -> EmptyView("No se encontraron resultados")
                else -> TmdbPosterGrid(
                    items = s.items,
                    onItem = onItem,
                    modifier = Modifier.fillMaxSize(),
                    loadingMore = s.loadingMore,
                    onLoadMore = vm::loadMore,
                )
            }
        }
    }
}
