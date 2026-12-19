# Gói Swift VAD

Chạy các lệnh sau từ thư mục này trên macOS có Xcode và Swift 5.9 trở lên.

```sh
sh prepare-test-resources.sh
swift test
```

Test đọc model và các cặp WAV/JSON đã đóng gói trong bundle; thiếu tài nguyên sẽ báo lỗi. Test đối chiếu xác suất với sai khác dưới 1e-3 và sự kiện theo frame. CI chạy test macOS, test iOS simulator và build iOS device không ký.

## API

`SileroVad.process(frame:)` yêu cầu đúng 512 mẫu float hữu hạn trong [-1, 1]. `VadEventDetector` có các tham số mặc định 0.5, 0.35, 3 và 10, có thể tùy chỉnh khi khởi tạo. Cả khởi tạo và `feed(_:)` của detector đều dùng `throws` để báo cấu hình hoặc xác suất không hợp lệ.

```swift
let vad = try SileroVad(modelPath: modelPath)
var detector = try VadEventDetector(startThreshold: 0.5, endThreshold: 0.35)
let probability = try vad.process(frame: frame)
let event = try detector.feed(probability)
```

Mỗi instance `SileroVad` đại diện cho một luồng audio và cần được sử dụng tuần tự. Gọi `reset()` cho model và detector khi bắt đầu luồng mới. Detector phát sự kiện sau khi đạt đủ số frame liên tiếp. Padding và timestamp sự kiện chưa được triển khai.

## Trạng thái kiểm thử

Windows không thể build hoặc chạy test gói này với binary ONNX Runtime của Apple. Build trên macOS, kết quả suy luận Swift, độ khớp test vector và chạy trên thiết bị iOS vẫn cần được xác nhận.
