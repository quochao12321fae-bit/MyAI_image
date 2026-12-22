package com.example.datalocal

import java.io.IOException

enum class DitLoraTensorFormat { QWEN_DIFFUSERS_PEFT, STABLE_DIFFUSION_CPP }

interface DitLoraArchitectureAdapter {
    val modelIds: Set<String>
    val architectureLabel: String
    val runtimeEnabled: Boolean
    val supportedFormats: Set<DitLoraTensorFormat>
    val statusMessage: String
    fun normalizePeftModule(original: String): String {
        throw IOException("Kiến trúc $architectureLabel chưa có bộ chuẩn hóa PEFT riêng.")
    }
}

private class QwenImage21LoraAdapter : DitLoraArchitectureAdapter {
    override val modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    override val architectureLabel = "Qwen Image 2.1"
    override val runtimeEnabled = true
    override val supportedFormats = setOf(DitLoraTensorFormat.QWEN_DIFFUSERS_PEFT, DitLoraTensorFormat.STABLE_DIFFUSION_CPP)
    override val statusMessage = "Adapter Qwen 2.1 đã đăng ký; cần kiểm tra báo cáo tensor native sau mỗi lần tạo ảnh."
    override fun normalizePeftModule(original: String): String {
        var module = original.removePrefix("base_model.model.")
        if (module.startsWith("transformer.")) module = module.removePrefix("transformer.")
        if (!module.startsWith("transformer_blocks.") || module.contains('/') || module.contains("..")) {
            throw IOException("Tensor PEFT không thuộc transformer Qwen Image 2.1: $original")
        }
        return "model.diffusion_model.$module"
    }
}

private class PlannedDiTLoraAdapter(
    override val modelIds: Set<String>,
    override val architectureLabel: String,
    private val reason: String
) : DitLoraArchitectureAdapter {
    override val runtimeEnabled = false
    override val supportedFormats = emptySet<DitLoraTensorFormat>()
    override val statusMessage = "LoRA cho $architectureLabel đang chờ adapter riêng. $reason MyAI sẽ không gửi LoRA của kiến trúc khác xuống native."
}

object DitLoraAdapterRegistry {
    private val adapters: List<DitLoraArchitectureAdapter> = listOf(
        QwenImage21LoraAdapter(),
        PlannedDiTLoraAdapter(setOf("flux2_klein_4b"), "FLUX.2 Klein 4B", "Cần xác minh tensor namespace và shape riêng."),
        PlannedDiTLoraAdapter(setOf("flux2_klein_9b"), "FLUX.2 Klein 9B", "Không dùng mapping 4B khi chưa xác minh shape và tên tensor 9B."),
        PlannedDiTLoraAdapter(setOf("flux3_image_klein"), "FLUX.3 Image Klein", "Cần mapping riêng cho FLUX.3."),
        PlannedDiTLoraAdapter(setOf("z_image_turbo"), "Z-Image Turbo", "Cần xác minh mapping transformer và checkpoint."),
        PlannedDiTLoraAdapter(setOf("krea_2_turbo"), "Krea 2 Turbo", "Cần xác minh nhánh expert/MoE và mapping riêng.")
    )
    private val unknownAdapter = PlannedDiTLoraAdapter(emptySet(), "DiT chưa đăng ký", "Model chưa có adapter trong danh mục.")
    fun forModel(modelId: String): DitLoraArchitectureAdapter = adapters.firstOrNull { modelId in it.modelIds } ?: unknownAdapter
    fun supportsRuntime(modelId: String): Boolean = forModel(modelId).runtimeEnabled
}
