package com.example.modelcatalog

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class HuggingFaceArchitecture(val label: String) {
    SD15("SD 1.5"),
    SDXL("SDXL"),
    FLUX_DIT("FLUX / DiT"),
    GGUF("GGUF")
}

data class HuggingFaceImportFile(
    val repositoryPath: String,
    val destinationName: String,
    val sizeBytes: Long
)

data class HuggingFaceModelImportPlan(
    val spec: AiModelSpec,
    val repositoryUrl: String,
    val repositoryId: String,
    val revision: String,
    val files: List<HuggingFaceImportFile>,
    val checks: List<String>,
    val persistedDefinition: String
)

/**
 * Imports only repositories that match a real Local Dream runtime layout.
 *
 * SD 1.5 and SDXL may be detected from their exact precompiled MNN/QNN file
 * names. FLUX/DiT and GGUF repositories must publish a myai-localdream.json
 * manifest because a GGUF file alone does not identify the correct DiT engine,
 * tokenizer, VAE, or language-model components.
 *
 * A regular Diffusers/ComfyUI checkpoint is never silently relabelled as an
 * executable Local Dream model.
 */
object HuggingFaceModelImporter {
    private const val MANIFEST_NAME = "myai-localdream.json"
    private const val MANIFEST_FORMAT = "myai-localdream-model-v1"
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .build()

    private data class RepoIdentity(
        val owner: String,
        val name: String,
        val revision: String
    ) {
        val repositoryId: String get() = "$owner/$name"
        val pageUrl: String get() = "https://huggingface.co/$repositoryId"
    }

    private data class RemoteFile(val path: String, val sizeBytes: Long)

    suspend fun analyze(
        repositoryUrl: String,
        architecture: HuggingFaceArchitecture,
        accessToken: String = ""
    ): Result<HuggingFaceModelImportPlan> = withContext(Dispatchers.IO) {
        runCatching {
            val identity = parseRepositoryUrl(repositoryUrl)
            val token = accessToken.trim().takeIf { it.isNotEmpty() }
            val treeUrl = "https://huggingface.co/api/models/${identity.repositoryId}/tree/${encodePath(identity.revision)}?recursive=true&expand=false&limit=1000"
            val treeResponse = get(treeUrl, token)
            if (treeResponse.code == 401 || treeResponse.code == 403) {
                throw SecurityException("Kho Hugging Face bị giới hạn quyền truy cập. Hãy nhập Hugging Face Read Token có quyền đọc repository.")
            }
            if (treeResponse.code !in 200..299) {
                throw IOException("Không đọc được danh sách file Hugging Face (HTTP ${treeResponse.code}).")
            }

            val repoFiles = parseTree(treeResponse.body)
            require(repoFiles.isNotEmpty()) { "Repository không chứa file model có thể đọc được." }

            val manifestUrl = "https://huggingface.co/${identity.repositoryId}/resolve/${encodePath(identity.revision)}/$MANIFEST_NAME"
            val manifestResponse = get(manifestUrl, token)
            val definition = when (manifestResponse.code) {
                200 -> buildDefinitionFromManifest(
                    JSONObject(manifestResponse.body),
                    identity,
                    architecture,
                    repoFiles,
                    token != null
                )
                404 -> buildDefinitionFromKnownFiles(identity, architecture, repoFiles, token != null)
                401, 403 -> throw SecurityException("Không thể đọc manifest của repository (HTTP ${manifestResponse.code}). Kiểm tra quyền Read Token.")
                else -> throw IOException("Không thể kiểm tra manifest Hugging Face (HTTP ${manifestResponse.code}).")
            }

            val spec = buildSpec(definition)
            val mappedFiles = readDefinitionFiles(definition)
            val checks = listOf(
                "Repository Hugging Face được truy cập và đã đọc danh sách file.",
                "Kiến trúc ${architecture.label} khớp backend Local Dream: ${spec.localDreamBackendType}.",
                "Đã đối chiếu đủ ${spec.requiredWeightFiles.size} thành phần bắt buộc: ${spec.requiredWeightFiles.joinToString { it.fileName }}.",
                "Tổng dung lượng tải dự kiến: ${spec.approximateSizeLabel}.",
                "Chỉ tải trọng số đúng định dạng runtime; không tự chuyển đổi checkpoint .safetensors/.ckpt chưa biên dịch."
            )
            HuggingFaceModelImportPlan(
                spec = spec,
                repositoryUrl = identity.pageUrl,
                repositoryId = identity.repositoryId,
                revision = identity.revision,
                files = mappedFiles,
                checks = checks,
                persistedDefinition = definition.toString()
            )
        }
    }

    fun restoreSpec(persistedDefinition: String): Result<AiModelSpec> = runCatching {
        buildSpec(JSONObject(persistedDefinition))
    }

    private fun parseRepositoryUrl(raw: String): RepoIdentity {
        val uri = Uri.parse(raw.trim())
        require(uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("huggingface.co", ignoreCase = true)
        ) { "Hãy nhập URL repository chính thức dạng https://huggingface.co/owner/model-name." }
        val segments = uri.pathSegments
        require(segments.size >= 2) { "URL cần có đủ owner và model-name." }
        val owner = segments[0].trim()
        val name = segments[1].removeSuffix(".git").trim()
        require(owner.matches(Regex("[A-Za-z0-9_.-]{1,96}")) &&
            name.matches(Regex("[A-Za-z0-9_.-]{1,96}"))
        ) { "Owner hoặc tên repository không hợp lệ." }
        val revision = if (segments.size >= 4 && segments[2] == "tree") {
            segments.drop(3).joinToString("/").trim()
        } else {
            "main"
        }
        require(revision.isNotBlank() && !revision.contains("..")) { "Revision của repository không hợp lệ." }
        return RepoIdentity(owner, name, revision)
    }

    private data class HttpText(val code: Int, val body: String)

    private fun get(url: String, token: String?): HttpText {
        val builder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", "MyAI-Next-Android/2.0")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        client.newCall(builder.build()).execute().use { response ->
            return HttpText(response.code, response.body?.string().orEmpty())
        }
    }

    private fun parseTree(body: String): List<RemoteFile> {
        val array = JSONArray(body)
        val files = mutableListOf<RemoteFile>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("type", "file") != "file") continue
            val path = item.optString("path").trim()
            val size = item.optLong("size", 0L)
            if (path.isNotBlank() && size > 0L && !path.startsWith("/") &&
                !path.split('/').any { it == ".." || it.isBlank() }
            ) {
                files.add(RemoteFile(path, size))
            }
        }
        return files
    }

    private fun buildDefinitionFromManifest(
        manifest: JSONObject,
        identity: RepoIdentity,
        architecture: HuggingFaceArchitecture,
        repoFiles: List<RemoteFile>,
        requiresAuth: Boolean
    ): JSONObject {
        val format = manifest.optString("format", manifest.optString("schema"))
        require(format == MANIFEST_FORMAT) {
            "Manifest $MANIFEST_NAME chưa đúng format '$MANIFEST_FORMAT'."
        }
        val backendType = manifest.optString("backendType").trim().lowercase()
        validateBackendForArchitecture(backendType, architecture)
        val template = templateForBackend(backendType)
        val fileArray = manifest.optJSONArray("files")
            ?: throw IllegalArgumentException("Manifest thiếu mảng 'files'.")
        val remoteByPath = repoFiles.associateBy { it.path }
        val mappings = mutableMapOf<String, RemoteFile>()
        for (i in 0 until fileArray.length()) {
            val item = fileArray.optJSONObject(i) ?: continue
            val path = item.optString("path").trim()
            val destination = item.optString("destination").trim()
            require(isSafeRepositoryPath(path)) { "Đường dẫn file không an toàn trong manifest: $path" }
            require(destination.isNotBlank() && destination == destination.substringAfterLast('/') &&
                !destination.contains("..")
            ) { "Tên file đích không an toàn: $destination" }
            require(destination !in mappings) { "Manifest khai báo trùng file đích: $destination" }
            val remote = remoteByPath[path]
                ?: throw IllegalArgumentException("Manifest khai báo '$path' nhưng file không tồn tại trong repository.")
            mappings[destination] = remote
        }
        val requiredNames = template.requiredWeightFiles.map { it.fileName }.toSet()
        val missing = requiredNames - mappings.keys
        require(missing.isEmpty()) {
            "Repository thiếu thành phần runtime bắt buộc: ${missing.sorted().joinToString()}."
        }
        if (architecture == HuggingFaceArchitecture.GGUF) {
            require(mappings.keys.any { it.endsWith(".gguf", ignoreCase = true) }) {
                "Bạn chọn GGUF nhưng manifest không ánh xạ file .gguf nào."
            }
        }
        return definitionJson(
            identity = identity,
            architecture = architecture,
            backendType = backendType,
            displayName = manifest.optString("displayName", identity.name).ifBlank { identity.name },
            licenseName = manifest.optString("license", template.licenseName).ifBlank { template.licenseName },
            mappings = mappings,
            requiresAuth = requiresAuth
        )
    }

    private fun buildDefinitionFromKnownFiles(
        identity: RepoIdentity,
        architecture: HuggingFaceArchitecture,
        repoFiles: List<RemoteFile>,
        requiresAuth: Boolean
    ): JSONObject {
        require(architecture == HuggingFaceArchitecture.SD15 || architecture == HuggingFaceArchitecture.SDXL) {
            "Repository FLUX/DiT hoặc GGUF cần file $MANIFEST_NAME để xác định đúng pipeline, tokenizer, VAE và backend. " +
                "Một file GGUF riêng lẻ không đủ để nạp model."
        }

        val candidateBackendTypes = when (architecture) {
            HuggingFaceArchitecture.SD15 -> listOf("sd15cpu", "sd15npu")
            HuggingFaceArchitecture.SDXL -> listOf("sdxl")
            else -> emptyList()
        }
        val matches = candidateBackendTypes.mapNotNull { backendType ->
            val template = templateForBackend(backendType)
            val mapping = mutableMapOf<String, RemoteFile>()
            for (required in template.requiredWeightFiles) {
                val candidates = repoFiles.filter { it.path == required.fileName || it.path.endsWith("/${required.fileName}") }
                if (candidates.size != 1) {
                    mapping.clear()
                    break
                }
                mapping[required.fileName] = candidates.single()
            }
            if (mapping.size == template.requiredWeightFiles.size) backendType to mapping else null
        }
        require(matches.size == 1) {
            val expected = candidateBackendTypes.joinToString(" hoặc ") { type ->
                templateForBackend(type).requiredWeightFiles.joinToString { it.fileName }
            }
            "Không tìm thấy duy nhất một bộ file Local Dream đã biên dịch cho ${architecture.label}. " +
                "Cần các file runtime chính xác: $expected. Checkpoint .safetensors/.ckpt gốc không thể dùng trực tiếp."
        }
        val (backendType, mapping) = matches.single()
        return definitionJson(
            identity = identity,
            architecture = architecture,
            backendType = backendType,
            displayName = identity.name,
            licenseName = templateForBackend(backendType).licenseName,
            mappings = mapping,
            requiresAuth = requiresAuth
        )
    }

    private fun definitionJson(
        identity: RepoIdentity,
        architecture: HuggingFaceArchitecture,
        backendType: String,
        displayName: String,
        licenseName: String,
        mappings: Map<String, RemoteFile>,
        requiresAuth: Boolean
    ): JSONObject {
        val files = JSONArray()
        mappings.toSortedMap().forEach { (destination, remote) ->
            files.put(
                JSONObject()
                    .put("path", remote.path)
                    .put("destination", destination)
                    .put("sizeBytes", remote.sizeBytes)
            )
        }
        val safeSlug = "${identity.owner}_${identity.name}"
            .lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .take(42)
        val suffix = Integer.toHexString(identity.repositoryId.hashCode()).takeLast(6)
        return JSONObject()
            .put("schemaVersion", 1)
            .put("repositoryId", identity.repositoryId)
            .put("repositoryUrl", identity.pageUrl)
            .put("revision", identity.revision)
            .put("architecture", architecture.name)
            .put("backendType", backendType)
            .put("displayName", displayName)
            .put("licenseName", licenseName)
            .put("requiresAuthToken", requiresAuth)
            .put("id", "hf_${safeSlug}_$suffix")
            .put("files", files)
    }

    private fun buildSpec(definition: JSONObject): AiModelSpec {
        require(definition.optInt("schemaVersion", 0) == 1) { "Phiên bản metadata Hugging Face không được hỗ trợ." }
        val repositoryId = definition.getString("repositoryId")
        val revision = definition.optString("revision", "main")
        val backendType = definition.getString("backendType").lowercase()
        val architecture = HuggingFaceArchitecture.valueOf(definition.getString("architecture"))
        validateBackendForArchitecture(backendType, architecture)
        val template = templateForBackend(backendType)
        val fileArray = definition.getJSONArray("files")
        val fileMappings = linkedMapOf<String, RemoteFile>()
        for (i in 0 until fileArray.length()) {
            val item = fileArray.getJSONObject(i)
            val destination = item.getString("destination")
            val path = item.getString("path")
            val size = item.getLong("sizeBytes")
            require(isSafeRepositoryPath(path) && destination == destination.substringAfterLast('/') &&
                !destination.contains("..") && size > 0L
            ) { "Metadata model chứa đường dẫn hoặc dung lượng file không an toàn." }
            fileMappings[destination] = RemoteFile(path, size)
        }
        val missing = template.requiredWeightFiles.map { it.fileName }.toSet() - fileMappings.keys
        require(missing.isEmpty()) { "Metadata model bị thiếu file: ${missing.sorted().joinToString()}." }

        val entries = template.requiredWeightFiles.map { required ->
            val remote = fileMappings.getValue(required.fileName)
            "${repositoryId}/resolve/${encodePath(revision)}/${encodeRepositoryFile(remote.path)}|${required.fileName}"
        }
        val remoteFirst = entries.first().substringBefore('|')
        val totalBytes = template.requiredWeightFiles.sumOf { fileMappings.getValue(it.fileName).sizeBytes }
        val requiredFiles = template.requiredWeightFiles.map { required ->
            required.copy(
                minValidSizeBytes = maxOf(required.minValidSizeBytes, fileMappings.getValue(required.fileName).sizeBytes)
            )
        }
        return template.copy(
            id = definition.optString("id"),
            displayName = definition.optString("displayName", repositoryId.substringAfter('/')),
            version = revision,
            developer = repositoryId.substringBefore('/'),
            baseModelAuthor = repositoryId.substringBefore('/'),
            architecture = "Hugging Face ${architecture.label} • Local Dream $backendType",
            downloadSizeBytes = totalBytes,
            approximateSizeLabel = formatBytes(totalBytes),
            officialSourceUrl = "https://huggingface.co/$repositoryId",
            downloadPackageUrl = "https://huggingface.co/$remoteFirst",
            isZipArchive = false,
            multiFilePackageEntries = entries,
            licenseName = definition.optString("licenseName", template.licenseName),
            requiresAuthToken = definition.optBoolean("requiresAuthToken", false),
            requiredWeightFiles = requiredFiles,
            technicalNotes = "Nhập từ Hugging Face $repositoryId@$revision. Đã đối chiếu manifest và file bắt buộc với backend Local Dream $backendType.",
            searchKeywords = (template.searchKeywords + listOf("huggingface", repositoryId, architecture.label)).distinct()
        )
    }

    private fun readDefinitionFiles(definition: JSONObject): List<HuggingFaceImportFile> {
        val array = definition.getJSONArray("files")
        return (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            HuggingFaceImportFile(
                repositoryPath = item.getString("path"),
                destinationName = item.getString("destination"),
                sizeBytes = item.getLong("sizeBytes")
            )
        }
    }

    private fun validateBackendForArchitecture(
        backendType: String,
        architecture: HuggingFaceArchitecture
    ) {
        val allowed = when (architecture) {
            HuggingFaceArchitecture.SD15 -> setOf("sd15cpu", "sd15npu")
            HuggingFaceArchitecture.SDXL -> setOf("sdxl")
            HuggingFaceArchitecture.FLUX_DIT, HuggingFaceArchitecture.GGUF ->
                setOf("klein", "zimage", "qwen21", "krea2turbo")
        }
        require(backendType in allowed) {
            "Backend '$backendType' không phù hợp với kiến trúc ${architecture.label}."
        }
        if (architecture == HuggingFaceArchitecture.GGUF) {
            require(templateForBackend(backendType).requiredWeightFiles.any { it.fileName.endsWith(".gguf", true) }) {
                "Backend '$backendType' không có thành phần GGUF trong layout runtime."
            }
        }
    }

    private fun templateForBackend(backendType: String): AiModelSpec {
        return ModelCatalogRegistry.allModels.firstOrNull { it.localDreamBackendType == backendType }
            ?: throw IllegalArgumentException("MyAI chưa có pipeline Local Dream cho backend '$backendType'.")
    }

    private fun isSafeRepositoryPath(path: String): Boolean =
        path.isNotBlank() && !path.startsWith("/") && '\\' !in path &&
            path.split('/').none { it.isBlank() || it == "." || it == ".." }

    private fun encodePath(value: String): String = Uri.encode(value).replace("%2F", "/")

    private fun encodeRepositoryFile(path: String): String =
        path.split('/').joinToString("/") { Uri.encode(it) }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> "${"%.2f".format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
        bytes >= 1024L * 1024L -> "${"%.0f".format(bytes / (1024.0 * 1024.0))} MB"
        else -> "$bytes bytes"
    }
}
