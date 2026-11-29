package com.example.llm

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Trạng thái runtime của mô hình ngôn ngữ cục bộ (Local Conversational LLM).
 *
 * QUAN TRỌNG:
 * - Tách biệt hoàn toàn với ImageGenerationEngine (diffusion/DiT tạo ảnh).
 * - Không nhầm lẫn file `llm.gguf` bên trong gói model tạo ảnh DiT (chỉ đóng vai trò text encoder
 *   cho diffusion) với một Local Conversational LLM thực thụ dùng để trò chuyện, suy luận hoặc tóm tắt.
 * - Khi chưa cài runtime/model LLM cục bộ, hệ thống phải báo đúng `NOT_INSTALLED` hoặc `UNAVAILABLE`,
 *   tuyệt đối không trả lời giả lập như thể có LLM đang chạy.
 */
enum class LlmRuntimeStatus(val labelVi: String) {
    NOT_INSTALLED("Chưa cài đặt model ngôn ngữ (LLM)"),
    UNAVAILABLE("Thiếu runtime native GGUF/QNN LLM"),
    LOADING("Đang nạp trọng số LLM vào RAM/NPU"),
    READY("Sẵn sàng suy luận cục bộ"),
    ERROR("Lỗi khởi tạo Local LLM")
}

/**
 * Các năng lực của Local Language Model.
 */
enum class LlmCapability(val labelVi: String) {
    CHAT("Trò chuyện đa lượt (Conversational Chat)"),
    INTENT_UNDERSTANDING("Phân tích yêu cầu & trích xuất tham số"),
    REASONING("Suy luận cục bộ (On-device Reasoning)"),
    PROMPT_ENHANCEMENT("Cải thiện & mở rộng Prompt tạo ảnh"),
    SUMMARIZATION("Tóm tắt hội thoại & trích xuất sự kiện bộ nhớ (Memory Facts)")
}

/**
 * Đặc tả một mô hình ngôn ngữ cục bộ (GGUF / QNN GenAI) tách biệt với danh mục model tạo ảnh.
 */
data class LocalLlmModelSpec(
    val id: String,
    val displayName: String,
    val family: String,
    val quantization: String,
    val parameterCountBillions: Float,
    val expectedFileName: String,
    val expectedSizeBytes: Long,
    val contextLength: Int,
    val supportsNpuQnn: Boolean,
    val descriptionVi: String
)

/**
 * Trạng thái chẩn đoán tổng thể của kiến trúc Local LLM.
 */
data class LocalLlmDiagnostics(
    val status: LlmRuntimeStatus,
    val activeModelSpec: LocalLlmModelSpec?,
    val installedWeightFile: File?,
    val nativeRuntimeLibraryPresent: Boolean,
    val statusDetailVi: String,
    val supportedCapabilities: Set<LlmCapability> = LlmCapability.entries.toSet()
)

/**
 * Kết quả cải thiện prompt hoặc tóm tắt hội thoại.
 * Phân biệt rõ kết quả từ mô hình ngôn ngữ thực (`GENERATED_BY_LOCAL_LLM`)
 * với bộ trợ giúp quy tắc/trích xuất cục bộ (`EXTRACTIVE_RULE_BASED_FALLBACK`) khi chưa có LLM.
 */
enum class TextProcessingOrigin(val badgeVi: String) {
    GENERATED_BY_LOCAL_LLM("Sinh bởi Local LLM"),
    EXTRACTIVE_RULE_BASED_FALLBACK("Trích xuất quy tắc (Chưa cài Local LLM)")
}

data class LlmTextResult(
    val text: String,
    val origin: TextProcessingOrigin,
    val runtimeStatus: LlmRuntimeStatus,
    val noticeVi: String
)

/**
 * Giao diện chuẩn cho Local Language Model trên thiết bị.
 * Tách biệt rõ ràng với `ImageGenerationEngine` (Local Dream diffusion).
 */
interface LocalLanguageModel {
    val diagnosticsFlow: StateFlow<LocalLlmDiagnostics>

    fun refreshDiagnostics(): LocalLlmDiagnostics

    fun getRecommendedModels(): List<LocalLlmModelSpec>

    /**
     * Cải thiện prompt tạo ảnh. Nếu LLM chưa được cài đặt, trả về gợi ý cấu trúc dựa trên quy tắc
     * và gắn nhãn rõ ràng `EXTRACTIVE_RULE_BASED_FALLBACK` (không giả lập câu trả lời AI).
     */
    suspend fun enhanceImagePrompt(
        rawPrompt: String,
        retrievedMemoryContext: String = ""
    ): LlmTextResult

    /**
     * Tóm tắt cuộc trò chuyện để lưu vào `conversation_summaries`.
     * Khi LLM chưa sẵn sàng, thực hiện tóm tắt trích xuất (extractive summary) trung thực từ các lượt lời.
     */
    suspend fun summarizeConversation(
        messages: List<Pair<String, String>>,
        maxBulletPoints: Int = 5
    ): LlmTextResult

    /**
     * Trích xuất các sự kiện/sở thích đáng nhớ từ tin nhắn người dùng.
     */
    suspend fun extractMemoryFactsFromText(
        userText: String
    ): List<String>
}

/**
 * Triển khai thực tế kiểm tra trạng thái file trọng số LLM và thư viện native `libllama_jni.so` / `libqnn_genai.so`.
 * Không bao giờ giả lập hội thoại LLM khi thiếu thư viện native hoặc trọng số.
 */
class OnDeviceLocalLlmService(
    private val context: Context
) : LocalLanguageModel {

    companion object {
        val RECOMMENDED_LLM_MODELS = listOf(
            LocalLlmModelSpec(
                id = "qwen2.5_3b_instruct_q4_k_m",
                displayName = "Qwen 2.5 3B Instruct (Q4_K_M GGUF)",
                family = "Qwen 2.5",
                quantization = "Q4_K_M",
                parameterCountBillions = 3.09f,
                expectedFileName = "qwen2.5-3b-instruct-q4_k_m.gguf",
                expectedSizeBytes = 1_930_000_000L,
                contextLength = 8192,
                supportsNpuQnn = false,
                descriptionVi = "Mô hình ngôn ngữ nhẹ cho trò chuyện, tóm tắt hội thoại và mở rộng prompt tạo ảnh."
            ),
            LocalLlmModelSpec(
                id = "llama_3.2_3b_instruct_qnn_htp",
                displayName = "Llama 3.2 3B Instruct (Snapdragon NPU / GGUF)",
                family = "Llama 3.2",
                quantization = "INT4 / Q4_K_M",
                parameterCountBillions = 3.21f,
                expectedFileName = "llama-3.2-3b-instruct-q4_k_m.gguf",
                expectedSizeBytes = 2_020_000_000L,
                contextLength = 8192,
                supportsNpuQnn = true,
                descriptionVi = "Mô hình ngôn ngữ tối ưu cho Snapdragon 8 Elite Gen 5 hỗ trợ RAG bộ nhớ cá nhân."
            )
        )

        private val CANDIDATE_NATIVE_LIBS = listOf(
            "libllama_jni.so",
            "libggml_android.so",
            "libqnn_genai_transformer.so"
        )
    }

    private val llmDirectory: File
        get() = File(context.filesDir, "llm_models").apply { if (!exists()) mkdirs() }

    private val _diagnosticsFlow = MutableStateFlow(computeDiagnostics())
    override val diagnosticsFlow: StateFlow<LocalLlmDiagnostics> = _diagnosticsFlow.asStateFlow()

    override fun refreshDiagnostics(): LocalLlmDiagnostics {
        val updated = computeDiagnostics()
        _diagnosticsFlow.value = updated
        return updated
    }

    override fun getRecommendedModels(): List<LocalLlmModelSpec> = RECOMMENDED_LLM_MODELS

    private fun computeDiagnostics(): LocalLlmDiagnostics {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir ?: "")
        val hasNativeRuntime = CANDIDATE_NATIVE_LIBS.any { File(nativeDir, it).exists() }

        val installedSpecAndFile = RECOMMENDED_LLM_MODELS.firstNotNullOfOrNull { spec ->
            val f = File(llmDirectory, spec.expectedFileName)
            if (f.exists() && f.isFile && f.length() > 64L * 1024L * 1024L) {
                spec to f
            } else {
                null
            }
        } ?: llmDirectory.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".gguf", ignoreCase = true) && it.length() > 64L * 1024L * 1024L
        }?.let { customFile ->
            LocalLlmModelSpec(
                id = "custom_local_gguf",
                displayName = customFile.nameWithoutExtension,
                family = "Custom GGUF",
                quantization = "GGUF",
                parameterCountBillions = (customFile.length().toFloat() / 1_000_000_000f).coerceAtLeast(0.5f),
                expectedFileName = customFile.name,
                expectedSizeBytes = customFile.length(),
                contextLength = 4096,
                supportsNpuQnn = false,
                descriptionVi = "File trọng số GGUF cục bộ trong thư mục llm_models."
            ) to customFile
        }

        return when {
            installedSpecAndFile == null && !hasNativeRuntime -> LocalLlmDiagnostics(
                status = LlmRuntimeStatus.NOT_INSTALLED,
                activeModelSpec = null,
                installedWeightFile = null,
                nativeRuntimeLibraryPresent = false,
                statusDetailVi = "Chưa cài đặt trọng số LLM độc lập (.gguf) trong files/llm_models và chưa tích hợp thư viện JNI LLM. " +
                    "Lưu ý: file llm.gguf trong gói model DiT chỉ là text encoder cho tạo ảnh, không phải chatbot LLM."
            )
            installedSpecAndFile != null && !hasNativeRuntime -> LocalLlmDiagnostics(
                status = LlmRuntimeStatus.UNAVAILABLE,
                activeModelSpec = installedSpecAndFile.first,
                installedWeightFile = installedSpecAndFile.second,
                nativeRuntimeLibraryPresent = false,
                statusDetailVi = "Đã phát hiện trọng số ${installedSpecAndFile.second.name}, nhưng chưa có thư viện native JNI LLM (${CANDIDATE_NATIVE_LIBS.joinToString()})."
            )
            installedSpecAndFile == null && hasNativeRuntime -> LocalLlmDiagnostics(
                status = LlmRuntimeStatus.NOT_INSTALLED,
                activeModelSpec = null,
                installedWeightFile = null,
                nativeRuntimeLibraryPresent = true,
                statusDetailVi = "Thư viện native LLM đã có mặt nhưng chưa có file trọng số .gguf trong files/llm_models."
            )
            else -> LocalLlmDiagnostics(
                // Native file + GGUF presence is not proof that a JNI inference runner exists.
                status = LlmRuntimeStatus.UNAVAILABLE,
                activeModelSpec = installedSpecAndFile!!.first,
                installedWeightFile = installedSpecAndFile.second,
                nativeRuntimeLibraryPresent = true,
                statusDetailVi = "Đã thấy file model và thư viện, nhưng chưa có adapter JNI LLM đã được kiểm thử. " +
                    "Trạng thái chỉ chứng minh có file, chưa chứng minh suy luận hoạt động."
            )
        }
    }

    override suspend fun enhanceImagePrompt(
        rawPrompt: String,
        retrievedMemoryContext: String
    ): LlmTextResult {
        val diag = refreshDiagnostics()
        val trimmed = rawPrompt.trim()
        if (trimmed.isEmpty()) {
            return LlmTextResult(
                text = "",
                origin = TextProcessingOrigin.EXTRACTIVE_RULE_BASED_FALLBACK,
                runtimeStatus = diag.status,
                noticeVi = "Prompt trống."
            )
        }

        val memorySuffix = if (retrievedMemoryContext.isNotBlank()) {
            ", incorporating personal context ($retrievedMemoryContext)"
        } else {
            ""
        }
        val structuredPrompt = buildString {
            append(trimmed)
            append(memorySuffix)
            if (!trimmed.contains("lighting", ignoreCase = true) && !trimmed.contains("ánh sáng", ignoreCase = true)) {
                append(", natural balanced lighting, sharp focus, high detail")
            }
        }

        return LlmTextResult(
            text = structuredPrompt,
            origin = TextProcessingOrigin.EXTRACTIVE_RULE_BASED_FALLBACK,
            runtimeStatus = diag.status,
            noticeVi = "Đang dùng bộ ghép từ khóa/ngữ cảnh quy tắc vì Local LLM ở trạng thái: ${diag.status.labelVi}."
        )
    }

    override suspend fun summarizeConversation(
        messages: List<Pair<String, String>>,
        maxBulletPoints: Int
    ): LlmTextResult {
        val diag = refreshDiagnostics()
        if (messages.isEmpty()) {
            return LlmTextResult(
                text = "Chưa có tin nhắn để tóm tắt.",
                origin = TextProcessingOrigin.EXTRACTIVE_RULE_BASED_FALLBACK,
                runtimeStatus = diag.status,
                noticeVi = diag.statusDetailVi
            )
        }

        val bullets = messages
            .asSequence()
            .map { (role, content) ->
                val clean = content.replace(Regex("\\s+"), " ").trim()
                val snippet = if (clean.length > 140) clean.take(137) + "..." else clean
                "• [$role] $snippet"
            }
            .distinct()
            .take(maxBulletPoints.coerceAtLeast(1))
            .joinToString("\n")

        return LlmTextResult(
            text = bullets,
            origin = TextProcessingOrigin.EXTRACTIVE_RULE_BASED_FALLBACK,
            runtimeStatus = diag.status,
            noticeVi = "Tóm tắt trích xuất trực tiếp (Extractive Summary) — Local LLM: ${diag.status.labelVi}."
        )
    }

    override suspend fun extractMemoryFactsFromText(userText: String): List<String> {
        val clean = userText.trim()
        if (clean.length < 8) return emptyList()

        val sentences = clean.split(Regex("[.!?\n]+"))
            .map { it.trim() }
            .filter { it.length in 8..240 }

        val memoryTriggers = listOf(
            "tôi thích", "mình thích", "tôi muốn", "phong cách", "luôn dùng",
            "ghi nhớ", "nhớ rằng", "dự án", "project", "ưu tiên", "không thích",
            "i prefer", "i like", "always use", "style", "remember that"
        )

        val matched = sentences.filter { sentence ->
            memoryTriggers.any { trigger -> sentence.contains(trigger, ignoreCase = true) }
        }

        return if (matched.isNotEmpty()) {
            matched.distinct().take(3)
        } else {
            emptyList()
        }
    }
}
