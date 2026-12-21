package com.example.modelcatalog

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

enum class DeviceModelComponentType(val labelVi: String) {
    QWEN_IMAGE_TRANSFORMER("Transformer Qwen Image 2.1"),
    DIFFUSION_TRANSFORMER("Transformer / DiT"),
    TEXT_ENCODER("Text Encoder"),
    VISION_PROJECTOR("Vision Projector / mmproj"),
    VAE("VAE"),
    TOKENIZER("Tokenizer"),
    LORA("LoRA"),
    OTHER_MODEL_WEIGHT("Trọng số model khác"),
    INVALID("File không hợp lệ")
}

data class DiscoveredModelComponent(
    val displayName: String,
    val relativePath: String,
    val uri: String,
    val sizeBytes: Long,
    val type: DeviceModelComponentType,
    val format: String,
    val validationMessage: String? = null
)

data class QwenTransformerCandidate(
    val transformer: DiscoveredModelComponent,
    val sharedComponentsReady: Boolean,
    val availableSharedComponents: List<String>,
    val missingSharedComponents: List<String>,
    val ambiguousSharedComponents: List<String>,
    val runtimeNote: String
)

data class DeviceModelScanReport(
    val rootsScanned: Int,
    val entriesVisited: Int,
    val components: List<DiscoveredModelComponent>,
    val qwenCandidates: List<QwenTransformerCandidate>,
    val warnings: List<String>,
    val scanTimeMs: Long
) {
    val validComponentCount: Int
        get() = components.count { it.type != DeviceModelComponentType.INVALID }
}

/**
 * Read-only SAF scanner. It persists only the user's selected folder grants and
 * never moves, deletes, renames, or overwrites source files.
 *
 * The current Local Dream native ABI loads weights by filesystem path. Therefore
 * this scanner indexes/validates external files but deliberately does not claim
 * that a discovered SAF URI is already loadable by the native engine.
 */
class DeviceModelScanner(
    private val context: Context,
    private val modelsRootDir: File
) {
    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    fun addTreeAndScan(treeUri: Uri): DeviceModelScanReport {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (error: SecurityException) {
            throw IllegalStateException(
                "Android không cấp quyền đọc lâu dài cho thư mục đã chọn: ${error.message}",
                error
            )
        }

        val roots = preferences.getStringSet(KEY_TREE_URIS, emptySet()).orEmpty().toMutableSet()
        roots.add(treeUri.toString())
        preferences.edit().putStringSet(KEY_TREE_URIS, roots).apply()
        return scanRegisteredRoots()
    }

    fun scanRegisteredRoots(): DeviceModelScanReport {
        val startedAt = System.currentTimeMillis()
        val storedRoots = preferences.getStringSet(KEY_TREE_URIS, emptySet()).orEmpty().toList()
        val persisted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toSet()
        val warnings = mutableListOf<String>()
        val found = linkedMapOf<String, DiscoveredModelComponent>()
        var visited = 0
        var rootsScanned = 0
        val counters = ScanCounters { visited = it }

        for (rootText in storedRoots) {
            if (rootText !in persisted) {
                warnings += "Đã mất quyền truy cập thư mục: $rootText. Hãy cấp quyền lại."
                continue
            }
            val treeUri = runCatching { Uri.parse(rootText) }.getOrNull()
            if (treeUri == null) {
                warnings += "URI thư mục không hợp lệ: $rootText"
                continue
            }
            try {
                val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
                rootsScanned++
                walkTree(
                    treeUri = treeUri,
                    parentDocumentId = rootDocumentId,
                    relativeParentPath = "",
                    depth = 0,
                    counters = counters,
                    output = found,
                    warnings = warnings
                )
            } catch (error: Exception) {
                warnings += "Không quét được thư mục đã cấp quyền: ${error.message ?: error.javaClass.simpleName}"
            }
        }

        val components = found.values
            .sortedWith(compareBy<DiscoveredModelComponent>({ it.type.ordinal }, { it.displayName.lowercase() }))
        val qwenCandidates = components
            .filter { it.type == DeviceModelComponentType.QWEN_IMAGE_TRANSFORMER }
            .map { evaluateQwenCandidate(it, components) }

        return DeviceModelScanReport(
            rootsScanned = rootsScanned,
            entriesVisited = visited,
            components = components.take(MAX_RESULT_COMPONENTS),
            qwenCandidates = qwenCandidates.take(MAX_QWEN_CANDIDATES),
            warnings = warnings.distinct().take(30),
            scanTimeMs = System.currentTimeMillis() - startedAt
        )
    }

    private fun walkTree(
        treeUri: Uri,
        parentDocumentId: String,
        relativeParentPath: String,
        depth: Int,
        counters: ScanCounters,
        output: MutableMap<String, DiscoveredModelComponent>,
        warnings: MutableList<String>
    ) {
        if (depth > MAX_DEPTH || output.size >= MAX_CANDIDATE_FILES) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

            while (cursor.moveToNext()) {
                if (output.size >= MAX_CANDIDATE_FILES) {
                    warnings += "Đã dừng ở giới hạn an toàn $MAX_CANDIDATE_FILES file ứng viên."
                    break
                }
                val documentId = if (idColumn >= 0) cursor.getString(idColumn) else null
                val displayName = if (nameColumn >= 0) cursor.getString(nameColumn).orEmpty() else ""
                val mimeType = if (mimeColumn >= 0) cursor.getString(mimeColumn).orEmpty() else ""
                val sizeBytes = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) cursor.getLong(sizeColumn) else -1L
                if (documentId.isNullOrBlank() || displayName.isBlank() || displayName.startsWith(".")) continue

                val visitedCount = counters.increment()
                if (visitedCount > MAX_VISITED_ENTRIES) {
                    warnings += "Đã dừng quét ở giới hạn an toàn $MAX_VISITED_ENTRIES mục."
                    break
                }
                val relativePath = if (relativeParentPath.isBlank()) displayName
                    else "$relativeParentPath/$displayName"
                if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (depth < MAX_DEPTH) {
                        walkTree(
                            treeUri, documentId, relativePath, depth + 1,
                            counters, output, warnings
                        )
                    }
                    continue
                }

                if (!hasCandidateExtension(displayName)) continue
                val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                val component = inspectCandidate(
                    uri = documentUri,
                    displayName = displayName,
                    relativePath = relativePath,
                    sizeBytes = sizeBytes
                )
                if (component != null) output[documentUri.toString()] = component
            }
        } ?: warnings.add("Nhà cung cấp lưu trữ không cho phép liệt kê thư mục: $relativeParentPath")
    }

    private fun inspectCandidate(
        uri: Uri,
        displayName: String,
        relativePath: String,
        sizeBytes: Long
    ): DiscoveredModelComponent? {
        val extension = displayName.substringAfterLast('.', "").lowercase()
        val lowerPath = relativePath.lowercase()
        val formatError = when (extension) {
            "gguf" -> validateGguf(uri, sizeBytes)
            "safetensors" -> validateSafetensors(uri, sizeBytes)
            "json" -> validateJsonCandidate(uri, displayName, sizeBytes)
            "bin", "mnn" -> null
            else -> return null
        }
        val type = if (formatError != null) {
            DeviceModelComponentType.INVALID
        } else {
            classifyModelComponent(displayName, relativePath, extension)
        }
        if (type == DeviceModelComponentType.OTHER_MODEL_WEIGHT && extension == "json") return null
        if (type == DeviceModelComponentType.OTHER_MODEL_WEIGHT && extension !in setOf("bin", "mnn")) return null

        return DiscoveredModelComponent(
            displayName = displayName,
            relativePath = relativePath,
            uri = uri.toString(),
            sizeBytes = sizeBytes,
            type = type,
            format = extension.uppercase(),
            validationMessage = formatError
        )
    }

    private fun validateGguf(uri: Uri, sizeBytes: Long): String? {
        if (sizeBytes in 0L until MIN_GGUF_BYTES) return "GGUF nhỏ bất thường hoặc chưa tải xong"
        return try {
            resolver.openInputStream(uri)?.use { input ->
                val magic = ByteArray(4)
                readFully(input, magic)
                if (String(magic, Charsets.US_ASCII) != "GGUF") "Sai magic GGUF" else null
            } ?: "Không mở được file GGUF"
        } catch (error: Exception) {
            "Không đọc được GGUF: ${error.message ?: "lỗi I/O"}"
        }
    }

    private fun validateSafetensors(uri: Uri, sizeBytes: Long): String? {
        if (sizeBytes in 0L until MIN_SAFETENSORS_BYTES) return "Safetensors nhỏ bất thường hoặc chưa tải xong"
        return try {
            resolver.openInputStream(uri)?.use { input ->
                val lenBytes = ByteArray(8)
                readFully(input, lenBytes)
                val headerLength = ByteBuffer.wrap(lenBytes).order(ByteOrder.LITTLE_ENDIAN).long
                if (headerLength !in 2L..MAX_SAFETENSORS_HEADER_BYTES ||
                    (sizeBytes >= 0 && headerLength > sizeBytes - 8L)
                ) return "Header Safetensors không hợp lệ"

                val headerBytes = ByteArray(headerLength.toInt())
                readFully(input, headerBytes)
                val header = JSONObject(String(headerBytes, Charsets.UTF_8))
                val tensorKeys = header.keys().asSequence().filter { it != "__metadata__" }.toList()
                if (tensorKeys.isEmpty()) return "Safetensors không có tensor"
                var maxEnd = 0L
                for (key in tensorKeys) {
                    val tensor = header.optJSONObject(key) ?: return "Tensor '$key' không hợp lệ"
                    val offsets = tensor.optJSONArray("data_offsets") ?: return "Tensor '$key' thiếu data_offsets"
                    if (offsets.length() != 2) return "Tensor '$key' có data_offsets sai"
                    val end = offsets.optLong(1, -1L)
                    if (end < 0L) return "Tensor '$key' có offset âm"
                    maxEnd = maxOf(maxEnd, end)
                }
                if (sizeBytes >= 0 && 8L + headerLength + maxEnd > sizeBytes) {
                    "Safetensors thiếu dữ liệu tensor hoặc file bị cắt"
                } else null
            } ?: "Không mở được Safetensors"
        } catch (error: Exception) {
            "Header Safetensors lỗi: ${error.message ?: "không đọc được"}"
        }
    }

    private fun validateJsonCandidate(uri: Uri, name: String, sizeBytes: Long): String? {
        if (!name.equals("tokenizer.json", ignoreCase = true)) return null
        if (sizeBytes == 0L || sizeBytes > MAX_TOKENIZER_JSON_BYTES) {
            return if (sizeBytes > MAX_TOKENIZER_JSON_BYTES) "Tokenizer quá lớn để xác minh an toàn khi quét" else "Tokenizer rỗng"
        }
        return try {
            resolver.openInputStream(uri)?.use { input ->
                val bytes = readCapped(input, MAX_TOKENIZER_JSON_BYTES.toInt())
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                if (!json.has("model") || !json.has("added_tokens") && !json.has("pre_tokenizer")) {
                    "JSON không có cấu trúc Tokenizer hợp lệ"
                } else null
            } ?: "Không mở được tokenizer.json"
        } catch (error: Exception) {
            "Tokenizer JSON lỗi: ${error.message ?: "không đọc được"}"
        }
    }

    private fun evaluateQwenCandidate(
        transformer: DiscoveredModelComponent,
        allComponents: List<DiscoveredModelComponent>
    ): QwenTransformerCandidate {
        val baseDir = File(modelsRootDir, ModelCatalogRegistry.ID_QWEN_IMAGE_2_1)
        val requiredShared = listOf(
            SharedComponent("llm.gguf", DeviceModelComponentType.TEXT_ENCODER),
            SharedComponent("llm_vision.gguf", DeviceModelComponentType.VISION_PROJECTOR),
            SharedComponent("tokenizer.json", DeviceModelComponentType.TOKENIZER),
            SharedComponent("vae.safetensors", DeviceModelComponentType.VAE)
        )
        val available = mutableListOf<String>()
        val missing = mutableListOf<String>()
        val ambiguous = mutableListOf<String>()

        for (required in requiredShared) {
            val localFile = File(baseDir, required.fileName)
            if (isValidLocalComponent(localFile, required.fileName)) {
                available += "${required.fileName} (đã có trong Base)"
                continue
            }
            val external = allComponents.filter {
                it.type == required.type &&
                    it.validationMessage == null &&
                    isQwenRelated(it.relativePath)
            }
            when (external.size) {
                1 -> available += "${required.fileName} (tìm thấy: ${external.first().relativePath})"
                0 -> missing += required.fileName
                else -> ambiguous += "${required.fileName} (${external.size} lựa chọn; cần tránh ghép nhầm)"
            }
        }

        val runtimeNote = if (transformer.format == "GGUF") {
            "Đã nhận diện Transformer GGUF. Tuy nhiên đường nạp native hiện tại của MyAI đang cố định tên dit.safetensors; file này chưa được đánh dấu có thể chạy."
        } else {
            "Đã nhận diện Transformer; vẫn cần kiểm tra đồng bộ kiến trúc và native runtime trước khi cho chạy."
        }

        return QwenTransformerCandidate(
            transformer = transformer,
            sharedComponentsReady = missing.isEmpty() && ambiguous.isEmpty(),
            availableSharedComponents = available,
            missingSharedComponents = missing,
            ambiguousSharedComponents = ambiguous,
            runtimeNote = runtimeNote
        )
    }

    private fun isValidLocalComponent(file: File, expectedName: String): Boolean {
        if (!file.isFile) return false
        val minimumBytes = if (expectedName == "tokenizer.json") 512L else MIN_LOCAL_COMPONENT_BYTES
        if (file.length() < minimumBytes) return false
        return try {
            when (file.extension.lowercase()) {
                "gguf" -> FileInputStream(file).use { input ->
                    val magic = ByteArray(4)
                    readFully(input, magic)
                    String(magic, Charsets.US_ASCII) == "GGUF"
                }
                "safetensors" -> FileInputStream(file).use { input ->
                    val length = ByteArray(8)
                    readFully(input, length)
                    val headerLength = ByteBuffer.wrap(length).order(ByteOrder.LITTLE_ENDIAN).long
                    headerLength in 2L..MAX_SAFETENSORS_HEADER_BYTES &&
                        headerLength <= file.length() - 8L
                }
                "json" -> expectedName == "tokenizer.json" && file.length() <= MAX_TOKENIZER_JSON_BYTES &&
                    JSONObject(file.readText()).has("model")
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isQwenRelated(path: String): Boolean {
        val p = path.lowercase()
        return p.contains("qwen") && (p.contains("image") || p.contains("3-vl") || p.contains("3_vl"))
    }

    private fun hasCandidateExtension(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("gguf", "safetensors", "json", "bin", "mnn")

    private fun readCapped(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxBytes) throw IllegalStateException("JSON vượt giới hạn")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun readFully(input: java.io.InputStream, destination: ByteArray) {
        var offset = 0
        while (offset < destination.size) {
            val count = input.read(destination, offset, destination.size - offset)
            if (count < 0) throw java.io.EOFException("File bị cắt")
            offset += count
        }
    }

    private data class SharedComponent(val fileName: String, val type: DeviceModelComponentType)

    private class ScanCounters(private val update: (Int) -> Unit) {
        private var value = 0
        fun increment(): Int {
            value++
            update(value)
            return value
        }
    }

    companion object {
        private const val PREFS_NAME = "myai_device_model_scanner"
        private const val KEY_TREE_URIS = "persisted_tree_uris"
        private const val MAX_DEPTH = 16
        private const val MAX_CANDIDATE_FILES = 20_000
        private const val MAX_VISITED_ENTRIES = 60_000
        private const val MAX_RESULT_COMPONENTS = 80
        private const val MAX_QWEN_CANDIDATES = 20
        private const val MIN_GGUF_BYTES = 1L * 1024L * 1024L
        private const val MIN_SAFETENSORS_BYTES = 1L * 1024L * 1024L
        private const val MIN_LOCAL_COMPONENT_BYTES = 1L * 1024L * 1024L
        private const val MAX_SAFETENSORS_HEADER_BYTES = 8L * 1024L * 1024L
        private const val MAX_TOKENIZER_JSON_BYTES = 32L * 1024L * 1024L

        internal fun classifyModelComponent(
            name: String,
            relativePath: String,
            extension: String
        ): DeviceModelComponentType {
            val filename = name.lowercase()
            val path = relativePath.lowercase()
            val haystack = "$filename $path"

            if (haystack.contains("lora") || haystack.contains("adapter")) return DeviceModelComponentType.LORA
            if (filename == "tokenizer.json") return DeviceModelComponentType.TOKENIZER
            if (haystack.contains("mmproj") || haystack.contains("vision_projector")) {
                return DeviceModelComponentType.VISION_PROJECTOR
            }
            if (haystack.contains("vae") || haystack.contains("tae")) return DeviceModelComponentType.VAE
            if (haystack.contains("qwen3-vl") || haystack.contains("qwen3_vl") ||
                haystack.contains("text_encoder") || filename.startsWith("llm.")
            ) return DeviceModelComponentType.TEXT_ENCODER

            val qwenImage = haystack.contains("qwen-image") || haystack.contains("qwen_image") ||
                haystack.contains("qwen image") || haystack.contains("qwen21")
            if (qwenImage && extension in setOf("gguf", "safetensors")) {
                return DeviceModelComponentType.QWEN_IMAGE_TRANSFORMER
            }
            if (filename.contains("dit") || filename.contains("transformer") || filename.contains("diffusion_model")) {
                return DeviceModelComponentType.DIFFUSION_TRANSFORMER
            }
            return if (extension in setOf("bin", "mnn")) DeviceModelComponentType.OTHER_MODEL_WEIGHT
            else DeviceModelComponentType.OTHER_MODEL_WEIGHT
        }
    }
}
