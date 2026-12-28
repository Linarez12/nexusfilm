package com.osbin.butaca.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.osbin.butaca.ButacaApp
import com.osbin.butaca.data.ReportPayload
import com.osbin.butaca.ui.friendly
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import kotlinx.coroutines.launch

private val REPORT_REASONS = listOf(
    "sin_servidores" to "No hay servidores",
    "enlace_caido" to "Enlace caído / no reproduce",
    "audio_incorrecto" to "Audio o idioma incorrecto",
    "subtitulos" to "Sin subtítulos / desincronizados",
    "otro" to "Otro problema",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportContentDialog(
    tmdbId: Int = 0,
    mediaType: String = "movie",
    title: String,
    season: Int = 0,
    episode: Int = 0,
    serverName: String = "",
    providerId: String = "",
    defaultReason: String = "sin_servidores",
    onDismiss: () -> Unit,
    onSubmitted: (String) -> Unit = {},
) {
    var reason by remember { mutableStateOf(defaultReason) }
    var details by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        containerColor = Surface1,
        titleContentColor = TextMain,
        textContentColor = TextMain,
        title = {
            Text("Reportar problema", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val epLabel = if (season > 0 || episode > 0) " · T$season E$episode" else ""
                Text("$title$epLabel", color = TextMuted, fontSize = 13.sp)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val colors = FilterChipDefaults.filterChipColors(
                        containerColor = Surface2,
                        labelColor = TextMain,
                        selectedContainerColor = Accent,
                        selectedLabelColor = OnAccent,
                    )
                    REPORT_REASONS.forEach { (key, label) ->
                        FilterChip(
                            selected = reason == key,
                            onClick = { reason = key },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = colors,
                        )
                    }
                }

                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Detalles opcionales (qué servidor falló, qué pasó…)", color = TextMuted, fontSize = 12.sp) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Line,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        cursorColor = Accent,
                    ),
                )

                errorMsg?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(it, color = androidx.compose.ui.graphics.Color(0xFFEF5350), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !sending,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                onClick = {
                    sending = true
                    errorMsg = null
                    scope.launch {
                        val res = runCatching {
                            ButacaApp.instance.api.submitReport(
                                ReportPayload(
                                    tmdbId = tmdbId,
                                    mediaType = mediaType,
                                    title = title,
                                    reason = reason,
                                    details = details.trim(),
                                    season = season,
                                    episode = episode,
                                    serverName = serverName,
                                    providerId = providerId,
                                )
                            )
                        }
                        sending = false
                        res.fold(
                            onSuccess = { resp ->
                                onSubmitted(resp.message.ifBlank { "Reporte enviado. ¡Gracias!" })
                                onDismiss()
                            },
                            onFailure = { err ->
                                errorMsg = err.friendly()
                            },
                        )
                    }
                },
            ) {
                if (sending) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = OnAccent, strokeWidth = 2.dp)
                } else {
                    Text("Enviar reporte", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !sending, onClick = onDismiss) {
                Text("Cancelar", color = TextMuted)
            }
        },
    )
}
