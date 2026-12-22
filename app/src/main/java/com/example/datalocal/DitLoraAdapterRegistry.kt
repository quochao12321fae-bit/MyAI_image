package com.example.datalocal

import java.io.IOException

enum class DitLoraTensorFormat { QWEN_DIFFUSERS_PEFT, STABLE_DIFFUSION_CPP }

/**
 * A strict adapter contract for one exact DiT checkpoint.
 * Sharing a backend flag is not proof that checkpoints share tensor names,
 * dimensions, or LoRA training targets.
 */
interface DitLoraArchitectureAdapter {
    val modelIds: Set<String>
    val architectureLabel: String
    val runtimeEnabled: Boolean
    val supportedFormats: Set<DitLoraTensorFormat>
    val statusMessage: String
}

private abstract class PendingDitLoraAdapter : DitLoraArchitectureAdapter {
    final override val runtimeEnabled = false
    final override val supportedFormats = emptySet<DitLoraTensorFormat>()
}

private class QwenImage21Adapter : DitLoraArchitectureAdapter {
    override val modelIds = setOf(
        "qwen_image_2_1", "qwen_image_2_1_turbo",
        "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"
    )
    override val architectureLabel = "Qwen Image 2.1"
    override val runtimeEnabled = true
    override val supportedFormats = setOf(
        DitLoraTensorFormat.QWEN_DIFFUSERS_PEFT,
        DitLoraTensorFormat.STABLE_DIFFUSION_CPP
    )
    override val statusMessage =
        "Qwen Image 2.1 có đường chuẩn hóa PEFT/native riêng. Mỗi LoRA vẫn phải vượt qua inference test và báo cáo tensor đầy đủ trước khi xuất hiện trong Quick Settings."
}

private class Flux2Klein4BAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("flux2_klein_4b")
    override val architectureLabel = "FLUX.2 Klein 4B"
    override val statusMessage =
        "Runtime LoRA đang khóa: cần mapping tensor/shape riêng cho FLUX.2 Klein 4B và kiểm thử ảnh thật."
}

private class Flux2Klein9BAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("flux2_klein_9b")
    override val architectureLabel = "FLUX.2 Klein 9B"
    override val statusMessage =
        "Runtime LoRA đang khóa: không dùng lại mapping Klein 4B cho checkpoint 9B nếu chưa xác minh tensor/shape."
}

private class Flux3KleinAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("flux3_image_klein")
    override val architectureLabel = "FLUX.3 Image Klein"
    override val statusMessage =
        "Runtime LoRA đang khóa: FLUX.3 cần mapping transformer riêng và kiểm thử inference trên đúng checkpoint."
}

private class ZImageTurboAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("z_image_turbo")
    override val architectureLabel = "Z-Image Turbo"
    override val statusMessage =
        "Runtime LoRA đang khóa: cần xác minh namespace transformer, block mapping và shape riêng của Z-Image Turbo."
}

private class Krea2TurboAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("krea_2_turbo")
    override val architectureLabel = "Krea 2 Turbo"
    override val statusMessage =
        "Runtime LoRA đang khóa: cần xác minh mapping các expert/MoE và shape riêng của Krea 2 Turbo."
}

private class UnknownDitLoraAdapter : PendingDitLoraAdapter() {
    override val modelIds = emptySet<String>()
    override val architectureLabel = "DiT chưa đăng ký"
    override val statusMessage =
        "Model chưa có adapter contract riêng trong MyAI. Không gửi LoRA đến native runtime."
}

object DitLoraAdapterRegistry {
    private val adapters: List<DitLoraArchitectureAdapter> = listOf(
        QwenImage21Adapter(), Flux2Klein4BAdapter(), Flux2Klein9BAdapter(),
        Flux3KleinAdapter(), ZImageTurboAdapter(), Krea2TurboAdapter()
    )
    private val unknownAdapter = UnknownDitLoraAdapter()

    fun forModel(modelId: String): DitLoraArchitectureAdapter =
        adapters.firstOrNull { modelId in it.modelIds } ?: unknownAdapter

    fun supportsRuntime(modelId: String): Boolean = forModel(modelId).runtimeEnabled

    fun statusMessage(modelId: String): String = forModel(modelId).statusMessage

    fun requireRuntime(modelId: String) {
        val adapter = forModel(modelId)
        if (!adapter.runtimeEnabled) {
            throw IOException("LoRA chưa được bật cho ${adapter.architectureLabel}: ${adapter.statusMessage}")
        }
    }
}
