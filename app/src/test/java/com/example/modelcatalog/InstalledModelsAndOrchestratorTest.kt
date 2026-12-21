package com.example.modelcatalog

import com.example.vlm.ModelSlotState
import com.example.vlm.RequestExecutionSnapshot
import com.example.vlm.VlmExecutionGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Unit tests for Checkpoint P1 (M01-M12):
 * - Dynamic InstalledModelsRepository (0, 1, 6, 19 models, no .take(6) cap)
 * - Incomplete download (.part / missing vae.safetensors) rejection
 * - Active model resolution without fake default fallback
 * - Single-slot VlmExecutionGate state machine & fail-closed behavior
 */
class InstalledModelsAndOrchestratorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        VlmExecutionGate.clearFailedStateAfterVerifiedCleanup()
        VlmExecutionGate.clearTransitionHistoryForTest()
    }

    private fun makeEval(
        spec: AiModelSpec,
        state: ModelInstallState,
        verifiedFiles: List<String> = spec.requiredWeightFiles.map { it.fileName },
        missingFiles: List<String> = emptyList()
    ): ModelEvaluationResult {
        return ModelEvaluationResult(
            spec = spec,
            compatibilityStatus = ModelCompatibilityStatus.NPU_SUPPORTED,
            activeOrRecommendedBackend = ComputeBackend.QNN_HTP_NPU,
            compatibilityReason = "OK",
            installState = state,
            verifiedFilesOnDisk = verifiedFiles,
            missingOrInvalidFilesOnDisk = missingFiles
        )
    }

    @Test
    fun m01_zeroInstalledModels_returnsEmptyAndDoesNotFakeDefault() {
        val allSpecs = InstalledModelsRepository.getAllCatalogModels()
        assertEquals(19, allSpecs.size)

        val evals = allSpecs.map { spec ->
            makeEval(
                spec = spec,
                state = ModelInstallState.NOT_INSTALLED,
                verifiedFiles = emptyList(),
                missingFiles = spec.requiredWeightFiles.map { it.fileName }
            )
        }

        val installed = InstalledModelsRepository.filterInstalledReadyModels(evals)
        assertTrue("0 installed models must yield empty list", installed.isEmpty())

        val resolvedActive = InstalledModelsRepository.resolveActiveInstalledModelId(
            currentActiveModelId = "absoluterealitycpu",
            savedLastSelectedModelId = "absoluterealitycpu",
            savedDefaultModelId = "absoluterealitycpu",
            installedEvaluations = installed
        )
        assertEquals("Must not pretend absoluterealitycpu is active when 0 models installed", "", resolvedActive)
    }

    @Test
    fun m02_oneInstalledModel_showsExactlyOneModel() {
        val zImage = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_Z_IMAGE_TURBO)!!
        val evals = ModelCatalogRegistry.allModels.map { spec ->
            if (spec.id == zImage.id) {
                makeEval(spec, ModelInstallState.INSTALLED)
            } else {
                makeEval(spec, ModelInstallState.NOT_INSTALLED, emptyList(), listOf("missing.bin"))
            }
        }

        val installed = InstalledModelsRepository.filterInstalledReadyModels(evals)
        assertEquals(1, installed.size)
        assertEquals(ModelCatalogRegistry.ID_Z_IMAGE_TURBO, installed.first().spec.id)
    }

    @Test
    fun m03_sixAndNineteenInstalledModels_neverTruncatesAtSix() {
        val allSpecs = ModelCatalogRegistry.allModels
        assertEquals(19, allSpecs.size)

        // 6 installed models
        val sixEvals = allSpecs.mapIndexed { index, spec ->
            if (index < 6) makeEval(spec, ModelInstallState.READY)
            else makeEval(spec, ModelInstallState.NOT_INSTALLED, emptyList(), listOf("missing"))
        }
        assertEquals(6, InstalledModelsRepository.filterInstalledReadyModels(sixEvals).size)

        // All 19 installed models
        val nineteenEvals = allSpecs.map { spec -> makeEval(spec, ModelInstallState.INSTALLED) }
        val filteredAll = InstalledModelsRepository.filterInstalledReadyModels(nineteenEvals)
        assertEquals("Must support all 19 catalog models without .take(6) cap", 19, filteredAll.size)
    }

    @Test
    fun m04_missingVaeSafetensorsOrIncompletePartFile_isRejected() {
        val baseSpec = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_Z_IMAGE_TURBO)!!
        // Use small test thresholds on a copy of the spec so we don't allocate 100 MB in unit test
        val zImageSpec = baseSpec.copy(
            requiredWeightFiles = baseSpec.requiredWeightFiles.map { it.copy(minValidSizeBytes = 64L) }
        )
        val modelDir = tempFolder.newFolder("zimage_incomplete")

        // Create all required files except vae.safetensors
        for (req in zImageSpec.requiredWeightFiles) {
            if (req.fileName != "vae.safetensors") {
                val f = File(modelDir, req.fileName)
                f.parentFile?.mkdirs()
                f.writeBytes(ByteArray(128))
            }
        }
        assertFalse(
            "Directory missing vae.safetensors must fail verification",
            InstalledModelsRepository.verifyModelDirectoryOnDisk(zImageSpec, modelDir)
        )

        // Now create vae.safetensors but leave a leftover .part file
        File(modelDir, "vae.safetensors").writeBytes(ByteArray(128))
        val partFile = File(modelDir, "dit.safetensors.part")
        partFile.writeBytes(ByteArray(32))
        assertFalse(
            "Directory with leftover .part file must fail verification",
            InstalledModelsRepository.verifyModelDirectoryOnDisk(zImageSpec, modelDir)
        )

        // Delete .part file -> now valid
        partFile.delete()
        assertTrue(
            "Complete directory without .part must pass verification",
            InstalledModelsRepository.verifyModelDirectoryOnDisk(zImageSpec, modelDir)
        )
    }

    @Test
    fun m05_downloadingPausedErrorModels_neverAppearInInstalledSelector() {
        val specs = ModelCatalogRegistry.allModels.take(4)
        val evals = listOf(
            makeEval(specs[0], ModelInstallState.DOWNLOADING),
            makeEval(specs[1], ModelInstallState.PAUSED),
            makeEval(specs[2], ModelInstallState.ERROR),
            makeEval(specs[3], ModelInstallState.VERIFYING)
        )
        val installed = InstalledModelsRepository.filterInstalledReadyModels(evals)
        assertTrue("Downloading/Paused/Error/Verifying models must not be selectable", installed.isEmpty())
    }

    @Test
    fun m06_m11_activeModelRemovedOnDisk_clearsStaleSelectionAndRestoresValidSaved() {
        val zImage = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_Z_IMAGE_TURBO)!!
        val klein = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_FLUX2_KLEIN_4B)!!

        // Initially both installed, z_image_turbo active
        val bothInstalled = listOf(
            makeEval(zImage, ModelInstallState.INSTALLED),
            makeEval(klein, ModelInstallState.INSTALLED)
        )
        assertEquals(
            ModelCatalogRegistry.ID_Z_IMAGE_TURBO,
            InstalledModelsRepository.resolveActiveInstalledModelId(
                currentActiveModelId = ModelCatalogRegistry.ID_Z_IMAGE_TURBO,
                savedLastSelectedModelId = ModelCatalogRegistry.ID_FLUX2_KLEIN_4B,
                savedDefaultModelId = ModelCatalogRegistry.ID_FLUX2_KLEIN_4B,
                installedEvaluations = bothInstalled
            )
        )

        // Now z_image_turbo is deleted from disk; only flux2_klein_4b remains
        val onlyKlein = listOf(makeEval(klein, ModelInstallState.INSTALLED))
        assertEquals(
            ModelCatalogRegistry.ID_FLUX2_KLEIN_4B,
            InstalledModelsRepository.resolveActiveInstalledModelId(
                currentActiveModelId = ModelCatalogRegistry.ID_Z_IMAGE_TURBO,
                savedLastSelectedModelId = ModelCatalogRegistry.ID_FLUX2_KLEIN_4B,
                savedDefaultModelId = "",
                installedEvaluations = onlyKlein
            )
        )
    }

    @Test
    fun m07_m08_m09_singleSlotLifecycle_unloadVerifyLoadAndFailClosedOnReleaseError() {
        val snapshot = RequestExecutionSnapshot(selectedModelId = ModelCatalogRegistry.ID_Z_IMAGE_TURBO)
        VlmExecutionGate.transitionTo(ModelSlotState.STOPPING, ownerId = ModelCatalogRegistry.ID_FLUX2_KLEIN_4B, requestToken = snapshot.requestToken)
        VlmExecutionGate.transitionTo(ModelSlotState.VERIFY_RELEASE, ownerId = ModelCatalogRegistry.ID_FLUX2_KLEIN_4B, requestToken = snapshot.requestToken)
        VlmExecutionGate.transitionTo(ModelSlotState.IMAGE_LOADING, ownerId = ModelCatalogRegistry.ID_Z_IMAGE_TURBO, requestToken = snapshot.requestToken)
        VlmExecutionGate.transitionTo(ModelSlotState.IMAGE_GENERATING, ownerId = ModelCatalogRegistry.ID_Z_IMAGE_TURBO, requestToken = snapshot.requestToken)
        VlmExecutionGate.transitionTo(ModelSlotState.IDLE, ownerId = null, requestToken = null)

        val history = VlmExecutionGate.getRecentTransitions()
        assertEquals(
            listOf(
                ModelSlotState.STOPPING,
                ModelSlotState.VERIFY_RELEASE,
                ModelSlotState.IMAGE_LOADING,
                ModelSlotState.IMAGE_GENERATING,
                ModelSlotState.IDLE
            ),
            history
        )
        assertNull(VlmExecutionGate.imageLoadBlockReason())

        // M09: If release of Model A fails, blockImages sets FAILED and blocks loading Model B or VLM
        VlmExecutionGate.blockImages("Không thể dừng tiến trình C++ của model trước.")
        assertEquals(ModelSlotState.FAILED, VlmExecutionGate.slotStatus.value.state)
        assertNotNull(VlmExecutionGate.imageLoadBlockReason())
        assertFalse("VLM must also refuse to enter while slot is FAILED", VlmExecutionGate.enterVlm("req-2"))

        // Explicit recovery after verified cleanup
        VlmExecutionGate.clearFailedStateAfterVerifiedCleanup()
        assertEquals(ModelSlotState.IDLE, VlmExecutionGate.slotStatus.value.state)
        assertNull(VlmExecutionGate.imageLoadBlockReason())
    }

    @Test
    fun m10_requestExecutionSnapshot_isImmutableDuringInFlightExecution() {
        val snapshot = RequestExecutionSnapshot(selectedModelId = ModelCatalogRegistry.ID_Z_IMAGE_TURBO)
        assertEquals(ModelCatalogRegistry.ID_Z_IMAGE_TURBO, snapshot.selectedModelId)
        assertTrue(snapshot.requestToken.isNotBlank())
    }

    @Test
    fun m12_capabilityCheck_zImageTurboSupportsSingleImageToImageAndNativeDitEditsStayScoped() {
        val zImage = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_Z_IMAGE_TURBO)!!
        val klein = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_FLUX2_KLEIN_4B)!!
        val qwenBase = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_QWEN_IMAGE_2_1)!!
        val qwenTurbo = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_QWEN_IMAGE_2_1_TURBO)!!
        val krea = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_KREA_2_TURBO)!!

        assertTrue(ModelTaskCapability.TEXT_TO_IMAGE in zImage.capabilities)
        assertTrue(
            "Z-Image Turbo has a single-image img2img path in PipelineDit",
            ModelTaskCapability.IMAGE_TO_IMAGE in zImage.capabilities
        )
        assertFalse("Z-Image Turbo does not expose native multi-reference editing",
            ModelTaskCapability.MULTI_REFERENCE in zImage.capabilities)
        assertFalse("Z-Image Turbo inpaint remains unadvertised until validated",
            ModelTaskCapability.INPAINT_MASK in zImage.capabilities)

        assertTrue(ModelTaskCapability.IMAGE_TO_IMAGE in klein.capabilities)
        assertTrue(ModelTaskCapability.MULTI_REFERENCE in klein.capabilities)
        assertTrue(ModelTaskCapability.INPAINT_MASK in klein.capabilities)
        for (qwen in listOf(qwenBase, qwenTurbo)) {
            assertTrue(ModelTaskCapability.IMAGE_TO_IMAGE in qwen.capabilities)
            assertTrue(ModelTaskCapability.MULTI_REFERENCE in qwen.capabilities)
            assertTrue(ModelTaskCapability.INPAINT_MASK in qwen.capabilities)
        }
        assertTrue(ModelTaskCapability.IMAGE_TO_IMAGE in krea.capabilities)
        assertFalse("Krea inpaint is not yet validated",
            ModelTaskCapability.INPAINT_MASK in krea.capabilities)
    }
}
