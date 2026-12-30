package com.example.datalocal

import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.CustomCheckpoints
import java.io.File
import java.io.IOException
import java.nio.file.Files

// Only immutable, checksum-pinned sidecars can be shared. A hard link keeps the
// other installation intact when either model directory is removed.
internal object CheckpointReuse {
    fun prepare(root: File, spec: AiModelSpec, digest: (File) -> String): Long {
        if (!CustomCheckpoints.contains(spec.id)) return spec.downloadSizeBytes
        val dir = File(root, spec.id).apply { mkdirs() }
        val family = CustomCheckpoints.family(spec.id)
        // Qwen Base, Turbo and Omni use the same auxiliary files. Never share
        // transformers or adapter settings. The exact digest below is authoritative.
        val sources = (listOf(family) + com.example.modelcatalog.ModelCatalogRegistry.allModels
            .filter { it.id != spec.id && (CustomCheckpoints.family(it.id) == family ||
                (spec.localDreamBackendType == "qwen21" && it.localDreamBackendType == "qwen21")) }
            .map { it.id }).distinct()
        var remaining = spec.downloadSizeBytes
        for (weight in spec.requiredWeightFiles) {
            val name = weight.fileName
            val sha = weight.expectedSha256 ?: continue
            val dest = File(dir, name)
            fun matches(file: File) = file.isFile && file.length() == weight.minValidSizeBytes &&
                !Files.isSymbolicLink(file.toPath()) && digest(file).equals(sha, ignoreCase = true)
            if (matches(dest)) {
                remaining -= dest.length()
                continue
            }
            if (name !in setOf("llm.gguf", "llm_vision.gguf", "vae.safetensors", "tokenizer.json")) continue
            val src = sources.asSequence().map { File(File(root, it), name) }
                .firstOrNull { matches(it) } ?: continue
            if (dest.exists() && !dest.delete()) throw IOException("Không thể thay tệp lỗi $name")
            try {
                Files.createLink(dest.toPath(), src.toPath())
            } catch (_: IOException) {
                if (!src.isFile) continue
                src.copyTo(dest)
            } catch (_: UnsupportedOperationException) {
                src.copyTo(dest)
            }
            remaining -= weight.minValidSizeBytes
        }
        return remaining
    }
}
