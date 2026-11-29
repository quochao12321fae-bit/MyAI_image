# HƯỚNG DẪN BUILD VÀ CÀI ĐẶT TRÊN MACBOOK (APPLE SILICON / INTEL)

Tài liệu này hướng dẫn từng bước để giải nén, biên dịch và cài đặt bản nâng cấp **My AI — Premium UI V2** (`MyAI_Test_Separate_Build_Updated.zip`) trên máy Mac và thiết bị Android thực tế.

---

## 1. Yêu cầu Môi trường trên macOS
1. **JDK 17 trở lên** (Khuyến nghị JDK 17 hoặc JDK 21 đi kèm Android Studio Ladybug / Meerkat):
   ```bash
   java -version
   ```
2. **Android SDK** (đã cài đặt qua Android Studio):
   - Android SDK Platform 36 (`android-36`)
   - Android SDK Build-Tools `36.0.0` (hoặc bản tương thích)
   - Android NDK & CMake (nếu biên dịch lại phần native, mặc định các thư viện prebuilt trong `app/libs` và `jniLibs` đã được giữ nguyên).
3. **Biến môi trường `ANDROID_HOME`:**
   ```bash
   export ANDROID_HOME="$HOME/Library/Android/sdk"
   export PATH="$ANDROID_HOME/platform-tools:$PATH"
   ```

---

## 2. Giải nén & Chuẩn bị Dự án
1. Giải nén gói mã nguồn đã bàn giao:
   ```bash
   unzip MyAI_Test_Separate_Build_Updated.zip -d MyAI_Test_Separate_Build_Updated
   cd MyAI_Test_Separate_Build_Updated
   ```
2. Cấp quyền thực thi cho Gradle Wrapper (nếu chạy bằng `./gradlew` trên máy Mac):
   ```bash
   chmod +x gradlew
   ```

---

## 3. Chạy Kiểm thử Tự động (Unit & Robolectric Tests)
Để xác minh toàn bộ 46 bài kiểm thử logic, Room migration v1→v2→v3, quy tắc 19 model và bộ token giao diện Premium UI V2:
```bash
./gradlew :app:testDebugUnitTest
```
Báo cáo kết quả HTML sẽ nằm tại:
`app/build/reports/tests/testDebugUnitTest/index.html`

---

## 4. Build APK Bản Debug (`.test` — Cài song song an toàn)
Cấu hình `debug` của dự án giữ nguyên `applicationIdSuffix = ".test"` (`com.aistudio.myai.npuxqk.test`), cho phép cài đặt song song trên điện thoại mà không ghi đè dữ liệu của bản chính thức:
```bash
./gradlew :app:assembleDebug
```
- **Đường dẫn file APK sau khi build:**
  `app/build/outputs/apk/debug/app-debug.apk`
- **Cài đặt lên điện thoại Android qua cáp USB (`adb`):**
  ```bash
  adb install -r app/build/outputs/apk/debug/app-debug.apk
  ```

---

## 5. Build APK Bản Release (Giữ nguyên `com.aistudio.myai.npuxqk`)
Nếu bạn muốn nâng cấp trực tiếp lên ứng dụng `com.aistudio.myai.npuxqk` hiện có trên máy và giữ nguyên toàn bộ lịch sử Room database, model đã tải và ảnh trong Gallery, hãy cung cấp thông tin keystore hiện tại của bạn:
```bash
export KEYSTORE_PATH="/duong/dan/toi/keystore.jks"
export STORE_PASSWORD="mat_khau_keystore"
export KEY_PASSWORD="mat_khau_key"
./gradlew :app:assembleRelease
```
- **Đường dẫn file APK Release:**
  `app/build/outputs/apk/release/app-release.apk`

---

## 6. Danh mục Kiểm tra Nhanh trên Điện thoại Thực tế
Sau khi cài đặt APK lên thiết bị Android (ví dụ thiết bị dùng chip Snapdragon 8 Gen 1/2/3/Elite):
1. **Màn hình Splash & Chat:** Kiểm tra nền trắng ngà `#FAF9F6`, biểu tượng chữ `M` đính thoi vàng champagne `#C6A365`, câu chào `"My AI"` / `"Xin Chào! Tôi có thể giúp được gì cho bạn?"`.
2. **Bàn phím & Thanh nhập liệu:** Nhấn vào ô nhập tin nhắn để mở bàn phím ảo, kiểm tra khung nhập bo góc `24dp` nằm sát ngay trên bàn phím (không bị che chữ và không có khoảng trống thừa).
3. **Drawer bên trái:** Mở menu trái, kiểm tra nút `Trò chuyện mới` nền vàng nhạt `#F5EEDF`, ô `Tìm cuộc trò chuyện`, danh sách `Gần đây`, và 2 mục cố định ở đáy (`Lịch sử và bộ nhớ`, `Cài đặt`).
4. **Bộ chọn Model & Tạo ảnh thực tế:**
   - Khi chưa tải model: Nhấn vào chip `Chưa có mô hình` trên thanh tiêu đề để mở `Mô hình AI`.
   - Sau khi tải/cài đặt model QNN hoặc CPU: Kiểm tra model xuất hiện trong danh sách chọn nhanh trên Header, thử tạo ảnh ở cả hai chế độ `Trực tiếp` và `Phân tích AI`.
