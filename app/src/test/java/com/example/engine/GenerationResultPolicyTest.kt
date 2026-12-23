package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationResultPolicyTest {
    @Test
    fun retryFailureKeepsPreviousSuccessfulOutput() {
        val failedRetry = Result.failure<String>(IllegalStateException("retry failed"))
        val result = retainLastSuccessfulGeneration(failedRetry, "first image")

        assertTrue(result.isSuccess)
        assertEquals("first image", result.getOrNull())
    }

    @Test
    fun firstAttemptFailureRemainsAFailureWhenNoOutputExists() {
        val initialFailure = Result.failure<String>(IllegalStateException("inference failed"))
        val result = retainLastSuccessfulGeneration(initialFailure, null)

        assertTrue(result.isFailure)
        assertEquals("inference failed", result.exceptionOrNull()?.message)
    }

    @Test
    fun successfulRetryReplacesPreviousSuccessfulOutput() {
        val successfulRetry = Result.success("second image")
        val result = retainLastSuccessfulGeneration(successfulRetry, "first image")

        assertTrue(result.isSuccess)
        assertEquals("second image", result.getOrNull())
        assertFalse(result.getOrNull() == "first image")
    }
}
