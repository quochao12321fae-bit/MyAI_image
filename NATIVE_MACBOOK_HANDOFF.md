# MacBook — Kế Hoạch Ghép Local Dream Native & Kiểm Định Snapdragon 8 Elite Gen 5 (Handoff Guide)

## 1. Phạm vi & Trạng thái hiện tại
- **Đã hoàn tất trong dự án Kotlin (AI Studio)**:
  - Toàn bộ kiến trúc Android/Kotlin, 5 màn hình Compose monochrome, Model Manager (18 model thực từ Hugging Face `xororz/*`, HTTP Range + ETag/Content-Range verification, Zip Slip & Zip Bomb protection, SAF filename matching, bảo vệ không xóa/ghi đè model đang nạp).
  - Lớp `LocalDreamImageSynthesizer` & `EngineOrchestrator` hỗ trợ **Option A** (tự khởi chạy executable `libstable_diffusion_core.so` trên thiết bị ARM64 thực) và **Option B** (kết nối loopback `http://127.0.0.1:8081` với companion app Local Dream).
  - Checklist 4 bước kiểm định độc lập (`MODEL_AVAILABLE` -> `RUNTIME_PRESENT` -> `ENGINE_LOADED` -> `GENERATION_TESTED`).
  - Lớp `LocalLanguageModel` (`OnDeviceLocalLlmService`) tách biệt rõ text encoder tạo ảnh (`llm.gguf` của DiT) với mô hình ngôn ngữ hội thoại độc lập.
  - Hệ thống Bộ nhớ AI (`MemoryFactEntity`, `ConversationSummaryEntity`, Room `MIGRATION_1_2`, RAG retrieval, deduplication, soft-forget, TTL) và Nghiên cứu Web (`ResearchProvider`, `UntrustedWebContentSanitizer`).
- **Phần chuyển giao sang MacBook (Native C++/QNN Compilation)**:
  - Môi trường cloud AI Studio không chứa bộ mã nguồn C++ upstream `xororz/local-dream` và Qualcomm QNN SDK độc quyền. Do đó, bước biên dịch `.so` phải được thực hiện trên MacBook trước khi đóng gói APK chạy độc lập (Option A) trên **Snapdragon 8 Elite Gen 5 (`SM8750`)**.

---

## 2. Nguồn tài liệu chính thức
- Tài liệu hướng dẫn build Local Dream: `https://ld.chino.icu/building`
- Repository gốc: `https://github.com/xororz/local-dream`

---

## 3. Chuẩn bị môi trường trên MacBook (macOS Apple Silicon / Intel)

1. **Cài đặt Android SDK, NDK, CMake, Ninja và Rust**:
   ```bash
   brew install cmake ninja
   curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh
   ```
   Trong **Android Studio -> SDK Manager -> SDK Tools**, cài đặt:
   - **NDK (Side by side)** (khuyến nghị NDK `27.x` theo cấu hình `local-dream`)
   - **CMake** (`3.22.1+` hoặc `3.30+`)

2. **Cấu hình Rust toolchain cho `tokenizers-cpp`**:
   ```bash
   rustup default 1.84.0
   rustup target add aarch64-linux-android
   ```

3. **Tải Qualcomm AI Engine Direct (QNN) SDK**:
   - Tải QNN SDK phiên bản **2.39** (`v2.39.0.250926` hoặc bản khớp với commit `local-dream` đã chọn) từ Qualcomm Package Manager / Qualcomm Developer Network.
   - Giải nén vào thư mục trên Mac, ví dụ: `/Users/<username>/qairt/2.39.0.250926`.

---

## 4. Clone và biên dịch `xororz/local-dream`

1. **Clone đệ quy toàn bộ submodules (`MNN`, `tokenizers-cpp`, `cpp-httplib`, ...)**:
   ```bash
   git clone --recursive https://github.com/xororz/local-dream.git
   cd local-dream
   git rev-parse HEAD > ../LOCAL_DREAM_PINNED_COMMIT.txt
   ```

2. **Cập nhật đường dẫn NDK và QNN SDK**:
   Mở `app/src/main/cpp/CMakeLists.txt` và `app/src/main/cpp/CMakePresets.json`:
   - Thay thế đường dẫn QNN SDK mặc định bằng đường dẫn thực tế trên Mac (`/Users/<username>/qairt/2.39.0.250926`).
   - Kiểm tra biến môi trường `ANDROID_NDK_HOME` hoặc đường dẫn NDK trong `build.sh`.

3. **Chạy script build trên macOS**:
   ```bash
   cd app/src/main/cpp
   sed -i '' '2s/$/ -DCMAKE_POLICY_VERSION_MINIMUM=3.5/' build.sh
   bash ./build.sh
   ```

---

## 5. Kiểm tra & Xác minh các file `.so` sau khi build

Sau khi `build.sh` hoàn tất, kiểm tra thư mục output (thường nằm trong `build/android-arm64-v8a` hoặc `app/src/main/jniLibs/arm64-v8a`):

```bash
file libstable_diffusion_core.so
llvm-readelf -d libstable_diffusion_core.so | grep NEEDED
```

Đảm bảo:
- Kiến trúc là **`ELF 64-bit LSB pie executable, ARM aarch64`** (hoặc shared object có `main()` entry point đối với `libstable_diffusion_core.so`).
- Đầy đủ các thư viện đi kèm trong `app/src/main/jniLibs/arm64-v8a/`:
  - `libstable_diffusion_core.so` (Local Dream HTTP/SSE server binary cho SD1.5 / SDXL)
  - `libdit_engine.so` (JNI/native engine cho Flux.2 Klein 4B / Z-Image / Qwen-Image 2.1 / Krea-2 trên SM8750)
  - `libMNN.so`, `libMNN_Express.so`, `libMNN_OpenCL.so`
  - Các thư viện QNN Runtime (`libQnnHtp.so`, `libQnnSystem.so`, `libQnnHtpV79Stub.so` / `V75` / `V73`, `libQnnHtpPrepare.so`, `libc++_shared.so`)

---

## 6. Ghép vào dự án My AI

1. Copy toàn bộ các file `.so` hợp lệ của ABI `arm64-v8a` vào thư mục của dự án **My AI**:
   ```text
   MyAI/app/src/main/jniLibs/arm64-v8a/
   ```
2. Kiểm tra `app/build.gradle.kts` của **My AI**:
   - Đã bật `packaging { jniLibs { useLegacyPackaging = true } }` để Android giải nén các file `.so` ra `applicationInfo.nativeLibraryDir`, cho phép `ProcessBuilder` thực thi `libstable_diffusion_core.so` trực tiếp.
3. Build bản cài đặt:
   ```bash
   ./gradlew :app:assembleDebug
   ```

---

## 7. Checklist Kiểm Thử Thực Tế trên Snapdragon 8 Elite Gen 5 (`SM8750`)

Khi cài APK lên thiết bị thực dùng chip **Snapdragon 8 Elite Gen 5**:

1. **Kiểm tra 4 bước sẵn sàng trong màn hình Model / Cài đặt**:
   - `[1] Model Available`: Tải hoàn tất 1 model từ Model Manager (ví dụ `AbsoluteReality` NPU hoặc `CyberRealistic XL v10.0`), kiểm tra đủ toàn bộ file trọng số.
   - `[2] Runtime Present`: Ứng dụng nhận diện `ABI arm64-v8a`, `Chipset SM8750 (Tier 5)` và tìm thấy `libstable_diffusion_core.so` trong `nativeLibraryDir`.
   - `[3] Engine Loaded`: Nhấn **Nạp model** -> `LocalDreamImageSynthesizer` khởi chạy `libstable_diffusion_core.so` với `--model`, `--port 18081`, `--backend`, `--type` và nhận phản hồi HTTP `200 OK` từ `POST /tokenize`.
   - `[4] Generation Tested`: Gửi một prompt tạo ảnh trong màn hình **Chat** -> Nhận luồng SSE `progress` theo từng step và sự kiện `complete` chứa buffer raw RGB -> giải mã thành file PNG thực trên đĩa.

2. **Kiểm tra các kịch bản bắt buộc**:
   - [ ] Tạo ảnh Text-to-Image với model **SD 1.5 NPU** (`sd15npu`, hậu tố `_8elite.zip`).
   - [ ] Tạo ảnh Text-to-Image với model **SDXL NPU** (`sdxl`, `CyberRealistic XL v10.0`).
   - [ ] Chỉnh sửa ảnh **Inpaint Mask** (gửi kèm `image` + `mask` định dạng PNG base64).
   - [ ] Kiểm tra cảnh báo thực nghiệm khi chọn nhóm model **DiT (`Flux.2 Klein 4B`, `Z-Image`, `Qwen-Image 2.1`, `Krea-2`)** (~4 GB dung lượng tải, RAM > 8 GB, theo dõi nhiệt độ).
   - [ ] Kiểm tra tạm dừng/tiếp tục tải model (`HTTP 206` + `ETag`/`Content-Range`), chặn xóa model đang nạp trong RAM.
   - [ ] Kiểm tra **Chế độ Ngoại tuyến tuyệt đối (Offline Mode)**: xác nhận bộ đếm truy vấn mạng = `0`.
