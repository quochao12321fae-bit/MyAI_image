package com.example.ui.screens

import com.example.ui.components.MyAiIcons
import android.Manifest
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.R
import com.example.engine.InpaintMaskStroke
import com.example.engine.NormalizedMaskPoint
import com.example.engine.MaskViewportTransform
import com.example.datalocal.ChatMessageEntity
import com.example.datalocal.GeneratedImageEntity
import com.example.datalocal.GenerationSkillEntity
import com.example.datalocal.DitLoraRepository
import com.example.datalocal.DitLoraIdentity
import com.example.datalocal.ManagedDitLora
import com.example.datalocal.DitLoraCompatibilityStatus
import com.example.engine.GenerationProgress
import com.example.engine.LoadedModelSession
import com.example.modelcatalog.ModelCatalogRegistry
import com.example.modelcatalog.ModelEvaluationResult
import com.example.modelcatalog.ModelTaskCapability
import com.example.modelcatalog.GenerationResolutionPolicy
import com.example.research.ResearchSynthesisResult
import com.example.ui.components.MyAiAppBadge
import com.example.ui.components.MyAiRgbProgressIndicator
import com.example.ui.components.MyAiBrandWordmark
import com.example.ui.components.MyAiLineIcon
import com.example.ui.components.myAiFilterChipBorder
import com.example.ui.components.myAiFilterChipColors
import com.example.ui.components.myAiPrimaryButtonColors
import com.example.ui.components.myAiSwitchColors
import com.example.ui.myaiString
import com.example.ui.theme.myAiInputContainerColor
import com.example.ui.theme.MyAiSurfaceWhite
import com.example.ui.uiCopy
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import com.example.viewmodel.GenerationConfigUiState
import com.example.viewmodel.MainDestination
import com.example.viewmodel.MyAiViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: MyAiViewModel,
    evaluatedModels: List<ModelEvaluationResult>,
    activeModelId: String,
    loadedSession: LoadedModelSession?,
    messages: List<ChatMessageEntity>,
    generationConfig: GenerationConfigUiState,
    isGenerating: Boolean,
    generationProgress: GenerationProgress?,
    isResearchEnabled: Boolean,
    isResearchLoading: Boolean,
    latestResearchResult: ResearchSynthesisResult?,
    onOpenDrawer: () -> Unit,
    onBrandWordmarkTap: () -> Unit
) {
    val preflight by viewModel.promptPreflight.collectAsState()
    val userSettings by viewModel.appSettings.collectAsState()
    val feedbackTick by viewModel.feedbackTick.collectAsState()
    val generationSkills by viewModel.generationSkills.collectAsState(initial = emptyList())
    val isUpscaling by viewModel.isUpscaling.collectAsState()
    val isUpscalerPreparing by viewModel.isUpscalerPreparing.collectAsState()
    val upscaleStatusMessage by viewModel.upscaleStatusMessage.collectAsState()
    val upscaleProgressPercent by viewModel.upscaleProgressPercent.collectAsState()
    val context = LocalContext.current
    // MYAI_DIRECT_ROUTE_20261028_V2
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val activeModelEval = evaluatedModels.find { it.spec.id == activeModelId } ?: evaluatedModels.firstOrNull()
    val activeSpec = activeModelEval?.spec ?: ModelCatalogRegistry.allModels.first()
    val language = userSettings.appLanguage
    val loadingModelId by viewModel.loadingModelId.collectAsState()
    val canUndoMask by viewModel.canUndoMask.collectAsState()
    val canRedoMask by viewModel.canRedoMask.collectAsState()
    val installedModels = remember(evaluatedModels) {
        viewModel.installedModelsRepository.filterSelectableInstalledModels(evaluatedModels)
    }
    val switchingModel = loadingModelId != null
    val label: (String, String, String) -> String = { vi, en, zh -> uiCopy(language, vi, en, zh) }
    val hasIllustrationSheet = activeSpec.id == ModelCatalogRegistry.ID_ILLUSTRIOUS_V16 ||
        activeSpec.id == ModelCatalogRegistry.ID_ILLUSTRIOUS_V16_DMD2 ||
        activeSpec.id == ModelCatalogRegistry.ID_ILLUSTRIOUS_V17
    var showIllustration by remember(activeSpec.id) { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showEditOptions by remember { mutableStateOf(false) }
    var pendingPrompt by remember { mutableStateOf<String?>(null) }
    var upscaleTargetMessageId by remember { mutableStateOf<Long?>(null) }
    val draftPromptState = rememberSaveable { mutableStateOf(generationConfig.prompt) }
    val draftNegativePromptState = rememberSaveable { mutableStateOf(generationConfig.negativePrompt) }
    val draftSeedTextState = rememberSaveable { mutableStateOf(generationConfig.seedText) }

    LaunchedEffect(generationConfig.prompt) {
        if (pendingPrompt == null) draftPromptState.value = generationConfig.prompt
    }
    LaunchedEffect(generationConfig.negativePrompt) {
        draftNegativePromptState.value = generationConfig.negativePrompt
    }
    LaunchedEffect(generationConfig.seedText) {
        draftSeedTextState.value = generationConfig.seedText
    }
    LaunchedEffect(messages.lastOrNull()?.id) {
        val pending = pendingPrompt
        if (pending != null && messages.any { it.isUser && it.promptText == pending }) {
            pendingPrompt = null
        }
    }

    // AndroidManifest.xml already requests adjustResize. Do not subtract IME height again
    // so the composer rests flush against the keyboard with 0-8dp gap.
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    var followLatest by remember { mutableStateOf(true) }
    val showJumpToLatest by remember { derivedStateOf { listState.canScrollForward } }

    fun submitPrompt() {
        if (isGenerating || pendingPrompt != null || draftPromptState.value.isBlank()) return
        followLatest = true
        val promptToSubmit = draftPromptState.value.trim()
        pendingPrompt = promptToSubmit
        draftPromptState.value = ""
        keyboardController?.hide()
        focusManager.clearFocus()
        scrollScope.launch {
            viewModel.updatePrompt(promptToSubmit)
            val accepted = viewModel.requestPromptPreflight()
            if (!accepted && pendingPrompt == promptToSubmit) {
                pendingPrompt = null
                draftPromptState.value = promptToSubmit
            }
        }
    }

    if (preflight?.requiresReview == true) {
        PromptPreflightReviewDialog(
            review = preflight!!,
            selectedLanguage = userSettings.appLanguage,
            onDismiss = {
                val restore = pendingPrompt ?: preflight!!.originalPrompt
                viewModel.dismissPromptPreflight()
                pendingPrompt = null
                draftPromptState.value = restore
                viewModel.updatePrompt(restore)
            },
            onApprove = { prompt, negative, includeRefs, applyPrecision ->
                scrollScope.launch {
                    viewModel.approvePromptPreflight(prompt, negative, includeRefs, applyPrecision)
                }
            }
        )
    }

    var showAdvancedSheet by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachReferenceImageUri(uri)
        }
    }

    // SAF fallback for OEM galleries, cloud photo providers and devices where
    // the Android Photo Picker cannot return a readable content URI.
    val browseImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.attachReferenceImageUri(uri)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            pendingCameraFile?.let { file ->
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                viewModel.attachReferenceImageUri(uri)
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val camDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
            val photoFile = File(camDir, "capture_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = photoFile
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
            takePictureLauncher.launch(uri)
        }
    }

    LaunchedEffect(listState) {
        var wasScrolling = false
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (wasScrolling && !scrolling) {
                followLatest = !listState.canScrollForward
            }
            wasScrolling = scrolling
        }
    }

    val showPendingBubble = pendingPrompt != null &&
        messages.none { it.isUser && it.promptText == pendingPrompt }
    val finalItemIndex = messages.size + (if (showPendingBubble) 1 else 0) +
        (if (isGenerating) 1 else 0) - 1
    LaunchedEffect(messages.lastOrNull()?.id, pendingPrompt, isGenerating, generationProgress?.currentStep, generationProgress?.totalSteps) {
        if (followLatest && finalItemIndex >= 0) {
            listState.scrollToItem(finalItemIndex)
        }
    }

    val ledPhase = generationPhase(isGenerating)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. PREMIUM MINIMAL CHAT HEADER (58dp, 1dp warm border, Monogram + Title + InstalledModelPicker)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            onOpenDrawer()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("drawer_menu_button")
                    ) {
                        Icon(
                            imageVector = MyAiIcons.Menu,
                            contentDescription = label("Menu", "Menu", "菜单"),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    MyAiBrandWordmark(
                        modifier = Modifier.size(width = 60.dp, height = 28.dp)
                            .testTag("myai_in_app_header_logo")
                            .generationWordmark(ledPhase, MaterialTheme.colorScheme.surface.luminance() < 0.5f),
                        illuminated = isGenerating,
                        fontSize = 16.sp,
                        onMyTap = onBrandWordmarkTap
                    )
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    InstalledModelPicker(
                        models = installedModels,
                        loadedModelId = loadedSession?.modelId,
                        loadingModelId = loadingModelId,
                        language = language,
                        ledPhase = ledPhase,
                        enabled = !isGenerating && !switchingModel,
                        compact = true,
                        onSelect = viewModel::selectActiveModel,
                        onManage = { viewModel.navigateTo(MainDestination.MODELS) }
                    )
                    Spacer(Modifier.width(4.dp))
                }
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
            }
        }
        if (ledPhase != null) {
            ModelActivityStrip(
                phase = ledPhase,
                description = label("Mô hình đang hoạt động", "Model active", "模型运行中")
            )
        }

        // 2. CONVERSATION STREAM / EMPTY WORKSPACE GREETING
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (messages.isEmpty() && !isGenerating && pendingPrompt == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("empty_chat_workspace"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp)
                            .padding(horizontal = 28.dp)
                            .testTag("empty_chat_greeting"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // The former large image in box 2 and duplicate title in box 3
                        // are replaced by ONE compact transparent, theme-aware wordmark.
                        Box(
                            modifier = Modifier.testTag("empty_greeting_title"),
                            contentAlignment = Alignment.Center
                        ) {
                            MyAiBrandWordmark(
                                modifier = Modifier.size(width = 146.dp, height = 48.dp)
                                    .testTag("myai_in_app_welcome_logo"),
                                fontSize = 30.sp
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = label(
                                "Xin Chào! Tôi có thể giúp được gì cho bạn?",
                                "Hello! How can I help you?",
                                "你好！我能为你做些什么？"
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("empty_greeting_message")
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("chat_messages_list")
                ) {
                    items(messages, key = { it.id }) { msg ->
                        @Suppress("UNUSED_VARIABLE")
                        val currentFeedbackTick = feedbackTick
                        ChatMessageCard(
                            message = msg,
                            selectedLanguage = userSettings.appLanguage,
                            userFeedback = viewModel.imageFeedback(msg.generatedImageId ?: 0L),
                            onRateImage = { accurate -> viewModel.rateGeneratedImage(msg, accurate) },
                            onPreviewFullScreen = { path ->
                                viewModel.openFullScreenImage(
                                    GeneratedImageEntity(
                                        id = msg.generatedImageId ?: 0L,
                                        conversationId = msg.conversationId,
                                        prompt = msg.promptText,
                                        negativePrompt = msg.negativePrompt,
                                        imagePath = path,
                                        thumbnailPath = msg.thumbnailPath ?: path,
                                        originalReferencePath = msg.referencePathsList().firstOrNull(),
                                        modelId = msg.modelId,
                                        modelName = msg.modelDisplayName,
                                        backendUsed = msg.backendUsed,
                                        width = msg.width,
                                        height = msg.height,
                                        steps = msg.steps,
                                        guidanceScale = msg.guidanceScale,
                                        seed = msg.seed,
                                        sampler = msg.sampler,
                                        editMode = msg.editMode,
                                        durationMs = msg.durationMs,
                                        createdAt = msg.createdAt
                                    )
                                )
                            },
                            onContinueEditing = { path, mode ->
                                viewModel.useGeneratedImageAsReference(path, mode)
                            },
                            onCreateVariation = {
                                viewModel.generateVariationFromMessage(msg)
                            },
                            onSaveToDevice = { path ->
                                viewModel.saveImageToDeviceGallery(path)
                            },
                            onShareImage = { path ->
                                viewModel.shareImageFile(path, msg.promptText)
                            },
                            onCopyPrompt = { text ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("My AI Prompt", text))
                            },
                            selectedUpscalerModelId = viewModel.selectedUpscalerModelId(),
                            onPrepareUpscaler = viewModel::prepareUpscalerModel,
                            onUpscale = { modelId ->
                                val sourcePath = msg.generatedImagePath?.takeIf { it.isNotBlank() }
                                val imageId = msg.generatedImageId
                                if (imageId != null && sourcePath != null) {
                                    upscaleTargetMessageId = msg.id
                                    viewModel.upscaleGalleryImage(
                                        GeneratedImageEntity(
                                            id = imageId,
                                            conversationId = msg.conversationId,
                                            prompt = msg.promptText,
                                            negativePrompt = msg.negativePrompt,
                                            imagePath = sourcePath,
                                            thumbnailPath = msg.thumbnailPath ?: sourcePath,
                                        originalReferencePath = msg.referencePathsList().firstOrNull(),
                                        modelId = msg.modelId,
                                        modelName = msg.modelDisplayName,
                                        backendUsed = msg.backendUsed,
                                        width = msg.width,
                                        height = msg.height,
                                        steps = msg.steps,
                                        guidanceScale = msg.guidanceScale,
                                        seed = msg.seed,
                                        sampler = msg.sampler,
                                        editMode = msg.editMode,
                                        durationMs = msg.durationMs,
                                            createdAt = msg.createdAt
                                        ),
                                        modelId = modelId,
                                    )
                                }
                            },
                            isUpscaling = isUpscaling,
                            isUpscalerPreparing = isUpscalerPreparing,
                            isUpscaleTarget = upscaleTargetMessageId == msg.id,
                            upscaleStatusMessage = if (upscaleTargetMessageId == msg.id) upscaleStatusMessage else null,
                            upscaleProgressPercent = if (upscaleTargetMessageId == msg.id) upscaleProgressPercent else null
                        )
                    }

                    if (showPendingBubble) pendingPrompt?.let { pending ->
                        item(key = "outgoing_pending_message") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 20.dp,
                                        topEnd = 20.dp,
                                        bottomStart = 20.dp,
                                        bottomEnd = 6.dp
                                    ),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .widthIn(max = 320.dp)
                                        .clickable {
                                            if (!isGenerating) {
                                                draftPromptState.value = pending
                                                viewModel.updatePrompt(pending)
                                                pendingPrompt = null
                                            }
                                        }
                                        .testTag("outgoing_pending_message")
                                ) {
                                    Text(
                                        text = pending,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    if (isGenerating) {
                        item {
                            ActiveGenerationProgressCard(
                                ledPhase = ledPhase,
                                progress = generationProgress,
                                modelName = activeSpec.displayName,
                                language = language,
                                onCancel = { viewModel.cancelGeneration() }
                            )
                        }
                    }
                }

                if (showJumpToLatest) {
                    Surface(
                        onClick = {
                            followLatest = true
                            scrollScope.launch {
                                val last = listState.layoutInfo.totalItemsCount - 1
                                if (last >= 0) listState.animateScrollToItem(last)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .size(44.dp)
                            .testTag("jump_to_latest_button"),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, myAiAccentColor()),
                        tonalElevation = 1.dp,
                        shadowElevation = 2.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = MyAiIcons.ExpandMore,
                                contentDescription = label(
                                    "Xem tin nhắn mới nhất",
                                    "Jump to latest message",
                                    "查看最新消息"
                                ),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. ONLINE RESEARCH RESULT PANEL (if active)
        AnimatedVisibility(visible = latestResearchResult != null || isResearchLoading) {
            ResearchResultCard(
                isLoading = isResearchLoading,
                result = latestResearchResult,
                onApplyPrompt = { synthesis ->
                    viewModel.applyResearchPromptToComposer(synthesis)
                },
                onDismiss = { viewModel.dismissResearchResult() }
            )
        }

        // 4. COMPACT REFERENCE ATTACHMENTS STRIP
        if (generationConfig.referenceAttachments.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    generationConfig.referenceAttachments.take(3).forEach { attachment ->
                        AsyncImage(
                            model = File(attachment.internalPath),
                            contentDescription = label("Ảnh tham khảo", "Reference image", "参考图片"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, myAiAccentColor(), RoundedCornerShape(10.dp))
                        )
                    }
                    Text(
                        text = label(
                            "${generationConfig.referenceAttachments.size} ảnh tham chiếu",
                            "${generationConfig.referenceAttachments.size} reference images",
                            "${generationConfig.referenceAttachments.size} 张参考图片"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showEditOptions = !showEditOptions }) {
                        Text(
                            text = label("Chỉnh sửa", "Edit", "编辑"),
                            color = myAiAccentContentColor(),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconButton(
                        onClick = { viewModel.clearReferenceAttachments() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = MyAiIcons.Close,
                            contentDescription = label("Bỏ ảnh", "Remove images", "移除图片"),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (showEditOptions && !keyboardVisible) {
                val isDitEdit = activeSpec.localDreamBackendType in com.example.engine.editLoraBackends
                var editLoras by remember(activeSpec.id) { mutableStateOf(emptyList<ManagedDitLora>()) }
                var editNotice by remember(activeSpec.id) { mutableStateOf("Đang kiểm tra LoRA…") }
                if (isDitEdit) {
                    val repo = remember(activeSpec.id) {
                        DitLoraRepository(viewModel.downloadManager.getModelDir(activeSpec.id))
                    }
                    val revision by repo.libraryRevision.collectAsState()
                    LaunchedEffect(repo, revision) {
                        try {
                            val skipped = mutableListOf<String>()
                            val selected = withContext(Dispatchers.IO) {
                                if (!repo.isUseLoraEnabled()) null else repo.loadActiveForRequest(hasReferences = true) { file, reason ->
                                    skipped += "Bỏ qua $file · $reason"
                                }
                            }
                            editLoras = selected.orEmpty()
                            editNotice = when {
                                selected == null -> "LoRA đang tắt"
                                skipped.isNotEmpty() -> skipped.joinToString("\n")
                                selected.isEmpty() -> "Chưa chọn LoRA"
                                else -> ""
                            }
                        } catch (e: java.io.IOException) {
                            editLoras = emptyList()
                            editNotice = e.message ?: "Không đọc được LoRA"
                        }
                    }
                }
                val adjusted = com.example.engine.scaledEditLoras(activeSpec.id, editLoras, generationConfig.editLoraScale)
                val adjustable = com.example.engine.scaledEditLoras(activeSpec.id, editLoras, .75f) != editLoras
                val summary = adjusted.joinToString("  ·  ") {
                    val name = if (DitLoraIdentity.canonicalFileName(it.fileName) == DitLoraIdentity.MIRA_OMNI)
                        "Mira + Omni" else it.fileName.substringBeforeLast('.')
                    "$name × %.2f".format(it.strength)
                }.let { listOf(it, editNotice).filter { line -> line.isNotBlank() }.joinToString("\n") }
                val omniMask = editLoras.any { DitLoraIdentity.omniBaseForTurbo(it.fileName) != null }
                val krea = activeSpec.localDreamBackendType == "krea2turbo"
                val plan = if (krea) com.example.engine.ReferenceEditPlan(false, false, false,
                    generationConfig.editStrength.coerceIn(.05f, .99f))
                else com.example.engine.qwenEditPlan(
                    com.example.modelcatalog.CustomCheckpoints.family(activeSpec.id),
                    generationConfig.editMode, omniMask, generationConfig.preserveLayout,
                    generationConfig.editStrength
                )
                val recipe = if (isDitEdit) remember(activeSpec.id, editLoras, generationConfig.steps,
                    generationConfig.guidanceScale, generationConfig.sampler) {
                    runCatching {
                        com.example.engine.samplingForAdapters(activeSpec.id, generationConfig.steps,
                            generationConfig.guidanceScale, generationConfig.sampler,
                            editLoras.map { it.fileName }, editLoras.mapNotNull { it.turboStepCount })
                    }.getOrNull()
                } else null
                ReferenceAttachmentsStrip(
                    attachments = generationConfig.referenceAttachments,
                    targetWidth = generationConfig.width,
                    targetHeight = generationConfig.height,
                    editPlan = plan.takeIf { isDitEdit },
                    recipe = recipe,
                    adapterSummary = summary,
                    editScale = generationConfig.editLoraScale.takeIf { adjustable },
                    onScaleChange = viewModel::updateEditLoraScale,
                    latentEdit = krea,
                    onLayoutChange = viewModel::updatePreserveLayout,
                    supportedCapabilities = activeSpec.capabilities,
                    selectedEditMode = generationConfig.editMode,
                    editStrength = generationConfig.editStrength,
                    outputMaskOnly = activeSpec.localDreamBackendType == "flux3klein" || omniMask,
                    showEditStrength = when (activeSpec.localDreamBackendType) {
                        "flux3klein" -> false
                        "qwen21" -> plan.denoise != null && !plan.fullMaskSchedule
                        "klein" -> generationConfig.editMode == ModelTaskCapability.INPAINT_MASK
                        else -> true
                    },
                    inpaintMaskRect = generationConfig.inpaintMaskRect,
                    inpaintMaskStrokes = generationConfig.inpaintMaskStrokes,
                    canUndoMask = canUndoMask,
                    canRedoMask = canRedoMask,
                    onSelectEditMode = { viewModel.updateEditMode(it) },
                    onEditStrengthChange = { viewModel.updateEditStrength(it) },
                    onMaskStrokeCommitted = { viewModel.addInpaintMaskStroke(it) },
                    onUndoMask = { viewModel.undoMaskRect() },
                    onRedoMask = { viewModel.redoMaskRect() },
                    onResetMask = { viewModel.resetMaskRect() },
                    onRemoveAttachment = { viewModel.removeReferenceAttachment(it) },
                     onClearAll = { viewModel.clearReferenceAttachments() },
                     onDoneEditing = { showEditOptions = false }
                )
            }
        }

        // 5. SEGMENTED MODE SELECTOR + COMPOSER AREA (Flush with IME)
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Direct-only edition: no AI analysis toggle or VLM controls.
                if (isResearchEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = myAiSelectedContainerColor(),
                            border = BorderStroke(1.dp, myAiAccentColor())
                        ) {
                            Text(
                                text = label("Internet bật", "Web active", "联网已开启"),
                                style = MaterialTheme.typography.labelSmall,
                                color = myAiAccentContentColor(),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Text-entry state is observed by PromptInputField and PromptSendButton,
                // not by this large ChatScreen composition scope.
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = myAiInputContainerColor(),
                    border = if (isGenerating) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth().generationBorder(ledPhase, 24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasIllustrationSheet && !keyboardVisible) {
                            Surface(
                                onClick = { showIllustration = true },
                                enabled = !isGenerating && !switchingModel && pendingPrompt == null,
                                color = myAiSelectedContainerColor(), shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Soạn anime   ·   ${generationConfig.width} × ${generationConfig.height}   ·   ${generationConfig.steps} bước  ›",
                                    color = myAiAccentContentColor(), style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                            }
                        }
                        PromptInputField(
                            draftPromptState = draftPromptState,
                            placeholder = label("Nhắn My AI…", "Message My AI…", "向 My AI 发送消息…"),
                            onSend = { submitPrompt() }
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            // '+' Attachment & Tools Button
                            Box {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .clickable { showAttachMenu = true }
                                        .testTag("attach_image_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        MyAiLineIcon(MyAiIcons.Add, modifier = Modifier.size(19.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = showAttachMenu,
                                    onDismissRequest = { showAttachMenu = false },
                                    modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(label("Ảnh từ điện thoại", "Choose photo", "选择照片")) },
                                        leadingIcon = {
                                            Icon(
                                                MyAiIcons.AddPhotoAlternate,
                                                contentDescription = null,
                                                tint = myAiAccentContentColor()
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(label("Duyệt thư viện / tệp ảnh", "Browse gallery / image files", "浏览图库/图像文件")) },
                                        leadingIcon = {
                                            Icon(
                                                MyAiIcons.Photo,
                                                contentDescription = null,
                                                tint = myAiAccentContentColor()
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            browseImageLauncher.launch(arrayOf("image/*"))
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(label("Chụp ảnh", "Camera", "拍摄照片")) },
                                        leadingIcon = {
                                            Icon(
                                                MyAiIcons.CameraAlt,
                                                contentDescription = null,
                                                tint = myAiAccentContentColor()
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            val hasPerm = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (hasPerm) {
                                                val dir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
                                                val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
                                                pendingCameraFile = file
                                                takePictureLauncher.launch(
                                                    FileProvider.getUriForFile(
                                                        context,
                                                        "${context.packageName}.fileprovider",
                                                        file
                                                    )
                                                )
                                            } else {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(label("Thư viện ảnh", "Gallery", "图库")) },
                                        leadingIcon = {
                                            Icon(
                                                MyAiIcons.Library,
                                                contentDescription = null,
                                                tint = myAiAccentContentColor()
                                            )
                                        },
                                        onClick = {
                                            showAttachMenu = false
                                            viewModel.navigateTo(MainDestination.GALLERY)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (isResearchEnabled) label("Tắt tra cứu Internet", "Turn web research off", "关闭网络搜索")
                                                else label("Tra cứu Internet", "Web research", "网络搜索")
                                            )
                                        },
                                        leadingIcon = { MyAiLineIcon(MyAiIcons.Globe, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            showAttachMenu = false
                                            viewModel.toggleResearchModeInChat(!isResearchEnabled)
                                        }
                                    )
                                }
                            }

                            // Model parameters: resolution, steps, CFG, sampler and seed.
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable { showAdvancedSheet = true }
                                    .testTag("model_parameters_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    MyAiLineIcon(MyAiIcons.Tune, modifier = Modifier.size(19.dp))
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            if (isGenerating) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .clickable { viewModel.cancelGeneration() }
                                        .testTag("cancel_generation_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        MyAiLineIcon(MyAiIcons.Stop, tint = MyAiSurfaceWhite, modifier = Modifier.size(19.dp))
                                    }
                                }
                            } else {
                                PromptSendButton(
                                    draftPromptState = draftPromptState,
                                    onClick = { submitPrompt() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showIllustration && hasIllustrationSheet) {
        IllustrationSheet(activeSpec, generationConfig, draftPromptState.value, draftNegativePromptState.value,
            viewModel.engineOrchestrator.synthesizer, loadedSession?.modelId == activeSpec.id,
            onDismiss = { showIllustration = false },
            onApply = { text, negative, size, steps, cfg, sampler ->
                draftPromptState.value = text
                draftNegativePromptState.value = negative
                viewModel.updatePrompt(text)
                viewModel.updateNegativePrompt(negative)
                viewModel.updateResolution(size.first, size.second)
                viewModel.updateSteps(steps)
                viewModel.updateGuidanceScale(cfg)
                viewModel.updateSampler(sampler)
                showIllustration = false
            })
    }

    // Advanced Generation Parameters Bottom Sheet
    var loraOrigin by rememberSaveable { mutableStateOf<String?>(null) }
    if (showAdvancedSheet) {
        val pendingLora by viewModel.pendingLora.collectAsState()
        val returnId = loraReturnModel(activeSpec.id, loraOrigin, installedModels.map { it.spec.id }.toSet())
        val backendBusy = isGenerating || isUpscaling || switchingModel
        val relatedId = relatedLoraCheckpoint(activeSpec.id)
        val related = evaluatedModels.firstOrNull { it.spec.id == relatedId }
        val closeParameters = {
            viewModel.updateNegativePrompt(draftNegativePromptState.value)
            viewModel.updateSeedConfig(draftSeedTextState.value, generationConfig.useRandomSeed)
            showAdvancedSheet = false
        }
        ModalBottomSheet(
            onDismissRequest = closeParameters,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            AdvancedParametersSheetContent(
                activeSpec = activeSpec,
                modelsRootDir = viewModel.downloadManager.modelsRootDir,
                config = generationConfig,
                negativePromptState = draftNegativePromptState,
                seedTextState = draftSeedTextState,
                skills = generationSkills,
                onApplySkill = { skill ->
                    if (viewModel.applyGenerationSkill(skill)) {
                        draftPromptState.value = skill.prompt
                        draftNegativePromptState.value = skill.negativePrompt
                        draftSeedTextState.value = skill.seedText
                        viewModel.updatePrompt(skill.prompt)
                    }
                },
                onSaveSkill = { name, existingId ->
                    viewModel.saveGenerationSkill(
                        name = name,
                        modelId = activeSpec.id,
                        config = generationConfig.copy(
                            prompt = draftPromptState.value,
                            negativePrompt = draftNegativePromptState.value,
                            seedText = draftSeedTextState.value
                        ),
                        existingId = existingId
                    )
                },
                onDeleteSkill = viewModel::deleteGenerationSkill,
                onResolutionSelect = { w, h -> viewModel.updateResolution(w, h) },
                onStepsChange = { viewModel.updateSteps(it) },
                onCfgChange = { viewModel.updateGuidanceScale(it) },
                onSamplerSelect = { viewModel.updateSampler(it) },
                onQualitySelect = { viewModel.updateQualityMode(it) },
                onSeedChange = { seedStr, random ->
                    draftSeedTextState.value = seedStr
                    if (random != generationConfig.useRandomSeed) {
                        viewModel.updateSeedConfig(seedStr, random)
                    }
                },
                onNegativePromptChange = { draftNegativePromptState.value = it },
                onCropRatioSelect = { viewModel.setCropRatioForUpload(it) },
                onClose = closeParameters,
                backendBusy = backendBusy,
                onLoraOff = if (returnId == null) null else ({ viewModel.selectActiveModel(returnId) }),
                relatedLoraContent = {
                    if (related != null) {
                        RelatedLoraCard(
                            target = related,
                            modelsRootDir = viewModel.downloadManager.modelsRootDir,
                            installed = installedModels.any { it.spec.id == related.spec.id },
                            busy = backendBusy,
                            requested = pendingLora == related.spec.id,
                            onCancel = viewModel::cancelLoraSwitch,
                            onSwitch = {
                                loraOrigin = activeSpec.id
                                viewModel.enableCheckpointLora(related.spec, installedModels.any { it.spec.id == related.spec.id })
                            }
                        )
                    }
                }
            )
        }
    }
}

/** Small restart scope for prompt typing; keystrokes do not invalidate ChatScreen. */
@Composable
private fun PromptInputField(
    draftPromptState: MutableState<String>,
    placeholder: String,
    onSend: () -> Unit
) {
    val draftPrompt by draftPromptState
    BasicTextField(
        value = draftPrompt,
        onValueChange = { draftPromptState.value = it },
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.onSurface
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        maxLines = 5,
        minLines = 1,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag("prompt_input_field"),
        decorationBox = { inner ->
            Box {
                if (draftPrompt.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                inner()
            }
        }
    )
}

/** Isolates draft-dependent enabled/color state from the message-list composition. */
@Composable
private fun PromptSendButton(
    draftPromptState: MutableState<String>,
    onClick: () -> Unit
) {
    val hasDraft = draftPromptState.value.isNotBlank()
    Surface(
        shape = CircleShape,
        color = if (hasDraft) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (hasDraft) myAiAccentColor() else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .clickable(enabled = hasDraft) { onClick() }
            .testTag("submit_generate_button")
    ) {
        Box(contentAlignment = Alignment.Center) {
            MyAiLineIcon(
                MyAiIcons.Send,
                tint = if (hasDraft) MyAiSurfaceWhite else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Header Model Picker Pill.
 * Displays ONLY verified installed models; never fabricates a loaded model session.
 */
private fun alignResolutionToEight(value: Double): Int =
    (((value / 8.0) + 0.5).toInt() * 8).coerceAtLeast(128)

private fun resolutionPresetTier(width: Int, height: Int): String = when (val edge = maxOf(width, height)) {
    in 2000..Int.MAX_VALUE -> "2K"
    in 1500..1999 -> "1.5K"
    in 960..1499 -> "1K"
    else -> "${edge}px"
}

private fun resolutionOrientation(width: Int, height: Int): String = when {
    width == height -> "Vuông"
    height > width -> "Dọc"
    else -> "Ngang"
}

@Composable
private fun InstalledModelPicker(
    models: List<ModelEvaluationResult>,
    loadedModelId: String?,
    loadingModelId: String?,
    language: String,
    ledPhase: androidx.compose.runtime.State<Float>?,
    enabled: Boolean,
    compact: Boolean,
    onSelect: (String) -> Unit,
    onManage: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val loaded = models.find { it.spec.id == loadedModelId }
    val loading = models.find { it.spec.id == loadingModelId }
    val label = when {
        loadingModelId != null -> uiCopy(
            language,
            "Đang nạp ${loading?.spec?.displayName ?: "model"}",
            "Loading ${loading?.spec?.displayName ?: "model"}",
            "正在加载 ${loading?.spec?.displayName ?: "模型"}"
        )
        loaded != null -> loaded.spec.displayName
        models.isNotEmpty() -> uiCopy(language, "Chọn mô hình", "Select model", "选择模型")
        else -> uiCopy(language, "Chưa có mô hình", "No installed models", "没有已安装模型")
    }
    val hasActiveLoaded = loaded != null

    // Picker and dropdown surfaces follow the selected application theme.
    val selectorBackground = if (hasActiveLoaded) {
        MaterialTheme.colorScheme.primaryContainer
    } else MaterialTheme.colorScheme.surfaceVariant
    val selectorText = if (hasActiveLoaded) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurface
    val selectorChevron = if (hasActiveLoaded) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant
    val selectorBorder = if (hasActiveLoaded) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline
    val dropdownBackground = MaterialTheme.colorScheme.surface
    val dropdownBorder = MaterialTheme.colorScheme.outline
    val dropdownText = MaterialTheme.colorScheme.onSurface
    val selectedBackground = MaterialTheme.colorScheme.primaryContainer
    val selectedText = MaterialTheme.colorScheme.onPrimaryContainer
    val selectedSecondary = MaterialTheme.colorScheme.onSurfaceVariant

    Box {
        Surface(
            modifier = (if (compact) Modifier.widthIn(max = 140.dp) else Modifier)
                .testTag("installed_model_selector")
                .generationBorder(ledPhase, 999.dp, 2.5.dp)
                .clip(RoundedCornerShape(999.dp))
                .clickable(enabled = enabled) {
                    if (models.isEmpty()) onManage() else expanded = true
                },
            color = selectorBackground,
            shape = RoundedCornerShape(999.dp),
            border = if (ledPhase == null) BorderStroke(1.4.dp, selectorBorder) else null
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (compact) 11.dp else 15.dp,
                    vertical = if (compact) 8.dp else 10.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                loadingModelId != null -> MaterialTheme.colorScheme.secondary
                                hasActiveLoaded -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.outline
                            }
                        )
                )
                Text(
                    text = label,
                    style = if (compact) MaterialTheme.typography.labelMedium
                        else MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = selectorText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (compact) Modifier.weight(1f, fill = false)
                        else Modifier.widthIn(max = 245.dp)
                )
                Icon(
                    imageVector = MyAiIcons.ExpandMore,
                    contentDescription = null,
                    tint = selectorChevron,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 236.dp, max = 300.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = dropdownBackground,
            tonalElevation = 0.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, dropdownBorder)
        ) {
            models.forEach { result ->
                val isLoaded = result.spec.id == loadedModelId
                DropdownMenuItem(
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = result.spec.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isLoaded) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isLoaded) selectedText else dropdownText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isLoaded) {
                                Text(
                                    text = uiCopy(language, "Đang hoạt động", "Active", "运行中"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = selectedSecondary
                                )
                            }
                        }
                    },
                    // Keep the active row enabled to avoid Material3 disabled alpha,
                    // which previously made its text difficult to read.
                    onClick = {
                        expanded = false
                        if (!isLoaded) onSelect(result.spec.id)
                    },
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (isLoaded) selectedBackground else Color.Transparent)
                        .testTag("installed_model_${result.spec.id}")
                )
            }
            HorizontalDivider(color = dropdownBorder, modifier = Modifier.padding(top = 4.dp))
            DropdownMenuItem(
                text = {
                    Text(
                        text = uiCopy(language, "Quản lý mô hình", "Manage models", "管理模型"),
                        color = selectedSecondary,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                onClick = {
                    expanded = false
                    onManage()
                },
                modifier = Modifier
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("installed_model_manage")
            )
        }
    }
}

private suspend fun loadLoraTensorReceipt(imagePath: String): List<LoraTensorReceiptRow> =
    withContext(Dispatchers.IO) {
        runCatching {
            val imageFile = File(imagePath)
            val receiptFile = File(
                imageFile.parentFile,
                imageFile.name.removeSuffix(".png") + ".provenance.json"
            )
            if (!receiptFile.isFile) return@runCatching emptyList()
            val receipt = JSONObject(receiptFile.readText())
            parseLoraTensorReceipt(receipt)
        }.getOrDefault(emptyList())
    }

@Composable
private fun ChatMessageCard(
    message: ChatMessageEntity,
    selectedLanguage: String,
    userFeedback: Boolean?,
    onRateImage: (Boolean) -> Unit,
    onPreviewFullScreen: (String) -> Unit,
    onContinueEditing: (String, ModelTaskCapability) -> Unit,
    onCreateVariation: () -> Unit,
    onSaveToDevice: (String) -> Unit,
    onShareImage: (String) -> Unit,
    onCopyPrompt: (String) -> Unit,
    onUpscale: (String) -> Unit,
    selectedUpscalerModelId: String,
    onPrepareUpscaler: (String) -> Unit,
    isUpscaling: Boolean,
    isUpscalerPreparing: Boolean,
    isUpscaleTarget: Boolean,
    upscaleStatusMessage: String?,
    upscaleProgressPercent: Int?
) {
    val provenanceImagePath = message.generatedImagePath
    var loraTensorReceipts by remember(provenanceImagePath) {
        mutableStateOf<List<LoraTensorReceiptRow>>(emptyList())
    }
    var showLoraTensorDialog by remember(provenanceImagePath) { mutableStateOf(false) }
    LaunchedEffect(provenanceImagePath) {
        loraTensorReceipts = provenanceImagePath?.let { loadLoraTensorReceipt(it) }.orEmpty()
    }
    var showUpscaleOptions by remember { mutableStateOf(false) }
    var selectedUpscalerId by remember(message.id, selectedUpscalerModelId) {
        mutableStateOf(selectedUpscalerModelId)
    }
    LaunchedEffect(showUpscaleOptions) {
        if (showUpscaleOptions) onPrepareUpscaler(selectedUpscalerId)
    }
    val refPaths = message.referencePathsList()
    val bubbleShape = if (message.isUser) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(18.dp)
    }
    if (showLoraTensorDialog) {
        AlertDialog(
            onDismissRequest = { showLoraTensorDialog = false },
            title = { Text("Báo cáo tensor LoRA") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    loraTensorReceipts.forEachIndexed { index, row ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(row.fileName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            when (row.status) {
                                "not_sent" -> Text(
                                    "Đã bỏ qua trước khi nạp · ${row.skipReason}",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                "all_compatible_tensors_applied" -> Text(
                                    "Đã áp dụng đầy đủ: ${row.appliedCount}/${row.expectedCount} tensor tương thích.",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                "partially_applied" -> Text(
                                    "Chỉ áp dụng một phần: ${row.appliedCount}/${row.expectedCount} tensor tương thích.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                "no_tensors_applied" -> Text(
                                    "Native không ghi nhận tensor nào được áp dụng.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                else -> Text(
                                    "Chưa có báo cáo tensor từ native; mới xác nhận LoRA đã được gửi vào backend.",
                                    color = MaterialTheme.colorScheme.tertiary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (row.status != "not_sent" && row.status != "not_reported") Text(
                                "Bỏ qua không tương thích: ${row.skippedCount}/${row.totalCount} · Chưa khớp: ${row.unmatchedCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            row.unmatchedNames.take(3).forEach { name ->
                                Text(
                                    "• ${name.take(180)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (row.fullyApplied == true) {
                                Text(
                                    "Đã match tensor đầy đủ; điều này chưa chứng minh chất lượng hình ảnh hay mức độ tuân thủ prompt.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLoraTensorDialog = false }) { Text("Đóng") }
            }
        )
    }
    if (showUpscaleOptions) {
        AlertDialog(
            onDismissRequest = { showUpscaleOptions = false },
            title = { Text("AI Upscale 4×") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Giữ nguyên độ phân giải ảnh nguồn. Model AI xử lý trực tiếp và tạo ảnh đầu ra 4×.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    Text("Chọn model AI", style = MaterialTheme.typography.titleSmall)
                    if (isUpscalerPreparing) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = myAiAccentColor()
                            )
                            Text(
                                "Đang chuẩn bị model; ảnh chưa bắt đầu phóng đại.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    FilterChip(
                        selected = selectedUpscalerId == "ultrasharp_v2_lite",
                        onClick = {
                            selectedUpscalerId = "ultrasharp_v2_lite"
                            onPrepareUpscaler(selectedUpscalerId)
                        },
                        label = { Text("4× UltraSharp V2 Lite") }
                    )
                    Text(
                        "Ảnh chân thực · chân dung · phong cảnh · sản phẩm",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilterChip(
                        selected = selectedUpscalerId == "realesrgan_anime_6b",
                        onClick = {
                            selectedUpscalerId = "realesrgan_anime_6b"
                            onPrepareUpscaler(selectedUpscalerId)
                        },
                        label = { Text("4× RealESRGAN Anime 6B") }
                    )
                    Text(
                        "Anime · manga · tranh minh họa",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilterChip(
                        selected = selectedUpscalerId == "realesrgan_x4plus_qualcomm_w8a8",
                        onClick = {
                            selectedUpscalerId = "realesrgan_x4plus_qualcomm_w8a8"
                            onPrepareUpscaler(selectedUpscalerId)
                        },
                        label = { Text("Real-ESRGAN x4plus · Qualcomm W8A8") }
                    )
                    Text(
                        "Ảnh chụp tổng quát · QNN DLC · Hexagon NPU",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (photo in com.example.engine.photoUpscalers) {
                        FilterChip(
                            selected = selectedUpscalerId == photo.id,
                            onClick = {
                                selectedUpscalerId = photo.id
                                onPrepareUpscaler(photo.id)
                            },
                            label = { Text(photo.name) }
                        )
                        Text("CPU · ${photo.description}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showUpscaleOptions = false
                    onUpscale(selectedUpscalerId)
                }) { Text("Bắt đầu Upscale 4×") }
            },
            dismissButton = {
                TextButton(onClick = { showUpscaleOptions = false }) { Text("Hủy") }
            }
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = bubbleShape,
            color = if (message.isUser) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = 1.dp,
                color = if (message.isUser) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (!message.isUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MyAiAppBadge(size = 22.dp)
                            Text(
                                text = message.modelDisplayName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (message.isUser || message.generatedImagePath.isNullOrBlank()) {
                    Text(
                        text = message.promptText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (!message.researchSourcesSummary.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = uiCopy(selectedLanguage, "Nguồn nghiên cứu", "Research sources", "研究来源") +
                            ": ${message.researchSourcesSummary}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Reference images attached by user
                if (message.isUser && refPaths.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        refPaths.forEach { path ->
                            AsyncImage(
                                model = File(path),
                                contentDescription = uiCopy(selectedLanguage, "Ảnh tham khảo", "Reference image", "参考图片"),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, myAiAccentColor(), RoundedCornerShape(10.dp))
                            )
                        }
                    }
                }

                // Generated AI Image & Action Toolbar
                if (!message.isUser && !message.generatedImagePath.isNullOrBlank()) {
                    val imgPath = message.generatedImagePath
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp, max = 340.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            .clickable { onPreviewFullScreen(imgPath) }
                    ) {
                        AsyncImage(
                            model = File(imgPath),
                            contentDescription = uiCopy(selectedLanguage, "Ảnh AI tạo ra", "Generated image", "生成的图片"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = MyAiIcons.Fullscreen,
                                    contentDescription = "Mở toàn màn hình",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "${message.width}×${message.height}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onRateImage(true) },
                            border = BorderStroke(
                                1.dp,
                                if (userFeedback == true) myAiAccentColor() else MaterialTheme.colorScheme.outline
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (userFeedback == true) myAiSelectedContainerColor() else MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 4.dp)
                        ) {
                            MyAiLineIcon(MyAiIcons.ThumbsUp, tint = if (userFeedback == true) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = myaiString(R.string.feedback_accurate, selectedLanguage) +
                                    if (userFeedback == true) " ✓" else "",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        OutlinedButton(
                            onClick = { onRateImage(false) },
                            border = BorderStroke(
                                1.dp,
                                if (userFeedback == false) myAiAccentColor() else MaterialTheme.colorScheme.outline
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (userFeedback == false) myAiSelectedContainerColor() else MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 4.dp)
                        ) {
                            MyAiLineIcon(MyAiIcons.ThumbsDown, tint = if (userFeedback == false) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = myaiString(R.string.feedback_inaccurate, selectedLanguage) +
                                    if (userFeedback == false) " ✓" else "",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Seed: ${message.seed} • Steps: ${message.steps} • CFG: ${message.guidanceScale} • ${message.sampler}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (loraTensorReceipts.isNotEmpty()) {
                        val reportedApplied = loraTensorReceipts.sumOf { it.appliedCount }
                        val reportedCompatible = loraTensorReceipts.sumOf { it.expectedCount }
                        val missingNativeReport = loraTensorReceipts.any { it.status == "not_reported" }
                        OutlinedButton(
                            onClick = { showLoraTensorDialog = true },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("lora_tensor_diagnostics_button")
                        ) {
                            Text(
                                if (loraTensorReceipts.any { it.status == "not_sent" }) "LoRA · Có tệp bị bỏ qua"
                                else if (missingNativeReport) "LoRA: chưa có log tensor"
                                else if (loraTensorReceipts.any { it.fullyApplied == false }) "LoRA · Cần kiểm tra $reportedApplied/$reportedCompatible"
                                else "LoRA tensor: $reportedApplied/$reportedCompatible"
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showUpscaleOptions = true },
                            enabled = !isUpscaling &&
                                message.generatedImageId != null &&
                                !message.generatedImagePath.isNullOrBlank() &&
                                !message.editMode.startsWith("AI_UPSCALE_"),
                            border = BorderStroke(1.dp, myAiAccentColor()),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            if (isUpscaling && isUpscaleTarget) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.7.dp, color = myAiAccentContentColor())
                            } else {
                                MyAiLineIcon(MyAiIcons.Upscale, tint = myAiAccentContentColor(), modifier = Modifier.size(14.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                if (message.editMode.startsWith("AI_UPSCALE_")) uiCopy(selectedLanguage, "Đã phóng đại", "Upscaled", "已放大")
                                else uiCopy(selectedLanguage, "Upscale", "Upscale", "超分"),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        OutlinedButton(
                            onClick = { onContinueEditing(imgPath, ModelTaskCapability.IMAGE_TO_IMAGE) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            MyAiLineIcon(MyAiIcons.Sparkles, tint = myAiAccentContentColor(), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(uiCopy(selectedLanguage, "Sửa tiếp", "Edit again", "继续编辑"), style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = onCreateVariation,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            MyAiLineIcon(MyAiIcons.Refresh, tint = myAiAccentContentColor(), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(uiCopy(selectedLanguage, "Biến thể", "Variation", "生成变体"), style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = { onSaveToDevice(imgPath) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            MyAiLineIcon(MyAiIcons.Download, tint = myAiAccentContentColor(), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(uiCopy(selectedLanguage, "Lưu", "Save", "保存"), style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = { onShareImage(imgPath) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            MyAiLineIcon(MyAiIcons.Share, tint = myAiAccentContentColor(), modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(uiCopy(selectedLanguage, "Chia sẻ", "Share", "分享"), style = MaterialTheme.typography.labelLarge)
                        }
                        IconButton(
                            onClick = { onCopyPrompt(message.promptText) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            MyAiLineIcon(MyAiIcons.Copy, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        }
                    }
                    if (isUpscaleTarget && isUpscaling) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = upscaleProgressPercent?.let { "Đang xử lý các tile AI · $it%" }
                                    ?: (upscaleStatusMessage ?: "Đang khởi tạo model upscale…"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            MyAiRgbProgressIndicator(
                                progress = upscaleProgressPercent?.div(100f),
                                modifier = Modifier.fillMaxWidth(),
                                height = 8.dp
                            )
                        }
                    }
                    if (isUpscaleTarget && !upscaleStatusMessage.isNullOrBlank()) {
                        Text(
                            text = upscaleStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (upscaleStatusMessage.startsWith("AI Upscale thất bại")) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveGenerationProgressCard(
    ledPhase: androidx.compose.runtime.State<Float>?,
    progress: GenerationProgress?,
    modelName: String,
    language: String,
    onCancel: () -> Unit
) {
    val totalSteps = progress?.totalSteps?.coerceAtLeast(0) ?: 0
    val currentStep = if (totalSteps > 0) {
        (progress?.currentStep ?: 0).coerceIn(0, totalSteps)
    } else 0
    val stepFraction = progress?.progressFraction?.coerceIn(0f, 1f) ?: 0f
    val rawStage = progress?.stageName.orEmpty()
    val displayStage = when {
        rawStage.isBlank() -> uiCopy(
            language,
            "Đang chuẩn bị bộ máy tạo ảnh…",
            "Preparing image engine…",
            "正在准备图像引擎…"
        )
        rawStage.contains("Local Dream", ignoreCase = true) -> rawStage
            .replace(
                Regex("(?i)Local Dream( Backend)?( \\(127\\.0\\.0\\.1:\\d+\\))?"),
                uiCopy(language, "bộ máy tạo ảnh", "image engine", "图像引擎")
            )
        Regex("(?i).*Step\\d+/\\d+.*").matches(rawStage) -> uiCopy(
            language,
            "Đang xử lý các bước tạo ảnh",
            "Processing image steps",
            "正在执行图像生成步骤"
        )
        else -> rawStage
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .generationBorder(ledPhase, 18.dp)
            .testTag("active_generation_progress_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MyAiAppBadge(Modifier.testTag("generation_app_icon"), size = 30.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = uiCopy(language, "Hình ảnh đang được tạo", "Generating image", "正在生成图像"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = modelName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(onClick = onCancel) {
                    Text(
                        text = uiCopy(language, "Hủy", "Cancel", "取消"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = displayStage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            MyAiRgbProgressIndicator(
                progress = stepFraction,
                height = 7.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            val progressSummary = if (totalSteps > 0) {
                val percent = if (progress?.progressFraction?.let { it >= 1f } == true) 100
                else (currentStep.toLong() * 100 / totalSteps).toInt().coerceAtMost(99)
                uiCopy(
                    language,
                    "Tiến trình: $currentStep/$totalSteps bước • $percent%",
                    "Progress: $currentStep/$totalSteps steps • $percent%",
                    "进度：$currentStep/$totalSteps 步 • $percent%"
                )
            } else {
                uiCopy(
                    language,
                    "Đang khởi tạo — chưa có dữ liệu bước từ bộ máy tạo ảnh",
                    "Initializing — waiting for engine step data",
                    "正在初始化 — 等待引擎步骤数据"
                )
            }
            val elapsedSeconds = (progress?.elapsedMs ?: 0L).coerceAtLeast(0L) / 1000L
            Text(
                text = if (progress != null) "$progressSummary • ${elapsedSeconds}s"
                    else progressSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ResearchResultCard(
    isLoading: Boolean,
    result: ResearchSynthesisResult?,
    onApplyPrompt: (ResearchSynthesisResult) -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, myAiAccentColor()),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (isLoading) {
                Text(
                    text = "Đang tra cứu dữ kiện xác thực qua Internet (Không gửi ảnh cá nhân)…",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    color = myAiAccentColor(),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (result != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Kết quả Research: ${result.originalQuery}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                        Icon(MyAiIcons.Close, contentDescription = "Đóng", modifier = Modifier.size(16.dp))
                    }
                }
                Text(
                    text = result.sentNetworkPayloadSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                result.sources.take(2).forEach { src ->
                    Text(
                        text = "• ${src.title}: ${src.snippet.take(110)}… (${src.url})",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = { onApplyPrompt(result) },
                        colors = myAiPrimaryButtonColors(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Áp dụng vào Prompt cho ${result.targetModelName}", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReferenceAttachmentsStrip(
    targetWidth: Int,
    targetHeight: Int,
    editPlan: com.example.engine.ReferenceEditPlan?,
    recipe: com.example.engine.DitSamplingRecipe?,
    adapterSummary: String,
    editScale: Float?,
    onScaleChange: (Float) -> Unit,
    latentEdit: Boolean,
    onLayoutChange: (Boolean) -> Unit,
    attachments: List<com.example.datalocal.ReferenceImageAttachment>,
    supportedCapabilities: Set<ModelTaskCapability>,
    selectedEditMode: ModelTaskCapability,
    editStrength: Float,
    showEditStrength: Boolean = true,
    outputMaskOnly: Boolean = false,
    inpaintMaskRect: android.graphics.RectF,
    inpaintMaskStrokes: List<InpaintMaskStroke>,
    canUndoMask: Boolean = false,
    canRedoMask: Boolean = false,
    onSelectEditMode: (ModelTaskCapability) -> Unit,
    onEditStrengthChange: (Float) -> Unit,
    onMaskStrokeCommitted: (InpaintMaskStroke) -> Unit,
    onUndoMask: () -> Unit = {},
    onRedoMask: () -> Unit = {},
    onResetMask: () -> Unit = {},
    onRemoveAttachment: (String) -> Unit,
     onClearAll: () -> Unit,
     onDoneEditing: () -> Unit
) {
    val editModes = supportedCapabilities.filter { it != ModelTaskCapability.TEXT_TO_IMAGE }
    var maskBrushSizeDp by rememberSaveable { mutableStateOf(28f) }
    var eraseMask by rememberSaveable(attachments.singleOrNull()?.internalPath) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.62f).dp)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ảnh tham chiếu (${attachments.size}) • Ảnh gốc được bảo toàn riêng",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = onClearAll) {
                    Text("Xóa hết", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                attachments.forEach { item ->
                    Box(modifier = Modifier.width(96.dp)) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .size(96.dp, 68.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                            ) {
                                AsyncImage(
                                    model = File(item.internalPath),
                                    contentDescription = item.originalName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { onRemoveAttachment(item.internalPath) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(22.dp)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), CircleShape)
                                ) {
                                    Icon(MyAiIcons.Close, contentDescription = "Xóa ảnh", modifier = Modifier.size(13.dp))
                                }
                            }
                            Text(
                                text = "${item.width}×${item.height} (${item.fileSizeKb}KB)",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (editModes.isEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Model hiện tại chỉ hỗ trợ tạo ảnh từ chữ. Ảnh tham khảo không được đưa vào engine; chỉ có thể dùng ghép vùng giữ nguyên nếu chế độ hỗ trợ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("text_only_reference_notice")
                )
            } else {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    editModes.forEach { mode ->
                        val selected = selectedEditMode == mode
                        FilterChip(
                            selected = selected,
                            enabled = attachments.size == 1 || mode == ModelTaskCapability.MULTI_REFERENCE,
                            onClick = { onSelectEditMode(mode) },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = selected),
                            label = {
                                Text(if (outputMaskOnly && mode == ModelTaskCapability.INPAINT_MASK)
                                    "Ghép vùng tô" else mode.label, style = MaterialTheme.typography.labelSmall)
                            }
                        )
                    }
                }

                if (editPlan != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .52f),
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val masked = selectedEditMode == ModelTaskCapability.INPAINT_MASK
                            val route = when {
                                latentEdit -> "Biến đổi ảnh gốc"
                                masked && outputMaskOnly -> "Ghép sau khi tạo"
                                masked -> "Sửa vùng tô"
                                editPlan.useLayout -> "Bám bố cục"
                                else -> "Theo ảnh tham chiếu"
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(route, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium)
                                Text("$targetWidth × $targetHeight", color = myAiAccentContentColor(),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                            if (recipe != null) {
                                val steps = com.example.engine.expectedNativeSamplingStepCount(recipe.steps, editPlan.denoise)
                                Text("≈ $steps/${recipe.steps} bước  ·  CFG ${recipe.cfg}  ·  ${recipe.sampler}",
                                    style = MaterialTheme.typography.labelMedium)
                            } else Text("Kiểm tra tổ hợp LoRA trong cài đặt.", color = MaterialTheme.colorScheme.error)
                            Text("LoRA  ·  $adapterSummary", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (editScale != null) {
                                Text("LoRA tuỳ chỉnh · chỉ cho lần sửa này", style = MaterialTheme.typography.labelMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    for (factor in listOf(.75f, 1f, 1.25f)) {
                                        FilterChip(selected = editScale == factor, onClick = { onScaleChange(factor) },
                                            label = { Text("${(factor * 100).toInt()}%") })
                                    }
                                }
                            }
                            if (latentEdit && recipe != null && recipe.steps > 1) {
                                val full = (1f - 1f / recipe.steps + .01f).coerceAtMost(.95f)
                                if (com.example.engine.expectedNativeSamplingStepCount(recipe.steps, full) == recipe.steps) {
                                    FilterChip(selected = editStrength >= full, onClick = { onEditStrengthChange(full) },
                                        label = { Text("Dùng đủ ${recipe.steps} bước") })
                                }
                            }
                            if (editPlan.allowLayout) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    FilterChip(selected = !editPlan.useLayout, onClick = { onLayoutChange(false) },
                                        label = { Text("Theo mô tả") })
                                    FilterChip(selected = editPlan.useLayout, onClick = { onLayoutChange(true) },
                                        label = { Text("Bám bố cục") })
                                }
                            }
                            Text(when {
                                latentEdit -> "Tăng độ mạnh để LoRA có thêm bước biến đổi. Ảnh có thể khác bản gốc nhiều hơn."
                                editPlan.fullMaskSchedule -> "Turbo giữ đủ 8 bước. Chỉ vùng tô được thay vào ảnh gốc."
                                editPlan.useLayout -> "Giảm độ mạnh để giữ bố cục. Tăng để thay đổi nhiều hơn."
                                masked && !outputMaskOnly -> "Tô trong khung sáng. Vùng tối sẽ bị cắt khi xuất ảnh."
                                masked -> "Mặt nạ chỉ giới hạn vùng ghép sau khi chạy model."
                                else -> "Model dùng ảnh làm tham chiếu và chạy đủ số bước."
                            }, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (showEditStrength) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Độ mạnh biến đổi: ${String.format("%.2f", editStrength)}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(140.dp)
                        )
                        Slider(
                            value = editStrength,
                            onValueChange = onEditStrengthChange,
                            valueRange = 0.15f..0.95f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.onSurface,
                                activeTrackColor = myAiAccentColor(),
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (selectedEditMode == ModelTaskCapability.INPAINT_MASK) {
                    Text(
                        if (outputMaskOnly) "Model chỉnh ảnh theo tham chiếu. MyAI ghép vùng tô đỏ từ kết quả vào ảnh gốc sau khi lấy mẫu."
                        else "Bôi trực tiếp lên ảnh: vùng đỏ sẽ được tạo lại, vùng không tô sẽ được giữ nguyên.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !eraseMask,
                            onClick = { eraseMask = false },
                            label = { Text("Tô vùng") },
                            modifier = Modifier.testTag("mask_paint_mode")
                        )
                        FilterChip(
                            selected = eraseMask,
                            onClick = { eraseMask = true },
                            label = { Text("Tẩy vùng") },
                            modifier = Modifier.testTag("mask_erase_mode")
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${maskBrushSizeDp.toInt()} dp",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Slider(
                        value = maskBrushSizeDp,
                        onValueChange = { maskBrushSizeDp = it },
                        valueRange = 6f..84f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.onSurface,
                            activeTrackColor = myAiAccentColor(),
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("mask_brush_size")
                    )

                    val maskSource = attachments.singleOrNull()
                    if (maskSource != null) {
                        InpaintMaskPaintSurface(
                            attachment = maskSource,
                            targetRatio = targetWidth.toFloat() / targetHeight.coerceAtLeast(1),
                            strokes = inpaintMaskStrokes,
                            fallbackRect = inpaintMaskRect,
                            brushSizeDp = maskBrushSizeDp,
                            erase = eraseMask,
                            onStrokeCommitted = onMaskStrokeCommitted
                        )
                    } else {
                        Text(
                            "Inpaint Mask cần đúng một ảnh gốc. Hãy giữ lại một ảnh để vẽ vùng cần sửa.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("mask_single_image_required")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onUndoMask,
                            enabled = canUndoMask,
                            modifier = Modifier.testTag("mask_undo_button")
                        ) {
                            Text("Hoàn tác")
                        }
                        TextButton(
                            onClick = onRedoMask,
                            enabled = canRedoMask,
                            modifier = Modifier.testTag("mask_redo_button")
                        ) {
                            Text("Làm lại")
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = onResetMask,
                            modifier = Modifier.testTag("mask_reset_button")
                        ) {
                            Text("Đặt lại")
                        }
                    }
                }
            }
        }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onDoneEditing,
                    colors = myAiPrimaryButtonColors(),
                    modifier = Modifier.fillMaxWidth().testTag("reference_edit_done_button")
                ) { Text("Xác nhận và tiếp tục") }
            }
        }
    }
}

@Composable
private fun InpaintMaskPaintSurface(
    targetRatio: Float,
    attachment: com.example.datalocal.ReferenceImageAttachment,
    strokes: List<InpaintMaskStroke>,
    fallbackRect: android.graphics.RectF,
    brushSizeDp: Float,
    erase: Boolean,
    onStrokeCommitted: (InpaintMaskStroke) -> Unit
) {
    var previewStroke by remember(attachment.internalPath) {
        mutableStateOf<InpaintMaskStroke?>(null)
    }
    var zoomScale by remember(attachment.internalPath) { mutableStateOf(1f) }
    var zoomOffset by remember(attachment.internalPath) { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val brushWidthPx = with(density) { brushSizeDp.dp.toPx() }
    val imageRatio = (attachment.width.toFloat() / attachment.height.toFloat())
        .coerceIn(0.1f, 10f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val widthForMaxHeight = 360.dp * imageRatio
            val displayWidth = minOf(maxWidth, widthForMaxHeight)
            val displayHeight = displayWidth / imageRatio

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(displayWidth, displayHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    .testTag("mask_paint_surface")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = zoomOffset.x
                            translationY = zoomOffset.y
                        }
                ) {
                AsyncImage(
                    model = File(attachment.internalPath),
                    contentDescription = "Ảnh gốc để tô Inpaint Mask",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )

                Canvas(modifier = Modifier.fillMaxSize().testTag("mask_overlay_canvas")) {
                    drawIntoCanvas { composeCanvas ->
                        val nativeCanvas = composeCanvas.nativeCanvas
                        // Eraser strokes use CLEAR inside this isolated transparent layer;
                        // the reference image below is never erased.
                        val layer = nativeCanvas.saveLayer(0f, 0f, size.width, size.height, null)

                        if (strokes.isEmpty() && previewStroke == null) {
                            val rect = android.graphics.RectF(
                                fallbackRect.left.coerceIn(0f, 1f) * size.width,
                                fallbackRect.top.coerceIn(0f, 1f) * size.height,
                                fallbackRect.right.coerceIn(0f, 1f) * size.width,
                                fallbackRect.bottom.coerceIn(0f, 1f) * size.height
                            )
                            nativeCanvas.drawRect(
                                rect,
                                AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                    color = android.graphics.Color.argb(88, 255, 55, 48)
                                    style = AndroidPaint.Style.FILL
                                }
                            )
                            nativeCanvas.drawRect(
                                rect,
                                AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                    color = android.graphics.Color.argb(220, 255, 65, 55)
                                    style = AndroidPaint.Style.STROKE
                                    strokeWidth = with(density) { 1.5.dp.toPx() }
                                }
                            )
                        }

                        val visibleStrokes = if (previewStroke == null) strokes else strokes + previewStroke!!
                        visibleStrokes.forEach { stroke ->
                            val points = stroke.points
                            if (points.isEmpty()) return@forEach
                            val strokeWidth = (stroke.radius * 2f * size.width).coerceAtLeast(1f)
                            val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                color = if (stroke.erase) android.graphics.Color.TRANSPARENT
                                    else android.graphics.Color.argb(132, 255, 55, 48)
                                style = AndroidPaint.Style.STROKE
                                strokeCap = AndroidPaint.Cap.ROUND
                                strokeJoin = AndroidPaint.Join.ROUND
                                this.strokeWidth = strokeWidth
                                if (stroke.erase) {
                                    xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                                }
                            }
                            val first = points.first()
                            if (points.size == 1) {
                                val radius = strokeWidth / 2f
                                val dotPaint = AndroidPaint(paint).apply {
                                    style = AndroidPaint.Style.FILL
                                }
                                nativeCanvas.drawCircle(first.x * size.width, first.y * size.height, radius, dotPaint)
                            } else {
                                val path = AndroidPath().apply {
                                    moveTo(first.x * size.width, first.y * size.height)
                                    points.drop(1).forEach { point ->
                                        lineTo(point.x * size.width, point.y * size.height)
                                    }
                                }
                                nativeCanvas.drawPath(path, paint)
                            }
                        }
                        nativeCanvas.restoreToCount(layer)
                        // Draw after restoring the brush layer so the eraser cannot remove the crop guide.
                        val cropWidth = minOf(size.width, size.height * targetRatio)
                        val cropHeight = minOf(size.height, size.width / targetRatio)
                        val dx = (size.width - cropWidth) / 2f
                        val dy = (size.height - cropHeight) / 2f
                        if (dx > .5f || dy > .5f) {
                            val guide = AndroidPaint().apply { color = android.graphics.Color.argb(175, 0, 0, 0) }
                            nativeCanvas.drawRect(0f, 0f, dx, size.height, guide)
                            nativeCanvas.drawRect(size.width - dx, 0f, size.width, size.height, guide)
                            nativeCanvas.drawRect(0f, 0f, size.width, dy, guide)
                            nativeCanvas.drawRect(0f, size.height - dy, size.width, size.height, guide)
                            guide.style = AndroidPaint.Style.STROKE
                            guide.color = android.graphics.Color.argb(200, 255, 255, 255)
                            guide.strokeWidth = 1.dp.toPx()
                            nativeCanvas.drawRect(dx, dy, size.width - dx, size.height - dy, guide)
                        }
                    }
                }
                }

                // Two-finger gestures transform the preview; one-finger gestures paint in
                // inverse-transformed source coordinates so the mask remains pixel-aligned.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(attachment.internalPath) {
                            awaitEachGesture {
                                while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.changes.none { it.pressed }) break
                                        // Only two-finger gestures pan/zoom. One finger is
                                        // reserved exclusively for painting or erasing.
                                        if (event.changes.count { it.pressed } >= 2) {
                                            val centroid = event.calculateCentroid(useCurrent = false)
                                            val pan = event.calculatePan()
                                            val zoom = event.calculateZoom()
                                            val nextScale = (zoomScale * zoom).coerceIn(1f, 5f)
                                            val appliedZoom = nextScale / zoomScale
                                            zoomOffset = MaskViewportTransform.zoomTranslation(
                                                centroid = centroid,
                                                pan = pan,
                                                size = androidx.compose.ui.geometry.Size(
                                                    size.width.toFloat(),
                                                    size.height.toFloat()
                                                ),
                                                currentTranslation = zoomOffset,
                                                nextScale = nextScale,
                                                scaleFactor = appliedZoom
                                            )
                                            zoomScale = nextScale
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                            }
                        }
                        .pointerInput(attachment.internalPath, brushSizeDp, erase) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val canvasWidth = size.width.toFloat().coerceAtLeast(1f)
                                val canvasHeight = size.height.toFloat().coerceAtLeast(1f)
                                val currentScale = zoomScale
                                val currentOffset = zoomOffset
                                val radius = (brushWidthPx / (canvasWidth * currentScale) / 2f)
                                    .coerceIn(InpaintMaskStroke.MIN_RADIUS, InpaintMaskStroke.MAX_RADIUS)
                                val points = mutableListOf<NormalizedMaskPoint>()
                                var cancelledByPinch = false

                                fun addPoint(position: Offset) {
                                    val point = MaskViewportTransform.screenToNormalized(
                                        position = position,
                                        size = androidx.compose.ui.geometry.Size(canvasWidth, canvasHeight),
                                        scale = currentScale,
                                        translation = currentOffset
                                    )
                                    val last = points.lastOrNull()
                                    if (last == null ||
                                        kotlin.math.abs(last.x - point.x) + kotlin.math.abs(last.y - point.y) > 0.0008f
                                    ) {
                                        points += point
                                        previewStroke = InpaintMaskStroke(
                                            points = points.toList(),
                                            radius = radius,
                                            erase = erase
                                        )
                                    }
                                }

                                addPoint(down.position)
                                var finished = false
                                while (!finished) {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) {
                                        cancelledByPinch = true
                                        previewStroke = null
                                        break
                                    }
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    addPoint(change.position)
                                    if (change.pressed) {
                                        change.consume()
                                    } else {
                                        change.consume()
                                        finished = true
                                    }
                                }
                                if (!cancelledByPinch) previewStroke?.let(onStrokeCommitted)
                                previewStroke = null
                            }
                        }
                        .testTag("mask_paint_input")
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (zoomScale > 1.01f) "Zoom ${(zoomScale * 100).toInt()}%" else "Zoom 100%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = {
                    zoomScale = 1f
                    zoomOffset = Offset.Zero
                },
                enabled = zoomScale > 1.01f,
                modifier = Modifier.testTag("mask_zoom_reset")
            ) { Text("Đặt lại zoom") }
        }
        Text(
            "Chụm hai ngón để zoom/kéo ảnh; một ngón để tô hoặc tẩy. ${attachment.width}×${attachment.height}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GenerationSkillSection(
    skills: List<GenerationSkillEntity>,
    activeModelId: String,
    onApply: (GenerationSkillEntity) -> Unit,
    onSave: (String, String?) -> Unit,
    onDelete: (String) -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var skillName by remember { mutableStateOf("") }
    var overwriteTarget by remember { mutableStateOf<GenerationSkillEntity?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Skill tạo ảnh", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Nạp cấu hình vào form hoặc lưu cấu hình hiện tại thành Skill.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { skillName = ""; showSaveDialog = true },
                colors = myAiPrimaryButtonColors(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) { Text("Lưu Skill mới") }
        }

        if (skills.isEmpty()) {
            Text(
                "Chưa có Skill. Thiết lập prompt và tham số, sau đó chọn “Lưu Skill mới”.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            skills.forEach { skill ->
                val compatible = skill.modelId == activeModelId
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(skill.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${skill.width}×${skill.height} · ${skill.steps} steps · CFG ${String.format("%.1f", skill.guidanceScale)} · ${skill.sampler}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!compatible) {
                            Text(
                                "Không tương thích với model hiện tại · Model lưu: ${skill.modelId}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { onApply(skill) },
                                enabled = compatible,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = myAiPrimaryButtonColors()
                            ) { Text("Áp dụng") }
                            TextButton(
                                onClick = { overwriteTarget = skill },
                                enabled = compatible
                            ) { Text("Lưu đè") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { onDelete(skill.id) }) {
                                Text("Xóa", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Lưu Skill mới") },
            text = {
                OutlinedTextField(
                    value = skillName,
                    onValueChange = { skillName = it },
                    label = { Text("Tên Skill") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(skillName, null)
                        showSaveDialog = false
                    },
                    enabled = skillName.isNotBlank()
                ) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("Hủy") } }
        )
    }

    overwriteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { overwriteTarget = null },
            title = { Text("Lưu đè Skill?") },
            text = {
                Text("Cấu hình hiện tại sẽ thay thế nội dung Skill “${target.name}”. Bạn cũng có thể chỉ áp dụng Skill mà không thay đổi bản đã lưu.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(target.name, target.id)
                        overwriteTarget = null
                    }
                ) { Text("Xác nhận lưu đè") }
            },
            dismissButton = { TextButton(onClick = { overwriteTarget = null }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun AdvancedParametersSheetContent(
    backendBusy: Boolean,
    onLoraOff: (() -> Unit)?,
    relatedLoraContent: @Composable () -> Unit,
    activeSpec: com.example.modelcatalog.AiModelSpec,
    modelsRootDir: File,
    config: GenerationConfigUiState,
    negativePromptState: MutableState<String>,
    seedTextState: MutableState<String>,
    skills: List<GenerationSkillEntity>,
    onApplySkill: (GenerationSkillEntity) -> Unit,
    onSaveSkill: (String, String?) -> Unit,
    onDeleteSkill: (String) -> Unit,
    onResolutionSelect: (Int, Int) -> Unit,
    onStepsChange: (Int) -> Unit,
    onCfgChange: (Float) -> Unit,
    onSamplerSelect: (String) -> Unit,
    onQualitySelect: (String) -> Unit,
    onSeedChange: (String, Boolean) -> Unit,
    onNegativePromptChange: (String) -> Unit,
    onCropRatioSelect: (Pair<Int, Int>?) -> Unit,
    onClose: () -> Unit
) {
    val p = activeSpec.parameterSpec
    val negativePrompt by negativePromptState
    val seedText by seedTextState
    val stepsHint = when (com.example.modelcatalog.CustomCheckpoints.family(activeSpec.id)) {
        "flux2_klein_9b" ->
            "Klein 9B distilled mặc định 4 bước, CFG 1 và Euler. Kiểm tra từng LoRA với cùng seed nếu thấy nhiễu."
        "z_image_turbo" ->
            "Z-Image Turbo mặc định 8 bước, Euler và CFG 1. Ảnh đầu vào được mã hóa qua VAE. LoRA áp dụng trên DiT."
        "flux3_image_klein" ->
            "FLUX.3 Klein mặc định 16 bước, Euler và CFG 1.0. Dùng tối đa 10 ảnh tham chiếu. Chế độ ghép vùng tô cần một ảnh."
        "qwen_image_2_1" ->
            "Omni dùng 35 bước. Turbo tự chuyển sang 4 hoặc 8 bước. Khi dùng Turbo, vùng tô được ghép sau khi tạo ảnh."
        "qwen_image_2_1_turbo" ->
            "Qwen Image Turbo sử dụng recipe Turbo 8 bước cố định."
        else ->
            "LoRA tăng tốc có lịch lấy mẫu riêng sẽ tự đặt số bước."
    }
    var stepsDraft by remember(activeSpec.id, config.steps) {
        mutableStateOf(config.steps.toFloat())
    }
    var cfgDraft by remember(activeSpec.id, config.guidanceScale) {
        mutableStateOf(config.guidanceScale)
    }
    var activeFiles by remember(activeSpec.id) { mutableStateOf(emptyList<ManagedDitLora>()) }
    val resolved = remember(activeSpec.id, activeFiles, config.steps, config.guidanceScale, config.sampler) {
        if (activeFiles.isEmpty() && com.example.modelcatalog.CustomCheckpoints.family(activeSpec.id) != "qwen_image_2_1_turbo" &&
            activeSpec.id != "qwen_image_2_1_omni") null
        else runCatching {
            com.example.engine.samplingForAdapters(activeSpec.id, config.steps,
                config.guidanceScale, config.sampler, activeFiles.map { it.fileName },
                activeFiles.mapNotNull { it.turboStepCount })
        }.onFailure {
            com.example.engine.EngineDiagnosticLogger.error("LoRAQuick", "${activeSpec.id} · ${it.message}")
        }.getOrNull()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        GenerationSkillSection(
            skills = skills,
            activeModelId = activeSpec.id,
            onApply = onApplySkill,
            onSave = onSaveSkill,
            onDelete = onDeleteSkill
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Tham số model",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClose) {
                Text("Đóng", color = myAiAccentContentColor(), fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(activeSpec.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(
            text = "${activeSpec.architecture} · ${activeSpec.runtimeFamily.label} · --type ${activeSpec.localDreamBackendType}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        relatedLoraContent()
        if (com.example.modelcatalog.CustomCheckpoints.family(activeSpec.id) in setOf(
            "qwen_image_2_1", "qwen_image_2_1_turbo", "qwen_image_2_1_omni",
            "qwen_image_2_1_uncensored_gguf", "flux2_klein_9b", "flux3_image_klein", "flux2_klein_4b", "z_image_turbo", "krea_2_turbo", com.example.modelcatalog.ModelCatalogRegistry.ID_ABSOLUTE_LORA,
            com.example.modelcatalog.ModelCatalogRegistry.ID_CYBER_XL_LORA
        )) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "CHỈNH LoRA",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                "Thiết lập LoRA riêng cho model đang chọn. Các thay đổi được lưu theo từng model.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            androidx.compose.runtime.key(activeSpec.id) {
                DitLoraQuickControlsCard(
                    modelId = activeSpec.id,
                    modelName = activeSpec.displayName,
                    modelsRootDir = modelsRootDir,
                    backendBusy = backendBusy,
                    onLoraOff = onLoraOff,
                    onActiveFiles = { activeFiles = it }
                )
            }
            resolved?.let {
                Text("Lịch chạy · ${it.steps} bước · CFG ${it.cfg} · ${it.sampler}" +
                    (it.noiseScheduler?.let { scheduler -> " / $scheduler" } ?: ""),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }

        val supportsCustomResolution = GenerationResolutionPolicy.supportsCustomDimensions(activeSpec)
        val supportsHighResolution = GenerationResolutionPolicy.supportsHighResolution(activeSpec)
        val maxModelEdge = GenerationResolutionPolicy.maxDimension(activeSpec)
        val maxSquareDimension = GenerationResolutionPolicy.maxSquareDimension(activeSpec)
        val resolutionPresets = GenerationResolutionPolicy.presets(activeSpec)
        var widthDraft by remember(activeSpec.id, config.width, config.height) {
            mutableStateOf(config.width.toString())
        }
        var heightDraft by remember(activeSpec.id, config.width, config.height) {
            mutableStateOf(config.height.toString())
        }
        var lockAspectRatio by rememberSaveable(activeSpec.id) { mutableStateOf(true) }
        var lockedAspectRatio by remember(config.width, config.height) {
            mutableStateOf(config.width.toDouble() / config.height.coerceAtLeast(1).toDouble())
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text("Độ phân giải & Tỷ lệ khung hình", style = MaterialTheme.typography.labelLarge)
        Text(
            "Giới hạn theo model: tối đa ${maxModelEdge}px mỗi cạnh · ${"%.2f".format(java.util.Locale.ROOT, GenerationResolutionPolicy.maxPixelCount(activeSpec) / 1_000_000.0)} MP",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            resolutionPresets.forEach { (w, h) ->
                val selected = config.width == w && config.height == h
                FilterChip(
                    selected = selected,
                    onClick = { onResolutionSelect(w, h) },
                    colors = myAiFilterChipColors(),
                    border = myAiFilterChipBorder(selected = selected),
                    label = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "${resolutionPresetTier(w, h)} · ${resolutionOrientation(w, h)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text("${w}×${h}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                )
            }
        }

        if (supportsCustomResolution) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Khóa tỷ lệ khung hình", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Bật để đổi một chiều và tự tính chiều còn lại.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = lockAspectRatio,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val w = widthDraft.toIntOrNull()
                            val h = heightDraft.toIntOrNull()
                            if (w != null && h != null && h > 0) lockedAspectRatio = w.toDouble() / h.toDouble()
                        }
                        lockAspectRatio = enabled
                    },
                    colors = myAiSwitchColors()
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = widthDraft,
                    onValueChange = { raw ->
                        val value = raw.filter(Char::isDigit)
                        widthDraft = value
                        if (lockAspectRatio) {
                            value.toIntOrNull()?.let { width ->
                                if (lockedAspectRatio > 0.0) {
                                    heightDraft = alignResolutionToEight(width / lockedAspectRatio).toString()
                                }
                            }
                        }
                    },
                    label = { Text("Rộng (px)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = heightDraft,
                    onValueChange = { raw ->
                        val value = raw.filter(Char::isDigit)
                        heightDraft = value
                        if (lockAspectRatio) {
                            value.toIntOrNull()?.let { height ->
                                if (lockedAspectRatio > 0.0) {
                                    widthDraft = alignResolutionToEight(height * lockedAspectRatio).toString()
                                }
                            }
                        }
                    },
                    label = { Text("Cao (px)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = {
                        val width = widthDraft.toIntOrNull()
                        val height = heightDraft.toIntOrNull()
                        if (width != null && height != null) onResolutionSelect(width, height)
                    },
                    enabled = widthDraft.toIntOrNull() != null && heightDraft.toIntOrNull() != null
                ) {
                    Text("Áp dụng kích thước")
                }
            }
            Text(
                when (activeSpec.localDreamBackendType) {
                    "sdxl", "sdxlmnn" -> "SDXL NPU/MNN dùng canvas 1024×1024; đầu ra ngang/dọc được cắt theo tỷ lệ. Hãy nhập cạnh dài 1024px và cạnh ngắn là bội số 8."
                    else -> "Vuông tối đa ${maxSquareDimension}×${maxSquareDimension}px; dọc/ngang có thể chọn preset phía trên hoặc nhập riêng. Mỗi cạnh từ 128 đến ${maxModelEdge}px, bội số 8 và tổng pixel không vượt ngân sách model."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                if (activeSpec.localDreamBackendType == "sd15npu") {
                    "SD1.5 NPU hiện chỉ hỗ trợ 512×512. Kích thước cao hơn cần resolution patch cho UNet; MyAI chưa tích hợp chọn patch và nạp lại engine."
                } else {
                    "Model này chỉ nhận các độ phân giải preset đã khai báo."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (resolved != null)
                "Sẽ chạy ${resolved.steps} bước · Cài đặt thủ công ${stepsDraft.toInt()} bước. $stepsHint"
            else "Số bước ${stepsDraft.toInt()} · Mặc định ${p.defaultSteps}. $stepsHint",
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            enabled = p.maxSteps > p.minSteps,
            value = stepsDraft,
            onValueChange = { stepsDraft = it },
            onValueChangeFinished = { onStepsChange(stepsDraft.toInt()) },
            valueRange = p.minSteps.toFloat()..p.maxSteps.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.onSurface,
                activeTrackColor = myAiAccentColor(),
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )

        Text(
            text = if (resolved != null) "CFG sẽ chạy ${resolved.cfg} · Thủ công ${String.format("%.1f", cfgDraft)}"
                else "Guidance Scale (CFG) ${String.format("%.1f", cfgDraft)}",
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            enabled = p.maxGuidanceScale > p.minGuidanceScale,
            value = cfgDraft,
            onValueChange = { cfgDraft = it },
            onValueChangeFinished = { onCfgChange(cfgDraft) },
            valueRange = p.minGuidanceScale..p.maxGuidanceScale,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.onSurface,
                activeTrackColor = myAiAccentColor(),
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )

        Text("Sampler / Scheduler", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            p.supportedSamplers.forEach { sampler ->
                val selected = config.sampler == sampler
                FilterChip(
                    selected = selected,
                    onClick = { onSamplerSelect(sampler) },
                    colors = myAiFilterChipColors(),
                    border = myAiFilterChipBorder(selected = selected),
                    label = { Text(sampler) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text("Chế độ Tốc độ / Chất lượng", style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Nhanh", "Cân bằng", "Chi tiết").forEach { mode ->
                val preset = com.example.modelcatalog.illustrationPresets(activeSpec.id).find { it.mode == mode }
                val selected = if (preset == null) config.qualityMode == mode else
                    config.steps == preset.steps && config.guidanceScale == preset.cfg && config.sampler == preset.sampler
                FilterChip(
                    selected = selected,
                    onClick = { onQualitySelect(mode) },
                    colors = myAiFilterChipColors(),
                    border = myAiFilterChipBorder(selected = selected),
                    label = { Text(mode) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text("Tỷ lệ cắt tự động khi tải ảnh tham chiếu lên", style = MaterialTheme.typography.labelLarge)
        val cropOptions: List<Pair<String, Pair<Int, Int>?>> = listOf(
            "Giữ nguyên gốc" to null,
            "Vuông 1:1" to (1 to 1),
            "Chân dung 3:4" to (3 to 4),
            "Ngang 4:3" to (4 to 3)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            cropOptions.forEach { (label, ratio) ->
                val selected = config.cropRatioOption == ratio
                FilterChip(
                    selected = selected,
                    onClick = { onCropRatioSelect(ratio) },
                    colors = myAiFilterChipColors(),
                    border = myAiFilterChipBorder(selected = selected),
                    label = { Text(label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Seed ngẫu nhiên", style = MaterialTheme.typography.labelLarge)
            Switch(
                checked = config.useRandomSeed,
                onCheckedChange = { onSeedChange(seedText, it) },
                colors = myAiSwitchColors()
            )
        }
        if (!config.useRandomSeed) {
            OutlinedTextField(
                value = seedText,
                onValueChange = { onSeedChange(it, false) },
                label = { Text("Nhập Seed cố định (số nguyên)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (p.supportsNegativePrompt) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = negativePrompt,
                onValueChange = onNegativePromptChange,
                label = { Text("Negative Prompt (Những chi tiết cần loại bỏ)") },
                maxLines = 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (com.example.modelcatalog.CustomCheckpoints.family(activeSpec.id) == ModelCatalogRegistry.ID_QWEN_IMAGE_2_1 &&
                config.guidanceScale <= 1.0f
            ) {
                Text(
                    text = "Qwen Base chỉ áp dụng Negative Prompt khi CFG lớn hơn 1.0. CFG 1.0 giữ chế độ không guidance mặc định.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Lưu ý: ${activeSpec.displayName} dùng kiến trúc Step-Distilled Rectified Flow nên không sử dụng Negative Prompt.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun PromptPreflightReviewDialog(
    review: com.example.viewmodel.PromptPreflightUiState,
    selectedLanguage: String,
    onDismiss: () -> Unit,
    onApprove: (String, String, Boolean, Boolean) -> Unit
) {
    var prompt by remember(review.originalPrompt, review.modelId) { mutableStateOf(review.originalPrompt) }
    var promptManuallyEdited by remember(review.originalPrompt, review.modelId) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(review.analysisAvailable, review.suggestedPrompt) {
        if (!review.directMode && review.analysisAvailable && !promptManuallyEdited &&
            !review.suggestedPrompt.isNullOrBlank()) {
            prompt = review.suggestedPrompt!!
        }
    }
    var negative by remember(review.originalPrompt, review.modelId) { mutableStateOf(review.negativePrompt) }
    var includeRefs by remember(review.originalPrompt, review.modelId) { mutableStateOf(review.attachmentCount > 0) }
    var applyPrecision by remember(review.originalPrompt, review.modelId, review.applyPrecisionOverlay) {
        mutableStateOf(review.applyPrecisionOverlay)
    }
    var showTechnical by remember(review.originalPrompt, review.modelId) { mutableStateOf(false) }
    var showPromptEditor by remember(review.originalPrompt, review.modelId) { mutableStateOf(false) }

    val title = myaiString(R.string.preflight_title, selectedLanguage)
    val promptLabel = myaiString(R.string.preflight_prompt, selectedLanguage)
    val negativeLabel = myaiString(R.string.preflight_negative, selectedLanguage)
    val noAnalysis = myaiString(R.string.preflight_no_ai, selectedLanguage)
    val useRefs = myaiString(R.string.preflight_use_references, selectedLanguage)
    val referencesWarning = myaiString(R.string.preflight_reference_warning, selectedLanguage)
    val statusLabel = myaiString(R.string.preflight_model_label, selectedLanguage)
    val approve = myaiString(R.string.preflight_approve, selectedLanguage)
    val dismiss = myaiString(R.string.preflight_dismiss, selectedLanguage)
    val exact = myaiString(R.string.preflight_exact, selectedLanguage)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (review.immutableTokens.isNotEmpty()) {
                    Text("Chữ và mã cần đối chiếu:", style = MaterialTheme.typography.labelMedium)
                    Text(review.immutableTokens.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "${review.modelName} · ${review.width}×${review.height} · ${review.steps} steps · CFG ${review.cfg}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                review.precisionNotices.forEach { notice ->
                    Text(notice, style = MaterialTheme.typography.bodySmall)
                }
                review.visualPlan?.let { plan ->
                    if (plan.preservedRegions.isNotEmpty() || plan.exactTexts.isNotEmpty()) {
                        Text(
                            text = uiCopy(
                                selectedLanguage,
                                "Kế hoạch bố cục VisualPlan v1: ${plan.preservedRegions.size} vùng bảo toàn · ${plan.exactTexts.size} lớp chữ/mã số chính xác",
                                "VisualPlan v1 layout: ${plan.preservedRegions.size} preserved regions · ${plan.exactTexts.size} exact text overlays",
                                "VisualPlan v1 布局：${plan.preservedRegions.size} 个保留区域 · ${plan.exactTexts.size} 个精确文本图层",
                                "Plano VisualPlan v1: ${plan.preservedRegions.size} regiões preservadas · ${plan.exactTexts.size} textos exatos"
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = applyPrecision,
                                onCheckedChange = { applyPrecision = it },
                                colors = myAiSwitchColors(),
                                modifier = Modifier.testTag("preflight_precision_overlay_switch")
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = uiCopy(
                                    selectedLanguage,
                                    "Ghép chính xác Pixel Copy & Chữ/Mã số (PrecisionCompositor)",
                                    "Apply pixel-exact region copy & text overlay (PrecisionCompositor)",
                                    "启用像素级区域复制与精确文字叠加",
                                    "Aplicar cópia exata de pixels e sobreposição de texto"
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                if (review.similarExperiences.isNotEmpty()) {
                    Text(
                        text = uiCopy(
                            selectedLanguage,
                            "Gợi ý từ Bộ nhớ Kinh nghiệm cục bộ (${review.similarExperiences.size}):",
                            "Local Experience Memory suggestions (${review.similarExperiences.size}):",
                            "本地经验记忆建议 (${review.similarExperiences.size})：",
                            "Sugestões da Memória de Experiência (${review.similarExperiences.size}):"
                        ),
                        style = MaterialTheme.typography.labelMedium
                    )
                    review.similarExperiences.take(2).forEach { exp ->
                        OutlinedButton(
                            onClick = { prompt = exp.finalApprovedPrompt },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${exp.modelDisplayName} (${exp.steps} steps): ${exp.finalApprovedPrompt.take(72)}…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
                if (review.webStatusText.isNotBlank()) {
                    Text(review.webStatusText, style = MaterialTheme.typography.bodySmall)
                }
                review.webEvidence.forEach { source ->
                    Text("${source.title} — ${source.url}", style = MaterialTheme.typography.bodySmall)
                }
                if (review.analysisInProgress) {
                    Text(
                        myaiString(R.string.unified_understanding_running, selectedLanguage),
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (review.analysisAvailable) {
                    Text(
                        myaiString(R.string.unified_understanding_ready, selectedLanguage),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (review.sceneSummary.isNotBlank()) {
                        Text(review.sceneSummary, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (review.imageObservations.isNotEmpty()) {
                        Text(
                            myaiString(R.string.unified_understanding_image_details, selectedLanguage),
                            style = MaterialTheme.typography.labelMedium
                        )
                        review.imageObservations.forEachIndexed { index, detail ->
                            Text("${index + 1}. $detail", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (review.preservationRequirements.isNotEmpty()) {
                        Text(
                            myaiString(R.string.unified_understanding_preserve, selectedLanguage),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            review.preservationRequirements.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (review.uncertainties.isNotEmpty()) {
                        Text(
                            myaiString(R.string.unified_understanding_unknown, selectedLanguage),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            review.uncertainties.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (!review.suggestedPrompt.isNullOrBlank()) {
                        OutlinedButton(onClick = { prompt = review.suggestedPrompt.orEmpty(); promptManuallyEdited = true }) {
                            Text(myaiString(R.string.unified_understanding_apply, selectedLanguage))
                        }
                    }
                } else if (!review.directMode) {
                    Text(noAnalysis, style = MaterialTheme.typography.bodySmall)
                    Text(review.llmStatusText, style = MaterialTheme.typography.bodySmall)
                }
                Text(promptLabel, style = MaterialTheme.typography.labelLarge)
                if (showPromptEditor) {
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it; promptManuallyEdited = true },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 5,
                        shape = RoundedCornerShape(18.dp)
                    )
                } else {
                    Text(prompt, style = MaterialTheme.typography.bodyLarge)
                }
                TextButton(onClick = { showPromptEditor = !showPromptEditor }) {
                    Text(uiCopy(selectedLanguage, "Sửa mô tả", "Edit description", "编辑描述"))
                }
                TextButton(onClick = { showTechnical = !showTechnical }) {
                    Text(myaiString(R.string.myai_preflight_advanced, selectedLanguage))
                }
                if (showTechnical) {
                    OutlinedTextField(
                        value = negative,
                        onValueChange = { negative = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(negativeLabel) },
                        minLines = 1,
                        maxLines = 3
                    )
                }
                if (review.attachmentCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = includeRefs,
                            onCheckedChange = { includeRefs = it },
                            colors = myAiSwitchColors()
                        )
                        Spacer(Modifier.width(9.dp))
                        Text("$useRefs (${review.attachmentCount})")
                    }
                    Text(referencesWarning, style = MaterialTheme.typography.bodySmall)
                }
                if (showTechnical) {
                    Text(
                        "$statusLabel: ${review.modelName} · ${review.width}×${review.height} · " +
                            "${review.steps} steps · CFG ${review.cfg} · ${review.sampler}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(exact, style = MaterialTheme.typography.labelMedium)
                    Text(prompt.trim().ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApprove(prompt.trim(), negative.trim(), includeRefs, applyPrecision) },
                enabled = prompt.isNotBlank() && !review.analysisInProgress &&
                    (review.directMode || review.analysisAvailable),
                colors = myAiPrimaryButtonColors()
            ) {
                Text(approve)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismiss)
            }
        }
    )
}


@Composable
private fun DitLoraQuickControlsCard(
    modelId: String,
    modelName: String,
    modelsRootDir: File,
    backendBusy: Boolean,
    onLoraOff: (() -> Unit)?,
    onActiveFiles: (List<ManagedDitLora>) -> Unit
) {
    val checkpoint = modelId == ModelCatalogRegistry.ID_ABSOLUTE_LORA ||
        modelId == ModelCatalogRegistry.ID_CYBER_XL_LORA
    val switching = checkpoint && backendBusy
    val scope = rememberCoroutineScope()
    val familyId = com.example.modelcatalog.CustomCheckpoints.family(modelId)
    val repository = remember(modelId, modelsRootDir) {
        DitLoraRepository(File(modelsRootDir, modelId))
    }
    var adapters by remember(modelId) { mutableStateOf(emptyList<ManagedDitLora>()) }
    var useLoras by remember(modelId) { mutableStateOf(false) }
    var busy by remember(modelId) { mutableStateOf(false) }
    var status by remember(modelId) { mutableStateOf<String?>(null) }
    var refreshTick by remember(modelId) { mutableIntStateOf(0) }
    val libraryRevision by repository.libraryRevision.collectAsState()
    val selectedCount = adapters.count { it.enabled }
    LaunchedEffect(modelId, adapters, useLoras) {
        onActiveFiles(if (useLoras) adapters.filter { it.enabled && it.strength > 0f }
            else emptyList())
    }

    LaunchedEffect(status) {
        val message = status
        if (!message.isNullOrBlank()) {
            if (!message.startsWith("Đã") && !message.startsWith("LoRA đã"))
                com.example.engine.EngineDiagnosticLogger.warn("LoRAQuick", "$modelId · $message")
            kotlinx.coroutines.delay(4_000)
            if (status == message) status = null
        }
    }

    LaunchedEffect(repository, refreshTick, libraryRevision) {
        try {
            val loaded = withContext(Dispatchers.IO) {
                repository.quickList() to repository.isUseLoraEnabled()
            }
            adapters = loaded.first
            useLoras = loaded.second
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            status = error.message ?: "Không đọc được LoRA của $modelName."
            adapters = emptyList()
            useLoras = false
        }
    }

    fun persist(updated: List<ManagedDitLora>) {
        adapters = updated
        scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) { repository.save(updated) }
                status = "Đã lưu lựa chọn LoRA cho $modelName."
            } catch (error: Exception) {
                status = error.message ?: "Không lưu được cấu hình LoRA."
                refreshTick++
            } finally {
                busy = false
            }
        }
    }

    fun setMaster(enabled: Boolean) {
        scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) { repository.setUseLoraEnabled(enabled) }
                useLoras = enabled
                if (!enabled) onLoraOff?.invoke()
                status = if (enabled) "Đã bật các LoRA được chọn." else "LoRA đã tạm tắt; model dùng trọng số gốc."
            } catch (error: Exception) {
                status = error.message ?: "Không đổi được trạng thái LoRA."
            } finally {
                busy = false
            }
        }
    }

    fun toggleAdapter(adapter: ManagedDitLora, enabled: Boolean) {
        runCatching { DitLoraIdentity.selection(familyId, adapters, adapter, enabled) }
            .onSuccess { persist(it) }
            .onFailure { status = it.message }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (checkpoint) "Áp dụng LoRA đã tải" else "LoRA đã tải và sẵn sàng chọn", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("$modelName · $selectedCount/8 đã chọn · ${adapters.size} đã tải", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = useLoras, onCheckedChange = ::setMaster, enabled = !busy && !switching && (adapters.isNotEmpty() || (checkpoint && useLoras)))
            }
            if (!useLoras && selectedCount > 0) {
                Text("LoRA đang tắt. Các lựa chọn đã lưu sẽ không áp dụng khi tạo ảnh.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            if (familyId == "flux2_klein_9b" && useLoras && selectedCount > 1) {
                Text(
                    "Đang ghép $selectedCount LoRA. Nếu ảnh bị nhiễu, thử giảm từng trọng số và so sánh với cùng seed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            if (checkpoint && !useLoras) {
                Text("Bật để chỉnh từng LoRA.", style = MaterialTheme.typography.bodySmall)
            } else if (adapters.isEmpty()) {
                Text(
                    "Chưa có LoRA dùng được cho $modelName. Vào Mô hình → LoRA để tải hoặc gán tệp cũ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                adapters.forEachIndexed { index, adapter ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                val label = remember(modelId, adapter.fileName) {
                                    quickLoraLabel(modelId, adapter.fileName)
                                }
                                Text(
                                    label.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                label.detail?.let { detail ->
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    adapter.compatibilityMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (adapter.compatibilityStatus) {
                                        DitLoraCompatibilityStatus.SOURCE_MATCH -> MaterialTheme.colorScheme.primary
                                        DitLoraCompatibilityStatus.EXPERIMENTAL -> MaterialTheme.colorScheme.tertiary
                                        DitLoraCompatibilityStatus.INCOMPATIBLE -> MaterialTheme.colorScheme.error
                                        DitLoraCompatibilityStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Switch(
                                checked = adapter.enabled,
                                onCheckedChange = { toggleAdapter(adapter, it) },
                                enabled = !busy && !switching && adapter.compatibilityStatus != DitLoraCompatibilityStatus.INCOMPATIBLE
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Trọng số", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                            Text(String.format(java.util.Locale.ROOT, "%.2f", adapter.strength), style = MaterialTheme.typography.labelSmall)
                        }
                        Slider(
                            value = adapter.strength,
                            onValueChange = { value ->
                                adapters = adapters.map { item ->
                                    if (item.fileName == adapter.fileName) item.copy(strength = value) else item
                                }
                            },
                            onValueChangeFinished = { persist(adapters) },
                            valueRange = 0f..2f,
                            steps = 39,
                            enabled = !busy && !switching &&
                                adapter.compatibilityStatus != DitLoraCompatibilityStatus.INCOMPATIBLE &&
                                !DitLoraIdentity.requiresUnitStrength(familyId, adapter.fileName, adapters)
                        )
                    }
                }
            }
            status?.let {
                Text(it, style = MaterialTheme.typography.labelSmall,
                    color = if (it.startsWith("Không") || it.contains("cần tải") || it.contains("giới hạn"))
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
    }
}
