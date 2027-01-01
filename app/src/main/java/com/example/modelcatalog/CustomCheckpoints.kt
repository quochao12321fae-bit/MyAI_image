package com.example.modelcatalog

import java.util.Locale

/** Curated downloads are separate from editable user imports. Only architecture
 * and adapter identity are inherited. Each install owns its settings and reports. */
internal object CustomCheckpoints {
    private data class Weight(val repo: String, val path: String, val revision: String, val size: Long, val sha: String) {
        val remote get() = if (repo == "civitai.com") "https://civitai.com/api/download/models/$revision?fileId=$path"
            else "$repo/resolve/$revision/$path"
        fun url(host: String) = if (repo == "civitai.com") remote else "$host/$remote"
    }
    private data class Variant(val id: String, val title: String, val family: String, val weight: Weight)

    const val WAI15 = "cp_wai15"

    const val HTP_CHECKPOINT = "customhtp"

    fun requiresHtp(id: String) = id == WAI15 || id == ModelCatalogRegistry.ID_CYBER_XL_LORA ||
        id == ModelCatalogRegistry.ID_ABSOLUTE_LORA

    private val variants = listOf(
        Variant("cp_noct_v4", "Noct Q v4 Base · INT8", ModelCatalogRegistry.ID_QWEN_IMAGE_2_1,
            Weight("Noctaluna/Noct-Q-Uncensored-Qwen-Image-2.1", "NoctQ_V4_int8_convrot.safetensors",
                "a81b9af51120a78e285e57906f2250a2a02080e9", 7256784368L, "4d92d5538253ab36e6a73b056cce5f697950f4303cb9e6686a3198d0ea13f9e8")),
        Variant("cp_noct_v3", "Noct Q v3 Base · INT8", ModelCatalogRegistry.ID_QWEN_IMAGE_2_1,
            Weight("Noctaluna/Noct-Q-Uncensored-Qwen-Image-2.1", "NoctQ_V3_base_int8_convrot.safetensors",
                "a81b9af51120a78e285e57906f2250a2a02080e9", 7256784376L, "59560ce301802dad1a48c3c02bc060c46b772bdad116cfa1796764644cf2e88f")),
        Variant("cp_aisha_base", "Aisha NSFW v5.2 Refined Edit Base · INT8", ModelCatalogRegistry.ID_QWEN_IMAGE_2_1,
            Weight("Aisha-AI-Official/Aisha-NSFW-v5.2-Refined-Edit-Qwen-Image-2.1", "diffusion_models/qwen_image_2.1_int8_convrot.safetensors",
                "6b161ec5b97c60eb9211b1790f5da1310f978a16", 7256783032L, "a0c943f356926e3c4f5afefbf485af6efb844ffdf00cf181a1621c1bfb5ccb30")),
        Variant("cp_aisha_turbo", "Aisha NSFW v5.2 Turbo · INT8", ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO,
            Weight("Aisha-AI-Official/Aisha-NSFW-v5.2-Refined-Edit-Qwen-Image-2.1", "diffusion_models/qwen_image_2.1_turbo_int8_convrot.safetensors",
                "6b161ec5b97c60eb9211b1790f5da1310f978a16", 7256783032L, "c40aeda12d340de81b5916f0dd8e77f17d7c6576d0ae429a06876b65b639ad6c")),
        Variant("cp_aisha_v52_base", "Aisha NSFW v5.2 Base · INT8", ModelCatalogRegistry.ID_QWEN_IMAGE_2_1,
            Weight("Aisha-AI-Official/Aisha-NSFW-v5.2-Qwen-Image-2.1-Base", "diffusion_models/qwen_image_2.1_int8_convrot.safetensors",
                "90031590ea6c4be1f6fbe0e777938a3272d93520", 7256787797L, "2b8614cba1b6bdf15f62e550f465ed8b267bdfb1984c3fa14b23297a5d91c8e9")),
        Variant("cp_aisha_turbo_int4", "Aisha NSFW v5.2 Turbo · INT4", ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO,
            Weight("Aisha-AI-Official/Aisha-NSFW-v5.2-Qwen-Image-2.1", "diffusion_models/qwen_image_2.1_turbo_int4_convrot.safetensors",
                "cfc3cf94fd72e4a7d7fec40f973b20bfe069f0c1", 3767117808L, "9fdf294763d303a020a96df3251639c68c1062109a2b44ece43d9d8f4f7bacfe")),
        Variant("cp_pm_klein_base", "PornMaster Klein 9B v4 Base Q4_K", "flux2_klein_9b",
            Weight("VenerableRolliPolli/PornMaster-flux2-klein-9b", "unet/base/PornMaster_Flux2Klein_v4_Base_Q4_K.gguf",
                "efdff6087ea9949b4c11b060fb51334d0fc35e56", 5254453824L, "bd8e671b0690c8b7d3022a5d6faaa9cc18f8a87bf4fa571cb6367e9d51f0d59e")),
        Variant("cp_aisha_klein_v96", "Aisha NSFW Klein 9B Beta v9.6 Preview Q5_K_M", "flux2_klein_9b",
            Weight("xPhoenix777/Flux-Klein-9b-GGUF-Conversions-NSFW", "aishaNSFWFlux2Klein_betaV96Preview-Q5_K_M.gguf",
                "98272f70ff4b5f5016f2095513ac76393654235e", 6483400992L, "156ae707d997d280ee6a8acc3c4ee41523c3806592eff43c73d9638c332ecf4d")),
        Variant("cp_moody_v3", "Moody Desire Mix v3 Klein 9B Q5_K_M", "flux2_klein_9b",
            Weight("xPhoenix777/Flux-Klein-9b-GGUF-Conversions-NSFW", "moodyDesireMix_v30-Q5_K_M.gguf",
                "98272f70ff4b5f5016f2095513ac76393654235e", 6483380608L, "f7378b51357b7686208f351f69ebc17537be832e7f994a3b909a3611f82e8bf3")),
        Variant("cp_urpm", "URPM v2.3 Final", ModelCatalogRegistry.ID_ABSOLUTE_LORA,
            Weight("TheImposterImposters/URPM-v2.3Final", "uberRealisticPornMerge_v23Final.safetensors",
                "7d9f8d3fc3fa1118104c1c00622aa978efcb75b3", 2132626066L, "5ae1ef68b43bf446a31f410cb33ef48ae4b6e4ffc67419e672180fd277f4614d")),
        Variant(WAI15, "WAI NSFW Illustrious v15", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("LarryAIDraw/waiNSFWIllustrious_v150", "waiNSFWIllustrious_v150.safetensors",
                "d16e26df7bcb98b8ac3cd1bb957f366722a690c8", 6938040682L, "befc694a296f75e996488ebf9f9db8a1493bd059b6e704b975829e87d5aeb4fa")),
        Variant("cp_wai14", "WAI NSFW Illustrious v14", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("TheReprinter/WAI-NSFW-illustrious-SDXL", "waiNSFWIllustrious_v14.safetensors",
                "bb8c04759ee8df93a57732328006f18d62ab28ff", 6938040682L, "bdb59bac77d94ae7a55ff893170f9554c3f349e48a1b73c0c17c0b7c6f4d41a2")),
        Variant("cp_hassaku31", "Hassaku XL v3.1 · Illustrious", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("civitai.com", "2154626",
                "2262382", 6938042720L, "15cc2eda5dc844bc36a397570655f54a16e2213b0ad4043b72f9f8937446b3b8")),
        Variant("cp_mala7", "Mala Anime Mix NSFW v7 · Pony XL", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("civitai.com", "849231",
                "922768", 6938041618L, "f26897825bd1ad57ee55b084c1525d8689f077402dee81e34d457eb0b870559c")),
        Variant("cp_anime_xl", "NSFW Anime XL v1", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("civitai.com", "430530",
                "513122", 7105374680L, "76a3d4f40a48cc78bf2706a71f68107101bb7f8d7140a1ff56eb62f68cd8e7a2")),
        Variant("cp_lustify", "LUSTIFY v2.0", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("shootstuff/LUSTIFY-v2.0", "lustifySDXLNSFWSFW_v20.safetensors",
                "d5c684aed488d3785cfce055335a11fb03e868f8", 6938043264L, "34caf7f4fccf4456545d9628248a6f833b7c4f5ac4778edf3f4b912fb25da329")),
        Variant("cp_pornworks", "PornWorks v0.4", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("Manjushri/pornworks-real-porn-photo-realistic-nsfw-sdxl-and-pony-chekpoint", "pornworksRealPornPhoto_v04.safetensors",
                "00da7fabf118af890a79ae1fbc713857def1ec92", 6938042528L, "fb1d2047596d4d350092a37294426ab46ea834c7f38e3308f4a0c92703a71e64")),
        Variant("cp_pony_realism", "Pony Realism v2.3 Ultra", ModelCatalogRegistry.ID_CYBER_XL_LORA,
            Weight("Ine007/ponyRealism_V23ULTRA", "ponyRealism_V23ULTRA.safetensors",
                "076aacb8113d45a6f5a29bea28fe45c00a231242", 6938040706L, "06b76e07b79f3955fe7c0beb15b5b6043c895c39cbdb9f66a9c9bed402f5a302")),
        Variant("cp_pm_z", "PornMaster Z-Image Turbo v3.5 FP8", "z_image_turbo",
            Weight("Dustoevsky/pornmasterZImage_turboV35Fp8.safetensors", "pornmasterZImage_turboV35Fp8.safetensors",
                "fa7c9490c663731ef4e78b3cf70d78a061866184", 6154977632L, "2b107a430b3121e1a5cc561c94eaea6bc37ab2afc550ef33d218c1cceca18d95")),
        Variant("cp_pm_klein", "PornMaster Klein 9B v4 Turbo Q4_K", "flux2_klein_9b",
            Weight("VenerableRolliPolli/PornMaster-flux2-klein-9b", "unet/turbo/PornMaster_Flux2Klein_v4_Turbo_Q4_K.gguf",
                "efdff6087ea9949b4c11b060fb51334d0fc35e56", 5254453824L, "8d08b0d33ad1687ec7fa0d9d33adf5c5cfea65658a499a22e4ca78b0b7338979")),
        Variant("cp_pm_krea", "PornMaster Krea 2 Turbo v4 Q4_K_M", "krea_2_turbo",
            Weight("HuginnAI/PornMaster-Krea2-V4-by-iamddtla", "Pornmaster_krea2_Turbo-Q4_K_M.gguf",
                "9327d7972bbc9c96465fab454836e9b7de1527e1", 8670860320L, "5732da8c147535c3f9c2cac0b3f606943deec5449009bd4a3012749ad9494edb")),
        Variant("cp_z_v2", "Z-Image Turbo NSFW v2 Q8_0", "z_image_turbo",
            Weight("lesliemore/z-image-turbo-nsfw-v2-GGUF", "z_image_nsfw_v2-Q8_0.gguf",
                "7567e753c45bdd16ea9c1c052af97c27a8a4a071", 7224707264L, "e5924b423618390e72ba478997307fa1a7e8d85aaa755c6e2dd57bbeb6430034")),
    )
    private val dependencies = listOf(
        Weight("bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF", "Qwen_Qwen3-VL-8B-Instruct-Q4_0.gguf",
                "6398fcccbd940691854d2cffd85b435ed8eee4ca", 4787333600L, "d8c6a8e4c7c00a2502f0491e3b780ac5c1466fad23a1ad4b0beec019071edbc9"),
        Weight("bartowski/Qwen_Qwen3-VL-8B-Instruct-GGUF", "mmproj-Qwen_Qwen3-VL-8B-Instruct-f16.gguf",
                "6398fcccbd940691854d2cffd85b435ed8eee4ca", 1159029920L, "8c3872ce326ac133cf3c383c83e84c76f03bd5c35d1789a746fa7b4b13f69229"),
        Weight("Qwen/Qwen3-VL-8B-Instruct", "tokenizer.json",
                "0c351dd01ed87e9c1b53cbc748cba10e6187ff3b", 7032403L, "a5d85b6dcc535e6b93115a9ef287e6132fdbf30270da6218194ba742261173c7"),
        Weight("Comfy-Org/Qwen-Image-2.1", "vae/qwen_image_2.1_vae_bf16.safetensors",
                "aacf31a6d48e707f352ecba714cee0680da3479b", 675509688L, "bb21f7473051e1ac368515dd3f2e15cd44d7a11748ee8823e1ddca3e4876b7c9"),
        Weight("bartowski/Qwen_Qwen3-8B-GGUF", "Qwen_Qwen3-8B-Q4_0.gguf",
            "0b69f75b7472688e6808490aa2b85efdb81b5ce7", 4787332640L, "c9bd6e5597ad3a70ef5b9a0acb995f739e545c5f16cbdf52b1c78835172b893c"),
        Weight("zhiyuanasad/flux2_klein_adreno", "vae.safetensors",
            "233d195563e9f3edeb7c85c6f2b46cb9e7315411", 336213556L, "d64f3a68e1cc4f9f4e29b6e0da38a0204fe9a49f2d4053f0ec1fa1ca02f9c4b5"),
        Weight("Qwen/Qwen3-8B", "tokenizer.json",
            "b968826d9c46dd6066d109eabc6255188de91218", 11422654L, "aeb13307a71acd8fe81861d94ad54ab689df773318809eed3cbe794b4492dae4"),
        Weight("zhiyuanasad/z_image_turbo_adreno", "llm.gguf",
            "63709f2e05e6e7b8c70f8060ff05cb5084cf7372", 2262670048L, "d16827df1afc5231db8811bdc8b6ca7f4f845600f6ebca55ec0f6ae53ea8b481"),
        Weight("zhiyuanasad/z_image_turbo_adreno", "vae.safetensors",
            "63709f2e05e6e7b8c70f8060ff05cb5084cf7372", 335304388L, "afc8e28272cd15db3919bacdb6918ce9c1ed22e96cb12c4d5ed0fba823529e38"),
        Weight("Tongyi-MAI/Z-Image-Turbo", "tokenizer/tokenizer.json",
            "f332072aa78be7aecdf3ee76d5c247082da564a6", 11422654L, "aeb13307a71acd8fe81861d94ad54ab689df773318809eed3cbe794b4492dae4"),
        Weight("bartowski/Qwen_Qwen3-VL-4B-Instruct-GGUF", "Qwen_Qwen3-VL-4B-Instruct-Q4_0.gguf",
            "30cab06d3c6ade289ddc97a9d7c75c2b847ff32a", 2375774112L, "e3cd49fa176a75aa91c01dc1922aec7cbb69d83e6e7b0c954aca3758ad32d094"),
        Weight("bartowski/Qwen_Qwen3-VL-4B-Instruct-GGUF", "mmproj-Qwen_Qwen3-VL-4B-Instruct-f16.gguf",
            "30cab06d3c6ade289ddc97a9d7c75c2b847ff32a", 836180256L, "5d5e698305f6e092c682d3e8e8deb1db88915e69a7dd66c0279e7ce810bfee48"),
        Weight("Qwen/Qwen3-VL-4B-Instruct", "tokenizer.json",
            "ebb281ec70b05090aa6165b016eac8ec08e71b17", 7032403L, "a5d85b6dcc535e6b93115a9ef287e6132fdbf30270da6218194ba742261173c7"),
        Weight("Osrivers/wan_2.1_vae.safetensors", "wan_2.1_vae.safetensors",
            "71a9712151865905a2416774eb7847d73681d768", 253815318L, "2fc39d31359a4b0a64f55876d8ff7fa8d780956ae2cb13463b0223e15148976b"),
    ).associateBy { "${it.repo}/resolve/main/${it.path}" }
    private val byId = variants.associateBy { it.id }
    fun isKleinBase(id: String) = id == "cp_pm_klein_base"
    // Only catalog-pinned Civitai files may use the temporary download credential.
    fun civitaiUrl(id: String): String? = byId[id]?.weight?.takeIf { it.repo == "civitai.com" }?.remote
    fun contains(id: String) = id in byId
    fun family(id: String) = byId[id]?.family ?: id
    private fun gb(size: Long) = String.format(Locale.US, "%.2f GB", size / 1e9)

    fun catalog(originals: List<AiModelSpec>): List<AiModelSpec> = variants.map { variant ->
        val base = originals.first { it.id == variant.family }
        val main = variant.weight
        val checkpoint = base.localDreamBackendType == HTP_CHECKPOINT
        val cpu = checkpoint && !requiresHtp(variant.id)
        val file = when {
            checkpoint -> "checkpoint.safetensors"
            main.path.endsWith("_convrot.safetensors") -> "dit-convrot.safetensors"
            else -> "dit.${main.path.substringAfterLast('.')}"
        }
        val files = listOf(file to main) + base.multiFilePackageEntries.drop(1).map {
            it.substringAfter('|') to dependencies.getValue(it.substringBefore('|'))
        }
        val total = files.sumOf { it.second.size }
        val host = ModelCatalogRegistry.DEFAULT_HUGGINGFACE_BASE_URL.trimEnd('/')
        val civitai = civitaiUrl(variant.id) != null
        val gated = variant.id == "cp_anime_xl"
        val note = if (gated) "Cần khóa API Civitai của bạn để tải. Chạy trên CPU."
            else if (requiresHtp(variant.id)) "Ưu tiên Hexagon NPU (SM8750, SM8850), CPU hỗ trợ phép tính thiếu trên NPU."
            else if (cpu) "Checkpoint đầy đủ." else
            "Checkpoint ${gb(main.size)}. Dùng lại tệp khớp SHA-256 từ ${base.displayName}, tự tải phần thiếu."
        base.copy(
            localDreamBackendType = if (cpu) "customcpu" else base.localDreamBackendType,
            supportedBackends = if (cpu)
                listOf(ComputeBackend.GGML_CPU) else base.supportedBackends,
            architecture = if (cpu && variant.family == ModelCatalogRegistry.ID_CYBER_XL_LORA)
                "SDXL 1.0 · GGML CPU" else if (cpu) "SD 1.5 · GGML CPU" else base.architecture,
            parameterSpec = if (variant.family == ModelCatalogRegistry.ID_FLUX2_KLEIN_9B) {
                val p = base.parameterSpec
                p.copy(defaultWidth = 512, defaultHeight = 512,
                    supportedResolutions = (listOf(512 to 512, 768 to 768) + p.supportedResolutions).distinct(),
                    defaultSteps = if (isKleinBase(variant.id)) 20 else p.defaultSteps,
                    defaultGuidanceScale = if (isKleinBase(variant.id)) 3.5f else p.defaultGuidanceScale)
            } else base.parameterSpec,
            id = variant.id, displayName = variant.title, version = variant.title, revision = main.revision,
            developer = main.repo.substringBefore('/'),
            requiresAuthToken = gated,
            officialSourceUrl = if (civitai) "https://civitai.com/models/${when (variant.id) {
                "cp_hassaku31" -> 140272
                "cp_mala7" -> 442163
                else -> 461074
            }}?modelVersionId=${main.revision}" else "https://huggingface.co/${main.repo}",
            downloadPackageUrl = main.url(host), downloadSizeBytes = total, approximateSizeLabel = gb(total),
            fileFormat = when (file) {
                "dit.gguf" -> "GGUF"
                "dit-convrot.safetensors" -> if (main.path.endsWith("_int4_convrot.safetensors"))
                    "SafeTensors · INT4 ConvRot" else "SafeTensors · INT8 ConvRot"
                else -> "SafeTensors"
            },
            multiFilePackageEntries = files.map { (name, w) -> "${w.remote}|$name" },
            requiredWeightFiles = files.map { (name, w) ->
                RequiredWeightFileSpec(name, if (civitai) variant.title else w.path, w.size, remoteDownloadUrl = w.url(host), expectedSha256 = w.sha)
            },
            description = "$note Thử nghiệm · chưa đo RAM đỉnh trên thiết bị.",
            technicalNotes = "Thư viện LoRA chung với ${base.displayName}. Bật và chỉnh trọng số riêng sau khi kiểm tra tensor.",
            licenseName = "Xem điều khoản tại nguồn", verifiedCompatibleDevices = emptyList(),
            searchKeywords = listOf("custom", "checkpoint", base.displayName, variant.title),
            expectedLatencyLabel = "Chưa đo", speedRating = 0, qualityRating = 0
        )
    }
}
