package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeLoraTensorStatsTest {

    @Test
    fun `Omni v02 main counts alpha metadata separately from graph factors`() {
        val evidence = listOf(
            DiagnosticLogEntry(
                level = "INFO",
                tag = "sd_core",
                message = "(448 / 672) LoRA tensors have been applied, lora_file_path = /models/chatrlabs-omni-lora-v0.2-bf16.safetensors"
            )
        )

        val stats = requireNotNull(
            parseNativeLoraTensorStats(evidence, "chatrlabs-omni-lora-v0.2-bf16.safetensors")
        )

        assertEquals(448, stats.appliedTensorCount)
        assertEquals(672, stats.compatibleTensorCount)
        assertEquals(448, stats.runtimeExpectedTensorCount)
        assertEquals(100, stats.applicationPercent)
        assertTrue(stats.fullyApplied)
        assertTrue(hasSufficientNativeLoraEvidence("chatrlabs-omni-lora-v0.2-bf16.safetensors", stats))
    }

    @Test
    fun `Omni v02 turbo 4 step retains factor-only 448 denominator`() {
        val evidence = listOf(
            DiagnosticLogEntry(
                level = "INFO",
                tag = "sd_core",
                message = "(448 / 448) LoRA tensors have been applied, lora_file_path = /models/chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
            )
        )

        val stats = requireNotNull(
            parseNativeLoraTensorStats(evidence, "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors")
        )

        assertEquals(448, stats.runtimeExpectedTensorCount)
        assertEquals(100, stats.applicationPercent)
        assertTrue(stats.fullyApplied)
    }

    @Test
    fun `Omni v02 still rejects genuinely missing factor tensors`() {
        val evidence = listOf(
            DiagnosticLogEntry(
                level = "INFO",
                tag = "sd_core",
                message = "(447 / 672) LoRA tensors have been applied, lora_file_path = /models/chatrlabs-omni-lora-v0.2-bf16.safetensors"
            )
        )

        val stats = requireNotNull(
            parseNativeLoraTensorStats(evidence, "chatrlabs-omni-lora-v0.2-bf16.safetensors")
        )

        assertEquals(99, stats.applicationPercent)
        assertFalse(stats.fullyApplied)
        assertFalse(hasSufficientNativeLoraEvidence("chatrlabs-omni-lora-v0.2-bf16.safetensors", stats))
    }
}
