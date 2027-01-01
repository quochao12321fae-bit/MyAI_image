package com.example.modelcatalog

/**
 * Resolution limits come from each model's declared presets, not a global 2048px
 * assumption. DiT accepts custom 8-aligned dimensions up to the model's largest
 * declared edge and the equivalent square pixel budget.
 */
object GenerationResolutionPolicy {
    private val ditBackendTypes = setOf("zimage", "klein", "flux3klein", "qwen21", "krea2turbo", "custom", "customcpu", CustomCheckpoints.HTP_CHECKPOINT)
    private val customDimensionBackendTypes = ditBackendTypes + setOf(
        "sd15cpu", "sdxl", "sdxlmnn"
    )
    private val sd15NpuBaseResolution = 512 to 512
    private val sd15CpuBasePresets = listOf(128 to 128, 256 to 256)

    private val highResolutionDitPresets = listOf(
        // Lower cap choices exposed by the global 512/768px setting.
        512 to 512,
        512 to 768,
        768 to 512,
        768 to 768,
        // 1K long-edge alternatives.
        576 to 1024,  // 9:16 portrait
        680 to 1024,  // 2:3 portrait
        1024 to 680,  // 3:2 landscape
        1024 to 576,  // 16:9 landscape
        // 1.5K long-edge alternatives.
        864 to 1536,  // 9:16 portrait
        1536 to 864,  // 16:9 landscape
        1024 to 1536, // 2:3 portrait
        1536 to 1024, // 3:2 landscape
        1152 to 1536, // 3:4 portrait
        1536 to 1152, // 4:3 landscape
        // 2K long-edge alternatives.
        1536 to 2048, // 3:4 portrait
        2048 to 1536, // 4:3 landscape
        1152 to 2048, // 9:16 portrait
        2048 to 1152, // 16:9 landscape
        1360 to 2040, // 2:3 portrait
        2040 to 1360  // 3:2 landscape
    )

    fun supportsCustomDimensions(model: AiModelSpec): Boolean =
        model.localDreamBackendType in customDimensionBackendTypes

    /** Only DiT catalog entries expose the 1.5K/2K presets. */
    fun supportsHighResolution(model: AiModelSpec): Boolean =
        model.localDreamBackendType in ditBackendTypes

    /** One bounded retry only for a confirmed HTP budget error on text generation. */
    fun htpRetrySize(model: AiModelSpec, width: Int, height: Int, error: Throwable): Pair<Int, Int>? {
        if (!supportsHighResolution(model) || maxOf(width, height) <= 512) return null
        val pressure = generateSequence(error) { it.cause }.take(5).any {
            it.message.orEmpty().contains("cannot make enough memory available on HTP", ignoreCase = true)
        }
        if (!pressure) return null
        val scale = 512.0 / maxOf(width, height)
        fun align(x: Int) = kotlin.math.round(x * scale / 16).toInt() * 16
        val w = align(width)
        val h = align(height)
        return if (validate(model, w, h) == null && w <= width && h <= height) w to h else null
    }

    fun maxDimension(model: AiModelSpec): Int {
        if (model.localDreamBackendType == "sd15npu") return 512
        return model.parameterSpec.supportedResolutions
            .maxOfOrNull { (width, height) -> maxOf(width, height) }
            ?.coerceAtLeast(128)
            ?: if (supportsHighResolution(model)) 2048 else 1024
    }

    fun maxPixelCount(model: AiModelSpec): Long {
        if (model.localDreamBackendType == "sd15npu") {
            return sd15NpuBaseResolution.first.toLong() * sd15NpuBaseResolution.second.toLong()
        }
        val catalogArea = model.parameterSpec.supportedResolutions.maxOfOrNull { (width, height) ->
            width.toLong() * height.toLong()
        }
        if (catalogArea != null && catalogArea > 0L) return catalogArea
        val edge = maxDimension(model).toLong()
        return edge * edge
    }

    /** Largest square frame that stays inside the model's pixel budget and 8px alignment. */
    fun maxSquareDimension(model: AiModelSpec): Int {
        val squareEdge = kotlin.math.sqrt(maxPixelCount(model).toDouble()).toInt()
            .coerceAtMost(maxDimension(model))
        return if (supportsCustomDimensions(model)) {
            (squareEdge / 8) * 8
        } else {
            squareEdge
        }.coerceAtLeast(128)
    }

    /** Reduced width:height ratio used by Local Dream's SDXL aspect_ratio field. */
    fun normalizedAspectRatio(width: Int, height: Int): String {
        require(width > 0 && height > 0) { "Aspect ratio requires positive dimensions." }
        var a = width
        var b = height
        while (b != 0) {
            val remainder = a % b
            a = b
            b = remainder
        }
        val divisor = a.coerceAtLeast(1)
        return "${width / divisor}:${height / divisor}"
    }

    fun presets(model: AiModelSpec): List<Pair<Int, Int>> {
        val candidates = when (model.localDreamBackendType) {
            // MyAI currently launches SD1.5 NPU without the upstream --patch
            // argument, so only the base 512x512 UNet is actually loadable.
            "sd15npu" -> listOf(sd15NpuBaseResolution)
            // Local Dream CPU/GPU UNet is dynamically resized and accepts
            // multiple-of-8 dimensions. These are its common square presets.
            "sd15cpu" -> model.parameterSpec.supportedResolutions + sd15CpuBasePresets
            else -> if (supportsHighResolution(model)) {
                model.parameterSpec.supportedResolutions + highResolutionDitPresets
            } else {
                model.parameterSpec.supportedResolutions
            }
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
        val backendType = model.localDreamBackendType
        val maxEdge = maxDimension(model)
        if (width < 128 || height < 128) {
            return "Chiều rộng và chiều cao tối thiểu là 128 px."
        }
        if (width > maxEdge || height > maxEdge) {
            return "${model.displayName} hỗ trợ cạnh tối đa ${maxEdge} px theo cấu hình hiện tại."
        }
        if (backendType == "sd15npu" && (width to height) != sd15NpuBaseResolution) {
            return "SD1.5 NPU trong MyAI hiện chỉ nạp UNet gốc 512×512. Kích thước khác cần resolution patch và khởi chạy lại native engine; luồng đó chưa được tích hợp."
        }
        if (backendType in setOf("sdxl", "sdxlmnn") && maxOf(width, height) != 1024) {
            return "SDXL (NPU/MNN) chạy canvas 1024×1024 và cắt theo tỷ lệ đầu ra. Hãy đặt cạnh dài bằng 1024 px."
        }
        if (supportsCustomDimensions(model)) {
            if (width % 8 != 0 || height % 8 != 0) {
                return "Model yêu cầu chiều rộng và chiều cao là bội số của 8 px."
            }
            val pixels = width.toLong() * height.toLong()
            if (pixels > maxPixelCount(model)) {
                return "Kích thước vượt ngân sách pixel tối đa của ${model.displayName}."
            }
        } else if (
            (requireCatalogPreset || !supportsCustomDimensions(model)) &&
            (width to height) !in model.parameterSpec.supportedResolutions
        ) {
            return "Model ${model.displayName} chỉ hỗ trợ các kích thước preset đã khai báo."
        }
        return null
    }
}
