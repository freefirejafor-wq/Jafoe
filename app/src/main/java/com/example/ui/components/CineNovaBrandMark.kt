package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.PureWhite

/**
 * Crisp vector Cinema 'N' brand emblem matching the adaptive launcher icon,
 * featuring CineNova's signature Sapphire-Blue + Cinema-Scarlet dual-tone ribbon on Obsidian.
 */
@Composable
fun CineNovaBrandMark(
    size: Dp = 32.dp,
    cornerRadius: Dp = 9.dp,
    showContainer: Boolean = true,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .then(
                if (showContainer) {
                    Modifier
                        .clip(shape)
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF161F38), Color(0xFF0D0E14), Color(0xFF221318))
                            )
                        )
                        .border(0.8.dp, Color.White.copy(alpha = 0.24f), shape)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val padX = w * 0.24f
            val padY = h * 0.20f
            val innerW = w - padX * 2f
            val innerH = h - padY * 2f
            val pillarW = innerW * 0.28f

            val leftBlueBrush = Brush.verticalGradient(
                colors = listOf(Color(0xFF2F6BFF), Color(0xFF163582)),
                startY = padY,
                endY = padY + innerH
            )
            val rightRedBrush = Brush.verticalGradient(
                colors = listOf(Color(0xFFD62834), Color(0xFF780E16)),
                startY = padY,
                endY = padY + innerH
            )
            val frontBlendBrush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF54A8FF),
                    Color(0xFF4C6FFF),
                    Color(0xFFB6336F),
                    CinemaRed
                ),
                start = Offset(padX, padY),
                end = Offset(padX + innerW, padY + innerH)
            )

            // Left vertical pillar (Electric Sapphire Blue)
            val leftPillar = Path().apply {
                moveTo(padX, padY)
                lineTo(padX + pillarW, padY + innerH * 0.34f)
                lineTo(padX + pillarW, padY + innerH)
                lineTo(padX, padY + innerH)
                close()
            }
            drawPath(leftPillar, brush = leftBlueBrush)

            // Right vertical pillar (Cinema Crimson Red)
            val rightX = padX + innerW - pillarW
            val rightPillar = Path().apply {
                moveTo(rightX, padY)
                lineTo(padX + innerW, padY)
                lineTo(padX + innerW, padY + innerH)
                lineTo(rightX, padY + innerH * 0.66f)
                close()
            }
            drawPath(rightPillar, brush = rightRedBrush)

            // Elevated diagonal ribbon (Sapphire-Blue -> Scarlet Red signature blend)
            val ribbon = Path().apply {
                moveTo(padX, padY)
                lineTo(padX + pillarW * 1.05f, padY)
                lineTo(padX + innerW, padY + innerH)
                lineTo(padX + innerW - pillarW * 1.05f, padY + innerH)
                close()
            }
            drawPath(ribbon, brush = frontBlendBrush)

            // Subtle crisp white center play spark
            val cx = w * 0.50f
            val cy = h * 0.50f
            val tri = w * 0.085f
            val spark = Path().apply {
                moveTo(cx - tri * 0.45f, cy - tri * 0.65f)
                lineTo(cx + tri * 0.78f, cy)
                lineTo(cx - tri * 0.45f, cy + tri * 0.65f)
                close()
            }
            drawPath(spark, color = PureWhite.copy(alpha = 0.96f))
        }
    }
}
