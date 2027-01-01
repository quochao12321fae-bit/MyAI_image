package com.example.ui.components

import org.junit.Assert.*
import org.junit.Test

class GalaxyTest {
    @Test fun nearbyTouchBurstsOnceThenStarReturns() {
        val field = Galaxy()
        field.frame(0f, 400f, 800f, 740f, 1f)
        val star = field.stars.first { it.brightness > 0.2f }
        field.touch(star.x, 200f, 0f, 1f)
        assertTrue(field.bursts.isEmpty())
        field.touch(star.x + 2f, star.y, 0f, 1f)
        assertEquals(1, field.bursts.size)
        field.frame(0.1f, 400f, 800f, 740f, 1f)
        assertEquals(0f, star.brightness, 0f)
        field.frame(1.5f, 400f, 800f, 740f, 1f)
        assertTrue(field.bursts.isEmpty())
        assertTrue(star.brightness > 0f)
    }

    @Test fun burstCountIsBoundedDuringRepeatedTouches() {
        val field = Galaxy()
        field.frame(2f, 400f, 800f, 0f, 1f)
        field.stars.forEach { field.touch(it.x, it.y, 2f, 1f) }
        assertEquals(4, field.bursts.size)
    }
}
