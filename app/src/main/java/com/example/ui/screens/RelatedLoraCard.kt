package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.datalocal.DitLoraRepository
import com.example.modelcatalog.ModelCatalogRegistry
import com.example.modelcatalog.ModelEvaluationResult
import com.example.modelcatalog.ModelInstallState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun relatedLoraCheckpoint(modelId: String): String? = when (modelId) {
    ModelCatalogRegistry.ID_ABSOLUTE_REALITY_NPU,
    ModelCatalogRegistry.ID_ABSOLUTE_REALITY_CPU -> ModelCatalogRegistry.ID_ABSOLUTE_LORA
    ModelCatalogRegistry.ID_CYBER_REALISTIC_V10,
    ModelCatalogRegistry.ID_CYBER_REALISTIC_V10_DMD2 -> ModelCatalogRegistry.ID_CYBER_XL_LORA
    else -> null
}

internal fun loraReturnModel(checkpoint: String, origin: String?, installed: Set<String>): String? {
    val fallback = when (checkpoint) {
        ModelCatalogRegistry.ID_ABSOLUTE_LORA -> ModelCatalogRegistry.ID_ABSOLUTE_REALITY_NPU
        ModelCatalogRegistry.ID_CYBER_XL_LORA -> ModelCatalogRegistry.ID_CYBER_REALISTIC_V10
        else -> return null
    }
    return origin?.takeIf { it in installed && relatedLoraCheckpoint(it) == checkpoint }
        ?: fallback.takeIf { it in installed }
}

@Composable
internal fun RelatedLoraCard(
    target: ModelEvaluationResult,
    modelsRootDir: File,
    installed: Boolean,
    busy: Boolean,
    requested: Boolean,
    onCancel: () -> Unit,
    onSwitch: () -> Unit
) {
    val id = target.spec.id
    val repository = remember(modelsRootDir, id) { DitLoraRepository(File(modelsRootDir, id)) }
    val revision by repository.libraryRevision.collectAsState()
    var labels by remember(repository) { mutableStateOf<List<QuickLoraLabel>?>(null) }
    var expanded by remember(repository) { mutableStateOf(false) }
    LaunchedEffect(repository, revision) {
        labels = withContext(Dispatchers.IO) {
            repository.downloadedCheckpointFiles().map { quickLoraLabel(id, it) }
        }
    }
    val state = target.installState
    var confirm by remember(id) { mutableStateOf(false) }
    val downloading = state == ModelInstallState.DOWNLOADING || state == ModelInstallState.VERIFYING
    val loading = state == ModelInstallState.LOADING
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Tải model hỗ trợ LoRA?") },
            text = { Text("${target.spec.displayName} · ${target.spec.approximateSizeLabel}. Các LoRA đã tải sẽ được dùng lại. Khi tải xong, ứng dụng sẽ tự chuyển sang bản LoRA nếu model hiện tại vẫn được chọn và đang rảnh.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { confirm = false; onSwitch() }) {
                    Text("Tải và chuyển")
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Hủy") } }
        )
    }
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val items = labels.orEmpty()
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Áp dụng LoRA đã tải", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(when {
                    loading -> "Đang chuyển sang bản LoRA…"
                    state == ModelInstallState.DOWNLOADING -> "Đang tải bản LoRA · ${target.downloadProgressPercent}%"
                    state == ModelInstallState.VERIFYING -> state.label
                    labels == null -> "Đang kiểm tra LoRA…"
                    items.isEmpty() -> "Chưa có LoRA cho model này."
                    installed -> "${items.size} LoRA · Bật để chuyển sang bản LoRA"
                    else -> "${items.size} LoRA · Cần tải bản LoRA ${target.spec.approximateSizeLabel}"
                }, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = requested || loading,
                enabled = !loading && (requested || (!busy && items.isNotEmpty())),
                onCheckedChange = { enabled ->
                    when {
                        !enabled -> onCancel()
                        installed || downloading -> onSwitch()
                        else -> confirm = true
                    }
                }
            )
        }
        if (requested && !loading) Text("Sẽ tự chuyển sang bản LoRA khi tải xong. Tắt để hủy chuyển và tiếp tục tải.",
            style = MaterialTheme.typography.bodySmall)
        if (items.isNotEmpty()) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Thu gọn" else "Xem ${items.size} LoRA đã tải")
            }
            if (expanded) items.forEach { label ->
                Text(listOfNotNull(label.title, label.detail).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (state == ModelInstallState.ERROR) {
            target.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
