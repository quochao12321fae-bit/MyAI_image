package com.example.datalocal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

data class ReferenceImageAttachment(
    val internalPath: String,
    val originalName: String,
    val width: Int,
    val height: Int,
    val fileSizeKb: Long,
    val aspectRatioLabel: String
)

data class RetrievedMemoryRagContext(
    val matchedFacts: List<MemoryFactEntity>,
    val matchedSummaries: List<ConversationSummaryEntity>,
    val formattedContextForPrompt: String
)

/**
 * Giao diện truy xuất ngữ cảnh bộ nhớ (RAG / Semantic Retrieval Interface).
 * Hỗ trợ tìm kiếm từ khóa + độ quan trọng + phạm vi (PERSONAL/PROJECT) ngay lập tức
 * và sẵn sàng mở rộng sang embedding vector cục bộ khi cài đặt Local LLM/Embedding runtime.
 * Lưu ý: Lưu/truy xuất bộ nhớ dùng cơ chế RAG, KHÔNG tự huấn luyện lại trọng số model.
 */
interface MemoryRetrievalProvider {
    suspend fun retrieveRelevantContext(
        queryOrPrompt: String,
        activeProjectName: String = "Mặc định",
        maxFacts: Int = 5
    ): RetrievedMemoryRagContext
}

class WorkspaceRepository(
    private val context: Context,
    private val dao: MyAiDao,
    private val preferencesManager: AppPreferencesManager? = null
) : MemoryRetrievalProvider {
    val workspaceImagesDir: File = File(context.filesDir, "workspace_images").apply {
        if (!exists()) mkdirs()
    }
    val workspaceThumbsDir: File = File(context.filesDir, "workspace_thumbnails").apply {
        if (!exists()) mkdirs()
    }
    val referenceUploadsDir: File = File(context.filesDir, "reference_uploads").apply {
        if (!exists()) mkdirs()
    }
    val exportsDir: File = File(context.filesDir, "exports").apply {
        if (!exists()) mkdirs()
    }

    val conversationsFlow: Flow<List<ConversationEntity>> = dao.observeConversations()
    val galleryImagesFlow: Flow<List<GeneratedImageEntity>> = dao.observeAllGeneratedImages()
    val installedModelsFlow: Flow<List<InstalledModelEntity>> = dao.observeInstalledModels()
    val workspaceRulesFlow: Flow<List<WorkspaceContextRuleEntity>> = dao.observeWorkspaceRules()
    val researchRecordsFlow: Flow<List<ResearchRecordEntity>> = dao.observeResearchRecords()
    val generationExperiencesFlow: Flow<List<ImageGenerationExperienceEntity>> = dao.observeAllExperiences()
    val memoryFactsFlow: Flow<List<MemoryFactEntity>> = dao.observeAllMemoryFacts()
    val conversationSummariesFlow: Flow<List<ConversationSummaryEntity>> = dao.observeConversationSummaries()

    fun observeMessages(conversationId: Long): Flow<List<ChatMessageEntity>> =
        dao.observeMessagesForConversation(conversationId)

    suspend fun createOrGetInitialConversation(defaultModelId: String): ConversationEntity = withContext(Dispatchers.IO) {
        val id = dao.insertConversation(
            ConversationEntity(
                title = "Phiên sáng tạo mới",
                projectName = "Workspace Chung",
                lastActiveModelId = defaultModelId
            )
        )
        dao.getConversationById(id) ?: ConversationEntity(
            id = id,
            title = "Phiên sáng tạo mới",
            projectName = "Workspace Chung",
            lastActiveModelId = defaultModelId
        )
    }

    suspend fun createNewConversation(title: String, projectName: String, activeModelId: String): Long =
        withContext(Dispatchers.IO) {
            dao.insertConversation(
                ConversationEntity(
                    title = title,
                    projectName = projectName,
                    lastActiveModelId = activeModelId
                )
            )
        }

    suspend fun updateConversationModel(conversationId: Long, newModelId: String, updatedTitle: String? = null) =
        withContext(Dispatchers.IO) {
            val existing = dao.getConversationById(conversationId) ?: return@withContext
            dao.updateConversation(
                existing.copy(
                    title = updatedTitle ?: existing.title,
                    lastActiveModelId = newModelId,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

    /** Records an outgoing message immediately, independently of image generation success. */
    suspend fun recordSubmittedPrompt(
        conversationId: Long,
        prompt: String,
        referencePaths: List<String>,
        modelId: String,
        modelName: String
    ): Long = withContext(Dispatchers.IO) {
        val id = dao.insertMessage(
            ChatMessageEntity(
                conversationId = conversationId,
                isUser = true,
                promptText = prompt,
                referenceImagePathsCsv = referencePaths.joinToString("|"),
                modelId = modelId,
                modelDisplayName = modelName,
                backendUsed = "pending"
            )
        )
        val conv = dao.getConversationById(conversationId)
        if (conv != null) {
            dao.updateConversation(
                conv.copy(
                    title = if (conv.title == "Phiên sáng tạo mới") prompt.take(36) else conv.title,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        id
    }

    /** Persists an AI-upscaled derivative in Gallery without overwriting the source image. */
    suspend fun recordUpscaledGalleryImage(
        source: GeneratedImageEntity,
        imageFile: File,
        thumbnailFile: File,
        width: Int,
        height: Int,
        durationMs: Long,
        backendUsed: String,
        upscalerId: String = "ultrasharp_v2_lite",
        upscalerName: String = "4x UltraSharp V2 Lite",
        outputScale: Int = 4
    ): GeneratedImageEntity = withContext(Dispatchers.IO) {
        require(outputScale == 4) { "AI Upscale chỉ lưu đầu ra AI native 4×." }
        require(imageFile.isFile && imageFile.length() > 0L) { "Tệp ảnh upscale không hợp lệ." }
        require(thumbnailFile.isFile && thumbnailFile.length() > 0L) { "Tệp thumbnail upscale không hợp lệ." }
        val derivative = source.copy(
            id = 0L,
            prompt = source.prompt,
            imagePath = imageFile.absolutePath,
            thumbnailPath = thumbnailFile.absolutePath,
            originalReferencePath = source.imagePath,
            modelId = "localdream_upscaler_${outputScale}x_$upscalerId",
            modelName = "$upscalerName · ${outputScale}× output",
            backendUsed = backendUsed,
            width = width,
            height = height,
            steps = 0,
            guidanceScale = 0f,
            sampler = "AI native 4×",
            editMode = "AI_UPSCALE_${outputScale}X",
            durationMs = durationMs,
            createdAt = System.currentTimeMillis()
        )
        val id = dao.insertGeneratedImage(derivative)
        derivative.copy(id = id)
    }

    suspend fun recordChatTurnAndGalleryImage(
        conversationId: Long,
        userPrompt: String,
        revisedPrompt: String?,
        negativePrompt: String,
        referencePaths: List<String>,
        generatedImageFile: File,
        thumbnailFile: File,
        modelId: String,
        modelName: String,
        backendUsed: String,
        width: Int,
        height: Int,
        steps: Int,
        guidanceScale: Float,
        seed: Long,
        sampler: String,
        editMode: String,
        editStrength: Float,
        durationMs: Long,
        projectName: String,
        researchSourcesSummary: String?,
        submittedUserMessageId: Long? = null
    ): GeneratedImageEntity = withContext(Dispatchers.IO) {
        val refCsv = referencePaths.joinToString("|")

        // 1. Insert user message only for legacy callers; new chat saves at submit time.
        if (submittedUserMessageId == null) dao.insertMessage(
            ChatMessageEntity(
                conversationId = conversationId,
                isUser = true,
                promptText = userPrompt,
                revisedPromptText = revisedPrompt,
                negativePrompt = negativePrompt,
                referenceImagePathsCsv = refCsv,
                modelId = modelId,
                modelDisplayName = modelName,
                backendUsed = backendUsed,
                width = width,
                height = height,
                steps = steps,
                guidanceScale = guidanceScale,
                seed = seed,
                sampler = sampler,
                editMode = editMode,
                editStrength = editStrength,
                researchSourcesSummary = researchSourcesSummary
            )
        )

        // 2. Insert generated image into Gallery table
        val galleryEntity = GeneratedImageEntity(
            conversationId = conversationId,
            prompt = revisedPrompt ?: userPrompt,
            negativePrompt = negativePrompt,
            imagePath = generatedImageFile.absolutePath,
            thumbnailPath = thumbnailFile.absolutePath,
            originalReferencePath = referencePaths.firstOrNull(),
            modelId = modelId,
            modelName = modelName,
            backendUsed = backendUsed,
            width = width,
            height = height,
            steps = steps,
            guidanceScale = guidanceScale,
            seed = seed,
            sampler = sampler,
            editMode = editMode,
            projectName = projectName,
            isFavorite = false,
            durationMs = durationMs
        )
        val imageId = dao.insertGeneratedImage(galleryEntity)

        // 3. Insert assistant response message linked to the generated image
        dao.insertMessage(
            ChatMessageEntity(
                conversationId = conversationId,
                isUser = false,
                promptText = revisedPrompt ?: userPrompt,
                revisedPromptText = revisedPrompt,
                negativePrompt = negativePrompt,
                referenceImagePathsCsv = refCsv,
                generatedImageId = imageId,
                generatedImagePath = generatedImageFile.absolutePath,
                thumbnailPath = thumbnailFile.absolutePath,
                modelId = modelId,
                modelDisplayName = modelName,
                backendUsed = backendUsed,
                width = width,
                height = height,
                steps = steps,
                guidanceScale = guidanceScale,
                seed = seed,
                sampler = sampler,
                editMode = editMode,
                editStrength = editStrength,
                durationMs = durationMs,
                researchSourcesSummary = researchSourcesSummary
            )
        )

        // Update conversation title if it's still default
        val conv = dao.getConversationById(conversationId)
        if (conv != null) {
            val newTitle = if (conv.title == "Phiên sáng tạo mới" && userPrompt.isNotBlank()) {
                userPrompt.take(36)
            } else {
                conv.title
            }
            dao.updateConversation(
                conv.copy(
                    title = newTitle,
                    lastActiveModelId = modelId,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

        galleryEntity.copy(id = imageId)
    }

    /**
     * Copies & downscales oversized user reference images safely before inference
     * to prevent OutOfMemoryError while preserving original images separate from edits.
     */
    suspend fun importAndPrepareReferenceImage(
        uri: Uri,
        cropAspectRatio: Pair<Int, Int>? = null
    ): Result<ReferenceImageAttachment> = withContext(Dispatchers.IO) {
        var decoded: Bitmap? = null
        var outputFile: File? = null
        try {
            val resolver = context.contentResolver
            val maxDim = 2048

            // ImageDecoder supports modern gallery formats (including HEIF/HEIC and
            // platform-supported AVIF) and content:// providers more reliably than
            // BitmapFactory. Decode directly to a bounded software bitmap.
            decoded = try {
                val source = ImageDecoder.createSource(resolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = true
                    val sourceWidth = info.size.width.coerceAtLeast(1)
                    val sourceHeight = info.size.height.coerceAtLeast(1)
                    val scale = minOf(
                        1f,
                        maxDim.toFloat() / maxOf(sourceWidth, sourceHeight).toFloat()
                    )
                    decoder.setTargetSize(
                        (sourceWidth * scale).toInt().coerceAtLeast(1),
                        (sourceHeight * scale).toInt().coerceAtLeast(1)
                    )
                }
            } catch (modernDecodeError: Exception) {
                // Compatibility fallback for providers/formats ImageDecoder cannot read.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, bounds)
                } ?: throw IllegalArgumentException(
                    "Không thể mở ảnh đã chọn. Hãy thử chọn ảnh bằng mục 'Duyệt tệp ảnh'.",
                    modernDecodeError
                )
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IllegalArgumentException(
                        "Không đọc được định dạng ảnh này. Hãy chọn JPG, PNG hoặc WebP.",
                        modernDecodeError
                    )
                }
                var sampleSize = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maxDim) {
                    sampleSize *= 2
                }
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bitmap = resolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, options)
                } ?: throw IllegalArgumentException(
                    "Không giải mã được ảnh đã chọn.",
                    modernDecodeError
                )
                val orientation = runCatching {
                    resolver.openInputStream(uri)?.use { input ->
                        ExifInterface(input).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    } ?: ExifInterface.ORIENTATION_NORMAL
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                applyExifOrientation(bitmap, orientation)
            }

            var working = decoded ?: throw IllegalArgumentException("Không giải mã được ảnh đã chọn.")

            // Apply optional aspect-ratio center crop without touching the source file.
            if (cropAspectRatio != null && cropAspectRatio.first > 0 && cropAspectRatio.second > 0) {
                val targetRatio = cropAspectRatio.first.toFloat() / cropAspectRatio.second.toFloat()
                val currentRatio = working.width.toFloat() / working.height.toFloat()
                if (kotlin.math.abs(targetRatio - currentRatio) > 0.04f) {
                    val cropW: Int
                    val cropH: Int
                    if (currentRatio > targetRatio) {
                        cropH = working.height
                        cropW = (cropH * targetRatio).toInt().coerceAtLeast(1)
                    } else {
                        cropW = working.width
                        cropH = (cropW / targetRatio).toInt().coerceAtLeast(1)
                    }
                    val startX = ((working.width - cropW) / 2).coerceAtLeast(0)
                    val startY = ((working.height - cropH) / 2).coerceAtLeast(0)
                    val cropped = Bitmap.createBitmap(
                        working,
                        startX,
                        startY,
                        min(cropW, working.width - startX),
                        min(cropH, working.height - startY)
                    )
                    if (cropped !== working) {
                        working.recycle()
                        working = cropped
                        decoded = working
                    }
                }
            }

            // Keep the final working copy bounded even after EXIF rotation/cropping.
            val decodedMaxEdge = max(working.width, working.height)
            if (decodedMaxEdge > maxDim) {
                val scale = maxDim.toFloat() / decodedMaxEdge.toFloat()
                val resized = Bitmap.createScaledBitmap(
                    working,
                    (working.width * scale + 0.5f).toInt().coerceAtLeast(1),
                    (working.height * scale + 0.5f).toInt().coerceAtLeast(1),
                    true
                )
                if (resized !== working) {
                    working.recycle()
                    working = resized
                    decoded = working
                }
            }

            val targetFile = File(referenceUploadsDir, "ref_${java.util.UUID.randomUUID()}.png")
            outputFile = targetFile
            val finalW = working.width
            val finalH = working.height
            FileOutputStream(targetFile).use { stream ->
                check(working.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    "Không thể ghi ảnh đã nhập vào bộ nhớ MyAI."
                }
                stream.fd.sync()
            }
            check(targetFile.length() > 0L) { "Ảnh đã nhập bị rỗng." }

            val gcd = gcd(finalW, finalH).coerceAtLeast(1)
            val ratioStr = "${finalW / gcd}:${finalH / gcd}"
            val displayName = runCatching {
                resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: targetFile.name

            Result.success(
                ReferenceImageAttachment(
                    internalPath = targetFile.absolutePath,
                    originalName = displayName,
                    width = finalW,
                    height = finalH,
                    fileSizeKb = (targetFile.length() / 1024L).coerceAtLeast(1L),
                    aspectRatioLabel = ratioStr
                )
            )
        } catch (error: Exception) {
            outputFile?.takeIf { it.exists() }?.delete()
            Result.failure(error)
        } finally {
            decoded?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    suspend fun toggleFavoriteImage(imageId: Long, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        dao.setImageFavorite(imageId, isFavorite)
    }

    /** Only delete files owned by this app; never unlink arbitrary paths held in a database row. */
    private fun deleteManagedFile(path: String, managedDir: File) {
        val root = managedDir.canonicalFile
        val target = File(path).canonicalFile
        if (target.parentFile == root && target.isFile) {
            if (!target.delete()) throw java.io.IOException("Cannot delete managed file: ${target.name}")
        }
    }

    suspend fun deleteGalleryImageSafely(image: GeneratedImageEntity) = withContext(Dispatchers.IO) {
        // Do not delete a shared gallery photo, a reference upload, or another app's file.
        // Remove the private inference receipt alongside its PNG to avoid orphaned prompts.
        val imageFile = File(image.imagePath)
        val sidecar = File(imageFile.parentFile, imageFile.name.removeSuffix(".png") + ".provenance.json")
        deleteManagedFile(image.imagePath, workspaceImagesDir)
        deleteManagedFile(sidecar.absolutePath, workspaceImagesDir)
        deleteManagedFile(image.thumbnailPath, workspaceThumbsDir)
        dao.deleteGeneratedImageById(image.id)
    }

    suspend fun renameConversation(conversationId: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val title = newTitle.trim().take(100)
        require(title.isNotEmpty()) { "Conversation title cannot be empty" }
        val previous = dao.getConversationById(conversationId) ?: return@withContext
        dao.updateConversation(previous.copy(title = title, updatedAt = System.currentTimeMillis()))
    }

    /**
     * Deletes only the conversation, its chat-message rows and its summary.
     * Generated images are independent Gallery records and their files are deliberately
     * preserved. Gallery images can only be removed through deleteGalleryImageSafely().
     */
    suspend fun deleteConversationSafely(conversationId: Long) = withContext(Dispatchers.IO) {
        dao.deleteMessagesForConversation(conversationId)
        dao.deleteConversationSummary(conversationId)
        dao.deleteConversationById(conversationId)
    }

    suspend fun clearAllWorkspaceMemory() = withContext(Dispatchers.IO) {
        dao.deleteAllMessages()
        dao.deleteAllConversations()
        dao.deleteAllGeneratedImages()
        dao.deleteAllWorkspaceRules()
        dao.deleteAllResearchRecords()
        dao.deleteAllMemoryFacts()
        dao.deleteAllConversationSummaries()
        dao.deleteAllExperiences()
        workspaceImagesDir.listFiles()?.forEach { it.delete() }
        workspaceThumbsDir.listFiles()?.forEach { it.delete() }
        referenceUploadsDir.listFiles()?.forEach { it.delete() }
    }

    // =========================================================================
    // Persistent AI Memory (RAG Foundation) — Facts, Summaries, Search & Dedup
    // =========================================================================

    fun normalizeMemoryDedupeKey(rawFactText: String, scope: String, projectName: String): String {
        val normalizedText = rawFactText
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val scopeKey = if (scope == MemoryScope.PROJECT.name) "PROJECT:${projectName.lowercase().trim()}" else "PERSONAL"
        return "$scopeKey|$normalizedText"
    }

    /**
     * Thêm hoặc hợp nhất (deduplicate) một sự kiện bộ nhớ mới.
     * Nếu đã tồn tại cùng `normalizedDedupeKey`, nâng điểm quan trọng và cập nhật thời gian thay vì tạo bản ghi trùng lặp.
     */
    suspend fun addOrUpdateMemoryFact(
        factText: String,
        category: String = "Sở thích",
        scope: MemoryScope = MemoryScope.PERSONAL,
        projectName: String = "Mặc định",
        importanceScore: Int = 3,
        sourceConversationId: Long? = null,
        sourceMessageId: Long? = null,
        sourceReferenceLabel: String = "Người dùng nhập",
        ttlDays: Int? = null
    ): MemoryFactEntity = withContext(Dispatchers.IO) {
        val cleanText = factText.trim()
        require(cleanText.isNotEmpty()) { "Nội dung ghi nhớ không được để trống." }

        val now = System.currentTimeMillis()
        val dedupeKey = normalizeMemoryDedupeKey(cleanText, scope.name, projectName)
        val expiresAt = ttlDays?.takeIf { it > 0 }?.let { now + it * 86_400_000L }

        val existing = dao.getMemoryFactByDedupeKey(dedupeKey)
        if (existing != null) {
            val merged = existing.copy(
                factText = cleanText,
                category = category,
                importanceScore = max(existing.importanceScore, importanceScore).coerceIn(1, 5),
                isForgotten = false,
                expiresAt = expiresAt ?: existing.expiresAt,
                sourceConversationId = sourceConversationId ?: existing.sourceConversationId,
                sourceMessageId = sourceMessageId ?: existing.sourceMessageId,
                sourceReferenceLabel = sourceReferenceLabel,
                updatedAt = now
            )
            dao.updateMemoryFact(merged)
            return@withContext merged
        }

        val entity = MemoryFactEntity(
            factText = cleanText,
            normalizedDedupeKey = dedupeKey,
            category = category,
            scope = scope.name,
            projectName = projectName,
            importanceScore = importanceScore.coerceIn(1, 5),
            sourceConversationId = sourceConversationId,
            sourceMessageId = sourceMessageId,
            sourceReferenceLabel = sourceReferenceLabel,
            isForgotten = false,
            expiresAt = expiresAt,
            createdAt = now,
            updatedAt = now
        )
        val id = dao.insertMemoryFact(entity)
        entity.copy(id = id)
    }

    suspend fun editMemoryFact(
        factId: Long,
        updatedText: String,
        updatedCategory: String,
        updatedScope: MemoryScope,
        updatedProjectName: String,
        updatedImportance: Int
    ) = withContext(Dispatchers.IO) {
        val existing = dao.getMemoryFactById(factId) ?: return@withContext
        val clean = updatedText.trim()
        if (clean.isEmpty()) return@withContext
        val newDedupeKey = normalizeMemoryDedupeKey(clean, updatedScope.name, updatedProjectName)
        dao.updateMemoryFact(
            existing.copy(
                factText = clean,
                normalizedDedupeKey = newDedupeKey,
                category = updatedCategory,
                scope = updatedScope.name,
                projectName = updatedProjectName,
                importanceScore = updatedImportance.coerceIn(1, 5),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun setMemoryFactForgotten(factId: Long, forgotten: Boolean) = withContext(Dispatchers.IO) {
        dao.setMemoryFactForgotten(factId, forgotten)
    }

    suspend fun deleteMemoryFact(factId: Long) = withContext(Dispatchers.IO) {
        dao.deleteMemoryFactById(factId)
    }

    suspend fun purgeExpiredMemoryFacts(): Int = withContext(Dispatchers.IO) {
        dao.purgeExpiredMemoryFacts(System.currentTimeMillis())
    }

    suspend fun searchMemoryFacts(query: String): List<MemoryFactEntity> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) {
            dao.getActiveMemoryFactsSync()
        } else {
            dao.searchMemoryFactsSync(q)
        }
    }

    suspend fun searchChatHistoryMessages(query: String, limit: Int = 50): List<ChatMessageEntity> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty()) emptyList() else dao.searchChatMessagesSync(q, limit)
        }

    suspend fun saveOrUpdateConversationSummary(
        conversationId: Long,
        summaryText: String,
        extractedKeywords: List<String> = emptyList(),
        messageCount: Int = 0,
        originType: String = "EXTRACTIVE_RULE_BASED_FALLBACK"
    ): ConversationSummaryEntity = withContext(Dispatchers.IO) {
        val entity = ConversationSummaryEntity(
            conversationId = conversationId,
            summaryText = summaryText.trim(),
            extractedKeywordsCsv = extractedKeywords.joinToString(", "),
            messageCountAtSummary = messageCount,
            originType = originType,
            updatedAt = System.currentTimeMillis()
        )
        dao.upsertConversationSummary(entity)
        entity
    }

    override suspend fun retrieveRelevantContext(
        queryOrPrompt: String,
        activeProjectName: String,
        maxFacts: Int
    ): RetrievedMemoryRagContext = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.purgeExpiredMemoryFacts(now)
        val activeFacts = dao.getActiveMemoryFactsSync(now).filter { fact ->
            fact.scope == MemoryScope.PERSONAL.name ||
                (fact.scope == MemoryScope.PROJECT.name && fact.projectName.equals(activeProjectName, ignoreCase = true))
        }

        val queryTokens = queryOrPrompt
            .lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .toSet()

        val scoredFacts = activeFacts
            .map { fact ->
                val textLower = "${fact.factText} ${fact.category}".lowercase()
                val tokenHits = queryTokens.count { token -> textLower.contains(token) }
                val score = (tokenHits * 10) + (fact.importanceScore * 2)
                fact to score
            }
            .sortedWith(compareByDescending<Pair<MemoryFactEntity, Int>> { it.second }.thenByDescending { it.first.updatedAt })
            .take(maxFacts.coerceAtLeast(1))
            .map { it.first }

        val formatted = scoredFacts.joinToString("; ") { it.factText }
        RetrievedMemoryRagContext(
            matchedFacts = scoredFacts,
            matchedSummaries = emptyList(),
            formattedContextForPrompt = formatted
        )
    }

    suspend fun addWorkspaceRule(title: String, promptAddition: String, negativeAddition: String, category: String) =
        withContext(Dispatchers.IO) {
            dao.insertWorkspaceRule(
                WorkspaceContextRuleEntity(
                    title = title,
                    promptAddition = promptAddition,
                    negativeAddition = negativeAddition,
                    category = category,
                    isActiveInWorkspace = true
                )
            )
        }

    suspend fun toggleWorkspaceRule(ruleId: Long, active: Boolean) = withContext(Dispatchers.IO) {
        dao.setWorkspaceRuleActive(ruleId, active)
    }

    suspend fun deleteWorkspaceRule(ruleId: Long) = withContext(Dispatchers.IO) {
        dao.deleteWorkspaceRule(ruleId)
    }

    suspend fun seedDefaultWorkspaceRulesIfEmpty() = withContext(Dispatchers.IO) {
        val current = dao.getActiveWorkspaceRulesSync()
        if (current.isEmpty()) {
            dao.insertWorkspaceRule(
                WorkspaceContextRuleEntity(
                    title = "Nhiếp ảnh Studio 85mm f/1.4",
                    promptAddition = "shot on 85mm f/1.4 prime lens, natural skin texture, volumetric studio key lighting, crisp catchlights, high dynamic range",
                    negativeAddition = "overexposed, plastic skin, blurry, deformed hands, watermark",
                    category = "Phong cách",
                    isActiveInWorkspace = false
                )
            )
            dao.insertWorkspaceRule(
                WorkspaceContextRuleEntity(
                    title = "Bố cục Điện ảnh Tối giản",
                    promptAddition = "cinematic composition, balanced negative space, subtle film grain, natural shadows",
                    negativeAddition = "cluttered background, oversaturated neon, low resolution",
                    category = "Quy tắc ngữ cảnh",
                    isActiveInWorkspace = false
                )
            )
        }
    }

    suspend fun exportWorkspaceMetadataBackup(): Result<File> = withContext(Dispatchers.IO) {
        try {
            val images = dao.getAllGeneratedImagesSync()
            val rules = dao.getActiveWorkspaceRulesSync()
            val facts = dao.getActiveMemoryFactsSync()
            val experiences = dao.getAllExperiencesSync()
            val root = JSONObject().apply {
                put("app", "My AI Local Workspace Backup")
                put("schemaVersion", 3)
                put("exportedAt", System.currentTimeMillis())
                put("imageCount", images.size)
                val imgArray = JSONArray()
                images.forEach { img ->
                    imgArray.put(
                        JSONObject().apply {
                            put("prompt", img.prompt)
                            put("negativePrompt", img.negativePrompt)
                            put("modelId", img.modelId)
                            put("modelName", img.modelName)
                            put("seed", img.seed)
                            put("width", img.width)
                            put("height", img.height)
                            put("steps", img.steps)
                            put("guidanceScale", img.guidanceScale)
                            put("sampler", img.sampler)
                            put("createdAt", img.createdAt)
                        }
                    )
                }
                put("images", imgArray)
                val rulesArray = JSONArray()
                rules.forEach { rule ->
                    rulesArray.put(
                        JSONObject().apply {
                            put("title", rule.title)
                            put("promptAddition", rule.promptAddition)
                            put("negativeAddition", rule.negativeAddition)
                            put("category", rule.category)
                        }
                    )
                }
                put("workspaceRules", rulesArray)
                val factsArray = JSONArray()
                facts.forEach { fact ->
                    factsArray.put(
                        JSONObject().apply {
                            put("factText", fact.factText)
                            put("category", fact.category)
                            put("scope", fact.scope)
                            put("projectName", fact.projectName)
                            put("importanceScore", fact.importanceScore)
                            put("sourceReferenceLabel", fact.sourceReferenceLabel)
                            put("createdAt", fact.createdAt)
                        }
                    )
                }
                put("memoryFacts", factsArray)
                val expArray = JSONArray()
                experiences.forEach { exp ->
                    expArray.put(
                        JSONObject().apply {
                            put("id", exp.id)
                            put("createdAt", exp.createdAt)
                            put("taskType", exp.taskType)
                            put("modelId", exp.modelId)
                            put("backendUsed", exp.backendUsed)
                            put("normalizedRequestSummary", exp.normalizedRequestSummary)
                            put("finalPrompt", exp.finalPrompt)
                            put("negativePrompt", exp.negativePrompt)
                            put("width", exp.width)
                            put("height", exp.height)
                            put("steps", exp.steps)
                            put("cfg", exp.cfg)
                            put("sampler", exp.sampler)
                            put("seed", exp.seed)
                            put("evaluatorStatus", exp.evaluatorStatus)
                            put("userRating", exp.userRating)
                            put("appliedFixNote", exp.appliedFixNote)
                        }
                    )
                }
                put("generationExperiences", expArray)
            }
            val backupFile = File(exportsDir, "my_ai_workspace_backup_${System.currentTimeMillis()}.json")
            backupFile.writeText(root.toString(2))
            Result.success(backupFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // =========================================================================
    // Structured Generation Experience Memory (Checkpoint P5 / Q06-Q10)
    // =========================================================================

    fun observeGenerationExperiences(): Flow<List<ImageGenerationExperienceEntity>> =
        dao.observeAllExperiences()

    suspend fun recordGenerationExperience(experience: ImageGenerationExperienceEntity): Long =
        withContext(Dispatchers.IO) {
            if (preferencesManager != null && !preferencesManager.enableExperienceMemory) {
                return@withContext -1L
            }
            dao.insertExperience(experience)
        }

    suspend fun recordImageGenerationExperience(experience: ImageGenerationExperienceEntity): Long =
        recordGenerationExperience(experience)

    suspend fun recordGenerationExperience(
        userPrompt: String,
        finalApprovedPrompt: String,
        negativePrompt: String,
        modelId: String,
        modelDisplayName: String = "",
        backendUsed: String,
        editMode: String,
        width: Int,
        height: Int,
        steps: Int,
        guidanceScale: Float,
        seed: Long,
        referenceCount: Int = 0,
        preservedRegionsCount: Int = 0,
        exactTextsJson: String = "",
        evaluatorStatus: String = "UNKNOWN",
        evaluatorDetailsJson: String = "{}",
        retryCount: Int = 0,
        userRating: Int = 0,
        isMemoryEnabledSnapshot: Boolean = true
    ): Long {
        if (!isMemoryEnabledSnapshot) return -1L
        val entity = ImageGenerationExperienceEntity(
            taskType = editMode,
            modelId = modelId,
            backendUsed = backendUsed,
            normalizedRequestSummary = userPrompt.trim(),
            visualPlanJson = exactTextsJson,
            finalPrompt = finalApprovedPrompt.trim(),
            negativePrompt = negativePrompt.trim(),
            width = width,
            height = height,
            steps = steps,
            cfg = guidanceScale,
            sampler = "euler",
            seed = seed,
            evaluatorReportJson = evaluatorDetailsJson,
            evaluatorStatus = evaluatorStatus,
            userRating = userRating,
            failureReason = "",
            appliedFixNote = "refs=$referenceCount, preserved=$preservedRegionsCount, retries=$retryCount, model=$modelDisplayName"
        )
        return recordGenerationExperience(entity)
    }

    suspend fun rateGenerationExperience(id: Long, rating: Int, fixNote: String = "") =
        withContext(Dispatchers.IO) {
            dao.updateExperienceUserRating(id, rating.coerceIn(-1, 1), fixNote.trim())
        }

    suspend fun rateImageGenerationExperience(id: Long, rating: Int, fixNote: String = "") =
        rateGenerationExperience(id, rating, fixNote)

    suspend fun rateLatestExperienceForPrompt(
        prompt: String = "",
        userPrompt: String = prompt,
        modelId: String,
        rating: Int
    ) = withContext(Dispatchers.IO) {
        val targetPrompt = userPrompt.ifBlank { prompt }
        dao.updateLatestExperienceRatingForPrompt(targetPrompt, modelId, rating.coerceIn(-1, 1))
    }

    suspend fun deleteGenerationExperience(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteExperienceById(id)
    }

    suspend fun deleteExperience(id: Long) = deleteGenerationExperience(id)

    suspend fun clearAllGenerationExperiences() = withContext(Dispatchers.IO) {
        dao.deleteAllExperiences()
    }

    suspend fun clearAllExperiences() = clearAllGenerationExperiences()

    suspend fun clearAllImageGenerationExperiences() = clearAllGenerationExperiences()

    /**
     * Retrieves past positive or verified PASS experiences matching the current prompt/task/model.
     * Never silently modifies the user's prompt; used to surface transparent parameter/prompt suggestions.
     */
    suspend fun retrieveSimilarPositiveExperiences(
        queryPrompt: String,
        modelId: String = "",
        preferredModelId: String = modelId,
        taskType: String = "",
        limit: Int = 3,
        maxResults: Int = limit
    ): List<ImageGenerationExperienceEntity> = withContext(Dispatchers.IO) {
        if (preferencesManager != null && !preferencesManager.enableExperienceMemory) {
            return@withContext emptyList()
        }
        val effectiveModelId = preferredModelId.ifBlank { modelId }
        val effectiveLimit = maxResults.coerceAtLeast(1)
        val all = dao.getAllExperiencesSync()
        if (all.isEmpty()) return@withContext emptyList()
        val queryTokens = queryPrompt.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()

        all.filter { exp ->
            exp.userRating >= 0 && (exp.evaluatorStatus == "PASS" || exp.userRating > 0)
        }.map { exp ->
            val targetText = (exp.normalizedRequestSummary + " " + exp.finalPrompt).lowercase()
            val overlap = if (queryTokens.isEmpty()) 1 else queryTokens.count { targetText.contains(it) }
            val modelBonus = if (effectiveModelId.isNotBlank() && exp.modelId == effectiveModelId) 2 else 0
            val taskBonus = if (taskType.isNotBlank() && exp.taskType == taskType) 1 else 0
            val ratingBonus = if (exp.userRating > 0) 3 else 0
            val score = overlap * 2 + modelBonus + taskBonus + ratingBonus
            exp to score
        }.filter { (_, score) ->
            queryTokens.isEmpty() || score >= 2
        }.sortedWith(
            compareByDescending<Pair<ImageGenerationExperienceEntity, Int>> { it.second }
                .thenByDescending { it.first.createdAt }
        ).take(effectiveLimit).map { it.first }
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) max(1, a) else gcd(b, a % b)

    companion object {
        /**
         * Applies EXIF orientation matrix to a decoded Bitmap so rotated camera/gallery photos
         * are upright in the working copy without touching the original file.
         */
        fun applyExifOrientation(bitmap: Bitmap, exifOrientation: Int): Bitmap {
            val matrix = Matrix()
            when (exifOrientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.preScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.preScale(-1f, 1f)
                }
                else -> return bitmap
            }
            val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (transformed !== bitmap) {
                bitmap.recycle()
            }
            return transformed
        }
    }
}
