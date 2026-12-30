package com.example.ui.screens

import com.example.ui.components.MyAiRgbProgressIndicator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
import com.example.ui.theme.myAiInputContainerColor
import com.example.ui.theme.myAiAccentColor
import com.example.ui.theme.myAiAccentContentColor
import com.example.ui.theme.myAiSelectedContainerColor
import com.example.viewmodel.MainDestination
import com.example.viewmodel.MyAiViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.security.MessageDigest

import java.util.Locale

private data class ImageLoraProvenanceUi(
    val fileName: String,
    val strength: Double,
    val submissionStatus: String,
    val compatibilityStatus: String,
    val nativeTensorStatus: String,
    val applied: Boolean?,
    val fullyApplied: Boolean?,
    val appliedTensorCount: Int?,
    val compatibleTensorCount: Int?,
    val unmatchedTensorCount: Int?,
    val skippedTensorCount: Int?,
    val totalTensorCount: Int?,
    val unmatchedTensorNames: List<String>,
    val verified: Boolean
)

private data class ImageProvenanceUi(
    val loraMasterEnabled: Boolean,
    val loras: List<ImageLoraProvenanceUi>
)

internal fun isConfirmedFullLoraApplication(
    fullyApplied: Boolean?,
    applied: Boolean?,
    appliedTensorCount: Int?,
    compatibleTensorCount: Int?,
    unmatchedTensorCount: Int?,
    unmatchedTensorNames: List<String>,
    skippedTensorCount: Int?,
    totalTensorCount: Int?
): Boolean {
    val appliedCount = appliedTensorCount ?: return false
    val compatibleCount = compatibleTensorCount ?: return false
    val unmatchedCount = unmatchedTensorCount ?: return false
    val skippedCount = skippedTensorCount ?: return false
    val totalCount = totalTensorCount ?: return false
    return fullyApplied == true && applied == true &&
        appliedCount > 0 && compatibleCount > 0 &&
        appliedCount == compatibleCount && unmatchedCount == 0 && unmatchedTensorNames.isEmpty() &&
        skippedCount == 0 && totalCount == compatibleCount + skippedCount
}

private fun readImageProvenance(imagePath: String, expectedModelId: String): ImageProvenanceUi? = runCatching {
    val imageFile = File(imagePath)
    val receiptFile = File(
        imageFile.parentFile,
        imageFile.nameWithoutExtension + ".provenance.json"
    )
    if (!receiptFile.isFile || receiptFile.length() !in 1L..(2L * 1024L * 1024L)) {
        return@runCatching null
    }
    val root = JSONObject(receiptFile.readText())
    if (root.optString("model_id") != expectedModelId) return@runCatching null
    val expectedHash = root.optString("image_sha256").lowercase(Locale.ROOT)
    if (!expectedHash.matches(Regex("[a-f0-9]{64}"))) return@runCatching null
    val digest = MessageDigest.getInstance("SHA-256")
    val actualHash = imageFile.inputStream().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }
    if (!actualHash.equals(expectedHash, ignoreCase = true)) return@runCatching null
    val loraArray = root.optJSONArray("loras")
    val loras = buildList {
        if (loraArray != null) {
            for (index in 0 until loraArray.length()) {
                val entry = loraArray.optJSONObject(index) ?: continue
                val counts = entry.optJSONObject("native_tensor_counts")
                val appliedValue = entry.opt("applied")
                val fullyAppliedValue = entry.opt("fully_applied")
                add(
                    ImageLoraProvenanceUi(
                        fileName = entry.optString("file"),
                        strength = entry.optDouble("strength", 1.0),
                        submissionStatus = entry.optString("submission_status", "unknown"),
                        compatibilityStatus = entry.optString("compatibility_status", "UNKNOWN"),
                        nativeTensorStatus = entry.optString("native_tensor_status", "not_reported"),
                        applied = appliedValue as? Boolean,
                        fullyApplied = fullyAppliedValue as? Boolean,
                        appliedTensorCount = counts?.optInt("applied"),
                        compatibleTensorCount = counts?.optInt("compatible"),
                        unmatchedTensorCount = counts?.optInt("unmatched"),
                        skippedTensorCount = counts?.optInt("skipped"),
                        totalTensorCount = counts?.optInt("total"),
                        unmatchedTensorNames = entry.optJSONArray("unmatched_tensor_names")?.let { names ->
                            (0 until names.length()).mapNotNull { names.optString(it).takeIf(String::isNotBlank) }
                        }.orEmpty(),
                        verified = entry.optBoolean("verified", false)
                    )
                )
            }
        }
    }
    ImageProvenanceUi(
        loraMasterEnabled = root.optBoolean("lora_master_enabled", false),
        loras = loras
    )
}.getOrNull()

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
                    color = if (selectionMode) myAiSelectedContainerColor() else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        if (selectionMode) myAiAccentColor() else MaterialTheme.colorScheme.outline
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
                        color = myAiSelectedContainerColor(),
                        border = BorderStroke(1.dp, myAiAccentColor()),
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
                                        color = myAiAccentContentColor(),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { viewModel.exportGalleryImages(selectedImages) },
                                    enabled = selectedImages.isNotEmpty()
                                ) {
                                    Icon(Icons.Outlined.Download, contentDescription = null, tint = myAiAccentContentColor())
                                    Spacer(Modifier.width(4.dp))
                                    Text(myaiString(R.string.action_save, lang))
                                }
                                TextButton(
                                    onClick = { viewModel.shareGalleryImages(selectedImages) },
                                    enabled = selectedImages.isNotEmpty()
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, tint = myAiAccentContentColor())
                                    Spacer(Modifier.width(4.dp))
                                    Text(myaiString(R.string.action_share, lang))
                                }
                                TextButton(
                                    onClick = { confirmDelete = true },
                                    enabled = selectedImages.isNotEmpty()
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.width(4.dp))
                                    Text(myaiString(R.string.action_delete, lang), color = MaterialTheme.colorScheme.error)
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
                            tint = if (searchQuery.isNotBlank()) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                                tint = if (favoritesOnly) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurfaceVariant,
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
                            color = if (isSelected) myAiAccentColor() else MaterialTheme.colorScheme.outline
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
                                        color = if (isSelected) myAiSelectedContainerColor() else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                        border = BorderStroke(1.dp, if (isSelected) myAiAccentColor() else MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                            contentDescription = if (isSelected) "Selected" else "Not selected",
                                            tint = if (isSelected) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurface,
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
                                                if (img.isFavorite) myAiSelectedContainerColor() else MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                                RoundedCornerShape(10.dp)
                                            )
                                    ) {
                                        Icon(
                                            imageVector = if (img.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "Yêu thích",
                                            tint = if (img.isFavorite) myAiAccentContentColor() else MaterialTheme.colorScheme.onSurface,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FullScreenImageDialog(
    image: GeneratedImageEntity,
    galleryImages: List<GeneratedImageEntity>,
    onNavigateImage: (GeneratedImageEntity) -> Unit,
    onDismiss: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSaveToDevice: () -> Unit,
    onShare: () -> Unit,
    onOpenConversation: () -> Unit,
    onEditOrVariation: (ModelTaskCapability) -> Unit,
    onDelete: () -> Unit,
    selectedUpscalerModelId: String,
    onUpscale: (String) -> Unit,
    onPrepareUpscaler: (String) -> Unit,
    isUpscaling: Boolean,
    upscaleProgressPercent: Int?,
    upscaleStatusMessage: String?,
    onDismissUpscaleStatus: () -> Unit
) {
    val context = LocalContext.current
    val viewerImages = remember(galleryImages, image.id) {
        galleryImages.takeIf { list -> list.any { it.id == image.id } } ?: listOf(image)
    }
    val viewerIndex = viewerImages.indexOfFirst { it.id == image.id }.coerceAtLeast(0)
    var showOriginalReference by remember { mutableStateOf(false) }
    var showUpscaleOptions by remember { mutableStateOf(false) }
    var selectedUpscalerId by remember(image.id, selectedUpscalerModelId) {
        mutableStateOf(selectedUpscalerModelId)
    }
    LaunchedEffect(showUpscaleOptions) {
        if (showUpscaleOptions) onPrepareUpscaler(selectedUpscalerId)
    }
    var showImageInfo by remember { mutableStateOf(false) }
    var imageProvenance by remember(image.imagePath) { mutableStateOf<ImageProvenanceUi?>(null) }
    var imageProvenanceLoaded by remember(image.imagePath) { mutableStateOf(false) }
    LaunchedEffect(showImageInfo, image.imagePath, image.modelId) {
        if (showImageInfo && !imageProvenanceLoaded) {
            imageProvenance = withContext(Dispatchers.IO) {
                readImageProvenance(image.imagePath, image.modelId)
            }
            imageProvenanceLoaded = true
        }
    }
    var imageScale by remember(image.id, showOriginalReference) { mutableStateOf(1f) }
    var imageOffset by remember(image.id, showOriginalReference) { mutableStateOf(Offset.Zero) }
    val hasOriginalRef = !image.originalReferencePath.isNullOrBlank() &&
        File(image.originalReferencePath).isFile
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (imageScale * zoomChange).coerceIn(1f, 5f)
        imageScale = nextScale
        imageOffset = if (nextScale <= 1.001f) Offset.Zero else imageOffset + panChange
    }
    val displayedFile = if (showOriginalReference && hasOriginalRef) {
        File(image.originalReferencePath!!)
    } else {
        File(image.imagePath)
    }
    val createdAtLabel = remember(image.createdAt) {
        SimpleDateFormat("dd/MM/yyyy • HH:mm", Locale.getDefault()).format(Date(image.createdAt))
    }

    if (showUpscaleOptions) {
        AlertDialog(
            onDismissRequest = { showUpscaleOptions = false },
            title = { Text("AI Upscale 4×") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Chọn engine xử lý trước khi bắt đầu. Ảnh gốc vẫn được giữ nguyên; đầu ra có độ phân giải 4×.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider()
                    Text("Model upscale", style = MaterialTheme.typography.titleSmall)
                    FilterChip(
                        selected = selectedUpscalerId == "ultrasharp_v2_lite",
                        onClick = {
                            selectedUpscalerId = "ultrasharp_v2_lite"
                            onPrepareUpscaler(selectedUpscalerId)
                        },
                        label = { Text("4× UltraSharp V2 Lite") }
                    )
                    Text(
                        "Ảnh chụp · chân dung · phong cảnh · sản phẩm",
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Minimal viewer toolbar: the image opens immediately, details are optional.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Đóng", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Text(
                        text = (if (showOriginalReference) "Ảnh gốc" else "Xem ảnh") + " · ${viewerIndex + 1}/${viewerImages.size}",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { showImageInfo = !showImageInfo }) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = if (showImageInfo) "Ẩn thông tin ảnh" else "Thông tin ảnh",
                            tint = if (showImageInfo) myAiAccentColor() else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (image.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Yêu thích",
                            tint = if (image.isFavorite) myAiAccentColor() else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Immersive image canvas; pinch to zoom, drag while zoomed, double tap to reset/zoom.
                var horizontalSwipe by remember(image.id) { mutableStateOf(0f) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.background)
                        .pointerInput(image.id, imageScale, viewerImages.size, showOriginalReference) {
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { change, dragAmount ->
                                    if (imageScale <= 1.01f && !showOriginalReference && viewerImages.size > 1) {
                                        horizontalSwipe += dragAmount
                                        change.consume()
                                    }
                                },
                                onDragEnd = {
                                    if (imageScale <= 1.01f && !showOriginalReference) {
                                        val threshold = size.width * 0.16f
                                        when {
                                            horizontalSwipe <= -threshold && viewerIndex < viewerImages.lastIndex -> onNavigateImage(viewerImages[viewerIndex + 1])
                                            horizontalSwipe >= threshold && viewerIndex > 0 -> onNavigateImage(viewerImages[viewerIndex - 1])
                                        }
                                    }
                                    horizontalSwipe = 0f
                                },
                                onDragCancel = { horizontalSwipe = 0f }
                            )
                        }
                        .pointerInput(image.id, showOriginalReference) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (imageScale > 1.01f) {
                                        imageScale = 1f
                                        imageOffset = Offset.Zero
                                    } else {
                                        imageScale = 2.5f
                                    }
                                }
                            )
                        }
                        .transformable(
                            state = transformState,
                            canPan = { imageScale > 1.001f }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(
                        targetState = image.id,
                        animationSpec = tween(durationMillis = 240),
                        label = "gallery_image_transition"
                    ) { targetImageId ->
                        val transitionImage = viewerImages.firstOrNull { it.id == targetImageId } ?: image
                        val transitionFile = if (
                            showOriginalReference &&
                            !transitionImage.originalReferencePath.isNullOrBlank() &&
                            File(transitionImage.originalReferencePath).isFile
                        ) {
                            File(transitionImage.originalReferencePath)
                        } else {
                            File(transitionImage.imagePath)
                        }
                        AsyncImage(
                            model = transitionFile,
                            contentDescription = transitionImage.prompt,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = imageScale
                                    scaleY = imageScale
                                    translationX = imageOffset.x
                                    translationY = imageOffset.y
                                }
                        )
                    }
                    if (imageScale <= 1.01f && viewerImages.size > 1 && !showOriginalReference) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                        ) {
                            Text(
                                "Vuốt để chuyển ảnh  •  ${viewerIndex + 1}/${viewerImages.size}",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                    if (imageScale > 1.01f) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                        ) {
                            Text(
                                text = "Zoom ${String.format(Locale.getDefault(), "%.1f", imageScale)}× • Chạm hai lần để đặt lại",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                if (hasOriginalRef) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        FilterChip(
                            selected = !showOriginalReference,
                            onClick = { showOriginalReference = false },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = !showOriginalReference),
                            label = { Text("Ảnh AI") }
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = showOriginalReference,
                            onClick = { showOriginalReference = true },
                            colors = myAiFilterChipColors(),
                            border = myAiFilterChipBorder(selected = showOriginalReference),
                            label = { Text("Ảnh gốc") }
                        )
                    }
                }

                // Compact actions remain available without forcing a metadata page first.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onSaveToDevice) {
                        Icon(Icons.Outlined.Download, contentDescription = null, tint = myAiAccentColor())
                        Spacer(Modifier.width(4.dp))
                        Text("Lưu ảnh", color = MaterialTheme.colorScheme.onSurface)
                    }
                    TextButton(onClick = { showUpscaleOptions = true }, enabled = !isUpscaling && !image.editMode.startsWith("AI_UPSCALE_")) {
                        if (isUpscaling) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = myAiAccentColor())
                        } else {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = myAiAccentColor())
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(if (image.editMode.startsWith("AI_UPSCALE_")) "Đã upscale" else "Upscale", color = MaterialTheme.colorScheme.onSurface)
                    }
                    TextButton(onClick = onShare) {
                        Icon(Icons.Outlined.Share, contentDescription = null, tint = myAiAccentColor())
                        Spacer(Modifier.width(4.dp))
                        Text("Chia sẻ", color = MaterialTheme.colorScheme.onSurface)
                    }
                    TextButton(onClick = { onEditOrVariation(ModelTaskCapability.VARIATION) }) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = myAiAccentColor())
                        Spacer(Modifier.width(4.dp))
                        Text("Biến thể", color = MaterialTheme.colorScheme.onSurface)
                    }
                    if (image.id > 0L) {
                        TextButton(onClick = onOpenConversation) {
                            Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = myAiAccentColor())
                            Spacer(Modifier.width(4.dp))
                            Text("Hội thoại", color = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Xóa ảnh", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Prompt", image.prompt))
                        }
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = myAiAccentColor())
                        Spacer(Modifier.width(4.dp))
                        Text("Chép prompt", color = MaterialTheme.colorScheme.onSurface)
                    }
                }

                if (isUpscaling) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = upscaleProgressPercent?.let { "Đang xử lý các tile AI · $it%" }
                                ?: (upscaleStatusMessage ?: "Đang khởi tạo model upscale…"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall
                        )
                        MyAiRgbProgressIndicator(
                            progress = upscaleProgressPercent?.div(100f),
                            modifier = Modifier.fillMaxWidth(),
                            height = 8.dp
                        )
                    }
                }

                if (!upscaleStatusMessage.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = upscaleStatusMessage,
                            color = if (upscaleStatusMessage.startsWith("AI Upscale thất bại")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissUpscaleStatus, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Đóng thông báo", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }

                if (showImageInfo) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, myAiAccentColor().copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text("Thông tin ảnh", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            ImageInfoLine("Tạo bởi", "MyAI • ${image.modelName}")
                            ImageInfoLine("Model ID", image.modelId)
                            ImageInfoLine("Backend", image.backendUsed)
                            ImageInfoLine("Ngày tạo", createdAtLabel)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Text("Prompt đã sử dụng", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text(image.prompt, style = MaterialTheme.typography.bodySmall)
                            if (image.negativePrompt.isNotBlank()) {
                                Text("Negative prompt", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                Text(image.negativePrompt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Text("Thiết lập tạo ảnh", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            ImageInfoLine("Kích thước", "${image.width} × ${image.height} px")
                            ImageInfoLine("Steps", image.steps.toString())
                            ImageInfoLine("CFG", image.guidanceScale.toString())
                            ImageInfoLine("Sampler", image.sampler)
                            ImageInfoLine("Seed", image.seed.toString())
                            ImageInfoLine("Chế độ", image.editMode)
                            ImageInfoLine("Thời gian xử lý", "${image.durationMs} ms")
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Text("LoRA của ảnh này", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            when {
                                !imageProvenanceLoaded -> Text(
                                    "Đang đọc phiếu LoRA…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                imageProvenance == null -> Text(
                                    "Ảnh cũ hoặc không có phiếu provenance; không thể khôi phục chính xác LoRA đã dùng.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                imageProvenance!!.loras.isEmpty() -> Text(
                                    "Không có adapter LoRA nào được gửi cho lần tạo ảnh này.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                else -> {
                                    ImageInfoLine(
                                        "Công tắc LoRA tổng",
                                        if (imageProvenance!!.loraMasterEnabled) "Bật" else "Tắt"
                                    )
                                    imageProvenance!!.loras.forEach { lora ->
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                lora.fileName,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            ImageInfoLine(
                                                "File LoRA gửi tới backend",
                                                if (lora.submissionStatus == "sent_to_backend") "Đã gửi" else lora.submissionStatus
                                            )
                                            LoraStrengthIndicator(lora.strength)
                                            ImageInfoLine("Đánh giá model card", lora.compatibilityStatus)
                                            ImageInfoLine("Native tensor status", lora.nativeTensorStatus)
                                            LoraApplicationSummary(lora)
                                            ImageInfoLine(
                                                "Ảnh có khác biệt nhìn thấy được?",
                                                if (lora.verified) "Đã có kiểm chứng A/B" else "Chưa đo — chưa có ảnh đối chứng"
                                            )
                                        }
                                    }
                                    Text(
                                        "Tensor được áp dụng không đồng nghĩa chất lượng giải phẫu hoặc hiệu quả hình ảnh đã được xác nhận.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Prompt", image.prompt))
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sao chép prompt")
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { showImageInfo = false }) { Text("Đóng") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoraApplicationSummary(lora: ImageLoraProvenanceUi) {
    val applied = lora.appliedTensorCount
    val compatible = lora.compatibleTensorCount
    val total = lora.totalTensorCount
    val skipped = lora.skippedTensorCount ?: 0
    val unmatched = lora.unmatchedTensorCount
        ?: if (applied != null && compatible != null) (compatible - applied).coerceAtLeast(0) else null
    val hasNativeCounts = applied != null && compatible != null && total != null && total > 0
    val confirmedFull = isConfirmedFullLoraApplication(
        fullyApplied = lora.fullyApplied,
        applied = lora.applied,
        appliedTensorCount = applied,
        compatibleTensorCount = compatible,
        unmatchedTensorCount = unmatched,
        unmatchedTensorNames = lora.unmatchedTensorNames,
        skippedTensorCount = lora.skippedTensorCount,
        totalTensorCount = total
    )

    val statusLabel = when {
        !hasNativeCounts -> "ĐÃ GỬI FILE — CHƯA CÓ XÁC NHẬN NATIVE"
        applied == 0 -> "NATIVE CHƯA GHÉP ĐƯỢC TENSOR"
        confirmedFull -> "NATIVE GHÉP ĐỦ TENSOR TƯƠNG THÍCH"
        else -> "NATIVE CHỈ GHÉP ĐƯỢC MỘT PHẦN / CÓ KHÓA CHƯA KHỚP"
    }
    val statusColor = when {
        confirmedFull -> MaterialTheme.colorScheme.primaryContainer
        !hasNativeCounts || applied == 0 -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.tertiaryContainer
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(color = statusColor, shape = RoundedCornerShape(8.dp)) {
            Text(
                statusLabel,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (hasNativeCounts) {
            val totalCount = total!!.coerceAtLeast(0)
            val appliedCount = applied!!.coerceAtLeast(0)
            val compatibleCount = compatible!!.coerceAtLeast(0)
            val overallPercent = if (totalCount > 0) appliedCount * 100.0 / totalCount else 0.0
            val compatiblePercent = if (compatibleCount > 0) appliedCount * 100.0 / compatibleCount else 0.0
            val unmatchedCount = unmatched ?: 0

            Text(
                "Đã ghép vào graph native: $appliedCount / $totalCount tensor nguồn " +
                    "(${String.format(Locale.US, "%.1f", overallPercent)}% tổng số tensor).",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(9.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (totalCount > 0) (appliedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f)
                        .height(9.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            ImageInfoLine(
                "Trong nhóm tensor tương thích",
                "$appliedCount / $compatibleCount (${String.format(Locale.US, "%.1f", compatiblePercent)}%)"
            )
            ImageInfoLine("Tensor tương thích nhưng chưa ghép", unmatchedCount.toString())
            ImageInfoLine("Tensor bị loại do không tương thích", "$skipped / $totalCount")
            if (lora.unmatchedTensorNames.isNotEmpty()) {
                Text(
                    "Ví dụ tên tensor chưa khớp: " + lora.unmatchedTensorNames.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Text(
                "MyAI đã gửi file LoRA tới backend, nhưng chưa đọc được bộ đếm tensor native. " +
                    "Không thể kết luận LoRA đã được ghép vào model chỉ từ việc gửi file.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            "Tỷ lệ trên là độ phủ tensor native, không phải phần trăm hình ảnh thay đổi hay điểm chất lượng ảnh.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LoraStrengthIndicator(strength: Double) {
    // The repository/runtime accepts strength in the 0.0..2.0 range.
    // This bar visualizes the configured multiplier only, never a measured image-effect percentage.
    val boundedStrength = strength.coerceIn(0.0, 2.0)
    val scaleFraction = (boundedStrength / 2.0).toFloat()

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Cường độ LoRA đã đặt",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                String.format(Locale.US, "%.2f× / 2.00×", boundedStrength),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(scaleFraction)
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Text(
            "Thanh biểu thị hệ số strength (thang 0–2), không phải % thay đổi của hình ảnh.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun ImageInfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
    }
}
