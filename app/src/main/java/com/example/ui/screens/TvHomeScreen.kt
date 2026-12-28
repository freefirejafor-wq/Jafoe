package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.data.model.currentDeviceDateIso
import com.example.data.model.canonicalBannerGroupKey
import com.example.data.model.deduplicateByCanonicalTitle
import com.example.data.model.extractReleaseYear
import com.example.data.model.hasExplicitReleaseDate
import com.example.data.model.isReleasedWithinDays
import com.example.data.model.isUnreleasedOrUpcoming
import com.example.data.model.releaseDateSortKey
import com.example.data.remote.RemoteAppConfig
import com.example.ui.components.ApiErrorOrKeyCard
import com.example.ui.components.CinedorPosterImage
import com.example.ui.components.OttPlatformsShelf
import com.example.ui.components.PosterCard
import com.example.ui.components.SportsMatchCard
import com.example.ui.components.UpcomingReleaseCard
import com.example.ui.components.formatPlayerTime
import com.example.ui.components.isLowRamHardware
import com.example.ui.components.safeDirectionalFocus
import com.example.ui.components.tvFocusHighlight
import com.example.ui.components.tvFocusableCard
import coil.Coil
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSoftRim
import com.example.ui.theme.MidnightCanvasDeep
import com.example.ui.theme.MidnightGlowCrimson
import com.example.ui.theme.MidnightGlowTop
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.CinedorIcons
import com.example.ui.viewmodel.HomeUiState
import com.example.ui.viewmodel.UiState

private val TvBaseTabs = listOf("All", "Bangla", "Movies", "Series", "Anime", "Dramas", "4K", "Natok", "Music", "18+", "Upcoming")
private val TV_4K_TITLE_REGEX = Regex("""(?i)\b(4k|2160p|uhd)\b""")
private val TvBanglaSubTabs = listOf("Bangla", "Natok", "Music")
private val TvMovieSubTabs = listOf("Cinema", "TOP Movies", "New Bengali", "Bollywood", "Hollywood", "South Indian")
private val TvSeriesSubTabs = listOf("Top Series", "Anime", "Asian Drama", "Indian Drama")
private val TvGridColumns = 6
private val TvFocusCyan = Color(0xFF00E5FF)
private val TvContinueCardShape = RoundedCornerShape(10.dp)
private val TvBadgeShape = RoundedCornerShape(6.dp)
private val TvThumbScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.55f to Color.Black.copy(alpha = 0.12f),
        1.0f to Color(0xCC070B16)
    )
)

private data class TvDerivedCacheKey(
    val feed: HomeFeed?,
    val curated: List<HomeSection>,
    val updates: List<MediaItem>,
    val pinned: List<MediaItem>
) {
    fun matches(other: TvDerivedCacheKey?): Boolean =
        other != null &&
            feed === other.feed &&
            curated === other.curated &&
            updates === other.updates &&
            pinned == other.pinned
}

private data class TvFilteredCacheKey(
    val items: List<MediaItem>,
    val tab: String
) {
    fun matches(other: TvFilteredCacheKey?): Boolean =
        other != null && items === other.items && tab == other.tab
}

private data class TvDiscoverCacheKey(
    val items: List<MediaItem>
) {
    fun matches(other: TvDiscoverCacheKey?): Boolean =
        other != null && items === other.items
}

private data class TvRecommendedCacheKey(
    val heroPool: List<MediaItem>,
    val history: List<WatchHistoryItem>,
    val watchlist: List<WatchlistItem>
) {
    fun matches(other: TvRecommendedCacheKey?): Boolean =
        other != null &&
            heroPool === other.heroPool &&
            history === other.history &&
            watchlist === other.watchlist
}

private data class TvActiveTabCacheKey(
    val movieSubActive: Boolean,
    val seriesSubActive: Boolean,
    val selectedTab: String,
    val movieSubTab: String,
    val seriesSubTab: String,
    val subTabMovies: List<MediaItem>,
    val subTabSeries: List<MediaItem>,
    val filteredItems: List<MediaItem>,
    val filteredTabItems: List<MediaItem>,
    val ultraHd4kItems: List<MediaItem>
) {
    fun matches(other: TvActiveTabCacheKey?): Boolean =
        other != null &&
            movieSubActive == other.movieSubActive &&
            seriesSubActive == other.seriesSubActive &&
            selectedTab == other.selectedTab &&
            movieSubTab == other.movieSubTab &&
            seriesSubTab == other.seriesSubTab &&
            subTabMovies === other.subTabMovies &&
            subTabSeries === other.subTabSeries &&
            filteredItems === other.filteredItems &&
            filteredTabItems === other.filteredTabItems &&
            ultraHd4kItems === other.ultraHd4kItems
}

private object TvHomeUiMemoryCache {
    @Volatile var derivedKey: TvDerivedCacheKey? = null
    @Volatile var derivedValue: TvHomeDerived? = null
    @Volatile var filteredKey: TvFilteredCacheKey? = null
    @Volatile var filteredValue: List<MediaItem> = emptyList()
    @Volatile var discoverKey: TvDiscoverCacheKey? = null
    @Volatile var discoverValue: List<MediaItem> = emptyList()
    @Volatile var recommendedKey: TvRecommendedCacheKey? = null
    @Volatile var recommendedValue: List<MediaItem> = emptyList()
    @Volatile var activeTabKey: TvActiveTabCacheKey? = null
    @Volatile var activeTabValue: List<MediaItem> = emptyList()
}

@Immutable
private data class TvHomeDerived(
    val isReady: Boolean = false,
    val heroPool: List<MediaItem> = emptyList(),
    val movieBoxHomeSections: List<HomeSection> = emptyList(),
    val extraServerSections: List<HomeSection> = emptyList(),
    val heroBanners: List<MediaItem> = emptyList(),
    val newReleases: List<MediaItem> = emptyList(),
    val kMoviesAndSeries: List<MediaItem> = emptyList(),
    val ultraHd4kItems: List<MediaItem> = emptyList(),
    val hallReleasedItems: List<MediaItem> = emptyList(),
    val trendingMovies: List<MediaItem> = emptyList(),
    val trendingSeries: List<MediaItem> = emptyList(),
    val banglaShelfItems: List<MediaItem> = emptyList(),
    val indianShelfItems: List<MediaItem> = emptyList(),
    val webSeriesShelfItems: List<MediaItem> = emptyList(),
    val topRated: List<MediaItem> = emptyList(),
    val animeItems: List<MediaItem> = emptyList(),
    val curatedSections: List<HomeSection> = emptyList(),
    val allSportsMatches: List<SportsMatch> = emptyList(),
    val tvUpcomingItems: List<MediaItem> = emptyList(),
    val catalogLookupById: Map<String, MediaItem> = emptyMap(),
    val catalogLookupByTitle: Map<String, MediaItem> = emptyMap()
) {
    companion object {
        val Empty = TvHomeDerived()
    }
}

private fun computeTvHomeDerived(
    successFeed: HomeFeed?,
    curatedShelves: List<HomeSection>,
    updates24h: List<MediaItem>,
    pinnedHeroItems: List<MediaItem>
): TvHomeDerived {
    if (successFeed == null && curatedShelves.isEmpty() && updates24h.isEmpty()) {
        return TvHomeDerived(isReady = false)
    }
    fun <T> safeSection(name: String, fallback: T, block: () -> T): T = try {
        block()
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        android.util.Log.e("TvHomeScreen", "Failed computing TV section '$name': ${t.javaClass.simpleName}: ${t.message}", t)
        fallback
    }

    val allFeedSections = successFeed?.sections.orEmpty()
    val allFeedItems = allFeedSections.flatMap { it.items }

    val heroPool = safeSection("heroPool", emptyList()) {
        if (successFeed == null) {
            emptyList()
        } else {
            val sections = allFeedSections.filterNot { it.isUpcoming }.flatMap { it.items }
            (successFeed.trendingItems + sections)
                .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                .deduplicateByCanonicalTitle()
        }
    }

    val movieBoxHomeSections = safeSection("movieBoxHomeSections", emptyList()) {
        allFeedSections
            .filter { sec ->
                !sec.isUpcoming &&
                    sec.items.size >= 3 &&
                    !sec.id.startsWith("yt_") &&
                    !sec.id.startsWith("movielinkbd:") &&
                    !sec.id.startsWith("hdhub4u:") &&
                    sec.items.firstOrNull()?.source.equals("moviebox", ignoreCase = true)
            }
            .distinctBy { it.title.lowercase().trim() }
    }

    val mbLowerTitles = movieBoxHomeSections.map { it.title.lowercase().trim() }.toSet()

    val extraServerSections = safeSection("extraServerSections", emptyList()) {
        allFeedSections
            .filter { sec ->
                !sec.isUpcoming &&
                    sec.items.size >= 3 &&
                    !sec.id.startsWith("yt_") &&
                    sec.id != "hd4u_4k_uhd" &&
                    !sec.title.contains("4k ultra hd", ignoreCase = true) &&
                    sec.title.lowercase().trim() !in mbLowerTitles &&
                    (sec.id.startsWith("movielinkbd:") || sec.id.startsWith("hdhub4u:") ||
                        !sec.items.firstOrNull()?.source.equals("moviebox", ignoreCase = true))
            }
            .distinctBy { it.title.lowercase().trim() }
    }

    val heroBanners = safeSection("heroBanners", emptyList()) {
        // One banner per series: all seasons and language dubs stay inside its detail page.
        val pinnedKeys = pinnedHeroItems.map { it.canonicalBannerGroupKey() }.toSet()
        val mbBanners = successFeed?.banners.orEmpty()
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .filter { it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank() }
            .distinctBy { it.canonicalBannerGroupKey() }
        val fallbackPool = (updates24h + heroPool)
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .filter { it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank() }
            .filterNot { it.canonicalBannerGroupKey() in pinnedKeys }
            .distinctBy { it.canonicalBannerGroupKey() }
        (pinnedHeroItems + mbBanners + fallbackPool)
            .distinctBy { it.canonicalBannerGroupKey() }
            .take(10)
            .ifEmpty {
                allFeedItems
                    .filter { it.posterUrl.isNotBlank() || it.backdropUrl.isNotBlank() }
                    .take(8)
            }
    }

    val todayIso = safeSection("todayIso", "") { currentDeviceDateIso() }
    val upcomingKeys = successFeed?.upcomingItems.orEmpty()
        .flatMap { listOf(it.id, it.title.lowercase().trim(), it.canonicalDedupeKey()) }
        .toSet()
    fun MediaItem.isCleanTvRelease(): Boolean =
        !isHallPrintRelease() &&
            (todayIso.isBlank() || !isUnreleasedOrUpcoming(upcomingKeys, todayIso)) &&
            !MainstreamRegionFilter.isForeignOrNicheSpam(this)

    val newReleases = safeSection("newReleases", emptyList()) {
        val curatedNew = curatedShelves
            .firstOrNull { it.id == "curated_new_2026" }?.items.orEmpty()
            .filter { it.isCleanTvRelease() }
        val cleanUpdates = updates24h.filter { it.isCleanTvRelease() }
        val cleanPool = heroPool.filter { it.isCleanTvRelease() }
        val allClean = (cleanUpdates + curatedNew + cleanPool).deduplicateByCanonicalTitle()

        val within7Days = allClean
            .filter { it.isReleasedWithinDays(7, todayIso) }
            .sortedByDescending { it.releaseDateSortKey() }
        val freshUndated24h = cleanUpdates
            .filter { !it.hasExplicitReleaseDate() && it.extractReleaseYear() >= (todayIso.take(4).toIntOrNull() ?: 2026) }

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

    val combinedSearchPool = updates24h + heroPool + allFeedItems

    val kMoviesAndSeries = safeSection("kMoviesAndSeries", emptyList()) {
        val curatedKdrama = curatedShelves.firstOrNull { it.id == "curated_kdrama" }?.items.orEmpty()
        (curatedKdrama + combinedSearchPool
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !it.isHallPrintRelease() && it.isKoreanMedia() })
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
            .deduplicateByCanonicalTitle()
            .take(18)
    }

    val ultraHd4kItems = safeSection("ultraHd4kItems", emptyList()) {
        val curated4k = curatedShelves.firstOrNull { it.id == "curated_4k_uhd" }?.items.orEmpty()
        val extra4k = combinedSearchPool.filter { item ->
            val q = item.qualityBadge.uppercase()
            item.hasResource && !CategoryPurityFilter.isAdultLeak(item) && !item.isHallPrintRelease() && (
                q.contains("4K") || q.contains("2160") || q.contains("UHD") ||
                    TV_4K_TITLE_REGEX.containsMatchIn(item.title)
                )
        }
        (curated4k + extra4k)
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || it.isHallPrintRelease() }
            .deduplicateByCanonicalTitle()
            .take(18)
    }

    val hallReleasedItems = safeSection("hallReleasedItems", emptyList()) {
        (updates24h + curatedShelves.flatMap { it.items } + heroPool + allFeedItems)
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && it.isHallPrintRelease() }
            .deduplicateByCanonicalTitle()
            .sortedByDescending { it.releaseDateSortKey() }
            .take(18)
    }

    val trendingOrdered = safeSection("trendingOrdered", emptyList()) {
        (successFeed?.trendingItems.orEmpty() + heroPool).deduplicateByCanonicalTitle()
    }
    val trendingMovies = safeSection("trendingMovies", emptyList()) {
        trendingOrdered.filter {
            it.mediaType == MediaCategoryType.MOVIE ||
                (it.mediaType != MediaCategoryType.SERIES &&
                    it.mediaType != MediaCategoryType.ANIME &&
                    it.mediaType != MediaCategoryType.DRAMA)
        }.ifEmpty { trendingOrdered }.take(16)
    }
    val trendingSeries = safeSection("trendingSeries", emptyList()) {
        trendingOrdered.filter {
            it.mediaType == MediaCategoryType.SERIES ||
                it.mediaType == MediaCategoryType.ANIME ||
                it.mediaType == MediaCategoryType.DRAMA
        }.ifEmpty { trendingOrdered }.take(16)
    }

    val topRated = safeSection("topRated", emptyList()) {
        heroPool.filter { (it.rating.toDoubleOrNull() ?: 0.0) >= 7.2 }
            .sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            .take(16)
    }

    val animeItems = safeSection("animeItems", emptyList()) {
        val curatedAnime = curatedShelves.firstOrNull { it.id == "curated_anime" }?.items.orEmpty()
        (curatedAnime + heroPool.filter {
            it.mediaType == MediaCategoryType.ANIME || it.genres.any { g -> g.equals("anime", ignoreCase = true) }
        }).deduplicateByCanonicalTitle().take(16)
    }

    // Rich 3-source (MovieBox + MovieLinkBD + HDHub4u) Bangla, Indian & Web Series TV shelves
    val allCombinedTvPool = safeSection("allCombinedTvPool", emptyList()) {
        (curatedShelves.flatMap { it.items } + extraServerSections.flatMap { it.items } + combinedSearchPool)
            .filter { it.hasResource && it.posterUrl.isNotBlank() && !CategoryPurityFilter.isAdultLeak(it) }
    }

    val banglaShelfItems = safeSection("banglaShelfItems", emptyList()) {
        val curatedBengali = curatedShelves.filter {
            val idL = it.id.lowercase()
            val tL = it.title.lowercase()
            idL.contains("bengali") || idL.contains("bangla") || tL.contains("bengali") || tL.contains("bangla")
        }.flatMap { it.items }
        val poolBengali = allCombinedTvPool.filter { item ->
            val hay = "${item.title} ${item.country} ${item.languageBadge} ${item.genres.joinToString(" ")}".lowercase()
            hay.contains("bangla") || hay.contains("bengali") || hay.contains("bangladesh") ||
                hay.contains("kolkata") || hay.contains("hoichoi") || hay.contains("chorki") ||
                hay.contains("bongo") || hay.contains("natok")
        }
        (curatedBengali + poolBengali)
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) }
            .deduplicateByCanonicalTitle()
            .take(20)
    }

    val indianShelfItems = safeSection("indianShelfItems", emptyList()) {
        val curatedIndian = curatedShelves.filter {
            val idL = it.id.lowercase()
            val tL = it.title.lowercase()
            idL.contains("bollywood") || idL.contains("indian") || idL.contains("south") ||
                tL.contains("bollywood") || tL.contains("indian") || tL.contains("south")
        }.flatMap { it.items }
        val poolIndian = allCombinedTvPool.filter { item ->
            val hay = "${item.title} ${item.country} ${item.languageBadge} ${item.genres.joinToString(" ")}".lowercase()
            hay.contains("bollywood") || hay.contains("india") || hay.contains("hindi") ||
                hay.contains("tamil") || hay.contains("telugu") || hay.contains("malayalam") ||
                hay.contains("kannada") || hay.contains("south")
        }
        (curatedIndian + poolIndian)
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !it.isHallPrintRelease() }
            .deduplicateByCanonicalTitle()
            .take(20)
    }

    val webSeriesShelfItems = safeSection("webSeriesShelfItems", emptyList()) {
        val poolSeries = allCombinedTvPool.filter { item ->
            item.mediaType == MediaCategoryType.SERIES ||
                item.mediaType == MediaCategoryType.DRAMA ||
                item.genres.any { g -> g.contains("series", true) || g.contains("web", true) } ||
                Regex("""(?i)\b(?:season|s0?\d|web\s*series)\b""").containsMatchIn(item.title)
        }
        (poolSeries + trendingSeries)
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && it.mediaType != MediaCategoryType.ANIME }
            .deduplicateByCanonicalTitle()
            .take(20)
    }

    val curatedSections = safeSection("curatedSections", emptyList()) {
        val hasBollywoodInMb = mbLowerTitles.any { t -> t.contains("bollywood") }
        curatedShelves
            .filterNot {
                it.id == "curated_new_2026" || it.id == "curated_anime" ||
                    it.id == "curated_kdrama" || it.id == "curated_4k_uhd" ||
                    it.id == "curated_music" || it.id == "yt_music_songs" ||
                    it.id == "yt_bangla_natok" || it.isUpcoming ||
                    it.title.lowercase().trim() in mbLowerTitles ||
                    (hasBollywoodInMb && it.id == "curated_bollywood")
            }
            .filter { it.items.size >= 3 }
            .distinctBy { it.id }
            .distinctBy { it.title.lowercase().trim() }
            .take(5)
    }

    val allSportsMatches = successFeed?.sportsMatches.orEmpty().distinctBy { it.id }
    val tvUpcomingItems = safeSection("tvUpcomingItems", emptyList()) {
        successFeed?.upcomingItems.orEmpty()
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
            .sortedByDescending { it.extractReleaseYear() }
    }

    val lookupPool = heroBanners + newReleases + heroPool
    return TvHomeDerived(
        isReady = true,
        heroPool = heroPool,
        movieBoxHomeSections = movieBoxHomeSections,
        extraServerSections = extraServerSections,
        heroBanners = heroBanners,
        newReleases = newReleases,
        kMoviesAndSeries = kMoviesAndSeries,
        ultraHd4kItems = ultraHd4kItems,
        hallReleasedItems = hallReleasedItems,
        trendingMovies = trendingMovies,
        trendingSeries = trendingSeries,
        banglaShelfItems = banglaShelfItems,
        indianShelfItems = indianShelfItems,
        webSeriesShelfItems = webSeriesShelfItems,
        topRated = topRated,
        animeItems = animeItems,
        curatedSections = curatedSections,
        allSportsMatches = allSportsMatches,
        tvUpcomingItems = tvUpcomingItems,
        catalogLookupById = lookupPool.associateBy { it.id },
        catalogLookupByTitle = lookupPool.associateBy { it.title.lowercase().trim() }
    )
}

private fun buildVisibleTvTabs(
    safeMode: Boolean,
    remoteConfig: RemoteAppConfig? = null
): List<String> {
    val adultAllowed = !safeMode && (remoteConfig?.adultTabEnabled ?: true)
    val hidden = remoteConfig?.hiddenCategoryTabs.orEmpty()

    fun adminKeyFor(tab: String): String = when (tab) {
        "All" -> "trending"
        "18+" -> "adult"
        "Natok" -> "natok"
        else -> tab.lowercase()
    }

    val filtered = TvBaseTabs.filter { tab ->
        if (tab == "18+" && !adultAllowed) return@filter false
        val key = adminKeyFor(tab)
        key == "trending" || key !in hidden
    }
    val configuredOrder = remoteConfig?.categoryTabOrder.orEmpty()
    if (configuredOrder.isEmpty()) return filtered

    val rank = configuredOrder.withIndex().associate { (idx, key) -> key to idx }
    return filtered.sortedBy { tab ->
        val key = adminKeyFor(tab)
        rank[key] ?: (configuredOrder.size + TvBaseTabs.indexOf(tab))
    }
}

@Stable
private class TvSpotlightState {
    var focusedItem by mutableStateOf<MediaItem?>(null)
    var focusedHistory by mutableStateOf<WatchHistoryItem?>(null)
    var heroBannerIndex by mutableIntStateOf(0)
}

/**
 * Dedicated Android TV / Google TV Home experience.
 *
 * Design goals:
 * - Separate, cinematic 10-foot UI built for D-Pad navigation and large screens.
 * - No hero Crossfade / stacked full-screen scrims / pull-to-refresh / shimmer on TV.
 * - Netflix-style hierarchy: Hero -> Continue Watching -> fresh shelves -> grids.
 * - Explicit D-Pad focus routing so Down never drifts sideways into TvNavRail.
 * - Debounced spotlight focus updates keep rapid scrolling silky-smooth.
 */
@Composable
fun TvHomeScreen(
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
    onRemoveHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    contentEntryFocusRequester: FocusRequester? = null,
    railFocusRequester: FocusRequester? = null,
    sidebarFocusRequester: FocusRequester? = null,
    scrollToTopTick: Int = 0,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val successFeed = (homeState.feedState as? UiState.Success)?.data
    val visibleTabs = remember(preferences.safeMode, remoteConfig?.adultTabEnabled, remoteConfig?.hiddenCategoryTabs, remoteConfig?.categoryTabOrder) {
        buildVisibleTvTabs(preferences.safeMode, remoteConfig)
    }
    val reminderIds = remember(reminders) {
        reminders.map { it.contentId }.toSet() + reminders.map { it.id }.toSet()
    }
    val spotlightState = remember { TvSpotlightState() }
    val heroPlayFocusRequester = remember { FocusRequester() }
    val firstRowFocusRequester = remember { FocusRequester() }
    var pendingFocusMedia by remember { mutableStateOf<MediaItem?>(null) }
    var pendingFocusHistory by remember { mutableStateOf<WatchHistoryItem?>(null) }
    var showRemoveAllHistoryDialog by remember { mutableStateOf(false) }

    LaunchedEffect(preferences.safeMode, remoteConfig?.adultTabEnabled, visibleTabs, homeState.selectedTab) {
        val current = homeState.selectedTab
        val adultBlocked = current == "18+" && (preferences.safeMode || remoteConfig?.adultTabEnabled == false)
        val hiddenOnTv = current != "All" && current != "Live Sports" && current !in visibleTabs
        if (adultBlocked || hiddenOnTv) {
            onSelectTab("All")
        }
    }
    var lastScrolledTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(homeState.selectedTab) }
    LaunchedEffect(homeState.selectedTab) {
        if (homeState.selectedTab != lastScrolledTab) {
            lastScrolledTab = homeState.selectedTab
            pendingFocusMedia = null
            pendingFocusHistory = null
            spotlightState.focusedItem = null
            spotlightState.focusedHistory = null
            listState.scrollToItem(0)
        }
    }
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) {
            runCatching { listState.animateScrollToItem(0) }
        }
    }

    val pinnedHeroItems = remoteConfig?.pinnedHeroItems.orEmpty()
    val derivedInputKey = remember(successFeed, homeState.curatedShelves, homeState.updates24h, pinnedHeroItems) {
        TvDerivedCacheKey(successFeed, homeState.curatedShelves, homeState.updates24h, pinnedHeroItems)
    }
    val latestDerivedInput = rememberUpdatedState(derivedInputKey)
    var derived by remember {
        mutableStateOf(
            if (derivedInputKey.matches(TvHomeUiMemoryCache.derivedKey)) {
                TvHomeUiMemoryCache.derivedValue ?: TvHomeDerived.Empty
            } else {
                TvHomeDerived.Empty
            }
        )
    }
    // Non-cancelling conflated worker: prevents background curatedShelves/updates24h ticks from
    // cancelling in-flight computeTvHomeDerived on TV CPUs (which caused infinite spinner starvation).
    LaunchedEffect(Unit) {
        snapshotFlow { latestDerivedInput.value }
            .conflate()
            .collect { inputKey ->
                val cachedDerived = TvHomeUiMemoryCache.derivedValue
                if (inputKey.matches(TvHomeUiMemoryCache.derivedKey) && cachedDerived != null) {
                    derived = cachedDerived
                    return@collect
                }
                val computed = try {
                    withContext(Dispatchers.Default) {
                        computeTvHomeDerived(
                            successFeed = inputKey.feed,
                            curatedShelves = inputKey.curated,
                            updates24h = inputKey.updates,
                            pinnedHeroItems = inputKey.pinned
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    android.util.Log.e("TvHomeScreen", "computeTvHomeDerived crashed: ${t.javaClass.simpleName}: ${t.message}", t)
                    TvHomeDerived(isReady = inputKey.feed != null)
                }
                TvHomeUiMemoryCache.derivedKey = inputKey
                TvHomeUiMemoryCache.derivedValue = computed
                derived = computed
            }
    }

    val heroPool = derived.heroPool
    val movieBoxHomeSections = derived.movieBoxHomeSections
    val extraServerSections = derived.extraServerSections
    val heroBanners = derived.heroBanners
    val newReleases = derived.newReleases
    val kMoviesAndSeries = derived.kMoviesAndSeries
    val ultraHd4kItems = derived.ultraHd4kItems
    val hallReleasedItems = derived.hallReleasedItems
    val trendingMovies = derived.trendingMovies
    val trendingSeries = derived.trendingSeries
    val banglaShelfItems = derived.banglaShelfItems
    val indianShelfItems = derived.indianShelfItems
    val webSeriesShelfItems = derived.webSeriesShelfItems
    val topRated = derived.topRated
    val animeItems = derived.animeItems
    val curatedSections = derived.curatedSections
    val allSportsMatches = derived.allSportsMatches
    val tvUpcomingItems = derived.tvUpcomingItems
    val catalogLookupById = derived.catalogLookupById
    val catalogLookupByTitle = derived.catalogLookupByTitle

    val recommendedKey = remember(heroPool, history, watchlist) {
        TvRecommendedCacheKey(heroPool, history, watchlist)
    }
    val recommended = remember(recommendedKey) {
        if (recommendedKey.matches(TvHomeUiMemoryCache.recommendedKey)) {
            TvHomeUiMemoryCache.recommendedValue
        } else {
            val watchedIds = (history.map { it.contentId } + history.map { it.id }).toSet()
            val watchedTitles = history.map { it.title.lowercase().trim() }.toSet()
            val computed = heroPool.filter {
                it.posterUrl.isNotBlank() && it.id !in watchedIds && it.title.lowercase().trim() !in watchedTitles
            }.ifEmpty { heroPool }.take(16)
            TvHomeUiMemoryCache.recommendedKey = recommendedKey
            TvHomeUiMemoryCache.recommendedValue = computed
            computed
        }
    }

    val discoverInputKey = remember(homeState.discoverMoreItems) {
        TvDiscoverCacheKey(homeState.discoverMoreItems)
    }
    val initialDiscover = remember(discoverInputKey) {
        if (discoverInputKey.matches(TvHomeUiMemoryCache.discoverKey)) {
            TvHomeUiMemoryCache.discoverValue
        } else {
            emptyList()
        }
    }
    val discoverItems by produceState(
        initialValue = initialDiscover,
        key1 = discoverInputKey
    ) {
        if (discoverInputKey.matches(TvHomeUiMemoryCache.discoverKey)) {
            value = TvHomeUiMemoryCache.discoverValue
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
        TvHomeUiMemoryCache.discoverKey = discoverInputKey
        TvHomeUiMemoryCache.discoverValue = computed
        value = computed
    }

    val filteredInputKey = remember(homeState.filteredItems, homeState.selectedTab) {
        TvFilteredCacheKey(homeState.filteredItems, homeState.selectedTab)
    }
    val initialFiltered = remember(filteredInputKey) {
        if (filteredInputKey.matches(TvHomeUiMemoryCache.filteredKey)) TvHomeUiMemoryCache.filteredValue else emptyList()
    }
    val filteredTabItems by produceState(
        initialValue = initialFiltered,
        key1 = filteredInputKey
    ) {
        if (filteredInputKey.matches(TvHomeUiMemoryCache.filteredKey) && TvHomeUiMemoryCache.filteredValue.isNotEmpty()) {
            value = TvHomeUiMemoryCache.filteredValue
            return@produceState
        }
        val raw = homeState.filteredItems
        val tab = homeState.selectedTab
        val computed = if (raw.isEmpty()) {
            emptyList()
        } else {
            try {
                withContext(Dispatchers.Default) {
                    val pure = CategoryPurityFilter
                        .filterForCategory(raw, tab)
                        .deduplicateByCanonicalTitle()
                    if (tab == "18+") {
                        pure.filter { !AdultContentFilter.isBlockedKidsOrFamily(it) }
                            .sortedByDescending { it.releaseDateSortKey() }
                    } else {
                        pure.sortedByDescending { it.releaseDateSortKey() }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                emptyList()
            }
        }
        TvHomeUiMemoryCache.filteredKey = filteredInputKey
        TvHomeUiMemoryCache.filteredValue = computed
        value = computed
    }

    val sportsLeagues = remember(allSportsMatches) {
        listOf("All") + allSportsMatches.map { it.league.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val sportsMatches = remember(allSportsMatches, homeState.selectedSportsLeague) {
        val selected = homeState.selectedSportsLeague
        if (selected.isBlank() || selected == "All") allSportsMatches
        else allSportsMatches.filter { it.league.equals(selected, ignoreCase = true) }
    }

    // Automatic lazy loading when the D-pad focus approaches the end of the list.
    LaunchedEffect(
        listState,
        homeState.selectedTab,
        homeState.canLoadMoreHomeTab,
        homeState.isLoadingMoreHomeTab,
        homeState.canLoadMoreDiscover,
        homeState.isLoadingDiscoverMore
    ) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to info.totalItemsCount
        }.collect { (lastVisible, total) ->
            val isMovieSub = homeState.selectedTab == "Movies" && homeState.selectedMovieSubTab != "Cinema"
            val isSeriesSub = homeState.selectedTab == "Series" && homeState.selectedSeriesSubTab != "Top Series"
            val minRows = if (homeState.selectedTab == "All") 6 else 3
            val lookAhead = if (homeState.selectedTab == "All") 3 else 2
            if (total >= minRows && lastVisible >= total - lookAhead) {
                when (homeState.selectedTab) {
                    "All" -> if (homeState.canLoadMoreDiscover && !homeState.isLoadingDiscoverMore) {
                        onLoadMoreHomeDiscover()
                    }
                    "Bangla", "Movies", "4K", "Series", "Anime", "Dramas", "18+", "Natok", "Music" ->
                        if (!isMovieSub && !isSeriesSub && homeState.canLoadMoreHomeTab && !homeState.isLoadingMoreHomeTab) {
                            onLoadMoreHomeTab()
                        }
                }
            }
        }
    }

    val context = LocalContext.current

    val isHeroVisible by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 }
    }

    // Debounce hero & backdrop spotlight updates; skip when Hero is scrolled off-screen to avoid wasted bitmap decodes
    LaunchedEffect(pendingFocusMedia, pendingFocusHistory, listState, catalogLookupById, catalogLookupByTitle, isHeroVisible) {
        if (!isHeroVisible) return@LaunchedEffect
        val hist = pendingFocusHistory
        val media = pendingFocusMedia
        if (hist == null && media == null) return@LaunchedEffect
        delay(380L)
        while (listState.isScrollInProgress) {
            delay(100L)
        }
        if (hist != null) {
            spotlightState.focusedHistory = hist
            val enriched = catalogLookupById[hist.contentId]
                ?: catalogLookupById[hist.id]
                ?: catalogLookupByTitle[hist.title.lowercase().trim()]
            spotlightState.focusedItem = if (enriched != null) {
                enriched.copy(
                    posterUrl = enriched.posterUrl.ifBlank { hist.posterUrl },
                    backdropUrl = enriched.backdropUrl.ifBlank { enriched.posterUrl.ifBlank { hist.posterUrl } }
                )
            } else {
                hist.toMediaItem().copy(backdropUrl = hist.posterUrl)
            }
        } else if (media != null) {
            spotlightState.focusedHistory = null
            val prev = spotlightState.focusedItem
            if (prev?.id != media.id || prev.title != media.title) {
                spotlightState.focusedItem = media
            }
        }
    }

    val tvIsMovieSubActive = homeState.selectedTab == "Movies" && homeState.selectedMovieSubTab != "Cinema"
    val tvIsSeriesSubActive = homeState.selectedTab == "Series" && homeState.selectedSeriesSubTab != "Top Series"
    val activeTabKey = remember(
        tvIsMovieSubActive,
        tvIsSeriesSubActive,
        homeState.selectedTab,
        homeState.selectedMovieSubTab,
        homeState.selectedSeriesSubTab,
        homeState.subTabMovies,
        homeState.subTabSeries,
        homeState.filteredItems,
        filteredTabItems,
        ultraHd4kItems
    ) {
        TvActiveTabCacheKey(
            movieSubActive = tvIsMovieSubActive,
            seriesSubActive = tvIsSeriesSubActive,
            selectedTab = homeState.selectedTab,
            movieSubTab = homeState.selectedMovieSubTab,
            seriesSubTab = homeState.selectedSeriesSubTab,
            subTabMovies = homeState.subTabMovies,
            subTabSeries = homeState.subTabSeries,
            filteredItems = homeState.filteredItems,
            filteredTabItems = filteredTabItems,
            ultraHd4kItems = ultraHd4kItems
        )
    }
    val tvCachedActiveTabItems = remember(activeTabKey) {
        if (activeTabKey.matches(TvHomeUiMemoryCache.activeTabKey)) {
            TvHomeUiMemoryCache.activeTabValue
        } else {
            val computed = when {
                tvIsMovieSubActive -> {
                    val fetched = homeState.subTabMovies.deduplicateByCanonicalTitle()
                    if (fetched.isNotEmpty()) {
                        fetched
                    } else {
                        when (homeState.selectedMovieSubTab) {
                            "New Bengali" -> filteredTabItems.filter {
                                val hay = "${it.title} ${it.country} ${it.languageBadge} ${it.genres.joinToString(" ")}".lowercase()
                                hay.contains("bengali") || hay.contains("bangla") || hay.contains("bangladesh") ||
                                    hay.contains("kolkata") || it.source.equals("movielinkbd", ignoreCase = true)
                            }
                            "Bollywood" -> filteredTabItems.filter {
                                val hay = "${it.title} ${it.country} ${it.languageBadge} ${it.genres.joinToString(" ")}".lowercase()
                                hay.contains("hindi") || hay.contains("bollywood") || hay.contains("india")
                            }
                            "Hollywood" -> filteredTabItems.filter {
                                val hay = "${it.country} ${it.languageBadge}".lowercase()
                                hay.contains("usa") || hay.contains("united states") || hay.contains("uk") ||
                                    hay.contains("united kingdom") || hay.contains("english")
                            }
                            "South Indian" -> filteredTabItems.filter {
                                val hay = "${it.title} ${it.languageBadge} ${it.genres.joinToString(" ")}".lowercase()
                                hay.contains("tamil") || hay.contains("telugu") || hay.contains("malayalam") ||
                                    hay.contains("kannada") || hay.contains("south")
                            }
                            "TOP Movies" -> filteredTabItems.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
                            else -> filteredTabItems
                        }
                    }
                }
                tvIsSeriesSubActive -> {
                    val fetched = homeState.subTabSeries.deduplicateByCanonicalTitle()
                    fetched.ifEmpty { filteredTabItems }
                }
                homeState.selectedTab == "4K" -> {
                    val fetched4k = homeState.filteredItems.deduplicateByCanonicalTitle()
                    fetched4k.ifEmpty { ultraHd4kItems }
                }
                else -> filteredTabItems
            }
            TvHomeUiMemoryCache.activeTabKey = activeTabKey
            TvHomeUiMemoryCache.activeTabValue = computed
            computed
        }
    }
    val tvCachedActiveTabRows = remember(tvCachedActiveTabItems) {
        tvCachedActiveTabItems.chunked(TvGridColumns)
    }

    val onFocusMedia: (MediaItem) -> Unit = remember {
        { item ->
            // Skip spotlight state writes when Hero is scrolled off-screen so rapid D-pad browsing never recomposes TvHomeScreen
            if (listState.firstVisibleItemIndex == 0) {
                pendingFocusHistory = null
                pendingFocusMedia = item
            }
        }
    }
    val onFocusHistory: (WatchHistoryItem) -> Unit = remember {
        { entry ->
            if (listState.firstVisibleItemIndex == 0) {
                pendingFocusMedia = null
                pendingFocusHistory = entry
            }
        }
    }

    val tvDeepCanvas = Color(0xFF070B16)
    val tvMidCanvas = Color(0xFF0B1120)
    val tvBottomCanvas = Color(0xFF050811)
    val tvBgBrush = remember {
        Brush.verticalGradient(
            0.0f to tvMidCanvas,
            0.40f to tvDeepCanvas,
            1.0f to tvBottomCanvas
        )
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tvBgBrush)
    ) {
        // Pure deep obsidian canvas behind the split hero card (zero backdrop cropping, near-zero GPU overdraw!)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp)
        ) {
            when (val feedState = homeState.feedState) {
                is UiState.Loading -> {
                    item(key = "tv_home_loading") {
                        TvHomeLoadingState()
                    }
                }

                is UiState.Error -> {
                    item(key = "tv_home_error") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 120.dp, start = 32.dp, end = 32.dp)
                        ) {
                            ApiErrorOrKeyCard(
                                message = feedState.message,
                                isApiKeyMissing = feedState.isApiKeyMissing,
                                onRetry = onRetry
                            )
                        }
                    }
                }

                is UiState.Success -> {
                    val feed = feedState.data
                    when (homeState.selectedTab) {
                        "Live Sports" -> {
                            item(key = "tv_sports_header") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 24.dp, bottom = 10.dp)
                                ) {
                                    TvHeaderBlock(
                                        title = "Live Sports",
                                        subtitle = "Cricket, Football, WWE & Sports TV"
                                    )
                                    if (sportsLeagues.size > 1) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 24.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            itemsIndexed(sportsLeagues, key = { _, league -> "tv_league_$league" }) { lIdx, league ->
                                                TvActionChip(
                                                    label = league,
                                                    selected = homeState.selectedSportsLeague == league,
                                                    onClick = { onSelectSportsLeague(league) },
                                                    modifier = Modifier
                                                        .then(
                                                            if (lIdx == 0 && contentEntryFocusRequester != null) {
                                                                Modifier.focusRequester(contentEntryFocusRequester)
                                                            } else Modifier
                                                        )
                                                        .safeDirectionalFocus(
                                                            up = railFocusRequester,
                                                            down = if (sportsMatches.isNotEmpty()) firstRowFocusRequester else null
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (sportsMatches.isEmpty()) {
                                item(key = "tv_sports_empty") {
                                    TvEmptyState(
                                        title = if (homeState.selectedSportsLeague == "All") "No live matches right now" else "No active matches in ${homeState.selectedSportsLeague}",
                                        subtitle = "Check back closer to kickoff for live streams and scores."
                                    )
                                }
                            } else {
                                val hasLeagueChips = sportsLeagues.size > 1
                                val rows = sportsMatches.chunked(2)
                                itemsIndexed(
                                    rows,
                                    key = { idx, row -> "tv_sports_row_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                    contentType = { _, _ -> "tv_sports_row" }
                                ) { rIdx, rowItems ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        rowItems.forEachIndexed { cIdx, match ->
                                            val itemFocusMod = when {
                                                rIdx == 0 && cIdx == 0 -> Modifier
                                                    .focusRequester(firstRowFocusRequester)
                                                    .then(
                                                        if (!hasLeagueChips && contentEntryFocusRequester != null) {
                                                            Modifier.focusRequester(contentEntryFocusRequester)
                                                        } else Modifier
                                                    )
                                                    .safeDirectionalFocus(
                                                        up = if (!hasLeagueChips) railFocusRequester else null
                                                    )
                                                else -> Modifier
                                            }
                                            SportsMatchCard(
                                                match = match,
                                                onClick = { onSportsClick(match) },
                                                cardWidth = null,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .then(itemFocusMod)
                                            )
                                        }
                                        repeat(2 - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        "Upcoming" -> {
                            item(key = "tv_upcoming_header") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 24.dp, bottom = 8.dp)
                                ) {
                                    TvHeaderBlock(
                                        title = "Coming Soon",
                                        subtitle = "Upcoming premieres & release reminders"
                                    )
                                }
                            }
                            if (tvUpcomingItems.isEmpty()) {
                                item(key = "tv_upcoming_empty") {
                                    TvEmptyState(
                                        title = "No upcoming premieres listed yet",
                                        subtitle = "Explore trending movies & series while you wait."
                                    )
                                }
                            } else {
                                val rows = tvUpcomingItems.chunked(TvGridColumns)
                                itemsIndexed(
                                    rows,
                                    key = { idx, row -> "tv_up_row_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                    contentType = { _, _ -> "tv_upcoming_row" }
                                ) { rIdx, rowItems ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowItems.forEachIndexed { cIdx, item ->
                                            val docId = remember(item.id, item.title) {
                                                sanitizeLocalDocId(item.id, item.title)
                                            }
                                            val upFocusMod = when {
                                                rIdx == 0 && cIdx == 0 -> Modifier
                                                    .focusRequester(firstRowFocusRequester)
                                                    .then(
                                                        if (contentEntryFocusRequester != null) {
                                                            Modifier.focusRequester(contentEntryFocusRequester)
                                                        } else Modifier
                                                    )
                                                    .safeDirectionalFocus(up = railFocusRequester)
                                                else -> Modifier
                                            }
                                            UpcomingReleaseCard(
                                                item = item,
                                                isReminded = reminderIds.contains(item.id) || reminderIds.contains(docId),
                                                onToggleReminder = { onToggleReminder(item) },
                                                onClick = { onOpenMedia(item) },
                                                cardWidth = null,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .then(upFocusMod)
                                            )
                                        }
                                        repeat(TvGridColumns - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        "Bangla", "Movies", "4K", "Series", "Anime", "Dramas", "18+", "Natok", "Music" -> {
                            val isMovieSubActive = homeState.selectedTab == "Movies" && homeState.selectedMovieSubTab != "Cinema"
                            val isSeriesSubActive = homeState.selectedTab == "Series" && homeState.selectedSeriesSubTab != "Top Series"
                            val activeSubTabName = when {
                                isMovieSubActive -> homeState.selectedMovieSubTab
                                isSeriesSubActive -> homeState.selectedSeriesSubTab
                                else -> ""
                            }
                            val activeCategoryLoading = when {
                                isMovieSubActive -> homeState.isSubTabMoviesLoading
                                isSeriesSubActive -> homeState.isSubTabSeriesLoading
                                else -> homeState.isCategoryLoading
                            }
                            val activeTabItems = tvCachedActiveTabItems
                            val hasCatSubTabs = homeState.selectedTab == "Movies" ||
                                homeState.selectedTab == "Series" ||
                                homeState.selectedTab in TvBanglaSubTabs
                            val hasCatGrid = !activeCategoryLoading && activeTabItems.isNotEmpty()
                            item(key = "tv_cat_header") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 24.dp, bottom = 4.dp)
                                ) {
                                    if (homeState.selectedTab == "Movies") {
                                        TvSubTabRow(
                                            tabs = TvMovieSubTabs,
                                            selected = homeState.selectedMovieSubTab,
                                            onSelect = onSelectMovieSubTab,
                                            keyPrefix = "tv_movie_sub",
                                            upFocusRequester = railFocusRequester,
                                            leftFocusRequester = null,
                                            entryFocusRequester = contentEntryFocusRequester,
                                            downFocusRequester = if (hasCatGrid) firstRowFocusRequester else null
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    } else if (homeState.selectedTab == "Series") {
                                        TvSubTabRow(
                                            tabs = TvSeriesSubTabs,
                                            selected = homeState.selectedSeriesSubTab,
                                            onSelect = onSelectSeriesSubTab,
                                            keyPrefix = "tv_series_sub",
                                            upFocusRequester = railFocusRequester,
                                            leftFocusRequester = null,
                                            entryFocusRequester = contentEntryFocusRequester,
                                            downFocusRequester = if (hasCatGrid) firstRowFocusRequester else null
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    } else if (homeState.selectedTab in TvBanglaSubTabs) {
                                        TvSubTabRow(
                                            tabs = TvBanglaSubTabs,
                                            selected = homeState.selectedTab,
                                            onSelect = onSelectTab,
                                            keyPrefix = "tv_bangla_sub",
                                            upFocusRequester = railFocusRequester,
                                            leftFocusRequester = null,
                                            entryFocusRequester = contentEntryFocusRequester,
                                            downFocusRequester = if (hasCatGrid) firstRowFocusRequester else null
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    TvHeaderBlock(
                                        title = when {
                                            isMovieSubActive -> "${homeState.selectedMovieSubTab}"
                                            isSeriesSubActive -> "${homeState.selectedSeriesSubTab}"
                                            homeState.selectedTab == "Bangla" -> "All Bangla Content"
                                            homeState.selectedTab == "4K" -> "4K Ultra HD"
                                            homeState.selectedTab == "18+" -> "18+ Mature & Uncut"
                                            homeState.selectedTab == "Natok" -> "Bangla Natok & Drama"
                                            homeState.selectedTab == "Music" -> "Bangla & Hindi Songs"
                                            else -> "Top ${homeState.selectedTab}"
                                        },
                                        subtitle = when (homeState.selectedTab) {
                                            "Bangla" -> "Bangla Movies, Kolkata Cinema, Web Series, Hoichoi, Chorki & Natok"
                                            "4K" -> "All true 2160p 4K UHD & Dual Audio titles"
                                            "18+" -> "Adults only • Hide anytime from Me → Settings"
                                            else -> "${activeTabItems.size}+ titles on this server"
                                        }
                                    )
                                }
                            }
                            when {
                                activeCategoryLoading -> {
                                    item(key = "tv_cat_loading_${activeSubTabName}") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 64.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                color = PureWhite,
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                    }
                                }

                                activeTabItems.isEmpty() -> {
                                    item(key = "tv_cat_empty_${activeSubTabName}") {
                                        TvEmptyState(
                                            title = "No ${activeSubTabName.ifBlank { homeState.selectedTab }} found on this server",
                                            subtitle = "Try switching to All Servers from the top bar or open Search."
                                        )
                                    }
                                }

                                else -> {
                                    val rows = tvCachedActiveTabRows
                                    itemsIndexed(
                                        rows,
                                        key = { idx, row -> "tv_cat_${homeState.selectedTab}_${activeSubTabName}_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                        contentType = { _, _ -> "tv_poster_grid_row" }
                                    ) { rIdx, rowItems ->
                                        val firstCardMod = when {
                                            rIdx == 0 -> Modifier
                                                .focusRequester(firstRowFocusRequester)
                                                .then(
                                                    if (!hasCatSubTabs && contentEntryFocusRequester != null) {
                                                        Modifier.focusRequester(contentEntryFocusRequester)
                                                    } else Modifier
                                                )
                                                .safeDirectionalFocus(
                                                    up = if (!hasCatSubTabs) railFocusRequester else null
                                                )
                                            else -> Modifier
                                        }
                                        TvPosterGridRow(
                                            items = rowItems,
                                            columns = TvGridColumns,
                                            onOpenMedia = onOpenMedia,
                                            onItemFocused = onFocusMedia,
                                            firstItemModifier = firstCardMod
                                        )
                                    }
                                    if (homeState.canLoadMoreHomeTab && !isMovieSubActive && !isSeriesSubActive) {
                                        item(key = "tv_cat_load_more") {
                                            TvLoadMoreButton(
                                                isLoading = homeState.isLoadingMoreHomeTab,
                                                label = "Load More ${homeState.selectedTab}",
                                                onClick = onLoadMoreHomeTab
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            if (!derived.isReady) {
                                item(key = "tv_home_preparing") {
                                    TvHomeLoadingState()
                                }
                            } else {
                            val hasHero = heroBanners.isNotEmpty()
                            val firstRowTarget = when {
                                history.isNotEmpty() -> "cw"
                                else -> "categories"
                            }
                            if (hasHero) {
                                item(key = "tv_hero", contentType = "tv_hero") {
                                    TvHeroSlot(
                                        spotlightState = spotlightState,
                                        heroBanners = heroBanners,
                                        isHeroVisible = isHeroVisible,
                                        onOpenMedia = onOpenMedia,
                                        onResumeHistory = onResumeHistory,
                                        playFocusRequester = heroPlayFocusRequester,
                                        entryFocusRequester = contentEntryFocusRequester,
                                        upFocusRequester = railFocusRequester,
                                        downFocusRequester = firstRowFocusRequester,
                                        leftFocusRequester = null
                                    )
                                }
                            } else {
                                item(key = "tv_hero_spacer") {
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                            }

                            // ROW 1: Continue Watching (directly below Hero Banner — with Remove & Remove All on TV!)
                            if (history.isNotEmpty()) {
                                item(key = "tv_continue_watching", contentType = "tv_continue_watching") {
                                    TvContinueWatchingRow(
                                        history = history,
                                        onResumeHistory = onResumeHistory,
                                        onRemoveHistory = onRemoveHistory,
                                        onRequestRemoveAll = { showRemoveAllHistoryDialog = true },
                                        onItemFocused = onFocusHistory,
                                        firstCardModifier = if (firstRowTarget == "cw") {
                                            Modifier
                                                .focusRequester(firstRowFocusRequester)
                                                .then(
                                                    if (!hasHero && contentEntryFocusRequester != null) {
                                                        Modifier.focusRequester(contentEntryFocusRequester)
                                                    } else Modifier
                                                )
                                                .safeDirectionalFocus(
                                                    up = if (hasHero) heroPlayFocusRequester else railFocusRequester
                                                )
                                        } else {
                                            Modifier
                                        },
                                        upFocusRequester = if (hasHero) heroPlayFocusRequester else railFocusRequester
                                    )
                                }
                            }

                            // ROW 2: Categories (sleek gradient rounded cards like video, right under CW/Hero!)
                            item(key = "tv_genres", contentType = "tv_genres") {
                                TvGenreChips(
                                    onSelectTab = onSelectTab,
                                    onOpenSection = onOpenSection,
                                    onOpenSearch = onOpenSearch,
                                    firstCardModifier = if (firstRowTarget == "categories") {
                                        Modifier
                                            .focusRequester(firstRowFocusRequester)
                                            .then(
                                                if (!hasHero && contentEntryFocusRequester != null) {
                                                    Modifier.focusRequester(contentEntryFocusRequester)
                                                } else Modifier
                                            )
                                            .safeDirectionalFocus(
                                                up = if (hasHero) heroPlayFocusRequester else railFocusRequester
                                            )
                                    } else {
                                        Modifier
                                    }
                                )
                            }

                            // ROW 3: Browse by OTT (exact CineNova glossy icon shelf, placed right after Categories!)
                            item(key = "tv_ott_platforms_shelf", contentType = "tv_ott_shelf") {
                                OttPlatformsShelf(
                                    isTvDevice = true,
                                    onSelectPlatform = onOpenPlatform
                                )
                            }

                            // ROW 4: Dedicated 4K Ultra HD shelf (true 4K/2160p/UHD only)
                            if (ultraHd4kItems.isNotEmpty()) {
                                item(key = "tv_4k_uhd_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "4K Ultra HD",
                                        subtitle = "True 2160p 4K UHD & Dual Audio",
                                        keyPrefix = "tv_4k_uhd",
                                        items = ultraHd4kItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        onSeeAll = {
                                            onSelectTab("4K")
                                        }
                                    )
                                }
                            }

                            // ROW 5: Latest Releases
                            if (newReleases.isNotEmpty()) {
                                item(key = "tv_new_releases_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Latest Releases",
                                        subtitle = "Fresh 2026 HD & OTT releases",
                                        keyPrefix = "tv_new",
                                        items = newReleases,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        onSeeAll = {
                                            onOpenSection("Latest Releases", "genre:new2026", newReleases)
                                        }
                                    )
                                }
                            }

                            // ROW 5B: Bangla Movies, Natok & Web Series (all 3 sources merged!)
                            if (banglaShelfItems.size >= 3) {
                                item(key = "tv_bangla_cinema_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Bangla Movies & Web Series",
                                        subtitle = "Bangladesh, Kolkata, Hoichoi, Chorki & Natok",
                                        keyPrefix = "tv_bangla_all",
                                        items = banglaShelfItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        onSeeAll = { onSelectTab("Bangla") }
                                    )
                                }
                            }

                            // ROW 5C: Bollywood & South Indian Cinema (all 3 sources merged!)
                            if (indianShelfItems.size >= 3) {
                                item(key = "tv_indian_cinema_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Indian, Bollywood & South Hits",
                                        subtitle = "Hindi, Bollywood & South Indian dubbed blockbusters",
                                        keyPrefix = "tv_indian_all",
                                        items = indianShelfItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        onSeeAll = { onOpenSection("Indian & Bollywood Hits", "genre:bollywood", indianShelfItems) }
                                    )
                                }
                            }

                            // ROW 5D: Web Series & OTT Originals (all 3 sources merged!)
                            if (webSeriesShelfItems.size >= 3) {
                                item(key = "tv_web_series_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Web Series & OTT Originals",
                                        subtitle = "Netflix, Prime, Hoichoi, Hotstar, ZEE5 & more",
                                        keyPrefix = "tv_webseries_all",
                                        items = webSeriesShelfItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        onSeeAll = { onSelectTab("Series") }
                                    )
                                }
                            }

                            // ROW 6: Trending Movies (mobile & video parity!)
                            if (trendingMovies.isNotEmpty()) {
                                item(key = "tv_trending_movies_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Trending Movies",
                                        subtitle = "Most watched right now",
                                        keyPrefix = "tv_movies",
                                        items = trendingMovies,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        ranked = true,
                                        onSeeAll = { onSelectTab("Movies") }
                                    )
                                }
                            }

                            // ROW 7: Trending Series (mobile & video parity!)
                            if (trendingSeries.isNotEmpty()) {
                                item(key = "tv_trending_series_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Trending Series",
                                        subtitle = "Binge-worthy shows, dramas & anime",
                                        keyPrefix = "tv_series",
                                        items = trendingSeries,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        ranked = true,
                                        onSeeAll = { onSelectTab("Series") }
                                    )
                                }
                            }

                            // ROW 8: Top Anime Hits (mobile & video parity!)
                            if (animeItems.size >= 3) {
                                item(key = "tv_anime_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Top Anime Hits",
                                        subtitle = "Popular Japanese & dubbed anime",
                                        keyPrefix = "tv_anime",
                                        items = animeItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        onSeeAll = { onSelectTab("Anime") }
                                    )
                                }
                            }

                            // ROW 9: K-Movies & Series / Asian Dramas (mobile & video parity!)
                            if (kMoviesAndSeries.isNotEmpty()) {
                                item(key = "tv_k_movies_series_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "K-Movies & Series",
                                        subtitle = "Korean blockbusters, K-Dramas & series",
                                        keyPrefix = "tv_kmovies",
                                        items = kMoviesAndSeries,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        onSeeAll = {
                                            onOpenSection("K-Movies & Series", "genre:kdrama", kMoviesAndSeries)
                                        }
                                    )
                                }
                            }

                            // MovieBox Home live categories (exact mobile/video order: Cinema, New Bengali, Bollywood, Hollywood, South Indian, etc.)
                            if (movieBoxHomeSections.isNotEmpty()) {
                                movieBoxHomeSections.forEachIndexed { index, section ->
                                    item(key = "tv_mb_home_${section.id}_$index", contentType = "tv_poster_shelf") {
                                        TvPosterShelf(
                                            title = section.title,
                                            keyPrefix = "tv_mb_${section.id}",
                                            items = section.items.take(20),
                                            onOpenMedia = onOpenMedia,
                                            onItemFocused = onFocusMedia,
                                            ranked = section.isRanked,
                                            onSeeAll = {
                                                onOpenSection(section.title, section.categoryPath, section.items)
                                            }
                                        )
                                    }
                                }
                            }

                            // Coming Soon
                            if (feed.upcomingItems.isNotEmpty()) {
                                item(key = "tv_mb_upcoming_shelf", contentType = "tv_upcoming_shelf") {
                                    TvUpcomingShelf(
                                        items = feed.upcomingItems.take(12),
                                        reminderIds = reminderIds,
                                        onToggleReminder = onToggleReminder,
                                        onOpenMedia = onOpenMedia,
                                        onSeeAll = { onSelectTab("Upcoming") }
                                    )
                                }
                            }

                            if (hallReleasedItems.isNotEmpty()) {
                                item(key = "tv_hall_released_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Hall Released",
                                        subtitle = "Latest theatre & hall print releases",
                                        keyPrefix = "tv_hall",
                                        items = hallReleasedItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        firstItemModifier = Modifier.safeDirectionalFocus(left = sidebarFocusRequester),
                                        onSeeAll = {
                                            onOpenSection("Hall Released", "", hallReleasedItems)
                                        }
                                    )
                                }
                            }

                            extraServerSections.take(4).forEachIndexed { index, section ->
                                item(key = "tv_ext_srv_${section.id}_$index", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = section.title,
                                        keyPrefix = "tv_ext_${section.id}",
                                        items = section.items.take(18),
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        firstItemModifier = Modifier.safeDirectionalFocus(left = sidebarFocusRequester),
                                        onSeeAll = {
                                            onOpenSection(section.title, section.categoryPath, section.items)
                                        }
                                    )
                                }
                            }

                            if (recommended.isNotEmpty()) {
                                item(key = "tv_recommended_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Recommended For You",
                                        subtitle = if (history.isNotEmpty() || watchlist.isNotEmpty()) "Picked from your taste" else "Hot trending picks",
                                        keyPrefix = "tv_rec",
                                        items = recommended,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        firstItemModifier = Modifier.safeDirectionalFocus(left = sidebarFocusRequester),
                                        onSeeAll = {
                                            onOpenSection("Recommended For You", "", recommended)
                                        }
                                    )
                                }
                            }

                            if (topRated.size >= 3) {
                                item(key = "tv_top_rated_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Top Rated Masterpieces",
                                        subtitle = "Critically acclaimed • IMDb 7.2+",
                                        keyPrefix = "tv_top_rated",
                                        items = topRated,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        firstItemModifier = Modifier.safeDirectionalFocus(left = sidebarFocusRequester),
                                        onSeeAll = {
                                            onOpenSection("Top Rated Masterpieces", "", topRated)
                                        }
                                    )
                                }
                            }

                            if (sportsMatches.isNotEmpty()) {
                                item(key = "tv_sports_shelf", contentType = "tv_sports_shelf") {
                                    TvSportsShelf(
                                        matches = sportsMatches.take(10),
                                        onSportsClick = onSportsClick,
                                        onSeeAll = { onSelectTab("Live Sports") }
                                    )
                                }
                            }

                            curatedSections.forEachIndexed { index, section ->
                                item(key = "tv_curated_${section.id}_$index", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = section.title,
                                        subtitle = curatedSectionSubtitle(section.id),
                                        keyPrefix = "tv_curated_${section.id}",
                                        items = section.items.take(18),
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        ranked = section.isRanked,
                                        onSeeAll = {
                                            onOpenSection(section.title, section.categoryPath, section.items)
                                        }
                                    )
                                }
                            }

                            if (discoverItems.isNotEmpty()) {
                                item(key = "tv_discover_header", contentType = "tv_header") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp, bottom = 2.dp)
                                    ) {
                                        TvHeaderBlock(
                                            title = "More Movies & Shows",
                                            subtitle = "${discoverItems.size} fresh picks loaded for you"
                                        )
                                    }
                                }
                                val discoverRows = discoverItems.chunked(TvGridColumns)
                                itemsIndexed(
                                    discoverRows,
                                    key = { idx, row -> "tv_discover_row_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                    contentType = { _, _ -> "tv_poster_grid_row" }
                                ) { _, rowItems ->
                                    TvPosterGridRow(
                                        items = rowItems,
                                        columns = TvGridColumns,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia
                                    )
                                }
                            }

                            val hasAnyMovieShelf = heroBanners.isNotEmpty() ||
                                ultraHd4kItems.isNotEmpty() ||
                                newReleases.isNotEmpty() ||
                                banglaShelfItems.size >= 3 ||
                                indianShelfItems.size >= 3 ||
                                webSeriesShelfItems.size >= 3 ||
                                trendingMovies.isNotEmpty() ||
                                trendingSeries.isNotEmpty() ||
                                animeItems.size >= 3 ||
                                kMoviesAndSeries.isNotEmpty() ||
                                movieBoxHomeSections.isNotEmpty() ||
                                extraServerSections.isNotEmpty() ||
                                curatedSections.isNotEmpty() ||
                                discoverItems.isNotEmpty()

                            if (!hasAnyMovieShelf) {
                                item(key = "tv_shelves_warming", contentType = "tv_loading") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 36.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = PureWhite,
                                                strokeWidth = 2.4.dp,
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Text(
                                                text = "Loading movies & shows…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                }
                            } else if (homeState.canLoadMoreDiscover) {
                                item(key = "tv_load_more", contentType = "tv_load_more") {
                                    TvLoadMoreButton(
                                        isLoading = homeState.isLoadingDiscoverMore,
                                        label = "Load More Movies & Shows",
                                        onClick = onLoadMoreHomeDiscover
                                    )
                                }
                            }
                            }
                        }
                    }
                }
            }
        }

        // Navigation, Search, Server switcher, Vault, and Settings now all live in TvTopNavBar.
        // Zero duplicate floating buttons overlapping the hero artwork!
    }

    if (showRemoveAllHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveAllHistoryDialog = false },
            containerColor = ObsidianCard,
            titleContentColor = PureWhite,
            textContentColor = TextSecondary,
            title = { Text("Remove all Continue Watching?") },
            text = { Text("This clears all titles from your Continue Watching row.") },
            confirmButton = {
                Button(
                    onClick = {
                        showRemoveAllHistoryDialog = false
                        pendingFocusHistory = null
                        spotlightState.focusedHistory = null
                        onClearHistory()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaRed, contentColor = PureWhite),
                    modifier = Modifier.tvFocusHighlight(CircleShape, PureWhite)
                ) {
                    Text("Remove All")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRemoveAllHistoryDialog = false },
                    modifier = Modifier.tvFocusHighlight(CircleShape, PureWhite)
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

private fun curatedSectionSubtitle(sectionId: String): String? = when (sectionId) {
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

@Composable
private fun TvHeroSlot(
    spotlightState: TvSpotlightState,
    heroBanners: List<MediaItem>,
    isHeroVisible: Boolean,
    onOpenMedia: (MediaItem) -> Unit,
    onResumeHistory: (WatchHistoryItem) -> Unit,
    playFocusRequester: FocusRequester,
    entryFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null
) {
    val safeIndex = if (heroBanners.isNotEmpty()) spotlightState.heroBannerIndex.coerceIn(0, heroBanners.lastIndex) else 0
    val item = spotlightState.focusedItem ?: heroBanners.getOrNull(safeIndex) ?: return
    val historyEntry = spotlightState.focusedHistory
    var isThumbFocused by remember { mutableStateOf(false) }

    val heroCount = heroBanners.take(8).size
    LaunchedEffect(heroCount, safeIndex, isThumbFocused, spotlightState.focusedHistory, isHeroVisible) {
        if (!isHeroVisible || heroCount <= 1 || isThumbFocused || spotlightState.focusedHistory != null) return@LaunchedEffect
        delay(12_000L)
        val nextIdx = (safeIndex + 1) % heroCount
        val nextItem = heroBanners.getOrNull(nextIdx) ?: return@LaunchedEffect
        spotlightState.focusedHistory = null
        spotlightState.focusedItem = nextItem
        spotlightState.heroBannerIndex = nextIdx
    }

    TvHero(
        item = item,
        heroBanners = heroBanners.take(8),
        historyEntry = historyEntry,
        bannerIndex = safeIndex.coerceIn(0, (heroCount - 1).coerceAtLeast(0)),
        onSelectBanner = { idx, bannerItem ->
            spotlightState.focusedHistory = null
            spotlightState.focusedItem = bannerItem
            spotlightState.heroBannerIndex = idx
        },
        onThumbFocusChanged = { focused -> isThumbFocused = focused },
        onPlayClick = {
            if (historyEntry != null) {
                onResumeHistory(historyEntry)
            } else {
                onOpenMedia(item)
            }
        },
        onOpenPoster = onOpenMedia,
        playFocusRequester = playFocusRequester,
        entryFocusRequester = entryFocusRequester,
        upFocusRequester = upFocusRequester,
        downFocusRequester = downFocusRequester
    )
}

@Composable
private fun TvHero(
    item: MediaItem,
    heroBanners: List<MediaItem>,
    historyEntry: WatchHistoryItem?,
    bannerIndex: Int,
    onSelectBanner: (Int, MediaItem) -> Unit,
    onThumbFocusChanged: (Boolean) -> Unit,
    onPlayClick: () -> Unit,
    onOpenPoster: (MediaItem) -> Unit,
    playFocusRequester: FocusRequester,
    entryFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val isLowRamTv = remember(context) { context.isLowRamHardware() }
    var heroCardFocused by remember { mutableStateOf(false) }
    val thumbListState = rememberLazyListState()
    LaunchedEffect(bannerIndex, heroBanners.size) {
        if (heroBanners.isNotEmpty() && bannerIndex in heroBanners.indices) {
            runCatching { thumbListState.scrollToItem(bannerIndex) }
        }
    }

    val ratingText = remember(item.rating) {
        item.rating.trim().takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
    }
    val yearText = remember(item.year, item.id) {
        item.year.ifBlank {
            val yr = item.extractReleaseYear()
            if (yr > 0) yr.toString() else ""
        }
    }
    val genresLine = remember(item.genres) {
        item.genres.filter { it.isNotBlank() }.take(3).joinToString(", ")
    }
    val heroArtUrl = remember(item.id, item.backdropUrl, item.posterUrl) {
        item.backdropUrl.ifBlank { item.posterUrl }.trim()
    }
    val heroReqW = if (isLowRamTv) 512 else 640
    val heroReqH = if (isLowRamTv) 288 else 360
    val heroImageRequest = remember(heroArtUrl, heroReqW, heroReqH) {
        ImageRequest.Builder(context)
            .data(heroArtUrl)
            .memoryCacheKey("$heroArtUrl@hero_${heroReqW}x${heroReqH}")
            .diskCacheKey(heroArtUrl)
            .size(heroReqW, heroReqH)
            .precision(Precision.INEXACT)
            .allowRgb565(true)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }
    val heroCardShape = RoundedCornerShape(14.dp)

    // Split cinematic Hero stage matching the requested TV layout:
    // Left = full crisp rounded artwork card | Right = big Title + Meta + live mini-poster switcher strip
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(270.dp)
            .clipToBounds()
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp)
            .testTag("tv_hero_banner"),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // LEFT: Large rounded hero artwork card (click to play/open, crisp cyan ring on focus)
        Box(
            modifier = Modifier
                .weight(0.56f)
                .fillMaxHeight()
                .focusRequester(playFocusRequester)
                .then(
                    if (entryFocusRequester != null) {
                        Modifier.focusRequester(entryFocusRequester)
                    } else {
                        Modifier
                    }
                )
                .safeDirectionalFocus(
                    up = upFocusRequester,
                    down = downFocusRequester
                )
                .onFocusChanged { heroCardFocused = it.isFocused || it.hasFocus }
                .clip(heroCardShape)
                .background(Color(0xFF181A21), heroCardShape)
                .border(
                    width = 2.4.dp,
                    color = if (heroCardFocused) TvFocusCyan else Color.White.copy(alpha = 0.14f),
                    shape = heroCardShape
                )
                .clickable(onClick = onPlayClick)
                .testTag("tv_hero_play")
        ) {
            if (heroArtUrl.isNotBlank()) {
                AsyncImage(
                    model = heroImageRequest,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(0f, -0.2f),
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Subtle bottom sheen only so artwork remains vivid and uncropped edge-to-edge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                        )
                    )
            )
            // Sleek tiny play pill in bottom-left when resuming or focused
            if (heroCardFocused || historyEntry != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(if (heroCardFocused) TvFocusCyan else PureWhite)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color(0xFF070B16),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (historyEntry != null) "Resume" else "Play Now",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        ),
                        color = Color(0xFF070B16),
                        maxLines = 1
                    )
                }
            }
        }

        // RIGHT: Title + metadata strip + horizontal mini poster carousel
        Column(
            modifier = Modifier
                .weight(0.44f)
                .fillMaxHeight()
                .padding(top = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 23.sp,
                        lineHeight = 27.sp,
                        letterSpacing = (-0.4).sp
                    ),
                    color = PureWhite,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (item.mediaType == MediaCategoryType.MOVIE) {
                            CinedorIcons.Movie
                        } else {
                            CinedorIcons.LiveTv
                        },
                        contentDescription = null,
                        tint = PureWhite.copy(alpha = 0.72f),
                        modifier = Modifier.size(14.dp)
                    )
                    if (!ratingText.isNullOrBlank()) {
                        Text(
                            text = "|",
                            color = PureWhite.copy(alpha = 0.30f),
                            fontSize = 11.sp
                        )
                        Text(
                            text = "★ $ratingText",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = CinemaGold,
                            maxLines = 1
                        )
                    }
                    if (yearText.isNotBlank()) {
                        Text(
                            text = "|",
                            color = PureWhite.copy(alpha = 0.30f),
                            fontSize = 11.sp
                        )
                        Text(
                            text = yearText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp
                            ),
                            color = PureWhite.copy(alpha = 0.80f),
                            maxLines = 1
                        )
                    }
                    if (genresLine.isNotBlank()) {
                        Text(
                            text = "|",
                            color = PureWhite.copy(alpha = 0.30f),
                            fontSize = 11.sp
                        )
                        Text(
                            text = genresLine,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp
                            ),
                            color = PureWhite.copy(alpha = 0.74f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Bottom mini poster strip — auto-scrolls with hero and lets user switch manually on focus!
            if (heroBanners.isNotEmpty()) {
                LazyRow(
                    state = thumbListState,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    contentPadding = PaddingValues(end = 4.dp)
                ) {
                    itemsIndexed(
                        items = heroBanners,
                        key = { idx, b -> "tv_hero_thumb_${b.source}_${b.id}_$idx" },
                        contentType = { _, _ -> "tv_hero_thumb" }
                    ) { idx, banner ->
                        val isActive = idx == bannerIndex && banner.id == item.id
                        TvHeroMiniPoster(
                            item = banner,
                            isActive = isActive,
                            isLowRamTv = isLowRamTv,
                            onFocusChanged = { nowFocused ->
                                onThumbFocusChanged(nowFocused)
                                if (nowFocused) onSelectBanner(idx, banner)
                            },
                            onClick = { onOpenPoster(banner) },
                            upFocusRequester = upFocusRequester,
                            downFocusRequester = downFocusRequester
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvHeroMiniPoster(
    item: MediaItem,
    isActive: Boolean,
    isLowRamTv: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    val thumbUrl = remember(item.posterUrl, item.backdropUrl) {
        item.posterUrl.ifBlank { item.backdropUrl }.trim()
    }
    val thumbReq = remember(thumbUrl) {
        ImageRequest.Builder(context)
            .data(thumbUrl)
            .memoryCacheKey("$thumbUrl@herothumb")
            .diskCacheKey(thumbUrl)
            .size(140, 200)
            .precision(Precision.INEXACT)
            .allowRgb565(true)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }
    val borderWidth = if (focused) 2.2.dp else if (isActive) 1.6.dp else 0.75.dp
    val borderColor = when {
        focused -> TvFocusCyan
        isActive -> PureWhite.copy(alpha = 0.90f)
        else -> Color.White.copy(alpha = 0.14f)
    }

    Box(
        modifier = Modifier
            .width(84.dp)
            .height(122.dp)
            .safeDirectionalFocus(
                up = upFocusRequester,
                down = downFocusRequester
            )
            .onFocusChanged {
                val nowFocused = it.isFocused || it.hasFocus
                focused = nowFocused
                onFocusChanged(nowFocused)
            }
            .clip(shape)
            .background(Color(0xFF181A21), shape)
            .border(borderWidth, borderColor, shape)
            .clickable(onClick = onClick)
    ) {
        if (thumbUrl.isNotBlank()) {
            AsyncImage(
                model = thumbReq,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (item.languageBadge.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xB3070B16))
                    .padding(horizontal = 4.dp, vertical = 1.5.dp)
            ) {
                Text(
                    text = item.languageBadge.take(6),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 8.5.sp
                    ),
                    color = PureWhite,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TvContinueWatchingRow(
    history: List<WatchHistoryItem>,
    onResumeHistory: (WatchHistoryItem) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onRequestRemoveAll: () -> Unit,
    onItemFocused: ((WatchHistoryItem) -> Unit)? = null,
    firstCardModifier: Modifier = Modifier,
    upFocusRequester: FocusRequester? = null
) {
    val cardHeight = 72.dp
    val shape = RoundedCornerShape(10.dp)
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 16.dp),
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Leading "Continue watching" clock intro tile (compact CineNova dark glass style)
        item(key = "tv_cw_intro_tile", contentType = "tv_cw_intro") {
            var introFocused by remember { mutableStateOf(false) }
            val latest = history.firstOrNull()
            Row(
                modifier = Modifier
                    .width(148.dp)
                    .height(cardHeight)
                    .then(firstCardModifier)
                    .onFocusChanged { introFocused = it.isFocused || it.hasFocus }
                    .clip(shape)
                    .background(Color(0xFF181A21), shape)
                    .border(
                        width = if (introFocused) 2.2.dp else 0.8.dp,
                        color = if (introFocused) TvFocusCyan else Color.White.copy(alpha = 0.12f),
                        shape = shape
                    )
                    .clickable {
                        if (latest != null) onResumeHistory(latest)
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Continue\nwatching",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        lineHeight = 15.5.sp
                    ),
                    color = PureWhite,
                    maxLines = 2
                )
                androidx.compose.foundation.Canvas(modifier = Modifier.size(34.dp)) {
                    val r = size.minDimension / 2f
                    val center = androidx.compose.ui.geometry.Offset(r, r)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.12f),
                        radius = r,
                        center = center
                    )
                    drawCircle(
                        color = if (introFocused) TvFocusCyan.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.28f),
                        radius = r - 2.dp.toPx(),
                        center = center,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                    )
                    drawLine(
                        color = PureWhite.copy(alpha = 0.88f),
                        start = center,
                        end = androidx.compose.ui.geometry.Offset(r, r * 0.48f),
                        strokeWidth = 2.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                    )
                    drawLine(
                        color = PureWhite.copy(alpha = 0.88f),
                        start = center,
                        end = androidx.compose.ui.geometry.Offset(r * 1.38f, r * 1.24f),
                        strokeWidth = 2.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                    )
                }
            }
        }

        itemsIndexed(
            history.take(15),
            key = { idx, entry -> "tv_cw_${entry.id}_$idx" },
            contentType = { _, _ -> "tv_continue_card" }
        ) { _, entry ->
            TvContinueWatchingCard(
                entry = entry,
                cardHeight = cardHeight,
                onClick = { onResumeHistory(entry) },
                onRemove = { onRemoveHistory(entry.id) },
                onFocused = { onItemFocused?.invoke(entry) },
                upFocusRequester = upFocusRequester
            )
        }

        // Compact Clear All button cleanly at the end of the row (preserves full Clear functionality!)
        item(key = "tv_cw_clear_all", contentType = "tv_cw_clear") {
            var clearFocused by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .width(74.dp)
                    .height(cardHeight)
                    .safeDirectionalFocus(up = upFocusRequester)
                    .onFocusChanged { clearFocused = it.isFocused || it.hasFocus }
                    .clip(shape)
                    .background(if (clearFocused) CinemaRed.copy(alpha = 0.28f) else Color(0xFF181A21), shape)
                    .border(
                        width = if (clearFocused) 2.dp else 0.8.dp,
                        color = if (clearFocused) TvFocusCyan else Color.White.copy(alpha = 0.12f),
                        shape = shape
                    )
                    .clickable(onClick = onRequestRemoveAll)
                    .testTag("tv_continue_remove_all"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear Continue Watching",
                    tint = if (clearFocused) PureWhite else Color(0xFFFF8F8F),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Clear",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    ),
                    color = if (clearFocused) PureWhite else Color(0xFFFFB4B4),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TvContinueWatchingCard(
    entry: WatchHistoryItem,
    cardHeight: Dp,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onFocused: (() -> Unit)? = null,
    upFocusRequester: FocusRequester? = null
) {
    val progress = entry.progressFraction.coerceIn(0f, 1f)
    val percent = (progress * 100f).toInt().coerceIn(0, 100)
    val isSeries = entry.mediaType != MediaCategoryType.MOVIE.wireValue ||
        entry.season > 1 || entry.episode > 1
    val statusText = remember(entry, percent, isSeries) {
        if (isSeries) {
            "S${entry.season.coerceAtLeast(1)} E${entry.episode.coerceAtLeast(1)} • $percent%"
        } else {
            "$percent% watched"
        }
    }
    val cardShape = RoundedCornerShape(10.dp)
    var isFocused by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .width(204.dp)
            .height(cardHeight)
            .safeDirectionalFocus(up = upFocusRequester)
            .onFocusChanged { state ->
                val now = state.isFocused || state.hasFocus
                if (now && !isFocused) onFocused?.invoke()
                isFocused = now
            }
            .clip(cardShape)
            .background(Color(0xFF181A21), cardShape)
            .border(
                width = if (isFocused) 2.2.dp else 0.8.dp,
                color = if (isFocused) TvFocusCyan else Color.White.copy(alpha = 0.12f),
                shape = cardShape
            )
            .clickable(onClick = onClick)
            .testTag("tv_continue_watching_card_${entry.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left compact vertical poster thumbnail
        Box(
            modifier = Modifier
                .width(52.dp)
                .fillMaxHeight()
                .background(Color(0xFF162038))
        ) {
            CinedorPosterImage(
                primaryUrl = entry.posterUrl,
                fallbackUrl = entry.posterUrl,
                title = entry.title,
                alignment = BiasAlignment(0f, -0.45f),
                targetWidthPx = 140,
                targetHeightPx = 196,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Right compact title + thin progress bar + watched percentage
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp
                ),
                color = PureWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    if (progress > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress.coerceAtLeast(0.04f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(CinemaRed)
                        )
                    }
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = TextSecondary.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TvPosterShelf(
    title: String,
    subtitle: String? = null,
    keyPrefix: String,
    items: List<MediaItem>,
    onOpenMedia: (MediaItem) -> Unit,
    ranked: Boolean = false,
    onSeeAll: (() -> Unit)? = null,
    cardWidth: Dp = 114.dp,
    onItemFocused: ((MediaItem) -> Unit)? = null,
    firstItemModifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    ) {
        TvSectionHeader(
            title = title,
            subtitle = subtitle,
            actionLabel = if (onSeeAll != null) "See All" else null,
            onActionClick = onSeeAll
        )
        Spacer(modifier = Modifier.height(8.dp))
        val rowState = rememberLazyListState()
        val context = LocalContext.current
        val isLowRam = remember(context) { context.isLowRamHardware() }
        // Pre-warm the next 4 offscreen posters into Coil's cache while D-Pad browsing so cards appear instantly
        LaunchedEffect(rowState, items) {
            if (isLowRam) return@LaunchedEffect
            val loader = Coil.imageLoader(context)
            snapshotFlow {
                rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            }.distinctUntilChanged().collect { lastIdx ->
                val start = (lastIdx + 1).coerceAtLeast(0)
                val end = (lastIdx + 4).coerceAtMost(items.lastIndex)
                for (i in start..end) {
                    val url = items[i].posterUrl.trim()
                    if (url.isNotBlank()) {
                        val req = ImageRequest.Builder(context)
                            .data(url)
                            .memoryCacheKey("$url@190x285")
                            .diskCacheKey(url)
                            .size(190, 285)
                            .precision(Precision.INEXACT)
                            .allowRgb565(true)
                            .allowHardware(false)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .build()
                        loader.enqueue(req)
                    }
                }
            }
        }
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(
                items,
                key = { idx, item -> "${keyPrefix}_${item.source}_${item.id}_$idx" },
                contentType = { _, _ -> "tv_poster_card" }
            ) { idx, item ->
                PosterCard(
                    item = item,
                    onClick = { onOpenMedia(item) },
                    cardWidth = cardWidth,
                    rankNumber = if (ranked && idx < 10) idx + 1 else null,
                    highlightRating = false,
                    onFocused = { onItemFocused?.invoke(item) },
                    modifier = if (idx == 0) firstItemModifier else Modifier
                )
            }
        }
    }
}

@Composable
private fun TvSportsShelf(
    matches: List<SportsMatch>,
    onSportsClick: (SportsMatch) -> Unit,
    onSeeAll: () -> Unit
) {
    if (matches.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 22.dp)
    ) {
        TvSectionHeader(
            title = "Live Sports",
            subtitle = "Cricket, Football, WWE & Sports TV",
            actionLabel = "See All",
            onActionClick = onSeeAll
        )
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(
                matches,
                key = { _, match -> "tv_sports_${match.id}" },
                contentType = { _, _ -> "tv_sports_card" }
            ) { _, match ->
                SportsMatchCard(
                    match = match,
                    onClick = { onSportsClick(match) },
                    cardWidth = 330.dp
                )
            }
        }
    }
}

@Composable
private fun TvUpcomingShelf(
    items: List<MediaItem>,
    reminderIds: Set<String>,
    onToggleReminder: (MediaItem) -> Unit,
    onOpenMedia: (MediaItem) -> Unit,
    onSeeAll: () -> Unit
) {
    if (items.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 22.dp)
    ) {
        TvSectionHeader(
            title = "Coming Soon",
            subtitle = "Upcoming premieres & release reminders",
            actionLabel = "See All",
            onActionClick = onSeeAll
        )
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(
                items,
                key = { idx, item -> "tv_upcoming_${item.id}_$idx" },
                contentType = { _, _ -> "tv_upcoming_card" }
            ) { _, item ->
                val docId = remember(item.id, item.title) { sanitizeLocalDocId(item.id, item.title) }
                UpcomingReleaseCard(
                    item = item,
                    isReminded = reminderIds.contains(item.id) || reminderIds.contains(docId),
                    onToggleReminder = { onToggleReminder(item) },
                    onClick = { onOpenMedia(item) },
                    cardWidth = 144.dp
                )
            }
        }
    }
}

private data class TvCategoryCardSpec(
    val label: String,
    val startColor: Color,
    val endColor: Color,
    val onClick: () -> Unit
)

@Composable
private fun TvGenreChips(
    onSelectTab: (String) -> Unit,
    onOpenSection: (title: String, categoryPath: String, items: List<MediaItem>) -> Unit,
    onOpenSearch: () -> Unit,
    firstCardModifier: Modifier = Modifier
) {
    val cards = remember(onSelectTab, onOpenSection, onOpenSearch) {
        listOf(
            TvCategoryCardSpec("All Movies", Color(0xFF4756D6), Color(0xFF7B3FA8)) { onSelectTab("Movies") },
            TvCategoryCardSpec("All Series", Color(0xFF1F7A8C), Color(0xFF2EA37B)) { onSelectTab("Series") },
            TvCategoryCardSpec("Bollywood", Color(0xFF0E7490), Color(0xFF2563EB)) { onOpenSection("Bollywood Blockbusters", "genre:bollywood", emptyList()) },
            TvCategoryCardSpec("Hollywood", Color(0xFF1E3A8A), Color(0xFF6D28D9)) { onOpenSection("Hollywood Hits", "genre:hollywood", emptyList()) },
            TvCategoryCardSpec("Bangla Natok", Color(0xFF9F1239), Color(0xFFBE4B1F)) { onSelectTab("Natok") },
            TvCategoryCardSpec("Bengali Cinema", Color(0xFF047857), Color(0xFF0F766E)) { onOpenSection("Bengali & Kolkata Cinema", "genre:bengali", emptyList()) },
            TvCategoryCardSpec("K-Drama", Color(0xFF6D28D9), Color(0xFFDB2777)) { onSelectTab("Dramas") },
            TvCategoryCardSpec("Top Anime", Color(0xFFB45309), Color(0xFFDC2626)) { onSelectTab("Anime") },
            TvCategoryCardSpec("Action & Sci-Fi", Color(0xFF334155), Color(0xFF0284C7)) { onOpenSection("Action & Sci-Fi", "genre:action", emptyList()) },
            TvCategoryCardSpec("Horror", Color(0xFF450A0A), Color(0xFF991B1B)) { onOpenSection("Horror & Supernatural", "genre:horror", emptyList()) },
            TvCategoryCardSpec("Thriller", Color(0xFF1E293B), Color(0xFF475569)) { onOpenSection("Thriller & Crime", "genre:thriller", emptyList()) },
            TvCategoryCardSpec("Explore All", Color(0xFF0F172A), Color(0xFF1D4ED8)) { onOpenSearch() }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
    ) {
        TvSectionHeader(title = "Categories")
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(
                cards,
                key = { _, c -> "tv_cat_card_${c.label}" },
                contentType = { _, _ -> "tv_category_card" }
            ) { idx, card ->
                TvCategoryGradientCard(
                    spec = card,
                    modifier = if (idx == 0) firstCardModifier else Modifier
                )
            }
        }
    }
}

@Composable
private fun TvCategoryGradientCard(
    spec: TvCategoryCardSpec,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    val brush = remember(spec.startColor, spec.endColor) {
        Brush.linearGradient(colors = listOf(spec.startColor, spec.endColor))
    }
    Box(
        modifier = modifier
            .width(146.dp)
            .height(58.dp)
            .then(
                if (focused) {
                    Modifier.graphicsLayer {
                        scaleX = 1.05f
                        scaleY = 1.05f
                    }
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(shape)
            .background(brush, shape)
            .border(
                width = if (focused) 2.5.dp else 0.85.dp,
                color = if (focused) TvFocusCyan else Color.White.copy(alpha = 0.18f),
                shape = shape
            )
            .clickable(onClick = spec.onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        Text(
            text = spec.label,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                letterSpacing = 0.1.sp
            ),
            color = PureWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TvSubTabRow(
    tabs: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    keyPrefix: String,
    upFocusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null,
    entryFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(
            tabs,
            key = { _, tab -> "${keyPrefix}_$tab" },
            contentType = { _, _ -> "tv_subtab" }
        ) { idx, tab ->
            TvActionChip(
                label = tab,
                selected = selected == tab,
                onClick = { onSelect(tab) },
                modifier = Modifier
                    .then(
                        if (idx == 0 && entryFocusRequester != null) {
                            Modifier.focusRequester(entryFocusRequester)
                        } else {
                            Modifier
                        }
                    )
                    .safeDirectionalFocus(
                        up = upFocusRequester,
                        left = if (idx == 0) leftFocusRequester else null,
                        down = downFocusRequester
                    )
            )
        }
    }
}

@Composable
private fun TvPosterGridRow(
    items: List<MediaItem>,
    columns: Int,
    onOpenMedia: (MediaItem) -> Unit,
    onItemFocused: ((MediaItem) -> Unit)? = null,
    firstItemModifier: Modifier = Modifier
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEachIndexed { idx, media ->
            PosterCard(
                item = media,
                onClick = { onOpenMedia(media) },
                cardWidth = null,
                onFocused = { onItemFocused?.invoke(media) },
                modifier = Modifier
                    .weight(1f)
                    .then(if (idx == 0) firstItemModifier else Modifier)
            )
        }
        repeat(columns - items.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TvSectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(CircleShape)
                    .background(CinemaRed)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        letterSpacing = (-0.25).sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (actionLabel != null && onActionClick != null) {
            val shape = RoundedCornerShape(8.dp)
            var focused by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .onFocusChanged { focused = it.isFocused }
                    .clip(shape)
                    .background(if (focused) TvFocusCyan.copy(alpha = 0.18f) else Color.Transparent)
                    .then(if (focused) Modifier.border(1.8.dp, TvFocusCyan, shape) else Modifier)
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    ),
                    color = PureWhite.copy(alpha = 0.86f),
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun TvHeaderBlock(
    title: String,
    subtitle: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 24.sp,
                letterSpacing = (-0.4).sp
            ),
            color = PureWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TvActionChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    showIndicator: Boolean = false,
    onClick: () -> Unit
) {
    val shape = CircleShape
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        focused -> TvFocusCyan
        selected -> Color.White.copy(alpha = 0.16f)
        else -> if (showIndicator) Color.Transparent else Color(0xFF141E35)
    }
    val borderColor = when {
        focused -> TvFocusCyan
        selected -> Color.White.copy(alpha = 0.34f)
        else -> if (showIndicator) Color.Transparent else Color.White.copy(alpha = 0.12f)
    }

    Box(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bgColor)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(if (focused) 1.4.dp else 0.8.dp, borderColor, shape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.5.sp,
                letterSpacing = 0.1.sp
            ),
            color = if (focused) Color(0xFF070B16) else if (selected) PureWhite else PureWhite.copy(alpha = 0.72f),
            maxLines = 1
        )
    }
}

@Composable
private fun TvLoadMoreButton(
    isLoading: Boolean,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        val shape = RoundedCornerShape(10.dp)
        var focused by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .onFocusChanged { focused = it.isFocused }
                .clip(shape)
                .background(if (focused) TvFocusCyan.copy(alpha = 0.20f) else ObsidianCard)
                .then(if (focused) Modifier.border(2.dp, TvFocusCyan, shape) else Modifier.border(0.8.dp, GlassHairline, shape))
                .clickable { if (!isLoading) onClick() }
                .padding(horizontal = 26.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = PureWhite,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Loading more…",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = PureWhite,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                    color = PureWhite
                )
            }
        }
    }
}

@Composable
private fun TvHomeLoadingState() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(440.dp)
            .background(Color(0xFF0A1020)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                color = PureWhite,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = "Loading CineNova…",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun TvEmptyState(
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp),
            color = TextPrimary
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = TextMuted
        )
    }
}
