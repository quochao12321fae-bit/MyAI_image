package com.example.modelcatalog

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

object ModelCatalogRegistry {

    // Official Local Dream (`xororz/local-dream` Model.kt) Model IDs
    const val ID_CYBER_XL_LORA = "cyber_xl_lora"
    const val CYBER_XL_LORA_NAME = "CyberRealistic XL v10 · LoRA NPU"
    const val ID_ABSOLUTE_LORA = "absolute_reality_lora"
    const val ABSOLUTE_LORA_NAME = "Absolute Reality 1.8.1 · LoRA NPU"
    const val ID_ABSOLUTE_REALITY_CPU = "absoluterealitycpu"
    const val ID_CHILLOUTMIX_CPU = "chilloutmixcpu"
    const val ID_ANYTHING_V5_CPU = "anythingv5cpu"
    const val ID_QTEAMIX_CPU = "qteamixcpu"
    const val ID_CUTEYUKIMIX_CPU = "cuteyukimixcpu"

    const val ID_ABSOLUTE_REALITY_NPU = "absolutereality"
    const val ID_CHILLOUTMIX_NPU = "chilloutmix"
    const val ID_ANYTHING_V5_NPU = "anythingv5"
    const val ID_QTEAMIX_NPU = "qteamix"
    const val ID_CUTEYUKIMIX_NPU = "cuteyukimix"

    const val ID_CYBER_REALISTIC_V10 = "cyber_realistic_v10"
    const val ID_CYBER_REALISTIC_V10_DMD2 = "cyber_realistic_v10_dmd2"
    const val ID_WAI15_QNN = "wai15_qnn_sm8850"
    const val WAI15_ARCHIVE_SHA = "1d957fa691d4ef6348e241b45a1e6699b50f2bb9660bed66e3ea57db608fc215"
    const val ID_ILLUSTRIOUS_V17 = "illustrious_v17"
    const val ILLUSTRIOUS_V17_SHA256 = "bef342374d32eacc618c8fa983e134d3d336a1b0d1670e38bfe5b54aff52f310"
    const val ID_ILLUSTRIOUS_V16 = "illustrious_v16"
    const val ID_ILLUSTRIOUS_V16_DMD2 = "illustrious_v16_dmd2"

    const val ID_FLUX2_KLEIN_4B = "flux2_klein_4b"
    const val ID_FLUX2_KLEIN_9B = "flux2_klein_9b"
    const val ID_FLUX3_IMAGE_KLEIN = "flux3_image_klein"
    const val ID_Z_IMAGE_TURBO = "z_image_turbo"
    const val ID_QWEN_IMAGE_2_1 = "qwen_image_2_1"
    const val ID_QWEN_IMAGE_2_1_TURBO = "qwen_image_2_1_turbo"
    const val ID_QWEN_IMAGE_2_1_OMNI = "qwen_image_2_1_omni"
    const val ID_QWEN_IMAGE_2_1_UNCENSORED_GGUF = "qwen_image_2_1_uncensored_gguf"
    const val ID_KREA_2_TURBO = "krea_2_turbo"

    // Default selected model ID on startup (CPU/GPU MNN model from xororz/sd-mnn)
    const val DEFAULT_MODEL_ID = ID_ABSOLUTE_REALITY_CPU

    const val DEFAULT_HUGGINGFACE_BASE_URL = "https://huggingface.co"

    /**
     * Exact chipset-to-suffix mapping from `io.github.xororz.localdream.data.Model.kt`.
     */
    val chipsetModelSuffixes: Map<String, String> = mapOf(
        "SM8475" to "8gen1",
        "SM8450" to "8gen1",
        "SM8550" to "8gen2",
        "SM8550P" to "8gen2",
        "QCS8550" to "8gen2",
        "QCM8550" to "8gen2",
        "SM8650" to "8gen2",
        "SM8650P" to "8gen2",
        "SM8750" to "8gen2",
        "SM8750P" to "8gen2",
        "SM8850" to "8gen2",
        "SM8850P" to "8gen2",
        "SM8735" to "8gen2",
        "SM8845" to "8gen2",
        "SM8950" to "8gen2",
        "SM8975" to "8gen2"
    )

    val SDXL_CAPABLE_SOCS: Set<String> = setOf(
        "SM8750", "SM8750P", "SM8850", "SM8850P", "SM8845", "SM8950", "SM8975", "SM8650"
    )

    private fun normalizeSocModel(socModel: String): String =
        socModel.trim().uppercase().substringBefore("-").substringBefore("_")

    fun getChipsetSuffix(socModel: String): String? {
        val soc = normalizeSocModel(socModel)
        if (soc in chipsetModelSuffixes) return chipsetModelSuffixes[soc]
        if (soc.startsWith("SM")) return "min"
        return null
    }

    fun isSdxlCapableSoc(socModel: String): Boolean {
        return normalizeSocModel(socModel) in SDXL_CAPABLE_SOCS
    }

    fun isDitSupportedSoc(socModel: String): Boolean {
        // This release includes verified HTP V79 (SM8750) and V81 (SM8850) skels.
        // V85 devices remain disabled until a matching SDK/toolchain is validated.
        return normalizeSocModel(socModel) in setOf("SM8750", "SM8850")
    }

    private fun detectCurrentDeviceSuffix(): String {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else "CPU"
        return getChipsetSuffix(soc) ?: "min"
    }

    // Mirrors upstream DitEngine.usesConvRotWeights(): ConvRot is used on SM8550–SM8749;
    // SM8750+ devices (including SM8850) use the standard FP8/GGUF package.
    private fun ditPackageFile(defaultEntry: String, convRotEntry: String): String {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.uppercase() else ""
        val partNumber = if (soc.startsWith("SM")) {
            soc.drop(2).takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        } else {
            0
        }
        return if (partNumber in 8550 until 8750) convRotEntry else defaultEntry
    }

    // Exact multi-file package definitions from xororz/local-dream Model.kt
    val KLEIN_PACKAGE_FILES = listOf(
        ditPackageFile(
            "black-forest-labs/FLUX.2-klein-4b-fp8/resolve/main/flux-2-klein-4b-fp8.safetensors|dit.safetensors",
            "toxicdog/FLUX.2-klein-4B-INT4-ConvRot/resolve/main/flux-2-klein-4b-int4_convrot.safetensors|dit-convrot.safetensors"
        ),
        "zhiyuanasad/flux2_klein_adreno/resolve/main/llm.gguf|llm.gguf",
        "zhiyuanasad/flux2_klein_adreno/resolve/main/vae.safetensors|vae.safetensors",
        "Qwen/Qwen3-4B/resolve/main/tokenizer.json|tokenizer.json"
    )

    // Synced with xororz/local-dream Model.kt at master 9a1116c.
    // SM8850 uses the default GGUF/FP8 package (ConvRot is selected only for SM8550–SM8749).
    val KLEIN_9B_PACKAGE_FILES = listOf(
        ditPackageFile(
            "leejet/FLUX.2-klein-9B-GGUF/resolve/main/flux-2-klein-9b-Q4_0.gguf|dit.gguf",
            "ariaotp/INT4-ConvRot-W4A4-ComfyUI/resolve/main/Flux2-Klein-9B/flux-2-klein-9b-int4_convrot.safetensors|dit-convrot.safetensors"
        ),
        "bartowski/Qwen_Qwen3-8B-GGUF/resolve/main/Qwen_Qwen3-8B-Q4_0.gguf|llm.gguf",
        "zhiyuanasad/flux2_klein_adreno/resolve/main/vae.safetensors|vae.safetensors",
        "Qwen/Qwen3-8B/resolve/main/tokenizer.json|tokenizer.json"
    )

    val FLUX3_IMAGE_KLEIN_PACKAGE_FILES = listOf(
        ditPackageFile(
            "unsloth/flux-3-image-klein/resolve/main/variants/fp8r/model.safetensors|dit.safetensors",
            "toxicdog/FLUX.3-Image-Klein-INT4-ConvRot-ComfyUI/resolve/main/diffusion_models/flux3_image_klein_sd_int4_convrot.safetensors|dit-convrot.safetensors"
        ),
        "bartowski/Qwen_Qwen3-VL-4B-Instruct-GGUF/resolve/main/Qwen_Qwen3-VL-4B-Instruct-Q4_0.gguf|llm.gguf",
        "zhiyuanasad/flux2_klein_adreno/resolve/main/vae.safetensors|vae.safetensors",
        "Qwen/Qwen3-VL-4B-Instruct/resolve/main/tokenizer.json|tokenizer.json"
    )

    val ZIMAGE_PACKAGE_FILES = listOf(
        ditPackageFile(
            "Kijai/Z-Image_comfy_fp8_scaled/resolve/main/z-image-turbo_fp8_scaled_e4m3fn_KJ.safetensors|dit.safetensors",
            "JoaoZaokk/Z-Image-Turbo-W4A4-ConvRot/resolve/main/zimage_turbo_w4a4.safetensors|dit-convrot.safetensors"
        ),
        "zhiyuanasad/z_image_turbo_adreno/resolve/main/llm.gguf|llm.gguf",
        "zhiyuanasad/z_image_turbo_adreno/resolve/main/vae.safetensors|vae.safetensors",
        "Tongyi-MAI/Z-Image-Turbo/resolve/main/tokenizer/tokenizer.json|tokenizer.json"
    )

    // Exact upstream Model.QWEN_IMAGE_2_1_PACKAGE_FILES (db162df).
    val QWEN_IMAGE_2_1_PACKAGE_FILES = listOf(
        ditPackageFile(
            "unsloth/Qwen-Image-2.1-FP8/resolve/main/Qwen-Image-2.1-FP8.safetensors|dit.safetensors",
            "poor7/Models/resolve/main/qwen_image_2.1-int4_convrot.safetensors|dit-convrot.safetensors"
        ),
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/Qwen_Qwen3-VL-8B-Instruct-Q4_0.gguf|llm.gguf",
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/mmproj-Qwen_Qwen3-VL-8B-Instruct-f16.gguf|llm_vision.gguf",
        "Qwen/Qwen3-VL-8B-Instruct/resolve/main/tokenizer.json|tokenizer.json",
        "Comfy-Org/Qwen-Image-2.1/resolve/main/vae/qwen_image_2.1_vae_bf16.safetensors|vae.safetensors"
    )

    val QWEN_IMAGE_2_1_TURBO_PACKAGE_FILES = listOf(
        ditPackageFile(
            "unsloth/Qwen-Image-2.1-Turbo-FP8/resolve/main/Qwen-Image-2.1-Turbo-FP8.safetensors|dit.safetensors",
            "toxicdog/Qwen-Image-2.1-Turbo-INT4-ConvRot/resolve/main/diffusion_models/qwen_image_2.1_turbo_int4_convrot.safetensors|dit-convrot.safetensors"
        ),
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/Qwen_Qwen3-VL-8B-Instruct-Q4_0.gguf|llm.gguf",
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/mmproj-Qwen_Qwen3-VL-8B-Instruct-f16.gguf|llm_vision.gguf",
        "Qwen/Qwen3-VL-8B-Instruct/resolve/main/tokenizer.json|tokenizer.json",
        "Comfy-Org/Qwen-Image-2.1/resolve/main/vae/qwen_image_2.1_vae_bf16.safetensors|vae.safetensors"
    )

    // Community Qwen Image 2.1 checkpoints. Both use the existing Qwen3-VL
    // text encoder / vision projector / tokenizer and the matching Qwen 2.1 VAE.
    // Only the diffusion transformer differs; each model gets an isolated directory.
    val QWEN_IMAGE_2_1_OMNI_UNCENSORED_PACKAGE_FILES = listOf(
        "chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized/resolve/main/omni_v0.2/qwen-image-2.1-omni-v0.2-Q4_K_M.gguf|dit.gguf",
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/Qwen_Qwen3-VL-8B-Instruct-Q4_0.gguf|llm.gguf",
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/mmproj-Qwen_Qwen3-VL-8B-Instruct-f16.gguf|llm_vision.gguf",
        "Qwen/Qwen3-VL-8B-Instruct/resolve/main/tokenizer.json|tokenizer.json",
        "Comfy-Org/Qwen-Image-2.1/resolve/main/vae/qwen_image_2.1_vae_bf16.safetensors|vae.safetensors"
    )

    val QWEN_IMAGE_2_1_UNCENSORED_GGUF_PACKAGE_FILES = listOf(
        "RaymondJ/Qwen-Image-2.1-Uncensored-GGUF/resolve/main/qwen-image-2.1-UC-Q4_K_M.gguf|dit.gguf",
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/Qwen_Qwen3-VL-8B-Instruct-Q4_0.gguf|llm.gguf",
        "bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF/resolve/main/mmproj-Qwen_Qwen3-VL-8B-Instruct-f16.gguf|llm_vision.gguf",
        "Qwen/Qwen3-VL-8B-Instruct/resolve/main/tokenizer.json|tokenizer.json",
        "Comfy-Org/Qwen-Image-2.1/resolve/main/vae/qwen_image_2.1_vae_bf16.safetensors|vae.safetensors"
    )

    val KREA_2_TURBO_PACKAGE_FILES = listOf(
        ditPackageFile(
            "gguf-org/krea-2-gguf/resolve/main/krea2_turbo-mxfp4_moe.gguf|dit.gguf",
            "poor7/Models/resolve/main/krea2_turbo_int4.safetensors|dit-convrot.safetensors"
        ),
        "bartowski/Qwen_Qwen3-VL-4B-Instruct-GGUF/resolve/main/Qwen_Qwen3-VL-4B-Instruct-Q4_0.gguf|llm.gguf",
        "bartowski/Qwen_Qwen3-VL-4B-Instruct-GGUF/resolve/main/mmproj-Qwen_Qwen3-VL-4B-Instruct-f16.gguf|llm_vision.gguf",
        "Qwen/Qwen3-VL-4B-Instruct/resolve/main/tokenizer.json|tokenizer.json",
        "Osrivers/wan_2.1_vae.safetensors/resolve/main/wan_2.1_vae.safetensors|vae.safetensors"
    )

    // Required file layouts matching xororz/local-dream main.cpp lines 31-44
    fun sd15CpuWeightFiles(): List<RequiredWeightFileSpec> = listOf(
        RequiredWeightFileSpec("tokenizer.json", "CLIP BPE Tokenizer JSON", 1024L),
        RequiredWeightFileSpec("clip_v2.mnn", "CLIP Text Encoder MNN graph", 4096L),
        RequiredWeightFileSpec("pos_emb.bin", "CLIP Position Embeddings", 512L),
        RequiredWeightFileSpec("token_emb.bin", "CLIP Token Embeddings", 4096L),
        RequiredWeightFileSpec("unet.mnn", "SD 1.5 UNet Denoiser MNN graph", 16384L),
        RequiredWeightFileSpec("vae_decoder.mnn", "VAE Decoder MNN graph", 4096L),
        RequiredWeightFileSpec("vae_encoder.mnn", "VAE Encoder MNN graph (Img2Img/Inpaint)", 4096L)
    )

    fun sd15NpuWeightFiles(): List<RequiredWeightFileSpec> = listOf(
        RequiredWeightFileSpec("tokenizer.json", "CLIP BPE Tokenizer JSON", 1024L),
        RequiredWeightFileSpec("clip_v2.mnn", "CLIP Text Encoder MNN graph", 4096L),
        RequiredWeightFileSpec("pos_emb.bin", "CLIP Position Embeddings", 512L),
        RequiredWeightFileSpec("token_emb.bin", "CLIP Token Embeddings", 4096L),
        RequiredWeightFileSpec("unet.bin", "SD 1.5 UNet QNN HTP Context Binary", 16384L),
        RequiredWeightFileSpec("vae_decoder.bin", "VAE Decoder QNN HTP Context Binary", 4096L),
        RequiredWeightFileSpec("vae_encoder.bin", "VAE Encoder QNN HTP Context Binary", 4096L)
    )

    fun sdxlNpuWeightFiles(): List<RequiredWeightFileSpec> = listOf(
        RequiredWeightFileSpec("tokenizer.json", "SDXL Tokenizer JSON", 1024L),
        RequiredWeightFileSpec("clip.mnn", "CLIP-L Text Encoder MNN", 4096L),
        RequiredWeightFileSpec("pos_emb.bin", "CLIP-L Position Embeddings", 512L),
        RequiredWeightFileSpec("token_emb.bin", "CLIP-L Token Embeddings", 4096L),
        RequiredWeightFileSpec("clip_2.mnn", "OpenCLIP-G Text Encoder MNN", 4096L),
        RequiredWeightFileSpec("pos_emb_2.bin", "OpenCLIP-G Position Embeddings", 512L),
        RequiredWeightFileSpec("token_emb_2.bin", "OpenCLIP-G Token Embeddings", 4096L),
        RequiredWeightFileSpec("unet.bin", "SDXL UNet QNN HTP Context Binary", 16384L),
        RequiredWeightFileSpec("vae_decoder.bin", "SDXL VAE Decoder QNN HTP Context Binary", 4096L),
        RequiredWeightFileSpec("vae_encoder.bin", "SDXL VAE Encoder QNN HTP Context Binary", 4096L)
    )

    fun ditPackageWeightFiles(entries: List<String>): List<RequiredWeightFileSpec> {
        return entries.map { entry ->
            val remote = entry.substringBefore('|')
            val local = entry.substringAfter('|', remote.substringAfterLast('/'))
            val minBytes = if (local.endsWith(".json")) 512L else 16384L
            RequiredWeightFileSpec(
                fileName = local,
                description = "DiT Component ($local ← $remote)",
                minValidSizeBytes = minBytes,
                remoteDownloadUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/$remote"
            )
        }
    }

    private val sd15ParameterSpec = ModelParameterSpec(
        supportedResolutions = listOf(512 to 512, 384 to 384, 512 to 768, 768 to 512),
        defaultWidth = 512,
        defaultHeight = 512,
        minSteps = 1,
        maxSteps = 50,
        defaultSteps = 20,
        minGuidanceScale = 1.0f,
        maxGuidanceScale = 20.0f,
        defaultGuidanceScale = 7.0f,
        supportedSamplers = listOf("dpm", "dpm_karras", "euler_a", "euler_a_karras", "euler", "lcm"),
        defaultSampler = "dpm",
        supportsNegativePrompt = true,
        maxReferenceImages = 1
    )

    // MyAI currently starts SD1.5 NPU without Local Dream's optional --patch argument.
    // Keep the NPU catalog limited to the base UNet until patch switching is wired end-to-end.
    private val sd15NpuParameterSpec = sd15ParameterSpec.copy(
        supportedResolutions = listOf(512 to 512)
    )

    private val sdxlStandardParameterSpec = ModelParameterSpec(
        supportedResolutions = listOf(1024 to 1024, 768 to 1024, 1024 to 768),
        defaultWidth = 1024,
        defaultHeight = 1024,
        minSteps = 1,
        maxSteps = 50,
        defaultSteps = 20,
        minGuidanceScale = 1.0f,
        maxGuidanceScale = 20.0f,
        defaultGuidanceScale = 7.0f,
        supportedSamplers = listOf("dpm", "dpm_karras", "euler_a", "euler", "lcm"),
        defaultSampler = "dpm",
        supportsNegativePrompt = true,
        maxReferenceImages = 1
    )

    private val sdxlDmd2ParameterSpec = ModelParameterSpec(
        supportedResolutions = listOf(1024 to 1024, 768 to 1024, 1024 to 768),
        defaultWidth = 1024,
        defaultHeight = 1024,
        minSteps = 1,
        maxSteps = 20,
        defaultSteps = 8,
        minGuidanceScale = 1.0f,
        maxGuidanceScale = 5.0f,
        defaultGuidanceScale = 1.0f,
        supportedSamplers = listOf("lcm", "euler", "euler_a", "dpm"),
        defaultSampler = "lcm",
        supportsNegativePrompt = false,
        maxReferenceImages = 1
    )

    private fun buildBuiltInCatalog(): List<AiModelSpec> {
        val suffix = detectCurrentDeviceSuffix()
        val builtInModels = listOf(
            // =========================================================================
            // 1. SD 1.5 CPU / GPU (MNN) — xororz/sd-mnn
            // =========================================================================
            AiModelSpec(
                id = ID_ABSOLUTE_REALITY_CPU,
                displayName = "Absolute Reality (CPU/GPU)",
                version = "v1.8.1 MNN",
                developer = "xororz / Lykon",
                baseModelAuthor = "Lykon",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 MNN (sd15cpu)",
                localDreamBackendType = "sd15cpu",
                runtimeFamily = ModelRuntimeFamily.MNN_CPU_GPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.mnn + .bin)",
                downloadSizeBytes = 1_260_000_000L,
                approximateSizeLabel = "1.2 GB",
                minRamMb = 4096,
                recommendedRamMb = 6144,
                minSnapdragonTier = 0,
                supportedBackends = listOf(ComputeBackend.MNN_ARM_CPU, ComputeBackend.MNN_OPENCL_GPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "15–45s / 20 steps (CPU/OpenCL)",
                qualityRating = 4,
                speedRating = 4,
                description = "Model tạo ảnh chân thực SD 1.5 biên dịch cho MNN (CPU & OpenCL GPU) từ xororz/sd-mnn.",
                technicalNotes = "Gói ZIP chuẩn của Local Dream (--type sd15cpu): gồm tokenizer.json, clip_v2.mnn, pos_emb.bin, token_emb.bin, unet.mnn, vae_encoder.mnn, vae_decoder.mnn.",
                officialSourceUrl = "https://huggingface.co/xororz/sd-mnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-mnn/resolve/main/AbsoluteReality.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = false,
                requiredNativeJniLibs = listOf("stable_diffusion_core"),
                requiredWeightFiles = sd15CpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Mọi thiết bị Android arm64-v8a có thực thi Local Dream MNN"),
                searchKeywords = listOf("absolutereality", "absoluterealitycpu", "sd15", "sd 1.5", "mnn", "cpu", "gpu", "realistic", "local dream"),
                parameterSpec = sd15ParameterSpec.copy(
                    defaultPromptSuggestion = "masterpiece, best quality, ultra-detailed, realistic, 8k, a cat on grass,",
                    defaultNegativePromptSuggestion = "worst quality, low quality, normal quality, poorly drawn, lowres, blurry, watermark"
                ),
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_CHILLOUTMIX_CPU,
                displayName = "ChilloutMix (CPU/GPU)",
                version = "v1.0 MNN",
                developer = "xororz / TASUKU2023",
                baseModelAuthor = "TASUKU2023",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 MNN (sd15cpu)",
                localDreamBackendType = "sd15cpu",
                runtimeFamily = ModelRuntimeFamily.MNN_CPU_GPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.mnn + .bin)",
                downloadSizeBytes = 1_260_000_000L,
                approximateSizeLabel = "1.2 GB",
                minRamMb = 4096,
                recommendedRamMb = 6144,
                minSnapdragonTier = 0,
                supportedBackends = listOf(ComputeBackend.MNN_ARM_CPU, ComputeBackend.MNN_OPENCL_GPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "15–45s / 20 steps (CPU/OpenCL)",
                qualityRating = 4,
                speedRating = 4,
                description = "Model chân dung & bán chân thực ChilloutMix biên dịch cho MNN CPU/GPU từ xororz/sd-mnn.",
                technicalNotes = "Chạy qua Local Dream --type sd15cpu (MNN Interpreter mmap).",
                officialSourceUrl = "https://huggingface.co/xororz/sd-mnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-mnn/resolve/main/ChilloutMix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = false,
                requiredNativeJniLibs = listOf("stable_diffusion_core"),
                requiredWeightFiles = sd15CpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Mọi thiết bị Android arm64-v8a có thực thi Local Dream MNN"),
                searchKeywords = listOf("chilloutmix", "chilloutmixcpu", "sd15", "sd 1.5", "mnn", "cpu", "gpu", "portrait", "local dream"),
                parameterSpec = sd15ParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_ANYTHING_V5_CPU,
                displayName = "Anything V5.0 (CPU/GPU)",
                version = "v5.0 MNN",
                developer = "xororz / Yuno779",
                baseModelAuthor = "Yuno779",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 MNN (sd15cpu)",
                localDreamBackendType = "sd15cpu",
                runtimeFamily = ModelRuntimeFamily.MNN_CPU_GPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.mnn + .bin)",
                downloadSizeBytes = 1_250_000_000L,
                approximateSizeLabel = "1.2 GB",
                minRamMb = 4096,
                recommendedRamMb = 6144,
                minSnapdragonTier = 0,
                supportedBackends = listOf(ComputeBackend.MNN_ARM_CPU, ComputeBackend.MNN_OPENCL_GPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "15–45s / 20 steps (CPU/OpenCL)",
                qualityRating = 4,
                speedRating = 4,
                description = "Model Anime phổ biến Anything V5.0 biên dịch cho MNN CPU/GPU từ xororz/sd-mnn.",
                technicalNotes = "Chạy qua Local Dream --type sd15cpu.",
                officialSourceUrl = "https://huggingface.co/xororz/sd-mnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-mnn/resolve/main/AnythingV5.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = false,
                requiredNativeJniLibs = listOf("stable_diffusion_core"),
                requiredWeightFiles = sd15CpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Mọi thiết bị Android arm64-v8a có thực thi Local Dream MNN"),
                searchKeywords = listOf("anythingv5", "anythingv5cpu", "anything", "anime", "sd15", "mnn", "cpu", "local dream"),
                parameterSpec = sd15ParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_QTEAMIX_CPU,
                displayName = "QteaMix (CPU/GPU)",
                version = "v1.0 MNN",
                developer = "xororz",
                baseModelAuthor = "QteaMix",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 MNN (sd15cpu)",
                localDreamBackendType = "sd15cpu",
                runtimeFamily = ModelRuntimeFamily.MNN_CPU_GPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.mnn + .bin)",
                downloadSizeBytes = 1_240_000_000L,
                approximateSizeLabel = "1.2 GB",
                minRamMb = 4096,
                recommendedRamMb = 6144,
                minSnapdragonTier = 0,
                supportedBackends = listOf(ComputeBackend.MNN_ARM_CPU, ComputeBackend.MNN_OPENCL_GPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "15–45s / 20 steps (CPU/OpenCL)",
                qualityRating = 4,
                speedRating = 4,
                description = "Model Chibi & Anime QteaMix biên dịch cho MNN CPU/GPU từ xororz/sd-mnn.",
                technicalNotes = "Chạy qua Local Dream --type sd15cpu.",
                officialSourceUrl = "https://huggingface.co/xororz/sd-mnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-mnn/resolve/main/QteaMix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = false,
                requiredNativeJniLibs = listOf("stable_diffusion_core"),
                requiredWeightFiles = sd15CpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Mọi thiết bị Android arm64-v8a có thực thi Local Dream MNN"),
                searchKeywords = listOf("qteamix", "qteamixcpu", "chibi", "anime", "sd15", "mnn", "cpu"),
                parameterSpec = sd15ParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_CUTEYUKIMIX_CPU,
                displayName = "CuteYukiMix (CPU/GPU)",
                version = "v1.0 MNN",
                developer = "xororz",
                baseModelAuthor = "CuteYukiMix",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 MNN (sd15cpu)",
                localDreamBackendType = "sd15cpu",
                runtimeFamily = ModelRuntimeFamily.MNN_CPU_GPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.mnn + .bin)",
                downloadSizeBytes = 1_240_000_000L,
                approximateSizeLabel = "1.2 GB",
                minRamMb = 4096,
                recommendedRamMb = 6144,
                minSnapdragonTier = 0,
                supportedBackends = listOf(ComputeBackend.MNN_ARM_CPU, ComputeBackend.MNN_OPENCL_GPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "15–45s / 20 steps (CPU/OpenCL)",
                qualityRating = 4,
                speedRating = 4,
                description = "Model Cute Anime CuteYukiMix biên dịch cho MNN CPU/GPU từ xororz/sd-mnn.",
                technicalNotes = "Chạy qua Local Dream --type sd15cpu.",
                officialSourceUrl = "https://huggingface.co/xororz/sd-mnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-mnn/resolve/main/CuteYukiMix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = false,
                requiredNativeJniLibs = listOf("stable_diffusion_core"),
                requiredWeightFiles = sd15CpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Mọi thiết bị Android arm64-v8a có thực thi Local Dream MNN"),
                searchKeywords = listOf("cuteyukimix", "cuteyukimixcpu", "anime", "sd15", "mnn", "cpu"),
                parameterSpec = sd15ParameterSpec,
                engineId = "engine_local_dream"
            ),

            // =========================================================================
            // 2. SDXL Models (Qualcomm QNN 2.28 — Snapdragon 8 Gen 3 / 8 Elite)
            // =========================================================================
            AiModelSpec(
                id = ID_CYBER_REALISTIC_V10,
                displayName = "CyberRealistic v10",
                version = "v10.0 QNN 2.28 (8gen3)",
                developer = "xororz / Cyberdelia",
                baseModelAuthor = "Cyberdelia",
                modelFamily = "SDXL",
                architecture = "SDXL QNN HTP (sdxl)",
                localDreamBackendType = "sdxl",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SDXL,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 4_200_000_000L,
                approximateSizeLabel = "4.2 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "8–14s / 24 steps (NPU 8 Gen 3+)",
                qualityRating = 5,
                speedRating = 4,
                description = "Model tạo ảnh chân thực SDXL CyberRealistic v10 biên dịch QNN 2.28 cho Snapdragon 8 Gen 3 / 8 Elite.",
                technicalNotes = "Tối đa 225 token nội dung. Graph 77 vị trí xử lý riêng từng đoạn rồi phối hợp dự đoán nên prompt dài sẽ chậm hơn. Để dùng LoRA, chọn CyberRealistic XL v10 · LoRA NPU. Nguồn: xororz/sdxl-qnn/resolve/main/cyber_realistic_v10_qnn2.28_8gen3.zip. Yêu cầu SoC thuộc nhóm SDXL capable (SM8650, SM8750, SM8850+).",
                officialSourceUrl = "https://huggingface.co/xororz/sdxl-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sdxl-qnn/resolve/main/cyber_realistic_v10_qnn2.28_8gen3.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL++-M",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sdxlNpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Gen 3 (SM8650)", "Snapdragon 8 Elite (SM8750)"),
                searchKeywords = listOf("cyberrealistic", "cyber_realistic_v10", "cyber", "v10", "sdxl", "qnn", "npu", "8gen3", "realistic"),
                parameterSpec = sdxlStandardParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_CYBER_REALISTIC_V10_DMD2,
                displayName = "CyberRealistic v10 DMD2",
                version = "v10.0 DMD2 QNN 2.28 (8gen3)",
                developer = "xororz / Cyberdelia",
                baseModelAuthor = "Cyberdelia",
                modelFamily = "SDXL",
                architecture = "SDXL DMD2 Distilled QNN (sdxl)",
                localDreamBackendType = "sdxl",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SDXL,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 4_200_000_000L,
                approximateSizeLabel = "4.2 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "2.5–4.5s / 6 steps (NPU 8 Gen 3+)",
                qualityRating = 5,
                speedRating = 5,
                description = "Biến thể CyberRealistic v10 tích hợp DMD2 LoRA tăng tốc tạo ảnh 1024×1024 chỉ với 4–8 steps trên NPU.",
                technicalNotes = "Tối đa 225 token nội dung. Graph 77 vị trí xử lý riêng từng đoạn rồi phối hợp dự đoán nên prompt dài sẽ chậm hơn. Để dùng LoRA, chọn CyberRealistic XL v10 · LoRA NPU. Nguồn: xororz/sdxl-qnn/resolve/main/cyber_realistic_v10_dmd2_qnn2.28_8gen3.zip. Kèm config.json tối ưu steps/CFG/scheduler.",
                officialSourceUrl = "https://huggingface.co/xororz/sdxl-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sdxl-qnn/resolve/main/cyber_realistic_v10_dmd2_qnn2.28_8gen3.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL++-M",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sdxlNpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Gen 3 (SM8650)", "Snapdragon 8 Elite (SM8750)"),
                searchKeywords = listOf("cyberrealistic", "cyber_realistic_v10_dmd2", "dmd2", "sdxl", "qnn", "npu", "8gen3", "fast"),
                parameterSpec = sdxlDmd2ParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_ILLUSTRIOUS_V16,
                displayName = "Illustrious v16",
                version = "v16 QNN 2.28 (8gen3)",
                developer = "xororz / WAI",
                baseModelAuthor = "WAI-Illustrious",
                modelFamily = "SDXL",
                architecture = "SDXL QNN HTP (sdxl)",
                localDreamBackendType = "sdxl",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SDXL,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 4_200_000_000L,
                approximateSizeLabel = "4.2 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "8–14s / 24 steps (NPU 8 Gen 3+)",
                qualityRating = 5,
                speedRating = 4,
                description = "WAI Illustrious SDXL v16 biên dịch QNN 2.28 cho Snapdragon 8 Gen 3 / 8 Elite.",
                technicalNotes = "Nguồn: xororz/sdxl-qnn/resolve/main/illustrious_v16_qnn2.28_8gen3.zip.",
                officialSourceUrl = "https://huggingface.co/xororz/sdxl-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sdxl-qnn/resolve/main/illustrious_v16_qnn2.28_8gen3.zip",
                isZipArchive = true,
                licenseName = "Fair AI Public License 1.0-SD",
                isLightweight = false,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sdxlNpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Gen 3 (SM8650)", "Snapdragon 8 Elite (SM8750)"),
                searchKeywords = listOf("illustrious", "illustrious_v16", "wai", "sdxl", "anime", "qnn", "npu", "8gen3"),
                parameterSpec = sdxlStandardParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_ILLUSTRIOUS_V16_DMD2,
                displayName = "Illustrious v16 DMD2",
                version = "v16 DMD2 QNN 2.28 (8gen3)",
                developer = "xororz / WAI",
                baseModelAuthor = "WAI-Illustrious",
                modelFamily = "SDXL",
                architecture = "SDXL DMD2 Distilled QNN (sdxl)",
                localDreamBackendType = "sdxl",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SDXL,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 4_200_000_000L,
                approximateSizeLabel = "4.2 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "2.5–4.5s / 6 steps (NPU 8 Gen 3+)",
                qualityRating = 5,
                speedRating = 5,
                description = "WAI Illustrious SDXL v16 tích hợp DMD2 LoRA tạo ảnh tốc độ cao (4–8 steps) trên NPU.",
                technicalNotes = "Nguồn: xororz/sdxl-qnn/resolve/main/illustrious_v16_dmd2_qnn2.28_8gen3.zip.",
                officialSourceUrl = "https://huggingface.co/xororz/sdxl-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sdxl-qnn/resolve/main/illustrious_v16_dmd2_qnn2.28_8gen3.zip",
                isZipArchive = true,
                licenseName = "Fair AI Public License 1.0-SD",
                isLightweight = false,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sdxlNpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Gen 3 (SM8650)", "Snapdragon 8 Elite (SM8750)"),
                searchKeywords = listOf("illustrious", "illustrious_v16_dmd2", "dmd2", "wai", "sdxl", "anime", "qnn", "npu"),
                parameterSpec = sdxlDmd2ParameterSpec,
                engineId = "engine_local_dream"
            ),

            // =========================================================================
            // 3. DiT Models (FLUX.2 Klein 4B, Z-Image Turbo, Qwen Image 2.1, Krea 2)
            //    Executed by libdit_engine.so on SM8750+ (Snapdragon 8 Elite+)
            // =========================================================================
            AiModelSpec(
                id = ID_FLUX2_KLEIN_4B,
                displayName = "FLUX.2 Klein 4B",
                version = "4B FP8 DiT (4 steps)",
                developer = "Black Forest Labs / xororz",
                baseModelAuthor = "black-forest-labs",
                modelFamily = "FLUX",
                architecture = "4B DiT + Qwen3-4B (klein)",
                localDreamBackendType = "klein",
                ditMarkerFileName = "KLEIN",
                runtimeFamily = ModelRuntimeFamily.DIT_NPU,
                architectureFamily = ModelArchitectureFamily.FLUX_DIT,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "Multi-File (dit.safetensors + llm.gguf + vae.safetensors)",
                downloadSizeBytes = 6_700_000_000L,
                approximateSizeLabel = "6.7 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                requiresSm8750ForDit = true,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.MULTI_REFERENCE,
                ),
                expectedLatencyLabel = "4–7s / 4 steps (Hexagon HTP SM8750+)",
                qualityRating = 5,
                speedRating = 5,
                description = "FLUX.2 Klein 4B (4B DiT, 4 steps, Euler, CFG 1.0) tích hợp trong Local Dream cho Snapdragon 8 Elite (SM8750+).",
                technicalNotes = "Gói 4 file chuẩn của Local Dream (Model.KLEIN_PACKAGE_FILES): dit.safetensors (black-forest-labs/FLUX.2-klein-4b-fp8), llm.gguf & vae.safetensors (zhiyuanasad/flux2_klein_adreno), tokenizer.json (Qwen/Qwen3-4B) + marker KLEIN. Chạy qua libdit_engine.so (--type klein).",
                officialSourceUrl = "https://huggingface.co/black-forest-labs/FLUX.2-klein-4b-fp8",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/black-forest-labs/FLUX.2-klein-4b-fp8/resolve/main/flux-2-klein-4b-fp8.safetensors",
                isZipArchive = false,
                multiFilePackageEntries = KLEIN_PACKAGE_FILES,
                licenseName = "Apache-2.0",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
                requiredWeightFiles = ditPackageWeightFiles(KLEIN_PACKAGE_FILES),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Elite (SM8750 / SM8750P) và mới hơn"),
                searchKeywords = listOf(
                    "flux", "flux2", "flux.2", "klein", "4b", "flux2_klein_4b",
                    "black-forest-labs", "dit", "safetensors", "gguf", "qwen3", "local dream"
                ),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                    defaultWidth = 1024,
                    defaultHeight = 1024,
                    minSteps = 1,
                    maxSteps = 16,
                    defaultSteps = 4,
                    minGuidanceScale = 1.0f,
                    maxGuidanceScale = 5.0f,
                    defaultGuidanceScale = 1.0f,
                    supportedSamplers = listOf("euler"),
                    defaultSampler = "euler",
                    supportsNegativePrompt = false,
                    maxReferenceImages = 3
                ),
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_Z_IMAGE_TURBO,
                displayName = "Z-Image Turbo",
                version = "6B FP8 DiT (8 steps)",
                developer = "Tongyi-MAI / Kijai / xororz",
                baseModelAuthor = "Tongyi-MAI",
                modelFamily = "DiT",
                architecture = "6B DiT + Qwen3-4B (zimage)",
                localDreamBackendType = "zimage",
                ditMarkerFileName = "ZIMAGE",
                runtimeFamily = ModelRuntimeFamily.DIT_NPU,
                architectureFamily = ModelArchitectureFamily.FLUX_DIT,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "Multi-File (dit.safetensors + llm.gguf + vae.safetensors)",
                downloadSizeBytes = 8_800_000_000L,
                approximateSizeLabel = "8.8 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                requiresSm8750ForDit = true,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE
                ),
                expectedLatencyLabel = "6–10s / 8 steps (Hexagon HTP SM8750+)",
                qualityRating = 5,
                speedRating = 5,
                description = "Z-Image Turbo (6B DiT, 8 steps, Euler) chạy trên libdit_engine.so của Local Dream (SM8750+).",
                technicalNotes = "Gói 4 file chuẩn của Local Dream (Model.ZIMAGE_PACKAGE_FILES) + marker ZIMAGE.",
                officialSourceUrl = "https://huggingface.co/Kijai/Z-Image_comfy_fp8_scaled",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/Kijai/Z-Image_comfy_fp8_scaled/resolve/main/z-image-turbo_fp8_scaled_e4m3fn_KJ.safetensors",
                isZipArchive = false,
                multiFilePackageEntries = ZIMAGE_PACKAGE_FILES,
                licenseName = "Apache-2.0",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
                requiredWeightFiles = ditPackageWeightFiles(ZIMAGE_PACKAGE_FILES),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Elite (SM8750 / SM8750P) và mới hơn"),
                searchKeywords = listOf("z-image", "z_image_turbo", "zimage", "6b", "dit", "turbo", "local dream"),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                    defaultWidth = 1024,
                    defaultHeight = 1024,
                    minSteps = 1,
                    maxSteps = 20,
                    defaultSteps = 8,
                    minGuidanceScale = 1.0f,
                    maxGuidanceScale = 5.0f,
                    defaultGuidanceScale = 1.0f,
                    supportedSamplers = listOf("euler"),
                    defaultSampler = "euler",
                    supportsNegativePrompt = false,
                    maxReferenceImages = 1
                ),
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_QWEN_IMAGE_2_1,
                displayName = "Qwen Image 2.1",
                version = "FP8 DiT + Qwen3-VL-8B (20 steps)",
                developer = "Qwen / unsloth / xororz",
                baseModelAuthor = "Qwen",
                modelFamily = "DiT",
                architecture = "FP8 DiT + Qwen3-VL-8B (qwen21)",
                localDreamBackendType = "qwen21",
                ditMarkerFileName = "QWEN_IMAGE_2_1",
                runtimeFamily = ModelRuntimeFamily.DIT_NPU,
                architectureFamily = ModelArchitectureFamily.FLUX_DIT,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "Multi-File (dit.safetensors + llm.gguf + llm_vision.gguf + vae)",
                downloadSizeBytes = 13_700_000_000L,
                approximateSizeLabel = "13.7 GB",
                minRamMb = 16384,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                requiresSm8750ForDit = true,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK,
                    ModelTaskCapability.MULTI_REFERENCE,
                ),
                expectedLatencyLabel = "10–18s / 20 steps (Hexagon HTP SM8750+)",
                qualityRating = 5,
                speedRating = 4,
                description = "Qwen Image 2.1 (FP8 DiT với Qwen3-VL-8B, 20 steps) chạy trên libdit_engine.so.",
                technicalNotes = "Gói 5 file chuẩn của Local Dream (Model.QWEN_IMAGE_2_1_PACKAGE_FILES) + marker QWEN_IMAGE_2_1.",
                officialSourceUrl = "https://huggingface.co/unsloth/Qwen-Image-2.1-FP8",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/unsloth/Qwen-Image-2.1-FP8/resolve/main/Qwen-Image-2.1-FP8.safetensors",
                isZipArchive = false,
                multiFilePackageEntries = QWEN_IMAGE_2_1_PACKAGE_FILES,
                licenseName = "Apache-2.0",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
                requiredWeightFiles = ditPackageWeightFiles(QWEN_IMAGE_2_1_PACKAGE_FILES),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Elite (SM8750) 16GB RAM"),
                searchKeywords = listOf("qwen", "qwen_image_2_1", "qwen21", "dit", "turbo", "local dream"),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                    defaultWidth = 1024,
                    defaultHeight = 1024,
                    minSteps = 1,
                    maxSteps = 25,
                    defaultSteps = 20,
                    minGuidanceScale = 1.0f,
                    maxGuidanceScale = 5.0f,
                    defaultGuidanceScale = 1.0f,
                    supportedSamplers = listOf("euler"),
                    defaultSampler = "euler",
                    // Qwen Base can use true CFG when the user supplies a negative prompt.
                    // Keep CFG=1.0 as the default unguided sampling path.
                    supportsNegativePrompt = true,
                    maxReferenceImages = 3
                ),
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_QWEN_IMAGE_2_1_TURBO,
                displayName = "Qwen Image 2.1 Turbo",
                version = "FP8 DiT + Qwen3-VL-8B (8 steps)",
                developer = "Qwen / unsloth / xororz",
                baseModelAuthor = "Qwen",
                modelFamily = "DiT",
                architecture = "FP8 DiT + Qwen3-VL-8B (qwen21)",
                localDreamBackendType = "qwen21",
                ditMarkerFileName = "QWEN_IMAGE_2_1",
                runtimeFamily = ModelRuntimeFamily.DIT_NPU,
                architectureFamily = ModelArchitectureFamily.FLUX_DIT,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "Multi-File (dit.safetensors + llm.gguf + llm_vision.gguf + vae)",
                downloadSizeBytes = 13_700_000_000L,
                approximateSizeLabel = "13.7 GB",
                minRamMb = 16384,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                requiresSm8750ForDit = true,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK,
                    ModelTaskCapability.MULTI_REFERENCE,
                ),
                expectedLatencyLabel = "10–18s / 8 steps (Hexagon HTP SM8750+)",
                qualityRating = 5,
                speedRating = 4,
                description = "Qwen Image 2.1 Turbo (FP8 DiT với Qwen3-VL-8B, 8 steps) chạy trên libdit_engine.so.",
                technicalNotes = "Gói 5 file chuẩn của Local Dream (Model.QWEN_IMAGE_2_1_TURBO_PACKAGE_FILES) + marker QWEN_IMAGE_2_1.",
                officialSourceUrl = "https://huggingface.co/unsloth/Qwen-Image-2.1-Turbo-FP8",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/unsloth/Qwen-Image-2.1-Turbo-FP8/resolve/main/Qwen-Image-2.1-Turbo-FP8.safetensors",
                isZipArchive = false,
                multiFilePackageEntries = QWEN_IMAGE_2_1_TURBO_PACKAGE_FILES,
                licenseName = "Apache-2.0",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
                // Pin both official transformer variants. A partial or wrong large
                // checkpoint must never be accepted only because it is larger than 16 KB.
                requiredWeightFiles = ditPackageWeightFiles(QWEN_IMAGE_2_1_TURBO_PACKAGE_FILES).map { file ->
                    when (file.fileName) {
                        "dit.safetensors" -> file.copy(
                            expectedSha256 = "e76adc43f2b3e9bd70455583d717bbdba2670c78bfd7421cf155b779e340cbac"
                        )
                        "dit-convrot.safetensors" -> file.copy(
                            expectedSha256 = "1ea2e40d3cdac4eb06a05bcd0dbeaf67f131ba01d3ed0519708ca61a6efed29e"
                        )
                        else -> file
                    }
                },
                verifiedCompatibleDevices = listOf("Snapdragon 8 Elite (SM8750) 16GB RAM"),
                searchKeywords = listOf("qwen", "qwen_image_2_1_turbo", "qwen21", "dit", "turbo", "local dream"),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                    defaultWidth = 1024,
                    defaultHeight = 1024,
                    minSteps = 8,
                    maxSteps = 8,
                    defaultSteps = 8,
                    minGuidanceScale = 1.0f,
                    maxGuidanceScale = 1.0f,
                    defaultGuidanceScale = 1.0f,
                    supportedSamplers = listOf("euler"),
                    defaultSampler = "euler",
                    supportsNegativePrompt = false,
                    maxReferenceImages = 3
                ),
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_KREA_2_TURBO,
                displayName = "Krea 2 Turbo",
                version = "12B MXFP4 MoE DiT (8 steps)",
                developer = "Krea / gguf-org / xororz",
                baseModelAuthor = "Krea",
                modelFamily = "DiT",
                architecture = "12B DiT + Qwen3-VL-4B (krea2turbo)",
                localDreamBackendType = "krea2turbo",
                ditMarkerFileName = "KREA_2_TURBO",
                runtimeFamily = ModelRuntimeFamily.DIT_NPU,
                architectureFamily = ModelArchitectureFamily.FLUX_DIT,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "Multi-File (dit.gguf + llm.gguf + llm_vision.gguf + vae)",
                downloadSizeBytes = 9_600_000_000L,
                approximateSizeLabel = "9.6 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                requiresSm8750ForDit = true,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                // Krea 2 Turbo accepts a single input image through the generic
                // Local Dream img2img payload (image + denoise_strength). Keep this
                // separate from the Qwen/Klein native multi-reference conditioning.
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE
                ),
                expectedLatencyLabel = "8–15s / 8 steps (Hexagon HTP SM8750+)",
                qualityRating = 5,
                speedRating = 4,
                description = "Krea 2 Turbo (12B DiT, 8 steps) chạy trên libdit_engine.so của Local Dream.",
                technicalNotes = "Gói 5 file chuẩn của Local Dream (Model.KREA_2_TURBO_PACKAGE_FILES) + marker KREA_2_TURBO.",
                officialSourceUrl = "https://huggingface.co/gguf-org/krea-2-gguf",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/gguf-org/krea-2-gguf/resolve/main/krea2_turbo-mxfp4_moe.gguf",
                isZipArchive = false,
                multiFilePackageEntries = KREA_2_TURBO_PACKAGE_FILES,
                licenseName = "Apache-2.0",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
                requiredWeightFiles = ditPackageWeightFiles(KREA_2_TURBO_PACKAGE_FILES),
                verifiedCompatibleDevices = listOf("Snapdragon 8 Elite (SM8750 / SM8750P)"),
                searchKeywords = listOf("krea", "krea_2_turbo", "krea2", "12b", "dit", "gguf", "local dream"),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                    defaultWidth = 1024,
                    defaultHeight = 1024,
                    minSteps = 1,
                    maxSteps = 20,
                    defaultSteps = 8,
                    minGuidanceScale = 1.0f,
                    maxGuidanceScale = 5.0f,
                    defaultGuidanceScale = 1.0f,
                    supportedSamplers = listOf("euler"),
                    defaultSampler = "euler",
                    supportsNegativePrompt = false,
                    maxReferenceImages = 1
                ),
                engineId = "engine_local_dream"
            ),

            // =========================================================================
            // 4. SD 1.5 Qualcomm NPU (QNN 2.28) — xororz/sd-qnn
            // =========================================================================
            AiModelSpec(
                id = ID_ABSOLUTE_REALITY_NPU,
                displayName = "Absolute Reality (NPU)",
                version = "v1.8.1 QNN 2.28 ($suffix)",
                developer = "xororz / Lykon",
                baseModelAuthor = "Lykon",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 QNN HTP (sd15npu)",
                localDreamBackendType = "sd15npu",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 1_100_000_000L,
                approximateSizeLabel = "1.1 GB",
                minRamMb = 6144,
                recommendedRamMb = 8192,
                minSnapdragonTier = 1,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "2.5–6s / 20 steps (Hexagon NPU)",
                qualityRating = 4,
                speedRating = 5,
                description = "Absolute Reality biên dịch QNN 2.28 tăng tốc bằng Qualcomm Hexagon NPU (V68+).",
                technicalNotes = "Nguồn: xororz/sd-qnn/resolve/main/AbsoluteReality_qnn2.28_$suffix.zip (--type sd15npu).",
                officialSourceUrl = "https://huggingface.co/xororz/sd-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-qnn/resolve/main/AbsoluteReality_qnn2.28_$suffix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sd15NpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 888 / 8 Gen 1 / 8 Gen 2 / 8 Gen 3 / 8 Elite (Hexagon V68+)"),
                searchKeywords = listOf("absolutereality", "sd15", "qnn", "npu", "snapdragon", "realistic"),
                parameterSpec = sd15NpuParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_CHILLOUTMIX_NPU,
                displayName = "ChilloutMix (NPU)",
                version = "v1.0 QNN 2.28 ($suffix)",
                developer = "xororz / TASUKU2023",
                baseModelAuthor = "TASUKU2023",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 QNN HTP (sd15npu)",
                localDreamBackendType = "sd15npu",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 1_100_000_000L,
                approximateSizeLabel = "1.1 GB",
                minRamMb = 6144,
                recommendedRamMb = 8192,
                minSnapdragonTier = 1,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "2.5–6s / 20 steps (Hexagon NPU)",
                qualityRating = 4,
                speedRating = 5,
                description = "ChilloutMix biên dịch QNN 2.28 tăng tốc trên Qualcomm Hexagon NPU (V68+).",
                technicalNotes = "Nguồn: xororz/sd-qnn/resolve/main/ChilloutMix_qnn2.28_$suffix.zip (--type sd15npu).",
                officialSourceUrl = "https://huggingface.co/xororz/sd-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-qnn/resolve/main/ChilloutMix_qnn2.28_$suffix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sd15NpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 888 / 8 Gen 1 / 8 Gen 2 / 8 Gen 3 / 8 Elite (Hexagon V68+)"),
                searchKeywords = listOf("chilloutmix", "sd15", "qnn", "npu", "snapdragon", "portrait"),
                parameterSpec = sd15NpuParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_ANYTHING_V5_NPU,
                displayName = "Anything V5.0 (NPU)",
                version = "v5.0 QNN 2.28 ($suffix)",
                developer = "xororz / Yuno779",
                baseModelAuthor = "Yuno779",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 QNN HTP (sd15npu)",
                localDreamBackendType = "sd15npu",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 1_100_000_000L,
                approximateSizeLabel = "1.1 GB",
                minRamMb = 6144,
                recommendedRamMb = 8192,
                minSnapdragonTier = 1,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "2.5–6s / 20 steps (Hexagon NPU)",
                qualityRating = 4,
                speedRating = 5,
                description = "Anything V5.0 biên dịch QNN 2.28 tăng tốc trên Qualcomm Hexagon NPU (V68+).",
                technicalNotes = "Nguồn: xororz/sd-qnn/resolve/main/AnythingV5_qnn2.28_$suffix.zip (--type sd15npu).",
                officialSourceUrl = "https://huggingface.co/xororz/sd-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-qnn/resolve/main/AnythingV5_qnn2.28_$suffix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sd15NpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 888 / 8 Gen 1 / 8 Gen 2 / 8 Gen 3 / 8 Elite (Hexagon V68+)"),
                searchKeywords = listOf("anythingv5", "anything", "anime", "sd15", "qnn", "npu", "snapdragon"),
                parameterSpec = sd15NpuParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_QTEAMIX_NPU,
                displayName = "QteaMix (NPU)",
                version = "v1.0 QNN 2.28 ($suffix)",
                developer = "xororz",
                baseModelAuthor = "QteaMix",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 QNN HTP (sd15npu)",
                localDreamBackendType = "sd15npu",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 1_100_000_000L,
                approximateSizeLabel = "1.1 GB",
                minRamMb = 6144,
                recommendedRamMb = 8192,
                minSnapdragonTier = 1,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "2.5–6s / 20 steps (Hexagon NPU)",
                qualityRating = 4,
                speedRating = 5,
                description = "QteaMix Chibi Anime biên dịch QNN 2.28 cho Qualcomm Hexagon NPU.",
                technicalNotes = "Nguồn: xororz/sd-qnn/resolve/main/QteaMix_qnn2.28_$suffix.zip (--type sd15npu).",
                officialSourceUrl = "https://huggingface.co/xororz/sd-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-qnn/resolve/main/QteaMix_qnn2.28_$suffix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sd15NpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 888 / 8 Gen 1 / 8 Gen 2 / 8 Gen 3 / 8 Elite (Hexagon V68+)"),
                searchKeywords = listOf("qteamix", "chibi", "anime", "sd15", "qnn", "npu"),
                parameterSpec = sd15NpuParameterSpec,
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_CUTEYUKIMIX_NPU,
                displayName = "CuteYukiMix (NPU)",
                version = "v1.0 QNN 2.28 ($suffix)",
                developer = "xororz",
                baseModelAuthor = "CuteYukiMix",
                modelFamily = "SD 1.5",
                architecture = "SD 1.5 QNN HTP (sd15npu)",
                localDreamBackendType = "sd15npu",
                runtimeFamily = ModelRuntimeFamily.QNN_NPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = "ZIP (.bin QNN + .mnn CLIP)",
                downloadSizeBytes = 1_100_000_000L,
                approximateSizeLabel = "1.1 GB",
                minRamMb = 6144,
                recommendedRamMb = 8192,
                minSnapdragonTier = 1,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "2.5–6s / 20 steps (Hexagon NPU)",
                qualityRating = 4,
                speedRating = 5,
                description = "CuteYukiMix Anime biên dịch QNN 2.28 cho Qualcomm Hexagon NPU.",
                technicalNotes = "Nguồn: xororz/sd-qnn/resolve/main/CuteYukiMix_qnn2.28_$suffix.zip (--type sd15npu).",
                officialSourceUrl = "https://huggingface.co/xororz/sd-qnn",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sd-qnn/resolve/main/CuteYukiMix_qnn2.28_$suffix.zip",
                isZipArchive = true,
                licenseName = "CreativeML Open RAIL-M",
                isLightweight = true,
                isPhotorealisticSpecialized = false,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "QnnHtp"),
                requiredWeightFiles = sd15NpuWeightFiles(),
                verifiedCompatibleDevices = listOf("Snapdragon 888 / 8 Gen 1 / 8 Gen 2 / 8 Gen 3 / 8 Elite (Hexagon V68+)"),
                searchKeywords = listOf("cuteyukimix", "anime", "sd15", "qnn", "npu"),
                parameterSpec = sd15NpuParameterSpec,
                engineId = "engine_local_dream"
            )
        ) + listOf(
            AiModelSpec(
                id = ID_FLUX2_KLEIN_9B,
                displayName = "FLUX.2 Klein 9B",
                version = "9B Q4_0 DiT (4 steps)",
                developer = "Black Forest Labs / xororz",
                baseModelAuthor = "black-forest-labs",
                modelFamily = "FLUX",
                architecture = "9B DiT + Qwen3-8B Q4_0 (klein)",
                localDreamBackendType = "klein",
                ditMarkerFileName = "KLEIN",
                runtimeFamily = ModelRuntimeFamily.DIT_NPU,
                architectureFamily = ModelArchitectureFamily.FLUX_DIT,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "Multi-File (dit.gguf + llm.gguf + vae.safetensors + tokenizer.json)",
                downloadSizeBytes = 10_800_000_000L,
                approximateSizeLabel = "10.8 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                requiresSm8750ForDit = true,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK,
                    ModelTaskCapability.MULTI_REFERENCE,
                ),
                expectedLatencyLabel = "Experimental on 16 GB devices",
                qualityRating = 5,
                speedRating = 3,
                description = "FLUX.2 Klein 9B sử dụng gói Q4_0 nhiều tệp theo catalog Local Dream.",
                technicalNotes = "Gói đồng bộ Model.KLEIN_9B_PACKAGE_FILES upstream; dùng backend --type klein và marker KLEIN. Yêu cầu kiểm tra bộ nhớ thực tế trên thiết bị 16 GB.",
                officialSourceUrl = "https://huggingface.co/leejet/FLUX.2-klein-9B-GGUF",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/leejet/FLUX.2-klein-9B-GGUF/resolve/main/flux-2-klein-9b-Q4_0.gguf",
                isZipArchive = false,
                multiFilePackageEntries = KLEIN_9B_PACKAGE_FILES,
                licenseName = "FLUX Non-Commercial License",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
                requiredWeightFiles = ditPackageWeightFiles(KLEIN_9B_PACKAGE_FILES),
                verifiedCompatibleDevices = listOf("Snapdragon SM8750+; thực nghiệm bộ nhớ trên SM8850 16 GB"),
                searchKeywords = listOf("flux", "flux2", "klein", "9b", "flux2_klein_9b", "gguf", "dit", "local dream"),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                    defaultWidth = 1024,
                    defaultHeight = 1024,
                    minSteps = 1,
                    // The distilled checkpoint defaults to 4, but allow 20-step
                    // adapter experiments so users can reproduce published LoRA baselines.
                    maxSteps = 20,
                    defaultSteps = 4,
                    minGuidanceScale = 1.0f,
                    maxGuidanceScale = 5.0f,
                    defaultGuidanceScale = 1.0f,
                    supportedSamplers = listOf("euler"),
                    defaultSampler = "euler",
                    supportsNegativePrompt = false,
                    maxReferenceImages = 3
                ),
                engineId = "engine_local_dream"
            ),
            AiModelSpec(
                id = ID_FLUX3_IMAGE_KLEIN,
                displayName = "FLUX.3 Image Klein",
                version = "FP8 DiT + Qwen3-VL-4B (16 steps)",
                developer = "Black Forest Labs / unsloth / xororz",
                baseModelAuthor = "Black Forest Labs",
                modelFamily = "FLUX",
                architecture = "FP8 DiT + Qwen3-VL-4B (FLUX.3-specific)",
                // Keep the FLUX.3 package discoverable/downloadable, but never
                // route its weights through the FLUX.2 Klein loader.
                localDreamBackendType = "flux3klein",
                ditMarkerFileName = "KLEIN",
                runtimeFamily = ModelRuntimeFamily.DIT_NPU,
                architectureFamily = ModelArchitectureFamily.FLUX_DIT,
                sizeTier = ModelSizeTier.OVER_3GB,
                fileFormat = "Multi-File (dit.safetensors + llm.gguf + vae.safetensors + tokenizer.json)",
                downloadSizeBytes = 9_000_000_000L,
                approximateSizeLabel = "9.0 GB",
                minRamMb = 12288,
                recommendedRamMb = 16384,
                minSnapdragonTier = 3,
                requiresSm8750ForDit = true,
                supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    // Clean reference generation followed by an explicit output mask.
                    ModelTaskCapability.INPAINT_MASK,
                    ModelTaskCapability.MULTI_REFERENCE,
                ),
                expectedLatencyLabel = "FLUX.3 native • 16 bước mặc định; phụ thuộc độ phân giải",
                qualityRating = 5,
                speedRating = 4,
                description = "FLUX.3 Image Klein FP8 với Qwen3-VL-4B, chạy bằng FLUX.3 native runner riêng; hỗ trợ T2I và ảnh tham chiếu.",
                technicalNotes = "Backend --type flux3klein dùng Flux3Runner riêng trong stable-diffusion.cpp; không đi qua Flux2Runner. CMake áp dụng converter FLUX.3 riêng cho Diffusers keys, dùng Euler với flow shift 16 theo lịch lấy mẫu BFL và clean-reference path tối đa 10 ảnh. LoRA PEFT/Kohya được chuẩn hóa vào đúng namespace FLUX.3 và áp dụng runtime qua stable-diffusion.cpp; xem native applied/skipped counters cho từng adapter.",
                officialSourceUrl = "https://huggingface.co/unsloth/flux-3-image-klein",
                downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/unsloth/flux-3-image-klein/resolve/main/variants/fp8r/model.safetensors",
                isZipArchive = false,
                multiFilePackageEntries = FLUX3_IMAGE_KLEIN_PACKAGE_FILES,
                licenseName = "FLUX Kommunity License v1.0",
                isLightweight = false,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = true,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
                requiredWeightFiles = ditPackageWeightFiles(FLUX3_IMAGE_KLEIN_PACKAGE_FILES),
                verifiedCompatibleDevices = listOf("Snapdragon SM8750+; cần xác minh thực tế trên SM8850"),
                searchKeywords = listOf("flux3", "flux.3", "flux3_image_klein", "klein", "qwen3-vl", "dit", "image editing"),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                    defaultWidth = 1024,
                    defaultHeight = 1024,
                    minSteps = 1,
                    maxSteps = 30,
                    defaultSteps = 16,
                    minGuidanceScale = 1.0f,
                    maxGuidanceScale = 5.0f,
                    defaultGuidanceScale = 1.0f,
                    supportedSamplers = listOf("euler"),
                    defaultSampler = "euler",
                    supportsNegativePrompt = false,
                    maxReferenceImages = 10
                ),
                engineId = "engine_local_dream"
            )
        )
        val qwenBase = builtInModels.first { it.id == ID_QWEN_IMAGE_2_1 }
        val qwenCommon = qwenBase.copy(
            modelFamily = "DiT",
            architecture = "Qwen Image 2.1 single-stream DiT GGUF + Qwen3-VL-8B",
            localDreamBackendType = "qwen21",
            ditMarkerFileName = "QWEN_IMAGE_2_1",
            runtimeFamily = ModelRuntimeFamily.DIT_NPU,
            architectureFamily = ModelArchitectureFamily.FLUX_DIT,
            sizeTier = ModelSizeTier.OVER_3GB,
            fileFormat = "Multi-File (dit.gguf + llm.gguf + llm_vision.gguf + VAE + tokenizer)",
            downloadSizeBytes = 12_500_000_000L,
            approximateSizeLabel = "~12.5 GB (Q4_K_M transformer + shared Qwen components)",
            minRamMb = 16384,
            recommendedRamMb = 16384,
            minSnapdragonTier = 3,
            requiresSm8750ForDit = true,
            // These checkpoints require the embedded ABI v8 sampler + scheduler
            // path and the matching local adapter directory. External Local Dream
            // HTTP servers are not advertised until that protocol is verified.
            supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU),
            expectedLatencyLabel = "Experimental · depends on device and selected quantization",
            qualityRating = 5,
            speedRating = 4,
            isZipArchive = false,
            multiFilePackageEntries = emptyList(),
            licenseName = "Qwen Research License",
            isLightweight = false,
            isPhotorealisticSpecialized = true,
            requiresVerifiedQnnContextBinary = true,
            requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine")
        )
        val omniUncensored = qwenCommon.copy(
            id = ID_QWEN_IMAGE_2_1_OMNI,
            displayName = "Qwen Image 2.1 Uncensored Omni",
            version = "Omni v0.2 rank-128 merged · Q4_K_M GGUF",
            developer = "ChatR Labs / Qwen",
            baseModelAuthor = "ChatR Labs",
            description = "Qwen Image 2.1 with ChatR Labs Omni v0.2 rank-128 adapter already merged into the transformer at strength 1.0, then quantized to Q4_K_M. Uses the base Qwen3-VL text encoder and Qwen Image 2.1 VAE. Default recipe: 35 steps, CFG 5.0. Optional 8/4-step Turbo LoRAs are separate runtime adapters; the native Android path remains experimental until on-device A/B inference is confirmed.",
            technicalNotes = "Transformer-only quantized release. Local Dream layout: dit.gguf + llm.gguf + llm_vision.gguf + tokenizer.json + vae.safetensors + QWEN_IMAGE_2_1 marker. Turbo LoRA v0.2 8/4 use ER-SDE sampler + Simple noise scheduler, CFG 1.0 and fixed 8/4 steps. The v0.2 4-step adapter is published alongside the quantized checkpoint; MyAI native Android execution remains experimental until applied-tensor and output A/B tests pass.",
            officialSourceUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized",
            downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized/resolve/main/omni_v0.2/qwen-image-2.1-omni-v0.2-Q4_K_M.gguf",
            multiFilePackageEntries = QWEN_IMAGE_2_1_OMNI_UNCENSORED_PACKAGE_FILES,
            requiredWeightFiles = ditPackageWeightFiles(QWEN_IMAGE_2_1_OMNI_UNCENSORED_PACKAGE_FILES).map { file ->
                if (file.fileName == "dit.gguf") file.copy(
                    expectedSha256 = "aa9d9039e239e5a0d81e5660e1bc4374cc01f65a7fdcec96388b170d48e96a03"
                ) else file
            },
            verifiedCompatibleDevices = listOf("Snapdragon 8 Elite (SM8750/SM8750P) and newer supported DiT devices; runtime inference still experimental"),
            searchKeywords = listOf("qwen", "qwen-image-2.1", "omni", "uncensored", "nsfw", "q4_k_m", "gguf", "dit", "image editing"),
            parameterSpec = ModelParameterSpec(
                supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                defaultWidth = 1024,
                defaultHeight = 1024,
                minSteps = 4,
                maxSteps = 50,
                defaultSteps = 35,
                minGuidanceScale = 1.0f,
                maxGuidanceScale = 5.0f,
                defaultGuidanceScale = 5.0f,
                supportedSamplers = listOf("er_sde", "euler"),
                defaultSampler = "er_sde",
                supportsNegativePrompt = true,
                maxReferenceImages = 3
            )
        )
        val uncensoredGguf = qwenCommon.copy(
            id = ID_QWEN_IMAGE_2_1_UNCENSORED_GGUF,
            displayName = "Qwen Image 2.1 Uncensored GGUF",
            version = "Qwen Image 2.1 base weights · Q4_K_M GGUF",
            developer = "RaymondJ / Qwen",
            baseModelAuthor = "Qwen",
            description = "Q4_K_M GGUF quantization of the original Qwen/Qwen-Image-2.1 transformer. The publisher labels it uncensored because this release has no built-in safety checker; it is not a separate NSFW fine-tune. The MyAI generation path uses the same Qwen3-VL encoder and matching Qwen 2.1 VAE as the base model.",
            technicalNotes = "Transformer-only GGUF. Local Dream layout: dit.gguf + llm.gguf + llm_vision.gguf + tokenizer.json + vae.safetensors + QWEN_IMAGE_2_1 marker. Omni v0.2 plus one Turbo v0.2 adapter are an opt-in experimental composition on this original-base checkpoint; never enable the Turbo adapter without its Omni companion.",
            officialSourceUrl = "https://huggingface.co/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF",
            downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF/resolve/main/qwen-image-2.1-UC-Q4_K_M.gguf",
            multiFilePackageEntries = QWEN_IMAGE_2_1_UNCENSORED_GGUF_PACKAGE_FILES,
            requiredWeightFiles = ditPackageWeightFiles(QWEN_IMAGE_2_1_UNCENSORED_GGUF_PACKAGE_FILES).map { file ->
                if (file.fileName == "dit.gguf") file.copy(
                    expectedSha256 = "e79c8a009f2ecbdb6c70fd663d9aea9ee304a0d91f347e4169a756b8ad141b41"
                ) else file
            },
            verifiedCompatibleDevices = listOf("Snapdragon 8 Elite (SM8750/SM8750P) and newer supported DiT devices; runtime inference still experimental"),
            searchKeywords = listOf("qwen", "qwen-image-2.1", "uncensored", "gguf", "q4_k_m", "nsfw", "dit", "image editing"),
            parameterSpec = ModelParameterSpec(
                supportedResolutions = listOf(1024 to 1024, 1536 to 1536, 2048 to 2048, 768 to 1024, 1024 to 768),
                defaultWidth = 1024,
                defaultHeight = 1024,
                minSteps = 1,
                maxSteps = 50,
                defaultSteps = 20,
                minGuidanceScale = 1.0f,
                maxGuidanceScale = 20.0f,
                defaultGuidanceScale = 6.0f,
                supportedSamplers = listOf("euler"),
                defaultSampler = "euler",
                supportsNegativePrompt = true,
                maxReferenceImages = 3
            )
        )
        // A full SD 1.5 checkpoint exposes the UNet and CLIP weights to sd.cpp.
        // Keep the precompiled MNN & QNN packages and their session IDs separate.
        val remote = "Lykon/AbsoluteReality/resolve/main/AbsoluteReality_1.8.1_pruned.safetensors"
        val bytes = 2_132_625_432L
        val absoluteLora = builtInModels.first { it.id == ID_ABSOLUTE_REALITY_CPU }.copy(
            id = ID_ABSOLUTE_LORA, displayName = ABSOLUTE_LORA_NAME,
            version = "1.8.1", developer = "Lykon", architecture = "SD 1.5 · Hexagon NPU (thử nghiệm)",
            localDreamBackendType = CustomCheckpoints.HTP_CHECKPOINT, runtimeFamily = ModelRuntimeFamily.CUSTOM,
            supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU),
            capabilities = setOf(ModelTaskCapability.TEXT_TO_IMAGE, ModelTaskCapability.IMAGE_TO_IMAGE),
            sizeTier = ModelSizeTier.ALL, fileFormat = "SafeTensors", isZipArchive = false,
            downloadSizeBytes = bytes, approximateSizeLabel = "2.13 GB", isLightweight = false,
            minRamMb = 6144, recommendedRamMb = 8192, speedRating = 0,
            expectedLatencyLabel = "NPU · chưa đo",
            description = "Absolute Reality hỗ trợ LoRA SD 1.5. Tải riêng với bản MNN và QNN biên dịch sẵn.",
            technicalNotes = "Ưu tiên Hexagon NPU (SM8750, SM8850), CPU hỗ trợ phép tính thiếu trên NPU. Quản lý LoRA và strength riêng cho bản này.",
            officialSourceUrl = "https://huggingface.co/Lykon/AbsoluteReality",
            downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/$remote",
            multiFilePackageEntries = listOf("$remote|checkpoint.safetensors"),
            requiredWeightFiles = listOf(RequiredWeightFileSpec("checkpoint.safetensors", "Absolute Reality 1.8.1", bytes,
                expectedSha256 = "463d6a9fe8a4b56a4d69ef3692074c0617428dfd8e8f12f9efe3b1e9a71717ce")),
            requiredNativeJniLibs = listOf("stable_diffusion_core", "dit_engine"),
            verifiedCompatibleDevices = emptyList(), searchKeywords = listOf("absolute reality", "lora", "sd15", "ggml"),
            parameterSpec = sd15ParameterSpec.copy(supportedSamplers = listOf("euler"), defaultSampler = "euler")
        )
        val xlRemote = "cyberdelia/CyberRealisticXL/resolve/main/CyberRealisticXLPlay_V10.0_FP16.safetensors"
        val xlBytes = 6_938_041_288L
        val cyberLora = absoluteLora.copy(
            id = ID_CYBER_XL_LORA, displayName = CYBER_XL_LORA_NAME, version = "10.0 FP16",
            developer = "Cyberdelia", baseModelAuthor = "Cyberdelia", modelFamily = "SDXL",
            architecture = "SDXL · Hexagon NPU (thử nghiệm)", architectureFamily = ModelArchitectureFamily.SDXL,
            sizeTier = ModelSizeTier.OVER_3GB, downloadSizeBytes = xlBytes, approximateSizeLabel = "6.94 GB",
            minRamMb = 12288, recommendedRamMb = 16384,
            description = "CyberRealistic XL Play v10 FP16. LoRA SDXL dùng Hexagon thử nghiệm trên SM8750 và SM8850. CPU hỗ trợ các phép tính NPU không xử lý được.",
            technicalNotes = "Tải riêng với bản QNN và DMD2. CLIP-L và CLIP-G mã hóa từng đoạn 75 token. UNet, CLIP và VAE ưu tiên NPU.",
            officialSourceUrl = "https://huggingface.co/cyberdelia/CyberRealisticXL",
            downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/$xlRemote",
            multiFilePackageEntries = listOf("$xlRemote|checkpoint.safetensors"),
            requiredWeightFiles = listOf(RequiredWeightFileSpec("checkpoint.safetensors", "CyberRealistic XL Play v10", xlBytes,
                expectedSha256 = "fd5e870b5bbce4bddeb64f4bb8e49c57f84ab793c0262a503f0123be435e667d")),
            licenseName = "Theo điều khoản Cyberdelia / CyberRealistic XL",
            searchKeywords = listOf("cyberrealistic", "cyber realistic xl", "lora", "sdxl", "ggml"),
            parameterSpec = sdxlStandardParameterSpec.copy(supportedSamplers = listOf("euler"), defaultSampler = "euler")
        )
        val v17Revision = "ead90f4635e21e7412b8200a5efd220b0193beeb"
        val v17 = builtInModels.first { it.id == ID_ILLUSTRIOUS_V16 }.copy(
            id = ID_ILLUSTRIOUS_V17, displayName = "Illustrious v17",
            version = "v17 QNN 2.28 (8gen3)", revision = v17Revision,
            developer = "xororz", baseModelAuthor = "Chưa xác minh",
            downloadSizeBytes = 3_723_557_978L, approximateSizeLabel = "3.72 GB",
            downloadPackageUrl = "$DEFAULT_HUGGINGFACE_BASE_URL/xororz/sdxl-qnn/resolve/$v17Revision/illustrious_v17_qnn2.28_8gen3.zip",
            officialSourceUrl = "https://huggingface.co/xororz/sdxl-qnn/blob/$v17Revision/illustrious_v17_qnn2.28_8gen3.zip",
            supportedBackends = listOf(ComputeBackend.QNN_HTP_NPU),
            parameterSpec = sdxlStandardParameterSpec.copy(
                supportedResolutions = sdxlStandardParameterSpec.supportedResolutions +
                    listOf(576 to 1024, 1024 to 576)
            ),
            description = "Anime SDXL v17 · Tối đa 300 token mỗi mô tả · Img2Img và Inpaint với một ảnh gốc.",
            technicalNotes = "UNet và VAE dùng QNN, CLIP dùng MNN. Chưa xác minh nguồn WAI NSFW.",
            licenseName = "Xem điều khoản tại nguồn", expectedLatencyLabel = "Chưa đo",
            verifiedCompatibleDevices = emptyList(), qualityRating = 0, speedRating = 0,
            requiredWeightFiles = sdxlNpuWeightFiles() +
                RequiredWeightFileSpec("clip_2.mnn.weight", "OpenCLIP-G MNN weights", 4096L),
            searchKeywords = listOf("illustrious", "illustrious_v17", "v17", "anime", "sdxl", "qnn", "npu")
        )
        val waiQnn = v17.copy(
            id = ID_WAI15_QNN, displayName = "WAI Illustrious v15 · QNN SM8850",
            developer = "WAI", baseModelAuthor = "WAI", version = "v15 · QAIRT 2.50 · HTP v81",
            revision = WAI15_ARCHIVE_SHA, downloadSizeBytes = 3_939_480_704L, approximateSizeLabel = "3.94 GB",
            downloadPackageUrl = "",
            officialSourceUrl = "https://huggingface.co/LarryAIDraw/waiNSFWIllustrious_v150/tree/d16e26df7bcb98b8ac3cd1bb957f366722a690c8",
            description = "Snapdragon 8 Elite Gen 5 · Nhập trực tiếp WAI15-QNN-SM8850.zip, không giải nén.",
            technicalNotes = "UNet và VAE FP16-fix chạy qua QNN. CLIP dùng MNN. Bản này chưa hỗ trợ LoRA động. Cần khoảng 8 GB trống ngoài tệp ZIP.",
            requiredWeightFiles = v17.requiredWeightFiles +
                RequiredWeightFileSpec("qnn_context.txt", "SDXL 231 masked", 13L, expectedMagicHeader = "231_masked_v1"),
            searchKeywords = listOf("wai", "wai15", "nsfw", "illustrious", "v15", "qnn", "sm8850", "sdxl", "npu")
        )
        val originals = builtInModels + listOf(waiQnn, v17, omniUncensored, uncensoredGguf, absoluteLora, cyberLora)
        return originals + CustomCheckpoints.catalog(originals)
    }

    // Chipset and packaged defaults are fixed for the process. Imports stay live.
    private val builtIns by lazy { buildBuiltInCatalog() }
    private val builtInsById by lazy { builtIns.associateBy { it.id } }
    private val dynamicCustomModels = mutableListOf<AiModelSpec>()

    /** Adds a runtime-verified custom model while preserving built-in catalog entries. */
    fun registerDynamicModel(spec: AiModelSpec): Result<Unit> = runCatching {
        require(spec.id.isNotBlank() && (spec.id.startsWith("hf_") || spec.id.startsWith("custom_"))) {
            "ID model nhập không hợp lệ; chỉ chấp nhận model Hugging Face hoặc Custom Model đã xác minh."
        }
        require(spec.id !in builtInsById) {
            "ID model trùng với model tích hợp sẵn."
        }
        require(spec.requiredWeightFiles.isNotEmpty() && spec.multiFilePackageEntries.isNotEmpty()) {
            "Model Hugging Face chưa có đủ cấu hình file runtime."
        }
        synchronized(dynamicCustomModels) {
            dynamicCustomModels.removeAll { it.id == spec.id }
            dynamicCustomModels.add(spec)
            Unit
        }
    }

    fun unregisterDynamicModel(modelId: String) {
        synchronized(dynamicCustomModels) {
            dynamicCustomModels.removeAll { it.id == modelId }
        }
    }

    val allModels: List<AiModelSpec>
        get() = synchronized(dynamicCustomModels) { builtIns + dynamicCustomModels }

    fun findById(modelId: String): AiModelSpec? =
        builtInsById[modelId] ?: synchronized(dynamicCustomModels) {
            dynamicCustomModels.firstOrNull { it.id == modelId }
        }

    /**
     * Multi-field case-insensitive search across model name, ID, author, family,
     * architecture, backend, format, description, and keywords.
     */
    fun matchesSearchQuery(spec: AiModelSpec, rawQuery: String): Boolean {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) return true
        val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val searchableBlob = buildString {
            append(spec.id.lowercase()).append(' ')
            append(spec.displayName.lowercase()).append(' ')
            append(spec.version.lowercase()).append(' ')
            append(spec.developer.lowercase()).append(' ')
            append(spec.baseModelAuthor.lowercase()).append(' ')
            append(spec.modelFamily.lowercase()).append(' ')
            append(spec.architecture.lowercase()).append(' ')
            append(spec.localDreamBackendType.lowercase()).append(' ')
            append(spec.runtimeFamily.label.lowercase()).append(' ')
            append(spec.architectureFamily.label.lowercase()).append(' ')
            append(spec.fileFormat.lowercase()).append(' ')
            append(spec.description.lowercase()).append(' ')
            append(spec.technicalNotes.lowercase()).append(' ')
            spec.supportedBackends.forEach { b ->
                append(b.displayName.lowercase()).append(' ')
                append(b.shortTag.lowercase()).append(' ')
                append(b.shortLabel.lowercase()).append(' ')
            }
            spec.searchKeywords.forEach { kw ->
                append(kw.lowercase()).append(' ')
            }
        }
        return tokens.all { token -> searchableBlob.contains(token) }
    }

    fun searchModels(query: String): List<AiModelSpec> {
        return allModels.filter { matchesSearchQuery(it, query) }
    }

    /**
     * Allows updating/extending the catalog from a remote or local JSON manifest
     * without recompiling the app.
     */
    fun updateDynamicModelsFromManifest(jsonText: String): Result<Int> {
        return try {
            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("models") ?: JSONArray()
            val parsed = mutableListOf<AiModelSpec>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.getString("id").trim()
                if (id.isEmpty() || id in builtInsById) continue
                val name = obj.optString("displayName", id)
                val version = obj.optString("version", "1.0")
                val dev = obj.optString("developer", "Custom Local Dream")
                val family = obj.optString("modelFamily", "SD 1.5")
                val backendType = obj.optString("localDreamBackendType", "sd15cpu")
                val sizeBytes = obj.optLong("downloadSizeBytes", 1_200_000_000L)
                val minRam = obj.optInt("minRamMb", 4096)
                val downloadUrl = obj.optString("downloadPackageUrl", "https://huggingface.co/xororz/sd-mnn")
                val weightFileName = obj.optString("primaryWeightFileName", "unet.mnn")
                val minValidBytes = obj.optLong("minValidSizeBytes", 16384L)
                val keywordsArr = obj.optJSONArray("keywords")
                val extraKeywords = mutableListOf<String>()
                if (keywordsArr != null) {
                    for (k in 0 until keywordsArr.length()) {
                        extraKeywords.add(keywordsArr.optString(k))
                    }
                }
                parsed.add(
                    AiModelSpec(
                        id = id,
                        displayName = name,
                        version = version,
                        developer = dev,
                        baseModelAuthor = obj.optString("baseModelAuthor", dev),
                        modelFamily = family,
                        architecture = obj.optString("architecture", "Custom Local Dream ($backendType)"),
                        localDreamBackendType = backendType,
                        runtimeFamily = if (backendType == "sd15cpu") ModelRuntimeFamily.MNN_CPU_GPU else ModelRuntimeFamily.QNN_NPU,
                        architectureFamily = if (family.contains("FLUX", true)) ModelArchitectureFamily.FLUX_DIT else if (family.contains("SDXL", true)) ModelArchitectureFamily.SDXL else ModelArchitectureFamily.SD15,
                        sizeTier = if (sizeBytes <= 1_500_000_000L) ModelSizeTier.UNDER_1_5GB else ModelSizeTier.OVER_3GB,
                        fileFormat = obj.optString("fileFormat", "ZIP (.mnn / .bin)"),
                        downloadSizeBytes = sizeBytes,
                        approximateSizeLabel = "${sizeBytes / (1024 * 1024)} MB",
                        minRamMb = minRam,
                        recommendedRamMb = minRam + 2048,
                        minSnapdragonTier = if (backendType == "sd15cpu") 0 else 1,
                        supportedBackends = listOf(ComputeBackend.MNN_ARM_CPU, ComputeBackend.LOCAL_DREAM_HTTP),
                        capabilities = setOf(ModelTaskCapability.TEXT_TO_IMAGE, ModelTaskCapability.IMAGE_TO_IMAGE),
                        expectedLatencyLabel = "Tùy thiết bị",
                        qualityRating = 4,
                        speedRating = 4,
                        description = obj.optString("description", "Model mở rộng từ Manifest JSON."),
                        technicalNotes = "Nạp động qua Manifest JSON.",
                        officialSourceUrl = downloadUrl,
                        downloadPackageUrl = downloadUrl,
                        isZipArchive = downloadUrl.endsWith(".zip", ignoreCase = true),
                        licenseName = obj.optString("licenseName", "Custom License"),
                        isLightweight = sizeBytes < 1_500_000_000L,
                        isPhotorealisticSpecialized = true,
                        requiresVerifiedQnnContextBinary = backendType != "sd15cpu",
                        requiredNativeJniLibs = listOf("stable_diffusion_core"),
                        requiredWeightFiles = listOf(
                            RequiredWeightFileSpec(
                                fileName = weightFileName,
                                description = "Primary Weight File",
                                minValidSizeBytes = minValidBytes
                            )
                        ),
                        searchKeywords = extraKeywords + listOf(id, name.lowercase(), family.lowercase()),
                        parameterSpec = sd15ParameterSpec,
                        engineId = "engine_local_dream"
                    )
                )
            }
            synchronized(dynamicCustomModels) {
                // Keep previously imported Hugging Face specs when a catalog JSON is refreshed.
                val imported = dynamicCustomModels.filter {
                    it.id.startsWith("hf_") || it.id.startsWith("custom_")
                }
                dynamicCustomModels.clear()
                dynamicCustomModels.addAll(imported)
                parsed.filterNot { candidate -> imported.any { it.id == candidate.id } }
                    .let(dynamicCustomModels::addAll)
            }
            Result.success(parsed.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun exportCatalogManifestJson(): String {
        val arr = JSONArray()
        allModels.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("displayName", m.displayName)
                    put("version", m.version)
                    put("developer", m.developer)
                    put("modelFamily", m.modelFamily)
                    put("localDreamBackendType", m.localDreamBackendType)
                    put("downloadSizeBytes", m.downloadSizeBytes)
                    put("minRamMb", m.minRamMb)
                    put("downloadPackageUrl", m.downloadPackageUrl)
                }
            )
        }
        return JSONObject().put("models", arr).toString(2)
    }

    fun resolveDownloadUrlForSoc(spec: AiModelSpec, socModel: String): String {
        if (spec.localDreamBackendType != "sd15npu") return spec.downloadPackageUrl
        val suffix = getChipsetSuffix(socModel) ?: "min"
        return spec.downloadPackageUrl.replace(Regex("_(8gen1|8gen2|min)\\.zip$"), "_${suffix}.zip")
    }
}
