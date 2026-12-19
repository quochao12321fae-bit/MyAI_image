package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.datalocal.DitLoraRepository
import com.example.datalocal.ManagedDitLora
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun DitLoraManagerCard(modelId: String, modelName: String, modelsRootDir: File) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(modelId, modelsRootDir) { DitLoraRepository(File(modelsRootDir, modelId)) }
    var adapters by remember(modelId) { mutableStateOf(emptyList<ManagedDitLora>()) }
    var busy by remember(modelId) { mutableStateOf(false) }
    var status by remember(modelId) { mutableStateOf<String?>(null) }
    val latestAdapters by rememberUpdatedState(adapters)

    LaunchedEffect(repository) { adapters = withContext(Dispatchers.IO) { repository.list() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = null
            try {
                val importedName = withContext(Dispatchers.IO) { repository.importFromUri(context, uri) }
                adapters = withContext(Dispatchers.IO) { repository.list() }
                status = "Đã nhập " + importedName
            } catch (error: Exception) {
                status = error.message ?: "Không nhập được LoRA."
            } finally { busy = false }
        }
    }

    fun persist(updated: List<ManagedDitLora>) {
        adapters = updated
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.save(updated) } }
                .onFailure { status = it.message ?: "Không lưu được cấu hình LoRA." }
        }
    }

    Card(modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("DiT LoRA", style = MaterialTheme.typography.titleMedium)
            Text(modelName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Nạp LoRA .safetensors riêng cho model này. Chọn bật/tắt và chỉnh trọng số trước khi tạo ảnh.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) },
                enabled = !busy, modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Đang xử lý…" else "Nạp LoRA từ thiết bị") }

            if (adapters.isEmpty()) {
                Text("Chưa có LoRA. Hãy chọn tệp .safetensors tương thích với kiến trúc của model.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else adapters.forEach { adapter ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = adapter.enabled, onCheckedChange = { enabled ->
                            persist(adapters.map { if (it.fileName == adapter.fileName) it.copy(enabled = enabled) else it })
                        })
                        Column(Modifier.weight(1f)) {
                            Text(adapter.fileName, style = MaterialTheme.typography.bodyMedium)
                            Text(String.format(Locale.ROOT, "%.1f MB", adapter.sizeBytes / (1024f * 1024f)),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    withContext(Dispatchers.IO) { repository.delete(adapter.fileName) }
                                    adapters = withContext(Dispatchers.IO) { repository.list() }
                                    status = "Đã xóa " + adapter.fileName
                                } catch (error: Exception) {
                                    status = error.message ?: "Không xóa được LoRA."
                                } finally { busy = false }
                            }
                        }, enabled = !busy) { Text("Xóa") }
                    }
                    Text("Trọng số: " + String.format(Locale.ROOT, "%.2f", adapter.strength),
                        Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = adapter.strength,
                        onValueChange = { value ->
                            adapters = adapters.map { if (it.fileName == adapter.fileName) it.copy(strength = value) else it }
                        },
                        onValueChangeFinished = {
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { repository.save(latestAdapters) } }
                                    .onFailure { status = it.message ?: "Không lưu được trọng số LoRA." }
                            }
                        },
                        valueRange = 0f..2f, steps = 39, enabled = !busy
                    )
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            Text(
                "Lưu ý: ứng dụng kiểm tra cấu trúc tệp, nhưng độ tương thích tensor vẫn do native engine xác nhận khi tạo ảnh.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
