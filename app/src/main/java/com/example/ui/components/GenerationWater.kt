package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.StrokeCap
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
    val galaxy = remember(state) { Galaxy() }
    val sparkle = remember { Path() }
    Canvas(modifier.pointerInput(galaxy) {
        val dp = density
        detectTapGestures(onPress = { point ->
            galaxy.touch(point.x, point.y, state.time, dp)
        })
    }) {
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
                    galaxy.frame(t, w, h, y, density)
                    // A tilted, drifting two-arm nebula under the wave.
                    val core = Offset(w * (0.47f + 0.11f * sin(t * 0.31f)), y + (h - y) * 0.46f)
                    val span = minOf(w * 0.58f, (h - y) * 1.35f)
                    val glow = tint(233f + t * 16f)
                    drawCircle(Brush.radialGradient(
                        listOf(glow.copy(alpha = 0.26f), Color.Transparent), core, maxOf(1f, span * 0.62f)
                    ), span * 0.62f, core, alpha)
                    rotate(-19f + 6f * sin(t * 0.33f), core) {
                        repeat(156) { i ->
                            val d = (i * 0.618034f) % 1f
                            val a = d * 5.7f + t * 0.22f + (i % 2) * PI.toFloat() + 0.31f * sin(i * 13f)
                            val point = core + Offset(cos(a), sin(a) * 0.36f) * (span * d)
                            val light = (0.43f + 0.25f * sin(i + t * 2f)) * (1f - d * 0.66f)
                            drawCircle(tint(198f + t * 21f + d * 170f), (0.45f + i % 4 * 0.24f).dp.toPx(),
                                point, light * alpha)
                        }
                    }
                    for (star in galaxy.stars) {
                        val a = alpha * star.brightness
                        if (a < 0.015f) continue
                        val p = Offset(star.x, star.y)
                        val c = tint(star.hue)
                        val r = star.radius
                        drawCircle(c, r * 1.65f, p, a * 0.06f)
                        drawCircle(c, r * 0.77f, p, a * 0.16f)
                        sparkle.reset()
                        sparkle.moveTo(p.x, p.y - r)
                        for (k in 1..8) {
                            val angle = k * 0.7853982f
                            val len = if (k % 2 == 0) r else r * 0.26f
                            sparkle.lineTo(p.x + sin(angle) * len * 0.76f, p.y - cos(angle) * len)
                        }
                        sparkle.close()
                        rotate(22f * sin(t + star.id), p) { drawPath(sparkle, c, alpha = a) }
                        drawCircle(Color.White, r * 0.21f, p, a)
                    }
                }
                drawPath(surface, ribbon, alpha = alpha * 0.07f, style = Stroke(16.dp.toPx()))
                drawPath(surface, ribbon, alpha = alpha * 0.19f, style = Stroke(6.dp.toPx()))
            }
            drawPath(surface, ribbon, alpha = alpha * (if (layer == 2) 1f else 0.45f),
                style = Stroke(if (layer == 2) 2.dp.toPx() else 1.dp.toPx()))
        }
        // Sparks may cross the waterline. Draw behind the logo and controls.
        for (burst in galaxy.bursts) {
            val u = (t - burst.start).coerceIn(0f, 1f)
            val fade = alpha * (1f - u) * (1f - u)
            val center = Offset(burst.x, burst.y)
            val travel = 1f - (1f - u).pow(3)
            val color = tint(burst.hue + u * 160f)
            drawCircle(color, (5f + 46f * travel).dp.toPx(), center, fade * 0.66f, Stroke(1.dp.toPx()))
            drawCircle(Color.White, 9.dp.toPx() * (1f - 5f * u).coerceAtLeast(0f), center, fade)
            repeat(28) { i ->
                val angle = i * 2.39996f + burst.start
                val dir = Offset(cos(angle), sin(angle))
                val distance = (24f + i * 17 % 72).dp.toPx() * travel
                val end = center + dir * distance + Offset(0f, 30.dp.toPx() * u * u)
                val spark = tint(burst.hue + i * 31f + u * 140f)
                drawLine(spark, end - dir * (distance * 0.19f * (1f - u)), end,
                    (1f + i % 3 * 0.5f).dp.toPx(), StrokeCap.Round, alpha = fade)
                drawCircle(spark, (1f + i % 4 * 0.35f).dp.toPx(), end, fade)
            }
        }
    }
}
