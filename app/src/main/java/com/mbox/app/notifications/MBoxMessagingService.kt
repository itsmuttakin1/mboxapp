package com.mbox.app.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.mbox.app.MBoxApplication
import com.mbox.app.R
import com.mbox.app.activities.MainActivity
import com.mbox.app.activities.ProfileActivity
import com.mbox.app.utils.Constants
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

class MBoxMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = applicationContext as? MBoxApplication ?: return
        app.userRepository.updateFcmToken(token)
        FirebaseMessaging.getInstance().subscribeToTopic(Constants.FCM_TOPIC_ALL)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title ?: message.data["title"] ?: getString(R.string.app_name)
        val body = message.notification?.body ?: message.data["message"] ?: ""
        val imageUrl = message.notification?.imageUrl?.toString() ?: message.data["imageUrl"].orEmpty()
        val type = message.data["type"] ?: "general"

        saveToLocalHistory(title, body, imageUrl, type)
        showNotification(title, body, imageUrl, type)
    }

    private fun saveToLocalHistory(title: String, body: String, imageUrl: String, type: String) {
        val app = applicationContext as? MBoxApplication ?: return
        val current = try {
            JSONArray(app.cryptoPrefs.notificationHistoryJson)
        } catch (_: Exception) {
            JSONArray()
        }
        val item = JSONObject().apply {
            put("title", title)
            put("message", body)
            put("imageUrl", imageUrl)
            put("type", type)
            put("sentAt", System.currentTimeMillis())
        }
        val updated = JSONArray().apply { put(item) }
        for (i in 0 until minOf(current.length(), 29)) {
            updated.put(current.opt(i))
        }
        app.cryptoPrefs.notificationHistoryJson = updated.toString()
    }

    private fun showNotification(title: String, body: String, imageUrl: String, type: String) {
        val channelId = if (type == "warning") {
            getString(R.string.notification_channel_warnings_id)
        } else {
            getString(R.string.notification_channel_general_id)
        }

        val targetIntent = if (type == "warning") {
            Intent(this, ProfileActivity::class.java)
        } else {
            Intent(this, MainActivity::class.java).apply {
                putExtra("open_tab", "notices")
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            System.currentTimeMillis().toInt(),
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        val bitmap = loadBitmapSafe(imageUrl)
        if (bitmap != null) {
            builder.setLargeIcon(bitmap)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(bitmap)
                    .setSummaryText(body)
            )
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED || android.os.Build.VERSION.SDK_INT < 33
        ) {
            NotificationManagerCompat.from(this).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), builder.build())
        }
    }

    private fun loadBitmapSafe(urlString: String): Bitmap? {
        if (urlString.isBlank() || !urlString.startsWith("https://")) return null
        return try {
            URL(urlString).openStream().use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }
    }
}
