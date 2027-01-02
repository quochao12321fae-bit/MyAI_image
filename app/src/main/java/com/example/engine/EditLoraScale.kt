package com.example.engine

import com.example.datalocal.DitLoraIdentity
import com.example.datalocal.ManagedDitLora
import com.example.modelcatalog.CustomCheckpoints

internal val editLoraBackends = setOf("qwen21", "klein", "flux3klein", "krea2turbo")

/** Scale only the current edit snapshot. Never mutate saved text-to-image settings. */
internal fun scaledEditLoras(
    modelId: String, active: List<ManagedDitLora>, scale: Float
): List<ManagedDitLora> {
    if (scale == 1f || !scale.isFinite()) return active
    val family = CustomCheckpoints.family(modelId)
    return active.map { item ->
        if (!item.enabled || item.turboStepCount != null ||
            DitLoraIdentity.requiresUnitStrength(family, item.fileName, active)
        ) item else item.copy(strength = (item.strength * scale.coerceIn(.75f, 1.25f)).coerceIn(0f, 2f))
    }
}
