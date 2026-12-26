package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.LocalDreamUpscalerManager
import com.example.modelcatalog.HardwareProfile
import com.example.ui.components.myAiPrimaryButtonColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import java.io.File

@Composable
fun UpscaleModelManagerScreen(
    hardwareProfile: HardwareProfile,
    isBusy: Boolean,
    modelsRootDir: File,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val manager = remember(context) { LocalDreamUpscalerManager(context) }
    val catalog = remember(hardwareProfile) { manager.catalogFor(hardwareProfile) }
    val scope = rememberCoroutineScope()
    val installed = remember { mutableStateMapOf<String, Boolean>() }

    var refreshKey by remember { mutableIntStateOf(0) }
    var selectedModelId by remember { mutableStateOf(manager.selectedModelId()) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var downloadedBytes by remember { mutableStateOf(0L) }
    var totalBytes by remember { mutableStateOf(0L) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var detailSpec by remember { mutableStateOf<LocalDreamUpscalerManager.ModelSpec?>(null) }
    var deleteSpec by remember { mutableStateOf<LocalDreamUpscalerManager.ModelSpec?>(null) }

    var showQwenLoraManager by remember { mutableStateOf(false) }
    var loraTargetModelId by remember { mutableStateOf("qwen_image_2_1") }
    val loraTargetModelName = if (loraTargetModelId == "qwen_image_2_1_turbo") {
        "Qwen Image 2.1 Turbo"
    } else {
        "Qwen Image 2.1 Base"
    }

    LaunchedEffect(refreshKey, catalog) {
        val states = withContext(Dispatchers.IO) {
            catalog.associate { spec ->
                spec.id to (spec.isCompatible && manager.isInstalled(hardwareProfile, spec.id))
            }
        }
        installed.clear()
        installed.putAll(states)
        selectedModelId = manager.selectedModelId()
    }

    val installedCount = installed.values.count { it }
    val selectedModelName = catalog.firstOrNull { it.id == selectedModelId }?.displayName ?: selectedModelId

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("upscale_model_manager_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, myAiAccentColor().copy(alpha = 0.58f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(13.dp),
                            color = myAiSelectedContainerColor(),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Memory,
                                contentDescription = null,
                                tint = myAiAccentContentColor(),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Thư viện model Upscale",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "$installedCount/${catalog.size} model đã tải trên thiết bị",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        "Tải nhiều model theo phong cách ảnh, sau đó chọn model mặc định dùng cho AI Upscale trong Gallery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                    Text(
                        "Model mặc định: $selectedModelName",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = myAiAccentContentColor()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Security,
                            contentDescription = null,
                            tint = myAiAccentContentColor(),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Model tải một lần qua Internet; ảnh được xử lý cục bộ trên điện thoại.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isBusy) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "My AI đang tạo ảnh, nạp model hoặc upscale. Tạm khóa tải/xóa/đổi model để tránh xung đột bộ nhớ.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Thiết bị: ${hardwareProfile.socManufacturer} ${hardwareProfile.socModel} · ${hardwareProfile.cpuAbi}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(catalog, key = { it.id }) { spec ->
            val isInstalled = installed[spec.id] == true
            val isSelected = selectedModelId == spec.id
            val isDownloading = downloadingId == spec.id

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) myAiAccentColor() else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                spec.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                spec.bestFor,
                                style = MaterialTheme.typography.labelSmall,
                                color = myAiAccentContentColor(),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        ModelStatePill(
                            label = when {
                                !spec.isCompatible -> "Không tương thích"
                                isDownloading -> "Đang tải"
                                isSelected && isInstalled -> "Đang dùng"
                                isSelected -> "Mặc định · chưa tải"
                                isInstalled -> "Đã tải"
                                else -> "Chưa tải"
                            },
                            positive = isInstalled && spec.isCompatible,
                            warning = !spec.isCompatible
                        )
                    }

                    Text(
                        spec.shortDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ModelMeta(if (spec.downloadArchive) "Dung lượng weights" else "Dung lượng", spec.sizeLabel, Modifier.weight(1f))
                        ModelMeta("Chipset", spec.chipsetLabel, Modifier.weight(1f))
                    }

                    if (!spec.isCompatible) {
                        Text(
                            spec.compatibilityMessage.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (isDownloading) {
                        val progress = if (totalBytes > 0L) {
                            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else null
                        Text(
                            if (progress == null) "Đang tải model…" else
                                "Đang tải ${(progress * 100).toInt()}% · ${formatMb(downloadedBytes)} / ${formatMb(totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (progress == null) {
                            LinearProgressIndicator(
                                color = myAiAccentColor(),
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { progress },
                                color = myAiAccentColor(),
                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            isDownloading -> {
                                OutlinedButton(
                                    onClick = { detailSpec = spec },
                                    enabled = false,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Đang nạp model…") }
                            }
                            !spec.isCompatible -> {
                                OutlinedButton(
                                    onClick = { detailSpec = spec },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Chi tiết tương thích")
                                }
                            }
                            !isInstalled -> {
                                Button(
                                    onClick = {
                                        errorMessage = null
                                        statusMessage = null
                                        downloadingId = spec.id
                                        downloadedBytes = 0L
                                        totalBytes = 0L
                                        scope.launch {
                                            try {
                                                val file = withContext(Dispatchers.IO) {
                                                    manager.ensureInstalled(hardwareProfile, spec.id) { bytes, total ->
                                                        scope.launch(Dispatchers.Main) {
                                                            downloadedBytes = bytes
                                                            totalBytes = total
                                                        }
                                                    }
                                                }
                                                installed[spec.id] = file.isFile && file.length() > 0L
                                                if (selectedModelId.isBlank()) {
                                                    manager.selectModel(spec.id)
                                                    selectedModelId = spec.id
                                                }
                                                statusMessage = "Đã tải và xác minh ${spec.displayName}. Model sẵn sàng dùng offline."
                                            } catch (error: Exception) {
                                                errorMessage = error.message ?: "Không thể tải model upscale."
                                            } finally {
                                                downloadingId = null
                                                downloadedBytes = 0L
                                                totalBytes = 0L
                                                refreshKey++
                                            }
                                        }
                                    },
                                    enabled = downloadingId == null && !isBusy,
                                    colors = myAiPrimaryButtonColors(),
                                    modifier = Modifier.weight(1f).testTag("download_upscaler_${spec.id}")
                                ) {
                                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (spec.downloadArchive) "Tải gói Qualcomm" else "Tải model · ${spec.sizeLabel}")
                                }
                            }
                            else -> {
                                Button(
                                    onClick = {
                                        manager.selectModel(spec.id)
                                        selectedModelId = spec.id
                                        statusMessage = "Đã đặt ${spec.displayName} làm model Upscale mặc định."
                                        errorMessage = null
                                    },
                                    enabled = !isSelected && downloadingId == null && !isBusy,
                                    colors = if (isSelected) {
                                        ButtonDefaults.buttonColors(
                                            containerColor = myAiSelectedContainerColor(),
                                            contentColor = myAiAccentContentColor(),
                                            disabledContainerColor = myAiSelectedContainerColor(),
                                            disabledContentColor = myAiAccentContentColor()
                                        )
                                    } else myAiPrimaryButtonColors(),
                                    modifier = Modifier.weight(1f).testTag("select_upscaler_${spec.id}")
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isSelected) "Model mặc định" else "Dùng model này")
                                }
                                OutlinedButton(
                                    onClick = { deleteSpec = spec },
                                    enabled = downloadingId == null && !isBusy,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.testTag("delete_upscaler_${spec.id}")
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Xóa model", modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                        TextButton(
                            onClick = { detailSpec = spec },
                            modifier = Modifier.testTag("detail_upscaler_${spec.id}")
                        ) { Text("Chi tiết") }
                    }
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            item {
                Text(
                    statusMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = myAiAccentContentColor(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                )
            }
        }
        if (!errorMessage.isNullOrBlank()) {
            item {
                Text(
                    errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                )
            }
        }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, myAiAccentColor().copy(alpha = 0.58f)),
                modifier = Modifier.fillMaxWidth().testTag("upscale_qwen_lora_entry")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = myAiAccentContentColor(),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            "LoRA cho Qwen Image",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (showQwenLoraManager) "Đang mở" else "Tùy chọn",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Tải và quản lý adapter Qwen tại đây. Lưu ý: LoRA này áp dụng cho Qwen Image khi tạo ảnh, không gắn trực tiếp vào các model Upscale ESRGAN/RealESRGAN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Chọn model nền cho bộ LoRA",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { loraTargetModelId = "qwen_image_2_1" },
                            enabled = !showQwenLoraManager || loraTargetModelId != "qwen_image_2_1",
                            border = BorderStroke(
                                1.dp,
                                if (loraTargetModelId == "qwen_image_2_1") myAiAccentColor() else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("Qwen Base", color = if (loraTargetModelId == "qwen_image_2_1") myAiAccentContentColor() else MaterialTheme.colorScheme.onSurface)
                        }
                        OutlinedButton(
                            onClick = { loraTargetModelId = "qwen_image_2_1_turbo" },
                            enabled = !showQwenLoraManager || loraTargetModelId != "qwen_image_2_1_turbo",
                            border = BorderStroke(
                                1.dp,
                                if (loraTargetModelId == "qwen_image_2_1_turbo") myAiAccentColor() else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text("Qwen Turbo", color = if (loraTargetModelId == "qwen_image_2_1_turbo") myAiAccentContentColor() else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    OutlinedButton(
                        onClick = { showQwenLoraManager = !showQwenLoraManager },
                        modifier = Modifier.fillMaxWidth().testTag("toggle_upscale_qwen_lora_manager"),
                        border = BorderStroke(1.dp, myAiAccentColor())
                    ) {
                        Text(if (showQwenLoraManager) "Thu gọn quản lý LoRA" else "Mở quản lý và tải LoRA")
                    }
                }
            }
        }
        if (showQwenLoraManager) {
            item {
                DitLoraManagerCard(
                    modelId = loraTargetModelId,
                    modelName = loraTargetModelName,
                    modelsRootDir = modelsRootDir,
                    isRuntimeBusy = isBusy
                )
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    detailSpec?.let { spec ->
        AlertDialog(
            onDismissRequest = { detailSpec = null },
            title = { Text(spec.displayName, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(spec.shortDescription)
                    Text("Phù hợp: ${spec.bestFor}", style = MaterialTheme.typography.bodySmall)
                    Text("Biến thể thiết bị: ${spec.chipsetLabel}", style = MaterialTheme.typography.bodySmall)
                    if (spec.downloadArchive) {
                        Text("Gói tải: Qualcomm AI Hub ONNX ZIP · release v0.70.0", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Tệp: ${spec.fileName} · ${spec.sizeLabel}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (spec.downloadArchive) {
                        Text("Nguồn: Qualcomm AI Hub Models · Real-ESRGAN x4plus · release v0.70.0", style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (spec.id == LocalDreamUpscalerManager.REAL_ESRGAN_X4PLUS_W8A8_ID) {
                                "Gói: ONNX W8A8 · 16.7 MB weights · ưu tiên HTP trên Snapdragon."
                            } else {
                                "Gói: ONNX FLOAT32 · 63.9 MB weights · bản tham chiếu chất lượng."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text("Tensor: RGB NCHW FLOAT32 [1,3,128,128] → [1,3,512,512] · scale 4× · giá trị input [0,1].", style = MaterialTheme.typography.bodySmall)
                        Text("Runtime: ONNX Runtime 1.30.0 · QNN HTP ưu tiên trên Snapdragon, CPU fallback khi QNN không khả dụng hoặc graph không được hỗ trợ.", style = MaterialTheme.typography.bodySmall)
                        Text("Kiểm tra: CRC của ZIP entries, fingerprint SHA-256 nội bộ và xác minh metadata tensor khi chạy. Qualcomm không công bố SHA-256 upstream trong release manifest.", style = MaterialTheme.typography.bodySmall)
                        Text("Giấy phép: BSD-3-Clause.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(if (spec.runtime == "ONNX") "Nguồn: OpenModelDB · mirror ONNX trên Hugging Face" else "Nguồn: Hugging Face · xororz/upscaler", style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (spec.isCompatible) "Tệp tải về được kiểm tra SHA-256 trước khi đưa vào sử dụng."
                            else spec.compatibilityMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (spec.isCompatible) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                        )
                        if (spec.runtime == "ONNX") {
                            Text("Kiến trúc: DAT · scale 4× · RGB · ONNX Runtime với QNN HTP ưu tiên / CPU fallback.", style = MaterialTheme.typography.bodySmall)
                            Text("Giấy phép: CC BY 4.0 · Tác giả model: Helaman / Philip Hofmann (ghi công khi phân phối).", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("Model chạy cục bộ; ảnh không được tải lên máy chủ model.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailSpec = null }) { Text("Đóng") }
            }
        )
    }

    deleteSpec?.let { spec ->
        AlertDialog(
            onDismissRequest = { deleteSpec = null },
            title = { Text("Xóa model upscale?") },
            text = {
                Text("${spec.displayName} sẽ bị xóa khỏi bộ nhớ ứng dụng. Bạn có thể tải lại bất cứ lúc nào.")
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        val toDelete = spec
                        deleteSpec = null
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) {
                                manager.deleteModel(hardwareProfile, toDelete.id)
                            }
                            installed[toDelete.id] = false
                            selectedModelId = manager.selectedModelId()
                            statusMessage = if (deleted) "Đã xóa ${toDelete.displayName}." else "Không thể xóa model."
                            refreshKey++
                        }
                    }
                ) { Text("Xóa model", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSpec = null }) { Text("Giữ lại") }
            }
        )
    }
}

@Composable
private fun ModelMeta(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ModelStatePill(label: String, positive: Boolean, warning: Boolean) {
    val background = when {
        positive -> myAiSelectedContainerColor()
        warning -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val foreground = when {
        positive -> myAiAccentContentColor()
        warning -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = background, shape = RoundedCornerShape(999.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / (1024.0 * 1024.0))
