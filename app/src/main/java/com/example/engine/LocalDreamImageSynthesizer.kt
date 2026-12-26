package com.example.engine

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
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
 * ChatR Labs Omni Turbo v0.1/v0.2 adapters are clean-reference-only.
 * For an explicit mask request, omit only the incompatible Turbo adapter for
 * this generation; retain the selected Omni base and all unrelated LoRAs.
 * The user's saved LoRA switches are never modified.
 */
internal fun isOmniTurboAdapterUnsupportedForMask(fileName: String): Boolean {
    val canonical = com.example.datalocal.DitLoraIdentity.canonicalFileName(fileName)
    return canonical in setOf(
        "chatrlabs-omni-turbo-8step-fp32.safetensors",
        "chatrlabs-omni-turbo-4step-fp32.safetensors",
        "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
        "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
    )
}

/**
 * Select the native clean-reference input contract by model and task.
 * Qwen Image 2.1 ordinary editing uses clean reference pixels for Qwen3-VL
 * and VAE conditioning, then samples from a fresh latent. Sending an additional
 * legacy init_image for IMAGE_TO_IMAGE activates denoise-strength truncation
 * and changes that model's native edit recipe. INPAINT_MASK is the explicit
 * exception because its mask path also requires an init image.
 * Klein uses clean references only for MULTI_REFERENCE; its single-image
 * img2img/inpaint path continues through init_image.
 */
internal fun shouldSendNativeReferenceImages(
    backendType: String,
    editMode: ModelTaskCapability
): Boolean = when (backendType) {
    "qwen21" -> editMode in setOf(
        ModelTaskCapability.IMAGE_TO_IMAGE,
        ModelTaskCapability.INPAINT_MASK,
        ModelTaskCapability.MULTI_REFERENCE
    )
    "klein" -> editMode == ModelTaskCapability.MULTI_REFERENCE
    else -> false
}

/** Qwen needs a legacy init latent only for explicit mask inpainting. */
internal fun shouldSendInitImageAlongsideNativeReferences(
    backendType: String,
    editMode: ModelTaskCapability
): Boolean = backendType == "qwen21" &&
    editMode == ModelTaskCapability.INPAINT_MASK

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
    // Raw denominator printed by stable-diffusion.cpp. For Omni v0.2 this
    // includes 224 scalar .alpha metadata tensors that configure the adapter
    // but are not graph weight factors and therefore are not counted as applied.
    val compatibleTensorCount: Int,
    val skippedTensorCount: Int,
    val totalTensorCount: Int,
    val unmatchedTensorNames: List<String> = emptyList(),
    val unmatchedTensorKeyCount: Int = 0,
    // Number of actual runtime weight-factor tensors expected to attach to the graph.
    // Normally equals compatibleTensorCount; curated Omni v0.2 expects 448
    // (224 lora_down + 224 lora_up), regardless of its 672-entry file header.
    val runtimeExpectedTensorCount: Int = compatibleTensorCount
) {
    val unmatchedTensorCount: Int
        get() = maxOf(
            (runtimeExpectedTensorCount - appliedTensorCount).coerceAtLeast(0),
            unmatchedTensorKeyCount
        )
    val hasAnyAppliedTensor: Boolean
        get() = appliedTensorCount > 0
    val fullyApplied: Boolean
        get() = appliedTensorCount > 0 &&
            appliedTensorCount == runtimeExpectedTensorCount &&
            compatibleTensorCount >= runtimeExpectedTensorCount &&
            skippedTensorCount == 0 &&
            unmatchedTensorCount == 0 &&
            unmatchedTensorNames.isEmpty()
    val status: String
        get() = when {
            appliedTensorCount <= 0 -> "no_tensors_applied"
            fullyApplied -> "all_compatible_tensors_applied"
            else -> "partially_applied"
        }

    val applicationPercent: Int
        get() = if (runtimeExpectedTensorCount <= 0) 0
        else ((appliedTensorCount * 100L) / runtimeExpectedTensorCount).toInt().coerceIn(0, 100)
}

/**
 * Native handoff is not evidence of application. Ordinary sparse adapters need
 * at least one tensor used by the graph. Curated Omni v0.2 packages have a
 * validated complete 32-block layout and must reach full runtime coverage.
 */
internal fun hasSufficientNativeLoraEvidence(
    fileName: String,
    stats: NativeLoraTensorStats?
): Boolean {
    if (stats == null || !stats.hasAnyAppliedTensor) return false
    val identity = DitLoraIdentity.canonicalFileName(fileName)
    val strictOmniV02 = identity in setOf(
        DitLoraIdentity.OMNI_V02_BASE,
        DitLoraIdentity.OMNI_V02_TURBO_8,
        DitLoraIdentity.OMNI_V02_TURBO_4
    )
    return if (strictOmniV02) stats.fullyApplied else stats.hasAnyAppliedTensor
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
    val identity = DitLoraIdentity.canonicalFileName(fileName)
    // ChatR Labs Omni v0.2 files contain 224 lora_down + 224 lora_up
    // factors. Main and Turbo 8-step also contain 224 scalar alpha metadata
    // entries, which explain the native 448/672 counter without indicating
    // missing graph weights. Turbo 4-step commonly has no alpha entries (448/448).
    val runtimeExpected = if (identity in setOf(
            DitLoraIdentity.OMNI_V02_BASE,
            DitLoraIdentity.OMNI_V02_TURBO_8,
            DitLoraIdentity.OMNI_V02_TURBO_4
        )) 448 else applied.second
    return NativeLoraTensorStats(
        appliedTensorCount = applied.first,
        compatibleTensorCount = applied.second,
        skippedTensorCount = skipped?.first ?: 0,
        totalTensorCount = skipped?.second ?: applied.second,
        unmatchedTensorNames = unmatchedNames,
        unmatchedTensorKeyCount = unmatchedKeyCount,
        runtimeExpectedTensorCount = runtimeExpected
    )
}

/**
 * Persists native LoRA evidence from exactly one inference. A handoff/import is
 * never promoted to "applied"; missing native counters remain explicitly unknown.
 */
private fun persistNativeLoraRuntimeReport(
    modelDir: File,
    modelId: String,
    backendType: String,
    mode: String,
    outcome: String,
    failureStage: String?,
    errorMessage: String?,
    masterEnabled: Boolean,
    adapters: List<ManagedDitLora>,
    reports: Map<String, NativeLoraTensorStats?>
) {
    if (adapters.isEmpty()) return
    val report = JSONObject().apply {
        put("schema_version", 1)
        put("timestamp_ms", System.currentTimeMillis())
        put("model_id", modelId)
        put("backend_type", backendType)
        put("mode", mode)
        put("outcome", outcome)
        put("failure_stage", failureStage ?: JSONObject.NULL)
        put("error", errorMessage ?: JSONObject.NULL)
        put("lora_master_enabled", masterEnabled)
        put("adapters", org.json.JSONArray().apply {
            adapters.forEach { adapter ->
                val stats = reports[adapter.fileName]
                put(JSONObject().apply {
                    put("file", adapter.fileName)
                    put("strength", adapter.strength.toDouble())
                    put("sent_to_backend", true)
                    put("native_status", stats?.status ?: "not_reported")
                    put("applied", stats?.appliedTensorCount ?: JSONObject.NULL)
                    put("compatible", stats?.compatibleTensorCount ?: JSONObject.NULL)
                    put("runtime_expected", stats?.runtimeExpectedTensorCount ?: JSONObject.NULL)
                    put("skipped", stats?.skippedTensorCount ?: JSONObject.NULL)
                    put("unmatched", stats?.unmatchedTensorCount ?: JSONObject.NULL)
                    put("total", stats?.totalTensorCount ?: JSONObject.NULL)
                    put("application_percent", stats?.applicationPercent ?: JSONObject.NULL)
                    put("unmatched_examples", org.json.JSONArray().apply {
                        stats?.unmatchedTensorNames?.forEach { put(it) }
                    })
                    put("fully_applied", stats?.fullyApplied ?: JSONObject.NULL)
                    put("visually_verified", false)
                })
            }
        })
    }
    val destination = File(modelDir, "myai_lora_runtime_report.json")
    val temporary = File(modelDir, "myai_lora_runtime_report.json.part")
    val backup = File(modelDir, "myai_lora_runtime_report.json.backup")
    runCatching {
        if (!modelDir.exists() && !modelDir.mkdirs()) {
            throw java.io.IOException("Không tạo được thư mục lưu báo cáo LoRA.")
        }
        FileOutputStream(temporary).use { output ->
            output.write(report.toString(2).toByteArray(Charsets.UTF_8))
            output.flush()
            output.fd.sync()
        }
        if (backup.exists() && !backup.delete()) {
            throw java.io.IOException("Không dọn được bản sao báo cáo LoRA cũ.")
        }
        val hadPrevious = destination.exists()
        if (hadPrevious && !destination.renameTo(backup)) {
            throw java.io.IOException("Không tạo được bản sao an toàn của báo cáo LoRA cũ.")
        }
        if (!temporary.renameTo(destination)) {
            if (hadPrevious && backup.exists()) backup.renameTo(destination)
            throw java.io.IOException("Không công bố được báo cáo LoRA mới.")
        }
        if (backup.exists()) backup.delete()
    }.onFailure {
        temporary.delete()
        EngineDiagnosticLogger.warn("DitLoRA", "Không lưu được báo cáo tensor LoRA: ${it.message}")
    }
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
    val activeBackend: ComputeBackend
)

data class LocalDreamUpscaleResult(
    val imageFile: File,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val backendLabel: String,
    val originalInputWidth: Int? = null,
    val originalInputHeight: Int? = null,
    val processedInputWidth: Int? = null,
    val processedInputHeight: Int? = null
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

    // Companion Local Dream defaults to 8081. Tests and custom local setups may
    // override backendPort; when they do, reuse that explicit loopback port.
    private val externalLocalDreamPort: Int
        get() = if (backendPort != 18082) backendPort else 8081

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

    suspend fun startOrVerifyBackendSession(
        model: AiModelSpec,
        localModelDir: File,
        selectedBackend: ComputeBackend,
        isEmulatorEnvironment: Boolean = false,
        isArm64Device: Boolean = true
    ): Result<ActiveLocalDreamBackendSession> = withContext(Dispatchers.IO) {
        val port = backendPort
        val current = activeBackendSession
        val currentSessionIsUsable = current != null &&
            current.modelId == model.id &&
            current.activeBackend == selectedBackend &&
            when (current.connectionMode) {
                LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS ->
                    current.endpointPort == port &&
                        embeddedProcess?.isAlive == true &&
                        pingHealthEndpoint(port)
                LocalDreamConnectionMode.EXTERNAL_LOCAL_DREAM_HTTP ->
                    current.endpointPort == externalLocalDreamPort &&
                        pingHealthEndpoint(externalLocalDreamPort)
            }
        if (currentSessionIsUsable) {
            return@withContext Result.success(current!!)
        }

        // Respect an explicitly selected companion backend. The public /tokenize
        // endpoint cannot identify its loaded checkpoint; this is a user-selected
        // route, so report that limitation instead of silently refusing generation.
        if (selectedBackend == ComputeBackend.LOCAL_DREAM_HTTP) {
            if (!pingHealthEndpoint(externalLocalDreamPort)) {
                val reason = "Local Dream bên ngoài chưa phản hồi tại 127.0.0.1:$externalLocalDreamPort. " +
                    "Hãy mở Local Dream và nạp model tương ứng trước khi tạo ảnh."
                EngineDiagnosticLogger.error("LocalDreamBackend", reason)
                return@withContext Result.failure(IllegalStateException(reason))
            }
            val externalSession = ActiveLocalDreamBackendSession(
                modelId = model.id,
                modelDir = localModelDir,
                backendTypeFlag = model.localDreamBackendType,
                connectionMode = LocalDreamConnectionMode.EXTERNAL_LOCAL_DREAM_HTTP,
                endpointPort = externalLocalDreamPort,
                activeBackend = ComputeBackend.LOCAL_DREAM_HTTP
            )
            activeBackendSession = externalSession
            hasPassedGenerationSmokeTest = false
            EngineDiagnosticLogger.warn(
                "LocalDreamBackend",
                "Đã kết nối backend Local Dream bên ngoài tại 127.0.0.1:$externalLocalDreamPort. " +
                    "API /tokenize không xác minh được checkpoint đang nạp; người dùng chịu trách nhiệm chọn đúng model."
            )
            return@withContext Result.success(externalSession)
        }

        // 1. Check if Option A (`libstable_diffusion_core.so`) is bundled in nativeLibraryDir
        // Guard: Do NOT auto-spawn native ARM64 QNN/MNN process inside an emulator or incompatible ABI.
        val nativeExec = nativeLibDirPath?.let { File(it, "libstable_diffusion_core.so") }
        if (nativeExec != null && nativeExec.exists() && nativeExec.canExecute()) {
            if (!isArm64Device) {
                val guardMsg = "Native Local Dream cần ABI arm64-v8a; thiết bị hiện tại không cung cấp ABI tương thích."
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
            if (ditTransformerSpec != null && !File(localModelDir, ditTransformerSpec.fileName).isFile) {
                val reason = "Thiếu transformer đã chọn cho ${model.displayName}: ${ditTransformerSpec.fileName}."
                EngineDiagnosticLogger.error("LocalDreamBackend", reason)
                return@withContext Result.failure(IllegalStateException(reason))
            }

            val cmd = mutableListOf(
                nativeExec.absolutePath,
                "--type", model.localDreamBackendType,
                "--model_dir", localModelDir.absolutePath,
                "--port", port.toString()
            )
            // Match upstream BackendService's separate DiT and QNN search paths.
            if (requiresDit) {
                cmd += listOf("--lib_dir", nativeLibDirPath, "--qnn_lib_dir", libDir.absolutePath)
            } else if (model.localDreamBackendType !in setOf("sd15cpu", "sdxlmnn")) {
                cmd += listOf("--lib_dir", libDir.absolutePath)
            }
            if (File(localModelDir, "V_PRED").isFile) cmd += "--use_v_pred"
            if (ditTransformerSpec?.fileName == "dit-convrot.safetensors") {
                cmd += "--dit_convrot"
            } else if (requiresDit && File(localModelDir, "dit-convrot.safetensors").exists()) {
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
                                    // Preserve the complete native line for tensor parsing. Truncating at 400
                                    // chars removes the trailing lora_file_path and makes a real
                                    // applied-count report appear as UNKNOWN in the UI.
                                    EngineDiagnosticLogger.info("sd_core", line.take(12000))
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
                        modelDir = localModelDir,
                        backendTypeFlag = model.localDreamBackendType,
                        connectionMode = LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS,
                        endpointPort = port,
                        activeBackend = selectedBackend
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
                    return@withContext Result.failure(IllegalStateException(reason))
                }
            } catch (e: Exception) {
                stopEmbeddedProcess()
                EngineDiagnosticLogger.error("LocalDreamBackend", "Lỗi khởi chạy libstable_diffusion_core.so: ${e.message}")
                return@withContext Result.failure(e)
            }
        }

        val externalAvailable = pingHealthEndpoint(externalLocalDreamPort)
        val reason = if (externalAvailable) {
            "Local Dream đang chạy tại 127.0.0.1:$externalLocalDreamPort nhưng backend hiện chọn là " +
                "${selectedBackend.displayName}. Hãy chọn Local Dream HTTP trong lựa chọn backend để dùng máy chủ này."
        } else {
            "Không tìm thấy Local Dream native runtime hoặc máy chủ HTTP tại 127.0.0.1:$externalLocalDreamPort."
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
        outputScale: Int = 4,
        onTileProgress: (completedTiles: Int, totalTiles: Int) -> Unit = { _, _ -> }
    ): LocalDreamUpscaleResult = withContext(Dispatchers.IO) {
        require(outputScale == 4) { "Backend upscaler hiện chỉ thực hiện AI 4×. Không được ghi nhãn 2×/8× bằng nội suy; hãy dùng một pipeline AI nhiều lượt đã được xác minh." }
        require(sourceFile.isFile) { "Không tìm thấy ảnh cần upscale." }
        require(modelFile.isFile && modelFile.length() > 1024L) { "Model upscale chưa được cài đặt hợp lệ." }
        if (modelFile.extension.equals("onnx", ignoreCase = true)) {
            return@withContext upscaleOnnxDat(sourceFile, modelFile, maxInputDimension, onTileProgress)
        }
        require(modelFile.extension.equals("bin", ignoreCase = true) ||
            modelFile.extension.equals("mnn", ignoreCase = true)) {
            "Model upscale phải là QNN .bin, MNN .mnn hoặc ONNX DAT .onnx đã được nhận diện."
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Không đọc được ảnh đầu vào." }

        // Keep the native float accumulation buffer within a mobile-friendly budget.
        // Large camera photos are proportionally downsampled before inference.
        val originalWidth = bounds.outWidth
        val originalHeight = bounds.outHeight
        val maxPixels = 512L * 1024L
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
                val finalWidth = width * 4
                val finalHeight = height * 4
                val finalFile = outputFile
                require(finalFile.isFile && finalFile.length() > 1024L) { "Ảnh upscale ${outputScale}× không hợp lệ." }
                val elapsed = SystemClock.elapsedRealtime() - startTime
                EngineDiagnosticLogger.info(
                    "LocalDreamUpscaler",
                    "Native AI 4x output: ${width}x${height} -> ${finalWidth}x${finalHeight}; native=${nativeElapsed}ms total=${elapsed}ms."
                )
                LocalDreamUpscaleResult(
                    imageFile = finalFile,
                    width = finalWidth,
                    height = finalHeight,
                    durationMs = elapsed,
                    backendLabel = (if (modelFile.extension.equals("mnn", true)) "Local Dream MNN" else "Local Dream QNN / Hexagon NPU") +
                        " · native AI 4×",
                    originalInputWidth = originalWidth,
                    originalInputHeight = originalHeight,
                    processedInputWidth = width,
                    processedInputHeight = height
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


    /**
     * DAT/ONNX path is separate from Local Dream's QNN/MNN endpoint.
     * Inspect tensor metadata and fail closed rather than guessing layouts.
     */
    private suspend fun upscaleOnnxDat(
        sourceFile: File,
        modelFile: File,
        maxInputDimension: Int,
        onTileProgress: (completedTiles: Int, totalTiles: Int) -> Unit
    ): LocalDreamUpscaleResult {
        val startedAt = SystemClock.elapsedRealtime()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Không đọc được ảnh đầu vào." }

        val sourceW = bounds.outWidth
        val sourceH = bounds.outHeight
        // DAT runs in 128px tiles. Allow larger source images while bounding the mobile working set.
        val maxPixels = 512L * 1024L
        val safeMaxDimension = maxInputDimension.coerceIn(128, 1024)
        val dimScale = min(1.0, safeMaxDimension.toDouble() / maxOf(sourceW, sourceH))
        val areaScale = min(1.0, sqrt(maxPixels.toDouble() / (sourceW.toLong() * sourceH.toLong())))
        val scale = min(dimScale, areaScale)
        val targetW = maxOf(1, (sourceW * scale).roundToInt())
        val targetH = maxOf(1, (sourceH * scale).roundToInt())
        var sample = 1
        while (sourceW / (sample * 2) >= targetW && sourceH / (sample * 2) >= targetH) sample *= 2
        val decoded = BitmapFactory.decodeFile(sourceFile.absolutePath, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: throw IllegalArgumentException("Không giải mã được ảnh đầu vào cho Nomos.")
        val inputBitmap = if (decoded.width != targetW || decoded.height != targetH) {
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also { if (it !== decoded) decoded.recycle() }
        } else decoded

        val outputFile = File(outputImagesDir, "nomos4x_${System.currentTimeMillis()}_${System.nanoTime()}.png")
        try {
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(4)
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            try {
                env.createSession(modelFile.absolutePath, options).use { session ->
                require(session.inputNames.size == 1 && session.outputNames.isNotEmpty()) {
                    "Đồ thị Nomos ONNX không có cấu trúc input/output được hỗ trợ."
                }
                val inputName = session.inputNames.first()
                val outputName = session.outputNames.first()
                val inputInfo = session.inputInfo[inputName]?.info as? TensorInfo
                    ?: throw IllegalStateException("Không đọc được metadata tensor input của Nomos.")
                require(inputInfo.type == OnnxJavaType.FLOAT) {
                    "Nomos ONNX yêu cầu input FLOAT32; kiểu input thực tế: ${inputInfo.type}."
                }
                val inputShape = inputInfo.shape
                // ONNX exports commonly declare a symbolic/dynamic batch dimension as -1.
                // The tensor we create below is explicitly batch=1, so accept either a
                // fixed batch of one or a dynamic batch dimension; reject fixed batch >1.
                require(inputShape.size == 4 && (inputShape[0] == 1L || inputShape[0] <= 0L)) {
                    "Nomos ONNX chỉ hỗ trợ batch=1 hoặc batch động; shape thực tế: ${inputShape.contentToString()}."
                }
                val nchw = inputShape[1] == 3L
                val nhwc = inputShape[3] == 3L
                require(nchw.xor(nhwc)) {
                    "Không xác định duy nhất layout RGB của Nomos ONNX (cần NCHW hoặc NHWC với 3 kênh): ${inputShape.contentToString()}."
                }
                val hAxis = if (nchw) 2 else 1
                val wAxis = if (nchw) 3 else 2

                val expectedH = inputShape[hAxis]
                val expectedW = inputShape[wAxis]
                val tileH = if (expectedH > 0L) expectedH.toInt() else 128
                val tileW = if (expectedW > 0L) expectedW.toInt() else 128
                require(tileH in 32..256 && tileW in 32..256) {
                    "Kích thước tile ONNX không an toàn cho thiết bị: ${tileW}×${tileH}."
                }
                val argb = IntArray(targetW * targetH)
                inputBitmap.getPixels(argb, 0, targetW, 0, 0, targetW, targetH)
                val outputW = targetW * 4
                val outputH = targetH * 4
                val outputPixelsLong = outputW.toLong() * outputH.toLong()
                require(outputPixelsLong <= Int.MAX_VALUE) { "Ảnh đầu ra Nomos vượt giới hạn bitmap Android." }
                val outputPixels = outputPixelsLong.toInt()
                // 10-bit RGB packed into one Int plus one Float weight map. This avoids
                // four full-size FloatArrays (RGB accumulators + weights) and a second
                // output pixel array, materially reducing peak RAM on phones.
                val blendedPixels = IntArray(outputPixels)
                val weightMap = FloatArray(outputPixels)

                fun positions(dimension: Int, tile: Int): List<Int> {
                    if (dimension <= tile) return listOf(0)
                    val overlap = min(32, tile / 4)
                    val stride = tile - overlap
                    val result = mutableListOf(0)
                    while (true) {
                        val current = result.last()
                        var next = current + stride
                        if (next + tile >= dimension) next = dimension - tile
                        if (next <= current) break
                        result.add(next)
                        if (next + tile >= dimension) break
                    }
                    return result
                }
                val xs = positions(targetW, tileW)
                val ys = positions(targetH, tileH)
                val totalTiles = xs.size * ys.size
                var completedTiles = 0
                onTileProgress(0, totalTiles)
                val inputPlane = tileW * tileH
                val outTileW = tileW * 4
                val outTileH = tileH * 4
                val outTilePlane = outTileW * outTileH

                for (yi in ys.indices) {
                    for (xi in xs.indices) {
                        coroutineContext.ensureActive()
                        val tileX = xs[xi]
                        val tileY = ys[yi]
                        val tileInput = FloatArray(inputPlane * 3)
                        for (py in 0 until tileH) {
                            val sourceY = reflectTileCoordinate(tileY + py, targetH)
                            for (px in 0 until tileW) {
                                val sourceX = reflectTileCoordinate(tileX + px, targetW)
                                val pixel = argb[sourceY * targetW + sourceX]
                                val index = py * tileW + px
                                if (nchw) {
                                    tileInput[index] = ((pixel ushr 16) and 0xff) / 255f
                                    tileInput[inputPlane + index] = ((pixel ushr 8) and 0xff) / 255f
                                    tileInput[inputPlane * 2 + index] = (pixel and 0xff) / 255f
                                } else {
                                    tileInput[index * 3] = ((pixel ushr 16) and 0xff) / 255f
                                    tileInput[index * 3 + 1] = ((pixel ushr 8) and 0xff) / 255f
                                    tileInput[index * 3 + 2] = (pixel and 0xff) / 255f
                                }
                            }
                        }
                        val tensorShape = if (nchw) longArrayOf(1, 3, tileH.toLong(), tileW.toLong())
                            else longArrayOf(1, tileH.toLong(), tileW.toLong(), 3)
                        OnnxTensor.createTensor(env, java.nio.FloatBuffer.wrap(tileInput), tensorShape).use { inputTensor ->
                            session.run(mapOf(inputName to inputTensor)).use { result ->
                                val output = result.get(outputName).orElseThrow {
                                    IllegalStateException("Nomos ONNX không trả tensor output.")
                                } as? OnnxTensor ?: throw IllegalStateException("Output Nomos không phải tensor.")
                                output.use {
                                    val outputInfo = output.info as? TensorInfo
                                        ?: throw IllegalStateException("Không đọc được metadata tensor output thực tế của Nomos.")
                                    require(outputInfo.type == OnnxJavaType.FLOAT) {
                                        "Nomos ONNX yêu cầu output FLOAT32; kiểu output thực tế: ${outputInfo.type}."
                                    }
                                    val shape = outputInfo.shape
                                    require(shape.size == 4 && shape[0] == 1L) {
                                        "Output Nomos phải có batch=1; shape thực tế: ${shape.contentToString()}."
                                    }
                                    val outNchw = shape[1] == 3L
                                    val outNhwc = shape[3] == 3L
                                    require(outNchw.xor(outNhwc)) {
                                        "Không xác định duy nhất layout RGB của output Nomos: ${shape.contentToString()}."
                                    }
                                    val actualOutH = (if (outNchw) shape[2] else shape[1]).toInt()
                                    val actualOutW = (if (outNchw) shape[3] else shape[2]).toInt()
                                    require(actualOutW > 0 && actualOutH > 0) {
                                        "Nomos trả kích thước output không hợp lệ: ${actualOutW}×${actualOutH}."
                                    }
                                    require(actualOutW == outTileW && actualOutH == outTileH) {
                                        "Nomos trả tile ${actualOutW}×${actualOutH}, mong đợi ${outTileW}×${outTileH}."
                                    }
                                    val values = output.floatBuffer
                                    val leftOverlap = if (xi > 0) tileW - (tileX - xs[xi - 1]) else 0
                                    val rightOverlap = if (xi < xs.lastIndex) tileW - (xs[xi + 1] - tileX) else 0
                                    val topOverlap = if (yi > 0) tileH - (tileY - ys[yi - 1]) else 0
                                    val bottomOverlap = if (yi < ys.lastIndex) tileH - (ys[yi + 1] - tileY) else 0
                                    for (py in 0 until outTileH) {
                                        val globalY = tileY * 4 + py
                                        if (globalY >= outputH) continue
                                        var wy = 1f
                                        if (topOverlap > 0 && py < topOverlap * 4) {
                                            wy = min(wy, (py + 1f) / (topOverlap * 4 + 1f))
                                        }
                                        if (bottomOverlap > 0 && py >= outTileH - bottomOverlap * 4) {
                                            wy = min(wy, (outTileH - py).toFloat() / (bottomOverlap * 4 + 1f))
                                        }
                                        for (px in 0 until outTileW) {
                                            val globalX = tileX * 4 + px
                                            if (globalX >= outputW) continue
                                            var wx = 1f
                                            if (leftOverlap > 0 && px < leftOverlap * 4) {
                                                wx = min(wx, (px + 1f) / (leftOverlap * 4 + 1f))
                                            }
                                            if (rightOverlap > 0 && px >= outTileW - rightOverlap * 4) {
                                                wx = min(wx, (outTileW - px).toFloat() / (rightOverlap * 4 + 1f))
                                            }
                                            val weight = wx * wy
                                            val localIndex = py * outTileW + px
                                            val globalIndex = globalY * outputW + globalX
                                            val r: Float
                                            val g: Float
                                            val b: Float
                                            if (outNchw) {
                                                r = values.get(localIndex)
                                                g = values.get(outTilePlane + localIndex)
                                                b = values.get(outTilePlane * 2 + localIndex)
                                            } else {
                                                r = values.get(localIndex * 3)
                                                g = values.get(localIndex * 3 + 1)
                                                b = values.get(localIndex * 3 + 2)
                                            }
                                            require(r.isFinite() && g.isFinite() && b.isFinite()) {
                                                "Nomos tạo NaN/Infinity tại tile ${xi + 1},${yi + 1}; từ chối ghi ảnh lỗi."
                                            }
                                            val oldWeight = weightMap[globalIndex]
                                            val combinedWeight = oldWeight + weight
                                            val packed = blendedPixels[globalIndex]
                                            val oldR = ((packed ushr 20) and 0x3ff) / 1023f
                                            val oldG = ((packed ushr 10) and 0x3ff) / 1023f
                                            val oldB = (packed and 0x3ff) / 1023f
                                            val mixedR = if (oldWeight == 0f) r else (oldR * oldWeight + r * weight) / combinedWeight
                                            val mixedG = if (oldWeight == 0f) g else (oldG * oldWeight + g * weight) / combinedWeight
                                            val mixedB = if (oldWeight == 0f) b else (oldB * oldWeight + b * weight) / combinedWeight
                                            val r10 = (mixedR.coerceIn(0f, 1f) * 1023f).roundToInt().coerceIn(0, 1023)
                                            val g10 = (mixedG.coerceIn(0f, 1f) * 1023f).roundToInt().coerceIn(0, 1023)
                                            val b10 = (mixedB.coerceIn(0f, 1f) * 1023f).roundToInt().coerceIn(0, 1023)
                                            blendedPixels[globalIndex] = (r10 shl 20) or (g10 shl 10) or b10
                                            weightMap[globalIndex] = combinedWeight
                                        }
                                    }
                                }
                            }
                        }
                        completedTiles++
                        onTileProgress(completedTiles, totalTiles)
                    }
                }

                for (i in 0 until outputPixels) {
                    require(weightMap[i] > 0f) { "Tile Nomos không phủ kín ảnh đầu ra tại pixel $i." }
                    val packed = blendedPixels[i]
                    val r8 = (((packed ushr 20) and 0x3ff) * 255 + 511) / 1023
                    val g8 = (((packed ushr 10) and 0x3ff) * 255 + 511) / 1023
                    val b8 = ((packed and 0x3ff) * 255 + 511) / 1023
                    blendedPixels[i] = Color.rgb(r8, g8, b8)
                }
                val outputBitmap = Bitmap.createBitmap(outputW, outputH, Bitmap.Config.ARGB_8888)
                try {
                    outputBitmap.setPixels(blendedPixels, 0, outputW, 0, 0, outputW, outputH)
                    outputFile.outputStream().buffered().use { stream ->
                        check(outputBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                            "Không ghi được ảnh Nomos 4×."
                        }
                    }
                } finally { outputBitmap.recycle() }
            }
            } finally {
                options.close()
            }
            require(outputFile.isFile && outputFile.length() > 1024L) { "Nomos không tạo được ảnh đầu ra." }
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            EngineDiagnosticLogger.info("LocalDreamUpscaler",
                "4xNomos8kDAT ONNX CPU: original=${sourceW}x${sourceH}; model_input=${targetW}x${targetH}; " +
                    "output=${targetW * 4}x${targetH * 4}; scale=4x; elapsed=${elapsed}ms.")
            return LocalDreamUpscaleResult(
                imageFile = outputFile,
                width = targetW * 4,
                height = targetH * 4,
                durationMs = elapsed,
                backendLabel = "4xNomos8kDAT · ONNX Runtime CPU",
                originalInputWidth = sourceW,
                originalInputHeight = sourceH,
                processedInputWidth = targetW,
                processedInputHeight = targetH
            )
        } catch (error: Throwable) {
            // Also clean temporary output on native-link errors and OutOfMemoryError.
            outputFile.delete()
            throw error
        } finally { inputBitmap.recycle() }
    }

    private fun reflectTileCoordinate(index: Int, dimension: Int): Int {
        if (dimension <= 1) return 0
        val period = 2 * dimension - 2
        val folded = Math.floorMod(index, period)
        return if (folded < dimension) folded else period - folded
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

    fun ownsRunningModel(modelId: String): Boolean {
        val session = activeBackendSession ?: return false
        if (session.modelId != modelId) return false
        return when (session.connectionMode) {
            LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS ->
                embeddedProcess?.isAlive == true && pingHealthEndpoint(session.endpointPort)
            LocalDreamConnectionMode.EXTERNAL_LOCAL_DREAM_HTTP ->
                pingHealthEndpoint(session.endpointPort)
        }
    }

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
        val ditLoraRepository = if (isDit) {
            try {
                DitLoraRepository(
                    modelDir = session.modelDir,
                    sharedLoraDir = File(session.modelDir.parentFile, "shared_dit_loras/adapters")
                )
            } catch (error: Exception) {
                // Do not silently use the base checkpoint when the user enabled
                // LoRA. Inspect the per-model switch even if repository init fails.
                val enabled = DitLoraRepository.isMasterSwitchEnabled(session.modelDir)
                if (enabled) {
                    throw IllegalStateException(
                        "LoRA đang bật nhưng không thể khởi tạo thư viện adapter; dừng tạo ảnh để tránh chạy model gốc.",
                        error
                    )
                }
                EngineDiagnosticLogger.warn(
                    "DitLoRA",
                    "Không mở được kho LoRA nhưng master switch đang tắt; tiếp tục bằng model gốc: ${error.message}"
                )
                null
            }
        } else null
        // With the master switch enabled, adapter parsing/validation/load errors
        // are fatal for this request rather than silently dropping every LoRA.
        val loadedDitLoras = ditLoraRepository?.loadActive().orEmpty()
        val isMaskInpaintRequest =
            editRequest?.editMode == com.example.modelcatalog.ModelTaskCapability.INPAINT_MASK
        val omittedIncompatibleTurboLoras = if (isMaskInpaintRequest) {
            loadedDitLoras.filter { isOmniTurboAdapterUnsupportedForMask(it.fileName) }
        } else {
            emptyList()
        }
        // Keep mask generation running with the compatible base/other adapters.
        // Only the clean-reference-only Turbo adapter is omitted from this one
        // request; persisted user selections remain untouched.
        val activeDitLoras = if (isMaskInpaintRequest) {
            loadedDitLoras.filterNot { isOmniTurboAdapterUnsupportedForMask(it.fileName) }
        } else {
            loadedDitLoras
        }
        if (omittedIncompatibleTurboLoras.isNotEmpty()) {
            EngineDiagnosticLogger.warn(
                "ImageEditRouting",
                "INPAINT_MASK: temporarily omitted clean-reference-only Omni Turbo adapter(s) " +
                    omittedIncompatibleTurboLoras.joinToString { it.fileName } +
                    "; compatible LoRAs retained; saved switches unchanged."
            )
        }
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
            DitLoraIdentity.canonicalFileName("chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors") in activeDitLoraNames
        val hasOmniTurbo4 = supportsChatRLabsOmniTurbo &&
            DitLoraIdentity.canonicalFileName("chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors") in activeDitLoraNames
        val hasOmniBaseLora = request.model.id in setOf(
            "qwen_image_2_1", "qwen_image_2_1_uncensored_gguf"
        ) && DitLoraIdentity.canonicalFileName(DitLoraIdentity.OMNI_V02_BASE) in activeDitLoraNames
        val isRawQwenBase = request.model.id == "qwen_image_2_1"
        val hasOmniV01BaseLora = isRawQwenBase &&
            DitLoraIdentity.canonicalFileName(DitLoraIdentity.OMNI_V01_BASE) in activeDitLoraNames
        val hasOmniV01Turbo8 = isRawQwenBase &&
            DitLoraIdentity.canonicalFileName(DitLoraIdentity.OMNI_V01_TURBO_8) in activeDitLoraNames
        val hasOmniV01Turbo4 = isRawQwenBase &&
            DitLoraIdentity.canonicalFileName(DitLoraIdentity.OMNI_V01_TURBO_4) in activeDitLoraNames
        val recipe = resolveDitSamplingRecipe(
            modelId = request.model.id,
            requestedSteps = request.steps,
            requestedCfg = request.guidanceScale,
            requestedSampler = request.sampler,
            hasOmniTurbo8 = hasOmniTurbo8,
            hasOmniTurbo4 = hasOmniTurbo4,
            hasOmniBaseLora = hasOmniBaseLora,
            hasF23gLora = hasF23gLora,
            hasOmniV01BaseLora = hasOmniV01BaseLora,
            hasOmniV01Turbo8 = hasOmniV01Turbo8,
            hasOmniV01Turbo4 = hasOmniV01Turbo4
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
                "omni_v01_base=$hasOmniV01BaseLora; omni_v01_turbo8=$hasOmniV01Turbo8; omni_v01_turbo4=$hasOmniV01Turbo4; " +
                "omni_v02_base=$hasOmniBaseLora; omni_v02_turbo8=$hasOmniTurbo8; omni_v02_turbo4=$hasOmniTurbo4; f23g=$hasF23gLora"
        )
        val effectiveNegativePrompt = when {
            (isNewQwenUncensoredModel || hasOmniBaseLora || hasOmniV01BaseLora) &&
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
            if (editRequest.inpaintMaskNormalizedRect == null && editRequest.inpaintMaskStrokes.isEmpty()) {
                throw IllegalArgumentException("Inpaint cần vẽ vùng mask hoặc chọn vùng chữ nhật.")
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
            if (request.model.localDreamBackendType in setOf("sdxl", "sdxlmnn")) {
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
                val masterEnabled = ditLoraRepository?.isUseLoraEnabled() == true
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
                val hasMask = maskRect != null || editRequest.inpaintMaskStrokes.isNotEmpty()
                val nativeDitReferenceModel =
                    isDit && request.model.localDreamBackendType in setOf("klein", "qwen21")
                val nativeDitMaskModel =
                    isDit && request.model.localDreamBackendType in setOf("klein", "qwen21")
                if (hasMask && isDit && !nativeDitMaskModel) {
                    throw IllegalArgumentException(
                        "Mask Inpaint chưa được xác nhận cho DiT model ${request.model.displayName}; không gửi yêu cầu chỉnh sửa thiếu mask."
                    )
                }
                val useNativeReferenceConditioning = nativeDitReferenceModel &&
                    shouldSendNativeReferenceImages(request.model.localDreamBackendType, editRequest.editMode)
                val sendInitImageAlongsideReferences = useNativeReferenceConditioning &&
                    shouldSendInitImageAlongsideNativeReferences(request.model.localDreamBackendType, editRequest.editMode)
                EngineDiagnosticLogger.info(
                    "ImageEditRouting",
                    "model=${request.model.id}; mode=${editRequest.editMode}; " +
                        "contract=${if (useNativeReferenceConditioning) "native_reference" else "init_image"}; " +
                        "references=${refs.size}; mask=$hasMask; strokes=${editRequest.inpaintMaskStrokes.size}; " +
                        "init_image=${!useNativeReferenceConditioning || sendInitImageAlongsideReferences}; " +
                        "strength=${if (!useNativeReferenceConditioning || sendInitImageAlongsideReferences) editRequest.editStrength.coerceIn(0.05f, 0.99f) else "n/a"}"
                )
                if (useNativeReferenceConditioning) {
                    // Preserve each source's native aspect ratio for Qwen's vision +
                    // VAE reference conditioning. Ordinary Qwen IMAGE_TO_IMAGE and
                    // MULTI_REFERENCE must not be duplicated as legacy init_image;
                    // only Qwen INPAINT_MASK needs init_image alongside its mask.
                    if (editRequest.editMode == ModelTaskCapability.IMAGE_TO_IMAGE && refs.size != 1) {
                        throw IllegalArgumentException("Qwen Img2Img cần đúng một ảnh gốc; dùng Kết hợp đa ảnh cho nhiều ảnh tham chiếu.")
                    }
                    val encodedRefs = org.json.JSONArray()
                    refs.forEach { path ->
                        val bmp = BitmapFactory.decodeFile(path)
                            ?: throw IllegalArgumentException("Không đọc được ảnh tham khảo ${File(path).name}")
                        try { encodedRefs.put(bitmapToPngBase64(bmp)) } finally { bmp.recycle() }
                    }
                    put("reference_images", encodedRefs)
                    if (sendInitImageAlongsideReferences) {
                        if (refs.size != 1) throw IllegalArgumentException("Qwen Inpaint Mask cần đúng một ảnh gốc.")
                        val refBmp = BitmapFactory.decodeFile(refs.single())
                            ?: throw IllegalArgumentException("Không đọc được ảnh gốc.")
                        val initCanvas = centerCropBitmap(refBmp, width, height)
                        try {
                            put("image", bitmapToPngBase64(initCanvas))
                            put("denoise_strength", editRequest.editStrength.coerceIn(0.05f, 0.99f).toDouble())
                            if (hasMask) {
                                val maskBmp = renderOutputInpaintMask(
                                    sourceWidth = refBmp.width,
                                    sourceHeight = refBmp.height,
                                    targetWidth = width,
                                    targetHeight = height,
                                    editRequest = editRequest
                                )
                                try { put("mask", bitmapToPngBase64(maskBmp)) } finally { maskBmp.recycle() }
                            }
                        } finally {
                            initCanvas.recycle()
                            refBmp.recycle()
                        }
                    }
                } else {
                    if (refs.size != 1) throw IllegalArgumentException(
                        "Chế độ ảnh gốc/Mask chỉ nhận đúng một ảnh; hiện có ${refs.size} ảnh. Hãy bỏ bớt ảnh hoặc tắt mask."
                    )
                    val refPath = refs.single()
                    // The source may have a different size/aspect ratio from the selected
                    // output. The backend resizes/crops it to the requested canvas; the
                    // strict compositor below applies the same output dimensions.
                    val refBmp = BitmapFactory.decodeFile(refPath)
                        ?: throw IllegalArgumentException("Không đọc được ảnh tham chiếu đã chọn.")
                    val initCanvas = centerCropBitmap(refBmp, width, height)
                    try {
                        // Encode the exact target canvas used by the post-inference pixel
                        // compositor. The mask follows the same source-to-output transform.
                        put("image", bitmapToPngBase64(initCanvas))
                        put("denoise_strength", editRequest.editStrength.coerceIn(0.05f, 0.99f).toDouble())
                        if (hasMask) {
                            val maskBmp = renderOutputInpaintMask(
                                sourceWidth = refBmp.width,
                                sourceHeight = refBmp.height,
                                targetWidth = width,
                                targetHeight = height,
                                editRequest = editRequest
                            )
                            try { put("mask", bitmapToPngBase64(maskBmp)) } finally { maskBmp.recycle() }
                        }
                    } finally {
                        initCanvas.recycle()
                        refBmp.recycle()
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
                stageName = "Quá trình tạo ảnh đang tiến hành Step0/${totalSteps}",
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
        var httpStatus = -1
        try {
            val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)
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
            var sseLinesRead = 0
            var sseDataEventsRead = 0
            var sseLastLineElapsedMs = 0L
            generationStage = "đang nhận luồng SSE và chờ sự kiện complete"
            EngineDiagnosticLogger.info("LocalDreamHTTP", "Đã kết nối SSE; đang chờ tiến trình sinh ảnh và VAE decode.")

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    val line = try {
                        reader.readLine()
                    } catch (e: java.io.EOFException) {
                        val processAlive = embeddedProcess?.isAlive
                        val exitCode = embeddedProcessExitCode()
                        val activeLoras = loraSnapshot.joinToString { it.fileName + "@" + it.strength }
                            .ifBlank { "none" }
                        val nativeTail = EngineDiagnosticLogger.getRecentLogs(150)
                            .asReversed()
                            .filter { it.tag == "sd_core" }
                            .takeLast(10)
                            .joinToString(" || ") { it.message.replace('\n', ' ').take(180) }
                            .ifBlank { "no sd_core lines captured for this process" }
                        val detail = "HTTP chunked/SSE stream ended unexpectedly while reading a line; " +
                            "http=${httpStatus}; model=${request.model.id}; stage=${generationStage}; " +
                            "last_event=${lastSseEvent}; lines=${sseLinesRead}; data_events=${sseDataEventsRead}; " +
                            "last_line_elapsed_ms=${sseLastLineElapsedMs}; " +
                            "native_process_alive=${processAlive}; native_exit_code=${exitCode ?: "unknown"}; " +
                            "active_loras=${activeLoras}; native_tail=${nativeTail}"
                        EngineDiagnosticLogger.error("LocalDreamTransport", detail)
                        throw java.io.EOFException(detail).also { it.initCause(e) }
                    } ?: break
                    sseLinesRead++
                    sseLastLineElapsedMs = SystemClock.elapsedRealtime() - startWallClockMs
                    coroutineContext.ensureActive()
                    if (cancelFlag.get()) {
                        conn.disconnect()
                        throw kotlinx.coroutines.CancellationException("Đã hủy tác vụ tạo ảnh trên Local Dream Backend.")
                    }

                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    sseDataEventsRead++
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
                                    stageName = "Quá trình tạo ảnh đang tiến hành Step$step/$total",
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
                val original = BitmapFactory.decodeFile(editRequest.referenceImagePaths.singleOrNull()
                    ?: throw IllegalArgumentException("Inpaint bảo toàn pixel cần đúng một ảnh gốc."))
                    ?: throw IllegalArgumentException("Không đọc được ảnh gốc để giữ nguyên vùng không chỉnh sửa.")
                try {
                    // Use exactly the same center-crop transform and rasterized brush mask
                    // that were encoded in the backend request. White = generated pixels;
                    // black = source pixels, including freehand strokes and eraser holes.
                    val outWidth = returnedBitmap.width
                    val outHeight = returnedBitmap.height
                    // First reproduce the request canvas, then the backend's optional
                    // centered aspect crop (e.g. SDXL fixed-square graph output).
                    val requestSourceCanvas = centerCropBitmap(original, request.width, request.height)
                    val sourceCanvasCandidate = if (requestSourceCanvas.width == outWidth &&
                        requestSourceCanvas.height == outHeight
                    ) requestSourceCanvas else centerCropBitmap(requestSourceCanvas, outWidth, outHeight).also {
                        requestSourceCanvas.recycle()
                    }
                    // centerCropBitmap may return an immutable bitmap when dimensions
                    // already match. Pixel-preserving compositing writes rows into this
                    // canvas, so explicitly obtain a mutable ARGB_8888 copy first.
                    val sourceCanvas = if (sourceCanvasCandidate.isMutable) {
                        sourceCanvasCandidate
                    } else {
                        sourceCanvasCandidate.copy(Bitmap.Config.ARGB_8888, true)?.also {
                            sourceCanvasCandidate.recycle()
                        } ?: throw IllegalStateException("Không tạo được bitmap mutable để bảo toàn pixel inpaint.")
                    }
                    val requestMask = renderOutputInpaintMask(
                        sourceWidth = original.width,
                        sourceHeight = original.height,
                        targetWidth = request.width,
                        targetHeight = request.height,
                        editRequest = editRequest
                    )
                    val outputMask = if (requestMask.width == outWidth &&
                        requestMask.height == outHeight
                    ) requestMask else centerCropBitmap(requestMask, outWidth, outHeight).also {
                        requestMask.recycle()
                    }
                    try {
                        val sourceRow = IntArray(outWidth)
                        val generatedRow = IntArray(outWidth)
                        val maskRow = IntArray(outWidth)
                        for (y in 0 until outHeight) {
                            sourceCanvas.getPixels(sourceRow, 0, outWidth, 0, y, outWidth, 1)
                            returnedBitmap.getPixels(generatedRow, 0, outWidth, 0, y, outWidth, 1)
                            outputMask.getPixels(maskRow, 0, outWidth, 0, y, outWidth, 1)
                            StrictMaskPolicy.compositeMaskRow(sourceRow, generatedRow, maskRow)
                            sourceCanvas.setPixels(sourceRow, 0, outWidth, 0, y, outWidth, 1)
                        }
                        EngineDiagnosticLogger.info(
                            "StrictInpaint",
                            "Applied exact rendered mask; white pixels generated, black pixels copied from source at " +
                                "${outWidth}x${outHeight}; model=${request.model.id}"
                        )
                        sourceCanvas
                    } catch (error: Throwable) {
                        sourceCanvas.recycle()
                        throw error
                    } finally {
                        outputMask.recycle()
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

            // Commit the verified full-resolution PNG immediately. From this point
            // onward no thumbnail, LoRA report, telemetry, progress callback, or socket
            // cleanup failure may turn the completed image into a failed generation.
            val committedElapsedMs = (SystemClock.elapsedRealtime() - startWallClockMs).coerceAtLeast(1L)
            val committedDiagnostic = "SOURCE=LOCAL_DREAM_BACKEND | Model=${request.model.id} | " +
                "Backend=${session.activeBackend.displayName} | Res=${outWidth}x${outHeight} | " +
                "Seed=${finalSeed} | ArtifactPersisted=true"
            persistedOutput = GenerationOutput(
                imageFile = imageFile,
                thumbnailFile = imageFile,
                width = outWidth,
                height = outHeight,
                seed = finalSeed,
                stepsExecuted = finalStepsExecuted,
                guidanceScale = cfgScale,
                sampler = sampleMethod,
                backendUsed = session.activeBackend,
                durationMs = committedElapsedMs,
                estimatedMemoryMb = request.model.minRamMb,
                engineDiagnosticLog = committedDiagnostic
            )
            hasPassedGenerationSmokeTest = true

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
                // Bitmap release is cleanup only; it cannot revoke the committed PNG.
                runCatching { resultBitmap.recycle() }
            }
            // Upgrade the preview reference only after the thumbnail is fully written.
            // The full-resolution PNG remains the fallback under every failure mode.
            persistedOutput = persistedOutput?.copy(
                thumbnailFile = if (thumbnailReady) thumbFile else imageFile
            )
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
            val adaptersWithoutRuntimeApplication = loraSnapshot.filterNot { lora ->
                hasSufficientNativeLoraEvidence(lora.fileName, nativeLoraReports[lora.fileName])
            }
            // LoRA diagnostics must never invalidate an image that the backend has
            // already generated, decoded, saved, and verified. A missing/partial
            // native counter is an adapter warning, not an image-generation failure.
            // Keep the original PNG and thumbnail; report the exact adapter evidence
            // so the user can distinguish full, partial, and unknown application.
            val loraWarning = adaptersWithoutRuntimeApplication
                .takeIf { it.isNotEmpty() }
                ?.joinToString { adapter ->
                    val stats = nativeLoraReports[adapter.fileName]
                    if (stats == null) {
                        "${adapter.fileName} (native evidence unavailable)"
                    } else {
                        "${adapter.fileName} (applied=${stats.appliedTensorCount}/${stats.runtimeExpectedTensorCount}, " +
                            "unmatched=${stats.unmatchedTensorCount}, skipped=${stats.skippedTensorCount})"
                    }
                }
            if (loraWarning != null) {
                EngineDiagnosticLogger.warn(
                    "DitLoRA",
                    "Ảnh vẫn được giữ vì inference đã hoàn tất; LoRA cần kiểm tra thêm: $loraWarning"
                )
            }
            persistNativeLoraRuntimeReport(
                modelDir = session.modelDir,
                modelId = request.model.id,
                backendType = session.backendTypeFlag,
                mode = if (editRequest == null) "text_to_image" else editRequest.editMode.name.lowercase(),
                outcome = if (loraWarning == null) "success" else "success_with_lora_warning",
                failureStage = null,
                errorMessage = loraWarning,
                masterEnabled = loraMasterEnabled,
                adapters = loraSnapshot,
                reports = nativeLoraReports
            )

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
                    stageName = "Đã hoàn tất tạo ảnh",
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
                estimatedMemoryMb = request.model.minRamMb,
                engineDiagnosticLog = diagLog
            )
        } catch (error: Throwable) {
            // If the PNG was already committed, even cancellation or a post-save
            // runtime failure must return that image. Before commit, preserve errors.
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
                // Logging is best-effort too; it must never override the image return.
                runCatching { EngineDiagnosticLogger.warn("LocalDreamHTTP", detail) }
                hasPassedGenerationSmokeTest = true
                committed.copy(
                    durationMs = (SystemClock.elapsedRealtime() - startWallClockMs).coerceAtLeast(1L),
                    engineDiagnosticLog = committed.engineDiagnosticLog + " | POST_SAVE_WARNING=${error.javaClass.simpleName}"
                )
            } else {
                if (loraSnapshot.isNotEmpty()) {
                    val evidence = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(diagnosticEvidenceCursor)
                    val evidenceSummary = evidence.takeLast(12).joinToString(" || ") { it.message.take(280) }
                        .ifBlank { "no native LoRA tensor evidence" }
                    val failureReports = loraSnapshot.associate { lora ->
                        lora.fileName to parseNativeLoraTensorStats(evidence, lora.fileName)
                    }
                    persistNativeLoraRuntimeReport(
                        modelDir = session.modelDir,
                        modelId = request.model.id,
                        backendType = session.backendTypeFlag,
                        mode = if (editRequest == null) "text_to_image" else editRequest.editMode.name.lowercase(),
                        outcome = "failed",
                        failureStage = generationStage,
                        errorMessage = error.message ?: error.javaClass.simpleName,
                        masterEnabled = loraMasterEnabled,
                        adapters = loraSnapshot,
                        reports = failureReports
                    )
                    EngineDiagnosticLogger.error(
                        "DitLoRA",
                        "generation_failed; model=${request.model.id}; active=${loraSnapshot.joinToString { it.fileName + "@" + it.strength }}; " +
                            "native_evidence_count=${evidence.size}; evidence=$evidenceSummary; error=${error.message}"
                    )
                }
                throw error
            }
        } finally {
            // Socket cleanup is not allowed to override a committed image result.
            runCatching { conn.disconnect() }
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

    /**
     * Render mask strokes in the source-image coordinate space first, then apply the
     * same resize/center-crop as the init image. This keeps painted/erased pixels aligned
     * even when the selected output aspect ratio differs from the reference image.
     */
    private fun renderOutputInpaintMask(
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        editRequest: ImageEditRequest
    ): Bitmap {
        val sourceMask = InpaintMaskRenderer.render(
            width = sourceWidth,
            height = sourceHeight,
            strokes = editRequest.inpaintMaskStrokes,
            fallbackRect = editRequest.inpaintMaskNormalizedRect ?: RectF(0.25f, 0.25f, 0.75f, 0.75f)
        )
        return try {
            centerCropBitmap(sourceMask, targetWidth, targetHeight)
        } finally {
            sourceMask.recycle()
        }
    }

    /**
     * Resizes with center-crop to the user-selected output canvas without stretching
     * the reference image. The same normalized mask coordinates then address this canvas.
     */
    private fun centerCropBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        require(targetWidth > 0 && targetHeight > 0)
        if (source.width == targetWidth && source.height == targetHeight) return source.copy(
            Bitmap.Config.ARGB_8888,
            false
        )
        val scale = maxOf(
            targetWidth.toFloat() / source.width.toFloat(),
            targetHeight.toFloat() / source.height.toFloat()
        )
        val scaledWidth = kotlin.math.ceil(source.width * scale).toInt().coerceAtLeast(targetWidth)
        val scaledHeight = kotlin.math.ceil(source.height * scale).toInt().coerceAtLeast(targetHeight)
        val scaled = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        return try {
            val left = (scaledWidth - targetWidth) / 2
            val top = (scaledHeight - targetHeight) / 2
            Bitmap.createBitmap(scaled, left, top, targetWidth, targetHeight).also {
                if (it !== scaled) scaled.recycle()
            }
        } catch (error: Throwable) {
            if (!scaled.isRecycled) scaled.recycle()
            throw error
        }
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
