package com.example.ai

import org.junit.Assert.*
import org.junit.Test

class RequestConstraintPolicyTest {
    @Test fun preserveCodesAcrossLanguages() {
        for (prompt in listOf("Giữ nguyên logo 53AAB", "保持不变 logo 53AAB", "Keep original logo 53AAB unchanged")) {
            val intake = RequestConstraintPolicy.inspect(prompt, 1)
            assertTrue(intake.preserveExact)
            assertTrue(intake.exactTypography)
            assertTrue(intake.literalTokens.contains("53AAB"))
            assertTrue(RequestConstraintPolicy.missingLiterals(intake, "new text").contains("53AAB"))
        }
    }

    @Test fun neverSendUnrequestedQuery() {
        val prompt = RequestConstraintPolicy.inspect("Draw the latest phone advertisement", 0)
        assertNull(prompt.webSearchQuery)
        assertTrue(prompt.notices.isNotEmpty())
        assertNotNull(RequestConstraintPolicy.inspect("Hãy tìm trên internet thông số Galaxy mới nhất", 0).webSearchQuery)
    }

    @Test fun doNotInventImageObservations() {
        val intake = RequestConstraintPolicy.inspect("A red car", 2)
        assertTrue(intake.literalTokens.isEmpty())
        assertFalse(intake.preserveExact)
        assertTrue(intake.notices.isEmpty())
    }
}
