package com.example.engine

import android.graphics.RectF

/**
 * Undo/Redo stack for normalized inpaint mask and region bounding boxes (Checkpoint P3 / E05).
 */
class MaskEditHistory(
    initialRect: RectF = RectF(0.25f, 0.25f, 0.75f, 0.75f),
    private val maxHistorySize: Int = 32
) {
    private val defaultRect = sanitize(initialRect)
    private val undoStack = ArrayDeque<RectF>()
    private val redoStack = ArrayDeque<RectF>()
    private var current: RectF = RectF(defaultRect)

    val currentRect: RectF
        get() = RectF(current)

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val historyDepth: Int
        get() = undoStack.size

    fun push(left: Float, top: Float, right: Float, bottom: Float): RectF =
        pushEdit(RectF(left, top, right, bottom))

    fun pushEdit(newRect: RectF): RectF {
        val sanitized = sanitize(newRect)
        if (isSameRect(current, sanitized)) return RectF(current)
        undoStack.addLast(RectF(current))
        while (undoStack.size > maxHistorySize) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        current = sanitized
        return RectF(current)
    }

    fun undo(): RectF {
        if (undoStack.isEmpty()) return RectF(current)
        redoStack.addLast(RectF(current))
        current = undoStack.removeLast()
        return RectF(current)
    }

    fun redo(): RectF {
        if (redoStack.isEmpty()) return RectF(current)
        undoStack.addLast(RectF(current))
        current = redoStack.removeLast()
        return RectF(current)
    }

    fun reset(): RectF {
        if (!isSameRect(current, defaultRect)) {
            undoStack.addLast(RectF(current))
            redoStack.clear()
        }
        current = RectF(defaultRect)
        return RectF(current)
    }

    companion object {
        fun sanitize(rect: RectF): RectF {
            val l = rect.left.coerceIn(0f, 0.95f)
            val t = rect.top.coerceIn(0f, 0.95f)
            val r = rect.right.coerceIn(l + 0.05f, 1f)
            val b = rect.bottom.coerceIn(t + 0.05f, 1f)
            return RectF(l, t, r, b)
        }

        private fun isSameRect(a: RectF, b: RectF): Boolean {
            val eps = 0.0005f
            return kotlin.math.abs(a.left - b.left) < eps &&
                kotlin.math.abs(a.top - b.top) < eps &&
                kotlin.math.abs(a.right - b.right) < eps &&
                kotlin.math.abs(a.bottom - b.bottom) < eps
        }
    }
}
