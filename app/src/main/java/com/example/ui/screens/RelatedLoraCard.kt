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

@Composable
internal fun RelatedLoraCard(
    target: ModelEvaluationResult,
    modelsRootDir: File,
    installed: Boolean,
    busy: Boolean,
    onDownload: () -> Unit,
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
    val pending = state == ModelInstallState.DOWNLOADING || state == ModelInstallState.VERIFYING ||
        state == ModelInstallState.LOADING
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val items = labels.orEmpty()
        Text(
            labels?.let { "LoRA đã tải · ${it.size}" } ?: "Đang kiểm tra LoRA…",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        if (labels != null && items.isEmpty()) {
            Text("Chưa có LoRA cho dòng model này.", style = MaterialTheme.typography.bodySmall)
        }
        (if (expanded) items else items.take(3)).forEach { label ->
            Text(listOfNotNull(label.title, label.detail).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        }
        if (items.size > 3) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Thu gọn" else "Xem tất cả ${items.size} LoRA")
            }
        }
        Text(
            "Bản hiện tại không hỗ trợ bật LoRA. Dùng ${target.spec.displayName} để bật và chỉnh trọng số. Các tệp đã tải sẽ được dùng lại.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state == ModelInstallState.ERROR) {
            target.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        OutlinedButton(enabled = !busy && !pending, onClick = if (installed) onSwitch else onDownload) {
            Text(when {
                state == ModelInstallState.DOWNLOADING -> "Đang tải model · ${target.downloadProgressPercent}%"
                pending -> state.label
                installed -> "Chuyển sang bản LoRA (CPU)"
                state == ModelInstallState.PAUSED -> "Tiếp tục tải model LoRA (CPU)"
                else -> "Tải model LoRA (CPU) · ${target.spec.approximateSizeLabel}"
            })
        }
    }
}
