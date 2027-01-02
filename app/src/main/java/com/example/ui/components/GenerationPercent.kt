package com.example.ui.components

/** The saved-image event alone can display 100%. */
internal fun generationPercent(fraction: Float): Int =
    if (fraction.isFinite()) (fraction.coerceIn(0f, .99f) * 100f + .0001f).toInt() else 0
