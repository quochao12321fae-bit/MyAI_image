package com.example.ui.components

import kotlin.math.*
import kotlin.random.Random

internal class Galaxy {
    class Planet(val id: Int, val longitude: Float, val altitude: Float, val size: Float, val ring: Boolean) {
        var x = 0f
        var y = 0f
        var radius = 0f
        var hue = 0f
        var brightness = 0f
        var lastBurst = -10f
    }
    data class Burst(val x: Float, val y: Float, val hue: Float, val start: Float) {
        fun age(t: Float) = ((t - start) / 1.4f).coerceIn(0f, 1f)
        fun front(t: Float, span: Float): Float {
            val u = age(t)
            return span * u * (2f - u)
        }
    }
    val planets = listOf(
        Planet(0, .23f, .53f, 21f, true), Planet(1, .83f, .48f, 14f, false),
        Planet(2, .65f, .81f, 18f, true), Planet(3, .46f, .22f, 10f, false),
        Planet(4, .13f, .87f, 12f, false), Planet(5, .75f, .15f, 16f, true),
        Planet(6, .52f, .61f, 9f, false), Planet(7, .12f, .18f, 8f, false)
    )
    val bursts = ArrayDeque<Burst>(4)
    private val random = Random(743)
    // Fixed polar samples give the disk depth without flickering between frames.
    class Dust(rng: Random, index: Int) {
        val distance = rng.nextFloat().pow(.8f)
        val angle = index % 2 * PI.toFloat() + 2.9f * ln(.09f + distance) +
            (rng.nextFloat() + rng.nextFloat() - 1f) * .85f
        val scatter = (rng.nextFloat() - .5f) * .13f
        val size = .25f + rng.nextFloat().pow(4) * 1.1f
    }
    val dust = List(640) { Dust(random, it) }
    var span = 0f
        private set

    fun displacement(x: Float, y: Float, t: Float, dp: Float): Float {
        var shift = 0f
        for (b in bursts) {
            val delta = (hypot(x - b.x, y - b.y) - b.front(t, span)) / (34f * dp)
            if (abs(delta) < 2f) shift += sin(delta * 3f) * (1f - abs(delta) / 2f) *
                (1f - b.age(t)) * 22f * dp
        }
        return shift
    }

    fun frame(t: Float, width: Float, height: Float, surface: Float, dp: Float) {
        while (bursts.isNotEmpty() && bursts.first().age(t) >= 1f) bursts.removeFirst()
        span = min(width, height) * 1.16f
        val depth = height - surface
        for (p in planets) {
            val phase = p.id * 2.4f + t * (.27f + p.id * .014f)
            p.radius = minOf(p.size * dp, depth * .24f, width * .063f)
            val x = width * (p.longitude + .038f * sin(phase))
            val y = height - depth * (p.altitude + .035f * cos(phase))
            val ripple = displacement(x, y, t, dp)
            p.x = x + ripple * .6f
            p.y = y + ripple
            p.hue = (p.id * 137.5f + 28f + t * (7f + p.id)) % 360f
            val recovery = ((t - p.lastBurst - 1.4f) / .7f).coerceIn(0f, 1f)
            p.brightness = recovery * ((depth / dp - p.id * 45f) / 38f).coerceIn(0f, 1f)
        }
    }

    fun touch(x: Float, y: Float, t: Float, dp: Float) {
        var nearest = Float.MAX_VALUE
        var hit: Planet? = null
        for (p in planets) {
            if (p.brightness < .2f || t - p.lastBurst < 1.4f) continue
            val d = hypot(p.x - x, p.y - y)
            if (d < nearest && d <= max(24f * dp, p.radius * if (p.ring) 2f else 1f)) {
                hit = p
                nearest = d
            }
        }
        val p = hit ?: return
        p.lastBurst = t
        if (bursts.size == 4) bursts.removeFirst()
        bursts.addLast(Burst(p.x, p.y, p.hue, t))
    }
}
