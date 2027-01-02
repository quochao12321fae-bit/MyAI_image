package com.example.engine

import com.example.modelcatalog.ModelTaskCapability.*
import org.junit.Assert.*
import org.junit.Test

class SdxlEditPlanTest {
    @Test fun matchesQnnStartStepAndKeepsMaskExclusiveToInpainting() {
        val image = sdxlEditPlan(IMAGE_TO_IMAGE, 1, .65f, 20)
        assertEquals(13, image.steps)
        assertFalse(image.masked)
        val mask = sdxlEditPlan(INPAINT_MASK, 1, .5f, 20)
        assertEquals(10, mask.steps)
        assertTrue(mask.masked)
        assertEquals(1, sdxlEditPlan(IMAGE_TO_IMAGE, 1, .1f, 1).steps)
    }
    @Test fun rejectsMissingOrAmbiguousSources() {
        for (mode in listOf(IMAGE_TO_IMAGE, INPAINT_MASK)) {
            for (n in listOf(0, 2)) assertTrue(runCatching { sdxlEditPlan(mode, n, .6f, 20) }.isFailure)
            assertTrue(runCatching { sdxlEditPlan(mode, 1, Float.NaN, 20) }.isFailure)
        }
    }
}
