package com.example.engine

import android.content.Context
import com.example.modelcatalog.HardwareProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Catalog and installer for Local Dream's QNN and CPU upscalers.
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
        val source: String? = null,
        val download: String? = null
    ) {
        val url: String
            get() = download ?: if (id == REAL_ESRGAN_X4PLUS_ID) {
                "https://huggingface.co/qualcomm/Real-ESRGAN-x4plus/resolve/408300b7d80299d1df18abf31fd083d53dd7346e/Real-ESRGAN-x4plus_w8a8.dlc"
            } else {
                "https://huggingface.co/xororz/upscaler/resolve/main/$folderName/$fileName"
            }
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
        ),
        Definition(
            id = REAL_ESRGAN_X4PLUS_ID,
            displayName = "Real-ESRGAN x4plus · Qualcomm W8A8",
            shortDescription = "Upscale ảnh chụp tổng quát bằng QNN DLC W8A8 trên Hexagon NPU.",
            bestFor = "Ảnh chụp • chân dung • phong cảnh • ảnh AI",
            folderName = "qualcomm_real_esrgan_x4plus",
            variants = mapOf(
                "8gen1" to Variant("w8a8", "8b08380107bd07192d65891938d21383b378a25a78a0fa0c55ca23bdad4f74b1", "18.7 MB"),
                "8gen2" to Variant("w8a8", "8b08380107bd07192d65891938d21383b378a25a78a0fa0c55ca23bdad4f74b1", "18.7 MB"),
                "8gen3" to Variant("w8a8", "8b08380107bd07192d65891938d21383b378a25a78a0fa0c55ca23bdad4f74b1", "18.7 MB"),
                "8gen4" to Variant("w8a8", "8b08380107bd07192d65891938d21383b378a25a78a0fa0c55ca23bdad4f74b1", "18.7 MB"),
                "min" to Variant("w8a8", "8b08380107bd07192d65891938d21383b378a25a78a0fa0c55ca23bdad4f74b1", "18.7 MB")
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
        return definitions.map { definition ->
            val variant = definition.variants.getValue(chipset)
            ModelSpec(
                id = definition.id,
                displayName = definition.displayName,
                shortDescription = definition.shortDescription,
                bestFor = definition.bestFor,
                folderName = definition.folderName,
                fileName = if (definition.id == REAL_ESRGAN_X4PLUS_ID) {
                    "Real-ESRGAN-x4plus_w8a8.dlc"
                } else {
                    "upscaler_${variant.suffix}.bin"
                },
                sha256 = variant.sha256,
                sizeLabel = variant.sizeLabel,
                chipsetLabel = if (definition.id == REAL_ESRGAN_X4PLUS_ID) {
                    "Qualcomm QNN DLC · Universal"
                } else label,
                isCompatible = compatible,
                compatibilityMessage = if (compatible) null else
                    "Bản model QNN này hiện yêu cầu Android ARM64 và Snapdragon có Hexagon NPU."
            )
        } + photoUpscalers.map { photo ->
            ModelSpec(photo.id, photo.name, photo.description, photo.use, photo.id, photo.file,
                photo.sha256, photo.size, "CPU ARM64 · ${photo.credit}", hardware.isArm64Supported,
                if (hardware.isArm64Supported) null else "Cần CPU ARM64.", photo.source, photo.download)
        }
    }

    private fun known(id: String) = definitions.any { it.id == id } || photoUpscalers.any { it.id == id }

    fun selectedModelId(): String = preferences.getString(KEY_SELECTED_MODEL, ULTRASHARP_ID)
        ?.takeIf(::known) ?: ULTRASHARP_ID

    fun selectModel(modelId: String) {
        require(known(modelId)) { "Model upscale không có trong danh mục." }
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
        installMutex.withLock {
            install(modelSpecFor(hardware, modelId), onProgress)
        }
    }

    private suspend fun install(spec: ModelSpec, onProgress: (Long, Long) -> Unit): File {
        val destination = modelFile(spec)
        destination.parentFile?.mkdirs()
        if (destination.isFile && destination.length() > 0L &&
            sha256(destination).equals(spec.sha256, ignoreCase = true)
        ) return destination

        destination.delete()
        val partial = File(destination.parentFile, "${spec.fileName}.part")
        partial.delete()
        val request = Request.Builder()
            .url(spec.url)
            .header("User-Agent", "MyAI-Android-Upscaler/1.1")
            .get()
            .build()

        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Không tải được ${spec.displayName} (HTTP ${response.code}).")
                }
                val body = response.body ?: throw IllegalStateException("Máy chủ không trả dữ liệu model upscale.")
                val total = body.contentLength()
                var copied = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partial).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            kotlin.coroutines.coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            copied += count
                            onProgress(copied, total)
                        }
                        output.fd.sync()
                    }
                }
            }

            if (!partial.isFile || partial.length() < 1024L) {
                throw IllegalStateException("Tệp model ${spec.displayName} tải về bị thiếu hoặc rỗng.")
            }
            if (!digest.digest().joinToString("") { "%02x".format(it) }.equals(spec.sha256, ignoreCase = true)) {
                throw SecurityException("SHA-256 của ${spec.displayName} không khớp; đã từ chối cài đặt.")
            }
            if (!partial.renameTo(destination)) {
                partial.copyTo(destination, overwrite = true)
                partial.delete()
            }
            destination.setReadable(true, true)
            destination
        } catch (error: Exception) {
            partial.delete()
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

    // Private files only. Re-hash after replacement, writes or metadata changes.
    private fun stamp(file: File) = android.system.Os.stat(file.absolutePath).run {
        listOf(st_dev, st_ino, st_size, st_mtim.tv_sec, st_mtim.tv_nsec, st_ctim.tv_sec, st_ctim.tv_nsec)
    }

    private fun sha256(file: File): String {
        val before = stamp(file)
        verified[file.absolutePath]?.let { (stamp, hash) -> if (stamp == before) return hash }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (before == stamp(file)) verified[file.absolutePath] = before to hash
        return hash
    }

    companion object {
        private val installMutex = Mutex()
        private val verified = java.util.concurrent.ConcurrentHashMap<String, Pair<List<Long>, String>>()
        const val ULTRASHARP_ID = "ultrasharp_v2_lite"
        const val ANIME_ID = "realesrgan_anime_6b"
        const val REAL_ESRGAN_X4PLUS_ID = "realesrgan_x4plus_qualcomm_w8a8"
        private const val KEY_SELECTED_MODEL = "selected_upscaler_model_id"
    }
}
