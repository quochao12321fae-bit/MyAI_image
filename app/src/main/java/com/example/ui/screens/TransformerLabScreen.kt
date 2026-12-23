package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.modelcatalog.*
import com.example.ui.components.MyAiTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

private data class ImportedAbyssPart(
    val fileName: String,
    val path: String,
    val bytes: Long,
    val sha256: String,
    val integrityVerified: Boolean = false,
    val active: Boolean = false
)

@Composable
fun TransformerLabScreen(
    modelsRootDir: File,
    onOpenDrawer: () -> Unit,
    onGoBack: () -> Unit,
    onReloadModel: (String) -> Unit,
    statusBannerMessage: String?
) {
    BackHandler(onBack = onGoBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val models = remember { ModelCatalogRegistry.allModels.filter { ModelComponentCatalog.architectureFor(it) != null } }
    var modelId by rememberSaveable { mutableStateOf(models.firstOrNull()?.id.orEmpty()) }
    val model = models.firstOrNull { it.id == modelId } ?: models.firstOrNull()
    val slots = model?.let { ModelComponentCatalog.slotsFor(it) }.orEmpty()
    var menuExpanded by remember { mutableStateOf(false) }
    var pendingSlot by remember { mutableStateOf<ModelComponentSlot?>(null) }
    var parts by remember(modelId) { mutableStateOf(loadParts(context, modelId)) }
    var message by remember { mutableStateOf<String?>(null) }

    // Runtime rollback updates the same persisted component profile used by this screen.
    // Refresh its active state whenever model loading reports success or failure.
    LaunchedEffect(modelId, statusBannerMessage) {
        parts = loadParts(context, modelId)
        if (!statusBannerMessage.isNullOrBlank() &&
            (statusBannerMessage.contains("model", true) ||
                statusBannerMessage.contains("component", true) ||
                statusBannerMessage.contains("native", true) ||
                statusBannerMessage.contains("chuyển model", true))
        ) {
            message = statusBannerMessage
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val slot = pendingSlot
        pendingSlot = null
        val targetModelId = model?.id
        if (uri != null && slot != null && targetModelId != null) {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { importPart(context, uri, targetModelId, slot) } }
                    .onSuccess { part ->
                        parts = parts + (slot to part)
                        persistParts(context, targetModelId, parts)
                        message = "Đã nhập " + part.fileName + ". Chọn áp dụng để backend native thử nạp trực tiếp."
                    }
                    .onFailure { message = "Không thể nhập tệp: " + (it.message ?: "lỗi không xác định") }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        MyAiTopBar(
            title = "Thành phần model",
            subtitle = "ABYSS Component Laboratory",
            onOpenDrawer = onOpenDrawer,
            showMonogram = true
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Model nền", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { menuExpanded = true }) {
                    Text(model?.displayName ?: "Không có model hỗ trợ")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    models.forEach { candidate ->
                        DropdownMenuItem(
                            text = { Text(candidate.displayName) },
                            onClick = {
                                modelId = candidate.id
                                menuExpanded = false
                            }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Các model gốc được giữ nguyên. Tệp nhập vào được lưu riêng trong vùng dữ liệu ABYSS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (parts.values.any { it.active }) {
                    Button(onClick = {
                        message = "Đang nạp lại " + (model?.displayName ?: modelId) +
                            " để kiểm tra toàn bộ component đang bật bằng native backend..."
                        onReloadModel(modelId)
                    }) { Text("Nạp lại model & kiểm tra backend") }
                }
                if (!message.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(message!!, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Text(
                    "Kiến trúc: " + (model?.let { ModelComponentCatalog.architectureFor(it)?.label } ?: "Không xác định"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(slots, key = { it.slot.name }) { spec ->
                val part = parts[spec.slot]
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(spec.slot.label, fontWeight = FontWeight.SemiBold)
                            Text(if (spec.required) "Bắt buộc" else "Tùy chọn", style = MaterialTheme.typography.labelSmall)
                        }
                        Text(spec.runtimeLabel, style = MaterialTheme.typography.labelMedium)
                        Text(spec.compatibilityWarning, style = MaterialTheme.typography.bodySmall)
                        if (part == null) {
                            Text("Đang dùng tệp gốc của model.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("Tệp thay thế đã nhập: " + part.fileName, style = MaterialTheme.typography.bodySmall)
                            Text("Dung lượng: " + part.bytes + " bytes", style = MaterialTheme.typography.labelSmall)
                            Text("SHA-256: " + part.sha256, style = MaterialTheme.typography.labelSmall)
                            Text(
                                if (part.active) "PROFILE THAY THẾ ĐÃ CHỌN • Chưa xác minh backend"
                                else if (part.integrityVerified) "SHA-256 đạt • Chưa bật thay thế"
                                else "Chưa xác minh toàn vẹn • Chưa bật thay thế",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                pendingSlot = spec.slot
                                picker.launch(arrayOf("*/*"))
                            }) { Text("Nạp từ tệp") }
                            if (part != null && !part.active) {
                                Button(onClick = {
                                    val selectedModel = model
                                    if (selectedModel != null) scope.launch {
                                        val result = withContext(Dispatchers.IO) {
                                            AbyssComponentRuntime.activateImportedComponent(
                                                context,
                                                selectedModel,
                                                File(modelsRootDir, selectedModel.id),
                                                spec.slot
                                            )
                                        }
                                        result.onSuccess {
                                            val updated = part.copy(active = true, integrityVerified = true)
                                            parts = parts + (spec.slot to updated)
                                            persistParts(context, selectedModel.id, parts)
                                            message = "Đã bật file thay thế " + spec.slot.label +
                                                ". Đang yêu cầu nạp lại model; native backend sẽ trực tiếp thử chạy, không đối chiếu tensor với file gốc."
                                        }.onFailure {
                                            message = "Không thể bật file thay thế: " + (it.message ?: "không rõ nguyên nhân")
                                        }
                                    }
                                }) { Text("Áp dụng & chạy thử") }
                            }
                            if (part?.active == true) {
                                OutlinedButton(onClick = {
                                    AbyssComponentRuntime.deactivateComponent(context, modelId, spec.slot)
                                    val updated = part.copy(active = false)
                                    parts = parts + (spec.slot to updated)
                                    persistParts(context, modelId, parts)
                                    message = "Đã tắt " + spec.slot.label +
                                        ". Đang yêu cầu nạp lại model với file gốc ở slot này..."
                                    onReloadModel(modelId)
                                }) { Text("Dùng file gốc & nạp lại") }
                            }
                            if (part != null) {
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        val checked = withContext(Dispatchers.IO) { verifyPart(part) }
                                        if (checked != null) {
                                            val selectedModelId = model!!.id
                                            val safeChecked = if (checked.integrityVerified) checked else checked.copy(active = false)
                                            if (!checked.integrityVerified) {
                                                AbyssComponentRuntime.deactivateComponent(context, selectedModelId, spec.slot)
                                            }
                                            parts = parts + (spec.slot to safeChecked)
                                            persistParts(context, selectedModelId, parts)
                                            message = if (checked.integrityVerified)
                                                "SHA-256 hợp lệ. Kiểm tra kiến trúc/runtime sẽ diễn ra khi nạp lại model."
                                            else "SHA-256 không khớp. Đã tắt thay thế; file này sẽ không được nạp."
                                        } else {
                                            message = "Không tìm thấy tệp đã nhập hoặc kích thước không khớp."
                                        }
                                    }
                                }) { Text("Kiểm tra SHA-256") }
                                TextButton(onClick = {
                                    if (part.active) AbyssComponentRuntime.deactivateComponent(context, modelId, spec.slot)
                                    val deleted = File(part.path).delete()
                                    parts = parts - spec.slot
                                    persistParts(context, model!!.id, parts)
                                    message = if (deleted || !File(part.path).exists())
                                        "Đã gỡ tệp khỏi hồ sơ ABYSS; model gốc không bị ảnh hưởng."
                                    else "Đã gỡ tệp khỏi hồ sơ nhưng không xóa được bản lưu trên bộ nhớ."
                                    if (part.active) {
                                        message = "Đã gỡ component đang bật. Đang nạp lại model bằng file gốc..."
                                        onReloadModel(modelId)
                                    }
                                }) { Text("Gỡ") }
                            }
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Giới hạn hiện tại", fontWeight = FontWeight.SemiBold)
                        Text(
                            "File thay thế được lưu riêng, không ghi đè model gốc. ABYSS kiểm tra định dạng, SHA-256, tensor shape (Safetensors), kiến trúc/header (GGUF) và tokenizer vocabulary trước khi bật. Khi nạp lại model, backend native sẽ thử nạp toàn bộ model; nếu thất bại, ABYSS tự tắt các override và ghi rõ log lỗi. File MNN/BIN cần được native backend xác minh.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

private fun importPart(context: Context, uri: Uri, modelId: String, slot: ModelComponentSlot): ImportedAbyssPart {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        ?.takeIf { it.isNotBlank() } ?: "component.bin"
    val safeName = name.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "component.bin" }
    val folder = File(context.filesDir, "abyss/components/" + modelId + "/" + slot.name.lowercase())
    check(folder.mkdirs() || folder.isDirectory) { "Không tạo được thư mục lưu component." }
    val target = File(folder, System.currentTimeMillis().toString() + "_" + safeName)
    val digest = MessageDigest.getInstance("SHA-256")
    var total = 0L
    try {
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 20L * 1024L * 1024L * 1024L) { "Tệp vượt giới hạn 20 GB." }
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
        } ?: error("Không mở được tệp đã chọn.")
        require(total > 0L) { "Tệp rỗng." }
        return ImportedAbyssPart(safeName, target.absolutePath, total, digest.digest().joinToString("") { "%02x".format(it) })
    } catch (error: Throwable) {
        target.delete()
        throw error
    }
}

private fun verifyPart(part: ImportedAbyssPart): ImportedAbyssPart? {
    val file = File(part.path)
    if (!file.isFile || file.length() != part.bytes || file.length() <= 0L) return null
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    return part.copy(integrityVerified = actual.equals(part.sha256, ignoreCase = true))
}

private fun loadParts(context: Context, modelId: String): Map<ModelComponentSlot, ImportedAbyssPart> {
    if (modelId.isBlank()) return emptyMap()
    val raw = context.getSharedPreferences("abyss_component_profiles", Context.MODE_PRIVATE).getString(modelId, null) ?: return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        ModelComponentSlot.entries.mapNotNull { slot ->
            val item = root.optJSONObject(slot.name) ?: return@mapNotNull null
            slot to ImportedAbyssPart(
                item.getString("fileName"), item.getString("path"),
                item.getLong("bytes"), item.getString("sha256"),
                item.optBoolean("integrityVerified", false),
                item.optBoolean("active", false)
            )
        }.toMap()
    }.getOrDefault(emptyMap())
}

private fun persistParts(context: Context, modelId: String, parts: Map<ModelComponentSlot, ImportedAbyssPart>) {
    val root = JSONObject()
    parts.forEach { (slot, part) ->
        root.put(slot.name, JSONObject().apply {
            put("fileName", part.fileName)
            put("path", part.path)
            put("bytes", part.bytes)
            put("sha256", part.sha256)
            put("integrityVerified", part.integrityVerified)
            put("active", part.active)
        })
    }
    context.getSharedPreferences("abyss_component_profiles", Context.MODE_PRIVATE)
        .edit().putString(modelId, root.toString()).apply()
}
