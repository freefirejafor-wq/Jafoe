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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.SportsMatch
import com.example.ui.components.EmptyLibraryCard
import com.example.ui.components.ProvideCinemaShimmer
import com.example.ui.components.ShimmerPosterRow
import com.example.ui.components.tvFocusableCard
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSoftRim
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.SportsUiState
import com.example.ui.viewmodel.UiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val SPORT_CATEGORIES_ORDER = listOf(
    "All",
    "Football",
    "Cricket",
    "Boxing",
    "Motorsport",
    "Basketball",
    "Hockey",
    "WWE",
    "Sports TV"
)

private val jaforDateParser = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US)
}

private val localTimeFormatter = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("HH:mm", Locale.getDefault())
}

private val localDayMonthFormatter = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("dd MMM • HH:mm", Locale.getDefault())
}

private fun parseMatchStartDate(rawTime: String): Date? {
    val clean = rawTime.trim()
    if (clean.isBlank()) return null
    val millis = clean.toLongOrNull()
    if (millis != null && millis > 1_000_000_000L) {
        return Date(if (millis < 10_000_000_000L) millis * 1000L else millis)
    }
    return runCatching { jaforDateParser.get()?.parse(clean) }.getOrNull()
}

private fun isDateToday(date: Date?): Boolean {
    if (date == null) return false
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { time = date }
    return now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
}

private fun formatMatchClockLabel(match: SportsMatch): String {
    val date = parseMatchStartDate(match.startTime) ?: return match.startTime.take(12).ifBlank {
        if (match.isLive) "Live Now" else match.statusText
    }
    val diffMs = date.time - System.currentTimeMillis()
    if (diffMs in 1L..(24L * 60L * 60L * 1000L)) {
        val totalSec = diffMs / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }
    return if (isDateToday(date)) {
        localTimeFormatter.get()?.format(date).orEmpty()
    } else {
        localDayMonthFormatter.get()?.format(date).orEmpty()
    }
}

private fun matchBelongsToCategory(match: SportsMatch, category: String): Boolean {
    if (category == "All") return true
    if (category == "Boxing") {
        return match.league.contains("boxing", ignoreCase = true) ||
            match.league.contains("mixed martial", ignoreCase = true) ||
            match.league.contains("ufc", ignoreCase = true) ||
            match.league.contains("mma", ignoreCase = true)
    }
    return match.league.contains(category, ignoreCase = true)
}

private fun iconForSportCategory(category: String): ImageVector = when {
    category.equals("All", ignoreCase = true) -> CinedorIcons.Public
    category.contains("football", ignoreCase = true) || category.contains("soccer", ignoreCase = true) -> CinedorIcons.SportsSoccer
    category.contains("cricket", ignoreCase = true) -> CinedorIcons.SportsCricket
    category.contains("boxing", ignoreCase = true) ||
        category.contains("wwe", ignoreCase = true) ||
        category.contains("mma", ignoreCase = true) -> CinedorIcons.SportsMma
    category.contains("motorsport", ignoreCase = true) -> CinedorIcons.SportsMotorsports
    category.contains("basketball", ignoreCase = true) -> CinedorIcons.SportsBasketball
    category.contains("hockey", ignoreCase = true) -> CinedorIcons.SportsHockey
    category.contains("sports tv", ignoreCase = true) -> CinedorIcons.LiveTv
    else -> CinedorIcons.SportsSoccer
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SportsScreen(
    state: SportsUiState,
    onEnsureLoaded: () -> Unit,
    onSelectSport: (String) -> Unit,
    onSelectStatusFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenMatch: (SportsMatch) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        onEnsureLoaded()
    }

    var isRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(state.matchesState) {
        if (isRefreshing && state.matchesState !is UiState.Loading) {
            isRefreshing = false
        }
    }

    val allMatches = (state.matchesState as? UiState.Success)?.data.orEmpty()

    val categoryCounts = remember(allMatches) {
        SPORT_CATEGORIES_ORDER.mapNotNull { cat ->
            val count = if (cat == "All") allMatches.size else allMatches.count { matchBelongsToCategory(it, cat) }
            if (cat == "All" || count > 0) cat to count else null
        }
    }

    val categoryFiltered = remember(allMatches, state.selectedSport) {
        allMatches.filter { matchBelongsToCategory(it, state.selectedSport) }
    }

    val liveCount = remember(categoryFiltered) { categoryFiltered.count { it.isLive } }
    val todayCount = remember(categoryFiltered) {
        categoryFiltered.count { it.isLive || isDateToday(parseMatchStartDate(it.startTime)) }
    }

    val displayedMatches = remember(categoryFiltered, state.selectedStatusFilter) {
        when (state.selectedStatusFilter) {
            "Live" -> categoryFiltered.filter { it.isLive }
            "Today" -> categoryFiltered.filter { it.isLive || isDateToday(parseMatchStartDate(it.startTime)) }
            else -> categoryFiltered
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .statusBarsPadding()
    ) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                onRefresh()
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 92.dp)
            ) {
                item(key = "sports_top_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(CinemaRed)
                            )
                            Text(
                                text = "Live Sports",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 21.sp
                                ),
                                color = TextPrimary
                            )
                        }
                        IconButton(
                            onClick = {
                                isRefreshing = true
                                onRefresh()
                            },
                            modifier = Modifier.testTag("sports_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh Sports",
                                tint = PureWhite
                            )
                        }
                    }
                }

                // Screenshot Row 1: Circular Sport Icon Selector with Red Count Badges
                item(key = "sports_icon_categories") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(categoryCounts, key = { it.first }) { (cat, count) ->
                            val selected = state.selectedSport == cat
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(58.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectSport(cat) }
                                    .padding(vertical = 2.dp)
                                    .testTag("sport_cat_$cat")
                            ) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                            .background(if (selected) ObsidianSurfaceVariant else ObsidianCard)
                                            .border(
                                                width = if (selected) 1.8.dp else 0.8.dp,
                                                color = if (selected) PureWhite else GlassSoftRim,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = iconForSportCategory(cat),
                                            contentDescription = cat,
                                            tint = PureWhite,
                                            modifier = Modifier.size(23.dp)
                                        )
                                    }
                                    if (count > 0) {
                                        Box(
                                            modifier = Modifier
                                                .offset(x = 2.dp, y = (-2).dp)
                                                .clip(CircleShape)
                                                .background(CinemaRed)
                                                .border(1.dp, ObsidianBackground, CircleShape)
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = count.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    lineHeight = 10.sp
                                                ),
                                                color = PureWhite
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = cat,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 11.sp
                                    ),
                                    color = if (selected) PureWhite else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // Screenshot Row 2: All (N) | Live (N) | Today's (N) Status Pills
                item(key = "sports_status_pills") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        item {
                            SportsStatusFilterChip(
                                icon = Icons.Rounded.Check,
                                iconTint = PureWhite,
                                label = "All (${categoryFiltered.size})",
                                selected = state.selectedStatusFilter == "All",
                                onClick = { onSelectStatusFilter("All") }
                            )
                        }
                        item {
                            SportsStatusFilterChip(
                                icon = CinedorIcons.Sensors,
                                iconTint = CinemaRed,
                                label = "Live ($liveCount)",
                                selected = state.selectedStatusFilter == "Live",
                                onClick = { onSelectStatusFilter("Live") }
                            )
                        }
                        item {
                            SportsStatusFilterChip(
                                icon = CinedorIcons.Schedule,
                                iconTint = TextSecondary,
                                label = "Today's ($todayCount)",
                                selected = state.selectedStatusFilter == "Today",
                                onClick = { onSelectStatusFilter("Today") }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                when (state.matchesState) {
                    is UiState.Loading -> {
                        item(key = "sports_loading") {
                            ProvideCinemaShimmer {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ShimmerPosterRow()
                                }
                            }
                        }
                    }

                    is UiState.Error -> {
                        item(key = "sports_error") {
                            EmptyLibraryCard(
                                icon = CinedorIcons.LiveTv,
                                title = "Sports feed unavailable",
                                subtitle = state.matchesState.message
                            )
                        }
                    }

                    is UiState.Success -> {
                        if (displayedMatches.isEmpty()) {
                            item(key = "sports_empty") {
                                EmptyLibraryCard(
                                    icon = CinedorIcons.LiveTv,
                                    title = "No matches in ${state.selectedSport}",
                                    subtitle = "Tap All or pull down to refresh live events."
                                )
                            }
                        } else {
                            items(displayedMatches, key = { it.id }) { match ->
                                ScreenshotStyleMatchCard(
                                    match = match,
                                    onClick = { onOpenMatch(match) }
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
private fun SportsStatusFilterChip(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (selected) ObsidianSurfaceVariant else ObsidianCard,
        modifier = Modifier
            .border(
                width = if (selected) 1.3.dp else 0.75.dp,
                color = if (selected) PureWhite else GlassHairline,
                shape = CircleShape
            )
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected && iconTint == TextSecondary) PureWhite else iconTint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.sp
                ),
                color = PureWhite,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ScreenshotStyleMatchCard(
    match: SportsMatch,
    onClick: () -> Unit
) {
    val cardShape = RoundedCornerShape(14.dp)
    val clockLabel = remember(match.id, match.startTime, match.isLive, match.statusText) {
        formatMatchClockLabel(match)
    }
    val leagueFormatted = remember(match.league) {
        match.league.replace(" • ", " || ")
    }

    Surface(
        shape = cardShape,
        color = ObsidianCard,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .tvFocusableCard(cardShape)
            .clip(cardShape)
            .border(
                width = 0.75.dp,
                color = if (match.isLive) CinemaRed.copy(alpha = 0.42f) else GlassSoftRim,
                shape = cardShape
            )
            .clickable(onClick = onClick)
            .testTag("sports_card_${match.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Centered League Header Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 8.dp)
            ) {
                Icon(
                    imageVector = iconForSportCategory(match.league),
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = leagueFormatted,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Symmetric Team A | Live Status & Clock | Team B Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SportsLogoColumn(
                    name = match.homeTeam,
                    logoUrl = match.homeLogo,
                    modifier = Modifier.weight(1f)
                )

                Column(
                    modifier = Modifier.width(94.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (match.isLive) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(CinemaRed)
                        )
                        Text(
                            text = if (match.streamUrl.isNotBlank() || match.streamOptions.isNotEmpty()) "Live" else "Live Feed",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            color = CinemaRed
                        )
                    } else {
                        Text(
                            text = "VS",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = TextSecondary
                        )
                    }
                    if (clockLabel.isNotBlank()) {
                        Text(
                            text = clockLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.sp
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                SportsLogoColumn(
                    name = match.awayTeam,
                    logoUrl = match.awayLogo,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SportsLogoColumn(
    name: String,
    logoUrl: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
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
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = PureWhite
                )
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 12.5.sp
            ),
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
