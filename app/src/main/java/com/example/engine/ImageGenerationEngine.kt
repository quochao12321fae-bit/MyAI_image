package com.example.engine

import android.graphics.RectF
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.ComputeBackend
import com.example.modelcatalog.HardwareProfile
import com.example.modelcatalog.ModelCompatibilityStatus
import com.example.modelcatalog.ModelTaskCapability
import java.io.File

data class EngineSupportReport(
    val isSupported: Boolean,
    val compatibilityStatus: ModelCompatibilityStatus,
    val selectedBackend: ComputeBackend,
    val diagnosticMessage: String
)

data class ResourceCheckResult(
    val hasEnoughRam: Boolean,
    val hasEnoughStorage: Boolean,
    val isThermalSafe: Boolean,
    val availableRamMb: Long,
    val requiredRamMb: Int,
    val warningMessage: String? = null,
    val blockingErrorMessage: String? = null
)

data class LoadedModelSession(
    val modelId: String,
    val modelName: String,
    val engineId: String,
    val activeBackend: ComputeBackend,
    val estimatedRamMb: Int, // Catalog estimate; native process RSS is not measured here.
    val loadedAtTimestamp: Long = System.currentTimeMillis()
)

data class GenerationProgress(
    val stageName: String,
    val currentStep: Int,
    val totalSteps: Int,
    val progressFraction: Float,
    val activeBackend: ComputeBackend,
    val elapsedMs: Long
)

data class GenerationRequest(
    val model: AiModelSpec,
    val prompt: String,
    val negativePrompt: String = "",
    val width: Int = model.parameterSpec.defaultWidth,
    val height: Int = model.parameterSpec.defaultHeight,
    val steps: Int = model.parameterSpec.defaultSteps,
    val guidanceScale: Float = model.parameterSpec.defaultGuidanceScale,
    val seed: Long = System.currentTimeMillis() and 0x7FFFFFFFL,
    val sampler: String = model.parameterSpec.defaultSampler,
    val qualityMode: String = "Cân bằng (Balanced)",
    val styleContextRules: List<String> = emptyList()
)

data class ImageEditRequest(
    val baseRequest: GenerationRequest,
    val editMode: ModelTaskCapability,
    val referenceImagePaths: List<String>,
    val editStrength: Float = 0.65f,
    val inpaintMaskNormalizedRect: RectF? = null, // Legacy rectangular mask region
    val inpaintMaskStrokes: List<InpaintMaskStroke> = emptyList(),
    val preserveLayout: Boolean = false,
    val editLoraScale: Float = 1f
)

data class GenerationOutput(
    val imageFile: File,
    val thumbnailFile: File,
    val width: Int,
    val height: Int,
    val seed: Long,
    val stepsExecuted: Int,
    val guidanceScale: Float,
    val sampler: String,
    val backendUsed: ComputeBackend,
    val durationMs: Long,
    val estimatedMemoryMb: Int, // Catalog estimate, not a measured peak.
    val engineDiagnosticLog: String
)

interface ImageGenerationEngine {
    val engineId: String
    val engineName: String
    val engineVersion: String

    fun checkSupport(hardware: HardwareProfile, model: AiModelSpec, hasVerifiedQnnBinary: Boolean): EngineSupportReport

    fun checkDeviceResources(hardware: HardwareProfile, model: AiModelSpec): ResourceCheckResult

    suspend fun loadModel(
        model: AiModelSpec,
        localModelDir: File,
        hardware: HardwareProfile,
        preferredBackend: ComputeBackend? = null
    ): Result<LoadedModelSession>

    suspend fun unloadModel(): Result<Unit>

    suspend fun generateImage(
        request: GenerationRequest,
        onProgress: (GenerationProgress) -> Unit
    ): Result<GenerationOutput>

    suspend fun editImage(
        request: ImageEditRequest,
        onProgress: (GenerationProgress) -> Unit
    ): Result<GenerationOutput>

    fun cancelCurrentTask()

    fun getActiveBackend(): ComputeBackend

    fun getLoadedSession(): LoadedModelSession?
}
