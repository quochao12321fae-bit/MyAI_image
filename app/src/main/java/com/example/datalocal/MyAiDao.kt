package com.example.datalocal

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MyAiDao {

    // Reusable image-generation skills
    @Query("SELECT * FROM generation_skills ORDER BY updatedAt DESC")
    fun observeGenerationSkills(): Flow<List<GenerationSkillEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGenerationSkill(skill: GenerationSkillEntity)

    @Query("DELETE FROM generation_skills WHERE id = :skillId")
    suspend fun deleteGenerationSkill(skillId: String)


    // Conversations
    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversationById(id: Long): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Update
    suspend fun updateConversation(conversation: ConversationEntity)

    @Query("UPDATE conversations SET isPinned = :pinned WHERE id = :conversationId")
    suspend fun setConversationPinned(conversationId: Long, pinned: Boolean)

    @Query("DELETE FROM conversations WHERE id = :conversationId")
    suspend fun deleteConversationById(conversationId: Long)

    @Query("DELETE FROM conversations")
    suspend fun deleteAllConversations()

    // Chat Messages
    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observeMessagesForConversation(conversationId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun getMessagesForConversationSync(conversationId: Long): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages WHERE conversationId = :conversationId")
    suspend fun deleteMessagesForConversation(conversationId: Long)

    @Query("DELETE FROM chat_messages")
    suspend fun deleteAllMessages()

    // Generated Images (Gallery)
    @Query("SELECT * FROM generated_images ORDER BY createdAt DESC")
    fun observeAllGeneratedImages(): Flow<List<GeneratedImageEntity>>

    @Query("SELECT * FROM generated_images ORDER BY createdAt DESC")
    suspend fun getAllGeneratedImagesSync(): List<GeneratedImageEntity>

    @Query("SELECT * FROM generated_images WHERE id = :imageId LIMIT 1")
    suspend fun getGeneratedImageById(imageId: Long): GeneratedImageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGeneratedImage(image: GeneratedImageEntity): Long

    @Query("UPDATE generated_images SET isFavorite = :isFavorite WHERE id = :imageId")
    suspend fun setImageFavorite(imageId: Long, isFavorite: Boolean)

    @Query("DELETE FROM generated_images WHERE id = :imageId")
    suspend fun deleteGeneratedImageById(imageId: Long)

    @Query("DELETE FROM generated_images")
    suspend fun deleteAllGeneratedImages()

    // Installed Models
    @Query("SELECT * FROM installed_models")
    fun observeInstalledModels(): Flow<List<InstalledModelEntity>>

    @Query("SELECT * FROM installed_models")
    suspend fun getInstalledModelsSync(): List<InstalledModelEntity>

    @Query("SELECT * FROM installed_models WHERE modelId = :modelId LIMIT 1")
    suspend fun getInstalledModelById(modelId: String): InstalledModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstalledModel(model: InstalledModelEntity)

    @Query("DELETE FROM installed_models WHERE modelId = :modelId")
    suspend fun deleteInstalledModel(modelId: String)

    // Shared Workspace Context Rules & Styles
    @Query("SELECT * FROM workspace_context_rules ORDER BY createdAt DESC")
    fun observeWorkspaceRules(): Flow<List<WorkspaceContextRuleEntity>>

    @Query("SELECT * FROM workspace_context_rules WHERE isActiveInWorkspace = 1")
    suspend fun getActiveWorkspaceRulesSync(): List<WorkspaceContextRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkspaceRule(rule: WorkspaceContextRuleEntity): Long

    @Query("UPDATE workspace_context_rules SET isActiveInWorkspace = :active WHERE id = :ruleId")
    suspend fun setWorkspaceRuleActive(ruleId: Long, active: Boolean)

    @Query("DELETE FROM workspace_context_rules WHERE id = :ruleId")
    suspend fun deleteWorkspaceRule(ruleId: Long)

    @Query("DELETE FROM workspace_context_rules")
    suspend fun deleteAllWorkspaceRules()

    // Research Records
    @Query("SELECT * FROM research_records ORDER BY accessedAt DESC")
    fun observeResearchRecords(): Flow<List<ResearchRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResearchRecord(record: ResearchRecordEntity): Long

    @Query("DELETE FROM research_records")
    suspend fun deleteAllResearchRecords()

    // Persistent AI Memory Facts (RAG Foundation)
    @Query("SELECT * FROM memory_facts ORDER BY importanceScore DESC, updatedAt DESC")
    fun observeAllMemoryFacts(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts WHERE isForgotten = 0 AND (expiresAt IS NULL OR expiresAt > :nowMs) ORDER BY importanceScore DESC, updatedAt DESC")
    suspend fun getActiveMemoryFactsSync(nowMs: Long = System.currentTimeMillis()): List<MemoryFactEntity>

    @Query("SELECT * FROM memory_facts WHERE normalizedDedupeKey = :dedupeKey LIMIT 1")
    suspend fun getMemoryFactByDedupeKey(dedupeKey: String): MemoryFactEntity?

    @Query("SELECT * FROM memory_facts WHERE id = :factId LIMIT 1")
    suspend fun getMemoryFactById(factId: Long): MemoryFactEntity?

    @Query(
        """
        SELECT * FROM memory_facts
        WHERE (factText LIKE '%' || :query || '%' OR category LIKE '%' || :query || '%' OR projectName LIKE '%' || :query || '%')
        ORDER BY isForgotten ASC, importanceScore DESC, updatedAt DESC
        """
    )
    suspend fun searchMemoryFactsSync(query: String): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemoryFact(fact: MemoryFactEntity): Long

    @Update
    suspend fun updateMemoryFact(fact: MemoryFactEntity)

    @Query("UPDATE memory_facts SET isForgotten = :forgotten, updatedAt = :updatedAt WHERE id = :factId")
    suspend fun setMemoryFactForgotten(factId: Long, forgotten: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM memory_facts WHERE id = :factId")
    suspend fun deleteMemoryFactById(factId: Long)

    @Query("DELETE FROM memory_facts WHERE expiresAt IS NOT NULL AND expiresAt <= :nowMs")
    suspend fun purgeExpiredMemoryFacts(nowMs: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM memory_facts")
    suspend fun deleteAllMemoryFacts()

    // Conversation Summaries
    @Query("SELECT * FROM conversation_summaries ORDER BY updatedAt DESC")
    fun observeConversationSummaries(): Flow<List<ConversationSummaryEntity>>

    @Query("SELECT * FROM conversation_summaries WHERE conversationId = :conversationId LIMIT 1")
    suspend fun getConversationSummaryById(conversationId: Long): ConversationSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversationSummary(summary: ConversationSummaryEntity)

    @Query("DELETE FROM conversation_summaries WHERE conversationId = :conversationId")
    suspend fun deleteConversationSummary(conversationId: Long)

    @Query("DELETE FROM conversation_summaries")
    suspend fun deleteAllConversationSummaries()

    // Full-text / keyword search across chat messages
    @Query(
        """
        SELECT * FROM chat_messages
        WHERE promptText LIKE '%' || :query || '%'
           OR IFNULL(revisedPromptText, '') LIKE '%' || :query || '%'
           OR IFNULL(researchSourcesSummary, '') LIKE '%' || :query || '%'
        ORDER BY createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun searchChatMessagesSync(query: String, limit: Int = 50): List<ChatMessageEntity>

    // Structured Image Generation Experiences (Checkpoint P5)
    @Query("SELECT * FROM image_generation_experiences ORDER BY createdAt DESC")
    fun observeAllExperiences(): Flow<List<ImageGenerationExperienceEntity>>

    @Query("SELECT * FROM image_generation_experiences ORDER BY createdAt DESC")
    suspend fun getAllExperiencesSync(): List<ImageGenerationExperienceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExperience(experience: ImageGenerationExperienceEntity): Long

    @Query("UPDATE image_generation_experiences SET userRating = :rating, appliedFixNote = :fixNote WHERE id = :id")
    suspend fun updateExperienceUserRating(id: Long, rating: Int, fixNote: String = "")

    @Query(
        """
        UPDATE image_generation_experiences
        SET userRating = :rating
        WHERE id = (
            SELECT id FROM image_generation_experiences
            WHERE finalPrompt = :prompt AND modelId = :modelId
            ORDER BY createdAt DESC LIMIT 1
        )
        """
    )
    suspend fun updateLatestExperienceRatingForPrompt(prompt: String, modelId: String, rating: Int)

    @Query("DELETE FROM image_generation_experiences WHERE id = :id")
    suspend fun deleteExperienceById(id: Long)

    @Query("DELETE FROM image_generation_experiences")
    suspend fun deleteAllExperiences()
}

