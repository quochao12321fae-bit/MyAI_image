package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = MyAiChampagneGold,
    onPrimary = Color(0xFF191919),
    primaryContainer = MyAiDarkGoldTint,
    onPrimaryContainer = Color(0xFFF5EEDF),
    secondary = MyAiChampagneGold,
    onSecondary = Color(0xFF191919),
    secondaryContainer = MyAiDarkGoldTint,
    onSecondaryContainer = Color(0xFFF5EEDF),
    tertiary = MyAiSuccessGreen,
    onTertiary = Color.White,
    background = MyAiDarkBackground,
    onBackground = MyAiDarkOnSurface,
    surface = MyAiDarkSurface,
    onSurface = MyAiDarkOnSurface,
    surfaceVariant = MyAiDarkSurfaceVariant,
    onSurfaceVariant = MyAiDarkOnSurfaceVariant,
    outline = MyAiDarkOutline,
    outlineVariant = MyAiDarkOutline,
    error = Color(0xFFE06C6C),
    onError = Color(0xFF191919)
)

private val LightColorScheme = lightColorScheme(
    primary = MyAiTextPrimary,
    onPrimary = MyAiSurfaceWhite,
    primaryContainer = MyAiGoldTint,
    onPrimaryContainer = MyAiTextPrimary,
    secondary = MyAiGoldDeep,
    onSecondary = MyAiSurfaceWhite,
    secondaryContainer = MyAiGoldTint,
    onSecondaryContainer = MyAiTextPrimary,
    tertiary = MyAiSuccessGreen,
    onTertiary = MyAiSurfaceWhite,
    background = MyAiBackgroundIvory,
    onBackground = MyAiTextPrimary,
    surface = MyAiSurfaceWhite,
    onSurface = MyAiTextPrimary,
    surfaceVariant = MyAiSurfaceSubtle,
    onSurfaceVariant = MyAiTextSecondary,
    outline = MyAiBorderWarm,
    outlineVariant = MyAiBorderWarm,
    error = MyAiErrorRed,
    onError = MyAiSurfaceWhite
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    @Suppress("UNUSED_PARAMETER") dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
