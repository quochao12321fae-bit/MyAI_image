package com.example.datalocal

import java.io.IOException
import org.json.JSONObject

/** Reverse the SD 1.x CompVis block numbering to the Kohya keys read by sd.cpp.
 * Keep original weights intact, including alpha, for the native runtime and SHA checks. */
internal object AbsoluteTensorMap {
    private val input = Regex("""input_blocks\.(\d+)\.1\.(.+)""")
    private val output = Regex("""output_blocks\.(\d+)\.1\.(.+)""")
    private const val DOWN = ".lora_down.weight"
    private const val UP = ".lora_up.weight"

    private fun module(name: String): String? {
        if (!name.endsWith(".weight")) return null
        val stem = name.removeSuffix(".weight")
        val clip = "cond_stage_model.transformer."
        if (stem.startsWith(clip + "text_model.encoder.layers.")) {
            return "lora_te_" + stem.removePrefix(clip).replace('.', '_')
        }
        if (!stem.startsWith("model.diffusion_model.")) return null
        val path = stem.removePrefix("model.diffusion_model.")
        val block = input.matchEntire(path)?.let {
            val n = it.groupValues[1].toInt()
            if (n !in 1..8 || n % 3 == 0) return null
            "down_blocks.${n / 3}.attentions.${(n - 1) % 3}.${it.groupValues[2]}"
        } ?: output.matchEntire(path)?.let {
            val n = it.groupValues[1].toInt()
            if (n !in 3..11) return null
            "up_blocks.${n / 3}.attentions.${n % 3}.${it.groupValues[2]}"
        } ?: if (path.startsWith("middle_block.1.")) {
            "mid_block.attentions.0." + path.removePrefix("middle_block.1.")
        } else return null
        return "lora_unet_" + block.replace('.', '_')
    }

    private fun dimensions(tensor: JSONObject): List<Int> {
        val shape = tensor.getJSONArray("shape")
        return List(shape.length()) { shape.getInt(it) }
    }

    fun targets(base: JSONObject): Map<String, List<Int>> = buildMap {
        for (name in base.keys()) {
            val key = module(name) ?: continue
            val shape = dimensions(base.getJSONObject(name))
            if (shape.size == 2 || shape.size == 4 && shape.drop(2) == listOf(1, 1)) {
                if (put(key, shape) != null) throw IOException("Trùng đích SD 1.5 · $key")
            }
        }
    }

    fun validate(header: JSONObject, targets: Map<String, List<Int>>?): Int {
        val stems = mutableSetOf<String>()
        for (key in header.keys()) {
            if (key == "__metadata__") continue
            val suffix = when {
                key.endsWith(DOWN) -> DOWN
                key.endsWith(UP) -> UP
                key.endsWith(".alpha") -> ".alpha"
                else -> throw IOException("Tensor không hỗ trợ trên Absolute Reality · $key")
            }
            val stem = key.removeSuffix(suffix)
            val tensor = header.getJSONObject(key)
            if (!(stem.startsWith("lora_te_") || stem.startsWith("lora_unet_")) ||
                tensor.getString("dtype") !in setOf("F16", "BF16", "F32") ||
                suffix == ".alpha" && dimensions(tensor).let { it.isNotEmpty() && it != listOf(1) }
            ) throw IOException("Tensor SD 1.5 không hợp lệ · $key")
            stems.add(stem)
        }
        if (stems.isEmpty()) throw IOException("Không tìm thấy cặp tensor LoRA SD 1.5.")
        for (stem in stems) {
            fun factor(suffix: String): List<Int> {
                val value = header.optJSONObject(stem + suffix) ?: throw IOException("Thiếu $stem$suffix")
                val shape = dimensions(value)
                if (shape.any { it <= 0 } || !(shape.size == 2 || shape.size == 4 && shape.drop(2) == listOf(1, 1)))
                    throw IOException("Sai kích thước SD 1.5 · $stem$suffix")
                return shape
            }
            val a = factor(DOWN)
            val b = factor(UP)
            if (a[0] != b[1]) throw IOException("Rank LoRA không khớp · $stem")
            if (targets != null) {
                val weight = targets[stem] ?: throw IOException("Không có đích trong Absolute Reality · $stem")
                if (weight[0] != b[0] || weight[1] != a[1] || a.size != weight.size || b.size != weight.size)
                    throw IOException("Kích thước khác checkpoint Absolute Reality · $stem")
            }
        }
        return stems.size
    }
}
