package com.example.data.local

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.example.data.remote.MovieBoxDirectClient
import com.example.data.remote.RemoteAppConfig
import com.example.data.remote.RemoteConfigRepository
import com.example.ui.components.isAndroidTvDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * MovieBox-style zero-server background notification engine using Android JobScheduler.
 * - First auto notification fires 10 minutes after launch.
 * - Repeats automatically every 3 hours (remotely configurable from Admin Panel).
 * - Local 28-item pool (seedLocalPushPool) works even on weak networks and loops seamlessly.
 * - Swiping away an auto notification immediately shows the next movie (PushDismissReceiver),
 *   capped by daily limit (default 5/day, remotely configurable 0..50 or ON/OFF).
 */
class ContentAlertJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runningJobs = java.util.concurrent.ConcurrentHashMap<Int, kotlinx.coroutines.Job>()

    override fun onStartJob(params: JobParameters?): Boolean {
        val appCtx = applicationContext
        val jobId = params?.jobId ?: ContentAlertScheduler.JOB_ID
        val isFirstShot = jobId == ContentAlertScheduler.FIRST_JOB_ID
        if (!ContentAlertScheduler.isAlertsEnabled(appCtx) ||
            !ContentAlertScheduler.isRemotePushEnabled(appCtx) ||
            !ContentAlertScheduler.canPostNotifications(appCtx)
        ) {
            jobFinished(params, false)
            return false
        }

        runningJobs.remove(jobId)?.cancel()
        val job = jobScope.launch {
            try {
                if (isFirstShot) {
                    val posted = ContentAlertScheduler.postNextFromPoolOrRemote(appCtx, fromDismiss = false)
                    if (posted) {
                        ContentAlertScheduler.markFirstAutoDone(appCtx)
                    }
                } else {
                    ContentAlertScheduler.checkAndNotifyNow(appCtx, respectCooldown = true)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Background content alert check failed: ${e.message}")
            } finally {
                runningJobs.remove(jobId)
                jobFinished(params, false)
            }
        }
        runningJobs[jobId] = job
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        val jobId = params?.jobId
        if (jobId != null) {
            runningJobs.remove(jobId)?.cancel()
        } else {
            runningJobs.values.forEach { it.cancel() }
            runningJobs.clear()
        }
        return true
    }

    override fun onDestroy() {
        jobScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ContentAlertJob"
    }
}

/**
 * Fires when a user swipes away an auto trending notification and immediately rotates to the next
 * cached movie (up to the Admin Panel daily cap, default 5/day, range 0..50).
 */
class PushDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ContentAlertScheduler.ACTION_PUSH_DISMISSED) return
        val appCtx = context.applicationContext
        if (!ContentAlertScheduler.isAlertsEnabled(appCtx) ||
            !ContentAlertScheduler.isRemotePushEnabled(appCtx) ||
            !ContentAlertScheduler.canPostNotifications(appCtx)
        ) {
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ContentAlertScheduler.postNextFromPoolOrRemote(appCtx, fromDismiss = true)
            } catch (e: Exception) {
                Log.w("PushDismissReceiver", "Swipe-next push failed: ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}

/**
 * Automatically restores scheduled auto-notifications after a phone reboot or app update
 * so all users continue receiving trending movie poster alerts reliably.
 */
class PushBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            val appCtx = context.applicationContext
            ContentAlertScheduler.ensureNotificationChannel(appCtx)
            ContentAlertScheduler.schedule(appCtx)
        }
    }
}

object ContentAlertScheduler {
    private const val TAG = "ContentAlertSched"
    const val JOB_ID = 77421
    const val FIRST_JOB_ID = 77422
    const val NOTIF_ID_AUTO_MOVIE = 52002
    const val ACTION_PUSH_DISMISSED = "com.example.action.CINENOVA_PUSH_DISMISSED"

    const val CHANNEL_RELEASES_ID = "cinenova_new_releases"
    const val CHANNEL_REMINDERS_ID = "cinenova_continue_reminders"

    private const val PREFS_NAME = "cinenova_alerts_prefs"
    private const val KEY_ALERTS_ENABLED = "alerts_enabled"
    private const val KEY_REMOTE_PUSH_ENABLED = "remote_auto_push_enabled"
    private const val KEY_REMOTE_DAILY_CAP = "remote_auto_push_daily_cap"
    private const val KEY_REMOTE_INTERVAL_MIN = "remote_auto_push_interval_min"
    private const val KEY_REMOTE_FIRST_DELAY_MIN = "remote_auto_push_first_delay_min"
    private const val KEY_LAST_NOTICE_SIG = "last_notice_sig"
    private const val KEY_LAST_AUTO_ALERT_MS = "last_auto_alert_ms"
    private const val KEY_LAST_RESUME_REMIND_MS = "last_resume_remind_ms"
    private const val KEY_FIRST_AUTO_DONE = "first_auto_done_v3"
    private const val KEY_POOL_JSON = "local_push_pool_v3"
    private const val KEY_POOL_CURSOR = "local_push_pool_cursor_v3"
    private const val KEY_DAILY_DATE = "auto_push_daily_date_v3"
    private const val KEY_DAILY_COUNT = "auto_push_daily_count_v3"

    private const val MAX_POOL_SIZE = 28
    private const val DEFAULT_DAILY_CAP = 5
    private const val DEFAULT_INTERVAL_MIN = 180 // Every 3 hours
    private const val DEFAULT_FIRST_DELAY_MIN = 10 // First auto push after 10 minutes
    private const val RESUME_STALE_MS = 6 * 60 * 60 * 1000L
    private const val RESUME_COOLDOWN_MS = 18 * 60 * 60 * 1000L

    fun isAlertsEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ALERTS_ENABLED, true)
    }

    fun setAlertsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALERTS_ENABLED, enabled)
            .apply()
        if (enabled) schedule(context) else cancel(context)
    }

    fun isRemotePushEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_REMOTE_PUSH_ENABLED, true)
    }

    fun getDailyCap(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_REMOTE_DAILY_CAP, DEFAULT_DAILY_CAP)
            .coerceIn(0, 50)
    }

    fun markFirstAutoDone(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FIRST_AUTO_DONE, true)
            .apply()
    }

    /**
     * Live-syncs Admin Panel push controls (ON/OFF, daily swipe cap 0..50, interval, first delay)
     * and fires any new Admin Notice immediately.
     */
    fun applyRemotePushSettings(context: Context, cfg: RemoteAppConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prevInterval = prefs.getInt(KEY_REMOTE_INTERVAL_MIN, DEFAULT_INTERVAL_MIN)
        val prevEnabled = prefs.getBoolean(KEY_REMOTE_PUSH_ENABLED, true)
        val newCap = cfg.autoPushDailyCap.coerceIn(0, 50)
        val newInterval = cfg.autoPushIntervalMinutes.coerceIn(15, 1440)
        val newFirstDelay = cfg.autoPushFirstDelayMinutes.coerceIn(1, 120)

        prefs.edit()
            .putBoolean(KEY_REMOTE_PUSH_ENABLED, cfg.autoPushEnabled)
            .putInt(KEY_REMOTE_DAILY_CAP, newCap)
            .putInt(KEY_REMOTE_INTERVAL_MIN, newInterval)
            .putInt(KEY_REMOTE_FIRST_DELAY_MIN, newFirstDelay)
            .apply()

        if (!cfg.autoPushEnabled) {
            cancel(context)
        } else if (!prevEnabled || prevInterval != newInterval) {
            cancel(context)
            schedule(context)
        }

        // Fire new Admin Poster Push immediately if sent from CineNova Admin app
        val hasPosterPush = cfg.instantPushId.isNotBlank() && cfg.instantPushTitle.isNotBlank()
        if (hasPosterPush && isAlertsEnabled(context) && canPostNotifications(context)) {
            val pushKey = "instant_push_${cfg.instantPushId}"
            if (prefs.getString(KEY_LAST_NOTICE_SIG, "") != pushKey) {
                prefs.edit().putString(KEY_LAST_NOTICE_SIG, pushKey).apply()
                ensureNotificationChannel(context)
                val targetIntent = if (cfg.instantPushActionUrl.startsWith("https://", ignoreCase = true)) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(cfg.instantPushActionUrl)).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                } else {
                    defaultOpenIntent(context)
                }
                postContentNotification(
                    context = context,
                    channelId = CHANNEL_RELEASES_ID,
                    notifId = 52002,
                    title = cfg.instantPushTitle,
                    body = cfg.instantPushBody.ifBlank { "Tap to watch in crisp HD on CineNova." },
                    imageUrl = cfg.instantPushImageUrl,
                    actionLabel = cfg.instantPushActionLabel.ifBlank { "Watch Now" },
                    deepLinkIntent = targetIntent,
                    enableSwipeNext = false,
                    preferSynopsisExpand = true
                )
            }
        } else if (cfg.hasActiveNotice && isAlertsEnabled(context) && canPostNotifications(context)) {
            // Fire new Admin Broadcast Notice immediately if active and unseen
            val sig = "${cfg.noticeTitle}|${cfg.noticeMessage}".hashCode().toString()
            if (prefs.getString(KEY_LAST_NOTICE_SIG, "") != sig) {
                prefs.edit().putString(KEY_LAST_NOTICE_SIG, sig).apply()
                ensureNotificationChannel(context)
                val targetIntent = if (cfg.noticeActionUrl.startsWith("https://", ignoreCase = true)) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(cfg.noticeActionUrl)).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                } else {
                    defaultOpenIntent(context)
                }
                postContentNotification(
                    context = context,
                    channelId = CHANNEL_RELEASES_ID,
                    notifId = 52001,
                    title = cfg.noticeTitle.ifBlank { "CineNova Update" },
                    body = cfg.noticeMessage,
                    imageUrl = "",
                    actionLabel = cfg.noticeActionLabel.ifBlank { "Open CineNova" },
                    deepLinkIntent = targetIntent,
                    enableSwipeNext = false,
                    preferSynopsisExpand = true
                )
            }
        }
    }

    /**
     * Caches up to 28 trending Movies/Series/Anime/K-Drama locally on-device whenever Home loads.
     * Works smoothly even on weak networks and loops back cleanly from index 0 when exhausted.
     */
    fun seedLocalPushPool(context: Context, items: List<MediaItem>) {
        if (items.isEmpty()) return
        val cleaned = items
            .filter {
                it.id.isNotBlank() &&
                    it.title.isNotBlank() &&
                    (it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank()) &&
                    !it.source.equals("youtube", ignoreCase = true)
            }
            .distinctBy { "${it.source}:${it.id}" }
            .take(MAX_POOL_SIZE)
        if (cleaned.isEmpty()) return

        runCatching {
            val arr = JSONArray()
            cleaned.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("description", item.description.take(280))
                        put("posterUrl", item.posterUrl)
                        put("backdropUrl", item.backdropUrl)
                        put("year", item.year)
                        put("rating", item.rating)
                        put("mediaType", item.mediaType.wireValue)
                        put("source", item.source.ifBlank { "moviebox" })
                        put("detailPath", item.detailPath)
                    }
                )
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_POOL_JSON, arr.toString())
                .apply()
        }.onFailure {
            Log.w(TAG, "Failed to seed local push pool: ${it.message}")
        }
    }

    private fun loadLocalPushPool(prefs: SharedPreferences): List<MediaItem> {
        val raw = prefs.getString(KEY_POOL_JSON, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val title = o.optString("title").trim()
                    if (id.isBlank() || title.isBlank()) continue
                    add(
                        MediaItem(
                            id = id,
                            title = title,
                            description = o.optString("description").trim(),
                            posterUrl = o.optString("posterUrl").trim(),
                            backdropUrl = o.optString("backdropUrl").trim(),
                            year = o.optString("year").trim(),
                            rating = o.optString("rating").trim(),
                            mediaType = MediaCategoryType.fromRaw(o.optString("mediaType")),
                            source = o.optString("source").trim().ifBlank { "moviebox" },
                            detailPath = o.optString("detailPath").trim()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_RELEASES_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_RELEASES_ID,
                            "New Movies & Trending Alerts",
                            NotificationManager.IMPORTANCE_HIGH
                        ).apply {
                            description = "Rich poster alerts when new hit movies, series, or anime arrive"
                        }
                    )
                }
                if (nm.getNotificationChannel(CHANNEL_REMINDERS_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_REMINDERS_ID,
                            "Continue Watching Reminders",
                            NotificationManager.IMPORTANCE_DEFAULT
                        ).apply {
                            description = "Reminds you to finish movies and episodes you started"
                        }
                    )
                }
            }
        }
    }

    fun schedule(context: Context) {
        if (!isAlertsEnabled(context) || !isRemotePushEnabled(context)) return
        ensureNotificationChannel(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val firstDelayMs = prefs.getInt(KEY_REMOTE_FIRST_DELAY_MIN, DEFAULT_FIRST_DELAY_MIN)
            .coerceIn(1, 120) * 60_000L
        val intervalMs = prefs.getInt(KEY_REMOTE_INTERVAL_MIN, DEFAULT_INTERVAL_MIN)
            .coerceIn(15, 1440) * 60_000L

        runCatching {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val component = ComponentName(context, ContentAlertJobService::class.java)

            // 1. One-shot first auto push after 10 minutes (persists across reboots)
            if (!prefs.getBoolean(KEY_FIRST_AUTO_DONE, false) && scheduler.getPendingJob(FIRST_JOB_ID) == null) {
                val firstInfo = JobInfo.Builder(FIRST_JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(firstDelayMs)
                    .setOverrideDeadline(firstDelayMs + 2 * 60_000L)
                    .setPersisted(true)
                    .build()
                scheduler.schedule(firstInfo)
            }

            // 2. Repeating auto push every 3 hours (default 180 min, persists across reboots)
            if (scheduler.getPendingJob(JOB_ID) == null) {
                val periodicInfo = JobInfo.Builder(JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(intervalMs)
                    .setPersisted(true)
                    .build()
                scheduler.schedule(periodicInfo)
            }
        }.onFailure {
            Log.w(TAG, "Unable to schedule ContentAlertJobService: ${it.message}")
        }
    }

    /**
     * Resilient catch-up check triggered when the app starts/resumes so phones with aggressive
     * battery savers (e.g. ColorOS/MIUI) still deliver due movie alerts and re-arm the job.
     */
    suspend fun catchUpIfDue(context: Context) {
        if (!isAlertsEnabled(context) || !isRemotePushEnabled(context)) return
        ensureNotificationChannel(context)
        schedule(context)
        if (!canPostNotifications(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val intervalMs = prefs.getInt(KEY_REMOTE_INTERVAL_MIN, DEFAULT_INTERVAL_MIN)
            .coerceIn(15, 1440) * 60_000L
        val lastAuto = prefs.getLong(KEY_LAST_AUTO_ALERT_MS, 0L)
        if (lastAuto > 0L && now - lastAuto >= intervalMs) {
            checkAndNotifyNow(context, respectCooldown = true)
        }
    }

    fun cancel(context: Context) {
        runCatching {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            scheduler?.cancel(JOB_ID)
            scheduler?.cancel(FIRST_JOB_ID)
        }
    }

    private fun todayStamp(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    private fun canConsumeDailyQuota(prefs: SharedPreferences, context: Context): Boolean {
        val cap = getDailyCap(context)
        if (cap <= 0) return false
        val today = todayStamp()
        val storedDate = prefs.getString(KEY_DAILY_DATE, "").orEmpty()
        val used = if (storedDate == today) prefs.getInt(KEY_DAILY_COUNT, 0) else 0
        return used < cap
    }

    private fun incrementDailyQuota(prefs: SharedPreferences) {
        val today = todayStamp()
        val storedDate = prefs.getString(KEY_DAILY_DATE, "").orEmpty()
        val used = if (storedDate == today) prefs.getInt(KEY_DAILY_COUNT, 0) else 0
        prefs.edit()
            .putString(KEY_DAILY_DATE, today)
            .putInt(KEY_DAILY_COUNT, used + 1)
            .apply()
    }

    suspend fun checkAndNotifyNow(context: Context, respectCooldown: Boolean = true) {
        if (!isAlertsEnabled(context) || !isRemotePushEnabled(context) || !canPostNotifications(context)) return
        ensureNotificationChannel(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 1. Live Admin Broadcast Notice + push cap sync
        val remoteRes = runCatching {
            RemoteConfigRepository().fetchConfig("", isTvDevice = context.isAndroidTvDevice())
        }.getOrNull()
        val cfg = remoteRes?.config
        if (cfg != null) {
            val prevNotice = prefs.getString(KEY_LAST_NOTICE_SIG, "").orEmpty()
            applyRemotePushSettings(context, cfg)
            val newNotice = prefs.getString(KEY_LAST_NOTICE_SIG, "").orEmpty()
            if (newNotice.isNotBlank() && newNotice != prevNotice) return
            if (!cfg.autoPushEnabled) return
        }

        val now = System.currentTimeMillis()
        val intervalMs = prefs.getInt(KEY_REMOTE_INTERVAL_MIN, DEFAULT_INTERVAL_MIN)
            .coerceIn(15, 1440) * 60_000L
        val minCooldownMs = (intervalMs * 0.75).toLong().coerceAtLeast(15 * 60_000L)
        val lastAuto = prefs.getLong(KEY_LAST_AUTO_ALERT_MS, 0L)
        if (respectCooldown && lastAuto > 0L && now - lastAuto < minCooldownMs) {
            return
        }

        // 2. Post next trending movie from the 28-item local pool (refreshing from MovieBox if empty)
        val postedMovie = postNextFromPoolOrRemote(context, fromDismiss = false)
        if (postedMovie) return

        // 3. Smart Continue Watching Reminder (after 6h idle)
        val lastResumeRemind = prefs.getLong(KEY_LAST_RESUME_REMIND_MS, 0L)
        if (now - lastResumeRemind >= RESUME_COOLDOWN_MS) {
            val historyList = runCatching {
                CinePulseDatabase.getInstance(context).libraryDao().observeHistory().firstOrNull()
            }.getOrNull().orEmpty()
            val pendingItem = historyList.firstOrNull { entry ->
                entry.progressFraction in 0.08f..0.88f &&
                    entry.durationMs > 60_000L &&
                    (now - entry.updatedAtMillis) >= RESUME_STALE_MS
            }
            if (pendingItem != null) {
                prefs.edit()
                    .putLong(KEY_LAST_RESUME_REMIND_MS, now)
                    .putLong(KEY_LAST_AUTO_ALERT_MS, now)
                    .apply()
                val pct = (pendingItem.progressFraction * 100).toInt().coerceIn(1, 99)
                val epLabel = if (pendingItem.mediaType != MediaCategoryType.MOVIE.wireValue) {
                    " (S${pendingItem.season} E${pendingItem.episode})"
                } else ""
                postContentNotification(
                    context = context,
                    channelId = CHANNEL_REMINDERS_ID,
                    notifId = 52004,
                    title = "Continue watching: ${pendingItem.title}$epLabel",
                    body = "You're $pct% in — pick up right where you left off.",
                    imageUrl = pendingItem.posterUrl,
                    actionLabel = "Resume",
                    deepLinkIntent = buildWatchIntent(
                        context = context,
                        item = MediaItem(
                            id = pendingItem.contentId,
                            title = pendingItem.title,
                            posterUrl = pendingItem.posterUrl,
                            backdropUrl = pendingItem.posterUrl,
                            mediaType = MediaCategoryType.fromRaw(pendingItem.mediaType),
                            source = pendingItem.source
                        ),
                        season = pendingItem.season,
                        episode = pendingItem.episode,
                        resumeMs = pendingItem.positionMs
                    ),
                    enableSwipeNext = false,
                    preferSynopsisExpand = true
                )
            }
        }
    }

    suspend fun postNextFromPoolOrRemote(context: Context, fromDismiss: Boolean): Boolean {
        if (!isAlertsEnabled(context) || !isRemotePushEnabled(context) || !canPostNotifications(context)) {
            return false
        }
        ensureNotificationChannel(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!canConsumeDailyQuota(prefs, context)) {
            return false
        }

        var pool = loadLocalPushPool(prefs)
        if (pool.isEmpty()) {
            val mbClient = MovieBoxDirectClient()
            val fetched = runCatching {
                val home = mbClient.getHome(lang = "en", safeMode = true)
                val trending = mbClient.getTrending(page = 1, lang = "en", safeMode = true)
                (home.banners + trending + home.sections.flatMap { it.items })
            }.getOrDefault(emptyList())
            if (fetched.isNotEmpty()) {
                seedLocalPushPool(context, fetched)
                pool = loadLocalPushPool(prefs)
            }
        }
        if (pool.isEmpty()) return false

        val cursor = prefs.getInt(KEY_POOL_CURSOR, 0).coerceAtLeast(0)
        val pickIndex = cursor % pool.size
        val item = pool[pickIndex]

        val enrichedItem = if (item.description.isBlank() &&
            item.source.equals("moviebox", ignoreCase = true) &&
            item.id.all(Char::isDigit)
        ) {
            val liveDesc = fetchMovieBoxSynopsis(item.id)
            if (liveDesc.isNotBlank()) item.copy(description = liveDesc) else item
        } else {
            item
        }

        val (headline, bodyText, metaBadge) = buildMovieBoxStyleCopy(enrichedItem, pickIndex)
        val artworkUrl = enrichedItem.posterUrl.ifBlank { enrichedItem.backdropUrl }

        prefs.edit()
            .putInt(KEY_POOL_CURSOR, (pickIndex + 1) % pool.size)
            .putLong(KEY_LAST_AUTO_ALERT_MS, System.currentTimeMillis())
            .apply()
        incrementDailyQuota(prefs)

        postContentNotification(
            context = context,
            channelId = CHANNEL_RELEASES_ID,
            notifId = NOTIF_ID_AUTO_MOVIE,
            title = headline,
            body = bodyText,
            imageUrl = artworkUrl,
            actionLabel = "Watch Now",
            deepLinkIntent = buildWatchIntent(context, enrichedItem),
            enableSwipeNext = true,
            preferSynopsisExpand = enrichedItem.description.isNotBlank() || !fromDismiss,
            metaText = metaBadge
        )
        return true
    }

    /**
     * 5 catchy MovieBox-style headline templates + real synopsis + clean meta badge.
     */
    private fun buildMovieBoxStyleCopy(item: MediaItem, index: Int): Triple<String, String, String> {
        val t = item.title.trim()
        val headline = when (index % 5) {
            0 -> "Your friends are watching $t—join them!"
            1 -> "\"$t\" is calling..."
            2 -> "Everyone's watching $t 🍿"
            3 -> "🔥 Hot Drop: $t"
            else -> "Don't miss $t tonight!"
        }
        val cleanDesc = item.description
            .replace(Regex("\\s+"), " ")
            .trim()
        val meta = buildList {
            if (item.year.isNotBlank()) add(item.year)
            if (item.rating.isNotBlank() && item.rating != "0") add("★ ${item.rating}")
            when (item.mediaType) {
                MediaCategoryType.SERIES -> add("Series")
                MediaCategoryType.ANIME -> add("Anime")
                MediaCategoryType.DRAMA -> add("Drama")
                else -> add("HD Movie")
            }
        }.joinToString(" • ")

        val body = when {
            cleanDesc.isNotBlank() && cleanDesc.startsWith(t, ignoreCase = true) -> cleanDesc.take(220)
            cleanDesc.isNotBlank() -> "$t: ${cleanDesc.take(210)}"
            meta.isNotBlank() -> "$meta • Tap to stream in crisp HD & 4K."
            else -> "Tap to stream in crisp HD & 4K."
        }
        val badge = if (meta.isNotBlank()) "$meta  •  Watch Now" else "Watch Now"
        return Triple(headline, body, badge)
    }

    private fun fetchMovieBoxSynopsis(subjectId: String): String {
        if (subjectId.isBlank() || !subjectId.all(Char::isDigit)) return ""
        var conn: HttpURLConnection? = null
        return runCatching {
            val url = URL("https://movieboxhd.net/wefeed-h5api-bff/detail?subjectId=$subjectId")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                setRequestProperty("Referer", MovieBoxDirectClient.DEFAULT_REFERER)
                setRequestProperty("Accept", "application/json")
            }
            if (conn?.responseCode !in 200..299) return@runCatching ""
            val txt = conn?.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            JSONObject(txt)
                .optJSONObject("data")
                ?.optJSONObject("subject")
                ?.optString("description")
                .orEmpty()
                .trim()
        }.getOrDefault("").also {
            runCatching { conn?.disconnect() }
        }
    }

    internal fun buildWatchIntent(
        context: Context,
        item: MediaItem,
        season: Int = 1,
        episode: Int = 1,
        resumeMs: Long = 0L
    ): Intent {
        val uriBuilder = Uri.Builder()
            .scheme("cinenova")
            .authority("watch")
            .appendQueryParameter("id", item.id)
            .appendQueryParameter("title", item.title)
            .appendQueryParameter("source", item.source.ifBlank { "moviebox" })
            .appendQueryParameter("type", item.mediaType.wireValue)
        if (item.posterUrl.isNotBlank()) uriBuilder.appendQueryParameter("poster", item.posterUrl)
        if (item.backdropUrl.isNotBlank()) uriBuilder.appendQueryParameter("backdrop", item.backdropUrl)
        if (item.year.isNotBlank()) uriBuilder.appendQueryParameter("year", item.year)
        if (item.rating.isNotBlank()) uriBuilder.appendQueryParameter("rating", item.rating)
        if (item.detailPath.isNotBlank()) uriBuilder.appendQueryParameter("detailPath", item.detailPath)
        if (resumeMs > 0L || season > 1 || episode > 1) {
            uriBuilder.appendQueryParameter("season", season.coerceAtLeast(1).toString())
            uriBuilder.appendQueryParameter("episode", episode.coerceAtLeast(1).toString())
            uriBuilder.appendQueryParameter("resumeMs", resumeMs.coerceAtLeast(0L).toString())
        }
        return Intent(Intent.ACTION_VIEW, uriBuilder.build(), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
    }

    private fun defaultOpenIntent(context: Context): Intent {
        return Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
    }

    internal fun loadNotificationBitmap(rawUrl: String): Bitmap? {
        val clean = rawUrl.trim()
        if (!clean.startsWith("https://", ignoreCase = true) && !clean.startsWith("http://", ignoreCase = true)) {
            return null
        }
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) CineNova")
            }
            if (conn?.responseCode !in 200..299) return@runCatching null
            val maxBytes = 2 * 1024 * 1024
            val bytes = conn?.inputStream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (total < maxBytes) {
                    val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                }
                if (total >= maxBytes) return@use ByteArray(0)
                out.toByteArray()
            } ?: return@runCatching null
            if (bytes.isEmpty()) return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val maxDim = 480
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        }.getOrNull().also {
            runCatching { conn?.disconnect() }
        }
    }

    internal fun roundCornersCenterCrop(src: Bitmap, targetW: Int, targetH: Int, radiusPx: Float): Bitmap {
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, targetW.toFloat(), targetH.toFloat())
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)

        val scale = maxOf(
            targetW.toFloat() / src.width.coerceAtLeast(1),
            targetH.toFloat() / src.height.coerceAtLeast(1)
        )
        val dx = (targetW - src.width * scale) / 2f
        val dy = (targetH - src.height * scale) / 2f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(src, matrix, paint)
        return out
    }

    internal fun applyMovieBoxNotificationStyle(
        context: Context,
        builder: NotificationCompat.Builder,
        title: String,
        body: String,
        metaText: String,
        rawPoster: Bitmap?
    ) {
        val density = context.resources.displayMetrics.density
        val collapsedPoster = rawPoster?.let {
            runCatching {
                roundCornersCenterCrop(
                    src = it,
                    targetW = (44 * density).toInt().coerceIn(72, 128),
                    targetH = (60 * density).toInt().coerceAtLeast(120),
                    radiusPx = 9f * density
                )
            }.getOrNull()
        }
        val expandedPoster = rawPoster?.let {
            runCatching {
                roundCornersCenterCrop(
                    src = it,
                    targetW = (74 * density).toInt().coerceAtLeast(148),
                    targetH = (104 * density).toInt().coerceAtLeast(208),
                    radiusPx = 11f * density
                )
            }.getOrNull()
        }

        val subtitle = metaText.substringBefore("  •  Watch Now").trim().ifBlank { body }

        val collapsedView = RemoteViews(context.packageName, R.layout.cn_notif_collapsed).apply {
            setTextViewText(R.id.cn_notif_title, title)
            setTextViewText(R.id.cn_notif_subtitle, subtitle)
            if (collapsedPoster != null) {
                setImageViewBitmap(R.id.cn_notif_poster, collapsedPoster)
                setViewVisibility(R.id.cn_notif_poster, View.VISIBLE)
            } else {
                setViewVisibility(R.id.cn_notif_poster, View.GONE)
            }
        }

        val expandedView = RemoteViews(context.packageName, R.layout.cn_notif_expanded).apply {
            setTextViewText(R.id.cn_notif_exp_title, title)
            setTextViewText(R.id.cn_notif_exp_body, body)
            if (metaText.isNotBlank()) {
                setTextViewText(R.id.cn_notif_exp_meta, metaText)
                setViewVisibility(R.id.cn_notif_exp_meta, View.VISIBLE)
            } else {
                setViewVisibility(R.id.cn_notif_exp_meta, View.GONE)
            }
            if (expandedPoster != null) {
                setImageViewBitmap(R.id.cn_notif_exp_poster, expandedPoster)
                setViewVisibility(R.id.cn_notif_exp_poster, View.VISIBLE)
            } else {
                setViewVisibility(R.id.cn_notif_exp_poster, View.GONE)
            }
        }

        builder
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(collapsedView)
            .setCustomBigContentView(expandedView)
    }

    private fun postContentNotification(
        context: Context,
        channelId: String,
        notifId: Int,
        title: String,
        body: String,
        imageUrl: String,
        actionLabel: String,
        deepLinkIntent: Intent,
        enableSwipeNext: Boolean = false,
        preferSynopsisExpand: Boolean = false,
        metaText: String = ""
    ) {
        if (!canPostNotifications(context)) return
        val bitmap = if (imageUrl.isNotBlank()) loadNotificationBitmap(imageUrl) else null
        runCatching {
            val pi = PendingIntent.getActivity(
                context,
                notifId,
                deepLinkIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_stat_cinenova)
                .setColor(0xFF3B7BF8.toInt())
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(
                    if (channelId == CHANNEL_RELEASES_ID) NotificationCompat.PRIORITY_HIGH
                    else NotificationCompat.PRIORITY_DEFAULT
                )

            if (enableSwipeNext) {
                val deleteIntent = Intent(context, PushDismissReceiver::class.java).apply {
                    action = ACTION_PUSH_DISMISSED
                }
                val deletePi = PendingIntent.getBroadcast(
                    context,
                    notifId + 900,
                    deleteIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.setDeleteIntent(deletePi)
            }

            if (bitmap != null || preferSynopsisExpand) {
                applyMovieBoxNotificationStyle(
                    context = context,
                    builder = builder,
                    title = title,
                    body = body,
                    metaText = metaText.ifBlank { actionLabel },
                    rawPoster = bitmap
                )
            } else {
                builder
                    .addAction(0, actionLabel, pi)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            }

            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }
}
