package com.example.modelcatalog

internal data class IllustrationQuality(val mode: String, val steps: Int, val cfg: Float, val sampler: String)

internal fun illustrationPresets(id: String): List<IllustrationQuality> = when (id) {
    ModelCatalogRegistry.ID_ILLUSTRIOUS_V16, ModelCatalogRegistry.ID_ILLUSTRIOUS_V17 -> listOf(
        IllustrationQuality("Nhanh", 14, 6f, "dpm"),
        IllustrationQuality("Cân bằng", 20, 7f, "dpm"),
        IllustrationQuality("Chi tiết", 30, 6f, "dpm_karras")
    )
    ModelCatalogRegistry.ID_ILLUSTRIOUS_V16_DMD2 -> listOf(
        IllustrationQuality("Nhanh", 4, 1f, "lcm"),
        IllustrationQuality("Cân bằng", 6, 1f, "lcm"),
        IllustrationQuality("Chi tiết", 8, 1f, "lcm")
    )
    else -> emptyList()
}
