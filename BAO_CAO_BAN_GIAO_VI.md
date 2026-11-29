# Báo cáo bàn giao My AI — 27/10/2026

## Những gì đã được thêm hoặc sửa trong bản ZIP này

1. **Khôi phục Gradle Wrapper** lấy trực tiếp từ archive `local-dream-master.zip` (gồm `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`). Không lấy JAR từ đường dẫn không xác minh.
2. **Mac native build**: `scripts/01_kiem_tra_macbook.sh`, `02_build_cpp_macbook.sh`, `03_build_apk_macbook.sh`. Các script hướng về clone đầy đủ `local-dream-full` của bạn, thực hiện `git submodule sync/update --recursive`, biên dịch core từ đúng Git revision, copy `libstable_diffusion_core.so` vào `jniLibs/arm64-v8a` và QNN/Hexagon libraries vào `assets/qnnlibs`.
3. **Tương thích macOS**: dùng overlay tạm thời của My AI cho `CMakeLists.txt` / `CMakePresets.json` để không bị hardcode NDK `/data/android-ndk-r28` và host Linux; tự khôi phục config của clone gốc khi script thoát.
4. **Android runtime**: thêm `LocalDreamRuntimeInstaller.kt`, gọi từ `LocalDreamImageSynthesizer.kt` trước khi tạo process, sao chép các DSP skels / QNN libs đúng mô hình assets → filesDir/runtime_libs. Bổ sung `DSP_LIBRARY_PATH`, hỗ trợ `--qnn_lib_dir` cho DiT, và `--lowram` SDXL.
5. **Startup Compose**: `StartupViewModel.kt` kiểm tra thực tế DataStore, Room và thư mục models (không bơm timer); `MyAiSplashScreen.kt` sử dụng ảnh nền sạch và thanh kim loại/ánh vàng động theo StateFlow. `MainActivity` chỉ vào UI chính khi kiểm tra bắt buộc đã hoàn tất, lỗi có nút thử lại.
6. **Gradle build**: compileSdk 36, ABI arm64-v8a, minSdk 28; script sẽ tạo `debug.keystore` nếu chưa có và dùng khóa đó cho những bản debug sau.
7. **Giấy phép**: kèm license Local Dream gốc; không kèm SDK/firmware độc quyền Qualcomm và không tự tạo binary giả.

## Những việc CHƯA hoàn thành hoặc chưa được xác minh

- ZIP chưa chứa submodule sources vì snapshot GitHub không mang các pinned submodule commit refs. Script tự lấy theo **git clone đầy đủ trên MacBook**. Nếu clone chưa tải xong, phải hoàn tất trước.
- Chưa chứa `libstable_diffusion_core.so`, `libdit_engine.so`, QNN/Hexagon skels; chúng chỉ xuất hiện sau biên dịch native.
- DiT (Z-Image, Klein, Qwen, Krea...) chỉ build được khi có **Hexagon SDK** đúng version và `BUILD_DIT=1`. Không thể xác minh tính tương thích NPU/SoC nếu thiếu SDK và test máy thật.
- Lớp Kotlin native runner My AI đã được ghép với runtime asset installer, **nhưng chưa thay thế toàn bộ BackendService/ForegroundService** của Local Dream. Cần tích hợp vòng đời foreground và cơ chế hủy/đổi model sau khi có APK tạo ảnh thử nghiệm; bản này không được coi là parity chức năng hoàn toàn.
- Đã kiểm tra bash syntax, XML syntax và ZIP integrity. **Chưa chạy Gradle/Kotlin compilation hoặc native C++ compilation trong môi trường ChatGPT**; không có Android NDK/QNN phù hợp tại đây. Khi build trên Mac, lỗi CMake/Gradle có thể lộ ra và cần chỉnh theo log thực.
- Không có APK được tạo sẵn. Mục tiêu tiếp theo là APK debug trên MacBook; phải test tạo ảnh trên Snapdragon 8 Elite Gen 5.

## Hướng dẫn mở đầu

Đọc `BUILD_MACBOOK_VI.md` và chạy `scripts/01_kiem_tra_macbook.sh`. Khi có kết quả lỗi hoặc thành công, tiếp tục `02_build_cpp_macbook.sh`, rồi `03_build_apk_macbook.sh`. Không được tuyên bố tính năng tạo ảnh hoàn thiện chỉ vì màn hình preview hoạt động.
