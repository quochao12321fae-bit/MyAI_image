package com.example.datalocal

import java.io.IOException
import org.json.JSONObject

/** Reverse index of SDXL checkpoint names. Keep Kohya weights unchanged for sd.cpp. */
internal object CyberXlTensorMap {
    private const val UNET = "model.diffusion_model."
    private const val CLIP_L = "conditioner.embedders.0.transformer."
    private const val CLIP_G = "conditioner.embedders.1.model.transformer.resblocks."
    private val output = Regex("""output_blocks\.(\d+)\.1\.(.+)""")
    private val projection = Regex("""(lora_te2_text_model_encoder_layers_\d+_self_attn_)[qkv]_proj""")

    fun targets(base: JSONObject): Map<String, List<Int>> = buildMap {
        fun register(module: String, shape: List<Int>) {
            val key = module.replace('.', '_')
            if (put(key, shape) != null) throw IOException("Trùng đích SDXL · $key")
        }
        for (name in base.keys()) {
            if (!name.endsWith(".weight") && !name.endsWith(".in_proj_weight")) continue
            val dims = base.getJSONObject(name).getJSONArray("shape")
            if (dims.length() != 2) continue
            val shape = listOf(dims.getInt(0), dims.getInt(1))
            val stem = name.removeSuffix(".weight")
            when {
                stem.startsWith(UNET) -> {
                    val path = stem.removePrefix(UNET)
                    register("lora_unet_$path", shape)
                    // Filter_Nude uses Diffusers up_blocks rather than CompVis output_blocks.
                    output.matchEntire(path)?.let {
                        val n = it.groupValues[1].toInt()
                        register("lora_unet_up_blocks.${n / 3}.attentions.${n % 3}.${it.groupValues[2]}", shape)
                    }
                }
                stem.startsWith(CLIP_L) -> register("lora_te1_" + stem.removePrefix(CLIP_L), shape)
                stem.startsWith(CLIP_G) -> {
                    val layer = stem.removePrefix(CLIP_G)
                    val prefix = "lora_te2_text_model_encoder_layers_" + layer.substringBefore('.') + "_"
                    when (layer.substringAfter('.')) {
                        "mlp.c_fc" -> register(prefix + "mlp_fc1", shape)
                        "mlp.c_proj" -> register(prefix + "mlp_fc2", shape)
                        "attn.out_proj" -> register(prefix + "self_attn_out_proj", shape)
                        "attn.in_proj_weight" -> {
                            // sd.cpp preprocess_lora_tensors concatenates the three outputs in Q,K,V order.
                            if (shape[0] != 3 * shape[1]) throw IOException("Sai kích thước QKV CLIP-G")
                            for (part in "qkv") register(prefix + "self_attn_${part}_proj", listOf(shape[1], shape[1]))
                        }
                    }
                }
            }
        }
    }

    fun validate(header: JSONObject, targets: Map<String, List<Int>>?): Int {
        val stems = mutableSetOf<String>()
        for (key in header.keys()) {
            if (key == "__metadata__") continue
            val suffix = when {
                key.endsWith(".lora_down.weight") -> ".lora_down.weight"
                key.endsWith(".lora_up.weight") -> ".lora_up.weight"
                key.endsWith(".alpha") -> ".alpha"
                else -> throw IOException("Tensor SDXL chưa hỗ trợ · $key")
            }
            val tensor = header.getJSONObject(key)
            val shape = tensor.getJSONArray("shape")
            if (!(key.startsWith("lora_unet_") || key.startsWith("lora_te1_") || key.startsWith("lora_te2_")) ||
                tensor.getString("dtype") !in setOf("F16", "BF16", "F32") ||
                (if (suffix == ".alpha") shape.length() > 1 || shape.length() == 1 && shape.getInt(0) != 1
                 else shape.length() != 2 || shape.getInt(0) <= 0 || shape.getInt(1) <= 0)
            ) throw IOException("Tensor SDXL không hợp lệ · $key")
            stems.add(key.removeSuffix(suffix))
        }
        if (stems.isEmpty()) throw IOException("Không có tensor LoRA SDXL")
        for (stem in stems) {
            val down = header.optJSONObject("$stem.lora_down.weight")?.getJSONArray("shape")
            val up = header.optJSONObject("$stem.lora_up.weight")?.getJSONArray("shape")
            if (down == null || up == null || down.getInt(0) != up.getInt(1))
                throw IOException("Cặp tensor SDXL không khớp · $stem")
            if (targets != null && targets[stem] != listOf(up.getInt(0), down.getInt(1)))
                throw IOException("Không khớp checkpoint CyberRealistic XL · $stem")
            projection.matchEntire(stem)?.let {
                val prefix = it.groupValues[1]
                if ("qkv".any { part -> "${prefix}${part}_proj" !in stems })
                    throw IOException("Thiếu Q/K/V CLIP-G · $stem")
            }
        }
        return stems.size
    }
}
