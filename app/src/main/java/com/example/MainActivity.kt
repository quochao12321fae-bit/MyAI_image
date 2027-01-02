package com.example

import com.example.ui.components.MyAiIcons
import android.os.Bundle
import android.content.res.Configuration
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.datalocal.ThemeModePreference
import com.example.ui.components.MyAiMinimalDrawer
import com.example.ui.components.MyAiBrandWordmark
import com.example.ui.components.MyAiHiddenRgbRing
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.FullScreenImageDialog
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.HistoryAndMemoryScreen
import com.example.ui.screens.MyAiFeatureStatusScreen
import com.example.ui.screens.ModelManagerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.generationPhase
import com.example.ui.screens.generationWordmark
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.uiCopy
import com.example.viewmodel.MainDestination
import com.example.viewmodel.MyAiViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MyAiViewModel by viewModels()
    private val startupViewModel: StartupViewModel by viewModels()

    override fun onStop() {
        if (!isChangingConfigurations && !isFinishing) viewModel.setHiddenMode(true)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val startup by startupViewModel.state.collectAsStateWithLifecycle()
            val settings by viewModel.appSettings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                ThemeModePreference.DARK -> true
                ThemeModePreference.LIGHT -> false
                ThemeModePreference.SYSTEM -> isSystemInDarkTheme()
            }

            MyApplicationTheme(darkTheme = darkTheme) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (startup.ready) {
                        val deviceContext = LocalContext.current
                        val deviceConfig = LocalConfiguration.current
                        val localeTag = when (settings.appLanguage) {
                            "Tiếng Việt" -> "vi"
                            "English" -> "en"
                            "简体中文" -> "zh-CN"
                            else -> null
                        }
                        val translatedConfig = remember(deviceConfig, localeTag) {
                            Configuration(deviceConfig).apply {
                                localeTag?.let { setLocale(Locale.forLanguageTag(it)) }
                            }
                        }
                        val translatedContext = remember(deviceContext, translatedConfig) {
                            deviceContext.createConfigurationContext(translatedConfig)
                        }
                        // Keep translated resources, but preserve the Activity in the
                        // ContextWrapper chain so AndroidX owner lookups still work.
                        val activityAwareContext = remember(deviceContext, translatedContext) {
                            object : android.content.ContextWrapper(deviceContext) {
                                override fun getResources(): android.content.res.Resources =
                                    translatedContext.resources
                            }
                        }
                        CompositionLocalProvider(
                            LocalContext provides activityAwareContext,
                            LocalConfiguration provides translatedConfig,
                            LocalActivityResultRegistryOwner provides this@MainActivity
                        ) {
                            MyAiAppRoot(viewModel = viewModel)
                        }
                    }

                    // The splash is inside the same persisted app theme as every screen.
                    // Its percentage still comes from real startup milestones, not a timer.
                    AnimatedVisibility(
                        visible = !startup.ready,
                        enter = EnterTransition.None,
                        exit = fadeOut(animationSpec = tween(durationMillis = 420))
                    ) {
                        MyAiSplashScreen(startup) { startupViewModel.retry() }
                    }
                }
            }
        }
    }
}

@Composable
fun MyAiAppRoot(viewModel: MyAiViewModel) {
    val currentDestination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val hardwareProfile by viewModel.hardwareProfile.collectAsStateWithLifecycle()
    val evaluatedModels by viewModel.evaluatedModels.collectAsStateWithLifecycle()
    val filteredModels by viewModel.filteredModels.collectAsStateWithLifecycle()
    val activeModelId by viewModel.activeModelId.collectAsStateWithLifecycle()
    val loadedSession by viewModel.loadedSession.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val currentMessages by viewModel.currentMessages.collectAsStateWithLifecycle()
    val generationConfig by viewModel.generationConfig.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val isHiddenMode by viewModel.isHiddenMode.collectAsStateWithLifecycle()
    val loadingModelId by viewModel.loadingModelId.collectAsStateWithLifecycle()
    val generationProgress by viewModel.generationProgress.collectAsStateWithLifecycle()
    val isResearchEnabled by viewModel.isResearchModeEnabledInChat.collectAsStateWithLifecycle()
    val isResearchLoading by viewModel.isResearchLoading.collectAsStateWithLifecycle()
    val latestResearchResult by viewModel.latestResearchResult.collectAsStateWithLifecycle()
    val modelFilter by viewModel.modelFilter.collectAsStateWithLifecycle()
    val modelSearchQuery by viewModel.modelSearchQuery.collectAsStateWithLifecycle()
    val galleryImages by viewModel.filteredGalleryImages.collectAsStateWithLifecycle()
    val gallerySearchQuery by viewModel.gallerySearchQuery.collectAsStateWithLifecycle()
    val galleryModelFilter by viewModel.galleryModelFilter.collectAsStateWithLifecycle()
    val galleryFavoritesOnly by viewModel.galleryFavoritesOnly.collectAsStateWithLifecycle()
    val fullScreenImage by viewModel.fullScreenImage.collectAsStateWithLifecycle()
    val isUpscaling by viewModel.isUpscaling.collectAsStateWithLifecycle()
    val upscaleStatusMessage by viewModel.upscaleStatusMessage.collectAsStateWithLifecycle()
    val upscaleProgressPercent by viewModel.upscaleProgressPercent.collectAsStateWithLifecycle()
    val workspaceRules by viewModel.workspaceRules.collectAsStateWithLifecycle()
    val researchHistory by viewModel.researchHistory.collectAsStateWithLifecycle()
    val appSettings by viewModel.appSettings.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBannerMessage.collectAsStateWithLifecycle()

    // Auto-dismiss transient status notifications; changing the message restarts the timer.
    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            delay(4_000)
            viewModel.dismissBanner()
        }
    }
    LaunchedEffect(upscaleStatusMessage) {
        if (!upscaleStatusMessage.isNullOrBlank()) {
            delay(4_000)
            viewModel.dismissUpscaleStatusMessage()
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val hiddenDarkTheme = when (appSettings.themeMode) {
        ThemeModePreference.DARK -> true
        ThemeModePreference.LIGHT -> false
        ThemeModePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val hiddenModelId = loadingModelId ?: loadedSession?.modelId ?: activeModelId
    val hiddenModelName = evaluatedModels.firstOrNull { it.spec.id == hiddenModelId }
        ?.spec?.displayName ?: hiddenModelId

    val finishedImages by viewModel.finishedImages.collectAsStateWithLifecycle()
    if (isHiddenMode) {
        MyAiHiddenModeScreen(
            darkTheme = hiddenDarkTheme,
            finishedImages = finishedImages,
            fraction = generationProgress?.progressFraction ?: 0f,
            isGenerating = isGenerating,
            isPreparingModel = loadingModelId != null,
            modelName = hiddenModelName,
            onMyTap = viewModel::registerMyAiWordmarkTap
        )
    } else {
    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor = com.example.ui.theme.MyAiScrim,
        drawerContent = {
            MyAiMinimalDrawer(
                conversations = conversations,
                activeConversationId = activeConversationId,
                currentDestination = currentDestination,
                language = appSettings.appLanguage,
                onClose = { scope.launch { drawerState.close() } },
                onNewChat = {
                    scope.launch { drawerState.close() }
                    viewModel.startNewConversation()
                },
                onGallery = {
                    scope.launch { drawerState.close() }
                    viewModel.navigateTo(MainDestination.GALLERY)
                },
                onExplore = {
                    scope.launch { drawerState.close() }
                    viewModel.navigateTo(MainDestination.MODELS)
                },
                onHistory = {
                    scope.launch { drawerState.close() }
                    viewModel.navigateTo(MainDestination.HISTORY)
                },
                onSettings = {
                    scope.launch { drawerState.close() }
                    viewModel.navigateTo(MainDestination.SETTINGS)
                },
                onOpenConversation = { conversation ->
                    scope.launch { drawerState.close() }
                    viewModel.openConversation(conversation)
                },
                onTogglePinConversation = { conversation ->
                    viewModel.toggleConversationPin(conversation)
                },
                onDeleteConversations = { conversationIds ->
                    viewModel.deleteConversations(conversationIds)
                }
            )
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedScreen = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                // Navigation is in the drawer, never between the composer and the keyboard.
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isExpandedScreen) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            NavigationRailItem(
                                selected = currentDestination == MainDestination.CHAT,
                                onClick = { viewModel.navigateTo(MainDestination.CHAT) },
                                icon = { Icon(MyAiIcons.Chat, contentDescription = "Chat", modifier = Modifier.size(20.dp)) },
                                label = { Text(uiCopy(appSettings.appLanguage, "Trò chuyện", "Chat", "聊天")) }
                            )
                            NavigationRailItem(
                                selected = currentDestination == MainDestination.HISTORY,
                                onClick = { viewModel.navigateTo(MainDestination.HISTORY) },
                                icon = { Icon(MyAiIcons.History, contentDescription = "Lịch sử", modifier = Modifier.size(20.dp)) },
                                label = { Text(uiCopy(appSettings.appLanguage, "Lịch sử", "History", "历史")) }
                            )
                            NavigationRailItem(
                                selected = currentDestination == MainDestination.GALLERY,
                                onClick = { viewModel.navigateTo(MainDestination.GALLERY) },
                                icon = { Icon(MyAiIcons.Library, contentDescription = "Thư viện", modifier = Modifier.size(20.dp)) },
                                label = { Text(uiCopy(appSettings.appLanguage, "Thư viện", "Gallery", "图库")) }
                            )
                            NavigationRailItem(
                                selected = currentDestination == MainDestination.SETTINGS,
                                onClick = { viewModel.navigateTo(MainDestination.SETTINGS) },
                                icon = { Icon(MyAiIcons.Settings, contentDescription = "Cài đặt", modifier = Modifier.size(20.dp)) },
                                label = { Text(uiCopy(appSettings.appLanguage, "Cài đặt", "Settings", "设置")) }
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        // Status Banner Toast
                        AnimatedVisibility(visible = !statusBanner.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = statusBanner ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { viewModel.dismissBanner() },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = MyAiIcons.Close,
                                            contentDescription = "Đóng thông báo",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Active Screen Content
                        Box(modifier = Modifier.weight(1f)) {
                            when (currentDestination) {
                                MainDestination.CHAT -> ChatScreen(
                                    viewModel = viewModel,
                                    evaluatedModels = evaluatedModels,
                                    activeModelId = activeModelId,
                                    loadedSession = loadedSession,
                                    messages = currentMessages,
                                    generationConfig = generationConfig,
                                    isGenerating = isGenerating,
                                    generationProgress = generationProgress,
                                    isResearchEnabled = isResearchEnabled,
                                    isResearchLoading = isResearchLoading,
                                    latestResearchResult = latestResearchResult,
                                    onOpenDrawer = { scope.launch { drawerState.open() } },
                                    onBrandWordmarkTap = viewModel::registerMyAiWordmarkTap
                                )

                                MainDestination.HISTORY -> HistoryAndMemoryScreen(
                                    viewModel = viewModel,
                                    conversations = conversations,
                                    workspaceRules = workspaceRules,
                                    researchRecords = researchHistory,
                                    activeConversationId = activeConversationId,
                                    onOpenDrawer = { scope.launch { drawerState.open() } }
                                )

                                MainDestination.GALLERY -> GalleryScreen(
                                    viewModel = viewModel,
                                    images = galleryImages,
                                    searchQuery = gallerySearchQuery,
                                    selectedModelFilter = galleryModelFilter,
                                    favoritesOnly = galleryFavoritesOnly,
                                    onOpenDrawer = { scope.launch { drawerState.open() } }
                                )

                                MainDestination.MODELS -> ModelManagerScreen(
                                    viewModel = viewModel,
                                    hardwareProfile = hardwareProfile,
                                    models = filteredModels,
                                    activeModelId = activeModelId,
                                    selectedFilter = modelFilter,
                                    searchQuery = modelSearchQuery,
                                    onOpenDrawer = { scope.launch { drawerState.open() } }
                                )

                                MainDestination.SCHEDULED, MainDestination.PLUGINS -> MyAiFeatureStatusScreen(
                                    language = appSettings.appLanguage,
                                    scheduled = currentDestination == MainDestination.SCHEDULED,
                                    onOpenDrawer = { scope.launch { drawerState.open() } },
                                    onGoBack = { viewModel.navigateTo(MainDestination.CHAT) },
                                    onGoSettings = { viewModel.navigateTo(MainDestination.SETTINGS) }
                                )

                                MainDestination.SETTINGS -> SettingsScreen(
                                    viewModel = viewModel,
                                    settings = appSettings,
                                    hardwareProfile = hardwareProfile,
                                    evaluatedModels = evaluatedModels,
                                    loadedSession = loadedSession,
                                    onOpenDrawer = { scope.launch { drawerState.open() } }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Full-Screen Image Viewer Dialog
    val activeModalImage = fullScreenImage
    if (activeModalImage != null) {
        FullScreenImageDialog(
            image = activeModalImage,
            galleryImages = galleryImages,
            onNavigateImage = { viewModel.openFullScreenImage(it) },
            onDismiss = { viewModel.openFullScreenImage(null) },
            onToggleFavorite = { viewModel.toggleFavorite(activeModalImage) },
            onSaveToDevice = { viewModel.saveImageToDeviceGallery(activeModalImage.imagePath) },
            onShare = { viewModel.shareImageFile(activeModalImage.imagePath, activeModalImage.prompt) },
            onOpenConversation = { viewModel.openConversationForImage(activeModalImage) },
            onEditOrVariation = { mode ->
                viewModel.openFullScreenImage(null)
                viewModel.useGeneratedImageAsReference(activeModalImage.imagePath, mode)
            },
            onDelete = { viewModel.deleteGalleryImage(activeModalImage) },
            selectedUpscalerModelId = viewModel.selectedUpscalerModelId(),
            onUpscale = { modelId -> viewModel.upscaleGalleryImage(activeModalImage, modelId) },
            onPrepareUpscaler = viewModel::prepareUpscalerModel,
            isUpscaling = isUpscaling,
            upscaleProgressPercent = upscaleProgressPercent,
            upscaleStatusMessage = upscaleStatusMessage,
            onDismissUpscaleStatus = viewModel::dismissUpscaleStatusMessage
        )
    }
    }
}

@Composable
private fun MyAiHiddenModeScreen(
    darkTheme: Boolean,
    finishedImages: Long,
    fraction: Float,
    isGenerating: Boolean,
    isPreparingModel: Boolean,
    modelName: String,
    onMyTap: () -> Unit
) {
    val backgroundColor = if (darkTheme) androidx.compose.ui.graphics.Color.Black
        else androidx.compose.ui.graphics.Color.White
    val foregroundColor = if (darkTheme) androidx.compose.ui.graphics.Color.White
        else androidx.compose.ui.graphics.Color.Black
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("myai_hidden_mode")
    ) {
        val water = com.example.ui.components.rememberGenerationWater(isGenerating, finishedImages)
        if (water.visible) {
            com.example.ui.components.GenerationWater(water, darkTheme, Modifier.fillMaxSize())
        }
        // No visible label, ripple or hint. Keep the old M location inside safe insets.
        Box(Modifier.align(Alignment.TopStart)
            .padding(start = 8.dp, top = 1.dp)
            .size(48.dp)
            .pointerInput(onMyTap) { detectTapGestures(onTap = { onMyTap() }) })

        val compact = maxHeight < 480.dp
        val activeScene = isGenerating || water.visible
        MyAiBrandWordmark(
            modifier = Modifier
                .align(if (activeScene) Alignment.BottomCenter else Alignment.Center)
                .padding(bottom = if (activeScene) minOf(92.dp, maxHeight * .2f + 10.dp) else 0.dp)
                .size(width = 220.dp, height = if (compact && activeScene) 42.dp else 78.dp)
                .graphicsLayer { alpha = if (water.visible) 1f - com.example.ui.components.smoothPhase(water.collapse, 0f, .14f) else 1f }
                .generationWordmark(generationPhase(isGenerating || water.visible), darkTheme),
            description = "MY AI",
            fontSize = if (compact && activeScene) 26.sp else 42.sp,
            color = foregroundColor,
            illuminated = isGenerating || water.visible
        )

        if (isGenerating || isPreparingModel || water.visible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 20.dp, end = 20.dp, bottom = if (!activeScene) 42.dp else if (compact) 10.dp else 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ink = if (water.visible) androidx.compose.ui.graphics.Color.White else foregroundColor
                    Text(
                        text = modelName,
                        modifier = Modifier.weight(1f, fill = false),
                        color = ink, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    val status = when {
                        water.finishing -> "Đã tạo ảnh · 100%"
                        isGenerating -> "Đang tạo ảnh · ${com.example.ui.components.generationPercent(fraction)}%"
                        else -> "Đang chuẩn bị model…"
                    }
                    Text(status, color = ink, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                if (isPreparingModel && !isGenerating) MyAiHiddenRgbRing(modifier = Modifier.size(38.dp))
            }
        }
    }
}
