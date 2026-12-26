package com.example.engine

import android.content.Context
import com.example.modelcatalog.HardwareProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Catalog and installer for native QNN contexts and universal ONNX upscaler packages.
 * Each model has an isolated directory so multiple variants can be installed and
 * selected without overwriting another model's weights or external ONNX data.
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
        val expectedSizeBytes: Long? = null,
        val downloadArchive: Boolean = false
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
            runtime = "ONNX",
            expectedSizeBytes = NOMOS_DAT_SIZE_BYTES
        )
        val realEsrganBackendLabel = when {
            !hardware.isArm64Supported -> "Thiết bị chưa hỗ trợ ARM64"
            hardware.isQualcommSnapdragon -> "QNN HTP ưu tiên · CPU fallback"
            else -> "ONNX Runtime CPU"
        }
        val realEsrganX4Plus = listOf(
            ModelSpec(
                id = REAL_ESRGAN_X4PLUS_W8A8_ID,
                displayName = "Real-ESRGAN x4plus · W8A8",
                shortDescription = "Bản lượng tử hóa W8A8 do Qualcomm phát hành; ưu tiên tốc độ HTP, có CPU fallback.",
                bestFor = "Ảnh chụp • ảnh nén • phục hồi chi tiết • tốc độ",
                folderName = "real_esrgan_x4plus",
                fileName = "real_esrgan_x4plus_w8a8.onnx",
                sha256 = "",
                sizeLabel = "16.7 MB · weights",
                chipsetLabel = realEsrganBackendLabel,
                isCompatible = hardware.isArm64Supported,
                compatibilityMessage = if (hardware.isArm64Supported) null else "Real-ESRGAN x4plus yêu cầu Android ARM64.",
                downloadUrl = REAL_ESRGAN_X4PLUS_W8A8_URL,
                runtime = "ONNX",
                downloadArchive = true
            ),
            ModelSpec(
                id = REAL_ESRGAN_X4PLUS_FLOAT_ID,
                displayName = "Real-ESRGAN x4plus · FP32",
                shortDescription = "Bản FLOAT32 chính thức của Qualcomm; dùng làm mốc chất lượng để so sánh với W8A8.",
                bestFor = "Ảnh chụp • phục hồi chất lượng • đối chiếu W8A8",
                folderName = "real_esrgan_x4plus",
                fileName = "real_esrgan_x4plus_float.onnx",
                sha256 = "",
                sizeLabel = "63.9 MB · weights",
                chipsetLabel = realEsrganBackendLabel,
                isCompatible = hardware.isArm64Supported,
                compatibilityMessage = if (hardware.isArm64Supported) null else "Real-ESRGAN x4plus yêu cầu Android ARM64.",
                downloadUrl = REAL_ESRGAN_X4PLUS_FLOAT_URL,
                runtime = "ONNX",
                downloadArchive = true
            )
        )
        return listOf(nomos) + realEsrganX4Plus + definitions.map { definition ->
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

    private fun isKnownModelId(modelId: String): Boolean =
        modelId == NOMOS_DAT_ID ||
            modelId == REAL_ESRGAN_X4PLUS_W8A8_ID ||
            modelId == REAL_ESRGAN_X4PLUS_FLOAT_ID ||
            definitions.any { it.id == modelId }

    fun selectedModelId(): String = preferences.getString(KEY_SELECTED_MODEL, ULTRASHARP_ID)
        ?.takeIf(::isKnownModelId) ?: ULTRASHARP_ID

    fun selectModel(modelId: String) {
        require(isKnownModelId(modelId)) { "Model upscale không có trong danh mục." }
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
        if (!file.isFile || file.length() <= 1024L) return@runCatching false
        if (!spec.downloadArchive) {
            sha256(file).equals(spec.sha256, ignoreCase = true)
        } else {
            val directory = File(modelRoot, spec.id)
            val metadata = readInstallMetadata(directory)
            val recordedHash = metadata["model_sha256"].orEmpty()
            val relativePath = metadata["model_relative_path"].orEmpty()
            val canonicalDirectory = directory.canonicalFile
            val canonicalFile = file.canonicalFile
            relativePath.isNotBlank() &&
                canonicalFile.path.startsWith(canonicalDirectory.path + File.separator) &&
                recordedHash.matches(Regex("[0-9a-fA-F]{64}")) &&
                metadata["archive_sha256"].orEmpty().matches(Regex("[0-9a-fA-F]{64}")) &&
                metadata["archive_bytes"]?.toLongOrNull()?.let { it > 0L } == true &&
                metadata["source_url"] == spec.url &&
                sha256(file).equals(recordedHash, ignoreCase = true)
        }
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
        if (spec.downloadArchive) {
            if (isInstalled(hardware, modelId)) return@withContext modelFile(spec)
            return@withContext ensureArchiveInstalled(spec, onProgress)
        }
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
        val directory = File(modelRoot, spec.id)
        val file = modelFile(spec)
        val deleted = if (spec.downloadArchive) {
            !directory.exists() || directory.deleteRecursively()
        } else {
            !file.exists() || file.delete()
        }
        if (deleted && selectedModelId() == modelId) {
            selectModel(if (modelId == ULTRASHARP_ID) NOMOS_DAT_ID else ULTRASHARP_ID)
        }
        return deleted
    }

    private fun modelFile(spec: ModelSpec): File {
        val directory = File(modelRoot, spec.id)
        if (spec.downloadArchive) {
            val relativePath = readInstallMetadata(directory)["model_relative_path"].orEmpty()
            if (relativePath.isNotBlank()) {
                val canonicalDirectory = directory.canonicalFile
                val candidate = File(directory, relativePath).canonicalFile
                if (candidate.path.startsWith(canonicalDirectory.path + File.separator)) return candidate
            }
        }
        val destination = File(directory, spec.fileName)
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


    /**
     * Installs Qualcomm's official ONNX ZIP packages. The upstream release manifest
     * does not publish a SHA-256 for these archives, so we verify ZIP entry CRCs,
     * require exactly one ONNX graph, validate its size, and persist a local SHA-256
     * fingerprint. Runtime tensor metadata is validated again before inference.
     */
    private fun ensureArchiveInstalled(
        spec: ModelSpec,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File {
        val destinationDirectory = File(modelRoot, spec.id)
        val partialArchive = File(modelRoot, "${spec.id}.zip.part")
        val stagingDirectory = File(modelRoot, "${spec.id}.installing")
        val backupDirectory = File(modelRoot, "${spec.id}.previous")
        // Recover the last verified install if the process was interrupted between
        // moving it aside and committing the newly extracted package.
        if (!destinationDirectory.exists() && backupDirectory.exists()) {
            require(backupDirectory.renameTo(destinationDirectory)) {
                "Không thể khôi phục model đã cài trước đó sau lần cài đặt bị gián đoạn."
            }
        }
        partialArchive.delete()
        stagingDirectory.deleteRecursively()
        destinationDirectory.parentFile?.mkdirs()

        try {
            val request = Request.Builder()
                .url(spec.url)
                .header("User-Agent", "MyAI-Android-Upscaler/1.2")
                .header("Accept", "application/zip, application/octet-stream")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException(
                        "Không tải được ${spec.displayName} (HTTP ${response.code}, host=${response.request.url.host})."
                    )
                }
                val body = response.body ?: throw IllegalStateException("Máy chủ không trả gói model.")
                val total = body.contentLength()
                val maxArchiveBytes = 128L * 1024L * 1024L
                require(total <= 0L || total <= maxArchiveBytes) {
                    "Gói Qualcomm vượt giới hạn tải an toàn 128 MiB."
                }
                var copied = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partialArchive).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= maxArchiveBytes) {
                                "Gói Qualcomm vượt giới hạn tải an toàn 128 MiB."
                            }
                            output.write(buffer, 0, count)
                            onProgress(copied, if (total > 0L) total else -1L)
                        }
                        output.fd.sync()
                    }
                }
                if (total > 0L && copied != total) {
                    throw IllegalStateException("Gói tải chưa đủ dữ liệu: nhận ${copied}/${total} bytes.")
                }
            }

            require(partialArchive.isFile && partialArchive.length() > 1024L) {
                "Gói Real-ESRGAN tải về bị thiếu hoặc rỗng."
            }
            val archiveHash = sha256(partialArchive)
            extractZipSafely(partialArchive, stagingDirectory)

            val onnxFiles = stagingDirectory.walkTopDown()
                .filter { it.isFile && it.extension.equals("onnx", ignoreCase = true) }
                .toList()
            require(onnxFiles.size == 1) {
                "Gói Qualcomm phải chứa đúng một file ONNX; tìm thấy ${onnxFiles.size}. Đã từ chối cài đặt."
            }
            val onnxFile = onnxFiles.single()
            require(onnxFile.length() >= 1024L * 1024L) {
                "File ONNX trong gói ${spec.displayName} nhỏ bất thường (${onnxFile.length()} bytes)."
            }
            val relativeModelPath = onnxFile.relativeTo(stagingDirectory).invariantSeparatorsPath
            val modelHash = sha256(onnxFile)
            File(stagingDirectory, INSTALL_METADATA_FILE).writeText(
                "version=1\n" +
                    "model_relative_path=$relativeModelPath\n" +
                    "model_sha256=$modelHash\n" +
                    "archive_sha256=$archiveHash\n" +
                    "archive_bytes=${partialArchive.length()}\n" +
                    "source_url=${spec.url}\n"
            )

            backupDirectory.deleteRecursively()
            if (destinationDirectory.exists() && !destinationDirectory.renameTo(backupDirectory)) {
                throw IllegalStateException("Không thể bảo toàn bản model cũ trước khi cài đặt bản mới.")
            }
            if (!stagingDirectory.renameTo(destinationDirectory)) {
                if (backupDirectory.exists()) backupDirectory.renameTo(destinationDirectory)
                throw IllegalStateException("Không thể đưa model đã giải nén vào thư mục cài đặt.")
            }
            backupDirectory.deleteRecursively()

            val installed = modelFile(spec)
            require(installed.isFile && sha256(installed).equals(modelHash, ignoreCase = true)) {
                "Không xác minh được file ONNX sau khi cài đặt."
            }
            return installed
        } catch (error: Exception) {
            stagingDirectory.deleteRecursively()
            throw error
        } finally {
            partialArchive.delete()
            if (backupDirectory.exists() && !destinationDirectory.exists()) {
                backupDirectory.renameTo(destinationDirectory)
            }
        }
    }

    /** Rejects absolute paths, traversal, duplicate entries and oversized ZIP payloads. */
    private fun extractZipSafely(archive: File, destination: File) {
        val maxEntries = 256
        val maxExpandedBytes = 256L * 1024L * 1024L
        val seenNames = HashSet<String>()
        var expandedBytes = 0L
        var entryCount = 0
        destination.mkdirs()
        val root = destination.canonicalFile
        ZipInputStream(BufferedInputStream(archive.inputStream())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                require(entryCount <= maxEntries) { "Gói model có quá nhiều thành phần." }
                val normalized = entry.name.replace('\\', '/').trimEnd('/')
                require(normalized.isNotBlank() && !normalized.startsWith("/") &&
                    !normalized.matches(Regex("^[A-Za-z]:.*"))) {
                    "Gói model chứa đường dẫn không an toàn."
                }
                val segments = normalized.split('/')
                require(segments.none { it == ".." || it == "." || it.isBlank() }) {
                    "Gói model chứa đường dẫn thư mục không an toàn."
                }
                require(seenNames.add(normalized)) { "Gói model chứa entry trùng lặp: $normalized" }

                val output = File(destination, normalized).canonicalFile
                require(output.path.startsWith(root.path + File.separator)) {
                    "Gói model cố ghi dữ liệu ra ngoài thư mục cài đặt."
                }
                if (entry.isDirectory || normalized.endsWith("/")) {
                    require(output.mkdirs() || output.isDirectory) { "Không tạo được thư mục giải nén." }
                } else {
                    output.parentFile?.let { require(it.mkdirs() || it.isDirectory) }
                    FileOutputStream(output).use { stream ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            expandedBytes += count
                            require(expandedBytes <= maxExpandedBytes) {
                                "Gói model vượt giới hạn giải nén an toàn 256 MiB."
                            }
                            stream.write(buffer, 0, count)
                        }
                        stream.fd.sync()
                    }
                }
                // ZipInputStream verifies each entry's CRC when it reaches the end.
                zip.closeEntry()
            }
        }
    }

    private fun readInstallMetadata(directory: File): Map<String, String> {
        val metadata = File(directory, INSTALL_METADATA_FILE)
        if (!metadata.isFile) return emptyMap()
        return runCatching {
            metadata.readLines().mapNotNull { line ->
                val split = line.indexOf('=')
                if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
            }.toMap()
        }.getOrDefault(emptyMap())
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
        const val REAL_ESRGAN_X4PLUS_W8A8_ID = "real_esrgan_x4plus_w8a8"
        const val REAL_ESRGAN_X4PLUS_FLOAT_ID = "real_esrgan_x4plus_float"
        private const val REAL_ESRGAN_X4PLUS_W8A8_URL = "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/real_esrgan_x4plus/releases/v0.70.0/real_esrgan_x4plus-onnx-w8a8.zip"
        private const val REAL_ESRGAN_X4PLUS_FLOAT_URL = "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/real_esrgan_x4plus/releases/v0.70.0/real_esrgan_x4plus-onnx-float.zip"
        private const val INSTALL_METADATA_FILE = ".myai-upscaler-install"
        const val NOMOS_DAT_SHA256 = "e5c10de92a14544764ca4e4dc0269f7de3cd2e4975b1d149ad687fd195eb9de1"
        const val NOMOS_DAT_SIZE_BYTES = 89_983_270L
        // Immutable Hugging Face mirror, independently verified against the OpenModelDB SHA-256.
        const val NOMOS_DAT_URL = "https://huggingface.co/notaneimu/onnx-image-models/resolve/4cd6fa6bf614d37d00350c6cac174897582ed4bc/4xNomos8kDAT.onnx"
        private const val KEY_SELECTED_MODEL = "selected_upscaler_model_id"
    }
}
