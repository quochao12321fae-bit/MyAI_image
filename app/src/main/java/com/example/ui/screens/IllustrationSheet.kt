package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.engine.LocalDreamImageSynthesizer
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.IllustrationQuality
import com.example.modelcatalog.illustrationPresets
import com.example.viewmodel.GenerationConfigUiState
import kotlinx.coroutines.delay

private val animeTags = listOf(
    "Khung hình" to listOf("Chân dung" to "portrait", "Toàn thân" to "full body", "Góc rộng" to "wide shot"),
    "Nét vẽ" to listOf("Nét mảnh" to "fine lineart", "Cel shading" to "cel shading", "Màu nước" to "watercolor"),
    "Ánh sáng" to listOf("Hoàng hôn" to "golden hour", "Viền sáng" to "rim lighting", "Ánh trăng" to "moonlight")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IllustrationSheet(
    model: AiModelSpec, config: GenerationConfigUiState, initial: String, initialNegative: String,
    engine: LocalDreamImageSynthesizer, loaded: Boolean, onDismiss: () -> Unit,
    onApply: (String, String, Pair<Int, Int>, Int, Float, String) -> Unit
) {
    val spec = model.parameterSpec
    val modes = remember(model.id) { illustrationPresets(model.id) }
    var quality by remember { mutableStateOf(modes.find {
        it.steps == config.steps && it.cfg == config.guidanceScale && it.sampler == config.sampler
    } ?: IllustrationQuality("Tuỳ chỉnh", config.steps, config.guidanceScale, config.sampler)) }
    var size by remember { mutableStateOf(config.width to config.height) }
    var prompt by remember { mutableStateOf(initial) }
    var negative by remember { mutableStateOf(if (spec.supportsNegativePrompt) initialNegative else "") }
    var positiveCount by remember(prompt, loaded) { mutableStateOf<Pair<Int, Int>?>(null) }
    var negativeCount by remember(negative, loaded) { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(prompt, loaded) {
        if (loaded && prompt.isNotBlank()) {
            delay(450)
            positiveCount = engine.countLoadedPrompt(model.id, prompt.trim())
        }
    }
    LaunchedEffect(negative, loaded) {
        if (loaded && negative.isNotBlank()) {
            delay(450)
            negativeCount = engine.countLoadedPrompt(model.id, negative)
        }
    }
    val overflow = listOfNotNull(positiveCount, negativeCount).any { it.first > it.second }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 18.dp)) {
            Text(model.displayName, style = MaterialTheme.typography.titleLarge)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(),
                    label = { Text("Nhân vật, hành động, bối cảnh") }, minLines = 3, maxLines = 7,
                    supportingText = { TokenMeter(positiveCount) })
                for ((title, tags) in animeTags) {
                    Text(title, style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((label, tag) in tags) {
                            val parts = prompt.split(',')
                            val selected = parts.any { it.trim().equals(tag, true) }
                            FilterChip(selected, {
                                prompt = if (selected) parts.filterNot { it.trim().equals(tag, true) }.joinToString(",")
                                else listOf(prompt.trimEnd().trimEnd(','), tag).filter { it.isNotBlank() }.joinToString(", ")
                            }, { Text(label) })
                        }
                    }
                }
                if (spec.supportsNegativePrompt) {
                    OutlinedTextField(negative, { negative = it }, Modifier.fillMaxWidth(),
                        label = { Text("Chi tiết cần loại bỏ") }, maxLines = 4,
                        supportingText = { if (negative.isNotBlank()) TokenMeter(negativeCount) })
                }
                HorizontalDivider()
                Text("Khung ảnh  ·  ${size.first} × ${size.second} px", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (pair in spec.supportedResolutions) {
                        FilterChip(size == pair, { size = pair }, { Text(when {
                            pair.first == pair.second -> "Vuông 1:1"
                            pair == (576 to 1024) -> "Dọc 9:16"
                            pair == (1024 to 576) -> "Ngang 16:9"
                            pair.first < pair.second -> "Dọc 3:4"
                            else -> "Ngang 4:3"
                        }) })
                    }
                }
                Text("Chất lượng  ·  ${quality.steps} bước  ·  CFG ${quality.cfg}  ·  ${quality.sampler}",
                    style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (mode in modes) FilterChip(mode == quality, { quality = mode }, { Text(mode.mode) })
                }
                Text("Đặt chủ thể ở đầu mô tả. Prompt dài có thể cần nhiều lượt xử lý hơn.",
                    style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { onApply(prompt.trim(), negative, size, quality.steps, quality.cfg, quality.sampler) },
                enabled = !overflow, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Text(if (overflow) "Rút gọn phần vượt giới hạn" else "Áp dụng vào bản nháp")
            }
        }
    }
}

@Composable
private fun TokenMeter(count: Pair<Int, Int>?) {
    if (count == null) Text("Giới hạn tuỳ gói, tối đa 300 token. Kiểm tra lại trước khi tạo.")
    else Text("${count.first} / ${count.second} token",
        color = if (count.first > count.second) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}
