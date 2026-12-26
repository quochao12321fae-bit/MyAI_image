package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/**
 * Converts touch coordinates from the clipped, zoomable viewport into the
 * untransformed image coordinate system. graphicsLayer scales around its
 * center by default, so the center pivot must be included in the inverse.
 */
object MaskViewportTransform {
    fun screenToNormalized(
        position: Offset,
        size: Size,
        scale: Float,
        translation: Offset
    ): NormalizedMaskPoint {
        val width = size.width.coerceAtLeast(1f)
        val height = size.height.coerceAtLeast(1f)
        val safeScale = scale.takeIf { it.isFinite() && it > 0f } ?: 1f
        val localX = ((position.x - width / 2f - translation.x) / safeScale) + width / 2f
        val localY = ((position.y - height / 2f - translation.y) / safeScale) + height / 2f
        return NormalizedMaskPoint(
            x = (localX / width).coerceIn(0f, 1f),
            y = (localY / height).coerceIn(0f, 1f)
        )
    }

    /** Keep the point under the two-finger centroid stable while zooming. */
    fun zoomTranslation(
        centroid: Offset,
        pan: Offset,
        size: Size,
        currentTranslation: Offset,
        nextScale: Float,
        scaleFactor: Float
    ): Offset {
        val center = Offset(size.width / 2f, size.height / 2f)
        val relativeCentroid = centroid - center
        val next = relativeCentroid -
            (relativeCentroid - currentTranslation) * scaleFactor + pan
        val maxX = size.width * (nextScale.coerceAtLeast(1f) - 1f) / 2f
        val maxY = size.height * (nextScale.coerceAtLeast(1f) - 1f) / 2f
        return if (nextScale <= 1.001f) Offset.Zero else Offset(
            next.x.coerceIn(-maxX, maxX),
            next.y.coerceIn(-maxY, maxY)
        )
    }
}

/** A point measured against the exact source-image bounds, not the screen crop. */
data class NormalizedMaskPoint(
    val x: Float,
    val y: Float
) {
    fun sanitized(): NormalizedMaskPoint =
        NormalizedMaskPoint(
            x = if (x.isFinite()) x.coerceIn(0f, 1f) else 0f,
            y = if (y.isFinite()) y.coerceIn(0f, 1f) else 0f
        )
}

/**
 * radius is the brush radius as a fraction of the source image width.
 * White strokes are editable; black (erase) strokes restore protected pixels.
 */
data class InpaintMaskStroke(
    val points: List<NormalizedMaskPoint>,
    val radius: Float,
    val erase: Boolean = false
) {
    fun sanitized(): InpaintMaskStroke = copy(
        points = points.asSequence().take(MAX_POINTS_PER_STROKE).map { it.sanitized() }.toList(),
        radius = if (radius.isFinite()) radius.coerceIn(MIN_RADIUS, MAX_RADIUS) else MIN_RADIUS
    )

    companion object {
        const val MIN_RADIUS = 0.001f
        const val MAX_RADIUS = 0.20f
        const val MAX_POINTS_PER_STROKE = 8192
    }
}

/** Bounded immutable stroke history for the inpaint painter. */
class InpaintMaskHistory(private val maxHistorySize: Int = 32) {
    private val undoStack = ArrayDeque<List<InpaintMaskStroke>>()
    private val redoStack = ArrayDeque<List<InpaintMaskStroke>>()
    private var current: List<InpaintMaskStroke> = emptyList()

    val strokes: List<InpaintMaskStroke>
        get() = current

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    fun add(stroke: InpaintMaskStroke): List<InpaintMaskStroke> {
        val safe = stroke.sanitized()
        if (safe.points.isEmpty()) return current
        saveUndo()
        current = current + safe
        return current
    }

    fun undo(): List<InpaintMaskStroke> {
        if (undoStack.isEmpty()) return current
        redoStack.addLast(current)
        current = undoStack.removeLast()
        return current
    }

    fun redo(): List<InpaintMaskStroke> {
        if (redoStack.isEmpty()) return current
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        while (undoStack.size > maxHistorySize) undoStack.removeFirst()
        current = next
        return current
    }

    fun clear(): List<InpaintMaskStroke> {
        if (current.isNotEmpty()) {
            saveUndo()
            current = emptyList()
        }
        return current
    }

    fun reset(): List<InpaintMaskStroke> {
        undoStack.clear()
        redoStack.clear()
        current = emptyList()
        return current
    }

    private fun saveUndo() {
        undoStack.addLast(current)
        while (undoStack.size > maxHistorySize) undoStack.removeFirst()
        redoStack.clear()
    }
}

/**
 * Builds the binary mask consumed by Local Dream's /generate API.
 * Rendering is deliberately CPU/pixel based rather than Canvas based so the
 * resulting bytes are deterministic in Android and in the unit-test runtime.
 * White = editable; black = preserve.
 */
object InpaintMaskRenderer {
    private const val MAX_MASK_PIXELS = 16_777_216L // Supports a full 4096 × 4096 mask.

    fun render(
        width: Int,
        height: Int,
        strokes: List<InpaintMaskStroke>,
        fallbackRect: RectF
    ): Bitmap {
        require(width > 0 && height > 0) { "Kích thước mask không hợp lệ." }
        val pixelCount = width.toLong() * height.toLong()
        require(pixelCount <= MAX_MASK_PIXELS) {
            "Mask vượt giới hạn 4096 × 4096 pixel để bảo vệ bộ nhớ."
        }

        // The mask is strictly binary (editable white / protected black). RGB_565
        // preserves both values exactly while halving both the raster buffer and bitmap
        // footprint compared with ARGB_8888 on large reference images.
        val pixels = ShortArray(pixelCount.toInt())
        if (strokes.isEmpty()) {
            val rect = MaskEditHistory.sanitize(fallbackRect)
            val left = kotlin.math.floor(rect.left * width).toInt().coerceIn(0, width)
            val top = kotlin.math.floor(rect.top * height).toInt().coerceIn(0, height)
            val right = kotlin.math.ceil(rect.right * width).toInt().coerceIn(0, width)
            val bottom = kotlin.math.ceil(rect.bottom * height).toInt().coerceIn(0, height)
            for (y in top until bottom) {
                val row = y * width
                for (x in left until right) pixels[row + x] = (-1).toShort()
            }
            return createBinaryMaskBitmap(width, height, pixels)
        }

        strokes.forEach { rawStroke ->
            val stroke = rawStroke.sanitized()
            val points = stroke.points
            if (points.isEmpty()) return@forEach

            val color = if (stroke.erase) 0.toShort() else (-1).toShort()
            val radius = (stroke.radius * width).coerceAtLeast(0.5f)
            if (points.size == 1) {
                val point = points.single()
                paintDisk(
                    pixels = pixels,
                    width = width,
                    height = height,
                    centerX = point.x * width,
                    centerY = point.y * height,
                    radius = radius,
                    color = color
                )
            } else {
                for (index in 1 until points.size) {
                    val from = points[index - 1]
                    val to = points[index]
                    paintCapsule(
                        pixels = pixels,
                        width = width,
                        height = height,
                        startX = from.x * width,
                        startY = from.y * height,
                        endX = to.x * width,
                        endY = to.y * height,
                        radius = radius,
                        color = color
                    )
                }
            }
        }
        return createBinaryMaskBitmap(width, height, pixels)
    }

    private fun createBinaryMaskBitmap(width: Int, height: Int, pixels: ShortArray): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        bitmap.copyPixelsFromBuffer(java.nio.ShortBuffer.wrap(pixels))
        return bitmap
    }

    private fun paintDisk(
        pixels: ShortArray,
        width: Int,
        height: Int,
        centerX: Float,
        centerY: Float,
        radius: Float,
        color: Short
    ) {
        paintCapsule(
            pixels, width, height,
            centerX, centerY, centerX, centerY,
            radius, color
        )
    }

    /** Rasterizes a round-capped line segment (a capsule) at pixel centers. */
    private fun paintCapsule(
        pixels: ShortArray,
        width: Int,
        height: Int,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        radius: Float,
        color: Short
    ) {
        val left = kotlin.math.floor(minOf(startX, endX) - radius - 0.5f)
            .toInt().coerceIn(0, width - 1)
        val right = kotlin.math.ceil(maxOf(startX, endX) + radius - 0.5f)
            .toInt().coerceIn(0, width - 1)
        val top = kotlin.math.floor(minOf(startY, endY) - radius - 0.5f)
            .toInt().coerceIn(0, height - 1)
        val bottom = kotlin.math.ceil(maxOf(startY, endY) + radius - 0.5f)
            .toInt().coerceIn(0, height - 1)

        val dx = endX - startX
        val dy = endY - startY
        val lengthSquared = dx * dx + dy * dy
        val radiusSquared = radius * radius

        for (y in top..bottom) {
            val sampleY = y + 0.5f
            val row = y * width
            for (x in left..right) {
                val sampleX = x + 0.5f
                val t = if (lengthSquared <= 0.000001f) {
                    0f
                } else {
                    (((sampleX - startX) * dx + (sampleY - startY) * dy) /
                        lengthSquared).coerceIn(0f, 1f)
                }
                val nearestX = startX + t * dx
                val nearestY = startY + t * dy
                val distanceX = sampleX - nearestX
                val distanceY = sampleY - nearestY
                if (distanceX * distanceX + distanceY * distanceY <= radiusSquared) {
                    pixels[row + x] = color
                }
            }
        }
    }
}
