package com.example.datalocal

/**
 * Stable identity for curated adapters whose download filenames differ from
 * the canonical name used by MyAI's model rules and native runtime.
 *
 * This deliberately recognizes only known aliases; it does not infer a
 * model architecture from an arbitrary filename.
 */
internal object DitLoraIdentity {
    const val F23G_FILE = "nsfw_qwen_21.safetensors"

    fun canonicalF23gFileName(fileName: String): String? {
        val leaf = fileName.substringAfterLast('/').substringAfterLast('\\')
            .lowercase(java.util.Locale.ROOT)
        val duplicateBase = Regex("""^(.*)_([1-9][0-9]*)\\.safetensors$""")
            .matchEntire(leaf)?.groupValues?.get(1)?.plus(".safetensors")
        val candidate = duplicateBase ?: leaf
        return when (candidate) {
            F23G_FILE,
            "nsfw_qwen_lora.safetensors",
            "nsfw-qwen-lora.safetensors" -> F23G_FILE
            else -> null
        }
    }

    fun isF23g(fileName: String): Boolean = canonicalF23gFileName(fileName) != null
}
