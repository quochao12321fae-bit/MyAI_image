package com.example.ui.screens

import com.example.ui.components.MyAiIcons
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.modelcatalog.OpenModelProfile
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.HardwareProfile
import com.example.modelcatalog.HuggingFaceArchitecture
import com.example.modelcatalog.HuggingFaceModelImportPlan
import com.example.modelcatalog.ModelCatalogRegistry
import com.example.modelcatalog.ModelCompatibilityStatus
import com.example.modelcatalog.ModelEvaluationResult
import com.example.modelcatalog.ModelInstallState
import com.example.modelcatalog.RuntimeFailureReason
import com.example.ui.components.MyAiBadgeTone
import com.example.ui.screens.DitLoraManagerCard
import com.example.ui.components.MyAiEmptyStateCard
import com.example.ui.components.MyAiStatusBadge
import com.example.ui.components.MyAiTopBar
import com.example.ui.components.MyAiLineIcon
import com.example.ui.components.myAiFilterChipBorder
import com.example.ui.components.myAiFilterChipColors
import com.example.ui.components.myAiPrimaryButtonColors
import com.example.ui.theme.myAiInputContainerColor
import com.example.ui.theme.MyAiErrorRed
import com.example.ui.uiCopy
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import com.example.viewmodel.MainDestination
import com.example.viewmodel.ModelFilterCategory
import com.example.viewmodel.ModelManagerTab
import com.example.viewmodel.MyAiViewModel
import kotlinx.coroutines.launch

@Composable
fun ModelManagerScreen(
    viewModel: MyAiViewModel,
    hardwareProfile: HardwareProfile,
    models: List<ModelEvaluationResult>,
    activeModelId: String,
    selectedFilter: ModelFilterCategory,
    searchQuery: String,
    onOpenDrawer: () -> Unit
) {
    BackHandler {
        viewModel.navigateTo(MainDestination.CHAT)
    }

    val selectedTab by viewModel.modelManagerTab.collectAsStateWithLifecycle()
    val selectedDetailModelId by viewModel.selectedDetailModelId.collectAsStateWithLifecycle()
    val allEvaluatedModels by viewModel.evaluatedModels.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val catalogLoadError by viewModel.catalogLoadError.collectAsStateWithLifecycle()
    val isUpscaling by viewModel.isUpscaling.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val loadingModelId by viewModel.loadingModelId.collectAsStateWithLifecycle()

    var showManifestDialog by remember { mutableStateOf(false) }
    var showHardwareSheet by remember { mutableStateOf(false) }
    var manifestJsonDraft by remember { mutableStateOf("") }

    var showHuggingFaceDialog by remember { mutableStateOf(false) }
    var showLocalImportDialog by remember { mutableStateOf(false) }
    var huggingFaceRepositoryUrl by remember { mutableStateOf("") }
    var huggingFaceAccessToken by remember { mutableStateOf("") }
    var huggingFaceArchitecture by remember { mutableStateOf(HuggingFaceArchitecture.SD15) }
    var huggingFacePlan by remember { mutableStateOf<HuggingFaceModelImportPlan?>(null) }
    var huggingFaceBusy by remember { mutableStateOf(false) }
    var huggingFaceError by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()

    var pendingImportSpec by remember { mutableStateOf<AiModelSpec?>(null) }
    var pendingImportComponent by remember { mutableStateOf<String?>(null) }
    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val spec = pendingImportSpec
        val component = pendingImportComponent
        pendingImportSpec = null
        pendingImportComponent = null
        if (uris.isNotEmpty() && spec != null) {
            viewModel.importLocalModelUris(spec, uris, component)
        }
    }

    val installedCount = remember(allEvaluatedModels) {
        viewModel.installedModelsRepository.filterSelectableInstalledModels(allEvaluatedModels).size
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        MyAiTopBar(
            title = if (selectedTab == ModelManagerTab.LORAS) "LoRA" else if (selectedTab == ModelManagerTab.STORAGE) {
                "Bộ nhớ ứng dụng"
            } else if (selectedTab == ModelManagerTab.UPSCALERS) {
                uiCopy(appSettings.appLanguage, "Upscale", "Upscale", "超分")
            } else uiCopy(appSettings.appLanguage, "Mô hình AI", "AI Models", "AI 模型"),
            subtitle = if (selectedTab == ModelManagerTab.LORAS) "Lựa chọn và trọng số riêng cho từng model" else if (selectedTab == ModelManagerTab.STORAGE) {
                "Dung lượng model, LoRA và tệp được MyAI quản lý"
            } else if (selectedTab == ModelManagerTab.UPSCALERS) {
                uiCopy(
                    appSettings.appLanguage,
                    "Quản lý model phóng đại ảnh",
                    "Manage on-device upscalers",
                    "管理本地超分模型"
                )
            } else uiCopy(
                appSettings.appLanguage,
                "$installedCount/${allEvaluatedModels.size} mô hình đã xác minh trên thiết bị",
                "$installedCount/${allEvaluatedModels.size} verified models on device",
                "已验证 $installedCount/${allEvaluatedModels.size} 个本地模型"
            ),
            onOpenDrawer = onOpenDrawer,
            actions = {
                IconButton(
                    onClick = { showHardwareSheet = true },
                    modifier = Modifier.size(40.dp).testTag("hardware_info_button")
                ) {
                    Icon(
                        MyAiIcons.Memory,
                        contentDescription = "Thông tin thiết bị",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        )

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                val visibleTabs = listOf(
                    ModelManagerTab.ALL_MODELS,
                    ModelManagerTab.INSTALLED,
                    ModelManagerTab.LORAS,
                    ModelManagerTab.UPSCALERS,
                    ModelManagerTab.CUSTOM_MODELS,
                    ModelManagerTab.STORAGE
                )
                val visibleSelectedIndex = visibleTabs.indexOf(selectedTab).coerceAtLeast(0)
                ScrollableTabRow(
                    edgePadding = 4.dp,
                    selectedTabIndex = visibleSelectedIndex,
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    indicator = { tabPositions ->
                        if (visibleSelectedIndex < tabPositions.size) {
                            TabRowDefaults.SecondaryIndicator(
                                Modifier.tabIndicatorOffset(tabPositions[visibleSelectedIndex]),
                                height = 2.dp,
                                color = myAiAccentColor()
                            )
                        }
                    },
                    divider = {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                    }
                ) {
                    visibleTabs.forEach { tab ->
                        val selected = selectedTab == tab
                        Tab(
                            selected = selected,
                            onClick = { viewModel.setModelManagerTab(tab) },
                            text = {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("model_tab_${tab.name.lowercase()}")
                        )
                    }
                }

                if (selectedTab != ModelManagerTab.LORAS && selectedTab != ModelManagerTab.CUSTOM_MODELS && selectedTab != ModelManagerTab.UPSCALERS && selectedTab != ModelManagerTab.STORAGE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                    onValueChange = { viewModel.setModelSearchQuery(it) },
                    placeholder = {
                        Text(uiCopy(appSettings.appLanguage, "Tìm mô hình", "Search models", "搜索模型"))
                    },
                    leadingIcon = {
                        MyAiLineIcon(MyAiIcons.Search, modifier = Modifier.size(18.dp), tint = if (searchQuery.isNotBlank()) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { viewModel.setModelSearchQuery("") },
                                modifier = Modifier.testTag("clear_model_search_button")
                            ) {
                                Icon(MyAiIcons.Close, contentDescription = "Xóa tìm kiếm")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = myAiInputContainerColor(),
                        unfocusedContainerColor = myAiInputContainerColor(),
                        focusedBorderColor = myAiAccentColor(),
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("model_search_input")
                    )
                    IconButton(
                        onClick = { viewModel.refreshAndScanModels() },
                        modifier = Modifier.size(48.dp).testTag("refresh_models_button")
                    ) {
                        Icon(
                            MyAiIcons.Refresh,
                            contentDescription = "Quét lại thiết bị và làm mới danh mục",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showLocalImportDialog = true },
                        modifier = Modifier.weight(1f).height(46.dp).testTag("local_model_import_open_button"),
                        border = BorderStroke(1.dp, myAiAccentColor())
                    ) {
                        Icon(MyAiIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tệp trên máy", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { huggingFacePlan = null; huggingFaceError = null; showHuggingFaceDialog = true },
                        modifier = Modifier.weight(1f).height(46.dp).testTag("huggingface_import_open_button"),
                        border = BorderStroke(1.dp, myAiAccentColor())
                    ) {
                        Icon(MyAiIcons.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Hugging Face", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        ModelFilterCategory.ALL,
                        ModelFilterCategory.CPU_GPU_COMPATIBLE,
                        ModelFilterCategory.NPU_COMPATIBLE,
                        ModelFilterCategory.INSTALLED,
                        ModelFilterCategory.PHOTOREALISTIC,
                        ModelFilterCategory.IMAGE_EDITING
                    ).forEach { cat ->
                        val selected = selectedFilter == cat
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.setModelFilter(cat) },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = selected),
                            label = {
                                Text(
                                    text = cat.label,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                }
            }
        }

        val catalogCard: @Composable (ModelEvaluationResult) -> Unit = { eval ->
            val needsKey = eval.spec.requiresAuthToken &&
                com.example.modelcatalog.CustomCheckpoints.civitaiUrl(eval.spec.id) != null
            var askKey by remember(eval.spec.id) { mutableStateOf(false) }
            if (askKey) {
                var key by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { askKey = false },
                    title = { Text("Tải từ Civitai") },
                    text = {
                        Column {
                            Text("Tác giả yêu cầu đăng nhập. Tạo khóa API trong phần cài đặt tài khoản Civitai. My AI chỉ dùng khóa cho lần tải này.")
                            OutlinedTextField(value = key, onValueChange = { key = it.trim() },
                                singleLine = true, label = { Text("Khóa API Civitai") },
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Password))
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = key.isNotBlank(), onClick = {
                            viewModel.downloadOrResumeModel(eval.spec, key)
                            askKey = false
                        }) { Text("Tải xuống") }
                    },
                    dismissButton = { TextButton(onClick = { askKey = false }) { Text("Hủy") } }
                )
            }
            MinimalModelCatalogCard(
                eval = eval,
                isSelectedActive = eval.spec.id == activeModelId,
                isDefaultModel = eval.spec.id == appSettings.defaultModelId,
                onSelectModel = {
                    viewModel.selectActiveModel(eval.spec.id)
                    viewModel.navigateTo(MainDestination.CHAT)
                },
                onDownloadOrResume = {
                    if (eval.spec.id == ModelCatalogRegistry.ID_WAI15_QNN) {
                        pendingImportSpec = eval.spec
                        pendingImportComponent = null
                        importFileLauncher.launch(arrayOf("*/*"))
                    } else if (needsKey) askKey = true else viewModel.downloadOrResumeModel(eval.spec)
                },
                onPauseDownload = { viewModel.pauseModelDownload(eval.spec) },
                onCancelDownload = { viewModel.cancelModelDownload(eval.spec) },
                onRetryDownload = { if (needsKey) askKey = true else viewModel.retryModelDownload(eval.spec) },
                onOpenDetail = { viewModel.openModelDetail(eval.spec.id) }
            )
        }
        if (selectedTab == ModelManagerTab.CUSTOM_MODELS) {
            OpenModelScreen(viewModel, allEvaluatedModels.map { it.spec }.filter { it.id.startsWith("custom_") },
                isGenerating || isUpscaling || loadingModelId != null, Modifier.weight(1f)) {
                item {
                    Text("Checkpoint tải trực tiếp · Thử nghiệm", style = MaterialTheme.typography.titleMedium)
                    Text("Tổng dung lượng gồm cả tệp dùng chung. Dùng chung tệp LoRA, lưu riêng cài đặt. Chưa xác minh mức RAM đỉnh so với Qwen Base.",
                        style = MaterialTheme.typography.bodySmall)
                }
                items(allEvaluatedModels.filter { com.example.modelcatalog.CustomCheckpoints.contains(it.spec.id) },
                    key = { it.spec.id }) { eval ->
                    Column {
                        Text(eval.spec.description, style = MaterialTheme.typography.bodySmall)
                        catalogCard(eval)
                    }
                }
            }
        } else if (selectedTab == ModelManagerTab.LORAS) {
            LoraWorkspace(allEvaluatedModels, activeModelId, viewModel.downloadManager.modelsRootDir,
                isUpscaling || isGenerating || loadingModelId != null, Modifier.weight(1f))
        } else if (selectedTab == ModelManagerTab.UPSCALERS) {
            UpscaleModelManagerScreen(
                hardwareProfile = hardwareProfile,
                isBusy = isUpscaling || isGenerating || loadingModelId != null,
                modifier = Modifier.weight(1f)
            )
        } else if (selectedTab == ModelManagerTab.STORAGE) {
            StorageManagerScreen(
                modelSpecs = allEvaluatedModels.map { it.spec },
                modelsRootDir = viewModel.downloadManager.modelsRootDir,
                activeModelId = activeModelId,
                modelInventoryKey = allEvaluatedModels.fold(1) { hash, item ->
                    31 * hash + item.spec.id.hashCode() +
                        item.verifiedFilesOnDisk.hashCode() +
                        item.missingOrInvalidFilesOnDisk.hashCode()
                },
                isBusy = isUpscaling || isGenerating || loadingModelId != null,
                onDeleteModel = { viewModel.deleteInstalledModel(it) },
                onDeleteLora = { id, file -> viewModel.deleteLoraFromAppStorage(id, file) },
                modifier = Modifier.weight(1f)
            )
        } else {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("model_manager_list")
        ) {
            if (!catalogLoadError.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Không thể tải danh mục model: $catalogLoadError",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            OutlinedButton(onClick = { viewModel.reloadModelCatalog() }) {
                                Text("Tải lại danh mục")
                            }
                        }
                    }
                }
            }

            if (models.isEmpty()) {
                item {
                    val emptyTitle = when {
                        searchQuery.isNotBlank() -> "Không có model phù hợp với từ khóa '$searchQuery'."
                        selectedTab == ModelManagerTab.INSTALLED -> "Chưa có model nào được cài đặt trên thiết bị."
                        else -> "Không có model phù hợp với bộ lọc hiện tại."
                    }
                    MyAiEmptyStateCard(
                        title = emptyTitle,
                        subtitle = uiCopy(
                            appSettings.appLanguage,
                            "Bạn có thể đặt lại bộ lọc, quét thư mục thiết bị hoặc nhập gói model (.zip/.bin) từ bộ nhớ.",
                            "Reset filters, scan device storage, or import a model package (.zip/.bin).",
                            "您可以重置筛选条件、扫描设备目录或导入本地模型包。"
                        ),
                        icon = MyAiIcons.Memory,
                        actions = {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (searchQuery.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = { viewModel.setModelSearchQuery("") },
                                        border = BorderStroke(1.dp, myAiAccentColor()),
                                        modifier = Modifier.testTag("empty_clear_search_button")
                                    ) {
                                        Text("Xóa tìm kiếm")
                                    }
                                }
                                OutlinedButton(
                                    onClick = { viewModel.resetAllModelFilters() },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.testTag("empty_reset_filters_button")
                                ) {
                                    Text("Đặt lại bộ lọc")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.reloadModelCatalog() },
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.testTag("empty_reload_catalog_button")
                                ) {
                                    Text("Tải lại danh mục")
                                }
                            }
                        }
                    )
                }
            }

            items(models, key = { it.spec.id }) { eval ->
                catalogCard(eval)
            }
        }
        }
    }

    val activeDetail = if (selectedTab == ModelManagerTab.LORAS || selectedTab == ModelManagerTab.UPSCALERS || selectedTab == ModelManagerTab.STORAGE) null else
        allEvaluatedModels.find { it.spec.id == selectedDetailModelId }
    if (activeDetail != null) {
        ModelDetailDialog(
            eval = activeDetail,
            isDefaultModel = activeDetail.spec.id == appSettings.defaultModelId,
            modelsRootDir = viewModel.downloadManager.modelsRootDir,
            isRuntimeBusy = isGenerating || isUpscaling || loadingModelId != null,
            onSetDefault = { viewModel.setDefaultModel(activeDetail.spec.id) },
            onImportLocalFile = { component ->
                pendingImportSpec = activeDetail.spec
                pendingImportComponent = component
                importFileLauncher.launch(arrayOf("*/*"))
            },
            onDeleteModel = {
                viewModel.deleteInstalledModel(activeDetail.spec)
                viewModel.openModelDetail(null)
            },
            onSelectRecommendedAlternative = { altId ->
                viewModel.openModelDetail(null)
                viewModel.selectActiveModel(altId)
            },
            onDismiss = { viewModel.openModelDetail(null) }
        )
    }

    if (showLocalImportDialog) {
        val importableSpecs = allEvaluatedModels
            .map { it.spec }
            .filter { it.version != OpenModelProfile.FORMAT && it.requiredWeightFiles.isNotEmpty() }
        AlertDialog(
            onDismissRequest = { showLocalImportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Nhập model từ thiết bị", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Chọn model đích trước khi mở bộ chọn tệp. Model nhiều thành phần cần chọn đủ các tệp còn thiếu trong một lần hoặc dùng gói ZIP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    importableSpecs.forEach { spec ->
                        OutlinedButton(
                            onClick = {
                                pendingImportSpec = spec
                                showLocalImportDialog = false
                                importFileLauncher.launch(arrayOf("*/*"))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(spec.displayName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${spec.requiredWeightFiles.size} thành phần · ${spec.fileFormat} · RAM tối thiểu ${spec.minRamMb} MB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocalImportDialog = false }) { Text("Đóng") }
            }
        )
    }

    if (showHardwareSheet) {
        val checklist = remember(activeModelId, hardwareProfile) {
            viewModel.getActiveModelNativeChecklist()
        }
        val llmDiag by viewModel.llmDiagnostics.collectAsStateWithLifecycle()
        AlertDialog(
            onDismissRequest = { showHardwareSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Chẩn đoán Phần cứng & Local Dream Backend", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Chipset: ${hardwareProfile.socManufacturer} ${hardwareProfile.socModel} (${hardwareProfile.cpuAbi})", style = MaterialTheme.typography.bodySmall)
                    Text("NPU: ${hardwareProfile.hexagonNpuVersion} • System QNN: ${hardwareProfile.hasSystemQnnHtpSo}", style = MaterialTheme.typography.bodySmall)
                    Text("Option A (Native Binary): libstable_diffusion_core.so=${hardwareProfile.hasNativeCoreExecutable} • libdit_engine.so=${hardwareProfile.hasDitEngineExecutable}", style = MaterialTheme.typography.bodySmall)
                    Text("Option B (Local Dream HTTP 127.0.0.1:8081): ${if (hardwareProfile.isLocalDreamHttpServerReachable) "Đang chạy" else "Chưa bật"}", style = MaterialTheme.typography.bodySmall)
                    Text("Runtime JNI: QNN=${hardwareProfile.hasAppBundledQnnJni} • MNN=${hardwareProfile.hasAppBundledMnnJni}", style = MaterialTheme.typography.bodySmall)
                    Text("RAM: ${hardwareProfile.availableRamMb}/${hardwareProfile.totalRamMb} MB • Trống: ${hardwareProfile.freeStorageMb} MB", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Text("4 Giai đoạn Sẵn sàng Tạo ảnh:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    checklist.stages().forEach { (stage, passed) ->
                        Text("• ${stage.labelVi}: ${if (passed) "ĐẠT" else "CHƯA"}", style = MaterialTheme.typography.labelSmall)
                    }
                    Text(checklist.honestStatusBannerVi, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Text("Local LLM (Độc lập với tạo ảnh): ${llmDiag.status.labelVi}", style = MaterialTheme.typography.labelSmall)
                    OutlinedButton(
                        onClick = {
                            showHardwareSheet = false
                            manifestJsonDraft = ModelCatalogRegistry.exportCatalogManifestJson()
                            showManifestDialog = true
                        },
                        border = BorderStroke(1.dp, myAiAccentColor())
                    ) {
                        Text("Cập nhật Manifest JSON")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHardwareSheet = false }) {
                    Text("Đóng", color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showHuggingFaceDialog) {
        val hardwareEvaluation = huggingFacePlan?.let { plan ->
            viewModel.hardwareDetector.evaluateModelCompatibility(
                plan.spec,
                hardwareProfile,
                hasVerifiedWeightsOnDisk = false
            )
        }
        val hardwareBlocked = hardwareEvaluation?.compatibilityStatus?.let { status ->
            status in setOf(
                ModelCompatibilityStatus.INCOMPATIBLE_ABI,
                ModelCompatibilityStatus.UNSUPPORTED_ON_DEVICE,
                ModelCompatibilityStatus.INSUFFICIENT_MEMORY
            )
        } == true

        AlertDialog(
            onDismissRequest = { if (!huggingFaceBusy) showHuggingFaceDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text("Hugging Face Model Import", fontWeight = FontWeight.SemiBold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Dán URL repository. MyAI sẽ đọc danh sách file, nhận diện layout Local Dream và kiểm tra yêu cầu thiết bị trước khi cho phép tải.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = huggingFaceRepositoryUrl,
                        onValueChange = {
                            huggingFaceRepositoryUrl = it
                            huggingFacePlan = null
                            huggingFaceError = null
                        },
                        label = { Text("Repository URL") },
                        placeholder = { Text("https://huggingface.co/owner/model-name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("huggingface_repository_url")
                    )
                    Text("Model architecture", fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HuggingFaceArchitecture.entries.forEach { architecture ->
                            FilterChip(
                                selected = huggingFaceArchitecture == architecture,
                                onClick = {
                                    huggingFaceArchitecture = architecture
                                    huggingFacePlan = null
                                    huggingFaceError = null
                                },
                                label = { Text(architecture.label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = huggingFaceAccessToken,
                        onValueChange = {
                            huggingFaceAccessToken = it
                            huggingFacePlan = null
                            huggingFaceError = null
                        },
                        label = { Text("Hugging Face Read Token (không bắt buộc)") },
                        placeholder = { Text("hf_…") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("huggingface_access_token")
                    )
                    OutlinedButton(
                        onClick = {
                            coroutineScope.launch {
                                huggingFaceBusy = true
                                huggingFaceError = null
                                huggingFacePlan = null
                                val result = viewModel.analyzeHuggingFaceRepository(
                                    repositoryUrl = huggingFaceRepositoryUrl,
                                    architecture = huggingFaceArchitecture,
                                    accessToken = huggingFaceAccessToken
                                )
                                result.onSuccess { huggingFacePlan = it }
                                    .onFailure { huggingFaceError = it.message ?: "Không thể phân tích repository." }
                                huggingFaceBusy = false
                            }
                        },
                        enabled = !huggingFaceBusy && huggingFaceRepositoryUrl.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("huggingface_analyze_button")
                    ) {
                        if (huggingFaceBusy) {
                            LinearProgressIndicator(modifier = Modifier.width(24.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (huggingFaceBusy) "Đang phân tích…" else "Phân tích repository")
                    }
                    if (huggingFaceBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    huggingFaceError?.let { error ->
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    huggingFacePlan?.let { plan ->
                        HorizontalDivider()
                        Text(plan.spec.displayName, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Backend: ${plan.spec.localDreamBackendType} • ${plan.spec.runtimeFamily.label}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "RAM tối thiểu: ${plan.spec.minRamMb} MB • Dung lượng tải: ${plan.spec.approximateSizeLabel}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        hardwareEvaluation?.let { evaluation ->
                            Text(
                                "Thiết bị ${hardwareProfile.socModel}: ${evaluation.compatibilityStatus.badgeText}. ${evaluation.compatibilityReason}",
                                color = if (hardwareBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (!hardwareBlocked && !evaluation.readinessMatrix.canLoadModel) {
                                Text(
                                    "Có thể nhập và tải model, nhưng runtime native hiện tại chưa đủ điều kiện nạp. Sau khi cài APK có đúng core/QNN/DiT runtime, ứng dụng sẽ kiểm tra và nạp lại.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text("Thành phần đã đối chiếu", fontWeight = FontWeight.SemiBold)
                        plan.files.forEach { file ->
                            Text(
                                "• ${file.repositoryPath} → ${file.destinationName} (${file.sizeBytes / (1024L * 1024L)} MB)",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        plan.checks.forEach { check ->
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(
                                    MyAiIcons.CheckCircle,
                                    contentDescription = null,
                                    tint = myAiAccentContentColor(),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(check, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Text(
                        "Lưu ý: file .safetensors/.ckpt gốc không tự động trở thành model chạy được. FLUX/DiT và GGUF cần manifest myai-localdream.json để khai báo đúng pipeline và các thành phần đi kèm. Access Token chỉ được giữ trong bộ nhớ khi tải, không lưu vào file metadata.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        huggingFacePlan?.let { plan ->
                            viewModel.importHuggingFaceModel(plan, huggingFaceAccessToken)
                            showHuggingFaceDialog = false
                        }
                    },
                    enabled = huggingFacePlan != null && !huggingFaceBusy && !hardwareBlocked,
                    colors = myAiPrimaryButtonColors(),
                    modifier = Modifier.testTag("huggingface_add_download_button")
                ) {
                    Text("Thêm & tải model")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!huggingFaceBusy) showHuggingFaceDialog = false },
                    enabled = !huggingFaceBusy
                ) {
                    Text("Đóng")
                }
            }
        )
    }

    if (showManifestDialog) {
        AlertDialog(
            onDismissRequest = { showManifestDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Model Catalog Manifest (JSON)", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    OutlinedTextField(
                        value = manifestJsonDraft,
                        onValueChange = { manifestJsonDraft = it },
                        minLines = 8,
                        maxLines = 14,
                        textStyle = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manifest_json_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateCatalogFromManifestJson(manifestJsonDraft)
                        showManifestDialog = false
                    },
                    colors = myAiPrimaryButtonColors(),
                    modifier = Modifier.testTag("apply_manifest_json_button")
                ) {
                    Text("Cập nhật")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManifestDialog = false }) {
                    Text("Đóng")
                }
            }
        )
    }
}

@Composable
private fun MinimalModelCatalogCard(
    eval: ModelEvaluationResult,
    isSelectedActive: Boolean,
    isDefaultModel: Boolean,
    onSelectModel: () -> Unit,
    onDownloadOrResume: () -> Unit,
    onPauseDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRetryDownload: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val spec = eval.spec
    val sizeLabel = if (spec.downloadSizeBytes >= 1_000_000_000L) {
        String.format("%.2f GB", spec.downloadSizeBytes / 1_000_000_000.0)
    } else if (spec.downloadSizeBytes >= 1_000_000L) {
        String.format("%.0f MB", spec.downloadSizeBytes / 1_000_000.0)
    } else {
        String.format("%.0f KB", spec.downloadSizeBytes / 1024.0)
    }

    val isInstalled = eval.installState == ModelInstallState.INSTALLED ||
        eval.installState == ModelInstallState.READY ||
        eval.installState == ModelInstallState.GENERATING

    val badgeTone = when {
        isSelectedActive && isInstalled -> MyAiBadgeTone.GOLD_ACTIVE
        isInstalled -> MyAiBadgeTone.SUCCESS
        eval.installState == ModelInstallState.ERROR ||
            eval.compatibilityStatus == ModelCompatibilityStatus.UNSUPPORTED_ON_DEVICE -> MyAiBadgeTone.ERROR
        eval.compatibilityStatus == ModelCompatibilityStatus.EXPERIMENTAL ||
            eval.compatibilityStatus == ModelCompatibilityStatus.MISSING_RUNTIME -> MyAiBadgeTone.WARNING
        else -> MyAiBadgeTone.NEUTRAL
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isSelectedActive) 1.5.dp else 1.dp,
            color = if (isSelectedActive) myAiAccentColor() else MaterialTheme.colorScheme.outline
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model_card_${spec.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = spec.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isDefaultModel) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                MyAiIcons.Star,
                                contentDescription = "Mặc định",
                                tint = myAiAccentColor(),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "$sizeLabel • ${spec.runtimeFamily.label} • RAM ≥ ${spec.minRamMb} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!eval.experimentalWarningVi.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = eval.experimentalWarningVi,
                            style = MaterialTheme.typography.labelSmall,
                            color = myAiAccentContentColor()
                        )
                    }
                    if (spec.id.startsWith("custom_")) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "Chế độ thử nghiệm: cảnh báo tương thích chưa xác minh không khóa nút Dùng thử; kết quả nạp thật sẽ quyết định.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                MyAiStatusBadge(
                    text = if (isInstalled) eval.installState.label else eval.compatibilityStatus.badgeText,
                    tone = badgeTone
                )
            }

            if (eval.installState == ModelInstallState.DOWNLOADING ||
                eval.installState == ModelInstallState.PAUSED ||
                eval.installState == ModelInstallState.VERIFYING
            ) {
                Spacer(modifier = Modifier.height(10.dp))
                val speedMb = String.format("%.1f MB/s", eval.downloadSpeedBytesPerSec / (1024.0 * 1024.0))
                Text(
                    text = "${eval.installState.label}: ${eval.downloadProgressPercent}% ($speedMb)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { (eval.downloadProgressPercent / 100f).coerceIn(0f, 1f) },
                    color = myAiAccentColor(),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            if (!eval.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = eval.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        isInstalled -> {
                            Button(
                                onClick = onSelectModel,
                                // Custom models are explicitly trialable once their
                                // files are installed and verified. Heuristic compatibility
                                // estimates must not disable the native load attempt.
                                enabled = if (spec.id.startsWith("custom_")) {
                                    isInstalled
                                } else {
                                    eval.readinessMatrix.canLoadModel
                                },
                                colors = if (isSelectedActive) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = myAiSelectedContainerColor(),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    )
                                } else {
                                    myAiPrimaryButtonColors()
                                },
                                border = if (isSelectedActive) BorderStroke(1.dp, myAiAccentColor()) else null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("select_model_${spec.id}")
                            ) {
                                Icon(
                                    MyAiIcons.CheckCircle,
                                    contentDescription = null,
                                    tint = if (isSelectedActive) myAiAccentContentColor() else MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        isSelectedActive -> "Đang dùng"
                                        spec.id.startsWith("custom_") -> "Dùng thử"
                                        else -> "Dùng"
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        eval.installState == ModelInstallState.DOWNLOADING -> {
                            OutlinedButton(
                                onClick = onPauseDownload,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, myAiAccentColor()),
                                modifier = Modifier.testTag("pause_model_${spec.id}")
                            ) {
                                Icon(MyAiIcons.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Tạm dừng")
                            }
                            OutlinedButton(
                                onClick = onCancelDownload,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.testTag("cancel_model_${spec.id}")
                            ) {
                                Icon(MyAiIcons.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Hủy")
                            }
                        }

                        eval.installState == ModelInstallState.PAUSED -> {
                            Button(
                                onClick = onDownloadOrResume,
                                colors = myAiPrimaryButtonColors(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("resume_model_${spec.id}")
                            ) {
                                Icon(MyAiIcons.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tiếp tục")
                            }
                            OutlinedButton(
                                onClick = onCancelDownload,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.testTag("cancel_paused_${spec.id}")
                            ) {
                                Text("Hủy")
                            }
                        }

                        spec.id == ModelCatalogRegistry.ID_WAI15_QNN -> {
                            Button(onClick = onDownloadOrResume, enabled = eval.readinessMatrix.canInstall,
                                colors = myAiPrimaryButtonColors(), shape = RoundedCornerShape(12.dp)) {
                                Text("Nhập ZIP")
                            }
                        }

                        eval.installState == ModelInstallState.ERROR -> {
                            Button(
                                onClick = onRetryDownload,
                                colors = myAiPrimaryButtonColors(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("retry_model_${spec.id}")
                            ) {
                                Icon(MyAiIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Thử lại")
                            }
                        }

                        else -> {
                            Button(
                                onClick = onDownloadOrResume,
                                enabled = eval.readinessMatrix.canDownload &&
                                    eval.runtimeFailureReason != RuntimeFailureReason.INCOMPATIBLE_ABI,
                                colors = myAiPrimaryButtonColors(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("download_model_${spec.id}")
                            ) {
                                Icon(MyAiIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Tải xuống")
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onOpenDetail,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.testTag("detail_model_${spec.id}")
                ) {
                    Icon(
                        MyAiIcons.Info,
                        contentDescription = null,
                        tint = myAiAccentContentColor(),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Chi tiết")
                }
            }
        }
    }
}

@Composable
private fun ModelDetailDialog(
    eval: ModelEvaluationResult,
    isDefaultModel: Boolean,
    modelsRootDir: java.io.File,
    isRuntimeBusy: Boolean,
    onSetDefault: () -> Unit,
    onImportLocalFile: (String?) -> Unit,
    onDeleteModel: () -> Unit,
    onSelectRecommendedAlternative: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val spec = eval.spec
    val isInstalled = eval.installState == ModelInstallState.INSTALLED ||
        eval.installState == ModelInstallState.READY ||
        eval.installState == ModelInstallState.GENERATING

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = spec.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(spec.description, style = MaterialTheme.typography.bodySmall)
                if (spec.id == ModelCatalogRegistry.ID_ILLUSTRIOUS_V17 || spec.id == ModelCatalogRegistry.ID_WAI15_QNN) {
                    Text("Bắt đầu với 20 bước, CFG 7 và DPM. Giữ seed khi so sánh. " +
                        "Để chỉnh ảnh, thêm một ảnh gốc rồi chọn biến đổi toàn ảnh hoặc tô vùng cần sửa. " +
                        "Giảm độ thay đổi để giữ nét gốc. Cạnh dài là 1024 px.",
                        style = MaterialTheme.typography.bodySmall)
                    Text(spec.technicalNotes, style = MaterialTheme.typography.bodySmall)
                }
                if (!eval.experimentalWarningVi.isNullOrBlank()) {
                    Text(
                        text = eval.experimentalWarningVi,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = myAiAccentContentColor()
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("ID: ${spec.id} (--type ${spec.localDreamBackendType})", style = MaterialTheme.typography.labelSmall)
                Text("Kiến trúc: ${spec.architecture}", style = MaterialTheme.typography.bodySmall)
                Text("Runtime: ${spec.runtimeFamily.label} • RAM tối thiểu: ${spec.minRamMb} MB", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Trạng thái: ${eval.installState.label} • [${eval.runtimeFailureReason.code}]",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text("Chẩn đoán: ${eval.compatibilityReason}", style = MaterialTheme.typography.bodySmall)
                Text("Xác minh toàn vẹn: ${eval.checksumVerificationStatus.badgeVi}", style = MaterialTheme.typography.labelSmall)
                Text(
                    eval.checksumVerificationStatus.detailVi,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!eval.recommendedAlternativeModelId.isNullOrBlank() &&
                    !(eval.readinessMatrix.canRunOnCpuGpu || eval.readinessMatrix.canRunOnNpu)
                ) {
                    OutlinedButton(
                        onClick = { onSelectRecommendedAlternative(eval.recommendedAlternativeModelId) },
                        border = BorderStroke(1.dp, myAiAccentColor()),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Chuyển sang model tương thích (${eval.recommendedAlternativeModelId})")
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    "Tệp trọng số bắt buộc (${spec.requiredWeightFiles.size} file):",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                spec.requiredWeightFiles.forEach { rf ->
                    val isVerified = eval.verifiedFilesOnDisk.contains(rf.fileName)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "• ${rf.fileName} — ${if (isVerified) "Đã xác minh" else "Chưa có"}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f)
                        )
                        // Klein 9B accepts a standalone replacement diffusion transformer.
                        // The other three runtime components remain installed in the same model directory.
                        val canReplaceKleinTransformer =
                            spec.id == ModelCatalogRegistry.ID_FLUX2_KLEIN_9B &&
                                rf.fileName == "dit.gguf"
                        if ((spec.id.startsWith("custom_") && spec.version != OpenModelProfile.FORMAT) || canReplaceKleinTransformer) {
                            TextButton(
                                onClick = { onImportLocalFile(rf.fileName) },
                                modifier = Modifier.testTag("replace_component_${rf.fileName}")
                            ) { Text(if (isVerified) "Thay" else "Nạp") }
                        }
                    }
                }

                if (isInstalled && supportsManagedLora(spec)) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        "LoRA cho model này",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Nhập LoRA .safetensors, chọn adapter đã cài, chỉnh strength và xem báo cáo tensor native ngay tại chi tiết model.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    DitLoraManagerCard(
                        modelId = spec.id,
                        modelName = spec.displayName,
                        modelsRootDir = modelsRootDir,
                        isRuntimeBusy = isRuntimeBusy
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("Nguồn: ${spec.downloadPackageUrl.ifBlank { spec.officialSourceUrl }}", style = MaterialTheme.typography.labelSmall)
                Text("Giấy phép: ${spec.licenseName}", style = MaterialTheme.typography.labelSmall)

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onImportLocalFile(null) },
                        border = BorderStroke(1.dp, myAiAccentColor()),
                        modifier = Modifier.testTag("import_model_${spec.id}")
                    ) {
                        Icon(MyAiIcons.FolderOpen, contentDescription = null, tint = myAiAccentContentColor(), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Nhập từ thiết bị")
                    }
                    if (isInstalled) {
                        OutlinedButton(
                            onClick = onSetDefault,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.testTag("default_model_${spec.id}")
                        ) {
                            Text(if (isDefaultModel) "Đang là mặc định" else "Đặt mặc định")
                        }
                        OutlinedButton(
                            onClick = onDeleteModel,
                            border = BorderStroke(1.dp, MyAiErrorRed.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("delete_model_${spec.id}")
                        ) {
                            Icon(MyAiIcons.Delete, contentDescription = null, tint = MyAiErrorRed, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Xóa", color = MyAiErrorRed)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng", color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

internal fun supportsManagedLora(spec: AiModelSpec): Boolean {
    val family = com.example.modelcatalog.CustomCheckpoints.family(spec.id)
    return when (family) {
        "qwen_image_2_1", "qwen_image_2_1_turbo", "qwen_image_2_1_omni",
        "qwen_image_2_1_uncensored_gguf" -> spec.localDreamBackendType == "qwen21"
        "flux2_klein_9b", "flux3_image_klein", "flux2_klein_4b", "z_image_turbo", "krea_2_turbo",
        com.example.modelcatalog.ModelCatalogRegistry.ID_ABSOLUTE_LORA,
        com.example.modelcatalog.ModelCatalogRegistry.ID_CYBER_XL_LORA -> true
        else -> false
    }
}

@Composable
private fun LoraWorkspace(models: List<ModelEvaluationResult>, activeId: String, root: java.io.File,
                          busy: Boolean, modifier: Modifier) {
    val installed = models.filter { it.installState in setOf(ModelInstallState.INSTALLED,
        ModelInstallState.READY, ModelInstallState.GENERATING) }.map { it.spec.id }.toSet()
    val targets = models.map { it.spec }.filter(::supportsManagedLora)
        .sortedBy { when (it.id) { activeId -> 0; in installed -> 1; else -> 2 } }
    var chosen by androidx.compose.runtime.saveable.rememberSaveable(activeId) { mutableStateOf(activeId) }
    var picking by remember { mutableStateOf(false) }
    val target = targets.find { it.id == chosen } ?: targets.firstOrNull()
    if (target == null) {
        Text("Chưa có model hỗ trợ LoRA trong danh mục.", Modifier.padding(16.dp))
        return
    }
    if (picking) {
        AlertDialog(onDismissRequest = { picking = false }, title = { Text("Chọn model cho LoRA") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    targets.forEach { spec ->
                        TextButton(onClick = { chosen = spec.id; picking = false },
                            modifier = Modifier.fillMaxWidth().testTag("select_lora_model_${spec.id}")) {
                            val state = when (spec.id) {
                                activeId -> "Đang chọn trong Chat"
                                in installed -> "Đã cài"
                                else -> "Chưa cài"
                            }
                            Text((if (target.id == spec.id) "✓ " else "") + spec.displayName + " · " + state,
                                Modifier.fillMaxWidth())
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { picking = false }) { Text("Đóng") } })
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
            Text(target.displayName, Modifier.weight(1f))
            Text("Đổi model ▾")
        }
        if (target.id != activeId || target.id !in installed) {
            Text(if (target.id !in installed) "Chưa cài model này. Bạn có thể chuẩn bị LoRA trước."
                else "Bạn đang chỉnh LoRA cho model khác với model trong Chat.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.runtime.key(target.id) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                DitLoraManagerCard(modelId = target.id, modelName = target.displayName,
                    modelsRootDir = root, isRuntimeBusy = busy)
            }
        }
    }
}
