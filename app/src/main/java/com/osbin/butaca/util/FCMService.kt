package com.osbin.butaca.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.osbin.butaca.MainActivity
import com.osbin.butaca.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

class FCMService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "FCMService"
        const val CHANNEL_ID = "nexusfilm_notifications"
        private const val CHANNEL_NAME = "NexusFilm Notifications"

        const val EXTRA_POST_ID = "post_id"
        const val EXTRA_POST_TYPE = "post_type"
        const val EXTRA_NOTIFICATION_TITLE = "notification_title"
        const val EXTRA_NOTIFICATION_BODY = "notification_body"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        Log.d(TAG, "From: ${remoteMessage.from}")

        val title = remoteMessage.data["title"] ?: remoteMessage.notification?.title ?: "NexusFilm"
        val body = remoteMessage.data["body"] ?: remoteMessage.notification?.body ?: ""
        val imageUrl = remoteMessage.data["image"] ?: remoteMessage.notification?.imageUrl?.toString()
        val postId = remoteMessage.data["post_id"]?.toIntOrNull()
        val postType = remoteMessage.data["post_type"]

        if (!imageUrl.isNullOrBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                val bitmap = downloadImage(imageUrl)
                withContext(Dispatchers.Main) {
                    showNotification(title, body, bitmap, postId, postType)
                }
            }
        } else {
            showNotification(title, body, null, postId, postType)
        }
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "Refreshed FCM token: $token")
        subscribeToTopic()
    }

    private fun downloadImage(imageUrl: String): Bitmap? {
        return try {
            val conn = URL(imageUrl).openConnection().apply {
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            conn.getInputStream().use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Error descargando imagen de notificación: ${e.message}")
            null
        }
    }

    private fun showNotification(
        title: String,
        body: String,
        image: Bitmap?,
        postId: Int?,
        postType: String?,
    ) {
        createNotificationChannel()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (postId != null && postId > 0) putExtra(EXTRA_POST_ID, postId)
            if (!postType.isNullOrBlank()) putExtra(EXTRA_POST_TYPE, postType)
            putExtra(EXTRA_NOTIFICATION_TITLE, title)
            putExtra(EXTRA_NOTIFICATION_BODY, body)
        }

        val flags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        val requestCode = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
        val pendingIntent = PendingIntent.getActivity(this, requestCode, intent, flags)

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setSound(defaultSoundUri)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (image != null) {
            builder
                .setLargeIcon(image)
                .setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(image)
                        .bigLargeIcon(null as Bitmap?),
                )
        } else if (body.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(requestCode, builder.build())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Notificaciones de nuevas películas y series"
                enableLights(true)
                enableVibration(true)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun subscribeToTopic() {
        runCatching {
            FirebaseMessaging.getInstance().subscribeToTopic("all")
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        Log.d(TAG, "Suscrito al tópico: all")
                    } else {
                        Log.e(TAG, "Error al suscribirse al tópico all", task.exception)
                    }
                }
        }
    }
}
