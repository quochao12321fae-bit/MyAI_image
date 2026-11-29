package com.example.ai

import org.junit.Assert.*
import org.junit.Test

class ImagePromptRoutingPolicyTest {
    @Test fun directTextSkipsExtraServices() {
        val route = ImagePromptRoutingPolicy.choose(ImagePromptRoutingMode.DIRECT, false)
        assertFalse(route.runVlm)
        assertFalse(route.allowAutomaticWebResearch)
        assertFalse(route.appendDefaultNegativePrompt)
        assertFalse(route.applyOptionalAppKeywordFilter)
        assertFalse(route.requireReferenceReview)
    }
    @Test fun directWithReferenceStillNeedsFileReview() {
        val route = ImagePromptRoutingPolicy.choose(ImagePromptRoutingMode.DIRECT, true)
        assertTrue(route.requireReferenceReview)
        assertFalse(route.runVlm)
    }
    @Test fun analysisModeEnablesModelAnalysis() {
        val route = ImagePromptRoutingPolicy.choose(ImagePromptRoutingMode.ANALYZE, true)
        assertTrue(route.runVlm)
        assertTrue(route.allowAutomaticWebResearch)
        assertTrue(route.requireReferenceReview)
    }
}
