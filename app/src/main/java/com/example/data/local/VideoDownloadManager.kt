package com.example.data.local

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.model.CaptionTrack
import com.example.data.model.MediaItem
import com.example.data.model.StreamOption
import com.example.data.remote.BanglaSubtitleEngine
import com.example.data.remote.CinePulseApiClient
import com.example.data.remote.MovieBoxDirectClient
import com.example.data.remote.StreamSizeProbe
import com.example.ui.components.edgePopMediaOkHttpClient
import com.example.ui.components.h2MediaOkHttpClient
import com.example.ui.components.isAndroidTvDevice
import com.example.ui.components.sharedMediaOkHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Zero-permission, Play-policy compliant offline video download manager.
 * Saves videos into app-private external Movies directory (fallback: internal filesDir),
 * supports HTTP Range resume, multi-transport CDN failover, concurrency limiting,
 * immediate call cancellation, and startup reconciliation for interrupted rows.
 */
class VideoDownloadManager(
    context: Context,
    private val repository: LocalLibraryRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, MutableSet<Call>>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val saveToGalleryPrefs = ConcurrentHashMap<String, Boolean>()
    private val concurrencySemaphore = Semaphore(permits = MAX_CONCURRENT_DOWNLOADS)
    private val offlineSubsDir: File by lazy {
        File(appContext.filesDir, "cinedor_offline_subs").apply { mkdirs() }
    }
    private val offlineSubsPrefs by lazy {
        appContext.getSharedPreferences("cinedor_offline_subtitles", Context.MODE_PRIVATE)
    }

    private fun registerCall(downloadId: String, call: Call) {
        val set = activeCalls.computeIfAbsent(downloadId) {
            Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        }
        set.add(call)
    }

    private fun unregisterCall(downloadId: String, call: Call) {
        val set = activeCalls[downloadId] ?: return
        set.remove(call)
        if (set.isEmpty()) activeCalls.remove(downloadId, set)
    }

    private fun cancelAllCalls(downloadId: String) {
        val set = activeCalls.remove(downloadId) ?: return
        set.forEach { runCatching { it.cancel() } }
    }

    private fun clearAllCalls() {
        val keys = activeCalls.keys.toList()
        keys.forEach { cancelAllCalls(it) }
    }

    private fun refreshForegroundService(latestTitle: String, progressPct: Int = -1, detail: String = "") {
        val count = activeJobs.size
        if (count > 0) {
            BackgroundDownloadService.startOrUpdate(
                context = appContext,
                title = latestTitle,
                activeCount = count,
                progressPct = progressPct,
                detail = detail
            )
        } else {
            BackgroundDownloadService.stop(appContext)
        }
    }

    init {
        ensureDownloadNotificationChannel()
        scope.launch {
            reconcileInterruptedDownloads()
        }
    }

    private fun ensureDownloadNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null && nm.getNotificationChannel(DOWNLOAD_CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        DOWNLOAD_CHANNEL_ID,
                        "Offline Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Shows live download progress for saved movies and series"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun notifIdFor(downloadId: String): Int = 41000 + (downloadId.hashCode() and 0x0FFF)

    private fun postDownloadProgressNotification(
        downloadId: String,
        title: String,
        downloadedBytes: Long,
        totalBytes: Long
    ) {
        if (!canPostNotifications()) return
        runCatching {
            val pct = if (totalBytes > 0L) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else -1
            val dlMb = downloadedBytes / (1024.0 * 1024.0)
            val contentText = if (totalBytes > 0L) {
                val totMb = totalBytes / (1024.0 * 1024.0)
                String.format(java.util.Locale.US, "%d%% • %.1f / %.1f MB", pct, dlMb, totMb)
            } else {
                String.format(java.util.Locale.US, "Downloading… %.1f MB", dlMb)
            }
            val builder = NotificationCompat.Builder(appContext, DOWNLOAD_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(contentText)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
            if (pct >= 0) {
                builder.setProgress(100, pct, false)
            } else {
                builder.setProgress(0, 0, true)
            }
            NotificationManagerCompat.from(appContext).notify(notifIdFor(downloadId), builder.build())
        }
    }

    private fun postDownloadFinishedNotification(
        downloadId: String,
        title: String,
        succeeded: Boolean,
        detail: String = "",
        savedToGallery: Boolean = false
    ) {
        if (!canPostNotifications()) return
        runCatching {
            val builder = NotificationCompat.Builder(appContext, DOWNLOAD_CHANNEL_ID)
                .setSmallIcon(
                    if (succeeded) android.R.drawable.stat_sys_download_done
                    else android.R.drawable.stat_notify_error
                )
                .setContentTitle(title)
                .setContentText(
                    when {
                        succeeded && savedToGallery -> "Saved to Gallery (Movies/CineNova) & Vault"
                        succeeded -> "Saved for offline playback in Vault"
                        else -> detail.ifBlank { "Download failed" }
                    }
                )
                .setAutoCancel(true)
                .setOngoing(false)
                .setProgress(0, 0, false)
                .setPriority(NotificationCompat.PRIORITY_LOW)
            NotificationManagerCompat.from(appContext).notify(notifIdFor(downloadId), builder.build())
        }
    }

    private fun cancelDownloadNotification(downloadId: String) {
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(notifIdFor(downloadId))
        }
    }

    private suspend fun reconcileInterruptedDownloads() {
        runCatching {
            val current = repository.observeDownloads().firstOrNull().orEmpty()
            current.filter {
                it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
            }.forEach { orphan ->
                if (!activeJobs.containsKey(orphan.id)) {
                    repository.updateDownloadProgress(
                        id = orphan.id,
                        downloadedBytes = orphan.downloadedBytes,
                        totalBytes = orphan.totalBytes,
                        status = DownloadStatus.PAUSED,
                        errorMessage = ""
                    )
                }
            }
        }
    }

    private val offlineDir: File
        get() {
            val base = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appContext.filesDir
            val dir = File(base, "cinedor_offline")
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

    fun getAvailableDeviceBytes(): Long {
        return runCatching {
            val stat = StatFs(offlineDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    private fun isOnWifi(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun startDownload(
        media: MediaItem,
        stream: StreamOption,
        isMovie: Boolean,
        season: Int,
        episode: Int,
        wifiOnly: Boolean = false,
        saveToGallery: Boolean = true
    ): Result<String> {
        val cleanUrl = stream.url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return Result.failure(IllegalArgumentException("Only direct HTTP/HTTPS videos can be downloaded."))
        }
        if (StreamSizeProbe.isDashStream(stream)) {
            return Result.failure(IllegalArgumentException("DASH streams cannot be saved offline. Choose an MP4 or HLS quality."))
        }
        if (wifiOnly && !isOnWifi()) {
            return Result.failure(IllegalStateException("Wi-Fi only downloads enabled. Connect to Wi-Fi or update Settings."))
        }
        val availableBytes = getAvailableDeviceBytes()
        if (availableBytes in 1L until MIN_FREE_BYTES) {
            return Result.failure(IllegalStateException("Not enough storage space free (${formatBytesDisplay(availableBytes)} available)."))
        }

        val isHls = StreamSizeProbe.isHlsStream(stream)
        val downloadId = buildDownloadId(media.id, media.title, isMovie, season, episode)
        val ext = if (isHls) "ts" else detectVideoExtension(cleanUrl, stream.format)
        val safeFileName = "${sanitizeLocalDocId(downloadId, "video")}.$ext"
        val finalFile = File(offlineDir, safeFileName)
        val referer = stream.headers["Referer"].orEmpty()
        val chosenQuality = stream.quality.ifBlank { "HD" }.take(32)
        val initialBytes = StreamSizeProbe.parseSizeTextToBytes(stream.sizeText).coerceAtLeast(0L)

        val initialRecord = DownloadedMediaItem(
            id = downloadId,
            contentId = media.id.ifBlank { downloadId }.take(128),
            title = media.title.ifBlank { "Untitled Video" }.take(200),
            posterUrl = media.posterUrl.ifBlank { media.backdropUrl }.take(1024),
            mediaType = media.mediaType.wireValue,
            source = media.source.ifBlank { "moviebox" }.take(32),
            season = if (isMovie) 0 else season.coerceAtLeast(1),
            episode = if (isMovie) 0 else episode.coerceAtLeast(1),
            quality = chosenQuality,
            format = if (isHls) "HLS" else stream.format.ifBlank { "MP4" }.take(16),
            streamUrl = cleanUrl,
            refererHeader = referer,
            localFilePath = finalFile.absolutePath,
            totalBytes = initialBytes,
            downloadedBytes = 0L,
            status = DownloadStatus.QUEUED,
            errorMessage = "",
            createdAtMillis = System.currentTimeMillis(),
            updatedAtMillis = System.currentTimeMillis()
        )

        pausedIds.remove(downloadId)
        saveToGalleryPrefs[downloadId] = saveToGallery
        if (isHls) {
            launchHlsDownloadJob(initialRecord, stream.headers)
        } else {
            launchDownloadJob(initialRecord, stream.headers, resetPartIfStreamChanged = true)
        }
        refreshForegroundService(initialRecord.title, progressPct = 0, detail = "Preparing download…")
        return Result.success(downloadId)
    }

    fun retryDownload(item: DownloadedMediaItem, wifiOnly: Boolean = false): Result<Unit> {
        if (wifiOnly && !isOnWifi()) {
            return Result.failure(IllegalStateException("Wi-Fi only downloads enabled. Connect to Wi-Fi or update Settings."))
        }
        val availableBytes = getAvailableDeviceBytes()
        if (availableBytes in 1L until MIN_FREE_BYTES) {
            return Result.failure(IllegalStateException("Not enough storage space free (${formatBytesDisplay(availableBytes)} available)."))
        }
        pausedIds.remove(item.id)
        val headers = buildMap {
            if (item.refererHeader.isNotBlank()) put("Referer", item.refererHeader)
        }
        val isHls = item.format.equals("HLS", ignoreCase = true) ||
            item.streamUrl.contains(".m3u8", ignoreCase = true)
        if (isHls) {
            launchHlsDownloadJob(
                record = item.copy(
                    status = DownloadStatus.QUEUED,
                    errorMessage = "",
                    updatedAtMillis = System.currentTimeMillis()
                ),
                extraHeaders = headers
            )
        } else {
            launchDownloadJob(
                record = item.copy(
                    status = DownloadStatus.QUEUED,
                    errorMessage = "",
                    updatedAtMillis = System.currentTimeMillis()
                ),
                extraHeaders = headers,
                resetPartIfStreamChanged = false
            )
        }
        return Result.success(Unit)
    }

    fun pauseDownload(downloadId: String) {
        pausedIds.add(downloadId)
        cancelAllCalls(downloadId)
        activeJobs.remove(downloadId)?.cancel()
        if (activeJobs.isEmpty()) BackgroundDownloadService.stop(appContext)
        scope.launch {
            val existing = repository.getDownloadById(downloadId) ?: return@launch
            if (existing.status != DownloadStatus.COMPLETED) {
                repository.updateDownloadProgress(
                    id = downloadId,
                    downloadedBytes = existing.downloadedBytes,
                    totalBytes = existing.totalBytes,
                    status = DownloadStatus.PAUSED,
                    errorMessage = ""
                )
            }
        }
    }

    fun deleteDownload(downloadId: String) {
        pausedIds.add(downloadId)
        cancelAllCalls(downloadId)
        cancelDownloadNotification(downloadId)
        val oldJob = activeJobs.remove(downloadId)
        oldJob?.cancel()
        if (activeJobs.isEmpty()) BackgroundDownloadService.stop(appContext)
        scope.launch {
            runCatching { oldJob?.join() }
            val existing = repository.getDownloadById(downloadId)
            if (existing != null && existing.localFilePath.isNotBlank()) {
                val target = File(existing.localFilePath)
                runCatching { target.delete() }
                runCatching { File("${existing.localFilePath}.part").delete() }
                runCatching { File("${existing.localFilePath}.hls_idx").delete() }
                runCatching { File("${existing.localFilePath}.ranges").delete() }
            }
            removeOfflineSubtitleFiles(downloadId)
            repository.deleteDownloadRecord(downloadId)
            pausedIds.remove(downloadId)
        }
    }

    fun deleteAllDownloads() {
        val jobs = activeJobs.values.toList()
        clearAllCalls()
        jobs.forEach { it.cancel() }
        activeJobs.clear()
        pausedIds.clear()
        BackgroundDownloadService.stop(appContext)
        scope.launch {
            jobs.forEach { runCatching { it.join() } }
            runCatching {
                offlineDir.listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
            }
            runCatching {
                offlineSubsDir.listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
                offlineSubsPrefs.edit().clear().apply()
            }
            repository.clearDownloadRecords()
        }
    }

    private fun offlineSubsKey(downloadId: String): String = "subs_$downloadId"

    private fun readOfflineSubsArray(downloadId: String): JSONArray? = runCatching {
        val raw = offlineSubsPrefs.getString(offlineSubsKey(downloadId), null) ?: return@runCatching null
        JSONArray(raw)
    }.getOrNull()

    private fun materializeSubtitleBytes(downloadId: String, track: CaptionTrack, index: Int): String {
        val url = track.url.trim()
        if (url.isBlank()) return ""
        val ext = when {
            url.contains(".vtt", ignoreCase = true) -> "vtt"
            url.contains(".ass", ignoreCase = true) -> "ass"
            url.contains(".ssa", ignoreCase = true) -> "ssa"
            else -> "srt"
        }
        val safeDl = sanitizeLocalDocId(downloadId, "download").take(48)
        val safeTrack = sanitizeLocalDocId(track.id.ifBlank { "sub" }, "sub").take(20)
        val target = File(offlineSubsDir, "${safeDl}_${index}_${safeTrack}.$ext")
        if (target.exists() && target.length() > 0L) return target.absolutePath
        val bytes = when {
            url.startsWith("file://", ignoreCase = true) -> runCatching {
                val path = Uri.parse(url).path ?: return@runCatching null
                File(path).takeIf { it.exists() }?.readBytes()
            }.getOrNull()
            url.startsWith("content://", ignoreCase = true) -> runCatching {
                appContext.contentResolver.openInputStream(Uri.parse(url))?.use { it.readBytes() }
            }.getOrNull()
            url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                    .header("Referer", MovieBoxDirectClient.DEFAULT_REFERER)
                    .build()
                downloadHttpClient.newCall(req).execute().use { res ->
                    if (res.isSuccessful) res.body?.bytes() else null
                }
            }.getOrNull()
            else -> null
        } ?: return ""
        if (bytes.isEmpty()) return ""
        val ok = runCatching {
            target.writeBytes(bytes)
            target.exists() && target.length() > 0L
        }.getOrDefault(false)
        return if (ok) target.absolutePath else ""
    }

    /**
     * Saves (or merges) subtitle tracks beside an offline download so the video keeps its
     * captions without internet. Local/cached track files are copied and remote tracks fetched.
     */
    fun saveOfflineSubtitleTracks(
        downloadId: String,
        captions: List<CaptionTrack>,
        selected: CaptionTrack?
    ) {
        if (downloadId.isBlank()) return
        val snapshot = captions.filter { it.url.isNotBlank() }.distinctBy { it.url }.take(16)
        if (snapshot.isEmpty()) return
        val selectedUrl = selected?.url.orEmpty()
        val selectedId = selected?.id.orEmpty()
        scope.launch {
            runCatching {
                val out = JSONArray()
                val knownUrls = HashSet<String>()
                var idx = 0
                fun addEntry(id: String, language: String, label: String, url: String) {
                    if (url.isBlank() || url in knownUrls) return
                    knownUrls.add(url)
                    val isSelected = (selectedId.isNotBlank() && id == selectedId) || (selectedUrl.isNotBlank() && url == selectedUrl)
                    out.put(
                        JSONObject()
                            .put("id", id)
                            .put("language", language)
                            .put("label", label)
                            .put("url", url)
                            .put("selected", isSelected)
                    )
                }
                // Preserve already-saved tracks (with their local copies) first
                readOfflineSubsArray(downloadId)?.let { prev ->
                    for (i in 0 until prev.length()) {
                        val o = prev.optJSONObject(i) ?: continue
                        val localPath = o.optString("localPath", "")
                        val existingUrl = o.optString("url", "")
                        val displayUrl = if (localPath.isNotBlank() && File(localPath).exists()) {
                            Uri.fromFile(File(localPath)).toString()
                        } else {
                            existingUrl
                        }
                        if (displayUrl.isBlank() || displayUrl in knownUrls) continue
                        knownUrls.add(displayUrl)
                        val effId = o.optString("id", "")
                        val sel = (selectedId.isNotBlank() && effId == selectedId) ||
                            (selectedUrl.isNotBlank() && (existingUrl == selectedUrl || displayUrl == selectedUrl))
                        out.put(
                            JSONObject()
                                .put("id", effId)
                                .put("language", o.optString("language", "und"))
                                .put("label", o.optString("label", "Subtitle"))
                                .put("url", existingUrl)
                                .put("localPath", if (localPath.isNotBlank() && File(localPath).exists()) localPath else "")
                                .put("selected", sel)
                        )
                    }
                }
                for (track in snapshot) {
                    if (track.url in knownUrls) {
                        // Update selection flags for existing entry
                        for (i in 0 until out.length()) {
                            val o = out.optJSONObject(i) ?: continue
                            if (o.optString("url") == track.url || o.optString("id") == track.id) {
                                o.put("selected", (track.id == selectedId) || (track.url == selectedUrl))
                            }
                        }
                        continue
                    }
                    val localPath = materializeSubtitleBytes(downloadId, track, idx++)
                    val effectiveUrl = track.url
                    knownUrls.add(effectiveUrl)
                    out.put(
                        JSONObject()
                            .put("id", track.id)
                            .put("language", track.language)
                            .put("label", track.label)
                            .put("url", effectiveUrl)
                            .put("localPath", localPath)
                            .put("selected", (track.id == selectedId) || (track.url == selectedUrl))
                    )
                }
                var anySelected = false
                for (i in 0 until out.length()) {
                    val o = out.optJSONObject(i) ?: continue
                    if (o.optBoolean("selected", false)) {
                        if (anySelected) o.put("selected", false) else anySelected = true
                    }
                }
                offlineSubsPrefs.edit().putString(offlineSubsKey(downloadId), out.toString()).apply()
            }.onFailure { Log.w(TAG, "Saving offline subtitles failed: ${it.message}") }
        }
    }

    fun loadOfflineSubtitleTracks(downloadId: String): Pair<List<CaptionTrack>, CaptionTrack?> {
        val arr = readOfflineSubsArray(downloadId) ?: return emptyList<CaptionTrack>() to null
        val tracks = ArrayList<CaptionTrack>(arr.length())
        var selectedUrlOrId: String? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val localPath = o.optString("localPath", "")
            val rawUrl = o.optString("url", "")
            val effectiveUrl = if (localPath.isNotBlank() && File(localPath).exists()) {
                Uri.fromFile(File(localPath)).toString()
            } else if (rawUrl.startsWith("file://", ignoreCase = true)) {
                // Missing local copy of a previously cached file
                continue
            } else {
                rawUrl
            }
            if (effectiveUrl.isBlank()) continue
            val id = o.optString("id", "").ifBlank { "offline_sub_$i" }
            val track = CaptionTrack(
                id = id,
                language = o.optString("language", "und").ifBlank { "und" },
                label = o.optString("label", "Subtitle").ifBlank { "Subtitle" },
                url = effectiveUrl
            )
            tracks.add(track)
            if (o.optBoolean("selected", false)) {
                selectedUrlOrId = id
            }
        }
        val ordered = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(tracks)
        val selected = selectedUrlOrId?.let { key -> ordered.firstOrNull { it.id == key } }
            ?: BanglaSubtitleEngine.pickPreferredBanglaTrack(ordered)
            ?: ordered.firstOrNull()
        return ordered to selected
    }

    fun attachOfflineSubtitle(downloadId: String, track: CaptionTrack, currentCaptions: List<CaptionTrack>) {
        if (downloadId.isBlank() || track.url.isBlank()) return
        saveOfflineSubtitleTracks(downloadId, listOf(track) + currentCaptions, track)
    }

    private fun removeOfflineSubtitleFiles(downloadId: String) {
        runCatching {
            readOfflineSubsArray(downloadId)?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i)?.optString("localPath", "").orEmpty()
                    if (p.isNotBlank()) runCatching { File(p).delete() }
                }
            }
            offlineSubsPrefs.edit().remove(offlineSubsKey(downloadId)).apply()
        }
    }

    private val downloadDispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
    }

    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(downloadDispatcher)
            .connectionPool(ConnectionPool(20, 5, TimeUnit.MINUTES))
            .dns(com.example.data.remote.CineNovaNetworkEngine.dohDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun parallelClientFor(base: OkHttpClient): OkHttpClient {
        return if (base === downloadHttpClient) {
            base
        } else {
            base.newBuilder()
                .dispatcher(downloadDispatcher)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }

    private fun detectVideoExtension(url: String, format: String): String {
        val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
        val fmt = format.trim().lowercase()
        return when {
            cleanPath.endsWith(".mkv") || fmt == "mkv" -> "mkv"
            cleanPath.endsWith(".webm") || fmt == "webm" -> "webm"
            cleanPath.endsWith(".mov") -> "mov"
            cleanPath.endsWith(".ts") || fmt == "ts" -> "ts"
            else -> "mp4"
        }
    }

    private fun detectVideoMimeType(fileNameOrUrl: String, format: String): String {
        return when (detectVideoExtension(fileNameOrUrl, format)) {
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "ts" -> "video/mp2t"
            else -> "video/mp4"
        }
    }

    private fun launchDownloadJob(
        record: DownloadedMediaItem,
        extraHeaders: Map<String, String>,
        resetPartIfStreamChanged: Boolean
    ) {
        cancelAllCalls(record.id)
        activeJobs.remove(record.id)?.cancel()

        val job = scope.launch {
            val previous = repository.getDownloadById(record.id)
            val partFile = File("${record.localFilePath}.part")
            val rangesFile = File("${record.localFilePath}.ranges")
            val finalFile = File(record.localFilePath)
            if (resetPartIfStreamChanged && previous != null &&
                (previous.streamUrl != record.streamUrl || previous.quality != record.quality)
            ) {
                runCatching { partFile.delete() }
                runCatching { rangesFile.delete() }
                runCatching { finalFile.delete() }
            }

            repository.upsertDownload(record)

            concurrencySemaphore.withPermit {
                if (!isActive || pausedIds.contains(record.id)) return@withPermit

                val isHakunaCdn = record.streamUrl.contains(".hakunaymatata.com", ignoreCase = true) ||
                    record.streamUrl.contains(".aoneroom.com", ignoreCase = true)

                val clients = if (isHakunaCdn) {
                    listOf(sharedMediaOkHttpClient, edgePopMediaOkHttpClient, h2MediaOkHttpClient, downloadHttpClient)
                } else {
                    listOf(downloadHttpClient, h2MediaOkHttpClient, sharedMediaOkHttpClient)
                }

                var lastError = "Unable to connect to video server"
                var succeeded = false

                // Try high-speed parallel HTTP Range downloading first (when fresh or resuming a .ranges file)
                val canTryParallel = !partFile.exists() || rangesFile.exists()
                if (canTryParallel) {
                    val workerCount = if (isHakunaCdn) PARALLEL_CHUNKS_HAKUNA else PARALLEL_CHUNKS_DEFAULT
                    for (rawClient in clients.take(2)) {
                        if (!isActive || pausedIds.contains(record.id)) return@withPermit
                        val fastClient = parallelClientFor(rawClient)
                        val parallelOutcome = tryParallelRangeDownload(
                            client = fastClient,
                            record = record,
                            partFile = partFile,
                            rangesFile = rangesFile,
                            finalFile = finalFile,
                            extraHeaders = extraHeaders,
                            isHakunaCdn = isHakunaCdn,
                            workerCount = workerCount
                        )
                        if (parallelOutcome == ParallelResult.SUCCESS) {
                            succeeded = true
                            break
                        } else if (parallelOutcome == ParallelResult.PAUSED) {
                            cancelDownloadNotification(record.id)
                            return@withPermit
                        } else if (parallelOutcome == ParallelResult.UNSUPPORTED) {
                            // Server does not support Range — fall straight through to single-stream
                            runCatching { rangesFile.delete() }
                            break
                        }
                    }
                    if (!succeeded && !rangesFile.exists() && partFile.exists() && partFile.length() == 0L) {
                        runCatching { partFile.delete() }
                    }
                }

                if (!succeeded && rangesFile.exists()) {
                    // Clean up partial parallel state before falling back to single-stream if needed
                    runCatching { rangesFile.delete() }
                    runCatching { partFile.delete() }
                }

                for (client in clients) {
                    if (succeeded || !isActive || pausedIds.contains(record.id)) break
                    var clientAttempt = 0
                    while (clientAttempt < 3 && !succeeded && isActive && !pausedIds.contains(record.id)) {
                    clientAttempt++
                    try {
                        val resumeOffset = if (partFile.exists()) partFile.length() else 0L
                        val reqBuilder = Request.Builder()
                            .url(record.streamUrl)
                            .header("User-Agent", extraHeaders["User-Agent"] ?: MovieBoxDirectClient.CHROME_USER_AGENT)
                            .header("Accept", "*/*")

                        if (isHakunaCdn) {
                            MovieBoxDirectClient.CHROME_VIDEO_HEADERS.forEach { (k, v) ->
                                reqBuilder.header(k, v)
                            }
                            val ref = record.refererHeader.takeIf {
                                it.isNotBlank() &&
                                    !it.contains("aoneroom.com", ignoreCase = true) &&
                                    !it.contains("movie-box.co", ignoreCase = true) &&
                                    !it.contains("moviebox.ph", ignoreCase = true)
                            } ?: MovieBoxDirectClient.DEFAULT_REFERER
                            reqBuilder.header("Referer", ref)
                        } else if (record.refererHeader.isNotBlank()) {
                            reqBuilder.header("Referer", record.refererHeader)
                        }

                        extraHeaders.forEach { (k, v) ->
                            if (!k.equals("User-Agent", ignoreCase = true) &&
                                !k.equals("Referer", ignoreCase = true) &&
                                !k.equals("Origin", ignoreCase = true) &&
                                v.isNotBlank()
                            ) {
                                reqBuilder.header(k, v)
                            }
                        }

                        if (resumeOffset > 0L) {
                            reqBuilder.header("Range", "bytes=$resumeOffset-")
                        }

                        val call = client.newCall(reqBuilder.build())
                        registerCall(record.id, call)
                        try {
                            call.execute().use { response ->
                                if (!response.isSuccessful && response.code != 206) {
                                    lastError = "Server returned HTTP ${response.code}"
                                    if (response.code == 416) {
                                        partFile.delete()
                                    }
                                    return@use
                                }

                                val body = response.body ?: run {
                                    lastError = "Empty video response"
                                    return@use
                                }

                                val isPartial = response.code == 206 && resumeOffset > 0L
                                if (!isPartial && resumeOffset > 0L) {
                                    // Upstream ignored Range header and sent full file from byte 0 — restart cleanly
                                    runCatching { partFile.delete() }
                                }
                                val contentLen = body.contentLength()
                                val contentRangeHeader = response.header("Content-Range").orEmpty()
                                val totalFromRange = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE)
                                    .find(contentRangeHeader)?.groupValues?.getOrNull(1)?.toLongOrNull()
                                val totalBytes = when {
                                    totalFromRange != null && totalFromRange > 0L -> totalFromRange
                                    isPartial && contentLen > 0L -> resumeOffset + contentLen
                                    contentLen > 0L -> contentLen
                                    else -> record.totalBytes
                                }
                                var downloaded = if (isPartial) resumeOffset else 0L

                                if (!pausedIds.contains(record.id) && isActive) {
                                    repository.updateDownloadProgress(
                                        id = record.id,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        status = DownloadStatus.DOWNLOADING
                                    )
                                }

                                finalFile.parentFile?.mkdirs()
                                FileOutputStream(partFile, isPartial).use { out ->
                                    body.byteStream().use { input ->
                                        val buffer = ByteArray(512 * 1024)
                                        var lastDbEmitMs = System.currentTimeMillis()
                                        var lastNotifEmitMs = 0L
                                        var lastSpeedBytes = downloaded
                                        var lastSpeedMs = lastDbEmitMs
                                        var currentSpeedMbps = 0.0
                                        while (isActive && !pausedIds.contains(record.id)) {
                                            val read = input.read(buffer)
                                            if (read == -1) break
                                            out.write(buffer, 0, read)
                                            downloaded += read
                                            val now = System.currentTimeMillis()
                                            if (now - lastDbEmitMs >= 320L && isActive && !pausedIds.contains(record.id)) {
                                                lastDbEmitMs = now
                                                val effTotal = totalBytes.coerceAtLeast(downloaded)
                                                repository.updateDownloadProgress(
                                                    id = record.id,
                                                    downloadedBytes = downloaded,
                                                    totalBytes = effTotal,
                                                    status = DownloadStatus.DOWNLOADING
                                                )
                                                if (now - lastNotifEmitMs >= 900L) {
                                                    val dt = (now - lastSpeedMs).coerceAtLeast(1L)
                                                    currentSpeedMbps = ((downloaded - lastSpeedBytes) / 1048576.0) / (dt / 1000.0)
                                                    lastSpeedBytes = downloaded
                                                    lastSpeedMs = now
                                                    lastNotifEmitMs = now
                                                    val pct = if (effTotal > 0L) ((downloaded * 100L) / effTotal).toInt().coerceIn(0, 100) else -1
                                                    val detailTxt = String.format(
                                                        java.util.Locale.US,
                                                        "%d%% • %.1f / %.1f MB • %.1f MB/s",
                                                        pct.coerceAtLeast(0),
                                                        downloaded / 1048576.0,
                                                        effTotal / 1048576.0,
                                                        currentSpeedMbps.coerceAtLeast(0.0)
                                                    )
                                                    refreshForegroundService(record.title, pct, detailTxt)
                                                    postDownloadProgressNotification(record.id, record.title, downloaded, effTotal)
                                                }
                                            }
                                        }
                                        out.flush()
                                    }
                                }

                                if (!isActive || pausedIds.contains(record.id)) {
                                    cancelDownloadNotification(record.id)
                                    return@withPermit
                                }

                                if (totalBytes > 0L && downloaded < totalBytes) {
                                    throw IllegalStateException("Incomplete download (${downloaded / 1024} / ${totalBytes / 1024} KB)")
                                }

                                if (finalFile.exists()) finalFile.delete()
                                val renamed = partFile.renameTo(finalFile)
                                if (!renamed) {
                                    partFile.copyTo(finalFile, overwrite = true)
                                    partFile.delete()
                                }

                                val finalSize = finalFile.length().coerceAtLeast(downloaded)
                                val isTv = runCatching { appContext.isAndroidTvDevice() }.getOrDefault(false)
                                val wantsGalleryExport = saveToGalleryPrefs.remove(record.id) ?: !isTv
                                // Export to phone Gallery (Movies/CineNova) only when user selected Phone + App
                                val freeBytesAfterDl = getAvailableDeviceBytes()
                                val canDuplicateToGallery = wantsGalleryExport &&
                                    !isTv &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                                    finalSize <= 4_096L * 1024L * 1024L &&
                                    freeBytesAfterDl > finalSize + MIN_FREE_BYTES
                                val savedToGallery = if (canDuplicateToGallery) {
                                    saveFileToGallery(
                                        sourceFile = finalFile,
                                        title = record.title,
                                        season = record.season,
                                        episode = record.episode,
                                        quality = record.quality,
                                        format = record.format
                                    ).isSuccess
                                } else {
                                    false
                                }
                                repository.updateDownloadProgress(
                                    id = record.id,
                                    downloadedBytes = finalSize,
                                    totalBytes = finalSize,
                                    status = DownloadStatus.COMPLETED,
                                    errorMessage = ""
                                )
                                postDownloadFinishedNotification(
                                    downloadId = record.id,
                                    title = record.title,
                                    succeeded = true,
                                    savedToGallery = savedToGallery
                                )
                                succeeded = true
                            }
                        } finally {
                            unregisterCall(record.id, call)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (pausedIds.contains(record.id) || !isActive) return@withPermit
                        lastError = e.localizedMessage ?: "Download interrupted"
                        Log.w(TAG, "Download attempt $clientAttempt failed for ${record.title}: $lastError")
                        if (clientAttempt < 3) {
                            kotlinx.coroutines.delay(1_200L * clientAttempt)
                            continue
                        }
                    }
                    break
                    }

                    if (succeeded) break
                }

                if (!succeeded && isActive && !pausedIds.contains(record.id)) {
                    val partialBytes = if (partFile.exists()) partFile.length() else 0L
                    val safeTotal = maxOf(record.totalBytes, partialBytes)
                    repository.updateDownloadProgress(
                        id = record.id,
                        downloadedBytes = partialBytes,
                        totalBytes = safeTotal,
                        status = DownloadStatus.FAILED,
                        errorMessage = lastError.take(140)
                    )
                    postDownloadFinishedNotification(record.id, record.title, succeeded = false, detail = lastError.take(80))
                }
            }
            activeJobs.remove(record.id)
            if (activeJobs.isEmpty()) BackgroundDownloadService.stop(appContext)
        }

        activeJobs[record.id] = job
        refreshForegroundService(record.title, progressPct = 0, detail = "Queued in background…")
    }

    /**
     * Real HLS offline segment downloader for 1080p Full HD / adaptive non-DRM streams.
     * Downloads the highest matching variant's segments sequentially into a single playable
     * .ts (MPEG-TS) or .mp4 (fMP4 EXT-X-MAP) file with live progress, pause, and retry support.
     */
    private fun launchHlsDownloadJob(
        record: DownloadedMediaItem,
        extraHeaders: Map<String, String>
    ) {
        cancelAllCalls(record.id)
        activeJobs.remove(record.id)?.cancel()

        val job = scope.launch {
            repository.upsertDownload(record)
            concurrencySemaphore.withPermit {
                if (!isActive || pausedIds.contains(record.id)) return@withPermit
                try {
                    val preferredHeight = Regex("(\\d{3,4})").find(record.quality)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1080
                    val mergedHeaders = buildMap {
                        if (record.refererHeader.isNotBlank()) put("Referer", record.refererHeader)
                        putAll(extraHeaders)
                    }
                    val plan = StreamSizeProbe.resolveHlsMediaPlan(
                        masterOrMediaUrl = record.streamUrl,
                        headers = mergedHeaders,
                        preferredHeight = preferredHeight,
                        client = downloadHttpClient
                    ) ?: throw IllegalStateException("Could not read 1080p HLS playlist from server.")

                    if (plan.isEncrypted) {
                        throw IllegalStateException("This 1080p stream is encrypted (DRM) and cannot be saved offline.")
                    }
                    if (plan.segmentUrls.isEmpty()) {
                        throw IllegalStateException("No video segments found in HLS playlist.")
                    }

                    val ext = if (plan.isFmp4) "mp4" else "ts"
                    val baseId = sanitizeLocalDocId(record.id, "video")
                    val finalFile = File(offlineDir, "$baseId.$ext")
                    val partFile = File("${finalFile.absolutePath}.part")
                    val totalSegs = plan.segmentUrls.size
                    val estTotalBytes = plan.estimatedBytes.coerceAtLeast(0L)

                    val updatedRecord = record.copy(
                        localFilePath = finalFile.absolutePath,
                        format = if (plan.isFmp4) "MP4" else "TS",
                        totalBytes = estTotalBytes,
                        status = DownloadStatus.DOWNLOADING,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    repository.upsertDownload(updatedRecord)

                    // Resume cleanly from completed segment index stored in sidecar metadata if matching URL
                    val metaFile = File("${finalFile.absolutePath}.hls_idx")
                    var startSegIdx = 0
                    if (partFile.exists() && metaFile.exists()) {
                        val saved = runCatching { metaFile.readText().trim().split("|") }.getOrNull()
                        if (saved != null && saved.size == 2 && saved[0] == plan.mediaPlaylistUrl) {
                            startSegIdx = saved[1].toIntOrNull()?.coerceIn(0, totalSegs) ?: 0
                        } else {
                            runCatching { partFile.delete() }
                            runCatching { metaFile.delete() }
                        }
                    }

                    var downloadedBytes = if (startSegIdx > 0 && partFile.exists()) partFile.length() else 0L
                    finalFile.parentFile?.mkdirs()

                    FileOutputStream(partFile, startSegIdx > 0).use { out ->
                        // Download fMP4 initialization segment once if starting fresh
                        if (startSegIdx == 0 && !plan.initMapUrl.isNullOrBlank()) {
                            val initBytes = fetchSegmentBytesWithRetry(record.id, plan.initMapUrl, mergedHeaders)
                            out.write(initBytes)
                            downloadedBytes += initBytes.size.toLong()
                        }

                        var lastDbEmitMs = System.currentTimeMillis()
                        var lastNotifEmitMs = 0L
                        var lastSpeedBytes = downloadedBytes
                        var lastSpeedMs = lastDbEmitMs

                        var nextIdx = startSegIdx
                        while (nextIdx < totalSegs) {
                            if (!isActive || pausedIds.contains(record.id)) {
                                out.flush()
                                cancelDownloadNotification(record.id)
                                return@withPermit
                            }
                            val batchEnd = (nextIdx + HLS_PARALLEL_SEGMENTS).coerceAtMost(totalSegs)
                            val batchResults = coroutineScope {
                                (nextIdx until batchEnd).map { idx ->
                                    async {
                                        idx to fetchSegmentBytesWithRetry(record.id, plan.segmentUrls[idx], mergedHeaders)
                                    }
                                }.awaitAll()
                            }.sortedBy { it.first }

                            if (!isActive || pausedIds.contains(record.id)) {
                                out.flush()
                                cancelDownloadNotification(record.id)
                                return@withPermit
                            }

                            for ((_, segBytes) in batchResults) {
                                out.write(segBytes)
                                downloadedBytes += segBytes.size.toLong()
                            }

                            nextIdx = batchEnd
                            val completedSegs = nextIdx
                            runCatching { metaFile.writeText("${plan.mediaPlaylistUrl}|$completedSegs") }

                            val projectedTotal = if (completedSegs >= 3) {
                                val avgSeg = downloadedBytes.toDouble() / completedSegs.toDouble()
                                maxOf(downloadedBytes, (avgSeg * totalSegs).toLong())
                            } else {
                                maxOf(estTotalBytes, downloadedBytes)
                            }

                            val now = System.currentTimeMillis()
                            if (now - lastDbEmitMs >= 380L || completedSegs == totalSegs) {
                                lastDbEmitMs = now
                                repository.updateDownloadProgress(
                                    id = record.id,
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = projectedTotal,
                                    status = DownloadStatus.DOWNLOADING
                                )
                                if (now - lastNotifEmitMs >= 850L || completedSegs == totalSegs) {
                                    val dt = (now - lastSpeedMs).coerceAtLeast(1L)
                                    val speedMbps = ((downloadedBytes - lastSpeedBytes) / 1048576.0) / (dt / 1000.0)
                                    lastSpeedBytes = downloadedBytes
                                    lastSpeedMs = now
                                    lastNotifEmitMs = now
                                    val pct = ((completedSegs * 100L) / totalSegs).toInt().coerceIn(0, 100)
                                    val detailTxt = String.format(
                                        java.util.Locale.US,
                                        "%d%% • %.1f / %.1f MB • %.1f MB/s",
                                        pct,
                                        downloadedBytes / 1048576.0,
                                        projectedTotal / 1048576.0,
                                        speedMbps.coerceAtLeast(0.0)
                                    )
                                    refreshForegroundService(record.title, pct, detailTxt)
                                    postDownloadProgressNotification(record.id, record.title, downloadedBytes, projectedTotal)
                                }
                            }
                        }
                        out.flush()
                    }

                    if (!isActive || pausedIds.contains(record.id)) {
                        cancelDownloadNotification(record.id)
                        return@withPermit
                    }

                    if (finalFile.exists()) finalFile.delete()
                    val renamed = partFile.renameTo(finalFile)
                    if (!renamed) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }
                    runCatching { metaFile.delete() }

                    val finalSize = finalFile.length().coerceAtLeast(downloadedBytes)
                    val isTv = runCatching { appContext.isAndroidTvDevice() }.getOrDefault(false)
                    val wantsGalleryExport = saveToGalleryPrefs.remove(record.id) ?: !isTv
                    val freeAfter = getAvailableDeviceBytes()
                    val savedToGallery = if (
                        wantsGalleryExport &&
                        !isTv &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        finalSize <= 4_096L * 1024L * 1024L &&
                        freeAfter > finalSize + MIN_FREE_BYTES
                    ) {
                        saveFileToGallery(
                            sourceFile = finalFile,
                            title = record.title,
                            season = record.season,
                            episode = record.episode,
                            quality = record.quality,
                            format = if (plan.isFmp4) "MP4" else "TS"
                        ).isSuccess
                    } else {
                        false
                    }

                    repository.updateDownloadProgress(
                        id = record.id,
                        downloadedBytes = finalSize,
                        totalBytes = finalSize,
                        status = DownloadStatus.COMPLETED,
                        errorMessage = ""
                    )
                    postDownloadFinishedNotification(
                        downloadId = record.id,
                        title = record.title,
                        succeeded = true,
                        savedToGallery = savedToGallery
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (pausedIds.contains(record.id) || !isActive) return@withPermit
                    val msg = e.localizedMessage ?: "1080p HLS download failed"
                    Log.w(TAG, "HLS download failed for ${record.title}: $msg")
                    val currentBase = sanitizeLocalDocId(record.id, "video")
                    val actualPartBytes = maxOf(
                        File(offlineDir, "$currentBase.ts.part").takeIf { it.exists() }?.length() ?: 0L,
                        File(offlineDir, "$currentBase.mp4.part").takeIf { it.exists() }?.length() ?: 0L
                    )
                    repository.updateDownloadProgress(
                        id = record.id,
                        downloadedBytes = actualPartBytes,
                        totalBytes = maxOf(record.totalBytes, actualPartBytes),
                        status = DownloadStatus.FAILED,
                        errorMessage = msg.take(140)
                    )
                    postDownloadFinishedNotification(record.id, record.title, succeeded = false, detail = msg.take(80))
                }
            }
            activeJobs.remove(record.id)
            if (activeJobs.isEmpty()) BackgroundDownloadService.stop(appContext)
        }

        activeJobs[record.id] = job
        refreshForegroundService(record.title, progressPct = 0, detail = "Preparing 1080p segments…")
    }

    private suspend fun fetchSegmentBytesWithRetry(
        downloadId: String,
        url: String,
        headers: Map<String, String>
    ): ByteArray {
        var lastErr: Exception? = null
        repeat(3) { attempt ->
            if (pausedIds.contains(downloadId)) throw CancellationException("Paused")
            try {
                val req = StreamSizeProbe.buildRequest(url, headers, method = "GET")
                val call = downloadHttpClient.newCall(req)
                registerCall(downloadId, call)
                try {
                    call.execute().use { res ->
                        if (!res.isSuccessful) {
                            throw IllegalStateException("Segment HTTP ${res.code}")
                        }
                        return res.body?.bytes() ?: throw IllegalStateException("Empty segment body")
                    }
                } finally {
                    unregisterCall(downloadId, call)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErr = e
                if (attempt < 2) kotlinx.coroutines.delay(400L * (attempt + 1))
            }
        }
        throw lastErr ?: IllegalStateException("Failed to fetch video segment")
    }

    private enum class ParallelResult { SUCCESS, PAUSED, UNSUPPORTED, FAILED }

    private fun buildMediaRequestBuilder(
        url: String,
        refererHeader: String,
        extraHeaders: Map<String, String>,
        isHakunaCdn: Boolean
    ): Request.Builder {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", extraHeaders["User-Agent"] ?: MovieBoxDirectClient.CHROME_USER_AGENT)
            .header("Accept", "*/*")
        if (isHakunaCdn) {
            MovieBoxDirectClient.CHROME_VIDEO_HEADERS.forEach { (k, v) ->
                reqBuilder.header(k, v)
            }
            val ref = refererHeader.takeIf {
                it.isNotBlank() &&
                    !it.contains("aoneroom.com", ignoreCase = true) &&
                    !it.contains("movie-box.co", ignoreCase = true) &&
                    !it.contains("moviebox.ph", ignoreCase = true)
            } ?: MovieBoxDirectClient.DEFAULT_REFERER
            reqBuilder.header("Referer", ref)
        } else if (refererHeader.isNotBlank()) {
            reqBuilder.header("Referer", refererHeader)
        }
        extraHeaders.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) &&
                !k.equals("Referer", ignoreCase = true) &&
                !k.equals("Origin", ignoreCase = true) &&
                v.isNotBlank()
            ) {
                reqBuilder.header(k, v)
            }
        }
        return reqBuilder
    }

    /**
     * Multi-connection parallel HTTP Range download writing directly into a single `.part` file
     * via `FileChannel.write(buffer, offset)` (zero duplicate disk space, zero merge delay).
     */
    private suspend fun tryParallelRangeDownload(
        client: OkHttpClient,
        record: DownloadedMediaItem,
        partFile: File,
        rangesFile: File,
        finalFile: File,
        extraHeaders: Map<String, String>,
        isHakunaCdn: Boolean,
        workerCount: Int
    ): ParallelResult {
        // Probe total size & verify 206 Range support
        val totalBytes: Long = try {
            val probeReq = buildMediaRequestBuilder(record.streamUrl, record.refererHeader, extraHeaders, isHakunaCdn)
                .header("Range", "bytes=0-0")
                .build()
            val probeCall = client.newCall(probeReq)
            registerCall(record.id, probeCall)
            try {
                probeCall.execute().use { res ->
                    if (res.code != 206) return ParallelResult.UNSUPPORTED
                    val rangeHdr = res.header("Content-Range").orEmpty()
                    val parsed = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE)
                        .find(rangeHdr)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: -1L
                    if (parsed < PARALLEL_MIN_BYTES) return ParallelResult.UNSUPPORTED
                    parsed
                }
            } finally {
                unregisterCall(record.id, probeCall)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return ParallelResult.FAILED
        }

        if (pausedIds.contains(record.id)) return ParallelResult.PAUSED

        val chunks = workerCount.coerceIn(2, 6)
        val chunkSize = (totalBytes + chunks - 1L) / chunks
        val starts = LongArray(chunks) { i -> i * chunkSize }
        val ends = LongArray(chunks) { i -> minOf(totalBytes - 1L, (i + 1L) * chunkSize - 1L) }
        val done = LongArray(chunks) { 0L }

        // Restore exact per-chunk progress if resuming a previous parallel download
        if (partFile.exists() && rangesFile.exists()) {
            val saved = runCatching { rangesFile.readText().trim().split("|") }.getOrNull()
            if (saved != null && saved.size == 3 && saved[0] == record.streamUrl &&
                saved[1].toLongOrNull() == totalBytes
            ) {
                val parsedDone = saved[2].split(",").mapNotNull { it.toLongOrNull() }
                if (parsedDone.size == chunks) {
                    for (i in 0 until chunks) {
                        val maxLen = (ends[i] - starts[i] + 1L).coerceAtLeast(0L)
                        done[i] = parsedDone[i].coerceIn(0L, maxLen)
                    }
                }
            } else {
                runCatching { partFile.delete() }
                runCatching { rangesFile.delete() }
            }
        }

        val initialDownloaded = done.sum()
        val totalDownloaded = AtomicLong(initialDownloaded)
        val rangeRejected = AtomicBoolean(false)

        fun saveRanges() {
            runCatching {
                rangesFile.writeText("${record.streamUrl}|$totalBytes|${done.joinToString(",")}")
            }
        }

        finalFile.parentFile?.mkdirs()
        saveRanges()

        val progressLock = Any()
        var lastDbEmitMs = System.currentTimeMillis()
        var lastNotifEmitMs = 0L
        var lastSpeedBytes = initialDownloaded
        var lastSpeedMs = lastDbEmitMs

        try {
            RandomAccessFile(partFile, "rw").use { raf ->
                if (raf.length() != totalBytes) {
                    raf.setLength(totalBytes)
                }
                val channel = raf.channel

                coroutineScope {
                    (0 until chunks).map { i ->
                        async(Dispatchers.IO) {
                            val chunkLen = ends[i] - starts[i] + 1L
                            if (done[i] >= chunkLen) return@async
                            var attempt = 0
                            while (attempt < 3 && isActive && !pausedIds.contains(record.id) && !rangeRejected.get()) {
                                attempt++
                                val reqStart = starts[i] + done[i]
                                if (reqStart > ends[i]) return@async
                                val req = buildMediaRequestBuilder(
                                    record.streamUrl,
                                    record.refererHeader,
                                    extraHeaders,
                                    isHakunaCdn
                                )
                                    .header("Range", "bytes=$reqStart-${ends[i]}")
                                    .build()
                                val call = client.newCall(req)
                                registerCall(record.id, call)
                                try {
                                    call.execute().use { res ->
                                        if (res.code == 403 || res.code == 416 || res.code == 426 || res.code == 429 || res.code != 206) {
                                            rangeRejected.set(true)
                                            throw IllegalStateException("Range HTTP ${res.code}")
                                        }
                                        val body = res.body ?: throw IllegalStateException("Empty chunk body")
                                        var writeOffset = reqStart
                                        val buf = ByteArray(256 * 1024)
                                        body.byteStream().use { input ->
                                            while (isActive && !pausedIds.contains(record.id) && !rangeRejected.get()) {
                                                val read = input.read(buf)
                                                if (read == -1) break
                                                val bb = ByteBuffer.wrap(buf, 0, read)
                                                var written = 0
                                                while (bb.hasRemaining()) {
                                                    written += channel.write(bb, writeOffset + written)
                                                }
                                                writeOffset += read
                                                done[i] += read
                                                val overall = totalDownloaded.addAndGet(read.toLong())
                                                val now = System.currentTimeMillis()
                                                val shouldEmit = synchronized(progressLock) {
                                                    if (now - lastDbEmitMs >= 320L) {
                                                        lastDbEmitMs = now
                                                        true
                                                    } else false
                                                }
                                                if (shouldEmit && !pausedIds.contains(record.id)) {
                                                    saveRanges()
                                                    repository.updateDownloadProgress(
                                                        id = record.id,
                                                        downloadedBytes = overall,
                                                        totalBytes = totalBytes,
                                                        status = DownloadStatus.DOWNLOADING
                                                    )
                                                    val shouldNotif = synchronized(progressLock) {
                                                        if (now - lastNotifEmitMs >= 850L) {
                                                            lastNotifEmitMs = now
                                                            true
                                                        } else false
                                                    }
                                                    if (shouldNotif) {
                                                        val dt = (now - lastSpeedMs).coerceAtLeast(1L)
                                                        val speedMbps = ((overall - lastSpeedBytes) / 1048576.0) / (dt / 1000.0)
                                                        lastSpeedBytes = overall
                                                        lastSpeedMs = now
                                                        val pct = ((overall * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                                        val detailTxt = String.format(
                                                            java.util.Locale.US,
                                                            "%d%% • %.1f / %.1f MB • %.1f MB/s",
                                                            pct,
                                                            overall / 1048576.0,
                                                            totalBytes / 1048576.0,
                                                            speedMbps.coerceAtLeast(0.0)
                                                        )
                                                        refreshForegroundService(record.title, pct, detailTxt)
                                                        postDownloadProgressNotification(record.id, record.title, overall, totalBytes)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    return@async
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (rangeRejected.get() || pausedIds.contains(record.id) || attempt >= 3) {
                                        throw e
                                    }
                                    kotlinx.coroutines.delay(500L * attempt)
                                } finally {
                                    unregisterCall(record.id, call)
                                }
                            }
                        }
                    }.awaitAll()
                }
                channel.force(false)
            }
        } catch (e: CancellationException) {
            saveRanges()
            if (pausedIds.contains(record.id)) return ParallelResult.PAUSED
            throw e
        } catch (e: Exception) {
            saveRanges()
            Log.w(TAG, "Parallel download fell back for ${record.title}: ${e.message}")
            return if (pausedIds.contains(record.id)) ParallelResult.PAUSED
            else if (rangeRejected.get()) ParallelResult.UNSUPPORTED
            else ParallelResult.FAILED
        }

        if (pausedIds.contains(record.id)) {
            saveRanges()
            return ParallelResult.PAUSED
        }

        val finalDownloaded = totalDownloaded.get()
        if (finalDownloaded < totalBytes) {
            saveRanges()
            return ParallelResult.FAILED
        }

        if (finalFile.exists()) finalFile.delete()
        val renamed = partFile.renameTo(finalFile)
        if (!renamed) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
        runCatching { rangesFile.delete() }

        val finalSize = finalFile.length().coerceAtLeast(totalBytes)
        val isTv = runCatching { appContext.isAndroidTvDevice() }.getOrDefault(false)
        val wantsGalleryExport = saveToGalleryPrefs.remove(record.id) ?: !isTv
        val freeBytesAfterDl = getAvailableDeviceBytes()
        val canDuplicateToGallery = wantsGalleryExport &&
            !isTv &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            finalSize <= 4_096L * 1024L * 1024L &&
            freeBytesAfterDl > finalSize + MIN_FREE_BYTES
        val savedToGallery = if (canDuplicateToGallery) {
            saveFileToGallery(
                sourceFile = finalFile,
                title = record.title,
                season = record.season,
                episode = record.episode,
                quality = record.quality,
                format = record.format
            ).isSuccess
        } else {
            false
        }
        repository.updateDownloadProgress(
            id = record.id,
            downloadedBytes = finalSize,
            totalBytes = finalSize,
            status = DownloadStatus.COMPLETED,
            errorMessage = ""
        )
        postDownloadFinishedNotification(
            downloadId = record.id,
            title = record.title,
            succeeded = true,
            savedToGallery = savedToGallery
        )
        return ParallelResult.SUCCESS
    }

    /**
     * Exports a completed offline download directly to the phone's public Gallery (Movies/CineNova)
     * using zero-permission MediaStore on Android 10+ (Play Policy compliant).
     */
    fun exportDownloadToGallery(item: DownloadedMediaItem): Result<String> {
        val file = File(item.localFilePath)
        if (!file.exists() || file.length() <= 0L) {
            return Result.failure(IllegalStateException("Video file not found on device."))
        }
        return saveFileToGallery(
            sourceFile = file,
            title = item.title,
            season = item.season,
            episode = item.episode,
            quality = item.quality,
            format = item.format
        )
    }

    private fun saveFileToGallery(
        sourceFile: File,
        title: String,
        season: Int,
        episode: Int,
        quality: String,
        format: String = "MP4"
    ): Result<String> {
        val ext = detectVideoExtension(sourceFile.name, format)
        val mimeType = detectVideoMimeType(sourceFile.name, format)
        val epSuffix = if (season > 0 && episode > 0) "_S${season}E${episode}" else ""
        val qSuffix = quality.trim().takeIf { it.isNotBlank() }?.let { "_${it.replace(Regex("[^A-Za-z0-9]"), "")}" }.orEmpty()
        val safeBase = title.replace(Regex("[^A-Za-z0-9._ -]"), "").trim().replace(Regex("\\s+"), "_").take(50).ifBlank { "CineNova_Video" }
        val displayName = "${safeBase}${epSuffix}${qSuffix}.$ext"

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = appContext.contentResolver
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val relPath = "${Environment.DIRECTORY_MOVIES}/CineNova"

                // Avoid duplicate copies if user re-exports the exact same episode/quality
                runCatching {
                    resolver.delete(
                        collection,
                        "${MediaStore.Video.Media.DISPLAY_NAME}=? AND ${MediaStore.Video.Media.RELATIVE_PATH}=?",
                        arrayOf(displayName, "$relPath/")
                    )
                }

                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Video.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values)
                    ?: throw IllegalStateException("Could not create Gallery entry.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                        out.flush()
                    } ?: throw IllegalStateException("Could not write video to Gallery.")
                    val publish = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, publish, null, null)
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
                "Movies/CineNova/$displayName"
            } else {
                val moviesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "CineNova"
                )
                if (!moviesDir.exists() && !moviesDir.mkdirs()) {
                    throw IllegalStateException("Gallery folder unavailable on Android 9 or below.")
                }
                val dest = File(moviesDir, displayName)
                sourceFile.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(appContext, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
                "Movies/CineNova/$displayName"
            }
        }
    }

    private companion object {
        const val TAG = "VideoDownloadMgr"
        const val DOWNLOAD_CHANNEL_ID = "cinenova_downloads"
        const val MAX_CONCURRENT_DOWNLOADS = 3
        const val MIN_FREE_BYTES = 50L * 1024L * 1024L
        const val HLS_PARALLEL_SEGMENTS = 6
        const val PARALLEL_MIN_BYTES = 8L * 1024L * 1024L
        const val PARALLEL_CHUNKS_HAKUNA = 4
        const val PARALLEL_CHUNKS_DEFAULT = 6
    }
}
