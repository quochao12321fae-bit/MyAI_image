package com.example.modelcatalog

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomDitModelImporterTest {
    private val template = requireNotNull(
        ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_QWEN_IMAGE_2_1)
    )

    private fun manifest(
        files: List<JSONObject> = template.requiredWeightFiles.mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "custom_component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", required.minValidSizeBytes)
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
    fun manifestRejectsTooSmallDeclaredWeightAndInvalidSha256() {
        val tooSmall = template.requiredWeightFiles.mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", (required.minValidSizeBytes - 1L).coerceAtLeast(0L))
        }
        assertTrue(CustomDitModelImporter.analyze(manifest(tooSmall)).isFailure)

        val badHash = template.requiredWeightFiles.mapIndexed { index, required ->
            JSONObject()
                .put("sourceName", "component_$index.bin")
                .put("destination", required.fileName)
                .put("minSizeBytes", required.minValidSizeBytes)
                .put("sha256", "not-a-sha")
        }
        assertTrue(CustomDitModelImporter.analyze(manifest(badHash)).isFailure)
    }
}
