package com.example.datalocal

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class DitLoraRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun loraFilesAreOptInAndNeedBothMasterAndAdapterSwitches() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1_turbo")
        val loraDir = File(modelDir, "loras").apply { mkdirs() }
        File(loraDir, "candidate.safetensors").writeBytes(ByteArray(512))

        val repository = DitLoraRepository(modelDir)
        val installed = repository.list()

        assertEquals(1, installed.size)
        assertFalse("A newly discovered LoRA must not be pre-enabled", installed.single().enabled)
        assertTrue("The master LoRA switch must default to OFF", repository.loadActive().isEmpty())

        repository.save(installed.map { it.copy(enabled = true) })
        assertTrue("Enabling an adapter alone must not bypass the master switch", repository.loadActive().isEmpty())

        repository.setUseLoraEnabled(true)
        assertEquals("Only the explicitly enabled adapter becomes active", 1, repository.loadActive().size)
    }

    @Test
    fun qwenPeftLinearAdapterIsNormalizedAndAlphaIsPreserved() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val repository = DitLoraRepository(modelDir)
        val file = File(temporaryFolder.root, "valid-qwen-lora.safetensors")
        val base = "base_model.model.transformer.transformer_blocks.0.attn.to_q"

        writeSafetensors(
            file,
            listOf(
                Tensor(base + ".lora_A.default.weight", listOf(2, 3), 0, 24),
                Tensor(base + ".lora_B.default.weight", listOf(4, 2), 24, 56),
                Tensor(base + ".alpha", emptyList(), 56, 60)
            ),
            payloadSize = 60
        )

        repository.validateSafetensorsLoraHeader(file)
        val header = repository.readSafetensorsHeader(file).second
        val normalizedModule = "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight"

        assertTrue(header.has(normalizedModule + ".lora_down"))
        assertTrue(header.has(normalizedModule + ".lora_up"))
        assertTrue("PEFT alpha metadata must be preserved", header.has(normalizedModule + ".alpha"))
        assertFalse(header.has(base + ".lora_A.default.weight"))
    }

    @Test
    fun qwenPeftAdapterWithMismatchedRankIsRejected() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val repository = DitLoraRepository(modelDir)
        val file = File(temporaryFolder.root, "bad-rank.safetensors")
        val base = "base_model.model.transformer.transformer_blocks.0.attn.to_q"

        writeSafetensors(
            file,
            listOf(
                Tensor(base + ".lora_A.default.weight", listOf(2, 3), 0, 24),
                Tensor(base + ".lora_B.default.weight", listOf(4, 3), 24, 72)
            ),
            payloadSize = 72
        )

        assertThrows(IOException::class.java) {
            repository.validateSafetensorsLoraHeader(file)
        }
    }

    @Test
    fun qwenPeftAdapterOutsideTransformerBlocksIsRejected() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val repository = DitLoraRepository(modelDir)
        val file = File(temporaryFolder.root, "wrong-module.safetensors")
        val base = "base_model.model.transformer.visual.patch_embed.proj"

        writeSafetensors(
            file,
            listOf(
                Tensor(base + ".lora_A.default.weight", listOf(2, 3), 0, 24),
                Tensor(base + ".lora_B.default.weight", listOf(4, 2), 24, 56)
            ),
            payloadSize = 56
        )

        assertThrows(IOException::class.java) {
            repository.validateSafetensorsLoraHeader(file)
        }
    }

    @Test
    fun sha256CheckAcceptsExactBytesAndRejectsChangedFile() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val repository = DitLoraRepository(modelDir)
        val file = File(temporaryFolder.root, "hash-fixture.bin")
        file.writeText("MyAI LoRA checksum fixture", StandardCharsets.UTF_8)
        val expected = MessageDigest.getInstance("SHA-256")
            .digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }

        repository.verifySha256(file, expected)
        assertThrows(IOException::class.java) {
            repository.verifySha256(file, "0".repeat(64))
        }
    }

    private data class Tensor(
        val name: String,
        val shape: List<Int>,
        val start: Long,
        val end: Long
    )

    private fun writeSafetensors(file: File, tensors: List<Tensor>, payloadSize: Int) {
        val header = JSONObject()
        header.put("__metadata__", JSONObject().put("format", "pt"))
        tensors.forEach { tensor ->
            val shape = JSONArray()
            tensor.shape.forEach(shape::put)
            val offsets = JSONArray().put(tensor.start).put(tensor.end)
            header.put(
                tensor.name,
                JSONObject()
                    .put("dtype", "F32")
                    .put("shape", shape)
                    .put("data_offsets", offsets)
            )
        }

        val json = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - json.size % 8) % 8
        val paddedHeader = json + ByteArray(padding) { 0x20 }
        FileOutputStream(file).use { output ->
            output.write(
                ByteBuffer.allocate(8)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putLong(paddedHeader.size.toLong())
                    .array()
            )
            output.write(paddedHeader)
            output.write(ByteArray(payloadSize))
            output.fd.sync()
        }
    }

    @Test
    fun onlyRegisteredQwen21ModelsEnableTheDiTLoraRuntime() {
        assertTrue(DitLoraAdapterRegistry.forModel("qwen_image_2_1").runtimeEnabled)
        assertTrue(DitLoraAdapterRegistry.forModel("qwen_image_2_1_turbo").runtimeEnabled)
        assertEquals("Qwen Image 2.1 Base", DitLoraAdapterRegistry.forModel("qwen_image_2_1").architectureLabel)
        assertEquals("Qwen Image 2.1 Turbo", DitLoraAdapterRegistry.forModel("qwen_image_2_1_turbo").architectureLabel)
        assertFalse(DitLoraAdapterRegistry.forModel("flux2_klein_4b").runtimeEnabled)
        assertFalse(DitLoraAdapterRegistry.forModel("flux2_klein_9b").runtimeEnabled)
        assertFalse(DitLoraAdapterRegistry.forModel("flux3_image_klein").runtimeEnabled)
        assertFalse(DitLoraAdapterRegistry.forModel("z_image_turbo").runtimeEnabled)
        assertFalse(DitLoraAdapterRegistry.forModel("krea_2_turbo").runtimeEnabled)
        assertFalse(DitLoraAdapterRegistry.forModel("unknown_dit").runtimeEnabled)
    }

    @Test
    fun unsupportedArchitectureNeverReturnsActiveLoras() {
        val modelDir = temporaryFolder.newFolder("flux2_klein_4b")
        val loraDir = File(modelDir, "loras").apply { mkdirs() }
        File(loraDir, "candidate.safetensors").writeBytes(ByteArray(512))
        val repository = DitLoraRepository(modelDir)
        repository.save(listOf(ManagedDitLora("candidate.safetensors", true, 1.0f, 512L)))
        repository.setUseLoraEnabled(true)
        assertTrue(repository.loadActive().isEmpty())
    }

    @Test
    fun unsupportedArchitectureRejectsSafetensorsBeforeNativeLoading() {
        val modelDir = temporaryFolder.newFolder("z_image_turbo")
        val repository = DitLoraRepository(modelDir)
        val malformed = File(temporaryFolder.root, "not-a-lora.safetensors")
        malformed.writeText("invalid")
        val error = assertThrows(IOException::class.java) {
            repository.validateSafetensorsLoraHeader(malformed)
        }
        assertTrue(error.message.orEmpty().contains("Z-Image"))
    }

    @Test
    fun nativeDownUpTensorPairsNormalizeToTheSameModuleKey() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val repository = DitLoraRepository(modelDir)
        val file = File(temporaryFolder.root, "native-qwen-lora.safetensors")
        val moduleA = "model.diffusion_model.transformer_blocks.0.attn.to_q.weight"
        val moduleB = "model.diffusion_model.transformer_blocks.0.attn.to_k.weight"
        writeSafetensors(
            file,
            listOf(
                Tensor("lora.$moduleA.lora_down.weight", listOf(2, 3), 0, 24),
                Tensor("lora.$moduleA.lora_up.weight", listOf(4, 2), 24, 56),
                Tensor("$moduleB.lora_down", listOf(2, 3), 56, 80),
                Tensor("$moduleB.lora_up", listOf(4, 2), 80, 112)
            ),
            payloadSize = 112
        )

        repository.validateSafetensorsLoraHeader(file)
        val header = repository.readSafetensorsHeader(file).second
        assertTrue(header.has("lora.$moduleA.lora_down"))
        assertTrue(header.has("lora.$moduleA.lora_up"))
        assertTrue(header.has("lora.$moduleB.lora_down"))
        assertTrue(header.has("lora.$moduleB.lora_up"))
        assertFalse(header.has("lora.$moduleA.lora_down.weight"))
    }

    @Test
    fun nativeDownAndUpMustTargetTheSameModule() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val repository = DitLoraRepository(modelDir)
        val file = File(temporaryFolder.root, "mismatched-native-lora.safetensors")
        writeSafetensors(
            file,
            listOf(
                Tensor("lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_down", listOf(2, 3), 0, 24),
                Tensor("lora.model.diffusion_model.transformer_blocks.0.attn.to_k.weight.lora_up", listOf(4, 2), 24, 56)
            ),
            payloadSize = 56
        )
        assertThrows(IOException::class.java) { repository.validateSafetensorsLoraHeader(file) }
    }

    @Test
    fun mixedPeftAndNativeTensorFormatsAreRejected() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val repository = DitLoraRepository(modelDir)
        val file = File(temporaryFolder.root, "mixed-format-lora.safetensors")
        val module = "base_model.model.transformer.transformer_blocks.0.attn.to_q"
        writeSafetensors(
            file,
            listOf(
                Tensor(module + ".lora_A.default.weight", listOf(2, 3), 0, 24),
                Tensor(module + ".lora_B.default.weight", listOf(4, 2), 24, 56),
                Tensor("lora.model.diffusion_model.transformer_blocks.1.attn.to_q.weight.lora_down", listOf(2, 3), 56, 80),
                Tensor("lora.model.diffusion_model.transformer_blocks.1.attn.to_q.weight.lora_up", listOf(4, 2), 80, 112)
            ),
            payloadSize = 112
        )
        assertThrows(IOException::class.java) { repository.validateSafetensorsLoraHeader(file) }
    }

    @Test
    fun zeroStrengthAdapterIsNotSentToNativeRuntime() {
        val modelDir = temporaryFolder.newFolder("qwen_image_2_1")
        val loraDir = File(modelDir, "loras").apply { mkdirs() }
        File(loraDir, "zero.safetensors").writeBytes(ByteArray(512))
        val repository = DitLoraRepository(modelDir)
        repository.save(listOf(ManagedDitLora("zero.safetensors", true, 0.0f, 512L)))
        repository.setUseLoraEnabled(true)
        assertTrue(repository.loadActive().isEmpty())
    }
}
