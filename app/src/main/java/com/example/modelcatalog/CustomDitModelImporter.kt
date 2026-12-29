package com.example.modelcatalog

import org.json.JSONArray
import org.json.JSONObject

data class CustomDitImportPlan(
    val spec: AiModelSpec,
    val sourceNameToRuntimeName: Map<String, String>,
    val persistedDefinition: String,
    val checks: List<String>
)

/**
 * Builds a user-owned model profile on top of an already compiled MyAI DiT
 * pipeline. This deliberately does not claim to load arbitrary architectures.
 *
 * Manifest format: myai-custom-dit-v1
 * {
 *   "format": "myai-custom-dit-v1",
 *   "displayName": "My Qwen fine-tune",
 *   "templateModelId": "qwen_image_2_1",
 *   "files": [
 *     {"sourceName":"my-transformer.safetensors","destination":"dit.safetensors"}
 *   ]
 * }
 */
object CustomDitModelImporter {
    private const val FORMAT = "myai-custom-dit-v1"
    private const val MAX_MANIFEST_BYTES = 128 * 1024

    fun analyze(manifestText: String): Result<CustomDitImportPlan> = runCatching {
        require(manifestText.toByteArray(Charsets.UTF_8).size <= MAX_MANIFEST_BYTES) {
            "Manifest Custom Model vượt quá 128 KB."
        }
        val json = JSONObject(manifestText)
        require(json.optString("format") == FORMAT) {
            "Manifest không đúng định dạng '$FORMAT'."
        }
        val displayName = json.optString("displayName").trim()
        require(displayName.length in 2..80) { "Tên Custom Model phải có từ 2 đến 80 ký tự." }
        val templateId = json.optString("templateModelId").trim()
        val template = ModelCatalogRegistry.findById(templateId)
            ?: throw IllegalArgumentException("Không tìm thấy model profile mẫu '$templateId' trong MyAI.")
        require(template.localDreamBackendType in SUPPORTED_DIT_BACKENDS &&
            template.runtimeFamily == ModelRuntimeFamily.DIT_NPU
        ) {
            "Chỉ được dùng profile DiT đã có runtime trong MyAI (Klein, Z-Image, Qwen Image hoặc Krea)."
        }

        val fileArray = json.optJSONArray("files")
            ?: throw IllegalArgumentException("Manifest thiếu mảng 'files'.")
        require(fileArray.length() == template.requiredWeightFiles.size) {
            "Profile '${template.displayName}' yêu cầu đúng ${template.requiredWeightFiles.size} thành phần runtime."
        }

        val sourceToTarget = linkedMapOf<String, String>()
        val targetToSource = linkedMapOf<String, String>()
        val minimumSizes = mutableMapOf<String, Long>()
        val hashes = mutableMapOf<String, String>()
        for (index in 0 until fileArray.length()) {
            val item = fileArray.optJSONObject(index)
                ?: throw IllegalArgumentException("Thành phần số ${index + 1} không hợp lệ.")
            val sourceName = item.optString("sourceName").trim()
            val destination = item.optString("destination").trim()
            require(isSafeFileName(sourceName)) { "Tên file nguồn không an toàn: '$sourceName'." }
            require(isSafeFileName(destination)) { "Tên file đích không an toàn: '$destination'." }
            require(sourceName !in sourceToTarget) { "Trùng tên file nguồn '$sourceName'." }
            require(destination !in targetToSource) { "Trùng thành phần đích '$destination'." }
            val required = template.requiredWeightFiles.firstOrNull { it.fileName == destination }
                ?: throw IllegalArgumentException("Backend không yêu cầu thành phần '$destination'.")
            // Do not inherit a built-in checkpoint's byte-size floor: custom
            // fine-tunes/quantized variants can be legitimately much smaller.
            // A non-empty file is staged; the native loader is the compatibility test.
            val minimum = item.optLong("minSizeBytes", 1L)
            require(minimum > 0L) {
                "Ngưỡng dung lượng của '$destination' phải lớn hơn 0 byte."
            }
            val sha = item.optString("sha256").trim().lowercase()
            require(sha.isEmpty() || sha.matches(Regex("[a-f0-9]{64}"))) {
                "SHA-256 của '$destination' phải gồm đúng 64 ký tự hex."
            }
            sourceToTarget[sourceName] = destination
            targetToSource[destination] = sourceName
            minimumSizes[destination] = minimum
            if (sha.isNotEmpty()) hashes[destination] = sha
        }
        val missing = template.requiredWeightFiles.map { it.fileName }.filterNot(targetToSource::containsKey)
        require(missing.isEmpty()) { "Manifest còn thiếu thành phần: ${missing.joinToString()}." }

        val slug = displayName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(32)
            .ifBlank { "model" }
        val suffix = Integer.toHexString("$templateId:$displayName".hashCode())
        val id = "custom_${slug}_$suffix"
        val requiredFiles = template.requiredWeightFiles.map { required ->
            required.copy(
                minValidSizeBytes = minimumSizes.getValue(required.fileName),
                remoteDownloadUrl = "custom://${targetToSource.getValue(required.fileName)}",
                expectedSha256 = hashes[required.fileName]
            )
        }
        val spec = template.copy(
            id = id,
            displayName = displayName,
            version = "custom-v1",
            developer = "Người dùng",
            baseModelAuthor = template.baseModelAuthor,
            architecture = "Custom DiT • profile ${template.id} • ${template.localDreamBackendType}",
            // Keep the template's catalog estimate for storage planning; it is
            // explicitly an estimate, not a compatibility gate or actual file size.
            downloadSizeBytes = template.downloadSizeBytes,
            approximateSizeLabel = "Ước tính theo profile: ${template.approximateSizeLabel}",
            officialSourceUrl = "local://custom-model",
            downloadPackageUrl = "local://custom-model/$id",
            isZipArchive = false,
            multiFilePackageEntries = sourceToTarget.map { (source, destination) -> "$source|$destination" },
            licenseName = json.optString("license", "Theo giấy phép của model gốc"),
            requiresAuthToken = false,
            requiredWeightFiles = requiredFiles,
            technicalNotes = "Custom model do người dùng nhập. Dùng pipeline đã biên dịch '${template.localDreamBackendType}'; không thay đổi native runtime.",
            searchKeywords = (template.searchKeywords + listOf("custom", "user model", displayName)).distinct()
        )
        val persisted = JSONObject(manifestText).put("id", id).put("templateModelId", templateId).toString()
        CustomDitImportPlan(
            spec = spec,
            sourceNameToRuntimeName = sourceToTarget,
            persistedDefinition = persisted,
            checks = listOf(
                "Đã xác định profile runtime: ${template.displayName}.",
                "Đã ánh xạ đủ ${requiredFiles.size} thành phần bắt buộc, không trùng tên.",
                "Đã kiểm tra ánh xạ file và SHA-256 nếu được khai báo; dung lượng chỉ cần > 0 byte.",
                "Đây là fine-tune/biến thể dùng pipeline có sẵn; không phải backend kiến trúc tùy ý."
            )
        )
    }

    /**
     * Conservative filename-based detection for complete, known MyAI DiT packages.
     * Ambiguous or incomplete packages are rejected rather than assigned a guessed pipeline.
     */
    fun analyzeSelectedFiles(fileNames: List<String>): Result<CustomDitImportPlan> = runCatching {
        val selected = fileNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(selected.isNotEmpty()) { "Chưa chọn tệp model." }
        require(selected.size == fileNames.size) { "Danh sách tệp có tên trống hoặc trùng lặp." }

        data class Candidate(val spec: AiModelSpec, val mapping: Map<String, String>)
        val candidates = ModelCatalogRegistry.allModels
            .filter { it.runtimeFamily == ModelRuntimeFamily.DIT_NPU &&
                it.localDreamBackendType in SUPPORTED_DIT_BACKENDS && it.requiredWeightFiles.isNotEmpty() }
            .mapNotNull { spec ->
                val mapping = linkedMapOf<String, String>()
                for (required in spec.requiredWeightFiles) {
                    val remoteName = required.remoteDownloadUrl?.substringBefore('?')
                        ?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    val matches = selected.filter { source ->
                        source.equals(required.fileName, ignoreCase = true) ||
                            (!remoteName.isNullOrBlank() && source.equals(remoteName, ignoreCase = true))
                    }
                    if (matches.size != 1) return@mapNotNull null
                    mapping[matches.single()] = required.fileName
                }
                if (mapping.size == selected.size) Candidate(spec, mapping) else null
            }
        require(candidates.isNotEmpty()) {
            "Chưa nhận diện được gói hoàn chỉnh. Tên file không khớp chính xác với thành phần DiT MyAI hỗ trợ; không tự gán sai pipeline."
        }
        require(candidates.size == 1) {
            "Nhiều pipeline cùng khớp tên file. Cần đối chiếu metadata/tensor để phân biệt; MyAI không tự chọn ngẫu nhiên."
        }
        val candidate = candidates.single()
        val files = JSONArray()
        candidate.mapping.forEach { (source, destination) ->
            files.put(JSONObject().put("sourceName", source).put("destination", destination).put("minSizeBytes", 1L))
        }
        val manifest = JSONObject()
            .put("format", FORMAT)
            .put("displayName", candidate.spec.displayName + " · Custom")
            .put("templateModelId", candidate.spec.id)
            .put("files", files)
            .toString()
        analyze(manifest).getOrThrow()
    }
    fun restore(manifestText: String): Result<AiModelSpec> =
        runCatching {
            val json = JSONObject(manifestText)
            if (json.optString("format") == OpenModelProfile.FORMAT) OpenModelProfile.read(json).spec()
            else analyze(manifestText).getOrThrow().spec
        }

    private fun isSafeFileName(value: String): Boolean =
        value.isNotBlank() && value.length <= 180 &&
            value == value.substringAfterLast('/') &&
            value == value.substringAfterLast('\\') &&
            value != "." && value != ".." &&
            !value.contains("..") &&
            value.none { it.isISOControl() }

    private val SUPPORTED_DIT_BACKENDS = setOf("klein", "flux3klein", "zimage", "qwen21", "krea2turbo")
}
