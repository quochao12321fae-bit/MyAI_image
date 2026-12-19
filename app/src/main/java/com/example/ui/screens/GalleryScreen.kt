package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.datalocal.GeneratedImageEntity
import com.example.modelcatalog.ModelCatalogRegistry
import com.example.modelcatalog.ModelTaskCapability
import com.example.ui.components.MyAiEmptyStateCard
import com.example.ui.components.MyAiTopBar
import com.example.ui.components.myAiFilterChipBorder
import com.example.ui.components.myAiFilterChipColors
import com.example.ui.components.myAiPrimaryButtonColors
import com.example.ui.myaiString
import com.example.ui.theme.MyAiChampagneGold
import com.example.ui.theme.MyAiErrorRed
import com.example.ui.theme.MyAiGoldDeep
import com.example.ui.theme.MyAiGoldTint
import com.example.viewmodel.MainDestination
import com.example.viewmodel.MyAiViewModel
import java.io.File

@Composable
fun GalleryScreen(
    viewModel: MyAiViewModel,
    images: List<GeneratedImageEntity>,
    searchQuery: String,
    selectedModelFilter: String?,
    favoritesOnly: Boolean,
    onOpenDrawer: () -> Unit
) {
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val lang = settings.appLanguage
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val selectedImages = images.filter { it.id in selectedIds }

    BackHandler {
        if (selectionMode) {
            selectionMode = false
            selectedIds = emptySet()
        } else {
            viewModel.navigateTo(MainDestination.CHAT)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(myaiString(R.string.gallery_delete_title, lang), fontWeight = FontWeight.SemiBold) },
            text = { Text("${myaiString(R.string.gallery_delete_warning, lang)} (${selectedImages.size})") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteGalleryImages(selectedImages)
                        selectionMode = false
                        selectedIds = emptySet()
                        confirmDelete = false
                    },
                    colors = myAiPrimaryButtonColors()
                ) {
                    Text(myaiString(R.string.action_delete, lang))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(myaiString(R.string.action_cancel, lang))
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        MyAiTopBar(
            title = myaiString(R.string.gallery_title, lang),
            onOpenDrawer = onOpenDrawer,
            actions = {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selectionMode) MyAiGoldTint else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (selectionMode) MyAiChampagneGold else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            selectionMode = !selectionMode
                            selectedIds = emptySet()
                        }
                ) {
                    Text(
                        text = if (selectionMode) {
                            myaiString(R.string.action_cancel, lang)
                        } else {
                            myaiString(R.string.gallery_select, lang)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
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
                if (selectionMode) {
                    Surface(
                        color = MyAiGoldTint,
                        border = BorderStroke(1.dp, MyAiChampagneGold),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${selectedImages.size} ${myaiString(R.string.gallery_selected, lang)}",
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                TextButton(onClick = {
                                    selectedIds = if (images.all { it.id in selectedIds }) {
                                        emptySet()
                                    } else {
                                        images.map { it.id }.toSet()
                                    }
                                }) {
                                    Text(
                                        text = if (images.all { it.id in selectedIds }) {
                                            myaiString(R.string.gallery_deselect_all, lang)
                                        } else {
                                            myaiString(R.string.gallery_select_all, lang)
                                        },
                                        color = MyAiGoldDeep,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { viewModel.exportGalleryImages(selectedImages) },
                                    enabled = selectedImages.isNotEmpty()
                                ) {
                                    Icon(Icons.Outlined.Download, contentDescription = null, tint = MyAiGoldDeep)
                                    Spacer(Modifier.width(4.dp))
                                    Text(myaiString(R.string.action_save, lang))
                                }
                                TextButton(
                                    onClick = { viewModel.shareGalleryImages(selectedImages) },
                                    enabled = selectedImages.isNotEmpty()
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, tint = MyAiGoldDeep)
                                    Spacer(Modifier.width(4.dp))
                                    Text(myaiString(R.string.action_share, lang))
                                }
                                TextButton(
                                    onClick = { confirmDelete = true },
                                    enabled = selectedImages.isNotEmpty()
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = MyAiErrorRed)
                                    Spacer(Modifier.width(4.dp))
                                    Text(myaiString(R.string.action_delete, lang), color = MyAiErrorRed)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.setGallerySearchQuery(it) },
                    placeholder = { Text(myaiString(R.string.gallery_search, lang)) },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = null,
                            tint = if (searchQuery.isNotBlank()) MyAiGoldDeep else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedBorderColor = MyAiChampagneGold,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("gallery_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val allSelected = selectedModelFilter == null && !favoritesOnly
                    FilterChip(
                        selected = allSelected,
                        onClick = {
                            viewModel.setGalleryModelFilter(null)
                            viewModel.setGalleryFavoritesOnly(false)
                        },
                        colors = myAiFilterChipColors(),
                        border = myAiFilterChipBorder(selected = allSelected),
                        label = { Text(myaiString(R.string.filter_all, lang)) }
                    )
                    FilterChip(
                        selected = favoritesOnly,
                        onClick = { viewModel.setGalleryFavoritesOnly(!favoritesOnly) },
                        colors = myAiFilterChipColors(),
                        border = myAiFilterChipBorder(selected = favoritesOnly),
                        label = { Text(myaiString(R.string.gallery_favorites, lang)) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (favoritesOnly) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = null,
                                tint = if (favoritesOnly) MyAiGoldDeep else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    ModelCatalogRegistry.allModels.filter { spec -> images.any { it.modelId == spec.id } }.forEach { spec ->
                        val modelSelected = selectedModelFilter == spec.id
                        FilterChip(
                            selected = modelSelected,
                            onClick = {
                                viewModel.setGalleryModelFilter(if (modelSelected) null else spec.id)
                            },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = modelSelected),
                            label = { Text(spec.displayName) }
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
            }
        }

        if (images.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                MyAiEmptyStateCard(
                    title = myaiString(R.string.gallery_title, lang),
                    subtitle = myaiString(R.string.gallery_empty, lang),
                    icon = Icons.Outlined.PhotoLibrary
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("gallery_grid")
            ) {
                items(images, key = { it.id }) { img ->
                    val thumbFile = File(img.thumbnailPath).takeIf { it.exists() } ?: File(img.imagePath)
                    val isSelected = img.id in selectedIds
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MyAiChampagneGold else MaterialTheme.colorScheme.outline
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (selectionMode) {
                                    selectedIds = if (isSelected) selectedIds - img.id else selectedIds + img.id
                                } else {
                                    viewModel.openFullScreenImage(img)
                                }
                            }
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                            ) {
                                AsyncImage(
                                    model = thumbFile,
                                    contentDescription = img.prompt,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (selectionMode) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isSelected) MyAiGoldTint else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                        border = BorderStroke(1.dp, if (isSelected) MyAiChampagneGold else MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                            contentDescription = if (isSelected) "Selected" else "Not selected",
                                            tint = if (isSelected) MyAiGoldDeep else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(4.dp).size(18.dp)
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = { viewModel.toggleFavorite(img) },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(32.dp)
                                            .background(
                                                if (img.isFavorite) MyAiGoldTint else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                                RoundedCornerShape(10.dp)
                                            )
                                    ) {
                                        Icon(
                                            imageVector = if (img.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "Yêu thích",
                                            tint = if (img.isFavorite) MyAiGoldDeep else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = img.prompt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FullScreenImageDialog(
    image: GeneratedImageEntity,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSaveToDevice: () -> Unit,
    onShare: () -> Unit,
    onOpenConversation: () -> Unit,
    onEditOrVariation: (ModelTaskCapability) -> Unit,
    onDelete: () -> Unit,
    onUpscale: () -> Unit,
    isUpscaling: Boolean,
    upscaleStatusMessage: String?
) {
    val context = LocalContext.current
    var showOriginalReference by remember { mutableStateOf(false) }
    val hasOriginalRef = !image.originalReferencePath.isNullOrBlank() && File(image.originalReferencePath).exists()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (showOriginalReference) "Ảnh Gốc Tham Chiếu" else "Chi tiết Ảnh AI & Metadata",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row {
                        IconButton(onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (image.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Yêu thích",
                                tint = if (image.isFavorite) MyAiGoldDeep else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Đóng")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                val displayedFile = if (showOriginalReference && hasOriginalRef) {
                    File(image.originalReferencePath!!)
                } else {
                    File(image.imagePath)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                ) {
                    AsyncImage(
                        model = displayedFile,
                        contentDescription = image.prompt,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (hasOriginalRef) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        FilterChip(
                            selected = !showOriginalReference,
                            onClick = { showOriginalReference = false },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = !showOriginalReference),
                            label = { Text("Ảnh AI đã chỉnh sửa") }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        FilterChip(
                            selected = showOriginalReference,
                            onClick = { showOriginalReference = true },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = showOriginalReference),
                            label = { Text("So sánh Ảnh gốc") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveToDevice,
                        border = BorderStroke(1.dp, MyAiChampagneGold)
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, tint = MyAiGoldDeep, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Lưu máy")
                    }
                    OutlinedButton(
                        onClick = onUpscale,
                        enabled = !isUpscaling && image.editMode != "AI_UPSCALE_4X",
                        border = BorderStroke(1.dp, MyAiChampagneGold)
                    ) {
                        if (isUpscaling) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MyAiGoldDeep
                            )
                        } else {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MyAiGoldDeep, modifier = Modifier.size(16.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (image.editMode == "AI_UPSCALE_4X") "Đã Upscale 4×" else "AI Upscale 4×")
                    }
                    OutlinedButton(
                        onClick = onShare,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, tint = MyAiGoldDeep, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Chia sẻ")
                    }
                    OutlinedButton(
                        onClick = { onEditOrVariation(ModelTaskCapability.VARIATION) },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MyAiGoldDeep, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tạo biến thể")
                    }
                    if (image.id > 0L) {
                        OutlinedButton(
                            onClick = onOpenConversation,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = MyAiGoldDeep, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mở hội thoại")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("Prompt", image.prompt))
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = MyAiGoldDeep, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Chép Prompt")
                    }
                    if (image.id > 0L) {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Xóa ảnh", tint = MyAiErrorRed)
                        }
                    }
                }

                if (!upscaleStatusMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = upscaleStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (upscaleStatusMessage.startsWith("AI Upscale thất bại")) MyAiErrorRed else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (image.editMode != "AI_UPSCALE_4X") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Xử lý ảnh hoàn toàn trên thiết bị bằng Local Dream (Snapdragon ARM64 / Hexagon NPU). Lần đầu cần tải model khoảng 22–24 MB; ảnh lớn sẽ được thu nhỏ đầu vào để bảo vệ RAM. Ảnh kết quả được lưu riêng, không ghi đè ảnh gốc.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Metadata Kỹ thuật", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Prompt: ${image.prompt}", style = MaterialTheme.typography.bodySmall)
                        if (image.negativePrompt.isNotBlank()) {
                            Text(
                                "Negative Prompt: ${image.negativePrompt}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Model: ${image.modelName} (${image.modelId})", style = MaterialTheme.typography.labelSmall)
                        Text("Backend thực thi: ${image.backendUsed}", style = MaterialTheme.typography.labelSmall)
                        Text(
                            "Kích thước: ${image.width}×${image.height} • Steps: ${image.steps} • CFG: ${image.guidanceScale}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            "Seed: ${image.seed} • Sampler: ${image.sampler} • Thời gian: ${image.durationMs}ms",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}
