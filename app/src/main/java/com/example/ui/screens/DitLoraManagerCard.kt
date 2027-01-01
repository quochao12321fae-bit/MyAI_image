package com.example.ui.screens

import com.example.ui.components.MyAiIcons
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import android.widget.Toast
import com.example.datalocal.DitLoraRepository
import com.example.datalocal.DitLoraIdentity
import com.example.datalocal.KreaLoras
import com.example.datalocal.Klein4Adapters
import com.example.datalocal.Klein9Adapters
import com.example.datalocal.CyberXlLoras
import com.example.datalocal.AbsoluteLoras
import com.example.datalocal.ZImageAdapters
import com.example.datalocal.Qwen21Adapters
import com.example.datalocal.ManagedDitLora
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import org.json.JSONObject

private val ANATOMY_LORA_FILE_NAMES = setOf(
    "genitalia-anatomy-2.1-v1.safetensors",
    "femalenudityhelper_-_qwen_2.1.safetensors",
    "qwen21_fullbody_pass2_fp16.safetensors",
    "fullbody_pass2_fp16.safetensors",
    "qwen21_fullbody.safetensors",
    "qwen21_fullbody_pass2.safetensors",
    "pussy_concepts_qwen_image_2.1.safetensors",
    "nsfw_qwen_21.safetensors",
    "tumblr_2.1_v3.safetensors",
    "Remove_Clothing_Censor.safetensors"
)

private fun isAnatomyLoraFile(fileName: String): Boolean {
    if (DitLoraIdentity.isF23g(fileName)) return true
    val normalized = fileName.lowercase()
    if (normalized in ANATOMY_LORA_FILE_NAMES) return true
    val duplicate = Regex("^(.*)_([1-9][0-9]*)\\.safetensors$").matchEntire(normalized)
    val base = duplicate?.groupValues?.get(1)?.plus(".safetensors")
    return base in ANATOMY_LORA_FILE_NAMES
}

private data class DitLoraDownloadProgress(
    val fileName: String,
    val downloadedBytes: Long,
    val totalBytes: Long
) {
    val percent: Int? get() = if (totalBytes > 0L)
        ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else null
}

private fun DitLoraCatalogEntry.supportsModel(id: String, family: String) =
    family in modelIds || id in modelIds

internal data class DitLoraCatalogEntry(
    val category: String,
    val title: String,
    val fileName: String,
    val fileInfo: String,
    val description: String,
    val downloadUrl: String? = null,
    val fallbackDownloadUrls: List<String> = emptyList(),
    val infoUrl: String? = null,
    val initialStrength: Float = 1.0f,
    val modelIds: Set<String> = emptySet(),
    val sha256: String? = null,
    val moderationLabel: String = "Chưa xác minh · phụ thuộc model và ứng dụng",
    val installedNamePrefixes: List<String> = emptyList(),
    val sourceActionLabel: String = "Mở trang nguồn",
    val collections: Set<String> = emptySet(),
    val supportingAssetUrl: String? = null,
    val supportingAssetLabel: String? = null
)

/**
 * Catalog entries are curated per model architecture. Entries without a
 * public direct weight URL are source/manual-import only and are never downloaded as weights.
 */
internal val DIT_LORA_CATALOG = listOf(
    DitLoraCatalogEntry(
        category = "Chân thật và chi tiết",
        title = "Realistic Snapshot",
        fileName = "zimage-realistic-snapshot.safetensors",
        fileInfo = "Civitai · ZIT v5 (Real Life) · 162 MiB · SHA-256",
        description = "Ảnh chụp điện thoại với ánh sáng tự nhiên.",
        downloadUrl = "https://civitai.com/api/download/models/2617751?type=Model&format=SafeTensor",
        infoUrl = "https://civitai.com/models/2268008?modelVersionId=2617751",
        sha256 = "182d7f92475b8d7f792203127738d31270403e86e007fdc7792d324a3406e556",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · Chân thật và chi tiết · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "Chân thật và chi tiết",
        title = "Radiant Realism Pro",
        fileName = "zimage-radiant-realism-pro.safetensors",
        fileInfo = "Civitai · Z-Image Turbo Radiant v2 · 162 MiB · SHA-256",
        description = "Phong cách ảnh chụp chân thực.",
        downloadUrl = "https://civitai.com/api/download/models/2812128?type=Model&format=SafeTensor",
        infoUrl = "https://civitai.com/models/2395852?modelVersionId=2812128",
        sha256 = "5e81682d15ea377be187f8ff7f8a894c9242696bf7cec2746560d056fc340cc8",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · Chân thật và chi tiết · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "Chân thật và chi tiết",
        title = "GrainScape UltraReal",
        fileName = "grainscape_zimage.safetensors",
        fileInfo = "Hugging Face · 85 MB · SHA-256",
        description = "Tông phim và hạt ảnh.",
        downloadUrl = "https://huggingface.co/Danrisi/GrainScape_UltraReal_ZImage/resolve/main/grainscape_zimage.safetensors",
        infoUrl = "https://huggingface.co/Danrisi/GrainScape_UltraReal_ZImage",
        sha256 = "cd581ff44fbdac43515807e08cdb78e05eb8f9cafe0f25a96800467a77ed268b",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · Chân thật và chi tiết · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "Chân thật và chi tiết",
        title = "Z-Image Turbo Realism",
        fileName = "zimage-turbo-realism.safetensors",
        fileInfo = "Hugging Face · 85 MB · SHA-256",
        description = "Tăng độ chân thực cho ảnh.",
        downloadUrl = "https://huggingface.co/suayptalha/Z-Image-Turbo-Realism-LoRA/resolve/main/pytorch_lora_weights.safetensors",
        infoUrl = "https://huggingface.co/suayptalha/Z-Image-Turbo-Realism-LoRA",
        sha256 = "b38b074964f1f6564c22fee42125accd7a218a916966b5d0f0b2f63d4939c2f7",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · Chân thật và chi tiết · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "18+ · NSFW",
        title = "NSFW MASTER Z-Image Turbo V2",
        fileName = "zimage-master-v2.safetensors",
        fileInfo = "Civitai · Z-Image Turbo V2 · 593 MiB · SHA-256",
        description = "Chỉ dùng bản V2 cho Z-Image Turbo.",
        downloadUrl = "https://civitai.com/api/download/models/2904324?type=Model&format=SafeTensor",
        infoUrl = "https://civitai.com/models/667086?modelVersionId=2904324",
        sha256 = "36320cddae030103ff72b43c2878cb6659079bb7b742b9e90a94b5f9d6b6d33d",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · 18+ · NSFW · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "18+ · NSFW",
        title = "Z-IMAGE Beauty Girl",
        fileName = "zimage-beauty-girl.safetensors",
        fileInfo = "Civitai · v1.0 · 162 MiB · SHA-256",
        description = "LoRA phong cách nhân vật.",
        downloadUrl = "https://civitai.com/api/download/models/2475289?type=Model&format=SafeTensor",
        infoUrl = "https://civitai.com/models/2198417?modelVersionId=2475289",
        sha256 = "0c185be066087e4cdc788ed3a14c21ae438d640d8752c3243e09dfb4008ce216",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · 18+ · NSFW · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "18+ · NSFW",
        title = "Ahegao",
        fileName = "zimage-ahegao.safetensors",
        fileInfo = "Civitai · v1.0 · 162 MiB · SHA-256",
        description = "LoRA biểu cảm.",
        downloadUrl = "https://civitai.com/api/download/models/2452458?type=Model&format=SafeTensor",
        infoUrl = "https://civitai.com/models/2177862?modelVersionId=2452458",
        sha256 = "e658d7e4e4b28b21769e87f5d7bd24966d313a74ecf6a57783b1990bceeaa622",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · 18+ · NSFW · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "18+ · NSFW",
        title = "Miu Z-Image Turbo",
        fileName = "zit-miu_000003000.safetensors",
        fileInfo = "Hugging Face · 85 MB · SHA-256",
        description = "LoRA nhận diện người thật. Chỉ sử dụng khi có sự đồng ý.",
        downloadUrl = "https://huggingface.co/rachel-luxangel-ai/miu-z-image-turbo-lora/resolve/main/zit-miu_000003000.safetensors",
        infoUrl = "https://huggingface.co/rachel-luxangel-ai/miu-z-image-turbo-lora",
        sha256 = "147b24063cf17236786a2072cad4c20e7f63152010e4656e88d47edd2a86dd75",
        initialStrength = 0.8f,
        modelIds = setOf("z_image_turbo"),
        moderationLabel = "Z-Image Turbo · 18+ · NSFW · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "Thử nghiệm",
        title = "NSFW Qwen LoRA — BF16",
        fileName = "NSFW Qwen Lora.safetensors",
        fileInfo = "159.44 MB · BF16 · rank 32 · 192 transformer targets · Base thử nghiệm",
        description = "LoRA cộng đồng cho Qwen Image 2.1. Nguồn công bố BF16, rank 32 và 192 transformer targets. MyAI cho tải và quản lý trực tiếp nhưng đánh dấu THỬ NGHIỆM: chưa xác minh tensor coverage và chất lượng inference trên backend/quantization của thiết bị; không tự động bật sau tải. Bắt đầu strength thấp và kiểm tra báo cáo tensor trước khi sử dụng lâu dài.",
        downloadUrl = "https://huggingface.co/f23gg/NSFW-LORA-Qwen-Image-2.1/resolve/main/NSFW%20Qwen%20Lora.safetensors?download=true",
        infoUrl = "https://huggingface.co/f23gg/NSFW-LORA-Qwen-Image-2.1",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo"),
        sha256 = "c29f503f3515877882fd6b10f6849c78a4f2337c09021f4bd4b93d060c311aea"
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Mayradai Quality LoRA — chi tiết & ánh sáng tự nhiên",
        fileName = "Q2.1_Quality_lora.safetensors",
        fileInfo = "117 MB · rank 32 · Base-trained · thử nghiệm trên Turbo chưa xác minh",
        description = "LoRA cải thiện texture và ánh sáng. Đính chính model card: Quality được huấn luyện trên Qwen Image 2.1 Base, không phải Turbo; tác giả chưa thử inference trên Turbo. MyAI giữ trạng thái thử nghiệm, không xem là tương thích đã xác minh. Strength 1.0 theo thiết lập của tác giả. Giấy phép Qwen Research, phi thương mại.",
        downloadUrl = "https://huggingface.co/Mayradai/Qwen2.1_quality_lora/resolve/main/Q2.1_Quality_lora.safetensors?download=true",
        infoUrl = "https://huggingface.co/Mayradai/Qwen2.1_quality_lora",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Mayradai ID LoRA — giữ góc đầu khi thay mặt",
        fileName = "Q2.1_id_lora.safetensors",
        fileInfo = "59 MB · rank 16 · Turbo-trained · khuyến nghị Quality LoRA · strength 0.6",
        description = "Chuyên thay mặt/đầu trong ảnh chỉnh sửa. Tác giả huấn luyện ID trên Turbo cùng Quality LoRA ở strength 1.0; MyAI yêu cầu bật kèm Quality LoRA ở strength 1.0 để bám cấu hình tác giả. Strength ID 0.6. Chỉ dùng ảnh người đã đồng ý cho chỉnh sửa; không dùng để giả mạo hoặc quấy rối.",
        downloadUrl = "https://huggingface.co/Mayradai/Qwen2.1_quality_lora/resolve/main/Q2.1_id_lora.safetensors?download=true",
        infoUrl = "https://huggingface.co/Mayradai/Qwen2.1_quality_lora",
        initialStrength = 0.6f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "FUSAL Style + Hires Exact R56 — Base",
        fileName = "fusal-qwen-image-2.1-style-hires-exact-r56.safetensors",
        fileInfo = "Khoảng 280 MiB · rank 56 · Base-only · strength 1.0",
        description = "Anime style + chi tiết độ phân giải cao, prompt prefix: fusal style. Chỉ dành cho Qwen Image 2.1 Base; tác giả nói không khuyến nghị Turbo. Dùng riêng, 30–40 steps; không chồng với FUSAL Turbo.",
        downloadUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal/resolve/main/loras/fusal-qwen-image-2.1-style-hires-exact-r56.safetensors?download=true",
        infoUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "FUSAL Anime V3 R80 — Base",
        fileName = "fusal-qwen-image-2.1-v3-exact-r80.safetensors",
        fileInfo = "419 MB · rank 80 · Base-only · strength 0.7–1.0",
        description = "Bản FUSAL Base mới hơn, có các phong cách cel shading, gouache, watercolor và nét mực. Trigger: fusal style. Strength khởi điểm 0.7. Nên thử riêng trước khi ghép các bản FUSAL. Qwen Research License, phi thương mại.",
        downloadUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal/resolve/main/fusal-qwen-image-2.1-v3-exact-r80.safetensors?download=true",
        infoUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "FUSAL Anime V4 Preview R80 — Base",
        fileName = "fusal-qwen-image-2.1-v4-preview-r80.safetensors",
        fileInfo = "419 MB · rank 80 · Base-only · preview",
        description = "Bản preview có điều khiển pose từ ảnh tham chiếu; chưa phải bản ổn định. Nên thử riêng trước khi ghép các bản FUSAL. Strength khởi điểm 0.7.",
        downloadUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal/resolve/main/fusal-qwen-image-2.1-v4-preview-r80.safetensors?download=true",
        infoUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "Qwen2.1 Anime Consistency — Base",
        fileName = "Qwen2.1_Anime_consistency.safetensors",
        fileInfo = "168 MB · Base-only · strength 0.7",
        description = "Tăng tính nhất quán nhân vật anime khi chỉnh sửa ảnh theo character sheet 4 góc và biểu cảm. Tác giả đánh dấu experimental; kết quả chưa được bảo đảm. Chỉ công bố cho Qwen Image 2.1 Base.",
        downloadUrl = "https://huggingface.co/WarmBloodAban/Qwen-Image-2.1-LoRAs/resolve/main/Qwen2.1_Anime_consistency.safetensors?download=true",
        infoUrl = "https://huggingface.co/WarmBloodAban/Qwen-Image-2.1-LoRAs",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Anything2RealCharacters — Base",
        fileName = "Qwen2.1_Anything2RealCharacters.safetensors",
        fileInfo = "319 MB · Base-only · strength 0.7",
        description = "Chuyển nhân vật từ phong cách minh họa sang người thật, tập trung gương mặt và biểu cảm. Tác giả đề xuất strength 0.6–0.8, Euler + FlowMatchEulerDiscreteScheduler. Chỉ công bố cho Qwen Image 2.1 Base.",
        downloadUrl = "https://huggingface.co/WarmBloodAban/Qwen-Image-2.1-LoRAs/resolve/main/Qwen2.1_Anything2RealCharacters.safetensors?download=true",
        infoUrl = "https://huggingface.co/WarmBloodAban/Qwen-Image-2.1-LoRAs",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Filmstills — ảnh phim 35mm",
        fileName = "filmstills_qwen21.safetensors",
        fileInfo = "79.7 MB · Qwen Image 2.1 Base · strength 0.7",
        description = "Khung hình điện ảnh 35mm, ánh sáng tương phản và màu phim. Prompt mô tả một film still; không yêu cầu trigger word. Qwen Research License, phi thương mại.",
        downloadUrl = "https://huggingface.co/Danrisi/filmstills_qwen2.1/resolve/29242138fcc2eea95970fe7b66e6e17c4bb373a8/filmstills_qwen21.safetensors?download=true",
        infoUrl = "https://huggingface.co/Danrisi/filmstills_qwen2.1",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "NiceGirls v2 — chân dung đời thường",
        fileName = "nicegirls_v2_qwen21.safetensors",
        fileInfo = "79.7 MB · Qwen Image 2.1 Base · strength 0.6",
        description = "Thiên về chân dung nữ như ảnh chụp đời thường. Ví dụ tác giả dùng trigger l3n0v0, strength 0.6. Giấy phép chưa thể xác nhận rõ từ trang nguồn; cần xem điều kiện trước khi phát hành thương mại.",
        downloadUrl = "https://huggingface.co/Danrisi/nicegirls2_qwen2.1/resolve/main/nicegirls_v2_qwen21.safetensors?download=true",
        infoUrl = "https://huggingface.co/Danrisi/nicegirls2_qwen2.1",
        initialStrength = 0.6f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "Nick 2Anime — ảnh thật sang anime",
        fileName = "2anime-QwenImage2.1.safetensors",
        fileInfo = "83.9 MB · Base-only · image-to-image",
        description = "Chuyên chuyển ảnh người thật hoặc chân dung sang phong cách anime. MyAI đánh dấu thử nghiệm vì model card ưu tiên image-to-image, chưa xác nhận text-to-image. Strength khởi điểm 1.0. Qwen Research License, phi thương mại.",
        downloadUrl = "https://huggingface.co/NicknickAI/QwenImage2.1-2anime/resolve/main/2anime-QwenImage2.1.safetensors?download=true",
        infoUrl = "https://huggingface.co/NicknickAI/QwenImage2.1-2anime",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "Genshin TCG 2D Style — Base thử nghiệm",
        fileName = "genshintcg_style_st4000.safetensors",
        fileInfo = "159 MB · rank 32 · Base INT8 ConvRot-trained",
        description = "Phong cách minh họa game 2D với cel shading và đường nét sạch. Trigger: genshintcg_style; strength mẫu 0.8. Tác giả huấn luyện trên Qwen Image 2.1 INT8 ConvRot, nên kết quả trên checkpoint MyAI hiện tại cần kiểm tra tensor match. Apache 2.0.",
        downloadUrl = "https://huggingface.co/wesjos/Qwen-Image2.1-Genshin-2D-Lora/resolve/main/genshintcg_style_st4000.safetensors?download=true",
        infoUrl = "https://huggingface.co/wesjos/Qwen-Image2.1-Genshin-2D-Lora",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "Zenless Zone Zero Style v1.7 — Base thử nghiệm",
        fileName = "zzz_style_v1.7_4000.safetensors",
        fileInfo = "79.7 MB · rank 32 / alpha 64 · Base INT8 ConvRot",
        description = "Phong cách anime game ZZZ, trigger zzz_style hoặc zenlesszonezero; strength 0.8. Tác giả huấn luyện trên Qwen Image 2.1 INT8 ConvRot, không công bố Turbo. MyAI cho tải thử trên Base nhưng cần kiểm tra tensor match vì checkpoint huấn luyện là bản quantized ConvRot.",
        downloadUrl = "https://huggingface.co/wesjos/Qwen-Image2.1-ZenlessZoneZero-Lora/resolve/main/zzz_style_v1.7_4000.safetensors?download=true",
        infoUrl = "https://huggingface.co/wesjos/Qwen-Image2.1-ZenlessZoneZero-Lora",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Uncensored Omni v0.1 Base",
        moderationLabel = "Omni v0.1 · Base companion · strength 1.0",
        fileName = "chatrlabs-omni-lora-v0.1-bf16.safetensors",
        fileInfo = "671 MB · BF16 / PEFT · rank 128 · strength 1.0",
        description = "Bản Omni gốc v0.1 dành cho Qwen Image 2.1 Base. Dùng độc lập ở 35 steps / CFG 5.0, hoặc làm nền cùng đúng một Turbo v0.1 8/4-step. Workflow upstream fuse Omni v0.1 vào trọng số Base trước khi nạp Turbo. MyAI hiện ghép hai adapter trong runtime native để tránh sửa vĩnh viễn checkpoint; cách này cần kiểm tra số tensor và ảnh A/B trên thiết bị, chưa được gọi là đã xác minh.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/chatrlabs-omni-lora-v0.1-bf16.safetensors",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1"),
        sha256 = "5991a9845bc5251240febf944f653505a00966515b77073f2c639c4dfcba672a"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Omni v0.1 Turbo 8-step",
        moderationLabel = "Omni v0.1 · Turbo 8 bước · CFG 1.0",
        fileName = "chatrlabs-omni-turbo-8step-fp32.safetensors",
        fileInfo = "671 MB · FP32 / PEFT · strength 1.0 · 8 steps / CFG 1",
        description = "Turbo v0.1 8-step phải dùng cùng Omni v0.1 Base strength 1.0 trên Qwen Image 2.1 Base. Recipe công bố: 8 steps, CFG 1.0, FlowMatchEuler mặc định với shift_terminal=None; không dùng sampler ER-SDE + Simple của v0.2. T2I và image editing đều được nguồn công bố, nhưng ghép runtime native của MyAI vẫn cần tensor coverage và ảnh A/B.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/chatrlabs-omni-turbo-8step-fp32.safetensors",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1"),
        sha256 = "77e8863bed85e7baebd31e242810a708e11071674e42b7c21b0ff9c88cd94b43"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Omni v0.1 Turbo 4-step",
        moderationLabel = "Omni v0.1 · Turbo 4 bước · CFG 1.0",
        fileName = "chatrlabs-omni-turbo-4step-fp32.safetensors",
        fileInfo = "671 MB · FP32 / PEFT · strength 1.0 · 4 steps / CFG 1",
        description = "Turbo v0.1 4-step phải dùng cùng Omni v0.1 Base strength 1.0 trên Qwen Image 2.1 Base. Recipe công bố: 4 steps, CFG 1.0, FlowMatchEuler mặc định với shift_terminal=None; không dùng sampler ER-SDE + Simple của v0.2. T2I và image editing đều được nguồn công bố, nhưng ghép runtime native của MyAI vẫn cần tensor coverage và ảnh A/B.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/chatrlabs-omni-turbo-4step-fp32.safetensors",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1"),
        sha256 = "9d46f2cfcf01d6980017b72e2ea11ab6ca937cd9495cb9185665e352fba543fc"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Uncensored Omni v0.2 base adapter",
        moderationLabel = "Omni v0.2 · merge/compose companion · strength 1.0",
        fileName = "chatrlabs-omni-lora-v0.2-bf16.safetensors",
        fileInfo = "671 MB · PEFT / BF16 · rank 128 · strength 1.0",
        description = "Trên Turbo gốc chỉ thử riêng Omni v0.2 ở 8 bước, CFG 1, Euler. Trên Base và GGUF, Omni v0.2 là adapter rank 128, dùng làm nền cho model RaymondJ Qwen Image 2.1 Uncensored GGUF vì checkpoint đó vẫn là Qwen gốc. Bật ở strength 1.0 khi tạo ảnh thường 35 bước CFG 5 hoặc dùng cùng đúng một Turbo v0.2 8/4 bước. Có thể dùng trên Qwen Image 2.1 Base gốc hoặc RaymondJ GGUF ở strength 1.0 làm nền cho Turbo v0.2. MyAI gửi đồng thời Omni và Turbo như hai adapter runtime; đây là cách ghép thử nghiệm, không phải checkpoint đã fuse theo đúng trình tự upstream. Cần kiểm tra tensor apply và ảnh A/B trên thiết bị. Không tải adapter này cho checkpoint Omni đã merge sẵn.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/omni_v0.2/chatrlabs-omni-lora-v0.2-bf16.safetensors",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/tree/main/omni_v0.2",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo", "qwen_image_2_1_uncensored_gguf"),
        sha256 = "ec8559183051f031d94ccc1c86728200aa5f1429317f19b0db7ab7ee809fcb78"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Omni v0.2 Turbo 8-step",
        moderationLabel = "Omni v0.2 · Turbo 8 bước · CFG 1.0",
        fileName = "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
        fileInfo = "671 MB · FP32 / PEFT · strength 1.0 · 8 steps / CFG 1",
        description = "Turbo 8 bước được distill riêng cho Omni v0.2. Với checkpoint Omni v0.2 merged, chỉ tải adapter Turbo này; với GGUF gốc RaymondJ, cần Omni v0.2 base adapter ở strength 1.0 cùng adapter này. Recipe v0.2: ER-SDE sampler, simple scheduler, 8 steps, CFG 1.0. Trên Qwen Base cần bật kèm Omni v0.2 strength 1.0; trên checkpoint Omni merged chỉ cần Turbo. Native multi-LoRA trên điện thoại vẫn là thử nghiệm cho tới khi kiểm tra tensor và ảnh A/B. Native Android vẫn cần xác minh tensor match và ảnh A/B trước khi gọi là verified.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/omni_v0.2/chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/tree/main/omni_v0.2",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"),
        sha256 = "cc3ede9ea9c73f37c599a1de3f19406c5a243ea0646a5efe7123d5ae8e8c2aa4"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Omni v0.2 Turbo 4-step",
        moderationLabel = "Omni v0.2 · Turbo 4 bước · CFG 1.0",
        fileName = "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors",
        fileInfo = "671 MB · FP32 / PEFT · strength 1.0 · 4 steps / CFG 1",
        description = "Turbo 4 bước được distill riêng cho Omni v0.2. Với checkpoint Omni v0.2 merged, chỉ tải adapter Turbo này; với GGUF gốc RaymondJ, cần Omni v0.2 base adapter ở strength 1.0 cùng adapter này. Recipe v0.2: ER-SDE sampler, simple scheduler, 4 steps, CFG 1.0. Trên Qwen Base cần bật kèm Omni v0.2 strength 1.0; trên checkpoint Omni merged chỉ cần Turbo. Native multi-LoRA trên điện thoại vẫn là thử nghiệm cho tới khi kiểm tra tensor và ảnh A/B. Native Android vẫn cần xác minh tensor match và ảnh A/B trước khi gọi là verified.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/omni_v0.2/chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/tree/main/omni_v0.2",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf"),
        sha256 = "e578eab5051599d5231ca11e6695386d604d737b324b49140a206e77890a7e47"
    ),
    DitLoraCatalogEntry(
        category = "Giải phẫu",
        title = "Genitalia Anatomy 2.1 v1 — perpetual3x",
        moderationLabel = "Chỉ dành cho người trưởng thành · phi thương mại · Turbo thử nghiệm",
        fileName = "Genitalia-Anatomy-2.1-v1.safetensors",
        fileInfo = "319 MB · rank 64 · 3.689 ảnh · Base-trained / Turbo experimental",
        description = "LoRA giải phẫu người trưởng thành cho Qwen Image 2.1 T2I và image-conditioned editing. Model card công bố Base là đích huấn luyện; chưa có benchmark riêng cho Qwen Turbo nên MyAI chỉ cho tải thử nghiệm, không xác nhận hiệu quả. Bắt đầu bằng prompt tự nhiên; nếu cần kiểm tra trigger, dùng zl_private_v1 và tối đa một token nhóm phù hợp. Trigger không bảo đảm chi tiết hoặc độ chính xác giải phẫu. Chỉ sử dụng với chủ thể rõ ràng là người trưởng thành, có sự đồng thuận; không dùng cho người vị thành niên, người có vẻ ngoài vị thành niên hoặc người thật có thể nhận dạng khi chưa được phép. MyAI đặt strength khởi điểm 0.8 để thử thận trọng; đây không phải kết quả tối ưu đã được đo. Giấy phép phi thương mại: không được đóng gói vào sản phẩm trả phí, bán, mirror hoặc phân phối lại weights. MyAI tải trực tiếp từ Hugging Face; người dùng tự chịu trách nhiệm tuân thủ giấy phép. SHA-256 được kiểm tra sau tải.",
        downloadUrl = "https://huggingface.co/perpetual3x/Qwen-Image-Genitalia-Anatomy-Fix-NSFW-LoRA-v1/resolve/main/Genitalia-Anatomy-2.1-v1.safetensors",
        infoUrl = "https://huggingface.co/perpetual3x/Qwen-Image-Genitalia-Anatomy-Fix-NSFW-LoRA-v1",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo"),
        sha256 = "02fa9cd2ddd145b4348e90d360f3749507f4c52306166e35365f84ea08b44f67"
    ),
    DitLoraCatalogEntry(
        category = "Giải phẫu",
        title = "FemaleNudityHelper — Qwen 2.1 (Danrom)",
        moderationLabel = "Người trưởng thành · Base source-listed · Turbo thử nghiệm",
        fileName = "FemaleNudityHelper_-_Qwen_2.1.safetensors",
        fileInfo = "160.11 MB · T2I + Edit · Turbo-specific sigma preset",
        description = "FemaleNudityHelper cải thiện độ ổn định giải phẫu nữ và texture da trong Qwen 2.1 T2I/Edit; dữ liệu không có mặt nên không nhằm thay đổi khuôn mặt tham chiếu. Tác giả yêu cầu trigger đúng vùng: nipples hoặc pussy; chỉ dùng cả hai khi cả hai vùng thực sự hiện diện. Biến thể hairy pussy là lựa chọn riêng. Tác giả cảnh báo góc nhìn phía sau yếu và Edit đôi khi cần đổi seed. Với Turbo, MyAI dùng 8 bước, Euler, CFG 1.0 và 9 sigma chính thức. Strength mặc định 0.8 do MyAI chọn để thử, không phải thiết lập tác giả xác nhận. Chưa xác minh tensor matching và A/B trên thiết bị. Mirror Hugging Face do cộng đồng lưu trữ; điều khoản license của tác giả chưa được xác minh rõ, vì vậy không dùng thương mại hoặc phân phối lại khi chưa có quyền. Chỉ dùng cho chủ thể trưởng thành có sự đồng thuận.",
        downloadUrl = "https://huggingface.co/Sentinel7/qwen-image-2.1/resolve/main/3077333/3507454/FemaleNudityHelper%20-%20Qwen%202.1.safetensors",
        infoUrl = "https://civarchive.com/models/3077333?modelVersionId=3507454",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo"),
        sha256 = "682255a5dda480a0db4d3ee1c16070b68d8e6f229820e9b9c3f85eba31d77d71"
    ),
    DitLoraCatalogEntry(
        category = "Giải phẫu",
        title = "Pussy Concepts v1 — Snelow",
        fileName = "pussy_concepts_qwen_image_2.1.safetensors",
        fileInfo = "159 MB · rank 32 / alpha 32 · 111 ảnh · Base/Turbo theo tác giả · thử nghiệm MyAI",
        description = "LoRA hai concept giải phẫu cho Qwen Image 2.1: trigger hrybush cho lông mu dày, xoăn tự nhiên; trigger inniepussy cho concept innie đã cạo. Đặt trigger gần đầu prompt; strength khởi điểm 0.8–1.0; độ phân giải huấn luyện 1024. Tác giả nói hỗ trợ Qwen Image 2.1 Base, Turbo và UC, nhưng MyAI chưa xác minh native tensor matching hoặc chất lượng A/B trên các checkpoint này. License trên Hugging Face ghi 'other', chưa có điều khoản đủ rõ; MyAI chỉ cung cấp tải trực tiếp từ nguồn, không đóng gói hoặc phân phối lại weights.",
        downloadUrl = "https://huggingface.co/snelow/pussy-concepts-qwen-image-2.1/resolve/main/v1/pussy_concepts_qwen_image_2.1.safetensors",
        infoUrl = "https://huggingface.co/snelow/pussy-concepts-qwen-image-2.1",
        initialStrength = 0.9f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Giải phẫu",
        title = "Full Body v1 — PromptPotamus",
        fileName = "qwen21_fullbody_pass2_fp16.safetensors",
        fileInfo = "76.05 MB · rank 16 / alpha 16 · thử nghiệm · strength mẫu 0.8",
        description = "LoRA Full Body v1 không có trigger word; tác giả hướng dẫn mô tả tư thế tự nhiên và yêu cầu vùng giải phẫu nhìn thấy trong khung hình. Mẫu tác giả dùng strength 0.8, 25 bước, CFG 4, sampler er_sde, scheduler beta và 1792x2400 trên Qwen 2.1 Base. Turbo của MyAI chỉ có 8 bước với sigma Turbo chính thức; đây không phải recipe huấn luyện gốc nên trạng thái Turbo chỉ EXPERIMENTAL. LoRA này cũng cần toàn thân và vùng đích không bị crop/che khuất. Kết quả cộng đồng còn trái chiều; cần A/B cùng seed. Kiểm tra SHA-256 trước khi cài; chưa có license đủ rõ trên trang lưu trữ nên không được suy ra quyền thương mại hoặc phân phối lại.",
        downloadUrl = "https://huggingface.co/Quantumbraid/lottalora/resolve/main/qwen21/FullBody_pass2_fp16.safetensors",
        fallbackDownloadUrls = listOf(
            "https://huggingface.co/HuggingbaseHuggingbase/FlixTest/resolve/main/Qwen_PullBack_S_Edit/models/loras/qwen21_fullbody.safetensors"
        ),
        infoUrl = "https://civarchive.com/models/2983070?modelVersionId=3381816",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo"),
        sha256 = "bb55a602925b623e533408a6081e9725d909a29890f8b9da2139373cb8fbd445"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "Qwen Image 2.1 Uncensored LoRA — abenzerps",
        moderationLabel = "Base PEFT đã xác nhận nguồn · Turbo thử nghiệm · Qwen Research license",
        fileName = "qwen-image-2.1-uncensored-lora.safetensors",
        fileInfo = "33,6 MB · rank 16 · 256 tensor · BF16 · attention projections",
        description = "Uncensored PEFT LoRA từ abenzerps, được mirror nguyên trạng bởi JoyFusionAI. Đích nguồn là Qwen/Qwen-Image-2.1 7B single-stream DiT; các tensor nằm ở transformer_blocks.N.attn.{to_q,to_k,to_v,to_out.0} với cặp lora_A/lora_B.default.weight. Không có trigger word riêng được công bố; dùng prompt tự nhiên. MyAI chuẩn hóa các cặp PEFT default sang native lora_down/lora_up, kiểm tra rank/shape và SHA-256 trước khi cài. Qwen Image 2.1 Base được xác nhận theo model card; Turbo chỉ EXPERIMENTAL vì tác giả chưa công bố kiểm thử với checkpoint Turbo. Strength 1.0 là mức lệnh mẫu của mirror, không phải tối ưu đã đo trên MyAI. Qwen Research License: phi thương mại; không đóng gói, bán hoặc phân phối lại trọng số.",
        downloadUrl = "https://huggingface.co/JoyFusionAI/Qwen-Image-2.1-Uncensored-LoRA/resolve/main/qwen-image-2.1-uncensored-lora.safetensors",
        infoUrl = "https://huggingface.co/JoyFusionAI/Qwen-Image-2.1-Uncensored-LoRA",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo"),
        sha256 = "00ee2cb7f00a37b097640c1880ed0d17e368e30599f34bb348fee0e8c2cc4ca1"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "NSFW Qwen Image 2.1 — f23gg / TheseAlpacas mirror",
        moderationLabel = "Qwen Image 2.1 Base only · 25+ steps · ER-SDE/Beta",
        fileName = "nsfw_qwen_21.safetensors",
        fileInfo = "159 MB · SHA-256 trùng TheseAlpacas · Diffusers PEFT",
        description = "F23G dành cho Qwen Image 2.1 Base. Khi chạy riêng, dùng ít nhất 25 bước, CFG 1 và ER-SDE / Beta. Khi ghép với Omni, lịch của Omni được ưu tiên. Có thể thêm các LoRA khác tới tổng 8 tệp. Kiểm tra báo cáo tensor và so sánh cùng seed để đánh giá chất lượng.",
        downloadUrl = "https://huggingface.co/f23gg/NSFW-LORA-Qwen-Image-2.1/resolve/main/NSFW%20Qwen%20Lora.safetensors",
        fallbackDownloadUrls = listOf(
            "https://huggingface.co/Wickedlizerd/NSFW-Qwen-Image-2.1-LoRA/resolve/main/nsfw_qwen_21.safetensors"
        ),
        infoUrl = "https://huggingface.co/f23gg/NSFW-LORA-Qwen-Image-2.1",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo"),
        sha256 = "c29f503f3515877882fd6b10f6849c78a4f2337c09021f4bd4b93d060c311aea"
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "Tumblr NudeShot v3 — perpetual3x",
        moderationLabel = "Thử nghiệm · phi thương mại",
        fileName = "tumblr_2.1_v3.safetensors",
        fileInfo = "319 MB · rank 64 · 12.115 ảnh · 20.000 steps · Base/Turbo thử nghiệm",
        description = "LoRA photorealistic NSFW dựa trên bộ ảnh người trưởng thành, huấn luyện trực tiếp cho Qwen Image 2.1; không phải adapter sửa giải phẫu. Tác giả ghi nhận bản 2.1 cho kết quả không ổn định ngay cả sau 20.000 steps và khuyến nghị bản Qwen Image 2512 nếu cần độ tin cậy cao hơn. Ảnh mẫu được tuyển chọn; nhiều người, pose khó, che khuất hoặc góc máy lạ dễ lộ lỗi cấu trúc. Không có trigger bắt buộc được công bố cho bản v3. MyAI mở thử trên Qwen Image 2.1 Base và Turbo ở trạng thái EXPERIMENTAL; Turbo chưa được tác giả xác nhận. Chưa xác minh native tensor matching hoặc chất lượng A/B; không bật mặc định. License phi thương mại; không phân phối lại weights.",
        downloadUrl = "https://huggingface.co/perpetual3x/Tumblr-NudeShot-NSFW-LoRA-2.1-v3/resolve/main/tumblr_2.1_v3.safetensors",
        infoUrl = "https://huggingface.co/perpetual3x/Tumblr-NudeShot-NSFW-LoRA-2.1-v3",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "PhotoReal10 — Qwen Image 2.1",
        fileName = "",
        fileInfo = "80 MB · chỉ mở trang nguồn, không tự nạp",
        description = "Adapter photorealistic được công bố cho Qwen Image 2.1 Base, chưa xác nhận Turbo và định dạng tensor chưa được kiểm chứng trong MyAI. Mình không bật cài tự động để tránh nhận nhầm file không tương thích.",
        infoUrl = "https://huggingface.co/RunningHubAI/rh-pipi-qwen2.1-photoreal10-lora",
        modelIds = setOf("qwen_image_2_1", "qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "Anime FUSAL Turbo E6 Preview R128",
        fileName = "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors",
        fileInfo = "Khoảng 640 MiB · Turbo chuyên biệt · strength khởi điểm 0.7",
        description = "Đúng base Qwen Image 2.1 Turbo. Bản preview thử nghiệm; tác giả cảnh báo chất lượng phong cách và kiến thức suy giảm so với bản Base. MyAI giữ lại 224 alpha để runtime scale đúng.",
        downloadUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal/resolve/main/fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors?download=true",
        infoUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Manga",
        title = "Manga Page LoRA V2 — trang truyện nhiều khung",
        fileName = "qwen-image-2.1-turbo-manga-lora-v2.safetensors",
        fileInfo = "134 MB · Turbo-only · strength 0.3–0.5",
        description = "Chuyên tạo trang manga nhiều khung, bong bóng thoại và screentone đen trắng. Strength mặc định 0.5; tác giả cảnh báo 1.0 có thể làm nhân vật nhòe và chữ lỗi. Qwen Research License, phi thương mại.",
        downloadUrl = "https://huggingface.co/ysharma/qwen-image-2.1-turbo-manga-lora-v2/resolve/main/pytorch_lora_weights.safetensors?download=true",
        infoUrl = "https://huggingface.co/ysharma/qwen-image-2.1-turbo-manga-lora-v2",
        initialStrength = 0.5f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "3D",
        title = "tiny.london v3 — 3D map to isometric",
        fileName = "tiny-london-v3.safetensors",
        fileInfo = "159 MB · Turbo-trained · strength 1.0",
        description = "Đúng Qwen Image 2.1 Turbo nhưng rất chuyên biệt: chuyển ảnh đầu vào bản đồ 3D chụp xiên 1024×1024 thành bản đồ pixel-art isometric; cần viền đỏ 2 px và prompt riêng. Không phải LoRA tạo mọi loại vật thể 3D.",
        downloadUrl = "https://huggingface.co/ktoyame/tiny-london-lora/resolve/main/tiny-london-v3.safetensors?download=true",
        infoUrl = "https://huggingface.co/ktoyame/tiny-london-lora",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "3D",
        title = "Spellcast3D Albedo — texture / de-lighting",
        fileName = "",
        fileInfo = "LoRA 684 MB + VAE decoder 518 MB + condition embedding",
        description = "Được huấn luyện trên Turbo, nhưng cần thay VAE decoder và dùng condition embedding / chế độ albedo riêng. MyAI hiện chỉ nạp LoRA Transformer thường, nên chưa thể cài hoặc chạy đúng bộ 3D này.",
        infoUrl = "https://huggingface.co/IgorAherne/spellcast3d-marigold-albedo-qwen-image-2.1",
        modelIds = setOf("qwen_image_2_1_turbo")
    ),

    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "FLUX.2 Klein 9B Realistic Detail — SOLRICKS",
        fileName = DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE,
        fileInfo = "166 MB · Safetensors · trigger srx_detail · SHA-256 verified",
        description = "LoRA tăng chi tiết thực tế, texture hữu cơ, bề mặt và chi tiết môi trường. Nguồn ghi base_model FLUX.2-klein-dev-9B, pipeline T2I; không phải bằng chứng đã kiểm thử trên Klein distilled Q4_0 của MyAI. Trigger: srx_detail. Strength bắt đầu 0.8; dùng 0.6–0.8 để tự nhiên, 0.8–1.0 mạnh hơn; nếu da chân dung quá gắt, hạ về 0.6. Chỉ bật sau khi tải, kiểm tra native applied/skipped và A/B cùng seed.",
        downloadUrl = "https://huggingface.co/SOLRICKS/Flux2-Klein-9B-Realistic-Detail/resolve/896d974dbd0f5a8f55615c07d02629ef6d075b6a/Flux2%20Klein%209B%20Realistic%20Detail%20LoRA_000001000.safetensors?download=true",
        infoUrl = "https://huggingface.co/SOLRICKS/Flux2-Klein-9B-Realistic-Detail",
        initialStrength = 0.8f,
        modelIds = setOf("flux2_klein_9b"),
        sha256 = "241cf69bb90580409bdd9be687e8c8214ed2c7a48bc7107bbe7b722346694e8a",
        moderationLabel = "Chân thật · T2I · Dev-trained, Klein distilled thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Realistic Enhanced Details LoRA — Floyo",
        fileName = DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE,
        fileInfo = "FLUX.2 Klein 9B · I2I · model weights chưa có URL tải công khai",
        description = "LoRA I2I để chuyển render 3D, minh họa, ảnh phẳng hoặc ảnh mềm thành ảnh có texture và chi tiết chân thực hơn. Trang Floyo công khai tên node realistic_enhanced_details_lora-flux-2-klein-9b-realis-TxUBt7PL.safetensors và cho chạy workflow trên máy chủ với model nạp sẵn; trang không công bố URL tải trực tiếp weights .safetensors. File JSON chỉ là workflow, không phải LoRA. Khi có đúng weights từ chủ sở hữu, nhập bằng nút Chọn tệp. Recipe Floyo: 1 MP, 4 bước, CFG 1, strength 0.5; tăng 0.7–0.8 nếu cần nhiều chi tiết (có thể oversharpen), giảm 0.3 nếu cần giữ ảnh gốc.",
        infoUrl = "https://www.floyo.ai/workflows/flux-2-klein-9b-realistic-photo-enha-1ieko41ok5ef",
        initialStrength = 0.5f,
        modelIds = setOf("flux2_klein_9b"),
        sourceActionLabel = "Mở workflow Floyo",
        moderationLabel = "Chân thật · I2I · cần nhập weights .safetensors"
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "HerbstPhoto v4_Fidelity — CalvinHerbst",
        fileName = DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE,
        fileInfo = "FLUX.2 Klein 9B · Fidelity · nguồn tác giả · Safetensors",
        description = "Biến thể Fidelity giảm grain/bloom và giữ chủ thể, độ rõ tốt hơn. File đính kèm chính chủ: Flux2-klein-9B-base_HerbstPhoto_v4_Fidelity.safetensors. Tải từ bài Patreon của CalvinHerbst (đăng nhập và tham gia free tier theo hướng dẫn trên model card), sau đó nhập vào MyAI bằng Chọn tệp .safetensors. Trigger HerbstPhoto; strength 0.73, guidance 2.5, 1344×768; I2I denoise 0.6–0.9. Sampler dpmpp_2s_a + sgm_uni là recipe tác giả cho Klein Base FP8, chưa áp đặt lên Klein distilled Q4_0 của MyAI. EXPERIMENTAL tới khi native tensor report và A/B xác nhận.",
        infoUrl = "https://www.patreon.com/CalvinHerbst/posts/model-v4-lora-2-149156503",
        initialStrength = 0.73f,
        modelIds = setOf("flux2_klein_9b"),
        sourceActionLabel = "Tải Fidelity từ Patreon",
        moderationLabel = "Analog Fidelity · chính chủ · Klein distilled thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "HerbstPhoto v4_Texture — CalvinHerbst",
        fileName = DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
        fileInfo = "FLUX.2 Klein 9B · Texture · nguồn tác giả · Safetensors",
        description = "Biến thể Texture tạo grain, bloom, halation, flare và optical artifacts mạnh hơn; có thể làm giảm độ bám prompt và độ rõ. File đính kèm chính chủ: Flux2-klein-9b-base_HerbstPhoto_v4_Texture.safetensors. Tải từ bài Patreon của CalvinHerbst (đăng nhập và tham gia free tier theo hướng dẫn trên model card), sau đó nhập vào MyAI bằng Chọn tệp .safetensors. Trigger HerbstPhoto; strength 0.73, guidance 2.5, 1344×768; I2I denoise 0.6–0.9. Sampler dpmpp_2s_a + sgm_uni là recipe tác giả cho Klein Base FP8, chưa áp đặt lên Klein distilled Q4_0 của MyAI. EXPERIMENTAL tới khi native tensor report và A/B xác nhận.",
        infoUrl = "https://www.patreon.com/CalvinHerbst/posts/model-v4-lora-2-149156503",
        initialStrength = 0.73f,
        modelIds = setOf("flux2_klein_9b"),
        sourceActionLabel = "Tải Texture từ Patreon",
        moderationLabel = "Analog Texture · chính chủ · Klein distilled thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "FLUX.2 Klein 9B · Thử nghiệm",
        title = "SexGod Improved Nudity v4 — Klein 9B",
        fileName = "SEXGOD_ImprovedNudity_Klein9b_v4.safetensors",
        fileInfo = "497 MB · FLUX.2 Klein 9B · SHA-256 verified at source",
        description = "LoRA được công bố cho FLUX.2 Klein 9B, hướng tới photorealistic skin/body detail. Tác giả mô tả workflow với Klein 9B distilled 8-step. MyAI chỉ đánh dấu THỬ NGHIỆM: loader native nhận adapter không đồng nghĩa tensor đã khớp; cần xem báo cáo tensor và so sánh ảnh A/B. Không tự bật sau tải.",
        downloadUrl = "https://huggingface.co/junepriv01/flux2-klein-lora/resolve/main/SEXGOD_ImprovedNudity_Klein9b_v4.safetensors?download=true",
        infoUrl = "https://civarchive.com/models/2439952?modelVersionId=2929301",
        initialStrength = 0.7f,
        modelIds = setOf("flux2_klein_9b")
    ),
    DitLoraCatalogEntry(
        category = "FLUX.2 Klein 9B · Thử nghiệm",
        title = "NSFW Solo Girl v2 — Lorian",
        fileName = "Flux_Klein_NSFW_v2.safetensors",
        fileInfo = "166 MB · FLUX.2 Klein 9B · SHA-256 verified at source",
        description = "LoRA tập trung nhân vật nữ đơn, nguồn xác nhận base FLUX.2 Klein 9B; dữ liệu huấn luyện không có mặt nên tác giả nói có thể kết hợp character LoRA nhưng chưa kiểm thử. Có thể gặp lỗi anatomy ở pose phức tạp. MyAI để trạng thái THỬ NGHIỆM và mặc định tắt.",
        downloadUrl = "https://huggingface.co/diroverflo/FLux_Klein_9B_NSFW/resolve/main/Flux%20Klein%20-%20NSFW%20v2.safetensors?download=true",
        infoUrl = "https://huggingface.co/diroverflo/FLux_Klein_9B_NSFW",
        initialStrength = 0.7f,
        modelIds = setOf("flux2_klein_9b"),
        sha256 = "0209eddba9755ba209145ab800fd028164f74cfdc1739f96f288d22e851de5f7"
    ),
    DitLoraCatalogEntry(
        category = "FLUX.2 Klein 9B · Thử nghiệm",
        title = "Remove Clothing Censors — Felldude",
        fileName = "Remove_Clothing_Censor.safetensors",
        fileInfo = "316 MB · FLUX.2 Klein 9B · SHA-256 source verified",
        description = "LoRA cộng đồng được công bố cho FLUX.2 Klein 9B. Nguồn mô tả không cần trigger word, huấn luyện trên hơn 300 ảnh và hướng đến T2I hình thể nữ. Tác giả lưu ý LoRA không bảo toàn danh tính khuôn mặt và không phải công cụ tự cởi quần áo trong Img2Img. MyAI sẽ tự bật sau khi tải hoặc nhập rõ ràng vào model Klein 9B; trạng thái tương thích vẫn là THỬ NGHIỆM cho đến khi native tensor receipt và A/B fixed-seed được xác nhận. Strength khởi điểm 0.7 là thiết lập thử nghiệm trong MyAI, không phải recipe được tác giả xác nhận.",
        downloadUrl = "https://huggingface.co/Sentinel7/flux2/resolve/main/730405/2850798/Remove_Clothing_Censor.safetensors?download=true",
        infoUrl = "https://civitai.com/models/730405?modelVersionId=2850798",
        initialStrength = 0.7f,
        modelIds = setOf("flux2_klein_9b"),
        sha256 = "5197292c9db088157b564b66591112a1f81cdf633cc36f1c496d0fe8fa2ce2eb",
        moderationLabel = "NSFW LoRA · Klein 9B · thử nghiệm"
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "Radiance Chrome Voluptuous — Flux.3 Klein v1.0",
        fileName = DitLoraIdentity.FLUX3_RADIANCE_CHROME_FILE,
        fileInfo = "161 MB · FLUX.3 Klein Base + Distilled · SHA-256 verified",
        description = "T2I photorealism / character style. Nguồn tác giả xác nhận dùng được trên FLUX.3 Klein Base và Step Distilled; strength 1.0, Euler Simple. Style có tương phản/màu bão hòa và ánh sáng mạnh, có thiên hướng vóc dáng riêng nên có thể giảm độ đa dạng hình thể. MyAI giữ EXPERIMENTAL tới khi native tensor report và A/B xác nhận.",
        downloadUrl = "https://huggingface.co/AIImageStudio/RadianceChromeVoluptuous_Flux3Klein_v1.0/resolve/main/RadianceChromeVoluptuous_Flux3Klein_v1.0.safetensors?download=true",
        infoUrl = "https://huggingface.co/AIImageStudio/RadianceChromeVoluptuous_Flux3Klein_v1.0",
        initialStrength = 1.0f,
        modelIds = setOf("flux3_image_klein"),
        sha256 = "e4388d3fa379c1f501b2187073748270a9f996cfed5940539721090865f0823b",
        moderationLabel = "Photorealism / character · Base + Distilled · experimental",
        collections = setOf(
            "FLUX.3 Klein · T2I Photorealism",
            "FLUX.3 Klein · Nhân vật"
        )
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "MoreReal F3K — public beta",
        fileName = DitLoraIdentity.FLUX3_MORE_REAL_F3K_FILE,
        fileInfo = "MoreReal.safetensors · public beta · CivitAI version 3374264",
        description = "A2R (image-to-photorealistic) LoRA. Trigger: Convert this image into a photograph. Nguồn workflow ghi strength 0.6–0.9. PromptHero xác nhận bản public beta F3K trên CivitAI; bản private trên Patreon là bản khác. Direct download được ghim vào đúng version ID 3374264. I2I trong ComfyUI gốc cần plugin/workflow phụ; MyAI chưa port plugin đó nên cài LoRA không tự thêm high-pass/A2R processing.",
        downloadUrl = "https://civitai.com/api/download/models/3374264?type=Model&format=SafeTensor",
        infoUrl = "https://civarchive.com/models/2904424/morereal?modelVersionId=3374264",
        initialStrength = 0.75f,
        modelIds = setOf("flux3_image_klein"),
        moderationLabel = "A2R / photorealism · beta · version pinned",
        sourceActionLabel = "Mở model card",
        collections = setOf(
            "FLUX.3 Klein · T2I Photorealism",
            "FLUX.3 Klein · I2I Skin"
        )
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "B!G BODY Figure Enhancer — FLUX.3 Klein v2.0",
        fileName = DitLoraIdentity.FLUX3_BIG_BODY_FILE,
        fileInfo = "67.8 MB · v2.0 · SHA-256 verified at source",
        description = "LoRA điều chỉnh hình thể nhân vật cho FLUX.3 Klein. File chính chủ được ghi là flux3klein_lora_b!gb0dyV2.safetensors; trigger word không bắt buộc theo trang hướng dẫn. Bản v2.0 là phiên bản mới hơn v1.0. Strength bắt đầu 0.8; tăng từng bước khi cần. Trang CivitAI được mở để người dùng tải đúng phiên bản vì chưa xác minh được model-version ID cho direct API download. Experimental tới khi mapping và native coverage được xác nhận.",
        infoUrl = "https://civitai.com/models/3009239",
        initialStrength = 0.8f,
        modelIds = setOf("flux3_image_klein"),
        sha256 = "c7d12fc3c4494d359f38e736e9199cf6575dab5675526ef350813dc333ec493e",
        moderationLabel = "Figure / character · v2.0 · source download",
        sourceActionLabel = "Mở CivitAI · tải v2.0",
        collections = setOf("FLUX.3 Klein · T2I Photorealism")
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "Natural Facial Skin Texture — checkpoint 5000",
        fileName = DitLoraIdentity.FLUX3_NATURAL_FACIAL_SKIN_FILE,
        fileInfo = "321 MB · I2I skin detail · checkpoint 5000 · SHA-256 verified",
        description = "I2I LoRA cho texture da mặt tự nhiên. Chọn checkpoint 5000 theo bộ checkpoint tác giả khuyến nghị cùng checkpoint 5600; không cài cả hai cùng lúc. Nguồn gắn task Image-to-Image, Klein Base; strength theo workflow tác giả cần kiểm thử trên MyAI Distilled, bắt đầu 1.0 rồi giảm nếu texture quá gắt. Không có trigger token bắt buộc được nêu rõ; mô tả tự nhiên vùng da và chi tiết cần phục hồi. Experimental trên runtime MyAI.",
        downloadUrl = "https://huggingface.co/yang520333/Flux3-image-klein-natural-facial-skin-texture-lora/resolve/main/Flux3%20image%20klein%20Natural%20facial%20skin%20texture_000005000.safetensors?download=true",
        infoUrl = "https://huggingface.co/yang520333/Flux3-image-klein-natural-facial-skin-texture-lora",
        initialStrength = 1.0f,
        modelIds = setOf("flux3_image_klein"),
        sha256 = "c23942cb917abc3ed12f7d97278ea323d5a082a6035cf61ecbe18c9261f2ab5b",
        moderationLabel = "I2I · facial skin texture · experimental",
        collections = setOf("FLUX.3 Klein · I2I Skin")
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "Hires Skin Texture — high-pass restoration",
        fileName = DitLoraIdentity.FLUX3_HIRES_SKIN_FILE,
        fileInfo = "161 MB · LoRA weights · requires high-pass workflow + optional embedding",
        description = "Đây không phải LoRA I2I thông thường. Tác giả yêu cầu tách ảnh thành low-pass (Gaussian blur) và high-pass, chạy LoRA chỉ trên high-pass với prompt Restore Skin, rồi ghép high-pass đã phục hồi với low-pass gốc. MyAI hiện chưa có bước tách/ghép high-pass chuyên biệt; không bật adapter này như LoRA toàn ảnh nếu chưa triển khai workflow đó. Tệp restore_skin.safetensors (6.55 MB) là embedding phụ trợ tuỳ chọn, không phải LoRA thứ hai. Giữ mục này ở trạng thái workflow-dependent.",
        downloadUrl = "https://huggingface.co/Felox/restore_skin/resolve/main/restoreskin_v1.safetensors?download=true",
        infoUrl = "https://huggingface.co/Felox/restore_skin",
        initialStrength = 1.0f,
        modelIds = setOf("flux3_image_klein"),
        sha256 = "74f2c8c6168179e63fecf1b3c978f3a66da1e161aa1b103ea28d04ffc5c14d67",
        moderationLabel = "I2I high-pass only · workflow-dependent, not generic LoRA",
        collections = setOf("FLUX.3 Klein · I2I Skin"),
        supportingAssetUrl = "https://huggingface.co/Felox/restore_skin/resolve/main/restore_skin.safetensors?download=true",
        supportingAssetLabel = "Mở embedding Restore Skin (6.55 MB, optional)"
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "Model Mommy v1 — FLUX.3 Klein",
        fileName = DitLoraIdentity.FLUX3_MODEL_MOMMY_FILE,
        fileInfo = "153.47 MB · CivitAI version 3533569 · SHA-256 verified",
        description = "Character / realism LoRA cho FLUX.3 Klein Base; model card nói cải thiện realism và hỗ trợ T2I/I2I. Direct download dùng đúng CivitAI model-version ID 3533569. Strength khởi điểm 0.8; native tensor coverage và chất lượng trên bản Distilled của MyAI vẫn cần A/B. Chỉ dùng với nhân vật trưởng thành và nội dung hợp pháp.",
        downloadUrl = "https://civitai.com/api/download/models/3533569?type=Model&format=SafeTensor",
        infoUrl = "https://civarchive.com/models/3094647?modelVersionId=3533569",
        initialStrength = 0.8f,
        modelIds = setOf("flux3_image_klein"),
        sha256 = "05c34cfff7676f8514c91005ce253d55584930b7ac1ef6fae9752334543e8bf8",
        moderationLabel = "Character / realism · T2I + I2I · experimental",
        collections = setOf("FLUX.3 Klein · Nhân vật")
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "Asian Mix LoRA v1.0 — hinablue",
        fileName = DitLoraIdentity.FLUX3_ASIAN_MIX_FILE,
        fileInfo = "153.25 MB · CivitAI version 3411732 · SHA-256 verified",
        description = "Character-feature LoRA được huấn luyện trên FLUX.3 Klein Base; nguồn nói dùng được trên bản Distilled. Trigger: asian woman. Nguồn cảnh báo khả năng đáp ứng prompt NSFW có thể kém. Strength khởi điểm 0.8; cần A/B native tensor và fixed-seed trên MyAI.",
        downloadUrl = "https://civitai.com/api/download/models/3411732?type=Model&format=SafeTensor",
        infoUrl = "https://civarchive.com/models/3006882?modelVersionId=3411732",
        initialStrength = 0.8f,
        modelIds = setOf("flux3_image_klein"),
        sha256 = "bcb81f7f1a1a66426db11d8b23364f3419af741c81da271668ce57432a86d4df",
        moderationLabel = "Character / Asian mix · Base + Distilled · experimental",
        collections = setOf("FLUX.3 Klein · Nhân vật")
    ),
    DitLoraCatalogEntry(
        category = "FLUX.3 Klein · Thử nghiệm",
        title = "FLUX.3 Klein Identity v1 — giữ danh tính từ 2 ảnh tham chiếu",
        fileName = DitLoraIdentity.FLUX3_IDENTITY_FILE,
        fileInfo = "80.4 MB · rank 16 · FLUX.3 Klein Base-trained · distilled thử nghiệm",
        description = "LoRA nhận diện danh tính từ hai ảnh tham chiếu của cùng một người và tạo cảnh mới. Tác giả huấn luyện trên FLUX.3 Klein Base, hướng dẫn gốc 50 bước / guidance 3.5 và scale 1.0; tác giả chưa kiểm thử trên Klein Distilled. MyAI cho tải và bật thử trên FLUX.3 Distilled với strength khởi điểm 0.7. Dùng ít nhất hai ảnh tham chiếu cùng người và kiểm tra native applied/skipped tensor report; đây là thử nghiệm, không phải bảo đảm giữ mặt.",
        downloadUrl = "https://huggingface.co/AnWoj/flux3-klein-identity-v1/resolve/main/flux3_klein_identity_v1.safetensors",
        infoUrl = "https://huggingface.co/AnWoj/flux3-klein-identity-v1",
        initialStrength = 0.7f,
        modelIds = setOf("flux3_image_klein"),
        sha256 = "49cb017516f53061695ee7f6f2fc6acb5d92f987855b93285864bf2d85cf5ce9",
        moderationLabel = "FLUX.3 Identity · distilled chưa xác minh"
    ),
    DitLoraCatalogEntry(
        category = "FLUX.2 Klein 9B · Thử nghiệm",
        title = "FLUX2 Klein Unlocked v2",
        fileName = "FLUX2_KLEIN_UNLOCKED_V2.safetensors",
        fileInfo = "331 MB · FLUX.2 Klein 9B · community mirror",
        description = "Adapter community được lưu trong kho LoRA FLUX.2 Klein 9B. Metadata công khai xác định họ Klein 9B nhưng chưa có xác nhận tensor coverage trên GGUF Q4_0 của MyAI. Chỉ cài để thử nghiệm; kiểm tra báo cáo tensor trước khi đánh giá hiệu quả.",
        downloadUrl = "https://huggingface.co/junepriv01/flux2-klein-lora/resolve/main/FLUX2_KLEIN_UNLOCKED_V2.safetensors?download=true",
        infoUrl = "https://huggingface.co/junepriv01/flux2-klein-lora/tree/main",
        initialStrength = 0.7f,
        modelIds = setOf("flux2_klein_9b")
    )
) + KreaLoras.entries.map { weight ->
    DitLoraCatalogEntry(
        category = if (weight.adult) "NSFW · 18+" else "Chân thật và chi tiết",
        title = weight.title,
        fileName = weight.file,
        fileInfo = "${weight.sizeMiB} MiB · Safetensors · SHA-256",
        description = "Nguồn: ${weight.sourceModel}. Kiểm tra tensor với checkpoint đã cài trước khi bật.",
        downloadUrl = weight.mirror ?: weight.url,
        fallbackDownloadUrls = if (weight.mirror == null) emptyList() else listOf(weight.url),
        infoUrl = weight.page,
        modelIds = setOf(KreaLoras.MODEL),
        sha256 = weight.sha256,
        moderationLabel = if (weight.adult) "18+ · Thử nghiệm" else "Thử nghiệm"
    )
} + com.example.datalocal.AnimeXlLoras.entries.map { adapter ->
    DitLoraCatalogEntry(
        category = "Anime · Chi tiết và ánh sáng", title = adapter.title, fileName = adapter.file,
        fileInfo = "SDXL · ${adapter.mib} MiB · SHA-256",
        description = "Thử từng LoRA ở mức 0,5 rồi điều chỉnh theo ảnh.",
        downloadUrl = adapter.url, infoUrl = adapter.url.substringBefore("/resolve/"),
        initialStrength = adapter.strength, modelIds = adapter.models, sha256 = adapter.sha256,
        moderationLabel = "Thử nghiệm"
    )
} + CyberXlLoras.entries.map { adapter ->
    DitLoraCatalogEntry(
        category = adapter.category, title = adapter.title, fileName = adapter.file,
        fileInfo = "SDXL · ${adapter.release} · ${adapter.mib} MiB · SHA-256",
        description = "LoRA SDXL. Hiệu ứng có thể khác trên Illustrious và Pony. " +
            if (adapter.keywords.isBlank()) "Thử riêng từng LoRA." else "Từ khóa gợi ý — ${adapter.keywords}",
        downloadUrl = "https://civitai.com/api/download/models/${adapter.version}?fileId=${adapter.fileId}",
        infoUrl = "https://civitai.com/models/${adapter.sourceId}?modelVersionId=${adapter.version}",
        initialStrength = adapter.strength, modelIds = setOf(CyberXlLoras.MODEL), sha256 = adapter.hash,
        moderationLabel = if (adapter.category.startsWith("18+")) "18+ · Thử nghiệm" else "Thử nghiệm"
    )
} + AbsoluteLoras.entries.map { adapter ->
    DitLoraCatalogEntry(
        category = if (adapter.adult) "18+ · NSFW" else "Chân thật",
        title = adapter.title, fileName = adapter.file,
        fileInfo = "SD 1.5 · ${adapter.release} · ${adapter.kib} KiB · SHA-256",
        description = "Chỉ dùng bản Absolute Reality LoRA NPU. " +
            if (adapter.keywords.isBlank()) "Thử riêng từng LoRA." else "Từ khóa tác giả gợi ý — ${adapter.keywords}",
        downloadUrl = "https://civitai.com/api/download/models/${adapter.version}?fileId=${adapter.fileId}",
        infoUrl = "https://civitai.com/models/${adapter.sourceId}?modelVersionId=${adapter.version}",
        initialStrength = adapter.strength, modelIds = setOf(AbsoluteLoras.MODEL), sha256 = adapter.hash,
        moderationLabel = if (adapter.adult) "18+ · Thử nghiệm" else "Thử nghiệm"
    )
} + ZImageAdapters.entries.map { adapter ->
    DitLoraCatalogEntry(
        category = "18+ · NSFW",
        title = adapter.title,
        fileName = adapter.file,
        fileInfo = "Z-Image Turbo · ${adapter.sizeMiB} MiB · SHA-256",
        description = "Civitai ${adapter.version} · Mức khởi điểm ${adapter.strength}, có thể điều chỉnh.",
        downloadUrl = adapter.mirror,
        fallbackDownloadUrls = listOf(adapter.fallback),
        infoUrl = adapter.source,
        initialStrength = adapter.strength,
        modelIds = setOf(ZImageAdapters.MODEL),
        sha256 = adapter.hash,
        moderationLabel = "18+ · Thử nghiệm"
    )
} + Klein9Adapters.entries.map { adapter ->
    DitLoraCatalogEntry(
        category = "NSFW · 18+",
        title = adapter.title,
        fileName = adapter.file,
        fileInfo = "Klein 9B · ${adapter.bytes / 1048576} MiB · SHA-256",
        description = "${adapter.original} · Mức khởi điểm ${adapter.strength}, có thể điều chỉnh.",
        downloadUrl = adapter.url,
        infoUrl = adapter.infoUrl,
        initialStrength = adapter.strength,
        modelIds = setOf(Klein9Adapters.MODEL),
        sha256 = adapter.hash,
        moderationLabel = "18+ · Thử nghiệm"
    )
} + Klein4Adapters.entries.map { adapter ->
    DitLoraCatalogEntry(
        category = if (adapter.adult) "NSFW · 18+" else "Chân thật",
        title = adapter.title,
        fileName = adapter.file,
        fileInfo = "Klein 4B · ${adapter.sizeMiB} MiB · SHA-256",
        description = adapter.original,
        downloadUrl = adapter.url,
        fallbackDownloadUrls = listOfNotNull(adapter.civitaiUrl).filterNot { it == adapter.url },
        infoUrl = adapter.infoUrl,
        initialStrength = adapter.strength,
        modelIds = setOf(Klein4Adapters.MODEL),
        sha256 = adapter.hash,
        moderationLabel = if (adapter.adult) "18+ · Thử nghiệm" else "Thử nghiệm"
    )
} + Qwen21Adapters.entries.map { adapter ->
    DitLoraCatalogEntry(
        category = if (adapter.adult) "NSFW · 18+" else "Chân thật",
        title = adapter.title,
        fileName = adapter.file,
        fileInfo = "${adapter.sizeMiB} MiB · ${if (adapter.turboOnly) "Turbo" else "Base / Turbo"} · SHA-256",
        description = "${adapter.note} · ${adapter.original} · Strength ${adapter.strength}",
        downloadUrl = adapter.mirror ?: adapter.url,
        fallbackDownloadUrls = if (adapter.mirror == null) emptyList() else listOf(adapter.url),
        infoUrl = "https://civitai.com/models/${adapter.model}?modelVersionId=${adapter.version}",
        initialStrength = adapter.strength,
        modelIds = adapter.targets,
        collections = if (adapter.editOnly) setOf("Chỉnh sửa · 18+") else emptySet(),
        sha256 = adapter.hash,
        moderationLabel = "Thử nghiệm · kiểm tra báo cáo tensor sau khi chạy"
    )
}

internal fun loraReportLabel(outcome: String): String = when (outcome) {
    "success" -> "Tạo ảnh thành công"
    "success_with_lora_warning" -> "Đã tạo ảnh, cần kiểm tra LoRA"
    "failed" -> "Tạo ảnh thất bại"
    else -> "Chưa xác định kết quả"
}

@Composable
fun DitLoraManagerCard(
    modelId: String,
    modelName: String,
    modelsRootDir: File,
    isRuntimeBusy: Boolean = false,
    modelDirectory: File? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val familyId = com.example.modelcatalog.CustomCheckpoints.family(modelId)
    val resolvedModelDir = remember(modelId, modelsRootDir, modelDirectory) {
        modelDirectory ?: File(modelsRootDir, modelId)
    }
    val sharedLoraDir = remember(modelsRootDir) {
        File(modelsRootDir, "shared_dit_loras/adapters")
    }
    val repository = remember(modelId, resolvedModelDir, sharedLoraDir) {
        DitLoraRepository(resolvedModelDir, sharedLoraDir)
    }
    var latestNativeReport by remember(modelId, resolvedModelDir) { mutableStateOf<JSONObject?>(null) }

    suspend fun refreshNativeReport() {
        latestNativeReport = withContext(Dispatchers.IO) {
            val reportFile = File(resolvedModelDir, "myai_lora_runtime_report.json")
            if (reportFile.isFile) runCatching { JSONObject(reportFile.readText()) }.getOrNull() else null
        }
    }
    var adapters by remember(modelId) { mutableStateOf(emptyList<ManagedDitLora>()) }
    var useLoras by remember(modelId) { mutableStateOf(false) }
    var busy by remember(modelId) { mutableStateOf(false) }
    var status by remember(modelId) { mutableStateOf<String?>(null) }
    var importAnalysis by remember(modelId) { mutableStateOf<List<com.example.datalocal.DitLoraModelAssessment>>(emptyList()) }
    val progressFlow = remember(modelId) { MutableStateFlow<DitLoraDownloadProgress?>(null) }
    val downloadProgress by progressFlow.collectAsState()
    val libraryRevision by repository.libraryRevision.collectAsState()
    val latestAdapters by rememberUpdatedState(adapters)
    var legacyFiles by remember(modelId) { mutableStateOf(emptyList<String>()) }
    val selectedCount = adapters.count { it.enabled }
    val enabledAnatomyCount = adapters.count {
        it.enabled && it.strength > 0.0f && isAnatomyLoraFile(it.fileName)
    }
    var selectedCatalogFileNames by remember(modelId) { mutableStateOf(emptySet<String>()) }
    // Credentials stay in this composition and never enter saved state or download URLs.
    var huggingFaceKey by remember(modelId) { mutableStateOf("") }
    var civitaiKey by remember(modelId) { mutableStateOf("") }
    var catalogSearch by remember(modelId) { mutableStateOf("") }
    var selectedCatalogCategory by remember(modelId) { mutableStateOf("Tất cả") }

    LaunchedEffect(status) {
        val message = status
        if (!message.isNullOrBlank()) {
            if (message.startsWith("Đã") || message.startsWith("Đang"))
                com.example.engine.EngineDiagnosticLogger.info("LoRAManager", "$modelId · $message")
            else com.example.engine.EngineDiagnosticLogger.warn("LoRAManager", "$modelId · $message")
            kotlinx.coroutines.delay(4_000)
            if (status == message) status = null
        }
    }

    LaunchedEffect(isRuntimeBusy) {
        if (!isRuntimeBusy) refreshNativeReport()
    }

    LaunchedEffect(repository, libraryRevision) {
        try {
            refreshNativeReport()
            val loaded = withContext(Dispatchers.IO) {
                Triple(repository.list(), repository.isUseLoraEnabled(), repository.legacyCandidates())
            }
            adapters = loaded.first
            useLoras = loaded.second
            legacyFiles = loaded.third
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            status = error.message ?: "Không đọc được cấu hình LoRA. MyAI giữ nguyên các file và không ghi đè cấu hình lỗi."
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = null
            try {
                val importedName = withContext(Dispatchers.IO) {
                    repository.importFromUri(context, uri)
                }
                adapters = withContext(Dispatchers.IO) { repository.list() }
                importAnalysis = withContext(Dispatchers.IO) {
                    repository.analyzeModelTargets(importedName)
                }
                useLoras = withContext(Dispatchers.IO) { repository.isUseLoraEnabled() }
                val activeFiles = if (useLoras) adapters.filter { it.enabled && it.strength > 0f }
                    .map { it.fileName }.toSet() else emptySet()
                val importedActive = importedName in activeFiles
                status = if (importedActive) {
                    "Đã nhập và bật " + importedName + " cho " + modelName + ". MyAI sẽ gửi adapter trong request tạo ảnh kế tiếp; native tensor matching vẫn cần được xác nhận qua log."
                } else {
                    "Đã nhập " + importedName + " nhưng adapter đang tắt. Hãy kiểm tra trạng thái tương thích trước khi bật."
                }
                Toast.makeText(context, status, Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                status = error.message ?: "Không nhập được LoRA."
                Toast.makeText(context, "Nhập LoRA thất bại: " + status, Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    fun persistAdapters(updated: List<ManagedDitLora>) {
        val previous = adapters
        adapters = updated
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.save(updated) } }
                .onSuccess {
                    adapters = runCatching { withContext(Dispatchers.IO) { repository.list() } }
                        .getOrDefault(updated)
                }
                .onFailure {
                    status = it.message ?: "Không lưu được cấu hình LoRA."
                    // Do not leave a switch/strength value looking active when
                    // the per-model selection could not be persisted.
                    adapters = runCatching { withContext(Dispatchers.IO) { repository.list() } }
                        .getOrDefault(previous)
                }
        }
    }

    fun setMasterSwitch(enabled: Boolean) {
        scope.launch {
            busy = true
            status = null
            try {
                withContext(Dispatchers.IO) { repository.setUseLoraEnabled(enabled) }
                useLoras = enabled
                status = if (enabled) {
                    "Đã bật LoRA. Chỉ các adapter được chọn mới tham gia tạo ảnh."
                } else {
                    "Đã tắt LoRA. Model sẽ tạo ảnh bằng trọng số gốc."
                }
            } catch (error: Exception) {
                status = error.message ?: "Không lưu được trạng thái LoRA."
            } finally {
                busy = false
            }
        }
    }

    fun downloadSelectedCatalogEntries() {
        val selectedCatalogEntries = DIT_LORA_CATALOG.filter {
            it.supportsModel(modelId, familyId) &&
                it.downloadUrl != null &&
                it.fileName in selectedCatalogFileNames
        }
        if (selectedCatalogEntries.isEmpty()) {
            status = "Chọn ít nhất một LoRA có liên kết tải trực tiếp."
            return
        }
        scope.launch {
            busy = true
            status = "Đang kiểm tra thư viện LoRA trên thiết bị…"
            val completed = mutableListOf<String>()
            val completedIdentities = mutableSetOf<String>()
            val failures = mutableListOf<String>()
            try {
                // Do not trust the Composable's cached list when deciding whether
                // a download is needed. Another screen/repository may have changed it.
                adapters = withContext(Dispatchers.IO) { repository.list() }
                val installedIdentities = adapters.map {
                    DitLoraIdentity.canonicalFileName(it.fileName)
                }.toSet()
                val requiredBaseIdentities = selectedCatalogEntries.mapNotNull {
                    DitLoraIdentity.requiredCompanion(familyId, it.fileName)
                }.toSet()
                // A selected Turbo remains a dependency request even when that
                // Turbo file is already installed; repair a missing same-version
                // Base adapter rather than treating the library as complete.
                val expandedEntries = DIT_LORA_CATALOG.filter {
                    DitLoraIdentity.canonicalFileName(it.fileName) in requiredBaseIdentities &&
                        it.supportsModel(modelId, familyId) && it.downloadUrl != null
                } + selectedCatalogEntries
                val selectedEntries = expandedEntries
                    .distinctBy { DitLoraIdentity.canonicalFileName(it.fileName) }
                    .filterNot {
                        DitLoraIdentity.canonicalFileName(it.fileName) in installedIdentities
                    }
                if (selectedEntries.isEmpty()) {
                    selectedCatalogFileNames = selectedCatalogFileNames - selectedCatalogEntries.map { it.fileName }.toSet()
                    status = "Các LoRA và thành phần phụ thuộc đã có sẵn trong thư viện. Danh sách đã được làm mới."
                    return@launch
                }

                status = "Đang tải/xác minh ${selectedEntries.size} thành phần LoRA…"
                val readyBaseIdentities = installedIdentities.toMutableSet()
                for (entry in selectedEntries) {
                    val entryIdentity = DitLoraIdentity.canonicalFileName(entry.fileName)
                    val requiredBase = DitLoraIdentity.requiredCompanion(familyId, entryIdentity)
                    if (requiredBase != null && requiredBase !in readyBaseIdentities) {
                        failures += "${entry.title} cần $requiredBase. Tệp này chưa tải thành công."
                        continue
                    }
                    val candidateUrls = listOfNotNull(entry.downloadUrl) + entry.fallbackDownloadUrls
                    var lastFailure: Exception? = null
                    var savedFileName: String? = null
                    for (url in candidateUrls) {
                        if (savedFileName != null) break
                        try {
                            savedFileName = withContext(Dispatchers.IO) {
                                progressFlow.value = DitLoraDownloadProgress(entry.fileName, 0L, -1L)
                                repository.downloadFromUrl(
                                    url,
                                    entry.fileName,
                                    entry.initialStrength,
                                    expectedSha256 = entry.sha256,
                                    civitaiToken = civitaiKey,
                                    huggingFaceToken = huggingFaceKey
                                ) { bytes, total ->
                                    progressFlow.value = DitLoraDownloadProgress(entry.fileName, bytes, total)
                                }
                            }
                        } catch (error: Exception) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            com.example.engine.EngineDiagnosticLogger.error("LoRADownload",
                                "model=$modelId file=${entry.fileName} host=${url.substringAfter("://").substringBefore("/")} error=${error.message}")
                            lastFailure = error
                        }
                    }
                    if (savedFileName != null) {
                        completed += savedFileName
                        completedIdentities += DitLoraIdentity.canonicalFileName(savedFileName)
                        readyBaseIdentities += entryIdentity
                    } else {
                        failures += "${entry.title}: ${lastFailure?.message ?: "Tất cả mirror đều lỗi"}"
                    }
                }

                adapters = withContext(Dispatchers.IO) { repository.list() }
                useLoras = withContext(Dispatchers.IO) { repository.isUseLoraEnabled() }
                selectedCatalogFileNames = selectedCatalogFileNames.filterNot {
                    DitLoraIdentity.canonicalFileName(it) in completedIdentities
                }.toSet()
                status = buildString {
                    if (completed.isNotEmpty()) {
                        append("Đã lưu vào thư viện: ")
                        append(completed.joinToString())
                        append(". Xem trạng thái bật và trọng số trong danh sách bên dưới.")
                    }
                    if (failures.isNotEmpty()) {
                        if (isNotEmpty()) append(" ")
                        append("Tải thất bại: ")
                        append(failures.joinToString(" · "))
                    }
                    if (isEmpty()) append("Không có LoRA nào được tải.")
                }
                Toast.makeText(context, status, Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                status = error.message ?: "Không thể cập nhật thư viện LoRA."
                Toast.makeText(context, status, Toast.LENGTH_LONG).show()
            } finally {
                runCatching {
                    adapters = withContext(Dispatchers.IO) { repository.list() }
                    useLoras = withContext(Dispatchers.IO) { repository.isUseLoraEnabled() }
                }
                progressFlow.value = null
                busy = false
            }
        }
    }

    fun downloadOneCatalogEntry(entry: DitLoraCatalogEntry) {
        if (entry.downloadUrl == null || entry.fileName.isBlank()) return
        scope.launch {
            busy = true
            val completed = mutableListOf<String>()
            val completedIdentities = mutableSetOf<String>()
            val failures = mutableListOf<String>()
            try {
                // Refresh from disk before checking dependencies or preventing duplicates.
                adapters = withContext(Dispatchers.IO) { repository.list() }
                val installedIdentities = adapters.map {
                    DitLoraIdentity.canonicalFileName(it.fileName)
                }.toSet()
                val entryIdentity = DitLoraIdentity.canonicalFileName(entry.fileName)

                // Turbo depends on the matching Omni version, never on a
                // different-generation base adapter. The merged v0.2 checkpoint
                // already contains v0.2 Base; the original v0.1 release is Base-only.
                val requiredOmniBase = DitLoraIdentity.requiredCompanion(familyId, entryIdentity)
                val requiredIdentities = listOfNotNull(requiredOmniBase, entryIdentity).toSet()

                // Do not early-return just because the clicked Turbo file exists:
                // repair a missing same-version Base companion first.
                val missingInstalledDependencies = requiredIdentities - installedIdentities
                if (missingInstalledDependencies.isEmpty()) {
                    status = "Các thành phần LoRA bắt buộc đã có trong thư viện. Danh sách đã được làm mới."
                    return@launch
                }

                val catalogEntries = (listOf(entry) + DIT_LORA_CATALOG).filter {
                    DitLoraIdentity.canonicalFileName(it.fileName) in requiredIdentities &&
                        it.downloadUrl != null &&
                        it.supportsModel(modelId, familyId)
                }.distinctBy { DitLoraIdentity.canonicalFileName(it.fileName) }
                    .sortedBy { if (DitLoraIdentity.canonicalFileName(it.fileName) == requiredOmniBase) 0 else 1 }
                val availableIdentities = catalogEntries.map {
                    DitLoraIdentity.canonicalFileName(it.fileName)
                }.toSet()
                val missingCatalogItems = requiredIdentities - installedIdentities - availableIdentities
                if (missingCatalogItems.isNotEmpty()) {
                    status = "Thiếu cấu hình tải cho thành phần LoRA bắt buộc: ${missingCatalogItems.joinToString()}. Chưa thể tải đủ bộ."
                    return@launch
                }
                val entriesToDownload = catalogEntries.filterNot {
                    DitLoraIdentity.canonicalFileName(it.fileName) in installedIdentities
                }
                if (entriesToDownload.isEmpty()) {
                    status = "Các thành phần LoRA đã có sẵn. Danh sách đã được làm mới."
                    return@launch
                }

                status = if (entriesToDownload.size > 1) {
                    "Đang tải LoRA và thành phần đi kèm…"
                } else {
                    "Đang tải ${entry.title}…"
                }

                // Catalog order places Omni main before both Turbo variants.
                for (selected in entriesToDownload) {
                    val candidateUrls = listOfNotNull(selected.downloadUrl) + selected.fallbackDownloadUrls
                    var savedFileName: String? = null
                    var lastFailure: Exception? = null
                    for (url in candidateUrls) {
                        if (savedFileName != null) break
                        try {
                            savedFileName = withContext(Dispatchers.IO) {
                                progressFlow.value = DitLoraDownloadProgress(selected.fileName, 0L, -1L)
                                repository.downloadFromUrl(
                                    url,
                                    selected.fileName,
                                    selected.initialStrength,
                                    expectedSha256 = selected.sha256,
                                    civitaiToken = civitaiKey,
                                    huggingFaceToken = huggingFaceKey
                                ) { bytes, total ->
                                    progressFlow.value = DitLoraDownloadProgress(selected.fileName, bytes, total)
                                }
                            }
                        } catch (error: Exception) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            com.example.engine.EngineDiagnosticLogger.error("LoRADownload",
                                "model=$modelId file=${selected.fileName} host=${url.substringAfter("://").substringBefore("/")} error=${error.message}")
                            lastFailure = error
                        }
                    }
                    if (savedFileName != null) {
                        completed += savedFileName
                        completedIdentities += DitLoraIdentity.canonicalFileName(savedFileName)
                    } else {
                        failures += "${selected.title}: ${lastFailure?.message ?: "Tất cả nguồn tải đều lỗi"}"
                        // Do not proceed to a Turbo companion if its base adapter failed.
                        if (requiredOmniBase != null &&
                            DitLoraIdentity.canonicalFileName(selected.fileName) == requiredOmniBase) break
                    }
                }

                adapters = withContext(Dispatchers.IO) { repository.list() }
                useLoras = withContext(Dispatchers.IO) { repository.isUseLoraEnabled() }
                selectedCatalogFileNames = selectedCatalogFileNames.filterNot {
                    DitLoraIdentity.canonicalFileName(it) in completedIdentities
                }.toSet()
                status = buildString {
                    if (completed.isNotEmpty()) {
                        append("Đã tải, xác minh và lưu vào thư viện: ")
                        append(completed.joinToString())
                        append(". Xem trạng thái bật và trọng số trong danh sách bên dưới.")
                    }
                    if (failures.isNotEmpty()) {
                        if (isNotEmpty()) append(" ")
                        append("Tải thất bại: ").append(failures.joinToString(" · "))
                    }
                    if (isEmpty()) append("Không có LoRA nào được tải.")
                }
                Toast.makeText(context, status, Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                status = error.message ?: "Không thể tải LoRA."
                Toast.makeText(context, status, Toast.LENGTH_LONG).show()
            } finally {
                runCatching {
                    adapters = withContext(Dispatchers.IO) { repository.list() }
                    useLoras = withContext(Dispatchers.IO) { repository.isUseLoraEnabled() }
                }
                progressFlow.value = null
                busy = false
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            var showCatalog by remember(modelId) { mutableStateOf(false) }
            var showReport by remember(modelId) { mutableStateOf(false) }
            Text(modelName, style = MaterialTheme.typography.titleSmall)
            if (legacyFiles.isNotEmpty()) {
                var showLegacy by remember(modelId) { mutableStateOf(false) }
                OutlinedButton(onClick = { showLegacy = !showLegacy }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showLegacy) "Thu gọn kho cũ" else "Gán LoRA từ kho cũ (${legacyFiles.size})")
                }
                if (showLegacy) {
                    Text("Các tệp này chưa xác định được model. Chỉ gán tệp phù hợp cho $modelName. Sau khi gán, LoRA mặc định tắt.",
                        style = MaterialTheme.typography.bodySmall)
                    legacyFiles.forEach { file ->
                        OutlinedButton(enabled = !busy && !isRuntimeBusy, onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    withContext(Dispatchers.IO) { repository.claimLegacy(file) }
                                    status = "Đã gán $file cho $modelName."
                                } catch (error: Exception) {
                                    status = error.message ?: "Không gán được $file."
                                } finally { busy = false }
                            }
                        }) { Text("Gán · $file") }
                    }
                }
            }
            latestNativeReport?.let { report ->
                val summary = loraReportLabel(report.optString("outcome", "unknown"))
                OutlinedButton(onClick = { showReport = !showReport }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showReport) "Thu gọn báo cáo" else "Lần gần nhất · $summary ▾")
                }
                if (showReport) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val outcome = report.optString("outcome", "unknown")
                            Text(
                                "Báo cáo tensor gần nhất · ${loraReportLabel(outcome)}",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "Model: ${report.optString("model_id")} · ${report.optString("mode")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (outcome == "success_with_lora_warning" && !report.isNull("error")) {
                                Text(report.optString("error"), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary)
                            }
                            if (outcome == "failed") {
                                Text(
                                    "Giai đoạn: ${report.optString("failure_stage", "không rõ")}\nLỗi: ${report.optString("error", "không có thông tin")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            report.optJSONObject("skipped_before_send")?.let { skipped ->
                                for (file in skipped.keys()) {
                                    Text("Chưa gửi · $file · ${skipped.optString(file)}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            val rows = report.optJSONArray("adapters")
                            if (rows != null) {
                                for (index in 0 until rows.length()) {
                                    val row = rows.optJSONObject(index) ?: continue
                                    val applied = if (row.isNull("applied")) "?" else row.optInt("applied").toString()
                                    val compatible = if (row.isNull("compatible")) "?" else row.optInt("compatible").toString()
                                    val expected = if (row.isNull("runtime_expected")) compatible else row.optInt("runtime_expected").toString()
                                    val skipped = if (row.isNull("skipped")) "?" else row.optInt("skipped").toString()
                                    val unmatched = if (row.isNull("unmatched")) "?" else row.optInt("unmatched").toString()
                                    val percent = if (row.isNull("application_percent")) "?" else "${row.optInt("application_percent")}%"
                                    Text(
                                        "${row.optString("file")} · ${row.optString("native_status")}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Text(
                                        "Đã áp dụng $applied/$expected ($percent) · Tương thích $compatible · Bỏ qua $skipped · Không khớp $unmatched",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    val examples = row.optJSONArray("unmatched_examples")
                                    if (examples != null && examples.length() > 0) {
                                        Text(
                                            "Ví dụ tên tensor không khớp: " +
                                                (0 until minOf(3, examples.length())).joinToString(" | ") { examples.optString(it) },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    if (row.isNull("applied")) {
                                        Text("Chưa có bộ đếm native cho adapter này; trạng thái áp dụng chưa xác định.", style = MaterialTheme.typography.labelSmall)
                                    } else if (row.optBoolean("fully_applied")) {
                                        Text("Toàn bộ tensor tương thích đã được áp dụng; hiệu quả hình ảnh vẫn cần A/B test.", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            Text(
                                "Bộ đếm xác nhận tensor được ghép trong native graph, không xác nhận chất lượng hoặc tác động thị giác.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            status?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (message.contains("thất bại", ignoreCase = true) ||
                        message.startsWith("Không") || message.startsWith("Lỗi"))
                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Sử dụng LoRA", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (useLoras) "Đang bật · ${adapters.count { it.enabled && it.strength > 0f }} LoRA có trọng số dương"
                        else "Đang tắt · model chạy bằng trọng số gốc",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (useLoras) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = useLoras,
                    onCheckedChange = ::setMasterSwitch,
                    enabled = !busy && !isRuntimeBusy,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }

            importAnalysis.takeIf { it.isNotEmpty() }?.let { assessments ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "KẾT QUẢ PHÂN TÍCH LoRA VỪA NHẬP",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "Phân tích dựa trên model card, metadata và quy tắc tương thích đã biết. Đây chưa phải xác nhận hiệu quả bằng ảnh thực tế.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    assessments.forEach { assessment ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                assessment.modelLabel + " · " + when (assessment.status) {
                                    com.example.datalocal.DitLoraCompatibilityStatus.SOURCE_MATCH -> "Khớp danh mục · chưa xác nhận trên máy"
                                    com.example.datalocal.DitLoraCompatibilityStatus.EXPERIMENTAL -> "Có thể thử nghiệm có kiểm soát"
                                    com.example.datalocal.DitLoraCompatibilityStatus.INCOMPATIBLE -> "Không tương thích"
                                    com.example.datalocal.DitLoraCompatibilityStatus.UNKNOWN -> "Chưa đủ dữ liệu"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = when (assessment.status) {
                                    com.example.datalocal.DitLoraCompatibilityStatus.SOURCE_MATCH -> MaterialTheme.colorScheme.primary
                                    com.example.datalocal.DitLoraCompatibilityStatus.EXPERIMENTAL -> MaterialTheme.colorScheme.tertiary
                                    com.example.datalocal.DitLoraCompatibilityStatus.INCOMPATIBLE -> MaterialTheme.colorScheme.error
                                    com.example.datalocal.DitLoraCompatibilityStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Text(
                                assessment.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (familyId == "qwen_image_2_1_turbo") {
                Text(
                    "Turbo gốc cho phép thử Omni v0.2 hoặc Mira + Omni ở 8 bước, CFG 1, Euler. Chỉ chọn một bản. Không dùng bộ tăng tốc Omni 4/8 bước.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (familyId == "qwen_image_2_1") {
                Text(
                    "Chọn Omni v0.1 hoặc v0.2. Bật Turbo 4 hoặc 8 bước sẽ chọn Omni cùng phiên bản, mỗi tệp có trọng số 1. Hai tệp chiếm 2/8 vị trí, còn 6 vị trí cho LoRA khác. Tắt Turbo để quay về lịch của Omni.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (familyId == "qwen_image_2_1_omni") {
                Text(
                    "Omni v0.2 đã nằm trong trọng số model. Chọn riêng Turbo 8-step hoặc 4-step; không cài lại Omni v0.2. Mỗi adapter Turbo cần strength 1.0 và CFG 1.0.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (familyId == "qwen_image_2_1_uncensored_gguf") {
                Text(
                    "Với RaymondJ GGUF, hãy dùng Omni v0.2 Base cùng Turbo v0.2 nếu muốn chạy 4 hoặc 8 bước.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (familyId == "qwen_image_2_1_turbo") {
                Text(
                    "Qwen Image 2.1 Turbo giữ lịch native 8 bước. Có thể bật thử LoRA được huấn luyện cho Base vì cùng kiến trúc; các LoRA đó vẫn đánh dấu EXPERIMENTAL và báo cáo tensor cho biết mức ánh xạ thực tế. Nếu dùng ID, MyAI yêu cầu Quality ở strength 1.0.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val hasCatalog = DIT_LORA_CATALOG.any { it.supportsModel(modelId, familyId) }
            if (hasCatalog) {
                OutlinedButton(onClick = { showCatalog = !showCatalog }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showCatalog) "Thu gọn thư viện" else "Tìm và tải LoRA ▾")
                }
            }
            if (showCatalog && hasCatalog) {
                val uriHandler = LocalUriHandler.current
                val catalogForModel = DIT_LORA_CATALOG.filter { it.supportsModel(modelId, familyId) }
                val categories = catalogForModel.flatMap { listOf(it.category) + it.collections }.distinct()
                val installedFileNames = adapters.map { it.fileName }
                val installedKeys = installedFileNames.map { DitLoraIdentity.canonicalFileName(it) }.toSet()
                val selectedDownloadCount = catalogForModel.asSequence()
                    .filter { it.downloadUrl != null && it.fileName in selectedCatalogFileNames }
                    .flatMap { entry ->
                        listOfNotNull(DitLoraIdentity.requiredCompanion(familyId, entry.fileName),
                            DitLoraIdentity.canonicalFileName(entry.fileName)).asSequence()
                    }.distinct().count { it !in installedKeys }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("THƯ VIỆN LoRA", style = MaterialTheme.typography.titleSmall)
                    Text(
                    "File LoRA nằm trong thư viện dùng chung giữa các model DiT, SD 1.5 và SDXL; lựa chọn bật/tắt và strength vẫn được lưu riêng cho $modelName.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (catalogForModel.any { entry ->
                            (listOfNotNull(entry.downloadUrl) + entry.fallbackDownloadUrls).any { it.startsWith("https://huggingface.co/") }
                        }) {
                        OutlinedTextField(
                            value = huggingFaceKey,
                            onValueChange = { huggingFaceKey = it.trim() },
                            enabled = !busy,
                            singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
                            ),
                            label = { Text("Token đọc Hugging Face · tùy chọn, không lưu") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(onClick = { uriHandler.openUri("https://huggingface.co/settings/tokens") }) {
                            Text("Quản lý token Hugging Face")
                        }
                    }
                    if (catalogForModel.any { it.downloadUrl == null || it.downloadUrl.startsWith("https://civitai.com/") ||
                            it.fallbackDownloadUrls.any { url -> url.startsWith("https://civitai.com/") } }) {
                        Text("Một số LoRA Civitai yêu cầu đăng nhập. Nhập khóa API để tải trong ứng dụng hoặc mở trang nguồn rồi nhập tệp .safetensors.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = civitaiKey,
                            onValueChange = { civitaiKey = it.trim() },
                            enabled = !busy,
                            singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
                            ),
                            label = { Text("Khóa API Civitai · không lưu") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(onClick = { uriHandler.openUri("https://civitai.com/user/account") }) {
                            Text("Quản lý khóa Civitai")
                        }
                    }
                    OutlinedTextField(
                        value = catalogSearch,
                        onValueChange = { catalogSearch = it },
                        singleLine = true,
                        label = { Text("Tìm LoRA theo tên hoặc mô tả") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        (listOf("Tất cả") + categories).forEach { category ->
                            FilterChip(
                                selected = selectedCatalogCategory == category,
                                onClick = { selectedCatalogCategory = category },
                                label = { Text(category) }
                            )
                        }
                    }
                    downloadProgress?.let { progress ->
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            val percent = progress.percent
                            Text(
                                if (percent != null) "Đang tải ${progress.fileName} · $percent%"
                                else "Đang tải ${progress.fileName} · ${progress.downloadedBytes / (1024L * 1024L)} MB",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (percent != null) {
                                LinearProgressIndicator(
                                    progress = percent / 100f,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${selectedDownloadCount} mục đã chọn",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = ::downloadSelectedCatalogEntries,
                            enabled = !busy && selectedDownloadCount > 0
                        ) {
                            Text(if (busy) "Đang tải…" else "Tải mục đã chọn")
                        }
                    }
                    categories.forEach { category ->
                        val query = catalogSearch.trim()
                        val categoryItems = catalogForModel.filter {
                            (it.category == category || (selectedCatalogCategory != "Tất cả" && category in it.collections)) &&
                                (selectedCatalogCategory == "Tất cả" || selectedCatalogCategory == category) &&
                                (query.isBlank() || it.fileName.contains(query, ignoreCase = true) || it.title.contains(query, ignoreCase = true) ||
                                    it.description.contains(query, ignoreCase = true) ||
                                    it.fileInfo.contains(query, ignoreCase = true))
                        }
                        if (categoryItems.isNotEmpty()) {
                            Text(
                                category.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            categoryItems.forEach { entry ->
                                val isAlreadyInstalled =
                                    (entry.fileName.isNotBlank() &&
                                        DitLoraIdentity.isInstalled(entry.fileName, installedFileNames)) ||
                                        entry.installedNamePrefixes.any { prefix ->
                                            installedFileNames.any { installed ->
                                                installed.startsWith(prefix, ignoreCase = true)
                                            }
                                        }
                                val requiredOmniBase = DitLoraIdentity.requiredCompanion(familyId, entry.fileName)
                                val needsOmniBaseRecovery = requiredOmniBase != null &&
                                    isAlreadyInstalled &&
                                    !DitLoraIdentity.isInstalled(requiredOmniBase, installedFileNames)
                                val canDownloadOrRepair = !busy &&
                                    (!isAlreadyInstalled || needsOmniBaseRecovery)
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (entry.downloadUrl != null) {
                                            Checkbox(
                                                checked = entry.fileName in selectedCatalogFileNames,
                                                onCheckedChange = { checked ->
                                                    // Storage is independent of runtime exclusivity.
                                                    // Download both schedules if requested. Resolve only the
                                                    // missing companions when the batch actually starts.
                                                    selectedCatalogFileNames = if (checked)
                                                        selectedCatalogFileNames + entry.fileName
                                                    else selectedCatalogFileNames - entry.fileName
                                                },
                                                enabled = canDownloadOrRepair
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(entry.title, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                entry.fileInfo,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        when {
                                            isAlreadyInstalled -> Text(
                                                "Đã tải",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            entry.downloadUrl == null -> Text(
                                                "Chỉ mở nguồn",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        entry.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Kiểm duyệt: ${entry.moderationLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.moderationLabel.startsWith("Không có bộ lọc")) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (entry.downloadUrl != null) {
                                        OutlinedButton(
                                            onClick = { downloadOneCatalogEntry(entry) },
                                            enabled = canDownloadOrRepair,
                                            modifier = Modifier.align(Alignment.End)
                                        ) {
                                            Text(
                                                when {
                                                    needsOmniBaseRecovery -> "Tải thành phần còn thiếu"
                                                    !isAlreadyInstalled && requiredOmniBase == DitLoraIdentity.QUALITY -> "Tải ID và Quality"
                                                    isAlreadyInstalled -> "Đã tải"
                                                    entry.fileName == "pussy_concepts_qwen_image_2.1.safetensors" -> "Tải để thử nghiệm"
                                                    entry.fileName == "FemaleNudityHelper_-_Qwen_2.1.safetensors" -> "Tải thử nghiệm (chưa bật)"
                                                    entry.category == "Giải phẫu" -> "Tải xuống (chưa bật)"
                                                    DitLoraIdentity.omniBaseForTurbo(entry.fileName) != null &&
                                                        familyId in setOf("qwen_image_2_1", "qwen_image_2_1_uncensored_gguf") ->
                                                        "Tải Omni Base + Turbo cùng phiên bản"
                                                    entry.fileName == DitLoraIdentity.OMNI_V01_TURBO_8 ||
                                                        entry.fileName == DitLoraIdentity.OMNI_V02_TURBO_8 -> "Tải Turbo 8 bước"
                                                    entry.fileName == DitLoraIdentity.OMNI_V01_TURBO_4 ||
                                                        entry.fileName == DitLoraIdentity.OMNI_V02_TURBO_4 -> "Tải Turbo 4 bước"
                                                    familyId == CyberXlLoras.MODEL || familyId == AbsoluteLoras.MODEL || familyId == Klein4Adapters.MODEL || familyId == ZImageAdapters.MODEL || entry.fileName in Klein9Adapters.byFile ||
                                                    entry.fileName in Qwen21Adapters.byFile || (entry.category == "Chân thật" && familyId == "flux2_klein_9b") -> "Tải & xác minh (chưa bật)"
                                                    else -> "Tải trực tiếp"
                                                }
                                            )
                                        }
                                    }
                                    if (entry.infoUrl != null && (familyId == KreaLoras.MODEL || familyId == Klein4Adapters.MODEL || familyId == ZImageAdapters.MODEL || entry.fileName in Klein9Adapters.byFile || entry.fileName in Qwen21Adapters.byFile || entry.downloadUrl == null ||
                                            entry.downloadUrl.startsWith("https://civitai.com/"))) {
                                        OutlinedButton(
                                            onClick = { uriHandler.openUri(entry.infoUrl) },
                                            enabled = !busy,
                                            modifier = Modifier.align(Alignment.End)
                                        ) { Text(entry.sourceActionLabel) }
                                    }
                                    if (entry.downloadUrl == null && entry.fileName.isNotBlank() && !isAlreadyInstalled) {
                                        var source by remember(modelId, entry.fileName) { mutableStateOf("") }
                                        OutlinedTextField(
                                            value = source,
                                            onValueChange = { source = it.trim() },
                                            label = { Text("Link tệp Hugging Face hoặc API Civitai") },
                                            singleLine = true,
                                            enabled = !busy,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                val url = runCatching { java.net.URL(source) }.getOrNull()
                                                if (url != null && repository.isSupportedDownload(url) &&
                                                    (repository.isCivitaiWeight(url) || "/resolve/" in url.path)) {
                                                    downloadOneCatalogEntry(entry.copy(downloadUrl = source))
                                                } else {
                                                    status = "Cần link HTTPS trực tiếp /resolve/ hoặc /api/download/models/ theo phiên bản."
                                                }
                                            },
                                            enabled = source.isNotBlank() && !busy,
                                            modifier = Modifier.align(Alignment.End)
                                        ) { Text("Tải từ liên kết của bạn") }
                                    }
                                    if ((entry.downloadUrl == null || entry.downloadUrl.startsWith("https://civitai.com/")) && !isAlreadyInstalled) {
                                        OutlinedButton(
                                            onClick = { picker.launch(arrayOf("*/*")) },
                                            enabled = !busy,
                                            modifier = Modifier.align(Alignment.End)
                                        ) { Text("Nhập tệp đã tải") }
                                    }
                                    if (entry.supportingAssetUrl != null) {
                                        OutlinedButton(
                                            onClick = { uriHandler.openUri(entry.supportingAssetUrl) },
                                            enabled = !busy,
                                            modifier = Modifier.align(Alignment.End)
                                        ) {
                                            Text(entry.supportingAssetLabel ?: "Mở tệp phụ trợ")
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Đã tải", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "$selectedCount/8 đã chọn · ${adapters.size} đã tải",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !busy,
                    modifier = Modifier.testTag("import_lora_from_device")
                ) {
                    Icon(MyAiIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "Đang xử lý…" else "Nhập tệp")
                }
            }

            if (familyId == "qwen_image_2_1" || familyId == "qwen_image_2_1_turbo") {
                val mira = adapters.firstOrNull {
                    DitLoraIdentity.canonicalFileName(it.fileName) == DitLoraIdentity.MIRA_OMNI
                }
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !busy && mira == null,
                    modifier = Modifier.fillMaxWidth().testTag("import_mira_omni")
                ) {
                    Text(when {
                        mira == null -> "Nhập Mira Portrait + Omni v0.2 · ZIP hoặc Safetensors"
                        mira.enabled -> "Mira + Omni v0.2 · Đã chọn"
                        else -> "Mira + Omni v0.2 · Đã nhập"
                    })
                }
                Text("Dùng riêng ở mức 1.0 · Không bật thêm Mira, Omni hoặc bộ tăng tốc Omni.",
                    style = MaterialTheme.typography.bodySmall)
            }

            if (enabledAnatomyCount > 1) {
                Text(
                    "Đang bật $enabledAnatomyCount LoRA giải phẫu cùng lúc. MyAI sẽ gửi tất cả adapter đã chọn; hiệu ứng kết hợp chưa được xác minh trên Qwen Turbo. Bạn có thể tự tắt từng LoRA bất cứ lúc nào.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            if (adapters.isEmpty()) {
                Text(
                    "Chưa có LoRA. Chọn tệp .safetensors dành cho $modelName.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                adapters.forEachIndexed { index, adapter ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val adapterIdentity = DitLoraIdentity.canonicalFileName(adapter.fileName)
                    val fixedStrength = DitLoraIdentity.requiresUnitStrength(familyId, adapterIdentity, adapters)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = adapter.enabled,
                                enabled = !busy && !isRuntimeBusy && adapter.compatibilityStatus != com.example.datalocal.DitLoraCompatibilityStatus.INCOMPATIBLE,
                                onCheckedChange = { enabled ->
                                    runCatching { DitLoraIdentity.selection(familyId, adapters, adapter, enabled) }
                                        .onSuccess { persistAdapters(it) }
                                        .onFailure { status = it.message }
                                }
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(adapter.fileName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    String.format(Locale.ROOT, "%.1f MB", adapter.sizeBytes / (1024f * 1024f)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    adapter.compatibilityMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (adapter.compatibilityStatus) {
                                        com.example.datalocal.DitLoraCompatibilityStatus.SOURCE_MATCH -> MaterialTheme.colorScheme.primary
                                        com.example.datalocal.DitLoraCompatibilityStatus.EXPERIMENTAL -> MaterialTheme.colorScheme.tertiary
                                        com.example.datalocal.DitLoraCompatibilityStatus.INCOMPATIBLE -> MaterialTheme.colorScheme.error
                                        com.example.datalocal.DitLoraCompatibilityStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        try {
                                            withContext(Dispatchers.IO) { repository.removeFromModel(adapter.fileName) }
                                            adapters = withContext(Dispatchers.IO) { repository.list() }
                                            status = "Đã gỡ " + adapter.fileName + " khỏi " + modelName + ". Tệp chung vẫn còn cho các model khác."
                                        } catch (error: Exception) {
                                            status = error.message ?: "Không xóa được LoRA."
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !busy && !isRuntimeBusy
                            ) {
                                Text("Gỡ khỏi model")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (fixedStrength) "Trọng số (cố định theo recipe)" else "Trọng số",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Text(String.format(Locale.ROOT, "%.2f", adapter.strength), style = MaterialTheme.typography.labelMedium)
                        }
                        Slider(
                            value = adapter.strength,
                            onValueChange = { value ->
                                adapters = adapters.map {
                                    if (it.fileName == adapter.fileName) it.copy(strength = value) else it
                                }
                            },
                            onValueChangeFinished = {
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) { repository.save(latestAdapters) }
                                    }.onFailure {
                                        status = it.message ?: "Không lưu được trọng số LoRA."
                                    }
                                }
                            },
                            valueRange = 0f..2f,
                            steps = 39,
                            enabled = !busy && !isRuntimeBusy && !fixedStrength && adapter.compatibilityStatus != com.example.datalocal.DitLoraCompatibilityStatus.INCOMPATIBLE
                        )
                    }
                }
            }

        }
    }
}
