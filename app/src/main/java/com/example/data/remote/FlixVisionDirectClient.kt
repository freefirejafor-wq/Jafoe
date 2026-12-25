package com.example.data.remote

import android.util.Log
import com.example.data.model.CaptionTrack
import com.example.data.model.CastMember
import com.example.data.model.EpisodeInfo
import com.example.data.model.FilterOptions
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
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private data class FlixCacheEntry<T>(
    val value: T,
    val expiresAtMs: Long
)

private data class FlixRef(
    val isMovie: Boolean,
    val id: Int
)

/**
 * Server 4 — FlixVision style direct source (the APK previously labelled "Netflix Premium").
 *
 * - Catalog, search, details, seasons & recommendations come straight from TMDB (the same public
 *   catalog API embedded in the FlixVision app) with zero API key required from the user.
 * - Playback resolves IMDb id from TMDB, then extracts the HLS master playlist from VixSrc /
 *   Vixcloud (the same FVSTREAM 3 pipeline used inside FlixVision), exposing every available
 *   quality tier (1080p / 720p / 480p etc.) as a direct ExoPlayer stream.
 * - Every network call is isolated and safe/no-op on failure so it never breaks the other servers.
 */
class FlixVisionDirectClient {

    companion object {
        private const val TAG = "FlixVisionDirect"
        const val SOURCE_NAME = "flixvision"
        private const val DETAIL_PREFIX = "flixvision:"
        private const val TMDB_BASE = "https://api.themoviedb.org/3"
        private const val TMDB_API_KEY = "2f3cb5763db1117fcba3948632f8aad9"
        private const val IMAGE_BASE = "https://image.tmdb.org/t/p/"
        private const val VIXSRC_BASE = "https://vixsrc.to"
        private const val LIST_CACHE_MS = 120_000L
        private const val DETAIL_CACHE_MS = 600_000L
        private const val IMDB_CACHE_MS = 6L * 60L * 60L * 1000L

        private const val CHROME_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36"

        private val FX_ID_REGEX = Regex("""^fx_([mt])_(\d+)$""", RegexOption.IGNORE_CASE)
        private val FX_PATH_REGEX = Regex("""^flixvision:(movie|tv):(\d+)$""", RegexOption.IGNORE_CASE)
        private val RESOLUTION_REGEX = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
        private val BANDWIDTH_REGEX = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
        private val TOKEN_REGEX = Regex("""['"]?token['"]?\s*:\s*['"]([^'"]+)['"]""")
        private val EXPIRES_REGEX = Regex("""['"]?expires['"]?\s*:\s*['"]?([^'",\s}]+)""")
        private val ASN_REGEX = Regex("""['"]?asn['"]?\s*:\s*['"]([^'"]*)['"]""")
        private val PLAYLIST_URL_REGEX = Regex("""url\s*:\s*['"]([^'"]+)['"]""")
        private val CAN_PLAY_FHD_REGEX = Regex("""window\.canPlayFHD\s*=\s*true""", RegexOption.IGNORE_CASE)

        private val GENRE_BY_ID = mapOf(
            12 to "Adventure",
            14 to "Fantasy",
            16 to "Animation",
            18 to "Drama",
            27 to "Horror",
            28 to "Action",
            35 to "Comedy",
            36 to "History",
            37 to "Western",
            53 to "Thriller",
            80 to "Crime",
            99 to "Documentary",
            878 to "Sci-Fi",
            9648 to "Mystery",
            10402 to "Music",
            10749 to "Romance",
            10751 to "Family",
            10752 to "War",
            10759 to "Action",
            10762 to "Kids",
            10763 to "News",
            10764 to "Reality",
            10765 to "Sci-Fi",
            10766 to "Soap",
            10767 to "Talk",
            10768 to "War",
            10770 to "TV Movie"
        )

        private val LANGUAGE_LABELS = mapOf(
            "en" to "English",
            "hi" to "Hindi",
            "bn" to "Bengali",
            "ko" to "Korean",
            "ja" to "Japanese",
            "zh" to "Chinese",
            "ta" to "Tamil",
            "te" to "Telugu",
            "ml" to "Malayalam",
            "kn" to "Kannada",
            "ur" to "Urdu",
            "es" to "Spanish",
            "fr" to "French",
            "de" to "German",
            "it" to "Italian",
            "pt" to "Portuguese",
            "ru" to "Russian",
            "ar" to "Arabic",
            "tr" to "Turkish",
            "id" to "Indonesian",
            "th" to "Thai",
            "vi" to "Vietnamese",
            "fa" to "Persian",
            "pl" to "Polish",
            "nl" to "Dutch",
            "sv" to "Swedish",
            "no" to "Norwegian",
            "da" to "Danish",
            "fi" to "Finnish",
            "cs" to "Czech",
            "hu" to "Hungarian",
            "ro" to "Romanian",
            "el" to "Greek",
            "he" to "Hebrew"
        )

        private val PROVIDER_IDS = mapOf(
            "netflix" to 8,
            "prime" to 119,
            "prime video" to 119,
            "amazon prime" to 119,
            "disney" to 337,
            "disney+" to 337,
            "hotstar" to 122,
            "disney+ hotstar" to 122,
            "zee5" to 232,
            "sonyliv" to 237,
            "sony liv" to 237,
            "jiocinema" to 220,
            "jio cinema" to 220,
            "appletv" to 350,
            "apple tv" to 350,
            "apple tv+" to 350,
            "max" to 1899,
            "hbo max" to 1899,
            "hulu" to 15,
            "viu" to 179,
            "crunchyroll" to 283,
            "paramount" to 531,
            "paramount+" to 531,
            "showmax" to 249
        )

        private val BENGALI_PLATFORMS = setOf("chorki", "hoichoi", "bongo", "toffee")

        fun isFlixVisionItem(item: MediaItem): Boolean =
            item.source.equals(SOURCE_NAME, ignoreCase = true) ||
                item.id.startsWith("fx_", ignoreCase = true) ||
                item.detailPath.startsWith(DETAIL_PREFIX, ignoreCase = true)

        fun defaultFilterOptions(): FilterOptions = FilterOptions()

        private fun parseRef(item: MediaItem?): FlixRef? {
            if (item == null) return null
            FX_ID_REGEX.matchEntire(item.id.trim())?.let { match ->
                val isMovie = match.groupValues[1].equals("m", ignoreCase = true)
                val id = match.groupValues[2].toIntOrNull() ?: return null
                return FlixRef(isMovie, id)
            }
            FX_PATH_REGEX.matchEntire(item.detailPath.trim())?.let { match ->
                val isMovie = match.groupValues[1].equals("movie", ignoreCase = true)
                val id = match.groupValues[2].toIntOrNull() ?: return null
                return FlixRef(isMovie, id)
            }
            if (item.source.equals(SOURCE_NAME, ignoreCase = true)) {
                val numeric = item.id.filter(Char::isDigit).toIntOrNull()
                if (numeric != null && numeric > 0) {
                    val isMovie = item.mediaType == MediaCategoryType.MOVIE &&
                        !item.detailPath.contains("tv", ignoreCase = true)
                    return FlixRef(isMovie, numeric)
                }
            }
            return null
        }
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
        .dns(CineNovaNetworkEngine.dohDns)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val captionHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.SECONDS)
        .build()

    private val tmdbCache = ConcurrentHashMap<String, FlixCacheEntry<JSONObject>>()
    private val imdbCache = ConcurrentHashMap<String, FlixCacheEntry<String>>()
    private val detailCache = ConcurrentHashMap<String, FlixCacheEntry<MediaDetail>>()
    private val streamCache = ConcurrentHashMap<String, FlixCacheEntry<Pair<List<StreamOption>, List<CaptionTrack>>>>()

    private fun <T> ConcurrentHashMap<String, FlixCacheEntry<T>>.fresh(key: String): T? {
        val entry = this[key] ?: return null
        return if (System.currentTimeMillis() < entry.expiresAtMs) {
            entry.value
        } else {
            remove(key)
            null
        }
    }

    private fun putFresh(key: String, value: JSONObject, ttlMs: Long) {
        tmdbCache[key] = FlixCacheEntry(value, System.currentTimeMillis() + ttlMs)
    }

    private fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = httpClient
    ): String {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) builder.header(key, value)
        }
        client.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for $url")
            }
            return body
        }
    }

    private suspend fun tmdbJson(
        path: String,
        params: Map<String, String> = emptyMap(),
        cacheMs: Long = LIST_CACHE_MS
    ): JSONObject = withContext(Dispatchers.IO) {
        val urlBuilder = (TMDB_BASE + path).toHttpUrl().newBuilder()
            .addQueryParameter("api_key", TMDB_API_KEY)
            .addQueryParameter("language", "en-US")
        params.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) {
                urlBuilder.addQueryParameter(key, value)
            }
        }
        val url = urlBuilder.build().toString()
        tmdbCache.fresh(url)?.let { return@withContext it }
        val body = getText(
            url = url,
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to CHROME_USER_AGENT
            )
        )
        val json = JSONObject(body)
        putFresh(url, json, cacheMs)
        json
    }

    private suspend fun tmdbList(
        path: String,
        params: Map<String, String> = emptyMap(),
        page: Int = 1,
        fallbackType: String? = null
    ): List<MediaItem> {
        val safePage = page.coerceAtLeast(1)
        val mergedParams = LinkedHashMap<String, String>()
        mergedParams.putAll(params)
        mergedParams["page"] = safePage.toString()
        if (path.startsWith("/search/") || path.startsWith("/discover/") || path.startsWith("/trending/")) {
            mergedParams.putIfAbsent("include_adult", "false")
        }
        val json = runCatching { tmdbJson(path, mergedParams) }.getOrNull() ?: return emptyList()
        val results = json.optJSONArray("results") ?: return emptyList()
        val list = ArrayList<MediaItem>(results.length())
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            parseItem(obj, fallbackType)?.let { list.add(it) }
        }
        return list.deduplicateByCanonicalTitle()
    }

    private fun imageUrl(path: String, size: String): String {
        val clean = path.trim()
        if (clean.isBlank()) return ""
        val normalized = if (clean.startsWith("http", ignoreCase = true)) clean else IMAGE_BASE + "$size$clean"
        return normalized
    }

    private fun languageLabel(code: String): String {
        val clean = code.trim().lowercase()
        if (clean.isBlank()) return ""
        return LANGUAGE_LABELS[clean] ?: clean.uppercase(Locale.US)
    }

    private fun parseGenres(obj: JSONObject): List<String> {
        val names = LinkedHashSet<String>()
        obj.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                if (name.isNotBlank()) names.add(name)
            }
        }
        if (names.isEmpty()) {
            obj.optJSONArray("genre_ids")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optInt(i, -1)
                    GENRE_BY_ID[id]?.let { names.add(it) }
                }
            }
        }
        return names.toList()
    }

    private fun parseCountry(obj: JSONObject): String {
        val origins = obj.optJSONArray("origin_country")
        if (origins != null && origins.length() > 0) {
            val list = ArrayList<String>(origins.length())
            for (i in 0 until origins.length()) {
                val v = origins.optString(i).trim()
                if (v.isNotBlank()) list.add(v)
            }
            if (list.isNotEmpty()) return list.joinToString(", ")
        }
        val countries = obj.optJSONArray("production_countries")
        if (countries != null && countries.length() > 0) {
            val list = ArrayList<String>(countries.length())
            for (i in 0 until countries.length()) {
                val item = countries.optJSONObject(i) ?: continue
                val v = item.optString("name").trim().ifBlank { item.optString("iso_3166_1").trim() }
                if (v.isNotBlank()) list.add(v)
            }
            if (list.isNotEmpty()) return list.joinToString(", ")
        }
        return ""
    }

    private fun parseItem(obj: JSONObject, fallbackType: String? = null): MediaItem? {
        val rawType = obj.optString("media_type").trim().lowercase()
            .ifBlank { fallbackType?.lowercase().orEmpty() }
        if (rawType == "person") return null
        val isMovie = when (rawType) {
            "tv", "series", "show" -> false
            "movie", "film" -> true
            else -> {
                if (obj.has("first_air_date") || obj.has("name")) false else true
            }
        }
        val tmdbId = obj.optInt("id", 0)
        if (tmdbId <= 0) return null
        val title = if (isMovie) {
            obj.optString("title").trim().ifBlank { obj.optString("original_title").trim() }
        } else {
            obj.optString("name").trim().ifBlank { obj.optString("original_name").trim() }
        }
        if (title.isBlank()) return null
        val releaseDate = if (isMovie) {
            obj.optString("release_date").trim()
        } else {
            obj.optString("first_air_date").trim()
        }
        val posterPath = obj.optString("poster_path").trim()
        val backdropPath = obj.optString("backdrop_path").trim()
        val poster = imageUrl(posterPath, "w500")
        val backdrop = imageUrl(backdropPath.ifBlank { posterPath }, "w780")
        val ratingValue = obj.optDouble("vote_average", 0.0).takeIf { it.isFinite() && it > 0.0 }
        val rating = ratingValue?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()
        val languageCode = obj.optString("original_language").trim().lowercase()
        val overview = obj.optString("overview").trim()
        val detailPath = "$DETAIL_PREFIX${if (isMovie) "movie" else "tv"}:$tmdbId"
        val id = "fx_${if (isMovie) "m" else "t"}_$tmdbId"
        return MediaItem(
            id = id,
            title = title,
            posterUrl = poster,
            backdropUrl = backdrop,
            mediaType = if (isMovie) MediaCategoryType.MOVIE else MediaCategoryType.SERIES,
            source = SOURCE_NAME,
            year = releaseDate.take(4),
            rating = rating,
            languageBadge = languageLabel(languageCode),
            qualityBadge = "HD",
            genres = parseGenres(obj),
            country = parseCountry(obj),
            releaseDate = releaseDate,
            detailPath = detailPath,
            description = overview,
            maxSeasonHint = if (isMovie) 0 else obj.optInt("number_of_seasons", 0).coerceAtLeast(0),
            maxEpisodeHint = if (isMovie) 0 else obj.optInt("number_of_episodes", 0).coerceAtLeast(0),
            hasResource = true
        )
    }

    private fun interleave(buckets: List<List<MediaItem>>): List<MediaItem> {
        val cleaned = buckets.map { it.deduplicateByCanonicalTitle() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.size == 1) return cleaned[0]
        val maxLen = cleaned.maxOf { it.size }
        return buildList {
            for (i in 0 until maxLen) {
                for (bucket in cleaned) {
                    if (i < bucket.size) add(bucket[i])
                }
            }
        }.deduplicateByCanonicalTitle()
    }

    suspend fun getHome(safeMode: Boolean = true): HomeFeed = withContext(Dispatchers.IO) {
        supervisorScope {
            val trendingDef = async {
                runCatching { tmdbList("/trending/all/week", page = 1, fallbackType = null) }
                    .getOrDefault(emptyList())
            }
            val popularMoviesDef = async {
                runCatching { tmdbList("/movie/popular", page = 1, fallbackType = "movie") }
                    .getOrDefault(emptyList())
            }
            val popularTvDef = async {
                runCatching { tmdbList("/tv/popular", page = 1, fallbackType = "tv") }
                    .getOrDefault(emptyList())
            }
            val topRatedDef = async {
                runCatching { tmdbList("/movie/top_rated", page = 1, fallbackType = "movie") }
                    .getOrDefault(emptyList())
            }
            val airingDef = async {
                runCatching { tmdbList("/tv/on_the_air", page = 1, fallbackType = "tv") }
                    .getOrDefault(emptyList())
            }
            val upcomingDef = async {
                runCatching { tmdbList("/movie/upcoming", page = 1, fallbackType = "movie") }
                    .getOrDefault(emptyList())
            }
            val newestMoviesDef = async {
                runCatching { tmdbList("/movie/now_playing", page = 1, fallbackType = "movie") }
                    .getOrDefault(emptyList())
            }

            val trending = trendingDef.await()
            val popularMovies = popularMoviesDef.await()
            val popularTv = popularTvDef.await()
            val topRated = topRatedDef.await()
            val airing = airingDef.await()
            val upcoming = upcomingDef.await()
            val newestMovies = newestMoviesDef.await()

            if (trending.isEmpty() && popularMovies.isEmpty() && popularTv.isEmpty()) {
                return@supervisorScope HomeFeed()
            }

            val banners = (trending + newestMovies + popularMovies)
                .filter { it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank() }
                .distinctBy { "${it.id}|${it.title.lowercase()}" }
                .take(12)

            val sections = buildList {
                if (trending.size >= 3) {
                    add(
                        HomeSection(
                            id = "flixvision:trending",
                            title = "Trending on Server 4",
                            items = trending.take(18),
                            categoryPath = "movies"
                        )
                    )
                }
                if (newestMovies.size >= 3) {
                    add(
                        HomeSection(
                            id = "flixvision:new",
                            title = "New Releases",
                            items = newestMovies.take(18),
                            categoryPath = "movies"
                        )
                    )
                }
                if (popularMovies.size >= 3) {
                    add(
                        HomeSection(
                            id = "flixvision:movies",
                            title = "Popular Movies",
                            items = popularMovies.take(18),
                            categoryPath = "movies"
                        )
                    )
                }
                if (popularTv.size >= 3) {
                    add(
                        HomeSection(
                            id = "flixvision:series",
                            title = "Popular Series",
                            items = popularTv.take(18),
                            categoryPath = "tv"
                        )
                    )
                }
                if (airing.size >= 3) {
                    add(
                        HomeSection(
                            id = "flixvision:airing",
                            title = "Currently Airing Series",
                            items = airing.take(18),
                            categoryPath = "tv"
                        )
                    )
                }
                if (topRated.size >= 3) {
                    add(
                        HomeSection(
                            id = "flixvision:top_rated",
                            title = "Top Rated Cinema",
                            items = topRated.take(18),
                            categoryPath = "movies"
                        )
                    )
                }
            }

            HomeFeed(
                banners = banners,
                sections = sections,
                sportsMatches = emptyList(),
                upcomingItems = upcoming,
                trendingItems = trending
            )
        }
    }

    suspend fun getTrending(page: Int = 1, safeMode: Boolean = true): List<MediaItem> =
        tmdbList("/trending/all/week", page = page, fallbackType = null)

    suspend fun getRanking(page: Int = 1, safeMode: Boolean = true): List<MediaItem> =
        tmdbList("/movie/top_rated", page = page, fallbackType = "movie")

    suspend fun getLatestReleases(page: Int = 1, safeMode: Boolean = true): List<MediaItem> = supervisorScope {
        val moviesDef = async {
            runCatching { tmdbList("/movie/now_playing", page = page, fallbackType = "movie") }
                .getOrDefault(emptyList())
        }
        val tvDef = async {
            runCatching { tmdbList("/tv/on_the_air", page = page, fallbackType = "tv") }
                .getOrDefault(emptyList())
        }
        interleave(listOf(moviesDef.await(), tvDef.await()))
    }

    suspend fun getUpcoming(page: Int = 1, safeMode: Boolean = true): List<MediaItem> = supervisorScope {
        val moviesDef = async {
            runCatching { tmdbList("/movie/upcoming", page = page, fallbackType = "movie") }
                .getOrDefault(emptyList())
        }
        val tvDef = async {
            runCatching { tmdbList("/discover/tv", mapOf("sort_by" to "popularity.desc"), page = page, fallbackType = "tv") }
                .getOrDefault(emptyList())
        }
        interleave(listOf(moviesDef.await(), tvDef.await()))
    }

    suspend fun search(query: String, page: Int = 1, safeMode: Boolean = true): List<MediaItem> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        return runCatching {
            tmdbList("/search/multi", mapOf("query" to clean), page = page, fallbackType = null)
        }.getOrDefault(emptyList())
    }

    private suspend fun discoverSouthIndian(page: Int, year: String = ""): List<MediaItem> = supervisorScope {
        val languages = listOf("ta", "te", "ml", "kn")
        val jobs = languages.map { lang ->
            async {
                val params = LinkedHashMap<String, String>()
                params["sort_by"] = "popularity.desc"
                params["with_original_language"] = lang
                if (year.isNotBlank()) params["primary_release_year"] = year
                runCatching {
                    tmdbList("/discover/movie", params, page = page, fallbackType = "movie")
                }.getOrDefault(emptyList())
            }
        }
        interleave(jobs.map { it.await() })
    }

    private suspend fun discoverForGenreKey(
        key: String,
        page: Int
    ): List<MediaItem> {
        val clean = key.trim().lowercase()
        return when (clean) {
            "new2026", "new2025", "2026", "2025" -> {
                val year = clean.filter(Char::isDigit).take(4)
                supervisorScope {
                    val moviesDef = async {
                        runCatching {
                            tmdbList(
                                "/discover/movie",
                                mapOf(
                                    "sort_by" to "popularity.desc",
                                    "primary_release_year" to year,
                                    "vote_count.gte" to "15"
                                ),
                                page = page,
                                fallbackType = "movie"
                            )
                        }.getOrDefault(emptyList())
                    }
                    val tvDef = async {
                        runCatching {
                            tmdbList(
                                "/discover/tv",
                                mapOf(
                                    "sort_by" to "popularity.desc",
                                    "first_air_date_year" to year,
                                    "vote_count.gte" to "10"
                                ),
                                page = page,
                                fallbackType = "tv"
                            )
                        }.getOrDefault(emptyList())
                    }
                    interleave(listOf(moviesDef.await(), tvDef.await()))
                }
            }
            "4k", "uhd", "2160p" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "vote_count.desc", "vote_count.gte" to "1000", "vote_average.gte" to "7.0"),
                page = page,
                fallbackType = "movie"
            )
            "anime" -> supervisorScope {
                val tvDef = async {
                    runCatching {
                        tmdbList(
                            "/discover/tv",
                            mapOf("sort_by" to "popularity.desc", "with_genres" to "16"),
                            page = page,
                            fallbackType = "tv"
                        )
                    }.getOrDefault(emptyList())
                }
                val movieDef = async {
                    runCatching {
                        tmdbList(
                            "/discover/movie",
                            mapOf("sort_by" to "popularity.desc", "with_genres" to "16"),
                            page = page,
                            fallbackType = "movie"
                        )
                    }.getOrDefault(emptyList())
                }
                interleave(listOf(tvDef.await(), movieDef.await()))
            }
            "kdrama", "k-drama", "kdramas" -> tmdbList(
                "/discover/tv",
                mapOf(
                    "sort_by" to "popularity.desc",
                    "with_origin_country" to "KR",
                    "with_genres" to "18"
                ),
                page = page,
                fallbackType = "tv"
            )
            "bengali", "bangla", "bengali cinema" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_original_language" to "bn"),
                page = page,
                fallbackType = "movie"
            )
            "bollywood", "hindi", "hindi cinema" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_original_language" to "hi"),
                page = page,
                fallbackType = "movie"
            )
            "south", "south indian", "south cinema" -> discoverSouthIndian(page)
            "drama", "dramas" -> tmdbList(
                "/discover/tv",
                mapOf("sort_by" to "popularity.desc", "with_genres" to "18"),
                page = page,
                fallbackType = "tv"
            )
            "series", "tv", "shows" -> tmdbList("/tv/popular", page = page, fallbackType = "tv")
            "movies", "movie", "films" -> tmdbList("/movie/popular", page = page, fallbackType = "movie")
            "action" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_genres" to "28"),
                page = page,
                fallbackType = "movie"
            )
            "thriller" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_genres" to "53"),
                page = page,
                fallbackType = "movie"
            )
            "horror" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_genres" to "27"),
                page = page,
                fallbackType = "movie"
            )
            "romance" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_genres" to "10749"),
                page = page,
                fallbackType = "movie"
            )
            "comedy" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_genres" to "35"),
                page = page,
                fallbackType = "movie"
            )
            "sci-fi", "scifi", "science fiction", "action sci-fi" -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_genres" to "878"),
                page = page,
                fallbackType = "movie"
            )
            else -> tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc"),
                page = page,
                fallbackType = "movie"
            )
        }
    }

    suspend fun getCatalog(
        category: String,
        page: Int = 1,
        safeMode: Boolean = true
    ): List<MediaItem> {
        val clean = category.trim()
        if (clean.startsWith("genre:", ignoreCase = true)) {
            return discoverForGenreKey(clean.substringAfter(":"), page)
        }
        val lastSegment = clean.substringAfterLast('/').trim().lowercase()
        return when (lastSegment) {
            "movies", "movie", "films", "film" -> tmdbList("/movie/popular", page = page, fallbackType = "movie")
            "tv", "series", "shows" -> tmdbList("/tv/popular", page = page, fallbackType = "tv")
            "anime" -> discoverForGenreKey("anime", page)
            "kdrama", "k-drama" -> discoverForGenreKey("kdrama", page)
            "drama", "dramas" -> discoverForGenreKey("drama", page)
            "bengali", "bangla" -> discoverForGenreKey("bengali", page)
            "bollywood", "hindi" -> discoverForGenreKey("bollywood", page)
            "south" -> discoverForGenreKey("south", page)
            "4k", "uhd" -> discoverForGenreKey("4k", page)
            "new2026" -> discoverForGenreKey("new2026", page)
            "" -> tmdbList("/trending/all/week", page = page, fallbackType = null)
            else -> {
                val knownGenre = discoverForGenreKey(lastSegment, page)
                if (knownGenre.isNotEmpty()) knownGenre else tmdbList("/movie/popular", page = page, fallbackType = "movie")
            }
        }
    }

    private fun genreIdFor(name: String, isTv: Boolean): String? {
        return when (name.trim().lowercase()) {
            "action" -> if (isTv) "10759" else "28"
            "adventure" -> if (isTv) "10759" else "12"
            "animation", "anime", "cartoon" -> "16"
            "comedy" -> "35"
            "crime" -> "80"
            "documentary" -> "99"
            "drama" -> "18"
            "family" -> "10751"
            "fantasy" -> "14"
            "history" -> "36"
            "horror" -> "27"
            "music" -> "10402"
            "mystery" -> "9648"
            "romance" -> "10749"
            "science fiction", "sci-fi", "scifi" -> if (isTv) "10765" else "878"
            "thriller" -> "53"
            "war" -> if (isTv) "10768" else "10752"
            "western" -> "37"
            "action & adventure" -> "10759"
            "sci-fi & fantasy" -> "10765"
            "kids" -> "10762"
            "reality" -> "10764"
            "soap" -> "10766"
            else -> null
        }
    }

    suspend fun filter(
        category: String,
        genre: String = "",
        year: String = "",
        page: Int = 1,
        safeMode: Boolean = true
    ): List<MediaItem> {
        val cat = category.trim().lowercase()
        val gen = genre.trim().lowercase()
        val yearClean = year.trim().filter(Char::isDigit).take(4)

        if (gen in setOf("bengali", "bangla") || cat in setOf("bengali", "bangla")) {
            val params = LinkedHashMap<String, String>()
            params["sort_by"] = "popularity.desc"
            params["with_original_language"] = "bn"
            if (yearClean.length == 4) params["primary_release_year"] = yearClean
            return tmdbList("/discover/movie", params, page = page, fallbackType = "movie")
        }
        if (gen in setOf("bollywood", "hindi") || cat in setOf("bollywood", "hindi")) {
            val params = LinkedHashMap<String, String>()
            params["sort_by"] = "popularity.desc"
            params["with_original_language"] = "hi"
            if (yearClean.length == 4) params["primary_release_year"] = yearClean
            return tmdbList("/discover/movie", params, page = page, fallbackType = "movie")
        }
        if (gen == "south" || cat == "south") {
            return discoverSouthIndian(page, yearClean)
        }
        if (gen in setOf("kdrama", "k-drama") || cat in setOf("kdrama", "k-drama")) {
            val params = LinkedHashMap<String, String>()
            params["sort_by"] = "popularity.desc"
            params["with_origin_country"] = "KR"
            params["with_genres"] = "18"
            if (yearClean.length == 4) params["first_air_date_year"] = yearClean
            return tmdbList("/discover/tv", params, page = page, fallbackType = "tv")
        }
        if (gen == "anime" || cat == "anime") {
            val params = LinkedHashMap<String, String>()
            params["sort_by"] = "popularity.desc"
            params["with_genres"] = "16"
            if (yearClean.length == 4) params["first_air_date_year"] = yearClean
            return tmdbList("/discover/tv", params, page = page, fallbackType = "tv")
        }

        val useTv = cat in setOf("tv", "series", "show", "shows", "drama", "dramas") ||
            gen in setOf("kdrama", "k-drama")
        val path = if (useTv) "/discover/tv" else "/discover/movie"
        val params = LinkedHashMap<String, String>()
        params["sort_by"] = "popularity.desc"
        params["vote_count.gte"] = if (useTv) "5" else "15"
        val mappedGenre = genreIdFor(gen, useTv)
        if (mappedGenre != null) params["with_genres"] = mappedGenre
        if (yearClean.length == 4) {
            if (useTv) params["first_air_date_year"] = yearClean else params["primary_release_year"] = yearClean
        }
        return tmdbList(
            path,
            params,
            page = page,
            fallbackType = if (useTv) "tv" else "movie"
        )
    }

    suspend fun getPlatformCatalog(
        platform: String,
        page: Int = 1,
        safeMode: Boolean = true
    ): List<MediaItem> {
        val key = platform.trim().lowercase().replace('_', ' ')
        if (key in BENGALI_PLATFORMS) {
            return tmdbList(
                "/discover/movie",
                mapOf("sort_by" to "popularity.desc", "with_original_language" to "bn"),
                page = page,
                fallbackType = "movie"
            )
        }
        val providerId = PROVIDER_IDS[key] ?: PROVIDER_IDS[key.replace("+", "").trim()]
        if (providerId != null) {
            return tmdbList(
                "/discover/movie",
                mapOf(
                    "sort_by" to "popularity.desc",
                    "with_watch_providers" to providerId.toString(),
                    "watch_region" to "US"
                ),
                page = page,
                fallbackType = "movie"
            )
        }
        return getCatalog("movies", page, safeMode)
    }

    private suspend fun fetchImdbFromApi(ref: FlixRef): String {
        val cacheKey = "${if (ref.isMovie) "movie" else "tv"}:${ref.id}"
        imdbCache.fresh(cacheKey)?.let { if (it.isNotBlank()) return it }
        val path = if (ref.isMovie) {
            "/movie/${ref.id}/external_ids"
        } else {
            "/tv/${ref.id}/external_ids"
        }
        val json = runCatching { tmdbJson(path, cacheMs = IMDB_CACHE_MS) }.getOrNull() ?: return ""
        val imdb = json.optString("imdb_id").trim()
        if (imdb.isNotBlank()) {
            imdbCache[cacheKey] = FlixCacheEntry(imdb, System.currentTimeMillis() + IMDB_CACHE_MS)
        }
        return imdb
    }

    private fun rememberImdb(ref: FlixRef, imdb: String) {
        val clean = imdb.trim()
        if (clean.isBlank()) return
        val cacheKey = "${if (ref.isMovie) "movie" else "tv"}:${ref.id}"
        imdbCache[cacheKey] = FlixCacheEntry(clean, System.currentTimeMillis() + IMDB_CACHE_MS)
    }

    private fun parseCast(credits: JSONObject?): List<CastMember> {
        val castArr = credits?.optJSONArray("cast") ?: return emptyList()
        val out = ArrayList<CastMember>()
        for (i in 0 until castArr.length()) {
            if (out.size >= 12) break
            val obj = castArr.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            if (name.isBlank()) continue
            val personId = obj.optInt("id", 0)
            out.add(
                CastMember(
                    id = "fx_cast_$personId",
                    name = name,
                    role = obj.optString("character").trim(),
                    avatarUrl = imageUrl(obj.optString("profile_path"), "w185")
                )
            )
        }
        return out
    }

    private fun parseEpisodes(obj: JSONObject?, seasonNumber: Int): List<EpisodeInfo> {
        val arr = obj?.optJSONArray("episodes") ?: return emptyList()
        val out = ArrayList<EpisodeInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val ep = arr.optJSONObject(i) ?: continue
            val number = ep.optInt("episode_number", 0)
            if (number <= 0) continue
            val runtime = ep.optInt("runtime", 0)
            out.add(
                EpisodeInfo(
                    season = seasonNumber,
                    episode = number,
                    title = ep.optString("name").trim().ifBlank { "Episode $number" },
                    thumbnailUrl = imageUrl(ep.optString("still_path"), "w300"),
                    durationText = when {
                        runtime > 0 -> "$runtime min"
                        else -> ep.optString("air_date").trim()
                    }
                )
            )
        }
        return out.sortedBy { it.episode }
    }

    private suspend fun buildSeasons(tvId: Int, obj: JSONObject): List<SeasonInfo> = supervisorScope {
        val seasonsArr = obj.optJSONArray("seasons") ?: return@supervisorScope emptyList()
        val metas = ArrayList<Triple<Int, String, Int>>()
        for (i in 0 until seasonsArr.length()) {
            val s = seasonsArr.optJSONObject(i) ?: continue
            val num = s.optInt("season_number", -1)
            if (num <= 0) continue
            val name = s.optString("name").trim().ifBlank { "Season $num" }
            val epCount = s.optInt("episode_count", 0).coerceAtLeast(0)
            metas.add(Triple(num, name, epCount))
        }
        if (metas.isEmpty()) return@supervisorScope emptyList()
        val limited = metas.sortedBy { it.first }.take(25)
        val jobs = limited.map { (seasonNumber, name, epCount) ->
            async {
                val seasonJson = runCatching {
                    tmdbJson("/tv/$tvId/season/$seasonNumber", cacheMs = DETAIL_CACHE_MS)
                }.getOrNull()
                var episodes = parseEpisodes(seasonJson, seasonNumber)
                if (episodes.isEmpty() && epCount > 0) {
                    episodes = List(epCount.coerceAtMost(100)) { idx ->
                        val epNum = idx + 1
                        EpisodeInfo(
                            season = seasonNumber,
                            episode = epNum,
                            title = "Episode $epNum"
                        )
                    }
                }
                SeasonInfo(
                    seasonNumber = seasonNumber,
                    title = name,
                    episodes = episodes
                )
            }
        }
        jobs.map { it.await() }
    }

    suspend fun getDetails(
        item: MediaItem,
        safeMode: Boolean = true
    ): MediaDetail = withContext(Dispatchers.IO) {
        val ref = parseRef(item) ?: return@withContext MediaDetail(item = item)
        val cacheKey = "${item.source}:${ref.isMovie}:${ref.id}:${item.id}"
        detailCache.fresh(cacheKey)?.let { cached ->
            return@withContext cached.copy(item = cached.item.copy(id = item.id.ifBlank { cached.item.id }))
        }
        supervisorScope {
            val path = if (ref.isMovie) "/movie/${ref.id}" else "/tv/${ref.id}"
            val obj = runCatching {
                tmdbJson(
                    path,
                    mapOf("append_to_response" to "credits,external_ids,recommendations"),
                    cacheMs = DETAIL_CACHE_MS
                )
            }.getOrNull()

            if (obj == null) {
                val empty = MediaDetail(item = item)
                return@supervisorScope empty
            }

            obj.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.isNotBlank() }?.let { imdb ->
                rememberImdb(ref, imdb)
            }

            val parsed = parseItem(obj, if (ref.isMovie) "movie" else "tv")
            val genres = parseGenres(obj).ifEmpty { parsed?.genres.orEmpty() }
            val overview = obj.optString("overview").trim().ifBlank { item.description }
            val baseItem = (parsed ?: item).copy(
                id = item.id.ifBlank { parsed?.id.orEmpty() },
                source = SOURCE_NAME,
                detailPath = item.detailPath.ifBlank { parsed?.detailPath.orEmpty() },
                title = (parsed?.title ?: item.title).ifBlank { item.title },
                genres = genres,
                description = overview,
                hasResource = true
            )

            val runtimeMinutes = if (ref.isMovie) {
                obj.optInt("runtime", 0)
            } else {
                val arr = obj.optJSONArray("episode_run_time")
                if (arr != null && arr.length() > 0) arr.optInt(0, 0) else obj.optInt("runtime", 0)
            }
            val durationText = if (runtimeMinutes > 0) "$runtimeMinutes min" else ""

            val seasons = if (ref.isMovie) emptyList() else buildSeasons(ref.id, obj)
            val cast = parseCast(obj.optJSONObject("credits"))
            val relatedFromAppend = obj.optJSONObject("recommendations")
                ?.optJSONArray("results")
                ?.let { arr ->
                    buildList {
                        for (i in 0 until arr.length()) {
                            val relObj = arr.optJSONObject(i) ?: continue
                            parseItem(relObj, if (ref.isMovie) "movie" else "tv")?.let { add(it) }
                        }
                    }
                }
                .orEmpty()
            val related = relatedFromAppend
                .ifEmpty { runCatching { getRelated(baseItem, safeMode) }.getOrDefault(emptyList()) }
                .deduplicateByCanonicalTitle()
                .take(12)

            val detail = MediaDetail(
                item = baseItem,
                synopsis = overview,
                durationText = durationText,
                seasonCount = if (ref.isMovie) 0 else seasons.size,
                seasons = seasons,
                cast = cast,
                streams = emptyList(),
                captions = emptyList(),
                related = related
            )
            detailCache[cacheKey] = FlixCacheEntry(detail, System.currentTimeMillis() + DETAIL_CACHE_MS)
            detail
        }
    }

    suspend fun getRelated(item: MediaItem, safeMode: Boolean = true): List<MediaItem> = withContext(Dispatchers.IO) {
        val ref = parseRef(item) ?: return@withContext emptyList()
        val kind = if (ref.isMovie) "movie" else "tv"
        val fallbackType = kind
        val results = runCatching {
            tmdbList("/$kind/${ref.id}/recommendations", page = 1, fallbackType = fallbackType)
        }.getOrDefault(emptyList())
        if (results.isNotEmpty()) return@withContext results.take(12)
        runCatching {
            tmdbList("/$kind/${ref.id}/similar", page = 1, fallbackType = fallbackType)
        }.getOrDefault(emptyList()).take(12)
    }

    suspend fun getRelatedById(subjectId: String, safeMode: Boolean = true): List<MediaItem> =
        getRelated(
            MediaItem(
                id = subjectId,
                title = "",
                source = SOURCE_NAME
            ),
            safeMode
        )

    private fun resolvePlaylistUrl(playlistUrl: String, token: String, expires: String, asn: String, canPlayFhd: Boolean, addB: Boolean): String {
        val parsed = playlistUrl.trim().toHttpUrlOrNull() ?: return ""
        val builder = parsed.newBuilder()
        builder.removeAllQueryParameters("token")
        builder.addQueryParameter("token", token)
        builder.removeAllQueryParameters("expires")
        builder.addQueryParameter("expires", expires)
        if (asn.isNotBlank()) {
            builder.removeAllQueryParameters("asn")
            builder.addQueryParameter("asn", asn)
        }
        if (canPlayFhd) builder.addQueryParameter("h", "1")
        if (addB) builder.addQueryParameter("b", "1")
        return builder.build().toString()
    }

    private fun parseMasterPlaylist(playlist: String, playlistUrl: String): Pair<List<StreamOption>, List<CaptionTrack>> {
        val base = playlistUrl.toHttpUrlOrNull() ?: return emptyList<StreamOption>() to emptyList<CaptionTrack>()
        val lines = playlist.lines()
        val headers = linkedMapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Referer" to "$VIXSRC_BASE/",
            "Origin" to VIXSRC_BASE,
            "Accept" to "*/*"
        )
        val options = ArrayList<StreamOption>()
        var pendingInf: String? = null
        var hasSeparateAudio = playlist.contains("#EXT-X-MEDIA:TYPE=AUDIO", ignoreCase = true)
        var bestHeight = 0
        var bestBandwidth = 0L
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                pendingInf = line
                if (line.contains("AUDIO=", ignoreCase = true)) hasSeparateAudio = true
                continue
            }
            if (line.isBlank() || line.startsWith("#")) continue
            val inf = pendingInf ?: continue
            pendingInf = null
            val resolved = runCatching {
                if (line.startsWith("http", ignoreCase = true)) line else base.resolve(line)?.toString().orEmpty()
            }.getOrDefault("")
            if (resolved.isBlank()) continue
            val resMatch = RESOLUTION_REGEX.find(inf)
            val width = resMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val height = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
            val bandwidth = BANDWIDTH_REGEX.find(inf)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            if (height > bestHeight) bestHeight = height
            if (bandwidth > bestBandwidth) bestBandwidth = bandwidth
            val quality = when {
                height >= 2160 -> "2160p"
                height >= 1440 -> "1440p"
                height >= 1080 -> "1080p"
                height >= 720 -> "720p"
                height >= 480 -> "480p"
                height >= 360 -> "360p"
                width >= 1920 -> "1080p"
                width >= 1280 -> "720p"
                height > 0 -> "${height}p"
                else -> "HD"
            }
            val heightRank = when (quality) {
                "2160p" -> 2160
                "1440p" -> 1440
                "1080p" -> 1080
                "720p" -> 720
                "480p" -> 480
                "360p" -> 360
                else -> 720
            }
            val sizeText = if (bandwidth > 0) {
                String.format(Locale.US, "%.1f Mbps", bandwidth / 1_000_000.0)
            } else {
                ""
            }
            val idHash = kotlin.math.abs(resolved.hashCode())
            options.add(
                StreamOption(
                    id = "flixvision:${heightRank}:$idHash",
                    label = "$quality • Server 4 Direct",
                    quality = quality,
                    url = resolved,
                    format = "HLS",
                    sizeText = sizeText,
                    headers = headers
                )
            )
        }
        val baseQuality = when {
            bestHeight >= 2160 -> "2160p"
            bestHeight >= 1440 -> "1440p"
            bestHeight >= 1080 -> "1080p"
            bestHeight >= 720 -> "720p"
            bestHeight >= 480 -> "480p"
            else -> options.firstOrNull()?.quality ?: "HD"
        }
        // VixSrc serves video-only variant playlists plus a separate audio rendition group.
        // Playing a variant URL directly would drop audio, so hand the master playlist to ExoPlayer
        // (it negotiates video quality, audio rendition and HLS renditions automatically).
        if (hasSeparateAudio && options.isNotEmpty()) {
            val sizeText = if (bestBandwidth > 0) {
                String.format(Locale.US, "%.1f Mbps", bestBandwidth / 1_000_000.0)
            } else {
                ""
            }
            val masterOption = StreamOption(
                id = "flixvision:auto:${kotlin.math.abs(playlistUrl.hashCode())}",
                label = "Auto $baseQuality • Server 4 Direct",
                quality = baseQuality,
                url = playlistUrl,
                format = "HLS",
                sizeText = sizeText,
                headers = headers
            )
            return listOf(masterOption) to emptyList()
        }
        if (options.isEmpty()) {
            // Some embed endpoints directly return a media playlist instead of a master playlist.
            val isMediaPlaylist = playlist.contains("#EXT-X-TARGETDURATION", ignoreCase = true) ||
                playlist.contains("#EXTINF", ignoreCase = true)
            if (isMediaPlaylist) {
                options.add(
                    StreamOption(
                        id = "flixvision:media:${kotlin.math.abs(playlistUrl.hashCode())}",
                        label = "HD • Server 4 Direct",
                        quality = "HD",
                        url = playlistUrl,
                        format = "HLS",
                        headers = headers
                    )
                )
            }
        }
        val deduped = options
            .distinctBy { it.url }
            .sortedByDescending { option ->
                when (option.quality) {
                    "2160p", "4K" -> 2160
                    "1440p" -> 1440
                    "1080p" -> 1080
                    "720p" -> 720
                    "480p" -> 480
                    "360p" -> 360
                    else -> 720
                }
            }
        return deduped to emptyList()
    }

    private suspend fun fetchVixSrc(ref: FlixRef, imdbId: String, season: Int, episode: Int): Pair<List<StreamOption>, List<CaptionTrack>> {
        val apiPath = if (ref.isMovie) {
            "/api/movie/$imdbId"
        } else {
            "/api/tv/$imdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}"
        }
        val apiHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Accept" to "application/json",
            "Referer" to "$VIXSRC_BASE/"
        )
        val apiBody = getText(VIXSRC_BASE + apiPath, apiHeaders)
        val src = runCatching { JSONObject(apiBody).optString("src") }.getOrDefault("").trim()
        if (src.isBlank()) return emptyList<StreamOption>() to emptyList<CaptionTrack>()

        val embedUrl = if (src.startsWith("http", ignoreCase = true)) {
            src
        } else {
            VIXSRC_BASE + (if (src.startsWith("/")) src else "/$src")
        }
        val embedHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
            "Accept-Language" to "en-US,en;q=0.5",
            "Referer" to "$VIXSRC_BASE/"
        )
        val html = getText(embedUrl, embedHeaders)
        val marker = html.indexOf("window.masterPlaylist")
        val block = if (marker >= 0) {
            val endScript = html.indexOf("</script>", marker).takeIf { it > marker } ?: (marker + 1600)
            html.substring(marker, minOf(html.length, endScript))
        } else {
            html
        }
        val token = TOKEN_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val expires = EXPIRES_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val asn = ASN_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val playlistBase = PLAYLIST_URL_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (token.isBlank() || expires.isBlank() || playlistBase.isBlank()) {
            return emptyList<StreamOption>() to emptyList<CaptionTrack>()
        }
        val canPlayFhd = CAN_PLAY_FHD_REGEX.containsMatchIn(html)
        val addB = src.contains("b=1", ignoreCase = true) || embedUrl.contains("b=1", ignoreCase = true)
        val playlistUrl = resolvePlaylistUrl(playlistBase, token, expires, asn, canPlayFhd, addB)
        if (playlistUrl.isBlank()) return emptyList<StreamOption>() to emptyList<CaptionTrack>()

        val playlistHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Accept" to "*/*",
            "Referer" to embedUrl,
            "Origin" to VIXSRC_BASE
        )
        val playlist = runCatching {
            getText(playlistUrl, playlistHeaders)
        }.getOrElse {
            // Fallback host used by the desktop player if vixsrc.to playlist edge rejects the request.
            val fallbackUrl = playlistUrl.replace("://vixsrc.to/", "://vixcloud.cc/")
            if (fallbackUrl == playlistUrl) throw it
            getText(fallbackUrl, playlistHeaders)
        }
        val (options, _) = parseMasterPlaylist(playlist, playlistUrl)
        if (options.isEmpty()) {
            return emptyList<StreamOption>() to emptyList<CaptionTrack>()
        }
        val captions = resolveSubtitleTracks(playlist, playlistUrl)
        return options to captions
    }

    private val SUBTITLE_MEDIA_REGEX =
        Regex("""#EXT-X-MEDIA:[^\n]*TYPE=SUBTITLES[^\n]*""", RegexOption.IGNORE_CASE)
    private val URI_ATTR_REGEX = Regex("""URI="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val NAME_ATTR_REGEX = Regex("""NAME="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val LANGUAGE_ATTR_REGEX = Regex("""LANGUAGE="([^"]+)"""", RegexOption.IGNORE_CASE)

    private suspend fun resolveSubtitleTracks(playlist: String, masterUrl: String): List<CaptionTrack> {
        val masterBase = masterUrl.toHttpUrlOrNull() ?: return emptyList()
        val entries = SUBTITLE_MEDIA_REGEX.findAll(playlist).mapNotNull { match ->
            val line = match.value
            val uri = URI_ATTR_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (uri.isBlank()) return@mapNotNull null
            val resolved = masterBase.resolve(uri)?.toString() ?: uri
            val label = NAME_ATTR_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val language = LANGUAGE_ATTR_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty().lowercase()
            Triple(language.ifBlank { "und" }, label.ifBlank { language.ifBlank { "Subtitle" } }, resolved)
        }.distinctBy { it.first + "|" + it.second }.toList()
        if (entries.isEmpty()) return emptyList()
        // Keep extraction fast and focused: English + Bengali + Hindi first, then fill up to 3 tracks.
        val preferred = listOf("eng", "en", "ben", "bn", "hin", "hi")
        val ordered = entries.sortedBy { entry ->
            preferred.indexOf(entry.first).let { if (it >= 0) it else 100 }
        }.take(3)
        val subHeaders = mapOf(
            "User-Agent" to CHROME_USER_AGENT,
            "Referer" to "$VIXSRC_BASE/",
            "Accept" to "*/*"
        )
        return supervisorScope {
            ordered.map { (language, label, subPlaylistUrl) ->
                async {
                    val vttUrl = runCatching {
                        val subPlaylist = getText(subPlaylistUrl, subHeaders, captionHttpClient)
                        subPlaylist.lineSequence()
                            .map { it.trim() }
                            .firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                            ?.let { line ->
                                if (line.startsWith("http", ignoreCase = true)) line
                                else subPlaylistUrl.toHttpUrlOrNull()?.resolve(line)?.toString().orEmpty()
                            }
                            .orEmpty()
                    }.getOrDefault("")
                    if (vttUrl.isBlank()) {
                        null
                    } else {
                        CaptionTrack(
                            id = "flixvision:sub:$language:${kotlin.math.abs(vttUrl.hashCode())}",
                            language = language,
                            label = label,
                            url = vttUrl
                        )
                    }
                }
            }.mapNotNull { it.await() }
        }
    }

    suspend fun getStreams(
        item: MediaItem,
        isMovie: Boolean,
        season: Int,
        episode: Int
    ): Pair<List<StreamOption>, List<CaptionTrack>> = withContext(Dispatchers.IO) {
        val ref = parseRef(item)
        var effectiveRef = ref
        if (effectiveRef == null && item.title.isNotBlank()) {
            val clean = item.title.trim()
            val found = runCatching {
                tmdbList(
                    "/search/multi",
                    mapOf("query" to clean),
                    page = 1,
                    fallbackType = if (isMovie) "movie" else "tv"
                )
            }.getOrDefault(emptyList())
            val matched = found.firstOrNull {
                (if (isMovie) it.mediaType == MediaCategoryType.MOVIE else it.mediaType == MediaCategoryType.SERIES) &&
                    it.title.equals(clean, ignoreCase = true)
            } ?: found.firstOrNull {
                if (isMovie) it.mediaType == MediaCategoryType.MOVIE else it.mediaType == MediaCategoryType.SERIES
            } ?: found.firstOrNull()
            effectiveRef = parseRef(matched)
        }
        val activeRef = effectiveRef ?: return@withContext emptyList<StreamOption>() to emptyList<CaptionTrack>()
        val effSeason = if (activeRef.isMovie) 0 else season.coerceAtLeast(1)
        val effEpisode = if (activeRef.isMovie) 0 else episode.coerceAtLeast(1)
        val cacheKey = "${activeRef.isMovie}:${activeRef.id}:$effSeason:$effEpisode"
        streamCache.fresh(cacheKey)?.let { return@withContext it }

        val imdbId = resolveImdbIdForStream(activeRef)
        if (imdbId.isBlank()) return@withContext emptyList<StreamOption>() to emptyList<CaptionTrack>()

        val result = runCatching {
            fetchVixSrc(activeRef, imdbId, effSeason, effEpisode)
        }.onFailure { err ->
            Log.w(TAG, "VixSrc stream extraction failed for ${activeRef.id}: ${err.message}")
        }.getOrDefault(emptyList<StreamOption>() to emptyList<CaptionTrack>())

        if (result.first.isNotEmpty()) {
            streamCache[cacheKey] = FlixCacheEntry(result, System.currentTimeMillis() + 240_000L)
        }
        result
    }

    private suspend fun resolveImdbIdForStream(ref: FlixRef): String {
        val cacheKey = "${if (ref.isMovie) "movie" else "tv"}:${ref.id}"
        imdbCache.fresh(cacheKey)?.let { if (it.isNotBlank()) return it }
        return fetchImdbFromApi(ref)
    }

    suspend fun getCuratedShelves(): List<HomeSection> = withContext(Dispatchers.IO) {
        supervisorScope {
            val actionDef = async {
                runCatching { filter("movies", "Action", "", 1, true) }.getOrDefault(emptyList())
            }
            val thrillerDef = async {
                runCatching { filter("movies", "Thriller", "", 1, true) }.getOrDefault(emptyList())
            }
            val animeDef = async {
                runCatching { discoverForGenreKey("anime", 1) }.getOrDefault(emptyList())
            }
            val bengaliDef = async {
                runCatching { discoverForGenreKey("bengali", 1) }.getOrDefault(emptyList())
            }
            val kdramaDef = async {
                runCatching { discoverForGenreKey("kdrama", 1) }.getOrDefault(emptyList())
            }
            val newestDef = async {
                runCatching { discoverForGenreKey("new2026", 1) }.getOrDefault(emptyList())
            }
            buildList {
                newestDef.await().takeIf { it.size >= 3 }?.let {
                    add(HomeSection("curated_new_2026", "New Releases 2026", it.take(15), "genre:new2026"))
                }
                bengaliDef.await().takeIf { it.size >= 3 }?.let {
                    add(HomeSection("curated_bengali", "Bangla & Kolkata Cinema", it.take(15), "genre:bengali"))
                }
                animeDef.await().takeIf { it.size >= 3 }?.let {
                    add(HomeSection("curated_anime", "Top Anime Hits", it.take(15), "genre:anime"))
                }
                kdramaDef.await().takeIf { it.size >= 3 }?.let {
                    add(HomeSection("curated_kdrama", "K-Drama & Asian Hits", it.take(15), "genre:kdrama"))
                }
                actionDef.await().takeIf { it.size >= 3 }?.let {
                    add(HomeSection("curated_action", "Action & Sci-Fi", it.take(15), "genre:action"))
                }
                thrillerDef.await().takeIf { it.size >= 3 }?.let {
                    add(HomeSection("curated_thriller", "Thriller & Crime", it.take(15), "genre:thriller"))
                }
            }
        }
    }
}
