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
