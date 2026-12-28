package com.osbin.butaca.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.MovieRequestPayload
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.availability.AvailabilityIndexStore
import com.osbin.butaca.data.availability.CatalogSyncEngine
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.data.tmdb.TmdbRepository
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.ErrorView
import com.osbin.butaca.ui.components.GradientButton
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.components.TmdbCatalogCard
import com.osbin.butaca.ui.components.TmdbContentRef
import com.osbin.butaca.ui.components.toCatalogCard
import com.osbin.butaca.ui.friendly
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SelectedRequestTarget(
    val card: TmdbCatalogCard,
    val checkingAvailability: Boolean = true,
    val isAvailableInApp: Boolean = false,
    val availableSourcesCount: Int = 0,
    val note: String = "",
    val submitting: Boolean = false,
    val submitMessage: String? = null,
    val submitError: String? = null,
)

data class RequestsUiState(
    val results: List<TmdbCatalogCard> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val hasSearched: Boolean = false,
    val selected: SelectedRequestTarget? = null,
)

@OptIn(FlowPreview::class)
class RequestsViewModel(
    private val tmdbProvider: () -> TmdbRepository = { ButacaApp.instance.tmdb },
    private val wpApiProvider: () -> ButacaApi = { ButacaApp.instance.api },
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
    private val debounceMs: Long = 400L,
) : ViewModel() {

    val query = MutableStateFlow("")
    val state = MutableStateFlow(RequestsUiState())
    private var checkJob: Job? = null

    init {
        viewModelScope.launch {
            query
                .map { it.trim() }
                .debounce(debounceMs)
                .distinctUntilChanged()
                .collectLatest { q ->
                    if (q.length < 2) {
                        state.update { it.copy(results = emptyList(), loading = false, error = null, hasSearched = false) }
                        return@collectLatest
                    }
                    state.update { it.copy(loading = true, error = null, hasSearched = true) }
                    val res = tmdbProvider().searchMulti(q, page = 1)
                    res.fold(
                        onSuccess = { page ->
                            val cards = page.items
                                .filter { it.mediaType == TmdbMediaType.MOVIE || it.mediaType == TmdbMediaType.TV }
                                .map { it.toCatalogCard() }
                                .distinctBy { it.stableKey }
                            state.update { it.copy(results = cards, loading = false, error = null) }
                        },
                        onFailure = { err ->
                            state.update { it.copy(loading = false, error = err.friendly()) }
                        },
                    )
                }
        }
    }

    fun selectCandidate(card: TmdbCatalogCard) {
        checkJob?.cancel()
        state.update {
            it.copy(selected = SelectedRequestTarget(card = card, checkingAvailability = true))
        }
        checkJob = viewModelScope.launch {
            val store = availabilityProvider()
            val activeIds = runCatching { activeProvidersProvider() }.getOrDefault(emptySet())
            val cached = store?.getRecord(card.mediaType, card.tmdbId)
            val rec = cached ?: syncEngineProvider()?.verifyAndIndexTmdbItem(
                tmdbId = card.tmdbId,
                mediaType = card.mediaType,
                title = card.title,
                posterUrl = card.posterUrl,
                backdropUrl = card.backdropUrl,
                releaseYear = card.year,
                rating = card.rating,
                overview = card.overview,
            )
            val available = rec?.isAvailableFor(activeIds) == true
            val count = rec?.totalSourcesFor(activeIds) ?: 0
            state.update { st ->
                val cur = st.selected
                if (cur?.card?.stableKey == card.stableKey) {
                    st.copy(
                        selected = cur.copy(
                            checkingAvailability = false,
                            isAvailableInApp = available,
                            availableSourcesCount = count,
                        )
                    )
                } else {
                    st
                }
            }
        }
    }

    fun clearSelection() {
        checkJob?.cancel()
        state.update { it.copy(selected = null) }
    }

    fun updateNote(note: String) {
        state.update { st ->
            st.selected?.let { st.copy(selected = it.copy(note = note)) } ?: st
        }
    }

    fun submitRequest() {
        val target = state.value.selected ?: return
        if (target.submitting) return
        state.update { it.copy(selected = target.copy(submitting = true, submitError = null, submitMessage = null)) }

        viewModelScope.launch {
            val card = target.card
            val mediaTypeToken = if (card.mediaType == TmdbMediaType.TV) "tv" else "movie"
            val res = runCatching {
                wpApiProvider().submitRequest(
                    MovieRequestPayload(
                        tmdbId = card.tmdbId,
                        mediaType = mediaTypeToken,
                        title = card.title,
                        releaseYear = card.year ?: 0,
                        posterUrl = card.posterUrl.orEmpty(),
                        note = target.note.trim(),
                    )
                )
            }
            state.update { st ->
                val cur = st.selected ?: return@update st
                res.fold(
                    onSuccess = { resp ->
                        st.copy(
                            selected = cur.copy(
                                submitting = false,
                                submitMessage = resp.message.ifBlank { "Pedido enviado correctamente." },
                                submitError = null,
                            )
                        )
                    },
                    onFailure = { err ->
                        st.copy(
                            selected = cur.copy(
                                submitting = false,
                                submitError = err.friendly(),
                            )
                        )
                    },
                )
            }
        }
    }
}

@Composable
fun RequestsScreen(
    onTmdbItem: (TmdbContentRef) -> Unit,
    vm: RequestsViewModel = viewModel(),
) {
    val q by vm.query.collectAsState()
    val s by vm.state.collectAsState()

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("Pedidos", style = MaterialTheme.typography.headlineMedium, color = TextMain)
            Spacer(Modifier.height(4.dp))
            Text(
                "Busca una película o serie en TMDB. Verificaremos si ya está disponible y si no, podrás pedirla.",
                color = TextMuted,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = q,
                onValueChange = { vm.query.value = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Buscar título para pedir…", color = TextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = TextMuted) },
                trailingIcon = {
                    if (q.isNotEmpty()) {
                        IconButton(onClick = { vm.query.value = "" }) {
                            Icon(Icons.Filled.Clear, "Limpiar", tint = TextMuted)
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

        s.selected?.let { sel ->
            SelectedRequestPanel(
                target = sel,
                onNoteChange = vm::updateNote,
                onSubmit = vm::submitRequest,
                onOpenDetail = { onTmdbItem(sel.card.toRef()) },
                onClose = vm::clearSelection,
            )
        }

        Box(Modifier.weight(1f)) {
            when {
                !s.hasSearched && !s.loading -> EmptyView("Escribe el nombre de la película o serie que quieres pedir")
                s.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
                s.error != null -> ErrorView(s.error!!, onRetry = { vm.query.value = q })
                s.results.isEmpty() -> EmptyView("No se encontraron resultados en TMDB")
                else -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(s.results, key = { it.stableKey }) { card ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Surface1)
                                .border(1.dp, Line, RoundedCornerShape(14.dp))
                                .clickable { vm.selectCandidate(card) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .width(56.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Surface2),
                            ) {
                                val img = card.posterUrl ?: card.backdropUrl
                                if (!img.isNullOrBlank()) NetImage(img, Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(card.title, color = TextMain, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val meta = listOfNotNull(card.badgeLabel, card.year?.toString()).joinToString(" · ")
                                Text(meta, color = TextMuted, fontSize = 12.sp)
                            }
                            Text("Seleccionar", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedRequestPanel(
    target: SelectedRequestTarget,
    onNoteChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenDetail: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${target.card.title} (${target.card.badgeLabel})",
                color = TextMain,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Clear, "Cerrar", tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }

        when {
            target.checkingAvailability -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                    Text("Comprobando si ya está disponible en la app…", color = TextMuted, fontSize = 12.sp)
                }
            }
            target.isAvailableInApp -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF4CAF50), modifier = Modifier.size(18.dp))
                    Text(
                        "¡Ya está disponible! (${target.availableSourcesCount} fuentes detectadas)",
                        color = Color(0xFF4CAF50),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
                GradientButton(onClick = onOpenDetail, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.PlayArrow, null, tint = OnAccent)
                    Spacer(Modifier.width(6.dp))
                    Text("Abrir ficha y ver ahora", color = OnAccent, fontWeight = FontWeight.Bold)
                }
            }
            else -> {
                Text(
                    "No se encontraron servidores activos todavía. Puedes enviar el pedido:",
                    color = TextMuted,
                    fontSize = 12.sp,
                )
                OutlinedTextField(
                    value = target.note,
                    onValueChange = onNoteChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Nota opcional (ej. idioma latino, temporada…)", color = TextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Line,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        cursorColor = Accent,
                    ),
                )
                target.submitMessage?.let {
                    Text(it, color = Color(0xFF4CAF50), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                target.submitError?.let {
                    Text(it, color = Color(0xFFEF5350), fontSize = 12.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !target.submitting && target.submitMessage == null,
                        onClick = onSubmit,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (target.submitting) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = OnAccent, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Campaign, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (target.submitMessage != null) "Pedido enviado" else "Enviar pedido", fontWeight = FontWeight.Bold)
                        }
                    }
                    OutlinedButton(onClick = onOpenDetail) {
                        Text("Ver ficha", color = TextMain)
                    }
                }
            }
        }
    }
}
