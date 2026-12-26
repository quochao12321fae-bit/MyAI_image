package com.example.datalocal

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.modelcatalog.ModelCatalogRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

private val Context.dataStore by preferencesDataStore(name = "my_ai_settings")

enum class ThemeModePreference(val label: String) {
    DARK("Tối"),
    LIGHT("Sáng"),
    SYSTEM("Hệ thống")
}

enum class BackendSelectionMode(val label: String) {
    AUTO("Tự động"),
    FORCE_CPU("CPU"),
    FORCE_GPU("GPU"),
    FORCE_NPU("NPU")
}

/**
 * User-controlled settings including transparent Content Filter & Prompt Modifier controls (Section 11).
 * By default, silent prompt rewriting and silent rule/negative injection are OFF so the user's prompt
 * is never modified or censored behind the scenes without explicit consent.
 */
data class UserAppSettings(
    val themeMode: ThemeModePreference = ThemeModePreference.LIGHT,
    val appLanguage: String = "Tiếng Việt",
    val compactChatDensity: Boolean = false,
    val defaultModelId: String = ModelCatalogRegistry.DEFAULT_MODEL_ID,
    val backendSelectionMode: BackendSelectionMode = BackendSelectionMode.AUTO,
    val maxResolutionCap: Int = 1024,
    val autoUnloadOnBackground: Boolean = true,
    val offlineModeOnly: Boolean = false,
    val allowInternetResearch: Boolean = true,
    val autoResearchForImages: Boolean = false, // opt-in: query text only, never images
    val preferredModelStepsJson: String = "{}",
    val saveChatHistoryEnabled: Boolean = true,
    // Section 11 — User-Controllable Content Filter & Prompt Modifier Toggles
    val enableAppPromptKeywordFilter: Boolean = false,
    val customBlockedKeywordsCsv: String = "",
    val defaultNegativePromptText: String = "blurry, low quality, deformed, watermark, text, bad anatomy",
    val autoAppendDefaultNegativePrompt: Boolean = false,
    val autoInjectWorkspaceStyleRules: Boolean = false,
    val autoRewritePromptInResearchMode: Boolean = false,
    val enforceHardwareSafeParameterBounds: Boolean = true,
    // Section 4 — Persistent AI Memory (RAG) Controls & P1/P4/P5 Controls
    val autoRetrieveMemoryRag: Boolean = false,
    val autoExtractFactsFromChat: Boolean = true,
    val lastSelectedModelId: String = "",
    val enableExperienceMemory: Boolean = true,
    val autoRetryOnQualityFail: Boolean = false,
    val maxQualityRetries: Int = 1
)

data class SavedGenerationParameters(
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
    val cropRatioWidth: Int? = null,
    val cropRatioHeight: Int? = null
)

class AppPreferencesManager(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val COMPACT_DENSITY = booleanPreferencesKey("compact_density")
        val DEFAULT_MODEL_ID = stringPreferencesKey("default_model_id")
        val LAST_SELECTED_MODEL_ID = stringPreferencesKey("last_selected_model_id")
        val BACKEND_MODE = stringPreferencesKey("backend_mode")
        val MAX_RES_CAP = intPreferencesKey("max_res_cap")
        val AUTO_UNLOAD = booleanPreferencesKey("auto_unload")
        val OFFLINE_MODE = stringPreferencesKey("offline_mode_bool")
        val ALLOW_INTERNET_RESEARCH = booleanPreferencesKey("allow_internet_research")
        val AUTO_RESEARCH_IMAGES = booleanPreferencesKey("auto_research_images")
        val MODEL_STEPS_JSON = stringPreferencesKey("preferred_model_steps_json")
        val MODEL_GENERATION_PARAMETERS_JSON = stringPreferencesKey("model_generation_parameters_json")
        val SAVE_CHAT_HISTORY = booleanPreferencesKey("save_chat_history")

        // Section 11 Content Filter & Prompt Control Keys
        val ENABLE_APP_KEYWORD_FILTER = booleanPreferencesKey("enable_app_keyword_filter")
        val CUSTOM_BLOCKED_KEYWORDS = stringPreferencesKey("custom_blocked_keywords_csv")
        val DEFAULT_NEGATIVE_PROMPT_TEXT = stringPreferencesKey("default_negative_prompt_text")
        val AUTO_APPEND_DEFAULT_NEGATIVE = booleanPreferencesKey("auto_append_default_negative")
        val AUTO_INJECT_WORKSPACE_RULES = booleanPreferencesKey("auto_inject_workspace_rules")
        val AUTO_REWRITE_RESEARCH_PROMPT = booleanPreferencesKey("auto_rewrite_research_prompt")
        val ENFORCE_SAFE_PARAM_BOUNDS = booleanPreferencesKey("enforce_safe_param_bounds")
        val AUTO_RETRIEVE_MEMORY_RAG = booleanPreferencesKey("auto_retrieve_memory_rag")
        val AUTO_EXTRACT_FACTS_FROM_CHAT = booleanPreferencesKey("auto_extract_facts_from_chat")
        val ENABLE_EXPERIENCE_MEMORY = booleanPreferencesKey("enable_experience_memory")
        val AUTO_RETRY_QUALITY_FAIL = booleanPreferencesKey("auto_retry_quality_fail")
        val MAX_QUALITY_RETRIES = intPreferencesKey("max_quality_retries")
    }

    val settingsFlow: Flow<UserAppSettings> = context.dataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeModePreference.LIGHT.name
        val backendStr = prefs[Keys.BACKEND_MODE] ?: BackendSelectionMode.AUTO.name
        val offlineBool = prefs[Keys.OFFLINE_MODE]?.toBooleanStrictOrNull() ?: false
        UserAppSettings(
            themeMode = runCatching { ThemeModePreference.valueOf(themeStr) }.getOrDefault(ThemeModePreference.LIGHT),
            appLanguage = prefs[Keys.APP_LANGUAGE] ?: "Tiếng Việt",
            compactChatDensity = prefs[Keys.COMPACT_DENSITY] ?: false,
            defaultModelId = prefs[Keys.DEFAULT_MODEL_ID]?.let { saved ->
                if (ModelCatalogRegistry.findById(saved) != null) saved else ModelCatalogRegistry.DEFAULT_MODEL_ID
            } ?: ModelCatalogRegistry.DEFAULT_MODEL_ID,
            backendSelectionMode = runCatching { BackendSelectionMode.valueOf(backendStr) }.getOrDefault(BackendSelectionMode.AUTO),
            maxResolutionCap = prefs[Keys.MAX_RES_CAP] ?: 1024,
            autoUnloadOnBackground = prefs[Keys.AUTO_UNLOAD] ?: true,
            offlineModeOnly = offlineBool,
            allowInternetResearch = prefs[Keys.ALLOW_INTERNET_RESEARCH] ?: true,
            autoResearchForImages = prefs[Keys.AUTO_RESEARCH_IMAGES] ?: false,
            preferredModelStepsJson = prefs[Keys.MODEL_STEPS_JSON] ?: "{}",
            saveChatHistoryEnabled = prefs[Keys.SAVE_CHAT_HISTORY] ?: true,
            enableAppPromptKeywordFilter = prefs[Keys.ENABLE_APP_KEYWORD_FILTER] ?: false,
            customBlockedKeywordsCsv = prefs[Keys.CUSTOM_BLOCKED_KEYWORDS] ?: "",
            defaultNegativePromptText = prefs[Keys.DEFAULT_NEGATIVE_PROMPT_TEXT]
                ?: "blurry, low quality, deformed, watermark, text, bad anatomy",
            autoAppendDefaultNegativePrompt = prefs[Keys.AUTO_APPEND_DEFAULT_NEGATIVE] ?: false,
            autoInjectWorkspaceStyleRules = prefs[Keys.AUTO_INJECT_WORKSPACE_RULES] ?: false,
            autoRewritePromptInResearchMode = prefs[Keys.AUTO_REWRITE_RESEARCH_PROMPT] ?: false,
            enforceHardwareSafeParameterBounds = prefs[Keys.ENFORCE_SAFE_PARAM_BOUNDS] ?: true,
            autoRetrieveMemoryRag = prefs[Keys.AUTO_RETRIEVE_MEMORY_RAG] ?: false,
            autoExtractFactsFromChat = prefs[Keys.AUTO_EXTRACT_FACTS_FROM_CHAT] ?: true,
            lastSelectedModelId = prefs[Keys.LAST_SELECTED_MODEL_ID]?.takeIf {
                ModelCatalogRegistry.findById(it) != null
            } ?: "",
            enableExperienceMemory = prefs[Keys.ENABLE_EXPERIENCE_MEMORY] ?: true,
            autoRetryOnQualityFail = prefs[Keys.AUTO_RETRY_QUALITY_FAIL] ?: false,
            maxQualityRetries = (prefs[Keys.MAX_QUALITY_RETRIES] ?: 1).coerceIn(0, 2)
        )
    }

    suspend fun setThemeMode(mode: ThemeModePreference) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAppLanguage(language: String) {
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = language }
    }

    suspend fun setCompactDensity(compact: Boolean) {
        context.dataStore.edit { it[Keys.COMPACT_DENSITY] = compact }
    }

    suspend fun setDefaultModelId(modelId: String) {
        context.dataStore.edit { it[Keys.DEFAULT_MODEL_ID] = modelId }
    }

    suspend fun setLastSelectedModelId(modelId: String) {
        context.dataStore.edit { it[Keys.LAST_SELECTED_MODEL_ID] = modelId }
    }

    suspend fun setBackendSelectionMode(mode: BackendSelectionMode) {
        context.dataStore.edit { it[Keys.BACKEND_MODE] = mode.name }
    }

    suspend fun setMaxResolutionCap(cap: Int) {
        context.dataStore.edit { it[Keys.MAX_RES_CAP] = cap }
    }

    suspend fun setOfflineModeOnly(offline: Boolean) {
        context.dataStore.edit {
            it[Keys.OFFLINE_MODE] = offline.toString()
            if (offline) {
                it[Keys.ALLOW_INTERNET_RESEARCH] = false
            }
        }
    }

    suspend fun setAllowInternetResearch(allow: Boolean) {
        context.dataStore.edit {
            it[Keys.ALLOW_INTERNET_RESEARCH] = allow
            if (allow) {
                it[Keys.OFFLINE_MODE] = "false"
            }
        }
    }

    suspend fun setAutoResearchForImages(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_RESEARCH_IMAGES] = enabled }
    }

    suspend fun getPreferredModelSteps(modelId: String): Int? {
        val prefs = settingsFlow.first()
        return runCatching { org.json.JSONObject(prefs.preferredModelStepsJson).optInt(modelId, -1) }
            .getOrDefault(-1).takeIf { it >= 1 }
    }

    suspend fun setPreferredModelSteps(modelId: String, steps: Int?) {
        context.dataStore.edit { prefs ->
            val root = runCatching { org.json.JSONObject(prefs[Keys.MODEL_STEPS_JSON] ?: "{}") }
                .getOrDefault(org.json.JSONObject())
            if (steps == null) root.remove(modelId) else root.put(modelId, steps)
            prefs[Keys.MODEL_STEPS_JSON] = root.toString()
        }
    }

    suspend fun getSavedGenerationParameters(modelId: String): SavedGenerationParameters? {
        val prefs = context.dataStore.data.first()
        val saved = runCatching {
            org.json.JSONObject(prefs[Keys.MODEL_GENERATION_PARAMETERS_JSON] ?: "{}")
                .optJSONObject(modelId)
        }.getOrNull() ?: return null

        return runCatching {
            SavedGenerationParameters(
                width = saved.optInt("width", 0),
                height = saved.optInt("height", 0),
                steps = saved.optInt("steps", 0),
                guidanceScale = saved.optDouble("guidance_scale", Double.NaN).toFloat(),
                seedText = saved.optString("seed_text", ""),
                useRandomSeed = saved.optBoolean("use_random_seed", true),
                sampler = saved.optString("sampler", ""),
                qualityMode = saved.optString("quality_mode", ""),
                editMode = saved.optString("edit_mode", ""),
                editStrength = saved.optDouble("edit_strength", Double.NaN).toFloat(),
                cropRatioWidth = saved.optInt("crop_ratio_width", 0).takeIf { it > 0 },
                cropRatioHeight = saved.optInt("crop_ratio_height", 0).takeIf { it > 0 }
            )
        }.getOrNull()?.takeIf {
            it.width > 0 && it.height > 0 && it.steps > 0 &&
                it.guidanceScale.isFinite() && it.sampler.isNotBlank()
        }
    }

    suspend fun setSavedGenerationParameters(modelId: String, parameters: SavedGenerationParameters) {
        context.dataStore.edit { prefs ->
            val root = runCatching {
                org.json.JSONObject(prefs[Keys.MODEL_GENERATION_PARAMETERS_JSON] ?: "{}")
            }.getOrDefault(org.json.JSONObject())

            val modelSettings = org.json.JSONObject().apply {
                put("width", parameters.width)
                put("height", parameters.height)
                put("steps", parameters.steps)
                put("guidance_scale", parameters.guidanceScale.toDouble())
                put("seed_text", parameters.seedText)
                put("use_random_seed", parameters.useRandomSeed)
                put("sampler", parameters.sampler)
                put("quality_mode", parameters.qualityMode)
                put("edit_mode", parameters.editMode)
                put("edit_strength", parameters.editStrength.toDouble())
                parameters.cropRatioWidth?.let { put("crop_ratio_width", it) }
                parameters.cropRatioHeight?.let { put("crop_ratio_height", it) }
            }
            root.put(modelId, modelSettings)
            prefs[Keys.MODEL_GENERATION_PARAMETERS_JSON] = root.toString()
        }
    }

    suspend fun setSaveChatHistoryEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SAVE_CHAT_HISTORY] = enabled }
    }

    suspend fun setEnableAppPromptKeywordFilter(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ENABLE_APP_KEYWORD_FILTER] = enabled }
    }

    suspend fun setCustomBlockedKeywordsCsv(csv: String) {
        context.dataStore.edit { it[Keys.CUSTOM_BLOCKED_KEYWORDS] = csv }
    }

    suspend fun setDefaultNegativePromptText(text: String) {
        context.dataStore.edit { it[Keys.DEFAULT_NEGATIVE_PROMPT_TEXT] = text.trim() }
    }

    suspend fun setAutoAppendDefaultNegativePrompt(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_APPEND_DEFAULT_NEGATIVE] = enabled }
    }

    suspend fun setAutoInjectWorkspaceStyleRules(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_INJECT_WORKSPACE_RULES] = enabled }
    }

    suspend fun setAutoRewritePromptInResearchMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_REWRITE_RESEARCH_PROMPT] = enabled }
    }

    suspend fun setEnforceHardwareSafeParameterBounds(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ENFORCE_SAFE_PARAM_BOUNDS] = enabled }
    }

    suspend fun setAutoRetrieveMemoryRag(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_RETRIEVE_MEMORY_RAG] = enabled }
    }

    suspend fun setAutoExtractFactsFromChat(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_EXTRACT_FACTS_FROM_CHAT] = enabled }
    }

    @Volatile
    var enableExperienceMemory: Boolean = true

    suspend fun setEnableExperienceMemory(enabled: Boolean) {
        enableExperienceMemory = enabled
        context.dataStore.edit { it[Keys.ENABLE_EXPERIENCE_MEMORY] = enabled }
    }

    suspend fun setAutoRetryOnQualityFail(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_RETRY_QUALITY_FAIL] = enabled }
    }

    suspend fun setMaxQualityRetries(retries: Int) {
        context.dataStore.edit { it[Keys.MAX_QUALITY_RETRIES] = retries.coerceIn(0, 2) }
    }
}

