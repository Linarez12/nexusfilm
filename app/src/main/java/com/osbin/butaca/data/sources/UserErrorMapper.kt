package com.osbin.butaca.data.sources

import android.util.Log
import androidx.media3.common.PlaybackException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Traduce errores técnicos de red, extracción, caducidad, CAPTCHA y Media3
 * a mensajes claros y naturales en español para el usuario, registrando los
 * detalles técnicos únicamente en los logs internos.
 */
object UserErrorMapper {
    private const val TAG = "ButacaErrors"

    fun fromResolutionReason(rawReason: String, throwable: Throwable? = null): String {
        if (throwable != null) {
            runCatching { Log.w(TAG, "Resolution error: $rawReason (${throwable.javaClass.simpleName}: ${throwable.message})") }
        } else if (rawReason.isNotBlank()) {
            runCatching { Log.w(TAG, "Resolution reason: $rawReason") }
        }

        if (throwable is UnknownHostException || throwable is ConnectException) {
            return "No se pudo conectar con el servidor. Revisá tu conexión."
        }
        if (throwable is SocketTimeoutException) {
            return "El servidor tardó demasiado en responder. Intentá nuevamente."
        }

        val lower = rawReason.lowercase()
        return when {
            lower.contains("captcha") || lower.contains("antibot") || lower.contains("verificación humana") ->
                "Este servidor necesita una verificación antes de reproducir."
            lower.contains("expirad") || lower.contains("caducad") ->
                "Este enlace ha caducado. Probá con otro servidor."
            lower.contains("tiempo") || lower.contains("timeout") ->
                "El servidor tardó demasiado en responder. Intentá nuevamente."
            lower.contains("http 404") || lower.contains("http 410") || lower.contains("no disponible") || lower.contains("caído") ->
                "Este servidor no está disponible en este momento."
            lower.contains("conexión") || lower.contains("red") || lower.contains("socket") || lower.contains("connect") ->
                "No se pudo conectar con el servidor. Revisá tu conexión."
            lower.contains("formato") || lower.contains("mime") || lower.contains("compatible") ->
                "Este formato de video no es compatible."
            else ->
                "No se pudo encontrar un enlace de reproducción."
        }
    }

    fun fromPlaybackException(e: PlaybackException): String =
        fromPlaybackErrorCode(e.errorCode, e.errorCodeName, e.message, e)

    fun fromPlaybackErrorCode(
        errorCode: Int,
        errorCodeName: String = "",
        rawMessage: String? = null,
        throwable: Throwable? = null,
    ): String {
        runCatching {
            Log.e(TAG, "Playback error code=$errorCode ($errorCodeName): $rawMessage", throwable)
        }
        return when (errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                "No se pudo conectar con el servidor. Revisá tu conexión."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT ->
                "El servidor tardó demasiado en responder. Intentá nuevamente."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "Este servidor no está disponible en este momento."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "Este formato de video no es compatible."
            else ->
                "No se pudo reproducir el video. Probá con otra fuente."
        }
    }
}
