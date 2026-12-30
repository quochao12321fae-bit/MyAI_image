package com.example.engine

internal data class PhotoUpscaler(
    val id: String, val name: String, val description: String, val use: String,
    val file: String, val size: String, val sha256: String, val download: String,
    val source: String, val credit: String, val tile: Int, val halo: Int
)

internal val photoUpscalers = listOf(
    PhotoUpscaler(
        "nomos8k_span_weak", "4× Nomos8K SPAN Weak", "Phục hồi nhẹ, ưu tiên ảnh ít nhiễu.",
        "Ảnh chụp • chân dung • bản nhẹ", "span-weak.onnx", "1.7 MiB",
        "3d79593701ff123471d65e777f3509df13e69acc5f694bb3243477e513caa71c",
        "https://drive.usercontent.google.com/download?id=1oSMZ7Kqc26LCLOy4F8UwkQG56-btJHOZ&export=download&confirm=t",
        "https://openmodeldb.info/models/4x-Nomos8k-span-otf-weak",
        "helaman · CC BY 4.0", 192, 16
    ),
    PhotoUpscaler(
        "ultrasharp_v2_full", "4× UltraSharp V2 Full", "Bản đầy đủ, xử lý chậm hơn Lite.",
        "Ảnh chụp • tóc • vải • vật thể", "ultrasharp-full.onnx", "49.4 MiB",
        "6c0201e3403745f39a9aa5273c50ed084cf6c4af5a71a4654c30252cf19bf0a5",
        "https://huggingface.co/Kim2091/UltraSharpV2/resolve/main/4x-UltraSharpV2_fp32_op17.onnx",
        "https://openmodeldb.info/models/4x-UltraSharpV2",
        "Kim2091 · CC BY-NC-SA 4.0 · Phi thương mại", 96, 12
    ),
    PhotoUpscaler(
        "nomos2_hq_drct_l", "4× Nomos2 HQ DRCT-L", "Model nặng, chạy rất lâu trên CPU. Nên thử ảnh nhỏ trước.",
        "Ảnh gốc chất lượng cao • kết cấu", "drct.safetensors", "231.3 MiB",
        "1a10632101bb2aca6151301dd811921f1c438ff55159fd579fb576c143477797",
        "https://github.com/Phhofm/models/releases/download/4xNomos2_hq_drct-l/4xNomos2_hq_drct-l.safetensors",
        "https://openmodeldb.info/models/4x-Nomos2-hq-drct-l",
        "Philip Hofmann · CC BY 4.0 · Sơ đồ ONNX chuyển đổi", 64, 8
    )
)
