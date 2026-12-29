package com.example.modelcatalog

import org.junit.Assert.*
import org.junit.Test

class OpenModelProfileTest {
    @Test fun arbitraryCheckpointSurvivesRestartWithoutCatalogMarker() {
        val profile = OpenModelProfile(name = "New model", parts = mapOf(
            OpenSlot.FULL to OpenPart("../../weights.bin", 9000000000L),
            OpenSlot.VAE to OpenPart("my vae", 222L)))
        val restored = CustomDitModelImporter.restore(profile.encode()).getOrThrow()
        assertEquals(profile.id, restored.id)
        assertEquals("customcpu", restored.localDreamBackendType)
        assertNull(restored.ditMarkerFileName)
        assertEquals(9000000222L, restored.downloadSizeBytes)
        assertEquals(setOf("checkpoint.safetensors","vae.safetensors"), restored.requiredWeightFiles.map { it.fileName }.toSet())
        assertEquals("custom", profile.copy(htp = true).spec().localDreamBackendType)
        assertTrue(CustomDitModelImporter.restore(profile.encode().replace(profile.id, "../bad")).isFailure)
    }

    @Test fun recognizeComponentsWithoutExactPackageNames() {
        assertEquals(OpenSlot.FULL, OpenSlot.detect("dit.bin", "first_stage_model.encoder.conv_in.weight"))
        assertEquals(OpenSlot.VAE, OpenSlot.detect("model", "decoder.conv_in.weight"))
        assertEquals(OpenSlot.DIT, OpenSlot.detect("model", "double_blocks.0.img_attn"))
        assertEquals(OpenSlot.LLM, OpenSlot.detect("encoder", "GGUF token_embd.weight"))
        assertEquals(OpenSlot.T5, OpenSlot.detect("encoder", "encoder.block.0.layer.0"))
        assertEquals(OpenSlot.CLIP_G, OpenSlot.detect("clip_g.gguf", "text_model.encoder.layers."))
        assertNull(OpenSlot.detect("unknown.bin", ""))
    }
}
