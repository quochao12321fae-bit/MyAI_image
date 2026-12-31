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
class CyberXlLoraTest {
    @Test fun dedicatedCheckpointAndPinnedSources() {
        val model = requireNotNull(ModelCatalogRegistry.findById(CyberXlLoras.MODEL))
        assertEquals("customhtponly", model.localDreamBackendType)
        assertEquals("SDXL", model.modelFamily)
        assertEquals("checkpoint.safetensors", model.requiredWeightFiles.single().fileName)
        assertEquals(64, model.requiredWeightFiles.single().expectedSha256?.length)
        val entries = DIT_LORA_CATALOG.filter { model.id in it.modelIds }
        assertEquals(22, entries.size)
        assertEquals(22, entries.map { it.sha256 }.distinct().size)
        assertEquals(17, entries.count { it.category.startsWith("18+") })
        assertFalse(entries.any { it.infoUrl?.contains("modelVersionId=900117") == true })
        entries.forEach {
            val item = CyberXlLoras.byFile.getValue(it.fileName)
            assertEquals(setOf(model.id), it.modelIds)
            assertEquals(item.file, DitLoraIdentity.canonicalFileName(item.original))
            assertTrue(requireNotNull(it.sha256).matches(Regex("[0-9a-f]{64}")))
            assertEquals("https://civitai.com/api/download/models/${item.version}?fileId=${item.fileId}", it.downloadUrl)
        }
    }

    @Test fun validatesSpatialKernels() {
        val stem = "lora_unet_input_blocks_1_0_in_layers_2"
        val target = mapOf(stem to listOf(320,320,3,3))
        val pair = JSONObject()
            .put("$stem.lora_down.weight", JSONObject("""{"shape":[64,320,3,3],"dtype":"F16"}"""))
            .put("$stem.lora_up.weight", JSONObject("""{"shape":[320,64,1,1],"dtype":"F16"}"""))
        assertEquals(1, CyberXlTensorMap.validate(pair, target))
        assertTrue(runCatching { CyberXlTensorMap.validate(pair, mapOf(stem to listOf(320,320,1,1))) }
            .exceptionOrNull() is IOException)
    }

    @Test fun checksPackedClipGAndBothUnetLayouts() {
        val base = JSONObject()
        val adapter = JSONObject()
        fun tensor(rows: Int, cols: Int) = JSONObject("""{"dtype":"F16","shape":[$rows,$cols]}""")
        base.put("conditioner.embedders.1.model.transformer.resblocks.2.attn.in_proj_weight", tensor(48,16))
        base.put("conditioner.embedders.0.transformer.text_model.encoder.layers.1.mlp.fc1.weight", tensor(16,16))
        base.put("model.diffusion_model.output_blocks.3.1.proj_in.weight", tensor(16,16))
        val targets = CyberXlTensorMap.targets(base)
        assertEquals(targets.getValue("lora_unet_output_blocks_3_1_proj_in"),
            targets.getValue("lora_unet_up_blocks_1_attentions_0_proj_in"))
        fun pair(stem: String) {
            adapter.put("$stem.lora_down.weight", tensor(4,16))
            adapter.put("$stem.lora_up.weight", tensor(16,4))
        }
        pair("lora_unet_output_blocks_3_1_proj_in")
        pair("lora_te1_text_model_encoder_layers_1_mlp_fc1")
        val prefix = "lora_te2_text_model_encoder_layers_2_self_attn_"
        pair(prefix + "q_proj")
        pair(prefix + "k_proj")
        assertTrue(runCatching { CyberXlTensorMap.validate(adapter, targets) }.exceptionOrNull() is IOException)
        pair(prefix + "v_proj")
        assertEquals(5, CyberXlTensorMap.validate(adapter, targets))
        adapter.put(prefix + "q_proj.lora_down.weight", tensor(4,32))
        assertTrue(runCatching { CyberXlTensorMap.validate(adapter, targets) }.exceptionOrNull() is IOException)
    }
}
