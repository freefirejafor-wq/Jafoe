package com.example.data.local

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ui.components.PipPlaybackBridge

/**
 * True Foreground Media Playback Service (FOREGROUND_SERVICE_MEDIA_PLAYBACK) that keeps
 * audio playing reliably when the screen is locked and renders native Lock-Screen &
 * Notification Shade media controls (-10s, Play/Pause, +10s, Stop).
 */
class BackgroundPlaybackService : Service() {

    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentTitle: String = "CineNova"
    private var currentSubtitle: String = "Playing in background"
    private var currentIsPlaying: Boolean = true

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        initMediaSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                PipPlaybackBridge.onStopBackgroundPlayback?.invoke()
                stopSelfSafely()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PLAY -> {
                PipPlaybackBridge.onTogglePlayPause?.invoke()
                currentIsPlaying = !currentIsPlaying
                updateSessionAndNotification()
                return START_STICKY
            }
            ACTION_REWIND -> {
                PipPlaybackBridge.onSeekBy?.invoke(-10_000L)
                return START_STICKY
            }
            ACTION_FORWARD -> {
                PipPlaybackBridge.onSeekBy?.invoke(10_000L)
                return START_STICKY
            }
            ACTION_UPDATE_STATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE)?.takeIf { it.isNotBlank() }
                if (title != null) currentTitle = title
                if (subtitle != null) currentSubtitle = subtitle
                currentIsPlaying = intent.getBooleanExtra(EXTRA_IS_PLAYING, currentIsPlaying)
                updateSessionAndNotification()
                return START_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE)?.takeIf { it.isNotBlank() }
                if (title != null) currentTitle = title
                if (subtitle != null) currentSubtitle = subtitle
                currentIsPlaying = intent?.getBooleanExtra(EXTRA_IS_PLAYING, true) ?: true
                isServiceRunning = true
                updateWakeLock(currentIsPlaying)
                val notification = buildMediaNotification()
                runCatching {
                    val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    } else {
                        0
                    }
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
                }.onFailure { err ->
                    Log.w(TAG, "Foreground media start failed: ${err.message}")
                    stopSelfSafely()
                }
                updateMediaSessionState()
                return START_STICKY
            }
        }
    }

    private fun initMediaSession() {
        runCatching {
            val session = MediaSession(this, "CineNovaBackgroundAudio")
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (!currentIsPlaying) {
                        PipPlaybackBridge.onTogglePlayPause?.invoke()
                        currentIsPlaying = true
                        updateSessionAndNotification()
                    }
                }

                override fun onPause() {
                    if (currentIsPlaying) {
                        PipPlaybackBridge.onTogglePlayPause?.invoke()
                        currentIsPlaying = false
                        updateSessionAndNotification()
                    }
                }

                override fun onFastForward() {
                    PipPlaybackBridge.onSeekBy?.invoke(10_000L)
                }

                override fun onRewind() {
                    PipPlaybackBridge.onSeekBy?.invoke(-10_000L)
                }

                override fun onStop() {
                    PipPlaybackBridge.onStopBackgroundPlayback?.invoke()
                    stopSelfSafely()
                }
            })
            session.isActive = true
            mediaSession = session
        }.onFailure {
            Log.w(TAG, "MediaSession init failed: ${it.message}")
        }
    }

    private fun updateSessionAndNotification() {
        updateWakeLock(currentIsPlaying)
        updateMediaSessionState()
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { mgr?.notify(NOTIFICATION_ID, buildMediaNotification()) }
    }

    private fun updateMediaSessionState() {
        val session = mediaSession ?: return
        runCatching {
            val metadata = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, currentTitle)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, currentSubtitle)
                .build()
            session.setMetadata(metadata)

            val stateCode = if (currentIsPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            val actions = PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_REWIND or
                PlaybackState.ACTION_FAST_FORWARD or
                PlaybackState.ACTION_STOP
            val state = PlaybackState.Builder()
                .setActions(actions)
                .setState(stateCode, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (currentIsPlaying) 1.0f else 0f)
                .build()
            session.setPlaybackState(state)
        }
    }

    private fun buildMediaNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun serviceActionPi(action: String, reqCode: Int): PendingIntent {
            val intent = Intent(this, BackgroundPlaybackService::class.java).apply {
                this.action = action
            }
            return PendingIntent.getService(
                this,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val playPauseIcon = if (currentIsPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseLabel = if (currentIsPlaying) "Pause" else "Play"

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val mediaStyle = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)
        mediaSession?.sessionToken?.let { token ->
            mediaStyle.setMediaSession(token)
        }

        return builder
            .setSmallIcon(R.drawable.ic_stat_cinenova)
            .setColor(0xFFE50914.toInt())
            .setContentTitle(currentTitle)
            .setContentText(currentSubtitle)
            .setContentIntent(contentPi)
            .setOngoing(currentIsPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_rew),
                    "-10s",
                    serviceActionPi(ACTION_REWIND, 101)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, playPauseIcon),
                    playPauseLabel,
                    serviceActionPi(ACTION_TOGGLE_PLAY, 102)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_ff),
                    "+10s",
                    serviceActionPi(ACTION_FORWARD, 103)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "Stop",
                    serviceActionPi(ACTION_STOP, 104)
                ).build()
            )
            .setStyle(mediaStyle)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Background Audio Playback",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps CineNova songs and audio playing when your screen is locked."
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        mgr.createNotificationChannel(channel)
    }

    private fun updateWakeLock(keepAwake: Boolean) {
        runCatching {
            if (keepAwake) {
                if (wakeLock == null) {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                    wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CineNova:BgAudioWakeLock")?.apply {
                        setReferenceCounted(false)
                    }
                }
                if (wakeLock?.isHeld == false) {
                    // Safety cap of 4 hours so wake lock can never leak indefinitely
                    wakeLock?.acquire(4L * 60L * 60L * 1000L)
                }
            } else {
                if (wakeLock?.isHeld == true) {
                    wakeLock?.release()
                }
            }
        }
    }

    private fun stopSelfSafely() {
        isServiceRunning = false
        updateWakeLock(false)
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    override fun onDestroy() {
        isServiceRunning = false
        updateWakeLock(false)
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
            mediaSession = null
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "CineNovaBgAudio"
        private const val CHANNEL_ID = "cinenova_bg_audio"
        private const val NOTIFICATION_ID = 49102

        const val ACTION_START = "com.example.action.BG_AUDIO_START"
        const val ACTION_UPDATE_STATE = "com.example.action.BG_AUDIO_UPDATE"
        const val ACTION_TOGGLE_PLAY = "com.example.action.BG_AUDIO_TOGGLE"
        const val ACTION_REWIND = "com.example.action.BG_AUDIO_REWIND"
        const val ACTION_FORWARD = "com.example.action.BG_AUDIO_FORWARD"
        const val ACTION_STOP = "com.example.action.BG_AUDIO_STOP"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"
        const val EXTRA_IS_PLAYING = "extra_is_playing"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        fun startOrUpdate(
            context: Context,
            title: String,
            subtitle: String,
            isPlaying: Boolean
        ) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, BackgroundPlaybackService::class.java).apply {
                action = if (isServiceRunning) ACTION_UPDATE_STATE else ACTION_START
                putExtra(EXTRA_TITLE, title.ifBlank { "CineNova" })
                putExtra(EXTRA_SUBTITLE, subtitle.ifBlank { "Playing in background" })
                putExtra(EXTRA_IS_PLAYING, isPlaying)
            }
            runCatching {
                if (isServiceRunning) {
                    appCtx.startService(intent)
                } else {
                    ContextCompat.startForegroundService(appCtx, intent)
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to start BackgroundPlaybackService: ${err.message}")
            }
        }

        fun updateIfRunning(
            context: Context,
            title: String,
            subtitle: String,
            isPlaying: Boolean
        ) {
            if (!isServiceRunning) return
            startOrUpdate(context, title, subtitle, isPlaying)
        }

        fun stop(context: Context) {
            if (!isServiceRunning) return
            isServiceRunning = false
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, BackgroundPlaybackService::class.java))
            }
        }
    }
}
