package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.local.AdultPinLock
import com.example.data.local.UpcomingReminder
import com.example.data.local.UserPreferences
import com.example.data.local.WatchHistoryItem
import com.example.data.local.WatchlistItem
import com.example.data.local.sanitizeLocalDocId
import com.example.data.model.AdultContentFilter
import com.example.data.model.CategoryPurityFilter
import com.example.data.model.ContentSource
import com.example.data.model.HomeFeed
import com.example.data.model.HomeSection
import com.example.data.model.MainstreamRegionFilter
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.example.data.model.SportsMatch
import com.example.data.model.canonicalDedupeKey
import com.example.data.model.canonicalBannerGroupKey
import com.example.data.model.deduplicateByCanonicalTitle
import com.example.data.model.hasExplicitReleaseDate
import com.example.data.model.isReleasedWithinDays
import com.example.data.model.isUnreleasedOrUpcoming
import com.example.data.model.releaseDateSortKey
import com.example.data.remote.RemoteAppConfig
import com.example.ui.components.AdultPinUnlockDialog
import com.example.ui.components.ApiErrorOrKeyCard
import com.example.ui.components.CategoryBannerChip
import com.example.ui.components.CineNovaBrandMark
import com.example.ui.components.CinedorPosterImage
import com.example.ui.components.EditorialSpotlightCard
import com.example.ui.components.EmptyLibraryCard
import com.example.ui.components.HeroBannerCarousel
import com.example.ui.components.HeroLoadingSkeleton
import com.example.ui.components.OttPlatformsShelf
import com.example.ui.components.PosterCard
import com.example.ui.components.ProvideCinemaShimmer
import com.example.ui.components.RemoteNoticeBanner
import com.example.ui.components.RemoteSponsorPromoCard
import com.example.ui.components.SectionHeaderRow
import com.example.ui.components.ShimmerPosterRow
import com.example.ui.components.SportsMatchCard
import com.example.ui.components.TelegramWelcomePopup
import com.example.ui.components.UpcomingReleaseCard
import com.example.ui.components.cinemaClickable
import com.example.ui.components.formatPlayerTime
import com.example.ui.components.isAndroidTvDevice
import com.example.ui.components.isBudgetRamHardware
import com.example.ui.components.isLowRamHardware
import com.example.ui.components.openExternalHttpsUrl
import com.example.ui.components.rememberPosterGridColumns
import com.example.ui.components.tvFocusHighlight
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaTintedSurface
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassPillSurface
import com.example.ui.theme.GlassSoftRim
import com.example.ui.theme.MidnightCanvasDeep
import com.example.ui.theme.MidnightGlowCrimson
import com.example.ui.theme.MidnightGlowTop
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SoraFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.HomeUiState
import com.example.ui.viewmodel.UiState
import kotlinx.coroutines.delay

private val BaseHomeTopTabs = listOf(
    "All" to R.string.home_tab_all,
    "Movies" to R.string.home_tab_movies,
    "Series" to R.string.home_tab_series,
    "Anime" to R.string.home_tab_anime,
    "Dramas" to R.string.home_tab_dramas,
    "Natok" to R.string.home_tab_natok,
    "Music" to R.string.home_tab_music,
    "Upcoming" to R.string.home_tab_upcoming
)

private fun buildVisibleHomeTopTabs(
    safeMode: Boolean,
    remoteConfig: RemoteAppConfig? = null
): List<Pair<String, Int>> {
    val adultAllowed = !safeMode && (remoteConfig?.adultTabEnabled ?: true)
    val hidden = remoteConfig?.hiddenCategoryTabs.orEmpty()
    val allTabs = buildList {
        add("All" to R.string.home_tab_all)
        add("Bangla" to R.string.home_tab_bangla)
        add("Movies" to R.string.home_tab_movies)
        add("Series" to R.string.home_tab_series)
        add("Anime" to R.string.home_tab_anime)
        add("Dramas" to R.string.home_tab_dramas)
        add("Natok" to R.string.home_tab_natok)
        add("Music" to R.string.home_tab_music)
        if (adultAllowed) {
            add("18+" to R.string.home_tab_adult)
        }
        add("Upcoming" to R.string.home_tab_upcoming)
    }

    fun adminKeyFor(tabKey: String): String = when (tabKey) {
        "All" -> "trending"
        "18+" -> "adult"
        else -> tabKey.lowercase()
    }

    val filtered = allTabs.filter { (key, _) ->
        val adminKey = adminKeyFor(key)
        adminKey == "trending" || adminKey !in hidden
    }
    val configuredOrder = remoteConfig?.categoryTabOrder.orEmpty()
    if (configuredOrder.isEmpty()) return filtered

    val rank = configuredOrder.withIndex().associate { (idx, key) -> key to idx }
    return filtered.sortedBy { (tabKey, _) ->
        val adminKey = adminKeyFor(tabKey)
        rank[adminKey] ?: (configuredOrder.size + allTabs.indexOfFirst { it.first == tabKey })
    }
}

private val MovieSubTabs = listOf("Cinema", "TOP Movies", "New Bengali", "Bollywood", "Hollywood", "South Indian", "New Release")
private val SeriesSubTabs = listOf("Top Series", "Anime", "Asian Drama", "Indian Drama", "Western TV", "New Release", "New Bengali", "Pakistan TV", "Reality-TV", "Turkish Drama")

private val HALL_PRINT_TITLE_REGEX = Regex(
    """(?i)(\[\s*(?:cam|hdcam|camrip|hdtc|hdts|ts|tc|predvd|dvdscr|hall\s*print|theatre)\s*]|\(\s*(?:cam|hdcam|hdtc|hdts|ts|tc|predvd)\s*\)|\b(?:hdcam|hd-cam|camrip|cam-rip|hdtc|hd-tc|hdts|hd-ts|telesync|telecine|predvd|pre-dvd|dvdscr|hall\s*print|theatre\s*print|theater\s*print|cam\s*print)\b)"""
)
private val HALL_PRINT_BADGE_REGEX = Regex(
    """(?i)\b(?:cam|hdcam|camrip|hdtc|hdts|ts|tc|predvd|dvdscr|hall|telesync|telecine)\b"""
)

internal fun MediaItem.isHallPrintRelease(): Boolean {
    if (HALL_PRINT_TITLE_REGEX.containsMatchIn(title)) return true
    if (qualityBadge.isNotBlank() && HALL_PRINT_BADGE_REGEX.containsMatchIn(qualityBadge)) return true
    return false
}

internal fun MediaItem.isKoreanMedia(): Boolean {
    if (country.contains("korea", ignoreCase = true)) return true
    val lang = languageBadge.trim()
    if (lang.contains("korean", ignoreCase = true) || lang.equals("ko", ignoreCase = true) || lang.equals("kr", ignoreCase = true)) return true
    if (genres.any { it.contains("korean", ignoreCase = true) || it.contains("k-drama", ignoreCase = true) || it.contains("kdrama", ignoreCase = true) }) return true
    if (title.contains("korean", ignoreCase = true) || title.contains("k-drama", ignoreCase = true) || title.contains("kdrama", ignoreCase = true)) return true
    return false
}

private data class MobileDerivedCacheKey(
    val feed: HomeFeed?,
    val curated: List<HomeSection>,
    val updates: List<MediaItem>,
    val pinned: List<MediaItem>,
    val movieSubTab: String,
    val subTabMovies: List<MediaItem>,
    val seriesSubTab: String,
    val subTabSeries: List<MediaItem>,
    val history: List<WatchHistoryItem>,
    val watchlist: List<WatchlistItem>,
    val gridColumns: Int
) {
    fun matches(other: MobileDerivedCacheKey?): Boolean =
        other != null &&
            feed === other.feed &&
            curated === other.curated &&
            updates === other.updates &&
            pinned == other.pinned &&
            movieSubTab == other.movieSubTab &&
            subTabMovies === other.subTabMovies &&
            seriesSubTab == other.seriesSubTab &&
            subTabSeries === other.subTabSeries &&
            history === other.history &&
            watchlist === other.watchlist &&
            gridColumns == other.gridColumns
}

private data class MobileFilteredCacheKey(
    val items: List<MediaItem>,
    val tab: String,
    val isTvDevice: Boolean
) {
    fun matches(other: MobileFilteredCacheKey?): Boolean =
        other != null && items === other.items && tab == other.tab && isTvDevice == other.isTvDevice
}

private data class MobileDiscoverCacheKey(
    val items: List<MediaItem>
) {
    fun matches(other: MobileDiscoverCacheKey?): Boolean =
        other != null && items === other.items
}

private data class HomeScrollAnchor(
    val scrolling: Boolean,
    val index: Int,
    val offset: Int
)

private object MobileHomeUiMemoryCache {
    @Volatile var derivedKey: MobileDerivedCacheKey? = null
    @Volatile var derivedValue: MobileHomeDerived? = null
    @Volatile var filteredKey: MobileFilteredCacheKey? = null
    @Volatile var filteredValue: List<MediaItem> = emptyList()
    @Volatile var discoverKey: MobileDiscoverCacheKey? = null
    @Volatile var discoverValue: List<MediaItem> = emptyList()
    @Volatile var ambientBackdropUrl: String = ""
}

@Immutable
private data class MobileHomeDerived(
    val isReady: Boolean = false,
    val heroPool: List<MediaItem> = emptyList(),
    val newReleases2026: List<MediaItem> = emptyList(),
    val kMoviesAndSeries: List<MediaItem> = emptyList(),
    val ultraHd4kItems: List<MediaItem> = emptyList(),
    val hallReleasedItems: List<MediaItem> = emptyList(),
    val movieBoxHomeSections: List<HomeSection> = emptyList(),
    val extraServerSections: List<HomeSection> = emptyList(),
    val heroBanners: List<MediaItem> = emptyList(),
    val genrePreviewsMap: Map<String, String?> = emptyMap(),
    val trendingMovies: List<MediaItem> = emptyList(),
    val trendingSeries: List<MediaItem> = emptyList(),
    val animeShowcaseItems: List<MediaItem> = emptyList(),
    val topRatedMasterpieces: List<MediaItem> = emptyList(),
    val editorialSpotlightItem: MediaItem? = null,
    val recommendedForYou: List<MediaItem> = emptyList(),
    val unseenPopularPool: List<MediaItem> = emptyList(),
    val popularShelfItems: List<MediaItem> = emptyList(),
    val combinedHomeSections: List<HomeSection> = emptyList(),
    val displayMbSections: List<HomeSection> = emptyList(),
    val cleanUpcomingItems: List<MediaItem> = emptyList(),
    val upcomingGridRows: List<List<MediaItem>> = emptyList()
) {
    companion object {
        val Empty = MobileHomeDerived()
    }
}

private fun computeMobileHomeDerived(
    key: MobileDerivedCacheKey,
    gridColumns: Int
): MobileHomeDerived {
    val successFeed = key.feed
    val curatedShelves = key.curated
    val updates24h = key.updates
    val pinnedHeroItems = key.pinned
    if (successFeed == null && curatedShelves.isEmpty() && updates24h.isEmpty()) {
        return MobileHomeDerived(isReady = false)
    }
    fun <T> safeSection(name: String, fallback: T, block: () -> T): T = try {
        block()
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        android.util.Log.e("HomeScreen", "Failed computing mobile Home section '$name': ${t.javaClass.simpleName}: ${t.message}", t)
        fallback
    }

    val heroPool = safeSection("heroPool", emptyList()) {
        if (successFeed == null) {
            emptyList()
        } else {
            val trending = successFeed.trendingItems
            val sections = successFeed.sections
                .filterNot { it.isUpcoming }
                .flatMap { it.items }
            (trending + sections)
                .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) }
                .deduplicateByCanonicalTitle()
        }
    }

    val newReleases2026 = safeSection("newReleases2026", emptyList()) {
        val todayIso = com.example.data.model.currentDeviceDateIso()
        val upcomingKeys = successFeed?.upcomingItems.orEmpty()
            .flatMap { listOf(it.id, it.title.lowercase().trim(), it.canonicalDedupeKey()) }
            .toSet()

        fun MediaItem.isCleanPlayableRelease(): Boolean =
            (posterUrl.isNotBlank() || backdropUrl.isNotBlank()) &&
                !isHallPrintRelease() &&
                !isUnreleasedOrUpcoming(upcomingKeys, todayIso) &&
                !MainstreamRegionFilter.isForeignOrNicheSpam(this)

        val shelfAll = curatedShelves
            .firstOrNull { it.id == "curated_new_2026" }
            ?.items.orEmpty()
            .filter { it.isCleanPlayableRelease() }
        val updatesPlayable = updates24h.filter { it.isCleanPlayableRelease() }
        val poolPlayable = heroPool.filter { it.isCleanPlayableRelease() }
        val allClean = (updatesPlayable + shelfAll + poolPlayable).deduplicateByCanonicalTitle()

        val within7Days = allClean
            .filter { it.isReleasedWithinDays(7, todayIso) }
            .sortedByDescending { it.releaseDateSortKey() }
        val freshUndated24h = updatesPlayable
            .filter { !it.hasExplicitReleaseDate() && it.releaseYearRank() >= (todayIso.take(4).toIntOrNull() ?: 2026) }

        val weekOnly = (within7Days + freshUndated24h).deduplicateByCanonicalTitle()
        if (weekOnly.size >= 4) {
            weekOnly.take(16)
        } else {
            val within14Days = allClean
                .filter { it.isReleasedWithinDays(14, todayIso) }
                .sortedByDescending { it.releaseDateSortKey() }
            (weekOnly + within14Days).deduplicateByCanonicalTitle().take(16)
        }
    }

    val kMoviesAndSeries = safeSection("kMoviesAndSeries", emptyList()) {
        val curatedKdrama = curatedShelves
            .firstOrNull { it.id == "curated_kdrama" }
            ?.items.orEmpty()
        val extraPool = (updates24h + heroPool + successFeed?.sections.orEmpty().flatMap { it.items })
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !it.isHallPrintRelease() && it.isKoreanMedia() }
        (curatedKdrama + extraPool)
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
            .deduplicateByCanonicalTitle()
            .take(18)
    }

    val ultraHd4kItems = safeSection("ultraHd4kItems", emptyList()) {
        val curated4k = curatedShelves
            .firstOrNull { it.id == "curated_4k_uhd" }
            ?.items.orEmpty()
        val extra4k = (updates24h + heroPool + successFeed?.sections.orEmpty().flatMap { it.items })
            .filter { item ->
                val q = item.qualityBadge.uppercase()
                item.hasResource && !CategoryPurityFilter.isAdultLeak(item) && !item.isHallPrintRelease() && (
                    q.contains("4K") || q.contains("2160") || q.contains("UHD") || q.contains("DS4K") ||
                        Regex("""(?i)\b(4k|2160p|ds4k|uhd)\b""").containsMatchIn(item.title)
                    )
            }
        (curated4k + extra4k)
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || it.isHallPrintRelease() }
            .deduplicateByCanonicalTitle()
            .take(18)
    }

    val hallReleasedItems = safeSection("hallReleasedItems", emptyList()) {
        val rawPool = updates24h +
            curatedShelves.flatMap { it.items } +
            heroPool +
            successFeed?.sections.orEmpty().flatMap { it.items }
        rawPool
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && it.isHallPrintRelease() }
            .deduplicateByCanonicalTitle()
            .sortedByDescending { it.releaseDateSortKey() }
            .take(18)
    }

    val movieBoxHomeSections = safeSection("movieBoxHomeSections", emptyList()) {
        successFeed?.sections.orEmpty()
            .filter { sec ->
                !sec.isUpcoming &&
                    sec.items.size >= 3 &&
                    !sec.id.startsWith("yt_") &&
                    !sec.id.startsWith("movielinkbd:") &&
                    !sec.id.startsWith("hdhub4u:") &&
                    sec.items.any { it.source.equals("moviebox", ignoreCase = true) }
            }
            .distinctBy { it.title.lowercase().trim() }
    }

    val extraServerSections = safeSection("extraServerSections", emptyList()) {
        val mbTitles = movieBoxHomeSections.map { it.title.lowercase().trim() }.toSet()
        successFeed?.sections.orEmpty()
            .filter { sec ->
                !sec.isUpcoming &&
                    sec.items.size >= 3 &&
                    !sec.id.startsWith("yt_") &&
                    sec.id != "hd4u_4k_uhd" &&
                    !sec.title.contains("4k ultra hd", ignoreCase = true) &&
                    sec.title.lowercase().trim() !in mbTitles &&
                    (sec.id.startsWith("movielinkbd:") || sec.id.startsWith("hdhub4u:") ||
                        sec.items.none { it.source.equals("moviebox", ignoreCase = true) })
            }
            .distinctBy { it.title.lowercase().trim() }
    }

    val heroBanners = safeSection("heroBanners", emptyList()) {
        val pinned = pinnedHeroItems
        // Group season variants of a series under one banner; seasons/dubs are chosen on the detail page.
        val pinnedKeys = pinned.map { it.canonicalBannerGroupKey() }.toSet()
        val feedBanners = successFeed?.banners.orEmpty()
            .filterNot { item ->
                val tl = item.title.lowercase()
                MainstreamRegionFilter.isForeignOrNicheSpam(item) ||
                    tl.contains("join communities") ||
                    tl.contains("join moviebox") ||
                    tl.contains("আপনার টিভিতে ইনস্টল") ||
                    tl.contains("install on tv")
            }
            .filter { it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank() }
            .deduplicateByCanonicalTitle()
        val (mbFeedBanners, otherFeedBanners) = feedBanners.partition { it.source.equals("moviebox", ignoreCase = true) }
        val orderedFeed = mbFeedBanners + otherFeedBanners
        val baseCandidates = (orderedFeed + newReleases2026)
            .filterNot { MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .filterNot { it.canonicalBannerGroupKey() in pinnedKeys }
            .deduplicateByCanonicalTitle()
        (pinned + baseCandidates)
            .distinctBy { it.canonicalBannerGroupKey() }
            .take(12)
    }

    val genrePreviewsMap = safeSection("genrePreviewsMap", emptyMap<String, String?>()) {
        fun MediaItem.haystack(): String =
            "$title ${genres.joinToString(" ")} $languageBadge $country".lowercase()

        fun matchUrl(predicate: (MediaItem, String) -> Boolean): String? =
            heroPool.firstOrNull { it.posterUrl.isNotBlank() && predicate(it, it.haystack()) }?.posterUrl

        mapOf(
            "natok" to matchUrl { _, h ->
                h.contains("natok") || h.contains("telefilm") || (h.contains("bangla") && h.contains("drama"))
            },
            "music" to matchUrl { _, h ->
                h.contains("music video") || h.contains("official song") || h.contains("audio song") || h.contains("soundtrack")
            },
            "bengali" to matchUrl { item, h ->
                item.mediaType == MediaCategoryType.MOVIE &&
                    (h.contains("bengali") || h.contains("bangla") || h.contains("kolkata") || h.contains("bangladesh"))
            },
            "bollywood" to matchUrl { item, h ->
                item.mediaType == MediaCategoryType.MOVIE && (h.contains("bollywood") || h.contains("hindi"))
            },
            "action" to matchUrl { _, h ->
                h.contains("action") || h.contains("sci-fi") || h.contains("scifi") || h.contains("science fiction")
            },
            "horror" to matchUrl { _, h ->
                h.contains("horror") || h.contains("supernatural") || h.contains("ghost")
            },
            "thriller" to matchUrl { _, h ->
                h.contains("thriller") || h.contains("crime") || h.contains("mystery")
            },
            "romance" to matchUrl { _, h ->
                h.contains("romance") || h.contains("romantic")
            },
            "kdrama" to matchUrl { _, h ->
                h.contains("korean") || h.contains("k-drama") || h.contains("kdrama") || h.contains("korea")
            },
            "anime" to matchUrl { item, h ->
                item.mediaType == MediaCategoryType.ANIME || h.contains("anime")
            },
            "series" to matchUrl { item, _ ->
                item.mediaType == MediaCategoryType.SERIES
            }
        )
    }

    val trendingMovies = safeSection("trendingMovies", emptyList()) {
        fun List<MediaItem>.movieBoxFirstValid(): List<MediaItem> {
            val valid = filter { it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank() }
                .deduplicateByCanonicalTitle()
            val (mb, others) = valid.partition { it.source.equals("moviebox", ignoreCase = true) }
            return mb + others
        }
        if (key.movieSubTab != "Cinema" && key.subTabMovies.isNotEmpty()) {
            key.subTabMovies.movieBoxFirstValid().take(15)
        } else {
            val mbTrendingMoviesRow = movieBoxHomeSections
                .firstOrNull { sec ->
                    val t = sec.title.lowercase()
                    t.contains("trending movie") || t == "cinema" || t.contains("top movie")
                }
                ?.items.orEmpty()
            val orderedTrending = mbTrendingMoviesRow + successFeed?.trendingItems.orEmpty()
            val prioritizedPool = (orderedTrending + heroPool).movieBoxFirstValid()
            val moviesOnly = if (mbTrendingMoviesRow.isNotEmpty() && key.movieSubTab == "Cinema") {
                prioritizedPool
            } else {
                prioritizedPool.filter {
                    it.mediaType == MediaCategoryType.MOVIE ||
                        (it.mediaType != MediaCategoryType.SERIES &&
                            it.mediaType != MediaCategoryType.ANIME &&
                            it.mediaType != MediaCategoryType.DRAMA)
                }.ifEmpty { prioritizedPool }
            }
            when (key.movieSubTab) {
                "New Bengali" -> moviesOnly.filter {
                    it.title.contains("bengali", true) ||
                        it.title.contains("bangla", true) ||
                        it.languageBadge.contains("ben", true) ||
                        it.languageBadge.contains("bangla", true) ||
                        it.country.contains("bangladesh", true) ||
                        it.source.equals("movielinkbd", true)
                }
                "Bollywood" -> moviesOnly.filter {
                    it.title.contains("hindi", true) ||
                        it.languageBadge.contains("hindi", true) ||
                        it.country.contains("india", true)
                }
                "Hollywood" -> moviesOnly.filter {
                    it.country.contains("united states", true) ||
                        it.country.contains("usa", true) ||
                        it.country.contains("united kingdom", true) ||
                        it.country.contains("uk", true) ||
                        it.languageBadge.contains("english", true)
                }
                "South Indian" -> moviesOnly.filter {
                    it.title.contains("south", true) ||
                        it.title.contains("tamil", true) ||
                        it.title.contains("telugu", true) ||
                        it.title.contains("malayalam", true) ||
                        it.title.contains("kannada", true) ||
                        it.languageBadge.contains("tamil", true) ||
                        it.languageBadge.contains("telugu", true) ||
                        it.languageBadge.contains("malayalam", true) ||
                        it.languageBadge.contains("kannada", true)
                }
                "TOP Movies" -> moviesOnly.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
                else -> moviesOnly
            }.movieBoxFirstValid().take(15)
        }
    }

    val trendingSeries = safeSection("trendingSeries", emptyList()) {
        fun List<MediaItem>.movieBoxFirstValid(): List<MediaItem> {
            val valid = filter { it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank() }
                .deduplicateByCanonicalTitle()
            val (mb, others) = valid.partition { it.source.equals("moviebox", ignoreCase = true) }
            return mb + others
        }
        if (key.seriesSubTab != "Top Series" && key.subTabSeries.isNotEmpty()) {
            key.subTabSeries.movieBoxFirstValid().take(15)
        } else {
            val mbTopSeriesRow = movieBoxHomeSections
                .firstOrNull { sec ->
                    val t = sec.title.lowercase()
                    t.contains("top series") || t.contains("trending tv") || t == "trending now"
                }
                ?.items.orEmpty()
            val orderedTrending = mbTopSeriesRow + successFeed?.trendingItems.orEmpty()
            val prioritizedPool = (orderedTrending + heroPool).movieBoxFirstValid()
            val seriesOnly = if (mbTopSeriesRow.isNotEmpty() && key.seriesSubTab == "Top Series") {
                prioritizedPool
            } else {
                prioritizedPool.filter {
                    it.mediaType == MediaCategoryType.SERIES ||
                        it.mediaType == MediaCategoryType.ANIME ||
                        it.mediaType == MediaCategoryType.DRAMA
                }.ifEmpty { prioritizedPool }
            }
            when (key.seriesSubTab) {
                "Anime" -> seriesOnly.filter {
                    it.mediaType == MediaCategoryType.ANIME ||
                        it.genres.any { g -> g.contains("anim", true) }
                }
                "Asian Drama" -> seriesOnly.filter {
                    it.mediaType == MediaCategoryType.DRAMA ||
                        it.country.contains("korea", true) ||
                        it.country.contains("china", true) ||
                        it.genres.any { g -> g.contains("drama", true) }
                }
                "Indian Drama" -> seriesOnly.filter {
                    it.country.contains("india", true) ||
                        it.languageBadge.contains("hindi", true)
                }
                "Western TV" -> seriesOnly.filter {
                    it.country.contains("united states", true) ||
                        it.country.contains("united kingdom", true) ||
                        it.languageBadge.contains("english", true)
                }
                "New Release" -> seriesOnly.filter { it.year == "2026" }.ifEmpty { seriesOnly }
                else -> seriesOnly
            }.movieBoxFirstValid().take(15)
        }
    }

    val animeShowcaseItems = safeSection("animeShowcaseItems", emptyList()) {
        val curated = curatedShelves.firstOrNull { it.id == "curated_anime" }?.items.orEmpty()
        val fromPool = heroPool.filter {
            it.mediaType == MediaCategoryType.ANIME ||
                it.genres.any { g -> g.equals("anime", ignoreCase = true) }
        }
        (curated + fromPool)
            .deduplicateByCanonicalTitle()
            .take(15)
    }

    val topRatedMasterpieces = safeSection("topRatedMasterpieces", emptyList()) {
        val allCandidates = (heroPool + curatedShelves
            .filterNot { it.id == "curated_music" }
            .flatMap { it.items })
            .deduplicateByCanonicalTitle()
        val topBannerKey = successFeed?.banners?.firstOrNull()?.canonicalDedupeKey()
        allCandidates
            .filter { item ->
                val score = item.rating.toDoubleOrNull() ?: 0.0
                score >= 7.2 &&
                    !item.title.contains("[CAM]", ignoreCase = true) &&
                    item.canonicalDedupeKey() != topBannerKey
            }
            .sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            .take(15)
    }

    val editorialSpotlightItem = safeSection("editorialSpotlightItem", null) {
        val bannerTitles = successFeed?.banners.orEmpty().take(2).map { it.title.lowercase().trim() }.toSet()
        val pool = (topRatedMasterpieces + animeShowcaseItems + trendingMovies)
            .distinctBy { it.title.lowercase().trim() }
        pool.firstOrNull {
            it.backdropUrl.isNotBlank() &&
                it.title.lowercase().trim() !in bannerTitles &&
                (it.rating.toDoubleOrNull() ?: 0.0) >= 7.0
        } ?: pool.firstOrNull { it.backdropUrl.isNotBlank() && it.title.lowercase().trim() !in bannerTitles }
            ?: pool.firstOrNull()
    }

    val recommendedForYou = safeSection("recommendedForYou", emptyList()) {
        buildRecommendedHomeMovies(
            candidates = heroPool +
                curatedShelves
                    .filterNot { it.id == "curated_music" || it.id == "yt_music_songs" || it.id == "yt_bangla_natok" }
                    .flatMap { it.items } +
                updates24h,
            history = key.history,
            watchlist = key.watchlist,
            alreadyShownLeadTitles = (
                successFeed?.banners.orEmpty().take(2).map { it.title } +
                    newReleases2026.take(5).map { it.title } +
                    trendingMovies.take(5).map { it.title }
                ).map { it.lowercase().trim() }.toSet()
        )
    }

    val unseenPopularPool = safeSection("unseenPopularPool", emptyList()) {
        val shownKeys = (newReleases2026 + trendingMovies + recommendedForYou + topRatedMasterpieces + trendingSeries + animeShowcaseItems)
            .map { it.title.lowercase().trim() }
            .toSet()
        val fresh = heroPool.filterNot { it.title.lowercase().trim() in shownKeys }
            .distinctBy { it.title.lowercase().trim() }
        if (fresh.size >= 18) {
            fresh
        } else {
            (fresh + heroPool).distinctBy { it.title.lowercase().trim() }
        }
    }

    val popularShelfItems = safeSection("popularShelfItems", emptyList()) {
        unseenPopularPool
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
            .deduplicateByCanonicalTitle()
            .take(24)
    }

    val combinedHomeSections = safeSection("combinedHomeSections", emptyList()) {
        val mbLowerTitles = movieBoxHomeSections.map { it.title.lowercase().trim() }.toSet()
        curatedShelves
            .filterNot {
                it.id == "curated_new_2026" || it.id == "curated_anime" ||
                    it.id == "curated_kdrama" || it.id == "curated_4k_uhd" ||
                    it.id == "curated_music" || it.id == "yt_music_songs" ||
                    it.id == "yt_bangla_natok" || it.isUpcoming ||
                    it.title.lowercase().trim() in mbLowerTitles ||
                    (mbLowerTitles.any { t -> t.contains("bollywood") } && it.id == "curated_bollywood")
            }
            .filter { it.items.size >= 3 }
            .distinctBy { it.title.lowercase().trim() }
            .distinctBy { it.id }
            .take(5)
    }

    val displayMbSections = safeSection("displayMbSections", emptyList()) {
        val mbSectionOrder = listOf(
            "hot short tv",
            "trending now",
            "cinema",
            "bollywood",
            "south indian",
            "hollywood",
            "top anime series",
            "original k-drama",
            "original c-drama",
            "indian dramas",
            "original western tv"
        )
        movieBoxHomeSections
            .filterNot { sec ->
                val t = sec.title.lowercase().trim()
                (key.movieSubTab == "Cinema" && t == "trending movies") ||
                    (key.seriesSubTab == "Top Series" && t == "top series")
            }
            .sortedBy { sec ->
                val idx = mbSectionOrder.indexOf(sec.title.lowercase().trim())
                if (idx >= 0) idx else mbSectionOrder.size
            }
    }

    val cleanUpcomingItems = safeSection("cleanUpcomingItems", emptyList()) {
        successFeed?.upcomingItems.orEmpty()
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
    }
    val upcomingGridRows = safeSection("upcomingGridRows", emptyList()) {
        if (gridColumns <= 0) emptyList()
        else cleanUpcomingItems
            .sortedByDescending { it.releaseYearRank() }
            .chunked(gridColumns)
    }

    return MobileHomeDerived(
        isReady = true,
        heroPool = heroPool,
        newReleases2026 = newReleases2026,
        kMoviesAndSeries = kMoviesAndSeries,
        ultraHd4kItems = ultraHd4kItems,
        hallReleasedItems = hallReleasedItems,
        movieBoxHomeSections = movieBoxHomeSections,
        extraServerSections = extraServerSections,
        heroBanners = heroBanners,
        genrePreviewsMap = genrePreviewsMap,
        trendingMovies = trendingMovies,
        trendingSeries = trendingSeries,
        animeShowcaseItems = animeShowcaseItems,
        topRatedMasterpieces = topRatedMasterpieces,
        editorialSpotlightItem = editorialSpotlightItem,
        recommendedForYou = recommendedForYou,
        unseenPopularPool = unseenPopularPool,
        popularShelfItems = popularShelfItems,
        combinedHomeSections = combinedHomeSections,
        displayMbSections = displayMbSections,
        cleanUpcomingItems = cleanUpcomingItems,
        upcomingGridRows = upcomingGridRows
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    homeState: HomeUiState,
    preferences: UserPreferences,
    watchlist: List<WatchlistItem>,
    history: List<WatchHistoryItem>,
    reminders: List<UpcomingReminder>,
    onSelectTab: (String) -> Unit,
    onCycleSource: (ContentSource) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMedia: (MediaItem) -> Unit,
    onResumeHistory: (WatchHistoryItem) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onToggleReminder: (MediaItem) -> Unit,
    onSportsClick: (SportsMatch) -> Unit,
    onRetry: () -> Unit,
    onSelectSportsLeague: (String) -> Unit = {},
    onSelectMovieSubTab: (String) -> Unit = {},
    onSelectSeriesSubTab: (String) -> Unit = {},
    onOpenSection: (title: String, categoryPath: String, items: List<MediaItem>) -> Unit = { _, _, _ -> },
    onOpenPlatform: (key: String, label: String) -> Unit = { _, _ -> },
    onLoadMoreHomeTab: () -> Unit = {},
    onLoadMoreHomeDiscover: () -> Unit = {},
    onPrewarmMedia: (MediaItem) -> Unit = {},
    activeNoticeConfig: RemoteAppConfig? = null,
    onDismissNotice: () -> Unit = {},
    activeSponsorConfig: RemoteAppConfig? = null,
    remoteConfig: RemoteAppConfig? = null,
    onSetHideTelegramWelcome: (Boolean) -> Unit = {},
    onRemoveHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    contentEntryFocusRequester: FocusRequester? = null,
    railFocusRequester: FocusRequester? = null,
    sidebarFocusRequester: FocusRequester? = null,
    scrollToTopTick: Int = 0,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    // Separate Android TV experience: dedicated cinematic 10-foot Home, never composed with the mobile UI.
    val tvBranchContext = LocalContext.current
    if (remember(tvBranchContext) { tvBranchContext.isAndroidTvDevice() }) {
        TvHomeScreen(
            homeState = homeState,
            preferences = preferences,
            watchlist = watchlist,
            history = history,
            reminders = reminders,
            onSelectTab = onSelectTab,
            onCycleSource = onCycleSource,
            onOpenSearch = onOpenSearch,
            onOpenMedia = onOpenMedia,
            onResumeHistory = onResumeHistory,
            onToggleWatchlist = onToggleWatchlist,
            onToggleReminder = onToggleReminder,
            onSportsClick = onSportsClick,
            onRetry = onRetry,
            onSelectSportsLeague = onSelectSportsLeague,
            onSelectMovieSubTab = onSelectMovieSubTab,
            onSelectSeriesSubTab = onSelectSeriesSubTab,
            onOpenSection = onOpenSection,
            onOpenPlatform = onOpenPlatform,
            onLoadMoreHomeTab = onLoadMoreHomeTab,
            onLoadMoreHomeDiscover = onLoadMoreHomeDiscover,
            onPrewarmMedia = onPrewarmMedia,
            activeNoticeConfig = activeNoticeConfig,
            onDismissNotice = onDismissNotice,
            activeSponsorConfig = activeSponsorConfig,
            remoteConfig = remoteConfig,
            onRemoveHistory = onRemoveHistory,
            onClearHistory = onClearHistory,
            contentEntryFocusRequester = contentEntryFocusRequester,
            railFocusRequester = railFocusRequester,
            sidebarFocusRequester = sidebarFocusRequester,
            scrollToTopTick = scrollToTopTick,
            listState = listState,
            modifier = modifier
        )
        return
    }

    val watchlistIds = remember(watchlist) {
        watchlist.map { it.contentId }.toSet() + watchlist.map { it.id }.toSet()
    }
    val reminderIds = remember(reminders) {
        reminders.map { it.contentId }.toSet() + reminders.map { it.id }.toSet()
    }

    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val gridColumns = rememberPosterGridColumns(isTvDevice)

    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) {
            runCatching { listState.animateScrollToItem(0) }
        }
    }
    val categoryBarFocusRequester = remember { FocusRequester() }
    val firstContentFocusRequester = remember { FocusRequester() }
    var showAllContinueSheet by remember { mutableStateOf(false) }
    var showAdultPinUnlockDialog by remember { mutableStateOf(false) }
    // Enforce 18+ PIN lock even if user already had 18+ tab active and set a new PIN in Settings!
    LaunchedEffect(homeState.selectedTab) {
        if (homeState.selectedTab == "18+" && AdultPinLock.isPinSet(context) && !AdultPinLock.isUnlockedThisSession()) {
            showAdultPinUnlockDialog = true
            onSelectTab("All")
        }
    }
    val handleSelectTab: (String) -> Unit = { tab ->
        if (tab == "18+" && AdultPinLock.isPinSet(context) && !AdultPinLock.isUnlockedThisSession()) {
            showAdultPinUnlockDialog = true
        } else {
            onSelectTab(tab)
        }
    }
    val selectedMovieSubTab = homeState.selectedMovieSubTab
    val selectedSeriesSubTab = homeState.selectedSeriesSubTab

    val successFeed = (homeState.feedState as? UiState.Success)?.data
    val pinnedHeroItems = remoteConfig?.pinnedHeroItems.orEmpty()
    val derivedInputKey = remember(
        successFeed,
        homeState.curatedShelves,
        homeState.updates24h,
        pinnedHeroItems,
        selectedMovieSubTab,
        homeState.subTabMovies,
        selectedSeriesSubTab,
        homeState.subTabSeries,
        history,
        watchlist,
        gridColumns
    ) {
        MobileDerivedCacheKey(
            feed = successFeed,
            curated = homeState.curatedShelves,
            updates = homeState.updates24h,
            pinned = pinnedHeroItems,
            movieSubTab = selectedMovieSubTab,
            subTabMovies = homeState.subTabMovies,
            seriesSubTab = selectedSeriesSubTab,
            subTabSeries = homeState.subTabSeries,
            history = history,
            watchlist = watchlist,
            gridColumns = gridColumns
        )
    }
    val latestDerivedInput = rememberUpdatedState(derivedInputKey)
    var homeDerived by remember {
        mutableStateOf(
            if (derivedInputKey.matches(MobileHomeUiMemoryCache.derivedKey)) {
                MobileHomeUiMemoryCache.derivedValue ?: MobileHomeDerived.Empty
            } else {
                MobileHomeDerived.Empty
            }
        )
    }
    // Off-main derived cache: returning from Explore/Search/Vault/Me to Home reuses the cached
    // shelf derivation instead of re-running dozens of filter/dedupe/sort operations on the main thread.
    LaunchedEffect(Unit) {
        snapshotFlow { latestDerivedInput.value }
            .conflate()
            .collect { inputKey ->
                val cachedDerived = MobileHomeUiMemoryCache.derivedValue
                if (inputKey.matches(MobileHomeUiMemoryCache.derivedKey) && cachedDerived != null) {
                    homeDerived = cachedDerived
                    return@collect
                }
                val computed = try {
                    withContext(Dispatchers.Default) {
                        computeMobileHomeDerived(inputKey, gridColumns)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    android.util.Log.e("HomeScreen", "computeMobileHomeDerived crashed: ${t.javaClass.simpleName}: ${t.message}", t)
                    MobileHomeDerived(isReady = inputKey.feed != null)
                }
                MobileHomeUiMemoryCache.derivedKey = inputKey
                MobileHomeUiMemoryCache.derivedValue = computed
                homeDerived = computed
            }
    }

    val heroPool = homeDerived.heroPool
    val newReleases2026 = homeDerived.newReleases2026
    val kMoviesAndSeries = homeDerived.kMoviesAndSeries
    val ultraHd4kItems = homeDerived.ultraHd4kItems
    val hallReleasedItems = homeDerived.hallReleasedItems
    val movieBoxHomeSections = homeDerived.movieBoxHomeSections
    val extraServerSections = homeDerived.extraServerSections
    val heroBanners = homeDerived.heroBanners
    val genrePreviewsMap = homeDerived.genrePreviewsMap
    val trendingMovies = homeDerived.trendingMovies
    val trendingSeries = homeDerived.trendingSeries
    val animeShowcaseItems = homeDerived.animeShowcaseItems
    val topRatedMasterpieces = homeDerived.topRatedMasterpieces
    val editorialSpotlightItem = homeDerived.editorialSpotlightItem
    val recommendedForYou = homeDerived.recommendedForYou
    val unseenPopularPool = homeDerived.unseenPopularPool
    val popularShelfItems = homeDerived.popularShelfItems
    val combinedHomeSections = homeDerived.combinedHomeSections
    val displayMbSections = homeDerived.displayMbSections
    val cleanUpcomingItems = homeDerived.cleanUpcomingItems
    val upcomingGridRows = homeDerived.upcomingGridRows

    val effectiveSectionOrder = remember(remoteConfig?.homeLayoutOrder, remoteConfig?.hiddenHomeSections) {
        val configured = remoteConfig?.homeLayoutOrder.orEmpty()
        val hidden = remoteConfig?.hiddenHomeSections.orEmpty()
        // Latest Releases is pinned at Row 1 above Continue Watching, so exclude legacy "new2026" slot to avoid duplicates.
        val baseOrder = listOf("featured", "genres") + configured + RemoteAppConfig.DEFAULT_HOME_LAYOUT_ORDER
        baseOrder
            .distinct()
            .filterNot { it in hidden || it == "sports" || it == "new2026" }
    }
    var ambientBackdropUrl by remember { mutableStateOf(MobileHomeUiMemoryCache.ambientBackdropUrl) }
    LaunchedEffect(ambientBackdropUrl) {
        MobileHomeUiMemoryCache.ambientBackdropUrl = ambientBackdropUrl
    }
    val isFullHomeWithHero = homeState.selectedTab == "All" &&
        (homeState.feedState is UiState.Loading || heroBanners.isNotEmpty())
    val isLowRamHome = remember(context) { context.isLowRamHardware() }
    val isBudgetRamHome = remember(context) { context.isBudgetRamHardware() }
    val isLiteHome = isLowRamHome || com.example.ui.components.CineNovaPerf.liteModeEnabled
    val openMediaWithBackdrop: (MediaItem) -> Unit = remember(onOpenMedia, isLiteHome, isBudgetRamHome) {
        { item ->
            if (!isLiteHome && !isBudgetRamHome) {
                val bg = item.backdropUrl.ifBlank { item.posterUrl }.trim()
                if (bg.isNotBlank()) ambientBackdropUrl = bg
            }
            onOpenMedia(item)
        }
    }
    LaunchedEffect(successFeed, heroBanners, isLiteHome, isBudgetRamHome) {
        val feed = successFeed ?: return@LaunchedEffect
        kotlinx.coroutines.delay(250L)
        val loader = Coil.imageLoader(context)
        val hw = if (isLiteHome) 720 else if (isBudgetRamHome) 860 else 1080
        val hh = if (isLiteHome) 420 else if (isBudgetRamHome) 500 else 640
        heroBanners.take(1).forEach { banner ->
            val heroUrl = banner.backdropUrl.ifBlank { banner.posterUrl }.trim()
            if (heroUrl.isNotBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(heroUrl)
                        .memoryCacheKey("$heroUrl@${hw}x${hh}")
                        .diskCacheKey(heroUrl)
                        .size(hw, hh)
                        .precision(Precision.INEXACT)
                        .allowRgb565(true)
                        .allowHardware(!isLowRamHome && !isBudgetRamHome)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
        }
        // Match exact PosterCard decode dimensions so prefetched bitmaps hit memoryCacheKey 100%
        val pw = if (isLiteHome) 190 else if (isBudgetRamHome) 220 else 280
        val ph = if (isLiteHome) 285 else if (isBudgetRamHome) 330 else 420
        val prefetchCount = if (isLiteHome) 3 else if (isBudgetRamHome) 4 else 6
        val firstVisiblePosters = (feed.trendingItems + feed.sections.flatMap { it.items })
            .distinctBy { it.posterUrl }
            .take(prefetchCount)
        firstVisiblePosters.forEach { posterItem ->
            val url = posterItem.posterUrl.ifBlank { posterItem.backdropUrl }.trim()
            if (url.isNotBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .memoryCacheKey("$url@${pw}x${ph}")
                        .diskCacheKey(url)
                        .size(pw, ph)
                        .precision(Precision.INEXACT)
                        .allowRgb565(true)
                        .allowHardware(!isLowRamHome && !isBudgetRamHome)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
        }
    }

    val hasTasteHistory = remember(history, watchlist) {
        history.isNotEmpty() || watchlist.isNotEmpty()
    }

    val leagueTabs = remember(successFeed?.sportsMatches, homeState.sportsLeagues) {
        val matches = successFeed?.sportsMatches.orEmpty()
        val categories = buildList {
            if (matches.any { it.isLive }) add("Live Now")
            listOf("Cricket", "Football", "WWE", "Boxing", "Basketball", "Sports TV").forEach { cat ->
                if (matches.any { it.league.contains(cat, ignoreCase = true) }) add(cat)
            }
            homeState.sportsLeagues.forEach { if (it !in this) add(it) }
        }
        (listOf("All") + categories).distinct().take(12)
    }

    val filteredMatches = remember(successFeed?.sportsMatches, homeState.selectedSportsLeague) {
        val matches = successFeed?.sportsMatches.orEmpty()
        when (homeState.selectedSportsLeague) {
            "All" -> matches
            "Live Now" -> matches.filter { it.isLive }
            else -> matches.filter { it.league.contains(homeState.selectedSportsLeague, ignoreCase = true) }
        }
    }

    val filteredInputKey = remember(homeState.filteredItems, homeState.selectedTab, isTvDevice) {
        MobileFilteredCacheKey(
            items = homeState.filteredItems,
            tab = homeState.selectedTab,
            isTvDevice = isTvDevice
        )
    }
    val initialFiltered = remember(filteredInputKey) {
        if (filteredInputKey.matches(MobileHomeUiMemoryCache.filteredKey)) {
            MobileHomeUiMemoryCache.filteredValue
        } else {
            emptyList()
        }
    }
    val sortedFilteredTabItems by produceState(
        initialValue = initialFiltered,
        key1 = filteredInputKey
    ) {
        if (filteredInputKey.matches(MobileHomeUiMemoryCache.filteredKey)) {
            value = MobileHomeUiMemoryCache.filteredValue
            return@produceState
        }
        val raw = homeState.filteredItems
        val tab = homeState.selectedTab
        val tv = isTvDevice
        val computed = if (raw.isEmpty()) {
            emptyList()
        } else {
            try {
                withContext(Dispatchers.Default) {
                    val pureItems = CategoryPurityFilter.filterForCategory(raw, tab)
                        .deduplicateByCanonicalTitle()
                    if (tab == "18+") {
                        pureItems.filter { !AdultContentFilter.isBlockedKidsOrFamily(it) }
                    } else if (tv) {
                        pureItems.sortedByDescending { it.releaseDateSortKey() }
                    } else {
                        pureItems
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        }
        MobileHomeUiMemoryCache.filteredKey = filteredInputKey
        MobileHomeUiMemoryCache.filteredValue = computed
        value = computed
    }
    val visibleTopTabs = remember(
        preferences.safeMode,
        remoteConfig?.adultTabEnabled,
        remoteConfig?.categoryTabOrder,
        remoteConfig?.hiddenCategoryTabs
    ) {
        buildVisibleHomeTopTabs(preferences.safeMode, remoteConfig)
    }
    LaunchedEffect(visibleTopTabs, homeState.selectedTab) {
        if (visibleTopTabs.none { it.first == homeState.selectedTab }) {
            onSelectTab("All")
        }
    }
    // Only observe listState.firstVisibleItemIndex on Android TV; reading it on Mobile
    // forced the entire HomeScreen to recompose every time the user scrolled past item 0!
    val canJumpDownToContent = if (isTvDevice) {
        val isAtTopOfList by remember {
            derivedStateOf { listState.firstVisibleItemIndex == 0 }
        }
        successFeed != null && isAtTopOfList && when (homeState.selectedTab) {
            "Live Sports" -> leagueTabs.size > 1 || filteredMatches.isNotEmpty()
            "Upcoming" -> successFeed.upcomingItems.isNotEmpty()
            "Bangla", "Movies", "4K", "Series", "Anime", "Dramas", "18+", "Natok", "Music" ->
                !homeState.isCategoryLoading && sortedFilteredTabItems.isNotEmpty()
            else -> heroBanners.isNotEmpty()
        }
    } else {
        false
    }

    val seeAllText = stringResource(R.string.see_all)
    var isPullRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(homeState.feedState, homeState.isRefreshingHome) {
        if (isPullRefreshing && homeState.feedState !is UiState.Loading && !homeState.isRefreshingHome) {
            isPullRefreshing = false
        }
    }

    // Automatic Infinite Scroll: only paginate after an actual user scroll at the bottom.
    // Restored scroll positions / remounts (e.g. returning from Search) must never auto-load pages.
    val latestHomeState by rememberUpdatedState(homeState)
    val latestLoadMoreDiscover by rememberUpdatedState(onLoadMoreHomeDiscover)
    val latestLoadMoreTab by rememberUpdatedState(onLoadMoreHomeTab)
    LaunchedEffect(listState, homeState.selectedTab) {
        var userHasScrolled = false
        var lastIndex = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow {
            HomeScrollAnchor(
                scrolling = listState.isScrollInProgress,
                index = listState.firstVisibleItemIndex,
                offset = listState.firstVisibleItemScrollOffset
            )
        }.collect { anchor ->
            if (anchor.index != lastIndex || anchor.offset != lastOffset) {
                if (anchor.scrolling) userHasScrolled = true
                lastIndex = anchor.index
                lastOffset = anchor.offset
            }
            if (!userHasScrolled) return@collect
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = info.totalItemsCount
            if (total >= 6 && lastVisible >= total - 3) {
                val st = latestHomeState
                when (st.selectedTab) {
                    "All" -> if (st.canLoadMoreDiscover && !st.isLoadingDiscoverMore) {
                        latestLoadMoreDiscover()
                    }
                    "Bangla", "Movies", "4K", "Series", "Anime", "Dramas", "18+", "Natok", "Music" ->
                        if (st.canLoadMoreHomeTab && !st.isLoadingMoreHomeTab) {
                            latestLoadMoreTab()
                        }
                }
            }
        }
    }

    val discoverInputKey = remember(homeState.discoverMoreItems) {
        MobileDiscoverCacheKey(items = homeState.discoverMoreItems)
    }
    val initialDiscover = remember(discoverInputKey) {
        if (discoverInputKey.matches(MobileHomeUiMemoryCache.discoverKey)) {
            MobileHomeUiMemoryCache.discoverValue
        } else {
            emptyList()
        }
    }
    val extraDiscoverGrid by produceState(
        initialValue = initialDiscover,
        key1 = discoverInputKey
    ) {
        if (discoverInputKey.matches(MobileHomeUiMemoryCache.discoverKey)) {
            value = MobileHomeUiMemoryCache.discoverValue
            return@produceState
        }
        val raw = homeState.discoverMoreItems
        val computed = if (raw.isEmpty()) {
            emptyList()
        } else {
            try {
                withContext(Dispatchers.Default) {
                    raw.filterNot { CategoryPurityFilter.isAdultLeak(it) }
                        .deduplicateByCanonicalTitle()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        }
        MobileHomeUiMemoryCache.discoverKey = discoverInputKey
        MobileHomeUiMemoryCache.discoverValue = computed
        value = computed
    }
    val discoverGridRows = remember(extraDiscoverGrid, gridColumns) {
        if (gridColumns <= 0) emptyList() else extraDiscoverGrid.chunked(gridColumns)
    }

    val homeBgBrush = remember {
        Brush.verticalGradient(
            0.0f to MidnightGlowTop,
            0.38f to ObsidianBackground,
            1.0f to MidnightCanvasDeep
        )
    }
    val homeAmbientGlowBrush = remember {
        Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to MidnightGlowCrimson.copy(alpha = 0.55f),
                0.60f to Color.Transparent
            ),
            radius = 960f
        )
    }
    val homeBackdropScrimBrush = remember {
        Brush.verticalGradient(
            0.0f to ObsidianBackground.copy(alpha = 0.25f),
            0.58f to ObsidianBackground.copy(alpha = 0.72f),
            1.0f to ObsidianBackground
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (isLiteHome || isBudgetRamHome) ObsidianBackground else ObsidianBackground)
            .then(if (isLiteHome || isBudgetRamHome) Modifier else Modifier.background(homeBgBrush))
    ) {
        // Subtle atmospheric cinema glow + dynamic backdrop (disabled on 1-4GB RAM & Lite Mode for zero GPU overdraw and buttery 60fps scroll)
        if (!isLiteHome && !isBudgetRamHome) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(homeAmbientGlowBrush)
            )
            val effectiveAmbientUrl = ambientBackdropUrl.ifBlank {
                heroBanners.firstOrNull()?.let { it.backdropUrl.ifBlank { it.posterUrl } }.orEmpty()
            }
            if (effectiveAmbientUrl.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(440.dp)
                        .align(Alignment.TopCenter)
                ) {
                    CinedorPosterImage(
                        primaryUrl = effectiveAmbientUrl,
                        title = "",
                        showTitleOnError = false,
                        targetWidthPx = 720,
                        targetHeightPx = 420,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = 0.30f }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(homeBackdropScrimBrush)
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = {
                isPullRefreshing = true
                onRetry()
            },
            modifier = Modifier.fillMaxSize()
        ) {
        val navBottomInset = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                top = 80.dp,
                bottom = 86.dp + navBottomInset
            )
        ) {
            when (val feedState = homeState.feedState) {
                is UiState.Loading -> {
                    item(key = "loading_hero") {
                        HeroLoadingSkeleton()
                    }
                }

                is UiState.Error -> {
                    item(key = "home_error") {
                        Spacer(modifier = Modifier.height(24.dp))
                        ApiErrorOrKeyCard(
                            message = feedState.message,
                            isApiKeyMissing = feedState.isApiKeyMissing,
                            onRetry = onRetry
                        )
                    }
                }

                is UiState.Success -> {
                    val feed: HomeFeed = feedState.data

                    when (homeState.selectedTab) {
                        "Live Sports" -> {
                            item(key = "sports_only_header") {
                                SectionHeaderRow(title = stringResource(R.string.live_sports))
                                Spacer(modifier = Modifier.height(12.dp))
                                if (leagueTabs.size > 1) {
                                    ModernSubFilterRow(
                                        tabs = leagueTabs,
                                        selected = homeState.selectedSportsLeague,
                                        onSelect = onSelectSportsLeague,
                                        firstItemFocusRequester = firstContentFocusRequester,
                                        upFocusRequester = categoryBarFocusRequester
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                            }
                            if (filteredMatches.isEmpty()) {
                                item(key = "sports_empty") {
                                    EmptyLibraryCard(
                                        icon = CinedorIcons.LiveTv,
                                        title = if (homeState.selectedSportsLeague == "All") {
                                            "No live matches right now"
                                        } else {
                                            "No active matches in ${homeState.selectedSportsLeague}"
                                        },
                                        subtitle = "Check back closer to kickoff for live streams and scores."
                                    )
                                }
                            } else {
                                val distinctMatches = filteredMatches.distinctBy { it.id }
                                itemsIndexed(distinctMatches, key = { _, m -> m.id }) { idx, match ->
                                    SportsMatchCard(
                                        match = match,
                                        cardWidth = null,
                                        onClick = { onSportsClick(match) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 6.dp)
                                            .then(
                                                if (idx == 0 && leagueTabs.size <= 1) {
                                                    Modifier
                                                        .focusRequester(firstContentFocusRequester)
                                                        .focusProperties { up = categoryBarFocusRequester }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    )
                                }
                            }
                        }

                        "Upcoming" -> {
                            item(key = "upcoming_only_header") {
                                SectionHeaderRow(title = stringResource(R.string.coming_soon))
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                            if (feed.upcomingItems.isEmpty()) {
                                item(key = "upcoming_empty") {
                                    EmptyLibraryCard(
                                        icon = CinedorIcons.NotificationsNone,
                                        title = "No upcoming premieres listed yet",
                                        subtitle = "Pull down or tap another category to explore trending releases."
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    upcomingGridRows,
                                    key = { idx, row -> "up_row_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                    contentType = { _, _ -> "upcoming_grid_row" }
                                ) { rowIdx, rowItems ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEachIndexed { colIdx, item ->
                                            val docId = sanitizeLocalDocId(item.id, item.title)
                                            UpcomingReleaseCard(
                                                item = item,
                                                isReminded = reminderIds.contains(item.id) || reminderIds.contains(docId),
                                                onToggleReminder = { onToggleReminder(item) },
                                                onClick = { openMediaWithBackdrop(item) },
                                                cardWidth = null,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .then(
                                                        if (rowIdx == 0 && colIdx == 0) {
                                                            Modifier.focusRequester(firstContentFocusRequester)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .then(
                                                        if (rowIdx == 0) {
                                                            Modifier.focusProperties { up = categoryBarFocusRequester }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            )
                                        }
                                        repeat(gridColumns - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        "Bangla", "Movies", "Series", "Anime", "Dramas", "18+", "Natok", "Music" -> {
                            item(key = "filtered_header") {
                                if (homeState.selectedTab in setOf("Bangla", "Natok", "Music", "Dramas")) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(
                                            "Bangla" to "All Bangla",
                                            "Natok" to "Natok",
                                            "Music" to "Music",
                                            "Dramas" to "Dramas"
                                        ).forEach { (key, label) ->
                                            val isSubActive = homeState.selectedTab == key
                                            val subShape = RoundedCornerShape(50)
                                            Box(
                                                modifier = Modifier
                                                    .clip(subShape)
                                                    .background(if (isSubActive) PureWhite else ObsidianCard)
                                                    .border(0.8.dp, if (isSubActive) PureWhite else GlassSoftRim, subShape)
                                                    .clickable { onSelectTab(key) }
                                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = if (isSubActive) FontWeight.Bold else FontWeight.Medium
                                                    ),
                                                    color = if (isSubActive) OnPureWhite else TextPrimary,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                                SectionHeaderRow(
                                    title = when (homeState.selectedTab) {
                                        "Bangla" -> "All Bangla Content"
                                        "18+" -> "18+ Mature & Uncut"
                                        "Natok" -> "Bangla Natok & Drama"
                                        "Music" -> "Bangla & Hindi Songs"
                                        else -> "Top ${homeState.selectedTab}"
                                    },
                                    subtitle = when (homeState.selectedTab) {
                                        "Bangla" -> "Bangla Movies, Kolkata Cinema, Web Series, Hoichoi, Chorki & Natok"
                                        "18+" -> "Adults only • Hide anytime from Me → Settings"
                                        else -> null
                                    }
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                            if (homeState.isCategoryLoading) {
                                item(key = "cat_shimmer") {
                                    ProvideCinemaShimmer {
                                        ShimmerPosterRow()
                                        Spacer(modifier = Modifier.height(14.dp))
                                        ShimmerPosterRow()
                                    }
                                }
                            } else if (sortedFilteredTabItems.isEmpty()) {
                                item(key = "cat_empty") {
                                    EmptyLibraryCard(
                                        icon = CinedorIcons.Movie,
                                        title = "No ${homeState.selectedTab} found on this server",
                                        subtitle = "Try switching to All Servers at the top or open Explore to search."
                                    )
                                }
                            } else {
                                val rows = sortedFilteredTabItems.chunked(gridColumns)
                                itemsIndexed(
                                    rows,
                                    key = { idx, row -> "cat_${homeState.selectedTab}_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                    contentType = { _, _ -> "poster_grid_row" }
                                ) { rowIdx, rowItems ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEachIndexed { colIdx, media ->
                                            PosterCard(
                                                item = media,
                                                showNewBadge = media.releaseYearRank() >= 2026,
                                                onClick = { openMediaWithBackdrop(media) },
                                                cardWidth = null,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .then(
                                                        if (rowIdx == 0 && colIdx == 0) {
                                                            Modifier.focusRequester(firstContentFocusRequester)
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                                    .then(
                                                        if (rowIdx == 0) {
                                                            Modifier.focusProperties { up = categoryBarFocusRequester }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            )
                                        }
                                        repeat(gridColumns - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                                if (homeState.canLoadMoreHomeTab) {
                                    item(key = "home_tab_load_more") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = ObsidianCard,
                                                border = BorderStroke(0.9.dp, GlassHairline),
                                                onClick = {
                                                    if (!homeState.isLoadingMoreHomeTab) onLoadMoreHomeTab()
                                                },
                                                modifier = Modifier.tvFocusHighlight(CircleShape)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    if (homeState.isLoadingMoreHomeTab) {
                                                        CircularProgressIndicator(
                                                            color = PureWhite,
                                                            strokeWidth = 2.dp,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Text(
                                                            text = "Loading more…",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = TextPrimary
                                                        )
                                                    } else {
                                                        Text(
                                                            text = stringResource(R.string.explore_load_more),
                                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                            color = PureWhite
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            if (heroBanners.isNotEmpty()) {
                                item(key = "hero_banner", contentType = "hero") {
                                    HeroBannerCarousel(
                                        banners = heroBanners,
                                        watchlistIds = watchlistIds,
                                        onPlayClick = { item ->
                                            ambientBackdropUrl = item.backdropUrl.ifBlank { item.posterUrl }
                                            openMediaWithBackdrop(item)
                                        },
                                        onToggleWatchlist = onToggleWatchlist,
                                        onActiveBannerSettled = { item ->
                                            ambientBackdropUrl = item.backdropUrl.ifBlank { item.posterUrl }
                                            onPrewarmMedia(item)
                                        },
                                        playButtonFocusRequester = if (isTvDevice) firstContentFocusRequester else null,
                                        upFocusRequester = if (isTvDevice) categoryBarFocusRequester else null
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                            } else {
                                item(key = "top_spacer", contentType = "spacer") {
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }

                            if (activeNoticeConfig != null) {
                                item(key = "remote_notice_banner", contentType = "notice") {
                                    RemoteNoticeBanner(
                                        config = activeNoticeConfig,
                                        onDismiss = onDismissNotice
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                }
                            }

                            // ROW 1: Latest Releases (kept exact same at top!)
                            if (newReleases2026.isNotEmpty()) {
                                item(key = "home_latest_releases_shelf", contentType = "poster_shelf") {
                                    SectionHeaderRow(
                                        title = "Latest Releases",
                                        subtitle = "Released in the last 7 days",
                                        actionLabel = seeAllText,
                                        onActionClick = {
                                            onOpenSection("Latest Releases", "genre:new2026", newReleases2026)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(7.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(
                                            newReleases2026,
                                            key = { idx, item -> "nr26_${item.source}_${item.id}_$idx" },
                                            contentType = { _, _ -> "poster_card" }
                                        ) { _, item ->
                                            PosterCard(
                                                item = item,
                                                showNewBadge = item.year == "2026" || homeState.updates24h.any { it.id == item.id },
                                                onClick = { openMediaWithBackdrop(item) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }
                            }

                            // ROW 2: Continue Watching (if user has watch history and not hidden remotely by Admin)
                            if (history.isNotEmpty() && "continue_watching" !in remoteConfig?.hiddenHomeSections.orEmpty()) {
                                item(key = "home_continue_watching_shelf", contentType = "continue_watching") {
                                    ContinueWatchingDock(
                                        history = history,
                                        isTvDevice = isTvDevice,
                                        onResume = onResumeHistory,
                                        onRemove = onRemoveHistory,
                                        onOpenAll = { showAllContinueSheet = true }
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                            }

                            // ROW 3: Trending Movies (matching MovieBox video layout + CineNova design!)
                            if (trendingMovies.isNotEmpty() || homeState.isSubTabMoviesLoading) {
                                item(key = "home_cinema_compact_shelf", contentType = "poster_shelf") {
                                    SectionHeaderRow(
                                        title = "Trending Movies",
                                        actionLabel = seeAllText,
                                        onActionClick = {
                                            val catPath = when (selectedMovieSubTab) {
                                                "New Bengali" -> "genre:bengali"
                                                "Bollywood" -> "genre:bollywood"
                                                "South Indian" -> "genre:south"
                                                "New Release" -> "genre:new2026"
                                                else -> "movies"
                                            }
                                            onOpenSection(selectedMovieSubTab, catPath, trendingMovies)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    ModernSubFilterRow(
                                        tabs = MovieSubTabs,
                                        selected = selectedMovieSubTab,
                                        onSelect = onSelectMovieSubTab
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    if (homeState.isSubTabMoviesLoading) {
                                        ProvideCinemaShimmer { ShimmerPosterRow() }
                                    } else if (trendingMovies.isEmpty()) {
                                        Text(
                                            text = "No titles available for $selectedMovieSubTab right now.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                        )
                                    } else {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            itemsIndexed(
                                                trendingMovies,
                                                key = { idx, item -> "cin_${selectedMovieSubTab}_${item.source}_${item.id}_$idx" },
                                                contentType = { _, _ -> "poster_card" }
                                            ) { idx, item ->
                                                PosterCard(
                                                    item = item,
                                                    rankNumber = if (idx < 10) idx + 1 else null,
                                                    onClick = { openMediaWithBackdrop(item) }
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }
                            }

                            // ROW 4: Trending TV Series (exact MovieBox video sub-tabs right below Trending Movies!)
                            if (trendingSeries.isNotEmpty() || homeState.isSubTabSeriesLoading) {
                                item(key = "home_trending_tv_series_compact", contentType = "poster_shelf") {
                                    SectionHeaderRow(
                                        title = stringResource(R.string.trending_series),
                                        actionLabel = seeAllText,
                                        onActionClick = { onSelectTab("Series") }
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    ModernSubFilterRow(
                                        tabs = SeriesSubTabs,
                                        selected = selectedSeriesSubTab,
                                        onSelect = onSelectSeriesSubTab
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    if (homeState.isSubTabSeriesLoading) {
                                        ProvideCinemaShimmer { ShimmerPosterRow() }
                                    } else if (trendingSeries.isEmpty()) {
                                        Text(
                                            text = "No titles available for $selectedSeriesSubTab right now.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                        )
                                    } else {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            itemsIndexed(
                                                trendingSeries,
                                                key = { idx, item -> "tvs_${selectedSeriesSubTab}_${item.source}_${item.id}_$idx" },
                                                contentType = { _, _ -> "poster_card" }
                                            ) { idx, item ->
                                                PosterCard(
                                                    item = item,
                                                    rankNumber = if (idx < 10) idx + 1 else null,
                                                    onClick = { openMediaWithBackdrop(item) }
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }
                            }

                            // MovieBox Home live categories (memoized above LazyColumn for zero-jank scrolling)
                            if (displayMbSections.isNotEmpty()) {
                                itemsIndexed(
                                    displayMbSections,
                                    key = { idx, section -> "mb_home_${section.id}_$idx" },
                                    contentType = { _, _ -> "poster_shelf" }
                                ) { _, section ->
                                    SectionHeaderRow(
                                        title = section.title,
                                        actionLabel = seeAllText,
                                        onActionClick = {
                                            onOpenSection(section.title, section.categoryPath, section.items)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(7.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(
                                            section.items.take(20),
                                            key = { idx, item -> "mb_${section.id}_${item.id}_$idx" },
                                            contentType = { _, _ -> "poster_card" }
                                        ) { idx, item ->
                                            PosterCard(
                                                item = item,
                                                rankNumber = if (section.isRanked && idx < 10) idx + 1 else null,
                                                showNewBadge = item.year == "2026" && !section.isRanked,
                                                onClick = { openMediaWithBackdrop(item) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }

                                // Coming Soon right after MovieBox Home rows (matching MovieBox Appointment List)
                                if (cleanUpcomingItems.isNotEmpty()) {
                                    item(key = "mb_coming_soon_shelf", contentType = "upcoming_shelf") {
                                        SectionHeaderRow(
                                            title = stringResource(R.string.coming_soon),
                                            actionLabel = seeAllText,
                                            onActionClick = { onSelectTab("Upcoming") }
                                        )
                                        Spacer(modifier = Modifier.height(7.dp))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            itemsIndexed(
                                                cleanUpcomingItems.take(12),
                                                key = { idx, item -> "mb_up_${item.id}_$idx" },
                                                contentType = { _, _ -> "upcoming_card" }
                                            ) { _, item ->
                                                val docId = sanitizeLocalDocId(item.id, item.title)
                                                UpcomingReleaseCard(
                                                    item = item,
                                                    isReminded = reminderIds.contains(item.id) || reminderIds.contains(docId),
                                                    onToggleReminder = { onToggleReminder(item) },
                                                    onClick = { openMediaWithBackdrop(item) }
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(14.dp))
                                    }
                                }
                            }

                            // Extra CineNova Bonus Shelves (4K, OTT, MovieLinkBD/HDHub4u) AFTER MovieBox content
                            if (ultraHd4kItems.isNotEmpty()) {
                                item(key = "home_4k_uhd_shelf", contentType = "poster_shelf") {
                                    SectionHeaderRow(
                                        title = "4K Ultra HD",
                                        subtitle = "True 2160p 4K UHD & Dual Audio",
                                        actionLabel = seeAllText,
                                        onActionClick = {
                                            onOpenSection("4K Ultra HD", "genre:4k", ultraHd4kItems)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(7.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(
                                            ultraHd4kItems,
                                            key = { idx, item -> "uhd4k_${item.source}_${item.id}_$idx" },
                                            contentType = { _, _ -> "poster_card" }
                                        ) { _, item ->
                                            PosterCard(
                                                item = item,
                                                onClick = { openMediaWithBackdrop(item) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }
                            }

                            item(key = "home_ott_platforms_shelf", contentType = "ott_shelf") {
                                OttPlatformsShelf(
                                    isTvDevice = false,
                                    onSelectPlatform = onOpenPlatform
                                )
                            }

                            if (extraServerSections.isNotEmpty()) {
                                itemsIndexed(
                                    extraServerSections.take(4),
                                    key = { idx, section -> "ext_srv_${section.id}_$idx" },
                                    contentType = { _, _ -> "poster_shelf" }
                                ) { _, section ->
                                    SectionHeaderRow(
                                        title = section.title,
                                        actionLabel = seeAllText,
                                        onActionClick = {
                                            onOpenSection(section.title, section.categoryPath, section.items)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(7.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(
                                            section.items.take(18),
                                            key = { idx, item -> "ext_${section.id}_${item.id}_$idx" },
                                            contentType = { _, _ -> "poster_card" }
                                        ) { _, item ->
                                            PosterCard(
                                                item = item,
                                                onClick = { openMediaWithBackdrop(item) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }
                            }

                            if (kMoviesAndSeries.isNotEmpty()) {
                                item(key = "home_k_movies_series_shelf", contentType = "poster_shelf") {
                                    SectionHeaderRow(
                                        title = "K-Movies & Series",
                                        subtitle = "Korean blockbusters, K-Dramas & series",
                                        actionLabel = seeAllText,
                                        onActionClick = {
                                            onOpenSection("K-Movies & Series", "genre:kdrama", kMoviesAndSeries)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(7.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(
                                            kMoviesAndSeries,
                                            key = { idx, item -> "km_${item.source}_${item.id}_$idx" },
                                            contentType = { _, _ -> "poster_card" }
                                        ) { _, item ->
                                            PosterCard(
                                                item = item,
                                                highlightRating = (item.rating.toDoubleOrNull() ?: 0.0) >= 7.0,
                                                onClick = { openMediaWithBackdrop(item) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }
                            }

                            if (hallReleasedItems.isNotEmpty()) {
                                item(key = "home_hall_released_shelf", contentType = "poster_shelf") {
                                    SectionHeaderRow(
                                        title = "Hall Released",
                                        subtitle = "Latest theatre & hall print releases",
                                        actionLabel = seeAllText,
                                        onActionClick = {
                                            onOpenSection("Hall Released", "", hallReleasedItems)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(7.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(
                                            hallReleasedItems,
                                            key = { idx, item -> "hall_${item.source}_${item.id}_$idx" },
                                            contentType = { _, _ -> "poster_card" }
                                        ) { _, item ->
                                            PosterCard(
                                                item = item,
                                                showNewBadge = item.releaseYearRank() >= 2026,
                                                onClick = { openMediaWithBackdrop(item) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(13.dp))
                                }
                            }

                            effectiveSectionOrder
                                .filterNot { key ->
                                    // Keep ALL previous CineNova shelves (Recommended, Top Rated, Spotlight, Anime, Trending, Genres, Curated, Popular)!
                                    // Only skip exact duplicate Coming Soon & Latest Releases already placed above.
                                    (movieBoxHomeSections.isNotEmpty() && key == "upcoming") ||
                                        (newReleases2026.isNotEmpty() && key == "new2026") ||
                                        key == "trending_movies" ||
                                        key == "trending_series"
                                }
                                .forEach { sectionKey ->
                                when (sectionKey) {
                                    "featured" -> {
                                        val pinnedShelf = remoteConfig?.pinnedShelfItems.orEmpty()
                                        if (pinnedShelf.isNotEmpty()) {
                                            item(key = "admin_featured_shelf") {
                                                val shelfTitle = remoteConfig?.featuredShelfTitle
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?: "Featured Picks"
                                                SectionHeaderRow(
                                                    title = shelfTitle,
                                                    subtitle = "Handpicked for you",
                                                    actionLabel = seeAllText,
                                                    onActionClick = {
                                                        onOpenSection(shelfTitle, "", pinnedShelf)
                                                    }
                                                )
                                                Spacer(modifier = Modifier.height(7.dp))
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    itemsIndexed(
                                                        pinnedShelf,
                                                        key = { idx, item -> "pin_${item.source}_${item.id}_$idx" }
                                                    ) { _, item ->
                                                        PosterCard(
                                                            item = item,
                                                            highlightRating = item.rating.isNotBlank(),
                                                            onClick = { openMediaWithBackdrop(item) }
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(14.dp))
                                            }
                                        }
                                    }

                                    "sports" -> if (feed.sportsMatches.isNotEmpty()) {
                                        item(key = "live_sports_shelf") {
                                            SectionHeaderRow(
                                                title = stringResource(R.string.live_sports),
                                                subtitle = "Cricket, Football, WWE & Sports TV",
                                                actionLabel = seeAllText,
                                                onActionClick = { onSelectTab("Live Sports") }
                                            )
                                            Spacer(modifier = Modifier.height(7.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                items(feed.sportsMatches.distinctBy { it.id }.take(10), key = { it.id }) { match ->
                                                    SportsMatchCard(match = match, onClick = { onSportsClick(match) })
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "new2026" -> if (newReleases2026.isNotEmpty()) {
                                        item(key = "new_releases_2026_shelf", contentType = "poster_shelf") {
                                            SectionHeaderRow(
                                                title = "New Releases 2026",
                                                subtitle = "Fresh cinema movies & series",
                                                actionLabel = seeAllText,
                                                onActionClick = {
                                                    onOpenSection("New Releases 2026", "genre:new2026", newReleases2026)
                                                }
                                            )
                                            Spacer(modifier = Modifier.height(7.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    newReleases2026,
                                                    key = { idx, item -> "nr26_${item.source}_${item.id}_$idx" },
                                                    contentType = { _, _ -> "poster_card" }
                                                ) { _, item ->
                                                    PosterCard(
                                                        item = item,
                                                        showNewBadge = item.year == "2026" || homeState.updates24h.any { it.id == item.id },
                                                        onClick = { openMediaWithBackdrop(item) }
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "trending_movies" -> if (trendingMovies.isNotEmpty() || homeState.isSubTabMoviesLoading) {
                                        item(key = "trending_movies_ranked", contentType = "poster_shelf") {
                                            SectionHeaderRow(
                                                title = stringResource(R.string.trending_movies),
                                                subtitle = "Most watched right now",
                                                actionLabel = seeAllText,
                                                onActionClick = { onSelectTab("Movies") }
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            ModernSubFilterRow(
                                                tabs = MovieSubTabs,
                                                selected = selectedMovieSubTab,
                                                onSelect = onSelectMovieSubTab
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            if (homeState.isSubTabMoviesLoading) {
                                                ProvideCinemaShimmer { ShimmerPosterRow() }
                                            } else if (trendingMovies.isEmpty()) {
                                                Text(
                                                    text = "No titles available for $selectedMovieSubTab right now.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                                )
                                            } else {
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    itemsIndexed(
                                                        trendingMovies,
                                                        key = { idx, item -> "tm_${selectedMovieSubTab}_${item.id}_$idx" },
                                                        contentType = { _, _ -> "poster_card" }
                                                    ) { idx, item ->
                                                        PosterCard(
                                                            item = item,
                                                            rankNumber = idx + 1,
                                                            onClick = { openMediaWithBackdrop(item) }
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "recommended" -> if (recommendedForYou.size >= 3) {
                                        item(key = "recommended_for_you", contentType = "poster_shelf") {
                                            SectionHeaderRow(
                                                title = "Recommended For You",
                                                subtitle = if (hasTasteHistory) {
                                                    "Movies & hot hits tailored to your taste"
                                                } else {
                                                    "Hot trending movies & dual-server picks"
                                                },
                                                actionLabel = seeAllText,
                                                onActionClick = {
                                                    onOpenSection("Recommended For You", "", recommendedForYou)
                                                }
                                            )
                                            Spacer(modifier = Modifier.height(7.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    recommendedForYou,
                                                    key = { idx, item -> "rec_${item.source}_${item.id}_$idx" },
                                                    contentType = { _, _ -> "poster_card" }
                                                ) { _, item ->
                                                    PosterCard(
                                                        item = item,
                                                        showNewBadge = item.year == "2026",
                                                        highlightRating = (item.rating.toDoubleOrNull() ?: 0.0) >= 7.0,
                                                        onClick = { openMediaWithBackdrop(item) }
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "top_rated" -> if (topRatedMasterpieces.size >= 3) {
                                        item(key = "top_rated_masterpieces", contentType = "poster_shelf") {
                                            SectionHeaderRow(
                                                title = "Top Rated Masterpieces",
                                                subtitle = "Critically acclaimed • IMDb 7.2+",
                                                actionLabel = seeAllText,
                                                onActionClick = {
                                                    onOpenSection("Top Rated Masterpieces", "", topRatedMasterpieces)
                                                }
                                            )
                                            Spacer(modifier = Modifier.height(7.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    topRatedMasterpieces,
                                                    key = { idx, item -> "trm_${item.source}_${item.id}_$idx" },
                                                    contentType = { _, _ -> "poster_card" }
                                                ) { _, item ->
                                                    PosterCard(
                                                        item = item,
                                                        highlightRating = true,
                                                        onClick = { openMediaWithBackdrop(item) }
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "trending_series" -> if (trendingSeries.isNotEmpty() || homeState.isSubTabSeriesLoading) {
                                        item(key = "trending_series_ranked", contentType = "poster_shelf") {
                                            SectionHeaderRow(
                                                title = stringResource(R.string.trending_series),
                                                subtitle = "Binge-worthy shows, dramas & anime",
                                                actionLabel = seeAllText,
                                                onActionClick = { onSelectTab("Series") }
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            ModernSubFilterRow(
                                                tabs = SeriesSubTabs,
                                                selected = selectedSeriesSubTab,
                                                onSelect = onSelectSeriesSubTab
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            if (homeState.isSubTabSeriesLoading) {
                                                ProvideCinemaShimmer { ShimmerPosterRow() }
                                            } else if (trendingSeries.isEmpty()) {
                                                Text(
                                                    text = "No titles available for $selectedSeriesSubTab right now.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary,
                                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                                )
                                            } else {
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    itemsIndexed(
                                                        trendingSeries,
                                                        key = { idx, item -> "ts_${selectedSeriesSubTab}_${item.id}_$idx" },
                                                        contentType = { _, _ -> "poster_card" }
                                                    ) { idx, item ->
                                                        PosterCard(
                                                            item = item,
                                                            rankNumber = idx + 1,
                                                            onClick = { openMediaWithBackdrop(item) }
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "spotlight" -> if (editorialSpotlightItem != null) {
                                        item(key = "editorial_mid_spotlight") {
                                            val spotDocId = sanitizeLocalDocId(editorialSpotlightItem.id, editorialSpotlightItem.title)
                                            val spotSaved = watchlistIds.contains(editorialSpotlightItem.id) || watchlistIds.contains(spotDocId)
                                            EditorialSpotlightCard(
                                                item = editorialSpotlightItem,
                                                inWatchlist = spotSaved,
                                                onPlayClick = { openMediaWithBackdrop(editorialSpotlightItem) },
                                                onToggleWatchlist = { onToggleWatchlist(editorialSpotlightItem) }
                                            )
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "anime" -> if (animeShowcaseItems.size >= 3) {
                                        item(key = "top_anime_showcase", contentType = "poster_shelf") {
                                            SectionHeaderRow(
                                                title = "Top Anime Hits",
                                                subtitle = "Popular Japanese & dubbed anime",
                                                actionLabel = seeAllText,
                                                onActionClick = { onSelectTab("Anime") }
                                            )
                                            Spacer(modifier = Modifier.height(7.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    animeShowcaseItems,
                                                    key = { idx, item -> "anm_${item.source}_${item.id}_$idx" },
                                                    contentType = { _, _ -> "poster_card" }
                                                ) { _, item ->
                                                    PosterCard(
                                                        item = item,
                                                        highlightRating = item.rating.isNotBlank(),
                                                        onClick = { openMediaWithBackdrop(item) }
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "genres" -> item(key = "moviebox_categories_strip") {
                                        SectionHeaderRow(
                                            title = stringResource(R.string.browse_genres),
                                            actionLabel = seeAllText,
                                            onActionClick = onOpenSearch
                                        )
                                        Spacer(modifier = Modifier.height(7.dp))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            item {
                                                CategoryBannerChip(
                                                    label = "Bangla Natok",
                                                    previewImageUrl = genrePreviewsMap["natok"],
                                                    accentColors = listOf(Color(0xFF104B49), Color(0xFF0A2431)),
                                                    onClick = { onSelectTab("Natok") }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Songs & Music",
                                                    previewImageUrl = genrePreviewsMap["music"],
                                                    accentColors = listOf(Color(0xFF3E2672), Color(0xFF131D42)),
                                                    onClick = { onSelectTab("Music") }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Bengali Cinema",
                                                    previewImageUrl = genrePreviewsMap["bengali"],
                                                    accentColors = listOf(Color(0xFF174393), Color(0xFF0C1D3E)),
                                                    onClick = { onOpenSection("Bengali & Kolkata Cinema", "genre:bengali", emptyList()) }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Bollywood",
                                                    previewImageUrl = genrePreviewsMap["bollywood"],
                                                    accentColors = listOf(Color(0xFF5D3422), Color(0xFF1E1A32)),
                                                    onClick = { onOpenSection("Bollywood Blockbusters", "genre:bollywood", emptyList()) }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Action & Sci-Fi",
                                                    previewImageUrl = genrePreviewsMap["action"],
                                                    accentColors = listOf(Color(0xFF12466F), Color(0xFF0D1D3B)),
                                                    onClick = { onOpenSection("Action & Sci-Fi", "genre:action", emptyList()) }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Horror",
                                                    previewImageUrl = genrePreviewsMap["horror"],
                                                    accentColors = listOf(Color(0xFF3B1B3A), Color(0xFF131325)),
                                                    onClick = { onOpenSection("Horror & Supernatural", "genre:horror", emptyList()) }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Thriller",
                                                    previewImageUrl = genrePreviewsMap["thriller"],
                                                    accentColors = listOf(Color(0xFF1C365C), Color(0xFF0D1528)),
                                                    onClick = { onOpenSection("Thriller & Crime", "genre:thriller", emptyList()) }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Romance",
                                                    previewImageUrl = genrePreviewsMap["romance"],
                                                    accentColors = listOf(Color(0xFF4F2359), Color(0xFF1A1835)),
                                                    onClick = { onOpenSection("Romance & Comedy", "genre:romance", emptyList()) }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "K-Drama",
                                                    previewImageUrl = genrePreviewsMap["kdrama"],
                                                    accentColors = listOf(Color(0xFF233978), Color(0xFF101A36)),
                                                    onClick = { onSelectTab("Dramas") }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Top Anime",
                                                    previewImageUrl = animeShowcaseItems.firstOrNull { it.posterUrl.isNotBlank() }?.posterUrl
                                                        ?: genrePreviewsMap["anime"],
                                                    accentColors = listOf(Color(0xFF1B5279), Color(0xFF0F203B)),
                                                    onClick = { onSelectTab("Anime") }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Binge Series",
                                                    previewImageUrl = genrePreviewsMap["series"],
                                                    accentColors = listOf(Color(0xFF20386B), Color(0xFF0E1832)),
                                                    onClick = { onSelectTab("Series") }
                                                )
                                            }
                                            item {
                                                CategoryBannerChip(
                                                    label = "Explore All",
                                                    previewImageUrl = null,
                                                    accentColors = listOf(Color(0xFFC6242E), Color(0xFF1F1116)),
                                                    onClick = onOpenSearch
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(14.dp))
                                    }

                                    "sponsor" -> if (activeSponsorConfig != null) {
                                        item(key = "remote_sponsor_promo") {
                                            RemoteSponsorPromoCard(config = activeSponsorConfig)
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "curated" -> {
                                        itemsIndexed(
                                            combinedHomeSections,
                                            key = { idx, section -> "sec_${section.id}_$idx" },
                                            contentType = { _, _ -> "poster_shelf" }
                                        ) { _, section ->
                                            val sectionSubtitle = when (section.id) {
                                                "curated_4k_uhd" -> "True 2160p 4K UHD & Dual Audio"
                                                "curated_kdrama" -> "Acclaimed Korean & Asian series"
                                                "curated_bengali" -> "Bangla & Kolkata cinema hits"
                                                "curated_bollywood" -> "Popular Hindi blockbusters"
                                                "curated_music" -> "Direct HD songs • Screen-off audio ready"
                                                "curated_action" -> "High-octane action & sci-fi"
                                                "curated_thriller" -> "Edge-of-your-seat suspense & crime"
                                                "curated_horror" -> "Dark supernatural & horror picks"
                                                "curated_romance" -> "Feel-good romance & comedy"
                                                else -> null
                                            }
                                            SectionHeaderRow(
                                                title = section.title,
                                                subtitle = sectionSubtitle,
                                                actionLabel = seeAllText,
                                                onActionClick = {
                                                    if (section.id == "curated_music") {
                                                        onSelectTab("Music")
                                                    } else {
                                                        onOpenSection(section.title, section.categoryPath, section.items)
                                                    }
                                                }
                                            )
                                            Spacer(modifier = Modifier.height(7.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    section.items.take(18),
                                                    key = { idx, item -> "${section.id}_${item.id}_$idx" },
                                                    contentType = { _, _ -> "poster_card" }
                                                ) { idx, item ->
                                                    PosterCard(
                                                        item = item,
                                                        rankNumber = if (section.isRanked && idx < 10) idx + 1 else null,
                                                        onClick = { openMediaWithBackdrop(item) }
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "upcoming" -> if (cleanUpcomingItems.isNotEmpty()) {
                                        item(key = "coming_soon_shelf", contentType = "upcoming_shelf") {
                                            SectionHeaderRow(
                                                title = stringResource(R.string.coming_soon),
                                                actionLabel = seeAllText,
                                                onActionClick = { onSelectTab("Upcoming") }
                                            )
                                            Spacer(modifier = Modifier.height(7.dp))
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(
                                                    cleanUpcomingItems.take(12),
                                                    key = { idx, item -> "up_${item.id}_$idx" },
                                                    contentType = { _, _ -> "upcoming_card" }
                                                ) { _, item ->
                                                    val docId = sanitizeLocalDocId(item.id, item.title)
                                                    UpcomingReleaseCard(
                                                        item = item,
                                                        isReminded = reminderIds.contains(item.id) || reminderIds.contains(docId),
                                                        onToggleReminder = { onToggleReminder(item) },
                                                        onClick = { openMediaWithBackdrop(item) }
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(14.dp))
                                        }
                                    }

                                    "popular" -> {
                                        if (popularShelfItems.size >= 3) {
                                            item(key = "most_trending_header", contentType = "poster_shelf") {
                                                val popularTitle = stringResource(R.string.most_popular)
                                                SectionHeaderRow(
                                                    title = popularTitle,
                                                    subtitle = "Fan-favorite hits & binge picks",
                                                    actionLabel = seeAllText,
                                                    onActionClick = {
                                                        onOpenSection(popularTitle, "", popularShelfItems)
                                                    }
                                                )
                                                Spacer(modifier = Modifier.height(7.dp))
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    itemsIndexed(
                                                        popularShelfItems,
                                                        key = { idx, media -> "pop_shelf_${media.source}_${media.id}_$idx" },
                                                        contentType = { _, _ -> "poster_card" }
                                                    ) { _, media ->
                                                        PosterCard(
                                                            item = media,
                                                            onClick = { openMediaWithBackdrop(media) }
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(14.dp))
                                            }
                                        }

                                        if (extraDiscoverGrid.isNotEmpty()) {
                                            item(key = "more_discover_header", contentType = "section_header") {
                                                SectionHeaderRow(
                                                    title = "More Movies & Shows",
                                                    subtitle = "${extraDiscoverGrid.size} fresh picks loaded"
                                                )
                                                Spacer(modifier = Modifier.height(8.dp))
                                            }
                                            itemsIndexed(
                                                discoverGridRows,
                                                key = { idx, row -> "pop_more_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                                contentType = { _, _ -> "poster_grid_row" }
                                            ) { _, rowItems ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    rowItems.forEach { media ->
                                                        PosterCard(
                                                            item = media,
                                                            onClick = { openMediaWithBackdrop(media) },
                                                            cardWidth = null,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                    }
                                                    repeat(gridColumns - rowItems.size) {
                                                        Spacer(modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (homeState.canLoadMoreDiscover) {
                                item(key = "home_discover_load_more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = ObsidianCard,
                                            border = BorderStroke(0.9.dp, GlassHairline),
                                            onClick = {
                                                if (!homeState.isLoadingDiscoverMore) onLoadMoreHomeDiscover()
                                            },
                                            modifier = Modifier.tvFocusHighlight(CircleShape)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                if (homeState.isLoadingDiscoverMore) {
                                                    CircularProgressIndicator(
                                                        color = PureWhite,
                                                        strokeWidth = 2.dp,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Text(
                                                        text = "Loading more…",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = TextPrimary
                                                    )
                                                } else {
                                                    Text(
                                                        text = "Load More Movies & Shows",
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                        color = PureWhite
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Tasteful Glassmorphism Telegram Channel Join Card at bottom of Home feed
                            if (!preferences.hideTelegramWelcomePopup) {
                            item(key = "home_telegram_community_card") {
                                val telegramUrl = remoteConfig?.supportUrl?.takeIf { it.isNotBlank() }
                                    ?: "https://t.me/cinenovaofficiall"
                                val telegramBlue = Color(0xFF2AABEE)
                                val tgShape = RoundedCornerShape(18.dp)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp)
                                        .shadow(
                                            elevation = 6.dp,
                                            shape = tgShape,
                                            ambientColor = Color.Black,
                                            spotColor = Color(0xFF0A1636)
                                        )
                                        .clip(tgShape)
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    Color(0xFF172748),
                                                    Color(0xFF0F182D)
                                                )
                                            )
                                        )
                                        .border(
                                            width = 0.85.dp,
                                            brush = Brush.linearGradient(
                                                listOf(
                                                    telegramBlue.copy(alpha = 0.52f),
                                                    Color.White.copy(alpha = 0.14f)
                                                )
                                            ),
                                            shape = tgShape
                                        )
                                        .tvFocusHighlight(tgShape, PureWhite)
                                        .cinemaClickable(shape = tgShape, pressedScale = 0.97f) {
                                            openExternalHttpsUrl(context, telegramUrl)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                        .testTag("home_telegram_join_card")
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(Color(0xFF39C0FF), Color(0xFF1E88C9))
                                                    )
                                                )
                                                .border(0.8.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                                contentDescription = "Telegram",
                                                tint = PureWhite,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Join Our Telegram",
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp
                                                ),
                                                color = PureWhite,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Updates & new releases • @cinenovaofficiall",
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                                color = TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(telegramBlue)
                                                .padding(horizontal = 14.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                text = "Join",
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 12.sp
                                                ),
                                                color = PureWhite
                                            )
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
            }
        }
        }

        FloatingHomeTopBar(
            listState = listState,
            isFullHomeWithHero = isFullHomeWithHero,
            successFeed = successFeed,
            tabs = visibleTopTabs,
            selectedTab = homeState.selectedTab,
            source = preferences.source,
            isTvDevice = isTvDevice,
            categoryBarFocusRequester = categoryBarFocusRequester,
            firstContentFocusRequester = firstContentFocusRequester,
            canJumpDownToContent = canJumpDownToContent,
            onCycleSource = onCycleSource,
            onOpenSearch = onOpenSearch,
            onSelectTab = handleSelectTab,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        TelegramWelcomePopup(
            telegramUrl = remoteConfig?.supportUrl?.takeIf { it.isNotBlank() }
                ?: "https://t.me/cinenovaofficiall",
            isTvDevice = isTvDevice,
            hideForever = preferences.hideTelegramWelcomePopup,
            onSetHideForever = onSetHideTelegramWelcome,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    if (showAdultPinUnlockDialog) {
        AdultPinUnlockDialog(
            onUnlocked = {
                showAdultPinUnlockDialog = false
                onSelectTab("18+")
            },
            onDismiss = { showAdultPinUnlockDialog = false }
        )
    }

    if (showAllContinueSheet && history.isNotEmpty()) {
        ContinueWatchingAllSheet(
            history = history,
            onDismiss = { showAllContinueSheet = false },
            onResume = { entry ->
                showAllContinueSheet = false
                onResumeHistory(entry)
            },
            onRemove = onRemoveHistory
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FloatingHomeTopBar(
    listState: LazyListState,
    isFullHomeWithHero: Boolean,
    successFeed: HomeFeed?,
    tabs: List<Pair<String, Int>>,
    selectedTab: String,
    source: ContentSource,
    isTvDevice: Boolean,
    categoryBarFocusRequester: FocusRequester,
    firstContentFocusRequester: FocusRequester,
    canJumpDownToContent: Boolean,
    onCycleSource: (ContentSource) -> Unit,
    onOpenSearch: () -> Unit,
    onSelectTab: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isScrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 72 }
    }
    val showSolidHeader = !isFullHomeWithHero || isScrolled

    val searchPillShape = RoundedCornerShape(19.dp)
    val tabChipShape = RoundedCornerShape(50)
    val solidHeaderBrush = remember {
        Brush.verticalGradient(
            listOf(
                MidnightGlowTop.copy(alpha = 0.97f),
                ObsidianBackground.copy(alpha = 0.97f)
            )
        )
    }
    val transparentHeaderBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to MidnightGlowTop.copy(alpha = 0.94f),
                0.75f to ObsidianBackground.copy(alpha = 0.86f),
                1.0f to Color.Transparent
            )
        )
    }
    val headerBgModifier = Modifier.background(if (showSolidHeader) solidHeaderBrush else transparentHeaderBrush)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(headerBgModifier)
            .statusBarsPadding()
            .padding(top = 4.dp, bottom = 5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Minimal Editorial Brand Mark
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .testTag("source_switcher_chip"),
                contentAlignment = Alignment.Center
            ) {
                CineNovaBrandMark(
                    size = 30.dp,
                    cornerRadius = 9.dp
                )
            }

            // Sleek Midnight Sapphire frosted search pill with compact CinemaRed search orb
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .focusProperties {
                        down = categoryBarFocusRequester
                        if (isTvDevice) {
                            up = FocusRequester.Cancel
                        }
                    }
                    .tvFocusHighlight(searchPillShape, PureWhite)
                    .cinemaClickable(shape = searchPillShape, pressedScale = 0.985f, onClick = onOpenSearch)
                    .clip(searchPillShape)
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF1F2B47),
                                Color(0xFF131B30)
                            )
                        ),
                        shape = searchPillShape
                    )
                    .border(
                        width = 0.85.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.24f),
                                Color.White.copy(alpha = 0.06f)
                            )
                        ),
                        shape = searchPillShape
                    )
                    .testTag("home_search_button"),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 11.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(25.dp)
                            .clip(CircleShape)
                            .background(CinemaRed),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.search_action),
                            tint = PureWhite,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Compact frosted pill category rail so 5+ tabs fit cleanly without cramping the screen
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(
                tabs,
                key = { _, pair -> pair.first },
                contentType = { _, _ -> "home_tab_chip" }
            ) { idx, (tabKey, labelRes) ->
                val selected = selectedTab == tabKey
                val isAdultTab = tabKey == "18+"
                val label = stringResource(labelRes)
                val isAnchorTab = selected || (tabs.none { it.first == selectedTab } && idx == 0)
                val chipBg = if (selected) PureWhite else Color(0xFF17223B)
                val chipContent = if (selected) Color(0xFF0A1122) else PureWhite.copy(alpha = 0.90f)
                Row(
                    modifier = Modifier
                        .then(if (isAnchorTab) Modifier.focusRequester(categoryBarFocusRequester) else Modifier)
                        .focusProperties {
                            if (canJumpDownToContent) {
                                down = firstContentFocusRequester
                            }
                        }
                        .tvFocusHighlight(tabChipShape, PureWhite)
                        .cinemaClickable(shape = tabChipShape, pressedScale = 0.94f) {
                            onSelectTab(tabKey)
                        }
                        .clip(tabChipShape)
                        .background(color = chipBg, shape = tabChipShape)
                        .border(
                            width = if (selected) 0.9.dp else 0.7.dp,
                            color = if (selected) PureWhite else Color.White.copy(alpha = 0.16f),
                            shape = tabChipShape
                        )
                        .padding(horizontal = 9.5.dp, vertical = 4.5.dp)
                        .testTag("home_tab_${tabKey.lowercase().replace(" ", "_")}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (isAdultTab) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(CinemaRed)
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = if (selected) 11.5.sp else 11.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.sp
                        ),
                        color = chipContent,
                        maxLines = 1
                    )
                }
            }
        }

        if (showSolidHeader) {
            Spacer(modifier = Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.6.dp)
                    .background(Color.White.copy(alpha = 0.08f))
            )
        }
    }
}

private val TASTE_KEYWORDS = listOf(
    "bengali", "bangla", "hindi", "bollywood", "south", "tamil", "telugu",
    "action", "thriller", "horror", "romance", "comedy", "crime", "anime", "drama", "sci-fi"
)

/**
 * Scores unwatched movie-first recommendations from MovieBox & MovieLinkBD using the user's
 * watch history and watchlist types/keywords, while ensuring dual-server variety and avoiding
 * repeating the top posters immediately above.
 */
private fun buildRecommendedHomeMovies(
    candidates: List<MediaItem>,
    history: List<WatchHistoryItem>,
    watchlist: List<WatchlistItem>,
    alreadyShownLeadTitles: Set<String>
): List<MediaItem> {
    val watchedIds = (history.map { it.contentId } + history.map { it.id }).toSet()
    val watchedTitles = history.map { it.title.lowercase().trim() }.toSet()
    val preferredMediaTypes = (history.take(12).map { it.mediaType } + watchlist.take(12).map { it.mediaType }).toSet()
    val tasteBlob = buildString {
        history.take(12).forEach { append(' ').append(it.title.lowercase()) }
        watchlist.take(12).forEach {
            append(' ').append(it.title.lowercase()).append(' ').append(it.languageBadge.lowercase())
        }
    }
    val preferredKeywords = TASTE_KEYWORDS.filter { tasteBlob.contains(it) }

    val scored = candidates
        .asSequence()
        .filter {
            it.posterUrl.isNotBlank() &&
                !it.source.equals("youtube", ignoreCase = true) &&
                it.genres.none { g -> g.equals("music", ignoreCase = true) }
        }
        .filterNot { it.id in watchedIds || it.title.lowercase().trim() in watchedTitles }
        .filterNot { it.title.lowercase().trim() in alreadyShownLeadTitles }
        .distinctBy { it.title.lowercase().trim() }
        .map { item ->
            val text = "${item.title} ${item.languageBadge} ${item.country} ${item.genres.joinToString(" ")}".lowercase()
            var score = 0
            if (item.mediaType == MediaCategoryType.MOVIE) score += 16
            if (item.mediaType.wireValue in preferredMediaTypes) score += 14
            if (preferredKeywords.any { text.contains(it) }) score += 26
            when (item.year) {
                "2026" -> score += 22
                "2025" -> score += 14
                "2024" -> score += 6
            }
            val rating = item.rating.toDoubleOrNull() ?: 0.0
            if (rating >= 7.5) score += 18 else if (rating >= 6.8) score += 10
            if (item.source.equals("movielinkbd", ignoreCase = true)) score += 12
            if (!item.title.contains("[CAM]", ignoreCase = true)) score += 10
            item to score
        }
        .sortedByDescending { it.second }
        .map { it.first }
        .toList()

    val mbRecs = scored.filterNot { it.source.equals("movielinkbd", ignoreCase = true) }
    val mlbdRecs = scored.filter { it.source.equals("movielinkbd", ignoreCase = true) }
    return buildList {
        val maxLen = maxOf(mbRecs.size, mlbdRecs.size)
        for (i in 0 until maxLen) {
            if (i < mbRecs.size) add(mbRecs[i])
            if (i < mlbdRecs.size) add(mlbdRecs[i])
        }
    }.take(16)
}

private val YEAR_EXTRACT_REGEX = Regex("""(20\d{2})""")

private fun MediaItem.releaseYearRank(): Int {
    val fromField = YEAR_EXTRACT_REGEX.find(year)?.groupValues?.getOrNull(1)?.toIntOrNull()
    if (fromField != null) return fromField
    return YEAR_EXTRACT_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
}

private fun WatchHistoryItem.isSeriesEntry(): Boolean =
    mediaType != MediaCategoryType.MOVIE.wireValue || season > 1 || episode > 1

private fun formatRemainingTimeLabel(entry: WatchHistoryItem): String {
    val duration = entry.durationMs
    val position = entry.positionMs.coerceAtLeast(0L)
    if (duration > 30_000L && position > 0L) {
        val remainingMs = (duration - position).coerceAtLeast(0L)
        if (remainingMs < 60_000L) return "Almost done"
        val totalMinutes = ((remainingMs + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours > 0 && minutes > 0 -> "${hours}h ${minutes}m left"
            hours > 0 -> "${hours}h left"
            else -> "${minutes}m left"
        }
    }
    return if (position > 5_000L) {
        "At ${formatPlayerTime(position)}"
    } else {
        "Start watching"
    }
}

private fun formatContinueMetaLine(entry: WatchHistoryItem): String {
    val remaining = formatRemainingTimeLabel(entry)
    return if (entry.isSeriesEntry()) {
        "S${entry.season.coerceAtLeast(1)} E${entry.episode.coerceAtLeast(1)} • $remaining"
    } else {
        remaining
    }
}

@Composable
private fun ContinueWatchingDock(
    history: List<WatchHistoryItem>,
    isTvDevice: Boolean,
    onResume: (WatchHistoryItem) -> Unit,
    onRemove: (String) -> Unit = {},
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latest = history.firstOrNull() ?: return
    val dockShape = RoundedCornerShape(18.dp)
    val dockBg = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xFF172340),
                Color(0xFF0E162A)
            )
        )
    }
    val dockBorder = remember {
        Brush.linearGradient(
            listOf(
                CinemaRed.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.16f),
                ElectricCyan.copy(alpha = 0.30f)
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .shadow(
                elevation = 8.dp,
                shape = dockShape,
                ambientColor = Color.Black,
                spotColor = Color(0xFF0F2557)
            )
            .clip(dockShape)
            .background(dockBg, dockShape)
            .border(0.9.dp, dockBorder, dockShape)
            .padding(top = 10.dp, bottom = 12.dp)
            .testTag("continue_watching_dock")
    ) {
        // Distinct dock micro-header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        Brush.verticalGradient(listOf(ElectricCyan, CinemaRed))
                    )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Continue Watching",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = SoraFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    letterSpacing = 0.2.sp
                ),
                color = PureWhite,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            if (!isTvDevice && history.size > 1) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .clickable(onClick = onOpenAll)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("continue_watching_all_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "All (${history.size})",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp
                        ),
                        color = ElectricCyan
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "View all continue watching",
                        tint = ElectricCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (isTvDevice) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(
                    history.take(15),
                    key = { idx, entry -> "cw_${entry.id}_$idx" },
                    contentType = { _, _ -> "continue_card" }
                ) { _, entry ->
                    ContinueWatchingCompactCard(
                        entry = entry,
                        onClick = { onResume(entry) },
                        onRemove = { onRemove(entry.id) },
                        modifier = Modifier.width(256.dp)
                    )
                }
            }
        } else {
            // Sleek single-line Resume Mini-Bar for the most recently watched title
            ContinueWatchingMiniBarRow(
                entry = latest,
                onClick = { onResume(latest) },
                onRemove = { onRemove(latest.id) },
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}

@Composable
private fun ContinueWatchingMiniBarRow(
    entry: WatchHistoryItem,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val progress = entry.progressFraction.coerceIn(0f, 1f)
    val metaLine = remember(entry.positionMs, entry.durationMs, entry.season, entry.episode, entry.mediaType) {
        formatContinueMetaLine(entry)
    }
    val rowShape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .tvFocusHighlight(rowShape, PureWhite)
            .cinemaClickable(shape = rowShape, pressedScale = 0.98f, onClick = onClick)
            .clip(rowShape)
            .background(Color(0xFF0A1122).copy(alpha = 0.58f), rowShape)
            .border(0.6.dp, Color.White.copy(alpha = 0.10f), rowShape)
            .padding(start = 7.dp, top = 7.dp, bottom = 7.dp, end = 6.dp)
            .testTag("continue_watching_card_${entry.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(92.dp)
                .height(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ObsidianSurfaceVariant)
                .border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
        ) {
            CinedorPosterImage(
                primaryUrl = entry.posterUrl,
                fallbackUrl = entry.posterUrl,
                title = entry.title,
                targetWidthPx = 280,
                targetHeightPx = 164,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f))
                        )
                    )
            )
            // Micro progress strip on thumbnail bottom
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceAtLeast(0.06f))
                        .height(2.5.dp)
                        .background(Brush.horizontalGradient(listOf(CinemaRed, ElectricCyan)))
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = SoraFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    lineHeight = 16.5.sp
                ),
                color = PureWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = metaLine,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = ElectricCyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceAtLeast(0.06f))
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brush.horizontalGradient(listOf(CinemaRed, ElectricCyan)))
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // 48dp touch target around 38dp glowing circular Play button
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .shadow(4.dp, CircleShape, spotColor = CinemaRed)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(ElectricCyan, CinemaRed)))
                    .border(0.9.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Resume ${entry.title}",
                    tint = PureWhite,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .tvFocusHighlight(CircleShape, PureWhite)
                    .clickable(onClick = onRemove)
                    .testTag("continue_watching_remove_${entry.id}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CinedorIcons.DeleteOutline,
                    contentDescription = "Remove ${entry.title} from watch history",
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchingCompactCard(
    entry: WatchHistoryItem,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val progress = entry.progressFraction.coerceIn(0f, 1f)
    val metaLine = remember(entry.positionMs, entry.durationMs, entry.season, entry.episode, entry.mediaType) {
        formatContinueMetaLine(entry)
    }
    val cardShape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .tvFocusHighlight(cardShape, PureWhite)
            .cinemaClickable(shape = cardShape, pressedScale = 0.97f, onClick = onClick)
            .clip(cardShape)
            .background(Color(0xFF0A1122).copy(alpha = 0.72f), cardShape)
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), cardShape)
            .padding(7.dp)
            .testTag("continue_watching_card_${entry.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(86.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(ObsidianSurfaceVariant)
        ) {
            CinedorPosterImage(
                primaryUrl = entry.posterUrl,
                fallbackUrl = entry.posterUrl,
                title = entry.title,
                targetWidthPx = 260,
                targetHeightPx = 156,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0xAA0A1020))
                    .border(0.7.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Resume ${entry.title}",
                    tint = PureWhite,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = SoraFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    lineHeight = 15.sp
                ),
                color = PureWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = metaLine,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = ElectricCyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceAtLeast(0.06f))
                        .height(3.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Brush.horizontalGradient(listOf(CinemaRed, ElectricCyan)))
                )
            }
        }
        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .tvFocusHighlight(CircleShape, PureWhite)
                    .clickable(onClick = onRemove)
                    .testTag("continue_watching_remove_${entry.id}"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CinedorIcons.DeleteOutline,
                    contentDescription = "Remove ${entry.title} from watch history",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContinueWatchingAllSheet(
    history: List<WatchHistoryItem>,
    onDismiss: () -> Unit,
    onResume: (WatchHistoryItem) -> Unit,
    onRemove: (String) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E1629),
        contentColor = PureWhite,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Brush.verticalGradient(listOf(ElectricCyan, CinemaRed)))
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Continue Watching",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = SoraFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = PureWhite
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${history.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(((history.size.coerceAtMost(6) * 76) + 12).dp)
            ) {
                itemsIndexed(
                    history.take(20),
                    key = { idx, entry -> "cw_sheet_${entry.id}_$idx" }
                ) { _, entry ->
                    ContinueWatchingMiniBarRow(
                        entry = entry,
                        onClick = { onResume(entry) },
                        onRemove = { onRemove(entry.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ModernSubFilterRow(
    tabs: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    firstItemFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(
            tabs,
            key = { _, tab -> tab },
            contentType = { _, _ -> "subfilter_chip" }
        ) { idx, tab ->
            val isSelected = selected == tab
            Box(
                modifier = Modifier
                    .then(
                        if (idx == 0 && firstItemFocusRequester != null) {
                            Modifier.focusRequester(firstItemFocusRequester)
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (upFocusRequester != null) {
                            Modifier.focusProperties { up = upFocusRequester }
                        } else {
                            Modifier
                        }
                    )
                    .tvFocusHighlight(CircleShape, PureWhite)
                    .cinemaClickable(shape = CircleShape, pressedScale = 0.94f) { onSelect(tab) }
                    .background(
                        brush = if (isSelected) {
                            Brush.verticalGradient(listOf(PureWhite, Color(0xFFE7EEFF)))
                        } else {
                            Brush.verticalGradient(listOf(Color(0xFF1A2542), Color(0xFF11192E)))
                        },
                        shape = CircleShape
                    )
                    .border(
                        width = if (isSelected) 0.dp else 0.75.dp,
                        brush = if (isSelected) {
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                        } else {
                            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f)))
                        },
                        shape = CircleShape
                    )
                    .padding(horizontal = 13.dp, vertical = 6.dp)
            ) {
                Text(
                    text = tab,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = com.example.ui.theme.SoraFontFamily,
                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 11.8.sp,
                        letterSpacing = 0.05.sp
                    ),
                    color = if (isSelected) OnPureWhite else PureWhite.copy(alpha = 0.84f)
                )
            }
        }
    }
}
