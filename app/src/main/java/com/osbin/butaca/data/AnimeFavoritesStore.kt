package com.osbin.butaca.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.linarez.nexusfilm.provider.MediaItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

private val Context.animeFavStore by preferencesDataStore(name = "butaca_anime_favs")

@Serializable
data class AnimeFavorite(
    val url: String,
    val title: String,
    val posterUrl: String = "",
    val animeType: String? = null,
    val animeStatus: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
) {
    fun toMediaItem(): MediaItem = MediaItem(
        title = title,
        posterUrl = posterUrl,
        url = url,
        isSeries = true,
    ).apply {
        animeType = this@AnimeFavorite.animeType
        animeStatus = this@AnimeFavorite.animeStatus
    }
}

class AnimeFavoritesStore(private val context: Context) {
    private val key = stringPreferencesKey("anime_favs")
    private val serializer = ListSerializer(AnimeFavorite.serializer())

    private fun decode(raw: String?): List<AnimeFavorite> =
        raw?.let { runCatching { ButacaApi.json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()

    val favorites: Flow<List<AnimeFavorite>> = context.animeFavStore.data.map { decode(it[key]) }

    suspend fun isFavorite(url: String): Boolean {
        val legacy = url.trimEnd('/').substringAfterLast("/")
        return favorites.first().any { it.url == url || it.url == legacy }
    }

    suspend fun toggle(item: MediaItem) {
        context.animeFavStore.edit { prefs ->
            val list = decode(prefs[key]).toMutableList()
            val legacy = item.url.trimEnd('/').substringAfterLast("/")
            val exists = list.any { it.url == item.url || it.url == legacy }
            if (exists) {
                list.removeAll { it.url == item.url || it.url == legacy }
            } else {
                list.add(
                    0,
                    AnimeFavorite(
                        url = item.url,
                        title = item.title,
                        posterUrl = item.posterUrl,
                        animeType = item.animeType,
                        animeStatus = item.animeStatus,
                    ),
                )
            }
            prefs[key] = ButacaApi.json.encodeToString(serializer, list)
        }
    }
}
