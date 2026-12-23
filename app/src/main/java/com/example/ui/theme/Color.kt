package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// MY AI neutral design system — white / gray / black.
// The public token names are retained where existing modules reference them;
// legacy "gold" names now resolve to neutral gray compatibility values.

val MyAiBackgroundIvory = Color(0xFFFFFFFF)
val MyAiSurfaceWhite = Color(0xFFFFFFFF)
val MyAiSurfaceSubtle = Color(0xFFF7F7F8)
val MyAiLightSidebar = Color(0xFFF9F9FA)
val MyAiTextPrimary = Color(0xFF202123)
val MyAiTextSecondary = Color(0xFF343541)
val MyAiTextMuted = Color(0xFF8E8E93)

// Neutral aliases retained for source compatibility; theme-aware UI should use
// myAiAccentColor(), myAiSelectedContainerColor() and colorScheme.onSurface.
val MyAiChampagneGold = Color(0xFF555555)
val MyAiGoldDeep = Color(0xFF343541)
val MyAiGoldTint = Color(0xFFF0F0F0)
val MyAiBorderWarm = Color(0xFFE5E5E5)

// Semantic status colors remain distinct so success, warning and error are
// still recognizable against the neutral application surfaces.
val MyAiSuccessGreen = Color(0xFF237653)
val MyAiSuccess = MyAiSuccessGreen
val MyAiSuccessTint = Color(0xFFEAF5EF)
val MyAiWarningAmber = Color(0xFF9B6819)
val MyAiWarning = MyAiWarningAmber
val MyAiWarningTint = Color(0xFFFBF3E4)
val MyAiErrorRed = Color(0xFFB64040)
val MyAiError = MyAiErrorRed
val MyAiErrorTint = Color(0xFFFBECEC)
val MyAiScrim = Color(0x59000000)

// Dark mode palette follows the supplied specification.
val MyAiDarkBackground = Color(0xFF212121)
val MyAiDarkSurface = Color(0xFF2B2B2B)
val MyAiDarkSurfaceVariant = Color(0xFF303030)
val MyAiDarkSidebar = Color(0xFF171717)
val MyAiDarkPrimary = Color(0xFFFFFFFF)
val MyAiDarkSecondary = Color(0xFFD1D1D1)
val MyAiDarkOutline = Color(0xFF404040)
val MyAiDarkOnSurface = Color(0xFFECECEC)
val MyAiDarkOnSurfaceVariant = Color(0xFFA0A0A0)
val MyAiDarkGoldTint = Color(0xFF383838)

// Backward-compatible aliases.
val MyAiLightBackground = MyAiBackgroundIvory
val MyAiLightSurface = MyAiSurfaceWhite
val MyAiLightSurfaceVariant = MyAiSurfaceSubtle
val MyAiLightPrimary = MyAiTextPrimary
val MyAiLightSecondary = MyAiTextSecondary
val MyAiLightOutline = MyAiBorderWarm
val MyAiLightOnSurface = MyAiTextPrimary
val MyAiLightOnSurfaceVariant = MyAiTextSecondary

val MyAiBrandBlue = MyAiChampagneGold
val MyAiNpuGreen = MyAiSuccessGreen
val MyAiWarningAmberLegacy = MyAiWarningAmber
val MyAiErrorRedLegacy = MyAiErrorRed
