package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.modelcatalog.AiModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class StoredModelRow(
    val spec: AiModelSpec,
    val sizeBytes: Long
)

private data class StoredLoraRow(
    val fileName: String,
    val sizeBytes: Long,
    val copyCount: Int
)

private data class AppStorageSnapshot(
    val totalBytes: Long,
    val modelBytes: Long,
    val loraBytes: Long,
    val otherBytes: Long,
    val models: List<StoredModelRow>,
    val loras: List<StoredLoraRow>
)

@Composable
fun StorageManagerScreen(
    modelSpecs: List<AiModelSpec>,
    modelsRootDir: File,
    activeModelId: String,
    modelInventoryKey: Int,
    isBusy: Boolean,
    onDeleteModel: (AiModelSpec) -> Unit,
    onDeleteLora: suspend (String) -> Result<Long>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var refreshKey by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<AppStorageSnapshot?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var pendingModelDelete by remember { mutableStateOf<AiModelSpec?>(null) }
    var pendingLoraDelete by remember { mutableStateOf<StoredLoraRow?>(null) }
    var deletingLoraName by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(modelsRootDir, modelSpecs, modelInventoryKey, refreshKey) {
        isScanning = true
        snapshot = withContext(Dispatchers.IO) {
            scanAppStorage(modelsRootDir, modelSpecs)
        }
        isScanning = false
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("app_storage_manager"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Text("Dung lượng MyAI đang quản lý", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                snapshot?.let { formatStorageSize(it.totalBytes) } ?: "Đang quét bộ nhớ…",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = { refreshKey++ },
                            enabled = !isScanning && !isBusy,
                            modifier = Modifier.testTag("refresh_app_storage")
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Quét lại", modifier = Modifier.size(17.dp))
                        }
                    }
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                    snapshot?.let { data ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        StorageMetricRow("Model đã tải / nhập", data.modelBytes)
                        StorageMetricRow("LoRA Qwen", data.loraBytes)
                        StorageMetricRow("Manifest, marker và dữ liệu phụ", data.otherBytes)
                    }
                    Text(
                        "Đây là dung lượng trong thư mục model do MyAI quản lý, không phải tổng dung lượng đã dùng của toàn điện thoại. Các thư viện native và dữ liệu Android riêng không bị đụng tới.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Model trên thiết bị", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Xóa model sẽ gỡ các trọng số, manifest và thư mục tạm thuộc model đó. Model đang hoạt động sẽ được giải phóng trước khi xóa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val modelRows = snapshot?.models.orEmpty()
        if (!isScanning && modelRows.isEmpty()) {
            item {
                Text("Chưa có thư mục model nào trong bộ nhớ MyAI.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(modelRows, key = { "stored-model-${it.spec.id}" }) { row ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(row.spec.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${formatStorageSize(row.sizeBytes)} · ${row.spec.id}" +
                                if (row.spec.id == activeModelId) " · Đang chọn" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { pendingModelDelete = row.spec },
                        enabled = !isBusy && deletingLoraName == null,
                        modifier = Modifier.testTag("storage_delete_model_${row.spec.id}")
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                        Text("Xóa")
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("LoRA đã lưu", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Xóa LoRA tại đây sẽ bỏ lựa chọn của adapter khỏi tất cả model Qwen, rồi xóa file dùng chung và các bản sao legacy trong bộ nhớ MyAI.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        val loraRows = snapshot?.loras.orEmpty()
        if (!isScanning && loraRows.isEmpty()) {
            item {
                Text("Chưa có LoRA .safetensors trong thư viện Qwen của MyAI.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(loraRows, key = { "stored-lora-${it.fileName}" }) { row ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(row.fileName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${formatStorageSize(row.sizeBytes)} · ${row.copyCount} bản lưu",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { pendingLoraDelete = row },
                        enabled = !isBusy && deletingLoraName == null,
                        modifier = Modifier.testTag("storage_delete_lora_${row.fileName}")
                    ) {
                        if (deletingLoraName == row.fileName) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(17.dp))
                            Text("Xóa")
                        }
                    }
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            item {
                Text(statusMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                "Model Upscale có nút xóa riêng trong tab Upscale. Xóa dữ liệu ứng dụng Android sẽ xóa nhiều dữ liệu hơn; không dùng thao tác đó chỉ để giải phóng model hoặc LoRA.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    pendingModelDelete?.let { spec ->
        AlertDialog(
            onDismissRequest = { pendingModelDelete = null },
            title = { Text("Xóa model khỏi MyAI?") },
            text = {
                Text(
                    "${spec.displayName} và toàn bộ file model đã lưu trong thư mục riêng sẽ bị xóa. Bạn có thể tải hoặc nhập lại sau. " +
                        if (spec.id == activeModelId) "Model đang chọn sẽ được giải phóng trước khi xóa." else ""
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        val target = spec
                        pendingModelDelete = null
                        onDeleteModel(target)
                        statusMessage = "Đã gửi yêu cầu xóa ${target.displayName}."
                        refreshKey++
                    }
                ) { Text("Xóa model", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingModelDelete = null }) { Text("Giữ lại") }
            }
        )
    }

    pendingLoraDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { if (deletingLoraName == null) pendingLoraDelete = null },
            title = { Text("Xóa LoRA khỏi bộ nhớ?") },
            text = {
                Text(
                    "${row.fileName} sẽ bị gỡ khỏi tất cả cấu hình model Qwen và xóa ${row.copyCount} bản lưu do MyAI quản lý. " +
                        "Bạn sẽ cần nhập hoặc tải lại nếu muốn dùng adapter này sau."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy && deletingLoraName == null,
                    onClick = {
                        val fileName = row.fileName
                        deletingLoraName = fileName
                        scope.launch {
                            val result = onDeleteLora(fileName)
                            result.onSuccess { bytes ->
                                statusMessage = "Đã xóa $fileName và giải phóng ${formatStorageSize(bytes)}."
                                pendingLoraDelete = null
                                refreshKey++
                            }.onFailure { error ->
                                statusMessage = error.message ?: "Không xóa được $fileName."
                            }
                            deletingLoraName = null
                        }
                    }
                ) { Text("Xóa LoRA", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(
                    enabled = deletingLoraName == null,
                    onClick = { pendingLoraDelete = null }
                ) { Text("Giữ lại") }
            }
        )
    }
}

@Composable
private fun StorageMetricRow(label: String, bytes: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatStorageSize(bytes), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

private fun scanAppStorage(modelsRootDir: File, modelSpecs: List<AiModelSpec>): AppStorageSnapshot {
    if (!modelsRootDir.isDirectory) {
        return AppStorageSnapshot(0L, 0L, 0L, 0L, emptyList(), emptyList())
    }

    fun sizeOf(file: File, includeLoras: Boolean = true): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length().coerceAtLeast(0L)
        var total = 0L
        file.listFiles().orEmpty().forEach { child ->
            if (!includeLoras && child.isDirectory && child.name == "loras") return@forEach
            total += sizeOf(child, includeLoras)
        }
        return total
    }

    val modelRows = modelSpecs.distinctBy { it.id }.mapNotNull { spec ->
        val dir = File(modelsRootDir, spec.id)
        if (!dir.isDirectory) return@mapNotNull null
        val bytes = sizeOf(dir, includeLoras = false)
        if (bytes <= 0L) null else StoredModelRow(spec, bytes)
    }.sortedByDescending { it.sizeBytes }

    val loraFiles = linkedMapOf<String, MutableList<File>>()
    val shared = File(modelsRootDir, "shared_dit_loras/adapters")
    shared.listFiles().orEmpty()
        .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) }
        .forEach { loraFiles.getOrPut(it.name) { mutableListOf() }.add(it) }

    modelSpecs.filter { it.localDreamBackendType == "qwen21" }.distinctBy { it.id }.forEach { spec ->
        val legacyDir = File(modelsRootDir, "${spec.id}/loras")
        legacyDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("safetensors", ignoreCase = true) }
            .forEach { loraFiles.getOrPut(it.name) { mutableListOf() }.add(it) }
    }

    val loraRows = loraFiles.map { (name, files) ->
        val uniqueFiles = files.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
        StoredLoraRow(name, uniqueFiles.sumOf { it.length().coerceAtLeast(0L) }, uniqueFiles.size)
    }.sortedByDescending { it.sizeBytes }

    val total = sizeOf(modelsRootDir)
    val modelBytes = modelRows.sumOf { it.sizeBytes }
    val loraBytes = loraRows.sumOf { it.sizeBytes }
    val otherBytes = (total - modelBytes - loraBytes).coerceAtLeast(0L)
    return AppStorageSnapshot(total, modelBytes, loraBytes, otherBytes, modelRows, loraRows)
}

private fun formatStorageSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.ROOT, "%.2f %s", value, units[index])
}
