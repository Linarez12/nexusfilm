package com.osbin.butaca.data.sources

import com.osbin.butaca.data.ButacaApi
import com.osbin.butaca.data.ProviderConfig
import com.osbin.butaca.data.ProviderManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

data class ProviderDiagnostic(
    val providerId: String,
    val checking: Boolean = false,
    val connected: Boolean? = null,
    val contentAvailable: Boolean? = null,
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val lastCheckedMs: Long = 0L,
    val latencyMs: Long = 0L,
)

/**
 * Ejecuta y conserva diagnósticos manuales de conexión y disponibilidad por proveedor
 * sin mezclar proveedores de contenido con proveedores de anime.
 */
class ProviderDiagnosticsStore(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val map = ConcurrentHashMap<String, ProviderDiagnostic>()
    private val _states = MutableStateFlow<Map<String, ProviderDiagnostic>>(emptyMap())
    val states: StateFlow<Map<String, ProviderDiagnostic>> = _states.asStateFlow()

    suspend fun checkProvider(
        cfg: ProviderConfig,
        api: ButacaApi,
        providerManager: ProviderManager,
    ): ProviderDiagnostic {
        map[cfg.id] = (map[cfg.id] ?: ProviderDiagnostic(cfg.id)).copy(checking = true, errorMessage = null)
        _states.value = map.toMap()

        val result = if (cfg.isBuiltIn && cfg.id == ProviderManager.ID_WORDPRESS) {
            val adapter = WordPressSourceAdapter(api = api, displayName = cfg.name, priorityProvider = { cfg.priority })
            val health = adapter.checkHealth()
            val hasItems = if (health.ok) {
                runCatching { api.items(page = 1, perPage = 1).items.isNotEmpty() }.getOrDefault(false)
            } else {
                false
            }
            ProviderDiagnostic(
                providerId = cfg.id,
                checking = false,
                connected = health.ok,
                contentAvailable = hasItems,
                statusMessage = if (health.ok) {
                    if (hasItems) "Conectado · Contenido disponible" else "Conectado · Sin títulos"
                } else {
                    "Sin conexión"
                },
                errorMessage = if (health.ok) null else health.message,
                lastCheckedMs = clockMs(),
                latencyMs = health.latencyMs,
            )
        } else {
            val adapter = JarContentSourceAdapter(
                id = cfg.id,
                displayName = cfg.name,
                priorityProvider = { cfg.priority },
                providerLoader = { providerManager.ensureContentLoaded(cfg).getOrNull() },
            )
            val health = adapter.checkHealth()
            ProviderDiagnostic(
                providerId = cfg.id,
                checking = false,
                connected = health.ok,
                contentAvailable = health.ok,
                statusMessage = if (health.ok) "Conectado · ${health.message}" else "Sin disponibilidad",
                errorMessage = if (health.ok) null else health.message,
                lastCheckedMs = clockMs(),
                latencyMs = health.latencyMs,
            )
        }

        map[cfg.id] = result
        _states.update { map.toMap() }
        return result
    }
}
