package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NativeLoraTensorDiagnosticsTest {
    @Test
    fun `preserves full and partial LoRA reports after the general log ring rolls over`() {
        EngineDiagnosticLogger.clear()
        try {
            val since = System.currentTimeMillis() - 1L
            EngineDiagnosticLogger.info(
                "sd_core",
                "(48 / 48) LoRA tensors have been applied, lora_file_path = /models/fully_matched.safetensors"
            )
            EngineDiagnosticLogger.info(
                "sd_core",
                "(320 / 384) LoRA tensors have been applied, lora_file_path = /models/pussy_concepts_qwen_image_2.1.safetensors"
            )
            EngineDiagnosticLogger.warn(
                "sd_core",
                "[MyAI-LoRA] unmatched tensor keys=64; samples=img_mlp.gate_up.weight.lora_up; lora_file_path = /models/pussy_concepts_qwen_image_2.1.safetensors"
            )

            // Simulate verbose denoising/VAE logs evicting the general 150-entry ring.
            repeat(180) { index ->
                EngineDiagnosticLogger.info("sd_core", "denoising diagnostic $index")
            }

            val retained = EngineDiagnosticLogger.getNativeLoraEvidenceSince(since)
            val complete = parseNativeLoraTensorStats(retained, "fully_matched.safetensors")
            val pussy = parseNativeLoraTensorStats(retained, "pussy_concepts_qwen_image_2.1.safetensors")

            assertEquals(48, complete?.appliedTensorCount)
            assertEquals(48, complete?.compatibleTensorCount)
            assertTrue(complete?.fullyApplied == true)

            assertEquals(320, pussy?.appliedTensorCount)
            assertEquals(384, pussy?.compatibleTensorCount)
            assertEquals(64, pussy?.unmatchedTensorCount)
            assertEquals("partially_applied", pussy?.status)
            assertEquals(
                listOf("img_mlp.gate_up.weight.lora_up"),
                pussy?.unmatchedTensorNames
            )
        } finally {
            EngineDiagnosticLogger.clear()
        }
    }

    @Test
    fun `reports fully applied adapter when native counters show complete coverage`() {
        val report = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 100L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(64 / 64) LoRA tensors have been applied, lora_file_path = /models/FemaleNudityHelper_-_Qwen_2.1.safetensors"
                )
            ),
            "FemaleNudityHelper_-_Qwen_2.1.safetensors"
        )

        assertTrue(report != null)
        assertEquals(64, report?.appliedTensorCount)
        assertEquals(64, report?.compatibleTensorCount)
        assertEquals("all_compatible_tensors_applied", report?.status)
        assertTrue(report?.fullyApplied == true)
    }

    @Test
    fun unmatchedNativeTensorKeysPreventAFullPassEvenWhenCountersMatch() {
        val report = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 100L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(64 / 64) LoRA tensors have been applied, lora_file_path = /models/adapter.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 110L,
                    level = "WARN",
                    tag = "sd_core",
                    message = "[MyAI-LoRA] unmatched tensor keys=1; samples=transformer_blocks.0.attn.to_q.lora_up; lora_file_path = /models/adapter.safetensors"
                )
            ),
            "adapter.safetensors"
        )

        assertEquals(64, report?.appliedTensorCount)
        assertEquals(64, report?.compatibleTensorCount)
        assertEquals(listOf("transformer_blocks.0.attn.to_q.lora_up"), report?.unmatchedTensorNames)
        assertEquals(1, report?.unmatchedTensorCount)
        assertFalse(report?.fullyApplied == true)
        assertEquals("partially_applied", report?.status)
    }

    @Test
    fun `reports partial application and incompatible skips by exact file name`() {
        val report = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 100L,
                    level = "WARN",
                    tag = "sd_core",
                    message = "Only (6 / 8) LoRA tensors have been applied, lora_file_path = /models/qwen21_fullbody_pass2_fp16.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 110L,
                    level = "WARN",
                    tag = "sd_core",
                    message = "(2 / 10) incompatible LoRA tensors have been skipped, lora_file_path = /models/qwen21_fullbody_pass2_fp16.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 120L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(100 / 100) LoRA tensors have been applied, lora_file_path = /models/another.safetensors"
                )
            ),
            "qwen21_fullbody_pass2_fp16.safetensors"
        )

        assertTrue(report != null)
        assertEquals(6, report?.appliedTensorCount)
        assertEquals(8, report?.compatibleTensorCount)
        assertEquals(2, report?.unmatchedTensorCount)
        assertEquals(2, report?.skippedTensorCount)
        assertEquals(10, report?.totalTensorCount)
        assertFalse(report?.fullyApplied == true)
        assertEquals("partially_applied", report?.status)
    }

    @Test
    fun `waits for separate Omni v02 Base and Turbo reports arriving asynchronously`() = runBlocking {
        EngineDiagnosticLogger.clear()
        try {
            val cursor = EngineDiagnosticLogger.getNativeLoraEvidenceCursor()
            val baseFile = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
            val turboFile = "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors"

            val nativeReader = launch {
                delay(100)
                EngineDiagnosticLogger.info(
                    "sd_core",
                    "(448 / 448) LoRA tensors have been applied, lora_file_path = /models/$baseFile"
                )
                delay(100)
                EngineDiagnosticLogger.info(
                    "sd_core",
                    "(448 / 448) LoRA tensors have been applied, lora_file_path = /models/$turboFile"
                )
                delay(60)
                EngineDiagnosticLogger.warn(
                    "sd_core",
                    "[MyAI-LoRA] unmatched tensor keys=0; samples=none; lora_file_path = /models/$turboFile"
                )
            }

            val retained = awaitNativeLoraTensorEvidence(
                cursor = cursor,
                fileNames = listOf(baseFile, turboFile),
                timeoutMs = 1_500L,
                quietPeriodMs = 80L,
                pollIntervalMs = 10L
            )
            nativeReader.join()

            val base = parseNativeLoraTensorStats(retained, baseFile)
            val turbo = parseNativeLoraTensorStats(retained, turboFile)
            assertEquals(2, retained.count { it.message.contains("LoRA tensors have been applied") })
            assertEquals(448, base?.appliedTensorCount)
            assertEquals(448, base?.compatibleTensorCount)
            assertEquals(448, turbo?.appliedTensorCount)
            assertEquals(448, turbo?.compatibleTensorCount)
            assertEquals(0, turbo?.unmatchedTensorCount)
        } finally {
            EngineDiagnosticLogger.clear()
        }
    }

    @Test
    fun `does not infer tensor application from request handoff or unrelated logs`() {
        val report = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 100L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "[MyAI-LoRA] runtime handoff count=1; Genitalia-Anatomy-2.1-v1.safetensors@1.0"
                ),
                DiagnosticLogEntry(
                    timestampMs = 110L,
                    level = "INFO",
                    tag = "LocalDreamHTTP",
                    message = "(24 / 24) LoRA tensors have been applied, lora_file_path = /models/Genitalia-Anatomy-2.1-v1.safetensors"
                )
            ),
            "Genitalia-Anatomy-2.1-v1.safetensors"
        )

        assertNull(report)
    }

    @Test
    fun `latest native sequence wins when tensor logs share a timestamp`() {
        val report = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 100L,
                    sequence = 1L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(20 / 20) LoRA tensors have been applied, lora_file_path = /models/adapter.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 100L,
                    sequence = 2L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(16 / 20) LoRA tensors have been applied, lora_file_path = /models/adapter.safetensors"
                )
            ),
            "adapter.safetensors"
        )
        assertEquals(16, report?.appliedTensorCount)
        assertEquals("partially_applied", report?.status)
    }

    @Test
    fun `native evidence cursor isolates the current generation`() {
        EngineDiagnosticLogger.clear()
        try {
            EngineDiagnosticLogger.info(
                "sd_core",
                "(100 / 100) LoRA tensors have been applied, lora_file_path = /models/previous.safetensors"
            )
            val cursor = EngineDiagnosticLogger.getNativeLoraEvidenceCursor()
            EngineDiagnosticLogger.info(
                "sd_core",
                "(24 / 32) LoRA tensors have been applied, lora_file_path = /models/current.safetensors"
            )
            val current = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(cursor)
            assertEquals(1, current.size)
            assertTrue(current.single().message.contains("current.safetensors"))
            assertTrue(current.single().sequence > cursor)
        } finally {
            EngineDiagnosticLogger.clear()
        }
    }

    @Test
    fun reportsPartialQwenTensorCoverageAndUnmatchedSourceKeys() {
        val report = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 200L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(320 / 384) LoRA tensors have been applied, lora_file_path = /models/pussy_concepts_qwen_image_2.1.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 210L,
                    level = "WARN",
                    tag = "sd_core",
                    message = "[MyAI-LoRA] unmatched tensor keys=64; samples=lora.model.diffusion_model.transformer_blocks.0.img_mlp.gate_up.weight.lora_down | lora.model.diffusion_model.transformer_blocks.0.img_mlp.gate_up.weight.lora_up; lora_file_path = /models/pussy_concepts_qwen_image_2.1.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 220L,
                    level = "WARN",
                    tag = "sd_core",
                    message = "[MyAI-LoRA] unmatched tensor keys=2; samples=unrelated; lora_file_path = /models/other.safetensors"
                )
            ),
            "pussy_concepts_qwen_image_2.1.safetensors"
        )

        assertTrue(report != null)
        assertEquals(320, report?.appliedTensorCount)
        assertEquals(384, report?.compatibleTensorCount)
        assertEquals(64, report?.unmatchedTensorCount)
        assertEquals(
            listOf(
                "lora.model.diffusion_model.transformer_blocks.0.img_mlp.gate_up.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.0.img_mlp.gate_up.weight.lora_up"
            ),
            report?.unmatchedTensorNames
        )
    }

}
