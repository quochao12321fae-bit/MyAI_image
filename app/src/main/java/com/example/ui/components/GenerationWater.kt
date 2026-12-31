package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlinx.coroutines.delay

internal class GenerationWaterState(initialCount: Long) {
    var count = initialCount
    var visible by mutableStateOf(false)
    var finishing by mutableStateOf(false)
    var level by mutableFloatStateOf(0f)
    var time by mutableFloatStateOf(0f)
    var opacity by mutableFloatStateOf(1f)
}

@Composable
internal fun rememberGenerationWater(active: Boolean, fraction: Float, finished: Long): GenerationWaterState {
    val state = remember { GenerationWaterState(finished) }
    val sample by rememberUpdatedState(fraction)
    LaunchedEffect(active, finished) {
        val success = state.count != finished
        if (success) state.count = finished
        if (active && !success) {
            val fill = WaterLevel()
            state.level = 0f
            state.opacity = 1f
            state.finishing = false
            state.visible = true
            var last = withFrameNanos { it }
            while (true) {
                delay(20)
                val now = withFrameNanos { it }
                val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                last = now
                state.time += dt
                fill.advance(dt, sample)
                state.level = fill.value
            }
        } else if ((success || state.finishing) && state.visible) {
            state.finishing = true
            val start = state.level
            val duration = 0.36f + (1f - start) * 1.35f
            var t = 0f
            var last = withFrameNanos { it }
            while (t < duration + 1.15f) {
                val now = withFrameNanos { it }
                val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                last = now
                t += dt
                state.time += dt
                val u = minOf(1f, t / duration)
                state.level = start + (1f - start) * u * u * (3f - 2f * u)
                state.opacity = ((duration + 1.15f - t) / 0.45f).coerceIn(0f, 1f)
            }
            state.visible = false
            state.finishing = false
        } else {
            state.visible = false
        }
    }
    return state
}

@Composable
internal fun GenerationWater(state: GenerationWaterState, dark: Boolean, modifier: Modifier) {
    val surface = remember { Path() }
    val fill = remember { Path() }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val t = state.time
        val level = state.level
        if (level <= 0f || w <= 0f || h <= 0f) return@Canvas
        val y = h * (1f - level)
        val amplitude = minOf(10.dp.toPx(), y * 0.36f, (h - y) * 0.4f)
        fun tint(angle: Float) = Color.hsv(angle % 360f, if (dark) 0.83f else 0.92f, if (dark) 1f else 0.76f)
        val alpha = state.opacity
        val body = tint(198f + t * 12f)
        for (layer in 0..2) {
            val phase = layer * 2.1f + t * (if (layer == 1) -0.92f else 1.18f)
            surface.reset()
            for (i in 0..96) {
                val x = i / 96f
                val crest = y + amplitude * (0.78f * sin(x * 6.28f + phase) +
                    0.32f * sin(x * 12.57f - t * 1.46f + layer) + 0.18f * cos(x * 18.85f + t))
                if (i == 0) surface.moveTo(0f, crest) else surface.lineTo(w * x, crest)
            }
            val ribbon = Brush.horizontalGradient(List(9) { tint(it * 45f + layer * 54f + t * (34f + layer * 9f)) })
            if (layer == 2) {
                fill.reset()
                fill.addPath(surface)
                fill.lineTo(w, h)
                fill.lineTo(0f, h)
                fill.close()
                drawPath(fill, Brush.verticalGradient(
                    listOf(body.copy(alpha = 0.33f), tint(254f + t * 14f).copy(alpha = 0.14f),
                        body.copy(alpha = 0.052f)), startY = y, endY = maxOf(h, y + 1f)
                ), alpha = alpha)
                clipPath(fill) {
                    repeat(31) { i ->
                        val seed = i * 0.618034f
                        val rise = (seed + t * (0.075f + (i % 7) * 0.011f)) % 1f
                        val r = (1.6f + (i * 13 % 21) * 0.34f).dp.toPx()
                        val cx = w * (0.04f + 0.92f * ((seed * 2.31f) % 1f)) + r * sin(t * 1.6f + i)
                        val cy = h + r - rise * (h - y + 2f * r)
                        val a = alpha * minOf(1f, rise * 8f, (1f - rise) * 9f)
                        val hue = t * (27f + i % 9) + i * 137.5f
                        val color = tint(hue)
                        val skew = 1f + 0.14f * sin(t * 2.8f + i)
                        val origin = Offset(cx - r * skew, cy - r / skew)
                        val bounds = Size(2 * r * skew, 2 * r / skew)
                        rotate(28f * sin(i + t), Offset(cx, cy)) {
                            drawOval(color, origin, bounds, alpha = a * 0.10f)
                            drawOval(color, origin, bounds, alpha = a * 0.65f, style = Stroke(0.8.dp.toPx()))
                            drawArc(tint(hue + 105f), 190f, 78f, false, origin, bounds,
                                alpha = a, style = Stroke(1.1.dp.toPx()))
                            drawCircle(Color.White, r * 0.13f, Offset(cx - r * 0.36f, cy - r * 0.44f), a * 0.8f)
                        }
                    }
                }
                drawPath(surface, ribbon, alpha = alpha * 0.07f, style = Stroke(16.dp.toPx()))
                drawPath(surface, ribbon, alpha = alpha * 0.19f, style = Stroke(6.dp.toPx()))
            }
            drawPath(surface, ribbon, alpha = alpha * (if (layer == 2) 1f else 0.45f),
                style = Stroke(if (layer == 2) 2.dp.toPx() else 1.dp.toPx()))
        }
    }
}
