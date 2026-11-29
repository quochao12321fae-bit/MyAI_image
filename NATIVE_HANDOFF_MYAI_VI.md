# HƯỚNG DẪN BÀN GIAO & GHÉP LẠI NATIVE TRÊN MAC (`NATIVE_HANDOFF_MYAI_VI.md`)

**Ngày lập:** 2026-10-30  
**Đối tượng áp dụng:** `MyAI_Test_Separate_Build` (`com.aistudio.myai.npuxqk`, debug `.test`)

---

## 1. Nguyên tắc Bảo mật & Toàn vẹn Nhị phân
Theo đúng quy định trong `DOCS/04_QUY_TAC_BAO_MAT_VA_BAN_GIAO.md`:
1. **Không tạo hoặc thay thế `.so` giả:** Bản bàn giao từ AI Studio chỉ cập nhật mã nguồn Kotlin/Compose, Room schema, và bộ kiểm thử đơn vị/Robolectric. Tuyệt đối không chứa bất kỳ tệp `.so`, `.jar`, `.dex` hay `debug.keystore` ngoại lai nào.
2. **Giữ nguyên 100% giao thức JNI & tiến trình Native hiện có:**
   - `GenieXVlmService` / `GenieXVlmClient` (`com.example.vlm.*`) giữ nguyên giao thức IPC (`Messenger` / `Bundle`) với `:geniex` process.
   - `EngineOrchestrator` / `LocalDreamHttpBackendEngine` (`com.example.engine.*`) giữ nguyên cơ chế khởi chạy `libstable_diffusion_core.so` và `libdit_engine.so` trên cổng cục bộ `127.0.0.1:8081`.

---

## 2. Danh sách Tệp Native & Khóa Ký Cần Khôi Phục Trên Máy Mac
Trước khi biên dịch APK hoàn chỉnh để cài lên thiết bị Snapdragon thật, hãy khôi phục các thành phần đã được tách ra khi tạo gói Handoff (`BASELINE/sha256_removed_heavy_assets.json`):

1. **Khóa ký ứng dụng (bắt buộc để cài đè không mất dữ liệu Room):**
   - `MyAI_Test_Separate_Build/debug.keystore`
   - `MyAI_Test_Separate_Build/debug.keystore.base64` (nếu dùng script CI cục bộ)
2. **Thư viện Native JNI (`arm64-v8a`):**
   - `MyAI_Test_Separate_Build/app/src/main/jniLibs/arm64-v8a/libstable_diffusion_core.so`
   - `MyAI_Test_Separate_Build/app/src/main/jniLibs/arm64-v8a/libdit_engine.so`
   - `MyAI_Test_Separate_Build/app/src/main/jniLibs/arm64-v8a/libgeniex.so` (và các thư viện phụ trợ `libomp.so`, `libMNN*.so`, `libQnn*.so` theo manifest gốc)
3. **Tài nguyên QNN / HTP (`assets/qnnlibs/`):**
   - Khôi phục toàn bộ thư mục `MyAI_Test_Separate_Build/app/src/main/assets/qnnlibs/` từ bản sao lưu gốc trên máy Mac.

---

## 3. Các Bước Kiểm Tra & Ghép Mã Nguồn Trên Máy Mac

### Bước 1: Kiểm tra đối chiếu mã nguồn (`compare_source.py`)
Chạy công cụ kiểm tra đi kèm trong gói Handoff để xác nhận không có tệp gốc nào bị xóa và xem danh sách các tệp Kotlin đã nâng cấp:
```bash
python3 TOOLS/compare_source.py .
```
Kết quả kỳ vọng:
- `"deleted_or_missing": []`
- `"changed"`: 19 tệp Kotlin trong `app/src/main/java/com/example/`
- `"added"`: 6 tệp Kotlin tính năng mới + 4 tệp kiểm thử JUnit/Robolectric trong `app/src/test/java/com/example/`

### Bước 2: Khôi phục Native Assets & `debug.keystore`
Sao chép `jniLibs/`, `assets/qnnlibs/`, và `debug.keystore` từ kho lưu trữ gốc trên Mac vào lại `MyAI_Test_Separate_Build/`, sau đó đối chiếu mã băm SHA-256 với `BASELINE/sha256_removed_heavy_assets.json`.

### Bước 3: Biên dịch và Cài đặt lên Thiết bị Thực tế
```bash
cd MyAI_Test_Separate_Build
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Bước 4: Thực hiện 6 Bài Kiểm Thử Thiết Bị (`D01–D06`)
Sau khi cài đặt APK lên thiết bị vật lý Snapdragon (SM8750 / SM8850):
1. Mở **Cài đặt > Qwen3-VL-4B-Instruct** để xác nhận trạng thái VLM (`READY`) và chạy thử nghiệm phân tích 1–3 ảnh tham chiếu (`D03`).
2. Mở **Model Manager**, xác nhận các model đã tải trên đĩa hiển thị chính xác trong `InstalledModelPicker` trên màn hình Chat (`M01–M03`).
3. Chọn **Z-Image Turbo**, tạo ảnh mới và thử tính năng **Precision Overlay** với vùng bảo toàn logo + mã số `"585389"` (`D01`, `E03`, `E04`).
4. Chọn **FLUX.2 Klein 4B**, thử nghiệm chỉnh sửa ảnh tham chiếu và chuyển đổi qua lại với `Z-Image Turbo` để xác nhận tiến trình đơn khay (`D02`, `D04`).
