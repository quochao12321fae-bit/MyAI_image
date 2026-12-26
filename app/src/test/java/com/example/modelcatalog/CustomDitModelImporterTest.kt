package com.example.modelcatalog

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CustomDitModelImporterTest {
    private val template = requireNotNull(
        ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_QWEN_IMAGE_2_1)
    )

    private fun manifest(
        files: List<JSONObject> = template.requiredWeightFiles.mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "custom_component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", 1L)
        }
    ): String {
        val array = JSONArray()
        files.forEach(array::put)
        return JSONObject()
            .put("format", "myai-custom-dit-v1")
            .put("displayName", "Qwen Fine Tune Test")
            .put("templateModelId", template.id)
            .put("files", array)
            .toString()
    }

    @Test
    fun validManifestCreatesCustomProfileAndExactSourceMapping() {
        val plan = CustomDitModelImporter.analyze(manifest()).getOrThrow()

        assertTrue(plan.spec.id.startsWith("custom_"))
        assertEquals("Qwen Fine Tune Test", plan.spec.displayName)
        assertEquals(template.localDreamBackendType, plan.spec.localDreamBackendType)
        assertEquals(template.requiredWeightFiles.map { it.fileName }.toSet(),
            plan.sourceNameToRuntimeName.values.toSet())
        assertEquals(template.requiredWeightFiles.size, plan.sourceNameToRuntimeName.size)
        assertFalse(plan.spec.multiFilePackageEntries.isEmpty())
    }

    @Test
    fun manifestRejectsMissingRequiredRuntimeComponent() {
        val incomplete = template.requiredWeightFiles.dropLast(1).mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", required.minValidSizeBytes)
        }
        assertTrue(CustomDitModelImporter.analyze(manifest(incomplete)).isFailure)
    }

    @Test
    fun manifestRejectsDuplicateDestinationAndUnsafeSourcePath() {
        val valid = template.requiredWeightFiles.mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", required.minValidSizeBytes)
        }
        val duplicate = valid.toMutableList().apply {
            this[1] = JSONObject(valid[1].toString()).put("destination", template.requiredWeightFiles.first().fileName)
        }
        assertTrue(CustomDitModelImporter.analyze(manifest(duplicate)).isFailure)

        val unsafe = valid.toMutableList().apply {
            this[0] = JSONObject(valid[0].toString()).put("sourceName", "../dit.safetensors")
        }
        assertTrue(CustomDitModelImporter.analyze(manifest(unsafe)).isFailure)
    }

    @Test
    fun manifestAllowsSmallerCustomVariantAndStillRejectsInvalidThresholdOrSha256() {
        val smallerVariant = template.requiredWeightFiles.mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "quantized_component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", 1L)
        }
        val plan = CustomDitModelImporter.analyze(manifest(smallerVariant)).getOrThrow()
        assertTrue(plan.spec.requiredWeightFiles.all { it.minValidSizeBytes == 1L })

        val invalidThreshold = smallerVariant.mapIndexed { index, file ->
            if (index == 0) JSONObject(file.toString()).put("minSizeBytes", 0L) else file
        }
        assertTrue(CustomDitModelImporter.analyze(manifest(invalidThreshold)).isFailure)

        val badHash = template.requiredWeightFiles.mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", 1L)
                .put("sha256", "not-a-sha")
        }
        assertTrue(CustomDitModelImporter.analyze(manifest(badHash)).isFailure)
    }
}
