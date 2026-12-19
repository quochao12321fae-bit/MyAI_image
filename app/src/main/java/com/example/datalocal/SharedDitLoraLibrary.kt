package com.example.datalocal

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Single on-device LoRA store shared by Qwen Image 2.1 Base and Turbo.
 *
 * This class owns the canonical adapter bytes and per-model activation settings.
 * A caller must run the existing Safetensors/tensor validator before register().
 * UNKNOWN and EXPERIMENTAL adapters are never silently promoted to VERIFIED.
 */
enum class SharedLoraModel(val id: String) {
    QWEN_IMAGE_2_1_BASE("qwen_image_2_1"),
    QWEN_IMAGE_2_1_TURBO("qwen_image_2_1_turbo")
}

enum class SharedLoraStatus {
    VERIFIED, EXPERIMENTAL, MODEL_SPECIFIC, UNKNOWN, INCOMPATIBLE
}

data class SharedLoraRecord(
    val id: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long,
    val compatibleModels: Set<SharedLoraModel>,
    val status: SharedLoraStatus,
    val explanation: String,
    val enabledModels: Set<SharedLoraModel> = emptySet(),
    val strengthByModel: Map<SharedLoraModel, Float> = emptyMap()
)

/**
 * Canonical shared store. Pass context.filesDir/shared_dit_loras as root.
 * Adapter files are content-addressed by SHA-256, so importing the same bytes
 * from either model does not create a second physical copy.
 */
class SharedDitLoraLibrary(private val root: File) {
    private val adaptersDir = File(root, "adapters")
    private val indexFile = File(root, "library.json")

    @Synchronized
    fun list(): List<SharedLoraRecord> = readIndex().values.sortedBy { it.fileName.lowercase() }

    @Synchronized
    fun register(
        source: File,
        compatibleModels: Set<SharedLoraModel>,
        status: SharedLoraStatus,
        explanation: String,
        validator: (File) -> Unit
    ): SharedLoraRecord {
        if (!source.isFile || !source.name.endsWith(".safetensors", true)) {
            throw IOException("Chỉ chấp nhận tệp LoRA .safetensors hợp lệ.")
        }
        if (compatibleModels.isEmpty() || status == SharedLoraStatus.INCOMPATIBLE) {
            throw IOException("LoRA phải có ít nhất một model đích hợp lệ.")
        }
        if (status == SharedLoraStatus.VERIFIED && compatibleModels.size != 2) {
            throw IOException("Chỉ adapter đã kiểm thử trên cả Base và Turbo mới được gắn VERIFIED.")
        }
        validator(source)
        val digest = sha256(source)
        if (!adaptersDir.exists() && !adaptersDir.mkdirs()) {
            throw IOException("Không tạo được thư viện LoRA dùng chung.")
        }
        val extensionless = source.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(90).ifBlank { "adapter" }
        val destination = File(adaptersDir, "$extensionless-$digest.safetensors")
        if (!destination.exists()) {
            val temporary = File(adaptersDir, destination.name + ".part")
            source.inputStream().use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            if (sha256(temporary) != digest) {
                temporary.delete()
                throw IOException("SHA-256 thay đổi trong lúc sao chép LoRA.")
            }
            if (!temporary.renameTo(destination)) {
                temporary.delete()
                throw IOException("Không thể lưu adapter vào thư viện dùng chung.")
            }
        }
        val old = readIndex()[digest]
        val record = SharedLoraRecord(
            id = digest,
            fileName = destination.name,
            sha256 = digest,
            sizeBytes = destination.length(),
            compatibleModels = compatibleModels,
            status = status,
            explanation = explanation,
            enabledModels = old?.enabledModels.orEmpty().intersect(compatibleModels),
            strengthByModel = old?.strengthByModel.orEmpty().filterKeys { it in compatibleModels }
        )
        val all = readIndex().toMutableMap()
        all[digest] = record
        writeIndex(all)
        return record
    }

    @Synchronized
    fun setEnabled(id: String, model: SharedLoraModel, enabled: Boolean): SharedLoraRecord {
        val records = readIndex().toMutableMap()
        val item = records[id] ?: throw IOException("Không tìm thấy LoRA trong thư viện.")
        if (model !in item.compatibleModels || item.status == SharedLoraStatus.INCOMPATIBLE) {
            throw IOException("LoRA này không tương thích với ${model.id}.")
        }
        if (enabled && item.status == SharedLoraStatus.UNKNOWN) {
            throw IOException("LoRA chưa xác định được model gốc; cần xác minh trước khi bật.")
        }
        val active = item.enabledModels.toMutableSet().apply {
            if (enabled) add(model) else remove(model)
        }
        val updated = item.copy(enabledModels = active)
        records[id] = updated
        writeIndex(records)
        return updated
    }

    @Synchronized
    fun setStrength(id: String, model: SharedLoraModel, strength: Float): SharedLoraRecord {
        if (!strength.isFinite() || strength !in 0f..2f) {
            throw IOException("Strength phải nằm trong khoảng 0–2.")
        }
        val records = readIndex().toMutableMap()
        val item = records[id] ?: throw IOException("Không tìm thấy LoRA trong thư viện.")
        if (model !in item.compatibleModels) throw IOException("LoRA không dành cho model này.")
        val updated = item.copy(strengthByModel = item.strengthByModel + (model to strength))
        records[id] = updated
        writeIndex(records)
        return updated
    }

    /** Returns canonical shared files for the active model; no copy or re-download. */
    @Synchronized
    fun resolveEnabled(model: SharedLoraModel): List<Pair<File, Float>> =
        list().filter { model in it.enabledModels }.map { item ->
            if (item.status == SharedLoraStatus.UNKNOWN || item.status == SharedLoraStatus.INCOMPATIBLE) {
                throw IOException("LoRA ${item.fileName} chưa được phép chạy: ${item.explanation}")
            }
            val file = File(adaptersDir, item.fileName).canonicalFile
            if (file.parentFile != adaptersDir.canonicalFile || !file.isFile ||
                sha256(file) != item.sha256) {
                throw IOException("Tệp LoRA ${item.fileName} bị thiếu hoặc sai SHA-256.")
            }
            file to (item.strengthByModel[model] ?: 1f)
        }

    @Synchronized
    fun remove(id: String) {
        val records = readIndex().toMutableMap()
        val item = records.remove(id) ?: return
        writeIndex(records)
        // Content may be referenced by a generation session. Delete only after
        // removing its registry entry; the caller serializes this with generation.
        File(adaptersDir, item.fileName).delete()
    }

    private fun readIndex(): Map<String, SharedLoraRecord> {
        if (!indexFile.isFile) return emptyMap()
        val rootJson = runCatching { JSONObject(indexFile.readText(StandardCharsets.UTF_8)) }
            .getOrElse { throw IOException("Thư viện LoRA bị lỗi; không tự ghi đè index.", it) }
        val array = rootJson.optJSONArray("adapters") ?: JSONArray()
        val result = linkedMapOf<String, SharedLoraRecord>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val models = obj.optJSONArray("compatibleModels").toModelSet()
            val enabled = obj.optJSONArray("enabledModels").toModelSet()
            val strengths = linkedMapOf<SharedLoraModel, Float>()
            val strengthJson = obj.optJSONObject("strengthByModel") ?: JSONObject()
            SharedLoraModel.values().forEach { model ->
                if (strengthJson.has(model.id)) {
                    strengths[model] = strengthJson.optDouble(model.id, 1.0).toFloat().coerceIn(0f, 2f)
                }
            }
            val id = obj.optString("id")
            if (id.isNotBlank()) result[id] = SharedLoraRecord(
                id, obj.optString("fileName"), obj.optString("sha256"),
                obj.optLong("sizeBytes"), models,
                runCatching { SharedLoraStatus.valueOf(obj.optString("status")) }
                    .getOrDefault(SharedLoraStatus.UNKNOWN),
                obj.optString("explanation"), enabled.intersect(models), strengths
            )
        }
        return result
    }

    private fun JSONArray?.toModelSet(): Set<SharedLoraModel> {
        if (this == null) return emptySet()
        return (0 until length()).mapNotNull { index ->
            val id = optString(index)
            SharedLoraModel.values().firstOrNull { it.id == id }
        }.toSet()
    }

    private fun writeIndex(records: Map<String, SharedLoraRecord>) {
        if (!root.exists() && !root.mkdirs()) throw IOException("Không tạo được thư mục thư viện.")
        val array = JSONArray()
        records.values.forEach { item ->
            val strengths = JSONObject()
            item.strengthByModel.forEach { (model, value) -> strengths.put(model.id, value.toDouble()) }
            array.put(JSONObject()
                .put("id", item.id)
                .put("fileName", item.fileName)
                .put("sha256", item.sha256)
                .put("sizeBytes", item.sizeBytes)
                .put("compatibleModels", JSONArray(item.compatibleModels.map { it.id }))
                .put("enabledModels", JSONArray(item.enabledModels.map { it.id }))
                .put("strengthByModel", strengths)
                .put("status", item.status.name)
                .put("explanation", item.explanation))
        }
        val temporary = File(root, "library.json.part")
        temporary.writeText(JSONObject().put("version", 1).put("adapters", array).toString(2), StandardCharsets.UTF_8)
        if (indexFile.exists() && !indexFile.delete()) {
            temporary.delete()
            throw IOException("Không thay được index LoRA cũ.")
        }
        if (!temporary.renameTo(indexFile)) {
            temporary.delete()
            throw IOException("Không lưu được index LoRA.")
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
