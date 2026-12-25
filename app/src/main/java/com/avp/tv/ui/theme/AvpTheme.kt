package com.avp.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

/** True while a page must leave the highlight where it is, because the user is stepping through what to open. */
internal val LocalKeepFocus = staticCompositionLocalOf { { false } }

/** True in the new layout. Shared pieces use it to show plainer names, fewer badges and fewer buttons. */
internal val LocalModernUi = staticCompositionLocalOf { false }

internal val LocalHighContrast = staticCompositionLocalOf { false }

object AvpColors {
    val Background = Color(0xFF090C12)
    val Surface = Color(0xFF121824)
    val SurfaceElevated = Color(0xFF1A2233)
    val SurfaceFocused = Color(0xFF22304C)
    val SurfaceGlass = Color(0xD9121824)
    val Primary = Color(0xFF4F8CFF)
    val PrimaryGlow = Color(0xFF7AA9FF)
    val Secondary = Color(0xFF38D9A9)
    val FavoriteGold = Color(0xFFFFB84D)
    val Danger = Color(0xFFFF5C6C)
    val TextPrimary = Color(0xFFF2F6FF)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF8999AF)
    val Divider = Color(0xFF1F2A3E)

    /** Dark text and icons on a bright [Primary] or [Secondary] button. */
    val OnAccent = Color(0xFF061124)
    val PipAccent = Color(0xFF9B7BFF)
    val Watched = Color(0xFF4ADE80)

    val AmbientBackdrop = Brush.linearGradient(
        colors = listOf(Color(0xFF0E1626), Color(0xFF090C12), Color(0xFF080A0F)),
        start = Offset(0f, 0f),
        end = Offset(1400f, 900f)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
private val AvpDarkColorScheme = darkColorScheme(
    primary = AvpColors.Primary,
    onPrimary = Color(0xFF071124),
    primaryContainer = Color(0xFF1B3666),
    onPrimaryContainer = Color(0xFFD8E6FF),
    secondary = AvpColors.Secondary,
    onSecondary = Color(0xFF04221A),
    tertiary = AvpColors.FavoriteGold,
    background = AvpColors.Background,
    onBackground = AvpColors.TextPrimary,
    surface = AvpColors.Surface,
    onSurface = AvpColors.TextPrimary,
    surfaceVariant = AvpColors.SurfaceElevated,
    onSurfaceVariant = AvpColors.TextSecondary,
    error = AvpColors.Danger,
    onError = Color.White,
    border = AvpColors.Divider
)

@OptIn(ExperimentalTvMaterial3Api::class)
private val AvpTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 14.sp
    )
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun AvpTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AvpDarkColorScheme,
        typography = AvpTypography,
        content = content
    )
}
