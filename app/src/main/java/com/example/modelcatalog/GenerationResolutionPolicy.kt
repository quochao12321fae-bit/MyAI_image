package com.example.modelcatalog

/**
 * Resolution limits come from each model's declared presets, not a global 2048px
 * assumption. DiT accepts custom 8-aligned dimensions up to the model's largest
 * declared edge and the equivalent square pixel budget.
 */
object GenerationResolutionPolicy {
    private val ditBackendTypes = setOf("zimage", "klein", "qwen21", "krea2turbo")

    private val highResolutionDitPresets = listOf(
        1152 to 1536, // 3:4 portrait, 1.5K long edge
        1536 to 1152, // 4:3 landscape, 1.5K long edge
        1536 to 2048, // 3:4 portrait, 2K long edge
        2048 to 1536, // 4:3 landscape, 2K long edge
        1152 to 2048, // 9:16 portrait, 2K long edge
        2048 to 1152, // 16:9 landscape, 2K long edge
        1360 to 2040, // 2:3 portrait
        2040 to 1360  // 3:2 landscape
    )

    fun supportsCustomDimensions(model: AiModelSpec): Boolean =
        model.localDreamBackendType in ditBackendTypes

    fun maxDimension(model: AiModelSpec): Int {
        if (!supportsCustomDimensions(model)) {
            // Preserve the existing LocalDream non-DiT engine bound. The catalog
            // presets constrain the UI, but the runtime historically accepts
            // aligned dimensions up to 1024px after the app-wide cap is applied.
            return 1024
        }
        return model.parameterSpec.supportedResolutions
            .maxOfOrNull { (width, height) -> maxOf(width, height) }
            ?.coerceAtLeast(128)
            ?: 2048
    }

    fun maxPixelCount(model: AiModelSpec): Long {
        val edge = maxDimension(model).toLong()
        return edge * edge
    }

    fun presets(model: AiModelSpec): List<Pair<Int, Int>> {
        val candidates = if (supportsCustomDimensions(model)) {
            model.parameterSpec.supportedResolutions + highResolutionDitPresets
        } else {
            model.parameterSpec.supportedResolutions
        }
        val maxEdge = maxDimension(model)
        val maxPixels = maxPixelCount(model)
        return candidates.distinct()
            .filter { (width, height) ->
                width in 128..maxEdge &&
                    height in 128..maxEdge &&
                    width.toLong() * height.toLong() <= maxPixels &&
                    (!supportsCustomDimensions(model) || (width % 8 == 0 && height % 8 == 0))
            }
            .sortedWith(
                compareBy<Pair<Int, Int>> { it.first.toLong() * it.second.toLong() }
                    .thenBy { it.second }
                    .thenBy { it.first }
            )
    }

    /** Returns a user-facing validation error, or null when the size is accepted. */
    fun validate(
        model: AiModelSpec,
        width: Int,
        height: Int,
        requireCatalogPreset: Boolean = false
    ): String? {
        val maxEdge = maxDimension(model)
        if (width < 128 || height < 128) {
            return "Chiều rộng và chiều cao tối thiểu là 128 px."
        }
        if (width > maxEdge || height > maxEdge) {
            return "${model.displayName} hỗ trợ cạnh tối đa ${maxEdge} px theo cấu hình hiện tại."
        }
        if (supportsCustomDimensions(model)) {
            if (width % 8 != 0 || height % 8 != 0) {
                return "Model DiT yêu cầu chiều rộng và chiều cao là bội số của 8 px."
            }
            val pixels = width.toLong() * height.toLong()
            if (pixels > maxPixelCount(model)) {
                return "Kích thước vượt ngân sách pixel tối đa của ${model.displayName}."
            }
        } else if (requireCatalogPreset && (width to height) !in model.parameterSpec.supportedResolutions) {
            return "Model ${model.displayName} chỉ hỗ trợ các kích thước preset đã khai báo."
        }
        return null
    }
}
