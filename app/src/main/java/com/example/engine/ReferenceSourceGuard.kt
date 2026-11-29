package com.example.engine

import java.io.File
import java.security.MessageDigest

/** Guards the exact image files reviewed by the user, preventing silent reference substitution. */
object ReferenceSourceGuard {
    data class Input(val absolutePath: String, val sizeBytes: Long, val sha256: String)

    fun snapshotInputs(paths: List<String>): List<Input> = snapshot(paths)

    fun snapshot(paths: List<String>): List<Input> = paths.map { path ->
        val file = File(path).canonicalFile
        require(file.isFile && file.length() > 0) { "Ảnh tham khảo không tồn tại hoặc rỗng: ${file.name}" }
        require(file.length() <= 80L * 1024 * 1024) { "Ảnh tham khảo vượt 80 MB: ${file.name}" }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        Input(file.absolutePath, file.length(), digest.digest().joinToString("") { "%02x".format(it) })
    }

    fun unchanged(before: List<Input>, currentPaths: List<String>): Boolean {
        if (before.size != currentPaths.size) return false
        return runCatching { before == snapshot(currentPaths) }.getOrDefault(false)
    }

    fun verifyUnchanged(before: List<Input>, outputFile: File? = null): Result<Unit> = runCatching {
        if (outputFile != null) {
            val outCanonical = outputFile.canonicalPath
            for (item in before) {
                require(File(item.absolutePath).canonicalPath != outCanonical) {
                    "Tệp đầu ra trùng đường dẫn với tệp tham khảo gốc: $outCanonical"
                }
            }
        }
        val currentPaths = before.map { it.absolutePath }
        require(unchanged(before, currentPaths)) {
            "SHA-256 hoặc kích thước của ảnh tham khảo gốc đã bị thay đổi."
        }
    }
}

