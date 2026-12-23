package com.example.modelcatalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun `DiT vision encoder slot exists only when model package contains the file`() {
        val models = ModelCatalogRegistry.allModels
        val qwen = models.first { it.id == ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO }
        val krea = models.first { it.id == ModelCatalogRegistry.ID_KREA_2_TURBO }
        val klein = models.first { it.id == ModelCatalogRegistry.ID_FLUX2_KLEIN_4B }

        assertTrue(ModelComponentCatalog.slotsFor(qwen).any { it.slot == ModelComponentSlot.VISION_ENCODER && it.required })
        assertTrue(ModelComponentCatalog.slotsFor(krea).any { it.slot == ModelComponentSlot.VISION_ENCODER && it.required })
        assertFalse(ModelComponentCatalog.slotsFor(klein).any { it.slot == ModelComponentSlot.VISION_ENCODER })
    }

    @Test
    fun `SDXL exposes both text encoders and separate embedding files`() {
        val sdxl = ModelCatalogRegistry.allModels.first { it.localDreamBackendType == "sdxl" }
        val slots = ModelComponentCatalog.slotsFor(sdxl).map { it.slot }

        assertTrue(slots.contains(ModelComponentSlot.TEXT_ENCODER_PRIMARY))
        assertTrue(slots.contains(ModelComponentSlot.TEXT_ENCODER_SECONDARY))
        assertTrue(slots.contains(ModelComponentSlot.POSITION_EMBEDDINGS_SECONDARY))
        assertTrue(slots.contains(ModelComponentSlot.TOKEN_EMBEDDINGS_SECONDARY))
    }

    @Test
    fun `every advertised slot maps to exactly one required backend file`() {
        ModelCatalogRegistry.allModels.forEach { model ->
            ModelComponentCatalog.slotsFor(model).forEach { spec ->
                assertNotNull(model.displayName + " / " + spec.slot, ModelComponentCatalog.targetFileName(model, spec.slot))
            }
        }
    }

    @Test
    fun `DiT transformer replacement follows the model package selected by catalog`() {
        val models = ModelCatalogRegistry.allModels
        val zImage = models.first { it.id == ModelCatalogRegistry.ID_Z_IMAGE_TURBO }
        val qwen = models.first { it.id == ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO }

        assertEquals(
            zImage.requiredWeightFiles.single { it.fileName.startsWith("dit") }.fileName,
            ModelComponentCatalog.targetFileName(zImage, ModelComponentSlot.DIFFUSION_CORE)
        )
        assertEquals(
            qwen.requiredWeightFiles.single { it.fileName.startsWith("dit") }.fileName,
            ModelComponentCatalog.targetFileName(qwen, ModelComponentSlot.DIFFUSION_CORE)
        )
    }
}
