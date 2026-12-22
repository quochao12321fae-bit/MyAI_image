package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class PromptTokenCountResponseTest {
    @Test
    fun dynamicMnnContextDoesNotBecomeAnInvalidTokenLimit() {
        val (count, limit) = parsePromptTokenCountResponse(
            """{"count": 88, "max_length": 0, "overflow_offset": -1}"""
        )

        assertEquals(88, count)
        assertNull(limit)
    }

    @Test
    fun fixedClipLimitIsPreserved() {
        val (count, limit) = parsePromptTokenCountResponse(
            """{"count": 24, "max_length": 77, "overflow_offset": -1}"""
        )

        assertEquals(24, count)
        assertEquals(77, limit)
    }

    @Test
    fun missingLimitUsesLegacyFixedClipDefault() {
        val (count, limit) = parsePromptTokenCountResponse("""{"count": 24}""")

        assertEquals(24, count)
        assertEquals(77, limit)
    }

    @Test
    fun negativeCountOrLimitIsRejected() {
        assertTrue(runCatching {
            parsePromptTokenCountResponse("""{"count": -1, "max_length": 77}""")
        }.isFailure)
        assertTrue(runCatching {
            parsePromptTokenCountResponse("""{"count": 10, "max_length": -1}""")
        }.isFailure)
    }
}
