# Kiểm tra mã nguồn My AI — 27/10/2026

## 1. Phạm vi
Nguồn: ZIP My AI do người dùng cung cấp. Tài liệu đối chiếu:
- https://github.com/xororz/local-dream
- https://ld.chino.icu/features/http-api
- https://ld.chino.icu/building
- https://ld.chino.icu/models/
- https://ai.google.dev/gemini-api/docs/aistudio-android

**Mức xác nhận:** đã kiểm tra tĩnh các tệp Kotlin, Gradle, Manifest, resources và unit tests. **Chưa biên dịch APK, chưa chạy Robolectric, chưa kiểm thử trên Snapdragon** vì môi trường hiện tại không có Android SDK/Gradle wrapper/native QNN. Không coi những nhận xét trong README cũ là bằng chứng model đã chạy được.

## 2. Cấu trúc tồn tại
- Compose UI: MainActivity, Chat, Gallery, History & Memory, Model Manager, Settings.
- Room: conversations, chat_messages, generated_images, installed_models, workspace_context_rules, research_records.
- Runtime Kotlin: EngineOrchestrator, LocalDreamImageSynthesizer, Engine adapter classes.
- Internet: yêu cầu Wikipedia MediaWiki API; không phải công cụ tìm kiếm web tổng quát.
- Model manager: URL catalog, tải HTTPS, resume, nhập ZIP, giải nén, kiểm tra tên file/manifest.

## 3. Các điểm đã hiệu chỉnh trong bản sao
1. `LocalDreamImageSynthesizer.kt`: không dùng `GET /health` (không có trong API công khai); thay bằng `POST /tokenize` để kiểm tra backend có model đang chạy. Đây vẫn không xác minh được **model cụ thể** của một server bên ngoài.
2. `LocalDreamImageSynthesizer.kt`: payload `image` và `mask` phải là base64 PNG/JPEG, không phải byte RGB thô. Đổi sang PNG và cập nhật test mô phỏng.
3. `LocalDreamImageSynthesizer.kt`: sửa scheduler thành `dpm`, `dpm_karras`, `euler_a`, `lcm`...; đổi `show_stride` thành `show_diffusion_stride`.
4. `LocalDreamImageSynthesizer.kt`: thêm `aspect_ratio` với SDXL; SDXL không lấy tỉ lệ từ `width/height` đơn thuần.
5. `LocalDreamImageSynthesizer.kt`: mở cửa sổ chờ native model load tới ~120 giây (chưa đo thực tế). Giới hạn hợp lệ kích thước/channel cho ảnh RGB output.
6. `AndroidManifest.xml`, `res/xml/network_security_config.xml`: chỉ cho phép cleartext HTTP ở `127.0.0.1`/`localhost`, giữ đường truyền ra internet qua HTTPS. Tắt Android auto-backup mặc định để tránh sao lưu ảnh/model/bộ nhớ riêng tư không chủ đích.
7. `ModelDownloadManager.kt`: chặn Zip Slip bằng đường dẫn canonical có ranh giới thư mục; giới hạn tên tệp đích gói nhiều file; bỏ SHA-256 placeholder không hợp lệ cho file lớn.
8. `MyAiDatabase.kt`: bỏ fallback destructive migration vì rủi ro xóa toàn bộ lịch sử/memory sau khi nâng cấp schema; cần viết migration thực khi thay schema.
9. `InternetResearchService.kt`: không tự gọi trích đoạn Wikipedia là đã xác minh chéo độc lập.
10. Loại bỏ tên phiên bản QNN `2.51.0` mang tính khẳng định trong status/adapter, vì chưa ghép native; tài liệu build hiện hướng dẫn QNN SDK 2.39. Xác nhận lại theo commit backend chọn trên MacBook.

## 4. Những vấn đề **chưa hoàn thành** và phải xử lý trong AI Studio/MacBook
**P0 (chặn phát hành chức năng tạo ảnh thật):**
- ZIP **không có** `app/src/main/cpp`, `CMakeLists.txt`, submodules, `libstable_diffusion_core.so`, `libdit_engine.so` hoặc các thư viện QNN/MNN liên quan. Phải build từ `xororz/local-dream` và tích hợp gói native tại MacBook.
- Chế độ server HTTP localhost chỉ hoạt động nếu app đã thực sự nạp model; trùng port với app Local Dream đang chạy có thể làm nhầm danh tính model. Khi ghép native, quản lý vòng đời bằng chính backend của **My AI**, xác minh process session và package type.
- Kiểm tra model download end-to-end theo **phiên bản mã nguồn Local Dream đã ghim**. URL có thể đổi/404/401/403; các gói DiT gồm nhiều tệp và không thể coi download thành công nếu chỉ kiểm tra độ dài vài KB.
- Nhận diện khả năng NPU mới dựa phần nào trên SoC/tên file. Phải xác minh bằng khả năng **nạp context thực và chạy smoke-test**; nhãn "hỗ trợ NPU" chưa phải bằng chứng.
- Không coi các bước test mô phỏng SSE bằng fake HTTP server là test suy luận NPU thật.

**P1 (để AI Studio nâng cấp):**
- Ứng dụng chưa có LLM hội thoại local (llama.cpp/MLC/JNI riêng). `llm.gguf` trong gói **DiT tạo ảnh** không tương đương runtime chatbot chung.
- "Bộ nhớ học hỏi" hiện là Room lưu lịch sử/quy tắc/research; chưa có trích xuất fact tự động, embeddings/FTS, tìm kiếm ngữ nghĩa, tóm tắt phân cấp, lịch sử cập nhật, hay cơ chế kiểm soát đồng ý lưu.
- InternetResearchService mới tìm Wikipedia Việt/Anh: chưa phải web search rộng, không thể xác minh mọi tin tức hoặc nội dung trang web bất kỳ.
- `MULTI_REFERENCE` có trong catalog/UI nhưng HTTP client hiện chỉ lấy `referenceImagePaths.first()`. Không được tuyên bố hỗ trợ đa ảnh thực khi chưa có API/model tương ứng.
- Các chế độ style/background/detail... có thể đang dùng cùng img2img/inpaint, không tương đương mô hình editing chuyên biệt nếu backend không hỗ trợ.
- Model Downloader: cần xác minh `Content-Range` + ETag khi resume, giới hạn dung lượng giải nén, xử lý ngắt mạng/retry/giữ foreground service, xác minh checksum **từ nguồn đáng tin**. Hiện `model_manifest.json` tự sinh sau tải không phải bằng chứng khớp checksum của server.
- Khoảng 96 mục ZIP nhưng **thiếu `gradlew`, `gradlew.bat`, `gradle-wrapper.jar`**; Gradle wrapper cần phục hồi trong IDE/CI, không được giả bộ đã build bằng `./gradlew`.
- Repo hiện được kiểm tra tĩnh, Gradle dependencies/Android API chưa được xác minh bằng build. Dự án đã có test tự động nhưng chưa được chạy ở môi trường này.

## 5. Kế hoạch chấp nhận
**Giai đoạn AI Studio:** dự án Kotlin Android build được, UI không mất, source URL rõ nguồn, Memory rõ chưa có LLM, hoạt động online được cho Wikipedia, lỗi backend thiếu native được hiển thị trung thực, unit test pass, xuất mã nguồn.

**Giai đoạn MacBook:** clone local-dream --recursive (ghim commit), cấu hình NDK/QNN/Rust, build đúng ABI arm64-v8a, đưa native `.so` và dependency vào dự án My AI, khởi chạy process tự quản, test tạo 1 ảnh SD1.5 và 1 ảnh SDXL ngay trên Snapdragon 8 Elite Gen 5, kiểm tra nhiệt/RAM và quá trình dừng/hủy/đổi model.

**Giai đoạn trí nhớ AI:** chọn LLM local riêng khi biết RAM điện thoại; xác định chính sách lưu, trích ý, chống nội dung web giả mạo, kiểm tra nguồn và truy hồi có trích dẫn; AI "học" bằng memory/RAG **không phải tự động fine-tune trọng số**.
