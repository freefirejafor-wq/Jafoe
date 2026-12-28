package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.ContentLanguage
import com.example.data.model.ContentSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.cinePulseDataStore by preferencesDataStore(name = "cinepulse_prefs")

data class UserPreferences(
    val source: ContentSource = ContentSource.ALL,
    val language: ContentLanguage = ContentLanguage.EN,
    val safeMode: Boolean = false,
    val remoteConfigUrl: String = "",
    val hasLocalSourceOverride: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val preferredQuality: String = "Auto",
    val wifiOnlyDownloads: Boolean = false,
    val autoPlayNextEpisode: Boolean = true,
    val subtitleScale: Float = 1.0f,
    val litePerformanceMode: Boolean = false,
    val hideTelegramWelcomePopup: Boolean = false,
    val tvHomePreviewEnabled: Boolean = true,
    val cloudSyncCode: String = "",
    val lastCloudSyncAtMs: Long = 0L
)

data class ResumeAudioHint(
    val detailPath: String = "",
    val audioLabel: String = "",
    val dubSubjectId: String = "",
    val dubDetailPath: String = ""
)

data class EpisodeWatchProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val isWatched: Boolean
        get() = durationMs > 60_000L && positionMs >= (durationMs * 95L) / 100L
}

fun buildEpisodeProgressKey(contentId: String, title: String, season: Int, episode: Int): String {
    val base = sanitizeLocalDocId(contentId, title).lowercase()
    return "${base}|s${season.coerceAtLeast(0)}|e${episode.coerceAtLeast(0)}"
}

class UserPreferencesRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.cinePulseDataStore
    private val resumeHintsPrefs = context.applicationContext.getSharedPreferences(
        "cinepulse_resume_audio_hints",
        Context.MODE_PRIVATE
    )
    private val episodeProgressPrefs = context.applicationContext.getSharedPreferences(
        "cinepulse_episode_progress",
        Context.MODE_PRIVATE
    )

    private object Keys {
        val SOURCE = stringPreferencesKey("content_source")
        val LANGUAGE = stringPreferencesKey("content_language")
        val SAFE_MODE = booleanPreferencesKey("safe_mode")
        val REMOTE_CONFIG_URL = stringPreferencesKey("remote_config_url")
        val HAS_LOCAL_SOURCE_OVERRIDE = booleanPreferencesKey("has_local_source_override")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches_list")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next_episode")
        val SUBTITLE_SCALE = floatPreferencesKey("subtitle_scale")
        val LITE_PERFORMANCE_MODE = booleanPreferencesKey("lite_performance_mode")
        val HIDE_TELEGRAM_WELCOME_POPUP = booleanPreferencesKey("hide_telegram_welcome_popup")
        val TV_HOME_PREVIEW_ENABLED = booleanPreferencesKey("tv_home_preview_enabled")
        val CLOUD_SYNC_CODE = stringPreferencesKey("cloud_sync_code")
        val LAST_CLOUD_SYNC_AT = longPreferencesKey("last_cloud_sync_at")
    }

    val preferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
        val rawRecent = prefs[Keys.RECENT_SEARCHES].orEmpty()
        val parsedRecent = if (rawRecent.isBlank()) {
            emptyList()
        } else {
            rawRecent.split("\u001F").map { it.trim() }.filter { it.isNotBlank() }
        }
        UserPreferences(
            source = ContentSource.fromApi(prefs[Keys.SOURCE]),
            language = ContentLanguage.fromCode(prefs[Keys.LANGUAGE]),
            safeMode = prefs[Keys.SAFE_MODE] ?: false,
            remoteConfigUrl = prefs[Keys.REMOTE_CONFIG_URL].orEmpty(),
            hasLocalSourceOverride = prefs[Keys.HAS_LOCAL_SOURCE_OVERRIDE] ?: false,
            recentSearches = parsedRecent,
            preferredQuality = prefs[Keys.PREFERRED_QUALITY].orEmpty().ifBlank { "Auto" },
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: false,
            autoPlayNextEpisode = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            subtitleScale = (prefs[Keys.SUBTITLE_SCALE] ?: 1.0f).coerceIn(0.50f, 3.00f),
            litePerformanceMode = prefs[Keys.LITE_PERFORMANCE_MODE] ?: false,
            hideTelegramWelcomePopup = prefs[Keys.HIDE_TELEGRAM_WELCOME_POPUP] ?: false,
            tvHomePreviewEnabled = prefs[Keys.TV_HOME_PREVIEW_ENABLED] ?: true,
            cloudSyncCode = prefs[Keys.CLOUD_SYNC_CODE].orEmpty(),
            lastCloudSyncAtMs = prefs[Keys.LAST_CLOUD_SYNC_AT] ?: 0L
        )
    }

    suspend fun setSource(source: ContentSource, markLocalOverride: Boolean = true) {
        dataStore.edit {
            it[Keys.SOURCE] = source.apiValue
            it[Keys.HAS_LOCAL_SOURCE_OVERRIDE] = markLocalOverride
        }
    }

    suspend fun clearLocalSourceOverride() {
        dataStore.edit { it[Keys.HAS_LOCAL_SOURCE_OVERRIDE] = false }
    }

    suspend fun setLanguage(language: ContentLanguage) {
        dataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setSafeMode(enabled: Boolean) {
        dataStore.edit { it[Keys.SAFE_MODE] = enabled }
    }

    suspend fun setPreferredQuality(quality: String) {
        dataStore.edit { it[Keys.PREFERRED_QUALITY] = quality.ifBlank { "Auto" } }
    }

    suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        dataStore.edit { it[Keys.WIFI_ONLY_DOWNLOADS] = enabled }
    }

    suspend fun setAutoPlayNextEpisode(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setSubtitleScale(scale: Float) {
        dataStore.edit { it[Keys.SUBTITLE_SCALE] = scale.coerceIn(0.50f, 3.00f) }
    }

    suspend fun setLitePerformanceMode(enabled: Boolean) {
        dataStore.edit { it[Keys.LITE_PERFORMANCE_MODE] = enabled }
    }

    suspend fun setHideTelegramWelcomePopup(hide: Boolean) {
        dataStore.edit { it[Keys.HIDE_TELEGRAM_WELCOME_POPUP] = hide }
    }

    suspend fun setTvHomePreviewEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.TV_HOME_PREVIEW_ENABLED] = enabled }
    }

    suspend fun setCloudSyncCode(code: String) {
        dataStore.edit { it[Keys.CLOUD_SYNC_CODE] = code.trim().uppercase() }
    }

    suspend fun setLastCloudSyncAtMs(timestampMs: Long) {
        dataStore.edit { it[Keys.LAST_CLOUD_SYNC_AT] = timestampMs }
    }

    suspend fun setRemoteConfigUrl(url: String) {
        dataStore.edit { it[Keys.REMOTE_CONFIG_URL] = url.trim() }
    }

    suspend fun addRecentSearch(query: String) {
        val cleaned = query
            .replace(Regex("^[#*\\s\\d.]+"), "")
            .replace("*", "")
            .trim()
        if (cleaned.isBlank() || cleaned.length > 60) return
        dataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_SEARCHES]
                .orEmpty()
                .split("\u001F")
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.equals(cleaned, ignoreCase = true) }
            val updated = (listOf(cleaned) + current).take(10)
            prefs[Keys.RECENT_SEARCHES] = updated.joinToString("\u001F")
        }
    }

    suspend fun clearRecentSearches() {
        dataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
    }

    fun saveResumeAudioHint(
        contentId: String,
        title: String,
        detailPath: String = "",
        audioLabel: String = "",
        dubSubjectId: String = "",
        dubDetailPath: String = ""
    ) {
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return
        val k = "id_$cleanId"
        val prev = readHintByKey(k)
        val merged = ResumeAudioHint(
            detailPath = detailPath.trim().ifBlank { prev?.detailPath.orEmpty() },
            audioLabel = audioLabel.trim().ifBlank { prev?.audioLabel.orEmpty() },
            dubSubjectId = dubSubjectId.trim().ifBlank { prev?.dubSubjectId.orEmpty() },
            dubDetailPath = dubDetailPath.trim().ifBlank { prev?.dubDetailPath.orEmpty() }
        )
        val packed = listOf(
            merged.detailPath,
            merged.audioLabel,
            merged.dubSubjectId,
            merged.dubDetailPath
        ).joinToString("\u001F")
        resumeHintsPrefs.edit().putString(k, packed).apply()
    }

    fun getResumeAudioHint(contentId: String, title: String): ResumeAudioHint? {
        val cleanId = contentId.trim()
        if (cleanId.isBlank()) return null
        return readHintByKey("id_$cleanId")
    }

    private fun readHintByKey(key: String): ResumeAudioHint? {
        val raw = resumeHintsPrefs.getString(key, null) ?: return null
        val parts = raw.split("\u001F")
        return ResumeAudioHint(
            detailPath = parts.getOrNull(0).orEmpty(),
            audioLabel = parts.getOrNull(1).orEmpty(),
            dubSubjectId = parts.getOrNull(2).orEmpty(),
            dubDetailPath = parts.getOrNull(3).orEmpty()
        )
    }

    fun saveEpisodeProgress(
        contentId: String,
        title: String,
        season: Int,
        episode: Int,
        positionMs: Long,
        durationMs: Long,
        updatedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (durationMs <= 0L) return
        val key = buildEpisodeProgressKey(contentId, title, season, episode)
        episodeProgressPrefs.edit()
            .putString(key, "${positionMs.coerceAtLeast(0L)}|${durationMs}|$updatedAtMillis")
            .apply()
    }

    fun mergeSyncedEpisodeProgress(remote: Map<String, EpisodeWatchProgress>): Map<String, EpisodeWatchProgress> {
        val current = getAllEpisodeProgress().toMutableMap()
        val editor = episodeProgressPrefs.edit()
        var changed = false
        remote.forEach { (key, incoming) ->
            if (incoming.durationMs <= 0L) return@forEach
            val existing = current[key]
            if (existing == null || incoming.updatedAtMillis > existing.updatedAtMillis) {
                current[key] = incoming
                editor.putString(key, "${incoming.positionMs.coerceAtLeast(0L)}|${incoming.durationMs}|${incoming.updatedAtMillis}")
                changed = true
            }
        }
        if (changed) editor.apply()
        return current
    }

    fun getAllEpisodeProgress(): Map<String, EpisodeWatchProgress> {
        val out = LinkedHashMap<String, EpisodeWatchProgress>()
        episodeProgressPrefs.all.forEach { (k, v) ->
            val raw = v as? String ?: return@forEach
            val parts = raw.split("|")
            val pos = parts.getOrNull(0)?.toLongOrNull() ?: return@forEach
            val dur = parts.getOrNull(1)?.toLongOrNull() ?: return@forEach
            val ts = parts.getOrNull(2)?.toLongOrNull() ?: 0L
            if (dur > 0L) {
                out[k] = EpisodeWatchProgress(pos, dur, ts)
            }
        }
        return out
    }

    fun loadCachedHomeFeed(source: ContentSource): com.example.data.model.HomeFeed? =
        HomeFeedDiskCache.load(appContext, source)

    fun saveCachedHomeFeed(source: ContentSource, feed: com.example.data.model.HomeFeed) {
        HomeFeedDiskCache.save(appContext, source, feed)
    }
}
