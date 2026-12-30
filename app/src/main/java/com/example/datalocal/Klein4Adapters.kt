package com.example.datalocal

internal data class Klein4Adapter(
    val title: String, val file: String, val original: String, val adult: Boolean,
    val sizeMiB: Double, val hash: String, val version: Int?, val model: Int?,
    val hfUrl: String? = null
) {
    val civitaiUrl = version?.let { "https://civitai.com/api/download/models/$it" }
    val url = hfUrl ?: requireNotNull(civitaiUrl)
    val infoUrl = if (model != null) "https://civitai.com/models/$model?modelVersionId=$version"
        else url.substringBefore("/resolve/")
    val strength = if (adult) 0.7f else 0.6f
}

internal object Klein4Adapters {
    const val MODEL = "flux2_klein_4b"
    val entries = listOf(
        Klein4Adapter("Klein Fixes NSFW", "klein4-klein-fixes-nsfw.safetensors",
            "FLUX_NSFW_Fix.safetensors", true, 176.3,
            "fd8b9455ad344ed6c8017dbc9eefd34a4851a33e7bbb0c8d2d9a4c3632ba0320", 2802658, 2482439),
        Klein4Adapter("Party Time V2.1", "klein4-party-time-v2-1.safetensors",
            "party_time_v2.1_klein4b.safetensors", true, 352.5,
            "3a281e338b72e5219d6ffcea6ca8700d436ecb83abbd9c1124814a622f68fa51", 3373883, 2458332),
        Klein4Adapter("RebelNude SoftCore", "klein4-rebelnude-softcore.safetensors",
            "RebelNude-Soft (Flux Klein4B).safetensors", true, 88.1,
            "06c840e144d7a63fcf82ae54886e1d851b85afb0fdc82bc281a292d3c17b3758", 2877899, 2561032),
        Klein4Adapter("Excellent Full Nude", "klein4-excellent-full-nude.safetensors",
            "ExcellentFullNude_F2K4B_1.safetensors", true, 88.1,
            "9b64a07fe6907fa2883d7e7498accc78248b3a10da383b4300ac973f79fd8042", 2734784, 2432232),
        Klein4Adapter("Midjourney Artful NSFW", "klein4-midjourney-artful-nsfw.safetensors",
            "MidJourneyNSFWKlein4B.safetensors", true, 88.1,
            "a192b206ab9468f17f5946689dbf73470aa8f550b01439786534d1b18fb931aa", 2692716, 837884),
        Klein4Adapter("Better Passion", "klein4-better-passion.safetensors",
            "Better Passion Flux2 Klein 4b.safetensors", true, 88.1,
            "b291bf4724eef67a67c8d9a994971e9e3552c9bcb066ac96d3f2fcf755e7a04f", 2717306, 2356674),
        Klein4Adapter("Breasts Nipples V1.3", "klein4-breasts-nipples-v1-3.safetensors",
            "merged-breasts-3-001.safetensors", true, 88.2,
            "033b78fb7296274e1fc3463e3ccb72f7dd86b6fa72da98546df79172edf3800d", 2741954, 2325037),
        Klein4Adapter("NippleDiffusion", "klein4-nipplediffusion.safetensors",
            "nipplediffusion-f2-klein-4b.safetensors", true, 88.2,
            "3a178706776a6c7964f2d47820e55b9d09a065285050cb33d8cee2ecad18075f", 2633618, 2331032),
        Klein4Adapter("Saggy Breasts V3", "klein4-saggy-breasts-v3.safetensors",
            "Saggy_breasts_with_stretchmarks_v3_klein4B_10.safetensors", true, 44.1,
            "71fdcb5513758891c3fc8322512b24e6a717238c196538cab882e25d509290c9", 2975572, 2329899),
        Klein4Adapter("90s Gothic Boudoir", "klein4-90s-gothic-boudoir.safetensors",
            "90sVampireBoudoirKlein4B_000003000.safetensors", true, 88.1,
            "acb4532f768440b5424223d5a7e1c9506db2b589fd4ec3f36995d434fa82a8ee", 2941818, 2617913),
        Klein4Adapter("RealPhoto Klein 4B", "klein4-realphoto-klein-4b.safetensors",
            "realphoto_klein_4b_lora.safetensors", false, 44.1,
            "b8cdaa391fd89a2feea9805727af03ad5a7adf5c6c07bc44dc3ee70113cf8e10", null, null,
            "https://huggingface.co/CodeDevX/realphoto-klein-4b/resolve/929e2db6846144c807c11183b8bc58d994c90e07/realphoto_klein_4b_lora/realphoto_klein_4b_lora.safetensors"),
        Klein4Adapter("RebelReal", "klein4-rebelreal.safetensors",
            "RebelReal (KLEIN 4b).safetensors", false, 88.1,
            "379ad46f3ebe15130219abdd18ba2245c144b49b0227a5ff0077c71e6c64bfaa", 2615376, 2181922,
            "https://huggingface.co/intisarhasnain/kleinreal/resolve/9678572eab38c09bc54b26e7e214be0560d1b380/RebelReal%20%28KLEIN%204b%29.safetensors"),
        Klein4Adapter("Realistic Skin & Face", "klein4-realistic-skin-face.safetensors",
            "Realistic_studio_Klein_4B_epoch_10.safetensors", false, 88.1,
            "4510bb2895277cc3e0c4d186a145ba355ad189d00c0b92244c4d10a261003b7f", 3108164, 1426727),
        Klein4Adapter("Real Skin – Less Synthetic", "klein4-real-skin-less-synthetic.safetensors",
            "RealSkin.safetensors", false, 367.5,
            "ce36e9cca34f53c32b4e773fe67107fecae90ed216bb0cfdddf0ceca7488d0fb", 2856208, 2534398),
    )
    val byFile = entries.associateBy { it.file }
}
