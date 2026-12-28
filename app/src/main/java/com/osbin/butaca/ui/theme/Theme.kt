package com.osbin.butaca.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.osbin.butaca.R
import com.osbin.butaca.data.AppSettings
import com.osbin.butaca.data.ThemeMode

/* ------------------------------------------------------------------
 * Paleta dinámica: se calcula a partir del color de acento que elige
 * el usuario y del modo claro / oscuro. Toda la app lee de aquí.
 * ------------------------------------------------------------------ */
@Immutable
data class ButacaColors(
    val accent: Color,
    val accent2: Color,
    val bg: Color,
    val surface1: Color,
    val surface2: Color,
    val textMain: Color,
    val textMuted: Color,
    val line: Color,
    val gold: Color,
    val onAccent: Color,
    val isDark: Boolean,
)

val LocalButacaColors = staticCompositionLocalOf { buildColors(Color(0xFFE50914), dark = true, amoled = false) }

/** Segundo color del degradado: el mismo tono girado un poco hacia el rojo/rosa */
fun companionOf(accent: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(), hsv)
    hsv[0] = (hsv[0] - 22f + 360f) % 360f
    hsv[1] = (hsv[1] * 1.05f).coerceAtMost(1f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun luminance(c: Color) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

fun buildColors(accent: Color, dark: Boolean, amoled: Boolean): ButacaColors {
    val onAccent = if (luminance(accent) > 0.62f) Color(0xFF16120F) else Color.White
    return if (dark) ButacaColors(
        accent = accent,
        accent2 = companionOf(accent),
        bg = if (amoled) Color.Black else lerp(Color(0xFF0E0D0C), accent, 0.05f),
        surface1 = if (amoled) lerp(Color(0xFF0B0B0B), accent, 0.05f) else lerp(Color(0xFF181614), accent, 0.06f),
        surface2 = if (amoled) lerp(Color(0xFF151515), accent, 0.07f) else lerp(Color(0xFF24211E), accent, 0.08f),
        textMain = Color(0xFFF7F2EC),
        textMuted = lerp(Color(0xFFA9A29B), accent, 0.10f),
        line = Color(0x1CFFFFFF),
        gold = Color(0xFFFFC757),
        onAccent = onAccent,
        isDark = true,
    ) else ButacaColors(
        accent = accent,
        accent2 = companionOf(accent),
        bg = lerp(Color(0xFFFAF8F6), accent, 0.035f),
        surface1 = lerp(Color.White, accent, 0.03f),
        surface2 = lerp(Color(0xFFEFECE9), accent, 0.07f),
        textMain = Color(0xFF17130F),
        textMuted = lerp(Color(0xFF6D665F), accent, 0.08f),
        line = Color(0x16000000),
        gold = Color(0xFFD99A00),
        onAccent = onAccent,
        isDark = false,
    )
}

/* Accesos cortos que usa toda la app (antes eran constantes fijas) */
val Accent: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.accent
val Accent2: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.accent2
val Bg: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.bg
val Surface1: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.surface1
val Surface2: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.surface2
val TextMain: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.textMain
val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.textMuted
val Gold: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.gold
val Line: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.line
val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalButacaColors.current.onAccent
val IsDarkTheme: Boolean @Composable @ReadOnlyComposable get() = LocalButacaColors.current.isDark
val AccentGradient: Brush @Composable @ReadOnlyComposable get() = LocalButacaColors.current.let { Brush.linearGradient(listOf(it.accent, it.accent2)) }
val WarmGlow: Brush @Composable @ReadOnlyComposable get() = LocalButacaColors.current.let { Brush.radialGradient(listOf(it.accent.copy(alpha = .22f), Color.Transparent)) }

/* Paleta para elegir en Ajustes */
data class NamedColor(val name: String, val color: Color)

val AccentChoices = listOf(
    NamedColor("Rojo Nexus", Color(0xFFE50914)),
    NamedColor("Naranja", Color(0xFFFF7A2F)),
    NamedColor("Mandarina", Color(0xFFFF9500)),
    NamedColor("Ámbar", Color(0xFFFFB300)),
    NamedColor("Dorado", Color(0xFFE6B422)),
    NamedColor("Coral", Color(0xFFFF6B6B)),
    NamedColor("Cereza", Color(0xFFD7263D)),
    NamedColor("Frambuesa", Color(0xFFE91E63)),
    NamedColor("Rosa chicle", Color(0xFFFF4FA3)),
    NamedColor("Fucsia", Color(0xFFD62AD0)),
    NamedColor("Orquídea", Color(0xFFB05CFF)),
    NamedColor("Violeta", Color(0xFF8B5CF6)),
    NamedColor("Uva", Color(0xFF6D28D9)),
    NamedColor("Índigo", Color(0xFF5B5BF7)),
    NamedColor("Azul rey", Color(0xFF2563EB)),
    NamedColor("Azul cielo", Color(0xFF3BA3FF)),
    NamedColor("Celeste", Color(0xFF00B4FF)),
    NamedColor("Cian", Color(0xFF00C2D1)),
    NamedColor("Turquesa", Color(0xFF14B8A6)),
    NamedColor("Jade", Color(0xFF10B981)),
    NamedColor("Esmeralda", Color(0xFF16A34A)),
    NamedColor("Lima", Color(0xFF84CC16)),
    NamedColor("Oliva", Color(0xFF8A9A2B)),
    NamedColor("Arena", Color(0xFFC8A27A)),
    NamedColor("Canela", Color(0xFFB8673A)),
    NamedColor("Chocolate", Color(0xFF8B5A3C)),
    NamedColor("Pizarra", Color(0xFF64748B)),
    NamedColor("Grafito", Color(0xFF9CA3AF)),
)

val Jakarta = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal),
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold),
    Font(R.font.jakarta_extrabold, FontWeight.ExtraBold),
)

private fun t(weight: FontWeight, size: Int, line: Int? = null, spacing: Double = 0.0) = TextStyle(
    fontFamily = Jakarta, fontWeight = weight, fontSize = size.sp,
    lineHeight = (line ?: (size + 6)).sp, letterSpacing = spacing.sp,
)

private val Type = Typography(
    displaySmall = t(FontWeight.ExtraBold, 34, 38, -1.0),
    headlineLarge = t(FontWeight.ExtraBold, 32, 36, -0.8),
    headlineMedium = t(FontWeight.ExtraBold, 26, 30, -0.6),
    headlineSmall = t(FontWeight.ExtraBold, 22, 28, -0.4),
    titleLarge = t(FontWeight.ExtraBold, 19, 24, -0.3),
    titleMedium = t(FontWeight.Bold, 16),
    titleSmall = t(FontWeight.Bold, 14),
    bodyLarge = t(FontWeight.Normal, 15, 23),
    bodyMedium = t(FontWeight.Normal, 14, 20),
    bodySmall = t(FontWeight.Medium, 12, 16),
    labelLarge = t(FontWeight.Bold, 14),
    labelMedium = t(FontWeight.SemiBold, 12),
    labelSmall = t(FontWeight.SemiBold, 11),
)

/** Decide si va oscuro según el ajuste del usuario */
@Composable
fun resolveDark(settings: AppSettings): Boolean = when (settings.themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Color de acento real (el elegido o el de Material You en Android 12+) */
@Composable
fun resolveAccent(settings: AppSettings): Color {
    val context = LocalContext.current
    return if (settings.useSystemAccent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        remember(context) { dynamicDarkColorScheme(context).primary }
    } else Color(settings.accentArgb)
}

@Composable
fun ButacaTheme(settings: AppSettings = AppSettings(), content: @Composable () -> Unit) {
    val dark = resolveDark(settings)
    val accent = resolveAccent(settings)
    val c = remember(accent, dark, settings.amoled) { buildColors(accent, dark, settings.amoled && dark) }

    val scheme = if (dark) darkColorScheme(
        primary = c.accent, onPrimary = c.onAccent, secondary = c.accent2,
        background = c.bg, onBackground = c.textMain, surface = c.surface1, onSurface = c.textMain,
        surfaceVariant = c.surface2, onSurfaceVariant = c.textMuted, surfaceContainer = c.surface1,
        surfaceContainerHigh = c.surface2, surfaceContainerHighest = c.surface2, outline = c.line,
        secondaryContainer = c.accent.copy(alpha = .2f), onSecondaryContainer = c.textMain,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, secondary = c.accent2,
        background = c.bg, onBackground = c.textMain, surface = c.surface1, onSurface = c.textMain,
        surfaceVariant = c.surface2, onSurfaceVariant = c.textMuted, surfaceContainer = c.surface1,
        surfaceContainerHigh = c.surface2, surfaceContainerHighest = c.surface2, outline = c.line,
        secondaryContainer = c.accent.copy(alpha = .16f), onSecondaryContainer = c.textMain,
    )
    CompositionLocalProvider(LocalButacaColors provides c) {
        MaterialTheme(colorScheme = scheme, typography = Type, content = content)
    }
}
