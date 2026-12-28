package com.osbin.butaca.ui.settings

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.AppSettings
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import com.osbin.butaca.data.ThemeMode
import com.osbin.butaca.ui.components.pressScale
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.AccentChoices
import com.osbin.butaca.ui.theme.AccentGradient
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Gold
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val store by lazy { ButacaApp.instance.settings }
    val providerManager by lazy { ButacaApp.instance.providers }
    val context = LocalContext.current
    val s by remember { ButacaApp.settingsFlow() }.collectAsState(initial = AppSettings())
    val providers by remember { providerManager.providers }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var customOpen by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding(),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", tint = TextMain) }
            Text("Ajustes", style = MaterialTheme.typography.headlineMedium, color = TextMain)
        }

        PreviewCard()

        // ---------------- Modo
        SectionTitle("Apariencia")
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface1)
                .border(1.dp, Line, RoundedCornerShape(18.dp)).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            ModeOption("Sistema", Icons.Filled.PhoneAndroid, s.themeMode == ThemeMode.SYSTEM, Modifier.weight(1f)) { scope.launch { store.setMode(ThemeMode.SYSTEM) } }
            ModeOption("Claro", Icons.Filled.LightMode, s.themeMode == ThemeMode.LIGHT, Modifier.weight(1f)) { scope.launch { store.setMode(ThemeMode.LIGHT) } }
            ModeOption("Oscuro", Icons.Filled.DarkMode, s.themeMode == ThemeMode.DARK, Modifier.weight(1f)) { scope.launch { store.setMode(ThemeMode.DARK) } }
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow("Negro puro (AMOLED)", "En modo oscuro usa negro total; ahorra batería en pantallas OLED", s.amoled) {
            scope.launch { store.setAmoled(it) }
        }

        // ---------------- Color
        SectionTitle("Color de la app")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow("Usar el color de mi celular", "Toma el color de tu fondo de pantalla (Material You)", s.useSystemAccent) {
                scope.launch { store.setSystemAccent(it) }
            }
            Spacer(Modifier.height(6.dp))
        }
        val selected = if (s.useSystemAccent) null else s.accentArgb
        FlowRow(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            maxItemsInEachRow = 7,
        ) {
            AccentChoices.forEach { c ->
                Swatch(c.color, selected?.and(0xFFFFFFFFL) == argbOf(c.color)) {
                    scope.launch { store.setAccent(c.color.toArgb().toLong()) }
                }
            }
            // Color libre
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                    .pressScale { customOpen = !customOpen },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Colorize, "Color libre", tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
        Text(
            AccentChoices.firstOrNull { argbOf(it.color) == s.accentArgb.and(0xFFFFFFFFL) && !s.useSystemAccent }?.name
                ?: if (s.useSystemAccent) "Color del sistema" else "Color personalizado",
            color = TextMuted, fontSize = 13.sp,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp),
        )
        if (customOpen) {
            CustomColorPicker(Color(s.accentArgb)) { scope.launch { store.setAccent(it.toArgb().toLong()) } }
        }

        // ---------------- Reproductor
        SectionTitle("Reproductor")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Saltar", color = TextMain, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp))
            listOf(5, 10, 15, 30).forEach { sec ->
                val on = s.playerSkipSeconds == sec
                Text(
                    "${sec}s",
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (on) AccentGradient else Brush.linearGradient(listOf(Surface2, Surface2)))
                        .pressScale { scope.launch { store.setSkip(sec) } }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    color = if (on) OnAccent else TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow("Girar a horizontal al reproducir", "Pone el video en pantalla completa automáticamente", s.playerAutoRotate) {
            scope.launch { store.setAutoRotate(it) }
        }
        Spacer(Modifier.height(8.dp))
        ChipRow("Velocidad", listOf(0.75f to "0.75x", 1f to "1x", 1.25f to "1.25x", 1.5f to "1.5x"), s.defaultSpeed) {
            scope.launch { store.setDefaultSpeed(it) }
        }
        Spacer(Modifier.height(8.dp))
        ChipRow("Al reanudar", listOf(0 to "No retroceder", 3 to "-3s", 5 to "-5s", 10 to "-10s"), s.rewindOnResume) {
            scope.launch { store.setRewindOnResume(it) }
        }
        Text(
            "Si pausaste más de 5 segundos, al darle play retrocede un poquito para que no pierdas el hilo.",
            color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        val activity = remember(context) { context.findActivityForPip() }
        if (activity != null && com.osbin.butaca.ui.player.supportsPipOf(activity)) {
            SwitchRow("Ventana flotante al salir", "Si salís de la app mientras ves algo, sigue en una ventanita (PiP)", s.autoPip) {
                scope.launch { store.setAutoPip(it) }
            }
            Spacer(Modifier.height(8.dp))
        }
        SwitchRow("Ahorro de datos", "Con datos móviles el video va como máximo en 480p", s.dataSaver) {
            scope.launch { store.setDataSaver(it) }
        }

        // ---------------- Series
        SectionTitle("Series")
        SwitchRow("Siguiente capítulo automático", "Al terminar un capítulo empieza el que sigue", s.autoplayNext) {
            scope.launch { store.setAutoplayNext(it) }
        }
        if (s.autoplayNext) {
            Spacer(Modifier.height(8.dp))
            ChipRow("Esperar", listOf(0 to "Nada", 5 to "5s", 8 to "8s", 15 to "15s"), s.autoplayCountdown) {
                scope.launch { store.setAutoplayCountdown(it) }
            }
            Spacer(Modifier.height(8.dp))
            ChipRow("¿Seguís viendo?", listOf(0 to "Nunca", 2 to "2 caps", 3 to "3 caps", 5 to "5 caps"), s.stillWatchingAfter) {
                scope.launch { store.setStillWatchingAfter(it) }
            }
            Text(
                "Pregunta si seguís ahí después de varios capítulos seguidos sin tocar el teléfono (para no gastar datos si te dormiste).",
                color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            )
        }

        // ---------------- Subtítulos
        SectionTitle("Subtítulos")
        SubtitlePreview(s.subSize, s.subColor, s.subBg)
        Spacer(Modifier.height(10.dp))
        ChipRow("Tamaño", com.osbin.butaca.ui.player.PlayerExtras.SubSizeLabels.mapIndexed { i, l -> i to l }, s.subSize) {
            scope.launch { store.setSubSize(it) }
        }
        Spacer(Modifier.height(8.dp))
        ChipRow("Color", com.osbin.butaca.ui.player.PlayerExtras.SubColorLabels.mapIndexed { i, l -> i to l }, s.subColor) {
            scope.launch { store.setSubColor(it) }
        }
        Spacer(Modifier.height(8.dp))
        ChipRow("Fondo", com.osbin.butaca.ui.player.PlayerExtras.SubBgLabels.mapIndexed { i, l -> i to l }, s.subBg) {
            scope.launch { store.setSubBg(it) }
        }

        // ---------------- Almacenamiento
        SectionTitle("Almacenamiento")
        var cacheMb by remember { mutableStateOf<Long?>(null) }
        androidx.compose.runtime.LaunchedEffect(Unit) { cacheMb = imageCacheBytes(context) / (1024 * 1024) }
        ActionRow(
            "Borrar caché de imágenes",
            "Pósters y fondos guardados" + (cacheMb?.let { " · $it MB" } ?: ""),
        ) {
            scope.launch {
                clearImageCache(context)
                cacheMb = imageCacheBytes(context) / (1024 * 1024)
                Toast.makeText(context, "Caché borrada", Toast.LENGTH_SHORT).show()
            }
        }
        Spacer(Modifier.height(8.dp))
        var confirmContinue by remember { mutableStateOf(false) }
        ActionRow("Vaciar \"Seguir viendo\"", "Quita todo de la fila de Inicio (lo marcado como visto se queda)") { confirmContinue = true }
        if (confirmContinue) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmContinue = false },
                title = { Text("¿Vaciar \"Seguir viendo\"?") },
                text = { Text("Se quita la fila de Inicio. No se puede deshacer.") },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        confirmContinue = false
                        scope.launch { runCatching { ButacaApp.instance.continueWatching.clear() } }
                        Toast.makeText(context, "Listo", Toast.LENGTH_SHORT).show()
                    }) { Text("Vaciar") }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmContinue = false }) { Text("Cancelar") } },
            )
        }

        // ---------------- Proveedores (Películas/Series TMDB + Anime independiente)
        val contentProviders = providers
            .filter { it.type == ProviderManager.TYPE_CONTENT }
            .sortedBy { it.priority }
        val animeProviders = providers
            .filter { it.type == ProviderManager.TYPE_ANIME }
            .sortedBy { it.priority }
        val diagnostics by ButacaApp.instance.providerDiagnostics.states.collectAsState()

        SectionTitle("Administración de proveedores")
        Text(
            "TMDB funciona como catálogo principal. Activa, desactiva y ordena la prioridad de los proveedores de reproducción; WordPress es opcional.",
            color = TextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            contentProviders.forEachIndexed { idx, cfg ->
                ContentProviderAdminCard(
                    cfg = cfg,
                    diagnostic = diagnostics[cfg.id],
                    canMoveUp = idx > 0,
                    canMoveDown = idx < contentProviders.lastIndex,
                    onMoveUp = {
                        scope.launch {
                            providerManager.setProviderPriority(cfg.id, cfg.priority - 1)
                            ButacaApp.instance.searchEngine.clearCache()
                        }
                    },
                    onMoveDown = {
                        scope.launch {
                            providerManager.setProviderPriority(cfg.id, cfg.priority + 1)
                            ButacaApp.instance.searchEngine.clearCache()
                        }
                    },
                    onCheck = {
                        scope.launch {
                            ButacaApp.instance.providerDiagnostics.checkProvider(
                                cfg = cfg,
                                api = ButacaApp.instance.api,
                                providerManager = providerManager,
                            )
                        }
                    },
                    onToggle = {
                        scope.launch {
                            providerManager.toggleProvider(cfg.id).onSuccess {
                                ButacaApp.instance.searchEngine.clearCache()
                            }.onFailure {
                                Toast.makeText(context, "Error: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onUpdate = if (cfg.isBuiltIn) null else {
                        {
                            Toast.makeText(context, "Actualizando ${cfg.name}...", Toast.LENGTH_SHORT).show()
                            scope.launch {
                                val res = providerManager.updateProvider(cfg.id)
                                Toast.makeText(
                                    context,
                                    if (res.isSuccess) "${cfg.name} actualizado" else "Error: ${res.exceptionOrNull()?.message}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                )
            }
        }

        SectionTitle("Proveedores de Anime")
        Text(
            "El primer proveedor de anime se activa automáticamente para el apartado de Anime.",
            color = TextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            animeProviders.forEach { cfg ->
                ProviderRow(
                    cfg = cfg,
                    onToggle = {
                        scope.launch {
                            providerManager.toggleProvider(cfg.id).onFailure {
                                Toast.makeText(context, "Error: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onUpdate = {
                        Toast.makeText(context, "Actualizando ${cfg.name}...", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            val res = providerManager.updateProvider(cfg.id)
                            Toast.makeText(
                                context,
                                if (res.isSuccess) "${cfg.name} actualizado" else "Error: ${res.exceptionOrNull()?.message}",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
            }
        }
        // ---------------- Actualizaciones
        SectionTitle("Actualizaciones")
        val updateState by com.osbin.butaca.update.AppUpdateManager.state.collectAsState()
        val updateSubtitle = when (val st = updateState) {
            com.osbin.butaca.update.UpdateState.Checking -> "Buscando actualizaciones en GitHub..."
            com.osbin.butaca.update.UpdateState.UpToDate -> "Versión actual: v${com.osbin.butaca.BuildConfig.VERSION_NAME} (al día)"
            is com.osbin.butaca.update.UpdateState.Available -> "Nueva versión ${st.release.tagName} disponible"
            is com.osbin.butaca.update.UpdateState.Downloading -> "Descargando ${st.release.tagName} (${st.progressPercent}%)..."
            is com.osbin.butaca.update.UpdateState.ReadyToInstall -> "Lista para instalar: ${st.release.tagName}"
            is com.osbin.butaca.update.UpdateState.Error -> "Versión actual: v${com.osbin.butaca.BuildConfig.VERSION_NAME} · Tocá para reintentar"
            else -> "Versión actual: v${com.osbin.butaca.BuildConfig.VERSION_NAME} (código ${com.osbin.butaca.BuildConfig.VERSION_CODE})"
        }
        ActionRow(
            title = "Verificar versión de la app",
            subtitle = updateSubtitle,
            onClick = {
                when (updateState) {
                    is com.osbin.butaca.update.UpdateState.Available,
                    is com.osbin.butaca.update.UpdateState.Downloading,
                    is com.osbin.butaca.update.UpdateState.ReadyToInstall -> com.osbin.butaca.update.AppUpdateManager.openDialog()
                    else -> com.osbin.butaca.update.AppUpdateManager.checkForUpdates(context, manual = true)
                }
            },
        )
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(), color = Accent, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 20.dp, top = 26.dp, bottom = 10.dp),
    )
}

@Composable
private fun ModeOption(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Accent else Color.Transparent, label = "mode")
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(bg).pressScale(onClick).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (selected) OnAccent else TextMuted)
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (selected) OnAccent else TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextMain, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextMuted, fontSize = 12.sp)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
        )
    }
}

@Composable
private fun Swatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1.12f else 1f, label = "sw")
    Box(
        Modifier
            .size(38.dp * scale)
            .shadow(if (selected) 10.dp else 0.dp, CircleShape, ambientColor = color, spotColor = color)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(color, com.osbin.butaca.ui.theme.companionOf(color))))
            .border(if (selected) 3.dp else 0.dp, if (selected) TextMain else Color.Transparent, CircleShape)
            .pressScale(onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/** Vista previa en vivo de cómo queda la app con los colores elegidos */
@Composable
private fun PreviewCard() {
    Row(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Accent.copy(alpha = .22f), Surface1, Surface1)))
            .border(1.dp, Line, RoundedCornerShape(24.dp)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(70.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(Accent, com.osbin.butaca.ui.theme.Accent2, Color.Black.copy(alpha = .8f)))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Así se ve tu app", color = TextMain, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Star, null, tint = Gold, modifier = Modifier.size(14.dp))
                Text(" 8.7  ·  2025  ·  HD", color = TextMuted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "▶ Reproducir", color = OnAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentGradient).padding(horizontal = 12.dp, vertical = 7.dp),
                )
                Text(
                    "+ Mi lista", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Surface2).padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

/** Selector libre: barra de tono + cuadro de saturación / brillo */
@Composable
private fun CustomColorPicker(initial: Color, onPick: (Color) -> Unit) {
    val hsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2].coerceAtLeast(0.35f)) }
    fun current() = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
    val density = LocalDensity.current

    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(20.dp)).padding(16.dp),
    ) {
        // Cuadro saturación (x) / brillo (y)
        BoxWithConstraints(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp))) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            fun update(o: Offset) {
                sat = (o.x / w).coerceIn(0f, 1f)
                value = (1f - o.y / h).coerceIn(0.2f, 1f)
                onPick(current())
            }
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { update(it) } }
                    .pointerInput(Unit) { detectDragGestures { change, _ -> update(change.position) } },
            ) {
                val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            }
            val knobX = with(density) { (sat * w).toDp() - 11.dp }
            val knobY = with(density) { ((1f - value) * h).toDp() - 11.dp }
            Box(
                Modifier.offset(knobX, knobY).size(22.dp).clip(CircleShape).background(current())
                    .border(3.dp, Color.White, CircleShape),
            )
        }
        Spacer(Modifier.height(14.dp))
        // Barra de tono
        BoxWithConstraints(Modifier.fillMaxWidth().height(28.dp)) {
            val w = constraints.maxWidth.toFloat()
            fun update(x: Float) { hue = (x / w * 360f).coerceIn(0f, 359.9f); onPick(current()) }
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }))
                    .pointerInput(Unit) { detectTapGestures { update(it.x) } }
                    .pointerInput(Unit) { detectDragGestures { change, _ -> update(change.position.x) } },
            )
            val knob = with(density) { (hue / 360f * w).toDp() - 14.dp }
            Box(
                Modifier.offset(x = knob).size(28.dp).clip(CircleShape)
                    .background(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f))))
                    .border(3.dp, Color.White, CircleShape),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("Arrastra para crear tu propio color", color = TextMuted, fontSize = 12.sp)
    }
}

@Composable
private fun ContentProviderAdminCard(
    cfg: ProviderConfig,
    diagnostic: com.osbin.butaca.data.sources.ProviderDiagnostic?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onCheck: () -> Unit,
    onToggle: () -> Unit,
    onUpdate: (() -> Unit)?,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "#${cfg.priority} · ${cfg.name}",
                    color = TextMain,
                    fontWeight = FontWeight.Bold,
                )
                val activeLabel = if (cfg.isActive) "Activo" else "Desactivado"
                val installLabel = if (cfg.isBuiltIn) "Integrado" else if (cfg.isDownloaded) "Instalado" else "Pendiente de descarga"
                Text(
                    "$activeLabel · $installLabel",
                    color = if (cfg.isActive) Accent else TextMuted,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = cfg.isActive,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
            )
        }

        if (diagnostic != null) {
            val connText = when {
                diagnostic.checking -> "Comprobando conexión y disponibilidad..."
                diagnostic.statusMessage.isNotBlank() -> diagnostic.statusMessage
                else -> ""
            }
            if (connText.isNotBlank()) {
                val color = when {
                    diagnostic.checking -> TextMuted
                    diagnostic.connected == true && diagnostic.contentAvailable == true -> Color(0xFF4CAF50)
                    diagnostic.connected == false -> Color(0xFFEF5350)
                    else -> TextMuted
                }
                Text(connText, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            if (!diagnostic.errorMessage.isNullOrBlank()) {
                Text("Error: ${diagnostic.errorMessage}", color = Color(0xFFEF5350), fontSize = 11.sp)
            }
            if (diagnostic.lastCheckedMs > 0L) {
                val formatted = remember(diagnostic.lastCheckedMs) {
                    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                        .format(java.util.Date(diagnostic.lastCheckedMs))
                }
                Text(
                    "Última comprobación: $formatted (${diagnostic.latencyMs} ms)",
                    color = TextMuted,
                    fontSize = 11.sp,
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedButton(
                onClick = onCheck,
                enabled = diagnostic?.checking != true,
            ) {
                if (diagnostic?.checking == true) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = Accent, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.NetworkCheck, null, tint = Accent, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("Comprobar", color = TextMain, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                Icon(Icons.Filled.ArrowUpward, "Subir prioridad", tint = if (canMoveUp) TextMain else TextMuted.copy(alpha = 0.35f))
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                Icon(Icons.Filled.ArrowDownward, "Bajar prioridad", tint = if (canMoveDown) TextMain else TextMuted.copy(alpha = 0.35f))
            }
            if (onUpdate != null) {
                IconButton(onClick = onUpdate) {
                    Icon(Icons.Filled.Refresh, "Actualizar ${cfg.name}", tint = TextMuted)
                }
            }
        }
    }
}

@Composable
private fun ProviderRow(
    cfg: ProviderConfig,
    onToggle: () -> Unit,
    onUpdate: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(cfg.name, color = TextMain, fontWeight = FontWeight.Bold)
            Text(
                if (cfg.isDownloaded) "Instalado" else "Pendiente de descarga",
                color = TextMuted,
                fontSize = 12.sp,
            )
        }
        IconButton(onClick = onUpdate) {
            Icon(Icons.Filled.Refresh, "Actualizar ${cfg.name}", tint = TextMuted)
        }
        Switch(
            checked = cfg.isActive,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent),
        )
    }
}

private fun argbOf(c: Color): Long = c.toArgb().toLong() and 0xFFFFFFFFL

/** Fila de opciones en "pastillas" (como la de Saltar) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(label: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextMain, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(96.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, l) ->
                val on = v == selected
                Text(
                    l,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (on) AccentGradient else Brush.linearGradient(listOf(Surface2, Surface2)))
                        .pressScale { onPick(v) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    color = if (on) OnAccent else TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(16.dp)).pressScale(onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextMain, fontWeight = FontWeight.Bold)
            Text(subtitle, color = TextMuted, fontSize = 12.sp)
        }
        Icon(Icons.Filled.Refresh, null, tint = Accent)
    }
}

/** Vista previa de cómo se ven los subtítulos */
@Composable
private fun SubtitlePreview(size: Int, color: Int, bg: Int) {
    val fg = Color(com.osbin.butaca.ui.player.PlayerExtras.subtitleColor(color))
    val fontSize = (com.osbin.butaca.ui.player.PlayerExtras.subtitleFraction(size) * 300).sp
    Box(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(120.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B3A4A), Color(0xFF6B4A3A), Color(0xFF1A1414)))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val textBg = when (bg) { 1 -> Color.Black.copy(alpha = .6f); 2 -> Color.Black; else -> Color.Transparent }
        Text(
            "¿Y vos qué hacés aquí?",
            color = fg, fontSize = fontSize, fontWeight = FontWeight.SemiBold,
            style = if (bg == 0) MaterialTheme.typography.bodyLarge.copy(
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black, Offset(2f, 2f), 4f),
            ) else MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(bottom = 14.dp).background(textBg).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private fun android.content.Context.findActivityForPip(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}

private suspend fun imageCacheBytes(context: android.content.Context): Long = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching { coil.Coil.imageLoader(context).diskCache?.size ?: 0L }.getOrDefault(0L)
}

private suspend fun clearImageCache(context: android.content.Context) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching {
        val loader = coil.Coil.imageLoader(context)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }
}
