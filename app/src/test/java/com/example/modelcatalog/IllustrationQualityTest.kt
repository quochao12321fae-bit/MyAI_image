package com.example.modelcatalog

import org.junit.Assert.*
import org.junit.Test

class IllustrationQualityTest {
    @Test fun presetsStayInsideEachModelContract() {
        for (id in listOf(ModelCatalogRegistry.ID_ILLUSTRIOUS_V17, ModelCatalogRegistry.ID_ILLUSTRIOUS_V16, ModelCatalogRegistry.ID_ILLUSTRIOUS_V16_DMD2)) {
            val spec = requireNotNull(ModelCatalogRegistry.findById(id)).parameterSpec
            val choices = illustrationPresets(id)
            assertEquals(listOf("Nhanh", "Cân bằng", "Chi tiết"), choices.map { it.mode })
            assertTrue(choices.zipWithNext().all { (a, b) -> a.steps < b.steps })
            for (choice in choices) {
                assertTrue(choice.steps in spec.minSteps..spec.maxSteps)
                assertTrue(choice.cfg in spec.minGuidanceScale..spec.maxGuidanceScale)
                assertTrue(choice.sampler in spec.supportedSamplers)
                if (id == ModelCatalogRegistry.ID_ILLUSTRIOUS_V16_DMD2) assertEquals(1f, choice.cfg, 0f)
            }
        }
        assertTrue(illustrationPresets("qwen_image_2_1").isEmpty())
    }
}
