# Nhật ký thay đổi

Các phiên bản dùng SemVer. Mỗi mục `## [phiên bản]` là nội dung ghi chú phát hành do workflow Release trích xuất.

## [1.1.0-alpha.1]

Bản alpha Android và Studio Web dành cho thử nghiệm tích hợp VAD on-device, ưu tiên tiếng Việt.

### Thay đổi kể từ v1.0.0

- SDK Kotlin hỗ trợ Android API 24+, thu mic foreground hoặc nhận PCM trực tiếp, phát xác suất và sự kiện nói/im lặng theo frame 32 ms.
- Model Silero FP32 chuyên biệt 16 kHz giảm kích thước từ 2.204.103 xuống 1.250.150 byte. Bổ sung FIR streaming khi hạ mẫu từ 44,1/48 kHz, kiểm SHA-256 model, quản lý vòng đời và lỗi gián đoạn mic.
- App mẫu hiển thị đồ thị xác suất, trạng thái và thống kê phiên. Studio Web xử lý mic và WAV trong trình duyệt, có thể xuất WAV, JSON, SRT và dùng ngoại tuyến sau khi tải tài nguyên.
- SDK đóng gói AAR release, metadata Maven, consumer rules cho R8 và thông báo giấy phép. CI kiểm thử Python, JVM, instrumentation trên API 24/29/35, soak và smoke R8 với AAR Maven.
- Bổ sung CD tạo gói theo phiên bản từ các artifact CI đã kiểm thử, kèm SHA-256 và ghi chú phát hành.

### Tải và tích hợp

- `vad-1.1.0-alpha.1.aar`, `.pom` và `.module` dành cho tích hợp SDK. Khi dùng AAR trực tiếp, host cần khai báo ONNX Runtime Android 1.32.0 theo [hướng dẫn tích hợp](https://github.com/pnthang04/VAD-ondevice/blob/v1.1.0-alpha.1/docs/integration.md).
- `vad-sample-1.1.0-alpha.1-debug.apk` là APK debug universal để cài thử. APK dùng chữ ký debug mặc định của CI; chưa có khóa ký production. Khi cài đè bản thử trước có chứng thư khác, cần gỡ bản cũ trước.
- `SHA256SUMS` chứa checksum các tệp phân phối. Đặt chúng cùng thư mục rồi chạy `sha256sum -c SHA256SUMS` để kiểm tra tính toàn vẹn.

### Giới hạn đã biết

- Trên 20,83 phút audio ViYT-Diar có nhãn công bố, cấu hình mặc định đạt F1 91,32%, Miss 1,60% và FAR 63,12%. Tập chỉ có khoảng 4,44 phút non-speech, các mốc nhãn cần nghe kiểm lại.
- Chưa nghiệm thu trên điện thoại thật và chưa có số đo đầu-cuối, CPU, RAM, pin trên thiết bị mục tiêu. Cần thử quyền mic, thu/dừng và offline trên máy thật. iOS chưa được xác minh build/test trên macOS.
- Phạm vi phân phối là alpha thử nghiệm. Chưa có bản ký production hoặc gói trên registry Maven/npm. Xem [lộ trình nghiệm thu](https://github.com/pnthang04/VAD-ondevice/blob/v1.1.0-alpha.1/docs/roadmap.md).
