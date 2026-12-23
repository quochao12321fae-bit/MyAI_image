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
    fun sd15SupportsCustomPortraitAndLandscapeDimensionsWithinItsCatalogLimit() {
        val sd15 = requireNotNull(ModelCatalogRegistry.allModels.firstOrNull { it.localDreamBackendType == "sd15cpu" })
        assertTrue(GenerationResolutionPolicy.supportsCustomDimensions(sd15))
        assertFalse(GenerationResolutionPolicy.supportsHighResolution(sd15))
        assertEquals(768, GenerationResolutionPolicy.maxDimension(sd15))
        assertNull(GenerationResolutionPolicy.validate(sd15, 768, 768))
        assertNull(GenerationResolutionPolicy.validate(sd15, 512, 768))
        assertNull(GenerationResolutionPolicy.validate(sd15, 768, 512))
        assertNotNull(GenerationResolutionPolicy.validate(sd15, 776, 768))
        assertNotNull(GenerationResolutionPolicy.validate(sd15, 800, 768))
        assertFalse(GenerationResolutionPolicy.presets(sd15).any { maxOf(it.first, it.second) > 768 })
    }

    @Test
    fun sdxlSupportsCustomDimensionsButDoesNotExposeDitHighResolutionPresets() {
        val sdxl = requireNotNull(ModelCatalogRegistry.allModels.firstOrNull { it.localDreamBackendType == "sdxl" })
        assertTrue(GenerationResolutionPolicy.supportsCustomDimensions(sdxl))
        assertFalse(GenerationResolutionPolicy.supportsHighResolution(sdxl))
        assertEquals(1024, GenerationResolutionPolicy.maxDimension(sdxl))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 1024, 1024))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 768, 1024))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 1024, 768))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 768, 768))
        assertNotNull(GenerationResolutionPolicy.validate(sdxl, 1032, 1024))
        assertNotNull(GenerationResolutionPolicy.validate(sdxl, 1024, 1032))
        assertFalse(GenerationResolutionPolicy.presets(sdxl).any { maxOf(it.first, it.second) > 1024 })
    }
}
