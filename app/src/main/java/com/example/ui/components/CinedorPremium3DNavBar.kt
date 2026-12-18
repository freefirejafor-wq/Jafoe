package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PureWhite

enum class CinedorNavDestination(val labelRes: Int, val tag: String) {
    HOME(R.string.nav_home, "nav_home"),
    EXPLORE(R.string.nav_explore, "nav_explore"),
    REELS(R.string.nav_reels, "nav_reels"),
    DOWNLOADS(R.string.nav_downloads, "nav_downloads"),
    ME(R.string.nav_me, "nav_me")
}

private val FloatingDockShape = RoundedCornerShape(30.dp)
private val ActiveTabCapsuleShape = RoundedCornerShape(22.dp)
private val DockGlassFillBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xF2151515),
        Color(0xFA060606)
    )
)
private val DockSpecularRimBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.24f),
        Color.White.copy(alpha = 0.06f)
    )
)
private val ActiveCapsuleFillBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.19f),
        Color.White.copy(alpha = 0.08f)
    )
)
private val ActiveCapsuleRimBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.34f),
        Color.White.copy(alpha = 0.07f)
    )
)
private val DockBottomAmbientScrim = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.45f to Color(0xCC000000),
        1.0f to Color(0xFA000000)
    )
)
private val UnselectedNavSilver = Color(0xFF8E8E93)

/**
 * Modern Floating Liquid-Glass Obsidian Bottom Navigation Dock:
 * - Floats cleanly above system gesture bar with an ambient pure-black fade behind it
 * - Smoked obsidian glass capsule with specular top-lit hairline rim
 * - Animated frosted-white active tab capsule + luminous top light-beam + crisp platinum icons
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

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(DockBottomAmbientScrim)
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = 20.dp,
                    shape = FloatingDockShape,
                    ambientColor = Color.Black,
                    spotColor = Color.Black
                )
                .clip(FloatingDockShape)
                .background(DockGlassFillBrush)
                .border(
                    width = 0.85.dp,
                    brush = DockSpecularRimBrush,
                    shape = FloatingDockShape
                )
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ModernFloatingNavItem(
                destination = CinedorNavDestination.HOME,
                selectedIcon = Icons.Rounded.Home,
                unselectedIcon = Icons.Outlined.Home,
                selected = currentDestination == CinedorNavDestination.HOME,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.HOME) },
                modifier = Modifier.weight(1f)
            )

            ModernFloatingNavItem(
                destination = CinedorNavDestination.EXPLORE,
                selectedIcon = CinedorIcons.Explore,
                unselectedIcon = CinedorIcons.ExploreOutlined,
                selected = currentDestination == CinedorNavDestination.EXPLORE,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.EXPLORE) },
                modifier = Modifier.weight(1f)
            )

            ModernFloatingNavItem(
                destination = CinedorNavDestination.REELS,
                selectedIcon = CinedorIcons.PlayCircle,
                unselectedIcon = CinedorIcons.PlayCircleOutlined,
                selected = currentDestination == CinedorNavDestination.REELS,
                badgeCount = 0,
                onClick = { onSelectDestination(CinedorNavDestination.REELS) },
                modifier = Modifier.weight(1f)
            )

            ModernFloatingNavItem(
                destination = CinedorNavDestination.DOWNLOADS,
                selectedIcon = CinedorIcons.DownloadForOffline,
                unselectedIcon = CinedorIcons.DownloadForOfflineOutlined,
                selected = currentDestination == CinedorNavDestination.DOWNLOADS,
                badgeCount = activeDownloadCount,
                onClick = { onSelectDestination(CinedorNavDestination.DOWNLOADS) },
                modifier = Modifier.weight(1f)
            )

            ModernFloatingNavItem(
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
private fun ModernFloatingNavItem(
    destination: CinedorNavDestination,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(destination.labelRes)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 620f),
        label = "nav_scale_${destination.name}"
    )
    val iconColor by animateColorAsState(
        targetValue = if (selected) PureWhite else UnselectedNavSilver,
        animationSpec = tween(200),
        label = "nav_icon_${destination.name}"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) PureWhite else UnselectedNavSilver,
        animationSpec = tween(200),
        label = "nav_label_${destination.name}"
    )
    val beamWidth by animateDpAsState(
        targetValue = if (selected) 18.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "nav_beam_${destination.name}"
    )

    Box(
        modifier = modifier
            .height(54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(ActiveTabCapsuleShape)
            .then(
                if (selected) {
                    Modifier
                        .background(ActiveCapsuleFillBrush)
                        .border(0.65.dp, ActiveCapsuleRimBrush, ActiveTabCapsuleShape)
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = PureWhite.copy(alpha = 0.20f)),
                onClick = onClick
            )
            .testTag(destination.tag),
        contentAlignment = Alignment.Center
    ) {
        if (beamWidth > 0.dp) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 3.dp)
                    .width(beamWidth)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(PureWhite.copy(alpha = 0.92f))
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(top = 2.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (selected) selectedIcon else unselectedIcon,
                    contentDescription = label,
                    tint = iconColor,
                    modifier = Modifier.size(21.dp)
                )
                if (badgeCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 9.dp, y = (-4).dp)
                            .clip(CircleShape)
                            .background(PureWhite)
                            .border(1.dp, ObsidianBackground, CircleShape)
                            .padding(horizontal = 4.dp, vertical = 0.5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (badgeCount > 9) "9+" else badgeCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 9.sp
                            ),
                            color = ObsidianBackground
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(3.dp))

            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 10.sp,
                    letterSpacing = 0.15.sp
                ),
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
