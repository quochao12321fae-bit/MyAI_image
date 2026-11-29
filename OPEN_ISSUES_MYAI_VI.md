# DANH SÁCH VẤN ĐỀ MỞ & GIỚI HẠN KỸ THUẬT (`OPEN_ISSUES_MYAI_VI.md`)

**Ngày cập nhật:** 2026-10-30  
**Dự án:** `MyAI_Test_Separate_Build` (`com.aistudio.myai.npuxqk`)

---

## 1. Các Hạng Mục Cần Xác Minh Trên Thiết Bị Vật Lý (`D01–D06`)
Do môi trường đám mây không có thiết bị vật lý Qualcomm Snapdragon (Hexagon NPU SM8650/SM8750/SM8850) và các thư viện `.so` (`libstable_diffusion_core.so`, `libdit_engine.so`, `libgeniex.so`, `assets/qnnlibs/`) đã được tách khỏi gói Handoff theo quy định bảo mật:
- **Hiệu năng và thời gian giải phóng bộ nhớ thực tế của `:geniex` (`Qwen3-VL-4B-Instruct`)** khi chuyển sang `Z-Image Turbo` hoặc `FLUX.2 Klein 4B` cần được kiểm tra trực tiếp trên thiết bị thật sau khi ghép lại các tệp `.so` trên máy Mac.
- Nếu tiến trình `:geniex` hoặc tiến trình HTTP backend `127.0.0.1:8081` trên một số bản ROM Android đặc thù phản hồi chậm hơn thời gian chờ khi giải phóng, `VlmExecutionGate` sẽ chủ động chuyển sang trạng thái khóa an toàn `FAILED` (fail-closed) thay vì nạp chồng model gây tràn RAM (OOM). Người dùng có thể nhấn nút **"Đặt lại khay"** ngay trên thanh trạng thái của màn hình Chat để dọn dẹp và đưa khay về `IDLE`.

## 2. Giới Hạn Trung Thực Của Bộ Đánh Giá Chất Lượng (`ImageQualityEvaluator`)
- `ImageQualityEvaluator` kiểm tra xác định (deterministic) các tiêu chí có thể chứng minh bằng thuật toán:
  1. Tính toàn vẹn và khả năng giải mã của tệp PNG/JPEG đầu ra.
  2. Độ phân giải thực tế (`width × height`) so với yêu cầu.
  3. Mã băm SHA-256 của toàn bộ tệp ảnh tham chiếu gốc không bị thay đổi.
  4. Mã băm SHA-256 của các vùng pixel được bảo toàn (`preservedRegions`) khớp 100% với ảnh tham chiếu sau khi ghép qua `PrecisionCompositor`.
  5. Trạng thái áp dụng lớp phủ văn bản/mã số chính xác (`CANVAS_TEXT_OVERLAY`).
- **Giới hạn OCR độc lập:** Khi người dùng **tắt** `Precision Overlay` và để mô hình khuếch tán tự vẽ chữ tự do vào ảnh mà không có bộ OCR độc lập trên thiết bị, `ImageQualityEvaluator` sẽ trả về trạng thái `UNKNOWN` ("Cần kiểm tra thủ công") cho hạng mục chữ thay vì báo `PASS` giả tạo.

## 3. Giới Hạn Của Model Chỉ Hỗ Trợ Text-to-Image (`Z-Image Turbo`)
- Trong kiến trúc `Local Dream` (`libdit_engine.so`), `Z-Image Turbo` (`z_image_turbo`) là mô hình tạo ảnh từ văn bản (`TEXT_TO_IMAGE`), không nhận trực tiếp tensor ảnh đầu vào (`img2img`) ở tầng khuếch tán C++.
- Khi người dùng đính kèm ảnh tham chiếu lúc đang chọn `Z-Image Turbo`, ứng dụng hiển thị thông báo rõ ràng trong bước duyệt (`PromptPreflightReviewDialog`) và cung cấp hai hướng xử lý trung thực:
  1. Dùng `Qwen3-VL-4B-Instruct` trích xuất mô tả bố cục (`VisualPlan v1`) để `Z-Image Turbo` vẽ nền/bối cảnh mới, sau đó dùng `PrecisionCompositor` ghép chính xác vùng giữ nguyên (logo, icon, chủ thể) và mã số lên ảnh kết quả.
  2. Hoặc chuyển sang model hỗ trợ `IMAGE_TO_IMAGE` trực tiếp như `FLUX.2 Klein 4B` (`flux2_klein_4b`).
