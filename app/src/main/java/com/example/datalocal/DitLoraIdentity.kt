package com.example.datalocal

/**
 * Stable identity for curated adapters whose download filenames differ from
 * the canonical name used by MyAI's model rules and native runtime.
 *
 * Only known F23G aliases are recognized; arbitrary Qwen filenames are not
 * promoted to a compatible adapter based on a naming guess.
 */
internal object DitLoraIdentity {
    const val F23G_FILE = "nsfw_qwen_21.safetensors"

    private val f23gAliases = setOf(
        F23G_FILE,
        "nsfw_qwen_lora.safetensors",
        "nsfw-qwen-lora.safetensors"
    )

    fun canonicalF23gFileName(fileName: String): String? {
        val leaf = fileName.substringAfterLast('/').substringAfterLast('\\')
            .lowercase(java.util.Locale.ROOT)
        if (leaf in f23gAliases) return F23G_FILE

        val duplicateBase = Regex("""^(.*)_([1-9][0-9]*)\.safetensors$""")
            .matchEntire(leaf)?.groupValues?.get(1)?.plus(".safetensors")
        return if (duplicateBase != null && duplicateBase in f23gAliases) F23G_FILE else null
    }

    fun isF23g(fileName: String): Boolean = canonicalF23gFileName(fileName) != null
}
