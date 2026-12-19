# Kiến trúc LoRA dùng chung — Qwen Image 2.1 Base / Turbo

## Mục tiêu

Hai checkpoint Qwen Image 2.1 Base và Qwen Image 2.1 Turbo dùng chung một kho tệp adapter vật lý để tránh tải/lưu hai bản giống nhau. Cấu hình bật/tắt và strength vẫn độc lập theo checkpoint.

## Sơ đồ lưu trữ

```text
filesDir/
└── models/
    ├── shared_dit_loras/
    │   └── adapters/                 # Tệp .safetensors dùng chung
    ├── qwen_image_2_1/
    │   └── myai_lora_selection.json  # Cấu hình riêng Base
    └── qwen_image_2_1_turbo/
        └── myai_lora_selection.json  # Cấu hình riêng Turbo
```

- `DitLoraManagerCard` tạo repository với cùng `models/shared_dit_loras/adapters`.
- `DitLoraRepository` đọc/ghi cấu hình tại thư mục model hiện hành.
- `LocalDreamImageSynthesizer` chỉ gửi các adapter được bật cho model đang chạy.
- `PipelineDit` giải quyết tên tệp trong cùng thư mục dùng chung và kiểm tra canonical path trước khi giao cho engine.
- Các tệp LoRA cũ trong `<model>/loras` được sao chép sang kho chung theo cách không phá hủy; cấu hình cũ được chuyển sang vị trí per-model.
- Tải/import mới luôn mặc định OFF; người dùng phải bật rõ ràng sau khi đọc trạng thái tương thích.
- Mayradai Quality là adapter Base; trên Turbo chỉ là EXPERIMENTAL. Mayradai ID chỉ dành cho Turbo và yêu cầu Quality ở strength 1.0.

## Chính sách tương thích

| Trạng thái | Hành vi |
|---|---|
| VERIFIED | Có thể bật theo khai báo tương thích cụ thể |
| EXPERIMENTAL | Có cảnh báo; không được xem là đã kiểm thử thực tế |
| UNKNOWN | Adapter nhập thủ công mặc định tắt; người dùng phải xem cảnh báo trước khi bật |
| INCOMPATIBLE | Không được gửi đến native engine |

Không được suy ra tương thích chỉ từ phần mở rộng .safetensors. Import/download kiểm tra header, tensor descriptors, shape, offsets, cặp down/up và chuẩn hóa tên tensor PEFT khi cần. Các adapter đang bật được kiểm tra lại trước mỗi request.

## Quy tắc tổ hợp đã mã hóa

- Chỉ bật một biến thể FUSAL trong cùng một lần tạo ảnh.
- ChatRLabs Omni Base cần đủ adapter Omni và adapter companion 8-step; runtime fuse/scheduler riêng vẫn chưa được triển khai nên không quảng bá cấu hình này là hỗ trợ hoàn chỉnh.
- Mayradai ID yêu cầu Quality companion và Quality phải có strength 1.0; ID dùng strength riêng.
- Mayradai Quality được đánh dấu EXPERIMENTAL trên Turbo vì adapter được huấn luyện trên Base và tác giả chưa xác minh inference Turbo.
- Xóa adapter khỏi một model chỉ xóa cấu hình model đó. Payload vật lý được giữ nếu cấu hình model còn lại vẫn tham chiếu.

## Build và xác minh

Workflow `.github/workflows/build.yml` chạy build native + APK khi có push vào nhánh `feature/qwen21-turbo-lora-validation`. Chỉ xác nhận triển khai hoàn tất sau khi:
1. Native core và `libdit_engine.so` build thành công.
2. `assembleDebug` thành công.
3. Unit tests cho kho chung và migration pass.
4. Trên thiết bị Snapdragon, kiểm thử Base/Turbo lần lượt với LoRA đúng checkpoint, strength, bật/tắt và thử adapter không tương thích.

Không có mã giả lập kết quả tạo ảnh. Build thành công không đồng nghĩa đã đo chất lượng LoRA trên thiết bị thật.
