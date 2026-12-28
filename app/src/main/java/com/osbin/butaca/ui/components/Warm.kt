package com.osbin.butaca.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.osbin.butaca.data.Genre
import com.osbin.butaca.data.ItemSummary
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.theme.Jakarta
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.TextMuted
import java.util.Calendar

/** Botón principal con degradado naranja → coral */
@Composable
fun GradientButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .alpha(if (enabled) 1f else .45f)
            .shadow(if (enabled) 14.dp else 0.dp, RoundedCornerShape(50), ambientColor = Accent, spotColor = Accent)
            .clip(RoundedCornerShape(50))
            .background(AccentGradient)
            .pressScale { if (enabled) onClick() }
            .padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Botón secundario translúcido */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onImage: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    // Sobre una imagen: cristal claro. Sobre el fondo de la app: superficie del tema
    val bg = if (onImage) Color(0x2EFFFFFF) else com.osbin.butaca.ui.theme.Surface2
    val border = if (onImage) Color(0x40FFFFFF) else Line
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(50))
            .pressScale(onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Buenos días"
    in 12..18 -> "Buenas tardes"
    else -> "Buenas noches"
}

/** Tarjeta de bienvenida con chips de géneros */
@Composable
fun WelcomeCard(genres: List<Genre>, onGenre: (Genre) -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Accent.copy(alpha = .16f), com.osbin.butaca.ui.theme.Accent2.copy(alpha = .07f), Color.Transparent)
                )
            )
            .border(1.dp, Line, RoundedCornerShape(24.dp))
            .padding(vertical = 18.dp),
    ) {
        Text("${greeting()} 👋", color = TextMuted, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 18.dp))
        Text("¿Qué vemos hoy?", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 18.dp))
        if (genres.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 14.dp),
            ) {
                items(genres, key = { it.slug }) { g ->
                    Text(
                        g.name,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(com.osbin.butaca.ui.theme.Surface2)
                            .border(1.dp, Line, RoundedCornerShape(50))
                            .pressScale { onGenre(g) }
                            .padding(horizontal = 15.dp, vertical = 8.dp),
                        fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

/** Top 10 con números grandes contorneados */
@Composable
fun Top10Row(items: List<ItemSummary>, onItem: (ItemSummary) -> Unit) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(
            "🔥 Top 10 de la casa",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(items, key = { _, it -> it.id }) { i, item ->
                Box {
                    Text(
                        "${i + 1}",
                        style = TextStyle(
                            fontFamily = Jakarta,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 112.sp,
                            lineHeight = 112.sp,
                            letterSpacing = (-6).sp,
                            brush = AccentGradient,
                            drawStyle = Stroke(width = 7f),
                        ),
                        // pegado al borde inferior del póster (debajo quedan título y año)
                        modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 22.dp),
                    )
                    PosterCard(item, onClick = { onItem(item) }, width = 118.dp, modifier = Modifier.padding(start = 52.dp, end = 6.dp))
                }
            }
        }
    }
}

@Composable
fun WarmDivider() {
    Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(50)).background(AccentGradient))
}
