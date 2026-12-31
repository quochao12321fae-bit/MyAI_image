package com.example.datalocal

internal object AnimeXlLoras {
    private val illustrious = setOf("cp_wai14", "cp_wai15", "cp_hassaku31")
    data class Adapter(val title: String, val models: Set<String>, val mib: Int,
                       val url: String, val sha256: String) {
        val file = url.substringAfterLast('/')
        val strength = 0.5f
    }

    val entries = listOf(
        Adapter("Smooth Detailer Booster", illustrious + "cp_mala7", 218,
            "https://huggingface.co/Muapi/smooth-detailer-booster-noobai-illustrious-pony/resolve/a7a0e72c20f41e037cbaedd5c9a61e7479479ad7/smooth-detailer-booster-noobai-illustrious-pony.safetensors",
            "b291f4a9bc8abd05ed996dbb6c0d56c7264bd98397b3dbd1b86fb106dae592b7"),
        Adapter("Smooth Lighting Enhancer", illustrious, 188,
            "https://huggingface.co/Muapi/smooth-lighting-enhancer-noobai-illustrious/resolve/c6c5227537663e8a52814f8ad6cec5f4b4bb85fa/smooth-lighting-enhancer-noobai-illustrious.safetensors",
            "f6fe5d752ffc77de304a489918725abb853774f30adac7b2822cf0d74265ddde"),
        Adapter("Detail Tweaker · Stable Yogi", illustrious, 218,
            "https://huggingface.co/Muapi/detail-tweaker-illustrious-by-stable-yogi/resolve/2cf784e3868160b1351abc2f9dd95c11ff772f1c/detail-tweaker-illustrious-by-stable-yogi.safetensors",
            "c2e47b1adf8e197abe60965ea7dd328ed24a6033defaf94ee3ccf41125a747cd"),
    )
    val byFile = entries.associateBy { it.file }
}
