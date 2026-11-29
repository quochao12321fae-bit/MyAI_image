# BÁO CÁO CHI TIẾT TỪNG MÀN HÌNH — MY AI PREMIUM UI V2

Báo cáo này mô tả chi tiết các thay đổi giao diện (Trước & Sau) trên từng màn hình của ứng dụng **My AI**, đối chiếu trực tiếp với đặc tả thiết kế **Trắng – Vàng Champagne – Đen (`01_FORM_THIET_KE_UI_UX_CHI_TIET_VI.md` & `03_DESIGN_TOKENS_MYAI.json`)**.

---

## 1. Màn hình Khởi động (Splash Screen) & Biểu tượng Ứng dụng (Launcher Icon)
- **File nguồn:** `app/src/main/java/com/example/MyAiSplashScreen.kt`, `app/src/main/res/drawable/ic_myai_monogram.xml`, `ic_launcher_foreground.xml`, `ic_launcher_background.xml`.
- **Thiết kế mới:**
  - Nền trắng ngà ấm `#FAF9F6` thanh lịch thay cho nền tối cũ.
  - Trung tâm là `MyAiMonogramBadge` kích thước `84dp` với chữ `M` hình học nét đôi màu `#191919` và điểm nhấn hình thoi vàng champagne `#C6A365` ở đỉnh giữa.
  - Phía dưới là tiêu đề `My AI` (`26sp`, `#191919`), nhãn phụ `ON-DEVICE GENERATIVE STUDIO` (`11sp`, màu vàng đậm `#715325` đạt chuẩn tương phản WCAG AA trên nền sáng).
  - Thanh tiến trình mảnh `4dp` màu `#C6A365` trên nền `#F4F2ED`, phản ánh trực tiếp biến `progress` thực từ quá trình kiểm tra môi trường/model lúc khởi động (tuyệt đối không dùng bộ đếm thời gian giả).

---

## 2. Màn hình Trò chuyện Chính (Chat Screen — P0)
- **File nguồn:** `app/src/main/java/com/example/ui/screens/ChatScreen.kt`
- **Header (Chiều cao chuẩn, thoáng và cân đối):**
  - Bên trái: Nút mở Drawer (`drawer_button`) kích thước vùng chạm `48×48dp`, biểu tượng `#191919`.
  - Giữa - Trái: Cụm nhận diện gồm `MyAiMonogramBadge(size = 26.dp)` + chữ `My AI` (`18sp`, `FontWeight.SemiBold`).
  - Bên phải: Nút chọn nhanh mô hình `InstalledModelPicker` (`header_model_picker_chip`) giới hạn chiều rộng tối đa `172dp` với `TextOverflow.Ellipsis` cho tên model dài.
    - Khi đã có model cài đặt: Hiển thị chấm tròn trạng thái (`#237653` khi sẵn sàng, `#C6A365` khi đang nạp/tạo ảnh, `#89867F` khi đã cài nhưng chưa nạp).
    - Khi chưa cài đặt model nào: Hiển thị nhãn `Chưa có mô hình` với viền vàng mảnh, nhấn vào mở bảng dẫn trực tiếp tới `Model Manager`.
- **Thanh chuyển chế độ (`Trực tiếp` | `Phân tích AI`):**
  - Sử dụng `MyAiSegmentedMode` dạng viên nang trên nền `#F4F2ED`, mục đang chọn nổi trên surface `#FFFFFF` có viền `#C6A365` và chấm tròn vàng champagne.
  - Phía dưới hiển thị dòng trạng thái ngắn gọn giúp người dùng biết rõ yêu cầu sẽ đi thẳng tới bộ tạo ảnh (`Trực tiếp`) hay đi qua VLM phân tích ngữ cảnh (`Phân tích AI`).
- **Trạng thái Trống (Empty Greeting State):**
  - Đặt chính giữa màn hình với `MyAiMonogramBadge(size = 56.dp)`, khoảng thở rộng rãi.
  - Giữ nguyên câu chào bắt buộc:
    - Dòng 1: **`My AI`** (`27sp`, `#191919`, `FontWeight.SemiBold`).
    - Dòng 2: **`Xin Chào! Tôi có thể giúp được gì cho bạn?`** (`15sp`, `#66645F`).
- **Danh sách Tin nhắn & Thẻ Tạo ảnh:**
  - Bong bóng tin nhắn người dùng: Nền `#F4F2ED`, viền `1dp #E8E5DE`, chữ `#191919`.
  - Phản hồi của AI & Thẻ tạo ảnh: Surface `#FFFFFF`, viền `1dp #E8E5DE`, bo góc `18dp`. Khi đang tạo ảnh, hiển thị tiến trình thật (`step/totalSteps`) với thanh `LinearProgressIndicator` màu `#C6A365` và nút Hủy thật.
  - Khi người dùng cuộn lên xem tin cũ, nút nổi `Tin mới nhất` (`scroll_to_latest_button`) xuất hiện phía trên khung nhập liệu để cuộn mượt về cuối hội thoại.
- **Thanh Nhập liệu (Composer) & Bàn phím:**
  - Khung nhập bo góc `24dp`, nền `#FFFFFF`, viền chuyển sang `#C6A365` khi người dùng nhập văn bản hoặc đính kèm ảnh.
  - Hàng công cụ bên dưới gồm:
    - Nút `+` đính kèm ảnh (`40dp`, nền `#F4F2ED`).
    - Chip `Web` bật/tắt tìm kiếm Internet (khi bật có nền `#F5EEDF`, viền `#C6A365`, chữ `#715325`).
    - Nhãn hiển thị chế độ hiện tại (`Trực tiếp` / `Phân tích AI`).
    - Nút Gửi (`send_prompt_button`) hình tròn `40dp`: Khi có nội dung gửi sẽ có nền đen `#191919` và mũi tên màu vàng champagne `#C6A365`; khi rỗng sẽ chuyển sang trạng thái vô hiệu hóa `#F4F2ED` rõ ràng.
  - Tương thích bàn phím: Giữ nguyên cơ chế `windowSoftInputMode="adjustResize"` kết hợp `navigationBarsPadding()` chuẩn, đảm bảo thanh nhập nằm sát mép trên bàn phím (0–8dp), không sinh khoảng trắng chết.

---

## 3. Menu Điều hướng Bên trái (Left Navigation Drawer — P0)
- **File nguồn:** `app/src/main/java/com/example/ui/components/MyAiMinimalDrawer.kt`
- **Cấu trúc & Bố cục (`widthIn(max = 320.dp)`, `fillMaxWidth(0.84f)`):**
  - **Header:** Biểu tượng `MyAiMonogramBadge(34.dp)`, tên `My AI`, phụ đề `STUDIO TRÊN THIẾT BỊ` và nút đóng `X` (`drawer_close_button`, `48×48dp`).
  - **Nút hành động chính (`Trò chuyện mới`):** Thiết kế dạng thẻ CTA cao `50dp`, nền vàng nhạt `#F5EEDF`, viền `#C6A365`, biểu tượng `+` đặt trong khung tròn `#FFFFFF`.
  - **Các mục điều hướng chính (`Thư viện`, `Mô hình AI`):** Chiều cao tối thiểu `48dp`, bo góc `14dp`, khi đang active có nền `#F5EEDF`, viền `#C6A365` và thanh chỉ báo dọc `3dp` màu vàng champagne bên trái.
  - **Ô tìm kiếm (`Tìm cuộc trò chuyện`):** Hình viên nang bo tròn `999dp`, nền `#F4F2ED`, viền `#E8E5DE`, tự động lọc danh sách hội thoại thật trong Room và có nút `X` để xóa từ khóa nhanh.
  - **Danh sách `Gần đây`:** Cuộn độc lập (`weight(1f)`), hội thoại đang mở được đánh dấu bằng nền `#F5EEDF` và chấm tròn vàng `#C6A365`.
  - **Footer cố định:** Luôn nằm ở đáy Drawer với đường kẻ mảnh `#E8E5DE`, chứa 2 mục `Lịch sử và bộ nhớ` và `Cài đặt`.

---

## 4. Quản lý Mô hình AI (Model Manager — P1)
- **File nguồn:** `app/src/main/java/com/example/ui/screens/ModelManagerScreen.kt`
- **Thiết kế & Chức năng:**
  - Sử dụng `MyAiTopBar` với tiêu đề `Mô hình AI` và phụ đề hiển thị số lượng mô hình trong danh mục (hỗ trợ đầy đủ 19 mô hình cấu hình trong dự án).
  - Các tab phân loại có thanh gạch chân màu `#C6A365` và nhãn số lượng tinh gọn.
  - Mỗi thẻ mô hình (`RoundedCornerShape(18.dp)`, nền `#FFFFFF`) hiển thị rõ:
    - Tên mô hình, định dạng phần cứng (QNN NPU / CPU / நேティブ), dung lượng và độ phân giải hỗ trợ.
    - Nhãn trạng thái `MyAiStatusBadge`: `Đang dùng` (xanh `#237653`), `Đã cài` (vàng đậm `#715325` trên nền `#F5EEDF`), `Đang tải` (vàng `#9B6819`), hoặc `Lỗi` (`#B64040`).
    - Model đang được chọn có viền `#C6A365` dày `1.5dp`.
  - Tuân thủ nghiêm ngặt quy tắc: Người dùng chủ động chọn model, mỗi thời điểm chỉ nạp tối đa 1 model AI nặng, và chỉ những model đã tải đủ + kiểm tra hợp lệ mới xuất hiện trong bộ chọn nhanh ở màn hình Chat.

---

## 5. Thư viện Ảnh (Gallery Screen — P1)
- **File nguồn:** `app/src/main/java/com/example/ui/screens/GalleryScreen.kt`
- **Thiết kế & Chức năng:**
  - Header `MyAiTopBar` hiển thị tổng số ảnh đã tạo trong một badge nền `#F5EEDF` viền `#C6A365`.
  - Khi nhấn giữ hoặc chọn nhiều ảnh, thanh công cụ đa chọn xuất hiện với nền `#F5EEDF`, viền `#C6A365`, cung cấp các nút Chọn tất cả, Chia sẻ, Lưu vào máy và Xóa (kèm hộp thoại xác nhận).
  - Lưới ảnh dùng thẻ bo góc `18dp`, viền `#E8E5DE`, hiển thị ảnh thật từ bộ nhớ ứng dụng, không cắt mất nội dung khi mở trình xem chi tiết.

---

## 6. Lịch sử và Bộ nhớ (History & Memory Screen — P1)
- **File nguồn:** `app/src/main/java/com/example/ui/screens/HistoryAndMemoryScreen.kt`
- **Thiết kế & Chức năng:**
  - Đồng bộ `MyAiTopBar` và ô tìm kiếm nền `#FFFFFF` viền `#E8E5DE` (đổi sang `#C6A365` khi nhập từ khóa).
  - 5 tab dữ liệu (`Hội thoại`, `Bộ nhớ AI`, `Phong cách`, `Nhật ký Research`, `Kinh nghiệm`) dùng thanh chỉ báo `#C6A365`.
  - Toàn bộ dữ liệu đọc/ghi trực tiếp từ cơ sở dữ liệu Room v3 hiện hữu, cho phép mở lại cuộc trò chuyện cũ, đổi tên, xóa từng mục hoặc xóa toàn bộ lịch sử an toàn.

---

## 7. Cài đặt (Settings Screen — P1)
- **File nguồn:** `app/src/main/java/com/example/ui/screens/SettingsScreen.kt`, `app/src/main/java/com/example/vlm/VlmSetupCard.kt`, `app/src/main/java/com/example/vlm/VlmDiagnosticCard.kt`
- **Thiết kế & Chức năng:**
  - Các nhóm cài đặt (`Mô hình VLM trên thiết bị`, `Ngôn ngữ & Giao diện`, `Chế độ phân tích & Web`, `Tham số tạo ảnh mặc định`, `Bộ nhớ & Dữ liệu`, `Thông tin & Chẩn đoán`) được đặt trong thẻ `#FFFFFF` bo góc `18dp`, viền `1dp #E8E5DE`.
  - Tiêu đề mỗi nhóm có biểu tượng đặt trong ô vuông bo góc nền `#F5EEDF` viền `#C6A365`.
  - Mọi công tắc (`Switch`), thanh trượt (`Slider`) và bộ chọn phân đoạn (`MyAiSegmentedMode`) đều kết nối trực tiếp với `AppPreferencesManager` (DataStore/SharedPreferences) và phản hồi ngay lập tức trên toàn ứng dụng.
