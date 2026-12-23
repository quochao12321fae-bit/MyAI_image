package com.example.modelcatalog

/**
 * Architecture-aware replacement points for ABYSS Component Laboratory.
 *
 * This is an inventory contract only: a listed slot is not proof that the current
 * native backend can hot-swap it. Runtime activation remains gated by a separate
 * compatibility report and backend path-resolution support.
 */
enum class ModelComponentArchitecture(val label: String) {
    SD15("Stable Diffusion 1.5"),
    SDXL("Stable Diffusion XL"),
    FLUX_DIT("FLUX.2 / Klein DiT"),
    Z_IMAGE("Z-Image DiT"),
    QWEN_IMAGE_2_1("Qwen Image 2.1"),
    KREA_2_TURBO("Krea 2 Turbo")
}

enum class ModelComponentSlot(
    val label: String,
    val description: String
) {
    DIFFUSION_CORE("Diffusion core", "UNet hoặc Diffusion Transformer (DiT), tùy kiến trúc."),
    TEXT_ENCODER_PRIMARY("Text encoder chính", "CLIP hoặc LLM encoder chính của model."),
    TEXT_ENCODER_SECONDARY("Text encoder phụ", "Encoder thứ hai, ví dụ OpenCLIP-G của SDXL."),
    VISION_ENCODER("Vision encoder", "Nhánh mã hóa ảnh tham chiếu; chỉ có ở model hỗ trợ."),
    VAE("VAE", "Mã hóa/giải mã latent; không được tráo giữa kiến trúc khác nhau."),
    TOKENIZER_CONFIG("Tokenizer / config", "Tokenizer, vocabulary và cấu hình liên quan."),
    SCHEDULER_CONFIG("Scheduler / sampling config", "Lịch lấy mẫu và cấu hình inference."),
    LORA_ADAPTER("LoRA adapter", "Adapter có rank, target modules và base-model riêng.")
}

data class ModelComponentSlotSpec(
    val slot: ModelComponentSlot,
    val runtimeLabel: String,
    val required: Boolean,
    val architecture: ModelComponentArchitecture,
    val compatibilityWarning: String
)

object ModelComponentCatalog {
    fun architectureFor(model: AiModelSpec): ModelComponentArchitecture? =
        when (model.localDreamBackendType.lowercase()) {
            "sd15cpu", "sd15npu" -> ModelComponentArchitecture.SD15
            "sdxl", "sdxlmnn" -> ModelComponentArchitecture.SDXL
            "klein" -> ModelComponentArchitecture.FLUX_DIT
            "zimage" -> ModelComponentArchitecture.Z_IMAGE
            "qwen21" -> ModelComponentArchitecture.QWEN_IMAGE_2_1
            "krea2turbo" -> ModelComponentArchitecture.KREA_2_TURBO
            else -> null
        }

    fun slotsFor(model: AiModelSpec): List<ModelComponentSlotSpec> {
        val architecture = architectureFor(model) ?: return emptyList()
        val slots = when (architecture) {
            ModelComponentArchitecture.SD15 -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.VAE,
                ModelComponentSlot.TOKENIZER_CONFIG,
                ModelComponentSlot.SCHEDULER_CONFIG,
                ModelComponentSlot.LORA_ADAPTER
            )
            ModelComponentArchitecture.SDXL -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.TEXT_ENCODER_SECONDARY,
                ModelComponentSlot.VAE,
                ModelComponentSlot.TOKENIZER_CONFIG,
                ModelComponentSlot.SCHEDULER_CONFIG,
                ModelComponentSlot.LORA_ADAPTER
            )
            ModelComponentArchitecture.FLUX_DIT -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.VAE,
                ModelComponentSlot.TOKENIZER_CONFIG,
                ModelComponentSlot.SCHEDULER_CONFIG,
                ModelComponentSlot.LORA_ADAPTER
            )
            ModelComponentArchitecture.Z_IMAGE -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.VAE,
                ModelComponentSlot.TOKENIZER_CONFIG,
                ModelComponentSlot.SCHEDULER_CONFIG,
                ModelComponentSlot.LORA_ADAPTER
            )
            ModelComponentArchitecture.QWEN_IMAGE_2_1 -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.VISION_ENCODER,
                ModelComponentSlot.VAE,
                ModelComponentSlot.TOKENIZER_CONFIG,
                ModelComponentSlot.SCHEDULER_CONFIG,
                ModelComponentSlot.LORA_ADAPTER
            )
            ModelComponentArchitecture.KREA_2_TURBO -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.VISION_ENCODER,
                ModelComponentSlot.VAE,
                ModelComponentSlot.TOKENIZER_CONFIG,
                ModelComponentSlot.SCHEDULER_CONFIG,
                ModelComponentSlot.LORA_ADAPTER
            )
        }
        return slots.map { slot ->
            ModelComponentSlotSpec(
                slot = slot,
                runtimeLabel = when (slot) {
                    ModelComponentSlot.DIFFUSION_CORE ->
                        if (architecture == ModelComponentArchitecture.SD15 ||
                            architecture == ModelComponentArchitecture.SDXL) "UNet" else "DiT"
                    ModelComponentSlot.TEXT_ENCODER_PRIMARY ->
                        if (architecture == ModelComponentArchitecture.SD15 ||
                            architecture == ModelComponentArchitecture.SDXL) "CLIP / primary text encoder" else "LLM text encoder"
                    ModelComponentSlot.TEXT_ENCODER_SECONDARY -> "Secondary text encoder"
                    ModelComponentSlot.VISION_ENCODER -> "Vision encoder"
                    ModelComponentSlot.VAE -> "VAE"
                    ModelComponentSlot.TOKENIZER_CONFIG -> "Tokenizer and model config"
                    ModelComponentSlot.SCHEDULER_CONFIG -> "Scheduler and sampling config"
                    ModelComponentSlot.LORA_ADAPTER -> "LoRA adapter"
                },
                required = slot != ModelComponentSlot.LORA_ADAPTER &&
                    slot != ModelComponentSlot.VISION_ENCODER &&
                    slot != ModelComponentSlot.SCHEDULER_CONFIG,
                architecture = architecture,
                compatibilityWarning = when (slot) {
                    ModelComponentSlot.DIFFUSION_CORE ->
                        "Phải khớp tensor names/shapes, block count, hidden dimensions và quantization."
                    ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                    ModelComponentSlot.TEXT_ENCODER_SECONDARY ->
                        "Phải khớp hidden size, tokenizer, vocabulary, token IDs và conditioning contract."
                    ModelComponentSlot.VISION_ENCODER ->
                        "Chỉ thay khi backend và model gốc thực sự hỗ trợ image conditioning."
                    ModelComponentSlot.VAE ->
                        "Phải khớp latent channels, scaling factor, downsample factor và VAE contract."
                    ModelComponentSlot.TOKENIZER_CONFIG ->
                        "Tokenizer/config phải đồng bộ với text encoder và model revision."
                    ModelComponentSlot.SCHEDULER_CONFIG ->
                        "Chỉ dùng scheduler được sampler của backend hỗ trợ."
                    ModelComponentSlot.LORA_ADAPTER ->
                        "Kiểm tra base model, target modules, rank, alpha và tensor shapes."
                }
            )
        }
    }
}
