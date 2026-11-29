package com.example.quality

import android.graphics.BitmapFactory
import com.example.engine.PrecisionCompositeResult
import com.example.engine.ReferenceSourceGuard
import com.example.vlm.VisualPlan
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Deterministic Image Quality & Constraint Evaluator (Checkpoint P4 / Q01-Q05).
 *
 * Rules:
 * - Evaluates ONLY objectively verifiable criteria: output readability, dimensions,
 *   reference source file SHA-256 invariance, preserved region pixel equality, and
 *   exact text overlay application.
 * - NEVER fabricates a percentage accuracy score (no "95% accurate").
 * - Uses strict tri-state status: PASS, FAIL, UNKNOWN.
 * - Finite retry policy is opt-in, bounded to max 1..2 retries, and stays on the user's selected model.
 */
enum class CheckStatus {
    PASS,
    FAIL,
    UNKNOWN
}

data class QualityCheckItem(
    val checkId: String,
    val titleVi: String,
    val titleEn: String,
    val status: CheckStatus,
    val detailVi: String,
    val detailEn: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("checkId", checkId)
        put("titleVi", titleVi)
        put("titleEn", titleEn)
        put("status", status.name)
        put("detailVi", detailVi)
        put("detailEn", detailEn)
    }
}

data class QualityEvaluationReport(
    val overallStatus: CheckStatus,
    val checks: List<QualityCheckItem>,
    val summaryVi: String,
    val summaryEn: String,
    val retryRecommendedReason: String? = null
) {
    fun toJsonString(): String {
        return JSONObject().apply {
            put("overallStatus", overallStatus.name)
            put("summaryVi", summaryVi)
            put("summaryEn", summaryEn)
            put("retryRecommendedReason", retryRecommendedReason ?: "")
            put("checks", JSONArray().apply { checks.forEach { put(it.toJson()) } })
        }.toString()
    }
}

data class FiniteRetryDecision(
    val shouldRetry: Boolean,
    val nextAttemptNumber: Int,
    val nextSeed: Long,
    val forcePrecisionOverlay: Boolean,
    val reasonVi: String
)

object ImageQualityEvaluator {

    const val MAX_ALLOWED_RETRIES = 2

    fun evaluateOutput(
        outputFile: File,
        expectedWidth: Int,
        expectedHeight: Int,
        finalPrompt: String,
        requiredExactLiterals: List<String> = emptyList(),
        visualPlan: VisualPlan? = null,
        compositeResult: PrecisionCompositeResult? = null,
        referenceSnapshotsBefore: List<ReferenceSourceGuard.Input> = emptyList()
    ): QualityEvaluationReport {
        val checks = mutableListOf<QualityCheckItem>()

        // 1. Output file readability & non-empty check
        if (!outputFile.exists() || outputFile.length() <= 0L) {
            checks.add(
                QualityCheckItem(
                    checkId = "OUTPUT_FILE_READABLE",
                    titleVi = "Tệp ảnh đầu ra hợp lệ",
                    titleEn = "Output image file readable",
                    status = CheckStatus.FAIL,
                    detailVi = "Tệp ảnh đầu ra không tồn tại hoặc có dung lượng 0 byte.",
                    detailEn = "Output image file does not exist or is 0 bytes."
                )
            )
            return buildReport(checks)
        }

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(outputFile.absolutePath, boundsOpts)
        val actualW = boundsOpts.outWidth
        val actualH = boundsOpts.outHeight
        if (actualW <= 0 || actualH <= 0) {
            checks.add(
                QualityCheckItem(
                    checkId = "OUTPUT_FILE_READABLE",
                    titleVi = "Tệp ảnh đầu ra hợp lệ",
                    titleEn = "Output image file readable",
                    status = CheckStatus.FAIL,
                    detailVi = "Không thể giải mã header PNG/JPEG của ảnh đầu ra.",
                    detailEn = "Cannot decode output image header."
                )
            )
            return buildReport(checks)
        } else {
            checks.add(
                QualityCheckItem(
                    checkId = "OUTPUT_FILE_READABLE",
                    titleVi = "Tệp ảnh đầu ra hợp lệ",
                    titleEn = "Output image file readable",
                    status = CheckStatus.PASS,
                    detailVi = "Đã giải mã ảnh hợp lệ (${outputFile.length() / 1024} KB).",
                    detailEn = "Decoded valid image (${outputFile.length() / 1024} KB)."
                )
            )
        }

        // 2. Dimensions check
        val dimsMatch = actualW == expectedWidth && actualH == expectedHeight
        checks.add(
            QualityCheckItem(
                checkId = "DIMENSIONS_MATCH",
                titleVi = "Độ phân giải khớp yêu cầu",
                titleEn = "Output dimensions match request",
                status = if (dimsMatch) CheckStatus.PASS else CheckStatus.FAIL,
                detailVi = if (dimsMatch) "Đúng kích thước ${actualW}×${actualH} px."
                else "Kích thước thực tế ${actualW}×${actualH} px lệch với yêu cầu ${expectedWidth}×${expectedHeight} px.",
                detailEn = if (dimsMatch) "Exact dimensions ${actualW}×${actualH} px."
                else "Actual ${actualW}×${actualH} px differs from requested ${expectedWidth}×${expectedHeight} px."
            )
        )

        // 3. Reference source integrity check
        if (referenceSnapshotsBefore.isNotEmpty()) {
            val verify = ReferenceSourceGuard.verifyUnchanged(referenceSnapshotsBefore, outputFile)
            checks.add(
                QualityCheckItem(
                    checkId = "REFERENCE_SOURCE_INTACT",
                    titleVi = "Bảo toàn tệp ảnh tham chiếu gốc",
                    titleEn = "Original reference files untouched",
                    status = if (verify.isSuccess) CheckStatus.PASS else CheckStatus.FAIL,
                    detailVi = if (verify.isSuccess) "SHA-256 của ${referenceSnapshotsBefore.size} ảnh gốc không đổi."
                    else "Cảnh báo: ${verify.exceptionOrNull()?.message}",
                    detailEn = if (verify.isSuccess) "SHA-256 of ${referenceSnapshotsBefore.size} reference files unchanged."
                    else "Warning: ${verify.exceptionOrNull()?.message}"
                )
            )
        }

        // 4. Preserved regions check
        val expectedPreservedCount = visualPlan?.preservedRegions?.count {
            it.preserveMode != com.example.vlm.PreserveExecutionMode.PROMPT_ONLY
        } ?: 0
        if (expectedPreservedCount > 0) {
            val records = compositeResult?.preservedRegionRecords.orEmpty()
            val allMatched = records.size >= expectedPreservedCount && records.all { it.exactPixelMatch }
            checks.add(
                QualityCheckItem(
                    checkId = "PRESERVED_REGIONS_INTACT",
                    titleVi = "Bảo toàn vùng giữ nguyên (Logo/Icon/Mã)",
                    titleEn = "Preserved regions pixel match",
                    status = if (allMatched) CheckStatus.PASS else CheckStatus.FAIL,
                    detailVi = if (allMatched) "Đã ghép nguyên vẹn $expectedPreservedCount vùng giữ nguyên từ ảnh gốc (khớp SHA-256)."
                    else "Chưa ghép đủ hoặc lệch pixel vùng bảo toàn (${records.count { it.exactPixelMatch }}/$expectedPreservedCount).",
                    detailEn = if (allMatched) "Composited $expectedPreservedCount preserved regions with exact SHA-256 pixel match."
                    else "Missing or mismatched preserved regions (${records.count { it.exactPixelMatch }}/$expectedPreservedCount)."
                )
            )
        }

        // 5. Exact text / literal check
        val allRequiredTexts = (requiredExactLiterals + (visualPlan?.exactTexts?.map { it.text }.orEmpty()))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (allRequiredTexts.isNotEmpty()) {
            val appliedSet = compositeResult?.appliedExactTexts?.map { it.text }?.toSet().orEmpty()
            val missingFromPrompt = allRequiredTexts.filter { literal -> !finalPrompt.contains(literal) }
            val allAppliedByCompositor = allRequiredTexts.all { it in appliedSet }

            val textStatus = when {
                allAppliedByCompositor -> CheckStatus.PASS
                missingFromPrompt.isNotEmpty() -> CheckStatus.FAIL
                else -> CheckStatus.UNKNOWN
            }
            val detailVi = when (textStatus) {
                CheckStatus.PASS -> "Đã phủ chính xác từng ký tự (${allRequiredTexts.joinToString(", ")}) bằng PrecisionCompositor."
                CheckStatus.FAIL -> "Thiếu chuỗi bắt buộc trong prompt và chưa phủ lớp chữ: ${missingFromPrompt.joinToString(", ")}."
                CheckStatus.UNKNOWN -> "Chuỗi (${allRequiredTexts.joinToString(", ")}) có trong prompt nhưng do diffusion vẽ tự do (chưa xác minh OCR độc lập)."
            }
            val detailEn = when (textStatus) {
                CheckStatus.PASS -> "Rendered exact text literals (${allRequiredTexts.joinToString(", ")}) via PrecisionCompositor."
                CheckStatus.FAIL -> "Missing required literals in prompt and overlay: ${missingFromPrompt.joinToString(", ")}."
                CheckStatus.UNKNOWN -> "Literals (${allRequiredTexts.joinToString(", ")}) included in prompt without deterministic overlay/OCR."
            }
            checks.add(
                QualityCheckItem(
                    checkId = "EXACT_TEXT_VERIFICATION",
                    titleVi = "Đối chiếu chữ & mã số chính xác",
                    titleEn = "Exact text & code verification",
                    status = textStatus,
                    detailVi = detailVi,
                    detailEn = detailEn
                )
            )
        }

        return buildReport(checks)
    }

    /**
     * Evaluates whether a bounded retry should be performed.
     * Never retries more than [maxRetries] (capped at 2) and never switches models.
     */
    fun decideRetry(
        report: QualityEvaluationReport,
        autoRetryEnabled: Boolean,
        currentAttempt: Int,
        maxRetries: Int,
        currentSeed: Long
    ): FiniteRetryDecision {
        val cappedMax = maxRetries.coerceIn(0, MAX_ALLOWED_RETRIES)
        if (!autoRetryEnabled || cappedMax == 0) {
            return FiniteRetryDecision(
                shouldRetry = false,
                nextAttemptNumber = currentAttempt,
                nextSeed = currentSeed,
                forcePrecisionOverlay = false,
                reasonVi = "Tự động thử lại đang tắt."
            )
        }
        if (report.overallStatus != CheckStatus.FAIL) {
            return FiniteRetryDecision(
                shouldRetry = false,
                nextAttemptNumber = currentAttempt,
                nextSeed = currentSeed,
                forcePrecisionOverlay = false,
                reasonVi = "Ảnh đạt kiểm tra (${report.overallStatus.name}), không cần thử lại."
            )
        }
        if (currentAttempt >= cappedMax) {
            return FiniteRetryDecision(
                shouldRetry = false,
                nextAttemptNumber = currentAttempt,
                nextSeed = currentSeed,
                forcePrecisionOverlay = false,
                reasonVi = "Đã đạt giới hạn thử lại tối đa ($cappedMax lần)."
            )
        }

        val nextAttempt = currentAttempt + 1
        return FiniteRetryDecision(
            shouldRetry = true,
            nextAttemptNumber = nextAttempt,
            nextSeed = currentSeed + nextAttempt * 101L,
            forcePrecisionOverlay = true,
            reasonVi = "Thử lại lần $nextAttempt/$cappedMax trên cùng model với Precision Overlay (${report.retryRecommendedReason ?: "lỗi kiểm tra chất lượng"})."
        )
    }

    private fun buildReport(checks: List<QualityCheckItem>): QualityEvaluationReport {
        val failed = checks.filter { it.status == CheckStatus.FAIL }
        val unknowns = checks.filter { it.status == CheckStatus.UNKNOWN }
        val overall = when {
            failed.isNotEmpty() -> CheckStatus.FAIL
            unknowns.isNotEmpty() -> CheckStatus.UNKNOWN
            else -> CheckStatus.PASS
        }
        val summaryVi = when (overall) {
            CheckStatus.PASS -> "ĐẠT (${checks.size}/${checks.size} hạng mục xác minh)"
            CheckStatus.FAIL -> "KHÔNG ĐẠT (${failed.size} lỗi: ${failed.joinToString("; ") { it.titleVi }})"
            CheckStatus.UNKNOWN -> "CHƯA XÁC MINH ĐẦY ĐỦ (${unknowns.size} mục cần kiểm tra thủ công)"
        }
        val summaryEn = when (overall) {
            CheckStatus.PASS -> "PASS (${checks.size}/${checks.size} verified checks)"
            CheckStatus.FAIL -> "FAIL (${failed.size} failed: ${failed.joinToString("; ") { it.titleEn }})"
            CheckStatus.UNKNOWN -> "UNKNOWN (${unknowns.size} items need manual verification)"
        }
        return QualityEvaluationReport(
            overallStatus = overall,
            checks = checks,
            summaryVi = summaryVi,
            summaryEn = summaryEn,
            retryRecommendedReason = failed.firstOrNull()?.detailVi
        )
    }
}
