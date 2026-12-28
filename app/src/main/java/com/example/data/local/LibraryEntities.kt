package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import java.io.File
import java.security.MessageDigest
import java.util.Locale

@Entity(tableName = "watchlist")
data class WatchlistItem(
    @PrimaryKey val id: String,
    val contentId: String,
    val title: String,
    val posterUrl: String = "",
    val mediaType: String = MediaCategoryType.MOVIE.wireValue,
    val source: String = "moviebox",
    val year: String = "",
    val rating: String = "",
    val languageBadge: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun toMediaItem(): MediaItem = MediaItem(
        id = contentId.ifBlank { id },
        title = title,
        posterUrl = posterUrl,
        mediaType = MediaCategoryType.entries.firstOrNull { it.wireValue == mediaType }
            ?: MediaCategoryType.MOVIE,
        source = source,
        year = year,
        rating = rating,
        languageBadge = languageBadge
    )
}

@Entity(tableName = "watch_history")
data class WatchHistoryItem(
    @PrimaryKey val id: String,
    val contentId: String,
    val title: String,
    val posterUrl: String = "",
    val mediaType: String = MediaCategoryType.MOVIE.wireValue,
    val source: String = "moviebox",
    val season: Int = 1,
    val episode: Int = 1,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun toMediaItem(): MediaItem = MediaItem(
        id = contentId.ifBlank { id },
        title = title,
        posterUrl = posterUrl,
        mediaType = MediaCategoryType.entries.firstOrNull { it.wireValue == mediaType }
            ?: MediaCategoryType.MOVIE,
        source = source
    )
}

@Entity(tableName = "upcoming_reminders")
data class UpcomingReminder(
    @PrimaryKey val id: String,
    val contentId: String,
    val title: String,
    val posterUrl: String = "",
    val releaseDate: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

object DownloadStatus {
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
}

@Entity(tableName = "downloads")
data class DownloadedMediaItem(
    @PrimaryKey val id: String,
    val contentId: String,
    val title: String,
    val posterUrl: String = "",
    val mediaType: String = MediaCategoryType.MOVIE.wireValue,
    val source: String = "moviebox",
    val season: Int = 0,
    val episode: Int = 0,
    val quality: String = "720p",
    val format: String = "MP4",
    val streamUrl: String = "",
    val refererHeader: String = "",
    val localFilePath: String = "",
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val status: String = DownloadStatus.QUEUED,
    val errorMessage: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val isCompleted: Boolean
        get() = status == DownloadStatus.COMPLETED && localFilePath.isNotBlank() && (
            localFilePath.startsWith("content://", ignoreCase = true) || File(localFilePath).exists()
        )

    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING

    val progressFraction: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val episodeLabel: String
        get() = if (season > 0 && episode > 0) {
            "S${season.toString().padStart(2, '0')} E${episode.toString().padStart(2, '0')}"
        } else {
            "Full Movie"
        }

    val sizeSummary: String
        get() = when {
            status == DownloadStatus.COMPLETED -> {
                // Use persisted Room byte counts instead of synchronous File.length() on the Main thread during Compose render
                val bytes = totalBytes.coerceAtLeast(downloadedBytes)
                formatBytesDisplay(bytes)
            }
            totalBytes > 0L -> formatBytesProgress(downloadedBytes, totalBytes)
            downloadedBytes > 0L -> formatBytesDisplay(downloadedBytes)
            else -> "Preparing…"
        }

    fun toMediaItem(): MediaItem = MediaItem(
        id = contentId.ifBlank { id },
        title = title,
        posterUrl = posterUrl,
        backdropUrl = posterUrl,
        mediaType = MediaCategoryType.entries.firstOrNull { it.wireValue == mediaType }
            ?: MediaCategoryType.MOVIE,
        source = source,
        qualityBadge = quality
    )
}

/**
 * Produces a deterministic, safe local Room primary key for a media item.
 */
fun sanitizeLocalDocId(rawId: String, fallbackTitle: String = ""): String {
    val base = rawId.ifBlank { fallbackTitle }.trim()
    val cleaned = base.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        .replace(Regex("_+"), "_")
        .trim('_')
        .take(96)
    if (cleaned.isNotBlank()) return cleaned
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(base.ifBlank { "item" }.toByteArray())
        .joinToString("") { "%02x".format(it) }
    return "cp_${digest.take(24)}"
}

/**
 * Deterministic download ID for a movie or a specific series episode.
 * When [dubLabel] is provided (e.g. multi-dub downloads like Hindi + English),
 * includes a clean normalized dub suffix so multiple dubs coexist without overwriting each other.
 */
fun buildDownloadId(
    contentId: String,
    title: String,
    isMovie: Boolean,
    season: Int,
    episode: Int,
    dubLabel: String = ""
): String {
    val base = sanitizeLocalDocId(contentId, title).take(56)
    val dubSuffix = normalizeDubKey(dubLabel).takeIf { it.isNotBlank() }?.let { "_dub_$it" }.orEmpty()
    return if (isMovie) {
        "${base}_movie$dubSuffix"
    } else {
        "${base}_s${season.coerceAtLeast(1)}_e${episode.coerceAtLeast(1)}$dubSuffix"
    }
}

fun normalizeDubKey(raw: String): String {
    val cleaned = raw.trim().lowercase(Locale.US)
        .replace(Regex("""\b(dub|dubbed|audio|version|track)\b"""), "")
        .replace(Regex("""[^a-z0-9]+"""), "_")
        .trim('_')
        .take(20)
    return cleaned
}

fun formatBytesDisplay(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
}

/**
 * Formats an active download as "downloaded / total" with a single unit suffix
 * (e.g. "124.5 / 512.0 MB" instead of "124.5 MB / 512.0 MB") so the label never
 * reads as a duplicated "MB".
 */
fun formatBytesProgress(downloadedBytes: Long, totalBytes: Long): String {
    val total = totalBytes.coerceAtLeast(0L)
    val downloaded = downloadedBytes.coerceAtLeast(0L)
    val totalText = formatBytesDisplay(total)
    val unit = totalText.substringAfterLast(' ', "")
    val downDisplay = formatBytesDisplay(downloaded)
    val downUnit = downDisplay.substringAfterLast(' ', "")
    return if (unit.isNotBlank() && downUnit == unit) {
        "${downDisplay.removeSuffix(" $unit")} / $totalText"
    } else {
        "$downDisplay / $totalText"
    }
}
