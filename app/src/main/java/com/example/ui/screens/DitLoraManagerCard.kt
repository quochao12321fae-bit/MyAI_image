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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.example.datalocal.DitLoraRepository
import com.example.datalocal.ManagedDitLora
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class DitLoraCatalogEntry(
    val category: String,
    val title: String,
    val fileName: String,
    val fileInfo: String,
    val description: String,
    val downloadUrl: String? = null,
    val infoUrl: String? = null,
    val initialStrength: Float = 1.0f,
    val modelIds: Set<String> = emptySet()
)

/**
 * Catalog entries are curated for Qwen Image 2.1 / 2.1 Turbo. Entries without a
 * verified runtime path are link-only and clearly explain why they cannot be installed.
 */
private val DIT_LORA_CATALOG = listOf(
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Uncensored Omni v0.1",
        fileName = "chatrlabs-omni-lora-v0.1-bf16.safetensors",
        fileInfo = "671 MB · PEFT / BF16 · strength khởi điểm 0.8",
        description = "Tạo ảnh và chỉnh ảnh. Huấn luyện trên Qwen Image 2.1 Base, không phải Turbo riêng; cùng kiến trúc Qwen 2.1 nên được đánh dấu thử nghiệm trên Turbo. Giấy phép Qwen Research: phi thương mại nếu chưa có giấy phép khác.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/chatrlabs-omni-lora-v0.1-bf16.safetensors?download=true",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "PhotoReal10 — Qwen Image 2.1",
        fileName = "",
        fileInfo = "80 MB · chỉ mở trang nguồn, không tự nạp",
        description = "Adapter photorealistic được công bố cho Qwen Image 2.1 Base, chưa xác nhận Turbo và định dạng tensor chưa được kiểm chứng trong MyAI. Mình không bật cài tự động để tránh nhận nhầm file không tương thích.",
        infoUrl = "https://huggingface.co/RunningHubAI/rh-pipi-qwen2.1-photoreal10-lora",
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "Anime FUSAL Turbo E6 Preview R128",
        fileName = "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors",
        fileInfo = "Khoảng 640 MiB · Turbo chuyên biệt · strength khởi điểm 0.7",
        description = "Đúng base Qwen Image 2.1 Turbo. Bản preview thử nghiệm; tác giả cảnh báo chất lượng phong cách và kiến thức suy giảm so với bản Base. MyAI giữ lại 224 alpha để runtime scale đúng.",
        downloadUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal/resolve/main/fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors?download=true",
        infoUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "3D",
        title = "tiny.london v3 — 3D map to isometric",
        fileName = "tiny-london-v3.safetensors",
        fileInfo = "159 MB · Turbo-trained · strength 1.0",
        description = "Đúng Qwen Image 2.1 Turbo nhưng rất chuyên biệt: chuyển ảnh đầu vào bản đồ 3D chụp xiên 1024×1024 thành bản đồ pixel-art isometric; cần viền đỏ 2 px và prompt riêng. Không phải LoRA tạo mọi loại vật thể 3D.",
        downloadUrl = "https://huggingface.co/ktoyame/tiny-london-lora/resolve/main/tiny-london-v3.safetensors?download=true",
        infoUrl = "https://huggingface.co/ktoyame/tiny-london-lora",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "3D",
        title = "Spellcast3D Albedo — texture / de-lighting",
        fileName = "",
        fileInfo = "LoRA 684 MB + VAE decoder 518 MB + condition embedding",
        description = "Được huấn luyện trên Turbo, nhưng cần thay VAE decoder và dùng condition embedding / chế độ albedo riêng. MyAI hiện chỉ nạp LoRA Transformer thường, nên chưa thể cài hoặc chạy đúng bộ 3D này.",
        infoUrl = "https://huggingface.co/IgorAherne/spellcast3d-marigold-albedo-qwen-image-2.1",
        modelIds = setOf("qwen_image_2_1_turbo")
    )
)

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
        val loaded = withContext(Dispatchers.IO) {
            repository.list() to repository.isUseLoraEnabled()
        }
        adapters = loaded.first
        useLoras = loaded.second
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

            if (modelId == "qwen_image_2_1" || modelId == "qwen_image_2_1_turbo") {
                val uriHandler = LocalUriHandler.current
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("THƯ VIỆN LoRA", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Tải thẳng vào thư mục riêng của model. File luôn được kiểm tra Safetensors trước khi thêm vào danh sách.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                listOf("Không kiểm duyệt", "Chân thật", "Anime", "3D").forEach { category ->
                    val categoryItems = DIT_LORA_CATALOG.filter {
                it.category == category && (it.modelIds.isEmpty() || modelId in it.modelIds)
            }
                    if (categoryItems.isNotEmpty()) {
                        Text(category.uppercase(), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                        categoryItems.forEach { entry ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(entry.title, style = MaterialTheme.typography.bodyMedium)
                                Text(entry.description, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(entry.fileInfo, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (entry.downloadUrl != null) {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    busy = true
                                                    status = null
                                                    try {
                                                        val importedName = withContext(Dispatchers.IO) {
                                                            repository.downloadFromUrl(entry.downloadUrl, entry.fileName, entry.initialStrength)
                                                        }
                                                        adapters = withContext(Dispatchers.IO) { repository.list() }
                                                        status = "Đã tải và kiểm tra " + importedName +
                                                            ". Bật công tắc tổng để sử dụng LoRA."
                                                    } catch (error: Exception) {
                                                        status = error.message ?: "Không tải được LoRA."
                                                    } finally {
                                                        busy = false
                                                    }
                                                }
                                            },
                                            enabled = !busy
                                        ) { Text(if (busy) "Đang tải…" else "Tải và cài") }
                                    }
                                    if (entry.infoUrl != null) {
                                        OutlinedButton(
                                            onClick = { uriHandler.openUri(entry.infoUrl) },
                                            enabled = !busy
                                        ) { Text("Nguồn / chi tiết") }
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
                }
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
                                    if (enabled && !adapter.enabled && selectedCount >= 8) {
                                        status = "Đã đạt giới hạn 8 LoRA cho mỗi lần tạo ảnh."
                                    } else persistAdapters(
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
