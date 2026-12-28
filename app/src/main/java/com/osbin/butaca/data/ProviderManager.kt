package com.osbin.butaca.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.linarez.nexusfilm.provider.ContentProvider
import com.osbin.butaca.BuildConfig
import dalvik.system.DexClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.ServiceLoader

private val Context.providerStore by preferencesDataStore(name = "butaca_providers")

@Serializable
data class ProviderConfig(
    val id: String,
    val name: String,
    val remoteUrl: String,
    val type: String = "content", // "content" (fuentes de pelis/series) o "anime"
    val isActive: Boolean = false,
    val isDownloaded: Boolean = false,
    val etag: String = "",
    val priority: Int = 10,
    val isBuiltIn: Boolean = false,
    val baseUrl: String = "",
)

/**
 * Gestiona los proveedores dinámicos (.jar / DEX) importados desde Nexus:
 * - Proveedores de contenido (películas/series): desactivados por defecto (WordPress es principal).
 * - Proveedores de anime: el primero (jkanime) se activa automáticamente por defecto como en Nexus.
 */
class ProviderManager(private val context: Context) {
    companion object {
        private const val TAG = "ProviderManager"
        const val TYPE_CONTENT = "content"
        const val TYPE_ANIME = "anime"
        const val ID_WORDPRESS = "wordpress"
        private const val MAX_JAR_BYTES = 15L * 1024 * 1024
        private val SAFE_ID_REGEX = Regex("^[a-z0-9_-]{1,32}$")

        fun isSafeProviderId(id: String): Boolean = SAFE_ID_REGEX.matches(id)

        fun isAllowedJarUrl(url: String): Boolean =
            url.startsWith("https://", ignoreCase = true)

        private val DEFAULT_PROVIDERS = listOf(
            // WordPress integrado como proveedor principal (prioridad 1, activo por defecto)
            ProviderConfig(
                id = ID_WORDPRESS,
                name = "WordPress (Principal)",
                remoteUrl = "",
                type = TYPE_CONTENT,
                isActive = true,
                isDownloaded = true,
                priority = 1,
                isBuiltIn = true,
                baseUrl = BuildConfig.SITE_URL.trimEnd('/') + "/",
            ),
            // Películas y series: alternativas externas (inactivos por defecto; activables simultáneamente)
            ProviderConfig(
                id = "gnula",
                name = "Proveedor 1",
                remoteUrl = "https://linarez12.github.io/app/gnula.jar",
                type = TYPE_CONTENT,
                isActive = false,
                priority = 2,
            ),
            ProviderConfig(
                id = "cuevana3",
                name = "Proveedor 2",
                remoteUrl = "https://linarez12.github.io/app/cuevana3.jar",
                type = TYPE_CONTENT,
                isActive = false,
                priority = 3,
            ),
            ProviderConfig(
                id = "playhubmax",
                name = "Proveedor 3",
                remoteUrl = "https://linarez12.github.io/app/playhubmax.jar",
                type = TYPE_CONTENT,
                isActive = false,
                priority = 4,
            ),
            // Anime: el primero se activa automáticamente como en Nexus
            ProviderConfig(
                id = "jkanime",
                name = "Proveedor 1",
                remoteUrl = "https://linarez12.github.io/app/jkanime.jar",
                type = TYPE_ANIME,
                isActive = true,
                priority = 1,
            ),
            ProviderConfig(
                id = "latanime",
                name = "Proveedor 2",
                remoteUrl = "https://linarez12.github.io/app/latanime.jar",
                type = TYPE_ANIME,
                isActive = false,
                priority = 2,
            ),
        )
    }

    private val listKey = stringPreferencesKey("providers_json")
    private val animeBootstrappedKey = booleanPreferencesKey("anime_bootstrapped")
    private val serializer = ListSerializer(ProviderConfig.serializer())
    private val http = OkHttpClient()
    private val mutex = Mutex()

    private val _activeContentProvider = MutableStateFlow<ContentProvider?>(null)
    val activeContentProvider: StateFlow<ContentProvider?> = _activeContentProvider.asStateFlow()

    private val _activeContentConfig = MutableStateFlow<ProviderConfig?>(null)
    val activeContentConfig: StateFlow<ProviderConfig?> = _activeContentConfig.asStateFlow()

    private val _activeAnimeProvider = MutableStateFlow<ContentProvider?>(null)
    val activeAnimeProvider: StateFlow<ContentProvider?> = _activeAnimeProvider.asStateFlow()

    private val _activeAnimeConfig = MutableStateFlow<ProviderConfig?>(null)
    val activeAnimeConfig: StateFlow<ProviderConfig?> = _activeAnimeConfig.asStateFlow()

    private val _loadedContentProviders = MutableStateFlow<Map<String, ContentProvider>>(emptyMap())
    val loadedContentProviders: StateFlow<Map<String, ContentProvider>> = _loadedContentProviders.asStateFlow()

    val providers: Flow<List<ProviderConfig>> = context.providerStore.data.map { prefs ->
        decode(prefs[listKey]).sortedWith(compareBy<ProviderConfig> { it.type }.thenBy { it.priority })
    }

    private fun decode(raw: String?): List<ProviderConfig> =
        raw?.let { runCatching { ButacaApi.json.decodeFromString(serializer, it) }.getOrNull() }
            ?: emptyList()

    private fun providersDir(): File = File(context.filesDir, "providers").apply { mkdirs() }
    private fun jarFile(id: String): File {
        require(isSafeProviderId(id)) { "ID de proveedor inválido: $id" }
        return File(providersDir(), "$id.jar")
    }

    suspend fun bootstrap() = withContext(Dispatchers.IO) {
        runCatching { jarFile("animelatinohd").delete() }
        val prefs = context.providerStore.data.first()
        val existing = decode(prefs[listKey]).filterNot { it.id == "animelatinohd" }
        val animeBootstrapped = prefs[animeBootstrappedKey] ?: false

        // Asegurar entradas por defecto sin pisar selección previa ni prioridad del usuario
        val merged = DEFAULT_PROVIDERS.map { def ->
            val prev = existing.find { it.id == def.id }
            if (def.isBuiltIn) {
                if (prev != null) {
                    prev.copy(
                        name = def.name,
                        remoteUrl = "",
                        type = def.type,
                        isDownloaded = true,
                        isBuiltIn = true,
                        baseUrl = prev.baseUrl.ifBlank { def.baseUrl },
                    )
                } else {
                    def
                }
            } else {
                val file = jarFile(def.id)
                val copied = file.exists() || copyFromAssets(def.id)
                if (prev != null) {
                    prev.copy(
                        name = def.name,
                        remoteUrl = def.remoteUrl,
                        type = def.type,
                        isDownloaded = copied || prev.isDownloaded,
                        isBuiltIn = false,
                    )
                } else {
                    def.copy(isDownloaded = copied)
                }
            }
        } + existing.filter { cur -> DEFAULT_PROVIDERS.none { it.id == cur.id } }

        // Garantizar que haya al menos un proveedor de anime activo si quedó sin selección (p. ej. al retirar animelatinohd)
        val finalList = if (merged.none { it.type == TYPE_ANIME && it.isActive }) {
            val firstAnimeId = merged.firstOrNull { it.type == TYPE_ANIME }?.id
            merged.map { if (it.id == firstAnimeId) it.copy(isActive = true) else it }
        } else {
            merged
        }.sortedWith(compareBy<ProviderConfig> { it.type }.thenBy { it.priority })

        context.providerStore.edit { editPrefs ->
            editPrefs[listKey] = ButacaApi.json.encodeToString(serializer, finalList)
            editPrefs[animeBootstrappedKey] = true
        }

        val activeExternalContent = finalList.filter { it.type == TYPE_CONTENT && !it.isBuiltIn && it.isActive }
        val activeAnime = finalList.firstOrNull { it.type == TYPE_ANIME && it.isActive }

        _activeContentConfig.value = activeExternalContent.firstOrNull()
        _activeAnimeConfig.value = activeAnime

        if (activeAnime != null) {
            ensureAndLoad(activeAnime)
        }
        activeExternalContent.forEach { cfg ->
            ensureAndLoad(cfg, setAsExplored = cfg.id == activeExternalContent.firstOrNull()?.id)
        }
    }

    suspend fun enabledContentConfigsSorted(): List<ProviderConfig> =
        providers.first()
            .filter { it.type == TYPE_CONTENT && it.isActive }
            .sortedBy { it.priority }

    suspend fun setProviderPriority(id: String, newPriority: Int) = withContext(Dispatchers.IO) {
        val current = providers.first()
        val target = current.find { it.id == id } ?: return@withContext
        val sameType = current.filter { it.type == target.type }.sortedBy { it.priority }.toMutableList()
        val oldIdx = sameType.indexOfFirst { it.id == id }
        if (oldIdx < 0) return@withContext
        val clampedIdx = (newPriority - 1).coerceIn(0, sameType.lastIndex)
        val item = sameType.removeAt(oldIdx)
        sameType.add(clampedIdx, item)
        val reindexed = sameType.mapIndexed { idx, cfg -> cfg.copy(priority = idx + 1) }
        val updated = current.filter { it.type != target.type } + reindexed
        saveList(updated.sortedWith(compareBy<ProviderConfig> { it.type }.thenBy { it.priority }))
    }

    suspend fun updateBaseUrl(id: String, baseUrl: String) = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim()
        val current = providers.first().map {
            if (it.id == id) it.copy(baseUrl = clean) else it
        }
        saveList(current)
    }

    suspend fun toggleProvider(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        val current = providers.first()
        val target = current.find { it.id == id } ?: return@withContext Result.failure(Exception("Proveedor no encontrado"))

        if (target.type == TYPE_CONTENT) {
            // Para contenido: los 4 proveedores pueden activarse o desactivarse de forma independiente
            val nextActive = !target.isActive
            val updated = current.map { if (it.id == id) it.copy(isActive = nextActive) else it }
            saveList(updated)
            if (target.isBuiltIn) {
                return@withContext Result.success(Unit)
            }
            if (!nextActive) {
                _loadedContentProviders.value = _loadedContentProviders.value - id
                if (_activeContentConfig.value?.id == id) {
                    val fallback = updated.firstOrNull { it.type == TYPE_CONTENT && !it.isBuiltIn && it.isActive }
                    _activeContentConfig.value = fallback
                    _activeContentProvider.value = fallback?.let { _loadedContentProviders.value[it.id] }
                }
                return@withContext Result.success(Unit)
            }
            val activeTarget = updated.first { it.id == id }
            val setExplored = _activeContentConfig.value == null
            if (setExplored) _activeContentConfig.value = activeTarget
            return@withContext ensureAndLoad(activeTarget, setAsExplored = setExplored).map { }
        }

        // Anime conserva selección exclusiva
        if (target.isActive) {
            val updated = current.map { if (it.id == id) it.copy(isActive = false) else it }
            saveList(updated)
            _activeAnimeProvider.value = null
            _activeAnimeConfig.value = null
            return@withContext Result.success(Unit)
        }

        val updated = current.map {
            when {
                it.id == id -> it.copy(isActive = true)
                it.type == target.type -> it.copy(isActive = false)
                else -> it
            }
        }
        saveList(updated)
        val activeTarget = updated.first { it.id == id }
        _activeAnimeConfig.value = activeTarget
        ensureAndLoad(activeTarget).map { }
    }

    suspend fun activateOnly(id: String): Result<ContentProvider> = withContext(Dispatchers.IO) {
        val current = providers.first()
        val target = current.find { it.id == id } ?: return@withContext Result.failure(Exception("Proveedor no encontrado"))
        if (target.isBuiltIn) return@withContext Result.failure(Exception("WordPress no usa módulo externo"))

        if (target.type == TYPE_CONTENT) {
            // Activa el proveedor elegido para explorarlo en ProvidersScreen sin apagar los demás habilitados
            val updated = if (!target.isActive) {
                current.map { if (it.id == id) it.copy(isActive = true) else it }.also { saveList(it) }
            } else {
                current
            }
            val activeTarget = updated.first { it.id == id }
            _activeContentConfig.value = activeTarget
            return@withContext ensureAndLoad(activeTarget, setAsExplored = true)
        }

        val updated = current.map {
            when {
                it.id == id -> it.copy(isActive = true)
                it.type == target.type -> it.copy(isActive = false)
                else -> it
            }
        }
        saveList(updated)
        val activeTarget = updated.first { it.id == id }
        _activeAnimeConfig.value = activeTarget
        ensureAndLoad(activeTarget)
    }

    suspend fun updateProvider(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        val current = providers.first()
        val target = current.find { it.id == id } ?: return@withContext Result.failure(Exception("Proveedor no encontrado"))
        if (target.isBuiltIn) return@withContext Result.success(Unit)
        val dl = downloadJar(target, forceUpdate = true)
        if (dl.isFailure) return@withContext dl
        val refreshed = providers.first().firstOrNull { it.id == id } ?: target
        if (refreshed.isActive) {
            loadJar(refreshed, setAsExplored = _activeContentConfig.value?.id == refreshed.id).map { }
        } else {
            Result.success(Unit)
        }
    }

    suspend fun ensureContentLoaded(cfg: ProviderConfig): Result<ContentProvider> {
        _loadedContentProviders.value[cfg.id]?.let { return Result.success(it) }
        return ensureAndLoad(cfg, setAsExplored = _activeContentConfig.value?.id == cfg.id)
    }

    private suspend fun ensureAndLoad(cfg: ProviderConfig, setAsExplored: Boolean = true): Result<ContentProvider> {
        if (cfg.isBuiltIn) return Result.failure(Exception("Proveedor integrado"))
        val file = jarFile(cfg.id)
        if (!file.exists()) {
            val copied = copyFromAssets(cfg.id)
            if (!copied) {
                val dl = downloadJar(cfg, forceUpdate = true)
                if (dl.isFailure) return Result.failure(dl.exceptionOrNull() ?: Exception("No se pudo descargar ${cfg.name}"))
            } else {
                markDownloaded(cfg.id, true)
            }
        }
        val loaded = loadJar(cfg, setAsExplored = setAsExplored)
        // Refresco silencioso por ETag en segundo plano si tiene remoteUrl HTTPS
        if (loaded.isSuccess && isAllowedJarUrl(cfg.remoteUrl)) {
            runCatching { downloadJar(cfg, forceUpdate = false) }
        }
        return loaded
    }

    private fun copyFromAssets(id: String): Boolean {
        return try {
            val dst = jarFile(id)
            if (dst.exists() && dst.length() > 0L) return true
            if (dst.exists()) dst.setWritable(true)
            context.assets.open("modules/$id.jar").use { input ->
                dst.outputStream().use { output -> input.copyTo(output) }
            }
            dst.setReadOnly()
            true
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun downloadJar(cfg: ProviderConfig, forceUpdate: Boolean): Result<Unit> {
        return try {
            if (!isAllowedJarUrl(cfg.remoteUrl)) {
                return Result.failure(Exception("URL de módulo no segura (se requiere HTTPS)"))
            }
            val dst = jarFile(cfg.id)
            val reqBuilder = Request.Builder().url(cfg.remoteUrl)
            if (!forceUpdate && dst.exists() && cfg.etag.isNotBlank()) {
                reqBuilder.header("If-None-Match", cfg.etag)
            }
            http.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 304) {
                    markDownloaded(cfg.id, true)
                    return Result.success(Unit)
                }
                if (!resp.isSuccessful) {
                    return Result.failure(Exception("HTTP ${resp.code}"))
                }
                val tmp = File(providersDir(), "${cfg.id}.jar.tmp")
                tmp.outputStream().use { out -> resp.body?.byteStream()?.copyTo(out) }
                if (tmp.length() == 0L || tmp.length() > MAX_JAR_BYTES) {
                    tmp.delete()
                    return Result.failure(Exception("Tamaño de módulo inválido"))
                }
                if (!isValidProviderJar(tmp)) {
                    tmp.delete()
                    return Result.failure(Exception("El módulo descargado no es un JAR válido de ContentProvider"))
                }
                if (dst.exists()) {
                    dst.setWritable(true)
                    dst.delete()
                }
                if (!tmp.renameTo(dst)) {
                    tmp.delete()
                    return Result.failure(Exception("No se pudo guardar ${cfg.id}.jar"))
                }
                dst.setReadOnly()
                val newEtag = resp.header("ETag").orEmpty()
                val current = providers.first().map {
                    if (it.id == cfg.id) it.copy(isDownloaded = true, etag = newEtag.ifBlank { it.etag }) else it
                }
                saveList(current)
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error descargando ${cfg.id}: ${e.message}")
            Result.failure(e)
        }
    }

    private fun isValidProviderJar(file: File): Boolean = runCatching {
        java.util.zip.ZipFile(file).use { zip ->
            zip.getEntry("classes.dex") != null &&
                zip.getEntry("META-INF/services/com.linarez.nexusfilm.provider.ContentProvider") != null
        }
    }.getOrDefault(false)

    private suspend fun loadJar(cfg: ProviderConfig, setAsExplored: Boolean = true): Result<ContentProvider> = mutex.withLock {
        try {
            val file = jarFile(cfg.id)
            if (!file.exists()) return Result.failure(Exception("Archivo ${cfg.id}.jar no encontrado"))
            if (!isValidProviderJar(file)) return Result.failure(Exception("Módulo ${cfg.id}.jar corrupto o inválido"))
            if (file.canWrite()) file.setReadOnly()

            val dexFolderName = if (cfg.type == TYPE_ANIME) "dex_anime_${cfg.id}" else "dex_content_${cfg.id}"
            val dexDir = File(context.codeCacheDir, dexFolderName).apply {
                if (exists()) listFiles()?.forEach { it.delete() } else mkdirs()
            }

            val classLoader = DexClassLoader(
                file.absolutePath,
                dexDir.absolutePath,
                null,
                context.classLoader,
            )

            val loader = ServiceLoader.load(ContentProvider::class.java, classLoader)
            val iterator = loader.iterator()
            if (!iterator.hasNext()) {
                return Result.failure(Exception("El archivo ${cfg.id}.jar no implementa ContentProvider"))
            }
            val provider = iterator.next()

            if (cfg.type == TYPE_ANIME) {
                _activeAnimeProvider.value = provider
                _activeAnimeConfig.value = cfg
            } else {
                _loadedContentProviders.value = _loadedContentProviders.value + (cfg.id to provider)
                if (setAsExplored || _activeContentProvider.value == null) {
                    _activeContentProvider.value = provider
                    _activeContentConfig.value = cfg
                }
            }
            Log.d(TAG, "Proveedor ${cfg.id} (${cfg.type}) cargado: ${provider.name}")
            Result.success(provider)
        } catch (t: Throwable) {
            Log.e(TAG, "Error cargando ${cfg.id}: ${t.message}", t)
            Result.failure(t)
        }
    }

    private suspend fun markDownloaded(id: String, downloaded: Boolean) {
        val current = providers.first().map { if (it.id == id) it.copy(isDownloaded = downloaded) else it }
        saveList(current)
    }

    private suspend fun saveList(list: List<ProviderConfig>) {
        context.providerStore.edit { prefs ->
            prefs[listKey] = ButacaApi.json.encodeToString(serializer, list)
        }
    }
}
