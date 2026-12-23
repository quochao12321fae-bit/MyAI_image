package com.example.modelcatalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelComponentCatalogTest {
    @Test
    fun `architecture mapping covers every current DiT family`() {
        val models = ModelCatalogRegistry.allModels
        val zImage = models.first { it.id == ModelCatalogRegistry.ID_Z_IMAGE_TURBO }
        val qwen = models.first { it.id == ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO }
        val klein = models.first { it.id == ModelCatalogRegistry.ID_FLUX2_KLEIN_4B }
        val krea = models.first { it.id == ModelCatalogRegistry.ID_KREA_2_TURBO }

        assertEquals(ModelComponentArchitecture.Z_IMAGE, ModelComponentCatalog.architectureFor(zImage))
        assertEquals(ModelComponentArchitecture.QWEN_IMAGE_2_1, ModelComponentCatalog.architectureFor(qwen))
        assertEquals(ModelComponentArchitecture.FLUX_DIT, ModelComponentCatalog.architectureFor(klein))
        assertEquals(ModelComponentArchitecture.KREA_2_TURBO, ModelComponentCatalog.architectureFor(krea))
    }

    @Test
    fun `Qwen and Krea expose vision encoder as architecture-specific optional slot`() {
        val qwen = ModelCatalogRegistry.allModels.first { it.id == ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO }
        val krea = ModelCatalogRegistry.allModels.first { it.id == ModelCatalogRegistry.ID_KREA_2_TURBO }

        assertTrue(ModelComponentCatalog.slotsFor(qwen).any {
            it.slot == ModelComponentSlot.VISION_ENCODER && !it.required
        })
        assertTrue(ModelComponentCatalog.slotsFor(krea).any {
            it.slot == ModelComponentSlot.VISION_ENCODER && !it.required
        })
    }

    @Test
    fun `SDXL has two text encoder slots and unsupported backends have no generic slots`() {
        val sdxl = ModelCatalogRegistry.allModels.first { it.localDreamBackendType == "sdxl" }
        val unsupported = ModelCatalogRegistry.allModels.first { it.localDreamBackendType == "anima" }
        val sdxlSlots = ModelComponentCatalog.slotsFor(sdxl).map { it.slot }

        assertTrue(sdxlSlots.contains(ModelComponentSlot.TEXT_ENCODER_PRIMARY))
        assertTrue(sdxlSlots.contains(ModelComponentSlot.TEXT_ENCODER_SECONDARY))
        assertFalse(ModelComponentCatalog.slotsFor(unsupported).isNotEmpty())
    }

    @Test
    fun `LoRA is optional and every slot carries an architecture warning`() {
        val model = ModelCatalogRegistry.allModels.first { it.id == ModelCatalogRegistry.ID_Z_IMAGE_TURBO }
        val slots = ModelComponentCatalog.slotsFor(model)

        assertTrue(slots.first { it.slot == ModelComponentSlot.LORA_ADAPTER }.required.not())
        assertTrue(slots.all { it.compatibilityWarning.isNotBlank() })
    }
}
