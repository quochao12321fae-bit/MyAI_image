package com.example.engine

import com.example.datalocal.DitLoraIdentity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NativeLoraTensorDiagnosticsTest {
    @Test
    fun `native report parser receives trailing adapter path beyond legacy 400 character limit`() {
        EngineDiagnosticLogger.clear()
        try {
            val fileName = "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors"
            val longNativeLine = "[native diagnostic prefix] " + "x".repeat(520) +
                " (448 / 448) LoRA tensors have been applied, " +
                "lora_file_path = /models/shared_dit_loras/adapters/$fileName"

            // The old stdout bridge used line.take(400), which cut off lora_file_path.
            assertNull(
                parseNativeLoraTensorStats(
                    listOf(DiagnosticLogEntry(level = "INFO", tag = "sd_core", message = longNativeLine.take(400))),
                    fileName
                )
            )

            EngineDiagnosticLogger.info("sd_core", longNativeLine)
            val retained = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(0L)
            val stats = parseNativeLoraTensorStats(retained, fileName)
            assertEquals(448, stats?.appliedTensorCount)
            assertEquals(448, stats?.compatibleTensorCount)
            assertTrue(stats?.fullyApplied == true)
        } finally {
            EngineDiagnosticLogger.clear()
        }
    }
    @Test
    fun `generic LoRA requires complete runtime tensor coverage`() {
        val full = NativeLoraTensorStats(4, 4, 0, 4)
        val partial = NativeLoraTensorStats(2, 4, 0, 4)
        val none = NativeLoraTensorStats(0, 4, 0, 4)
        assertTrue(hasSufficientNativeLoraEvidence("generic-adapter.safetensors", full))
        assertFalse(hasSufficientNativeLoraEvidence("generic-adapter.safetensors", partial))
        assertFalse(hasSufficientNativeLoraEvidence("generic-adapter.safetensors", none))
        assertFalse(hasSufficientNativeLoraEvidence("generic-adapter.safetensors", null))
    }

    @Test
    fun `Omni v02 requires complete runtime coverage`() {
        val full = NativeLoraTensorStats(672, 672, 0, 672)
        val partial = NativeLoraTensorStats(
            appliedTensorCount = 640,
            compatibleTensorCount = 672,
            skippedTensorCount = 0,
            totalTensorCount = 672,
            unmatchedTensorKeyCount = 32
        )
        val omniBase = DitLoraIdentity.OMNI_V02_BASE
        assertTrue(hasSufficientNativeLoraEvidence(omniBase, full))
        assertFalse(hasSufficientNativeLoraEvidence(omniBase, partial))
        assertFalse(hasSufficientNativeLoraEvidence("generic-adapter.safetensors", partial))
    }

    @Test
    fun `Omni v02 alpha metadata warnings remain diagnostic and preserve raw counters`() {
        val base = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 100L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(448 / 672) LoRA tensors have been applied, lora_file_path = /models/chatrlabs-omni-lora-v0.2-bf16.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 110L,
                    level = "WARN",
                    tag = "sd_core",
                    message = "[MyAI-LoRA] unmatched tensor keys=224; samples=lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.weight.alpha | lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.weight.alpha; lora_file_path = /models/chatrlabs-omni-lora-v0.2-bf16.safetensors"
                )
            ),
            "chatrlabs-omni-lora-v0.2-bf16.safetensors"
        )
        val turbo4 = parseNativeLoraTensorStats(
            listOf(
                DiagnosticLogEntry(
                    timestampMs = 200L,
                    level = "INFO",
                    tag = "sd_core",
                    message = "(448 / 448) LoRA tensors have been applied, lora_file_path = /models/chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
                ),
                DiagnosticLogEntry(
                    timestampMs = 210L,
                    level = "WARN",
                    tag = "sd_core",
                    message = "[MyAI-LoRA] unmatched tensor keys=224; samples=lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.weight.alpha | lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.weight.alpha; lora_file_path = /models/chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
                )
            ),
            "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
        )

        assertEquals(448, base?.appliedTensorCount)
        assertEquals(672, base?.compatibleTensorCount)
        assertEquals(448, base?.runtimeExpectedTensorCount)
        assertEquals(224, base?.unmatchedTensorCount)
        assertEquals(448, turbo4?.appliedTensorCount)
        assertEquals(448, turbo4?.runtimeExpectedTensorCount)
        assertEquals(224, turbo4?.unmatchedTensorCount)
        // These diagnostics may mark an adapter as incomplete, but they must not
        // be used as a reason to delete an already-generated image.
        assertFalse(base?.fullyApplied == true)
        assertFalse(turbo4?.fullyApplied == true)
    }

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
            assertEquals(83, pussy?.applicationPercent)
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

    @Test
    fun `sampling progress ignores unrelated 99 of 100 callback until model steps arrive`() {
        val progress = SamplingProgress(expectedTotalSteps = 20)

        assertFalse(progress.accept(current = 99, count = 100))
        assertEquals(0, progress.step)
        assertEquals(20, progress.total)
        assertEquals(0f, progress.fraction, 0.0001f)

        // Even a matching 100-step denominator cannot make a new run jump to 99.
        val matchingButOutOfSequence = SamplingProgress(expectedTotalSteps = 100)
        assertFalse(matchingButOutOfSequence.accept(current = 99, count = 100))
        assertEquals(0, matchingButOutOfSequence.step)
        assertTrue(matchingButOutOfSequence.accept(current = 1, count = 100))

        assertFalse(progress.accept(current = 0, count = 20))
        assertTrue(progress.accept(current = 1, count = 20))
        assertEquals(1, progress.step)
        assertEquals(5, (progress.fraction * 100).toInt())

        assertFalse(progress.accept(current = 99, count = 100))
        assertTrue(progress.accept(current = 2, count = 20))
        assertFalse(progress.accept(current = 2, count = 20))
        assertEquals(2, progress.step)

        assertTrue(progress.accept(current = 20, count = 20))
        assertEquals(0.99f, progress.fraction, 0.0001f)
    }

    @Test
    fun `sampling total matches shortened img2img denoise schedule`() {
        assertEquals(20, expectedNativeSamplingStepCount(20, null))
        assertEquals(20, expectedNativeSamplingStepCount(20, 1.0f))
        assertEquals(11, expectedNativeSamplingStepCount(20, 0.5f))
        assertEquals(1, expectedNativeSamplingStepCount(20, 0.01f))

        val progress = SamplingProgress(expectedNativeSamplingStepCount(20, 0.5f))
        assertFalse(progress.accept(current = 1, count = 20))
        assertTrue(progress.accept(current = 1, count = 11))
        assertEquals(11, progress.total)
    }

}
