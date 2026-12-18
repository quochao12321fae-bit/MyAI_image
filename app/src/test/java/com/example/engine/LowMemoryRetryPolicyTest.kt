package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LowMemoryRetryPolicyTest {
    @Test
    fun sd15CpuRetryReducesResolutionStepsAndCfg() {
        val retry = requireNotNull(lowMemoryRetryParameters("sd15cpu", 768, 512, 20, 7.0f))
        assertEquals(384, retry.width)
        assertEquals(256, retry.height)
        assertEquals(1.5f, retry.width.toFloat() / retry.height.toFloat(), 0.01f)
        assertEquals(8, retry.steps)
        assertEquals(1.0f, retry.guidanceScale)
    }

    @Test
    fun alreadySmallSd15StillDropsCfgBatchAndSteps() {
        val retry = requireNotNull(lowMemoryRetryParameters("sd15cpu", 256, 256, 10, 6.5f))
        assertEquals(256, retry.width)
        assertEquals(256, retry.height)
        assertEquals(8, retry.steps)
        assertEquals(1.0f, retry.guidanceScale)
    }

    @Test
    fun nonMnnBackendsNeverUseTheSd15Fallback() {
        assertNull(lowMemoryRetryParameters("sd15npu", 768, 512, 20, 7f))
        assertNull(lowMemoryRetryParameters("klein", 1024, 1024, 4, 1f))
    }

    @Test
    fun retryIsSkippedAtTheFallbackLimits() {
        assertNull(lowMemoryRetryParameters("sd15cpu", 256, 256, 8, 1f))
    }

    @Test
    fun allocationFailureDetectionLooksAtNestedMessages() {
        assertTrue(isNativeAllocationFailure(IllegalStateException("std::bad_alloc")))
        assertTrue(isNativeAllocationFailure(IllegalStateException("failed", RuntimeException("bad_alloc"))))
        assertFalse(isNativeAllocationFailure(IllegalStateException("invalid prompt")))
    }
}
