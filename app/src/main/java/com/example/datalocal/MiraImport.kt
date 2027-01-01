package com.example.datalocal

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

internal object MiraImport {
    private const val SIZE = 1023475128L
    private const val SHA = "a1f692d0a42bbf85bc1bfe6b6290ce0c283e6909e12a4526ffe9e1f3017f36f3"

    // The published ZIP starts with the weights. Never extract user-supplied paths.
    fun copy(source: InputStream, part: File, zip: Boolean, limit: Long): Boolean {
        val input = source.buffered(131072)
        val stream = if (zip) ZipInputStream(input) else input
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        stream.use {
            if (it is ZipInputStream && it.nextEntry?.name?.endsWith(".safetensors", true) != true)
                throw IOException("Hãy chọn gói ZIP Mira + Omni gốc.")
            val buffer = ByteArray(131072)
            part.outputStream().buffered(131072).use { out ->
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    count += n
                    if (count > limit || (zip && count > SIZE)) throw IOException("LoRA vượt dung lượng cho phép.")
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
            }
        }
        val matches = count == SIZE && digest.digest().joinToString("") { "%02x".format(it) } == SHA
        if (zip && !matches) throw IOException("ZIP không chứa đúng trọng số Mira + Omni v0.2.")
        return matches
    }
}
