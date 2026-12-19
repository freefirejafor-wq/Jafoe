package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.MidnightCanvasDeep
import com.example.ui.theme.MidnightGlowCrimson
import com.example.ui.theme.MidnightGlowTop
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cinematic Midnight Obsidian launch animation with breathing crimson spotlight halo,
 * glowing CineNova brand emblem, staggered wordmark reveal, expanding light sweep line,
 * and smooth scale+fade exit (immediately skippable on tap or TV remote key).
 */
@Composable
fun CineNovaLaunchSplash(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val letters = remember { listOf("C", "I", "N", "E", "N", "O", "V", "A") }
    val emblemScale = remember { Animatable(0.55f) }
    val emblemAlpha = remember { Animatable(0f) }
    val glowPulse = remember { Animatable(0.45f) }
    val letterAlphas = remember { List(letters.size) { Animatable(0f) } }
    val letterOffsetsY = remember { List(letters.size) { Animatable(18f) } }
    val lineFraction = remember { Animatable(0f) }
    val taglineAlpha = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }
    var isExiting by remember { mutableStateOf(false) }
    val splashFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { splashFocusRequester.requestFocus() }
    }

    LaunchedEffect(isExiting) {
        if (!isExiting) {
            launch {
                emblemAlpha.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
            }
            launch {
                emblemScale.animateTo(
                    1f,
                    spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow)
                )
            }
            launch {
                glowPulse.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
            }
            delay(130L)
            letters.indices.forEach { idx ->
                launch {
                    delay(idx * 42L)
                    launch {
                        letterAlphas[idx].animateTo(1f, tween(180, easing = FastOutSlowInEasing))
                    }
                    letterOffsetsY[idx].animateTo(0f, tween(240, easing = FastOutSlowInEasing))
                }
            }
            delay(280L)
            launch {
                lineFraction.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
            }
            launch {
                taglineAlpha.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
            }
            delay(if (isTvDevice) 520L else 680L)
            isExiting = true
        } else {
            launch {
                exitScale.animateTo(1.08f, tween(260, easing = FastOutSlowInEasing))
            }
            exitAlpha.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
            onFinished()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(splashFocusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    isExiting = true
                    true
                } else {
                    false
                }
            }
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .background(
                Brush.verticalGradient(
                    0.0f to MidnightGlowTop,
                    0.5f to ObsidianBackground,
                    1.0f to MidnightCanvasDeep
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                isExiting = true
            },
        contentAlignment = Alignment.Center
    ) {
        // Soft breathing crimson spotlight halo
        Box(
            modifier = Modifier
                .size(if (isTvDevice) 420.dp else 320.dp)
                .graphicsLayer {
                    val s = 0.88f + glowPulse.value * 0.16f
                    scaleX = s
                    scaleY = s
                    alpha = glowPulse.value * 0.85f
                }
                .background(
                    Brush.radialGradient(
                        0.0f to CinemaRed.copy(alpha = 0.36f),
                        0.45f to MidnightGlowCrimson.copy(alpha = 0.48f),
                        1.0f to Color.Transparent
                    ),
                    CircleShape
                )
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 28.dp)
        ) {
            // Glowing brand emblem mark
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .graphicsLayer {
                        alpha = emblemAlpha.value
                        scaleX = emblemScale.value
                        scaleY = emblemScale.value
                    }
                    .size(if (isTvDevice) 104.dp else 92.dp)
                    .clip(CircleShape)
                    .background(CinemaRed.copy(alpha = 0.12f))
                    .border(
                        width = 1.dp,
                        color = PureWhite.copy(alpha = 0.22f),
                        shape = CircleShape
                    )
            ) {
                CineNovaBrandMark(
                    size = if (isTvDevice) 72.dp else 64.dp,
                    cornerRadius = 18.dp
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Staggered luminous wordmark
            Row(
                horizontalArrangement = Arrangement.spacedBy(if (isTvDevice) 6.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                letters.forEachIndexed { idx, ch ->
                    val isAccent = idx == 0 || idx == 4
                    Text(
                        text = ch,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.Black,
                            fontSize = if (isTvDevice) 42.sp else 36.sp,
                            letterSpacing = 2.sp
                        ),
                        color = if (isAccent) CinemaRed else PureWhite,
                        modifier = Modifier.graphicsLayer {
                            alpha = letterAlphas[idx].value
                            translationY = letterOffsetsY[idx].value
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Expanding luminous crimson accent bar
            Box(
                modifier = Modifier
                    .width(((if (isTvDevice) 200f else 160f) * lineFraction.value).dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                CinemaRed,
                                PureWhite.copy(alpha = 0.9f),
                                CinemaRed,
                                Color.Transparent
                            )
                        )
                    )
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "STREAM BEYOND LIMITS",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (isTvDevice) 12.sp else 11.sp,
                    letterSpacing = 3.2.sp
                ),
                color = TextSecondary.copy(alpha = 0.92f),
                modifier = Modifier.graphicsLayer {
                    alpha = taglineAlpha.value
                    translationY = (1f - taglineAlpha.value) * 6f
                }
            )
        }
    }
}
