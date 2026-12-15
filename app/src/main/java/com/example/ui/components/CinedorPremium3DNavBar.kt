package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassNavSurface
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextMuted

enum class CinedorNavDestination(val labelRes: Int, val tag: String) {
    HOME(R.string.nav_home, "nav_home"),
    SPORTS(R.string.nav_sports, "nav_sports"),
    EXPLORE(R.string.nav_explore, "nav_explore"),
    REELS(R.string.nav_reels, "nav_reels"),
    DOWNLOADS(R.string.nav_downloads, "nav_downloads"),
    ME(R.string.nav_me, "nav_me")
}

/**
 * Ultra-Clean Docked Bottom Navigation Bar (Netflix / Apple TV+ Style):
 * - Slim full-width translucent OLED dock with crisp 0.6dp top hairline
 * - Zero floating box, zero neon glows, zero oversized center buttons
 * - Crisp Pure White active icon & label with razor-thin Cinema Red top micro-indicator
 */
@Composable
fun CinedorPremium3DNavBar(
    currentDestination: CinedorNavDestination,
    shortsThumbUrl: String?,
    activeDownloadCount: Int = 0,
    onSelectDestination: (CinedorNavDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedThumb = shortsThumbUrl

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(GlassNavSurface)
    ) {
        HorizontalDivider(
            thickness = 0.6.dp,
            color = Color.White.copy(alpha = 0.09f)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(60.dp)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            DockedNavItem(
                destination = CinedorNavDestination.HOME,
                selectedIcon = Icons.Rounded.Home,
                unselectedIcon = Icons.Outlined.Home,
                selected = currentDestination == CinedorNavDestination.HOME,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.HOME) },
                modifier = Modifier.weight(1f)
            )

            DockedNavItem(
                destination = CinedorNavDestination.SPORTS,
                selectedIcon = CinedorIcons.SportsSoccer,
                unselectedIcon = CinedorIcons.SportsSoccer,
                selected = currentDestination == CinedorNavDestination.SPORTS,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.SPORTS) },
                modifier = Modifier.weight(1f)
            )

            DockedNavItem(
                destination = CinedorNavDestination.EXPLORE,
                selectedIcon = CinedorIcons.Explore,
                unselectedIcon = CinedorIcons.ExploreOutlined,
                selected = currentDestination == CinedorNavDestination.EXPLORE,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.EXPLORE) },
                modifier = Modifier.weight(1f)
            )

            DockedNavItem(
                destination = CinedorNavDestination.REELS,
                selectedIcon = CinedorIcons.PlayCircle,
                unselectedIcon = CinedorIcons.PlayCircleOutlined,
                selected = currentDestination == CinedorNavDestination.REELS,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.REELS) },
                modifier = Modifier.weight(1f)
            )

            DockedNavItem(
                destination = CinedorNavDestination.DOWNLOADS,
                selectedIcon = CinedorIcons.DownloadForOffline,
                unselectedIcon = CinedorIcons.DownloadForOfflineOutlined,
                selected = currentDestination == CinedorNavDestination.DOWNLOADS,
                badgeCount = activeDownloadCount,
                onClick = { onSelectDestination(CinedorNavDestination.DOWNLOADS) },
                modifier = Modifier.weight(1f)
            )

            DockedNavItem(
                destination = CinedorNavDestination.ME,
                selectedIcon = Icons.Rounded.Person,
                unselectedIcon = Icons.Outlined.Person,
                selected = currentDestination == CinedorNavDestination.ME,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.ME) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DockedNavItem(
    destination: CinedorNavDestination,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(destination.labelRes)
    val indicatorWidth by animateDpAsState(
        targetValue = if (selected) 20.dp else 0.dp,
        animationSpec = tween(200),
        label = "nav_bar_${destination.name}"
    )
    val tintColor by animateColorAsState(
        targetValue = if (selected) PureWhite else TextMuted,
        animationSpec = tween(180),
        label = "nav_tint_${destination.name}"
    )

    Column(
        modifier = modifier
            .height(60.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 34.dp, color = PureWhite.copy(alpha = 0.2f)),
                onClick = onClick
            )
            .testTag(destination.tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        // Subtle 2dp Cinema Red top hairline indicator
        Box(
            modifier = Modifier
                .width(indicatorWidth)
                .height(2.dp)
                .clip(CircleShape)
                .background(CinemaRed)
        )

        Spacer(modifier = Modifier.height(8.dp))

        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (selected) selectedIcon else unselectedIcon,
                contentDescription = label,
                tint = tintColor,
                modifier = Modifier.size(20.dp)
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 7.dp, y = (-4).dp)
                        .clip(CircleShape)
                        .background(CinemaRed)
                        .border(1.dp, ObsidianBackground, CircleShape)
                        .padding(horizontal = 4.dp, vertical = 0.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (badgeCount > 9) "9+" else badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 9.5.sp
                        ),
                        color = PureWhite
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 9.5.sp,
                letterSpacing = 0.sp
            ),
            color = tintColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
