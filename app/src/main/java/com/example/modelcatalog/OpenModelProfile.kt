package com.example.modelcatalog

import org.json.JSONObject
import java.io.File
import java.util.UUID

// Only these app-owned filenames are ever passed to the native process.
enum class OpenSlot(val path: String, val title: String) {
    FULL("checkpoint.safetensors", "Checkpoint đầy đủ"),
    DIT("dit.safetensors", "DiT / UNet"),
    VAE("vae.safetensors", "VAE"),
    LLM("llm.gguf", "LLM"),
    VISION("llm_vision.gguf", "LLM Vision"),
    CLIP_L("clip_l.safetensors", "CLIP L"),
    CLIP_G("clip_g.safetensors", "CLIP G"),
    CLIP_VISION("clip_vision.safetensors", "CLIP Vision"),
    T5("t5xxl.safetensors", "T5 XXL"),
    TOKENIZER("tokenizer.json", "Tokenizer");

    companion object {
        fun detect(name: String, header: String): OpenSlot? {
            val file = name.lowercase()
            val h = header.lowercase()
            fun has(vararg keys: String) = keys.any(h::contains)
            return when {
                file.endsWith("tokenizer.json") -> TOKENIZER
                file.endsWith(".json") || file.endsWith(".txt") || file.endsWith(".md") -> null
                has("first_stage_model.", "cond_stage_model.", "conditioner.embedders.") -> FULL
                file.endsWith(".ckpt") || file.substringAfterLast('/').startsWith("checkpoint.") -> FULL
                "clip_vision" in file -> CLIP_VISION
                "mmproj" in file || "llm_vision" in file || has("visual.blocks.") -> VISION
                "clip_g" in file || "text_encoder_2/" in file && has("text_model.") -> CLIP_G
                "clip_l" in file || has("text_model.encoder.layers.") -> CLIP_L
                "t5" in file || has("encoder.block.0.layer.") -> T5
                has("double_blocks.", "single_transformer_blocks.", "model.diffusion_model.",
                    "noise_refiner.", "img_in.weight", "input_blocks.0.", "time_embedding.linear_1.") -> DIT
                "vae" in file || file.substringAfterLast('/') in listOf("ae.safetensors","ae.gguf") ||
                    has("decoder.up_blocks.", "decoder.conv_in.", "encoder.conv_in.") -> VAE
                "llm" in file || "text_encoder" in file || has("token_embd.weight", "model.embed_tokens.", "qwen3.context_length") -> LLM
                "dit-" in file || "dit_" in file || "dit." in file || "unet" in file || "transformer" in file || "diffusion" in file -> DIT
                else -> null
            }
        }

        fun inspect(file: File): String = file.inputStream().use { input ->
            val bytes = ByteArray(512 * 1024)
            String(bytes, 0, input.read(bytes).coerceAtLeast(0), Charsets.ISO_8859_1)
        }
    }
}

data class OpenPart(val source: String, val bytes: Long)

data class OpenModelProfile(
    val id: String = "custom_open_" + UUID.randomUUID().toString().replace("-", ""),
    val name: String,
    val parts: Map<OpenSlot, OpenPart>,
    val htp: Boolean = false
) {
    init {
        require(validId(id) && name.isNotBlank() && parts.isNotEmpty())
        require(parts.values.all { it.source.isNotBlank() && it.bytes > 0 })
    }

    fun encode(): String {
        val files = JSONObject()
        parts.forEach { (slot, part) ->
            files.put(slot.name, JSONObject().put("source", part.source).put("bytes", part.bytes))
        }
        return JSONObject().put("format", FORMAT).put("id", id).put("name", name)
            .put("htp", htp).put("files", files).toString()
    }

    fun spec(): AiModelSpec {
        val size = parts.values.sumOf { it.bytes }
        val full = OpenSlot.FULL in parts
        return AiModelSpec(
            runtimeFamily = ModelRuntimeFamily.CUSTOM, architectureFamily = ModelArchitectureFamily.AUTO,
            sizeTier = ModelSizeTier.ALL, isZipArchive = false,
            capabilities = setOf(ModelTaskCapability.TEXT_TO_IMAGE, ModelTaskCapability.IMAGE_TO_IMAGE),
            qualityRating = 0, speedRating = 0, isLightweight = false, isPhotorealisticSpecialized = false,
            requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
            id = id, engineId = "engine_local_dream", displayName = name, version = FORMAT, developer = "Người dùng",
            baseModelAuthor = "Chưa xác định", modelFamily = "Custom",
            architecture = if (full) "Checkpoint • tự nhận diện" else "Thành phần • tự nhận diện",
            localDreamBackendType = if (htp) "custom" else "customcpu", ditMarkerFileName = null,
            fileFormat = "Local", downloadSizeBytes = size, approximateSizeLabel = "${size / 1048576} MiB",
            minRamMb = 0, recommendedRamMb = 0, minSnapdragonTier = 0, requiresSm8750ForDit = false,
            supportedBackends = listOf(if (htp) ComputeBackend.QNN_HTP_NPU else ComputeBackend.GGML_CPU),
            expectedLatencyLabel = "Chưa đo", description = "Model lưu trên thiết bị",
            technicalNotes = "stable-diffusion.cpp tự nhận diện kiến trúc khi nạp.",
            officialSourceUrl = "local://custom-model", downloadPackageUrl = "local://custom-model/$id",
            multiFilePackageEntries = parts.keys.map { "${it.path}|${it.path}" },
            licenseName = "Theo model gốc", requiresVerifiedQnnContextBinary = false,
            requiredWeightFiles = parts.map { (slot, part) -> RequiredWeightFileSpec(slot.path, part.source, part.bytes) },
            verifiedCompatibleDevices = emptyList(), searchKeywords = listOf(name, "custom"),
            parameterSpec = ModelParameterSpec(defaultWidth = 512, defaultHeight = 512,
                supportedResolutions = listOf(512 to 512, 768 to 1024, 1024 to 768, 1024 to 1024, 2048 to 2048),
                minSteps = 1, minGuidanceScale = 1f, supportedSamplers = listOf("euler"), defaultSampler = "euler",
                maxSteps = 100, defaultSteps = if (full) 20 else 8, maxGuidanceScale = 20f,
                defaultGuidanceScale = if (full) 7f else 1f, supportsNegativePrompt = true)
        )
    }

    companion object {
        const val FORMAT = "myai-open-v2"
        fun validId(id: String) = Regex("custom_open_[a-f0-9]{32}").matches(id)
        fun read(json: JSONObject): OpenModelProfile {
            require(json.getString("format") == FORMAT)
            val files = json.getJSONObject("files")
            return OpenModelProfile(json.getString("id"), json.getString("name"),
                files.keys().asSequence().associate { key ->
                    val part = files.getJSONObject(key)
                    OpenSlot.valueOf(key) to OpenPart(part.getString("source"), part.getLong("bytes"))
                }, json.getBoolean("htp"))
        }
    }
}
