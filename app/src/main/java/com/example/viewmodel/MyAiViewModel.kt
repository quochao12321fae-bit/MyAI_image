package com.example.viewmodel

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.graphics.RectF
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.datalocal.AppPreferencesManager
import com.example.datalocal.BackendSelectionMode
import com.example.datalocal.ChatMessageEntity
import com.example.datalocal.ConversationEntity
import com.example.datalocal.ConversationSummaryEntity
import com.example.datalocal.GeneratedImageEntity
import com.example.datalocal.GenerationSkillEntity
import com.example.datalocal.ExplicitImageFeedback
import com.example.datalocal.MemoryFactEntity
import com.example.datalocal.MemoryScope
import com.example.datalocal.ModelDownloadManager
import com.example.datalocal.DitLoraRepository
import com.example.datalocal.MyAiDatabase
import com.example.datalocal.ReferenceImageAttachment
import com.example.datalocal.ResearchRecordEntity
import com.example.datalocal.SavedGenerationParameters
import com.example.datalocal.ThemeModePreference
import com.example.datalocal.UserAppSettings
import com.example.datalocal.WorkspaceContextRuleEntity
import com.example.datalocal.WorkspaceRepository
import com.example.engine.DiagnosticLogEntry
import com.example.engine.EngineDiagnosticLogger
import com.example.engine.EngineOrchestrator
import com.example.engine.GenerationProgress
import com.example.engine.GenerationRequest
import com.example.engine.retainLastSuccessfulGeneration
import com.example.engine.LocalDreamUpscalerManager
import com.example.engine.photoUpscalers
import com.example.engine.ReferenceSourceGuard
import com.example.engine.ImageEditRequest
import com.example.engine.LoadedModelSession
import com.example.llm.LocalLanguageModel
import com.example.llm.LocalLlmDiagnostics
import com.example.llm.OnDeviceLocalLlmService
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.ComputeBackend
import com.example.modelcatalog.HardwareCapabilityDetector
import com.example.modelcatalog.HardwareProfile
import com.example.modelcatalog.ModelArchitectureFamily
import com.example.modelcatalog.ModelCatalogRegistry
import com.example.modelcatalog.GenerationResolutionPolicy
import com.example.modelcatalog.HuggingFaceModelImporter
import com.example.modelcatalog.HuggingFaceModelImportPlan
import com.example.modelcatalog.HuggingFaceArchitecture
import com.example.modelcatalog.OpenSlot
import com.example.datalocal.OpenModelStore
import com.example.modelcatalog.CustomDitModelImporter
import com.example.modelcatalog.CustomDitImportPlan
import com.example.modelcatalog.LocalDreamModelConfig
import com.example.modelcatalog.ModelEvaluationResult
import com.example.modelcatalog.ModelInstallState
import com.example.modelcatalog.ModelRuntimeFamily
import com.example.modelcatalog.ModelSizeTier
import com.example.modelcatalog.ModelTaskCapability
import com.example.modelcatalog.NativeIntegrationChecklist
import com.example.modelcatalog.RuntimeFailureReason
import com.example.research.InternetResearchService
import com.example.research.ResearchSynthesisResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import com.example.ai.PromptRouteSettings
import com.example.ai.RequestConstraintPolicy
import com.example.ai.GenerationCommandInterpreter
import com.example.ai.MultilingualPromptFormParser
import com.example.datalocal.ImageGenerationExperienceEntity
import com.example.engine.InpaintMaskHistory
import com.example.engine.InpaintMaskStroke
import com.example.engine.PrecisionCompositor
import com.example.modelcatalog.InstalledModelsRepository
import com.example.quality.CheckStatus
import com.example.quality.ImageQualityEvaluator
import com.example.quality.QualityEvaluationReport
import com.example.research.CitationSource
import com.example.research.BraveKeyVault
import com.example.vlm.ModelSlotStatus
import com.example.vlm.VisualPlan
import com.example.vlm.VlmExecutionGate


enum class MainDestination(val title: String) {
    CHAT("Trò chuyện"),
    HISTORY("Lịch sử"),
    GALLERY("Thư viện"),
    MODELS("Model"),
    SCHEDULED("Đã lên lịch"),
    PLUGINS("Plugin"),
    SETTINGS("Cài đặt")
}

enum class ModelManagerTab(val label: String) {
    ALL_MODELS("Tất cả"),
    DOWNLOADABLE("Có thể tải"),
    INSTALLED("Đã cài đặt"),
    CUSTOM_MODELS("Custom"),
    DOWNLOADING("Đang tải"),
    LORAS("LoRA"),
    UPSCALERS("Upscale"),
    STORAGE("Bộ nhớ")
}

enum class ModelFilterCategory(val label: String) {
    ALL("Tất cả"),
    DOWNLOADABLE("Có thể tải"),
    INSTALLED("Đã cài đặt"),
    CPU_GPU_COMPATIBLE("CPU / GPU"),
    NPU_COMPATIBLE("NPU"),
    PHOTOREALISTIC("Chân thực"),
    IMAGE_EDITING("Sửa ảnh"),
    LIGHTWEIGHT("Nhẹ"),
    HEAVY("Nặng")
}

data class GenerationConfigUiState(
    val prompt: String = "",
    val negativePrompt: String = "",
    val width: Int = 256,
    val height: Int = 256,
    val steps: Int = 10,
    val guidanceScale: Float = 6.5f,
    val seedText: String = "",
    val useRandomSeed: Boolean = true,
    val sampler: String = "Euler a",
    val qualityMode: String = "Cân bằng",
    val editMode: ModelTaskCapability = ModelTaskCapability.TEXT_TO_IMAGE,
    val editStrength: Float = 0.65f,
    val preserveLayout: Boolean = false,
    val editLoraScale: Float = 1f,
    val inpaintMaskRect: RectF = RectF(0.25f, 0.25f, 0.75f, 0.75f),
    val inpaintMaskStrokes: List<InpaintMaskStroke> = emptyList(),
    val referenceAttachments: List<ReferenceImageAttachment> = emptyList(),
    val cropRatioOption: Pair<Int, Int>? = null
)

// Image-editing state belongs to the attached source, never to an empty composer.
internal fun GenerationConfigUiState.forCurrentSources(): GenerationConfigUiState {
    if (referenceAttachments.isNotEmpty()) return this
    return copy(
        editMode = ModelTaskCapability.TEXT_TO_IMAGE,
        preserveLayout = false,
        editLoraScale = 1f,
        inpaintMaskRect = RectF(0.25f, 0.25f, 0.75f, 0.75f),
        inpaintMaskStrokes = emptyList()
    )
}

/** A frozen review of the user's image request. No diffusion is started here. */
data class PromptPreflightUiState(
    val originalPrompt: String,
    val modelId: String,
    val modelName: String,
    val width: Int,
    val height: Int,
    val steps: Int,
    val cfg: Float,
    val sampler: String,
    val attachmentCount: Int,
    val approvedSources: List<ReferenceSourceGuard.Input>,
    val editMode: ModelTaskCapability,
    val editStrength: Float,
    val preserveLayout: Boolean = false,
    val editLoraScale: Float = 1f,
    val maskBounds: String,
    val negativePrompt: String,
    val llmStatusText: String,
    val analysisAvailable: Boolean,
    val analysisInProgress: Boolean = false,
    val requiresReview: Boolean = true,
    val suggestedPrompt: String? = null,
    val imageObservations: List<String> = emptyList(),
    val sceneSummary: String = "",
    val preservationRequirements: List<String> = emptyList(),
    val uncertainties: List<String> = emptyList(),
    val immutableTokens: List<String> = emptyList(),
    val webEvidence: List<CitationSource> = emptyList(),
    val webStatusText: String = "",
    val precisionNotices: List<String> = emptyList(),
    val exactPreservation: Boolean = false,
    val directMode: Boolean = false,
    val visualPlan: VisualPlan? = null,
    val applyPrecisionOverlay: Boolean = false,
    val similarExperiences: List<ImageGenerationExperienceEntity> = emptyList()
)


@OptIn(ExperimentalCoroutinesApi::class)
class MyAiViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext

    private val database = MyAiDatabase.getInstance(context)
    private val dao = database.myAiDao()

    val preferencesManager = AppPreferencesManager(context)
    val workspaceRepository = WorkspaceRepository(context, dao)
    val hardwareDetector = HardwareCapabilityDetector(context)
    val downloadManager = ModelDownloadManager(context, dao, viewModelScope)
    val researchService = InternetResearchService(dao, context = context)
    val localLlmService: LocalLanguageModel = OnDeviceLocalLlmService(context)

    val engineOrchestrator = EngineOrchestrator(
        hardwareDetector = hardwareDetector,
        downloadManager = downloadManager,
        modelsRootDir = downloadManager.modelsRootDir,
        outputImagesDir = workspaceRepository.workspaceImagesDir,
        outputThumbsDir = workspaceRepository.workspaceThumbsDir,
        nativeLibDirPath = context.applicationInfo.nativeLibraryDir,
        runtimeLibsDir = File(context.filesDir, "runtime_libs"),
        appContext = context
    )

    private val localDreamUpscalerManager = LocalDreamUpscalerManager(context)

    private val _isUpscaling = MutableStateFlow(false)
    val isUpscaling: StateFlow<Boolean> = _isUpscaling.asStateFlow()

    private val _isUpscalerPreparing = MutableStateFlow(false)
    val isUpscalerPreparing: StateFlow<Boolean> = _isUpscalerPreparing.asStateFlow()
    private var upscalerPreparationJob: Job? = null
    private var upscalerPreparationToken: Long = 0L
    private var preparingUpscalerModelId: String? = null

    private val _upscaleStatusMessage = MutableStateFlow<String?>(null)
    val upscaleStatusMessage: StateFlow<String?> = _upscaleStatusMessage.asStateFlow()

    private val _upscaleProgressPercent = MutableStateFlow<Int?>(null)
    val upscaleProgressPercent: StateFlow<Int?> = _upscaleProgressPercent.asStateFlow()

    fun dismissUpscaleStatusMessage() {
        _upscaleStatusMessage.value = null
        // A transient status toast may expire while inference is still active;
        // retain the real tile percentage until the upscale operation finishes.
        if (!_isUpscaling.value) _upscaleProgressPercent.value = null
    }

    val installedModelsRepository = InstalledModelsRepository(downloadManager)
    private val maskStrokeHistory = InpaintMaskHistory()
    private val _canUndoMask = MutableStateFlow(false)
    val canUndoMask: StateFlow<Boolean> = _canUndoMask.asStateFlow()
    private val _canRedoMask = MutableStateFlow(false)
    val canRedoMask: StateFlow<Boolean> = _canRedoMask.asStateFlow()

    val slotStatus: StateFlow<ModelSlotStatus> = VlmExecutionGate.slotStatus
    private val _latestQualityReport = MutableStateFlow<QualityEvaluationReport?>(null)
    val latestQualityReport: StateFlow<QualityEvaluationReport?> = _latestQualityReport.asStateFlow()

    val llmDiagnostics: StateFlow<LocalLlmDiagnostics> = localLlmService.diagnosticsFlow
    // MYAI_GENIEX_VLM_V1
    private val braveKeyVault = BraveKeyVault(context)
    private val _braveKeyConfigured = MutableStateFlow(braveKeyVault.isConfigured())
    val braveKeyConfigured: StateFlow<Boolean> = _braveKeyConfigured.asStateFlow()
    fun setBraveSearchKey(token: String) {
        try {
            braveKeyVault.save(token.trim())
            _braveKeyConfigured.value = true
            _statusBannerMessage.value = "Đã lưu khóa tìm kiếm Web bằng Android Keystore trên thiết bị này."
        } catch (e: Exception) {
            _statusBannerMessage.value = "Không lưu được khóa tìm kiếm: ${e.message}"
        }
    }
    fun removeBraveSearchKey() {
        braveKeyVault.clear()
        _braveKeyConfigured.value = false
        _statusBannerMessage.value = "Đã tắt tìm kiếm Brave; Wikipedia vẫn có thể được dùng."
    }
    private val explicitImageFeedback = ExplicitImageFeedback(context)
    private val _feedbackTick = MutableStateFlow(0)
    val feedbackTick: StateFlow<Int> = _feedbackTick.asStateFlow()

    fun imageFeedback(id: Long): Boolean? = explicitImageFeedback.rating(id)
    fun feedbackScore(modelId: String): Int = explicitImageFeedback.score(modelId)
    fun rateGeneratedImage(message: ChatMessageEntity, accurate: Boolean) {
        val id = message.generatedImageId ?: return
        explicitImageFeedback.rate(id, message.modelId, accurate)
        _feedbackTick.update { it + 1 }
        viewModelScope.launch {
            runCatching {
                workspaceRepository.rateLatestExperienceForPrompt(
                    userPrompt = message.promptText,
                    modelId = message.modelId,
                    rating = if (accurate) 1 else -1
                )
            }
        }
        _statusBannerMessage.value = if (accurate)
            "Đã ghi nhận ảnh đúng yêu cầu; lưu vào Bộ nhớ Kinh nghiệm cục bộ."
        else "Đã ghi nhận ảnh chưa đúng mô tả. Đây là phản hồi cục bộ, không huấn luyện lại model."
    }
    fun clearImageFeedback() {
        explicitImageFeedback.clearAll()
        _feedbackTick.update { it + 1 }
    }

    private val _currentDestination = MutableStateFlow(MainDestination.CHAT)
    val currentDestination: StateFlow<MainDestination> = _currentDestination.asStateFlow()

    private val _hardwareProfile = MutableStateFlow(hardwareDetector.inspectDevice())
    val hardwareProfile: StateFlow<HardwareProfile> = _hardwareProfile.asStateFlow()

    private val _activeModelId = MutableStateFlow(ModelCatalogRegistry.DEFAULT_MODEL_ID)
    val activeModelId: StateFlow<String> = _activeModelId.asStateFlow()

    private val _selectedInstalledModelId = MutableStateFlow("")
    val selectedInstalledModelId: StateFlow<String> = _selectedInstalledModelId.asStateFlow()


    private val _activeConversationId = MutableStateFlow<Long?>(null)
    val activeConversationId: StateFlow<Long?> = _activeConversationId.asStateFlow()

    private val _generationConfig = MutableStateFlow(GenerationConfigUiState())
    val generationConfig: StateFlow<GenerationConfigUiState> = _generationConfig.asStateFlow()
    val generationSkills: kotlinx.coroutines.flow.Flow<List<GenerationSkillEntity>> =
        dao.observeGenerationSkills()


    private val _loadingModelId = MutableStateFlow<String?>(null)
    val loadingModelId: StateFlow<String?> = _loadingModelId.asStateFlow()

    private val _promptPreflight = MutableStateFlow<PromptPreflightUiState?>(null)
    val promptPreflight: StateFlow<PromptPreflightUiState?> = _promptPreflight.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _isHiddenMode = MutableStateFlow(true)
    val isHiddenMode: StateFlow<Boolean> = _isHiddenMode.asStateFlow()
    private val wordmarkTaps = WordmarkTaps()

    // A sampler reaching 100% is not a finished image (decode and retries can still fail).
    private val _finishedImages = MutableStateFlow(0L)
    val finishedImages: StateFlow<Long> = _finishedImages.asStateFlow()

    private val _generationProgress = MutableStateFlow<GenerationProgress?>(null)
    val generationProgress: StateFlow<GenerationProgress?> = _generationProgress.asStateFlow()

    private val _loadedSession = MutableStateFlow<LoadedModelSession?>(null)
    val loadedSession: StateFlow<LoadedModelSession?> = _loadedSession.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    // Immediate mirror for a cap change while DataStore publishes its next snapshot.
    // Prevents a fast Submit tap from seeing the old cap after a 1.5K/2K preset was applied.
    private var resolutionCapOverride: Int? = null

    private val _diagnosticLogs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = _diagnosticLogs.asStateFlow()

    private val _catalogLoadError = MutableStateFlow<String?>(null)
    val catalogLoadError: StateFlow<String?> = _catalogLoadError.asStateFlow()

    // Research Mode states
    private val _isResearchModeEnabledInChat = MutableStateFlow(false)
    val isResearchModeEnabledInChat: StateFlow<Boolean> = _isResearchModeEnabledInChat.asStateFlow()

    private val _isResearchLoading = MutableStateFlow(false)
    val isResearchLoading: StateFlow<Boolean> = _isResearchLoading.asStateFlow()

    private val _latestResearchResult = MutableStateFlow<ResearchSynthesisResult?>(null)
    val latestResearchResult: StateFlow<ResearchSynthesisResult?> = _latestResearchResult.asStateFlow()

    // Model Manager Tabs & Filters
    private val _modelManagerTab = MutableStateFlow(ModelManagerTab.ALL_MODELS)
    val modelManagerTab: StateFlow<ModelManagerTab> = _modelManagerTab.asStateFlow()

    private val _modelFilter = MutableStateFlow(ModelFilterCategory.ALL)
    val modelFilter: StateFlow<ModelFilterCategory> = _modelFilter.asStateFlow()

    private val _selectedRuntimeFilter = MutableStateFlow(ModelRuntimeFamily.ALL)
    val selectedRuntimeFilter: StateFlow<ModelRuntimeFamily> = _selectedRuntimeFilter.asStateFlow()

    private val _selectedArchitectureFilter = MutableStateFlow(ModelArchitectureFamily.ALL)
    val selectedArchitectureFilter: StateFlow<ModelArchitectureFamily> = _selectedArchitectureFilter.asStateFlow()

    private val _selectedSizeFilter = MutableStateFlow(ModelSizeTier.ALL)
    val selectedSizeFilter: StateFlow<ModelSizeTier> = _selectedSizeFilter.asStateFlow()

    private val _selectedDetailModelId = MutableStateFlow<String?>(null)
    val selectedDetailModelId: StateFlow<String?> = _selectedDetailModelId.asStateFlow()

    private val _catalogVersionTick = MutableStateFlow(0)

    private val _modelSearchQuery = MutableStateFlow("")
    val modelSearchQuery: StateFlow<String> = _modelSearchQuery.asStateFlow()

    private val _gallerySearchQuery = MutableStateFlow("")
    val gallerySearchQuery: StateFlow<String> = _gallerySearchQuery.asStateFlow()

    private val _galleryModelFilter = MutableStateFlow<String?>(null)
    val galleryModelFilter: StateFlow<String?> = _galleryModelFilter.asStateFlow()

    private val _galleryFavoritesOnly = MutableStateFlow(false)
    val galleryFavoritesOnly: StateFlow<Boolean> = _galleryFavoritesOnly.asStateFlow()

    private val _fullScreenImage = MutableStateFlow<GeneratedImageEntity?>(null)
    val fullScreenImage: StateFlow<GeneratedImageEntity?> = _fullScreenImage.asStateFlow()

    // Memory & History Search states
    private val _memorySearchQuery = MutableStateFlow("")
    val memorySearchQuery: StateFlow<String> = _memorySearchQuery.asStateFlow()

    private val _chatMessageSearchResults = MutableStateFlow<List<ChatMessageEntity>>(emptyList())
    val chatMessageSearchResults: StateFlow<List<ChatMessageEntity>> = _chatMessageSearchResults.asStateFlow()

    private var activeGenerationJob: Job? = null

    val appSettings: StateFlow<UserAppSettings> = preferencesManager.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserAppSettings())

    val conversations: StateFlow<List<ConversationEntity>> = workspaceRepository.conversationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentMessages: StateFlow<List<ChatMessageEntity>> = _activeConversationId
        .flatMapLatest { convId ->
            if (convId == null) flowOf(emptyList())
            else workspaceRepository.observeMessages(convId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val workspaceRules: StateFlow<List<WorkspaceContextRuleEntity>> = workspaceRepository.workspaceRulesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val researchHistory: StateFlow<List<ResearchRecordEntity>> = workspaceRepository.researchRecordsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memoryFacts: StateFlow<List<MemoryFactEntity>> = workspaceRepository.memoryFactsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val generationExperiences: StateFlow<List<ImageGenerationExperienceEntity>> = workspaceRepository.generationExperiencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversationSummaries: StateFlow<List<ConversationSummaryEntity>> = workspaceRepository.conversationSummariesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())


    val filteredMemoryFacts: StateFlow<List<MemoryFactEntity>> = combine(
        memoryFacts,
        _memorySearchQuery
    ) { facts, query ->
        val q = query.trim()
        if (q.isEmpty()) {
            facts
        } else {
            facts.filter {
                it.factText.contains(q, ignoreCase = true) ||
                    it.category.contains(q, ignoreCase = true) ||
                    it.projectName.contains(q, ignoreCase = true) ||
                    it.sourceReferenceLabel.contains(q, ignoreCase = true)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val evaluatedModels: StateFlow<List<ModelEvaluationResult>> = combine(
        _hardwareProfile,
        workspaceRepository.installedModelsFlow,
        downloadManager.downloadStates,
        _loadedSession,
        combine(_loadingModelId, _isGenerating, _catalogVersionTick) { loadingId, generating, tick ->
            Triple(loadingId, generating, tick)
        }
    ) { hw, installedList, activeDownloads, loaded, (loadingId, generating, _) ->
        val installedMap = installedList.associateBy { it.modelId }
        val allCatalogSpecs = ModelCatalogRegistry.allModels
        if (allCatalogSpecs.isEmpty()) {
            _catalogLoadError.value = "Danh mục model trống hoặc chưa tải được dữ liệu."
        } else {
            _catalogLoadError.value = null
        }
        allCatalogSpecs.map { spec ->
            val dbRecord = installedMap[spec.id]
            val dlState = activeDownloads[spec.id]
            val diskVerify = downloadManager.inspectModelInstallationFast(spec)

            val baseEval = hardwareDetector.evaluateModelCompatibility(spec, hw, diskVerify.isValid)

            val installState = when {
                generating && loaded?.modelId == spec.id && diskVerify.isValid -> ModelInstallState.GENERATING
                loadingId == spec.id -> ModelInstallState.LOADING
                loaded?.modelId == spec.id && diskVerify.isValid -> ModelInstallState.READY
                dlState != null && (
                    dlState.state == ModelInstallState.DOWNLOADING ||
                        dlState.state == ModelInstallState.VERIFYING ||
                        dlState.state == ModelInstallState.PAUSED ||
                        dlState.state == ModelInstallState.ERROR
                    ) -> dlState.state
                diskVerify.isValid -> ModelInstallState.INSTALLED
                else -> ModelInstallState.NOT_INSTALLED
            }

            val resolvedFailureReason = when {
                dlState?.state == ModelInstallState.ERROR && dlState.failureCategory != RuntimeFailureReason.NONE -> dlState.failureCategory
                baseEval.runtimeFailureReason != RuntimeFailureReason.NONE &&
                    baseEval.runtimeFailureReason != RuntimeFailureReason.MODEL_NOT_DOWNLOADED -> baseEval.runtimeFailureReason
                diskVerify.isValid -> RuntimeFailureReason.NONE
                else -> diskVerify.failureCategory
            }

            baseEval.copy(
                runtimeFailureReason = resolvedFailureReason,
                verifiedFilesOnDisk = diskVerify.verifiedFiles,
                missingOrInvalidFilesOnDisk = diskVerify.missingOrInvalidFiles,
                installState = installState,
                downloadProgressPercent = dlState?.progressPercent
                    ?: if (diskVerify.isValid) 100 else 0,
                downloadedBytes = if (diskVerify.isValid) diskVerify.totalVerifiedBytes else (dlState?.downloadedBytes ?: 0L),
                downloadSpeedBytesPerSec = dlState?.speedBytesPerSec ?: 0L,
                localPath = if (diskVerify.isValid) downloadManager.getModelDir(spec.id).absolutePath else dbRecord?.localDirPath,
                verifiedSha256 = diskVerify.primarySha256 ?: dlState?.verifiedSha256,
                errorMessage = dlState?.errorMessage
            )
        }
    }.flowOn(Dispatchers.IO)
        // Keep the model inventory warm while the splash and first screen compose.
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val filteredModels: StateFlow<List<ModelEvaluationResult>> = combine(
        evaluatedModels,
        _modelManagerTab,
        _modelFilter,
        combine(_selectedRuntimeFilter, _selectedArchitectureFilter, _selectedSizeFilter) { r, a, s -> Triple(r, a, s) },
        _modelSearchQuery
    ) { models, tab, filter, (runtimeFilter, archFilter, sizeFilter), query ->
        models.filter { item ->
            val matchesQuery = ModelCatalogRegistry.matchesSearchQuery(item.spec, query)

            val isInstalledOrReady = item.installState == ModelInstallState.INSTALLED ||
                item.installState == ModelInstallState.READY ||
                item.installState == ModelInstallState.GENERATING

            val isDownloadingOrPaused = item.installState == ModelInstallState.DOWNLOADING ||
                item.installState == ModelInstallState.PAUSED ||
                item.installState == ModelInstallState.VERIFYING

            // Crucial fix: DOWNLOADABLE never hides models just because the device lacks NPU!
            val isDownloadableInCatalog = item.readinessMatrix.canDownload

            val matchesTab = when (tab) {
                ModelManagerTab.ALL_MODELS -> true
                ModelManagerTab.DOWNLOADABLE -> isDownloadableInCatalog
                ModelManagerTab.INSTALLED -> isInstalledOrReady
                ModelManagerTab.CUSTOM_MODELS -> item.spec.id.startsWith("custom_")
                ModelManagerTab.DOWNLOADING -> isDownloadingOrPaused || isDownloadableInCatalog
                ModelManagerTab.LORAS, ModelManagerTab.UPSCALERS, ModelManagerTab.STORAGE -> false // Utility tabs do not display catalog model cards.
            }

            val matchesRuntime = runtimeFilter == ModelRuntimeFamily.ALL || item.spec.runtimeFamily == runtimeFilter
            val matchesArch = archFilter == ModelArchitectureFamily.ALL || item.spec.architectureFamily == archFilter
            val matchesSize = sizeFilter == ModelSizeTier.ALL || item.spec.sizeTier == sizeFilter

            val matchesCategory = when (filter) {
                ModelFilterCategory.ALL -> true
                ModelFilterCategory.INSTALLED -> isInstalledOrReady
                ModelFilterCategory.DOWNLOADABLE -> isDownloadableInCatalog
                ModelFilterCategory.NPU_COMPATIBLE -> item.spec.supportedBackends.contains(ComputeBackend.QNN_HTP_NPU)
                ModelFilterCategory.CPU_GPU_COMPATIBLE -> item.spec.supportedBackends.any {
                    it == ComputeBackend.MNN_OPENCL_GPU || it == ComputeBackend.MNN_ARM_CPU
                }
                ModelFilterCategory.PHOTOREALISTIC -> item.spec.isPhotorealisticSpecialized
                ModelFilterCategory.IMAGE_EDITING -> item.spec.capabilities.contains(ModelTaskCapability.IMAGE_TO_IMAGE)
                ModelFilterCategory.LIGHTWEIGHT -> item.spec.isLightweight
                ModelFilterCategory.HEAVY -> !item.spec.isLightweight
            }
            matchesQuery && matchesTab && (tab == ModelManagerTab.CUSTOM_MODELS ||
                (matchesRuntime && matchesArch && matchesSize && matchesCategory))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredGalleryImages: StateFlow<List<GeneratedImageEntity>> = combine(
        workspaceRepository.galleryImagesFlow,
        _gallerySearchQuery,
        _galleryModelFilter,
        _galleryFavoritesOnly
    ) { images, query, modelFilter, favOnly ->
        images.filter { img ->
            val matchesQuery = query.isBlank() ||
                img.prompt.contains(query, ignoreCase = true) ||
                img.modelName.contains(query, ignoreCase = true) ||
                img.projectName.contains(query, ignoreCase = true)
            val matchesModel = modelFilter == null || img.modelId == modelFilter
            val matchesFav = !favOnly || img.isFavorite
            matchesQuery && matchesModel && matchesFav
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val installedEvaluatedModels: StateFlow<List<ModelEvaluationResult>> = combine(
        evaluatedModels,
        _catalogVersionTick
    ) { models, _ ->
        installedModelsRepository.filterSelectableInstalledModels(models)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            // Restore both remote imports and local Custom DiT profiles before scanning installed files.
            withContext(Dispatchers.IO) {
                val importSources = listOf(
                    File(context.filesDir, "huggingface_imports") to HuggingFaceModelImporter::restoreSpec,
                    File(context.filesDir, "custom_model_profiles") to CustomDitModelImporter::restore
                )
                importSources.forEach { (importedDir, restore) ->
                    importedDir.listFiles()
                        ?.filter { it.isFile && it.extension.equals("json", ignoreCase = true) }
                        .orEmpty()
                        .forEach { definitionFile ->
                            runCatching { restore(definitionFile.readText()).getOrThrow() }
                                .onSuccess { spec -> ModelCatalogRegistry.registerDynamicModel(spec) }
                                .onFailure { error ->
                                    EngineDiagnosticLogger.error(
                                        "CustomModelImport",
                                        "Không khôi phục được ${definitionFile.name}: ${error.message}"
                                    )
                                }
                        }
                }
            }
            _catalogVersionTick.update { it + 1 }
            workspaceRepository.seedDefaultWorkspaceRulesIfEmpty()

            // Resolve the visible model picker from cheap filesystem metadata first.
            // Full hashes are checked asynchronously and again before native model load.
            val settings = preferencesManager.settingsFlow.first()
            val diskInstalledSpecs = withContext(Dispatchers.IO) {
                installedModelsRepository.scanPotentialInstalledSpecsFast()
            }
            val resolvedId = when {
                settings.lastSelectedModelId.isNotBlank() && diskInstalledSpecs.any { it.id == settings.lastSelectedModelId } ->
                    settings.lastSelectedModelId
                settings.defaultModelId.isNotBlank() && diskInstalledSpecs.any { it.id == settings.defaultModelId } ->
                    settings.defaultModelId
                diskInstalledSpecs.isNotEmpty() -> diskInstalledSpecs.first().id
                else -> ""
            }
            _selectedInstalledModelId.value = resolvedId
            if (resolvedId.isNotBlank()) {
                _activeModelId.value = resolvedId
            }

            val initialConv = workspaceRepository.createOrGetInitialConversation(_activeModelId.value)
            _activeConversationId.value = initialConv.id

            val defaultSpec = ModelCatalogRegistry.findById(_activeModelId.value)
            if (defaultSpec != null) {
                applyModelDefaultParameters(defaultSpec)
            }
            EngineDiagnosticLogger.info(
                "AppInit",
                "Khởi tạo My AI hoàn tất. Đã kiểm tra tính toàn vẹn ổ đĩa (${ModelCatalogRegistry.allModels.size} model trong catalog, ${diskInstalledSpecs.size} đã cài đặt)."
            )
            refreshDiagnosticLogs()

            // Full SHA-256 catalog audits are intentionally user-triggered from
            // Model Manager refresh. Startup only performs metadata checks; the chosen
            // model is fully verified immediately before loading into the native runtime.
        }
    }


    fun setHiddenMode(enabled: Boolean) {
        _isHiddenMode.value = enabled
        wordmarkTaps.reset()
    }

    fun registerMyAiWordmarkTap() {
        if (wordmarkTaps.tap(SystemClock.elapsedRealtime())) setHiddenMode(!_isHiddenMode.value)
    }

    fun refreshDiagnosticLogs() {
        _diagnosticLogs.value = EngineDiagnosticLogger.getRecentLogs()
    }

    fun navigateTo(destination: MainDestination) {
        refreshDiagnosticLogs()
        _currentDestination.value = destination
    }

    fun refreshHardwareDiagnostics() {
        _hardwareProfile.value = hardwareDetector.inspectDevice()
        refreshDiagnosticLogs()
        _statusBannerMessage.value = "Đã cập nhật trạng thái thiết bị."
    }

    fun reloadModelCatalog() {
        viewModelScope.launch {
            try {
                _catalogLoadError.value = null
                _hardwareProfile.value = hardwareDetector.inspectDevice()
                downloadManager.auditAndPurgeInvalidInstallations()
                _catalogVersionTick.update { it + 1 }
                refreshDiagnosticLogs()
                _statusBannerMessage.value = "Đã làm mới danh mục (${ModelCatalogRegistry.allModels.size} model)."
            } catch (e: Exception) {
                _catalogLoadError.value = e.message ?: "Không thể tải danh mục model."
            }
        }
    }

    fun resetAllModelFilters() {
        _modelManagerTab.value = ModelManagerTab.ALL_MODELS
        _modelFilter.value = ModelFilterCategory.ALL
        _selectedRuntimeFilter.value = ModelRuntimeFamily.ALL
        _selectedArchitectureFilter.value = ModelArchitectureFamily.ALL
        _selectedSizeFilter.value = ModelSizeTier.ALL
    }

    fun dismissBanner() {
        _statusBannerMessage.value = null
    }

    /** The quick picker only loads installed models. A failed switch never advertises success. */
    private val _pendingLora = MutableStateFlow<String?>(null)
    val pendingLora = _pendingLora.asStateFlow()
    private var loraWaiter: Job? = null

    fun cancelLoraSwitch() {
        loraWaiter?.cancel()
        _pendingLora.value = null
    }

    fun enableCheckpointLora(target: AiModelSpec, installed: Boolean) {
        if (target.id != ModelCatalogRegistry.ID_ABSOLUTE_LORA &&
            target.id != ModelCatalogRegistry.ID_CYBER_XL_LORA) return
        val origin = _activeModelId.value
        cancelLoraSwitch()
        if (installed) {
            loadSelectedModel(target.id, enableLora = true)
            return
        }
        _pendingLora.value = target.id
        downloadOrResumeModel(target)
        loraWaiter = viewModelScope.launch {
            try {
                downloadManager.awaitModelDownload(target.id)
                val ready = withContext(Dispatchers.IO) {
                    downloadManager.inspectModelInstallationFast(target).isValid
                }
                if (ready && origin == _activeModelId.value && _pendingLora.value == target.id) {
                    loadSelectedModel(target.id, enableLora = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _statusBannerMessage.value = "Không kiểm tra được bản LoRA: ${error.message}"
            } finally {
                if (isActive) _pendingLora.value = null
            }
        }
    }

    fun selectActiveModel(modelId: String) {
        cancelLoraSwitch()
        loadSelectedModel(modelId, enableLora = false)
    }

    private fun loadSelectedModel(modelId: String, enableLora: Boolean) {
        val spec = ModelCatalogRegistry.findById(modelId) ?: return
        if (_isUpscaling.value || _isGenerating.value || _editingCustom.value || _loadingModelId.value != null || activeGenerationJob?.isActive == true) {
            _statusBannerMessage.value = "Đang có tác vụ khác. Hãy thử chuyển model khi tác vụ kết thúc."
            return
        }
        if (_loadedSession.value?.modelId == modelId) {
            _statusBannerMessage.value = "${spec.displayName} đang hoạt động."
            return
        }
        // Acquire the visible busy state synchronously, before creating a coroutine.
        // Repeated rapid taps cannot launch two competing native processes.
        _loadingModelId.value = modelId
        viewModelScope.launch {
            try {
                val loraRepo = if (enableLora) withContext(Dispatchers.IO) {
                    val repo = DitLoraRepository(downloadManager.getModelDir(modelId))
                    check(repo.quickList().isNotEmpty()) { "Không có LoRA tương thích để bật." }
                    repo
                } else null
                val backend = resolvePreferredBackend(appSettings.value.backendSelectionMode)
                // Do not clear the old label until the orchestrator confirms shutdown.
                val loadRes = engineOrchestrator.ensureModelLoaded(spec, backend)
                loadRes.onSuccess { session ->
                    var loraError: String? = null
                    if (loraRepo != null) {
                        try {
                            withContext(Dispatchers.IO) { loraRepo.setUseLoraEnabled(true) }
                        } catch (error: java.io.IOException) {
                            loraError = "Đã nạp model nhưng không lưu được công tắc LoRA: ${error.message}"
                        }
                    }
                    _loadedSession.value = session
                    _activeModelId.value = spec.id
                    _selectedInstalledModelId.value = spec.id
                    preferencesManager.setLastSelectedModelId(spec.id)
                    applyModelDefaultParameters(spec)
                    val currentConfig = _generationConfig.value
                    if (currentConfig.referenceAttachments.isNotEmpty()) {
                        val nextMode = when {
                            currentConfig.editMode == ModelTaskCapability.INPAINT_MASK &&
                                spec.capabilities.contains(ModelTaskCapability.INPAINT_MASK) ->
                                ModelTaskCapability.INPAINT_MASK
                            currentConfig.referenceAttachments.size > 1 &&
                                spec.capabilities.contains(ModelTaskCapability.MULTI_REFERENCE) ->
                                ModelTaskCapability.MULTI_REFERENCE
                            spec.capabilities.contains(ModelTaskCapability.IMAGE_TO_IMAGE) ->
                                ModelTaskCapability.IMAGE_TO_IMAGE
                            else -> ModelTaskCapability.TEXT_TO_IMAGE
                        }
                        _generationConfig.update { it.copy(editMode = nextMode) }
                        if (currentConfig.referenceAttachments.size > spec.parameterSpec.maxReferenceImages) {
                            _statusBannerMessage.value = spec.displayName + " chỉ nhận tối đa " +
                                spec.parameterSpec.maxReferenceImages + " ảnh tham chiếu. Hãy xóa bớt ảnh trước khi tạo."
                        }
                    }
                    _activeConversationId.value?.let { id ->
                        workspaceRepository.updateConversationModel(id, modelId)
                    }
                    _statusBannerMessage.value = loraError ?: "Đã nạp ${spec.displayName} (${session.activeBackend.shortLabel})."
                }.onFailure { error ->
                    // Engine may have released the old session before the new one failed.
                    _loadedSession.value = engineOrchestrator.getLoadedSession()
                    if (modelId.startsWith("custom_")) EngineDiagnosticLogger.error("CustomModel", "$modelId: ${error.message}")
                    _statusBannerMessage.value = "Chuyển model không thành công: ${error.message}"
                }
                refreshDiagnosticLogs()
            } catch (e: Exception) {
                _loadedSession.value = engineOrchestrator.getLoadedSession()
                _statusBannerMessage.value = "Lỗi chuyển mô hình: ${e.message}"
                refreshDiagnosticLogs()
            } finally {
                _loadingModelId.value = null
            }
        }
    }


    private suspend fun applyModelDefaultParameters(spec: AiModelSpec) {
        val p = spec.parameterSpec
        val configuredCap = maxOf(
            appSettings.value.maxResolutionCap,
            resolutionCapOverride ?: 0
        )
        // SD1.5 NPU needs its fixed 512 graph; SDXL NPU always emits with a 1024 long edge.
        val minimumRequiredCap = when (spec.localDreamBackendType) {
            "sd15npu" -> 512
            "sdxl", "sdxlmnn" -> 1024
            else -> 128
        }
        val cap = maxOf(configuredCap, minimumRequiredCap)
        if (cap > configuredCap) {
            resolutionCapOverride = cap
            preferencesManager.setMaxResolutionCap(cap)
            _statusBannerMessage.value =
                "Đã nâng giới hạn độ phân giải lên " + cap + " px vì " + spec.displayName + " cần kích thước tối thiểu này."
        }
        // Local Dream's distilled SDXL packages bundle their own defaults in config.json.
        // Respect them for DMD2, while other built-ins retain their explicit code defaults.
        val downloadedDefaults = if (spec.id.endsWith("_dmd2")) {
            LocalDreamModelConfig.read(downloadManager.getModelDir(spec.id))
        } else null
        val preferredSteps = preferencesManager.getPreferredModelSteps(spec.id)
            ?.takeIf { it in p.minSteps..p.maxSteps }
        val saved = preferencesManager.getSavedGenerationParameters(spec.id)
        val savedDimensionsValid = saved != null &&
            saved.width in 128..cap && saved.height in 128..cap &&
            saved.width % 8 == 0 && saved.height % 8 == 0
        val savedEditMode = saved?.editMode
            ?.let { runCatching { ModelTaskCapability.valueOf(it) }.getOrNull() }
            ?.takeIf { spec.capabilities.contains(it) }

        _generationConfig.update { current ->
            current.copy(
                width = if (savedDimensionsValid) saved!!.width else p.defaultWidth.coerceAtMost(cap),
                height = if (savedDimensionsValid) saved!!.height else p.defaultHeight.coerceAtMost(cap),
                steps = saved?.steps?.takeIf { it in p.minSteps..p.maxSteps }
                    ?: preferredSteps ?: downloadedDefaults?.steps ?: p.defaultSteps,
                guidanceScale = saved?.guidanceScale?.takeIf {
                    it.isFinite() && it in p.minGuidanceScale..p.maxGuidanceScale
                } ?: downloadedDefaults?.cfg ?: p.defaultGuidanceScale,
                seedText = saved?.seedText ?: current.seedText,
                useRandomSeed = saved?.useRandomSeed ?: current.useRandomSeed,
                sampler = saved?.sampler?.takeIf { it in p.supportedSamplers }
                    ?: downloadedDefaults?.scheduler ?: p.defaultSampler,
                qualityMode = saved?.qualityMode?.takeIf { it.isNotBlank() } ?: current.qualityMode,
                editMode = savedEditMode ?: if (spec.capabilities.contains(current.editMode))
                    current.editMode else ModelTaskCapability.IMAGE_TO_IMAGE,
                editStrength = saved?.editStrength?.takeIf { it.isFinite() && it in 0.05f..1f }
                    ?: current.editStrength,
                cropRatioOption = if (
                    saved?.cropRatioWidth != null && saved.cropRatioHeight != null
                ) saved.cropRatioWidth to saved.cropRatioHeight else current.cropRatioOption
            ).forCurrentSources()
        }
    }

    fun startNewConversation(projectName: String = "Workspace Chung") {
        viewModelScope.launch {
            val newId = workspaceRepository.createNewConversation(
                title = "Hội thoại mới",
                projectName = projectName,
                activeModelId = _activeModelId.value
            )
            _activeConversationId.value = newId
            _currentDestination.value = MainDestination.CHAT
        }
    }

    fun renameConversation(conversationId: Long, newTitle: String) {
        if (newTitle.isBlank()) return
        viewModelScope.launch {
            runCatching { workspaceRepository.renameConversation(conversationId, newTitle) }
                .onFailure { _statusBannerMessage.value = "Không thể đổi tên: ${it.message}" }
        }
    }

    fun deleteConversations(conversationIds: Set<Long>) {
        if (conversationIds.isEmpty()) return
        viewModelScope.launch {
            var deleted = 0
            conversationIds.forEach { id ->
                runCatching { workspaceRepository.deleteConversationSafely(id) }
                    .onSuccess { deleted++ }
            }
            if (_activeConversationId.value in conversationIds) {
                val remaining = workspaceRepository.conversationsFlow.first().firstOrNull()
                _activeConversationId.value = remaining?.id
                    ?: workspaceRepository.createOrGetInitialConversation(_activeModelId.value).id
            }
            _statusBannerMessage.value = "Đã xóa $deleted/${conversationIds.size} hội thoại."
        }
    }

    fun toggleConversationPin(conversation: ConversationEntity) {
        viewModelScope.launch {
            val pinned = !conversation.isPinned
            runCatching { dao.setConversationPinned(conversation.id, pinned) }
                .onSuccess {
                    _statusBannerMessage.value = if (pinned) {
                        "Đã ghim cuộc trò chuyện: ${conversation.title}"
                    } else {
                        "Đã bỏ ghim cuộc trò chuyện: ${conversation.title}"
                    }
                }
                .onFailure {
                    _statusBannerMessage.value = "Không thể cập nhật ghim hội thoại: ${it.message}"
                }
        }
    }

    fun openConversation(conversation: ConversationEntity) {
        _activeConversationId.value = conversation.id
        _currentDestination.value = MainDestination.CHAT
    }

    fun deleteConversation(conversationId: Long) {
        viewModelScope.launch {
            workspaceRepository.deleteConversationSafely(conversationId)
            if (_activeConversationId.value == conversationId) {
                val remaining = conversations.value.firstOrNull { it.id != conversationId }
                if (remaining != null) {
                    _activeConversationId.value = remaining.id
                } else {
                    val created = workspaceRepository.createOrGetInitialConversation(_activeModelId.value)
                    _activeConversationId.value = created.id
                }
            }
        }
    }

    // Reusable generation skills. Applying a skill changes only the live form;
    // saving/overwriting is always an explicit, separate action.
    fun saveGenerationSkill(name: String, modelId: String, config: GenerationConfigUiState, existingId: String? = null) {
        val cleanName = name.trim().take(80)
        if (cleanName.isBlank()) {
            _statusBannerMessage.value = "Hãy nhập tên Skill trước khi lưu."
            return
        }
        if (modelId != _activeModelId.value) {
            _statusBannerMessage.value = "Model đang hoạt động đã thay đổi. Không thể lưu Skill cho model khác."
            return
        }
        val now = System.currentTimeMillis()
        val skill = GenerationSkillEntity(
            id = existingId ?: java.util.UUID.randomUUID().toString(),
            name = cleanName,
            modelId = modelId,
            prompt = config.prompt,
            negativePrompt = config.negativePrompt,
            width = config.width,
            height = config.height,
            steps = config.steps,
            guidanceScale = config.guidanceScale,
            seedText = config.seedText,
            useRandomSeed = config.useRandomSeed,
            sampler = config.sampler,
            qualityMode = config.qualityMode,
            editMode = config.editMode.name,
            editStrength = config.editStrength,
            cropRatioWidth = config.cropRatioOption?.first,
            cropRatioHeight = config.cropRatioOption?.second,
            createdAt = now,
            updatedAt = now
        )
        viewModelScope.launch {
            runCatching { dao.upsertGenerationSkill(skill) }
                .onSuccess { _statusBannerMessage.value = if (existingId == null) "Đã lưu Skill “$cleanName”." else "Đã cập nhật Skill “$cleanName”." }
                .onFailure { _statusBannerMessage.value = "Không lưu được Skill: ${it.message}" }
        }
    }

    fun applyGenerationSkill(skill: GenerationSkillEntity): Boolean {
        if (skill.modelId != _activeModelId.value) {
            val savedModel = ModelCatalogRegistry.findById(skill.modelId)?.displayName ?: skill.modelId
            val activeModel = ModelCatalogRegistry.findById(_activeModelId.value)?.displayName ?: _activeModelId.value
            _statusBannerMessage.value = "Skill này dành cho $savedModel, model hiện tại là $activeModel. Hãy chuyển đúng model trước."
            return false
        }
        val editMode = runCatching { ModelTaskCapability.valueOf(skill.editMode) }
            .getOrDefault(ModelTaskCapability.IMAGE_TO_IMAGE)
        _generationConfig.update { current ->
            current.copy(
                prompt = skill.prompt,
                negativePrompt = skill.negativePrompt,
                width = skill.width,
                height = skill.height,
                steps = skill.steps,
                guidanceScale = skill.guidanceScale,
                seedText = skill.seedText,
                useRandomSeed = skill.useRandomSeed,
                sampler = skill.sampler,
                qualityMode = skill.qualityMode,
                editMode = editMode,
                editStrength = skill.editStrength,
                cropRatioOption = if (skill.cropRatioWidth != null && skill.cropRatioHeight != null)
                    skill.cropRatioWidth to skill.cropRatioHeight else null
                // Keep currently attached reference images; skills never replace user attachments.
            ).forCurrentSources()
        }
        _statusBannerMessage.value = "Đã nạp Skill “${skill.name}” vào form. Chỉnh sửa form không làm đổi Skill đã lưu."
        return true
    }

    fun deleteGenerationSkill(skillId: String) {
        viewModelScope.launch {
            runCatching { dao.deleteGenerationSkill(skillId) }
                .onFailure { _statusBannerMessage.value = "Không xóa được Skill: ${it.message}" }
        }
    }

    // Prompt & Parameter updates
    fun updatePrompt(text: String) {
        _generationConfig.update { it.copy(prompt = text) }
    }

    fun updateNegativePrompt(text: String) {
        _generationConfig.update { it.copy(negativePrompt = text) }
    }

    fun updateResolution(width: Int, height: Int) {
        val spec = ModelCatalogRegistry.findById(_activeModelId.value) ?: return
        val supportsCustomResolution = GenerationResolutionPolicy.supportsCustomDimensions(spec)
        val validationError = GenerationResolutionPolicy.validate(spec, width, height)
        if (validationError != null) {
            _statusBannerMessage.value = validationError
            return
        }

        val currentCap = maxOf(appSettings.value.maxResolutionCap, resolutionCapOverride ?: 0)
        val modelMaxDimension = GenerationResolutionPolicy.maxDimension(spec)
        val requestedCap = maxOf(width, height)
        if (supportsCustomResolution && requestedCap > currentCap && requestedCap <= modelMaxDimension) {
            // Raise the shared cap to the next standard tier, while preserving the
            // exact custom width/height selected for this generation.
            val nextStandardCap = listOf(512, 768, 1024, 1536, 2048)
                .firstOrNull { it >= requestedCap && it <= modelMaxDimension }
                ?: modelMaxDimension
            resolutionCapOverride = nextStandardCap
            _generationConfig.update { it.copy(width = width, height = height) }
            viewModelScope.launch {
                preferencesManager.setMaxResolutionCap(nextStandardCap)
                _statusBannerMessage.value =
                    "Đã nâng giới hạn độ phân giải lên $nextStandardCap px để dùng kích thước $width×$height."
            }
            return
        }

        if (width > currentCap || height > currentCap) {
            _statusBannerMessage.value =
                "Kích thước vượt giới hạn hiện tại $currentCap px. Hãy tăng giới hạn trong Cài đặt."
            return
        }
        _generationConfig.update { it.copy(width = width, height = height) }
    }

    fun updateSteps(steps: Int) {
        val p = ModelCatalogRegistry.findById(_activeModelId.value)?.parameterSpec ?: return
        _generationConfig.update { it.copy(steps = steps.coerceIn(p.minSteps, p.maxSteps)) }
    }

    fun setPreferredStepsForActiveModel() {
        val spec = ModelCatalogRegistry.findById(_activeModelId.value) ?: return
        val steps = _generationConfig.value.steps.coerceIn(spec.parameterSpec.minSteps, spec.parameterSpec.maxSteps)
        viewModelScope.launch {
            preferencesManager.setPreferredModelSteps(spec.id, steps)
            _statusBannerMessage.value = "Đã lưu $steps bước mặc định riêng cho ${spec.displayName}."
        }
    }

    fun resetPreferredStepsForActiveModel() {
        val spec = ModelCatalogRegistry.findById(_activeModelId.value) ?: return
        viewModelScope.launch {
            preferencesManager.setPreferredModelSteps(spec.id, null)
            applyModelDefaultParameters(spec)
            _statusBannerMessage.value = "Đã khôi phục thông số mặc định của ${spec.displayName}."
        }
    }

    fun updateGuidanceScale(cfg: Float) {
        _generationConfig.update { it.copy(guidanceScale = cfg) }
    }

    fun updateSeedConfig(seedText: String, useRandom: Boolean) {
        _generationConfig.update { it.copy(seedText = seedText, useRandomSeed = useRandom) }
    }

    fun updateSampler(sampler: String) {
        _generationConfig.update { it.copy(sampler = sampler) }
    }

    fun updateQualityMode(mode: String) {
        val preset = com.example.modelcatalog.illustrationPresets(_activeModelId.value).find { it.mode == mode }
        _generationConfig.update {
            if (preset == null) it.copy(qualityMode = mode)
            else it.copy(qualityMode = mode, steps = preset.steps, guidanceScale = preset.cfg, sampler = preset.sampler)
        }
    }

    fun updateEditMode(mode: ModelTaskCapability) {
        _generationConfig.update { it.copy(editMode = mode).forCurrentSources() }
    }

    fun updateEditLoraScale(scale: Float) {
        _generationConfig.update { it.copy(editLoraScale = scale.coerceIn(.75f, 1.25f)) }
    }

    fun updatePreserveLayout(enabled: Boolean) {
        _generationConfig.update { it.copy(preserveLayout = enabled) }
    }

    fun updateEditStrength(strength: Float) {
        _generationConfig.update { it.copy(editStrength = strength) }
    }

    /** Retained for legacy rectangular-mask callers; the image painter is preferred. */
    fun updateInpaintMaskRect(left: Float, top: Float, right: Float, bottom: Float) {
        val nextRect = com.example.engine.MaskEditHistory.sanitize(RectF(left, top, right, bottom))
        maskStrokeHistory.reset()
        _canUndoMask.value = false
        _canRedoMask.value = false
        _generationConfig.update { it.copy(inpaintMaskRect = nextRect, inpaintMaskStrokes = emptyList()) }
    }

    fun addInpaintMaskStroke(stroke: InpaintMaskStroke) {
        val next = maskStrokeHistory.add(stroke)
        _canUndoMask.value = maskStrokeHistory.canUndo
        _canRedoMask.value = maskStrokeHistory.canRedo
        _generationConfig.update { it.copy(inpaintMaskStrokes = next) }
    }

    fun undoMaskRect() {
        val previous = maskStrokeHistory.undo()
        _canUndoMask.value = maskStrokeHistory.canUndo
        _canRedoMask.value = maskStrokeHistory.canRedo
        _generationConfig.update { it.copy(inpaintMaskStrokes = previous) }
    }

    fun redoMaskRect() {
        val next = maskStrokeHistory.redo()
        _canUndoMask.value = maskStrokeHistory.canUndo
        _canRedoMask.value = maskStrokeHistory.canRedo
        _generationConfig.update { it.copy(inpaintMaskStrokes = next) }
    }

    /** Restore the default rectangular selection and clear all freehand strokes. */
    fun resetMaskRect() {
        val empty = maskStrokeHistory.reset()
        _canUndoMask.value = false
        _canRedoMask.value = false
        _generationConfig.update {
            it.copy(
                inpaintMaskRect = RectF(0.25f, 0.25f, 0.75f, 0.75f),
                inpaintMaskStrokes = empty
            )
        }
    }


    fun setCropRatioForUpload(ratio: Pair<Int, Int>?) {
        _generationConfig.update { it.copy(cropRatioOption = ratio) }
    }

    fun attachReferenceImageUri(uri: Uri) {
        viewModelScope.launch {
            val cropRatio = _generationConfig.value.cropRatioOption
            val result = workspaceRepository.importAndPrepareReferenceImage(uri, cropRatio)
            result.onSuccess { attachment ->
                val spec = ModelCatalogRegistry.findById(_activeModelId.value)
                val supportsMulti = spec?.capabilities?.contains(ModelTaskCapability.MULTI_REFERENCE) == true
                val maxReferences = spec?.parameterSpec?.maxReferenceImages?.coerceAtLeast(1) ?: 1
                _generationConfig.update { current ->
                    val updatedList = if (supportsMulti) {
                        (current.referenceAttachments + attachment).takeLast(maxReferences)
                    } else {
                        listOf(attachment)
                    }
                    val nextEditMode = if (updatedList.size > 1 && supportsMulti) {
                        ModelTaskCapability.MULTI_REFERENCE
                    } else {
                        ModelTaskCapability.IMAGE_TO_IMAGE
                    }
                    if (supportsMulti && current.referenceAttachments.size >= maxReferences) {
                        _statusBannerMessage.value = "Model chỉ nhận tối đa " + maxReferences + " ảnh tham chiếu; ảnh cũ nhất đã được thay bằng ảnh mới."
                    } else if (!supportsMulti && current.referenceAttachments.isNotEmpty()) {
                        _statusBannerMessage.value = "Model này chỉ nhận 1 ảnh tham chiếu; ảnh trước đã được thay thế."
                    }
                    val imageChanged = updatedList.singleOrNull()?.internalPath != current.referenceAttachments.singleOrNull()?.internalPath
                    if (imageChanged) {
                        maskStrokeHistory.reset()
                        _canUndoMask.value = false
                        _canRedoMask.value = false
                    }
                    current.copy(
                        referenceAttachments = updatedList,
                        editMode = nextEditMode,
                        inpaintMaskStrokes = if (imageChanged) emptyList() else current.inpaintMaskStrokes
                    )
                }
            }.onFailure { err ->
                _statusBannerMessage.value = err.message ?: "Lỗi khi xử lý ảnh tham chiếu."
            }
        }
    }

    fun useGeneratedImageAsReference(imagePath: String, mode: ModelTaskCapability = ModelTaskCapability.IMAGE_TO_IMAGE) {
        val file = File(imagePath)
        if (!file.exists()) {
            _statusBannerMessage.value = "Tệp ảnh gốc không còn tồn tại."
            return
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            _statusBannerMessage.value = "Không đọc được kích thước ảnh đã tạo."
            return
        }
        val attachment = ReferenceImageAttachment(
            internalPath = file.absolutePath,
            originalName = file.name,
            width = bounds.outWidth,
            height = bounds.outHeight,
            fileSizeKb = (file.length() / 1024L).coerceAtLeast(1L),
            aspectRatioLabel = GenerationResolutionPolicy.normalizedAspectRatio(bounds.outWidth, bounds.outHeight)
        )
        maskStrokeHistory.reset()
        _canUndoMask.value = false
        _canRedoMask.value = false
        _generationConfig.update {
            it.copy(
                referenceAttachments = listOf(attachment),
                editMode = mode,
                inpaintMaskStrokes = emptyList()
            )
        }
        _currentDestination.value = MainDestination.CHAT
        _statusBannerMessage.value = "Đã chọn ảnh làm tham chiếu (${mode.label})."
    }

    fun removeReferenceAttachment(path: String) {
        if (_generationConfig.value.referenceAttachments.all { it.internalPath == path }) {
            clearReferenceAttachments()
            return
        }
        _generationConfig.update { current ->
            val remaining = current.referenceAttachments.filterNot { it.internalPath == path }
            val imageChanged = remaining.singleOrNull()?.internalPath != current.referenceAttachments.singleOrNull()?.internalPath
            if (imageChanged) {
                maskStrokeHistory.reset()
                _canUndoMask.value = false
                _canRedoMask.value = false
            }
            current.copy(
                referenceAttachments = remaining,
                editMode = if (remaining.size <= 1 && current.editMode == ModelTaskCapability.MULTI_REFERENCE) {
                    ModelTaskCapability.IMAGE_TO_IMAGE
                } else current.editMode,
                inpaintMaskStrokes = if (imageChanged) emptyList() else current.inpaintMaskStrokes
            )
        }
    }

    fun clearReferenceAttachments() {
        maskStrokeHistory.reset()
        _canUndoMask.value = false
        _canRedoMask.value = false
        _generationConfig.update { it.copy(referenceAttachments = emptyList()).forCurrentSources() }
    }

    // Online Research Mode
    fun toggleResearchModeInChat(enabled: Boolean) {
        if (enabled && (appSettings.value.offlineModeOnly || !appSettings.value.allowInternetResearch)) {
            _statusBannerMessage.value = "Tìm kiếm Internet đang tắt trong Cài đặt."
            return
        }
        _isResearchModeEnabledInChat.value = enabled
    }

    fun runInternetResearch(queryOverride: String? = null) {
        val query = (queryOverride ?: _generationConfig.value.prompt).trim()
        val spec = ModelCatalogRegistry.findById(_activeModelId.value) ?: return
        viewModelScope.launch {
            _isResearchLoading.value = true
            val result = researchService.researchAndBuildPrompt(
                userQuery = query,
                targetModel = spec,
                isOfflineModeEnabled = appSettings.value.offlineModeOnly,
                isInternetResearchAllowed = appSettings.value.allowInternetResearch
            )
            _isResearchLoading.value = false
            result.onSuccess { synthesis ->
                _latestResearchResult.value = synthesis
            }.onFailure { err ->
                _statusBannerMessage.value = err.message
            }
        }
    }

    fun applyResearchPromptToComposer(synthesis: ResearchSynthesisResult) {
        _generationConfig.update {
            it.copy(
                prompt = synthesis.structuredPromptForModel,
                negativePrompt = if (synthesis.suggestedNegativePrompt.isNotBlank()) synthesis.suggestedNegativePrompt else it.negativePrompt
            )
        }
        _statusBannerMessage.value = "Đã áp dụng Prompt gợi ý."
    }

    fun dismissResearchResult() {
        _latestResearchResult.value = null
    }

    /**
     * Opens a mandatory review before any image model is loaded. A native LLM is NOT assumed.
     * This form is explicit and does not invent unseen objects or alter the prompt.
     */
    suspend fun requestPromptPreflight(): Boolean {
        if (_isGenerating.value || _isUpscaling.value || _isUpscalerPreparing.value || _editingCustom.value || _loadingModelId.value != null) {
            _statusBannerMessage.value = when {
                _isUpscaling.value -> "AI Upscale đang sử dụng bộ xử lý cục bộ. Hãy đợi hoàn tất trước khi gửi yêu cầu tạo ảnh."
                _isUpscalerPreparing.value -> "Đang khởi tạo model Upscale đã chọn; hãy đợi hoàn tất trước khi nạp model tạo ảnh."
                else -> return false
            }
            return false
        }
        // Recover old model preferences or skills that selected Inpaint without a source.
        val state = _generationConfig.value
        if (state.referenceAttachments.isEmpty() &&
            (state.editMode != ModelTaskCapability.TEXT_TO_IMAGE || state.inpaintMaskStrokes.isNotEmpty())
        ) clearReferenceAttachments()
        var cfg = _generationConfig.value
        val original = cfg.prompt.trim()
        if (original.isBlank()) {
            _statusBannerMessage.value = "Vui lòng mô tả chủ thể cần tạo trước khi tiếp tục."
            return false
        }
        val model = ModelCatalogRegistry.findById(_activeModelId.value) ?: return false
        val parsed = GenerationCommandInterpreter.parse(original)
        val spec = model.parameterSpec
        if (parsed.requested4K) {
            _statusBannerMessage.value = "Không thể tạo 4K gốc bằng model này. Hãy chọn kích thước được hỗ trợ; 4K cần bộ upscale thực sự."
            return false
        }
        val requestedSteps = parsed.steps ?: cfg.steps
        if (requestedSteps !in spec.minSteps..spec.maxSteps) {
            _statusBannerMessage.value = "Model ${model.displayName} chỉ hỗ trợ ${spec.minSteps}–${spec.maxSteps} bước; yêu cầu $requestedSteps."
            return false
        }
        val requestedCfg = parsed.cfg ?: cfg.guidanceScale
        if (requestedCfg !in spec.minGuidanceScale..spec.maxGuidanceScale) {
            _statusBannerMessage.value = "CFG của ${model.displayName} phải trong khoảng ${spec.minGuidanceScale}–${spec.maxGuidanceScale}."
            return false
        }
        val requestedWidth = parsed.width ?: cfg.width
        val requestedHeight = parsed.height ?: cfg.height
        val effectiveCap = maxOf(appSettings.value.maxResolutionCap, resolutionCapOverride ?: 0)
        // Validate the live form even without dimensions in the prompt: old Skills,
        // lowered app caps, and stale saved values must not bypass preflight.
        val resolutionError = GenerationResolutionPolicy.validate(
            model = model,
            width = requestedWidth,
            height = requestedHeight,
            requireCatalogPreset = false
        )
        val exceedsAppCap = requestedWidth > effectiveCap || requestedHeight > effectiveCap
        if (exceedsAppCap || resolutionError != null) {
            _statusBannerMessage.value = if (exceedsAppCap) {
                "Kích thước ${requestedWidth}×${requestedHeight} vượt giới hạn ứng dụng ${effectiveCap}px. Hãy tăng giới hạn trong Cài đặt."
            } else {
                resolutionError ?: "Kích thước ${requestedWidth}×${requestedHeight} không được hỗ trợ bởi model hiện tại."
            }
            return false
        }
        if (parsed.hasParameters) {
            cfg = cfg.copy(width = requestedWidth, height = requestedHeight, steps = requestedSteps, guidanceScale = requestedCfg)
            _generationConfig.value = cfg
        }
        // MYAI_DIRECT_ROUTE_20261028_V2 - snapshot routing for this request; never use a later toggle.
        val directMode = true // Direct-only APK: previous preference cannot enable analysis
        val intake = RequestConstraintPolicy.inspect(original, cfg.referenceAttachments.size)
        val multilingualForm = MultilingualPromptFormParser.parse(original)
        val fallbackVisualPlan = MultilingualPromptFormParser.toFallbackVisualPlan(multilingualForm)
        val modelSupportsImg2Img = model.capabilities.contains(ModelTaskCapability.IMAGE_TO_IMAGE)
        val capabilityNotices = buildList {
            addAll(intake.notices)
            if (cfg.referenceAttachments.isNotEmpty() && !modelSupportsImg2Img) {
                add(
                    "Lưu ý: ${model.displayName} chỉ hỗ trợ tạo ảnh từ chữ (Text-to-Image), không nhận trực tiếp ảnh tham chiếu vào engine. " +
                        "Nếu cần giữ nguyên vùng ảnh hoặc chữ, có thể dùng Precision Overlay. Model tạo ảnh không nhận trực tiếp ảnh này."
                )
            }
        }
        // Ordinary reference editing can proceed without a repetitive form if the selected
        // model explicitly supports the requested mode/attachment count. Otherwise review.
        // Exact pixel preservation or literal tokens always require explicit consent.
        val referencesSupported = cfg.referenceAttachments.isEmpty() ||
            (model.capabilities.contains(cfg.editMode) &&
                cfg.referenceAttachments.size <= model.parameterSpec.maxReferenceImages)
        if (cfg.editMode == ModelTaskCapability.INPAINT_MASK &&
            cfg.referenceAttachments.singleOrNull() == null
        ) {
            _statusBannerMessage.value = "Inpaint Mask cần đúng một ảnh gốc. Hãy đính kèm một ảnh trước khi tạo."
            return false
        }
        val requestedWebQuery = intake.webSearchQuery
            ?: if (appSettings.value.autoResearchForImages) original.take(160) else null
        // Never draw text/labels over a generated image automatically.
        // PrecisionCompositor is opt-in from the prompt review switch only.
        val defaultPrecisionOverlay = false
        val requiresReview = if (directMode) cfg.referenceAttachments.isNotEmpty()
            else intake.preserveExact || intake.literalTokens.isNotEmpty() || !referencesSupported || parsed.hasParameters || requestedWebQuery != null || multilingualForm.isStructuredForm
        val review = PromptPreflightUiState(
            originalPrompt = original,
            modelId = model.id,
            modelName = model.displayName,
            width = cfg.width,
            height = cfg.height,
            steps = cfg.steps,
            cfg = cfg.guidanceScale,
            sampler = cfg.sampler,
            attachmentCount = cfg.referenceAttachments.size,
            approvedSources = try {
                val referencePaths = cfg.referenceAttachments.map { it.internalPath }
                if (referencePaths.isEmpty()) emptyList() else withContext(Dispatchers.IO) {
                    ReferenceSourceGuard.snapshot(referencePaths)
                }
            } catch (error: Exception) {
                _statusBannerMessage.value = error.message ?: "Không xác minh được ảnh tham khảo."
                return false
            },
            editMode = cfg.editMode,
            editStrength = cfg.editStrength,
            preserveLayout = cfg.preserveLayout,
            editLoraScale = cfg.editLoraScale,
            maskBounds = if (cfg.editMode == ModelTaskCapability.INPAINT_MASK) maskFingerprint(cfg) else "",
            negativePrompt = if (directMode) cfg.negativePrompt else if (cfg.negativePrompt.isNotBlank()) cfg.negativePrompt
                else if (appSettings.value.autoAppendDefaultNegativePrompt)
                    appSettings.value.defaultNegativePromptText
                else "",
            llmStatusText = "Tạo ảnh trực tiếp; không có AI phân tích tự động.",
            // Presence of GGUF/JNI alone is NOT proof of a working inference API.
            analysisAvailable = false,
            analysisInProgress = false,
            requiresReview = requiresReview,
            directMode = directMode,
            immutableTokens = (intake.literalTokens + multilingualForm.exactTexts).distinct(),
            exactPreservation = intake.preserveExact || fallbackVisualPlan.preservedRegions.isNotEmpty(),
            precisionNotices = capabilityNotices,
            visualPlan = fallbackVisualPlan,
            applyPrecisionOverlay = defaultPrecisionOverlay
        )
        _promptPreflight.value = review
        // Direct-only edition: no analysis model is installed or invoked.
        // Preserve supported reference images on any automatic approval path;
        // a future non-review route must never silently turn an edit into T2I.
        val autoUseReferenceImages = cfg.referenceAttachments.isNotEmpty() && referencesSupported
        if (!requiresReview) {
            approvePromptPreflight(
                original,
                review.negativePrompt,
                autoUseReferenceImages,
                defaultPrecisionOverlay
            )
        }
        return true
    }

    fun dismissPromptPreflight() {
        _promptPreflight.value = null
    }

    private fun maskFingerprint(config: GenerationConfigUiState): String {
        val source = if (config.inpaintMaskStrokes.isEmpty()) {
            "rect:${config.inpaintMaskRect}"
        } else {
            buildString {
                config.inpaintMaskStrokes.forEach { stroke ->
                    append(if (stroke.erase) 'E' else 'P')
                    append(':').append(stroke.radius).append(':')
                    stroke.points.forEach { point ->
                        append(point.x).append(',').append(point.y).append(';')
                    }
                    append('|')
                }
            }
        }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    /** Final prompt is frozen after approval: no hidden RAG/research/style suffix afterwards. */
    suspend fun approvePromptPreflight(
        approvedPrompt: String,
        approvedNegativePrompt: String,
        useReferenceImages: Boolean,
        applyPrecisionOverlay: Boolean = _promptPreflight.value?.applyPrecisionOverlay == true
    ) {
        if (_isUpscaling.value || _isUpscalerPreparing.value) {
            _statusBannerMessage.value = if (_isUpscaling.value) {
                "AI Upscale đang sử dụng bộ xử lý cục bộ. Hãy đợi hoàn tất trước khi duyệt tạo ảnh."
            } else {
                "Model Upscale đang khởi tạo. Hãy đợi hoàn tất trước khi duyệt tạo ảnh."
            }
            return
        }
        val preview = _promptPreflight.value ?: return
        val cfg = _generationConfig.value
        if (_activeModelId.value != preview.modelId || cfg.prompt.trim() != preview.originalPrompt ||
            cfg.width != preview.width || cfg.height != preview.height ||
            cfg.steps != preview.steps || cfg.guidanceScale != preview.cfg ||
            cfg.sampler != preview.sampler || cfg.referenceAttachments.size != preview.attachmentCount ||
            cfg.editLoraScale != preview.editLoraScale || cfg.preserveLayout != preview.preserveLayout || cfg.editMode != preview.editMode || cfg.editStrength != preview.editStrength ||
            (cfg.editMode == ModelTaskCapability.INPAINT_MASK && maskFingerprint(cfg) != preview.maskBounds)
        ) {
            _promptPreflight.value = null
            _statusBannerMessage.value = "Model hoặc mô tả đã thay đổi. Vui lòng duyệt lại trước khi tạo ảnh."
            return
        }
        val currentReferencePaths = cfg.referenceAttachments.map { it.internalPath }
        val sourcesUnchanged = if (preview.approvedSources.isEmpty() && currentReferencePaths.isEmpty()) {
            true
        } else {
            withContext(Dispatchers.IO) {
                ReferenceSourceGuard.unchanged(preview.approvedSources, currentReferencePaths)
            }
        }
        if (!sourcesUnchanged) {
            _promptPreflight.value = null
            _statusBannerMessage.value = "Ảnh tham khảo đã thay đổi sau bước duyệt. Hãy duyệt lại để tránh sử dụng nhầm ảnh."
            return
        }
        val final = approvedPrompt.trim()
        if (final.isEmpty()) {
            _statusBannerMessage.value = "Mô tả cuối cùng không được để trống."
            return
        }
        if (!preview.directMode) {
            val intake = RequestConstraintPolicy.inspect(preview.originalPrompt, preview.attachmentCount)
            if (intake.preserveExact) {
                if (preview.attachmentCount == 0 || !useReferenceImages) {
                    _statusBannerMessage.value = "Yêu cầu giữ chi tiết gốc: cần đính kèm và giữ ảnh tham khảo."
                    return
                }
                if (cfg.editMode != ModelTaskCapability.INPAINT_MASK && !applyPrecisionOverlay) {
                    _statusBannerMessage.value = "Giữ chính xác pixel cần chọn Inpaint Mask hoặc bật Precision Overlay; tạo lại toàn ảnh không bảo đảm giữ chi tiết."
                    return
                }
                val lost = RequestConstraintPolicy.missingLiterals(intake, final)
                if (lost.isNotEmpty() && !applyPrecisionOverlay) {
                    _statusBannerMessage.value = "Prompt duyệt đã mất chữ/mã bắt buộc: ${lost.take(3).joinToString()}. Hãy sửa lại hoặc bật Precision Overlay."
                    return
                }
            }
        }
        val selectedModel = ModelCatalogRegistry.findById(preview.modelId) ?: return
        if (selectedModel.localDreamBackendType in setOf("klein", "flux3klein", "zimage", "qwen21", "krea2turbo") &&
            !File(context.applicationInfo.nativeLibraryDir, "libdit_engine.so").isFile
        ) {
            _statusBannerMessage.value = "Model ${selectedModel.displayName} chưa có DiT Engine trong APK. " +
                "Hãy kiểm tra các thư viện native của APK trước khi thử lại."
            return
        }
        val modelSupportsSelectedEdit = selectedModel.capabilities.contains(cfg.editMode) &&
            cfg.referenceAttachments.size <= selectedModel.parameterSpec.maxReferenceImages
        if (useReferenceImages && cfg.referenceAttachments.isNotEmpty() &&
            !modelSupportsSelectedEdit && !applyPrecisionOverlay
        ) {
            _statusBannerMessage.value = "Model này không hỗ trợ chế độ/số ảnh tham chiếu đã chọn."
            return
        }
        _promptPreflight.value = null
        if (!useReferenceImages) clearReferenceAttachments()
        _generationConfig.update { current ->
            current.copy(
                prompt = "",
                negativePrompt = approvedNegativePrompt.trim()
            )
        }
        // Persist the outgoing chat message BEFORE running the native model.
        // A failed generation must not erase what the user sent.
        viewModelScope.launch {
            try {
                val convId = _activeConversationId.value
                    ?: workspaceRepository.createOrGetInitialConversation(preview.modelId).id.also {
                        _activeConversationId.value = it
                    }
                val userMessageId = workspaceRepository.recordSubmittedPrompt(
                    conversationId = convId,
                    prompt = preview.originalPrompt,
                    referencePaths = if (useReferenceImages) preview.approvedSources.map { it.absolutePath } else emptyList(),
                    modelId = preview.modelId,
                    modelName = preview.modelName
                )
                executeApprovedGeneration(
                    originalUserPrompt = preview.originalPrompt,
                    approvedPrompt = final,
                    referenceSnapshots = if (useReferenceImages) preview.approvedSources else emptyList(),
                    submittedUserMessageId = userMessageId,
                    directMode = preview.directMode,
                    visualPlan = preview.visualPlan,
                    applyPrecisionOverlay = applyPrecisionOverlay,
                    immutableTokens = preview.immutableTokens
                )
            } catch (error: Exception) {
                _statusBannerMessage.value = "Không thể lưu tin nhắn: ${error.message ?: "lỗi dữ liệu"}"
            }
        }
    }

    /**
     * Verified Image Generation Pipeline (Zero fake fallback).
     * Called ONLY after explicit prompt approval.
     */
    private fun executeApprovedGeneration(
        originalUserPrompt: String,
        approvedPrompt: String,
        referenceSnapshots: List<ReferenceSourceGuard.Input>,
        submittedUserMessageId: Long? = null,
        directMode: Boolean = false,
        visualPlan: VisualPlan? = null,
        applyPrecisionOverlay: Boolean = false,
        immutableTokens: List<String> = emptyList()
    ) {
        if (_isUpscaling.value || _isUpscalerPreparing.value) {
            _statusBannerMessage.value = if (_isUpscaling.value) {
                "AI Upscale đang sử dụng bộ xử lý cục bộ. Hãy đợi hoàn tất trước khi tạo ảnh."
            } else {
                "Model Upscale đang khởi tạo; hãy đợi hoàn tất trước khi tạo ảnh."
            }
            return
        }
        if (_isGenerating.value) return
        val config = _generationConfig.value
        val rawPrompt = originalUserPrompt.trim()
        if (approvedPrompt.isBlank()) {
            _statusBannerMessage.value = "Vui lòng nhập mô tả hình ảnh."
            return
        }

        val spec = ModelCatalogRegistry.findById(_activeModelId.value) ?: return

        activeGenerationJob = viewModelScope.launch {
            // Never let a transient error banner from the previous request look like
            // the result of the new generation.
            _statusBannerMessage.value = null
            runCatching {
                preferencesManager.setSavedGenerationParameters(
                    spec.id,
                    SavedGenerationParameters(
                        width = config.width,
                        height = config.height,
                        steps = config.steps,
                        guidanceScale = config.guidanceScale,
                        seedText = config.seedText,
                        useRandomSeed = config.useRandomSeed,
                        sampler = config.sampler,
                        qualityMode = config.qualityMode,
                        editMode = config.editMode.name,
                        editStrength = config.editStrength,
                        cropRatioWidth = config.cropRatioOption?.first,
                        cropRatioHeight = config.cropRatioOption?.second
                    )
                )
            }.onFailure { error ->
                EngineDiagnosticLogger.warn(
                    "GenerationPreferences",
                    "Không lưu được thông số model: " + (error.message ?: error.javaClass.simpleName)
                )
            }
            // The orchestrator and engine load path already verify installed weights and
            // backend compatibility. Avoid repeating the same disk scan/support probe here.
            val hw = hardwareDetector.inspectDevice()
            _hardwareProfile.value = hw
            val engine = engineOrchestrator.getEngineForModel(spec)
            val resCheck = engine.checkDeviceResources(hw, spec)
            resCheck.warningMessage?.let { warning ->
                EngineDiagnosticLogger.warn("GeneratePipeline", "RESOURCE_WARNING: $warning")
                _statusBannerMessage.value = warning
            }
            if (!resCheck.hasEnoughRam) {
                val ramErr = resCheck.blockingErrorMessage ?: "Không đủ bộ nhớ RAM."
                EngineDiagnosticLogger.error("GeneratePipeline", ramErr)
                refreshDiagnosticLogs()
                _statusBannerMessage.value = ramErr
                return@launch
            }

            val requestToken = VlmExecutionGate.createRequestSnapshot(
                modelId = spec.id,
                prompt = approvedPrompt,
                referenceCount = referenceSnapshots.size
            ).requestId

            _loadingModelId.value = spec.id
            val preferredBackend = resolvePreferredBackend(appSettings.value.backendSelectionMode)
            val loadResult = engineOrchestrator.ensureModelLoaded(
                spec,
                preferredBackend,
                requestToken,
                hardwareSnapshot = hw
            )
            _loadingModelId.value = null

            if (loadResult.isFailure) {
                _loadedSession.value = null
                val loadErr = loadResult.exceptionOrNull()?.message
                    ?: "Không thể nạp model ${spec.displayName}."
                EngineDiagnosticLogger.error("GeneratePipeline", loadErr)
                refreshDiagnosticLogs()
                _statusBannerMessage.value = loadErr
                return@launch
            }
            val session = loadResult.getOrNull()!!
            _loadedSession.value = session

            val settings = appSettings.value
            if (!directMode && settings.enableAppPromptKeywordFilter && settings.customBlockedKeywordsCsv.isNotBlank()) {
                val blockedKeywords = settings.customBlockedKeywordsCsv
                    .split(",", ";", "\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                val matchedBlocked = blockedKeywords.firstOrNull { kw ->
                    (rawPrompt.contains(kw, ignoreCase = true) || approvedPrompt.contains(kw, ignoreCase = true))
                }
                if (matchedBlocked != null) {
                    EngineDiagnosticLogger.warn(
                        "FilterAudit",
                        "SOURCE=MY_AI_APP_FILTER | ACTION=REJECTED_BY_USER_KEYWORD_RULE | PromptLen=${rawPrompt.length} | Model=${spec.id}"
                    )
                    refreshDiagnosticLogs()
                    _statusBannerMessage.value = "Bị chặn bởi Lọc từ khóa cá nhân (Cài đặt > Prompt và quyền kiểm soát)."
                    return@launch
                }
            }

            _isGenerating.value = true
            _generationProgress.value = null

            // The final prompt was reviewed explicitly BEFORE loading the diffusion model.
            // Do not silently replace it with research, workspace rules or RAG afterwards.
            val revisedPrompt: String? = approvedPrompt.takeIf { it != rawPrompt }
            val citationsSummary: String? = null
            val activeRules: List<String> = emptyList()
            EngineDiagnosticLogger.info(
                "PromptPreflight",
                "Approved prompt; model=${spec.id}, length=${approvedPrompt.length}, " +
                    "refCount=${config.referenceAttachments.size}. No hidden prompt additions."
            )

            val effectiveNegativePrompt = if (spec.parameterSpec.supportsNegativePrompt)
                config.negativePrompt else ""

            val resolvedSeed = if (config.useRandomSeed || config.seedText.isBlank()) {
                (System.currentTimeMillis() and 0x7FFFFFFFL)
            } else {
                config.seedText.toLongOrNull() ?: (config.seedText.hashCode().toLong() and 0x7FFFFFFFL)
            }

            if (!directMode && settings.autoExtractFactsFromChat) {
                val extracted = localLlmService.extractMemoryFactsFromText(rawPrompt)
                extracted.forEach { factStr ->
                    runCatching {
                        workspaceRepository.addOrUpdateMemoryFact(
                            factText = factStr,
                            category = "Tự động trích xuất",
                            scope = MemoryScope.PERSONAL,
                            sourceConversationId = _activeConversationId.value,
                            sourceReferenceLabel = "Trích xuất từ Chat"
                        )
                    }
                }
            }

            val finalPromptToSend = approvedPrompt
            val refPaths = config.referenceAttachments.map { it.internalPath }
            val stillMatch = withContext(Dispatchers.IO) {
                ReferenceSourceGuard.unchanged(referenceSnapshots, refPaths)
            }
            if (!stillMatch) {
                _statusBannerMessage.value = "Ảnh tham khảo đã thay đổi trước khi chạy AI; vui lòng xác nhận lại."
                _isGenerating.value = false
                _generationProgress.value = null
                return@launch
            }

            val modelSupportsNativeEdit = spec.capabilities.contains(config.editMode) &&
                refPaths.size <= spec.parameterSpec.maxReferenceImages
            if (refPaths.isNotEmpty() && !modelSupportsNativeEdit) {
                val reason = when {
                    refPaths.size > spec.parameterSpec.maxReferenceImages ->
                        spec.displayName + " chỉ hỗ trợ tối đa " + spec.parameterSpec.maxReferenceImages + " ảnh tham chiếu."
                    !spec.capabilities.contains(config.editMode) ->
                        spec.displayName + " không hỗ trợ chế độ " + config.editMode.label + "."
                    else -> "Model không hỗ trợ chỉnh sửa ảnh tham chiếu."
                }
                _statusBannerMessage.value = reason + " Ảnh đầu vào được giữ nguyên; MyAI sẽ không âm thầm chuyển sang tạo ảnh từ văn bản."
                _isGenerating.value = false
                _generationProgress.value = null
                return@launch
            }

            var attempt = 0
            var currentSeed = resolvedSeed
            var forceOverlay = applyPrecisionOverlay
            var finalOutputResult: Result<com.example.engine.GenerationOutput>? = null
            var lastSuccessfulOutput: com.example.engine.GenerationOutput? = null
            var latestComposite: com.example.engine.PrecisionCompositeResult? = null
            var latestQuality: QualityEvaluationReport? = null

            var retrySize: Pair<Int, Int>? = null
            while (true) {
                val baseReq = GenerationRequest(
                    model = spec,
                    prompt = finalPromptToSend,
                    negativePrompt = effectiveNegativePrompt,
                    width = retrySize?.first ?: config.width,
                    height = retrySize?.second ?: config.height,
                    steps = config.steps,
                    guidanceScale = config.guidanceScale,
                    seed = currentSeed,
                    sampler = config.sampler,
                    qualityMode = config.qualityMode,
                    styleContextRules = activeRules
                )

                VlmExecutionGate.transitionSlot(
                    newState = com.example.vlm.ModelSlotState.IMAGE_GENERATING,
                    activeOwnerId = spec.id,
                    activeBackend = session.activeBackend.shortLabel,
                    detailMessage = "Đang tạo ảnh trên ${spec.displayName} (lần ${attempt + 1})",
                    requestId = requestToken
                )

                val stepResult = if (refPaths.isNotEmpty() && modelSupportsNativeEdit) {
                    val editReq = ImageEditRequest(
                        baseRequest = baseReq,
                        editMode = config.editMode,
                        referenceImagePaths = refPaths,
                        editStrength = config.editStrength,
                        preserveLayout = config.preserveLayout,
                        editLoraScale = config.editLoraScale,
                        inpaintMaskNormalizedRect = if (config.editMode == ModelTaskCapability.INPAINT_MASK) config.inpaintMaskRect else null,
                        inpaintMaskStrokes = if (config.editMode == ModelTaskCapability.INPAINT_MASK) config.inpaintMaskStrokes else emptyList()
                    )
                    engine.editImage(editReq) { progress ->
                        _generationProgress.value = progress
                    }
                } else {
                    engine.generateImage(baseReq) { progress ->
                        _generationProgress.value = progress
                    }
                }

                if (stepResult.isFailure) {
                    if (retrySize == null && refPaths.isEmpty() && lastSuccessfulOutput == null &&
                        session.activeBackend == ComputeBackend.QNN_HTP_NPU && isActive) {
                        val smaller = GenerationResolutionPolicy.htpRetrySize(
                            spec, config.width, config.height, stepResult.exceptionOrNull()!!)
                        if (smaller != null) {
                            retrySize = smaller
                            val notice = "Thiếu bộ nhớ NPU. Thử lại ở ${smaller.first}×${smaller.second}, giữ nguyên seed và thông số."
                            _statusBannerMessage.value = notice
                            EngineDiagnosticLogger.warn("HtpRetry", notice)
                            _generationProgress.value = null
                            continue
                        }
                    }
                    val previousOutput = lastSuccessfulOutput
                    if (previousOutput != null) {
                        finalOutputResult = retainLastSuccessfulGeneration(stepResult, previousOutput)
                        val retryError = stepResult.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                            ?: "lỗi không có mô tả từ backend"
                        EngineDiagnosticLogger.warn(
                            "QualityRetry",
                            "Lần thử lại thất bại sau khi đã có ảnh hợp lệ; giữ ảnh thành công trước đó. error=$retryError"
                        )
                        _statusBannerMessage.value =
                            "Lần thử lại gặp lỗi ($retryError); MyAI vẫn giữ và lưu ảnh thành công ở lần trước."
                    } else {
                        finalOutputResult = stepResult
                    }
                    break
                }
                finalOutputResult = stepResult

                val out = stepResult.getOrNull()!!
                lastSuccessfulOutput = out
                // A retry may switch overlay mode; provenance must describe this output only.
                latestComposite = null
                if (forceOverlay && visualPlan != null &&
                    (visualPlan.preservedRegions.isNotEmpty() || visualPlan.exactTexts.isNotEmpty())
                ) {
                    val compRes = withContext(Dispatchers.IO) {
                        PrecisionCompositor.compositeVisualPlan(
                            generatedImageFile = out.imageFile,
                            primaryReferenceFile = refPaths.firstOrNull()?.let { File(it) },
                            plan = visualPlan,
                            outputFile = out.imageFile
                        )
                    }
                    latestComposite = compRes.getOrNull()
                }

                val evalReport = withContext(Dispatchers.IO) {
                    ImageQualityEvaluator.evaluateOutput(
                        outputFile = out.imageFile,
                        expectedWidth = baseReq.width,
                        expectedHeight = baseReq.height,
                        finalPrompt = finalPromptToSend,
                        requiredExactLiterals = immutableTokens,
                        visualPlan = visualPlan,
                        compositeResult = latestComposite,
                        referenceSnapshotsBefore = referenceSnapshots
                    )
                }
                latestQuality = evalReport
                _latestQualityReport.value = evalReport

                val retryDecision = ImageQualityEvaluator.decideRetry(
                    report = evalReport,
                    autoRetryEnabled = settings.autoRetryOnQualityFail,
                    currentAttempt = attempt,
                    maxRetries = settings.maxQualityRetries,
                    currentSeed = currentSeed
                )
                if (!retryDecision.shouldRetry) {
                    break
                }
                attempt = retryDecision.nextAttemptNumber
                currentSeed = retryDecision.nextSeed
                // A quality retry must never silently turn on pixel/text compositing
                // when the user left the PrecisionCompositor switch disabled.
                forceOverlay = applyPrecisionOverlay && retryDecision.forcePrecisionOverlay
                EngineDiagnosticLogger.info("QualityRetry", retryDecision.reasonVi)
            }

            VlmExecutionGate.transitionSlot(
                newState = com.example.vlm.ModelSlotState.IDLE,
                activeOwnerId = spec.id,
                activeBackend = session.activeBackend.shortLabel,
                detailMessage = "${spec.displayName} sẵn sàng",
                requestId = requestToken
            )

            finalOutputResult?.onSuccess { output ->
                try {
                    val convId = _activeConversationId.value
                        ?: workspaceRepository.createOrGetInitialConversation(spec.id).id.also { _activeConversationId.value = it }

                    // PrecisionCompositor writes the final text/pixel overlays into imagePath
                    // after the engine has already created its thumbnail. Rebuild the thumbnail
                    // from that final file so Gallery and the full-screen viewer show identical pixels.
                    val galleryThumbnail = if (latestComposite != null) {
                        runCatching { createUpscaleThumbnail(output.imageFile) }.getOrElse { thumbnailError ->
                            EngineDiagnosticLogger.warn(
                                "GalleryThumbnail",
                                "Không tạo được thumbnail sau PrecisionCompositor; dùng ảnh gốc để tránh hiển thị bản cũ: ${thumbnailError.message}"
                            )
                            output.imageFile
                        }
                    } else {
                        output.thumbnailFile
                    }
                    workspaceRepository.recordChatTurnAndGalleryImage(
                    conversationId = convId,
                    userPrompt = rawPrompt,
                    revisedPrompt = revisedPrompt,
                    negativePrompt = effectiveNegativePrompt,
                    referencePaths = refPaths,
                    generatedImageFile = output.imageFile,
                    thumbnailFile = galleryThumbnail,
                    modelId = spec.id,
                    modelName = spec.displayName,
                    backendUsed = output.backendUsed.shortLabel,
                    width = output.width,
                    height = output.height,
                    steps = output.stepsExecuted,
                    guidanceScale = output.guidanceScale,
                    seed = output.seed,
                    sampler = output.sampler,
                    editMode = if (refPaths.isNotEmpty() && modelSupportsNativeEdit) config.editMode.name else ModelTaskCapability.TEXT_TO_IMAGE.name,
                    editStrength = config.editStrength,
                    durationMs = output.durationMs,
                    projectName = "Workspace Chung",
                    researchSourcesSummary = citationsSummary,
                    submittedUserMessageId = submittedUserMessageId
                )
                    if (settings.enableExperienceMemory) {
                        runCatching {
                            workspaceRepository.recordGenerationExperience(
                            userPrompt = rawPrompt,
                            finalApprovedPrompt = finalPromptToSend,
                            negativePrompt = effectiveNegativePrompt,
                            modelId = spec.id,
                            modelDisplayName = spec.displayName,
                            backendUsed = output.backendUsed.shortLabel,
                            editMode = if (refPaths.isNotEmpty()) config.editMode.name else ModelTaskCapability.TEXT_TO_IMAGE.name,
                            width = output.width,
                            height = output.height,
                            steps = output.stepsExecuted,
                            guidanceScale = output.guidanceScale,
                            seed = output.seed,
                            referenceCount = refPaths.size,
                            preservedRegionsCount = latestComposite?.preservedRegionRecords?.size ?: 0,
                            exactTextsJson = latestComposite?.appliedExactTexts?.joinToString(",") { it.text } ?: "",
                            evaluatorStatus = latestQuality?.overallStatus?.name ?: CheckStatus.UNKNOWN.name,
                            evaluatorDetailsJson = latestQuality?.toJsonString() ?: "{}",
                            retryCount = attempt,
                            userRating = 0,
                            isMemoryEnabledSnapshot = true
                        )
                    }
                    }
                } catch (storageError: Exception) {
                    if (storageError is kotlinx.coroutines.CancellationException) throw storageError
                    EngineDiagnosticLogger.error(
                        "GalleryPersistence",
                        "Ảnh đã tạo thành công nhưng không ghi hoàn tất Chat/Gallery: ${storageError.message ?: storageError.javaClass.simpleName}; " +
                            "file=${output.imageFile.absolutePath}\n${storageError.stackTraceToString()}"
                    )
                    _statusBannerMessage.value =
                        "Ảnh đã tạo thành công (${output.width}×${output.height}) nhưng chưa lưu hoàn tất Chat/Gallery: " +
                            "${storageError.message ?: "lỗi cơ sở dữ liệu"}. Ảnh gốc: ${output.imageFile.name}."
                } finally {
                    // The request consumed these references even when only Gallery persistence failed.
                    // A newer reference may already be waiting for the next request.
                    if (config.referenceAttachments.isNotEmpty() &&
                        _generationConfig.value.referenceAttachments == config.referenceAttachments
                    ) clearReferenceAttachments()
                }
            }?.onFailure { err ->
                val failureType = err.javaClass.simpleName.ifBlank { "UnknownError" }
                val failureDetail = err.message?.takeIf { it.isNotBlank() }
                EngineDiagnosticLogger.error(
                    "GeneratePipeline",
                    "Inference thất bại [$failureType]: ${failureDetail ?: "không có message"}\n${err.stackTraceToString()}"
                )
                _statusBannerMessage.value = failureDetail?.let { "Tạo ảnh thất bại ($failureType): $it" }
                    ?: "Tạo ảnh thất bại ($failureType). Mở Nhật ký chẩn đoán để xem stack trace."
            }

            if (finalOutputResult?.isSuccess == true && kotlinx.coroutines.currentCoroutineContext().isActive) {
                _finishedImages.update { it + 1 }
            }
            _isGenerating.value = false
            _generationProgress.value = null
            refreshDiagnosticLogs()
        }
    }


    fun cancelGeneration() {
        engineOrchestrator.cancelActiveGeneration()
        activeGenerationJob?.cancel()
        _isGenerating.value = false
        _generationProgress.value = null
        EngineDiagnosticLogger.warn("GeneratePipeline", "Người dùng đã hủy tác vụ tạo ảnh.")
        refreshDiagnosticLogs()
        _statusBannerMessage.value = "Đã hủy tạo ảnh."
    }

    fun generateVariationFromMessage(message: ChatMessageEntity) {
        val spec = ModelCatalogRegistry.findById(_activeModelId.value) ?: return
        val newSeed = (message.seed + 137L) and 0x7FFFFFFFL
        _generationConfig.update { current ->
            current.copy(
                prompt = message.promptText,
                negativePrompt = message.negativePrompt.ifBlank { current.negativePrompt },
                useRandomSeed = false,
                seedText = newSeed.toString()
            )
        }
        message.generatedImagePath?.let { path ->
            if (spec.capabilities.contains(ModelTaskCapability.VARIATION)) {
                useGeneratedImageAsReference(path, ModelTaskCapability.VARIATION)
            }
        }
        viewModelScope.launch { requestPromptPreflight() }
    }

    // Model Manager Actions
    fun setModelManagerTab(tab: ModelManagerTab) {
        _modelManagerTab.value = tab
    }

    fun setModelFilter(filter: ModelFilterCategory) {
        _modelFilter.value = filter
    }

    fun setRuntimeFilter(family: ModelRuntimeFamily) {
        _selectedRuntimeFilter.value = family
    }

    fun setArchitectureFilter(family: ModelArchitectureFamily) {
        _selectedArchitectureFilter.value = family
    }

    fun setSizeFilter(tier: ModelSizeTier) {
        _selectedSizeFilter.value = tier
    }

    fun openModelDetail(modelId: String?) {
        _selectedDetailModelId.value = modelId
    }

    fun setModelSearchQuery(query: String) {
        _modelSearchQuery.value = query
    }

    fun autoScanModelsOnDevice() {
        viewModelScope.launch {
            val count = downloadManager.autoDetectExistingModelsOnDisk()
            _catalogVersionTick.update { it + 1 }
            EngineDiagnosticLogger.info("ModelManager", "Quét tự động thư mục models hoàn tất: phát hiện $count model hợp lệ.")
            refreshDiagnosticLogs()
            _statusBannerMessage.value = "Đã quét thiết bị: $count model đã cài đặt."
        }
    }

    /** Runs device scan and catalog audit sequentially to avoid racing two refresh jobs. */
    fun refreshAndScanModels() {
        viewModelScope.launch {
            try {
                _catalogLoadError.value = null
                val count = downloadManager.autoDetectExistingModelsOnDisk()
                _hardwareProfile.value = hardwareDetector.inspectDevice()
                downloadManager.auditAndPurgeInvalidInstallations()
                _catalogVersionTick.update { it + 1 }
                EngineDiagnosticLogger.info(
                    "ModelManager",
                    "Quét và làm mới danh mục hoàn tất: phát hiện $count model hợp lệ."
                )
                refreshDiagnosticLogs()
                _statusBannerMessage.value = "Đã quét và làm mới danh mục: $count model đã cài đặt."
            } catch (error: Exception) {
                _catalogLoadError.value = error.message ?: "Không thể quét và làm mới danh mục model."
                _statusBannerMessage.value = _catalogLoadError.value
            }
        }
    }

    suspend fun analyzeHuggingFaceRepository(
        repositoryUrl: String,
        architecture: HuggingFaceArchitecture,
        accessToken: String = ""
    ): Result<HuggingFaceModelImportPlan> {
        return HuggingFaceModelImporter.analyze(repositoryUrl, architecture, accessToken)
    }

    fun importHuggingFaceModel(plan: HuggingFaceModelImportPlan, accessToken: String = "") {
        try {
            val registered = ModelCatalogRegistry.registerDynamicModel(plan.spec)
            registered.getOrThrow()
            val importedDir = File(context.filesDir, "huggingface_imports").apply { mkdirs() }
            File(importedDir, "${plan.spec.id}.json").writeText(plan.persistedDefinition)
            downloadManager.setModelAccessToken(plan.spec.id, accessToken)
            downloadManager.clearDownloadState(plan.spec.id)
            _catalogVersionTick.update { it + 1 }
            downloadManager.startOrResumeDownload(
                spec = plan.spec,
                currentlyLoadedModelId = _loadedSession.value?.modelId
            )
            // Wait for disk verification. Only then ask the standard Local Dream orchestrator to load it.
            viewModelScope.launch {
                val terminalStates = setOf(ModelInstallState.INSTALLED, ModelInstallState.READY, ModelInstallState.ERROR)
                val downloadState = downloadManager.downloadStates.first { states ->
                    states[plan.spec.id]?.state?.let { it in terminalStates } == true
                }[plan.spec.id]
                if (downloadState?.state == ModelInstallState.INSTALLED ||
                    downloadState?.state == ModelInstallState.READY
                ) {
                    _catalogVersionTick.update { it + 1 }
                    val currentHardware = hardwareDetector.inspectDevice()
                    _hardwareProfile.value = currentHardware
                    val readiness = hardwareDetector.evaluateModelCompatibility(
                        plan.spec,
                        currentHardware,
                        hasVerifiedWeightsOnDisk = true
                    )
                    if (readiness.readinessMatrix.canLoadModel) {
                        selectActiveModel(plan.spec.id)
                    } else {
                        _statusBannerMessage.value =
                            "Đã tải và xác minh ${plan.spec.displayName}, nhưng chưa thể nạp: ${readiness.compatibilityReason}"
                    }
                }
            }
            EngineDiagnosticLogger.info(
                "HuggingFaceImport",
                "Đã đăng ký ${plan.spec.displayName} từ ${plan.repositoryId}; ${plan.files.size} thành phần runtime."
            )
            _statusBannerMessage.value =
                "Đã thêm ${plan.spec.displayName} vào danh mục và bắt đầu tải model. Model chỉ sẵn sàng sau khi tải đủ và xác minh tất cả file."
        } catch (error: Exception) {
            EngineDiagnosticLogger.error("HuggingFaceImport", "Không thể nhập model: ${error.message}")
            _statusBannerMessage.value = "Không thể thêm model Hugging Face: ${error.message}"
        }
        refreshDiagnosticLogs()
    }

    fun updateCatalogFromManifestJson(jsonText: String) {
        val res = ModelCatalogRegistry.updateDynamicModelsFromManifest(jsonText)
        res.onSuccess { count ->
            _catalogLoadError.value = null
            _catalogVersionTick.update { it + 1 }
            EngineDiagnosticLogger.info("ModelManager", "Đã cập nhật danh mục từ Manifest JSON ($count model bổ sung).")
            refreshDiagnosticLogs()
            _statusBannerMessage.value = "Đã cập nhật Manifest ($count model)."
        }.onFailure { err ->
            EngineDiagnosticLogger.error("ModelManager", "Lỗi phân tích Manifest JSON: ${err.message}")
            refreshDiagnosticLogs()
            _statusBannerMessage.value = "Manifest không hợp lệ: ${err.message}"
        }
    }

    fun downloadOrResumeModel(spec: AiModelSpec, civitaiKey: String? = null) {
        downloadManager.startOrResumeDownload(
            civitaiKey = civitaiKey,
            spec = spec,
            currentlyLoadedModelId = _loadedSession.value?.modelId
        )
    }

    fun retryModelDownload(spec: AiModelSpec) {
        downloadManager.startOrResumeDownload(
            spec = spec,
            currentlyLoadedModelId = _loadedSession.value?.modelId
        )
    }

    fun pauseModelDownload(spec: AiModelSpec) {
        downloadManager.pauseDownload(spec)
    }

    fun cancelModelDownload(spec: AiModelSpec) {
        downloadManager.cancelAndRemoveModel(spec, _loadedSession.value?.modelId)
        _statusBannerMessage.value = "Đã hủy tải xuống ${spec.displayName}."
    }

    fun deleteInstalledModel(spec: AiModelSpec) {
        if (_editingCustom.value || _loadingModelId.value != null || _isGenerating.value || _isUpscaling.value || activeGenerationJob?.isActive == true) {
            _statusBannerMessage.value = "Không thể xóa model khi đang nạp, tạo ảnh hoặc upscale."
            return
        }
        viewModelScope.launch {
            try {
                if (_loadedSession.value?.modelId == spec.id ||
                    engineOrchestrator.getLoadedSession()?.modelId == spec.id) {
                    val stopped = engineOrchestrator.unloadAllModels()
                    if (stopped.isFailure) {
                        _statusBannerMessage.value = "Không thể dừng model trước khi xóa: ${stopped.exceptionOrNull()?.message}"
                        return@launch
                    }
                    _loadedSession.value = null
                }
                val deleteResult = downloadManager.deleteModelSynchronously(
                    spec,
                    currentlyLoadedModelId = engineOrchestrator.getLoadedSession()?.modelId
                )
                if (deleteResult.isFailure) {
                    _statusBannerMessage.value = deleteResult.exceptionOrNull()?.message
                        ?: "Không xóa được ${spec.displayName}."
                    return@launch
                }
                if (spec.id.startsWith("hf_")) {
                    File(context.filesDir, "huggingface_imports/${spec.id}.json").delete()
                    ModelCatalogRegistry.unregisterDynamicModel(spec.id)
                    downloadManager.setModelAccessToken(spec.id, "")
                } else if (spec.id.startsWith("custom_")) {
                    File(context.filesDir, "custom_model_profiles/${spec.id}.json").delete()
                    ModelCatalogRegistry.unregisterDynamicModel(spec.id)
                }
                val remainingInstalled = withContext(Dispatchers.IO) {
                    installedModelsRepository.scanVerifiedInstalledSpecs()
                }
                if (_selectedInstalledModelId.value == spec.id || _activeModelId.value == spec.id) {
                    val nextId = remainingInstalled.firstOrNull()?.id ?: ""
                    _selectedInstalledModelId.value = nextId
                    _activeModelId.value = nextId
                    preferencesManager.setLastSelectedModelId(nextId)
                    if (nextId.isNotBlank()) {
                        _activeConversationId.value?.let { id ->
                            workspaceRepository.updateConversationModel(id, nextId)
                        }
                    }
                }
                _catalogVersionTick.update { it + 1 }
                EngineDiagnosticLogger.info("ModelManager", "Đã xóa model ${spec.displayName} khỏi thiết bị.")
                refreshDiagnosticLogs()
                _statusBannerMessage.value = "Đã xóa ${spec.displayName}."
            } catch (e: Exception) {
                _statusBannerMessage.value = "Không thể xóa model: ${e.message}"
            }
        }
    }


    /** Delete one file from the shared DiT library and clear every installed model selection. */
    suspend fun deleteLoraFromAppStorage(modelId: String, fileName: String): Result<Long> {
        if (_editingCustom.value || _loadingModelId.value != null || _isGenerating.value || _isUpscaling.value ||
            activeGenerationJob?.isActive == true) {
            return Result.failure(IllegalStateException("Không thể xóa LoRA khi model đang nạp, tạo ảnh hoặc upscale."))
        }
        return try {
            require(modelId == "shared_dit_loras") { "LoRA hiện được quản lý trong thư viện DiT dùng chung." }
            val bytesFreed = withContext(Dispatchers.IO) {
                val sharedDir = File(downloadManager.modelsRootDir, "shared_dit_loras/adapters")
                val file = File(sharedDir, fileName)
                val size = file.length()
                val ditTypes = setOf("zimage", "klein", "flux3klein", "qwen21", "krea2turbo")
                ModelCatalogRegistry.allModels
                    .filter { it.localDreamBackendType in ditTypes }
                    .map { File(downloadManager.modelsRootDir, it.id) }
                    .filter { it.isDirectory }
                    .forEach { modelDir ->
                        DitLoraRepository(modelDir, sharedDir).removeFromModel(fileName)
                    }
                if (file.exists() && !file.delete()) {
                    throw java.io.IOException("Không xóa được $fileName khỏi thư viện LoRA dùng chung.")
                }
                size
            }
            _catalogVersionTick.update { it + 1 }
            EngineDiagnosticLogger.info(
                "StorageManager",
                "Đã xóa $fileName khỏi thư viện LoRA dùng chung · $bytesFreed bytes."
            )
            refreshDiagnosticLogs()
            Result.success(bytesFreed)
        } catch (error: Exception) {
            EngineDiagnosticLogger.error("StorageManager", "Không xóa được LoRA $fileName: ${error.message}")
            Result.failure(error)
        }
    }

    /**
     * Registers a user-defined DiT profile, imports files using the explicit
     * manifest mapping, then runs the same strict on-disk verification path as
     * built-in models. It never invents a native backend.
     */
    fun importCustomDitModel(plan: CustomDitImportPlan, uris: List<Uri>) {
        viewModelScope.launch {
            try {
                require(uris.isNotEmpty()) { "Chưa chọn tệp trọng số cho Custom Model." }
                ModelCatalogRegistry.registerDynamicModel(plan.spec).getOrThrow()
                val profileDir = File(context.filesDir, "custom_model_profiles").apply { mkdirs() }
                val profileFile = File(profileDir, "${plan.spec.id}.json")
                val temporary = File(profileDir, "${plan.spec.id}.json.tmp")
                temporary.writeText(plan.persistedDefinition)
                if (profileFile.exists() && !profileFile.delete()) {
                    throw IllegalStateException("Không thể cập nhật metadata Custom Model cũ.")
                }
                if (!temporary.renameTo(profileFile)) {
                    temporary.delete()
                    throw IllegalStateException("Không thể lưu metadata Custom Model.")
                }
                _catalogVersionTick.update { it + 1 }
                val result = downloadManager.importLocalModelFiles(
                    spec = plan.spec,
                    uris = uris,
                    currentlyLoadedModelId = _loadedSession.value?.modelId
                )
                result.onSuccess { sha ->
                    downloadManager.autoDetectExistingModelsOnDisk()
                    _hardwareProfile.value = hardwareDetector.inspectDevice()
                    _catalogVersionTick.update { it + 1 }
                    EngineDiagnosticLogger.info(
                        "CustomModelImport",
                        "Đã nhập ${plan.spec.displayName} bằng profile ${plan.spec.localDreamBackendType}; ${uris.size} file nguồn; SHA-256: $sha."
                    )
                    _statusBannerMessage.value =
                        "Đã nhập và xác minh Custom Model '${plan.spec.displayName}'. Tiếp theo hãy kiểm tra khả năng nạp trên thiết bị."
                }.onFailure { error ->
                    EngineDiagnosticLogger.error("CustomModelImport", "Nhập ${plan.spec.displayName} thất bại: ${error.message}")
                    _statusBannerMessage.value = error.message ?: "Không thể nhập Custom Model."
                }
            } catch (error: Exception) {
                EngineDiagnosticLogger.error("CustomModelImport", "Không thể đăng ký Custom Model: ${error.message}")
                _statusBannerMessage.value = error.message ?: "Không thể đăng ký Custom Model."
            }
            refreshDiagnosticLogs()
        }
    }

    private val _editingCustom = MutableStateFlow(false)
    val editingCustom = _editingCustom.asStateFlow()

    fun importAutoDetectedCustomDitModel(uris: List<Uri>, full: Boolean = false) = editCustom(null) {
        install(uris, full)
    }

    fun changeCustom(id: String, slot: OpenSlot? = null, uri: Uri? = null, htp: Boolean? = null) =
        editCustom(id) { change(id, slot, uri, htp) to emptyList() }

    private fun editCustom(id: String?, edit: OpenModelStore.() -> Pair<com.example.modelcatalog.OpenModelProfile, List<String>>) {
        if (_editingCustom.value || _loadingModelId.value != null || _isGenerating.value || _isUpscaling.value ||
            activeGenerationJob?.isActive == true) return
        _editingCustom.value = true
        viewModelScope.launch {
            try {
                if (id != null && (_loadedSession.value?.modelId == id || engineOrchestrator.getLoadedSession()?.modelId == id)) {
                    engineOrchestrator.unloadAllModels().getOrThrow()
                    _loadedSession.value = null
                }
                val (profile, skipped) = withContext(Dispatchers.IO) {
                    OpenModelStore(context, downloadManager).edit()
                }
                val spec = profile.spec()
                ModelCatalogRegistry.registerDynamicModel(spec).getOrThrow()
                _catalogVersionTick.update { it + 1 }
                downloadManager.auditAndPurgeInvalidInstallations(spec)
                _statusBannerMessage.value = "Đã lưu ${profile.name} • ${profile.parts.size} tệp." +
                    if (skipped.isEmpty()) "" else " Chưa gán ${skipped.size} tệp. Chọn Thêm để gán thủ công."
                if (skipped.isNotEmpty()) EngineDiagnosticLogger.warn("CustomModel", "Chưa gán: ${skipped.joinToString()}")
            } catch (error: Exception) {
                EngineDiagnosticLogger.error("CustomModel", "Không cập nhật được ${id.orEmpty()}: ${error.message}")
                _statusBannerMessage.value = error.message ?: "Không lưu được model."
            } finally {
                _editingCustom.value = false
                refreshDiagnosticLogs()
            }
        }
    }

    fun analyzeCustomDitManifest(manifestText: String): Result<CustomDitImportPlan> =
        CustomDitModelImporter.analyze(manifestText)

    fun importLocalModelUri(spec: AiModelSpec, uri: Uri) {
        importLocalModelUris(spec, listOf(uri))
    }

    fun importLocalModelUris(
        spec: AiModelSpec,
        uris: List<Uri>,
        targetComponentFileName: String? = null
    ) {
        viewModelScope.launch {
            val res = downloadManager.importLocalModelFiles(
                spec = spec,
                uris = uris,
                currentlyLoadedModelId = _loadedSession.value?.modelId,
                targetComponentFileName = targetComponentFileName
            )
            res.onSuccess { sha ->
                downloadManager.autoDetectExistingModelsOnDisk()
                _hardwareProfile.value = hardwareDetector.inspectDevice()
                _catalogVersionTick.update { it + 1 }
                EngineDiagnosticLogger.info(
                    "ModelManager",
                    "Nhập và xác minh model ${spec.displayName} thành công (SHA-256: $sha; ${uris.size} tệp nguồn)."
                )
                _statusBannerMessage.value =
                    "Đã nhập và xác minh ${spec.displayName} từ ${uris.size} tệp. SHA-256: ${sha.take(8)}…"
            }.onFailure { err ->
                EngineDiagnosticLogger.error("ModelManager", "Nhập model ${spec.displayName} thất bại: ${err.message}")
                _statusBannerMessage.value = err.message ?: "Lỗi nhập file model."
            }
            refreshDiagnosticLogs()
        }
    }

    fun getActiveModelNativeChecklist(): NativeIntegrationChecklist {
        val spec = ModelCatalogRegistry.findById(_activeModelId.value)
            ?: ModelCatalogRegistry.allModels.first()
        return engineOrchestrator.evaluateNativeIntegrationChecklist(spec, _hardwareProfile.value)
    }

    fun refreshLlmDiagnostics() {
        localLlmService.refreshDiagnostics()
    }

    // Persistent AI Memory & RAG Actions
    fun setMemorySearchQuery(query: String) {
        _memorySearchQuery.value = query
        viewModelScope.launch {
            _chatMessageSearchResults.value = workspaceRepository.searchChatHistoryMessages(query)
        }
    }

    fun addMemoryFact(
        factText: String,
        category: String = "Sở thích",
        scope: MemoryScope = MemoryScope.PERSONAL,
        projectName: String = "Workspace Chung",
        importanceScore: Int = 3,
        ttlDays: Int? = null
    ) {
        if (factText.isBlank()) return
        viewModelScope.launch {
            workspaceRepository.addOrUpdateMemoryFact(
                factText = factText,
                category = category,
                scope = scope,
                projectName = projectName,
                importanceScore = importanceScore,
                sourceConversationId = _activeConversationId.value,
                sourceReferenceLabel = "Người dùng thêm",
                ttlDays = ttlDays
            )
            _statusBannerMessage.value = "Đã lưu sự kiện vào Bộ nhớ AI (RAG)."
        }
    }

    fun editMemoryFact(
        factId: Long,
        updatedText: String,
        updatedCategory: String,
        updatedScope: MemoryScope,
        updatedProjectName: String,
        updatedImportance: Int
    ) {
        viewModelScope.launch {
            workspaceRepository.editMemoryFact(
                factId = factId,
                updatedText = updatedText,
                updatedCategory = updatedCategory,
                updatedScope = updatedScope,
                updatedProjectName = updatedProjectName,
                updatedImportance = updatedImportance
            )
            _statusBannerMessage.value = "Đã cập nhật mục ghi nhớ."
        }
    }

    fun toggleMemoryFactForgotten(fact: MemoryFactEntity) {
        viewModelScope.launch {
            val nextForgotten = !fact.isForgotten
            workspaceRepository.setMemoryFactForgotten(fact.id, nextForgotten)
            _statusBannerMessage.value = if (nextForgotten) {
                "Đã đánh dấu quên (không đưa vào ngữ cảnh RAG)."
            } else {
                "Đã khôi phục sự kiện bộ nhớ."
            }
        }
    }

    fun deleteMemoryFact(factId: Long) {
        viewModelScope.launch {
            workspaceRepository.deleteMemoryFact(factId)
            _statusBannerMessage.value = "Đã xóa vĩnh viễn sự kiện bộ nhớ."
        }
    }

    fun summarizeActiveConversation() {
        val convId = _activeConversationId.value ?: return
        viewModelScope.launch {
            val msgs = currentMessages.value.map { (if (it.isUser) "Người dùng" else "My AI") to it.promptText }
            val result = localLlmService.summarizeConversation(msgs)
            workspaceRepository.saveOrUpdateConversationSummary(
                conversationId = convId,
                summaryText = result.text,
                messageCount = msgs.size,
                originType = result.origin.name
            )
            _statusBannerMessage.value = "Đã lưu tóm tắt hội thoại (${result.origin.badgeVi})."
        }
    }

    fun setAutoRetrieveMemoryRag(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoRetrieveMemoryRag(enabled)
        }
    }

    fun setAutoExtractFactsFromChat(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoExtractFactsFromChat(enabled)
        }
    }

    fun releaseMemoryResources() {
        if (_isUpscaling.value || _isUpscalerPreparing.value || _editingCustom.value || _loadingModelId.value != null ||
            _isGenerating.value || activeGenerationJob?.isActive == true
        ) {
            _statusBannerMessage.value = "Hãy đợi tác vụ nạp/tạo ảnh/khởi tạo hoặc upscale kết thúc trước khi giải phóng bộ nhớ."
            return
        }
        viewModelScope.launch {
            val stopped = engineOrchestrator.unloadAllModels()
            if (stopped.isFailure) {
                _statusBannerMessage.value = "Không giải phóng được backend: ${stopped.exceptionOrNull()?.message}"
                return@launch
            }
            // The dedicated QNN upscaler is intentionally warm between upscales;
            // explicit memory release must also stop that private process/context.
            engineOrchestrator.synthesizer.releaseDedicatedUpscalerRuntime()
            _loadedSession.value = null
            System.gc()
            _hardwareProfile.value = hardwareDetector.inspectDevice()
            refreshDiagnosticLogs()
            _statusBannerMessage.value = "Đã giải phóng bộ nhớ, bao gồm context model Upscale."
        }
    }

    // Gallery Actions
    fun setGallerySearchQuery(query: String) {
        _gallerySearchQuery.value = query
    }

    fun setGalleryModelFilter(modelId: String?) {
        _galleryModelFilter.value = modelId
    }

    fun setGalleryFavoritesOnly(favOnly: Boolean) {
        _galleryFavoritesOnly.value = favOnly
    }

    fun openFullScreenImage(image: GeneratedImageEntity?) {
        if (image?.id != _fullScreenImage.value?.id) _upscaleStatusMessage.value = null
        _fullScreenImage.value = image
    }

    fun selectedUpscalerModelId(): String = localDreamUpscalerManager.selectedModelId()

    fun selectUpscalerModel(modelId: String) {
        localDreamUpscalerManager.selectModel(modelId)
    }

    /**
     * Prepare the selected upscaler before image decoding/tiling begins.
     * A model selection supersedes any older warm-up: never let a previous
     * model's slow initialization delay the model the user actually selected.
     */
    fun prepareUpscalerModel(modelId: String) {
        localDreamUpscalerManager.selectModel(modelId)
        if (_isUpscaling.value || _isGenerating.value ||
            _editingCustom.value || _loadingModelId.value != null || activeGenerationJob?.isActive == true
        ) return

        val activeSession = engineOrchestrator.getLoadedSession() ?: _loadedSession.value
        // Do not create a second HTP context beside a non-QNN diffusion backend.
        // The actual Upscale action will unload that backend first, then initialize.
        if (activeSession != null && activeSession.activeBackend != ComputeBackend.QNN_HTP_NPU &&
            photoUpscalers.none { it.id == modelId }) {
            _upscaleStatusMessage.value = "Backend ${activeSession.activeBackend} đang giữ HTP; model upscale sẽ được tải/nạp sau khi bắt đầu và giải phóng backend hiện tại."
            return
        }

        // The dialog can be opened with a model that has not been downloaded yet.
        // Download + verify + prepare now, so the user does not pay that cold-start
        // cost after pressing "Bắt đầu Upscale". Repeated taps on the same chip
        // must not start a second download into the same .part file.
        if (_isUpscalerPreparing.value && preparingUpscalerModelId == modelId) return
        upscalerPreparationJob?.cancel()
        val token = ++upscalerPreparationToken
        preparingUpscalerModelId = modelId
        _isUpscalerPreparing.value = true
        upscalerPreparationJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val hardware = hardwareDetector.inspectDevice()
                _hardwareProfile.value = hardware
                val spec = localDreamUpscalerManager.modelSpecFor(hardware, modelId)
                _upscaleStatusMessage.value = "Đang kiểm tra/tải và xác minh ${spec.displayName} trước khi upscale…"
                val modelFile = localDreamUpscalerManager.ensureInstalled(hardware, modelId) { downloaded, total ->
                    val downloadedMb = downloaded / (1024f * 1024f)
                    val totalMb = if (total > 0L) " / %.1f MB".format(total / (1024f * 1024f)) else ""
                    _upscaleStatusMessage.value =
                        "Đang tải model Upscale ${spec.displayName}: %.1f MB%s".format(downloadedMb, totalMb)
                }
                if (token != upscalerPreparationToken) return@launch

                _upscaleStatusMessage.value = "Đang nạp context ${spec.displayName}; chưa bắt đầu xử lý ảnh…"
                val prepared = engineOrchestrator.synthesizer.prepareUpscalerModel(modelFile)
                if (token == upscalerPreparationToken) {
                    _upscaleStatusMessage.value = if (prepared) {
                        "${spec.displayName} đã nạp sẵn và được giữ trong bộ nhớ. Nhấn Bắt đầu để xử lý ảnh."
                    } else {
                        "${spec.displayName} đã sẵn sàng; backend sẽ hoàn tất khởi tạo khi bắt đầu."
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (token == upscalerPreparationToken) {
                    _upscaleStatusMessage.value =
                        "Chưa thể chuẩn bị model upscale: ${error.message ?: error.javaClass.simpleName}"
                    EngineDiagnosticLogger.warn("LocalDreamUpscaler", _upscaleStatusMessage.value.orEmpty())
                }
            } finally {
                if (token == upscalerPreparationToken) {
                    _isUpscalerPreparing.value = false
                    preparingUpscalerModelId = null
                }
            }
        }
    }

    /**
     * Runs the selected Local Dream 4x upscaler fully on-device.
     * The original gallery entry is never overwritten; a new derivative is saved.
     */
    fun upscaleGalleryImage(image: GeneratedImageEntity, modelId: String = localDreamUpscalerManager.selectedModelId()) {
        if (_isUpscaling.value) {
            _statusBannerMessage.value = "AI Upscale đang chạy. Hãy đợi tác vụ hiện tại hoàn tất."
            return
        }
        if (_isGenerating.value || activeGenerationJob?.isActive == true || _editingCustom.value || _loadingModelId.value != null) {
            _statusBannerMessage.value = "Hãy đợi tác vụ tạo ảnh hoặc nạp model kết thúc trước khi upscale."
            return
        }
        if (image.editMode.startsWith("AI_UPSCALE_")) {
            _statusBannerMessage.value = "Ảnh này đã được AI Upscale 4×. Hãy chọn ảnh gốc để tránh phóng đại lặp lại."
            return
        }

        localDreamUpscalerManager.selectModel(modelId)
        _isUpscaling.value = true
        _upscaleProgressPercent.value = null
        _upscaleStatusMessage.value = if (_isUpscalerPreparing.value) {
            "Đang chờ model upscale khởi tạo sẵn…"
        } else {
            "Đang kiểm tra thiết bị và model upscale cục bộ…"
        }
        viewModelScope.launch(Dispatchers.IO) {
            var resultFile: File? = null
            var thumbnailFile: File? = null
            var persisted = false
            try {
                // If the user confirmed while the picker-triggered warm-up is still
                // running, reuse that job rather than loading the same QNN graph twice.
                upscalerPreparationJob?.join()
                val hardware = hardwareDetector.inspectDevice()
                _hardwareProfile.value = hardware
                val modelSpec = localDreamUpscalerManager.modelSpecFor(hardware, modelId)
                _upscaleStatusMessage.value = "Đang chuẩn bị model ${modelSpec.fileName} (${modelSpec.sizeLabel})…"
                val modelFile = localDreamUpscalerManager.ensureInstalled(hardware, modelId) { downloaded, total ->
                    val downloadedMb = downloaded / (1024f * 1024f)
                    val totalMb = if (total > 0L) " / %.1f MB".format(total / (1024f * 1024f)) else ""
                    _upscaleStatusMessage.value = "Đang tải model AI Upscale: %.1f MB%s".format(downloadedMb, totalMb)
                }

                val photo = photoUpscalers.any { it.id == modelId }
                if (photo) engineOrchestrator.synthesizer.releaseDedicatedUpscalerRuntime()
                val currentSession = engineOrchestrator.getLoadedSession() ?: _loadedSession.value
                if (currentSession != null && (photo || currentSession.activeBackend != ComputeBackend.QNN_HTP_NPU)) {
                    _upscaleStatusMessage.value = "Đang giải phóng backend ${currentSession.activeBackend} để dành bộ nhớ cho upscale…"
                    val unload = engineOrchestrator.unloadAllModels()
                    if (unload.isFailure) {
                        throw IllegalStateException("Không thể giải phóng backend hiện tại: ${unload.exceptionOrNull()?.message}")
                    }
                    _loadedSession.value = null
                }

                // /upscale loads the graph on cache miss. Avoid a second prepare request.
                _upscaleStatusMessage.value = "Đang xử lý 4× với ${modelSpec.displayName} trên ${if (photo) "CPU" else "NPU"}…"
                val upscaleResult = engineOrchestrator.synthesizer.upscaleImage(
                    sourceFile = File(image.imagePath),
                    modelFile = modelFile,
                    onProgress = { percent -> _upscaleProgressPercent.value = percent }
                )
                resultFile = upscaleResult.imageFile

                _upscaleStatusMessage.value = "Đang tạo thumbnail và lưu ảnh mới vào Gallery…"
                val createdThumbnail = createUpscaleThumbnail(upscaleResult.imageFile)
                thumbnailFile = createdThumbnail
                val saved = workspaceRepository.recordUpscaledGalleryImage(
                    source = image,
                    imageFile = upscaleResult.imageFile,
                    thumbnailFile = createdThumbnail,
                    width = upscaleResult.width,
                    height = upscaleResult.height,
                    durationMs = upscaleResult.durationMs,
                    backendUsed = upscaleResult.backendLabel,
                    upscalerId = modelSpec.id,
                    upscalerName = modelSpec.displayName,
                    outputScale = 4
                )
                persisted = true
                _fullScreenImage.value = saved
                val success = "Đã upscale 4×: ${saved.width}×${saved.height}px · ${upscaleResult.durationMs} ms. Ảnh gốc vẫn được giữ nguyên."
                _upscaleStatusMessage.value = success
                _statusBannerMessage.value = success
                refreshDiagnosticLogs()
            } catch (error: Exception) {
                if (!persisted) {
                    thumbnailFile?.delete()
                    resultFile?.delete()
                }
                val message = "AI Upscale thất bại: ${error.message ?: error.javaClass.simpleName}"
                _upscaleStatusMessage.value = message
                _statusBannerMessage.value = message
                EngineDiagnosticLogger.error("LocalDreamUpscaler", message)
            } finally {
                _isUpscaling.value = false
            }
        }
    }

    private fun createUpscaleThumbnail(source: File): File {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Không đọc được kích thước ảnh upscale." }
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > 640 || bounds.outHeight / sampleSize > 640) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = BitmapFactory.decodeFile(source.absolutePath, options)
            ?: throw IllegalStateException("Không tạo được thumbnail cho ảnh upscale.")
        val target = File(workspaceRepository.workspaceThumbsDir, "upscale_thumb_${System.nanoTime()}.jpg")
        try {
            target.outputStream().buffered().use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)) {
                    throw IllegalStateException("Không ghi được thumbnail ảnh upscale.")
                }
            }
        } catch (error: Exception) {
            target.delete()
            throw error
        } finally {
            bitmap.recycle()
        }
        return target
    }

    fun toggleFavorite(image: GeneratedImageEntity) {
        viewModelScope.launch {
            workspaceRepository.toggleFavoriteImage(image.id, !image.isFavorite)
            if (_fullScreenImage.value?.id == image.id) {
                _fullScreenImage.value = image.copy(isFavorite = !image.isFavorite)
            }
        }
    }

    fun deleteGalleryImage(image: GeneratedImageEntity) {
        deleteGalleryImages(listOf(image))
    }

    /** Safe, non-destructive batch export to Android MediaStore (Android 10+). */
    fun exportGalleryImages(images: List<GeneratedImageEntity>) {
        if (images.isEmpty()) return
        viewModelScope.launch {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                _statusBannerMessage.value = "Android 9 cần quyền lưu trữ riêng; chưa xuất hàng loạt trên phiên bản này."
                return@launch
            }
            var saved = 0
            val resolver = context.contentResolver
            withContext(Dispatchers.IO) {
                images.distinctBy { it.id }.forEachIndexed { index, image ->
                    try {
                        val source = File(image.imagePath)
                        if (!source.isFile) throw java.io.FileNotFoundException(source.name)
                        val extension = imageFileExtension(source)
                        val mimeType = imageMimeType(source)
                        val name = "MyAI_${image.id}_${System.currentTimeMillis()}_${index}.$extension"
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, name)
                            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyAI")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            ?: throw java.io.IOException("MediaStore insert returned null")
                        try {
                            resolver.openOutputStream(uri)?.use { output ->
                                source.inputStream().use { input -> input.copyTo(output) }
                            } ?: throw java.io.IOException("Cannot open MediaStore output")
                            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                            resolver.update(uri, done, null, null)
                            saved++
                        } catch (e: Exception) {
                            resolver.delete(uri, null, null) // Do not leave partial exports.
                            throw e
                        }
                    } catch (_: Exception) { /* Count failures and continue other files. */ }
                    _statusBannerMessage.value = "Đang lưu $saved/${images.size} ảnh (${index + 1}/${images.size} đã xử lý)"
                }
            }
            _statusBannerMessage.value = "Đã lưu $saved/${images.size} ảnh vào Pictures/MyAI."
        }
    }

    /** Share only actual generated files via FileProvider, never raw file:// paths. */
    fun shareGalleryImages(images: List<GeneratedImageEntity>) {
        if (images.isEmpty()) return
        try {
            val uris = ArrayList<Uri>()
            images.distinctBy { it.id }.forEach { img ->
                val file = File(img.imagePath)
                if (file.isFile && file.canonicalFile.parentFile == workspaceRepository.workspaceImagesDir.canonicalFile) {
                    uris.add(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
                }
            }
            if (uris.isEmpty()) {
                _statusBannerMessage.value = "Không còn tệp ảnh hợp lệ để chia sẻ."
                return
            }
            val shareIntent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
                else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newUri(context.contentResolver, "MyAI images", uris.first()).also { clip ->
                    uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
                }
            }
            context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ ${uris.size} ảnh").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            _statusBannerMessage.value = "Không thể chia sẻ ảnh: ${e.message}"
        }
    }

    fun deleteGalleryImages(images: List<GeneratedImageEntity>) {
        if (images.isEmpty()) return
        viewModelScope.launch {
            var deleted = 0
            images.distinctBy { it.id }.forEach { image ->
                runCatching { workspaceRepository.deleteGalleryImageSafely(image) }
                    .onSuccess {
                        explicitImageFeedback.delete(image.id)
                        deleted++
                    }
            }
            _feedbackTick.update { it + 1 }
            if (images.any { it.id == _fullScreenImage.value?.id }) _fullScreenImage.value = null
            _statusBannerMessage.value = "Đã xóa $deleted/${images.size} ảnh trong thư viện MyAI."
        }
    }

    fun openConversationForImage(image: GeneratedImageEntity) {
        _activeConversationId.value = image.conversationId
        _fullScreenImage.value = null
        _currentDestination.value = MainDestination.CHAT
    }

    fun saveImageToDeviceGallery(imagePath: String) {
        viewModelScope.launch {
            try {
                val file = File(imagePath)
                if (!file.exists()) {
                    _statusBannerMessage.value = "Không tìm thấy tệp ảnh gốc."
                    return@launch
                }
                val resolver = context.contentResolver
                val contentValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, imageMimeType(file))
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyAI")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(file).use { input -> input.copyTo(out) }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        contentValues.clear()
                        contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, contentValues, null, null)
                    }
                    _statusBannerMessage.value = "Đã lưu vào Pictures/MyAI."
                }
            } catch (_: Exception) {
                _statusBannerMessage.value = "Đã lưu tại: $imagePath"
            }
        }
    }

    fun shareImageFile(imagePath: String, prompt: String) {
        try {
            val file = File(imagePath)
            if (!file.exists()) {
                _statusBannerMessage.value = "Không tìm thấy tệp ảnh."
                return
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = imageMimeType(file)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "My AI: $prompt")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Chia sẻ ảnh").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (e: Exception) {
            _statusBannerMessage.value = "Không thể chia sẻ: ${e.message}"
        }
    }

    private fun imageFileExtension(file: File): String = when (file.extension.lowercase()) {
        "jpg", "jpeg" -> "jpg"
        "webp" -> "webp"
        else -> "png"
    }

    private fun imageMimeType(file: File): String = when (file.extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        else -> "image/png"
    }

    // Shared Workspace Rules & Backup Actions
    fun addWorkspaceRule(title: String, promptAddition: String, negativeAddition: String, category: String) {
        if (title.isBlank() || promptAddition.isBlank()) return
        viewModelScope.launch {
            workspaceRepository.addWorkspaceRule(title.trim(), promptAddition.trim(), negativeAddition.trim(), category)
            _statusBannerMessage.value = "Đã lưu quy tắc '$title'."
        }
    }

    fun toggleWorkspaceRule(rule: WorkspaceContextRuleEntity) {
        viewModelScope.launch {
            workspaceRepository.toggleWorkspaceRule(rule.id, !rule.isActiveInWorkspace)
        }
    }

    fun deleteWorkspaceRule(ruleId: Long) {
        viewModelScope.launch {
            workspaceRepository.deleteWorkspaceRule(ruleId)
        }
    }

    fun exportWorkspaceBackup() {
        viewModelScope.launch {
            val res = workspaceRepository.exportWorkspaceMetadataBackup()
            res.onSuccess { file ->
                _statusBannerMessage.value = "Đã sao lưu: ${file.name}"
            }.onFailure { err ->
                _statusBannerMessage.value = "Lỗi sao lưu: ${err.message}"
            }
        }
    }

    fun clearAllWorkspaceData() {
        viewModelScope.launch {
            workspaceRepository.clearAllWorkspaceMemory()
            explicitImageFeedback.clearAll()
            _feedbackTick.update { it + 1 }
            val newConv = workspaceRepository.createOrGetInitialConversation(_activeModelId.value)
            _activeConversationId.value = newConv.id
            _statusBannerMessage.value = "Đã xóa dữ liệu ứng dụng."
        }
    }

    // Settings updates
    fun setThemeMode(mode: ThemeModePreference) {
        viewModelScope.launch { preferencesManager.setThemeMode(mode) }
    }

    fun setAppLanguage(lang: String) {
        viewModelScope.launch { preferencesManager.setAppLanguage(lang) }
    }

    fun setCompactDensity(compact: Boolean) {
        viewModelScope.launch { preferencesManager.setCompactDensity(compact) }
    }

    fun setDefaultModel(modelId: String) {
        viewModelScope.launch {
            preferencesManager.setDefaultModelId(modelId)
            selectActiveModel(modelId)
        }
    }

    fun setBackendSelectionMode(mode: BackendSelectionMode) {
        if (_isUpscaling.value || _isGenerating.value || _editingCustom.value || _loadingModelId.value != null || activeGenerationJob?.isActive == true) {
            _statusBannerMessage.value = "Đợi tác vụ hiện tại kết thúc trước khi đổi bộ xử lý."
            return
        }
        _loadingModelId.value = _activeModelId.value
        viewModelScope.launch {
            try {
                preferencesManager.setBackendSelectionMode(mode)
                val spec = ModelCatalogRegistry.findById(_activeModelId.value) ?: return@launch
                val verifiedOnDisk = withContext(Dispatchers.IO) {
                    downloadManager.verifyModelInstallationOnDisk(spec).isValid
                }
                if (verifiedOnDisk) {
                    // A backend change is a reload: do not reuse the old backend session.
                    val stopped = engineOrchestrator.unloadAllModels()
                    if (stopped.isFailure) {
                        _statusBannerMessage.value = "Không thể giải phóng backend cũ: ${stopped.exceptionOrNull()?.message}"
                        return@launch
                    }
                    _loadedSession.value = null
                    val load = engineOrchestrator.ensureModelLoaded(spec, resolvePreferredBackend(mode))
                    load.onSuccess { _loadedSession.value = it }.onFailure {
                        _statusBannerMessage.value = "Không nạp được model với bộ xử lý mới: ${it.message}"
                    }
                }
            } catch (e: Exception) {
                _statusBannerMessage.value = "Lỗi đổi bộ xử lý: ${e.message}"
            } finally {
                _loadingModelId.value = null
                refreshDiagnosticLogs()
            }
        }
    }

    fun setMaxResolutionCap(cap: Int) {
        resolutionCapOverride = cap
        viewModelScope.launch { preferencesManager.setMaxResolutionCap(cap) }
    }

    fun setOfflineModeOnly(offline: Boolean) {
        viewModelScope.launch {
            preferencesManager.setOfflineModeOnly(offline)
            if (offline) {
                _isResearchModeEnabledInChat.value = false
            }
        }
    }

    fun setAutoResearchForImages(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setAutoResearchForImages(enabled) }
    }

    fun setAllowInternetResearch(allow: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAllowInternetResearch(allow)
            if (!allow) {
                _isResearchModeEnabledInChat.value = false
            }
        }
    }

    fun setSaveChatHistoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setSaveChatHistoryEnabled(enabled)
        }
    }

    fun setEnableAppPromptKeywordFilter(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setEnableAppPromptKeywordFilter(enabled)
            EngineDiagnosticLogger.info(
                "FilterAudit",
                "Cập nhật cấu hình: enableAppPromptKeywordFilter=$enabled"
            )
        }
    }

    fun setCustomBlockedKeywordsCsv(csv: String) {
        viewModelScope.launch {
            preferencesManager.setCustomBlockedKeywordsCsv(csv)
            val count = csv.split(",", ";", "\n").count { it.trim().isNotEmpty() }
            EngineDiagnosticLogger.info(
                "FilterAudit",
                "Cập nhật danh sách từ khóa bộ lọc cá nhân: $count từ khóa."
            )
        }
    }

    fun setDefaultNegativePromptText(text: String) {
        viewModelScope.launch {
            preferencesManager.setDefaultNegativePromptText(text)
        }
    }

    fun setAutoAppendDefaultNegativePrompt(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoAppendDefaultNegativePrompt(enabled)
            EngineDiagnosticLogger.info(
                "FilterAudit",
                "Cập nhật cấu hình: autoAppendDefaultNegativePrompt=$enabled"
            )
        }
    }

    fun setAutoInjectWorkspaceStyleRules(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoInjectWorkspaceStyleRules(enabled)
            EngineDiagnosticLogger.info(
                "FilterAudit",
                "Cập nhật cấu hình: autoInjectWorkspaceStyleRules=$enabled"
            )
        }
    }

    fun setAutoRewritePromptInResearchMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoRewritePromptInResearchMode(enabled)
            EngineDiagnosticLogger.info(
                "FilterAudit",
                "Cập nhật cấu hình: autoRewritePromptInResearchMode=$enabled"
            )
        }
    }

    fun setEnforceHardwareSafeParameterBounds(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setEnforceHardwareSafeParameterBounds(enabled)
            EngineDiagnosticLogger.info(
                "FilterAudit",
                "Cập nhật cấu hình: enforceHardwareSafeParameterBounds=$enabled"
            )
        }
    }

    fun setEnableExperienceMemory(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setEnableExperienceMemory(enabled)
            _statusBannerMessage.value = if (enabled) {
                "Đã bật Bộ nhớ Kinh nghiệm tạo ảnh cục bộ."
            } else {
                "Đã tắt lưu Bộ nhớ Kinh nghiệm mới."
            }
        }
    }

    fun setAutoRetryOnQualityFail(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAutoRetryOnQualityFail(enabled)
        }
    }

    fun setMaxQualityRetries(retries: Int) {
        viewModelScope.launch {
            preferencesManager.setMaxQualityRetries(retries)
        }
    }

    fun deleteExperienceRecord(id: Long) {
        viewModelScope.launch {
            workspaceRepository.deleteExperience(id)
            _statusBannerMessage.value = "Đã xóa bản ghi kinh nghiệm."
        }
    }

    fun clearAllExperienceRecords() {
        viewModelScope.launch {
            workspaceRepository.clearAllExperiences()
            _statusBannerMessage.value = "Đã xóa toàn bộ Bộ nhớ Kinh nghiệm."
        }
    }

    fun resetFailedSlotAndUnload() {
        viewModelScope.launch {
            engineOrchestrator.unloadAllModels()
            _loadedSession.value = null
            VlmExecutionGate.resetFailedSlotToIdle("Người dùng đã đặt lại trạng thái khay model về IDLE.")
            refreshDiagnosticLogs()
            _statusBannerMessage.value = "Đã đặt lại khay model về trạng thái rỗi."
        }
    }

    private fun resolvePreferredBackend(mode: BackendSelectionMode): ComputeBackend? {
        return when (mode) {
            BackendSelectionMode.AUTO -> null
            BackendSelectionMode.FORCE_NPU -> ComputeBackend.QNN_HTP_NPU
            BackendSelectionMode.FORCE_GPU -> ComputeBackend.MNN_OPENCL_GPU
            BackendSelectionMode.FORCE_CPU -> ComputeBackend.MNN_ARM_CPU
        }
    }
}

