package com.example.datalocal

import com.example.modelcatalog.ModelCatalogRegistry
import com.example.ui.screens.relatedLoraCheckpoint
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RelatedLoraTest {
    @Test fun onlyFixedVariantsOfferACheckpointSwitch() {
        with(ModelCatalogRegistry) {
            assertEquals(AbsoluteLoras.MODEL, relatedLoraCheckpoint(ID_ABSOLUTE_REALITY_NPU))
            assertEquals(AbsoluteLoras.MODEL, relatedLoraCheckpoint(ID_ABSOLUTE_REALITY_CPU))
            assertEquals(CyberXlLoras.MODEL, relatedLoraCheckpoint(ID_CYBER_REALISTIC_V10))
            assertEquals(CyberXlLoras.MODEL, relatedLoraCheckpoint(ID_CYBER_REALISTIC_V10_DMD2))
            assertNull(relatedLoraCheckpoint(ID_ABSOLUTE_LORA))
            assertNull(relatedLoraCheckpoint(ID_CYBER_XL_LORA))
            assertNull(relatedLoraCheckpoint("qwen_image_2_1_turbo"))
        }
    }

    @Test fun previewSeparatesFamiliesWithoutInstallingCheckpointsOrEnablingFiles() {
        val root = Files.createTempDirectory("preview").toFile()
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val xl = CyberXlLoras.byFile.keys.first()
            val sd = AbsoluteLoras.byFile.keys.first()
            for (name in listOf(xl, sd, "other.safetensors", "$sd.part")) {
                File(shared, name).writeBytes(ByteArray(512))
            }
            for ((id, name) in listOf(CyberXlLoras.MODEL to xl, AbsoluteLoras.MODEL to sd)) {
                val dir = File(root, id)
                val repo = DitLoraRepository(dir)
                assertEquals(listOf(name), repo.downloadedCheckpointFiles())
                assertFalse(dir.exists())
                assertTrue(repo.quickList().isEmpty())
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
