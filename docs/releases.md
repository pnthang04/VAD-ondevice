# Phát hành

Tài liệu này ghi phiên bản dự kiến/đã nghiệm thu và quy trình phát hành. Người dùng đã duyệt phát hành công khai alpha trên [GitHub Releases](https://github.com/pnthang04/VAD-ondevice/releases). Ghi chú từng phiên bản nằm trong [CHANGELOG.md](../CHANGELOG.md).

## v1.0.0 — Proof of concept

Bản POC cho VAD chạy trên thiết bị, ưu tiên tiếng Việt.

- Python reference dùng Silero VAD v5 qua ONNX Runtime, với test vector tổng hợp.
- Có khung thư viện Android (Kotlin) và Swift package cho iOS, cùng hysteresis phát hiện bắt đầu/kết thúc tiếng nói.
- Đầu vào lõi: mono 16 kHz, frame 512 mẫu (32 ms); audio được xử lý trên thiết bị.

**Giới hạn:** Đây là POC, chưa có APK phát hành. Ứng dụng mẫu Android chưa thu âm; build, suy luận trên thiết bị và hiệu năng Android/iOS chưa được xác minh. iOS chưa được build/test trên macOS. Chưa có số đo hiệu năng thiết bị.

## Quy trình phát hành

1. Đổi phiên bản ở `android/vad/build.gradle.kts`, `versionName` và tọa độ SDK ở `android/sample/build.gradle.kts`, `versionName` ở `android/notes/build.gradle.kts`, tăng `versionCode` của hai app. Viết ghi chú dưới tiêu đề `## [phiên bản]` trong `CHANGELOG.md`.
2. Gộp vào `main` khi CI xanh, rồi push tag `v<phiên bản>`.
3. Workflow **Release** chờ CI Android của đúng commit, lấy chính các tệp đã kiểm thử, tạo checksum và đăng GitHub Release. Sau đó nó gọi workflow **Web** để thêm phiên bản vào kho Maven trên Pages.
4. Tải tệp về, chạy `sha256sum -c SHA256SUMS`, cài APK và mở thử.

Mỗi bản phát hành gồm AAR, POM, Gradle metadata, APK của app mẫu và app ghi chú cho `arm64-v8a` và `armeabi-v7a`, `LICENSE` và `SHA256SUMS`. Push nhánh `thang/dev/cd` để chạy thử mà không phát hành.

## v1.6.0-alpha.1 — Dấu câu và chữ hoa

Nội dung nằm trong [CHANGELOG.md](../CHANGELOG.md).

## v1.5.0-alpha.1 — Ghi bài giảng, cuộc họp

Nội dung nằm trong [CHANGELOG.md](../CHANGELOG.md).

## v1.4.0-alpha.1 — App ghi chú giọng nói

Nội dung nằm trong [CHANGELOG.md](../CHANGELOG.md).

## v1.3.0-alpha.1 — Tự đo trên máy thật và số liệu với nhận dạng tiếng Việt

Nội dung nằm trong [CHANGELOG.md](../CHANGELOG.md).

## v1.2.0-alpha.1 — Câu nói hoàn chỉnh và ít báo nhầm

Nội dung nằm trong [CHANGELOG.md](../CHANGELOG.md).

## v1.1.0-alpha.1 — Android (phát hành 20/12/2026)

Phiên bản SDK cấu hình trong mã là `io.github.pnthang04.vad:vad:1.1.0-alpha.1`; app mẫu cấu hình `versionName = 1.1.0-alpha.1`, `versionCode = 2`. Dùng SemVer khi phát hành, tăng phiên bản theo mức tương thích của API. CD được cấu hình trong [workflow Release](../.github/workflows/release.yml).

### Thay đổi kể từ POC

- SDK Android thu mic foreground, xử lý offline, resample FIR streaming từ 44,1/48 kHz về 16 kHz, phát xác suất và sự kiện theo frame 32 ms.
- Đóng gói model Silero FP32 chuyên biệt 16 kHz, hai thông báo giấy phép MIT và consumer rules bảo vệ JNI vào AAR. ONNX Runtime Android 1.32.0 được khai báo là dependency runtime riêng trong metadata Maven.
- Củng cố vòng đời `start/stop/close`, lỗi có kiểu, phát hiện gián đoạn microphone, xử lý EOF và callback; app mẫu hiển thị trạng thái, đồ thị và thống kê phiên.
- Cấu hình Maven publication cho variant release, CI tạo AAR release và APK debug. Hướng dẫn tích hợp và giấy phép bên thứ ba nằm tại [integration.md](integration.md) và [third-party-licenses.md](third-party-licenses.md).
- Có kiểm thử JVM, instrumentation, parity model và benchmark emulator. Kết quả Python trước đây ghi nhận 32 test đạt, xem [evaluation.md](evaluation.md). Run 50596682710 đã qua API 29/35, cần CI mới xác nhận đầy đủ ma trận sau bản sửa API 24. [Kết quả CI](roadmap.md#rà-lại-ci-api-24-run-50596682710)
- Studio Web chạy model trên trình duyệt, có workflow kiểm thử và triển khai GitHub Pages từ `main`.

### Checklist alpha (P1)

- [ ] CI Android xanh: build release AAR/debug APK, JVM và instrumentation emulator có test thực chạy; lưu liên kết run và số test.
- [ ] CI reference xanh; parity model gốc/model đóng gói và sự kiện theo vector đạt.
- [ ] Tải artifact AAR, metadata Maven và APK debug từ cùng CI run; kiểm tra nội dung model, notice, consumer rules và dependency runtime.
- [ ] Phản biện độc lập đạt; các phát hiện nghiêm trọng đã được xử lý.
- [ ] APK cài đặt, mở, thu mic, dừng và chạy VAD offline trên ít nhất một máy Android thật.
- [ ] Ghi lại SHA commit, SHA model, phiên bản runtime, đường dẫn CI run, thiết bị/OS và kết quả smoke test.
- [ ] Chạy thử Release trên `thang/dev/cd` thành công, kiểm gói artifact, ghi chú và SHA256SUMS.
- [x] Push tag `v1.1.0-alpha.1` đã duyệt, kiểm GitHub prerelease và các tệp tải xuống.

## v1.1.0 — Mục tiêu phát hành sản phẩm Android (dự kiến)

- [ ] Đạt toàn bộ checklist alpha và các tiêu chí nghiệm thu P2–P4 tại [roadmap.md](roadmap.md).
- [ ] Đánh giá tiếng Việt trên bản thu điện thoại có nhãn thủ công độc lập; ghi Miss/FAR/F1, độ trễ sự kiện và kết quả theo nhóm.
- [ ] Đo CPU, RAM, pin, độ trễ, kích thước và ổn định trên ma trận thiết bị thật với chính bản release.
- [ ] Tích hợp Maven và AAR vào host sạch, kiểm tra offline, R8 và tài nguyên native theo các ABI mục tiêu.
- [ ] Rà nguồn gốc model và giấy phép toàn bộ dependency, xác nhận quyền phân phối và chính sách riêng tư. Mã dự án dùng MIT.
- [ ] Chốt khóa ký APK/AAB, kênh phân phối, hỗ trợ và rollback.
- [ ] Hoàn thành pilot, xử lý lỗi chặn sử dụng, người dùng phê duyệt bản phát hành.

Còn chờ smoke test trên thiết bị thật. Ký APK/AAB production và kênh sản phẩm cần quyết định sau nghiệm thu. iOS có lộ trình riêng tại P5.
