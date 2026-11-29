package com.example.ai

/**
 * Conservative natural-language parsing of image-generation parameters.
 * Does not call an AI model, modify a user's text, or infer invisible objects.
 * Matched values must be validated against the selected model before execution.
 */
object GenerationCommandInterpreter {
    data class Instructions(
        val width: Int? = null,
        val height: Int? = null,
        val steps: Int? = null,
        val cfg: Float? = null,
        val requested4K: Boolean = false,
        val hasParameters: Boolean = false,
        val seed: Long? = null,
        val cleanedPrompt: String = ""
    )

    private val dimensions = Regex("(?iu)(?:\\b(?:size|resolution|resolução|tamanho)\\s*[:=]?\\s*|(?:kích\\s*thước|độ\\s*phân\\s*giải|尺寸|分辨率)\\s*[:：]?\\s*)?(\\d{3,5})\\s*[x×*]\\s*(\\d{3,5})(?:\\s*(?:px|pixels|像素))?")
    private val stepsFirst = Regex("(?iu)(?:\\bsteps?\\b|\\biterations?\\b|\\bsampling\\s+steps?\\b|\\bpassos?\\b|\\betapas?\\b|số\\s*bước|bước\\s*(?:tạo\\s*ảnh|suy\\s*luận)?|步数|采样步数)\\s*[:：=]?\\s*(\\d{1,3})")
    private val stepsLast = Regex("(?iu)(?<![\\d])(?<![x×*])(\\d{1,3})\\s*(?:bước(?:\\s*(?:tạo\\s*ảnh|suy\\s*luận))?|steps?|passos?|etapas?|步)(?![\\p{L}])")
    private val cfgPattern = Regex("(?iu)\\b(?:cfg|guidance(?:\\s*scale)?)\\b\\s*[:：=]?\\s*(\\d{1,2}(?:[.,]\\d{1,2})?)")
    private val seedPattern = Regex("(?iu)\\b(?:seed|semente|hạt\\s*giống|种子)\\b\\s*[:：=]?\\s*(\\d{1,18})")
    private val fourKPattern = Regex("(?iu)(?:\\b4k\\b|3840\\s*[x×]\\s*2160|4096\\s*[x×]\\s*2160)")

    fun parse(text: String): Instructions {
        val dims = dimensions.find(text)
        val width = dims?.groupValues?.getOrNull(1)?.toIntOrNull()
        val height = dims?.groupValues?.getOrNull(2)?.toIntOrNull()
        val steps = (stepsFirst.find(text) ?: stepsLast.find(text))?.groupValues?.getOrNull(1)?.toIntOrNull()
        val cfg = cfgPattern.find(text)?.groupValues?.getOrNull(1)?.replace(',', '.')?.toFloatOrNull()
        val seed = seedPattern.find(text)?.groupValues?.getOrNull(1)?.toLongOrNull()
        val fourK = fourKPattern.containsMatchIn(text)
        return Instructions(
            width = width,
            height = height,
            steps = steps,
            cfg = cfg,
            requested4K = fourK,
            hasParameters = width != null || height != null || steps != null || cfg != null || seed != null || fourK,
            seed = seed,
            cleanedPrompt = text.trim()
        )
    }
}
