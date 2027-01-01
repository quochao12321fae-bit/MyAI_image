package com.example.ui.components

import kotlin.math.*
import kotlin.random.Random

internal fun smoothPhase(x: Float, start: Float, end: Float): Float {
    val u = ((x - start) / (end - start)).coerceIn(0f, 1f)
    return u * u * (3f - 2f * u)
}

internal class Galaxy {
    companion object { const val WAVE_SECONDS = 3.4f }
    var collapse = 0f
        private set
    class Planet(val id: Int, val orbit: Float, val phase: Float, val size: Float, val ring: Boolean) {
        var x = 0f
        var y = 0f
        var radius = 0f
        var originX = 0f
        var originY = 0f
        var brightness = 0f
        var lastBurst = -10f
    }
    data class Burst(val x: Float, val y: Float, val id: Int, val start: Float) {
        fun age(t: Float) = ((t - start) / WAVE_SECONDS).coerceIn(0f, 1f)
        fun front(t: Float, span: Float): Float {
            val u = age(t)
            return span * u * (2f - u)
        }
    }
    // Sun, Mercury, Venus, Earth, Mars, Jupiter, Saturn, Uranus, Neptune.
    val planets = listOf(
        Planet(0, 0f, 0f, 19f, false),
        Planet(1, .18f, 3.25f, 3.4f, false),
        Planet(2, .26f, .15f, 6f, false),
        Planet(3, .35f, 1.85f, 7.4f, false),
        Planet(4, .44f, 4.45f, 5f, false),
        Planet(5, .60f, 2.82f, 15.5f, false),
        Planet(6, .76f, 5.92f, 13f, true),
        Planet(7, .88f, 3.99f, 8.5f, true),
        Planet(8, 1f, .94f, 8f, false)
    )
    val bursts = ArrayDeque<Burst>(9)
    var axis = 0f
    var minor = 0f
    var midY = 0f
    var returnAt = -10f
    fun recovery(t: Float) = smoothPhase(t - returnAt, .22f, 3.8f)
    private val random = Random(743)
    // Fixed polar samples give the disk depth without flickering between frames.
    class Dust(rng: Random, index: Int) {
        val distance = rng.nextFloat().pow(.8f)
        val angle = index % 2 * PI.toFloat() + 2.9f * ln(.09f + distance) +
            (rng.nextFloat() + rng.nextFloat() - 1f) * .85f
        val scatter = (rng.nextFloat() - .5f) * .13f
        val size = .22f + rng.nextFloat().pow(5) * 1.05f
        val scatterX = rng.nextFloat() - .5f
        val scatterY = rng.nextFloat() - .5f
    }
    val dust = List(1750) { Dust(random, it) }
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

    fun frame(t: Float, width: Float, height: Float, surface: Float, dp: Float, finale: Float = 0f) {
        collapse = finale.coerceIn(0f, 1f)
        // Expire old waves before releasing recovered bodies after a paused frame.
        if (recovery(t) >= 1f) bursts.clear()
        val depth = max(height - surface, min(height * .58f, width))
        axis = min(width * .435f, depth * 1.45f)
        minor = min(axis * .68f, depth * .35f)
        // Keep the orbits independent of water level, clear of the central wordmark.
        midY = height * (.68f - .18f * smoothPhase(collapse, .08f, .65f))
        span = axis * 1.23f
        val scale = min(axis / 174f, minor / 86f)
        if (collapse > 0f) bursts.clear()
        for (p in planets) {
            val pull = if (p.id == 0) smoothPhase(collapse, .02f, .15f)
                else smoothPhase(collapse, .12f + .08f * p.orbit, .52f + .23f * p.orbit)
            val angle = p.phase + t * .042f + .09f * sin(t * .19f + p.id) + pull * pull * 8f
            p.radius = p.size * scale * (1f - pull * pull)
            p.x = width * .5f + axis * p.orbit * (1f - pull) * cos(angle)
            p.y = midY + minor * p.orbit * (1f - pull) * sin(angle)
            if (p.lastBurst >= 0f && (recovery(t) >= 1f || collapse > 0f)) p.lastBurst = -10f
            val r = if (p.lastBurst < 0f) 1f else recovery(t)
            p.brightness = smoothPhase(r, .58f, 1f) * (1f - pull)
            p.radius *= .18f + .82f * smoothPhase(r, .52f, 1f)
        }
        // Only waves present at frame start can propagate this frame.
        for (i in bursts.indices) {
            val b = bursts[i]
            for (p in planets) {
                if (p.lastBurst < 0f && hypot(p.x - b.x, p.y - b.y) <= b.front(t, span) + p.radius)
                    explode(p, t)
            }
        }
        while (bursts.isNotEmpty() && bursts.first().age(t) >= 1f) bursts.removeFirst()
    }

    private fun explode(p: Planet, t: Float) {
        p.lastBurst = t
        p.brightness = 0f
        p.originX = p.x
        p.originY = p.y
        returnAt = t + WAVE_SECONDS
        bursts.addLast(Burst(p.x, p.y, p.id, t))
    }

    fun touch(x: Float, y: Float, t: Float, dp: Float) {
        if (collapse > 0f) return
        val hit = planets.filter { it.lastBurst < 0f && it.brightness > .2f }
            .minByOrNull { hypot(it.x - x, it.y - y) } ?: return
        if (hypot(hit.x - x, hit.y - y) <= max(22f * dp, hit.radius * if (hit.ring) 2f else 1f))
            explode(hit, t)
    }
}
