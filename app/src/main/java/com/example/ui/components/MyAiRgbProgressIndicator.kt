package com.example.ui.components

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import kotlinx.coroutines.isActive

/**
 * The only animated RGB indicator used by the image-generation UI.
 *
 * progress == null draws a moving activity segment for the thin header bar.
 * A non-null value draws only the true completed fraction for the generation
 * card. The animation changes the gradient inside the filled region; it never
 * changes the reported progress value.
 *
 * Android's animator duration scale is respected. When animations are disabled,
 * determinate progress remains visible as a static gradient and the indeterminate
 * header stays as a neutral track instead of moving.
 */
@Composable
fun MyAiRgbProgressIndicator(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 3.dp,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    val context = LocalContext.current
    val animationEnabled = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        }.getOrDefault(true)
    }
    val motion = remember { Animatable(0f) }
    LaunchedEffect(animationEnabled) {
        if (!animationEnabled) {
            motion.snapTo(0f)
        } else {
            while (isActive) {
                motion.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 1350, easing = LinearEasing)
                )
                motion.snapTo(0f)
            }
        }
    }

    val phase = if (animationEnabled) motion.value else 0f
    // A restrained RGB spectrum: cool cyan/blue/violet with a small warm accent.
    // The shorter cycle feels responsive without producing harsh, rapidly flashing bands.
    val colors = listOf(
        Color(0xFFFF1744), // red
        Color(0xFFFF6D00), // orange
        Color(0xFFFFEA00), // yellow
        Color(0xFF76FF03), // lime
        Color(0xFF00E676), // green
        Color(0xFF00E5FF), // cyan
        Color(0xFF2979FF), // blue
        Color(0xFF651FFF), // violet
        Color(0xFFD500F9), // magenta
        Color(0xFFFF1744)  // seamless loop
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .semantics {
                progressBarRangeInfo = progress?.let {
                    ProgressBarRangeInfo(it.coerceIn(0f, 1f), 0f..1f)
                } ?: ProgressBarRangeInfo.Indeterminate
            }
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            size = size,
            cornerRadius = radius
        )

        if (progress == null && !animationEnabled) {
            return@Canvas
        }

        val determinate = progress != null
        val fraction = progress?.coerceIn(0f, 1f)
        val segmentWidth = if (determinate) {
            size.width * (fraction ?: 0f)
        } else {
            size.width * 0.44f
        }
        if (segmentWidth <= 0f || size.width <= 0f) {
            return@Canvas
        }

        val segmentStart = if (determinate) {
            0f
        } else {
            -segmentWidth + phase * (size.width + segmentWidth)
        }
        val visibleStart = segmentStart.coerceAtLeast(0f)
        val visibleEnd = (segmentStart + segmentWidth).coerceAtMost(size.width)
        val visibleWidth = visibleEnd - visibleStart
        if (visibleWidth <= 0f) {
            return@Canvas
        }

        val gradientShift = phase * segmentWidth
        val brush = Brush.linearGradient(
            colors = colors,
            start = Offset(segmentStart - gradientShift, 0f),
            end = Offset(segmentStart + segmentWidth + size.width * 0.8f - gradientShift, size.height)
        )
        drawRoundRect(
            brush = brush,
            topLeft = Offset(visibleStart, 0f),
            size = Size(visibleWidth, size.height),
            cornerRadius = radius
        )

        // A narrow, soft white glint travels only inside the actual filled part.
        // This is a visual highlight, not a second progress value.
        if (animationEnabled && visibleWidth > size.height * 1.8f) {
            val glintWidth = minOf(size.width * 0.075f, size.height * 3.5f).coerceAtLeast(1f)
            val glintCenter = visibleStart + phase * visibleWidth
            val glintLeft = (glintCenter - glintWidth / 2f)
                .coerceIn(visibleStart, (visibleEnd - glintWidth).coerceAtLeast(visibleStart))
            val glintBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0f),
                    Color.White.copy(alpha = 0.48f),
                    Color.White.copy(alpha = 0f)
                ),
                startX = glintLeft,
                endX = glintLeft + glintWidth
            )
            drawRoundRect(
                brush = glintBrush,
                topLeft = Offset(glintLeft, 0f),
                size = Size(minOf(glintWidth, visibleWidth), size.height),
                cornerRadius = radius
            )
        }
    }
}
