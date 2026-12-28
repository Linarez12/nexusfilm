package com.osbin.butaca.ui.mylist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.PosterCard
import com.osbin.butaca.ui.components.TmdbContentRef
import com.osbin.butaca.ui.components.TmdbPosterCard
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.launch

@Composable
fun MyListScreen(
    onItem: (ItemSummary) -> Unit,
    onTmdbItem: (TmdbContentRef) -> Unit = {},
    onDownloads: () -> Unit = {},
    onSettings: () -> Unit = {},
) {
    val tmdbList by ButacaApp.instance.myList.entries.collectAsState()
    val legacyFavs by ButacaApp.instance.favorites.favorites.collectAsState(initial = emptyList())
    val migratedWpIds = tmdbList.mapNotNull { it.migratedFromWpId }.toSet()
    val remainingLegacy = legacyFavs.filter { it.id !in migratedWpIds }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Mi lista", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onDownloads) {
                Icon(Icons.Filled.Download, "Descargas")
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Filled.Settings, "Ajustes")
            }
        }

        if (tmdbList.isEmpty() && remainingLegacy.isEmpty()) {
            EmptyView("Toca “Agregar a mi lista” en cualquier película o serie para guardarla aquí")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(112.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(tmdbList, key = { it.stableKey }) { entry ->
                    Box {
                        TmdbPosterCard(
                            item = entry.toCatalogCard(),
                            onClick = onTmdbItem,
                            width = null,
                        )
                        IconButton(
                            onClick = { ButacaApp.instance.myList.remove(entry.mediaType, entry.tmdbId) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.65f))
                                .border(0.5.dp, Line, CircleShape),
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Quitar de mi lista",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }

                if (remainingLegacy.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Guardados anteriores (WordPress)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextMuted,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                        )
                    }
                    items(remainingLegacy, key = { "wp_${it.id}" }) { wpItem ->
                        Box {
                            PosterCard(item = wpItem, onClick = { onItem(wpItem) }, width = null)
                            IconButton(
                                onClick = { scope.launch { ButacaApp.instance.favorites.remove(wpItem.id) } },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .border(0.5.dp, Line, CircleShape),
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Quitar de mi lista",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
