package com.example.vlm

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * VisualPlan v1 Schema & Parser matching DOCS/07_LAYOUT_SCHEMA.json.
 * Supports normalized bounding boxes [x, y, w, h] in 0.0..1.0, preserved regions,
 * editable regions, byte-for-byte exact texts, and explicit uncertainties.
 */
data class NormalizedBBox(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float
) {
    fun isValid(): Boolean {
        if (!x.isFinite() || !y.isFinite() || !w.isFinite() || !h.isFinite()) return false
        if (x < 0f || x > 1f || y < 0f || y > 1f) return false
        if (w < 0.001f || w > 1f || h < 0.001f || h > 1f) return false
        if (x + w > 1.0001f || y + h > 1.0001f) return false
        return true
    }

    fun clamp(): NormalizedBBox {
        val cx = x.coerceIn(0f, 0.999f)
        val cy = y.coerceIn(0f, 0.999f)
        val cw = w.coerceIn(0.001f, (1f - cx).coerceAtLeast(0.001f))
        val ch = h.coerceIn(0.001f, (1f - cy).coerceAtLeast(0.001f))
        return NormalizedBBox(cx, cy, cw, ch)
    }

    fun toJsonArray(): JSONArray = JSONArray().apply {
        put(x.toDouble())
        put(y.toDouble())
        put(w.toDouble())
        put(h.toDouble())
    }

    companion object {
        fun fromJsonArray(arr: JSONArray?): NormalizedBBox? {
            if (arr == null || arr.length() != 4) return null
            val x = arr.optDouble(0, Double.NaN).toFloat()
            val y = arr.optDouble(1, Double.NaN).toFloat()
            val w = arr.optDouble(2, Double.NaN).toFloat()
            val h = arr.optDouble(3, Double.NaN).toFloat()
            val box = NormalizedBBox(x, y, w, h)
            return if (box.isValid()) box else null
        }
    }
}

data class CanvasSpec(
    val width: Int,
    val height: Int,
    val aspectRatio: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("width", width)
        put("height", height)
        put("aspectRatio", aspectRatio)
    }
}

data class VisualObjectBox(
    val id: String,
    val label: String,
    val sourceImageIndex: Int,
    val bboxNormalized: NormalizedBBox
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("sourceImageIndex", sourceImageIndex)
        put("bboxNormalized", bboxNormalized.toJsonArray())
    }
}

enum class PreservedRegionRole(val wireName: String) {
    SUBJECT("subject"),
    LOGO("logo"),
    SOCIAL_ICON("social_icon"),
    CODE_BOX("code_box"),
    BACKGROUND("background"),
    CUSTOM("custom");

    companion object {
        fun fromWire(value: String?): PreservedRegionRole =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: CUSTOM
    }
}

enum class PreserveExecutionMode(val wireName: String) {
    PIXEL_COPY("pixel_copy"),
    CROP_COMPOSITE("crop_composite"),
    PROMPT_ONLY("prompt_only");

    companion object {
        fun fromWire(value: String?): PreserveExecutionMode =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: PIXEL_COPY
    }
}

data class PreservedRegionSpec(
    val id: String,
    val sourceImageIndex: Int,
    val role: PreservedRegionRole,
    val bboxNormalized: NormalizedBBox,
    val preserveMode: PreserveExecutionMode
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("sourceImageIndex", sourceImageIndex)
        put("role", role.wireName)
        put("bboxNormalized", bboxNormalized.toJsonArray())
        put("preserveMode", preserveMode.wireName)
    }
}

data class EditableRegionSpec(
    val id: String,
    val bboxNormalized: NormalizedBBox,
    val instruction: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("bboxNormalized", bboxNormalized.toJsonArray())
        put("instruction", instruction)
    }
}

enum class ExactTextRenderMode(val wireName: String) {
    CANVAS_TEXT_OVERLAY("canvas_text_overlay"),
    PRESERVE_ORIGINAL_PIXELS("preserve_original_pixels");

    companion object {
        fun fromWire(value: String?): ExactTextRenderMode =
            entries.firstOrNull { it.wireName.equals(value?.trim(), ignoreCase = true) } ?: CANVAS_TEXT_OVERLAY
    }
}

data class ExactTextSpec(
    val text: String,
    val bboxNormalized: NormalizedBBox,
    val caseSensitive: Boolean = true,
    val mustMatchExactly: Boolean = true,
    val renderMode: ExactTextRenderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("text", text)
        put("bboxNormalized", bboxNormalized.toJsonArray())
        put("caseSensitive", caseSensitive)
        put("mustMatchExactly", mustMatchExactly)
        put("renderMode", renderMode.wireName)
    }
}

data class VisualPlan(
    val schemaVersion: Int = 1,
    val referenceCount: Int,
    val canvas: CanvasSpec,
    val generationPrompt: String,
    val negativePrompt: String = "",
    val sceneSummary: String = "",
    val imageObservations: List<String> = emptyList(),
    val objects: List<VisualObjectBox> = emptyList(),
    val preservedRegions: List<PreservedRegionSpec> = emptyList(),
    val editableRegions: List<EditableRegionSpec> = emptyList(),
    val exactTexts: List<ExactTextSpec> = emptyList(),
    val uncertainties: List<String> = emptyList()
) {
    fun toJsonString(indentSpaces: Int = 0): String {
        val root = JSONObject().apply {
            put("schemaVersion", schemaVersion)
            put("referenceCount", referenceCount)
            put("canvas", canvas.toJson())
            put("generationPrompt", generationPrompt)
            put("negativePrompt", negativePrompt)
            put("sceneSummary", sceneSummary)
            put("imageObservations", JSONArray(imageObservations))
            put("objects", JSONArray().apply { objects.forEach { put(it.toJson()) } })
            put("preservedRegions", JSONArray().apply { preservedRegions.forEach { put(it.toJson()) } })
            put("editableRegions", JSONArray().apply { editableRegions.forEach { put(it.toJson()) } })
            put("exactTexts", JSONArray().apply { exactTexts.forEach { put(it.toJson()) } })
            put("uncertainties", JSONArray(uncertainties))
        }
        return if (indentSpaces > 0) root.toString(indentSpaces) else root.toString()
    }
}

sealed class VisualPlanParseResult {
    data class Success(val plan: VisualPlan) : VisualPlanParseResult()
    data class Failure(val errorReason: String, val isTruncated: Boolean) : VisualPlanParseResult()
}

object VisualPlanParser {

    /**
     * Parses raw VLM output into a validated VisualPlan v1.
     * Supports both strict v1 camelCase keys (DOCS/07_LAYOUT_SCHEMA.json) and
     * legacy snake_case keys from earlier GenieX prompts, while enforcing:
     * - Non-truncated JSON object boundaries
     * - Valid normalized bounding boxes [x, y, w, h] in 0..1
     * - Valid sourceImageIndex within referenceCount
     * - Byte-for-byte preservation of requiredExactTexts from user prompt/form
     */
    fun parse(
        rawOutput: String,
        expectedReferenceCount: Int = 0,
        defaultWidth: Int = 1024,
        defaultHeight: Int = 1024,
        requiredExactTexts: List<String> = emptyList()
    ): VisualPlanParseResult {
        val trimmed = rawOutput.trim()
        if (trimmed.isEmpty()) {
            return VisualPlanParseResult.Failure("VLM trả về chuỗi rỗng.", isTruncated = true)
        }

        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) {
            return VisualPlanParseResult.Failure(
                "Đầu ra VLM bị cắt cụt hoặc thiếu dấu đóng ngoặc JSON '}'.",
                isTruncated = true
            )
        }

        val jsonSlice = trimmed.substring(start, end + 1)
        val json = try {
            JSONObject(jsonSlice)
        } catch (e: Exception) {
            return VisualPlanParseResult.Failure(
                "JSON từ VLM không hợp lệ hoặc bị cắt giữa chừng: ${e.message}",
                isTruncated = true
            )
        }

        val schemaVersion = json.optInt("schemaVersion", 1)
        if (schemaVersion != 1) {
            return VisualPlanParseResult.Failure(
                "schemaVersion không được hỗ trợ: $schemaVersion (yêu cầu 1).",
                isTruncated = false
            )
        }

        val refCount = json.optInt("referenceCount", expectedReferenceCount).coerceIn(0, 8)
        val effectiveMaxRefIndex = maxOf(refCount, expectedReferenceCount)

        // Canvas parsing
        val canvasObj = json.optJSONObject("canvas")
        val width = (canvasObj?.optInt("width", defaultWidth) ?: defaultWidth).coerceIn(256, 4096)
        val height = (canvasObj?.optInt("height", defaultHeight) ?: defaultHeight).coerceIn(256, 4096)
        val aspectRatio = canvasObj?.optString("aspectRatio")?.takeIf { it.isNotBlank() }
            ?: inferAspectRatio(width, height)
        val canvas = CanvasSpec(width = width, height = height, aspectRatio = aspectRatio)

        // Prompt & summary (support both camelCase v1 and legacy snake_case)
        val generationPrompt = json.optString("generationPrompt")
            .ifBlank { json.optString("generation_prompt") }
            .trim()
        if (generationPrompt.isEmpty()) {
            return VisualPlanParseResult.Failure(
                "VisualPlan thiếu trường bắt buộc 'generationPrompt'.",
                isTruncated = false
            )
        }

        val negativePrompt = json.optString("negativePrompt")
            .ifBlank { json.optString("negative_prompt") }
            .trim()
        val sceneSummary = json.optString("sceneSummary")
            .ifBlank { json.optString("scene_summary") }
            .trim()

        val imageObservations = parseStringList(
            json.optJSONArray("imageObservations") ?: json.optJSONArray("image_observations")
        )
        val uncertainties = parseStringList(json.optJSONArray("uncertainties")).toMutableList()

        // Objects
        val objects = mutableListOf<VisualObjectBox>()
        val objectsArr = json.optJSONArray("objects")
        if (objectsArr != null) {
            for (i in 0 until objectsArr.length()) {
                val item = objectsArr.optJSONObject(i) ?: continue
                val id = item.optString("id").trim().ifBlank { "obj_$i" }
                val label = item.optString("label").trim()
                val srcIdx = item.optInt("sourceImageIndex", 0)
                val bbox = NormalizedBBox.fromJsonArray(item.optJSONArray("bboxNormalized"))
                    ?: return VisualPlanParseResult.Failure(
                        "Tọa độ bboxNormalized của object '$id' không hợp lệ (ngoài khoảng 0..1).",
                        isTruncated = false
                    )
                if (effectiveMaxRefIndex > 0 && (srcIdx < 0 || srcIdx >= effectiveMaxRefIndex)) {
                    return VisualPlanParseResult.Failure(
                        "sourceImageIndex=$srcIdx của object '$id' vượt quá số ảnh tham chiếu ($effectiveMaxRefIndex).",
                        isTruncated = false
                    )
                }
                if (label.isNotEmpty()) {
                    objects.add(VisualObjectBox(id, label, srcIdx.coerceAtLeast(0), bbox))
                }
            }
        }

        // Preserved regions
        val preservedRegions = mutableListOf<PreservedRegionSpec>()
        val preservedArr = json.optJSONArray("preservedRegions")
        if (preservedArr != null) {
            for (i in 0 until preservedArr.length()) {
                val item = preservedArr.optJSONObject(i) ?: continue
                val id = item.optString("id").trim().ifBlank { "preserve_$i" }
                val srcIdx = item.optInt("sourceImageIndex", 0)
                val role = PreservedRegionRole.fromWire(item.optString("role"))
                val mode = PreserveExecutionMode.fromWire(item.optString("preserveMode"))
                val bbox = NormalizedBBox.fromJsonArray(item.optJSONArray("bboxNormalized"))
                    ?: return VisualPlanParseResult.Failure(
                        "Tọa độ bboxNormalized của preservedRegion '$id' không hợp lệ.",
                        isTruncated = false
                    )
                if (effectiveMaxRefIndex > 0 && (srcIdx < 0 || srcIdx >= effectiveMaxRefIndex)) {
                    return VisualPlanParseResult.Failure(
                        "sourceImageIndex=$srcIdx của preservedRegion '$id' vượt quá số ảnh tham chiếu ($effectiveMaxRefIndex).",
                        isTruncated = false
                    )
                }
                preservedRegions.add(
                    PreservedRegionSpec(
                        id = id,
                        sourceImageIndex = srcIdx.coerceAtLeast(0),
                        role = role,
                        bboxNormalized = bbox,
                        preserveMode = mode
                    )
                )
            }
        }

        // Legacy must_preserve compatibility
        val legacyMustPreserve = parseStringList(json.optJSONArray("must_preserve"))
        if (preservedRegions.isEmpty() && legacyMustPreserve.isNotEmpty() && effectiveMaxRefIndex > 0) {
            legacyMustPreserve.forEachIndexed { idx, desc ->
                val role = when {
                    desc.contains("logo", ignoreCase = true) -> PreservedRegionRole.LOGO
                    desc.contains("icon", ignoreCase = true) || desc.contains("social", ignoreCase = true) -> PreservedRegionRole.SOCIAL_ICON
                    desc.contains("code", ignoreCase = true) || desc.contains("mã", ignoreCase = true) -> PreservedRegionRole.CODE_BOX
                    else -> PreservedRegionRole.CUSTOM
                }
                preservedRegions.add(
                    PreservedRegionSpec(
                        id = "legacy_preserve_$idx",
                        sourceImageIndex = 0,
                        role = role,
                        bboxNormalized = NormalizedBBox(0.05f, 0.05f, 0.25f, 0.15f),
                        preserveMode = PreserveExecutionMode.PROMPT_ONLY
                    )
                )
            }
        }

        // Editable regions
        val editableRegions = mutableListOf<EditableRegionSpec>()
        val editableArr = json.optJSONArray("editableRegions")
        if (editableArr != null) {
            for (i in 0 until editableArr.length()) {
                val item = editableArr.optJSONObject(i) ?: continue
                val id = item.optString("id").trim().ifBlank { "edit_$i" }
                val instruction = item.optString("instruction").trim()
                val bbox = NormalizedBBox.fromJsonArray(item.optJSONArray("bboxNormalized"))
                    ?: return VisualPlanParseResult.Failure(
                        "Tọa độ bboxNormalized của editableRegion '$id' không hợp lệ.",
                        isTruncated = false
                    )
                if (instruction.isNotEmpty()) {
                    editableRegions.add(EditableRegionSpec(id, bbox, instruction))
                }
            }
        }

        // Exact texts
        val exactTexts = mutableListOf<ExactTextSpec>()
        val exactArr = json.optJSONArray("exactTexts")
        if (exactArr != null) {
            for (i in 0 until exactArr.length()) {
                val item = exactArr.optJSONObject(i) ?: continue
                val textVal = item.optString("text")
                if (textVal.isEmpty()) continue
                val bbox = NormalizedBBox.fromJsonArray(item.optJSONArray("bboxNormalized"))
                    ?: return VisualPlanParseResult.Failure(
                        "Tọa độ bboxNormalized của exactText '$textVal' không hợp lệ.",
                        isTruncated = false
                    )
                exactTexts.add(
                    ExactTextSpec(
                        text = textVal,
                        bboxNormalized = bbox,
                        caseSensitive = item.optBoolean("caseSensitive", true),
                        mustMatchExactly = item.optBoolean("mustMatchExactly", true),
                        renderMode = ExactTextRenderMode.fromWire(item.optString("renderMode"))
                    )
                )
            }
        }

        // Guarantee byte-for-byte preservation of requiredExactTexts from user input
        requiredExactTexts.forEachIndexed { idx, requiredLiteral ->
            val literal = requiredLiteral.trim()
            if (literal.isNotEmpty() && exactTexts.none { it.text == literal }) {
                // If VLM mutated case/digits of a required literal, replace or append the exact user literal
                val mutatedIndex = exactTexts.indexOfFirst { it.text.equals(literal, ignoreCase = true) }
                if (mutatedIndex >= 0) {
                    val existing = exactTexts[mutatedIndex]
                    exactTexts[mutatedIndex] = existing.copy(text = literal)
                } else {
                    val defaultY = (0.82f - idx * 0.10f).coerceIn(0.05f, 0.85f)
                    exactTexts.add(
                        ExactTextSpec(
                            text = literal,
                            bboxNormalized = NormalizedBBox(0.10f, defaultY, 0.80f, 0.10f),
                            caseSensitive = true,
                            mustMatchExactly = true,
                            renderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
                        )
                    )
                }
            }
        }

        return VisualPlanParseResult.Success(
            VisualPlan(
                schemaVersion = 1,
                referenceCount = maxOf(refCount, expectedReferenceCount),
                canvas = canvas,
                generationPrompt = generationPrompt,
                negativePrompt = negativePrompt,
                sceneSummary = sceneSummary,
                imageObservations = imageObservations,
                objects = objects,
                preservedRegions = preservedRegions,
                editableRegions = editableRegions,
                exactTexts = exactTexts,
                uncertainties = uncertainties
            )
        )
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }

    fun inferAspectRatio(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "1:1"
        val r = width.toFloat() / height.toFloat()
        return when {
            abs(r - 1f) < 0.05f -> "1:1"
            abs(r - 4f / 3f) < 0.06f -> "4:3"
            abs(r - 3f / 4f) < 0.06f -> "3:4"
            abs(r - 16f / 9f) < 0.08f -> "16:9"
            abs(r - 9f / 16f) < 0.08f -> "9:16"
            else -> "$width:$height"
        }
    }
}
