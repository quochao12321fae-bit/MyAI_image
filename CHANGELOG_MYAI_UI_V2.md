# CHANGELOG — MY AI PREMIUM UI V2 (2026-10-30)

## 1. Tổng quan nâng cấp
Nâng cấp toàn diện hệ thống giao diện ứng dụng **My AI (`MyAI_Test_Separate_Build`)** sang ngôn ngữ thiết kế **Premium Minimal White – Champagne Gold – Black (Quiet Luxury)** theo đúng đặc tả trong gói bàn giao `MyAI_Premium_UI_AIStudio_2026-10-30.zip`.

- **Không thay đổi nền tảng gốc:** Giữ nguyên `applicationId = "com.aistudio.myai.npuxqk"` (cùng `.test` suffix cho bản debug), giữ nguyên engine tạo ảnh QNN/Local Dream, thư viện native `.so`, schema Room v3 (`MIGRATION_1_2`, `MIGRATION_2_3`), và toàn bộ luồng dữ liệu thật.
- **Mặc định giao diện sáng cao cấp:** Chuyển `themeMode` mặc định trong `UserAppSettings` và `AppPreferencesManager` sang `ThemeModePreference.LIGHT` để hiển thị ngay bảng màu Trắng ngà `#FAF9F6` – Trắng `#FFFFFF` – Vàng Champagne `#C6A365` – Đen `#191919`, đồng thời vẫn hỗ trợ đầy đủ chế độ Tối (`Obsidian Gold`) và Hệ thống.

---

## 2. Danh sách file tạo mới và cập nhật

### A. Hệ thống Theme, Màu sắc, Typography & Biểu tượng
1. **`app/src/main/java/com/example/ui/theme/Color.kt` (Cập nhật)**
   - Định nghĩa chính xác 14 token màu từ `03_DESIGN_TOKENS_MYAI.json`:
     - `MyAiBackgroundIvory = #FAF9F6`
     - `MyAiSurfaceWhite = #FFFFFF`
     - `MyAiSurfaceSubtle = #F4F2ED`
     - `MyAiTextPrimary = #191919`
     - `MyAiTextSecondary = #66645F`
     - `MyAiTextMuted = #89867F`
     - `MyAiChampagneGold = #C6A365`
     - `MyAiGoldDeep = #715325` (dùng cho chữ/nhãn nhỏ cần độ tương phản WCAG AA trên nền sáng)
     - `MyAiGoldTint = #F5EEDF` (nền các mục đang chọn)
     - `MyAiBorderWarm = #E8E5DE` (viền 1dp và đường phân cách mảnh)
     - `MyAiSuccess = #237653`, `MyAiWarning = #9B6819`, `MyAiError = #B64040`, `MyAiScrim = #591A1918`.
2. **`app/src/main/java/com/example/ui/theme/Theme.kt` (Cập nhật)**
   - Đồng bộ `LightColorScheme` và `DarkColorScheme` theo bảng màu Quiet Luxury mới.
3. **`app/src/main/java/com/example/ui/theme/Type.kt` (Cập nhật)**
   - Chuẩn hóa hệ thống chữ theo tỷ lệ:
     - Greeting / Display: `27sp / lineHeight 34sp` (`FontWeight.SemiBold`)
     - Screen Title / Header: `20sp–22sp / lineHeight 26sp` (`FontWeight.SemiBold`)
     - Section Header: `16sp–17sp / lineHeight 22sp` (`FontWeight.SemiBold`)
     - Body: `15sp / lineHeight 22sp` (`FontWeight.Normal`)
     - Supporting: `13sp–14sp / lineHeight 19sp`
     - Caption / Badge: `12sp / lineHeight 16sp` (`FontWeight.Medium`)
4. **`app/src/main/java/com/example/ui/components/MyAiDesignSystem.kt` (Tạo mới)**
   - Xây dựng thư viện thành phần UI dùng chung cho toàn ứng dụng:
     - `MyAiMonogramBadge`: Biểu tượng chữ `M` hình học nét đôi với điểm nhấn thoi vàng champagne `#C6A365` ở đỉnh giữa.
     - `MyAiTopBar`: Thanh tiêu đề chuẩn cao 60dp, nút quay lại 48×48dp, phụ đề tùy chọn và đường viền mảnh 1dp `#E8E5DE`.
     - `MyAiSegmentedMode`: Bộ chuyển chế độ dạng viên nang (`shape = CircleShape`) dùng cho `Trực tiếp | Phân tích AI` và các thiết lập chế độ.
     - `MyAiStatusBadge`: Nhãn trạng thái ngữ nghĩa (`Sẵn sàng`, `Đang nạp`, `Đã cài`, `Đang dùng`, `Lỗi`).
     - `MyAiSectionLabel`, `MyAiEmptyStateCard`, `myAiFilterChipColors`, `myAiFilterChipBorder`, `myAiSwitchColors`, `myAiPrimaryButtonColors`.
5. **Logo & Adaptive Icon (`app/src/main/res/drawable/`)**
   - `ic_myai_monogram.xml` (Tạo mới): Vector monogram chữ `M` kết hợp điểm nhấn kim cương vàng champagne `#C6A365`.
   - `ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml` (Cập nhật): Đồng bộ biểu tượng ứng dụng ngoài màn hình chính Android với khung nền trắng ngà `#FAF9F6`, thẻ trắng viền `#E8E5DE`, chữ `M` đen `#191919` và điểm nhấn `#C6A365`.

### B. Màn hình chính và Điều hướng (P0)
6. **`app/src/main/java/com/example/MainActivity.kt` (Cập nhật)**
   - Áp dụng `scrimColor = MyAiScrim` (`#591A1918`) cho `ModalNavigationDrawer`.
7. **`app/src/main/java/com/example/MyAiSplashScreen.kt` (Cập nhật)**
   - Nâng cấp màn hình khởi động theo phong cách Trắng ngà `#FAF9F6` + `MyAiMonogramBadge(size = 84.dp)` + thanh tiến trình mảnh 4dp màu vàng champagne `#C6A365` phản ánh trạng thái khởi tạo thực tế (`progress` thật, không dùng fake timer).
8. **`app/src/main/java/com/example/ui/components/MyAiMinimalDrawer.kt` (Cập nhật)**
   - Thiết kế lại Drawer bên trái (`widthIn(max = 320.dp)`, `fillMaxWidth(0.84f)`):
     - Header gồm `MyAiMonogramBadge(size = 34.dp)`, tiêu đề `My AI` + phụ đề `STUDIO TRÊN THIẾT BỊ` màu `#715325`, và nút đóng `X` chuẩn 48×48dp.
     - Nút CTA `Trò chuyện mới` nổi bật với nền `#F5EEDF`, viền `#C6A365`, chiều cao 50dp.
     - Danh sách điều hướng (`Thư viện`, `Mô hình AI`) có thanh chỉ báo dọc 3dp màu `#C6A365` khi đang chọn.
     - Ô `Tìm cuộc trò chuyện` bo tròn 999dp, nền `#F4F2ED`, có nút xóa nhanh khi đang nhập.
     - Danh sách `Gần đây` hiển thị chấm vàng champagne cho hội thoại đang mở và trạng thái trống lịch sự khi chưa có hội thoại.
     - Footer cố định ở đáy với `Lịch sử và bộ nhớ` và `Cài đặt`.
9. **`app/src/main/java/com/example/ui/screens/ChatScreen.kt` (Cập nhật)**
   - **Header:** Nút menu 48×48dp, cụm nhận diện `MyAiMonogramBadge(26.dp)` + `My AI`, và pill chọn model `InstalledModelPicker` (`widthIn(max = 172.dp)`, nền `#FFFFFF`, viền `#E8E5DE` hoặc `#C6A365` khi sẵn sàng, chấm trạng thái ngữ nghĩa).
   - **Mode Bar:** Bộ chuyển `Trực tiếp | Phân tích AI` sử dụng `MyAiSegmentedMode` rõ ràng, tinh tế, kèm dòng mô tả ngắn gọn bên dưới.
   - **Empty State:** Hiển thị `MyAiMonogramBadge(56.dp)` và giữ chính xác câu chào:
     - Tiêu đề: `My AI` (`27sp`, `#191919`)
     - Nội dung: `Xin Chào! Tôi có thể giúp được gì cho bạn?` (`15sp`, `#66645F`)
   - **Message List & Image Cards:** Bong bóng tin nhắn của người dùng nền `#F4F2ED` viền `#E8E5DE`, thẻ kết quả AI nền `#FFFFFF` viền `#E8E5DE` bo góc 18dp, thanh tiến trình tạo ảnh màu `#C6A365`, nút cuộn xuống tin mới nhất (`scroll_to_latest_button`) nổi phía trên composer.
   - **Composer & Keyboard:** Khung nhập bo góc 24dp nền `#FFFFFF`, viền đổi sang `#C6A365` khi có nội dung hoặc ảnh đính kèm; nút `+` đính kèm ảnh, nút tìm kiếm Web bật/tắt với nền `#F5EEDF` + viền `#C6A365`, nút Gửi tròn 40dp nền `#191919` kèm biểu tượng mũi tên lên màu `#C6A365` khi sẵn sàng gửi. Giữ nguyên cơ chế `adjustResize` để thanh nhập nằm sát bàn phím (khoảng cách 0–8dp, không bị nhân đôi khoảng trắng IME).

### C. Các màn hình chức năng P1
10. **`app/src/main/java/com/example/ui/screens/ModelManagerScreen.kt` (Cập nhật)**
    - Sử dụng `MyAiTopBar`, thanh tab có chỉ báo `#C6A365`, thẻ model nền `#FFFFFF` bo góc 18dp (viền `#C6A365` 1.5dp cho model đang nạp/đang chọn), `MyAiStatusBadge` phân biệt rõ `Đang dùng`, `Đã cài`, `Đang tải`, `Chưa tải`, và `MyAiEmptyStateCard` khi danh sách trống.
11. **`app/src/main/java/com/example/ui/screens/GalleryScreen.kt` (Cập nhật)**
    - Sử dụng `MyAiTopBar` với badge đếm số lượng ảnh nền `#F5EEDF`, thanh công cụ chọn nhiều ảnh nổi bật với viền `#C6A365`, lưới ảnh bo góc 18dp viền `#E8E5DE`, hộp thoại xác nhận xóa và trình xem ảnh chi tiết toàn màn hình.
12. **`app/src/main/java/com/example/ui/screens/HistoryAndMemoryScreen.kt` (Cập nhật)**
    - Đồng bộ `MyAiTopBar`, thanh tìm kiếm bo tròn nền `#FFFFFF` viền `#E8E5DE`, 5 tab (`Hội thoại`, `Bộ nhớ AI`, `Phong cách`, `Nhật ký Research`, `Kinh nghiệm`) với chỉ báo vàng champagne và thẻ dữ liệu trắng viền mảnh.
13. **`app/src/main/java/com/example/ui/screens/SettingsScreen.kt`, `VlmSetupCard.kt`, `VlmDiagnosticCard.kt`, `MyAiFeatureStatusScreen.kt` (Cập nhật)**
    - Đồng bộ `MyAiTopBar`, các nhóm cài đặt có biểu tượng đặt trong khung `#F5EEDF` viền `#C6A365`, `Switch` và `Slider` dùng bảng màu Đen – Vàng Champagne, bộ chọn chế độ giao diện (`Sáng / Tối / Hệ thống`) và ngôn ngữ (`Tiếng Việt / English / 简体中文`) dùng `MyAiSegmentedMode`.
