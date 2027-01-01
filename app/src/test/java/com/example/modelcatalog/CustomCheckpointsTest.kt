package com.example.modelcatalog

import com.example.datalocal.CheckpointReuse
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CustomCheckpointsTest {
    @Test fun htpBudgetRecoveryNeedsPositiveEvidence() {
        val model = requireNotNull(ModelCatalogRegistry.findById("cp_pm_klein_base"))
        val error = IllegalStateException("model manager cannot make enough memory available on HTP0")
        assertEquals(512 to 384, GenerationResolutionPolicy.htpRetrySize(model, 1024, 768, error))
        assertNull(GenerationResolutionPolicy.htpRetrySize(model, 512, 512, error))
        assertNull(GenerationResolutionPolicy.htpRetrySize(model, 1024, 1024, Exception("weight preparation")))
        val fixed = requireNotNull(ModelCatalogRegistry.findById("illustrious_v17"))
        assertNull(GenerationResolutionPolicy.htpRetrySize(fixed, 1024, 1024, error))
    }

    @Test fun adapterIndexBelongsToOneBackendSession() {
        val session = com.example.engine.ActiveLocalDreamBackendSession(
            "z_image_turbo", File("models/z_image_turbo"), "zimage",
            com.example.engine.LocalDreamConnectionMode.EMBEDDED_NATIVE_PROCESS,
            8081, ComputeBackend.QNN_HTP_NPU
        )
        assertSame(session.adapterRepository, session.adapterRepository)
        assertNotSame(session.adapterRepository, session.copy().adapterRepository)
    }

    @Test fun illustrious17HasIndependentPinnedQnnPackage() {
        val model = requireNotNull(ModelCatalogRegistry.findById("illustrious_v17"))
        assertEquals("sdxl", model.localDreamBackendType)
        assertEquals(listOf(ComputeBackend.QNN_HTP_NPU), model.supportedBackends)
        assertTrue(model.downloadPackageUrl.endsWith("/resolve/${model.revision}/illustrious_v17_qnn2.28_8gen3.zip"))
        assertTrue(model.requiredWeightFiles.any { it.fileName == "clip_2.mnn.weight" })
        assertNotNull(ModelCatalogRegistry.findById("illustrious_v16"))
        assertEquals(1, model.parameterSpec.maxReferenceImages)
        assertTrue(model.capabilities.containsAll(listOf(ModelTaskCapability.TEXT_TO_IMAGE,
            ModelTaskCapability.IMAGE_TO_IMAGE, ModelTaskCapability.INPAINT_MASK)))
        for ((w, h) in model.parameterSpec.supportedResolutions) {
            assertNull(GenerationResolutionPolicy.validate(model, w, h, true))
        }
    }

    @Test fun waiQnnUsesSeparateFixedContextAndKeepsOriginalCheckpoint() {
        val model = requireNotNull(ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_WAI15_QNN))
        assertEquals("sdxl", model.localDreamBackendType)
        assertEquals(listOf(ComputeBackend.QNN_HTP_NPU), model.supportedBackends)
        assertTrue(model.downloadPackageUrl.isEmpty())
        assertEquals("231_masked_v1", model.requiredWeightFiles.single { it.fileName == "qnn_context.txt" }.expectedMagicHeader)
        assertTrue(model.requiredWeightFiles.any { it.fileName == "clip_2.mnn.weight" })
        assertEquals("customhtp", ModelCatalogRegistry.findById("cp_wai15")!!.localDreamBackendType)
    }

    @Test fun threeLoraCheckpointsRequireHexagon() {
        val ids = setOf("cp_wai15", ModelCatalogRegistry.ID_CYBER_XL_LORA, ModelCatalogRegistry.ID_ABSOLUTE_LORA)
        for (model in ModelCatalogRegistry.allModels) {
            assertEquals(model.id in ids, CustomCheckpoints.requiresHtp(model.id))
            assertEquals(model.id in ids, model.localDreamBackendType == CustomCheckpoints.HTP_CHECKPOINT)
        }
        ids.forEach {
            val model = requireNotNull(ModelCatalogRegistry.findById(it))
            assertEquals(listOf(ComputeBackend.QNN_HTP_NPU), model.supportedBackends)
            assertEquals("checkpoint.safetensors", model.requiredWeightFiles.single().fileName)
        }
        assertEquals(listOf(ComputeBackend.GGML_CPU), ModelCatalogRegistry.findById("cp_wai14")!!.supportedBackends)
    }

    @Test fun animeCheckpointsKeepTheirOwnRuntimeAndOnlyAnimeXlNeedsLogin() {
        val ids = listOf("cp_wai15", "cp_wai14", "cp_hassaku31", "cp_mala7", "cp_anime_xl")
        for (id in ids) {
            val model = requireNotNull(ModelCatalogRegistry.findById(id))
            assertEquals(ModelCatalogRegistry.ID_CYBER_XL_LORA, CustomCheckpoints.family(id))
            assertEquals(if (id == "cp_wai15") "customhtp" else "customcpu", model.localDreamBackendType)
            assertEquals("checkpoint.safetensors", model.requiredWeightFiles.single().fileName)
            assertEquals(id == "cp_anime_xl", model.requiresAuthToken)
        }
        assertNull(CustomCheckpoints.civitaiUrl("custom_import"))
    }

    @Test fun cachedCatalogKeepsRuntimeImportsLive() {
        val catalog = ModelCatalogRegistry
        val original = requireNotNull(catalog.findById("cp_pm_z"))
        val imported = original.copy(id = "custom_cache_test")
        try {
            catalog.registerDynamicModel(imported).getOrThrow()
            assertEquals(imported, catalog.findById(imported.id))
            val updated = imported.copy(displayName = "Updated")
            catalog.registerDynamicModel(updated).getOrThrow()
            assertEquals(updated, catalog.allModels.single { it.id == imported.id })
            assertEquals(updated, catalog.findById(imported.id))
            assertSame(original, catalog.findById(original.id))
        } finally {
            catalog.unregisterDynamicModel(imported.id)
        }
        assertNull(catalog.findById(imported.id))
    }

    @Test fun pinnedCatalogPreservesAdapterArchitectureAndPerVariantBackends() {
        val models = ModelCatalogRegistry.allModels
        val variants = models.filter { CustomCheckpoints.contains(it.id) }
        assertEquals(22, variants.map { it.id }.distinct().size)
        for (spec in variants) {
            val base = models.single { it.id == CustomCheckpoints.family(spec.id) }
            // Sharing adapters with an HTP-only parent does not port a checkpoint to HTP.
            val cpuVariant = base.id in setOf(ModelCatalogRegistry.ID_ABSOLUTE_LORA,
                ModelCatalogRegistry.ID_CYBER_XL_LORA) && spec.id != "cp_wai15"
            val expectedType = if (cpuVariant) "customcpu" else base.localDreamBackendType
            val expectedRoutes = if (cpuVariant) listOf(ComputeBackend.GGML_CPU) else base.supportedBackends
            assertEquals(spec.id, expectedType, spec.localDreamBackendType)
            assertEquals(spec.id, expectedRoutes, spec.supportedBackends)
            assertEquals(base.ditMarkerFileName, spec.ditMarkerFileName)
            val expected = if (base.id == "flux2_klein_9b") {
                base.parameterSpec.copy(defaultWidth = 512, defaultHeight = 512,
                    supportedResolutions = listOf(512 to 512, 768 to 768) + base.parameterSpec.supportedResolutions,
                    defaultSteps = if (spec.id == "cp_pm_klein_base") 20 else 4,
                    defaultGuidanceScale = if (spec.id == "cp_pm_klein_base") 3.5f else 1f)
            } else base.parameterSpec
            assertEquals(expected, spec.parameterSpec)
            assertEquals(spec.downloadSizeBytes, spec.requiredWeightFiles.sumOf { it.minValidSizeBytes })
            assertEquals(spec.requiredWeightFiles.map { it.fileName }, spec.multiFilePackageEntries.map { it.substringAfter('|') })
            assertEquals(base.multiFilePackageEntries.drop(1).map { it.substringAfter('|') },
                spec.requiredWeightFiles.drop(1).map { it.fileName })
            for (file in spec.requiredWeightFiles) {
                assertTrue(requireNotNull(file.expectedSha256).matches(Regex("[0-9a-f]{64}")))
                val url = requireNotNull(file.remoteDownloadUrl)
                if (CustomCheckpoints.civitaiUrl(spec.id) != null) {
                    assertEquals(spec.downloadPackageUrl, url)
                    assertTrue(url.matches(Regex("https://civitai[.]com/api/download/models/[0-9]+[?]fileId=[0-9]+")))
                    assertEquals("$url|checkpoint.safetensors", spec.multiFilePackageEntries.single())
                } else assertTrue(url.contains(Regex("/resolve/[0-9a-f]{40}/")))
            }
        }
    }

    @Test fun qwenCheckpointsUseDistinctConvrotWeightsAndSharedBaseOrTurboFiles() {
        val models = ModelCatalogRegistry.allModels.filter {
            CustomCheckpoints.contains(it.id) && it.localDreamBackendType == "qwen21"
        }
        assertEquals(6, models.size)
        assertEquals(6, models.map { it.requiredWeightFiles.first().expectedSha256 }.distinct().size)
        assertEquals(1, models.map { it.requiredWeightFiles.drop(1) }.distinct().size)
        models.forEach {
            assertEquals("dit-convrot.safetensors", it.requiredWeightFiles.first().fileName)
            assertEquals(if (it.id in setOf("cp_aisha_turbo", "cp_aisha_turbo_int4")) "qwen_image_2_1_turbo" else "qwen_image_2_1",
                CustomCheckpoints.family(it.id))
        }
    }

    @Test fun qwenTurboCanReuseVerifiedBaseSidecars() {
        val root = Files.createTempDirectory("qwen-reuse").toFile()
        try {
            val original = requireNotNull(ModelCatalogRegistry.findById("cp_aisha_turbo"))
            val spec = original.copy(downloadSizeBytes = 20L, requiredWeightFiles =
                original.requiredWeightFiles.map { it.copy(minValidSizeBytes = 4L, expectedSha256 = "good") })
            val base = File(root, "qwen_image_2_1").apply { mkdirs() }
            spec.requiredWeightFiles.forEach { File(base, it.fileName).writeText("good") }
            assertEquals(4L, CheckpointReuse.prepare(root, spec) { it.readText() })
            assertFalse(File(root, "${spec.id}/dit-convrot.safetensors").exists())
            assertEquals(4, File(root, spec.id).listFiles()!!.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun reusesOnlyMatchingSidecarsAndSurvivesRemovalOfBase() {
        val root = Files.createTempDirectory("checkpoint-test").toFile()
        try {
            val spec = requireNotNull(ModelCatalogRegistry.findById("cp_pm_z")).copy(
                downloadSizeBytes = 12L,
                requiredWeightFiles = listOf("dit.safetensors", "llm.gguf", "vae.safetensors").map {
                    RequiredWeightFileSpec(it, it, 4L, expectedSha256 = "good")
                }
            )
            val base = File(root, "z_image_turbo").apply { mkdirs() }
            val target = File(root, spec.id)
            File(base, "dit.safetensors").writeText("good")
            File(base, "llm.gguf").writeText("good")
            File(base, "vae.safetensors").writeText("oops")
            assertEquals(8L, CheckpointReuse.prepare(root, spec) { it.readText() })
            assertFalse(File(target, "dit.safetensors").exists())
            assertFalse(File(target, "vae.safetensors").exists())
            assertTrue(base.deleteRecursively())
            assertEquals("good", File(target, "llm.gguf").readText())
        } finally {
            root.deleteRecursively()
        }
    }
}
