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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.data.model.MainstreamRegionFilter
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.example.data.model.SportsMatch
import com.example.data.model.canonicalDedupeKey
import com.example.data.model.currentDeviceDateIso
import com.example.data.model.deduplicateByCanonicalTitle
import com.example.data.model.extractReleaseYear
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
import com.example.ui.components.tvFocusHighlight
import com.example.ui.components.tvFocusableCard
import coil.Coil
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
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
import com.example.ui.viewmodel.HomeUiState
import com.example.ui.viewmodel.UiState

private val TvBaseTabs = listOf("All", "Movies", "Series", "4K", "Anime", "18+", "Upcoming")
private val TV_4K_TITLE_REGEX = Regex("""(?i)\b(4k|2160p|ds4k|uhd)\b""")
private val TvBanglaSubTabs = listOf("Natok", "Music", "Dramas")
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
    scrollToTopTick: Int = 0,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val successFeed = (homeState.feedState as? UiState.Success)?.data
    val visibleTabs = remember(preferences.safeMode, remoteConfig?.adultTabEnabled, remoteConfig?.hiddenCategoryTabs, remoteConfig?.categoryTabOrder) {
        buildVisibleTvTabs(preferences.safeMode, remoteConfig)
    }
    val reminderIds = remember(reminders) {
        reminders.map { it.contentId }.toSet() + reminders.map { it.id }.toSet()
    }
    val spotlightState = remember { TvSpotlightState() }
    val topBarFocusRequester = remember { FocusRequester() }
    val heroPlayFocusRequester = remember { FocusRequester() }
    val firstRowFocusRequester = remember { FocusRequester() }
    var pendingFocusMedia by remember { mutableStateOf<MediaItem?>(null) }
    var pendingFocusHistory by remember { mutableStateOf<WatchHistoryItem?>(null) }
    var showRemoveAllHistoryDialog by remember { mutableStateOf(false) }

    LaunchedEffect(preferences.safeMode, remoteConfig?.adultTabEnabled, visibleTabs, homeState.selectedTab) {
        val current = homeState.selectedTab
        val adultBlocked = current == "18+" && (preferences.safeMode || remoteConfig?.adultTabEnabled == false)
        val hiddenOnTv = current != "All" && current != "Live Sports" && current !in TvBanglaSubTabs && current !in visibleTabs
        if (adultBlocked || hiddenOnTv) {
            onSelectTab("All")
        }
    }
    LaunchedEffect(homeState.selectedTab) {
        pendingFocusMedia = null
        pendingFocusHistory = null
        spotlightState.focusedItem = null
        spotlightState.focusedHistory = null
        listState.scrollToItem(0)
    }
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) {
            runCatching { listState.animateScrollToItem(0) }
        }
    }

    val heroPool = remember(successFeed) {
        if (successFeed == null) {
            emptyList()
        } else {
            val trending = successFeed.trendingItems
            val sections = successFeed.sections.filterNot { it.isUpcoming }.flatMap { it.items }
            (trending + sections)
                .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
                .deduplicateByCanonicalTitle()
        }
    }

    // Exact MovieBox Home operatingList sections in live MovieBox order
    val movieBoxHomeSections = remember(successFeed?.sections) {
        successFeed?.sections.orEmpty()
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

    val extraServerSections = remember(successFeed?.sections, movieBoxHomeSections) {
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
                        !sec.items.firstOrNull()?.source.equals("moviebox", ignoreCase = true))
            }
            .distinctBy { it.title.lowercase().trim() }
    }

    val heroBanners = remember(successFeed, homeState.updates24h, remoteConfig?.pinnedHeroItems, heroPool) {
        val pinned = remoteConfig?.pinnedHeroItems.orEmpty()
        val pinnedKeys = pinned.map { it.canonicalDedupeKey() }.toSet()
        // Keep exact MovieBox Home banner order first (after admin pinned picks)
        val mbBanners = successFeed?.banners.orEmpty()
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .filter { it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank() }
            .distinctBy { it.canonicalDedupeKey() }
        val fallbackPool = (homeState.updates24h + heroPool)
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .filter { it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank() }
            .filterNot { it.canonicalDedupeKey() in pinnedKeys }
            .distinctBy { it.canonicalDedupeKey() }
        (pinned + mbBanners + fallbackPool).distinctBy { it.canonicalDedupeKey() }.take(10)
    }

    // Row 1: Latest Releases (strictly clean HD & OTT releases — hall/CAM prints separated into Hall Released row)
    val newReleases = remember(heroPool, homeState.curatedShelves, homeState.updates24h, successFeed?.upcomingItems) {
        val todayIso = currentDeviceDateIso()
        val upcomingKeys = successFeed?.upcomingItems.orEmpty()
            .flatMap { listOf(it.id, it.title.lowercase().trim(), it.canonicalDedupeKey()) }
            .toSet()
        fun MediaItem.isCleanTvRelease(): Boolean =
            !isHallPrintRelease() &&
                !isUnreleasedOrUpcoming(upcomingKeys, todayIso) &&
                !MainstreamRegionFilter.isForeignOrNicheSpam(this)

        val curated = homeState.curatedShelves
            .firstOrNull { it.id == "curated_new_2026" }?.items.orEmpty()
            .filter { it.isCleanTvRelease() }
        val updates = homeState.updates24h
            .filter { it.isCleanTvRelease() }
        val pool = heroPool
            .filter { it.isCleanTvRelease() }

        val primary = (updates.filter { it.extractReleaseYear() >= 2026 } +
            curated.filter { it.extractReleaseYear() >= 2026 } +
            pool.filter { it.extractReleaseYear() >= 2026 }.sortedByDescending { it.releaseDateSortKey() })
            .deduplicateByCanonicalTitle()
        val filled = if (primary.size >= 10) {
            primary
        } else {
            (primary + (updates + curated + pool)
                .filter { it.extractReleaseYear() == 2025 }
                .sortedByDescending { it.releaseDateSortKey() })
                .deduplicateByCanonicalTitle()
        }
        filled.take(16)
    }

    // Row 3: K-Movies & Series (Korean blockbusters, K-Dramas & Asian series)
    val kMoviesAndSeries = remember(heroPool, homeState.curatedShelves, homeState.updates24h, successFeed) {
        val curatedKdrama = homeState.curatedShelves
            .firstOrNull { it.id == "curated_kdrama" }
            ?.items.orEmpty()
        val extraPool = (homeState.updates24h + heroPool + successFeed?.sections.orEmpty().flatMap { it.items })
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !it.isHallPrintRelease() && it.isKoreanMedia() }
        (curatedKdrama + extraPool)
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
            .deduplicateByCanonicalTitle()
            .take(18)
    }

    // Row 5: 4K Ultra HD (promoted near the top right after OTT)
    val ultraHd4kItems = remember(heroPool, homeState.curatedShelves, homeState.updates24h, successFeed) {
        val curated4k = homeState.curatedShelves
            .firstOrNull { it.id == "curated_4k_uhd" }
            ?.items.orEmpty()
        val extra4k = (homeState.updates24h + heroPool + successFeed?.sections.orEmpty().flatMap { it.items })
            .filter { item ->
                val q = item.qualityBadge.uppercase()
                item.hasResource && !CategoryPurityFilter.isAdultLeak(item) && !item.isHallPrintRelease() && (
                    q.contains("4K") || q.contains("2160") || q.contains("UHD") || q.contains("DS4K") ||
                        TV_4K_TITLE_REGEX.containsMatchIn(item.title)
                    )
            }
        (curated4k + extra4k)
            .filterNot { CategoryPurityFilter.isAdultLeak(it) || it.isHallPrintRelease() }
            .deduplicateByCanonicalTitle()
            .take(18)
    }

    // Row 6: Hall Released (dedicated theatre / CAM / HDTS / HDTC / PreDVD hall-print releases)
    val hallReleasedItems = remember(heroPool, homeState.curatedShelves, homeState.updates24h, successFeed) {
        val rawPool = homeState.updates24h +
            homeState.curatedShelves.flatMap { it.items } +
            heroPool +
            successFeed?.sections.orEmpty().flatMap { it.items }
        rawPool
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && it.isHallPrintRelease() }
            .deduplicateByCanonicalTitle()
            .sortedByDescending { it.releaseDateSortKey() }
            .take(18)
    }

    val trendingMovies = remember(heroPool, successFeed) {
        val ordered = (successFeed?.trendingItems.orEmpty() + heroPool).deduplicateByCanonicalTitle()
        val movies = ordered.filter {
            it.mediaType == MediaCategoryType.MOVIE ||
                (it.mediaType != MediaCategoryType.SERIES &&
                    it.mediaType != MediaCategoryType.ANIME &&
                    it.mediaType != MediaCategoryType.DRAMA)
        }
        movies.ifEmpty { ordered }.take(16)
    }

    val trendingSeries = remember(heroPool, successFeed) {
        val ordered = (successFeed?.trendingItems.orEmpty() + heroPool).deduplicateByCanonicalTitle()
        val series = ordered.filter {
            it.mediaType == MediaCategoryType.SERIES ||
                it.mediaType == MediaCategoryType.ANIME ||
                it.mediaType == MediaCategoryType.DRAMA
        }
        series.ifEmpty { ordered }.take(16)
    }

    val recommended = remember(heroPool, history, watchlist) {
        val watchedIds = (history.map { it.contentId } + history.map { it.id }).toSet()
        val watchedTitles = history.map { it.title.lowercase().trim() }.toSet()
        heroPool.filter {
            it.posterUrl.isNotBlank() && it.id !in watchedIds && it.title.lowercase().trim() !in watchedTitles
        }.ifEmpty { heroPool }.take(16)
    }

    val topRated = remember(heroPool) {
        heroPool.filter { (it.rating.toDoubleOrNull() ?: 0.0) >= 7.2 }
            .sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
            .take(16)
    }

    val animeItems = remember(heroPool, homeState.curatedShelves) {
        val curated = homeState.curatedShelves.firstOrNull { it.id == "curated_anime" }?.items.orEmpty()
        (curated + heroPool.filter {
            it.mediaType == MediaCategoryType.ANIME || it.genres.any { g -> g.equals("anime", ignoreCase = true) }
        }).deduplicateByCanonicalTitle().take(16)
    }

    val curatedSections = remember(homeState.curatedShelves, movieBoxHomeSections) {
        val mbLowerTitles = movieBoxHomeSections.map { it.title.lowercase().trim() }.toSet()
        // TV Home uses only curated cinema shelves (no raw server dumps or YouTube Natok/Songs rows).
        homeState.curatedShelves
            .filterNot {
                it.id == "curated_new_2026" || it.id == "curated_anime" ||
                    it.id == "curated_kdrama" || it.id == "curated_4k_uhd" ||
                    it.id == "curated_music" || it.id == "yt_music_songs" ||
                    it.id == "yt_bangla_natok" || it.isUpcoming ||
                    it.title.lowercase().trim() in mbLowerTitles ||
                    (mbLowerTitles.any { t -> t.contains("bollywood") } && it.id == "curated_bollywood")
            }
            .filter { it.items.size >= 3 }
            .distinctBy { it.id }
            .distinctBy { it.title.lowercase().trim() }
            .take(5)
    }

    val discoverItems = remember(homeState.discoverMoreItems) {
        homeState.discoverMoreItems
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
            .deduplicateByCanonicalTitle()
    }

    val filteredTabItems = remember(homeState.filteredItems, homeState.selectedTab) {
        val pure = CategoryPurityFilter
            .filterForCategory(homeState.filteredItems, homeState.selectedTab)
            .deduplicateByCanonicalTitle()
        if (homeState.selectedTab == "18+") {
            pure.filter { !AdultContentFilter.isBlockedKidsOrFamily(it) }
                .sortedByDescending { it.releaseDateSortKey() }
        } else {
            pure.sortedByDescending { it.releaseDateSortKey() }
        }
    }

    val allSportsMatches = remember(successFeed) {
        successFeed?.sportsMatches.orEmpty().distinctBy { it.id }
    }
    val sportsLeagues = remember(allSportsMatches) {
        listOf("All") + allSportsMatches.map { it.league.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val sportsMatches = remember(allSportsMatches, homeState.selectedSportsLeague) {
        val selected = homeState.selectedSportsLeague
        if (selected.isBlank() || selected == "All") allSportsMatches
        else allSportsMatches.filter { it.league.equals(selected, ignoreCase = true) }
    }

    val tvUpcomingItems = remember(successFeed?.upcomingItems) {
        successFeed?.upcomingItems.orEmpty()
            .filterNot { CategoryPurityFilter.isAdultLeak(it) }
            .sortedByDescending { it.extractReleaseYear() }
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
            if (total >= 6 && lastVisible >= total - 3) {
                when (homeState.selectedTab) {
                    "All" -> if (homeState.canLoadMoreDiscover && !homeState.isLoadingDiscoverMore) {
                        onLoadMoreHomeDiscover()
                    }
                    "Movies", "4K", "Series", "Anime", "Dramas", "18+", "Natok", "Music" ->
                        if (homeState.canLoadMoreHomeTab && !homeState.isLoadingMoreHomeTab) {
                            onLoadMoreHomeTab()
                        }
                }
            }
        }
    }

    val isScrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 120 }
    }

    val context = LocalContext.current

    val catalogLookupById = remember(heroPool, heroBanners, newReleases) {
        (heroBanners + newReleases + heroPool).associateBy { it.id }
    }
    val catalogLookupByTitle = remember(heroPool, heroBanners, newReleases) {
        (heroBanners + newReleases + heroPool).associateBy { it.title.lowercase().trim() }
    }

    // Debounce hero & backdrop spotlight updates so rapid D-Pad navigation stays silky smooth
    LaunchedEffect(pendingFocusMedia, pendingFocusHistory, listState, catalogLookupById, catalogLookupByTitle) {
        val hist = pendingFocusHistory
        val media = pendingFocusMedia
        if (hist == null && media == null) return@LaunchedEffect
        delay(175L)
        while (listState.isScrollInProgress) {
            delay(80L)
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

    val onFocusMedia: (MediaItem) -> Unit = remember {
        { item ->
            pendingFocusHistory = null
            pendingFocusMedia = item
        }
    }
    val onFocusHistory: (WatchHistoryItem) -> Unit = remember {
        { entry ->
            pendingFocusMedia = null
            pendingFocusHistory = entry
        }
    }

    // Lightweight TV poster prewarm (skipped on low-RAM boxes to prevent startup RAM spikes)
    LaunchedEffect(successFeed) {
        val feed = successFeed ?: return@LaunchedEffect
        if (context.isLowRamHardware()) return@LaunchedEffect
        delay(420L)
        val loader = Coil.imageLoader(context)
        val firstPosters = (newReleases + trendingMovies + feed.trendingItems)
            .distinctBy { it.posterUrl }
            .take(6)
        firstPosters.forEach { item ->
            val url = item.posterUrl.ifBlank { item.backdropUrl }.trim()
            if (url.isNotBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .memoryCacheKey("$url@220x330")
                        .diskCacheKey(url)
                        .size(220, 330)
                        .precision(Precision.INEXACT)
                        .allowRgb565(true)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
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
    val tvAmbientGlowBrush = remember {
        Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color(0xFF172852).copy(alpha = 0.55f),
                0.55f to Color.Transparent
            ),
            radius = 1000f
        )
    }

    val isLowRamTvBg = remember(context) { context.isLowRamHardware() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tvBgBrush)
    ) {
        // Skip extra full-screen radial glow overdraw on low-RAM TVs for smoother scrolling FPS
        if (!isLowRamTvBg) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tvAmbientGlowBrush)
            )
        }

        // Isolated full-screen dynamic focus backdrop (zero Crossfade / pauses decoding during fast scroll)
        TvDynamicBackdropLayer(
            spotlightState = spotlightState,
            heroBanners = heroBanners,
            tvDeepCanvas = tvDeepCanvas,
            listState = listState
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp)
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
                                                        .focusProperties {
                                                            up = topBarFocusRequester
                                                            if (lIdx == 0 && railFocusRequester != null) left = railFocusRequester
                                                            if (sportsMatches.isNotEmpty()) down = firstRowFocusRequester
                                                        }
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
                                                    .focusProperties {
                                                        if (!hasLeagueChips) up = topBarFocusRequester
                                                        if (railFocusRequester != null) left = railFocusRequester
                                                    }
                                                cIdx == 0 && railFocusRequester != null -> Modifier.focusProperties {
                                                    left = railFocusRequester
                                                }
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
                                                    .focusProperties {
                                                        up = topBarFocusRequester
                                                        if (railFocusRequester != null) left = railFocusRequester
                                                    }
                                                cIdx == 0 && railFocusRequester != null -> Modifier.focusProperties {
                                                    left = railFocusRequester
                                                }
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

                        "Movies", "4K", "Series", "Anime", "Dramas", "18+", "Natok", "Music" -> {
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
                            val activeTabItems = when {
                                isMovieSubActive -> {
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
                                isSeriesSubActive -> {
                                    val fetched = homeState.subTabSeries.deduplicateByCanonicalTitle()
                                    fetched.ifEmpty { filteredTabItems }
                                }
                                homeState.selectedTab == "4K" -> {
                                    val fetched4k = homeState.filteredItems.deduplicateByCanonicalTitle()
                                    fetched4k.ifEmpty { ultraHd4kItems }
                                }
                                else -> filteredTabItems
                            }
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
                                            upFocusRequester = topBarFocusRequester,
                                            leftFocusRequester = railFocusRequester,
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
                                            upFocusRequester = topBarFocusRequester,
                                            leftFocusRequester = railFocusRequester,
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
                                            upFocusRequester = topBarFocusRequester,
                                            leftFocusRequester = railFocusRequester,
                                            entryFocusRequester = contentEntryFocusRequester,
                                            downFocusRequester = if (hasCatGrid) firstRowFocusRequester else null
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    TvHeaderBlock(
                                        title = when {
                                            isMovieSubActive -> "${homeState.selectedMovieSubTab}"
                                            isSeriesSubActive -> "${homeState.selectedSeriesSubTab}"
                                            homeState.selectedTab == "4K" -> "4K Ultra HD"
                                            homeState.selectedTab == "18+" -> "18+ Mature & Uncut"
                                            homeState.selectedTab == "Natok" -> "Bangla Natok & Drama"
                                            homeState.selectedTab == "Music" -> "Bangla & Hindi Songs"
                                            else -> "Top ${homeState.selectedTab}"
                                        },
                                        subtitle = when (homeState.selectedTab) {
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
                                    val rows = activeTabItems.chunked(TvGridColumns)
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
                                                .focusProperties {
                                                    if (!hasCatSubTabs) up = topBarFocusRequester
                                                    if (railFocusRequester != null) left = railFocusRequester
                                                }
                                            railFocusRequester != null -> Modifier.focusProperties {
                                                left = railFocusRequester
                                            }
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
                                    if (homeState.canLoadMoreHomeTab) {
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
                            val hasHero = heroBanners.isNotEmpty() || history.isNotEmpty()
                            val firstRowTarget = when {
                                history.isNotEmpty() -> "cw"
                                ultraHd4kItems.isNotEmpty() -> "4k"
                                newReleases.isNotEmpty() -> "new"
                                else -> "none"
                            }
                            if (hasHero) {
                                item(key = "tv_hero", contentType = "tv_hero") {
                                    TvHeroSlot(
                                        spotlightState = spotlightState,
                                        heroBanners = heroBanners,
                                        onOpenMedia = onOpenMedia,
                                        onResumeHistory = onResumeHistory,
                                        playFocusRequester = heroPlayFocusRequester,
                                        entryFocusRequester = contentEntryFocusRequester,
                                        upFocusRequester = topBarFocusRequester,
                                        downFocusRequester = if (firstRowTarget != "none") firstRowFocusRequester else null,
                                        leftFocusRequester = railFocusRequester
                                    )
                                }
                            } else {
                                item(key = "tv_hero_spacer") {
                                    Spacer(modifier = Modifier.height(24.dp))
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
                                                .focusProperties {
                                                    if (hasHero) up = heroPlayFocusRequester else up = topBarFocusRequester
                                                    if (railFocusRequester != null) left = railFocusRequester
                                                }
                                        } else {
                                            Modifier
                                        },
                                        upFocusRequester = if (hasHero) heroPlayFocusRequester else topBarFocusRequester
                                    )
                                }
                            }

                            // Promoted OTT Platforms shelf right under Continue Watching for instant TV access
                            item(key = "tv_ott_platforms_shelf", contentType = "tv_ott_shelf") {
                                OttPlatformsShelf(
                                    isTvDevice = true,
                                    onSelectPlatform = onOpenPlatform
                                )
                            }

                            // ROW 2: Dedicated 4K Ultra HD shelf (all true 2160p 4K titles together)
                            if (ultraHd4kItems.isNotEmpty()) {
                                item(key = "tv_4k_uhd_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "4K Ultra HD",
                                        subtitle = "True 2160p 4K UHD & Dual Audio",
                                        keyPrefix = "tv_4k_uhd",
                                        items = ultraHd4kItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        firstItemModifier = if (firstRowTarget == "4k") {
                                            Modifier
                                                .focusRequester(firstRowFocusRequester)
                                                .focusProperties {
                                                    if (hasHero) up = heroPlayFocusRequester else up = topBarFocusRequester
                                                    if (railFocusRequester != null) left = railFocusRequester
                                                }
                                        } else if (railFocusRequester != null) {
                                            Modifier.focusProperties { left = railFocusRequester }
                                        } else {
                                            Modifier
                                        },
                                        onSeeAll = {
                                            onSelectTab("4K")
                                        }
                                    )
                                }
                            }

                            // ROW 3: Latest Releases
                            if (newReleases.isNotEmpty()) {
                                item(key = "tv_new_releases_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Latest Releases",
                                        subtitle = "Fresh 2026 HD & OTT releases",
                                        keyPrefix = "tv_new",
                                        items = newReleases,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
                                        firstItemModifier = if (firstRowTarget == "new") {
                                            Modifier
                                                .focusRequester(firstRowFocusRequester)
                                                .focusProperties {
                                                    if (hasHero) up = heroPlayFocusRequester else up = topBarFocusRequester
                                                    if (railFocusRequester != null) left = railFocusRequester
                                                }
                                        } else if (railFocusRequester != null) {
                                            Modifier.focusProperties { left = railFocusRequester }
                                        } else {
                                            Modifier
                                        },
                                        onSeeAll = {
                                            onOpenSection("Latest Releases", "genre:new2026", newReleases)
                                        }
                                    )
                                }
                            }

                            // MovieBox Home live categories (exact mobile order!)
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

                            // Coming Soon right after MovieBox rows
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

                            if (hallReleasedItems.isNotEmpty()) {
                                item(key = "tv_hall_released_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Hall Released",
                                        subtitle = "Latest theatre & hall print releases",
                                        keyPrefix = "tv_hall",
                                        items = hallReleasedItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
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
                                        onSeeAll = {
                                            onOpenSection(section.title, section.categoryPath, section.items)
                                        }
                                    )
                                }
                            }

                            item(key = "tv_genres", contentType = "tv_genres") {
                                TvGenreChips(
                                    onSelectTab = onSelectTab,
                                    onOpenSection = onOpenSection,
                                    onOpenSearch = onOpenSearch
                                )
                            }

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

                            if (recommended.isNotEmpty()) {
                                item(key = "tv_recommended_shelf", contentType = "tv_poster_shelf") {
                                    TvPosterShelf(
                                        title = "Recommended For You",
                                        subtitle = if (history.isNotEmpty() || watchlist.isNotEmpty()) "Picked from your taste" else "Hot trending picks",
                                        keyPrefix = "tv_rec",
                                        items = recommended,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = onFocusMedia,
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
                                        onSeeAll = {
                                            onOpenSection("Top Rated Masterpieces", "", topRated)
                                        }
                                    )
                                }
                            }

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

                            if (homeState.canLoadMoreDiscover) {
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

        val hasHeroForDown = homeState.selectedTab == "All" &&
            homeState.feedState is UiState.Success &&
            (heroBanners.isNotEmpty() || history.isNotEmpty())
        val hasCategoryContentEntry = homeState.feedState is UiState.Success && when (homeState.selectedTab) {
            "All" -> false
            "Movies", "Series" -> true
            in TvBanglaSubTabs -> true
            "Live Sports" -> sportsLeagues.size > 1 || sportsMatches.isNotEmpty()
            "Upcoming" -> tvUpcomingItems.isNotEmpty()
            "4K" -> !homeState.isCategoryLoading && (homeState.filteredItems.isNotEmpty() || ultraHd4kItems.isNotEmpty())
            else -> !homeState.isCategoryLoading && filteredTabItems.isNotEmpty()
        }
        val hasFirstRowForDown = homeState.feedState is UiState.Success && (
            (homeState.selectedTab == "All" && (history.isNotEmpty() || ultraHd4kItems.isNotEmpty() || newReleases.isNotEmpty())) ||
                (homeState.selectedTab == "Upcoming" && tvUpcomingItems.isNotEmpty()) ||
                (homeState.selectedTab == "Live Sports" && sportsLeagues.size <= 1 && sportsMatches.isNotEmpty()) ||
                (homeState.selectedTab in setOf("4K", "Anime", "Dramas", "18+") && (filteredTabItems.isNotEmpty() || (homeState.selectedTab == "4K" && ultraHd4kItems.isNotEmpty())))
            )
        val hasEntryTargetInBody = hasHeroForDown || hasCategoryContentEntry

        // Clean Cinedor-style TV Home: all categories live in the left TvNavRail — NO crowded top bar!
        // Minimal floating top-right Server pill + quick Search shortcut (so Search is reachable on both sides).
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 14.dp, end = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TvTopPillButton(
                label = preferences.source.label,
                onClick = {
                    val values = ContentSource.entries
                    onCycleSource(values[(preferences.source.ordinal + 1) % values.size])
                },
                modifier = Modifier
                    .focusRequester(topBarFocusRequester)
                    .then(
                        if (!hasEntryTargetInBody && contentEntryFocusRequester != null) {
                            Modifier.focusRequester(contentEntryFocusRequester)
                        } else {
                            Modifier
                        }
                    )
                    .focusProperties {
                        if (hasHeroForDown) {
                            down = heroPlayFocusRequester
                        } else if (hasCategoryContentEntry && contentEntryFocusRequester != null) {
                            down = contentEntryFocusRequester
                        } else if (hasFirstRowForDown) {
                            down = firstRowFocusRequester
                        }
                        if (railFocusRequester != null) {
                            left = railFocusRequester
                        }
                    }
                    .testTag("tv_source_switcher")
            )
            TvTopIconButton(
                icon = Icons.Rounded.Search,
                contentDescription = "Search",
                onClick = onOpenSearch,
                modifier = Modifier
                    .focusProperties {
                        if (hasHeroForDown) {
                            down = heroPlayFocusRequester
                        } else if (hasCategoryContentEntry && contentEntryFocusRequester != null) {
                            down = contentEntryFocusRequester
                        } else if (hasFirstRowForDown) {
                            down = firstRowFocusRequester
                        }
                    }
                    .testTag("tv_top_search")
            )
        }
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
private fun TvTopBar(
    tabs: List<String>,
    selectedTab: String,
    source: ContentSource,
    isScrolled: Boolean,
    onSelectTab: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onCycleSource: () -> Unit,
    activeTabFocusRequester: FocusRequester,
    entryFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val scrolledBrush = remember {
        Brush.verticalGradient(listOf(Color(0xF5070B16), Color(0xEC070B16)))
    }
    val topBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xE6070B16),
                Color(0x99070B16),
                Color.Transparent
            )
        )
    }
    val barBrush = if (isScrolled) scrolledBrush else topBrush

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(barBrush)
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "CINENOVA",
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.5.sp,
                letterSpacing = 1.8.sp
            ),
            color = PureWhite.copy(alpha = 0.92f),
            maxLines = 1
        )

        Spacer(modifier = Modifier.width(6.dp))

        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(
                tabs,
                key = { _, tab -> "tv_tab_$tab" },
                contentType = { _, _ -> "tv_top_tab" }
            ) { idx, tab ->
                val isSelectedTab = selectedTab == tab || (tab == "Natok" && selectedTab in TvBanglaSubTabs)
                val tabLabel = when (tab) {
                    "All" -> "Home"
                    "Natok" -> "Bangla"
                    else -> tab
                }
                TvActionChip(
                    label = tabLabel,
                    selected = isSelectedTab,
                    onClick = { onSelectTab(tab) },
                    showIndicator = true,
                    modifier = Modifier
                        .then(
                            if (isSelectedTab || (idx == 0 && selectedTab !in tabs)) {
                                Modifier
                                    .focusRequester(activeTabFocusRequester)
                                    .then(
                                        if (entryFocusRequester != null) {
                                            Modifier.focusRequester(entryFocusRequester)
                                        } else {
                                            Modifier
                                        }
                                    )
                            } else {
                                Modifier
                            }
                        )
                        .focusProperties {
                            if (downFocusRequester != null) {
                                down = downFocusRequester
                            }
                            if (idx == 0 && leftFocusRequester != null) {
                                left = leftFocusRequester
                            }
                        }
                        .testTag("tv_home_tab_${tab.lowercase().replace(" ", "_").replace("+", "plus")}")
                )
            }
        }

        TvTopPillButton(
            label = source.label,
            onClick = onCycleSource,
            modifier = Modifier
                .then(
                    if (downFocusRequester != null) {
                        Modifier.focusProperties { down = downFocusRequester }
                    } else {
                        Modifier
                    }
                )
                .testTag("tv_source_switcher")
        )

        TvTopIconButton(
            icon = Icons.Rounded.Search,
            contentDescription = "Search",
            onClick = onOpenSearch,
            modifier = Modifier
                .then(
                    if (downFocusRequester != null) {
                        Modifier.focusProperties { down = downFocusRequester }
                    } else {
                        Modifier
                    }
                )
                .testTag("tv_home_search")
        )
    }
}

@Composable
private fun TvDynamicBackdropLayer(
    spotlightState: TvSpotlightState,
    heroBanners: List<MediaItem>,
    tvDeepCanvas: Color,
    listState: androidx.compose.foundation.lazy.LazyListState
) {
    val safeIndex = if (heroBanners.isNotEmpty()) spotlightState.heroBannerIndex.coerceIn(0, heroBanners.lastIndex) else 0
    val activeItem = spotlightState.focusedItem ?: heroBanners.getOrNull(safeIndex)
    val rawUrl = remember(activeItem?.id, activeItem?.backdropUrl, activeItem?.posterUrl) {
        activeItem?.let { it.backdropUrl.ifBlank { it.posterUrl } }.orEmpty().trim()
    }
    val context = LocalContext.current
    val isLowRamTv = remember(context) { context.isLowRamHardware() }
    var settledUrl by remember { mutableStateOf("") }
    LaunchedEffect(rawUrl, isLowRamTv, listState) {
        if (rawUrl.isBlank()) return@LaunchedEffect
        if (settledUrl.isBlank()) {
            settledUrl = rawUrl
            return@LaunchedEffect
        }
        if (rawUrl != settledUrl) {
            // Wait for fast D-pad scrolling to settle before swapping the backdrop bitmap
            delay(if (isLowRamTv) 520L else 360L)
            while (listState.isScrollInProgress) {
                delay(120L)
            }
            settledUrl = rawUrl
        }
    }

    val displayUrl = settledUrl.ifBlank { rawUrl }
    if (displayUrl.isBlank()) return

    val horizontalScrim = remember(tvDeepCanvas) {
        Brush.horizontalGradient(
            colorStops = arrayOf(
                0.0f to tvDeepCanvas.copy(alpha = 0.96f),
                0.28f to tvDeepCanvas.copy(alpha = 0.86f),
                0.48f to tvDeepCanvas.copy(alpha = 0.48f),
                0.72f to tvDeepCanvas.copy(alpha = 0.18f),
                1.0f to tvDeepCanvas.copy(alpha = 0.28f)
            )
        )
    }
    val verticalScrim = remember(tvDeepCanvas) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to tvDeepCanvas.copy(alpha = 0.68f),
                0.16f to Color.Transparent,
                0.55f to tvDeepCanvas.copy(alpha = 0.32f),
                0.82f to tvDeepCanvas.copy(alpha = 0.76f),
                1.0f to tvDeepCanvas.copy(alpha = 0.96f)
            )
        )
    }

    val reqW = if (isLowRamTv) 420 else 560
    val reqH = if (isLowRamTv) 236 else 315
    val backdropRequest = remember(displayUrl, reqW, reqH, isLowRamTv) {
        ImageRequest.Builder(context)
            .data(displayUrl)
            .memoryCacheKey("$displayUrl@${reqW}x${reqH}")
            .diskCacheKey(displayUrl)
            .size(reqW, reqH)
            .precision(Precision.INEXACT)
            .allowRgb565(true)
            .allowHardware(!isLowRamTv)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }

    // Single lightweight RGB_565 AsyncImage (ContentScale.Fit keeps the entire poster/backdrop uncropped on TV)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tvDeepCanvas)
    ) {
        AsyncImage(
            model = backdropRequest,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterEnd,
            modifier = Modifier
                .fillMaxSize()
                .padding(end = 20.dp, top = 8.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(horizontalScrim)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(verticalScrim)
        )
    }
}

@Composable
private fun TvHeroSlot(
    spotlightState: TvSpotlightState,
    heroBanners: List<MediaItem>,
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
    TvHero(
        item = item,
        historyEntry = historyEntry,
        bannerCount = heroBanners.size,
        bannerIndex = safeIndex,
        onPlayClick = {
            if (historyEntry != null) {
                onResumeHistory(historyEntry)
            } else {
                onOpenMedia(item)
            }
        },
        onMoreInfoClick = { onOpenMedia(item) },
        onPrevBanner = if (heroBanners.size > 1) {
            {
                spotlightState.focusedHistory = null
                spotlightState.focusedItem = null
                spotlightState.heroBannerIndex = if (safeIndex == 0) heroBanners.lastIndex else safeIndex - 1
            }
        } else {
            null
        },
        onNextBanner = if (heroBanners.size > 1) {
            {
                spotlightState.focusedHistory = null
                spotlightState.focusedItem = null
                spotlightState.heroBannerIndex = if (safeIndex == heroBanners.lastIndex) 0 else safeIndex + 1
            }
        } else {
            null
        },
        playFocusRequester = playFocusRequester,
        entryFocusRequester = entryFocusRequester,
        upFocusRequester = upFocusRequester,
        downFocusRequester = downFocusRequester,
        leftFocusRequester = leftFocusRequester
    )
}

@Composable
private fun TvHero(
    item: MediaItem,
    historyEntry: WatchHistoryItem?,
    bannerCount: Int,
    bannerIndex: Int,
    onPlayClick: () -> Unit,
    onMoreInfoClick: () -> Unit,
    onPrevBanner: (() -> Unit)?,
    onNextBanner: (() -> Unit)?,
    playFocusRequester: FocusRequester,
    entryFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null
) {
    val ratingText = remember(item.rating) {
        item.rating.trim().takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
    }
    val typeBadge = remember(item.mediaType, historyEntry) {
        val base = item.mediaType.label.uppercase()
        if (historyEntry != null && (historyEntry.mediaType != MediaCategoryType.MOVIE.wireValue || historyEntry.season > 1 || historyEntry.episode > 1)) {
            "$base • S${historyEntry.season.coerceAtLeast(1)} E${historyEntry.episode.coerceAtLeast(1)}"
        } else {
            base
        }
    }
    val metaLine = remember(item.id, item.year, item.genres, item.qualityBadge, item.languageBadge) {
        buildList {
            val yearText = item.year.ifBlank {
                val yr = item.extractReleaseYear()
                if (yr > 0) yr.toString() else ""
            }
            if (yearText.isNotBlank()) add(yearText)
            item.genres.take(2).forEach { if (it.isNotBlank()) add(it) }
            if (item.qualityBadge.isNotBlank()) add(item.qualityBadge)
            if (item.languageBadge.isNotBlank()) add(item.languageBadge)
        }.distinct().joinToString(" • ")
    }
    val remainingBadge = remember(historyEntry) {
        val entry = historyEntry ?: return@remember ""
        val remainingMs = (entry.durationMs - entry.positionMs).coerceAtLeast(0L)
        if (entry.durationMs > 0L && remainingMs > 60_000L) {
            val mins = remainingMs / 60_000L
            if (mins >= 60L) "${mins / 60L}h ${mins % 60L}m left" else "${mins}m left"
        } else {
            ""
        }
    }
    val summaryText = remember(item.description, metaLine, item.mediaType) {
        item.description.trim().ifBlank {
            if (metaLine.isNotBlank()) {
                "Stream in HD on CineNova • $metaLine"
            } else {
                "Stream ${item.mediaType.label.lowercase()} in crisp HD on CineNova"
            }
        }
    }

    // Compact top-left editorial stage (fixed height so changing focus NEVER shifts rows or shakes screen)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(192.dp)
            .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 6.dp)
            .testTag("tv_hero_banner")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(0.56f),
            verticalArrangement = Arrangement.Top
        ) {
            // Compact top-left metadata strip (Type • Rating • Meta)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(CinemaRed.copy(alpha = 0.26f))
                        .border(0.7.dp, CinemaRed.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = typeBadge,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 9.5.sp,
                            letterSpacing = 1.0.sp
                        ),
                        color = Color(0xFFBFD7FF),
                        maxLines = 1
                    )
                }

                if (!ratingText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(CinemaGold.copy(alpha = 0.18f))
                            .border(0.6.dp, CinemaGold.copy(alpha = 0.50f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = "★ $ratingText",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            ),
                            color = CinemaGold,
                            maxLines = 1
                        )
                    }
                }

                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.sp
                        ),
                        color = PureWhite.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(5.dp))

            // Compact Movie Name + Remaining Minutes tightly grouped on the far left
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp,
                        lineHeight = 25.sp,
                        letterSpacing = (-0.4).sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (remainingBadge.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(TvFocusCyan.copy(alpha = 0.16f))
                            .border(0.75.dp, TvFocusCyan.copy(alpha = 0.65f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = remainingBadge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = TvFocusCyan,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp
                ),
                color = PureWhite.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                val heroVerticalFocusMod = Modifier.focusProperties {
                    if (upFocusRequester != null) up = upFocusRequester
                    if (downFocusRequester != null) down = downFocusRequester
                }
                TvHeroButton(
                    label = if (historyEntry != null) "Resume" else "Play Now",
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    onClick = onPlayClick,
                    modifier = Modifier
                        .focusRequester(playFocusRequester)
                        .then(
                            if (entryFocusRequester != null) {
                                Modifier.focusRequester(entryFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        .focusProperties {
                            if (upFocusRequester != null) up = upFocusRequester
                            if (downFocusRequester != null) down = downFocusRequester
                            if (leftFocusRequester != null) left = leftFocusRequester
                        }
                        .testTag("tv_hero_play")
                )
                TvHeroButton(
                    label = "More Info",
                    icon = Icons.Rounded.Info,
                    primary = false,
                    onClick = onMoreInfoClick,
                    modifier = heroVerticalFocusMod.testTag("tv_hero_info")
                )
                if (bannerCount > 1 && onPrevBanner != null && onNextBanner != null) {
                    Spacer(modifier = Modifier.width(4.dp))
                    TvCircleButton(
                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Previous featured title",
                        onClick = onPrevBanner,
                        modifier = heroVerticalFocusMod.testTag("tv_hero_prev")
                    )
                    Text(
                        text = "${bannerIndex + 1}/$bannerCount",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = PureWhite.copy(alpha = 0.80f)
                    )
                    TvCircleButton(
                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Next featured title",
                        onClick = onNextBanner,
                        modifier = heroVerticalFocusMod.testTag("tv_hero_next")
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHeroButton(
    label: String,
    icon: ImageVector,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = CircleShape
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        primary && focused -> TvFocusCyan
        primary -> Color(0xFFFFFFFF)
        focused -> Color(0xFF1A3256)
        else -> Color(0xB80E1629)
    }
    val contentColor = when {
        primary -> Color(0xFF070B16)
        focused -> TvFocusCyan
        else -> Color(0xFFF6F8FF)
    }
    val borderColor = when {
        focused -> TvFocusCyan
        primary -> Color.Transparent
        else -> Color.White.copy(alpha = 0.28f)
    }
    val borderWidth = if (focused) 2.2.dp else 0.9.dp

    Row(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bg, shape)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(borderWidth, borderColor, shape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.sp
            ),
            color = contentColor,
            maxLines = 1
        )
    }
}

@Composable
private fun TvCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .size(28.dp)
            .clip(CircleShape)
            .background(if (focused) TvFocusCyan else Color(0xB3121B30))
            .border(
                width = if (focused) 2.dp else 0.8.dp,
                color = if (focused) TvFocusCyan else Color.White.copy(alpha = 0.22f),
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) Color(0xFF070B16) else PureWhite,
            modifier = Modifier.size(20.dp)
        )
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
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
                Text(
                    text = "Continue Watching",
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
            }

            var removeAllFocused by remember { mutableStateOf(false) }
            val pillShape = CircleShape
            Row(
                modifier = Modifier
                    .then(
                        if (upFocusRequester != null) {
                            Modifier.focusProperties { up = upFocusRequester }
                        } else {
                            Modifier
                        }
                    )
                    .onFocusChanged { removeAllFocused = it.isFocused }
                    .clip(pillShape)
                    .background(if (removeAllFocused) CinemaRed.copy(alpha = 0.28f) else Color(0xCC161E33))
                    .border(
                        width = if (removeAllFocused) 2.dp else 0.8.dp,
                        color = if (removeAllFocused) TvFocusCyan else Color.White.copy(alpha = 0.22f),
                        shape = pillShape
                    )
                    .clickable(onClick = onRequestRemoveAll)
                    .padding(horizontal = 11.dp, vertical = 5.dp)
                    .testTag("tv_continue_remove_all"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove all Continue Watching",
                    tint = if (removeAllFocused) PureWhite else Color(0xFFFF8F8F),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "Remove All",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    ),
                    color = if (removeAllFocused) PureWhite else Color(0xFFFFB4B4),
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(
                history.take(15),
                key = { _, entry -> "tv_cw_${entry.id}" },
                contentType = { _, _ -> "tv_continue_card" }
            ) { idx, entry ->
                TvContinueWatchingCard(
                    entry = entry,
                    onClick = { onResumeHistory(entry) },
                    onRemove = { onRemoveHistory(entry.id) },
                    onFocused = { onItemFocused?.invoke(entry) },
                    cardModifier = if (idx == 0) firstCardModifier else Modifier
                )
            }
        }
    }
}

@Composable
private fun TvContinueWatchingCard(
    entry: WatchHistoryItem,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null
) {
    val progress = entry.progressFraction.coerceIn(0f, 1f)
    val isSeries = entry.mediaType != MediaCategoryType.MOVIE.wireValue ||
        entry.season > 1 || entry.episode > 1
    val badgeText = remember(entry) {
        if (isSeries) {
            "S${entry.season.coerceAtLeast(1)} E${entry.episode.coerceAtLeast(1)}"
        } else {
            val remainingMs = (entry.durationMs - entry.positionMs).coerceAtLeast(0L)
            if (entry.durationMs > 0L && remainingMs > 60_000L) {
                "${remainingMs / 60_000L}m left"
            } else {
                ""
            }
        }
    }
    val subText = remember(entry) {
        when {
            entry.durationMs > 0L && entry.positionMs > 5_000L -> {
                "${formatPlayerTime(entry.positionMs)} / ${formatPlayerTime(entry.durationMs)}"
            }
            entry.positionMs > 5_000L -> "Resume at ${formatPlayerTime(entry.positionMs)}"
            else -> "Watch again"
        }
    }
    val cardShape = TvContinueCardShape
    var isFocused by remember { mutableStateOf(false) }
    var isRemoveFocused by remember { mutableStateOf(false) }
    val cardFocusRequester = remember { FocusRequester() }
    val removeFocusRequester = remember { FocusRequester() }

    Column(
        modifier = modifier.width(178.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(cardModifier)
                .focusRequester(cardFocusRequester)
                .focusProperties {
                    down = removeFocusRequester
                }
                .onFocusChanged { state ->
                    val now = state.isFocused
                    if (now && !isFocused) onFocused?.invoke()
                    isFocused = now
                }
                .clip(cardShape)
                .background(Color(0xD90E1526), cardShape)
                .border(
                    width = if (isFocused) 2.5.dp else 0.75.dp,
                    color = if (isFocused) TvFocusCyan else Color.White.copy(alpha = 0.14f),
                    shape = cardShape
                )
                .clickable(onClick = onClick)
                .testTag("tv_continue_watching_card_${entry.id}")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color(0xFF141E36))
            ) {
                // Top-biased alignment prevents chopping character heads on vertical posters
                CinedorPosterImage(
                    primaryUrl = entry.posterUrl,
                    fallbackUrl = entry.posterUrl,
                    title = entry.title,
                    alignment = BiasAlignment(0f, -0.58f),
                    targetWidthPx = 320,
                    targetHeightPx = 180,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TvThumbScrimBrush)
                )
                if (badgeText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(7.dp)
                            .clip(TvBadgeShape)
                            .background(Color(0xBF070B16))
                            .border(0.6.dp, Color.White.copy(alpha = 0.18f), TvBadgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = PureWhite,
                            maxLines = 1
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 6.dp, bottom = 7.dp)
                        .size(23.dp)
                        .clip(CircleShape)
                        .background(if (isFocused) PureWhite else Color(0xC90A1020))
                        .border(0.8.dp, Color.White.copy(alpha = if (isFocused) 0.9f else 0.35f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Resume ${entry.title}",
                        tint = if (isFocused) Color(0xFF070B16) else PureWhite,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.18f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceAtLeast(0.05f))
                            .height(3.dp)
                            .background(CinemaRed)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    ),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = TextMuted,
                    maxLines = 1
                )
            }
        }

        // Dedicated TV-only × Remove button right underneath each Continue Watching card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(removeFocusRequester)
                .focusProperties {
                    up = cardFocusRequester
                }
                .onFocusChanged { isRemoveFocused = it.isFocused }
                .clip(RoundedCornerShape(7.dp))
                .background(if (isRemoveFocused) CinemaRed.copy(alpha = 0.32f) else Color(0xB8111829))
                .border(
                    width = if (isRemoveFocused) 1.8.dp else 0.7.dp,
                    color = if (isRemoveFocused) TvFocusCyan else Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(7.dp)
                )
                .clickable(onClick = onRemove)
                .padding(vertical = 4.dp)
                .testTag("tv_continue_remove_${entry.id}"),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove ${entry.title}",
                tint = if (isRemoveFocused) PureWhite else Color(0xFFFF9696),
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = "Remove",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.5.sp
                ),
                color = if (isRemoveFocused) PureWhite else TextSecondary,
                maxLines = 1
            )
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
        LazyRow(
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

@Composable
private fun TvGenreChips(
    onSelectTab: (String) -> Unit,
    onOpenSection: (title: String, categoryPath: String, items: List<MediaItem>) -> Unit,
    onOpenSearch: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
    ) {
        TvSectionHeader(title = "Browse Genres")
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { TvActionChip(label = "Bangla Natok", selected = false) { onSelectTab("Natok") } }
            item { TvActionChip(label = "Bengali Cinema", selected = false) { onOpenSection("Bengali & Kolkata Cinema", "genre:bengali", emptyList()) } }
            item { TvActionChip(label = "Bollywood", selected = false) { onOpenSection("Bollywood Blockbusters", "genre:bollywood", emptyList()) } }
            item { TvActionChip(label = "Action & Sci-Fi", selected = false) { onOpenSection("Action & Sci-Fi", "genre:action", emptyList()) } }
            item { TvActionChip(label = "Horror", selected = false) { onOpenSection("Horror & Supernatural", "genre:horror", emptyList()) } }
            item { TvActionChip(label = "Thriller", selected = false) { onOpenSection("Thriller & Crime", "genre:thriller", emptyList()) } }
            item { TvActionChip(label = "K-Drama", selected = false) { onSelectTab("Dramas") } }
            item { TvActionChip(label = "Top Anime", selected = false) { onSelectTab("Anime") } }
            item { TvActionChip(label = "All Movies", selected = false) { onSelectTab("Movies") } }
            item { TvActionChip(label = "Explore All", selected = false) { onOpenSearch() } }
        }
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
                    .focusProperties {
                        if (upFocusRequester != null) up = upFocusRequester
                        if (idx == 0 && leftFocusRequester != null) left = leftFocusRequester
                        if (downFocusRequester != null) down = downFocusRequester
                    }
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
private fun TvTopIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = CircleShape
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .size(40.dp)
            .clip(shape)
            .background(if (focused) TvFocusCyan else Color.White.copy(alpha = 0.10f))
            .then(if (focused) Modifier.border(2.dp, TvFocusCyan, shape) else Modifier.border(0.8.dp, Color.White.copy(alpha = 0.22f), shape))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) Color(0xFF070B16) else PureWhite,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun TvTopPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = CircleShape
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) TvFocusCyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f))
            .then(if (focused) Modifier.border(2.dp, TvFocusCyan, shape) else Modifier.border(0.6.dp, GlassHairline, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(CinemaRed)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
            ),
            color = PureWhite,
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
            .background(ObsidianSurfaceVariant),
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
