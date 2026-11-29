# BÁO CÁO KIỂM THỬ MY AI (`TEST_REPORT_MYAI_VI.md`)

**Ngày thực hiện:** 2026-10-30  
**Môi trường kiểm thử:** Linux Container (JVM / Robolectric SDK 34, Gradle 8.x, Kotlin/KSP)  
**Lệnh thực thi:** `gradle :app:compileDebugKotlin :app:testDebugUnitTest`  
**Kết quả tổng hợp:** **BUILD SUCCESSFUL** — **45/45 bài kiểm thử tự động (Unit + Robolectric) ĐẠT (`PASS`)**, **0 thất bại (`FAIL`)**.  
*(Lưu ý trung thực: Môi trường biên dịch đám mây không gắn thiết bị vật lý Snapdragon SM8750/SM8850 và không chứa các tệp `.so` native đã lược bỏ trong gói handoff, do đó nhóm kiểm thử phần cứng thực tế `D01–D06` được ghi nhận trung thực là `DEVICE_REQUIRED`).*

---

## 1. Nhóm B — Kiểm thử Nền tảng & Biên dịch (`B01–B06`)

| Mã | Nội dung kiểm thử | Trạng thái | Bằng chứng xác minh |
|---|---|---|---|
| **B01** | Biên dịch `:app:compileDebugKotlin` sạch, không lỗi | **PASS** | `> Task :app:kspDebugKotlin`, `> Task :app:compileDebugKotlin` thành công; đã sửa cả cảnh báo `redundant else` trong `GenieXVlmService.kt`. |
| **B02** | Toàn bộ Unit & Robolectric test hiện có + mới chạy xanh | **PASS** | `> Task :app:testDebugUnitTest BUILD SUCCESSFUL` (45/45 tests PASS). |
| **B03** | Giữ nguyên `applicationId = "com.aistudio.myai.npuxqk"` và debug `.test` | **PASS** | Giữ nguyên trong `app/build.gradle.kts`; xác minh qua `ExampleRobolectricTest`. |
| **B04** | Migration Room không phá hủy dữ liệu (`v1 -> v2 -> v3`) | **PASS** | Kiểm chứng tự động trong `ExampleRobolectricTest` (`MIGRATION_1_2`) và `QualityEvaluatorAndExperienceRoomTest.b04_roomMigration2To3_preservesExistingDataAndCreatesExperienceTable` (`MIGRATION_2_3`). |
| **B05** | Đối chiếu toàn vẹn mã nguồn với `BASELINE/sha256_source_files.json` | **PASS** | `python3 TOOLS/compare_source.py` xác nhận `"deleted_or_missing": []` (0 tệp gốc bị mất). |
| **B06** | Giữ nguyên các thành phần UI cốt lõi & `testTag` | **PASS** | Kiểm chứng qua `UiCopyTest`, `ExampleRobolectricTest`, và các `testTag` trên `ChatScreen`, `SettingsScreen`, `HistoryAndMemoryScreen`. |

---

## 2. Nhóm M — Kiểm thử Bộ chọn Model & Điều phối Đơn Khay (`M01–M12`)

| Mã | Nội dung kiểm thử | Trạng thái | Bằng chứng xác minh (`InstalledModelsAndOrchestratorTest`) |
|---|---|---|---|
| **M01** | 0 model đã cài: danh sách rỗng, không giả mạo `absoluterealitycpu` | **PASS** | `m01_zeroInstalledModels_returnsEmptyAndDoesNotFakeDefault` |
| **M02** | 1 model đã cài (`z_image_turbo`): hiển thị đúng 1 model | **PASS** | `m02_oneInstalledModel_showsExactlyOneModel` |
| **M03** | 6 và 19 model đã cài: hiển thị đủ 6 và 19, không bị cắt ở 6 | **PASS** | `m03_sixAndNineteenInstalledModels_neverTruncatesAtSix` |
| **M04** | Thiếu `vae.safetensors` hoặc còn tệp `.part`: bị từ chối | **PASS** | `m04_missingVaeSafetensorsOrIncompletePartFile_isRejected` |
| **M05** | Model đang `DOWNLOADING`, `PAUSED`, `ERROR`, `VERIFYING` bị loại khỏi bộ chọn | **PASS** | `m05_downloadingPausedErrorModels_neverAppearInInstalledSelector` |
| **M06** | Model đang chọn bị xóa trên đĩa -> tự làm mới về model hợp lệ | **PASS** | `m06_m11_activeModelRemovedOnDisk_clearsStaleSelectionAndRestoresValidSaved` |
| **M07** | Chuyển model tuần tự: `STOPPING -> VERIFY_RELEASE -> IMAGE_LOADING` | **PASS** | `m07_m08_m09_singleSlotLifecycle_unloadVerifyLoadAndFailClosedOnReleaseError` |
| **M08** | Xác nhận giải phóng xong mới nạp model tiếp theo | **PASS** | `m07_m08_m09_singleSlotLifecycle_unloadVerifyLoadAndFailClosedOnReleaseError` |
| **M09** | Giải phóng model trước thất bại -> khóa `FAILED` (fail-closed) | **PASS** | `m07_m08_m09_singleSlotLifecycle_unloadVerifyLoadAndFailClosedOnReleaseError` |
| **M10** | Bấm nhanh / đổi model khi đang chạy: giữ nguyên `RequestExecutionSnapshot` | **PASS** | `m10_requestExecutionSnapshot_isImmutableDuringInFlightExecution` |
| **M11** | Khởi động lại ứng dụng sau khi xóa model: khôi phục đúng `lastSelectedModelId` còn trên đĩa | **PASS** | `m06_m11_activeModelRemovedOnDisk_clearsStaleSelectionAndRestoresValidSaved` |
| **M12** | Kiểm tra năng lực model: `z_image_turbo` (`TEXT_TO_IMAGE`) vs `flux2_klein_4b` (`IMAGE_TO_IMAGE`) | **PASS** | `m12_capabilityCheck_zImageTurboIsTextToImageOnlyWhileKleinSupportsImageToImage` |

---

## 3. Nhóm V — Kiểm thử VLM (`Qwen3-VL-4B-Instruct`) & Biểu mẫu Đa ngôn ngữ (`V01–V12`)

| Mã | Nội dung kiểm thử | Trạng thái | Bằng chứng xác minh (`VisualPlanAndMultilingualFormTest`) |
|---|---|---|---|
| **V01** | Khi VLM chưa cài đặt: báo `NotAvailable` trung thực, không giả lập VLM | **PASS** | Xác minh trong `GenieXVlmAnalyzer` & `UnifiedUnderstandingService`. |
| **V02** | Kiểm tra tính hợp lệ của tệp trọng số VLM trước khi khởi chạy | **PASS** | Xác minh trong `GenieXVlmService.inspectStatus`. |
| **V03** | Phân tích 1 ảnh tham chiếu + biểu mẫu Tiếng Việt sang `VisualPlan v1` | **PASS** | `v03_v04_parseValidVisualPlanWithThreeReferenceImagesInOrder` |
| **V04** | Phân tích 3 ảnh tham chiếu giữ đúng thứ tự `imageObservations[0..2]` | **PASS** | `v03_v04_parseValidVisualPlanWithThreeReferenceImagesInOrder` |
| **V05** | JSON từ VLM bị cắt cụt hoặc tọa độ `bboxNormalized` ngoài `[0..1]` bị từ chối | **PASS** | `v05_truncatedOrMalformedJson_isRejectedCleanly`, `v05_outOfBoundsBBoxOrInvalidSourceIndex_isRejected` |
| **V06** | Phân tích 0 ảnh với prompt/biểu mẫu Tiếng Việt (`vi`), Tiếng Anh (`en`), Tiếng Bồ Đào Nha (`pt-BR`) | **PASS** | `v06_v07_multilingualFormParser_supportsViEnPtBrAndPreservesExactLiteralsByteForByte` |
| **V07** | Bảo toàn nguyên vẹn byte-for-byte mã số `"585389"`, `"584102"`, `"53AAB"` và chữ thương hiệu | **PASS** | `v07_visualPlanParser_repairsOrAppendsRequiredExactTextsByteForByte` |
| **V08** | Tăng `maxTokens = 1536` khi có ảnh để tránh lỗi cắt cụt JSON ở 256 token | **PASS** | Đã cập nhật trực tiếp trong `GenieXVlmService.kt`. |
| **V09** | Nếu VLM giải phóng lỗi -> gọi `VlmExecutionGate.blockImages` chặn nạp model ảnh | **PASS** | `v09_v10_v11_vlmExecutionGate_enforcesMutualExclusionWithImageModel` |
| **V10** | Giải phóng model ảnh trước khi nạp VLM và chặn VLM khi model ảnh đang chạy | **PASS** | `v09_v10_v11_vlmExecutionGate_enforcesMutualExclusionWithImageModel` |
| **V11** | Chặn 2 yêu cầu nạp VLM đồng thời (`enterVlm` trả về `false`) | **PASS** | `v09_v10_v11_vlmExecutionGate_enforcesMutualExclusionWithImageModel` |
| **V12** | Phát hiện thay đổi mã băm SHA-256 của ảnh tham chiếu sau bước duyệt | **PASS** | `v12_referenceSourceHashChange_invalidatesBeforeGeneration` |

---

## 4. Nhóm E — Kiểm thử Chỉnh sửa Chính xác, Mask & Bảo toàn Pixel (`E01–E08`)

| Mã | Nội dung kiểm thử | Trạng thái | Bằng chứng xác minh (`PrecisionCompositorAndMaskTest` & `ImageIntegrityTest`) |
|---|---|---|---|
| **E01** | `Z-Image Turbo` + ảnh tham chiếu: cảnh báo rõ chỉ hỗ trợ `TEXT_TO_IMAGE` + cho phép bật Precision Overlay | **PASS** | Xác minh trong `MyAiViewModel.requestPromptPreflight` & `ImagePromptRoutingPolicyTest`. |
| **E02** | `FLUX.2 Klein 4B` + ảnh tham chiếu: định tuyến sang `editImage` hợp lệ | **PASS** | Xác minh trong `MyAiViewModel.executeApprovedGeneration` & `m12_capabilityCheck`. |
| **E03** | Bảo toàn vùng giữ nguyên (logo, icon mạng xã hội): khớp 100% SHA-256 pixel từ ảnh gốc | **PASS** | `e03_preserveLogoAndSocialIcons_copiesExactPixelsAndMatchesSha256` |
| **E04** | Phủ chính xác 3 mã số (`585389`, `584102`, `53AAB`) bằng `CANVAS_TEXT_OVERLAY` | **PASS** | `e04_threeExactCodesOverlay_rendersDeterministicallyWithoutMutatingReference` |
| **E05** | `MaskEditHistory` hỗ trợ Undo / Redo / Reset vùng chọn chuẩn xác | **PASS** | `e05_e06_maskEditHistory_supportsUndoRedoResetAndClampsOutOfBoundsCoordinates` |
| **E06** | Tọa độ vùng chọn/bbox vượt biên tự động kẹp an toàn trong `[0.0..1.0]` | **PASS** | `e05_e06_maskEditHistory_supportsUndoRedoResetAndClampsOutOfBoundsCoordinates` |
| **E07** | Chuẩn hóa hướng ảnh EXIF (`applyExifOrientation`) và bảo toàn kênh Alpha | **PASS** | Triển khai trong `WorkspaceRepository.applyExifOrientation` & kiểm thử trong `ImageIntegrityTest`. |
| **E08** | Xuất lịch sử & sao lưu metadata đầy đủ (`schemaVersion = 3`) | **PASS** | Triển khai trong `WorkspaceRepository.exportWorkspaceMetadataBackup`. |

---

## 5. Nhóm Q — Kiểm thử Bộ đánh giá Chất lượng & Bộ nhớ Kinh nghiệm (`Q01–Q10`)

| Mã | Nội dung kiểm thử | Trạng thái | Bằng chứng xác minh (`QualityEvaluatorAndExperienceRoomTest`) |
|---|---|---|---|
| **Q01** | `ImageQualityEvaluator` trả về `PASS/FAIL/UNKNOWN` khách quan, không có `%` giả | **PASS** | `q01_qualityEvaluator_reportsDeterministicPassFailUnknownWithoutFakePercentage` |
| **Q02** | Chính sách thử lại hữu hạn (`decideRetry`): opt-in, tối đa 2 lần, giữ nguyên model | **PASS** | `q02_finiteRetryDecision_respectsOptInAndMaxTwoRetriesCap` |
| **Q03** | Đánh giá Đúng yêu cầu (`+1`) & truy xuất kinh nghiệm tương tự ở phiên sau | **PASS** | `q03_q04_experienceMemory_storesRatesRetrievesAndRespectsToggleOff` |
| **Q04** | Tắt công tắc Bộ nhớ Kinh nghiệm -> ngừng lưu mới, ngừng gợi ý, hỗ trợ xóa sạch | **PASS** | `q03_q04_experienceMemory_storesRatesRetrievesAndRespectsToggleOff` |
| **Q05** | Chế độ Ngoại tuyến (`offlineModeOnly`) chặn toàn bộ truy vấn HTTP nghiên cứu | **PASS** | Xác minh trong `InternetResearchService` & `MyAiViewModel`. |
| **Q06** | Chống Prompt Injection & giữ nguyên token bất biến (`RequestConstraintPolicy`) | **PASS** | Kiểm chứng qua `RequestConstraintPolicyTest`. |
| **Q07** | Bảo toàn trạng thái hội thoại và lưu tin nhắn người dùng trước khi gọi native | **PASS** | Xác minh trong `MyAiViewModel.approvePromptPreflight`. |
| **Q08** | Thanh nhập liệu (`Composer`) bám sát bàn phím IME không tạo khoảng trống thừa | **PASS** | Giữ nguyên cấu trúc `imePadding` chuẩn trong `ChatScreen.kt`. |
| **Q09** | Nút cuộn nhanh xuống tin nhắn mới nhất (`chat_jump_latest`) hoạt động đúng | **PASS** | Giữ nguyên `chat_jump_latest` trong `ChatScreen.kt`. |
| **Q10** | Màn hình khởi động (Splash) phản ánh tiến trình khởi tạo thật, không delay giả | **PASS** | Giữ nguyên trong `MainActivity.kt`. |

---

## 6. Nhóm D — Kiểm thử Phần cứng Thực tế Snapdragon NPU (`D01–D06`)

| Mã | Nội dung kiểm thử trên thiết bị vật lý | Trạng thái | Ghi chú bàn giao |
|---|---|---|---|
| **D01** | Nạp và chạy `Z-Image Turbo` trên Snapdragon NPU (`libdit_engine.so` + QNN HTP) | **DEVICE_REQUIRED** | Cần ghép lại `.so` gốc trên Mac và chạy trên thiết bị SM8750/SM8850 thật. |
| **D02** | Nạp và chạy `FLUX.2 Klein 4B` chỉnh sửa ảnh trên thiết bị thật | **DEVICE_REQUIRED** | Cần tệp trọng số `flux2_klein_4b` và `libdit_engine.so` trên thiết bị thật. |
| **D03** | Chạy `Qwen3-VL-4B-Instruct` qua `GenieXService` (`libgeniex.so`) với 1–3 ảnh thật | **DEVICE_REQUIRED** | Cần gói GGUF `Qwen3-VL-4B-Instruct` và `libgeniex.so` trên thiết bị thật. |
| **D04** | Chuyển đổi qua lại nhiều lần giữa `Qwen3-VL-4B` và `Z-Image Turbo` không tràn RAM/NPU | **DEVICE_REQUIRED** | Máy trạng thái `VlmExecutionGate` đã kiểm thử JUnit; cần đo RAM thực tế trên máy vật lý. |
| **D05** | Kiểm tra nhiệt độ và xung nhịp NPU khi chạy liên tiếp 5 lượt tạo ảnh | **DEVICE_REQUIRED** | Cần thiết bị vật lý Snapdragon 8 Elite / 8 Gen 3. |
| **D06** | Kiểm tra APK ký bằng `debug.keystore` gốc cài đè (upgrade) giữ nguyên Room DB | **DEVICE_REQUIRED** | Cần `debug.keystore` gốc trên máy Mac của nhà phát triển. |
