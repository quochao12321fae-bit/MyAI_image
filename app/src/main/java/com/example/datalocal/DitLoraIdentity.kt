package com.example.datalocal

/**
 * Stable identity for curated adapters whose download/import filename may gain
 * a duplicate suffix. Model rules must use this identity, while the actual
 * filename remains unchanged for storage and native file loading.
 *
 * Unknown filenames are never promoted from a naming guess.
 */
internal object DitLoraIdentity {
    const val F23G_FILE = "nsfw_qwen_21.safetensors"

    const val FLUX2_KLEIN_9B_SRX_DETAIL_FILE =
        "flux2_klein_9b_realistic_detail_lora_000001000.safetensors"
    const val FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE =
        "realistic_enhanced_details_lora-flux-2-klein-9b-realis-txubt7pl.safetensors"
    const val HERBSTPHOTO_V4_TEXTURE_FILE =
        "flux2-klein-9b-base_herbstphoto_v4_texture.safetensors"
    const val HERBSTPHOTO_V4_FIDELITY_FILE =
        "flux2-klein-9b-base_herbstphoto_v4_fidelity.safetensors"

    const val FLUX3_RADIANCE_CHROME_FILE =
        "RadianceChromeVoluptuous_Flux3Klein_v1.0.safetensors"
    const val FLUX3_MORE_REAL_F3K_FILE = "MoreReal.safetensors"
    const val FLUX3_BIG_BODY_FILE = "flux3klein_lora_b!gb0dyV2.safetensors"
    const val FLUX3_NATURAL_FACIAL_SKIN_FILE =
        "Flux3 image klein Natural facial skin texture_000005000.safetensors"
    const val FLUX3_HIRES_SKIN_FILE = "restoreskin_v1.safetensors"
    const val FLUX3_MODEL_MOMMY_FILE = "flux3ByModelMommy_v1.safetensors"
    const val FLUX3_IDENTITY_FILE = "flux3_klein_identity_v1.safetensors"
    const val QUALITY = "q2.1_quality_lora.safetensors"
    const val ID = "q2.1_id_lora.safetensors"
    const val FLUX3_ASIAN_MIX_FILE = "hina_FluxKlein_asianMix_v1.0-lora.safetensors"

    const val OMNI_V01_BASE = "chatrlabs-omni-lora-v0.1-bf16.safetensors"
    const val OMNI_V01_TURBO_8 = "chatrlabs-omni-turbo-8step-fp32.safetensors"
    const val OMNI_V01_TURBO_4 = "chatrlabs-omni-turbo-4step-fp32.safetensors"
    const val MIRA_OMNI = "mira-portrait-v01-omni-v02-qwen21.safetensors"
    const val OMNI_V02_BASE = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
    const val OMNI_V02_TURBO_8 = "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors"
    const val OMNI_V02_TURBO_4 = "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"

    val omniV01TurboFiles = setOf(OMNI_V01_TURBO_8, OMNI_V01_TURBO_4)
    val omniV02TurboFiles = setOf(OMNI_V02_TURBO_8, OMNI_V02_TURBO_4)

    fun omniBaseForTurbo(fileName: String): String? =
        when (canonicalFileName(fileName)) {
            in omniV01TurboFiles -> OMNI_V01_BASE
            in omniV02TurboFiles -> OMNI_V02_BASE
            else -> null
        }

    fun isOmniV01(fileName: String): Boolean =
        canonicalFileName(fileName) in setOf(OMNI_V01_BASE) + omniV01TurboFiles

    fun isOmniV02(fileName: String): Boolean =
        canonicalFileName(fileName) in setOf(OMNI_V02_BASE, MIRA_OMNI) + omniV02TurboFiles

    private val f23gAliases = setOf(
        F23G_FILE,
        "nsfw_qwen_lora.safetensors",
        "nsfw qwen lora.safetensors",
        "nsfw-qwen-lora.safetensors",
        // Raw Hugging Face URL path (%20) was sanitized by the importer into _20.
        "nsfw_20qwen_20lora.safetensors",
        "nsfw%20qwen%20lora.safetensors"
    )

    /**
     * Names used by model compatibility, dependency, mutual-exclusion and
     * sampling rules. Keep this registry in sync with the Qwen LoRA catalog.
     */
    val zImageFiles = setOf(
        "zimage-realistic-snapshot.safetensors",
        "zimage-radiant-realism-pro.safetensors",
        "grainscape_zimage.safetensors",
        "zimage-turbo-realism.safetensors",
        "zimage-master-v2.safetensors",
        "zimage-beauty-girl.safetensors",
        "zimage-ahegao.safetensors",
        "zit-miu_000003000.safetensors",
    ) + ZImageAdapters.byFile.keys

    internal val curatedFiles = setOf(
        OMNI_V01_BASE,
        OMNI_V01_TURBO_8,
        OMNI_V01_TURBO_4,
        MIRA_OMNI,
        OMNI_V02_BASE,
        OMNI_V02_TURBO_8,
        OMNI_V02_TURBO_4,
        QUALITY,
        ID,
        "fusal-qwen-image-2.1-style-hires-exact-r56.safetensors",
        "fusal-qwen-image-2.1-v3-exact-r80.safetensors",
        "fusal-qwen-image-2.1-v4-preview-r80.safetensors",
        "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors",
        "qwen2.1_anime_consistency.safetensors",
        "qwen2.1_anything2realcharacters.safetensors",
        "filmstills_qwen21.safetensors",
        "nicegirls_v2_qwen21.safetensors",
        "2anime-qwenimage2.1.safetensors",
        "genshintcg_style_st4000.safetensors",
        "zzz_style_v1.7_4000.safetensors",
        "chatrlabs-omni-lora-v0.2-bf16.safetensors",
        "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
        "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors",
        "genitalia-anatomy-2.1-v1.safetensors",
        "femalenudityhelper_-_qwen_2.1.safetensors",
        "pussy_concepts_qwen_image_2.1.safetensors",
        "qwen21_fullbody_pass2_fp16.safetensors",
        "fullbody_pass2_fp16.safetensors",
        "qwen21_fullbody.safetensors",
        "qwen21_fullbody_pass2.safetensors",
        "tumblr_2.1_v3.safetensors",
        "qwen-image-2.1-uncensored-lora.safetensors",
        "qwen-image-2.1-turbo-manga-lora-v2.safetensors",
        "tiny-london-v3.safetensors",
        "sexgod_improvednudity_klein9b_v4.safetensors",
        "flux_klein_nsfw_v2.safetensors",
        "flux2_klein_unlocked_v2.safetensors",
        "remove_clothing_censor.safetensors",
        FLUX2_KLEIN_9B_SRX_DETAIL_FILE,
        FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE,
        HERBSTPHOTO_V4_TEXTURE_FILE,
        HERBSTPHOTO_V4_FIDELITY_FILE,
        FLUX3_RADIANCE_CHROME_FILE,
        FLUX3_MORE_REAL_F3K_FILE,
        FLUX3_BIG_BODY_FILE,
        FLUX3_NATURAL_FACIAL_SKIN_FILE,
        FLUX3_HIRES_SKIN_FILE,
        FLUX3_MODEL_MOMMY_FILE,
        FLUX3_ASIAN_MIX_FILE,
        FLUX3_IDENTITY_FILE
    ) + zImageFiles

    fun isCurated(fileName: String): Boolean = canonicalFileName(fileName) in curatedFiles || isF23g(fileName)

    private val identities = buildMap<String, String> {
        for (name in curatedFiles + KreaLoras.files) {
            val key = name.lowercase(java.util.Locale.ROOT)
            put(key, name)
            put(key.replace(Regex("[^a-z0-9._-]"), "_"), name)
        }
        put("realisticsnapshot-zimage-turbov5.safetensors", "zimage-realistic-snapshot.safetensors")
        put("z-image_turbo_radiant_v2.0.safetensors", "zimage-radiant-realism-pro.safetensors")
        put("nsfw_master_zit_000017532.safetensors", "zimage-master-v2.safetensors")
        put("xss_000003000.safetensors", "zimage-beauty-girl.safetensors")
        put("ahegao-v1.0.safetensors", "zimage-ahegao.safetensors")
        for (entry in Klein9Adapters.entries) put(entry.file, entry.file)
        for (entry in Klein4Adapters.entries) {
            put(entry.file, entry.file)
            val original = entry.original.lowercase(java.util.Locale.ROOT)
            // Avoid claiming generic filenames from other model families.
            if ("klein" in original || "f2k4b" in original) {
                put(original, entry.file)
                put(original.replace(Regex("[^a-z0-9._-]"), "_"), entry.file)
            }
        }
        for (entry in Qwen21Adapters.entries) {
            put(entry.file, entry.file)
            val original = entry.original.lowercase(java.util.Locale.ROOT)
            // Generic names such as High quality are ambiguous outside the catalog.
            if ("qwen" in original) {
                put(original, entry.file)
                put(original.replace(Regex("[^a-z0-9._-]"), "_"), entry.file)
            }
        }
        for (entry in AnimeXlLoras.entries) put(entry.file, entry.file)
        for (entry in CyberXlLoras.entries) {
            put(entry.file, entry.file)
            val original = entry.original.lowercase(java.util.Locale.ROOT)
            put(original, entry.file)
            put(original.replace(Regex("[^a-z0-9._-]"), "_"), entry.file)
        }
        for (entry in AbsoluteLoras.entries) {
            put(entry.file, entry.file)
            val original = entry.original.lowercase(java.util.Locale.ROOT)
            put(original, entry.file)
            put(original.replace(Regex("[^a-z0-9._-]"), "_"), entry.file)
        }
        for (alias in f23gAliases) put(alias, F23G_FILE)
    }
    private val duplicateSuffix = Regex("""^(.*)_([1-9][0-9]*)\.safetensors$""")

    /**
     * Returns a stable identity for curated names (including
     * duplicate imports such as name_1.safetensors). Unrecognized names are
     * returned as lower-case leaves and are not assigned a curated identity.
     */
    fun canonicalFileName(fileName: String): String {
        val leaf = fileName.substringAfterLast('/').substringAfterLast('\\')
            .lowercase(java.util.Locale.ROOT)
        identities[leaf]?.let { return it }
        val base = duplicateSuffix.matchEntire(leaf)?.groupValues?.get(1) ?: return leaf
        return identities[base + ".safetensors"] ?: leaf
    }

    /** Case-insensitive, duplicate-suffix-aware membership check for UI/catalog state. */
    fun isInstalled(catalogFileName: String, installedFileNames: Collection<String>): Boolean {
        val expected = canonicalFileName(catalogFileName)
        return installedFileNames.any { canonicalFileName(it) == expected }
    }

    fun canonicalF23gFileName(fileName: String): String? =
        canonicalFileName(fileName).takeIf { it == F23G_FILE }

    fun isF23g(fileName: String): Boolean =
        canonicalF23gFileName(fileName) != null

    const val MAX_ACTIVE = 8

    // A style trained ON a Turbo checkpoint is not a step accelerator.
    // Only use an explicit inference step count, never version/rank/epoch numbers.
    private val explicitSteps = Regex("""(?:^|[_. -]|turbo)([1-9]|[1-4][0-9]|50)[_. -]*steps?(?=[_. -]|$)""")
    fun turboSteps(fileName: String): Int? {
        val name = canonicalFileName(fileName).lowercase()
        if ("turbo" !in name) return null
        return explicitSteps.findAll(name).map { it.groupValues[1].toInt() }
            .distinct().singleOrNull()
    }

    fun fixedStrength(fileName: String) = isOmniV01(fileName) || isOmniV02(fileName)

    fun requiredCompanion(modelId: String, fileName: String): String? {
        val key = canonicalFileName(fileName)
        return when (modelId) {
            "qwen_image_2_1" -> omniBaseForTurbo(key)
            "qwen_image_2_1_uncensored_gguf" -> omniBaseForTurbo(key)?.takeIf { it == OMNI_V02_BASE }
            "qwen_image_2_1_turbo" -> if (key == ID) QUALITY else null
            else -> null
        }
    }

    fun requiresUnitStrength(modelId: String, fileName: String, items: List<ManagedDitLora>): Boolean =
        fixedStrength(fileName) || (modelId == "qwen_image_2_1_turbo" && canonicalFileName(fileName) == QUALITY &&
            items.any { it.enabled && canonicalFileName(it.fileName) == ID })

    /** Shared by the full manager and the quick panel. Select only one physical copy per identity. */
    fun selection(
        modelId: String, items: List<ManagedDitLora>, target: ManagedDitLora, enable: Boolean
    ): List<ManagedDitLora> {
        require(!enable || target.compatibilityStatus != DitLoraCompatibilityStatus.INCOMPATIBLE) {
            target.compatibilityMessage
        }
        val key = canonicalFileName(target.fileName)
        val turboBase = omniBaseForTurbo(key)
        val mayradai = modelId == "qwen_image_2_1_turbo"
        val companionKey = if (enable) requiredCompanion(modelId, key) else null
        val companionFile = companionKey?.let { required ->
            val matches = items.filter {
                canonicalFileName(it.fileName) == required &&
                    it.compatibilityStatus != DitLoraCompatibilityStatus.INCOMPATIBLE
            }
            (matches.firstOrNull { it.enabled } ?: matches.firstOrNull())?.fileName
                ?: throw IllegalArgumentException("Cần tải $required trước khi bật LoRA này.")
        }
        val updated = items.map { item ->
            val name = canonicalFileName(item.fileName)
            when {
                item.fileName == target.fileName -> item.copy(enabled = enable, strength = when {
                    fixedStrength(key) -> 1f
                    else -> item.strength
                })
                enable && name == key -> item.copy(enabled = false)
                name == companionKey -> item.copy(enabled = item.fileName == companionFile, strength = 1f)
                !enable && key == omniBaseForTurbo(name) -> item.copy(enabled = false)
                !enable && mayradai && key == QUALITY && name == ID -> item.copy(enabled = false)
                enable && turboBase != null && omniBaseForTurbo(name) != null -> item.copy(enabled = false)
                enable && target.turboStepCount != null && item.turboStepCount != null &&
                    target.turboStepCount != item.turboStepCount -> item.copy(enabled = false)
                enable && ((isOmniV01(key) && isOmniV02(name)) || (isOmniV02(key) && isOmniV01(name))) ->
                    item.copy(enabled = false)
                else -> item
            }
        }
        require(!enable || updated.count { it.enabled } <= MAX_ACTIVE) {
            "Tối đa $MAX_ACTIVE LoRA, tính cả Omni và Turbo. Hãy tắt một LoRA trước."
        }
        return updated
    }
}
