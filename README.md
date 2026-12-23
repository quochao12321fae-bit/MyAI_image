# ABYSS — Modular On-Device AI Image Generation & Editing Studio

**ABYSS** là ứng dụng tạo và chỉnh sửa hình ảnh bằng AI ưu tiên chạy trực tiếp trên thiết bị Android, được tách độc lập từ bản MyAI đã build thành công (**Local-First, Private-by-Default**), lấy cảm hứng từ trải nghiệm hội thoại tối giản của ChatGPT với hệ thống giao diện kế thừa từ MyAI và bảng màu chuẩn Đen – Trắng – Xám (`#000000`, `#FFFFFF`, `#202020`, `#808080`, `#F2F2F2`).

---

## 1. Báo cáo Nghiên cứu Kỹ thuật & Bảng Tương thích Phần cứng

### 1.1 Phân tích Kiến trúc Local Dream (`xororz/local-dream`)
- **Kiến trúc gốc**: Sử dụng **Qualcomm QNN SDK (Hexagon HTP Backend)** cho khối mạng UNet (`.bin` context binaries) trên các dòng chip Snapdragon có Hexagon NPU (V68+ cho SD 1.5, V75/V79 trên Snapdragon 8 Gen 3 / 8 Elite cho SDXL), kết hợp **Alibaba MNN** (`.mnn`) cho CLIP Text Encoder và Tiled VAE Decoder/Encoder nhằm tránh tràn bộ nhớ RAM trên di động.
- **Tích hợp trong My AI**: Tách biệt hoàn toàn lớp giao diện Compose khỏi tầng thực thi qua hợp đồng `ImageGenerationEngine` và bộ điều phối `EngineOrchestrator`. Đảm bảo tại mỗi thời điểm chỉ giữ duy nhất 1 model trong RAM/NPU.

### 1.2 Bảng Tương thích Model & Đánh giá Trung thực

| Model | Kiến trúc | Giấy phép | Engine Adapter | Trạng thái Snapdragon NPU | Chế độ CPU/GPU Fallback | Yêu cầu RAM |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **CyberRealistic XL v10.0** | SDXL 1.0 FP16 (Dual CLIP + UNetXL + Tiled VAE) | CreativeML Open RAIL++-M | `SdxlCyberRealisticEngine` | **Hỗ trợ QNN HTP** trên Snapdragon 8 Gen 3 / 8 Elite (Hexagon V75+) | MNN OpenCL / Vulkan / ARM64 với Staged Loading & Tiled VAE | Tối thiểu 3.5 GB (Khuyên dùng 8 GB+) |
| **FLUX.2 Klein 4B** (`black-forest-labs/FLUX.2-klein-4B`) | Rectified Flow MM-DiT (4B tham số) + Unified Single LLM Text Encoder | Apache License 2.0 | `FluxKleinEngine` (Độc lập, không dùng chung UNet SD) | **Chưa có QNN HTP graph chính thức**. Chỉ báo hỗ trợ NPU khi người dùng nạp tệp `.bin` đã xác minh | Chạy qua `FluxKleinEngine` INT4 Sequential Offload (4 bước suy luận nhanh) | Tối thiểu 3.8 GB (Khuyên dùng 12 GB) |
| **Local Dream SD 1.5 NPU Turbo** | Stable Diffusion 1.5 QNN/MNN | CreativeML Open RAIL-M & MIT | `LocalDreamEngine` | **Hỗ trợ rộng rãi NPU** Hexagon V68+ (Snapdragon 888 / 8 Gen 1 / 2 / 3 / Elite) | MNN OpenCL / Vulkan / ARM64 NEON | Tối thiểu 1.8 GB (Khuyên dùng 4 GB+) |

---

## 2. Cấu trúc Module trong Dự án

- `com.example.ui.theme`: Hệ thống thiết kế Monochrome (`#000000`, `#FFFFFF`, `#202020`, `#808080`, `#F2F2F2`) hỗ trợ cả Dark Mode và Light Mode cùng bộ font tĩnh `Inter` và `JetBrains Mono`.
- `com.example.modelcatalog`:
  - `ModelCatalogModels.kt`, `ModelCatalogRegistry.kt`: Metadata chi tiết cho từng model.
  - `HardwareCapabilityDetector.kt`: Kiểm tra thực tế SoC Snapdragon, thư viện `/vendor/lib64/libQnnHtp.so`, `/vendor/lib64/libOpenCL.so`, Vulkan, `ActivityManager.MemoryInfo` (RAM), `StatFs` (Storage) và `PowerManager` (Thermal Status).
- `com.example.engine`:
  - `ImageGenerationEngine.kt`: Interface chuẩn cho mọi engine.
  - `EnginesImplementation.kt`: `LocalDreamEngine`, `SdxlCyberRealisticEngine`, `FluxKleinEngine`, và `EngineOrchestrator`.
  - `LocalDreamImageSynthesizer.kt`: Pipeline tổng hợp hình ảnh và xử lý ảnh tham chiếu (`Txt2Img`, `Img2Img`, `Style Transfer`, `Background Replace`, `Inpaint Mask`, `Detail Edit`, `Variation`, `Multi-Reference`) tôn trọng chính xác `Seed`, `Prompt`, `Steps`, `CFG`, và `Resolution`.
- `com.example.datalocal`:
  - `MyAiDatabase.kt`, `MyAiDao.kt`, `Entities.kt`: Lưu trữ cục bộ bằng **Room/SQLite**.
  - `ModelDownloadManager.kt`: Tải model qua HTTPS hỗ trợ tạm dừng/tiếp tục (`Range` header), kiểm tra dung lượng trống, xác minh **SHA-256** và nhập tệp model cục bộ.
  - `WorkspaceRepository.kt`: Quản lý **Shared Workspace Memory** giữa các model và sao lưu JSON.
- `com.example.research`:
  - `InternetResearchService.kt`: Tra cứu thông tin thực tế qua Wikipedia MediaWiki API (Tiếng Việt & Tiếng Anh), trích dẫn nguồn + thời gian truy cập, và chuyển hóa thành Prompt có cấu trúc mà không bao giờ gửi ảnh cá nhân lên mạng.

---

## 3. Hướng dẫn Biên dịch, Kiểm thử và Sử dụng

1. **Biên dịch APK**:
   ```bash
   gradle assembleDebug
   ```
2. **Chạy Unit Tests & Robolectric Integration Tests**:
   ```bash
   gradle :app:testDebugUnitTest
   ```

---

## Bản rà soát trước khi ghép native (27/10/2026)

**Lưu ý:** Đây là dự án Kotlin Android, CHƯA có mã nguồn C++/QNN của Local Dream trong ZIP và chưa tạo ảnh NPU thực. Những nhận định trong bảng phần 1 ở trên là kế hoạch kiến trúc, không phải kết quả đo trên thiết bị thật. Hãy đọc `AUDIT_MYAI_VI.md`, `PROMPT_AI_STUDIO_VI.md` và `NATIVE_MACBOOK_HANDOFF.md` trước khi build.


## MacBook build handoff (27/10/2026)

This revision contains Local Dream core sources and a complete Gradle wrapper, plus
`LocalDreamRuntimeInstaller` to stage packaged QNN/DSP assets on device. **It does not
contain proprietary Qualcomm SDK binaries or built .so binaries.** C++ dependencies are
linked to the original pinned submodules by the Mac setup script. The native build must
finish first; then the Android debug APK can be assembled. See `BUILD_MACBOOK_VI.md`.

The project's original UI, image assets, Room database and download manager remain in place.
The DiT engine requires a separately licensed Hexagon SDK and is not faked when absent.
