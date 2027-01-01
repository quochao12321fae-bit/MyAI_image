package com.example.engine

import com.example.datalocal.DitLoraIdentity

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
    hasF23gLora: Boolean = false,
    hasOmniV01BaseLora: Boolean = false,
    hasOmniV01Turbo8: Boolean = false,
    hasOmniV01Turbo4: Boolean = false,
    hasFlux2UnlockedLora: Boolean = false
): DitSamplingRecipe {
    val usesV01 = hasOmniV01BaseLora || hasOmniV01Turbo8 || hasOmniV01Turbo4
    val usesV02 = hasOmniBaseLora || hasOmniTurbo8 || hasOmniTurbo4
    require(!(usesV01 && usesV02)) {
        "Không được trộn Omni v0.1 với Omni v0.2; hãy chọn các adapter cùng một phiên bản."
    }
    require(!(hasOmniTurbo8 && hasOmniTurbo4) &&
        !(hasOmniV01Turbo8 && hasOmniV01Turbo4)) {
        "Chỉ chọn một Turbo LoRA: 8 bước hoặc 4 bước."
    }
    // F23G can be tested on both Qwen checkpoints; its published Base recipe stays Base-only.

    val isStockQwenTurbo = modelId == "qwen_image_2_1_turbo"
    require(!hasF23gLora || modelId == "qwen_image_2_1" || isStockQwenTurbo) {
        "F23G chỉ hỗ trợ thử nghiệm trên Qwen Image 2.1 Base và Turbo."
    }
    val isMergedOmniCheckpoint = modelId == "qwen_image_2_1_omni"
    val isUncensoredCheckpoint = modelId in setOf(
        "qwen_image_2_1_omni",
        "qwen_image_2_1_uncensored_gguf"
    )
    val isRawQwenBase = modelId in setOf(
        "qwen_image_2_1",
        "qwen_image_2_1_uncensored_gguf"
    )
    val usesOmniTurbo = hasOmniTurbo8 || hasOmniTurbo4 ||
        hasOmniV01Turbo8 || hasOmniV01Turbo4
    val usesOmniV01Turbo = hasOmniV01Turbo8 || hasOmniV01Turbo4

    require(!usesV01 || modelId == "qwen_image_2_1") {
        "Omni v0.1 và Turbo v0.1 chỉ được công bố cho Qwen Image 2.1 Base gốc."
    }
    require(!hasOmniV01BaseLora || modelId == "qwen_image_2_1") {
        "Omni v0.1 Base chỉ áp dụng lên Qwen Image 2.1 Base gốc."
    }
    require(!usesOmniV01Turbo || hasOmniV01BaseLora) {
        "Turbo v0.1 cần bật Omni v0.1 Base strength 1.0; không thể ghép với Omni v0.2."
    }
    require(!hasOmniTurbo8 && !hasOmniTurbo4 || !usesOmniV01Turbo) {
        "Không được ghép Turbo v0.1 với Turbo v0.2."
    }

    val supportsOmniV02Turbo = isRawQwenBase || isMergedOmniCheckpoint
    require(!(hasOmniTurbo8 || hasOmniTurbo4) || supportsOmniV02Turbo) {
        "ChatR Labs Omni v0.2 Turbo 8/4-step chỉ hỗ trợ Qwen Image 2.1 Base, Omni đã merge hoặc Uncensored GGUF."
    }
    require(!(hasOmniTurbo8 || hasOmniTurbo4) || !isRawQwenBase || hasOmniBaseLora) {
        "Qwen Image 2.1 Base/Uncensored GGUF cần Omni v0.2 Base trước Turbo 8/4-step."
    }
    require(!hasOmniBaseLora || isRawQwenBase || isStockQwenTurbo) {
        "Omni v0.2 Base chỉ áp dụng lên Qwen Image 2.1 Base, Turbo hoặc Uncensored GGUF chưa merge."
    }
    require(!isMergedOmniCheckpoint || !hasOmniBaseLora) {
        "Checkpoint Omni đã chứa Omni v0.2; không nạp adapter Base lần hai."
    }

    if (modelId == "z_image_turbo") {
        return DitSamplingRecipe(requestedSteps.coerceIn(1, 20), requestedCfg.coerceIn(1f, 5f), "euler", null)
    }
    if (modelId == "flux3_image_klein") {
        return DitSamplingRecipe(requestedSteps.coerceIn(1, 50), 1f, "euler", "discrete")
    }

    // The FLUX.2 Klein 9B package in MyAI is a distilled 4-step Q4_0
    // checkpoint. The community Unlocked v2 adapter has no validated 16/20-step
    // recipe for this quantized checkpoint; keep its runtime on the model's
    // native distilled baseline instead of forwarding stale UI sampling values.
    if (modelId == "flux2_klein_9b" && hasFlux2UnlockedLora) {
        return DitSamplingRecipe(
            steps = 4,
            cfg = 1.0f,
            sampler = "euler",
            noiseScheduler = null
        )
    }

    // F23G's published Base recipe is 25+ steps, CFG 1, ER-SDE + Beta.
    // Keep the user's higher step count; raise only requests below the minimum.
    if (hasF23gLora && modelId == "qwen_image_2_1" && !usesV01 && !usesV02) {
        return DitSamplingRecipe(
            steps = requestedSteps.coerceIn(25, 50),
            cfg = 1.0f,
            sampler = "er_sde",
            noiseScheduler = "beta"
        )
    }

    val usesOmniV02Turbo = hasOmniTurbo8 || hasOmniTurbo4
    val usesOmniV02Recipe = hasOmniBaseLora || usesOmniV02Turbo || isUncensoredCheckpoint
    val usesOmniV01BaseRecipe = hasOmniV01BaseLora
    val usesOmniV02BaseRecipe = hasOmniBaseLora || isMergedOmniCheckpoint

    val steps = when {
        isStockQwenTurbo -> 8
        hasOmniV01Turbo8 || hasOmniTurbo8 -> 8
        hasOmniV01Turbo4 || hasOmniTurbo4 -> 4
        usesOmniV01BaseRecipe || usesOmniV02BaseRecipe -> 35
        else -> requestedSteps.coerceIn(1, 50)
    }
    val cfg = when {
        isStockQwenTurbo || usesOmniTurbo -> 1.0f
        usesOmniV01BaseRecipe || usesOmniV02BaseRecipe -> 5.0f
        else -> requestedCfg.coerceIn(1.0f, 20.0f)
    }
    val sampler = when {
        isStockQwenTurbo || usesV01 -> "euler"
        usesV02 || isUncensoredCheckpoint -> "er_sde"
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

    // v0.1 Turbo uses the Qwen FlowMatchEuler pipeline's default schedule with
    // shift_terminal=None. Do not replace it with v0.2's ER-SDE + Simple recipe.
    val noiseScheduler = when {
        usesOmniV01BaseRecipe || usesOmniV01Turbo -> null
        isStockQwenTurbo -> null
        usesOmniV02Recipe -> "simple"
        else -> null
    }
    return DitSamplingRecipe(steps, cfg, sampler, noiseScheduler)
}

// Quick controls and the generation request share the same adapter identities and schedule.
internal fun samplingForAdapters(
    modelId: String, requestedSteps: Int, requestedCfg: Float, requestedSampler: String,
    files: Collection<String>,
    turboCounts: Collection<Int> = emptyList()
): DitSamplingRecipe {
    val family = com.example.modelcatalog.CustomCheckpoints.family(modelId)
    val names = files.map(DitLoraIdentity::canonicalFileName).toSet()
    val distilledKlein = family == "flux2_klein_9b" &&
        !com.example.modelcatalog.CustomCheckpoints.isKleinBase(modelId)
    val recipe = resolveDitSamplingRecipe(
        family, requestedSteps, requestedCfg, requestedSampler,
        hasOmniTurbo8 = DitLoraIdentity.OMNI_V02_TURBO_8 in names,
        hasOmniTurbo4 = DitLoraIdentity.OMNI_V02_TURBO_4 in names,
        hasOmniBaseLora = DitLoraIdentity.OMNI_V02_BASE in names || DitLoraIdentity.MIRA_OMNI in names,
        hasF23gLora = DitLoraIdentity.F23G_FILE in names,
        hasOmniV01BaseLora = DitLoraIdentity.OMNI_V01_BASE in names,
        hasOmniV01Turbo8 = DitLoraIdentity.OMNI_V01_TURBO_8 in names,
        hasOmniV01Turbo4 = DitLoraIdentity.OMNI_V01_TURBO_4 in names,
        hasFlux2UnlockedLora = distilledKlein && "flux2_klein_unlocked_v2.safetensors" in names
    )
    if (family == "z_image_turbo" || family == "qwen_image_2_1_turbo" || names.any(DitLoraIdentity::fixedStrength) ||
        distilledKlein && "flux2_klein_unlocked_v2.safetensors" in names) return recipe
    val steps = (turboCounts + names.mapNotNull(DitLoraIdentity::turboSteps))
        .filter { it in 1..50 }.distinct().singleOrNull()
        ?: return recipe
    return recipe.copy(steps = steps, cfg = 1f)
}
