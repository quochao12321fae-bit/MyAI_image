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
        assertEquals(2048, GenerationResolutionPolicy.maxSquareDimension(qwen))
        assertEquals("1:1", GenerationResolutionPolicy.normalizedAspectRatio(1024, 1024))
        assertEquals("3:4", GenerationResolutionPolicy.normalizedAspectRatio(768, 1024))
        assertEquals("4:3", GenerationResolutionPolicy.normalizedAspectRatio(1024, 768))
    }

    @Test
    fun ditCustomDimensionsMustBeEightAlignedAndWithinModelPixelBudget() {
        assertNotNull(GenerationResolutionPolicy.validate(qwen, 1150, 2048))
        assertNotNull(GenerationResolutionPolicy.validate(qwen, 2056, 1024))
        assertNull(GenerationResolutionPolicy.validate(qwen, 1360, 2040))
    }

    @Test
    fun everyDitModelExposesConsistentPortraitAndLandscapePresetsThroughTwoK() {
        val modelIds = listOf(
            ModelCatalogRegistry.ID_Z_IMAGE_TURBO,
            ModelCatalogRegistry.ID_FLUX2_KLEIN_4B,
            ModelCatalogRegistry.ID_FLUX2_KLEIN_9B,
            ModelCatalogRegistry.ID_FLUX3_IMAGE_KLEIN,
            ModelCatalogRegistry.ID_QWEN_IMAGE_2_1,
            ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO,
            ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_OMNI,
            ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_UNCENSORED_GGUF,
            ModelCatalogRegistry.ID_KREA_2_TURBO
        )
        val requiredOrientations = listOf(
            512 to 512, 512 to 768, 768 to 512, 768 to 768,
            1024 to 576, 576 to 1024, 680 to 1024, 1024 to 680,
            864 to 1536, 1536 to 864,
            1024 to 1536, 1536 to 1024,
            1152 to 1536, 1536 to 1152,
            1536 to 2048, 2048 to 1536,
            1152 to 2048, 2048 to 1152,
            1360 to 2040, 2040 to 1360
        )

        modelIds.forEach { id ->
            val model = requireNotNull(ModelCatalogRegistry.findById(id))
            val presets = GenerationResolutionPolicy.presets(model)
            assertEquals("Unexpected max edge for $id", 2048, GenerationResolutionPolicy.maxDimension(model))
            requiredOrientations.forEach { dimensions ->
                assertTrue("$id missing preset $dimensions", presets.contains(dimensions))
                assertNull("$id rejects preset $dimensions",
                    GenerationResolutionPolicy.validate(model, dimensions.first, dimensions.second))
            }
            presets.forEach { (width, height) ->
                assertEquals("$id width is not 8-aligned for $width×$height", 0, width % 8)
                assertEquals("$id height is not 8-aligned for $width×$height", 0, height % 8)
                assertTrue("$id exceeds its pixel budget at $width×$height",
                    width.toLong() * height.toLong() <= GenerationResolutionPolicy.maxPixelCount(model))
            }
        }
    }

    @Test
    fun sd15SupportsCustomPortraitAndLandscapeDimensionsWithinItsCatalogLimit() {
        val sd15 = requireNotNull(ModelCatalogRegistry.allModels.firstOrNull { it.localDreamBackendType == "sd15cpu" })
        assertTrue(GenerationResolutionPolicy.supportsCustomDimensions(sd15))
        assertFalse(GenerationResolutionPolicy.supportsHighResolution(sd15))
        assertEquals(768, GenerationResolutionPolicy.maxDimension(sd15))
        assertEquals(512L * 768L, GenerationResolutionPolicy.maxPixelCount(sd15))
        assertEquals(624, GenerationResolutionPolicy.maxSquareDimension(sd15))
        assertNull(GenerationResolutionPolicy.validate(sd15, 624, 624))
        assertNull(GenerationResolutionPolicy.validate(sd15, 512, 768))
        assertNull(GenerationResolutionPolicy.validate(sd15, 768, 512))
        assertNotNull(GenerationResolutionPolicy.validate(sd15, 640, 640))
        assertNotNull(GenerationResolutionPolicy.validate(sd15, 768, 768))
        assertNotNull(GenerationResolutionPolicy.validate(sd15, 776, 768))
        assertNotNull(GenerationResolutionPolicy.validate(sd15, 800, 768))
        assertTrue(GenerationResolutionPolicy.presets(sd15).contains(128 to 128))
        assertTrue(GenerationResolutionPolicy.presets(sd15).contains(256 to 256))
        assertFalse(GenerationResolutionPolicy.presets(sd15).any { maxOf(it.first, it.second) > 768 })
    }

    @Test
    fun sd15NpuOnlyExposesBaseResolutionUntilMyAiLoadsResolutionPatches() {
        val sd15Npu = requireNotNull(
            ModelCatalogRegistry.allModels.firstOrNull { it.localDreamBackendType == "sd15npu" }
        )
        assertFalse(GenerationResolutionPolicy.supportsCustomDimensions(sd15Npu))
        assertEquals(512, GenerationResolutionPolicy.maxDimension(sd15Npu))
        assertEquals(512L * 512L, GenerationResolutionPolicy.maxPixelCount(sd15Npu))
        assertEquals(listOf(512 to 512), GenerationResolutionPolicy.presets(sd15Npu))
        assertNull(GenerationResolutionPolicy.validate(sd15Npu, 512, 512))
        assertNotNull(GenerationResolutionPolicy.validate(sd15Npu, 512, 256))
    }

    @Test
    fun sdxlNpuAndMnnBothUseFixed1024LongEdgeWithCustomAspectRatio() {
        val sdxlNpu = requireNotNull(
            ModelCatalogRegistry.allModels.firstOrNull { it.localDreamBackendType == "sdxl" }
        )
        val sdxlMnn = sdxlNpu.copy(localDreamBackendType = "sdxlmnn")

        assertNull(GenerationResolutionPolicy.validate(sdxlNpu, 1024, 688))
        assertNotNull(GenerationResolutionPolicy.validate(sdxlNpu, 768, 768))
        assertNotNull(GenerationResolutionPolicy.validate(sdxlMnn, 768, 768))
        assertNull(GenerationResolutionPolicy.validate(sdxlMnn, 1024, 768))
        assertNull(GenerationResolutionPolicy.validate(sdxlMnn, 1024, 688))
        assertNotNull(GenerationResolutionPolicy.validate(sdxlMnn, 1032, 1024))
    }

    @Test
    fun sdxlSupportsCustomDimensionsButDoesNotExposeDitHighResolutionPresets() {
        val sdxl = requireNotNull(ModelCatalogRegistry.allModels.firstOrNull { it.localDreamBackendType == "sdxl" })
        assertTrue(GenerationResolutionPolicy.supportsCustomDimensions(sdxl))
        assertFalse(GenerationResolutionPolicy.supportsHighResolution(sdxl))
        assertEquals(1024, GenerationResolutionPolicy.maxDimension(sdxl))
        assertEquals(1024, GenerationResolutionPolicy.maxSquareDimension(sdxl))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 1024, 1024))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 768, 1024))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 1024, 768))
        assertNotNull(GenerationResolutionPolicy.validate(sdxl, 768, 768))
        assertNull(GenerationResolutionPolicy.validate(sdxl, 1024, 688))
        assertNotNull(GenerationResolutionPolicy.validate(sdxl, 1032, 1024))
        assertNotNull(GenerationResolutionPolicy.validate(sdxl, 1024, 1032))
        assertFalse(GenerationResolutionPolicy.presets(sdxl).any { maxOf(it.first, it.second) > 1024 })
    }
}
