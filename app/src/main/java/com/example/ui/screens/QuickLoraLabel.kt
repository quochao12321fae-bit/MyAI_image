package com.example.ui.screens

import com.example.datalocal.DitLoraIdentity

internal data class QuickLoraLabel(val title: String, val detail: String? = null)

// Offline Civitai titles and release labels, indexed by version, never by list position.
// The MoreReal archive points to a Qwen release for a Flux entry, so retain its catalog title.
private val publishedLabels by lazy {
    mapOf(
        2617751 to QuickLoraLabel("Realistic Snapshot (MOSS-IMAGE + KREA2 + ZIT)", "ZIT v5 (Real Life)"),
        2812128 to QuickLoraLabel("Z-Image Turbo Radiant Realism Pro (Realistic, Makeup, Skin Texture, Skin Color)", "Z-Image Turbo Radiant v2"),
        2904324 to QuickLoraLabel("NSFW MASTER", "Z-Image Turbo V2"),
        2475289 to QuickLoraLabel("Z-IMAGE beauty girl", "v1.0"),
        2452458 to QuickLoraLabel("Ahegao阿嘿颜", "v1.0"),
        3507454 to QuickLoraLabel("FemaleNudityHelper - Qwen 2.1 (EditMode + T2I)", "v1.0"),
        3381816 to QuickLoraLabel("Qwen Image 2.1 Full Body", "v1"),
        2929301 to QuickLoraLabel("SexGod Improved Female Nudity - Flux Klein 9b", "v4.0"),
        2850798 to QuickLoraLabel("Remove Clothing Censors", "Klein9B"),
        3533569 to QuickLoraLabel("Flux 3 by Model Mommy", "v1"),
        3411732 to QuickLoraLabel("[Flux3 Klein] Asian Mix Lora", "v1.0"),
        3065628 to QuickLoraLabel("Realism Enhancer Krea2", "v1.0"),
        3097834 to QuickLoraLabel("Skin Detail Slider - (Krea2 + ZIT)", "Krea2_v1"),
        3068874 to QuickLoraLabel("[KREA 2] Detail Slider", "v1.0"),
        3081369 to QuickLoraLabel("Krea2 Turbo NSFW LoRA"),
        3482796 to QuickLoraLabel("[KREA 2] Mystic XXX", "v4.0"),
        3431552 to QuickLoraLabel("Krea 2 NSFW V5"),
        3232953 to QuickLoraLabel("NSFW MASTER", "Krea2_Turbo - v1.0"),
        3537193 to QuickLoraLabel("Krea2 AIO Sex & NSFW LoRA", "v2.0"),
        3130045 to QuickLoraLabel("NSFW Helper Slider - Krea2", "v1.0"),
        3066702 to QuickLoraLabel("PhotoReal BetterNudes / NSFW", "KREA 2"),
        3135480 to QuickLoraLabel("Realistic Nudes - NSFW", "KREA2 V2"),
        3446779 to QuickLoraLabel("SNOFS (Sex, Nudes, Other Fun Stuff)", "Krea 2 v1.6"),
        2855359 to QuickLoraLabel("[ZIT] Mystic XXX", "v7.0"),
        2474435 to QuickLoraLabel("PhotoReal BetterNudes / NSFW", "ZImageTurbo"),
        2740476 to QuickLoraLabel("better nipples and pussy", "v2.0"),
        2510875 to QuickLoraLabel("[ZIT] Breast Slider", "v1.0"),
        2639284 to QuickLoraLabel("Turbo Pussy Z", "v2.0"),
        2898951 to QuickLoraLabel("Z-Image Turbo NSFW LoRA", "ZIT NSFW LoRA v3"),
        2536215 to QuickLoraLabel("Missionary", "ZIT blowjob+cowgirl+doggy+anal+cum...etc"),
        2536190 to QuickLoraLabel("Reverse Cowgirl", "ZIT blowjob+cowgirl+doggy+anal+cum...etc"),
        2536135 to QuickLoraLabel("Spooning", "ZIT blowjob+cowgirl+doggy+anal+cum...etc"),
        2530338 to QuickLoraLabel("Doggy Style", "ZIT blowjob+cowgirl+doggy+anal+cum...etc"),
        2530288 to QuickLoraLabel("Cowgirl", "ZIT blowjob+cowgirl+doggy+anal+cum...etc"),
        2530259 to QuickLoraLabel("Blowjob", "ZIT blowjob+cowgirl+doggy+anal+cum...etc"),
        2802658 to QuickLoraLabel("Klein Fixes (NSFW)", "4B"),
        3373883 to QuickLoraLabel("Party Time - Female Nudity [Flux 3, Krea 2, Klein 4B, Klein 9B]", "v2.1_klein4B"),
        2877899 to QuickLoraLabel("RebelNude-SoftCore LoRA", "Flux Klein 4B"),
        2734784 to QuickLoraLabel("Excellent Full Nude Flux.2 Klein 4B by Sarcastic TOFU", "ExcellentFullNude_F2K4B_1"),
        2692716 to QuickLoraLabel("Midjourney Artful NSFW", "Klein4B"),
        2717306 to QuickLoraLabel("Better Passion | 激情", "v1.0 Klein_4b"),
        2741954 to QuickLoraLabel("Breasts Nipples - klein‑4B", "v1.3"),
        2633618 to QuickLoraLabel("NippleDiffusion - Flux2.Klein", "💜 General [4B] v2"),
        2975572 to QuickLoraLabel("Saggy breasts with stretchmarks v3", "v3.0 Flux Klein 4B"),
        2941818 to QuickLoraLabel("90s Gothic Boudoir", "Klein4B"),
        2615376 to QuickLoraLabel("RebelReal (LoRA Collection)", "(Flux Klein 4B)"),
        3108164 to QuickLoraLabel("Realistic Skin & Face - Professional_photography", "Klein 4B"),
        2856208 to QuickLoraLabel("Real Skin (Less Synthetic)", "Klien4B"),
        3437320 to QuickLoraLabel("[QWEN 2.1] Unchained", "v1.0"),
        3388157 to QuickLoraLabel("Qwen Image 2.1 - FemaledVaginus-NSFW", "FemaledVaginus-NSFW-v1.3b"),
        3467665 to QuickLoraLabel("Anal Penetration (Qwen Image 2.1 Turbo)", "v1.0"),
        3357315 to QuickLoraLabel("NSFW LORA | Qwen Image 2.1", "TheseAlpacas · v2.0"),
        3392016 to QuickLoraLabel("NSFW UNLOCKED [LORA] FLUX / FLUX2 KLEIN / Z_IMAGE / KREA2", "Qwen2.1_V1"),
        3456368 to QuickLoraLabel("Qwen2.1 NSFW Edit", "v1.0"),
        3459439 to QuickLoraLabel("QWEN IMAGE2.1 NSFW  LORA", "Image Edit V3"),
        3388118 to QuickLoraLabel("nsfw-posture-v3", "v1.0"),
        3377365 to QuickLoraLabel("qwen 2.1 阴道|vagina", "v2.0"),
        3391366 to QuickLoraLabel("Nude collection-Asian_Woman_Fullnude_Qwen-Image-2.1", "v1.0"),
        3357878 to QuickLoraLabel("Breasts Slider | Qwen, FLUX", "V1"),
        3524787 to QuickLoraLabel("Round Fake Breasts Qwen 2.1", "v1"),
        3384625 to QuickLoraLabel("Nude collection-Asian_Woman_Boobs_1_Qwen-Image-2.1", "v1.0"),
        3396843 to QuickLoraLabel("HighQuality for all", "Qwen-image-2.1"),
        3457355 to QuickLoraLabel("NaturalSkinDetail - Qwen image 2.1", "v1.0"),
        3468509 to QuickLoraLabel("Detailifier", "v1.0 Q2.1"),
        3431103 to QuickLoraLabel("PureLens Realism", "Qwen2.1 v1.0"),
    )
}

private fun DitLoraCatalogEntry.quickLabel(): QuickLoraLabel {
    com.example.datalocal.CyberXlLoras.byFile[fileName]?.let { return QuickLoraLabel(title, it.release) }
    com.example.datalocal.AbsoluteLoras.byFile[fileName]?.let { return QuickLoraLabel(title, it.release) }
    val version = infoUrl?.substringAfter("modelVersionId=", "")?.substringBefore('&')?.toIntOrNull()
    version?.let { publishedLabels[it] }?.let { return it }
    // One Hugging Face repository may contain several weights. Keep the variant first.
    val repository = infoUrl?.takeIf { it.startsWith("https://huggingface.co/") }
        ?.removePrefix("https://huggingface.co/")?.split('/')?.take(2)?.joinToString("/")
    return QuickLoraLabel(title, repository)
}

private val duplicateSuffix = Regex("""_([1-9][0-9]*)[.]safetensors$""", RegexOption.IGNORE_CASE)
private val quickEntries by lazy {
    DIT_LORA_CATALOG.filter { it.fileName.isNotBlank() }.groupBy { DitLoraIdentity.canonicalFileName(it.fileName) }
}

internal fun quickLoraLabel(modelId: String, fileName: String): QuickLoraLabel {
    val key = DitLoraIdentity.canonicalFileName(fileName)
    val family = com.example.modelcatalog.CustomCheckpoints.family(modelId)
    val matches = quickEntries[key].orEmpty().filter { modelId in it.modelIds || family in it.modelIds }
    val entry = matches.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
        ?: matches.firstOrNull()
        ?: return QuickLoraLabel(fileName.substringBeforeLast('.', fileName).ifBlank { fileName })
    val label = entry.quickLabel()
    val copy = duplicateSuffix.find(fileName)
    if (copy != null && !entry.fileName.equals(fileName, ignoreCase = true) &&
        DitLoraIdentity.canonicalFileName(fileName.take(copy.range.first) + ".safetensors") == key
    ) return label.copy(title = "${label.title} #${copy.groupValues[1]}")
    return label
}
