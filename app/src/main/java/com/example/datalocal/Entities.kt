package com.example.datalocal

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val projectName: String = "Mặc định",
    val lastActiveModelId: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val isPinned: Boolean = false
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val isUser: Boolean,
    val promptText: String,
    val revisedPromptText: String? = null,
    val negativePrompt: String = "",
    val referenceImagePathsCsv: String = "", // Comma-separated safe internal paths
    val generatedImageId: Long? = null,
    val generatedImagePath: String? = null,
    val thumbnailPath: String? = null,
    val modelId: String,
    val modelDisplayName: String,
    val backendUsed: String,
    val width: Int = 768,
    val height: Int = 768,
    val steps: Int = 20,
    val guidanceScale: Float = 7.0f,
    val seed: Long = 0L,
    val sampler: String = "Euler a",
    val editMode: String = "TEXT_TO_IMAGE",
    val editStrength: Float = 0.65f,
    val durationMs: Long = 0L,
    val researchSourcesSummary: String? = null,
    val isError: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun referencePathsList(): List<String> =
        referenceImagePathsCsv.split("|").map { it.trim() }.filter { it.isNotEmpty() }
}

@Entity(tableName = "generated_images")
data class GeneratedImageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val prompt: String,
    val negativePrompt: String,
    val imagePath: String,
    val thumbnailPath: String,
    val originalReferencePath: String? = null,
    val modelId: String,
    val modelName: String,
    val backendUsed: String,
    val width: Int,
    val height: Int,
    val steps: Int,
    val guidanceScale: Float,
    val seed: Long,
    val sampler: String,
    val editMode: String,
    val projectName: String = "Mặc định",
    val isFavorite: Boolean = false,
    val durationMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "installed_models")
data class InstalledModelEntity(
    @PrimaryKey val modelId: String,
    val version: String,
    val installState: String, // NOT_INSTALLED, DOWNLOADING, PAUSED, INSTALLED, ERROR
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localDirPath: String = "",
    val verifiedSha256: String = "",
    val sourceUrl: String = "",
    val licenseName: String = "",
    val installedFormat: String = "",
    val hasQnnContextBinary: Boolean = false,
    val installedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "workspace_context_rules")
data class WorkspaceContextRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val promptAddition: String,
    val negativeAddition: String = "",
    val category: String = "Phong cách", // "Phong cách" hoặc "Quy tắc ngữ cảnh"
    val isActiveInWorkspace: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "research_records")
data class ResearchRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val query: String,
    val verifiedSummary: String,
    val inferenceNotes: String,
    val synthesizedPrompt: String,
    val citationsText: String,
    val targetModelId: String,
    val accessedAt: Long = System.currentTimeMillis()
)

enum class MemoryScope(val labelVi: String) {
    PERSONAL("Cá nhân (Toàn cục)"),
    PROJECT("Theo dự án")
}

/**
 * Lưu trữ sự kiện bộ nhớ dài hạn (Persistent AI Memory Fact) phục vụ RAG cục bộ.
 * Lưu ý: Việc lưu dữ liệu vào bảng này phục vụ truy xuất ngữ cảnh (RAG), KHÔNG tự huấn luyện lại trọng số model.
 */
@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val factText: String,
    val normalizedDedupeKey: String,
    val category: String = "Sở thích",
    val scope: String = MemoryScope.PERSONAL.name, // PERSONAL or PROJECT
    val projectName: String = "Mặc định",
    val importanceScore: Int = 3, // 1..5
    val sourceConversationId: Long? = null,
    val sourceMessageId: Long? = null,
    val sourceReferenceLabel: String = "Người dùng nhập",
    val isForgotten: Boolean = false, // Đánh dấu quên (soft-forget)
    val expiresAt: Long? = null, // TTL (ms epoch) nếu có
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Tóm tắt hội thoại lưu trữ bền vững phục vụ tìm kiếm và khôi phục ngữ cảnh dài hạn.
 */
@Entity(tableName = "conversation_summaries")
data class ConversationSummaryEntity(
    @PrimaryKey val conversationId: Long,
    val summaryText: String,
    val extractedKeywordsCsv: String = "",
    val messageCountAtSummary: Int = 0,
    val originType: String = "EXTRACTIVE_RULE_BASED_FALLBACK",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Lưu trữ kinh nghiệm tạo/chỉnh sửa ảnh có cấu trúc (Checkpoint P5 / Q06-Q10).
 * Phục vụ tra cứu các cấu hình thành công (VisualPlan, steps, CFG, sampler, fixNote) cục bộ,
 * tuyệt đối không tự ý sửa ngầm prompt của người dùng.
 */
@Entity(tableName = "image_generation_experiences")
data class ImageGenerationExperienceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val taskType: String = "TEXT_TO_IMAGE",
    val modelId: String,
    val backendUsed: String,
    val normalizedRequestSummary: String,
    val visualPlanJson: String = "",
    val finalPrompt: String,
    val negativePrompt: String = "",
    val width: Int,
    val height: Int,
    val steps: Int,
    val cfg: Float,
    val sampler: String,
    val seed: Long,
    val evaluatorReportJson: String = "",
    val evaluatorStatus: String = "PASS", // PASS, FAIL, UNKNOWN
    val userRating: Int = 0, // 1 = Good, -1 = Bad, 0 = Unrated
    val failureReason: String = "",
    val appliedFixNote: String = ""
) {
    val finalApprovedPrompt: String
        get() = finalPrompt

    val modelDisplayName: String
        get() = com.example.modelcatalog.ModelCatalogRegistry.findById(modelId)?.displayName ?: modelId

    val guidanceScale: Float
        get() = cfg

    val retryCount: Int
        get() = Regex("""retries=(\d+)""").find(appliedFixNote)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
}



