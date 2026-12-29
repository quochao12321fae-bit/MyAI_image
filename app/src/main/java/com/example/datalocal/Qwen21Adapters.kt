package com.example.datalocal

internal data class Qwen21Adapter(
    val version: Int, val model: Int, val title: String, val note: String,
    val adult: Boolean, val turboOnly: Boolean, val strength: Float,
    val original: String, val sizeMiB: Double, val hash: String,
    val mirror: String? = null
) {
    val file = "qwen21-$version-" + title.lowercase().replace(Regex("[^a-z0-9]+"), "-") + ".safetensors"
    val url = "https://civitai.com/api/download/models/$version"
    val targets = if (turboOnly) setOf("qwen_image_2_1_turbo")
        else setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
}

internal object Qwen21Adapters {
    val entries = listOf(
        Qwen21Adapter(3437320, 3026493, "Unchained V1", "Base và Turbo",
            true, false, 0.7f, "QWEN-2.1-Unchained-V1.safetensors", 152.1,
            "7ba54bc680a8fc0200eef3a141e6145508fd3bc1641524aa8828f69affb2492c",
            "https://huggingface.co/Sentinel7/qwen-image-2.1/resolve/e28fe8586214790123a2ab2def419575c76817e8/3026493/3437320/QWEN-2.1-Unchained-V1.safetensors"),
        Qwen21Adapter(3388157, 2986844, "FemaledVaginus NSFW V1.3", "Turbo · bản 1.3",
            true, true, 0.7f, "qwen2_1-femaledVaginus-nsfw-v1_3-fine_L22-31.safetensors", 608.1,
            "4e1b8db3ef339aae3b5d2ef6d9b5c0261329559b6da790481535ebba9de77685",
            "https://huggingface.co/eraRelentless/QwenFemaledVaginusNSFW/resolve/56bffaadeeb9460399768714df3df5e93d65ef89/qwen2_1-femaledVaginus-nsfw-v1_3-fine_L22-31.safetensors"),
        Qwen21Adapter(3467665, 3049483, "Anal Penetration V1", "Turbo",
            true, true, 0.7f, "qwen-image-2.1-Turbo_anal_penetration_00900.safetensors", 152.1,
            "5469f57d85c1f37b22682e632bf2c406686677c7959b9825a45f3c38e5726921"),
        Qwen21Adapter(3357315, 2958918, "TheseAlpacas V2", "Qwen 2.1 · V1 đã có trong MyAI",
            true, false, 0.8f, "NSFW Qwen by TheseAlpacas V2.safetensors", 76.1,
            "83aba822ad8ee10a1e836828f5088259d93bce7b5f3419b46dbc0258c2be46a9",
            "https://huggingface.co/IMOON007/qwenimage-2.1-nsfw-lora/resolve/f4a256b9dd3838fac30c8d90f5acd739c459eeec/NSFW%20Qwen%20by%20TheseAlpacas%20V2.safetensors"),
        Qwen21Adapter(3392016, 2063193, "NSFW Unlocked V1", "Qwen 2.1",
            true, false, 0.7f, "Qwen_2.1_Unlocked_V1.safetensors", 48.1,
            "0345099bc8cc1162339486cc6ceffff7687489999468d5bcaf543586f68f0aa5",
            "https://huggingface.co/matheus58457/Qwen-Image-2.1-LoRas/resolve/97cbd74a96174188a86f98fd3065cfa7f930a391/Qwen_2.1_Unlocked_V1.safetensors"),
        Qwen21Adapter(3456368, 3040903, "Qwen2.1 NSFW Edit V1", "Qwen 2.1 · chỉnh sửa",
            true, false, 0.7f, "qwen21_nsfw_edit_v1.safetensors", 437.0,
            "7c7be289e239e4aa07e02db56aebdc43df60cf2a8f2f6e3db10e2035b27b3cfc"),
        Qwen21Adapter(3459439, 3043346, "NSFW Image Edit V3", "Qwen 2.1 · chỉnh sửa",
            true, false, 0.7f, "Qwen-Image-2.1 NSFW Image EditV3.safetensors", 240.1,
            "23bb64e12fff7ff6d219ba2d2c68b983badde6cb92239fe2224628ead17e656f",
            "https://huggingface.co/Sentinel7/qwen-image-2.1/resolve/e28fe8586214790123a2ab2def419575c76817e8/2994337/3395802/Qwen-Image-2.1%20NSFW%20Image%20EditV3.safetensors"),
        Qwen21Adapter(3388118, 2988215, "NSFW Posture V3", "Viggle Turbo · thử nghiệm trên Turbo gốc",
            true, true, 0.7f, "nsfw-posture-v3.safetensors", 80.1,
            "8e4d3f830b61ae1e2a3d5a9fff1b6596f7a8ef79addaec9363444d6b90efe950"),
        Qwen21Adapter(3396843, 2436859, "HighQuality for all", "Tác giả khuyến nghị Turbo",
            false, false, 0.7f, "High quality.safetensors", 76.1,
            "1f356b5f5f8ab33c5449c03ed118fe706f82dd25e724e30c4a1cb09bfc0171d5"),
        Qwen21Adapter(3457355, 3041676, "NaturalSkinDetail", "Da mặt · tác giả khuyên dùng 0.5–0.75",
            false, false, 0.6f, "NaturalSkinDetail-V1（Qwen image 2.1）.safetensors", 80.1,
            "82fa5a495df305423c233d762f53a3e56d01e24c47efe656ba42ceb29756244a"),
        Qwen21Adapter(3468509, 430687, "Detailifier", "Chi tiết da và chất liệu",
            false, false, 0.6f, "detailer_qwen_style_v1.safetensors", 40.1,
            "90d07b8725fc00166676d01f8319bade64dab9585a32392fcacb22a0a30b0925"),
        Qwen21Adapter(3431103, 2728005, "PureLens Realism", "Chi tiết nhiếp ảnh",
            false, false, 0.7f, "purelens_qwen21.safetensors", 152.1,
            "57753c6f9dc29fac53d0713bd67e3ffee24447dac0cbf3af8f1dff8b6008d3dd"),
    )
    val byFile = entries.associateBy { it.file }
}
