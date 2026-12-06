package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.data.local.WatchHistoryItem
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.example.data.model.SportsMatch
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSoftRim
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnPureWhite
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
        upper.contains("BENGALI") || upper.contains("BANGLA") || upper == "BN" -> "BN"
        upper.contains("HINDI") || upper == "HI" -> "HI"
        upper.contains("ENGLISH") || upper == "EN" -> "EN"
        upper.contains("KOREAN") || upper == "KO" -> "KO"
        upper.contains("JAPANESE") || upper == "JA" -> "JP"
        upper.contains("CHINESE") || upper.contains("MANDARIN") -> "ZH"
        upper.contains("TAMIL") -> "TA"
        upper.contains("TELUGU") -> "TE"
        upper.contains("DUB") -> "DUB"
        upper.contains("SUB") -> "SUB"
        upper.contains("4K") || upper.contains("UHD") -> "4K"
        upper.contains("1080") -> "FHD"
        upper.contains("720") -> "HD"
        else -> cleaned.take(6)
    }
}

@Composable
fun CinedorPosterImage(
    primaryUrl: String,
    fallbackUrl: String = "",
    title: String = "",
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetWidthPx: Int = 520,
    targetHeightPx: Int = 780,
    showTitleOnError: Boolean = true
) {
    val context = LocalContext.current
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
            val request = remember(activeUrl, targetWidthPx, targetHeightPx) {
                ImageRequest.Builder(context)
                    .data(activeUrl)
                    .memoryCacheKey(activeUrl)
                    .diskCacheKey(activeUrl)
                    .size(targetWidthPx, targetHeightPx)
                    .precision(Precision.AUTOMATIC)
                    .allowRgb565(false)
                    .allowHardware(true)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .crossfade(120)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = contentScale,
                onState = { state ->
                    imageState = state
                    if (state is AsyncImagePainter.State.Error && candidateIndex + 1 < candidates.size) {
                        candidateIndex += 1
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (activeUrl == null || imageState is AsyncImagePainter.State.Loading) {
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

@Composable
fun PosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rankNumber: Int? = null,
    cardWidth: Dp? = 122.dp
) {
    val posterShape = RoundedCornerShape(10.dp)
    val badgeText = remember(item.languageBadge, item.qualityBadge) {
        formatShortPosterBadge(item.languageBadge.ifBlank { item.qualityBadge })
    }
    val sizeMod = if (cardWidth != null) modifier.width(cardWidth) else modifier

    Column(
        modifier = sizeMod
            .clip(posterShape)
            .clickable(onClick = onClick)
            .testTag("poster_card_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.67f)
                .clip(posterShape)
                .background(ObsidianCard)
                .border(0.5.dp, GlassSoftRim, posterShape)
        ) {
            CinedorPosterImage(
                primaryUrl = item.posterUrl,
                fallbackUrl = item.backdropUrl,
                title = item.title,
                modifier = Modifier.fillMaxSize()
            )

            // Bottom subtle vignette when rank badge is present
            if (rankNumber != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ObsidianBackground.copy(alpha = 0.88f))
                            )
                        )
                )
            }

            // Single crisp top-right badge (DUB / 4K / language)
            if (badgeText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(ScrimDeep)
                        .border(0.5.dp, GlassHairline, RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            letterSpacing = 0.3.sp
                        ),
                        color = PureWhite,
                        maxLines = 1
                    )
                }
            }

            // Unclipped Rank Pill bottom-start
            if (rankNumber != null) {
                val rankColor = when (rankNumber) {
                    1 -> RankGold
                    2 -> RankSilver
                    3 -> RankBronze
                    else -> TextPrimary
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (rankNumber <= 3) rankColor else ScrimDeep
                        )
                        .border(
                            width = 0.5.dp,
                            color = if (rankNumber <= 3) Color.White.copy(alpha = 0.3f) else GlassHairline,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 6.5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "#$rankNumber",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.5.sp
                        ),
                        color = if (rankNumber <= 3) OnPureWhite else PureWhite
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 16.5.sp
            ),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        val meta = remember(item.rating, item.year, item.mediaType) {
            buildList {
                if (item.rating.isNotBlank()) add("★ ${item.rating}")
                if (item.year.isNotBlank()) add(item.year)
                if (isEmpty()) add(item.mediaType.label)
            }.joinToString(" • ")
        }
        if (meta.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ContinueWatchingCard(
    history: WatchHistoryItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val remainingMin = remember(history.durationMs, history.positionMs) {
        val rem = (history.durationMs - history.positionMs).coerceAtLeast(0L) / 60_000L
        if (rem > 0L) "${rem}m left" else "Resume"
    }
    val epBadge = remember(history.mediaType, history.season, history.episode) {
        if (history.mediaType.equals(MediaCategoryType.MOVIE.wireValue, ignoreCase = true)) {
            "Movie"
        } else {
            "S${history.season} E${history.episode}"
        }
    }

    val cardShape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .width(204.dp)
            .clip(cardShape)
            .clickable(onClick = onClick)
            .testTag("continue_watching_${history.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(cardShape)
                .background(ObsidianCard)
                .border(0.5.dp, GlassSoftRim, cardShape)
        ) {
            CinedorPosterImage(
                primaryUrl = history.posterUrl,
                title = history.title,
                targetWidthPx = 360,
                targetHeightPx = 202,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, ObsidianBackground.copy(alpha = 0.84f))
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(PureWhite.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Resume",
                    tint = OnPureWhite,
                    modifier = Modifier.size(22.dp)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(ScrimDeep)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = epBadge,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.5.sp
                    ),
                    color = PureWhite
                )
            }
            Text(
                text = remainingMin,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = PureWhite.copy(alpha = 0.90f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            )
            // Signature Netflix Cinema Red progress bar
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.24f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(history.progressFraction.coerceIn(0.04f, 1f))
                        .height(3.dp)
                        .background(CinemaRed)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = history.title,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.5.sp
            ),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
                AsyncImage(
                    model = logoUrl,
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
    val chipShape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(width = 148.dp, height = 72.dp)
            .clip(chipShape)
            .background(ObsidianCard)
            .border(0.6.dp, GlassSoftRim, chipShape)
            .clickable(onClick = onClick)
    ) {
        if (!previewImageUrl.isNullOrBlank()) {
            CinedorPosterImage(
                primaryUrl = previewImageUrl,
                title = label,
                targetWidthPx = 220,
                targetHeightPx = 120,
                showTitleOnError = false,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(width = 72.dp, height = 72.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to ObsidianCard,
                            0.52f to ObsidianCard.copy(alpha = 0.88f),
                            1.0f to Color.Transparent
                        )
                    )
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp
            ),
            color = PureWhite,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 13.dp, end = 54.dp)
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
    cardWidth: Dp? = 126.dp
) {
    val sizeMod = if (cardWidth != null) modifier.width(cardWidth) else modifier
    val dateLabel = remember(item.releaseDate, item.year) {
        item.releaseDate.ifBlank { item.year.ifBlank { "Coming Soon" } }
    }
    val posterShape = RoundedCornerShape(10.dp)

    Column(
        modifier = sizeMod
            .clip(posterShape)
            .clickable(onClick = onClick)
            .testTag("upcoming_card_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.67f)
                .clip(posterShape)
                .background(ObsidianCard)
                .border(0.5.dp, GlassSoftRim, posterShape)
        ) {
            CinedorPosterImage(
                primaryUrl = item.posterUrl,
                fallbackUrl = item.backdropUrl,
                title = item.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, ObsidianBackground.copy(alpha = 0.92f)))
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(5.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isReminded) PureWhite else ObsidianCard)
                .border(
                    width = 0.6.dp,
                    color = if (isReminded) PureWhite else GlassSoftRim,
                    shape = RoundedCornerShape(8.dp)
                )
                .clickable(onClick = onToggleReminder)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isReminded) Icons.Rounded.Check else CinedorIcons.NotificationsNone,
                contentDescription = null,
                tint = if (isReminded) OnPureWhite else TextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(if (isReminded) R.string.reminded else R.string.notify_me),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = if (isReminded) OnPureWhite else TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SectionHeaderRow(
    title: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = (-0.3).sp
            ),
            color = PureWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onActionClick != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onActionClick)
                    .padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = TextSecondary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(17.dp)
                )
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
