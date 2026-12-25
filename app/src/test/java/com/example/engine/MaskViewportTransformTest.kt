package com.example.engine

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class MaskViewportTransformTest {
    @Test
    fun screenToNormalizedAccountsForCenterPivotWhenZoomed() {
        val size = Size(200f, 100f)
        val center = MaskViewportTransform.screenToNormalized(
            position = Offset(100f, 50f),
            size = size,
            scale = 2f,
            translation = Offset.Zero
        )
        assertEquals(0.5f, center.x, 0.0001f)
        assertEquals(0.5f, center.y, 0.0001f)

        val topLeftOfSource = MaskViewportTransform.screenToNormalized(
            position = Offset(0f, 0f),
            size = size,
            scale = 2f,
            translation = Offset.Zero
        )
        assertEquals(0.25f, topLeftOfSource.x, 0.0001f)
        assertEquals(0.25f, topLeftOfSource.y, 0.0001f)
    }

    @Test
    fun screenToNormalizedReversesCenterPivotTranslation() {
        val point = MaskViewportTransform.screenToNormalized(
            position = Offset(120f, 60f),
            size = Size(200f, 100f),
            scale = 2f,
            translation = Offset(20f, 10f)
        )
        assertEquals(0.5f, point.x, 0.0001f)
        assertEquals(0.5f, point.y, 0.0001f)
    }

    @Test
    fun zoomKeepsPointUnderGestureCentroidAndClampsToViewportEdges() {
        val next = MaskViewportTransform.zoomTranslation(
            centroid = Offset(50f, 25f),
            pan = Offset.Zero,
            size = Size(200f, 100f),
            currentTranslation = Offset.Zero,
            nextScale = 2f,
            scaleFactor = 2f
        )
        assertEquals(50f, next.x, 0.0001f)
        assertEquals(25f, next.y, 0.0001f)

        val clamped = MaskViewportTransform.zoomTranslation(
            centroid = Offset(100f, 50f),
            pan = Offset(500f, -500f),
            size = Size(200f, 100f),
            currentTranslation = Offset.Zero,
            nextScale = 2f,
            scaleFactor = 2f
        )
        assertEquals(100f, clamped.x, 0.0001f)
        assertEquals(-50f, clamped.y, 0.0001f)
    }
}
