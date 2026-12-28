package com.osbin.butaca.util

import android.app.Activity
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Administrador de anuncios Monetag (Direct Links con Custom Tabs) importado de Nexus.
 */
object AdManager {
    private const val TAG = "AdManager"

    // Enlaces directos proporcionados por el usuario en Nexus
    private const val MONETAG_LINK = "https://omg10.com/4/10706542"
    private const val NEW_PLATFORM_LINK = "https://omg10.com/4/9102887"

    var showAdDialog by mutableStateOf(false)
        private set
    var currentAdUrl by mutableStateOf("")
        private set
    private var useMonetag = true

    private var onAdClosed: (() -> Unit)? = null

    fun initialize(@Suppress("UNUSED_PARAMETER") activity: Activity? = null) {
        Log.d(TAG, "AdManager inicializado (Monetag Direct Links)")
    }

    fun showInterstitial(activity: Activity, onClosed: () -> Unit) {
        showInterstitial(onClosed)
    }

    fun showInterstitial(onClosed: () -> Unit) {
        if (showAdDialog) return
        onAdClosed = onClosed

        currentAdUrl = if (useMonetag) MONETAG_LINK else NEW_PLATFORM_LINK
        useMonetag = !useMonetag

        Log.d(TAG, "Mostrando anuncio Monetag: $currentAdUrl")
        showAdDialog = true
    }

    fun onAdDismissed() {
        showAdDialog = false
        val callback = onAdClosed
        onAdClosed = null
        callback?.invoke()
    }
}
