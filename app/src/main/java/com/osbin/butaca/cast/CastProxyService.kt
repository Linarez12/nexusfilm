package com.osbin.butaca.cast

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.osbin.butaca.MainActivity
import com.osbin.butaca.R

/**
 * Servicio en primer plano que mantiene vivo [CastLocalProxy] mientras el Chromecast
 * reproduce un stream extraído que requiere cabeceras o CORS.
 */
class CastProxyService : Service() {
    companion object {
        private const val CHANNEL_ID = "butaca_cast_proxy"
        private const val NOTIFICATION_ID = 4102
        const val ACTION_START = "com.osbin.butaca.cast.START_PROXY"
        const val ACTION_STOP = "com.osbin.butaca.cast.STOP_PROXY"

        fun ensureRunning(context: Context): Int {
            val port = CastLocalProxy.start()
            val intent = Intent(context, CastProxyService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context.applicationContext, intent) }
            return port
        }

        fun stop(context: Context) {
            CastLocalProxy.stop()
            val intent = Intent(context, CastProxyService::class.java).setAction(ACTION_STOP)
            runCatching { context.applicationContext.startService(intent) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Transmisión a TV",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Mantiene activa la transmisión al Chromecast."
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            CastLocalProxy.stop()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        CastLocalProxy.start()
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Transmisión a TV activa")
            .setContentText("Enrutando el video al Chromecast…")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        CastLocalProxy.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
