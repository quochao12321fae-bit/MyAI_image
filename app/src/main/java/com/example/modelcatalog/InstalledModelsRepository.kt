package com.example.modelcatalog

import com.example.datalocal.ModelDownloadManager
import java.io.File

/**
 * Single-direction source of truth separating the full 19-model catalog from
 * disk-verified installed models that can be selected and loaded in Chat/Settings.
 *
 * Rules enforced (Checkpoint P1 / M01-M12):
 * 1. Never hard-code or truncate the installed model list to 6 models; supports 0..N models dynamically.
 * 2. A model is considered selectable/installed ONLY when its installState is INSTALLED, READY, or GENERATING
 *    AND its required files are verified on disk without leftover .part files.
 * 3. Never pretend DEFAULT_MODEL_ID ("absoluterealitycpu") is installed or active when 0 models are installed.
 * 4. Restore lastSelectedModelId (or defaultModelId) ONLY if that model is verified as installed on disk.
 */
object InstalledModelsRepository {

    @Volatile
    private var downloadManagerRef: ModelDownloadManager? = null

    operator fun invoke(downloadManager: ModelDownloadManager? = null): InstalledModelsRepository {
        if (downloadManager != null) {
            downloadManagerRef = downloadManager
        }
        return this
    }

    private val INSTALLED_STATES = setOf(
        ModelInstallState.INSTALLED,
        ModelInstallState.READY,
        ModelInstallState.GENERATING
    )

    /**
     * Returns all catalog models without any artificial cap.
     */
    fun getAllCatalogModels(
        specs: List<AiModelSpec> = ModelCatalogRegistry.allModels
    ): List<AiModelSpec> = specs

    /**
     * Filters evaluated models to strictly those whose files are verified on disk
     * and in an installed/ready/generating state. No artificial .take(6) limit.
     */
    fun filterInstalledReadyModels(
        evaluations: List<ModelEvaluationResult>
    ): List<ModelEvaluationResult> {
        return evaluations.filter { eval ->
            eval.installState in INSTALLED_STATES &&
                eval.verifiedFilesOnDisk.isNotEmpty() &&
                eval.missingOrInvalidFilesOnDisk.isEmpty()
        }
    }

    fun filterSelectableInstalledModels(
        evaluations: List<ModelEvaluationResult>
    ): List<ModelEvaluationResult> = filterInstalledReadyModels(evaluations)

    /**
     * Fast startup inventory. It checks only filesystem metadata and never hashes
     * multi-GB weights. Callers must still run full verification before inference.
     */
    fun scanPotentialInstalledSpecsFast(
        specs: List<AiModelSpec> = ModelCatalogRegistry.allModels
    ): List<AiModelSpec> {
        val dm = downloadManagerRef ?: return emptyList()
        return specs.filter { spec -> dm.inspectModelInstallationFast(spec).isValid }
    }

    fun scanVerifiedInstalledSpecs(
        specs: List<AiModelSpec> = ModelCatalogRegistry.allModels
    ): List<AiModelSpec> {
        val dm = downloadManagerRef ?: return emptyList()
        return specs.filter { spec ->
            dm.verifyModelInstallationOnDisk(spec).isValid
        }
    }

    /**
     * Verifies a model directory directly on disk:
     * - No .part temporary download files remain.
     * - All requiredWeightFiles exist and have length >= minValidSizeBytes (> 0).
     */
    fun hasNoIncompletePartFiles(modelDir: File): Boolean {
        if (!modelDir.exists() || !modelDir.isDirectory) return false
        val partFiles = modelDir.listFiles()?.filter { it.name.endsWith(".part", ignoreCase = true) }.orEmpty()
        return partFiles.isEmpty()
    }

    fun verifyModelDirectoryOnDisk(spec: AiModelSpec, modelDir: File): Boolean {
        if (!hasNoIncompletePartFiles(modelDir)) return false
        if (spec.requiredWeightFiles.isEmpty()) return false
        return spec.requiredWeightFiles.all { req ->
            val f = File(modelDir, req.fileName)
            f.exists() && f.isFile && f.length() >= req.minValidSizeBytes.coerceAtLeast(1L)
        }
    }

    /**
     * Resolves which model ID should be selected when evaluations are refreshed.
     * - If currentActiveModelId is still installed & verified, keep it.
     * - Else if savedLastSelectedModelId is installed & verified, restore it.
     * - Else if savedDefaultModelId is installed & verified, use it.
     * - Else return "" (no model selected) — NEVER auto-select an uninstalled model
     *   and NEVER silently switch to another model when the user has not chosen one.
     */
    fun resolveActiveInstalledModelId(
        currentActiveModelId: String?,
        savedLastSelectedModelId: String?,
        savedDefaultModelId: String?,
        installedEvaluations: List<ModelEvaluationResult>
    ): String {
        val installedIds = installedEvaluations.map { it.spec.id }.toSet()
        if (installedIds.isEmpty()) return ""

        val current = currentActiveModelId?.trim().orEmpty()
        if (current.isNotEmpty() && current in installedIds) {
            return current
        }

        val lastSelected = savedLastSelectedModelId?.trim().orEmpty()
        if (lastSelected.isNotEmpty() && lastSelected in installedIds) {
            return lastSelected
        }

        val defaultId = savedDefaultModelId?.trim().orEmpty()
        if (defaultId.isNotEmpty() && defaultId in installedIds) {
            return defaultId
        }

        return ""
    }
}
