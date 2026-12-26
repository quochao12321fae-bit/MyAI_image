package com.example.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeAllocationFailureDetectionTest {
    @Test
    fun recognizesNativeAllocationFailureMessages() {
        assertTrue(isNativeAllocationFailure(IllegalStateException("std::bad_alloc")))
        assertTrue(isNativeAllocationFailure(IllegalStateException("failed to allocate native buffer")))
        assertTrue(isNativeAllocationFailure(IllegalStateException("allocation failed")))
    }

    @Test
    fun recognizesNestedNativeAllocationFailureMessages() {
        assertTrue(
            isNativeAllocationFailure(
                IllegalStateException("inference failed", RuntimeException("bad_alloc"))
            )
        )
    }

    @Test
    fun doesNotClassifyUnrelatedErrorsAsMemoryFailures() {
        assertFalse(isNativeAllocationFailure(IllegalStateException("invalid prompt")))
        assertFalse(isNativeAllocationFailure(IllegalStateException("unsupported sampler")))
    }
}
