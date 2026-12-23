package com.example.data.local

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.example.data.remote.MovieBoxDirectClient
import com.example.data.remote.RemoteConfigRepository
import com.example.data.remote.YouTubeFeedClient
import com.example.ui.components.isAndroidTvDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * MovieBox-style zero-server background notification engine using Android JobScheduler.
 * Periodically checks & rotates rich poster notifications with deep links straight to the movie/series:
 *  1. Admin broadcast notices from CineNova-Releases `config.json`
 *  2. Fresh MovieBox Hero Banner / Trending Hits (with BigPictureStyle artwork)
 *  3. Unfinished Continue Watching reminders (Resume right where you left off)
 *  4. Brand-new Bangla Natoks (YouTube InnerTube)
 */
class ContentAlertJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        val appCtx = applicationContext
        if (!ContentAlertScheduler.isAlertsEnabled(appCtx) || !ContentAlertScheduler.canPostNotifications(appCtx)) {
            jobFinished(params, false)
            return false
        }

        jobScope.launch {
            try {
                ContentAlertScheduler.checkAndNotifyNow(appCtx, respectCooldown = true)
            } catch (e: Exception) {
                Log.w(TAG, "Background content alert check failed: ${e.message}")
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        jobScope.cancel()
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

object ContentAlertScheduler {
    private const val TAG = "ContentAlertSched"
    private const val JOB_ID = 77421
    const val CHANNEL_RELEASES_ID = "cinenova_new_releases"
    const val CHANNEL_REMINDERS_ID = "cinenova_continue_reminders"

    private const val PREFS_NAME = "cinenova_alerts_prefs"
    private const val KEY_ALERTS_ENABLED = "alerts_enabled"
    private const val KEY_LAST_NOTICE_SIG = "last_notice_sig"
    private const val KEY_SEEN_IDS = "seen_alert_ids_v2"
    private const val KEY_LAST_AUTO_ALERT_MS = "last_auto_alert_ms"
    private const val KEY_LAST_RESUME_REMIND_MS = "last_resume_remind_ms"
    private const val KEY_ALERT_SEEDED = "alert_seeded_v2"
    private const val MAX_SEEN_IDS = 45

    private const val PERIODIC_INTERVAL_MS = 2 * 60 * 60 * 1000L // Every 2 hours
    private const val AUTO_ALERT_COOLDOWN_MS = 90 * 60 * 1000L   // Min 90 min between auto alerts
    private const val RESUME_STALE_MS = 6 * 60 * 60 * 1000L        // Remind after 6 hours idle
    private const val RESUME_COOLDOWN_MS = 18 * 60 * 60 * 1000L    // Max 1 resume nudge per 18h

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
                            description = "Rich poster alerts when new hit movies, series, or Bangla natoks arrive"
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
        if (!isAlertsEnabled(context)) return
        ensureNotificationChannel(context)
        runCatching {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val existing = scheduler.getPendingJob(JOB_ID)
            if (existing != null) return
            val component = ComponentName(context, ContentAlertJobService::class.java)
            val info = JobInfo.Builder(JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIODIC_INTERVAL_MS)
                .setPersisted(false)
                .build()
            scheduler.schedule(info)
        }.onFailure {
            Log.w(TAG, "Unable to schedule ContentAlertJobService: ${it.message}")
        }
    }

    fun cancel(context: Context) {
        runCatching {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            scheduler?.cancel(JOB_ID)
        }
    }

    suspend fun checkAndNotifyNow(context: Context, respectCooldown: Boolean = true) {
        if (!isAlertsEnabled(context) || !canPostNotifications(context)) return
        ensureNotificationChannel(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 1. Admin Broadcast Notice from CineNova-Releases config.json (fires immediately once)
        val remoteRes = runCatching {
            RemoteConfigRepository().fetchConfig("", isTvDevice = context.isAndroidTvDevice())
        }.getOrNull()
        val cfg = remoteRes?.config
        if (cfg != null && cfg.hasActiveNotice) {
            val noticeSig = "${cfg.noticeTitle}|${cfg.noticeMessage}".hashCode().toString()
            if (prefs.getString(KEY_LAST_NOTICE_SIG, "") != noticeSig) {
                prefs.edit().putString(KEY_LAST_NOTICE_SIG, noticeSig).apply()
                postContentNotification(
                    context = context,
                    channelId = CHANNEL_RELEASES_ID,
                    notifId = 52001,
                    title = cfg.noticeTitle.ifBlank { "CineNova Update" },
                    body = cfg.noticeMessage,
                    imageUrl = "",
                    actionLabel = "Open CineNova",
                    deepLinkIntent = defaultOpenIntent(context)
                )
                return
            }
        }

        val now = System.currentTimeMillis()
        val lastAuto = prefs.getLong(KEY_LAST_AUTO_ALERT_MS, 0L)
        if (respectCooldown && lastAuto > 0L && now - lastAuto < AUTO_ALERT_COOLDOWN_MS) {
            return
        }

        val seenIds = loadSeenIds(prefs)
        val isFirstSeed = !prefs.getBoolean(KEY_ALERT_SEEDED, false)

        // 2. MovieBox Hero Banners & Trending Hits (rich MovieBox-style BigPicture notifications)
        val mbClient = MovieBoxDirectClient()
        val homeFeed = runCatching { mbClient.getHome(lang = "en", safeMode = true) }.getOrNull()
        val trendingMovies = runCatching { mbClient.getTrending(page = 1, lang = "en", safeMode = true) }
            .getOrDefault(emptyList())
        val candidates = buildList {
            if (homeFeed != null) addAll(homeFeed.banners)
            addAll(trendingMovies)
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { it.id }

        if (candidates.isNotEmpty()) {
            if (isFirstSeed) {
                // Seed top 2 items silently on very first run so the NEXT fresh release alerts immediately
                val seeded = (candidates.take(2).map { "mb:${it.id}" } + seenIds).distinct().take(MAX_SEEN_IDS)
                saveSeenIds(prefs, seeded)
                prefs.edit().putBoolean(KEY_ALERT_SEEDED, true).apply()
            } else {
                val freshHit = candidates.firstOrNull { "mb:${it.id}" !in seenIds }
                if (freshHit != null) {
                    markSeen(prefs, seenIds, "mb:${freshHit.id}", now)
                    val meta = buildList {
                        if (freshHit.year.isNotBlank()) add(freshHit.year)
                        if (freshHit.rating.isNotBlank() && freshHit.rating != "0") add("★ ${freshHit.rating}")
                        if (freshHit.mediaType == MediaCategoryType.SERIES) add("Series")
                        else if (freshHit.mediaType == MediaCategoryType.ANIME) add("Anime")
                        else add("HD Movie")
                    }.joinToString(" • ")
                    val prefix = if (homeFeed?.banners?.any { it.id == freshHit.id } == true) {
                        "🔥 New Spotlight"
                    } else {
                        "🎬 Now Trending"
                    }
                    val artwork = freshHit.backdropUrl.ifBlank { freshHit.posterUrl }
                    val body = if (meta.isNotBlank()) "$meta — tap to watch now on CineNova." else "Tap to watch in HD on CineNova."
                    postContentNotification(
                        context = context,
                        channelId = CHANNEL_RELEASES_ID,
                        notifId = 52002,
                        title = "$prefix: ${freshHit.title}",
                        body = body,
                        imageUrl = artwork,
                        actionLabel = "Watch Now",
                        deepLinkIntent = buildWatchIntent(context, freshHit)
                    )
                    return
                }
            }
        }

        // 3. Smart Continue Watching Reminder (nudges unfinished movie/series after 6h idle)
        val lastResumeRemind = prefs.getLong(KEY_LAST_RESUME_REMIND_MS, 0L)
        if (!isFirstSeed && now - lastResumeRemind >= RESUME_COOLDOWN_MS) {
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
                    )
                )
                return
            }
        }

        // 4. Brand-New Bangla Natok (YouTube InnerTube)
        val latestNatoks = runCatching { YouTubeFeedClient().fetchNatokCatalog(page = 1, forceRefresh = true) }
            .getOrDefault(emptyList())
        val freshNatok = latestNatoks.firstOrNull { it.id.isNotBlank() && it.title.isNotBlank() && "yt:${it.id}" !in seenIds }
        if (freshNatok != null && !isFirstSeed) {
            markSeen(prefs, seenIds, "yt:${freshNatok.id}", now)
            val channelSuffix = if (freshNatok.country.isNotBlank()) " • ${freshNatok.country}" else ""
            postContentNotification(
                context = context,
                channelId = CHANNEL_RELEASES_ID,
                notifId = 52003,
                title = "New Bangla Natok: ${freshNatok.title}",
                body = "Just released$channelSuffix — tap to watch now.",
                imageUrl = freshNatok.backdropUrl.ifBlank { freshNatok.posterUrl },
                actionLabel = "Watch Now",
                deepLinkIntent = buildWatchIntent(context, freshNatok)
            )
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
            val bytes = conn?.inputStream?.use { it.readBytes() } ?: return@runCatching null
            if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            val maxDim = 960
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

    private fun loadSeenIds(prefs: android.content.SharedPreferences): MutableList<String> {
        val raw = prefs.getString(KEY_SEEN_IDS, "").orEmpty()
        return if (raw.isBlank()) mutableListOf() else raw.split("|").filter { it.isNotBlank() }.toMutableList()
    }

    private fun saveSeenIds(prefs: android.content.SharedPreferences, list: List<String>) {
        prefs.edit().putString(KEY_SEEN_IDS, list.distinct().take(MAX_SEEN_IDS).joinToString("|")).apply()
    }

    private fun markSeen(prefs: android.content.SharedPreferences, seen: MutableList<String>, idKey: String, nowMs: Long) {
        seen.remove(idKey)
        seen.add(0, idKey)
        prefs.edit()
            .putString(KEY_SEEN_IDS, seen.take(MAX_SEEN_IDS).joinToString("|"))
            .putLong(KEY_LAST_AUTO_ALERT_MS, nowMs)
            .apply()
    }

    private fun postContentNotification(
        context: Context,
        channelId: String,
        notifId: Int,
        title: String,
        body: String,
        imageUrl: String,
        actionLabel: String,
        deepLinkIntent: Intent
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
                .setColor(0xFFE50914.toInt())
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(
                    if (channelId == CHANNEL_RELEASES_ID) NotificationCompat.PRIORITY_HIGH
                    else NotificationCompat.PRIORITY_DEFAULT
                )
                .addAction(0, actionLabel, pi)

            if (bitmap != null) {
                builder
                    .setLargeIcon(bitmap)
                    .setStyle(
                        NotificationCompat.BigPictureStyle()
                            .bigPicture(bitmap)
                            .bigLargeIcon(null as Bitmap?)
                            .setSummaryText(body)
                    )
            } else {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
            }

            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        }
    }
}
