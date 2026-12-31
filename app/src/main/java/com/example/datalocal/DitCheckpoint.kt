package com.example.datalocal

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import org.json.JSONObject

/** Read tensor descriptors only. Never load the diffusion weights into the JVM. */
internal class DitCheckpoint(
    private val directory: File,
    private val selectVariant: (String) -> String? = { id ->
        com.example.modelcatalog.ModelCatalogRegistry.findById(id)?.requiredWeightFiles
            ?.singleOrNull { it.fileName in variants }?.fileName
    }
) {
    private companion object {
        val variants = setOf("dit.safetensors", "dit-convrot.safetensors", "dit.gguf")
    }

    private var stamp: Triple<String, Long, Long>? = null
    private var shapes = emptyMap<String, Pair<Long, Long>>()

    @Synchronized
    fun matrices(): Map<String, Pair<Long, Long>> {
        val files = variants.map { File(directory, it) }.filter { it.isFile }
        if (files.isEmpty()) return emptyMap()
        val file = files.singleOrNull() ?: run {
            val selected = selectVariant(directory.name)
            files.singleOrNull { it.name == selected }
                ?: throw IOException("Không xác định được checkpoint DiT đang dùng.")
        }
        val key = Triple(file.name, file.length(), file.lastModified())
        if (stamp != key) {
            shapes = DataInputStream(file.inputStream().buffered()).use {
                if (file.extension == "gguf") readGguf(it) else readSafe(it, file)
            }
            stamp = key
        }
        return shapes
    }

    private fun DataInputStream.intLE() = Integer.reverseBytes(readInt())
    private fun DataInputStream.longLE() = java.lang.Long.reverseBytes(readLong())
    private fun Long.bound(max: Int): Int {
        if (this !in 0L..max.toLong()) throw IOException("Kích thước header DiT không hợp lệ.")
        return toInt()
    }

    private fun String.key() = removePrefix("model.diffusion_model.").removePrefix("diffusion_model.")
        .removePrefix("transformer.").removeSuffix(".weight")

    private fun readSafe(input: DataInputStream, file: File) = buildMap {
        val bytes = ByteArray(input.longLE().bound(32 * 1024 * 1024))
        input.readFully(bytes)
        val header = JSONObject(String(bytes, Charsets.UTF_8))
        // The native W4 Linear runner exposes two logical input columns per I8 byte.
        // Only unpack layers explicitly marked W4, leaving ordinary I8 and BF16 alone.
        val quantization = header.optJSONObject("__metadata__")?.optString("_quantization_metadata")
        val family = com.example.modelcatalog.CustomCheckpoints.family(directory.name)
        val qwen = family == "qwen_image_2_1" || family == "qwen_image_2_1_turbo"
        val packedLayers = if ((qwen || family in setOf("z_image_turbo", KreaLoras.MODEL)) &&
            !quantization.isNullOrBlank()) {
            JSONObject(quantization).optJSONObject("layers")
        } else null
        // Some ConvRot exports carry each layer's format in a tiny U8 JSON tensor.
        // Read those descriptors directly, without streaming the intervening weights.
        val formats = mutableMapOf<String, String>()
        if (directory.name == "cp_aisha_turbo_int4" && packedLayers == null) {
            val start = 8L + bytes.size
            java.io.RandomAccessFile(file, "r").use { data ->
                for (name in header.keys()) {
                    if (!name.endsWith(".comfy_quant")) continue
                    val offsets = header.getJSONObject(name).getJSONArray("data_offsets")
                    val begin = offsets.getLong(0)
                    val end = offsets.getLong(1)
                    if (begin < 0 || end > data.length() - start || end <= begin || end - begin > 65536)
                        throw IOException("Vị trí dữ liệu lượng tử hóa không hợp lệ: $name")
                    data.seek(start + begin)
                    val raw = ByteArray((end - begin).toInt())
                    data.readFully(raw)
                    formats[name.removeSuffix(".comfy_quant").key()] =
                        JSONObject(String(raw, Charsets.UTF_8)).optString("format")
                }
            }
        }
        for (name in header.keys()) {
            // Unsloth FP8 exposes the logical matrix as _weight_qdata.
            val fp8 = qwen && name.endsWith("._weight_qdata")
            if (!fp8 && !name.endsWith(".weight")) continue
            val tensor = header.optJSONObject(name) ?: continue
            val dims = tensor.optJSONArray("shape") ?: continue
            if (dims.length() != 2) continue
            val key = name.removeSuffix("._weight_qdata").key()
            val w4 = tensor.optString("dtype") == "I8" &&
                (formats[key] ?: packedLayers?.optJSONObject(key)?.optString("format")) == "convrot_w4a4"
            put(key, dims.getLong(0) to (dims.getLong(1) * if (w4) 2L else 1L))
        }
    }

    private fun DataInputStream.skipExact(count: Int) {
        if (skipBytes(count) != count) throw IOException("Header GGUF bị cắt.")
    }

    private fun DataInputStream.skipValue(type: Int, array: Boolean = false) {
        when (type) {
            0, 1, 7 -> skipExact(1)
            2, 3 -> skipExact(2)
            4, 5, 6 -> skipExact(4)
            10, 11, 12 -> skipExact(8)
            8 -> skipExact(longLE().bound(32 * 1024 * 1024))
            9 -> {
                if (array) throw IOException("GGUF có mảng lồng nhau.")
                val item = intLE()
                repeat(longLE().bound(1_000_000)) { skipValue(item, true) }
            }
            else -> throw IOException("Kiểu GGUF không hợp lệ.")
        }
    }

    private fun readGguf(input: DataInputStream) = with(input) {
        if (readInt() != 0x47475546 || intLE() !in 2..3) throw IOException("GGUF không được hỗ trợ.")
        val tensors = longLE().bound(100_000)
        repeat(longLE().bound(100_000)) {
            skipValue(8)
            skipValue(intLE())
        }
        buildMap {
            repeat(tensors) {
                val bytes = ByteArray(longLE().bound(1024))
                readFully(bytes)
                val name = String(bytes, Charsets.UTF_8)
                val dims = LongArray(intLE().toLong().bound(4)) { longLE() }
                skipExact(12) // type and data offset
                // GGUF squeezes the single output of Krea's text projection.
                if (com.example.modelcatalog.CustomCheckpoints.family(directory.name) == KreaLoras.MODEL && dims.size == 1 &&
                    name.endsWith(".weight") && name.key() == "txtfusion.projector") {
                    put(name.key(), 1L to dims[0])
                }
                if (dims.size == 2 && name.endsWith(".weight")) put(name.key(), dims[1] to dims[0])
            }
        }
    }
}
