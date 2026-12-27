package com.example.datalocal

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DitLoraSafetensorsNormalizationTest {
    @Test
    fun `normalizes single and duplicated weight suffixes in Omni PEFT alpha keys`() {
        val root = Files.createTempDirectory("myai-omni-alpha-").toFile()
        try {
            val modelDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "omni-v02-alpha-regression.safetensors")

            val prefix = "transformer.transformer_blocks"
            val tensors = listOf(
                // Reproduces the unmatched key in the device log:
                // ...img_mlp.out.weight.weight.alpha
                TensorSpec("$prefix.20.img_mlp.out.weight.weight.lora_A.weight", intArrayOf(2, 4)),
                TensorSpec("$prefix.20.img_mlp.out.weight.weight.lora_B.weight", intArrayOf(3, 2)),
                TensorSpec("$prefix.20.img_mlp.out.weight.weight.alpha", intArrayOf()),
                // Also preserve the normal single-suffix form:
                // ...attn.to_k.weight.alpha
                TensorSpec("$prefix.9.attn.to_k.weight.lora_A.weight", intArrayOf(2, 4)),
                TensorSpec("$prefix.9.attn.to_k.weight.lora_B.weight", intArrayOf(3, 2)),
                TensorSpec("$prefix.9.attn.to_k.weight.alpha", intArrayOf()),
                // Exercise the native lora.down/up + alpha hybrid layout too.
                TensorSpec("$prefix.12.attn.to_k.lora.down.weight", intArrayOf(2, 4)),
                TensorSpec("$prefix.12.attn.to_k.lora.up.weight", intArrayOf(3, 2)),
                TensorSpec("$prefix.12.attn.to_k.weight.alpha", intArrayOf()),
                // Legacy MyAI output from builds that appended .weight twice.
                // The new build must repair this already-imported file in place.
                TensorSpec("lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.weight.lora_down", intArrayOf(2, 4)),
                TensorSpec("lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.weight.lora_up", intArrayOf(3, 2)),
                TensorSpec("lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.weight.alpha", intArrayOf())
            )
            val originalPayload = writeSafetensors(file, tensors)

            repository.validateSafetensorsLoraHeader(file)

            val (normalizedHeader, normalizedPayload) = readSafetensors(file)
            val actualKeys = tensorKeys(normalizedHeader)
            val expectedKeys = setOf(
                "lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.alpha",
                "lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.alpha",
                "lora.model.diffusion_model.transformer_blocks.12.attn.to_k.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.12.attn.to_k.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.12.attn.to_k.weight.alpha",
                "lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.alpha"
            )

            assertEquals(expectedKeys, actualKeys)
            assertTrue(actualKeys.none { it.contains(".weight.weight.") })
            assertEquals(12, actualKeys.size)
            // Header rewriting must not alter or reorder the Safetensors payload.
            assertArrayEquals(originalPayload, normalizedPayload)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `normalizes FLUX2 Klein Kohya double block factors with architecture mapper`() {
        val root = Files.createTempDirectory("myai-flux2-kohya-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-klein-kohya-test.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec("lora_unet_double_blocks_0_img_attn_proj.lora_down.weight", intArrayOf(2, 4)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_proj.lora_up.weight", intArrayOf(3, 2)),
                    TensorSpec("lora_unet_double_blocks_0_img_mlp_0.lora_down.weight", intArrayOf(2, 4)),
                    TensorSpec("lora_unet_double_blocks_0_img_mlp_0.lora_up.weight", intArrayOf(3, 2))
                )
            )

            repository.validateSafetensorsLoraHeader(file)

            val (header, _) = readSafetensors(file)
            val actualKeys = tensorKeys(header)
            assertEquals(
                setOf(
                    "lora.transformer_blocks.0.attn.to_out.0.weight.lora_down",
                    "lora.transformer_blocks.0.attn.to_out.0.weight.lora_up",
                    "lora.transformer_blocks.0.ff.linear_in.weight.lora_down",
                    "lora.transformer_blocks.0.ff.linear_in.weight.lora_up"
                ),
                actualKeys
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `rejects Qwen module names that do not exist in the pinned runtime graph`() {
        val root = Files.createTempDirectory("myai-qwen-invalid-target-").toFile()
        try {
            val modelDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val invalidTargets = listOf(
                "transformer.transformer_blocks.3.attn.add_q_proj",
                "transformer.transformer_blocks.3.attn.to_add_out",
                "transformer.transformer_blocks.3.txt_mlp.proj"
            )
            invalidTargets.forEachIndexed { index, target ->
                val file = File(sharedDir, "invalid-target-$index.safetensors")
                writeSafetensors(
                    file,
                    listOf(
                        TensorSpec("$target.lora_A.weight", intArrayOf(2, 4)),
                        TensorSpec("$target.lora_B.weight", intArrayOf(3, 2))
                    )
                )
                var rejected = false
                try {
                    repository.validateSafetensorsLoraHeader(file)
                } catch (_: java.io.IOException) {
                    rejected = true
                }
                assertTrue("Unsupported runtime target must be rejected: $target", rejected)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `reads LoRA master switch fail closed when settings are malformed`() {
        val root = Files.createTempDirectory("myai-lora-master-switch-").toFile()
        try {
            assertEquals(false, DitLoraRepository.isMasterSwitchEnabled(root))
            File(root, "myai_lora_selection.json").writeText("""{"__manager":{"enabled":true}}""")
            assertEquals(true, DitLoraRepository.isMasterSwitchEnabled(root))
            File(root, "myai_lora_selection.json").writeText("{not-json")
            var rejected = false
            try {
                DitLoraRepository.isMasterSwitchEnabled(root)
            } catch (_: java.io.IOException) {
                rejected = true
            }
            assertTrue("Malformed enabled-state file must not be treated as disabled", rejected)
        } finally {
            root.deleteRecursively()
        }
    }

    private data class TensorSpec(val name: String, val shape: IntArray)

    private fun writeSafetensors(file: File, tensors: List<TensorSpec>): ByteArray {
        val header = JSONObject()
        var offset = 0L
        tensors.forEach { spec ->
            val elements = spec.shape.fold(1L) { total, dim -> total * dim }
            val byteCount = elements * 4L
            header.put(
                spec.name,
                JSONObject()
                    .put("dtype", "F32")
                    .put("shape", JSONArray(spec.shape.toList()))
                    .put("data_offsets", JSONArray().put(offset).put(offset + byteCount))
            )
            offset += byteCount
        }
        val payload = ByteArray(offset.toInt()) { index -> (index * 13).toByte() }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { output ->
            output.write(
                ByteBuffer.allocate(8)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putLong(paddedHeader.size.toLong())
                    .array()
            )
            output.write(paddedHeader)
            output.write(payload)
        }
        return payload
    }

    private fun readSafetensors(file: File): Pair<JSONObject, ByteArray> {
        FileInputStream(file).use { input ->
            val prefix = ByteArray(8)
            input.readFully(prefix)
            val headerLength = ByteBuffer.wrap(prefix)
                .order(ByteOrder.LITTLE_ENDIAN).long
            val headerBytes = ByteArray(headerLength.toInt())
            input.readFully(headerBytes)
            val payload = input.readBytes()
            return JSONObject(String(headerBytes, StandardCharsets.UTF_8)) to payload
        }
    }

    private fun tensorKeys(header: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val keys = header.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key != "__metadata__") result += key
        }
        return result
    }

    private fun FileInputStream.readFully(target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = read(target, offset, target.size - offset)
            if (count < 0) throw IllegalStateException("Unexpected EOF in test Safetensors file")
            offset += count
        }
    }
}
