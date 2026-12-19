# Phát hành

Tài liệu này ghi phiên bản dự kiến/đã nghiệm thu và ghi chú thay đổi. Artifact CI dùng để kiểm thử không đồng nghĩa với bản phát hành công khai. Phạm vi hiện tại không gồm tạo Git tag hoặc GitHub Release.

## v1.0.0 — Proof of concept

Bản POC cho VAD chạy trên thiết bị, ưu tiên tiếng Việt.

- Python reference dùng Silero VAD v5 qua ONNX Runtime, với test vector tổng hợp.
- Có khung thư viện Android (Kotlin) và Swift package cho iOS, cùng hysteresis phát hiện bắt đầu/kết thúc tiếng nói.
- Đầu vào lõi: mono 16 kHz, frame 512 mẫu (32 ms); audio được xử lý trên thiết bị.

**Giới hạn:** Đây là POC, chưa có APK phát hành. Ứng dụng mẫu Android chưa thu âm; build, suy luận trên thiết bị và hiệu năng Android/iOS chưa được xác minh. iOS chưa được build/test trên macOS. Chưa có số đo hiệu năng thiết bị.

## v1.1.0-alpha.1 — Android (ứng viên, chưa phát hành)

Phiên bản SDK cấu hình trong mã là `com.example.vad:vad:1.1.0-alpha.1`; app mẫu cấu hình `versionName = 1.1.0-alpha.1`, `versionCode = 2`. Tọa độ Maven hiện là giá trị ví dụ, cần người dùng duyệt trước khi phân phối. Workflow cấu hình artifact CI `vad-maven` và `vad-sample-debug`; việc khai báo artifact không chứng minh workflow đã chạy đạt. Dùng SemVer khi phát hành, tăng phiên bản theo mức tương thích của API.

### Thay đổi kể từ POC

- SDK Android thu mic foreground, xử lý offline, resample FIR streaming từ 44,1/48 kHz về 16 kHz, phát xác suất và sự kiện theo frame 32 ms.
- Đóng gói model Silero FP32 chuyên biệt 16 kHz, hai thông báo giấy phép MIT và consumer rules bảo vệ JNI vào AAR. ONNX Runtime Android 1.32.0 được khai báo là dependency runtime riêng trong metadata Maven.
- Củng cố vòng đời `start/stop/close`, lỗi có kiểu, phát hiện gián đoạn microphone, xử lý EOF và callback; app mẫu hiển thị trạng thái, đồ thị và thống kê phiên.
- Cấu hình Maven publication cho variant release, CI tạo AAR release và APK debug. Hướng dẫn tích hợp và giấy phép bên thứ ba nằm tại [integration.md](integration.md) và [third-party-licenses.md](third-party-licenses.md).
- Có kiểm thử JVM, instrumentation, parity model và benchmark emulator. Kết quả Python trước đây ghi nhận 32 test đạt, xem [evaluation.md](evaluation.md). Chưa xác minh build/test Android của ứng viên này.

### Checklist alpha (P1)

- [ ] CI Android xanh: build release AAR/debug APK, JVM và instrumentation emulator có test thực chạy; lưu liên kết run và số test.
- [ ] CI reference xanh; parity model gốc/model đóng gói và sự kiện theo vector đạt.
- [ ] Tải artifact AAR, metadata Maven và APK debug từ cùng CI run; kiểm tra nội dung model, notice, consumer rules và dependency runtime.
- [ ] Phản biện độc lập đạt; các phát hiện nghiêm trọng đã được xử lý.
- [ ] APK cài đặt, mở, thu mic, dừng và chạy VAD offline trên ít nhất một máy Android thật.
- [ ] Ghi lại SHA commit, SHA model, phiên bản runtime, đường dẫn CI run, thiết bị/OS và kết quả smoke test.

## v1.1.0 — Mục tiêu phát hành sản phẩm Android (dự kiến)

- [ ] Đạt toàn bộ checklist alpha và các tiêu chí nghiệm thu P2–P4 tại [roadmap.md](roadmap.md).
- [ ] Đánh giá tiếng Việt trên bản thu điện thoại có nhãn thủ công độc lập; ghi Miss/FAR/F1, độ trễ sự kiện và kết quả theo nhóm.
- [ ] Đo CPU, RAM, pin, độ trễ, kích thước và ổn định trên ma trận thiết bị thật với chính bản release.
- [ ] Tích hợp Maven và AAR vào host sạch, kiểm tra offline, R8 và tài nguyên native theo các ABI mục tiêu.
- [ ] Rà nguồn gốc model và giấy phép toàn bộ dependency, chọn giấy phép dự án, xác nhận quyền phân phối và chính sách riêng tư.
- [ ] Chốt package ID, tọa độ Maven, khóa ký APK/AAB, kênh phân phối, hỗ trợ và rollback.
- [ ] Hoàn thành pilot, xử lý lỗi chặn sử dụng, người dùng phê duyệt bản phát hành.

Hiện trạng ứng viên chỉ là cấu hình trong mã và workflow; cần bằng chứng CI thành công, kiểm tra artifact và smoke test thiết bị thật trước khi đổi trạng thái. APK debug dùng để thử nghiệm, không phải APK/AAB phát hành. Phân phối Maven, ký APK/AAB và kênh phát hành cần quyết định riêng sau nghiệm thu; không tạo tag hay GitHub Release trong phạm vi này. iOS có lộ trình riêng tại P5.
