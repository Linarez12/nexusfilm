package com.osbin.butaca.data.tmdb

import com.osbin.butaca.BuildConfig

enum class TmdbConnectionMode {
    DIRECT,
    PROXY,
}

/**
 * Configuración desacoplada para TMDB.
 * Soporta conexión directa (desarrollo) o proxy HTTPS (producción).
 */
data class TmdbConfig(
    val mode: TmdbConnectionMode = TmdbConnectionMode.DIRECT,
    val baseUrl: String = OFFICIAL_BASE_URL,
    val apiKey: String = "",
    val readAccessToken: String = "",
    val language: String = "es-MX",
) {
    val isConfigured: Boolean
        get() = when (mode) {
            TmdbConnectionMode.PROXY -> baseUrl.startsWith("https://", ignoreCase = true)
            TmdbConnectionMode.DIRECT -> apiKey.isNotBlank() || readAccessToken.isNotBlank()
        }

    companion object {
        const val OFFICIAL_BASE_URL = "https://api.themoviedb.org/3/"

        fun fromBuildConfig(): TmdbConfig {
            val proxy = BuildConfig.TMDB_PROXY_URL.trim()
            val key = BuildConfig.TMDB_API_KEY.trim()
            val token = BuildConfig.TMDB_READ_TOKEN.trim()
            return if (proxy.startsWith("https://", ignoreCase = true)) {
                TmdbConfig(
                    mode = TmdbConnectionMode.PROXY,
                    baseUrl = proxy.trimEnd('/') + "/",
                    apiKey = "",
                    readAccessToken = "",
                )
            } else {
                TmdbConfig(
                    mode = TmdbConnectionMode.DIRECT,
                    baseUrl = OFFICIAL_BASE_URL,
                    apiKey = key,
                    readAccessToken = token,
                )
            }
        }
    }
}

object TmdbAttribution {
    const val NOTICE_TEXT =
        "Este producto utiliza la API de TMDB, pero no está respaldado ni certificado por TMDB."
    const val OFFICIAL_URL = "https://www.themoviedb.org/"
    const val OFFICIAL_LOGO_URL =
        "https://www.themoviedb.org/assets/2/v4/logos/v2/blue_short-8e7b30f73a4020692ccca9c88bafe5dcb6f8a62a4c6bc55cd9ba82bb2cd95f6c.svg"
}
