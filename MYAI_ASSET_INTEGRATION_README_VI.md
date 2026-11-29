# MyAI — Tích hợp 3 hình thương hiệu (30/10/2026)

## Nguồn gốc
Dự án được chỉnh trực tiếp từ `my-ai.zip` do người dùng cung cấp, KHÔNG tạo app mới. Cả ba hình gốc được giữ về nội dung thiết kế.

## 3 hình đúng mục đích

1. **Ảnh 1** (`image(20261030-102828).png`): logo ứng dụng nền trắng/đen nét thư họa và viền vàng. Tạo các icon Android thường `mipmap-*/ic_launcher*.png`, adaptive foreground `drawable-nodpi/myai_adaptive_launcher_foreground.png`, và lưu bản gốc `drawable-nodpi/myai_app_icon_art.png`.
2. **Ảnh 2** (`image(20261030-102851).png`): hình nền khởi động chính, được lưu tại `drawable-nodpi/myai_splash_background.png`. `MyAiSplashScreen.kt` vẽ hình toàn màn hình, không đè thanh tiến trình lên logo trung tâm. Trên nền có thanh tiến trình đen-bạc/vàng champagne phát sáng, phần trăm và trạng thái thật.
3. **Ảnh 3** (`image(20261030-102940).png`): thương hiệu bên trong app. Bản nguyên gốc lưu `MYAI_IN_APP_LOGO_ORIGINAL.png`. Bản chỉ *cắt viền trắng thừa*, KHÔNG vẽ lại chữ, lưu ở `drawable-nodpi/myai_in_app_wordmark.png`. Hiển thị trên header Chat, trang chat trống và drawer.

## Phần trăm khởi động THẬT

`StartupViewModel.kt` hiện có 3 checkpoint thật:
- Hoàn tất đọc cài đặt DataStore → 33%.
- Hoàn tất kiểm tra truy vấn/migration Room → 66%.
- Hoàn tất kiểm tra/thành lập thư mục lưu model → 100%, chuyển vào ứng dụng.

Tiến trình này **không đo tải QNN, không nạp model tạo ảnh, không tải model từ Internet**. Không dùng timer giả. Animations chỉ làm mượt số liệu từ checkpoint. Trạng thái lỗi giữ nguyên phần trăm đã hoàn tất và hiển thị nút thử lại.

## Tệp đã thay đổi

- `app/src/main/java/com/example/MyAiSplashScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt` (hiệu ứng fade-out ngắn khi đã khởi động xong; không tạo tiến độ giả)
- `app/src/main/java/com/example/ui/components/MyAiDesignSystem.kt`
- `app/src/main/java/com/example/ui/components/MyAiMinimalDrawer.kt`
- `app/src/main/java/com/example/ui/screens/ChatScreen.kt`
- `app/src/main/res/values/themes.xml`
- `app/src/main/res/values-v31/themes.xml` (mới)
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` và `ic_launcher_round.xml`
- 10 PNG mipmap icon Android thay thế bằng logo từ ảnh 1
- 4 ảnh drawable-nodpi bổ sung và bản lưu ảnh 3 gốc
- `scripts/check_myai_branding.py` (mới)

`StartupViewModel.kt`, engine Local Dream, Model Manager, QNN, cấu trúc Room và application ID được giữ nguyên.

## Kiểm thử trên MacBook

```bash
cd /path/to/my-ai
python3 scripts/check_myai_branding.py
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Với bản build có thư viện native đúng ABI, APK debug dự kiến nằm ở `app/build/outputs/apk/debug/app-debug.apk`. Sau đó kiểm tra trực tiếp trên điện thoại:

- Biểu tượng màn hình chính Android và biểu tượng tròn hiển thị đúng ảnh 1.
- Android 12+ có màn hình splash ngắn do hệ điều hành vẽ trước; sau đó splash Compose hiện ảnh 2 và tiến độ thật.
- Hình nền không méo/cắt mất logo vòng vàng trên nhiều tỷ lệ màn hình.
- 33%, 66%, 100% chỉ theo các checkpoint thực; hiệu ứng thoát của splash không giả mạo tiến độ; lỗi trả về nút "Thử lại".
- Vào Chat: header và màn hình trống hiển thị ảnh 3, drawer hiển thị ảnh 3.
- Thanh nhập liệu, bàn phím, bộ chọn model đã cài đặt, history, gallery và setting không bị tác động.
- Kiểm tra chế độ tối/sáng, bàn phím, rotation, giao diện thu nhỏ, locale vi/en/zh.

### Giới hạn kiểm chứng tại đây

Không có Android SDK, NDK và điện thoại Snapdragon trong môi trường xử lý này, vì vậy chỉ kiểm tra tệp và mã nguồn tĩnh; **chưa build được APK, chưa xác nhận native runtime**.

### Lưu ý bảo vệ dữ liệu

Debug APK có `applicationIdSuffix=".test"`, do đó không ghi đè trực tiếp dữ liệu ứng dụng chính. Giữ riêng khóa ký và bản sao lưu gốc trước khi cài bản release lên ứng dụng đang dùng.
