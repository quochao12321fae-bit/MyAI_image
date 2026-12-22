package com.example.datalocal

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        ChatMessageEntity::class,
        GeneratedImageEntity::class,
        InstalledModelEntity::class,
        WorkspaceContextRuleEntity::class,
        ResearchRecordEntity::class,
        MemoryFactEntity::class,
        ConversationSummaryEntity::class,
        ImageGenerationExperienceEntity::class,
        GenerationSkillEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class MyAiDatabase : RoomDatabase() {
    abstract fun myAiDao(): MyAiDao

    companion object {
        /**
         * Explicit non-destructive migration from schema v1 to v2.
         * Preserves all 6 existing tables and creates `memory_facts` and `conversation_summaries`.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memory_facts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `factText` TEXT NOT NULL,
                        `normalizedDedupeKey` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `scope` TEXT NOT NULL,
                        `projectName` TEXT NOT NULL,
                        `importanceScore` INTEGER NOT NULL,
                        `sourceConversationId` INTEGER,
                        `sourceMessageId` INTEGER,
                        `sourceReferenceLabel` TEXT NOT NULL,
                        `isForgotten` INTEGER NOT NULL,
                        `expiresAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `conversation_summaries` (
                        `conversationId` INTEGER NOT NULL,
                        `summaryText` TEXT NOT NULL,
                        `extractedKeywordsCsv` TEXT NOT NULL,
                        `messageCountAtSummary` INTEGER NOT NULL,
                        `originType` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`conversationId`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Explicit non-destructive migration from schema v2 to v3 (Checkpoint P5 / Q06).
         * Preserves all existing tables and creates `image_generation_experiences`.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `image_generation_experiences` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `backendUsed` TEXT NOT NULL,
                        `normalizedRequestSummary` TEXT NOT NULL,
                        `visualPlanJson` TEXT NOT NULL,
                        `finalPrompt` TEXT NOT NULL,
                        `negativePrompt` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `steps` INTEGER NOT NULL,
                        `cfg` REAL NOT NULL,
                        `sampler` TEXT NOT NULL,
                        `seed` INTEGER NOT NULL,
                        `evaluatorReportJson` TEXT NOT NULL,
                        `evaluatorStatus` TEXT NOT NULL,
                        `userRating` INTEGER NOT NULL,
                        `failureReason` TEXT NOT NULL,
                        `appliedFixNote` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Non-destructive v3 -> v4 migration: existing conversations remain intact
         * and are initialized as unpinned.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `conversations` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * Non-destructive v4 -> v5 migration: preserve existing workspace data and
         * create the saved generation-skills table introduced by schema v5.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `generation_skills` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `prompt` TEXT NOT NULL,
                        `negativePrompt` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `steps` INTEGER NOT NULL,
                        `guidanceScale` REAL NOT NULL,
                        `seedText` TEXT NOT NULL,
                        `useRandomSeed` INTEGER NOT NULL,
                        `sampler` TEXT NOT NULL,
                        `qualityMode` TEXT NOT NULL,
                        `editMode` TEXT NOT NULL,
                        `editStrength` REAL NOT NULL,
                        `cropRatioWidth` INTEGER,
                        `cropRatioHeight` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: MyAiDatabase? = null

        fun getInstance(context: Context): MyAiDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    MyAiDatabase::class.java,
                    "my_ai_workspace.db"
                )
                    // IMPORTANT: database migrations must be explicit to preserve user memories.
                    // Without one, Room fails safely rather than destroying stored conversations.
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
