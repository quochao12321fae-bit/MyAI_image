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
import java.security.MessageDigest
import java.net.HttpURLConnection
import java.net.URL

enum class DitLoraCompatibilityStatus { VERIFIED, EXPERIMENTAL, UNKNOWN, INCOMPATIBLE }

data class ManagedDitLora(
    val fileName: String,
    val enabled: Boolean,
    val strength: Float,
    val sizeBytes: Long,
    val compatibilityStatus: DitLoraCompatibilityStatus = DitLoraCompatibilityStatus.UNKNOWN,
    val compatibilityMessage: String = "Chưa xác minh model đích.",
    val runtimeSupported: Boolean = true,
    val runtimeSupportMessage: String = "",
    val runtimeVerified: Boolean = false,
    val verifiedSha256: String = "",
    val verifiedImageSha256: String = "",
    val verifiedAtMs: Long = 0L,
    val verifiedModelId: String = ""
)

data class DitLoraModelAssessment(
    val modelId: String,
    val modelLabel: String,
    val status: DitLoraCompatibilityStatus,
    val explanation: String
)

/** Per-model private storage and validation for imported DiT LoRA adapters. */
class DitLoraRepository(
    private val modelDir: File,
    sharedLoraDir: File? = null
) {
    // Both Qwen checkpoints point to the same physical adapter directory.
    // Per-model enable/strength settings remain isolated in modelDir.
    private val legacyLoraDir = File(modelDir, "loras")
    private val loraDir = sharedLoraDir ?: legacyLoraDir
    private val configFile = File(modelDir, CONFIG_FILE_NAME)
    private val architectureAdapter = DitLoraAdapterRegistry.forModel(modelDir.name)

    init {
        migrateLegacyStorage()
    }

    /** One-time, non-destructive migration from the former per-model folder. */
    private fun migrateLegacyStorage() {
        if (loraDir.canonicalFile == legacyLoraDir.canonicalFile) return
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư viện LoRA dùng chung.")
        }
        if (!legacyLoraDir.isDirectory) return
        legacyLoraDir.listFiles().orEmpty().filter { it.isFile }.forEach { old ->
            if (old.name == CONFIG_FILE_NAME) {
                if (!configFile.exists()) old.copyTo(configFile, overwrite = false)
            } else if (old.extension.equals("safetensors", ignoreCase = true)) {
                val target = File(loraDir, old.name)
                if (!target.exists()) old.copyTo(target, overwrite = false)
            }
        }
    }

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
                val compatibility = compatibilityFor(file)
                val installedNames = loraDir.listFiles().orEmpty()
                    .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) }
                    .map { it.name }.toSet()
                val omniBaseFile = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
                val turboFiles = setOf(
                    "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
                    "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
                )
                // The Omni checkpoint already contains Omni v0.2 merged. The RaymondJ
                // checkpoint is the untouched Qwen base, so it needs Omni v0.2 plus
                // exactly one Turbo companion when using the 8/4-step recipe.
                val isMergedOmniCheckpoint = modelDir.name == "qwen_image_2_1_omni"
                val needsOmniCompanion = modelDir.name in setOf(
                    "qwen_image_2_1", "qwen_image_2_1_uncensored_gguf"
                ) && file.name in turboFiles && omniBaseFile !in installedNames
                val hasBrokenPair = (file.name == omniBaseFile && isMergedOmniCheckpoint) ||
                    needsOmniCompanion
                // Compatibility with a checkpoint is not proof of runtime tensor application. Never auto-enable an adapter.
                val defaultEnabled = false
                val savedEnabled = settings?.optBoolean("enabled", defaultEnabled) ?: defaultEnabled
                val storedVerifiedHash = settings?.optString("verified_sha256").orEmpty()
                val exactRuntimePass = settings?.optBoolean("runtime_verified", false) == true &&
                    storedVerifiedHash.matches(Regex("(?i)^[0-9a-f]{64}$")) &&
                    sha256File(file).equals(storedVerifiedHash, ignoreCase = true) &&
                    modelDir.name == settings?.optString("verified_model_id")
                val runtimeSupportedForFile = architectureAdapter.runtimeEnabled ||
                    (exactRuntimePass && settings?.optBoolean("runtime_supported", false) == true)
                ManagedDitLora(
                    fileName = file.name,
                    enabled = savedEnabled &&
                        compatibility.first != DitLoraCompatibilityStatus.INCOMPATIBLE &&
                        !hasBrokenPair,
                    strength = (settings?.optDouble("strength", 1.0) ?: 1.0)
                        .toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH),
                    sizeBytes = file.length(),
                    compatibilityStatus = compatibility.first,
                    compatibilityMessage = when {
                        compatibility.first == DitLoraCompatibilityStatus.INCOMPATIBLE ->
                            compatibility.second
                        hasBrokenPair ->
                            "Tự tắt vì thiếu adapter bắt buộc của cặp LoRA."
                        else -> compatibility.second
                    },
                    runtimeSupported = runtimeSupportedForFile,
                    runtimeSupportMessage = if (exactRuntimePass && runtimeSupportedForFile && !architectureAdapter.runtimeEnabled) {
                        "Đã xác minh native trên đúng model và đúng SHA-256 adapter."
                    } else architectureAdapter.statusMessage,
                    runtimeVerified = exactRuntimePass && runtimeSupportedForFile,
                    verifiedSha256 = settings?.optString("verified_sha256").orEmpty(),
                    verifiedImageSha256 = settings?.optString("verified_image_sha256").orEmpty(),
                    verifiedAtMs = settings?.optLong("verified_at_ms", 0L) ?: 0L,
                    verifiedModelId = settings?.optString("verified_model_id").orEmpty()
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

    /** Return one adapter for a controlled real-image inference test, bypassing only the user's OFF switches. */
    @Synchronized
    fun loadForRuntimeVerification(fileName: String, strength: Float = 1.0f): ManagedDitLora {
        DitLoraAdapterRegistry.requireProbe(modelDir.name)
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        val file = File(loraDir, fileName)
        if (!isInsideLoraDirectory(file) || !file.isFile) {
            throw IOException("Không tìm thấy LoRA cần kiểm tra: $fileName")
        }
        validateSafetensorsLoraHeader(file)
        val compatibility = compatibilityFor(file)
        if (compatibility.first == DitLoraCompatibilityStatus.INCOMPATIBLE) {
            throw IOException(compatibility.second)
        }
        return ManagedDitLora(
            fileName = file.name,
            enabled = false,
            strength = strength.coerceIn(MIN_STRENGTH, MAX_STRENGTH),
            sizeBytes = file.length(),
            compatibilityStatus = compatibility.first,
            compatibilityMessage = compatibility.second,
            runtimeSupported = true,
            runtimeSupportMessage = architectureAdapter.statusMessage,
            verifiedSha256 = sha256File(file)
        )
    }

    /**
     * Return the selected candidate plus any model-recipe companions required for a valid test.
     * Every returned adapter is passed to native and must independently achieve full tensor coverage.
     */
    @Synchronized
    fun loadVerificationAdapters(fileName: String): List<ManagedDitLora> {
        val candidate = loadForRuntimeVerification(fileName)
        val normalized = fileName.lowercase()
        val omniBase = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
        val turboFiles = setOf(
            "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
            "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
        )
        val requiredName = when {
            modelDir.name in setOf("qwen_image_2_1", "qwen_image_2_1_uncensored_gguf") &&
                normalized in turboFiles -> omniBase
            modelDir.name == "qwen_image_2_1_turbo" &&
                normalized == "q2.1_id_lora.safetensors" -> "Q2.1_Quality_lora.safetensors"
            else -> null
        } ?: return listOf(candidate)

        val actualName = loraDir.listFiles().orEmpty()
            .firstOrNull { it.isFile && it.name.equals(requiredName, ignoreCase = true) }
            ?.name ?: requiredName
        val companion = loadForRuntimeVerification(actualName, strength = 1.0f)
        return listOf(candidate, companion)
    }

    /** Promote only a real image result with complete native tensor coverage. */
    @Synchronized
    fun markRuntimeVerified(
        fileName: String,
        imageSha256: String,
        appliedTensors: Int,
        compatibleTensors: Int,
        skippedTensors: Int,
        expectedAdapterSha256: String? = null
    ) {
        DitLoraAdapterRegistry.requireProbe(modelDir.name)
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        if (appliedTensors <= 0 || appliedTensors != compatibleTensors || skippedTensors != 0) {
            throw IOException("Từ chối xác minh LoRA: native tensor coverage không đầy đủ.")
        }
        if (!imageSha256.matches(Regex("(?i)^[0-9a-f]{64}$"))) {
            throw IOException("Ảnh test không có SHA-256 hợp lệ.")
        }
        val file = File(loraDir, fileName)
        if (!isInsideLoraDirectory(file) || !file.isFile) {
            throw IOException("Không tìm thấy LoRA cần xác minh.")
        }
        validateSafetensorsLoraHeader(file)
        val currentAdapterSha256 = sha256File(file)
        if (!expectedAdapterSha256.isNullOrBlank() &&
            !currentAdapterSha256.equals(expectedAdapterSha256, ignoreCase = true)) {
            throw IOException("Tệp LoRA đã thay đổi trong lúc test; kết quả không thể xác minh.")
        }
        val payload = readSavedSettings()
        val item = payload.optJSONObject(fileName) ?: JSONObject()
        item.put("enabled", false)
        item.put("runtime_supported", true)
        item.put("runtime_verified", true)
        item.put("verified_sha256", currentAdapterSha256)
        item.put("verified_image_sha256", imageSha256.lowercase())
        item.put("verified_at_ms", System.currentTimeMillis())
        item.put("verified_model_id", modelDir.name)
        item.put("verified_applied_tensors", appliedTensors)
        item.put("verified_compatible_tensors", compatibleTensors)
        item.put("verified_skipped_tensors", skippedTensors)
        payload.put(fileName, item)
        writeSettingsAtomically(payload)
    }

    @Synchronized
    fun runtimeAdapterSupported(): Boolean =
        architectureAdapter.runtimeEnabled || list().any { it.runtimeSupported && it.runtimeVerified }

    @Synchronized
    fun runtimeAdapterStatus(): String {
        val promoted = list().firstOrNull { it.runtimeSupported && it.runtimeVerified }
        return if (promoted != null && !architectureAdapter.runtimeEnabled) {
            "Đã xác minh mapping native trên ${modelDir.name} bằng inference thật."
        } else architectureAdapter.statusMessage
    }

    @Synchronized
    fun setUseLoraEnabled(enabled: Boolean) {
        val payload = readSavedSettings()
        val manager = payload.optJSONObject(MANAGER_SETTINGS_KEY) ?: JSONObject()
        manager.put("enabled", enabled)
        payload.put(MANAGER_SETTINGS_KEY, manager)
        writeSettingsAtomically(payload)
    }

    /**
     * Legacy migration hook retained for callers from older builds.
     * Importing or recognizing an adapter must never silently activate it:
     * the user must explicitly enable both the adapter and the model-level switch.
     */
    @Synchronized
    fun activatePreviouslyInstalledAnatomyAdapters(): List<String> {
        val payload = readSavedSettings()
        val manager = payload.optJSONObject(MANAGER_SETTINGS_KEY) ?: JSONObject()
        if (manager.optBoolean(ANATOMY_ACTIVATION_MIGRATION_KEY, false)) {
            return emptyList()
        }

        manager.put(ANATOMY_ACTIVATION_MIGRATION_KEY, true)
        payload.put(MANAGER_SETTINGS_KEY, manager)
        writeSettingsAtomically(payload)
        return emptyList()
    }

    @Synchronized
    fun loadActive(): List<ManagedDitLora> {
        if (!isUseLoraEnabled()) return emptyList()
        // Legacy or stale enabled flags must not block plain image generation.
        // Only adapters proven on this exact model and exact file bytes reach native.
        val active = list().filter {
            it.enabled && it.strength > 0.0f && it.runtimeSupported && it.runtimeVerified
        }
        // The native DiT ABI and upstream engine accept at most eight adapters.
        // Enforce the same limit here so users get an actionable error before
        // the request reaches native generation.
        if (active.size > MAX_ACTIVE_LORAS) {
            throw IOException(
                "Qwen Image chỉ nhận tối đa $MAX_ACTIVE_LORAS LoRA cùng lúc; hiện đang bật ${active.size}. " +
                    "Hãy tắt bớt adapter hoặc đặt strength về 0."
            )
        }
        active.firstOrNull {
            it.compatibilityStatus == DitLoraCompatibilityStatus.INCOMPATIBLE
        }?.let {
            throw IOException("Không thể áp dụng ${it.fileName}: ${it.compatibilityMessage}")
        }
        val activeNames = active.map { it.fileName }.toSet()
        val turbo8File = "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors"
        val turbo4File = "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
        val selectedTurboAdapters = activeNames.intersect(setOf(turbo8File, turbo4File))
        if (selectedTurboAdapters.size > 1) {
            throw IOException("Chỉ được bật một Turbo LoRA tại một thời điểm: chọn 8 bước hoặc 4 bước, không bật cả hai.")
        }
        if (selectedTurboAdapters.isNotEmpty() && modelDir.name !in setOf(
                "qwen_image_2_1", "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"
            )) {
            throw IOException("ChatR Labs Omni Turbo 8/4-step chỉ dành cho các checkpoint Qwen Image 2.1 đã được khai báo; model hiện tại không được hỗ trợ.")
        }
        if (selectedTurboAdapters.isNotEmpty() &&
            modelDir.name in setOf("qwen_image_2_1", "qwen_image_2_1_uncensored_gguf") &&
            "chatrlabs-omni-lora-v0.2-bf16.safetensors" !in activeNames) {
            throw IOException("Qwen Image 2.1 Base cần bật thêm Omni v0.2 ở strength 1.0 trước khi dùng Turbo 8/4 bước.")
        }
        if (modelDir.name == "qwen_image_2_1_omni" &&
            "chatrlabs-omni-lora-v0.2-bf16.safetensors" in activeNames) {
            throw IOException("Omni v0.2 đã được merge sẵn trong checkpoint; hãy tắt adapter này để tránh áp dụng hai lần.")
        }
        if (modelDir.name in setOf("qwen_image_2_1", "qwen_image_2_1_uncensored_gguf") &&
            "chatrlabs-omni-lora-v0.2-bf16.safetensors" in activeNames) {
            val omni = active.first { it.fileName == "chatrlabs-omni-lora-v0.2-bf16.safetensors" }
            if (kotlin.math.abs(omni.strength - 1.0f) > 0.0001f) {
                throw IOException("Omni v0.2 yêu cầu strength 1.00 để giữ đúng recipe đã công bố.")
            }
        }
        // Mayradai ID was trained in the author's Turbo workflow with Quality at 1.0.
        // Do not silently run a materially different single-adapter configuration.
        if (modelDir.name == "qwen_image_2_1_turbo" && active.any { it.fileName.equals("q2.1_id_lora.safetensors", ignoreCase = true) }) {
            val quality = active.firstOrNull { it.fileName.equals("q2.1_quality_lora.safetensors", ignoreCase = true) }
                ?: throw IOException("Mayradai ID cần bật đồng thời Q2.1_Quality_lora.safetensors trên Qwen Turbo.")
            if (kotlin.math.abs(quality.strength - 1.0f) > 0.0001f) {
                throw IOException("Mayradai ID yêu cầu Quality LoRA ở strength 1.00; hiện tại là " + quality.strength + ".")
            }
        }
        val fusalFamily = setOf(
            "fusal-qwen-image-2.1-style-hires-exact-r56.safetensors",
            "fusal-qwen-image-2.1-v3-exact-r80.safetensors",
            "fusal-qwen-image-2.1-v4-preview-r80.safetensors",
            "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors"
        )
        if (activeNames.intersect(fusalFamily).size > 1) {
            throw IOException("Chỉ bật một phiên bản FUSAL tại một thời điểm; các bản V2/V3/V4/Turbo không được chồng lên nhau.")
        }
        // For the original RaymondJ Q4 checkpoint, the published v0.2 recipe
        // requires Omni main + exactly one Turbo companion. The merged Omni
        // checkpoint must use only its Turbo companion. These constraints are
        // checked before files are handed to native code.
        // Re-validate every active file immediately before it reaches native code.
        // This catches truncated or externally replaced shared files.
        active.forEach { item ->
            val file = File(loraDir, item.fileName)
            if (!isInsideLoraDirectory(file) || !file.isFile) {
                throw IOException("Không tìm thấy LoRA hợp lệ: ${item.fileName}")
            }
            validateSafetensorsLoraHeader(file)
        }
        return active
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
        val selectedNames = items.filter { it.enabled }.map { it.fileName }.toSet()
        val omniBaseFile = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
        val turboFiles = setOf(
            "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
            "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
        )
        items.distinctBy { it.fileName }.forEach { item ->
            if (currentFiles.containsKey(item.fileName) && isSafeBaseName(item.fileName)) {
                // On the untouched RaymondJ checkpoint, never persist an active Turbo
                // adapter without its Omni v0.2 companion already installed and selected.
                val dependencyReady = modelDir.name !in setOf("qwen_image_2_1", "qwen_image_2_1_uncensored_gguf") ||
                    item.fileName !in turboFiles ||
                    (currentFiles.containsKey(omniBaseFile) && omniBaseFile in selectedNames)
                payload.put(item.fileName, JSONObject()
                    .put("enabled", item.enabled && item.runtimeSupported && item.runtimeVerified && dependencyReady)
                    .put("strength", item.strength.coerceIn(MIN_STRENGTH, MAX_STRENGTH).toDouble())
                    .put("runtime_supported", item.runtimeSupported)
                    .put("runtime_verified", item.runtimeVerified && item.runtimeSupported)
                    .put("verified_sha256", item.verifiedSha256)
                    .put("verified_image_sha256", item.verifiedImageSha256)
                    .put("verified_at_ms", item.verifiedAtMs)
                    .put("verified_model_id", item.verifiedModelId))
            }
        }
        writeSettingsAtomically(payload)
    }

    private fun writeSettingsAtomically(payload: JSONObject) {
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư mục LoRA của model.")
        }
        val configParent = configFile.parentFile
            ?: throw IOException("Không xác định được thư mục cấu hình LoRA.")
        if (!configParent.exists() && !configParent.mkdirs()) {
            throw IOException("Không tạo được thư mục cấu hình LoRA.")
        }
        // Settings are per-model even though adapter bytes are shared. Keep the
        // temporary file beside this model's config to avoid Base/Turbo write races.
        val tmp = File(configParent, CONFIG_FILE_NAME + ".part")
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

    private fun canonicalAnatomyFileName(fileName: String): String {
        val normalized = fileName.lowercase()
        val known = setOf(
            "nsfw_qwen_21.safetensors", "tumblr_2.1_v3.safetensors",
            "genitalia-anatomy-2.1-v1.safetensors", "femalenudityhelper_-_qwen_2.1.safetensors",
            "qwen21_fullbody_pass2_fp16.safetensors", "fullbody_pass2_fp16.safetensors",
            "qwen21_fullbody.safetensors", "qwen21_fullbody_pass2.safetensors",
            "pussy_concepts_qwen_image_2.1.safetensors"
        )
        if (normalized in known) return normalized
        // uniqueDestination appends _1, _2, ... only for duplicate imports.
        // Preserve meaningful version digits such as _21 in nsfw_qwen_21.
        val duplicate = Regex("^(.*)_([1-9][0-9]*)\\.safetensors$").matchEntire(normalized)
        val candidate = duplicate?.groupValues?.get(1)?.plus(".safetensors")
        return candidate?.takeIf { it in known } ?: normalized
    }

    private fun isKnownAnatomyAdapter(fileName: String): Boolean {
        return canonicalAnatomyFileName(fileName) in setOf(
            "genitalia-anatomy-2.1-v1.safetensors",
            "femalenudityhelper_-_qwen_2.1.safetensors",
            "qwen21_fullbody_pass2_fp16.safetensors",
            "fullbody_pass2_fp16.safetensors",
            "qwen21_fullbody.safetensors",
            "qwen21_fullbody_pass2.safetensors"
        )
    }

    private fun shouldActivateAfterExplicitInstall(fileName: String): Boolean {
        // Installation is not consent to change inference behavior.
        // Compatibility status only controls whether the user may opt in.
        return false
    }

    @Synchronized
    fun importFromUri(context: Context, uri: Uri): String {
        if (!loraDir.exists() && !loraDir.mkdirs()) throw IOException("Không tạo được thư mục LoRA của model.")
        val pickedName = queryDisplayName(context, uri)
        if (!pickedName.endsWith(".safetensors", ignoreCase = true)) {
            throw IOException("LoRA Qwen Image hiện chỉ nhận tệp .safetensors. Hãy chọn đúng tệp adapter, không chọn .ckpt/.bin/.zip.")
        }
        val destination = uniqueDestination(sanitizeFileName(pickedName))
        val part = File(loraDir, destination.name + ".part")
        var published = false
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
            published = true
            val activate = false
            val updated = list().filterNot { it.fileName == destination.name }.toMutableList()
            updated += ManagedDitLora(
                destination.name,
                enabled = activate,
                strength = 1.0f,
                sizeBytes = destination.length()
            )
            save(updated)
            if (activate) setUseLoraEnabled(true)
            return destination.name
        } catch (error: Exception) {
            part.delete()
            if (published) destination.delete()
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
        expectedSha256: String? = null,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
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
        var published = false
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
            val contentType = connection.contentType.orEmpty().lowercase()
            if (contentType.contains("text/html")) {
                throw IOException("Nguồn trả về trang HTML thay vì tệp Safetensors. Hãy kiểm tra lại mirror tải.")
            }
            val expectedLength = connection.contentLengthLong
            if (expectedLength > MAX_FILE_BYTES) {
                throw IOException("LoRA vượt giới hạn 2 GB.")
            }

            var copied = 0L
            var lastReportedPercent = -1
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
                            if (expectedLength > 0L) {
                                val percent = ((copied * 100L) / expectedLength)
                                    .toInt().coerceIn(0, 100)
                                if (percent != lastReportedPercent) {
                                    onProgress?.invoke(copied, expectedLength)
                                    lastReportedPercent = percent
                                }
                            } else if (copied == count.toLong() || copied % (256L * 1024L) < count) {
                                onProgress?.invoke(copied, -1L)
                            }
                        }
                        output.flush()
                    }
                }
            }
            onProgress?.invoke(copied, expectedLength)
            if (copied < MIN_FILE_BYTES) {
                throw IOException("Tệp tải về quá nhỏ để là một LoRA hợp lệ.")
            }
            if (expectedLength >= 0L && copied != expectedLength) {
                throw IOException("Tệp tải về chưa đầy đủ. Hãy thử tải lại.")
            }
            expectedSha256?.takeIf { it.isNotBlank() }?.let { expected ->
                if (!expected.matches(Regex("(?i)^[0-9a-f]{64}$"))) {
                    throw IOException("SHA-256 khai báo cho LoRA không hợp lệ.")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                part.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw IOException("SHA-256 LoRA không khớp nguồn. Tệp bị loại bỏ để tránh nạp weights sai/hỏng.")
                }
            }

            validateSafetensorsLoraHeader(part)
            if (!part.renameTo(destination)) {
                throw IOException("Không thể lưu LoRA vào bộ nhớ ứng dụng.")
            }
            published = true
            val activate = shouldActivateAfterExplicitInstall(destination.name)
            val updated = list().filterNot { it.fileName == destination.name }.toMutableList()
            updated += ManagedDitLora(
                destination.name,
                enabled = activate,
                strength = initialStrength.coerceIn(MIN_STRENGTH, MAX_STRENGTH),
                sizeBytes = destination.length()
            )
            save(updated)
            if (activate) setUseLoraEnabled(true)
            return destination.name
        } catch (error: Exception) {
            part.delete()
            if (published) destination.delete()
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
        // The adapter bytes are shared. Remove this model's selection first, and
        // only unlink the shared payload when no sibling model config references it.
        save(list().filterNot { it.fileName == fileName })
        val referencedBySibling = modelDir.parentFile?.listFiles().orEmpty()
            .filter { it.isDirectory && it.name != modelDir.name }
            .map { File(it, CONFIG_FILE_NAME) }
            .filter { it.isFile }
            .any { config ->
                runCatching { JSONObject(config.readText(StandardCharsets.UTF_8)).has(fileName) }
                    .getOrDefault(false)
            }
        if (!referencedBySibling && target.exists() && !target.delete()) {
            throw IOException("Không xóa được LoRA khỏi thư viện dùng chung.")
        }
    }

    /**
     * Removes one adapter from every model's selection and deletes every managed
     * copy (shared and legacy per-model folders). This is the global storage
     * manager action; the ordinary delete() above remains model-scoped.
     *
     * Unreadable selection files abort deletion so an adapter that may still be
     * referenced by a model is never unlinked accidentally.
     */
    @Synchronized
    fun deleteEverywhere(fileName: String): Long {
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        val target = File(loraDir, fileName)
        if (!isInsideLoraDirectory(target)) throw IllegalArgumentException("Đường dẫn LoRA không hợp lệ.")
        val storageRoot = modelDir.parentFile
            ?: throw IOException("Không xác định được thư mục model gốc.")
        val siblingDirs = storageRoot.listFiles().orEmpty()
            .filter { it.isDirectory && it.canonicalFile != loraDir.canonicalFile }

        // First remove the adapter selection from every existing per-model config.
        siblingDirs.forEach { siblingDir ->
            val siblingConfig = File(siblingDir, CONFIG_FILE_NAME)
            if (siblingConfig.isFile) {
                val siblingRepository = if (siblingDir.canonicalFile == modelDir.canonicalFile) {
                    this
                } else {
                    DitLoraRepository(siblingDir, loraDir)
                }
                val payload = siblingRepository.readSavedSettings()
                if (payload.has(fileName)) {
                    payload.remove(fileName)
                    siblingRepository.writeSettingsAtomically(payload)
                }
            }
        }

        // Also remove old per-model copies left behind by the non-destructive migration.
        var deletedBytes = 0L
        siblingDirs.forEach { siblingDir ->
            val legacyDir = File(siblingDir, "loras")
            val legacyFile = File(legacyDir, fileName)
            if (legacyFile.exists()) {
                val canonicalLegacyDir = legacyDir.canonicalFile
                val canonicalLegacyFile = legacyFile.canonicalFile
                if (canonicalLegacyFile.parentFile != canonicalLegacyDir) {
                    throw IOException("Đường dẫn LoRA legacy không hợp lệ.")
                }
                val length = legacyFile.length()
                if (!legacyFile.delete()) throw IOException("Không xóa được LoRA legacy: ${legacyFile.name}")
                deletedBytes += length
                if (legacyDir.listFiles().isNullOrEmpty()) legacyDir.delete()
            }
        }

        // Confirm that no model config still references the shared payload.
        siblingDirs.forEach { siblingDir ->
            val siblingConfig = File(siblingDir, CONFIG_FILE_NAME)
            if (siblingConfig.isFile) {
                val stillReferenced = try {
                    JSONObject(siblingConfig.readText(StandardCharsets.UTF_8)).has(fileName)
                } catch (error: Exception) {
                    throw IOException("Không thể xác minh cấu hình LoRA của ${siblingDir.name}; giữ nguyên file để an toàn.", error)
                }
                if (stillReferenced) {
                    throw IOException("LoRA vẫn được tham chiếu bởi model ${siblingDir.name}; chưa xóa file dùng chung.")
                }
            }
        }

        if (target.exists()) {
            val length = target.length()
            if (!target.delete()) throw IOException("Không xóa được LoRA khỏi thư viện dùng chung.")
            deletedBytes += length
        }
        return deletedBytes
    }

    /**
     * Analyze one imported adapter against the current model architecture.
     * Qwen keeps its per-checkpoint matrix; other DiTs are reported as UNKNOWN
     * until that exact architecture has a separately verified runtime adapter.
     */
    @Synchronized
    fun analyzeModelTargets(fileName: String): List<DitLoraModelAssessment> {
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        val file = File(loraDir, fileName)
        if (!isInsideLoraDirectory(file) || !file.isFile) {
            throw IOException("Không tìm thấy LoRA để phân tích.")
        }
        validateSafetensorsLoraHeader(file)
        if (modelDir.name !in setOf(
                "qwen_image_2_1", "qwen_image_2_1_turbo",
                "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"
            )) {
            return listOf(
                DitLoraModelAssessment(
                    modelId = modelDir.name,
                    modelLabel = architectureAdapter.architectureLabel,
                    status = DitLoraCompatibilityStatus.UNKNOWN,
                    explanation = architectureAdapter.statusMessage
                )
            )
        }
        return listOf(
            "qwen_image_2_1" to "Qwen Image 2.1 Base",
            "qwen_image_2_1_turbo" to "Qwen Image 2.1 Turbo",
            "qwen_image_2_1_omni" to "Qwen Image 2.1 Uncensored Omni",
            "qwen_image_2_1_uncensored_gguf" to "Qwen Image 2.1 Uncensored GGUF"
        ).map { (targetId, label) ->
            val (status, explanation) = compatibilityFor(file, targetId)
            DitLoraModelAssessment(targetId, label, status, explanation)
        }
    }

    /**
     * Compatibility uses the curated model-target registry first. For user imports,
     * explicit Safetensors metadata can reject a different architecture/base.
     * Unknown adapters stay marked UNKNOWN rather than being called compatible
     * merely because the file passed structural validation.
     */
    private fun compatibilityFor(file: File, targetModelId: String = modelDir.name): Pair<DitLoraCompatibilityStatus, String> {
        val modelId = targetModelId
        if (modelId !in setOf(
                "qwen_image_2_1", "qwen_image_2_1_turbo",
                "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"
            )) {
            return DitLoraCompatibilityStatus.UNKNOWN to architectureAdapter.statusMessage
        }
        // Anatomy adapters are deliberately assessed per checkpoint. Qwen 2.1
        // Turbo shares the native Qwen architecture, but an adapter trained/tested
        // on Base is never upgraded to VERIFIED for Turbo without visual evidence.
        when (canonicalAnatomyFileName(file.name)) {
            "nsfw_qwen_21.safetensors" -> return when (modelId) {
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "f23gg / TheseAlpacas (cùng SHA-256): thử nghiệm trên Qwen Image 2.1 Base. Tác giả khuyến nghị checkpoint/text encoder INT8 ConvRot, sampler er_sde và scheduler beta; MyAI chưa tái tạo đầy đủ recipe này. Kiểm tra native tensor apply ratio và A/B."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "f23gg / TheseAlpacas có cùng SHA-256; trên Turbo chỉ là thử nghiệm ngoài cấu hình tác giả công bố. Có thể không khớp tensor hoặc cho hiệu quả yếu; kiểm tra native tensor apply ratio và A/B cùng prompt/seed."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "TheseAlpacas chỉ được MyAI mở thử trên Qwen Image 2.1 Base/Turbo."
            }
            "tumblr_2.1_v3.safetensors" -> return when (modelId) {
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Tumblr NudeShot v3 có đích huấn luyện Qwen Image 2.1 Base; tác giả tự báo kết quả thiếu ổn định. Đây không phải bảo đảm native tensor matching hoặc chất lượng. Kiểm tra tensor apply ratio và A/B."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Tumblr NudeShot v3 trên Turbo chưa được tác giả xác nhận; chỉ cho phép thử cùng log tensor apply ratio và A/B. Không xem là tương thích đã xác minh."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Tumblr NudeShot v3 chỉ được MyAI mở thử trên Qwen Image 2.1 Base/Turbo."
            }
            "pussy_concepts_qwen_image_2.1.safetensors" -> return when (modelId) {
                "qwen_image_2_1", "qwen_image_2_1_turbo" ->
                    DitLoraCompatibilityStatus.EXPERIMENTAL to
                        "Model card của tác giả nói hỗ trợ Qwen Image 2.1 Base và Turbo; MyAI chưa xác minh native tensor matching hay hiệu quả ảnh A/B. Tải được không đồng nghĩa mọi tensor đã được áp dụng. Hãy thử riêng, kiểm tra log native và so sánh cùng prompt/seed."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Adapter này được công bố cho Qwen Image 2.1 Base/Turbo, không phải model hiện tại."
            }
            "femalenudityhelper_-_qwen_2.1.safetensors" -> return when (modelId) {
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.VERIFIED to
                    "Danrom công bố FemaleNudityHelper cho Qwen 2.1 T2I và image editing. Xác minh nguồn/model đích chưa phải xác minh hiệu quả ảnh trên MyAI."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Danrom yêu cầu sigma preset Turbo 8 bước chính thức. MyAI truyền Euler, CFG 1.0 và đủ 9 sigma boundary qua native ABI; vẫn cần kiểm tra tensor matching và A/B trên thiết bị."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "FemaleNudityHelper chỉ dành cho họ Qwen Image 2.1."
            }
            "genitalia-anatomy-2.1-v1.safetensors" -> return when (modelId) {
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.VERIFIED to
                    "Nguồn tác giả xác nhận Qwen Image 2.1 Base, T2I và image-conditioned editing. Đây là xác minh model đích từ model card, chưa phải xác minh hiệu quả ảnh trên MyAI."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Được huấn luyện cho Qwen Image 2.1 Base. Turbo dùng cùng họ native Qwen nhưng tác giả chưa công bố kiểm thử riêng; chỉ bật để A/B test có kiểm soát."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Adapter này chỉ dành cho họ Qwen Image 2.1."
            }
            "qwen21_fullbody_pass2_fp16.safetensors",
            "fullbody_pass2_fp16.safetensors",
            "qwen21_fullbody.safetensors",
            "qwen21_fullbody_pass2.safetensors" -> return when (modelId) {
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.VERIFIED to
                    "Model card xác nhận adapter được huấn luyện cho Qwen Image 2.1, rank 16/alpha 16. Đây là xác minh nguồn/model đích; MyAI vẫn cần xác minh native tensor matching và hiệu quả bằng ảnh A/B."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Chưa có xác nhận Turbo từ tác giả. Cho phép thử riêng trên Turbo để đo tensor matching và so sánh ảnh A/B; không coi là tương thích đã xác minh."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Adapter này chỉ dành cho họ Qwen Image 2.1."
            }
        }
        val curated = when (file.name.lowercase()) {
            "q2.1_quality_lora.safetensors" -> when (modelId) {
                "qwen_image_2_1" ->
                    Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.VERIFIED,
                        "Adapter Quality được công bố/huấn luyện cho Qwen Image 2.1 Base.")
                "qwen_image_2_1_turbo" ->
                    Triple(setOf("qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "Adapter được huấn luyện trên Base; tác giả chưa xác minh inference trên Turbo.")
                else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                    "Adapter chỉ dành cho Qwen Image 2.1 Base hoặc thử nghiệm trên Turbo.")
            }
            "q2.1_id_lora.safetensors" ->
                Triple(setOf("qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.VERIFIED,
                    "Được huấn luyện cho Qwen Image 2.1 Turbo. Quy trình tác giả dùng kèm Quality LoRA ở strength 1.0; MyAI yêu cầu cấu hình đó để tránh kết quả sai khác.")
            "qwen-image-2.1-uncensored-lora.safetensors" -> when (modelId) {
                "qwen_image_2_1" -> Triple(
                    setOf("qwen_image_2_1"),
                    DitLoraCompatibilityStatus.VERIFIED,
                    "abenzerps/JoyFusion mirror declares Qwen Image 2.1 7B single-stream DiT PEFT LoRA: rank 16, 256 BF16 attention tensors. Source/format verification is not proof of native application or visual quality; check tensor apply counters and A/B."
                )
                "qwen_image_2_1_turbo" -> Triple(
                    setOf("qwen_image_2_1_turbo"),
                    DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Adapter was published for Qwen Image 2.1 Base, not specifically Turbo. Same Qwen 2.1 architecture makes a controlled test reasonable, but Turbo tensor matching and visual quality are not confirmed."
                )
                else -> Triple(
                    emptySet(),
                    DitLoraCompatibilityStatus.INCOMPATIBLE,
                    "Adapter only targets Qwen Image 2.1 Base; Turbo is separately marked experimental."
                )
            }
            "chatrlabs-omni-lora-v0.2-bf16.safetensors" ->
                when (modelId) {
                    "qwen_image_2_1" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "Đúng họ Qwen Image 2.1 Base theo công thức ChatR Labs. MyAI sẽ gửi Omni v0.2 và Turbo như hai adapter runtime; khác bước fuse ngoại tuyến trong ví dụ tác giả nên phải kiểm tra tensor apply ratio và ảnh A/B trên thiết bị.")
                    "qwen_image_2_1_omni" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.INCOMPATIBLE,
                        "Omni rank-128 đã được merge vào transformer của checkpoint này. Không nạp lần hai.")
                    "qwen_image_2_1_uncensored_gguf" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "Checkpoint RaymondJ là Qwen Image 2.1 gốc. Cần bật Omni v0.2 ở strength 1.0 để có cùng nền Omni trước khi dùng Turbo 8/4-step. MyAI áp dụng đồng thời hai LoRA native, chưa tương đương kết quả fuse đã benchmark; cần A/B trên thiết bị.")
                    else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                        "Adapter Omni gốc không dành cho checkpoint hiện tại.")
                }
            "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors" -> when (modelId) {
                "qwen_image_2_1_omni" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Nguồn ChatR Labs xác nhận adapter 8 bước cho Omni đã merge; MyAI Android dùng native stable-diffusion.cpp nên vẫn phải xác minh tensor applied ratio và A/B trên thiết bị.")
                "qwen_image_2_1" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Turbo v0.2 được distill trên nền Qwen 2.1 + Omni v0.2. Bật kèm Omni v0.2 strength 1.0; MyAI cộng hai adapter runtime thay vì tạo checkpoint đã fuse như recipe upstream. Cần kiểm tra tensor apply và ảnh A/B trên thiết bị.")
                "qwen_image_2_1_uncensored_gguf" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Adapter được distill trên Omni; bắt buộc bật kèm Omni v0.2 strength 1.0 trên checkpoint Qwen gốc. MyAI cộng hai adapter trong native request thay vì fuse trước; cần xác minh applied tensor và chất lượng A/B.")
                else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                    "Turbo LoRA này không phải adapter runtime cho model hiện tại.")
            }
            "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors" -> when (modelId) {
                "qwen_image_2_1_omni" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Nguồn chỉ benchmark adapter 4 bước trên BF16, chưa xác nhận bản Q4_K_M hay native Android. Dùng ER-SDE + Simple scheduler, 4 steps, CFG 1.0; phải A/B test.")
                "qwen_image_2_1" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Turbo v0.2 4-step được distill trên nền Qwen 2.1 + Omni v0.2. Bật kèm Omni v0.2 strength 1.0; MyAI cộng hai adapter runtime, cần kiểm tra tensor apply và ảnh A/B trên thiết bị.")
                "qwen_image_2_1_uncensored_gguf" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Adapter 4 bước được distill trên Omni BF16; bắt buộc bật kèm Omni v0.2 strength 1.0 trên checkpoint Qwen gốc. Bản Q4_K_M và ghép hai LoRA native chưa được benchmark; chỉ A/B thử nghiệm.")
                else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                    "Turbo LoRA 4 bước này chỉ dành cho các model Qwen 2.1 được khai báo.")
            }
            "fusal-qwen-image-2.1-style-hires-exact-r56.safetensors",
            "fusal-qwen-image-2.1-v3-exact-r80.safetensors" ->
                Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.VERIFIED,
                    "LoRA được công bố cho Qwen Image 2.1 Base.")
            "fusal-qwen-image-2.1-v4-preview-r80.safetensors" ->
                Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Bản V4 preview cho Qwen Image 2.1 Base; không dùng cùng V2/V3.")
            "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors",
            "qwen-image-2.1-turbo-manga-lora-v2.safetensors" ->
                Triple(setOf("qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "LoRA dành cho Qwen Image 2.1 Turbo; cần dùng đúng strength được tác giả khuyến nghị.")
            "filmstills_qwen21.safetensors",
            "nicegirls_v2_qwen21.safetensors" ->
                Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.VERIFIED,
                    "LoRA được công bố cho Qwen Image 2.1 Base.")
            "2anime-qwenimage2.1.safetensors",
            "genshintcg_style_st4000.safetensors",
            "qwen2.1_anime_consistency.safetensors",
            "qwen2.1_anything2realcharacters.safetensors",
            "zzz_style_v1.7_4000.safetensors" ->
                Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Được công bố cho Qwen Image 2.1 Base nhưng có giới hạn hoặc cấu hình riêng; cần kiểm tra tensor match trên MyAI.")
            "tiny-london-v3.safetensors" ->
                Triple(setOf("qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "LoRA Turbo cho tác vụ bản đồ 3D isometric, không phải phong cách tạo ảnh đa dụng.")
            else -> null
        }
        if (curated != null) {
            if (modelId !in curated.first) {
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "LoRA này chỉ dành cho ${curated.first.joinToString()}; model hiện tại là $modelId."
            }
            return curated.second to curated.third
        }

        val metadata = runCatching { readSafetensorsHeader(file).second.optJSONObject("__metadata__") }
            .getOrNull()
        val metadataText = metadata?.let { meta ->
            buildString {
                val keys = meta.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    append(key.lowercase()).append('=')
                    append(meta.optString(key).lowercase()).append(';')
                }
            }
        }.orEmpty()
        if (metadataText.isNotBlank()) {
            val wrongArchitecture = listOf("flux", "sdxl", "stable-diffusion", "stable_diffusion", "sd3", "anima")
                .firstOrNull { metadataText.contains(it) }
            if (wrongArchitecture != null) {
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Metadata cho biết adapter thuộc kiến trúc $wrongArchitecture, không phải Qwen Image 2.1."
            }
            val targetsTurbo = metadataText.contains("qwen-image-2.1-turbo") ||
                metadataText.contains("qwen_image_2_1_turbo")
            val targetsBase = metadataText.contains("qwen-image-2.1") ||
                metadataText.contains("qwen_image_2_1")
            if (targetsTurbo && modelId != "qwen_image_2_1_turbo") {
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Metadata chỉ rõ Qwen Image 2.1 Turbo; không áp dụng lên Base."
            }
            if (targetsBase && !targetsTurbo && modelId != "qwen_image_2_1") {
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Metadata chỉ rõ Qwen Image 2.1 Base; không tự động áp dụng lên Turbo."
            }
            if (targetsTurbo || targetsBase) {
                return DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Metadata nhận diện họ Qwen Image 2.1 nhưng chưa có xác nhận tương thích riêng của adapter."
            }
        }
        return DitLoraCompatibilityStatus.UNKNOWN to
            "Đã kiểm tra cấu trúc Safetensors/Qwen nhưng chưa xác định được model gốc. Hãy chỉ bật khi đã xác minh nguồn."
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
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
    private fun validateSafetensorsLoraHeader(file: File) {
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
                peftAlpha[alphaBase] = tensor
                // Keep a normalized copy for native-format adapters too. PEFT
                // adapters consume the scalar through peftAlpha when paired.
                auxiliary[key.removePrefix("lora.")] = tensor
                continue
            }

            // Accept common PEFT/Diffusers spellings, including adapters whose
            // module prefix is omitted (lora_A.weight / lora_B.weight).
            // PEFT permits adapter names between lora_A/lora_B and .weight.
            // Accept the default adapter and named adapters without assuming a
            // specific adapter name; the matching A/B module stem is still exact.
            val peftMatch = Regex("""^(.*)\.(lora_A|lora_B)(?:\.[A-Za-z0-9_-]+)?\.weight$""")
                .matchEntire(key)
            if (peftMatch != null) {
                val base = peftMatch.groupValues[1]
                if (peftMatch.groupValues[2] == "lora_A") peftA[base] = tensor else peftB[base] = tensor
                continue
            }
            if (key == "lora_A.weight" || key == "lora_B.weight") {
                throw IOException("Tensor PEFT không có tên module Qwen: " + key)
            }

            // Native stable-diffusion.cpp / Kohya variants. Pair by the exact
            // module stem, never by tensor order or by another LoRA file.
            val nativeKey = key.removePrefix("lora.")
            when {
                nativeKey.endsWith(".lora_down.weight") ->
                    nativeDown[nativeKey.removeSuffix(".lora_down.weight") + ".weight"] = tensor
                nativeKey == "lora_down.weight" -> nativeDown["weight"] = tensor
                nativeKey.endsWith(".lora_up.weight") ->
                    nativeUp[nativeKey.removeSuffix(".lora_up.weight") + ".weight"] = tensor
                nativeKey == "lora_up.weight" -> nativeUp["weight"] = tensor
                nativeKey.endsWith(".lora_down") ->
                    nativeDown[nativeKey.removeSuffix(".lora_down")] = tensor
                nativeKey == "lora_down" -> nativeDown[""] = tensor
                nativeKey.endsWith(".lora_up") ->
                    nativeUp[nativeKey.removeSuffix(".lora_up")] = tensor
                nativeKey == "lora_up" -> nativeUp[""] = tensor
                nativeKey.endsWith(".alpha") || nativeKey.endsWith(".scale") ->
                    auxiliary[nativeKey] = tensor
                else -> throw IOException("Định dạng LoRA chưa được hỗ trợ: " + key)
            }
        }

        if (peftA.isNotEmpty() || peftB.isNotEmpty()) {
            if (nativeDown.isNotEmpty() || nativeUp.isNotEmpty()) {
                throw IOException("Không trộn tensor PEFT và stable-diffusion.cpp trong cùng một LoRA.")
            }
            if (peftA.keys != peftB.keys || peftA.isEmpty()) {
                throw IOException("LoRA PEFT phải có đủ cặp lora_A và lora_B.")
            }
            if (peftAlpha.keys.any { !peftA.containsKey(it) }) {
                throw IOException("Tensor alpha không khớp với cặp lora_A/lora_B.")
            }
            // Non-Qwen formats can be stored after structural validation, but
            // their original namespace is preserved and native loading stays locked.
            if (!architectureAdapter.runtimeEnabled ||
                DitLoraTensorFormat.QWEN_DIFFUSERS_PEFT !in architectureAdapter.supportedFormats) {
                peftA.forEach { (base, downTensor) ->
                    validatePeftPairShapes(base, downTensor, peftB.getValue(base))
                    peftAlpha[base]?.let { validatePeftAlphaShape(base, it) }
                }
                return
            }
            val normalized = JSONObject()
            if (metadata != null) normalized.put("__metadata__", metadata)
            peftA.forEach { (base, downTensor) ->
                val upTensor = peftB[base] ?: throw IOException("Thiếu lora_B cho " + base)
                validatePeftPairShapes(base, downTensor, upTensor)
                val module = normalizeQwenPeftModule(base)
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
                    normalized.put("lora." + module + ".weight.alpha", alphaTensor)
                }
            }
            if (!hasSameTensorKeys(header, normalized)) {
                rewriteSafetensorsHeader(file, oldHeaderLength, normalized)
            }
            return
        }

        if (nativeDown.isEmpty() || nativeDown.keys != nativeUp.keys) {
            val missingUp = nativeDown.keys - nativeUp.keys
            val missingDown = nativeUp.keys - nativeDown.keys
            val detail = buildString {
                if (missingUp.isNotEmpty()) append(" thiếu lora_up: ").append(missingUp.take(4).joinToString())
                if (missingDown.isNotEmpty()) append(" thiếu lora_down: ").append(missingDown.take(4).joinToString())
                if (nativeDown.isEmpty() && nativeUp.isEmpty()) append(" không nhận diện được tên tensor adapter")
            }
            throw IOException(
                "LoRA không có đủ cặp tensor trong chính tệp này (down=${nativeDown.size}, up=${nativeUp.size})." +
                    detail + ". Hãy kiểm tra đúng định dạng Safetensors/kiến trúc model."
            )
        }
        nativeDown.forEach { (base, downTensor) ->
            val upTensor = nativeUp[base] ?: throw IOException("Thiếu lora_up cho " + base)
            validatePeftPairShapes(base, downTensor, upTensor)
        }
        // Validate native down/up pairs for pending architectures, but don't
        // rewrite their namespaces or imply a compatible runtime mapping.
        if (!architectureAdapter.runtimeEnabled ||
            DitLoraTensorFormat.STABLE_DIFFUSION_CPP !in architectureAdapter.supportedFormats) {
            return
        }
        val normalized = JSONObject()
        if (metadata != null) normalized.put("__metadata__", metadata)
        nativeDown.forEach { (base, downTensor) ->
            val upTensor = nativeUp[base] ?: throw IOException("Thiếu lora_up cho " + base)
            normalized.put("lora." + base + ".lora_down", downTensor)
            normalized.put("lora." + base + ".lora_up", upTensor)
        }
        auxiliary.forEach { (name, tensor) -> normalized.put("lora." + name, tensor) }
        if (normalized.length() <= 1) {
            throw IOException("Không tìm thấy tensor LoRA hợp lệ.")
        }
        if (!hasSameTensorKeys(header, normalized)) {
            rewriteSafetensorsHeader(file, oldHeaderLength, normalized)
        }
    }

    private fun hasSameTensorKeys(source: JSONObject, normalized: JSONObject): Boolean {
        fun tensorKeys(value: JSONObject): Set<String> {
            val result = mutableSetOf<String>()
            val iterator = value.keys()
            while (iterator.hasNext()) {
                val key = iterator.next()
                if (key != "__metadata__") result += key
            }
            return result
        }
        return tensorKeys(source) == tensorKeys(normalized)
    }

    private fun normalizeQwenPeftModule(original: String): String {
        var module = original.trim('.')

        // Safetensors exported by Diffusers, PEFT, ai-toolkit and ComfyUI
        // may prepend different wrappers around the same Qwen transformer path.
        // Remove only known wrappers; never translate text-encoder/VAE modules.
        val wrappers = listOf(
            "base_model.model.",
            "base_model.",
            "model.",
            "transformer.",
            "diffusion_model."
        )
        var changed = true
        while (changed) {
            changed = false
            wrappers.firstOrNull { module.startsWith(it) }?.let { prefix ->
                module = module.removePrefix(prefix)
                changed = true
            }
        }

        // Some exporters retain a fully-qualified native model prefix. Keep
        // only a recognized Qwen transformer block after validating the wrapper.
        val blockMarkers = listOf("transformer_blocks.")
        val marker = blockMarkers
            .mapNotNull { candidate ->
                val index = module.indexOf(candidate)
                if (index >= 0) Triple(index, candidate, module.substring(0, index)) else null
            }
            .minByOrNull { it.first }

        if (marker == null) {
            throw IOException(
                "Tensor PEFT không thuộc block Transformer Qwen Image 2.1 (không tìm thấy transformer_blocks): " +
                    original
            )
        }

        val (index, blockPrefix, wrapperPrefix) = marker
        val wrapperParts = wrapperPrefix.removeSuffix(".")
            .split('.').filter { it.isNotBlank() }
        val allowedWrappers = setOf("model", "diffusion_model", "transformer", "base_model")
        if (wrapperParts.any { it !in allowedWrappers }) {
            throw IOException("Tensor PEFT có tiền tố module không được hỗ trợ: " + original)
        }

        module = module.substring(index)
        val blockPattern = Regex(
            """^transformer_blocks\.\d+\..+$"""
        )
        if (!blockPattern.matches(module) ||
            !module.startsWith(blockPrefix) ||
            module.contains('/') ||
            module.contains("..")
        ) {
            throw IOException("Đường dẫn tensor không đúng cấu trúc block Qwen: " + original)
        }

        return "model.diffusion_model." + module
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

    private fun readSafetensorsHeader(file: File): Pair<Long, JSONObject> {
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
        private const val ANATOMY_ACTIVATION_MIGRATION_KEY = "anatomy_activation_migration_v1"
        private const val MIN_FILE_BYTES = 256L
        private const val MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_HEADER_BYTES = 16L * 1024L * 1024L
        private const val MAX_ACTIVE_LORAS = 8
        private const val MIN_STRENGTH = 0.0f
        private const val MAX_STRENGTH = 2.0f
    }
}
