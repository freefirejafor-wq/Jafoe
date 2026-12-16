package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinemaRed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Pure pitch-black Netflix-style Cinema Red letter-by-letter reveal animation.
 * Reveals "CINENOVA" across an arched cinema wordmark from left to right, holds briefly,
 * then zooms smoothly into Home (dismisses immediately on tap or TV remote key).
 */
@Composable
fun CineNovaLaunchSplash(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val letters = remember { listOf("C", "I", "N", "E", "N", "O", "V", "A") }
    val letterAlphas = remember { List(letters.size) { Animatable(0f) } }
    val letterScales = remember { List(letters.size) { Animatable(0.72f) } }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }
    var isExiting by remember { mutableStateOf(false) }
    val splashFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { splashFocusRequester.requestFocus() }
    }

    LaunchedEffect(isExiting) {
        if (!isExiting) {
            letters.indices.forEach { idx ->
                launch {
                    delay(idx * 38L)
                    launch {
                        letterAlphas[idx].animateTo(1f, tween(90, easing = FastOutSlowInEasing))
                    }
                    letterScales[idx].animateTo(1f, tween(130, easing = FastOutSlowInEasing))
                }
            }
            delay(620L)
            isExiting = true
        } else {
            launch {
                exitScale.animateTo(1.14f, tween(180, easing = FastOutSlowInEasing))
            }
            exitAlpha.animateTo(0f, tween(180, easing = FastOutSlowInEasing))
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
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                isExiting = true
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            val midIndex = (letters.size - 1) / 2f
            letters.forEachIndexed { idx, ch ->
                val distNorm = abs(idx - midIndex) / midIndex
                val arcScaleY = 1.0f + 0.14f * (distNorm * distNorm)
                val arcOffsetY = (distNorm * distNorm) * 4f
                Text(
                    text = ch,
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = 42.sp,
                        letterSpacing = 1.sp
                    ),
                    color = CinemaRed,
                    modifier = Modifier.graphicsLayer {
                        val s = letterScales[idx].value
                        alpha = letterAlphas[idx].value
                        scaleX = s
                        scaleY = s * arcScaleY
                        translationY = arcOffsetY
                    }
                )
            }
        }
    }
}
