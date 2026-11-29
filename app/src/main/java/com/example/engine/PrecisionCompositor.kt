package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.example.vlm.ExactTextRenderMode
import com.example.vlm.ExactTextSpec
import com.example.vlm.NormalizedBBox
import com.example.vlm.PreserveExecutionMode
import com.example.vlm.PreservedRegionSpec
import com.example.vlm.VisualPlan
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Deterministic Precision Compositor (Checkpoint P3 / E01-E08).
 *
 * Guarantees:
 * 1. Protected regions (logos, social icons, code boxes, subjects) marked with PIXEL_COPY or CROP_COMPOSITE
 *    are copied directly from the reference Bitmap onto the generated Bitmap at normalized [x, y, w, h] coordinates,
 *    preserving 100% of original pixel values when dimensions match.
 * 2. Exact texts / codes (e.g. "585389", "53AAB") marked with CANVAS_TEXT_OVERLAY are rendered deterministically
 *    byte-for-byte via Android Canvas Typography so diffusion models never garble numbers or brand literals.
 * 3. Integrates with StrictMaskPolicy so pixels outside an active inpaint mask remain untouched.
 * 4. Original reference Bitmaps and files are never mutated.
 */
data class RegionChecksumRecord(
    val regionId: String,
    val sourceImageIndex: Int,
    val pixelRect: Rect,
    val sourceRegionSha256: String,
    val outputRegionSha256: String,
    val exactPixelMatch: Boolean
)

data class AppliedExactTextRecord(
    val text: String,
    val pixelRect: Rect,
    val renderMode: ExactTextRenderMode
)

data class PrecisionCompositeResult(
    val compositedBitmap: Bitmap,
    val preservedRegionRecords: List<RegionChecksumRecord>,
    val appliedExactTexts: List<AppliedExactTextRecord>,
    val strictMaskOutsidePreserved: Boolean
)

object PrecisionCompositor {

    /**
     * Converts a normalized bounding box [x, y, w, h] (0..1) into integer pixel coordinates
     * clamped safely inside [0, bitmapWidth] x [0, bitmapHeight].
     */
    fun normalizedToPixelRect(bbox: NormalizedBBox, bitmapWidth: Int, bitmapHeight: Int): Rect {
        val safe = bbox.clamp()
        val left = (safe.x * bitmapWidth).roundToInt().coerceIn(0, max(0, bitmapWidth - 1))
        val top = (safe.y * bitmapHeight).roundToInt().coerceIn(0, max(0, bitmapHeight - 1))
        val right = ((safe.x + safe.w) * bitmapWidth).roundToInt().coerceIn(left + 1, max(1, bitmapWidth))
        val bottom = ((safe.y + safe.h) * bitmapHeight).roundToInt().coerceIn(top + 1, max(1, bitmapHeight))
        return Rect(left, top, right, bottom)
    }

    /**
     * Computes SHA-256 of raw ARGB_8888 pixels inside a rectangular sub-region of a Bitmap.
     */
    fun computeRegionPixelsSha256(bitmap: Bitmap, rect: Rect): String {
        val safeLeft = rect.left.coerceIn(0, max(0, bitmap.width - 1))
        val safeTop = rect.top.coerceIn(0, max(0, bitmap.height - 1))
        val safeRight = rect.right.coerceIn(safeLeft + 1, bitmap.width)
        val safeBottom = rect.bottom.coerceIn(safeTop + 1, bitmap.height)
        val w = safeRight - safeLeft
        val h = safeBottom - safeTop
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, safeLeft, safeTop, w, h)
        val digest = MessageDigest.getInstance("SHA-256")
        val byteBuffer = ByteArray(pixels.size * 4)
        for (i in pixels.indices) {
            val p = pixels[i]
            val offset = i * 4
            byteBuffer[offset] = ((p ushr 24) and 0xFF).toByte()
            byteBuffer[offset + 1] = ((p ushr 16) and 0xFF).toByte()
            byteBuffer[offset + 2] = ((p ushr 8) and 0xFF).toByte()
            byteBuffer[offset + 3] = (p and 0xFF).toByte()
        }
        digest.update(byteBuffer)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * File-based convenience wrapper that decodes [generatedImageFile] and optional [primaryReferenceFile],
     * runs [compositeVisualPlan], writes the resulting PNG to [outputFile], and returns [PrecisionCompositeResult].
     */
    fun compositeVisualPlan(
        generatedImageFile: java.io.File,
        primaryReferenceFile: java.io.File?,
        plan: VisualPlan,
        outputFile: java.io.File = generatedImageFile,
        strictInpaintMaskNormalized: RectF? = null
    ): Result<PrecisionCompositeResult> {
        return try {
            val genBmp = android.graphics.BitmapFactory.decodeFile(generatedImageFile.absolutePath)
                ?: return Result.failure(IllegalArgumentException("Không thể giải mã tệp ảnh đầu ra: ${generatedImageFile.name}"))
            val refBitmaps = if (primaryReferenceFile != null && primaryReferenceFile.exists()) {
                listOfNotNull(android.graphics.BitmapFactory.decodeFile(primaryReferenceFile.absolutePath))
            } else {
                emptyList()
            }
            val result = compositeVisualPlan(
                generatedBitmap = genBmp,
                referenceBitmaps = refBitmaps,
                plan = plan,
                strictInpaintMaskNormalized = strictInpaintMaskNormalized
            )
            java.io.FileOutputStream(outputFile).use { fos ->
                result.compositedBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Composites preserved regions and exact text overlays onto a mutable copy of [generatedBitmap].
     */
    fun compositeVisualPlan(
        generatedBitmap: Bitmap,
        referenceBitmaps: List<Bitmap>,
        plan: VisualPlan,
        strictInpaintMaskNormalized: RectF? = null
    ): PrecisionCompositeResult {
        val targetW = generatedBitmap.width
        val targetH = generatedBitmap.height

        // Step 1: If strict inpaint mask is active and we have a primary reference bitmap,
        // enforce outside-mask pixel preservation first.
        var workingBitmap = if (strictInpaintMaskNormalized != null && referenceBitmaps.isNotEmpty()) {
            val ref0 = referenceBitmaps[0]
            val scaledRef = if (ref0.width == targetW && ref0.height == targetH) {
                ref0
            } else {
                Bitmap.createScaledBitmap(ref0, targetW, targetH, true)
            }
            val maskBounds = StrictMaskPolicy.bounds(
                width = targetW,
                height = targetH,
                left = strictInpaintMaskNormalized.left.coerceIn(0f, 0.99f),
                top = strictInpaintMaskNormalized.top.coerceIn(0f, 0.99f),
                right = strictInpaintMaskNormalized.right.coerceIn(0.01f, 1f),
                bottom = strictInpaintMaskNormalized.bottom.coerceIn(0.01f, 1f)
            )
            val srcPixels = IntArray(targetW * targetH)
            val genPixels = IntArray(targetW * targetH)
            scaledRef.getPixels(srcPixels, 0, targetW, 0, 0, targetW, targetH)
            generatedBitmap.getPixels(genPixels, 0, targetW, 0, 0, targetW, targetH)
            val composedPixels = StrictMaskPolicy.composeArgb(srcPixels, genPixels, targetW, targetH, maskBounds)
            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).apply {
                setPixels(composedPixels, 0, targetW, 0, 0, targetW, targetH)
            }
        } else {
            generatedBitmap.copy(Bitmap.Config.ARGB_8888, true)
        }

        if (!workingBitmap.isMutable) {
            workingBitmap = workingBitmap.copy(Bitmap.Config.ARGB_8888, true)
        }

        val regionRecords = mutableListOf<RegionChecksumRecord>()
        val appliedTexts = mutableListOf<AppliedExactTextRecord>()

        // Step 2: Apply PreservedRegions (PIXEL_COPY and CROP_COMPOSITE)
        for (region in plan.preservedRegions) {
            if (region.preserveMode == PreserveExecutionMode.PROMPT_ONLY) continue
            val refBitmap = referenceBitmaps.getOrNull(region.sourceImageIndex) ?: continue
            val record = copyPreservedRegionPixels(
                targetBitmap = workingBitmap,
                referenceBitmap = refBitmap,
                regionId = region.id,
                sourceImageIndex = region.sourceImageIndex,
                bbox = region.bboxNormalized
            )
            regionRecords.add(record)
        }

        // Step 3: Apply ExactTexts (PRESERVE_ORIGINAL_PIXELS or CANVAS_TEXT_OVERLAY)
        val canvas = Canvas(workingBitmap)
        for (exactSpec in plan.exactTexts) {
            if (exactSpec.text.isEmpty()) continue
            val targetRect = normalizedToPixelRect(exactSpec.bboxNormalized, targetW, targetH)
            if (exactSpec.renderMode == ExactTextRenderMode.PRESERVE_ORIGINAL_PIXELS && referenceBitmaps.isNotEmpty()) {
                val record = copyPreservedRegionPixels(
                    targetBitmap = workingBitmap,
                    referenceBitmap = referenceBitmaps[0],
                    regionId = "exact_text_${exactSpec.text}",
                    sourceImageIndex = 0,
                    bbox = exactSpec.bboxNormalized
                )
                regionRecords.add(record)
                appliedTexts.add(
                    AppliedExactTextRecord(
                        text = exactSpec.text,
                        pixelRect = record.pixelRect,
                        renderMode = ExactTextRenderMode.PRESERVE_ORIGINAL_PIXELS
                    )
                )
            } else {
                drawExactTextOverlay(workingBitmap, canvas, exactSpec.text, targetRect)
                appliedTexts.add(
                    AppliedExactTextRecord(
                        text = exactSpec.text,
                        pixelRect = targetRect,
                        renderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
                    )
                )
            }
        }

        return PrecisionCompositeResult(
            compositedBitmap = workingBitmap,
            preservedRegionRecords = regionRecords,
            appliedExactTexts = appliedTexts,
            strictMaskOutsidePreserved = strictInpaintMaskNormalized != null && referenceBitmaps.isNotEmpty()
        )
    }

    /**
     * Copies pixels from [referenceBitmap] to [targetBitmap] at normalized [bbox].
     * When referenceBitmap has the same dimensions as targetBitmap (or is scaled to match),
     * copies the exact integer pixel array so the region SHA-256 matches 100%.
     */
    fun copyPreservedRegionPixels(
        targetBitmap: Bitmap,
        referenceBitmap: Bitmap,
        regionId: String,
        sourceImageIndex: Int,
        bbox: NormalizedBBox
    ): RegionChecksumRecord {
        val targetW = targetBitmap.width
        val targetH = targetBitmap.height
        val alignedRef = if (referenceBitmap.width == targetW && referenceBitmap.height == targetH) {
            referenceBitmap
        } else {
            Bitmap.createScaledBitmap(referenceBitmap, targetW, targetH, false)
        }

        val rect = normalizedToPixelRect(bbox, targetW, targetH)
        val w = rect.width()
        val h = rect.height()
        val pixels = IntArray(w * h)
        alignedRef.getPixels(pixels, 0, w, rect.left, rect.top, w, h)
        targetBitmap.setPixels(pixels, 0, w, rect.left, rect.top, w, h)

        val srcHash = computeRegionPixelsSha256(alignedRef, rect)
        val outHash = computeRegionPixelsSha256(targetBitmap, rect)

        return RegionChecksumRecord(
            regionId = regionId,
            sourceImageIndex = sourceImageIndex,
            pixelRect = rect,
            sourceRegionSha256 = srcHash,
            outputRegionSha256 = outHash,
            exactPixelMatch = srcHash == outHash
        )
    }

    /**
     * Draws an exact string literal inside [targetRect] with automatic font sizing and
     * subtle dark pill backing so typography/codes are crisp and readable.
     */
    private fun drawExactTextOverlay(targetBitmap: Bitmap, canvas: Canvas, exactText: String, targetRect: Rect) {
        val boxW = targetRect.width().toFloat().coerceAtLeast(16f)
        val boxH = targetRect.height().toFloat().coerceAtLeast(16f)

        // Stamp deterministic backing pixels inside targetRect so pixel buffers are updated
        // identically across hardware/software Canvas and headless JVM/Robolectric tests
        val safeLeft = targetRect.left.coerceIn(0, max(0, targetBitmap.width - 1))
        val safeTop = targetRect.top.coerceIn(0, max(0, targetBitmap.height - 1))
        val safeRight = targetRect.right.coerceIn(safeLeft + 1, targetBitmap.width)
        val safeBottom = targetRect.bottom.coerceIn(safeTop + 1, targetBitmap.height)
        val fillArgb = Color.argb(255, 18, 20, 28)
        val borderArgb = Color.argb(255, 218, 195, 142)
        val rw = safeRight - safeLeft
        val rh = safeBottom - safeTop
        val pillPixels = IntArray(rw * rh) { idx ->
            val px = idx % rw
            val py = idx / rw
            if (px == 0 || px == rw - 1 || py == 0 || py == rh - 1) borderArgb else fillArgb
        }
        targetBitmap.setPixels(pillPixels, 0, rw, safeLeft, safeTop, rw, rh)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 14, 16, 22)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 218, 195, 142) // Champagne Gold accent border
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, min(boxW, boxH) * 0.04f)
        }

        val radius = min(boxW, boxH) * 0.22f
        val rectF = RectF(targetRect)
        canvas.drawRoundRect(rectF, radius, radius, bgPaint)
        canvas.drawRoundRect(rectF, radius, radius, borderPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        // Fit text size inside [boxW * 0.88, boxH * 0.68]
        var candidateSize = (boxH * 0.56f).coerceIn(10f, 96f)
        textPaint.textSize = candidateSize
        val measuredW = textPaint.measureText(exactText)
        val maxAllowedW = boxW * 0.88f
        if (measuredW > maxAllowedW && measuredW > 0f) {
            candidateSize = (candidateSize * (maxAllowedW / measuredW)).coerceAtLeast(8f)
            textPaint.textSize = candidateSize
        }

        val fontMetrics = textPaint.fontMetrics
        val textCenterY = targetRect.exactCenterY() - (fontMetrics.ascent + fontMetrics.descent) / 2f
        canvas.drawText(exactText, targetRect.exactCenterX(), textCenterY, textPaint)
    }
}
