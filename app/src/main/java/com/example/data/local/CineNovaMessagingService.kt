package com.example.data.local

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.example.data.remote.RemoteConfigRepository
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Handles instant Admin Push Notifications sent from Firebase Cloud Messaging (FCM).
 * Supports MovieBox-style BigPicture artwork (`image`/`poster`/`backdrop`),
 * direct movie deep links (`id`, `title`, `detailPath`, `type`, `source`), and external `url`.
 */
class CineNovaMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (token.isNotBlank()) {
            Log.d(TAG, "FCM registration token refreshed (len=${token.length})")
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val appCtx = applicationContext
        ContentAlertScheduler.ensureNotificationChannel(appCtx)
        if (!ContentAlertScheduler.isAlertsEnabled(appCtx)) return
        if (!ContentAlertScheduler.canPostNotifications(appCtx)) return

        val title = message.notification?.title?.takeIf { it.isNotBlank() }
            ?: message.data["title"]?.takeIf { it.isNotBlank() }
            ?: "CineNova"
        val body = message.notification?.body?.takeIf { it.isNotBlank() }
            ?: message.data["body"]?.takeIf { it.isNotBlank() }
            ?: message.data["message"]?.takeIf { it.isNotBlank() }
            ?: return

        val imageUrl = message.notification?.imageUrl?.toString()?.takeIf { it.isNotBlank() }
            ?: message.data["image"]?.takeIf { it.isNotBlank() }
            ?: message.data["backdrop"]?.takeIf { it.isNotBlank() }
            ?: message.data["poster"].orEmpty()

        val contentId = message.data["id"]?.trim().orEmpty()
        val detailPath = message.data["detailPath"]?.trim().orEmpty()
        val mediaType = MediaCategoryType.fromRaw(message.data["type"].orEmpty())
        val source = message.data["source"]?.trim().orEmpty().ifBlank { "moviebox" }
        val actionUrl = RemoteConfigRepository.sanitizeHttpsUrl(message.data["url"].orEmpty())

        val launchIntent = when {
            contentId.isNotBlank() -> ContentAlertScheduler.buildWatchIntent(
                context = appCtx,
                item = MediaItem(
                    id = contentId,
                    title = title,
                    posterUrl = imageUrl,
                    backdropUrl = imageUrl,
                    mediaType = mediaType,
                    source = source,
                    detailPath = detailPath
                )
            )
            actionUrl.isNotBlank() -> Intent(Intent.ACTION_VIEW, Uri.parse(actionUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            else -> Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        }

        val bitmap = if (imageUrl.isNotBlank()) ContentAlertScheduler.loadNotificationBitmap(imageUrl) else null
        val notifId = nextNotifId.incrementAndGet()
        val pendingIntent = PendingIntent.getActivity(
            appCtx,
            notifId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        runCatching {
            val builder = NotificationCompat.Builder(appCtx, ContentAlertScheduler.CHANNEL_RELEASES_ID)
                .setSmallIcon(R.drawable.ic_stat_cinenova)
                .setColor(0xFF3B7BF8.toInt())
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)

            if (bitmap != null) {
                ContentAlertScheduler.applyMovieBoxNotificationStyle(
                    context = appCtx,
                    builder = builder,
                    title = title,
                    body = body,
                    metaText = "CineNova • New Update",
                    rawPoster = bitmap
                )
            } else {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
            }
            NotificationManagerCompat.from(appCtx).notify(notifId, builder.build())
        }.onFailure { err ->
            Log.w(TAG, "Failed to post FCM push notification: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "CineNovaFCM"
        private val nextNotifId = java.util.concurrent.atomic.AtomicInteger(60000)
    }
}
