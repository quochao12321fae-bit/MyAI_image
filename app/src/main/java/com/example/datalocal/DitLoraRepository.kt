package com.example.datalocal

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class DitLoraCompatibilityStatus { SOURCE_MATCH, EXPERIMENTAL, UNKNOWN, INCOMPATIBLE }

data class ManagedDitLora(
    val fileName: String,
    val enabled: Boolean,
    val strength: Float,
    val sizeBytes: Long,
    val compatibilityStatus: DitLoraCompatibilityStatus = DitLoraCompatibilityStatus.UNKNOWN,
    val compatibilityMessage: String = "Chưa xác minh model đích.",
    val turboStepCount: Int? = DitLoraIdentity.turboSteps(fileName)
)

data class DitLoraModelAssessment(
    val modelId: String,
    val modelLabel: String,
    val status: DitLoraCompatibilityStatus,
    val explanation: String
)

/** Shared physical DiT adapter library with model-local selection settings. */
class DitLoraRepository internal constructor(
    private val modelDir: File,
    sharedLoraDir: File? = null
) {
    // Model files are shared; each checkpoint keeps its own enabled/strength settings.
    private val familyId = com.example.modelcatalog.CustomCheckpoints.family(modelDir.name)
    private val legacyLoraDir = File(modelDir, "loras")
    private val loraDir = sharedLoraDir ?: File(
        modelDir.parentFile ?: modelDir, "shared_dit_loras/adapters"
    )
    private val configFile = File(modelDir, CONFIG_FILE_NAME)

    /** One PEFT factor routed into a fused FLUX.2 Klein native weight. */
    private data class Flux2PeftTarget(
        val module: String,
        val factorIndex: Int? = null
    )

    /** Shared revision invalidates cached adapter lists across Settings and Chat screens. */
    val libraryRevision: StateFlow<Long> = sharedLibraryRevision.asStateFlow()

    private fun notifyLibraryChanged() {
        sharedLibraryRevision.update { it + 1L }
    }

    private fun sameFileContents(left: File, right: File): Boolean {
        if (!left.isFile || !right.isFile || left.length() != right.length()) return false
        fun hash(file: File): ByteArray {
            val localDigest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    localDigest.update(buffer, 0, count)
                }
            }
            return localDigest.digest()
        }
        return hash(left).contentEquals(hash(right))
    }

    /**
     * Upgrade adapters downloaded by older app versions into the shared library.
     * Files are copied before the old private copy is removed. If two model folders
     * contain different bytes under the same filename, keep both using a safe
     * duplicate suffix and re-key only the current model's saved selection.
     */
    private fun migrateLegacyStorage() = synchronized(storageLock) {
        if (runCatching { loraDir.canonicalFile == legacyLoraDir.canonicalFile }.getOrDefault(false)) {
            return@synchronized
        }
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư viện LoRA dùng chung.")
        }
        if (!legacyLoraDir.isDirectory) return@synchronized

        val legacyConfig = File(legacyLoraDir, CONFIG_FILE_NAME)
        val sharedLegacyConfig = File(loraDir, CONFIG_FILE_NAME)
        if (!configFile.exists() && legacyConfig.isFile) {
            legacyConfig.copyTo(configFile, overwrite = false)
        } else if (!configFile.exists() && sharedLegacyConfig.isFile) {
            // Older shared-store releases could leave a single fallback config in the adapter folder.
            // Preserve it and seed this model-local config exactly as the previous reader did.
            sharedLegacyConfig.copyTo(configFile, overwrite = false)
        }
        val saved = if (configFile.isFile) {
            try {
                JSONObject(configFile.readText(StandardCharsets.UTF_8))
            } catch (error: Exception) {
                throw IOException(
                    "Không đọc được cấu hình LoRA của ${familyId}; giữ nguyên thư viện cũ để tránh mất lựa chọn.",
                    error
                )
            }
        } else JSONObject()

        val remappedNames = linkedMapOf<String, String>()
        val migratedSources = mutableListOf<File>()
        legacyLoraDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) && isSafeBaseName(it.name) }
            .sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
            .forEach { source ->
                val sameName = File(loraDir, source.name)
                val destination = when {
                    !sameName.exists() -> sameName
                    sameFileContents(source, sameName) -> sameName
                    else -> uniqueDestination(source.name)
                }
                if (!destination.exists()) {
                    source.copyTo(destination, overwrite = false)
                }
                if (destination.name != source.name) {
                    remappedNames[source.name] = destination.name
                }
                migratedSources += source
            }

        if (remappedNames.isNotEmpty()) {
            remappedNames.forEach { (oldName, newName) ->
                saved.optJSONObject(oldName)?.let { oldSelection ->
                    saved.put(newName, JSONObject(oldSelection.toString()))
                    saved.remove(oldName)
                }
            }
            writeSettingsAtomically(saved)
        }

        // Delete only copies that were successfully published in the shared store.
        migratedSources.forEach { source ->
            val sharedTarget = remappedNames[source.name]?.let { File(loraDir, it) }
                ?: File(loraDir, source.name)
            if (sharedTarget.isFile && source.isFile) {
                val identicalOrRemapped = sharedTarget.name != source.name || sameFileContents(source, sharedTarget)
                if (identicalOrRemapped) source.delete()
            }
        }
        if (legacyConfig.isFile && configFile.isFile) legacyConfig.delete()
        if (legacyLoraDir.listFiles().isNullOrEmpty()) legacyLoraDir.delete()
        if (migratedSources.isNotEmpty()) notifyLibraryChanged()
    }

    /** The shared directory is now the active library, not an unassigned legacy pool. */
    internal fun legacyCandidates(): List<String> = emptyList()

    internal fun claimLegacy(fileName: String) {
        throw IOException("Thư viện LoRA đã được chuyển về kho dùng chung; hãy tải hoặc nhập tệp trực tiếp.")
    }

    private data class StoredHeader(val size: Long, val modified: Long, val metadata: String, val failure: String?)

    // Reuse only the small inspection result when toggling a switch or dragging
    // a slider. The request still revalidates and normalizes every active file.
    private val headerCache = mutableMapOf<String, StoredHeader>()
    // Ignore ss_steps, rank and other training counters. The published Omni
    // schedules take precedence over metadata on renamed or converted files.
    private fun turboStepCount(name: String, metadata: String): Int? {
        val named = DitLoraIdentity.turboSteps(name)
        if (named != null || metadata.isBlank() || !name.contains("turbo", ignoreCase = true)) return named
        val header = runCatching { JSONObject(metadata) }.getOrNull() ?: return null
        return listOf("num_inference_steps", "inference_steps", "recommended_inference_steps")
            .mapNotNull { header.optString(it).trim().toIntOrNull()?.takeIf { count -> count in 1..50 } }
            .distinct().singleOrNull()
    }

    private fun inspectStoredFile(file: File): StoredHeader {
        val size = file.length()
        val modified = file.lastModified()
        headerCache[file.name]?.let { if (it.size == size && it.modified == modified) return it }
        val result = try {
            val (bytes, header) = readSafetensorsHeader(file)
            if (header.length() <= (if (header.has("__metadata__")) 1 else 0))
                throw IOException("Tệp không có tensor.")
            validateTensorDescriptors(header, size - 8L - bytes)
            StoredHeader(size, modified, header.optJSONObject("__metadata__")?.toString()?.lowercase().orEmpty(), null)
        } catch (e: Exception) {
            val detail = "${file.name} · ${e.message ?: e.javaClass.simpleName}"
            com.example.engine.EngineDiagnosticLogger.warn("LoRAFile", "${familyId} · $detail")
            StoredHeader(size, modified, "", detail)
        }
        if (modified > 0 && result.metadata.length <= 32768) headerCache[file.name] = result
        return result
    }

    private fun metadataTextFor(file: File): String = runCatching {
        readSafetensorsHeader(file).second.optJSONObject("__metadata__")?.toString()
            ?.lowercase().orEmpty()
    }.getOrDefault("")

    private val checkpoint = DitCheckpoint(modelDir)
    private val cpuCheckpoints = setOf(AbsoluteLoras.MODEL, CyberXlLoras.MODEL)
    private val directModels = setOf("flux2_klein_4b", "z_image_turbo", "krea_2_turbo")

    private fun isAdapterVisibleForModel(
        file: File, metadataText: String, target: String = familyId
    ): Boolean {
        val identity = DitLoraIdentity.canonicalFileName(file.name)
        AnimeXlLoras.byFile[identity]?.let {
            return target == CyberXlLoras.MODEL && modelDir.name in it.models
        }
        // Retired catalog files may lack architecture metadata. Keep their reserved names out of DiT.
        if (target !in cpuCheckpoints && (identity.startsWith("cyber-sdxl-") || identity.startsWith("absolute-sd15-"))) return false
        if (target == CyberXlLoras.MODEL || identity in CyberXlLoras.byFile)
            return target == CyberXlLoras.MODEL && identity in CyberXlLoras.byFile
        if (target == AbsoluteLoras.MODEL || identity in AbsoluteLoras.byFile)
            return target == AbsoluteLoras.MODEL && identity in AbsoluteLoras.byFile
        if (identity in Klein9Adapters.byFile) return target == Klein9Adapters.MODEL
        val kleinFiles = setOf(
            "sexgod_improvednudity_klein9b_v4.safetensors",
            "flux_klein_nsfw_v2.safetensors",
            "flux2_klein_unlocked_v2.safetensors",
            "remove_clothing_censor.safetensors",
            DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE,
            DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE,
            DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
            DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE
        )
        val flux3Files = setOf(
            DitLoraIdentity.FLUX3_RADIANCE_CHROME_FILE,
            DitLoraIdentity.FLUX3_MORE_REAL_F3K_FILE,
            DitLoraIdentity.FLUX3_BIG_BODY_FILE,
            DitLoraIdentity.FLUX3_NATURAL_FACIAL_SKIN_FILE,
            DitLoraIdentity.FLUX3_HIRES_SKIN_FILE,
            DitLoraIdentity.FLUX3_MODEL_MOMMY_FILE,
            DitLoraIdentity.FLUX3_ASIAN_MIX_FILE,
            DitLoraIdentity.FLUX3_IDENTITY_FILE
        )
        // Author filenames begin with "Flux2-klein-9b-base_", not "HerbstPhoto_v4".
        val isHerbstPhotoV4 = identity in setOf(
            DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
            DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE
        ) || file.name.contains("HerbstPhoto_v4", ignoreCase = true)
        if (identity in Klein4Adapters.byFile) return target == Klein4Adapters.MODEL
        Qwen21Adapters.byFile[identity]?.let { return target in it.targets }
        if (identity in KreaLoras.files) return target == KreaLoras.MODEL
        if (identity in DitLoraIdentity.zImageFiles) return target == "z_image_turbo"
        val qwenIdentity = (DitLoraIdentity.isCurated(identity) && identity !in kleinFiles && identity !in flux3Files) ||
            identity.startsWith("chatrlabs-") ||
            identity.startsWith("q2.1_") ||
            identity.startsWith("fusal-qwen-") ||
            identity.contains("qwen") ||
            identity == DitLoraIdentity.F23G_FILE
        val metadataSaysKlein = metadataText.contains("flux") &&
            metadataText.contains("klein") && metadataText.contains("9b")
        val metadataSaysQwen = metadataText.contains("qwen")
        val metadataSaysFlux3 = metadataText.contains("flux3") || metadataText.contains("flux.3") ||
            metadataText.contains("flux-3") || metadataText.contains("flux 3")
        val metadataSaysFlux2 = metadataText.contains("flux2") || metadataText.contains("flux.2") ||
            (metadataText.contains("flux") && metadataText.contains("klein") && !metadataSaysFlux3)
        val metadataSaysSdxl = metadataText.contains("sdxl") ||
            metadataText.contains("stable-diffusion-xl") ||
            metadataText.contains("stable_diffusion_xl")
        val isFlux3Curated = identity in flux3Files
        val declared = when {
            metadataText.contains("klein") && metadataText.contains("4b") && !metadataText.contains("9b") && !metadataSaysFlux3 -> "flux2_klein_4b"
            Regex("z[-_ ]?image").containsMatchIn(metadataText) -> "z_image_turbo"
            Regex("krea[-_ ]?2").containsMatchIn(metadataText) -> "krea_2_turbo"
            else -> null
        }
        if (declared != null && declared != target) return false
        return when (target) {
            in directModels -> !qwenIdentity && !isFlux3Curated && identity !in kleinFiles &&
                !isHerbstPhotoV4 && !metadataSaysSdxl && !metadataSaysFlux3 && !metadataSaysKlein &&
                (!metadataSaysFlux2 || target == "flux2_klein_4b") && (!metadataSaysQwen || declared == target)
            "flux3_image_klein" -> isFlux3Curated ||
                (!qwenIdentity && (!metadataSaysQwen || metadataSaysFlux3) && identity !in kleinFiles &&
                    !metadataSaysFlux2 && !metadataSaysSdxl && !identity.startsWith("flux2_klein") &&
                    !identity.startsWith("flux_klein"))
            "flux2_klein_9b" -> identity in kleinFiles || isHerbstPhotoV4 ||
                (!isFlux3Curated && !metadataSaysFlux3 && !metadataSaysSdxl &&
                    !qwenIdentity && (!metadataSaysQwen || metadataSaysKlein) &&
                    !(metadataText.contains("klein") && metadataText.contains("4b")))
            "qwen_image_2_1", "qwen_image_2_1_turbo",
            "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf" ->
                !isHerbstPhotoV4 && !isFlux3Curated && !metadataSaysFlux3 &&
                    identity !in kleinFiles && !identity.startsWith("flux2_klein") &&
                    !identity.startsWith("flux_klein") && !metadataSaysKlein && !metadataSaysFlux2 &&
                    !metadataSaysSdxl
            else -> !isHerbstPhotoV4 && !isFlux3Curated && !metadataSaysFlux3 &&
                !qwenIdentity && identity !in kleinFiles && !identity.startsWith("flux2_klein") &&
                !identity.startsWith("flux_klein") && !metadataSaysSdxl
        }
    }

    @Synchronized
    fun list(): List<ManagedDitLora> = listAdapters(activeOnly = false)

    private fun storedAdapters() = loraDir.listFiles().orEmpty()
        .asSequence()
        .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) }
        .filter { isInsideLoraDirectory(it) && isSafeBaseName(it.name) &&
            it.length() in MIN_FILE_BYTES..MAX_FILE_BYTES }
        .sortedBy { it.name.lowercase() }
        .toList()

    // Preview only. These two catalogs identify adapters by filename even before
    // the checkpoint is installed. Activation still requires full tensor validation.
    internal fun downloadedCheckpointFiles(): List<String> {
        require(familyId in cpuCheckpoints)
        return storedAdapters().filter { isAdapterVisibleForModel(it, "") }.map { it.name }
    }

    private fun listAdapters(activeOnly: Boolean): List<ManagedDitLora> {
        runCatching { migrateLegacyStorage() }.onFailure {
            com.example.engine.EngineDiagnosticLogger.error("LoRAMigration", "${familyId}: ${it.message}")
        }
        if (!loraDir.isDirectory) return emptyList()
        val saved = readSavedSettings()
        val files = storedAdapters()
        headerCache.keys.retainAll(files.map { it.name }.toSet())
        val installedNames = files.map { DitLoraIdentity.canonicalFileName(it.name) }.toSet()
        val selectedNames = files.filter { saved.optJSONObject(it.name)?.optBoolean("enabled", false) == true }
            .map { DitLoraIdentity.canonicalFileName(it.name) }.toSet()
        // F23G has several source/import filename aliases for the same curated adapter.
        // Older configs may have enabled more than one alias; expose only the first
        // eligible physical copy as selected until the user chooses a different file.
        var f23gAliasAlreadySelected = false
        return files.mapNotNull { file ->
                // Keep all names for dependency checks, but don't open inactive
                // weights on the generation path. The manager still lists every file.
                val settings = saved.optJSONObject(file.name)
                if (activeOnly && settings?.optBoolean("enabled", false) != true) return@mapNotNull null
                val header = inspectStoredFile(file)
                val metadata = header.metadata
                if (!isAdapterVisibleForModel(file, metadata)) return@mapNotNull null
                val compatibility: Pair<DitLoraCompatibilityStatus, String> = if (header.failure != null)
                    DitLoraCompatibilityStatus.INCOMPATIBLE to header.failure
                else compatibilityFor(file, familyId, metadata)
                val fileIdentity = DitLoraIdentity.canonicalFileName(file.name)
                val requiredOmniBase = DitLoraIdentity.omniBaseForTurbo(fileIdentity)
                val isMergedOmniCheckpoint = familyId == "qwen_image_2_1_omni"
                val isRawOmniV01Model = familyId == "qwen_image_2_1"
                val isRawOmniV02Model = familyId in setOf(
                    "qwen_image_2_1", "qwen_image_2_1_uncensored_gguf"
                )
                val requiresBaseCompanion = when (requiredOmniBase) {
                    DitLoraIdentity.OMNI_V01_BASE -> isRawOmniV01Model
                    DitLoraIdentity.OMNI_V02_BASE -> isRawOmniV02Model
                    else -> false
                }
                val needsOmniCompanion = requiresBaseCompanion &&
                    requiredOmniBase != null && requiredOmniBase !in installedNames
                // Settings are keyed by the physical filename, while dependency
                // identity is canonical. Resolve the selected same-version companion
                // so duplicate-safe names (_1, _2, …) remain valid.
                val omniBaseSelected = requiredOmniBase != null &&
                    requiredOmniBase in selectedNames
                val hasUnselectedOmniCompanion = requiresBaseCompanion &&
                    requiredOmniBase != null && requiredOmniBase in installedNames &&
                    !omniBaseSelected
                val invalidMainForCheckpoint =
                    (fileIdentity == DitLoraIdentity.OMNI_V02_BASE && isMergedOmniCheckpoint) ||
                    (fileIdentity == DitLoraIdentity.OMNI_V01_BASE && !isRawOmniV01Model)
                val hasBrokenPair = invalidMainForCheckpoint ||
                    needsOmniCompanion || hasUnselectedOmniCompanion
                // Compatibility with a checkpoint is not proof of runtime tensor application. Never auto-enable an adapter.
                val defaultEnabled = false
                val savedEnabled = settings?.optBoolean("enabled", defaultEnabled) ?: defaultEnabled
                val canEnable = compatibility.first != DitLoraCompatibilityStatus.INCOMPATIBLE &&
                    !hasBrokenPair
                val isF23gAlias = DitLoraIdentity.isF23g(file.name)
                val duplicateF23gAlias = savedEnabled && canEnable &&
                    isF23gAlias && f23gAliasAlreadySelected
                val selectedEnabled = savedEnabled && canEnable && when {
                    !isF23gAlias -> true
                    f23gAliasAlreadySelected -> false
                    else -> {
                        f23gAliasAlreadySelected = true
                        true
                    }
                }
                val isChatRlabsOmni = DitLoraIdentity.isOmniV01(fileIdentity) ||
                    DitLoraIdentity.isOmniV02(fileIdentity)
                val isFlux2UnlockedV2 = fileIdentity == "flux2_klein_unlocked_v2.safetensors"
                ManagedDitLora(
                    fileName = file.name,
                    enabled = selectedEnabled,
                    // ChatR Labs published every Base/Turbo adapter at strength 1.0.
                    // Ignore stale custom values from older app builds instead of
                    // presenting a selected adapter that native validation will reject.
                    strength = when {
                        fileIdentity in AnimeXlLoras.byFile -> {
                            val default = AnimeXlLoras.byFile.getValue(fileIdentity).strength.toDouble()
                            (settings?.optDouble("strength", default) ?: default).toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        }
                        fileIdentity in CyberXlLoras.byFile -> {
                            val default = CyberXlLoras.byFile.getValue(fileIdentity).strength.toDouble()
                            (settings?.optDouble("strength", default) ?: default).toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        }
                        fileIdentity in AbsoluteLoras.byFile -> {
                            val default = AbsoluteLoras.byFile.getValue(fileIdentity).strength.toDouble()
                            (settings?.optDouble("strength", default) ?: default).toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        }
                        fileIdentity in ZImageAdapters.byFile -> {
                            val default = ZImageAdapters.byFile.getValue(fileIdentity).strength.toDouble()
                            (settings?.optDouble("strength", default) ?: default).toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        }
                        fileIdentity in Klein9Adapters.byFile -> {
                            val default = Klein9Adapters.byFile.getValue(fileIdentity).strength.toDouble()
                            (settings?.optDouble("strength", default) ?: default).toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        }
                        fileIdentity in Klein4Adapters.byFile -> {
                            val default = Klein4Adapters.byFile.getValue(fileIdentity).strength.toDouble()
                            (settings?.optDouble("strength", default) ?: default).toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        }
                        fileIdentity in Qwen21Adapters.byFile -> {
                            val default = Qwen21Adapters.byFile.getValue(fileIdentity).strength.toDouble()
                            (settings?.optDouble("strength", default) ?: default).toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        }
                        isChatRlabsOmni -> 1.0f
                        // A suggested starting value must not overwrite a user's slider.
                        isFlux2UnlockedV2 -> (settings?.optDouble("strength", 0.7) ?: 0.7)
                            .toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                        else -> (settings?.optDouble("strength", 1.0) ?: 1.0)
                            .toFloat().coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                    },
                    sizeBytes = file.length(),
                    compatibilityStatus = compatibility.first,
                    turboStepCount = turboStepCount(file.name, metadata),
                    compatibilityMessage = when {
                        isFlux2UnlockedV2 ->
                            compatibility.second + " Trọng số khởi điểm 0.7, có thể chỉnh. Lịch mặc định 4 bước, CFG 1, Euler."
                        compatibility.first == DitLoraCompatibilityStatus.INCOMPATIBLE ->
                            compatibility.second
                        needsOmniCompanion ->
                            "Chưa bật: thiếu adapter bắt buộc Omni Base cùng phiên bản. Hãy cài và bật " +
                                requiredOmniBase + " ở strength 1.0."
                        hasUnselectedOmniCompanion ->
                            "Chưa bật: hãy bật adapter bắt buộc " + requiredOmniBase + " ở strength 1.0 trước khi dùng Turbo."
                        invalidMainForCheckpoint ->
                            "Không bật: adapter Omni Base này không thuộc phiên bản/nền model đang chọn."
                        duplicateF23gAlias ->
                            "Bản sao cùng định danh F23G. Chỉ một tên file F23G được bật tại một thời điểm; hãy chọn bản muốn dùng."
                        hasBrokenPair ->
                            "Chưa bật vì thiếu thành phần bắt buộc của cặp LoRA."
                        else -> compatibility.second
                    }
                )
            }.toList()
    }

    /**
     * Quick controls only contain locally complete adapters for this checkpoint.
     */
    @Synchronized
    fun quickList(): List<ManagedDitLora> = list().filter {
        it.compatibilityStatus != DitLoraCompatibilityStatus.INCOMPATIBLE
    }

    @Synchronized
    fun isUseLoraEnabled(): Boolean =
        readSavedSettings().optJSONObject(MANAGER_SETTINGS_KEY)?.optBoolean("enabled", false) ?: false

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

    fun loadActive(onSkipped: ((String, String) -> Unit)? = null): List<ManagedDitLora> =
        loadActiveForRequest(hasReferences = true, onSkipped = onSkipped)

    @Synchronized
    internal fun loadActiveForRequest(
        hasReferences: Boolean,
        onSkipped: ((String, String) -> Unit)? = null
    ): List<ManagedDitLora> {
        if (!isUseLoraEnabled()) return emptyList()
        val installed = listAdapters(activeOnly = true)
        val saved = readSavedSettings()
        for (name in saved.keys()) {
            if (!isSafeBaseName(name) || saved.optJSONObject(name)?.optBoolean("enabled") != true) continue
            val item = installed.firstOrNull { it.fileName == name }
            if (item == null) onSkipped?.invoke(name, "Tệp thiếu, sai model hoặc chưa được gán trong mục Upscale.")
            else if (!item.enabled) onSkipped?.invoke(name, item.compatibilityMessage)
            else if (item.strength <= 0f && familyId !in cpuCheckpoints) onSkipped?.invoke(name, "Strength bằng 0.")
        }
        val selected = installed.filter { it.enabled && it.strength > 0f }
        val valid = selected.filter { item ->
            // A text-only request must not consume an edit-only adapter or change its saved switch.
            if (!hasReferences && isQwenImage21Model() &&
                Qwen21Adapters.byFile[DitLoraIdentity.canonicalFileName(item.fileName)]?.editOnly == true
            ) {
                onSkipped?.invoke(item.fileName, "LoRA chỉnh sửa cần ảnh tham chiếu.")
                return@filter false
            }
            try {
                val file = File(loraDir, item.fileName)
                if (!isInsideLoraDirectory(file) || !file.isFile) throw IOException("Tệp không hợp lệ.")
                validateSafetensorsLoraHeader(file, strictReleaseLayout = false)
                true
            } catch (error: Exception) {
                if (onSkipped == null) throw IOException("LoRA ${item.fileName}: ${error.message}", error)
                onSkipped(item.fileName, error.message ?: error.javaClass.simpleName)
                false
            }
        }
        val identities = valid.map { DitLoraIdentity.canonicalFileName(it.fileName) }.toSet()
        val active = valid.filter { item ->
            val companion = DitLoraIdentity.requiredCompanion(familyId, item.fileName)
            if (companion != null && companion !in identities && onSkipped != null) {
                onSkipped(item.fileName, "Thiếu adapter đi kèm $companion.")
                false
            } else true
        }
        if (active.size > MAX_ACTIVE_LORAS) {
            throw IOException(
                "DiT runtime chỉ nhận tối đa $MAX_ACTIVE_LORAS LoRA cùng lúc; hiện đang bật ${active.size}. " +
                    "Hãy tắt bớt adapter hoặc đặt strength về 0."
            )
        }
        val activeNames = active.map { DitLoraIdentity.canonicalFileName(it.fileName) }.toSet()
        val duplicateIdentities = active.groupBy { DitLoraIdentity.canonicalFileName(it.fileName) }
            .filterValues { it.size > 1 }
        if (duplicateIdentities.isNotEmpty()) {
            throw IOException(
                "Có nhiều bản sao của cùng một LoRA đang được bật: " +
                    duplicateIdentities.keys.joinToString() +
                    ". Chỉ bật một bản để tránh áp dụng cùng adapter nhiều lần."
            )
        }
        if (DitLoraIdentity.MIRA_OMNI in activeNames && activeNames.any {
                it != DitLoraIdentity.MIRA_OMNI && (DitLoraIdentity.isOmniV02(it) ||
                    it.equals("mira-portrait-v01.safetensors", ignoreCase = true))
            }) throw IOException("Mira + Omni đã chứa cả hai LoRA. Hãy tắt các bản riêng và bộ tăng tốc Omni.")
        val omniV01Active = activeNames.any(DitLoraIdentity::isOmniV01)
        val omniV02Active = activeNames.any(DitLoraIdentity::isOmniV02)
        if (omniV01Active && omniV02Active) {
            throw IOException("Không được trộn Omni v0.1 với v0.2; hãy chọn cùng một phiên bản cho cả Main và Turbo.")
        }
        val selectedOmniTurbo8 = activeNames.filter {
            it == DitLoraIdentity.OMNI_V01_TURBO_8 || it == DitLoraIdentity.OMNI_V02_TURBO_8
        }
        val selectedOmniTurbo4 = activeNames.filter {
            it == DitLoraIdentity.OMNI_V01_TURBO_4 || it == DitLoraIdentity.OMNI_V02_TURBO_4
        }
        if (selectedOmniTurbo8.size + selectedOmniTurbo4.size > 1) {
            throw IOException("Chỉ được bật một Omni Turbo cùng lúc: 8 bước hoặc 4 bước, trong cùng một phiên bản.")
        }
        val selectedOmniTurbo = (selectedOmniTurbo8 + selectedOmniTurbo4).singleOrNull()
        val requiredOmniBase = selectedOmniTurbo?.let(DitLoraIdentity::omniBaseForTurbo)
        if (omniV01Active && familyId != "qwen_image_2_1") {
            throw IOException("Omni v0.1 và hai Turbo v0.1 chỉ hỗ trợ Qwen Image 2.1 Base gốc.")
        }
        if (selectedOmniTurbo != null && selectedOmniTurbo in DitLoraIdentity.omniV01TurboFiles &&
            (requiredOmniBase == null || requiredOmniBase !in activeNames)) {
            throw IOException("Turbo v0.1 cần bật Omni v0.1 Base strength 1.0; không thể ghép với Omni v0.2.")
        }
        if (selectedOmniTurbo != null && selectedOmniTurbo in DitLoraIdentity.omniV02TurboFiles &&
            familyId !in setOf("qwen_image_2_1", "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf")) {
            throw IOException("Omni Turbo v0.2 không hỗ trợ checkpoint hiện tại.")
        }
        if (selectedOmniTurbo != null && selectedOmniTurbo in DitLoraIdentity.omniV02TurboFiles &&
            familyId in setOf("qwen_image_2_1", "qwen_image_2_1_uncensored_gguf") &&
            (requiredOmniBase == null || requiredOmniBase !in activeNames)) {
            throw IOException("Qwen Base/GGUF cần bật Omni v0.2 Base strength 1.0 trước Turbo v0.2.")
        }
        if (requiredOmniBase != null) {
            val omni = active.firstOrNull {
                DitLoraIdentity.canonicalFileName(it.fileName) == requiredOmniBase
            }
            if (omni != null && kotlin.math.abs(omni.strength - 1.0f) > 0.0001f) {
                throw IOException(requiredOmniBase + " yêu cầu strength 1.00.")
            }
        }
        if (DitLoraIdentity.OMNI_V01_BASE in activeNames && familyId != "qwen_image_2_1") {
            throw IOException("Omni v0.1 Base chỉ áp dụng trên Qwen Image 2.1 Base gốc.")
        }
        if ((DitLoraIdentity.OMNI_V02_BASE in activeNames || DitLoraIdentity.MIRA_OMNI in activeNames) &&
            familyId !in setOf("qwen_image_2_1", "qwen_image_2_1_turbo", "qwen_image_2_1_uncensored_gguf")) {
            throw IOException("Omni v0.2 cần Qwen Base, Turbo hoặc GGUF chưa gộp Omni.")
        }
        active.firstOrNull {
            DitLoraIdentity.canonicalFileName(it.fileName) in setOf(
                DitLoraIdentity.MIRA_OMNI, DitLoraIdentity.OMNI_V01_BASE, DitLoraIdentity.OMNI_V02_BASE
            ) && kotlin.math.abs(it.strength - 1.0f) > 0.0001f
        }?.let { throw IOException(it.fileName + " yêu cầu strength 1.00.") }
        // Mayradai ID was trained in the author's Turbo workflow with Quality at 1.0.
        // Do not silently run a materially different single-adapter configuration.
        if (familyId == "qwen_image_2_1_turbo" &&
            active.any { DitLoraIdentity.canonicalFileName(it.fileName) == "q2.1_id_lora.safetensors" }
        ) {
            val quality = active.firstOrNull {
                DitLoraIdentity.canonicalFileName(it.fileName) == "q2.1_quality_lora.safetensors"
            }
                ?: throw IOException("Mayradai ID cần bật đồng thời Q2.1_Quality_lora.safetensors trên Qwen Turbo.")
            if (kotlin.math.abs(quality.strength - 1.0f) > 0.0001f) {
                throw IOException("Mayradai ID yêu cầu Quality LoRA ở strength 1.00; hiện tại là " + quality.strength + ".")
            }
        }
        // Validate each selected file under the owning checkpoint only.
        return active
    }

    @Synchronized
    fun save(items: List<ManagedDitLora>) {
        require(items.count { it.enabled } <= MAX_ACTIVE_LORAS) { "Tối đa $MAX_ACTIVE_LORAS LoRA đang bật." }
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
        val selectedNames = items.filter { it.enabled }
            .map { DitLoraIdentity.canonicalFileName(it.fileName) }.toSet()
        val currentFileIdentities = currentFiles.keys.map { DitLoraIdentity.canonicalFileName(it) }.toSet()
        items.distinctBy { it.fileName }.forEach { item ->
            if (currentFiles.containsKey(item.fileName) && isSafeBaseName(item.fileName)) {
                val itemIdentity = DitLoraIdentity.canonicalFileName(item.fileName)
                val requiredOmniBase = DitLoraIdentity.omniBaseForTurbo(itemIdentity)
                val requiresCompanion = when (requiredOmniBase) {
                    DitLoraIdentity.OMNI_V01_BASE -> familyId == "qwen_image_2_1"
                    DitLoraIdentity.OMNI_V02_BASE -> familyId in setOf(
                        "qwen_image_2_1", "qwen_image_2_1_uncensored_gguf"
                    )
                    else -> false
                }
                val dependencyReady = !requiresCompanion ||
                    (requiredOmniBase != null && requiredOmniBase in currentFileIdentities &&
                        requiredOmniBase in selectedNames)
                val isChatRlabsOmni = DitLoraIdentity.isOmniV01(itemIdentity) ||
                    DitLoraIdentity.isOmniV02(itemIdentity)
                val persistedStrength = when {
                    isChatRlabsOmni -> 1.0f
                    else -> item.strength.coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                }
                payload.put(item.fileName, JSONObject()
                    .put("enabled", item.enabled && dependencyReady)
                    .put("strength", persistedStrength.toDouble()))
            }
        }
        writeSettingsAtomically(payload)
    }

    private fun writeSettingsAtomically(payload: JSONObject) = synchronized(storageLock) {
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư mục LoRA của model.")
        }
        val configParent = configFile.parentFile
            ?: throw IOException("Không xác định được thư mục cấu hình LoRA.")
        if (!configParent.exists() && !configParent.mkdirs()) {
            throw IOException("Không tạo được thư mục cấu hình LoRA.")
        }
        // Publish the model's settings under the same lock as legacy migration.
        val tmp = File(configParent, CONFIG_FILE_NAME + ".part")
        FileOutputStream(tmp).use { stream ->
            stream.write(payload.toString(2).toByteArray(StandardCharsets.UTF_8))
            stream.fd.sync()
        }
        // Keep a recoverable copy until the new config has been published.
        // Deleting the old config before renaming the temporary file could lose
        // every per-model LoRA selection if the second rename failed.
        val backup = File(configParent, CONFIG_FILE_NAME + ".backup")
        if (backup.exists() && !backup.delete()) {
            tmp.delete()
            throw IOException("Không dọn được bản sao cấu hình LoRA cũ.")
        }
        val hadPreviousConfig = configFile.exists()
        if (hadPreviousConfig && !configFile.renameTo(backup)) {
            tmp.delete()
            throw IOException("Không thể tạo bản sao an toàn của cấu hình LoRA cũ.")
        }
        if (!tmp.renameTo(configFile)) {
            if (hadPreviousConfig && backup.exists() && !backup.renameTo(configFile)) {
                throw IOException("Không lưu được cấu hình mới và không khôi phục được cấu hình cũ.")
            }
            tmp.delete()
            throw IOException("Không lưu được cấu hình LoRA mới; cấu hình cũ đã được giữ lại.")
        }
        // The new file is now in place; backup cleanup is best effort and does
        // not turn a successful settings write into a reported failure.
        if (backup.exists()) backup.delete()
        notifyLibraryChanged()
    }

    private fun canonicalAnatomyFileName(fileName: String): String {
        val normalized = DitLoraIdentity.canonicalFileName(fileName)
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
        return DitLoraIdentity.isF23g(fileName) || canonicalAnatomyFileName(fileName) in setOf(
            "genitalia-anatomy-2.1-v1.safetensors",
            "femalenudityhelper_-_qwen_2.1.safetensors",
            "qwen21_fullbody_pass2_fp16.safetensors",
            "fullbody_pass2_fp16.safetensors",
            "qwen21_fullbody.safetensors",
            "qwen21_fullbody_pass2.safetensors"
        )
    }

    /**
     * Safe starting strengths for the three curated FLUX.2 Klein 9B realism LoRAs.
     * Import stays disabled; these are only slider defaults, not a claim of
     * measured optimum on MyAI's distilled/Q4_0 checkpoint.
     */
    internal fun suggestedStrengthForImport(fileName: String): Float = when (
        val identity = DitLoraIdentity.canonicalFileName(fileName)
    ) {
        in ZImageAdapters.byFile -> ZImageAdapters.byFile.getValue(identity).strength
        in Qwen21Adapters.byFile -> Qwen21Adapters.byFile.getValue(identity).strength
        in Klein9Adapters.byFile -> Klein9Adapters.byFile.getValue(identity).strength
        in Klein4Adapters.byFile -> Klein4Adapters.byFile.getValue(identity).strength
        DitLoraIdentity.ID -> 0.6f
        DitLoraIdentity.FLUX3_IDENTITY_FILE -> 0.7f
        DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE -> 0.8f
        DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE -> 0.5f
        DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
        DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE -> 0.73f
        else -> 1.0f
    }

    internal fun shouldActivateAfterExplicitInstall(fileName: String): Boolean {
        return familyId == "flux2_klein_9b" &&
            DitLoraIdentity.canonicalFileName(fileName) == "remove_clothing_censor.safetensors"
    }

    @Synchronized
    fun importFromUri(context: Context, uri: Uri): String {
        migrateLegacyStorage()
        if (!loraDir.exists() && !loraDir.mkdirs()) throw IOException("Không tạo được thư mục LoRA của model.")
        val pickedName = queryDisplayName(context, uri)
        val zip = pickedName.endsWith(".zip", true)
        if (!zip && !pickedName.endsWith(".safetensors", true)) {
            throw IOException("Chọn LoRA .safetensors hoặc ZIP Mira + Omni.")
        }
        var destination = uniqueDestination(sanitizeFileName(if (zip) DitLoraIdentity.MIRA_OMNI else pickedName))
        val part = File(loraDir, destination.name + ".part")
        var published = false
        try {
            val source = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Không mở được tệp đã chọn.")
            val mira = source.use { MiraImport.copy(it, part, zip, MAX_FILE_BYTES) }
            if (mira) {
                destination = File(loraDir, DitLoraIdentity.MIRA_OMNI)
                if (destination.exists()) throw IOException("Mira + Omni đã có trong thư viện. Hãy chọn bản đã nhập.")
            } else if (DitLoraIdentity.canonicalFileName(destination.name) == DitLoraIdentity.MIRA_OMNI) {
                throw IOException("SHA-256 của Mira + Omni không khớp.")
            }
            if (part.length() < MIN_FILE_BYTES) throw IOException("Tệp quá nhỏ để là một LoRA hợp lệ.")
            validateSafetensorsForStorage(part)
            checkOwnerBeforePublish(part, destination)
            if (!part.renameTo(destination)) throw IOException("Không thể lưu LoRA vào bộ nhớ ứng dụng.")
            published = true
            val activate = shouldActivateAfterExplicitInstall(destination.name)
            val updated = list().filterNot { it.fileName == destination.name }.toMutableList()
            updated += ManagedDitLora(
                destination.name,
                enabled = activate,
                strength = if (activate) 0.7f else suggestedStrengthForImport(destination.name),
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

    internal fun isSupportedDownload(url: URL): Boolean =
        url.protocol.equals("https", true) && url.userInfo == null && url.port in setOf(-1, 443) &&
            (url.host.equals("huggingface.co", true) || isCivitaiWeight(url))

    internal fun isCivitaiWeight(url: URL): Boolean =
        url.protocol == "https" && url.userInfo == null && url.port in setOf(-1, 443) &&
            url.host.equals("civitai.com", true) && url.path.matches(Regex("/api/download/models/[1-9][0-9]*"))

    internal fun downloadToken(url: URL, hop: Int, civitai: String, huggingFace: String): String? {
        if (hop != 0 || !isSupportedDownload(url)) return null
        val token = if (isCivitaiWeight(url)) civitai else huggingFace
        if (token.isBlank()) return null
        if (token.any { it.code !in 33..126 }) throw IOException("Khóa API không hợp lệ.")
        return token
    }

    // The first hop may need authentication. Never forward a bearer token to a CDN.
    private fun openWeightConnection(source: URL, civitaiToken: String, huggingFaceToken: String): HttpURLConnection {
        var url = source
        repeat(6) { hop ->
            if (url.protocol != "https" || url.userInfo != null || url.port !in setOf(-1, 443)) {
                throw IOException("Chuyển hướng tải LoRA không an toàn.")
            }
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 20_000
                connection.readTimeout = 60_000
                connection.setRequestProperty("User-Agent", "MyAI-Android/1.0 LoRA-Downloader")
                connection.setRequestProperty("Accept-Encoding", "identity")
                downloadToken(url, hop, civitaiToken, huggingFaceToken)?.let { token ->
                    connection.setRequestProperty("Authorization", "Bearer $token")
                }
                if (connection.responseCode !in setOf(301, 302, 303, 307, 308)) return connection
                val location = connection.getHeaderField("Location") ?: throw IOException("Thiếu URL tải LoRA.")
                url = URL(url, location)
            } catch (error: Exception) {
                connection.disconnect()
                throw error
            }
            connection.disconnect()
        }
        throw IOException("Nguồn tải LoRA chuyển hướng quá nhiều lần.")
    }

    @Synchronized
    fun downloadFromUrl(
        downloadUrl: String,
        suggestedFileName: String,
        initialStrength: Float = 1.0f,
        expectedSha256: String? = null,
        civitaiToken: String = "",
        huggingFaceToken: String = "",
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): String {
        val parsed = runCatching { URL(downloadUrl) }
            .getOrElse { throw IOException("Đường dẫn tải LoRA không hợp lệ.", it) }
        if (!isSupportedDownload(parsed)) {
            throw IOException("Chỉ hỗ trợ HTTPS từ Hugging Face hoặc đường dẫn tải theo phiên bản CivitAI.")
        }
        if (!suggestedFileName.endsWith(".safetensors", ignoreCase = true)) {
            throw IOException("Thư viện chỉ cho phép tải LoRA .safetensors.")
        }
        migrateLegacyStorage()
        if (!loraDir.exists() && !loraDir.mkdirs()) {
            throw IOException("Không tạo được thư mục LoRA của model.")
        }

        val safeName = sanitizeFileName(suggestedFileName)
        val expectedHash = expectedSha256?.trim()?.takeIf { it.isNotEmpty() }
        if (expectedHash != null && !expectedHash.matches(Regex("(?i)^[0-9a-f]{64}$"))) {
            throw IOException("SHA-256 khai báo cho LoRA không hợp lệ.")
        }

        // Avoid duplicate downloads within this checkpoint.
        // A curated filename with different casing or a duplicate suffix is the
        // same adapter identity; do not create name_1/name_2 copies on repeat taps.
        val requestedIdentity = DitLoraIdentity.canonicalFileName(safeName)
        val existingCandidates = loraDir.listFiles().orEmpty()
            .filter { existing ->
                existing.isFile &&
                    existing.extension.equals("safetensors", ignoreCase = true) &&
                    DitLoraIdentity.canonicalFileName(existing.name) == requestedIdentity
            }
            .sortedBy { it.name.length }
        if (existingCandidates.isNotEmpty()) {
            var lastValidationFailure: Exception? = null
            for (existing in existingCandidates) {
                try {
                    if (existing.length() < MIN_FILE_BYTES || existing.length() > MAX_FILE_BYTES) {
                        throw IOException("Tệp LoRA hiện có không đạt giới hạn dung lượng.")
                    }
                    validateSafetensorsForStorage(existing)
                    if (expectedHash != null) {
                        val digest = MessageDigest.getInstance("SHA-256")
                        existing.inputStream().buffered().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                            }
                        }
                        val actual = digest.digest().joinToString("") {
                            "%02x".format(it.toInt() and 0xff)
                        }
                        if (!actual.equals(expectedHash, ignoreCase = true)) {
                            throw IOException("SHA-256 của LoRA đã có trên thiết bị không khớp catalog.")
                        }
                    }
                    onProgress?.invoke(existing.length(), existing.length())
                    // Existing files may predate this app session or have been
                    // imported by another surface; still notify all open screens.
                    notifyLibraryChanged()
                    return existing.name
                } catch (error: Exception) {
                    lastValidationFailure = error
                }
            }
            throw IOException(
                "Đã có LoRA cùng tên trong thư viện nhưng tệp không vượt qua xác minh. " +
                    "Hãy xóa bản lỗi trong Quản lý LoRA rồi tải lại. " +
                    (lastValidationFailure?.message ?: ""),
                lastValidationFailure
            )
        }

        val destination = uniqueDestination(safeName)
        val part = File(loraDir, destination.name + ".part")
        var published = false
        var connection: HttpURLConnection? = null
        try {
            connection = openWeightConnection(parsed, civitaiToken, huggingFaceToken)
            val response = connection.responseCode
            if (response !in 200..299) {
                val hint = if (response in setOf(401, 403) && isCivitaiWeight(parsed))
                    " Cần khóa API Civitai hợp lệ hoặc đăng nhập trên trang nguồn để tải và nhập tệp."
                else if (response == 401 || response == 403)
                    " Kiểm tra quyền đọc của token Hugging Face và chấp nhận điều khoản trên trang model." else ""
                throw IOException("${parsed.host} trả về HTTP $response.$hint")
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
            expectedHash?.let { expected ->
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

            // A verified catalog download may precede model installation. Activation
            // still requires a complete comparison against the installed checkpoint.
            if (((familyId == "z_image_turbo" && requestedIdentity in DitLoraIdentity.zImageFiles) ||
                    (familyId == Klein4Adapters.MODEL &&
                        Klein4Adapters.byFile[requestedIdentity]?.hash == expectedHash) ||
                    (familyId == KreaLoras.MODEL && requestedIdentity in KreaLoras.files)) &&
                expectedHash != null && checkpoint.matrices().isEmpty()) {
                validateSafetensorsContainer(part)
            } else {
                validateSafetensorsForStorage(part)
            }
            checkOwnerBeforePublish(part, destination)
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

    /** Remove a shared adapter from this model only; sibling model selections stay independent. */
    @Synchronized
    fun removeFromModel(fileName: String) {
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        val settings = readSavedSettings()
        val removedIdentity = DitLoraIdentity.canonicalFileName(fileName)
        settings.remove(fileName)
        // Disable dependent Turbo/Omni adapters if their required companion is removed from this model.
        val dependents = settings.keys().asSequence().filter { candidate ->
            DitLoraIdentity.requiredCompanion(familyId, candidate) == removedIdentity
        }.toList()
        dependents.forEach { settings.remove(it) }
        writeSettingsAtomically(settings)
    }

    /** Remove the physical adapter from the shared library and this model selection. */
    @Synchronized
    fun delete(fileName: String) {
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        val target = File(loraDir, fileName)
        if (!isInsideLoraDirectory(target)) throw IllegalArgumentException("Đường dẫn LoRA không hợp lệ.")
        headerCache.remove(fileName)
        val settings = readSavedSettings()
        settings.remove(fileName)
        if (target.exists() && !target.delete()) throw IOException("Không xóa được $fileName khỏi thư viện LoRA chung.")
        writeSettingsAtomically(settings)
    }


    /**
     * Analyze one imported adapter against every DiT checkpoint currently supported
     * by this manager. This is a metadata/curated-source assessment, not proof that
     * the adapter has a visible effect; UNKNOWN and EXPERIMENTAL remain opt-in only.
     */
    @Synchronized
    fun analyzeModelTargets(fileName: String): List<DitLoraModelAssessment> {
        if (!isSafeBaseName(fileName)) throw IllegalArgumentException("Tên LoRA không hợp lệ.")
        val file = File(loraDir, fileName)
        if (!isInsideLoraDirectory(file) || !file.isFile) {
            throw IOException("Không tìm thấy LoRA để phân tích.")
        }
        validateSafetensorsContainer(file)
        val metadata = metadataTextFor(file)
        return listOf(
            "flux3_image_klein" to "FLUX.3 Image Klein",
            "qwen_image_2_1" to "Qwen Image 2.1 Base",
            "qwen_image_2_1_turbo" to "Qwen Image 2.1 Turbo",
            "flux2_klein_9b" to "FLUX.2 Klein 9B",
            "flux2_klein_4b" to "FLUX.2 Klein 4B",
            CyberXlLoras.MODEL to com.example.modelcatalog.ModelCatalogRegistry.CYBER_XL_LORA_NAME,
            AbsoluteLoras.MODEL to com.example.modelcatalog.ModelCatalogRegistry.ABSOLUTE_LORA_NAME,
            "z_image_turbo" to "Z-Image Turbo",
            "krea_2_turbo" to "Krea 2 Turbo"
        ).map { (targetId, label) ->
            val (status, explanation) = compatibilityFor(file, targetId, metadata)
            DitLoraModelAssessment(targetId, label, status, explanation)
        }
    }

    /**
     * Compatibility uses the curated model-target registry first. For user imports,
     * explicit Safetensors metadata can reject a different architecture/base.
     * Unknown adapters stay marked UNKNOWN rather than being called compatible
     * merely because the file passed structural validation.
     */
    private fun compatibilityFor(
        file: File, targetModelId: String, compatibilityMetadataText: String
    ): Pair<DitLoraCompatibilityStatus, String> {
        val modelId = targetModelId
        val identityForCompatibility = DitLoraIdentity.canonicalFileName(file.name)
        if (!isAdapterVisibleForModel(file, compatibilityMetadataText, modelId)) {
            return DitLoraCompatibilityStatus.INCOMPATIBLE to "Adapter không thuộc kiến trúc $modelId."
        }
        if (identityForCompatibility in Klein9Adapters.byFile) {
            return DitLoraCompatibilityStatus.EXPERIMENTAL to
                "FLUX.2 Klein 9B · 18+. Kiểm tra từng cặp tensor với checkpoint trước khi nạp. Chưa xác minh trên NPU."
        }
        Qwen21Adapters.byFile[identityForCompatibility]?.let { adapter ->
            return DitLoraCompatibilityStatus.EXPERIMENTAL to
                "${adapter.note}. MyAI kiểm tra tensor trước khi nạp, chưa xác nhận chất lượng trên thiết bị."
        }
        if (modelId in cpuCheckpoints) {
            val owner = if (modelId == familyId) this else DitLoraRepository(File(modelDir.parentFile, modelId), loraDir)
            return try {
                val pairs = owner.checkCpuAdapter(file, requireBase = true)
                DitLoraCompatibilityStatus.EXPERIMENTAL to "$pairs cặp tensor khớp checkpoint · kiểm tra báo cáo sau khi tạo."
            } catch (e: Exception) {
                DitLoraCompatibilityStatus.INCOMPATIBLE to (e.message ?: "Không thể kiểm tra LoRA.")
            }
        }
        if (modelId in directModels) {
            val dir = if (modelId == familyId) modelDir else File(modelDir.parentFile, modelId)
            val owner = if (dir == modelDir) this else DitLoraRepository(dir, loraDir)
            if (file.isFile) {
                if (modelId == Klein4Adapters.MODEL && identityForCompatibility in Klein4Adapters.byFile &&
                    !listOf("dit.safetensors", "dit-convrot.safetensors", "dit.gguf").any { File(dir, it).isFile }) {
                    return DitLoraCompatibilityStatus.INCOMPATIBLE to "Đã lưu LoRA. Cài FLUX.2 Klein 4B để kiểm tra tensor trước khi bật."
                }
                if (modelId == KreaLoras.MODEL && !listOf("dit.gguf", "dit-convrot.safetensors", "dit.safetensors").any { File(dir, it).isFile }) {
                    return DitLoraCompatibilityStatus.INCOMPATIBLE to "Cài Krea 2 Turbo để đối chiếu tensor trước khi bật."
                }
                if (modelId == "z_image_turbo" && identityForCompatibility in DitLoraIdentity.zImageFiles &&
                    !listOf("dit.safetensors", "dit-convrot.safetensors", "dit.gguf").any { File(dir, it).isFile }) {
                    return DitLoraCompatibilityStatus.INCOMPATIBLE to "Đã lưu LoRA. Cài Z-Image Turbo để đối chiếu tensor trước khi bật."
                }
                try {
                    owner.validateSafetensorsLoraHeader(file, writeNormalized = false)
                } catch (e: Exception) {
                    return DitLoraCompatibilityStatus.INCOMPATIBLE to
                        (e.message ?: "Không thể đối chiếu LoRA với $modelId.")
                }
            }
            if (modelId == "z_image_turbo") return DitLoraCompatibilityStatus.EXPERIMENTAL to
                "Đã kiểm tra tên và kích thước các cặp tensor với checkpoint Z-Image Turbo. Xem báo cáo native sau khi tạo ảnh."
            return DitLoraCompatibilityStatus.EXPERIMENTAL to
                "Chỉ hỗ trợ ma trận Linear khớp trực tiếp với $modelId. Kiểm tra tên và kích thước trước khi chạy."
        }
        // FLUX.3 has its own three-stream native target graph. Explicitly
        // identified adapters from another architecture are incompatible, but
        // unknown safetensors remain available for a user-controlled runtime test.
        if (modelId == "flux3_image_klein") {
            val identity = DitLoraIdentity.canonicalFileName(file.name)
            if (identity == DitLoraIdentity.FLUX3_HIRES_SKIN_FILE) {
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Hires Skin Texture chỉ được huấn luyện cho high-pass layer: phải tách low-pass/high-pass, chạy LoRA trên high-pass rồi ghép với low-pass gốc. MyAI hiện chưa có pipeline tách/ghép chuyên biệt; không bật như LoRA I2I toàn ảnh. Có thể tải và lưu, nhưng nút bật bị khóa để tránh áp sai quy trình."
            }
            val metadataText = compatibilityMetadataText
            val isFlux3 = metadataText.contains("flux3") || metadataText.contains("flux.3") ||
                metadataText.contains("flux-3") || metadataText.contains("flux 3")
            val isQwen = !isFlux3 && metadataText.contains("qwen")
            val isFlux2 = metadataText.contains("flux2") || metadataText.contains("flux.2") ||
                (metadataText.contains("flux") && metadataText.contains("klein") && !isFlux3)
            val isSdxl = metadataText.contains("sdxl") ||
                metadataText.contains("stable-diffusion-xl") ||
                metadataText.contains("stable_diffusion_xl")
            val sourceHint = when {
                isQwen -> "Metadata cho biết Qwen."
                isFlux2 -> "Metadata cho biết FLUX.2."
                isSdxl -> "Metadata cho biết SDXL."
                isFlux3 -> "Metadata xác nhận FLUX.3."
                else -> "Chưa có metadata xác định model gốc."
            }
            if (isQwen || isFlux2 || isSdxl) {
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "$sourceHint LoRA không được phép chạy trên FLUX.3 Klein; chọn đúng kiến trúc gốc."
            }
            return DitLoraCompatibilityStatus.EXPERIMENTAL to
                "$sourceHint Mapper FLUX.3 giữ target riêng theo image/image_cond/text streams; cần báo cáo tensor và so sánh cùng seed."
        }
        // FLUX.2 Klein 9B adapters are deliberately isolated from the Qwen registry.
        // Matching the published base family is only experimental compatibility;
        // native tensor coverage and on-device A/B remain required.
        if (modelId == "flux2_klein_9b") {
            val kleinIdentity = DitLoraIdentity.canonicalFileName(file.name)
            val isHerbstPhotoV4 = kleinIdentity in setOf(
                DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
                DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE
            ) || file.name.contains("HerbstPhoto_v4", ignoreCase = true)
            val kleinAdapter = kleinIdentity in setOf(
                "sexgod_improvednudity_klein9b_v4.safetensors",
                "flux_klein_nsfw_v2.safetensors",
                "flux2_klein_unlocked_v2.safetensors",
                "remove_clothing_censor.safetensors",
                DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE,
                DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE,
                DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
                DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE
            ) || isHerbstPhotoV4
            if (kleinAdapter) {
                val recommendation = when {
                    kleinIdentity == DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE ->
                        "SOLRICKS Realistic Detail: model card xác định FLUX.2 Klein-dev 9B (Base/dev), trigger srx_detail, strength 0.6–0.8; bắt đầu 0.8 và hạ về 0.6 nếu da/chân dung bị sắc gắt. Nguồn công bố mục tiêu T2I; chưa xác minh trên Klein distilled Q4_0 của MyAI nên chỉ EXPERIMENTAL. "
                    kleinIdentity == DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE ->
                        "Floyo Realistic Enhanced Details là recipe I2I: 1 MP, 4 bước, CFG 1, LoRA 0.5; tăng 0.7–0.8 để rõ texture hoặc giảm 0.3 để giữ ảnh gốc. LoRA weights không có link công khai trực tiếp trong workflow; cần import đúng file .safetensors. Chỉ EXPERIMENTAL trên MyAI. "
                    kleinIdentity == DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE ->
                        "HerbstPhoto v4_Fidelity: ưu tiên giữ độ rõ và chủ thể; trigger HerbstPhoto, strength 0.73, guidance 2.5, 1344x768; I2I denoise 0.6–0.9. Tác giả khuyến nghị dpmpp_2s_a + sgm_uni trên Klein Base FP8; MyAI distilled Q4_0 chưa được xác minh với recipe này. EXPERIMENTAL. "
                    kleinIdentity == DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE ->
                        "HerbstPhoto v4_Texture: grain, bloom, halation và optical artifacts mạnh hơn; trigger HerbstPhoto, strength 0.73, guidance 2.5, 1344x768; I2I denoise 0.6–0.9. Tác giả khuyến nghị dpmpp_2s_a + sgm_uni trên Klein Base FP8; MyAI distilled Q4_0 chưa được xác minh với recipe này. EXPERIMENTAL. "
                    isHerbstPhotoV4 ->
                        "HerbstPhoto v4: biến thể analog của CalvinHerbst; trigger HerbstPhoto, strength 0.73, guidance 2.5; chỉ thử trên Klein distilled MyAI tới khi native tensor report và A/B được xác nhận. EXPERIMENTAL. "
                    kleinIdentity == "flux_klein_nsfw_v2.safetensors" ->
                        "Nguồn công bố Ai-Toolkit rank 32 BF16. Với FLUX.2 Klein 9B distilled Q4_0 trong MyAI, baseline là 4 bước, CFG 1.0 và Euler. Hướng dẫn BFL cho LoRA dùng strength 1.0 làm mốc; nếu LoRA lấn át prompt, A/B 0.9 rồi 0.7 bằng cùng seed. Đây là mốc tham chiếu, chưa phải benchmark trên native Q4_0 của MyAI. Chỉ A/B thêm 6 hoặc 8 bước sau khi mapping đã xác nhận. Ví dụ 20/50 bước thuộc Base (không distilled), không phải recipe mặc định cho checkpoint distilled."
                    DitLoraIdentity.canonicalFileName(file.name) == "sexgod_improvednudity_klein9b_v4.safetensors" ->
                        "Thông tin tác giả gợi ý checkpoint distilled 8 bước và CFG 1.0. Trong MyAI hãy so sánh baseline 4 bước của Klein 9B với 8 bước theo đúng recipe; không tự tăng bước khi bật LoRA và không dùng recipe 20/50 bước của Base cho checkpoint distilled."
                    kleinIdentity == "remove_clothing_censor.safetensors" ->
                        "Felldude/Sentinel7 xác định FLUX.2 Klein 9B. Nguồn không nêu trigger word bắt buộc; T2I là mục tiêu chính. Không hứa giữ danh tính khuôn mặt hoặc tự cởi quần áo trong Img2Img. MyAI chưa xác minh tensor coverage trên GGUF Q4_0; cần native tensor receipt và A/B fixed-seed."
                    else ->
                        "Đã có ánh xạ Kohya QKV/MLP vào native Klein; chưa có recipe công khai đủ tin cậy để tự ép strength hoặc số bước."
                }
                return DitLoraCompatibilityStatus.EXPERIMENTAL to
                    recommendation + " Cần kiểm tra log tensor và so sánh cùng seed để xác nhận hiệu quả."
            }
            val headerText = compatibilityMetadataText
            return if (headerText.contains("flux") && headerText.contains("klein") && headerText.contains("9b")) {
                DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Metadata cho biết FLUX.2 Klein 9B; adapter chưa có mapping/coverage được xác minh trong MyAI."
            } else {
                DitLoraCompatibilityStatus.UNKNOWN to
                    "Chưa xác định được adapter này có đúng FLUX.2 Klein 9B hay không."
            }
        }
        // Anatomy adapters are deliberately assessed per checkpoint. Qwen 2.1
        // Turbo shares the native Qwen architecture, but an adapter trained/tested
        // on Base is never upgraded to VERIFIED for Turbo without visual evidence.
        when (canonicalAnatomyFileName(file.name)) {
            "nsfw_qwen_21.safetensors" -> return when (modelId) {
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "f23gg / TheseAlpacas: Qwen Image 2.1 Base. Khi không ghép Omni, MyAI dùng từ 25 bước, CFG 1.0, ER-SDE + Beta. Khi ghép, Omni quyết định lịch lấy mẫu. Vẫn cần native tensor coverage và A/B trên thiết bị; recipe không chứng minh adapter đã áp dụng đủ tensor."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "LoRA được huấn luyện cho Qwen Image 2.1 Base nhưng được cho phép thử trên Turbo. Turbo giữ lịch native 8 bước/Euler; hãy kiểm tra applied/skipped/unmatched tensors và tự so sánh ảnh cùng seed."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "F23G chỉ được mở thử trên Qwen Image 2.1 Base và Turbo."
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
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.SOURCE_MATCH to
                    "Danrom công bố FemaleNudityHelper cho Qwen 2.1 T2I và image editing. Xác minh nguồn/model đích chưa phải xác minh hiệu quả ảnh trên MyAI."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Danrom yêu cầu sigma preset Turbo 8 bước chính thức. MyAI truyền Euler, CFG 1.0 và đủ 9 sigma boundary qua native ABI; vẫn cần kiểm tra tensor matching và A/B trên thiết bị."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "FemaleNudityHelper chỉ dành cho họ Qwen Image 2.1."
            }
            "genitalia-anatomy-2.1-v1.safetensors" -> return when (modelId) {
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.SOURCE_MATCH to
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
                "qwen_image_2_1" -> DitLoraCompatibilityStatus.SOURCE_MATCH to
                    "Model card xác nhận adapter được huấn luyện cho Qwen Image 2.1, rank 16/alpha 16. Đây là xác minh nguồn/model đích; MyAI vẫn cần xác minh native tensor matching và hiệu quả bằng ảnh A/B."
                "qwen_image_2_1_turbo" -> DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Chưa có xác nhận Turbo từ tác giả. Cho phép thử riêng trên Turbo để đo tensor matching và so sánh ảnh A/B; không coi là tương thích đã xác minh."
                else -> DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Adapter này chỉ dành cho họ Qwen Image 2.1."
            }
        }
        val curated = when (DitLoraIdentity.canonicalFileName(file.name)) {
            "q2.1_quality_lora.safetensors" -> when (modelId) {
                "qwen_image_2_1" ->
                    Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.SOURCE_MATCH,
                        "Adapter Quality được công bố/huấn luyện cho Qwen Image 2.1 Base.")
                "qwen_image_2_1_turbo" ->
                    Triple(setOf("qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "Adapter được huấn luyện trên Base; tác giả chưa xác minh inference trên Turbo.")
                else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                    "Adapter chỉ dành cho Qwen Image 2.1 Base hoặc thử nghiệm trên Turbo.")
            }
            "q2.1_id_lora.safetensors" ->
                Triple(setOf("qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.SOURCE_MATCH,
                    "Được huấn luyện cho Qwen Image 2.1 Turbo. Quy trình tác giả dùng kèm Quality LoRA ở strength 1.0; MyAI yêu cầu cấu hình đó để tránh kết quả sai khác.")
            "qwen-image-2.1-uncensored-lora.safetensors" -> when (modelId) {
                "qwen_image_2_1" -> Triple(
                    setOf("qwen_image_2_1"),
                    DitLoraCompatibilityStatus.SOURCE_MATCH,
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
            DitLoraIdentity.OMNI_V01_BASE ->
                when (modelId) {
                    "qwen_image_2_1" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "ChatR Labs Omni v0.1 được công bố cho Qwen Image 2.1 Base. Strength 1.0; khi dùng Turbo phải ghép đúng Turbo v0.1. MyAI cộng adapter runtime thay vì fuse checkpoint như workflow upstream, cần xác minh tensor và ảnh A/B.")
                    else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                        "Omni v0.1 Base chỉ dành cho Qwen Image 2.1 Base gốc; không dùng trên Turbo hoặc checkpoint Omni v0.2.")
                }
            DitLoraIdentity.OMNI_V01_TURBO_8 ->
                when (modelId) {
                    "qwen_image_2_1" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "Turbo v0.1 8-step phải ghép với Omni v0.1 Base strength 1.0; recipe 8 steps, CFG 1.0, Euler/FlowMatch default với shift_terminal=None. Native runtime pairing cần A/B xác minh.")
                    else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                        "Turbo v0.1 8-step chỉ dành cho Qwen Image 2.1 Base cùng Omni v0.1.")
                }
            DitLoraIdentity.OMNI_V01_TURBO_4 ->
                when (modelId) {
                    "qwen_image_2_1" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "Turbo v0.1 4-step phải ghép với Omni v0.1 Base strength 1.0; recipe 4 steps, CFG 1.0, Euler/FlowMatch default với shift_terminal=None. Native runtime pairing cần A/B xác minh.")
                    else -> Triple(emptySet(), DitLoraCompatibilityStatus.INCOMPATIBLE,
                        "Turbo v0.1 4-step chỉ dành cho Qwen Image 2.1 Base cùng Omni v0.1.")
                }
            DitLoraIdentity.MIRA_OMNI -> Triple(
                setOf("qwen_image_2_1", "qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                "Mira Portrait + Omni v0.2 · strength 1.0. Không bật thêm Mira hoặc Omni. Chưa xác minh trên NPU.")
            DitLoraIdentity.OMNI_V02_BASE ->
                when (modelId) {
                    "qwen_image_2_1_turbo" -> Triple(setOf(modelId), DitLoraCompatibilityStatus.EXPERIMENTAL,
                        "Thử nghiệm trên Turbo gốc. Giữ 8 bước, CFG 1, Euler. Không bật bộ tăng tốc Omni.")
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
                Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.SOURCE_MATCH,
                    "LoRA được công bố cho Qwen Image 2.1 Base.")
            "fusal-qwen-image-2.1-v4-preview-r80.safetensors" ->
                Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "Bản V4 preview cho Qwen Image 2.1 Base; nên thử riêng trước khi ghép V2/V3.")
            "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors",
            "qwen-image-2.1-turbo-manga-lora-v2.safetensors" ->
                Triple(setOf("qwen_image_2_1_turbo"), DitLoraCompatibilityStatus.EXPERIMENTAL,
                    "LoRA dành cho Qwen Image 2.1 Turbo; cần dùng đúng strength được tác giả khuyến nghị.")
            "filmstills_qwen21.safetensors",
            "nicegirls_v2_qwen21.safetensors" ->
                Triple(setOf("qwen_image_2_1"), DitLoraCompatibilityStatus.SOURCE_MATCH,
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
            val isBaseAdapterTrialOnTurbo = modelId == "qwen_image_2_1_turbo" &&
                "qwen_image_2_1" in curated.first &&
                !DitLoraIdentity.isOmniV01(identityForCompatibility) &&
                identityForCompatibility != DitLoraIdentity.OMNI_V02_BASE
            if (modelId !in curated.first && !isBaseAdapterTrialOnTurbo) {
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "LoRA này chỉ dành cho ${curated.first.joinToString()}; model hiện tại là $modelId."
            }
            if (isBaseAdapterTrialOnTurbo) {
                return DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "LoRA được công bố cho Qwen Image 2.1 Base. MyAI cho phép thử trên Turbo cùng kiến trúc; đây không phải xác nhận hiệu quả. Kiểm tra tensor native và so sánh ảnh A/B cùng seed."
            }
            return curated.second to curated.third
        }

        val metadataText = compatibilityMetadataText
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
                if (modelId == "qwen_image_2_1_turbo") {
                    return DitLoraCompatibilityStatus.EXPERIMENTAL to
                        "Metadata chỉ rõ Qwen Image 2.1 Base. MyAI cho phép thử trên Turbo; kiểm tra native tensor mapping và tự so sánh ảnh A/B cùng seed."
                }
                return DitLoraCompatibilityStatus.INCOMPATIBLE to
                    "Metadata chỉ rõ Qwen Image 2.1 Base; model hiện tại không phải Base hoặc Turbo."
            }
            if (targetsTurbo || targetsBase) {
                return DitLoraCompatibilityStatus.EXPERIMENTAL to
                    "Metadata nhận diện họ Qwen Image 2.1 nhưng chưa có xác nhận tương thích riêng của adapter."
            }
        }
        return DitLoraCompatibilityStatus.UNKNOWN to
            "Đã kiểm tra cấu trúc Safetensors/Qwen nhưng chưa xác định được model gốc. Hãy chỉ bật khi đã xác minh nguồn."
    }

    private fun readSavedSettings(): JSONObject = synchronized(storageLock) {
        val oldPrivate = File(legacyLoraDir, CONFIG_FILE_NAME)
        val oldShared = File(loraDir, CONFIG_FILE_NAME)
        if (!configFile.exists() && oldPrivate.isFile) oldPrivate.copyTo(configFile, overwrite = false)
        else if (!configFile.exists() && oldShared.isFile) oldShared.copyTo(configFile, overwrite = false)
        if (!configFile.isFile) return@synchronized JSONObject()
        try {
            JSONObject(configFile.readText(StandardCharsets.UTF_8))
        } catch (error: Exception) {
            throw IOException(
                "Không đọc được cấu hình LoRA của ${familyId}; giữ nguyên file và không ghi đè cấu hình lỗi.",
                error
            )
        }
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

    private fun checkOwnerBeforePublish(part: File, destination: File) {
        val metadata = metadataTextFor(part)
        if (!isAdapterVisibleForModel(destination, metadata)) {
            throw IOException("${destination.name} không thuộc kiến trúc của ${familyId}.")
        }
        // The final file does not exist until the atomic rename. checkCpuAdapter has
        // already validated this staged file, including the base if installed.
        if (familyId in cpuCheckpoints) return
        val (status, message) = compatibilityFor(destination, familyId, metadata)
        if (status == DitLoraCompatibilityStatus.INCOMPATIBLE &&
            DitLoraIdentity.canonicalFileName(destination.name) != DitLoraIdentity.FLUX3_HIRES_SKIN_FILE) {
            throw IOException("${destination.name} · ${familyId} · $message")
        }
    }


    internal fun sanitizeFileName(original: String): String {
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
    /**
     * Stage 1 validation: prove the file is a complete, structurally sound
     * Safetensors container. Do not require MyAI's current native LoRA key
     * mapping here. Unknown/new adapter layouts must be retained so users can
     * inspect and explicitly test them instead of losing a valid download.
     */
    private fun validateSafetensorsContainer(file: File) {
        if (!file.isFile || file.length() < MIN_FILE_BYTES || file.length() > MAX_FILE_BYTES) {
            throw IOException("Kích thước tệp Safetensors không hợp lệ.")
        }
        val (headerLength, header) = readSafetensorsHeader(file)
        val tensorCount = header.length() - if (header.has("__metadata__")) 1 else 0
        if (tensorCount <= 0) throw IOException("Safetensors không chứa tensor.")
        validateTensorDescriptors(header, file.length() - 8L - headerLength)
    }

    // Inspect without rewriting shared files or changing the download hash.
    private var cpuTargets: Pair<Pair<Long, Long>, Map<String, List<Int>>>? = null

    private fun validateCpuPairs(header: JSONObject, targets: Map<String, List<Int>>?): Int =
        if (familyId == CyberXlLoras.MODEL) CyberXlTensorMap.validate(header, targets)
        else AbsoluteTensorMap.validate(header, targets)

    private fun checkCpuAdapter(file: File, requireBase: Boolean): Int {
        val (length, header) = readSafetensorsHeader(file)
        validateTensorDescriptors(header, file.length() - 8L - length)
        val base = File(modelDir, "checkpoint.safetensors")
        if (!base.isFile) {
            if (requireBase) throw IOException("Cài bản LoRA tương ứng để đối chiếu tensor.")
            return validateCpuPairs(header, null)
        }
        val stamp = base.length() to base.lastModified()
        val targets = cpuTargets?.takeIf { it.first == stamp }?.second ?: run {
            val (baseLength, weights) = readSafetensorsHeader(base)
            validateTensorDescriptors(weights, base.length() - 8L - baseLength)
            (if (familyId == CyberXlLoras.MODEL) CyberXlTensorMap.targets(weights) else AbsoluteTensorMap.targets(weights)).also { cpuTargets = stamp to it }
        }
        return validateCpuPairs(header, targets)
    }

    private fun validateSafetensorsForStorage(file: File) {
        if (familyId in cpuCheckpoints) {
            checkCpuAdapter(file, requireBase = false)
            return
        }
        val klein9 = familyId == Klein9Adapters.MODEL &&
            DitLoraIdentity.canonicalFileName(file.name.removeSuffix(".part")) in Klein9Adapters.byFile
        if (klein9 || familyId in directModels || familyId == "flux3_image_klein" || isQwenImage21Model()) {
            validateSafetensorsLoraHeader(file, strictReleaseLayout = false, writeNormalized = false)
        } else {
            validateSafetensorsContainer(file)
        }
    }

    private fun normalizeQwenNativeLoraStem(original: String): String {
        // Previous MyAI builds could persist an already-native key with a
        // duplicated terminal ".weight", e.g.:
        // lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.weight.lora_down
        // Normalize old native keys through the same mapper as fresh PEFT exports.
        if (original == "weight" || original == "lora_down" || original == "lora_up") {
            return original
        }
        return if (original.startsWith("lora_unet_")) {
            normalizeQwenKohyaStem(original)
        } else {
            normalizeQwenPeftModule(original)
        }
    }

    // The native runtime concatenates split FLUX.2 factors in numeric order.
    // Keep the slot for dotted, underscore and already-normalized exports alike.
    private fun nativeWeightName(raw: String): String {
        if (familyId == "flux2_klein_9b") {
            val target = normalizeFlux2PeftTarget(raw)
            val suffix = target.factorIndex?.takeIf { it > 0 }?.let { ".$it" }.orEmpty()
            return target.module + ".weight" + suffix
        }
        val module = normalizeNativeLoraStemForCurrentModel(raw, isQwenImage21Model())
        return if (module.endsWith(".weight")) module else "$module.weight"
    }

    @Synchronized
    internal fun validateSafetensorsLoraHeader(
        file: File, strictReleaseLayout: Boolean = true, writeNormalized: Boolean = true
    ) {
        if (familyId in cpuCheckpoints) {
            checkCpuAdapter(file, requireBase = true)
            return
        }
        if (familyId in directModels) prepareDirectTargets()
        val (oldHeaderLength, header) = readSafetensorsHeader(file)
        validateTensorDescriptors(header, file.length() - 8L - oldHeaderLength)
        val metadata = header.optJSONObject("__metadata__")
        val peftA = linkedMapOf<String, JSONObject>()
        val peftB = linkedMapOf<String, JSONObject>()
        val peftAlpha = linkedMapOf<String, JSONObject>()
        val peftAdapterNames = linkedMapOf<String, String>()
        val lokr = linkedMapOf<String, JSONObject>()
        val biasDeltas = linkedMapOf<String, JSONObject>()
        val nativeDown = linkedMapOf<String, JSONObject>()
        val nativeUp = linkedMapOf<String, JSONObject>()
        val auxiliary = linkedMapOf<String, JSONObject>()
        fun putUnique(target: MutableMap<String, JSONObject>, name: String, tensor: JSONObject) {
            if (target.containsKey(name)) {
                throw IOException("Safetensors chứa tensor trùng khóa sau chuẩn hóa: " + name)
            }
            target[name] = tensor
        }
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
                putUnique(peftAlpha, alphaBase, tensor)
                // Preserve the scalar tensor's full key so dtype errors identify
                // whether the rejected auxiliary tensor is alpha or scale.
                validateAdapterScalar(key, tensor)
                continue
            }

            // Capture the PEFT adapter name instead of discarding it. Two named
            // adapters for one module must never be paired or overwritten silently.
            val peftMatch = PEFT_PAIR_PATTERN
                .matchEntire(key)
            if (peftMatch != null) {
                val base = peftMatch.groupValues[1]
                val factor = peftMatch.groupValues[2]
                val adapterName = peftMatch.groupValues[3].ifBlank { "default" }
                val previousName = peftAdapterNames[base]
                if (previousName != null && previousName != adapterName) {
                    throw IOException(
                        "Không thể ghép PEFT adapter khác tên cho cùng module " + base +
                            " (đã có " + previousName + ", gặp " + adapterName + ")."
                    )
                }
                peftAdapterNames[base] = adapterName
                val destination = if (factor == "lora_A") peftA else peftB
                putUnique(destination, base, tensor)
                validateFloatingAdapterTensor(key, tensor)
                continue
            }
            if (key == "lora_A.weight" || key == "lora_B.weight") {
                throw IOException("Tensor PEFT không có tên module Qwen: " + key)
            }

            // Native stable-diffusion.cpp / Kohya variants. Pair by the exact
            // module stem, never by tensor order or by another LoRA file.
            // ChatR Labs Omni v0.2 exports Diffusers-style dotted factors:
            // transformer.transformer_blocks.N....lora.down.weight /
            // transformer.transformer_blocks.N....lora.up.weight.
            // Normalize these to the same native namespace used by PEFT/Kohya.
            val nativeKey = key.removePrefix("lora.")
            when {
                familyId == KreaLoras.MODEL &&
                    (nativeKey.endsWith(".lokr_w1") || nativeKey.endsWith(".lokr_w2")) -> {
                    validateFloatingAdapterTensor(key, tensor)
                    val base = nativeWeightName(nativeKey.substringBeforeLast('.'))
                    putUnique(lokr, base + "." + nativeKey.substringAfterLast('.'), tensor)
                }
                familyId == KreaLoras.MODEL &&
                    (nativeKey.endsWith(".diff_b") || nativeKey.endsWith(".bias.diff")) -> {
                    val base = directModule(nativeKey.removeSuffix(".diff_b").removeSuffix(".bias.diff"))
                    val module = base.removePrefix("model.diffusion_model.")
                    val shape = tensor.getJSONArray("shape")
                    validateFloatingAdapterTensor(key, tensor)
                    if (module !in kreaBiasModules || shape.length() != 1 ||
                        shape.getLong(0) != directMatrices.getValue(module).first) {
                        throw IOException("Sai lớp hoặc kích thước bias Krea 2: $key")
                    }
                    putUnique(biasDeltas, "lora.$base", tensor)
                }
                nativeKey.endsWith(".lora.down.weight") -> {
                    val rawModule = nativeKey.removeSuffix(".lora.down.weight")
                    val target = nativeWeightName(rawModule)
                    putUnique(nativeDown, target, tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey.endsWith(".lora.up.weight") -> {
                    val rawModule = nativeKey.removeSuffix(".lora.up.weight")
                    val target = nativeWeightName(rawModule)
                    putUnique(nativeUp, target, tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey.endsWith(".lora_down.weight") -> {
                    val rawStem = nativeKey.removeSuffix(".lora_down.weight")
                    val name = nativeWeightName(rawStem)
                    putUnique(nativeDown, name, tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey == "lora_down.weight" -> {
                    putUnique(nativeDown, "weight", tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey.endsWith(".lora_up.weight") -> {
                    val rawStem = nativeKey.removeSuffix(".lora_up.weight")
                    val name = nativeWeightName(rawStem)
                    putUnique(nativeUp, name, tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey == "lora_up.weight" -> {
                    putUnique(nativeUp, "weight", tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey.endsWith(".lora_down") -> {
                    val rawStem = nativeKey.removeSuffix(".lora_down")
                    val name = nativeWeightName(rawStem)
                    putUnique(nativeDown, name, tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey == "lora_down" -> {
                    putUnique(nativeDown, "", tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey.endsWith(".lora_up") -> {
                    val rawStem = nativeKey.removeSuffix(".lora_up")
                    val name = nativeWeightName(rawStem)
                    putUnique(nativeUp, name, tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey == "lora_up" -> {
                    putUnique(nativeUp, "", tensor)
                    validateFloatingAdapterTensor(key, tensor)
                }
                nativeKey.endsWith(".alpha") || nativeKey.endsWith(".scale") -> {
                    putUnique(auxiliary, nativeKey, tensor)
                    validateAdapterScalar(key, tensor)
                }
                else -> throw IOException("Định dạng LoRA chưa được hỗ trợ: " + key)
            }
        }

        // Some published adapters legitimately bundle PEFT and native factors
        // in one Safetensors checkpoint. Normalize both namespaces into one output;
        // never reject a valid hybrid or silently discard either representation.
        val normalized = JSONObject()
        if (metadata != null) normalized.put("__metadata__", metadata)
        if (peftA.isNotEmpty() || peftB.isNotEmpty()) {
            if (familyId !in setOf(
                    "qwen_image_2_1", "qwen_image_2_1_turbo",
                    "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf",
                    "flux2_klein_9b", "flux3_image_klein"
                ) && familyId !in directModels) {
                throw IOException("LoRA Diffusers/PEFT chưa có bộ ánh xạ cho model đang chọn.")
            }
            if (peftA.keys != peftB.keys || peftA.isEmpty()) {
                throw IOException("LoRA PEFT phải có đủ cặp lora_A và lora_B.")
            }
            // Alpha keys not belonging to PEFT pairs may be native/Kohya
            // scalars in a hybrid checkpoint; validate them against native
            // module pairs below instead of rejecting the whole file here.
            val flux2Targets = if (familyId == "flux2_klein_9b") {
                peftA.keys.associateWith { base -> normalizeFlux2PeftTarget(base) }
            } else {
                emptyMap()
            }
            if (flux2Targets.isNotEmpty()) validateFlux2PeftGroups(flux2Targets)

            peftA.forEach { (base, downTensor) ->
                val upTensor = peftB[base] ?: throw IOException("Thiếu lora_B cho " + base)
                validatePeftPairShapes(base, downTensor, upTensor)
                val target = flux2Targets[base] ?: Flux2PeftTarget(
                    normalizePeftModuleForCurrentModel(base)
                )
                if (familyId == "flux2_klein_9b") {
                    validateFlux2PeftTargetShape(base, target, downTensor, upTensor)
                }
                // The pinned native runtime scans one base pair and then
                // base.1/base.2/base.3 pairs, concatenating their output slices.
                // This is how split Diffusers Q/K/V (and single-block proj_mlp)
                // are represented without materializing a large fused matrix.
                val indexSuffix = target.factorIndex
                    ?.takeIf { it > 0 }
                    ?.let { ".$it" }
                    .orEmpty()
                val nativeBase = "lora." + target.module + ".weight" + indexSuffix
                val downName = nativeBase + ".lora_down"
                val upName = nativeBase + ".lora_up"
                if (normalized.has(downName) || normalized.has(upName)) {
                    throw IOException("Tên tensor PEFT bị trùng sau chuẩn hóa: " + base)
                }
                normalized.put(downName, downTensor)
                normalized.put(upName, upTensor)

                peftAlpha[base]?.let { alphaTensor ->
                    validatePeftAlphaShape(base, alphaTensor)
                    val alphaName = nativeBase + ".alpha"
                    if (normalized.has(alphaName)) {
                        throw IOException("Tên tensor alpha PEFT bị trùng sau chuẩn hóa: " + base)
                    }
                    normalized.put(alphaName, alphaTensor)
                }
            }
        }

        if (nativeDown.isNotEmpty() || nativeUp.isNotEmpty()) {
            if (nativeDown.isEmpty() || nativeUp.isEmpty() || nativeDown.keys != nativeUp.keys) {
                val missingUp = nativeDown.keys - nativeUp.keys
                val missingDown = nativeUp.keys - nativeDown.keys
                val detail = buildString {
                    if (missingUp.isNotEmpty()) append(" thiếu lora_up: ").append(missingUp.take(4).joinToString())
                    if (missingDown.isNotEmpty()) append(" thiếu lora_down: ").append(missingDown.take(4).joinToString())
                }
                throw IOException(
                    "LoRA không có đủ cặp tensor trong chính tệp này (down=${nativeDown.size}, up=${nativeUp.size})." +
                        detail + ". Hãy kiểm tra đúng định dạng Safetensors/kiến trúc model."
                )
            }
            if (familyId == "flux2_klein_9b") {
                val nativeTargets = nativeDown.keys.associateWith { base ->
                    resolveFlux2NativeTarget(base, nativeDown.getValue(base), nativeUp.getValue(base))
                }
                validateFlux2PeftGroups(nativeTargets)
            }
        }

        // SNOFS uses two full Kronecker factors. Keep them factored for the
        // runtime's ggml_ext_lokr_forward, never expand a dense 12B delta.
        for (base in lokr.keys.map { it.substringBeforeLast('.') }.toSet()) {
            val w1 = lokr["$base.lokr_w1"] ?: throw IOException("Thiếu lokr_w1: $base")
            val w2 = lokr["$base.lokr_w2"] ?: throw IOException("Thiếu lokr_w2: $base")
            val a = w1.getJSONArray("shape")
            val b = w2.getJSONArray("shape")
            val target = base.removePrefix("model.diffusion_model.").removeSuffix(".weight")
            val (rows, cols) = directMatrices.getValue(target)
            if (a.length() != 2 || b.length() != 2 ||
                Math.multiplyExact(a.getLong(0), b.getLong(0)) != rows ||
                Math.multiplyExact(a.getLong(1), b.getLong(1)) != cols ||
                base in nativeDown || normalized.has("lora.$base.lora_down")) {
                throw IOException("LoKr sai kích thước hoặc trùng đích LoRA: $base")
            }
            normalized.put("lora.$base.lokr_w1", w1)
            normalized.put("lora.$base.lokr_w2", w2)
        }

        // Hybrid Safetensors may mix PEFT down/up factors with native/Kohya
        // .scale or .alpha metadata. Resolve against BOTH the source-native maps
        // and PEFT factors already emitted into the normalized header.
        fun hasNormalizedPair(base: String): Boolean {
            if (base in nativeDown && base in nativeUp) return true
            if ("$base.lokr_w1" in lokr) return true
            val prefix = "lora." + base + "."
            return normalized.has(prefix + "lora_down") && normalized.has(prefix + "lora_up")
        }

        val nativeAuxiliaryBases = mutableMapOf<String, MutableSet<String>>()
        auxiliary.forEach { (name, tensor) ->
            val kind = when {
                name.endsWith(".scale") -> "scale"
                else -> throw IOException("Tensor metadata native không hợp lệ: " + name)
            }
            val rawBase = name.removeSuffix("." + kind)
            val flux2ScaleTarget = if (familyId == "flux2_klein_9b") {
                normalizeFlux2PeftTarget(rawBase)
            } else null
            val normalizedBase = flux2ScaleTarget?.module
                ?: normalizeKohyaStemForCurrentModel(rawBase)
            val factorSuffix = flux2ScaleTarget?.factorIndex
                ?.takeIf { it > 0 }
                ?.let { ".$it" }
                .orEmpty()
            val candidates = if (flux2ScaleTarget != null) {
                listOf(normalizedBase + ".weight" + factorSuffix)
            } else {
                listOf(normalizedBase, "$normalizedBase.weight")
            }.distinct().filter(::hasNormalizedPair)
            val base = when (candidates.size) {
                1 -> candidates.single()
                0 -> throw IOException(
                    "Tensor " + kind + " không có cặp lora_down/lora_up trong cùng tệp: " + name
                )
                else -> throw IOException(
                    "Tensor metadata khớp nhiều module LoRA: " + name
                )
            }
            val kinds = nativeAuxiliaryBases.getOrPut(base) { mutableSetOf() }
            if (!kinds.add(kind)) {
                throw IOException("Tensor metadata native bị trùng: " + name)
            }
            val scaleName = "lora." + base + ".scale"
            if (normalized.has(scaleName)) {
                throw IOException("Tensor scale bị trùng sau chuẩn hóa: " + base)
            }
            normalized.put(scaleName, tensor)
        }

        peftAlpha.filterKeys { it !in peftA.keys }.forEach { (storedBase, tensor) ->
            // Kohya/SD-style and native exports may write alpha with or without
            // a terminal ".weight" in the module stem. Normalize it through the
            // same architecture mapper as its down/up pair and require an exact
            // paired target in this very Safetensors file.
            val rawAlphaBase = storedBase.removePrefix("lora.")
            val qwenModel = isQwenImage21Model()
            val flux2AlphaTarget = if (familyId == "flux2_klein_9b") {
                normalizeFlux2PeftTarget(rawAlphaBase)
            } else null
            val baseWithoutPrefix = when {
                familyId == "flux3_image_klein" ->
                    normalizeFlux3KohyaStem(rawAlphaBase)
                familyId == "flux2_klein_9b" ->
                    flux2AlphaTarget!!.module
                qwenModel -> normalizeQwenNativeLoraStem(rawAlphaBase)
                familyId in directModels -> directModule(rawAlphaBase)
                rawAlphaBase.startsWith("lora_unet_") ->
                    normalizeKohyaStemForCurrentModel(rawAlphaBase)
                else -> rawAlphaBase
            }
            val flux2FactorSuffix = flux2AlphaTarget?.factorIndex
                ?.takeIf { it > 0 }
                ?.let { ".$it" }
                .orEmpty()
            val candidates = if (flux2AlphaTarget != null) {
                listOf(baseWithoutPrefix + ".weight" + flux2FactorSuffix)
            } else {
                listOf(baseWithoutPrefix, "$baseWithoutPrefix.weight")
            }.distinct().filter(::hasNormalizedPair)
            val base = when (candidates.size) {
                1 -> candidates.single()
                0 -> throw IOException(
                    "Tensor alpha không có cặp lora_down/lora_up trong cùng tệp: " + storedBase
                )
                else -> throw IOException(
                    "Tensor alpha khớp nhiều module LoRA; từ chối ghép không xác định: " + storedBase
                )
            }
            if (nativeAuxiliaryBases.getOrPut(base) { mutableSetOf() }.contains("scale")) {
                throw IOException("Một module LoRA không được chứa đồng thời alpha và scale: " + base)
            }
            val alphaName = "lora." + base + ".alpha"
            if (normalized.has(alphaName)) throw IOException("Tensor alpha bị trùng sau chuẩn hóa: " + base)
            normalized.put(alphaName, tensor)
        }

        nativeDown.forEach { (base, downTensor) ->
            val upTensor = nativeUp[base] ?: throw IOException("Thiếu lora_up cho " + base)
            validatePeftPairShapes(base, downTensor, upTensor)
            if (familyId == "flux2_klein_9b") {
                validateFlux2NativePairShape(base, downTensor, upTensor)
            }
            val downName = "lora." + base + ".lora_down"
            val upName = "lora." + base + ".lora_up"
            if (normalized.has(downName) || normalized.has(upName)) {
                throw IOException("Tensor native bị trùng sau chuẩn hóa: " + base)
            }
            normalized.put(downName, downTensor)
            normalized.put(upName, upTensor)
        }
        // The Qualcomm stable-diffusion.cpp submodule pinned by this app does not
        // read the file-level Safetensors "alpha" metadata. Materialize it as a
        // scalar per adapter target so native applies alpha / rank. Do not do
        // this when a converter has already folded that scale into lora_up.
        var appendedAlphaPayload = ByteArray(0)
        val bakedScale = metadata?.optString("baked_scale")
            ?.trim()
            ?.lowercase()
            .orEmpty() in setOf("true", "1", "yes", "on")
        // AI-Toolkit-style FLUX.2 PEFT exports use diffusion_model.* lora_A/B
        // keys. Their ss_network_alpha is Kohya metadata, not an instruction to
        // synthesize per-target alpha tensors. Persist this decision because the
        // next validation pass sees only the normalized native down/up names.
        val isFlux2AiToolkitPeft = familyId == "flux2_klein_9b" &&
            peftA.keys.any { it.startsWith("diffusion_model.") }
        if (isFlux2AiToolkitPeft && metadata != null) {
            metadata.put("myai_peft_alpha_fallback_suppressed", "true")
        }
        val peftAlphaFallbackSuppressed = metadata
            ?.optString("myai_peft_alpha_fallback_suppressed")
            ?.trim()
            ?.lowercase() in setOf("true", "1", "yes", "on")
        if ((familyId in directModels || familyId in setOf("flux2_klein_9b", "flux3_image_klein")) &&
            metadata != null && !bakedScale && !peftAlphaFallbackSuppressed) {
            // Kohya and PEFT exports may store one file-wide network alpha instead
            // of per-module scalar tensors. The pinned native runtime consumes
            // .alpha as alpha/rank and defaults to 1.0 when no scalar is present.
            // Materialize the declared global alpha for every normalized target
            // without a per-target .alpha/.scale. Revalidation is idempotent:
            // existing scalars are retained and never appended a second time.
            // An explicit baked_scale marker suppresses this fallback.
            val globalAlphaKeys = listOf("ss_network_alpha", "network_alpha", "lora_alpha", "alpha")
            val globalAlphaValues = globalAlphaKeys.mapNotNull { key ->
                if (!metadata.has(key)) return@mapNotNull null
                val value = metadata.optString(key).toFloatOrNull()
                    ?: throw IOException("LoRA metadata $key của ${if (familyId == "flux3_image_klein") "FLUX.3 Klein" else familyId} không hợp lệ.")
                if (!value.isFinite() || value < 0f) {
                    throw IOException("LoRA metadata $key của ${if (familyId == "flux3_image_klein") "FLUX.3 Klein" else familyId} phải là số hữu hạn không âm.")
                }
                key to value
            }
            val distinctGlobalAlphas = globalAlphaValues.map { it.second }.distinct()
            if (distinctGlobalAlphas.size > 1) {
                throw IOException(
                    "LoRA ${if (familyId == "flux3_image_klein") "FLUX.3 Klein" else "FLUX.2 Klein"} có nhiều metadata alpha toàn cục mâu thuẫn: " +
                        globalAlphaValues.joinToString { it.first + "=" + it.second }
                )
            }
            val metadataAlpha = distinctGlobalAlphas.singleOrNull()
            if (metadataAlpha != null) {
            val downNames = mutableListOf<String>()
            val normalizedKeys = normalized.keys()
            while (normalizedKeys.hasNext()) {
                val name = normalizedKeys.next()
                if (name.startsWith("lora.") && name.endsWith(".lora_down")) {
                    downNames += name
                }
            }

            val alphaValues = mutableListOf<Float>()
            val originalPayloadBytes = file.length() - 8L - oldHeaderLength
            if (originalPayloadBytes < 0L) {
                throw IOException("Payload Safetensors không hợp lệ khi thêm metadata alpha.")
            }
            downNames.sorted().forEach { downName ->
                val stem = downName.removeSuffix(".lora_down")
                val upName = "$stem.lora_up"
                if (!normalized.has(upName)) {
                    throw IOException("Thiếu lora_up tương ứng khi xử lý metadata alpha: $stem")
                }
                val alphaName = "$stem.alpha"
                val scaleName = "$stem.scale"
                if (!normalized.has(alphaName) && !normalized.has(scaleName)) {
                    val start = originalPayloadBytes + alphaValues.size * 4L
                    normalized.put(
                        alphaName,
                        JSONObject()
                            .put("dtype", "F32")
                            .put("shape", JSONArray())
                            .put("data_offsets", JSONArray().put(start).put(start + 4L))
                    )
                    alphaValues += metadataAlpha
                }
            }
            if (alphaValues.isNotEmpty()) {
                val alphaBuffer = ByteBuffer.allocate(alphaValues.size * 4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                alphaValues.forEach { alphaBuffer.putFloat(it) }
                appendedAlphaPayload = alphaBuffer.array()
            }
            }
        }

        if (normalized.length() <= 1) {
            throw IOException("Không tìm thấy tensor LoRA hợp lệ.")
        }
        // PEFT alpha and native/Kohya scale are alternative scale encodings.
        // Native prefers .scale and would leave a coexisting .alpha unused,
        // producing a misleading partial tensor receipt and an ambiguous scale.
        for ((base, delta) in biasDeltas) {
            if (!normalized.has("$base.weight.lora_down")) throw IOException("Bias Krea 2 thiếu cặp LoRA: $base")
            normalized.put("$base.bias.diff", delta)
        }
        validateNoAlphaScaleConflicts(normalized)
        val catalogName = DitLoraIdentity.canonicalFileName(file.name.removeSuffix(".part"))
        val klein9 = familyId == Klein9Adapters.MODEL && catalogName in Klein9Adapters.byFile
        if (klein9 && writeNormalized && checkpoint.matrices().isEmpty()) {
            throw IOException("Cần cài checkpoint FLUX.2 Klein 9B trước khi bật LoRA.")
        }
        validateCheckpointTargets(normalized, catalogName in Qwen21Adapters.byFile, klein9)
        // A different release layout is diagnostic. Container bounds, shapes,
        // complete factor pairs and conflicting scales are checked independently.
        try {
            validateChatRlabsOmniV02Layout(file.name, normalized)
        } catch (error: IOException) {
            if (strictReleaseLayout) throw error
            com.example.engine.EngineDiagnosticLogger.warn("LoRALayout", "${familyId}/${file.name}: ${error.message}")
        }
        if (!writeNormalized) return
        val payloadSize = file.length() - 8L - oldHeaderLength + appendedAlphaPayload.size
        val copies = if (catalogName in Qwen21Adapters.byFile && isQwenImage21Model()) {
            splitQwenCatalogMlp(normalized, checkpoint.matrices(), payloadSize)
        } else emptyList()
        if (!hasSameTensorKeys(header, normalized)) {
            rewriteSafetensorsHeader(file, oldHeaderLength, normalized, appendedAlphaPayload, copies)
        }
    }

    /**
     * ChatR Labs Omni v0.2 targets exactly 224 Qwen modules in 32 blocks
     * (7 targets per block). Main contains 448 rank-128 BF16 factor tensors plus
     * 224 scalar alpha metadata tensors (672 total). The official 8-step and
     * 4-step Turbo exports each contain 448 rank-64 FP32 PEFT factors only.
     * Their training metadata declares rank/alpha 64/64 and the published
     * export folds alpha/rank into lora_B, so no standalone alpha tensors are
     * missing: native must apply the stored factors at multiplier 1.0 and must
     * not synthesize or apply a second alpha scale. A complete explicit alpha
     * set is accepted. Deviations are reported without adding synthetic alpha.
     * This validation is filename-scoped to the three curated releases.
     */
    private fun validateChatRlabsOmniV02Layout(fileName: String, header: JSONObject) {
        val identity = DitLoraIdentity.canonicalFileName(fileName)
        val expectedRank: Int
        val expectedDtype: String
        val label: String
        when (identity) {
            DitLoraIdentity.OMNI_V02_BASE -> {
                expectedRank = 128
                expectedDtype = "BF16"
                label = "Omni v0.2 Main"
            }
            DitLoraIdentity.OMNI_V02_TURBO_8 -> {
                expectedRank = 64
                expectedDtype = "F32"
                label = "Omni v0.2 Turbo 8-step"
            }
            DitLoraIdentity.OMNI_V02_TURBO_4 -> {
                expectedRank = 64
                expectedDtype = "F32"
                label = "Omni v0.2 Turbo 4-step"
            }
            else -> return
        }

        val targetModules = listOf(
            "attn.to_q",
            "attn.to_k",
            "attn.to_v",
            "attn.to_out.0",
            "img_mlp.gate_layer",
            "img_mlp.proj",
            "img_mlp.out"
        )
        val factorKeys = mutableSetOf<String>()
        val alphaKeys = mutableSetOf<String>()
        for (block in 0 until 32) {
            for (module in targetModules) {
                val base = "lora.model.diffusion_model.transformer_blocks.$block.$module.weight"
                factorKeys += "$base.lora_down"
                factorKeys += "$base.lora_up"
                alphaKeys += "$base.alpha"
            }
        }

        val actualKeys = mutableSetOf<String>()
        val keys = header.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key != "__metadata__") actualKeys += key
        }

        // Official Turbo 4/8 exports each publish 448 PEFT factors, not 672
        // entries. ChatR Labs records rank/alpha=64/64 and folds alpha/rank
        // (1.0) into lora_B during export. Therefore the absent 224 alpha keys
        // are intentional, not lost tensors. The native adapter must use the
        // already-scaled factors with its default multiplier 1.0; do not invent
        // alpha entries or multiply by alpha/rank a second time. Accept a full
        // explicit alpha set for alternate exports and log partial sets.
        // Omni Main is different: its 224 alpha scalars are retained (672 total).
        val alphaOptional = identity == DitLoraIdentity.OMNI_V02_TURBO_4 ||
            identity == DitLoraIdentity.OMNI_V02_TURBO_8
        val allowedKeys = if (alphaOptional) {
            listOf(factorKeys, factorKeys + alphaKeys)
        } else {
            listOf(factorKeys + alphaKeys)
        }
        if (allowedKeys.none { it == actualKeys }) {
            val requiredKeys = factorKeys + if (alphaOptional) emptySet() else alphaKeys
            val missing = (requiredKeys - actualKeys).sorted()
            val unexpected = (actualKeys - (factorKeys + alphaKeys)).sorted()
            val presentAlpha = actualKeys.intersect(alphaKeys)
            val partialAlpha = alphaOptional && presentAlpha.isNotEmpty() && presentAlpha.size != alphaKeys.size
            val expectedCounts = if (alphaOptional) "448 hoặc 672" else "672"
            throw IOException(
                "$label không đúng layout ChatR Labs v0.2: cần $expectedCounts tensor, " +
                    "đang có ${actualKeys.size}; thiếu ${missing.size}, thừa ${unexpected.size}" +
                    if (partialAlpha) "; số alpha khác bản phát hành, tiếp tục với tensor hiện có." else
                        ". Thiếu: ${missing.take(5).joinToString().ifBlank { "không có" }}. " +
                            "Ngoài layout: ${unexpected.take(5).joinToString().ifBlank { "không có" }}."
            )
        }

        for (key in factorKeys) {
            val tensor = header.optJSONObject(key)
                ?: throw IOException("$label thiếu descriptor tensor $key.")
            val dtype = tensor.optString("dtype", "")
            if (dtype != expectedDtype) {
                throw IOException("$label yêu cầu dtype $expectedDtype; tensor $key có dtype $dtype.")
            }
            val shape = tensor.optJSONArray("shape")
                ?: throw IOException("$label thiếu shape tensor $key.")
            if (shape.length() != 2) {
                throw IOException("$label chỉ nhận tensor 2D; tensor $key có rank ${shape.length()}.")
            }
            val tensorRank = if (key.endsWith(".lora_down")) {
                shape.optInt(0, -1)
            } else {
                shape.optInt(1, -1)
            }
            if (tensorRank != expectedRank) {
                throw IOException("$label yêu cầu LoRA rank $expectedRank; tensor $key có rank $tensorRank.")
            }
        }
        for (key in actualKeys.intersect(alphaKeys)) {
            val tensor = header.optJSONObject(key)
                ?: throw IOException("$label thiếu alpha tensor $key.")
            validatePeftAlphaShape(key, tensor)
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

    /**
     * Convert Qwen Image 2.1 Kohya/ComfyUI module stems to the exact
     * stable-diffusion.cpp model tensor namespace. For example:
     * lora_unet_transformer_blocks_0_attn_to_k
     *   -> model.diffusion_model.transformer_blocks.0.attn.to_k
     *
     * Do not use a blanket underscore-to-dot replacement: module identifiers
     * such as to_k, gate_layer and linear_1 contain meaningful underscores.
     * Unknown Kohya modules fail closed rather than being stored under a name
     * that can never match a Qwen model tensor.
     */
    private fun isQwenImage21Model(): Boolean = familyId in setOf(
        "qwen_image_2_1",
        "qwen_image_2_1_turbo",
        "qwen_image_2_1_omni",
        "qwen_image_2_1_uncensored_gguf"
    )

    // Split Z-Image projections are validated as complete groups below.
    private val kreaBiasModules = setOf("first", "last.linear", "tmlp.0", "tmlp.2", "txtmlp.1", "txtmlp.3", "tproj.1")
    private val directPattern = when (familyId) {
        "flux2_klein_4b" -> Regex("""(double_blocks\.\d+\.(img|txt)_(attn\.(qkv|proj)|mlp\.(0|2))|single_blocks\.\d+\.linear[12])""")
        "z_image_turbo" -> Regex("""(layers|noise_refiner|context_refiner)\.\d+\.(attention\.(qkv|out)|feed_forward\.w[123]|adaLN_modulation\.0)""")
        KreaLoras.MODEL -> Regex("""first|last\.linear|tmlp\.[02]|txtmlp\.[13]|tproj\.1|txtfusion\.projector|(?:txtfusion\.(?:layerwise|refiner)_)?blocks\.\d+\.(attn\.(wq|wk|wv|wo|gate)|mlp\.(gate|up|down))""")
        else -> null
    }

    private var directMatrices = emptyMap<String, Pair<Long, Long>>()
    private var flatNames = emptyMap<String, String?>()

    private fun prepareDirectTargets() {
        val current = checkpoint.matrices()
        if (current === directMatrices) return
        val names = current.keys.toMutableSet()
        if (familyId == "z_image_turbo") {
            for (key in current.keys) {
                if (key.endsWith(".attention.qkv")) {
                    for (axis in "qkv") names += key.removeSuffix("qkv") + "to_$axis"
                }
                if (key.endsWith(".attention.out")) names += key.removeSuffix("out") + "to_out.0"
            }
        }
        flatNames = names.groupBy { it.replace('.', '_') }.mapValues { it.value.singleOrNull() }
        directMatrices = current
    }

    private fun directModule(raw: String): String {
        val matrices = directMatrices
        if (matrices.isEmpty()) throw unsupportedLoraMapper()
        val stem = raw.removePrefix("base_model.model.").removePrefix("model.diffusion_model.")
            .removePrefix("diffusion_model.").removePrefix("transformer.").removeSuffix(".weight")
        var name = if (stem.startsWith("lora_unet_")) {
            val flat = stem.removePrefix("lora_unet_")
            flatNames[flat]
        } else stem
        if (familyId == "z_image_turbo" && name != null) {
            name = name.replace(".attention.to_out.0", ".attention.out")
                .replace(".attention.qkv.weight.1", ".attention.to_k")
                .replace(".attention.qkv.weight.2", ".attention.to_v")
            val split = zProjection.matchEntire(name)
            if (split != null && split.groupValues[1] + "qkv" in matrices) {
                return "model.diffusion_model.$name"
            }
        }
        if (name == null || directPattern?.matches(name) != true || name !in matrices) {
            throw IOException("Không tìm thấy module Linear tương thích trong ${familyId}: $raw")
        }
        return "model.diffusion_model.$name"
    }

    private val zProjection = Regex("""((?:layers|noise_refiner|context_refiner)\.\d+\.attention\.)to_([qkv])""")

    // Native get_out_diff concatenates the three low-rank products in slot order.
    // Rewrite descriptors only, preserving the byte offsets and per-axis alpha/scale.
    private fun packZImageProjections(header: JSONObject) {
        val prefix = "lora.model.diffusion_model."
        val roots = header.keys().asSequence().filter { it.endsWith(".lora_down") }
            .mapNotNull { zProjection.matchEntire(it.removePrefix(prefix).removeSuffix(".weight.lora_down")) }
            .map { it.groupValues[1] }.toSet()
        for (root in roots) {
            val fused = "$prefix${root}qkv.weight"
            val (rows, columns) = directMatrices.getValue(root + "qkv")
            if (rows != 3L * columns) throw IOException("Kích thước QKV Z-Image không hỗ trợ tại $root")
            for ((slot, axis) in "qkv".withIndex()) {
                var from = "$prefix${root}to_$axis.weight"
                val to = if (slot == 0) fused else "$fused.$slot"
                // On reopening, the first projection already occupies the unnumbered slot.
                if (slot == 0 && !header.has("$from.lora_down")) from = fused
                if (!header.has("$from.lora_down") || !header.has("$from.lora_up")) {
                    throw IOException("Thiếu thành phần $axis trong nhóm QKV tại $root")
                }
                if (from == to) continue
                for (suffix in listOf("lora_down", "lora_up", "alpha", "scale")) {
                    if (!header.has("$from.$suffix")) continue
                    if (header.has("$to.$suffix")) throw IOException("Trùng tensor QKV tại $to")
                    header.put("$to.$suffix", header.remove("$from.$suffix"))
                }
            }
        }
    }

    // Mirror qwen-lora-fused-mlp.patch without allocating full expanded matrices.
    private fun qwenMatrix(name: String, shapes: Map<String, Pair<Long, Long>>): Pair<Long, Long>? {
        shapes[name]?.let { return it }
        val root = name.substringBeforeLast('.') + "."
        if (!root.endsWith(".img_mlp.")) return null
        return when (name.substringAfterLast('.')) {
            "gate_up" -> {
                val gate = shapes[root + "gate_layer"] ?: return null
                if (gate != shapes[root + "proj"]) return null
                Math.multiplyExact(gate.first, 2L) to gate.second
            }
            "gate_layer", "proj" -> {
                val fused = shapes[root + "gate_up"] ?: return null
                if (fused.first % 2L != 0L) return null
                fused.first / 2L to fused.second
            }
            else -> null
        }
    }

    private fun validateCheckpointTargets(header: JSONObject, catalogQwen: Boolean, klein9: Boolean = false) {
        val zImage = familyId == "z_image_turbo"
        if (zImage) packZImageProjections(header)
        val direct = familyId in directModels
        val flux3 = familyId == "flux3_image_klein"
        if (!direct && !flux3 && !klein9 && !isQwenImage21Model()) return
        val shapes = if (direct) directMatrices else checkpoint.matrices()
        if (klein9 && shapes.isEmpty()) return // Storage-only check before model installation.
        // Only unpacked split-projection checkpoints expose the original matrix dimensions.
        // Leave fused QKV and packed ConvRot layouts to the native loader.
        if (flux3) {
            val query = shapes["single_blocks.0.q_proj"] ?: return
            if (query.first != query.second) return
        }
        val blocks = if (direct || flux3 || klein9) emptySet() else shapes.keys.filter { it.startsWith("transformer_blocks.") }
            .map { it.qwenBlockIndex() }.toSet()
        for (key in header.keys()) {
            if (!key.endsWith(".lora_down")) continue
            val stem = key.removeSuffix(".lora_down")
            val base = if (zImage) stem.removeSuffix(".1").removeSuffix(".2") else stem
            val name = base.removePrefix("lora.model.diffusion_model.").removeSuffix(".weight")
            if (direct || flux3 || klein9 || (catalogQwen && shapes.isNotEmpty())) {
                val shape = (if (catalogQwen) qwenMatrix(name, shapes) else shapes[name])
                    ?: throw IOException("Không có trọng số $name trong checkpoint.")
                val down = header.getJSONObject(key).getJSONArray("shape")
                val up = header.getJSONObject("$stem.lora_up").getJSONArray("shape")
                val split = zImage && name.endsWith(".attention.qkv") && header.has("$base.1.lora_down")
                val rows = if (split) shape.first / 3 else shape.first
                if (down.length() != 2 || up.length() != 2 ||
                    down.getLong(1) != shape.second || up.getLong(0) != rows) {
                    throw IOException("Sai kích thước LoRA $name, cần $rows × ${shape.second}.")
                }
            } else if (blocks.isNotEmpty() && name.startsWith("transformer_blocks.") &&
                name.qwenBlockIndex() !in blocks) {
                throw IOException("Block Qwen không có trong checkpoint: $name")
            }
        }
    }

    private fun String.qwenBlockIndex() = substringAfter("transformer_blocks.").substringBefore('.')

    private fun unsupportedLoraMapper(): IOException = IOException(
        "MyAI chưa có bộ ánh xạ tensor LoRA đã xác minh cho kiến trúc " +
            familyId + ". Không chuyển adapter qua mapper Qwen/FLUX khác."
    )

    private fun normalizePeftModuleForCurrentModel(original: String): String = when {
        isQwenImage21Model() -> normalizeQwenPeftModule(original)
        familyId == "flux3_image_klein" -> normalizeFlux3PeftModule(original)
        familyId == "flux2_klein_9b" -> normalizeFlux2PeftModule(original)
        familyId in directModels -> directModule(original)
        else -> throw unsupportedLoraMapper()
    }

    private fun normalizeKohyaStemForCurrentModel(original: String): String = when {
        isQwenImage21Model() -> normalizeQwenKohyaStem(original)
        familyId == "flux3_image_klein" -> normalizeFlux3KohyaStem(original)
        familyId == "flux2_klein_9b" -> normalizeFlux2KohyaStem(original)
        familyId in directModels -> directModule(original)
        else -> throw unsupportedLoraMapper()
    }

    private fun normalizeNativeLoraStemForCurrentModel(original: String, qwenModel: Boolean): String = when {
        qwenModel && isQwenImage21Model() -> normalizeQwenNativeLoraStem(original)
        familyId == "flux3_image_klein" -> normalizeFlux3KohyaStem(original)
        familyId == "flux2_klein_9b" -> normalizeFlux2KohyaStem(original)
        familyId in directModels -> directModule(original)
        else -> throw unsupportedLoraMapper()
    }

    /**
     * Kohya exports inconsistently include the parameter suffix in the module
     * stem for scalar alpha keys, e.g. lora_unet_...linear2.weight.alpha.
     * Factor keys often omit that suffix. Strip only repeated terminal
     * ".weight" segments before applying an architecture-specific mapping.
     */
    private fun stripKohyaTerminalWeightSuffixes(original: String): String {
        var module = original.trim('.')
        while (module.endsWith(".weight")) {
            module = module.removeSuffix(".weight")
        }
        return module
    }

    private fun validateNoAlphaScaleConflicts(header: JSONObject) {
        val alphaBases = mutableSetOf<String>()
        val scaleBases = mutableSetOf<String>()
        val keys = header.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!key.startsWith("lora.")) continue
            when {
                key.endsWith(".alpha") -> alphaBases += key.removeSuffix(".alpha")
                key.endsWith(".scale") -> scaleBases += key.removeSuffix(".scale")
            }
        }
        val conflicts = alphaBases.intersect(scaleBases)
        if (conflicts.isNotEmpty()) {
            throw IOException(
                "Một module LoRA không được chứa đồng thời alpha và scale: " +
                    conflicts.sorted().take(5).joinToString()
            )
        }
    }

    /**
     * FLUX.3 has image, image-conditioning and text mode streams. Its native
     * graph keeps separate q/k/v projections and uses q_proj/k_proj/v_proj,
     * attn_out, mlp_in and mlp_out names. Never reuse the fused FLUX.2 mapper.
     */
    private fun normalizeFlux3PeftModule(original: String): String {
        var module = original.trim('.')
        val wrappers = listOf(
            "base_model.model.",
            "base_model.",
            "model.diffusion_model.",
            "diffusion_model.",
            "model.",
            "transformer."
        )
        var changed = true
        while (changed) {
            changed = false
            wrappers.firstOrNull { module.startsWith(it) }?.let {
                module = module.removePrefix(it)
                changed = true
            }
        }
        while (module.endsWith(".weight")) module = module.removeSuffix(".weight")
        if (module.isBlank() || module.contains("..")) {
            throw IOException("Tên module PEFT FLUX.3 không hợp lệ: " + original)
        }

        val imageMode = FLUX3_IMAGE_PATTERN
            .matchEntire(module)
        val textMode = FLUX3_TEXT_PATTERN
            .matchEntire(module)
        val singleMode = FLUX3_SINGLE_PATTERN
            .matchEntire(module)

        val nativeModule = when {
            imageMode != null -> {
                val mode = imageMode.groupValues[1]
                val index = imageMode.groupValues[2]
                val suffix = normalizeFlux3BlockSuffix(imageMode.groupValues[3], original)
                "content_mode_blocks." + mode + "." + index + "." + suffix
            }
            textMode != null -> {
                val index = textMode.groupValues[1]
                val suffix = normalizeFlux3BlockSuffix(textMode.groupValues[2], original)
                "txt_mode_blocks." + index + "." + suffix
            }
            singleMode != null -> {
                val index = singleMode.groupValues[1]
                val suffix = normalizeFlux3BlockSuffix(singleMode.groupValues[2], original)
                "single_blocks." + index + "." + suffix
            }
            else -> {
                val roots = mapOf(
                    // Native BFL/ComfyUI names.
                    "emb_in.image" to "emb_in.image",
                    "emb_in.image_cond" to "emb_in.image_cond",
                    "txt_in" to "txt_in",
                    "time_in.in_layer" to "time_in.in_layer",
                    "time_in.out_layer" to "time_in.out_layer",
                    "ref_time_in.in_layer" to "ref_time_in.in_layer",
                    "ref_time_in.out_layer" to "ref_time_in.out_layer",
                    "early_stream_modulations.image.lin" to "early_stream_modulations.image.lin",
                    "early_stream_modulations.image_cond.lin" to "early_stream_modulations.image_cond.lin",
                    "early_stream_modulations.txt.lin" to "early_stream_modulations.txt.lin",
                    "single_stream_modulations.image.lin" to "single_stream_modulations.image.lin",
                    "single_stream_modulations.image_cond.lin" to "single_stream_modulations.image_cond.lin",
                    "single_stream_modulations.txt.lin" to "single_stream_modulations.txt.lin",
                    "final_layer.image.linear" to "final_layer.image.linear",
                    "final_layer.image.adaLN_modulation.1" to "final_layer.image.adaLN_modulation.1",
                    // Diffusers aliases for optional non-block targets.
                    "x_embedders.image" to "emb_in.image",
                    "x_embedders.image_cond" to "emb_in.image_cond",
                    "context_embedder" to "txt_in",
                    "time_text_embed.timestep_embedder.linear_1" to "time_in.in_layer",
                    "time_text_embed.timestep_embedder.linear_2" to "time_in.out_layer",
                    "proj_out" to "final_layer.image.linear",
                    "early_stream_modulations.image.linear" to "early_stream_modulations.image.lin",
                    "early_stream_modulations.image_cond.linear" to "early_stream_modulations.image_cond.lin",
                    "early_stream_modulations.txt.linear" to "early_stream_modulations.txt.lin",
                    "single_stream_modulations.image.linear" to "single_stream_modulations.image.lin",
                    "single_stream_modulations.image_cond.linear" to "single_stream_modulations.image_cond.lin",
                    "single_stream_modulations.txt.linear" to "single_stream_modulations.txt.lin"
                )
                roots[module] ?: throw IOException("Module FLUX.3 không hợp lệ: $original")
            }
        }
        return "model.diffusion_model." + nativeModule
    }

    private fun normalizeFlux3BlockSuffix(original: String, fullName: String): String {
        return when (original) {
            "attn.to_q", "q_proj" -> "q_proj"
            "attn.to_k", "k_proj" -> "k_proj"
            "attn.to_v", "v_proj" -> "v_proj"
            "attn.to_out.0", "attn_out" -> "attn_out"
            "ff.linear_in", "mlp_in" -> "mlp_in"
            "ff.linear_out", "mlp_out" -> "mlp_out"
            "norm.query_norm", "norm.query_norm.scale" -> "norm.query_norm.scale"
            "norm.key_norm", "norm.key_norm.scale" -> "norm.key_norm.scale"
            "qkv" -> "qkv"
            else -> throw IOException("Module block FLUX.3 không hợp lệ: $fullName")
        }
    }

    /**
     * Kohya commonly flattens the mode stream and block index into underscores.
     * Parse the stream/index explicitly; never blanket-replace underscores in
     * module names such as image_cond, query_norm or mlp_in.
     */
    private fun normalizeFlux3KohyaStem(original: String): String {
        if (!original.startsWith("lora_unet_")) {
            return normalizeFlux3PeftModule(original)
        }
        val module = stripKohyaTerminalWeightSuffixes(original.removePrefix("lora_unet_"))
        val imageMode = FLUX3_KOHYA_IMAGE_PATTERN
            .matchEntire(module)
        val textMode = FLUX3_KOHYA_TEXT_PATTERN.matchEntire(module)
        val singleMode = FLUX3_KOHYA_SINGLE_PATTERN
            .matchEntire(module)
        val dotted = when {
            imageMode != null -> "mode_blocks." + imageMode.groupValues[1] + "." +
                imageMode.groupValues[2] + "." + normalizeFlux3KohyaSuffix(imageMode.groupValues[3], original)
            textMode != null -> "mode_blocks.txt." + textMode.groupValues[1] + "." +
                normalizeFlux3KohyaSuffix(textMode.groupValues[2], original)
            singleMode != null -> "single_transformer_blocks." + singleMode.groupValues[1] + "." +
                normalizeFlux3KohyaSuffix(singleMode.groupValues[2], original)
            else -> throw IOException("Module Kohya FLUX.3 không hợp lệ: $original")
        }
        return normalizeFlux3PeftModule(dotted)
    }

    private fun normalizeFlux3KohyaSuffix(original: String, fullName: String): String {
        return when (original) {
            "attn_to_q" -> "attn.to_q"
            "attn_to_k" -> "attn.to_k"
            "attn_to_v" -> "attn.to_v"
            "attn_to_out_0" -> "attn.to_out.0"
            "ff_linear_in" -> "ff.linear_in"
            "ff_linear_out" -> "ff.linear_out"
            "norm_query_norm" -> "norm.query_norm"
            "norm_key_norm" -> "norm.key_norm"
            "q_proj", "k_proj", "v_proj", "qkv", "attn_out", "mlp_in", "mlp_out" -> original
            else -> throw IOException("Module Kohya FLUX.3 không hợp lệ: $fullName")
        }
    }

    /**
     * FLUX.2 Klein is represented by a fused native graph in the pinned
     * stable-diffusion.cpp revision. Normalize PEFT/Diffusers names to that
     * graph, not to Diffusers names: otherwise import succeeds while native
     * runtime cannot find the target model tensors.
     */
    private fun normalizeFlux2PeftModule(original: String): String =
        normalizeFlux2PeftTarget(original).module

    /**
     * FLUX.2 Klein's native graph fuses Q/K/V into qkv and single-block
     * Q/K/V/proj_mlp into linear1. The native LoRA runtime supports indexed
     * factors (weight, weight.1, weight.2, ...) and concatenates their deltas
     * in output order. Preserve the original low-rank factors and their own
     * alpha values instead of rejecting them or incorrectly aliasing a slice.
     */
    private fun normalizeFlux2PeftTarget(original: String): Flux2PeftTarget {
        var module = original.trim('.')
        if (module.startsWith("lora_unet_")) {
            return Flux2PeftTarget(
                normalizeFlux2KohyaStem(module).removeSuffix(".weight")
            )
        }

        val wrappers = listOf(
            "base_model.model.",
            "base_model.",
            "model.diffusion_model.",
            "diffusion_model.",
            "model.",
            "transformer."
        )
        var changed = true
        while (changed) {
            changed = false
            wrappers.firstOrNull { module.startsWith(it) }?.let {
                module = module.removePrefix(it)
                changed = true
            }
        }
        // Re-opened normalized files encode extra fused factors as
        // <native-weight>.1/.2/.3. Recover that index before stripping ".weight".
        val indexedWeight = INDEXED_WEIGHT_PATTERN.matchEntire(module)
        val explicitFactorIndex = indexedWeight?.groupValues?.get(2)?.toIntOrNull()
        if (indexedWeight != null && explicitFactorIndex == null) {
            throw IOException("FLUX.2 native factor index không hợp lệ: " + original)
        }
        if (indexedWeight != null) module = indexedWeight.groupValues[1]
        while (module.endsWith(".weight")) {
            module = module.removeSuffix(".weight")
        }
        if (module.isBlank() || module.contains("..")) {
            throw IOException("Tên module PEFT FLUX.2 không hợp lệ: " + original)
        }

        val double = TRANSFORMER_BLOCK_PATTERN.matchEntire(module)
        if (double != null) {
            val block = double.groupValues[1].toIntOrNull()
                ?: throw IOException("Chỉ số FLUX.2 double-block không hợp lệ: " + original)
            if (block !in 0 until 8) {
                throw IOException("FLUX.2 Klein 9B chỉ có double-block 0–7: " + original)
            }
            val (mapped, factorIndex) = when (double.groupValues[2]) {
                "attn.to_q" -> "img_attn.qkv" to 0
                "attn.to_k" -> "img_attn.qkv" to 1
                "attn.to_v" -> "img_attn.qkv" to 2
                "attn.add_q_proj" -> "txt_attn.qkv" to 0
                "attn.add_k_proj" -> "txt_attn.qkv" to 1
                "attn.add_v_proj" -> "txt_attn.qkv" to 2
                "attn.to_out.0" -> "img_attn.proj" to null
                "attn.to_add_out" -> "txt_attn.proj" to null
                "ff.linear_in", "ff.net.0.proj" -> "img_mlp.0" to null
                "ff.linear_out", "ff.net.2" -> "img_mlp.2" to null
                "ff_context.linear_in", "ff_context.net.0.proj" -> "txt_mlp.0" to null
                "ff_context.linear_out", "ff_context.net.2" -> "txt_mlp.2" to null
                else -> throw IOException(
                    "Diffusers FLUX.2 double-block target chưa được ánh xạ vào native Klein: " + original
                )
            }
            return Flux2PeftTarget(
                "model.diffusion_model.double_blocks." + block + "." + mapped,
                factorIndex
            )
        }

        val single = SINGLE_TRANSFORMER_BLOCK_PATTERN.matchEntire(module)
        if (single != null) {
            val block = single.groupValues[1].toIntOrNull()
                ?: throw IOException("Chỉ số FLUX.2 single-block không hợp lệ: " + original)
            if (block !in 0 until 24) {
                throw IOException("FLUX.2 Klein 9B chỉ có single-block 0–23: " + original)
            }
            val (mapped, factorIndex) = when (single.groupValues[2]) {
                "attn.to_q" -> "linear1" to 0
                "attn.to_k" -> "linear1" to 1
                "attn.to_v" -> "linear1" to 2
                "proj_mlp" -> "linear1" to 3
                "attn.to_qkv_mlp_proj" -> "linear1" to null
                "attn.to_out", "attn.to_out.0" -> "linear2" to null
                else -> throw IOException(
                    "Diffusers FLUX.2 single-block target chưa được ánh xạ vào native Klein: " + original
                )
            }
            return Flux2PeftTarget(
                "model.diffusion_model.single_blocks." + block + "." + mapped,
                factorIndex
            )
        }

        val doubleNative = FLUX2_DOUBLE_PATTERN.matchEntire(module)
        if (doubleNative != null) {
            val block = doubleNative.groupValues[1].toIntOrNull()
                ?: throw IOException("Chỉ số FLUX.2 double-block không hợp lệ: " + original)
            if (block !in 0 until 8) {
                throw IOException("FLUX.2 Klein 9B chỉ có double-block 0–7: " + original)
            }
            val valid = setOf(
                "img_attn.qkv", "img_attn.proj",
                "txt_attn.qkv", "txt_attn.proj",
                "img_mlp.0", "img_mlp.2",
                "txt_mlp.0", "txt_mlp.2"
            )
            if (doubleNative.groupValues[2] !in valid) {
                throw IOException("Native FLUX.2 double-block module không tồn tại: " + original)
            }
            return Flux2PeftTarget("model.diffusion_model." + module, explicitFactorIndex)
        }

        val singleNative = FLUX2_SINGLE_PATTERN.matchEntire(module)
        if (singleNative != null) {
            val block = singleNative.groupValues[1].toIntOrNull()
                ?: throw IOException("Chỉ số FLUX.2 single-block không hợp lệ: " + original)
            if (block !in 0 until 24) {
                throw IOException("FLUX.2 Klein 9B chỉ có single-block 0–23: " + original)
            }
            return Flux2PeftTarget("model.diffusion_model." + module, explicitFactorIndex)
        }

        val rootAliases = mapOf(
            "img_in" to "img_in",
            "x_embedder" to "img_in",
            "txt_in" to "txt_in",
            "context_embedder" to "txt_in",
            "time_in.in_layer" to "time_in.in_layer",
            "time_guidance_embed.timestep_embedder.linear_1" to "time_in.in_layer",
            "time_in.out_layer" to "time_in.out_layer",
            "time_guidance_embed.timestep_embedder.linear_2" to "time_in.out_layer",
            "double_stream_modulation_img.lin" to "double_stream_modulation_img.lin",
            "double_stream_modulation_txt.lin" to "double_stream_modulation_txt.lin",
            "single_stream_modulation.lin" to "single_stream_modulation.lin",
            "final_layer.adaLN_modulation.1" to "final_layer.adaLN_modulation.1",
            "norm_out.linear" to "final_layer.adaLN_modulation.1",
            "final_layer.linear" to "final_layer.linear",
            "proj_out" to "final_layer.linear"
        )
        rootAliases[module]?.let {
            return Flux2PeftTarget("model.diffusion_model." + it)
        }

        throw IOException("PEFT FLUX.2 target không thuộc native Klein graph: " + original)
    }

    /**
     * Native LoRA stores factor index 0 at the unsuffixed base name, which is
     * also used by a complete fused QKV/linear1 adapter. Disambiguate by the
     * up-projection output width: 4096 means slice 0; 12288/36864 means the
     * complete fused projection. Indexed .1/.2/.3 factors remain explicit.
     */
    private fun resolveFlux2NativeTarget(
        nativeBase: String,
        downTensor: JSONObject,
        upTensor: JSONObject
    ): Flux2PeftTarget {
        val target = normalizeFlux2PeftTarget(nativeBase)
        if (target.factorIndex != null) return target
        val module = target.module.removePrefix("model.diffusion_model.")
        val outputWidth = upTensor.optJSONArray("shape")?.optLong(0, -1L) ?: -1L
        val isSplitQkv = FLUX2_QKV_PATTERN
            .matches(module)
        val isSplitSingleQ = FLUX2_LINEAR1_PATTERN
            .matches(module)
        return when {
            isSplitQkv && outputWidth == 4096L -> target.copy(factorIndex = 0)
            isSplitSingleQ && outputWidth == 4096L -> target.copy(factorIndex = 0)
            else -> target
        }
    }

    private fun validateFlux2NativePairShape(
        nativeBase: String,
        downTensor: JSONObject,
        upTensor: JSONObject
    ) {
        val target = resolveFlux2NativeTarget(nativeBase, downTensor, upTensor)
        validateFlux2PeftTargetShape(nativeBase, target, downTensor, upTensor)
    }

    /** Ensure split projections form a contiguous output prefix for native concatenation. */
    private fun validateFlux2PeftGroups(targets: Map<String, Flux2PeftTarget>) {
        targets.entries
            .filter { it.value.factorIndex != null }
            .groupBy { it.value.module }
            .forEach { (module, entries) ->
                val indices = entries.mapNotNull { it.value.factorIndex }
                if (indices.size != indices.distinct().size) {
                    throw IOException("FLUX.2 fused target bị ánh xạ trùng factor index: " + module)
                }
                val maximum = indices.maxOrNull()
                    ?: return@forEach
                val expected = (0..maximum).toSet()
                if (indices.toSet() != expected) {
                    throw IOException(
                        "LoRA FLUX.2 split target không liên tục cho " + module +
                            ": có " + indices.sorted().joinToString() +
                            ", cần bắt đầu từ factor 0 và không được bỏ lát ở giữa."
                    )
                }
                val maxAllowed = if (module.endsWith(".linear1")) 3 else 2
                if (maximum > maxAllowed) {
                    throw IOException("FLUX.2 fused target có factor index vượt giới hạn: " + module)
                }
            }
    }

    /**
     * FLUX.2 Klein 9B is hidden_size=4096, 8 double blocks and 24 single blocks.
     * Validate known projection dimensions here so a Klein 4B (3072-wide) LoRA
     * cannot be accepted and only fail later inside the native graph.
     */
    private fun validateFlux2PeftTargetShape(
        sourceName: String,
        target: Flux2PeftTarget,
        downTensor: JSONObject,
        upTensor: JSONObject
    ) {
        val module = target.module.removePrefix("model.diffusion_model.")
        val expected = when {
            FLUX2_QKV_PATTERN.matches(module) ->
                if (target.factorIndex == null) 4096 to 12288 else 4096 to 4096
            FLUX2_PROJ_PATTERN.matches(module) ->
                4096 to 4096
            FLUX2_MLP_INPUT_PATTERN.matches(module) ->
                4096 to 24576
            FLUX2_MLP_OUTPUT_PATTERN.matches(module) ->
                12288 to 4096
            FLUX2_LINEAR1_PATTERN.matches(module) ->
                when (target.factorIndex) {
                    0, 1, 2 -> 4096 to 4096
                    3 -> 4096 to 24576
                    else -> 4096 to 36864
                }
            FLUX2_LINEAR2_PATTERN.matches(module) ->
                16384 to 4096
            else -> null
        } ?: return

        val downShape = downTensor.optJSONArray("shape")
        val upShape = upTensor.optJSONArray("shape")
        val actualInput = downShape?.optLong(1, -1L) ?: -1L
        val actualOutput = upShape?.optLong(0, -1L) ?: -1L
        if (actualInput != expected.first.toLong() || actualOutput != expected.second.toLong()) {
            throw IOException(
                "FLUX.2 Klein 9B shape không khớp tại " + sourceName +
                    ": nhận input/output " + actualInput + "/" + actualOutput +
                    ", cần " + expected.first + "/" + expected.second +
                    ". Có thể đây là LoRA Klein 4B hoặc adapter khác kiến trúc."
            )
        }
    }

    /**
     * Convert Kohya stems to exact stable-diffusion.cpp parameter names.
     * Keep attention factors fused because native SelfAttention exposes qkv.
     */
    private fun normalizeFlux2KohyaStem(original: String): String {
        if (!original.startsWith("lora_unet_")) {
            return normalizeFlux2PeftModule(original)
        }
        val module = stripKohyaTerminalWeightSuffixes(original.removePrefix("lora_unet_"))
        val double = FLUX2_KOHYA_DOUBLE_PATTERN.matchEntire(module)
        if (double != null) {
            val index = double.groupValues[1]
            val mapped = when (double.groupValues[2]) {
                "img_attn_qkv" -> "img_attn.qkv"
                "img_attn_proj" -> "img_attn.proj"
                "txt_attn_qkv" -> "txt_attn.qkv"
                "txt_attn_proj" -> "txt_attn.proj"
                "img_mlp_0" -> "img_mlp.0"
                "img_mlp_2" -> "img_mlp.2"
                "txt_mlp_0" -> "txt_mlp.0"
                "txt_mlp_2" -> "txt_mlp.2"
                else -> throw IOException(
                    "FLUX.2 Kohya double-block target không có trong native Klein graph: " + original
                )
            }
            return "model.diffusion_model.double_blocks." + index + "." + mapped
        }

        val single = FLUX2_KOHYA_SINGLE_PATTERN.matchEntire(module)
        if (single != null) {
            return "model.diffusion_model.single_blocks." +
                single.groupValues[1] + "." + single.groupValues[2]
        }

        val roots = mapOf(
            "img_in" to "img_in",
            "txt_in" to "txt_in",
            "time_in_in_layer" to "time_in.in_layer",
            "time_in_out_layer" to "time_in.out_layer",
            "double_stream_modulation_img_lin" to "double_stream_modulation_img.lin",
            "double_stream_modulation_txt_lin" to "double_stream_modulation_txt.lin",
            "single_stream_modulation_lin" to "single_stream_modulation.lin",
            "final_layer_adaLN_modulation_1" to "final_layer.adaLN_modulation.1",
            "final_layer_linear" to "final_layer.linear"
        )
        return roots[module]?.let { "model.diffusion_model." + it }
            ?: throw IOException(
                "FLUX.2 Kohya namespace không thuộc native Klein graph hoặc chưa được hỗ trợ: " + original
            )
    }

    private fun normalizeQwenKohyaStem(original: String): String {
        if (!original.startsWith("lora_unet_")) return original
        val module = stripKohyaTerminalWeightSuffixes(original.removePrefix("lora_unet_"))
        val rootModules = mapOf(
            "img_in" to "img_in",
            "txt_in_in_layer" to "txt_in.in_layer",
            "txt_in_out_layer" to "txt_in.out_layer",
            "time_in_in_layer" to "time_text_embed.timestep_embedder.linear_1",
            "time_in_out_layer" to "time_text_embed.timestep_embedder.linear_2",
            "modulation_1" to "modulation.1",
            "norm_out_linear" to "norm_out.linear",
            "proj_out" to "proj_out"
        )
        rootModules[module]?.let { return normalizeQwenPeftModule(it) }

        val match = QWEN_KOHYA_BLOCK_PATTERN
            .matchEntire(module)
            ?: throw IOException(
                "Namespace Kohya không thuộc Qwen Image 2.1 hoặc chưa được ánh xạ: " + original
            )
        val blockIndex = match.groupValues[1]
        val suffix = match.groupValues[2]
        val targetSuffix = when (suffix) {
            "attn_to_q" -> "attn.to_q"
            "attn_to_k" -> "attn.to_k"
            "attn_to_v" -> "attn.to_v"
            "attn_to_out_0" -> "attn.to_out.0"
            "img_mlp_gate_layer" -> "img_mlp.gate_layer"
            "img_mlp_proj" -> "img_mlp.proj"
            "img_mlp_out" -> "img_mlp.out"
            "txt_mlp_gate_layer" -> "txt_mlp.gate_layer"
            "txt_mlp_proj" -> "txt_mlp.proj"
            "txt_mlp_out" -> "txt_mlp.out"
            else -> throw IOException(
                "Module Kohya Qwen Image 2.1 chưa được ánh xạ an toàn: " + original
            )
        }
        return normalizeQwenPeftModule("transformer_blocks.$blockIndex.$targetSuffix")
    }

    private fun normalizeQwenPeftModule(original: String): String {
        // Some exports repeat the target parameter suffix in the module stem,
        // e.g. transformer_blocks.20.img_mlp.out.weight.weight.lora_A.weight.
        // The native Qwen graph has exactly one terminal ".weight" before
        // .lora_down/.lora_up/.alpha. Remove every redundant terminal copy here;
        // the PEFT conversion below adds exactly one back.
        var module = original.trim('.')
        while (module.endsWith(".weight")) {
            module = module.removeSuffix(".weight")
        }

        // Remove only known Diffusers/PEFT wrappers. Never translate text
        // encoders, VAE, or arbitrary nested modules into Qwen DiT weights.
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

        // Qwen Image 2.1 has valid projection modules outside its transformer
        // blocks. This list mirrors the pinned QwenImage21Model graph and
        // accepts only concrete module paths that the runtime actually builds.
        val rootModules = setOf(
            "img_in",
            "txt_in.in_layer",
            "txt_in.out_layer",
            "time_text_embed.timestep_embedder.linear_1",
            "time_text_embed.timestep_embedder.linear_2",
            "modulation.1",
            "norm_out.linear",
            "proj_out"
        )
        if (module in rootModules) {
            return "model.diffusion_model." + module
        }

        // Some exporters retain a fully-qualified native model prefix. Keep
        // only transformer_blocks.N paths after validating the wrapper chain.
        val blockMarker = "transformer_blocks."
        val index = module.indexOf(blockMarker)
        if (index < 0) {
            throw IOException(
                "Tensor PEFT không thuộc module Qwen Image 2.1 được hỗ trợ: " + original
            )
        }
        val wrapperPrefix = module.substring(0, index)
        val wrapperParts = wrapperPrefix.removeSuffix(".")
            .split('.').filter { it.isNotBlank() }
        val allowedWrappers = setOf("model", "diffusion_model", "transformer", "base_model")
        if (wrapperParts.any { it !in allowedWrappers }) {
            throw IOException("Tensor PEFT có tiền tố module không được hỗ trợ: " + original)
        }

        module = module.substring(index)
        val blockMatch = TRANSFORMER_BLOCK_PATTERN.matchEntire(module)
            ?: throw IOException("Đường dẫn tensor không đúng cấu trúc block Qwen: " + original)
        val blockIndex = blockMatch.groupValues[1].toLongOrNull()
            ?: throw IOException("Chỉ số block Qwen không hợp lệ: " + original)
        if (blockIndex !in 0L..31L && checkpoint.matrices().keys.none {
                it.startsWith("transformer_blocks.$blockIndex.")
            }) {
            throw IOException("Chỉ số block Qwen vượt giới hạn an toàn: " + original)
        }

        // Exact Linear targets from the pinned QwenImage21 model graph.
        // Removed joint-attention projections, non-affine norms and txt_mlp
        // are not valid adapter destinations in this runtime.
        val blockLinearModules = setOf(
            "attn.to_q",
            "attn.to_k",
            "attn.to_v",
            "attn.to_out.0",
            "img_mlp.gate_up",
            "img_mlp.gate_layer",
            "img_mlp.proj",
            "img_mlp.out"
        )
        val targetModule = blockMatch.groupValues[2]
        if (targetModule !in blockLinearModules || module.contains('/') || module.contains("..")) {
            throw IOException(
                "Module Qwen Image 2.1 không tồn tại hoặc không có Linear adapter tương thích: " + original
            )
        }
        return "model.diffusion_model." + module
    }

    private fun validateFloatingAdapterTensor(name: String, tensor: JSONObject) {
        val dtype = tensor.optString("dtype", "")
        if (dtype !in FLOAT_ADAPTER_DTYPES) {
            throw IOException("Tensor LoRA phải dùng dtype số thực được hỗ trợ: " + name + " (" + dtype + ").")
        }
    }

    private fun validateAdapterScalar(name: String, tensor: JSONObject) {
        val kind = when {
            name.endsWith(".alpha") -> "alpha"
            name.endsWith(".scale") -> "scale"
            else -> "alpha/scale"
        }
        val shape = tensor.optJSONArray("shape")
            ?: throw IOException("Tensor $kind thiếu shape: " + name)
        if (shape.length() > 1 || (shape.length() == 1 && shape.optLong(0, -1L) != 1L)) {
            throw IOException("Tensor $kind phải là scalar: " + name)
        }
        val dtype = tensor.optString("dtype", "")
        if (dtype !in FLOAT_ADAPTER_DTYPES) {
            throw IOException(
                "Tensor $kind phải dùng dtype số thực được hỗ trợ: " + name + " (" + dtype + ")."
            )
        }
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
        validateFloatingAdapterTensor(base + " lora_down", downTensor)
        validateFloatingAdapterTensor(base + " lora_up", upTensor)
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

    // HTP repacks weights. A ggml view of a repacked fused matrix cannot
    // safely use the source file's row stride. Register each projection as
    // its own weight instead, including a private copy of the shared A factor.
    private data class PayloadCopy(val offset: Long, val length: Long)

    private fun splitQwenCatalogMlp(
        header: JSONObject, shapes: Map<String, Pair<Long, Long>>, payloadSize: Long
    ): List<PayloadCopy> {
        val copies = mutableListOf<PayloadCopy>()
        var tail = payloadSize
        val suffix = "gate_up.weight.lora_up"
        val roots = header.keys().asSequence().filter { it.endsWith(".img_mlp.$suffix") }
            .map { it.removeSuffix(suffix) }.toList()
        for (root in roots) {
            val module = root.removePrefix("lora.model.diffusion_model.")
            if (module + "gate_up" in shapes || module + "gate_layer" !in shapes) continue
            for (factor in listOf("lora_down", "lora_up", "alpha", "scale")) {
                val key = root + "gate_up.weight." + factor
                val tensor = header.optJSONObject(key) ?: continue
                val gate = root + "gate_layer.weight." + factor
                val proj = root + "proj.weight." + factor
                if (header.has(gate) || header.has(proj)) throw IOException("Trùng đích MLP Qwen: $module")
                val range = tensor.getJSONArray("data_offsets")
                val start = range.getLong(0)
                val end = range.getLong(1)
                val second = JSONObject(tensor.toString())
                if (factor == "lora_up") {
                    val rows = tensor.getJSONArray("shape").getLong(0)
                    if (rows % 2L != 0L) throw IOException("Không thể tách MLP Qwen: $module")
                    val mid = start + (end - start) / 2
                    tensor.getJSONArray("shape").put(0, rows / 2)
                    second.getJSONArray("shape").put(0, rows / 2)
                    range.put(1, mid)
                    second.getJSONArray("data_offsets").put(0, mid)
                } else {
                    copies += PayloadCopy(start, end - start)
                    second.put("data_offsets", JSONArray().put(tail).put(tail + end - start))
                    tail += end - start
                }
                header.remove(key)
                header.put(gate, tensor)
                header.put(proj, second)
            }
        }
        if (copies.isNotEmpty()) {
            validateTensorDescriptors(header, tail)
            validateCheckpointTargets(header, true)
        }
        return copies
    }

    private fun rewriteSafetensorsHeader(
        file: File,
        oldHeaderLength: Long,
        header: JSONObject,
        appendedPayload: ByteArray,
        copies: List<PayloadCopy>
    ) {
        val rawJson = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawJson.size % 8) % 8
        val newHeaderBytes = rawJson + ByteArray(padding) { 0x20 }
        if (newHeaderBytes.size > MAX_HEADER_BYTES) throw IOException("Header LoRA sau chuẩn hóa quá lớn.")

        if (file.length() - oldHeaderLength + newHeaderBytes.size + appendedPayload.size +
            copies.sumOf { it.length } > MAX_FILE_BYTES) throw IOException("LoRA sau chuẩn hóa vượt giới hạn.")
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
                    // New alpha scalars sit after the original payload; all
                    // pre-existing tensor offsets therefore remain unchanged.
                    if (appendedPayload.isNotEmpty()) output.write(appendedPayload)
                    val sourceSize = file.length() - 8L - oldHeaderLength
                    for (copy in copies) {
                        if (copy.offset >= sourceSize) {
                            // A synthesized scalar lives in the appended alpha payload.
                            output.write(appendedPayload, (copy.offset - sourceSize).toInt(), copy.length.toInt())
                            continue
                        }
                        input.channel.position(8L + oldHeaderLength + copy.offset)
                        var remaining = copy.length
                        while (remaining > 0) {
                            val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                            if (count <= 0) throw IOException("Thiếu dữ liệu khi tách MLP Qwen.")
                            output.write(buffer, 0, count)
                            remaining -= count
                        }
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
        private val storageLock = Any()
        /**
         * Read the per-model master switch without constructing the repository.
         * A malformed settings file fails closed rather than being mistaken for OFF.
         */
        internal fun isMasterSwitchEnabled(modelDir: File): Boolean {
            val config = File(modelDir, CONFIG_FILE_NAME)
            if (!config.exists()) return false
            if (!config.isFile || config.length() > 1024L * 1024L) {
                throw IOException("Cấu hình LoRA không phải file hợp lệ hoặc vượt quá 1 MiB.")
            }
            val payload = try {
                JSONObject(config.readText(StandardCharsets.UTF_8))
            } catch (error: Exception) {
                throw IOException("Không đọc được cấu hình bật/tắt LoRA.", error)
            }
            return payload.optJSONObject(MANAGER_SETTINGS_KEY)?.optBoolean("enabled", false) ?: false
        }

        // Immutable patterns are shared across adapters and generation requests.
        private val PEFT_PAIR_PATTERN = Regex("""^(.*)\.(lora_A|lora_B)(?:\.([A-Za-z0-9_-]+))?\.weight$""")
        private val FLUX3_IMAGE_PATTERN = Regex("""^(?:content_)?mode_blocks\.(image|image_cond)\.(\d+)\.(.+)$""")
        private val FLUX3_TEXT_PATTERN = Regex("""^(?:(?:content_)?mode_blocks\.txt|txt_mode_blocks)\.(\d+)\.(.+)$""")
        private val FLUX3_SINGLE_PATTERN = Regex("""^(?:single_transformer_blocks|single_blocks)\.(\d+)\.(.+)$""")
        private val FLUX3_KOHYA_IMAGE_PATTERN = Regex("""^(?:content_)?mode_blocks_(image|image_cond)_(\d+)_(.+)$""")
        private val FLUX3_KOHYA_TEXT_PATTERN = Regex("""^(?:mode_blocks_txt|txt_mode_blocks)_(\d+)_(.+)$""")
        private val FLUX3_KOHYA_SINGLE_PATTERN = Regex("""^(?:single_transformer_blocks|single_blocks)_(\d+)_(.+)$""")
        private val INDEXED_WEIGHT_PATTERN = Regex("""^(.*)\.weight\.(\d+)$""")
        private val TRANSFORMER_BLOCK_PATTERN = Regex("""^transformer_blocks\.(\d+)\.(.+)$""")
        private val SINGLE_TRANSFORMER_BLOCK_PATTERN = Regex("""^single_transformer_blocks\.(\d+)\.(.+)$""")
        private val FLUX2_DOUBLE_PATTERN = Regex("""^double_blocks\.(\d+)\.(.+)$""")
        private val FLUX2_SINGLE_PATTERN = Regex("""^single_blocks\.(\d+)\.(linear1|linear2)$""")
        private val FLUX2_QKV_PATTERN = Regex("""^double_blocks\.\d+\.(img_attn|txt_attn)\.qkv$""")
        private val FLUX2_LINEAR1_PATTERN = Regex("""^single_blocks\.\d+\.linear1$""")
        private val FLUX2_PROJ_PATTERN = Regex("""^double_blocks\.\d+\.(img_attn|txt_attn)\.proj$""")
        private val FLUX2_MLP_INPUT_PATTERN = Regex("""^double_blocks\.\d+\.(img_mlp|txt_mlp)\.0$""")
        private val FLUX2_MLP_OUTPUT_PATTERN = Regex("""^double_blocks\.\d+\.(img_mlp|txt_mlp)\.2$""")
        private val FLUX2_LINEAR2_PATTERN = Regex("""^single_blocks\.\d+\.linear2$""")
        private val FLUX2_KOHYA_DOUBLE_PATTERN = Regex("""^double_blocks_(\d+)_(.+)$""")
        private val FLUX2_KOHYA_SINGLE_PATTERN = Regex("""^single_blocks_(\d+)_(linear1|linear2)$""")
        private val QWEN_KOHYA_BLOCK_PATTERN = Regex("""^transformer_blocks_(\d+)_(.+)$""")

        private val sharedLibraryRevision = MutableStateFlow(0L)
        private const val CONFIG_FILE_NAME = "myai_lora_selection.json"
        private const val MANAGER_SETTINGS_KEY = "__manager"
        private const val ANATOMY_ACTIVATION_MIGRATION_KEY = "anatomy_activation_migration_v1"
        private const val MIN_FILE_BYTES = 256L
        private const val MAX_FILE_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_HEADER_BYTES = 16L * 1024L * 1024L
        private const val MAX_ACTIVE_LORAS = DitLoraIdentity.MAX_ACTIVE
        private val FLOAT_ADAPTER_DTYPES = setOf("F16", "BF16", "F32", "F64")
        private const val MIN_STRENGTH = 0.0f
        private const val MAX_STRENGTH = 2.0f
    }
}
