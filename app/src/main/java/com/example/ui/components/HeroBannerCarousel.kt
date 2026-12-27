package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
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
import androidx.compose.ui.layout.ContentScale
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

private val HeroMiniCardShape = RoundedCornerShape(15.dp)
private val HeroMiniPosterShape = RoundedCornerShape(9.dp)
private val HeroShowcaseShape = RoundedCornerShape(22.dp)
private val HeroMiniCardBg = Color(0xD9121318)
private val HeroMiniCardInactiveBg = Color(0xB80C0D12)
private val HeroMiniCardBorderBrush = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.20f),
        Color.White.copy(alpha = 0.05f)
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
        Color.White.copy(alpha = 0.22f),
        Color.White.copy(alpha = 0.06f)
    )
)
private val HeroCardAmbientScrim = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xCC0A0A0D),
        0.42f to Color(0xDE101116),
        1.0f to Color(0xF014151C)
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
    val isLowRam = remember(context) { context.isLowRamHardware() }
    val isLiteMode = isLowRam || CineNovaPerf.liteModeEnabled
    val pagerState = rememberPagerState(pageCount = { banners.size })

    LaunchedEffect(banners.size) {
        if (banners.size <= 1) return@LaunchedEffect
        snapshotFlow { pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { scrolling ->
                if (!scrolling) {
                    while (true) {
                        delay(6200)
                        if (!pagerState.isScrollInProgress) {
                            val next = (pagerState.currentPage + 1) % banners.size
                            pagerState.animateScrollToPage(next)
                        }
                    }
                }
            }
    }

    LaunchedEffect(banners) {
        snapshotFlow { pagerState.currentPage to pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collectLatest { (page, scrolling) ->
                if (!scrolling) {
                    delay(700L)
                    banners.getOrNull(page)?.let(onActiveBannerSettled)
                }
            }
    }

    // Pre-warm next slide backdrop matching CinedorPosterImage's exact clamped size & memoryCacheKey
    LaunchedEffect(banners, isTvDevice, isLowRam, isLiteMode) {
        if (banners.size <= 1) return@LaunchedEffect
        val effW = if (isTvDevice) 640 else if (isLiteMode) 820 else 1080
        val effH = if (isTvDevice) 285 else if (isLiteMode) 360 else 480
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collectLatest { currentPage ->
                val loader = Coil.imageLoader(context)
                val nextBanner = banners[(currentPage + 1) % banners.size]
                val nextUrl = nextBanner.backdropUrl.ifBlank { nextBanner.posterUrl }.trim()
                if (nextUrl.isNotBlank()) {
                    loader.enqueue(
                        ImageRequest.Builder(context)
                            .data(nextUrl)
                            .memoryCacheKey("$nextUrl@${effW}x${effH}")
                            .diskCacheKey(nextUrl)
                            .size(effW, effH)
                            .precision(Precision.INEXACT)
                            .allowRgb565(true)
                            .allowHardware(!isLowRam && !isTvDevice)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .build()
                    )
                }
            }
    }

    val rawSeasonRegex = remember { Regex("""(?i)\b(S0?\d{1,2})\b|Season\s*(\d{1,2})""") }
    val bracketNoiseRegex = remember { Regex("""\[[^\]]*]|\((?:19|20)\d{2}\)|\((?:Hindi|English|Bengali|Bangla|Tamil|Telugu|Dual\s*Audio|Multi\s*Audio)[^)]*\)""", RegexOption.IGNORE_CASE) }
    val trailingJunkRegex = remember {
        Regex("""(?i)\s*(?:[-:|/•]\s*)?(?:full\s*hd|hdrip|web-?dl|webrip|bluray|camrip|hdtc|hdts|4k|uhd|2160p|1080p|720p|480p|s0?\d{1,2}|season\s*\d{1,2}|ep\s*\d+[-–]\d+|grand\s*final\w*|completed?|uncut|unrated|extended|hindi\s*dub\w*|dual\s*audio)\s*$""")
    }

    val heroFullCardShape = remember { RoundedCornerShape(18.dp) }
    val heroFullScrim = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color(0x33070709),
                0.28f to Color.Transparent,
                0.56f to Color(0x7008080B),
                0.78f to Color(0xD408080B),
                1.0f to Color(0xF5070709)
            )
        )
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

            val (cleanTitle, seasonBadge) = remember(item.title) {
                val seasonMatch = rawSeasonRegex.find(item.title)
                val seasonNum = seasonMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: seasonMatch?.groupValues?.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { "S$it" }
                var t = bracketNoiseRegex.replace(item.title, " ").trim()
                repeat(3) {
                    val next = trailingJunkRegex.replace(t, "").trim()
                    if (next == t) return@repeat
                    t = next
                }
                t = t.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '•', ':')
                t.ifBlank { item.title } to seasonNum?.uppercase()
            }

            val metaLine = remember(item.year, item.genres, item.mediaType, seasonBadge) {
                buildList {
                    if (!seasonBadge.isNullOrBlank()) add(seasonBadge)
                    if (item.year.isNotBlank()) add(item.year)
                    val firstGenre = item.genres.firstOrNull()?.takeIf { it.isNotBlank() }
                    if (firstGenre != null) add(firstGenre) else add(item.mediaType.label)
                }.joinToString(" • ")
            }
            val ratingText = remember(item.rating) {
                item.rating.trim().takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
            }

            val heroArtworkUrl = remember(item.backdropUrl, item.posterUrl) {
                item.backdropUrl.ifBlank { item.posterUrl }
            }
            val heroAmbientColor = remember(item.accentColorHex) {
                parseHexColorOrNull(item.accentColorHex) ?: ObsidianCard
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(228.dp)
                    .clip(heroFullCardShape)
                    .background(heroAmbientColor)
                    .border(0.9.dp, HeroShowcaseBorderBrush, heroFullCardShape)
                    .cinemaClickable(shape = heroFullCardShape, pressedScale = 1f) {
                        onPlayClick(item)
                    }
                    .testTag("hero_play_button")
            ) {
                // Full-bleed edge-to-edge poster filling the compact 292.dp card (top-biased so faces/titles stay crisp)
                CinedorPosterImage(
                    primaryUrl = heroArtworkUrl,
                    fallbackUrl = item.posterUrl,
                    title = cleanTitle,
                    contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(0f, -0.45f),
                    targetWidthPx = 1080,
                    targetHeightPx = 720,
                    showTitleOnError = false,
                    modifier = Modifier.fillMaxSize()
                )

                // Silky bottom-heavy cinema gradient scrim so artwork shines at top & text pops below
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(heroFullScrim)
                )

                // Top-left floating FEATURED pill
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 14.dp, top = 14.dp)
                        .clip(CircleShape)
                        .background(Color(0x9E0A0A0D))
                        .border(
                            0.75.dp,
                            CinemaGold.copy(alpha = 0.55f),
                            CircleShape
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(CinemaGold)
                    )
                    Text(
                        text = "FEATURED",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 8.5.sp,
                            letterSpacing = 1.25.sp
                        ),
                        color = PureWhite,
                        maxLines = 1
                    )
                }

                // Bottom editorial title, clean metadata & Watch Now + Bookmark row
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = cleanTitle,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.5.sp,
                                lineHeight = 26.sp,
                                letterSpacing = (-0.45).sp,
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.80f),
                                    offset = Offset(0f, 2f),
                                    blurRadius = 10f
                                )
                            ),
                            color = PureWhite,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            if (ratingText != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0x99121318))
                                        .border(
                                            0.6.dp,
                                            CinemaGold.copy(alpha = 0.50f),
                                            RoundedCornerShape(6.dp)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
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
                                        fontSize = 11.5.sp
                                    ),
                                    color = PureWhite.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color(0xFFFFFFFF),
                                            Color(0xFFE6E8EE)
                                        )
                                    )
                                )
                                .border(
                                    0.8.dp,
                                    Color.White.copy(alpha = 0.85f),
                                    CircleShape
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play $cleanTitle",
                                tint = OnPureWhite,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Watch Now",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.5.sp,
                                    letterSpacing = 0.15.sp
                                ),
                                color = OnPureWhite,
                                maxLines = 1
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(0xB8181A21))
                                .border(
                                    0.85.dp,
                                    Color.White.copy(alpha = 0.24f),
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
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }

        if (banners.size > 1) {
            Spacer(modifier = Modifier.height(7.dp))
            HeroPagerIndicatorDots(
                totalCount = banners.size,
                currentPageProvider = { pagerState.currentPage }
            )
        }
    }
}

@Composable
private fun HeroPagerIndicatorDots(
    totalCount: Int,
    currentPageProvider: () -> Int
) {
    val dotCount = minOf(totalCount, 8)
    val activeDot by remember(dotCount) { derivedStateOf { currentPageProvider() % dotCount } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(dotCount) { idx ->
            val active = idx == activeDot
            val dotWidth by animateDpAsState(
                targetValue = if (active) 22.dp else 6.dp,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f),
                label = "hero_dot_$idx"
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .width(dotWidth)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(
                        if (active) PureWhite else PureWhite.copy(alpha = 0.24f)
                    )
            )
        }
    }
}
