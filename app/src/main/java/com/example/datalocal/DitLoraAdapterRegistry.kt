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
        "Mapping FLUX.2 Klein 4B chưa được xác minh. Nhấn Test ảnh thật để dò tensor native trên đúng checkpoint; chỉ PASS đầy đủ mới được dùng."
}

private class Flux2Klein9BAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("flux2_klein_9b")
    override val architectureLabel = "FLUX.2 Klein 9B"
    override val statusMessage =
        "Mapping FLUX.2 Klein 9B chưa được xác minh riêng. Nhấn Test ảnh thật để dò tensor trên checkpoint 9B; không dùng mapping 4B thay thế."
}

private class Flux3KleinAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("flux3_image_klein")
    override val architectureLabel = "FLUX.3 Image Klein"
    override val statusMessage =
        "Mapping FLUX.3 chưa được xác minh. Có thể chạy Test ảnh thật để kiểm tra tensor trên đúng checkpoint; chưa PASS thì không được dùng."
}

private class ZImageTurboAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("z_image_turbo")
    override val architectureLabel = "Z-Image Turbo"
    override val statusMessage =
        "Mapping Z-Image Turbo chưa được xác minh. Nhấn Test ảnh thật để kiểm tra namespace/block/shape bằng native trên đúng model; chỉ PASS đầy đủ mới được dùng."
}

private class Krea2TurboAdapter : PendingDitLoraAdapter() {
    override val modelIds = setOf("krea_2_turbo")
    override val architectureLabel = "Krea 2 Turbo"
    override val statusMessage =
        "Mapping Krea 2 Turbo chưa được xác minh. Nhấn Test ảnh thật để kiểm tra expert/MoE và shape bằng native; chỉ PASS đầy đủ mới được dùng."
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

    /** Probe is allowed only for architectures explicitly registered in this app. */
    fun canProbe(modelId: String): Boolean = adapters.any { modelId in it.modelIds }

    fun requireProbe(modelId: String) {
        if (!canProbe(modelId)) {
            val adapter = forModel(modelId)
            throw IOException("Không có probe contract cho ${adapter.architectureLabel}: ${adapter.statusMessage}")
        }
    }

    fun statusMessage(modelId: String): String = forModel(modelId).statusMessage

    fun requireRuntime(modelId: String) {
        val adapter = forModel(modelId)
        if (!adapter.runtimeEnabled) {
            throw IOException("LoRA chưa được bật cho ${adapter.architectureLabel}: ${adapter.statusMessage}")
        }
    }
}
