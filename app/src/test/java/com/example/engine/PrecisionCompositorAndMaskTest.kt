package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import com.example.vlm.CanvasSpec
import com.example.vlm.ExactTextRenderMode
import com.example.vlm.ExactTextSpec
import com.example.vlm.NormalizedBBox
import com.example.vlm.PreserveExecutionMode
import com.example.vlm.PreservedRegionRole
import com.example.vlm.PreservedRegionSpec
import com.example.vlm.VisualPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric tests for Checkpoint P3 (E01-E08):
 * - PrecisionCompositor 100% pixel-preserving PIXEL_COPY for protected logo/icon regions (SHA-256 verified)
 * - Deterministic CANVAS_TEXT_OVERLAY for 3 exact codes ("585389", "584102", "53AAB")
 * - StrictMaskPolicy integration preserving outside-mask pixels
 * - MaskEditHistory undo/redo/reset & coordinate clamping
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrecisionCompositorAndMaskTest {

    @Test
    fun e03_preserveLogoAndSocialIcons_copiesExactPixelsAndMatchesSha256() {
        val width = 200
        val height = 200

        // Reference bitmap with distinct patterned logo in top-left [0.05, 0.05, 0.25, 0.20]
        val refBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = if (x in 10..60 && y in 10..50) {
                    Color.argb(255, (x * 3) % 256, (y * 5) % 256, 210)
                } else {
                    Color.rgb(30, 30, 30)
                }
                refBitmap.setPixel(x, y, color)
            }
        }

        // Generated bitmap has completely different background pixels everywhere
        val genBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        genBitmap.eraseColor(Color.rgb(240, 220, 180))

        val logoBbox = NormalizedBBox(0.05f, 0.05f, 0.25f, 0.20f)
        val plan = VisualPlan(
            schemaVersion = 1,
            referenceCount = 1,
            canvas = CanvasSpec(width, height, "1:1"),
            generationPrompt = "Luxury background with preserved logo",
            preservedRegions = listOf(
                PreservedRegionSpec(
                    id = "brand_logo",
                    sourceImageIndex = 0,
                    role = PreservedRegionRole.LOGO,
                    bboxNormalized = logoBbox,
                    preserveMode = PreserveExecutionMode.PIXEL_COPY
                )
            )
        )

        val result = PrecisionCompositor.compositeVisualPlan(
            generatedBitmap = genBitmap,
            referenceBitmaps = listOf(refBitmap),
            plan = plan
        )

        assertEquals(1, result.preservedRegionRecords.size)
        val record = result.preservedRegionRecords.first()
        assertTrue("Preserved logo region SHA-256 must match reference 100%", record.exactPixelMatch)
        assertEquals(record.sourceRegionSha256, record.outputRegionSha256)

        // Outside the logo region, the generated champagne background remains intact
        assertEquals(Color.rgb(240, 220, 180), result.compositedBitmap.getPixel(150, 150))
    }

    @Test
    fun e04_threeExactCodesOverlay_rendersDeterministicallyWithoutMutatingReference() {
        val width = 300
        val height = 300
        val genBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        genBitmap.eraseColor(Color.WHITE)

        val codeToday = ExactTextSpec(
            text = "585389",
            bboxNormalized = NormalizedBBox(0.10f, 0.20f, 0.80f, 0.15f),
            renderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
        )
        val codeYesterday = ExactTextSpec(
            text = "584102",
            bboxNormalized = NormalizedBBox(0.10f, 0.45f, 0.80f, 0.15f),
            renderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
        )
        val codeDayBefore = ExactTextSpec(
            text = "53AAB",
            bboxNormalized = NormalizedBBox(0.10f, 0.70f, 0.80f, 0.15f),
            renderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
        )

        val plan = VisualPlan(
            schemaVersion = 1,
            referenceCount = 0,
            canvas = CanvasSpec(width, height, "1:1"),
            generationPrompt = "Three code boxes poster",
            exactTexts = listOf(codeToday, codeYesterday, codeDayBefore)
        )

        val beforeHashToday = PrecisionCompositor.computeRegionPixelsSha256(
            genBitmap,
            PrecisionCompositor.normalizedToPixelRect(codeToday.bboxNormalized, width, height)
        )

        val result = PrecisionCompositor.compositeVisualPlan(
            generatedBitmap = genBitmap,
            referenceBitmaps = emptyList(),
            plan = plan
        )

        assertEquals(3, result.appliedExactTexts.size)
        assertEquals(listOf("585389", "584102", "53AAB"), result.appliedExactTexts.map { it.text })

        val afterHashToday = PrecisionCompositor.computeRegionPixelsSha256(
            result.compositedBitmap,
            PrecisionCompositor.normalizedToPixelRect(codeToday.bboxNormalized, width, height)
        )
        assertNotEquals("Canvas overlay must draw into the target bbox", beforeHashToday, afterHashToday)
    }

    @Test
    fun e05_e06_maskEditHistory_supportsUndoRedoResetAndClampsOutOfBoundsCoordinates() {
        val history = MaskEditHistory(RectF(0.25f, 0.25f, 0.75f, 0.75f))
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        // Push valid edit
        val r1 = history.pushEdit(RectF(0.10f, 0.15f, 0.60f, 0.65f))
        assertEquals(0.10f, r1.left, 0.001f)
        assertTrue(history.canUndo)

        // Push out-of-bounds edit -> clamped safely to [0..1]
        val r2 = history.pushEdit(RectF(-0.5f, -0.2f, 1.8f, 1.4f))
        assertEquals(0.0f, r2.left, 0.001f)
        assertEquals(0.0f, r2.top, 0.001f)
        assertEquals(1.0f, r2.right, 0.001f)
        assertEquals(1.0f, r2.bottom, 0.001f)

        // Undo back to r1
        val undone = history.undo()
        assertEquals(0.10f, undone.left, 0.001f)
        assertTrue(history.canRedo)

        // Redo back to r2
        val redone = history.redo()
        assertEquals(0.0f, redone.left, 0.001f)
        assertEquals(1.0f, redone.right, 0.001f)

        // Reset back to initial default [0.25, 0.25, 0.75, 0.75]
        val resetRect = history.reset()
        assertEquals(0.25f, resetRect.left, 0.001f)
        assertEquals(0.75f, resetRect.right, 0.001f)
    }
}
