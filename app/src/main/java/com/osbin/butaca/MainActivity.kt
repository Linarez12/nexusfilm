package com.osbin.butaca

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.google.firebase.messaging.FirebaseMessaging
import com.osbin.butaca.data.AppSettings
import com.osbin.butaca.ui.navigation.AppNav
import com.osbin.butaca.ui.theme.Bg
import com.osbin.butaca.ui.theme.ButacaTheme
import com.osbin.butaca.ui.theme.IsDarkTheme
import com.osbin.butaca.util.FCMService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        private const val TAG = "MainActivity"
    }

    private var pendingNotificationPostId by mutableStateOf<Int?>(null)

    private val requestNotificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            Log.d(TAG, "Permiso de notificaciones otorgado")
            initFirebaseMessaging()
        } else {
            Log.d(TAG, "Permiso de notificaciones denegado")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        handleNotificationIntent(intent)
        requestNotificationPermission()
        val fromUpdateNotification = intent?.getBooleanExtra(com.osbin.butaca.update.AppUpdateManager.EXTRA_OPEN_UPDATE, false) == true
        com.osbin.butaca.update.AppUpdateManager.checkOnAppStart(this, forceOpenIfAvailable = fromUpdateNotification)
        lifecycleScope.launch(Dispatchers.IO) {
            initFirebaseMessaging()
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val store = ButacaApp.instance.settings
        setContent {
            val settings by store.settings.collectAsState(initial = AppSettings())
            ButacaTheme(settings) {
                // Iconos de la barra de estado claros u oscuros según el tema elegido
                val dark = IsDarkTheme
                val nav = Bg.toArgb()
                LaunchedEffect(dark, nav) {
                    enableEdgeToEdge(
                        statusBarStyle = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                        else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                        navigationBarStyle = if (dark) SystemBarStyle.dark(nav)
                        else SystemBarStyle.light(nav, nav),
                    )
                }
                AppNav(
                    notificationPostId = pendingNotificationPostId,
                    onNotificationConsumed = { pendingNotificationPostId = null },
                )
                if (com.osbin.butaca.util.AdManager.showAdDialog) {
                    com.osbin.butaca.ui.components.CustomAdDialog(
                        url = com.osbin.butaca.util.AdManager.currentAdUrl,
                        onDismiss = { com.osbin.butaca.util.AdManager.onAdDismissed() },
                    )
                }
                com.osbin.butaca.ui.components.UpdateDialog()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(com.osbin.butaca.update.AppUpdateManager.EXTRA_OPEN_UPDATE, false)) {
            com.osbin.butaca.update.AppUpdateManager.checkForUpdates(this, manual = true)
        }
        val postId = intent.getIntExtra(FCMService.EXTRA_POST_ID, -1)
            .takeIf { it > 0 }
            ?: intent.getStringExtra(FCMService.EXTRA_POST_ID)?.toIntOrNull()?.takeIf { it > 0 }
        if (postId != null) {
            pendingNotificationPostId = postId
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun initFirebaseMessaging() {
        runCatching {
            val fm = FirebaseMessaging.getInstance()
            fm.subscribeToTopic("all").addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    Log.d(TAG, "Suscrito al tópico: all")
                } else {
                    Log.e(TAG, "Error al suscribirse al tópico all", task.exception)
                }
            }
            fm.token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    Log.d(TAG, "FCM Registration Token: ${task.result}")
                } else {
                    Log.w(TAG, "No se pudo obtener el token FCM", task.exception)
                }
            }
        }.onFailure {
            Log.e(TAG, "Error inicializando FirebaseMessaging: ${it.message}")
        }
    }
}
