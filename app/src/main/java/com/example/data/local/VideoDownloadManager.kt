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
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.data.model.MediaItem
import com.example.data.model.StreamOption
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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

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
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val saveToGalleryPrefs = ConcurrentHashMap<String, Boolean>()
    private val concurrencySemaphore = Semaphore(permits = MAX_CONCURRENT_DOWNLOADS)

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
        activeCalls.remove(downloadId)?.cancel()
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
        activeCalls.remove(downloadId)?.cancel()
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
            }
            repository.deleteDownloadRecord(downloadId)
            pausedIds.remove(downloadId)
        }
    }

    fun deleteAllDownloads() {
        val jobs = activeJobs.values.toList()
        activeCalls.values.forEach { it.cancel() }
        activeCalls.clear()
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
            repository.clearDownloadRecords()
        }
    }

    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(com.example.data.remote.CineNovaNetworkEngine.sharedConnectionPool)
            .dns(com.example.data.remote.CineNovaNetworkEngine.dohDns)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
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
        activeCalls.remove(record.id)?.cancel()
        activeJobs.remove(record.id)?.cancel()

        val job = scope.launch {
            val previous = repository.getDownloadById(record.id)
            val partFile = File("${record.localFilePath}.part")
            val finalFile = File(record.localFilePath)
            if (resetPartIfStreamChanged && previous != null &&
                (previous.streamUrl != record.streamUrl || previous.quality != record.quality)
            ) {
                runCatching { partFile.delete() }
                runCatching { finalFile.delete() }
            }

            repository.upsertDownload(record)

            concurrencySemaphore.withPermit {
                if (!isActive || pausedIds.contains(record.id)) return@withPermit

                val existingPartBytes = if (partFile.exists()) partFile.length() else 0L
                val isHakunaCdn = record.streamUrl.contains(".hakunaymatata.com", ignoreCase = true) ||
                    record.streamUrl.contains(".aoneroom.com", ignoreCase = true)

                val clients = if (isHakunaCdn) {
                    listOf(sharedMediaOkHttpClient, edgePopMediaOkHttpClient, h2MediaOkHttpClient, downloadHttpClient)
                } else {
                    listOf(downloadHttpClient, h2MediaOkHttpClient, sharedMediaOkHttpClient)
                }

                var lastError = "Unable to connect to video server"
                var succeeded = false

                for (client in clients) {
                    if (!isActive || pausedIds.contains(record.id)) return@withPermit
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
                        activeCalls[record.id] = call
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
                                        val buffer = ByteArray(256 * 1024)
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
                            activeCalls.remove(record.id, call)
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
                    val partialBytes = if (partFile.exists()) partFile.length() else existingPartBytes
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
        activeCalls.remove(record.id)?.cancel()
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

                        for (idx in startSegIdx until totalSegs) {
                            if (!isActive || pausedIds.contains(record.id)) {
                                out.flush()
                                cancelDownloadNotification(record.id)
                                return@withPermit
                            }
                            val segUrl = plan.segmentUrls[idx]
                            val segBytes = fetchSegmentBytesWithRetry(record.id, segUrl, mergedHeaders)
                            out.write(segBytes)
                            downloadedBytes += segBytes.size.toLong()

                            val completedSegs = idx + 1
                            runCatching { metaFile.writeText("${plan.mediaPlaylistUrl}|$completedSegs") }

                            val projectedTotal = if (completedSegs >= 3) {
                                val avgSeg = downloadedBytes.toDouble() / completedSegs.toDouble()
                                maxOf(downloadedBytes, (avgSeg * totalSegs).toLong())
                            } else {
                                maxOf(estTotalBytes, downloadedBytes)
                            }

                            val now = System.currentTimeMillis()
                            if (now - lastDbEmitMs >= 450L || completedSegs == totalSegs) {
                                lastDbEmitMs = now
                                repository.updateDownloadProgress(
                                    id = record.id,
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = projectedTotal,
                                    status = DownloadStatus.DOWNLOADING
                                )
                                if (now - lastNotifEmitMs >= 950L || completedSegs == totalSegs) {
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
                activeCalls[downloadId] = call
                try {
                    call.execute().use { res ->
                        if (!res.isSuccessful) {
                            throw IllegalStateException("Segment HTTP ${res.code}")
                        }
                        return res.body?.bytes() ?: throw IllegalStateException("Empty segment body")
                    }
                } finally {
                    activeCalls.remove(downloadId, call)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErr = e
                if (attempt < 2) kotlinx.coroutines.delay(500L * (attempt + 1))
            }
        }
        throw lastErr ?: IllegalStateException("Failed to fetch video segment")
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
    }
}
