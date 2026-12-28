package com.osbin.butaca.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.AccentGradient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.linarez.nexusfilm.provider.MediaItem
import com.osbin.butaca.data.ContinueWatchingEntry
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.data.typeLabel
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Gold
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted

@Composable
fun NetImage(url: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(300).build(),
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier.background(Surface2),
    )
}

/** Escala a 0.96 al presionar */
@Composable
fun Modifier.pressScale(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.96f else 1f, label = "press")
    return this.scale(s).clickable(interactionSource = source, indication = null, onClick = onClick)
}

@Composable
fun PosterCard(item: ItemSummary, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp? = 120.dp) {
    Column(modifier = (if (width != null) modifier.width(width) else modifier).pressScale(onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(10.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, Line, RoundedCornerShape(16.dp))
        ) {
            NetImage(item.poster, Modifier.fillMaxSize())
            if (item.quality.isNotBlank()) {
                GradientTag(item.quality, Modifier.align(Alignment.TopStart).padding(7.dp))
            }
            if (item.rating > 0) {
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = .65f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Star, null, tint = Gold, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(String.format("%.1f", item.rating), color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(item.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(item.year.takeIf { it > 0 }?.toString(), typeLabel(item.type)).joinToString(" · "),
            color = TextMuted, fontSize = 12.sp, maxLines = 1,
        )
    }
}

@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = com.osbin.butaca.ui.theme.OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
    )
}

@Composable
fun GradientTag(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(AccentGradient)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        color = com.osbin.butaca.ui.theme.OnAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
    )
}

@Composable
fun SectionRow(
    title: String,
    items: List<ItemSummary>,
    onItem: (ItemSummary) -> Unit,
    onMore: (() -> Unit)? = null,
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Box(Modifier.padding(start = 7.dp).size(7.dp).clip(RoundedCornerShape(50)).background(Accent))
            Spacer(Modifier.weight(1f))
            if (onMore != null) {
                Row(Modifier.clickable(onClick = onMore), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ver todo", color = TextMuted, fontSize = 13.sp)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextMuted)
                }
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { it.id }) { PosterCard(it, onClick = { onItem(it) }) }
        }
    }
}

@Composable
fun shimmerBrush(): Brush {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(
        0f, 1000f,
        infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "x",
    )
    return Brush.linearGradient(
        listOf(Surface2, Surface2.copy(alpha = .4f), Surface2),
        start = Offset(x - 300f, 0f), end = Offset(x, 300f),
    )
}

@Composable
fun SkeletonBox(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(shimmerBrush()))
}

@Composable
fun SkeletonRow() {
    Column(Modifier.padding(16.dp)) {
        SkeletonBox(Modifier.width(160.dp).height(22.dp))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(4) { SkeletonBox(Modifier.width(120.dp).aspectRatio(2f / 3f)) }
        }
    }
}

@Composable
fun ErrorView(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.CloudOff, null, tint = TextMuted, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(message, color = TextMuted)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Reintentar") }
    }
}

@Composable
fun EmptyView(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = TextMuted)
    }
}

val BottomFade = Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF120E0B)))

@Composable
fun ContinueWatchingRow(
    entries: List<ContinueWatchingEntry>,
    onClick: (ContinueWatchingEntry) -> Unit,
    onOptions: (ContinueWatchingEntry) -> Unit,
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Seguir viendo", style = MaterialTheme.typography.titleLarge)
            Box(Modifier.padding(start = 7.dp).size(7.dp).clip(RoundedCornerShape(50)).background(Accent))
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(entries, key = { it.slug }) { entry ->
                ContinueWatchingCard(
                    entry = entry,
                    onClick = { onClick(entry) },
                    onLongClick = { onOptions(entry) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueWatchingCard(
    entry: ContinueWatchingEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .width(214.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .shadow(10.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, Line, RoundedCornerShape(14.dp))
        ) {
            NetImage(entry.poster, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.58f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
            IconButton(
                onClick = onLongClick,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(28.dp)
                    .background(Color.Black.copy(alpha = 0.48f), CircleShape),
            ) {
                Icon(Icons.Filled.MoreVert, "Opciones", tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.White.copy(alpha = 0.28f))
                    .align(Alignment.BottomCenter)
            ) {
                val frac = entry.progressFraction.let { if (it > 0f) it.coerceAtLeast(0.04f) else 0f }
                if (frac > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(frac)
                            .fillMaxHeight()
                            .background(Accent)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(entry.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(entry.subtitleLabel(), color = TextMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ContinueWatchingOptionsDialog(
    entry: ContinueWatchingEntry,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onGoToDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Surface1,
            modifier = Modifier.fillMaxWidth().border(1.dp, Line, RoundedCornerShape(22.dp)),
        ) {
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                Text(entry.title, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(entry.subtitleLabel(), color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(18.dp))

                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onPlay).padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Accent)
                    Spacer(Modifier.width(14.dp))
                    Text("Reproducir ahora", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }

                val goToLabel = when {
                    entry.type.equals("anime", true) -> "Ir al anime"
                    entry.isSeriesLike -> "Ir a la serie"
                    else -> "Ir a la película"
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onGoToDetails).padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Info, null, tint = TextMain)
                    Spacer(Modifier.width(14.dp))
                    Text(goToLabel, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }

                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onDelete).padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Delete, null, tint = Color(0xFFEF5350))
                    Spacer(Modifier.width(14.dp))
                    Text("Borrar de seguir viendo", color = Color(0xFFEF5350), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    "Cerrar",
                    color = TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(8.dp),
                )
            }
        }
    }
}

@Composable
fun ProviderMediaCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp? = 120.dp) {
    Column(modifier = (if (width != null) modifier.width(width) else modifier).pressScale(onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(10.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, Line, RoundedCornerShape(16.dp))
        ) {
            NetImage(item.posterUrl, Modifier.fillMaxSize())
            GradientTag(if (item.isSeries) "Serie" else "Película", Modifier.align(Alignment.TopStart).padding(7.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(item.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ProviderSectionRow(
    title: String,
    items: List<MediaItem>,
    onItem: (MediaItem) -> Unit,
    onMore: (() -> Unit)? = null,
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Box(Modifier.padding(start = 7.dp).size(7.dp).clip(RoundedCornerShape(50)).background(Accent))
            Spacer(Modifier.weight(1f))
            if (onMore != null) {
                Row(Modifier.clickable(onClick = onMore), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ver todo", color = TextMuted, fontSize = 13.sp)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextMuted)
                }
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { it.url }) { ProviderMediaCard(it, onClick = { onItem(it) }) }
        }
    }
}
