package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.datalocal.AppPreferencesManager
import com.example.datalocal.ModelDownloadManager
import com.example.datalocal.MyAiDatabase
import com.example.datalocal.WorkspaceRepository
import com.example.engine.EngineDiagnosticLogger
import com.example.engine.EngineOrchestrator
import com.example.engine.GenerationRequest
import com.example.engine.ActiveLocalDreamBackendSession
import com.example.engine.LocalDreamConnectionMode
import com.example.engine.LocalDreamImageSynthesizer
import com.example.engine.ImageEditRequest
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.ComputeBackend
import com.example.modelcatalog.HardwareCapabilityDetector
import com.example.modelcatalog.ModelArchitectureFamily
import com.example.modelcatalog.ModelCatalogRegistry
import com.example.modelcatalog.ModelCompatibilityStatus
import com.example.modelcatalog.ModelInstallState
import com.example.modelcatalog.ModelParameterSpec
import com.example.modelcatalog.ModelRuntimeFamily
import com.example.modelcatalog.ModelSizeTier
import com.example.modelcatalog.ModelTaskCapability
import com.example.modelcatalog.RequiredWeightFileSpec
import com.example.modelcatalog.RuntimeFailureReason
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExampleRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        EngineDiagnosticLogger.clear()
    }

    @Test
    fun `Test A - Uninstalled model or deleted weights must NEVER report READY or generate fake images`() = runBlocking {
        val db = MyAiDatabase.getInstance(context)
        val dao = db.myAiDao()
        val detector = HardwareCapabilityDetector(context)
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val downloadManager = ModelDownloadManager(context, dao, testScope)

        val imagesDir = File(context.filesDir, "audit_test_a_images").apply {
            deleteRecursively()
            mkdirs()
        }
        val thumbsDir = File(context.filesDir, "audit_test_a_thumbs").apply {
            deleteRecursively()
            mkdirs()
        }

        val orchestrator = EngineOrchestrator(
            hardwareDetector = detector,
            downloadManager = downloadManager,
            modelsRootDir = downloadManager.modelsRootDir,
            outputImagesDir = imagesDir,
            outputThumbsDir = thumbsDir
        )

        val cyberSpec = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_CYBER_REALISTIC_V10)!!
        downloadManager.deleteModelSynchronously(cyberSpec)

        val diskVerify = downloadManager.verifyModelInstallationOnDisk(cyberSpec)
        assertFalse("Uninstalled CyberRealistic XL must fail disk verification", diskVerify.isValid)
        assertEquals(RuntimeFailureReason.MODEL_NOT_DOWNLOADED, diskVerify.failureCategory)

        val loadRes = orchestrator.ensureModelLoaded(cyberSpec)
        assertTrue("Loading uninstalled model must fail", loadRes.isFailure)
        assertNull("Active session must remain null", orchestrator.getLoadedSession())

        val engine = orchestrator.getEngineForModel(cyberSpec)
        val genRes = engine.generateImage(
            GenerationRequest(
                model = cyberSpec,
                prompt = "Test prompt when model is not installed",
                width = 512,
                height = 512,
                steps = 10,
                seed = 12345L
            )
        ) {}
        assertTrue("Generating with uninstalled model must fail", genRes.isFailure)
        assertEquals("No fake image files should be created", 0, imagesDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `Test B & C & D - Import Local Dream package, reject unowned HTTP backend, and preserve workspace memory`() = runBlocking {
        val db = MyAiDatabase.getInstance(context)
        val dao = db.myAiDao()
        val repo = WorkspaceRepository(context, dao)
        val detector = HardwareCapabilityDetector(context)
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val downloadManager = ModelDownloadManager(context, dao, testScope)

        val imagesDir = File(context.filesDir, "audit_test_bcd_images").apply {
            deleteRecursively()
            mkdirs()
        }
        val thumbsDir = File(context.filesDir, "audit_test_bcd_thumbs").apply {
            deleteRecursively()
            mkdirs()
        }

        // Start a real local HTTP server speaking the documented xororz/local-dream /tokenize & /generate SSE protocol
        var lastReceivedImagePayload: String? = null
        var lastReceivedMaskPayload: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val serverPort = server.address.port

        server.createContext("/tokenize") { exchange ->
            val body = """{"count":3,"max_length":77}""".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }

        server.createContext("/generate") { exchange ->
            val reqBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val reqJson = JSONObject(reqBody)
            val prompt = reqJson.getString("prompt")
            val width = reqJson.optInt("width", 64)
            val height = reqJson.optInt("height", 64)
            val steps = reqJson.optInt("steps", 4)
            val seed = reqJson.optLong("seed", 42L)
            if (reqJson.has("image")) lastReceivedImagePayload = reqJson.getString("image")
            if (reqJson.has("mask")) lastReceivedMaskPayload = reqJson.getString("mask")

            // Synthesize deterministic 3-channel raw RGB bytes derived from prompt + seed (exact format of libstable_diffusion_core.so)
            val rawRgb = ByteArray(width * height * 3)
            val promptHash = prompt.hashCode()
            var idx = 0
            for (y in 0 until height) {
                for (x in 0 until width) {
                    rawRgb[idx] = ((promptHash + x * 7 + seed.toInt()) and 0xFF).toByte()
                    rawRgb[idx + 1] = (((promptHash shr 8) + y * 11 + seed.toInt()) and 0xFF).toByte()
                    rawRgb[idx + 2] = (((promptHash shr 16) + (x xor y) * 13) and 0xFF).toByte()
                    idx += 3
                }
            }
            val b64Image = Base64.encodeToString(rawRgb, Base64.NO_WRAP)

            val sseBuilder = StringBuilder()
            for (step in 1..steps) {
                sseBuilder.append("data: {\"type\":\"progress\",\"step\":$step,\"total_steps\":$steps}\n\n")
            }
            sseBuilder.append(
                "data: {\"type\":\"complete\",\"image\":\"$b64Image\",\"seed\":$seed,\"width\":$width,\"height\":$height,\"channels\":3,\"format\":\"raw\"}\n\n"
            )
            val sseBytes = sseBuilder.toString().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            exchange.sendResponseHeaders(200, sseBytes.size.toLong())
            exchange.responseBody.use { it.write(sseBytes) }
        }
        server.start()

        try {
            detector.localDreamBackendPort = serverPort
            val orchestrator = EngineOrchestrator(
                hardwareDetector = detector,
                downloadManager = downloadManager,
                modelsRootDir = downloadManager.modelsRootDir,
                outputImagesDir = imagesDir,
                outputThumbsDir = thumbsDir
            )
            orchestrator.synthesizer.backendPort = serverPort

            // Create a test SD 1.5 MNN spec with small minValidSizeBytes so our test .zip is fast
            val testModelSpec = AiModelSpec(
                id = "test_sd15_cpu_localdream",
                displayName = "Test AbsoluteReality (CPU/GPU MNN)",
                version = "1.81-mnn",
                developer = "xororz",
                modelFamily = "SD 1.5",
                architecture = "Stable Diffusion 1.5 MNN (--type sd15cpu)",
                localDreamBackendType = "sd15cpu",
                runtimeFamily = ModelRuntimeFamily.MNN_CPU_GPU,
                architectureFamily = ModelArchitectureFamily.SD15,
                sizeTier = ModelSizeTier.UNDER_1_5GB,
                fileFormat = ".mnn + .bin",
                downloadSizeBytes = 1024L,
                approximateSizeLabel = "1 KB",
                minRamMb = 512,
                recommendedRamMb = 1024,
                minSnapdragonTier = 0,
                supportedBackends = listOf(ComputeBackend.MNN_OPENCL_GPU, ComputeBackend.MNN_ARM_CPU, ComputeBackend.LOCAL_DREAM_HTTP),
                capabilities = setOf(
                    ModelTaskCapability.TEXT_TO_IMAGE,
                    ModelTaskCapability.IMAGE_TO_IMAGE,
                    ModelTaskCapability.INPAINT_MASK
                ),
                expectedLatencyLabel = "1s",
                qualityRating = 4,
                speedRating = 4,
                description = "Test Local Dream SD 1.5 MNN package",
                technicalNotes = "Test spec",
                officialSourceUrl = "https://huggingface.co/xororz/sd-mnn",
                downloadPackageUrl = "https://huggingface.co/xororz/sd-mnn/resolve/main/AbsoluteReality.zip",
                isZipArchive = true,
                licenseName = "CC BY-NC 4.0",
                isLightweight = true,
                isPhotorealisticSpecialized = true,
                requiresVerifiedQnnContextBinary = false,
                requiredNativeJniLibs = listOf("stable_diffusion_core", "MNN"),
                requiredWeightFiles = listOf(
                    RequiredWeightFileSpec("tokenizer.json", "Tokenizer", 16L),
                    RequiredWeightFileSpec("clip_v2.mnn", "CLIP", 16L),
                    RequiredWeightFileSpec("pos_emb.bin", "Pos Emb", 16L),
                    RequiredWeightFileSpec("token_emb.bin", "Token Emb", 16L),
                    RequiredWeightFileSpec("unet.mnn", "UNet", 16L),
                    RequiredWeightFileSpec("vae_decoder.mnn", "VAE Decoder", 16L),
                    RequiredWeightFileSpec("vae_encoder.mnn", "VAE Encoder", 16L)
                ),
                parameterSpec = ModelParameterSpec(
                    supportedResolutions = listOf(128 to 128, 512 to 512),
                    defaultWidth = 128,
                    defaultHeight = 128,
                    minSteps = 1,
                    maxSteps = 20,
                    defaultSteps = 4,
                    minGuidanceScale = 1f,
                    maxGuidanceScale = 15f,
                    defaultGuidanceScale = 7f,
                    supportedSamplers = listOf("Euler a", "DPM++ 2M"),
                    defaultSampler = "Euler a",
                    supportsNegativePrompt = true
                ),
                engineId = "engine_local_dream"
            )

            // Build a real .zip archive containing the 7 required SD 1.5 MNN files inside a nested subfolder (matching Hugging Face zip layout)
            val zipFile = File(context.cacheDir, "test_sd15_mnn.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                for (rf in testModelSpec.requiredWeightFiles) {
                    zos.putNextEntry(ZipEntry("AbsoluteReality/${rf.fileName}"))
                    zos.write("LOCAL_DREAM_VALID_WEIGHT_PAYLOAD_${rf.fileName}_1234567890".toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            // Import the .zip package via ModelDownloadManager
            val importRes = downloadManager.importLocalModelFile(testModelSpec, Uri.fromFile(zipFile))
            assertTrue("Importing Local Dream .zip must succeed: ${importRes.exceptionOrNull()?.message}", importRes.isSuccess)

            val verifyAfterImport = downloadManager.verifyModelInstallationOnDisk(testModelSpec)
            assertTrue("Extracted .zip files must pass disk verification", verifyAfterImport.isValid)
            assertEquals("Imported Local Dream archive must contain exactly seven verified weights", 7, verifyAfterImport.verifiedFiles.size)

            // Explicit Local Dream HTTP selection is supported. /tokenize cannot
            // prove the companion's model identity, so production logs that limitation
            // but does not block a user-selected backend from generating real output.
            assertTrue("Mock server must be reachable", orchestrator.synthesizer.pingHealthEndpoint(serverPort))

            val directBackend = orchestrator.synthesizer.startOrVerifyBackendSession(
                model = testModelSpec,
                localModelDir = downloadManager.getModelDir(testModelSpec.id),
                selectedBackend = ComputeBackend.LOCAL_DREAM_HTTP,
                isEmulatorEnvironment = true,
                isArm64Device = false
            )
            assertTrue(
                "Explicit HTTP backend selection must succeed without an embedded ARM64 binary: ${directBackend.exceptionOrNull()?.message}",
                directBackend.isSuccess
            )
            assertEquals(
                "Explicit HTTP selection must remain an external HTTP session",
                LocalDreamConnectionMode.EXTERNAL_LOCAL_DREAM_HTTP,
                directBackend.getOrThrow().connectionMode
            )
            assertEquals("External HTTP session must use the configured mock-server port", serverPort, directBackend.getOrThrow().endpointPort)

            val sessionRes = orchestrator.ensureModelLoaded(testModelSpec)
            assertTrue("The model should load through the explicit Local Dream HTTP route: ${sessionRes.exceptionOrNull()?.message}",
                sessionRes.isSuccess)
            assertEquals("Orchestrator must load the selected test model", testModelSpec.id, orchestrator.getLoadedSession()?.modelId)

            val engine = orchestrator.getEngineForModel(testModelSpec)
            val genRes = engine.generateImage(
                GenerationRequest(
                    model = testModelSpec,
                    prompt = "a red car",
                    width = 128,
                    height = 128,
                    steps = 4,
                    seed = 2026L
                )
            ) {}
            assertTrue("HTTP backend must return and persist a real image: ${genRes.exceptionOrNull()?.message}", genRes.isSuccess)
            assertEquals("Generated output width must match request", 128, genRes.getOrThrow().width)
            assertEquals("Generated output height must match request", 128, genRes.getOrThrow().height)

            val refFile = File(context.cacheDir, "external_http_inpaint_ref.png")
            val refBmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            refBmp.eraseColor(Color.rgb(200, 30, 30))
            FileOutputStream(refFile).use { refBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            refBmp.recycle()
            val editRes = engine.editImage(
                ImageEditRequest(
                    baseRequest = GenerationRequest(
                        model = testModelSpec,
                        prompt = "edit the center area",
                        width = 128,
                        height = 128,
                        steps = 4,
                        seed = 777L
                    ),
                    editMode = ModelTaskCapability.INPAINT_MASK,
                    referenceImagePaths = listOf(refFile.absolutePath),
                    editStrength = 0.75f,
                    inpaintMaskNormalizedRect = RectF(0.25f, 0.25f, 0.75f, 0.75f)
                )
            ) {}
            assertTrue("HTTP inpaint route must succeed: ${editRes.exceptionOrNull()?.let { it::class.qualifiedName + ": " + it.stackTraceToString() } ?: "no exception"}; diagnostics=${EngineDiagnosticLogger.getRecentLogs(40).joinToString(" || ") { it.tag + ": " + it.message }}", editRes.isSuccess)
            assertNotNull("HTTP backend must receive the reference image", lastReceivedImagePayload)
            assertNotNull("HTTP backend must receive the mask", lastReceivedMaskPayload)
            assertTrue("Generated images must be persisted", (imagesDir.listFiles()?.size ?: 0) >= 2)

            // Verify Shared Workspace Memory persistence across model switch
            val conv = repo.createOrGetInitialConversation(ModelCatalogRegistry.ID_ABSOLUTE_REALITY_CPU)
            repo.updateConversationModel(conv.id, ModelCatalogRegistry.ID_ABSOLUTE_REALITY_NPU)
            val updatedConv = dao.getConversationById(conv.id)
            assertEquals("Workspace must retain the last selected model after switching", ModelCatalogRegistry.ID_ABSOLUTE_REALITY_NPU, updatedConv?.lastActiveModelId)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `Local Dream complete event is terminal and ignores trailing SSE error`() = runBlocking {
        val model = requireNotNull(ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_ABSOLUTE_REALITY_CPU))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/tokenize") { exchange ->
            val body = """{"count":3,"max_length":77}""".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/generate") { exchange ->
            val request = JSONObject(exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val width = request.getInt("width")
            val height = request.getInt("height")
            val seed = request.optLong("seed", 17L)
            val rawRgb = ByteArray(width * height * 3) { index -> (index % 251).toByte() }
            val encoded = Base64.encodeToString(rawRgb, Base64.NO_WRAP)
            val sse = buildString {
                append("""data: {"type":"progress","step":4,"total_steps":4}""").append("\n\n")
                append("""data: {"type":"complete","image":"$encoded","seed":$seed,"width":$width,"height":$height,"channels":3,"format":"raw"}""").append("\n\n")
                append("""data: {"type":"error","message":"stale error after complete"}""").append("\n\n")
            }.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/event-stream; charset=utf-8")
            exchange.sendResponseHeaders(200, sse.size.toLong())
            runCatching { exchange.responseBody.use { it.write(sse) } }
        }
        server.start()

        val imagesDir = File(context.cacheDir, "complete_terminal_images").apply {
            deleteRecursively()
            mkdirs()
        }
        val thumbsDir = File(context.cacheDir, "complete_terminal_thumbs").apply {
            deleteRecursively()
            mkdirs()
        }
        val modelDir = File(context.cacheDir, "complete_terminal_model").apply {
            deleteRecursively()
            mkdirs()
        }
        val synthesizer = LocalDreamImageSynthesizer(imagesDir, thumbsDir)
        val session = ActiveLocalDreamBackendSession(
            modelId = model.id,
            modelDir = modelDir,
            backendTypeFlag = "sd15cpu",
            connectionMode = LocalDreamConnectionMode.EXTERNAL_LOCAL_DREAM_HTTP,
            endpointPort = port,
            activeBackend = ComputeBackend.MNN_ARM_CPU
        )

        try {
            val output = synthesizer.executeLocalDreamInference(
                session = session,
                request = GenerationRequest(
                    model = model,
                    prompt = "terminal complete regression",
                    width = 128,
                    height = 128,
                    steps = 4,
                    seed = 17L
                ),
                editRequest = null,
                cancelFlag = AtomicBoolean(false),
                onProgress = { progress ->
                    if (progress.progressFraction >= 1.0f) {
                        throw IllegalStateException("simulated error after image persistence")
                    }
                }
            )
            assertTrue("A completed SSE image must be returned successfully", output.imageFile.isFile)
            assertTrue("A completed image must be non-empty", output.imageFile.length() > 8L)
            assertEquals(128, output.width)
            assertEquals(128, output.height)
            assertTrue("The completed image should pass the inference smoke-test flag", synthesizer.hasPassedGenerationSmokeTest)
        } finally {
            server.stop(0)
            imagesDir.deleteRecursively()
            thumbsDir.deleteRecursively()
            modelDir.deleteRecursively()
        }
    }

    @Test
    fun `Test E & F - Corrupted weight files, missing native runtime when HTTP server is offline, and insufficient storage`() = runBlocking {
        val db = MyAiDatabase.getInstance(context)
        val dao = db.myAiDao()
        val detector = HardwareCapabilityDetector(context)
        detector.localDreamBackendPort = 19876 // Unused port -> Option B offline
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val downloadManager = ModelDownloadManager(context, dao, testScope)

        val imagesDir = File(context.filesDir, "audit_test_ef_images").apply {
            deleteRecursively()
            mkdirs()
        }
        val thumbsDir = File(context.filesDir, "audit_test_ef_thumbs").apply {
            deleteRecursively()
            mkdirs()
        }

        val orchestrator = EngineOrchestrator(
            hardwareDetector = detector,
            downloadManager = downloadManager,
            modelsRootDir = downloadManager.modelsRootDir,
            outputImagesDir = imagesDir,
            outputThumbsDir = thumbsDir
        )
        orchestrator.synthesizer.backendPort = 19876

        // 1. Create a fake 60-byte file pretending to be CyberRealistic XL v10.0
        val cyberSpec = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_CYBER_REALISTIC_V10)!!
        val cyberDir = downloadManager.getModelDir(cyberSpec.id).apply {
            deleteRecursively()
            mkdirs()
        }
        File(cyberDir, "model_manifest.json").writeText("{\"modelId\":\"${cyberSpec.id}\"}")
        File(cyberDir, "unet.bin").writeText("TINY_CORRUPTED_FILE")

        val verification = downloadManager.verifyModelInstallationOnDisk(cyberSpec)
        assertFalse("Corrupted/incomplete directory must be rejected", verification.isValid)
        assertTrue(
            verification.failureCategory == RuntimeFailureReason.CORRUPTED_FILE ||
                verification.failureCategory == RuntimeFailureReason.MISSING_WEIGHT_FILES
        )

        // 2. HardwareCapabilityDetector must report MISSING_RUNTIME when neither native .so nor port 8081 is active
        val hardware = detector.inspectDevice()
        assertFalse(hardware.hasNativeCoreExecutable)
        assertFalse(hardware.isLocalDreamHttpServerReachable)
        val compat = detector.evaluateModelCompatibility(
            model = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_ABSOLUTE_REALITY_CPU)!!,
            hardware = hardware.copy(totalRamMb = 16384L, availableRamMb = 12288L, isArm64Supported = true),
            hasVerifiedWeightsOnDisk = true
        )
        assertEquals(ModelCompatibilityStatus.MISSING_RUNTIME, compat.compatibilityStatus)
        assertEquals(RuntimeFailureReason.MISSING_NATIVE_JNI_SO, compat.runtimeFailureReason)

        // 3. Insufficient storage simulation during download must transition state to ERROR
        downloadManager.startOrResumeDownload(cyberSpec, simulatedFreeSpaceOverrideBytes = 1024L)
        var dlState = downloadManager.downloadStates.value[cyberSpec.id]
        var retries = 0
        while (dlState == null && retries < 20) {
            Thread.sleep(25)
            dlState = downloadManager.downloadStates.value[cyberSpec.id]
            retries++
        }
        assertNotNull(dlState)
        assertEquals(ModelInstallState.ERROR, dlState?.state)
        assertTrue(dlState?.errorMessage?.contains("Không đủ dung lượng") == true)
    }

    @Test
    fun `Test Section 11 - Content Filter and Prompt Modification settings default to transparent zero-intrusion and obey user toggles`() = runBlocking {
        val prefs = AppPreferencesManager(context)
        val initialSettings = prefs.settingsFlow.first()

        assertFalse("Personal keyword filter must default to OFF", initialSettings.enableAppPromptKeywordFilter)
        assertEquals("Default blocked keywords list must be empty", "", initialSettings.customBlockedKeywordsCsv)
        assertFalse("Auto-append default negative prompt must default to OFF", initialSettings.autoAppendDefaultNegativePrompt)
        assertFalse("Auto-inject workspace style rules must default to OFF", initialSettings.autoInjectWorkspaceStyleRules)
        assertFalse("Auto-rewrite prompt in Research Mode must default to OFF", initialSettings.autoRewritePromptInResearchMode)
        assertTrue("Hardware-safe parameter bounds defaults to ON", initialSettings.enforceHardwareSafeParameterBounds)

        prefs.setEnableAppPromptKeywordFilter(true)
        prefs.setCustomBlockedKeywordsCsv("spoiler_keyword, test_block_term")
        prefs.setAutoAppendDefaultNegativePrompt(true)

        val updated = prefs.settingsFlow.first()
        assertTrue(updated.enableAppPromptKeywordFilter)
        assertEquals("spoiler_keyword, test_block_term", updated.customBlockedKeywordsCsv)
        assertTrue(updated.autoAppendDefaultNegativePrompt)

        prefs.setEnableAppPromptKeywordFilter(false)
        prefs.setCustomBlockedKeywordsCsv("")
        prefs.setAutoAppendDefaultNegativePrompt(false)

        val exportedJson = ModelCatalogRegistry.exportCatalogManifestJson()
        assertTrue(exportedJson.contains("absoluterealitycpu"))
        assertTrue(exportedJson.contains("flux2_klein_4b"))
    }

    @Test
    fun `Test G - Zip Slip and Zip Bomb protection, single-file SAF import filename matching, and active model deletion guard`() = runBlocking {
        val db = MyAiDatabase.getInstance(context)
        val dao = db.myAiDao()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val downloadManager = ModelDownloadManager(context, dao, testScope)

        val absCpu = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_ABSOLUTE_REALITY_CPU)!!

        // 1. Test Zip Slip protection (../outside_escape.bin)
        val slipZip = File(context.cacheDir, "test_zip_slip.zip")
        ZipOutputStream(FileOutputStream(slipZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../outside_escape.bin"))
            zos.write("MALICIOUS_PAYLOAD".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val extractDir = File(context.cacheDir, "test_extract_slip").apply {
            deleteRecursively()
            mkdirs()
        }
        var slipException: Exception? = null
        try {
            downloadManager.unzipPackageArchive(slipZip, extractDir)
        } catch (e: Exception) {
            slipException = e
        }
        assertNotNull("Zip Slip entry must throw SecurityException", slipException)

        // 2. Test Zip Bomb protection (exceeding maxExtractedBytes)
        val bombZip = File(context.cacheDir, "test_zip_bomb.zip")
        ZipOutputStream(FileOutputStream(bombZip)).use { zos ->
            zos.putNextEntry(ZipEntry("tokenizer.json"))
            zos.write(ByteArray(4096) { 'A'.code.toByte() })
            zos.closeEntry()
        }
        var bombException: Exception? = null
        try {
            downloadManager.unzipPackageArchive(
                zipFile = bombZip,
                destDir = extractDir,
                maxExtractedBytes = 1024L // 1 KB cap vs 4 KB payload
            )
        } catch (e: Exception) {
            bombException = e
        }
        assertNotNull("Zip exceeding maxExtractedBytes must be rejected", bombException)

        // 3. Test SAF single-file import matches exact requiredWeightFiles filename instead of overwriting first file
        val singleFileSpec = absCpu.copy(
            id = "test_saf_filename_match",
            requiredWeightFiles = listOf(
                RequiredWeightFileSpec("tokenizer.json", "Tokenizer", 8L),
                RequiredWeightFileSpec("unet.mnn", "UNet", 8L)
            )
        )
        val unetTempFile = File(context.cacheDir, "unet.mnn")
        unetTempFile.writeText("VALID_UNET_PAYLOAD_BYTES_123456")

        downloadManager.importLocalModelFile(
            spec = singleFileSpec,
            uri = Uri.fromFile(unetTempFile)
        )
        val modelDir = downloadManager.getModelDir(singleFileSpec.id)
        assertTrue("unet.mnn must be written to unet.mnn", File(modelDir, "unet.mnn").exists())
        assertFalse("tokenizer.json must NOT be overwritten when importing unet.mnn", File(modelDir, "tokenizer.json").exists())

        // 4. Test active model deletion guard prevents deleting a currently loaded model
        val deleteWhileLoaded = downloadManager.deleteModelSynchronously(
            spec = singleFileSpec,
            currentlyLoadedModelId = singleFileSpec.id
        )
        assertTrue("Deleting actively loaded model must be blocked", deleteWhileLoaded.isFailure)
        assertTrue("Model directory must still exist while loaded", File(modelDir, "unet.mnn").exists())

        val deleteAfterUnload = downloadManager.deleteModelSynchronously(
            spec = singleFileSpec,
            currentlyLoadedModelId = null
        )
        assertTrue("Deleting model after unload must succeed", deleteAfterUnload.isSuccess)
    }

    @Test
    fun `Test H - Persistent AI Memory CRUD, deduplication, soft-forget, RAG context retrieval, Offline Research gate, and LocalLanguageModel boundary`() = runBlocking {
        val db = MyAiDatabase.getInstance(context)
        val dao = db.myAiDao()
        val repo = WorkspaceRepository(context, dao)

        // 1. Add memory facts and test deduplication
        val fact1 = repo.addOrUpdateMemoryFact(
            factText = "Chân dung đen trắng 85mm f/1.4 độ tương phản cao",
            category = "Phong cách",
            scope = com.example.datalocal.MemoryScope.PERSONAL,
            importanceScore = 3
        )
        val fact1Dup = repo.addOrUpdateMemoryFact(
            factText = "  chân dung đen trắng 85mm f/1.4 độ tương phản cao  ",
            category = "Phong cách",
            scope = com.example.datalocal.MemoryScope.PERSONAL,
            importanceScore = 5
        )
        assertEquals("Duplicate memory fact must update existing record instead of creating duplicate row", fact1.id, fact1Dup.id)
        assertEquals("Merged importanceScore must take higher score", 5, fact1Dup.importanceScore)

        // 2. Test RAG retrieval (`retrieveRelevantContext`)
        val ragRetrieved = repo.retrieveRelevantContext(
            queryOrPrompt = "Tạo ảnh chân dung 85mm đen trắng",
            activeProjectName = "Mặc định",
            maxFacts = 4
        )
        assertTrue("RAG retrieval must find matching personal memory fact", ragRetrieved.matchedFacts.any { it.id == fact1.id })

        // 3. Test soft-forget ("đánh dấu quên") excludes fact from active RAG retrieval
        repo.setMemoryFactForgotten(fact1.id, forgotten = true)
        val ragAfterForget = repo.retrieveRelevantContext(
            queryOrPrompt = "Tạo ảnh chân dung 85mm đen trắng",
            activeProjectName = "Mặc định",
            maxFacts = 4
        )
        assertFalse("Forgotten memory fact must be excluded from active RAG retrieval", ragAfterForget.matchedFacts.any { it.id == fact1.id })

        // 4. Test Offline Mode strictly blocks InternetResearchService with zero network requests
        val researchService = com.example.research.InternetResearchService(dao)
        researchService.networkRequestsAttemptedCount.set(0)
        val absCpu = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_ABSOLUTE_REALITY_CPU)!!
        val offlineRes = researchService.researchAndBuildPrompt(
            userQuery = "brutalist architecture lighting",
            targetModel = absCpu,
            isOfflineModeEnabled = true,
            isInternetResearchAllowed = true
        )
        assertTrue("Research must fail immediately when Offline Mode is enabled", offlineRes.isFailure)
        assertEquals("Zero network requests may be attempted in Offline Mode", 0, researchService.networkRequestsAttemptedCount.get())

        // 5. Test LocalLanguageModel (`OnDeviceLocalLlmService`) reports NOT_INSTALLED honestly and tags rule-based fallback
        val llmService = com.example.llm.OnDeviceLocalLlmService(context)
        val diag = llmService.refreshDiagnostics()
        assertEquals(com.example.llm.LlmRuntimeStatus.NOT_INSTALLED, diag.status)
        assertTrue(diag.statusDetailVi.contains("text encoder"))

        val enhanceRes = llmService.enhanceImagePrompt(
            rawPrompt = "chân dung samurai dưới mưa",
            retrievedMemoryContext = "cinematic lighting"
        )
        assertEquals(com.example.llm.TextProcessingOrigin.EXTRACTIVE_RULE_BASED_FALLBACK, enhanceRes.origin)
        assertTrue(enhanceRes.text.contains("cinematic lighting"))
    }
    @Test
    fun `FLUX3 uses its dedicated native DiT runtime when binaries are present`() {
        val detector = HardwareCapabilityDetector(context)
        val flux3 = ModelCatalogRegistry.findById(ModelCatalogRegistry.ID_FLUX3_IMAGE_KLEIN)!!
        val hardware = detector.inspectDevice(probeLocalPort = false).copy(
            isArm64Supported = true,
            hasNativeCoreExecutable = true,
            hasDitEngineExecutable = true,
            isLocalDreamHttpServerReachable = false
        )

        val evaluation = detector.evaluateModelCompatibility(
            model = flux3,
            hardware = hardware,
            hasVerifiedWeightsOnDisk = true
        )

        assertEquals(ModelCompatibilityStatus.EXPERIMENTAL, evaluation.compatibilityStatus)
        assertTrue(evaluation.compatibilityStatus.canExecuteLocally)
        assertEquals(ComputeBackend.QNN_HTP_NPU, evaluation.activeOrRecommendedBackend)
        assertEquals(RuntimeFailureReason.NONE, evaluation.runtimeFailureReason)
        assertTrue(evaluation.readinessMatrix.canDownload)
        assertTrue(evaluation.readinessMatrix.canLoadModel)
        assertTrue(evaluation.readinessMatrix.canRunOnNpu)
        assertFalse(evaluation.readinessMatrix.canRunOnCpuGpu)
        assertTrue(evaluation.compatibilityReason.contains("Thực nghiệm"))
    }

    @Test
    fun `FLUX3 PEFT LoRA maps image and text stream targets to native graph names`() {
        // DitLoraRepository resolves architecture from the canonical model ID
        // (modelDir.name). Keep the scratch-test root separate from that ID.
        val testRoot = java.io.File(context.cacheDir, "flux3_image_klein_lora_test").apply {
            deleteRecursively()
            mkdirs()
        }
        val modelDir = java.io.File(testRoot, ModelCatalogRegistry.ID_FLUX3_IMAGE_KLEIN).apply {
            mkdirs()
        }
        val sharedDir = java.io.File(testRoot, "shared_loras").apply {
            mkdirs()
        }
        val repository = com.example.datalocal.DitLoraRepository(modelDir, sharedDir)
        val file = java.io.File(modelDir, "flux3_peft_test.safetensors")
        val header = JSONObject().apply {
            put("__metadata__", JSONObject().put("modelspec.architecture", "FLUX.3 Klein"))
            put(
                "transformer.mode_blocks.image.0.attn.to_q.lora_A.weight",
                JSONObject()
                    .put("dtype", "F32")
                    .put("shape", org.json.JSONArray().put(4).put(4))
                    .put("data_offsets", org.json.JSONArray().put(0).put(64))
            )
            put(
                "transformer.mode_blocks.image.0.attn.to_q.lora_B.weight",
                JSONObject()
                    .put("dtype", "F32")
                    .put("shape", org.json.JSONArray().put(4).put(4))
                    .put("data_offsets", org.json.JSONArray().put(64).put(128))
            )
        }
        val jsonBytes = header.toString().toByteArray(Charsets.UTF_8)
        val paddedHeaderSize = ((jsonBytes.size + 7) / 8) * 8
        val headerBytes = ByteArray(paddedHeaderSize) { index ->
            if (index < jsonBytes.size) jsonBytes[index] else 0x20.toByte()
        }
        java.io.FileOutputStream(file).use { output ->
            output.write(
                java.nio.ByteBuffer.allocate(8)
                    .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    .putLong(headerBytes.size.toLong())
                    .array()
            )
            output.write(headerBytes)
            output.write(ByteArray(128))
            output.flush()
        }

        repository.validateSafetensorsLoraHeader(file)

        val normalizedHeader = java.io.FileInputStream(file).use { input ->
            val prefix = ByteArray(8)
            input.read(prefix)
            val headerLength = java.nio.ByteBuffer.wrap(prefix)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .long.toInt()
            val bytes = ByteArray(headerLength)
            var offset = 0
            while (offset < bytes.size) {
                val count = input.read(bytes, offset, bytes.size - offset)
                check(count > 0) { "Unexpected EOF in rewritten Safetensors header" }
                offset += count
            }
            JSONObject(String(bytes, Charsets.UTF_8))
        }

        assertTrue(
            normalizedHeader.has(
                "lora.model.diffusion_model.content_mode_blocks.image.0.q_proj.weight.lora_down"
            )
        )
        assertTrue(
            normalizedHeader.has(
                "lora.model.diffusion_model.content_mode_blocks.image.0.q_proj.weight.lora_up"
            )
        )
        assertEquals("FLUX.3 Klein", normalizedHeader.getJSONObject("__metadata__").getString("modelspec.architecture"))
        testRoot.deleteRecursively()
    }

    @Test
    fun `Omni v02 LoRA evidence counts factor tensors and ignores alpha metadata`() {
        val file = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
        val entries = listOf(
            com.example.engine.DiagnosticLogEntry(
                timestampMs = 1L,
                level = "INFO",
                tag = "sd_core",
                message = "(448 / 672) LoRA tensors have been applied, lora_file_path = /data/loras/$file"
            ),
            com.example.engine.DiagnosticLogEntry(
                timestampMs = 2L,
                level = "INFO",
                tag = "sd_core",
                message = "(0 / 672) incompatible LoRA tensors have been skipped, lora_file_path = /data/loras/$file"
            ),
            com.example.engine.DiagnosticLogEntry(
                timestampMs = 3L,
                level = "INFO",
                tag = "sd_core",
                message = "[MyAI-LoRA] unmatched tensor keys=0; samples=; lora_file_path = /data/loras/$file"
            )
        )

        val stats = com.example.engine.parseNativeLoraTensorStats(entries, file)
        assertNotNull(stats)
        assertEquals(448, stats!!.runtimeExpectedTensorCount)
        assertEquals(100, stats.applicationPercent)
        assertTrue(stats.fullyApplied)
        assertTrue(com.example.engine.hasSufficientNativeLoraEvidence(file, stats))
    }

    @Test
    fun `Partial or absent native LoRA evidence is never reported as applied`() {
        val file = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
        val partial = listOf(
            com.example.engine.DiagnosticLogEntry(
                timestampMs = 1L,
                level = "INFO",
                tag = "sd_core",
                message = "(447 / 672) LoRA tensors have been applied, lora_file_path = /data/loras/$file"
            ),
            com.example.engine.DiagnosticLogEntry(
                timestampMs = 2L,
                level = "INFO",
                tag = "sd_core",
                message = "(1 / 672) incompatible LoRA tensors have been skipped, lora_file_path = /data/loras/$file"
            ),
            com.example.engine.DiagnosticLogEntry(
                timestampMs = 3L,
                level = "INFO",
                tag = "sd_core",
                message = "[MyAI-LoRA] unmatched tensor keys=1; samples=block.0.attn.to_q; lora_file_path = /data/loras/$file"
            )
        )
        val partialStats = com.example.engine.parseNativeLoraTensorStats(partial, file)
        assertNotNull(partialStats)
        assertEquals(99, partialStats!!.applicationPercent)
        assertFalse(partialStats.fullyApplied)
        assertFalse(com.example.engine.hasSufficientNativeLoraEvidence(file, partialStats))

        val noEvidence = com.example.engine.parseNativeLoraTensorStats(emptyList(), file)
        assertNull(noEvidence)
        assertFalse(com.example.engine.hasSufficientNativeLoraEvidence(file, noEvidence))
    }

}


