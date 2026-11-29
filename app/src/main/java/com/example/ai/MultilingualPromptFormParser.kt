package com.example.ai

import com.example.vlm.CanvasSpec
import com.example.vlm.EditableRegionSpec
import com.example.vlm.ExactTextRenderMode
import com.example.vlm.ExactTextSpec
import com.example.vlm.NormalizedBBox
import com.example.vlm.PreserveExecutionMode
import com.example.vlm.PreservedRegionRole
import com.example.vlm.PreservedRegionSpec
import com.example.vlm.VisualPlan
import com.example.vlm.VisualPlanParser
import org.json.JSONArray
import org.json.JSONObject

/**
 * Multi-language User Prompt & Structured Form Parser (DOCS/08_FORM_NGUOI_DUNG_MAU.json).
 * Supports Vietnamese (vi), English (en), Brazilian Portuguese (pt-BR), and Simplified Chinese (zh-CN).
 *
 * Rules:
 * - Never fabricates image observations when no VLM has run.
 * - Preserves exactTexts (codes like "585389", "53AAB", brand names, phone numbers) byte-for-byte.
 * - Converts either a structured JSON user form or a natural language prompt into a deterministic
 *   StructuredUserForm and optional baseline VisualPlan v1.
 */
data class StructuredUserForm(
    val language: String = "vi",
    val taskType: String = "TEXT_TO_IMAGE",
    val mainSubject: String = "",
    val background: String = "",
    val lighting: String = "",
    val colorPalette: String = "",
    val preserveFromReference: List<String> = emptyList(),
    val exactTexts: List<String> = emptyList(),
    val forbiddenChanges: List<String> = emptyList(),
    val outputWidth: Int? = null,
    val outputHeight: Int? = null,
    val aspectRatioOverride: String? = null,
    val steps: Int? = null,
    val cfg: Float? = null,
    val seed: Long? = null,
    val isStructuredForm: Boolean = false
) {
    val detectedLanguage: String
        get() = language

    val exactTextLiterals: List<String>
        get() = exactTexts

    val preserveInstructions: List<String>
        get() = preserveFromReference

    val widthOverride: Int?
        get() = outputWidth

    val heightOverride: Int?
        get() = outputHeight

    /**
     * Synthesizes a clean generation prompt from the structured fields without mutating exactTexts.
     */
    fun toSynthesizedPrompt(): String {
        val parts = buildList {
            if (mainSubject.isNotBlank()) add(mainSubject.trim())
            if (background.isNotBlank()) add(background.trim())
            if (lighting.isNotBlank()) add(lighting.trim())
            if (colorPalette.isNotBlank()) add(colorPalette.trim())
            if (exactTexts.isNotEmpty()) {
                add("Exact text: " + exactTexts.joinToString(", ") { "\"$it\"" })
            }
        }
        return parts.joinToString(". ")
    }

    /**
     * Builds a deterministic baseline VisualPlan v1 from the user's structured form or prompt
     * (used when compiling user constraints or combining with VLM analysis).
     */
    fun toBaselineVisualPlan(
        referenceCount: Int = 0,
        defaultWidth: Int = 1024,
        defaultHeight: Int = 1024
    ): VisualPlan {
        val w = (outputWidth ?: defaultWidth).coerceIn(256, 4096)
        val h = (outputHeight ?: defaultHeight).coerceIn(256, 4096)
        val canvas = CanvasSpec(
            width = w,
            height = h,
            aspectRatio = aspectRatioOverride ?: VisualPlanParser.inferAspectRatio(w, h)
        )

        val preserved = preserveFromReference.mapIndexed { index, item ->
            val role = inferPreservedRole(item)
            val bbox = defaultBBoxForRole(role, index)
            PreservedRegionSpec(
                id = "preserve_${index + 1}",
                sourceImageIndex = 0,
                role = role,
                bboxNormalized = bbox,
                preserveMode = if (referenceCount > 0) PreserveExecutionMode.PIXEL_COPY else PreserveExecutionMode.PROMPT_ONLY
            )
        }

        val exactSpecs = exactTexts.mapIndexed { index, literal ->
            val y = (0.82f - index * 0.11f).coerceIn(0.05f, 0.85f)
            ExactTextSpec(
                text = literal,
                bboxNormalized = NormalizedBBox(0.10f, y, 0.80f, 0.10f),
                caseSensitive = true,
                mustMatchExactly = true,
                renderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
            )
        }

        val editable = if (background.isNotBlank()) {
            listOf(
                EditableRegionSpec(
                    id = "edit_background",
                    bboxNormalized = NormalizedBBox(0f, 0f, 1f, 1f),
                    instruction = background
                )
            )
        } else {
            emptyList()
        }

        return VisualPlan(
            schemaVersion = 1,
            referenceCount = referenceCount.coerceIn(0, 8),
            canvas = canvas,
            generationPrompt = toSynthesizedPrompt().ifBlank { mainSubject },
            negativePrompt = forbiddenChanges.joinToString(", "),
            sceneSummary = mainSubject,
            imageObservations = emptyList(),
            objects = emptyList(),
            preservedRegions = preserved,
            editableRegions = editable,
            exactTexts = exactSpecs,
            uncertainties = emptyList()
        )
    }

    private fun inferPreservedRole(description: String): PreservedRegionRole {
        val lower = description.lowercase()
        return when {
            lower.contains("logo") || lower.contains("logotipo") || lower.contains("biểu tượng") -> PreservedRegionRole.LOGO
            lower.contains("social") || lower.contains("icon") || lower.contains("ícone") || lower.contains("mạng xã hội") -> PreservedRegionRole.SOCIAL_ICON
            lower.contains("code") || lower.contains("mã") || lower.contains("código") || lower.contains("number") || lower.contains("số") -> PreservedRegionRole.CODE_BOX
            lower.contains("subject") || lower.contains("chủ thể") || lower.contains("sujeito") || lower.contains("person") -> PreservedRegionRole.SUBJECT
            lower.contains("background") || lower.contains("nền") || lower.contains("fundo") -> PreservedRegionRole.BACKGROUND
            else -> PreservedRegionRole.CUSTOM
        }
    }

    private fun defaultBBoxForRole(role: PreservedRegionRole, index: Int): NormalizedBBox {
        return when (role) {
            PreservedRegionRole.LOGO -> NormalizedBBox(0.04f, 0.04f, 0.24f, 0.14f)
            PreservedRegionRole.SOCIAL_ICON -> NormalizedBBox(0.04f, 0.82f, 0.35f, 0.12f)
            PreservedRegionRole.CODE_BOX -> NormalizedBBox(0.60f, 0.80f, 0.34f, 0.14f)
            PreservedRegionRole.SUBJECT -> NormalizedBBox(0.18f, 0.15f, 0.64f, 0.70f)
            PreservedRegionRole.BACKGROUND -> NormalizedBBox(0f, 0f, 1f, 1f)
            PreservedRegionRole.CUSTOM -> {
                val offsetY = (0.05f + index * 0.15f).coerceIn(0.05f, 0.75f)
                NormalizedBBox(0.05f, offsetY, 0.30f, 0.14f)
            }
        }
    }
}

object MultilingualPromptFormParser {

    fun parse(rawInput: String, referenceImageCount: Int = 0): StructuredUserForm =
        parseInput(rawInput, referenceImageCount)

    fun toFallbackVisualPlan(
        form: StructuredUserForm,
        referenceCount: Int = 0,
        defaultWidth: Int = 1024,
        defaultHeight: Int = 1024
    ): VisualPlan = form.toBaselineVisualPlan(referenceCount, defaultWidth, defaultHeight)

    /**
     * Parses either a JSON form matching DOCS/08_FORM_NGUOI_DUNG_MAU.json
     * or a natural language / key-value request in Vietnamese (vi), English (en), Brazilian Portuguese (pt-BR), or Chinese (zh-CN).
     */
    fun parseInput(rawInput: String, attachmentCount: Int = 0): StructuredUserForm {
        val trimmed = rawInput.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            parseJsonFormOrNull(trimmed, attachmentCount)?.let { return it }
        }
        return parseNaturalLanguage(trimmed, attachmentCount)
    }

    fun parseJsonFormOrNull(jsonText: String, attachmentCount: Int = 0): StructuredUserForm? {
        return try {
            val obj = JSONObject(jsonText)
            if (!obj.has("mainSubject") && !obj.has("taskType") && !obj.has("exactTexts")) {
                return null
            }
            val lang = obj.optString("language", detectLanguage(jsonText))
            val taskType = obj.optString(
                "taskType",
                if (attachmentCount > 0) "IMAGE_TO_IMAGE" else "TEXT_TO_IMAGE"
            )
            val width = obj.optInt("outputWidth", -1).takeIf { it > 0 }
            val height = obj.optInt("outputHeight", -1).takeIf { it > 0 }
            val steps = obj.optInt("steps", -1).takeIf { it > 0 }
            val cfg = obj.optDouble("cfg", Double.NaN).takeIf { !it.isNaN() }?.toFloat()
            val seed = if (obj.has("seed") && !obj.isNull("seed")) obj.optLong("seed") else null

            StructuredUserForm(
                language = lang,
                taskType = taskType,
                mainSubject = obj.optString("mainSubject").trim(),
                background = obj.optString("background").trim(),
                lighting = obj.optString("lighting").trim(),
                colorPalette = obj.optString("colorPalette").trim(),
                preserveFromReference = jsonArrayToList(obj.optJSONArray("preserveFromReference")),
                exactTexts = jsonArrayToList(obj.optJSONArray("exactTexts")),
                forbiddenChanges = jsonArrayToList(obj.optJSONArray("forbiddenChanges")),
                outputWidth = width,
                outputHeight = height,
                aspectRatioOverride = if (width != null && height != null) VisualPlanParser.inferAspectRatio(width, height) else null,
                steps = steps,
                cfg = cfg,
                seed = seed,
                isStructuredForm = true
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseNaturalLanguage(prompt: String, attachmentCount: Int = 0): StructuredUserForm {
        val lang = detectLanguage(prompt)
        val cmd = GenerationCommandInterpreter.parse(prompt)
        val intake = RequestConstraintPolicy.inspect(prompt, attachmentCount)

        val preserveList = mutableListOf<String>()
        val exactTextSet = linkedSetOf<String>()
        exactTextSet.addAll(intake.literalTokens)

        var structuredLineCount = 0
        var aspectRatioStr: String? = null
        var ratioW: Int? = cmd.width
        var ratioH: Int? = cmd.height

        // Parse structured key: value lines (vi, en, pt-BR)
        prompt.lines().forEach { rawLine ->
            val line = rawLine.trim()
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0 && colonIdx < 36) {
                val key = line.substring(0, colonIdx).trim().lowercase()
                val value = line.substring(colonIdx + 1).trim()
                if (value.isNotEmpty()) {
                    when {
                        key in setOf("giữ nguyên", "bảo toàn", "preserve", "keep", "manter", "preservar") -> {
                            structuredLineCount++
                            preserveList.add(value)
                        }
                        key.startsWith("mã") || key.contains("code") || key.contains("código") ||
                            key.contains("exact text") || key.contains("texto exato") || key.contains("chữ chính xác") -> {
                            structuredLineCount++
                            extractLiteralsFromValue(value).forEach { exactTextSet.add(it) }
                        }
                        key in setOf("tỷ lệ", "tỉ lệ", "aspect ratio", "ratio", "proporção") -> {
                            structuredLineCount++
                            val ratioMatch = Regex("""(\d+)\s*:\s*(\d+)""").find(value)
                            if (ratioMatch != null) {
                                val rw = ratioMatch.groupValues[1].toIntOrNull() ?: 1
                                val rh = ratioMatch.groupValues[2].toIntOrNull() ?: 1
                                aspectRatioStr = "$rw:$rh"
                                val dims = aspectRatioToDefaultDimensions(aspectRatioStr!!)
                                if (ratioW == null || ratioH == null) {
                                    ratioW = dims.first
                                    ratioH = dims.second
                                }
                            }
                        }
                        key in setOf("chủ thể", "subject", "sujeito", "chỉnh sửa", "edit", "change", "editar") -> {
                            structuredLineCount++
                        }
                    }
                }
            }
        }

        if (intake.preserveExact && preserveList.isEmpty()) {
            val lower = prompt.lowercase()
            if (lower.contains("logo") || lower.contains("logotipo") || lower.contains("biểu tượng")) {
                preserveList.add("logo")
            }
            if (lower.contains("icon") || lower.contains("ícone") || lower.contains("social") || lower.contains("mạng xã hội")) {
                preserveList.add("social_icon")
            }
            if (lower.contains("mã") || lower.contains("code") || lower.contains("código") || lower.contains("số")) {
                preserveList.add("code_box")
            }
            if (preserveList.isEmpty() && attachmentCount > 0) {
                preserveList.add("subject")
            }
        }

        val taskType = when {
            attachmentCount > 0 && (intake.preserveExact || preserveList.isNotEmpty()) -> "IMAGE_EDITING_PRECISION"
            attachmentCount > 0 -> "IMAGE_TO_IMAGE"
            else -> "TEXT_TO_IMAGE"
        }

        if (aspectRatioStr == null && ratioW != null && ratioH != null) {
            aspectRatioStr = VisualPlanParser.inferAspectRatio(ratioW!!, ratioH!!)
        }

        return StructuredUserForm(
            language = lang,
            taskType = taskType,
            mainSubject = cmd.cleanedPrompt.ifBlank { prompt.trim() },
            background = extractBackgroundClause(prompt),
            lighting = "",
            colorPalette = "",
            preserveFromReference = preserveList,
            exactTexts = exactTextSet.toList(),
            forbiddenChanges = emptyList(),
            outputWidth = ratioW,
            outputHeight = ratioH,
            aspectRatioOverride = aspectRatioStr,
            steps = cmd.steps,
            cfg = cmd.cfg,
            seed = cmd.seed,
            isStructuredForm = structuredLineCount >= 2
        )
    }

    private fun extractLiteralsFromValue(value: String): List<String> {
        val quoted = Regex("""["'“”‘’]([^"'“”‘’]+)["'“”‘’]""").findAll(value)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (quoted.isNotEmpty()) return quoted
        return listOf(value.trim().trim('"', '\'', '“', '”'))
            .filter { it.isNotEmpty() }
    }

    private fun aspectRatioToDefaultDimensions(ratio: String): Pair<Int, Int> {
        return when (ratio) {
            "4:3" -> 768 to 576
            "3:4" -> 576 to 768
            "16:9" -> 1024 to 576
            "9:16" -> 576 to 1024
            else -> 1024 to 1024
        }
    }

    fun detectLanguage(text: String): String {
        val lower = text.lowercase()
        val ptMarkers = listOf(
            "manter", "preservar", "logotipo", "código", "fundo", "iluminação",
            "não alterar", "passos", "etapas", "proporção", "cartaz", "criar", "gerar imagem",
            "sujeito", "texto exato", "ícone"
        )
        val viMarkers = listOf(
            "giữ nguyên", "tạo ảnh", "thay nền", "đổi nền", "bước", "ánh sáng", "màu sắc",
            "biểu tượng", "không đổi", "chữ", "mã số", "chủ thể", "mã hôm nay", "tỷ lệ"
        )
        return when {
            ptMarkers.any { lower.contains(it) } -> "pt-BR"
            viMarkers.any { lower.contains(it) } -> "vi"
            text.any { it.code in 0x4E00..0x9FFF } -> "zh-CN"
            else -> "en"
        }
    }

    private fun extractBackgroundClause(prompt: String): String {
        val patterns = listOf(
            Regex("""(?:thay nền|đổi nền|nền)\s+([^,.;\n]+)""", RegexOption.IGNORE_CASE),
            Regex("""(?:change background to|replace background with|background:)\s+([^,.;\n]+)""", RegexOption.IGNORE_CASE),
            Regex("""(?:mudar o? ?fundo para|alterar fundo para|fundo:)\s+([^,.;\n]+)""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val match = regex.find(prompt)?.groupValues?.getOrNull(1)?.trim()
            if (!match.isNullOrBlank()) return match
        }
        return ""
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotEmpty()) add(s)
            }
        }
    }
}
