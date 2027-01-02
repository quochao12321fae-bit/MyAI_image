package com.example.engine

import com.example.modelcatalog.ModelTaskCapability

internal data class SdxlEditPlan(val masked: Boolean, val strength: Float, val steps: Int)

internal fun sdxlEditPlan(mode: ModelTaskCapability, sources: Int, strength: Float, steps: Int): SdxlEditPlan {
    require(sources == 1) { "SDXL cần đúng một ảnh gốc khi chỉnh sửa." }
    require(mode == ModelTaskCapability.IMAGE_TO_IMAGE || mode == ModelTaskCapability.INPAINT_MASK) {
        "Hãy chọn Img2Img hoặc Inpaint để sửa ảnh SDXL."
    }
    require(steps > 0 && strength.isFinite()) { "Thông số chỉnh sửa SDXL không hợp lệ." }
    val amount = strength.coerceIn(.05f, .99f)
    // Pipeline.hpp starts at int(steps * (1 - strength)), unlike the DiT sampler.
    val start = (steps * (1f - amount)).toInt().coerceIn(0, steps - 1)
    return SdxlEditPlan(mode == ModelTaskCapability.INPAINT_MASK, amount, steps - start)
}
