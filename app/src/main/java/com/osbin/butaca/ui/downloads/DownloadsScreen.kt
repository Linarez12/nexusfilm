package com.osbin.butaca.ui.downloads

import android.app.Application
import androidx.annotation.OptIn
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadService
import com.osbin.butaca.data.Playable
import com.osbin.butaca.download.ButacaDownloadService
import com.osbin.butaca.download.DownloadUtil
import com.osbin.butaca.ui.components.EmptyView
import com.osbin.butaca.ui.components.NetImage
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@OptIn(UnstableApi::class)
class DownloadsViewModel(application: Application) : AndroidViewModel(application) {
    private val _downloads = MutableStateFlow<List<Download>>(emptyList())
    val downloads: StateFlow<List<Download>> = _downloads.asStateFlow()

    private val downloadManager = DownloadUtil.getDownloadManager(application)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                refreshDownloads()
                delay(1000)
            }
        }
    }

    private suspend fun refreshDownloads() {
        runCatching {
            val cursor = downloadManager.downloadIndex.getDownloads()
            val list = mutableListOf<Download>()
            while (cursor.moveToNext()) {
                list.add(cursor.download)
            }
            cursor.close()
            withContext(Dispatchers.Main) {
                _downloads.value = list.sortedByDescending { it.startTimeMs }
            }
        }
    }

    fun removeDownload(id: String) {
        DownloadService.sendRemoveDownload(
            getApplication(),
            ButacaDownloadService::class.java,
            id,
            false,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onPlay: (Playable) -> Unit,
    vm: DownloadsViewModel = viewModel(),
) {
    val downloads by vm.downloads.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = TextMain)
            }
            Text(
                "Mis Descargas",
                style = MaterialTheme.typography.headlineMedium,
                color = TextMain,
                modifier = Modifier.weight(1f),
            )
            if (downloads.isNotEmpty()) {
                Icon(
                    Icons.Filled.DownloadDone,
                    null,
                    tint = Accent,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
        }

        if (downloads.isEmpty()) {
            EmptyView("No tienes descargas pendientes ni completadas")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(downloads, key = { it.request.id }) { download ->
                    DownloadItemCard(
                        download = download,
                        onDelete = { vm.removeDownload(download.request.id) },
                        onPlay = onPlay,
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun DownloadItemCard(
    download: Download,
    onDelete: () -> Unit,
    onPlay: (Playable) -> Unit,
) {
    val meta = runCatching {
        if (download.request.data.isNotEmpty()) {
            JSONObject(String(download.request.data, Charsets.UTF_8))
        } else null
    }.getOrNull()

    val title = meta?.optString("title").takeUnless { it.isNullOrBlank() } ?: "Video"
    val poster = meta?.optString("poster").orEmpty()
    val season = meta?.optString("season").takeUnless { it.isNullOrBlank() }
    val episode = meta?.optString("episode").takeUnless { it.isNullOrBlank() }
    val episodeTitle = meta?.optString("episodeTitle").takeUnless { it.isNullOrBlank() }
    val mimeType = meta?.optString("mimeType").takeUnless { it.isNullOrBlank() }
    val watchKey = meta?.optString("watchKey").orEmpty()
    val sourceUrl = meta?.optString("sourceUrl").orEmpty()

    val headersObj = meta?.optJSONObject("headers")
    val headers = buildMap {
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = headersObj.optString(k)
                if (v.isNotBlank()) put(k, v)
            }
        }
    }

    val isCompleted = download.state == Download.STATE_COMPLETED
    val isFailed = download.state == Download.STATE_FAILED
    val pct = download.percentDownloaded.coerceIn(0f, 100f)

    val bytes = download.bytesDownloaded
    val sizeLabel = when {
        bytes >= 1024L * 1024L * 1024L -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        bytes > 0L -> "$bytes B"
        else -> ""
    }

    val stateText = when (download.state) {
        Download.STATE_QUEUED -> "En cola..."
        Download.STATE_DOWNLOADING -> if (pct > 0f) "Descargando (${pct.toInt()}%)" else "Descargando..."
        Download.STATE_COMPLETED -> if (sizeLabel.isNotBlank()) "Disponible sin conexión · $sizeLabel" else "Disponible sin conexión"
        Download.STATE_FAILED -> "Error en la descarga"
        Download.STATE_STOPPED -> "Pausado"
        Download.STATE_REMOVING -> "Eliminando..."
        else -> "Preparando..."
    }

    val subtitleText = buildString {
        if (season != null && episode != null) {
            append("T$season · E$episode")
            if (!episodeTitle.isNullOrBlank()) append(" — $episodeTitle")
        } else if (episode != null) {
            append("Ep. $episode")
            if (!episodeTitle.isNullOrBlank()) append(" — $episodeTitle")
        }
    }

    val displayTitle = if (subtitleText.isNotBlank()) "$title ($subtitleText)" else title

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable(enabled = isCompleted) {
                onPlay(
                    Playable(
                        url = download.request.uri.toString(),
                        type = "local",
                        title = displayTitle,
                        key = watchKey,
                        headers = headers,
                        mimeType = mimeType ?: download.request.mimeType,
                        sourceUrl = "",
                        skipPreExtract = true,
                    )
                )
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(64.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Surface2),
                contentAlignment = Alignment.Center,
            ) {
                if (poster.isNotBlank()) {
                    NetImage(poster, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (isCompleted) 0.25f else 0.55f)))
                }
                when {
                    isCompleted -> Icon(
                        Icons.Filled.PlayArrow,
                        "Reproducir",
                        tint = if (poster.isNotBlank()) Color.White else Accent,
                        modifier = Modifier.size(28.dp),
                    )
                    isFailed -> Icon(
                        Icons.Filled.Warning,
                        "Error",
                        tint = Color(0xFFFF5252),
                        modifier = Modifier.size(26.dp),
                    )
                    else -> CircularProgressIndicator(
                        progress = { if (pct > 0f) pct / 100f else 0f },
                        color = Accent,
                        trackColor = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = TextMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitleText.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitleText,
                        color = TextMuted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stateText,
                    color = when {
                        isFailed -> Color(0xFFFF6B6B)
                        isCompleted -> Accent
                        else -> TextMuted
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, "Borrar descarga", tint = TextMuted)
            }
        }

        if (download.state == Download.STATE_DOWNLOADING) {
            if (pct > 0f) {
                LinearProgressIndicator(
                    progress = { pct / 100f },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = Accent,
                    trackColor = Color.Transparent,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = Accent,
                    trackColor = Color.Transparent,
                )
            }
        }
    }
}
