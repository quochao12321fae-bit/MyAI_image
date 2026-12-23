package com.example.modelcatalog

/** Architecture-aware replacement points backed by concrete files in the native model package. */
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
    DIFFUSION_CORE("UNet / DiT", "Khối khuếch tán chính; phải cùng kiến trúc và tensor layout."),
    TEXT_ENCODER_PRIMARY("Text encoder chính", "CLIP hoặc LLM encoder chính của model."),
    TEXT_ENCODER_SECONDARY("Text encoder phụ", "Encoder thứ hai của SDXL."),
    VISION_ENCODER("Vision encoder", "Nhánh mã hóa ảnh tham chiếu của model có hỗ trợ."),
    VAE("VAE", "File VAE đơn của các model DiT."),
    VAE_ENCODER("VAE Encoder", "Nhánh mã hóa ảnh sang latent của SD 1.5 / SDXL."),
    VAE_DECODER("VAE Decoder", "Nhánh giải mã latent thành ảnh của SD 1.5 / SDXL."),
    TOKENIZER_CONFIG("Tokenizer", "Vocabulary và token IDs phải đồng bộ với text encoder."),
    POSITION_EMBEDDINGS_PRIMARY("Position embeddings", "Embedding vị trí cho text encoder chính."),
    POSITION_EMBEDDINGS_SECONDARY("Position embeddings phụ", "Embedding vị trí cho text encoder phụ của SDXL."),
    TOKEN_EMBEDDINGS_PRIMARY("Token embeddings", "Embedding token cho text encoder chính."),
    TOKEN_EMBEDDINGS_SECONDARY("Token embeddings phụ", "Embedding token cho text encoder phụ của SDXL.")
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

    /** Returns the exact fixed filename that the current Local Dream backend reads for this slot. */
    fun targetFileName(model: AiModelSpec, slot: ModelComponentSlot): String? {
        val available = model.requiredWeightFiles.map { it.fileName }.toSet()
        val candidates = when (slot) {
            ModelComponentSlot.DIFFUSION_CORE ->
                listOf("dit-convrot.safetensors", "dit.safetensors", "dit.gguf", "unet.mnn", "unet.bin")
            ModelComponentSlot.TEXT_ENCODER_PRIMARY ->
                listOf("llm.gguf", "clip_v2.mnn", "clip.mnn", "clip.bin")
            ModelComponentSlot.TEXT_ENCODER_SECONDARY -> listOf("clip_2.mnn")
            ModelComponentSlot.VISION_ENCODER -> listOf("llm_vision.gguf")
            ModelComponentSlot.VAE -> listOf("vae.safetensors")
            ModelComponentSlot.VAE_ENCODER -> listOf("vae_encoder.mnn", "vae_encoder.bin")
            ModelComponentSlot.VAE_DECODER -> listOf("vae_decoder.mnn", "vae_decoder.bin")
            ModelComponentSlot.TOKENIZER_CONFIG -> listOf("tokenizer.json")
            ModelComponentSlot.POSITION_EMBEDDINGS_PRIMARY -> listOf("pos_emb.bin")
            ModelComponentSlot.POSITION_EMBEDDINGS_SECONDARY -> listOf("pos_emb_2.bin")
            ModelComponentSlot.TOKEN_EMBEDDINGS_PRIMARY -> listOf("token_emb.bin")
            ModelComponentSlot.TOKEN_EMBEDDINGS_SECONDARY -> listOf("token_emb_2.bin")
        }
        return candidates.singleOrNull { it in available }
    }

    fun slotsFor(model: AiModelSpec): List<ModelComponentSlotSpec> {
        val architecture = architectureFor(model) ?: return emptyList()
        val order = when (architecture) {
            ModelComponentArchitecture.SD15 -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.POSITION_EMBEDDINGS_PRIMARY,
                ModelComponentSlot.TOKEN_EMBEDDINGS_PRIMARY,
                ModelComponentSlot.VAE_ENCODER,
                ModelComponentSlot.VAE_DECODER,
                ModelComponentSlot.TOKENIZER_CONFIG
            )
            ModelComponentArchitecture.SDXL -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.TEXT_ENCODER_SECONDARY,
                ModelComponentSlot.POSITION_EMBEDDINGS_PRIMARY,
                ModelComponentSlot.POSITION_EMBEDDINGS_SECONDARY,
                ModelComponentSlot.TOKEN_EMBEDDINGS_PRIMARY,
                ModelComponentSlot.TOKEN_EMBEDDINGS_SECONDARY,
                ModelComponentSlot.VAE_ENCODER,
                ModelComponentSlot.VAE_DECODER,
                ModelComponentSlot.TOKENIZER_CONFIG
            )
            else -> listOf(
                ModelComponentSlot.DIFFUSION_CORE,
                ModelComponentSlot.TEXT_ENCODER_PRIMARY,
                ModelComponentSlot.VISION_ENCODER,
                ModelComponentSlot.VAE,
                ModelComponentSlot.TOKENIZER_CONFIG
            )
        }

        return order.mapNotNull { slot ->
            val target = targetFileName(model, slot) ?: return@mapNotNull null
            ModelComponentSlotSpec(
                slot = slot,
                runtimeLabel = target,
                required = true,
                architecture = architecture,
                compatibilityWarning = warningFor(slot, target)
            )
        }
    }

    private fun warningFor(slot: ModelComponentSlot, target: String): String =
        when (slot) {
            ModelComponentSlot.DIFFUSION_CORE ->
                "Phải cùng kiến trúc, tensor names/shapes và định dạng file với " + target + "."
            ModelComponentSlot.TEXT_ENCODER_PRIMARY, ModelComponentSlot.TEXT_ENCODER_SECONDARY ->
                "Phải khớp kiến trúc encoder, hidden size, vocabulary và conditioning contract."
            ModelComponentSlot.VISION_ENCODER ->
                "Phải đúng vision projector/encoder mà model gốc và backend đang yêu cầu."
            ModelComponentSlot.VAE, ModelComponentSlot.VAE_ENCODER, ModelComponentSlot.VAE_DECODER ->
                "Phải khớp latent channels, scaling factor, downsample factor và file contract."
            ModelComponentSlot.TOKENIZER_CONFIG ->
                "Vocabulary và token IDs phải trùng encoder gốc; ABYSS sẽ so sánh trước khi áp dụng."
            ModelComponentSlot.POSITION_EMBEDDINGS_PRIMARY, ModelComponentSlot.POSITION_EMBEDDINGS_SECONDARY ->
                "Tensor shape phải khớp encoder tương ứng; không dùng embedding của kiến trúc khác."
            ModelComponentSlot.TOKEN_EMBEDDINGS_PRIMARY, ModelComponentSlot.TOKEN_EMBEDDINGS_SECONDARY ->
                "Token IDs, vocabulary và tensor shape phải khớp encoder tương ứng."
        }
}
