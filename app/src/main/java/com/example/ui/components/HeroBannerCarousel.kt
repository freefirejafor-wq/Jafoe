package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.example.data.local.sanitizeLocalDocId
import com.example.data.model.MediaItem
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaRedDark
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.MidnightCanvasDeep
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

private val HeroMiniCardShape = RoundedCornerShape(15.dp)
private val HeroMiniPosterShape = RoundedCornerShape(9.dp)
private val HeroShowcaseShape = RoundedCornerShape(22.dp)
private val HeroMiniCardBg = Color(0xD9121B30)
private val HeroMiniCardInactiveBg = Color(0xB80E1526)
private val HeroMiniCardBorderBrush = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.26f),
        Color.White.copy(alpha = 0.06f)
    )
)
private val HeroTopHeaderScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to MidnightCanvasDeep.copy(alpha = 0.55f),
        0.26f to MidnightCanvasDeep.copy(alpha = 0.22f),
        0.46f to Color.Transparent
    )
)
private val HeroShowcasePosterShape = RoundedCornerShape(14.dp)
private val HeroShowcaseBorderBrush = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.30f),
        Color.White.copy(alpha = 0.08f)
    )
)
private val HeroCardAmbientScrim = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xCC0A101E),
        0.42f to Color(0xDE0E162B),
        1.0f to Color(0xF0111B36)
    )
)
private val HeroBottomMeltScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.44f to Color.Transparent,
        0.68f to ObsidianBackground.copy(alpha = 0.56f),
        0.86f to ObsidianBackground.copy(alpha = 0.90f),
        1.0f to ObsidianBackground
    )
)

/**
 * Unobstructed Cinema Hero Showcase Carousel:
 * - On Mobile: rounded edge-to-edge swipeable showcase cards positioned cleanly below the header
 *   so 100% of the artwork is visible with zero overlapping search bar, single bold title,
 *   bookmark toggle, and circular white play trigger.
 * - On Android TV: state-driven Crossfade with explicit D-Pad Prev/Next controls so focus never loops.
 */
@Composable
fun HeroBannerCarousel(
    banners: List<MediaItem>,
    watchlistIds: Set<String>,
    onPlayClick: (MediaItem) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onActiveBannerSettled: (MediaItem) -> Unit = {},
    playButtonFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    if (banners.isEmpty()) return

    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }

    if (isTvDevice) {
        TvHeroBannerCarousel(
            banners = banners,
            watchlistIds = watchlistIds,
            onPlayClick = onPlayClick,
            onToggleWatchlist = onToggleWatchlist,
            onActiveBannerSettled = onActiveBannerSettled,
            playButtonFocusRequester = playButtonFocusRequester,
            upFocusRequester = upFocusRequester,
            modifier = modifier
        )
        return
    }

    val pagerState = rememberPagerState(pageCount = { banners.size })

    LaunchedEffect(banners.size, pagerState.isScrollInProgress) {
        if (banners.size > 1 && !pagerState.isScrollInProgress) {
            while (true) {
                delay(6200)
                if (!pagerState.isScrollInProgress) {
                    val next = (pagerState.currentPage + 1) % banners.size
                    pagerState.animateScrollToPage(next)
                }
            }
        }
    }

    LaunchedEffect(pagerState.currentPage, banners, pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress) {
            delay(700L)
            banners.getOrNull(pagerState.currentPage)?.let(onActiveBannerSettled)
        }
    }

    // Pre-warm next slide backdrop for zero-flicker swiping
    LaunchedEffect(pagerState.currentPage, banners) {
        if (banners.size > 1) {
            val loader = Coil.imageLoader(context)
            val nextBanner = banners[(pagerState.currentPage + 1) % banners.size]
            val nextUrl = nextBanner.backdropUrl.ifBlank { nextBanner.posterUrl }.trim()
            if (nextUrl.isNotBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(nextUrl)
                        .memoryCacheKey(nextUrl)
                        .diskCacheKey(nextUrl)
                        .size(1080, 720)
                        .precision(Precision.AUTOMATIC)
                        .allowRgb565(true)
                        .allowHardware(true)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 14.dp),
            pageSpacing = 12.dp,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val item = banners.getOrNull(page) ?: return@HorizontalPager
            val docId = remember(item.id, item.title) { sanitizeLocalDocId(item.id, item.title) }
            val inWatchlist = watchlistIds.contains(item.id) || watchlistIds.contains(docId)
            val metaLine = remember(item.year, item.genres, item.mediaType) {
                buildList {
                    if (item.year.isNotBlank()) add(item.year)
                    val firstGenre = item.genres.firstOrNull()?.takeIf { it.isNotBlank() }
                    if (firstGenre != null) add(firstGenre) else add(item.mediaType.label)
                }.joinToString(" • ")
            }
            val ratingText = remember(item.rating) {
                item.rating.trim().takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(222.dp)
                    .shadow(
                        elevation = 10.dp,
                        shape = HeroShowcaseShape,
                        ambientColor = Color.Black,
                        spotColor = Color(0xFF0A1430)
                    )
                    .clip(HeroShowcaseShape)
                    .background(ObsidianCard)
                    .border(0.9.dp, HeroShowcaseBorderBrush, HeroShowcaseShape)
                    .cinemaClickable(shape = HeroShowcaseShape, pressedScale = 0.985f) {
                        onPlayClick(item)
                    }
                    .testTag("hero_play_button")
            ) {
                // Ambient full-bleed dimmed backdrop for depth
                CinedorPosterImage(
                    primaryUrl = item.backdropUrl.ifBlank { item.posterUrl },
                    fallbackUrl = item.posterUrl,
                    title = item.title,
                    targetWidthPx = 720,
                    targetHeightPx = 420,
                    showTitleOnError = false,
                    modifier = Modifier.fillMaxSize()
                )

                // Cool Midnight Sapphire glass wash so foreground poster & text pop
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(HeroCardAmbientScrim)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.06f),
                                    Color.Transparent,
                                    Color(0xD8090E1C)
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Left: Floating full uncropped 2:3 vertical poster
                    Box(
                        modifier = Modifier
                            .width(128.dp)
                            .height(192.dp)
                            .shadow(
                                elevation = 12.dp,
                                shape = HeroShowcasePosterShape,
                                ambientColor = Color.Black,
                                spotColor = Color.Black
                            )
                            .clip(HeroShowcasePosterShape)
                            .background(Color(0xFF10182C))
                            .border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.42f),
                                        Color.White.copy(alpha = 0.12f)
                                    )
                                ),
                                shape = HeroShowcasePosterShape
                            )
                    ) {
                        CinedorPosterImage(
                            primaryUrl = item.posterUrl.ifBlank { item.backdropUrl },
                            fallbackUrl = item.backdropUrl,
                            title = item.title,
                            targetWidthPx = 384,
                            targetHeightPx = 576,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Right: Sculpted 3D editorial info & action controls
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(192.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Sculpted 3D Featured Sapphire Badge
                            Box(
                                modifier = Modifier
                                    .shadow(
                                        elevation = 4.dp,
                                        shape = RoundedCornerShape(8.dp),
                                        spotColor = CinemaRed
                                    )
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(CinemaRed, CinemaRedDark)
                                        )
                                    )
                                    .border(
                                        0.7.dp,
                                        Color.White.copy(alpha = 0.34f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.5.dp)
                            ) {
                                Text(
                                    text = "FEATURED",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 9.sp,
                                        letterSpacing = 1.sp
                                    ),
                                    color = PureWhite,
                                    maxLines = 1
                                )
                            }

                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 19.5.sp,
                                    lineHeight = 23.sp,
                                    letterSpacing = (-0.4).sp,
                                    shadow = Shadow(
                                        color = Color.Black.copy(alpha = 0.72f),
                                        offset = Offset(0f, 2f),
                                        blurRadius = 8f
                                    )
                                ),
                                color = PureWhite,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (ratingText != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0x66121C34))
                                            .border(
                                                0.6.dp,
                                                CinemaGold.copy(alpha = 0.45f),
                                                RoundedCornerShape(6.dp)
                                            )
                                            .padding(horizontal = 5.5.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = CinemaGold,
                                            modifier = Modifier.size(11.dp)
                                        )
                                        Text(
                                            text = ratingText,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.5.sp
                                            ),
                                            color = PureWhite,
                                            maxLines = 1
                                        )
                                    }
                                }
                                if (metaLine.isNotBlank()) {
                                    Text(
                                        text = metaLine,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp
                                        ),
                                        color = PureWhite.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Action row: Tactile 3D white Watch pill + frosted glass Bookmark
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .shadow(
                                        elevation = 6.dp,
                                        shape = RoundedCornerShape(12.dp),
                                        ambientColor = Color.Black,
                                        spotColor = Color.White.copy(alpha = 0.25f)
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color(0xFFFFFFFF),
                                                Color(0xFFDCE5FA)
                                            )
                                        )
                                    )
                                    .border(
                                        0.8.dp,
                                        Color.White.copy(alpha = 0.8f),
                                        RoundedCornerShape(12.dp)
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Play ${item.title}",
                                    tint = OnPureWhite,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Watch",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp,
                                        letterSpacing = 0.1.sp
                                    ),
                                    color = OnPureWhite,
                                    maxLines = 1
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(38.dp)
                                    .shadow(
                                        elevation = 4.dp,
                                        shape = CircleShape,
                                        ambientColor = Color.Black,
                                        spotColor = Color(0xFF0A1430)
                                    )
                                    .clip(CircleShape)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color(0xCC28385E),
                                                Color(0xCC141E36)
                                            )
                                        )
                                    )
                                    .border(
                                        0.8.dp,
                                        Color.White.copy(alpha = 0.28f),
                                        CircleShape
                                    )
                                    .cinemaClickable(shape = CircleShape, pressedScale = 0.90f) {
                                        onToggleWatchlist(item)
                                    }
                                    .testTag("hero_watchlist_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (inWatchlist) CinedorIcons.Bookmark else CinedorIcons.BookmarkBorder,
                                    contentDescription = if (inWatchlist) "Saved" else "Add to Wishlist",
                                    tint = PureWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (banners.size > 1) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val dotCount = minOf(banners.size, 8)
                val activeDot = pagerState.currentPage % dotCount
                repeat(dotCount) { idx ->
                    val active = idx == activeDot
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .width(if (active) 20.dp else 6.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) CinemaRed else PureWhite.copy(alpha = 0.26f)
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHeroBannerCarousel(
    banners: List<MediaItem>,
    watchlistIds: Set<String>,
    onPlayClick: (MediaItem) -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onActiveBannerSettled: (MediaItem) -> Unit,
    playButtonFocusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    modifier: Modifier = Modifier
) {
    var activeIndex by rememberSaveable(banners.size) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, banners.lastIndex)
    val activeItem = banners[safeIndex]
    val nextItem = if (banners.size > 1) banners[(safeIndex + 1) % banners.size] else null

    LaunchedEffect(safeIndex, banners) {
        delay(700L)
        banners.getOrNull(safeIndex)?.let(onActiveBannerSettled)
    }

    val docId = remember(activeItem.id, activeItem.title) {
        sanitizeLocalDocId(activeItem.id, activeItem.title)
    }
    val inWatchlist = watchlistIds.contains(activeItem.id) || watchlistIds.contains(docId)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(376.dp)
            .background(ObsidianBackground)
    ) {
        Crossfade(
            targetState = activeItem,
            animationSpec = tween(durationMillis = 240),
            label = "tv_hero_artwork",
            modifier = Modifier.fillMaxSize()
        ) { item ->
            CinedorPosterImage(
                primaryUrl = item.backdropUrl.ifBlank { item.posterUrl },
                fallbackUrl = item.posterUrl,
                title = item.title,
                targetWidthPx = 960,
                targetHeightPx = 540,
                modifier = Modifier.fillMaxSize()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HeroTopHeaderScrim)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HeroBottomMeltScrim)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = activeItem.title,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.6).sp
                ),
                color = PureWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HeroPeekingMiniCard(
                    item = activeItem,
                    inWatchlist = inWatchlist,
                    isActive = true,
                    onPlayClick = { onPlayClick(activeItem) },
                    onToggleWatchlist = { onToggleWatchlist(activeItem) },
                    playButtonFocusRequester = playButtonFocusRequester,
                    upFocusRequester = upFocusRequester,
                    modifier = Modifier.width(360.dp)
                )

                if (nextItem != null) {
                    val nextDocId = remember(nextItem.id, nextItem.title) {
                        sanitizeLocalDocId(nextItem.id, nextItem.title)
                    }
                    val nextInWatchlist = watchlistIds.contains(nextItem.id) || watchlistIds.contains(nextDocId)
                    HeroPeekingMiniCard(
                        item = nextItem,
                        inWatchlist = nextInWatchlist,
                        isActive = false,
                        onPlayClick = { activeIndex = (safeIndex + 1) % banners.size },
                        onToggleWatchlist = { onToggleWatchlist(nextItem) },
                        playButtonFocusRequester = null,
                        upFocusRequester = upFocusRequester,
                        modifier = Modifier.width(300.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (banners.size > 1) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(44.dp)
                            .then(
                                if (upFocusRequester != null) {
                                    Modifier.focusProperties { up = upFocusRequester }
                                } else {
                                    Modifier
                                }
                            )
                            .tvFocusHighlight(CircleShape, PureWhite)
                            .cinemaClickable(shape = CircleShape) {
                                activeIndex = if (safeIndex == 0) banners.lastIndex else safeIndex - 1
                            }
                            .background(Color.White.copy(alpha = 0.12f), CircleShape)
                            .border(0.8.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                            .testTag("hero_tv_prev_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous featured title",
                            tint = PureWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(44.dp)
                            .then(
                                if (upFocusRequester != null) {
                                    Modifier.focusProperties { up = upFocusRequester }
                                } else {
                                    Modifier
                                }
                            )
                            .tvFocusHighlight(CircleShape, PureWhite)
                            .cinemaClickable(shape = CircleShape) {
                                activeIndex = (safeIndex + 1) % banners.size
                            }
                            .background(Color.White.copy(alpha = 0.12f), CircleShape)
                            .border(0.8.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                            .testTag("hero_tv_next_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next featured title",
                            tint = PureWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroPeekingMiniCard(
    item: MediaItem,
    inWatchlist: Boolean,
    isActive: Boolean,
    onPlayClick: () -> Unit,
    onToggleWatchlist: () -> Unit,
    playButtonFocusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    modifier: Modifier = Modifier
) {
    val metaLine = remember(item.year, item.genres, item.mediaType) {
        buildList {
            if (item.year.isNotBlank()) add(item.year)
            val firstGenre = item.genres.firstOrNull()?.takeIf { it.isNotBlank() }
            if (firstGenre != null) add(firstGenre) else add(item.mediaType.label)
        }.joinToString(" • ")
    }

    Row(
        modifier = modifier
            .height(78.dp)
            .then(
                if (playButtonFocusRequester != null) {
                    Modifier.focusRequester(playButtonFocusRequester)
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
            .tvFocusHighlight(HeroMiniCardShape, PureWhite)
            .cinemaClickable(shape = HeroMiniCardShape, pressedScale = 0.97f, onClick = onPlayClick)
            .background(
                color = if (isActive) HeroMiniCardBg else HeroMiniCardInactiveBg,
                shape = HeroMiniCardShape
            )
            .border(
                width = if (isActive) 0.85.dp else 0.6.dp,
                brush = HeroMiniCardBorderBrush,
                shape = HeroMiniCardShape
            )
            .padding(horizontal = 9.dp, vertical = 7.dp)
            .testTag("hero_play_button"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left vertical mini poster thumbnail
        Box(
            modifier = Modifier
                .width(46.dp)
                .height(64.dp)
                .clip(HeroMiniPosterShape)
                .background(ObsidianCard)
                .border(0.5.dp, Color.White.copy(alpha = 0.16f), HeroMiniPosterShape)
        ) {
            CinedorPosterImage(
                primaryUrl = item.posterUrl.ifBlank { item.backdropUrl },
                fallbackUrl = item.backdropUrl,
                title = item.title,
                targetWidthPx = 160,
                targetHeightPx = 240,
                showTitleOnError = false,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        // Center Title + Year/Genre/Rating Metadata
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    lineHeight = 17.sp
                ),
                color = PureWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (item.rating.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = CinemaGold,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = item.rating,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        ),
                        color = PureWhite
                    )
                }
                if (metaLine.isNotBlank()) {
                    Text(
                        text = if (item.rating.isNotBlank()) "• $metaLine" else metaLine,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Subtle Wishlist Bookmark icon button (48dp touch target)
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(36.dp)
                .cinemaClickable(shape = CircleShape, pressedScale = 0.90f, onClick = onToggleWatchlist)
                .testTag("hero_watchlist_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (inWatchlist) CinedorIcons.Bookmark else CinedorIcons.BookmarkBorder,
                contentDescription = if (inWatchlist) "Saved" else "Add to Wishlist",
                tint = if (inWatchlist) PureWhite else PureWhite.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.width(2.dp))

        // Luxury Pure-White circular Play orb with pitch-black icon (Apple TV+ / Cinema Noir contrast)
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(PureWhite)
                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play ${item.title}",
                tint = OnPureWhite,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}
