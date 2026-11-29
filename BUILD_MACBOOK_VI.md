# My AI — MacBook build C++ + APK (27/10/2026)

## Đã bổ sung vào ZIP

- Gradle Wrapper chính thức từ ZIP Local Dream (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`). Giữ `gradle-9.3.1` của My AI.
- `LocalDreamRuntimeInstaller.kt`: giải nén các `.so` QNN/DiT trong APK assets ra runtime nội bộ khi cần, báo lỗi rõ ràng nếu thiếu; không mô phỏng native runtime.
- Nối `Context` từ `MyAiViewModel` → `EngineOrchestrator` → `LocalDreamImageSynthesizer` để giải nén runtime trước khi `ProcessBuilder` khởi chạy.
- Hạn chế native APK chỉ `arm64-v8a`, bật giải nén JNI (`useLegacyPackaging`) để native core có thể chạy như executable.
- Scripts MacBook kiểm tra, build native core từ Local Dream Git đầy đủ, gói assets, build APK, tùy chọn cài qua adb.
- Giữ tài nguyên launcher, splash, quản lý model, Room, AI, giao diện của bản ZIP gốc.

## Vẫn cần bên ngoài ZIP

- Source 11 Git submodules tại đúng commit đã pin trong **Git clone đầy đủ** Local Dream trên MacBook. Snapshot `.zip` không mang submodule commit refs, nên không được tự chọn `master` của từng thư viện. Build scripts sử dụng `git submodule update --init --recursive` từ clone gốc và build trực tiếp ở đó.
- Qualcomm QNN SDK 2.51.0.260929 từ Qualcomm (không phân phối SDK trong ZIP). Phải có 3 tệp notice thực tế ở `QNN_SDK_ROOT`.
- DiT / các model Z-Image, FLUX.2 Klein, Qwen Image, Krea 2 cần `HEXAGON_SDK_ROOT` và `BUILD_DIT=1` để build thêm Hexagon skels; không có Hexagon SDK => chỉ có thể build phần core SD 1.5/SDXL.
- APK không chứa model lớn; tải riêng sau khi cài qua Model Manager và xác minh cấu trúc model theo engine.

## Thao tác trên MacBook

Giải nén `MyAI_Ready_For_MacBuild.zip`, mở Terminal tại thư mục project (thư mục chứa `gradlew`).

```bash
cd ~/Downloads/MyAI_Ready_For_MacBuild
source "$HOME/MyAI-LocalDream/env.sh"

# Đúng vị trí bạn đã clone theo log; nếu khác, sửa ở đây:
export LOCAL_DREAM_REPO="$HOME/Downloads/MyAI_Mac_CPP_Setup/local-dream-full"
export QNN_SDK_ROOT="$HOME/MyAI-LocalDream/sdk/qairt/2.51.0.260929"
export ANDROID_NDK_ROOT="$HOME/Library/Android/sdk/ndk/28.2.13676358"

bash scripts/01_kiem_tra_macbook.sh
bash scripts/02_build_cpp_macbook.sh
bash scripts/03_build_apk_macbook.sh
```

Nếu clone nằm ở vị trí khác, chạy `find "$HOME" -name .git -path '*local-dream-full*' -print` rồi điều chỉnh `LOCAL_DREAM_REPO`.

Nếu CMake lỗi, **dừng tại log lỗi đầu tiên**. Không xóa source hoặc bỏ module nhằm làm build qua. Lưu ý Local Dream C++ upstream có ít xác minh trên macOS nên có thể cần sửa CMake/patch theo đúng lỗi cụ thể.

### Nếu đã có Hexagon SDK (để build DiT)

```bash
export HEXAGON_SDK_ROOT=/duong/dan/hexagon/sdk
BUILD_DIT=1 bash scripts/02_build_cpp_macbook.sh
bash scripts/03_build_apk_macbook.sh
```

## Build APK / chạy thử

Debug keystore sẽ tự sinh ở `debug.keystore` nếu chưa có. **Hãy giữ file này để cài nâng cấp bản debug tiếp theo.** Không phát tán khóa ký.

APK thành công nằm ở `app/build/outputs/apk/debug/app-debug.apk`.

```bash
bash scripts/03_build_apk_macbook.sh --install
```

Không ký release key trong ZIP; build debug để thử. Muốn cập nhật APK cũ phải có cùng package name **và** signing certificate; nếu khác chữ ký thì cài đặt kiểu upgrade không hoạt động và cần sao lưu dữ liệu trước.

**Các bước vẫn phải kiểm chứng trên thiết bị**: load model SD1.5 NPU, SDXL NPU, model CPU/GPU, các chế độ ảnh, đổi model, dừng process, offline, và DiT nếu build. Hiện chưa có APK và chưa thể xác minh tạo ảnh trên thiết bị từ môi trường này.
