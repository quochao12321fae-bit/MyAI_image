package com.example.engine

import com.example.modelcatalog.ModelTaskCapability.*
import org.junit.Assert.*
import org.junit.Test

class ReferenceEditPlanTest {
    private val base = "qwen_image_2_1"
    private val turbo = "qwen_image_2_1_turbo"

    @Test fun ordinaryAndMultiReferenceKeepFullSchedules() {
        assertNull(qwenEditPlan(base, IMAGE_TO_IMAGE, false, false, .4f).denoise)
        assertFalse(qwenEditPlan(base, MULTI_REFERENCE, false, true, .4f).useLayout)
        assertNull(qwenEditPlan(turbo, IMAGE_TO_IMAGE, false, true, .4f).denoise)
    }

    @Test fun layoutIsOptInAndOnlyForSingleBaseEdits() {
        val plan = qwenEditPlan(base, IMAGE_TO_IMAGE, false, true, .4f)
        assertTrue(plan.useLayout)
        assertEquals(.4f, requireNotNull(plan.denoise), .0001f)
        assertEquals(15, expectedNativeSamplingStepCount(35, plan.denoise))
        assertFalse(qwenEditPlan(base, IMAGE_TO_IMAGE, true, true, .4f).allowLayout)
    }

    @Test fun stockTurboMaskRetainsEightStepsAndAcceleratorUsesOutputMask() {
        val stock = qwenEditPlan(turbo, INPAINT_MASK, false, false, .4f)
        assertTrue(stock.fullMaskSchedule)
        assertEquals(8, expectedNativeSamplingStepCount(8, stock.denoise))
        assertNull(qwenEditPlan(base, INPAINT_MASK, true, false, .4f).denoise)
        assertEquals(.4f, requireNotNull(qwenEditPlan(base, INPAINT_MASK, false, false, .4f).denoise), 0f)
    }
}
