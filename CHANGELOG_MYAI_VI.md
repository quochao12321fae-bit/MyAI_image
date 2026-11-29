# CHANGELOG NÂNG CẤP MY AI (`MyAI_Test_Separate_Build`)

**Ngày cập nhật:** 2026-10-30  
**Định danh ứng dụng:** `com.aistudio.myai.npuxqk` (Debug: `com.aistudio.myai.npuxqk.test`)  
**Cơ sở đối chiếu:** `MyAI_AIStudio_Full_Handoff_2026-10-30.zip` (`sha256_source_files.json`, `"deleted_or_missing": []`)

---

## 1. Giai đoạn P0 — Kiểm tra nền tảng & Giữ nguyên di sản mã nguồn
- Khôi phục và giữ nguyên 100% các tệp mã nguồn gốc của `MyAI_Test_Separate_Build/` (`"deleted_or_missing": []` khi đối chiếu bằng `TOOLS/compare_source.py`).
- Giữ nguyên cấu hình `applicationId = "com.aistudio.myai.npuxqk"`, `applicationIdSuffix = ".test"`, `MyAiDatabase` migration `MIGRATION_1_2`, các luồng tạo ảnh Z-Image Turbo / Local Dream, màn hình khởi động (Startup Splash tiến trình thật), ngăn kéo điều hướng trắng/bạc/champagne-gold, nút cuộn xuống mới nhất (`chat_jump_latest`) và bố cục thanh nhập liệu sát bàn phím IME.

## 2. Giai đoạn P1 — Bộ chọn Model đã cài động (0..19) & Điều phối Đơn Khay (Single-Slot Orchestrator)
- **Tạo mới `com.example.modelcatalog.InstalledModelsRepository`:**
  - Tách biệt rõ ràng **Danh mục 19 model (Catalog)** với **Danh sách model đã cài thực tế trên ổ đĩa (Installed/Selectable)**.
  - Loại bỏ hoàn toàn giới hạn cứng 6 model; hỗ trợ linh hoạt từ `0`, `1`, `6` đến toàn bộ `19` model trong danh mục.
  - Xác minh trực tiếp tệp trọng số trên đĩa (`requiredWeightFiles` đủ dung lượng tối thiểu và không còn tệp tạm `.part` hoặc thiếu `vae.safetensors`).
  - Không bao giờ giả mạo trạng thái đã cài cho `DEFAULT_MODEL_ID` (`absoluterealitycpu`) khi 0 model được cài đặt.
  - Khôi phục `lastSelectedModelId` từ `DataStore` (`AppPreferencesManager`) chỉ khi model đó vẫn còn nguyên vẹn trên ổ đĩa.
- **Nâng cấp `com.example.vlm.VlmExecutionGate` & `com.example.engine.EngineOrchestrator`:**
  - Bổ sung máy trạng thái phần cứng đơn khay (`ModelSlotState`): `IDLE -> STOPPING -> VERIFY_RELEASE -> (VLM_LOADING -> VLM_ANALYZING -> VLM_UNLOADING | IMAGE_LOADING -> IMAGE_GENERATING) -> IDLE`, và trạng thái khóa an toàn `FAILED` (fail-closed) khi giải phóng model trước thất bại.
  - Bổ sung `RequestExecutionSnapshot` (`requestToken`) gắn với từng yêu cầu tạo ảnh để ngăn hiện tượng bấm nhanh (double-tap) hoặc đổi model giữa chừng làm lệch phiên thực thi.
- **Cập nhật UI (`ChatScreen.kt`, `SettingsScreen.kt`):**
  - Cập nhật `InstalledModelPicker` hiển thị huy hiệu số lượng model đã cài thực tế, trạng thái khay RAM/NPU (`slotStatus`), và nút đặt lại khay an toàn khi gặp lỗi giải phóng.

## 3. Giai đoạn P2 — Suy luận VLM thật (`Qwen3-VL-4B-Instruct`) & Biểu mẫu Đa ngôn ngữ (`VisualPlan v1`)
- **Tạo mới `com.example.vlm.VisualPlanSchema` (`VisualPlan`, `VisualPlanParser`, `NormalizedBBox`):**
  - Triển khai đầy đủ lược đồ `VisualPlan v1` khớp với `DOCS/07_LAYOUT_SCHEMA.json`: `canvas`, `generationPrompt`, `negativePrompt`, `sceneSummary`, `imageObservations` (theo đúng thứ tự ảnh tham chiếu 1..3), `objects`, `preservedRegions`, `editableRegions`, `exactTexts`, `uncertainties`.
  - Kiểm tra chặt chẽ tính hợp lệ của tọa độ chuẩn hóa `[x, y, w, h]` trong đoạn `[0.0, 1.0]` và `sourceImageIndex < referenceCount`.
  - Phát hiện và từ chối rõ ràng đầu ra JSON bị cắt cụt hoặc sai cú pháp (không âm thầm dùng JSON hỏng).
- **Sửa lỗi cắt cụt JSON trong `com.example.vlm.GenieXVlmService`:**
  - Tăng `maxTokens` từ `256` lên `1536` khi có ảnh tham chiếu (`1024` cho văn bản thuần) và `nCtx = 4096` để `Qwen3-VL-4B-Instruct` trả về trọn vẹn cấu trúc `VisualPlan v1`.
  - Sửa cảnh báo biên dịch `redundant else` trong `GenieXVlmService.kt`.
- **Tạo mới `com.example.ai.MultilingualPromptFormParser` & mở rộng `GenerationCommandInterpreter`, `RequestConstraintPolicy`, `UiCopy`, `Localization`:**
  - Hỗ trợ phân tích yêu cầu và biểu mẫu có cấu trúc bằng **Tiếng Việt (`vi`)**, **Tiếng Anh (`en`)**, **Tiếng Bồ Đào Nha Brazil (`pt-BR`)**, và **Tiếng Trung (`zh-CN`)**.
  - Bảo toàn nguyên vẹn từng ký tự (byte-for-byte) đối với các chuỗi/mã số trong ngoặc kép hoặc trường mã số (ví dụ: `"585389"`, `"584102"`, `"53AAB"`).
- **Chuẩn hóa hướng ảnh EXIF trong `WorkspaceRepository.importAndPrepareReferenceImage`:**
  - Đọc cờ `ExifInterface.TAG_ORIENTATION` và xoay/lật bản sao làm việc về đúng chiều hiển thị mà không sửa đổi tệp ảnh gốc của người dùng.

## 4. Giai đoạn P3 — Tạo ảnh & Chỉnh sửa Chính xác (`PrecisionCompositor` & `MaskEditHistory`)
- **Tạo mới `com.example.engine.PrecisionCompositor`:**
  - Ghép pixel nguyên bản 100% (`PIXEL_COPY` / `CROP_COMPOSITE`) từ ảnh tham chiếu sang ảnh đầu ra tại các vùng cần bảo toàn (`preservedRegions`: logo, biểu tượng mạng xã hội, khung mã số, chủ thể) với kiểm chứng băm SHA-256 vùng ảnh (`exactPixelMatch == true`).
  - Vẽ lớp phủ văn bản/mã số xác định (`CANVAS_TEXT_OVERLAY`) cho các chuỗi bắt buộc trong `exactTexts` (như `"585389"`, `"584102"`, `"53AAB"`) để tránh lỗi sai nét chữ của mô hình khuếch tán.
  - Tích hợp `StrictMaskPolicy` bảo toàn toàn bộ pixel nằm ngoài vùng chọn Inpaint Mask.
- **Tạo mới `com.example.engine.MaskEditHistory`:**
  - Hỗ trợ `Undo` (`mask_undo_button`), `Redo` (`mask_redo_button`), và `Reset` (`mask_reset_button`) cho vùng chọn Inpaint Mask trên `ChatScreen`.
- **Kiểm soát năng lực model trung thực:**
  - Khi người dùng đính kèm ảnh tham chiếu với model chỉ hỗ trợ `TEXT_TO_IMAGE` (như `Z-Image Turbo`), hệ thống cảnh báo rõ ràng trong hộp thoại duyệt (`PromptPreflightReviewDialog`) và cho phép kết hợp phân tích VLM + `PrecisionCompositor` (Precision Overlay) mà không gửi nhầm yêu cầu `img2img` vào engine không hỗ trợ.

## 5. Giai đoạn P4 & P5 — Bộ đánh giá Chất lượng Xác định (`ImageQualityEvaluator`) & Bộ nhớ Kinh nghiệm (`Room v3`)
- **Tạo mới `com.example.quality.ImageQualityEvaluator`:**
  - Đánh giá khách quan ảnh đầu ra theo 3 trạng thái xác định: `PASS`, `FAIL`, `UNKNOWN` (tệp ảnh đọc được, đúng độ phân giải yêu cầu, SHA-256 tệp tham chiếu gốc không đổi, vùng giữ nguyên khớp SHA-256 pixel, và đối chiếu chữ/mã số chính xác).
  - Tuyệt đối không bịa đặt phần trăm độ chính xác giả tạo.
  - Hỗ trợ chính sách thử lại hữu hạn (`decideRetry`: opt-in, tối đa 1–2 lần trên cùng model đã chọn, không bao giờ tự ý chuyển sang model khác).
- **Nâng cấp Cơ sở dữ liệu Room lên `version = 3` (`MyAiDatabase.MIGRATION_2_3`):**
  - Thêm bảng `image_generation_experiences` (`ImageGenerationExperienceEntity`) lưu trữ lịch sử cấu hình tạo/sửa ảnh, báo cáo đánh giá chất lượng và đánh giá của người dùng (`+1` Đúng yêu cầu / `-1` Sai mô tả).
  - Bổ sung truy xuất kinh nghiệm tương tự cục bộ (`retrieveSimilarPositiveExperiences`) để gợi ý minh bạch trong hộp thoại duyệt trước khi tạo ảnh, cùng công tắc bật/tắt (`settings_experience_memory_switch`) và nút xóa/xuất dữ liệu trong `HistoryAndMemoryScreen` & `SettingsScreen`.
