package com.osbin.butaca.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer

private val Context.dataStore by preferencesDataStore(name = "butaca_prefs")

/** "Mi lista" e historial guardados en el teléfono */
class FavoritesStore(private val context: Context) {
    private val favKey = stringPreferencesKey("favorites")
    private val histKey = stringPreferencesKey("history")
    private val serializer = ListSerializer(ItemSummary.serializer())

    private fun decode(raw: String?): List<ItemSummary> =
        raw?.let { runCatching { ButacaApi.json.decodeFromString(serializer, it) }.getOrNull() } ?: emptyList()

    val favorites: Flow<List<ItemSummary>> = context.dataStore.data.map { decode(it[favKey]) }
    val history: Flow<List<ItemSummary>> = context.dataStore.data.map { decode(it[histKey]) }

    suspend fun toggle(item: ItemSummary) {
        context.dataStore.edit { prefs ->
            val list = decode(prefs[favKey]).toMutableList()
            if (list.any { it.id == item.id }) list.removeAll { it.id == item.id } else list.add(0, item)
            prefs[favKey] = ButacaApi.json.encodeToString(serializer, list)
        }
    }

    /** Quita de Mi lista y Seguir viendo los títulos que ya no existen en el sitio */
    suspend fun retainOnly(existing: Set<Int>, checked: Set<Int>) {
        context.dataStore.edit { prefs ->
            for (key in listOf(favKey, histKey)) {
                val list = decode(prefs[key])
                val kept = list.filter { it.id !in checked || it.id in existing }
                if (kept.size != list.size) prefs[key] = ButacaApi.json.encodeToString(serializer, kept)
            }
        }
    }

    suspend fun remove(id: Int) = retainOnly(emptySet(), setOf(id))

    suspend fun addToHistory(item: ItemSummary) {
        context.dataStore.edit { prefs ->
            val list = decode(prefs[histKey]).filterNot { it.id == item.id }.toMutableList()
            list.add(0, item)
            prefs[histKey] = ButacaApi.json.encodeToString(serializer, list.take(30))
        }
    }
}
