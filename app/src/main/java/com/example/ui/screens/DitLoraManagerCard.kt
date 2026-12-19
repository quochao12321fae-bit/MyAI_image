package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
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
import com.example.datalocal.DitLoraRepository
import com.example.datalocal.ManagedDitLora
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class DitLoraDownloadProgress(
    val fileName: String,
    val downloadedBytes: Long,
    val totalBytes: Long
) {
    val percent: Int? get() = if (totalBytes > 0L)
        ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else null
}

private data class DitLoraCatalogEntry(
    val category: String,
    val title: String,
    val fileName: String,
    val fileInfo: String,
    val description: String,
    val downloadUrl: String? = null,
    val infoUrl: String? = null,
    val initialStrength: Float = 1.0f,
    val modelIds: Set<String> = emptySet(),
    val moderationLabel: String = "Chưa xác minh · phụ thuộc model và ứng dụng"
)

/**
 * Catalog entries are curated for Qwen Image 2.1 / 2.1 Turbo. Entries without a
 * verified runtime path are link-only and clearly explain why they cannot be installed.
 */
private val DIT_LORA_CATALOG = listOf(
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Mayradai Quality LoRA — chi tiết & ánh sáng tự nhiên",
        fileName = "Q2.1_Quality_lora.safetensors",
        fileInfo = "117 MB · rank 32 · Base-trained · thử nghiệm trên Turbo chưa xác minh",
        description = "LoRA cải thiện texture và ánh sáng. Đính chính model card: Quality được huấn luyện trên Qwen Image 2.1 Base, không phải Turbo; tác giả chưa thử inference trên Turbo. MyAI giữ trạng thái thử nghiệm, không xem là tương thích đã xác minh. Strength 1.0 theo thiết lập của tác giả. Giấy phép Qwen Research, phi thương mại.",
        downloadUrl = "https://huggingface.co/Mayradai/Qwen2.1_quality_lora/resolve/main/Q2.1_Quality_lora.safetensors?download=true",
        infoUrl = "https://huggingface.co/Mayradai/Qwen2.1_quality_lora",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Mayradai ID LoRA — giữ góc đầu khi thay mặt",
        fileName = "Q2.1_id_lora.safetensors",
        fileInfo = "59 MB · rank 16 · Turbo-trained · cần Quality LoRA · strength 0.6",
        description = "Chuyên thay mặt/đầu trong ảnh chỉnh sửa. Tác giả huấn luyện ID trên Turbo với Quality LoRA đóng băng ở strength 1.0; không dùng ID một mình. Strength ID 0.6. Chỉ dùng ảnh người đã đồng ý cho chỉnh sửa; không dùng để giả mạo hoặc quấy rối.",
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
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "FUSAL Anime V3 R80 — Base",
        fileName = "fusal-qwen-image-2.1-v3-exact-r80.safetensors",
        fileInfo = "419 MB · rank 80 · Base-only · strength 0.7–1.0",
        description = "Bản FUSAL Base mới hơn, có các phong cách cel shading, gouache, watercolor và nét mực. Trigger: fusal style. Strength khởi điểm 0.7. Không bật cùng FUSAL V2/V4/Turbo. Qwen Research License, phi thương mại.",
        downloadUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal/resolve/main/fusal-qwen-image-2.1-v3-exact-r80.safetensors?download=true",
        infoUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Anime",
        title = "FUSAL Anime V4 Preview R80 — Base",
        fileName = "fusal-qwen-image-2.1-v4-preview-r80.safetensors",
        fileInfo = "419 MB · rank 80 · Base-only · preview",
        description = "Bản preview có điều khiển pose từ ảnh tham chiếu; chưa phải bản ổn định. Dùng riêng, không chồng FUSAL V2/V3/Turbo. Strength khởi điểm 0.7.",
        downloadUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal/resolve/main/fusal-qwen-image-2.1-v4-preview-r80.safetensors?download=true",
        infoUrl = "https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1")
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
        modelIds = setOf("qwen_image_2_1")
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
        modelIds = setOf("qwen_image_2_1")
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
        modelIds = setOf("qwen_image_2_1")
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
        modelIds = setOf("qwen_image_2_1")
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
        modelIds = setOf("qwen_image_2_1")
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
        modelIds = setOf("qwen_image_2_1")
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
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Uncensored Omni v0.1",
        moderationLabel = "Không có bộ lọc riêng · theo công bố tác giả",
        fileName = "chatrlabs-omni-lora-v0.1-bf16.safetensors",
        fileInfo = "671 MB · PEFT / BF16 · strength khởi điểm 0.8",
        description = "Adapter Omni cho Qwen Image 2.1 Base. Để chạy chế độ Omni Turbo, phải dùng CÙNG adapter Turbo 8-step bên dưới; không gắn riêng lên checkpoint Qwen Image 2.1 Turbo. Strength khuyến nghị 1.0. Giấy phép Qwen Research: phi thương mại nếu chưa có giấy phép khác.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/chatrlabs-omni-lora-v0.1-bf16.safetensors?download=true",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Không kiểm duyệt",
        title = "ChatR Labs Omni Turbo 8-step companion",
        moderationLabel = "Không có bộ lọc riêng · theo công bố tác giả",
        fileName = "chatrlabs-omni-turbo-8step-fp32.safetensors",
        fileInfo = "671 MB · FP32 / PEFT · strength 1.0 · 8 steps / CFG 1",
        description = "Adapter tăng tốc được huấn luyện cho Omni đã hợp nhất. BẮT BUỘC dùng cùng ChatR Labs Omni v0.1 ở trên và chỉ dành cho Qwen Image 2.1 Base. MyAI hiện vẫn cần bổ sung bước fuse Omni và lịch FlowMatch shift_terminal=None trước khi xem đây là cấu hình đã hỗ trợ hoàn chỉnh. Không dùng file này một mình.",
        downloadUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/resolve/main/chatrlabs-omni-turbo-8step-fp32.safetensors?download=true",
        infoUrl = "https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "PhotoReal10 — Qwen Image 2.1",
        fileName = "",
        fileInfo = "80 MB · chỉ mở trang nguồn, không tự nạp",
        description = "Adapter photorealistic được công bố cho Qwen Image 2.1 Base, chưa xác nhận Turbo và định dạng tensor chưa được kiểm chứng trong MyAI. Mình không bật cài tự động để tránh nhận nhầm file không tương thích.",
        infoUrl = "https://huggingface.co/RunningHubAI/rh-pipi-qwen2.1-photoreal10-lora",
        modelIds = setOf("qwen_image_2_1")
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
        title = "RefRes v5 — phục hồi ảnh & giữ nhận dạng",
        fileName = "RefRes-v5-qwen-image-2.1.safetensors",
        fileInfo = "638 MB · Turbo 8 bước · strength 1.0 · tối đa 9 ảnh nhận dạng",
        description = "Phục hồi ảnh chân dung cũ/mờ bằng ảnh gốc và tối đa 9 ảnh tham chiếu nhận dạng (tổng tối đa 10 ảnh). Giữ gần đặc điểm khuôn mặt và bố cục; trigger không bắt buộc. Dùng 8 bước / CFG 1, strength 1.0. Chi tiết nhỏ được tái dựng, không phải khôi phục bằng chứng gốc. Qwen Research License, phi thương mại. Chạy trong MyAI cần kiểm tra tensor match trên checkpoint FP8.",
        downloadUrl = "https://huggingface.co/hc0/RefRes/resolve/main/qwen-image-2.1/RefRes-v5-qwen-image-2.1.safetensors?download=true",
        infoUrl = "https://huggingface.co/hc0/RefRes",
        initialStrength = 1.0f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chỉnh sửa",
        title = "Swap Illustration — thay nhân vật trong tranh 2D",
        fileName = "anime-swap.safetensors",
        fileInfo = "168 MB · rank 32 · Turbo 8 bước · strength 0.8",
        description = "Thay người được chọn trong tranh minh họa 2D bằng nhân vật từ ảnh tham chiếu, giữ tư thế, biểu cảm, nền, bố cục và vẽ lại theo phong cách tranh gốc. Một ảnh cảnh + tối đa 4 ảnh nhân vật. Không dành cho ảnh chụp thật. Qwen Research License, phi thương mại. Đã có tệp tải; cần kiểm tra tensor match trên MyAI.",
        downloadUrl = "https://huggingface.co/Kohei-Yamashita/swap-illustration-lora/resolve/main/anime-swap.safetensors?download=true",
        infoUrl = "https://huggingface.co/Kohei-Yamashita/swap-illustration-lora",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Restore LoRA — phục hồi ảnh cũ/ảnh nén",
        fileName = "",
        fileInfo = "159 MB · thử nghiệm với Viggle Turbo · chưa xác minh trên FP8 MyAI",
        description = "Giảm hiện tượng tạo texture quá gắt khi phóng to ảnh cũ, ảnh nén hoặc ảnh trầy xước; ưu tiên giữ bố cục và màu gần ảnh đầu vào. Tác giả thử với Viggle Turbo 8 bước và base INT8 ConvRot, chưa xác minh với checkpoint FP8 Turbo của MyAI. Strength tham khảo 1.0; ảnh nhòe thử 0.5. Chỉ mở nguồn, chưa cho tải trong ứng dụng.",
        infoUrl = "https://huggingface.co/ausboss/Qwen-Image-2.1-Restore-LoRA",
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chỉnh sửa",
        title = "Turbo Character Swap — thay người trong ảnh",
        fileName = "",
        fileInfo = "168 MB · Turbo 8 bước · giấy phép chưa rõ",
        description = "Thay người trong ảnh cảnh bằng nhân vật từ ảnh tham chiếu; dùng hai ảnh: cảnh gốc và nhân vật mẫu. Giữ nền, ánh sáng và các thành phần còn lại. Model card ghi giấy phép 'other' nên MyAI chỉ mở trang nguồn, chưa cho cài/tải.",
        infoUrl = "https://huggingface.co/akhaliq/Qwen-Image-2.1-Turbo-Character-Swap-LoRA",
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chỉnh sửa",
        title = "ForceEdit Turbo — chỉnh sửa nhiều lượt",
        fileName = "",
        fileInfo = "32 MB · rank 16 · cần dual-encoder PAB",
        description = "Dành cho chỉnh sửa ảnh liên tiếp nhiều lượt, hạn chế chi tiết bị trôi sau mỗi lần sửa. Cần cơ chế PAB đồng bộ hai encoder và quy trình riêng; runtime LoRA thường của MyAI chưa hỗ trợ nên chỉ mở nguồn, chưa thể kích hoạt.",
        infoUrl = "https://huggingface.co/ming0531/ForceEdit-Qwen-Image-2.1-Turbo",
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Elusarca Detail Enhancer — tăng texture ảnh",
        fileName = "",
        fileInfo = "Image-to-Image · chưa xác minh trên Turbo",
        description = "Tăng độ rõ và micro-texture cho ảnh đầu vào, phục hồi và phóng to sáng tạo. Chủ yếu dành cho Image-to-Image; dễ làm ảnh quá sắc nếu strength/prompt không phù hợp. Model card chưa xác nhận checkpoint Turbo riêng nên chỉ mở nguồn, chưa bật tải tự động.",
        infoUrl = "https://huggingface.co/reverentelusarca/elusarcas-qwen-2.1-detail-enhancer-lora",
        modelIds = setOf("qwen_image_2_1_turbo")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "PureLens Realism — chân dung & giải phẫu tự nhiên",
        fileName = "",
        fileInfo = "152 MB · Qwen Image 2.1 Base · link nguồn",
        description = "Tập trung ảnh người chân thật, cấu trúc cơ thể và chi tiết da. Trigger p3r4l4ns. Tác giả ghi nhận đôi khi nền rối và thử nghiệm còn hạn chế; chưa xác nhận Turbo nên chỉ xuất hiện ở Base và mở trang nguồn.",
        infoUrl = "https://civarchive.com/models/2728005?modelVersionId=3431103",
        initialStrength = 0.8f,
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Lenovo Realism — ảnh điện thoại thiếu sáng",
        fileName = "",
        fileInfo = "Qwen Image 2.1 Base · strength 0.7 · trigger l3n0v0",
        description = "Tạo phong cách ảnh chụp điện thoại bình dân: ánh sáng yếu, nhiễu ISO, màu đời thường và cảm giác ảnh nghiệp dư. Không phải LoRA tăng lỗ chân lông hay giải phẫu; chưa có xác minh Turbo. Chỉ mở trang nguồn.",
        infoUrl = "https://huggingface.co/Danrisi/lenovo_qwen2.1",
        initialStrength = 0.7f,
        modelIds = setOf("qwen_image_2_1")
    ),
    DitLoraCatalogEntry(
        category = "Chân thật",
        title = "Samsung Smartphone Realism — ảnh chụp tự nhiên",
        fileName = "",
        fileInfo = "Qwen Image 2.1 Base · trigger s2msun9",
        description = "Phong cách ảnh chụp smartphone/candid, ánh sáng có sẵn và màu ảnh đời thường. Không phải LoRA chuyên tăng chi tiết từng bộ phận; chưa có xác minh Turbo. Chỉ mở trang nguồn.",
        infoUrl = "https://huggingface.co/Danrisi/samsung_qwen2.1",
        modelIds = setOf("qwen_image_2_1")
    )
)

@Composable
fun DitLoraManagerCard(modelId: String, modelName: String, modelsRootDir: File) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(modelId, modelsRootDir) {
        DitLoraRepository(File(modelsRootDir, modelId))
    }
    var adapters by remember(modelId) { mutableStateOf(emptyList<ManagedDitLora>()) }
    var useLoras by remember(modelId) { mutableStateOf(false) }
    var busy by remember(modelId) { mutableStateOf(false) }
    var status by remember(modelId) { mutableStateOf<String?>(null) }
    val progressFlow = remember(modelId) { MutableStateFlow<DitLoraDownloadProgress?>(null) }
    val downloadProgress by progressFlow.collectAsState()
    val latestAdapters by rememberUpdatedState(adapters)
    val selectedCount = adapters.count { it.enabled }
    var selectedCatalogFileNames by remember(modelId) { mutableStateOf(emptySet<String>()) }
    var catalogSearch by remember(modelId) { mutableStateOf("") }
    var selectedCatalogCategory by remember(modelId) { mutableStateOf("Tất cả") }

    LaunchedEffect(repository) {
        val loaded = withContext(Dispatchers.IO) {
            repository.list() to repository.isUseLoraEnabled()
        }
        adapters = loaded.first
        useLoras = loaded.second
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
                val importedAdapter = adapters.firstOrNull { it.fileName == importedName }
                status = "Đã nhập " + importedName + ". " +
                    (importedAdapter?.compatibilityMessage ?: "Cần kiểm tra model đích.")
            } catch (error: Exception) {
                status = error.message ?: "Không nhập được LoRA."
            } finally {
                busy = false
            }
        }
    }

    fun persistAdapters(updated: List<ManagedDitLora>) {
        adapters = updated
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.save(updated) } }
                .onFailure { status = it.message ?: "Không lưu được cấu hình LoRA." }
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
        val selectedEntries = DIT_LORA_CATALOG.filter {
            it.modelIds.contains(modelId) &&
                it.downloadUrl != null &&
                it.fileName in selectedCatalogFileNames &&
                adapters.none { loaded -> loaded.fileName == it.fileName }
        }
        if (selectedEntries.isEmpty()) {
            status = "Chọn ít nhất một LoRA có liên kết tải trực tiếp."
            return
        }
        scope.launch {
            busy = true
            status = "Đang chuẩn bị tải ${selectedEntries.size} LoRA…"
            val completed = mutableListOf<String>()
            val failures = mutableListOf<String>()
            try {
                selectedEntries.forEach { entry ->
                    try {
                        withContext(Dispatchers.IO) {
                            progressFlow.value = DitLoraDownloadProgress(entry.fileName, 0L, -1L)
                            repository.downloadFromUrl(
                                entry.downloadUrl!!,
                                entry.fileName,
                                entry.initialStrength
                            ) { downloaded, total ->
                                progressFlow.value = DitLoraDownloadProgress(entry.fileName, downloaded, total)
                            }
                        }
                        completed += entry.fileName
                    } catch (error: Exception) {
                        failures += "${entry.title}: ${error.message ?: "Lỗi tải"}"
                    }
                }
                adapters = withContext(Dispatchers.IO) { repository.list() }
                selectedCatalogFileNames = selectedCatalogFileNames - completed.toSet()
                status = buildString {
                    if (completed.isNotEmpty()) append("Đã tải và xác minh ${completed.size} LoRA.")
                    if (failures.isNotEmpty()) {
                        if (isNotEmpty()) append(" ")
                        append("Chưa tải được: ")
                        append(failures.joinToString(" · "))
                    }
                    if (isEmpty()) append("Không có LoRA nào được tải.")
                }
            } finally {
                progressFlow.value = null
                busy = false
            }
        }
    }

    fun downloadOneCatalogEntry(entry: DitLoraCatalogEntry) {
        if (entry.downloadUrl == null || entry.fileName.isBlank()) return
        if (entry.fileName in adapters.map { it.fileName }) {
            status = "LoRA này đã được tải."
            return
        }
        scope.launch {
            busy = true
            status = "Đang tải ${entry.title}…"
            try {
                progressFlow.value = DitLoraDownloadProgress(entry.fileName, 0L, -1L)
                withContext(Dispatchers.IO) {
                    repository.downloadFromUrl(entry.downloadUrl, entry.fileName, entry.initialStrength) { downloaded, total ->
                        progressFlow.value = DitLoraDownloadProgress(entry.fileName, downloaded, total)
                    }
                }
                adapters = withContext(Dispatchers.IO) { repository.list() }
                status = "Đã tải và kiểm tra ${entry.fileName}. LoRA vẫn tắt cho đến khi bạn bật."
            } catch (error: Exception) {
                status = error.message ?: "Không tải được LoRA."
            } finally {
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
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("BỘ ĐIỀU KHIỂN LoRA", style = MaterialTheme.typography.titleMedium)
                Text(
                    modelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        if (useLoras) "Đang bật · adapter được chọn sẽ áp dụng khi tạo ảnh"
                        else "Đang tắt · model chạy bằng trọng số gốc",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (useLoras) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = useLoras,
                    onCheckedChange = ::setMasterSwitch,
                    enabled = !busy,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (modelId == "qwen_image_2_1_turbo") {
                Text(
                    "THỬ NGHIỆM CHATRLABS TRÊN TURBO: MyAI cho phép nạp cặp Omni v0.1 + Omni Turbo 8-step để kiểm tra thực tế trên checkpoint Turbo hiện tại. Đây là chế độ thử nghiệm, không phải cấu hình tương thích được tác giả xác nhận cho checkpoint Turbo gốc. Luôn bật/tắt cả hai file cùng nhau; dùng 8 bước / CFG 1 chỉ khi native scheduler đã được xác minh đúng.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (modelId == "qwen_image_2_1") {
                Text(
                    "CHẾ ĐỘ CHATRLABS OMNI TURBO: tải đủ cả hai file Omni v0.1 và Omni Turbo 8-step. MyAI áp dụng chúng như một cặp trên Qwen Image 2.1 Base; không thay bằng checkpoint Turbo gốc. Thiết lập 8 bước / CFG 1 chỉ được xác nhận sau khi native engine hỗ trợ đúng FlowMatch schedule shift_terminal=None. Trước khi có xác nhận đó, chế độ này được xem là thử nghiệm, chưa phải bản tương thích đã kiểm chứng.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (modelId == "qwen_image_2_1_turbo") {
                Text(
                    "Qwen Image 2.1 Turbo đã có sẵn lịch 8 bước. Chỉ bật adapter được huấn luyện và xác minh riêng cho Turbo. LoRA Base không được xem là tương thích chỉ vì cùng tên kiến trúc. ChatRLabs Omni cần quy trình ghép Omni + Turbo riêng; không cài như một LoRA đơn. Photorealism và 3D đa dụng chỉ hiển thị khi có adapter Turbo đã xác minh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (modelId == "qwen_image_2_1" || modelId == "qwen_image_2_1_turbo") {
                val uriHandler = LocalUriHandler.current
                val catalogForModel = DIT_LORA_CATALOG.filter { modelId in it.modelIds }
                val alreadyInstalled = adapters.map { it.fileName }.toSet()
                val selectedDownloadCount = catalogForModel.count {
                    it.downloadUrl != null &&
                        it.fileName in selectedCatalogFileNames &&
                        it.fileName !in alreadyInstalled
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("THƯ VIỆN LoRA", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Đánh dấu những adapter muốn tải. MyAI chỉ cài các tệp có định dạng đã hỗ trợ và sẽ kiểm tra Safetensors trước khi dùng.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                        listOf("Tất cả", "Không kiểm duyệt", "Chân thật", "Chỉnh sửa", "Anime", "Manga", "3D").forEach { category ->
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
                    listOf("Không kiểm duyệt", "Chân thật", "Chỉnh sửa", "Anime", "Manga", "3D").forEach { category ->
                        val query = catalogSearch.trim()
                        val categoryItems = catalogForModel.filter {
                            it.category == category &&
                                (selectedCatalogCategory == "Tất cả" || selectedCatalogCategory == category) &&
                                (query.isBlank() || it.title.contains(query, ignoreCase = true) ||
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
                                val isAlreadyInstalled = entry.fileName in alreadyInstalled
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (entry.downloadUrl != null) {
                                            Checkbox(
                                                checked = entry.fileName in selectedCatalogFileNames,
                                                onCheckedChange = { checked ->
                                                    val omniPair = setOf(
                                                        "chatrlabs-omni-lora-v0.1-bf16.safetensors",
                                                        "chatrlabs-omni-turbo-8step-fp32.safetensors"
                                                    )
                                                    val qualityIdPair = setOf(
                                                        "Q2.1_Quality_lora.safetensors",
                                                        "Q2.1_id_lora.safetensors"
                                                    )
                                                    selectedCatalogFileNames = when {
                                                        entry.fileName in omniPair ->
                                                            if (checked) selectedCatalogFileNames + omniPair else selectedCatalogFileNames - omniPair
                                                        entry.fileName == "Q2.1_id_lora.safetensors" ->
                                                            if (checked) selectedCatalogFileNames + qualityIdPair else selectedCatalogFileNames - entry.fileName
                                                        entry.fileName == "Q2.1_Quality_lora.safetensors" ->
                                                            if (checked) selectedCatalogFileNames + entry.fileName else selectedCatalogFileNames - qualityIdPair
                                                        checked -> selectedCatalogFileNames + entry.fileName
                                                        else -> selectedCatalogFileNames - entry.fileName
                                                    }
                                                },
                                                enabled = !busy && !isAlreadyInstalled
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
                                            enabled = !busy && !isAlreadyInstalled,
                                            modifier = Modifier.align(Alignment.End)
                                        ) { Text(if (isAlreadyInstalled) "Đã tải" else "Tải trực tiếp") }
                                    }
                                    if (entry.downloadUrl == null && entry.infoUrl != null) {
                                        OutlinedButton(
                                            onClick = { uriHandler.openUri(entry.infoUrl) },
                                            enabled = !busy,
                                            modifier = Modifier.align(Alignment.End)
                                        ) { Text("Mở trang nguồn") }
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
                    Text("Các adapter đã nạp", style = MaterialTheme.typography.titleSmall)
                    Text(
                        selectedCount.toString() + "/" + adapters.size + " adapter được chọn",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !busy,
                    modifier = Modifier.testTag("import_lora_from_device")
                ) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "Đang xử lý…" else "Chọn tệp .safetensors")
                }
            }

            if (adapters.isEmpty()) {
                Text(
                    "Chưa có LoRA. Chọn tệp .safetensors dành cho kiến trúc Qwen Image 2.1.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                adapters.forEachIndexed { index, adapter ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = adapter.enabled,
                                enabled = !busy && adapter.compatibilityStatus != com.example.datalocal.DitLoraCompatibilityStatus.INCOMPATIBLE,
                                onCheckedChange = { enabled ->
                                    if (adapter.compatibilityStatus == com.example.datalocal.DitLoraCompatibilityStatus.INCOMPATIBLE) {
                                        status = adapter.compatibilityMessage
                                    } else if (enabled && !adapter.enabled && selectedCount >= 8) {
                                        status = "Đã đạt giới hạn 8 LoRA cho mỗi lần tạo ảnh."
                                    } else {
                                        val omniPair = setOf(
                                            "chatrlabs-omni-lora-v0.1-bf16.safetensors",
                                            "chatrlabs-omni-turbo-8step-fp32.safetensors"
                                        )
                                        val qualityIdPair = setOf(
                                            "Q2.1_Quality_lora.safetensors",
                                            "Q2.1_id_lora.safetensors"
                                        )
                                        val fusalFamily = setOf(
                                            "fusal-qwen-image-2.1-style-hires-exact-r56.safetensors",
                                            "fusal-qwen-image-2.1-v3-exact-r80.safetensors",
                                            "fusal-qwen-image-2.1-v4-preview-r80.safetensors",
                                            "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors"
                                        )
                                        val pair = when (adapter.fileName) {
                                            in omniPair -> omniPair
                                            "Q2.1_id_lora.safetensors" -> qualityIdPair
                                            "Q2.1_Quality_lora.safetensors" -> if (!enabled) qualityIdPair else emptySet()
                                            else -> emptySet()
                                        }
                                        val updated = adapters.map {
                                            when {
                                                adapter.fileName in fusalFamily && it.fileName in fusalFamily ->
                                                    it.copy(enabled = enabled && it.fileName == adapter.fileName)
                                                it.fileName in pair && adapter.fileName in qualityIdPair ->
                                                    it.copy(enabled = enabled, strength = if (it.fileName == "Q2.1_Quality_lora.safetensors") 1.0f else 0.6f)
                                                it.fileName in pair -> it.copy(enabled = enabled, strength = 1.0f)
                                                it.fileName == adapter.fileName -> it.copy(enabled = enabled)
                                                else -> it
                                            }
                                        }
                                        if (pair.isNotEmpty() && enabled && updated.count { it.fileName in pair && it.enabled } != pair.size) {
                                            status = "Cần tải đủ các adapter bắt buộc của cặp LoRA trước khi bật."
                                        } else persistAdapters(updated)
                                    }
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
                                        com.example.datalocal.DitLoraCompatibilityStatus.VERIFIED -> MaterialTheme.colorScheme.primary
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
                                            withContext(Dispatchers.IO) { repository.delete(adapter.fileName) }
                                            adapters = withContext(Dispatchers.IO) { repository.list() }
                                            status = "Đã xóa " + adapter.fileName
                                        } catch (error: Exception) {
                                            status = error.message ?: "Không xóa được LoRA."
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                                enabled = !busy
                            ) {
                                Text("Xóa")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Trọng số", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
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
                            enabled = !busy
                        )
                    }
                }
            }

            status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it.startsWith("Không")) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
