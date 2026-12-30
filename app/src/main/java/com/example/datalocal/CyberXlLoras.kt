package com.example.datalocal

import com.example.modelcatalog.ModelCatalogRegistry

internal object CyberXlLoras {
    const val MODEL = ModelCatalogRegistry.ID_CYBER_XL_LORA
    data class Entry(
        val sourceId: Int, val version: Int, val fileId: Int, val title: String, val release: String,
        val original: String, val mib: Int, val hash: String, val keywords: String
    ) {
        val file = "cyber-sdxl-$version.safetensors"
    }

    val entries = listOf(
        Entry(144203, 160230, 120545, "NSFW POV All In One SDXL", "v1.0 (Mini 74MB Version)",
            "NsfwPovAllInOneLoraSdxl-000009MINI.safetensors", 72, "97557818b37b317f3a56d99a7da109bc142eaff8b3a5ca8aca96c6d1001330cf",
            "blowjob, butterfly sex, cumshot, doggy style, fivesome, foodtease, foursome, handjob, licking cock, orgasming, reverse gang bang, reversecowgirl, riding cowgirl, self stroking, sidefuck, teasing, threesome, titty fucking, undressing"),
        Entry(125565, 137178, 100312, "POV Doggystyle SDXL 1.0", "v1.0",
            "dggy.safetensors", 435, "e66b792451eb28f12d1399c6a7cd680d7bdb60ca6c39a5229ca1788e08aeb5f8",
            "dggy, girl, pov, penis"),
        Entry(128383, 140555, 103258, "POV Missionary SDXL 1.0", "v1.0",
            "pm1s.safetensors", 435, "44873ecf749ba79fa38adede6d73fe901c26fb818d290fa9fd337733ee94d394",
            "pm1s, girl, pov, penis"),
        Entry(136849, 150991, 112296, "bondage 来吧 go BDSM, lora for Moss Qwen21 ZiB F1 & XL", "SDXL v1.0",
            "bdsm_SDXL_1_.safetensors", 218, "cf706ac86bdffb350fccdec9f77a69fc305414d44bbdd28552d308b986a82068",
            "rope, black tape gag, bondage"),
        Entry(517182, 574719, 490151, "Pussy on Pussy | Ass on Ass", "v1.0-XL",
            "Pussy on Pussy.safetensors", 435, "d4f2fe552dc9233f85f0f87007c85c1f9595b3ded8dc99d3caee58fcdaddefa1",
            "Pussy on Pussy, Symmetrical Pussy"),
        Entry(216129, 243570, 188538, "Nude XL", "v1.0",
            "NudeXL.safetensors", 870, "5ecc5c01c891354293ff63a789d5ca22c17234f23c4809f51b963cc920f475ff",
            "girl, realistic, open mouth, tongue out, breasts, photo, ass, pussy, nude, uncensored"),
        Entry(805042, 900117, 808585, "Filter_Nude", "v3.0",
            "filter_nude3.safetensors", 54, "6be01135496bf7c7881ef8e8ff5ed7b7e994a175efc9f6c33a93582941fcc015",
            ""),
        Entry(9025, 177674, 135846, "Nudify XL: Better Bodies", "v1 Lite",
            "nudify_xl_lite.safetensors", 435, "dcc6ced0bfcdff1f80eba6b21a9097906e3dfe37b50518ff100618eecb6a5e3d",
            "large breasts, nude"),
        Entry(161061, 660882, 575875, "RealDownblouseXL - Downblouse & Nipslip LoRA for SDXL 1.0", "v3.0",
            "RealDownblouseXLv3.safetensors", 218, "4990a37017be3e94564c00d0a82367c2ae0e6713dfa9df25e390b139522755e5",
            "downblouse"),
        Entry(171014, 192137, 146916, "Nipples XL", "v0.5 Betta",
            "Nipples XL.safetensors", 164, "5cb7e829c35807a5de311680440f2be873c5f69ea650f113d75df1d862673494",
            "puffy nipples, dark nipples, ghost nipples, wide nipples"),
        Entry(198822, 223690, 172462, "breasts silhouette XL", "v1.0",
            "breasts silhouette XL.safetensors", 163, "9f8b8f3cdf7cf2a65093e42da80bc4aedcc52dbf5569563f60d6f3c4632e7d0b",
            "breasts silhouette"),
        Entry(112299, 182404, 140036, "Labiaplasty Innie Pussy Adjuster", "v2.0 SDXL",
            "m99_labiaplasty_pussy_2_sdxl.safetensors", 160, "a10aeb545b2bb0461dab1c92382e839902f5644aeb0d8a0bffbbbff5bc286334",
            ""),
    )
    val byFile = entries.associateBy { it.file }
}
