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
import android.app.ActivityManager
import com.example.modelcatalog.ModelArchitectureFamily
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.ComputeBackend
import com.example.modelcatalog.CustomCheckpoints
import com.example.modelcatalog.HardwareProfile
import com.example.modelcatalog.ModelTaskCapability
import com.example.modelcatalog.GenerationResolutionPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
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
 * Keep Turbo during masked edits by compositing the painted region after
 * clean-reference inference. The native masked init-image route is separate.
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

internal fun usesOutputMaskOnly(
    backendType: String, editMode: ModelTaskCapability, omniTurbo: Boolean = false
): Boolean = editMode == ModelTaskCapability.INPAINT_MASK &&
    (backendType == "flux3klein" || (backendType == "qwen21" && omniTurbo))

// Estimate for the initial UI frame. The native sampler can shorten the schedule.
internal fun expectedNativeSamplingStepCount(requestedSteps: Int, denoiseStrength: Float?): Int {
    require(requestedSteps > 0) { "Số bước sampling phải lớn hơn 0." }
    val strength = denoiseStrength?.takeIf { it.isFinite() } ?: 1.0f
    if (strength >= 1.0f) return requestedSteps
    // Matches stable-diffusion.cpp: t_enc = int(steps * strength), then t_enc + 1.
    return ((requestedSteps * strength).toInt() + 1).coerceIn(1, requestedSteps)
}

internal class SamplingProgress(expectedTotalSteps: Int) {
    var step = 0
        private set
    var total = expectedTotalSteps
        private set
    val fraction get() = (step.toFloat() / total).coerceAtMost(0.99f)

    init {
        require(expectedTotalSteps > 0) { "Số bước sampling dự kiến phải lớn hơn 0." }
    }

    fun accept(current: Int, count: Int, fromSampler: Boolean = false): Boolean {
        if (current !in 1..count || current <= step) return false
        if (step == 0 && fromSampler) {
            // Only a positive sampler event can replace the estimate. VAE
            // and weight-loading heartbeats never carry a new positive step.
            total = count
        } else if (count != total || (step == 0 && current != 1)) return false
        step = current
        return true
    }
}

private val nativeAddressFrame = Regex("""^\s*\d+:\s*0x[0-9a-fA-F]+\s*$""")

internal fun nativeFailureContext(messages: List<String>): String =
    messages.filterNot { nativeAddressFrame.matches(it) }
        .takeLast(8).joinToString(" || ") { it.replace('\n', ' ').take(400) }
        .ifBlank { "no sd_core diagnostics captured" }

/**
 * Select the native clean-reference input contract by model and task.
 * Qwen Image 2.1 ordinary editing uses clean reference pixels for Qwen3-VL
 * and VAE conditioning, then samples from a fresh latent. Sending an additional
 * legacy init_image for IMAGE_TO_IMAGE activates denoise-strength truncation
 * and changes that model's native edit recipe. INPAINT_MASK is the explicit
 * exception because its mask path also requires an init image.
 * Klein uses clean references without a prior center crop, except for masked edits.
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
    "klein" -> editMode == ModelTaskCapability.MULTI_REFERENCE || editMode == ModelTaskCapability.IMAGE_TO_IMAGE
    "flux3klein" -> editMode in setOf(
        ModelTaskCapability.IMAGE_TO_IMAGE,
        ModelTaskCapability.MULTI_REFERENCE
    )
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

    fun nativeTailSince(timestampMs: Long): String = nativeFailureContext(
        getRecentLogs(150).asReversed().filter { it.timestampMs >= timestampMs && it.tag == "sd_core" }.map { it.message }
    )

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

    @Synchronized
    fun clear() {
        logs.clear()
        nativeLoraEvidence.clear()
    }

    @Synchronized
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
 * Native handoff is not evidence of successful application. A partial match can
 * change an image while silently dropping important adapter layers, so every
 * adapter must have complete runtime coverage and no unmatched/skipped tensors
 * before the UI may describe its tensor application as successful.
 *
 * This is still not visual verification: a fixed-seed OFF / zero-strength /
 * nonzero-strength comparison and human review are separate release gates.
 */
internal fun hasSufficientNativeLoraEvidence(
    fileName: String,
    stats: NativeLoraTensorStats?
): Boolean {
    if (fileName.isBlank() || stats == null) return false
    return stats.fullyApplied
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
    reports: Map<String, NativeLoraTensorStats?>,
    skippedBeforeSend: Map<String, String> = emptyMap(),
    submitted: Boolean = true
) {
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
        put("skipped_before_send", JSONObject(skippedBeforeSend))
        put("adapters", org.json.JSONArray().apply {
            adapters.forEach { adapter ->
                val stats = reports[adapter.fileName]
                put(JSONObject().apply {
                    put("file", adapter.fileName)
                    put("strength", adapter.strength.toDouble())
                    put("sent_to_backend", submitted)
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
) {
    // Session lifetime bounds the tensor index. Settings and active tensors
    // are still checked on each request, and the index tracks file stamps.
    internal val adapterRepository by lazy { DitLoraRepository(modelDir) }
}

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

    // Companion Local Dream defaults to 8081. Tests and custom local setups may
    // override backendPort; when they do, reuse that explicit loopback port.
    private val externalLocalDreamPort: Int
        get() = if (backendPort != 18082) backendPort else 8081

    @Volatile
    var hasPassedGenerationSmokeTest: Boolean = false
        private set

    private var embeddedProcess: Process? = null
    @Volatile private var activeBackendSession: ActiveLocalDreamBackendSession? = null

    // Keep the private upscale server and its selected QNN graph warm between
    // upscale operations. EngineOrchestrator shuts it down before the next model
    // load so the resident context cannot compete with diffusion on the HTP.
    private var dedicatedUpscalerProcess: Process? = null
    private var dedicatedUpscalerRuntimeKey: String? = null
    private var cachedUpscalerPortForGenerationSession: Int? = null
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
        if (CustomCheckpoints.requiresHtp(model.id) &&
            (selectedBackend != ComputeBackend.QNN_HTP_NPU || model.localDreamBackendType != CustomCheckpoints.HTP_CHECKPOINT)) {
            return@withContext Result.failure(IllegalStateException("Model này chỉ hỗ trợ Hexagon NPU."))
        }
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
            val requiresDit = model.localDreamBackendType in setOf("zimage", "klein", "flux3klein", "qwen21", "krea2turbo", "custom", "customcpu", CustomCheckpoints.HTP_CHECKPOINT)
            val requiresQnn = selectedBackend == ComputeBackend.QNN_HTP_NPU || (requiresDit && model.localDreamBackendType != "customcpu")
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
            if (requiresDit && !model.localDreamBackendType.startsWith("custom") && ditTransformerSpec == null) {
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
                cmd += listOf("--lib_dir", nativeLibDirPath)
                if (requiresQnn) cmd += listOf("--qnn_lib_dir", libDir.absolutePath)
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
                if (model.localDreamBackendType == "customcpu" &&
                    model.architectureFamily == ModelArchitectureFamily.SDXL
                ) {
                    // Pass a per-process budget, never a global setting shared with DiT.
                    val budget = runCatching {
                        val manager = appContext?.getSystemService(ActivityManager::class.java)
                            ?: return@runCatching 0L
                        val info = ActivityManager.MemoryInfo()
                        manager.getMemoryInfo(info)
                        val reserve = maxOf(info.threshold, 1536L * 1024 * 1024)
                        if (info.lowMemory) 0L else (info.availMem - reserve).coerceAtLeast(0L)
                    }.getOrDefault(0L)
                    env["MYAI_SDXL_CPU_BUDGET"] = budget.toString()
                }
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
        onProgress: (Int) -> Unit = {}
    ): LocalDreamUpscaleResult = withContext(Dispatchers.IO) {
        require(sourceFile.isFile) { "Không tìm thấy ảnh cần upscale." }
        require(modelFile.isFile && modelFile.length() > 1024L) { "Model upscale chưa được cài đặt hợp lệ." }
        val photo = photoUpscalers.firstOrNull { it.file == modelFile.name }
        require(photo != null || modelFile.extension.equals("bin", ignoreCase = true) ||
            modelFile.extension.equals("dlc", ignoreCase = true) ||
            modelFile.extension.equals("mnn", ignoreCase = true)) {
            "Model upscale phải là QNN .bin/.dlc hoặc MNN .mnn đã biên dịch."
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Không đọc được ảnh đầu vào." }

        // Preserve the exact source dimensions. The native pipeline tiles the image;
        // it must not downsample AI-generated output to fit an arbitrary pixel budget.
        val bitmap = BitmapFactory.decodeFile(sourceFile.absolutePath,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
            ?: throw IllegalArgumentException("Không đọc được ảnh đầu vào.")

        try {
            if (photo != null) return@withContext PhotoUpscaleRuntime.run(
                requireNotNull(appContext), bitmap, modelFile, photo, outputImagesDir, onProgress
            )
            val width = bitmap.width
            val height = bitmap.height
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
            if (modelFile.extension.equals("dlc", ignoreCase = true)) {
                val context = appContext
                    ?: throw IllegalStateException("Không có Android context để chuẩn bị QNN DLC runtime.")
                val runtimeDir = File(context.filesDir, "runtime_libs")
                val prepareLibrary = File(runtimeDir, "libQnnHtpPrepare.so")
                require(prepareLibrary.isFile && prepareLibrary.length() > 0L) {
                    "Thiếu libQnnHtpPrepare.so trong QNN runtime. Model Real-ESRGAN DLC không thể được compose trên Hexagon NPU."
                }
            }
            if (useOwnedGenerationBackend) cachedUpscalerPortForGenerationSession = port
            val startTime = SystemClock.elapsedRealtime()
            val outputFile = File(outputImagesDir, "upscaled_${System.currentTimeMillis()}_${System.nanoTime()}.jpg")
            var conn: HttpURLConnection? = null
            var progressPollingJob: Job? = null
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
                    // Cache the QNN graph only in the dedicated upscale process.
                    // A generation process borrows HTP for one request and must
                    // release the temporary upscale context before diffusion resumes.
                    setRequestProperty("X-Upscaler-Cache", "true")
                    setRequestProperty("X-Use-OpenCL", "false")
                    setFixedLengthStreamingMode(rgb.size)
                }
                conn.outputStream.use { output ->
                    output.write(rgb)
                    output.flush()
                }

                // Poll real native tile counters while the POST waits for its image response.
                progressPollingJob = CoroutineScope(coroutineContext).launch(Dispatchers.IO) {
                    while (true) {
                        var progressConnection: HttpURLConnection? = null
                        try {
                            progressConnection = (URL("http://127.0.0.1:$port/upscale_progress")
                                .openConnection() as HttpURLConnection).apply {
                                requestMethod = "GET"
                                connectTimeout = 1200
                                readTimeout = 1500
                            }
                            if (progressConnection.responseCode in 200..299) {
                                val status = progressConnection.inputStream.bufferedReader().use {
                                    JSONObject(it.readText())
                                }
                                val completed = status.optInt("completed_tiles", 0)
                                val total = status.optInt("total_tiles", 0)
                                if (total > 0) {
                                    onProgress(((completed * 95f) / total).roundToInt().coerceIn(0, 95))
                                }
                            }
                        } catch (_: Exception) {
                            // The actual POST result remains authoritative; polling is diagnostic UI only.
                        } finally {
                            progressConnection?.disconnect()
                        }
                        delay(250)
                    }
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
                    "Upscaler không tạo được ảnh kết quả 4× hợp lệ."
                }
                val nativeElapsed = conn.getHeaderField("X-Duration-Ms")?.toLongOrNull()
                    ?: (SystemClock.elapsedRealtime() - startTime)
                val finalWidth = width * 4
                val finalHeight = height * 4
                progressPollingJob?.cancelAndJoin()
                progressPollingJob = null
                onProgress(100)
                val elapsed = SystemClock.elapsedRealtime() - startTime
                EngineDiagnosticLogger.info(
                    "LocalDreamUpscaler",
                    "Native AI 4×: ${width}x${height} -> ${finalWidth}x${finalHeight}; native=${nativeElapsed}ms total=${elapsed}ms."
                )
                LocalDreamUpscaleResult(
                    imageFile = outputFile,
                    width = finalWidth,
                    height = finalHeight,
                    durationMs = elapsed,
                    backendLabel = (if (modelFile.extension.equals("mnn", true)) "Local Dream MNN" else "Local Dream QNN / Hexagon NPU") +
                        " · native AI 4×"
                )
            } catch (error: Exception) {
                outputFile.delete()
                throw error
            } finally {
                progressPollingJob?.cancelAndJoin()
                conn?.disconnect()
                // Deliberately keep the dedicated process alive and warm. Its native
                // QNN context is cached by model path; model loading is paid once per
                // selected model instead of before every upscale.
            }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun startDedicatedUpscalerBackend(modelFile: File): Int {
        val isMnnModel = modelFile.extension.equals("mnn", ignoreCase = true)
        if (!isMnnModel && dedicatedUpscalerProcess?.isAlive == true &&
            dedicatedUpscalerRuntimeKey?.startsWith("qnn:") == true &&
            pingBasicHealthEndpoint(dedicatedUpscalerPort)
        ) return dedicatedUpscalerPort
        val nativeDir = nativeLibDirPath?.let(::File)
            ?: throw IllegalStateException("Thiếu đường dẫn thư viện native của My AI.")
        val libDir = if (isMnnModel) {
            runtimeLibsDir ?: nativeDir
        } else {
            val app = appContext ?: throw IllegalStateException("Không có Android context để cài QNN runtime.")
            LocalDreamRuntimeInstaller.prepare(app, requiresQnn = true, requiresDit = false)
        }
        val runtimeKey = (if (isMnnModel) "mnn:" else "qnn:") + libDir.canonicalPath
        val existing = dedicatedUpscalerProcess
        if (existing?.isAlive == true && dedicatedUpscalerRuntimeKey == runtimeKey &&
            pingBasicHealthEndpoint(dedicatedUpscalerPort)
        ) {
            return dedicatedUpscalerPort
        }
        stopDedicatedUpscalerBackend()

        if (isPortListening(dedicatedUpscalerPort)) {
            throw IllegalStateException(
                "Cổng upscale $dedicatedUpscalerPort đang được tiến trình khác sử dụng. My AI không kết nối tiến trình không thuộc ứng dụng."
            )
        }
        val nativeExec = File(nativeDir, "libstable_diffusion_core.so")
        if (!nativeExec.isFile || !nativeExec.canExecute()) {
            throw IllegalStateException("Thiếu native core có quyền thực thi: ${nativeExec.absolutePath}. Cần build APK có libstable_diffusion_core.so.")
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
        dedicatedUpscalerRuntimeKey = runtimeKey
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

    /** Releases the private upscale process before loading a diffusion model. */
    suspend fun releaseDedicatedUpscalerRuntime() = withContext(Dispatchers.IO) {
        stopDedicatedUpscalerBackend()
    }

    /** Warm an already-downloaded QNN model without starting an image operation. */
    suspend fun prepareUpscalerModel(modelFile: File): Boolean = withContext(Dispatchers.IO) {
        require(modelFile.isFile && modelFile.length() > 1024L) {
            "Model upscale chưa được cài đặt hợp lệ."
        }
        if (photoUpscalers.any { it.file == modelFile.name } ||
            modelFile.extension.equals("mnn", ignoreCase = true)) return@withContext false
        val ownedQnnSession = activeBackendSession?.activeBackend == ComputeBackend.QNN_HTP_NPU &&
            embeddedProcess?.isAlive == true && isPortListening(backendPort)
        val port = if (ownedQnnSession) backendPort else startDedicatedUpscalerBackend(modelFile)
        if (ownedQnnSession) cachedUpscalerPortForGenerationSession = port
        val connection = (URL("http://127.0.0.1:$port/upscale/prepare").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 5_000
            connection.readTimeout = 6 * 60_000
            connection.setRequestProperty("X-Upscaler-Path", modelFile.absolutePath)
            connection.setRequestProperty("X-Upscaler-Cache", "true")
            connection.outputStream.use { it.flush() }
            val code = connection.responseCode
            if (code !in 200..299) {
                val details = runCatching {
                    (connection.errorStream ?: connection.inputStream).bufferedReader().use { it.readText() }
                }.getOrDefault("Không có chi tiết lỗi.")
                throw IllegalStateException("Không thể khởi tạo model upscale (HTTP $code): ${details.take(300)}")
            }
            val response = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            response.optBoolean("prepared", false)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun releaseCachedUpscalerFromGenerationSession(
        session: ActiveLocalDreamBackendSession
    ) {
        val cachedPort = cachedUpscalerPortForGenerationSession ?: return
        if (cachedPort != session.endpointPort) {
            cachedUpscalerPortForGenerationSession = null
            return
        }
        val connection = runCatching {
            (URL("http://127.0.0.1:$cachedPort/upscale/release").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 1_500
                readTimeout = 2_500
            }
        }.getOrNull()
        try {
            connection?.outputStream?.use { it.flush() }
            connection?.responseCode
        } catch (error: Exception) {
            EngineDiagnosticLogger.warn(
                "LocalDreamUpscaler",
                "Không giải phóng được QNN upscaler cache trước generation: ${error.message}"
            )
        } finally {
            connection?.disconnect()
            cachedUpscalerPortForGenerationSession = null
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
            dedicatedUpscalerRuntimeKey = null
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
    internal suspend fun countLoadedPrompt(modelId: String, prompt: String): Pair<Int, Int>? =
        withContext(Dispatchers.IO) {
            val session = activeBackendSession?.takeIf { it.modelId == modelId } ?: return@withContext null
            try {
                val (count, maximum) = verifyClipPromptTokenCount(session.endpointPort, prompt)
                if (maximum == null || activeBackendSession !== session) null
                else (count - 2).coerceAtLeast(0) to (maximum - 2).coerceAtLeast(0)
            } catch (_: java.io.IOException) { null }
              catch (_: IllegalStateException) { null }
              catch (_: org.json.JSONException) { null }
        }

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
        releaseCachedUpscalerFromGenerationSession(session)
        val startWallClockMs = SystemClock.elapsedRealtime()
        val generationStartedAt = System.currentTimeMillis()
        val diagnosticEvidenceCursor = EngineDiagnosticLogger.getNativeLoraEvidenceCursor()
        val isDit = request.model.localDreamBackendType in setOf("zimage", "klein", "flux3klein", "qwen21", "krea2turbo", "custom", "customcpu", CustomCheckpoints.HTP_CHECKPOINT)
        val resolutionError = GenerationResolutionPolicy.validate(request.model, request.width, request.height)
        if (resolutionError != null) throw IllegalArgumentException(resolutionError)
        val width = request.width
        val height = request.height
        val repository = if (isDit) session.adapterRepository else null
        val skippedBeforeSend = linkedMapOf<String, String>()
        var masterSelected = false
        fun preflightFailed(stage: String, error: Exception, selected: List<ManagedDitLora>): Nothing {
            val detail = error.message ?: error.javaClass.simpleName
            EngineDiagnosticLogger.error("DitLoRA", "model=${request.model.id} stage=$stage error=$detail")
            persistNativeLoraRuntimeReport(
                session.modelDir, request.model.id, session.backendTypeFlag,
                editRequest?.editMode?.name?.lowercase() ?: "text_to_image",
                "failed", stage, detail, masterSelected, selected, emptyMap(), skippedBeforeSend, false
            )
            throw error
        }
        val selectedDitLoras = try {
            masterSelected = repository?.isUseLoraEnabled() == true
            if (masterSelected) repository?.loadActiveForRequest(
                hasReferences = !editRequest?.referenceImagePaths.isNullOrEmpty()
            ) { name, reason ->
                if (com.example.modelcatalog.CustomCheckpoints.family(request.model.id) in
                    setOf(com.example.datalocal.AbsoluteLoras.MODEL, com.example.datalocal.CyberXlLoras.MODEL)) {
                    throw IllegalStateException("${request.model.displayName} · $name · $reason")
                }
                skippedBeforeSend[name] = reason
                EngineDiagnosticLogger.warn("DitLoRA",
                    "model=${request.model.id} file=$name stage=preflight sent=false reason=$reason")
            }.orEmpty() else emptyList()
        } catch (error: Exception) {
            preflightFailed("adapter_preflight", error, emptyList())
        }
        val activeDitLoras = if (editRequest != null && editRequest.referenceImagePaths.isNotEmpty() &&
            request.model.localDreamBackendType in editLoraBackends
        ) scaledEditLoras(request.model.id, selectedDitLoras, editRequest.editLoraScale) else selectedDitLoras
        val adapterReadyMs = SystemClock.elapsedRealtime()
        val omniTurbo = activeDitLoras.any { isOmniTurboAdapterUnsupportedForMask(it.fileName) }
        // Recipe selection uses stable curated identities, not the storage filename.
        // Duplicate imports may carry a numeric suffix while the native file path must
        // still point at the exact physical file on disk.
        val activeDitLoraNames = activeDitLoras
            .map { com.example.datalocal.DitLoraIdentity.canonicalFileName(it.fileName) }
            .toSet()
        val isNewQwenUncensoredModel = request.model.id in setOf(
            "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"
        )
        val hasOmniBaseLora = DitLoraIdentity.OMNI_V02_BASE in activeDitLoraNames ||
            DitLoraIdentity.MIRA_OMNI in activeDitLoraNames
        val hasOmniV01BaseLora = DitLoraIdentity.OMNI_V01_BASE in activeDitLoraNames
        val recipe = try {
            samplingForAdapters(request.model.id, request.steps, request.guidanceScale,
                request.sampler, activeDitLoraNames, activeDitLoras.mapNotNull { it.turboStepCount })
        } catch (error: Exception) {
            preflightFailed("sampling_recipe", error, activeDitLoras)
        }
        val totalSteps = recipe.steps
        for (item in activeDitLoras) {
            val steps = item.turboStepCount ?: continue
            if (steps != totalSteps) EngineDiagnosticLogger.warn("DitRecipe",
                "model=${request.model.id} file=${item.fileName} requested_turbo=$steps checkpoint_schedule=$totalSteps")
        }
        val cfgScale = recipe.cfg
        val sampleMethod = recipe.sampler
        val noiseScheduler = recipe.noiseScheduler
        // Preserve the selected MNN backend hint for non-DiT pipelines.
        val useOpenCl = session.activeBackend == ComputeBackend.MNN_OPENCL_GPU
        EngineDiagnosticLogger.info(
            "DitRecipe",
            "model=${request.model.id}; steps=$totalSteps; cfg=$cfgScale; " +
                "sampler=$sampleMethod; noise_scheduler=${noiseScheduler ?: "default"}; " +
                "manual_steps=${request.steps} omni_turbo=$omniTurbo adapters=$activeDitLoraNames"
        )
        val effectiveNegativePrompt = when {
            (isNewQwenUncensoredModel || hasOmniBaseLora || hasOmniV01BaseLora) &&
                cfgScale > 1.0f && request.negativePrompt.isBlank() -> " "
            else -> request.negativePrompt
        }

        // Only fixed-shape QNN CLIP graphs need a hard preflight limit.
        // MNN SD1.5/SDXL dynamically resize their context and chunk long prompts;
        // DiT backends use their own model-specific text context. Running the
        // /tokenize round-trip for those backends is redundant and can turn a
        // transient local HTTP issue into a false generation failure.
        // SD1.5 NPU is fixed at 77 tokens. SDXL QNN reports its effective
        // prompt budget (including windowed inference) from the native tokenizer endpoint.
        val fixedClipTypes = setOf("sd15npu", "sdxl")
        if (request.model.localDreamBackendType in fixedClipTypes) {
            val cyber = request.model.id == com.example.modelcatalog.ModelCatalogRegistry.ID_CYBER_REALISTIC_V10 ||
                request.model.id == com.example.modelcatalog.ModelCatalogRegistry.ID_CYBER_REALISTIC_V10_DMD2
            val illustrious = request.model.id in setOf(
                com.example.modelcatalog.ModelCatalogRegistry.ID_ILLUSTRIOUS_V17,
                com.example.modelcatalog.ModelCatalogRegistry.ID_ILLUSTRIOUS_V16,
                com.example.modelcatalog.ModelCatalogRegistry.ID_ILLUSTRIOUS_V16_DMD2
            )
            if ((illustrious || cyber || request.model.id == com.example.modelcatalog.ModelCatalogRegistry.ID_WAI15_QNN) && effectiveNegativePrompt.isNotBlank()) {
                val (count, limit) = verifyClipPromptTokenCount(session.endpointPort, effectiveNegativePrompt)
                require(limit != null && count <= limit) { "Negative prompt quá dài. Tối đa ${(limit ?: 77) - 2} token nội dung." }
            }
            val (tokens, maximum) = verifyClipPromptTokenCount(session.endpointPort, request.prompt)
            EngineDiagnosticLogger.info(
                "PromptPreflight",
                "Fixed native CLIP context: $tokens / ${maximum ?: "unknown"} for model=${request.model.id}"
            )
            if ((illustrious || cyber) && maximum != null && tokens > maximum) {
                throw IllegalArgumentException("Prompt có ${tokens - 2} token nội dung, tối đa ${maximum - 2}.")
            }
            if (maximum != null && tokens > maximum) {
                throw IllegalArgumentException(
                    "Prompt có $tokens token, vượt dung lượng context $maximum của graph CLIP đang cài; " +
                        "hãy rút gọn prompt hoặc dùng model có context dài hơn."
                )
            }
            if (maximum == null) {
                throw IllegalStateException(
                    "Backend CLIP cố định không công bố dung lượng context; không thể xác minh prompt an toàn."
                )
            }
        }

        val sdxlEdit = if (request.model.localDreamBackendType == "sdxl" && editRequest != null) {
            sdxlEditPlan(editRequest.editMode, editRequest.referenceImagePaths.size,
                editRequest.editStrength, totalSteps)
        } else null

        if (editRequest?.editMode == com.example.modelcatalog.ModelTaskCapability.INPAINT_MASK) {
            if (editRequest.referenceImagePaths.size != 1) {
                throw IllegalArgumentException("Inpaint cần đúng một ảnh gốc.")
            }
            if (editRequest.inpaintMaskNormalizedRect == null && editRequest.inpaintMaskStrokes.isEmpty()) {
                throw IllegalArgumentException("Inpaint cần vẽ vùng mask hoặc chọn vùng chữ nhật.")
            }
        }

        // Keep only the compact PNG bytes for the manual mask across inference.
        // This avoids rasterizing the same brush strokes a second time after generation.
        var nativeReferenceFilesForPayload: List<File>? = null
        var alignedReferencePng: ByteArray? = null
        var initImagePngBytes: ByteArray? = null
        var inpaintMaskPngBytes: ByteArray? = null
        var denoiseStrengthForPayload: Double? = null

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
            // Final images travel losslessly as PNG. This avoids relying on a
            // hand-written RGB/RGBA raw-byte decoder on the Android side.
            put("output_format", "png")

            if (isDit) {
                val masterEnabled = masterSelected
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
                val hasMask = sdxlEdit?.masked ?: (maskRect != null || editRequest.inpaintMaskStrokes.isNotEmpty())
                val nativeDitReferenceModel =
                    isDit && request.model.localDreamBackendType in setOf("klein", "flux3klein", "qwen21")
                val nativeDitMaskModel =
                    isDit && request.model.localDreamBackendType in setOf("klein", "qwen21")
                val outputMaskOnly = usesOutputMaskOnly(request.model.localDreamBackendType, editRequest.editMode, omniTurbo)
                if (hasMask && isDit && !nativeDitMaskModel && !outputMaskOnly) {
                    throw IllegalArgumentException(
                        "Mask Inpaint chưa được xác nhận cho DiT model ${request.model.displayName}; không gửi yêu cầu chỉnh sửa thiếu mask."
                    )
                }
                val useNativeReferenceConditioning = nativeDitReferenceModel &&
                    (outputMaskOnly || shouldSendNativeReferenceImages(request.model.localDreamBackendType, editRequest.editMode))
                val plan = qwenEditPlan(
                    com.example.modelcatalog.CustomCheckpoints.family(request.model.id),
                    editRequest.editMode, omniTurbo, editRequest.preserveLayout, editRequest.editStrength
                )
                val sendInitImageAlongsideReferences = !outputMaskOnly && useNativeReferenceConditioning &&
                    (shouldSendInitImageAlongsideNativeReferences(request.model.localDreamBackendType, editRequest.editMode) ||
                        (request.model.localDreamBackendType == "qwen21" && plan.useLayout))
                EngineDiagnosticLogger.info(
                    "ImageEditRouting",
                    "model=${request.model.id}; mode=${editRequest.editMode}; " +
                        "contract=${if (useNativeReferenceConditioning) "native_reference" else "init_image"}; " +
                        "references=${refs.size}; mask=$hasMask; outputMaskOnly=$outputMaskOnly; strokes=${editRequest.inpaintMaskStrokes.size}; " +
                        "init_image=${!useNativeReferenceConditioning || sendInitImageAlongsideReferences}; " +
                        "denoise=${if (sendInitImageAlongsideReferences) plan.denoise else if (!useNativeReferenceConditioning) editRequest.editStrength else null}; " +
                        "steps=$totalSteps; loras=${activeDitLoras.size}"
                )
                if (useNativeReferenceConditioning) {
                    // Pure reference editing keeps the original aspect ratio. For a mask or
                    // a layout-locked edit, condition on the same canvas that the VAE sees.
                    if (editRequest.editMode == ModelTaskCapability.IMAGE_TO_IMAGE && refs.size != 1) {
                        throw IllegalArgumentException("${request.model.displayName} Img2Img cần đúng một ảnh gốc; dùng Kết hợp đa ảnh cho nhiều ảnh tham chiếu.")
                    }
                    if (sendInitImageAlongsideReferences && refs.size != 1) {
                        throw IllegalArgumentException("Qwen Inpaint Mask cần đúng một ảnh gốc.")
                    }
                    if (sendInitImageAlongsideReferences || outputMaskOnly) {
                        val source = BitmapFactory.decodeFile(refs.single())
                            ?: throw IllegalArgumentException("Không đọc được ảnh gốc.")
                        try {
                            val canvas = centerCropBitmap(source, width, height)
                            try {
                                alignedReferencePng = bitmapToPngBytes(canvas)
                                if (sendInitImageAlongsideReferences) {
                                    initImagePngBytes = alignedReferencePng
                                    denoiseStrengthForPayload = requireNotNull(plan.denoise).toDouble()
                                }
                            } finally { canvas.recycle() }
                            if (hasMask) {
                                val mask = renderOutputInpaintMask(source.width, source.height, width, height, editRequest)
                                try {
                                    inpaintMaskPngBytes = bitmapToPngBytes(mask)
                                } finally { mask.recycle() }
                            }
                        } finally { source.recycle() }
                    } else {
                        nativeReferenceFilesForPayload = refs.map(::File)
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
                        initImagePngBytes = bitmapToPngBytes(initCanvas)
                        denoiseStrengthForPayload = (sdxlEdit?.strength ?: editRequest.editStrength.coerceIn(0.05f, 0.99f)).toDouble()
                        if (hasMask) {
                            val maskBmp = renderOutputInpaintMask(
                                sourceWidth = refBmp.width,
                                sourceHeight = refBmp.height,
                                targetWidth = width,
                                targetHeight = height,
                                editRequest = editRequest
                            )
                            try {
                                val pngBytes = bitmapToPngBytes(maskBmp)
                                inpaintMaskPngBytes = pngBytes
                            } finally {
                                maskBmp.recycle()
                            }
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

        val expectedSamplingSteps = sdxlEdit?.steps ?: expectedNativeSamplingStepCount(
            requestedSteps = totalSteps,
            denoiseStrength = denoiseStrengthForPayload?.toFloat()
        )
        EngineDiagnosticLogger.info(
            "LocalDreamHTTP",
            "Sampling counter configured: $expectedSamplingSteps steps (recipe=$totalSteps, denoise=$denoiseStrengthForPayload)."
        )
        onProgress(
            GenerationProgress(
                stageName = "Đang chuẩn bị dữ liệu đầu vào",
                currentStep = 0,
                totalSteps = expectedSamplingSteps,
                progressFraction = 0f,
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
            setChunkedStreamingMode(64 * 1024)
        }

        var persistedOutput: GenerationOutput? = null
        var generationStage = "gửi yêu cầu tới Local Dream"
        var lastSseEvent = "none"
        var httpStatus = -1
        try {
            conn.outputStream.use { out ->
                val scalarJson = payload.toString()
                check(scalarJson.endsWith("}")) { "Generation request JSON is incomplete." }
                out.write(scalarJson.dropLast(1).toByteArray(Charsets.UTF_8))

                fun writeExtraField(name: String, writeValue: () -> Unit) {
                    out.write(",\"$name\":".toByteArray(Charsets.UTF_8))
                    writeValue()
                }

                alignedReferencePng?.let { png ->
                    writeExtraField("reference_images") {
                        out.write('['.code)
                        writeBase64JsonString(out) { it.write(png) }
                        out.write(']'.code)
                    }
                }
                nativeReferenceFilesForPayload?.let { referenceFiles ->
                    writeExtraField("reference_images") {
                        out.write('['.code)
                        referenceFiles.forEachIndexed { index, file ->
                            if (index > 0) out.write(','.code)
                            writeBase64JsonString(out) { encoded ->
                                file.inputStream().use { input -> input.copyTo(encoded, 64 * 1024) }
                            }
                        }
                        out.write(']'.code)
                    }
                }
                initImagePngBytes?.let { pngBytes ->
                    writeExtraField("image") {
                        writeBase64JsonString(out) { encoded -> encoded.write(pngBytes) }
                    }
                }
                denoiseStrengthForPayload?.let { strength ->
                    writeExtraField("denoise_strength") {
                        out.write(strength.toString().toByteArray(Charsets.UTF_8))
                    }
                }
                if (initImagePngBytes != null) inpaintMaskPngBytes?.let { pngBytes ->
                    writeExtraField("mask") {
                        writeBase64JsonString(out) { encoded -> encoded.write(pngBytes) }
                    }
                }
                out.write('}'.code)
                out.flush()
            }

            val code = conn.responseCode
            httpStatus = code
            val headersMs = SystemClock.elapsedRealtime()
            if (isDit) EngineDiagnosticLogger.info("DiTTiming",
                "model=${request.model.id} adapters=${activeDitLoras.size} " +
                    "preflight_ms=${adapterReadyMs - startWallClockMs} input_to_headers_ms=${headersMs - adapterReadyMs}")
            if (code !in 200..299) {
                val errBody = runCatching {
                    conn.errorStream?.bufferedReader()?.readText()
                }.getOrNull().orEmpty()
                throw IllegalStateException("Local Dream Backend trả về HTTP $code: ${errBody.take(200)}")
            }

            var finalBitmap: Bitmap? = null
            var finalSeed: Long = request.seed
            var finalStepsExecuted = expectedSamplingSteps
            val samplingProgress = SamplingProgress(expectedSamplingSteps)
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
                        val nativeTail = EngineDiagnosticLogger.nativeTailSince(generationStartedAt)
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
                            val step = event.optInt("step", -1)
                            val total = event.optInt("total_steps", expectedSamplingSteps)
                            if (!samplingProgress.accept(step, total, fromSampler = event.optBoolean("sampling"))) {
                                val invalidInitialStep = samplingProgress.step == 0 && step > 1
                                if (step > 0 && (total != expectedSamplingSteps || invalidInitialStep)) {
                                    val mismatch = "Ignoring non-sampling progress event $step/$total; " +
                                        "expected first step=1 and sampler schedule=$expectedSamplingSteps for ${request.model.id}."
                                    EngineDiagnosticLogger.warn("LocalDreamHTTP", mismatch)
                                }
                                continue
                            }
                            lastSseEvent = "progress:$step/$total"
                            if (isDit && step == 1) EngineDiagnosticLogger.info("DiTTiming",
                                "model=${request.model.id} headers_to_step1_ms=${SystemClock.elapsedRealtime() - headersMs}")
                            if (step > 0) finalStepsExecuted = total
                            if (step == 1 || step == total || step % 5 == 0) {
                                EngineDiagnosticLogger.info("LocalDreamHTTP", "Denoising $step/$total; elapsed=${SystemClock.elapsedRealtime() - startWallClockMs}ms")
                            }
                            onProgress(
                                GenerationProgress(
                                    stageName = when (step) {
                                        0 -> "Đang mã hóa dữ liệu đầu vào"
                                        total -> "Đang giải mã và lưu ảnh"
                                        else -> "Đang lấy mẫu"
                                    },
                                    currentStep = samplingProgress.step,
                                    totalSteps = samplingProgress.total,
                                    progressFraction = samplingProgress.fraction,
                                    activeBackend = session.activeBackend,
                                    elapsedMs = SystemClock.elapsedRealtime() - startWallClockMs
                                )
                            )
                        }

                        "complete" -> {
                            lastSseEvent = "complete"
                            generationStage = "đang giải mã dữ liệu ảnh của sự kiện complete"
                            val imgBase64 = event.getString("image")
                            val outW = event.getInt("width")
                            val outH = event.getInt("height")
                            val channels = event.getInt("channels")
                            val format = event.getString("format").lowercase()
                            require(outW in 1..8192 && outH in 1..8192) {
                                "Kích thước ảnh backend không hợp lệ: ${outW}x${outH}."
                            }
                            require(channels == 3 || channels == 4) {
                                "Backend trả số kênh ảnh không được hỗ trợ: $channels."
                            }
                            require(format in setOf("png", "jpeg", "jpg", "webp", "raw")) {
                                "Backend trả định dạng ảnh không hỗ trợ: $format."
                            }
                            finalSeed = event.optLong("seed", request.seed)
                            val decodedBytes = Base64.decode(imgBase64, Base64.DEFAULT)

                            EngineDiagnosticLogger.info(
                                "LocalDreamHTTP",
                                "Nhận gói complete: ${outW}x${outH}, channels=$channels, format=$format, bytes=${decodedBytes.size}. Đang giải mã ảnh."
                            )
                            val decodedBitmap = when (format) {
                                "png", "jpeg", "jpg", "webp" -> {
                                    val options = BitmapFactory.Options().apply {
                                        inPreferredConfig = Bitmap.Config.ARGB_8888
                                        inScaled = false
                                    }
                                    BitmapFactory.decodeByteArray(
                                        decodedBytes, 0, decodedBytes.size, options
                                    ) ?: throw IllegalStateException(
                                        "Không thể giải mã ảnh ($format) từ Local Dream Backend."
                                    )
                                }
                                "raw" -> decodeRawRgbOrRgbaToBitmap(decodedBytes, outW, outH, channels)
                                else -> error("Unreachable image format: $format")
                            }
                            if (decodedBitmap.width != outW || decodedBitmap.height != outH) {
                                val actual = "${decodedBitmap.width}x${decodedBitmap.height}"
                                decodedBitmap.recycle()
                                throw IllegalStateException(
                                    "Kích thước Bitmap sau giải mã không khớp metadata backend: " +
                                        "metadata=${outW}x${outH}, decoded=$actual, format=$format."
                                )
                            }
                            finalBitmap = decodedBitmap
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
                ?: throw java.io.EOFException("Local Dream Backend kết thúc luồng SSE nhưng không trả về gói 'complete' chứa dữ liệu ảnh.")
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
                    val requestMask = inpaintMaskPngBytes?.let { bytes ->
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: throw IllegalStateException("Không giải mã lại được mask đã gửi tới backend.")
                    } ?: renderOutputInpaintMask(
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
            val coverageWarning = adaptersWithoutRuntimeApplication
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
            val skippedWarning = skippedBeforeSend.entries.takeIf { it.isNotEmpty() }
                ?.joinToString { "${it.key} (${it.value})" }
            val loraWarning = listOfNotNull(skippedWarning, coverageWarning).takeIf { it.isNotEmpty() }
                ?.joinToString(" · ")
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
                reports = nativeLoraReports,
                skippedBeforeSend = skippedBeforeSend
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
                    put("configured_steps", request.steps)
                    put("requested_steps", totalSteps)
                    put("last_sampling_step", samplingProgress.step)
                    put("sampling_events_received", samplingProgress.step > 0)
                    put("skipped_before_send", JSONObject(skippedBeforeSend))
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
                                        put("runtime_expected", stats.runtimeExpectedTensorCount)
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
                val nativeTail = EngineDiagnosticLogger.nativeTailSince(generationStartedAt)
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
                EngineDiagnosticLogger.error("Generation",
                    "model=${request.model.id} stage=$generationStage last=$lastSseEvent error=${error.message}")
                if (isDit) {
                    // Native stdout/stderr is drained on a separate reader thread. On a
                    // failed SSE request the exception can reach this catch before the
                    // final LoRA counters are forwarded to EngineDiagnosticLogger.
                    // Drain briefly before taking the failure snapshot, just as on success.
                    var evidence = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(diagnosticEvidenceCursor)
                    val evidenceDeadline = SystemClock.elapsedRealtime() + 1_000L
                    while (SystemClock.elapsedRealtime() < evidenceDeadline) {
                        val missingReport = loraSnapshot.any { lora ->
                            parseNativeLoraTensorStats(evidence, lora.fileName) == null
                        }
                        if (!missingReport) break
                        delay(50)
                        evidence = EngineDiagnosticLogger.getNativeLoraEvidenceAfter(diagnosticEvidenceCursor)
                    }
                    val evidenceSummary = evidence.takeLast(12).joinToString(" || ") { it.message.take(280) }
                        .ifBlank { "no native LoRA tensor evidence" }
                    val nativeTail = EngineDiagnosticLogger.nativeTailSince(generationStartedAt)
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
                        reports = failureReports,
                        skippedBeforeSend = skippedBeforeSend,
                        submitted = httpStatus in 200..299
                    )
                    EngineDiagnosticLogger.error(
                        "DitLoRA",
                        "generation_failed; model=${request.model.id}; active=${loraSnapshot.joinToString { it.fileName + "@" + it.strength }}; " +
                            "native_evidence_count=${evidence.size}; evidence=$evidenceSummary; " +
                            "native_tail=$nativeTail; error=${error.message}"
                    )
                }
                if (error is java.io.EOFException && isDit &&
                    session.connectionMode == LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS &&
                    activeBackendSession === session && !cancelFlag.get()
                ) {
                    // EOF may arrive before Android marks a crashed native process dead.
                    // Discard the broken session for both editing and generation.
                    stopEmbeddedProcess().onFailure {
                        EngineDiagnosticLogger.warn("LocalDreamTransport", "Không dừng được phiên lỗi: ${it.message}")
                    }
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
        if (bytes.size != expectedBytes) {
            throw IllegalStateException(
                "Kích thước raw RGB/RGBA không khớp: nhận ${bytes.size} bytes, yêu cầu chính xác $expectedBytes bytes (${width}x${height}x$channels)."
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
        try {
            val output = centerCropBitmap(sourceMask, targetWidth, targetHeight)
            val row = IntArray(targetWidth)
            for (y in 0 until targetHeight) {
                output.getPixels(row, 0, targetWidth, 0, y, targetWidth, 1)
                if (row.any { ((it ushr 16) and 255) >= 128 }) return output
            }
            output.recycle()
            throw IllegalArgumentException("Vùng tô đã bị xóa hết hoặc nằm ngoài khung đầu ra. Hãy tô lại trong khung sáng.")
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

    /** Write one quoted Base64 JSON string without buffering the encoded value in memory. */
    private fun writeBase64JsonString(
        output: java.io.OutputStream,
        writeSource: (java.io.OutputStream) -> Unit
    ) {
        output.write('"'.code)
        android.util.Base64OutputStream(NonClosingOutputStream(output), Base64.NO_WRAP).use { encoded ->
            writeSource(encoded)
        }
        output.write('"'.code)
    }

    private class NonClosingOutputStream(
        private val delegate: java.io.OutputStream
    ) : java.io.OutputStream() {
        override fun write(value: Int) = delegate.write(value)
        override fun write(buffer: ByteArray, offset: Int, length: Int) =
            delegate.write(buffer, offset, length)
        override fun flush() = delegate.flush()
        override fun close() = delegate.flush()
    }

    /** The Local Dream API requires base64-encoded PNG/JPEG, not raw RGB bytes. */
    private fun bitmapToPngBytes(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG encoding failed" }
            output.toByteArray()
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
