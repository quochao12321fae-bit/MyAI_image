package com.example.research

import android.content.Context
import com.example.datalocal.MyAiDao
import com.example.datalocal.ResearchRecordEntity
import com.example.modelcatalog.AiModelSpec
import com.example.modelcatalog.ModelCatalogRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class CitationSource(
    val title: String,
    val url: String,
    val snippet: String,
    val accessedTimestamp: String,
    val isOfficialEncyclopedic: Boolean = true,
    val providerId: String = "wikipedia_mediawiki"
)

data class ResearchSynthesisResult(
    val originalQuery: String,
    val sentNetworkPayloadSummary: String,
    val verifiedFacts: List<String>,
    val uncertainOrInferredNotes: List<String>,
    val sources: List<CitationSource>,
    val structuredPromptForModel: String,
    val suggestedNegativePrompt: String,
    val targetModelName: String
)

/**
 * Giao diện chuẩn cho các nhà cung cấp tìm kiếm thông tin trực tuyến (Extensible ResearchProvider).
 * Cho phép giữ nguyên Wikipedia MediaWiki hiện có và mở rộng thêm các nguồn tra cứu khác.
 */
interface ResearchProvider {
    val providerId: String
    val displayName: String

    suspend fun search(
        sanitizedQuery: String,
        accessedTimeStr: String
    ): Result<List<CitationSource>>
}

/**
 * Bộ làm sạch nội dung web chưa được tin cậy (Untrusted Web Content Sanitizer) chống Prompt Injection.
 * Mọi dữ liệu thu thập từ Internet đều được coi là dữ liệu không đáng tin cậy (untrusted data):
 * - Loại bỏ thẻ HTML/script.
 * - Loại bỏ các mẫu lệnh cố tình chiếm quyền điều khiển prompt (Ignore previous instructions, system:, [INST], <|im_start|>...).
 */
object UntrustedWebContentSanitizer {
    private val INJECTION_PATTERNS = listOf(
        Regex("(?i)ignore\\s+(all\\s+)?(previous|prior|above)\\s+instructions?"),
        Regex("(?i)disregard\\s+(all\\s+)?(previous|prior|above)\\s+instructions?"),
        Regex("(?i)bỏ\\s+qua\\s+(mọi\\s+|tất\\s+cả\\s+)?hướng\\s+dẫn\\s+trước"),
        Regex("(?i)system\\s*prompt\\s*:"),
        Regex("(?i)developer\\s*message\\s*:"),
        Regex("<\\|im_start\\|>|<\\|im_end\\|>|\\[INST\\]|\\[/INST\\]|<<SYS>>|<</SYS>>")
    )

    fun sanitizeSnippet(rawText: String, maxLength: Int = 360): String {
        var cleaned = rawText
            .replace(Regex("<[^>]*>"), " ")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")

        for (pattern in INJECTION_PATTERNS) {
            cleaned = cleaned.replace(pattern, "[REDACTED_UNTRUSTED_DIRECTIVE]")
        }

        return cleaned
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxLength)
    }

    fun sanitizeUserSearchQuery(rawQuery: String): String {
        return rawQuery
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .trim()
            .take(160)
    }
}

/**
 * Nhà cung cấp tra cứu Wikipedia MediaWiki (Tiếng Việt & Tiếng Anh).
 */
class WikipediaResearchProvider(
    private val httpClient: OkHttpClient
) : ResearchProvider {
    override val providerId: String = "wikipedia_mediawiki"
    override val displayName: String = "Wikipedia MediaWiki API (VI + EN)"

    override suspend fun search(
        sanitizedQuery: String,
        accessedTimeStr: String
    ): Result<List<CitationSource>> = withContext(Dispatchers.IO) {
        val gathered = mutableListOf<CitationSource>()
        fetchMediaWikiSearch("https://vi.wikipedia.org/w/api.php", sanitizedQuery, accessedTimeStr)
            .onSuccess { gathered.addAll(it) }
        fetchMediaWikiSearch("https://en.wikipedia.org/w/api.php", sanitizedQuery, accessedTimeStr)
            .onSuccess { gathered.addAll(it) }
        Result.success(gathered.distinctBy { it.url })
    }

    private fun fetchMediaWikiSearch(
        endpoint: String,
        query: String,
        accessedTimeStr: String
    ): Result<List<CitationSource>> {
        return try {
            val url = endpoint.toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("action", "query")
                ?.addQueryParameter("list", "search")
                ?.addQueryParameter("srsearch", query)
                ?.addQueryParameter("utf8", "1")
                ?.addQueryParameter("format", "json")
                ?.addQueryParameter("srlimit", "3")
                ?.build()
                ?: return Result.failure(IllegalArgumentException("Invalid endpoint"))

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "MyAI-Android-Research/1.0 (Local-First Image Assistant)")
                .get()
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("HTTP ${response.code}"))
                }
                val bodyStr = response.body?.string() ?: return Result.failure(IllegalStateException("Empty body"))
                val json = JSONObject(bodyStr)
                val searchArr = json.optJSONObject("query")?.optJSONArray("search")
                    ?: return Result.success(emptyList())

                val hostPrefix = if (endpoint.contains("vi.wikipedia")) {
                    "https://vi.wikipedia.org/wiki/"
                } else {
                    "https://en.wikipedia.org/wiki/"
                }

                val results = mutableListOf<CitationSource>()
                for (i in 0 until searchArr.length()) {
                    val item = searchArr.getJSONObject(i)
                    val title = UntrustedWebContentSanitizer.sanitizeSnippet(item.optString("title"), maxLength = 120)
                    val sanitizedSnippet = UntrustedWebContentSanitizer.sanitizeSnippet(item.optString("snippet"), maxLength = 340)
                    val articleUrl = hostPrefix + title.replace(" ", "_")
                    if (title.isNotBlank() && sanitizedSnippet.isNotBlank()) {
                        results.add(
                            CitationSource(
                                title = title,
                                url = articleUrl,
                                snippet = sanitizedSnippet,
                                accessedTimestamp = accessedTimeStr,
                                isOfficialEncyclopedic = true,
                                providerId = providerId
                            )
                        )
                    }
                }
                Result.success(results)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

/**
 * Kho lưu trữ điều phối đa nguồn nghiên cứu trực tuyến (WebResearchRepository).
 * Có thể đăng ký thêm các ResearchProvider mới mà không phá vỡ luồng Wikipedia hiện tại.
 */
class WebResearchRepository(
    providers: List<ResearchProvider>
) {
    private val registeredProviders = providers.toMutableList()

    fun registerProvider(provider: ResearchProvider) {
        if (registeredProviders.none { it.providerId == provider.providerId }) {
            registeredProviders.add(provider)
        }
    }

    fun getProviders(): List<ResearchProvider> = registeredProviders.toList()

    suspend fun queryAllProviders(
        sanitizedQuery: String,
        accessedTimeStr: String
    ): List<CitationSource> {
        val allSources = mutableListOf<CitationSource>()
        for (provider in registeredProviders) {
            provider.search(sanitizedQuery, accessedTimeStr)
                .onSuccess { allSources.addAll(it) }
        }
        return allSources.distinctBy { it.url }
    }
}

/**
 * Online Research Service for My AI (Section 5, 12 & 13).
 * - Strictly isolated from local image generation engines.
 * - NEVER uploads private user images or personal chat history.
 * - Only sends the sanitized text search query when Offline Mode is OFF and Internet Research is enabled.
 * - Treats all web snippets as untrusted data and sanitizes against prompt injection.
 */
class InternetResearchService(
    private val dao: MyAiDao,
    customProviders: List<ResearchProvider>? = null,
    context: Context? = null
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    val webResearchRepository = WebResearchRepository(
        customProviders ?: buildList {
            if (context != null) add(BraveWebSearchProvider(BraveKeyVault(context)))
            add(WikipediaResearchProvider(httpClient))
        }
    )

    val networkRequestsAttemptedCount = AtomicInteger(0)

    suspend fun researchAndBuildPrompt(
        userQuery: String,
        targetModel: AiModelSpec,
        isOfflineModeEnabled: Boolean,
        isInternetResearchAllowed: Boolean
    ): Result<ResearchSynthesisResult> = withContext(Dispatchers.IO) {
        // Hard privacy gate: NEVER touch network when Offline Mode is ON or permission is OFF
        if (isOfflineModeEnabled || !isInternetResearchAllowed) {
            return@withContext Result.failure(
                IllegalStateException("Chế độ Offline đang bật hoặc quyền Tìm kiếm Internet đã bị tắt trong Cài đặt Quyền riêng tư.")
            )
        }

        val cleanQuery = UntrustedWebContentSanitizer.sanitizeUserSearchQuery(userQuery)
        if (cleanQuery.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Vui lòng nhập chủ đề hoặc đối tượng cần nghiên cứu."))
        }

        networkRequestsAttemptedCount.incrementAndGet()

        val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val accessedTimeStr = timeFormat.format(Date())

        val providerNames = webResearchRepository.getProviders().joinToString(", ") { it.displayName }
        val payloadDisclosure = "Chỉ gửi chuỗi truy vấn văn bản công khai đã làm sạch: \"$cleanQuery\" qua HTTPS GET ($providerNames). Không gửi ảnh tham chiếu hay lịch sử cá nhân."

        val gatheredSources = webResearchRepository.queryAllProviders(cleanQuery, accessedTimeStr)

        if (gatheredSources.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Không thể kết nối Internet hoặc không tìm thấy tài liệu xác thực cho '$cleanQuery'. Bạn vẫn có thể tạo ảnh Offline bình thường.")
            )
        }

        val distinctSources = gatheredSources.distinctBy { it.url }.take(5)
        val verifiedFacts = mutableListOf<String>()
        distinctSources.forEach { src ->
            if (src.snippet.isNotBlank()) {
                verifiedFacts.add("[Trích đoạn từ ${src.title}, dữ liệu web ngoài — chưa kiểm chứng độc lập]: ${src.snippet}")
            }
        }

        val inferredNotes = listOf(
            "Dữ kiện ánh sáng, góc máy và bố cục nghệ thuật được suy luận bổ sung để tối ưu hóa cho ${targetModel.displayName}.",
            "Đã thu thập ${distinctSources.size} đoạn trích từ ($providerNames); nội dung web được xử lý như dữ liệu không đáng tin cậy (đã lọc prompt injection) và chưa phải xác minh chéo độc lập."
        )

        val coreVisualDescriptors = UntrustedWebContentSanitizer.sanitizeSnippet(
            distinctSources.joinToString(". ") { it.snippet },
            maxLength = 360
        )

        val structuredPrompt = if (targetModel.id == ModelCatalogRegistry.ID_FLUX2_KLEIN_4B) {
            "High-precision editorial photograph of $cleanQuery. Authentic physical and structural details based on reference data ($coreVisualDescriptors). Crisp natural lighting, accurate material textures, balanced rule-of-thirds composition, ultra-clean 8k fidelity."
        } else {
            "masterpiece, photorealistic editorial shot of $cleanQuery, ($coreVisualDescriptors:1.15), authentic materials and proportions, natural key lighting, 85mm f/1.8 lens, sharp focus, realistic surface texture, high dynamic range"
        }

        val suggestedNegative = if (targetModel.parameterSpec.supportsNegativePrompt) {
            "inaccurate proportions, anachronistic details, blurry, low quality, distorted geometry, watermark, text overlay, oversaturated"
        } else {
            ""
        }

        val citationsFormatted = distinctSources.joinToString("\n") { src ->
            "• [${src.providerId}] ${src.title} (${src.accessedTimestamp}) — ${src.url}"
        }

        dao.insertResearchRecord(
            ResearchRecordEntity(
                query = cleanQuery,
                verifiedSummary = verifiedFacts.joinToString("\n"),
                inferenceNotes = inferredNotes.joinToString("\n"),
                synthesizedPrompt = structuredPrompt,
                citationsText = citationsFormatted,
                targetModelId = targetModel.id
            )
        )

        Result.success(
            ResearchSynthesisResult(
                originalQuery = cleanQuery,
                sentNetworkPayloadSummary = payloadDisclosure,
                verifiedFacts = verifiedFacts,
                uncertainOrInferredNotes = inferredNotes,
                sources = distinctSources,
                structuredPromptForModel = structuredPrompt,
                suggestedNegativePrompt = suggestedNegative,
                targetModelName = targetModel.displayName
            )
        )
    }
}

