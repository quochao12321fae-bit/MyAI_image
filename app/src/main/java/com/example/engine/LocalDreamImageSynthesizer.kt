package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import com.example.datalocal.DitLoraRepository
import com.example.datalocal.DitLoraIdentity
import com.example.datalocal.ManagedDitLora
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.AbyssComponentRuntime
import com.example.modelcatalog.ComputeBackend
import com.example.modelcatalog.HardwareProfile
import com.example.modelcatalog.ModelTaskCapability
import com.example.modelcatalog.GenerationResolutionPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * Parses Local Dream's /tokenize response.
 * max_length=0 is the native API's sentinel for dynamically-sized MNN/DiT
 * context, not an invalid token limit. Missing max_length remains compatible
 * with older fixed-length backends (77 tokens).
 */
internal fun parsePromptTokenCountResponse(body: String): Pair<Int, Int?> {
    val data = JSONObject(body)
    val count = data.getInt("count")
    val reportedLimit = if (data.has("max_length") && !data.isNull("max_length")) {
        data.getInt("max_length")
    } else {
        77
    }
    if (count < 0 || reportedLimit < 0) {
        throw IllegalStateException("Local Dream trả token count không hợp lệ.")
    }
    return count to reportedLimit.takeIf { it > 0 }
}

/**
 * Select the native reference-conditioning contract by task, not just by model family.
 * Qwen/Klein MULTI_REFERENCE use clean reference conditioning. IMAGE_TO_IMAGE
 * for Krea/Z Image and Qwen/Klein uses the generic init-image + denoise_strength
 * payload below; it must not be confused with native multi-reference conditioning.
 */
internal fun shouldSendNativeReferenceImages(
    backendType: String,
    editMode: ModelTaskCapability
): Boolean = when (backendType) {
    "qwen21", "klein" -> editMode == ModelTaskCapability.MULTI_REFERENCE
    else -> false
}

data class DiagnosticLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val level: String, // INFO, WARN, ERROR
    val tag: String,
    val message: String,
    val sequence: Long = 0L
)

object EngineDiagnosticLogger {
    private val logs = CopyOnWriteArrayList<DiagnosticLogEntry>()

    // Keep LoRA evidence in its own bounded ring. General diagnostics are capped at
    // 150 entries, which is too small for a long denoising/VAE log stream.
    private val nativeLoraEvidence = CopyOnWriteArrayList<DiagnosticLogEntry>()
    private val nativeLoraEvidenceSequence = AtomicLong(0L)
    private const val MAX_NATIVE_LORA_EVIDENCE = 512

    fun info(tag: String, message: String) {
        append(DiagnosticLogEntry(level = "INFO", tag = tag, message = message))
        Log.i("MyAI-$tag", message.take(3000))
    }

    fun warn(tag: String, message: String) {
        append(DiagnosticLogEntry(level = "WARN", tag = tag, message = message))
        Log.w("MyAI-$tag", message.take(3000))
    }

    fun error(tag: String, message: String) {
        append(DiagnosticLogEntry(level = "ERROR", tag = tag, message = message))
        Log.e("MyAI-$tag", message.take(3000))
    }

    fun getRecentLogs(limit: Int = 60): List<DiagnosticLogEntry> = logs.take(limit)

    fun getNativeLoraEvidenceSince(timestampMs: Long): List<DiagnosticLogEntry> =
        nativeLoraEvidence.asSequence()
            .filter { it.timestampMs >= timestampMs }
            .toList()

    /** Cursor-based window avoids collisions when two generations start in the same millisecond. */
    fun getNativeLoraEvidenceCursor(): Long = nativeLoraEvidenceSequence.get()

    fun getNativeLoraEvidenceAfter(cursor: Long): List<DiagnosticLogEntry> =
        nativeLoraEvidence.asSequence()
            .filter { it.sequence > cursor }
            .toList()

    fun clear() {
        logs.clear()
        nativeLoraEvidence.clear()
    }

    private fun append(entry: DiagnosticLogEntry) {
        logs.add(0, entry)
        if (entry.tag == "sd_core" && isNativeLoraEvidence(entry.message)) {
            val evidenceEntry = entry.copy(sequence = nativeLoraEvidenceSequence.incrementAndGet())
            nativeLoraEvidence.add(0, evidenceEntry)
            while (nativeLoraEvidence.size > MAX_NATIVE_LORA_EVIDENCE) {
                nativeLoraEvidence.removeAt(nativeLoraEvidence.lastIndex)
            }
        }
        trim()
    }

    private fun isNativeLoraEvidence(message: String): Boolean =
        message.contains("LoRA tensors have been applied", ignoreCase = true) ||
            message.contains("incompatible LoRA tensors have been skipped", ignoreCase = true) ||
            message.contains("[MyAI-LoRA] unmatched tensor keys=", ignoreCase = true)

    private fun trim() {
        while (logs.size > 150) {
            logs.removeAt(logs.lastIndex)
        }
    }
}


/**
 * Per-file counters emitted by stable-diffusion.cpp's LoRA runtime.
 * They prove tensor attachment, not semantic correctness of the output image.
 */
internal data class NativeLoraTensorStats(
    val appliedTensorCount: Int,
    val compatibleTensorCount: Int,
    val skippedTensorCount: Int,
    val totalTensorCount: Int,
    val unmatchedTensorNames: List<String> = emptyList(),
    val unmatchedTensorKeyCount: Int = 0
) {
    // Prefer the native unmatched-key counter when present. The applied/compatible
    // counters alone can report a false full pass if source keys were not mapped.
    val unmatchedTensorCount: Int
        get() = maxOf(
            (compatibleTensorCount - appliedTensorCount).coerceAtLeast(0),
            unmatchedTensorKeyCount
        )
    val hasAnyAppliedTensor: Boolean
        get() = appliedTensorCount > 0
    val fullyApplied: Boolean
        get() = appliedTensorCount > 0 &&
            appliedTensorCount == compatibleTensorCount &&
            skippedTensorCount == 0 &&
            unmatchedTensorCount == 0 &&
            unmatchedTensorNames.isEmpty()
    val status: String
        get() = when {
            appliedTensorCount <= 0 -> "no_tensors_applied"
            fullyApplied -> "all_compatible_tensors_applied"
            else -> "partially_applied"
        }
}

/**
 * Parse upstream messages for a specific adapter:
 *   (x / y) LoRA tensors have been applied, lora_file_path = /.../adapter.safetensors
 *   (x / y) incompatible LoRA tensors have been skipped, lora_file_path = /.../adapter.safetensors
 *
 * No report means UNKNOWN; a successful file handoff is never promoted to
 * tensor-applied without native evidence.
 */
internal fun parseNativeLoraTensorStats(
    entries: List<DiagnosticLogEntry>,
    fileName: String
): NativeLoraTensorStats? {
    if (fileName.isBlank()) return null
    val appliedPattern = Regex(
        """(?:Only\s+)?\((\d+)\s*/\s*(\d+)\)\s+LoRA tensors have been applied,\s*lora_file_path\s*=\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )
    val skippedPattern = Regex(
        """\((\d+)\s*/\s*(\d+)\)\s+incompatible LoRA tensors have been skipped,\s*lora_file_path\s*=\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )

    val unmatchedNamesPattern = Regex(
        """\[MyAI-LoRA\] unmatched tensor keys=(\d+); samples=(.*); lora_file_path\s*=\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )

    fun matchingUnmatched(): Pair<Int, List<String>> =
        entries.asSequence()
            .filter { it.tag == "sd_core" }
            .mapNotNull { entry ->
                val match = unmatchedNamesPattern.find(entry.message) ?: return@mapNotNull null
                val path = match.groupValues[3].trim().trim('"')
                val leaf = path.substringAfterLast('/').substringAfterLast('\\')
                if (leaf != fileName) return@mapNotNull null
                val count = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val names = match.groupValues[2].split(" | ").map { it.trim() }.filter { it.isNotEmpty() }
                entry to (count to names)
            }
            .maxWithOrNull(
                compareBy<Pair<DiagnosticLogEntry, Pair<Int, List<String>>>> { it.first.timestampMs }
                    .thenBy { it.first.sequence }
            )
            ?.second
            ?: (0 to emptyList())

    fun matchingStats(pattern: Regex): Pair<Int, Int>? =
        entries.asSequence()
            .filter { it.tag == "sd_core" }
            .mapNotNull { entry ->
                val match = pattern.find(entry.message) ?: return@mapNotNull null
                val path = match.groupValues[3].trim().trim('"')
                val leaf = path.substringAfterLast('/').substringAfterLast('\\')
                if (leaf != fileName) return@mapNotNull null
                val count = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val denominator = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                if (count < 0 || denominator < 0 || count > denominator) return@mapNotNull null
                entry to (count to denominator)
            }
            .maxWithOrNull(
                compareBy<Pair<DiagnosticLogEntry, Pair<Int, Int>>> { it.first.timestampMs }
                    .thenBy { it.first.sequence }
            )
            ?.second

    val applied = matchingStats(appliedPattern) ?: return null
    val skipped = matchingStats(skippedPattern)
    val (unmatchedKeyCount, unmatchedNames) = matchingUnmatched()
    return NativeLoraTensorStats(
        appliedTensorCount = applied.first,
        compatibleTensorCount = applied.second,
        skippedTensorCount = skipped?.first ?: 0,
        totalTensorCount = skipped?.second ?: applied.second,
        unmatchedTensorNames = unmatchedNames,
        unmatchedTensorKeyCount = unmatchedKeyCount
    )
}

enum class LocalDreamConnectionMode(val label: String) {
    EMBEDDED_NATIVE_PROCESS("Option A: Embedded Native Process (libstable_diffusion_core.so)"),
    EXTERNAL_LOCAL_DREAM_HTTP("Option B: Local Dream Backend HTTP (127.0.0.1:8081)")
}

data class ActiveLocalDreamBackendSession(
    val modelId: String,
    val modelDir: File,
    val backendTypeFlag: String,
    val connectionMode: LocalDreamConnectionMode,
    val endpointPort: Int,
    val activeBackend: ComputeBackend,
    val baseModelDir: File = modelDir,
    val runtimeReplacements: Map<String, String> = emptyMap()
)

data class LocalDreamUpscaleResult(
    val imageFile: File,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val backendLabel: String
)

/**
 * Real Local Dream Backend Runner & HTTP SSE Client (`https://github.com/xororz/local-dream`).
 *
 * Supports two real execution modes (Zero simulated/fake fallbacks):
 * - **Option A (Embedded Native Process)**: Spawns `libstable_diffusion_core.so` from `nativeLibraryDir`
 *   with `--type <sd15cpu|sd15npu|sdxl|sdxlmnn|klein|zimage|qwen21|krea2turbo> --model_dir <dir> --lib_dir <runtime_libs> --port 8081`,
 *   matching `io.github.xororz.localdream.service.BackendService`.
 * - **Option B (Local Dream HTTP Backend on 127.0.0.1:8081)**: Connects to a running Local Dream
 *   backend server on `http://127.0.0.1:8081` (`POST /tokenize` readiness probe & `POST /generate` Server-Sent Events),
 *   matching `io.github.xororz.localdream.service.BackgroundGenerationService`.
 */
class LocalDreamImageSynthesizer(
    private val outputImagesDir: File,
    private val outputThumbsDir: File,
    private val nativeLibDirPath: String? = null,
    private val runtimeLibsDir: File? = null,
    private val appContext: Context? = null
) {
    @Volatile
    // Private port: never borrow the original Local Dream application's server on 8081.
    var backendPort: Int = 18082

    @Volatile
    var hasPassedGenerationSmokeTest: Boolean = false
        private set

    private var embeddedProcess: Process? = null
    private var activeBackendSession: ActiveLocalDreamBackendSession? = null

    // Used only when no generation backend is resident. It is stopped after each
    // upscale so it cannot compete with a later diffusion task for the NPU.
    private var dedicatedUpscalerProcess: Process? = null
    private val dedicatedUpscalerPort: Int = 18083

    init {
        if (!outputImagesDir.exists()) outputImagesDir.mkdirs()
        if (!outputThumbsDir.exists()) outputThumbsDir.mkdirs()
    }

    /**
     * A model ID match alone is insufficient after the Component Laboratory
     * changes the active overlay. Only reuse a live native session when its
     * exact runtime directory matches the profile currently selected in ABYSS.
     */
    fun isCurrentSessionUsingSelectedProfile(model: AiModelSpec, baseModelDir: File): Boolean {
        val current = activeBackendSession ?: return false
        val expected = runCatching {
            appContext?.let {
                AbyssComponentRuntime.expectedRuntimeDirectory(it, model, baseModelDir)
            } ?: baseModelDir
        }.getOrNull() ?: return false
        return current.modelId == model.id &&
            current.connectionMode == LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS &&
            runCatching { current.modelDir.canonicalPath == expected.canonicalPath }.getOrDefault(false) &&
            embeddedProcess?.isAlive == true &&
            pingHealthEndpoint(current.endpointPort)
    }

    suspend fun startOrVerifyBackendSession(
        model: AiModelSpec,
        localModelDir: File,
        selectedBackend: ComputeBackend,
        isEmulatorEnvironment: Boolean = false,
        isArm64Device: Boolean = true
    ): Result<ActiveLocalDreamBackendSession> = withContext(Dispatchers.IO) {
        val port = backendPort
        val overlayResult = appContext?.let {
            AbyssComponentRuntime.prepareRuntimeDirectory(it, model, localModelDir)
        } ?: Result.success(com.example.modelcatalog.AbyssRuntimeOverlay(localModelDir, emptyMap()))
        if (overlayResult.isFailure) {
            val detail = overlayResult.exceptionOrNull()?.message ?: "không xác định"
            appContext?.let { AbyssComponentRuntime.deactivateAll(it, model.id) }
            val baseRecovery = startOrVerifyBackendSession(
                model = model,
                localModelDir = localModelDir,
                selectedBackend = selectedBackend,
                isEmulatorEnvironment = isEmulatorEnvironment,
                isArm64Device = isArm64Device
            )
            val reason = buildString {
                append("ABYSS đã từ chối component thay thế cho ")
                append(model.displayName)
                append(". Nguyên nhân: ").append(detail)
                append(". Đã tắt override; model gốc không bị sửa.")
                if (baseRecovery.isSuccess) {
                    append(" Model gốc đã được nạp lại thành công.")
                } else {
                    append(" Không thể nạp lại model gốc: ")
                    append(baseRecovery.exceptionOrNull()?.message ?: "không rõ nguyên nhân")
                }
            }
            EngineDiagnosticLogger.error("AbyssComponent", reason)
            return@withContext Result.failure(IllegalStateException(reason, overlayResult.exceptionOrNull()))
        }
        val runtimeOverlay = overlayResult.getOrThrow()
        val runtimeModelDir = runtimeOverlay.directory
        val replacementSummary = runtimeOverlay.replacements.entries.joinToString { it.key + " <= " + it.value }
        if (runtimeOverlay.replacements.isNotEmpty()) {
            EngineDiagnosticLogger.info(
                "AbyssComponent",
                "Runtime overlay đang dùng các file thay thế: " + replacementSummary
            )
            runtimeOverlay.replacements.forEach { (target, sourcePath) ->
                val targetFile = File(runtimeModelDir, target)
                val resolved = runCatching { targetFile.canonicalFile }.getOrNull()
                val resolvedHash = resolved?.takeIf { it.isFile }?.let { file ->
                    runCatching {
                        val digest = MessageDigest.getInstance("SHA-256")
                        file.inputStream().buffered().use { input ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                            }
                        }
                        digest.digest().joinToString("") { "%02x".format(it) }
                    }.getOrNull()
                }
                EngineDiagnosticLogger.info(
                    "AbyssComponent",
                    "PROVENANCE target=" + target +
                        " source=" + sourcePath +
                        " resolved=" + (resolved?.absolutePath ?: "unresolved") +
                        " sha256=" + (resolvedHash ?: "unavailable")
                )
                require(resolved != null && resolved.absolutePath == File(sourcePath).canonicalPath) {
                    "Runtime provenance mismatch cho " + target +
                        ": overlay không trỏ đến đúng file đã chọn."
                }
            }
        }

        suspend fun rejectOverrideAndRestoreBase(
            detail: String,
            cause: Throwable? = null
        ): Result<ActiveLocalDreamBackendSession> {
            appContext?.let { AbyssComponentRuntime.deactivateAll(it, model.id) }
            val stopResult = stopEmbeddedProcess()
            val restored = if (stopResult.isSuccess) {
                startOrVerifyBackendSession(
                    model = model,
                    localModelDir = localModelDir,
                    selectedBackend = selectedBackend,
                    isEmulatorEnvironment = isEmulatorEnvironment,
                    isArm64Device = isArm64Device
                )
            } else {
                Result.failure(stopResult.exceptionOrNull() ?: IllegalStateException("Không dừng được phiên thử component."))
            }
            val message = buildString {
                append("ABYSS từ chối component thay thế: ")
                append(replacementSummary)
                append(". Nguyên nhân: ")
                append(detail)
                if (restored.isSuccess) {
                    append(". Đã tự khôi phục và nạp lại model gốc thành công; hãy nạp lại model trong giao diện để tiếp tục.")
                } else {
                    append(". Đã tắt toàn bộ override; file gốc không bị sửa. Model gốc chưa nạp lại được: ")
                    append(restored.exceptionOrNull()?.message ?: "không rõ nguyên nhân")
                }
            }
            EngineDiagnosticLogger.error("AbyssComponent", message)
            return Result.failure(IllegalStateException(message, cause))
        }

        val current = activeBackendSession
        if (current != null &&
            current.modelId == model.id &&
            current.modelDir.canonicalPath == runtimeModelDir.canonicalPath &&
            current.endpointPort == port &&
            current.connectionMode == LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS &&
            embeddedProcess?.isAlive == true &&
            pingHealthEndpoint(port)
        ) {
            return@withContext Result.success(current)
        }

        // 1. Check if Option A (`libstable_diffusion_core.so`) is bundled in nativeLibraryDir
        // Guard: Do NOT auto-spawn native ARM64 QNN/MNN process inside an emulator or incompatible ABI.
        val nativeExec = nativeLibDirPath?.let { File(it, "libstable_diffusion_core.so") }
        if (nativeExec != null && nativeExec.exists() && nativeExec.canExecute()) {
            if (isEmulatorEnvironment || !isArm64Device) {
                val guardMsg = "Đã chặn tự động khởi chạy tiến trình native 'libstable_diffusion_core.so' trên máy ảo hoặc thiết bị khác ABI arm64-v8a."
                EngineDiagnosticLogger.warn("LocalDreamBackend", guardMsg)
                return@withContext Result.failure(IllegalStateException(guardMsg))
            }
            val stopResult = stopEmbeddedProcess()
            if (stopResult.isFailure) return@withContext Result.failure(
                stopResult.exceptionOrNull() ?: IllegalStateException("Không dừng được backend cũ."))
            // The /tokenize endpoint does not report model identity or process ownership.
            // Reject a pre-existing server instead of silently accepting somebody else's model.
            if (isPortListening(port)) {
                return@withContext Result.failure(IllegalStateException(
                    "Cổng $port vẫn đang được sử dụng. My AI sẽ không dừng tiến trình không thuộc ứng dụng. " +
                        "Hãy kiểm tra tiến trình đang sử dụng cổng trước khi thử lại."
                ))
            }
            val requiresDit = model.localDreamBackendType in setOf("zimage", "klein", "qwen21", "krea2turbo")
            val requiresQnn = selectedBackend == ComputeBackend.QNN_HTP_NPU || requiresDit
            val libDir = if (appContext != null) {
                try {
                    LocalDreamRuntimeInstaller.prepare(appContext, requiresQnn, requiresDit)
                } catch (e: Exception) {
                    val msg = "Không chuẩn bị được QNN/DiT runtime: ${e.message}"
                    EngineDiagnosticLogger.error("LocalDreamBackend", msg)
                    return@withContext Result.failure(IllegalStateException(msg, e))
                }
            } else runtimeLibsDir ?: File(nativeLibDirPath)
            // Select the transformer variant declared by this model's resolved SoC package.
            // Never infer the variant from mere file presence: an old alternate file can remain
            // after an import or chipset change and silently override the intended checkpoint.
            val ditTransformerSpec = if (requiresDit) {
                model.requiredWeightFiles.singleOrNull {
                    it.fileName in setOf("dit.safetensors", "dit-convrot.safetensors", "dit.gguf")
                }
            } else null
            if (requiresDit && ditTransformerSpec == null) {
                val reason = "Catalog không khai báo duy nhất transformer DiT cho ${model.displayName}."
                EngineDiagnosticLogger.error("LocalDreamBackend", reason)
                return@withContext Result.failure(IllegalStateException(reason))
            }
            if (ditTransformerSpec != null && !File(runtimeModelDir, ditTransformerSpec.fileName).isFile) {
                val reason = "Thiếu transformer đã chọn cho ${model.displayName}: ${ditTransformerSpec.fileName}."
                EngineDiagnosticLogger.error("LocalDreamBackend", reason)
                return@withContext Result.failure(IllegalStateException(reason))
            }

            val cmd = mutableListOf(
                nativeExec.absolutePath,
                "--type", model.localDreamBackendType,
                "--model_dir", runtimeModelDir.absolutePath,
                "--port", port.toString()
            )
            // Match upstream BackendService's separate DiT and QNN search paths.
            if (requiresDit) {
                cmd += listOf("--lib_dir", nativeLibDirPath, "--qnn_lib_dir", libDir.absolutePath)
            } else if (model.localDreamBackendType !in setOf("sd15cpu", "sdxlmnn")) {
                cmd += listOf("--lib_dir", libDir.absolutePath)
            }
            if (File(runtimeModelDir, "V_PRED").isFile) cmd += "--use_v_pred"
            if (ditTransformerSpec?.fileName == "dit-convrot.safetensors") {
                cmd += "--dit_convrot"
            } else if (requiresDit && File(runtimeModelDir, "dit-convrot.safetensors").exists()) {
                EngineDiagnosticLogger.warn(
                    "LocalDreamBackend",
                    "Bỏ qua dit-convrot.safetensors cũ cho ${model.displayName}; catalog đang chọn ${ditTransformerSpec?.fileName}."
                )
            }
            if (model.localDreamBackendType in setOf("sdxl", "sdxlmnn")) cmd += "--lowram"
            try {
                EngineDiagnosticLogger.info(
                    "LocalDreamBackend",
                    "Khởi chạy Option A (Native Process): ${cmd.joinToString(" ")}"
                )
                val pb = ProcessBuilder(cmd)
                // Match upstream BackendService: execute from the installed native library directory.
                // The --model_dir flag already locates weights, so cwd should not be the model dir.
                pb.directory(nativeExec.parentFile)
                pb.redirectErrorStream(true)
                val env = pb.environment()
                // Mirror upstream Local Dream's system/vendor lookup order and EGL search path.
                val ldPaths = listOfNotNull(
                    libDir.absolutePath,
                    nativeLibDirPath,
                    "/system/lib64",
                    "/vendor/lib64",
                    "/vendor/lib64/egl"
                ).distinct().joinToString(":")
                env["LD_LIBRARY_PATH"] = ldPaths
                val dspPaths = listOf(
                    libDir.absolutePath,
                    "/vendor/lib/rfsa/adsp",
                    "/vendor/dsp/cdsp",
                    "/dsp"
                ).joinToString(";")
                env["ADSP_LIBRARY_PATH"] = dspPaths
                env["DSP_LIBRARY_PATH"] = dspPaths

                val proc = appContext?.let { LocalDreamBackendService.launch(it, pb, model.displayName) } ?: pb.start()
                embeddedProcess = proc

                // Keep native stdout/stderr in Logcat AND retain a bounded tail for crash diagnostics.
                // An exit before port 8081 opens is only a symptom; the last native lines
                // (QNN init / tokenizer / missing weight) are needed to identify its cause.
                val nativeTail = java.util.Collections.synchronizedList(mutableListOf<String>())
                val readerThread = Thread {
                    runCatching {
                        BufferedReader(InputStreamReader(proc.inputStream)).useLines { lines ->
                            lines.forEach { line ->
                                if (line.isNotBlank()) {
                                    synchronized(nativeTail) {
                                        nativeTail.add(line.take(400))
                                        if (nativeTail.size > 35) nativeTail.removeAt(0)
                                    }
                                    EngineDiagnosticLogger.info("sd_core", line.take(400))
                                }
                            }
                        }
                    }.onFailure { error ->
                        EngineDiagnosticLogger.warn("sd_core", "Không đọc được native stdout: ${error.message}")
                    }
                }.apply { isDaemon = true }
                readerThread.start()

                // Poll POST /tokenize while native weights load (large models may need minutes)
                var healthy = false
                for (attempt in 1..240) {
                    if (!proc.isAlive) break
                    if (pingHealthEndpoint(port)) {
                        healthy = true
                        break
                    }
                    delay(500)
                }

                if (healthy) {
                    val session = ActiveLocalDreamBackendSession(
                        modelId = model.id,
                        modelDir = runtimeModelDir,
                        baseModelDir = localModelDir,
                        backendTypeFlag = model.localDreamBackendType,
                        connectionMode = LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS,
                        endpointPort = port,
                        activeBackend = selectedBackend,
                        runtimeReplacements = runtimeOverlay.replacements
                    )
                    activeBackendSession = session
                    EngineDiagnosticLogger.info(
                        "LocalDreamBackend",
                        "Native process libstable_diffusion_core.so đã sẵn sàng tại 127.0.0.1:$port (${model.localDreamBackendType})."
                    )
                    return@withContext Result.success(session)
                } else {
                    // Drain stdout before teardown: do not replace the actual native cause
                    // with the generic "port 8081 not open" message.
                    val exited = !proc.isAlive
                    val code = if (exited) runCatching { proc.exitValue() }.getOrNull() else null
                    if (exited) readerThread.join(750)
                    val tail = synchronized(nativeTail) { nativeTail.takeLast(8).joinToString(" | ") }
                    val reason = buildString {
                        append("Local Dream --type ${model.localDreamBackendType}: ")
                        if (exited) append("native exited with code ${code ?: "unknown"}")
                        else append("startup timed out on 127.0.0.1:$port")
                        if (tail.isNotBlank()) append("; native output: ${tail.take(1200)}")
                    }
                    EngineDiagnosticLogger.error("LocalDreamBackend", reason)
                    stopEmbeddedProcess()
                    if (runtimeOverlay.replacements.isNotEmpty()) {
                        return@withContext rejectOverrideAndRestoreBase(reason)
                    }
                    return@withContext Result.failure(IllegalStateException(reason))
                }
            } catch (e: Exception) {
                stopEmbeddedProcess()
                EngineDiagnosticLogger.error("LocalDreamBackend", "Lỗi khởi chạy libstable_diffusion_core.so: " + e.message)
                if (runtimeOverlay.replacements.isNotEmpty()) {
                    return@withContext rejectOverrideAndRestoreBase(
                        e.message ?: e.javaClass.simpleName,
                        e
                    )
                }
                return@withContext Result.failure(e)
            }
        }

        // Fail closed: the external HTTP endpoint cannot prove its model ID.
        // /tokenize only proves the presence of a tokenizer, not that the right model is loaded.
        val reason = "Không có backend native do ABYSS sở hữu cho '" + model.displayName +
            "'. Đã tắt tự kết nối Local Dream ngoài để tránh tạo ảnh bằng model sai."
        if (runtimeOverlay.replacements.isNotEmpty()) {
            appContext?.let { AbyssComponentRuntime.deactivateAll(it, model.id) }
            val componentFailure = "Không thể kiểm tra runtime cho component thay thế: " +
                replacementSummary + ". Đã tắt thay thế vì không có backend native để xác minh."
            EngineDiagnosticLogger.error("AbyssComponent", componentFailure)
            return@withContext Result.failure(IllegalStateException(componentFailure))
        }
        EngineDiagnosticLogger.error("LocalDreamBackend", reason)
        Result.failure(IllegalStateException(reason))
    }

    /**
     * Runs the real Local Dream /upscale endpoint. The native pipeline always
     * registers this endpoint; when a generation backend is already owned by
     * this app we reuse it. Otherwise we launch the same native executable in
     * --upscaler_mode on a private port. The model itself is never faked.
     */
    suspend fun upscaleImage(
        sourceFile: File,
        modelFile: File,
        maxInputDimension: Int = 1024,
        outputScale: Int = 4
    ): LocalDreamUpscaleResult = withContext(Dispatchers.IO) {
        require(outputScale in setOf(2, 4, 8)) { "Mức upscale chỉ hỗ trợ 2×, 4× hoặc 8×." }
        require(sourceFile.isFile) { "Không tìm thấy ảnh cần upscale." }
        require(modelFile.isFile && modelFile.length() > 1024L) { "Model upscale chưa được cài đặt hợp lệ." }
        require(modelFile.extension.equals("bin", ignoreCase = true) ||
            modelFile.extension.equals("mnn", ignoreCase = true)) {
            "Model upscale phải là tệp QNN .bin hoặc MNN .mnn đã biên dịch."
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Không đọc được ảnh đầu vào." }

        // Keep the native float accumulation buffer within a mobile-friendly budget.
        // Large camera photos are proportionally downsampled before inference.
        val originalWidth = bounds.outWidth
        val originalHeight = bounds.outHeight
        val maxPixels = if (outputScale == 8) 256L * 1024L else 512L * 1024L
        val dimensionScale = min(1.0, maxInputDimension.toDouble() / maxOf(originalWidth, originalHeight))
        val areaScale = min(1.0, sqrt(maxPixels.toDouble() / (originalWidth.toLong() * originalHeight.toLong())))
        val scale = min(dimensionScale, areaScale)
        val targetWidth = maxOf(1, (originalWidth * scale).roundToInt())
        val targetHeight = maxOf(1, (originalHeight * scale).roundToInt())

        var sampleSize = 1
        while (originalWidth / (sampleSize * 2) >= targetWidth &&
            originalHeight / (sampleSize * 2) >= targetHeight) {
            sampleSize *= 2
        }
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decodedBitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOptions)
            ?: throw IllegalArgumentException("Không đọc được ảnh đầu vào.")
        val bitmap = if (decodedBitmap.width != targetWidth || decodedBitmap.height != targetHeight) {
            Bitmap.createScaledBitmap(decodedBitmap, targetWidth, targetHeight, true).also {
                if (it !== decodedBitmap) decodedBitmap.recycle()
            }
        } else decodedBitmap

        try {
            val width = bitmap.width
            val height = bitmap.height
            require(width.toLong() * height.toLong() <= maxPixels) {
                "Ảnh đầu vào vượt ngân sách bộ nhớ cho upscale 4× trên thiết bị di động."
            }

            val argb = IntArray(width * height)
            bitmap.getPixels(argb, 0, width, 0, 0, width, height)
            val rgb = ByteArray(width * height * 3)
            var out = 0
            for (pixel in argb) {
                rgb[out++] = ((pixel shr 16) and 0xff).toByte()
                rgb[out++] = ((pixel shr 8) and 0xff).toByte()
                rgb[out++] = (pixel and 0xff).toByte()
            }

            // Only a QNN generation session has initialized the QNN runtime used by
            // the .bin upscaler. MNN/DiT sessions must be released by the ViewModel
            // before a dedicated QNN-only process is started.
            val useOwnedGenerationBackend = activeBackendSession?.activeBackend == ComputeBackend.QNN_HTP_NPU &&
                embeddedProcess?.isAlive == true && isPortListening(backendPort)
            val port = if (useOwnedGenerationBackend) backendPort else startDedicatedUpscalerBackend(modelFile)
            val startTime = SystemClock.elapsedRealtime()
            val outputFile = File(outputImagesDir, "upscaled_${System.currentTimeMillis()}_${System.nanoTime()}.jpg")
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("http://127.0.0.1:$port/upscale").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 20_000
                    readTimeout = 6 * 60_000
                    setRequestProperty("Content-Type", "application/octet-stream")
                    setRequestProperty("X-Image-Width", width.toString())
                    setRequestProperty("X-Image-Height", height.toString())
                    setRequestProperty("X-Upscaler-Path", modelFile.absolutePath)
                    setRequestProperty("X-Use-OpenCL", "false")
                    setFixedLengthStreamingMode(rgb.size)
                }
                conn.outputStream.use { output ->
                    output.write(rgb)
                    output.flush()
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val details = runCatching {
                        (conn.errorStream ?: conn.inputStream).bufferedReader().use { it.readText() }
                    }.getOrDefault("Không có chi tiết lỗi.")
                    throw IllegalStateException("Native Upscaler trả HTTP $code: ${details.take(500)}")
                }

                val expectedWidth = conn.getHeaderField("X-Output-Width")?.toIntOrNull() ?: width * 4
                val expectedHeight = conn.getHeaderField("X-Output-Height")?.toIntOrNull() ?: height * 4
                require(expectedWidth == width * 4 && expectedHeight == height * 4) {
                    "Kích thước trả về không hợp lệ: ${expectedWidth}×${expectedHeight}; mong đợi ${width * 4}×${height * 4}."
                }
                conn.inputStream.use { input ->
                    outputFile.outputStream().buffered().use { output -> input.copyTo(output) }
                }
                require(outputFile.isFile && outputFile.length() > 1024L) {
                    "Upscaler không tạo được ảnh kết quả hợp lệ."
                }
                val nativeElapsed = conn.getHeaderField("X-Duration-Ms")?.toLongOrNull()
                    ?: (SystemClock.elapsedRealtime() - startTime)
                val finalWidth = width * outputScale
                val finalHeight = height * outputScale
                val finalFile = if (outputScale == 4) outputFile else {
                    val nativeBitmap = BitmapFactory.decodeFile(outputFile.absolutePath)
                        ?: throw IllegalStateException("Không đọc được ảnh AI 4× để chuyển sang mức ${outputScale}×.")
                    try {
                        val resized = Bitmap.createScaledBitmap(nativeBitmap, finalWidth, finalHeight, true)
                        try {
                            val scaledFile = File(outputImagesDir, "upscaled_${outputScale}x_${System.currentTimeMillis()}_${System.nanoTime()}.jpg")
                            scaledFile.outputStream().buffered().use { output ->
                                if (!resized.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                                    throw IllegalStateException("Không lưu được ảnh ở mức ${outputScale}×.")
                                }
                            }
                            scaledFile
                        } finally {
                            if (resized !== nativeBitmap) resized.recycle()
                        }
                    } finally {
                        nativeBitmap.recycle()
                        outputFile.delete()
                    }
                }
                require(finalFile.isFile && finalFile.length() > 1024L) { "Ảnh upscale ${outputScale}× không hợp lệ." }
                val elapsed = SystemClock.elapsedRealtime() - startTime
                EngineDiagnosticLogger.info(
                    "LocalDreamUpscaler",
                    "${outputScale}x output from native 4x AI: ${width}x${height} -> ${finalWidth}x${finalHeight}; native=${nativeElapsed}ms total=${elapsed}ms."
                )
                LocalDreamUpscaleResult(
                    imageFile = finalFile,
                    width = finalWidth,
                    height = finalHeight,
                    durationMs = elapsed,
                    backendLabel = (if (modelFile.extension.equals("mnn", true)) "Local Dream MNN" else "Local Dream QNN / Hexagon NPU") +
                        if (outputScale == 4) " · native AI 4×" else " · AI 4× + resize ${outputScale}×"
                )
            } catch (error: Exception) {
                outputFile.delete()
                throw error
            } finally {
                conn?.disconnect()
                if (!useOwnedGenerationBackend) stopDedicatedUpscalerBackend()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun startDedicatedUpscalerBackend(modelFile: File): Int {
        val existing = dedicatedUpscalerProcess
        if (existing?.isAlive == true && pingBasicHealthEndpoint(dedicatedUpscalerPort)) {
            return dedicatedUpscalerPort
        }
        stopDedicatedUpscalerBackend()

        if (isPortListening(dedicatedUpscalerPort)) {
            throw IllegalStateException(
                "Cổng upscale $dedicatedUpscalerPort đang được tiến trình khác sử dụng. My AI không kết nối tiến trình không thuộc ứng dụng."
            )
        }
        val nativeDir = nativeLibDirPath?.let(::File)
            ?: throw IllegalStateException("Thiếu đường dẫn thư viện native của My AI.")
        val nativeExec = File(nativeDir, "libstable_diffusion_core.so")
        if (!nativeExec.isFile || !nativeExec.canExecute()) {
            throw IllegalStateException("Thiếu native core có quyền thực thi: ${nativeExec.absolutePath}. Cần build APK có libstable_diffusion_core.so.")
        }

        val isMnnModel = modelFile.extension.equals("mnn", ignoreCase = true)
        val libDir = if (isMnnModel) {
            runtimeLibsDir ?: nativeDir
        } else {
            val app = appContext ?: throw IllegalStateException("Không có Android context để cài QNN runtime.")
            LocalDreamRuntimeInstaller.prepare(app, requiresQnn = true, requiresDit = false)
        }
        val command = mutableListOf(
            nativeExec.absolutePath,
            "--upscaler_mode",
            "--port", dedicatedUpscalerPort.toString()
        )
        if (!isMnnModel) command += listOf("--lib_dir", libDir.absolutePath)

        val processBuilder = ProcessBuilder(command)
            .directory(nativeExec.parentFile)
            .redirectErrorStream(true)
        val environment = processBuilder.environment()
        val ldPaths = listOfNotNull(
            libDir.absolutePath,
            nativeDir.absolutePath,
            "/system/lib64",
            "/vendor/lib64",
            "/vendor/lib64/egl"
        ).distinct().joinToString(":")
        environment["LD_LIBRARY_PATH"] = ldPaths
        val dspPaths = listOf(libDir.absolutePath, "/vendor/lib/rfsa/adsp", "/vendor/dsp/cdsp", "/dsp").joinToString(";")
        environment["ADSP_LIBRARY_PATH"] = dspPaths
        environment["DSP_LIBRARY_PATH"] = dspPaths

        EngineDiagnosticLogger.info("LocalDreamUpscaler", "Starting private native upscaler server on 127.0.0.1:$dedicatedUpscalerPort")
        val process = processBuilder.start()
        dedicatedUpscalerProcess = process
        Thread {
            runCatching {
                BufferedReader(InputStreamReader(process.inputStream)).useLines { lines ->
                    lines.forEach { line ->
                        if (line.isNotBlank()) EngineDiagnosticLogger.info("sd_upscaler", line.take(400))
                    }
                }
            }
        }.apply { isDaemon = true; name = "MyAI-Upscaler-Log"; start() }

        var healthy = false
        for (attempt in 0 until 60) {
            if (!process.isAlive) break
            if (pingBasicHealthEndpoint(dedicatedUpscalerPort)) {
                healthy = true
                break
            }
            delay(250)
        }
        if (!healthy) {
            val exitCode = if (!process.isAlive) runCatching { process.exitValue() }.getOrNull() else null
            stopDedicatedUpscalerBackend()
            throw IllegalStateException(
                "Native Upscaler không sẵn sàng trên cổng $dedicatedUpscalerPort${exitCode?.let { " (exit $it)" } ?: ""}. Kiểm tra QNN runtime và log native."
            )
        }
        return dedicatedUpscalerPort
    }

    private fun pingBasicHealthEndpoint(port: Int): Boolean {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 700
                readTimeout = 1000
            }
            connection.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    private fun stopDedicatedUpscalerBackend() {
        val process = dedicatedUpscalerProcess
        if (process != null) {
            runCatching {
                if (process.isAlive) {
                    process.destroy()
                    if (!process.waitFor(1200, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        process.destroyForcibly()
                        process.waitFor(1800, java.util.concurrent.TimeUnit.MILLISECONDS)
                    }
                }
            }
            dedicatedUpscalerProcess = null
            for (attempt in 0 until 8) {
                if (!isPortListening(dedicatedUpscalerPort)) break
                Thread.sleep(120)
            }
        }
    }

    fun ownsRunningModel(modelId: String): Boolean =
        activeBackendSession?.modelId == modelId && embeddedProcess?.isAlive == true

    /** True only while the native process owned by this synthesizer is still alive. */
    fun isEmbeddedProcessAlive(): Boolean = embeddedProcess?.isAlive == true

    /** Exit code is available only after the owned process has terminated. */
    fun embeddedProcessExitCode(): Int? {
        val process = embeddedProcess ?: return null
        return if (process.isAlive) null else runCatching { process.exitValue() }.getOrNull()
    }

    /** Stops only the native process started by this application. Never kills an unknown PID. */
    fun stopEmbeddedProcess(): Result<Unit> {
        val ownedProcess = embeddedProcess
        if (ownedProcess != null) {
            try {
                if (ownedProcess.isAlive) {
                    ownedProcess.destroy()
                    if (!ownedProcess.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        ownedProcess.destroyForcibly()
                        ownedProcess.waitFor(2500, java.util.concurrent.TimeUnit.MILLISECONDS)
                    }
                }
                if (ownedProcess.isAlive) {
                    return Result.failure(IllegalStateException(
                        "Backend cũ chưa dừng; không thể nạp model mới an toàn."))
                }
                // A native process may exit before its listener releases the bound port.
                repeat(12) {
                    if (!isPortListening(backendPort)) {
                        embeddedProcess = null
                        activeBackendSession = null
                        appContext?.let { LocalDreamBackendService.requestStop(it) }
                        return Result.success(Unit)
                    }
                    Thread.sleep(150)
                }
                return Result.failure(IllegalStateException(
                    "Tiến trình cũ đã kết thúc nhưng cổng $backendPort vẫn bận; dừng chuyển model."))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return Result.failure(e)
            } catch (e: Exception) {
                return Result.failure(IllegalStateException("Lỗi dừng backend cũ: ${e.message}", e))
            }
        }
        activeBackendSession = null
        appContext?.let { LocalDreamBackendService.requestStop(it) }
        return Result.success(Unit)
    }

    private fun isPortListening(port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 300)
            true
        }
    } catch (_: java.io.IOException) {
        false
    }

    /**
     * Uses the documented POST /tokenize endpoint. Local Dream's public HTTP API does not
     * document GET /health, so a 404 there is NOT an indication that the backend is down.
     * A successful response confirms an active model, not which model is loaded.
     */
    fun pingHealthEndpoint(port: Int = backendPort): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http://127.0.0.1:$port/tokenize")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1000
                readTimeout = 1500
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write("{\"prompt\":\"test\"}".toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            code in 200..299 && runCatching {
                JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).has("count")
            }.getOrDefault(false)
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    /** Request real token counts from the active Local Dream model before diffusion. */
    private fun verifyClipPromptTokenCount(port: Int, prompt: String): Pair<Int, Int?> {
        val conn = URL("http://127.0.0.1:$port/tokenize").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { stream ->
                stream.write(JSONObject().put("prompt", prompt).toString().toByteArray(Charsets.UTF_8))
            }
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Không xác minh được token của prompt (HTTP ${conn.responseCode}).")
            }
            val data = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            return parsePromptTokenCountResponse(data.toString())
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Executes real inference via Local Dream's `POST http://127.0.0.1:<port>/generate` SSE stream
     * (`BackgroundGenerationService.kt` protocol from `xororz/local-dream`).
     */
    suspend fun executeLocalDreamInference(
        session: ActiveLocalDreamBackendSession,
        request: GenerationRequest,
        editRequest: ImageEditRequest?,
        cancelFlag: AtomicBoolean,
        onProgress: (GenerationProgress) -> Unit
    ): GenerationOutput = withContext(Dispatchers.IO) {
        val startWallClockMs = SystemClock.elapsedRealtime()
        val diagnosticEvidenceCursor = EngineDiagnosticLogger.getNativeLoraEvidenceCursor()
        val isDit = request.model.localDreamBackendType in setOf("zimage", "klein", "qwen21", "krea2turbo")
        val resolutionError = GenerationResolutionPolicy.validate(request.model, request.width, request.height)
        if (resolutionError != null) throw IllegalArgumentException(resolutionError)
        val width = request.width
        val height = request.height
        val ditLoraRepository = if (isDit) DitLoraRepository(
            modelDir = session.modelDir,
            sharedLoraDir = File(session.modelDir.parentFile, "shared_dit_loras/adapters")
        ) else null
        // Snapshot the exact enabled adapters before choosing a sampling recipe.
        // This makes the UI selection, JSON payload, metadata and native steps agree.
        val activeDitLoras = ditLoraRepository?.loadActive().orEmpty()
        // Recipe selection uses stable curated identities, not the storage filename.
        // Duplicate imports may carry a numeric suffix while the native file path must
        // still point at the exact physical file on disk.
        val activeDitLoraNames = activeDitLoras
            .map { com.example.datalocal.DitLoraIdentity.canonicalFileName(it.fileName) }
            .toSet()
        val hasF23gLora = activeDitLoras.any { DitLoraIdentity.isF23g(it.fileName) }
        val isNewQwenUncensoredModel = request.model.id in setOf(
            "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"
        )
        val supportsChatRLabsOmniTurbo = request.model.id in setOf(
            "qwen_image_2_1", "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"
        )
        val hasOmniTurbo8 = supportsChatRLabsOmniTurbo &&
            "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors" in activeDitLoraNames
        val hasOmniTurbo4 = supportsChatRLabsOmniTurbo &&
            "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors" in activeDitLoraNames
        val hasOmniBaseLora = request.model.id in setOf(
            "qwen_image_2_1", "qwen_image_2_1_uncensored_gguf"
        ) && "chatrlabs-omni-lora-v0.2-bf16.safetensors" in activeDitLoraNames
        val recipe = resolveDitSamplingRecipe(
            modelId = request.model.id,
            requestedSteps = request.steps,
            requestedCfg = request.guidanceScale,
            requestedSampler = request.sampler,
            hasOmniTurbo8 = hasOmniTurbo8,
            hasOmniTurbo4 = hasOmniTurbo4,
            hasOmniBaseLora = hasOmniBaseLora,
            hasF23gLora = hasF23gLora,
            hasPornMasterZImageTransformer = session.runtimeReplacements["dit.safetensors"]
                ?.contains("pornmaster", ignoreCase = true) == true
        )
        val totalSteps = recipe.steps
        val cfgScale = recipe.cfg
        val sampleMethod = recipe.sampler
        val noiseScheduler = recipe.noiseScheduler
        // Preserve the selected MNN backend hint for non-DiT pipelines.
        val useOpenCl = session.activeBackend == ComputeBackend.MNN_OPENCL_GPU
        EngineDiagnosticLogger.info(
            "DitRecipe",
            "model=${request.model.id}; steps=$totalSteps; cfg=$cfgScale; " +
                "sampler=$sampleMethod; noise_scheduler=${noiseScheduler ?: "default"}; " +
                "omni_base=$hasOmniBaseLora; turbo8=$hasOmniTurbo8; turbo4=$hasOmniTurbo4; f23g=$hasF23gLora"
        )
        val effectiveNegativePrompt = when {
            (isNewQwenUncensoredModel || hasOmniBaseLora) &&
                cfgScale > 1.0f && request.negativePrompt.isBlank() -> " "
            else -> request.negativePrompt
        }

        // Evidence gate: token count for the EXACT approved prompt, not a UI estimate.
        // SDXL/SD1.5 CLIP encoders have a documented 77-token limit.
        val clipTypes = setOf("sd15cpu", "sd15npu", "sdxl", "sdxlmnn")
        if (request.model.localDreamBackendType in clipTypes) {
            val (tokens, maximum) = verifyClipPromptTokenCount(session.endpointPort, request.prompt)
            val maximumLabel = maximum?.toString() ?: "động"
            EngineDiagnosticLogger.info("PromptPreflight", "Native tokenizer: $tokens / $maximumLabel for model=${request.model.id}")
            if (maximum != null && tokens > maximum) {
                throw IllegalArgumentException(
                    "Prompt có $tokens token, vượt giới hạn $maximum của CLIP; hãy rút gọn trước khi tạo ảnh."
                )
            }
        }

        if (editRequest?.editMode == com.example.modelcatalog.ModelTaskCapability.INPAINT_MASK) {
            if (editRequest.referenceImagePaths.size != 1) {
                throw IllegalArgumentException("Inpaint cần đúng một ảnh gốc.")
            }
            if (editRequest.inpaintMaskNormalizedRect == null) {
                throw IllegalArgumentException("Inpaint cần một vùng mask hợp lệ.")
            }
        }

        // Immutable per-generation LoRA snapshot; never reconstruct history from current settings.
        var loraSnapshot = emptyList<ManagedDitLora>()
        var loraMasterEnabled = false

        val payload = JSONObject().apply {
            put("prompt", request.prompt)
            put("negative_prompt", effectiveNegativePrompt)
            put("steps", totalSteps)
            put("cfg", cfgScale.toDouble())
            put("width", width)
            put("height", height)
            // SDXL's NPU graph is 1024x1024 internally; its output ratio comes from
            // aspect_ratio rather than width/height (per official Local Dream API).
            if (request.model.localDreamBackendType == "sdxl") {
                put("aspect_ratio", GenerationResolutionPolicy.normalizedAspectRatio(width, height))
            }
            put("seed", request.seed)
            put("scheduler", sampleMethod)
            noiseScheduler?.let { put("noise_scheduler", it) }
            put("use_opencl", useOpenCl)
            put("show_diffusion_process", false)
            put("show_diffusion_stride", 1)
            put("preview_format", "jpeg")

            if (isDit) {
                val loraRepository = ditLoraRepository
                    ?: throw IllegalStateException("Thiếu kho LoRA DiT cho model ${request.model.id}.")
                val masterEnabled = loraRepository.isUseLoraEnabled()
                val activeLoras = activeDitLoras
                loraMasterEnabled = masterEnabled
                loraSnapshot = activeLoras.toList()
                EngineDiagnosticLogger.info(
                    "DitLoRA",
                    "model=${request.model.id}; master=${if (masterEnabled) "ON" else "OFF"}; " +
                        "active=${activeLoras.size}; " +
                        activeLoras.joinToString { "${it.fileName}@${"%.2f".format(java.util.Locale.ROOT, it.strength)}" }
                )
                if (activeLoras.isNotEmpty()) {
                    put("loras", org.json.JSONArray().apply {
                        activeLoras.forEach { lora ->
                            put(JSONObject().put("file", lora.fileName).put("weight", lora.strength.toDouble()))
                        }
                    })
                }
            }

            if (editRequest != null && editRequest.referenceImagePaths.isNotEmpty()) {
                val refs = editRequest.referenceImagePaths
                val maskRect = editRequest.inpaintMaskNormalizedRect
                val nativeDitReferenceModel =
                    isDit && request.model.localDreamBackendType in setOf("klein", "qwen21")
                val nativeDitMaskModel =
                    isDit && request.model.localDreamBackendType in setOf("klein", "qwen21")
                if (maskRect != null && isDit && !nativeDitMaskModel) {
                    throw IllegalArgumentException(
                        "Mask Inpaint chưa được xác nhận cho DiT model ${request.model.displayName}; không gửi yêu cầu chỉnh sửa thiếu mask."
                    )
                }
                if (nativeDitReferenceModel && maskRect == null &&
                    shouldSendNativeReferenceImages(request.model.localDreamBackendType, editRequest.editMode)
                ) {
                    // Upstream RequestParser.hpp accepts an array of Base64-encoded reference images.
                    // Keep original aspect ratios; each image is an independent clean reference latent.
                    val encodedRefs = org.json.JSONArray()
                    refs.forEach { path ->
                        val bmp = BitmapFactory.decodeFile(path)
                            ?: throw IllegalArgumentException("Không đọc được ảnh tham khảo ${File(path).name}")
                        try { encodedRefs.put(bitmapToPngBase64(bmp)) } finally { bmp.recycle() }
                    }
                    put("reference_images", encodedRefs)
                } else {
                    if (refs.size != 1) throw IllegalArgumentException(
                        "Chế độ ảnh gốc/Mask chỉ nhận đúng một ảnh; hiện có ${refs.size} ảnh. Hãy bỏ bớt ảnh hoặc tắt mask."
                    )
                    val refPath = refs.single()
                    if (maskRect != null) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(refPath, bounds)
                        if (bounds.outWidth != width || bounds.outHeight != height) {
                            throw IllegalArgumentException(
                                "Inpaint bảo toàn pixel yêu cầu kích thước ảnh gốc đúng ${width}x${height}; " +
                                    "ảnh hiện tại là ${bounds.outWidth}x${bounds.outHeight}. Hãy chọn cùng độ phân giải."
                            )
                        }
                    }
                    val refBmp = BitmapFactory.decodeFile(refPath)
                        ?: throw IllegalArgumentException("Không đọc được ảnh tham chiếu đã chọn.")
                    val scaledRef = Bitmap.createScaledBitmap(refBmp, width, height, true)
                    if (scaledRef != refBmp) refBmp.recycle()
                    try {
                        put("image", bitmapToPngBase64(scaledRef))
                        put("denoise_strength", editRequest.editStrength.coerceIn(0.05f, 0.99f).toDouble())
                    } finally { scaledRef.recycle() }
                    if (maskRect != null) {
                        val maskBmp = createMaskBitmap(width, height, maskRect)
                        try { put("mask", bitmapToPngBase64(maskBmp)) } finally { maskBmp.recycle() }
                    }
                }
            }
        }

        EngineDiagnosticLogger.info(
            "LocalDreamHTTP",
            "POST http://127.0.0.1:${session.endpointPort}/generate | Mode=${session.connectionMode.name} | " +
                "Model=${request.model.id} (--type ${session.backendTypeFlag}) | Res=${width}x${height} | Steps=$totalSteps | CFG=$cfgScale | Seed=${request.seed}"
        )

        onProgress(
            GenerationProgress(
                stageName = "Gửi yêu cầu tới Local Dream Backend (127.0.0.1:${session.endpointPort})",
                currentStep = 0,
                totalSteps = totalSteps,
                progressFraction = 0.02f,
                activeBackend = session.activeBackend,
                elapsedMs = SystemClock.elapsedRealtime() - startWallClockMs
            )
        )

        val url = URL("http://127.0.0.1:${session.endpointPort}/generate")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            connectTimeout = 5_000
            // Inactivity timeout between SSE reads, not a total generation limit.
            // VAE decode at 1.5K/2K can be silent for several minutes on mobile.
            readTimeout = 15 * 60_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "text/event-stream")
        }

        var persistedOutput: GenerationOutput? = null
        var generationStage = "gửi yêu cầu tới Local Dream"
        var lastSseEvent = "none"
        var lastBackendError: String? = null
        var httpStatus = -1
        var nativeGenerateRequestStarted = false
        try {
            val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)
            nativeGenerateRequestStarted = true
            conn.outputStream.use { out ->
                out.write(bodyBytes)
                out.flush()
            }

            val code = conn.responseCode
            httpStatus = code
            if (code !in 200..299) {
                val errBody = runCatching {
                    conn.errorStream?.bufferedReader()?.readText()
                }.getOrNull().orEmpty()
                throw IllegalStateException("Local Dream Backend trả về HTTP $code: ${errBody.take(200)}")
            }

            var finalBitmap: Bitmap? = null
            var finalSeed: Long = request.seed
            var finalStepsExecuted = totalSteps
            generationStage = "đang nhận luồng SSE và chờ sự kiện complete"
            EngineDiagnosticLogger.info("LocalDreamHTTP", "Đã kết nối SSE; đang chờ tiến trình sinh ảnh và VAE decode.")

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    coroutineContext.ensureActive()
                    if (cancelFlag.get()) {
                        conn.disconnect()
                        throw kotlinx.coroutines.CancellationException("Đã hủy tác vụ tạo ảnh trên Local Dream Backend.")
                    }

                    val trimmed = line?.trim() ?: continue
                    if (!trimmed.startsWith("data:")) continue
                    val jsonStr = trimmed.removePrefix("data:").trim()
                    if (jsonStr.isEmpty()) continue

                    val event = JSONObject(jsonStr)
                    when (event.optString("type")) {
                        "progress" -> {
                            val step = event.optInt("step", 1)
                            lastSseEvent = "progress:" + step + "/" + event.optInt("total_steps", totalSteps)
                            val total = event.optInt("total_steps", totalSteps).coerceAtLeast(1)
                            finalStepsExecuted = total
                            if (step == 1 || step == total || step % 5 == 0) {
                                EngineDiagnosticLogger.info("LocalDreamHTTP", "Denoising $step/$total; elapsed=${SystemClock.elapsedRealtime() - startWallClockMs}ms")
                            }
                            onProgress(
                                GenerationProgress(
                                    stageName = "Local Dream Denoising Step $step/$total",
                                    currentStep = step,
                                    totalSteps = total,
                                    progressFraction = (step.toFloat() / total.toFloat()).coerceIn(0.05f, 0.95f),
                                    activeBackend = session.activeBackend,
                                    elapsedMs = SystemClock.elapsedRealtime() - startWallClockMs
                                )
                            )
                        }

                        "complete" -> {
                            lastSseEvent = "complete"
                            generationStage = "đang giải mã dữ liệu ảnh của sự kiện complete"
                            val imgBase64 = event.getString("image")
                            val outW = event.optInt("width", width)
                            val outH = event.optInt("height", height)
                            val channels = event.optInt("channels", 3)
                            val format = event.optString("format", "raw").lowercase()
                            finalSeed = event.optLong("seed", request.seed)
                            val decodedBytes = Base64.decode(imgBase64, Base64.DEFAULT)

                            EngineDiagnosticLogger.info("LocalDreamHTTP", "Nhận gói complete: ${outW}x${outH}, channels=$channels, format=$format, bytes=${decodedBytes.size}. Đang giải mã ảnh.")
                            finalBitmap = when (format) {
                                "png", "jpeg", "jpg", "webp" -> {
                                    BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size)
                                        ?: throw IllegalStateException("Không thể giải mã ảnh ($format) từ Local Dream Backend.")
                                }
                                else -> {
                                    decodeRawRgbOrRgbaToBitmap(decodedBytes, outW, outH, channels)
                                }
                            }
                            EngineDiagnosticLogger.info(
                                "LocalDreamHTTP",
                                "SSE complete là sự kiện kết thúc; dừng đọc luồng sau khi giải mã ảnh cuối."
                            )
                            break
                        }

                        "error" -> {
                            lastSseEvent = "error"
                            val backendErr = event.optString("message", "Lỗi không xác định từ Local Dream Backend.")
                            lastBackendError = backendErr
                            throw IllegalStateException(backendErr)
                        }
                    }
                }
            }

            val returnedBitmap = finalBitmap
                ?: throw IllegalStateException("Local Dream Backend kết thúc luồng SSE nhưng không trả về gói 'complete' chứa dữ liệu ảnh.")
            // For explicit manual inpainting, hard-copy unmasked source pixels AFTER inference.
            // This is real pixel preservation, not a vision model or identity guarantee.
            val resultBitmap = if (editRequest?.editMode == com.example.modelcatalog.ModelTaskCapability.INPAINT_MASK) {
                val maskRect = editRequest.inpaintMaskNormalizedRect
                    ?: throw IllegalArgumentException("Chưa chọn vùng được phép chỉnh sửa (mask).")
                val original = BitmapFactory.decodeFile(editRequest.referenceImagePaths.singleOrNull()
                    ?: throw IllegalArgumentException("Inpaint bảo toàn pixel cần đúng một ảnh gốc."))
                    ?: throw IllegalArgumentException("Không đọc được ảnh gốc để giữ nguyên vùng không chỉnh sửa.")
                try {
                    if (original.width != returnedBitmap.width || original.height != returnedBitmap.height) {
                        throw IllegalArgumentException(
                            "Không thể đảm bảo pixel ngoài vùng mask: ảnh gốc ${original.width}x${original.height}, " +
                                "ảnh tạo ${returnedBitmap.width}x${returnedBitmap.height}. " +
                                "Hãy chọn cùng kích thước; My AI không âm thầm co ảnh và tuyên bố bảo toàn chính xác."
                        )
                    }
                    val bounds = StrictMaskPolicy.bounds(returnedBitmap.width, returnedBitmap.height,
                        maskRect.left, maskRect.top, maskRect.right, maskRect.bottom)
                    val sourcePixels = IntArray(original.width * original.height)
                    val generatedPixels = IntArray(sourcePixels.size)
                    original.getPixels(sourcePixels, 0, original.width, 0, 0, original.width, original.height)
                    returnedBitmap.getPixels(generatedPixels, 0, returnedBitmap.width,
                        0, 0, returnedBitmap.width, returnedBitmap.height)
                    val exact = StrictMaskPolicy.composeArgb(sourcePixels, generatedPixels,
                        original.width, original.height, bounds)
                    Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888).also {
                        it.setPixels(exact, 0, original.width, 0, 0, original.width, original.height)
                        EngineDiagnosticLogger.info("StrictInpaint", "Retained source pixels OUTSIDE editable rectangle; model=${request.model.id}")
                    }
                } finally { original.recycle(); returnedBitmap.recycle() }
            } else returnedBitmap

            val outWidth = resultBitmap.width
            val outHeight = resultBitmap.height
            val timestamp = System.currentTimeMillis()
            val fileBaseName = "myai_${request.model.id}_${finalSeed}_$timestamp"
            val imageFile = File(outputImagesDir, "$fileBaseName.png")
            val thumbFile = File(outputThumbsDir, "${fileBaseName}_thumb.jpg")

            generationStage = "đang lưu và xác thực ảnh PNG gốc"
            EngineDiagnosticLogger.info("LocalDreamHTTP", "Đang lưu ảnh gốc PNG ${outWidth}x${outHeight}.")
            FileOutputStream(imageFile).use { out ->
                val compressed = resultBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                check(compressed) { "Bitmap.compress không thể mã hóa ảnh PNG." }
            }
            check(imageFile.isFile && imageFile.length() > 8L) { "Tệp PNG không được tạo hoặc có kích thước không hợp lệ." }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
            check(bounds.outWidth == outWidth && bounds.outHeight == outHeight) {
                "Ảnh PNG lưu ra không hợp lệ (${bounds.outWidth}x${bounds.outHeight}, mong đợi ${outWidth}x${outHeight})."
            }

            generationStage = "đang tạo thumbnail (bước không bắt buộc)"
            // Thumbnail is best-effort: never discard a valid full-resolution image because
            // the device cannot allocate memory for the 256px preview.
            var thumbnailReady = false
            try {
                val thumbScale = min(256f / outWidth.toFloat(), 256f / outHeight.toFloat()).coerceAtMost(1f)
                val thumbW = (outWidth * thumbScale).toInt().coerceAtLeast(64)
                val thumbH = (outHeight * thumbScale).toInt().coerceAtLeast(64)
                val thumbBitmap = Bitmap.createScaledBitmap(resultBitmap, thumbW, thumbH, true)
                try {
                    FileOutputStream(thumbFile).use { out ->
                        val compressed = thumbBitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        out.flush()
                        check(compressed) { "Không mã hóa được thumbnail JPEG." }
                    }
                    thumbnailReady = thumbFile.isFile && thumbFile.length() > 0L
                } finally {
                    if (thumbBitmap !== resultBitmap) thumbBitmap.recycle()
                }
            } catch (thumbError: Throwable) {
                thumbFile.delete()
                EngineDiagnosticLogger.warn("LocalDreamHTTP", "Không tạo được thumbnail; vẫn giữ ảnh gốc: ${thumbError.message}")
            } finally {
                resultBitmap.recycle()
            }
            val committedElapsedMs = (SystemClock.elapsedRealtime() - startWallClockMs).coerceAtLeast(1L)
            val committedDiagnostic = "SOURCE=LOCAL_DREAM_BACKEND | Model=${request.model.id} | " +
                "Backend=${session.activeBackend.displayName} | Res=${outWidth}x${outHeight} | " +
                "Seed=$finalSeed | ArtifactPersisted=true"
            // Once the verified full-resolution PNG exists, subsequent reporting and
            // telemetry must not turn an already-created image into a failed generation.
            persistedOutput = GenerationOutput(
                imageFile = imageFile,
                thumbnailFile = if (thumbnailReady) thumbFile else imageFile,
                width = outWidth,
                height = outHeight,
                seed = finalSeed,
                stepsExecuted = finalStepsExecuted,
                guidanceScale = cfgScale,
                sampler = sampleMethod,
                backendUsed = session.activeBackend,
                durationMs = committedElapsedMs,
                memoryPeakMb = request.model.minRamMb,
                engineDiagnosticLog = committedDiagnostic
            )
            hasPassedGenerationSmokeTest = true
            generationStage = "đang thu thập telemetry LoRA và hoàn tất kết quả"
            EngineDiagnosticLogger.info("LocalDreamHTTP", "Ảnh gốc đã lưu và xác thực: ${imageFile.length()} bytes; thumbnail=${if (thumbnailReady) "OK" else "bỏ qua"}.")


            // Parse native per-adapter counters only from this generation's log window.
            // If the backend does not report them, retain an explicit UNKNOWN state.
            var generationNativeLogs = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(diagnosticEvidenceCursor)
            // The backend stdout reader runs on its own thread. Give it a short drain window
            // after the completed SSE event so native per-adapter counters are not missed.
            if (loraSnapshot.isNotEmpty()) {
                val evidenceDeadline = SystemClock.elapsedRealtime() + 750L
                while (SystemClock.elapsedRealtime() < evidenceDeadline) {
                    val missingReport = loraSnapshot.any { lora ->
                        parseNativeLoraTensorStats(generationNativeLogs, lora.fileName) == null
                    }
                    if (!missingReport) break
                    delay(50)
                    generationNativeLogs = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(diagnosticEvidenceCursor)
                }
            }
            val nativeLoraReports = loraSnapshot.associate { lora ->
                lora.fileName to parseNativeLoraTensorStats(generationNativeLogs, lora.fileName)
            }

            // Private, local inference receipt. Tensor counters prove native matches only;
            // they do not certify semantic correctness or the visual effect of the LoRA.
            runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                imageFile.inputStream().use { stream ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                    }
                }
                val imageHash = digest.digest().joinToString("") { "%02x".format(it) }
                val receipt = JSONObject().apply {
                    put("schema_version", 1)
                    put("origin", "local_dream_sse_complete")
                    put("semantic_accuracy_verified", false)
                    put("npu_execution_independently_verified", false)
                    put("model_id", request.model.id)
                    put("backend_type", session.backendTypeFlag)
                    put("runtime_model_directory", session.modelDir.canonicalPath)
                    put("base_model_directory", session.baseModelDir.canonicalPath)
                    put("transformer_provenance", org.json.JSONArray().apply {
                        session.runtimeReplacements.forEach { (target, sourcePath) ->
                            val resolved = File(session.modelDir, target).canonicalFile
                            val digest = MessageDigest.getInstance("SHA-256")
                            resolved.inputStream().buffered().use { input ->
                                val buffer = ByteArray(128 * 1024)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    digest.update(buffer, 0, count)
                                }
                            }
                            put(JSONObject().apply {
                                put("target_filename", target)
                                put("selected_source_path", sourcePath)
                                put("resolved_runtime_path", resolved.absolutePath)
                                put("sha256", digest.digest().joinToString("") { "%02x".format(it) })
                                put("runtime_path_matches_selected_source",
                                    resolved.absolutePath == File(sourcePath).canonicalPath)
                            })
                        }
                    })
                    put("prompt", request.prompt)
                    put("negative_prompt", request.negativePrompt)
                    put("scheduler", sampleMethod)
                    put("seed", finalSeed)
                    put("requested_steps", totalSteps)
                    put("reported_progress_steps", finalStepsExecuted)
                    put("width", outWidth)
                    put("height", outHeight)
                    put("image_sha256", imageHash)
                    put("lora_master_enabled", loraMasterEnabled)
                    put("loras", org.json.JSONArray().apply {
                        loraSnapshot.forEach { lora ->
                            val tensorStats = nativeLoraReports[lora.fileName]
                            put(JSONObject().apply {
                                put("file", lora.fileName)
                                put("strength", lora.strength.toDouble())
                                put("compatibility_status", lora.compatibilityStatus.name)
                                put("submission_status", "sent_to_backend")
                                put("native_tensor_status", tensorStats?.status ?: "not_reported")
                                put("applied", tensorStats?.hasAnyAppliedTensor ?: JSONObject.NULL)
                                put("fully_applied", tensorStats?.fullyApplied ?: JSONObject.NULL)
                                put("native_tensor_counts", tensorStats?.let { stats ->
                                    JSONObject().apply {
                                        put("applied", stats.appliedTensorCount)
                                        put("compatible", stats.compatibleTensorCount)
                                        put("unmatched", stats.unmatchedTensorCount)
                                        put("skipped", stats.skippedTensorCount)
                                        put("total", stats.totalTensorCount)
                                    }
                                } ?: JSONObject.NULL)
                                put("unmatched_tensor_names", org.json.JSONArray().apply {
                                    tensorStats?.unmatchedTensorNames?.forEach { put(it) }
                                })
                                // Human-reviewed fixed-seed A/B validation is still required.
                                put("verified", false)
                            })
                        }
                    })
                    put("references", org.json.JSONArray().apply {
                        editRequest?.referenceImagePaths?.let { paths ->
                            ReferenceSourceGuard.snapshot(paths).forEach {
                                put(JSONObject().put("sha256", it.sha256).put("size_bytes", it.sizeBytes))
                            }
                        }
                    })
                }
                File(outputImagesDir, "$fileBaseName.provenance.json").writeText(receipt.toString(2))
            }.onFailure { EngineDiagnosticLogger.warn("InferenceReceipt", "Không lưu được phiếu suy luận: ${it.message}") }

            val actualElapsedMs = (SystemClock.elapsedRealtime() - startWallClockMs).coerceAtLeast(1L)
            onProgress(
                GenerationProgress(
                    stageName = "Hoàn tất Local Dream Inference (${actualElapsedMs}ms)",
                    currentStep = finalStepsExecuted,
                    totalSteps = finalStepsExecuted,
                    progressFraction = 1.0f,
                    activeBackend = session.activeBackend,
                    elapsedMs = actualElapsedMs
                )
            )

            val diagLog = "SOURCE=LOCAL_DREAM_BACKEND | Mode=${session.connectionMode.name} | " +
                "Model=${request.model.id} (--type ${session.backendTypeFlag}) | " +
                "Backend=${session.activeBackend.displayName} | Res=${outWidth}x${outHeight} | " +
                "Sampler=$sampleMethod | Steps=$finalStepsExecuted | CFG=$cfgScale | Seed=$finalSeed | MeasuredWallClockMs=$actualElapsedMs"

            EngineDiagnosticLogger.info("LocalDreamHTTP", diagLog)
            hasPassedGenerationSmokeTest = true

            GenerationOutput(
                imageFile = imageFile,
                thumbnailFile = if (thumbnailReady) thumbFile else imageFile,
                width = outWidth,
                height = outHeight,
                seed = finalSeed,
                stepsExecuted = finalStepsExecuted,
                guidanceScale = cfgScale,
                sampler = sampleMethod,
                backendUsed = session.activeBackend,
                durationMs = actualElapsedMs,
                memoryPeakMb = request.model.minRamMb,
                engineDiagnosticLog = diagLog
            )
        } catch (error: Exception) {
            if (error is java.io.EOFException) {
                val processAlive = embeddedProcess?.isAlive
                val exitCode = embeddedProcessExitCode()
                val nativeTail = EngineDiagnosticLogger.getRecentLogs(150)
                    .asReversed()
                    .filter { it.tag == "sd_core" }
                    .takeLast(25)
                    .joinToString(" || ") { it.message.replace('\n', ' ').take(240) }
                    .ifBlank { "no sd_core stdout/stderr captured" }
                val activeLoras = loraSnapshot.joinToString { it.fileName + "@" + it.strength }
                    .ifBlank { "none" }
                EngineDiagnosticLogger.error(
                    "LocalDreamTransport",
                    "Unexpected SSE EOF; model=" + request.model.id +
                        "; backend=" + session.backendTypeFlag +
                        "; http=" + httpStatus +
                        "; stage=" + generationStage +
                        "; last_event=" + lastSseEvent +
                        "; native_process_alive=" + processAlive +
                        "; native_exit_code=" + (exitCode?.toString() ?: "unknown") +
                        "; loras=" + activeLoras +
                        "; native_tail=" + nativeTail
                )
            }
            val committed = persistedOutput
            if (committed != null) {
                val detail = "Ảnh đã được lưu và xác thực tại ${committed.imageFile.absolutePath}; " +
                    "bỏ qua lỗi hậu xử lý ở bước '$generationStage': ${error.message ?: error.javaClass.simpleName}. " +
                    "Giữ kết quả ảnh đã tạo."
                EngineDiagnosticLogger.warn("LocalDreamHTTP", detail)
                hasPassedGenerationSmokeTest = true
                committed.copy(
                    durationMs = (SystemClock.elapsedRealtime() - startWallClockMs).coerceAtLeast(1L),
                    engineDiagnosticLog = committed.engineDiagnosticLog + " | POST_SAVE_WARNING=${error.javaClass.simpleName}"
                )
            } else {
                val usesComponentOverlay = runCatching {
                    session.modelDir.canonicalFile != session.baseModelDir.canonicalFile
                }.getOrDefault(false)
                val nativeRejectedOverlay = usesComponentOverlay &&
                    session.connectionMode == LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS &&
                    nativeGenerateRequestStarted &&
                    error !is kotlinx.coroutines.CancellationException &&
                    (lastSseEvent == "error" || error is java.io.EOFException ||
                        embeddedProcess?.isAlive == false || httpStatus >= 500 || httpStatus < 0)

                if (nativeRejectedOverlay) {
                    val detail = lastBackendError ?: error.message ?: error.javaClass.simpleName
                    val stopped = stopEmbeddedProcess()
                    appContext?.let { AbyssComponentRuntime.deactivateAll(it, session.modelId) }
                    val restored = if (stopped.isSuccess) {
                        startOrVerifyBackendSession(
                            model = request.model,
                            localModelDir = session.baseModelDir,
                            selectedBackend = session.activeBackend
                        )
                    } else {
                        Result.failure(stopped.exceptionOrNull()
                            ?: IllegalStateException("Không giải phóng được tiến trình thử component."))
                    }
                    val failureMessage = buildString {
                        append("Component thay thế không chạy được khi native backend thực thi: ")
                        append(session.modelDir.name)
                        append(". Nguyên nhân gốc: ")
                        append(detail)
                        append(". ABYSS đã tắt toàn bộ component override; file model gốc không bị sửa.")
                        if (restored.isSuccess) {
                            append(" Đã nạp lại model gốc thành công.")
                        } else {
                            append(" Không thể nạp lại model gốc: ")
                            append(restored.exceptionOrNull()?.message ?: "không rõ nguyên nhân")
                        }
                    }
                    EngineDiagnosticLogger.error("AbyssComponent", failureMessage)
                    throw IllegalStateException(failureMessage, error)
                }

                if (loraSnapshot.isNotEmpty()) {
                    val evidence = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(diagnosticEvidenceCursor)
                    val evidenceSummary = evidence.takeLast(12).joinToString(" || ") { it.message.take(280) }
                        .ifBlank { "no native LoRA tensor evidence" }
                    EngineDiagnosticLogger.error(
                        "DitLoRA",
                        "generation_failed; model=${request.model.id}; active=${loraSnapshot.joinToString { it.fileName + "@" + it.strength }}; " +
                            "native_evidence_count=${evidence.size}; evidence=$evidenceSummary; error=${error.message}"
                    )
                }
                throw error
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Exact raw RGB / RGBA byte-to-pixel conversion matching `BackgroundGenerationService.rgbBytesToPixels`
     * in `xororz/local-dream`.
     */
    private fun decodeRawRgbOrRgbaToBitmap(
        bytes: ByteArray,
        width: Int,
        height: Int,
        channels: Int
    ): Bitmap {
        require(width in 1..4096 && height in 1..4096) { "Invalid image dimensions: ${width}x${height}" }
        require(channels == 3 || channels == 4) { "Unsupported pixel channels: $channels" }
        val expectedLong = width.toLong() * height.toLong() * channels.toLong()
        require(expectedLong <= Int.MAX_VALUE) { "Image frame too large" }
        val totalPixels = width * height
        val expectedBytes = expectedLong.toInt()
        if (bytes.size < expectedBytes) {
            throw IllegalStateException(
                "Dữ liệu raw RGB/RGBA không đủ byte: nhận ${bytes.size} bytes, yêu cầu $expectedBytes bytes (${width}x${height}x$channels)."
            )
        }
        val pixels = IntArray(totalPixels)
        if (channels == 4) {
            var byteIdx = 0
            for (i in 0 until totalPixels) {
                val r = bytes[byteIdx].toInt() and 0xFF
                val g = bytes[byteIdx + 1].toInt() and 0xFF
                val b = bytes[byteIdx + 2].toInt() and 0xFF
                val a = bytes[byteIdx + 3].toInt() and 0xFF
                pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                byteIdx += 4
            }
        } else {
            var byteIdx = 0
            for (i in 0 until totalPixels) {
                val r = bytes[byteIdx].toInt() and 0xFF
                val g = bytes[byteIdx + 1].toInt() and 0xFF
                val b = bytes[byteIdx + 2].toInt() and 0xFF
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                byteIdx += 3
            }
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    /** The Local Dream API requires base64-encoded PNG/JPEG, not raw RGB bytes. */
    private fun bitmapToPngBase64(bitmap: Bitmap): String {
        val bytes = ByteArrayOutputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG encoding failed" }
            output.toByteArray()
        }
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    private fun createMaskBitmap(width: Int, height: Int, normRect: RectF): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        val paint = Paint().apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawRect(
            normRect.left * width,
            normRect.top * height,
            normRect.right * width,
            normRect.bottom * height,
            paint
        )
        return bmp
    }
}
