package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class GenerationPercentTest {
    @Test fun tracksSamplerAndWaitsForSuccess() {
        assertEquals(0, generationPercent(Float.NaN))
        assertEquals(0, generationPercent(-.1f))
        assertEquals(25, generationPercent(2f / 8))
        assertEquals(99, generationPercent(1f))
    }

    @Test fun sunStaysAtCenterThroughoutCollapse() {
        val sky = Galaxy()
        for (phase in listOf(0f, .25f, .9f)) {
            sky.frame(phase, 400f, 800f, 724f, 1f, phase)
            assertEquals(400f, sky.midY, .001f)
            assertEquals(200f, sky.planets.first().x, .001f)
        }
    }
}
