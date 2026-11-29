package com.example.datalocal

import android.content.Context
import org.json.JSONObject

/**
 * User-authorized learning from feedback, stored ONLY on the device.
 * This changes local model ordering; it NEVER trains network weights or claims semantic scoring.
 * One vote per generated image ID; modifying a vote replaces it instead of double-counting.
 */
class ExplicitImageFeedback(context: Context) {
    private val preferences = context.getSharedPreferences("myai_user_image_feedback_v1", Context.MODE_PRIVATE)

    @Synchronized fun rate(imageId: Long, modelId: String, accurate: Boolean) {
        if (imageId <= 0L || modelId.isBlank()) return
        val entry = JSONObject()
            .put("model", modelId)
            .put("accurate", accurate)
        preferences.edit().putString("image:$imageId", entry.toString()).apply()
    }

    @Synchronized fun rating(imageId: Long): Boolean? = preferences.getString("image:$imageId", null)
        ?.let { runCatching { JSONObject(it).getBoolean("accurate") }.getOrNull() }

    @Synchronized fun score(modelId: String): Int {
        return preferences.all.entries.count { (key, value) ->
            key.startsWith("image:") && runCatching {
                val item = JSONObject(value as String)
                item.getString("model") == modelId && item.getBoolean("accurate")
            }.getOrDefault(false)
        } - preferences.all.entries.count { (key, value) ->
            key.startsWith("image:") && runCatching {
                val item = JSONObject(value as String)
                item.getString("model") == modelId && !item.getBoolean("accurate")
            }.getOrDefault(false)
        }
    }

    @Synchronized fun delete(imageId: Long) {
        preferences.edit().remove("image:$imageId").apply()
    }

    @Synchronized fun clearAll() = preferences.edit().clear().apply()
}
