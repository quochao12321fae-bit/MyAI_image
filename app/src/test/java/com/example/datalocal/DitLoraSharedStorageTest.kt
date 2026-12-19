package com.example.datalocal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DitLoraSharedStorageTest {
    @Test
    fun `Base and Turbo share adapter bytes but keep independent settings`() {
        val root = createTempDir(prefix = "myai-shared-lora-")
        try {
            val shared = File(root, "shared_dit_loras/adapters")
            val baseDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val turboDir = File(root, "qwen_image_2_1_turbo").apply { mkdirs() }
            File(shared, "sample-qwen.safetensors").apply {
                writeBytes(ByteArray(512) { (it % 127).toByte() })
            }

            val base = DitLoraRepository(baseDir, shared)
            val turbo = DitLoraRepository(turboDir, shared)

            assertEquals(listOf("sample-qwen.safetensors"), base.list().map { it.fileName })
            assertEquals(listOf("sample-qwen.safetensors"), turbo.list().map { it.fileName })

            base.setUseLoraEnabled(true)
            turbo.setUseLoraEnabled(false)

            assertTrue(base.isUseLoraEnabled())
            assertFalse(turbo.isUseLoraEnabled())
            assertEquals(1, shared.listFiles().orEmpty().count { it.isFile })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Quality adapter is Base verified and Turbo experimental with isolated selections`() {
        val root = createTempDir(prefix = "myai-quality-target-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            File(shared, "Q2.1_Quality_lora.safetensors").writeBytes(ByteArray(512) { 3 })
            val base = DitLoraRepository(File(root, "qwen_image_2_1").apply { mkdirs() }, shared)
            val turbo = DitLoraRepository(File(root, "qwen_image_2_1_turbo").apply { mkdirs() }, shared)

            val baseItem = base.list().single()
            val turboItem = turbo.list().single()
            assertEquals(DitLoraCompatibilityStatus.VERIFIED, baseItem.compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, turboItem.compatibilityStatus)

            base.save(listOf(baseItem.copy(enabled = true, strength = 0.8f)))
            assertTrue(base.list().single().enabled)
            assertFalse(turbo.list().single().enabled)
            assertEquals(0.8f, base.list().single().strength, 0.0001f)
            assertEquals(1.0f, turbo.list().single().strength, 0.0001f)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `legacy per-model adapters migrate into shared directory without deleting source`() {
        val root = createTempDir(prefix = "myai-lora-migration-")
        try {
            val modelDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val legacy = File(modelDir, "loras").apply { mkdirs() }
            val legacyAdapter = File(legacy, "legacy.safetensors").apply {
                writeBytes(ByteArray(512) { 7 })
            }
            val shared = File(root, "shared_dit_loras/adapters")

            DitLoraRepository(modelDir, shared)

            assertTrue(File(shared, "legacy.safetensors").isFile)
            assertTrue(legacyAdapter.isFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
