package com.example.datalocal

/** Mirrored weights are pinned to a specific revision and the Civitai release digest. */
internal data class ZImageAdapter(
    val version: Int,
    val model: Int,
    val title: String,
    val sizeMiB: Double,
    val strength: Float,
    val hash: String,
    val mirror: String
) {
    val file = "zimage-zit-$version.safetensors"
    val source = "https://civitai.com/models/$model?modelVersionId=$version"
    val fallback = "https://civitai.com/api/download/models/$version"
}

internal object ZImageAdapters {
    const val MODEL = "z_image_turbo"
    val entries = listOf(
        ZImageAdapter(2855359, 2206377, "Mystic XXX V7", 197.8, 0.6f,
            "f764a428f0f6331eb70dd10ae6927d5366040eb0ceeeb10b1acf236ed11d27b3",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2206377/2855359/Mystic-XXX-ZIT-V7.safetensors"),
        ZImageAdapter(2474435, 2174081, "PhotoReal BetterNudes", 162.2, 0.6f,
            "f1425fb7ed2f19aa1499f1d5ff0cca2e22e8788d766f71cbd1861f369363d798",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2174081/2474435/b3tternud3s_v3.safetensors"),
        ZImageAdapter(2740476, 2183555, "Better Nipples and Pussy V2", 162.2, 0.6f,
            "de7d1ffa01c786247c1e967718a65cf48b5e828e7799d2ecd311186d18cb17c9",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2183555/2740476/nude_000100000.safetensors"),
        ZImageAdapter(2510875, 2230417, "Breast Slider V1", 20.3, 0.4f,
            "7c50ee822a95fe898ee68e9eb432452de1718de7887a6ccbc23d38872eee7609",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2230417/2510875/Z-Breast-Slider.safetensors"),
        ZImageAdapter(2639284, 2178383, "Turbo Pussy Z V2", 162.2, 0.6f,
            "99b27149630e2f916cc795f5cedd0594d4fdbec8bc00b78e8ac34e1da2bc9fee",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2178383/2639284/TurboPussyZ_v2.safetensors"),
        ZImageAdapter(2898951, 2279079, "ZIT NSFW LoRA V3", 13.3, 0.6f,
            "a3425142dcbe76bb5bbd226a0f23fe51b28c5c3c53c56a2e7aa20c8706a03042",
            "https://huggingface.co/platojack/Z_Image_Turbo_NSFW/resolve/942dcfc5b0f636b89d07a667e009117f5ef0c79e/ZITnsfwLoRAv3.safetensors"),
        ZImageAdapter(2536215, 2247663, "Missionary", 162.2, 0.6f,
            "1d3699930f3a2e04e182d2a64bcb2db0a5b712138f75d3d82a31753030905ee0",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2247663/2536215/missionary.safetensors"),
        ZImageAdapter(2536190, 2247663, "Reverse Cowgirl", 162.2, 0.6f,
            "2847b8a5716b8511fa564fae0de5cbeba20fd982f638bcb6b9e861aecb685c75",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2247663/2536190/reverse%20cowgirl.safetensors"),
        ZImageAdapter(2536135, 2247663, "Spooning", 162.2, 0.6f,
            "406e5915a5cffd804cb9066626e0414b1b8565abc221aef04222a5b7ba8e165b",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2247663/2536135/Spooning%20Position.safetensors"),
        ZImageAdapter(2530338, 2247663, "Doggy Style", 162.2, 0.6f,
            "315508733312651f28c1f001f8013acb2ce4463c1dc0dc95d1fdf7e44f0bc541",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2247663/2530338/doggy%20style.safetensors"),
        ZImageAdapter(2530288, 2247663, "Cowgirl", 162.2, 0.6f,
            "0f3f38f95c8b8a1555b9b9e552f4a5f05dcc656435fd6b5bd2f884dcfed5e7ca",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2247663/2530288/cowgirl.safetensors"),
        ZImageAdapter(2530259, 2247663, "Blowjob", 162.2, 0.6f,
            "dd7bd95e40f10f98c47a722cd855f717288302a54c30b36577271148b7cca9c3",
            "https://huggingface.co/Sentinel7/z-image/resolve/21cf8a58feb1230e4251b447d2336589194894a1/2247663/2530259/blowjob.safetensors"),
    )
    val byFile = entries.associateBy { it.file }
}
