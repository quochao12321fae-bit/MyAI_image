# Hướng dẫn cho Google AI Studio — MyAI Branding Integration

Bạn được cung cấp một ứng dụng Android **ĐÃ ĐƯỢC CHỈNH SỬA MÃ NGUỒN**.

## Mục tiêu (đã tích hợp vào source)
- Ảnh 1: logo biểu tượng trên launcher Android, cả legacy và adaptive icon.
- Ảnh 2: hình nền Splash khi khởi chạy với thanh tiến trình đen/bạc/vàng champagne có phần trăm/trạng thái theo CHECKPOINT THỰC; không cần thêm timer.
- Ảnh 3: logo MY AI trong ứng dụng: chat header, empty chat greeting và drawer.
- Tái sử dụng code gốc; không xây ứng dụng mới, không thay đổi application ID.

## Yêu cầu khi AI Studio tiếp tục phát triển
1. Đọc `MYAI_ASSET_INTEGRATION_README_VI.md` và xem các ảnh drawable trong `app/src/main/res/drawable-nodpi/`.
2. Bảo toàn chức năng của `ChatScreen`, `MyAiViewModel`, `InstalledModelPicker`, `ModelManager`, `GenieX VLM`, `Local Dream`, `QNN`, gallery/history/memory/settings.
3. Chỉ một model tạo ảnh nặng hoạt động tại một thời điểm; Quick Picker chỉ hiển thị các model đã được cài đặt và xác minh.
4. Không thay `StartupViewModel` bằng progress giả. Mốc 100% là lúc 3 checkpoint khởi động ứng dụng hoàn thành, KHÔNG phải thời gian nạp NPU/model tạo ảnh.
5. Kiểm tra tài nguyên Android theo `python3 scripts/check_myai_branding.py`.
6. Thử biên dịch Gradle trên MacBook đầy đủ SDK/NDK và kiểm thử Android device với APK trước khi tuyên bố hoàn thiện.
7. Giữ hiệu ứng fade-out ngắn của splash chỉ để hiện mốc 100%, không kéo dài tiến trình bằng timer.
8. Bàn giao ZIP dự án đã build, APK nếu build thật thành công, và báo cáo test có bước thực tế.

## Các file có thể cần chú ý
- `MyAiSplashScreen.kt` : splash + progress.
- `StartupViewModel.kt`: nguồn thông tin khởi động thực, giữ nguyên logic hiện tại.
- `MainActivity.kt`: trạng thái khởi động, chuyển vào ứng dụng khi ready.
- `MyAiDesignSystem.kt`: reusable `MyAiBrandWordmark`.
- `ChatScreen.kt`: wordmark trong header/chat welcome, giữ chooser.
- `MyAiMinimalDrawer.kt`: wordmark của drawer.
- `res/mipmap*` + `res/drawable-nodpi`: asset gốc.
- `res/values/themes.xml` + `res/values-v31/themes.xml`: chống màn hình trắng trước splash Compose.
