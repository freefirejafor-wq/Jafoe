package com.cinenova.admin.data.model

import org.json.JSONArray
import org.json.JSONObject

data class PinnedMediaItem(
    val id: String,
    val title: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val mediaType: String = "MOVIE",
    val source: String = "moviebox",
    val year: String = "",
    val rating: String = "",
    val languageBadge: String = "",
    val qualityBadge: String = "",
    val country: String = "",
    val detailPath: String = "",
    val description: String = "",
    val genres: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        if (posterUrl.isNotBlank()) put("posterUrl", posterUrl)
        if (backdropUrl.isNotBlank()) put("backdropUrl", backdropUrl)
        put("mediaType", mediaType)
        put("source", source)
        if (year.isNotBlank()) put("year", year)
        if (rating.isNotBlank()) put("rating", rating)
        if (languageBadge.isNotBlank()) put("languageBadge", languageBadge)
        if (qualityBadge.isNotBlank()) put("qualityBadge", qualityBadge)
        if (country.isNotBlank()) put("country", country)
        if (detailPath.isNotBlank()) put("detailPath", detailPath)
        if (description.isNotBlank()) put("description", description)
        if (genres.isNotEmpty()) put("genres", JSONArray(genres))
    }

    companion object {
        fun fromJson(o: JSONObject, index: Int): PinnedMediaItem? {
            val title = o.optString("title", "").trim()
            if (title.isBlank()) return null
            val id = o.optString("id", "").trim()
                .ifBlank { "pin_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(24)}_$index" }
            val genresArr = o.optJSONArray("genres")
            val genres = buildList {
                if (genresArr != null) {
                    for (i in 0 until genresArr.length()) {
                        genresArr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            return PinnedMediaItem(
                id = id,
                title = title,
                posterUrl = o.optString("posterUrl", "").trim(),
                backdropUrl = o.optString("backdropUrl", "").trim(),
                mediaType = o.optString("mediaType", "MOVIE").trim().ifBlank { "MOVIE" },
                source = o.optString("source", "moviebox").trim().ifBlank { "moviebox" },
                year = o.optString("year", "").trim(),
                rating = o.optString("rating", "").trim(),
                languageBadge = o.optString("languageBadge", "").trim(),
                qualityBadge = o.optString("qualityBadge", "").trim(),
                country = o.optString("country", "").trim(),
                detailPath = o.optString("detailPath", "").trim(),
                description = o.optString("description", "").trim(),
                genres = genres
            )
        }
    }
}

data class InstantPushPayload(
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val imageUrl: String = "",
    val actionLabel: String = "Watch Now",
    val actionUrl: String = "",
    val contentId: String = "",
    val mediaType: String = "MOVIE",
    val source: String = "moviebox",
    val year: String = "",
    val rating: String = "",
    val detailPath: String = "",
    val sentAtMs: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("body", body)
        if (imageUrl.isNotBlank()) put("imageUrl", imageUrl)
        put("actionLabel", actionLabel.ifBlank { "Watch Now" })
        if (actionUrl.isNotBlank()) put("actionUrl", actionUrl)
        if (contentId.isNotBlank()) put("contentId", contentId)
        if (mediaType.isNotBlank()) put("mediaType", mediaType)
        if (source.isNotBlank()) put("source", source)
        if (year.isNotBlank()) put("year", year)
        if (rating.isNotBlank()) put("rating", rating)
        if (detailPath.isNotBlank()) put("detailPath", detailPath)
        put("sentAtMs", sentAtMs)
    }

    companion object {
        fun fromJson(o: JSONObject?): InstantPushPayload? {
            if (o == null) return null
            val title = o.optString("title", "").trim()
            if (title.isBlank()) return null
            return InstantPushPayload(
                id = o.optString("id", "").trim(),
                title = title,
                body = o.optString("body", "").trim(),
                imageUrl = o.optString("imageUrl", "").trim(),
                actionLabel = o.optString("actionLabel", "Watch Now").trim().ifBlank { "Watch Now" },
                actionUrl = o.optString("actionUrl", "").trim(),
                contentId = o.optString("contentId", "").trim(),
                mediaType = o.optString("mediaType", "MOVIE").trim(),
                source = o.optString("source", "moviebox").trim(),
                year = o.optString("year", "").trim(),
                rating = o.optString("rating", "").trim(),
                detailPath = o.optString("detailPath", "").trim(),
                sentAtMs = o.optLong("sentAtMs", 0L)
            )
        }
    }
}

data class AdminConfig(
    val appName: String = "CineNova",
    val latestVersionCode: Int = 1,
    val latestVersionName: String = "1.0",
    val mobileLatestVersionCode: Int = 0,
    val mobileLatestVersionName: String = "",
    val mobileUpdateUrl: String = "",
    val tvLatestVersionCode: Int = 0,
    val tvLatestVersionName: String = "",
    val tvUpdateUrl: String = "",
    val forceUpdate: Boolean = false,
    val requireAdminUpdateApproval: Boolean = false,
    val updateTitle: String = "New CineNova Update Available",
    val updateMessage: String = "Faster streaming, offline video downloads, and smoother playback.",
    val updateUrl: String = "https://github.com/adriyanmimu-tech/CineNova-Releases/releases/latest",
    val maintenanceMode: Boolean = false,
    val maintenanceTitle: String = "Server Upgrade in Progress",
    val maintenanceMessage: String = "CineNova is getting faster servers right now. Please try again shortly.",
    val noticeEnabled: Boolean = false,
    val noticeTitle: String = "CineNova Update",
    val noticeMessage: String = "",
    val noticeActionLabel: String = "",
    val noticeActionUrl: String = "",
    val defaultSource: String = "",
    val supportUrl: String = "https://t.me/cinenovaofficiall",
    val supportLabel: String = "Join Telegram Channel",
    val autoPushEnabled: Boolean = true,
    val autoPushDailyCap: Int = 5,
    val autoPushIntervalMinutes: Int = 180,
    val autoPushFirstDelayMinutes: Int = 10,
    val adultTabEnabled: Boolean = true,
    val adultTabRequirePin: Boolean = false,
    val featuredShelfTitle: String = "Featured Picks",
    val pinnedHero: List<PinnedMediaItem> = emptyList(),
    val pinnedShelf: List<PinnedMediaItem> = emptyList(),
    val homeLayoutOrder: List<String> = DEFAULT_HOME_ORDER,
    val hiddenHomeSections: Set<String> = emptySet(),
    val categoryTabOrder: List<String> = DEFAULT_CATEGORY_TABS,
    val hiddenCategoryTabs: Set<String> = emptySet(),
    val instantPush: InstantPushPayload? = null,
    val extraFields: Map<String, Any?> = emptyMap()
) {
    fun toMergedJsonObject(base: JSONObject): JSONObject {
        val out = JSONObject(base.toString())
        out.put("appName", appName)
        out.put("latestVersionCode", latestVersionCode.coerceAtLeast(1))
        out.put("latestVersionName", latestVersionName.ifBlank { "1.0" })
        if (mobileLatestVersionCode > 0) out.put("mobileLatestVersionCode", mobileLatestVersionCode)
        if (mobileLatestVersionName.isNotBlank()) out.put("mobileLatestVersionName", mobileLatestVersionName)
        if (mobileUpdateUrl.isNotBlank()) out.put("mobileUpdateUrl", mobileUpdateUrl)
        if (tvLatestVersionCode > 0) out.put("tvLatestVersionCode", tvLatestVersionCode)
        if (tvLatestVersionName.isNotBlank()) out.put("tvLatestVersionName", tvLatestVersionName)
        if (tvUpdateUrl.isNotBlank()) out.put("tvUpdateUrl", tvUpdateUrl)
        out.put("forceUpdate", forceUpdate)
        out.put("requireAdminUpdateApproval", requireAdminUpdateApproval)
        out.put("updateTitle", updateTitle)
        out.put("updateMessage", updateMessage)
        out.put("updateUrl", updateUrl)
        out.put("maintenanceMode", maintenanceMode)
        out.put("maintenanceTitle", maintenanceTitle)
        out.put("maintenanceMessage", maintenanceMessage)
        out.put("noticeEnabled", noticeEnabled)
        out.put("noticeTitle", noticeTitle)
        out.put("noticeMessage", noticeMessage)
        out.put("noticeActionLabel", noticeActionLabel)
        out.put("noticeActionUrl", noticeActionUrl)
        out.put("defaultSource", defaultSource)
        out.put("supportUrl", supportUrl)
        out.put("supportLabel", supportLabel)
        out.put("autoPushEnabled", autoPushEnabled)
        out.put("autoPushDailyCap", autoPushDailyCap.coerceIn(0, 50))
        out.put("autoPushIntervalMinutes", autoPushIntervalMinutes.coerceIn(15, 1440))
        out.put("autoPushFirstDelayMinutes", autoPushFirstDelayMinutes.coerceIn(1, 120))
        out.put("adultTabEnabled", adultTabEnabled)
        out.put("adultTabRequirePin", adultTabRequirePin)
        out.put("featuredShelfTitle", featuredShelfTitle.ifBlank { "Featured Picks" })
        out.put("pinnedHero", JSONArray().apply { pinnedHero.forEach { put(it.toJson()) } })
        out.put("pinnedShelf", JSONArray().apply { pinnedShelf.forEach { put(it.toJson()) } })
        out.put("homeLayoutOrder", JSONArray(homeLayoutOrder))
        out.put("hiddenHomeSections", JSONArray(hiddenHomeSections.toList()))
        out.put("categoryTabOrder", JSONArray(categoryTabOrder))
        out.put("hiddenCategoryTabs", JSONArray(hiddenCategoryTabs.toList()))
        if (instantPush != null) {
            out.put("instantPush", instantPush.toJson())
        }
        return out
    }

    companion object {
        val DEFAULT_HOME_ORDER = listOf(
            "featured",
            "continue_watching",
            "sports",
            "new2026",
            "genres",
            "trending_movies",
            "recommended",
            "top_rated",
            "trending_series",
            "spotlight",
            "anime",
            "sponsor",
            "curated",
            "upcoming",
            "popular"
        )

        val DEFAULT_CATEGORY_TABS = listOf(
            "trending",
            "movies",
            "series",
            "anime",
            "dramas",
            "adult",
            "natok",
            "bangla",
            "sports",
            "upcoming"
        )

        val HOME_SECTION_LABELS: Map<String, String> = mapOf(
            "featured" to "Admin Featured Picks (Pinned Row)",
            "continue_watching" to "Continue Watching Row",
            "sports" to "Live Sports Shelf",
            "new2026" to "New Releases 2026",
            "genres" to "Browse Moods & Genres",
            "trending_movies" to "Top 10 Trending Movies",
            "recommended" to "Recommended For You",
            "top_rated" to "Top Rated Masterpieces (7.2+)",
            "trending_series" to "Trending Series & K-Drama",
            "spotlight" to "Editor's Spotlight Card",
            "anime" to "Top Anime Hits",
            "sponsor" to "Sponsor / Promo Card",
            "curated" to "Country & Genre Shelves",
            "upcoming" to "Coming Soon Trailers",
            "popular" to "Most Popular Grid"
        )

        val CATEGORY_TAB_LABELS: Map<String, String> = mapOf(
            "trending" to "Trending (All)",
            "movies" to "Movies",
            "series" to "Series",
            "anime" to "Anime",
            "dramas" to "Dramas & K-Drama",
            "adult" to "18+ Adult Category",
            "natok" to "Bangla Natok",
            "bangla" to "Bangla Movies",
            "sports" to "Live Sports",
            "upcoming" to "Upcoming Releases"
        )

        fun fromJson(obj: JSONObject): AdminConfig {
            fun strList(key: String): List<String> {
                val arr = obj.optJSONArray(key) ?: return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        arr.optString(i, "").trim().lowercase().takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }

            fun pinList(key: String): List<PinnedMediaItem> {
                val arr = obj.optJSONArray(key) ?: return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        PinnedMediaItem.fromJson(item, i)?.let(::add)
                    }
                }
            }

            val parsedOrder = strList("homeLayoutOrder")
            val mergedOrder = if (parsedOrder.isEmpty()) {
                DEFAULT_HOME_ORDER
            } else {
                (parsedOrder + DEFAULT_HOME_ORDER).distinct()
            }

            val parsedTabs = strList("categoryTabOrder")
            val mergedTabs = if (parsedTabs.isEmpty()) {
                DEFAULT_CATEGORY_TABS
            } else {
                (parsedTabs + DEFAULT_CATEGORY_TABS).distinct()
            }

            return AdminConfig(
                appName = obj.optString("appName", "CineNova").trim().ifBlank { "CineNova" },
                latestVersionCode = obj.optInt("latestVersionCode", 1).coerceAtLeast(1),
                latestVersionName = obj.optString("latestVersionName", "1.0").trim().ifBlank { "1.0" },
                mobileLatestVersionCode = obj.optInt("mobileLatestVersionCode", 0).coerceAtLeast(0),
                mobileLatestVersionName = obj.optString("mobileLatestVersionName", "").trim(),
                mobileUpdateUrl = obj.optString("mobileUpdateUrl", "").trim(),
                tvLatestVersionCode = obj.optInt("tvLatestVersionCode", 0).coerceAtLeast(0),
                tvLatestVersionName = obj.optString("tvLatestVersionName", "").trim(),
                tvUpdateUrl = obj.optString("tvUpdateUrl", "").trim(),
                forceUpdate = obj.optBoolean("forceUpdate", false),
                requireAdminUpdateApproval = obj.optBoolean("requireAdminUpdateApproval", false),
                updateTitle = obj.optString("updateTitle", "New CineNova Update Available").trim(),
                updateMessage = obj.optString("updateMessage", "").trim(),
                updateUrl = obj.optString("updateUrl", "").trim(),
                maintenanceMode = obj.optBoolean("maintenanceMode", false),
                maintenanceTitle = obj.optString("maintenanceTitle", "Server Upgrade in Progress").trim(),
                maintenanceMessage = obj.optString("maintenanceMessage", "").trim(),
                noticeEnabled = obj.optBoolean("noticeEnabled", false),
                noticeTitle = obj.optString("noticeTitle", "CineNova Update").trim(),
                noticeMessage = obj.optString("noticeMessage", "").trim(),
                noticeActionLabel = obj.optString("noticeActionLabel", "").trim(),
                noticeActionUrl = obj.optString("noticeActionUrl", "").trim(),
                defaultSource = obj.optString("defaultSource", "").trim().lowercase(),
                supportUrl = obj.optString("supportUrl", "https://t.me/cinenovaofficiall").trim(),
                supportLabel = obj.optString("supportLabel", "Join Telegram Channel").trim(),
                autoPushEnabled = obj.optBoolean("autoPushEnabled", true),
                autoPushDailyCap = obj.optInt("autoPushDailyCap", 5).coerceIn(0, 50),
                autoPushIntervalMinutes = obj.optInt("autoPushIntervalMinutes", 180).coerceIn(15, 1440),
                autoPushFirstDelayMinutes = obj.optInt("autoPushFirstDelayMinutes", 10).coerceIn(1, 120),
                adultTabEnabled = obj.optBoolean("adultTabEnabled", true),
                adultTabRequirePin = obj.optBoolean("adultTabRequirePin", false),
                featuredShelfTitle = obj.optString("featuredShelfTitle", "Featured Picks").trim()
                    .ifBlank { "Featured Picks" },
                pinnedHero = pinList("pinnedHero"),
                pinnedShelf = pinList("pinnedShelf"),
                homeLayoutOrder = mergedOrder,
                hiddenHomeSections = strList("hiddenHomeSections").toSet(),
                categoryTabOrder = mergedTabs,
                hiddenCategoryTabs = strList("hiddenCategoryTabs").toSet(),
                instantPush = InstantPushPayload.fromJson(obj.optJSONObject("instantPush"))
            )
        }
    }
}

data class GitHubReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val downloadCount: Int
) {
    val isMobileApk: Boolean get() = name.contains("-Mobile", true) || name.equals("CineNova-release.apk", true)
    val isTvApk: Boolean get() = name.contains("-TV", true)
    val isApk: Boolean get() = name.endsWith(".apk", true)
}

data class GitHubReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String,
    val isPrerelease: Boolean,
    val publishedAt: String,
    val assets: List<GitHubReleaseAsset>
) {
    val totalDownloads: Int get() = assets.sumOf { it.downloadCount }
    val mobileDownloads: Int get() = assets.filter { it.isMobileApk }.sumOf { it.downloadCount }
    val tvDownloads: Int get() = assets.filter { it.isTvApk }.sumOf { it.downloadCount }

    val derivedVersionCode: Int?
        get() {
            val explicit = Regex("""versionCode\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (explicit != null) return explicit
            val mobile = Regex("""mobileVersionCode\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (mobile != null) return mobile
            return Regex("""v?\d+\.(\d+)""").find(tagName)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { it + 10 }
        }

    val cleanVersionName: String
        get() = tagName.removePrefix("v").removePrefix("V").ifBlank { name }

    val mobileApkAsset: GitHubReleaseAsset?
        get() = assets.firstOrNull { it.name.contains("-Mobile", true) && it.isApk }
            ?: assets.firstOrNull { it.name.equals("CineNova-release.apk", true) }

    val tvApkAsset: GitHubReleaseAsset?
        get() = assets.firstOrNull { it.isTvApk && it.isApk }
}

data class GitHubCommitInfo(
    val sha: String,
    val message: String,
    val date: String
)

data class CountryStat(
    val code: String,
    val name: String,
    val users: Int
)

sealed interface FirebaseMetricsState {
    data object NotConfigured : FirebaseMetricsState
    data object Loading : FirebaseMetricsState
    data class Error(val message: String) : FirebaseMetricsState
    data class Connected(
        val onlineNow: Int,
        val activeToday: Int,
        val totalInstalls: Int,
        val totalDownloadsStarted: Int,
        val totalStreamPlays: Int,
        val updatedAt: String,
        val countries: List<CountryStat>
    ) : FirebaseMetricsState
}

data class ServerHealthEntry(
    val label: String,
    val url: String,
    val ok: Boolean,
    val latencyMs: Long,
    val statusCode: Int,
    val error: String = ""
)

enum class PosterFeedCategory(val label: String, val searchSeed: String, val subjectType: Int) {
    TRENDING("Trending", "2026", 0),
    MOVIES("Movies", "action", 1),
    SERIES("Series", "season", 2),
    ANIME("Anime", "anime", 2),
    KDRAMA("K-Drama", "korean drama", 2),
    BANGLA("Bangla", "bangla", 0),
    ADULT("18+", "vivamax", 1)
}
