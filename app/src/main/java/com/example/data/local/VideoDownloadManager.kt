package com.example.data.local

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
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
import org.json.JSONArray
import org.json.JSONObject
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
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
    // Persist Phone (Gallery) vs In-App (Private Vault) choice across pause/resume & process death
    private val persistedGalleryFlags = appContext.getSharedPreferences("cinenova_dl_gallery_flags", Context.MODE_PRIVATE)
    private val concurrencySemaphore = Semaphore(permits = MAX_CONCURRENT_DOWNLOADS)
    // Allow up to 3 simultaneous MovieBox/Hakuna CDN episode downloads (2 chunks each) so batch downloads
    // never get blocked 1-by-1 behind a single large episode!
    private val hakunaDownloadSemaphore = Semaphore(permits = 3)
    private val activeEpisodeKeys = ConcurrentHashMap<String, String>()
    // Tracks public export folder + basename so async subtitle downloads can also drop matching .srt files for MX Player/VLC
    private data class PublicExportTarget(
        val baseName: String,
        val seriesSubFolder: String,
        val legacyDir: File?
    )
    private val publicExportTargets = ConcurrentHashMap<String, PublicExportTarget>()
    private val publicExportPrefs = appContext.getSharedPreferences("cinenova_dl_public_exports", Context.MODE_PRIVATE)
    private val subtitleSaveLocks = ConcurrentHashMap<String, Mutex>()

    private fun storePublicExportTarget(downloadId: String, target: PublicExportTarget) {
        publicExportTargets[downloadId] = target
        runCatching {
            val obj = JSONObject().apply {
                put("baseName", target.baseName)
                put("seriesSubFolder", target.seriesSubFolder)
                put("legacyDir", target.legacyDir?.absolutePath.orEmpty())
            }
            publicExportPrefs.edit().putString(downloadId, obj.toString()).apply()
        }
    }

    private fun getPublicExportTarget(downloadId: String): PublicExportTarget? {
        publicExportTargets[downloadId]?.let { return it }
        val raw = publicExportPrefs.getString(downloadId, null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val base = obj.optString("baseName").trim()
        if (base.isBlank()) return null
        val legacyPath = obj.optString("legacyDir").trim()
        val target = PublicExportTarget(
            baseName = base,
            seriesSubFolder = obj.optString("seriesSubFolder"),
            legacyDir = legacyPath.takeIf { it.isNotBlank() }?.let { File(it) }
        )
        publicExportTargets[downloadId] = target
        return target
    }

    private class MuxTrackReader(
        val extractor: MediaExtractor,
        val outputTrackIndex: Int,
        val buffer: ByteBuffer
    ) {
        val info = MediaCodec.BufferInfo()
        var ptsUs: Long = Long.MAX_VALUE
            private set
        private var lastWrittenPtsUs: Long = -1L
        var ready: Boolean = false
            private set

        init { advance() }

        fun advance(): Boolean {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) {
                ready = false
                ptsUs = Long.MAX_VALUE
                return false
            }
            buffer.position(0)
            buffer.limit(size)
            val rawPts = extractor.sampleTime.coerceAtLeast(0L)
            val safePts = if (lastWrittenPtsUs >= 0L && rawPts < lastWrittenPtsUs) lastWrittenPtsUs else rawPts
            info.set(0, size, safePts, extractor.sampleFlags)
            ptsUs = safePts
            ready = true
            extractor.advance()
            return true
        }

        fun writeTo(muxer: MediaMuxer) {
            if (ready) {
                lastWrittenPtsUs = info.presentationTimeUs
                muxer.writeSampleData(outputTrackIndex, buffer, info)
            }
        }
    }

    /**
     * Muxes a video-only HLS download with its separate HLS audio rendition into one MP4.
     * Multi-audio series commonly ship HLS with `#EXT-X-MEDIA:TYPE=AUDIO`; without this the
     * downloaded file would have no sound or fail to play after download.
     */
    private fun muxVideoAndAudioToMp4(videoFile: File, audioFile: File, outputFile: File) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)
            var videoTrack = -1
            for (i in 0 until videoExtractor.trackCount) {
                val mime = videoExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) { videoTrack = i; break }
            }
            if (videoTrack < 0) throw IllegalStateException("Downloaded HLS video has no video track")
            var audioTrack = -1
            for (i in 0 until audioExtractor.trackCount) {
                val mime = audioExtractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) { audioTrack = i; break }
            }
            if (audioTrack < 0) throw IllegalStateException("Downloaded HLS audio has no audio track")

            videoExtractor.selectTrack(videoTrack)
            audioExtractor.selectTrack(audioTrack)
            val videoFormat = videoExtractor.getTrackFormat(videoTrack)
            val audioFormat = audioExtractor.getTrackFormat(audioTrack)
            fun maxInputSize(format: MediaFormat, fallback: Int): Int =
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    runCatching { format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(fallback)
                } else fallback

            if (outputFile.exists()) outputFile.delete()
            val outMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = outMuxer
            val outVideoTrack = outMuxer.addTrack(videoFormat)
            val outAudioTrack = outMuxer.addTrack(audioFormat)
            outMuxer.start()

            val videoCap = maxOf(maxInputSize(videoFormat, 2 * 1024 * 1024), 1024 * 1024)
            val audioCap = maxOf(maxInputSize(audioFormat, 512 * 1024), 512 * 1024)
            val vReader = MuxTrackReader(videoExtractor, outVideoTrack, ByteBuffer.allocateDirect(videoCap))
            val aReader = MuxTrackReader(audioExtractor, outAudioTrack, ByteBuffer.allocateDirect(audioCap))

            while (vReader.ready || aReader.ready) {
                when {
                    !vReader.ready -> {
                        aReader.writeTo(outMuxer)
                        aReader.advance()
                    }
                    !aReader.ready -> {
                        vReader.writeTo(outMuxer)
                        vReader.advance()
                    }
                    vReader.ptsUs <= aReader.ptsUs -> {
                        vReader.writeTo(outMuxer)
                        vReader.advance()
                    }
                    else -> {
                        aReader.writeTo(outMuxer)
                        aReader.advance()
                    }
                }
            }
            outMuxer.stop()
            outMuxer.release()
            muxer = null
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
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
        BackgroundDownloadService.onTimeoutPauseCallback = {
            activeJobs.keys.toList().forEach { id -> pauseDownload(id) }
        }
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
                        succeeded && savedToGallery -> "Saved to Phone (Download/CineNova) • Ready for MX Player"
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
        saveToGallery: Boolean = true,
        captions: List<CaptionTrack> = emptyList(),
        selectedCaption: CaptionTrack? = null,
        dubLabel: String = ""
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
        if (availableBytes < MIN_FREE_BYTES) {
            return Result.failure(IllegalStateException("Not enough storage space free (${formatBytesDisplay(availableBytes)} available)."))
        }

        val isHls = StreamSizeProbe.isHlsStream(stream)
        val cleanDubLabel = dubLabel.trim()
        val dubKey = normalizeDubKey(cleanDubLabel)
        val downloadId = buildDownloadId(media.id, media.title, isMovie, season, episode, dubLabel = cleanDubLabel)
        val effSe = if (isMovie) 0 else season.coerceAtLeast(1)
        val effEp = if (isMovie) 0 else episode.coerceAtLeast(1)
        val canonicalTitleKey = MovieBoxDirectClient.cleanDubBaseTitle(media.title)
            .ifBlank { media.title.trim().lowercase() }
        val canonicalEpKey = "$canonicalTitleKey|s$effSe|e$effEp|d:$dubKey"
        val existingActiveId = activeEpisodeKeys[canonicalEpKey]
        if (existingActiveId != null && activeJobs[existingActiveId]?.isActive == true) {
            return Result.success(existingActiveId)
        }
        val ext = if (isHls) "ts" else detectVideoExtension(cleanUrl, stream.format)
        val safeFileName = "${sanitizeLocalDocId(downloadId, "video")}.$ext"
        val finalFile = File(offlineDir, safeFileName)
        val referer = stream.headers["Referer"].orEmpty()
        val chosenQuality = stream.quality.ifBlank { "HD" }.take(32)
        val initialBytes = StreamSizeProbe.parseSizeTextToBytes(stream.sizeText).coerceAtLeast(0L)
        val baseTitle = media.title.ifBlank { "Untitled Video" }.trim()
        val displayTitle = if (cleanDubLabel.isNotBlank() &&
            !baseTitle.contains(cleanDubLabel.substringBefore(' '), ignoreCase = true)
        ) {
            "$baseTitle [$cleanDubLabel]"
        } else {
            baseTitle
        }.take(200)

        val initialRecord = DownloadedMediaItem(
            id = downloadId,
            contentId = media.id.ifBlank { downloadId }.take(128),
            title = displayTitle,
            posterUrl = media.posterUrl.ifBlank { media.backdropUrl }.take(1024),
            mediaType = media.mediaType.wireValue,
            source = media.source.ifBlank { "moviebox" }.take(32),
            season = effSe,
            episode = effEp,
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
        persistedGalleryFlags.edit().putBoolean(downloadId, saveToGallery).apply()
        activeEpisodeKeys[canonicalEpKey] = downloadId
        if (isHls) {
            launchHlsDownloadJob(initialRecord, stream.headers)
        } else {
            launchDownloadJob(initialRecord, stream.headers, resetPartIfStreamChanged = true)
        }
        val combinedCaptions = buildList {
            if (selectedCaption != null) add(selectedCaption)
            addAll(captions)
        }
        if (combinedCaptions.isNotEmpty()) {
            saveSubtitlesForDownload(
                downloadId = downloadId,
                captions = combinedCaptions,
                preferredCaption = selectedCaption,
                refererHeader = referer
            )
        }
        refreshForegroundService(initialRecord.title, progressPct = 0, detail = "Preparing download…")
        return Result.success(downloadId)
    }

    private fun subtitleDirForId(downloadId: String): File {
        val baseId = sanitizeLocalDocId(downloadId, "video")
        return File(offlineDir, "$baseId.subs")
    }

    private fun isContentUri(path: String): Boolean = path.startsWith("content://", ignoreCase = true)

    fun isOfflinePathAvailable(path: String): Boolean {
        if (path.isBlank()) return false
        return if (isContentUri(path)) {
            runCatching {
                appContext.contentResolver.openAssetFileDescriptor(Uri.parse(path), "r")?.use { fd ->
                    fd.length != 0L
                } ?: false
            }.getOrDefault(false)
        } else {
            val file = File(path)
            file.exists() && file.length() > 0L
        }
    }

    private fun subtitleDirForFile(localFilePath: String): File? {
        if (localFilePath.isBlank() || isContentUri(localFilePath)) return null
        val file = File(localFilePath)
        val parent = file.parentFile ?: return null
        val baseName = file.nameWithoutExtension.ifBlank { return null }
        return File(parent, "$baseName.subs")
    }

    /**
     * Best-effort sidecar subtitle saver: stores up to 6 subtitle tracks (preferred, Bangla,
     * English, Hindi, etc.) next to the offline video as `<video_base>.subs/manifest.json`
     * with zero Room database migration required.
     */
    fun saveSubtitlesForDownload(
        downloadId: String,
        captions: List<CaptionTrack>,
        preferredCaption: CaptionTrack? = null,
        refererHeader: String = ""
    ) {
        if (captions.isEmpty()) return
        val preferredUrl = preferredCaption?.url?.trim().orEmpty()
        val deduped = captions
            .filter { it.url.isNotBlank() }
            .distinctBy { it.url.trim() }
            .sortedBy { track ->
                when {
                    preferredUrl.isNotBlank() && track.url.trim() == preferredUrl -> 0
                    BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(track) -> 1
                    BanglaSubtitleEngine.isBengaliTrack(track) -> 2
                    BanglaSubtitleEngine.isEnglishTrack(track) -> 3
                    track.language.startsWith("hi", ignoreCase = true) ||
                        track.label.contains("hindi", ignoreCase = true) -> 4
                    else -> 5
                }
            }
            .take(MAX_OFFLINE_SUBTITLES)

        if (deduped.isEmpty()) return

        scope.launch(Dispatchers.IO) {
            val lock = subtitleSaveLocks.getOrPut(downloadId) { Mutex() }
            lock.withLock {
                runCatching {
                    val subsDir = subtitleDirForId(downloadId)
                    if (!subsDir.exists()) subsDir.mkdirs()

                    val existingManifestFile = File(subsDir, "manifest.json")
                    val existingByUrl = LinkedHashMap<String, JSONObject>()
                    val usedFileNames = HashSet<String>()
                    var existingDefaultUrl = ""
                    if (existingManifestFile.exists()) {
                        runCatching {
                            val oldArr = JSONArray(existingManifestFile.readText())
                            for (i in 0 until oldArr.length()) {
                                val obj = oldArr.optJSONObject(i) ?: continue
                                val srcUrl = obj.optString("sourceUrl").trim()
                                val fName = obj.optString("fileName").trim()
                                if (srcUrl.isNotBlank() && fName.isNotBlank() && File(subsDir, fName).exists()) {
                                    if (obj.optBoolean("isDefault", false) && existingDefaultUrl.isBlank()) {
                                        existingDefaultUrl = srcUrl
                                    }
                                    existingByUrl[srcUrl] = obj
                                    usedFileNames.add(fName)
                                }
                            }
                        }
                    }

                    val finalEntries = mutableListOf<Pair<JSONObject, String>>()
                    val processedUrls = HashSet<String>()
                    var savedCount = 0

                    fun registerEntry(track: CaptionTrack, url: String, fileName: String, isNew: Boolean) {
                        processedUrls.add(url)
                        val entry = JSONObject().apply {
                            put("id", track.id.ifBlank { "offline_sub_${finalEntries.size + 1}" })
                            put("language", track.language.ifBlank { "en" })
                            put("label", track.label.ifBlank { track.language.ifBlank { "Subtitle" } })
                            put("fileName", fileName)
                            put("sourceUrl", url)
                            put("isDefault", false)
                        }
                        // Preserve original id/language/label metadata when reusing an already-saved track
                        if (!isNew) {
                            existingByUrl[url]?.let { old ->
                                if (old.optString("id").isNotBlank()) entry.put("id", old.optString("id"))
                                if (old.optString("language").isNotBlank()) entry.put("language", old.optString("language"))
                                if (old.optString("label").isNotBlank()) entry.put("label", old.optString("label"))
                            }
                        }
                        finalEntries.add(entry to url)
                    }

                    deduped.forEachIndexed { idx, track ->
                        val rawUrl = track.url.trim()
                        val existingObj = existingByUrl[rawUrl]
                        val existingName = existingObj?.optString("fileName")?.trim().orEmpty()
                        if (existingName.isNotBlank() && File(subsDir, existingName).let { it.exists() && it.length() > 0L }) {
                            registerEntry(track, rawUrl, existingName, isNew = false)
                            savedCount++
                            return@forEachIndexed
                        }
                        val bytes = fetchSubtitleBytes(rawUrl, refererHeader)
                        if (bytes.isEmpty() || looksLikeHtmlDocument(bytes)) return@forEachIndexed
                        val isVtt = rawUrl.substringBefore('?').endsWith(".vtt", ignoreCase = true) ||
                            bytes.copyOfRange(0, minOf(bytes.size, 32))
                                .toString(Charsets.UTF_8)
                                .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                                .startsWith("WEBVTT", ignoreCase = true)
                        val ext = if (isVtt) "vtt" else "srt"
                        val safeLang = track.language
                            .lowercase()
                            .replace(Regex("[^a-z0-9_-]"), "")
                            .take(12)
                            .ifBlank { "sub" }
                        var fileName = "${idx + 1}_${safeLang}.$ext"
                        var dupIdx = 2
                        while (fileName in usedFileNames || File(subsDir, fileName).exists()) {
                            fileName = "${idx + 1}_${safeLang}_${dupIdx}.$ext"
                            dupIdx++
                        }
                        val outFile = File(subsDir, fileName)
                        val tmpFile = File(subsDir, "$fileName.tmp")
                        val wrote = runCatching {
                            tmpFile.writeBytes(bytes)
                            if (outFile.exists()) outFile.delete()
                            if (!tmpFile.renameTo(outFile)) {
                                tmpFile.copyTo(outFile, overwrite = true)
                                tmpFile.delete()
                            }
                            true
                        }.getOrDefault(false)
                        if (wrote) {
                            usedFileNames.add(fileName)
                            registerEntry(track, rawUrl, fileName, isNew = true)
                            savedCount++
                        }
                    }

                    // Keep previously saved tracks for this exact download even if this pass only has a subset
                    for ((oldUrl, oldObj) in existingByUrl) {
                        if (oldUrl in processedUrls) continue
                        val fName = oldObj.optString("fileName").trim()
                        if (fName.isBlank() || !File(subsDir, fName).let { it.exists() && it.length() > 0L }) continue
                        finalEntries.add(oldObj to oldUrl)
                    }

                    if (finalEntries.isNotEmpty()) {
                        val manifestArray = JSONArray()
                        val chosenDefaultUrl = when {
                            preferredUrl.isNotBlank() -> preferredUrl.takeIf { pu -> finalEntries.any { it.second == pu } }.orEmpty()
                            existingDefaultUrl.isNotBlank() && finalEntries.any { it.second == existingDefaultUrl } -> existingDefaultUrl
                            else -> finalEntries.first().second
                        }
                        finalEntries.forEachIndexed { _, (obj, url) ->
                            obj.put("isDefault", url == chosenDefaultUrl)
                            manifestArray.put(obj)
                        }
                        val tmpManifest = File(subsDir, "manifest.json.tmp")
                        tmpManifest.writeText(manifestArray.toString())
                        if (existingManifestFile.exists()) existingManifestFile.delete()
                        if (!tmpManifest.renameTo(existingManifestFile)) {
                            tmpManifest.copyTo(existingManifestFile, overwrite = true)
                            tmpManifest.delete()
                        }
                        // If the video was already exported to Download/CineNova, drop matching .srt files beside it now!
                        getPublicExportTarget(downloadId)?.let { target ->
                            exportSubtitlesToPublicFolder(downloadId, target)
                        }
                    } else if (subsDir.listFiles().isNullOrEmpty()) {
                        subsDir.delete()
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Offline subtitle save failed for $downloadId: ${err.message}")
                }
            }
        }
    }

    /**
     * Loads saved offline subtitle sidecar tracks for a downloaded video.
     * Returns (orderedCaptions, preferredDefaultCaption).
     */
    fun loadOfflineCaptions(download: DownloadedMediaItem): Pair<List<CaptionTrack>, CaptionTrack?> {
        val subsDir = listOfNotNull(
            subtitleDirForFile(download.localFilePath),
            subtitleDirForId(download.id)
        ).firstOrNull { it.isDirectory } ?: return emptyList<CaptionTrack>() to null

        val manifestFile = File(subsDir, "manifest.json")
        val loaded = mutableListOf<Pair<CaptionTrack, Boolean>>()

        if (manifestFile.isFile) {
            runCatching {
                val arr = JSONArray(manifestFile.readText())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fileName = obj.optString("fileName").trim()
                    if (fileName.isBlank() || fileName.contains("/") || fileName.contains("..")) continue
                    val subFile = File(subsDir, fileName)
                    if (!subFile.isFile || subFile.length() <= 0L) continue
                    val track = CaptionTrack(
                        id = obj.optString("id").ifBlank { "offline_sub_$i" },
                        language = obj.optString("language").ifBlank { "en" },
                        label = obj.optString("label").ifBlank { "Subtitle" },
                        url = Uri.fromFile(subFile).toString()
                    )
                    loaded.add(track to obj.optBoolean("isDefault", false))
                }
            }
        }

        if (loaded.isEmpty()) {
            // Fallback: scan any raw .srt/.vtt sidecar files present in the folder
            subsDir.listFiles()
                ?.filter { it.isFile && it.length() > 0L && (it.extension.equals("srt", true) || it.extension.equals("vtt", true)) }
                ?.sortedBy { it.name }
                ?.forEachIndexed { idx, file ->
                    val guessLang = file.nameWithoutExtension.substringAfter('_', "en").take(12)
                    val label = when {
                        guessLang.startsWith("bn", true) -> "Bengali (Offline)"
                        guessLang.startsWith("en", true) -> "English (Offline)"
                        guessLang.startsWith("hi", true) -> "Hindi (Offline)"
                        else -> "${guessLang.uppercase()} (Offline)"
                    }
                    loaded.add(
                        CaptionTrack(
                            id = "offline_scan_$idx",
                            language = guessLang,
                            label = label,
                            url = Uri.fromFile(file).toString()
                        ) to (idx == 0)
                    )
                }
        }

        if (loaded.isEmpty()) return emptyList<CaptionTrack>() to null

        val defaultUrl = loaded.firstOrNull { it.second }?.first?.url
        val ordered = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(loaded.map { it.first })
        val defaultTrack = (defaultUrl?.let { u -> ordered.firstOrNull { it.url == u } })
            ?: ordered.firstOrNull { BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(it) }
            ?: ordered.firstOrNull { BanglaSubtitleEngine.isBengaliTrack(it) }
            ?: ordered.firstOrNull { BanglaSubtitleEngine.isEnglishTrack(it) }
            ?: ordered.firstOrNull()
        return ordered to defaultTrack
    }

    private fun fetchSubtitleBytes(url: String, refererHeader: String): ByteArray {
        return runCatching {
            when {
                url.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(url).path ?: return@runCatching ByteArray(0)
                    File(path).takeIf { it.isFile && it.length() in 1L..MAX_SUBTITLE_BYTES }?.readBytes()
                        ?: ByteArray(0)
                }
                url.startsWith("content://", ignoreCase = true) -> {
                    appContext.contentResolver.openInputStream(Uri.parse(url))?.use { it.readBytes() }
                        ?.takeIf { it.size in 1..MAX_SUBTITLE_BYTES.toInt() }
                        ?: ByteArray(0)
                }
                url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> {
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                        .header("Accept", "*/*")
                    if (refererHeader.isNotBlank()) {
                        reqBuilder.header("Referer", refererHeader)
                    }
                    downloadHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use ByteArray(0)
                        val bytes = resp.body?.bytes() ?: return@use ByteArray(0)
                        if (bytes.size in 1..MAX_SUBTITLE_BYTES.toInt()) bytes else ByteArray(0)
                    }
                }
                else -> ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
    }

    private fun looksLikeHtmlDocument(bytes: ByteArray): Boolean {
        val sample = bytes.copyOfRange(0, minOf(bytes.size, 128))
            .toString(Charsets.UTF_8)
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return sample.startsWith("<!doctype", ignoreCase = true) ||
            sample.startsWith("<html", ignoreCase = true)
    }

    fun retryDownload(item: DownloadedMediaItem, wifiOnly: Boolean = false): Result<Unit> {
        if (wifiOnly && !isOnWifi()) {
            return Result.failure(IllegalStateException("Wi-Fi only downloads enabled. Connect to Wi-Fi or update Settings."))
        }
        val availableBytes = getAvailableDeviceBytes()
        if (availableBytes < MIN_FREE_BYTES) {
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
        val oldJob = activeJobs.remove(downloadId)
        oldJob?.cancel()
        if (activeJobs.isEmpty()) BackgroundDownloadService.stop(appContext)
        scope.launch {
            runCatching { oldJob?.join() }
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
                if (isContentUri(existing.localFilePath)) {
                    runCatching {
                        appContext.contentResolver.delete(Uri.parse(existing.localFilePath), null, null)
                    }
                } else {
                    val target = File(existing.localFilePath)
                    runCatching { target.delete() }
                    runCatching { File("${existing.localFilePath}.part").delete() }
                    runCatching { File("${existing.localFilePath}.hls_idx").delete() }
                    runCatching { File("${existing.localFilePath}.ranges").delete() }
                    runCatching { subtitleDirForFile(existing.localFilePath)?.deleteRecursively() }
                }
            }
            runCatching { subtitleDirForId(downloadId).deleteRecursively() }
            repository.deleteDownloadRecord(downloadId)
            pausedIds.remove(downloadId)
        }
    }

    fun deleteAllDownloads() {
        val jobs = activeJobs.values.toList()
        clearAllCalls()
        jobs.forEach { it.cancel() }
        activeJobs.clear()
        activeEpisodeKeys.clear()
        pausedIds.clear()
        BackgroundDownloadService.stop(appContext)
        scope.launch {
            jobs.forEach { runCatching { it.join() } }
            val existingRows = runCatching { repository.observeDownloads().firstOrNull().orEmpty() }.getOrDefault(emptyList())
            existingRows.forEach { row ->
                cancelDownloadNotification(row.id)
                if (isContentUri(row.localFilePath)) {
                    runCatching { appContext.contentResolver.delete(Uri.parse(row.localFilePath), null, null) }
                }
            }
            runCatching {
                offlineDir.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        file.delete()
                    } else if (file.isDirectory && file.name.endsWith(".subs")) {
                        file.deleteRecursively()
                    }
                }
            }
            repository.clearDownloadRecords()
        }
    }

    private val downloadDispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 8
        }
    }

    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(downloadDispatcher)
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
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
        val prevJob = activeJobs.remove(record.id)
        prevJob?.cancel()

        val canonicalTitleKey = MovieBoxDirectClient.cleanDubBaseTitle(record.title)
            .ifBlank { record.title.trim().lowercase() }
        val recordDubKey = extractDubKeyFromRecord(record)
        val canonicalEpKey = "$canonicalTitleKey|s${record.season}|e${record.episode}|d:$recordDubKey"

        lateinit var job: Job
        job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
            prevJob?.let { runCatching { it.join() } }
            val previous = repository.getDownloadById(record.id)
            // Prevent double-saved copies of the EXACT SAME dub + episode under a different mirror,
            // while allowing 2+ different dubs (e.g. Hindi + English) of the same movie/episode to coexist!
            val existingAll = runCatching { repository.observeDownloads().firstOrNull().orEmpty() }.getOrDefault(emptyList())
            for (other in existingAll) {
                if (other.id == record.id) continue
                val otherKey = MovieBoxDirectClient.cleanDubBaseTitle(other.title).ifBlank { other.title.trim().lowercase() }
                val otherDubKey = extractDubKeyFromRecord(other)
                if (otherKey == canonicalTitleKey && other.season == record.season && other.episode == record.episode &&
                    otherDubKey == recordDubKey
                ) {
                    if (other.isActive) {
                        // Already downloading this exact episode under another mirror ID — do not double-download
                        return@launch
                    }
                    // Replace stale/duplicate copy cleanly
                    if (isContentUri(other.localFilePath)) {
                        runCatching { appContext.contentResolver.delete(Uri.parse(other.localFilePath), null, null) }
                    } else if (other.localFilePath.isNotBlank()) {
                        runCatching { File(other.localFilePath).delete() }
                    }
                    repository.deleteDownloadRecord(other.id)
                }
            }
            val partFile = File("${record.localFilePath}.part")
            val rangesFile = File("${record.localFilePath}.ranges")
            val finalFile = File(record.localFilePath)
            if (resetPartIfStreamChanged && previous != null &&
                (previous.streamUrl != record.streamUrl || previous.quality != record.quality)
            ) {
                if (isContentUri(previous.localFilePath)) {
                    runCatching { appContext.contentResolver.delete(Uri.parse(previous.localFilePath), null, null) }
                }
                runCatching { partFile.delete() }
                runCatching { rangesFile.delete() }
                runCatching { finalFile.delete() }
            }

            repository.upsertDownload(record)

            val isHakunaCdn = record.streamUrl.contains(".hakunaymatata.com", ignoreCase = true) ||
                record.streamUrl.contains(".aoneroom.com", ignoreCase = true)

            suspend fun runWithCdnPermit(block: suspend () -> Unit) {
                concurrencySemaphore.withPermit {
                    if (isHakunaCdn) {
                        hakunaDownloadSemaphore.withPermit { block() }
                    } else {
                        block()
                    }
                }
            }

            runWithCdnPermit {
                if (!isActive || pausedIds.contains(record.id)) return@runWithCdnPermit

                val clients = if (isHakunaCdn) {
                    listOf(sharedMediaOkHttpClient, edgePopMediaOkHttpClient, h2MediaOkHttpClient, downloadHttpClient)
                } else {
                    listOf(downloadHttpClient, h2MediaOkHttpClient, sharedMediaOkHttpClient)
                }

                var lastError = "Unable to connect to video server"
                var succeeded = false
                var preserveParallelProgress = false

                // Try high-speed parallel HTTP Range downloading first (when fresh or resuming a .ranges file)
                val canTryParallel = !partFile.exists() || rangesFile.exists()
                if (canTryParallel) {
                    val workerCount = if (isHakunaCdn) PARALLEL_CHUNKS_HAKUNA else PARALLEL_CHUNKS_DEFAULT
                    var rangeUnsupported = false
                    for (rawClient in clients.take(2)) {
                        if (!isActive || pausedIds.contains(record.id)) return@runWithCdnPermit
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
                            return@runWithCdnPermit
                        } else if (parallelOutcome == ParallelResult.UNSUPPORTED) {
                            // Server does not support Range or rate-limited parallel chunks — wipe sparse pre-allocated partFile!
                            rangeUnsupported = true
                            runCatching { rangesFile.delete() }
                            runCatching { partFile.delete() }
                            break
                        }
                    }
                    if (!succeeded && !rangesFile.exists() && partFile.exists() && partFile.length() == 0L) {
                        runCatching { partFile.delete() }
                    }
                    if (!succeeded && !rangeUnsupported && rangesFile.exists()) {
                        val savedBytes = readSavedRangeBytes(rangesFile)
                        if (savedBytes > 0L) {
                            // Preserve already-downloaded chunk progress so Resume does not re-download MB from byte 0
                            preserveParallelProgress = true
                            lastError = "Connection interrupted. Tap Resume to continue without losing data."
                        }
                    }
                }

                if (!succeeded && !preserveParallelProgress && rangesFile.exists()) {
                    // Only discard parallel state when Range is unsupported or 0 bytes were saved
                    runCatching { rangesFile.delete() }
                    runCatching { partFile.delete() }
                }

                for ((clientIdx, client) in clients.withIndex()) {
                    if (succeeded || preserveParallelProgress || !isActive || pausedIds.contains(record.id)) break
                    var clientAttempt = 0
                    while (clientAttempt < 3 && !succeeded && isActive && !pausedIds.contains(record.id)) {
                    clientAttempt++
                    var shouldRetryAfterBackoff = false
                    var backoffMs = 1_500L * clientAttempt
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
                            val whitelisted = MovieBoxDirectClient.WHITELISTED_STREAM_REFERERS
                            val ref = if (clientAttempt > 1 || clientIdx > 0) {
                                whitelisted[(clientIdx + clientAttempt) % whitelisted.size]
                            } else {
                                record.refererHeader.takeIf {
                                    it.isNotBlank() &&
                                        !it.contains("aoneroom.com", ignoreCase = true) &&
                                        !it.contains("movie-box.co", ignoreCase = true) &&
                                        !it.contains("moviebox.ph", ignoreCase = true)
                                } ?: MovieBoxDirectClient.DEFAULT_REFERER
                            }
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
                                        runCatching { partFile.delete() }
                                        shouldRetryAfterBackoff = true
                                        backoffMs = 400L
                                    } else if (response.code == 429 || response.code == 426 || response.code >= 500) {
                                        val retryAfterSec = response.header("Retry-After")?.toLongOrNull()
                                        backoffMs = if (retryAfterSec != null && retryAfterSec in 1..15) {
                                            retryAfterSec * 1000L
                                        } else {
                                            2_200L * clientAttempt
                                        }
                                        shouldRetryAfterBackoff = true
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
                                val totalFromRange = CONTENT_RANGE_TOTAL_REGEX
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
                                                }
                                            }
                                        }
                                        out.flush()
                                    }
                                }

                                if (!isActive || pausedIds.contains(record.id)) {
                                    cancelDownloadNotification(record.id)
                                    return@runWithCdnPermit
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

                                val finalSize = finalFile.length().takeIf { it > 0L } ?: downloaded
                                finalizeCompletedDownload(
                                    record = record,
                                    finalFile = finalFile,
                                    finalSize = finalSize,
                                    formatForGallery = record.format
                                )
                                succeeded = true
                            }
                        } finally {
                            unregisterCall(record.id, call)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (pausedIds.contains(record.id) || !isActive) return@runWithCdnPermit
                        lastError = e.localizedMessage ?: "Download interrupted"
                        Log.w(TAG, "Download attempt $clientAttempt failed for ${record.title}: $lastError")
                        if (clientAttempt < 3) {
                            kotlinx.coroutines.delay(1_200L * clientAttempt)
                            continue
                        }
                    }
                    if (shouldRetryAfterBackoff && clientAttempt < 3) {
                        kotlinx.coroutines.delay(backoffMs)
                        continue
                    }
                    break
                    }

                    if (succeeded) break
                }

                if (!succeeded && isActive && !pausedIds.contains(record.id)) {
                    val partialBytes = if (rangesFile.exists()) {
                        readSavedRangeBytes(rangesFile)
                    } else if (partFile.exists()) {
                        partFile.length()
                    } else {
                        0L
                    }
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
            } finally {
                activeJobs.remove(record.id, job)
                activeEpisodeKeys.remove(canonicalEpKey, record.id)
                if (activeJobs.isEmpty()) BackgroundDownloadService.stop(appContext)
            }
        }

        activeJobs[record.id] = job
        job.start()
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
        val prevJob = activeJobs.remove(record.id)
        prevJob?.cancel()

        val job = scope.launch {
            try {
                runCatching { prevJob?.join() }
                repository.upsertDownload(record)
                concurrencySemaphore.withPermit {
                    if (!isActive || pausedIds.contains(record.id)) return@withPermit
                    try {
                    val preferredHeight = Regex("(\\d{3,4})").find(record.quality)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1080
                    val mergedHeaders = buildMap {
                        if (record.refererHeader.isNotBlank()) put("Referer", record.refererHeader)
                        putAll(extraHeaders)
                    }
                    val isHakunaHls = record.streamUrl.contains(".hakunaymatata.com", ignoreCase = true) ||
                        record.streamUrl.contains(".aoneroom.com", ignoreCase = true)
                    val hlsClient = if (isHakunaHls) com.example.ui.components.sharedMediaOkHttpClient else downloadHttpClient
                    val plan = StreamSizeProbe.resolveHlsMediaPlan(
                        masterOrMediaUrl = record.streamUrl,
                        headers = mergedHeaders,
                        preferredHeight = preferredHeight,
                        client = hlsClient
                    ) ?: throw IllegalStateException("Could not read 1080p HLS playlist from server.")

                    if (plan.isEncrypted) {
                        throw IllegalStateException("This 1080p stream is encrypted (DRM) and cannot be saved offline.")
                    }
                    if (plan.segmentUrls.isEmpty()) {
                        throw IllegalStateException("No video segments found in HLS playlist.")
                    }

                    val hasSeparateAudio = !plan.audioPlaylistUrl.isNullOrBlank()
                    val ext = if (plan.isFmp4 || hasSeparateAudio) "mp4" else "ts"
                    val baseId = sanitizeLocalDocId(record.id, "video")
                    val finalFile = File(offlineDir, "$baseId.$ext")
                    val partFile = File("${finalFile.absolutePath}.part")
                    val totalSegs = plan.segmentUrls.size
                    val estTotalBytes = plan.estimatedBytes.coerceAtLeast(0L)

                    val updatedRecord = record.copy(
                        localFilePath = finalFile.absolutePath,
                        format = if (plan.isFmp4 || hasSeparateAudio) "MP4" else "TS",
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
                                }
                            }
                        }
                        out.flush()
                    }

                    if (!isActive || pausedIds.contains(record.id)) {
                        cancelDownloadNotification(record.id)
                        return@withPermit
                    }

                    if (hasSeparateAudio) {
                        val audioPlaylistUrl = plan.audioPlaylistUrl.orEmpty()
                        val audioPlan = StreamSizeProbe.resolveHlsMediaPlan(
                            masterOrMediaUrl = audioPlaylistUrl,
                            headers = mergedHeaders,
                            preferredHeight = 0,
                            client = hlsClient
                        ) ?: throw IllegalStateException("Could not read HLS audio playlist from server.")
                        if (audioPlan.isEncrypted) {
                            throw IllegalStateException("This HLS audio track is encrypted (DRM) and cannot be saved offline.")
                        }
                        if (audioPlan.segmentUrls.isEmpty()) {
                            throw IllegalStateException("No audio segments found in HLS playlist.")
                        }
                        val audioPartFile = File(offlineDir, "$baseId.audio.part")
                        if (audioPartFile.exists()) audioPartFile.delete()
                        FileOutputStream(audioPartFile, false).use { audioOut ->
                            if (!audioPlan.initMapUrl.isNullOrBlank()) {
                                val initBytes = fetchSegmentBytesWithRetry(record.id, audioPlan.initMapUrl, mergedHeaders)
                                audioOut.write(initBytes)
                                downloadedBytes += initBytes.size.toLong()
                            }
                            var audioIdx = 0
                            val audioTotal = audioPlan.segmentUrls.size
                            while (audioIdx < audioTotal) {
                                if (!isActive || pausedIds.contains(record.id)) {
                                    audioOut.flush()
                                    cancelDownloadNotification(record.id)
                                    return@withPermit
                                }
                                val batchEnd = (audioIdx + HLS_PARALLEL_SEGMENTS).coerceAtMost(audioTotal)
                                val batchResults = coroutineScope {
                                    (audioIdx until batchEnd).map { idx ->
                                        async {
                                            idx to fetchSegmentBytesWithRetry(record.id, audioPlan.segmentUrls[idx], mergedHeaders)
                                        }
                                    }.awaitAll()
                                }.sortedBy { it.first }
                                for ((_, segBytes) in batchResults) {
                                    audioOut.write(segBytes)
                                    downloadedBytes += segBytes.size.toLong()
                                }
                                audioIdx = batchEnd
                                if (audioIdx == audioTotal || audioIdx % (HLS_PARALLEL_SEGMENTS * 4) == 0) {
                                    repository.updateDownloadProgress(
                                        id = record.id,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = maxOf(estTotalBytes, downloadedBytes),
                                        status = DownloadStatus.DOWNLOADING
                                    )
                                }
                            }
                            audioOut.flush()
                        }
                        if (finalFile.exists()) finalFile.delete()
                        muxVideoAndAudioToMp4(
                            videoFile = partFile,
                            audioFile = audioPartFile,
                            outputFile = finalFile
                        )
                        runCatching { partFile.delete() }
                        runCatching { audioPartFile.delete() }
                        runCatching { metaFile.delete() }
                    } else {
                        if (finalFile.exists()) finalFile.delete()
                        val renamed = partFile.renameTo(finalFile)
                        if (!renamed) {
                            partFile.copyTo(finalFile, overwrite = true)
                            partFile.delete()
                        }
                        runCatching { metaFile.delete() }
                    }

                    val finalSize = finalFile.length().takeIf { it > 0L } ?: downloadedBytes
                    finalizeCompletedDownload(
                        record = record,
                        finalFile = finalFile,
                        finalSize = finalSize,
                        formatForGallery = if (plan.isFmp4 || hasSeparateAudio) "MP4" else "TS"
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
            } finally {
                val myJob = coroutineContext[kotlinx.coroutines.Job]
                if (myJob != null) activeJobs.remove(record.id, myJob) else activeJobs.remove(record.id)
                val canonicalTitleKey = MovieBoxDirectClient.cleanDubBaseTitle(record.title).ifBlank { record.title.trim().lowercase() }
                val recordDubKey = extractDubKeyFromRecord(record)
                activeEpisodeKeys.remove("$canonicalTitleKey|s${record.season}|e${record.episode}|d:$recordDubKey", record.id)
                if (activeJobs.isEmpty()) BackgroundDownloadService.stop(appContext)
            }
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
                val isHakunaSeg = url.contains(".hakunaymatata.com", ignoreCase = true) ||
                    url.contains(".aoneroom.com", ignoreCase = true)
                val segClient = if (isHakunaSeg) com.example.ui.components.sharedMediaOkHttpClient else downloadHttpClient
                val call = segClient.newCall(req)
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

        val progressLock = Any()

        fun saveRanges() {
            val snapshot = synchronized(progressLock) { done.joinToString(",") }
            runCatching {
                rangesFile.writeText("${record.streamUrl}|$totalBytes|$snapshot")
            }
        }

        finalFile.parentFile?.mkdirs()
        saveRanges()

        var lastDbEmitMs = System.currentTimeMillis()
        var lastNotifEmitMs = 0L
        var lastSpeedBytes = initialDownloaded
        var lastSpeedMs = lastDbEmitMs

        try {
            val freeNow = getAvailableDeviceBytes()
            if (totalBytes > 0L && freeNow < totalBytes + MIN_FREE_BYTES) {
                Log.w(TAG, "Insufficient disk space for parallel pre-allocation: need=$totalBytes free=$freeNow")
                return ParallelResult.FAILED
            }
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
                                        if (res.code == 416 || res.code == 200) {
                                            // Confirmed Range unsupported by server
                                            rangeRejected.set(true)
                                            throw IllegalStateException("Range HTTP ${res.code}")
                                        }
                                        if (res.code != 206) {
                                            // Transient 429/5xx/403: retry/fail WITHOUT deleting downloaded gigabytes!
                                            throw IllegalStateException("Transient chunk HTTP ${res.code}")
                                        }
                                        val body = res.body ?: throw IllegalStateException("Empty chunk body")
                                        var writeOffset = reqStart
                                        val buf = ByteArray(256 * 1024)
                                        body.byteStream().use { input ->
                                            while (isActive && !pausedIds.contains(record.id) && !rangeRejected.get()) {
                                                val maxRemaining = (ends[i] - writeOffset + 1L).coerceAtLeast(0L)
                                                if (maxRemaining <= 0L) break
                                                val toRead = minOf(buf.size.toLong(), maxRemaining).toInt()
                                                val read = input.read(buf, 0, toRead)
                                                if (read == -1) break
                                                val bb = ByteBuffer.wrap(buf, 0, read)
                                                var written = 0
                                                while (bb.hasRemaining()) {
                                                    written += channel.write(bb, writeOffset + written)
                                                }
                                                writeOffset += read
                                                synchronized(progressLock) { done[i] += read }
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

        val finalSize = finalFile.length().takeIf { it > 0L } ?: totalBytes
        finalizeCompletedDownload(
            record = record,
            finalFile = finalFile,
            finalSize = finalSize,
            formatForGallery = record.format
        )
        return ParallelResult.SUCCESS
    }

    private data class GalleryExportResult(
        val uriOrPath: String,
        val displayLabel: String
    )

    private fun readSavedRangeBytes(rangesFile: File): Long {
        val parts = runCatching { rangesFile.readText().trim().split("|") }.getOrNull() ?: return 0L
        if (parts.size != 3) return 0L
        return parts[2].split(",").sumOf { it.toLongOrNull()?.coerceAtLeast(0L) ?: 0L }
    }

    /**
     * Finalizes a completed download as a SINGLE copy on disk:
     * when "Phone + App" is selected, moves the video to public Gallery (Movies/CineNova),
     * deletes the duplicate app-private copy immediately, and points Room to the single content:// URI.
     */
    private suspend fun finalizeCompletedDownload(
        record: DownloadedMediaItem,
        finalFile: File,
        finalSize: Long,
        formatForGallery: String
    ) {
        val isTv = runCatching { appContext.isAndroidTvDevice() }.getOrDefault(false)
        val wantsGalleryExport = saveToGalleryPrefs.remove(record.id)
            ?: if (persistedGalleryFlags.contains(record.id)) {
                persistedGalleryFlags.getBoolean(record.id, !isTv)
            } else {
                !isTv
            }
        persistedGalleryFlags.edit().remove(record.id).apply()
        val freeBytesAfterDl = getAvailableDeviceBytes()
        val canMoveToGallery = wantsGalleryExport &&
            !isTv &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            finalSize <= 4_096L * 1024L * 1024L &&
            freeBytesAfterDl > finalSize + MIN_FREE_BYTES

        var finalLocation = finalFile.absolutePath
        var savedToGallery = false
        if (canMoveToGallery) {
            val exported = saveFileToGallery(
                downloadId = record.id,
                sourceFile = finalFile,
                title = record.title,
                season = record.season,
                episode = record.episode,
                quality = record.quality,
                format = formatForGallery
            ).getOrNull()
            if (exported != null) {
                finalLocation = exported.uriOrPath
                savedToGallery = true
                // Delete the duplicate app-private copy so total storage is strictly 1×
                runCatching { finalFile.delete() }
            }
        }

        repository.updateDownloadLocation(
            id = record.id,
            localFilePath = finalLocation,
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
    }

    /**
     * Moves a completed offline download to the phone's public Gallery (Movies/CineNova)
     * using zero-permission MediaStore on Android 10+ (Play Policy compliant), deleting the
     * duplicate app-private copy so storage stays strictly 1×.
     */
    suspend fun exportDownloadToGallery(item: DownloadedMediaItem): Result<String> {
        if (isContentUri(item.localFilePath)) {
            return Result.success("Already saved in Gallery")
        }
        val file = File(item.localFilePath)
        if (!file.exists() || file.length() <= 0L) {
            return Result.failure(IllegalStateException("Video file not found on device."))
        }
        val exported = saveFileToGallery(
            downloadId = item.id,
            sourceFile = file,
            title = item.title,
            season = item.season,
            episode = item.episode,
            quality = item.quality,
            format = item.format
        ).getOrElse { return Result.failure(it) }

        val sizeBytes = file.length().takeIf { it > 0L } ?: item.totalBytes
        runCatching { file.delete() }
        repository.updateDownloadLocation(
            id = item.id,
            localFilePath = exported.uriOrPath,
            downloadedBytes = sizeBytes,
            totalBytes = sizeBytes,
            status = DownloadStatus.COMPLETED,
            errorMessage = ""
        )
        return Result.success(exported.displayLabel)
    }

    /**
     * Converts WebVTT text to standard SubRip (.srt) so MX Player, VLC, Nova & Gallery players
     * auto-load matching companion subtitles without needing VTT support.
     */
    private fun convertVttToSrt(rawText: String): String {
        val cleaned = rawText.trimStart('\uFEFF').replace("\r\n", "\n").replace("\r", "\n")
        if (!cleaned.trimStart().startsWith("WEBVTT", ignoreCase = true)) return cleaned
        val cues = BanglaSubtitleEngine.parseSubtitleCues(cleaned)
        if (cues.isNotEmpty()) {
            return buildString {
                cues.forEachIndexed { idx, cue ->
                    append(idx + 1).append('\n')
                    append(cue.startVtt.replace('.', ',')).append(" --> ").append(cue.endVtt.replace('.', ',')).append('\n')
                    append(cue.text.trim()).append("\n\n")
                }
            }
        }
        val lines = cleaned.lines().dropWhile { it.trim().startsWith("WEBVTT", true) || it.isBlank() || it.startsWith("NOTE") }
        val out = StringBuilder()
        var idx = 1
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.contains("-->")) {
                out.append(idx++).append('\n')
                out.append(line.replace('.', ',').substringBefore(" align:").substringBefore(" position:")).append('\n')
                i++
                while (i < lines.size && lines[i].isNotBlank()) {
                    out.append(lines[i]).append('\n')
                    i++
                }
                out.append('\n')
            } else {
                i++
            }
        }
        return out.toString().ifBlank { cleaned }
    }

    /**
     * Exports saved sidecar subtitles right next to the public video file using standard
     * external-player naming (`VideoBase.srt` for primary + `VideoBase.en.srt` / `VideoBase.bn.srt`)
     * so MX Player, VLC, Nova, and built-in Gallery players detect and display them automatically.
     */
    private fun subtitleLangSuffix(language: String, label: String): String {
        val raw = language.trim().lowercase().substringBefore('-').substringBefore('_')
        val normalized = when (raw) {
            "ben", "bangla", "bengali", "bn" -> "bn"
            "eng", "english", "en" -> "en"
            "hin", "hindi", "hi" -> "hi"
            "urd", "urdu", "ur" -> "ur"
            "ara", "arabic", "ar" -> "ar"
            "fre", "fra", "french", "fr" -> "fr"
            "spa", "spanish", "es" -> "es"
            "ind", "indonesian", "id" -> "id"
            "tam", "tamil", "ta" -> "ta"
            "tel", "telugu", "te" -> "te"
            "mal", "may", "malayalam", "ml" -> "ml"
            "kan", "kannada", "kn" -> "kn"
            "jpn", "japanese", "ja" -> "ja"
            "kor", "korean", "ko" -> "ko"
            "chi", "zho", "chinese", "zh" -> "zh"
            "por", "portuguese", "pt" -> "pt"
            "rus", "russian", "ru" -> "ru"
            "tur", "turkish", "tr" -> "tr"
            "vie", "vietnamese", "vi" -> "vi"
            "tha", "thai", "th" -> "th"
            "fil", "filipino", "tagalog", "tl" -> "tl"
            "ger", "deu", "german", "de" -> "de"
            else -> raw.replace(Regex("[^a-z0-9]"), "").take(8)
        }
        if (normalized.isNotBlank()) return normalized
        val l = label.lowercase()
        return when {
            "bangla" in l || "bengali" in l || "বাংলা" in label -> "bn"
            "english" in l -> "en"
            "hindi" in l -> "hi"
            else -> "sub"
        }
    }

    private fun exportSubtitlesToPublicFolder(downloadId: String, target: PublicExportTarget) {
        val subsDir = subtitleDirForId(downloadId)
        val manifestFile = File(subsDir, "manifest.json")
        if (!manifestFile.exists()) return
        val arr = runCatching { JSONArray(manifestFile.readText()) }.getOrNull() ?: return
        if (arr.length() == 0) return

        val usedSuffixes = HashSet<String>()
        // Export ALL saved tracks (not just 3) so multi-subtitle series keep every language beside the video.
        for (i in 0 until minOf(arr.length(), MAX_PUBLIC_SUBTITLE_EXPORTS)) {
            val obj = arr.optJSONObject(i) ?: continue
            val fName = obj.optString("fileName").trim()
            if (fName.isBlank()) continue
            val srcFile = File(subsDir, fName)
            if (!srcFile.exists() || srcFile.length() <= 0L) continue
            val srtText = runCatching {
                val decoded = BanglaSubtitleEngine.decodeSubtitleBytes(srcFile.readBytes(), fName)
                convertVttToSrt(decoded)
            }.getOrDefault("")
            if (srtText.isBlank()) continue

            val langSuffix = subtitleLangSuffix(obj.optString("language"), obj.optString("label"))
            val subDisplayName = if (i == 0) {
                "${target.baseName}.srt"
            } else {
                var suffix = langSuffix
                var dup = 2
                while (!usedSuffixes.add(suffix)) {
                    suffix = "$langSuffix$dup"
                    dup++
                }
                "${target.baseName}.$suffix.srt"
            }
            usedSuffixes.add(subDisplayName)

            val srtBytes = srtText.toByteArray(Charsets.UTF_8)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = appContext.contentResolver
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val relPath = "${Environment.DIRECTORY_DOWNLOADS}/CineNova${target.seriesSubFolder}"
                    runCatching {
                        resolver.delete(
                            collection,
                            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                            arrayOf(subDisplayName, "$relPath/")
                        )
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, subDisplayName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                        put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(collection, values) ?: return@runCatching
                    try {
                        resolver.openOutputStream(uri)?.use { out ->
                            out.write(srtBytes)
                            out.flush()
                        }
                        val publish = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                        resolver.update(uri, publish, null, null)
                    } catch (_: Throwable) {
                        runCatching { resolver.delete(uri, null, null) }
                    }
                } else if (target.legacyDir != null && target.legacyDir.exists()) {
                    val destSub = File(target.legacyDir, subDisplayName)
                    destSub.writeBytes(srtBytes)
                    MediaScannerConnection.scanFile(appContext, arrayOf(destSub.absolutePath), arrayOf("application/x-subrip"), null)
                }
            }
        }
    }

    private fun saveFileToGallery(
        downloadId: String,
        sourceFile: File,
        title: String,
        season: Int,
        episode: Int,
        quality: String,
        format: String = "MP4"
    ): Result<GalleryExportResult> {
        val ext = detectVideoExtension(sourceFile.name, format)
        val mimeType = detectVideoMimeType(sourceFile.name, format)
        val isSeriesEp = season > 0 && episode > 0
        val epSuffix = if (isSeriesEp) {
            String.format(java.util.Locale.US, "_S%02dE%02d", season, episode)
        } else {
            ""
        }
        val qSuffix = quality.trim().takeIf { it.isNotBlank() }?.let { "_${it.replace(NON_ALNUM_REGEX, "")}" }.orEmpty()
        val dubTagFromId = downloadId.substringAfter("_dub_", "").trim().take(18)
        val dubSuffix = if (dubTagFromId.isNotBlank() && !title.contains(dubTagFromId.replace('_', ' '), ignoreCase = true)) {
            "_${dubTagFromId.replace(NON_ALNUM_REGEX, "")}"
        } else {
            ""
        }
        val safeBase = title.replace(SAFE_FILENAME_REGEX, "").trim().replace(WHITESPACE_REGEX, "_").take(46).ifBlank { "CineNova_Video" }
        val baseWithoutExt = "${safeBase}${dubSuffix}${epSuffix}${qSuffix}"
        val displayName = "$baseWithoutExt.$ext"
        // Keep series episodes grouped inside their own series folder in Phone Storage / MX Player
        val folderTitle = MovieBoxDirectClient.cleanDubBaseTitle(title)
            .replace(SAFE_FILENAME_REGEX, "")
            .trim()
            .replace(WHITESPACE_REGEX, "_")
            .take(40)
            .ifBlank { safeBase.take(40) }
        val seriesSubFolder = if (isSeriesEp) "/$folderTitle" else ""

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = appContext.contentResolver
                // Use MediaStore.Downloads (Download/CineNova) on Android 10+ so BOTH the video (.mkv/.mp4 Dual Audio)
                // AND its companion .srt subtitle files live in the EXACT same public folder for MX Player / VLC / Gallery!
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/CineNova$seriesSubFolder"

                // Avoid duplicate copies if user re-exports the exact same episode/quality
                runCatching {
                    resolver.delete(
                        collection,
                        "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                        arrayOf(displayName, "$relPath/")
                    )
                }

                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values)
                    ?: throw IllegalStateException("Could not create Download/CineNova entry.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                        out.flush()
                    } ?: throw IllegalStateException("Could not write video to Download/CineNova.")
                    val publish = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(uri, publish, null, null)
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
                val exportTarget = PublicExportTarget(
                    baseName = baseWithoutExt,
                    seriesSubFolder = seriesSubFolder,
                    legacyDir = null
                )
                storePublicExportTarget(downloadId, exportTarget)
                exportSubtitlesToPublicFolder(downloadId, exportTarget)
                GalleryExportResult(
                    uriOrPath = uri.toString(),
                    displayLabel = "Download/CineNova$seriesSubFolder/$displayName"
                )
            } else {
                val hasLegacyWritePerm = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasLegacyWritePerm) {
                    throw IllegalStateException("Gallery export requires Android 10+ or storage permission.")
                }
                val moviesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "CineNova$seriesSubFolder"
                )
                if (!moviesDir.exists() && !moviesDir.mkdirs()) {
                    throw IllegalStateException("Gallery folder unavailable on Android 9 or below.")
                }
                val dest = File(moviesDir, displayName)
                sourceFile.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(appContext, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
                val exportTarget = PublicExportTarget(
                    baseName = baseWithoutExt,
                    seriesSubFolder = seriesSubFolder,
                    legacyDir = moviesDir
                )
                storePublicExportTarget(downloadId, exportTarget)
                exportSubtitlesToPublicFolder(downloadId, exportTarget)
                GalleryExportResult(
                    uriOrPath = dest.absolutePath,
                    displayLabel = "Movies/CineNova$seriesSubFolder/$displayName"
                )
            }
        }
    }

    private fun extractDubKeyFromRecord(record: DownloadedMediaItem): String {
        val fromId = record.id.substringAfter("_dub_", "").trim()
        if (fromId.isNotBlank()) return normalizeDubKey(fromId)
        val bracketMatch = Regex("""\[([^]]+)]""").find(record.title)?.groupValues?.getOrNull(1).orEmpty()
        return normalizeDubKey(bracketMatch)
    }

    private companion object {
        const val TAG = "VideoDownloadMgr"
        const val DOWNLOAD_CHANNEL_ID = "cinenova_downloads"
        const val MAX_CONCURRENT_DOWNLOADS = 3
        const val MIN_FREE_BYTES = 50L * 1024L * 1024L
        const val HLS_PARALLEL_SEGMENTS = 4
        const val PARALLEL_MIN_BYTES = 8L * 1024L * 1024L
        const val PARALLEL_CHUNKS_HAKUNA = 2
        const val PARALLEL_CHUNKS_DEFAULT = 4
        const val MAX_OFFLINE_SUBTITLES = 12
        const val MAX_PUBLIC_SUBTITLE_EXPORTS = 12
        const val MAX_SUBTITLE_BYTES = 8L * 1024L * 1024L
        val CONTENT_RANGE_TOTAL_REGEX = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE)
        val NON_ALNUM_REGEX = Regex("[^A-Za-z0-9]")
        val SAFE_FILENAME_REGEX = Regex("[^A-Za-z0-9._ -]")
        val WHITESPACE_REGEX = Regex("\\s+")
    }
}
