package com.example.quality

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.datalocal.AppPreferencesManager
import com.example.datalocal.ImageGenerationExperienceEntity
import com.example.datalocal.MyAiDatabase
import com.example.datalocal.WorkspaceRepository
import com.example.engine.AppliedExactTextRecord
import com.example.engine.PrecisionCompositeResult
import com.example.engine.ReferenceSourceGuard
import com.example.vlm.CanvasSpec
import com.example.vlm.ExactTextRenderMode
import com.example.vlm.ExactTextSpec
import com.example.vlm.NormalizedBBox
import com.example.vlm.VisualPlan
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * Robolectric tests for Checkpoints P4 & P5 (Q01-Q10 and B04):
 * - Deterministic ImageQualityEvaluator (PASS/FAIL/UNKNOWN, no fake accuracy %)
 * - Bounded opt-in FiniteRetryDecision (max 2 retries, never switches models)
 * - Explicit Room migration v2 -> v3 preserving existing tables and creating image_generation_experiences
 * - Experience Memory storage, rating (+1/-1), keyword retrieval, and toggle off
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QualityEvaluatorAndExperienceRoomTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var database: MyAiDatabase
    private lateinit var prefs: AppPreferencesManager
    private lateinit var repository: WorkspaceRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, MyAiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = AppPreferencesManager(context)
        prefs.enableExperienceMemory = true
        repository = WorkspaceRepository(context, database.myAiDao(), prefs)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun q01_qualityEvaluator_reportsDeterministicPassFailUnknownWithoutFakePercentage() {
        val outFile = tempFolder.newFile("output_512.png")
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(40, 60, 90))
        FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val refFile = tempFolder.newFile("ref_1.png")
        refFile.writeBytes("intact-reference-bytes".toByteArray())
        val refSnapshot = ReferenceSourceGuard.snapshotInputs(listOf(refFile.absolutePath))

        val plan = VisualPlan(
            schemaVersion = 1,
            referenceCount = 1,
            canvas = CanvasSpec(512, 512, "1:1"),
            generationPrompt = "Poster with exact code 585389",
            exactTexts = listOf(
                ExactTextSpec("585389", NormalizedBBox(0.1f, 0.8f, 0.8f, 0.1f))
            )
        )

        val compositeResult = PrecisionCompositeResult(
            compositedBitmap = bmp,
            preservedRegionRecords = emptyList(),
            appliedExactTexts = listOf(
                AppliedExactTextRecord(
                    text = "585389",
                    pixelRect = android.graphics.Rect(51, 409, 460, 460),
                    renderMode = ExactTextRenderMode.CANVAS_TEXT_OVERLAY
                )
            ),
            strictMaskOutsidePreserved = false
        )

        val report = ImageQualityEvaluator.evaluateOutput(
            outputFile = outFile,
            expectedWidth = 512,
            expectedHeight = 512,
            finalPrompt = "Poster with exact code 585389",
            requiredExactLiterals = listOf("585389"),
            visualPlan = plan,
            compositeResult = compositeResult,
            referenceSnapshotsBefore = refSnapshot
        )

        assertEquals(CheckStatus.PASS, report.overallStatus)
        assertFalse("Summary must never contain fake accuracy %", report.summaryVi.contains("%"))
        assertFalse("Summary En must never contain fake accuracy %", report.summaryEn.contains("%"))

        // Dimension mismatch -> FAIL
        val failReport = ImageQualityEvaluator.evaluateOutput(
            outputFile = outFile,
            expectedWidth = 1024,
            expectedHeight = 1024,
            finalPrompt = "Poster",
            referenceSnapshotsBefore = refSnapshot
        )
        assertEquals(CheckStatus.FAIL, failReport.overallStatus)
    }

    @Test
    fun q02_finiteRetryDecision_respectsOptInAndMaxTwoRetriesCap() {
        val failReport = QualityEvaluationReport(
            overallStatus = CheckStatus.FAIL,
            checks = emptyList(),
            summaryVi = "KHÔNG ĐẠT",
            summaryEn = "FAIL",
            retryRecommendedReason = "Lệch vùng bảo toàn"
        )

        // When autoRetryEnabled = false -> never retry
        val disabledDecision = ImageQualityEvaluator.decideRetry(
            report = failReport,
            autoRetryEnabled = false,
            currentAttempt = 0,
            maxRetries = 2,
            currentSeed = 1000L
        )
        assertFalse(disabledDecision.shouldRetry)

        // Attempt 0 -> Retry 1 allowed
        val retry1 = ImageQualityEvaluator.decideRetry(
            report = failReport,
            autoRetryEnabled = true,
            currentAttempt = 0,
            maxRetries = 2,
            currentSeed = 1000L
        )
        assertTrue(retry1.shouldRetry)
        assertEquals(1, retry1.nextAttemptNumber)
        assertTrue(retry1.forcePrecisionOverlay)

        // Attempt 2 (already retried twice) -> Stop even if user passed maxRetries = 99
        val stopAtCap = ImageQualityEvaluator.decideRetry(
            report = failReport,
            autoRetryEnabled = true,
            currentAttempt = 2,
            maxRetries = 99,
            currentSeed = 1000L
        )
        assertFalse("Must never exceed MAX_ALLOWED_RETRIES (2)", stopAtCap.shouldRetry)
    }

    @Test
    fun b04_roomMigration2To3_preservesExistingDataAndCreatesExperienceTable() {
        val dbFile = tempFolder.newFile("migration_test.db")
        dbFile.delete()

        val callback = object : SupportSQLiteOpenHelper.Callback(2) {
            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `conversations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `projectName` TEXT NOT NULL, `systemInstruction` TEXT NOT NULL, `isArchived` INTEGER NOT NULL, `isPinned` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    " INSERT INTO `conversations` (`id`, `title`, `projectName`, `systemInstruction`, `isArchived`, `isPinned`, `updatedAt`) VALUES (1, 'Saved Chat Before v3', 'Default', '', 0, 0, 123456)"
                )
            }

            override fun onUpgrade(
                db: androidx.sqlite.db.SupportSQLiteDatabase,
                oldVersion: Int,
                newVersion: Int
            ) = Unit
        }

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.absolutePath)
            .callback(callback)
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqlDb = helper.writableDatabase

        // Run MIGRATION_2_3
        MyAiDatabase.MIGRATION_2_3.migrate(sqlDb)

        // Verify conversation row is still intact
        sqlDb.query("SELECT title FROM conversations WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Saved Chat Before v3", cursor.getString(0))
        }

        // Verify image_generation_experiences table exists and accepts inserts
        sqlDb.execSQL(
            """
            INSERT INTO `image_generation_experiences` (
                `createdAt`, `taskType`, `modelId`, `backendUsed`, `normalizedRequestSummary`,
                `visualPlanJson`, `finalPrompt`, `negativePrompt`, `width`, `height`, `steps`,
                `cfg`, `sampler`, `seed`, `evaluatorReportJson`, `evaluatorStatus`, `userRating`,
                `failureReason`, `appliedFixNote`
            ) VALUES (
                999999, 'TEXT_TO_IMAGE', 'zimage', 'NPU', 'poster watch 585389',
                '{}', 'Luxury watch poster 585389', '', 1024, 1024, 8,
                3.5, 'euler', 42, '{}', 'PASS', 1, '', 'PrecisionCompositor'
            )
            """.trimIndent()
        )
        sqlDb.query("SELECT modelId, userRating FROM image_generation_experiences").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("zimage", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
        }
        helper.close()
    }

    @Test
    fun q03_q04_experienceMemory_storesRatesRetrievesAndRespectsToggleOff() = runBlocking {
        val expId = repository.recordImageGenerationExperience(
            ImageGenerationExperienceEntity(
                taskType = "PRECISION_COMPOSITE",
                modelId = "zimage",
                backendUsed = "QNN_HTP_NPU",
                normalizedRequestSummary = "poster đồng hồ sang trọng giữ nguyên logo mã 585389",
                visualPlanJson = "{}",
                finalPrompt = "Luxury watch poster preserving top-left logo with code 585389",
                negativePrompt = "blurry",
                width = 1024,
                height = 1024,
                steps = 8,
                cfg = 3.5f,
                sampler = "euler",
                seed = 777L,
                evaluatorReportJson = "{}",
                evaluatorStatus = "PASS",
                userRating = 0,
                appliedFixNote = "PrecisionCompositor PIXEL_COPY"
            )
        )
        assertTrue(expId > 0L)

        // Rate +1 (thumbs up)
        repository.rateImageGenerationExperience(expId, 1)

        // Retrieve in next similar session
        val matches = repository.retrieveSimilarPositiveExperiences(
            queryPrompt = "tạo poster đồng hồ sang trọng có mã số 585389",
            modelId = "zimage",
            limit = 3
        )
        assertEquals(1, matches.size)
        assertEquals(expId, matches.first().id)

        // Q04: Turn off Experience Memory -> neither records nor retrieves
        prefs.enableExperienceMemory = false
        val skippedId = repository.recordImageGenerationExperience(
            ImageGenerationExperienceEntity(
                taskType = "TEXT_TO_IMAGE",
                modelId = "zimage",
                backendUsed = "CPU",
                normalizedRequestSummary = "should not be saved",
                visualPlanJson = "{}",
                finalPrompt = "test",
                negativePrompt = "",
                width = 512,
                height = 512,
                steps = 4,
                cfg = 2.0f,
                sampler = "euler",
                seed = 1L,
                evaluatorReportJson = "{}",
                evaluatorStatus = "PASS"
            )
        )
        assertEquals(-1L, skippedId)
        assertTrue(repository.retrieveSimilarPositiveExperiences("poster đồng hồ", "zimage").isEmpty())

        // Delete all experiences
        repository.clearAllImageGenerationExperiences()
        prefs.enableExperienceMemory = true
        assertTrue(repository.retrieveSimilarPositiveExperiences("poster đồng hồ", "zimage").isEmpty())
    }
}
