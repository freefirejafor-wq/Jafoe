package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.data.model.ApiStatusInfo
import com.example.data.model.CaptionTrack
import com.example.data.model.CategoryChip
import com.example.data.model.CommentItem
import com.example.data.model.ContentLanguage
import com.example.data.model.ContentSource
import com.example.data.model.FilterOptions
import com.example.data.model.HomeFeed
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.CastMember
import com.example.data.model.ReelItem
import com.example.data.model.SportsMatch
import com.example.data.model.StaffDetail
import com.example.data.model.AdultContentFilter
import com.example.data.model.CategoryPurityFilter
import com.example.data.model.MainstreamRegionFilter
import com.example.data.model.StreamOption
import com.example.data.model.deduplicateByCanonicalTitle
import com.example.data.model.extractReleaseYear
import com.example.data.model.isUnreleasedOrUpcoming
import com.example.data.model.releaseDateSortKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class CinePulseApiException(
    message: String,
    val isAuthMissing: Boolean = false,
    val httpCode: Int = 0
) : IOException(message)

private data class TimedCacheEntry<T>(
    val value: T,
    val expiresAtMs: Long
)

/**
 * Cinedor Hybrid Turbo Engine:
 * - Parallel async fetching across CinePulse Unified Edge Worker + Direct MovieBox 4-Host Failover
 * - 3-minute in-memory TTL cache for instant tab switches and revisits
 * - Warm HTTP/2 connection pooling for minimal latency
 */
class CinePulseApiClient(
    private val defaultApiKey: String = BuildConfig.CINEPULSE_API_KEY,
    private val movieBoxDirect: MovieBoxDirectClient = MovieBoxDirectClient(),
    private val movieLinkBdDirect: MovieLinkBdDirectClient = MovieLinkBdDirectClient(),
    private val cacheDir: File? = null,
    private val youTubeFeed: YouTubeFeedClient = YouTubeFeedClient(),
    private val hdHub4uDirect: HdHub4uDirectClient = HdHub4uDirectClient()
) {
    companion object {
        private const val TAG = "CinedorHybrid"
        const val BASE_URL = "https://inepulse-edge.siamvai9474737.workers.dev"
        // 100% Direct-Source Mode: CinePulse Worker API is disabled; app streams directly from MovieBox, MovieLinkBD, HDHub4u 4K & YouTube.
        private const val WORKER_API_ENABLED = false
        private const val PLACEHOLDER_KEY = "YOUR_CINEPULSE_API_KEY"
        private const val CACHE_TTL_MS = 180_000L
        private const val DISK_HOME_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

        @Volatile
        var currentActiveApiKey: String = sanitizeKey(BuildConfig.CINEPULSE_API_KEY)
            private set

        private fun sanitizeKey(raw: String): String {
            val k = raw.trim()
            return if (
                k.isNotBlank() &&
                k != PLACEHOLDER_KEY &&
                !k.contains("paste_full_key", ignoreCase = true) &&
                !k.contains("...")
            ) {
                k
            } else {
                ""
            }
        }
    }

    @Volatile
    private var runtimeApiKey: String = ""

    private val activeApiKey: String
        get() = runtimeApiKey.ifBlank { defaultApiKey }

    init {
        currentActiveApiKey = sanitizeKey(activeApiKey)
    }

    val isApiKeyConfigured: Boolean
        get() = WORKER_API_ENABLED && sanitizeKey(activeApiKey).isNotBlank()

    fun updateRuntimeApiKey(newKey: String) {
        val cleaned = newKey.trim()
        if (cleaned != runtimeApiKey) {
            runtimeApiKey = cleaned
            currentActiveApiKey = sanitizeKey(activeApiKey)
            homeCache.clear()
            detailCache.clear()
            streamCache.clear()
            searchCache.clear()
        }
    }

    val subtitleCacheDir: File?
        get() = cacheDir

    fun rotateDirectHost() {
        movieBoxDirect.rotatePreferredHost()
    }

    private val homeCache = ConcurrentHashMap<String, TimedCacheEntry<HomeFeed>>()
    private val detailCache = ConcurrentHashMap<String, TimedCacheEntry<MediaDetail>>()
    private val streamCache = ConcurrentHashMap<String, TimedCacheEntry<Pair<List<StreamOption>, List<CaptionTrack>>>>()
    private val searchCache = ConcurrentHashMap<String, TimedCacheEntry<List<MediaItem>>>()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
        .dns(CineNovaNetworkEngine.dohDns)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("x-api-key", activeApiKey)
                .header("Accept", "application/json")
                .build()
            chain.proceed(request)
        }
        .build()

    private fun <T> ConcurrentHashMap<String, TimedCacheEntry<T>>.getFresh(key: String): T? {
        val entry = this[key] ?: return null
        return if (System.currentTimeMillis() < entry.expiresAtMs) entry.value else {
            remove(key)
            null
        }
    }

    private fun extractServerErrorMessage(body: String): String {
        val obj = runCatching { JSONObject(body) }.getOrNull() ?: return ""
        return listOf("error", "message", "msg", "detail")
            .firstNotNullOfOrNull { key ->
                obj.optString(key).takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            }
            .orEmpty()
    }

    private suspend fun getJson(path: String, queryParams: Map<String, String> = emptyMap()): Pair<String, Long> =
        withContext(Dispatchers.IO) {
            if (!isApiKeyConfigured) {
                throw CinePulseApiException(
                    message = "Unable to connect right now. Check your internet connection and tap Retry.",
                    isAuthMissing = true,
                    httpCode = 401
                )
            }

            val urlBuilder = (BASE_URL + path).toHttpUrl().newBuilder()
            queryParams.forEach { (k, v) ->
                if (v.isNotBlank()) urlBuilder.addQueryParameter(k, v)
            }
            val request = Request.Builder().url(urlBuilder.build()).get().build()
            val start = System.currentTimeMillis()
            httpClient.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val authError = response.code == 401 || response.code == 403
                    val serverDetail = extractServerErrorMessage(body)
                    throw CinePulseApiException(
                        message = when {
                            authError -> "Server connection unavailable (HTTP ${response.code}). Please tap Retry."
                            serverDetail.isNotBlank() -> "$serverDetail (HTTP ${response.code})"
                            else -> "CineNova API returned HTTP ${response.code}"
                        },
                        isAuthMissing = authError,
                        httpCode = response.code
                    )
                }
                body to latency
            }
        }

    private fun interleaveDualSite(
        movieBoxItems: List<MediaItem>,
        movieLinkBdItems: List<MediaItem>
    ): List<MediaItem> {
        val mbClean = movieBoxItems
            .filterNot { it.source.equals("movielinkbd", ignoreCase = true) }
            .deduplicateByCanonicalTitle()
        val mlbdClean = movieLinkBdItems
            .map { if (it.source.equals("movielinkbd", ignoreCase = true)) it else it.copy(source = "movielinkbd") }
            .deduplicateByCanonicalTitle()
        return buildList {
            val maxLen = maxOf(mbClean.size, mlbdClean.size)
            for (i in 0 until maxLen) {
                if (i < mbClean.size) add(mbClean[i])
                if (i < mlbdClean.size) add(mlbdClean[i])
            }
        }.deduplicateByCanonicalTitle()
    }

    private fun interleaveMultiSite(vararg buckets: List<MediaItem>): List<MediaItem> {
        val cleaned = buckets.map { it.deduplicateByCanonicalTitle() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.size == 1) return cleaned[0]
        val maxLen = cleaned.maxOf { it.size }
        return buildList {
            for (i in 0 until maxLen) {
                for (b in cleaned) {
                    if (i < b.size) add(b[i])
                }
            }
        }.deduplicateByCanonicalTitle()
    }

    private fun normalizeMlbdSections(mlbdFeed: HomeFeed?): List<com.example.data.model.HomeSection> =
        mlbdFeed?.sections.orEmpty().map { sec ->
            sec.copy(
                id = if (sec.id.startsWith("movielinkbd:")) sec.id else "movielinkbd:${sec.id}",
                items = sec.items.map { it.copy(source = "movielinkbd") }
            )
        }

    private fun interleaveHomeSections(
        rawSections: List<com.example.data.model.HomeSection>,
        hasTrending: Boolean
    ): List<com.example.data.model.HomeSection> {
        val deduped = rawSections
            .map { sec ->
                sec.copy(items = sec.items.deduplicateByCanonicalTitle())
            }
            .filter { sec -> sec.items.size >= 3 }
            .distinctBy { sec -> sec.title.lowercase().trim() }
        // Keep exact MovieBox Home operatingList order FIRST, then MovieLinkBD & HDHub4u sections cleanly after.
        val mbSecs = deduped.filter {
            val s = it.items.firstOrNull()?.source.orEmpty()
            !s.equals("movielinkbd", ignoreCase = true) && !s.equals("hdhub4u", ignoreCase = true)
        }
        val otherSecs = deduped.filterNot {
            val s = it.items.firstOrNull()?.source.orEmpty()
            !s.equals("movielinkbd", ignoreCase = true) && !s.equals("hdhub4u", ignoreCase = true)
        }
        return mbSecs + otherSecs
    }

    suspend fun getHome(
        source: ContentSource,
        language: ContentLanguage,
        safeMode: Boolean,
        forceRefresh: Boolean = false
    ): HomeFeed = withContext(Dispatchers.Default) {
        supervisorScope {
        // 18+ stays strictly inside the dedicated 18+ tab — Home feed ALWAYS enforces safeMode=true
        val homeSafeMode = true
        val cacheKey = "${source.apiValue}:${language.code}:$homeSafeMode"
        if (!forceRefresh) {
            homeCache.getFresh(cacheKey)?.let { return@supervisorScope it }
        }

        val feed: HomeFeed = if (source == ContentSource.MOVIEBOX) {
            movieBoxDirect.getHome(language.code, homeSafeMode)
        } else if (source == ContentSource.HDHUB4U) {
            hdHub4uDirect.getHome(homeSafeMode)
        } else {
            val workerDefaultSource = if (source == ContentSource.MOVIELINKBD) "movielinkbd" else "moviebox"
            // Query Direct MovieBox + Direct MovieLinkBD + Direct HDHub4u 4K in parallel!
            val workerDeferred = async {
                if (!isApiKeyConfigured) return@async null
                runCatching {
                    val (homeBody, _) = getJson(
                        "/api/v1/home",
                        mapOf("source" to source.apiValue, "lang" to language.code)
                    )
                    CinePulseJsonParser.parseHomeFeed(homeBody, homeSafeMode, workerDefaultSource)
                }.onFailure { err ->
                    Log.w(TAG, "Worker getHome(${source.apiValue}) failed (${err.message}); using direct")
                }.getOrNull()
            }
            val directMlbdDeferred = async {
                runCatching {
                    movieLinkBdDirect.getHome(homeSafeMode)
                }.onFailure { err ->
                    Log.w(TAG, "Direct MovieLinkBD getHome failed: ${err.message}")
                }.getOrNull()
            }
            val directHdHubDeferred = async {
                if (source == ContentSource.MOVIELINKBD) null
                else runCatching {
                    hdHub4uDirect.getHome(homeSafeMode)
                }.onFailure { err ->
                    Log.w(TAG, "Direct HDHub4u getHome failed: ${err.message}")
                }.getOrNull()
            }
            val workerMlbdDeferred = async {
                if (isApiKeyConfigured && source == ContentSource.ALL) {
                    runCatching {
                        val (mlbdBody, _) = getJson(
                            "/api/v1/home",
                            mapOf("source" to "movielinkbd", "lang" to language.code)
                        )
                        CinePulseJsonParser.parseHomeFeed(mlbdBody, homeSafeMode, "movielinkbd")
                    }.onFailure { err ->
                        Log.w(TAG, "Worker getHome(movielinkbd) failed: ${err.message}")
                    }.getOrNull()
                } else {
                    null
                }
            }
            val directDeferred = async {
                if (source == ContentSource.MOVIELINKBD) {
                    null
                } else {
                    runCatching {
                        movieBoxDirect.getHome(language.code, homeSafeMode)
                    }.onFailure { err ->
                        Log.w(TAG, "Direct MovieBox getHome failed: ${err.message}")
                    }.getOrNull()
                }
            }
            val upcomingDeferred = async { runCatching { getUpcoming(source, homeSafeMode, language.code) }.getOrDefault(emptyList()) }
            val trendingDeferred = async { runCatching { getTrending(source, homeSafeMode, language.code) }.getOrDefault(emptyList()) }

            // Wait for fast MovieBox Direct first, then keep cold wait ultra-snappy
            val directFeed = withTimeoutOrNull(2600L) { directDeferred.await() }
            val hasFastPrimary = directFeed != null && (directFeed.sections.isNotEmpty() || directFeed.banners.isNotEmpty())
            val sharedGraceMs = if (hasFastPrimary) 550L else 3800L
            val mergeDeadlineAt = System.currentTimeMillis() + sharedGraceMs
            fun remainingMs(minMs: Long = 100L): Long =
                (mergeDeadlineAt - System.currentTimeMillis()).coerceAtLeast(minMs)

            val workerFeed = withTimeoutOrNull(remainingMs(if (hasFastPrimary) 180L else 2400L)) { workerDeferred.await() }
            val directMlbdFeed = withTimeoutOrNull(remainingMs(if (source == ContentSource.MOVIELINKBD) 4500L else 420L)) {
                directMlbdDeferred.await()
            }
            val directHdHubFeed = withTimeoutOrNull(remainingMs(450L)) { directHdHubDeferred.await() }
            val workerMlbdFeed = if (directMlbdFeed != null && (directMlbdFeed.sections.isNotEmpty() || directMlbdFeed.banners.isNotEmpty())) {
                null
            } else {
                withTimeoutOrNull(remainingMs(180L)) { workerMlbdDeferred.await() }
            }

            val mlbdFeed = when {
                directMlbdFeed != null && (directMlbdFeed.sections.isNotEmpty() || directMlbdFeed.banners.isNotEmpty()) -> directMlbdFeed
                workerMlbdFeed != null && (workerMlbdFeed.sections.isNotEmpty() || workerMlbdFeed.banners.isNotEmpty()) -> workerMlbdFeed
                else -> null
            }

            val primary = when {
                source == ContentSource.MOVIELINKBD && mlbdFeed != null -> mlbdFeed
                workerFeed != null && (workerFeed.sections.isNotEmpty() || workerFeed.banners.isNotEmpty()) -> workerFeed
                directFeed != null && (directFeed.sections.isNotEmpty() || directFeed.banners.isNotEmpty()) -> directFeed
                mlbdFeed != null && (mlbdFeed.sections.isNotEmpty() || mlbdFeed.banners.isNotEmpty()) -> mlbdFeed
                directHdHubFeed != null && (directHdHubFeed.sections.isNotEmpty() || directHdHubFeed.banners.isNotEmpty()) -> directHdHubFeed
                else -> null
            }

            if (primary != null) {
                val mergeBothSites = source == ContentSource.ALL
                val mlbdBanners = mlbdFeed?.banners.orEmpty().map { it.copy(source = "movielinkbd") }
                val mlbdSections = normalizeMlbdSections(mlbdFeed)
                val hdHubBanners = directHdHubFeed?.banners.orEmpty()
                val hdHubSections = directHdHubFeed?.sections.orEmpty()

                val mergedBanners = if (mergeBothSites) {
                    val directMbBanners = directFeed?.banners.orEmpty()
                        .filterNot { it.source.equals("movielinkbd", ignoreCase = true) || it.source.equals("hdhub4u", ignoreCase = true) }
                    val primaryMbBanners = primary.banners
                        .filterNot { it.source.equals("movielinkbd", ignoreCase = true) || it.source.equals("hdhub4u", ignoreCase = true) }
                    val primaryMlbdBanners = primary.banners.filter { it.source.equals("movielinkbd", ignoreCase = true) }
                    // Preserve exact MovieBox BD Banner order first, then fill any remaining slots from MovieLinkBD/HDHub4u
                    val orderedMb = (directMbBanners + primaryMbBanners).deduplicateByCanonicalTitle()
                    if (orderedMb.size >= 6) {
                        orderedMb.take(12)
                    } else {
                        (orderedMb + primaryMlbdBanners + mlbdBanners + hdHubBanners)
                            .deduplicateByCanonicalTitle()
                            .take(12)
                    }
                } else {
                    primary.banners.distinctBy { "${it.source.lowercase()}:${it.id}" }.take(12)
                }

                val mergedTrending = if (mergeBothSites) {
                    val fetchedTrending = withTimeoutOrNull(remainingMs(450L)) { trendingDeferred.await() }.orEmpty()
                    val combinedRaw = (fetchedTrending + primary.trendingItems + directFeed?.trendingItems.orEmpty() +
                        mlbdFeed?.trendingItems.orEmpty() + directHdHubFeed?.trendingItems.orEmpty())
                        .ifEmpty { runCatching { getRanking(ContentSource.MOVIEBOX, safeMode, language.code) }.getOrDefault(emptyList()) }
                    interleaveMultiSite(
                        combinedRaw.filter { it.source.equals("moviebox", ignoreCase = true) },
                        combinedRaw.filter { it.source.equals("movielinkbd", ignoreCase = true) },
                        combinedRaw.filter { it.source.equals("hdhub4u", ignoreCase = true) }
                    )
                } else {
                    primary.trendingItems.ifEmpty { withTimeoutOrNull(remainingMs(450L)) { trendingDeferred.await() }.orEmpty() }
                }

                val cleanedSections = if (mergeBothSites) {
                    // Prefer live direct MovieBox section order first so Home matches MovieBox Home exactly
                    val orderedMbSource = directFeed?.sections.orEmpty() + primary.sections
                    interleaveHomeSections(
                        rawSections = orderedMbSource + mlbdSections + hdHubSections,
                        hasTrending = mergedTrending.isNotEmpty()
                    )
                } else {
                    primary.sections
                        .map { sec -> sec.copy(items = sec.items.distinctBy { it.title.lowercase().trim() }) }
                        .filter { it.items.size >= 3 }
                }

                val mergedUpcoming = if (mergeBothSites) {
                    val fetchedUpcoming = withTimeoutOrNull(remainingMs(120L)) { upcomingDeferred.await() }.orEmpty()
                    val combinedUpcoming = primary.upcomingItems +
                        directFeed?.upcomingItems.orEmpty() +
                        mlbdFeed?.upcomingItems.orEmpty() +
                        fetchedUpcoming
                    interleaveDualSite(
                        combinedUpcoming.filterNot { it.source.equals("movielinkbd", ignoreCase = true) },
                        combinedUpcoming.filter { it.source.equals("movielinkbd", ignoreCase = true) }
                    )
                } else {
                    primary.upcomingItems
                        .ifEmpty { if (source != ContentSource.MOVIELINKBD) directFeed?.upcomingItems.orEmpty() else mlbdFeed?.upcomingItems.orEmpty() }
                        .ifEmpty { withTimeoutOrNull(remainingMs(200L)) { upcomingDeferred.await() }.orEmpty() }
                }

                // YouTube Natok & Music live in their own tabs — never inject them into the main Home shelves.
                val finalSections = cleanedSections.filterNot {
                    it.id == "yt_bangla_natok" || it.id == "yt_music_songs" ||
                        it.categoryPath == "youtube_natok" || it.categoryPath == "youtube_music"
                }

                fun List<MediaItem>.stripHomeAdult(): List<MediaItem> =
                    filterNot { CategoryPurityFilter.isAdultLeak(it) }
                        .deduplicateByCanonicalTitle()

                primary.copy(
                    banners = mergedBanners.stripHomeAdult(),
                    sections = finalSections.map { sec -> sec.copy(items = sec.items.stripHomeAdult()) }
                        .filter { it.items.isNotEmpty() },
                    sportsMatches = emptyList(),
                    upcomingItems = mergedUpcoming.stripHomeAdult(),
                    trendingItems = mergedTrending.stripHomeAdult()
                )
            } else {
                // Final emergency fallback: build feed directly from trending / updates24h
                val fallbackTrending = trendingDeferred.await().ifEmpty {
                    runCatching { getUpdates24h(source, safeMode) }.getOrDefault(emptyList())
                }
                if (fallbackTrending.isNotEmpty()) {
                    HomeFeed(
                        banners = fallbackTrending.take(6),
                        trendingItems = fallbackTrending,
                        sportsMatches = emptyList(),
                        upcomingItems = upcomingDeferred.await()
                    )
                } else {
                    throw CinePulseApiException(
                        message = if (source == ContentSource.MOVIELINKBD) {
                            "Unable to reach Server 2 right now. Please tap Retry or switch server."
                        } else {
                            "Unable to reach CineNova servers right now. Please tap Retry."
                        },
                        httpCode = 502
                    )
                }
            }
        }

        if (feed.banners.isNotEmpty() || feed.sections.isNotEmpty() || feed.trendingItems.isNotEmpty()) {
            homeCache[cacheKey] = TimedCacheEntry(feed, System.currentTimeMillis() + CACHE_TTL_MS)
            saveHomeToDiskCache(cacheKey, feed)
        }
        feed
        }
    }

    /**
     * Background supplement if MovieLinkBD timed out during a cold fast primary load so Server 2
     * movies & series still merge silently into Home on slow networks.
     */
    suspend fun enrichHomeFeedWithMovieLinkBd(
        baseFeed: HomeFeed,
        source: ContentSource,
        language: ContentLanguage,
        safeMode: Boolean
    ): HomeFeed? = withContext(Dispatchers.Default) {
        if (source != ContentSource.ALL) return@withContext null
        val alreadyHasMlbd = baseFeed.trendingItems.any { it.source.equals("movielinkbd", ignoreCase = true) } &&
            baseFeed.sections.any { sec -> sec.items.any { it.source.equals("movielinkbd", ignoreCase = true) } }
        if (alreadyHasMlbd) return@withContext null

        val mlbdHome = runCatching { movieLinkBdDirect.getHome(safeMode) }.getOrNull() ?: return@withContext null
        if (mlbdHome.sections.isEmpty() && mlbdHome.trendingItems.isEmpty()) return@withContext null

        val mlbdTrendingExtra = runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        val mlbdBanners = mlbdHome.banners.map { it.copy(source = "movielinkbd") }
        val mlbdSections = normalizeMlbdSections(mlbdHome)

        val mergedBanners = interleaveDualSite(
            baseFeed.banners.filterNot { it.source.equals("movielinkbd", ignoreCase = true) },
            baseFeed.banners.filter { it.source.equals("movielinkbd", ignoreCase = true) } + mlbdBanners
        ).take(10)

        val mergedTrending = interleaveDualSite(
            baseFeed.trendingItems.filterNot { it.source.equals("movielinkbd", ignoreCase = true) },
            baseFeed.trendingItems.filter { it.source.equals("movielinkbd", ignoreCase = true) } +
                mlbdHome.trendingItems + mlbdTrendingExtra
        )

        val ytSections = baseFeed.sections.filter { it.id.startsWith("yt_") }
        val nonYtSections = baseFeed.sections.filterNot { it.id.startsWith("yt_") }
        val cleanedNonYt = interleaveHomeSections(nonYtSections + mlbdSections, mergedTrending.isNotEmpty())
        val finalSections = buildList {
            if (cleanedNonYt.isNotEmpty()) add(cleanedNonYt.first())
            addAll(ytSections)
            if (cleanedNonYt.size > 1) addAll(cleanedNonYt.drop(1))
        }

        val mergedUpcoming = interleaveDualSite(
            baseFeed.upcomingItems.filterNot { it.source.equals("movielinkbd", ignoreCase = true) },
            baseFeed.upcomingItems.filter { it.source.equals("movielinkbd", ignoreCase = true) } + mlbdHome.upcomingItems
        )

        val enriched = baseFeed.copy(
            banners = mergedBanners,
            sections = finalSections,
            upcomingItems = mergedUpcoming,
            trendingItems = mergedTrending
        )
        val cacheKey = "${source.apiValue}:${language.code}:true"
        homeCache[cacheKey] = TimedCacheEntry(enriched, System.currentTimeMillis() + CACHE_TTL_MS)
        saveHomeToDiskCache(cacheKey, enriched)
        enriched
    }

    suspend fun getCachedHome(
        source: ContentSource,
        language: ContentLanguage,
        safeMode: Boolean
    ): HomeFeed? = withContext(Dispatchers.IO) {
        val cacheKey = "${source.apiValue}:${language.code}:true"
        homeCache.getFresh(cacheKey)?.let { return@withContext it }
        val file = homeCacheFile(cacheKey) ?: return@withContext null
        if (!file.exists()) return@withContext null
        if (System.currentTimeMillis() - file.lastModified() > DISK_HOME_CACHE_MAX_AGE_MS) {
            return@withContext null
        }
        runCatching {
            val root = JSONObject(file.readText())
            fun decodeItem(obj: JSONObject): MediaItem {
                val genresArr = obj.optJSONArray("genres")
                val genres = buildList {
                    if (genresArr != null) {
                        for (i in 0 until genresArr.length()) {
                            val g = genresArr.optString(i).trim()
                            if (g.isNotBlank()) add(g)
                        }
                    }
                }
                return MediaItem(
                    id = obj.optString("id"),
                    title = obj.optString("title"),
                    posterUrl = obj.optString("posterUrl"),
                    backdropUrl = obj.optString("backdropUrl"),
                    mediaType = runCatching {
                        com.example.data.model.MediaCategoryType.valueOf(obj.optString("mediaType"))
                    }.getOrDefault(com.example.data.model.MediaCategoryType.MOVIE),
                    rating = obj.optString("rating"),
                    year = obj.optString("year"),
                    country = obj.optString("country"),
                    genres = genres,
                    description = obj.optString("description"),
                    source = obj.optString("source").ifBlank { "moviebox" },
                    detailPath = obj.optString("detailPath"),
                    qualityBadge = obj.optString("qualityBadge"),
                    languageBadge = obj.optString("languageBadge"),
                    releaseDate = obj.optString("releaseDate"),
                    bookedCount = obj.optString("bookedCount"),
                    hasResource = obj.optBoolean("hasResource", true)
                )
            }
            fun decodeList(arr: JSONArray?): List<MediaItem> {
                if (arr == null) return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(decodeItem(it)) }
                    }
                }
            }
            val sections = buildList {
                val secArr = root.optJSONArray("sections")
                if (secArr != null) {
                    for (i in 0 until secArr.length()) {
                        val sObj = secArr.optJSONObject(i) ?: continue
                        val items = decodeList(sObj.optJSONArray("items"))
                        if (items.isNotEmpty()) {
                            add(
                                com.example.data.model.HomeSection(
                                    id = sObj.optString("id"),
                                    title = sObj.optString("title"),
                                    categoryPath = sObj.optString("categoryPath"),
                                    items = items,
                                    isRanked = sObj.optBoolean("isRanked", false),
                                    isUpcoming = sObj.optBoolean("isUpcoming", false)
                                )
                            )
                        }
                    }
                }
            }
            val feed = HomeFeed(
                banners = decodeList(root.optJSONArray("banners")),
                sections = sections,
                trendingItems = decodeList(root.optJSONArray("trendingItems")),
                upcomingItems = decodeList(root.optJSONArray("upcomingItems"))
            )
            feed.takeIf { it.banners.isNotEmpty() || it.sections.isNotEmpty() || it.trendingItems.isNotEmpty() }
        }.getOrNull()
    }

    private fun homeCacheFile(cacheKey: String): File? {
        val dir = cacheDir ?: return null
        val safeName = cacheKey.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(dir, "cinedor_home_cache_$safeName.json")
    }

    private fun saveHomeToDiskCache(cacheKey: String, feed: HomeFeed) {
        val file = homeCacheFile(cacheKey) ?: return
        runCatching {
            fun encodeItem(item: MediaItem): JSONObject = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("posterUrl", item.posterUrl)
                put("backdropUrl", item.backdropUrl)
                put("mediaType", item.mediaType.name)
                put("rating", item.rating)
                put("year", item.year)
                put("country", item.country)
                put("genres", JSONArray(item.genres.take(3)))
                put("description", item.description.take(240))
                put("source", item.source)
                put("detailPath", item.detailPath)
                put("qualityBadge", item.qualityBadge)
                put("languageBadge", item.languageBadge)
                put("releaseDate", item.releaseDate)
                put("bookedCount", item.bookedCount)
                put("hasResource", item.hasResource)
            }
            val root = JSONObject().apply {
                put("banners", JSONArray().apply { feed.banners.take(8).forEach { put(encodeItem(it)) } })
                put("trendingItems", JSONArray().apply { feed.trendingItems.take(20).forEach { put(encodeItem(it)) } })
                put("upcomingItems", JSONArray().apply { feed.upcomingItems.take(12).forEach { put(encodeItem(it)) } })
                put("sections", JSONArray().apply {
                    feed.sections.take(8).forEach { sec ->
                        put(
                            JSONObject().apply {
                                put("id", sec.id)
                                put("title", sec.title)
                                put("categoryPath", sec.categoryPath)
                                put("isRanked", sec.isRanked)
                                put("isUpcoming", sec.isUpcoming)
                                put("items", JSONArray().apply { sec.items.take(14).forEach { put(encodeItem(it)) } })
                            }
                        )
                    }
                })
            }
            file.writeText(root.toString())
        }
    }

    suspend fun getTrending(source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> = supervisorScope {
        if (source == ContentSource.MOVIEBOX) {
            return@supervisorScope movieBoxDirect.getTrending(1, lang, safeMode)
        }
        if (source == ContentSource.HDHUB4U) {
            return@supervisorScope hdHub4uDirect.getLatestReleases(1, safeMode)
        }
        if (source == ContentSource.MOVIELINKBD) {
            return@supervisorScope runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val directHdHubDef = async {
            runCatching { hdHub4uDirect.getLatestReleases(1, safeMode) }.getOrDefault(emptyList())
        }
        val directDef = async {
            runCatching { movieBoxDirect.getTrending(1, lang, safeMode) }.getOrDefault(emptyList())
        }
        val directMlbd = withTimeoutOrNull(5500L) { directMlbdDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()
        val direct = withTimeoutOrNull(4500L) { directDef.await() }.orEmpty()
        interleaveMultiSite(direct, directMlbd, directHdHub)
    }

    suspend fun getRanking(source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> = supervisorScope {
        if (source == ContentSource.MOVIEBOX) {
            return@supervisorScope movieBoxDirect.getRanking(1, lang, safeMode)
        }
        if (source == ContentSource.HDHUB4U) {
            return@supervisorScope hdHub4uDirect.get4kCatalog(1, safeMode)
        }
        if (source == ContentSource.MOVIELINKBD) {
            return@supervisorScope runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val directHdHubDef = async {
            runCatching { hdHub4uDirect.get4kCatalog(1, safeMode) }.getOrDefault(emptyList())
        }
        val directDef = async {
            runCatching { movieBoxDirect.getRanking(1, lang, safeMode) }.getOrDefault(emptyList())
        }
        val directMlbd = withTimeoutOrNull(5500L) { directMlbdDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()
        val direct = withTimeoutOrNull(4500L) { directDef.await() }.orEmpty()
        interleaveMultiSite(direct, directMlbd, directHdHub)
    }

    suspend fun getUpdates24h(source: ContentSource, safeMode: Boolean): List<MediaItem> = supervisorScope {
        val todayIso = com.example.data.model.currentDeviceDateIso()
        val mlbdDef = async {
            if (source == ContentSource.MOVIEBOX || source == ContentSource.HDHUB4U) return@async emptyList()
            withTimeoutOrNull(5000L) {
                runCatching { movieLinkBdDirect.getLatestReleases(safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mbDef = async {
            if (source == ContentSource.MOVIELINKBD || source == ContentSource.HDHUB4U) return@async emptyList()
            withTimeoutOrNull(4500L) {
                runCatching { movieBoxDirect.getLatestReleases(page = 1, lang = "en", safeMode = safeMode) }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val hdHubDef = async {
            if (source == ContentSource.MOVIEBOX || source == ContentSource.MOVIELINKBD) return@async emptyList()
            withTimeoutOrNull(4500L) {
                runCatching { hdHub4uDirect.getLatestReleases(page = 1, safeMode = safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mlbd = mlbdDef.await()
            .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        val mb = mbDef.await()
            .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .sortedByDescending { it.releaseDateSortKey() }
        val hdHub = hdHubDef.await()
            .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || CategoryPurityFilter.isAdultLeak(it) }

        val merged = interleaveMultiSite(mlbd, mb, hdHub)
        val (hdFirst, camLast) = merged.partition {
            !it.title.contains("[CAM]", ignoreCase = true) && !it.title.contains("[HDTC]", ignoreCase = true)
        }
        (hdFirst + camLast).take(36)
    }

    suspend fun getUpcoming(source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> = supervisorScope {
        if (source == ContentSource.MOVIEBOX) {
            return@supervisorScope movieBoxDirect.getUpcoming(1, lang, safeMode)
        }
        if (source == ContentSource.MOVIELINKBD) {
            val directMlbd = runCatching { movieLinkBdDirect.getHome(safeMode).upcomingItems }.getOrDefault(emptyList())
            if (directMlbd.isNotEmpty() || !isApiKeyConfigured) return@supervisorScope directMlbd
            return@supervisorScope runCatching {
                val (body, _) = getJson("/api/v1/upcoming", mapOf("source" to "movielinkbd"))
                CinePulseJsonParser.parseMediaList(body, safeMode, "movielinkbd")
            }.getOrDefault(emptyList())
        }
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getHome(safeMode).upcomingItems }.getOrDefault(emptyList())
        }
        val workerAllDef = async {
            if (!isApiKeyConfigured) return@async emptyList()
            runCatching {
                val (body, _) = getJson("/api/v1/upcoming", mapOf("source" to "all"))
                CinePulseJsonParser.parseMediaList(body, safeMode, "moviebox")
            }.getOrDefault(emptyList())
        }
        val workerMlbdDef = async {
            if (!isApiKeyConfigured) return@async emptyList()
            runCatching {
                val (body, _) = getJson("/api/v1/upcoming", mapOf("source" to "movielinkbd"))
                CinePulseJsonParser.parseMediaList(body, safeMode, "movielinkbd")
            }.getOrDefault(emptyList())
        }
        val directDef = async {
            runCatching { movieBoxDirect.getUpcoming(1, lang, safeMode) }.getOrDefault(emptyList())
        }
        val directMlbd = withTimeoutOrNull(6500L) { directMlbdDef.await() }.orEmpty()
        val workerAll = withTimeoutOrNull(5500L) { workerAllDef.await() }.orEmpty()
        val workerMlbd = withTimeoutOrNull(5500L) { workerMlbdDef.await() }.orEmpty()
        val direct = withTimeoutOrNull(4500L) { directDef.await() }.orEmpty()
        interleaveDualSite(
            direct + workerAll.filterNot { it.source.equals("movielinkbd", ignoreCase = true) },
            directMlbd + workerMlbd + workerAll.filter { it.source.equals("movielinkbd", ignoreCase = true) }
        )
    }

    suspend fun getSportsMatches(): List<SportsMatch> = emptyList()

    suspend fun getSportsLeagues(): List<String> = emptyList()

    suspend fun getReels(page: Int, safeMode: Boolean, lang: String = "en"): List<ReelItem> {
        if (isApiKeyConfigured) {
            val workerReels = runCatching {
                val (body, _) = getJson("/api/v1/reels", mapOf("type" to "all", "page" to page.toString()))
                CinePulseJsonParser.parseReels(body, safeMode, BASE_URL)
            }.getOrDefault(emptyList())
            if (workerReels.isNotEmpty()) return workerReels
        }
        return movieBoxDirect.getReels(page, lang, safeMode)
    }

    suspend fun getCategories(safeMode: Boolean): List<CategoryChip> {
        if (!isApiKeyConfigured) return emptyList()
        val (body, _) = getJson("/api/v1/categories")
        return CinePulseJsonParser.parseCategories(body, safeMode)
    }

    /**
     * Fetches curated genre & regional shelves in lightweight 2-at-a-time batches
     * using fast single-request endpoints so Home stays snappy and never congests
     * visible posters or video playback.
     */
    suspend fun fetchCuratedHomeShelves(
        source: ContentSource,
        safeMode: Boolean,
        lang: String = "en",
        onShelfReady: ((com.example.data.model.HomeSection) -> Unit)? = null
    ): List<com.example.data.model.HomeSection> = supervisorScope {
        data class ShelfSpec(
            val id: String,
            val title: String,
            val categoryPath: String,
            val fetcher: suspend () -> List<MediaItem>
        )

        val specs = listOf(
            ShelfSpec("curated_new_2026", "New Releases 2026", "genre:new2026") {
                val todayIso = com.example.data.model.currentDeviceDateIso()
                val mbLatest = runCatching {
                    if (source == ContentSource.MOVIELINKBD || source == ContentSource.HDHUB4U) emptyList()
                    else movieBoxDirect.getLatestReleases(page = 1, lang = lang, safeMode = safeMode)
                        .filter { it.extractReleaseYear() >= 2026 || it.year.isBlank() }
                        .filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                }.getOrDefault(emptyList())
                val mlbdLatest = runCatching {
                    if (source == ContentSource.MOVIEBOX || source == ContentSource.HDHUB4U) emptyList()
                    else movieLinkBdDirect.getLatestReleases(safeMode)
                        .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                }.getOrDefault(emptyList())
                val hdHubLatest = runCatching {
                    if (source == ContentSource.MOVIEBOX || source == ContentSource.MOVIELINKBD) emptyList()
                    else hdHub4uDirect.getLatestReleases(page = 1, safeMode = safeMode)
                        .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) }
                }.getOrDefault(emptyList())

                val mlbd2026 = mlbdLatest.filter { it.extractReleaseYear() >= 2026 }
                val mlbd2025 = mlbdLatest.filter { it.extractReleaseYear() == 2025 }
                val mb2026 = mbLatest
                    .filter { it.extractReleaseYear() >= 2026 }
                    .sortedByDescending { it.releaseDateSortKey() }
                val hdHub2026 = hdHubLatest.filter { it.extractReleaseYear() >= 2026 }

                val merged2026 = interleaveMultiSite(mlbd2026, mb2026, hdHub2026)

                val combined = if (merged2026.size >= 10) {
                    merged2026
                } else {
                    (merged2026 + mlbd2025 + hdHubLatest).deduplicateByCanonicalTitle()
                }
                val (cleanHd, camPrints) = combined.partition {
                    !it.title.contains("[CAM]", ignoreCase = true) && !it.title.contains("[HDTC]", ignoreCase = true)
                }
                (cleanHd + camPrints).deduplicateByCanonicalTitle()
            },
            ShelfSpec("curated_4k_uhd", "4K Ultra HD Collection", "genre:4k") {
                runCatching { hdHub4uDirect.get4kCatalog(page = 1, safeMode = safeMode) }
                    .getOrDefault(emptyList())
            },
            ShelfSpec("curated_anime", "Top Anime Hits", "genre:anime") {
                val mbAnime = runCatching { movieBoxDirect.filter("anime", "", "", 1, lang, safeMode) }.getOrDefault(emptyList())
                val hdAnime = runCatching { hdHub4uDirect.filter("anime", "", "", 1, safeMode) }.getOrDefault(emptyList())
                interleaveMultiSite(mbAnime, hdAnime)
            },
            ShelfSpec("curated_kdrama", "K-Drama & Asian Hits", "genre:kdrama") {
                val mbKd = runCatching { movieBoxDirect.filter("kdrama", "", "", 1, lang, safeMode) }.getOrDefault(emptyList())
                val hdKd = runCatching { hdHub4uDirect.filter("kdrama", "", "", 1, safeMode) }.getOrDefault(emptyList())
                interleaveMultiSite(mbKd, hdKd)
            },
            ShelfSpec("curated_bengali", "Bangla & Kolkata Cinema", "genre:bengali") {
                if (source == ContentSource.MOVIELINKBD) {
                    runCatching { movieLinkBdDirect.search("Bangla", 1, safeMode) }.getOrDefault(emptyList())
                } else {
                    val mbBangla = runCatching { movieBoxDirect.fetchBanglaCatalog(1, 24) }
                        .getOrDefault(emptyList())
                        .ifEmpty {
                            runCatching { movieBoxDirect.filter("movies", "Bengali", "", 1, lang, safeMode) }
                                .getOrDefault(emptyList())
                        }
                        .ifEmpty { runCatching { movieBoxDirect.search("Bengali", 1, lang, safeMode) }.getOrDefault(emptyList()) }
                    val mlbdBangla = if (source == ContentSource.ALL) {
                        runCatching { movieLinkBdDirect.search("Bangla", 1, safeMode) }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    interleaveDualSite(mbBangla, mlbdBangla)
                }
            },
            ShelfSpec("curated_bollywood", "Bollywood & South Hits", "genre:bollywood") {
                val mbBollywood = runCatching {
                    if (source == ContentSource.MOVIELINKBD || source == ContentSource.HDHUB4U) emptyList()
                    else movieBoxDirect.filter("movies", "Bollywood", "", 1, lang, safeMode)
                        .ifEmpty { movieBoxDirect.search("Hindi", 1, lang, safeMode) }
                }.getOrDefault(emptyList())
                val mlbdIndian = if (source != ContentSource.MOVIEBOX && source != ContentSource.HDHUB4U) {
                    runCatching {
                        movieLinkBdDirect.getHome(safeMode).sections.firstOrNull {
                            it.title.contains("south", ignoreCase = true) || it.title.contains("hindi", ignoreCase = true)
                        }?.items.orEmpty()
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val hdBollywood = if (source != ContentSource.MOVIEBOX && source != ContentSource.MOVIELINKBD) {
                    runCatching { hdHub4uDirect.filter("movies", "Bollywood", "", 1, safeMode) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                interleaveMultiSite(mbBollywood, mlbdIndian, hdBollywood)
            },
            ShelfSpec("curated_music", "Trending Songs & Music", "music") {
                runCatching { movieBoxDirect.filter("music", "", "", 1, lang, safeMode) }
                    .getOrDefault(emptyList())
            },
            ShelfSpec("curated_action", "Action & Sci-Fi", "genre:action") {
                val mb = runCatching { movieBoxDirect.filter("movies", "Action", "", 1, lang, safeMode) }.getOrDefault(emptyList())
                val hd = runCatching { hdHub4uDirect.filter("movies", "Action", "", 1, safeMode) }.getOrDefault(emptyList())
                interleaveMultiSite(mb, hd)
            },
            ShelfSpec("curated_thriller", "Thriller & Crime", "genre:thriller") {
                val mb = runCatching { movieBoxDirect.filter("movies", "Thriller", "", 1, lang, safeMode) }.getOrDefault(emptyList())
                val hd = runCatching { hdHub4uDirect.filter("movies", "Thriller", "", 1, safeMode) }.getOrDefault(emptyList())
                interleaveMultiSite(mb, hd)
            },
            ShelfSpec("curated_horror", "Horror & Supernatural", "genre:horror") {
                val mb = runCatching { movieBoxDirect.filter("movies", "Horror", "", 1, lang, safeMode) }.getOrDefault(emptyList())
                val hd = runCatching { hdHub4uDirect.filter("movies", "Horror", "", 1, safeMode) }.getOrDefault(emptyList())
                interleaveMultiSite(mb, hd)
            },
            ShelfSpec("curated_romance", "Romance & Comedy", "genre:romance") {
                val mb = runCatching { movieBoxDirect.filter("movies", "Romance", "", 1, lang, safeMode) }.getOrDefault(emptyList())
                val hd = runCatching { hdHub4uDirect.filter("movies", "Romance", "", 1, safeMode) }.getOrDefault(emptyList())
                interleaveMultiSite(mb, hd)
            }
        )

        val collected = mutableListOf<com.example.data.model.HomeSection>()
        for (batch in specs.chunked(4)) {
            val batchJobs = batch.map { spec ->
                async {
                    val list = withTimeoutOrNull(2600L) { spec.fetcher() }.orEmpty()
                        .distinctBy { it.title.lowercase().trim() }
                    if (list.size >= 3) {
                        com.example.data.model.HomeSection(
                            id = spec.id,
                            title = spec.title,
                            items = list.take(15),
                            categoryPath = spec.categoryPath
                        )
                    } else {
                        null
                    }
                }
            }
            batchJobs.mapNotNull { it.await() }.forEach { shelf ->
                collected.add(shelf)
                onShelfReady?.invoke(shelf)
            }
            delay(180L)
        }
        collected
    }

    suspend fun getCatalog(category: String, page: Int, source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> = supervisorScope {
        if (category.equals("natok", ignoreCase = true) || category.equals("youtube_natok", ignoreCase = true)) {
            return@supervisorScope youTubeFeed.fetchNatokCatalog(page = page)
        }
        if (category.equals("music", ignoreCase = true) || category.equals("youtube_music", ignoreCase = true)) {
            val directMusicDef = async {
                runCatching { movieBoxDirect.filter("music", "", "", page, lang, safeMode) }.getOrDefault(emptyList())
            }
            val ytMusicDef = async {
                runCatching { youTubeFeed.fetchMusicCatalog(page = page) }.getOrDefault(emptyList())
            }
            val directMusic = withTimeoutOrNull(4500L) { directMusicDef.await() }.orEmpty()
            val ytMusic = withTimeoutOrNull(4500L) { ytMusicDef.await() }.orEmpty()
            return@supervisorScope interleaveDualSite(directMusic, ytMusic)
        }
        if (category.startsWith("genre:", ignoreCase = true)) {
            val gKey = category.substringAfter(":").trim().lowercase()
            return@supervisorScope when (gKey) {
                "new2026" -> {
                    val todayIso = com.example.data.model.currentDeviceDateIso()
                    val mlbdDef = async {
                        if (source == ContentSource.MOVIEBOX || source == ContentSource.HDHUB4U) emptyList()
                        else runCatching {
                            val m = movieLinkBdDirect.getCatalog("/category/movies", page, safeMode)
                            val s = movieLinkBdDirect.getCatalog("/category/series", page, safeMode)
                            interleaveMultiSite(m, s)
                                .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) }
                                .filter { it.extractReleaseYear() >= 2026 || it.year.isBlank() }
                        }.getOrDefault(emptyList())
                    }
                    val mbDef = async {
                        if (source == ContentSource.MOVIELINKBD || source == ContentSource.HDHUB4U) emptyList()
                        else runCatching {
                            movieBoxDirect.getLatestReleases(page = page, lang = lang, safeMode = safeMode)
                                .filter { it.extractReleaseYear() >= 2026 || it.year.isBlank() }
                        }.getOrDefault(emptyList())
                    }
                    val hdHubDef = async {
                        if (source == ContentSource.MOVIEBOX || source == ContentSource.MOVIELINKBD) emptyList()
                        else runCatching {
                            hdHub4uDirect.getLatestReleases(page = page, safeMode = safeMode)
                                .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) }
                        }.getOrDefault(emptyList())
                    }
                    val mlbd = mlbdDef.await().filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                    val mb = mbDef.await().filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                    val hdHub = hdHubDef.await()
                    val merged = interleaveMultiSite(mlbd, mb, hdHub)
                    val (hd, cam) = merged.partition {
                        !it.title.contains("[CAM]", ignoreCase = true) && !it.title.contains("[HDTC]", ignoreCase = true)
                    }
                    hd + cam
                }
                "4k" -> hdHub4uDirect.get4kCatalog(page, safeMode)
                "anime" -> filterCatalog(source, "anime", "", "", page, safeMode, lang)
                "kdrama" -> filterCatalog(source, "kdrama", "", "", page, safeMode, lang)
                "drama" -> filterCatalog(source, "drama", "", "", page, safeMode, lang)
                "series", "tv" -> filterCatalog(source, "tv", "", "", page, safeMode, lang)
                "bengali" -> filterCatalog(source, "movies", "Bengali", "", page, safeMode, lang)
                    .ifEmpty { runCatching { movieLinkBdDirect.search("Bangla", page, safeMode) }.getOrDefault(emptyList()) }
                "bollywood" -> filterCatalog(source, "movies", "Bollywood", "", page, safeMode, lang)
                    .ifEmpty { runCatching { movieBoxDirect.search("Hindi", page, lang, safeMode) }.getOrDefault(emptyList()) }
                "south" -> {
                    val mlbdSouth = async { runCatching { movieLinkBdDirect.search("South", page, safeMode) }.getOrDefault(emptyList()) }
                    val hdSouth = async { runCatching { hdHub4uDirect.filter("movies", "South", "", page, safeMode) }.getOrDefault(emptyList()) }
                    interleaveMultiSite(mlbdSouth.await(), hdSouth.await())
                        .ifEmpty { filterCatalog(source, "movies", "Action", "", page, safeMode, lang) }
                }
                else -> filterCatalog(source, "movies", gKey.replaceFirstChar { it.uppercase() }, "", page, safeMode, lang)
            }
        }
        val isMlbdPath = category.startsWith("/ott/") ||
            category.startsWith("/genre/") ||
            category.startsWith("/language/") ||
            category.startsWith("/category/") ||
            category.startsWith("/collection/")
        if (source == ContentSource.MOVIELINKBD || isMlbdPath) {
            val directMlbd = runCatching { movieLinkBdDirect.getCatalog(category, page, safeMode) }.getOrDefault(emptyList())
            if (directMlbd.isNotEmpty() || !isApiKeyConfigured) return@supervisorScope directMlbd
        }
        if (source == ContentSource.HDHUB4U) {
            return@supervisorScope hdHub4uDirect.filter(category, "", "", page, safeMode)
        }
        if (!isApiKeyConfigured) {
            val cleaned = category.substringAfterLast("/").replace("-", " ").trim()
            val mbDef = async {
                runCatching {
                    if (cleaned.isNotBlank()) movieBoxDirect.search(cleaned, page, lang, safeMode)
                    else movieBoxDirect.getTrending(page, lang, safeMode)
                }.getOrDefault(emptyList())
            }
            val mlbdDef = async {
                runCatching {
                    if (cleaned.isNotBlank()) movieLinkBdDirect.search(cleaned, page, safeMode)
                    else movieLinkBdDirect.getTrending(safeMode)
                }.getOrDefault(emptyList())
            }
            val hdDef = async {
                runCatching {
                    if (cleaned.isNotBlank()) hdHub4uDirect.search(cleaned, page, safeMode)
                    else hdHub4uDirect.getLatestReleases(page, safeMode)
                }.getOrDefault(emptyList())
            }
            return@supervisorScope interleaveMultiSite(mbDef.await(), mlbdDef.await(), hdDef.await())
        }
        val (body, _) = getJson(
            "/api/v1/catalog",
            mapOf("category" to category, "page" to page.toString(), "source" to source.apiValue)
        )
        CinePulseJsonParser.parseMediaList(
            body,
            safeMode,
            if (source == ContentSource.MOVIELINKBD) "movielinkbd" else "moviebox"
        )
    }

    suspend fun getPlatformCatalog(
        platform: String,
        page: Int,
        safeMode: Boolean,
        lang: String = "en",
        source: ContentSource = ContentSource.ALL
    ): List<MediaItem> = supervisorScope {
        if (source == ContentSource.MOVIEBOX) {
            return@supervisorScope movieBoxDirect.getPlatformCatalog(platform, page, lang, safeMode)
        }
        if (source == ContentSource.HDHUB4U) {
            return@supervisorScope hdHub4uDirect.getPlatformCatalog(platform, page, safeMode)
        }
        if (source == ContentSource.MOVIELINKBD) {
            return@supervisorScope runCatching { movieLinkBdDirect.getPlatformCatalog(platform, page, safeMode) }
                .getOrDefault(emptyList())
        }

        // 3-Site Direct Platform Catalog (ALL): MovieBox + MovieLinkBD + HDHub4u 4K in parallel!
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getPlatformCatalog(platform, page, safeMode) }
                .getOrDefault(emptyList())
        }
        val directHdHubDef = async {
            runCatching { hdHub4uDirect.getPlatformCatalog(platform, page, safeMode) }
                .getOrDefault(emptyList())
        }
        val directDef = async {
            runCatching { movieBoxDirect.getPlatformCatalog(platform, page, lang, safeMode) }
                .getOrDefault(emptyList())
        }

        val directMlbd = withTimeoutOrNull(6500L) { directMlbdDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()
        val direct = withTimeoutOrNull(5000L) { directDef.await() }.orEmpty()

        interleaveMultiSite(direct, directMlbd, directHdHub)
    }

    suspend fun filterCatalog(
        source: ContentSource,
        category: String,
        genre: String,
        year: String,
        page: Int,
        safeMode: Boolean,
        lang: String = "en"
    ): List<MediaItem> = supervisorScope {
        if (category.equals("adult", ignoreCase = true) || category.equals("18+", ignoreCase = true)) {
            if (safeMode) return@supervisorScope emptyList()
            // Source 1: MovieLinkBD (strict data-18="1" + 18+ categories/OTTs/searches, zero kids/normal leakage)
            val mlbdAdultDef = async {
                if (source == ContentSource.MOVIEBOX) emptyList()
                else withTimeoutOrNull(9500L) {
                    runCatching { movieLinkBdDirect.getAdultCatalog(page, safeMode = false) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            // Source 2: MovieBox (Vivamax multi-page + strictly verified Erotic/18+ catalog & searches)
            val mbAdultDef = async {
                if (source == ContentSource.MOVIELINKBD) emptyList()
                else withTimeoutOrNull(9000L) {
                    runCatching { movieBoxDirect.getAdultCatalog(page, lang, safeMode = false) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            // Source 3: HDHub4u 18+ [Adult] direct catalog
            val hdHubAdultDef = async {
                if (source == ContentSource.MOVIEBOX || source == ContentSource.MOVIELINKBD) emptyList()
                else withTimeoutOrNull(6500L) {
                    runCatching { hdHub4uDirect.getAdultCatalog(page) }.getOrDefault(emptyList())
                }.orEmpty()
            }

            val mlbdAdult = mlbdAdultDef.await()
            val mbAdult = mbAdultDef.await()
            val hdHubAdult = hdHubAdultDef.await()

            val combined = interleaveMultiSite(mlbdAdult, mbAdult, hdHubAdult)
            return@supervisorScope combined
                .filter { it.title.isNotBlank() && it.posterUrl.isNotBlank() && !AdultContentFilter.isBlockedKidsOrFamily(it) }
                .deduplicateByCanonicalTitle()
                .sortedByDescending { it.extractReleaseYear() }
        }
        if (category.equals("natok", ignoreCase = true) || category.equals("youtube_natok", ignoreCase = true)) {
            return@supervisorScope youTubeFeed.fetchNatokCatalog(page = page)
        }
        if (category.equals("music", ignoreCase = true) || category.equals("youtube_music", ignoreCase = true)) {
            val directMusicDef = async {
                runCatching { movieBoxDirect.filter("music", "", "", page, lang, safeMode) }.getOrDefault(emptyList())
            }
            val ytMusicDef = async {
                runCatching { youTubeFeed.fetchMusicCatalog(page = page) }.getOrDefault(emptyList())
            }
            val directMusic = withTimeoutOrNull(4500L) { directMusicDef.await() }.orEmpty()
            val ytMusic = withTimeoutOrNull(4500L) { ytMusicDef.await() }.orEmpty()
            return@supervisorScope interleaveDualSite(directMusic, ytMusic)
        }
        // Standard categories strictly isolate 18+ content out (18+ ONLY appears inside the 18+ tab)
        val nonAdultSafeMode = true
        if (source == ContentSource.MOVIEBOX) {
            val directMb = runCatching {
                movieBoxDirect.filter(category, genre, year, page, lang, nonAdultSafeMode)
            }.getOrDefault(emptyList())
            return@supervisorScope CategoryPurityFilter.filterForCategory(directMb, category)
        }
        if (source == ContentSource.MOVIELINKBD) {
            val directMlbd = runCatching {
                movieLinkBdDirect.filter(category, genre, year, page, nonAdultSafeMode)
            }.getOrDefault(emptyList())
            return@supervisorScope CategoryPurityFilter.filterForCategory(directMlbd, category)
        }
        if (source == ContentSource.HDHUB4U) {
            val directHd = runCatching {
                hdHub4uDirect.filter(category, genre, year, page, nonAdultSafeMode)
            }.getOrDefault(emptyList())
            return@supervisorScope CategoryPurityFilter.filterForCategory(directHd, category)
        }

        // 3-Site Direct Parallel Filter (ALL): MovieBox + MovieLinkBD + HDHub4u 4K mixed across every category!
        val directMbDef = async {
            runCatching { movieBoxDirect.filter(category, genre, year, page, lang, nonAdultSafeMode) }
                .getOrDefault(emptyList())
        }
        val directMlbdDef = async {
            val catLower = category.trim().lowercase()
            val genreLower = genre.trim().lowercase()
            runCatching {
                if (genreLower in setOf("bengali", "bangla")) {
                    movieLinkBdDirect.filter("bangla", "", year, page, nonAdultSafeMode)
                } else if (catLower == "anime" || genreLower == "anime") {
                    movieLinkBdDirect.filter("anime", "", year, page, nonAdultSafeMode)
                } else {
                    movieLinkBdDirect.filter(category, genre, year, page, nonAdultSafeMode)
                }
            }.getOrDefault(emptyList())
        }
        val directHdHubDef = async {
            runCatching { hdHub4uDirect.filter(category, genre, year, page, nonAdultSafeMode) }
                .getOrDefault(emptyList())
        }

        val directMb = withTimeoutOrNull(5000L) { directMbDef.await() }.orEmpty()
        val directMlbd = withTimeoutOrNull(6500L) { directMlbdDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()

        val triMerged = interleaveMultiSite(directMb, directMlbd, directHdHub)
        CategoryPurityFilter.filterForCategory(triMerged, category)
    }

    suspend fun getFilterOptions(safeMode: Boolean, lang: String = "en"): FilterOptions {
        if (!isApiKeyConfigured) {
            return movieBoxDirect.getFilterOptions(lang, safeMode)
        }
        return runCatching {
            val (body, _) = getJson("/api/v1/filter-options")
            CinePulseJsonParser.parseFilterOptions(body, safeMode)
        }.getOrElse {
            movieBoxDirect.getFilterOptions(lang, safeMode)
        }
    }

    suspend fun searchYouTubeOnly(
        query: String,
        page: Int = 1,
        sortByLatest: Boolean = false
    ): List<MediaItem> = runCatching {
        youTubeFeed.searchYouTube(
            query = query.trim(),
            maxResults = 24,
            page = page,
            sortByLatest = sortByLatest
        )
    }.getOrDefault(emptyList())

    private fun isYouTubePriorityQuery(query: String): Boolean {
        val lower = query.lowercase()
        val hasBanglaScript = query.any { it in '\u0980'..'\u09FF' }
        return hasBanglaScript ||
            "natok" in lower || "drama" in lower || "telefilm" in lower ||
            "song" in lower || "music" in lower || "gaan" in lower || "gan" in lower ||
            "youtube" in lower || "yt" in lower || "vlog" in lower || "waz" in lower ||
            "gojol" in lower || "cartoon" in lower || "new" in lower && "bangla" in lower
    }

    suspend fun search(query: String, page: Int, source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> =
        searchProgressive(query, page, source, safeMode, lang)

    /**
     * Progressive Instant Search:
     * - 2-minute TTL cache for 0ms repeat searches
     * - Emits fast tier results (YouTube ~0.4s / MovieBox ~0.8s) immediately via [onPartialResults]
     *   so UI switches out of loading skeletons in <1s without waiting for slow scrapers.
     */
    suspend fun searchProgressive(
        query: String,
        page: Int,
        source: ContentSource,
        safeMode: Boolean,
        lang: String = "en",
        onPartialResults: suspend (List<MediaItem>) -> Unit = {}
    ): List<MediaItem> = supervisorScope {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@supervisorScope emptyList()

        val cacheKey = "${cleanQuery.lowercase()}|$page|${source.apiValue}|$lang|$safeMode"
        searchCache.getFresh(cacheKey)?.let { cached ->
            onPartialResults(cached)
            return@supervisorScope cached
        }

        if (source == ContentSource.MOVIEBOX) {
            val res = movieBoxDirect.search(cleanQuery, page, lang, safeMode)
            if (res.isNotEmpty()) {
                searchCache[cacheKey] = TimedCacheEntry(res, System.currentTimeMillis() + 120_000L)
            }
            return@supervisorScope res
        }
        if (source == ContentSource.HDHUB4U) {
            val res = hdHub4uDirect.search(cleanQuery, page, safeMode)
            if (res.isNotEmpty()) {
                searchCache[cacheKey] = TimedCacheEntry(res, System.currentTimeMillis() + 120_000L)
            }
            return@supervisorScope res
        }
        if (source == ContentSource.MOVIELINKBD) {
            val res = runCatching {
                withTimeoutOrNull(5500L) { movieLinkBdDirect.search(cleanQuery, page, safeMode) }
            }.getOrNull().orEmpty()
            if (res.isNotEmpty()) {
                searchCache[cacheKey] = TimedCacheEntry(res, System.currentTimeMillis() + 120_000L)
            }
            return@supervisorScope res
        }

        val ytPriority = isYouTubePriorityQuery(cleanQuery)
        val signal = Channel<Unit>(Channel.CONFLATED)

        val directListRef = AtomicReference<List<MediaItem>>(emptyList())
        val directMlbdListRef = AtomicReference<List<MediaItem>>(emptyList())
        val directHdHubListRef = AtomicReference<List<MediaItem>>(emptyList())
        val ytMatchedRef = AtomicReference<List<MediaItem>>(emptyList())

        // 4-Source Direct Search: MovieBox + HDHub4u 4K + MovieLinkBD (primary cinema/OTT) + YouTube (optional low-priority)
        val fastJobs = listOf(
            launch {
                directHdHubListRef.set(
                    withTimeoutOrNull(4500L) {
                        runCatching { hdHub4uDirect.search(cleanQuery, page, safeMode) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                )
                signal.trySend(Unit)
            },
            launch {
                directListRef.set(
                    withTimeoutOrNull(7500L) {
                        runCatching { movieBoxDirect.search(cleanQuery, page, lang, safeMode) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                )
                signal.trySend(Unit)
            },
            launch {
                ytMatchedRef.set(
                    withTimeoutOrNull(4800L) {
                        runCatching { youTubeFeed.searchYouTube(cleanQuery, maxResults = 16, page = page) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                )
                signal.trySend(Unit)
            }
        )

        val slowJobs = listOf(
            launch {
                directMlbdListRef.set(
                    withTimeoutOrNull(6500L) {
                        runCatching { movieLinkBdDirect.search(cleanQuery, page, safeMode) }
                            .onFailure { err -> Log.w(TAG, "Direct MovieLinkBD search failed: ${err.message}") }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                )
                signal.trySend(Unit)
            }
        )

        val langHints = Regex("""\[([^\]]+)]""").findAll(cleanQuery)
            .map { it.groupValues[1].trim().lowercase() }
            .filter { it.isNotBlank() }
            .toList()
        val cleanQueryLower = MovieBoxDirectClient.cleanSearchTitle(cleanQuery).lowercase().trim()
        val coreTokens = cleanQueryLower
            .split(Regex("""[^a-z0-9\u0980-\u09FF]+"""))
            .filter { it.length >= 2 }
            .distinct()

        fun relevanceScore(item: MediaItem, baseIdx: Int): Int {
            if (coreTokens.isEmpty()) return 0
            val titleLower = item.title.lowercase()
            val cleanLower = MovieBoxDirectClient.cleanSearchTitle(item.title).lowercase()
            var coreHits = 0
            for (tok in coreTokens) {
                if (cleanLower.contains(tok) || titleLower.contains(tok)) {
                    coreHits++
                }
            }
            if (coreHits == 0) return -1000
            var score = coreHits * 100
            if (coreHits == coreTokens.size) score += 220
            if (cleanQueryLower.length >= 3 && (cleanLower.contains(cleanQueryLower) || titleLower.contains(cleanQueryLower))) {
                score += 160
            }
            if (coreTokens.firstOrNull()?.let { cleanLower.startsWith(it) } == true) score += 40
            if (langHints.any { lh -> titleLower.contains(lh) || item.languageBadge.lowercase().contains(lh) }) {
                score += 60
            }
            // Gentle tie-breaker preserving original API season/ranking order (S24, S23, S22...)
            score -= baseIdx.coerceAtMost(40)
            return score
        }

        fun isStrongMatch(item: MediaItem): Boolean {
            if (coreTokens.isEmpty()) return true
            val titleLower = item.title.lowercase()
            val cleanLower = MovieBoxDirectClient.cleanSearchTitle(item.title).lowercase()
            if (cleanQueryLower.length >= 3 && (cleanLower.contains(cleanQueryLower) || titleLower.contains(cleanQueryLower))) {
                return true
            }
            return coreTokens.all { tok -> cleanLower.contains(tok) || titleLower.contains(tok) }
        }

        // Preserve separate seasons that share the same MovieBox subjectId (e.g. Family Guy S24..S1)
        fun searchIdentityKey(item: MediaItem, includeSource: Boolean): String {
            val idPart = item.id.trim().lowercase()
            val titlePart = item.title.trim().lowercase()
            return if (includeSource) {
                "${item.source.lowercase()}:$idPart|$titlePart"
            } else {
                "$idPart|$titlePart"
            }
        }

        fun buildMerged(): List<MediaItem> {
            val mbItems = directListRef.get().distinctBy { searchIdentityKey(it, includeSource = false) }
            val mlbdItems = directMlbdListRef.get()
                .map { if (it.source.equals("movielinkbd", ignoreCase = true)) it else it.copy(source = "movielinkbd") }
                .distinctBy { searchIdentityKey(it, includeSource = false) }
            val hdHubItems = directHdHubListRef.get().distinctBy { searchIdentityKey(it, includeSource = false) }
            val ytMatched = ytMatchedRef.get()
            if (mbItems.isEmpty() && mlbdItems.isEmpty() && hdHubItems.isEmpty() && ytMatched.isEmpty()) {
                return emptyList()
            }

            // Round-robin mix across MovieBox + MovieLinkBD + HDHub4u 4K WITHOUT collapsing different seasons!
            val rawTriCatalog = buildList {
                val maxLen = maxOf(mbItems.size, mlbdItems.size, hdHubItems.size)
                for (i in 0 until maxLen) {
                    if (i < mbItems.size) add(mbItems[i])
                    if (i < hdHubItems.size) add(hdHubItems[i])
                    if (i < mlbdItems.size) add(mlbdItems[i])
                }
            }
            val hasCoreMatches = coreTokens.isNotEmpty() && rawTriCatalog.any { relevanceScore(it, 0) > 0 }
            val triCatalog = if (coreTokens.isNotEmpty()) {
                val filtered = if (hasCoreMatches) {
                    rawTriCatalog.filter { relevanceScore(it, 0) > 0 }
                } else {
                    rawTriCatalog
                }
                filtered.withIndex()
                    .sortedByDescending { (idx, item) -> relevanceScore(item, idx) }
                    .map { it.value }
            } else {
                rawTriCatalog
            }

            val (strongCatalog, weakCatalog) = triCatalog.partition { isStrongMatch(it) }
            val merged = if (ytPriority) {
                // Explicit Natok/Song/YouTube query: lead with YouTube + cinema matches
                interleaveDualSite(ytMatched, strongCatalog) + weakCatalog
            } else if (strongCatalog.isNotEmpty()) {
                // Primary Cinema/OTT/4K matches ALWAYS lead; YouTube stays optional & lower priority at the bottom
                strongCatalog + weakCatalog + ytMatched.take(10)
            } else if (weakCatalog.size >= 4) {
                weakCatalog + ytMatched.take(10)
            } else {
                weakCatalog + ytMatched
            }
            return merged.distinctBy { searchIdentityKey(it, includeSource = true) }
        }

        // Emit fast partial results once any primary cinema/4K source arrives (never flash YouTube-only before movies!)
        var lastEmittedSnap: List<MediaItem> = emptyList()
        val updaterJob = launch {
            for (ignored in signal) {
                val snap = buildMerged()
                val hasCinemaResult = directListRef.get().isNotEmpty() ||
                    directHdHubListRef.get().isNotEmpty() ||
                    directMlbdListRef.get().isNotEmpty()
                val readyForFirstEmit = if (ytPriority) {
                    ytMatchedRef.get().isNotEmpty() || hasCinemaResult
                } else {
                    hasCinemaResult
                }
                if (readyForFirstEmit && snap.isNotEmpty() && snap != lastEmittedSnap) {
                    lastEmittedSnap = snap
                    onPartialResults(snap)
                }
            }
        }

        fastJobs.forEach { it.join() }
        slowJobs.forEach { it.join() }
        signal.close()
        updaterJob.join()

        val finalResults = buildMerged()
        if (finalResults.isNotEmpty()) {
            searchCache[cacheKey] = TimedCacheEntry(finalResults, System.currentTimeMillis() + 120_000L)
        }
        finalResults
    }

    suspend fun suggest(query: String, source: ContentSource, safeMode: Boolean, lang: String = "en"): List<String> =
        supervisorScope {
            val cleanQuery = query.trim()
            if (cleanQuery.isBlank()) return@supervisorScope emptyList()
            val directSuggestDef = async {
                withTimeoutOrNull(2200L) {
                    runCatching { movieBoxDirect.suggest(cleanQuery, lang, safeMode) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val workerSuggestDef = async {
                if (!isApiKeyConfigured || source == ContentSource.MOVIEBOX) {
                    emptyList()
                } else {
                    withTimeoutOrNull(2000L) {
                        runCatching {
                            val (body, _) = getJson("/api/v1/suggest", mapOf("q" to cleanQuery, "source" to source.apiValue))
                            CinePulseJsonParser.parseSuggestions(body, safeMode)
                        }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }
            val ytSuggestDef = async {
                withTimeoutOrNull(2000L) {
                    runCatching { youTubeFeed.suggestYouTube(cleanQuery, maxSuggestions = 6) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val directRes = directSuggestDef.await()
            val workerRes = workerSuggestDef.await()
            val ytRes = ytSuggestDef.await()
            val merged = if (isYouTubePriorityQuery(cleanQuery)) {
                (ytRes + directRes + workerRes).distinctBy { it.lowercase().trim() }
            } else {
                (directRes + ytRes + workerRes).distinctBy { it.lowercase().trim() }
            }
            if (merged.isNotEmpty()) {
                merged
            } else {
                // Fall back to fast title search if dedicated suggest endpoint returns empty
                withTimeoutOrNull(2400L) {
                    runCatching {
                        movieBoxDirect.search(cleanQuery, 1, lang, safeMode).map { it.title }
                    }.getOrDefault(emptyList())
                }.orEmpty().distinctBy { it.lowercase().trim() }
            }
        }

    /**
     * Fast live-as-you-type search recommendation fetch:
     * runs all sources in TRUE parallel (each with its own timeout inside async)
     * so total latency is bounded by the single timeout, never the sum.
     */
    suspend fun resolveDirectYouTubeItem(rawUrl: String): MediaItem? =
        youTubeFeed.resolveDirectYouTubeUrl(rawUrl)

    suspend fun quickSuggestPrimaryMovies(
        query: String,
        safeMode: Boolean,
        lang: String = "en"
    ): List<MediaItem> = withTimeoutOrNull(3000L) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@withTimeoutOrNull emptyList()
        runCatching { movieBoxDirect.search(cleanQuery, 1, lang, safeMode) }.getOrDefault(emptyList())
    }.orEmpty()

    suspend fun quickSuggestSecondaryMovies(
        query: String,
        safeMode: Boolean
    ): List<MediaItem> = supervisorScope {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@supervisorScope emptyList()
        val hdHubDef = async {
            withTimeoutOrNull(2500L) {
                runCatching { hdHub4uDirect.search(cleanQuery, 1, safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mlbdDef = async {
            withTimeoutOrNull(3000L) {
                runCatching { movieLinkBdDirect.search(cleanQuery, 1, safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val ytDef = async {
            withTimeoutOrNull(2800L) {
                runCatching { youTubeFeed.searchYouTube(cleanQuery, maxResults = 6) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val hdHubRes = hdHubDef.await()
        val mlbdRes = mlbdDef.await()
        val ytRes = ytDef.await()
        val combined = if (isYouTubePriorityQuery(cleanQuery)) {
            ytRes + hdHubRes + mlbdRes
        } else {
            interleaveMultiSite(hdHubRes, mlbdRes) + ytRes.take(3)
        }
        combined.distinctBy { "${it.source.lowercase()}:${it.id}:${it.title.lowercase()}" }
    }

    suspend fun quickSuggestMovies(
        query: String,
        safeMode: Boolean,
        lang: String = "en"
    ): List<MediaItem> = supervisorScope {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@supervisorScope emptyList()
        val mbDef = async {
            withTimeoutOrNull(2800L) {
                runCatching { movieBoxDirect.search(cleanQuery, 1, lang, safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mlbdDef = async {
            withTimeoutOrNull(2800L) {
                runCatching { movieLinkBdDirect.search(cleanQuery, 1, safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val ytDef = async {
            withTimeoutOrNull(2600L) {
                runCatching { youTubeFeed.searchYouTube(cleanQuery, maxResults = 6) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mbList = mbDef.await()
        val mlbdList = mlbdDef.await()
        val ytMatched = ytDef.await()
        (interleaveDualSite(mbList, mlbdList) + ytMatched)
            .distinctBy { "${it.source.lowercase()}:${it.id}" }
    }

    suspend fun getHotSearch(safeMode: Boolean, lang: String = "en"): List<String> {
        if (!isApiKeyConfigured) {
            return movieBoxDirect.getHotSearch(lang, safeMode)
        }
        return runCatching {
            val (body, _) = getJson("/api/v1/hot-search")
            val list = CinePulseJsonParser.parseSuggestions(body, safeMode)
            list.ifEmpty { movieBoxDirect.getHotSearch(lang, safeMode) }
        }.getOrElse {
            movieBoxDirect.getHotSearch(lang, safeMode)
        }
    }

    fun buildInstantYouTubeDetail(item: MediaItem): MediaDetail = youTubeFeed.buildDetail(item)

    suspend fun fetchYouTubeRelated(item: MediaItem, maxResults: Int = 12): List<MediaItem> =
        withTimeoutOrNull(3500L) {
            runCatching { youTubeFeed.fetchRelated(item, maxResults = maxResults) }.getOrDefault(emptyList())
        }.orEmpty()

    suspend fun fetchYouTubeVideoExtras(
        item: MediaItem,
        maxComments: Int = 25
    ): YouTubeFeedClient.YouTubeVideoExtras? =
        withTimeoutOrNull(4500L) {
            val videoId = YouTubeFeedClient.extractRawVideoIdFromMedia(item)
            runCatching { youTubeFeed.fetchVideoExtras(videoId, maxComments = maxComments) }.getOrNull()
        }

    suspend fun getDetails(item: MediaItem, safeMode: Boolean, lang: String = "en"): MediaDetail =
        withContext(Dispatchers.Default) {
        if (item.source.equals("youtube", ignoreCase = true) || item.id.startsWith("yt_")) {
            val baseDetail = youTubeFeed.buildDetail(item)
            return@withContext supervisorScope {
                val relatedDef = async { fetchYouTubeRelated(item, maxResults = 12) }
                val extrasDef = async { fetchYouTubeVideoExtras(item, maxComments = 25) }
                val relatedYt = relatedDef.await()
                val extras = extrasDef.await()
                val mergedViews = baseDetail.item.viewCountText.ifBlank { extras?.viewCountText.orEmpty() }
                baseDetail.copy(
                    item = if (mergedViews != baseDetail.item.viewCountText) {
                        baseDetail.item.copy(viewCountText = mergedViews)
                    } else {
                        baseDetail.item
                    },
                    related = relatedYt,
                    comments = extras?.comments.orEmpty(),
                    totalCommentsCount = maxOf(extras?.totalCommentsCount ?: 0, extras?.comments?.size ?: 0)
                )
            }
        }
        supervisorScope {
        val cacheKey = "${item.source}:${item.id}:${item.title}:$lang"
        detailCache.getFresh(cacheKey)?.let { return@supervisorScope it }

        val isHdHub4uSource = item.source.equals("hdhub4u", ignoreCase = true) ||
            item.id.startsWith("hd4u_", ignoreCase = true) ||
            item.detailPath.contains("hdhub4u", ignoreCase = true)
        val isMovieLinkBdSource = !isHdHub4uSource && (
            item.source.equals("movielinkbd", ignoreCase = true) ||
                item.detailPath.contains("movielinkbd", ignoreCase = true) ||
                item.id.startsWith("mKs_", ignoreCase = true)
            )
        val isMovieBoxSource = !isMovieLinkBdSource && !isHdHub4uSource
        val hasNumericId = item.id.isNotBlank() && item.id.all(Char::isDigit)

        if (isHdHub4uSource) {
            val directHdDetail = runCatching { hdHub4uDirect.getDetails(item, safeMode) }
                .onFailure { err -> Log.w(TAG, "Direct HDHub4u getDetails failed: ${err.message}") }
                .getOrNull()
            if (directHdDetail != null) {
                val enriched = if (directHdDetail.cast.isEmpty() || directHdDetail.synopsis.isBlank() || (item.mediaType != MediaCategoryType.MOVIE && directHdDetail.seasons.isEmpty())) {
                    val cleanTarget = MovieBoxDirectClient.cleanSearchTitle(directHdDetail.item.title.ifBlank { item.title })
                    val mbMeta = if (cleanTarget.length >= 2) {
                        withTimeoutOrNull(2600L) {
                            runCatching {
                                val matched = movieBoxDirect.search(cleanTarget, 1, lang, safeMode)
                                    .firstOrNull { cand ->
                                        MovieBoxDirectClient.cleanSearchTitle(cand.title).equals(cleanTarget, ignoreCase = true)
                                    }
                                if (matched != null) movieBoxDirect.getDetails(matched, lang, safeMode) else null
                            }.getOrNull()
                        }
                    } else null
                    if (mbMeta != null) {
                        directHdDetail.copy(
                            item = directHdDetail.item.copy(
                                rating = directHdDetail.item.rating.ifBlank { mbMeta.item.rating },
                                genres = directHdDetail.item.genres.ifEmpty { mbMeta.item.genres },
                                description = directHdDetail.item.description.ifBlank { mbMeta.synopsis }
                            ),
                            synopsis = directHdDetail.synopsis.ifBlank { mbMeta.synopsis },
                            cast = directHdDetail.cast.ifEmpty { mbMeta.cast },
                            seasons = directHdDetail.seasons.ifEmpty { mbMeta.seasons },
                            seasonCount = maxOf(directHdDetail.seasonCount, mbMeta.seasonCount)
                        )
                    } else directHdDetail
                } else directHdDetail
                detailCache[cacheKey] = TimedCacheEntry(enriched, System.currentTimeMillis() + CACHE_TTL_MS)
                return@supervisorScope enriched
            }
        }

        if (isMovieLinkBdSource) {
            val directMlbdDetail = runCatching { movieLinkBdDirect.getDetails(item, safeMode) }
                .onFailure { err -> Log.w(TAG, "Direct MovieLinkBD getDetails failed: ${err.message}") }
                .getOrNull()
            if (directMlbdDetail != null) {
                val enriched = if (directMlbdDetail.cast.isEmpty() || directMlbdDetail.synopsis.isBlank()) {
                    val cleanTarget = MovieBoxDirectClient.cleanSearchTitle(
                        directMlbdDetail.item.title.ifBlank { item.title }
                    )
                    val mbMeta = if (cleanTarget.length >= 2) {
                        withTimeoutOrNull(2600L) {
                            runCatching {
                                val candidates = movieBoxDirect.search(cleanTarget, 1, lang, safeMode)
                                val matched = candidates.firstOrNull { cand ->
                                    MovieBoxDirectClient.cleanSearchTitle(cand.title)
                                        .equals(cleanTarget, ignoreCase = true)
                                } ?: candidates.firstOrNull { cand ->
                                    val cClean = MovieBoxDirectClient.cleanSearchTitle(cand.title)
                                    cClean.contains(cleanTarget, ignoreCase = true) ||
                                        cleanTarget.contains(cClean, ignoreCase = true)
                                }
                                if (matched != null) {
                                    movieBoxDirect.getDetails(matched, lang, safeMode)
                                } else {
                                    null
                                }
                            }.getOrNull()
                        }
                    } else {
                        null
                    }
                    if (mbMeta != null) {
                        directMlbdDetail.copy(
                            item = directMlbdDetail.item.copy(
                                rating = directMlbdDetail.item.rating.ifBlank { mbMeta.item.rating },
                                country = directMlbdDetail.item.country.ifBlank { mbMeta.item.country },
                                genres = directMlbdDetail.item.genres.ifEmpty { mbMeta.item.genres },
                                year = directMlbdDetail.item.year.ifBlank { mbMeta.item.year },
                                description = directMlbdDetail.item.description.ifBlank { mbMeta.synopsis }
                            ),
                            synopsis = directMlbdDetail.synopsis.ifBlank { mbMeta.synopsis },
                            cast = directMlbdDetail.cast.ifEmpty { mbMeta.cast }
                        )
                    } else {
                        directMlbdDetail
                    }
                } else {
                    directMlbdDetail
                }
                detailCache[cacheKey] = TimedCacheEntry(enriched, System.currentTimeMillis() + CACHE_TTL_MS)
                return@supervisorScope enriched
            }
        }

        if (isMovieBoxSource && hasNumericId) {
            val directDetail = runCatching { movieBoxDirect.getDetails(item, lang, safeMode) }.getOrNull()
            if (directDetail != null) {
                detailCache[cacheKey] = TimedCacheEntry(directDetail, System.currentTimeMillis() + CACHE_TTL_MS)
                return@supervisorScope directDetail
            }
        }

        if (!isApiKeyConfigured) {
            val fallback = if (hasNumericId && !isMovieLinkBdSource) {
                movieBoxDirect.getDetails(item, lang, safeMode)
            } else if (!isMovieLinkBdSource) {
                val cleanTarget = MovieBoxDirectClient.cleanSearchTitle(item.title)
                val found = movieBoxDirect.search(cleanTarget, 1, lang, safeMode)
                    .firstOrNull { cand ->
                        MovieBoxDirectClient.cleanSearchTitle(cand.title).equals(cleanTarget, ignoreCase = true)
                    }
                if (found != null) movieBoxDirect.getDetails(found, lang, safeMode) else MediaDetail(item = item)
            } else {
                MediaDetail(item = item)
            }
            detailCache[cacheKey] = TimedCacheEntry(fallback, System.currentTimeMillis() + CACHE_TTL_MS)
            return@supervisorScope fallback
        }

        val cleanTitle = MovieBoxDirectClient.cleanSearchTitle(item.title)
        val isMlbdItem = item.source.equals("movielinkbd", ignoreCase = true)
        val params = buildMap {
            if (item.id.isNotBlank() && !item.id.contains(" ")) {
                put("subjectId", item.id)
                if (isMlbdItem) put("id", item.id)
            }
            if (cleanTitle.isNotBlank() && (!hasNumericId || isMlbdItem)) {
                put("title", cleanTitle)
            }
            if (item.detailPath.isNotBlank()) {
                put("detailPath", item.detailPath)
                if (item.detailPath.startsWith("http", ignoreCase = true) || item.detailPath.startsWith("/")) {
                    put("url", item.detailPath)
                }
            }
            if (item.source.isNotBlank()) put("source", item.source)
        }
        val detailDeferred = async {
            val primaryDetail = runCatching {
                val (body, _) = getJson("/api/v1/details", params)
                CinePulseJsonParser.parseMediaDetail(body, item)
            }.getOrNull()
            if (primaryDetail != null) return@async primaryDetail
            if (isMlbdItem && cleanTitle.isNotBlank()) {
                runCatching {
                    val (body, _) = getJson(
                        "/api/v1/details",
                        buildMap {
                            put("title", cleanTitle)
                            if (item.detailPath.isNotBlank()) put("detailPath", item.detailPath)
                            put("source", "all")
                        }
                    )
                    CinePulseJsonParser.parseMediaDetail(body, item)
                }.getOrNull()
            } else {
                null
            }
        }
        val relatedDeferred = async {
            if (item.id.isNotBlank()) runCatching { getRelated(item.id, safeMode) }.getOrDefault(emptyList())
            else emptyList()
        }
        val commentsDeferred = async {
            if (item.id.isNotBlank()) runCatching { getCommentsWithTotal(item.id, item.detailPath) }.getOrDefault(emptyList<CommentItem>() to 0)
            else emptyList<CommentItem>() to 0
        }

        val dubsDeferred = async {
            if (!isMovieLinkBdSource && item.title.isNotBlank()) {
                runCatching { movieBoxDirect.discoverSiblingDubs(item, lang, safeMode) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }

        val workerDetail = detailDeferred.await()
        if (workerDetail != null) {
            val withSeasons = if (
                !isMovieLinkBdSource &&
                hasNumericId &&
                item.mediaType != MediaCategoryType.MOVIE &&
                workerDetail.seasons.isEmpty()
            ) {
                val probed = runCatching {
                    movieBoxDirect.probePlaySeasons(
                        subjectId = item.id,
                        detailPath = workerDetail.item.detailPath.ifBlank { item.detailPath },
                        lang = lang,
                        titleHint = item.title,
                        maxSeHint = item.maxSeasonHint,
                        maxEpHint = item.maxEpisodeHint
                    )
                }.getOrDefault(emptyList())
                if (probed.isNotEmpty()) {
                    workerDetail.copy(seasons = probed, seasonCount = probed.size)
                } else {
                    workerDetail
                }
            } else {
                workerDetail
            }
            val resolvedDubs = if (withSeasons.dubs.size > 1) {
                withSeasons.dubs
            } else {
                dubsDeferred.await().ifEmpty { withSeasons.dubs }
            }
            val baseWorkerDetail = withSeasons.copy(dubs = resolvedDubs)
            val decoratedStreams = if (baseWorkerDetail.streams.isNotEmpty() && isMovieBoxSource) {
                MovieBoxDirectClient.attachPlaybackHeaders(baseWorkerDetail.streams, baseWorkerDetail.item.id, baseWorkerDetail.item.detailPath)
            } else {
                baseWorkerDetail.streams
            }
            val (commentsList, commentsTotal) = commentsDeferred.await()

            val full = baseWorkerDetail.copy(
                streams = decoratedStreams,
                related = relatedDeferred.await(),
                comments = commentsList,
                totalCommentsCount = maxOf(commentsTotal, commentsList.size)
            )
            detailCache[cacheKey] = TimedCacheEntry(full, System.currentTimeMillis() + CACHE_TTL_MS)
            return@supervisorScope full
        }

        // Failover to Direct MovieBox if Worker returned HTTP 502 / error
        val directFallback = if (hasNumericId) {
            runCatching { movieBoxDirect.getDetails(item, lang, safeMode) }.getOrNull()
        } else if (!isMovieLinkBdSource) {
            runCatching {
                val cleanTarget = MovieBoxDirectClient.cleanSearchTitle(item.title)
                val candidates = movieBoxDirect.search(cleanTarget, 1, lang, safeMode)
                val found = candidates.firstOrNull { cand ->
                    val cClean = MovieBoxDirectClient.cleanSearchTitle(cand.title)
                    cClean.equals(cleanTarget, ignoreCase = true)
                }
                if (found != null) movieBoxDirect.getDetails(found, lang, safeMode) else null
            }.getOrNull()
        } else {
            null
        }

        val resolved = if (directFallback != null) {
            val (extraComments, extraTotal) = commentsDeferred.await()
            val mergedComments = (directFallback.comments + extraComments)
                .distinctBy { "${it.author.lowercase()}|${it.text.take(64).lowercase()}" }
            directFallback.copy(
                comments = mergedComments,
                totalCommentsCount = maxOf(directFallback.totalCommentsCount, extraTotal, mergedComments.size)
            )
        } else {
            val (commentsList, commentsTotal) = commentsDeferred.await()
            MediaDetail(
                item = item,
                related = relatedDeferred.await(),
                comments = commentsList,
                totalCommentsCount = maxOf(commentsTotal, commentsList.size)
            )
        }
        detailCache[cacheKey] = TimedCacheEntry(resolved, System.currentTimeMillis() + CACHE_TTL_MS)
        resolved
        }
    }

    /**
     * Turbo Dual-Source Stream Resolver (MovieBox + MovieLinkBD):
     * - 3-minute in-memory stream cache for instant 0ms episode revisits
     * - Zero blocking pre-flight probe wall — hands verified streams straight to ExoPlayer for MovieBox-grade startup
     * - Full header preservation for BOTH MovieBox CDN and MovieLinkBD / Worker Proxy streams
     */
    suspend fun getStreams(
        item: MediaItem,
        isMovie: Boolean,
        season: Int,
        episode: Int,
        lang: String = "en",
        forceRefresh: Boolean = false
    ): Pair<List<StreamOption>, List<CaptionTrack>> = withContext(Dispatchers.Default) {
        if (item.source.equals("youtube", ignoreCase = true) || item.id.startsWith("yt_")) {
            return@withContext youTubeFeed.buildStreams(item) to emptyList()
        }
        supervisorScope {
        val effectiveSe = if (isMovie) 0 else season.coerceAtLeast(1)
        val effectiveEp = if (isMovie) 0 else episode.coerceAtLeast(1)
        val isHdHub4uItem = item.source.equals("hdhub4u", ignoreCase = true) ||
            item.id.startsWith("hd4u_", ignoreCase = true) ||
            item.detailPath.contains("hdhub4u", ignoreCase = true)
        val isMovieLinkBdItem = !isHdHub4uItem && item.source.equals("movielinkbd", ignoreCase = true)
        val isMovieBoxItem = !isMovieLinkBdItem && !isHdHub4uItem
        val hasDirectId = item.id.isNotBlank() && item.id.all(Char::isDigit)

        val streamCacheKey = "${item.source}:${item.id}:${item.title}:$effectiveSe:$effectiveEp:$lang"
        if (!forceRefresh) {
            streamCache.getFresh(streamCacheKey)?.let { return@supervisorScope it }
        }

        fun decorateStream(option: StreamOption): StreamOption {
            val headers = LinkedHashMap<String, String>()
            val isWorkerUrl = option.url.startsWith(BASE_URL)
            val isHakunaUrl = option.url.contains("hakunaymatata.com", ignoreCase = true) ||
                option.url.contains("aoneroom.com", ignoreCase = true)

            if (isWorkerUrl && isApiKeyConfigured) {
                headers["x-api-key"] = activeApiKey
                headers["User-Agent"] = MovieBoxDirectClient.CHROME_USER_AGENT
                headers.putAll(option.headers)
                return option.copy(headers = headers)
            }
            if (isHakunaUrl || (isMovieBoxItem && option.headers["Referer"].isNullOrBlank())) {
                headers["User-Agent"] = MovieBoxDirectClient.CHROME_USER_AGENT
                headers["Referer"] = MovieBoxDirectClient.DEFAULT_REFERER
                headers.putAll(MovieBoxDirectClient.CHROME_VIDEO_HEADERS)
                option.headers.forEach { (k, v) ->
                    val isBlockedRef = k.equals("Referer", ignoreCase = true) && (
                        v.contains("fmoviesunblocked", ignoreCase = true) ||
                            v.contains("aoneroom.com", ignoreCase = true) ||
                            v.contains("moviebox.ph", ignoreCase = true)
                        )
                    if (!k.equals("Origin", ignoreCase = true) && !isBlockedRef && v.isNotBlank()) {
                        headers[k] = v
                    }
                }
                return option.copy(headers = headers)
            }
            // MovieLinkBD or 3rd-party direct CDN stream: preserve its exact headers + clean Chrome UA
            headers["User-Agent"] = MovieBoxDirectClient.CHROME_USER_AGENT
            option.headers.forEach { (k, v) ->
                if (v.isNotBlank()) headers[k] = v
            }
            return option.copy(headers = headers)
        }

        val cleanTitle = MovieBoxDirectClient.cleanSearchTitle(item.title)

        // Launch Direct MovieBox and CinePulse Worker (MovieLinkBD + Proxy) concurrently!
        val directDeferred = async {
            if (isMovieBoxItem && hasDirectId) {
                val primary = runCatching {
                    movieBoxDirect.getStreams(item.id, item.detailPath, effectiveSe, effectiveEp, lang)
                }.getOrNull()
                if (primary != null && primary.first.isNotEmpty()) return@async primary

                if (effectiveSe == 0 || (effectiveSe == 1 && effectiveEp == 1)) {
                    val altSe = if (effectiveSe == 0) 1 else 0
                    val altEp = if (effectiveEp == 0) 1 else 0
                    runCatching {
                        movieBoxDirect.getStreams(item.id, item.detailPath, altSe, altEp, lang)
                    }.getOrNull()
                } else {
                    null
                }
            } else {
                null
            }
        }

        val workerDeferred = async {
            if (!isApiKeyConfigured) return@async null
            val mergedWorkerStreams = mutableListOf<StreamOption>()
            val mergedWorkerCaptions = mutableListOf<CaptionTrack>()

            val queries = buildList {
                if (isMovieLinkBdItem) {
                    // Site 2 (MovieLinkBD) primary stream query (supports full URL, /series/mKs_... detailPath, slug id, or title)
                    if (cleanTitle.isNotBlank() || item.id.isNotBlank() || item.detailPath.isNotBlank()) {
                        add(
                            buildMap {
                                if (cleanTitle.isNotBlank()) put("title", cleanTitle)
                                if (item.id.isNotBlank() && !item.id.contains(" ")) {
                                    put("subjectId", item.id)
                                    put("id", item.id)
                                }
                                if (item.detailPath.isNotBlank()) {
                                    put("detailPath", item.detailPath)
                                    if (item.detailPath.startsWith("http", ignoreCase = true) || item.detailPath.startsWith("/")) {
                                        put("url", item.detailPath)
                                    }
                                }
                                if (!isMovie) {
                                    put("se", effectiveSe.toString())
                                    put("ep", effectiveEp.toString())
                                }
                                put("source", "movielinkbd")
                            }
                        )
                        if (item.detailPath.isNotBlank()) {
                            add(
                                buildMap {
                                    put("detailPath", item.detailPath)
                                    if (item.detailPath.startsWith("http", ignoreCase = true) || item.detailPath.startsWith("/")) {
                                        put("url", item.detailPath)
                                    }
                                    if (!isMovie) {
                                        put("se", effectiveSe.toString())
                                        put("ep", effectiveEp.toString())
                                    }
                                    put("source", "movielinkbd")
                                }
                            )
                        }
                        if (cleanTitle.isNotBlank()) {
                            add(
                                buildMap {
                                    put("title", cleanTitle)
                                    if (!isMovie) {
                                        put("se", effectiveSe.toString())
                                        put("ep", effectiveEp.toString())
                                    }
                                    put("source", "all")
                                }
                            )
                        }
                    }
                } else {
                    // MovieBox item: also fetch Worker proxy + MovieLinkBD mirrors in parallel
                    if (hasDirectId) {
                        add(
                            buildMap {
                                put("subjectId", item.id)
                                if (item.detailPath.isNotBlank()) put("detailPath", item.detailPath)
                                put("se", effectiveSe.toString())
                                put("ep", effectiveEp.toString())
                                put("source", "all")
                            }
                        )
                    } else if (cleanTitle.isNotBlank()) {
                        add(
                            buildMap {
                                put("title", cleanTitle)
                                if (!isMovie) {
                                    put("se", effectiveSe.toString())
                                    put("ep", effectiveEp.toString())
                                }
                                put("source", "all")
                            }
                        )
                    }
                }
            }

            for (params in queries) {
                val parsed = runCatching {
                    val (body, _) = getJson("/api/v1/stream", params)
                    CinePulseJsonParser.parseStreams(body, BASE_URL)
                }.getOrNull()
                if (parsed != null && parsed.first.isNotEmpty()) {
                    val labeled = parsed.first.map { opt ->
                        val cleanLbl = com.example.data.model.BrandSanitizer.cleanStreamLabel(
                            raw = opt.label,
                            quality = opt.quality,
                            format = opt.format
                        )
                        decorateStream(opt.copy(label = cleanLbl))
                    }
                    mergedWorkerStreams.addAll(labeled)
                    mergedWorkerCaptions.addAll(parsed.second)
                    break
                }
            }

            if (mergedWorkerStreams.isNotEmpty()) {
                mergedWorkerStreams to mergedWorkerCaptions
            } else {
                null
            }
        }

        val directMlbdStreamDeferred = async {
            if (isMovieLinkBdItem || item.id.startsWith("mKs_", ignoreCase = true)) {
                runCatching {
                    movieLinkBdDirect.getStreams(item, isMovie, effectiveSe, effectiveEp)
                }.onFailure { err ->
                    Log.w(TAG, "Direct MovieLinkBD getStreams failed: ${err.message}")
                }.getOrNull()
            } else {
                null
            }
        }

        val collectedStreams = mutableListOf<StreamOption>()
        val collectedCaptions = mutableListOf<CaptionTrack>()

        if (isHdHub4uItem) {
            // Direct HDHub4u 4K (2160p / 1080p / 720p / 480p) Cloudflare R2 / PixelDrain stream extraction
            runCatching {
                hdHub4uDirect.getStreams(item, isMovie, effectiveSe, effectiveEp)
            }.onFailure { err ->
                Log.w(TAG, "Direct HDHub4u getStreams failed: ${err.message}")
            }.getOrNull()?.let { (s, c) ->
                collectedStreams.addAll(s.map(::decorateStream))
                collectedCaptions.addAll(c)
            }
            // Smart cross-source fallback to MovieBox / MovieLinkBD if an HDHub4u title only has shortener links
            if (collectedStreams.isEmpty() && cleanTitle.length >= 2) {
                val mbFallback = runCatching {
                    val matched = movieBoxDirect.search(cleanTitle, 1, lang, safeMode = true)
                        .firstOrNull { it.id.all(Char::isDigit) }
                    if (matched != null) {
                        movieBoxDirect.getStreams(matched.id, matched.detailPath, effectiveSe, effectiveEp, lang)
                    } else null
                }.getOrNull()
                if (mbFallback != null && mbFallback.first.isNotEmpty()) {
                    collectedStreams.addAll(mbFallback.first.map(::decorateStream))
                    collectedCaptions.addAll(mbFallback.second)
                } else {
                    val mlbdMatch = runCatching {
                        movieLinkBdDirect.search(cleanTitle, 1, safeMode = true).firstOrNull()
                    }.getOrNull()
                    if (mlbdMatch != null) {
                        runCatching {
                            movieLinkBdDirect.getStreams(mlbdMatch, isMovie, effectiveSe, effectiveEp)
                        }.getOrNull()?.let { (s, c) ->
                            collectedStreams.addAll(s.map(::decorateStream))
                            collectedCaptions.addAll(c)
                        }
                    }
                }
            }
        } else if (isMovieLinkBdItem) {
            // For MovieLinkBD titles: use Direct MovieLinkBD MP4/HLS streams first (instant & zero key!), merge Worker if available
            directMlbdStreamDeferred.await()?.let { (s, c) ->
                collectedStreams.addAll(s.map(::decorateStream))
                collectedCaptions.addAll(c)
            }
            val workerRes = if (collectedStreams.isNotEmpty()) {
                withTimeoutOrNull(150L) { workerDeferred.await() }
            } else {
                workerDeferred.await()
            }
            workerRes?.let { (s, c) ->
                collectedStreams.addAll(s)
                collectedCaptions.addAll(c)
            }
            // Cross-match on MovieBox Direct ONLY if MLBD returned nothing so user still gets instant playback!
            if (collectedStreams.isEmpty() && cleanTitle.length >= 2) {
                val matched = runCatching {
                    movieBoxDirect.search(cleanTitle, 1, lang, safeMode = true)
                }.getOrDefault(emptyList())
                    .firstOrNull { it.id.all(Char::isDigit) }
                if (matched != null) {
                    runCatching {
                        movieBoxDirect.getStreams(matched.id, matched.detailPath, effectiveSe, effectiveEp, lang)
                    }.getOrNull()?.let { fallbackPlay ->
                        collectedStreams.addAll(fallbackPlay.first.map(::decorateStream))
                        collectedCaptions.addAll(fallbackPlay.second)
                    }
                }
            }
        } else {
            // For MovieBox titles: Direct MovieBox responds in ~300ms — NEVER block it waiting 8s for Worker!
            val directRes = directDeferred.await()
            if (directRes != null) {
                collectedStreams.addAll(directRes.first.map(::decorateStream))
                collectedCaptions.addAll(directRes.second)
            }
            val workerRes = if (collectedStreams.isNotEmpty()) {
                withTimeoutOrNull(150L) { workerDeferred.await() }
            } else {
                workerDeferred.await()
            }
            if (workerRes != null) {
                collectedStreams.addAll(workerRes.first)
                collectedCaptions.addAll(workerRes.second)
            }

            // Cross-match clean title on Direct MovieBox if still empty
            if (collectedStreams.isEmpty() && cleanTitle.length >= 2) {
                val matched = runCatching {
                    movieBoxDirect.search(cleanTitle, 1, lang, safeMode = true)
                }.getOrDefault(emptyList())
                    .firstOrNull { it.id.all(Char::isDigit) && it.id != item.id }
                if (matched != null) {
                    runCatching {
                        movieBoxDirect.getStreams(matched.id, matched.detailPath, effectiveSe, effectiveEp, lang)
                    }.getOrNull()?.let { fallbackPlay ->
                        collectedStreams.addAll(fallbackPlay.first.map(::decorateStream))
                        collectedCaptions.addAll(fallbackPlay.second)
                    }
                }
            }

            // Music / Jukebox / Song / Natok fallback to YouTube HD stream when MovieBox has no MP4 file
            val looksMusicOrYouTubeResolvable = isYouTubePriorityQuery(item.title) ||
                item.genres.any { g ->
                    val gl = g.lowercase()
                    "music" in gl || "pop" in gl || "song" in gl || "natok" in gl
                }
            if (collectedStreams.isEmpty() && looksMusicOrYouTubeResolvable && cleanTitle.length >= 2) {
                val ytSafeQuery = cleanTitle
                    .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .split(" ")
                    .filter { it.length >= 2 }
                    .take(7)
                    .joinToString(" ")
                    .ifBlank { cleanTitle }
                val ytFallback = withTimeoutOrNull(3200L) {
                    runCatching { youTubeFeed.searchYouTube(ytSafeQuery, maxResults = 3, page = 1) }
                        .getOrDefault(emptyList())
                        .firstOrNull()
                }
                if (ytFallback != null) {
                    collectedStreams.addAll(youTubeFeed.buildStreams(ytFallback))
                }
            }
            // If MovieBox only returned low quality (< 1080p, e.g. 480p/360p or 720p),
            // automatically pull & merge matching 1080p / 4K / 720p streams from Direct HDHub4u & MovieLinkBD!
            fun streamHeightOf(opt: StreamOption): Int {
                val t = "${opt.quality} ${opt.label}".lowercase()
                return Regex("(\\d{3,4})").find(opt.quality)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: when {
                        "4k" in t || "2160" in t || "uhd" in t -> 2160
                        "1440" in t || "2k" in t -> 1440
                        "1080" in t || "fhd" in t -> 1080
                        "720" in t -> 720
                        "480" in t -> 480
                        "360" in t -> 360
                        else -> 720
                    }
            }
            fun canonicalMatchKey(raw: String): String =
                MovieBoxDirectClient.cleanSearchTitle(raw)
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), " ")
                    .trim()

            val bestMbHeight = collectedStreams.maxOfOrNull(::streamHeightOf) ?: 0
            if (bestMbHeight in 1..999 && cleanTitle.length >= 2 && !looksMusicOrYouTubeResolvable) {
                val targetKey = canonicalMatchKey(item.title)
                if (targetKey.length >= 2) {
                    val hdUpDef = async {
                        withTimeoutOrNull(5000L) {
                            runCatching {
                                val hit = hdHub4uDirect.search(cleanTitle, 1, safeMode = true).firstOrNull { h ->
                                    val hk = canonicalMatchKey(h.title)
                                    hk == targetKey || (hk.isNotBlank() && (hk.contains(targetKey) || targetKey.contains(hk)))
                                } ?: return@runCatching null
                                hdHub4uDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                            }.getOrNull()
                        }
                    }
                    val mlUpDef = async {
                        withTimeoutOrNull(5000L) {
                            runCatching {
                                val hit = movieLinkBdDirect.search(cleanTitle, 1, safeMode = true).firstOrNull { h ->
                                    val hk = canonicalMatchKey(h.title)
                                    hk == targetKey || (hk.isNotBlank() && (hk.contains(targetKey) || targetKey.contains(hk)))
                                } ?: return@runCatching null
                                movieLinkBdDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                            }.getOrNull()
                        }
                    }
                    hdUpDef.await()?.let { (s, c) ->
                        val hdOnly = s.filter { streamHeightOf(it) >= 720 }.map(::decorateStream)
                        if (hdOnly.isNotEmpty()) {
                            collectedStreams.addAll(hdOnly)
                            collectedCaptions.addAll(c)
                        }
                    }
                    mlUpDef.await()?.let { (s, c) ->
                        val hdOnly = s.filter { streamHeightOf(it) >= 720 }.map(::decorateStream)
                        if (hdOnly.isNotEmpty()) {
                            collectedStreams.addAll(hdOnly)
                            collectedCaptions.addAll(c)
                        }
                    }
                }
            }
        }

        // Cinema-grade 4K -> 1080p -> 720p quality ranking (prefers true 4K 2160p & Full HD 1080p first)
        fun highQualityScore(option: StreamOption): Int {
            val qLower = "${option.quality} ${option.label}".lowercase()
            val res = Regex("(\\d{3,4})").find(option.quality)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: when {
                    "4k" in qLower || "2160" in qLower || "uhd" in qLower -> 2160
                    "1440" in qLower || "2k" in qLower -> 1440
                    "1080" in qLower || "fhd" in qLower -> 1080
                    "720" in qLower -> 720
                    "480" in qLower -> 480
                    "360" in qLower -> 360
                    else -> 720
                }
            val qualityScore = when {
                res >= 2160 -> 540     // 4K Ultra HD: sharpest cinema master
                res >= 1440 -> 470     // 2K QHD
                res >= 1000 -> 420     // 1080p Full HD: crisp default when 4K is unavailable
                res in 700..760 -> 320 // 720p HD
                res in 460..560 -> 220 // 480p SD
                res in 300..400 -> 140 // 360p data saver
                else -> 280
            }
            val formatBonus = when {
                option.format.equals("DASH", ignoreCase = true) && "hevc" in qLower -> 18
                option.format.equals("HLS", ignoreCase = true) -> 12
                else -> 8
            }
            val sourceBonus = when {
                isMovieLinkBdItem && !option.url.contains("hakunaymatata", ignoreCase = true) -> 90
                !isMovieLinkBdItem && option.url.contains("hakunaymatata", ignoreCase = true) -> 70
                option.url.startsWith(BASE_URL) -> 60
                else -> 40
            }
            return qualityScore + formatBonus + sourceBonus
        }

        val rankedStreams = collectedStreams
            .distinctBy { it.url }
            .sortedByDescending { highQualityScore(it) }
        // Auto-enrich missing or non-Bangla subtitles from free OpenSubtitles v3 + REST (quick 3s cap, zero startup stall)
        val hasRealBangla = collectedCaptions.any { BanglaSubtitleEngine.isBengaliTrack(it) }
        if ((collectedCaptions.isEmpty() || !hasRealBangla) && cleanTitle.length >= 2) {
            val onlineSubs = withTimeoutOrNull(3000L) {
                runCatching {
                    BanglaSubtitleEngine.fetchOnlineSubtitles(
                        title = cleanTitle,
                        year = item.year,
                        isMovie = isMovie,
                        season = effectiveSe,
                        episode = effectiveEp
                    )
                }.getOrDefault(emptyList())
            }.orEmpty()
            if (onlineSubs.isNotEmpty()) {
                collectedCaptions.addAll(onlineSubs)
            }
        }
        val dedupedCaptions = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(collectedCaptions)

        val result = rankedStreams to dedupedCaptions
        if (rankedStreams.isNotEmpty()) {
            streamCache[streamCacheKey] = TimedCacheEntry(result, System.currentTimeMillis() + CACHE_TTL_MS)
        }
        result
        }
    }

    suspend fun getCaptions(subjectId: String, streamId: String, detailPath: String = "movie"): List<CaptionTrack> {
        val direct = runCatching { movieBoxDirect.getCaptions(subjectId, streamId, detailPath) }
            .getOrDefault(emptyList())
        if (direct.isNotEmpty()) return BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(direct)
        if (!isApiKeyConfigured) return emptyList()
        val (body, _) = getJson(
            "/api/v1/captions",
            mapOf("subjectId" to subjectId, "streamId" to streamId)
        )
        return BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(CinePulseJsonParser.parseCaptions(body))
    }

    /**
     * When a title (for example from MovieLinkBD) exposes streams with zero subtitle tracks,
     * cross-matches the clean title on MovieBox Direct to pull matching SRT/VTT captions.
     */
    suspend fun findCrossSourceCaptionsByTitle(
        rawTitle: String,
        isMovie: Boolean,
        season: Int,
        episode: Int,
        lang: String = "en"
    ): List<CaptionTrack> = withContext(Dispatchers.Default) {
        val cleanTitle = MovieBoxDirectClient.cleanSearchTitle(rawTitle)
        if (cleanTitle.length < 2) return@withContext emptyList()
        val candidates = runCatching {
            withTimeoutOrNull(3000L) {
                movieBoxDirect.search(cleanTitle, 1, lang, safeMode = true)
            }.orEmpty()
        }.getOrDefault(emptyList())
            .filter { it.id.all(Char::isDigit) }
            .take(3)

        if (candidates.isEmpty()) return@withContext emptyList()

        val se = if (isMovie) 0 else season.coerceAtLeast(1)
        val ep = if (isMovie) 0 else episode.coerceAtLeast(1)

        for (matched in candidates) {
            val pair = runCatching {
                withTimeoutOrNull(2800L) {
                    movieBoxDirect.getStreams(matched.id, matched.detailPath, se, ep, lang)
                }
            }.getOrNull() ?: continue

            val directCaps = pair.second.ifEmpty {
                val streamId = pair.first.firstOrNull { !it.id.startsWith("stream_") }?.id.orEmpty()
                if (streamId.isNotBlank()) {
                    runCatching { movieBoxDirect.getCaptions(matched.id, streamId, matched.detailPath) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            }
            if (directCaps.isNotEmpty()) {
                return@withContext BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(directCaps)
            }
        }
        emptyList()
    }

    /**
     * Resolves missing subtitles (including cross-source MovieBox caption lookup for MLBD titles)
     * and generates cached Bengali (বাংলা Auto) WebVTT subtitles if upstream lacks verified Bengali.
     */
    suspend fun ensureBanglaCaptions(
        item: MediaItem,
        season: Int,
        episode: Int,
        isMovie: Boolean,
        existingCaptions: List<CaptionTrack>,
        firstStreamId: String = ""
    ): List<CaptionTrack> = ensureBanglaCaptionsDetailed(
        item = item,
        season = season,
        episode = episode,
        isMovie = isMovie,
        existingCaptions = existingCaptions,
        firstStreamId = firstStreamId
    ).captions

    suspend fun ensureBanglaCaptionsDetailed(
        item: MediaItem,
        season: Int,
        episode: Int,
        isMovie: Boolean,
        existingCaptions: List<CaptionTrack>,
        firstStreamId: String = ""
    ): BanglaSubtitleResult {
        var working = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(existingCaptions)
        if (working.isEmpty() && firstStreamId.isNotBlank() && item.id.isNotBlank()) {
            working = runCatching {
                getCaptions(item.id, firstStreamId, item.detailPath)
            }.getOrDefault(emptyList())
        }
        if (working.isEmpty() && item.title.isNotBlank()) {
            working = runCatching {
                findCrossSourceCaptionsByTitle(item.title, isMovie, season, episode)
            }.getOrDefault(emptyList())
        }
        if (working.isEmpty()) {
            return BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "No subtitle source found for this title"
            )
        }
        val dir = cacheDir ?: return BanglaSubtitleResult(
            captions = working,
            banglaTrack = BanglaSubtitleEngine.pickPreferredBanglaTrack(working),
            translatedSuccess = false
        )
        return runCatching {
            BanglaSubtitleEngine.ensureBanglaSubtitleDetailed(
                cacheDir = dir,
                captions = working,
                mediaTitle = item.title,
                season = season,
                episode = episode
            )
        }.getOrElse { err ->
            BanglaSubtitleResult(
                captions = working,
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = err.localizedMessage
            )
        }
    }

    suspend fun getRelated(subjectId: String, safeMode: Boolean): List<MediaItem> {
        if (subjectId.startsWith("yt_")) {
            val (natoks, music) = runCatching { youTubeFeed.fetchFeeds() }.getOrDefault(emptyList<MediaItem>() to emptyList())
            val isMusic = music.any { it.id == subjectId }
            return (if (isMusic) music else natoks).filterNot { it.id == subjectId }.take(12)
        }
        if (subjectId.all(Char::isDigit)) {
            val direct = runCatching { movieBoxDirect.getRelated(subjectId, safeMode) }.getOrDefault(emptyList())
            if (direct.isNotEmpty()) return direct
        }
        if (!isApiKeyConfigured) return emptyList()
        val (body, _) = getJson("/api/v1/related", mapOf("subjectId" to subjectId))
        return CinePulseJsonParser.parseMediaList(body, safeMode)
    }

    suspend fun getComments(subjectId: String): List<CommentItem> =
        getCommentsWithTotal(subjectId).first

    suspend fun getCommentsWithTotal(
        subjectId: String,
        detailPath: String = "movie"
    ): Pair<List<CommentItem>, Int> = supervisorScope {
        if (subjectId.startsWith("yt_")) {
            return@supervisorScope emptyList<CommentItem>() to 0
        }
        val directDeferred = async {
            if (subjectId.all(Char::isDigit)) {
                runCatching { movieBoxDirect.getCommentsWithTotal(subjectId, detailPath) }
                    .getOrDefault(emptyList<CommentItem>() to 0)
            } else {
                emptyList<CommentItem>() to 0
            }
        }
        val workerDeferred = async {
            if (isApiKeyConfigured) {
                runCatching {
                    val (body, _) = getJson("/api/v1/comments", mapOf("subjectId" to subjectId))
                    CinePulseJsonParser.parseCommentsWithTotal(body)
                }.getOrDefault(emptyList<CommentItem>() to 0)
            } else {
                emptyList<CommentItem>() to 0
            }
        }

        val directRes = withTimeoutOrNull(4500L) { directDeferred.await() } ?: (emptyList<CommentItem>() to 0)
        val workerRes = withTimeoutOrNull(2500L) { workerDeferred.await() } ?: (emptyList<CommentItem>() to 0)
        val merged = (directRes.first + workerRes.first)
            .distinctBy { "${it.author.lowercase()}|${it.text.take(64).lowercase()}" }
        val total = maxOf(directRes.second, workerRes.second, merged.size)
        merged to total
    }

    suspend fun getStaffDetail(member: CastMember, safeMode: Boolean): StaffDetail {
        val hasDirectStaffId = member.id.isNotBlank() && !member.id.startsWith("cast_")
        if (hasDirectStaffId && member.id.all(Char::isDigit)) {
            val directStaff = runCatching { movieBoxDirect.getStaffDetail(member, safeMode) }.getOrNull()
            if (directStaff != null && (directStaff.works.isNotEmpty() || directStaff.bio.isNotBlank())) {
                return directStaff
            }
        }
        if (isApiKeyConfigured && hasDirectStaffId) {
            val workerStaff = runCatching {
                val (body, _) = getJson("/api/v1/staff", mapOf("staffId" to member.id))
                CinePulseJsonParser.parseStaffDetail(body, member, safeMode)
            }.getOrNull()
            if (workerStaff != null && (workerStaff.works.isNotEmpty() || workerStaff.bio.isNotBlank())) {
                return workerStaff
            }
        }
        val works = runCatching {
            search(member.name, 1, ContentSource.ALL, safeMode)
        }.getOrDefault(emptyList())
        return StaffDetail(member = member, works = works)
    }

    suspend fun getStatus(): ApiStatusInfo {
        val workerStatus = if (isApiKeyConfigured) {
            runCatching {
                val (body, latency) = getJson("/api/v1/status")
                val status = CinePulseJsonParser.parseStatus(body, latency)
                status.copy(statusText = "CineNova Cloud • ${status.statusText}")
            }.getOrNull()
        } else {
            null
        }
        return workerStatus ?: movieBoxDirect.ping().copy(
            statusText = "Multi-Server Direct Engine Active"
        )
    }
}
