package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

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
 * Builds the exact 8-bit mask consumed by Local Dream's /generate API.
 * The generated mask uses full source dimensions: white = editable, black = preserve.
 */
object InpaintMaskRenderer {
    fun render(
        width: Int,
        height: Int,
        strokes: List<InpaintMaskStroke>,
        fallbackRect: RectF
    ): Bitmap {
        require(width > 0 && height > 0) { "Kích thước mask không hợp lệ." }
        require(width.toLong() * height.toLong() <= 64L * 1024L * 1024L) {
            "Mask quá lớn để dựng an toàn trong bộ nhớ."
        }

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLACK)

            if (strokes.isEmpty()) {
                val safeRect = MaskEditHistory.sanitize(fallbackRect)
                val rect = RectF(
                    safeRect.left * width,
                    safeRect.top * height,
                    safeRect.right * width,
                    safeRect.bottom * height
                )
                canvas.drawRect(rect, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                })
                return@also
            }

            strokes.forEach { rawStroke ->
                val stroke = rawStroke.sanitized()
                if (stroke.points.isEmpty()) return@forEach
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (stroke.erase) Color.BLACK else Color.WHITE
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = (stroke.radius * 2f * width).coerceAtLeast(1f)
                }
                val first = stroke.points.first()
                val firstX = first.x * width
                val firstY = first.y * height
                if (stroke.points.size == 1) {
                    val dotPaint = Paint(paint).apply { style = Paint.Style.FILL }
                    canvas.drawCircle(firstX, firstY, paint.strokeWidth / 2f, dotPaint)
                } else {
                    val path = Path().apply {
                        moveTo(firstX, firstY)
                        stroke.points.drop(1).forEach { point ->
                            lineTo(point.x * width, point.y * height)
                        }
                    }
                    // Round caps make each painted segment continuous and avoid gaps
                    // between touch samples at low sampling rates.
                    canvas.drawPath(path, paint)
                }
            }
        }
    }
}
