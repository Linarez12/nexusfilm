package com.osbin.butaca.ui

import com.osbin.butaca.BuildConfig
import kotlinx.serialization.SerializationException

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

fun Throwable.friendly(): String {
    if (BuildConfig.SITE_URL.contains("tusitio.com", ignoreCase = true)) {
        return "Falta configurar la URL real de tu WordPress en BuildConfig.SITE_URL"
    }
    return when (this) {
        is java.net.UnknownHostException -> "No se pudo conectar con ${BuildConfig.SITE_URL} (sin internet o dominio inaccesible)"
        is java.net.SocketTimeoutException -> "El servidor tardó demasiado en responder"
        is javax.net.ssl.SSLException -> "Error de certificado SSL al conectar con ${BuildConfig.SITE_URL}"
        is SerializationException -> "El servidor respondió HTML en lugar de JSON (posible bloqueo anti-bot del hosting en ${BuildConfig.SITE_URL})"
        is retrofit2.HttpException -> {
            // WordPress manda {"code": "...", "message": "..."}: mostrar el motivo real
            val err = serverError()
            when {
                err?.first == "rest_no_route" -> "Ruta API no encontrada (404). Verifica que el tema Butaca esté activo en WordPress."
                err?.first == "not_found" -> "Este título ya no está disponible"
                err != null && err.second.isNotBlank() -> "Error del servidor (${code()}): ${err.second}"
                else -> "Error del servidor (${code()})"
            }
        }
        else -> message ?: "Algo salió mal"
    }
}

/** (code, message) del JSON de error de WordPress, si lo hay */
private fun retrofit2.HttpException.serverError(): Pair<String, String>? = runCatching {
    val body = response()?.errorBody()?.string().orEmpty()
    val obj = kotlinx.serialization.json.Json.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject
    fun str(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
    // WordPress a veces manda HTML dentro del mensaje: dejar solo el texto
    val clean = str("message").replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()
    str("code") to clean
}.getOrNull()
