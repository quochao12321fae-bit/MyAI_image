package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LowMemoryRetryParametersTest {
    @Test
    fun ditRetryReducesPortraitResolutionWithoutChangingAspectRatioOrRecipe() {
        val retry = lowMemoryRetryParameters(
            backendType = "qwen21",
            width = 1536,
            height = 2048,
            steps = 20,
            guidanceScale = 1.0f
        )
        requireNotNull(retry)
        assertEquals(1152, retry.width)
        assertEquals(1536, retry.height)
        assertEquals(20, retry.steps)
        assertEquals(1.0f, retry.guidanceScale, 0.0001f)
        assertEquals(0.75, retry.width.toDouble() / retry.height.toDouble(), 0.0001)
        assertEquals(0, retry.width % 8)
        assertEquals(0, retry.height % 8)
    }

    @Test
    fun turboRetryKeepsItsFixedEightStepCfgOneRecipe() {
        val retry = lowMemoryRetryParameters(
            backendType = "qwen21",
            width = 2048,
            height = 2048,
            steps = 8,
            guidanceScale = 1.0f
        )
        requireNotNull(retry)
        assertEquals(1536, retry.width)
        assertEquals(1536, retry.height)
        assertEquals(8, retry.steps)
        assertEquals(1.0f, retry.guidanceScale, 0.0001f)
    }

    @Test
    fun ditAtOneKDoesNotScheduleAnUnnecessaryRetry() {
        assertNull(
            lowMemoryRetryParameters(
                backendType = "klein",
                width = 1024,
                height = 768,
                steps = 16,
                guidanceScale = 1.0f
            )
        )
    }

    @Test
    fun sd15RetryRetainsItsExistingFallbackBehavior() {
        val retry = lowMemoryRetryParameters("sd15cpu", 1024, 768, 20, 7.0f)
        requireNotNull(retry)
        assertTrue(retry.width <= 384)
        assertTrue(retry.height <= 384)
        assertEquals(8, retry.steps)
        assertEquals(1.0f, retry.guidanceScale, 0.0001f)
    }
}
