package com.example.datalocal

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class ManagedDitLora(
    val fileName: String,
    val enabled: Boolean,
    val strength: Float,
    val sizeBytes: Long
)

/** Per-model private storage and validation for imported DiT LoRA adapters. */
class DitLoraRepository(private val modelDir: File) {
    private val loraDir = File(modelDir, "loras")
    private val configFile = File(loraDir, CONFIG_FILE_NAME)

    @Synchronized
    fun list(): List<ManagedDitLora> {
        if (!loraDir.isDirectory) return emptyList()
        val saved = readSavedSettings()
        return loraDir.listFiles().orEmpty()
            .asSequence()
            .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) }
            .filter { isInsideLoraDirectory(it) && it.length() >= MIN_FILE_BYTES }
            .sortedBy { it.name.lowercase() }
            .map { file ->
                val settings = saved.optJSONObject(file.name)
                ManagedDitLora(
                    fileName = file.name,
                    enabled = settings?.optBoolean("enabled", true) ?: true,
                    strength = (settings?.optDouble("strength", 1.0) ?: 1.0)
                        .toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH),
                    sizeBytes = file.length()
                )
            }.toList()
    }

    @Synchronized
    fun loadActive(): List<ManagedDitLora> = list().filter { it.enabled }

    @Synchronized
    fun save(items: List<ManagedDitLora>) {
        if (!loraDir.exists() && !loraDir.mkdirs()) throw IOException("Không tạo được thư mục LoRA của model.")
        val currentFiles = loraDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) }
            .filter { isInsideLoraDirectory(it) }.associateBy { it.name }
        val payload = JSONObject()
        items.distinctBy { it.fileName }.forEach { item ->
            if (currentFiles.containsKey(item.fileName) && isSafeBaseName(item.fileName)) {
                payload.put(item.fileName, JSONObject()
                    .put("enabled", item.enabled)
                    .put("strength", item.strength.coerceIn(MIN_STRENGTH, MAX_STRENGTH).toDouble()))
            }
        }
        val tmp = File(loraDir, CONFIG_FILE_NAME + ".part")
        FileOutputStream(tmp).use { stream ->
            stream.write(payload.toString(2).toByteArray(StandardCharsets.UTF_8))
            stream.fd.sync()
        }
        if (configFile.exists() && !configFile.delete()) {
            tmp.delete()
            throw IOException("Không thay được cấu hình LoRA cũ.")
        }
        if (!tmp.renameTo(configFile)) {
            tmp.delete()
            throw IOException("Không lưu được cấu hình LoRA.")
        }
    }

    @Synchronized
    fun importFromUri(context: Context, uri: Uri): String {
        if (!loraDir.exists() && !loraDir.mkdirs()) throw IOException("Không tạo được thư mục LoRA của model.")
        val destination = uniqueDestination(sanitizeFileName(queryDisplayName(context, uri)))
        val part = File(loraDir, destination.name + ".part")
        try {
            val source = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Không mở được tệp đã chọn.")
            var copied = 0L
            BufferedInputStream(source).use { buffered ->
                BufferedOutputStream(FileOutputStream(part)).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = buffered.read(buffer)
                        if (count < 0) break
                        copied += count
                        if (copied > MAX_FILE_BYTES) throw IOException("LoRA vượt giới hạn 2 GB.")
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                }
            }
            if (copied < MIN_FILE_BYTES) throw IOException("Tệp quá nhỏ để là một LoRA hợp lệ.")
            validateSafetensorsLoraHeader(part)
            if (!part.renameTo(destination)) throw IOException("Không thể lưu LoRA vào bộ nhớ ứng dụng.")
            val updated = list().toMutableList()
            updated += ManagedDitLora(destination.name, true, 1.0f, destination.length())
            save(updated)
            return destination.name
        } catch (error: Exception) {
            part.delete()
            throw error
        }
    }

    @Synchronized
    fun delete(fileName: String) {
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        val target = File(loraDir, fileName)
        if (!isInsideLoraDirectory(target)) throw IllegalArgumentException("Đường dẫn LoRA không hợp lệ.")
        if (target.exists() && !target.delete()) throw IOException("Không xóa được LoRA.")
        save(list())
    }

    private fun readSavedSettings(): JSONObject {
        if (!configFile.isFile) return JSONObject()
        return runCatching { JSONObject(configFile.readText(StandardCharsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "import.safetensors"
    }

    private fun sanitizeFileName(original: String): String {
        val leaf = original.substringAfterLast('/').substringAfterLast('\\')
        val withoutExtension = leaf.substringBeforeLast('.', leaf)
        val cleaned = withoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_', '-').take(100).ifBlank { "imported_lora" }
        return cleaned + ".safetensors"
    }

    private fun uniqueDestination(fileName: String): File {
        val stem = fileName.removeSuffix(".safetensors")
        var candidate = File(loraDir, fileName)
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(loraDir, stem + "_" + suffix + ".safetensors")
            suffix++
        }
        return candidate
    }

    private fun isInsideLoraDirectory(file: File): Boolean {
        return runCatching { file.canonicalFile.parentFile == loraDir.canonicalFile }.getOrDefault(false)
    }

    private fun isSafeBaseName(name: String): Boolean {
        return name.isNotBlank() && name.length <= 120 && name == File(name).name &&
            !name.contains("..") && !name.contains('/') && !name.contains('\\') &&
            name.endsWith(".safetensors", ignoreCase = true)
    }

    private fun validateSafetensorsLoraHeader(file: File) {
        FileInputStream(file).use { input ->
            val prefix = ByteArray(8)
            readFully(input, prefix)
            val headerLength = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN).long
            if (headerLength <= 1L || headerLength > MAX_HEADER_BYTES || headerLength > file.length() - 8L)
                throw IOException("Header safetensors không hợp lệ.")
            val headerBytes = ByteArray(headerLength.toInt())
            readFully(input, headerBytes)
            val header = runCatching { JSONObject(String(headerBytes, StandardCharsets.UTF_8)) }
                .getOrElse { throw IOException("Không đọc được header safetensors.", it) }
            var tensorCount = 0
            val keys = header.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key == "__metadata__" || !key.contains("lora", ignoreCase = true)) continue
                val tensor = header.optJSONObject(key) ?: continue
                if (tensor.has("shape") && tensor.has("data_offsets")) tensorCount++
            }
            if (tensorCount == 0) throw IOException("Không tìm thấy tensor LoRA trong tệp safetensors đã chọn.")
        }
    }

    private fun readFully(input: FileInputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = input.read(target, offset, target.size - offset)
            if (count < 0) throw IOException("Tệp safetensors bị cắt cụt.")
            offset += count
        }
    }

    companion object {
        private const val CONFIG_FILE_NAME = "myai_lora_selection.json"
        private const val MIN_FILE_BYTES = 256L
        private const val MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_HEADER_BYTES = 16L * 1024L * 1024L
        private const val MIN_STRENGTH = 0.0f
        private const val MAX_STRENGTH = 2.0f
    }
}
