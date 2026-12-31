package com.example.datalocal

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DitLoraSafetensorsNormalizationTest {
    @Test fun aishaUsesPerLayerConvRotFormatWhenHeaderMetadataIsAbsent() {
        val root = Files.createTempDirectory("convrot").toFile()
        try {
            val dir = File(root, "cp_aisha_turbo_int4").apply { mkdirs() }
            val header = JSONObject()
            val payload = ByteArrayOutputStream()
            for ((layer, format) in mapOf("q" to "convrot_w4a4", "k" to "int8_tensorwise")) {
                header.put("$layer.weight", JSONObject("""{"dtype":"I8","shape":[4,2]}"""))
                val start = payload.size()
                payload.write(JSONObject().put("format", format).toString().toByteArray())
                header.put("$layer.comfy_quant", JSONObject().put("dtype", "U8")
                    .put("data_offsets", JSONArray().put(start).put(payload.size())))
            }
            val raw = header.toString().toByteArray()
            File(dir, "dit-convrot.safetensors").writeBytes(ByteBuffer.allocate(8)
                .order(ByteOrder.LITTLE_ENDIAN).putLong(raw.size.toLong()).array() + raw + payload.toByteArray())
            val matrices = DitCheckpoint(dir).matrices()
            assertEquals(4L to 4L, matrices["q"])
            assertEquals(4L to 2L, matrices["k"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun klein9CatalogIsScopedVerifiedAndDisabledByDefault() {
        val root = Files.createTempDirectory("klein9-catalog").toFile()
        try {
            val shared = File(root, "shared").apply { mkdirs() }
            val repo = DitLoraRepository(File(root, Klein9Adapters.MODEL), shared)
            val catalog = com.example.ui.screens.DIT_LORA_CATALOG.filter { it.fileName in Klein9Adapters.byFile }
            assertEquals(8, catalog.size)
            assertEquals(8, catalog.count { it.category == "NSFW · 18+" })
            assertEquals(8, catalog.map { it.sha256 }.distinct().size)
            for (entry in catalog) {
                assertEquals(setOf(Klein9Adapters.MODEL), entry.modelIds)
                assertTrue(entry.sha256!!.matches(Regex("[a-f0-9]{64}")))
                assertTrue(repo.isSupportedDownload(java.net.URL(entry.downloadUrl!!)))
                val adapter = Klein9Adapters.byFile.getValue(entry.fileName)
                assertEquals(adapter.hash, entry.sha256)
                assertEquals(entry.fileName, DitLoraIdentity.canonicalFileName(adapter.original))
                assertTrue(entry.downloadUrl!!.endsWith("/resolve/${adapter.revision}/${adapter.original}"))
                assertFalse(repo.shouldActivateAfterExplicitInstall(entry.fileName))
                val alias = entry.fileName.removeSuffix(".safetensors") + "_1.safetensors"
                assertEquals(entry.fileName, DitLoraIdentity.canonicalFileName(alias))
                assertEquals(entry.initialStrength, repo.suggestedStrengthForImport(alias), 0f)
                writeSafetensors(File(shared, alias), listOf(TensorSpec("dummy", intArrayOf(128))))
            }
            assertEquals(8, repo.list().size)
            assertTrue(repo.list().none { it.enabled })
            assertTrue(DitLoraRepository(File(root, Klein4Adapters.MODEL), shared).list().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun klein9PreinstallAllowsStorageButActivationRequiresMatchingGguf() {
        val root = Files.createTempDirectory("klein9-index").toFile()
        try {
            val dir = File(root, Klein9Adapters.MODEL).apply { mkdirs() }
            val file = File(root, Klein9Adapters.entries.first().file)
            val stem = "lora_unet_double_blocks_0_img_attn_proj"
            writeSafetensors(file, listOf(
                TensorSpec("$stem.lora_down.weight", intArrayOf(2, 4096)),
                TensorSpec("$stem.lora_up.weight", intArrayOf(4096, 2))
            ))
            val repo = DitLoraRepository(dir)
            repo.validateSafetensorsLoraHeader(file, writeNormalized = false)
            assertTrue(runCatching { repo.validateSafetensorsLoraHeader(file) }.isFailure)
            for (width in listOf(3072L, 4096L)) {
                val name = "double_blocks.0.img_attn.proj.weight".toByteArray()
                val data = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
                    .put("GGUF".toByteArray()).putInt(3).putLong(1).putLong(0)
                    .putLong(name.size.toLong()).put(name).putInt(2).putLong(width).putLong(4096)
                    .putInt(0).putLong(0)
                File(dir, "dit.gguf").writeBytes(data.array())
                val loader = DitLoraRepository(dir)
                val result = runCatching { loader.validateSafetensorsLoraHeader(file) }
                assertEquals(width == 4096L, result.isSuccess)
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun klein4CatalogIsScopedVerifiedAndDisabledByDefault() {
        val root = Files.createTempDirectory("klein4-catalog").toFile()
        try {
            val shared = File(root, "shared").apply { mkdirs() }
            val repo = DitLoraRepository(File(root, Klein4Adapters.MODEL), shared)
            val catalog = com.example.ui.screens.DIT_LORA_CATALOG.filter { Klein4Adapters.MODEL in it.modelIds }
            assertEquals(14, catalog.size)
            assertEquals(10, catalog.count { it.category == "NSFW · 18+" })
            assertEquals(14, catalog.map { it.sha256 }.distinct().size)
            for (entry in catalog) {
                assertEquals(setOf(Klein4Adapters.MODEL), entry.modelIds)
                assertTrue(entry.sha256!!.matches(Regex("[a-f0-9]{64}")))
                assertTrue(repo.isSupportedDownload(java.net.URL(entry.downloadUrl!!)))
                assertFalse(repo.shouldActivateAfterExplicitInstall(entry.fileName))
                val alias = entry.fileName.removeSuffix(".safetensors") + "_1.safetensors"
                assertEquals(entry.fileName, DitLoraIdentity.canonicalFileName(alias))
                assertEquals(entry.initialStrength, repo.suggestedStrengthForImport(alias), 0f)
                writeSafetensors(File(shared, alias), listOf(TensorSpec("dummy", intArrayOf(128))))
            }
            assertEquals(14, repo.list().size)
            assertTrue(repo.list().none { it.enabled })
            assertTrue(DitLoraRepository(File(root, "flux2_klein_9b"), shared).list().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun actualSamplerCanResumeAfterMissedFirstEventAndShorterSchedule() {
        val tracker = com.example.engine.SamplingProgress(8)
        assertFalse(tracker.accept(0, 8, true))
        assertFalse(tracker.accept(99, 100))
        assertTrue(tracker.accept(2, 5, true))
        assertEquals(5, tracker.total)
        assertEquals(0.4f, tracker.fraction, 0.001f)
        assertFalse(tracker.accept(3, 8, true))
        assertFalse(tracker.accept(2, 5, true))
        assertTrue(tracker.accept(5, 5, true))
        assertEquals(0.99f, tracker.fraction, 0.001f)
    }

    @Test
    fun nativeCrashKeepsFailureBeforeBacktrace() {
        val messages = listOf("loading 12/516 tensors", "GGML_ASSERT failed") +
            (0..28).map { "$it: 0x1234abcd" }
        assertEquals("loading 12/516 tensors || GGML_ASSERT failed",
            com.example.engine.nativeFailureContext(messages))
    }

    @Test
    fun zImageOrdersSplitProjectionsPreservesBytesAndRejectsIncompleteGroups() {
        val root = Files.createTempDirectory("zimage-split").toFile()
        try {
            val dir = File(root, "z_image_turbo").apply { mkdirs() }
            val repo = DitLoraRepository(dir)
            val block = "layers.0"
            val prefix = "lora.model.diffusion_model.$block"
            writeSafetensors(File(dir, "dit.safetensors"), listOf(
                TensorSpec("$block.attention.qkv.weight", intArrayOf(12, 4)),
                TensorSpec("$block.attention.out.weight", intArrayOf(4, 4)),
                TensorSpec("$block.adaLN_modulation.0.weight", intArrayOf(16, 2))
            ))
            val file = File(dir, "split.safetensors")
            fun pair(name: String, rows: Int = 4, cols: Int = 4) = listOf(
                TensorSpec("diffusion_model.$block.$name.lora_A.weight", intArrayOf(2, cols)),
                TensorSpec("diffusion_model.$block.$name.lora_B.weight", intArrayOf(rows, 2))
            )
            val qk = pair("attention.to_k") + pair("attention.to_q")
            for (bad in listOf(qk, qk + pair("attention.to_v", 5), qk + pair("attention.to_v", 4, 3))) {
                writeSafetensors(file, bad)
                assertTrue(runCatching { repo.validateSafetensorsLoraHeader(file) }.exceptionOrNull() is java.io.IOException)
            }
            val payload = writeSafetensors(file, qk + pair("attention.to_v") + pair("attention.to_out.0") +
                pair("adaLN_modulation.0", 16, 2) + TensorSpec("diffusion_model.layers.0.attention.to_k.alpha", intArrayOf(1)))
            val original = readSafetensors(file).first
            repeat(2) { repo.validateSafetensorsLoraHeader(file) }
            val (header, bytes) = readSafetensors(file)
            assertArrayEquals(payload, bytes)
            for ((index, axis) in "qkv".withIndex()) {
                val suffix = if (index == 0) "" else ".$index"
                val src = "diffusion_model.layers.0.attention.to_$axis.lora_B.weight"
                val dst = "$prefix.attention.qkv.weight$suffix.lora_up"
                assertEquals(original.getJSONObject(src).getJSONArray("data_offsets").toString(),
                    header.getJSONObject(dst).getJSONArray("data_offsets").toString())
            }
            assertTrue(header.has("$prefix.attention.qkv.weight.1.alpha"))
            assertTrue(header.has("$prefix.attention.out.weight.lora_up"))
            assertTrue(header.has("$prefix.adaLN_modulation.0.weight.lora_down"))
        } finally { root.deleteRecursively() }
    }

    @Test
    fun zImageConvRotOnlyUnpacksTaggedMatrices() {
        val root = Files.createTempDirectory("zimage-packed").toFile()
        try {
            val dir = File(root, "z_image_turbo").apply { mkdirs() }
            val layer = "layers.0.attention.qkv"
            val descriptor = JSONObject().put("dtype", "I8").put("shape", JSONArray("[12,2]"))
            val quant = JSONObject().put("layers", JSONObject().put(layer, JSONObject().put("format", "convrot_w4a4")))
            val json = JSONObject().put("__metadata__", JSONObject().put("_quantization_metadata", quant.toString()))
                .put("$layer.weight", descriptor).put("untagged.weight", descriptor).toString().toByteArray()
            File(dir, "dit-convrot.safetensors").writeBytes(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(json.size.toLong()).array() + json)
            val shapes = DitCheckpoint(dir).matrices()
            assertEquals(12L to 4L, shapes[layer])
            assertEquals(12L to 2L, shapes["untagged"])
        } finally { root.deleteRecursively() }
    }

    @Test
    fun zImageCatalogPinsHashedVersionsAndRestrictsAuthorization() {
        val repo = DitLoraRepository(File("z_image_turbo"))
        val catalog = com.example.ui.screens.DIT_LORA_CATALOG.filter { "z_image_turbo" in it.modelIds }
        assertTrue(catalog.all { it.sha256?.matches(Regex("[0-9a-f]{64}")) == true })
        val ids = catalog.map { java.net.URL(it.downloadUrl!!) }.filter(repo::isCivitaiWeight)
            .map { it.path.substringAfterLast('/') }.toSet()
        assertEquals(setOf("2617751", "2812128", "2904324", "2475289", "2452458"), ids)
        for (bad in listOf("https://civitai.com.example.org", "http://civitai.com",
            "https://civitai.com:444", "https://name@civitai.com", "https://huggingface.co")) {
            assertFalse(repo.isCivitaiWeight(java.net.URL("$bad/api/download/models/2617751")))
        }
        assertEquals("zimage-master-v2.safetensors", DitLoraIdentity.canonicalFileName("NSFW_master_ZIT_000017532.safetensors"))
        assertEquals(20, catalog.size)
        assertEquals(catalog.size, catalog.map { it.sha256 }.distinct().size)
        assertEquals(12, ZImageAdapters.entries.size)
        for (adapter in ZImageAdapters.entries) {
            val entry = catalog.single { it.fileName == adapter.file }
            val mirror = java.net.URL(entry.downloadUrl!!)
            assertTrue(repo.isSupportedDownload(mirror))
            assertEquals("huggingface.co", mirror.host)
            assertTrue(mirror.path.contains(Regex("/resolve/[a-f0-9]{40}/")))
            val fallback = java.net.URL(entry.fallbackDownloadUrls.single())
            assertTrue(repo.isCivitaiWeight(fallback))
            assertEquals(adapter.version.toString(), fallback.path.substringAfterLast('/'))
            assertEquals(adapter.hash, entry.sha256)
            assertFalse(repo.shouldActivateAfterExplicitInstall(entry.fileName))
            val alias = entry.fileName.removeSuffix(".safetensors") + "_1.safetensors"
            assertEquals(entry.fileName, DitLoraIdentity.canonicalFileName(alias))
            assertEquals(entry.initialStrength, repo.suggestedStrengthForImport(alias), 0f)
        }
        assertEquals(DitLoraIdentity.zImageFiles, catalog.map { it.fileName }.toSet())
        assertTrue(catalog.all { it.modelIds == setOf("z_image_turbo") })
    }

    @Test
    fun catalogWithoutMetadataDoesNotRecommendCrossFamilyAdapters() {
        val root = Files.createTempDirectory("matrix").toFile()
        try {
            val shared = File(root, "adapters")
            val repo = DitLoraRepository(File(root, "qwen_image_2_1"), shared)
            val files = DitLoraIdentity.curatedFiles + DitLoraIdentity.F23G_FILE
            for (name in files) {
                adapter(File(shared, name))
                val results = repo.analyzeModelTargets(name)
                assertEquals(9, results.size)
                assertFalse(results.any { it.modelId in setOf("qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf") })
                val allowed = results.filter { it.status != DitLoraCompatibilityStatus.INCOMPATIBLE }
                val families = allowed.map { it.modelId.substringBefore('_') }.distinct()
                assertTrue("$name: $families", families.size <= 1)
                if (name == DitLoraIdentity.OMNI_V01_BASE) {
                    assertEquals(listOf("qwen_image_2_1"), allowed.map { it.modelId })
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun ggufMatrixDimensionsAreConvertedToOutputInputOrder() {
        val root = Files.createTempDirectory("gguf-index").toFile()
        try {
            val name = "blocks.0.attn.wq.weight".toByteArray()
            val data = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
                .put("GGUF".toByteArray()).putInt(3).putLong(1).putLong(0)
                .putLong(name.size.toLong()).put(name).putInt(2).putLong(4).putLong(6)
                .putInt(0).putLong(0)
            File(root, "dit.gguf").writeBytes(data.array())
            assertEquals(6L to 4L, DitCheckpoint(root).matrices()["blocks.0.attn.wq"])
            File(root, "dit-convrot.safetensors").writeBytes(ByteArray(8))
            val selected = DitCheckpoint(root) { "dit.gguf" }
            assertEquals(6L to 4L, selected.matrices()["blocks.0.attn.wq"])
            assertTrue(runCatching { DitCheckpoint(root) { null }.matrices() }.isFailure)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun directTargetsRequireCheckpointDimensionsAndReopenWithoutChangingWeights() {
        val root = Files.createTempDirectory("direct-mapper").toFile()
        try {
            for ((id, target) in mapOf(
                "flux2_klein_4b" to "double_blocks.0.img_attn.qkv",
                "z_image_turbo" to "layers.0.attention.out",
                "krea_2_turbo" to "blocks.0.attn.wq"
            )) {
                val dir = File(root, id)
                val repo = DitLoraRepository(dir)
                writeSafetensors(File(dir, "dit.safetensors"), listOf(TensorSpec("$target.weight", intArrayOf(6, 4))))
                val file = File(dir, "test.safetensors")
                for (width in listOf(5, 4)) {
                    val payload = writeSafetensors(file, listOf(
                        TensorSpec("transformer.$target.lora_A.weight", intArrayOf(2, width)),
                        TensorSpec("transformer.$target.lora_B.weight", intArrayOf(6, 2))
                    ))
                    if (width == 5) {
                        assertTrue(runCatching { repo.validateSafetensorsLoraHeader(file) }.exceptionOrNull() is java.io.IOException)
                    } else {
                        repeat(2) { repo.validateSafetensorsLoraHeader(file) }
                        val (header, bytes) = readSafetensors(file)
                        assertTrue(header.has("lora.model.diffusion_model.$target.weight.lora_down"))
                        assertArrayEquals(payload, bytes)
                    }
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux3ChecksBothAxesAgainstInstalledSplitProjection() {
        val root = Files.createTempDirectory("flux3-checkpoint").toFile()
        try {
            val dir = File(root, "flux3_image_klein").apply { mkdirs() }
            val target = "single_blocks.0.q_proj"
            writeSafetensors(File(dir, "dit.safetensors"), listOf(TensorSpec("$target.weight", intArrayOf(4, 4))))
            val repo = DitLoraRepository(dir)
            for ((input, output) in listOf(4 to 4, 4 to 6, 6 to 4)) {
                val file = File(dir, "test.safetensors")
                writeSafetensors(file, listOf(
                    TensorSpec("$target.lora_A.weight", intArrayOf(2, input)),
                    TensorSpec("$target.lora_B.weight", intArrayOf(output, 2))
                ))
                val error = runCatching { repo.validateSafetensorsLoraHeader(file) }.exceptionOrNull()
                if (input == 4 && output == 4) assertEquals(null, error)
                else assertTrue(error is java.io.IOException && error.message.orEmpty().contains(target))
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun rejectUnknownFlux3TargetsAndMissingQwenLayers() {
        val root = Files.createTempDirectory("invalid-mapper").toFile()
        try {
            for ((id, target) in listOf(
                "flux3_image_klein" to "mode_blocks.image.1.invalid",
                "flux3_image_klein" to "invalid.root",
                "flux3_image_klein" to "lora_unet_mode_blocks_image_1_invalid",
                "qwen_image_2_1" to "transformer_blocks.255.attn.to_q",
                "qwen_image_2_1" to "transformer_blocks.1.attn.to_q"
            )) {
                val dir = File(root, id)
                writeSafetensors(File(dir, "dit.safetensors"), listOf(
                    TensorSpec("transformer_blocks.0.attn.to_q.weight", intArrayOf(6, 4))
                ))
                val file = File(dir, "test.safetensors")
                val kohya = target.startsWith("lora_unet_")
                writeSafetensors(file, listOf(
                    TensorSpec(target + if (kohya) ".lora_down.weight" else ".lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec(target + if (kohya) ".lora_up.weight" else ".lora_B.weight", intArrayOf(6, 2))
                ))
                assertTrue(target, runCatching {
                    DitLoraRepository(dir).validateSafetensorsLoraHeader(file)
                }.exceptionOrNull() is java.io.IOException)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2DottedAndUnderscoreFactorsKeepQkvIndicesAndAlphaOnReopen() {
        val root = Files.createTempDirectory("split-qkv").toFile()
        try {
            val model = File(root, "flux2_klein_9b").apply { mkdirs() }
            val repo = DitLoraRepository(model)
            for (separator in listOf(".", "_")) {
                val file = File(root, "weights${separator}test.safetensors")
                val specs = mutableListOf<TensorSpec>()
                for (projection in listOf("q", "k", "v")) {
                    val stem = "transformer.transformer_blocks.0.attn.to_$projection"
                    specs += TensorSpec("$stem.lora${separator}down.weight", intArrayOf(2, 4096))
                    specs += TensorSpec("$stem.lora${separator}up.weight", intArrayOf(4096, 2))
                    specs += TensorSpec("$stem.alpha", intArrayOf())
                }
                writeSafetensors(file, specs)
                val base = "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight"
                val expected = listOf("", ".1", ".2").flatMap { slot ->
                    listOf("lora_down", "lora_up", "alpha").map { "$base$slot.$it" }
                }.toSet()
                repeat(2) {
                    repo.validateSafetensorsLoraHeader(file)
                    assertEquals(expected, tensorKeys(readSafetensors(file).first))
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun flux3NativeKohyaStreamsRetainConditioningAndTextNamespaces() {
        val root = Files.createTempDirectory("flux3-names").toFile()
        try {
            val repo = DitLoraRepository(File(root, "flux3_image_klein").apply { mkdirs() })
            val file = File(root, "streams.safetensors")
            val mapping = mapOf(
                "content_mode_blocks_image_0_q_proj" to "content_mode_blocks.image.0.q_proj",
                "content_mode_blocks_image_cond_0_k_proj" to "content_mode_blocks.image_cond.0.k_proj",
                "txt_mode_blocks_0_v_proj" to "txt_mode_blocks.0.v_proj"
            )
            writeSafetensors(file, mapping.keys.flatMap {
                listOf(TensorSpec("lora_unet_$it.lora_down.weight", intArrayOf(2, 32)),
                    TensorSpec("lora_unet_$it.lora_up.weight", intArrayOf(32, 2)))
            })
            repeat(2) {
                repo.validateSafetensorsLoraHeader(file)
                assertEquals(mapping.values.flatMap { name ->
                    listOf("down", "up").map { "lora.model.diffusion_model.$name.weight.lora_$it" }
                }.toSet(), tensorKeys(readSafetensors(file).first))
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun partialTensorCoverageIsNotAGenerationFailure() {
        val label = com.example.ui.screens.loraReportLabel("success_with_lora_warning")
        assertTrue(label.contains("Đã tạo ảnh"))
        assertTrue(label.contains("LoRA"))
        assertFalse(label == com.example.ui.screens.loraReportLabel("failed"))
    }

    @Test
    fun editingCapabilitiesAndMaskRoutingStayConsistent() {
        val mask = com.example.modelcatalog.ModelTaskCapability.INPAINT_MASK
        for ((id, limit) in mapOf("qwen_image_2_1" to 3, "qwen_image_2_1_turbo" to 3,
            "flux2_klein_9b" to 3, "flux3_image_klein" to 10)) {
            val model = requireNotNull(com.example.modelcatalog.ModelCatalogRegistry.findById(id))
            assertTrue(id, mask in model.capabilities)
            assertTrue(id, com.example.modelcatalog.ModelTaskCapability.IMAGE_TO_IMAGE in model.capabilities)
            assertTrue(id, com.example.modelcatalog.ModelTaskCapability.MULTI_REFERENCE in model.capabilities)
            assertEquals(limit, model.parameterSpec.maxReferenceImages)
            assertEquals(id == "flux3_image_klein", com.example.engine.usesOutputMaskOnly(model.localDreamBackendType, mask))
        }
    }

    @Test
    fun catalogNamesRemainVisibleAfterStorageAndDirectSourcesPassTheDownloader() {
        val root = Files.createTempDirectory("catalog-test").toFile()
        try {
            val shared = File(root, "shared").apply { mkdirs() }
            val library = DitLoraRepository(File(root, "qwen_image_2_1"), shared)
            val entries = com.example.ui.screens.DIT_LORA_CATALOG
            entries.forEach { entry ->
                assertTrue(entry.title, entry.modelIds.isNotEmpty())
                if (entry.downloadUrl == null) assertFalse(entry.title, entry.infoUrl.isNullOrBlank())
                for (url in listOfNotNull(entry.downloadUrl) + entry.fallbackDownloadUrls) {
                    assertTrue(url, library.isSupportedDownload(java.net.URL(url)))
                    assertTrue(entry.title, entry.fileName.isNotBlank())
                }
                if (entry.fileName.isNotBlank()) {
                    val name = library.sanitizeFileName(entry.fileName)
                    assertTrue(name, DitLoraIdentity.isInstalled(entry.fileName, listOf(name)))
                    writeSafetensors(File(shared, name), listOf(TensorSpec("dummy", intArrayOf(128))))
                }
            }
            for (id in entries.flatMap { it.modelIds }.toSet()) {
                val installed = DitLoraRepository(File(root, id), shared).list().map { it.fileName }
                entries.filter { id in it.modelIds && it.fileName.isNotBlank() }.forEach {
                    assertTrue("$id missing ${it.fileName}", DitLoraIdentity.isInstalled(it.fileName, installed))
                }
            }
            for (url in listOf("http://civitai.com/api/download/models/1", "https://civitai.com/models/1",
                "https://civitai.com/api/download/models/no", "https://civitai.com.example.org/api/download/models/1")) {
                assertFalse(url, library.isSupportedDownload(java.net.URL(url)))
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun quickAndFullSelectionResolveAliasesAndOnlyReplaceConflictingAdapters() {
        fun item(name: String, on: Boolean = false) = ManagedDitLora(name, on, 1f, 1024L)
        val quality = item("Q2.1_Quality_lora_1.safetensors")
        val id = item("Q2.1_id_lora.safetensors")
        val style = item("custom.safetensors", true)
        val turbo = "qwen_image_2_1_turbo"
        val pair = DitLoraIdentity.selection(turbo, listOf(quality, id, style), id, true)
        assertTrue(pair.all { it.enabled })
        assertTrue(DitLoraIdentity.requiresUnitStrength(turbo, quality.fileName, pair))
        assertEquals(DitLoraIdentity.QUALITY, DitLoraIdentity.requiredCompanion(turbo, id.fileName))
        assertEquals(null, DitLoraIdentity.requiredCompanion("qwen_image_2_1_omni", DitLoraIdentity.OMNI_V02_TURBO_4))
        assertEquals(1f, pair.first().strength, 0f)
        assertEquals(listOf(style), DitLoraIdentity.selection(turbo, pair, pair.first(), false).filter { it.enabled })
        val base = item(DitLoraIdentity.OMNI_V01_BASE)
        val four = item(DitLoraIdentity.OMNI_V01_TURBO_4)
        val eight = item(DitLoraIdentity.OMNI_V01_TURBO_8, true)
        val six = (1..6).map { item("style$it.safetensors", true) }
        val result = DitLoraIdentity.selection("qwen_image_2_1", six + listOf(base, four, eight), four, true)
        assertEquals(8, result.count { it.enabled })
        assertTrue(result.take(8).all { it.enabled })
        assertFalse(result.last().enabled)
    }

    @Test
    fun `normalizes single and duplicated weight suffixes in Omni PEFT alpha keys`() {
        val root = Files.createTempDirectory("myai-omni-alpha-").toFile()
        try {
            val modelDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "omni-v02-alpha-regression.safetensors")

            val prefix = "transformer.transformer_blocks"
            val tensors = listOf(
                // Reproduces the unmatched key in the device log:
                // ...img_mlp.out.weight.weight.alpha
                TensorSpec("$prefix.20.img_mlp.out.weight.weight.lora_A.weight", intArrayOf(2, 4)),
                TensorSpec("$prefix.20.img_mlp.out.weight.weight.lora_B.weight", intArrayOf(3, 2)),
                TensorSpec("$prefix.20.img_mlp.out.weight.weight.alpha", intArrayOf()),
                // Also preserve the normal single-suffix form:
                // ...attn.to_k.weight.alpha
                TensorSpec("$prefix.9.attn.to_k.weight.lora_A.weight", intArrayOf(2, 4)),
                TensorSpec("$prefix.9.attn.to_k.weight.lora_B.weight", intArrayOf(3, 2)),
                TensorSpec("$prefix.9.attn.to_k.weight.alpha", intArrayOf()),
                // Exercise the native lora.down/up + alpha hybrid layout too.
                TensorSpec("$prefix.12.attn.to_k.lora.down.weight", intArrayOf(2, 4)),
                TensorSpec("$prefix.12.attn.to_k.lora.up.weight", intArrayOf(3, 2)),
                TensorSpec("$prefix.12.attn.to_k.weight.alpha", intArrayOf()),
                // Legacy MyAI output from builds that appended .weight twice.
                // The new build must repair this already-imported file in place.
                TensorSpec("lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.weight.lora_down", intArrayOf(2, 4)),
                TensorSpec("lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.weight.lora_up", intArrayOf(3, 2)),
                TensorSpec("lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.weight.alpha", intArrayOf())
            )
            val originalPayload = writeSafetensors(file, tensors)

            repository.validateSafetensorsLoraHeader(file)

            val (normalizedHeader, normalizedPayload) = readSafetensors(file)
            val actualKeys = tensorKeys(normalizedHeader)
            val expectedKeys = setOf(
                "lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.20.img_mlp.out.weight.alpha",
                "lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.9.attn.to_k.weight.alpha",
                "lora.model.diffusion_model.transformer_blocks.12.attn.to_k.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.12.attn.to_k.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.12.attn.to_k.weight.alpha",
                "lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.lora_down",
                "lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.lora_up",
                "lora.model.diffusion_model.transformer_blocks.25.attn.to_q.weight.alpha"
            )

            assertEquals(expectedKeys, actualKeys)
            assertTrue(actualKeys.none { it.contains(".weight.weight.") })
            assertEquals(12, actualKeys.size)
            // Header rewriting must not alter or reorder the Safetensors payload.
            assertArrayEquals(originalPayload, normalizedPayload)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2KohyaTensorsNormalizeToPinnedNativeFusedGraphNames() {
        val root = Files.createTempDirectory("myai-flux2-kohya-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-klein-kohya-test.safetensors")
            val modules = listOf(
                "lora_unet_double_blocks_0_img_attn_qkv" to (4096 to 12288),
                "lora_unet_double_blocks_0_img_attn_proj" to (4096 to 4096),
                "lora_unet_double_blocks_0_txt_attn_qkv" to (4096 to 12288),
                "lora_unet_double_blocks_0_txt_attn_proj" to (4096 to 4096),
                "lora_unet_double_blocks_0_img_mlp_0" to (4096 to 24576),
                "lora_unet_double_blocks_0_img_mlp_2" to (12288 to 4096),
                "lora_unet_double_blocks_0_txt_mlp_0" to (4096 to 24576),
                "lora_unet_double_blocks_0_txt_mlp_2" to (12288 to 4096),
                "lora_unet_single_blocks_0_linear1" to (4096 to 36864),
                "lora_unet_single_blocks_0_linear2" to (16384 to 4096),
                "lora_unet_img_in" to (4 to 4),
                "lora_unet_txt_in" to (4 to 4),
                "lora_unet_time_in_in_layer" to (4 to 4),
                "lora_unet_time_in_out_layer" to (4 to 4),
                "lora_unet_double_stream_modulation_img_lin" to (4 to 24),
                "lora_unet_double_stream_modulation_txt_lin" to (4 to 24),
                "lora_unet_single_stream_modulation_lin" to (4 to 12),
                "lora_unet_final_layer_adaLN_modulation_1" to (4 to 8),
                "lora_unet_final_layer_linear" to (4 to 4)
            )
            val tensors = modules.flatMap { (stem, dimensions) ->
                val (inputWidth, outputWidth) = dimensions
                listOf(
                    TensorSpec("$stem.lora_down.weight", intArrayOf(2, inputWidth)),
                    TensorSpec("$stem.lora_up.weight", intArrayOf(outputWidth, 2))
                )
            }
            writeSafetensors(file, tensors)

            repository.validateSafetensorsLoraHeader(file)

            val (header, _) = readSafetensors(file)
            val nativeModules = setOf(
                "double_blocks.0.img_attn.qkv",
                "double_blocks.0.img_attn.proj",
                "double_blocks.0.txt_attn.qkv",
                "double_blocks.0.txt_attn.proj",
                "double_blocks.0.img_mlp.0",
                "double_blocks.0.img_mlp.2",
                "double_blocks.0.txt_mlp.0",
                "double_blocks.0.txt_mlp.2",
                "single_blocks.0.linear1",
                "single_blocks.0.linear2",
                "img_in",
                "txt_in",
                "time_in.in_layer",
                "time_in.out_layer",
                "double_stream_modulation_img.lin",
                "double_stream_modulation_txt.lin",
                "single_stream_modulation.lin",
                "final_layer.adaLN_modulation.1",
                "final_layer.linear"
            ).map { "model.diffusion_model.$it.weight" }.toSet()
            val expectedKeys = nativeModules.flatMap { base ->
                listOf("lora.$base.lora_down", "lora.$base.lora_up")
            }.toSet()
            assertEquals(expectedKeys, tensorKeys(header))
            assertTrue(expectedKeys.any { it.contains("double_blocks.0.img_attn.qkv") })
            assertTrue(expectedKeys.any { it.contains("single_blocks.0.linear1") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux3DiffusersPeftTargetsNormalizeAcrossAllThreeModesAndSingleBlocks() {
        val root = Files.createTempDirectory("myai-flux3-peft-").toFile()
        try {
            val modelDir = File(root, "flux3_image_klein").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux3-peft-all-streams.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec("transformer.mode_blocks.image.0.attn.to_q.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("transformer.mode_blocks.image.0.attn.to_q.lora_B.weight", intArrayOf(6, 2)),
                    TensorSpec("transformer.mode_blocks.image_cond.1.attn.to_k.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("transformer.mode_blocks.image_cond.1.attn.to_k.lora_B.weight", intArrayOf(6, 2)),
                    TensorSpec("transformer.txt_mode_blocks.0.attn.to_v.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("transformer.txt_mode_blocks.0.attn.to_v.lora_B.weight", intArrayOf(6, 2)),
                    TensorSpec("transformer.single_transformer_blocks.0.attn.to_out.0.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("transformer.single_transformer_blocks.0.attn.to_out.0.lora_B.weight", intArrayOf(4, 2)),
                    TensorSpec("transformer.context_embedder.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("transformer.context_embedder.lora_B.weight", intArrayOf(6, 2)),
                    TensorSpec("transformer.x_embedders.image.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("transformer.x_embedders.image.lora_B.weight", intArrayOf(6, 2)),
                    TensorSpec("transformer.proj_out.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("transformer.proj_out.lora_B.weight", intArrayOf(6, 2))
                )
            )

            repository.validateSafetensorsLoraHeader(file)

            val (header, _) = readSafetensors(file)
            val expectedBases = setOf(
                "model.diffusion_model.content_mode_blocks.image.0.q_proj.weight",
                "model.diffusion_model.content_mode_blocks.image_cond.1.k_proj.weight",
                "model.diffusion_model.txt_mode_blocks.0.v_proj.weight",
                "model.diffusion_model.single_blocks.0.attn_out.weight",
                "model.diffusion_model.txt_in.weight",
                "model.diffusion_model.emb_in.image.weight",
                "model.diffusion_model.final_layer.image.linear.weight"
            )
            val expected = expectedBases.flatMap { base ->
                listOf("lora.$base.lora_down", "lora.$base.lora_up")
            }.toSet()

            assertEquals(expected, tensorKeys(header))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux3KohyaNamesNormalizeAcrossImageTextAndSingleStreams() {
        val root = Files.createTempDirectory("myai-flux3-kohya-").toFile()
        try {
            val modelDir = File(root, "flux3_image_klein").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux3-kohya-streams.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec("lora_unet_mode_blocks_image_0_attn_to_q.lora_down.weight", intArrayOf(2, 4)),
                    TensorSpec("lora_unet_mode_blocks_image_0_attn_to_q.lora_up.weight", intArrayOf(6, 2)),
                    TensorSpec("lora_unet_mode_blocks_image_cond_1_attn_to_k.lora_down.weight", intArrayOf(2, 4)),
                    TensorSpec("lora_unet_mode_blocks_image_cond_1_attn_to_k.lora_up.weight", intArrayOf(6, 2)),
                    TensorSpec("lora_unet_mode_blocks_txt_0_attn_to_v.lora_down.weight", intArrayOf(2, 4)),
                    TensorSpec("lora_unet_mode_blocks_txt_0_attn_to_v.lora_up.weight", intArrayOf(6, 2)),
                    TensorSpec("lora_unet_single_transformer_blocks_0_attn_to_out_0.lora_down.weight", intArrayOf(2, 4)),
                    TensorSpec("lora_unet_single_transformer_blocks_0_attn_to_out_0.lora_up.weight", intArrayOf(4, 2))
                )
            )

            repository.validateSafetensorsLoraHeader(file)

            val (header, _) = readSafetensors(file)
            assertEquals(
                setOf(
                    "lora.model.diffusion_model.content_mode_blocks.image.0.q_proj.weight.lora_down",
                    "lora.model.diffusion_model.content_mode_blocks.image.0.q_proj.weight.lora_up",
                    "lora.model.diffusion_model.content_mode_blocks.image_cond.1.k_proj.weight.lora_down",
                    "lora.model.diffusion_model.content_mode_blocks.image_cond.1.k_proj.weight.lora_up",
                    "lora.model.diffusion_model.txt_mode_blocks.0.v_proj.weight.lora_down",
                    "lora.model.diffusion_model.txt_mode_blocks.0.v_proj.weight.lora_up",
                    "lora.model.diffusion_model.single_blocks.0.attn_out.weight.lora_down",
                    "lora.model.diffusion_model.single_blocks.0.attn_out.weight.lora_up"
                ),
                tensorKeys(header)
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux3NeverListsOrSendsQwenAdapters() {
        val root = Files.createTempDirectory("myai-flux3-cross-arch-").toFile()
        try {
            val modelDir = File(root, "flux3_image_klein").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "qwen-peft-on-flux3-experiment.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec("transformer.transformer_blocks.0.attn.to_q.lora_A.weight", intArrayOf(32, 64)),
                    TensorSpec("transformer.transformer_blocks.0.attn.to_q.lora_B.weight", intArrayOf(64, 32))
                ),
                metadata = JSONObject().put("modelspec.architecture", "Qwen Image 2.1")
            )

            assertTrue(repository.quickList().isEmpty())
            assertTrue(repository.list().isEmpty())
            repository.setUseLoraEnabled(true)
            assertTrue(repository.loadActive().isEmpty())
            assertEquals(DitLoraCompatibilityStatus.INCOMPATIBLE,
                repository.analyzeModelTargets(file.name).single { it.modelId == "flux3_image_klein" }.status)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2MaterializesGlobalMetadataAlphaForNativeRuntime() {
        val root = Files.createTempDirectory("myai-flux2-metadata-alpha-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-global-alpha.safetensors")
            val originalPayload = writeSafetensors(
                file,
                listOf(
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_up.weight", intArrayOf(12288, 2))
                ),
                metadata = JSONObject().put("alpha", "8").put("baked_scale", "false")
            )

            repository.validateSafetensorsLoraHeader(file)

            val alphaName =
                "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight.alpha"
            val (header, payload) = readSafetensors(file)
            assertTrue("Global metadata alpha must become a native scalar tensor", header.has(alphaName))
            val alpha = header.getJSONObject(alphaName)
            assertEquals("F32", alpha.getString("dtype"))
            assertEquals(0, alpha.getJSONArray("shape").length())
            val offsets = alpha.getJSONArray("data_offsets")
            val start = offsets.getLong(0)
            val end = offsets.getLong(1)
            assertEquals(originalPayload.size.toLong(), start)
            assertEquals(start + 4L, end)
            assertEquals(originalPayload.size + 4, payload.size)
            assertEquals(
                8.0f,
                ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getFloat(start.toInt())
            )

            // Re-validating an already normalized file must not append alpha twice.
            repository.validateSafetensorsLoraHeader(file)
            val (secondHeader, secondPayload) = readSafetensors(file)
            assertEquals(payload.size, secondPayload.size)
            assertEquals(start, secondHeader.getJSONObject(alphaName).getJSONArray("data_offsets").getLong(0))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2DoesNotSynthesizeMetadataAlphaWhenScaleIsAlreadyBaked() {
        val root = Files.createTempDirectory("myai-flux2-baked-alpha-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-baked-alpha.safetensors")
            val originalPayload = writeSafetensors(
                file,
                listOf(
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_up.weight", intArrayOf(12288, 2))
                ),
                metadata = JSONObject()
                    .put("alpha", "8")
                    .put("baked_scale", "true")
            )

            repository.validateSafetensorsLoraHeader(file)

            val alphaName =
                "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight.alpha"
            val (header, payload) = readSafetensors(file)
            assertFalse("Baked adapters must not receive a second alpha scale", header.has(alphaName))
            assertEquals(originalPayload.size, payload.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2KohyaQkvAndProjectionNormalizeAndUseGlobalNetworkAlpha() {
        val root = Files.createTempDirectory("myai-flux2-kohya-alpha-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-kohya-qkv-proj.safetensors")
            val originalPayload = writeSafetensors(
                file,
                listOf(
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_up.weight", intArrayOf(12288, 2)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_proj.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_proj.lora_up.weight", intArrayOf(4096, 2))
                ),
                metadata = JSONObject().put("ss_network_alpha", "8")
            )

            repository.validateSafetensorsLoraHeader(file)

            val qkv = "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight"
            val projection = "lora.model.diffusion_model.double_blocks.0.img_attn.proj.weight"
            val (header, payload) = readSafetensors(file)
            assertTrue(header.has("$qkv.lora_down"))
            assertTrue(header.has("$qkv.lora_up"))
            assertTrue(header.has("$projection.lora_down"))
            assertTrue(header.has("$projection.lora_up"))
            for (alphaName in listOf("$qkv.alpha", "$projection.alpha")) {
                assertTrue("Global Kohya network alpha should be materialized for $alphaName", header.has(alphaName))
                val alpha = header.getJSONObject(alphaName)
                assertEquals("F32", alpha.getString("dtype"))
                assertEquals(0, alpha.getJSONArray("shape").length())
                val start = alpha.getJSONArray("data_offsets").getLong(0)
                val end = alpha.getJSONArray("data_offsets").getLong(1)
                assertEquals(4L, end - start)
                assertEquals(
                    8.0f,
                    ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getFloat(start.toInt())
                )
            }
            assertEquals(originalPayload.size + 8, payload.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2KohyaLayerAlphaOverridesGlobalNetworkAlpha() {
        val root = Files.createTempDirectory("myai-flux2-kohya-layer-alpha-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-kohya-layer-alpha.safetensors")
            val originalPayload = writeSafetensors(
                file,
                listOf(
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.lora_up.weight", intArrayOf(12288, 2)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_proj.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_proj.lora_up.weight", intArrayOf(4096, 2)),
                    TensorSpec("lora_unet_double_blocks_0_img_attn_qkv.alpha", intArrayOf())
                ),
                metadata = JSONObject().put("ss_network_alpha", "8")
            )

            repository.validateSafetensorsLoraHeader(file)

            val (header, payload) = readSafetensors(file)
            val qkvAlpha = header.getJSONObject(
                "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight.alpha"
            )
            val qkvOffset = qkvAlpha.getJSONArray("data_offsets").getLong(0).toInt()
            val originalQkvOffset = originalPayload.size - 4
            assertEquals(
                ByteBuffer.wrap(originalPayload).order(ByteOrder.LITTLE_ENDIAN).getFloat(originalQkvOffset),
                ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getFloat(qkvOffset)
            )
            val projectionAlpha = header.getJSONObject(
                "lora.model.diffusion_model.double_blocks.0.img_attn.proj.weight.alpha"
            )
            val projectionOffset = projectionAlpha.getJSONArray("data_offsets").getLong(0).toInt()
            assertEquals(
                8.0f,
                ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getFloat(projectionOffset)
            )
            assertEquals(originalPayload.size + 4, payload.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2PeFtFilesDoNotReceiveKohyaGlobalAlphaFallback() {
        val root = Files.createTempDirectory("myai-flux2-peft-global-alpha-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-peft-no-alpha.safetensors")
            val originalPayload = writeSafetensors(
                file,
                listOf(
                    TensorSpec("diffusion_model.double_blocks.0.img_attn.qkv.lora_A.weight", intArrayOf(2, 4096)),
                    TensorSpec("diffusion_model.double_blocks.0.img_attn.qkv.lora_B.weight", intArrayOf(12288, 2))
                ),
                metadata = JSONObject().put("ss_network_alpha", "8")
            )

            repository.validateSafetensorsLoraHeader(file)

            val (header, payload) = readSafetensors(file)
            val target = "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight"
            assertTrue(header.has("$target.lora_down"))
            assertTrue(header.has("$target.lora_up"))
            assertFalse("PEFT has no alpha tensor and must not receive a Kohya fallback", header.has("$target.alpha"))
            assertEquals("true", header.getJSONObject("__metadata__")
                .getString("myai_peft_alpha_fallback_suppressed"))
            assertEquals(originalPayload.size, payload.size)

            // The second validation sees native down/up names, not PEFT A/B.
            // The persisted marker must still prevent synthetic global alpha.
            repository.validateSafetensorsLoraHeader(file)
            val (secondHeader, secondPayload) = readSafetensors(file)
            assertFalse(secondHeader.has("$target.alpha"))
            assertEquals(payload.size, secondPayload.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2KohyaWeightAlphaKeysNormalizeAcrossMlpAndSingleBlocks() {
        val root = Files.createTempDirectory("myai-flux2-kohya-weight-alpha-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-kohya-weight-alpha.safetensors")
            val originalPayload = writeSafetensors(
                file,
                listOf(
                    TensorSpec("lora_unet_double_blocks_2_img_mlp_0.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_2_img_mlp_0.lora_up.weight", intArrayOf(24576, 2)),
                    TensorSpec("lora_unet_double_blocks_2_img_mlp_0.weight.alpha", intArrayOf()),
                    TensorSpec("lora_unet_double_blocks_2_img_mlp_2.lora_down.weight", intArrayOf(2, 12288)),
                    TensorSpec("lora_unet_double_blocks_2_img_mlp_2.lora_up.weight", intArrayOf(4096, 2)),
                    TensorSpec("lora_unet_double_blocks_2_img_mlp_2.weight.alpha", intArrayOf()),
                    TensorSpec("lora_unet_single_blocks_10_linear2.lora_down.weight", intArrayOf(2, 16384)),
                    TensorSpec("lora_unet_single_blocks_10_linear2.lora_up.weight", intArrayOf(4096, 2)),
                    TensorSpec("lora_unet_single_blocks_10_linear2.weight.alpha", intArrayOf()),
                    // This fourth pair has no layer alpha and must receive the
                    // Kohya global network alpha once, without rewriting factors.
                    TensorSpec("lora_unet_double_blocks_2_img_attn_proj.lora_down.weight", intArrayOf(2, 4096)),
                    TensorSpec("lora_unet_double_blocks_2_img_attn_proj.lora_up.weight", intArrayOf(4096, 2))
                ),
                metadata = JSONObject().put("ss_network_alpha", "8")
            )

            repository.validateSafetensorsLoraHeader(file)

            val (header, payload) = readSafetensors(file)
            val explicitAlphaKeys = listOf(
                "lora.model.diffusion_model.double_blocks.2.img_mlp.0.weight.alpha",
                "lora.model.diffusion_model.double_blocks.2.img_mlp.2.weight.alpha",
                "lora.model.diffusion_model.single_blocks.10.linear2.weight.alpha"
            )
            explicitAlphaKeys.forEach { key ->
                assertTrue("Layer alpha target must normalize exactly: $key", header.has(key))
                val start = header.getJSONObject(key).getJSONArray("data_offsets").getLong(0)
                assertTrue("Original layer alpha payload must remain in-place", start < originalPayload.size)
            }

            val globalAlphaKey =
                "lora.model.diffusion_model.double_blocks.2.img_attn.proj.weight.alpha"
            assertTrue("Missing layer alpha must use the global Kohya network alpha", header.has(globalAlphaKey))
            val globalOffset = header.getJSONObject(globalAlphaKey)
                .getJSONArray("data_offsets").getLong(0)
            assertEquals(originalPayload.size.toLong(), globalOffset)
            assertEquals(
                8.0f,
                ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getFloat(globalOffset.toInt())
            )

            val requiredPairs = listOf(
                "lora.model.diffusion_model.double_blocks.2.img_mlp.0.weight",
                "lora.model.diffusion_model.double_blocks.2.img_mlp.2.weight",
                "lora.model.diffusion_model.single_blocks.10.linear2.weight",
                "lora.model.diffusion_model.double_blocks.2.img_attn.proj.weight"
            )
            requiredPairs.forEach { base ->
                assertTrue(header.has("$base.lora_down"))
                assertTrue(header.has("$base.lora_up"))
            }
            assertTrue(tensorKeys(header).none { it.contains(".weight.weight.") })

            // A normalized file must be stable when active adapters are
            // revalidated immediately before a generation request.
            repository.validateSafetensorsLoraHeader(file)
            val (secondHeader, secondPayload) = readSafetensors(file)
            assertEquals(tensorKeys(header), tensorKeys(secondHeader))
            assertEquals(payload.size, secondPayload.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2HybridPeftAlphaAndNativeScaleConflictIsRejected() {
        val root = Files.createTempDirectory("myai-flux2-alpha-scale-conflict-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-alpha-scale-conflict.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec(
                        "diffusion_model.double_blocks.0.img_attn.qkv.lora_A.weight",
                        intArrayOf(2, 4096)
                    ),
                    TensorSpec(
                        "diffusion_model.double_blocks.0.img_attn.qkv.lora_B.weight",
                        intArrayOf(12288, 2)
                    ),
                    TensorSpec(
                        "diffusion_model.double_blocks.0.img_attn.qkv.alpha",
                        intArrayOf()
                    ),
                    TensorSpec(
                        "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight.scale",
                        intArrayOf()
                    )
                )
            )

            var rejected = false
            try {
                repository.validateSafetensorsLoraHeader(file)
            } catch (error: java.io.IOException) {
                rejected = error.message.orEmpty().contains("không được chứa đồng thời alpha và scale")
            }
            assertTrue("A module cannot silently carry both alpha and scale", rejected)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2AiToolkitPeftNamesNormalizeToNativeFusedQkv() {
        val root = Files.createTempDirectory("myai-flux2-peft-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-klein-peft-test.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec("diffusion_model.double_blocks.0.img_attn.qkv.lora_A.weight", intArrayOf(2, 4096)),
                    TensorSpec("diffusion_model.double_blocks.0.img_attn.qkv.lora_B.weight", intArrayOf(12288, 2)),
                    TensorSpec("diffusion_model.double_blocks.0.img_attn.qkv.alpha", intArrayOf()),
                    TensorSpec("diffusion_model.double_blocks.0.img_mlp.0.lora_A.weight", intArrayOf(2, 4096)),
                    TensorSpec("diffusion_model.double_blocks.0.img_mlp.0.lora_B.weight", intArrayOf(24576, 2)),
                    TensorSpec("diffusion_model.double_blocks.0.img_mlp.2.weight.weight.lora_A.weight", intArrayOf(2, 12288)),
                    TensorSpec("diffusion_model.double_blocks.0.img_mlp.2.weight.weight.lora_B.weight", intArrayOf(4096, 2))
                )
            )

            repository.validateSafetensorsLoraHeader(file)

            val (header, _) = readSafetensors(file)
            assertEquals(
                setOf(
                    "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight.lora_down",
                    "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight.lora_up",
                    "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight.alpha",
                    "lora.model.diffusion_model.double_blocks.0.img_mlp.0.weight.lora_down",
                    "lora.model.diffusion_model.double_blocks.0.img_mlp.0.weight.lora_up",
                    "lora.model.diffusion_model.double_blocks.0.img_mlp.2.weight.lora_down",
                    "lora.model.diffusion_model.double_blocks.0.img_mlp.2.weight.lora_up"
                ),
                tensorKeys(header)
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2DiffusersSplitDoubleAndSingleBlockTargetsMapToIndexedNativePairs() {
        val root = Files.createTempDirectory("myai-flux2-diffusers-fused-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-diffusers-split-qkv.safetensors")
            val specs = mutableListOf<TensorSpec>()

            fun addPair(name: String, input: Int, output: Int) {
                specs += TensorSpec("$name.lora_A.weight", intArrayOf(2, input))
                specs += TensorSpec("$name.lora_B.weight", intArrayOf(output, 2))
            }

            // Double-stream image Q/K/V -> img_attn.qkv, output slices 0/1/2.
            addPair("transformer.transformer_blocks.0.attn.to_q", 4096, 4096)
            addPair("transformer.transformer_blocks.0.attn.to_k", 4096, 4096)
            addPair("transformer.transformer_blocks.0.attn.to_v", 4096, 4096)
            specs += TensorSpec("transformer.transformer_blocks.0.attn.to_k.alpha", intArrayOf())

            // Double-stream text Q/K/V -> txt_attn.qkv, output slices 0/1/2.
            addPair("transformer.transformer_blocks.0.attn.add_q_proj", 4096, 4096)
            addPair("transformer.transformer_blocks.0.attn.add_k_proj", 4096, 4096)
            addPair("transformer.transformer_blocks.0.attn.add_v_proj", 4096, 4096)

            // Single-stream linear1 -> Q/K/V plus proj_mlp (slice 3).
            addPair("transformer.single_transformer_blocks.0.attn.to_q", 4096, 4096)
            addPair("transformer.single_transformer_blocks.0.attn.to_k", 4096, 4096)
            addPair("transformer.single_transformer_blocks.0.attn.to_v", 4096, 4096)
            addPair("transformer.single_transformer_blocks.0.proj_mlp", 4096, 24576)

            // One-to-one projections continue to map to their native weights.
            addPair("transformer.transformer_blocks.0.attn.to_out.0", 4096, 4096)
            addPair("transformer.transformer_blocks.0.ff.linear_in", 4096, 24576)
            addPair("transformer.transformer_blocks.0.ff.linear_out", 12288, 4096)
            writeSafetensors(file, specs)

            repository.validateSafetensorsLoraHeader(file)

            val (header, _) = readSafetensors(file)
            val imgQkv = "lora.model.diffusion_model.double_blocks.0.img_attn.qkv.weight"
            val txtQkv = "lora.model.diffusion_model.double_blocks.0.txt_attn.qkv.weight"
            val singleLinear1 = "lora.model.diffusion_model.single_blocks.0.linear1.weight"
            val expectedKeys = buildSet {
                for (base in listOf(imgQkv, txtQkv)) {
                    for (index in 0..2) {
                        val indexed = if (index == 0) base else "$base.$index"
                        add("$indexed.lora_down")
                        add("$indexed.lora_up")
                    }
                }
                add("$imgQkv.1.alpha")
                for (index in 0..3) {
                    val indexed = if (index == 0) singleLinear1 else "$singleLinear1.$index"
                    add("$indexed.lora_down")
                    add("$indexed.lora_up")
                }
                add("lora.model.diffusion_model.double_blocks.0.img_attn.proj.weight.lora_down")
                add("lora.model.diffusion_model.double_blocks.0.img_attn.proj.weight.lora_up")
                add("lora.model.diffusion_model.double_blocks.0.img_mlp.0.weight.lora_down")
                add("lora.model.diffusion_model.double_blocks.0.img_mlp.0.weight.lora_up")
                add("lora.model.diffusion_model.double_blocks.0.img_mlp.2.weight.lora_down")
                add("lora.model.diffusion_model.double_blocks.0.img_mlp.2.weight.lora_up")
            }
            assertEquals(expectedKeys, tensorKeys(header))

            // Re-validating an already normalized file must preserve every
            // indexed PEFT factor and its per-factor alpha descriptor.
            repository.validateSafetensorsLoraHeader(file)
            val (secondHeader, _) = readSafetensors(file)
            assertEquals(expectedKeys, tensorKeys(secondHeader))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2RejectsKlein4bWidthWhenImportingInto9b() {
        val root = Files.createTempDirectory("myai-flux2-reject-4b-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux2-klein-4b-width.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec("transformer.transformer_blocks.0.attn.to_q.lora_A.weight", intArrayOf(2, 3072)),
                    TensorSpec("transformer.transformer_blocks.0.attn.to_q.lora_B.weight", intArrayOf(3072, 2))
                )
            )

            var rejected = false
            try {
                repository.validateSafetensorsLoraHeader(file)
            } catch (error: java.io.IOException) {
                rejected = error.message.orEmpty().contains("cần 4096/4096")
            }
            assertTrue("Klein 4B-width LoRA must not be falsely accepted for Klein 9B", rejected)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux3KleinCuratedAdaptersAreVisibleAndHiresSkinIsWorkflowGuarded() {
        val root = Files.createTempDirectory("myai-flux3-klein-curated-loras-").toFile()
        try {
            val modelDir = File(root, "flux3_image_klein").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val files = listOf(
                DitLoraIdentity.FLUX3_RADIANCE_CHROME_FILE,
                DitLoraIdentity.FLUX3_MORE_REAL_F3K_FILE,
                DitLoraIdentity.FLUX3_BIG_BODY_FILE,
                DitLoraIdentity.FLUX3_NATURAL_FACIAL_SKIN_FILE,
                DitLoraIdentity.FLUX3_HIRES_SKIN_FILE,
                DitLoraIdentity.FLUX3_MODEL_MOMMY_FILE,
                DitLoraIdentity.FLUX3_ASIAN_MIX_FILE,
                DitLoraIdentity.FLUX3_IDENTITY_FILE
            )
            files.forEachIndexed { index, name ->
                writeSafetensors(
                    File(sharedDir, name),
                    listOf(TensorSpec("dummy_$index", intArrayOf(64)))
                )
            }

            val listed = repository.list().associateBy { it.fileName }
            files.forEach { name ->
                assertTrue("FLUX.3 Klein adapter must be visible: $name", listed.containsKey(name))
            }
            files.filterNot { it == DitLoraIdentity.FLUX3_HIRES_SKIN_FILE }.forEach { name ->
                assertEquals(
                    "FLUX.3 curated adapter must remain experimental until native receipt/A-B: $name",
                    DitLoraCompatibilityStatus.EXPERIMENTAL,
                    listed.getValue(name).compatibilityStatus
                )
                assertFalse("New FLUX.3 adapters must not auto-enable: $name", listed.getValue(name).enabled)
            }
            assertEquals(
                DitLoraCompatibilityStatus.INCOMPATIBLE,
                listed.getValue(DitLoraIdentity.FLUX3_HIRES_SKIN_FILE).compatibilityStatus
            )
            assertFalse(
                "High-pass-only LoRA must not be toggled as a normal image-wide adapter",
                listed.getValue(DitLoraIdentity.FLUX3_HIRES_SKIN_FILE).enabled
            )

            val qwenRepository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                sharedDir
            )
            val flux2Repository = DitLoraRepository(
                File(root, "flux2_klein_9b").apply { mkdirs() },
                sharedDir
            )
            assertTrue("FLUX.3 adapters must not leak into Qwen's library", qwenRepository.list().isEmpty())
            assertTrue("FLUX.3 adapters must not leak into FLUX.2 Klein's library", flux2Repository.list().isEmpty())
            files.forEach { name ->
                assertEquals(
                    "FLUX.3 adapter must be rejected on Qwen: $name",
                    DitLoraCompatibilityStatus.INCOMPATIBLE,
                    qwenRepository.analyzeModelTargets(name).first { it.modelId == "qwen_image_2_1" }.status
                )
                assertEquals(
                    "FLUX.3 adapter must be rejected on FLUX.2 Klein: $name",
                    DitLoraCompatibilityStatus.INCOMPATIBLE,
                    flux2Repository.analyzeModelTargets(name).first { it.modelId == "flux2_klein_9b" }.status
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux3PeftTargetsMapIntoDistinctImageImageConditioningAndSingleStreams() {
        val root = Files.createTempDirectory("myai-flux3-stream-target-map-").toFile()
        try {
            val modelDir = File(root, "flux3_image_klein").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux3-stream-targets.safetensors")
            writeSafetensors(
                file,
                listOf(
                    TensorSpec(
                        "transformer.mode_blocks.image.0.attn.to_q.lora_A.weight",
                        intArrayOf(2, 4)
                    ),
                    TensorSpec(
                        "transformer.mode_blocks.image.0.attn.to_q.lora_B.weight",
                        intArrayOf(4, 2)
                    ),
                    TensorSpec(
                        "transformer.mode_blocks.image_cond.1.ff.linear_in.lora_A.weight",
                        intArrayOf(2, 4)
                    ),
                    TensorSpec(
                        "transformer.mode_blocks.image_cond.1.ff.linear_in.lora_B.weight",
                        intArrayOf(4, 2)
                    ),
                    TensorSpec(
                        "transformer.single_transformer_blocks.2.attn.to_k.lora_A.weight",
                        intArrayOf(2, 4)
                    ),
                    TensorSpec(
                        "transformer.single_transformer_blocks.2.attn.to_k.lora_B.weight",
                        intArrayOf(4, 2)
                    ),
                    TensorSpec(
                        "transformer.mode_blocks.txt.3.attn.to_v.lora_A.weight",
                        intArrayOf(2, 4)
                    ),
                    TensorSpec(
                        "transformer.mode_blocks.txt.3.attn.to_v.lora_B.weight",
                        intArrayOf(4, 2)
                    )
                )
            )

            repository.validateSafetensorsLoraHeader(file)
            val (header, _) = readSafetensors(file)
            val expectedNativePairs = listOf(
                "lora.model.diffusion_model.content_mode_blocks.image.0.q_proj.weight",
                "lora.model.diffusion_model.content_mode_blocks.image_cond.1.mlp_in.weight",
                "lora.model.diffusion_model.single_blocks.2.k_proj.weight",
                "lora.model.diffusion_model.txt_mode_blocks.3.v_proj.weight"
            )
            expectedNativePairs.forEach { base ->
                assertTrue("Missing native FLUX.3 down factor: $base", header.has("$base.lora_down"))
                assertTrue("Missing native FLUX.3 up factor: $base", header.has("$base.lora_up"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux3GlobalNetworkAlphaIsMaterializedForEveryPeftTarget() {
        val root = Files.createTempDirectory("myai-flux3-global-alpha-").toFile()
        try {
            val modelDir = File(root, "flux3_image_klein").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val file = File(sharedDir, "flux3-global-alpha.safetensors")
            val originalPayload = writeSafetensors(
                file,
                listOf(
                    TensorSpec(
                        "transformer.mode_blocks.image.0.attn.to_q.lora_A.weight",
                        intArrayOf(2, 4)
                    ),
                    TensorSpec(
                        "transformer.mode_blocks.image.0.attn.to_q.lora_B.weight",
                        intArrayOf(4, 2)
                    ),
                    TensorSpec(
                        "transformer.single_transformer_blocks.2.attn.to_k.lora_A.weight",
                        intArrayOf(2, 4)
                    ),
                    TensorSpec(
                        "transformer.single_transformer_blocks.2.attn.to_k.lora_B.weight",
                        intArrayOf(4, 2)
                    )
                ),
                metadata = JSONObject().put("network_alpha", "4")
            )

            repository.validateSafetensorsLoraHeader(file)
            val (header, payload) = readSafetensors(file)
            val alphaKeys = listOf(
                "lora.model.diffusion_model.content_mode_blocks.image.0.q_proj.weight.alpha",
                "lora.model.diffusion_model.single_blocks.2.k_proj.weight.alpha"
            )
            alphaKeys.forEachIndexed { index, key ->
                assertTrue("Missing normalized FLUX.3 alpha key: $key", header.has(key))
                val descriptor = header.getJSONObject(key)
                assertEquals("F32", descriptor.getString("dtype"))
                assertEquals(0, descriptor.getJSONArray("shape").length())
                val start = descriptor.getJSONArray("data_offsets").getLong(0).toInt()
                assertEquals(originalPayload.size + index * 4, start)
                assertEquals(
                    4.0f,
                    ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).getFloat(start)
                )
            }
            assertEquals(originalPayload.size + 8, payload.size)

            // Revalidation must not append a second pair of global alpha scalars.
            repository.validateSafetensorsLoraHeader(file)
            val (secondHeader, secondPayload) = readSafetensors(file)
            assertEquals(tensorKeys(header), tensorKeys(secondHeader))
            assertEquals(payload.size, secondPayload.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun unsupportedDitArchitecturesDoNotFallThroughToQwenMapper() {
        val root = Files.createTempDirectory("myai-lora-unsupported-dit-mapper-").toFile()
        try {
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val imported = File(sharedDir, "generic-peft-adapter.safetensors")
            writeSafetensors(
                imported,
                listOf(
                    TensorSpec(
                        "lora_unet_transformer_blocks_0_attn_to_q.lora_down.weight",
                        intArrayOf(2, 4096)
                    ),
                    TensorSpec(
                        "lora_unet_transformer_blocks_0_attn_to_q.lora_up.weight",
                        intArrayOf(4096, 2)
                    )
                )
            )

            val assessmentRepository =
                DitLoraRepository(File(root, "qwen_image_2_1").apply { mkdirs() }, sharedDir)
            val assessments = assessmentRepository.analyzeModelTargets(imported.name).associateBy { it.modelId }
            listOf("flux2_klein_4b", "z_image_turbo", "krea_2_turbo").forEach { modelId ->
                assertEquals(
                    "No unverified mapper should be exposed for $modelId",
                    DitLoraCompatibilityStatus.INCOMPATIBLE,
                    assessments[modelId]?.status
                )

                val modelRepository = DitLoraRepository(File(root, modelId).apply { mkdirs() }, sharedDir)
                var rejected = false
                try {
                    modelRepository.validateSafetensorsLoraHeader(imported)
                } catch (error: java.io.IOException) {
                    rejected = error.message.orEmpty().contains("chưa có bộ ánh xạ tensor LoRA đã xác minh")
                }
                assertTrue("Unsupported architecture must not use the Qwen mapper: $modelId", rejected)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `rejects Qwen module names that do not exist in the pinned runtime graph`() {
        val root = Files.createTempDirectory("myai-qwen-invalid-target-").toFile()
        try {
            val modelDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val invalidTargets = listOf(
                "transformer.transformer_blocks.3.attn.add_q_proj",
                "transformer.transformer_blocks.3.attn.to_add_out",
                "transformer.transformer_blocks.3.txt_mlp.proj"
            )
            invalidTargets.forEachIndexed { index, target ->
                val file = File(sharedDir, "invalid-target-$index.safetensors")
                writeSafetensors(
                    file,
                    listOf(
                        TensorSpec("$target.lora_A.weight", intArrayOf(2, 4)),
                        TensorSpec("$target.lora_B.weight", intArrayOf(3, 2))
                    )
                )
                var rejected = false
                try {
                    repository.validateSafetensorsLoraHeader(file)
                } catch (_: java.io.IOException) {
                    rejected = true
                }
                assertTrue("Unsupported runtime target must be rejected: $target", rejected)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `reads LoRA master switch fail closed when settings are malformed`() {
        val root = Files.createTempDirectory("myai-lora-master-switch-").toFile()
        try {
            assertEquals(false, DitLoraRepository.isMasterSwitchEnabled(root))
            File(root, "myai_lora_selection.json").writeText("""{"__manager":{"enabled":true}}""")
            assertEquals(true, DitLoraRepository.isMasterSwitchEnabled(root))
            File(root, "myai_lora_selection.json").writeText("{not-json")
            var rejected = false
            try {
                DitLoraRepository.isMasterSwitchEnabled(root)
            } catch (_: java.io.IOException) {
                rejected = true
            }
            assertTrue("Malformed enabled-state file must not be treated as disabled", rejected)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun flux2KleinRealismLorasAreVisibleAndReceiveSafeImportDefaults() {
        val root = Files.createTempDirectory("myai-flux2-klein-realism-catalog-").toFile()
        try {
            val modelDir = File(root, "flux2_klein_9b").apply { mkdirs() }
            val sharedDir = File(root, "shared_loras").apply { mkdirs() }
            val repository = DitLoraRepository(modelDir, sharedDir)
            val filenames = listOf(
                DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE,
                DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE,
                "Flux2-klein-9B-base_HerbstPhoto_v4_Fidelity.safetensors",
                "Flux2-klein-9b-base_HerbstPhoto_v4_Texture.safetensors"
            )

            filenames.forEachIndexed { index, filename ->
                writeSafetensors(
                    File(sharedDir, filename),
                    listOf(TensorSpec("placeholder_$index", intArrayOf(64)))
                )
            }

            val listed = repository.list().associateBy { it.fileName }
            filenames.forEach { filename ->
                assertTrue("Klein 9B realism adapter must remain visible after import: $filename", listed.containsKey(filename))
                assertEquals(
                    "Curated realism files stay trial-only until native coverage is checked: $filename",
                    DitLoraCompatibilityStatus.EXPERIMENTAL,
                    listed.getValue(filename).compatibilityStatus
                )
                assertFalse("Import must never auto-enable a realism adapter: $filename", listed.getValue(filename).enabled)
            }
            val qwenRepository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                sharedDir
            )
            assertTrue(
                "FLUX.2 Klein realism adapters must not leak into Qwen library",
                qwenRepository.list().isEmpty()
            )

            assertEquals(
                0.8f,
                repository.suggestedStrengthForImport(DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE),
                0.0001f
            )
            assertEquals(
                0.5f,
                repository.suggestedStrengthForImport(DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE),
                0.0001f
            )
            assertEquals(
                0.73f,
                repository.suggestedStrengthForImport("Flux2-klein-9b-base_HerbstPhoto_v4_Texture.safetensors"),
                0.0001f
            )
        } finally {
            root.deleteRecursively()
        }
    }

    private fun adapter(file: File) {
        val stem = "transformer.transformer_blocks.0.attn.to_q"
        writeSafetensors(file, listOf(
            TensorSpec("$stem.lora_A.weight", intArrayOf(2, 64)),
            TensorSpec("$stem.lora_B.weight", intArrayOf(64, 2))))
    }

    @Test
    fun sharedFilesKeepIndependentSettingsAndDeletionRemovesAllCopies() {
        val root = Files.createTempDirectory("private-loras").toFile()
        try {
            val base = File(root, "qwen_image_2_1")
            val turbo = File(root, "qwen_image_2_1_turbo")
            val name = "style.safetensors"
            adapter(File(base, "loras/$name"))
            adapter(File(base, "loras/partial.safetensors.part"))
            val a = DitLoraRepository(base)
            val b = DitLoraRepository(turbo)
            assertTrue(b.quickList().isEmpty())
            assertEquals(name, a.quickList().single().fileName)
            adapter(File(turbo, "loras/$name"))
            b.save(b.list().map { it.copy(enabled = true, strength = 0.6f) })
            b.setUseLoraEnabled(true)
            assertFalse(a.isUseLoraEnabled())
            assertEquals(0.6f, DitLoraRepository(turbo).loadActive().single().strength, 0.001f)
            assertFalse(a.list().single().enabled)
            a.delete(name)
            assertTrue(a.list().isEmpty())
            assertTrue(DitLoraRepository(turbo).loadActive().isEmpty())
            assertFalse(File(turbo, "loras/$name").exists())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun sharedMigrationNeverAssignsByFirstModelOpenedOrRevivesDeletedFiles() {
        val root = Files.createTempDirectory("old-loras").toFile()
        try {
            val a = File(root, "qwen_image_2_1").apply { mkdirs() }
            val b = File(root, "qwen_image_2_1_turbo").apply { mkdirs() }
            val pool = File(root, "shared_dit_loras/adapters")
            adapter(File(pool, "style.safetensors"))
            adapter(File(pool, "other.safetensors"))
            for (model in listOf(a, b)) {
                File(model, "myai_lora_selection.json").writeText(JSONObject()
                    .put("style.safetensors", JSONObject().put("enabled", model == a))
                    .put("other.safetensors", JSONObject().put("enabled", false)).toString())
            }
            val turbo = DitLoraRepository(b)
            assertEquals(2, turbo.quickList().size)
            assertTrue(turbo.quickList().none { it.enabled })
            val base = DitLoraRepository(a)
            assertEquals("style.safetensors", base.quickList().single { it.enabled }.fileName)
            assertTrue(turbo.legacyCandidates().isEmpty())
            base.delete("style.safetensors")
            for (model in listOf(a, b)) {
                val remaining = DitLoraRepository(model).quickList().single()
                assertEquals("other.safetensors", remaining.fileName)
                assertFalse(remaining.enabled)
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun eightAdaptersReachPreflightWithOmniAndTurboAndNoNinthSlot() {
        val root = Files.createTempDirectory("eight-adapters").toFile()
        try {
            val model = File(root, "qwen_image_2_1")
            val repo = DitLoraRepository(model)
            val names = listOf(DitLoraIdentity.OMNI_V02_BASE, DitLoraIdentity.OMNI_V02_TURBO_8,
                DitLoraIdentity.F23G_FILE, "fusal-qwen-image-2.1-style-hires-exact-r56.safetensors",
                "fusal-qwen-image-2.1-v3-exact-r80.safetensors", "a.safetensors", "b.safetensors",
                "c.safetensors", "ninth.safetensors")
            names.forEach { adapter(File(model, "loras/$it")) }
            var state = repo.quickList()
            for (name in names.drop(1).dropLast(1)) {
                state = DitLoraIdentity.selection(model.name, state, state.single { it.fileName == name }, true)
            }
            assertEquals(8, state.count { it.enabled })
            assertTrue(runCatching {
                DitLoraIdentity.selection(model.name, state, state.single { it.fileName == names.last() }, true)
            }.exceptionOrNull() is IllegalArgumentException)
            repo.save(state)
            repo.setUseLoraEnabled(true)
            assertEquals(names.take(8).toSet(), repo.loadActive().map { it.fileName }.toSet())
            File(root, "shared_dit_loras/adapters/c.safetensors").writeBytes(ByteArray(512))
            val skipped = mutableListOf<String>()
            assertEquals(7, repo.loadActive { file, _ -> skipped.add(file) }.size)
            assertEquals(listOf("c.safetensors"), skipped)
            assertFalse(repo.quickList().any { it.fileName == "c.safetensors" })
            adapter(File(root, "shared_dit_loras/adapters/c.safetensors"))
            assertEquals(8, repo.list().count { it.enabled })
        } finally { root.deleteRecursively() }
    }

    @Test
    fun progressUsesOnlyRealStepsAndTurboMaskPreservesTheReferenceRoute() {
        val p = com.example.engine.SamplingProgress(expectedTotalSteps = 4)
        assertFalse(p.accept(0, 8))
        assertTrue(p.accept(1, 4))
        assertEquals(0.25f, p.fraction, 0f)
        assertFalse(p.accept(0, 4))
        assertFalse(p.accept(1, 4))
        assertFalse(p.accept(8, 4))
        assertTrue(p.accept(4, 4))
        assertTrue(p.fraction < 1f)
        val mask = com.example.modelcatalog.ModelTaskCapability.INPAINT_MASK
        assertTrue(com.example.engine.usesOutputMaskOnly("qwen21", mask, true))
        assertFalse(com.example.engine.usesOutputMaskOnly("qwen21", mask, false))
        assertTrue(com.example.engine.usesOutputMaskOnly("flux3klein", mask))
        assertFalse(com.example.engine.usesOutputMaskOnly("klein", mask))
    }

    @Test
    fun flux2KeepsSliderAndFlux3DoesNotBorrowItsFileOrCatalog() {
        val root = Files.createTempDirectory("klein-settings").toFile()
        try {
            val dir = File(root, "flux2_klein_9b")
            val name = "FLUX2_KLEIN_UNLOCKED_V2.safetensors"
            val repo = DitLoraRepository(dir)
            writeSafetensors(File(dir, "loras/$name"), listOf(
                TensorSpec("diffusion_model.double_blocks.0.img_attn.proj.lora_A.weight", intArrayOf(2,4096)),
                TensorSpec("diffusion_model.double_blocks.0.img_attn.proj.lora_B.weight", intArrayOf(4096,2))))
            val item = repo.quickList().single()
            assertEquals(0.7f, item.strength, 0.001f)
            repo.save(listOf(item.copy(strength = 0.9f)))
            assertEquals(0.9f, DitLoraRepository(dir).quickList().single().strength, 0.001f)
            val flux3 = File(root, "flux3_image_klein")
            val third = DitLoraRepository(flux3)
            assertTrue(third.quickList().isEmpty())
            adapter(File(flux3, "loras/$name"))
            adapter(File(flux3, "loras/tiny-london-v3.safetensors"))
            assertTrue(third.quickList().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun explicitInferenceMetadataWinsOverTrainingCountersOnImportedTurbo() {
        val root = Files.createTempDirectory("turbo-counts").toFile()
        try {
            val model = File(root, "flux3_image_klein")
            val meta = JSONObject().put("ss_steps", "8000").put("num_inference_steps", "6")
            writeSafetensors(File(model, "loras/import-turbo.safetensors"),
                listOf(TensorSpec("dummy", intArrayOf(128))), meta)
            val file = DitLoraRepository(model).quickList().single()
            assertEquals(6, file.turboStepCount)
            val recipe = com.example.engine.samplingForAdapters(model.name, 16, 1f, "euler",
                listOf(file.fileName), listOfNotNull(file.turboStepCount))
            assertEquals(6, recipe.steps)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun kreaCatalogAndCredentialsAreScopedToTheirSource() {
        val repo = DitLoraRepository(File(KreaLoras.MODEL))
        assertEquals(12, KreaLoras.entries.count { it.adult })
        assertEquals(3, KreaLoras.entries.count { !it.adult })
        assertEquals(15, KreaLoras.files.size)
        for (item in KreaLoras.entries) {
            assertTrue(item.sha256.matches(Regex("[a-f0-9]{64}")))
            assertTrue(DitLoraIdentity.isInstalled(item.file, listOf(item.file.replace(".safetensors", "_1.safetensors"))))
            for (source in listOfNotNull(item.url, item.mirror)) {
                val url = java.net.URL(source)
                val expected = if (url.host == "huggingface.co") "hf" else "civ"
                assertEquals(expected, repo.downloadToken(url, 0, "civ", "hf"))
                assertEquals(null, repo.downloadToken(url, 1, "civ", "hf"))
            }
        }
        assertEquals(null, repo.downloadToken(java.net.URL("https://huggingface.co.example.org"), 0, "civ", "hf"))
    }

    @Test
    fun kreaTextFusionBiasAndKroneckerFactorsRoundTrip() {
        val root = Files.createTempDirectory("krea").toFile()
        try {
            val dir = File(root, KreaLoras.MODEL)
            val repo = DitLoraRepository(dir)
            val refiner = "txtfusion.refiner_blocks.0.attn.wq"
            val layer = "txtfusion.layerwise_blocks.1.mlp.gate"
            writeSafetensors(File(dir, "dit.safetensors"), listOf("first", refiner, layer).map {
                TensorSpec("$it.weight", intArrayOf(6, 4))
            })
            val file = File(dir, "adapter.safetensors")
            val tensors = listOf(
                TensorSpec("diffusion_model.first.lora_down.weight", intArrayOf(2, 4)),
                TensorSpec("diffusion_model.first.lora_up.weight", intArrayOf(6, 2)),
                TensorSpec("diffusion_model.first.diff_b", intArrayOf(6)),
                TensorSpec("lora_unet_${refiner.replace('.', '_')}.lora_down.weight", intArrayOf(2, 4)),
                TensorSpec("lora_unet_${refiner.replace('.', '_')}.lora_up.weight", intArrayOf(6, 2)),
                TensorSpec("diffusion_model.$layer.alpha", intArrayOf()),
                TensorSpec("diffusion_model.$layer.lokr_w1", intArrayOf(2, 2)),
                TensorSpec("diffusion_model.$layer.lokr_w2", intArrayOf(3, 2))
            )
            val payload = writeSafetensors(file, tensors)
            repeat(2) { repo.validateSafetensorsLoraHeader(file) }
            val (header, bytes) = readSafetensors(file)
            assertArrayEquals(payload, bytes)
            assertTrue(header.has("lora.model.diffusion_model.first.bias.diff"))
            assertTrue(header.has("lora.model.diffusion_model.$layer.weight.lokr_w2"))
            assertTrue(header.has("lora.model.diffusion_model.$refiner.weight.lora_down"))
            for (invalid in listOf(tensors.dropLast(1), tensors.dropLast(1) +
                tensors.last().copy(shape = intArrayOf(4, 2)), tensors.map {
                    if (it.name.endsWith(".diff_b")) it.copy(shape = intArrayOf(5)) else it
                })) {
                writeSafetensors(file, invalid)
                assertTrue(runCatching { repo.validateSafetensorsLoraHeader(file) }.exceptionOrNull() is java.io.IOException)
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun qwenCatalogSeparatesTurboOnlyAndPreservesStrengthAcrossModels() {
        val root = Files.createTempDirectory("qwen-adapters").toFile()
        try {
            val entries = Qwen21Adapters.entries
            assertEquals(16, entries.count { it.adult })
            assertEquals(4, entries.count { !it.adult })
            assertEquals(20, entries.map { it.hash }.distinct().size)
            val shared = File(root, "shared")
            for (entry in entries) {
                assertTrue(entry.hash.matches(Regex("[a-f0-9]{64}")))
                val stem = "transformer_blocks.0.attn.to_q"
                writeSafetensors(File(shared, entry.file), listOf(
                    TensorSpec("$stem.lora_A.weight", intArrayOf(2, 4)),
                    TensorSpec("$stem.lora_B.weight", intArrayOf(6, 2))
                ))
            }
            val base = DitLoraRepository(File(root, "qwen_image_2_1"), shared)
            val turbo = DitLoraRepository(File(root, "qwen_image_2_1_turbo"), shared)
            assertEquals(17, base.list().size)
            assertEquals(20, turbo.list().size)
            assertTrue(turbo.list().none { it.enabled })
            assertTrue(DitLoraRepository(File(root, "krea_2_turbo"), shared).list().isEmpty())
            val name = entries.first().file
            base.save(base.list().map { if (it.fileName == name) it.copy(strength = 0.35f) else it })
            assertEquals(0.35f, base.list().single { it.fileName == name }.strength, 0.001f)
            assertEquals(entries.first().strength, turbo.list().single { it.fileName == name }.strength, 0.001f)
        } finally { root.deleteRecursively() }
    }

    @Test
    fun qwenEditOnlySelectionsSurviveTextRequestsAndUseTheirSavedWeight() {
        val root = Files.createTempDirectory("qwen-edit").toFile()
        try {
            val shared = File(root, "shared")
            val edits = Qwen21Adapters.entries.filter { it.editOnly }
            assertEquals(setOf(3349092, 3368467), edits.map { it.version }.toSet())
            val normal = Qwen21Adapters.entries.single { it.version == 3391366 }
            val stem = "transformer_blocks.0.attn.to_q"
            for (item in edits + normal) {
                writeSafetensors(File(shared, item.file), listOf(
                    TensorSpec("$stem.lora_A.default.weight", intArrayOf(2, 4)),
                    TensorSpec("$stem.lora_B.default.weight", intArrayOf(6, 2))
                ))
            }
            for (id in normal.targets) {
                val dir = File(root, id)
                writeSafetensors(File(dir, "dit.safetensors"), listOf(
                    TensorSpec("$stem._weight_qdata", intArrayOf(6, 4))
                ))
                val repo = DitLoraRepository(dir, shared)
                repo.save(repo.list().map { it.copy(enabled = true, strength = 0.45f) })
                repo.setUseLoraEnabled(true)
                val skipped = mutableSetOf<String>()
                val text = repo.loadActiveForRequest(false) { name, _ -> skipped.add(name) }
                assertEquals(normal.file, text.single().fileName)
                assertEquals(edits.map { it.file }.toSet(), skipped)
                repeat(2) {
                    val withImage = repo.loadActiveForRequest(true)
                    assertEquals(3, withImage.size)
                    assertTrue(withImage.all { it.strength == 0.45f })
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test
    fun qwenCatalogChecksBothAxesForFusedAndSplitMlp() {
        val root = Files.createTempDirectory("qwen-shapes").toFile()
        try {
            for (fused in listOf(true, false)) {
                val dir = File(root, if (fused) "qwen_image_2_1" else "qwen_image_2_1_turbo")
                val repo = DitLoraRepository(dir)
                val mlp = "transformer_blocks.0.img_mlp"
                val names = if (fused) listOf("gate_up") else listOf("gate_layer", "proj")
                writeSafetensors(File(dir, "dit.safetensors"), names.map {
                    TensorSpec("$mlp.$it._weight_qdata", intArrayOf(if (fused) 12 else 6, 4))
                })
                val file = File(dir, Qwen21Adapters.entries.first().file)
                val module = if (fused) "$mlp.gate_layer" else "$mlp.gate_up"
                val rows = if (fused) 6 else 12
                for ((outSize, inSize) in listOf(rows to 5, (rows + 1) to 4, rows to 4)) {
                    writeSafetensors(file, listOf(
                        TensorSpec("$module.lora_A.default.weight", intArrayOf(2, inSize)),
                        TensorSpec("$module.lora_B.default.weight", intArrayOf(outSize, 2))
                    ))
                    val error = runCatching { repo.validateSafetensorsLoraHeader(file) }.exceptionOrNull()
                    if (outSize != rows || inSize != 4) {
                        assertTrue(error is java.io.IOException)
                        continue
                    }
                    assertEquals(null, error)
                    if (!fused) {
                        val (header, bytes) = readSafetensors(file)
                        val prefix = "lora.model.diffusion_model.$mlp."
                        assertFalse(header.has(prefix + "gate_up.weight.lora_up"))
                        fun factor(key: String): ByteArray {
                            val offsets = header.getJSONObject(prefix + key).getJSONArray("data_offsets")
                            return bytes.copyOfRange(offsets.getInt(0), offsets.getInt(1))
                        }
                        val gateDown = factor("gate_layer.weight.lora_down")
                        assertArrayEquals(gateDown, factor("proj.weight.lora_down"))
                        val combined = factor("gate_layer.weight.lora_up") + factor("proj.weight.lora_up")
                        assertArrayEquals(bytes.copyOfRange(gateDown.size, gateDown.size + 96), combined)
                        val firstPass = file.readBytes()
                        repo.validateSafetensorsLoraHeader(file)
                        assertArrayEquals(firstPass, file.readBytes())
                    }
                }
            }
        } finally { root.deleteRecursively() }
    }

    private data class TensorSpec(val name: String, val shape: IntArray)

    private fun writeSafetensors(
        file: File,
        tensors: List<TensorSpec>,
        metadata: JSONObject? = null
    ): ByteArray {
        val header = JSONObject()
        metadata?.let { header.put("__metadata__", it) }
        var offset = 0L
        tensors.forEach { spec ->
            val elements = spec.shape.fold(1L) { total, dim -> total * dim }
            val byteCount = elements * 4L
            header.put(
                spec.name,
                JSONObject()
                    .put("dtype", "F32")
                    .put("shape", JSONArray(spec.shape.toList()))
                    .put("data_offsets", JSONArray().put(offset).put(offset + byteCount))
            )
            offset += byteCount
        }
        val payload = ByteArray(offset.toInt()) { index -> (index * 13).toByte() }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { output ->
            output.write(
                ByteBuffer.allocate(8)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putLong(paddedHeader.size.toLong())
                    .array()
            )
            output.write(paddedHeader)
            output.write(payload)
        }
        return payload
    }

    private fun readSafetensors(file: File): Pair<JSONObject, ByteArray> {
        FileInputStream(file).use { input ->
            val prefix = ByteArray(8)
            input.readFully(prefix)
            val headerLength = ByteBuffer.wrap(prefix)
                .order(ByteOrder.LITTLE_ENDIAN).long
            val headerBytes = ByteArray(headerLength.toInt())
            input.readFully(headerBytes)
            val payload = input.readBytes()
            return JSONObject(String(headerBytes, StandardCharsets.UTF_8)) to payload
        }
    }

    private fun tensorKeys(header: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val keys = header.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key != "__metadata__") result += key
        }
        return result
    }

    private fun FileInputStream.readFully(target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = read(target, offset, target.size - offset)
            if (count < 0) throw IllegalStateException("Unexpected EOF in test Safetensors file")
            offset += count
        }
    }
}
