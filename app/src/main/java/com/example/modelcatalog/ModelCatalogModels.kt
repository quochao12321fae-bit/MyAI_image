package com.example.modelcatalog

enum class ComputeBackend(val displayName: String, val shortTag: String, val shortLabel: String) {
    QNN_HTP_NPU("Qualcomm QNN HTP (Hexagon NPU)", "NPU • QNN", "NPU"),
    MNN_OPENCL_GPU("MNN OpenCL / Vulkan (GPU)", "GPU • MNN", "GPU"),
    MNN_ARM_CPU("MNN ARM64 NEON (CPU)", "CPU • MNN", "CPU"),
    GGML_CPU("GGML ARM64 (CPU)", "CPU • GGML", "CPU"),
    LOCAL_DREAM_HTTP("Local Dream Backend Server (HTTP 8081)", "LocalDream • 8081", "Server 8081"),
    NONE("Chưa có Runtime thực thi", "Thiếu Runtime", "Không hỗ trợ")
}

enum class ModelCompatibilityStatus(val badgeText: String, val canExecuteLocally: Boolean) {
    NPU_SUPPORTED("Tương thích NPU", true),
    CPU_GPU_ONLY("Tương thích CPU/GPU", true),
    EXPERIMENTAL("Thực nghiệm", true),
    INSUFFICIENT_MEMORY("Thiếu RAM/Bộ nhớ", false),
    INCOMPATIBLE_ABI("Sai kiến trúc ABI", false),
    RUNTIME_PACKAGED_NOT_EXTRACTED("Core trong APK • chưa giải nén", false),
    MISSING_DIT_RUNTIME("Thiếu DiT Engine", false),
    MISSING_QNN_RUNTIME("Thiếu QNN Runtime", false),
    MISSING_RUNTIME("Thiếu Runtime C++", false),
    UNSUPPORTED_ON_DEVICE("Không tương thích", false)
}

/**
 * 5-State Readiness Matrix separating Download, Install, Load, CPU/GPU, and NPU capabilities.
 */
data class ModelReadinessMatrix(
    val canDownload: Boolean,
    val canInstall: Boolean,
    val canLoadModel: Boolean,
    val canRunOnCpuGpu: Boolean,
    val canRunOnNpu: Boolean
) {
    fun summaryLines(): List<Pair<String, Boolean>> = listOf(
        "1. Có thể tải (Downloadable)" to canDownload,
        "2. Có thể cài (Installable)" to canInstall,
        "3. Có thể nạp (Loadable)" to canLoadModel,
        "4. Có thể chạy CPU/GPU" to canRunOnCpuGpu,
        "5. Có thể chạy NPU (Hexagon)" to canRunOnNpu
    )
}

/**
 * 5 trạng thái hệ thống Local Dream bắt buộc phân biệt rõ ràng:
 * 1. Chưa cài đặt native runtime (RUNTIME_NOT_INSTALLED)
 * 2. Đã có runtime nhưng chưa khởi động (RUNTIME_INSTALLED_NOT_STARTED)
 * 3. Đang chạy runtime nhưng chưa nạp model (RUNTIME_RUNNING_NO_MODEL_LOADED)
 * 4. Đã cài model nhưng chưa nạp vào RAM/NPU (MODEL_INSTALLED_NOT_LOADED)
 * 5. Sẵn sàng tạo ảnh (READY_TO_GENERATE)
 */
enum class LocalDreamSystemState(
    val stepIndex: Int,
    val titleVi: String,
    val descriptionVi: String,
    val isReadyOrStartable: Boolean
) {
    RUNTIME_NOT_INSTALLED(
        stepIndex = 1,
        titleVi = "1. Chưa cài đặt native runtime",
        descriptionVi = "Chưa tìm thấy libstable_diffusion_core.so trong nativeLibraryDir và cổng 127.0.0.1:8081 chưa phản hồi. Cần biên dịch C++ NDK trên MacBook hoặc bật Local Dream.",
        isReadyOrStartable = false
    ),
    RUNTIME_INSTALLED_NOT_STARTED(
        stepIndex = 2,
        titleVi = "2. Đã có runtime nhưng chưa khởi động",
        descriptionVi = "Đã có thực thi native C++ trên thiết bị nhưng tiến trình HTTP backend chưa khởi chạy (sẽ tự động bật khi chọn model).",
        isReadyOrStartable = true
    ),
    RUNTIME_RUNNING_NO_MODEL_LOADED(
        stepIndex = 3,
        titleVi = "3. Đang chạy runtime nhưng chưa nạp model",
        descriptionVi = "Tiến trình Local Dream HTTP 8081 đang hoạt động nhưng chưa có gói trọng số model nào được cài đặt/chọn.",
        isReadyOrStartable = true
    ),
    MODEL_INSTALLED_NOT_LOADED(
        stepIndex = 4,
        titleVi = "4. Đã cài model nhưng chưa nạp vào RAM/NPU",
        descriptionVi = "Đã xác minh đầy đủ tệp trọng số model trên bộ nhớ máy; chưa nạp vào RAM/NPU (sẽ tự nạp khi nhấn Tạo ảnh).",
        isReadyOrStartable = true
    ),
    READY_TO_GENERATE(
        stepIndex = 5,
        titleVi = "5. Sẵn sàng tạo ảnh",
        descriptionVi = "Runtime C++ đang chạy và model đã nạp vào RAM/NPU, sẵn sàng tạo ảnh trên thiết bị.",
        isReadyOrStartable = true
    );

    companion object {
        fun resolve(
            hasNativeRuntimeBinary: Boolean,
            isBackendServerRunning: Boolean,
            hasInstalledModelOnDisk: Boolean,
            isModelLoadedInRamOrNpu: Boolean
        ): LocalDreamSystemState = when {
            isModelLoadedInRamOrNpu && (isBackendServerRunning || hasNativeRuntimeBinary) && hasInstalledModelOnDisk ->
                READY_TO_GENERATE
            hasInstalledModelOnDisk && (hasNativeRuntimeBinary || isBackendServerRunning) ->
                MODEL_INSTALLED_NOT_LOADED
            isBackendServerRunning && !hasInstalledModelOnDisk ->
                RUNTIME_RUNNING_NO_MODEL_LOADED
            hasNativeRuntimeBinary && !isBackendServerRunning ->
                RUNTIME_INSTALLED_NOT_STARTED
            else ->
                RUNTIME_NOT_INSTALLED
        }
    }
}

/**
 * 4-Stage Native Integration Readiness per Section 1 & 7 of PROMPT_AI_STUDIO_VI.md:
 * - MODEL_AVAILABLE: Đã có model trên đĩa (verified weight files).
 * - RUNTIME_PRESENT: Đã có thư viện native C++ (.so) hoặc Local Dream HTTP Server.
 * - ENGINE_LOADED: Đã nạp engine/model vào RAM/NPU (POST /tokenize phản hồi).
 * - GENERATION_TESTED: Đã tạo ảnh thử nghiệm thành công trên phiên hiện tại.
 */
enum class NativeIntegrationStage(val labelVi: String) {
    MODEL_AVAILABLE("1. Đã có model trên đĩa (MODEL_AVAILABLE)"),
    RUNTIME_PRESENT("2. Đã có thư viện native C++ (RUNTIME_PRESENT)"),
    ENGINE_LOADED("3. Đã nạp engine vào RAM/NPU (ENGINE_LOADED)"),
    GENERATION_TESTED("4. Đã kiểm thử tạo ảnh thực tế (GENERATION_TESTED)")
}

data class NativeIntegrationChecklist(
    val modelAvailable: Boolean,
    val runtimePresent: Boolean,
    val engineLoaded: Boolean,
    val generationTested: Boolean,
    val honestStatusBannerVi: String,
    val systemState: LocalDreamSystemState = LocalDreamSystemState.resolve(
        hasNativeRuntimeBinary = runtimePresent,
        isBackendServerRunning = engineLoaded,
        hasInstalledModelOnDisk = modelAvailable,
        isModelLoadedInRamOrNpu = engineLoaded
    )
) {
    fun stages(): List<Pair<NativeIntegrationStage, Boolean>> = listOf(
        NativeIntegrationStage.MODEL_AVAILABLE to modelAvailable,
        NativeIntegrationStage.RUNTIME_PRESENT to runtimePresent,
        NativeIntegrationStage.ENGINE_LOADED to engineLoaded,
        NativeIntegrationStage.GENERATION_TESTED to generationTested
    )
}

/**
 * Phân biệt rõ xác minh SHA-256 từ nguồn gốc (Trusted Upstream) với xác minh kích thước + băm cục bộ sau tải.
 */
enum class ChecksumVerificationStatus(val badgeVi: String, val detailVi: String) {
    TRUSTED_UPSTREAM_SHA256(
        badgeVi = "SHA-256 Nguồn gốc đã xác thực",
        detailVi = "Khớp mã băm SHA-256 công bố chính thức từ kho lưu trữ."
    ),
    LOCAL_MANIFEST_SIZE_AND_HASH(
        badgeVi = "Đã kiểm tra dung lượng & băm cục bộ (Chưa có checksum từ server)",
        detailVi = "Đã kiểm tra đủ danh sách file trọng số, magic header và lưu SHA-256 cục bộ sau khi tải (Hugging Face resolve không cung cấp trước manifest SHA-256)."
    ),
    UNVERIFIED_REMOTE_CHECKSUM(
        badgeVi = "Chưa có checksum từ server",
        detailVi = "Gói tải từ xa chưa có mã băm SHA-256 đối chiếu từ server trước khi tải."
    )
}

/**
 * Explicit failure classification for Local Dream model & runtime diagnostics.
 */
enum class RuntimeFailureReason(val code: String, val shortTitle: String, val userGuidance: String) {
    NONE(
        code = "OK",
        shortTitle = "Sẵn sàng",
        userGuidance = "Model và runtime đã xác minh đầy đủ."
    ),
    MODEL_NOT_DOWNLOADED(
        code = "MODEL_NOT_DOWNLOADED",
        shortTitle = "Chưa tải",
        userGuidance = "Nhấn 'Tải xuống' hoặc 'Nhập file' để cài đặt gói trọng số."
    ),
    MISSING_WEIGHT_FILES(
        code = "MISSING_WEIGHT_FILES",
        shortTitle = "Thiếu file trọng số",
        userGuidance = "Thư mục model thiếu các file bắt buộc (unet/vae/clip/tokenizer). Hãy tải lại hoặc nhập đủ gói."
    ),
    CORRUPTED_FILE(
        code = "CORRUPTED_FILE",
        shortTitle = "File lỗi / Sai SHA-256",
        userGuidance = "Tệp trọng số bị hỏng hoặc không khớp dung lượng/checksum. Hãy xóa và tải lại."
    ),
    INCOMPATIBLE_ABI(
        code = "INCOMPATIBLE_ABI",
        shortTitle = "Sai kiến trúc ABI",
        userGuidance = "Local Dream yêu cầu kiến trúc 64-bit arm64-v8a."
    ),
    INCOMPATIBLE_HARDWARE(
        code = "INCOMPATIBLE_HARDWARE",
        shortTitle = "Phần cứng chưa hỗ trợ",
        userGuidance = "Model này yêu cầu dòng chip Snapdragon cao hơn hoặc nhiều RAM/bộ nhớ hơn."
    ),
    MISSING_NATIVE_JNI_SO(
        code = "MISSING_NATIVE_JNI_SO",
        shortTitle = "Thiếu libstable_diffusion_core.so",
        userGuidance = "APK chưa đóng gói libstable_diffusion_core.so (cần biên dịch với bản Qualcomm QNN SDK khớp mã nguồn Local Dream & MNN C++) và cổng Local Dream 127.0.0.1:8081 chưa bật."
    ),
    MISSING_MNN_OR_QNN_RUNTIME(
        code = "MISSING_MNN_OR_QNN_RUNTIME",
        shortTitle = "Thiếu QNN / DiT Runtime",
        userGuidance = "Model NPU/DiT yêu cầu chip Qualcomm Snapdragon tương thích cùng libQnnHtp.so hoặc libdit_engine.so."
    ),
    AUTH_REQUIRED(
        code = "AUTH_REQUIRED",
        shortTitle = "Cần xác thực",
        userGuidance = "Nguồn tải yêu cầu Hugging Face Access Token (HTTP 401/403)."
    ),
    INVALID_DOWNLOAD_URL(
        code = "INVALID_DOWNLOAD_URL",
        shortTitle = "URL tải lỗi",
        userGuidance = "Đường dẫn tải không hợp lệ hoặc máy chủ từ chối kết nối."
    ),
    UNSUPPORTED_MODEL_ARCHITECTURE(
        code = "UNSUPPORTED_MODEL_ARCHITECTURE",
        shortTitle = "Kiến trúc model chưa được hỗ trợ",
        userGuidance = "FLUX.3 cần native loader, tensor converter và pipeline riêng; runtime Qualcomm hiện tại chưa có đủ các thành phần này."
    )
}

enum class ModelRuntimeFamily(val label: String) {
    ALL("Tất cả"),
    MNN_CPU_GPU("MNN (CPU/GPU)"),
    QNN_NPU("QNN (Snapdragon NPU)"),
    CUSTOM("Custom • GGML"),
    DIT_NPU("DiT Engine (SM8750+)")
}

enum class ModelArchitectureFamily(val label: String) {
    ALL("Tất cả"),
    SD15("SD 1.5"),
    SDXL("SDXL"),
    AUTO("Tự nhận diện"),
    FLUX_DIT("FLUX / DiT")
}

enum class ModelSizeTier(val label: String) {
    ALL("Mọi dung lượng"),
    UNDER_1_5GB("Dưới 1.5 GB (SD 1.5)"),
    OVER_3GB("Trên 3 GB (SDXL / DiT)")
}

enum class ModelInstallState(val label: String) {
    NOT_INSTALLED("Chưa cài đặt"),
    DOWNLOADING("Đang tải"),
    VERIFYING("Đang giải nén & xác minh"),
    PAUSED("Tạm dừng"),
    INSTALLED("Đã cài đặt"),
    LOADING("Đang nạp"),
    READY("Sẵn sàng"),
    GENERATING("Đang tạo ảnh"),
    ERROR("Lỗi")
}

enum class ModelTaskCapability(val label: String) {
    TEXT_TO_IMAGE("Tạo ảnh từ văn bản"),
    IMAGE_TO_IMAGE("Biến đổi ảnh (Img2Img)"),
    INPAINT_MASK("Chỉnh sửa vùng chọn (Inpaint)"),
    VARIATION("Tạo biến thể"),
    MULTI_REFERENCE("Kết hợp đa ảnh")
}

data class ModelParameterSpec(
    val supportedResolutions: List<Pair<Int, Int>>,
    val defaultWidth: Int,
    val defaultHeight: Int,
    val minSteps: Int,
    val maxSteps: Int,
    val defaultSteps: Int,
    val minGuidanceScale: Float,
    val maxGuidanceScale: Float,
    val defaultGuidanceScale: Float,
    val supportedSamplers: List<String>,
    val defaultSampler: String,
    val defaultPromptSuggestion: String = "",
    val defaultNegativePromptSuggestion: String = "",
    val supportsNegativePrompt: Boolean = true,
    val maxReferenceImages: Int = 1
)

/**
 * Defines a required weight file inside the model's installation directory on disk.
 * Mirrors the exact per-type file layouts required by `xororz/local-dream` (`main.cpp` & `Model.kt`).
 */
data class RequiredWeightFileSpec(
    val fileName: String,
    val description: String,
    val minValidSizeBytes: Long,
    val expectedMagicHeader: String? = null,
    val remoteDownloadUrl: String? = null,
    val expectedSha256: String? = null
)

/**
 * Metadata and strict hardware/file requirements for an AI model in Local Dream (`xororz/local-dream`).
 */
data class AiModelSpec(
    val id: String,
    val displayName: String,
    val version: String,
    val revision: String = "main",
    val developer: String,
    val baseModelAuthor: String = developer,
    val modelFamily: String, // "SD 1.5", "SDXL", "FLUX", "DiT"
    val architecture: String,
    val localDreamBackendType: String, // "sd15cpu", "sd15npu", "sdxl", "sdxlmnn", "klein", "flux3klein", "zimage", "qwen21", "krea2turbo"
    val ditMarkerFileName: String? = null, // "KLEIN", "ZIMAGE", "QWEN_IMAGE_2_1", "KREA_2_TURBO"
    val runtimeFamily: ModelRuntimeFamily,
    val architectureFamily: ModelArchitectureFamily,
    val sizeTier: ModelSizeTier,
    val fileFormat: String,
    val downloadSizeBytes: Long,
    val approximateSizeLabel: String,
    val minRamMb: Int,
    val recommendedRamMb: Int,
    val minSnapdragonTier: Int, // 0 = Any ARM64 CPU/GPU, 1 = SD 8 Gen 1+, 2 = SD 8 Gen 2+, 3 = SD 8 Gen 3 / 8 Elite (SM8650/SM8750+)
    val requiresSm8750ForDit: Boolean = false,
    val supportedBackends: List<ComputeBackend>,
    val capabilities: Set<ModelTaskCapability>,
    val expectedLatencyLabel: String,
    val qualityRating: Int,
    val speedRating: Int,
    val description: String,
    val technicalNotes: String,
    val officialSourceUrl: String,
    val downloadPackageUrl: String,
    val isZipArchive: Boolean = true,
    val multiFilePackageEntries: List<String> = emptyList(), // "<remotePath>|<localFileName>" from Model.kt
    val licenseName: String,
    val requiresAuthToken: Boolean = false,
    val isLightweight: Boolean,
    val isPhotorealisticSpecialized: Boolean,
    val requiresVerifiedQnnContextBinary: Boolean,
    val requiredNativeJniLibs: List<String>,
    val requiredWeightFiles: List<RequiredWeightFileSpec>,
    val verifiedCompatibleDevices: List<String> = emptyList(),
    val searchKeywords: List<String> = emptyList(),
    val parameterSpec: ModelParameterSpec,
    val engineId: String
)

data class HardwareProfile(
    val socManufacturer: String,
    val socModel: String,
    val boardPlatform: String,
    val cpuAbi: String,
    val supportedAbis: List<String>,
    val isArm64Supported: Boolean,
    val isEmulator: Boolean = false,
    val isQualcommSnapdragon: Boolean,
    val snapdragonGenerationTier: Int, // 0 = Non-Snapdragon/Older, 1 = 8 Gen 1, 2 = 8 Gen 2, 3 = 8 Gen 3 / 8 Elite
    val isSm8750OrNewer: Boolean = false,
    val chipsetSuffix: String? = null, // "8gen1", "8gen2", "min", or null
    val hexagonNpuVersion: String,
    val hasSystemQnnHtpSo: Boolean,
    val hasSystemOpenClSo: Boolean,
    val hasSystemVulkanFeature: Boolean,
    val hasNativeCoreExecutable: Boolean, // libstable_diffusion_core.so in nativeLibraryDir
    val hasNativeCorePackaged: Boolean = false, // bundled in APK, not necessarily extracted
    val hasDitEngineExecutable: Boolean,  // libdit_engine.so in nativeLibraryDir
    val hasAppBundledMnnJni: Boolean,
    val hasAppBundledQnnJni: Boolean,
    val hasCvtBaseAssets: Boolean = false,
    val isLocalDreamHttpServerReachable: Boolean = false,
    val localDreamHttpEndpoint: String = "http://127.0.0.1:8081",
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowMemoryState: Boolean,
    val totalStorageMb: Long,
    val freeStorageMb: Long,
    val batteryPercent: Int,
    val batteryTempCelsius: Float,
    val thermalStatusLabel: String,
    val isThermalThrottling: Boolean
) {
    val environmentTypeLabel: String
        get() = if (isEmulator) "Máy ảo Android ($socModel)" else "Thiết bị vật lý ($socModel)"

    val verifiedExecutableBackend: ComputeBackend
        get() = when {
            hasNativeCoreExecutable && isQualcommSnapdragon && hasAppBundledQnnJni -> ComputeBackend.QNN_HTP_NPU
            hasNativeCoreExecutable && hasAppBundledMnnJni && hasSystemOpenClSo -> ComputeBackend.MNN_OPENCL_GPU
            hasNativeCoreExecutable && hasAppBundledMnnJni -> ComputeBackend.MNN_ARM_CPU
            isLocalDreamHttpServerReachable -> ComputeBackend.LOCAL_DREAM_HTTP
            else -> ComputeBackend.NONE
        }
}

data class ModelEvaluationResult(
    val spec: AiModelSpec,
    val compatibilityStatus: ModelCompatibilityStatus,
    val activeOrRecommendedBackend: ComputeBackend,
    val compatibilityReason: String,
    val runtimeFailureReason: RuntimeFailureReason = RuntimeFailureReason.NONE,
    val readinessMatrix: ModelReadinessMatrix = ModelReadinessMatrix(
        canDownload = true,
        canInstall = true,
        canLoadModel = false,
        canRunOnCpuGpu = false,
        canRunOnNpu = false
    ),
    val verifiedFilesOnDisk: List<String> = emptyList(),
    val missingOrInvalidFilesOnDisk: List<String> = emptyList(),
    val recommendedAlternativeModelId: String? = null,
    val recommendedAlternativeReason: String? = null,
    val installState: ModelInstallState = ModelInstallState.NOT_INSTALLED,
    val downloadProgressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val downloadSpeedBytesPerSec: Long = 0L,
    val localPath: String? = null,
    val verifiedSha256: String? = null,
    val checksumVerificationStatus: ChecksumVerificationStatus = ChecksumVerificationStatus.UNVERIFIED_REMOTE_CHECKSUM,
    val experimentalWarningVi: String? = null,
    val errorMessage: String? = null
)
