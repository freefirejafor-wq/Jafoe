package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.TextSecondary

/**
 * Renders live Bangla-translated embedded movie/stream dialogue cues directly over the video
 * without using the device microphone or requiring audio recording permissions.
 */
@Composable
fun MovieDialogueBanglaOverlay(
    banglaText: String,
    sourceText: String,
    isFullscreen: Boolean,
    subtitleScale: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    val safeScale = subtitleScale.coerceIn(0.50f, 3.00f)
    AnimatedVisibility(
        visible = banglaText.isNotBlank(),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .widthIn(max = if (isFullscreen) 680.dp else 360.dp)
                .padding(horizontal = 14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xE6000000),
                modifier = Modifier.border(
                    width = 0.75.dp,
                    color = GlassHairline,
                    shape = RoundedCornerShape(10.dp)
                )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = banglaText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = ((if (isFullscreen) 12.5f else 11.0f) * safeScale).sp,
                            lineHeight = ((if (isFullscreen) 16.0f else 14.5f) * safeScale).sp
                        ),
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    if (sourceText.isNotBlank() && sourceText != banglaText) {
                        Text(
                            text = sourceText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = (9.0f * safeScale.coerceAtMost(1.8f)).sp
                            ),
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
