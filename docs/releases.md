# Phát hành

## v1.0.0 — Proof of concept

Bản POC cho VAD chạy trên thiết bị, ưu tiên tiếng Việt.

- Python reference dùng Silero VAD v5 qua ONNX Runtime, với test vector tổng hợp.
- Có khung thư viện Android (Kotlin) và Swift package cho iOS, cùng hysteresis phát hiện bắt đầu/kết thúc tiếng nói.
- Đầu vào lõi: mono 16 kHz, frame 512 mẫu (32 ms); audio được xử lý trên thiết bị.

**Giới hạn:** Đây là POC, chưa có APK phát hành. Ứng dụng mẫu Android chưa thu âm; build, suy luận trên thiết bị và hiệu năng Android/iOS chưa được xác minh. iOS chưa được build/test trên macOS. Chưa có số đo hiệu năng thiết bị.

## v1.1.0 — Checklist phát hành

- [ ] CI Android xanh: build và unit test thành công.
- [ ] CI/reference xanh; test vector dùng chung đạt trên các nền tảng được hỗ trợ.
- [ ] Phản biện độc lập đạt; các phát hiện nghiêm trọng đã được xử lý.
- [ ] Tạo được APK debug từ workflow và lưu artifact phát hành.
- [ ] APK cài đặt, mở và chạy VAD trên máy Android thật.
- [ ] Xác minh luồng thu âm, resample về mono 16 kHz và xử lý frame 512 mẫu.
- [ ] Đánh giá kết quả trên tiếng Việt và ghi rõ thiết bị, dữ liệu, phương pháp.
- [ ] Đo độ trễ, CPU và pin trên thiết bị thật; ghi lại kết quả.
- [ ] Ghi nhận giới hạn còn lại và cập nhật hướng dẫn phát hành.
