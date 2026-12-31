package com.example.ui.components

import org.junit.Assert.assertTrue
import org.junit.Test

class WaterLevelTest {
    @Test fun delayedFramesAndSamplerRetriesNeverJumpOrFinishEarly() {
        val fill = WaterLevel()
        for (sample in listOf(0f, 0.25f, 0.75f, 0f, Float.NaN, 1f)) {
            repeat(240) { frame ->
                val before = fill.value
                fill.advance(if (frame == 0) 8f else 1f / 30f, sample)
                assertTrue(fill.value >= before && fill.value - before <= 0.01801f)
                assertTrue(fill.value <= 0.96f)
            }
        }
        assertTrue(fill.value > 0.95f)
    }
}
