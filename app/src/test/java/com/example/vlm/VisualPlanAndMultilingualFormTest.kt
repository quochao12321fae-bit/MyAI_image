package com.example.vlm

import com.example.ai.MultilingualPromptFormParser
import com.example.engine.ReferenceSourceGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for Checkpoint P2 (V01-V12):
 * - VisualPlan v1 JSON schema parsing & truncation rejection
 * - Multi-image observation ordering (1..3 images)
 * - Multilingual form & prompt parsing (vi, en, pt-BR)
 * - Byte-for-byte preservation of exact codes ("585389", "53AAB") and brand literals
 * - Mutual exclusion between VLM and Image Generator in VlmExecutionGate
 * - Reference source image SHA-256 hash change invalidation
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VisualPlanAndMultilingualFormTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        VlmExecutionGate.clearFailedStateAfterVerifiedCleanup()
        VlmExecutionGate.clearTransitionHistoryForTest()
    }

    @Test
    fun v03_v04_parseValidVisualPlanWithThreeReferenceImagesInOrder() {
        val json = """
            {
              "schemaVersion": 1,
              "referenceCount": 3,
              "canvas": { "width": 1024, "height": 1024, "aspectRatio": "1:1" },
              "generationPrompt": "Luxury studio poster combining subject from image 1, background from image 2, and neon lighting from image 3, with exact code \"585389\"",
              "negativePrompt": "blurry, deformed text",
              "sceneSummary": "3-image composite poster",
              "imageObservations": [
                "Ảnh 1: Chủ thể chính và logo góc trên trái",
                "Ảnh 2: Bối cảnh sảnh đá cẩm thạch trắng",
                "Ảnh 3: Ánh sáng vàng champagne và bảng mã số"
              ],
              "objects": [
                { "id": "obj_subject", "label": "Main Subject", "sourceImageIndex": 0, "bboxNormalized": [0.20, 0.15, 0.60, 0.70] },
                { "id": "obj_bg", "label": "Marble Hall", "sourceImageIndex": 1, "bboxNormalized": [0.0, 0.0, 1.0, 1.0] }
              ],
              "preservedRegions": [
                { "id": "logo_top_left", "sourceImageIndex": 0, "role": "logo", "bboxNormalized": [0.05, 0.05, 0.22, 0.12], "preserveMode": "pixel_copy" }
              ],
              "editableRegions": [
                { "id": "edit_center", "bboxNormalized": [0.25, 0.25, 0.50, 0.50], "instruction": "Thay đổi trang phục sang vest trắng" }
              ],
              "exactTexts": [
                { "text": "585389", "bboxNormalized": [0.30, 0.82, 0.40, 0.10], "caseSensitive": true, "mustMatchExactly": true, "renderMode": "canvas_text_overlay" }
              ],
              "uncertainties": []
            }
        """.trimIndent()

        val result = VisualPlanParser.parse(
            rawOutput = json,
            expectedReferenceCount = 3,
            requiredExactTexts = listOf("585389")
        )
        assertTrue(result is VisualPlanParseResult.Success)
        val plan = (result as VisualPlanParseResult.Success).plan
        assertEquals(1, plan.schemaVersion)
        assertEquals(3, plan.referenceCount)
        assertEquals(3, plan.imageObservations.size)
        assertTrue(plan.imageObservations[0].contains("Ảnh 1"))
        assertTrue(plan.imageObservations[1].contains("Ảnh 2"))
        assertTrue(plan.imageObservations[2].contains("Ảnh 3"))
        assertEquals(1, plan.preservedRegions.size)
        assertEquals(PreservedRegionRole.LOGO, plan.preservedRegions[0].role)
        assertEquals(PreserveExecutionMode.PIXEL_COPY, plan.preservedRegions[0].preserveMode)
        assertEquals("585389", plan.exactTexts.first().text)
    }

    @Test
    fun v05_truncatedOrMalformedJson_isRejectedCleanly() {
        val truncatedJson = """
            {
              "schemaVersion": 1,
              "referenceCount": 1,
              "generationPrompt": "A futuristic car with logo",
              "preservedRegions": [
                { "id": "logo_1", "sourceImageIndex": 0, "role": "logo", "bboxNormalized": [0.1, 0.1
        """.trimIndent()

        val res = VisualPlanParser.parse(truncatedJson, expectedReferenceCount = 1)
        assertTrue("Truncated JSON must return Failure", res is VisualPlanParseResult.Failure)
        val failure = res as VisualPlanParseResult.Failure
        assertTrue(failure.isTruncated)
    }

    @Test
    fun v05_outOfBoundsBBoxOrInvalidSourceIndex_isRejected() {
        val badBboxJson = """
            {
              "schemaVersion": 1,
              "referenceCount": 1,
              "generationPrompt": "Poster test",
              "preservedRegions": [
                { "id": "bad_box", "sourceImageIndex": 0, "role": "logo", "bboxNormalized": [0.8, 0.8, 0.5, 0.5], "preserveMode": "pixel_copy" }
              ]
            }
        """.trimIndent()
        val res1 = VisualPlanParser.parse(badBboxJson, expectedReferenceCount = 1)
        assertTrue("bbox with x+w > 1.0 must fail validation", res1 is VisualPlanParseResult.Failure)

        val badIndexJson = """
            {
              "schemaVersion": 1,
              "referenceCount": 1,
              "generationPrompt": "Poster test",
              "preservedRegions": [
                { "id": "bad_idx", "sourceImageIndex": 2, "role": "logo", "bboxNormalized": [0.1, 0.1, 0.2, 0.2], "preserveMode": "pixel_copy" }
              ]
            }
        """.trimIndent()
        val res2 = VisualPlanParser.parse(badIndexJson, expectedReferenceCount = 1)
        assertTrue("sourceImageIndex >= referenceCount must fail validation", res2 is VisualPlanParseResult.Failure)
    }

    @Test
    fun v06_v07_multilingualFormParser_supportsViEnPtBrAndPreservesExactLiteralsByteForByte() {
        // Vietnamese structured form
        val viPrompt = """
            Chủ thể: Chiến dịch quảng cáo đồng hồ sang trọng
            Giữ nguyên: logo thương hiệu góc trên trái, icon mạng xã hội bên dưới
            Chỉnh sửa: đổi nền sang mặt bàn đá đen mờ
            Mã hôm nay: 585389
            Mã hôm qua: 584102
            Mã ngày kia: 53AAB
            Tỷ lệ: 4:3
        """.trimIndent()
        val viForm = MultilingualPromptFormParser.parse(viPrompt, referenceImageCount = 1)
        assertEquals("vi", viForm.detectedLanguage)
        assertTrue(viForm.exactTextLiterals.containsAll(listOf("585389", "584102", "53AAB")))
        assertEquals("4:3", viForm.aspectRatioOverride)
        assertEquals(768, viForm.widthOverride)
        assertEquals(576, viForm.heightOverride)
        assertTrue(viForm.preserveInstructions.any { it.contains("logo", ignoreCase = true) })

        // Portuguese (pt-BR) structured form
        val ptPrompt = """
            Sujeito: Cartaz promocional moderno
            Manter: logotipo original no topo e ícones sociais
            Editar: mudar fundo para azul escuro
            Texto exato: "585389" e "VIP-2026"
            Proporção: 16:9
        """.trimIndent()
        val ptForm = MultilingualPromptFormParser.parse(ptPrompt, referenceImageCount = 1)
        assertEquals("pt-BR", ptForm.detectedLanguage)
        assertTrue(ptForm.exactTextLiterals.contains("585389"))
        assertTrue(ptForm.exactTextLiterals.contains("VIP-2026"))
        assertEquals("16:9", ptForm.aspectRatioOverride)

        // English structured form
        val enPrompt = """
            Subject: Minimalist tech banner
            Preserve: top-left brand logo
            Change: replace background with brushed silver
            Exact code: "585389"
            Aspect ratio: 1:1
        """.trimIndent()
        val enForm = MultilingualPromptFormParser.parse(enPrompt, referenceImageCount = 1)
        assertEquals("en", enForm.detectedLanguage)
        assertTrue(enForm.exactTextLiterals.contains("585389"))
        assertEquals("1:1", enForm.aspectRatioOverride)
    }

    @Test
    fun v07_visualPlanParser_repairsOrAppendsRequiredExactTextsByteForByte() {
        // Suppose VLM accidentally lowercased "53aab" or omitted "585389"
        val vlmJson = """
            {
              "schemaVersion": 1,
              "referenceCount": 1,
              "generationPrompt": "Poster with codes",
              "exactTexts": [
                { "text": "53aab", "bboxNormalized": [0.2, 0.7, 0.4, 0.1], "caseSensitive": true, "mustMatchExactly": true, "renderMode": "canvas_text_overlay" }
              ]
            }
        """.trimIndent()

        val parsed = VisualPlanParser.parse(
            rawOutput = vlmJson,
            expectedReferenceCount = 1,
            requiredExactTexts = listOf("585389", "53AAB")
        )
        assertTrue(parsed is VisualPlanParseResult.Success)
        val plan = (parsed as VisualPlanParseResult.Success).plan
        val exactStrings = plan.exactTexts.map { it.text }
        assertTrue("Must contain exact byte-for-byte 585389", "585389" in exactStrings)
        assertTrue("Must repair 53aab to exact 53AAB", "53AAB" in exactStrings)
        assertFalse("Mutated lowercase 53aab must be replaced", "53aab" in exactStrings)
    }

    @Test
    fun v09_v10_v11_vlmExecutionGate_enforcesMutualExclusionWithImageModel() {
        // V10: While image model is loading or generating, VLM cannot enter
        VlmExecutionGate.transitionTo(ModelSlotState.IMAGE_GENERATING, ownerId = "zimage", requestToken = "img-1")
        assertFalse(
            "VLM must not load while image model is occupying the slot",
            VlmExecutionGate.enterVlm("vlm-1")
        )

        // Release image model -> IDLE
        VlmExecutionGate.transitionTo(ModelSlotState.IDLE, ownerId = null, requestToken = null)

        // Now VLM can enter
        assertTrue(VlmExecutionGate.enterVlm("vlm-1"))
        assertEquals(ModelSlotState.VLM_LOADING, VlmExecutionGate.slotStatus.value.state)

        // V11: Concurrent VLM request while busy is rejected
        assertFalse("Second concurrent VLM request must be rejected", VlmExecutionGate.enterVlm("vlm-2"))

        // While VLM is busy, image model load is blocked
        assertTrue(VlmExecutionGate.imageLoadBlockReason() != null)

        VlmExecutionGate.markVlmAnalyzing("vlm-1")
        assertEquals(ModelSlotState.VLM_ANALYZING, VlmExecutionGate.slotStatus.value.state)

        VlmExecutionGate.markVlmUnloading("vlm-1")
        assertEquals(ModelSlotState.VLM_UNLOADING, VlmExecutionGate.slotStatus.value.state)

        VlmExecutionGate.leaveVlm()
        assertEquals(ModelSlotState.IDLE, VlmExecutionGate.slotStatus.value.state)
        assertEquals(null, VlmExecutionGate.imageLoadBlockReason())
    }

    @Test
    fun v12_referenceSourceHashChange_invalidatesBeforeGeneration() {
        val refFile = tempFolder.newFile("ref_poster.png")
        refFile.writeBytes("original-image-bytes-v1".toByteArray())

        val snapshotBefore = ReferenceSourceGuard.snapshotInputs(listOf(refFile.absolutePath))
        assertEquals(1, snapshotBefore.size)
        assertTrue(ReferenceSourceGuard.verifyUnchanged(snapshotBefore).isSuccess)

        // Modify reference file after VLM analysis (simulating changed/swapped reference image)
        refFile.writeBytes("modified-image-bytes-v2".toByteArray())
        val checkAfterMutation = ReferenceSourceGuard.verifyUnchanged(snapshotBefore)
        assertTrue("Changed reference image SHA-256 must be detected and rejected", checkAfterMutation.isFailure)
    }
}
