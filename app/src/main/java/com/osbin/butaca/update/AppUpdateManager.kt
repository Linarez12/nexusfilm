package com.osbin.butaca.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.osbin.butaca.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSizeBytes: Long,
    val htmlUrl: String,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(
        val release: ReleaseInfo,
        val progressPercent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateState
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

object AppUpdateManager {
    const val GITHUB_OWNER = "Linarez12"
    const val GITHUB_REPO = "nexusfilm"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val EXTRA_OPEN_UPDATE = "open_app_update"

    private const val PREFS_NAME = "butaca_app_updates"
    private const val KEY_DISMISSED_TAG = "dismissed_tag"
    private const val KEY_LAST_NOTIFIED_TAG = "last_notified_tag"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _showDialog = MutableStateFlow(false)
    val showDialog: StateFlow<Boolean> = _showDialog.asStateFlow()

    fun checkOnAppStart(context: Context, forceOpenIfAvailable: Boolean = false) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        if (!forceOpenIfAvailable && now - lastCheck < AUTO_CHECK_INTERVAL_MS && _state.value !is UpdateState.Idle) {
            return
        }
        checkForUpdates(context, manual = forceOpenIfAvailable)
    }

    fun checkForUpdates(context: Context, manual: Boolean = true) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        val appCtx = context.applicationContext
        scope.launch {
            _state.value = UpdateState.Checking
            val result = fetchLatestRelease()
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()

            result.onSuccess { release ->
                if (release == null) {
                    _state.value = UpdateState.UpToDate
                    if (manual) _showDialog.value = true
                    return@onSuccess
                }
                if (isNewerVersion(release.versionName, BuildConfig.VERSION_NAME)) {
                    _state.value = UpdateState.Available(release)
                    val dismissed = prefs.getString(KEY_DISMISSED_TAG, null)
                    if (manual || dismissed != release.tagName) {
                        _showDialog.value = true
                    }
                } else {
                    _state.value = UpdateState.UpToDate
                    if (manual) _showDialog.value = true
                }
            }.onFailure { err ->
                _state.value = UpdateState.Error(err.message ?: "No se pudo verificar si hay actualizaciones")
                if (manual) _showDialog.value = true
            }
        }
    }

    fun dismissDialog(context: Context, rememberDismissedTag: Boolean = true) {
        val current = _state.value
        if (rememberDismissedTag && current is UpdateState.Available) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DISMISSED_TAG, current.release.tagName)
                .apply()
        }
        _showDialog.value = false
    }

    fun openDialog() {
        _showDialog.value = true
    }

    fun startDownload(context: Context, release: ReleaseInfo) {
        val apkUrl = release.apkUrl
        if (apkUrl.isNullOrBlank()) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
            return
        }
        if (_state.value is UpdateState.Downloading) return
        val appCtx = context.applicationContext
        scope.launch {
            _state.value = UpdateState.Downloading(release, 0, 0L, release.apkSizeBytes)
            runCatching {
                val updatesDir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
                updatesDir.listFiles()?.forEach { old ->
                    if (old.name != "${release.tagName}.apk") old.delete()
                }
                val safeTag = release.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val outFile = File(updatesDir, "nexusfilm-$safeTag.apk")
                val tmpFile = File(updatesDir, "nexusfilm-$safeTag.apk.part")

                val req = Request.Builder()
                    .url(apkUrl)
                    .header("User-Agent", "Butaca-Android-Updater")
                    .build()

                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Error al descargar APK (HTTP ${resp.code})")
                    }
                    val body = resp.body ?: throw IllegalStateException("Respuesta vacía al descargar APK")
                    val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                    var downloaded = 0L
                    var lastPercent = -1

                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                downloaded += n
                                val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                                if (pct != lastPercent) {
                                    lastPercent = pct
                                    _state.value = UpdateState.Downloading(release, pct, downloaded, total)
                                }
                            }
                        }
                    }
                    if (outFile.exists()) outFile.delete()
                    if (!tmpFile.renameTo(outFile)) {
                        tmpFile.copyTo(outFile, overwrite = true)
                        tmpFile.delete()
                    }
                }
                _state.value = UpdateState.ReadyToInstall(release, outFile)
                withContext(Dispatchers.Main) {
                    installApk(appCtx, outFile)
                }
            }.onFailure { err ->
                _state.value = UpdateState.Error(err.message ?: "Error al descargar la actualización")
            }
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(permIntent) }
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
        return true
    }

    fun needsInstallPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()

    fun shouldNotifyForTag(context: Context, tagName: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LAST_NOTIFIED_TAG, null) != tagName
    }

    fun markTagNotified(context: Context, tagName: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_NOTIFIED_TAG, tagName)
            .apply()
    }

    suspend fun fetchLatestRelease(): Result<ReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Butaca-Android-Updater")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404) return@runCatching null
                if (!resp.isSuccessful) {
                    throw IllegalStateException("GitHub respondió HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                parseReleaseJson(raw)
            }
        }
    }

    internal fun parseReleaseJson(raw: String): ReleaseInfo? {
        if (raw.isBlank()) return null
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return null
        if (!root.isJsonObject) return null
        val obj = root.asJsonObject
        if (obj.get("draft")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) return null
        val tagName = obj.get("tag_name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        if (tagName.isBlank()) return null

        val version = tagName.removePrefix("v").removePrefix("V").trim()
        val title = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            .ifBlank { "Versión $version" }
        val body = obj.get("body")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            .ifBlank { "Mejoras generales y corrección de errores." }
        val htmlUrl = obj.get("html_url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            .ifBlank { "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases" }

        var apkUrl: String? = null
        var apkName: String? = null
        var apkSize = 0L
        val assets = obj.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray
        if (assets != null) {
            for (el in assets) {
                if (!el.isJsonObject) continue
                val a = el.asJsonObject
                val name = a.get("name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val dl = a.get("browser_download_url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                    apkUrl = dl
                    apkName = name
                    apkSize = a.get("size")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0L
                    break
                }
            }
        }

        return ReleaseInfo(
            tagName = tagName,
            versionName = version,
            title = title,
            changelog = body,
            apkUrl = apkUrl,
            apkName = apkName,
            apkSizeBytes = apkSize,
            htmlUrl = htmlUrl,
        )
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean =
        compareVersions(remote, current) > 0

    internal fun compareVersions(a: String, b: String): Int {
        fun parseParts(v: String): List<Int> =
            v.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
                .split('.')
                .mapNotNull { it.trim().toIntOrNull() }

        val pa = parseParts(a)
        val pb = parseParts(b)
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
