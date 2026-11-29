# GIỚI HẠN KỸ THUẬT & MÔI TRƯỜNG KIỂM THỬ (KNOWN LIMITATIONS)

Tài liệu này ghi nhận trung thực các giới hạn của môi trường cloud build/test hiện tại so với thiết bị phần cứng Android Snapdragon thực tế, tuân thủ nguyên tắc **không làm giả kết quả kiểm thử phần cứng**.

## 1. Kiểm thử Inference Phần cứng Snapdragon NPU / QNN & GenieX VLM
- **Trạng thái:** `NOT TESTED` trên chip Snapdragon thực tế trong môi trường container hiện tại.
- **Nguyên nhân:** Môi trường build/test trên cloud chạy trên kiến trúc máy chủ Linux (JVM / Robolectric) không gắn NPU Qualcomm Hexagon thực tế và không có kết nối `adb` tới điện thoại vật lý.
- **Những gì ĐÃ kiểm증 bằng mã nguồn & Unit/Robolectric Test (`PASS`):**
  - Toàn bộ quy tắc quản lý vòng đời model (`ModelStateManager`, `InstalledModelsRepository`), giới hạn tối đa 1 model AI nặng hoạt động tại một thời điểm, kiểm tra tính toàn vẹn file model trước khi đưa vào `InstalledModelPicker`, và luồng phân tách `Trực tiếp` (bỏ qua VLM) với `Phân tích AI` (gọi qua pipeline phân tích) đã được kiểm thử tự động bằng bộ 46 bài test JVM/Robolectric (`gradle :app:testDebugUnitTest`).
  - Toàn bộ thư viện native (`libqnn*.so`, `libstable_diffusion_core.so`, v.v.) và cấu hình JNI/CMake của dự án gốc được giữ nguyên 100%, không bị thay thế bởi dữ liệu mô phỏng.

## 2. Kiểm thử Thực tế trên Điện thoại Android (Physical Device / TalkBack / Cử chỉ hệ thống)
- **Trạng thái:** Cần xác nhận bước cuối trên thiết bị thực thông qua file APK xuất từ dự án (xem hướng dẫn chi tiết trong `BUILD_INSTRUCTIONS_MAC.md`).
- **Thiết kế phòng ngừa đã áp dụng trong code:**
  - Tất cả nút tương tác chính (`drawer_button`, `drawer_close_button`, `send_prompt_button`, các mục menu trong Drawer, nút quay lại trên `MyAiTopBar`) đều đảm bảo vùng chạm tối thiểu `48dp` và có `contentDescription` + `testTag` rõ ràng.
  - Màn hình Chat sử dụng `windowSoftInputMode="adjustResize"` và tránh nhân đôi `imePadding()`, giúp thanh nhập liệu bám sát bàn phím trên cả điều hướng cử chỉ (Gesture Navigation) và điều hướng 3 nút (3-Button Navigation).

## 3. Font chữ Hệ thống (Typography License Safety)
- Để tuân thủ yêu cầu pháp lý trong `03_DESIGN_TOKENS_MYAI.json` (`"doNotShipBundledFontWithoutLicense": true`), ứng dụng sử dụng hệ thống `FontFamily.SansSerif` chuẩn của Android kết hợp tinh chỉnh chi tiết `fontSize`, `lineHeight`, `fontWeight` và `letterSpacing` trong `Type.kt` thay vì đóng gói file font thương mại chưa rõ giấy phép.
