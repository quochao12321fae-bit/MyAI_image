package com.example.engine

/**
 * One source of truth for model-specific DiT sampling recipes.
 * This describes the request sent to native code; it does not claim that a
 * LoRA was actually applied or that its visual effect has been validated.
 */
internal data class DitSamplingRecipe(
    val steps: Int,
    val cfg: Float,
    val sampler: String,
    val noiseScheduler: String?
)

internal fun resolveDitSamplingRecipe(
    modelId: String,
    requestedSteps: Int,
    requestedCfg: Float,
    requestedSampler: String,
    hasOmniTurbo8: Boolean,
    hasOmniTurbo4: Boolean,
    hasOmniBaseLora: Boolean,
    hasF23gLora: Boolean = false
): DitSamplingRecipe {
    require(!(hasOmniTurbo8 && hasOmniTurbo4)) {
        "Chỉ chọn một Turbo LoRA: 8 bước hoặc 4 bước."
    }
    require(!hasF23gLora || modelId == "qwen_image_2_1") {
        "F23G chỉ được công bố cho Qwen Image 2.1 Base; hãy tắt F23G trên model khác."
    }
    require(!hasF23gLora || !(hasOmniBaseLora || hasOmniTurbo8 || hasOmniTurbo4)) {
        "F23G chưa có recipe ghép với Omni. Hãy chạy riêng F23G hoặc tắt F23G khi dùng Omni."
    }

    val isStockQwenTurbo = modelId == "qwen_image_2_1_turbo"
    val isUncensoredCheckpoint = modelId in setOf(
        "qwen_image_2_1_omni",
        "qwen_image_2_1_uncensored_gguf"
    )
    val usesOmniTurbo = hasOmniTurbo8 || hasOmniTurbo4

    val isRawQwenBase = modelId in setOf(
        "qwen_image_2_1",
        "qwen_image_2_1_uncensored_gguf"
    )
    val supportsOmniTurbo = isRawQwenBase || modelId == "qwen_image_2_1_omni"
    require(!usesOmniTurbo || supportsOmniTurbo) {
        "ChatR Labs Omni Turbo 8/4-step chỉ hỗ trợ Qwen Image 2.1 Base, Omni đã merge hoặc Uncensored GGUF."
    }
    require(!usesOmniTurbo || !isRawQwenBase || hasOmniBaseLora) {
        "Qwen Image 2.1 Base/Uncensored GGUF cần Omni v0.2 Base trước Turbo 8/4-step."
    }
    require(!hasOmniBaseLora || isRawQwenBase) {
        "Omni v0.2 Base chỉ áp dụng lên Qwen Image 2.1 Base hoặc Uncensored GGUF chưa merge."
    }
    val usesOmni35StepRecipe = modelId == "qwen_image_2_1_omni" || hasOmniBaseLora

    // F23G's published Base recipe is 25+ steps, CFG 1, ER-SDE + Beta.
    // Keep the user's higher step count; raise only requests below the minimum.
    if (hasF23gLora) {
        return DitSamplingRecipe(
            steps = requestedSteps.coerceIn(25, 50),
            cfg = 1.0f,
            sampler = "er_sde",
            noiseScheduler = "beta"
        )
    }

    val steps = when {
        isStockQwenTurbo -> 8
        hasOmniTurbo8 -> 8
        hasOmniTurbo4 -> 4
        usesOmni35StepRecipe -> 35
        else -> requestedSteps.coerceIn(1, 50)
    }
    val cfg = when {
        isStockQwenTurbo || usesOmniTurbo -> 1.0f
        usesOmni35StepRecipe -> 5.0f
        else -> requestedCfg.coerceIn(1.0f, 20.0f)
    }
    val sampler = when {
        isStockQwenTurbo -> "euler"
        usesOmniTurbo || usesOmni35StepRecipe -> "er_sde"
        else -> when (requestedSampler.trim().lowercase()) {
            "er_sde", "ersde" -> "er_sde"
            "dpm++ 2m karras", "dpm_karras", "dpmpp_2m_karras" -> "dpm_karras"
            "dpm++ 2m", "dpmpp_2m", "dpm" -> "dpm"
            "dpm++ 2m sde karras", "dpm_sde_karras" -> "dpm_sde_karras"
            "dpm++ 2m sde", "dpm_sde" -> "dpm_sde"
            "euler a karras", "euler_a_karras" -> "euler_a_karras"
            "euler a", "euler ancestral", "euler_ancestral", "euler_a", "eulera" -> "euler_a"
            "euler karras", "euler_karras" -> "euler_karras"
            "euler" -> "euler"
            "lcm" -> "lcm"
            else -> "dpm"
        }
    }
    // ChatR Labs Omni v0.2 adapters use Simple, unlike F23G's Beta scheduler.
    val noiseScheduler = if (isUncensoredCheckpoint || hasOmniBaseLora || usesOmniTurbo) "simple" else null
    return DitSamplingRecipe(steps, cfg, sampler, noiseScheduler)
}
