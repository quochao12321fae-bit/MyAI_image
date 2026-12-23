package com.example.modelcatalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationResolutionPolicyTest {
    private val qwen = requireNotNull(ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_QWEN_IMAGE_2_1))

    @Test
    fun qwenSupportsPortraitAndLandscapePresetsUpToItsCataloguedTwoKEdge() {
        assertEquals(2048, GenerationResolutionPolicy.maxDimension(qwen))
        assertTrue(GenerationResolutionPolicy.presets(qwen).contains(1536 to 2048))
        assertTrue(GenerationResolutionPolicy.presets(qwen).contains(2048 to 1536))
        assertTrue(GenerationResolutionPolicy.presets(qwen).contains(1152 to 2048))
        assertNull(GenerationResolutionPolicy.validate(qwen, 1536, 2048))
        assertNull(GenerationResolutionPolicy.validate(qwen, 1152, 2048))
    }

    @Test
    fun ditCustomDimensionsMustBeEightAlignedAndWithinModelPixelBudget() {
        assertNotNull(GenerationResolutionPolicy.validate(qwen, 1150, 2048))
        assertNotNull(GenerationResolutionPolicy.validate(qwen, 2056, 1024))
        assertNull(GenerationResolutionPolicy.validate(qwen, 1360, 2040))
    }

    @Test
    fun nonDitEngineKeepsItsLegacy1024BoundWhilePromptValidationCanRequireCatalogPresets() {
        val sdLike = qwen.copy(
            localDreamBackendType = "sdxlmnn",
            parameterSpec = qwen.parameterSpec.copy(
                supportedResolutions = listOf(1024 to 1024, 768 to 1024, 1024 to 768)
            )
        )
        assertFalse(GenerationResolutionPolicy.supportsCustomDimensions(sdLike))
        assertEquals(1024, GenerationResolutionPolicy.maxDimension(sdLike))

        // A default size clamped by the app-wide 768px cap remains valid for the
        // legacy engine path even though it is not one of the visible UI presets.
        assertNull(GenerationResolutionPolicy.validate(sdLike, 768, 768))
        assertNull(
            GenerationResolutionPolicy.validate(
                sdLike, 768, 1024, requireCatalogPreset = true
            )
        )
        assertNotNull(
            GenerationResolutionPolicy.validate(
                sdLike, 768, 768, requireCatalogPreset = true
            )
        )
    }
}
