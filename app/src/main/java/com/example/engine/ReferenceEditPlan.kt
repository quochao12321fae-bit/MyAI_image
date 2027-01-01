package com.example.engine

import com.example.modelcatalog.ModelTaskCapability

/** Single source for both the Qwen edit controls and the request sent to native. */
internal data class ReferenceEditPlan(
    val allowLayout: Boolean,
    val useLayout: Boolean,
    val fullMaskSchedule: Boolean,
    val denoise: Float?
)

internal fun qwenEditPlan(
    family: String, mode: ModelTaskCapability, accelerated: Boolean,
    preserveLayout: Boolean, strength: Float
): ReferenceEditPlan {
    val stockTurbo = family == "qwen_image_2_1_turbo"
    val masked = mode == ModelTaskCapability.INPAINT_MASK
    val allowLayout = family == "qwen_image_2_1" && !accelerated &&
        mode == ModelTaskCapability.IMAGE_TO_IMAGE
    val useLayout = allowLayout && preserveLayout
    val full = masked && stockTurbo
    val denoise = when {
        full -> 1f
        useLayout || (masked && !accelerated) -> strength.coerceIn(.05f, .99f)
        else -> null
    }
    return ReferenceEditPlan(allowLayout, useLayout, full, denoise)
}
