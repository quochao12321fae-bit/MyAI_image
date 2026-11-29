package com.example.engine

/**
 * A precise, testable contract for a MANUAL rectangular inpaint mask.
 * WHITE/true is editable; BLACK/false must be copied pixel-for-pixel from the source.
 * This is not semantic segmentation, identity recognition or VLM analysis.
 */
object StrictMaskPolicy {
    data class PixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun permitsEdit(x: Int, y: Int): Boolean = x >= left && x < right && y >= top && y < bottom
    }

    fun bounds(width: Int, height: Int, left: Float, top: Float, right: Float, bottom: Float): PixelBounds {
        require(width in 1..4096 && height in 1..4096) { "Invalid output dimensions" }
        require(listOf(left, top, right, bottom).all { it.isFinite() && it in 0f..1f }) { "Mask coordinates must be finite and normalized" }
        require(left < right && top < bottom) { "Mask must have a positive area" }
        return PixelBounds(
            (left * width).toInt().coerceIn(0, width),
            (top * height).toInt().coerceIn(0, height),
            kotlin.math.ceil(right.toDouble() * width).toInt().coerceIn(0, width),
            kotlin.math.ceil(bottom.toDouble() * height).toInt().coerceIn(0, height)
        )
    }

    /** Keep every source pixel outside the editable rectangle. */
    fun composeArgb(source: IntArray, generated: IntArray, width: Int, height: Int, bounds: PixelBounds): IntArray {
        require(source.size == width * height && generated.size == width * height) { "Pixel array size mismatch" }
        val result = source.clone()
        for (y in bounds.top until bounds.bottom) {
            for (x in bounds.left until bounds.right) {
                result[y * width + x] = generated[y * width + x]
            }
        }
        return result
    }
}
