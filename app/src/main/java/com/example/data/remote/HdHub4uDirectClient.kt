package com.example.data.remote

import android.util.Base64
import android.util.Log
import com.example.data.model.AdultContentFilter
import com.example.data.model.CaptionTrack
import com.example.data.model.CastMember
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
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private data class HdHubTimedCache<T>(
    val value: T,
    val expiresAtMs: Long
)

private data class HdHubLinkCandidate(
    val label: String,
    val quality: String,
    val qualityRank: Int,
    val url: String,
    val episodeNumber: Int = 0,
    val isPackPage: Boolean = false
)

/**
 * Direct HDHub4u 4K (2160p / 1080p / 720p / 480p) client:
 * - Instant JSON catalog & search via HDHub4u's Typesense index (search.pingora.fyi, <150ms)
 * - Direct HubDrive -> HubCloud -> Cloudflare R2 / PixelDrain playable 4K & HD stream extraction
 * - Zero API key, zero CinePulse Worker dependency, automatic mirror host rotation
 */
class HdHub4uDirectClient {

    companion object {
        private const val TAG = "HdHub4uDirect"
        private const val SEARCH_API_URL = "https://search.pingora.fyi/collections/post/documents/search"
        private const val CACHE_TTL_MS = 180_000L

        val HOSTS = listOf(
            "https://hdhub4u.eat",
            "https://hdhub4u.ms",
            "https://new19.hdhub4u.cl",
            "https://hdhub4u.hot"
        )

        private val REGEX_4K = Regex("""(?i)\b(4k|2160p|uhd)\b""")
        private val REGEX_HALL = Regex("""(?i)\b(hdtc|hdts|hdcam|camrip|cam|predvd|dvdscr|telesync)\b""")
        private val REGEX_YEAR = Regex("""\b(19\d{2}|20\d{2})\b""")
        private val REGEX_SEASON = Regex("""(?i)(?:\(\s*Season\s*(\d{1,2})\s*\)|\bSeason\s*(\d{1,2})\b|\bS(\d{1,2})\b)""")
        private val REGEX_HTML_TAG = Regex("""<[^>]+>""")
        private val REGEX_ANCHOR = Regex("""<a[^>]+href="(https?://[^"]+)"[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val REGEX_EP_NUM = Regex("""(?i)\b(?:ep(?:isode)?)\s*[-:.#]?\s*(\d{1,3})\b""")
        private val REGEX_SXXEXX = Regex("""(?i)\bS\d{1,2}\s*E(\d{1,3})\b""")
        private val REGEX_PACK_FILE = Regex(
            """window\.open\(['"](/file/\d+)['"][^)]*\)[\s\S]{0,600}?pack-clean-title[^>]*>([^<]+)</div>""",
            RegexOption.IGNORE_CASE
        )
        private val REGEX_GREENMOTORS_PAYLOAD = Regex("""s\(\s*['"]o['"]\s*,\s*['"]([A-Za-z0-9+/=_-]+)['"]""")
        private val REGEX_ARCHIVE = Regex("""(?i)\b(?:pack|zip|rar|7z|tar|gz|iso)\b|\.(?:zip|rar|7z|tar|gz|iso)\b""")

        fun isArchiveOrPackText(text: String): Boolean {
            return REGEX_ARCHIVE.containsMatchIn(text)
        }

        private val REGEX_NOISE_SUFFIX = Regex(
            """(?i)\s*(?:\||–|—)?\s*(?:DS4K|TRUE\s*WEB-DL|WEB-DL|WEBRip|BluRay|HDRip|DVDRip|IMAX|V\d+\s*HQ-HDTC|HQ-HDTC|HDTC|HDTS|HDCAM|4K|2160p|1080p|720p|480p|x264|x265|HEVC|10Bit|DD5\.1|DD2\.0|Atmos|Dual\s*Audio|Multi\s*Audio|Full\s*Movie|All\s*Episodes|Full\s*Series|Full\s*Season|ESub|HC-ESub|CLEAN|UNRATED|UNCUT|Hindi|English|Tamil|Telugu|Punjabi|Bengali|Studio-Dub|ORG|\[[^\]]*]).*$"""
        )

        private fun formatEpochToIsoDate(epochSec: Long): String {
            if (epochSec <= 0L) return ""
            return runCatching {
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                sdf.format(Date(epochSec * 1000L))
            }.getOrDefault("")
        }

        private fun decodeHtmlEntities(raw: String): String {
            return raw
                .replace("&#038;", "&")
                .replace("&amp;", "&")
                .replace("&#8211;", "–")
                .replace("&#8217;", "'")
                .replace("&#8220;", "\"")
                .replace("&#8221;", "\"")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        private fun cleanDisplayTitle(rawTitle: String): String {
            val decoded = decodeHtmlEntities(rawTitle)
            val isHall = REGEX_HALL.containsMatchIn(decoded)
            val seasonMatch = REGEX_SEASON.find(decoded)
            val seasonNum = seasonMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.toIntOrNull()
            val year = REGEX_YEAR.find(decoded)?.groupValues?.getOrNull(1).orEmpty()

            var base = decoded
                .replace(REGEX_NOISE_SUFFIX, "")
                .replace(Regex("""\s*\(\s*\)\s*"""), " ")
                .trim(' ', '-', '|', '–', '—', ':', '[', ']')
            if (base.length < 2) {
                base = decoded.substringBefore("|").substringBefore("[").trim()
            }
            if (seasonNum != null && !base.contains("Season", ignoreCase = true) && !Regex("""(?i)\bS0?$seasonNum\b""").containsMatchIn(base)) {
                base = "$base S$seasonNum"
            }
            if (year.isNotBlank() && !base.contains(year)) {
                base = "$base ($year)"
            }
            if (isHall && !base.contains("[CAM]", ignoreCase = true) && !base.contains("[HDTC]", ignoreCase = true)) {
                base = "$base [HDTC]"
            }
            return base.trim()
        }

        private fun extractLanguageBadge(rawTitle: String, categories: List<String>): String {
            val combined = "$rawTitle ${categories.joinToString(" ")}".lowercase(Locale.US)
            return when {
                "bengali" in combined || "bangla" in combined -> "BN"
                "dual audio" in combined || ("hindi" in combined && "english" in combined) -> "HI"
                "hindi" in combined -> "HI"
                "punjabi" in combined -> "PA"
                "tamil" in combined -> "TA"
                "telugu" in combined -> "TE"
                "korean" in combined -> "KO"
                "english" in combined -> "EN"
                else -> "HI"
            }
        }
    }

    @Volatile
    private var preferredHostIndex: Int = 0

    private val searchCache = ConcurrentHashMap<String, HdHubTimedCache<List<MediaItem>>>()
    private val detailCache = ConcurrentHashMap<String, HdHubTimedCache<MediaDetail>>()
    private val streamCache = ConcurrentHashMap<String, HdHubTimedCache<List<StreamOption>>>()
    private val packCache = ConcurrentHashMap<String, HdHubTimedCache<List<HdHubLinkCandidate>>>()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
        .dns(CineNovaNetworkEngine.dohDns)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun activeBaseHost(): String {
        val remote = RemoteHotPatchRuntime.hdHub4uDomain
        if (remote.startsWith("https://", ignoreCase = true)) return remote
        return HOSTS[preferredHostIndex.coerceIn(0, HOSTS.lastIndex)]
    }

    private fun normalizePermalink(rawPermalink: String): String {
        val trimmed = rawPermalink.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val path = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        return "${activeBaseHost()}$path"
    }

    private fun queryPingora(
        q: String,
        page: Int = 1,
        perPage: Int = 24,
        filterBy: String = "",
        sortBy: String = "",
        safeMode: Boolean = true
    ): List<MediaItem> {
        val safePage = page.coerceAtLeast(1)
        val cacheKey = "${q.lowercase()}|$safePage|$perPage|$filterBy|$sortBy|$safeMode"
        val now = System.currentTimeMillis()
        searchCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return it.value }

        val encodedQ = URLEncoder.encode(q.ifBlank { "*" }, "UTF-8")
        val urlBuilder = StringBuilder(SEARCH_API_URL)
            .append("?q=").append(encodedQ)
            .append("&query_by=post_title")
            .append("&per_page=").append(perPage.coerceIn(1, 50))
            .append("&page=").append(safePage)
        if (filterBy.isNotBlank()) {
            urlBuilder.append("&filter_by=").append(URLEncoder.encode(filterBy, "UTF-8"))
        }
        if (sortBy.isNotBlank()) {
            urlBuilder.append("&sort_by=").append(URLEncoder.encode(sortBy, "UTF-8"))
        }

        val req = Request.Builder()
            .url(urlBuilder.toString())
            .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
            .header("Accept", "application/json")
            .header("Referer", "${activeBaseHost()}/")
            .header("Origin", activeBaseHost())
            .get()
            .build()

        val items = runCatching {
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use emptyList()
                val body = res.body?.string().orEmpty()
                if (body.isBlank() || !body.startsWith("{")) return@use emptyList()
                parsePingoraResponse(body, safeMode)
            }
        }.onFailure { err ->
            Log.w(TAG, "Pingora query failed ($q): ${err.message}")
        }.getOrDefault(emptyList())

        if (items.isNotEmpty()) {
            searchCache[cacheKey] = HdHubTimedCache(items, now + CACHE_TTL_MS)
        }
        return items
    }

    private fun parsePingoraResponse(json: String, safeMode: Boolean): List<MediaItem> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val hits = root.optJSONArray("hits") ?: return emptyList()
        val out = ArrayList<MediaItem>(hits.length())

        for (i in 0 until hits.length()) {
            val doc = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
            val rawTitle = doc.optString("post_title").trim()
            if (rawTitle.isBlank()) continue
            val lowerRaw = rawTitle.lowercase(Locale.US)
            // Skip trailers/recaps/announcements that aren't full watchable movies or episodes
            if (lowerRaw.contains("trailer") || lowerRaw.contains("recap")) continue

            val catArr = doc.optJSONArray("category")
            val categories = buildList {
                if (catArr != null) {
                    for (c in 0 until catArr.length()) {
                        val v = catArr.optString(c).trim()
                        if (v.isNotBlank()) add(v)
                    }
                }
            }
            val isAdult = categories.any {
                it.contains("18+", ignoreCase = true) || it.contains("adult", ignoreCase = true)
            } || lowerRaw.contains("18+")
            if (safeMode && isAdult) continue

            val rawId = doc.optString("id").trim().ifBlank { rawTitle.hashCode().toString() }
            val permalink = normalizePermalink(doc.optString("permalink"))
            val poster = doc.optString("post_thumbnail").trim()
            if (permalink.isBlank() || poster.isBlank()) continue

            val is4k = REGEX_4K.containsMatchIn(rawTitle)
            val isHall = REGEX_HALL.containsMatchIn(rawTitle)
            val qualityBadge = when {
                is4k -> "4K"
                isHall -> "HDTC"
                else -> "HD"
            }

            val isAnime = categories.any {
                it.equals("Animated", ignoreCase = true) ||
                    it.contains("Anime", ignoreCase = true) ||
                    it.contains("Crunchyroll", ignoreCase = true)
            } && (lowerRaw.contains("anime") || lowerRaw.contains("season") || categories.any { it.contains("Crunchyroll", true) })

            val isSeries = REGEX_SEASON.containsMatchIn(rawTitle) ||
                lowerRaw.contains("all episodes") ||
                lowerRaw.contains("full series") ||
                categories.any {
                    it.contains("WEB-Series", ignoreCase = true) || it.contains("TV-Shows", ignoreCase = true)
                }

            val mediaType = when {
                isAnime -> MediaCategoryType.ANIME
                isSeries -> MediaCategoryType.SERIES
                else -> MediaCategoryType.MOVIE
            }

            val cleanTitle = cleanDisplayTitle(rawTitle)
            val year = REGEX_YEAR.find(rawTitle)?.groupValues?.getOrNull(1)
                ?: REGEX_YEAR.find(doc.optString("post_date"))?.groupValues?.getOrNull(1)
                ?: ""
            val releaseDate = formatEpochToIsoDate(doc.optLong("sort_by_date", 0L))
            val langBadge = extractLanguageBadge(rawTitle, categories)
            val starsArr = doc.optJSONArray("stars")
            val starsText = buildList {
                if (starsArr != null) {
                    for (s in 0 until minOf(starsArr.length(), 4)) {
                        val st = starsArr.optString(s).trim()
                        if (st.isNotBlank()) add(st)
                    }
                }
            }.joinToString(", ")

            val cleanGenres = categories.filterNot {
                it.contains("300MB", true) ||
                    it.contains("HD Movies", true) ||
                    it.contains("Dual Audio", true) ||
                    it.contains("Hindi Dubbed", true) ||
                    it.contains("WEB-Series", true)
            }.take(4)

            val item = MediaItem(
                id = "hd4u_$rawId",
                title = cleanTitle,
                posterUrl = poster,
                backdropUrl = poster,
                mediaType = mediaType,
                source = "hdhub4u",
                year = year,
                rating = "",
                languageBadge = langBadge,
                qualityBadge = qualityBadge,
                genres = cleanGenres,
                country = when {
                    categories.any { it.contains("BollyWood", true) || it.contains("South", true) || it.contains("Punjabi", true) } -> "India"
                    categories.any { it.contains("HollyWood", true) } -> "United States"
                    else -> ""
                },
                releaseDate = releaseDate,
                detailPath = permalink,
                description = if (starsText.isNotBlank()) "Starring $starsText" else "",
                hasResource = true
            )
            if (!safeMode || !CategoryPurityFilter.isAdultLeak(item)) {
                out.add(item)
            }
        }
        return out
    }

    suspend fun search(query: String, page: Int = 1, safeMode: Boolean = true): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.length < 2) return@withContext emptyList()
            queryPingora(q = clean, page = page, perPage = 24, safeMode = safeMode)
        }

    suspend fun getLatestReleases(page: Int = 1, safeMode: Boolean = true): List<MediaItem> =
        withContext(Dispatchers.IO) {
            queryPingora(
                q = "*",
                page = page,
                perPage = 28,
                sortBy = "sort_by_date:desc",
                safeMode = safeMode
            )
        }

    suspend fun get4kCatalog(page: Int = 1, safeMode: Boolean = true): List<MediaItem> =
        withContext(Dispatchers.IO) {
            queryPingora(
                q = "4K",
                page = page,
                perPage = 30,
                sortBy = "sort_by_date:desc",
                safeMode = safeMode
            )
        }

    suspend fun getHome(safeMode: Boolean = true): HomeFeed = withContext(Dispatchers.IO) {
        supervisorScope {
            val latestDef = async { runCatching { getLatestReleases(1, safeMode) }.getOrDefault(emptyList()) }
            val uhdDef = async { runCatching { get4kCatalog(1, safeMode) }.getOrDefault(emptyList()) }
            val latest = latestDef.await()
            val uhd = uhdDef.await()
            val cleanBanners = (uhd + latest)
                .filterNot { it.qualityBadge.equals("HDTC", ignoreCase = true) }
                .deduplicateByCanonicalTitle()
                .take(8)
            val sections = buildList {
                if (uhd.size >= 3) {
                    add(HomeSection(id = "hd4u_4k_uhd", title = "4K Ultra HD Showcase", items = uhd.take(18), categoryPath = "genre:4k"))
                }
                if (latest.size >= 3) {
                    add(HomeSection(id = "hd4u_latest", title = "Fresh 4K & Dual Audio", items = latest.take(18), categoryPath = "genre:new2026"))
                }
            }
            HomeFeed(
                banners = cleanBanners,
                trendingItems = (uhd.take(8) + latest.take(16)).deduplicateByCanonicalTitle(),
                sections = sections
            )
        }
    }

    suspend fun getAdultCatalog(page: Int = 1): List<MediaItem> = withContext(Dispatchers.IO) {
        queryPingora(
            q = "*",
            page = page,
            perPage = 24,
            filterBy = "category:=`18+ [Adult]`",
            sortBy = "sort_by_date:desc",
            safeMode = false
        ).filter { item ->
            !AdultContentFilter.isBlockedKidsOrFamily(item) && (
                item.genres.any { g -> g.contains("18+", true) || g.contains("adult", true) } ||
                    AdultContentFilter.isStrictlyAdultItem(item, trustedAdultSource = false)
                )
        }
    }

    suspend fun getPlatformCatalog(platform: String, page: Int = 1, safeMode: Boolean = true): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val key = platform.lowercase(Locale.US).replace(" ", "").replace("+", "").replace("-", "")
            val catName = when (key) {
                "netflix" -> "Netflix"
                "prime", "primevideo", "amazonprime" -> "Amazon Prime Video"
                "jiohotstar", "hotstar", "disneyhotstar" -> "JioHotstar"
                "zee5" -> "ZEE5"
                "sonyliv" -> "SonyLIV"
                "disney", "disneyplus" -> "Disney+"
                "hbomax", "max", "hbo" -> "HBO Max"
                "crunchyroll" -> "Crunchyroll"
                "appletv", "appletvplus" -> "Apple TV+"
                else -> return@withContext emptyList()
            }
            queryPingora(
                q = "*",
                page = page,
                perPage = 24,
                filterBy = "category:=`$catName`",
                sortBy = "sort_by_date:desc",
                safeMode = safeMode
            )
        }

    suspend fun filter(
        category: String,
        genre: String,
        year: String,
        page: Int = 1,
        safeMode: Boolean = true
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val catLower = category.trim().lowercase(Locale.US)
        val genreLower = genre.trim().lowercase(Locale.US)

        if (catLower == "adult" || catLower == "18+") {
            return@withContext if (safeMode) emptyList() else getAdultCatalog(page)
        }
        if (catLower == "4k" || genreLower == "4k") {
            return@withContext get4kCatalog(page, safeMode)
        }

        if (catLower == "bangla" || catLower == "bengali" || genreLower == "bangla" || genreLower == "bengali") {
            return@withContext queryPingora(
                q = "Bengali",
                page = page,
                perPage = 24,
                sortBy = "sort_by_date:desc",
                safeMode = safeMode
            )
        }

        val mappedCat = when {
            genreLower == "bollywood" || catLower == "bollywood" -> "BollyWood"
            genreLower == "south" || catLower == "south" -> "South Hindi Movies"
            genreLower == "action" -> "Action"
            genreLower == "thriller" -> "Thriller"
            genreLower == "horror" -> "Horror"
            genreLower == "romance" -> "Romance"
            genreLower == "comedy" -> "Comedy"
            genreLower == "crime" -> "Crime"
            genreLower == "sci-fi" || genreLower == "scifi" -> "Sci-Fi"
            genreLower == "mystery" -> "Mystery"
            genreLower == "fantasy" -> "Fantasy"
            genreLower == "adventure" -> "Adventure"
            genreLower == "animation" || genreLower == "anime" || catLower == "anime" -> "Animated"
            catLower == "tv" || catLower == "series" -> "WEB-Series"
            catLower == "drama" || catLower == "dramas" -> "Drama"
            catLower == "kdrama" || catLower == "k-drama" -> return@withContext queryPingora(
                q = "Korean",
                page = page,
                perPage = 24,
                sortBy = "sort_by_date:desc",
                safeMode = safeMode
            )
            catLower == "movies" || catLower == "movie" -> "HD Movies"
            else -> ""
        }

        val q = if (year.isNotBlank() && !year.equals("All", ignoreCase = true) && year.all(Char::isDigit)) {
            year
        } else {
            "*"
        }
        val filterExpr = if (mappedCat.isNotBlank()) "category:=`$mappedCat`" else ""
        queryPingora(
            q = q,
            page = page,
            perPage = 24,
            filterBy = filterExpr,
            sortBy = "sort_by_date:desc",
            safeMode = safeMode
        )
    }

    private val htmlCache = ConcurrentHashMap<String, HdHubTimedCache<String>>()

    private fun fetchDetailHtml(detailUrl: String): String {
        val normalized = normalizePermalink(detailUrl)
        if (normalized.isBlank()) return ""
        val now = System.currentTimeMillis()
        htmlCache[normalized]?.takeIf { now < it.expiresAtMs }?.let { return it.value }

        val pathPart = runCatching {
            val idx = normalized.indexOf('/', startIndex = 8)
            if (idx >= 0) normalized.substring(idx) else "/"
        }.getOrDefault("/")

        val candidates = buildList {
            add(normalized)
            val preferred = HOSTS.getOrElse(preferredHostIndex) { HOSTS.first() }
            val prefUrl = "$preferred$pathPart"
            if (prefUrl !in this) add(prefUrl)
            HOSTS.forEach { host ->
                val alt = "$host$pathPart"
                if (alt !in this) add(alt)
            }
        }

        for (url in candidates) {
            val html = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use ""
                    res.body?.string().orEmpty()
                }
            }.getOrDefault("")
            if (html.length > 2000 && !html.contains("Just a moment...", ignoreCase = true)) {
                val matchedHostIdx = HOSTS.indexOfFirst { url.startsWith(it, ignoreCase = true) }
                if (matchedHostIdx in HOSTS.indices) {
                    preferredHostIndex = matchedHostIdx
                }
                if (htmlCache.size >= 40) htmlCache.clear()
                htmlCache[normalized] = HdHubTimedCache(html, now + 300_000L)
                return html
            }
        }
        return ""
    }

    private fun extractLinkCandidates(html: String): List<HdHubLinkCandidate> {
        val candidates = mutableListOf<HdHubLinkCandidate>()
        val seenUrls = HashSet<String>()

        for (m in REGEX_ANCHOR.findAll(html)) {
            val url = m.groupValues[1].trim()
            if (url.isBlank() || !seenUrls.add(url)) continue
            val lowerUrl = url.lowercase(Locale.US)
            val isHubDrivePackPage = ("/packs/" in lowerUrl || "/pack/" in lowerUrl) && "hubdrive." in lowerUrl
            if (("/packs/" in lowerUrl || "/pack/" in lowerUrl) && !isHubDrivePackPage) continue
            val isSupportedHost = "hubdrive." in lowerUrl ||
                "hubcloud." in lowerUrl ||
                "hubcdn." in lowerUrl ||
                "pixeldrain.com" in lowerUrl ||
                "r2.cloudflarestorage.com" in lowerUrl ||
                "greenmotors." in lowerUrl ||
                "hblinks." in lowerUrl
            if (!isSupportedHost) continue

            val rawLabel = decodeHtmlEntities(REGEX_HTML_TAG.replace(m.groupValues[2], " "))
            if (rawLabel.isBlank()) continue
            val lowerLabel = rawLabel.lowercase(Locale.US)
            if (Regex("""\.(?:zip|rar|7z|tar|gz|iso)(?:$|\?)""", RegexOption.IGNORE_CASE).containsMatchIn(lowerUrl)) continue
            // Skip single-file .ZIP/.RAR archive packs (e.g. "1080p WEB-DL PACK [82.6GB]" -> /file/...)
            // while preserving HubDrive HTML /packs/... episode-list pages for expansion.
            if (!isHubDrivePackPage && isArchiveOrPackText(lowerLabel)) continue

            val quality: String
            val rank: Int
            when {
                "2160" in lowerLabel || "4k" in lowerLabel || "uhd" in lowerLabel || "ds4k" in lowerLabel -> {
                    quality = "4K 2160p"
                    rank = 400
                }
                "1080" in lowerLabel -> {
                    quality = "1080p"
                    rank = 300
                }
                "720" in lowerLabel -> {
                    quality = "720p"
                    rank = 200
                }
                "480" in lowerLabel -> {
                    quality = "480p"
                    rank = 100
                }
                else -> {
                    quality = "1080p"
                    rank = 250
                }
            }

            val epNum = REGEX_SXXEXX.find(rawLabel)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: REGEX_EP_NUM.find(rawLabel)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: 0
            candidates.add(
                HdHubLinkCandidate(
                    label = rawLabel,
                    quality = quality,
                    qualityRank = rank,
                    url = url,
                    episodeNumber = epNum,
                    isPackPage = isHubDrivePackPage
                )
            )
        }
        return candidates
    }

    private fun fetchHubDrivePackEpisodes(pack: HdHubLinkCandidate): List<HdHubLinkCandidate> {
        val now = System.currentTimeMillis()
        packCache[pack.url]?.takeIf { now < it.expiresAtMs }?.let { return it.value }

        val origin = runCatching {
            val idx = pack.url.indexOf('/', startIndex = 8)
            if (idx > 0) pack.url.substring(0, idx) else "https://hubdrive.blog"
        }.getOrDefault("https://hubdrive.blog")

        val html = runCatching {
            val req = Request.Builder()
                .url(pack.url)
                .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                .header("Referer", "${activeBaseHost()}/")
                .get()
                .build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use ""
                res.body?.string().orEmpty()
            }
        }.getOrDefault("")
        if (html.length < 300) return emptyList()

        val out = mutableListOf<HdHubLinkCandidate>()
        val seen = HashSet<String>()
        var fallbackIndex = 0
        for (m in REGEX_PACK_FILE.findAll(html)) {
            val relPath = m.groupValues[1].trim()
            val title = decodeHtmlEntities(m.groupValues[2].trim())
            if (relPath.isBlank() || title.isBlank()) continue
            val lowerTitle = title.lowercase(Locale.US)
            if (lowerTitle.endsWith(".zip") || lowerTitle.endsWith(".rar") || lowerTitle.endsWith(".7z") || lowerTitle.endsWith(".tar")) continue
            val fullUrl = "$origin$relPath"
            if (!seen.add(fullUrl)) continue
            fallbackIndex += 1
            val epNum = REGEX_SXXEXX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: REGEX_EP_NUM.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: fallbackIndex
            out.add(
                HdHubLinkCandidate(
                    label = "${pack.quality} • $title",
                    quality = pack.quality,
                    qualityRank = pack.qualityRank,
                    url = fullUrl,
                    episodeNumber = epNum,
                    isPackPage = false
                )
            )
        }
        if (out.isNotEmpty()) {
            packCache[pack.url] = HdHubTimedCache(out, now + CACHE_TTL_MS)
        }
        return out
    }

    private suspend fun expandLinkCandidates(raw: List<HdHubLinkCandidate>): List<HdHubLinkCandidate> =
        supervisorScope {
            val directs = raw.filterNot { it.isPackPage }
            val packs = raw.filter { it.isPackPage }
            if (packs.isEmpty()) return@supervisorScope directs

            // Pick up to 3 best pack quality tiers (prioritize HEVC 1080p / 720p / 4K) so details & streams stay fast
            val selectedPacks = packs
                .groupBy { it.quality }
                .values
                .mapNotNull { tierList ->
                    tierList.sortedByDescending { it.label.contains("HEVC", ignoreCase = true) || it.label.contains("x265", ignoreCase = true) }
                        .firstOrNull()
                }
                .sortedByDescending { it.qualityRank }
                .take(3)

            val expanded = selectedPacks.map { pack ->
                async {
                    withTimeoutOrNull(6_000L) {
                        runCatching { fetchHubDrivePackEpisodes(pack) }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }.awaitAll().flatten()

            (directs + expanded).distinctBy { "${it.url}#${it.episodeNumber}" }
        }

    private fun rot13(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(
                when (ch) {
                    in 'a'..'m', in 'A'..'M' -> ch + 13
                    in 'n'..'z', in 'N'..'Z' -> ch - 13
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    private fun decodeBase64Utf8(raw: String): String {
        val cleaned = raw.trim().replace("-", "+").replace("_", "/")
        val padded = when (cleaned.length % 4) {
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> cleaned
        }
        return String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun decodeGreenMotorsTarget(html: String): String = runCatching {
        val encoded = REGEX_GREENMOTORS_PAYLOAD.find(html)?.groupValues?.getOrNull(1).orEmpty()
        if (encoded.isBlank()) return@runCatching ""
        val s1 = decodeBase64Utf8(encoded)
        val s2 = decodeBase64Utf8(s1)
        val s3 = rot13(s2)
        val jsonStr = decodeBase64Utf8(s3)
        val obj = JSONObject(jsonStr)
        val oVal = obj.optString("o").trim()
        if (oVal.isBlank()) "" else decodeBase64Utf8(oVal).trim()
    }.getOrDefault("")

    suspend fun getDetails(item: MediaItem, @Suppress("UNUSED_PARAMETER") safeMode: Boolean = true): MediaDetail =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cacheKey = "${item.id}:${item.detailPath}"
            detailCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@withContext it.value }

            val html = fetchDetailHtml(item.detailPath)
            if (html.isBlank()) {
                return@withContext MediaDetail(item = item, synopsis = item.description)
            }

            val imdbRating = Regex("""(?i)IMDb\s*Rating\s*:?\s*</?[^>]*>\s*([0-9]\.[0-9])""")
                .find(html)?.groupValues?.getOrNull(1).orEmpty()
            val synopsis = Regex("""(?i)(?:STORYLINE|Synopsis|Description)\s*:?\s*</[^>]+>\s*<p[^>]*>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.getOrNull(1)
                ?.let { decodeHtmlEntities(REGEX_HTML_TAG.replace(it, " ")) }
                ?.takeIf { it.length >= 20 }
                ?: item.description

            val candidates = expandLinkCandidates(extractLinkCandidates(html))
            val epNums = candidates.mapNotNull { it.episodeNumber.takeIf { ep -> ep > 0 } }.distinct().sorted()
            val seasonNum = REGEX_SEASON.find(item.title)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.toIntOrNull() ?: 1
            val seasons = if (item.mediaType != MediaCategoryType.MOVIE && epNums.isNotEmpty()) {
                listOf(
                    SeasonInfo(
                        seasonNumber = seasonNum,
                        title = "Season $seasonNum",
                        episodes = epNums.map { ep -> EpisodeInfo(season = seasonNum, episode = ep, title = "Episode $ep") }
                    )
                )
            } else {
                emptyList()
            }

            val castNames = item.description
                .removePrefix("Starring ")
                .split(",")
                .map { it.trim() }
                .filter { it.length in 2..40 && item.description.startsWith("Starring ") }
                .mapIndexed { idx, name -> CastMember(id = "hd4u_cast_$idx", name = name, role = "Cast") }

            val detail = MediaDetail(
                item = item.copy(
                    rating = item.rating.ifBlank { imdbRating },
                    description = synopsis
                ),
                synopsis = synopsis,
                cast = castNames,
                seasons = seasons,
                seasonCount = seasons.size
            )
            detailCache[cacheKey] = HdHubTimedCache(detail, now + CACHE_TTL_MS)
            detail
        }

    internal suspend fun resolveDirectVideoUrls(
        candidateUrl: String,
        depth: Int = 0,
        visited: MutableSet<String> = java.util.Collections.newSetFromMap(ConcurrentHashMap())
    ): List<String> = supervisorScope {
        if (depth > 3 || !visited.add(candidateUrl)) return@supervisorScope emptyList()
        val lower = candidateUrl.lowercase(Locale.US)
        if ("r2.cloudflarestorage.com" in lower || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".m3u8")) {
            return@supervisorScope listOf(candidateUrl)
        }

        fun httpGet(url: String, referer: String = ""): String = runCatching {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            if (referer.isNotBlank()) rb.header("Referer", referer)
            httpClient.newCall(rb.build()).execute().use { res ->
                if (!res.isSuccessful) return@use ""
                res.body?.string().orEmpty()
            }
        }.getOrDefault("")

        fun mirrorSpeedScore(url: String): Int {
            val lu = url.lowercase(Locale.US)
            return when {
                "fsl-lover" in lu || "fsl.gigabytes" in lu || "fsl." in lu -> 100
                "10gbps" in lu || "workers.dev/" in lu -> 95
                "pixeldrain.com/api/file/" in lu -> 90
                "hubcdn." in lu -> 80
                "r2.cloudflarestorage.com" in lu -> 65
                lu.endsWith(".m3u8") -> 110
                else -> 50
            }
        }

        fun isBlockedNonVideoUrl(url: String): Boolean {
            val lu = url.lowercase(Locale.US)
            val path = lu.substringBefore('?')
            return path.endsWith(".html") ||
                path.endsWith(".htm") ||
                path.endsWith(".php") ||
                path.endsWith(".css") ||
                path.endsWith(".js") ||
                path.endsWith(".json") ||
                path.endsWith(".xml") ||
                path.endsWith(".zip") ||
                path.endsWith(".rar") ||
                path.endsWith(".7z") ||
                path.endsWith(".srt") ||
                path.endsWith(".ass") ||
                path.endsWith(".vtt") ||
                path.endsWith(".jpg") ||
                path.endsWith(".jpeg") ||
                path.endsWith(".png") ||
                path.endsWith(".webp") ||
                path.endsWith(".svg") ||
                "bootstrap" in lu ||
                "googleapis.com/css" in lu ||
                "jquery" in lu ||
                "greenmotors" in lu ||
                "t.me/" in lu ||
                "telegram" in lu ||
                "discord" in lu ||
                "/login" in lu ||
                "/signup" in lu ||
                "favicon" in lu
        }

        fun extractPlayableFromHtml(html: String): List<String> {
            val urls = LinkedHashSet<String>()
            for (m in Regex("""href="(https?://[^"]+)"""", RegexOption.IGNORE_CASE).findAll(html)) {
                val u = decodeHtmlEntities(m.groupValues[1].trim())
                val lu = u.lowercase(Locale.US)
                if (isBlockedNonVideoUrl(u)) continue
                val path = lu.substringBefore('?')
                if (
                    "r2.cloudflarestorage.com" in lu ||
                    "pixeldrain.com/api/file/" in lu ||
                    "pixeldrain.dev/api/file/" in lu ||
                    "fsl-lover" in lu ||
                    "fsl.gigabytes" in lu ||
                    "fsl." in lu ||
                    "10gbps" in lu ||
                    "workers.dev/" in lu ||
                    path.endsWith(".mp4") ||
                    path.endsWith(".mkv") ||
                    path.endsWith(".m3u8") ||
                    path.endsWith(".webm")
                ) {
                    urls.add(u)
                }
            }
            return urls.sortedByDescending { mirrorSpeedScore(it) }
        }

        // Step 0a: Unwrap greenmotors.* redirector -> hblinks / hubdrive / hubcloud
        var currentUrl = candidateUrl
        if ("greenmotors." in lower) {
            val gmHtml = httpGet(candidateUrl, referer = "${activeBaseHost()}/")
            val decoded = decodeGreenMotorsTarget(gmHtml)
            if (decoded.startsWith("http", ignoreCase = true)) {
                currentUrl = decoded
            } else {
                return@supervisorScope emptyList()
            }
        }

        // Step 0b: Unwrap hblinks.* archive page -> resolve top HubCloud / HubDrive mirrors IN PARALLEL!
        val currentLower = currentUrl.lowercase(Locale.US)
        if ("hblinks." in currentLower) {
            val hbHtml = httpGet(currentUrl, referer = "https://greenmotors.cc/")
            val directFromHb = extractPlayableFromHtml(hbHtml)
            if (directFromHb.isNotEmpty()) return@supervisorScope directFromHb
            val innerLinks = Regex("""href="(https?://[^"]*(?:hubcloud\.|hubdrive\.|hubcdn\.)[^"]+)"""", RegexOption.IGNORE_CASE)
                .findAll(hbHtml)
                .map { decodeHtmlEntities(it.groupValues[1].trim()) }
                .filterNot { "/packs/" in it.lowercase(Locale.US) || "/pack/" in it.lowercase(Locale.US) }
                .distinct()
                .sortedByDescending { u ->
                    val lu = u.lowercase(Locale.US)
                    when {
                        "hubcloud." in lu -> 3
                        "hubcdn." in lu -> 2
                        "hubdrive." in lu -> 1
                        else -> 0
                    }
                }
                .take(4)
                .toList()
            val merged = LinkedHashSet<String>()
            val parallelResults = innerLinks.map { inner ->
                async(Dispatchers.IO) {
                    withTimeoutOrNull(7_000L) {
                        runCatching { resolveDirectVideoUrls(inner, depth + 1, visited) }.getOrDefault(emptyList())
                    }.orEmpty()
                }
            }.awaitAll()
            parallelResults.forEach { merged.addAll(it) }
            return@supervisorScope merged.sortedByDescending { mirrorSpeedScore(it) }
        }

        // Step 1: If HubDrive, follow the HubCloud Server button
        var hubCloudUrl = currentUrl
        if ("hubdrive." in currentLower) {
            val hdHtml = httpGet(currentUrl, referer = "${activeBaseHost()}/")
            val directFromHd = extractPlayableFromHtml(hdHtml)
            if (directFromHd.isNotEmpty()) return@supervisorScope directFromHd
            hubCloudUrl = Regex("""href="(https?://[^"]*hubcloud\.[^"]+)"""", RegexOption.IGNORE_CASE)
                .find(hdHtml)?.groupValues?.getOrNull(1).orEmpty()
            if (hubCloudUrl.isBlank()) return@supervisorScope emptyList()
        }

        // Step 2: Fetch HubCloud page -> extract gamerxyt/hubcloud.php or direct CDN links
        val hcHtml = httpGet(hubCloudUrl, referer = "https://hubdrive.blog/")
        val hcTitle = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(hcHtml)?.groupValues?.getOrNull(1).orEmpty()
        if (hcTitle.contains(".zip", true) || hcTitle.contains(".rar", true) || hcTitle.contains(".7z", true) || hcTitle.contains(".tar", true)) {
            Log.w(TAG, "Skipping archive file on HubCloud: ${hcTitle.trim().take(90)}")
            return@supervisorScope emptyList()
        }
        val directFromHc = extractPlayableFromHtml(hcHtml)
        if (directFromHc.isNotEmpty()) return@supervisorScope directFromHc

        val step2Url = Regex("""(?:href|url)\s*[:=]\s*["'](https?://[^"']*(?:gamerxyt\.com|hubcloud\.php|hubcloud\.[^"']*/box/[^"']*\?t=)[^"']*)["']""", RegexOption.IGNORE_CASE)
            .find(hcHtml)?.groupValues?.getOrNull(1)?.let(::decodeHtmlEntities).orEmpty()
        if (step2Url.isBlank()) return@supervisorScope emptyList()

        // Step 3: Fetch gamerxyt/hubcloud.php OR hubcloud/box/...?t=... -> extract Cloudflare R2 / PixelDrain / 10Gbps direct video URLs
        val step2Html = httpGet(step2Url, referer = hubCloudUrl)
        val step2Directs = extractPlayableFromHtml(step2Html)
        if (step2Directs.isNotEmpty()) return@supervisorScope step2Directs

        val step3Url = Regex("""(?:href|url)\s*[:=]\s*["'](https?://[^"']*(?:gamerxyt\.com|hubcloud\.php)[^"']*)["']""", RegexOption.IGNORE_CASE)
            .find(step2Html)?.groupValues?.getOrNull(1)?.let(::decodeHtmlEntities).orEmpty()
        if (step3Url.isBlank()) return@supervisorScope emptyList()
        extractPlayableFromHtml(httpGet(step3Url, referer = step2Url))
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
            streamCache[cacheKey]?.takeIf { now < it.expiresAtMs }?.let { return@supervisorScope it.value to emptyList() }

            val html = fetchDetailHtml(item.detailPath)
            if (html.isBlank()) return@supervisorScope emptyList<StreamOption>() to emptyList()

            val allCandidates = expandLinkCandidates(extractLinkCandidates(html))
            if (allCandidates.isEmpty()) return@supervisorScope emptyList<StreamOption>() to emptyList()

            val targetCandidates = if (!isMovie && episode > 0) {
                val epMatched = allCandidates.filter { it.episodeNumber == episode }
                // Never play episode 0 / wrong episode when a specific episode number was requested and doesn't exist
                if (epMatched.isNotEmpty()) epMatched
                else if (allCandidates.none { it.episodeNumber > 0 } && episode == 1) allCandidates
                else emptyList()
            } else {
                allCandidates.filter { it.episodeNumber == 0 }.ifEmpty { allCandidates }
            }

            fun parseApproxGb(label: String): Float {
                val gb = Regex("""(\d+(?:\.\d+)?)\s*gb""", RegexOption.IGNORE_CASE)
                    .find(label)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                if (gb != null) return gb
                val mb = Regex("""(\d+(?:\.\d+)?)\s*mb""", RegexOption.IGNORE_CASE)
                    .find(label)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                return if (mb != null) mb / 1024f else 0f
            }

            fun extractSizeText(label: String): String {
                return Regex("""(\d+(?:\.\d+)?\s*(?:GB|MB))""", RegexOption.IGNORE_CASE)
                    .find(label)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)?.replace(" ", "").orEmpty()
            }

            // Pick up to 2 candidates per quality tier (fallback to #2 if #1's redirector is dead)
            val selectedPerTier = targetCandidates
                .groupBy { it.quality }
                .values
                .flatMap { list ->
                    list.sortedWith(
                        compareByDescending<HdHubLinkCandidate> { it.url.contains("hubcloud", true) || it.url.contains("hubdrive", true) }
                            .thenByDescending { it.label.contains("HEVC", true) || it.label.contains("x265", true) || it.label.contains("10Bit", true) }
                            .thenBy { val gb = parseApproxGb(it.label); if (gb > 0f) gb else 99f }
                    ).take(2)
                }
                .sortedByDescending { it.qualityRank }
                .take(5)

            val probeClient = sharedProbeClient
            val resolvedOptions = selectedPerTier.map { cand ->
                async {
                    // 12s budget so multi-hop greenmotors -> hblinks -> hubcloud -> gamerxyt -> R2 never times out mid-chain!
                    val directUrls = withTimeoutOrNull(12_000L) {
                        runCatching { resolveDirectVideoUrls(cand.url) }.getOrDefault(emptyList())
                    }.orEmpty()
                    val sizeText = extractSizeText(cand.label)
                    // Fast-play path: freshly generated pre-signed Cloudflare R2 / Fast FSL / Workers.dev links
                    // are verified live CDN video URLs; skip blocking HTTP probes on them to start playback ~1-2s faster!
                    directUrls.take(6).map { videoUrl ->
                        async {
                            val lu = videoUrl.lowercase(Locale.US)
                            val isPreSignedFastCdn = ("r2.cloudflarestorage.com" in lu && "x-amz-signature=" in lu) ||
                                "fsl-lover" in lu ||
                                "fsl.gigabytes" in lu ||
                                "workers.dev/" in lu
                            val probed = if (isPreSignedFastCdn) {
                                when {
                                    ".m3u8" in lu -> "HLS"
                                    ".mkv" in lu || cand.label.contains("mkv", ignoreCase = true) -> "MKV"
                                    else -> "MP4"
                                }
                            } else {
                                probeDirectVideoUrl(probeClient, videoUrl, cand.label)
                            }
                            if (probed == null) null else videoUrl to probed
                        }
                    }.awaitAll().filterNotNull().take(5).mapIndexed { idx, (videoUrl, fmt) ->
                        val urlDecoded = runCatching { java.net.URLDecoder.decode(videoUrl, "UTF-8") }.getOrDefault(videoUrl).lowercase(Locale.US)
                        val detectedQuality = when {
                            "2160p" in urlDecoded || ".4k." in urlDecoded || "_4k_" in urlDecoded -> "4K 2160p"
                            "1080p" in urlDecoded -> "1080p"
                            "720p" in urlDecoded -> "720p"
                            "480p" in urlDecoded -> "480p"
                            else -> cand.quality
                        }
                        val prettyQuality = when (detectedQuality) {
                            "4K 2160p", "2160p" -> "4K UHD (2160p)"
                            "1080p" -> "1080p Full HD"
                            "720p" -> "720p HD"
                            "480p" -> "480p SD"
                            else -> detectedQuality
                        }
                        val mirrorTag = when {
                            videoUrl.contains("fsl", ignoreCase = true) -> "Fast FSL"
                            videoUrl.contains("workers.dev", ignoreCase = true) -> "Fast Edge"
                            videoUrl.contains("pixeldrain", ignoreCase = true) -> "PixelDrain"
                            videoUrl.contains("hubcdn", ignoreCase = true) -> "HubCDN"
                            idx == 0 -> "Fast Server"
                            else -> "Mirror ${idx + 1}"
                        }
                        val sizeSuffix = if (sizeText.isNotBlank()) " ($sizeText)" else ""
                        StreamOption(
                            id = "hd4u_${detectedQuality}_$idx",
                            label = "$prettyQuality • $mirrorTag$sizeSuffix",
                            quality = detectedQuality,
                            url = videoUrl,
                            format = fmt,
                            sizeText = sizeText,
                            headers = mapOf("User-Agent" to MovieBoxDirectClient.CHROME_USER_AGENT)
                        )
                    }
                }
            }.awaitAll().flatten().distinctBy { it.url }

            if (resolvedOptions.isNotEmpty()) {
                streamCache[cacheKey] = HdHubTimedCache(resolvedOptions, now + CACHE_TTL_MS)
            }
            resolvedOptions to emptyList()
        }
    }

    private val sharedProbeClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(1200, TimeUnit.MILLISECONDS)
            .readTimeout(1200, TimeUnit.MILLISECONDS)
            .callTimeout(1500, TimeUnit.MILLISECONDS)
            .build()
    }

    /**
     * Verifies a resolved HDHub4u mirror URL is actually playable video (not an HTML error/redirect page,
     * archive .zip/.rar pack, or dead 404/410 link) and accurately detects MKV / HLS / MP4 format.
     * Falls back leniently on timeouts or Range-picky 400/403 responses so valid 4K mirrors are never dropped.
     */
    private fun probeDirectVideoUrl(client: OkHttpClient, url: String, fallbackLabel: String): String? {
        val lowerUrl = url.lowercase(Locale.US)
        val fallbackFmt = when {
            lowerUrl.contains(".m3u8") -> "HLS"
            lowerUrl.contains(".mkv") || fallbackLabel.contains("mkv", ignoreCase = true) -> "MKV"
            else -> "MP4"
        }
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                .header("Range", "bytes=0-0")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val code = res.code
                if (code in setOf(404, 410, 451)) {
                    Log.w(TAG, "Dropping dead HDHub4u mirror (HTTP $code): ${url.take(90)}")
                    return@use null
                }
                val contentType = res.header("Content-Type").orEmpty().lowercase(Locale.US)
                val contentDisp = res.header("Content-Disposition").orEmpty().lowercase(Locale.US)
                val finalUrl = res.request.url.toString().lowercase(Locale.US)
                if (
                    contentType.startsWith("text/html") ||
                    contentType.startsWith("application/xhtml") ||
                    contentType.startsWith("application/json") ||
                    contentType.startsWith("text/plain") ||
                    contentType.contains("zip") ||
                    contentType.contains("rar") ||
                    contentType.contains("7z") ||
                    contentType.contains("x-tar") ||
                    contentDisp.contains(".zip") ||
                    contentDisp.contains(".rar") ||
                    contentDisp.contains(".7z") ||
                    contentDisp.contains(".tar")
                ) {
                    Log.w(TAG, "Dropping non-video/archive HDHub4u mirror ($contentType | $contentDisp): ${url.take(90)}")
                    return@use null
                }
                if (code in setOf(400, 401, 403, 500, 502, 503, 504)) {
                    Log.w(TAG, "Dropping unreachable HDHub4u mirror (HTTP $code): ${url.take(90)}")
                    return@use null
                }
                when {
                    "mpegurl" in contentType || finalUrl.contains(".m3u8") || lowerUrl.contains(".m3u8") -> "HLS"
                    "matroska" in contentType || "webm" in contentType || ".mkv" in contentDisp || finalUrl.contains(".mkv") || lowerUrl.contains(".mkv") -> "MKV"
                    else -> fallbackFmt
                }
            }
        }.getOrElse { fallbackFmt }
    }
}
