# My AI: xử lý lỗi cấu hình QNN 2.51 khi biên dịch trên MacBook

## Lỗi đã xác định trong log

CMake không tìm thấy hai file DSP phụ thuộc:

- `lib/hexagon-v81/unsigned/libQnnHtpV81.so`
- `lib/hexagon-v85/unsigned/libQnnHtpV85.so`

SDK có các Stub/Skel tương ứng (nếu cấu trúc SDK khớp log). `CMakeLists.txt` cũ bắt buộc sao chép ba file cho **mọi** kiến trúc, do đó dừng configure. Patch **không** tạo file `.so` giả. Patch kiểm tra bắt buộc Stub/Skel rồi chỉ thêm thư viện companion khi SDK thực sự có.

## Với thư mục dự án đã giải nén trên MacBook

Tải `fix_qnn_cmake.sh` về Downloads. Sau đó chạy:

```bash
bash "$HOME/Downloads/fix_qnn_cmake.sh"
cd "$HOME/Downloads/MyAI_Ready_For_MacBuild"
source "$HOME/MyAI-LocalDream/env.sh"
MYAI_BUILD_JOBS=4 bash scripts/02_build_cpp_macbook.sh
```

Không chạy `scripts/03_build_apk_macbook.sh` nếu build C++ chưa hoàn thành.

## Nếu muốn giải nén dự án mới

`MyAI_Ready_For_MacBuild_QNN_Fix.zip` đã chứa sẵn bản vá. Để không ghi đè dữ liệu ngoài ý muốn, giải nén ở một nơi mới hoặc đổi tên thư mục cũ rồi đổi lại đường dẫn theo hướng dẫn. Không cần thay đổi clone Local Dream. Script build tạm sao chép CMake đã sửa sang Git repo và tự khôi phục CMake gốc khi thoát.

## Nếu còn lỗi

Chụp log từ `CMake Error` hoặc `[FAILED]` đầu tiên. Các dòng `MNN QNN: OFF`, `pthread ... not found` khi cuối cùng có `Found Threads: TRUE`, và CMake Warning/CMP0175 không phải nguyên nhân lỗi ở lần cấu hình này.

**Chưa kiểm tra build APK thành công**: chỉ mới xác định lỗi từ log bạn gửi, chuẩn bị patch chính xác theo nguồn và kiểm tra cú pháp tại đây; cần thực thi trên MacBook để xác minh.
