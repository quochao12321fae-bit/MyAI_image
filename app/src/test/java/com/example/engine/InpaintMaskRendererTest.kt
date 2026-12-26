package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InpaintMaskRendererTest {
    @Test
    fun paintStrokeMakesOnlyPaintedPixelsEditableAndEraseRestoresProtection() {
        val strokes = listOf(
            InpaintMaskStroke(
                points = listOf(
                    NormalizedMaskPoint(0.20f, 0.50f),
                    NormalizedMaskPoint(0.80f, 0.50f)
                ),
                radius = 0.035f
            ),
            InpaintMaskStroke(
                points = listOf(NormalizedMaskPoint(0.50f, 0.50f)),
                radius = 0.025f,
                erase = true
            )
        )

        val bitmap = InpaintMaskRenderer.render(
            width = 200,
            height = 100,
            strokes = strokes,
            fallbackRect = RectF(0f, 0f, 1f, 1f)
        )
        try {
            assertEquals(Bitmap.Config.RGB_565, bitmap.config)
            assertEquals(Color.BLACK, bitmap.getPixel(10, 10))
            assertEquals(Color.WHITE, bitmap.getPixel(50, 50))
            assertEquals(Color.BLACK, bitmap.getPixel(100, 50))
            assertEquals(Color.WHITE, bitmap.getPixel(150, 50))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun exactCompositeUsesPaintedMaskPixelsAndPreservesUnpaintedAndErasedPixels() {
        val width = 100
        val height = 40
        val mask = InpaintMaskRenderer.render(
            width = width,
            height = height,
            strokes = listOf(
                InpaintMaskStroke(
                    points = listOf(
                        NormalizedMaskPoint(0.10f, 0.50f),
                        NormalizedMaskPoint(0.90f, 0.50f)
                    ),
                    radius = 0.08f
                ),
                InpaintMaskStroke(
                    points = listOf(NormalizedMaskPoint(0.50f, 0.50f)),
                    radius = 0.05f,
                    erase = true
                )
            ),
            fallbackRect = RectF(0.25f, 0.25f, 0.75f, 0.75f)
        )
        val sourceValue = Color.rgb(12, 34, 56)
        val generatedValue = Color.rgb(210, 180, 150)
        val source = IntArray(width) { sourceValue }
        val generated = IntArray(width) { generatedValue }
        val maskRow = IntArray(width)
        try {
            mask.getPixels(maskRow, 0, width, 0, height / 2, width, 1)
            StrictMaskPolicy.compositeMaskRow(source, generated, maskRow)

            assertEquals(generatedValue, source[20]) // Painted area changes.
            assertEquals(sourceValue, source[50])    // Eraser restores protection.
            assertEquals(generatedValue, source[80]) // Remaining stroke still changes.
        } finally {
            mask.recycle()
        }

        val untouchedRow = IntArray(width) { sourceValue }
        val untouchedMask = IntArray(width) { Color.BLACK }
        StrictMaskPolicy.compositeMaskRow(untouchedRow, generated, untouchedMask)
        assertTrue(untouchedRow.all { it == sourceValue })
    }

    @Test
    fun singleTapCreatesRoundEditableDotAndEmptyStrokesKeepLegacyRectangle() {
        val dotBitmap = InpaintMaskRenderer.render(
            width = 300,
            height = 500,
            strokes = listOf(
                InpaintMaskStroke(
                    points = listOf(NormalizedMaskPoint(0.5f, 0.5f)),
                    radius = 0.04f
                )
            ),
            fallbackRect = RectF(0.1f, 0.1f, 0.9f, 0.9f)
        )
        try {
            assertEquals(Color.WHITE, dotBitmap.getPixel(150, 250))
            assertEquals(Color.BLACK, dotBitmap.getPixel(20, 20))
        } finally {
            dotBitmap.recycle()
        }

        val fallback = InpaintMaskRenderer.render(
            width = 100,
            height = 100,
            strokes = emptyList(),
            fallbackRect = RectF(0.25f, 0.25f, 0.75f, 0.75f)
        )
        try {
            assertEquals(Color.WHITE, fallback.getPixel(50, 50))
            assertEquals(Color.BLACK, fallback.getPixel(10, 10))
        } finally {
            fallback.recycle()
        }
    }

    @Test
    fun brushHistorySupportsUndoRedoAndResetWithoutMutatingPriorSnapshots() {
        val history = InpaintMaskHistory()
        assertFalse(history.canUndo)
        val first = InpaintMaskStroke(
            points = listOf(NormalizedMaskPoint(0.1f, 0.2f), NormalizedMaskPoint(0.4f, 0.5f)),
            radius = 0.02f
        )
        val second = InpaintMaskStroke(
            points = listOf(NormalizedMaskPoint(0.8f, 0.8f)),
            radius = 0.05f,
            erase = true
        )

        history.add(first)
        val snapshot = history.strokes
        history.add(second)
        assertEquals(2, history.strokes.size)
        assertEquals(1, history.undo().size)
        assertTrue(history.canRedo)
        assertEquals(2, history.redo().size)
        assertEquals(1, snapshot.size)
        assertTrue(history.reset().isEmpty())
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
    }
}
