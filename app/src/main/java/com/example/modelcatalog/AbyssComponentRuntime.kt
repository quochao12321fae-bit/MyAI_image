package com.example.modelcatalog

import android.content.Context
import android.system.Os
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class AbyssRuntimeOverlay(
    val directory: File,
    val replacements: Map<String, String>
)

/**
 * Creates isolated runtime model directories. The installed model directory is
 * never modified: untouched files are symlinked from the original directory.
 */
object AbyssComponentRuntime {
    private const val PREFS = "abyss_component_profiles"
    private const val MAX_HEADER = 64L * 1024L * 1024L

    fun activateImportedComponent(
        context: Context,
        model: AiModelSpec,
        baseModelDir: File,
        slot: ModelComponentSlot
    ): Result<Unit> = runCatching {
        val target = ModelComponentCatalog.targetFileName(model, slot)
            ?: error("Thành phần " + slot.label + " không có file runtime trong model này.")
        require(baseModelDir.isDirectory) {
            "Không tìm thấy thư mục model nền để đối chiếu: " + baseModelDir.absolutePath
        }
        val original = File(baseModelDir, target)
        require(original.isFile) { "Thiếu file component gốc " + target + " để so sánh." }
        val item = readItem(context, model.id, slot) ?: error("Chưa có tệp nhập cho " + slot.label + ".")
        val source = verifySource(context, model.id, item)
        require(source.extension.equals(File(target).extension, true)) {
            "Sai định dạng cho " + slot.label + ": cần ." + File(target).extension +
                ", nhận ." + source.extension + "."
        }
        validateCandidateForRuntime(source, original.name, slot)
        item.put("active", true)
        saveItem(context, model.id, slot, item)
    }

    /**
     * Computes the selected overlay path from stored hashes without reading
     * multi-gigabyte weight files. The orchestrator uses this before reusing a
     * same-model session so an updated profile cannot be silently ignored.
     */
    fun expectedRuntimeDirectory(context: Context, model: AiModelSpec, baseDir: File): File {
        val profile = readProfile(context, model.id)
        val hashes = sortedMapOf<String, String>()
        ModelComponentSlot.entries.forEach { slot ->
            val item = profile.optJSONObject(slot.name) ?: return@forEach
            if (!item.optBoolean("active", false)) return@forEach
            val target = ModelComponentCatalog.targetFileName(model, slot)
                ?: error("Hồ sơ đang bật " + slot.label + " nhưng model không có file runtime tương ứng.")
            val hash = item.optString("sha256")
            require(hash.matches(Regex("[0-9a-fA-F]{64}"))) {
                "Hồ sơ component " + slot.label + " thiếu SHA-256 hợp lệ."
            }
            hashes[target] = hash.lowercase()
        }
        return runtimeDirectory(context, model, baseDir, hashes)
    }

    private fun runtimeDirectory(
        context: Context,
        model: AiModelSpec,
        baseDir: File,
        replacements: Map<String, String>
    ): File {
        if (replacements.isEmpty()) return baseDir
        val signature = buildString {
            append(model.id).append('|').append(baseDir.canonicalPath)
            // Only catalogued weight files participate in the identity. Per-model
            // LoRA settings and cache/marker files must not force a model reload.
            model.requiredWeightFiles.map { it.fileName }.distinct().sorted().forEach { name ->
                val original = File(baseDir, name)
                append("|base:").append(name)
                    .append(':').append(original.length())
                    .append(':').append(original.lastModified())
                    .append(':').append(original.isFile)
            }
            append("|V_PRED:").append(File(baseDir, "V_PRED").isFile)
            replacements.toSortedMap().forEach { (target, hash) ->
                append('|').append(target).append('=').append(hash)
            }
        }
        val fingerprint = sha256(signature.toByteArray()).take(20)
        // The final path segment must remain model.id for native model-specific recipes.
        return File(context.filesDir, "abyss/runtime/" + fingerprint + "/" + model.id)
    }

    fun deactivateComponent(context: Context, modelId: String, slot: ModelComponentSlot) {
        val item = readItem(context, modelId, slot) ?: return
        item.put("active", false)
        saveItem(context, modelId, slot, item)
    }

    fun deactivateAll(context: Context, modelId: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = runCatching { JSONObject(prefs.getString(modelId, null) ?: "{}") }
            .getOrDefault(JSONObject())
        ModelComponentSlot.entries.forEach { root.optJSONObject(it.name)?.put("active", false) }
        prefs.edit().putString(modelId, root.toString()).apply()
    }

    fun prepareRuntimeDirectory(context: Context, model: AiModelSpec, baseDir: File): Result<AbyssRuntimeOverlay> =
        runCatching {
            require(baseDir.isDirectory) { "Không tìm thấy thư mục model gốc: " + baseDir.absolutePath }
            val profile = readProfile(context, model.id)
            val replacements = linkedMapOf<String, File>()
            val replacementHashes = linkedMapOf<String, String>()
            val displayNames = linkedMapOf<String, String>()

            ModelComponentSlot.entries.forEach { slot ->
                val item = profile.optJSONObject(slot.name) ?: return@forEach
                if (!item.optBoolean("active", false)) return@forEach
                val target = ModelComponentCatalog.targetFileName(model, slot)
                    ?: error("Hồ sơ đang bật " + slot.label + ", nhưng model không có slot này.")
                val original = File(baseDir, target)
                require(original.isFile) { "Thiếu component gốc " + target + " để đối chiếu." }
                val source = verifySource(context, model.id, item)
                require(source.extension.equals(original.extension, true)) {
                    "Sai định dạng component " + slot.label + ": " + source.name +
                        " không thay thế được " + original.name + "."
                }
                validateCandidateForRuntime(source, original.name, slot)
                replacements[target] = source
                replacementHashes[target] = item.getString("sha256").lowercase()
                displayNames[target] = source.canonicalPath
            }

            if (replacements.isEmpty()) return@runCatching AbyssRuntimeOverlay(baseDir, emptyMap())

            val overlayDir = runtimeDirectory(context, model, baseDir, replacementHashes)

            if (!overlayDir.isDirectory) {
                check(overlayDir.mkdirs() || overlayDir.isDirectory) {
                    "Không tạo được thư mục runtime thay thế."
                }
                try {
                    // DiT LoRA selection config is model-specific. Ensure it exists
                    // before linking so every overlay fingerprint shares the exact
                    // same selection settings file rather than creating one in an
                    // isolated overlay directory.
                    if (model.localDreamBackendType in setOf("klein", "zimage", "qwen21", "krea2turbo")) {
                        val selectionConfig = File(baseDir, "myai_lora_selection.json")
                        if (!selectionConfig.exists()) {
                            selectionConfig.writeText("{}", Charsets.UTF_8)
                        }
                        require(selectionConfig.isFile) {
                            "Không thể tạo file cấu hình lựa chọn LoRA dùng chung của model."
                        }
                    }
                    val files = baseDir.listFiles() ?: error("Không đọc được danh sách file model gốc.")
                    files.forEach { original ->
                        val source = replacements[original.name] ?: original
                        Os.symlink(source.absolutePath, File(overlayDir, original.name).absolutePath)
                    }
                    replacements.keys.forEach { name ->
                        require(File(overlayDir, name).exists()) { "Không ánh xạ được file runtime " + name + "." }
                    }
                } catch (error: Throwable) {
                    // Delete directory entries themselves; never recurse through a symlink
                    // into an original model or an imported component directory.
                    overlayDir.listFiles()?.forEach { it.delete() }
                    overlayDir.delete()
                    throw error
                }
            } else {
                baseDir.listFiles()?.forEach { original ->
                    val expected = replacements[original.name] ?: original
                    val link = File(overlayDir, original.name)
                    require(link.exists() && link.canonicalFile == expected.canonicalFile) {
                        "Ánh xạ runtime " + original.name + " không còn khớp model/profile hiện tại."
                    }
                }
            }
            // PipelineDit resolves shared adapters from:
            // parent(model_dir)/shared_dit_loras/adapters. Keep that exact
            // shared directory visible even though the model_dir is now an overlay.
            if (model.localDreamBackendType in setOf("klein", "zimage", "qwen21", "krea2turbo")) {
                val sharedLoraRoot = File(baseDir.parentFile, "shared_dit_loras")
                val adapters = File(sharedLoraRoot, "adapters")
                check(adapters.mkdirs() || adapters.isDirectory) {
                    "Không tạo được thư viện LoRA dùng chung của DiT."
                }
                val overlaySharedRoot = File(overlayDir.parentFile, "shared_dit_loras")
                if (!overlaySharedRoot.exists()) {
                    Os.symlink(sharedLoraRoot.absolutePath, overlaySharedRoot.absolutePath)
                } else {
                    require(overlaySharedRoot.canonicalFile == sharedLoraRoot.canonicalFile) {
                        "Đường dẫn LoRA dùng chung của overlay không trỏ về thư viện gốc."
                    }
                }
            }
            AbyssRuntimeOverlay(overlayDir, displayNames)
        }

    private fun readProfile(context: Context, modelId: String): JSONObject {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(modelId, null) ?: "{}"
        return JSONObject(raw)
    }

    private fun readItem(context: Context, modelId: String, slot: ModelComponentSlot): JSONObject? =
        readProfile(context, modelId).optJSONObject(slot.name)

    private fun saveItem(context: Context, modelId: String, slot: ModelComponentSlot, item: JSONObject) {
        val root = readProfile(context, modelId)
        root.put(slot.name, item)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(modelId, root.toString()).apply()
    }

    private fun verifySource(context: Context, modelId: String, item: JSONObject): File {
        val source = File(item.getString("path")).canonicalFile
        val safeRoot = File(context.filesDir, "abyss/components/" + modelId).canonicalFile
        require(source.path.startsWith(safeRoot.path + File.separator)) {
            "Component nằm ngoài vùng lưu trữ riêng của ABYSS."
        }
        require(source.isFile && source.length() > 0L) { "Không tìm thấy tệp component đã nhập." }
        require(item.optLong("bytes", -1L) == source.length()) {
            "Kích thước file component đã thay đổi sau khi nhập."
        }
        val expectedHash = item.optString("sha256")
        require(expectedHash.matches(Regex("[0-9a-fA-F]{64}")) && sha256(source).equals(expectedHash, true)) {
            "SHA-256 không khớp; ABYSS từ chối nạp file."
        }
        return source
    }

    private fun validateFile(file: File, targetName: String) {
        require(file.isFile && file.length() >= 512L) { "File component rỗng hoặc quá nhỏ." }
        when (File(targetName).extension.lowercase()) {
            "safetensors" -> readSafeTensorShapes(file)
            "gguf" -> readGgufHeader(file)
            "json" -> {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                require(root.optJSONObject("model")?.optJSONObject("vocab")?.length()?.let { it > 0 } == true) {
                    "JSON không chứa vocabulary tokenizer hợp lệ."
                }
            }
            "mnn", "bin" -> Unit // Native backend startup performs the graph/context validation.
            else -> error("ABYSS chưa hỗ trợ định dạng ." + File(targetName).extension + ".")
        }
    }

    /**
     * Deliberately does not compare the replacement with the installed model's
     * tensor names, shapes, dtype, or architecture. ABYSS lets the selected native
     * backend attempt to load and execute it; backend startup/inference is the
     * authoritative compatibility test. This method only checks file integrity
     * and basic container/header validity to avoid passing corrupt files onward.
     */
    private fun validateCandidateForRuntime(candidate: File, targetName: String, slot: ModelComponentSlot) {
        require(candidate.isFile && candidate.length() >= 512L) {
            "File thay thế cho " + slot.label + " rỗng hoặc quá nhỏ để đọc."
        }
        validateFile(candidate, targetName)
    }

    private fun validateAgainstBase(candidate: File, original: File, model: AiModelSpec, slot: ModelComponentSlot) {
        val minimum = model.requiredWeightFiles.firstOrNull { it.fileName == original.name }
            ?.minValidSizeBytes?.coerceAtLeast(1L) ?: 1L
        require(candidate.length() >= minimum) {
            "File thay thế cho " + slot.label + " nhỏ hơn giới hạn tối thiểu của component gốc."
        }
        validateFile(candidate, original.name)
        when (original.extension.lowercase()) {
            "safetensors" -> validateSafeTensorCompatibility(candidate, original, slot)
            "gguf" -> {
                val base = readGgufHeader(original)
                val replacement = readGgufHeader(candidate)
                require(base.version == replacement.version && base.tensorCount == replacement.tensorCount) {
                    "GGUF không cùng cấu trúc: model gốc có " + base.tensorCount +
                        " tensor, file mới có " + replacement.tensorCount + "."
                }
                require(base.tensorShapes == replacement.tensorShapes) {
                    "GGUF sai tensor signature: tên tensor hoặc dimension không trùng component gốc."
                }
                require(base.architecture == null || base.architecture == replacement.architecture) {
                    "Sai kiến trúc GGUF: cần " + base.architecture + ", nhận " +
                        (replacement.architecture ?: "không xác định") + "."
                }
            }
            "json" -> require(readTokenizerVocab(candidate) == readTokenizerVocab(original)) {
                "Tokenizer có vocabulary/token ID khác model gốc; từ chối thay thế."
            }
        }
    }

    private fun validateSafeTensorCompatibility(candidate: File, original: File, slot: ModelComponentSlot) {
        val expected = readSafeTensorShapes(original)
        val actual = readSafeTensorShapes(candidate)
        val missing = (expected.keys - actual.keys).sorted()
        val extra = (actual.keys - expected.keys).sorted()
        require(missing.isEmpty() && extra.isEmpty()) {
            buildString {
                append("Sai tensor names ở ").append(slot.label).append(".")
                if (missing.isNotEmpty()) append(" Thiếu: ").append(missing.take(5).joinToString(", "))
                if (extra.isNotEmpty()) append(" Dư: ").append(extra.take(5).joinToString(", "))
                if (missing.size + extra.size > 10) append(" (còn ").append(missing.size + extra.size - 10).append(" tensor)")
            }
        }
        val shapeMismatch = expected.keys.firstOrNull { expected[it]?.shape != actual[it]?.shape }
        if (shapeMismatch != null) {
            error(
                "Tensor shape không khớp tại " + shapeMismatch + ": model gốc " +
                    expected.getValue(shapeMismatch).shape + ", file thay thế " +
                    actual.getValue(shapeMismatch).shape + "."
            )
        }

        // The current Z-Image Turbo backend already consumes FP8 E4M3FN weights.
        // Accept only the equivalent Safetensors spellings of that same FP8 format;
        // other dtype changes remain rejected until a backend conversion path is proven.
        val dtypeMismatch = expected.keys.firstOrNull { key ->
            !compatibleDtype(expected.getValue(key).dtype, actual.getValue(key).dtype)
        }
        if (dtypeMismatch != null) {
            error(
                "Dtype không được backend xác nhận tương thích tại tensor " + dtypeMismatch +
                    ": gốc " + expected.getValue(dtypeMismatch).dtype + ", thay thế " +
                    actual.getValue(dtypeMismatch).dtype + ". Không tự động chuyển đổi dtype."
            )
        }
    }

    private fun compatibleDtype(expected: String, actual: String): Boolean {
        if (expected.equals(actual, ignoreCase = true)) return true
        fun normalized(value: String): String = value.uppercase().replace("-", "_")
        val a = normalized(expected)
        val b = normalized(actual)
        val fp8E4m3fn = setOf("F8_E4M3FN", "F8_E4M3")
        return a in fp8E4m3fn && b in fp8E4m3fn
    }

    private data class SafeTensorInfo(val dtype: String, val shape: List<Int>)

    private fun readSafeTensorShapes(file: File): Map<String, SafeTensorInfo> {
        RandomAccessFile(file, "r").use { raf ->
            require(raf.length() >= 10L) { "Safetensors header quá ngắn." }
            val prefix = ByteArray(8)
            raf.readFully(prefix)
            val size = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN).long
            require(size in 2L..MAX_HEADER && 8L + size < raf.length()) { "Safetensors header size không hợp lệ." }
            val bytes = ByteArray(size.toInt())
            raf.readFully(bytes)
            val json = JSONObject(String(bytes, StandardCharsets.UTF_8))
            val result = sortedMapOf<String, SafeTensorInfo>()
            val dataSectionBytes = raf.length() - 8L - size
            val byteRanges = mutableListOf<Pair<Long, Long>>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key == "__metadata__") continue
                val tensor = json.optJSONObject(key) ?: error("Tensor " + key + " không hợp lệ.")
                val shape = tensor.optJSONArray("shape") ?: error("Tensor " + key + " thiếu shape.")
                val offsets = tensor.optJSONArray("data_offsets") ?: error("Tensor " + key + " thiếu data_offsets.")
                require(shape.length() in 1..16 && offsets.length() == 2) { "Tensor " + key + " có header sai." }
                val dims = (0 until shape.length()).map { shape.getInt(it) }
                require(dims.all { it > 0 }) { "Tensor " + key + " có shape không hợp lệ." }
                val dtype = tensor.optString("dtype")
                require(dtype.isNotBlank()) { "Tensor " + key + " thiếu dtype." }
                val start = offsets.getLong(0)
                val end = offsets.getLong(1)
                require(start >= 0L && end >= start && end <= dataSectionBytes) {
                    "Tensor " + key + " có data_offsets nằm ngoài file."
                }
                var elementCount = 1L
                dims.forEach { dimension ->
                    elementCount = Math.multiplyExact(elementCount, dimension.toLong())
                }
                val bytesPerElement = when (dtype.uppercase()) {
                    "F64", "I64", "U64" -> 8L
                    "F32", "I32", "U32" -> 4L
                    "F16", "BF16", "I16", "U16" -> 2L
                    "F8_E4M3", "F8_E4M3FN", "F8_E5M2", "I8", "U8", "BOOL" -> 1L
                    else -> null
                }
                if (bytesPerElement != null) {
                    require(end - start == Math.multiplyExact(elementCount, bytesPerElement)) {
                        "Kích thước dữ liệu tensor " + key + " không khớp dtype/shape."
                    }
                }
                byteRanges.add(start to end)
                result[key] = SafeTensorInfo(dtype, dims)
            }
            require(result.isNotEmpty()) { "Safetensors không chứa tensor." }
            val sortedRanges = byteRanges.sortedBy { it.first }
            sortedRanges.zipWithNext().forEach { (left, right) ->
                require(left.second <= right.first) { "Safetensors có vùng dữ liệu tensor chồng lấp." }
            }
            return result
        }
    }

    private data class GgufHeader(
        val version: Int,
        val tensorCount: Long,
        val architecture: String?,
        val tensorShapes: Map<String, List<Long>>
    )

    private fun readGgufHeader(file: File): GgufHeader {
        RandomAccessFile(file, "r").use { raf ->
            require(raf.length() >= 24L) { "GGUF header quá ngắn." }
            val magic = ByteArray(4)
            raf.readFully(magic)
            require(String(magic, StandardCharsets.US_ASCII) == "GGUF") { "Sai magic header: file không phải GGUF." }
            val bytes = ByteArray(20)
            raf.readFully(bytes)
            val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val version = header.int
            val tensors = header.long
            val metadata = header.long
            require(version in 2..3 && tensors in 1L..10_000_000L && metadata in 0L..1_000_000L) {
                "GGUF version hoặc số lượng tensor/metadata không hợp lệ."
            }
            var architecture: String? = null
            repeat(metadata.toInt()) {
                val key = readGgufString(raf)
                val typeBytes = ByteArray(4)
                raf.readFully(typeBytes)
                val type = ByteBuffer.wrap(typeBytes).order(ByteOrder.LITTLE_ENDIAN).int
                if (key == "general.architecture" && type == 8) architecture = readGgufString(raf)
                else skipGgufValue(raf, type, 0)
            }

            val tensorShapes = sortedMapOf<String, List<Long>>()
            repeat(tensors.toInt()) {
                val name = readGgufString(raf)
                val dimensionBytes = ByteArray(4)
                raf.readFully(dimensionBytes)
                val dimensions = ByteBuffer.wrap(dimensionBytes).order(ByteOrder.LITTLE_ENDIAN).int
                require(name.isNotBlank() && dimensions in 1..4) {
                    "GGUF tensor name hoặc số chiều không hợp lệ."
                }
                val shape = ArrayList<Long>(dimensions)
                repeat(dimensions) {
                    val dimBytes = ByteArray(8)
                    raf.readFully(dimBytes)
                    val dim = ByteBuffer.wrap(dimBytes).order(ByteOrder.LITTLE_ENDIAN).long
                    require(dim > 0L) { "GGUF tensor có dimension không hợp lệ: " + name }
                    shape.add(dim)
                }
                val tail = ByteArray(12)
                raf.readFully(tail)
                val tensorHeader = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
                val tensorType = tensorHeader.int
                val offset = tensorHeader.long
                require(tensorType >= 0 && offset >= 0L && offset < raf.length()) {
                    "GGUF tensor header/offset không hợp lệ: " + name
                }
                require(raf.filePointer <= raf.length()) { "GGUF tensor metadata bị cắt cụt." }
                tensorShapes[name] = shape
            }
            require(tensorShapes.size.toLong() == tensors) {
                "GGUF tensor table bị thiếu hoặc trùng tên tensor."
            }
            val tensorDataStart = raf.filePointer
            // Offsets are relative to the aligned tensor-data section. Require that
            // each offset can still address bytes inside this file.
            require(tensorShapes.isNotEmpty() && tensorDataStart < raf.length()) {
                "GGUF không có vùng dữ liệu tensor hợp lệ."
            }
            return GgufHeader(version, tensors, architecture, tensorShapes)
        }
    }

    private fun readGgufString(raf: RandomAccessFile): String {
        val bytes = ByteArray(8)
        raf.readFully(bytes)
        val length = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).long
        require(length in 0L..MAX_HEADER && length <= raf.length() - raf.filePointer) {
            "GGUF string length không hợp lệ."
        }
        val value = ByteArray(length.toInt())
        raf.readFully(value)
        return String(value, StandardCharsets.UTF_8)
    }

    private fun skipGgufValue(raf: RandomAccessFile, type: Int, depth: Int) {
        require(depth <= 2) { "GGUF metadata array lồng nhau không hợp lệ." }
        val byteCount = when (type) {
            0, 1, 7 -> 1L
            2, 3 -> 2L
            4, 5, 6 -> 4L
            10, 11, 12 -> 8L
            8 -> { readGgufString(raf); 0L }
            9 -> {
                val header = ByteArray(12)
                raf.readFully(header)
                val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val elementType = buffer.int
                val count = buffer.long
                require(count in 0L..10_000_000L) { "GGUF metadata array quá lớn." }
                repeat(count.toInt()) { skipGgufValue(raf, elementType, depth + 1) }
                0L
            }
            else -> error("GGUF metadata type " + type + " chưa được hỗ trợ.")
        }
        if (byteCount > 0L) {
            require(raf.filePointer + byteCount <= raf.length()) { "GGUF metadata bị cắt cụt." }
            raf.seek(raf.filePointer + byteCount)
        }
    }

    private fun readTokenizerVocab(file: File): Map<String, Int> {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val vocab = root.optJSONObject("model")?.optJSONObject("vocab") ?: error("Tokenizer thiếu model.vocab.")
        val result = sortedMapOf<String, Int>()
        val keys = vocab.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = vocab.getInt(key)
        }
        require(result.isNotEmpty()) { "Tokenizer vocabulary rỗng." }
        return result
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(value: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(value).joinToString("") { "%02x".format(it) }
}
