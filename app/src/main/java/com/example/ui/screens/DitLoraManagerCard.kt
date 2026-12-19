package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
    val repository = remember(modelId, modelsRootDir) {
        DitLoraRepository(File(modelsRootDir, modelId))
    }
    var adapters by remember(modelId) { mutableStateOf(emptyList<ManagedDitLora>()) }
    var useLoras by remember(modelId) { mutableStateOf(false) }
    var busy by remember(modelId) { mutableStateOf(false) }
    var status by remember(modelId) { mutableStateOf<String?>(null) }
    val latestAdapters by rememberUpdatedState(adapters)
    val selectedCount = adapters.count { it.enabled }

    LaunchedEffect(repository) {
        withContext(Dispatchers.IO) {
            adapters = repository.list()
            useLoras = repository.isUseLoraEnabled()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = null
            try {
                val importedName = withContext(Dispatchers.IO) {
                    repository.importFromUri(context, uri)
                }
                adapters = withContext(Dispatchers.IO) { repository.list() }
                status = "Đã nhập " + importedName + ". LoRA vẫn đang tắt cho đến khi bật công tắc tổng."
            } catch (error: Exception) {
                status = error.message ?: "Không nhập được LoRA."
            } finally {
                busy = false
            }
        }
    }

    fun persistAdapters(updated: List<ManagedDitLora>) {
        adapters = updated
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.save(updated) } }
                .onFailure { status = it.message ?: "Không lưu được cấu hình LoRA." }
        }
    }

    fun setMasterSwitch(enabled: Boolean) {
        scope.launch {
            busy = true
            status = null
            try {
                withContext(Dispatchers.IO) { repository.setUseLoraEnabled(enabled) }
                useLoras = enabled
                status = if (enabled) {
                    "Đã bật LoRA. Chỉ các adapter được chọn mới tham gia tạo ảnh."
                } else {
                    "Đã tắt LoRA. Model sẽ tạo ảnh bằng trọng số gốc."
                }
            } catch (error: Exception) {
                status = error.message ?: "Không lưu được trạng thái LoRA."
            } finally {
                busy = false
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("BỘ ĐIỀU KHIỂN LoRA", style = MaterialTheme.typography.titleMedium)
                Text(
                    modelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Sử dụng LoRA", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (useLoras) "Đang bật · adapter được chọn sẽ áp dụng khi tạo ảnh"
                        else "Đang tắt · model chạy bằng trọng số gốc",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (useLoras) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = useLoras,
                    onCheckedChange = ::setMasterSwitch,
                    enabled = !busy,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (modelId == "qwen_image_2_1_turbo") {
                Text(
                    "Qwen Image 2.1 Turbo đã có sẵn tăng tốc 8 bước. Nên dùng LoRA phong cách, chân thực hoặc Omni tương thích; không chồng thêm Turbo 8-step LoRA lên model này.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Các adapter đã nạp", style = MaterialTheme.typography.titleSmall)
                    Text(
                        selectedCount.toString() + "/" + adapters.size + " adapter được chọn",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) },
                    enabled = !busy
                ) {
                    Text(if (busy) "Đang xử lý…" else "Thêm LoRA")
                }
            }

            if (adapters.isEmpty()) {
                Text(
                    "Chưa có LoRA. Chọn tệp .safetensors dành cho kiến trúc Qwen Image 2.1.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                adapters.forEachIndexed { index, adapter ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = adapter.enabled,
                                onCheckedChange = { enabled ->
                                    persistAdapters(
                                        adapters.map {
                                            if (it.fileName == adapter.fileName) it.copy(enabled = enabled) else it
                                        }
                                    )
                                },
                                enabled = !busy
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(adapter.fileName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    String.format(Locale.ROOT, "%.1f MB", adapter.sizeBytes / (1024f * 1024f)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        try {
                                            withContext(Dispatchers.IO) { repository.delete(adapter.fileName) }
                                            adapters = withContext(Dispatchers.IO) { repository.list() }
                                            status = "Đã xóa " + adapter.fileName
                                        } catch (error: Exception) {
                                            status = error.message ?: "Không xóa được LoRA."
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !busy
                            ) {
                                Text("Xóa")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Trọng số", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(String.format(Locale.ROOT, "%.2f", adapter.strength), style = MaterialTheme.typography.labelMedium)
                        }
                        Slider(
                            value = adapter.strength,
                            onValueChange = { value ->
                                adapters = adapters.map {
                                    if (it.fileName == adapter.fileName) it.copy(strength = value) else it
                                }
                            },
                            onValueChangeFinished = {
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) { repository.save(latestAdapters) }
                                    }.onFailure {
                                        status = it.message ?: "Không lưu được trọng số LoRA."
                                    }
                                }
                            },
                            valueRange = 0f..2f,
                            steps = 39,
                            enabled = !busy
                        )
                    }
                }
            }

            status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it.startsWith("Không")) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
