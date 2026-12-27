package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SoraFontFamily
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

private const val POPUP_ENTER_DELAY_MS = 850L
private const val POPUP_DISPLAY_DURATION_MS = 4500

// In-memory per-launch flag: shows once every time the user opens the app fresh
// (unless the user checked "Don't show again").
private var hasShownTelegramWelcomeInSession = false

/**
 * Crisp vector silhouette of the official Telegram paper-plane emblem.
 */
@Composable
fun TelegramPaperPlaneIcon(
    tint: Color = PureWhite,
    foldTint: Color = tint.copy(alpha = 0.72f),
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Main paper-plane wing silhouette
        val plane = Path().apply {
            moveTo(w * 0.90f, h * 0.14f)
            lineTo(w * 0.08f, h * 0.47f)
            cubicTo(w * 0.02f, h * 0.495f, w * 0.03f, h * 0.56f, w * 0.09f, h * 0.58f)
            lineTo(w * 0.30f, h * 0.645f)
            lineTo(w * 0.76f, h * 0.31f)
            cubicTo(w * 0.79f, h * 0.29f, w * 0.81f, h * 0.315f, w * 0.785f, h * 0.34f)
            lineTo(w * 0.42f, h * 0.695f)
            lineTo(w * 0.68f, h * 0.875f)
            cubicTo(w * 0.73f, h * 0.91f, w * 0.79f, h * 0.885f, w * 0.805f, h * 0.82f)
            lineTo(w * 0.95f, h * 0.21f)
            cubicTo(w * 0.965f, h * 0.15f, w * 0.935f, h * 0.125f, w * 0.90f, h * 0.14f)
            close()
        }
        drawPath(path = plane, color = tint)

        // Subtle inner folded tail triangle for 3D depth
        val fold = Path().apply {
            moveTo(w * 0.30f, h * 0.645f)
            lineTo(w * 0.37f, h * 0.855f)
            cubicTo(w * 0.38f, h * 0.885f, w * 0.41f, h * 0.885f, w * 0.43f, h * 0.86f)
            lineTo(w * 0.525f, h * 0.765f)
            lineTo(w * 0.42f, h * 0.695f)
            close()
        }
        drawPath(path = fold, color = foldTint)
    }
}

@Composable
fun TelegramWelcomePopup(
    telegramUrl: String,
    isTvDevice: Boolean,
    hideForever: Boolean = false,
    onSetHideForever: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var visible by remember { mutableStateOf(false) }
    var activeRun by remember { mutableStateOf(false) }
    var dontShowAgainChecked by remember { mutableStateOf(hideForever) }
    val timerProgress = remember { Animatable(1f) }

    LaunchedEffect(hideForever) {
        if (hideForever && !activeRun) {
            return@LaunchedEffect
        }
        if (!hasShownTelegramWelcomeInSession && !hideForever) {
            delay(POPUP_ENTER_DELAY_MS)
            if (hideForever) return@LaunchedEffect
            hasShownTelegramWelcomeInSession = true
            activeRun = true
            visible = true
        }
    }

    LaunchedEffect(visible, dontShowAgainChecked) {
        if (visible && !dontShowAgainChecked) {
            val remainingMs = (POPUP_DISPLAY_DURATION_MS * timerProgress.value).toInt().coerceAtLeast(300)
            timerProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = remainingMs,
                    easing = LinearEasing
                )
            )
            visible = false
        }
    }

    LaunchedEffect(visible) {
        if (!visible && activeRun) {
            delay(300L)
            activeRun = false
        }
    }

    if (!activeRun && !visible) return

    BackHandler(enabled = visible) {
        visible = false
    }

    val telegramBlue = Color(0xFF2AABEE)
    val telegramDeep = Color(0xFF1A8CD8)
    val cardShape = RoundedCornerShape(26.dp)
    val ctaShape = RoundedCornerShape(16.dp)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Soft dimmed atmospheric scrim (tapping anywhere outside dismisses smoothly)
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(280)),
            exit = fadeOut(tween(260))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x9E050507))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { visible = false }
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(300)) +
                scaleIn(
                    animationSpec = spring(
                        dampingRatio = 0.72f,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    initialScale = 0.86f
                ),
            exit = fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 0.92f)
        ) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 28.dp)
                    .widthIn(max = if (isTvDevice) 360.dp else 312.dp)
                    .fillMaxWidth()
                    .shadow(
                        elevation = 22.dp,
                        shape = cardShape,
                        ambientColor = Color.Black,
                        spotColor = telegramBlue.copy(alpha = 0.58f)
                    )
                    .clip(cardShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                ObsidianCard,
                                ObsidianSurface,
                                ObsidianBackground
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                telegramBlue.copy(alpha = 0.72f),
                                Color.White.copy(alpha = 0.18f),
                                ElectricCyan.copy(alpha = 0.48f)
                            )
                        ),
                        shape = cardShape
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* keep taps inside card from dismissing scrim */ }
                    .testTag("telegram_welcome_popup")
            ) {
                // Soft top Telegram Blue glow wash
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(106.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    telegramBlue.copy(alpha = 0.19f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Glowing ambient halo + circular authentic Telegram icon badge
                        Box(
                            modifier = Modifier.size(76.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                telegramBlue.copy(alpha = 0.42f),
                                                telegramDeep.copy(alpha = 0.12f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .shadow(12.dp, CircleShape, spotColor = telegramBlue)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFF42C7FF), telegramBlue, telegramDeep)
                                        )
                                    )
                                    .border(1.1.dp, Color.White.copy(alpha = 0.50f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                TelegramPaperPlaneIcon(
                                    tint = PureWhite,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .padding(end = 2.dp, top = 1.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Sleek @cinenovaofficiall pill badge
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(ObsidianBackground.copy(alpha = 0.78f))
                                .border(0.75.dp, telegramBlue.copy(alpha = 0.44f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "@cinenovaofficiall",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = SoraFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.3.sp
                                ),
                                color = Color(0xFF62CEFF)
                            )
                        }

                        Spacer(modifier = Modifier.height(13.dp))

                        Text(
                            text = "Join Our Telegram",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = SoraFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.5.sp,
                                lineHeight = 23.sp
                            ),
                            color = PureWhite,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(7.dp))

                        Text(
                            text = "Get instant movie updates, new releases & alerts.",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp
                            ),
                            color = Color(0xFFB8C6DE),
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        // Primary glowing Join Telegram button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .shadow(10.dp, ctaShape, spotColor = telegramBlue.copy(alpha = 0.72f))
                                .clip(ctaShape)
                                .background(Brush.horizontalGradient(listOf(telegramBlue, telegramDeep)))
                                .border(0.85.dp, Color.White.copy(alpha = 0.42f), ctaShape)
                                .tvFocusHighlight(ctaShape, PureWhite)
                                .clickable {
                                    visible = false
                                    openExternalHttpsUrl(context, telegramUrl)
                                }
                                .testTag("telegram_welcome_popup_join_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                TelegramPaperPlaneIcon(
                                    tint = PureWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Join Telegram",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = SoraFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    ),
                                    color = PureWhite
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(ctaShape)
                                .tvFocusHighlight(ctaShape, PureWhite)
                                .clickable {
                                    val next = !dontShowAgainChecked
                                    dontShowAgainChecked = next
                                    onSetHideForever(next)
                                }
                                .padding(horizontal = 4.dp)
                                .testTag("telegram_welcome_popup_dont_show_again"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Checkbox(
                                checked = dontShowAgainChecked,
                                onCheckedChange = { checked ->
                                    dontShowAgainChecked = checked
                                    onSetHideForever(checked)
                                },
                                modifier = Modifier.focusProperties { canFocus = false },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = telegramBlue,
                                    uncheckedColor = TextSecondary,
                                    checkmarkColor = PureWhite
                                )
                            )
                            Text(
                                text = "Don't show again",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp
                                ),
                                color = if (dontShowAgainChecked) PureWhite else TextSecondary
                            )
                        }

                        TextButton(
                            onClick = { visible = false },
                            shape = ctaShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .tvFocusHighlight(ctaShape, PureWhite)
                                .testTag("telegram_welcome_popup_dismiss_button")
                        ) {
                            Text(
                                text = if (dontShowAgainChecked) "Done" else "Maybe Later",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                ),
                                color = if (dontShowAgainChecked) Color(0xFF62CEFF) else Color(0xFFA2B2CD)
                            )
                        }
                    }

                    // Smooth 3-second draining countdown bar along bottom edge
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(timerProgress.value.coerceIn(0f, 1f))
                                .height(3.dp)
                                .background(Brush.horizontalGradient(listOf(telegramBlue, ElectricCyan)))
                        )
                    }
                }
            }
        }
    }
}
