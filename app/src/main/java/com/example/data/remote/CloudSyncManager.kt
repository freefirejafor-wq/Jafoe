package com.example.data.remote

import android.util.Log
import com.example.data.local.EpisodeWatchProgress
import com.example.data.local.WatchHistoryItem
import com.example.data.local.WatchlistItem
import com.example.data.local.sanitizeLocalDocId
import com.example.data.model.MediaCategoryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class CloudSyncPayload(
    val code: String,
    val updatedAtMs: Long,
    val history: List<WatchHistoryItem>,
    val watchlist: List<WatchlistItem>,
    val episodeProgress: Map<String, EpisodeWatchProgress>
)

/**
 * Zero-login Cross-Device Cloud Sync client backed by Cloudflare Edge KV
 * (`https://cinenova-app.pages.dev/api/sync/{create,push,pull}`).
 *
 * Syncs exact watch timestamps (e.g. pause on Laptop at 50:47 -> resume on Mobile/TV at 50:47),
 * per-episode progress, and My List across Android Mobile, Android TV, Windows PC & macOS.
 */
object CloudSyncManager {
    private const val TAG = "CloudSyncManager"
    const val SYNC_API_BASE = "https://cinenova-app.pages.dev/api/sync"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
            .dns(CineNovaNetworkEngine.dohDns)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    fun normalizeCode(raw: String): String {
        val cleaned = raw.uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")
        val body = if (cleaned.startsWith("CN") && cleaned.length >= 8) cleaned.substring(2) else cleaned
        if (body.length < 6) return raw.trim().uppercase(Locale.US)
        val six = body.take(6)
        return "CN-${six.substring(0, 4)}-${six.substring(4, 6)}"
    }

    fun isValidCodeFormat(raw: String): Boolean {
        return Regex("^CN-[A-Z0-9]{4}-[A-Z0-9]{2}$").matches(normalizeCode(raw))
    }

    suspend fun createSyncCode(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$SYNC_API_BASE/create")
                .post("{}".toRequestBody(JSON_MEDIA))
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw IllegalStateException("Sync server returned HTTP ${res.code}")
                }
                val obj = JSONObject(raw)
                val code = obj.optString("code").trim()
                if (code.isBlank()) throw IllegalStateException("Empty sync code returned")
                normalizeCode(code)
            }
        }.onFailure { Log.w(TAG, "createSyncCode failed: ${it.message}") }
    }

    suspend fun pushSync(
        code: String,
        history: List<WatchHistoryItem>,
        watchlist: List<WatchlistItem>,
        episodeProgress: Map<String, EpisodeWatchProgress>
    ): Result<Long> = withContext(Dispatchers.IO) {
        val cleanCode = normalizeCode(code)
        if (!isValidCodeFormat(cleanCode)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid sync code"))
        }
        runCatching {
            val historyArr = JSONArray()
            history.sortedByDescending { it.updatedAtMillis }.take(45).forEach { h ->
                historyArr.put(
                    JSONObject().apply {
                        put("id", h.contentId.ifBlank { h.id })
                        put("docId", h.id)
                        put("title", h.title)
                        put("poster", h.posterUrl)
                        put("mediaType", h.mediaType)
                        put("source", h.source.ifBlank { "moviebox" })
                        put("season", h.season)
                        put("episode", h.episode)
                        put("posMs", h.positionMs.coerceAtLeast(0L))
                        put("durMs", h.durationMs.coerceAtLeast(0L))
                        put("updatedAt", h.updatedAtMillis)
                    }
                )
            }

            val watchlistArr = JSONArray()
            watchlist.sortedByDescending { it.updatedAtMillis }.take(60).forEach { w ->
                watchlistArr.put(
                    JSONObject().apply {
                        put("id", w.contentId.ifBlank { w.id })
                        put("docId", w.id)
                        put("title", w.title)
                        put("poster", w.posterUrl)
                        put("mediaType", w.mediaType)
                        put("source", w.source.ifBlank { "moviebox" })
                        put("year", w.year)
                        put("rating", w.rating)
                        put("lang", w.languageBadge)
                        put("updatedAt", w.updatedAtMillis)
                    }
                )
            }

            val epObj = JSONObject()
            episodeProgress.entries
                .sortedByDescending { it.value.updatedAtMillis }
                .take(120)
                .forEach { (k, v) ->
                    epObj.put(
                        k,
                        JSONObject().apply {
                            put("posMs", v.positionMs.coerceAtLeast(0L))
                            put("durMs", v.durationMs.coerceAtLeast(0L))
                            put("updatedAt", v.updatedAtMillis)
                        }
                    )
                }

            val nowMs = System.currentTimeMillis()
            val body = JSONObject().apply {
                put("code", cleanCode)
                put("history", historyArr)
                put("watchlist", watchlistArr)
                put("episodes", epObj)
                put("updatedAt", nowMs)
            }.toString()

            val req = Request.Builder()
                .url("$SYNC_API_BASE/push")
                .post(body.toRequestBody(JSON_MEDIA))
                .header("Accept", "application/json")
                .header("X-Sync-Code", cleanCode)
                .build()
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw IllegalStateException("Push failed (HTTP ${res.code})")
                }
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                sanitizeTimestamp(obj?.optLong("updatedAt", nowMs) ?: nowMs, fallback = nowMs)
            }
        }.onFailure { Log.w(TAG, "pushSync failed: ${it.message}") }
    }

    suspend fun pullSync(code: String): Result<CloudSyncPayload> = withContext(Dispatchers.IO) {
        val cleanCode = normalizeCode(code)
        if (!isValidCodeFormat(cleanCode)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid sync code format (example: CN-A7K9-M2)"))
        }
        runCatching {
            val req = Request.Builder()
                .url("$SYNC_API_BASE/pull?code=$cleanCode")
                .get()
                .header("Accept", "application/json")
                .header("X-Sync-Code", cleanCode)
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (res.code == 404) {
                    throw IllegalStateException("Sync code not found. Double-check the code or create a new one.")
                }
                if (!res.isSuccessful) {
                    throw IllegalStateException("Pull failed (HTTP ${res.code})")
                }
                if (raw.isBlank()) {
                    throw IllegalStateException("Sync server returned an empty payload")
                }
                val nowMs = System.currentTimeMillis()
                val obj = JSONObject(raw)
                val updatedAt = sanitizeTimestamp(obj.optLong("updatedAt", nowMs), fallback = nowMs)

                val historyList = mutableListOf<WatchHistoryItem>()
                val hArr = obj.optJSONArray("history")
                if (hArr != null) {
                    for (i in 0 until hArr.length()) {
                        val o = hArr.optJSONObject(i) ?: continue
                        val cid = o.optString("id").trim()
                        val title = o.optString("title").trim()
                        if (cid.isBlank() && title.isBlank()) continue
                        val docId = o.optString("docId").trim()
                            .ifBlank { sanitizeLocalDocId(cid, title) }
                        val posMs = o.optLong("posMs", o.optLong("positionMs", 0L)).coerceAtLeast(0L)
                        val durMs = o.optLong("durMs", o.optLong("durationMs", 0L)).coerceAtLeast(0L)
                        val ts = sanitizeTimestamp(o.optLong("updatedAt", updatedAt), fallback = updatedAt)
                        historyList.add(
                            WatchHistoryItem(
                                id = docId,
                                contentId = cid.ifBlank { docId }.take(128),
                                title = title.ifBlank { "Untitled" }.take(200),
                                posterUrl = o.optString("poster", o.optString("posterUrl", "")).take(1024),
                                mediaType = o.optString("mediaType", MediaCategoryType.MOVIE.wireValue).ifBlank { MediaCategoryType.MOVIE.wireValue },
                                source = o.optString("source", "moviebox").ifBlank { "moviebox" }.take(32),
                                season = o.optInt("season", 1).coerceIn(1, 999),
                                episode = o.optInt("episode", 1).coerceIn(1, 9999),
                                positionMs = posMs,
                                durationMs = durMs,
                                updatedAtMillis = ts
                            )
                        )
                    }
                }

                val watchlistList = mutableListOf<WatchlistItem>()
                val wArr = obj.optJSONArray("watchlist")
                if (wArr != null) {
                    for (i in 0 until wArr.length()) {
                        val o = wArr.optJSONObject(i) ?: continue
                        val cid = o.optString("id").trim()
                        val title = o.optString("title").trim()
                        if (cid.isBlank() && title.isBlank()) continue
                        val docId = o.optString("docId").trim()
                            .ifBlank { sanitizeLocalDocId(cid, title) }
                        watchlistList.add(
                            WatchlistItem(
                                id = docId,
                                contentId = cid.ifBlank { docId }.take(128),
                                title = title.ifBlank { "Untitled" }.take(200),
                                posterUrl = o.optString("poster", o.optString("posterUrl", "")).take(1024),
                                mediaType = o.optString("mediaType", MediaCategoryType.MOVIE.wireValue).ifBlank { MediaCategoryType.MOVIE.wireValue },
                                source = o.optString("source", "moviebox").ifBlank { "moviebox" }.take(32),
                                year = o.optString("year", "").take(16),
                                rating = o.optString("rating", "").take(16),
                                languageBadge = o.optString("lang", o.optString("languageBadge", "")).take(48),
                                updatedAtMillis = sanitizeTimestamp(o.optLong("updatedAt", updatedAt), fallback = updatedAt)
                            )
                        )
                    }
                }

                val epMap = LinkedHashMap<String, EpisodeWatchProgress>()
                val epObj = obj.optJSONObject("episodes")
                if (epObj != null) {
                    val keys = epObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = epObj.optJSONObject(k) ?: continue
                        val posMs = v.optLong("posMs", 0L).coerceAtLeast(0L)
                        val durMs = v.optLong("durMs", 0L).coerceAtLeast(0L)
                        val ts = sanitizeTimestamp(v.optLong("updatedAt", updatedAt), fallback = updatedAt)
                        if (durMs > 0L) {
                            epMap[k] = EpisodeWatchProgress(posMs, durMs, ts)
                        }
                    }
                }

                CloudSyncPayload(
                    code = cleanCode,
                    updatedAtMs = updatedAt,
                    history = historyList,
                    watchlist = watchlistList,
                    episodeProgress = epMap
                )
            }
        }.onFailure { Log.w(TAG, "pullSync failed: ${it.message}") }
    }

    private fun sanitizeTimestamp(ts: Long, fallback: Long): Long {
        val maxReasonable = System.currentTimeMillis() + 86_400_000L
        return if (ts in 1_000_000_000_000L..maxReasonable) ts else fallback
    }
}
