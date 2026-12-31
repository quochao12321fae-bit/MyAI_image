package com.example.engine

import com.example.datalocal.ModelDownloadManager
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.ComputeBackend
import com.example.modelcatalog.CustomCheckpoints
import com.example.modelcatalog.HardwareCapabilityDetector
import com.example.modelcatalog.HardwareProfile
import com.example.modelcatalog.ModelCompatibilityStatus
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock


internal fun isNativeAllocationFailure(error: Throwable): Boolean {
    var current: Throwable? = error
    repeat(5) {
        val message = current?.message.orEmpty().lowercase()
        if (message.contains("std::bad_alloc") || message.contains("bad_alloc") ||
            message.contains("out of memory") || message.contains("failed to allocate") ||
            message.contains("allocation failed")
        ) return true
        current = current?.cause
    }
    return false
}

abstract class BaseOnDeviceEngine(
    override val engineId: String,
    override val engineName: String,
    override val engineVersion: String,
    protected val hardwareDetector: HardwareCapabilityDetector,
    protected val downloadManager: ModelDownloadManager,
    protected val synthesizer: LocalDreamImageSynthesizer
) : ImageGenerationEngine {

    protected var currentSession: LoadedModelSession? = null
    protected var backendSession: ActiveLocalDreamBackendSession? = null
    protected val cancelRequested = AtomicBoolean(false)

    override fun checkDeviceResources(hardware: HardwareProfile, model: AiModelSpec): ResourceCheckResult {
        // Local Dream is authoritative for model memory feasibility; do not pre-block on estimates.
        val hasRam = true
        val requiredStorageMb = (model.downloadSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
        val hasStorage = hardware.freeStorageMb >= requiredStorageMb
        val thermalWarning = if (hardware.isThermalThrottling) {
            "Thiết bị đang ấm (${hardware.thermalStatusLabel})."
        } else null
        val lowRamWarning = if (hardware.availableRamMb < model.minRamMb.toLong()) {
            "RAM khả dụng (${hardware.availableRamMb} MB) thấp hơn mức tham chiếu của model (${model.minRamMb} MB); backend sẽ quyết định khả năng nạp thực tế."
        } else null
        val resourceWarning = listOfNotNull(thermalWarning, lowRamWarning).joinToString(" ").takeIf { it.isNotBlank() }

        val blockingError = when {
            !hasStorage -> "Dung lượng lưu trữ còn trống quá thấp (${hardware.freeStorageMb} MB, cần tối thiểu $requiredStorageMb MB)."
            else -> null
        }

        return ResourceCheckResult(
            hasEnoughRam = hasRam,
            hasEnoughStorage = hasStorage,
            isThermalSafe = !hardware.isThermalThrottling,
            availableRamMb = hardware.availableRamMb,
            requiredRamMb = model.minRamMb,
            warningMessage = resourceWarning,
            blockingErrorMessage = blockingError
        )
    }

    override suspend fun loadModel(
        model: AiModelSpec,
        localModelDir: File,
        hardware: HardwareProfile,
        preferredBackend: ComputeBackend?
    ): Result<LoadedModelSession> {
        // 1. Verify that all required weight files and model_manifest.json exist on disk
        val verifyReport = withContext(Dispatchers.IO) {
            downloadManager.verifyModelInstallationOnDisk(model, localModelDir)
        }
        if (!verifyReport.isValid) {
            currentSession = null
            backendSession = null
            val msg = verifyReport.failureReason
                ?: "Model '${model.displayName}' chưa được cài đặt hoặc thiếu file trọng số hợp lệ."
            EngineDiagnosticLogger.error(engineId, "loadModel thất bại (Chưa cài đặt / Thiếu trọng số): $msg")
            return Result.failure(IllegalStateException(msg))
        }

        // 2. Verify RAM & device resources
        val resourceCheck = checkDeviceResources(hardware, model)
        if (!resourceCheck.hasEnoughRam) {
            currentSession = null
            backendSession = null
            val msg = resourceCheck.blockingErrorMessage ?: "Thiếu bộ nhớ RAM để nạp ${model.displayName}."
            EngineDiagnosticLogger.error(engineId, msg)
            return Result.failure(IllegalStateException(msg))
        }

        // 3. Verify Engine & Local Dream Native / HTTP Backend compatibility
        val support = checkSupport(hardware, model, verifyReport.isValid)
        if (!support.isSupported || support.selectedBackend == ComputeBackend.NONE) {
            currentSession = null
            backendSession = null
            EngineDiagnosticLogger.error(engineId, "Backend không tương thích: ${support.diagnosticMessage}")
            return Result.failure(IllegalStateException(support.diagnosticMessage))
        }

        // 4. Start or verify the real Local Dream backend session (Option A native process or Option B 127.0.0.1:8081)
        val backendRes = synthesizer.startOrVerifyBackendSession(
            model = model,
            localModelDir = localModelDir,
            // For Custom DiT, honor a requested route only when it is the
            // route whose real runtime presence was established below. Do not
            // let a stale preference override the available trial backend.
            selectedBackend = if (model.id == CustomCheckpoints.WAI15) {
                CustomCheckpoints.waiBackend(hardware.isSm8750OrNewer, preferredBackend)
            } else if (model.id.startsWith("custom_")) {
                preferredBackend?.takeIf { it == support.selectedBackend }
                    ?: support.selectedBackend
            } else {
                preferredBackend?.takeIf { model.supportedBackends.contains(it) }
                    ?: support.selectedBackend
            },
            isEmulatorEnvironment = hardware.isEmulator,
            isArm64Device = hardware.isArm64Supported
        )
        if (backendRes.isFailure) {
            currentSession = null
            backendSession = null
            val err = backendRes.exceptionOrNull()?.message ?: "Không thể kết nối hoặc khởi chạy Local Dream Backend."
            EngineDiagnosticLogger.error(engineId, err)
            return Result.failure(IllegalStateException(err))
        }

        val activeBackendSession = backendRes.getOrNull()!!
        backendSession = activeBackendSession
        val session = LoadedModelSession(
            modelId = model.id,
            modelName = model.displayName,
            engineId = engineId,
            activeBackend = activeBackendSession.activeBackend,
            estimatedRamMb = model.minRamMb.coerceAtLeast(1)
        )
        currentSession = session
        EngineDiagnosticLogger.info(
            engineId,
            "Đã nạp thành công '${model.displayName}' (${activeBackendSession.connectionMode.label}) trên backend: ${session.activeBackend.displayName}"
        )
        return Result.success(session)
    }

    override suspend fun unloadModel(): Result<Unit> {
        currentSession?.let {
            EngineDiagnosticLogger.info(engineId, "Giải phóng phiên model '${it.modelName}'.")
        }
        val stopped = withContext(Dispatchers.IO) { synthesizer.stopEmbeddedProcess() }
        if (stopped.isFailure) {
            // Never expose a cached model as READY when native termination failed.
            currentSession = null
            backendSession = null
            return stopped
        }
        currentSession = null
        backendSession = null
        cancelRequested.set(false)
        return Result.success(Unit)
    }

    override suspend fun generateImage(
        request: GenerationRequest,
        onProgress: (GenerationProgress) -> Unit
    ): Result<GenerationOutput> {
        val session = currentSession
        val bSession = backendSession
        if (session == null || bSession == null || session.modelId != request.model.id) {
            val err = "Model '${request.model.displayName}' chưa được nạp vào Local Dream Backend (READY)."
            EngineDiagnosticLogger.error(engineId, err)
            return Result.failure(IllegalStateException(err))
        }

        // The model was cryptographically verified when this session was loaded.
        // Before each inference, use the metadata-only guard to catch deleted, truncated,
        // or interrupted files without hashing multi-GB transformer weights again.
        val verifyReport = withContext(Dispatchers.IO) {
            downloadManager.inspectModelInstallationFast(request.model, bSession.modelDir)
        }
        if (!verifyReport.isValid) {
            currentSession = null
            backendSession = null
            val err = verifyReport.failureReason ?: "Tệp trọng số của ${request.model.displayName} đã bị xóa khỏi bộ nhớ thiết bị."
            EngineDiagnosticLogger.error(engineId, err)
            return Result.failure(IllegalStateException(err))
        }

        cancelRequested.set(false)
        return try {
            val output = synthesizer.executeLocalDreamInference(
                session = bSession,
                request = request,
                editRequest = null,
                cancelFlag = cancelRequested,
                onProgress = onProgress
            )
            Result.success(output)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (bSession.connectionMode == LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS &&
                !synthesizer.isEmbeddedProcessAlive()
            ) {
                currentSession = null
                backendSession = null
                EngineDiagnosticLogger.error(
                    engineId,
                    "Native backend đã dừng trong lúc inference; đã vô hiệu hóa phiên READY cũ. " +
                        "Cần nạp lại model trước lần tạo tiếp theo."
                )
            }
            if (isNativeAllocationFailure(e)) {
                val memory = runCatching { hardwareDetector.inspectDevice() }.getOrNull()
                val memoryText = memory?.let {
                    " RAM còn trống ${it.availableRamMb} MB / ${it.totalRamMb} MB."
                }.orEmpty()
                val friendly = IllegalStateException(
                    "Local Dream không đủ bộ nhớ khi tạo ảnh ở ${request.width}×${request.height}, " +
                        "${request.steps} steps, CFG=${request.guidanceScale}. MyAI giữ nguyên cấu hình, " +
                        "không tự giảm độ phân giải, steps hoặc CFG để chạy lại." +
                        memoryText + " Hãy giải phóng RAM hoặc tự điều chỉnh cấu hình rồi thử lại.",
                    e
                )
                EngineDiagnosticLogger.error(engineId, friendly.message ?: "Không đủ RAM khi tạo ảnh.")
                return Result.failure(friendly)
            }
            EngineDiagnosticLogger.error(engineId, "Lỗi khi chạy Local Dream inference: ${e.message}")
            return Result.failure(e)
        }
    }

    override suspend fun editImage(
        request: ImageEditRequest,
        onProgress: (GenerationProgress) -> Unit
    ): Result<GenerationOutput> {
        val session = currentSession
        val bSession = backendSession
        if (session == null || bSession == null || session.modelId != request.baseRequest.model.id) {
            val err = "Model '${request.baseRequest.model.displayName}' chưa được nạp vào Local Dream Backend (READY)."
            EngineDiagnosticLogger.error(engineId, err)
            return Result.failure(IllegalStateException(err))
        }
        if (!request.baseRequest.model.capabilities.contains(request.editMode)) {
            return Result.failure(
                UnsupportedOperationException(
                    "Model ${request.baseRequest.model.displayName} không hỗ trợ chế độ '${request.editMode.label}'."
                )
            )
        }

        // Full SHA-256 verification already ran when this session was loaded.
        // Keep a cheap existence/size/marker check here to catch removed or truncated files.
        val verifyReport = withContext(Dispatchers.IO) {
            downloadManager.inspectModelInstallationFast(request.baseRequest.model, bSession.modelDir)
        }
        if (!verifyReport.isValid) {
            currentSession = null
            backendSession = null
            return Result.failure(
                IllegalStateException(verifyReport.failureReason ?: "Tệp trọng số của model đã bị xóa khỏi thiết bị.")
            )
        }

        cancelRequested.set(false)
        return try {
            val output = synthesizer.executeLocalDreamInference(
                session = bSession,
                request = request.baseRequest,
                editRequest = request,
                cancelFlag = cancelRequested,
                onProgress = onProgress
            )
            Result.success(output)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (isNativeAllocationFailure(e)) {
                val memory = runCatching { hardwareDetector.inspectDevice() }.getOrNull()
                val memoryText = memory?.let {
                    " RAM còn trống ${it.availableRamMb} MB / ${it.totalRamMb} MB."
                }.orEmpty()
                val friendly = IllegalStateException(
                    "Local Dream không đủ bộ nhớ khi chỉnh ảnh ở ${request.baseRequest.width}×" +
                        "${request.baseRequest.height}, ${request.baseRequest.steps} steps, " +
                        "CFG=${request.baseRequest.guidanceScale}. MyAI giữ nguyên cấu hình và không tự " +
                        "giảm độ phân giải hoặc thay đổi recipe." +
                        memoryText + " Hãy giải phóng RAM hoặc tự điều chỉnh cấu hình rồi thử lại.",
                    e
                )
                EngineDiagnosticLogger.error(engineId, friendly.message ?: "Không đủ RAM khi chỉnh ảnh.")
                return Result.failure(friendly)
            }
            EngineDiagnosticLogger.error(engineId, "Lỗi khi chạy editImage: ${e.message}")
            return Result.failure(e)
        }
    }

    override fun cancelCurrentTask() {
        cancelRequested.set(true)
    }

    override fun getActiveBackend(): ComputeBackend {
        return currentSession?.activeBackend ?: ComputeBackend.NONE
    }

    override fun getLoadedSession(): LoadedModelSession? =
        currentSession?.takeIf { synthesizer.ownsRunningModel(it.modelId) }
}

class LocalDreamEngine(
    hardwareDetector: HardwareCapabilityDetector,
    downloadManager: ModelDownloadManager,
    synthesizer: LocalDreamImageSynthesizer
) : BaseOnDeviceEngine(
    engineId = "engine_local_dream",
    engineName = "Local Dream SD 1.5 Runtime (QNN / MNN)",
    engineVersion = "local-dream-pending-native",
    hardwareDetector = hardwareDetector,
    downloadManager = downloadManager,
    synthesizer = synthesizer
) {
    override fun checkSupport(
        hardware: HardwareProfile,
        model: AiModelSpec,
        hasVerifiedQnnBinary: Boolean
    ): EngineSupportReport {
        val eval = hardwareDetector.evaluateModelCompatibility(model, hardware, hasVerifiedQnnBinary)
        return EngineSupportReport(
            isSupported = eval.compatibilityStatus.canExecuteLocally,
            compatibilityStatus = eval.compatibilityStatus,
            selectedBackend = eval.activeOrRecommendedBackend,
            diagnosticMessage = eval.compatibilityReason
        )
    }
}

class SdxlCyberRealisticEngine(
    hardwareDetector: HardwareCapabilityDetector,
    downloadManager: ModelDownloadManager,
    synthesizer: LocalDreamImageSynthesizer
) : BaseOnDeviceEngine(
    engineId = "engine_sdxl_local_dream",
    engineName = "Local Dream SDXL Hybrid Engine (CLIP MNN + UNet/VAE QNN)",
    engineVersion = "local-dream-sdxl-pending-native",
    hardwareDetector = hardwareDetector,
    downloadManager = downloadManager,
    synthesizer = synthesizer
) {
    override fun checkSupport(
        hardware: HardwareProfile,
        model: AiModelSpec,
        hasVerifiedQnnBinary: Boolean
    ): EngineSupportReport {
        val eval = hardwareDetector.evaluateModelCompatibility(model, hardware, hasVerifiedQnnBinary)
        return EngineSupportReport(
            isSupported = eval.compatibilityStatus.canExecuteLocally,
            compatibilityStatus = eval.compatibilityStatus,
            selectedBackend = eval.activeOrRecommendedBackend,
            diagnosticMessage = eval.compatibilityReason
        )
    }
}

class FluxKleinEngine(
    hardwareDetector: HardwareCapabilityDetector,
    downloadManager: ModelDownloadManager,
    synthesizer: LocalDreamImageSynthesizer
) : BaseOnDeviceEngine(
    engineId = "engine_flux_klein",
    engineName = "Local Dream DiT Engine (libdit_engine.so — Klein / Z-Image / Qwen / Krea)",
    engineVersion = "local-dream-dit-pending-native",
    hardwareDetector = hardwareDetector,
    downloadManager = downloadManager,
    synthesizer = synthesizer
) {
    override fun checkSupport(
        hardware: HardwareProfile,
        model: AiModelSpec,
        hasVerifiedQnnBinary: Boolean
    ): EngineSupportReport {
        if (model.id.startsWith("custom_")) {
            // Custom profiles are experimental: bypass heuristic SoC/RAM/model
            // compatibility verdicts and let the real backend attempt the load.
            // Only objective prerequisites are checked here: an arm64 native
            // core + DiT engine, or a responding explicitly supported HTTP backend.
            val nativeDitReady = hardware.isArm64Supported &&
                hardware.hasNativeCoreExecutable &&
                hardware.hasDitEngineExecutable
            val externalReady = hardware.isLocalDreamHttpServerReachable &&
                model.supportedBackends.contains(ComputeBackend.LOCAL_DREAM_HTTP)
            val backend = when {
                nativeDitReady && model.supportedBackends.contains(ComputeBackend.QNN_HTP_NPU) ->
                    ComputeBackend.QNN_HTP_NPU
                externalReady -> ComputeBackend.LOCAL_DREAM_HTTP
                else -> ComputeBackend.NONE
            }
            val reason = when (backend) {
                ComputeBackend.QNN_HTP_NPU ->
                    "Custom DiT trial mode: runtime native và DiT engine có mặt. Khả năng tương thích tensor sẽ do native loader xác định."
                ComputeBackend.LOCAL_DREAM_HTTP ->
                    "Custom DiT trial mode: backend HTTP đang phản hồi. Danh tính model và tương thích tensor cần được xác nhận bằng lần chạy thực tế."
                else ->
                    "Chưa thể thử nạp: cần native ARM64 + DiT engine hoặc backend HTTP được hỗ trợ đang phản hồi."
            }
            return EngineSupportReport(
                isSupported = backend != ComputeBackend.NONE,
                compatibilityStatus = if (backend == ComputeBackend.NONE) {
                    ModelCompatibilityStatus.MISSING_RUNTIME
                } else {
                    ModelCompatibilityStatus.EXPERIMENTAL
                },
                selectedBackend = backend,
                diagnosticMessage = reason
            )
        }

        val eval = hardwareDetector.evaluateModelCompatibility(model, hardware, hasVerifiedQnnBinary)
        return EngineSupportReport(
            isSupported = eval.compatibilityStatus.canExecuteLocally,
            compatibilityStatus = eval.compatibilityStatus,
            selectedBackend = eval.activeOrRecommendedBackend,
            diagnosticMessage = eval.compatibilityReason
        )
    }
}

class EngineOrchestrator(
    private val hardwareDetector: HardwareCapabilityDetector,
    private val downloadManager: ModelDownloadManager,
    private val modelsRootDir: File,
    outputImagesDir: File,
    outputThumbsDir: File,
    nativeLibDirPath: String? = null,
    runtimeLibsDir: File? = null,
    appContext: android.content.Context? = null
) {
    val synthesizer = LocalDreamImageSynthesizer(
        outputImagesDir = outputImagesDir,
        outputThumbsDir = outputThumbsDir,
        nativeLibDirPath = nativeLibDirPath,
        runtimeLibsDir = runtimeLibsDir,
        appContext = appContext
    )

    private val engines: Map<String, ImageGenerationEngine> = listOf(
        LocalDreamEngine(hardwareDetector, downloadManager, synthesizer),
        SdxlCyberRealisticEngine(hardwareDetector, downloadManager, synthesizer),
        FluxKleinEngine(hardwareDetector, downloadManager, synthesizer)
    ).associateBy { it.engineId }

    private var activeEngine: ImageGenerationEngine? = null

    fun getEngineForModel(model: AiModelSpec): ImageGenerationEngine {
        return engines[model.engineId] ?: engines.values.first()
    }

    fun getAllEngines(): List<ImageGenerationEngine> = engines.values.toList()

    fun getLoadedSession(): LoadedModelSession? = activeEngine?.getLoadedSession()

    private val modelSwitchMutex = Mutex()

    suspend fun ensureModelLoaded(
        model: AiModelSpec,
        preferredBackend: ComputeBackend? = null,
        requestToken: String? = null,
        hardwareSnapshot: HardwareProfile? = null
    ): Result<LoadedModelSession> = modelSwitchMutex.withLock {
        // VLM activity is a real mutual-exclusion condition. A previous failed
        // unload, however, must not become a permanent deadlock: retry releasing
        // the image backend once and clear the latch only after cleanup succeeds.
        val executionGate = com.example.vlm.VlmExecutionGate
        if (executionGate.isVlmBusy()) {
            val reason = executionGate.imageLoadBlockReason()
                ?: "VLM đang sử dụng bộ nhớ; chưa thể nạp model ảnh."
            return@withLock Result.failure(IllegalStateException(reason))
        }
        // The dedicated upscaler keeps its QNN context resident for fast repeated
        // operations. Release it before a diffusion model claims HTP memory.
        synthesizer.releaseDedicatedUpscalerRuntime()
        val previousBlock = executionGate.imageLoadBlockReason()
        if (previousBlock != null) {
            EngineDiagnosticLogger.warn(
                "EngineOrchestrator",
                "Thử phục hồi khóa FAILED cũ bằng cách giải phóng backend: $previousBlock"
            )
            val cleanup = activeEngine?.unloadModel() ?: synthesizer.stopEmbeddedProcess()
            if (cleanup.isFailure) {
                val reason = cleanup.exceptionOrNull()?.message ?: previousBlock
                EngineDiagnosticLogger.error("EngineOrchestrator", "Phục hồi backend chưa thành công: $reason")
                return@withLock Result.failure(IllegalStateException(reason))
            }
            if (synthesizer.isEmbeddedProcessAlive()) {
                val reason = "Native backend vẫn đang chạy sau lần thử giải phóng; chưa thể nạp model khác."
                EngineDiagnosticLogger.error("EngineOrchestrator", reason)
                return@withLock Result.failure(IllegalStateException(reason))
            }
            activeEngine = null
            executionGate.clearFailedStateAfterVerifiedCleanup()
            EngineDiagnosticLogger.info("EngineOrchestrator", "Đã gỡ khóa FAILED sau khi xác nhận giải phóng backend.")
        }
        val targetEngine = getEngineForModel(model)
        val modelDir = File(modelsRootDir, model.id)

        val currentSession = activeEngine?.getLoadedSession()
        // Verify before reusing/switching an existing session so a broken target never
        // interrupts the currently running model. On a cold load, loadModel() performs
        // the same authoritative verification, so scanning the package here is redundant.
        if (activeEngine != null) {
            val diskVerify = withContext(Dispatchers.IO) {
                if (currentSession?.modelId == model.id) {
                    downloadManager.inspectModelInstallationFast(model, modelDir)
                } else {
                    downloadManager.verifyModelInstallationOnDisk(model, modelDir)
                }
            }
            if (!diskVerify.isValid) {
                val msg = diskVerify.failureReason
                    ?: "Model '${model.displayName}' chưa cài đặt hoặc thiếu file trọng số."
                EngineDiagnosticLogger.error("EngineOrchestrator", "Từ chối nạp ${model.displayName}: $msg")
                return@withLock Result.failure(IllegalStateException(msg))
            }
        }
        val hardware by lazy { hardwareSnapshot ?: hardwareDetector.inspectDevice() }
        if (currentSession != null && currentSession.modelId == model.id &&
            (model.id != CustomCheckpoints.WAI15 ||
                currentSession.activeBackend == CustomCheckpoints.waiBackend(hardware.isSm8750OrNewer, preferredBackend))
        ) {
            com.example.vlm.VlmExecutionGate.transitionTo(
                com.example.vlm.ModelSlotState.IDLE,
                ownerId = model.id,
                requestToken = requestToken
            )
            return@withLock Result.success(currentSession)
        }

        // Serializes switch requests. Stop old process and verify release before loading new.
        if (activeEngine != null) {
            com.example.vlm.VlmExecutionGate.transitionTo(
                com.example.vlm.ModelSlotState.STOPPING,
                ownerId = currentSession?.modelId,
                requestToken = requestToken
            )
            val stopped = activeEngine?.unloadModel()
            if (stopped?.isFailure == true) {
                val errMsg = stopped.exceptionOrNull()?.message ?: "Không giải phóng được model cũ."
                com.example.vlm.VlmExecutionGate.blockImages(errMsg)
                return@withLock Result.failure(stopped.exceptionOrNull()
                    ?: IllegalStateException(errMsg))
            }
            com.example.vlm.VlmExecutionGate.transitionTo(
                com.example.vlm.ModelSlotState.VERIFY_RELEASE,
                ownerId = currentSession?.modelId,
                requestToken = requestToken
            )
            activeEngine = null
        }

        com.example.vlm.VlmExecutionGate.transitionTo(
            com.example.vlm.ModelSlotState.IMAGE_LOADING,
            ownerId = model.id,
            requestToken = requestToken
        )
        val loadResult = targetEngine.loadModel(model, modelDir, hardware, preferredBackend)
        if (loadResult.isSuccess) {
            activeEngine = targetEngine
            com.example.vlm.VlmExecutionGate.transitionTo(
                com.example.vlm.ModelSlotState.IDLE,
                ownerId = model.id,
                requestToken = requestToken
            )
        } else {
            com.example.vlm.VlmExecutionGate.transitionTo(
                com.example.vlm.ModelSlotState.IDLE,
                ownerId = null,
                requestToken = requestToken,
                errorMessage = loadResult.exceptionOrNull()?.message
            )
        }
        return@withLock loadResult
    }

    suspend fun unloadAllModels(): Result<Unit> = modelSwitchMutex.withLock {
        val currentOwner = activeEngine?.getLoadedSession()?.modelId
        com.example.vlm.VlmExecutionGate.transitionTo(
            com.example.vlm.ModelSlotState.STOPPING,
            ownerId = currentOwner
        )
        for (engine in engines.values) {
            val result = engine.unloadModel()
            if (result.isFailure) {
                val errMsg = result.exceptionOrNull()?.message ?: "Lỗi giải phóng model."
                com.example.vlm.VlmExecutionGate.blockImages(errMsg)
                return@withLock result
            }
        }
        com.example.vlm.VlmExecutionGate.transitionTo(
            com.example.vlm.ModelSlotState.VERIFY_RELEASE,
            ownerId = currentOwner
        )
        activeEngine = null
        com.example.vlm.VlmExecutionGate.clearFailedStateAfterVerifiedCleanup()
        Result.success(Unit)
    }

    fun cancelActiveGeneration() {
        activeEngine?.cancelCurrentTask()
    }

    /**
     * Evaluates the 4 distinct native integration stages for the active or selected model:
     * 1. MODEL_AVAILABLE
     * 2. RUNTIME_PRESENT
     * 3. ENGINE_LOADED
     * 4. GENERATION_TESTED
     */
    fun evaluateNativeIntegrationChecklist(
        model: AiModelSpec,
        hardware: HardwareProfile
    ): com.example.modelcatalog.NativeIntegrationChecklist {
        val modelDir = File(modelsRootDir, model.id)
        val modelAvailable = com.example.modelcatalog.InstalledModelsRepository
            .verifyModelDirectoryOnDisk(model, modelDir)
        val runtimePresent = if (model.requiresSm8750ForDit) {
            (hardware.hasNativeCoreExecutable && hardware.hasDitEngineExecutable) || hardware.isLocalDreamHttpServerReachable
        } else {
            hardware.hasNativeCoreExecutable || hardware.isLocalDreamHttpServerReachable
        }
        val loadedSession = getLoadedSession()
        val engineLoaded = loadedSession != null && loadedSession.modelId == model.id
        val generationTested = engineLoaded && synthesizer.hasPassedGenerationSmokeTest

        val honestBanner = when {
            !runtimePresent -> "Chưa tích hợp engine native — cần build C++/QNN trên MacBook (libstable_diffusion_core.so / cổng 8081)."
            !modelAvailable -> "Đã có runtime native, nhưng model '${model.displayName}' chưa tải hoặc chưa xác minh đủ file trên bộ nhớ."
            !engineLoaded -> "Đã có model và runtime, nhưng engine chưa nạp model vào RAM/NPU (nhấn Nạp model hoặc Tạo ảnh)."
            !generationTested -> "Engine đã nạp '${model.displayName}' vào RAM/NPU — sẵn sàng chạy kiểm thử tạo ảnh đầu tiên."
            else -> "Đã xác minh đầy đủ 4 bước: Model hợp lệ • Runtime C++ có mặt • Đã nạp RAM/NPU • Đã tạo ảnh thành công."
        }

        return com.example.modelcatalog.NativeIntegrationChecklist(
            modelAvailable = modelAvailable,
            runtimePresent = runtimePresent,
            engineLoaded = engineLoaded,
            generationTested = generationTested,
            honestStatusBannerVi = honestBanner
        )
    }
}
