package com.example.datalocal

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.CustomCheckpoints
import com.example.modelcatalog.ChecksumVerificationStatus
import com.example.modelcatalog.ModelCatalogRegistry
import com.example.modelcatalog.ModelInstallState
import com.example.modelcatalog.RuntimeFailureReason
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

data class ModelUrlProbeResult(
    val modelId: String,
    val url: String,
    val isUrlWellFormed: Boolean,
    val isReachable: Boolean,
    val httpStatusCode: Int,
    val requiresAuthToken: Boolean,
    val contentLengthBytes: Long,
    val diagnosticMessage: String,
    val failureCategory: RuntimeFailureReason
)

data class ModelVerificationReport(
    val modelId: String,
    val isValid: Boolean,
    val verifiedFiles: List<String>,
    val missingOrInvalidFiles: List<String>,
    val totalVerifiedBytes: Long,
    val primarySha256: String?,
    val failureReason: String?,
    val failureCategory: RuntimeFailureReason = if (isValid) RuntimeFailureReason.NONE else RuntimeFailureReason.MODEL_NOT_DOWNLOADED,
    val checksumStatus: ChecksumVerificationStatus = if (isValid) {
        ChecksumVerificationStatus.LOCAL_MANIFEST_SIZE_AND_HASH
    } else {
        ChecksumVerificationStatus.UNVERIFIED_REMOTE_CHECKSUM
    }
)

data class ActiveDownloadState(
    val modelId: String,
    val state: ModelInstallState,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progressPercent: Int = 0,
    val speedBytesPerSec: Long = 0L,
    val verifiedSha256: String? = null,
    val errorMessage: String? = null,
    val failureCategory: RuntimeFailureReason = RuntimeFailureReason.NONE,
    val checksumStatus: ChecksumVerificationStatus = ChecksumVerificationStatus.UNVERIFIED_REMOTE_CHECKSUM
)

/**
 * Manages downloading, extracting (.zip and multi-file DiT packages), verifying,
 * and importing real Local Dream model packages (`xororz/local-dream`).
 * Strictly prohibits fake weight synthesis (`MYAI_TENSOR_V1`).
 */
class ModelDownloadManager(
    private val context: Context,
    private val dao: MyAiDao,
    private val scope: CoroutineScope
) {
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val modelsRootDir: File = File(context.filesDir, "models").apply {
        if (!exists()) mkdirs()
    }

    private val _downloadStates = MutableStateFlow<Map<String, ActiveDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, ActiveDownloadState>> = _downloadStates.asStateFlow()

    private val activeJobs = mutableMapOf<String, Job>()
    // Access tokens are kept in memory only; they are never written to model metadata or logs.
    private val modelAccessTokens = ConcurrentHashMap<String, String>()

    private data class FileDigestCacheEntry(
        val length: Long,
        val lastModified: Long,
        val sha256: String
    )

    private val fileDigestCache = ConcurrentHashMap<String, FileDigestCacheEntry>()
    private val fileDigestLocks = ConcurrentHashMap<String, Any>()

    fun setModelAccessToken(modelId: String, token: String) {
        if (token.isBlank()) modelAccessTokens.remove(modelId)
        else modelAccessTokens[modelId] = token.trim()
    }

    fun clearDownloadState(modelId: String) {
        _downloadStates.update { it - modelId }
    }

    fun getModelDir(modelId: String): File = File(modelsRootDir, modelId)

    /**
     * Probes a model's download URL to verify URL syntax, HTTPS enforcement, HTTP status code,
     * authentication requirements (401/403), and Content-Length.
     */
    suspend fun probeModelSourceUrl(
        spec: AiModelSpec,
        authToken: String? = null,
        performNetworkHeadRequest: Boolean = false
    ): ModelUrlProbeResult = withContext(Dispatchers.IO) {
        val url = spec.downloadPackageUrl.trim()
        val isHttps = url.startsWith("https://", ignoreCase = true) && url.length > 12 && url.contains(".")
        if (!isHttps) {
            return@withContext ModelUrlProbeResult(
                modelId = spec.id,
                url = url,
                isUrlWellFormed = false,
                isReachable = false,
                httpStatusCode = 0,
                requiresAuthToken = spec.requiresAuthToken,
                contentLengthBytes = 0L,
                diagnosticMessage = "URL tải không hợp lệ hoặc không dùng HTTPS: $url",
                failureCategory = RuntimeFailureReason.INVALID_DOWNLOAD_URL
            )
        }

        if (spec.requiresAuthToken && authToken.isNullOrBlank()) {
            return@withContext ModelUrlProbeResult(
                modelId = spec.id,
                url = url,
                isUrlWellFormed = true,
                isReachable = true,
                httpStatusCode = 401,
                requiresAuthToken = true,
                contentLengthBytes = spec.downloadSizeBytes,
                diagnosticMessage = if (CustomCheckpoints.civitaiUrl(spec.id) != null)
                    "Cần khóa API Civitai để tải checkpoint này." else "Model cần xác thực Hugging Face.",
                failureCategory = RuntimeFailureReason.AUTH_REQUIRED
            )
        }

        if (!performNetworkHeadRequest) {
            return@withContext ModelUrlProbeResult(
                modelId = spec.id,
                url = url,
                isUrlWellFormed = true,
                isReachable = false,
                httpStatusCode = 0,
                requiresAuthToken = spec.requiresAuthToken,
                contentLengthBytes = 0L,
                diagnosticMessage = "Cú pháp URL hợp lệ; chưa thực hiện yêu cầu mạng để xác minh nguồn tải ($url).",
                failureCategory = RuntimeFailureReason.NONE
            )
        }

        try {
            val reqBuilder = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", "MyAI-LocalDream-Android/3.0")
            if (!authToken.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer $authToken")
            }
            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                val contentLen = resp.header("Content-Length")?.toLongOrNull() ?: spec.downloadSizeBytes
                when {
                    code == 401 || code == 403 -> ModelUrlProbeResult(
                        modelId = spec.id,
                        url = url,
                        isUrlWellFormed = true,
                        isReachable = false,
                        httpStatusCode = code,
                        requiresAuthToken = true,
                        contentLengthBytes = contentLen,
                        diagnosticMessage = "Máy chủ yêu cầu quyền truy cập (HTTP $code) đối với ${spec.displayName}.",
                        failureCategory = RuntimeFailureReason.AUTH_REQUIRED
                    )
                    code in 200..399 -> ModelUrlProbeResult(
                        modelId = spec.id,
                        url = url,
                        isUrlWellFormed = true,
                        isReachable = true,
                        httpStatusCode = code,
                        requiresAuthToken = spec.requiresAuthToken,
                        contentLengthBytes = contentLen,
                        diagnosticMessage = "Kết nối nguồn tải thành công (HTTP $code).",
                        failureCategory = RuntimeFailureReason.NONE
                    )
                    else -> ModelUrlProbeResult(
                        modelId = spec.id,
                        url = url,
                        isUrlWellFormed = true,
                        isReachable = false,
                        httpStatusCode = code,
                        requiresAuthToken = spec.requiresAuthToken,
                        contentLengthBytes = 0L,
                        diagnosticMessage = "Nguồn tải trả về mã lỗi HTTP $code.",
                        failureCategory = RuntimeFailureReason.INVALID_DOWNLOAD_URL
                    )
                }
            }
        } catch (e: Exception) {
            ModelUrlProbeResult(
                modelId = spec.id,
                url = url,
                isUrlWellFormed = true,
                isReachable = false,
                httpStatusCode = -1,
                requiresAuthToken = spec.requiresAuthToken,
                contentLengthBytes = 0L,
                diagnosticMessage = "Không thể kết nối tới nguồn tải: ${e.message}",
                failureCategory = RuntimeFailureReason.INVALID_DOWNLOAD_URL
            )
        }
    }

    /**
     * Removes any legacy fake `MYAI_TENSOR_V1` directories (`ondevice_tiny_diffusion_tensor_v1`,
     * `flux_2_klein_ondevice_tensor_v1`, `ondevice_localdream_patcher_v1`) and ensures Room DB
     * only marks a model INSTALLED if all required Local Dream files pass strict verification.
     */
    suspend fun auditAndPurgeInvalidInstallations(onlyModel: AiModelSpec? = null): Int = withContext(Dispatchers.IO) {
        val legacyFakeIds = listOf(
            "ondevice_tiny_diffusion_tensor_v1",
            "flux_2_klein_ondevice_tensor_v1",
            "ondevice_localdream_patcher_v1"
        )
        for (fakeId in if (onlyModel == null) legacyFakeIds else emptyList()) {
            val fakeDir = File(modelsRootDir, fakeId)
            if (fakeDir.exists()) fakeDir.deleteRecursively()
            dao.deleteInstalledModel(fakeId)
        }

        var detectedValidCount = 0
        for (spec in onlyModel?.let { listOf(it) } ?: ModelCatalogRegistry.allModels) {
            val report = verifyModelInstallationOnDisk(spec)
            val existingDb = dao.getInstalledModelById(spec.id)
            if (report.isValid) {
                detectedValidCount++
                val modelDir = getModelDir(spec.id)
                if (onlyModel != null || existingDb == null || existingDb.installState != ModelInstallState.INSTALLED.name) {
                    dao.upsertInstalledModel(
                        InstalledModelEntity(
                            modelId = spec.id,
                            version = spec.version,
                            installState = ModelInstallState.INSTALLED.name,
                            downloadedBytes = report.totalVerifiedBytes,
                            totalBytes = spec.downloadSizeBytes,
                            localDirPath = modelDir.absolutePath,
                            verifiedSha256 = report.primarySha256 ?: "",
                            sourceUrl = spec.officialSourceUrl,
                            licenseName = spec.licenseName,
                            installedFormat = spec.fileFormat,
                            hasQnnContextBinary = spec.requiresVerifiedQnnContextBinary,
                            installedAt = System.currentTimeMillis()
                        )
                    )
                }
            } else {
                if (existingDb != null && existingDb.installState == ModelInstallState.INSTALLED.name) {
                    dao.deleteInstalledModel(spec.id)
                }
                _downloadStates.update { current ->
                    val curState = current[spec.id]
                    if (curState != null && (curState.state == ModelInstallState.INSTALLED || curState.state == ModelInstallState.READY)) {
                        current - spec.id
                    } else {
                        current
                    }
                }
            }
        }
        detectedValidCount
    }

    suspend fun autoDetectExistingModelsOnDisk(): Int = auditAndPurgeInvalidInstallations()

    /**
     * Strictly verifies whether all required Local Dream weight files (e.g., `unet.mnn`, `unet.bin`,
     * `clip_v2.mnn`, `vae_decoder.mnn`, `dit.safetensors`, `llm.gguf`, `tokenizer.json`, and DiT marker file)
     * exist in the model directory, meet minimum byte sizes, and pass optional manifest SHA-256 checks.
     */
    fun verifyModelInstallationOnDisk(
        spec: AiModelSpec,
        customModelDir: File? = null
    ): ModelVerificationReport {
        val modelDir = customModelDir ?: getModelDir(spec.id)
        if (!modelDir.exists() || !modelDir.isDirectory) {
            return ModelVerificationReport(
                modelId = spec.id,
                isValid = false,
                verifiedFiles = emptyList(),
                missingOrInvalidFiles = spec.requiredWeightFiles.map { it.fileName },
                totalVerifiedBytes = 0L,
                primarySha256 = null,
                failureReason = "Chưa cài đặt model '${spec.displayName}'.",
                failureCategory = RuntimeFailureReason.MODEL_NOT_DOWNLOADED
            )
        }

        val dirFiles = modelDir.listFiles()?.toList().orEmpty()
        if (dirFiles.isEmpty()) {
            return ModelVerificationReport(
                modelId = spec.id,
                isValid = false,
                verifiedFiles = emptyList(),
                missingOrInvalidFiles = spec.requiredWeightFiles.map { it.fileName },
                totalVerifiedBytes = 0L,
                primarySha256 = null,
                failureReason = "Thư mục model '${spec.displayName}' trống.",
                failureCategory = RuntimeFailureReason.MODEL_NOT_DOWNLOADED
            )
        }

        val manifestFile = File(modelDir, "model_manifest.json")
        val manifestJson = if (manifestFile.exists()) {
            try {
                JSONObject(manifestFile.readText())
            } catch (e: Exception) {
                return ModelVerificationReport(
                    modelId = spec.id,
                    isValid = false,
                    verifiedFiles = emptyList(),
                    missingOrInvalidFiles = listOf("model_manifest.json (corrupted JSON)"),
                    totalVerifiedBytes = 0L,
                    primarySha256 = null,
                    failureReason = "File model_manifest.json bị hỏng: ${e.message}",
                    failureCategory = RuntimeFailureReason.CORRUPTED_FILE
                )
            }
        } else null

        val filesHashObj = manifestJson?.optJSONObject("filesSha256")
        val filesSizeObj = manifestJson?.optJSONObject("filesSize")

        val verified = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        var hasCorruptedFile = false
        var hasMissingFile = false
        var totalBytes = 0L
        var firstSha256: String? = null

        // Check DiT marker file if required by Local Dream (KLEIN, ZIMAGE, QWEN_IMAGE_2_1, KREA_2_TURBO)
        if (!spec.ditMarkerFileName.isNullOrBlank()) {
            val marker = File(modelDir, spec.ditMarkerFileName)
            if (!marker.isFile) {
                hasMissingFile = true
                invalid.add("${spec.ditMarkerFileName} (Thiếu marker hoàn tất gói DiT)")
            } else {
                verified.add(spec.ditMarkerFileName)
            }
        }

        for (req in spec.requiredWeightFiles) {
            val weightFile = File(modelDir, req.fileName)
            if (!weightFile.exists() || !weightFile.isFile) {
                hasMissingFile = true
                invalid.add("${req.fileName} (Thiếu file)")
                continue
            }

            val actualLen = weightFile.length()
            if (actualLen < req.minValidSizeBytes) {
                hasCorruptedFile = true
                invalid.add("${req.fileName} ($actualLen bytes < ${req.minValidSizeBytes} bytes)")
                continue
            }

            if (req.expectedMagicHeader != null) {
                val headerBytes = ByteArray(req.expectedMagicHeader.length)
                val readCount = FileInputStream(weightFile).use { it.read(headerBytes) }
                val actualHeader = if (readCount > 0) String(headerBytes, 0, readCount, Charsets.US_ASCII) else ""
                if (actualHeader != req.expectedMagicHeader) {
                    hasCorruptedFile = true
                    invalid.add("${req.fileName} (Sai header '$actualHeader')")
                    continue
                }
            }

            val expectedSizeInManifest = filesSizeObj?.optLong(req.fileName, -1L) ?: -1L
            if (expectedSizeInManifest > 0L && actualLen != expectedSizeInManifest) {
                hasCorruptedFile = true
                invalid.add("${req.fileName} (Lệch dung lượng manifest)")
                continue
            }

            val expectedShaInManifest = filesHashObj?.optString(req.fileName, "") ?: ""
            val expectedSha = expectedShaInManifest.ifBlank { req.expectedSha256.orEmpty() }
            if (expectedSha.isNotBlank()) {
                val actualSha = computeFileSha256Cached(weightFile)
                if (!expectedSha.equals(actualSha, ignoreCase = true)) {
                    hasCorruptedFile = true
                    invalid.add("${req.fileName} (Sai SHA-256)")
                    continue
                }
                if (firstSha256 == null) firstSha256 = actualSha
            } else if (firstSha256 == null && actualLen <= 32 * 1024 * 1024L) {
                firstSha256 = computeFileSha256(weightFile)
            }

            totalBytes += actualLen
            verified.add(req.fileName)
        }

        return if (invalid.isEmpty()) {
            ModelVerificationReport(
                modelId = spec.id,
                isValid = true,
                verifiedFiles = verified,
                missingOrInvalidFiles = emptyList(),
                totalVerifiedBytes = totalBytes,
                primarySha256 = firstSha256 ?: manifestJson?.optString("sha256"),
                failureReason = null,
                failureCategory = RuntimeFailureReason.NONE
            )
        } else {
            val category = when {
                hasCorruptedFile -> RuntimeFailureReason.CORRUPTED_FILE
                hasMissingFile -> RuntimeFailureReason.MISSING_WEIGHT_FILES
                else -> RuntimeFailureReason.CORRUPTED_FILE
            }
            ModelVerificationReport(
                modelId = spec.id,
                isValid = false,
                verifiedFiles = verified,
                missingOrInvalidFiles = invalid,
                totalVerifiedBytes = totalBytes,
                primarySha256 = null,
                failureReason = "Thiếu hoặc lỗi file trọng số: ${invalid.joinToString(", ")}",
                failureCategory = category
            )
        }
    }

    /**
     * Fast, metadata-only installation probe for startup/UI inventory.
     *
     * This deliberately does not hash multi-GB transformer weights. Full SHA-256
     * verification remains mandatory before a model is loaded and during audits.
     * The fast path checks directory state, completion marker, required file type,
     * minimum sizes, and interrupted import/download markers only.
     */
    fun inspectModelInstallationFast(
        spec: AiModelSpec,
        customModelDir: File? = null
    ): ModelVerificationReport {
        val modelDir = customModelDir ?: getModelDir(spec.id)
        if (!modelDir.isDirectory) {
            return ModelVerificationReport(
                modelId = spec.id,
                isValid = false,
                verifiedFiles = emptyList(),
                missingOrInvalidFiles = spec.requiredWeightFiles.map { it.fileName },
                totalVerifiedBytes = 0L,
                primarySha256 = null,
                failureReason = "Chưa cài đặt model '${spec.displayName}'.",
                failureCategory = RuntimeFailureReason.MODEL_NOT_DOWNLOADED
            )
        }

        val entries = modelDir.listFiles()?.toList().orEmpty()
        val interrupted = entries.firstOrNull {
            it.name.endsWith(".part", ignoreCase = true) ||
                it.name.endsWith(".importing", ignoreCase = true)
        }
        if (interrupted != null) {
            return ModelVerificationReport(
                modelId = spec.id,
                isValid = false,
                verifiedFiles = emptyList(),
                missingOrInvalidFiles = listOf("${interrupted.name} (tệp tạm chưa hoàn tất)"),
                totalVerifiedBytes = 0L,
                primarySha256 = null,
                failureReason = "Model còn tệp tải/nhập chưa hoàn tất.",
                failureCategory = RuntimeFailureReason.CORRUPTED_FILE
            )
        }

        val verified = ArrayList<String>(spec.requiredWeightFiles.size + 1)
        val invalid = ArrayList<String>()
        var totalBytes = 0L
        val markerName = spec.ditMarkerFileName
        if (!markerName.isNullOrBlank()) {
            if (File(modelDir, markerName).isFile) verified.add(markerName)
            else invalid.add("$markerName (Thiếu marker hoàn tất gói DiT)")
        }

        for (required in spec.requiredWeightFiles) {
            val file = File(modelDir, required.fileName)
            if (!file.isFile) {
                invalid.add("${required.fileName} (Thiếu file)")
            } else {
                val length = file.length()
                if (length < required.minValidSizeBytes.coerceAtLeast(1L)) {
                    invalid.add("${required.fileName} (Dung lượng không hợp lệ)")
                } else {
                    verified.add(required.fileName)
                    totalBytes += length
                }
            }
        }

        return ModelVerificationReport(
            modelId = spec.id,
            isValid = invalid.isEmpty() && spec.requiredWeightFiles.isNotEmpty(),
            verifiedFiles = verified,
            missingOrInvalidFiles = invalid,
            totalVerifiedBytes = totalBytes,
            // A manifest digest is not treated as a freshly verified digest here.
            primarySha256 = null,
            failureReason = invalid.takeIf { it.isNotEmpty() }?.joinToString(", "),
            failureCategory = if (invalid.isEmpty()) RuntimeFailureReason.NONE
                else RuntimeFailureReason.MISSING_WEIGHT_FILES
        )
    }

    /**
     * Downloads and extracts a real Local Dream model package:
     * - For `.zip` packages (`xororz/sd-mnn`, `xororz/sd-qnn`, `xororz/sdxl-qnn`): downloads with HTTP Range resume
     *   into `.staging_<modelId>`, extracts all entries with `ZipInputStream`, verifies required files, and commits.
     * - For multi-file DiT packages (`Model.KLEIN_PACKAGE_FILES`, `ZIMAGE_PACKAGE_FILES`, etc.): downloads each
     *   `<remote>|<local>` file into `models/<modelId>/<local>.part`, renames on completion, and creates the marker file.
     */
    // Called on Main immediately after startOrResumeDownload, including an existing transfer.
    suspend fun awaitModelDownload(modelId: String) {
        activeJobs[modelId]?.join()
    }

    fun startOrResumeDownload(
        spec: AiModelSpec,
        simulatedFreeSpaceOverrideBytes: Long? = null,
        currentlyLoadedModelId: String? = null,
        civitaiKey: String? = null
    ) {
        if (activeJobs[spec.id]?.isActive == true) return

        val job = scope.launch(Dispatchers.IO) {
            try {
                // Never overwrite an actively loaded model in RAM
                if (currentlyLoadedModelId != null && currentlyLoadedModelId == spec.id) {
                    updateDownloadState(
                        spec.id,
                        ActiveDownloadState(
                            modelId = spec.id,
                            state = ModelInstallState.READY,
                            downloadedBytes = spec.downloadSizeBytes,
                            totalBytes = spec.downloadSizeBytes,
                            progressPercent = 100
                        )
                    )
                    return@launch
                }

                // Do not re-download if already valid on disk
                val existingCheck = verifyModelInstallationOnDisk(spec)
                if (existingCheck.isValid && simulatedFreeSpaceOverrideBytes == null) {
                    val modelDir = getModelDir(spec.id)
                    dao.upsertInstalledModel(
                        InstalledModelEntity(
                            modelId = spec.id,
                            version = spec.version,
                            installState = ModelInstallState.INSTALLED.name,
                            downloadedBytes = existingCheck.totalVerifiedBytes,
                            totalBytes = spec.downloadSizeBytes,
                            localDirPath = modelDir.absolutePath,
                            verifiedSha256 = existingCheck.primarySha256 ?: "",
                            sourceUrl = spec.officialSourceUrl,
                            licenseName = spec.licenseName,
                            installedFormat = spec.fileFormat,
                            hasQnnContextBinary = spec.requiresVerifiedQnnContextBinary,
                            installedAt = System.currentTimeMillis()
                        )
                    )
                    updateDownloadState(
                        spec.id,
                        ActiveDownloadState(
                            modelId = spec.id,
                            state = ModelInstallState.INSTALLED,
                            downloadedBytes = existingCheck.totalVerifiedBytes,
                            totalBytes = spec.downloadSizeBytes,
                            progressPercent = 100,
                            verifiedSha256 = existingCheck.primarySha256
                        )
                    )
                    return@launch
                }

                // 1. Validate HTTPS URL
                val urlProbe = probeModelSourceUrl(spec, authToken = civitaiKey, performNetworkHeadRequest = false)
                if (!urlProbe.isUrlWellFormed) {
                    updateDownloadState(
                        spec.id,
                        ActiveDownloadState(
                            modelId = spec.id,
                            state = ModelInstallState.ERROR,
                            errorMessage = urlProbe.diagnosticMessage,
                            failureCategory = urlProbe.failureCategory
                        )
                    )
                    return@launch
                }

                val remainingBytes = CheckpointReuse.prepare(modelsRootDir, spec, ::computeFileSha256Cached)
                coroutineContext.ensureActive()
                // 2. Check free disk space via StatFs
                val statFs = StatFs(context.filesDir.absolutePath)
                val availableBytes = simulatedFreeSpaceOverrideBytes ?: statFs.availableBytes
                if (availableBytes < remainingBytes) {
                    val neededMb = remainingBytes / (1024L * 1024L)
                    val availMb = availableBytes / (1024L * 1024L)
                    val errMsg = "Không đủ dung lượng trống (Cần $neededMb MB, còn $availMb MB)."
                    updateDownloadState(
                        spec.id,
                        ActiveDownloadState(
                            modelId = spec.id,
                            state = ModelInstallState.ERROR,
                            errorMessage = errMsg,
                            failureCategory = RuntimeFailureReason.INCOMPATIBLE_HARDWARE
                        )
                    )
                    return@launch
                }

                val stagingDir = File(modelsRootDir, ".staging_${spec.id}").apply { if (!exists()) mkdirs() }
                val modelDir = getModelDir(spec.id).apply { if (!exists()) mkdirs() }

                updateDownloadState(
                    spec.id,
                    ActiveDownloadState(
                        modelId = spec.id,
                        state = ModelInstallState.DOWNLOADING,
                        downloadedBytes = 0L,
                        totalBytes = spec.downloadSizeBytes,
                        progressPercent = 1
                    )
                )

                // Case A: Multi-file DiT package (FLUX.2 Klein 4B, Z-Image Turbo, Qwen Image 2.1, Krea 2)
                if (spec.multiFilePackageEntries.isNotEmpty()) {
                    var completedBytes = 0L
                    val base = ModelCatalogRegistry.DEFAULT_HUGGINGFACE_BASE_URL.removeSuffix("/")
                    for (entry in spec.multiFilePackageEntries) {
                        coroutineContext.ensureActive()
                        val remote = entry.substringBefore('|')
                        val local = entry.substringAfter('|', remote.substringAfterLast('/'))
                        require(local.isNotBlank() && local == File(local).name && !local.contains("..")) {
                            "Unsafe model destination filename: $local"
                        }
                        val destFile = File(modelDir, local)
                        val requiredFile = spec.requiredWeightFiles.firstOrNull { it.fileName == local }
                        val expectedSha = requiredFile?.expectedSha256?.takeIf { it.isNotBlank() }
                        if (destFile.exists() && destFile.length() > 1024L) {
                            val existingIsValid = expectedSha == null ||
                                expectedSha.equals(computeFileSha256Cached(destFile), ignoreCase = true)
                            if (existingIsValid) {
                                completedBytes += destFile.length()
                                continue
                            }
                            // A checksum-pinned file must not be silently reused after a failed install.
                            if (!destFile.delete()) throw IOException("Không thể xóa file model sai SHA-256: $local")
                        }
                        val partFile = File(stagingDir, "$local.part")
                        val fileUrl = CustomCheckpoints.civitaiUrl(spec.id)?.also {
                            require(it == remote && it == spec.downloadPackageUrl)
                        } ?: "$base/$remote"
                        downloadSingleFileWithResume(
                            url = fileUrl,
                            partFile = partFile,
                            spec = spec,
                            baseOffsetBytes = completedBytes,
                            civitaiKey = civitaiKey
                        )
                        if (expectedSha != null &&
                            !expectedSha.equals(computeFileSha256(partFile), ignoreCase = true)) {
                            partFile.delete()
                            throw IOException("Sai SHA-256 của $local. Tệp tải không khớp checksum từ nhà phát hành.")
                        }
                        if (destFile.exists()) destFile.delete()
                        if (!partFile.renameTo(destFile)) {
                            partFile.copyTo(destFile, overwrite = true)
                            partFile.delete()
                        }
                        completedBytes += destFile.length()
                    }
                    if (!spec.ditMarkerFileName.isNullOrBlank()) {
                        File(modelDir, spec.ditMarkerFileName).createNewFile()
                    }
                } else {
                    // Case B: ZIP package (`xororz/sd-mnn`, `xororz/sd-qnn`, `xororz/sdxl-qnn`)
                    val partFile = File(stagingDir, "${spec.id}.zip.part")
                    downloadSingleFileWithResume(
                        url = spec.downloadPackageUrl,
                        partFile = partFile,
                        spec = spec,
                        baseOffsetBytes = 0L
                    )

                    updateDownloadState(
                        spec.id,
                        ActiveDownloadState(
                            modelId = spec.id,
                            state = ModelInstallState.VERIFYING,
                            downloadedBytes = partFile.length(),
                            totalBytes = spec.downloadSizeBytes,
                            progressPercent = 96
                        )
                    )

                    if (spec.isZipArchive) {
                        val extractDir = File(stagingDir, "extracted").apply {
                            if (exists()) deleteRecursively()
                            mkdirs()
                        }
                        val v17 = spec.id == ModelCatalogRegistry.ID_ILLUSTRIOUS_V17
                        if (v17 && (partFile.length() != spec.downloadSizeBytes ||
                                computeFileSha256(partFile) != ModelCatalogRegistry.ILLUSTRIOUS_V17_SHA256)) {
                            partFile.delete()
                            throw IOException("Gói Illustrious v17 không khớp SHA-256. Hãy tải lại.")
                        }
                        unzipPackageArchive(partFile, extractDir, flatten = !v17)
                        // Move extracted files into modelDir
                        val topFiles = extractDir.listFiles()?.toList().orEmpty()
                        val sourceFiles = if (v17) {
                            val root = File(extractDir, "output/qnn_models_sdxl_8gen3")
                            check(spec.requiredWeightFiles.all { File(root, it.fileName).isFile }) {
                                "Gói Illustrious v17 thiếu trọng số."
                            }
                            root.listFiles()?.toList().orEmpty()
                        } else if (topFiles.size == 1 && topFiles.first().isDirectory) {
                            topFiles.first().listFiles()?.toList().orEmpty()
                        } else {
                            topFiles
                        }
                        for (f in sourceFiles) {
                            val target = File(modelDir, f.name)
                            if (target.exists()) target.deleteRecursively()
                            if (!f.renameTo(target)) {
                                f.copyTo(target, overwrite = true)
                            }
                        }
                        File(modelDir, "finished").createNewFile()
                        partFile.delete()
                        extractDir.deleteRecursively()
                    } else {
                        val targetWeight = File(modelDir, spec.requiredWeightFiles.first().fileName)
                        partFile.copyTo(targetWeight, overwrite = true)
                        partFile.delete()
                    }
                }

                // Final strict verification on disk
                val verification = verifyModelInstallationOnDisk(spec, modelDir)
                if (!verification.isValid) {
                    stagingDir.deleteRecursively()
                    throw IllegalStateException(
                        verification.failureReason
                            ?: "Gói tải xuống không chứa đủ các tệp trọng số bắt buộc của Local Dream."
                    )
                }

                val fileHashes = mutableMapOf<String, String>()
                val fileSizes = mutableMapOf<String, Long>()
                for (req in spec.requiredWeightFiles) {
                    val f = File(modelDir, req.fileName)
                    if (f.exists()) {
                        fileSizes[req.fileName] = f.length()
                        if (f.length() <= 32 * 1024 * 1024L) {
                            fileHashes[req.fileName] = computeFileSha256(f)
                        }
                    }
                }
                writeVerifiedManifest(modelDir, spec, fileHashes, fileSizes)
                stagingDir.deleteRecursively()

                dao.upsertInstalledModel(
                    InstalledModelEntity(
                        modelId = spec.id,
                        version = spec.version,
                        installState = ModelInstallState.INSTALLED.name,
                        downloadedBytes = verification.totalVerifiedBytes,
                        totalBytes = spec.downloadSizeBytes,
                        localDirPath = modelDir.absolutePath,
                        verifiedSha256 = verification.primarySha256 ?: "",
                        sourceUrl = spec.officialSourceUrl,
                        licenseName = spec.licenseName,
                        installedFormat = spec.fileFormat,
                        hasQnnContextBinary = spec.requiresVerifiedQnnContextBinary,
                        installedAt = System.currentTimeMillis()
                    )
                )

                updateDownloadState(
                    spec.id,
                    ActiveDownloadState(
                        modelId = spec.id,
                        state = ModelInstallState.INSTALLED,
                        downloadedBytes = verification.totalVerifiedBytes,
                        totalBytes = spec.downloadSizeBytes,
                        progressPercent = 100,
                        verifiedSha256 = verification.primarySha256
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (se: SecurityException) {
                dao.deleteInstalledModel(spec.id)
                updateDownloadState(
                    spec.id,
                    ActiveDownloadState(
                        modelId = spec.id,
                        state = ModelInstallState.ERROR,
                        errorMessage = se.message ?: "Yêu cầu xác thực nguồn tải.",
                        failureCategory = RuntimeFailureReason.AUTH_REQUIRED
                    )
                )
            } catch (e: Exception) {
                dao.deleteInstalledModel(spec.id)
                updateDownloadState(
                    spec.id,
                    ActiveDownloadState(
                        modelId = spec.id,
                        state = ModelInstallState.ERROR,
                        errorMessage = e.message ?: "Lỗi tải hoặc giải nén gói model.",
                        failureCategory = RuntimeFailureReason.MISSING_WEIGHT_FILES
                    )
                )
            }
        }
        activeJobs[spec.id] = job
    }

    private suspend fun downloadSingleFileWithResume(
        url: String,
        partFile: File,
        spec: AiModelSpec,
        baseOffsetBytes: Long,
        civitaiKey: String? = null
    ) {
        val etagSidecar = File(partFile.parentFile, "${partFile.name}.etag")
        val existingOffset = if (partFile.exists()) partFile.length() else 0L
        val savedEtag = if (etagSidecar.exists()) etagSidecar.readText().trim() else ""
        var actualBytesRead = existingOffset
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "MyAI-LocalDream-Android/3.0")
        if (existingOffset > 0L) {
            reqBuilder.header("Range", "bytes=$existingOffset-")
            if (savedEtag.isNotBlank()) {
                reqBuilder.header("If-Range", savedEtag)
            }
        }
        val isCivitai = CustomCheckpoints.civitaiUrl(spec.id) == url
        val accessToken = if (isCivitai) civitaiKey else modelAccessTokens[spec.id]
        if (spec.requiresAuthToken && accessToken.isNullOrBlank()) {
            if (isCivitai) throw SecurityException("Hãy nhập khóa API Civitai để tải checkpoint này.")
            throw SecurityException("Model này cần Hugging Face Read Token. Hãy mở chức năng Import Model from Hugging Face và nhập lại token trước khi tải tiếp.")
        }
        if (!accessToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $accessToken")
        }

        val startMs = System.currentTimeMillis()
        okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (response.code == 401 || response.code == 403) {
                throw SecurityException("Nguồn tải yêu cầu xác thực (HTTP ${response.code}).")
            }
            if (!response.isSuccessful && response.code != 206) {
                throw IllegalStateException("Máy chủ trả về HTTP ${response.code} khi tải $url.")
            }
            val responseEtag = response.header("ETag")?.trim().orEmpty()
            val contentRangeHeader = response.header("Content-Range")?.trim().orEmpty()
            val isValidRangeResume = response.code == 206 &&
                existingOffset > 0L &&
                (contentRangeHeader.startsWith("bytes $existingOffset-", ignoreCase = true) || contentRangeHeader.isBlank()) &&
                (savedEtag.isBlank() || responseEtag.isBlank() || savedEtag == responseEtag)

            if (!isValidRangeResume && existingOffset > 0L) {
                // Server ignored Range or ETag/Content-Range changed -> restart cleanly from offset 0
                actualBytesRead = 0L
            }
            if (responseEtag.isNotBlank()) {
                runCatching { etagSidecar.writeText(responseEtag) }
            }
            val body = response.body ?: throw IllegalStateException("Phản hồi tải xuống rỗng.")
            val contentLength = (body.contentLength().takeIf { it > 0 }?.let { it + actualBytesRead }) ?: spec.downloadSizeBytes
            body.byteStream().use { input ->
                FileOutputStream(partFile, isValidRangeResume).use { output ->
                    val buf = ByteArray(16384)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        output.write(buf, 0, read)
                        actualBytesRead += read
                        val totalSoFar = baseOffsetBytes + actualBytesRead
                        val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
                        val speed = ((actualBytesRead - existingOffset).coerceAtLeast(1L) / elapsedSec).toLong()
                        val pct = ((totalSoFar * 100L) / spec.downloadSizeBytes.coerceAtLeast(contentLength).coerceAtLeast(1L))
                            .toInt().coerceIn(1, 95)
                        updateDownloadState(
                            spec.id,
                            ActiveDownloadState(
                                modelId = spec.id,
                                state = ModelInstallState.DOWNLOADING,
                                downloadedBytes = totalSoFar,
                                totalBytes = spec.downloadSizeBytes,
                                progressPercent = pct,
                                speedBytesPerSec = speed
                            )
                        )
                    }
                }
            }
            runCatching { etagSidecar.delete() }
        }
    }

    /**
     * Extracts a `.zip` package into `destDir` with both:
     * 1. Zip-Slip path traversal protection (`canonicalPath` check)
     * 2. Zip-Bomb protection (`maxExtractedBytes` and `maxEntries` limits)
     */
    fun unzipPackageArchive(
        zipFile: File,
        destDir: File,
        maxExtractedBytes: Long = 12L * 1024L * 1024L * 1024L, // 12 GB ceiling
        maxEntries: Int = 512,
        flatten: Boolean = true
    ) {
        FileInputStream(zipFile).use { unzipStream(it, destDir, maxExtractedBytes, maxEntries, flatten) }
    }

    private fun unzipStream(input: java.io.InputStream, destDir: File, maxExtractedBytes: Long, maxEntries: Int, flatten: Boolean) {
        val canonicalDestPath = destDir.canonicalPath
        var totalExtractedBytes = 0L
        var entryCount = 0

        ZipInputStream(BufferedInputStream(input)).use { zis ->
            val buffer = ByteArray(16384)
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > maxEntries) {
                    throw SecurityException("Phát hiện gói Zip vượt quá số lượng file cho phép ($entryCount > $maxEntries).")
                }
                val outFile = File(destDir, entry.name)
                if (outFile.canonicalPath != canonicalDestPath &&
                    !outFile.canonicalPath.startsWith(canonicalDestPath + File.separator)) {
                    throw SecurityException("Phát hiện đường dẫn Zip không an toàn (Zip Slip): ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    // Unlink the previous entry before writing so a shared sidecar is never truncated.
                    if (outFile.isFile && !outFile.delete()) throw IOException("Không thể thay ${outFile.name}")
                    FileOutputStream(outFile).use { fos ->
                        var len: Int
                        while (zis.read(buffer).also { len = it } > 0) {
                            totalExtractedBytes += len
                            if (totalExtractedBytes > maxExtractedBytes) {
                                throw SecurityException(
                                    "Phát hiện Zip Bomb: dung lượng giải nén vượt giới hạn an toàn ($totalExtractedBytes > $maxExtractedBytes bytes)."
                                )
                            }
                            fos.write(buffer, 0, len)
                        }
                    }
                    val flatFile = File(destDir, outFile.name)
                    if (flatten && outFile.canonicalPath != flatFile.canonicalPath && !flatFile.exists()) {
                        outFile.copyTo(flatFile, overwrite = true)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    fun pauseDownload(spec: AiModelSpec) {
        activeJobs[spec.id]?.cancel()
        activeJobs.remove(spec.id)
        val current = _downloadStates.value[spec.id]
        updateDownloadState(
            spec.id,
            ActiveDownloadState(
                modelId = spec.id,
                state = ModelInstallState.PAUSED,
                downloadedBytes = current?.downloadedBytes ?: 0L,
                totalBytes = spec.downloadSizeBytes,
                progressPercent = current?.progressPercent ?: 0
            )
        )
    }

    suspend fun deleteModelSynchronously(
        spec: AiModelSpec,
        currentlyLoadedModelId: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (currentlyLoadedModelId != null && currentlyLoadedModelId == spec.id) {
            return@withContext Result.failure(
                IllegalStateException("Không thể xóa model '${spec.displayName}' khi đang được nạp trong RAM/NPU. Hãy giải phóng model trước.")
            )
        }
        if (!spec.id.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) {
            return@withContext Result.failure(IllegalArgumentException("ID model không hợp lệ; từ chối xóa đường dẫn ngoài vùng quản lý."))
        }

        val modelDir = getModelDir(spec.id)
        val canonicalRoot = modelsRootDir.canonicalFile
        val canonicalModelDir = modelDir.canonicalFile
        if (canonicalModelDir.parentFile != canonicalRoot) {
            return@withContext Result.failure(IllegalArgumentException("Đường dẫn model nằm ngoài thư mục quản lý của MyAI."))
        }

        // Stop and join an in-flight download before removing its destination.
        activeJobs.remove(spec.id)?.let { job ->
            job.cancelAndJoin()
        }

        // LoRAs are separately managed downloads. Replacing/removing model
        // weights must not erase the user's adapters or their selections.
        val keepLoras = File(modelDir, "loras").isDirectory
        if (keepLoras) {
            val children = modelDir.listFiles() ?: throw IOException("Không đọc được thư mục model.")
            for (child in children) {
                if (child.name == "loras" || child.name == "myai_lora_selection.json") continue
                if (!child.deleteRecursively()) return@withContext Result.failure(
                    IOException("Không xóa được ${child.name} của ${spec.displayName}."))
            }
        } else if (modelDir.exists() && !modelDir.deleteRecursively()) {
            return@withContext Result.failure(IOException("Không xóa hết được thư mục model ${spec.displayName}."))
        }

        val stagingDir = File(modelsRootDir, ".staging_${spec.id}")
        if (stagingDir.exists() && !stagingDir.deleteRecursively()) {
            return@withContext Result.failure(IOException("Đã xóa model nhưng không dọn được thư mục staging."))
        }

        // Remove abandoned import temp files for this exact model only.
        modelsRootDir.listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith(".import_${spec.id}_") && it.name.endsWith(".tmp") }
            .forEach { temp ->
                if (temp.exists() && !temp.delete()) {
                    return@withContext Result.failure(IOException("Không dọn được tệp nhập tạm ${temp.name}."))
                }
            }

        val digestPrefix = canonicalModelDir.path.trimEnd(File.separatorChar) + File.separator
        fileDigestCache.keys.filter { it.startsWith(digestPrefix) }.forEach { cachedPath -> fileDigestCache.remove(cachedPath) }

        dao.deleteInstalledModel(spec.id)
        _downloadStates.update { it - spec.id }
        Result.success(Unit)
    }

    fun cancelAndRemoveModel(spec: AiModelSpec, currentlyLoadedModelId: String? = null) {
        scope.launch {
            deleteModelSynchronously(spec, currentlyLoadedModelId)
        }
    }

    /**
     * Imports either a `.zip` package of Local Dream weights or an individual weight file from a URI,
     * matches the filename against `spec.requiredWeightFiles`, extracts/installs it into `models/<modelId>`,
     * and runs strict verification.
     */
    suspend fun importLocalModelFile(
        spec: AiModelSpec,
        uri: Uri,
        currentlyLoadedModelId: String? = null,
        explicitTargetFileName: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (currentlyLoadedModelId != null && currentlyLoadedModelId == spec.id) {
                return@withContext Result.failure(
                    IllegalStateException("Model '${spec.displayName}' đang được nạp trong RAM/NPU. Hãy giải phóng model trước khi ghi đè.")
                )
            }
            val modelDir = getModelDir(spec.id).apply { if (!exists()) mkdirs() }
            val tempImport = File(modelsRootDir, ".import_${spec.id}_${System.currentTimeMillis()}.tmp")

            updateDownloadState(
                spec.id,
                ActiveDownloadState(
                    modelId = spec.id,
                    state = ModelInstallState.VERIFYING,
                    progressPercent = 40
                )
            )

            val inputStream = if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
                FileInputStream(File(uri.path!!))
            } else {
                context.contentResolver.openInputStream(uri)
            }
            inputStream?.use { input ->
                FileOutputStream(tempImport).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext Result.failure(IllegalArgumentException("Không thể đọc tệp từ URI đã chọn."))

            // Detect ZIP magic header (PK\x03\x04)
            val isZip = isZipFileHeader(tempImport)
            if (isZip) {
                unzipPackageArchive(
                    tempImport,
                    modelDir,
                    maxExtractedBytes = maxOf(
                        12L * 1024L * 1024L * 1024L,
                        spec.downloadSizeBytes + 1024L * 1024L * 1024L
                    )
                )
                tempImport.delete()
                if (!spec.ditMarkerFileName.isNullOrBlank()) {
                    val allPresent = spec.requiredWeightFiles.all { File(modelDir, it.fileName).exists() }
                    if (allPresent) File(modelDir, spec.ditMarkerFileName).createNewFile()
                }
            } else {
                val resolvedName = explicitTargetFileName?.takeIf { it.isNotBlank() }
                    ?: resolveDisplayNameFromUri(uri)
                val matchedReq = if (!resolvedName.isNullOrBlank()) {
                    spec.requiredWeightFiles.firstOrNull { req ->
                        req.fileName.equals(resolvedName, ignoreCase = true) ||
                            resolvedName.endsWith(req.fileName, ignoreCase = true)
                    }
                } else null

                val targetReq = matchedReq ?: if (spec.requiredWeightFiles.size == 1) {
                    spec.requiredWeightFiles.first()
                } else {
                    // If user imported a file whose name wasn't matched and model has multiple files,
                    // pick the first missing requiredWeightFile, or fallback to first.
                    spec.requiredWeightFiles.firstOrNull { !File(modelDir, it.fileName).exists() }
                        ?: spec.requiredWeightFiles.firstOrNull()
                        ?: return@withContext Result.failure(IllegalStateException("Model không có cấu hình tệp trọng số."))
                }

                val targetFile = File(modelDir, targetReq.fileName)
                tempImport.copyTo(targetFile, overwrite = true)
                tempImport.delete()

                if (!spec.ditMarkerFileName.isNullOrBlank()) {
                    val allPresent = spec.requiredWeightFiles.all { File(modelDir, it.fileName).exists() }
                    if (allPresent) File(modelDir, spec.ditMarkerFileName).createNewFile()
                }
            }

            val report = verifyModelInstallationOnDisk(spec, modelDir)
            if (!report.isValid) {
                updateDownloadState(
                    spec.id,
                    ActiveDownloadState(
                        modelId = spec.id,
                        state = ModelInstallState.ERROR,
                        errorMessage = report.failureReason,
                        failureCategory = report.failureCategory
                    )
                )
                return@withContext Result.failure(IllegalArgumentException(report.failureReason ?: "Gói model nhập vào không đầy đủ."))
            }

            val primaryFile = File(modelDir, spec.requiredWeightFiles.first().fileName)
            val sha256 = if (primaryFile.exists() && primaryFile.length() <= 64 * 1024 * 1024L) {
                computeFileSha256(primaryFile)
            } else {
                report.primarySha256 ?: ""
            }

            writeVerifiedManifest(
                modelDir = modelDir,
                spec = spec,
                fileHashes = if (sha256.matches(Regex("[a-fA-F0-9]{64}"))) mapOf(primaryFile.name to sha256) else emptyMap(),
                fileSizes = spec.requiredWeightFiles.associate { it.fileName to File(modelDir, it.fileName).length() }
            )

            dao.upsertInstalledModel(
                InstalledModelEntity(
                    modelId = spec.id,
                    version = "${spec.version} (Imported)",
                    installState = ModelInstallState.INSTALLED.name,
                    downloadedBytes = report.totalVerifiedBytes,
                    totalBytes = report.totalVerifiedBytes,
                    localDirPath = modelDir.absolutePath,
                    verifiedSha256 = sha256,
                    sourceUrl = uri.toString(),
                    licenseName = spec.licenseName,
                    installedFormat = spec.fileFormat,
                    hasQnnContextBinary = spec.requiresVerifiedQnnContextBinary,
                    installedAt = System.currentTimeMillis()
                )
            )
            updateDownloadState(
                spec.id,
                ActiveDownloadState(
                    modelId = spec.id,
                    state = ModelInstallState.INSTALLED,
                    downloadedBytes = report.totalVerifiedBytes,
                    totalBytes = report.totalVerifiedBytes,
                    progressPercent = 100,
                    verifiedSha256 = sha256,
                    checksumStatus = ChecksumVerificationStatus.LOCAL_MANIFEST_SIZE_AND_HASH
                )
            )
            Result.success(sha256)
        } catch (e: Exception) {
            updateDownloadState(
                spec.id,
                ActiveDownloadState(
                    modelId = spec.id,
                    state = ModelInstallState.ERROR,
                    errorMessage = e.message,
                    failureCategory = RuntimeFailureReason.CORRUPTED_FILE
                )
            )
            Result.failure(e)
        }
    }

    /**
     * Imports one or more files selected from the device.
     *
     * Multi-file DiT packages (including Qwen Image 2.1) are mapped from their
     * original Hugging Face filenames to the exact Local Dream filenames, then
     * staged as a ZIP so the existing verifier installs the complete package
     * atomically from the user's perspective.
     */
    suspend fun importLocalModelFiles(
        spec: AiModelSpec,
        uris: List<Uri>,
        currentlyLoadedModelId: String? = null,
        targetComponentFileName: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Chưa chọn tệp model nào."))
        }
        if (targetComponentFileName != null && uris.size != 1) {
            return@withContext Result.failure(
                IllegalArgumentException("Thay một thành phần cần chọn đúng một tệp.")
            )
        }
        if (currentlyLoadedModelId != null && currentlyLoadedModelId == spec.id) {
            return@withContext Result.failure(
                IllegalStateException("Model '${spec.displayName}' đang được nạp trong RAM/NPU. Hãy giải phóng model trước khi nhập tệp.")
            )
        }

        val stagingDir = File(modelsRootDir, ".local_import_${spec.id}_${System.currentTimeMillis()}")
        try {
            if (!modelsRootDir.exists() && !modelsRootDir.mkdirs()) {
                throw IOException("Không tạo được thư mục lưu model.")
            }
            if (!stagingDir.mkdirs()) throw IOException("Không tạo được thư mục tạm để nhập model.")

            val selectedSources = uris.mapIndexed { index, uri ->
                val displayName = resolveDisplayNameFromUri(uri)
                    ?: throw IOException("Không đọc được tên tệp đã chọn.")
                val stagedFile = File(stagingDir, "source_${index}.bin")
                val input = if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
                    FileInputStream(File(uri.path!!))
                } else {
                    context.contentResolver.openInputStream(uri)
                } ?: throw IOException("Không mở được tệp: $displayName")
                input.use { source ->
                    FileOutputStream(stagedFile).use { target ->
                        source.copyTo(target)
                        target.fd.sync()
                    }
                }
                if (!stagedFile.isFile || stagedFile.length() <= 0L) {
                    throw IOException("Tệp rỗng hoặc không đọc được: $displayName")
                }
                displayName to stagedFile
            }

            val waiQnn = spec.id == ModelCatalogRegistry.ID_WAI15_QNN
            val nestedWai = if (waiQnn) {
                val archive = requireNotNull(selectedSources.singleOrNull()?.second) { "Chỉ chọn một ZIP WAI v15." }
                val nested = archive.length() == spec.downloadSizeBytes
                val expected = if (nested) ModelCatalogRegistry.WAI15_ARCHIVE_SHA
                    else "e8ea6c8614f8a3edb576ae0031f7a114c37c0e3c6b34ef17a9ced413481dba77"
                require((nested || archive.length() == 3_939_480_332L) && computeFileSha256(archive) == expected) {
                    "Chọn WAI15-QNN-SM8850.zip hoặc WAI15_QNN_v81.zip. Tệp bị thiếu hoặc không khớp SHA-256."
                }
                nested
            } else false
            val zipSources = selectedSources.filter { isZipFileHeader(it.second) }
            if (zipSources.isNotEmpty() && selectedSources.size != 1) {
                throw IOException("Hãy chọn gói ZIP riêng, không chọn kèm các tệp thành phần khác.")
            }
            val stagedSources = if (zipSources.isNotEmpty()) {
                val extractedDir = File(stagingDir, "zip_contents").apply { mkdirs() }
                val archive = zipSources.single().second
                if (nestedWai) {
                    // Stream the inner package, avoiding another 3.94 GB temporary file.
                    java.util.zip.ZipFile(archive).use { outer ->
                        val inner = requireNotNull(outer.getEntry("WAI15_QNN_v81.zip")) {
                            "Thiếu WAI15_QNN_v81.zip"
                        }
                        outer.getInputStream(inner).use { unzipStream(it, extractedDir, 4_500_000_000L, 32, false) }
                    }
                } else {
                    unzipPackageArchive(archive, extractedDir)
                }
                extractedDir.walkTopDown()
                    .filter { it.isFile }
                    .associateBy { it.name }
                    .map { (name, file) -> name to file }
                    .ifEmpty { throw IOException("Gói ZIP không chứa tệp model nào.") }
            } else {
                selectedSources
            }

            val mappingSources = if (zipSources.isNotEmpty()) {
                stagedSources.filter { (sourceName, _) ->
                    spec.requiredWeightFiles.any { candidate ->
                        val remoteName = candidate.remoteDownloadUrl
                            ?.substringBefore('?')
                            ?.substringAfterLast('/')
                        sourceName.equals(candidate.fileName, ignoreCase = true) ||
                            (!remoteName.isNullOrBlank() && sourceName.equals(remoteName, ignoreCase = true))
                    }
                }
            } else {
                stagedSources
            }
            if (mappingSources.isEmpty()) {
                throw IOException("Không tìm thấy tệp trọng số tương thích trong gói ZIP đã chọn.")
            }

            val modelDir = getModelDir(spec.id)
            val mappedFiles = linkedMapOf<String, Pair<com.example.modelcatalog.RequiredWeightFileSpec, File>>()
            mappingSources.forEach { (sourceName, stagedFile) ->
                val required = spec.requiredWeightFiles.firstOrNull { candidate ->
                    targetComponentFileName != null && candidate.fileName.equals(targetComponentFileName, ignoreCase = true)
                } ?: spec.requiredWeightFiles.firstOrNull { candidate ->
                    val remoteName = candidate.remoteDownloadUrl
                        ?.substringBefore('?')
                        ?.substringAfterLast('/')
                    sourceName.equals(candidate.fileName, ignoreCase = true) ||
                        (!remoteName.isNullOrBlank() && sourceName.equals(remoteName, ignoreCase = true))
                } ?: if (targetComponentFileName != null && uris.size == 1) {
                    spec.requiredWeightFiles.firstOrNull {
                        it.fileName.equals(targetComponentFileName, ignoreCase = true)
                    } ?: throw IOException("Không tìm thấy thành phần đích '$targetComponentFileName'.")
                } else if (spec.requiredWeightFiles.size == 1) {
                    spec.requiredWeightFiles.single()
                } else {
                    val alreadyMapped = mappedFiles.keys
                    val missingCandidates = spec.requiredWeightFiles.filter { candidate ->
                        candidate.fileName !in alreadyMapped &&
                            !(File(modelDir, candidate.fileName).let {
                                it.isFile && it.length() >= candidate.minValidSizeBytes
                            })
                    }
                    missingCandidates.singleOrNull()
                } ?: throw IOException(
                    "Không xác định được thành phần của tệp '$sourceName'. Tệp hợp lệ cho model này: " +
                        spec.requiredWeightFiles.joinToString { requiredFile ->
                            val remoteName = requiredFile.remoteDownloadUrl?.substringBefore('?')?.substringAfterLast('/')
                            if (remoteName.isNullOrBlank() || remoteName == requiredFile.fileName) {
                                requiredFile.fileName
                            } else {
                                "${requiredFile.fileName} (nguồn: $remoteName)"
                            }
                        }
                )

                if (stagedFile.length() < required.minValidSizeBytes) {
                    throw IOException(
                        "Tệp '$sourceName' quá nhỏ cho thành phần ${required.fileName} " +
                            "(tối thiểu ${required.minValidSizeBytes / 1024} KB)."
                    )
                }
                // A Klein 9B transformer replacement must be a real GGUF file.
                // Do this before touching the installed model so a wrong file cannot
                // invalidate the currently working package.
                if (spec.id == ModelCatalogRegistry.ID_FLUX2_KLEIN_9B &&
                    required.fileName == "dit.gguf") {
                    if (stagedFile.length() < 24L) {
                        throw IOException("GGUF Klein 9B quá nhỏ hoặc bị cắt cụt.")
                    }
                    val header = ByteArray(8)
                    val bytesRead = FileInputStream(stagedFile).use { it.read(header) }
                    val magic = if (bytesRead >= 4) String(header, 0, 4, Charsets.US_ASCII) else ""
                    val version = if (bytesRead >= 8) {
                        (header[4].toLong() and 0xffL) or
                            ((header[5].toLong() and 0xffL) shl 8) or
                            ((header[6].toLong() and 0xffL) shl 16) or
                            ((header[7].toLong() and 0xffL) shl 24)
                    } else 0L
                    if (magic != "GGUF" || version !in 2L..3L) {
                        throw IOException(
                            "Transformer không có header GGUF hợp lệ (cần magic GGUF, version 2 hoặc 3)."
                        )
                    }
                }
                if (mappedFiles.put(required.fileName, required to stagedFile) != null) {
                    throw IOException("Bạn đã chọn nhiều tệp cùng ánh xạ tới ${required.fileName}.")
                }
            }

            val missingAfterSelection = spec.requiredWeightFiles.filter { required ->
                required.fileName !in mappedFiles &&
                    !(File(modelDir, required.fileName).let {
                        it.isFile && it.length() >= required.minValidSizeBytes
                    })
            }
            if (missingAfterSelection.isNotEmpty()) {
                throw IOException(
                    "Model ${spec.displayName} cần đủ ${spec.requiredWeightFiles.size} thành phần. " +
                        "Bạn còn thiếu: ${missingAfterSelection.joinToString { it.fileName }}. " +
                        "Hãy chọn tất cả tệp còn thiếu trong một lần hoặc chọn gói ZIP đã giải nén đúng tên."
                )
            }

            // Commit staged files directly. Do not build an intermediate ZIP:
            // Qwen Image 2.1 Turbo is ~13.7 GB, larger than the old 12 GiB ZIP guard,
            // and ZIP repacking needlessly required several extra copies of the model.
            if (!modelDir.exists() && !modelDir.mkdirs()) {
                throw IOException("Không tạo được thư mục cài đặt model.")
            }

            // Remove the completion marker before replacing files so a partial import
            // can never be mistaken for an installed package.
            val markerFile = spec.ditMarkerFileName
                ?.takeIf { it.isNotBlank() }
                ?.let { File(modelDir, it) }
            if (markerFile?.exists() == true && !markerFile.delete()) {
                throw IOException("Không thể gỡ marker cũ trước khi cập nhật model.")
            }

            for ((required, source) in mappedFiles.values) {
                val targetFile = File(modelDir, required.fileName)
                val pendingFile = File(modelDir, "${required.fileName}.importing")
                if (pendingFile.exists() && !pendingFile.delete()) {
                    throw IOException("Không thể dọn tệp nhập dở: ${pendingFile.name}")
                }

                // Both source and destination are under modelsRootDir, so rename avoids
                // creating another 13+ GB copy on internal storage.
                if (!source.renameTo(pendingFile)) {
                    throw IOException("Không thể chuyển thành phần ${required.fileName} vào thư mục model.")
                }
                if (!pendingFile.isFile || pendingFile.length() < required.minValidSizeBytes) {
                    pendingFile.delete()
                    throw IOException("Tệp ${required.fileName} không đạt dung lượng tối thiểu sau khi chuyển.")
                }
                if (targetFile.exists() && !targetFile.delete()) {
                    pendingFile.delete()
                    throw IOException("Không thể thay thế tệp model cũ: ${targetFile.name}")
                }
                if (!pendingFile.renameTo(targetFile)) {
                    pendingFile.delete()
                    throw IOException("Không thể hoàn tất cài đặt tệp: ${targetFile.name}")
                }
            }

            val stillMissing = spec.requiredWeightFiles.filter { required ->
                val file = File(modelDir, required.fileName)
                !file.isFile || file.length() < required.minValidSizeBytes
            }
            if (stillMissing.isNotEmpty()) {
                throw IOException(
                    "Chưa đủ thành phần để hoàn tất ${spec.displayName}: " +
                        stillMissing.joinToString { it.fileName }
                )
            }

            if (markerFile != null && !markerFile.exists() && !markerFile.createNewFile()) {
                throw IOException("Không thể tạo marker hoàn tất gói DiT.")
            }

            val report = verifyModelInstallationOnDisk(spec, modelDir)
            if (!report.isValid) {
                throw IOException(report.failureReason ?: "Không xác minh được gói model sau khi nhập.")
            }

            val fileHashes = mutableMapOf<String, String>()
            val fileSizes = mutableMapOf<String, Long>()
            for (required in spec.requiredWeightFiles) {
                val file = File(modelDir, required.fileName)
                fileSizes[required.fileName] = file.length()
                if (file.length() <= 32L * 1024L * 1024L) {
                    fileHashes[required.fileName] = computeFileSha256(file)
                }
            }
            writeVerifiedManifest(modelDir, spec, fileHashes, fileSizes)

            val primaryFile = File(modelDir, spec.requiredWeightFiles.first().fileName)
            val sha256 = fileHashes[primaryFile.name] ?: report.primarySha256 ?: ""
            dao.upsertInstalledModel(
                InstalledModelEntity(
                    modelId = spec.id,
                    version = "${spec.version} (Imported)",
                    installState = ModelInstallState.INSTALLED.name,
                    downloadedBytes = report.totalVerifiedBytes,
                    totalBytes = report.totalVerifiedBytes,
                    localDirPath = modelDir.absolutePath,
                    verifiedSha256 = sha256,
                    sourceUrl = "local-import://${uris.size}-files",
                    licenseName = spec.licenseName,
                    installedFormat = spec.fileFormat,
                    hasQnnContextBinary = spec.requiresVerifiedQnnContextBinary,
                    installedAt = System.currentTimeMillis()
                )
            )
            updateDownloadState(
                spec.id,
                ActiveDownloadState(
                    modelId = spec.id,
                    state = ModelInstallState.INSTALLED,
                    downloadedBytes = report.totalVerifiedBytes,
                    totalBytes = report.totalVerifiedBytes,
                    progressPercent = 100,
                    verifiedSha256 = sha256,
                    checksumStatus = ChecksumVerificationStatus.LOCAL_MANIFEST_SIZE_AND_HASH
                )
            )
            Result.success(sha256)
        } catch (error: Exception) {
            updateDownloadState(
                spec.id,
                ActiveDownloadState(
                    modelId = spec.id,
                    state = ModelInstallState.ERROR,
                    errorMessage = error.message,
                    failureCategory = RuntimeFailureReason.CORRUPTED_FILE
                )
            )
            Result.failure(error)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    private fun resolveDisplayNameFromUri(uri: Uri): String? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return uri.path?.let { File(it).name }
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun isZipFileHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return try {
            val magic = ByteArray(4)
            FileInputStream(file).use { it.read(magic) }
            magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte() &&
                magic[2] == 0x03.toByte() && magic[3] == 0x04.toByte()
        } catch (_: Exception) {
            false
        }
    }

    fun writeVerifiedManifest(
        modelDir: File,
        spec: AiModelSpec,
        fileHashes: Map<String, String>,
        fileSizes: Map<String, Long>,
        checksumStatus: ChecksumVerificationStatus = ChecksumVerificationStatus.LOCAL_MANIFEST_SIZE_AND_HASH
    ) {
        val hashesObj = JSONObject()
        fileHashes.forEach { (k, v) -> hashesObj.put(k, v) }
        val sizesObj = JSONObject()
        fileSizes.forEach { (k, v) -> sizesObj.put(k, v) }

        val manifestObj = JSONObject().apply {
            put("modelId", spec.id)
            put("displayName", spec.displayName)
            put("version", spec.version)
            put("developer", spec.developer)
            put("localDreamBackendType", spec.localDreamBackendType)
            put("sourceUrl", spec.officialSourceUrl)
            put("license", spec.licenseName)
            put("installedFormat", spec.fileFormat)
            put("checksumVerificationStatus", checksumStatus.name)
            put("checksumVerificationBadge", checksumStatus.badgeVi)
            put("sha256", fileHashes.values.firstOrNull() ?: "")
            put("filesSha256", hashesObj)
            put("filesSize", sizesObj)
            put("installedAt", System.currentTimeMillis())
        }
        File(modelDir, "model_manifest.json").writeText(manifestObj.toString(2))
    }

    /**
     * Avoid re-reading multi-GB transformer files on every UI/state refresh.
     * The first digest is computed by an IO verification caller; later checks
     * reuse it while the canonical path, file size and modification time match.
     */
    private fun computeFileSha256Cached(file: File): String {
        val canonicalPath = file.canonicalPath
        val lock = fileDigestLocks.computeIfAbsent(canonicalPath) { Any() }
        return synchronized(lock) {
            val length = file.length()
            val lastModified = file.lastModified()
            fileDigestCache[canonicalPath]?.let { entry ->
                if (entry.length == length && entry.lastModified == lastModified) {
                    return@synchronized entry.sha256
                }
            }

            val digest = computeFileSha256(file)
            if (file.isFile && file.length() == length &&
                file.lastModified() == lastModified) {
                fileDigestCache[canonicalPath] = FileDigestCacheEntry(
                    length = length,
                    lastModified = lastModified,
                    sha256 = digest
                )
            } else {
                fileDigestCache.remove(canonicalPath)
            }
            digest
        }
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(8192)
            var read: Int
            while (fis.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun updateDownloadState(modelId: String, newState: ActiveDownloadState) {
        _downloadStates.update { current -> current + (modelId to newState) }
    }
}
