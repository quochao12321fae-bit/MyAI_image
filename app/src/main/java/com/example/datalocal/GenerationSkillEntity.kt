package com.example.datalocal

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Reusable image-generation form preset. Reference images are intentionally not persisted here.
 * Kept in the Room schema so existing version-5 databases can open without a destructive downgrade.
 */
@Entity(tableName = "generation_skills")
data class GenerationSkillEntity(
    @PrimaryKey val id: String,
    val name: String,
    val modelId: String,
    val prompt: String,
    val negativePrompt: String,
    val width: Int,
    val height: Int,
    val steps: Int,
    val guidanceScale: Float,
    val seedText: String,
    val useRandomSeed: Boolean,
    val sampler: String,
    val qualityMode: String,
    val editMode: String,
    val editStrength: Float,
    val cropRatioWidth: Int?,
    val cropRatioHeight: Int?,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
