package com.osbin.butaca.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.osbin.butaca.BuildConfig
import com.osbin.butaca.ui.theme.Accent
import com.osbin.butaca.ui.theme.Line
import com.osbin.butaca.ui.theme.OnAccent
import com.osbin.butaca.ui.theme.Surface1
import com.osbin.butaca.ui.theme.Surface2
import com.osbin.butaca.ui.theme.TextMain
import com.osbin.butaca.ui.theme.TextMuted
import com.osbin.butaca.update.AppUpdateManager
import com.osbin.butaca.update.UpdateState

@Composable
fun UpdateDialog() {
    val context = LocalContext.current
    val show by AppUpdateManager.showDialog.collectAsState()
    val state by AppUpdateManager.state.collectAsState()
    if (!show) return

    Dialog(onDismissRequest = { AppUpdateManager.dismissDialog(context) }) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Surface1,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Line, RoundedCornerShape(22.dp)),
        ) {
            Column(
                Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (val st = state) {
                    UpdateState.Idle,
                    UpdateState.Checking -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = Accent, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                            Text("Buscando actualizaciones...", color = TextMain, fontWeight = FontWeight.Bold)
                        }
                    }

                    UpdateState.UpToDate -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Accent)
                            Text("Estás al día", style = MaterialTheme.typography.titleMedium, color = TextMain, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Ya tenés instalada la última versión (v${BuildConfig.VERSION_NAME}).",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(
                                onClick = { AppUpdateManager.dismissDialog(context, rememberDismissedTag = false) },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            ) { Text("Entendido") }
                        }
                    }

                    is UpdateState.Available -> {
                        val rel = st.release
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.SystemUpdate, contentDescription = null, tint = Accent)
                            Column {
                                Text("Nueva versión disponible", style = MaterialTheme.typography.titleMedium, color = TextMain, fontWeight = FontWeight.Bold)
                                Text("v${BuildConfig.VERSION_NAME} → ${rel.tagName}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Text(rel.title, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Surface2)
                                .padding(12.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(rel.changelog, color = TextMain, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        ) {
                            OutlinedButton(onClick = { AppUpdateManager.dismissDialog(context) }) {
                                Text("Más tarde", color = TextMuted)
                            }
                            Button(
                                onClick = { AppUpdateManager.startDownload(context, rel) },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            ) {
                                Text(if (rel.apkUrl != null) "Descargar e instalar" else "Abrir GitHub")
                            }
                        }
                    }

                    is UpdateState.Downloading -> {
                        Text("Descargando ${st.release.tagName}...", color = TextMain, fontWeight = FontWeight.Bold)
                        LinearProgressIndicator(
                            progress = { (st.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = Accent,
                        )
                        val mbDone = st.downloadedBytes / (1024f * 1024f)
                        val mbTotal = st.totalBytes / (1024f * 1024f)
                        val sizeText = if (st.totalBytes > 0L) {
                            String.format("%.1f / %.1f MB (%d%%)", mbDone, mbTotal, st.progressPercent)
                        } else {
                            String.format("%.1f MB", mbDone)
                        }
                        Text(sizeText, color = TextMuted, fontSize = 12.sp)
                        Spacer(Modifier.height(2.dp))
                    }

                    is UpdateState.ReadyToInstall -> {
                        Text("Descarga completada (${st.release.tagName})", color = TextMain, fontWeight = FontWeight.Bold)
                        val needsPerm = AppUpdateManager.needsInstallPermission(context)
                        Text(
                            if (needsPerm) {
                                "Habilitá el permiso para instalar aplicaciones desconocidas y luego tocá «Instalar ahora»."
                            } else {
                                "El instalador se abrirá automáticamente. Si no aparece, tocá «Instalar ahora»."
                            },
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        ) {
                            OutlinedButton(onClick = { AppUpdateManager.dismissDialog(context, rememberDismissedTag = false) }) {
                                Text("Cerrar", color = TextMuted)
                            }
                            Button(
                                onClick = { AppUpdateManager.installApk(context, st.apkFile) },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            ) { Text("Instalar ahora") }
                        }
                    }

                    is UpdateState.Error -> {
                        Text("No se pudo actualizar", color = TextMain, fontWeight = FontWeight.Bold)
                        Text(st.message, color = TextMuted, fontSize = 13.sp)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        ) {
                            OutlinedButton(onClick = { AppUpdateManager.dismissDialog(context, rememberDismissedTag = false) }) {
                                Text("Cerrar", color = TextMuted)
                            }
                            Button(
                                onClick = { AppUpdateManager.checkForUpdates(context, manual = true) },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            ) { Text("Reintentar") }
                        }
                    }
                }
            }
        }
    }
}
