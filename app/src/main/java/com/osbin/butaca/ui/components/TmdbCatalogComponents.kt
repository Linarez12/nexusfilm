package com.osbin.butaca.ui.components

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.osbin.butaca.data.tmdb.TmdbMediaType
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Gold
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted

@Composable
fun TmdbPosterCard(
    item: TmdbCatalogCard,
    onClick: (TmdbContentRef) -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 128.dp,
) {
    Column(
        modifier = (if (width != null) modifier.width(width) else modifier)
            .pressScale { onClick(item.toRef()) },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .border(0.5.dp, Line, RoundedCornerShape(12.dp))
                .background(Surface2),
        ) {
            val image = item.posterUrl ?: item.backdropUrl
            if (!image.isNullOrBlank()) {
                NetImage(image, Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val icon = when (item.mediaType) {
                        TmdbMediaType.TV -> Icons.Filled.Tv
                        TmdbMediaType.PERSON -> Icons.Filled.Person
                        else -> Icons.Filled.Movie
                    }
                    Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(32.dp))
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))),
            )
            if (item.badgeLabel.isNotBlank()) {
                val badgeColor = when (item.mediaType) {
                    TmdbMediaType.TV -> Color(0xFF1E88E5).copy(alpha = 0.88f)
                    TmdbMediaType.PERSON -> Color(0xFF6D4C41).copy(alpha = 0.88f)
                    else -> Color.Black.copy(alpha = 0.72f)
                }
                Text(
                    text = item.badgeLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeColor)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (item.rating > 0.0 && item.mediaType != TmdbMediaType.PERSON) {
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Star, contentDescription = null, tint = Gold, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "%.1f".format(item.rating),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 13.sp,
            color = TextMain,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = buildString {
            item.year?.let { append(it) }
            if (item.badgeLabel.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(item.badgeLabel)
            }
        }
        if (meta.isNotBlank()) {
            Text(
                text = meta,
                fontSize = 11.sp,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TmdbSectionRow(
    title: String,
    items: List<TmdbCatalogCard>,
    onItem: (TmdbContentRef) -> Unit,
    onMore: (() -> Unit)? = null,
) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .let { if (onMore != null) it.clickable(onClick = onMore) else it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = TextMain,
                modifier = Modifier.weight(1f),
            )
            if (onMore != null) {
                Text("Ver más", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Accent)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { it.stableKey }) { item ->
                TmdbPosterCard(item = item, onClick = onItem)
            }
        }
    }
}

@Composable
fun TmdbPosterGrid(
    items: List<TmdbCatalogCard>,
    onItem: (TmdbContentRef) -> Unit,
    modifier: Modifier = Modifier,
    loadingMore: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
) {
    val grid = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            items.isNotEmpty() && last >= items.size - 6
        }
    }
    LaunchedEffect(nearEnd, items.size) {
        if (nearEnd) onLoadMore?.invoke()
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(112.dp),
        state = grid,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier,
    ) {
        items(items, key = { it.stableKey }) { item ->
            TmdbPosterCard(item = item, onClick = onItem, width = null)
        }
        if (loadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp), color = Accent)
                }
            }
        }
    }
}
