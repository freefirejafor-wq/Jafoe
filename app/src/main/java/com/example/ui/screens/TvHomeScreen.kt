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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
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
import com.example.ui.components.CineNovaBrandMark
import com.example.ui.components.CinedorPosterImage
import com.example.ui.components.PosterCard
import com.example.ui.components.SportsMatchCard
import com.example.ui.components.UpcomingReleaseCard
import com.example.ui.components.cinemaClickable
import com.example.ui.components.formatPlayerTime
import com.example.ui.components.tvFocusHighlight
import com.example.ui.components.tvFocusableCard
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import androidx.compose.ui.graphics.graphicsLayer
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

private val TvTabsSafe = listOf("All", "Movies", "Series", "Anime", "Dramas", "Natok", "Music", "Upcoming")
private val TvTabsFull = listOf("All", "Movies", "Series", "Anime", "Dramas", "18+", "Natok", "Music", "Upcoming")
private val TvMovieSubTabs = listOf("Cinema", "TOP Movies", "New Bengali", "Bollywood")
private val TvSeriesSubTabs = listOf("Top Series", "Anime", "Asian Drama", "Indian Drama")
private val TvGridColumns = 6

/**
 * Dedicated Android TV / Google TV Home experience.
 *
 * Design goals:
 * - Separate, cinematic 10-foot UI built for D-Pad navigation and large screens.
 * - No hero Crossfade / stacked full-screen scrims / pull-to-refresh / shimmer on TV.
 * - Netflix-style hierarchy: Hero -> Continue Watching -> fresh shelves -> grids.
 * - One lightweight LazyColumn so focus traversal stays predictable and smooth.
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
    onLoadMoreHomeTab: () -> Unit = {},
    onLoadMoreHomeDiscover: () -> Unit = {},
    onPrewarmMedia: (MediaItem) -> Unit = {},
    activeNoticeConfig: RemoteAppConfig? = null,
    onDismissNotice: () -> Unit = {},
    activeSponsorConfig: RemoteAppConfig? = null,
    remoteConfig: RemoteAppConfig? = null,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val successFeed = (homeState.feedState as? UiState.Success)?.data
    val visibleTabs = remember(preferences.safeMode) { if (preferences.safeMode) TvTabsSafe else TvTabsFull }
    val watchlistIds = remember(watchlist) {
        watchlist.map { it.contentId }.toSet() + watchlist.map { it.id }.toSet()
    }
    val reminderIds = remember(reminders) {
        reminders.map { it.contentId }.toSet() + reminders.map { it.id }.toSet()
    }

    LaunchedEffect(preferences.safeMode, homeState.selectedTab) {
        if (preferences.safeMode && homeState.selectedTab == "18+") onSelectTab("All")
    }
    LaunchedEffect(homeState.selectedTab) {
        listState.scrollToItem(0)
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

    val heroBanners = remember(successFeed, homeState.updates24h, remoteConfig?.pinnedHeroItems, heroPool) {
        val pinned = remoteConfig?.pinnedHeroItems.orEmpty()
        val rest = (successFeed?.banners.orEmpty() + homeState.updates24h + heroPool)
            .filter { it.hasResource && !CategoryPurityFilter.isAdultLeak(it) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
            .filter { it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank() }
            .distinctBy { it.canonicalDedupeKey() }
            .sortedWith(
                compareByDescending<MediaItem> { it.backdropUrl.isNotBlank() }
                    .thenByDescending { it.releaseDateSortKey() }
            )
        (pinned + rest).distinctBy { it.canonicalDedupeKey() }.take(8)
    }

    val newReleases = remember(heroPool, homeState.curatedShelves, homeState.updates24h, successFeed?.upcomingItems) {
        val todayIso = currentDeviceDateIso()
        val upcomingKeys = successFeed?.upcomingItems.orEmpty()
            .flatMap { listOf(it.id, it.title.lowercase().trim(), it.canonicalDedupeKey()) }
            .toSet()
        val curated = homeState.curatedShelves
            .firstOrNull { it.id == "curated_new_2026" }?.items.orEmpty()
            .filter { !it.isUnreleasedOrUpcoming(upcomingKeys, todayIso) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        val updates = homeState.updates24h
            .filter { !it.isUnreleasedOrUpcoming(upcomingKeys, todayIso) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }
        val pool = heroPool
            .filter { !it.isUnreleasedOrUpcoming(upcomingKeys, todayIso) && !MainstreamRegionFilter.isForeignOrNicheSpam(it) }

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
        val (hd, cam) = filled.partition { !it.title.contains("[CAM]", ignoreCase = true) }
        (hd + cam).take(16)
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

    val curatedSections = remember(homeState.curatedShelves) {
        // TV Home uses only curated cinema shelves (no raw server dumps or YouTube Natok/Songs rows).
        homeState.curatedShelves
            .filterNot {
                it.id == "curated_new_2026" || it.id == "curated_anime" ||
                    it.id == "curated_music" || it.id == "yt_music_songs" ||
                    it.id == "yt_bangla_natok" || it.isUpcoming
            }
            .filter { it.items.size >= 3 }
            .distinctBy { it.id }
            .distinctBy { it.title.lowercase().trim() }
            .take(6)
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
                    "Movies", "Series", "Anime", "Dramas", "18+", "Natok", "Music" ->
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
    var focusedBackdropUrl by remember { mutableStateOf("") }
    val onPreviewBackdrop: (String) -> Unit = remember {
        { rawUrl ->
            val next = rawUrl.trim()
            if (next.isNotBlank() && next != focusedBackdropUrl) {
                focusedBackdropUrl = next
            }
        }
    }

    // Lightweight TV poster prewarm using the exact same memoryCacheKey format as CinedorPosterImage
    LaunchedEffect(successFeed) {
        val feed = successFeed ?: return@LaunchedEffect
        delay(350L)
        val loader = Coil.imageLoader(context)
        val firstPosters = (newReleases + trendingMovies + feed.trendingItems)
            .distinctBy { it.posterUrl }
            .take(8)
        firstPosters.forEach { item ->
            val url = item.posterUrl.ifBlank { item.backdropUrl }.trim()
            if (url.isNotBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .memoryCacheKey("$url@260x390")
                        .diskCacheKey(url)
                        .size(260, 390)
                        .precision(Precision.INEXACT)
                        .allowRgb565(true)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to MidnightGlowTop,
                    0.35f to ObsidianBackground,
                    1.0f to MidnightCanvasDeep
                )
            )
    ) {
        // Subtle crimson ambient top-left glow (rich atmosphere without pure flat black)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to MidnightGlowCrimson.copy(alpha = 0.65f),
                            0.55f to Color.Transparent
                        ),
                        radius = 1100f
                    )
                )
        )

        // Dynamic ambient movie backdrop when user focuses a movie on TV Home (zero blur shader overhead)
        if (focusedBackdropUrl.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(460.dp)
                    .align(Alignment.TopCenter)
            ) {
                CinedorPosterImage(
                    primaryUrl = focusedBackdropUrl,
                    title = "",
                    showTitleOnError = false,
                    targetWidthPx = 720,
                    targetHeightPx = 405,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.28f }
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to ObsidianBackground.copy(alpha = 0.35f),
                                0.55f to ObsidianBackground.copy(alpha = 0.72f),
                                1.0f to ObsidianBackground
                            )
                        )
                )
            }
        }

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
                                        .padding(top = 90.dp, bottom = 10.dp)
                                ) {
                                    TvHeaderBlock(
                                        title = "Live Sports",
                                        subtitle = "Cricket, Football, WWE & Sports TV"
                                    )
                                    if (sportsLeagues.size > 1) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 28.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            itemsIndexed(sportsLeagues, key = { _, league -> "tv_league_$league" }) { _, league ->
                                                TvActionChip(
                                                    label = league,
                                                    selected = homeState.selectedSportsLeague == league,
                                                    onClick = { onSelectSportsLeague(league) }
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
                                val rows = sportsMatches.chunked(2)
                                itemsIndexed(
                                    rows,
                                    key = { idx, row -> "tv_sports_row_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                    contentType = { _, _ -> "tv_sports_row" }
                                ) { _, rowItems ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 28.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        rowItems.forEach { match ->
                                            SportsMatchCard(
                                                match = match,
                                                onClick = { onSportsClick(match) },
                                                cardWidth = null,
                                                modifier = Modifier.weight(1f)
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
                                        .padding(top = 94.dp, bottom = 8.dp)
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
                                ) { _, rowItems ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 28.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        rowItems.forEach { item ->
                                            val docId = remember(item.id, item.title) {
                                                sanitizeLocalDocId(item.id, item.title)
                                            }
                                            UpcomingReleaseCard(
                                                item = item,
                                                isReminded = reminderIds.contains(item.id) || reminderIds.contains(docId),
                                                onToggleReminder = { onToggleReminder(item) },
                                                onClick = { onOpenMedia(item) },
                                                cardWidth = null,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(TvGridColumns - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        "Movies", "Series", "Anime", "Dramas", "18+", "Natok", "Music" -> {
                            item(key = "tv_cat_header") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 88.dp, bottom = 4.dp)
                                ) {
                                    if (homeState.selectedTab == "Movies") {
                                        TvSubTabRow(
                                            tabs = TvMovieSubTabs,
                                            selected = homeState.selectedMovieSubTab,
                                            onSelect = onSelectMovieSubTab,
                                            keyPrefix = "tv_movie_sub"
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                    } else if (homeState.selectedTab == "Series") {
                                        TvSubTabRow(
                                            tabs = TvSeriesSubTabs,
                                            selected = homeState.selectedSeriesSubTab,
                                            onSelect = onSelectSeriesSubTab,
                                            keyPrefix = "tv_series_sub"
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                    }
                                    TvHeaderBlock(
                                        title = when (homeState.selectedTab) {
                                            "18+" -> "18+ Mature & Uncut"
                                            "Natok" -> "Bangla Natok & Drama"
                                            "Music" -> "Bangla & Hindi Songs"
                                            else -> "Top ${homeState.selectedTab}"
                                        },
                                        subtitle = if (homeState.selectedTab == "18+") {
                                            "Adults only • Hide anytime from Me → Settings"
                                        } else {
                                            "${homeState.filteredItems.size}+ titles on this server"
                                        }
                                    )
                                }
                            }
                            when {
                                homeState.isCategoryLoading -> {
                                    item(key = "tv_cat_loading") {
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

                                filteredTabItems.isEmpty() -> {
                                    item(key = "tv_cat_empty") {
                                        TvEmptyState(
                                            title = "No ${homeState.selectedTab} found on this server",
                                            subtitle = "Try switching to All Servers from the top bar or open Search."
                                        )
                                    }
                                }

                                else -> {
                                    val rows = filteredTabItems.chunked(TvGridColumns)
                                    itemsIndexed(
                                        rows,
                                        key = { idx, row -> "tv_cat_${homeState.selectedTab}_${idx}_${row.firstOrNull()?.id.orEmpty()}" },
                                        contentType = { _, _ -> "tv_poster_grid_row" }
                                    ) { _, rowItems ->
                                        TvPosterGridRow(
                                            items = rowItems,
                                            columns = TvGridColumns,
                                            onOpenMedia = onOpenMedia,
                                            onItemFocused = { item ->
                                                onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl })
                                            }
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
                            if (heroBanners.isNotEmpty()) {
                                item(key = "tv_hero", contentType = "tv_hero") {
                                    TvHero(
                                        banners = heroBanners,
                                        watchlistIds = watchlistIds,
                                        onOpenMedia = onOpenMedia,
                                        onToggleWatchlist = onToggleWatchlist
                                    )
                                }
                            } else {
                                item(key = "tv_hero_spacer") {
                                    Spacer(modifier = Modifier.height(84.dp))
                                }
                            }

                            if (history.isNotEmpty()) {
                                item(key = "tv_continue_watching", contentType = "tv_continue_watching") {
                                    TvContinueWatchingRow(
                                        history = history,
                                        onResumeHistory = onResumeHistory,
                                        onItemFocused = { entry -> onPreviewBackdrop(entry.posterUrl) }
                                    )
                                }
                            }

                            if (watchlist.isNotEmpty()) {
                                item(key = "tv_watchlist_shelf") {
                                    TvPosterShelf(
                                        title = "My Watchlist",
                                        subtitle = "${watchlist.size} saved ${if (watchlist.size == 1) "title" else "titles"}",
                                        keyPrefix = "tv_wl",
                                        items = watchlist.take(18).map { it.toMediaItem() },
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) }
                                    )
                                }
                            }

                            if (newReleases.isNotEmpty()) {
                                item(key = "tv_new_releases_shelf") {
                                    TvPosterShelf(
                                        title = "New Releases 2026",
                                        subtitle = "Fresh cinema, OTT & series",
                                        keyPrefix = "tv_new",
                                        items = newReleases,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) },
                                        onSeeAll = {
                                            onOpenSection("New Releases 2026", "genre:new2026", newReleases)
                                        }
                                    )
                                }
                            }

                            // Moved up right after New Releases 2026 for faster genre browsing on TV
                            item(key = "tv_genres") {
                                TvGenreChips(
                                    onSelectTab = onSelectTab,
                                    onOpenSection = onOpenSection,
                                    onOpenSearch = onOpenSearch
                                )
                            }

                            if (trendingMovies.isNotEmpty()) {
                                item(key = "tv_trending_movies_shelf") {
                                    TvPosterShelf(
                                        title = "Trending Movies",
                                        subtitle = "Most watched right now",
                                        keyPrefix = "tv_movies",
                                        items = trendingMovies,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) },
                                        ranked = true,
                                        onSeeAll = { onSelectTab("Movies") }
                                    )
                                }
                            }

                            if (recommended.isNotEmpty()) {
                                item(key = "tv_recommended_shelf") {
                                    TvPosterShelf(
                                        title = "Recommended For You",
                                        subtitle = if (history.isNotEmpty() || watchlist.isNotEmpty()) "Picked from your taste" else "Hot trending picks",
                                        keyPrefix = "tv_rec",
                                        items = recommended,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) },
                                        onSeeAll = {
                                            onOpenSection("Recommended For You", "", recommended)
                                        }
                                    )
                                }
                            }

                            if (topRated.size >= 3) {
                                item(key = "tv_top_rated_shelf") {
                                    TvPosterShelf(
                                        title = "Top Rated Masterpieces",
                                        subtitle = "Critically acclaimed • IMDb 7.2+",
                                        keyPrefix = "tv_top_rated",
                                        items = topRated,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) },
                                        onSeeAll = {
                                            onOpenSection("Top Rated Masterpieces", "", topRated)
                                        }
                                    )
                                }
                            }

                            if (trendingSeries.isNotEmpty()) {
                                item(key = "tv_trending_series_shelf") {
                                    TvPosterShelf(
                                        title = "Trending Series",
                                        subtitle = "Binge-worthy shows, dramas & anime",
                                        keyPrefix = "tv_series",
                                        items = trendingSeries,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) },
                                        ranked = true,
                                        onSeeAll = { onSelectTab("Series") }
                                    )
                                }
                            }

                            if (animeItems.size >= 3) {
                                item(key = "tv_anime_shelf") {
                                    TvPosterShelf(
                                        title = "Top Anime Hits",
                                        subtitle = "Popular Japanese & dubbed anime",
                                        keyPrefix = "tv_anime",
                                        items = animeItems,
                                        onOpenMedia = onOpenMedia,
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) },
                                        onSeeAll = { onSelectTab("Anime") }
                                    )
                                }
                            }

                            if (sportsMatches.isNotEmpty()) {
                                item(key = "tv_sports_shelf") {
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
                                        onItemFocused = { item -> onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl }) },
                                        ranked = section.isRanked,
                                        onSeeAll = {
                                            onOpenSection(section.title, section.categoryPath, section.items)
                                        }
                                    )
                                }
                            }

                            if (feed.upcomingItems.isNotEmpty()) {
                                item(key = "tv_upcoming_shelf") {
                                    TvUpcomingShelf(
                                        items = feed.upcomingItems.take(12),
                                        reminderIds = reminderIds,
                                        onToggleReminder = onToggleReminder,
                                        onOpenMedia = onOpenMedia,
                                        onSeeAll = { onSelectTab("Upcoming") }
                                    )
                                }
                            }

                            if (discoverItems.isNotEmpty()) {
                                item(key = "tv_discover_header") {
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
                                        onItemFocused = { item ->
                                            onPreviewBackdrop(item.backdropUrl.ifBlank { item.posterUrl })
                                        }
                                    )
                                }
                            }

                            if (homeState.canLoadMoreDiscover) {
                                item(key = "tv_load_more") {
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

        TvTopBar(
            tabs = visibleTabs,
            selectedTab = homeState.selectedTab,
            source = preferences.source,
            isScrolled = isScrolled,
            onSelectTab = onSelectTab,
            onOpenSearch = onOpenSearch,
            onCycleSource = {
                val values = ContentSource.entries
                onCycleSource(values[(preferences.source.ordinal + 1) % values.size])
            },
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}

private fun curatedSectionSubtitle(sectionId: String): String? = when (sectionId) {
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
    modifier: Modifier = Modifier
) {
    val barBrush = if (isScrolled) {
        Brush.verticalGradient(listOf(Color(0xFA000000), Color(0xFA000000)))
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xE6000000),
                Color(0x99000000),
                Color.Transparent
            )
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(barBrush)
            .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            CineNovaBrandMark(size = 34.dp, cornerRadius = 9.dp)
            Text(
                text = "CINENOVA",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    letterSpacing = 2.2.sp
                ),
                color = PureWhite,
                maxLines = 1
            )
        }

        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(
                tabs,
                key = { _, tab -> "tv_tab_$tab" },
                contentType = { _, _ -> "tv_top_tab" }
            ) { _, tab ->
                TvActionChip(
                    label = tab,
                    selected = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    showIndicator = true,
                    modifier = Modifier.testTag("tv_home_tab_${tab.lowercase().replace(" ", "_").replace("+", "plus")}")
                )
            }
        }

        TvTopIconButton(
            icon = Icons.Rounded.Search,
            contentDescription = "Search",
            onClick = onOpenSearch,
            modifier = Modifier.testTag("tv_home_search")
        )

        TvTopPillButton(
            label = source.label,
            onClick = onCycleSource,
            modifier = Modifier.testTag("tv_source_switcher")
        )
    }
}

@Composable
private fun TvHero(
    banners: List<MediaItem>,
    watchlistIds: Set<String>,
    onOpenMedia: (MediaItem) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit
) {
    var activeIndex by rememberSaveable(banners.size) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, banners.lastIndex)
    val item = banners[safeIndex]
    val docId = remember(item.id, item.title) { sanitizeLocalDocId(item.id, item.title) }
    val inWatchlist = watchlistIds.contains(item.id) || watchlistIds.contains(docId)
    val metaLine = remember(item.id, item.year, item.genres, item.mediaType) {
        buildList {
            if (item.year.isNotBlank()) add(item.year)
            item.genres.take(2).forEach { add(it) }
            add(item.mediaType.label)
        }.joinToString(" • ")
    }
    val heroShape = RoundedCornerShape(0.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(452.dp)
            .background(ObsidianSurfaceVariant)
            .testTag("tv_hero_banner")
    ) {
        CinedorPosterImage(
            primaryUrl = item.backdropUrl.ifBlank { item.posterUrl },
            fallbackUrl = item.posterUrl,
            title = item.title,
            targetWidthPx = 1280,
            targetHeightPx = 720,
            modifier = Modifier
                .fillMaxSize()
                .cinemaClickable(shape = heroShape) { onOpenMedia(item) }
        )

        // Single left cinema scrim keeps text crisp without stacking full-screen layers.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xF0000000),
                            0.38f to Color(0xB8000000),
                            0.72f to Color(0x1F000000),
                            1.0f to Color.Transparent
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, ObsidianBackground)
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.66f)
                .padding(start = 32.dp, bottom = 26.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(CinemaRed)
                )
                Text(
                    text = "FEATURED ON CINENOVA",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp,
                        letterSpacing = 1.6.sp
                    ),
                    color = PureWhite.copy(alpha = 0.88f),
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 35.sp,
                    lineHeight = 39.sp,
                    letterSpacing = (-0.7).sp
                ),
                color = PureWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (item.rating.isNotBlank()) {
                    Text(
                        text = "★ ${item.rating}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        ),
                        color = CinemaGold,
                        maxLines = 1
                    )
                }
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp
                    ),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(7.dp))
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvHeroButton(
                    label = "Play Now",
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    onClick = { onOpenMedia(item) },
                    modifier = Modifier.testTag("tv_hero_play")
                )
                TvHeroButton(
                    label = if (inWatchlist) "In My List" else "My List",
                    icon = if (inWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                    primary = false,
                    onClick = { onToggleWatchlist(item) },
                    modifier = Modifier.testTag("tv_hero_watchlist")
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 30.dp, bottom = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${safeIndex + 1} / ${banners.size}",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = TextSecondary
            )
            if (banners.size > 1) {
                TvCircleButton(
                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "Previous featured title",
                    onClick = { activeIndex = if (safeIndex == 0) banners.lastIndex else safeIndex - 1 },
                    modifier = Modifier.testTag("tv_hero_prev")
                )
                TvCircleButton(
                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Next featured title",
                    onClick = { activeIndex = if (safeIndex == banners.lastIndex) 0 else safeIndex + 1 },
                    modifier = Modifier.testTag("tv_hero_next")
                )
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
    val shape = RoundedCornerShape(10.dp)
    val bg = if (primary) PureWhite else Color.White.copy(alpha = 0.16f)
    val contentColor = if (primary) OnPureWhite else PureWhite
    Row(
        modifier = modifier
            .tvFocusHighlight(shape, focusBorderColor = PureWhite)
            .cinemaClickable(shape = shape, pressedScale = 0.96f, onClick = onClick)
            .background(bg, shape)
            .then(
                if (primary) Modifier else Modifier.border(0.8.dp, Color.White.copy(alpha = 0.26f), shape)
            )
            .padding(horizontal = 22.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp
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
    Box(
        modifier = modifier
            .size(42.dp)
            .tvFocusHighlight(CircleShape, PureWhite)
            .cinemaClickable(shape = CircleShape, pressedScale = 0.92f, onClick = onClick)
            .background(Color.White.copy(alpha = 0.13f), CircleShape)
            .border(0.8.dp, Color.White.copy(alpha = 0.24f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = PureWhite,
            modifier = Modifier.size(23.dp)
        )
    }
}

@Composable
private fun TvContinueWatchingRow(
    history: List<WatchHistoryItem>,
    onResumeHistory: (WatchHistoryItem) -> Unit,
    onItemFocused: ((WatchHistoryItem) -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 22.dp)
    ) {
        TvSectionHeader(
            title = "Continue Watching",
            subtitle = "Resume movies & series right where you left off"
        )
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(
                history.take(15),
                key = { idx, entry -> "tv_cw_${entry.id}_$idx" },
                contentType = { _, _ -> "tv_continue_card" }
            ) { _, entry ->
                TvContinueWatchingCard(
                    entry = entry,
                    onClick = { onResumeHistory(entry) },
                    onFocused = { onItemFocused?.invoke(entry) }
                )
            }
        }
    }
}

@Composable
private fun TvContinueWatchingCard(
    entry: WatchHistoryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null
) {
    val progress = entry.progressFraction.coerceIn(0f, 1f)
    val isSeries = entry.mediaType != MediaCategoryType.MOVIE.wireValue ||
        entry.season > 1 || entry.episode > 1
    val resumeLabel = remember(entry) {
        buildString {
            if (isSeries) {
                append("S${entry.season.coerceAtLeast(1)} E${entry.episode.coerceAtLeast(1)} • ")
            }
            append(formatPlayerTime(entry.positionMs))
            if (entry.durationMs > 0L) {
                append(" / ${formatPlayerTime(entry.durationMs)}")
            }
        }
    }
    val cardShape = RoundedCornerShape(14.dp)

    Column(
        modifier = modifier
            .width(272.dp)
            .tvFocusableCard(cardShape, onFocused = onFocused)
            .cinemaClickable(shape = cardShape, pressedScale = 0.96f, onClick = onClick)
            .background(ObsidianCard, cardShape)
            .border(0.75.dp, GlassSoftRim, cardShape)
            .testTag("tv_continue_watching_card_${entry.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(ObsidianSurfaceVariant)
        ) {
            CinedorPosterImage(
                primaryUrl = entry.posterUrl,
                fallbackUrl = entry.posterUrl,
                title = entry.title,
                targetWidthPx = 560,
                targetHeightPx = 315,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.10f),
                                Color.Black.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(PureWhite.copy(alpha = 0.94f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Resume ${entry.title}",
                    tint = OnPureWhite,
                    modifier = Modifier.size(26.dp)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 9.dp, bottom = 10.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.76f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = resumeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = PureWhite,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceAtLeast(0.06f))
                        .height(4.dp)
                        .background(CinemaRed)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                ),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (entry.positionMs > 5_000L) "Resume from ${formatPlayerTime(entry.positionMs)}" else "Watch again",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                color = TextMuted,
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
    cardWidth: Dp = 148.dp,
    onItemFocused: ((MediaItem) -> Unit)? = null
) {
    if (items.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 22.dp)
    ) {
        TvSectionHeader(
            title = title,
            subtitle = subtitle,
            actionLabel = if (onSeeAll != null) "See All" else null,
            onActionClick = onSeeAll
        )
        Spacer(modifier = Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                    onFocused = { onItemFocused?.invoke(item) }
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
            contentPadding = PaddingValues(horizontal = 28.dp),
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
            contentPadding = PaddingValues(horizontal = 28.dp),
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
            contentPadding = PaddingValues(horizontal = 28.dp),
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
    keyPrefix: String
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(
            tabs,
            key = { _, tab -> "${keyPrefix}_$tab" },
            contentType = { _, _ -> "tv_subtab" }
        ) { _, tab ->
            TvActionChip(
                label = tab,
                selected = selected == tab,
                onClick = { onSelect(tab) }
            )
        }
    }
}

@Composable
private fun TvPosterGridRow(
    items: List<MediaItem>,
    columns: Int,
    onOpenMedia: (MediaItem) -> Unit,
    onItemFocused: ((MediaItem) -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items.forEach { media ->
            PosterCard(
                item = media,
                onClick = { onOpenMedia(media) },
                cardWidth = null,
                onFocused = { onItemFocused?.invoke(media) },
                modifier = Modifier.weight(1f)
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
            .padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    lineHeight = 24.sp,
                    letterSpacing = (-0.3).sp
                ),
                color = PureWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (actionLabel != null && onActionClick != null) {
            val shape = RoundedCornerShape(8.dp)
            var focused by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .onFocusChanged { focused = it.isFocused }
                    .clip(shape)
                    .background(if (focused) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                    .then(if (focused) Modifier.border(1.2.dp, PureWhite, shape) else Modifier)
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
            .padding(horizontal = 28.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 26.sp,
                letterSpacing = (-0.4).sp
            ),
            color = PureWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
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
    val shape = RoundedCornerShape(9.dp)
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(
                when {
                    focused -> Color(0xFFFFFFFF)
                    selected -> Color(0xFF334775)
                    else -> Color(0xFF202D4C)
                }
            )
            .border(
                width = when {
                    focused -> 1.5.dp
                    selected -> 1.dp
                    else -> 0.75.dp
                },
                brush = Brush.verticalGradient(
                    when {
                        focused -> listOf(Color.White, Color(0xFFC2D4FA))
                        selected -> listOf(Color.White.copy(alpha = 0.48f), Color.White.copy(alpha = 0.10f))
                        else -> listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.04f))
                    }
                ),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected || focused) FontWeight.ExtraBold else FontWeight.Medium,
                    fontSize = 13.sp,
                    letterSpacing = 0.1.sp
                ),
                color = if (focused) Color(0xFF0A1122) else if (selected) PureWhite else PureWhite.copy(alpha = 0.80f),
                maxLines = 1
            )
            if (showIndicator) {
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(if (selected) 18.dp else 0.dp)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(if (selected) CinemaRed else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun TvTopIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .size(40.dp)
            .clip(shape)
            .background(if (focused) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.07f))
            .then(if (focused) Modifier.border(1.5.dp, PureWhite, shape) else Modifier.border(0.6.dp, GlassHairline, shape))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = PureWhite,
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
            .background(if (focused) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.07f))
            .then(if (focused) Modifier.border(1.5.dp, PureWhite, shape) else Modifier.border(0.6.dp, GlassHairline, shape))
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
            .padding(horizontal = 28.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        val shape = RoundedCornerShape(10.dp)
        var focused by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .onFocusChanged { focused = it.isFocused }
                .clip(shape)
                .background(if (focused) Color.White.copy(alpha = 0.18f) else ObsidianCard)
                .then(if (focused) Modifier.border(1.4.dp, PureWhite, shape) else Modifier.border(0.8.dp, GlassHairline, shape))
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
            .padding(horizontal = 28.dp, vertical = 52.dp),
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
