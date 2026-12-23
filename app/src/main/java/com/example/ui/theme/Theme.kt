package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

private val DarkColorScheme = darkColorScheme(
    primary = MyAiDarkPrimary,
    onPrimary = Color(0xFF202123),
    primaryContainer = MyAiDarkGoldTint,
    onPrimaryContainer = MyAiDarkOnSurface,
    secondary = MyAiDarkSecondary,
    onSecondary = Color(0xFF202123),
    secondaryContainer = MyAiDarkGoldTint,
    onSecondaryContainer = MyAiDarkOnSurface,
    tertiary = Color(0xFF78C99A),
    onTertiary = Color(0xFF102318),
    background = MyAiDarkBackground,
    onBackground = MyAiDarkOnSurface,
    surface = MyAiDarkSurface,
    onSurface = MyAiDarkOnSurface,
    surfaceVariant = MyAiDarkSurfaceVariant,
    onSurfaceVariant = MyAiDarkOnSurfaceVariant,
    outline = MyAiDarkOutline,
    outlineVariant = MyAiDarkOutline,
    error = Color(0xFFFF8585),
    onError = Color(0xFF202123),
    errorContainer = Color(0xFF512B2B),
    onErrorContainer = Color(0xFFFFDADA)
)

private val LightColorScheme = lightColorScheme(
    primary = MyAiTextPrimary,
    onPrimary = MyAiSurfaceWhite,
    primaryContainer = MyAiGoldTint,
    onPrimaryContainer = MyAiTextSecondary,
    secondary = Color(0xFF555555),
    onSecondary = MyAiSurfaceWhite,
    secondaryContainer = MyAiGoldTint,
    onSecondaryContainer = MyAiTextSecondary,
    tertiary = MyAiSuccessGreen,
    onTertiary = MyAiSurfaceWhite,
    background = MyAiBackgroundIvory,
    onBackground = MyAiTextPrimary,
    surface = MyAiSurfaceWhite,
    onSurface = MyAiTextSecondary,
    surfaceVariant = MyAiSurfaceSubtle,
    onSurfaceVariant = MyAiTextMuted,
    outline = MyAiBorderWarm,
    outlineVariant = MyAiBorderWarm,
    error = MyAiErrorRed,
    onError = MyAiSurfaceWhite,
    errorContainer = MyAiErrorTint,
    onErrorContainer = Color(0xFF7B2424)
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

/** Theme-aware neutral action/border color: black in light mode, white in dark mode. */
@Composable
fun myAiAccentColor(): Color = MaterialTheme.colorScheme.primary

/** Theme-aware text/icon color for selected controls and secondary actions. */
@Composable
fun myAiAccentContentColor(): Color = MaterialTheme.colorScheme.onSurface

/** Selected surface: #F0F0F0 in light mode and #383838 in dark mode. */
@Composable
fun myAiSelectedContainerColor(): Color = MaterialTheme.colorScheme.primaryContainer

/** Input controls are white in Light and #303030 in Dark. */
@Composable
fun myAiInputContainerColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.45f) {
        MyAiDarkSurfaceVariant
    } else {
        MyAiSurfaceWhite
    }

/** Sidebar surface is intentionally distinct from cards in both themes. */
@Composable
fun myAiSidebarColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.45f) {
        MyAiDarkSidebar
    } else {
        MyAiLightSidebar
    }
