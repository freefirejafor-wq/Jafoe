package com.example.data.local

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import java.util.Locale

/**
 * Foreground service (`dataSync`) that keeps CineNova offline video downloads alive
 * even when the user switches apps, swipes CineNova out of Recents, or turns off the screen.
 */
class BackgroundDownloadService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        ensureChannel()
        acquireWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP || !shouldBeRunning.get()) {
            val notif = buildNotification("Downloads paused", 1, -1, "")
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(NOTIFICATION_ID, notif)
                }
            }
            stopForegroundSafely()
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        val activeCount = intent.getIntExtra(EXTRA_ACTIVE_COUNT, 1).coerceAtLeast(1)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Downloading video…" }
        val progressPct = intent.getIntExtra(EXTRA_PROGRESS_PCT, -1)
        val detail = intent.getStringExtra(EXTRA_DETAIL).orEmpty()
        val notif = buildNotification(title, activeCount, progressPct, detail)
        val startedFg = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            true
        }.getOrElse { err ->
            Log.w(TAG, "startForeground failed: ${err.message}")
            false
        }
        if (!startedFg) {
            stopForegroundSafely()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached (type=$fgsType), pausing active downloads gracefully.")
        runCatching { onTimeoutPauseCallback?.invoke() }
        releaseWakeLock()
        stopForegroundSafely()
        stopSelf(startId)
    }

    override fun onDestroy() {
        isServiceRunning = false
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep foreground service running so downloads continue uninterrupted after swiping from Recents
        super.onTaskRemoved(rootIntent)
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CineNova:DownloadWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            // Renew 60-minute lease on every active update so long 4K / batch queues never stall!
            wakeLock?.acquire(60L * 60L * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            wakeLock = null
        }
    }

    private fun stopForegroundSafely() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val ch = NotificationChannel(
                        CHANNEL_ID,
                        "Active Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Keeps movie and episode downloads running in the background"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(ch)
                }
            }
        }
    }

    private fun buildNotification(
        title: String,
        activeCount: Int,
        progressPct: Int,
        detail: String
    ) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(
            if (activeCount > 1) "$title (+${activeCount - 1} more)" else title
        )
        .setContentText(
            detail.ifBlank {
                if (progressPct >= 0) String.format(Locale.US, "Downloading • %d%%", progressPct)
                else "Downloading in background…"
            }
        )
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        .apply {
            if (progressPct in 0..100) setProgress(100, progressPct, false)
            else setProgress(0, 0, true)
        }
        .build()

    companion object {
        private const val TAG = "BgDownloadService"
        private const val CHANNEL_ID = "cinenova_bg_download_service"
        private const val NOTIFICATION_ID = 42001
        private const val ACTION_UPDATE = "com.example.action.UPDATE_BG_DOWNLOAD"
        private const val ACTION_STOP = "com.example.action.STOP_BG_DOWNLOAD"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_ACTIVE_COUNT = "extra_active_count"
        private const val EXTRA_PROGRESS_PCT = "extra_progress_pct"
        private const val EXTRA_DETAIL = "extra_detail"

        @Volatile
        private var isServiceRunning: Boolean = false

        @Volatile
        var onTimeoutPauseCallback: (() -> Unit)? = null

        fun startOrUpdate(
            context: Context,
            title: String,
            activeCount: Int,
            progressPct: Int = -1,
            detail: String = ""
        ) {
            runCatching {
                // Once the foreground service is already running, update its notification directly via
                // NotificationManager instead of calling startForegroundService() every ~900ms (which
                // throws ForegroundServiceStartNotAllowedException from the background on Android 12-15).
                if (isServiceRunning) {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    if (nm != null) {
                        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.stat_sys_download)
                            .setContentTitle(
                                if (activeCount > 1) "$title (+${activeCount - 1} more)" else title
                            )
                            .setContentText(
                                detail.ifBlank {
                                    if (progressPct >= 0) String.format(Locale.US, "Downloading • %d%%", progressPct)
                                    else "Downloading in background…"
                                }
                            )
                            .setOngoing(true)
                            .setOnlyAlertOnce(true)
                            .setSilent(true)
                            .setPriority(NotificationCompat.PRIORITY_LOW)
                            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                            .setContentIntent(
                                PendingIntent.getActivity(
                                    context,
                                    0,
                                    Intent(context, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                    },
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                )
                            )
                            .apply {
                                if (progressPct in 0..100) setProgress(100, progressPct, false)
                                else setProgress(0, 0, true)
                            }
                            .build()
                        nm.notify(NOTIFICATION_ID, notif)
                        return
                    }
                }
                shouldBeRunning.set(true)
                val intent = Intent(context, BackgroundDownloadService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_ACTIVE_COUNT, activeCount)
                    putExtra(EXTRA_PROGRESS_PCT, progressPct)
                    putExtra(EXTRA_DETAIL, detail)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        private val shouldBeRunning = java.util.concurrent.atomic.AtomicBoolean(false)

        fun stop(context: Context) {
            shouldBeRunning.set(false)
            isServiceRunning = false
            runCatching {
                val intent = Intent(context, BackgroundDownloadService::class.java).apply {
                    action = ACTION_STOP
                }
                context.stopService(intent)
            }
        }
    }
}
