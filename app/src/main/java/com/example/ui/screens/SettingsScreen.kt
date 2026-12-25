package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.datalocal.BackendSelectionMode
import com.example.datalocal.ThemeModePreference
import com.example.datalocal.UserAppSettings
import com.example.engine.EngineDiagnosticLogger
import com.example.engine.LoadedModelSession
import com.example.modelcatalog.HardwareProfile
import com.example.modelcatalog.ModelEvaluationResult
import com.example.modelcatalog.GenerationResolutionPolicy
import com.example.ui.components.MyAiTopBar
import com.example.ui.components.myAiFilterChipBorder
import com.example.ui.components.myAiFilterChipColors
import com.example.ui.components.myAiPrimaryButtonColors
import com.example.ui.components.myAiSwitchColors
import com.example.ui.theme.myAiInputContainerColor
import com.example.ui.theme.MyAiErrorRed
import com.example.ui.theme.MyAiSurfaceWhite
import com.example.ui.uiCopy
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import com.example.viewmodel.MainDestination
import com.example.viewmodel.MyAiViewModel
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(
    viewModel: MyAiViewModel,
    settings: UserAppSettings,
    hardwareProfile: HardwareProfile,
    evaluatedModels: List<ModelEvaluationResult>,
    loadedSession: LoadedModelSession?,
    onOpenDrawer: () -> Unit
) {
    BackHandler {
        viewModel.navigateTo(MainDestination.CHAT)
    }

    // MYAI_DIRECT_ROUTE_20261028_V2
    val context = LocalContext.current
    val activeModelId by viewModel.activeModelId.collectAsState()
    val lang = settings.appLanguage
    val l: (String, String, String) -> String = { vi, en, zh -> uiCopy(lang, vi, en, zh) }
    var langDropdown by remember { mutableStateOf(false) }
    var modelDropdown by remember { mutableStateOf(false) }
    val selectedModel = evaluatedModels.find { it.spec.id == activeModelId }
    val selectedDitModel = selectedModel?.spec?.takeIf {
        it.localDreamBackendType in setOf("zimage", "klein", "qwen21", "krea2turbo")
    }
    val generationConfig by viewModel.generationConfig.collectAsState()
    val installedModels = remember(evaluatedModels) {
        viewModel.installedModelsRepository.filterSelectableInstalledModels(evaluatedModels)
    }
    val installedCount = installedModels.size

    val switchingModelId by viewModel.loadingModelId.collectAsState()
    val isGenerating by viewModel.isGenerating.collectAsState()

    var keywordDraft by remember(settings.customBlockedKeywordsCsv) {
        mutableStateOf(settings.customBlockedKeywordsCsv)
    }
    var braveTokenDraft by remember { mutableStateOf("") }
    val braveConfigured by viewModel.braveKeyConfigured.collectAsState()
    var showFilterInfoDialog by remember { mutableStateOf(false) }
    var showHardwareDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var diagnosticLogs by remember { mutableStateOf(EngineDiagnosticLogger.getRecentLogs(60)) }

    LaunchedEffect(showLogsDialog) {
        while (showLogsDialog) {
            diagnosticLogs = EngineDiagnosticLogger.getRecentLogs(60)
            delay(1_000)
        }
    }
    var showClearDataConfirmation by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        MyAiTopBar(
            title = l("Cài đặt", "Settings", "设置"),
            onOpenDrawer = onOpenDrawer
        )

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_list")
        ) {
            // Qwen3-VL setup and AI analysis mode removed by user request.
            // Direct prompt to the selected image model is the only generation route.
            item {
                SettingsSectionCard(title = l("Mô hình AI", "AI models", "AI 模型")) {
                    selectedModel?.spec?.parameterSpec?.let { parameters ->
                        Text(
                            text = l("Kích thước ảnh", "Image size", "图片大小"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            selectedModel?.spec?.let(GenerationResolutionPolicy::presets).orEmpty()
                                .filter { (w, h) ->
                                    w <= settings.maxResolutionCap && h <= settings.maxResolutionCap
                                }.forEach { (w, h) ->
                                val selected = generationConfig.width == w && generationConfig.height == h
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.updateResolution(w, h) },
                                    colors = myAiFilterChipColors(),
                                    border = myAiFilterChipBorder(selected = selected),
                                    label = { Text("${w}×${h}") }
                                )
                            }
                        }
                    }
                    selectedModel?.spec?.parameterSpec?.let { parameters ->
                        Text(
                            text = l(
                                "Số bước tạo ảnh: ${generationConfig.steps}",
                                "Generation steps: ${generationConfig.steps}",
                                "生成步数：${generationConfig.steps}"
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = generationConfig.steps.coerceIn(parameters.minSteps, parameters.maxSteps).toFloat(),
                            onValueChange = { viewModel.updateSteps(it.toInt()) },
                            valueRange = parameters.minSteps.toFloat()..parameters.maxSteps.toFloat(),
                            enabled = parameters.minSteps < parameters.maxSteps && !isGenerating && switchingModelId == null,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.onSurface,
                                activeTrackColor = myAiAccentColor(),
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_preferred_steps")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.setPreferredStepsForActiveModel() },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, myAiAccentColor())
                            ) {
                                Text(l("Lưu cho model", "Save for model", "保存到模型"))
                            }
                            TextButton(onClick = { viewModel.resetPreferredStepsForActiveModel() }) {
                                Text(l("Mặc định", "Reset", "恢复默认"), color = myAiAccentContentColor())
                            }
                        }
                        Text(
                            text = l(
                                "Bước cao hơn không luôn tốt hơn; giới hạn theo từng model.",
                                "More steps are not always better; model limits apply.",
                                "更多步数不一定更好；受模型限制。"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = l("Đang sử dụng", "Current model", "当前模型"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Box {
                        OutlinedButton(
                            onClick = { modelDropdown = true },
                            enabled = installedCount > 0 && switchingModelId == null && !isGenerating,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (loadedSession != null) myAiAccentColor() else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_model_selector")
                        ) {
                            Icon(
                                Icons.Outlined.Memory,
                                contentDescription = null,
                                tint = myAiAccentContentColor(),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (switchingModelId != null) {
                                    l("Đang chuyển mô hình…", "Switching model…", "正在切换模型…")
                                } else {
                                    loadedSession?.modelName ?: l("Chọn mô hình đã tải", "Select installed model", "选择已安装的模型")
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text("⌄")
                        }
                        DropdownMenu(
                            expanded = modelDropdown,
                            onDismissRequest = { modelDropdown = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            installedModels.forEach { result ->
                                DropdownMenuItem(
                                    text = { Text(result.spec.displayName, style = MaterialTheme.typography.bodyMedium) },
                                    onClick = {
                                        modelDropdown = false
                                        viewModel.selectActiveModel(result.spec.id)
                                    }
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { viewModel.navigateTo(MainDestination.MODELS) },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_manage_models")
                    ) {
                        Text(l("Quản lý và tải mô hình", "Manage and download models", "管理和下载模型"))
                    }
                }
            }

            if (selectedDitModel != null) {
                item {
                    DitLoraManagerCard(
                        modelId = selectedDitModel.id,
                        modelName = selectedDitModel.displayName,
                        modelsRootDir = viewModel.downloadManager.modelsRootDir,
                        isRuntimeBusy = isGenerating || switchingModelId != null,
                        modelDirectory = viewModel.downloadManager.getModelDir(selectedDitModel.id)
                    )
                }
            }

            // 1. GIAO DIỆN
            item {
                SettingsSectionCard(title = l("Hiển thị và ngôn ngữ", "Appearance and language", "外观与语言")) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(l("Chủ đề", "Theme", "主题"), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeModePreference.entries.forEach { mode ->
                                ThemeModePreviewTile(
                                    mode = mode,
                                    selected = settings.themeMode == mode,
                                    label = when (mode) {
                                        ThemeModePreference.LIGHT -> l("Sáng", "Light", "浅色")
                                        ThemeModePreference.DARK -> l("Tối", "Dark", "深色")
                                        ThemeModePreference.SYSTEM -> l("Hệ thống", "System", "系统")
                                    },
                                    onClick = { viewModel.setThemeMode(mode) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(l("Ngôn ngữ", "Language", "语言"), style = MaterialTheme.typography.bodyMedium)
                        Box {
                            OutlinedButton(
                                onClick = { langDropdown = true },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, myAiAccentColor()),
                                modifier = Modifier.testTag("settings_language_selector")
                            ) {
                                Text(
                                    when (settings.appLanguage) {
                                        "Tiếng Việt" -> "Tiếng Việt"
                                        "English" -> "English"
                                        "简体中文" -> "简体中文"
                                        "Português (Brasil)" -> "Português (Brasil)"
                                        else -> l("Hệ thống", "System", "系统")
                                    }
                                )
                            }
                            DropdownMenu(
                                expanded = langDropdown,
                                onDismissRequest = { langDropdown = false },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                            ) {
                                listOf("Hệ thống", "Tiếng Việt", "English", "Português (Brasil)", "简体中文").forEach { language ->
                                    DropdownMenuItem(
                                        text = { Text(language) },
                                        onClick = {
                                            langDropdown = false
                                            viewModel.setAppLanguage(language)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(l("Bố cục", "Layout", "布局"), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = settings.compactChatDensity,
                                onClick = { viewModel.setCompactDensity(true) },
                                colors = myAiFilterChipColors(),
                                border = myAiFilterChipBorder(selected = settings.compactChatDensity),
                                label = { Text(l("Gọn", "Compact", "紧凑")) }
                            )
                            FilterChip(
                                selected = !settings.compactChatDensity,
                                onClick = { viewModel.setCompactDensity(false) },
                                colors = myAiFilterChipColors(),
                                border = myAiFilterChipBorder(selected = !settings.compactChatDensity),
                                label = { Text(l("Tiêu chuẩn", "Comfortable", "舒适")) }
                            )
                        }
                    }
                }
            }

            // 2. PROMPT VÀ QUYỀN KIỂM SOÁT
            item {
                SettingsSectionCard(
                    title = l("Tùy chỉnh tạo ảnh", "Image generation preferences", "图像生成设置"),
                    trailingAction = {
                        IconButton(
                            onClick = { showFilterInfoDialog = true },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = "Chi tiết bộ lọc",
                                tint = myAiAccentContentColor(),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                ) {
                    CompactSettingToggleRow(
                        title = l("Lọc từ khóa cá nhân", "Custom keyword filter", "自定义关键词过滤"),
                        checked = settings.enableAppPromptKeywordFilter,
                        onCheckedChange = { viewModel.setEnableAppPromptKeywordFilter(it) },
                        testTag = "switch_app_keyword_filter"
                    )

                    AnimatedVisibility(visible = settings.enableAppPromptKeywordFilter) {
                        OutlinedTextField(
                            value = keywordDraft,
                            onValueChange = {
                                keywordDraft = it
                                viewModel.setCustomBlockedKeywordsCsv(it)
                            },
                            label = {
                                Text(
                                    l(
                                        "Từ khóa chặn (phân tách dấu phẩy)",
                                        "Blocked keywords (comma-separated)",
                                        "屏蔽关键词（逗号分隔）"
                                    )
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = myAiInputContainerColor(),
                                unfocusedContainerColor = myAiInputContainerColor(),
                                focusedBorderColor = myAiAccentColor(),
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .testTag("input_custom_blocked_keywords")
                        )
                    }

                    CompactSettingToggleRow(
                        title = l("Tự động thêm Negative Prompt", "Auto-add negative prompt", "自动添加负面提示词"),
                        checked = settings.autoAppendDefaultNegativePrompt,
                        onCheckedChange = { viewModel.setAutoAppendDefaultNegativePrompt(it) },
                        testTag = "switch_auto_default_negative"
                    )

                    CompactSettingToggleRow(
                        title = l("Tự động áp dụng phong cách đã lưu", "Apply saved style automatically", "自动应用已保存风格"),
                        checked = settings.autoInjectWorkspaceStyleRules,
                        onCheckedChange = { viewModel.setAutoInjectWorkspaceStyleRules(it) },
                        testTag = "switch_auto_workspace_rules"
                    )

                    CompactSettingToggleRow(
                        title = l("Tự động gợi ý từ tìm kiếm", "Suggest from web search", "自动提供搜索建议"),
                        checked = settings.autoRewritePromptInResearchMode,
                        onCheckedChange = { viewModel.setAutoRewritePromptInResearchMode(it) },
                        testTag = "switch_auto_research_rewrite"
                    )

                    CompactSettingToggleRow(
                        title = l("Giới hạn an toàn theo phần cứng", "Hardware-safe limits", "硬件安全限制"),
                        checked = settings.enforceHardwareSafeParameterBounds,
                        onCheckedChange = { viewModel.setEnforceHardwareSafeParameterBounds(it) },
                        testTag = "switch_hardware_safe_bounds"
                    )

                    CompactSettingToggleRow(
                        title = l("Tự động ghép Bộ nhớ AI (RAG) vào Prompt", "Use AI memory (RAG) in prompt", "在提示词中使用 AI 记忆（RAG）"),
                        checked = settings.autoRetrieveMemoryRag,
                        onCheckedChange = { viewModel.setAutoRetrieveMemoryRag(it) },
                        testTag = "switch_auto_retrieve_memory_rag"
                    )

                    CompactSettingToggleRow(
                        title = l("Tự động trích xuất sở thích từ hội thoại", "Extract preferences from chat", "从对话提取偏好"),
                        checked = settings.autoExtractFactsFromChat,
                        onCheckedChange = { viewModel.setAutoExtractFactsFromChat(it) },
                        testTag = "switch_auto_extract_facts"
                    )

                    CompactSettingToggleRow(
                        title = l("Lưu Bộ nhớ Kinh nghiệm tạo ảnh cục bộ", "Save local generation experience memory", "保存本地生图经验记忆"),
                        checked = settings.enableExperienceMemory,
                        onCheckedChange = { viewModel.setEnableExperienceMemory(it) },
                        testTag = "switch_enable_experience_memory"
                    )

                    CompactSettingToggleRow(
                        title = l("Tự động thử lại hữu hạn (tối đa 2 lần) khi lỗi chất lượng", "Bounded auto-retry (max 2) on quality check fail", "质量检查未通过时有限自动重试（最多2次）"),
                        checked = settings.autoRetryOnQualityFail,
                        onCheckedChange = { viewModel.setAutoRetryOnQualityFail(it) },
                        testTag = "switch_auto_retry_quality"
                    )
                }
            }

            // 3. MODEL VÀ HIỆU NĂNG
            item {
                SettingsSectionCard(title = l("Hiệu năng", "Performance", "性能")) {
                    Text(
                        text = "Model mặc định ($installedCount/${evaluatedModels.size} đã cài • ${loadedSession?.modelName ?: "Chưa nạp"})",
                        style = MaterialTheme.typography.labelMedium,
                        color = myAiAccentContentColor(),
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = l(
                            "Chỉ các mô hình đã tải mới có thể chọn và nạp trực tiếp.",
                            "Only installed models can be loaded directly.",
                            "只能直接加载已安装的模型。"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(l("Bộ xử lý ưu tiên", "Preferred processor", "首选处理器"), style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BackendSelectionMode.entries.forEach { mode ->
                                val selected = settings.backendSelectionMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setBackendSelectionMode(mode) },
                                    colors = myAiFilterChipColors(),
                                    border = myAiFilterChipBorder(selected = selected),
                                    label = {
                                        Text(
                                            when (mode) {
                                                BackendSelectionMode.AUTO -> l("Tự động", "Auto", "自动")
                                                BackendSelectionMode.FORCE_CPU -> "CPU"
                                                BackendSelectionMode.FORCE_GPU -> "GPU"
                                                BackendSelectionMode.FORCE_NPU -> "NPU"
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(l("Độ phân giải tối đa", "Maximum resolution", "最高分辨率"), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val selectedBackendType = selectedModel?.spec?.localDreamBackendType
                            val modelMaxDimension = selectedModel?.spec?.let(GenerationResolutionPolicy::maxDimension) ?: 1024
                            val caps = when {
                                selectedBackendType == "sd15npu" -> listOf(512)
                                selectedBackendType in setOf("sdxl", "sdxlmnn") -> listOf(1024)
                                selectedDitModel != null -> listOf(512, 768, 1024, 1536, 2048)
                                else -> listOf(512, 768, 1024)
                            }.filter { it <= modelMaxDimension }
                            caps.forEach { cap ->
                                val selected = settings.maxResolutionCap.coerceAtMost(modelMaxDimension) == cap
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setMaxResolutionCap(cap) },
                                    colors = myAiFilterChipColors(),
                                    border = myAiFilterChipBorder(selected = selected),
                                    label = { Text("$cap") }
                                )
                            }
                        }
                    }
                    Text(
                        l(
                            "Giới hạn cạnh tối đa dựa trên cấu hình model; khả năng chạy thực tế còn phụ thuộc RAM và nhiệt độ thiết bị.",
                            "Maximum edge follows the model profile; actual feasibility also depends on device memory and thermals.",
                            "最大边长依据模型配置；实际运行还取决于设备内存和温度。"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.releaseMemoryResources() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, myAiAccentColor()),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(l("Giải phóng bộ nhớ", "Release memory", "释放内存"))
                        }
                    }
                }
            }

            // 4. QUYỀN RIÊNG TƯ VÀ DỮ LIỆU
            item {
                SettingsSectionCard(title = l("Quyền riêng tư và dữ liệu", "Privacy and data", "隐私与数据")) {
                    CompactSettingToggleRow(
                        title = l("Chế độ ngoại tuyến", "Offline mode", "离线模式"),
                        checked = settings.offlineModeOnly,
                        onCheckedChange = { viewModel.setOfflineModeOnly(it) },
                        testTag = "offline_mode_switch"
                    )

                    CompactSettingToggleRow(
                        title = l(
                            "Tự tra cứu để hỗ trợ tạo ảnh (chỉ gửi mô tả chữ)",
                            "Auto-research for images (text query only)",
                            "自动检索图片参考信息（仅文字查询）"
                        ),
                        checked = settings.autoResearchForImages && settings.allowInternetResearch && !settings.offlineModeOnly,
                        onCheckedChange = { viewModel.setAutoResearchForImages(it) },
                        testTag = "auto_research_for_images_switch"
                    )
                    Text(
                        text = l(
                            "Chỉ gửi tối đa 160 ký tự yêu cầu; không gửi ảnh mẫu. Bắt buộc duyệt trước khi tạo.",
                            "Sends up to 160 text characters, never reference images; review before generating.",
                            "仅发送最多160字的文字，不上传参考图片；生成前先确认。"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    CompactSettingToggleRow(
                        title = l("Tìm kiếm Internet khi cần", "Search web when needed", "需要时联网搜索"),
                        checked = settings.allowInternetResearch && !settings.offlineModeOnly,
                        onCheckedChange = { viewModel.setAllowInternetResearch(it) },
                        testTag = "allow_internet_switch"
                    )

                    Text(
                        text = if (braveConfigured) {
                            "Tìm kiếm web: Brave đã kết nối (khóa mã hóa trên thiết bị)"
                        } else {
                            "Tìm kiếm web: Wikipedia có sẵn; để tìm rộng hơn, kết nối Brave Search API."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = braveTokenDraft,
                        onValueChange = { braveTokenDraft = it.take(512) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Khóa Brave Search API (không bắt buộc)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = myAiInputContainerColor(),
                            unfocusedContainerColor = myAiInputContainerColor(),
                            focusedBorderColor = myAiAccentColor(),
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = braveTokenDraft.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, myAiAccentColor()),
                            onClick = {
                                viewModel.setBraveSearchKey(braveTokenDraft)
                                braveTokenDraft = ""
                            }
                        ) { Text("Kết nối tìm kiếm") }
                        OutlinedButton(
                            enabled = braveConfigured,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            onClick = {
                                viewModel.removeBraveSearchKey()
                                braveTokenDraft = ""
                            }
                        ) { Text("Ngắt kết nối") }
                    }
                    Text(
                        text = "Chỉ gửi câu truy vấn do bạn yêu cầu; không gửi ảnh gốc lên web. Trích đoạn tìm kiếm chưa được xác minh độc lập.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    CompactSettingToggleRow(
                        title = l("Lưu lịch sử trò chuyện", "Save chat history", "保存聊天记录"),
                        checked = settings.saveChatHistoryEnabled,
                        onCheckedChange = { viewModel.setSaveChatHistoryEnabled(it) },
                        testTag = "save_history_switch"
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.exportWorkspaceBackup() },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, myAiAccentColor()),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(l("Sao lưu dữ liệu", "Back up data", "备份数据"))
                        }
                        Button(
                            onClick = { showClearDataConfirmation = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MyAiErrorRed,
                                contentColor = MyAiSurfaceWhite
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(l("Xóa dữ liệu ứng dụng", "Clear app data", "清除应用数据"))
                        }
                    }
                }
            }

            // 5. THÔNG TIN
            item {
                SettingsSectionCard(title = l("Thông tin", "About", "关于")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(l("Phiên bản ứng dụng", "App version", "应用版本"), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "My AI v2.51.0 (Local Dream)",
                            style = MaterialTheme.typography.labelMedium,
                            color = myAiAccentContentColor(),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showHardwareDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.testTag("open_hardware_status_button")
                        ) {
                            Text(l("Trạng thái thiết bị", "Device status", "设备状态"))
                        }
                        OutlinedButton(
                            onClick = { showLicensesDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.testTag("open_licenses_button")
                        ) {
                            Text(l("Giấy phép mã nguồn mở", "Open-source licenses", "开源许可"))
                        }
                        OutlinedButton(
                            onClick = { diagnosticLogs = EngineDiagnosticLogger.getRecentLogs(60); showLogsDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.testTag("open_diagnostic_logs_button")
                        ) {
                            Text(l("Xem nhật ký chẩn đoán", "Diagnostic logs", "诊断日志"))
                        }
                    }
                }
            }
        }
    }

    if (showClearDataConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearDataConfirmation = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(l("Xác nhận xóa dữ liệu", "Confirm data deletion", "确认删除数据"), fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    l(
                        "Thao tác này sẽ xóa dữ liệu làm việc trong ứng dụng. Hãy sao lưu trước khi tiếp tục.",
                        "This will delete workspace data in the app. Back up your data before continuing.",
                        "此操作将删除应用内的工作区数据。继续前请先备份。"
                    )
                )
            },
            dismissButton = {
                TextButton(onClick = { showClearDataConfirmation = false }) {
                    Text(l("Hủy", "Cancel", "取消"))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearDataConfirmation = false
                    viewModel.clearAllWorkspaceData()
                }) {
                    Text(l("Xóa dữ liệu", "Delete data", "删除数据"), color = MyAiErrorRed, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showFilterInfoDialog) {
        AlertDialog(
            onDismissRequest = { showFilterInfoDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(l("Quyền kiểm soát Prompt & Bộ lọc", "Prompt controls & filters", "提示词控制与过滤"), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "• Lớp My AI: Không có danh sách từ khóa cấm ẩn (hardcoded blocklist) và không làm mờ ảnh đầu ra. Prompt chỉ được kiểm tra hoặc nối thêm khi bạn bật công tắc tương ứng.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "• Lớp Local Dream Engine: Đã lược bỏ SafetyChecker (CLIP filter) để tiết kiệm ~300 MB RAM.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "• Lớp Trọng số Model: Đặc tính dữ liệu huấn luyện nằm trong file trọng số (.mnn/.bin/.safetensors) của từng model.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilterInfoDialog = false }) {
                    Text(l("Đóng", "Close", "关闭"), color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showHardwareDialog) {
        AlertDialog(
            onDismissRequest = { showHardwareDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(l("Trạng thái thiết bị & Local Dream Backend", "Device & Local Dream backend", "设备与 Local Dream 后端"), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Chip: ${hardwareProfile.socManufacturer} ${hardwareProfile.socModel}", style = MaterialTheme.typography.bodySmall)
                    Text("ABI: ${hardwareProfile.cpuAbi} (arm64-v8a=${hardwareProfile.isArm64Supported})", style = MaterialTheme.typography.bodySmall)
                    Text("RAM: ${hardwareProfile.availableRamMb} / ${hardwareProfile.totalRamMb} MB (Trống ${hardwareProfile.freeStorageMb} MB ROM)", style = MaterialTheme.typography.bodySmall)
                    Text("NPU: ${hardwareProfile.hexagonNpuVersion} (QNN System=${hardwareProfile.hasSystemQnnHtpSo})", style = MaterialTheme.typography.bodySmall)
                    Text("Option A (Embedded Native): libstable_diffusion_core.so=${hardwareProfile.hasNativeCoreExecutable} • libdit_engine.so=${hardwareProfile.hasDitEngineExecutable}", style = MaterialTheme.typography.bodySmall)
                    Text("Option B (Local Dream HTTP 127.0.0.1:8081): ${if (hardwareProfile.isLocalDreamHttpServerReachable) "Đang kết nối" else "Chưa chạy"}", style = MaterialTheme.typography.bodySmall)
                    Text("Thư viện Runtime: QNN=${hardwareProfile.hasAppBundledQnnJni} • MNN=${hardwareProfile.hasAppBundledMnnJni}", style = MaterialTheme.typography.bodySmall)
                    Text("Backend khả dụng: ${hardwareProfile.verifiedExecutableBackend.displayName}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                TextButton(onClick = { showHardwareDialog = false }) {
                    Text(l("Đóng", "Close", "关闭"), color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(l("Giấy phép mã nguồn mở", "Open-source licenses", "开源许可"), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "• Local Dream (https://github.com/xororz/local-dream) — Tác giả: xororz — Giấy phép: Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "• Alibaba MNN (Mobile Neural Network) — Apache License 2.0.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "• Qualcomm QNN / AI Engine Direct SDK — Qualcomm Technologies, Inc.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "• FLUX.2 [klein] 4B / Z-Image-Turbo / Qwen-Image / Krea-2 — Tôn trọng giấy phép gốc của từng model trên Hugging Face.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text(l("Đóng", "Close", "关闭"), color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(l("Nhật ký chẩn đoán", "Diagnostic logs", "诊断日志"), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { diagnosticLogs = EngineDiagnosticLogger.getRecentLogs(60) }) {
                            Text(l("Làm mới", "Refresh", "刷新"))
                        }
                    }
                    if (diagnosticLogs.isEmpty()) {
                        Text(l("Chưa có bản ghi.", "No entries yet.", "暂无记录。"), style = MaterialTheme.typography.bodySmall)
                    } else {
                        diagnosticLogs.forEach { entry ->
                            Text(
                                text = "[${entry.level}] ${entry.tag}: ${entry.message}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (entry.level == "ERROR") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogsDialog = false }) {
                    Text(l("Đóng", "Close", "关闭"), color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

@Composable
private fun CompactSettingToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = myAiSwitchColors(),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun ThemeModePreviewTile(
    mode: ThemeModePreference,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = when (mode) {
        ThemeModePreference.DARK -> true
        ThemeModePreference.LIGHT -> false
        ThemeModePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val previewBackground = if (dark) Color(0xFF212121) else Color(0xFFFFFFFF)
    val previewSurface = if (dark) Color(0xFF2B2B2B) else Color(0xFFFFFFFF)
    val previewSubtle = if (dark) Color(0xFF303030) else Color(0xFFF7F7F8)
    val previewText = if (dark) Color(0xFFECECEC) else Color(0xFF202123)
    val previewMuted = if (dark) Color(0xFFA0A0A0) else Color(0xFF8E8E93)
    val previewBorder = if (dark) Color(0xFF404040) else Color(0xFFE5E5E5)

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("settings_theme_preview_${mode.name.lowercase()}"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) myAiAccentColor() else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(previewBackground)
                    .padding(7.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .width(23.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(previewText)
                        )
                        Box(
                            Modifier
                                .width(13.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(previewMuted)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(
                            Modifier
                                .width(20.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(previewSurface)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.9f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(previewText)
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(0.62f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(previewMuted)
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(previewSubtle)
                            )
                        }
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1
            )
            // Keep the preview's own outline color tied to the sample palette.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(previewBorder)
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val primary = title in listOf(
        "Xử lý câu lệnh", "Prompt routing", "提示词处理",
        "Mô hình AI", "AI models", "AI 模型",
        "Hiển thị và ngôn ngữ", "Appearance and language", "外观与语言"
    )
    val icon = when (title) {
        "Xử lý câu lệnh", "Prompt routing", "提示词处理" -> Icons.Outlined.AutoAwesome
        "Mô hình AI", "AI models", "AI 模型" -> Icons.Outlined.Memory
        "Hiển thị và ngôn ngữ", "Appearance and language", "外观与语言" -> Icons.Outlined.Palette
        "Tùy chỉnh tạo ảnh", "Image generation preferences", "图像生成设置" -> Icons.Outlined.Widgets
        "Hiệu năng", "Performance", "性能" -> Icons.Outlined.Tune
        "Quyền riêng tư và dữ liệu", "Privacy and data", "隐私与数据" -> Icons.Outlined.Lock
        "Thông tin", "About", "关于" -> Icons.Outlined.Info
        else -> Icons.Outlined.Tune
    }
    var expanded by rememberSaveable(title) { mutableStateOf(primary) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) myAiAccentColor() else MaterialTheme.colorScheme.outline
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = myAiSelectedContainerColor(),
                    border = BorderStroke(1.dp, myAiAccentColor()),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = myAiAccentContentColor()
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                trailingAction?.invoke()
                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(if (expanded) 180f else 0f),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) { content() }
            }
        }
    }
}
