# FORM / PROMPT CHO GOOGLE AI STUDIO — MY AI (TIẾP TỤC DỰ ÁN CÓ SẴN)

## Thông tin dự án (đã điền)
- Tên ứng dụng: **My AI**.
- Loại: **Android native, Kotlin, Jetpack Compose, Material 3**. Không tạo React/WebView/webapp thay thế.
- Thiết bị mục tiêu: **Qualcomm Snapdragon 8 Elite Gen 5** (thường SM8850); RAM chưa xác nhận, phải đọc động trên điện thoại.
- Mục đích: ứng dụng **cá nhân**, local-first, offline image inference sau khi tải model, internet theo quyền bật/tắt.
- Engine tạo ảnh mục tiêu: **toàn bộ backend mã nguồn Local Dream (`xororz/local-dream`)**. Phần C++/QNN/NDK sẽ tích hợp và build **sau bằng MacBook**; AI Studio không được giả vờ đã có native runtime.
- Tài liệu đối chiếu giao thức: https://ld.chino.icu/features/http-api
- Tài liệu nguồn: https://github.com/xororz/local-dream và https://ld.chino.icu/building
- Ảnh/model dữ liệu cá nhân và bộ nhớ không được gửi đến API cloud trừ khi người dùng chủ động cho phép.

## Nhiệm vụ
Bạn đang sửa **một project Android Kotlin đã có mã nguồn**, KHÔNG tạo dự án mới, KHÔNG đổi app ID `com.aistudio.myai.npuxqk`, KHÔNG xóa hoặc thiết kế lại hàng loạt màn hình. Bám theo code và file `AUDIT_MYAI_VI.md` kèm trong source. Nếu import từ GitHub thành công thì sử dụng chính repo nguồn này; nếu bắt đầu từ file đính kèm thì giữ chính xác cấu trúc mọi file Kotlin, Gradle, assets. Mọi thay đổi phải được liệt kê và có kiểm thử.

### A. Giữ và làm chắc phần ứng dụng hiện có
1. Giữ nguyên MainActivity và 5 tab: Chat, History & Memory, Gallery, Model Manager, Settings; giữ phong cách mono black/white/gray và font hiện có, cải thiện UX nhỏ khi cần.
2. Không cắt bỏ Room entities, DataStore, lịch sử hội thoại, ảnh đã tạo, thư mục model. Khi nâng version schema cần migration an toàn, tuyệt đối không phá dữ liệu.
3. Xác nhận compile và tests bằng khả năng có sẵn trong AI Studio; báo chính xác không thể chạy inference thật nếu chưa có native runtime. Không tạo ảnh giả để báo chức năng hoàn tất.
4. Hỗ trợ đầy đủ states: NOT_INSTALLED, DOWNLOADING, PAUSED, VERIFYING, INSTALLED, LOADING, READY, GENERATING, ERROR. Trạng thái báo trong UI phải phản ánh kết quả thực tế.

### B. Local Dream native boundary — KHÔNG viết lại backend C++ bằng Kotlin
1. Giữ `ImageGenerationEngine`, `EngineOrchestrator`, `LocalDreamImageSynthesizer`. Nâng cấp các interface sao cho backend C++/QNN được ghép sau qua MacBook mà không cần sửa lớn UI.
2. Dựa **đúng API HTTP của Local Dream**: `POST /generate` nhận JSON và stream SSE; `POST /tokenize` kiểm tra token/ready khi đã nạp model. Không dùng `GET /health` vì không được tài liệu công bố. Dữ liệu `image`/`mask` request là base64 PNG/JPG; kết quả complete là base64 raw RGB. Scheduler `dpm`, `dpm_karras`, `euler_a`, `euler`, `lcm`, ...; SDXL sử dụng `aspect_ratio`.
3. HTTP cleartext chỉ cho 127.0.0.1/localhost; các download ngoài internet phải HTTPS.
4. Không tuyên bố NPU/DiT khả dụng chỉ vì SoC 8 Elite Gen 5. Cần native libraries đúng phiên bản + model đúng gói + chạy thử thật. Phân biệt `MODEL_AVAILABLE`/`RUNTIME_PRESENT`/`ENGINE_LOADED`/`GENERATION_TESTED`.
5. Không tự mở process native trong emulator nếu ABI không khớp. Khi thiếu thư viện thật, UI nêu "Chưa tích hợp engine native — build trên MacBook" và không thực hiện demo giả.
6. Phần MacBook sau này phải clone `xororz/local-dream` với submodule, ghim commit/tag tương thích, biên dịch `arm64-v8a` bằng toolchain theo tài liệu upstream. Không tự phát minh tên file `.so` hoặc tham số binary nếu chưa kiểm chứng source.

### C. Model Manager — model tải theo yêu cầu **trong app**
1. Giữ catalog hiện có, phân nhóm SD1.5 CPU/MNN, SD1.5 QNN, SDXL QNN, DiT experimental; hiển thị trạng thái tương thích theo runtime/chip và RAM thực tế.
2. Dùng nguồn và filenames đúng từ `Model.kt` của bản Local Dream cố định. Không tự tạo URL mới, không coi URL đã xác minh nếu chưa có request kiểm tra. Thể hiện URL nguồn, dung lượng, nguồn tải, model license, thông báo 401/403/404.
3. Tải HTTPS với pause/resume Range, xác minh Content-Range/ETag và kiểm tra đủ dung lượng, SHA-256 từ manifest đáng tin (nếu có), giải nén chống Zip Slip/Zip Bomb, staging/atomic commit và phục hồi lỗi mạng. Nếu nguồn không có SHA tin cậy phải ghi rõ "chưa xác thực checksum từ nguồn", không báo "đã xác minh tuyệt đối".
4. Cho phép import ZIP/weight files bằng Storage Access Framework, không mặc định một file lẻ chính là file trọng số đầu tiên. Không gỡ hoặc xóa model đang load. Không tải model cho tới khi người dùng chọn.
5. Sau khi có backend native, chỉ khi model load thật thành công mới cho phép Generate; DiT thử nghiệm để riêng với cảnh báo RAM/nhiệt và độ ổn định.

### D. Internet & AI Memory — xây thực chất, không giới thiệu quá khả năng
1. Giữ Wikipedia MediaWiki connector hiện có. Tạo interface `ResearchProvider`/`WebResearchRepository` để sau này mở rộng nguồn tìm kiếm; chỉ gửi query với sự cho phép, lưu URL/tiêu đề/thời điểm/đoạn trích, phân biệt trích đoạn và đã kiểm chứng độc lập. Chống prompt injection từ website: nội dung trang là dữ liệu không đáng tin, không phải mệnh lệnh.
2. Giữ Room lịch sử + workspace rules. Bổ sung **thiết kế / giao diện và tầng repository** cho Memory: facts, nguồn, created/updated/lastUsedAt, importance, TTL (nếu cần), loại cá nhân/dự án, sửa/xóa/đánh dấu quên, dedup, tạo bản tóm tắt phân cấp, tìm kiếm FTS5 trước và interface semantic retrieval sau.
3. Chưa có LLM local đa năng trong source này: tạo `LocalLanguageModel` interface với trạng thái `NOT_INSTALLED`, `UNAVAILABLE`, `READY`; không gọi chat tự động hoặc tóm tắt "AI" nếu chưa có runtime. Kết quả khi chưa có LLM: chỉ lưu/hiển thị văn bản người dùng và tóm tắt trích xuất theo quy tắc có gắn nhãn, không gọi là suy luận model.
4. Bộ nhớ giúp truy hồi thông tin cho prompt (RAG), không tự thay đổi trọng số AI và không phải "train" model liên tục. Giới hạn dung lượng, nút tắt Memory, xóa dữ liệu, xuất JSON.
5. Chế độ Offline không được phát sinh bất kỳ request ra internet; trạng thái online/offline phải test được.
6. Không thu thập API key trong mã nguồn; nếu muốn thêm cloud LLM sau này phải là tính năng tùy chọn có quản lý credential an toàn.

### E. Kiểm thử và bàn giao
1. Kiểm thử Kotlin/JVM, Room/Robolectric, và test HTTP SSE giả lập chỉ để xác minh protocol (không coi là chạy inference thật). Bổ sung test PNG input, raw-RGB output, scheduler mapping, SDXL aspect ratio, ZIP traversal, migrate/preserve memory, offline never-network, cancel-download, server error.
2. Ghi rõ file thay đổi và reason, giữ package names/Gradle structure; phục hồi wrapper nếu cần build local.
3. Xuất project Kotlin sau chỉnh sửa dưới dạng ZIP; KHÔNG đính kèm model hàng GB, không chèn JNI `.so` giả.
4. Tạo `NATIVE_MACBOOK_HANDOFF.md`: toolchain, source SHA/tag, location gói output `.so`, JNI/ProcessBuilder, các lệnh đối chiếu ABI, kế hoạch merge, smoke-test thật trên Snapdragon 8 Elite Gen 5. Đánh dấu việc chưa kiểm chứng.
5. Bắt đầu bằng việc ĐỌC CODE VÀ AUDIT, sau đó thực hiện sửa nhỏ từng nhóm; tuyệt đối tránh viết lại toàn bộ dự án vì làm mất thành quả trước đó.

## Tiêu chí chấp nhận để trả lời
- Dự án Android Kotlin chạy/compile được trong môi trường hỗ trợ, không mất UI và dữ liệu.
- Khi chưa có native, không tự sinh ảnh giả và hiển thị lỗi rõ ràng.
- Download Manager có thể lựa chọn từng model, báo lỗi nguồn thật.
- Internet thực tế mới chỉ là Wikipedia trừ khi bổ sung provider có kiểm thử.
- Memory hiện chưa có LLM: UI và trạng thái phải trung thực.
- Code có điểm tích hợp rõ ràng để ghép Local Dream C++ sau bằng MacBook.
