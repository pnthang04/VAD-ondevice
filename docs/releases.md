# Phát hành

Tài liệu này ghi phiên bản dự kiến/đã nghiệm thu và quy trình phát hành. Người dùng đã duyệt phát hành công khai alpha trên [GitHub Releases](https://github.com/pnthang04/VAD-ondevice/releases). Ghi chú từng phiên bản nằm trong [CHANGELOG.md](../CHANGELOG.md).

## v1.0.0 — Proof of concept

Bản POC cho VAD chạy trên thiết bị, ưu tiên tiếng Việt.

- Python reference dùng Silero VAD v5 qua ONNX Runtime, với test vector tổng hợp.
- Có khung thư viện Android (Kotlin) và Swift package cho iOS, cùng hysteresis phát hiện bắt đầu/kết thúc tiếng nói.
- Đầu vào lõi: mono 16 kHz, frame 512 mẫu (32 ms); audio được xử lý trên thiết bị.

**Giới hạn:** Đây là POC, chưa có APK phát hành. Ứng dụng mẫu Android chưa thu âm; build, suy luận trên thiết bị và hiệu năng Android/iOS chưa được xác minh. iOS chưa được build/test trên macOS. Chưa có số đo hiệu năng thiết bị.

## v1.1.0-alpha.1 — Android (ứng viên, chưa phát hành)

Phiên bản SDK cấu hình trong mã là `io.github.pnthang04.vad:vad:1.1.0-alpha.1`; app mẫu cấu hình `versionName = 1.1.0-alpha.1`, `versionCode = 2`. Dùng SemVer khi phát hành, tăng phiên bản theo mức tương thích của API. CD được cấu hình trong [workflow Release](../.github/workflows/release.yml), chờ chạy thử và phát hành bằng tag `v1.1.0-alpha.1`.

### Thay đổi kể từ POC

- SDK Android thu mic foreground, xử lý offline, resample FIR streaming từ 44,1/48 kHz về 16 kHz, phát xác suất và sự kiện theo frame 32 ms.
- Đóng gói model Silero FP32 chuyên biệt 16 kHz, hai thông báo giấy phép MIT và consumer rules bảo vệ JNI vào AAR. ONNX Runtime Android 1.32.0 được khai báo là dependency runtime riêng trong metadata Maven.
- Củng cố vòng đời `start/stop/close`, lỗi có kiểu, phát hiện gián đoạn microphone, xử lý EOF và callback; app mẫu hiển thị trạng thái, đồ thị và thống kê phiên.
- Cấu hình Maven publication cho variant release, CI tạo AAR release và APK debug. Hướng dẫn tích hợp và giấy phép bên thứ ba nằm tại [integration.md](integration.md) và [third-party-licenses.md](third-party-licenses.md).
- Có kiểm thử JVM, instrumentation, parity model và benchmark emulator. Kết quả Python trước đây ghi nhận 32 test đạt, xem [evaluation.md](evaluation.md). Run 50596682710 đã qua API 29/35, cần CI mới xác nhận đầy đủ ma trận sau bản sửa API 24. [Kết quả CI](roadmap.md#rà-lại-ci-api-24-run-50596682710)
- Studio Web chạy model trên trình duyệt, có workflow kiểm thử và triển khai GitHub Pages từ `main`.

### Quy trình CD

1. Cập nhật phiên bản SDK trong `android/vad/build.gradle.kts`, `versionName` trong `android/sample/build.gradle.kts` và tọa độ SDK mà app dùng để smoke Maven. Viết ghi chú tiếng Việt dưới đúng tiêu đề `## [phiên bản]` trong `CHANGELOG.md`.
2. Push lên `thang/dev/cd` để thử toàn bộ quy trình. Workflow **Release** kiểm phiên bản và ghi chú, chờ workflow **Android and reference tests** do cùng lần push kích hoạt cho đúng ref/commit. CI thực hiện Lint, Python/JVM, coverage, build AAR/APK, instrumentation và smoke R8 trên API 24/29/35. Release chỉ tải artifact của lượt CI thành công, tạo checksum, kiểm lại checksum và lưu gói `release-1.1.0-alpha.1` cùng ghi chú để duyệt.
3. Khi checklist đạt và CD thử thành công, gộp vào `main` rồi push tag `v1.1.0-alpha.1` tại commit được duyệt. Release kiểm tag khớp cả hai phiên bản Gradle, thực hiện lại quy trình CI và tạo GitHub prerelease. Các tag SemVer không có hậu tố prerelease tạo release thông thường.
4. Tải các tệp từ GitHub Releases và kiểm `sha256sum -c SHA256SUMS` trong thư mục chứa các tệp. Lưu link release, lượt CI, commit/model hash và bằng chứng smoke test.

Gói phân phối gồm AAR release `vad-1.1.0-alpha.1.aar`, POM và Gradle module metadata cùng tên, `vad-sample-1.1.0-alpha.1-debug.apk`, `LICENSE` và `SHA256SUMS`. Để dùng Maven cục bộ, đặt ba tệp SDK vào đúng thư mục `io/github/pnthang04/vad/vad/1.1.0-alpha.1/` theo [hướng dẫn](integration.md). APK là bản debug universal dùng chữ ký debug mặc định của CI. Bản ký production cần khóa do người dùng quản lý ở giai đoạn sau.

Workflow chỉ dùng `GITHUB_TOKEN`. Job chuẩn bị có quyền đọc contents và actions để lấy artifact CI. Chỉ job publish trên tag có quyền ghi contents. Push nhánh `thang/dev/cd` chỉ lưu artifact thử nghiệm.

### Checklist alpha (P1)

- [ ] CI Android xanh: build release AAR/debug APK, JVM và instrumentation emulator có test thực chạy; lưu liên kết run và số test.
- [ ] CI reference xanh; parity model gốc/model đóng gói và sự kiện theo vector đạt.
- [ ] Tải artifact AAR, metadata Maven và APK debug từ cùng CI run; kiểm tra nội dung model, notice, consumer rules và dependency runtime.
- [ ] Phản biện độc lập đạt; các phát hiện nghiêm trọng đã được xử lý.
- [ ] APK cài đặt, mở, thu mic, dừng và chạy VAD offline trên ít nhất một máy Android thật.
- [ ] Ghi lại SHA commit, SHA model, phiên bản runtime, đường dẫn CI run, thiết bị/OS và kết quả smoke test.
- [ ] Chạy thử Release trên `thang/dev/cd` thành công, kiểm gói artifact, ghi chú và SHA256SUMS.
- [ ] Push tag `v1.1.0-alpha.1` đã duyệt, kiểm GitHub prerelease và các tệp tải xuống.

## v1.1.0 — Mục tiêu phát hành sản phẩm Android (dự kiến)

- [ ] Đạt toàn bộ checklist alpha và các tiêu chí nghiệm thu P2–P4 tại [roadmap.md](roadmap.md).
- [ ] Đánh giá tiếng Việt trên bản thu điện thoại có nhãn thủ công độc lập; ghi Miss/FAR/F1, độ trễ sự kiện và kết quả theo nhóm.
- [ ] Đo CPU, RAM, pin, độ trễ, kích thước và ổn định trên ma trận thiết bị thật với chính bản release.
- [ ] Tích hợp Maven và AAR vào host sạch, kiểm tra offline, R8 và tài nguyên native theo các ABI mục tiêu.
- [ ] Rà nguồn gốc model và giấy phép toàn bộ dependency, xác nhận quyền phân phối và chính sách riêng tư. Mã dự án dùng MIT.
- [ ] Chốt khóa ký APK/AAB, kênh phân phối, hỗ trợ và rollback.
- [ ] Hoàn thành pilot, xử lý lỗi chặn sử dụng, người dùng phê duyệt bản phát hành.

Hiện trạng ứng viên là cấu hình trong mã và CD, chờ bằng chứng lượt CI đầy đủ, thử CD, kiểm artifact và smoke test thiết bị thật. APK debug được cung cấp để thử nghiệm alpha. Phân phối Maven, ký APK/AAB production và kênh sản phẩm cần quyết định sau nghiệm thu. iOS có lộ trình riêng tại P5.
