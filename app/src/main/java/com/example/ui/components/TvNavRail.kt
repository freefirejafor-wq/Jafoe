package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PureWhite

data class TvRailItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val selected: Boolean,
    val tag: String,
    val onClick: () -> Unit,
    val modifier: Modifier = Modifier
)

/**
 * Dedicated Android TV navigation rail:
 * - Clean Cinedor-style slim left sidebar holding all categories (Home, Search, Movies, Series, etc.)
 *   so TV Home stays uncluttered with zero stacked top bar.
 * - Scrollable for compact 720p TV screens with crisp D-Pad focus rings and instant Right jump to content.
 */
@Composable
fun TvNavRail(
    items: List<TvRailItem>,
    rightFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val compact = items.size > 6
    Row(
        modifier = modifier
            .fillMaxHeight()
            .width(if (compact) 86.dp else 84.dp)
            .background(Color(0xFF070B16))
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .weight(1f)
                .padding(top = if (compact) 14.dp else 18.dp, bottom = 12.dp, start = 7.dp, end = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CineNovaBrandMark(size = if (compact) 34.dp else 38.dp, cornerRadius = 10.dp)
            Spacer(modifier = Modifier.height(if (compact) 14.dp else 22.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                items.forEach { item ->
                    TvRailRow(
                        item = item,
                        compact = compact,
                        rightFocusRequester = rightFocusRequester
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(Color.White.copy(alpha = 0.08f))
        )
    }
}

@Composable
private fun TvRailRow(
    item: TvRailItem,
    compact: Boolean = false,
    rightFocusRequester: FocusRequester? = null
) {
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        item.selected && focused -> Color(0xFF24355E)
        item.selected -> Color(0xFF16213C)
        focused -> Color.White.copy(alpha = 0.11f)
        else -> Color.Transparent
    }
    val borderColor = when {
        focused -> Color(0xFF00E5FF)
        item.selected -> Color.White.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val borderWidth = if (focused) 2.0.dp else 0.75.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(item.modifier)
            .then(
                if (rightFocusRequester != null) {
                    Modifier.focusProperties {
                        right = rightFocusRequester
                    }
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bgColor)
            .border(borderWidth, borderColor, shape)
            .clickable(onClick = item.onClick)
            .testTag(item.tag)
            .padding(vertical = if (compact) 7.dp else 10.dp),
        contentAlignment = Alignment.Center
    ) {
        if (item.selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .height(if (compact) 20.dp else 24.dp)
                    .clip(CircleShape)
                    .background(CinemaRed)
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
                contentDescription = item.label,
                tint = if (item.selected || focused) PureWhite else Color(0xFF8C97B2),
                modifier = Modifier.size(if (compact) 19.dp else 22.dp)
            )
            Spacer(modifier = Modifier.height(if (compact) 2.dp else 4.dp))
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (item.selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (compact) 9.8.sp else 10.5.sp,
                    lineHeight = 11.5.sp,
                    letterSpacing = 0.1.sp
                ),
                color = if (item.selected || focused) PureWhite else Color(0xFF8C97B2),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Sleek horizontal Android TV top navigation bar inspired by modern 10-foot cinema apps,
 * styled natively with CineNova's dark obsidian palette and cyan D-Pad focus rings:
 * [CineNova Brand]  [Search Icon]  [Home | Movies | Series | Anime | Dramas | 4K | 18+ | Upcoming]  [Server | Vault | Me]
 */
@Composable
fun TvTopNavBar(
    categoryItems: List<TvRailItem>,
    searchSelected: Boolean,
    searchTag: String,
    searchIcon: ImageVector,
    onSearchClick: () -> Unit,
    sourceLabel: String,
    onCycleSource: () -> Unit,
    downloadsSelected: Boolean,
    downloadsIcon: ImageVector,
    downloadsTag: String,
    onDownloadsClick: () -> Unit,
    meSelected: Boolean,
    meIcon: ImageVector,
    meTag: String,
    onMeClick: () -> Unit,
    downFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val barBg = Color(0xEE080D1A)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Left: CineNova Brand Mark + Wordmark
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.padding(end = 2.dp)
            ) {
                CineNovaBrandMark(size = 26.dp, cornerRadius = 8.dp)
                Text(
                    text = "CineNova",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        letterSpacing = (-0.3).sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Single Search Icon button (right before Home pill, matching video layout)
            TvTopBarIconButton(
                icon = searchIcon,
                contentDescription = "Search",
                selected = searchSelected,
                tag = searchTag,
                onClick = onSearchClick,
                downFocusRequester = downFocusRequester
            )

            // Scrollable / spacious category pills (active = crisp white pill with dark bold text)
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(
                    count = categoryItems.size,
                    key = { idx -> "tv_top_tab_${categoryItems[idx].tag}" }
                ) { idx ->
                    val item = categoryItems[idx]
                    TvTopBarTabPill(
                        label = item.label,
                        selected = item.selected,
                        tag = item.tag,
                        onClick = item.onClick,
                        downFocusRequester = downFocusRequester,
                        modifier = item.modifier
                    )
                }
            }

            // Right utility controls: Server switcher pill + Vault/Downloads + Me/Settings
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TvTopBarServerPill(
                    label = sourceLabel,
                    onClick = onCycleSource,
                    downFocusRequester = downFocusRequester
                )
                TvTopBarIconButton(
                    icon = downloadsIcon,
                    contentDescription = "Vault",
                    selected = downloadsSelected,
                    tag = downloadsTag,
                    onClick = onDownloadsClick,
                    downFocusRequester = downFocusRequester
                )
                TvTopBarIconButton(
                    icon = meIcon,
                    contentDescription = "Settings",
                    selected = meSelected,
                    tag = meTag,
                    onClick = onMeClick,
                    downFocusRequester = downFocusRequester
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.06f))
        )
    }
}

@Composable
private fun TvTopBarTabPill(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    downFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        selected -> PureWhite
        focused -> Color.White.copy(alpha = 0.16f)
        else -> Color.Transparent
    }
    val textColor = when {
        selected -> Color(0xFF070B16)
        focused -> PureWhite
        else -> PureWhite.copy(alpha = 0.78f)
    }
    val borderColor = when {
        focused -> Color(0xFF00E5FF)
        selected -> PureWhite
        else -> Color.Transparent
    }
    val borderWidth = if (focused) 2.2.dp else 0.dp

    Box(
        modifier = modifier
            .then(
                if (downFocusRequester != null) {
                    Modifier.focusProperties { down = downFocusRequester }
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .then(
                if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, CircleShape) else Modifier
            )
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                fontSize = 12.5.sp,
                letterSpacing = 0.1.sp
            ),
            color = textColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun TvTopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    downFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        selected -> PureWhite
        focused -> Color.White.copy(alpha = 0.20f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val iconTint = if (selected) Color(0xFF070B16) else PureWhite
    val borderColor = when {
        focused -> Color(0xFF00E5FF)
        selected -> PureWhite
        else -> Color.White.copy(alpha = 0.10f)
    }
    Box(
        modifier = modifier
            .size(38.dp)
            .then(
                if (downFocusRequester != null) {
                    Modifier.focusProperties { down = downFocusRequester }
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(if (focused) 2.2.dp else 0.75.dp, borderColor, CircleShape)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun TvTopBarServerPill(
    label: String,
    onClick: () -> Unit,
    downFocusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val bg = if (focused) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f)
    val border = if (focused) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.14f)
    Box(
        modifier = Modifier
            .height(34.dp)
            .then(
                if (downFocusRequester != null) {
                    Modifier.focusProperties { down = downFocusRequester }
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(if (focused) 2.dp else 0.75.dp, border, CircleShape)
            .clickable(onClick = onClick)
            .testTag("tv_source_switcher")
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp
            ),
            color = PureWhite,
            maxLines = 1,
            softWrap = false
        )
    }
}

