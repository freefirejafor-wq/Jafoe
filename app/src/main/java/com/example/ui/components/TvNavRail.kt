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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * - Slim 10-foot rail with brand mark, large D-Pad targets and crisp focus ring.
 * - Red active indicator + high-contrast active pill, no Material NavigationRail boilerplate.
 */
@Composable
fun TvNavRail(
    items: List<TvRailItem>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .width(108.dp)
            .background(ObsidianBackground)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(Color.White.copy(alpha = 0.06f))
        )
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .weight(1f)
                .padding(top = 22.dp, bottom = 18.dp, start = 8.dp, end = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CineNovaBrandMark(size = 42.dp, cornerRadius = 12.dp)
            Spacer(modifier = Modifier.height(26.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                items.forEach { item ->
                    TvRailRow(item = item)
                }
            }
        }
    }
}

@Composable
private fun TvRailRow(item: TvRailItem) {
    val shape = RoundedCornerShape(14.dp)
    var focused by remember { mutableStateOf(false) }
    val bgColor = when {
        item.selected && focused -> Color.White.copy(alpha = 0.20f)
        item.selected -> Color.White.copy(alpha = 0.13f)
        focused -> Color.White.copy(alpha = 0.09f)
        else -> Color.Transparent
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(item.modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bgColor)
            .then(
                when {
                    focused -> Modifier.border(1.6.dp, PureWhite, shape)
                    item.selected -> Modifier.border(0.8.dp, Color.White.copy(alpha = 0.16f), shape)
                    else -> Modifier
                }
            )
            .clickable(onClick = item.onClick)
            .testTag(item.tag)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        if (item.selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .height(30.dp)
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
                tint = if (item.selected || focused) PureWhite else Color(0xFF9A9A9F),
                modifier = Modifier.size(25.dp)
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (item.selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    letterSpacing = 0.1.sp
                ),
                color = if (item.selected || focused) PureWhite else Color(0xFF9A9A9F),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
