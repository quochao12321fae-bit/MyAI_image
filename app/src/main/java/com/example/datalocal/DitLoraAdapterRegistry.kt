package com.example.datalocal

import java.io.IOException

enum class DitLoraTensorFormat { QWEN_DIFFUSERS_PEFT, STABLE_DIFFUSION_CPP }

/** Per-model adapter contract. Unknown model IDs are never allowed to load LoRA. */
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

private abstract class PendingDiTLoraAdapter : DitLoraArchitectureAdapter {
    final override val runtimeEnabled = false
    final override val supportedFormats = emptySet<DitLoraTensorFormat>()
}

private abstract class QwenImage21Adapter : DitLoraArchitectureAdapter {
    final override val runtimeEnabled = true
    final override val supportedFormats = setOf(
        DitLoraTensorFormat.QWEN_DIFFUSERS_PEFT,
        DitLoraTensorFormat.STABLE_DIFFUSION_CPP
    )

    final override fun normalizePeftModule(original: String): String {
        var module = original.removePrefix("base_model.model.")
        if (module.startsWith("transformer.")) module = module.removePrefix("transformer.")
        if (!module.startsWith("transformer_blocks.") || module.contains('/') || module.contains("..")) {
            throw IOException("Tensor PEFT không thuộc transformer Qwen Image 2.1: $original")
        }
        return "model.diffusion_model.$module"
    }
}

private class QwenImage21BaseLoraAdapter : QwenImage21Adapter() {
    override val modelIds = setOf("qwen_image_2_1")
    override val architectureLabel = "Qwen Image 2.1 Base"
    override val statusMessage =
        "Adapter Qwen 2.1 Base được đăng ký. Cần kiểm tra số tensor native áp dụng sau mỗi lần tạo ảnh."
}

private class QwenImage21TurboLoraAdapter : QwenImage21Adapter() {
    override val modelIds = setOf("qwen_image_2_1_turbo")
    override val architectureLabel = "Qwen Image 2.1 Turbo"
    override val statusMessage =
        "Adapter Qwen 2.1 Turbo được đăng ký. LoRA huấn luyện cho Base không được mặc định coi là tối ưu cho Turbo; phải xác minh bằng báo cáo tensor và A/B test."
}

private class Flux2Klein4BLoraAdapter : PendingDiTLoraAdapter() {
    override val modelIds = setOf("flux2_klein_4b")
    override val architectureLabel = "FLUX.2 Klein 4B"
    override val statusMessage =
        "Chưa bật runtime LoRA: cần đối chiếu namespace, rank và shape với đúng checkpoint Klein 4B."
}

private class Flux2Klein9BLoraAdapter : PendingDiTLoraAdapter() {
    override val modelIds = setOf("flux2_klein_9b")
    override val architectureLabel = "FLUX.2 Klein 9B"
    override val statusMessage =
        "Chưa bật runtime LoRA: không được tái sử dụng mapping 4B nếu chưa kiểm tra riêng tensor và shape của 9B."
}

private class Flux3ImageKleinLoraAdapter : PendingDiTLoraAdapter() {
    override val modelIds = setOf("flux3_image_klein")
    override val architectureLabel = "FLUX.3 Image Klein"
    override val statusMessage =
        "Chưa bật runtime LoRA: cần bộ mapping và kiểm tra tensor riêng cho FLUX.3."
}

private class ZImageTurboLoraAdapter : PendingDiTLoraAdapter() {
    override val modelIds = setOf("z_image_turbo")
    override val architectureLabel = "Z-Image Turbo"
    override val statusMessage =
        "Chưa bật runtime LoRA: cần xác minh namespace transformer và định dạng adapter riêng của Z-Image."
}

private class Krea2TurboLoraAdapter : PendingDiTLoraAdapter() {
    override val modelIds = setOf("krea_2_turbo")
    override val architectureLabel = "Krea 2 Turbo"
    override val statusMessage =
        "Chưa bật runtime LoRA: cần kiểm chứng mapping các nhánh expert/MoE của Krea 2."
}

private class UnknownDiTLoraAdapter : PendingDiTLoraAdapter() {
    override val modelIds = emptySet<String>()
    override val architectureLabel = "DiT chưa đăng ký"
    override val statusMessage = "Model chưa có adapter LoRA riêng trong MyAI; runtime LoRA được khóa mặc định."
}

object DitLoraAdapterRegistry {
    private val adapters: List<DitLoraArchitectureAdapter> = listOf(
        QwenImage21BaseLoraAdapter(),
        QwenImage21TurboLoraAdapter(),
        Flux2Klein4BLoraAdapter(),
        Flux2Klein9BLoraAdapter(),
        Flux3ImageKleinLoraAdapter(),
        ZImageTurboLoraAdapter(),
        Krea2TurboLoraAdapter()
    )
    private val unknownAdapter = UnknownDiTLoraAdapter()

    fun forModel(modelId: String): DitLoraArchitectureAdapter =
        adapters.firstOrNull { modelId in it.modelIds } ?: unknownAdapter

    fun supportsRuntime(modelId: String): Boolean = forModel(modelId).runtimeEnabled
}
