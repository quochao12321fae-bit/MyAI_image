package com.example.engine

import com.example.datalocal.DitLoraIdentity
import com.example.datalocal.ManagedDitLora
import org.junit.Assert.*
import org.junit.Test

class EditLoraScaleTest {
    private fun adapter(file: String, weight: Float = 1f) = ManagedDitLora(file, true, weight, 1L)

    @Test fun editScaleDoesNotRewriteSavedWeights() {
        val active = listOf(adapter("style.safetensors", .8f), adapter("skin.safetensors", 1.9f))
        for (model in listOf("qwen_image_2_1", "qwen_image_2_1_turbo", "flux2_klein_9b", "flux3_image_klein", "krea_2_turbo")) {
            assertEquals(listOf(1f, 2f), scaledEditLoras(model, active, 1.25f).map { it.strength })
            assertEquals(.6f, scaledEditLoras(model, active, .75f).first().strength, .001f)
            assertSame(active, scaledEditLoras(model, active, 1f))
            assertEquals(.8f, active.first().strength, 0f)
        }
    }

    @Test fun fixedAdaptersAndSchedulesStayLocked() {
        val fixed = listOf(adapter(DitLoraIdentity.MIRA_OMNI), adapter(DitLoraIdentity.OMNI_V02_BASE),
            adapter("speed").copy(turboStepCount = 8))
        assertEquals(fixed, scaledEditLoras("qwen_image_2_1", fixed, .75f))
        val pair = listOf(adapter(DitLoraIdentity.QUALITY), adapter(DitLoraIdentity.ID))
        assertEquals(1f, scaledEditLoras("qwen_image_2_1_turbo", pair, 1.25f).first().strength, 0f)
    }
}
