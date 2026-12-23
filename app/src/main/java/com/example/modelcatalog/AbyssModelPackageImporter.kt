package com.example.modelcatalog

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class AbyssImportedPackageResult(
    val packageId: String,
    val directory: File,
    val importedFiles: List<File>,
    val recognizedComponents: Map<ModelComponentSlot, List<File>>,
    val unclassifiedFiles: List<File>,
    val message: String
)

/**
 * Imports user-selected model files into an isolated staging package.
 * It does not overwrite an installed model or activate runtime components.
 */
object AbyssModelPackageImporter {
    private const val MAX_FILE_BYTES = 24L * 1024L * 1024L * 1024L
    private const val MAX_ARCHIVE_ENTRIES = 4096

    fun importUris(context: Context, uris: List<Uri>): Result<AbyssImportedPackageResult> = runCatching {
        require(uris.isNotEmpty()) { "Chưa chọn tệp model nào." }
        val packageId = "package_" + System.currentTimeMillis()
        val root = File(context.filesDir, "abyss/imported_packages/" + packageId)
        check(root.mkdirs() || root.isDirectory) { "Không tạo được thư mục nhập model." }
        val copied = mutableListOf<File>()
        try {
            uris.forEachIndexed { index, uri ->
                val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    ?.takeIf { it.isNotBlank() } ?: ("import_" + index + ".bin")
                val safeName = displayName.substringAfterLast("/").substringAfterLast("\\")
                    .replace(Regex("[^A-Za-z0-9._-]"), "_").take(160).ifBlank { "import_" + index + ".bin" }
                val sourceDir = File(root, "source_%03d".format(index))
                check(sourceDir.mkdirs() || sourceDir.isDirectory) { "Không tạo được thư mục tệp nguồn." }
                val target = File(sourceDir, safeName)
                var total = 0L
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().buffered().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_FILE_BYTES) { "Tệp " + safeName + " vượt giới hạn 24 GiB." }
                            output.write(buffer, 0, count)
                        }
                    }
                } ?: error("Không mở được tệp " + safeName + ".")
                require(total > 0L) { "Tệp " + safeName + " rỗng." }
                copied += target
            }
            val expanded = mutableListOf<File>()
            copied.forEach { file ->
                if (isZip(file)) {
                    val destination = File(root, file.nameWithoutExtension + "_contents")
                    check(destination.mkdirs() || destination.isDirectory) { "Không tạo được thư mục giải nén." }
                    unzipSafely(file, destination)
                    destination.walkTopDown().filter { it.isFile }.forEach { expanded += it }
                } else expanded += file
            }
            val recognized = linkedMapOf<ModelComponentSlot, MutableList<File>>()
            val unclassified = mutableListOf<File>()
            expanded.forEach { file ->
                val slot = classify(file)
                if (slot == null) unclassified += file else recognized.getOrPut(slot) { mutableListOf() }.add(file)
            }
            val manifest = JSONObject().apply {
                put("packageId", packageId)
                put("createdAt", System.currentTimeMillis())
                put("files", JSONArray().apply {
                    expanded.forEach { f ->
                        put(JSONObject().apply {
                            put("name", f.name)
                            put("relativePath", f.relativeTo(root).path)
                            put("bytes", f.length())
                            put("sha256", sha256(f))
                            put("slot", classify(f)?.name ?: JSONObject.NULL)
                        })
                    }
                })
            }
            File(root, "abyss-package.json").writeText(manifest.toString(2), Charsets.UTF_8)
            val summary = recognized.entries.joinToString { (slot, files) -> slot.label + ": " + files.size }
                .ifBlank { "Chưa nhận diện được thành phần chuẩn theo tên file." }
            AbyssImportedPackageResult(
                packageId, root, expanded, recognized, unclassified,
                "Đã nhập " + expanded.size + " tệp vào vùng thử nghiệm ABYSS. " + summary +
                    " File gốc và model đang cài đặt không bị thay đổi."
            )
        } catch (error: Throwable) {
            root.deleteRecursively()
            throw error
        }
    }

    private fun classify(file: File): ModelComponentSlot? {
        val byName = when (file.name.lowercase()) {
            "dit.safetensors", "dit-convrot.safetensors", "dit.gguf", "unet.mnn", "unet.bin" -> ModelComponentSlot.DIFFUSION_CORE
            "llm.gguf", "clip.mnn", "clip.bin", "clip_v2.mnn" -> ModelComponentSlot.TEXT_ENCODER_PRIMARY
            "llm_vision.gguf" -> ModelComponentSlot.VISION_ENCODER
            "clip_2.mnn" -> ModelComponentSlot.TEXT_ENCODER_SECONDARY
            "vae.safetensors" -> ModelComponentSlot.VAE
            "vae_encoder.mnn", "vae_encoder.bin" -> ModelComponentSlot.VAE_ENCODER
            "vae_decoder.mnn", "vae_decoder.bin" -> ModelComponentSlot.VAE_DECODER
            "tokenizer.json" -> ModelComponentSlot.TOKENIZER_CONFIG
            "pos_emb.bin" -> ModelComponentSlot.POSITION_EMBEDDINGS_PRIMARY
            "pos_emb_2.bin" -> ModelComponentSlot.POSITION_EMBEDDINGS_SECONDARY
            "token_emb.bin" -> ModelComponentSlot.TOKEN_EMBEDDINGS_PRIMARY
            "token_emb_2.bin" -> ModelComponentSlot.TOKEN_EMBEDDINGS_SECONDARY
            else -> null
        }
        if (byName != null) return byName
        if (!file.extension.equals("safetensors", ignoreCase = true)) return null
        return runCatching {
            java.io.RandomAccessFile(file, "r").use { raf ->
                require(raf.length() >= 10L)
                val prefix = ByteArray(8)
                raf.readFully(prefix)
                val headerSize = java.nio.ByteBuffer.wrap(prefix)
                    .order(java.nio.ByteOrder.LITTLE_ENDIAN).long
                require(headerSize in 2L..(64L * 1024L * 1024L) && 8L + headerSize < raf.length())
                val header = ByteArray(headerSize.toInt())
                raf.readFully(header)
                val json = JSONObject(String(header, Charsets.UTF_8))
                val keys = json.keys().asSequence().toList()
                val lower = keys.map { it.lowercase() }
                val isTransformer = lower.any { key ->
                    key.contains("transformer_blocks") || key.contains("double_blocks") ||
                        key.contains("single_blocks") || key.contains("joint_blocks") ||
                        key.contains("x_embedder") || key.contains("img_in") ||
                        key.contains("context_embedder") || key.contains("time_text_embed")
                }
                val isVae = lower.any { key ->
                    key.startsWith("encoder.") || key.startsWith("decoder.") ||
                        key.contains("quant_conv") || key.contains("post_quant_conv")
                }
                when {
                    isTransformer -> ModelComponentSlot.DIFFUSION_CORE
                    isVae -> ModelComponentSlot.VAE
                    else -> null
                }
            }
        }.getOrNull()
    }

    private fun isZip(file: File): Boolean = file.inputStream().use { it.read() == 0x50 && it.read() == 0x4b }

    private fun unzipSafely(zip: File, destination: File) {
        var entries = 0
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                entries++
                require(entries <= MAX_ARCHIVE_ENTRIES) { "ZIP vượt giới hạn " + MAX_ARCHIVE_ENTRIES + " mục." }
                val relative = entry.name.replace('\\', '/')
                require(relative.isNotBlank() && !relative.startsWith("/") &&
                    relative.split("/").none { it == ".." || it.isBlank() }) {
                    "ZIP chứa đường dẫn không an toàn: " + entry.name
                }
                val output = File(destination, relative).canonicalFile
                require(output.path.startsWith(destination.canonicalPath + File.separator)) {
                    "ZIP chứa đường dẫn thoát khỏi thư mục nhập."
                }
                if (entry.isDirectory) output.mkdirs() else {
                    output.parentFile?.mkdirs()
                    output.outputStream().buffered().use { target -> input.copyTo(target) }
                }
                input.closeEntry()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
