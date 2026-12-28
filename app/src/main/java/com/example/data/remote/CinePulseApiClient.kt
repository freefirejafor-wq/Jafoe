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
import com.example.data.model.canonicalDedupeKey
import com.example.data.model.deduplicateByCanonicalTitle
import com.example.data.model.extractReleaseYear
import com.example.data.model.isUnreleasedOrUpcoming
import com.example.data.model.releaseDateSortKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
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
 * Cinedor Direct Multi-Server Engine:
 * - Parallel async fetching across Direct MovieBox, MovieLinkBD, HDHub4u 4K & YouTube
 * - 3-minute in-memory TTL cache for instant tab switches and revisits
 * - Warm HTTP/2 connection pooling via CineNovaNetworkEngine
 */
class CinePulseApiClient(
    private val movieBoxDirect: MovieBoxDirectClient = MovieBoxDirectClient(),
    private val movieLinkBdDirect: MovieLinkBdDirectClient = MovieLinkBdDirectClient(),
    private val cacheDir: File? = null,
    private val youTubeFeed: YouTubeFeedClient = YouTubeFeedClient(),
    private val hdHub4uDirect: HdHub4uDirectClient = HdHub4uDirectClient(),
    private val myFlixBdDirect: MyFlixBdDirectClient = MyFlixBdDirectClient(hdHub4uDirect)
) {
    companion object {
        private const val TAG = "CinedorHybrid"
        private const val CACHE_TTL_MS = 180_000L
        private const val DISK_HOME_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
        private const val MAX_MEMORY_CACHE_ENTRIES = 160
        private val CROSS_SOURCE_BRACKET_RE = Regex("""\[[^\]]*]""")
        private val CROSS_SOURCE_PAREN_RE = Regex("""\([^)]*\)""")
        private val CROSS_SOURCE_YEAR_RE = Regex("""\b(19\d{2}|20\d{2})\b""")
        private val CROSS_SOURCE_TAG_RE = Regex(
            """(?i)\b(?:tagalog|filipino|hindi|bengali|bangla|tamil|telugu|malayalam|kannada|english|korean|japanese|spanish|dual\s*audio|multi\s*audio|dubbed|dub|subbed|sub|uncut|uncensored|vivamax|18\+|hd|fhd|uhd|4k|2160p|1080p|720p|480p|web-?dl|webrip|bluray|hq)\b"""
        )
        private val CROSS_SOURCE_SPACE_RE = Regex("""\s+""")

        /**
         * Strips bracketed/parenthesized language & edition tags (e.g. "(Tagalog)", "(Hindi Dubbed)", "2026")
         * while preserving non-Latin scripts so cross-source search & matching succeed for international/18+ titles.
         */
        internal fun cleanCrossSourceTitle(rawTitle: String): String {
            var cleaned = rawTitle
                .replace(CROSS_SOURCE_BRACKET_RE, " ")
                .replace(CROSS_SOURCE_PAREN_RE, " ")
                .replace(CROSS_SOURCE_YEAR_RE, " ")
                .replace(CROSS_SOURCE_TAG_RE, " ")
                .replace(CROSS_SOURCE_SPACE_RE, " ")
                .trim(' ', '-', ':', '|', '/', '.', ',')
            if (cleaned.length < 2) {
                cleaned = MovieBoxDirectClient.cleanSearchTitle(rawTitle)
                    .replace(CROSS_SOURCE_PAREN_RE, " ")
                    .replace(CROSS_SOURCE_YEAR_RE, " ")
                    .replace(CROSS_SOURCE_SPACE_RE, " ")
                    .trim()
            }
            return cleaned.ifBlank { MovieBoxDirectClient.cleanSearchTitle(rawTitle) }
        }
    }

    private fun <K, V> putBounded(map: ConcurrentHashMap<K, V>, key: K, value: V, maxEntries: Int = MAX_MEMORY_CACHE_ENTRIES) {
        if (map.size >= maxEntries && !map.containsKey(key)) {
            val toDrop = (map.size - maxEntries + 24).coerceAtLeast(1)
            val iter = map.keys.iterator()
            var removed = 0
            while (iter.hasNext() && removed < toDrop) {
                iter.next()
                iter.remove()
                removed++
            }
        }
        map[key] = value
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
    // Sibling dub guessing was removed: the Audio/Dub selector must show ONLY official server-provided dubs.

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
        // Keep exact MovieBox Home operatingList order FIRST, then HDHub4u, MyFlixBD & MovieLinkBD sections cleanly after.
        val mbSecs = deduped.filter {
            val s = it.items.firstOrNull()?.source.orEmpty()
            !s.equals("movielinkbd", ignoreCase = true) &&
                !s.equals("hdhub4u", ignoreCase = true) &&
                !s.equals("myflixbd", ignoreCase = true)
        }
        val otherSecs = deduped.filterNot {
            val s = it.items.firstOrNull()?.source.orEmpty()
            !s.equals("movielinkbd", ignoreCase = true) &&
                !s.equals("hdhub4u", ignoreCase = true) &&
                !s.equals("myflixbd", ignoreCase = true)
        }
        return mbSecs + otherSecs
    }

    /**
     * Runs a potentially blocking OkHttp-backed fetch on a detached IO scope and abandons it after
     * [timeoutMs]. Non-cooperative blocking calls can never hold the caller past the deadline.
     */
    private suspend fun <T> fetchWithHardDeadline(timeoutMs: Long, block: suspend () -> T): T? {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        return try {
            val deferred = scope.async { runCatching { block() }.getOrNull() }
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            scope.cancel()
        }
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
        val cacheKey = "v3_mb:${source.apiValue}:${language.code}:$homeSafeMode"
        if (!forceRefresh) {
            homeCache.getFresh(cacheKey)?.let { return@supervisorScope it }
        }

        val feed: HomeFeed = if (source == ContentSource.MOVIEBOX) {
            fetchWithHardDeadline(4_500L) { movieBoxDirect.getHome(language.code, homeSafeMode) }
                ?.takeIf { it.banners.isNotEmpty() || it.sections.isNotEmpty() || it.trendingItems.isNotEmpty() }
                ?: fetchWithHardDeadline(2_000L) { getFastInitialHome(ContentSource.ALL, homeSafeMode) }
                ?: throw CinePulseApiException(
                    message = "Unable to reach CineNova servers right now. Please tap Retry.",
                    httpCode = 502
                )
        } else if (source == ContentSource.HDHUB4U) {
            fetchWithHardDeadline(3_500L) { hdHub4uDirect.getHome(homeSafeMode) }
                ?.takeIf { it.banners.isNotEmpty() || it.sections.isNotEmpty() || it.trendingItems.isNotEmpty() }
                ?: fetchWithHardDeadline(2_000L) { getFastInitialHome(ContentSource.ALL, homeSafeMode) }
                ?: throw CinePulseApiException(
                    message = "Unable to reach CineNova servers right now. Please tap Retry.",
                    httpCode = 502
                )
        } else if (source == ContentSource.MYFLIXBD) {
            fetchWithHardDeadline(3_500L) { myFlixBdDirect.getHome(homeSafeMode) }
                ?.takeIf { it.banners.isNotEmpty() || it.sections.isNotEmpty() || it.trendingItems.isNotEmpty() }
                ?: fetchWithHardDeadline(2_000L) { getFastInitialHome(ContentSource.ALL, homeSafeMode) }
                ?: throw CinePulseApiException(
                    message = "Unable to reach CineNova servers right now. Please tap Retry.",
                    httpCode = 502
                )
        } else {
            // Use a detached supervisor scope so slow blocking OkHttp calls that lose the race can
            // NEVER keep getHome() / the Home spinner alive after the deadline (TV cold-start fix).
            val fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                // Query Direct MovieBox + Direct MovieLinkBD + Direct HDHub4u 4K + Direct MyFlixBD in parallel
                val workerDeferred = fetchScope.async<HomeFeed?> { null }
                val directMlbdDeferred = fetchScope.async {
                    runCatching {
                        movieLinkBdDirect.getHome(homeSafeMode)
                    }.onFailure { err ->
                        Log.w(TAG, "Direct MovieLinkBD getHome failed: ${err.message}")
                    }.getOrNull()
                }
                val directHdHubDeferred = fetchScope.async {
                    if (source == ContentSource.MOVIELINKBD) null
                    else runCatching {
                        hdHub4uDirect.getHome(homeSafeMode)
                    }.onFailure { err ->
                        Log.w(TAG, "Direct HDHub4u getHome failed: ${err.message}")
                    }.getOrNull()
                }
                val directMyFlixDeferred = fetchScope.async {
                    if (source == ContentSource.MOVIELINKBD) null
                    else runCatching {
                        myFlixBdDirect.getHome(homeSafeMode)
                    }.onFailure { err ->
                        Log.w(TAG, "Direct MyFlixBD getHome failed: ${err.message}")
                    }.getOrNull()
                }
                val workerMlbdDeferred = fetchScope.async<HomeFeed?> { null }
                val directDeferred = fetchScope.async {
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
                val upcomingDeferred = fetchScope.async {
                    runCatching { getUpcoming(source, homeSafeMode, language.code) }.getOrDefault(emptyList())
                }
                val trendingDeferred = fetchScope.async {
                    runCatching { getTrending(source, homeSafeMode, language.code) }.getOrDefault(emptyList())
                }

                // Give MovieBox Direct primary priority without freezing Home on slow Wi-Fi:
                // If MovieBox doesn't reply within 1.8s, immediately render ready MyFlixBD/HDHub4u/MovieLinkBD shelves
                // while enrichHomeFeedWithMovieBox() merges MovieBox smoothly in the background.
                val directTimeoutMs = if (source == ContentSource.ALL) 1_800L else 4_500L
                val directFeed = withTimeoutOrNull(directTimeoutMs) { directDeferred.await() }
                val hasFastPrimary = directFeed != null && (directFeed.sections.isNotEmpty() || directFeed.banners.isNotEmpty())
                val sharedGraceMs = if (hasFastPrimary) 400L else 900L
                val mergeDeadlineAt = System.currentTimeMillis() + sharedGraceMs
                fun remainingMs(minMs: Long = 100L): Long =
                    (mergeDeadlineAt - System.currentTimeMillis()).coerceAtLeast(minMs)

                val workerFeed = withTimeoutOrNull(remainingMs(if (hasFastPrimary) 180L else 2_000L)) { workerDeferred.await() }
                val directMlbdFeed = withTimeoutOrNull(remainingMs(if (source == ContentSource.MOVIELINKBD) 3_800L else 380L)) {
                    directMlbdDeferred.await()
                }
                val directHdHubFeed = withTimeoutOrNull(remainingMs(380L)) { directHdHubDeferred.await() }
                val directMyFlixFeed = withTimeoutOrNull(remainingMs(380L)) { directMyFlixDeferred.await() }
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
                    directMyFlixFeed != null && (directMyFlixFeed.sections.isNotEmpty() || directMyFlixFeed.banners.isNotEmpty()) -> directMyFlixFeed
                    else -> null
                }

                if (primary != null) {
                    val mergeBothSites = source == ContentSource.ALL
                    val mlbdBanners = mlbdFeed?.banners.orEmpty().map { it.copy(source = "movielinkbd") }
                    val mlbdSections = normalizeMlbdSections(mlbdFeed)
                    val hdHubBanners = directHdHubFeed?.banners.orEmpty()
                    val hdHubSections = directHdHubFeed?.sections.orEmpty()
                    val myFlixBanners = directMyFlixFeed?.banners.orEmpty()
                    val myFlixSections = directMyFlixFeed?.sections.orEmpty()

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
                            (orderedMb + primaryMlbdBanners + mlbdBanners + hdHubBanners + myFlixBanners)
                                .deduplicateByCanonicalTitle()
                                .take(12)
                        }
                    } else {
                        primary.banners.distinctBy { "${it.source.lowercase()}:${it.id}" }.take(12)
                    }

                    val mergedTrending = if (mergeBothSites) {
                        val fetchedTrending = withTimeoutOrNull(remainingMs(420L)) { trendingDeferred.await() }.orEmpty()
                        val combinedRaw = (fetchedTrending + primary.trendingItems + directFeed?.trendingItems.orEmpty() +
                            mlbdFeed?.trendingItems.orEmpty() + directHdHubFeed?.trendingItems.orEmpty() +
                            directMyFlixFeed?.trendingItems.orEmpty())
                            .ifEmpty { runCatching { getRanking(ContentSource.MOVIEBOX, homeSafeMode, language.code) }.getOrDefault(emptyList()) }
                        val mbTrending = combinedRaw.filter { it.source.equals("moviebox", ignoreCase = true) }
                        val mlbdTrending = combinedRaw.filter { it.source.equals("movielinkbd", ignoreCase = true) }
                        val hdHubTrending = combinedRaw.filter { it.source.equals("hdhub4u", ignoreCase = true) }
                        val myFlixTrending = combinedRaw.filter { it.source.equals("myflixbd", ignoreCase = true) }
                        (mbTrending + interleaveMultiSite(mlbdTrending, hdHubTrending, myFlixTrending))
                            .deduplicateByCanonicalTitle()
                    } else {
                        primary.trendingItems.ifEmpty { withTimeoutOrNull(remainingMs(420L)) { trendingDeferred.await() }.orEmpty() }
                    }

                    val cleanedSections = if (mergeBothSites) {
                        // Prefer live direct MovieBox section order first so Home matches MovieBox Home exactly
                        val orderedMbSource = directFeed?.sections.orEmpty() + primary.sections
                        interleaveHomeSections(
                            rawSections = orderedMbSource + mlbdSections + myFlixSections + hdHubSections,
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
                        filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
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
                    // Final emergency fallback: build feed directly from trending / updates24h within a hard deadline.
                    val updatesDeferred = fetchScope.async {
                        runCatching { getUpdates24h(source, homeSafeMode) }.getOrDefault(emptyList())
                    }
                    val fallbackTrending = withTimeoutOrNull(1_200L) { trendingDeferred.await() }.orEmpty()
                        .ifEmpty { withTimeoutOrNull(1_600L) { updatesDeferred.await() }.orEmpty() }
                        .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                    if (fallbackTrending.isNotEmpty()) {
                        val fallbackUpcoming = withTimeoutOrNull(400L) { upcomingDeferred.await() }.orEmpty()
                            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                        HomeFeed(
                            banners = fallbackTrending.take(6),
                            trendingItems = fallbackTrending,
                            sportsMatches = emptyList(),
                            upcomingItems = fallbackUpcoming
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
            } finally {
                fetchScope.cancel()
            }
        }
        val hasMovieBoxContent = feed.sections.any { sec ->
            sec.items.any { it.source.equals("moviebox", ignoreCase = true) }
        } || feed.banners.any { it.source.equals("moviebox", ignoreCase = true) }
        val shouldCache = (source != ContentSource.ALL || hasMovieBoxContent) &&
            (feed.banners.isNotEmpty() || feed.sections.isNotEmpty() || feed.trendingItems.isNotEmpty())
        if (shouldCache) {
            homeCache[cacheKey] = TimedCacheEntry(feed, System.currentTimeMillis() + CACHE_TTL_MS)
            saveHomeToDiskCache(cacheKey, feed)
        }
        feed
        }
    }

    /**
     * Ultra-fast (~0.8-1.3s) first-paint Home feed for cold launches when disk cache is empty.
     * Queries the fastest CDN endpoints (HDHub4u Pingora + MyFlixBD) so posters paint immediately
     * while full 4-server getHome() completes seamlessly right behind it.
     */
    suspend fun getFastInitialHome(
        source: ContentSource,
        safeMode: Boolean
    ): HomeFeed? = withContext(Dispatchers.Default) {
        if (source == ContentSource.MOVIEBOX || source == ContentSource.MOVIELINKBD) return@withContext null
        val fastScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val hdDef = fastScope.async {
                runCatching { hdHub4uDirect.getHome(true) }.getOrNull()
            }
            val mfDef = fastScope.async {
                runCatching { myFlixBdDirect.getHome(true) }.getOrNull()
            }
            val deadlineAt = System.currentTimeMillis() + 1_600L
            val hd = withTimeoutOrNull((deadlineAt - System.currentTimeMillis()).coerceAtLeast(100L)) { hdDef.await() }
            val mf = withTimeoutOrNull((deadlineAt - System.currentTimeMillis()).coerceAtLeast(100L)) { mfDef.await() }
            val banners = ((mf?.banners.orEmpty()) + (hd?.banners.orEmpty()))
                .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                .deduplicateByCanonicalTitle()
                .take(10)
            val sections = (mf?.sections.orEmpty() + hd?.sections.orEmpty())
                .map { sec ->
                    sec.copy(
                        items = sec.items
                            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                            .deduplicateByCanonicalTitle()
                    )
                }
                .filter { it.items.size >= 3 }
            val trending = ((mf?.trendingItems.orEmpty()) + (hd?.trendingItems.orEmpty()))
                .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                .deduplicateByCanonicalTitle()
            if (banners.isEmpty() && sections.isEmpty() && trending.isEmpty()) {
                null
            } else {
                HomeFeed(
                    banners = banners,
                    sections = sections,
                    sportsMatches = emptyList(),
                    upcomingItems = emptyList(),
                    trendingItems = trending
                )
            }
        } finally {
            fastScope.cancel()
        }
    }

    /**
     * Background recovery if MovieBox timed out during a slow cold start on mobile/Wi-Fi.
     * Restores MovieBox's real Hero Banner & operatingList categories without overriding user scroll.
     */
    suspend fun enrichHomeFeedWithMovieBox(
        baseFeed: HomeFeed,
        source: ContentSource,
        language: ContentLanguage,
        safeMode: Boolean
    ): HomeFeed? = withContext(Dispatchers.Default) {
        if (source == ContentSource.MOVIELINKBD || source == ContentSource.HDHUB4U || source == ContentSource.MYFLIXBD) return@withContext null
        val alreadyHasMovieBoxSections = baseFeed.sections.any { sec ->
            !sec.id.startsWith("yt_") &&
                !sec.id.startsWith("movielinkbd:") &&
                !sec.id.startsWith("hdhub4u:") &&
                !sec.id.startsWith("myflixbd:") &&
                sec.items.any { it.source.equals("moviebox", ignoreCase = true) }
        }
        if (alreadyHasMovieBoxSections) return@withContext null

        val mbHome = runCatching { movieBoxDirect.getHome(language.code, safeMode = true) }.getOrNull()
            ?: return@withContext null
        if (mbHome.sections.isEmpty() && mbHome.banners.isEmpty()) return@withContext null

        fun List<MediaItem>.stripHomeAdult(): List<MediaItem> =
            filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                .deduplicateByCanonicalTitle()

        val mbBanners = mbHome.banners.stripHomeAdult()
        val otherBanners = baseFeed.banners
            .filterNot { it.source.equals("moviebox", ignoreCase = true) }
            .stripHomeAdult()
        val mergedBanners = (mbBanners + otherBanners).deduplicateByCanonicalTitle().take(12)

        val mbTrending = mbHome.trendingItems.stripHomeAdult()
        val otherTrending = baseFeed.trendingItems
            .filterNot { it.source.equals("moviebox", ignoreCase = true) }
            .stripHomeAdult()
        val mergedTrending = (mbTrending + otherTrending).deduplicateByCanonicalTitle()

        val otherSections = baseFeed.sections.filterNot { sec ->
            sec.id.startsWith("yt_") ||
                sec.items.firstOrNull()?.source.equals("moviebox", ignoreCase = true)
        }
        val mergedSections = interleaveHomeSections(
            rawSections = mbHome.sections + otherSections,
            hasTrending = mergedTrending.isNotEmpty()
        ).map { sec -> sec.copy(items = sec.items.stripHomeAdult()) }
            .filter { it.items.isNotEmpty() }

        val mergedUpcoming = (mbHome.upcomingItems + baseFeed.upcomingItems)
            .stripHomeAdult()

        val enriched = baseFeed.copy(
            banners = mergedBanners,
            sections = mergedSections,
            upcomingItems = mergedUpcoming,
            trendingItems = mergedTrending
        )
        val cacheKey = "v3_mb:${source.apiValue}:${language.code}:true"
        homeCache[cacheKey] = TimedCacheEntry(enriched, System.currentTimeMillis() + CACHE_TTL_MS)
        saveHomeToDiskCache(cacheKey, enriched)
        enriched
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

        val homeSafeMode = true
        val mlbdHome = runCatching { movieLinkBdDirect.getHome(homeSafeMode) }.getOrNull() ?: return@withContext null
        if (mlbdHome.sections.isEmpty() && mlbdHome.trendingItems.isEmpty()) return@withContext null

        val mlbdTrendingExtra = runCatching { movieLinkBdDirect.getTrending(homeSafeMode) }.getOrDefault(emptyList())
        val mlbdBanners = mlbdHome.banners
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .map { it.copy(source = "movielinkbd") }
        val mlbdSections = normalizeMlbdSections(mlbdHome)
            .map { sec -> sec.copy(items = sec.items.filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }) }
            .filter { it.items.isNotEmpty() }

        // Preserve MovieBox Hero Banner order first instead of interleaving Server 2 ahead of it
        val mbBanners = baseFeed.banners.filter { it.source.equals("moviebox", ignoreCase = true) }
        val otherBanners = baseFeed.banners.filterNot { it.source.equals("moviebox", ignoreCase = true) }
        val mergedBanners = if (mbBanners.isNotEmpty()) {
            (mbBanners + otherBanners + mlbdBanners).deduplicateByCanonicalTitle().take(12)
        } else {
            interleaveDualSite(otherBanners, mlbdBanners).take(12)
        }

        val mbTrending = baseFeed.trendingItems.filter { it.source.equals("moviebox", ignoreCase = true) }
        val nonMbTrending = baseFeed.trendingItems.filterNot { it.source.equals("moviebox", ignoreCase = true) }
        val safeMlbdTrending = (mlbdHome.trendingItems + mlbdTrendingExtra)
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        val mergedTrending = (mbTrending + interleaveDualSite(nonMbTrending, safeMlbdTrending))
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .deduplicateByCanonicalTitle()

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
        val cacheKey = "v3_mb:${source.apiValue}:${language.code}:true"
        val hasMb = enriched.sections.any { sec -> sec.items.any { it.source.equals("moviebox", ignoreCase = true) } }
        if (hasMb) {
            homeCache[cacheKey] = TimedCacheEntry(enriched, System.currentTimeMillis() + CACHE_TTL_MS)
            saveHomeToDiskCache(cacheKey, enriched)
        }
        enriched
    }

    suspend fun getCachedHome(
        source: ContentSource,
        language: ContentLanguage,
        safeMode: Boolean
    ): HomeFeed? = withContext(Dispatchers.IO) {
        val cacheKey = "v3_mb:${source.apiValue}:${language.code}:true"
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
                put("banners", JSONArray().apply { feed.banners.take(12).forEach { put(encodeItem(it)) } })
                put("trendingItems", JSONArray().apply { feed.trendingItems.take(24).forEach { put(encodeItem(it)) } })
                put("upcomingItems", JSONArray().apply { feed.upcomingItems.take(14).forEach { put(encodeItem(it)) } })
                put("sections", JSONArray().apply {
                    feed.sections.take(18).forEach { sec ->
                        put(
                            JSONObject().apply {
                                put("id", sec.id)
                                put("title", sec.title)
                                put("categoryPath", sec.categoryPath)
                                put("isRanked", sec.isRanked)
                                put("isUpcoming", sec.isUpcoming)
                                put("items", JSONArray().apply { sec.items.take(18).forEach { put(encodeItem(it)) } })
                            }
                        )
                    }
                })
            }
            val tmpFile = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
            tmpFile.writeText(root.toString())
            if (!tmpFile.renameTo(file)) {
                file.writeText(root.toString())
                tmpFile.delete()
            }
        }
    }

    suspend fun getTrending(source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> = supervisorScope {
        if (source == ContentSource.MOVIEBOX) {
            return@supervisorScope movieBoxDirect.getTrending(1, lang, safeMode)
        }
        if (source == ContentSource.HDHUB4U) {
            return@supervisorScope hdHub4uDirect.getLatestReleases(1, safeMode)
        }
        if (source == ContentSource.MYFLIXBD) {
            return@supervisorScope runCatching { myFlixBdDirect.getLatestReleases(1, safeMode) }.getOrDefault(emptyList())
        }
        if (source == ContentSource.MOVIELINKBD) {
            return@supervisorScope runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val directDef = async {
            runCatching { movieBoxDirect.getTrending(1, lang, safeMode) }.getOrDefault(emptyList())
        }
        val directHdHubDef = async {
            runCatching { hdHub4uDirect.getLatestReleases(1, safeMode) }.getOrDefault(emptyList())
        }
        val directMyFlixDef = async {
            runCatching { myFlixBdDirect.getLatestReleases(1, safeMode) }.getOrDefault(emptyList())
        }
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val direct = withTimeoutOrNull(4500L) { directDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()
        val directMyFlix = withTimeoutOrNull(4500L) { directMyFlixDef.await() }.orEmpty()
        val directMlbd = withTimeoutOrNull(5500L) { directMlbdDef.await() }.orEmpty()
        interleaveMultiSite(direct, directHdHub, interleaveDualSite(directMyFlix, directMlbd))
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
    }

    suspend fun getRanking(source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> = supervisorScope {
        if (source == ContentSource.MOVIEBOX) {
            return@supervisorScope movieBoxDirect.getRanking(1, lang, safeMode)
        }
        if (source == ContentSource.HDHUB4U) {
            return@supervisorScope hdHub4uDirect.get4kCatalog(1, safeMode)
        }
        if (source == ContentSource.MYFLIXBD) {
            return@supervisorScope runCatching { myFlixBdDirect.getLatestReleases(1, safeMode) }.getOrDefault(emptyList())
        }
        if (source == ContentSource.MOVIELINKBD) {
            return@supervisorScope runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val directDef = async {
            runCatching { movieBoxDirect.getRanking(1, lang, safeMode) }.getOrDefault(emptyList())
        }
        val directHdHubDef = async {
            runCatching { hdHub4uDirect.get4kCatalog(1, safeMode) }.getOrDefault(emptyList())
        }
        val directMyFlixDef = async {
            runCatching { myFlixBdDirect.getLatestReleases(1, safeMode) }.getOrDefault(emptyList())
        }
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getTrending(safeMode) }.getOrDefault(emptyList())
        }
        val direct = withTimeoutOrNull(4500L) { directDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()
        val directMyFlix = withTimeoutOrNull(4500L) { directMyFlixDef.await() }.orEmpty()
        val directMlbd = withTimeoutOrNull(5500L) { directMlbdDef.await() }.orEmpty()
        interleaveMultiSite(direct, directHdHub, interleaveDualSite(directMyFlix, directMlbd))
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
    }

    suspend fun getUpdates24h(source: ContentSource, safeMode: Boolean): List<MediaItem> = supervisorScope {
        val todayIso = com.example.data.model.currentDeviceDateIso()
        val mbDef = async {
            if (source != ContentSource.ALL && source != ContentSource.MOVIEBOX) return@async emptyList()
            withTimeoutOrNull(4500L) {
                runCatching { movieBoxDirect.getLatestReleases(page = 1, lang = "en", safeMode = safeMode) }
                    .getOrDefault(emptyList())
            }.orEmpty()
        }
        val hdHubDef = async {
            if (source != ContentSource.ALL && source != ContentSource.HDHUB4U) return@async emptyList()
            withTimeoutOrNull(4500L) {
                runCatching { hdHub4uDirect.getLatestReleases(page = 1, safeMode = safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val myFlixDef = async {
            if (source != ContentSource.ALL && source != ContentSource.MYFLIXBD) return@async emptyList()
            withTimeoutOrNull(4500L) {
                runCatching { myFlixBdDirect.getLatestReleases(page = 1, safeMode = safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mlbdDef = async {
            if (source != ContentSource.ALL && source != ContentSource.MOVIELINKBD) return@async emptyList()
            withTimeoutOrNull(5000L) {
                runCatching { movieLinkBdDirect.getLatestReleases(safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mb = mbDef.await()
            .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .sortedByDescending { it.releaseDateSortKey() }
        val hdHub = hdHubDef.await()
            .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        val myFlix = myFlixDef.await()
            .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        val mlbd = mlbdDef.await()
            .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }

        val merged = interleaveMultiSite(mb, hdHub, interleaveDualSite(myFlix, mlbd))
        val (hdFirst, camLast) = merged.partition {
            !it.title.contains("[CAM]", ignoreCase = true) && !it.title.contains("[HDTC]", ignoreCase = true)
        }
        (hdFirst + camLast).take(36)
    }

    suspend fun getUpcoming(source: ContentSource, safeMode: Boolean, lang: String = "en"): List<MediaItem> = supervisorScope {
        if (source == ContentSource.MOVIEBOX) {
            return@supervisorScope movieBoxDirect.getUpcoming(1, lang, safeMode)
                .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        }
        if (source == ContentSource.MOVIELINKBD) {
            return@supervisorScope runCatching { movieLinkBdDirect.getHome(safeMode).upcomingItems }.getOrDefault(emptyList())
                .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        }
        if (source == ContentSource.HDHUB4U || source == ContentSource.MYFLIXBD) {
            return@supervisorScope emptyList()
        }
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getHome(safeMode).upcomingItems }.getOrDefault(emptyList())
        }
        val directDef = async {
            runCatching { movieBoxDirect.getUpcoming(1, lang, safeMode) }.getOrDefault(emptyList())
        }
        val directMlbd = withTimeoutOrNull(6500L) { directMlbdDef.await() }.orEmpty()
        val direct = withTimeoutOrNull(4500L) { directDef.await() }.orEmpty()
        interleaveDualSite(direct, directMlbd)
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
    }

    suspend fun getSportsMatches(): List<SportsMatch> = emptyList()

    suspend fun getSportsLeagues(): List<String> = emptyList()

    suspend fun getReels(page: Int, safeMode: Boolean, lang: String = "en"): List<ReelItem> {
        return movieBoxDirect.getReels(page, lang, safeMode)
    }

    suspend fun getCategories(safeMode: Boolean): List<CategoryChip> = emptyList()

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

        val includeMb = source == ContentSource.ALL || source == ContentSource.MOVIEBOX
        val includeMlbd = source == ContentSource.ALL || source == ContentSource.MOVIELINKBD
        val includeHd = source == ContentSource.ALL || source == ContentSource.HDHUB4U
        val includeMf = source == ContentSource.ALL || source == ContentSource.MYFLIXBD
        val specs = listOf(
            ShelfSpec("curated_new_2026", "New Releases 2026", "genre:new2026") {
                val todayIso = com.example.data.model.currentDeviceDateIso()
                val mbLatest = runCatching {
                    if (!includeMb) emptyList()
                    else movieBoxDirect.getLatestReleases(page = 1, lang = lang, safeMode = safeMode)
                        .filter { it.extractReleaseYear() >= 2026 || it.year.isBlank() }
                        .filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                }.getOrDefault(emptyList())
                val hdHubLatest = runCatching {
                    if (!includeHd) emptyList()
                    else hdHub4uDirect.getLatestReleases(page = 1, safeMode = safeMode)
                        .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                }.getOrDefault(emptyList())
                val mfLatest = runCatching {
                    if (!includeMf) emptyList()
                    else myFlixBdDirect.getLatestReleases(page = 1, safeMode = safeMode)
                        .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                }.getOrDefault(emptyList())
                val mlbdLatest = runCatching {
                    if (!includeMlbd) emptyList()
                    else movieLinkBdDirect.getLatestReleases(safeMode)
                        .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                }.getOrDefault(emptyList())

                val mb2026 = mbLatest
                    .filter { it.extractReleaseYear() >= 2026 }
                    .sortedByDescending { it.releaseDateSortKey() }
                val hdHub2026 = hdHubLatest.filter { it.extractReleaseYear() >= 2026 }
                val mf2026 = mfLatest.filter { it.extractReleaseYear() >= 2026 }
                val mlbd2026 = mlbdLatest.filter { it.extractReleaseYear() >= 2026 }

                val merged2026 = interleaveMultiSite(mb2026, hdHub2026, interleaveDualSite(mf2026, mlbd2026))
                val combined = if (merged2026.size >= 10) {
                    merged2026
                } else {
                    (merged2026 + hdHubLatest + mfLatest + mlbdLatest).deduplicateByCanonicalTitle()
                }
                val (cleanHd, camPrints) = combined.partition {
                    !it.title.contains("[CAM]", ignoreCase = true) && !it.title.contains("[HDTC]", ignoreCase = true)
                }
                (cleanHd + camPrints).deduplicateByCanonicalTitle()
            },
            ShelfSpec("curated_4k_uhd", "4K Ultra HD Collection", "genre:4k") {
                if (includeHd) {
                    runCatching { hdHub4uDirect.get4kCatalog(page = 1, safeMode = safeMode) }.getOrDefault(emptyList())
                } else emptyList()
            },
            ShelfSpec("curated_anime", "Top Anime Hits", "genre:anime") {
                val mbAnime = if (includeMb) runCatching { movieBoxDirect.filter("anime", "", "", 1, lang, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val hdAnime = if (includeHd) runCatching { hdHub4uDirect.filter("anime", "", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mfAnime = if (includeMf) runCatching { myFlixBdDirect.filter("anime", "", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mlAnime = if (includeMlbd) runCatching { movieLinkBdDirect.filter("anime", "", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                interleaveMultiSite(mbAnime, hdAnime, interleaveDualSite(mfAnime, mlAnime))
            },
            ShelfSpec("curated_kdrama", "K-Drama & Asian Hits", "genre:kdrama") {
                val mbKd = if (includeMb) runCatching { movieBoxDirect.filter("kdrama", "", "", 1, lang, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val hdKd = if (includeHd) runCatching { hdHub4uDirect.filter("kdrama", "", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mfKd = if (includeMf) runCatching { myFlixBdDirect.filter("kdrama", "", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mlKd = if (includeMlbd) runCatching { movieLinkBdDirect.filter("kdrama", "", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                interleaveMultiSite(mbKd, hdKd, interleaveDualSite(mfKd, mlKd))
            },
            ShelfSpec("curated_bengali", "Bangla & Kolkata Cinema", "genre:bengali") {
                val mbBangla = if (includeMb) {
                    runCatching { movieBoxDirect.fetchBanglaCatalog(1, 24) }
                        .getOrDefault(emptyList())
                        .ifEmpty {
                            runCatching { movieBoxDirect.filter("movies", "Bengali", "", 1, lang, safeMode) }
                                .getOrDefault(emptyList())
                        }
                        .ifEmpty { runCatching { movieBoxDirect.search("Bengali", 1, lang, safeMode) }.getOrDefault(emptyList()) }
                } else emptyList()
                val hdBangla = if (includeHd) {
                    runCatching { hdHub4uDirect.search("Bengali", 1, safeMode) }.getOrDefault(emptyList())
                } else emptyList()
                val myFlixBangla = if (includeMf) {
                    runCatching { myFlixBdDirect.getBanglaCatalog(1, safeMode) }.getOrDefault(emptyList())
                } else emptyList()
                val mlbdBangla = if (includeMlbd) {
                    runCatching { movieLinkBdDirect.search("Bangla", 1, safeMode) }.getOrDefault(emptyList())
                } else emptyList()
                interleaveMultiSite(mbBangla, myFlixBangla, interleaveDualSite(hdBangla, mlbdBangla))
            },
            ShelfSpec("curated_bollywood", "Bollywood & South Hits", "genre:bollywood") {
                val mbBollywood = if (includeMb) {
                    runCatching {
                        movieBoxDirect.filter("movies", "Bollywood", "", 1, lang, safeMode)
                            .ifEmpty { movieBoxDirect.search("Hindi", 1, lang, safeMode) }
                    }.getOrDefault(emptyList())
                } else emptyList()
                val hdBollywood = if (includeHd) {
                    runCatching { hdHub4uDirect.filter("movies", "Bollywood", "", 1, safeMode) }.getOrDefault(emptyList())
                } else emptyList()
                val mfBollywood = if (includeMf) {
                    runCatching { myFlixBdDirect.filter("movies", "Bollywood", "", 1, safeMode) }.getOrDefault(emptyList())
                } else emptyList()
                val mlbdIndian = if (includeMlbd) {
                    runCatching {
                        movieLinkBdDirect.getHome(safeMode).sections.firstOrNull {
                            it.title.contains("south", ignoreCase = true) || it.title.contains("hindi", ignoreCase = true)
                        }?.items.orEmpty()
                    }.getOrDefault(emptyList())
                } else emptyList()
                interleaveMultiSite(mbBollywood, hdBollywood, interleaveDualSite(mfBollywood, mlbdIndian))
            },
            ShelfSpec("curated_music", "Trending Songs & Music", "music") {
                if (!includeMb) emptyList()
                else runCatching { movieBoxDirect.filter("music", "", "", 1, lang, safeMode) }
                    .getOrDefault(emptyList())
            },
            ShelfSpec("curated_action", "Action & Sci-Fi", "genre:action") {
                val mb = if (includeMb) runCatching { movieBoxDirect.filter("movies", "Action", "", 1, lang, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val hd = if (includeHd) runCatching { hdHub4uDirect.filter("movies", "Action", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mf = if (includeMf) runCatching { myFlixBdDirect.filter("movies", "Action", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val ml = if (includeMlbd) runCatching { movieLinkBdDirect.filter("movies", "Action", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                interleaveMultiSite(mb, hd, interleaveDualSite(mf, ml))
            },
            ShelfSpec("curated_thriller", "Thriller & Crime", "genre:thriller") {
                val mb = if (includeMb) runCatching { movieBoxDirect.filter("movies", "Thriller", "", 1, lang, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val hd = if (includeHd) runCatching { hdHub4uDirect.filter("movies", "Thriller", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mf = if (includeMf) runCatching { myFlixBdDirect.filter("movies", "Thriller", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val ml = if (includeMlbd) runCatching { movieLinkBdDirect.filter("movies", "Thriller", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                interleaveMultiSite(mb, hd, interleaveDualSite(mf, ml))
            },
            ShelfSpec("curated_horror", "Horror & Supernatural", "genre:horror") {
                val mb = if (includeMb) runCatching { movieBoxDirect.filter("movies", "Horror", "", 1, lang, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val hd = if (includeHd) runCatching { hdHub4uDirect.filter("movies", "Horror", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mf = if (includeMf) runCatching { myFlixBdDirect.filter("movies", "Horror", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val ml = if (includeMlbd) runCatching { movieLinkBdDirect.filter("movies", "Horror", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                interleaveMultiSite(mb, hd, interleaveDualSite(mf, ml))
            },
            ShelfSpec("curated_romance", "Romance & Comedy", "genre:romance") {
                val mb = if (includeMb) runCatching { movieBoxDirect.filter("movies", "Romance", "", 1, lang, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val hd = if (includeHd) runCatching { hdHub4uDirect.filter("movies", "Romance", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val mf = if (includeMf) runCatching { myFlixBdDirect.filter("movies", "Romance", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                val ml = if (includeMlbd) runCatching { movieLinkBdDirect.filter("movies", "Romance", "", 1, safeMode) }.getOrDefault(emptyList()) else emptyList()
                interleaveMultiSite(mb, hd, interleaveDualSite(mf, ml))
            }
        )

        val collected = mutableListOf<com.example.data.model.HomeSection>()
        for (batch in specs.chunked(4)) {
            val batchJobs = batch.map { spec ->
                async {
                    val list = withTimeoutOrNull(2600L) { spec.fetcher() }.orEmpty()
                        .filterNot { CategoryPurityFilter.isAdultLeak(it) || MainstreamRegionFilter.isForeignOrNicheSpam(it) }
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
        if (category.equals("bangla", ignoreCase = true) || category.equals("bengali", ignoreCase = true)) {
            return@supervisorScope fetchAllBanglaCatalog(page, source, safeMode, lang)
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
        if (category.startsWith("genre:", ignoreCase = true)) {
            val gKey = category.substringAfter(":").trim().lowercase()
            return@supervisorScope when (gKey) {
                "new2026" -> {
                    val todayIso = com.example.data.model.currentDeviceDateIso()
                    val mbDef = async {
                        if (source != ContentSource.ALL && source != ContentSource.MOVIEBOX) emptyList()
                        else runCatching {
                            movieBoxDirect.getLatestReleases(page = page, lang = lang, safeMode = safeMode)
                                .filter { it.extractReleaseYear() >= 2026 || it.year.isBlank() }
                        }.getOrDefault(emptyList())
                    }
                    val hdHubDef = async {
                        if (source != ContentSource.ALL && source != ContentSource.HDHUB4U) emptyList()
                        else runCatching {
                            hdHub4uDirect.getLatestReleases(page = page, safeMode = safeMode)
                                .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) }
                        }.getOrDefault(emptyList())
                    }
                    val myFlixDef = async {
                        if (source != ContentSource.ALL && source != ContentSource.MYFLIXBD) emptyList()
                        else runCatching {
                            myFlixBdDirect.getLatestReleases(page = page, safeMode = safeMode)
                                .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) }
                        }.getOrDefault(emptyList())
                    }
                    val mlbdDef = async {
                        if (source != ContentSource.ALL && source != ContentSource.MOVIELINKBD) emptyList()
                        else runCatching {
                            val m = movieLinkBdDirect.getCatalog("/category/movies", page, safeMode)
                            val s = movieLinkBdDirect.getCatalog("/category/series", page, safeMode)
                            interleaveMultiSite(m, s)
                                .filterNot { it.isUnreleasedOrUpcoming(todayIso = todayIso) }
                                .filter { it.extractReleaseYear() >= 2026 || it.year.isBlank() }
                        }.getOrDefault(emptyList())
                    }
                    val mb = mbDef.await().filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                    val hdHub = hdHubDef.await().filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                    val myFlix = myFlixDef.await().filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                    val mlbd = mlbdDef.await().filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                    val merged = interleaveMultiSite(mb, hdHub, interleaveDualSite(myFlix, mlbd))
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
                "bengali" -> fetchAllBanglaCatalog(page, source, safeMode, lang)
                "bollywood" -> filterCatalog(source, "movies", "Bollywood", "", page, safeMode, lang)
                    .ifEmpty { runCatching { movieBoxDirect.search("Hindi", page, lang, safeMode) }.getOrDefault(emptyList()) }
                "south" -> {
                    val mbSouth = async { if (source == ContentSource.ALL || source == ContentSource.MOVIEBOX) runCatching { movieBoxDirect.search("South", page, lang, safeMode) }.getOrDefault(emptyList()) else emptyList() }
                    val hdSouth = async { if (source == ContentSource.ALL || source == ContentSource.HDHUB4U) runCatching { hdHub4uDirect.filter("movies", "South", "", page, safeMode) }.getOrDefault(emptyList()) else emptyList() }
                    val mfSouth = async { if (source == ContentSource.ALL || source == ContentSource.MYFLIXBD) runCatching { myFlixBdDirect.filter("movies", "South", "", page, safeMode) }.getOrDefault(emptyList()) else emptyList() }
                    val mlbdSouth = async { if (source == ContentSource.ALL || source == ContentSource.MOVIELINKBD) runCatching { movieLinkBdDirect.search("South", page, safeMode) }.getOrDefault(emptyList()) else emptyList() }
                    interleaveMultiSite(mbSouth.await(), hdSouth.await(), interleaveDualSite(mfSouth.await(), mlbdSouth.await()))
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
            return@supervisorScope runCatching { movieLinkBdDirect.getCatalog(category, page, safeMode) }.getOrDefault(emptyList())
        }
        if (source == ContentSource.HDHUB4U) {
            return@supervisorScope hdHub4uDirect.filter(category, "", "", page, safeMode)
        }
        if (source == ContentSource.MYFLIXBD) {
            return@supervisorScope myFlixBdDirect.filter(category, "", "", page, safeMode)
        }
        val cleaned = category.substringAfterLast("/").replace("-", " ").trim()
        val mbDef = async {
            runCatching {
                if (cleaned.isNotBlank()) movieBoxDirect.search(cleaned, page, lang, safeMode)
                else movieBoxDirect.getTrending(page, lang, safeMode)
            }.getOrDefault(emptyList())
        }
        val hdDef = async {
            runCatching {
                if (cleaned.isNotBlank()) hdHub4uDirect.search(cleaned, page, safeMode)
                else hdHub4uDirect.getLatestReleases(page, safeMode)
            }.getOrDefault(emptyList())
        }
        val mfDef = async {
            runCatching {
                if (cleaned.isNotBlank()) myFlixBdDirect.search(cleaned, page, safeMode)
                else myFlixBdDirect.getLatestReleases(page, safeMode)
            }.getOrDefault(emptyList())
        }
        val mlbdDef = async {
            runCatching {
                if (cleaned.isNotBlank()) movieLinkBdDirect.search(cleaned, page, safeMode)
                else movieLinkBdDirect.getTrending(safeMode)
            }.getOrDefault(emptyList())
        }
        return@supervisorScope interleaveMultiSite(mbDef.await(), hdDef.await(), interleaveDualSite(mfDef.await(), mlbdDef.await()))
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
        if (source == ContentSource.MYFLIXBD) {
            return@supervisorScope myFlixBdDirect.search(platform, page, safeMode)
        }
        if (source == ContentSource.MOVIELINKBD) {
            return@supervisorScope runCatching { movieLinkBdDirect.getPlatformCatalog(platform, page, safeMode) }
                .getOrDefault(emptyList())
        }

        // 4-Site Direct Platform Catalog (ALL)
        val directDef = async {
            runCatching { movieBoxDirect.getPlatformCatalog(platform, page, lang, safeMode) }
                .getOrDefault(emptyList())
        }
        val directHdHubDef = async {
            runCatching { hdHub4uDirect.getPlatformCatalog(platform, page, safeMode) }
                .getOrDefault(emptyList())
        }
        val directMyFlixDef = async {
            runCatching { myFlixBdDirect.search(platform, page, safeMode) }
                .getOrDefault(emptyList())
        }
        val directMlbdDef = async {
            runCatching { movieLinkBdDirect.getPlatformCatalog(platform, page, safeMode) }
                .getOrDefault(emptyList())
        }

        val direct = withTimeoutOrNull(5000L) { directDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()
        val directMyFlix = withTimeoutOrNull(4500L) { directMyFlixDef.await() }.orEmpty()
        val directMlbd = withTimeoutOrNull(6500L) { directMlbdDef.await() }.orEmpty()

        interleaveMultiSite(direct, directHdHub, interleaveDualSite(directMyFlix, directMlbd))
    }

    suspend fun getPlatformMonthlyCatalog(
        platform: String,
        month: String = "",
        page: Int = 1,
        safeMode: Boolean = true,
        lang: String = "en"
    ): MovieBoxDirectClient.PlatformMonthlyResult = runCatching {
        movieBoxDirect.getPlatformMonthlyCatalog(platform, month, page, lang, safeMode)
    }.getOrDefault(MovieBoxDirectClient.PlatformMonthlyResult(emptyList(), month, emptyList()))

    private suspend fun fetchAllBanglaCatalog(
        page: Int,
        source: ContentSource,
        safeMode: Boolean,
        lang: String
    ): List<MediaItem> = supervisorScope {
        val includeMb = source == ContentSource.ALL || source == ContentSource.MOVIEBOX
        val includeMlbd = source == ContentSource.ALL || source == ContentSource.MOVIELINKBD
        val includeHd = source == ContentSource.ALL || source == ContentSource.HDHUB4U

        val mbBanglaDef = async {
            if (!includeMb) emptyList() else runCatching {
                movieBoxDirect.fetchBanglaCatalog(page, 24)
                    .ifEmpty { movieBoxDirect.filter("movies", "Bengali", "", page, lang, safeMode) }
            }.getOrDefault(emptyList())
        }
        val mbHoichoiDef = async {
            if (!includeMb) emptyList() else runCatching {
                movieBoxDirect.getPlatformCatalog("Hoichoi", page, lang, safeMode)
            }.getOrDefault(emptyList())
        }
        val mlbdBanglaDef = async {
            if (!includeMlbd) emptyList() else runCatching {
                val base = movieLinkBdDirect.search("Bangla", page, safeMode)
                val ott = if (page == 1) {
                    runCatching { movieLinkBdDirect.getPlatformCatalog("hoichoi", 1, safeMode) }.getOrDefault(emptyList()) +
                        runCatching { movieLinkBdDirect.getPlatformCatalog("chorki", 1, safeMode) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                (base + ott).deduplicateByCanonicalTitle()
            }.getOrDefault(emptyList())
        }
        val hdBanglaDef = async {
            if (!includeHd) emptyList() else runCatching {
                hdHub4uDirect.search("Bengali", page, safeMode)
            }.getOrDefault(emptyList())
        }
        val myFlixBanglaDef = async {
            if (source == ContentSource.MOVIEBOX || source == ContentSource.MOVIELINKBD || source == ContentSource.HDHUB4U) {
                emptyList()
            } else {
                runCatching { myFlixBdDirect.getBanglaCatalog(page, safeMode) }.getOrDefault(emptyList())
            }
        }
        val natokDef = async {
            if (source == ContentSource.HDHUB4U || source == ContentSource.MOVIELINKBD || source == ContentSource.MYFLIXBD) emptyList() else runCatching {
                youTubeFeed.fetchNatokCatalog(page = page).take(8)
            }.getOrDefault(emptyList())
        }

        val mbList = (withTimeoutOrNull(5500L) { mbBanglaDef.await() }.orEmpty() +
            withTimeoutOrNull(4500L) { mbHoichoiDef.await() }.orEmpty()).deduplicateByCanonicalTitle()
        val mlbdList = withTimeoutOrNull(6500L) { mlbdBanglaDef.await() }.orEmpty()
        val hdList = withTimeoutOrNull(4500L) { hdBanglaDef.await() }.orEmpty()
        val myFlixList = withTimeoutOrNull(6000L) { myFlixBanglaDef.await() }.orEmpty()
        val natokList = withTimeoutOrNull(4500L) { natokDef.await() }.orEmpty()

        val combined = interleaveMultiSite(mbList, myFlixList, mlbdList) + hdList + natokList
        combined
            .filter { it.title.isNotBlank() && (it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank()) }
            .filter { !safeMode || !CategoryPurityFilter.isAdultLeak(it) }
            .deduplicateByCanonicalTitle()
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
            // Strict 4-site 18+ catalog: MovieBox + HDHub4u + MyFlixBD (genre 179) + MovieLinkBD
            val mbAdultDef = async {
                if (source != ContentSource.ALL && source != ContentSource.MOVIEBOX) emptyList()
                else withTimeoutOrNull(9000L) {
                    runCatching { movieBoxDirect.getAdultCatalog(page, lang, safeMode = false) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val hdHubAdultDef = async {
                if (source != ContentSource.ALL && source != ContentSource.HDHUB4U) emptyList()
                else withTimeoutOrNull(6500L) {
                    runCatching { hdHub4uDirect.getAdultCatalog(page) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val myFlixAdultDef = async {
                if (source != ContentSource.ALL && source != ContentSource.MYFLIXBD) emptyList()
                else withTimeoutOrNull(6500L) {
                    runCatching { myFlixBdDirect.getAdultCatalog(page, safeMode = false) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val mlbdAdultDef = async {
                if (source != ContentSource.ALL && source != ContentSource.MOVIELINKBD) emptyList()
                else withTimeoutOrNull(9500L) {
                    runCatching { movieLinkBdDirect.getAdultCatalog(page, safeMode = false) }.getOrDefault(emptyList())
                }.orEmpty()
            }

            val mbAdult = mbAdultDef.await()
            val hdHubAdult = hdHubAdultDef.await()
            val myFlixAdult = myFlixAdultDef.await()
            val mlbdAdult = mlbdAdultDef.await()

            val combined = interleaveMultiSite(mbAdult, hdHubAdult, interleaveDualSite(myFlixAdult, mlbdAdult))
            return@supervisorScope combined
                .filter { item ->
                    item.title.isNotBlank() &&
                        item.posterUrl.isNotBlank() &&
                        !AdultContentFilter.isBlockedKidsOrFamily(item) &&
                        (
                            item.genres.any { g ->
                                g.contains("18+", true) || g.contains("adult", true) || g.contains("erotic", true)
                            } || AdultContentFilter.isStrictlyAdultItem(item, trustedAdultSource = false)
                            )
                }
                .deduplicateByCanonicalTitle()
        }
        if (category.equals("bangla", ignoreCase = true) || category.equals("bengali", ignoreCase = true)) {
            return@supervisorScope fetchAllBanglaCatalog(page, source, safeMode, lang)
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
        if (source == ContentSource.MYFLIXBD) {
            val directMf = runCatching {
                myFlixBdDirect.filter(category, genre, year, page, nonAdultSafeMode)
            }.getOrDefault(emptyList())
            return@supervisorScope CategoryPurityFilter.filterForCategory(directMf, category)
        }

        // 3-Site Direct Parallel Filter (ALL): MovieBox + MovieLinkBD + HDHub4u 4K mixed across every category!
        // Keep 4K strictly on HDHub4u 4K catalog.
        if (genre.trim().equals("4k", ignoreCase = true) || category.trim().equals("4k", ignoreCase = true)) {
            val only4k = runCatching { hdHub4uDirect.get4kCatalog(page, nonAdultSafeMode) }.getOrDefault(emptyList())
            return@supervisorScope CategoryPurityFilter.filterForCategory(only4k, category)
        }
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
        val directMyFlixDef = async {
            runCatching { myFlixBdDirect.filter(category, genre, year, page, nonAdultSafeMode) }
                .getOrDefault(emptyList())
        }

        val directMb = withTimeoutOrNull(5000L) { directMbDef.await() }.orEmpty()
        val directMlbd = withTimeoutOrNull(6500L) { directMlbdDef.await() }.orEmpty()
        val directHdHub = withTimeoutOrNull(4500L) { directHdHubDef.await() }.orEmpty()
        val directMyFlix = withTimeoutOrNull(5000L) { directMyFlixDef.await() }.orEmpty()

        val triMerged = interleaveMultiSite(directMb, directMyFlix, interleaveDualSite(directMlbd, directHdHub))
        CategoryPurityFilter.filterForCategory(triMerged, category)
    }

    suspend fun getFilterOptions(safeMode: Boolean, lang: String = "en"): FilterOptions {
        return movieBoxDirect.getFilterOptions(lang, safeMode)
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
        if (source == ContentSource.MYFLIXBD) {
            val res = runCatching {
                withTimeoutOrNull(5500L) { myFlixBdDirect.search(cleanQuery, page, safeMode) }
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
        val directMyFlixListRef = AtomicReference<List<MediaItem>>(emptyList())
        val ytMatchedRef = AtomicReference<List<MediaItem>>(emptyList())
        val movieBoxFinished = java.util.concurrent.atomic.AtomicBoolean(false)

        // 5-Source Direct Search ordered strictly: MovieBox -> MovieLinkBD -> MyFlixBD -> HDHub4u (+ YouTube)
        val fastJobs = listOf(
            launch {
                try {
                    directListRef.set(
                        withTimeoutOrNull(8500L) {
                            runCatching { movieBoxDirect.search(cleanQuery, page, lang, safeMode) }
                                .getOrDefault(emptyList())
                        }.orEmpty()
                    )
                } finally {
                    movieBoxFinished.set(true)
                    signal.trySend(Unit)
                }
            },
            launch {
                directMlbdListRef.set(
                    withTimeoutOrNull(7500L) {
                        runCatching { movieLinkBdDirect.search(cleanQuery, page, safeMode) }
                            .onFailure { err -> Log.w(TAG, "Direct MovieLinkBD search failed: ${err.message}") }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                )
                signal.trySend(Unit)
            },
            launch {
                directMyFlixListRef.set(
                    withTimeoutOrNull(6000L) {
                        runCatching { myFlixBdDirect.search(cleanQuery, page, safeMode) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                )
                signal.trySend(Unit)
            },
            launch {
                directHdHubListRef.set(
                    withTimeoutOrNull(6000L) {
                        runCatching { hdHub4uDirect.search(cleanQuery, page, safeMode) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                )
                signal.trySend(Unit)
            },
            launch {
                ytMatchedRef.set(
                    withTimeoutOrNull(5200L) {
                        runCatching { youTubeFeed.searchYouTube(cleanQuery, maxResults = 12, page = page) }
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
        val compactQuery = cleanQueryLower.replace(Regex("""[^a-z0-9\u0980-\u09FF]+"""), "")
        val coreTokens = cleanQueryLower
            .split(Regex("""[^a-z0-9\u0980-\u09FF]+"""))
            .filter { it.length >= 2 }
            .distinct()

        fun matchesQueryTitle(item: MediaItem): Boolean {
            if (coreTokens.isEmpty() && compactQuery.length < 2) return true
            val titleLower = item.title.lowercase()
            val cleanLower = MovieBoxDirectClient.cleanSearchTitle(item.title).lowercase()
            if (cleanQueryLower.length >= 2 && (cleanLower.contains(cleanQueryLower) || titleLower.contains(cleanQueryLower))) {
                return true
            }
            val compactTitle = cleanLower.replace(Regex("""[^a-z0-9\u0980-\u09FF]+"""), "")
            if (compactQuery.length >= 3 && compactTitle.contains(compactQuery)) {
                return true
            }
            if (coreTokens.isEmpty()) return true
            var hits = 0
            for (tok in coreTokens) {
                if (cleanLower.contains(tok) || titleLower.contains(tok) || (tok.length >= 3 && compactTitle.contains(tok))) {
                    hits++
                }
            }
            // For multi-word queries (e.g. "classroom of the elite"), require at least half of significant tokens
            // (or the main longest token) so unrelated titles sharing only "the"/"of" never leak in.
            val significantTokens = coreTokens.filterNot {
                it in setOf("the", "of", "and", "in", "to", "for", "on", "at", "by", "an", "is", "or", "movie", "series", "season", "episode", "full", "hd", "hindi", "bangla", "dub", "dubbed")
            }.ifEmpty { coreTokens }
            var sigHits = 0
            for (tok in significantTokens) {
                if (cleanLower.contains(tok) || titleLower.contains(tok) || (tok.length >= 3 && compactTitle.contains(tok))) {
                    sigHits++
                }
            }
            if (sigHits == 0) return false
            return when {
                significantTokens.size <= 1 -> sigHits >= 1
                significantTokens.size == 2 -> sigHits >= 1 && (hits >= 1)
                else -> sigHits >= (significantTokens.size + 1) / 2
            }
        }

        fun relevanceScore(item: MediaItem, baseIdx: Int): Int {
            if (coreTokens.isEmpty()) return 0
            val titleLower = item.title.lowercase()
            val cleanLower = MovieBoxDirectClient.cleanSearchTitle(item.title).lowercase()
            val compactTitle = cleanLower.replace(Regex("""[^a-z0-9\u0980-\u09FF]+"""), "")
            var coreHits = 0
            for (tok in coreTokens) {
                if (cleanLower.contains(tok) || titleLower.contains(tok) || (tok.length >= 3 && compactTitle.contains(tok))) {
                    coreHits++
                }
            }
            if (coreHits == 0 && !(compactQuery.length >= 3 && compactTitle.contains(compactQuery))) return -1000
            var score = coreHits * 100
            if (coreHits == coreTokens.size) score += 240
            if (cleanQueryLower.length >= 3 && (cleanLower.contains(cleanQueryLower) || titleLower.contains(cleanQueryLower))) {
                score += 180
            } else if (compactQuery.length >= 3 && compactTitle.contains(compactQuery)) {
                score += 150
            }
            if (cleanLower == cleanQueryLower || compactTitle == compactQuery) score += 200
            if (coreTokens.firstOrNull()?.let { cleanLower.startsWith(it) } == true) score += 45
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
            val compactTitle = cleanLower.replace(Regex("""[^a-z0-9\u0980-\u09FF]+"""), "")
            if (cleanQueryLower.length >= 3 && (cleanLower.contains(cleanQueryLower) || titleLower.contains(cleanQueryLower))) {
                return true
            }
            if (compactQuery.length >= 3 && compactTitle.contains(compactQuery)) {
                return true
            }
            return coreTokens.all { tok -> cleanLower.contains(tok) || titleLower.contains(tok) }
        }

        // Preserve separate seasons, all 4 sites, and all language entries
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
            val myFlixItems = directMyFlixListRef.get().distinctBy { searchIdentityKey(it, includeSource = false) }
            val hdHubItems = directHdHubListRef.get().distinctBy { searchIdentityKey(it, includeSource = false) }
            val ytMatched = ytMatchedRef.get()
            if (mbItems.isEmpty() && mlbdItems.isEmpty() && myFlixItems.isEmpty() && hdHubItems.isEmpty() && ytMatched.isEmpty()) {
                return emptyList()
            }

            // Filter out unrelated zero-match noise inside each site bucket, then output STRICTLY in order:
            // 1. MovieBox -> 2. MovieLinkBD -> 3. MyFlixBD -> 4. HDHub4u
            fun rankBucket(items: List<MediaItem>): List<MediaItem> {
                if (items.isEmpty()) return emptyList()
                val relevant = if (coreTokens.isEmpty()) items else items.filter { matchesQueryTitle(it) }
                if (relevant.size <= 1) return relevant
                val (strong, weak) = relevant.partition { isStrongMatch(it) }
                val sortedStrong = strong.withIndex()
                    .sortedByDescending { (idx, item) -> relevanceScore(item, idx) }
                    .map { it.value }
                val sortedWeak = weak.withIndex()
                    .sortedByDescending { (idx, item) -> relevanceScore(item, idx) }
                    .map { it.value }
                return sortedStrong + sortedWeak
            }

            val rankedMb = rankBucket(mbItems)
            val rankedMlbd = rankBucket(mlbdItems)
            val rankedMyFlix = rankBucket(myFlixItems)
            val rankedHdHub = rankBucket(hdHubItems)

            val strictCatalog = rankedMb + rankedMlbd + rankedMyFlix + rankedHdHub
            // Fallback ONLY if no title across all 4 sites matched (e.g. searching an actor/director name)
            val orderedCatalog = if (strictCatalog.isNotEmpty()) {
                strictCatalog
            } else {
                mbItems.take(15) + mlbdItems.take(6)
            }

            val relevantYt = if (coreTokens.isEmpty()) ytMatched else ytMatched.filter { matchesQueryTitle(it) }
            val merged = if (ytPriority) {
                interleaveDualSite(relevantYt.ifEmpty { ytMatched }, orderedCatalog)
            } else if (orderedCatalog.isNotEmpty()) {
                orderedCatalog + relevantYt.take(6)
            } else {
                relevantYt.ifEmpty { ytMatched }
            }
            return merged.distinctBy { searchIdentityKey(it, includeSource = true) }
        }

        // Wait for MovieBox to finish (or arrive) before flashing secondary sites on top,
        // so MovieBox content always appears first without visual jumping!
        var lastEmittedSnap: List<MediaItem> = emptyList()
        val updaterJob = launch {
            for (ignored in signal) {
                val snap = buildMerged()
                val mbReady = movieBoxFinished.get() || directListRef.get().isNotEmpty()
                val readyForFirstEmit = if (ytPriority) {
                    ytMatchedRef.get().isNotEmpty() || mbReady
                } else {
                    mbReady
                }
                if (readyForFirstEmit && snap.isNotEmpty() && snap != lastEmittedSnap) {
                    lastEmittedSnap = snap
                    onPartialResults(snap)
                }
            }
        }

        fastJobs.forEach { it.join() }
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
            val ytSuggestDef = async {
                withTimeoutOrNull(2000L) {
                    runCatching { youTubeFeed.suggestYouTube(cleanQuery, maxSuggestions = 6) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val directRes = directSuggestDef.await()
            val ytRes = ytSuggestDef.await()
            val merged = if (isYouTubePriorityQuery(cleanQuery)) {
                (ytRes + directRes).distinctBy { it.lowercase().trim() }
            } else {
                (directRes + ytRes).distinctBy { it.lowercase().trim() }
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
        val myFlixDef = async {
            withTimeoutOrNull(2500L) {
                runCatching { myFlixBdDirect.search(cleanQuery, 1, safeMode) }.getOrDefault(emptyList())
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
        val myFlixRes = myFlixDef.await()
        val mlbdRes = mlbdDef.await()
        val ytRes = ytDef.await()
        val combined = if (isYouTubePriorityQuery(cleanQuery)) {
            ytRes + hdHubRes + myFlixRes + mlbdRes
        } else {
            hdHubRes + myFlixRes + mlbdRes + ytRes.take(3)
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
        val hdDef = async {
            withTimeoutOrNull(2500L) {
                runCatching { hdHub4uDirect.search(cleanQuery, 1, safeMode) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val mfDef = async {
            withTimeoutOrNull(2500L) {
                runCatching { myFlixBdDirect.search(cleanQuery, 1, safeMode) }.getOrDefault(emptyList())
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
        (mbDef.await() + hdDef.await() + mfDef.await() + mlbdDef.await() + ytDef.await())
            .distinctBy { "${it.source.lowercase()}:${it.id}" }
    }

    suspend fun getHotSearch(safeMode: Boolean, lang: String = "en"): List<String> {
        return movieBoxDirect.getHotSearch(lang, safeMode)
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
        val cacheKey = "${item.source}:${item.id}:${item.detailPath}:$lang:$safeMode"
        val isMyFlixBdSource = item.source.equals("myflixbd", ignoreCase = true) ||
            item.id.startsWith("mfbd_", ignoreCase = true) ||
            item.detailPath.contains("myflixbd.", ignoreCase = true)
        val isHdHub4uSource = !isMyFlixBdSource && (
            item.source.equals("hdhub4u", ignoreCase = true) ||
                item.id.startsWith("hd4u_", ignoreCase = true) ||
                item.detailPath.contains("hdhub4u", ignoreCase = true)
            )
        val isMovieLinkBdSource = !isMyFlixBdSource && !isHdHub4uSource && (
            item.source.equals("movielinkbd", ignoreCase = true) ||
                item.detailPath.contains("movielinkbd", ignoreCase = true) ||
                item.id.startsWith("mKs_", ignoreCase = true)
            )
        val isMovieBoxSource = !isMovieLinkBdSource && !isHdHub4uSource && !isMyFlixBdSource
        val hasNumericId = item.id.isNotBlank() && item.id.all(Char::isDigit)

        detailCache.getFresh(cacheKey)?.let { cached ->
            return@supervisorScope cached
        }

        if (isMyFlixBdSource) {
            val directMfDetail = runCatching { myFlixBdDirect.getDetails(item, safeMode) }
                .onFailure { err -> Log.w(TAG, "Direct MyFlixBD getDetails failed: ${err.message}") }
                .getOrNull()
            if (directMfDetail != null) {
                val enriched = if (directMfDetail.cast.isEmpty() || directMfDetail.synopsis.isBlank()) {
                    val cleanTarget = MovieBoxDirectClient.cleanSearchTitle(directMfDetail.item.title.ifBlank { item.title })
                    val mbMeta = if (cleanTarget.length >= 2) {
                        withTimeoutOrNull(2400L) {
                            runCatching {
                                val matched = movieBoxDirect.search(cleanTarget, 1, lang, safeMode)
                                    .firstOrNull { cand ->
                                        isStrictCrossSourceMatch(
                                            targetTitle = directMfDetail.item.title.ifBlank { item.title },
                                            candidateTitle = cand.title,
                                            targetYear = item.year,
                                            candidateYear = cand.year,
                                            targetIsMovie = isMovieLike(directMfDetail.item),
                                            candidateIsMovie = isMovieLike(cand)
                                        )
                                    }
                                if (matched != null) movieBoxDirect.getDetails(matched, lang, safeMode) else null
                            }.getOrNull()
                        }
                    } else null
                    if (mbMeta != null) {
                        // NEVER overwrite MyFlixBD seasons/episodes with MovieBox seasons!
                        directMfDetail.copy(
                            item = directMfDetail.item.copy(
                                rating = directMfDetail.item.rating.ifBlank { mbMeta.item.rating },
                                genres = directMfDetail.item.genres.ifEmpty { mbMeta.item.genres },
                                description = directMfDetail.item.description.ifBlank { mbMeta.synopsis }
                            ),
                            synopsis = directMfDetail.synopsis.ifBlank { mbMeta.synopsis },
                            cast = directMfDetail.cast.ifEmpty { mbMeta.cast }
                        )
                    } else directMfDetail
                } else directMfDetail
                detailCache[cacheKey] = TimedCacheEntry(enriched, System.currentTimeMillis() + CACHE_TTL_MS)
                return@supervisorScope enriched
            }
            return@supervisorScope MediaDetail(item = item)
        }

        if (isHdHub4uSource) {
            val directHdDetail = runCatching { hdHub4uDirect.getDetails(item, safeMode) }
                .onFailure { err -> Log.w(TAG, "Direct HDHub4u getDetails failed: ${err.message}") }
                .getOrNull()
            if (directHdDetail != null) {
                val enriched = if (directHdDetail.cast.isEmpty() || directHdDetail.synopsis.isBlank()) {
                    val cleanTarget = MovieBoxDirectClient.cleanSearchTitle(directHdDetail.item.title.ifBlank { item.title })
                    val mbMeta = if (cleanTarget.length >= 2) {
                        withTimeoutOrNull(2600L) {
                            runCatching {
                                val matched = movieBoxDirect.search(cleanTarget, 1, lang, safeMode)
                                    .firstOrNull { cand ->
                                        isStrictCrossSourceMatch(
                                            targetTitle = directHdDetail.item.title.ifBlank { item.title },
                                            candidateTitle = cand.title,
                                            targetYear = item.year,
                                            candidateYear = cand.year,
                                            targetIsMovie = isMovieLike(directHdDetail.item),
                                            candidateIsMovie = isMovieLike(cand)
                                        )
                                    }
                                if (matched != null) movieBoxDirect.getDetails(matched, lang, safeMode) else null
                            }.getOrNull()
                        }
                    } else null
                    if (mbMeta != null) {
                        // NEVER overwrite HDHub4u seasons/episodes with MovieBox seasons!
                        directHdDetail.copy(
                            item = directHdDetail.item.copy(
                                rating = directHdDetail.item.rating.ifBlank { mbMeta.item.rating },
                                genres = directHdDetail.item.genres.ifEmpty { mbMeta.item.genres },
                                description = directHdDetail.item.description.ifBlank { mbMeta.synopsis }
                            ),
                            synopsis = directHdDetail.synopsis.ifBlank { mbMeta.synopsis },
                            cast = directHdDetail.cast.ifEmpty { mbMeta.cast }
                        )
                    } else directHdDetail
                } else directHdDetail
                detailCache[cacheKey] = TimedCacheEntry(enriched, System.currentTimeMillis() + CACHE_TTL_MS)
                return@supervisorScope enriched
            }
            return@supervisorScope MediaDetail(item = item)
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
                                    isStrictCrossSourceMatch(
                                        targetTitle = directMlbdDetail.item.title.ifBlank { item.title },
                                        candidateTitle = cand.title,
                                        targetYear = item.year,
                                        candidateYear = cand.year,
                                        targetIsMovie = isMovieLike(directMlbdDetail.item),
                                        candidateIsMovie = isMovieLike(cand)
                                    )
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

        val expectedSeries = item.mediaType != MediaCategoryType.MOVIE ||
            item.genres.any { it.equals("anime", true) || it.equals("series", true) || it.equals("tv series", true) } ||
            Regex("""(?i)\b(?:season|s)\s*\d{1,2}\b""").containsMatchIn(item.title)
        fun detailCacheTtl(d: MediaDetail): Long =
            if (expectedSeries && d.seasons.isEmpty()) 20_000L else CACHE_TTL_MS

        if (isMovieBoxSource && hasNumericId) {
            val directDetail = runCatching { movieBoxDirect.getDetails(item, lang, safeMode) }.getOrNull()
            if (directDetail != null) {
                detailCache[cacheKey] = TimedCacheEntry(directDetail, System.currentTimeMillis() + detailCacheTtl(directDetail))
                return@supervisorScope directDetail
            }
        }

        val fallback = if (isMovieBoxSource && hasNumericId) {
            movieBoxDirect.getDetails(item, lang, safeMode)
        } else if (isMovieBoxSource) {
            val cleanTarget = MovieBoxDirectClient.cleanSearchTitle(item.title)
            val found = movieBoxDirect.search(cleanTarget, 1, lang, safeMode)
                .firstOrNull { cand ->
                    MovieBoxDirectClient.cleanSearchTitle(cand.title).equals(cleanTarget, ignoreCase = true)
                }
            if (found != null) movieBoxDirect.getDetails(found, lang, safeMode) else MediaDetail(item = item)
        } else {
            // Non-MovieBox sources NEVER hijack detail identity with a MovieBox item!
            MediaDetail(item = item)
        }
        detailCache[cacheKey] = TimedCacheEntry(fallback, System.currentTimeMillis() + detailCacheTtl(fallback))
        fallback
        }
    }

    private fun isMovieLike(item: MediaItem): Boolean {
        val hasSeasonMarker = Regex("""(?i)\b(?:season|s)\s*[-:]?\s*\d{1,2}\b""").containsMatchIn(item.title)
        return item.mediaType == MediaCategoryType.MOVIE && !hasSeasonMarker
    }

    /**
     * Strict title + year + season + mediaType (Movie vs Series) matcher for cross-source fallbacks
     * (MovieBox <-> HDHub4u <-> MyFlixBD <-> MovieLinkBD).
     * Prevents single-word or unrelated titles (e.g. "King" matching "King Kong"), wrong seasons,
     * or a Series (e.g. "Dark (Season 2)") ever cross-matching a Movie of the same name!
     */
    private fun isStrictCrossSourceMatch(
        targetTitle: String,
        candidateTitle: String,
        targetYear: String = "",
        candidateYear: String = "",
        targetIsMovie: Boolean? = null,
        candidateIsMovie: Boolean? = null
    ): Boolean {
        if (targetIsMovie != null && candidateIsMovie != null && targetIsMovie != candidateIsMovie) {
            return false
        }
        fun normalize(raw: String): String =
            cleanCrossSourceTitle(raw)
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
        val a = normalize(targetTitle)
        val b = normalize(candidateTitle)
        if (a.isBlank() || b.isBlank()) return false

        val yA = Regex("""\b(19\d{2}|20\d{2})\b""").find("$targetYear $targetTitle")?.groupValues?.getOrNull(1)?.toIntOrNull()
        val yB = Regex("""\b(19\d{2}|20\d{2})\b""").find("$candidateYear $candidateTitle")?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (yA != null && yB != null && kotlin.math.abs(yA - yB) > 1) return false

        val seRegex = Regex("""(?i)\b(?:season|s)\s*[-:]?\s*(\d{1,2})\b""")
        val seA = seRegex.find(targetTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val seB = seRegex.find(candidateTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (seA != null && seB != null && seA != seB) return false

        if (a == b) return true
        val stopWords = setOf("the", "a", "an", "of", "and", "in", "on", "to", "for", "vol")
        val tokensA = a.split(" ").filter { it.length >= 2 && it !in stopWords }
        val tokensB = b.split(" ").filter { it.length >= 2 && it !in stopWords }
        if (tokensA.isEmpty() || tokensB.isEmpty()) return a == b
        if (tokensA.size == 1 || tokensB.size == 1) {
            return tokensA == tokensB
        }
        val setA = tokensA.toSet()
        val setB = tokensB.toSet()
        val intersection = setA.intersect(setB).size
        val maxSize = maxOf(setA.size, setB.size)
        return intersection.toDouble() / maxSize.toDouble() >= 0.78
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
        forceRefresh: Boolean = false,
        awaitOnlineCaptions: Boolean = false
    ): Pair<List<StreamOption>, List<CaptionTrack>> = withContext(Dispatchers.Default) {
        if (item.source.equals("youtube", ignoreCase = true) || item.id.startsWith("yt_")) {
            return@withContext youTubeFeed.buildStreams(item) to emptyList()
        }
        supervisorScope {
        val effectiveSe = if (isMovie) 0 else season.coerceAtLeast(1)
        val effectiveEp = if (isMovie) 0 else episode.coerceAtLeast(1)
        val isMyFlixBdItem = item.source.equals("myflixbd", ignoreCase = true) ||
            item.id.startsWith("mfbd_", ignoreCase = true) ||
            item.detailPath.contains("myflixbd.", ignoreCase = true)
        val isHdHub4uItem = !isMyFlixBdItem && (
            item.source.equals("hdhub4u", ignoreCase = true) ||
                item.id.startsWith("hd4u_", ignoreCase = true) ||
                item.detailPath.contains("hdhub4u", ignoreCase = true)
            )
        val isMovieLinkBdItem = !isMyFlixBdItem && !isHdHub4uItem && (
            item.source.equals("movielinkbd", ignoreCase = true) ||
                item.detailPath.contains("movielinkbd", ignoreCase = true) ||
                item.id.startsWith("mKs_", ignoreCase = true)
            )
        val isMovieBoxItem = !isMovieLinkBdItem && !isHdHub4uItem && !isMyFlixBdItem
        val hasDirectId = item.id.isNotBlank() && item.id.all(Char::isDigit)

        val streamCacheKey = "${item.source}:${item.id}:${item.detailPath}:$isMovie:$effectiveSe:$effectiveEp:$lang"
        if (!forceRefresh) {
            streamCache.getFresh(streamCacheKey)?.let { cached ->
                if (!awaitOnlineCaptions || cached.second.isNotEmpty()) {
                    return@supervisorScope cached
                }
            }
        }

        fun decorateStream(option: StreamOption): StreamOption {
            val headers = LinkedHashMap<String, String>()
            val isHakunaUrl = option.url.contains("hakunaymatata.com", ignoreCase = true) ||
                option.url.contains("aoneroom.com", ignoreCase = true)
            if (isHakunaUrl || (isMovieBoxItem && option.headers["Referer"].isNullOrBlank())) {
                headers["User-Agent"] = MovieBoxDirectClient.CHROME_USER_AGENT
                headers["Referer"] = MovieBoxDirectClient.DEFAULT_REFERER
                headers.putAll(MovieBoxDirectClient.CHROME_VIDEO_HEADERS)
                option.headers.forEach { (k, v) ->
                    val isBlockedRef = k.equals("Referer", ignoreCase = true) && (
                        v.contains("fmoviesunblocked", ignoreCase = true) ||
                            v.contains("aoneroom.com", ignoreCase = true) ||
                            v.contains("moviebox.ph", ignoreCase = true) ||
                            v.contains("movie-box.co", ignoreCase = true)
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

        val cleanTitle = cleanCrossSourceTitle(item.title)
        val isAdultTarget = AdultContentFilter.isStrictlyAdultItem(item, trustedAdultSource = false) ||
            item.genres.any { g ->
                g.contains("18+", ignoreCase = true) ||
                    g.equals("erotic", ignoreCase = true) ||
                    g.equals("adult", ignoreCase = true)
            }
        val fallbackSafeMode = !isAdultTarget
        val inferredItemDub = CinePulseJsonParser.inferDubLabel(item.title, item.languageBadge)
        val requestedDubToken = inferredItemDub
            .takeUnless {
                it.equals("Original audio", ignoreCase = true) ||
                    it.equals("Multi Dub", ignoreCase = true) ||
                    it.equals("Multi audio", ignoreCase = true)
            }
            ?.removeSuffix(" dub")
            ?.removeSuffix(" audio")
            ?.trim()
            .orEmpty()
            .lowercase()

        fun tagOwnAudio(option: StreamOption): StreamOption {
            val decorated = decorateStream(option)
            return if (decorated.audioLanguage.isBlank() && requestedDubToken.isNotBlank()) {
                decorated.copy(audioLanguage = inferredItemDub)
            } else {
                decorated
            }
        }

        // Launch Direct MovieBox and CinePulse Worker (MovieLinkBD + Proxy) concurrently!
        val directDeferred = async {
            if (isMovieBoxItem && hasDirectId) {
                val primary = runCatching {
                    movieBoxDirect.getStreams(item.id, item.detailPath, effectiveSe, effectiveEp, lang, titleHint = item.title)
                }.getOrNull()
                if (primary != null && primary.first.isNotEmpty()) return@async primary

                if (effectiveSe == 0 || (effectiveSe == 1 && effectiveEp == 1)) {
                    val altSe = if (effectiveSe == 0) 1 else 0
                    val altEp = if (effectiveEp == 0) 1 else 0
                    runCatching {
                        movieBoxDirect.getStreams(item.id, item.detailPath, altSe, altEp, lang, titleHint = item.title)
                    }.getOrNull()
                } else {
                    null
                }
            } else {
                null
            }
        }

        val workerDeferred = async<Pair<List<StreamOption>, List<CaptionTrack>>?> { null }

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

        if (isMyFlixBdItem) {
            runCatching {
                myFlixBdDirect.getStreams(item, isMovie, effectiveSe, effectiveEp)
            }.onFailure { err ->
                Log.w(TAG, "Direct MyFlixBD getStreams failed: ${err.message}")
            }.getOrNull()?.let { (s, c) ->
                collectedStreams.addAll(s.map(::decorateStream))
                collectedCaptions.addAll(c)
            }
            if (collectedStreams.isEmpty() && cleanTitle.length >= 2) {
                val mbFallback = runCatching {
                    val matched = movieBoxDirect.search(cleanTitle, 1, lang, safeMode = fallbackSafeMode)
                        .firstOrNull {
                            it.id.all(Char::isDigit) && isStrictCrossSourceMatch(
                                targetTitle = item.title,
                                candidateTitle = it.title,
                                targetYear = item.year,
                                candidateYear = it.year,
                                targetIsMovie = isMovie,
                                candidateIsMovie = isMovieLike(it)
                            )
                        }
                    if (matched != null) {
                        movieBoxDirect.getStreams(matched.id, matched.detailPath, effectiveSe, effectiveEp, lang)
                    } else null
                }.getOrNull()
                if (mbFallback != null && mbFallback.first.isNotEmpty()) {
                    collectedStreams.addAll(mbFallback.first.map(::decorateStream))
                    collectedCaptions.addAll(mbFallback.second)
                } else {
                    val mlbdMatch = runCatching {
                        movieLinkBdDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode)
                            .firstOrNull {
                                isStrictCrossSourceMatch(
                                    targetTitle = item.title,
                                    candidateTitle = it.title,
                                    targetYear = item.year,
                                    candidateYear = it.year,
                                    targetIsMovie = isMovie,
                                    candidateIsMovie = isMovieLike(it)
                                )
                            }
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
        } else if (isHdHub4uItem) {
            // Direct HDHub4u 4K (2160p / 1080p / 720p / 480p) Cloudflare R2 / PixelDrain stream extraction
            runCatching {
                hdHub4uDirect.getStreams(item, isMovie, effectiveSe, effectiveEp)
            }.onFailure { err ->
                Log.w(TAG, "Direct HDHub4u getStreams failed: ${err.message}")
            }.getOrNull()?.let { (s, c) ->
                collectedStreams.addAll(s.map(::decorateStream))
                collectedCaptions.addAll(c)
            }
            // Smart cross-source fallback to MovieBox / MyFlixBD / MovieLinkBD if an HDHub4u title has no playable link
            if (collectedStreams.isEmpty() && cleanTitle.length >= 2) {
                val mbFallback = runCatching {
                    val matched = movieBoxDirect.search(cleanTitle, 1, lang, safeMode = fallbackSafeMode)
                        .firstOrNull {
                            it.id.all(Char::isDigit) && isStrictCrossSourceMatch(
                                targetTitle = item.title,
                                candidateTitle = it.title,
                                targetYear = item.year,
                                candidateYear = it.year,
                                targetIsMovie = isMovie,
                                candidateIsMovie = isMovieLike(it)
                            )
                        }
                    if (matched != null) {
                        movieBoxDirect.getStreams(matched.id, matched.detailPath, effectiveSe, effectiveEp, lang)
                    } else null
                }.getOrNull()
                if (mbFallback != null && mbFallback.first.isNotEmpty()) {
                    collectedStreams.addAll(mbFallback.first.map(::decorateStream))
                    collectedCaptions.addAll(mbFallback.second)
                }
                if (collectedStreams.isEmpty()) {
                    val mfMatch = runCatching {
                        myFlixBdDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode)
                            .firstOrNull {
                                isStrictCrossSourceMatch(
                                    targetTitle = item.title,
                                    candidateTitle = it.title,
                                    targetYear = item.year,
                                    candidateYear = it.year,
                                    targetIsMovie = isMovie,
                                    candidateIsMovie = isMovieLike(it)
                                )
                            }
                    }.getOrNull()
                    if (mfMatch != null) {
                        runCatching {
                            myFlixBdDirect.getStreams(mfMatch, isMovie, effectiveSe, effectiveEp)
                        }.getOrNull()?.let { (s, c) ->
                            collectedStreams.addAll(s.map(::decorateStream))
                            collectedCaptions.addAll(c)
                        }
                    }
                }
                if (collectedStreams.isEmpty()) {
                    val mlbdMatch = runCatching {
                        movieLinkBdDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode)
                            .firstOrNull {
                                isStrictCrossSourceMatch(
                                    targetTitle = item.title,
                                    candidateTitle = it.title,
                                    targetYear = item.year,
                                    candidateYear = it.year,
                                    targetIsMovie = isMovie,
                                    candidateIsMovie = isMovieLike(it)
                                )
                            }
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
                    movieBoxDirect.search(cleanTitle, 1, lang, safeMode = fallbackSafeMode)
                }.getOrDefault(emptyList())
                    .firstOrNull {
                        it.id.all(Char::isDigit) && isStrictCrossSourceMatch(
                            targetTitle = item.title,
                            candidateTitle = it.title,
                            targetYear = item.year,
                            candidateYear = it.year,
                            targetIsMovie = isMovie,
                            candidateIsMovie = isMovieLike(it)
                        )
                    }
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
            // If MovieBox flags hasResource=false, kick off cross-source fallback immediately in parallel!
            val eagerCrossFallbackDef = if (!item.hasResource && cleanTitle.length >= 2) {
                async {
                    runCatching {
                        getCrossSourceFallbackStreams(item, isMovie, effectiveSe, effectiveEp)
                    }.getOrNull()
                }
            } else null

            // For MovieBox titles: Direct MovieBox responds in ~300ms — NEVER block it waiting 8s for Worker!
            val directRes = directDeferred.await()
            if (directRes != null) {
                collectedStreams.addAll(directRes.first.map(::tagOwnAudio))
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

            if (collectedStreams.isEmpty() && eagerCrossFallbackDef != null) {
                eagerCrossFallbackDef.await()?.let { (s, c) ->
                    collectedStreams.addAll(s.map(::decorateStream))
                    collectedCaptions.addAll(c)
                }
            }

            // Cross-match clean base title on Direct MovieBox if still empty (never pollute query with dub suffix!)
            if (collectedStreams.isEmpty() && cleanTitle.length >= 2) {
                val candidates = runCatching {
                    movieBoxDirect.search(cleanTitle, 1, lang, safeMode = fallbackSafeMode)
                }.getOrDefault(emptyList())
                    .filter {
                        it.id.all(Char::isDigit) &&
                            it.id != item.id &&
                            isStrictCrossSourceMatch(
                                targetTitle = item.title,
                                candidateTitle = it.title,
                                targetYear = item.year,
                                candidateYear = it.year,
                                targetIsMovie = isMovie,
                                candidateIsMovie = isMovieLike(it)
                            )
                    }
                val matched = if (requestedDubToken.isNotBlank()) {
                    candidates.firstOrNull { cand ->
                        val candDub = CinePulseJsonParser.inferDubLabel(cand.title, cand.languageBadge).lowercase()
                        candDub.contains(requestedDubToken)
                    } ?: candidates.firstOrNull()
                } else {
                    candidates.firstOrNull()
                }
                if (matched != null) {
                    runCatching {
                        movieBoxDirect.getStreams(matched.id, matched.detailPath, effectiveSe, effectiveEp, lang)
                    }.getOrNull()?.let { fallbackPlay ->
                        collectedStreams.addAll(fallbackPlay.first.map(::tagOwnAudio))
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
            // Instant-Start Rule: NEVER block initial playback 2.6-4.2s waiting for optional cross-source HD upgrades
            // when MovieBox already returned playable full-length streams! Only run synchronous cross-source fallback
            // when MovieBox returned empty or VIP-preview-only streams (with a generous 7.5s budget so HDHub4u/MLBD/MyFlixBD succeed).
            val hasOnlyPreviewStreams = collectedStreams.isNotEmpty() &&
                collectedStreams.all { it.label.contains("15m Preview", ignoreCase = true) }
            val needAnyStream = collectedStreams.isEmpty() || hasOnlyPreviewStreams
            val fallbackTimeoutMs = 7_500L
            if (needAnyStream && cleanTitle.length >= 2 && !looksMusicOrYouTubeResolvable) {
                val targetKey = cleanTitle.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
                if (targetKey.length >= 2) {
                    val hdUpDef = async {
                        withTimeoutOrNull(fallbackTimeoutMs) {
                            runCatching {
                                val hit = hdHub4uDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode).firstOrNull { h ->
                                    isStrictCrossSourceMatch(
                                        targetTitle = item.title,
                                        candidateTitle = h.title,
                                        targetYear = item.year,
                                        candidateYear = h.year,
                                        targetIsMovie = isMovie,
                                        candidateIsMovie = isMovieLike(h)
                                    )
                                } ?: return@runCatching null
                                hdHub4uDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                            }.getOrNull()
                        }
                    }
                    val mlUpDef = async {
                        withTimeoutOrNull(fallbackTimeoutMs) {
                            runCatching {
                                val hit = movieLinkBdDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode).firstOrNull { h ->
                                    isStrictCrossSourceMatch(
                                        targetTitle = item.title,
                                        candidateTitle = h.title,
                                        targetYear = item.year,
                                        candidateYear = h.year,
                                        targetIsMovie = isMovie,
                                        candidateIsMovie = isMovieLike(h)
                                    )
                                } ?: return@runCatching null
                                movieLinkBdDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                            }.getOrNull()
                        }
                    }
                    val mfUpDef = async {
                        withTimeoutOrNull(fallbackTimeoutMs) {
                            runCatching {
                                val hit = myFlixBdDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode).firstOrNull { h ->
                                    isStrictCrossSourceMatch(
                                        targetTitle = item.title,
                                        candidateTitle = h.title,
                                        targetYear = item.year,
                                        candidateYear = h.year,
                                        targetIsMovie = isMovie,
                                        candidateIsMovie = isMovieLike(h)
                                    )
                                } ?: return@runCatching null
                                myFlixBdDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                            }.getOrNull()
                        }
                    }
                    listOf(mlUpDef, mfUpDef, hdUpDef).forEach { def ->
                        def.await()?.let { (s, c) ->
                            val picked = s.filterNot { it.label.contains("15m Preview", ignoreCase = true) }
                                .map(::decorateStream)
                            if (picked.isNotEmpty()) {
                                collectedStreams.addAll(picked)
                                collectedCaptions.addAll(c)
                            }
                        }
                    }
                }
            }
        }

        // Cinema-grade 4K -> 1080p -> 720p quality ranking with strict requested-dub language priority
        fun highQualityScore(option: StreamOption): Int {
            val qLower = "${option.quality} ${option.label}".lowercase()
            val audioLower = "${option.audioLanguage} ${option.label}".lowercase()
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
            val dubMatchBonus = when {
                requestedDubToken.isBlank() || requestedDubToken == "dual" -> 0
                audioLower.contains(requestedDubToken) -> 1000
                audioLower.contains("dual") || audioLower.contains("multi") -> 400
                else -> -500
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
                else -> 40
            }
            val previewPenalty = if (option.label.contains("15m Preview", ignoreCase = true)) -2000 else 0
            return dubMatchBonus + qualityScore + formatBonus + sourceBonus + previewPenalty
        }

        val rankedStreams = collectedStreams
            .distinctBy { it.url }
            .sortedByDescending { highQualityScore(it) }

        // Only block getStreams() on external caption/OpenSubtitles lookups when explicitly requested
        // (e.g., offline downloads). During live playback, CinePulseViewModel loads captions in the
        // background via startBanglaCaptionResolution() so the video starts immediately (saves up to 8s!).
        if (awaitOnlineCaptions && rankedStreams.isNotEmpty()) {
            if (collectedCaptions.isEmpty() && isMovieBoxItem && hasDirectId) {
                val firstStreamId = rankedStreams.firstOrNull { !it.id.startsWith("stream_") }?.id.orEmpty()
                if (firstStreamId.isNotBlank()) {
                    val directCaps = withTimeoutOrNull(2500L) {
                        runCatching { movieBoxDirect.getCaptions(item.id, firstStreamId, item.detailPath) }
                            .getOrDefault(emptyList())
                    }.orEmpty()
                    if (directCaps.isNotEmpty()) {
                        collectedCaptions.addAll(directCaps)
                    }
                }
            }

            val hasRealBangla = collectedCaptions.any { BanglaSubtitleEngine.isBengaliTrack(it) }
            val subtitleLookupTitle = MovieBoxDirectClient.cleanDubBaseTitle(item.title).ifBlank { cleanTitle }
            if ((collectedCaptions.isEmpty() || !hasRealBangla) && subtitleLookupTitle.length >= 2) {
                val onlineSubs = withTimeoutOrNull(5500L) {
                    runCatching {
                        BanglaSubtitleEngine.fetchOnlineSubtitles(
                            title = subtitleLookupTitle,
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
        }
        val dedupedCaptions = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(collectedCaptions)

        val result = rankedStreams to dedupedCaptions
        val hasFullLengthStream = rankedStreams.any { !it.label.contains("15m Preview", ignoreCase = true) }
        if (hasFullLengthStream) {
            putBounded(streamCache, streamCacheKey, TimedCacheEntry(result, System.currentTimeMillis() + CACHE_TTL_MS))
        }
        result
        }
    }

    suspend fun getCaptions(subjectId: String, streamId: String, detailPath: String = "movie"): List<CaptionTrack> {
        val direct = runCatching { movieBoxDirect.getCaptions(subjectId, streamId, detailPath) }
            .getOrDefault(emptyList())
        return BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(direct)
    }

    /**
     * Queries non-MovieBox sources (HDHub4u & MovieLinkBD) in parallel when MovieBox returns a
     * discontinued-version decoy notice clip instead of the actual movie/episode.
     */
    suspend fun getCrossSourceFallbackStreams(
        item: MediaItem,
        isMovie: Boolean,
        season: Int,
        episode: Int
    ): Pair<List<StreamOption>, List<CaptionTrack>> = supervisorScope {
        val cleanTitle = cleanCrossSourceTitle(item.title)
        if (cleanTitle.length < 2) return@supervisorScope emptyList<StreamOption>() to emptyList()
        val effectiveSe = if (isMovie) 0 else season.coerceAtLeast(1)
        val effectiveEp = if (isMovie) 0 else episode.coerceAtLeast(1)
        val targetKey = cleanTitle.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
        if (targetKey.length < 2) return@supervisorScope emptyList<StreamOption>() to emptyList()
        val isAdultTarget = AdultContentFilter.isStrictlyAdultItem(item, trustedAdultSource = false) ||
            item.genres.any { g ->
                g.contains("18+", ignoreCase = true) ||
                    g.equals("erotic", ignoreCase = true) ||
                    g.equals("adult", ignoreCase = true)
            }
        val fallbackSafeMode = !isAdultTarget

        fun decorateBackup(option: StreamOption): StreamOption {
            val headers = LinkedHashMap<String, String>()
            headers["User-Agent"] = MovieBoxDirectClient.CHROME_USER_AGENT
            option.headers.forEach { (k, v) -> if (v.isNotBlank()) headers[k] = v }
            return option.copy(headers = headers)
        }

        val hdDef = async {
            withTimeoutOrNull(7500L) {
                runCatching {
                    val hit = hdHub4uDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode).firstOrNull { h ->
                        isStrictCrossSourceMatch(
                            targetTitle = item.title,
                            candidateTitle = h.title,
                            targetYear = item.year,
                            candidateYear = h.year,
                            targetIsMovie = isMovie,
                            candidateIsMovie = isMovieLike(h)
                        )
                    } ?: return@runCatching null
                    hdHub4uDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                }.getOrNull()
            }
        }
        val mfDef = async {
            withTimeoutOrNull(7500L) {
                runCatching {
                    val hit = myFlixBdDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode).firstOrNull { h ->
                        isStrictCrossSourceMatch(
                            targetTitle = item.title,
                            candidateTitle = h.title,
                            targetYear = item.year,
                            candidateYear = h.year,
                            targetIsMovie = isMovie,
                            candidateIsMovie = isMovieLike(h)
                        )
                    } ?: return@runCatching null
                    myFlixBdDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                }.getOrNull()
            }
        }
        val mlDef = async {
            withTimeoutOrNull(7500L) {
                runCatching {
                    val hit = movieLinkBdDirect.search(cleanTitle, 1, safeMode = fallbackSafeMode).firstOrNull { h ->
                        isStrictCrossSourceMatch(
                            targetTitle = item.title,
                            candidateTitle = h.title,
                            targetYear = item.year,
                            candidateYear = h.year,
                            targetIsMovie = isMovie,
                            candidateIsMovie = isMovieLike(h)
                        )
                    } ?: return@runCatching null
                    movieLinkBdDirect.getStreams(hit, isMovie, effectiveSe, effectiveEp)
                }.getOrNull()
            }
        }

        val streams = mutableListOf<StreamOption>()
        val captions = mutableListOf<CaptionTrack>()
        hdDef.await()?.let { (s, c) ->
            streams.addAll(s.map(::decorateBackup))
            captions.addAll(c)
        }
        mfDef.await()?.let { (s, c) ->
            streams.addAll(s.map(::decorateBackup))
            captions.addAll(c)
        }
        mlDef.await()?.let { (s, c) ->
            streams.addAll(s.map(::decorateBackup))
            captions.addAll(c)
        }
        streams.distinctBy { it.url } to captions.distinctBy { it.url }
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
            .filter { cand ->
                cand.id.all(Char::isDigit) &&
                    isStrictCrossSourceMatch(
                        targetTitle = rawTitle,
                        candidateTitle = cand.title,
                        targetIsMovie = isMovie,
                        candidateIsMovie = isMovieLike(cand)
                    )
            }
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

        val dir = cacheDir
        suspend fun translate(candidates: List<CaptionTrack>): BanglaSubtitleResult {
            if (candidates.isEmpty()) {
                return BanglaSubtitleResult(
                    captions = emptyList(),
                    banglaTrack = null,
                    translatedSuccess = false,
                    errorMessage = "No subtitle source found for this title"
                )
            }
            if (dir == null) {
                return BanglaSubtitleResult(
                    captions = candidates,
                    banglaTrack = BanglaSubtitleEngine.pickPreferredBanglaTrack(candidates),
                    translatedSuccess = false
                )
            }
            return runCatching {
                BanglaSubtitleEngine.ensureBanglaSubtitleDetailed(
                    cacheDir = dir,
                    captions = candidates,
                    mediaTitle = item.title,
                    season = season,
                    episode = episode
                )
            }.getOrElse { err ->
                BanglaSubtitleResult(
                    captions = candidates,
                    banglaTrack = null,
                    translatedSuccess = false,
                    errorMessage = err.localizedMessage
                )
            }
        }

        var workingResult = translate(working)
        val invalidUrls = LinkedHashSet<String>()
        workingResult.failedSourceUrl?.takeIf { it.isNotBlank() }?.let { invalidUrls.add(it) }

        // MovieBox frequently serves 34-byte placeholder caption files ("1\n00:00:09,360 --> 00:00:10,560\n\n")
        // for episodes, or no caption at all. When the upstream track is broken/empty, automatically fall
        // back to real OpenSubtitles/Stremio tracks (including human Bangla when available) and translate.
        if (workingResult.banglaTrack == null) {
            val cleanTitle = MovieBoxDirectClient.cleanDubBaseTitle(item.title)
                .ifBlank { MovieBoxDirectClient.cleanSearchTitle(item.title) }
            val onlineCaps = if (cleanTitle.length >= 2) {
                withTimeoutOrNull(6500L) {
                    runCatching {
                        BanglaSubtitleEngine.fetchOnlineSubtitles(
                            title = cleanTitle,
                            year = item.year,
                            isMovie = isMovie,
                            season = season,
                            episode = episode
                        )
                    }.getOrDefault(emptyList())
                }.orEmpty()
            } else {
                emptyList()
            }
            val sourceBroken = workingResult.failedSourceUrl != null ||
                workingResult.errorMessage?.contains("empty subtitle", ignoreCase = true) == true ||
                workingResult.errorMessage?.contains("Could not download subtitle", ignoreCase = true) == true
            val fallbackCaps = if (onlineCaps.isNotEmpty()) {
                onlineCaps
            } else if (sourceBroken && item.title.isNotBlank()) {
                runCatching {
                    findCrossSourceCaptionsByTitle(item.title, isMovie, season, episode)
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val remainingWorking = working.filterNot { it.url in invalidUrls }
            val mergedCandidates = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                (fallbackCaps + remainingWorking).distinctBy { it.url.trim() }
            )
            if (mergedCandidates.isNotEmpty() &&
                mergedCandidates.map { it.url } != working.map { it.url }
            ) {
                val retryResult = translate(mergedCandidates)
                retryResult.failedSourceUrl?.takeIf { it.isNotBlank() }?.let { invalidUrls.add(it) }
                workingResult = when {
                    retryResult.banglaTrack != null -> {
                        val retryUrls = retryResult.captions.map { it.url }.toSet()
                        retryResult.copy(
                            captions = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                                (retryResult.captions + remainingWorking.filterNot { it.url in retryUrls }).distinctBy { it.url.trim() }
                            ),
                            invalidUrls = invalidUrls.toSet()
                        )
                    }
                    sourceBroken -> retryResult.copy(
                        captions = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                            (fallbackCaps + remainingWorking).distinctBy { it.url.trim() }
                        ),
                        invalidUrls = invalidUrls.toSet()
                    )
                    else -> workingResult.copy(
                        captions = BanglaSubtitleEngine.orderCaptionsWithBengaliFirst(
                            (fallbackCaps + working).distinctBy { it.url.trim() }
                        ),
                        invalidUrls = invalidUrls.toSet()
                    )
                }
            } else {
                workingResult = workingResult.copy(invalidUrls = invalidUrls.toSet())
            }
        } else {
            workingResult = workingResult.copy(invalidUrls = invalidUrls.toSet())
        }
        return workingResult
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
        return emptyList()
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
        val directRes = withTimeoutOrNull(4500L) { directDeferred.await() } ?: (emptyList<CommentItem>() to 0)
        return@supervisorScope directRes
    }

    suspend fun getStaffDetail(member: CastMember, safeMode: Boolean): StaffDetail {
        val hasDirectStaffId = member.id.isNotBlank() && !member.id.startsWith("cast_")
        if (hasDirectStaffId && member.id.all(Char::isDigit)) {
            val directStaff = runCatching { movieBoxDirect.getStaffDetail(member, safeMode) }.getOrNull()
            if (directStaff != null && (directStaff.works.isNotEmpty() || directStaff.bio.isNotBlank())) {
                return directStaff
            }
        }
        val works = runCatching {
            search(member.name, 1, ContentSource.ALL, safeMode)
        }.getOrDefault(emptyList())
        return StaffDetail(member = member, works = works)
    }

    suspend fun getStatus(): ApiStatusInfo {
        return movieBoxDirect.ping().copy(
            statusText = "Multi-Server Direct Engine Active"
        )
    }
}
