package com.example.ui.components

import kotlin.math.*

/** Positions in canvas pixels. Hit testing uses the most recently drawn frame. */
internal class Galaxy {
    class Star(val id: Int) {
        var x = 0f
        var y = 0f
        var radius = 0f
        var hue = 0f
        var brightness = 0f
        var lastBurst = -10f
    }
    data class Burst(val x: Float, val y: Float, val hue: Float, val start: Float)
    val stars = List(32) { Star(it) }
    val bursts = ArrayDeque<Burst>(4)

    fun frame(t: Float, width: Float, height: Float, surface: Float, dp: Float) {
        while (bursts.isNotEmpty() && t - bursts.first().start >= 1f) bursts.removeFirst()
        val depth = height - surface
        for (s in stars) {
            val i = s.id
            val phase = i * 2.39996f
            val f = (i * 0.7548777f + 0.41f + t * (0.022f + i % 5 * 0.005f)) % 1f
            val pulse = sin(phase + t * (1.6f + i % 4 * 0.28f))
            s.radius = dp * (4.2f + i * 7 % 6 + pulse)
            s.x = width * (0.06f + 0.88f * ((i * 0.618034f) % 1f)) +
                10f * dp * sin(phase + t * 0.53f)
            s.y = height - depth * f
            s.hue = (i * 137.5f + t * (19f + i % 9)) % 360f
            val edge = minOf(f, 1f - f) * depth / (dp * 15f)
            val fade = ((t - s.lastBurst - 0.72f) / 0.6f).coerceIn(0f, 1f)
            val spacing = (depth / (dp * 15f) - (i * 13 % 32) + 5f).coerceIn(0f, 1f)
            s.brightness = fade * spacing * edge.coerceIn(0f, 1f) * (0.78f + pulse * 0.21f)
        }
    }

    fun touch(x: Float, y: Float, t: Float, dp: Float) {
        var distance = 24f * dp
        var hit: Star? = null
        for (s in stars) {
            if (s.brightness < 0.12f || t - s.lastBurst < 0.72f) continue
            val d = hypot(s.x - x, s.y - y)
            if (d < distance) {
                hit = s
                distance = d
            }
        }
        val star = hit ?: return
        star.lastBurst = t
        if (bursts.size == 4) bursts.removeFirst()
        bursts.addLast(Burst(star.x, star.y, star.hue, t))
    }
}
