package com.osbin.butaca.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class MalAnimeInfo(
    val id: Int,
    val title: String,
    val mean: Double? = null,
    val status: String? = null,
    val synopsis: String? = null,
)

@Serializable
private data class MalSearchResp(val data: List<MalNodeWrap> = emptyList())

@Serializable
private data class MalNodeWrap(val node: MalAnimeInfo)

/** Enriquecimiento opcional con MyAnimeList (calificación y estado) como en Nexus. */
class MalRepository(private val context: Context) {
    companion object {
        private const val TAG = "MalRepository"
        private const val CLIENT_ID = "7f2f0c98252c078cb897b74776ce00ff"
    }

    private val cache = ConcurrentHashMap<String, MalAnimeInfo>()

    suspend fun findAnime(title: String): MalAnimeInfo? = withContext(Dispatchers.IO) {
        val clean = title
            .replace(Regex("(?i)\\(TV\\)|\\(Movie\\)|TV|Latino|Castellano|Subtitulado|HD"), "")
            .trim()
        if (clean.isBlank()) return@withContext null
        cache[clean.lowercase()]?.let { return@withContext it }

        try {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = "https://api.myanimelist.net/v2/anime?q=$encoded&limit=5&fields=id,title,synopsis,mean,status"
            val req = Request.Builder()
                .url(url)
                .header("X-MAL-CLIENT-ID", CLIENT_ID)
                .build()
            Net.client(context).newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                val parsed = ButacaApi.json.decodeFromString(MalSearchResp.serializer(), body)
                val match = parsed.data.firstOrNull { it.node.title.equals(clean, ignoreCase = true) }?.node
                    ?: parsed.data.firstOrNull()?.node
                if (match != null) cache[clean.lowercase()] = match
                match
            }
        } catch (e: Exception) {
            Log.d(TAG, "MAL lookup skipped: ${e.message}")
            null
        }
    }
}
