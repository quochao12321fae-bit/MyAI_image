package com.example.engine

import android.content.Context
import com.example.modelcatalog.HardwareProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Catalog and installer for Local Dream's device-specific QNN upscaler contexts.
 * We keep each family in its own directory so users can install multiple models
 * and switch between them without overwriting the active weights.
 */
class LocalDreamUpscalerManager(context: Context) {
    private val appContext = context.applicationContext
    private val modelRoot = File(appContext.filesDir, "models/localdream_upscaler").apply { mkdirs() }
    private val preferences = appContext.getSharedPreferences("myai_upscaler_preferences", Context.MODE_PRIVATE)

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.MINUTES)
        .writeTimeout(2, TimeUnit.MINUTES)
        .followRedirects(true)
        .build()

    data class ModelSpec(
        val id: String,
        val displayName: String,
        val shortDescription: String,
        val bestFor: String,
        val folderName: String,
        val fileName: String,
        val sha256: String,
        val sizeLabel: String,
        val chipsetLabel: String,
        val isCompatible: Boolean,
        val compatibilityMessage: String? = null,
        val downloadUrl: String? = null,
        val runtime: String = "QNN",
        val expectedSizeBytes: Long? = null
    ) {
        val url: String
            get() = downloadUrl ?: "https://huggingface.co/xororz/upscaler/resolve/main/$folderName/$fileName"
    }

    private data class Variant(
        val suffix: String,
        val sha256: String,
        val sizeLabel: String
    )

    private data class Definition(
        val id: String,
        val displayName: String,
        val shortDescription: String,
        val bestFor: String,
        val folderName: String,
        val variants: Map<String, Variant>
    )

    private val definitions = listOf(
        Definition(
            id = ULTRASHARP_ID,
            displayName = "4x UltraSharp V2 Lite",
            shortDescription = "Tăng chi tiết ảnh chụp, vật thể và kết cấu; phù hợp ảnh chân thực.",
            bestFor = "Ảnh chụp • chân dung • phong cảnh • sản phẩm",
            folderName = "4x_UltraSharpV2_Lite",
            variants = mapOf(
                "8gen1" to Variant("8gen1", "b22f3b1606e626e2a8e884a7a7f851b024cd313c503d2a18c1c544c69a3c0608", "23.7 MB"),
                "8gen2" to Variant("8gen2", "7800f35efd8965e045f2f85925a6aa1f6fd95da0b00950036dd94caa9f3b19e9", "23.5 MB"),
                "8gen3" to Variant("8gen3", "7800f35efd8965e045f2f85925a6aa1f6fd95da0b00950036dd94caa9f3b19e9", "23.5 MB"),
                "8gen4" to Variant("8gen4", "7800f35efd8965e045f2f85925a6aa1f6fd95da0b00950036dd94caa9f3b19e9", "23.5 MB"),
                "min" to Variant("min", "c62f31e57e8872f10838fedb3a116d3ed6b9f9a60ba6b9f86e00a986ba52bf17", "21.6 MB")
            )
        ),
        Definition(
            id = ANIME_ID,
            displayName = "RealESRGAN Anime 6B",
            shortDescription = "Làm nét đường viền, nét vẽ và chi tiết minh họa; tối ưu cho phong cách anime.",
            bestFor = "Anime • manga • tranh minh họa • artwork",
            folderName = "realesrgan_x4plus_anime_6b",
            variants = mapOf(
                "8gen1" to Variant("8gen1", "33eaa0c667e4864ff42ac3d5b6ccee426e10c7a4cbf44c398ac3c8f7bb954d0f", "11.3 MB"),
                "8gen2" to Variant("8gen2", "04680cf168adde187b708403ebc1834a0c2b548a6b1e7a44e91d6ead33b16769", "8.35 MB"),
                "8gen3" to Variant("8gen3", "04680cf168adde187b708403ebc1834a0c2b548a6b1e7a44e91d6ead33b16769", "8.35 MB"),
                "8gen4" to Variant("8gen4", "04680cf168adde187b708403ebc1834a0c2b548a6b1e7a44e91d6ead33b16769", "8.35 MB"),
                "min" to Variant("min", "0c0a4189317db6e0a372b4dfeab5de65a3d7b409b95e1eae5edc4a2586a5cd19", "10.5 MB")
            )
        )
    )

    /** Device-compatible catalog for the current handset. Unknown Snapdragon chips use `min`. */
    fun catalogFor(hardware: HardwareProfile): List<ModelSpec> {
        val compatible = hardware.isArm64Supported && hardware.isQualcommSnapdragon
        val chipset = if (compatible) chipsetVariant(hardware.socModel) else "min"
        val label = when (chipset) {
            "8gen1" -> "Snapdragon 8 Gen 1"
            "8gen2" -> "Snapdragon 8 Gen 2"
            "8gen3" -> "Snapdragon 8 Gen 3"
            "8gen4" -> "Snapdragon 8 Gen 4"
            else -> if (compatible) "QNN generic · min" else "Thiết bị chưa hỗ trợ QNN"
        }
        val nomosCompatible = hardware.isArm64Supported
        val nomos = ModelSpec(
            id = NOMOS_DAT_ID,
            displayName = "4xNomos8kDAT",
            shortDescription = "Tái tạo ảnh chụp chân thực, giảm nhiễu nén JPEG và phục hồi chi tiết; kiến trúc DAT.",
            bestFor = "Ảnh chụp • chân dung • phong cảnh • phục hồi JPEG",
            folderName = "4xNomos8kDAT",
            fileName = "4xNomos8kDAT.onnx",
            sha256 = NOMOS_DAT_SHA256,
            sizeLabel = "85.8 MiB",
            chipsetLabel = when {
                !nomosCompatible -> "Thiết bị chưa hỗ trợ ARM64"
                hardware.isQualcommSnapdragon -> "QNN HTP NPU · CPU fallback"
                else -> "ONNX Runtime CPU ARM64"
            },
            isCompatible = nomosCompatible,
            compatibilityMessage = if (nomosCompatible) null else "4xNomos8kDAT yêu cầu Android ARM64.",
            downloadUrl = NOMOS_DAT_URL,
            runtime = "ONNX · QNN HTP / CPU",
            expectedSizeBytes = NOMOS_DAT_SIZE_BYTES
        )
        return listOf(nomos) + definitions.map { definition ->
            val variant = definition.variants.getValue(chipset)
            ModelSpec(
                id = definition.id,
                displayName = definition.displayName,
                shortDescription = definition.shortDescription,
                bestFor = definition.bestFor,
                folderName = definition.folderName,
                fileName = "upscaler_${variant.suffix}.bin",
                sha256 = variant.sha256,
                sizeLabel = variant.sizeLabel,
                chipsetLabel = label,
                isCompatible = compatible,
                compatibilityMessage = if (compatible) null else
                    "Bản model QNN này hiện yêu cầu Android ARM64 và Snapdragon có Hexagon NPU."
            )
        }
    }

    fun selectedModelId(): String = preferences.getString(KEY_SELECTED_MODEL, ULTRASHARP_ID)
        ?.takeIf { id -> id == NOMOS_DAT_ID || definitions.any { it.id == id } } ?: ULTRASHARP_ID

    fun selectModel(modelId: String) {
        require(modelId == NOMOS_DAT_ID || definitions.any { it.id == modelId }) { "Model upscale không có trong danh mục." }
        preferences.edit().putString(KEY_SELECTED_MODEL, modelId).apply()
    }

    /** Backward-compatible entry point used by the existing Gallery upscale action. */
    fun modelSpecFor(hardware: HardwareProfile): ModelSpec = modelSpecFor(hardware, selectedModelId())

    fun modelSpecFor(hardware: HardwareProfile, modelId: String): ModelSpec {
        val spec = catalogFor(hardware).firstOrNull { it.id == modelId }
            ?: throw IllegalArgumentException("Không tìm thấy model upscale: $modelId")
        require(spec.isCompatible) {
            spec.compatibilityMessage ?: "Thiết bị chưa tương thích với model upscale này."
        }
        return spec
    }

    fun isInstalled(hardware: HardwareProfile): Boolean = isInstalled(hardware, selectedModelId())

    fun isInstalled(hardware: HardwareProfile, modelId: String): Boolean = runCatching {
        val spec = modelSpecFor(hardware, modelId)
        val file = modelFile(spec)
        file.isFile && file.length() > 0L && sha256(file).equals(spec.sha256, ignoreCase = true)
    }.getOrDefault(false)

    fun installedFile(spec: ModelSpec): File = modelFile(spec)

    suspend fun ensureInstalled(
        hardware: HardwareProfile,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = ensureInstalled(hardware, selectedModelId(), onProgress)

    suspend fun ensureInstalled(
        hardware: HardwareProfile,
        modelId: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val spec = modelSpecFor(hardware, modelId)
        val destination = modelFile(spec)
        destination.parentFile?.mkdirs()
        if (destination.isFile && destination.length() > 0L &&
            sha256(destination).equals(spec.sha256, ignoreCase = true)
        ) return@withContext destination

        destination.delete()
        val partial = File(destination.parentFile, "${spec.fileName}.part")
        val installing = File(destination.parentFile, "${spec.fileName}.installing")
        partial.delete()
        installing.delete()
        val request = Request.Builder()
            .url(spec.url)
            .header("User-Agent", "MyAI-Android-Upscaler/1.2")
            .header("Accept", "application/octet-stream")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Không tải được ${spec.displayName} (HTTP ${response.code}, host=${response.request.url.host}).")
                }
                val body = response.body ?: throw IllegalStateException("Máy chủ không trả dữ liệu model upscale.")
                val total = body.contentLength()
                if (spec.expectedSizeBytes != null && total >= 0L && total != spec.expectedSizeBytes) {
                    throw SecurityException("Kích thước model từ máy chủ sai: ${total} byte, mong đợi ${spec.expectedSizeBytes} byte.")
                }
                var copied = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partial).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            copied += count
                            onProgress(copied, if (total > 0L) total else spec.expectedSizeBytes ?: -1L)
                        }
                        output.fd.sync()
                    }
                }
                if (total >= 0L && copied != total) {
                    throw IllegalStateException("Tải model chưa đủ dữ liệu: nhận ${copied}/${total} byte.")
                }
            }

            if (!partial.isFile || partial.length() < 1024L) {
                throw IllegalStateException("Tệp model ${spec.displayName} tải về bị thiếu hoặc rỗng.")
            }
            if (spec.expectedSizeBytes != null && partial.length() != spec.expectedSizeBytes) {
                throw SecurityException("Kích thước model sai: ${partial.length()} byte, mong đợi ${spec.expectedSizeBytes} byte.")
            }
            if (!sha256(partial).equals(spec.sha256, ignoreCase = true)) {
                throw SecurityException("SHA-256 của ${spec.displayName} không khớp; đã từ chối cài đặt.")
            }
            // Keep the final path invisible until the complete file is hash-verified.
            if (!partial.renameTo(installing)) {
                partial.copyTo(installing, overwrite = true)
                partial.delete()
            }
            if (!sha256(installing).equals(spec.sha256, ignoreCase = true)) {
                throw SecurityException("Model bị thay đổi khi cài đặt; đã từ chối sử dụng.")
            }
            if (!installing.renameTo(destination)) {
                throw IllegalStateException("Không thể đưa model đã xác minh vào thư mục cài đặt.")
            }
            destination.setReadable(true, true)
            destination
        } catch (error: Exception) {
            partial.delete()
            installing.delete()
            destination.delete()
            throw error
        }
    }

    fun deleteModel(hardware: HardwareProfile, modelId: String): Boolean {
        val spec = modelSpecFor(hardware, modelId)
        val file = modelFile(spec)
        val deleted = !file.exists() || file.delete()
        if (deleted && selectedModelId() == modelId) {
            val fallbackId = definitions.firstOrNull { it.id != modelId }?.id ?: ULTRASHARP_ID
            selectModel(fallbackId)
        }
        return deleted
    }

    private fun modelFile(spec: ModelSpec): File {
        val destination = File(File(modelRoot, spec.id), spec.fileName)
        // Migrate the first UltraSharp file created by the earlier one-model patch
        // instead of downloading it again. Never migrate a file whose hash differs.
        if (spec.id == ULTRASHARP_ID && !destination.exists()) {
            val legacy = File(modelRoot, spec.fileName)
            if (legacy.isFile && runCatching { sha256(legacy).equals(spec.sha256, ignoreCase = true) }.getOrDefault(false)) {
                destination.parentFile?.mkdirs()
                if (!legacy.renameTo(destination)) {
                    legacy.copyTo(destination, overwrite = true)
                    legacy.delete()
                }
            }
        }
        return destination
    }

    private fun chipsetVariant(socModel: String): String {
        val soc = socModel.trim().uppercase()
        return when {
            soc.startsWith("SM8750") -> "8gen4"
            soc.startsWith("SM8650") || soc.startsWith("SM8635") -> "8gen3"
            soc.startsWith("SM8550") || soc.startsWith("QCS8550") || soc.startsWith("QCM8550") -> "8gen2"
            soc.startsWith("SM8450") || soc.startsWith("SM8475") -> "8gen1"
            else -> "min"
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val ULTRASHARP_ID = "ultrasharp_v2_lite"
        const val ANIME_ID = "realesrgan_anime_6b"
        const val NOMOS_DAT_ID = "4x_nomos8kdat"
        const val NOMOS_DAT_SHA256 = "e5c10de92a14544764ca4e4dc0269f7de3cd2e4975b1d149ad687fd195eb9de1"
        const val NOMOS_DAT_SIZE_BYTES = 89_983_270L
        // Immutable Hugging Face mirror, independently verified against the OpenModelDB SHA-256.
        const val NOMOS_DAT_URL = "https://huggingface.co/notaneimu/onnx-image-models/resolve/4cd6fa6bf614d37d00350c6cac174897582ed4bc/4xNomos8kDAT.onnx"
        private const val KEY_SELECTED_MODEL = "selected_upscaler_model_id"
    }
}
