package com.example.modelcatalog

import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/**
 * Mirrors upstream Local Dream ModelConfig.read(config.json).
 * Null means the model ZIP has no override. It is not a download manifest
 * and should never be confused with the completeness checks for model weights.
 */
data class LocalDreamModelConfig(
    val steps: Int? = null,
    val cfg: Float? = null,
    val scheduler: String? = null
) {
    companion object {
        private val schedulers = setOf(
            "dpm", "dpm_karras", "dpm_sde", "dpm_sde_karras",
            "euler", "euler_karras", "euler_a", "euler_a_karras", "lcm"
        )

        fun read(modelDir: File): LocalDreamModelConfig? {
            val source = File(modelDir, "config.json")
            if (!source.isFile || source.length() > 64 * 1024L) return null
            return runCatching {
                val json = JSONObject(source.readText())
                val steps = if (json.has("default_steps") && !json.isNull("default_steps")) {
                    json.optDouble("default_steps").takeIf { !it.isNaN() }
                        ?.roundToInt()?.coerceIn(1, 50)
                } else null
                val cfg = if (json.has("default_cfg") && !json.isNull("default_cfg")) {
                    json.optDouble("default_cfg").takeIf { !it.isNaN() }
                        ?.toFloat()?.coerceIn(1.0f, 30.0f)
                } else null
                val scheduler = json.optString("default_scheduler")
                    .takeIf { it in schedulers }
                LocalDreamModelConfig(steps, cfg, scheduler)
            }.getOrNull()
        }
    }
}
