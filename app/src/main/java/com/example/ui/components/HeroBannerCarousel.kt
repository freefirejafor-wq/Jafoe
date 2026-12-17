package com.example.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.data.local.sanitizeLocalDocId
import com.example.data.model.MediaItem
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaTintedSurface
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

/**
 * Apple TV+ / Netflix Flagship Full-Bleed Cinema Hero Carousel:
 * - Pure neutral OLED vignette scrim (zero colored neon fog)
 * - Editorial display headline + subtle IMDb rating & genre metadata
 * - Iconic crisp solid White Play Now CTA + translucent glass My List CTA
 * - Minimal crisp white dash pager indicator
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
    val pagerState = rememberPagerState(pageCount = { banners.size })

    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }

    LaunchedEffect(banners.size, pagerState.isScrollInProgress, isTvDevice) {
        if (!isTvDevice && banners.size > 1 && !pagerState.isScrollInProgress) {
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

    LaunchedEffect(pagerState.currentPage, banners, isTvDevice) {
        if (!isTvDevice && banners.size > 1) {
            val loader = Coil.imageLoader(context)
            val nextBanner = banners[(pagerState.currentPage + 1) % banners.size]
            val nextUrl = nextBanner.backdropUrl.ifBlank { nextBanner.posterUrl }.trim()
            if (nextUrl.isNotBlank()) {
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(nextUrl)
                        .memoryCacheKey(nextUrl)
                        .diskCacheKey(nextUrl)
                        .size(1080, 640)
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

    val cardShape = RoundedCornerShape(20.dp)
    val bannerHeight = if (isTvDevice) 304.dp else 258.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(bannerHeight)
            .clip(cardShape)
            .background(ObsidianCard)
            .border(1.dp, Color.White.copy(alpha = 0.12f), cardShape)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = banners.getOrNull(page) ?: return@HorizontalPager
            val docId = remember(item.id, item.title) { sanitizeLocalDocId(item.id, item.title) }
            val inWatchlist = watchlistIds.contains(item.id) || watchlistIds.contains(docId)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (!isTvDevice) Modifier.clickable { onPlayClick(item) } else Modifier)
            ) {
                CinedorPosterImage(
                    primaryUrl = item.backdropUrl.ifBlank { item.posterUrl },
                    fallbackUrl = item.posterUrl,
                    title = item.title,
                    targetWidthPx = if (isTvDevice) 960 else 1080,
                    targetHeightPx = if (isTvDevice) 540 else 600,
                    modifier = Modifier.fillMaxSize()
                )

                // Clean bottom-weighted cinematic scrim leaving top artwork bright & clear
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.38f to Color.Transparent,
                                    0.64f to ObsidianBackground.copy(alpha = 0.56f),
                                    0.86f to ObsidianBackground.copy(alpha = 0.88f),
                                    1.0f to ObsidianBackground.copy(alpha = 0.96f)
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = if (banners.size > 1) 24.dp else 14.dp
                        )
                ) {
                    // Compact Editorial Metadata Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.42f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 2.5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(CinemaRed)
                            )
                            Text(
                                text = item.mediaType.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    letterSpacing = 0.8.sp
                                ),
                                color = PureWhite
                            )
                        }

                        if (item.rating.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = CinemaGold,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = item.rating,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp
                                    ),
                                    color = PureWhite
                                )
                            }
                        }

                        val metaTail = listOfNotNull(
                            item.year.takeIf { it.isNotBlank() },
                            item.genres.firstOrNull()?.takeIf { it.isNotBlank() }
                        ).joinToString(" • ")

                        if (metaTail.isNotBlank()) {
                            Text(
                                text = if (item.rating.isNotBlank()) "• $metaTail" else metaTail,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = if (isTvDevice) 24.sp else 20.5.sp,
                            lineHeight = if (isTvDevice) 28.sp else 24.sp,
                            letterSpacing = (-0.4).sp
                        ),
                        color = PureWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Flagship Action Row: CinemaRed Primary Play CTA + Translucent Glass Wishlist Pill
                    val buttonHeight = if (isTvDevice) 46.dp else 42.dp
                    val buttonRadius = RoundedCornerShape(12.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1.15f)
                                .minimumInteractiveComponentSize()
                                .height(buttonHeight)
                                .clip(buttonRadius)
                                .background(CinemaRed)
                                .then(
                                    if (playButtonFocusRequester != null && page == pagerState.currentPage) {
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
                                .tvFocusHighlight(buttonRadius, PureWhite)
                                .clickable { onPlayClick(item) }
                                .testTag("hero_play_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = PureWhite,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = stringResource(R.string.play_now),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.5.sp
                                    ),
                                    color = PureWhite
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .height(buttonHeight)
                                .clip(buttonRadius)
                                .background(if (inWatchlist) CinemaTintedSurface else Color.Black.copy(alpha = 0.46f))
                                .border(
                                    width = if (inWatchlist) 1.2.dp else 0.9.dp,
                                    color = if (inWatchlist) CinemaRed else Color.White.copy(alpha = 0.24f),
                                    shape = buttonRadius
                                )
                                .then(
                                    if (upFocusRequester != null) {
                                        Modifier.focusProperties { up = upFocusRequester }
                                    } else {
                                        Modifier
                                    }
                                )
                                .tvFocusHighlight(buttonRadius, CinemaRed)
                                .clickable { onToggleWatchlist(item) }
                                .testTag("hero_watchlist_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (inWatchlist) CinedorIcons.Bookmark else CinedorIcons.BookmarkBorder,
                                    contentDescription = null,
                                    tint = if (inWatchlist) CinemaRed else PureWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (inWatchlist) "Saved" else "Wishlist",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.5.sp
                                    ),
                                    color = PureWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Crisp pill + dot pager indicator tucked neatly at bottom of the hero card
        if (banners.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(banners.size) { index ->
                    val active = pagerState.currentPage == index
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 20.dp else 5.dp,
                        label = "hero_dot_width_$index"
                    )
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .width(dotWidth)
                            .clip(CircleShape)
                            .background(
                                if (active) CinemaRed else Color.White.copy(alpha = 0.34f)
                            )
                    )
                }
            }
        }
    }
}
