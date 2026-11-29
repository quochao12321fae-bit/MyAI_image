package com.example.ai

/** Pure routing rules. DIRECT does not initialize VLM or request web research. */
enum class ImagePromptRoutingMode { ANALYZE, DIRECT }

data class ImagePromptRoute(
    val runVlm: Boolean,
    val allowAutomaticWebResearch: Boolean,
    val appendDefaultNegativePrompt: Boolean,
    val applyOptionalAppKeywordFilter: Boolean,
    val requireReferenceReview: Boolean
)

object ImagePromptRoutingPolicy {
    fun choose(mode: ImagePromptRoutingMode, hasReferences: Boolean): ImagePromptRoute =
        if (mode == ImagePromptRoutingMode.DIRECT) ImagePromptRoute(
            runVlm = false,
            allowAutomaticWebResearch = false,
            appendDefaultNegativePrompt = false,
            applyOptionalAppKeywordFilter = false,
            requireReferenceReview = hasReferences
        ) else ImagePromptRoute(
            runVlm = true,
            allowAutomaticWebResearch = true,
            appendDefaultNegativePrompt = true,
            applyOptionalAppKeywordFilter = true,
            requireReferenceReview = hasReferences
        )
}
