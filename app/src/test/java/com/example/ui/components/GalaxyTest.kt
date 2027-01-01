package com.example.ui.components

import org.junit.Assert.*
import org.junit.Test

class GalaxyTest {
    @Test fun nearbyTouchBurstsOnceThenPlanetReturns() {
        val field = Galaxy()
        field.frame(0f, 400f, 800f, 740f, 1f)
        val star = field.planets.first { it.brightness > 0.2f }
        field.touch(star.x, 200f, 0f, 1f)
        assertTrue(field.bursts.isEmpty())
        field.touch(star.x + 2f, star.y, 0f, 1f)
        assertEquals(1, field.bursts.size)
        field.frame(0.1f, 400f, 800f, 740f, 1f)
        assertEquals(0f, star.brightness, 0f)
        for (i in 2..13) field.frame(i * .1f, 400f, 800f, 740f, 1f)
        assertTrue(field.planets.all { it.lastBurst >= 0f })
        assertTrue(field.planets.any { it.lastBurst > 0f })
        assertTrue(field.planets.all { it.brightness == 0f })
        field.frame(4f, 400f, 800f, 740f, 1f)
        assertTrue(field.planets.all { it.brightness > .999f })
        assertTrue(field.bursts.isEmpty())
        assertTrue(star.brightness > 0f)
    }

    @Test fun ringHitCreatesWideTravelingWaveThatDecays() {
        val field = Galaxy()
        field.frame(0f, 400f, 800f, 100f, 1f)
        val p = field.planets.first { it.ring }
        field.touch(p.x + p.radius * 1.6f, p.y, 0f, 1f)
        val b = field.bursts.single()
        val wave = b.front(.35f, field.span)
        assertTrue(wave > 100f)
        assertTrue(field.displacement(b.x + wave + 14f, b.y, .35f, 1f) > 0f)
        for (i in 1..30) field.frame(i * .1f, 400f, 800f, 100f, 1f)
        assertTrue(field.bursts.isEmpty())
        assertEquals(0f, field.displacement(b.x + wave, b.y, 1.6f, 1f), 0f)
    }

    @Test fun burstCountIsBoundedDuringRepeatedTouches() {
        val field = Galaxy()
        field.frame(2f, 400f, 800f, 0f, 1f)
        field.planets.forEach { field.touch(it.x, it.y, 2f, 1f) }
        field.planets.forEach { field.touch(it.x, it.y, 2f, 1f) }
        assertEquals(9, field.bursts.size)
        assertEquals(9, field.bursts.map { it.id }.distinct().size)
    }
}
