package com.osbin.butaca.data.linking

import com.osbin.butaca.data.tmdb.TmdbMediaType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Caché de vinculaciones TMDB <-> WordPress.
 * - Almacena coincidencias verificadas, pendientes, negativas y ambiguas con timestamp y versión.
 * - Nunca persiste errores temporales de red/servidor como si fueran NO_MATCH definitivo.
 * - Soporta persistencia opcional en archivo JSON sin requerir Android Context en tests JVM.
 */
class WordPressLinkCache(
    private val backingFile: File? = null,
    private val positiveTtlMs: Long = 24 * 60 * 60_000L,
    private val negativeTtlMs: Long = 30 * 60_000L,
    private val dataVersion: Int = 1,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    private data class DiskPayload(
        val version: Int = 1,
        val entries: Map<String, ContentReference> = emptyMap(),
    )

    private val memory = ConcurrentHashMap<String, ContentReference>()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    init {
        loadFromDisk()
    }

    fun key(mediaType: TmdbMediaType, tmdbId: Int): String = "${mediaType.name}:$tmdbId"

    fun get(mediaType: TmdbMediaType, tmdbId: Int): ContentReference? {
        val k = key(mediaType, tmdbId)
        val entry = memory[k] ?: return null
        if (entry.dataVersion != dataVersion) {
            memory.remove(k)
            return null
        }
        val ttl = when (entry.matchStatus) {
            MatchStatus.EXACT_MATCH, MatchStatus.HIGH_CONFIDENCE -> positiveTtlMs
            MatchStatus.POSSIBLE_MATCH, MatchStatus.NO_MATCH, MatchStatus.AMBIGUOUS -> negativeTtlMs
        }
        if (clockMs() - entry.checkedAtMs > ttl) {
            memory.remove(k)
            return null
        }
        return entry
    }

    fun put(reference: ContentReference) {
        val tmdbId = reference.tmdbId ?: return
        val stamped = reference.copy(
            checkedAtMs = if (reference.checkedAtMs > 0L) reference.checkedAtMs else clockMs(),
            dataVersion = dataVersion,
        )
        memory[key(stamped.mediaType, tmdbId)] = stamped
        saveToDisk()
    }

    fun invalidate(mediaType: TmdbMediaType, tmdbId: Int) {
        if (memory.remove(key(mediaType, tmdbId)) != null) {
            saveToDisk()
        }
    }

    fun invalidateWordPressId(wpId: Int) {
        val removed = memory.entries.removeIf { it.value.wordpressId == wpId }
        if (removed) saveToDisk()
    }

    fun clear() {
        memory.clear()
        backingFile?.let { file ->
            runCatching { if (file.exists()) file.delete() }
        }
    }

    fun snapshot(): Map<String, ContentReference> = memory.toMap()

    private fun loadFromDisk() {
        val file = backingFile ?: return
        if (!file.exists()) return
        runCatching {
            val payload = json.decodeFromString<DiskPayload>(file.readText())
            if (payload.version == dataVersion) {
                memory.putAll(payload.entries)
            }
        }
    }

    private fun saveToDisk() {
        val file = backingFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val content = json.encodeToString(DiskPayload(version = dataVersion, entries = memory.toMap()))
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(content)
            if (!tmp.renameTo(file)) {
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    file.writeText(content)
                    tmp.delete()
                }
            }
        }
    }
}
