package com.example.datalocal

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Flux2KleinPeftAlphaTest {
    @Test
    fun `PEFT global network alpha is materialized once and remains idempotent`() {
        val root = Files.createTempDirectory("myai-klein-peft-alpha").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b")
            val loraDir = File(root, "shared")
            val file = File(loraDir, "fixture.safetensors")
            writePeftFixture(file, bakedScale = "false")

            val repository = DitLoraRepository(modelDir, loraDir)
            repository.validateSafetensorsLoraHeader(file)

            val alphaKey = "lora.model.diffusion_model.img_in.weight.alpha"
            val firstHeader = readHeader(file)
            assertTrue("PEFT global alpha must become a native per-target scalar", firstHeader.has(alphaKey))
            val firstAlpha = readScalar(file, firstHeader.getJSONObject(alphaKey))
            assertEquals(16.0f, firstAlpha, 0.0001f)

            val firstLength = file.length()
            repository.validateSafetensorsLoraHeader(file)
            val secondHeader = readHeader(file)
            assertTrue(secondHeader.has(alphaKey))
            assertEquals("revalidation must not append a second alpha payload", firstLength, file.length())
            assertEquals(16.0f, readScalar(file, secondHeader.getJSONObject(alphaKey)), 0.0001f)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `explicit baked scale suppresses network alpha fallback`() {
        val root = Files.createTempDirectory("myai-klein-baked-alpha").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b")
            val loraDir = File(root, "shared")
            val file = File(loraDir, "fixture.safetensors")
            writePeftFixture(file, bakedScale = "true")

            val repository = DitLoraRepository(modelDir, loraDir)
            repository.validateSafetensorsLoraHeader(file)

            assertFalse(
                "already-baked PEFT weights must not receive a second alpha multiplier",
                readHeader(file).has("lora.model.diffusion_model.img_in.weight.alpha")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    private fun writePeftFixture(file: File, bakedScale: String) {
        file.parentFile?.mkdirs()
        val down = floatPayload(12)
        val up = floatPayload(32)
        val header = JSONObject()
        header.put(
            "__metadata__",
            JSONObject()
                .put("ss_network_alpha", "16")
                .put("baked_scale", bakedScale)
        )
        header.put(
            "base_model.model.img_in.lora_A.weight",
            descriptor(listOf(4, 3), 0L, down.size.toLong())
        )
        header.put(
            "base_model.model.img_in.lora_B.weight",
            descriptor(listOf(8, 4), down.size.toLong(), (down.size + up.size).toLong())
        )
        val json = header.toString().toByteArray(StandardCharsets.UTF_8)
        val paddedLength = (json.size + 7) / 8 * 8
        val paddedHeader = json.copyOf(paddedLength).also {
            for (i in json.size until it.size) it[i] = 0x20
        }
        file.outputStream().use { output ->
            output.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(paddedHeader.size.toLong()).array())
            output.write(paddedHeader)
            output.write(down)
            output.write(up)
        }
    }

    private fun descriptor(shape: List<Int>, start: Long, end: Long): JSONObject =
        JSONObject()
            .put("dtype", "F32")
            .put("shape", JSONArray(shape))
            .put("data_offsets", JSONArray().put(start).put(end))

    private fun floatPayload(count: Int): ByteArray =
        ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            repeat(count) { putFloat(0.01f) }
        }.array()

    private fun readHeader(file: File): JSONObject {
        file.inputStream().use { input ->
            val prefix = ByteArray(8)
            var read = 0
            while (read < prefix.size) {
                val n = input.read(prefix, read, prefix.size - read)
                check(n >= 0) { "truncated safetensors prefix" }
                read += n
            }
            val headerLength = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN).long
            require(headerLength in 1..(16L * 1024L * 1024L))
            val bytes = ByteArray(headerLength.toInt())
            read = 0
            while (read < bytes.size) {
                val n = input.read(bytes, read, bytes.size - read)
                check(n >= 0) { "truncated safetensors header" }
                read += n
            }
            return JSONObject(String(bytes, StandardCharsets.UTF_8).trim())
        }
    }

    private fun readScalar(file: File, descriptor: JSONObject): Float {
        val offsets = descriptor.getJSONArray("data_offsets")
        val start = offsets.getLong(0)
        val bytes = file.readBytes()
        val headerLength = ByteBuffer.wrap(bytes, 0, 8).order(ByteOrder.LITTLE_ENDIAN).long
        val payloadStart = 8L + headerLength
        return ByteBuffer.wrap(
            bytes,
            (payloadStart + start).toInt(),
            4
        ).order(ByteOrder.LITTLE_ENDIAN).float
    }
}
