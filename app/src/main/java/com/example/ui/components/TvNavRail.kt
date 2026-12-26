package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * Dedicated Android TV vertical glass navigation sidebar (matching the requested screenshot):
 * Holds ONLY the 4 main destinations: Home, Explore, Vault, Me.
 */
@Composable
fun TvNavRail(
    items: List<TvRailItem>,
    rightFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val railShape = RoundedCornerShape(20.dp)
    val railBg = Brush.verticalGradient(
        colors = listOf(Color(0xFF131B2E), Color(0xFF0C1222), Color(0xFF090E1A))
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(78.dp)
                .clip(railShape)
                .background(railBg, railShape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), railShape)
                .padding(top = 16.dp, bottom = 14.dp, start = 6.dp, end = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CineNovaBrandMark(size = 34.dp, cornerRadius = 10.dp)
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Top),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                items.forEach { item ->
                    TvRailRow(
                        item = item,
                        rightFocusRequester = rightFocusRequester
                    )
                }
            }
        }
    }
}

@Composable
private fun TvRailRow(
    item: TvRailItem,
    rightFocusRequester: FocusRequester? = null
) {
    val shape = RoundedCornerShape(16.dp)
    var focused by remember { mutableStateOf(false) }
    val activeBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF283552), Color(0xFF1A243C))
    )
    val bgModifier = when {
        item.selected -> Modifier.background(activeBrush, shape)
        focused -> Modifier.background(Color.White.copy(alpha = 0.12f), shape)
        else -> Modifier
    }
    val borderColor = when {
        focused -> Color(0xFF00E5FF)
        item.selected -> Color.White.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    val borderWidth = if (focused) 2.2.dp else if (item.selected) 0.9.dp else 0.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(item.modifier)
            .safeDirectionalFocus(right = rightFocusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(shape)
            .then(bgModifier)
            .then(
                if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, shape) else Modifier
            )
            .clickable(onClick = item.onClick)
            .testTag(item.tag)
            .padding(vertical = 11.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        if (item.selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 1.dp)
                    .width(3.dp)
                    .height(22.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFFB3D1FF), Color(0xFFFFFFFF), Color(0xFF8AB4FF))
                        )
                    )
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (item.selected) item.selectedIcon else item.unselectedIcon,
                contentDescription = item.label,
                tint = if (item.selected || focused) PureWhite else Color(0xFF9AA5BE),
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (item.selected || focused) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 0.1.sp
                ),
                color = if (item.selected || focused) PureWhite else Color(0xFF9AA5BE),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

data class TvCategoryPillSpec(
    val tabKey: String,
    val label: String,
    val selected: Boolean,
    val showDot: Boolean = false,
    val tag: String,
    val onClick: () -> Unit,
    val modifier: Modifier = Modifier
)

/**
 * Clean Android TV top category pill strip matching the user's screenshots:
 * [Trending] [Movies] [Series] [Anime] [Dramas] [Natok] [Music] [• 18+] [Upcoming]   [Server]
 * No Home button and no 4K button in this bar.
 */
@Composable
fun TvCategoryTopBar(
    pills: List<TvCategoryPillSpec>,
    sourceLabel: String,
    onCycleSource: () -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    leftFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF070B16))
            .padding(start = 12.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onOpenSearch != null) {
            TvTopBarSearchPill(
                onClick = onOpenSearch,
                leftFocusRequester = leftFocusRequester,
                downFocusRequester = downFocusRequester
            )
        }

        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(
                count = pills.size,
                key = { idx -> "tv_cat_pill_${pills[idx].tag}" }
            ) { idx ->
                val spec = pills[idx]
                TvCategoryPill(
                    spec = spec,
                    leftFocusRequester = if (idx == 0 && onOpenSearch == null) leftFocusRequester else null,
                    downFocusRequester = downFocusRequester
                )
            }
        }

        TvTopBarServerPill(
            label = sourceLabel,
            onClick = onCycleSource,
            downFocusRequester = downFocusRequester
        )
    }
}

@Composable
private fun TvTopBarSearchPill(
    onClick: () -> Unit,
    leftFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = CircleShape
    val bgColor = if (focused) Color(0xFF283A60) else Color(0xFF141E34)
    val borderColor = if (focused) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.22f)
    val borderWidth = if (focused) 2.2.dp else 1.dp

    Row(
        modifier = Modifier
            .safeDirectionalFocus(left = leftFocusRequester, down = downFocusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(shape)
            .background(bgColor, shape)
            .border(borderWidth, borderColor, shape)
            .clickable(onClick = onClick)
            .testTag("tv_top_search_pill")
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = "Search",
            tint = if (focused) Color(0xFF00E5FF) else PureWhite,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = "Search",
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp
            ),
            color = PureWhite,
            maxLines = 1
        )
    }
}

@Composable
private fun TvCategoryPill(
    spec: TvCategoryPillSpec,
    leftFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        spec.selected -> PureWhite
        focused -> Color(0xFF243454)
        else -> Color(0xFF162035)
    }
    val textColor = when {
        spec.selected -> Color(0xFF0A1020)
        else -> PureWhite
    }
    val borderColor = when {
        focused -> Color(0xFF00E5FF)
        spec.selected -> PureWhite
        else -> Color.White.copy(alpha = 0.16f)
    }
    val borderWidth = if (focused) 2.2.dp else 1.dp

    Row(
        modifier = spec.modifier
            .height(36.dp)
            .safeDirectionalFocus(
                left = leftFocusRequester,
                down = downFocusRequester
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(borderWidth, borderColor, CircleShape)
            .clickable(onClick = spec.onClick)
            .testTag(spec.tag)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (spec.showDot) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (spec.selected) Color(0xFF2563EB) else Color(0xFF3B82F6))
            )
        }
        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (spec.selected || focused) FontWeight.Bold else FontWeight.SemiBold,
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
private fun TvTopBarServerPill(
    label: String,
    onClick: () -> Unit,
    downFocusRequester: FocusRequester? = null
) {
    var focused by remember { mutableStateOf(false) }
    val bg = if (focused) Color(0xFF243454) else Color(0xFF162035)
    val border = if (focused) Color(0xFF00E5FF) else Color.White.copy(alpha = 0.20f)
    Box(
        modifier = Modifier
            .height(34.dp)
            .safeDirectionalFocus(down = downFocusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(if (focused) 2.2.dp else 1.dp, border, CircleShape)
            .clickable(onClick = onClick)
            .testTag("tv_source_switcher")
            .padding(horizontal = 13.dp),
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
