package com.cinenova.admin.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Exact CineNova Midnight Sapphire-Velvet design tokens
val AdminBg = Color(0xFF0E1424)
val AdminBgDeep = Color(0xFF0A0F1C)
val AdminSurface = Color(0xFF151D31)
val AdminCard = Color(0xFF1D2740)
val AdminSurfaceVar = Color(0xFF263352)
val AdminBorder = Color(0xFF394B72)

val AdminPrimary = Color(0xFF4F8EFF)
val AdminPrimaryDark = Color(0xFF2B5FD1)
val AdminCyan = Color(0xFF52B8F2)
val AdminGreen = Color(0xFF2CCB95)
val AdminGreenBg = Color(0xFF0E2920)
val AdminGold = Color(0xFFE8B85B)
val AdminGoldBg = Color(0xFF292111)
val AdminRed = Color(0xFFE0626E)
val AdminRedBg = Color(0xFF311722)

val AdminTextPrimary = Color(0xFFF6F8FF)
val AdminTextSecondary = Color(0xFFB3C0DC)
val AdminTextMuted = Color(0xFF7B8AA8)
val AdminPureWhite = Color(0xFFF6F8FF)
val AdminOnWhite = Color(0xFF0A0F1C)

private val AdminDarkColors = darkColorScheme(
    primary = AdminPrimary,
    onPrimary = AdminPureWhite,
    primaryContainer = AdminSurfaceVar,
    onPrimaryContainer = AdminTextPrimary,
    secondary = AdminCyan,
    onSecondary = AdminOnWhite,
    secondaryContainer = AdminCard,
    onSecondaryContainer = AdminTextPrimary,
    tertiary = AdminGreen,
    onTertiary = AdminBgDeep,
    tertiaryContainer = AdminGreenBg,
    onTertiaryContainer = AdminGreen,
    background = AdminBg,
    onBackground = AdminTextPrimary,
    surface = AdminSurface,
    onSurface = AdminTextPrimary,
    surfaceVariant = AdminSurfaceVar,
    onSurfaceVariant = AdminTextSecondary,
    outline = AdminBorder,
    outlineVariant = AdminBorder.copy(alpha = 0.55f),
    error = AdminRed,
    onError = AdminPureWhite,
    errorContainer = AdminRedBg,
    onErrorContainer = AdminTextPrimary
)

private val AdminShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private val AdminTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = AdminTextPrimary, letterSpacing = (-0.4).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AdminTextPrimary, letterSpacing = (-0.2).sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AdminTextPrimary),
    bodyMedium = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Normal, color = AdminTextPrimary, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, color = AdminTextSecondary, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AdminTextSecondary),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = AdminTextMuted)
)

@Composable
fun CineNovaAdminTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AdminDarkColors,
        shapes = AdminShapes,
        typography = AdminTypography,
        content = content
    )
}
