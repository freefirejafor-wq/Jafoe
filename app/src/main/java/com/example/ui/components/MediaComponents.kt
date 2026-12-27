package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.example.data.model.SportsMatch
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaRedDark
import com.example.ui.theme.CinemaTintedSurface
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSoftRim
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.SoraFontFamily
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RankBronze
import com.example.ui.theme.RankGold
import com.example.ui.theme.RankSilver
import com.example.ui.theme.ScrimDeep
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val sportsTimeFormatter = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MMM d • HH:mm", Locale.US)
}

fun formatShortPosterBadge(rawBadge: String): String {
    val cleaned = rawBadge.trim()
    if (cleaned.isBlank()) return ""
    val upper = cleaned.uppercase(Locale.US)
    return when {
        upper.contains("BENGALI") || upper.contains("BANGLA") || upper == "BN" -> "Bangla"
        upper.contains("HINDI") || upper == "HI" -> "Hindi"
        upper.contains("ENGLISH") || upper == "EN" -> "English"
        upper.contains("KOREAN") || upper == "KO" -> "Korean"
        upper.contains("JAPANESE") || upper == "JA" -> "Japanese"
        upper.contains("CHINESE") || upper.contains("MANDARIN") -> "Chinese"
        upper.contains("TAMIL") -> "Tamil"
        upper.contains("TELUGU") -> "Telugu"
        upper.contains("DUB") -> "Dubbed"
        upper.contains("SUB") -> "Sub"
        upper.contains("4K") || upper.contains("UHD") -> "4K"
        upper.contains("1080") -> "FHD"
        upper.contains("720") -> "HD"
        else -> cleaned.take(7)
    }
}

object CineNovaPerf {
    var liteModeEnabled: Boolean by mutableStateOf(false)
}

/**
 * Crash-proof directional D-pad focus helper for Android TV.
 * Unlike Modifier.focusProperties { down = requester }, this NEVER throws
 * IllegalStateException when a target inside a LazyColumn/LazyRow or conditional
 * loading/empty state is unattached or recycled — it cleanly falls back to
 * Compose's built-in 2D spatial focus search.
 */
fun Modifier.safeDirectionalFocus(
    up: FocusRequester? = null,
    down: FocusRequester? = null,
    left: FocusRequester? = null,
    right: FocusRequester? = null
): Modifier {
    if (up == null && down == null && left == null && right == null) return this
    return this.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val target = when (ev.key) {
            Key.DirectionUp -> up
            Key.DirectionDown -> down
            Key.DirectionLeft -> left
            Key.DirectionRight -> right
            else -> null
        } ?: return@onPreviewKeyEvent false
        runCatching { target.requestFocus() }.isSuccess
    }
}

private val POSTER_YEAR_REGEX = Regex("""\b(19\d{2}|20\d{2})\b""")

private fun formatCompactFooterCode(rawBadge: String): String {
    val cleaned = rawBadge.trim()
    if (cleaned.isBlank()) return ""
    val upper = cleaned.uppercase(Locale.US)
    val isDub = upper.contains("DUB")
    return when {
        upper.contains("4K") || upper.contains("UHD") || upper.contains("2160") -> "4K"
        upper.contains("BENGALI") || upper.contains("BANGLA") || upper == "BN" -> if (isDub) "BN DUB" else "BN"
        upper.contains("HINDI") || upper == "HI" -> if (isDub) "HI DUB" else "HI"
        upper.contains("ENGLISH") || upper == "EN" -> if (isDub) "EN DUB" else "EN"
        upper.contains("KOREAN") || upper == "KO" -> "KO"
        upper.contains("JAPANESE") || upper == "JA" -> "JA"
        upper.contains("CHINESE") || upper.contains("MANDARIN") -> "ZH"
        upper.contains("TAMIL") -> "TA"
        upper.contains("TELUGU") -> "TE"
        upper.contains("MALAYALAM") -> "ML"
        isDub -> "DUB"
        upper.contains("SUB") -> "SUB"
        upper.contains("1080") -> "FHD"
        upper.contains("720") -> "HD"
        else -> cleaned.take(6).uppercase(Locale.US)
    }
}

@Composable
fun CinedorPosterImage(
    primaryUrl: String,
    fallbackUrl: String = "",
    title: String = "",
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    targetWidthPx: Int = 520,
    targetHeightPx: Int = 780,
    showTitleOnError: Boolean = true
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val isLowRam = remember(context) { context.isLowRamHardware() }
    val isBudgetRam = remember(context) { context.isBudgetRamHardware() }
    val isLiteMode = isLowRam || CineNovaPerf.liteModeEnabled
    val effWidthPx = remember(targetWidthPx, isTvDevice, isLiteMode, isBudgetRam) {
        if (isTvDevice) {
            if (targetWidthPx <= 600) minOf(targetWidthPx, 190) else minOf(targetWidthPx, 640)
        } else {
            if (targetWidthPx <= 600) {
                minOf(targetWidthPx, if (isLiteMode) 190 else if (isBudgetRam) 220 else 280)
            } else {
                minOf(targetWidthPx, if (isLiteMode) 720 else if (isBudgetRam) 860 else 1080)
            }
        }
    }
    val effHeightPx = remember(targetHeightPx, isTvDevice, isLiteMode, isBudgetRam) {
        if (isTvDevice) {
            if (targetHeightPx <= 800) minOf(targetHeightPx, 285) else minOf(targetHeightPx, 360)
        } else {
            if (targetHeightPx <= 800) {
                minOf(targetHeightPx, if (isLiteMode) 285 else if (isBudgetRam) 330 else 420)
            } else {
                minOf(targetHeightPx, if (isLiteMode) 420 else if (isBudgetRam) 500 else 640)
            }
        }
    }
    val candidates = remember(primaryUrl, fallbackUrl) {
        listOf(primaryUrl.trim(), fallbackUrl.trim()).filter { it.isNotBlank() }.distinct()
    }
    var candidateIndex by remember(candidates) { mutableStateOf(0) }
    var imageState by remember(candidates) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    val activeUrl = candidates.getOrNull(candidateIndex)

    Box(
        modifier = modifier.background(ObsidianCard),
        contentAlignment = Alignment.Center
    ) {
        if (activeUrl != null) {
            val request = remember(activeUrl, effWidthPx, effHeightPx, isLowRam, isBudgetRam, isTvDevice) {
                ImageRequest.Builder(context)
                    .data(activeUrl)
                    // Include the decoded size in the memory key so a small grid thumbnail can
                    // never be reused for a large hero/detail request (blurry upscaled posters).
                    .memoryCacheKey("$activeUrl@${effWidthPx}x${effHeightPx}")
                    .diskCacheKey(activeUrl)
                    .size(effWidthPx, effHeightPx)
                    .precision(Precision.INEXACT)
                    .allowRgb565(true)
                    .allowHardware(!isLowRam && !isTvDevice && !isBudgetRam)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = contentScale,
                alignment = alignment,
                onState = { state ->
                    // Zero-recomposition fast path for BOTH Mobile & TV: never trigger 2-3 Compose recompositions
                    // per poster on Empty -> Loading -> Success during a scroll fling! Only react on Error.
                    if (state is AsyncImagePainter.State.Error) {
                        if (candidateIndex + 1 < candidates.size) {
                            candidateIndex += 1
                        } else if (imageState !is AsyncImagePainter.State.Error) {
                            imageState = state
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!isTvDevice && (activeUrl == null || imageState is AsyncImagePainter.State.Loading)) {
            CinemaStaticPosterPlaceholder(modifier = Modifier.fillMaxSize())
        }

        if (activeUrl == null || (imageState is AsyncImagePainter.State.Error && candidateIndex + 1 >= candidates.size)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(ObsidianSurfaceVariant, ObsidianCard, ObsidianSurface)
                        )
                    )
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = CinedorIcons.Movie,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(26.dp)
                    )
                    if (showTitleOnError && title.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.5.sp
                            ),
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private val PosterCardShape = RoundedCornerShape(12.dp)
private val PosterBadgeShape6 = RoundedCornerShape(6.dp)
private val PosterTitleStyleCompact = androidx.compose.ui.text.TextStyle(
    fontFamily = SoraFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 10.6.sp,
    lineHeight = 12.8.sp,
    letterSpacing = (-0.18).sp
)
private val PosterTitleStyleWide = androidx.compose.ui.text.TextStyle(
    fontFamily = SoraFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 12.5.sp,
    lineHeight = 15.5.sp,
    letterSpacing = (-0.18).sp
)
private val PosterMetaStyleCompact = androidx.compose.ui.text.TextStyle(
    fontFamily = SoraFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 9.5.sp,
    letterSpacing = 0.15.sp
)
private val PosterMetaStyleWide = androidx.compose.ui.text.TextStyle(
    fontFamily = SoraFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 11.sp,
    letterSpacing = 0.15.sp
)
private val PosterCardSurfaceBrush = Brush.verticalGradient(
    colors = listOf(
        ObsidianCard,
        ObsidianSurface,
        ObsidianBackground
    )
)
private val PosterGlassRimBrush = Brush.linearGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.24f),
        Color.White.copy(alpha = 0.10f),
        Color.White.copy(alpha = 0.05f)
    )
)
private val PosterGlassSheenBrush = Brush.linearGradient(
    colorStops = arrayOf(
        0.0f to Color.White.copy(alpha = 0.10f),
        0.24f to Color.White.copy(alpha = 0.03f),
        0.52f to Color.Transparent
    )
)
private val PosterGlassBadgeBg = Color(0xC80C0D12)
private val PosterGlassBadgeRimBrush = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.28f),
        Color.White.copy(alpha = 0.08f)
    )
)
private val ULTRA_HD_REGEX = Regex("""(?i)\b(4k|2160p|uhd)\b""")
private val PosterBottomVignetteBrush = Brush.verticalGradient(
    listOf(Color.Transparent, ObsidianBackground.copy(alpha = 0.90f))
)
private val PosterBottomFadeBrush = Brush.verticalGradient(
    listOf(
        Color.Transparent,
        ObsidianSurface.copy(alpha = 0.88f)
    )
)
private val SectionSeeAllShape = CircleShape

private val TvFocusCyan = Color(0xFF00E5FF)
private val TvPosterCardSolidBg = ObsidianSurface
private val TvPosterCardHairline = Color(0x22FFFFFF)

@Composable
internal fun Modifier.tvFocusableCard(
    shape: Shape,
    onFocused: (() -> Unit)? = null
): Modifier {
    val context = LocalContext.current
    val isTv = remember(context) { context.isAndroidTvDevice() }
    if (!isTv) return this
    // Read focus strictly inside drawWithContent so D-Pad navigation causes ZERO recompositions and ZERO relayouts.
    val focusedState = remember { mutableStateOf(false) }
    return this
        .onFocusChanged { state ->
            val nowFocused = state.isFocused
            if (nowFocused && !focusedState.value) {
                onFocused?.invoke()
            }
            if (focusedState.value != nowFocused) {
                focusedState.value = nowFocused
            }
        }
        .drawWithContent {
            drawContent()
            if (focusedState.value) {
                val strokePx = 2.6.dp.toPx()
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(
                    outline = outline,
                    color = TvFocusCyan,
                    style = Stroke(width = strokePx)
                )
            }
        }
}

internal fun parseHexColorOrNull(hex: String): Color? {
    val clean = hex.trim()
    if (!clean.startsWith("#") || clean.length != 7) return null
    return runCatching { Color(android.graphics.Color.parseColor(clean)) }.getOrNull()
}

@Composable
fun PosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rankNumber: Int? = null,
    cardWidth: Dp? = 96.dp,
    showNewBadge: Boolean = false,
    highlightRating: Boolean = false,
    onFocused: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val isLowRam = remember(context) { context.isLowRamHardware() }
    val isWideCard = cardWidth == null || isTvDevice
    val effectiveCardWidth = if (isTvDevice && cardWidth != null) maxOf(cardWidth, 108.dp) else cardWidth
    val is4kBadge = remember(item.qualityBadge, item.title, item.source) {
        val q = item.qualityBadge.uppercase(Locale.US)
        val isDownscaled = q.contains("DS4K") || item.title.contains("DS4K", ignoreCase = true)
        if (isDownscaled) {
            false
        } else {
            val isMovieBoxOnly = item.source.equals("moviebox", ignoreCase = true)
            q.contains("2160") ||
                (!isMovieBoxOnly && (q.contains("4K") || q.contains("UHD") || ULTRA_HD_REGEX.containsMatchIn(item.title)))
        }
    }
    val footerCode = remember(item.languageBadge, item.qualityBadge, is4kBadge) {
        val lang = formatCompactFooterCode(item.languageBadge)
        val qual = formatCompactFooterCode(item.qualityBadge)
        if (lang.isNotBlank()) lang else if (is4kBadge) "4K" else qual
    }
    val displayYear = remember(item.year, item.title) {
        item.year.trim().takeIf { it.isNotBlank() && it != "0" }
            ?: POSTER_YEAR_REGEX.find(item.title)?.groupValues?.getOrNull(1)
            ?: ""
    }
    val isUltraHd = is4kBadge || footerCode == "4K"
    val isBudgetRam = remember(context) { context.isBudgetRamHardware() }
    val isLightweight = isTvDevice || isLowRam || isBudgetRam || CineNovaPerf.liteModeEnabled
    val sizeMod = if (effectiveCardWidth != null) modifier.width(effectiveCardWidth) else modifier

    Box(
        modifier = sizeMod
            .tvFocusableCard(PosterCardShape, onFocused = onFocused)
            .cinemaClickable(shape = PosterCardShape, pressedScale = 1f, onClick = onClick)
            .background(ObsidianCard, PosterCardShape)
            .border(0.75.dp, GlassHairline, PosterCardShape)
            .clip(PosterCardShape)
            .testTag("poster_card_${item.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top unobstructed poster artwork area (zero-CPU dynamic ambient hue placeholder from MovieBox avgHueDark)
            val posterPlaceholderColor = remember(item.accentColorHex) {
                parseHexColorOrNull(item.accentColorHex) ?: ObsidianCard
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.68f)
                    .background(posterPlaceholderColor)
            ) {
                CinedorPosterImage(
                    primaryUrl = item.posterUrl,
                    fallbackUrl = item.backdropUrl,
                    title = item.title,
                    targetWidthPx = if (isTvDevice) (if (isLowRam || CineNovaPerf.liteModeEnabled) 180 else 190) else (if (isLowRam || CineNovaPerf.liteModeEnabled) 190 else if (isBudgetRam) 220 else 280),
                    targetHeightPx = if (isTvDevice) (if (isLowRam || CineNovaPerf.liteModeEnabled) 265 else 285) else (if (isLowRam || CineNovaPerf.liteModeEnabled) 285 else if (isBudgetRam) 330 else 420),
                    modifier = Modifier.fillMaxSize()
                )

                // Skip extra diagonal sheen overdraw on TV, 1-4GB RAM & Lite Mode for higher FPS
                if (!isLightweight) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(PosterGlassSheenBrush)
                    )
                }

                // Soft blend into dark card footer (skip extra gradient overdraw on TV & 1-4GB RAM for 60fps scroll)
                if (!isLightweight) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .align(Alignment.BottomCenter)
                            .background(PosterBottomFadeBrush)
                    )
                }

                // Frosted Midnight Sapphire glass NEW pill top-start on fresh releases
                if (showNewBadge) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(7.dp)
                            .clip(CircleShape)
                            .background(PosterGlassBadgeBg)
                            .border(0.65.dp, PosterGlassBadgeRimBrush, CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(CinemaRed)
                        )
                        Text(
                            text = "NEW",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SoraFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 8.sp,
                                letterSpacing = 0.6.sp
                            ),
                            color = PureWhite,
                            maxLines = 1
                        )
                    }
                }

                // Crisp Golden 4K Ultra HD badge top-end on genuine 4K/2160p titles
                if (is4kBadge) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xE0181204))
                            .border(0.9.dp, CinemaGold.copy(alpha = 0.88f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "4K",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SoraFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = if (isWideCard) 9.sp else 8.2.sp,
                                letterSpacing = 0.5.sp
                            ),
                            color = CinemaGold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Compact Episode Update pill bottom-start (e.g. "EP 12", "Full 16 EP")
                if (item.updateBadge.isNotBlank() &&
                    com.example.data.remote.RemoteHotPatchRuntime.enableEpisodeBadges
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 5.dp, bottom = 5.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCC0C0D12))
                            .border(0.6.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = item.updateBadge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SoraFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isWideCard) 8.6.sp else 7.8.sp,
                                lineHeight = if (isWideCard) 10.5.sp else 9.5.sp
                            ),
                            color = PureWhite.copy(alpha = 0.94f),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Giant Cinema Chart Translucent Rank Watermark bottom-end (1, 2, 3...)
                if (rankNumber != null) {
                    Text(
                        text = rankNumber.toString(),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFamily = SoraFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = if (isWideCard) 42.sp else 36.sp,
                            lineHeight = if (isWideCard) 42.sp else 36.sp,
                            letterSpacing = (-1.8).sp
                        ),
                        color = PureWhite.copy(alpha = 0.88f),
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 5.dp, bottom = 0.dp)
                    )
                } else if (highlightRating && item.rating.isNotBlank()) {
                    // Gold IMDb rating pill bottom-end for Top Rated showcase
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(Color(0xC80E0F14))
                            .border(0.65.dp, CinemaGold.copy(alpha = 0.55f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = CinemaGold,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = item.rating,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = SoraFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp
                            ),
                            color = PureWhite,
                            maxLines = 1
                        )
                    }
                }
            }

            // Unified Dark Glass Editorial Footer (compact & zero blank dark gap above 1-line titles)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isWideCard) 7.dp else 4.5.dp,
                        vertical = if (isWideCard) 6.5.dp else 4.5.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = item.title,
                    style = if (isWideCard) PosterTitleStyleWide else PosterTitleStyleCompact,
                    color = PureWhite,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )

                val hasYear = displayYear.isNotBlank()
                val hasBadge = footerCode.isNotBlank()
                if (hasYear || hasBadge || item.rating.isNotBlank()) {
                    Spacer(modifier = Modifier.height(if (isWideCard) 3.5.dp else 2.5.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                    ) {
                        if (hasYear) {
                            Text(
                                text = displayYear,
                                style = if (isWideCard) PosterMetaStyleWide else PosterMetaStyleCompact,
                                color = com.example.ui.theme.TextSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        } else if (item.rating.isNotBlank()) {
                            Text(
                                text = "★ ${item.rating}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = SoraFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = if (isWideCard) 10.8.sp else 9.5.sp
                                ),
                                color = CinemaGold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (hasBadge) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (isUltraHd) Color(0xFF282010) else ObsidianSurfaceVariant)
                                    .border(
                                        width = 0.75.dp,
                                        color = if (isUltraHd) {
                                            CinemaGold.copy(alpha = 0.72f)
                                        } else {
                                            Color.White.copy(alpha = 0.24f)
                                        },
                                        shape = CircleShape
                                    )
                                    .padding(
                                        horizontal = if (isWideCard) 6.5.dp else 5.dp,
                                        vertical = 1.dp
                                    )
                            ) {
                                Text(
                                    text = footerCode,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = SoraFontFamily,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = if (isWideCard) 8.8.sp else 7.8.sp,
                                        lineHeight = if (isWideCard) 10.5.sp else 9.5.sp,
                                        letterSpacing = 0.35.sp
                                    ),
                                    color = if (isUltraHd) CinemaGold else PureWhite.copy(alpha = 0.92f),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SportsMatchCard(
    match: SportsMatch,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 282.dp
) {
    val formattedStart = remember(match.startTime) {
        val raw = match.startTime.trim()
        val millis = raw.toLongOrNull()
        if (millis != null && millis > 1_000_000_000L) {
            val adjusted = if (millis < 10_000_000_000L) millis * 1000L else millis
            runCatching { sportsTimeFormatter.get()?.format(Date(adjusted)).orEmpty() }.getOrDefault(raw)
        } else {
            raw
        }
    }
    val hasStream = match.streamUrl.isNotBlank() || match.streamOptions.isNotEmpty()
    val sizeMod = if (cardWidth != null) modifier.width(cardWidth) else modifier

    val cardShape = RoundedCornerShape(12.dp)
    Surface(
        shape = cardShape,
        color = ObsidianCard,
        modifier = sizeMod
            .tvFocusableCard(cardShape)
            .clip(cardShape)
            .border(
                width = 0.75.dp,
                color = if (match.isLive) CinemaRed.copy(alpha = 0.50f) else GlassSoftRim,
                shape = cardShape
            )
            .clickable(onClick = onClick)
            .testTag("sports_card_${match.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = match.league.ifBlank { "Live Match" },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (match.isLive) CinemaRed.copy(alpha = 0.16f) else ObsidianSurfaceVariant
                        )
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (match.isLive) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(CinemaRed)
                        )
                    }
                    Text(
                        text = if (match.isLive) "LIVE" else formattedStart.ifBlank { match.statusText.ifBlank { "UPCOMING" } },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 9.5.sp
                        ),
                        color = if (match.isLive) CinemaRed else TextSecondary,
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SportsTeamBadge(
                    name = match.homeTeam,
                    logoUrl = match.homeLogo,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = match.scoreText.ifBlank { "VS" },
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    ),
                    color = PureWhite,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                SportsTeamBadge(
                    name = match.awayTeam,
                    logoUrl = match.awayLogo,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (hasStream) PureWhite else ObsidianSurfaceVariant
                    )
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (hasStream) Icons.Rounded.PlayArrow else CinedorIcons.NotificationsNone,
                    contentDescription = null,
                    tint = if (hasStream) OnPureWhite else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = when {
                        hasStream && match.isLive -> "Watch Live"
                        hasStream -> "Stream Feed"
                        else -> stringResource(R.string.notify_me)
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (hasStream) OnPureWhite else TextSecondary
                )
            }
        }
    }
}

@Composable
private fun SportsTeamBadge(
    name: String,
    logoUrl: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isLowRam = remember(context) { context.isLowRamHardware() }
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(ObsidianSurfaceVariant)
                .border(0.6.dp, GlassSoftRim, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (logoUrl.isNotBlank()) {
                val logoRequest = remember(logoUrl, isLowRam, isTvDevice) {
                    ImageRequest.Builder(context)
                        .data(logoUrl)
                        .memoryCacheKey("$logoUrl@160x160")
                        .diskCacheKey(logoUrl)
                        .size(160, 160)
                        .precision(Precision.INEXACT)
                        .allowRgb565(true)
                        .allowHardware(!isLowRam && !isTvDevice)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                }
                AsyncImage(
                    model = logoRequest,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = name.take(2).uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun CategoryBannerChip(
    label: String,
    previewImageUrl: String?,
    accentColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chipShape = RoundedCornerShape(13.dp)
    val gradColors = if (accentColors.size >= 2) {
        accentColors
    } else {
        listOf(ObsidianCard, ObsidianSurface)
    }
    Box(
        modifier = modifier
            .height(48.dp)
            .width(128.dp)
            .tvFocusableCard(chipShape)
            .cinemaClickable(shape = chipShape, pressedScale = 0.95f, onClick = onClick)
            .clip(chipShape)
            .background(Brush.linearGradient(gradColors), chipShape)
            .border(
                width = 0.85.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f))
                ),
                shape = chipShape
            )
    ) {
        if (!previewImageUrl.isNullOrBlank()) {
            CinedorPosterImage(
                primaryUrl = previewImageUrl,
                title = label,
                targetWidthPx = 220,
                targetHeightPx = 110,
                showTitleOnError = false,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to gradColors.first().copy(alpha = 0.88f),
                            0.55f to gradColors.last().copy(alpha = 0.72f),
                            1.0f to gradColors.last().copy(alpha = 0.56f)
                        )
                    )
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontFamily = SoraFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp
            ),
            color = PureWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 12.dp)
        )
    }
}

@Composable
fun UpcomingReleaseCard(
    item: MediaItem,
    isReminded: Boolean,
    onToggleReminder: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 116.dp
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val sizeMod = if (cardWidth != null) modifier.width(cardWidth) else modifier
    val dateLabel = remember(item.releaseDate, item.year) {
        item.releaseDate.ifBlank { item.year.ifBlank { "Soon" } }
    }
    val posterShape = RoundedCornerShape(10.dp)

    Column(
        modifier = sizeMod
            .tvFocusableCard(posterShape)
            .cinemaClickable(
                shape = posterShape,
                pressedScale = if (isTvDevice) 1f else 0.96f,
                onClick = onClick
            )
            .testTag("upcoming_card_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(posterShape)
                .background(ObsidianCard)
                .border(0.6.dp, PosterGlassRimBrush, posterShape)
        ) {
            CinedorPosterImage(
                primaryUrl = item.posterUrl,
                fallbackUrl = item.backdropUrl,
                title = item.title,
                modifier = Modifier.fillMaxSize()
            )

            // Top-left pure obsidian glass release date badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xDC000000))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp
                    ),
                    color = PureWhite,
                    maxLines = 1
                )
            }

            // Top-right compact bell reminder toggle (non-focusable badge on TV to prevent double D-pad focus traps)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .then(if (!isTvDevice) Modifier.minimumInteractiveComponentSize() else Modifier)
                    .padding(4.dp)
                    .size(30.dp)
                    .then(
                        if (!isTvDevice) {
                            Modifier.cinemaClickable(
                                shape = CircleShape,
                                pressedScale = 0.90f,
                                onClick = onToggleReminder
                            )
                        } else {
                            Modifier
                        }
                    )
                    .background(
                        color = if (isReminded) PureWhite else Color(0xDC000000),
                        shape = CircleShape
                    )
                    .border(
                        width = 0.6.dp,
                        color = if (isReminded) PureWhite else Color.White.copy(alpha = 0.22f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isReminded) Icons.Rounded.Check else CinedorIcons.NotificationsNone,
                    contentDescription = stringResource(if (isReminded) R.string.reminded else R.string.notify_me),
                    tint = if (isReminded) OnPureWhite else PureWhite,
                    modifier = Modifier.size(15.dp)
                )
            }

            // Subtle bottom status scrim
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(PosterBottomVignetteBrush)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isReminded) "Reminded" else "Coming Soon",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    ),
                    color = PureWhite.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp
            ),
            color = TextPrimary.copy(alpha = 0.92f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SectionHeaderRow(
    title: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Crisp sculpted Sapphire-to-Platinum vertical accent bar (zero shadow overdraw)
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(if (!subtitle.isNullOrBlank()) 28.dp else 18.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                PureWhite,
                                CinemaRed
                            )
                        )
                    )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = SoraFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.5.sp,
                        lineHeight = 21.sp,
                        letterSpacing = (-0.35).sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.1.sp
                        ),
                        color = TextSecondary.copy(alpha = 0.84f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (actionLabel != null && onActionClick != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .tvFocusHighlight(SectionSeeAllShape, PureWhite)
                    .cinemaClickable(shape = SectionSeeAllShape, pressedScale = 0.94f, onClick = onActionClick),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(SectionSeeAllShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    ObsidianSurfaceVariant,
                                    ObsidianCard
                                )
                            )
                        )
                        .border(
                            width = 0.75.dp,
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.28f),
                                    Color.White.copy(alpha = 0.06f)
                                )
                            ),
                            shape = SectionSeeAllShape
                        )
                        .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Text(
                        text = if (actionLabel.equals("See all", ignoreCase = true)) "All" else actionLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = SoraFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.15.sp
                        ),
                        color = PureWhite.copy(alpha = 0.95f)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = PureWhite.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

/**
 * Apple TV+ inspired mid-page wide Editorial Spotlight Card.
 * Breaks vertical poster monotony with a single high-rated cinema feature.
 */
@Composable
fun EditorialSpotlightCard(
    item: MediaItem,
    inWatchlist: Boolean,
    onPlayClick: () -> Unit,
    onToggleWatchlist: () -> Unit,
    modifier: Modifier = Modifier,
    badgeLabel: String = "EDITOR'S PICK"
) {
    val cardShape = RoundedCornerShape(16.dp)
    val metaLine = remember(item.year, item.mediaType, item.genres, item.country) {
        buildList {
            if (item.year.isNotBlank()) add(item.year)
            add(item.mediaType.label)
            item.genres.take(2).forEach { g ->
                if (g.isNotBlank() && none { it.equals(g, ignoreCase = true) }) add(g)
            }
            if (size < 3 && item.country.isNotBlank()) add(item.country)
        }.joinToString(" • ")
    }

    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .aspectRatio(1.55f)
            .clip(cardShape)
            .background(ObsidianCard)
            .border(0.75.dp, GlassHairline, cardShape)
            .then(if (!isTvDevice) Modifier.clickable(onClick = onPlayClick) else Modifier)
            .testTag("editorial_spotlight_card")
    ) {
        CinedorPosterImage(
            primaryUrl = item.backdropUrl.ifBlank { item.posterUrl },
            fallbackUrl = item.posterUrl,
            title = item.title,
            targetWidthPx = if (isTvDevice) 960 else 1080,
            targetHeightPx = if (isTvDevice) 540 else 640,
            modifier = Modifier.fillMaxSize()
        )

        // Cinematic dark gradient scrim for crisp editorial legibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to ObsidianBackground.copy(alpha = 0.28f),
                        0.42f to ObsidianBackground.copy(alpha = 0.16f),
                        0.72f to ObsidianBackground.copy(alpha = 0.80f),
                        1.0f to ObsidianBackground.copy(alpha = 0.96f)
                    )
                )
        )

        // Top editorial pill + rating
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
                .clip(CircleShape)
                .background(ScrimDeep)
                .border(0.6.dp, GlassHairline, CircleShape)
                .padding(horizontal = 10.dp, vertical = 5.dp),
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
                text = badgeLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp
                ),
                color = PureWhite
            )
            if (item.rating.isNotBlank()) {
                Text(
                    text = "•",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = CinemaGold,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = item.rating,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp
                    ),
                    color = PureWhite
                )
            }
        }

        // Bottom content block: Title, meta, synopsis, Pure White Watch CTA + Watchlist button
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    lineHeight = 23.sp,
                    letterSpacing = (-0.4).sp
                ),
                color = PureWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (metaLine.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = PureWhite.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    ),
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val watchBtnShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .tvFocusHighlight(watchBtnShape, PureWhite)
                        .cinemaClickable(shape = watchBtnShape, onClick = onPlayClick)
                        .background(PureWhite, watchBtnShape),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = OnPureWhite,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = "Watch Now",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp
                            ),
                            color = OnPureWhite
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(44.dp)
                        .tvFocusHighlight(watchBtnShape, PureWhite)
                        .cinemaClickable(shape = watchBtnShape, onClick = onToggleWatchlist)
                        .background(
                            color = if (inWatchlist) Color.White.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.12f),
                            shape = watchBtnShape
                        )
                        .border(
                            width = 0.9.dp,
                            color = if (inWatchlist) Color.White.copy(alpha = 0.48f) else Color.White.copy(alpha = 0.22f),
                            shape = watchBtnShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (inWatchlist) CinedorIcons.Bookmark else CinedorIcons.BookmarkBorder,
                        contentDescription = if (inWatchlist) "Saved" else "Add to Wishlist",
                        tint = PureWhite,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ApiErrorOrKeyCard(
    message: String,
    isApiKeyMissing: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianCard,
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .border(
                0.75.dp,
                if (isApiKeyMissing) CinemaGold.copy(alpha = 0.45f) else GlassSoftRim,
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(ObsidianSurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isApiKeyMissing) CinedorIcons.Key else Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = if (isApiKeyMissing) CinemaGold else PureWhite,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = if (isApiKeyMissing) stringResource(R.string.api_key_missing_title) else "Unable to Load Content",
                style = MaterialTheme.typography.titleMedium,
                color = PureWhite
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isApiKeyMissing) stringResource(R.string.api_key_missing_body) else message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = PureWhite,
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .tvFocusHighlight(RoundedCornerShape(10.dp), PureWhite)
                    .clickable(onClick = onRetry)
                    .testTag("retry_api_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = OnPureWhite,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.retry),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = OnPureWhite
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyLibraryCard(
    icon: ImageVector = CinedorIcons.Bookmark,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianCard,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .border(0.6.dp, GlassSoftRim, RoundedCornerShape(14.dp))
            .animateContentSize()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(ObsidianSurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = PureWhite,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = PureWhite)
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
