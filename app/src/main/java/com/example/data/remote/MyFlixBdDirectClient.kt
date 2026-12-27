package com.example.data.remote

import android.util.Log
import com.example.data.model.AdultContentFilter
import com.example.data.model.CaptionTrack
import com.example.data.model.CategoryPurityFilter
import com.example.data.model.EpisodeInfo
import com.example.data.model.HomeFeed
import com.example.data.model.HomeSection
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.SeasonInfo
import com.example.data.model.StreamOption
import com.example.data.model.deduplicateByCanonicalTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private data class MyFlixTimedCache<T>(
    val value: T,
    val expiresAtMs: Long
)

private data class MyFlixWatchCdnPayload(
    val srcUrl: String,
    val posterUrl: String,
    val epBase: String,
    val episodes: List<Int>,
    val seasons: List<Pair<Int, String>>,
    val captions: List<CaptionTrack>
)

private data class MyFlixDownloadGate(
    val quality: String,
    val format: String,
    val language: String,
    val sizeBytes: Long,
    val mirrors: List<String>
)

/**
 * Direct MyFlixBD client (4th live CineNova source):
 * - Ultra-fast WordPress REST JSON catalog (/wp-json/wp/v2/movie & tv_show) with zero Cloudflare challenge
 * - Massive Bangla, Bangla Dubbed, Bangla TV Shows, Bollywood, South Indian, K-Drama & Anime library
 * - Dual-engine playback:
 *   1) Direct Adaptive HLS (play.watchcdn1.space -> video.videomedio.space/.../master.m3u8, Multi-Audio)
 *   2) Direct HubCloud -> Cloudflare R2 / PixelDrain MP4/MKV fallback (downloadd.space / fifadekho.com)
 */
class MyFlixBdDirectClient(
    private val hdHub4uDirect: HdHub4uDirectClient = HdHub4uDirectClient()
) {

    companion object {
        private const val TAG = "MyFlixBdDirect"
        private const val CACHE_TTL_MS = 180_000L
        const val BASE_URL = "https://myflixbd.to"
        const val PLAYER_HOST = "https://play.watchcdn1.space"

        fun activeBaseUrl(): String =
            RemoteHotPatchRuntime.myFlixBdDomain
                .takeIf { it.startsWith("https://", ignoreCase = true) }
                ?.trimEnd('/')
                ?: BASE_URL

        // Verified WordPress taxonomy IDs on myflixbd.to
        private const val MOVIE_GENRE_18 = 179
        private const val MOVIE_GENRE_BANGLA = 120
        private const val MOVIE_GENRE_BANGLA_DUB = 118
        private const val MOVIE_GENRE_HINDI = 92
        private const val MOVIE_GENRE_HINDI_DUB = 98
        private const val MOVIE_GENRE_SOUTH = 99
        private const val MOVIE_GENRE_HOLLYWOOD = 94
        private const val MOVIE_GENRE_KDRAMA = 129
        private const val MOVIE_GENRE_ANIME = 166
        private const val MOVIE_GENRE_ACTION = 93
        private const val MOVIE_GENRE_THRILLER = 106
        private const val MOVIE_GENRE_HORROR = 105
        private const val MOVIE_GENRE_ROMANCE = 89

        private const val TV_GENRE_BANGLA = 138
        private const val TV_GENRE_BANGLA_DUB = 159
        private const val TV_GENRE_HINDI = 115
        private const val TV_GENRE_HOLLYWOOD = 112
        private const val TV_GENRE_KDRAMA = 103
        private const val TV_GENRE_ANIME = 131

        private val REGEX_HTML_TAG = Regex("""<[^>]+>""")
        private val REGEX_YEAR = Regex("""\b(19\d{2}|20\d{2})\b""")
        private val REGEX_SEASON = Regex("""(?i)\b(?:season|s)\s*[-:]?\s*(\d{1,2})\b""")
        private val REGEX_WATCHCDN_URL = Regex("""https?://play\.watchcdn1\.space/[^"'\s<>]+""", RegexOption.IGNORE_CASE)
        private val REGEX_DOWNLOAD_GATE = Regex("""https?://(?:downloadd\.space|fifadekho\.com)/[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE)
        private val REGEX_SCRIPT_D = Regex("""<script[^>]*id=["']d["'][^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
        private val REGEX_NOISE_SUFFIX = Regex(
            """(?i)\s*(?:Watch\s+Online(?:\s+And\s+Download)?|Full\s+Movie\s+Download|WEB-DL|WEBRip|BluRay|HDRip|HDTC|HQ-HDTC|HDCAM|Dual\s+Audio|Multi\s+Audio|\[[^\]]*]|\u201c[^\u201d]*\u201d|"[^"]*").*$"""
        )

        private fun decodeHtmlEntities(raw: String): String =
            raw.replace("&amp;", "&")
                .replace("&#038;", "&")
                .replace("&#8211;", "-")
                .replace("&#8212;", "-")
                .replace("&#8217;", "'")
                .replace("&#039;", "'")
                .replace("&#8220;", "\"")
                .replace("&#8221;", "\"")
                .replace("&quot;", "\"")
                .replace("&nbsp;", " ")
                .replace(Regex("""\s+"""), " ")
                .trim()

        private fun cleanDisplayTitle(rawTitle: String): String {
            val decoded = decodeHtmlEntities(REGEX_HTML_TAG.replace(rawTitle, " "))
            val stripped = decoded
                .replace(Regex("""(?i)\s*Watch\s+Online(?:\s+And\s+Download)?.*$"""), "")
                .replace(Regex("""(?i)\s*(?:"WEB-DL"|"HDTC"|"HD"|"CAM"|WEB-DL|WEBRip|BluRay|HDRip)\s*$"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim(' ', '-', '|', '–', '—')
            return stripped.ifBlank { decoded }
        }

        private fun inferLanguageBadge(rawTitle: String, isBanglaHint: Boolean = false): String {
            val l = rawTitle.lowercase(Locale.US)
            return when {
                "bangla dub" in l || "bengali dub" in l -> "Bangla Dub"
                "bangla" in l || "bengali" in l || isBanglaHint -> "Bangla"
                "dual audio" in l && "hindi" in l -> "Dual Hindi"
                "multi" in l && "hindi" in l -> "Multi Hindi"
                "hindi dub" in l || "[hindi" in l || "hindi-" in l -> "Hindi"
                "south" in l || "telugu" in l || "tamil" in l -> "South"
                "korean" in l || "k-drama" in l -> "Korean"
                else -> ""
            }
        }

        private fun inferQualityBadge(rawTitle: String): String {
            val l = rawTitle.lowercase(Locale.US)
            return when {
                "4k" in l || "2160p" in l || "uhd" in l -> "4K"
                "1080p" in l || "web-dl" in l || "bluray" in l || "webrip" in l -> "1080p"
                "720p" in l || "hdrip" in l -> "720p"
                "hdtc" in l || "hdcam" in l || "cam" in l -> "HDTC"
                else -> "HD"
            }
        }

        private fun extractBalancedJson(source: String, marker: String): String {
            val idx = source.indexOf(marker)
            if (idx < 0) return ""
            val start = source.indexOf('{', idx)
            if (start < 0) return ""
            var depth = 0
            var inStr = false
            var esc = false
            for (i in start until source.length) {
                val ch = source[i]
                if (inStr) {
                    if (esc) esc = false
                    else if (ch == '\\') esc = true
                    else if (ch == '"') inStr = false
                    continue
                }
                if (ch == '"') {
                    inStr = true
                    continue
                }
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
            return ""
        }
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
            .dns(CineNovaNetworkEngine.dohDns)
            .connectTimeout(9, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val homeCache = ConcurrentHashMap<String, MyFlixTimedCache<HomeFeed>>()
    private val listCache = ConcurrentHashMap<String, MyFlixTimedCache<List<MediaItem>>>()
    private val detailCache = ConcurrentHashMap<String, MyFlixTimedCache<MediaDetail>>()
    private val streamCache = ConcurrentHashMap<String, MyFlixTimedCache<Pair<List<StreamOption>, List<CaptionTrack>>>>()
    private val postContentCache = ConcurrentHashMap<String, MyFlixTimedCache<String>>()

    private fun httpGet(url: String, referer: String = "${activeBaseUrl()}/"): String = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
            .header("Accept", "application/json,text/html,*/*")
            .header("Accept-Language", "en-US,en;q=0.9,bn;q=0.8")
            .apply { if (referer.isNotBlank()) header("Referer", referer) }
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use ""
            res.body?.string().orEmpty()
        }
    }.getOrDefault("")

    private fun parseWpPost(
        obj: JSONObject,
        isSeries: Boolean,
        safeMode: Boolean,
        isBanglaHint: Boolean = false
    ): MediaItem? {
        val wpId = obj.optInt("id", 0)
        if (wpId <= 0) return null

        // Filter 18+ genre when safeMode is active
        if (safeMode) {
            val mg = obj.optJSONArray("movie_genre")
            if (mg != null) {
                for (i in 0 until mg.length()) {
                    if (mg.optInt(i) == MOVIE_GENRE_18) return null
                }
            }
        }

        val rawTitle = obj.optJSONObject("title")?.optString("rendered").orEmpty()
        val displayTitle = cleanDisplayTitle(rawTitle)
        if (displayTitle.isBlank()) return null

        val link = obj.optString("link").trim()
        val dateStr = obj.optString("date").trim().take(10)
        val year = REGEX_YEAR.find(rawTitle)?.groupValues?.getOrNull(1)
            ?: dateStr.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty()

        val embedded = obj.optJSONObject("_embedded")
        val mediaArr = embedded?.optJSONArray("wp:featuredmedia")
        val mediaObj = mediaArr?.optJSONObject(0)
        val posterUrl = mediaObj?.optJSONObject("media_details")
            ?.optJSONObject("sizes")
            ?.let { sizes ->
                sizes.optJSONObject("medium")?.optString("source_url")
                    ?.takeIf { it.startsWith("http") }
                    ?: sizes.optJSONObject("large")?.optString("source_url")
                        ?.takeIf { it.startsWith("http") }
            }
            ?: mediaObj?.optString("source_url")?.takeIf { it.startsWith("http") }
            ?: ""

        if (posterUrl.isBlank()) return null

        val contentHtml = obj.optJSONObject("content")?.optString("rendered").orEmpty()
        if (contentHtml.isNotBlank() && link.isNotBlank()) {
            if (postContentCache.size >= 120) {
                val itKeys = postContentCache.keys.iterator()
                var dropped = 0
                while (itKeys.hasNext() && dropped < 30) {
                    itKeys.next(); itKeys.remove(); dropped++
                }
            }
            postContentCache[link] = MyFlixTimedCache(contentHtml, System.currentTimeMillis() + CACHE_TTL_MS)
        }

        val langBadge = inferLanguageBadge(rawTitle, isBanglaHint)
        val qualityBadge = inferQualityBadge(rawTitle)
        val mediaType = when {
            isSeries && "anime" in rawTitle.lowercase(Locale.US) -> MediaCategoryType.ANIME
            isSeries -> MediaCategoryType.SERIES
            else -> MediaCategoryType.MOVIE
        }

        val item = MediaItem(
            id = if (isSeries) "mfbd_tv_$wpId" else "mfbd_mv_$wpId",
            title = displayTitle,
            posterUrl = posterUrl,
            backdropUrl = posterUrl,
            year = year,
            releaseDate = dateStr,
            mediaType = mediaType,
            genres = buildList {
                if (isBanglaHint || "bangla" in rawTitle.lowercase(Locale.US)) add("Bangla")
                if ("hindi" in rawTitle.lowercase(Locale.US)) add("Hindi")
                if ("k-drama" in rawTitle.lowercase(Locale.US) || "korean" in rawTitle.lowercase(Locale.US)) add("K-Drama")
                if ("anime" in rawTitle.lowercase(Locale.US)) add("Anime")
                if (isEmpty()) add(if (isSeries) "Series" else "Movie")
            },
            qualityBadge = qualityBadge,
            languageBadge = langBadge,
            detailPath = link,
            source = "myflixbd"
        )
        if (safeMode && (AdultContentFilter.isStrictlyAdultItem(item, trustedAdultSource = false) || CategoryPurityFilter.isAdultLeak(item))) {
            return null
        }
        return item
    }

    private fun fetchWpList(
        endpoint: String,
        isSeries: Boolean,
        safeMode: Boolean,
        isBanglaHint: Boolean = false
    ): List<MediaItem> {
        val raw = httpGet("${activeBaseUrl()}/wp-json/wp/v2/$endpoint")
        if (raw.isBlank() || !raw.trimStart().startsWith("[")) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<MediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parseWpPost(obj, isSeries, safeMode, isBanglaHint)?.let(out::add)
        }
        return out
    }

    suspend fun getHome(safeMode: Boolean = true): HomeFeed = withContext(Dispatchers.IO) {
        val cacheKey = "home:$safeMode"
        val now = System.currentTimeMillis()
        homeCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@withContext it.value }

        val exclude18 = if (safeMode) "&movie_genre_exclude=$MOVIE_GENRE_18" else ""
        val feed = supervisorScope {
            val latestMoviesDef = async {
                fetchWpList("movie?per_page=16&_embed=wp:featuredmedia$exclude18", isSeries = false, safeMode = safeMode)
            }
            val banglaMoviesDef = async {
                fetchWpList(
                    "movie?movie_genre=$MOVIE_GENRE_BANGLA,$MOVIE_GENRE_BANGLA_DUB&per_page=16&_embed=wp:featuredmedia$exclude18",
                    isSeries = false,
                    safeMode = safeMode,
                    isBanglaHint = true
                )
            }
            val banglaSeriesDef = async {
                fetchWpList(
                    "tv_show?tv_genre=$TV_GENRE_BANGLA,$TV_GENRE_BANGLA_DUB&per_page=14&_embed=wp:featuredmedia",
                    isSeries = true,
                    safeMode = safeMode,
                    isBanglaHint = true
                )
            }
            val latestSeriesDef = async {
                fetchWpList("tv_show?per_page=14&_embed=wp:featuredmedia", isSeries = true, safeMode = safeMode)
            }

            val latestMovies = withTimeoutOrNull(7000L) { latestMoviesDef.await() }.orEmpty()
            val banglaMovies = withTimeoutOrNull(7000L) { banglaMoviesDef.await() }.orEmpty()
            val banglaSeries = withTimeoutOrNull(7000L) { banglaSeriesDef.await() }.orEmpty()
            val latestSeries = withTimeoutOrNull(7000L) { latestSeriesDef.await() }.orEmpty()

            val sections = buildList {
                if (banglaMovies.isNotEmpty() || banglaSeries.isNotEmpty()) {
                    add(
                        HomeSection(
                            id = "myflixbd:bangla_special",
                            title = "Bangla & Bangla Dubbed",
                            categoryPath = "bangla",
                            items = (banglaMovies + banglaSeries).deduplicateByCanonicalTitle()
                        )
                    )
                }
                if (latestMovies.isNotEmpty()) {
                    add(
                        HomeSection(
                            id = "myflixbd:latest_movies",
                            title = "Fresh Releases",
                            categoryPath = "movies",
                            items = latestMovies
                        )
                    )
                }
                if (latestSeries.isNotEmpty()) {
                    add(
                        HomeSection(
                            id = "myflixbd:latest_series",
                            title = "Popular Web Series & Shows",
                            categoryPath = "series",
                            items = latestSeries
                        )
                    )
                }
            }

            val banners = (latestMovies.take(4) + banglaMovies.take(2) + latestSeries.take(2))
                .deduplicateByCanonicalTitle()
                .take(8)
            val trending = (latestMovies + latestSeries + banglaMovies)
                .deduplicateByCanonicalTitle()
                .take(20)

            HomeFeed(
                banners = banners,
                trendingItems = trending,
                sections = sections
            )
        }

        if (feed.sections.isNotEmpty()) {
            homeCache[cacheKey] = MyFlixTimedCache(feed, now + CACHE_TTL_MS)
        }
        feed
    }

    suspend fun getBanglaCatalog(page: Int = 1, safeMode: Boolean = true): List<MediaItem> = withContext(Dispatchers.IO) {
        val cacheKey = "bangla:$page:$safeMode"
        val now = System.currentTimeMillis()
        listCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@withContext it.value }

        val exclude18 = if (safeMode) "&movie_genre_exclude=$MOVIE_GENRE_18" else ""
        val combined = supervisorScope {
            val mvDef = async {
                fetchWpList(
                    "movie?movie_genre=$MOVIE_GENRE_BANGLA,$MOVIE_GENRE_BANGLA_DUB&per_page=16&page=$page&_embed=wp:featuredmedia$exclude18",
                    isSeries = false,
                    safeMode = safeMode,
                    isBanglaHint = true
                )
            }
            val tvDef = async {
                fetchWpList(
                    "tv_show?tv_genre=$TV_GENRE_BANGLA,$TV_GENRE_BANGLA_DUB&per_page=12&page=$page&_embed=wp:featuredmedia",
                    isSeries = true,
                    safeMode = safeMode,
                    isBanglaHint = true
                )
            }
            val mv = withTimeoutOrNull(6500L) { mvDef.await() }.orEmpty()
            val tv = withTimeoutOrNull(6500L) { tvDef.await() }.orEmpty()
            buildList {
                val maxLen = maxOf(mv.size, tv.size)
                for (i in 0 until maxLen) {
                    if (i < mv.size) add(mv[i])
                    if (i < tv.size) add(tv[i])
                }
            }.deduplicateByCanonicalTitle()
        }
        if (combined.isNotEmpty()) {
            listCache[cacheKey] = MyFlixTimedCache(combined, now + CACHE_TTL_MS)
        }
        combined
    }

    suspend fun search(query: String, page: Int = 1, safeMode: Boolean = true): List<MediaItem> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext emptyList()
        val cacheKey = "search:${clean.lowercase()}:$page:$safeMode"
        val now = System.currentTimeMillis()
        listCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@withContext it.value }

        val encoded = URLEncoder.encode(clean, "UTF-8")
        val exclude18 = if (safeMode) "&movie_genre_exclude=$MOVIE_GENRE_18" else ""
        val results = supervisorScope {
            val mvDef = async {
                fetchWpList("movie?search=$encoded&per_page=14&page=$page&_embed=wp:featuredmedia$exclude18", isSeries = false, safeMode = safeMode)
            }
            val tvDef = async {
                fetchWpList("tv_show?search=$encoded&per_page=14&page=$page&_embed=wp:featuredmedia", isSeries = true, safeMode = safeMode)
            }
            val mv = withTimeoutOrNull(6000L) { mvDef.await() }.orEmpty()
            val tv = withTimeoutOrNull(6000L) { tvDef.await() }.orEmpty()
            buildList {
                val maxLen = maxOf(mv.size, tv.size)
                for (i in 0 until maxLen) {
                    if (i < mv.size) add(mv[i])
                    if (i < tv.size) add(tv[i])
                }
            }.distinctBy { it.id }
        }
        if (results.isNotEmpty()) {
            listCache[cacheKey] = MyFlixTimedCache(results, now + CACHE_TTL_MS)
        }
        results
    }

    suspend fun getAdultCatalog(page: Int = 1, safeMode: Boolean = false): List<MediaItem> = withContext(Dispatchers.IO) {
        if (safeMode) return@withContext emptyList()
        val cacheKey = "adult:$page"
        val now = System.currentTimeMillis()
        listCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@withContext it.value }

        val items = fetchWpList(
            "movie?movie_genre=$MOVIE_GENRE_18&per_page=24&page=$page&_embed=wp:featuredmedia",
            isSeries = false,
            safeMode = false
        ).map { item ->
            if (item.genres.any { it.contains("18+") }) item
            else item.copy(genres = (listOf("18+") + item.genres).distinct())
        }.filterNot { AdultContentFilter.isBlockedKidsOrFamily(it) }

        if (items.isNotEmpty()) {
            listCache[cacheKey] = MyFlixTimedCache(items, now + CACHE_TTL_MS)
        }
        items
    }

    suspend fun getLatestReleases(page: Int = 1, safeMode: Boolean = true): List<MediaItem> = withContext(Dispatchers.IO) {
        val cacheKey = "latest:$page:$safeMode"
        val now = System.currentTimeMillis()
        listCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@withContext it.value }
        val exclude18 = if (safeMode) "&movie_genre_exclude=$MOVIE_GENRE_18" else ""
        val items = supervisorScope {
            val mv = async { fetchWpList("movie?per_page=14&page=$page&_embed=wp:featuredmedia$exclude18", isSeries = false, safeMode = safeMode) }
            val tv = async { fetchWpList("tv_show?per_page=10&page=$page&_embed=wp:featuredmedia", isSeries = true, safeMode = safeMode) }
            val mList = withTimeoutOrNull(6000L) { mv.await() }.orEmpty()
            val tList = withTimeoutOrNull(6000L) { tv.await() }.orEmpty()
            buildList {
                val maxLen = maxOf(mList.size, tList.size)
                for (i in 0 until maxLen) {
                    if (i < mList.size) add(mList[i])
                    if (i < tList.size) add(tList[i])
                }
            }.distinctBy { it.id }
        }
        if (items.isNotEmpty()) listCache[cacheKey] = MyFlixTimedCache(items, now + CACHE_TTL_MS)
        items
    }

    suspend fun filter(
        category: String,
        genre: String = "",
        year: String = "",
        page: Int = 1,
        safeMode: Boolean = true
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val cat = category.lowercase(Locale.US).trim()
        val g = genre.lowercase(Locale.US).trim()
        val exclude18 = if (safeMode) "&movie_genre_exclude=$MOVIE_GENRE_18" else ""

        if (cat == "adult" || cat == "18+" || g == "18+" || g == "adult") {
            return@withContext if (safeMode) emptyList() else getAdultCatalog(page, safeMode = false)
        }

        val raw = when {
            "bangla" in cat || "bengali" in cat || "bangla" in g || "bengali" in g ->
                getBanglaCatalog(page, safeMode)
            "anime" in cat || "anime" in g -> supervisorScope {
                val tv = async { fetchWpList("tv_show?tv_genre=$TV_GENRE_ANIME&per_page=14&page=$page&_embed=wp:featuredmedia", isSeries = true, safeMode = safeMode) }
                val mv = async { fetchWpList("movie?movie_genre=$MOVIE_GENRE_ANIME&per_page=8&page=$page&_embed=wp:featuredmedia$exclude18", isSeries = false, safeMode = safeMode) }
                (tv.await() + mv.await()).distinctBy { it.id }
            }
            "kdrama" in cat || "k-drama" in cat || "korean" in cat || "kdrama" in g || "k-drama" in g || "korean" in g -> supervisorScope {
                val tv = async { fetchWpList("tv_show?tv_genre=$TV_GENRE_KDRAMA&per_page=14&page=$page&_embed=wp:featuredmedia", isSeries = true, safeMode = safeMode) }
                val mv = async { fetchWpList("movie?movie_genre=$MOVIE_GENRE_KDRAMA&per_page=8&page=$page&_embed=wp:featuredmedia$exclude18", isSeries = false, safeMode = safeMode) }
                (tv.await() + mv.await()).distinctBy { it.id }
            }
            "series" in cat || "tv" in cat || "drama" in cat -> {
                val tvGenreParam = when {
                    "bollywood" in g || "hindi" in g -> "&tv_genre=$TV_GENRE_HINDI"
                    "hollywood" in g -> "&tv_genre=$TV_GENRE_HOLLYWOOD"
                    else -> ""
                }
                fetchWpList("tv_show?per_page=18&page=$page$tvGenreParam&_embed=wp:featuredmedia", isSeries = true, safeMode = safeMode)
            }
            else -> {
                val mvGenre = when {
                    "south" in g || "south" in cat -> "$MOVIE_GENRE_SOUTH"
                    "bollywood" in g || "hindi" in g || "indian" in g -> "$MOVIE_GENRE_HINDI,$MOVIE_GENRE_HINDI_DUB"
                    "hollywood" in g -> "$MOVIE_GENRE_HOLLYWOOD"
                    "action" in g -> "$MOVIE_GENRE_ACTION"
                    "thriller" in g -> "$MOVIE_GENRE_THRILLER"
                    "horror" in g -> "$MOVIE_GENRE_HORROR"
                    "romance" in g -> "$MOVIE_GENRE_ROMANCE"
                    else -> ""
                }
                val gp = if (mvGenre.isNotBlank()) "&movie_genre=$mvGenre" else ""
                fetchWpList("movie?per_page=18&page=$page$gp&_embed=wp:featuredmedia$exclude18", isSeries = false, safeMode = safeMode)
            }
        }
        val cleanYear = year.trim()
        if (cleanYear.length == 4 && cleanYear.all(Char::isDigit)) {
            raw.filter { it.year == cleanYear || it.title.contains(cleanYear) }.ifEmpty { raw }
        } else {
            raw
        }
    }

    private fun fetchPostHtml(item: MediaItem): String {
        val url = item.detailPath.trim()
        if (url.startsWith("http")) {
            val cached = postContentCache[url]?.takeIf { System.currentTimeMillis() < it.expiresAtMs }?.value
            if (!cached.isNullOrBlank() && (REGEX_WATCHCDN_URL.containsMatchIn(cached) || REGEX_DOWNLOAD_GATE.containsMatchIn(cached))) {
                return cached
            }
            val html = httpGet(url)
            if (html.isNotBlank()) {
                postContentCache[url] = MyFlixTimedCache(html, System.currentTimeMillis() + CACHE_TTL_MS)
                return html
            }
        }
        // Fallback: fetch directly by numeric WP post ID
        val wpId = item.id.substringAfterLast('_').toIntOrNull() ?: return ""
        val type = if (item.id.startsWith("mfbd_tv_") || item.mediaType != MediaCategoryType.MOVIE) "tv_show" else "movie"
        val jsonRaw = httpGet("${activeBaseUrl()}/wp-json/wp/v2/$type/$wpId")
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return ""
        val content = obj.optJSONObject("content")?.optString("rendered").orEmpty()
        if (content.isNotBlank() && url.isNotBlank()) {
            postContentCache[url] = MyFlixTimedCache(content, System.currentTimeMillis() + CACHE_TTL_MS)
        }
        return content
    }

    private fun parseWatchCdnPayload(playerHtml: String): MyFlixWatchCdnPayload? {
        val raw = extractBalancedJson(playerHtml, "window.__P")
        if (raw.isBlank()) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return parseWatchCdnJson(obj)
    }

    private fun parseWatchCdnJson(obj: JSONObject): MyFlixWatchCdnPayload {
        val src = obj.optString("src").trim()
        val poster = obj.optString("poster").trim()
        val epBase = obj.optString("epBase").trim()
        val episodes = mutableListOf<Int>()
        val epsArr = obj.optJSONArray("eps")
        if (epsArr != null) {
            for (i in 0 until epsArr.length()) {
                val rawEp = epsArr.opt(i)
                val n = when (rawEp) {
                    is Number -> rawEp.toInt()
                    is JSONObject -> rawEp.optInt("ep", rawEp.optInt("num", i + 1))
                    else -> rawEp?.toString()?.filter(Char::isDigit)?.toIntOrNull() ?: (i + 1)
                }
                if (n > 0) episodes.add(n)
            }
        }
        val seasons = mutableListOf<Pair<Int, String>>()
        val seArr = obj.optJSONArray("seasons")
        if (seArr != null) {
            for (i in 0 until seArr.length()) {
                val s = seArr.optJSONObject(i) ?: continue
                val num = s.optInt("se", s.optInt("num", i + 1)).coerceAtLeast(1)
                val base = s.optString("base", s.optString("epBase", "")).trim()
                seasons.add(num to base)
            }
        }
        val captions = mutableListOf<CaptionTrack>()
        val subsArr = obj.optJSONArray("subs")
        if (subsArr != null) {
            for (i in 0 until subsArr.length()) {
                val sub = subsArr.optJSONObject(i) ?: continue
                val u = sub.optString("url", sub.optString("src", "")).trim()
                if (u.startsWith("http")) {
                    val label = sub.optString("label", sub.optString("lang", "Subtitle")).trim()
                    val lang = sub.optString("lang", "en").trim().lowercase(Locale.US)
                    captions.add(CaptionTrack(id = "mfbd_sub_$i", language = lang, label = label, url = u))
                }
            }
        }
        return MyFlixWatchCdnPayload(
            srcUrl = src,
            posterUrl = poster,
            epBase = epBase,
            episodes = episodes.distinct().sorted(),
            seasons = seasons,
            captions = captions
        )
    }

    private fun parseDownloadGate(gateUrl: String): MyFlixDownloadGate? {
        val html = httpGet(gateUrl, referer = "${activeBaseUrl()}/")
        if (html.isBlank()) return null
        val jsonRaw = REGEX_SCRIPT_D.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (jsonRaw.isBlank()) return null
        val root = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val l = root.optJSONObject("l") ?: return null
        val m = l.optJSONObject("m") ?: return null
        val mirrors = mutableListOf<String>()
        // Prioritize HubCloud ("1") first, then XCloud / GDFlix / GDBazar
        listOf("1", "2", "3", "4", "5", "6").forEach { key ->
            val u = m.optString(key).trim()
            if (u.startsWith("http")) mirrors.add(u)
        }
        if (mirrors.isEmpty()) return null
        return MyFlixDownloadGate(
            quality = l.optString("q").ifBlank { "1080p" },
            format = l.optString("e").ifBlank { "MP4" },
            language = l.optString("l").trim(),
            sizeBytes = l.optLong("z", 0L),
            mirrors = mirrors
        )
    }

    suspend fun getDetails(item: MediaItem, safeMode: Boolean = true): MediaDetail = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cacheKey = "${item.id}:${item.detailPath}"
        detailCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@withContext it.value }

        val html = fetchPostHtml(item)
        val iframeUrl = REGEX_WATCHCDN_URL.find(html)?.value.orEmpty()
        val payload = if (iframeUrl.isNotBlank()) {
            parseWatchCdnPayload(httpGet(iframeUrl, referer = "${activeBaseUrl()}/"))
        } else null

        val isSeries = item.mediaType != MediaCategoryType.MOVIE ||
            item.id.startsWith("mfbd_tv_") ||
            (payload != null && payload.episodes.size > 1)

        val seasons = mutableListOf<SeasonInfo>()
        if (isSeries) {
            val epNums = payload?.episodes.orEmpty().ifEmpty { listOf(1) }
            val seasonNum = REGEX_SEASON.find(item.title)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
            if (payload != null && payload.seasons.size > 1) {
                payload.seasons.forEach { (sNum, _) ->
                    seasons.add(
                        SeasonInfo(
                            seasonNumber = sNum,
                            title = "Season $sNum",
                            episodes = (if (sNum == seasonNum) epNums else listOf(1)).map { e ->
                                EpisodeInfo(season = sNum, episode = e, title = "Episode $e")
                            }
                        )
                    )
                }
            } else {
                seasons.add(
                    SeasonInfo(
                        seasonNumber = seasonNum,
                        title = "Season $seasonNum",
                        episodes = epNums.map { e ->
                            EpisodeInfo(season = seasonNum, episode = e, title = "Episode $e")
                        }
                    )
                )
            }
        }

        val synopsis = Regex("""<p[^>]*>([^<]{55,600})</p>""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { decodeHtmlEntities(it.groupValues[1]) }
            .firstOrNull { p ->
                !p.contains("download", ignoreCase = true) &&
                    !p.contains("telegram", ignoreCase = true) &&
                    !p.contains("myflix", ignoreCase = true)
            }
            .orEmpty()

        val detail = MediaDetail(
            item = item.copy(
                mediaType = if (isSeries && item.mediaType == MediaCategoryType.MOVIE) MediaCategoryType.SERIES else item.mediaType,
                description = synopsis.ifBlank { item.description }
            ),
            synopsis = synopsis,
            seasons = seasons,
            seasonCount = seasons.size
        )
        detailCache[cacheKey] = MyFlixTimedCache(detail, now + CACHE_TTL_MS)
        detail
    }

    suspend fun getStreams(
        item: MediaItem,
        isMovie: Boolean,
        season: Int,
        episode: Int
    ): Pair<List<StreamOption>, List<CaptionTrack>> = withContext(Dispatchers.IO) {
        supervisorScope {
            val now = System.currentTimeMillis()
            val cacheKey = "${item.id}:${item.detailPath}:$isMovie:$season:$episode"
            streamCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@supervisorScope it.value }

            val html = fetchPostHtml(item)
            if (html.isBlank()) return@supervisorScope emptyList<StreamOption>() to emptyList()

            val streams = mutableListOf<StreamOption>()
            val captions = mutableListOf<CaptionTrack>()
            val seenUrls = HashSet<String>()

            // Engine 1: play.watchcdn1.space direct Adaptive HLS (Multi-Audio Bangla/Hindi/English!)
            val iframeUrl = REGEX_WATCHCDN_URL.find(html)?.value.orEmpty()
            if (iframeUrl.isNotBlank()) {
                val targetIframe = if (!isMovie && episode > 0 && Regex("""/s\d+/ep\d+""", RegexOption.IGNORE_CASE).containsMatchIn(iframeUrl)) {
                    iframeUrl.replace(Regex("""/s\d+/ep\d+""", RegexOption.IGNORE_CASE), "/s${season.coerceAtLeast(1)}/ep$episode")
                } else {
                    iframeUrl
                }
                val pHtml = httpGet(targetIframe, referer = "${activeBaseUrl()}/")
                var payload = parseWatchCdnPayload(pHtml)

                // If series season or episode differs from initial iframe, resolve exact season base & episode via /api/ep
                if (!isMovie && payload != null && targetIframe == iframeUrl) {
                    val seasonBase = payload.seasons.firstOrNull { it.first == season }?.second
                        ?.takeIf { it.isNotBlank() }
                        ?: payload.epBase
                    val targetEp = episode.coerceAtLeast(1)
                    if (seasonBase.isNotBlank() && (targetEp > 1 || seasonBase != payload.epBase)) {
                        val epJsonRaw = httpGet("$PLAYER_HOST/api/ep$seasonBase$targetEp", referer = targetIframe)
                        runCatching { JSONObject(epJsonRaw) }.getOrNull()?.let { epObj ->
                            val epPayload = parseWatchCdnJson(epObj)
                            if (epPayload.srcUrl.startsWith("http")) payload = epPayload
                        }
                    }
                }

                if (payload != null && payload.srcUrl.startsWith("http") && seenUrls.add(payload.srcUrl)) {
                    val langTag = item.languageBadge.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                    streams.add(
                        StreamOption(
                            id = "mfbd_hls_${item.id}_s${season}_e${episode}",
                            label = "1080p HD • Adaptive$langTag",
                            quality = "1080p",
                            url = payload.srcUrl,
                            format = "HLS",
                            audioLanguage = item.languageBadge,
                            headers = linkedMapOf(
                                "User-Agent" to MovieBoxDirectClient.CHROME_USER_AGENT,
                                "Referer" to "$PLAYER_HOST/"
                            )
                        )
                    )
                    captions.addAll(payload.captions)
                }
            }

            // Engine 2: downloadd.space / fifadekho.com -> HubCloud -> Cloudflare R2 / PixelDrain MP4/MKV
            // Only block playback on download gates when Engine 1 HLS returned empty (saves up to 3.2s on movie start!).
            val shouldResolveGates = streams.isEmpty()
            if (shouldResolveGates) {
                val gateLimit = if (streams.isEmpty()) 3 else 1
                val gateUrls = REGEX_DOWNLOAD_GATE.findAll(html).map { it.value }.distinct().take(gateLimit).toList()
                val resolvedLists = gateUrls.map { gateUrl ->
                    async {
                        withTimeoutOrNull(if (streams.isEmpty()) 7500L else 3200L) {
                            val gate = parseDownloadGate(gateUrl) ?: return@withTimeoutOrNull emptyList<StreamOption>()
                            val hubCloudUrl = gate.mirrors.firstOrNull { "hubcloud." in it.lowercase(Locale.US) }
                                ?: gate.mirrors.firstOrNull()
                                ?: return@withTimeoutOrNull emptyList<StreamOption>()
                            val directUrls = hdHub4uDirect.resolveDirectVideoUrls(hubCloudUrl)
                            val sizeMb = if (gate.sizeBytes > 0L) {
                                val gb = gate.sizeBytes / (1024.0 * 1024.0 * 1024.0)
                                if (gb >= 1.0) String.format(Locale.US, " • %.1f GB", gb)
                                else String.format(Locale.US, " • %d MB", gate.sizeBytes / (1024L * 1024L))
                            } else ""
                            directUrls.take(2).mapIndexed { idx, u ->
                                StreamOption(
                                    id = "mfbd_hc_${item.id}_s${season}_e${episode}_${gate.quality}_$idx",
                                    label = "${gate.quality} ${gate.format}$sizeMb",
                                    quality = gate.quality,
                                    url = u,
                                    format = if (u.lowercase(Locale.US).contains(".m3u8")) "HLS" else gate.format.uppercase(Locale.US),
                                    audioLanguage = gate.language.ifBlank { item.languageBadge },
                                    headers = linkedMapOf(
                                        "User-Agent" to MovieBoxDirectClient.CHROME_USER_AGENT
                                    )
                                )
                            }
                        }.orEmpty()
                    }
                }.awaitAll().flatten()

                resolvedLists.forEach { opt ->
                    if (seenUrls.add(opt.url)) streams.add(opt)
                }
            }

            val result = streams to captions
            if (streams.isNotEmpty()) {
                streamCache[cacheKey] = MyFlixTimedCache(result, now + CACHE_TTL_MS)
            }
            result
        }
    }
}
