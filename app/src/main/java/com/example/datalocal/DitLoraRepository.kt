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
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.net.HttpURLConnection
import java.net.URL

data class ManagedDitLora(
    val fileName: String,
    val enabled: Boolean,
    val strength: Float,
    val sizeBytes: Long
)

/** Per-model private storage and validation for imported DiT LoRA adapters. */
class DitLoraRepository(private val modelDir: File) {
    private val modelAdapter = DitLoraAdapterRegistry.forModel(modelDir.name)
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
                    enabled = settings?.optBoolean("enabled", false) ?: false,
                    strength = (settings?.optDouble("strength", 1.0) ?: 1.0)
                        .toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH),
                    sizeBytes = file.length()
                )
            }.toList()
    }

    /**
     * Master switch for this model. Defaults to OFF so importing an adapter
     * never changes the model's generation behavior without user consent.
     */
    @Synchronized
    fun isUseLoraEnabled(): Boolean =
        readSavedSettings().optJSONObject(MANAGER_SETTINGS_KEY)?.optBoolean("enabled", false) ?: false

    @Synchronized
    fun setUseLoraEnabled(enabled: Boolean) {
        val payload = readSavedSettings()
        payload.put(MANAGER_SETTINGS_KEY, JSONObject().put("enabled", enabled))
        writeSettingsAtomically(payload)
    }

    @Synchronized
    fun loadActive(): List<ManagedDitLora> {
        if (!modelAdapter.runtimeEnabled || !isUseLoraEnabled()) return emptyList()
        // A zero-strength adapter is explicitly disabled; do not send it to the native engine.
        return list().filter { it.enabled && it.strength > MIN_STRENGTH }
    }

    @Synchronized
    fun save(items: List<ManagedDitLora>) {
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư mục LoRA của model.")
        }
        val currentFiles = loraDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) }
            .filter { isInsideLoraDirectory(it) }.associateBy { it.name }
        val oldSettings = readSavedSettings()
        val payload = JSONObject().put(
            MANAGER_SETTINGS_KEY,
            oldSettings.optJSONObject(MANAGER_SETTINGS_KEY) ?: JSONObject().put("enabled", false)
        )
        items.distinctBy { it.fileName }.forEach { item ->
            if (currentFiles.containsKey(item.fileName) && isSafeBaseName(item.fileName)) {
                payload.put(item.fileName, JSONObject()
                    .put("enabled", item.enabled)
                    .put("strength", item.strength.coerceIn(MIN_STRENGTH, MAX_STRENGTH).toDouble()))
            }
        }
        writeSettingsAtomically(payload)
    }

    private fun writeSettingsAtomically(payload: JSONObject) {
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư mục LoRA của model.")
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
        try {
            Files.move(
                tmp.toPath(),
                configFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), configFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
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
            updated += ManagedDitLora(destination.name, false, 1.0f, destination.length())
            save(updated)
            return destination.name
        } catch (error: Exception) {
            part.delete()
            throw error
        }
    }

    /**
     * Downloads a catalog LoRA from Hugging Face into this model's private loras/ folder.
     * Only HTTPS links hosted at huggingface.co are accepted; redirected CDN downloads
     * are followed by HttpURLConnection. The same Safetensors/architecture validation
     * as manual imports is always applied before the file becomes visible to the engine.
     */
    @Synchronized
    fun downloadFromUrl(
        downloadUrl: String,
        suggestedFileName: String,
        initialStrength: Float = 1.0f,
        expectedSha256: String? = null
    ): String {
        val parsed = runCatching { URL(downloadUrl) }
            .getOrElse { throw IOException("Đường dẫn tải LoRA không hợp lệ.", it) }
        if (!parsed.protocol.equals("https", ignoreCase = true) ||
            !parsed.host.equals("huggingface.co", ignoreCase = true) ||
            parsed.userInfo != null) {
            throw IOException("Chỉ chấp nhận liên kết HTTPS trực tiếp từ Hugging Face.")
        }
        if (!suggestedFileName.endsWith(".safetensors", ignoreCase = true)) {
            throw IOException("Thư viện chỉ cho phép tải LoRA .safetensors.")
        }
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư mục LoRA của model.")
        }

        val destination = uniqueDestination(sanitizeFileName(suggestedFileName))
        val part = File(loraDir, destination.name + ".part")
        var connection: HttpURLConnection? = null
        try {
            connection = parsed.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 20_000
            connection.readTimeout = 45_000
            connection.setRequestProperty("User-Agent", "MyAI-Android/1.0 LoRA-Downloader")
            connection.connect()

            val response = connection.responseCode
            if (response !in 200..299) {
                throw IOException("Máy chủ Hugging Face trả về HTTP " + response + ".")
            }
            val expectedLength = connection.contentLengthLong
            if (expectedLength > MAX_FILE_BYTES) {
                throw IOException("LoRA vượt giới hạn 2 GB.")
            }

            var copied = 0L
            connection.inputStream.use { input ->
                BufferedInputStream(input).use { buffered ->
                    BufferedOutputStream(FileOutputStream(part)).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = buffered.read(buffer)
                            if (count < 0) break
                            copied += count
                            if (copied > MAX_FILE_BYTES) {
                                throw IOException("LoRA vượt giới hạn 2 GB.")
                            }
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                    }
                }
            }
            if (copied < MIN_FILE_BYTES) {
                throw IOException("Tệp tải về quá nhỏ để là một LoRA hợp lệ.")
            }
            if (expectedLength >= 0L && copied != expectedLength) {
                throw IOException("Tệp tải về chưa đầy đủ. Hãy thử tải lại.")
            }

            if (!expectedSha256.isNullOrBlank()) verifySha256(part, expectedSha256)
            validateSafetensorsLoraHeader(part)
            if (!part.renameTo(destination)) {
                throw IOException("Không thể lưu LoRA vào bộ nhớ ứng dụng.")
            }
            val updated = list().filterNot { it.fileName == destination.name }.toMutableList()
            updated += ManagedDitLora(destination.name, false, initialStrength.coerceIn(MIN_STRENGTH, MAX_STRENGTH), destination.length())
            save(updated)
            return destination.name
        } catch (error: Exception) {
            part.delete()
            throw error
        } finally {
            connection?.disconnect()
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

    /**
     * Accepts either stable-diffusion.cpp's native lora_down/lora_up naming or
     * the Diffusers/PEFT lora_A/lora_B naming used by ChatR Qwen Image adapters.
     * PEFT tensor data is unchanged; only Safetensors header keys are remapped.
     */
    internal fun verifySha256(file: File, expectedSha256: String) {
        val expected = expectedSha256.trim().lowercase()
        if (!expected.matches(Regex("[0-9a-f]{64}"))) {
            throw IOException("SHA-256 mong đợi không hợp lệ.")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        if (actual != expected) {
            throw IOException("SHA-256 LoRA không khớp. Tệp tải về có thể đã thay đổi hoặc bị lỗi.")
        }
    }

    internal fun validateSafetensorsLoraHeader(file: File) {
        if (!modelAdapter.runtimeEnabled) throw IOException(modelAdapter.statusMessage)
        val (oldHeaderLength, header) = readSafetensorsHeader(file)
        validateTensorDescriptors(header, file.length() - 8L - oldHeaderLength)
        val metadata = header.optJSONObject("__metadata__")
        val peftA = linkedMapOf<String, JSONObject>()
        val peftB = linkedMapOf<String, JSONObject>()
        val peftAlpha = linkedMapOf<String, JSONObject>()
        val nativeDown = linkedMapOf<String, JSONObject>()
        val nativeUp = linkedMapOf<String, JSONObject>()
        val auxiliary = linkedMapOf<String, JSONObject>()
        val keys = header.keys()

        while (keys.hasNext()) {
            val key = keys.next()
            if (key == "__metadata__") continue
            val tensor = header.optJSONObject(key)
                ?: throw IOException("Safetensors có tensor descriptor không hợp lệ.")
            if (!tensor.has("shape") || !tensor.has("data_offsets")) {
                throw IOException("Tensor LoRA thiếu shape hoặc data_offsets.")
            }

            if (key.endsWith(".alpha")) {
                val alphaBase = key.removeSuffix(".alpha")
                if (peftAlpha.put(alphaBase, tensor) != null) {
                    throw IOException("LoRA có tensor alpha bị trùng: " + alphaBase)
                }
                // Keep a normalized copy for native-format adapters too. PEFT
                // adapters consume the scalar through peftAlpha when paired.
                auxiliary[key.removePrefix("lora.")] = tensor
                continue
            }

            val peftSuffix = when {
                key.endsWith(".lora_A.weight") -> ".lora_A.weight"
                key.endsWith(".lora_B.weight") -> ".lora_B.weight"
                key.endsWith(".lora_A.default.weight") -> ".lora_A.default.weight"
                key.endsWith(".lora_B.default.weight") -> ".lora_B.default.weight"
                else -> null
            }
            if (peftSuffix != null) {
                val base = key.removeSuffix(peftSuffix)
                val destination = if (peftSuffix.contains("lora_A")) peftA else peftB
                if (destination.put(base, tensor) != null) {
                    throw IOException("LoRA có tensor A/B bị trùng: " + base)
                }
                continue
            }

            val nativeKey = key.removePrefix("lora.")
            val downSuffix = when {
                nativeKey.endsWith(".lora_down.weight") -> ".lora_down.weight"
                nativeKey.endsWith(".lora_down") -> ".lora_down"
                else -> null
            }
            val upSuffix = when {
                nativeKey.endsWith(".lora_up.weight") -> ".lora_up.weight"
                nativeKey.endsWith(".lora_up") -> ".lora_up"
                else -> null
            }
            when {
                downSuffix != null -> {
                    val base = nativeKey.removeSuffix(downSuffix)
                    if (base.isBlank() || nativeDown.put(base, tensor) != null) {
                        throw IOException("LoRA có tensor lora_down bị trùng hoặc thiếu tên module: " + key)
                    }
                }
                upSuffix != null -> {
                    val base = nativeKey.removeSuffix(upSuffix)
                    if (base.isBlank() || nativeUp.put(base, tensor) != null) {
                        throw IOException("LoRA có tensor lora_up bị trùng hoặc thiếu tên module: " + key)
                    }
                }
                nativeKey.endsWith(".alpha") || nativeKey.endsWith(".scale") -> {
                    if (auxiliary.put(nativeKey, tensor) != null) {
                        throw IOException("LoRA có tensor scale/alpha bị trùng: " + key)
                    }
                }
                else -> throw IOException("Định dạng LoRA chưa được hỗ trợ: " + key)
            }
        }

        if (peftA.isNotEmpty() || peftB.isNotEmpty()) {
            if (nativeDown.isNotEmpty() || nativeUp.isNotEmpty()) {
                throw IOException("Không trộn tensor PEFT A/B và native down/up trong cùng một LoRA.")
            }
            if (DitLoraTensorFormat.QWEN_DIFFUSERS_PEFT !in modelAdapter.supportedFormats) {
                throw IOException("Định dạng Diffusers/PEFT chưa được hỗ trợ cho ${modelAdapter.architectureLabel}.")
            }
            if (peftA.keys != peftB.keys || peftA.isEmpty()) {
                throw IOException("LoRA PEFT phải có đủ cặp lora_A và lora_B.")
            }
            if (peftAlpha.keys.any { !peftA.containsKey(it) }) {
                throw IOException("Tensor alpha không khớp với cặp lora_A/lora_B.")
            }
            val normalized = JSONObject()
            if (metadata != null) normalized.put("__metadata__", metadata)
            peftA.forEach { (base, downTensor) ->
                val upTensor = peftB[base] ?: throw IOException("Thiếu lora_B cho " + base)
                validatePeftPairShapes(base, downTensor, upTensor)
                val module = modelAdapter.normalizePeftModule(base)
                // stable-diffusion.cpp appends ".lora_down/.lora_up" to the
                // complete base tensor name, including its ".weight" suffix.
                // stable-diffusion.cpp looks up adapter tensors with a leading
                // "lora." namespace (see LoraModel::get_lora_weight_diff).
                // Without it the file imports successfully but every tensor is unused.
                val downName = "lora." + module + ".weight.lora_down"
                val upName = "lora." + module + ".weight.lora_up"
                if (normalized.has(downName) || normalized.has(upName)) {
                    throw IOException("Tên tensor LoRA bị trùng sau chuẩn hóa.")
                }
                normalized.put(downName, downTensor)
                normalized.put(upName, upTensor)

                peftAlpha[base]?.let { alphaTensor ->
                    validatePeftAlphaShape(base, alphaTensor)
                    val alphaName = "lora." + module + ".weight.alpha"
                    if (normalized.has(alphaName)) {
                        throw IOException("Tensor alpha bị trùng sau chuẩn hóa: " + base)
                    }
                    normalized.put(alphaName, alphaTensor)
                }
            }
            rewriteSafetensorsHeader(file, oldHeaderLength, normalized)
            return
        }

        if (DitLoraTensorFormat.STABLE_DIFFUSION_CPP !in modelAdapter.supportedFormats) {
            throw IOException("Định dạng LoRA native chưa được đăng ký cho ${modelAdapter.architectureLabel}.")
        }
        if (nativeDown.isEmpty() || nativeDown.keys != nativeUp.keys) {
            throw IOException("LoRA phải có đủ cặp tensor lora_down/lora_up hoặc lora_A/lora_B.")
        }
        val normalized = JSONObject()
        if (metadata != null) normalized.put("__metadata__", metadata)
        nativeDown.forEach { (base, downTensor) ->
            val upTensor = nativeUp[base] ?: throw IOException("Thiếu lora_up cho " + base)
            validatePeftPairShapes(base, downTensor, upTensor)
            val downName = "lora." + base + ".lora_down"
            val upName = "lora." + base + ".lora_up"
            if (normalized.has(downName) || normalized.has(upName)) {
                throw IOException("Tên tensor native LoRA bị trùng sau chuẩn hóa: " + base)
            }
            normalized.put(downName, downTensor)
            normalized.put(upName, upTensor)
        }
        auxiliary.forEach { (name, tensor) -> normalized.put("lora." + name, tensor) }
        if (normalized.length() <= 1) {
            throw IOException("Không tìm thấy tensor LoRA hợp lệ.")
        }
        rewriteSafetensorsHeader(file, oldHeaderLength, normalized)
    }

    private fun validatePeftAlphaShape(base: String, alphaTensor: JSONObject) {
        val shape = alphaTensor.optJSONArray("shape")
        if (shape != null && (shape.length() > 1 ||
                (shape.length() == 1 && shape.optInt(0, -1) != 1))) {
            throw IOException("Alpha LoRA phải là một giá trị vô hướng: " + base)
        }
        val dtype = alphaTensor.optString("dtype", "")
        if (dtype !in setOf("F32", "F16", "BF16", "F64")) {
            throw IOException("Kiểu dữ liệu alpha LoRA không được hỗ trợ: " + base)
        }
    }

    private fun validatePeftPairShapes(
        base: String,
        downTensor: JSONObject,
        upTensor: JSONObject
    ) {
        val downShape = downTensor.optJSONArray("shape")
        val upShape = upTensor.optJSONArray("shape")
        if (downShape == null || upShape == null || downShape.length() != 2 || upShape.length() != 2) {
            throw IOException("LoRA chỉ hỗ trợ tensor tuyến tính 2D: " + base)
        }
        if (downShape.optInt(0, -1) <= 0 || downShape.optInt(1, -1) <= 0 ||
            upShape.optInt(0, -1) <= 0 || upShape.optInt(1, -1) <= 0 ||
            downShape.optInt(0, -1) != upShape.optInt(1, -1)) {
            throw IOException("Rank lora_down/lora_up không khớp: " + base)
        }
    }

    private fun validateTensorDescriptors(header: JSONObject, payloadBytes: Long) {
        data class Range(val start: Long, val end: Long)
        val ranges = mutableListOf<Range>()
        val keys = header.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key == "__metadata__") continue
            val tensor = header.optJSONObject(key)
                ?: throw IOException("Tensor descriptor không hợp lệ: " + key)
            val shape = tensor.optJSONArray("shape")
                ?: throw IOException("Tensor thiếu shape: " + key)
            val offsets = tensor.optJSONArray("data_offsets")
                ?: throw IOException("Tensor thiếu data_offsets: " + key)
            if (offsets.length() != 2) throw IOException("data_offsets không hợp lệ: " + key)
            val start = offsets.optLong(0, -1L)
            val end = offsets.optLong(1, -1L)
            if (start < 0L || end < start || end > payloadBytes) {
                throw IOException("Tensor vượt khỏi vùng dữ liệu Safetensors: " + key)
            }
            val bytesPerElement = when (tensor.optString("dtype", "")) {
                "F64", "I64", "U64" -> 8L
                "F32", "I32", "U32" -> 4L
                "F16", "BF16", "I16", "U16" -> 2L
                "I8", "U8", "BOOL" -> 1L
                else -> throw IOException("Kiểu tensor không được hỗ trợ: " + key)
            }
            var elements = 1L
            for (i in 0 until shape.length()) {
                val dimension = shape.optLong(i, -1L)
                if (dimension < 0L || (dimension > 0L && elements > Long.MAX_VALUE / dimension)) {
                    throw IOException("Shape tensor không hợp lệ: " + key)
                }
                elements *= dimension
            }
            if (elements > Long.MAX_VALUE / bytesPerElement ||
                end - start != elements * bytesPerElement) {
                throw IOException("Kích thước dữ liệu tensor không khớp shape: " + key)
            }
            ranges += Range(start, end)
        }
        ranges.sortBy { it.start }
        for (i in 1 until ranges.size) {
            if (ranges[i].start < ranges[i - 1].end) {
                throw IOException("Các vùng tensor Safetensors bị chồng lấn.")
            }
        }
    }

    internal fun readSafetensorsHeader(file: File): Pair<Long, JSONObject> {
        FileInputStream(file).use { input ->
            val prefix = ByteArray(8)
            readFully(input, prefix)
            val headerLength = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN).long
            if (headerLength <= 1L || headerLength > MAX_HEADER_BYTES ||
                headerLength > file.length() - 8L) {
                throw IOException("Header safetensors không hợp lệ.")
            }
            val headerBytes = ByteArray(headerLength.toInt())
            readFully(input, headerBytes)
            val header = runCatching { JSONObject(String(headerBytes, StandardCharsets.UTF_8)) }
                .getOrElse { throw IOException("Không đọc được header safetensors.", it) }
            return headerLength to header
        }
    }

    private fun rewriteSafetensorsHeader(file: File, oldHeaderLength: Long, header: JSONObject) {
        val rawJson = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawJson.size % 8) % 8
        val newHeaderBytes = rawJson + ByteArray(padding) { 0x20 }
        if (newHeaderBytes.size > MAX_HEADER_BYTES) throw IOException("Header LoRA sau chuẩn hóa quá lớn.")

        val temporary = File(file.parentFile, file.name + ".normalized")
        val backup = File(file.parentFile, file.name + ".backup")
        try {
            FileInputStream(file).use { input ->
                val oldPrefix = ByteArray(8)
                readFully(input, oldPrefix)
                val actualOldLength = ByteBuffer.wrap(oldPrefix).order(ByteOrder.LITTLE_ENDIAN).long
                if (actualOldLength != oldHeaderLength) throw IOException("Safetensors đã thay đổi trong lúc nhập.")
                skipFully(input, oldHeaderLength)
                FileOutputStream(temporary).use { output ->
                    val newPrefix = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                        .putLong(newHeaderBytes.size.toLong()).array()
                    output.write(newPrefix)
                    output.write(newHeaderBytes)
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }

            if (backup.exists() && !backup.delete()) throw IOException("Không dọn được bản sao tạm.")
            if (!file.renameTo(backup)) throw IOException("Không thể tạo bản sao an toàn trước khi chuẩn hóa.")
            if (!temporary.renameTo(file)) {
                backup.renameTo(file)
                throw IOException("Không thể hoàn tất chuẩn hóa LoRA.")
            }
            backup.delete()
        } catch (error: Exception) {
            temporary.delete()
            if (!file.exists() && backup.exists()) backup.renameTo(file)
            throw error
        }
    }

    private fun skipFully(input: FileInputStream, byteCount: Long) {
        var remaining = byteCount
        val scratch = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = input.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (read < 0) throw IOException("Safetensors payload bị cắt cụt.")
                remaining -= read.toLong()
            }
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
        private const val MANAGER_SETTINGS_KEY = "__manager"
        private const val MIN_FILE_BYTES = 256L
        private const val MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_HEADER_BYTES = 16L * 1024L * 1024L
        private const val MIN_STRENGTH = 0.0f
        private const val MAX_STRENGTH = 2.0f
    }
}
