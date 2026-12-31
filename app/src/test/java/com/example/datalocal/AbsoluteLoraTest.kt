package com.example.datalocal

import com.example.modelcatalog.ModelCatalogRegistry
import com.example.ui.screens.DIT_LORA_CATALOG
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AbsoluteLoraTest {
    @Test fun catalogAndCheckpointAreIsolated() {
        val model = requireNotNull(ModelCatalogRegistry.findById(AbsoluteLoras.MODEL))
        assertEquals("customhtponly", model.localDreamBackendType)
        assertEquals("checkpoint.safetensors", model.requiredWeightFiles.single().fileName)
        assertEquals(64, model.requiredWeightFiles.single().expectedSha256?.length)
        val entries = DIT_LORA_CATALOG.filter { AbsoluteLoras.MODEL in it.modelIds }
        assertEquals(25, entries.size)
        assertEquals(20, entries.count { it.category.contains("18+") })
        assertEquals(25, entries.map { it.sha256 }.distinct().size)
        entries.forEach {
            val item = AbsoluteLoras.byFile.getValue(it.fileName)
            assertEquals(setOf(AbsoluteLoras.MODEL), it.modelIds)
            assertEquals(it.fileName, DitLoraIdentity.canonicalFileName(item.original))
            assertTrue(requireNotNull(it.sha256).matches(Regex("[0-9a-f]{64}")))
            assertEquals("https://civitai.com/api/download/models/${item.version}?fileId=${item.fileId}", it.downloadUrl)
        }
    }

    @Test fun mapsClipAndUnetAndRejectsPartialPairs() {
        val base = JSONObject()
        val adapter = JSONObject()
        val blocks = mapOf(
            "cond_stage_model.transformer.text_model.encoder.layers.2.mlp.fc1" to "lora_te_text_model_encoder_layers_2_mlp_fc1",
            "model.diffusion_model.input_blocks.5.1" to "lora_unet_down_blocks_1_attentions_1",
            "model.diffusion_model.middle_block.1" to "lora_unet_mid_block_attentions_0",
            "model.diffusion_model.output_blocks.11.1" to "lora_unet_up_blocks_3_attentions_2"
        )
        for ((module, key) in blocks) {
            val conv = key.startsWith("lora_unet")
            val suffix = if (conv) ",1,1" else ""
            val target = if (conv) "$module.proj_in" else module
            val stem = if (conv) "${key}_proj_in" else key
            fun tensor(a: Int, b: Int) = JSONObject("""{"dtype":"F16","shape":[$a,$b$suffix]}""")
            base.put("$target.weight", tensor(16, 32))
            adapter.put("$stem.lora_down.weight", tensor(4, 32))
            adapter.put("$stem.lora_up.weight", tensor(16, 4))
        }
        val targets = AbsoluteTensorMap.targets(base)
        assertEquals(4, AbsoluteTensorMap.validate(adapter, targets))
        val clip = blocks.values.first()
        assertTrue(runCatching { AbsoluteTensorMap.validate(adapter, targets - clip) }.exceptionOrNull() is IOException)
        adapter.remove("$clip.lora_up.weight")
        assertTrue(runCatching { AbsoluteTensorMap.validate(adapter, targets) }.exceptionOrNull() is IOException)
    }
}
