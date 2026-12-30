package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.OpenModelProfile
import com.example.modelcatalog.OpenSlot
import com.example.viewmodel.MainDestination
import com.example.viewmodel.MyAiViewModel

@Composable
fun OpenModelScreen(viewModel: MyAiViewModel, models: List<AiModelSpec>, busy: Boolean, modifier: Modifier,
    downloads: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {}
) {
    val editing by viewModel.editingCustom.collectAsStateWithLifecycle()
    val loaded by viewModel.loadedSession.collectAsStateWithLifecycle()
    val loading by viewModel.loadingModelId.collectAsStateWithLifecycle()
    val status by viewModel.statusBannerMessage.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var target by rememberSaveable { mutableStateOf("") }
    var component by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf<Pair<AiModelSpec, OpenSlot?>?>(null) }
    val enabled = !busy && !editing
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) viewModel.importAutoDetectedCustomDitModel(it)
    }
    val checkpoint = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAutoDetectedCustomDitModel(listOf(uri), full = true)
    }
    val replace = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && target.isNotEmpty()) viewModel.changeCustom(target, OpenSlot.valueOf(component), uri)
        target = ""
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Model của tôi", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text("Chọn checkpoint đầy đủ, nhiều tệp thành phần hoặc một gói ZIP. Engine sẽ nhận diện kiến trúc khi nạp thử.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Button({ add.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = enabled) {
                Text(if (editing) "Đang cập nhật…" else "Tự nhận diện tệp hoặc ZIP")
            }
            OutlinedButton({ checkpoint.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = enabled) {
                Text("Nạp một checkpoint đầy đủ")
            }
            if (editing || loading != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
        }
        downloads()
        items(models.asReversed(), key = { it.id }) { model ->
            val active = loaded?.modelId == model.id
            val open = model.version == OpenModelProfile.FORMAT
            val htp = model.localDreamBackendType == "custom"
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(model.displayName, style = MaterialTheme.typography.titleMedium)
                    Text("${model.approximateSizeLabel} • ${model.requiredWeightFiles.size} tệp" +
                        if (active) " • Đang dùng" else "", style = MaterialTheme.typography.bodySmall)
                    if (open) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!htp, { viewModel.changeCustom(model.id, htp = false) },
                                { Text("CPU") }, enabled = enabled && htp)
                            FilterChip(htp, { viewModel.changeCustom(model.id, htp = true) },
                                { Text("NPU • HTP") }, enabled = enabled && !htp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button({
                            if (active) viewModel.navigateTo(MainDestination.CHAT)
                            else viewModel.selectActiveModel(model.id)
                        }, enabled = enabled) {
                            Text(if (active) "Tạo ảnh" else if (loading == model.id) "Đang nạp…" else "Nạp thử")
                        }
                        TextButton({
                            if (!open) viewModel.openModelDetail(model.id)
                            else expanded = if (expanded == model.id) null else model.id
                        }) { Text(if (!open) "Chi tiết" else if (expanded == model.id) "Thu gọn" else "Thành phần") }
                        Spacer(Modifier.weight(1f))
                        TextButton({ remove = model to null }, enabled = enabled) { Text("Xóa") }
                    }
                    if (open && expanded == model.id) {
                        Text("Tệp rời thay thế phần tương ứng trong checkpoint. Thay đổi sẽ dừng model đang dùng.",
                            style = MaterialTheme.typography.bodySmall)
                        OpenSlot.values().forEach { slot ->
                            val file = model.requiredWeightFiles.find { it.fileName == slot.path }
                            HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(slot.title, style = MaterialTheme.typography.labelLarge)
                                    if (file != null) Text(file.description, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton({
                                    target = model.id
                                    component = slot.name
                                    replace.launch(arrayOf("*/*"))
                                }, enabled = enabled) { Text(if (file == null) "Thêm" else "Thay") }
                                if (file != null && model.requiredWeightFiles.size > 1) {
                                    TextButton({ remove = model to slot }, enabled = enabled) { Text("Gỡ") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    remove?.let { (model, slot) ->
        AlertDialog(onDismissRequest = { remove = null },
            title = { Text(if (slot == null) "Xóa model?" else "Gỡ ${slot.title}?") },
            text = { Text("Chỉ xóa bản sao trong ứng dụng của ${model.displayName}.") },
            confirmButton = { TextButton({
                if (slot == null) viewModel.deleteInstalledModel(model) else viewModel.changeCustom(model.id, slot)
                remove = null
            }, enabled = enabled) { Text("Xác nhận") } },
            dismissButton = { TextButton({ remove = null }) { Text("Hủy") } })
    }
}
