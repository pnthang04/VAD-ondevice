# Nhật ký thay đổi

Các phiên bản dùng SemVer. Mỗi mục `## [phiên bản]` là nội dung ghi chú phát hành do workflow Release trích xuất.

## [1.6.0-alpha.1]

Bản alpha thêm dấu câu và chữ hoa cho app Ghi chú giọng nói. API và model của SDK không đổi so với 1.5.0-alpha.1.

### Thêm mới

- App ghi chú tự thêm dấu phẩy, dấu chấm, dấu hỏi và viết hoa, bằng một model 9,4 MB do dự án tự huấn luyện, chạy ngay trên máy. Câu trước được sửa lại khi câu sau cho biết thêm ngữ cảnh.

### Số đo

- F1 dấu câu 0,76 và F1 chữ hoa 0,86 đến 0,87 trên hai tập văn bản chưa dùng để huấn luyện, chênh không quá 0,05 so với model 268 MB dùng làm mốc. Vòng huấn luyện đầu tiên không đạt, [xem cả hai vòng](https://github.com/pnthang04/VAD-ondevice/blob/main/docs/protocol.md).
- Ghi 60 phút khi app đã ẩn rồi tắt ngang app: lấy lại đủ, không thiếu đoạn nào. Đo trên emulator Android 7 và 15.

### Giới hạn

- Dấu câu và chữ hoa vẫn có chỗ sai, nhất là khi nhận dạng sai chữ hoặc người nói ngắt giữa câu.
- Chưa đo trên điện thoại thật: tốc độ viết chữ, pin, và việc hãng máy tự tắt app chạy nền.
- Nhạc to bằng giọng nói làm sai khoảng một phần ba số từ.
- App ghi chú nặng khoảng 102 MB vì chứa sẵn các model.

### Tải và cài

- App ghi chú: `voice-notes-1.6.0-alpha.1-arm64-v8a.apk`. App mẫu và màn hình Kiểm tra máy: `vad-sample-1.6.0-alpha.1-arm64-v8a.apk`. Máy 32-bit dùng bản `armeabi-v7a`.
- APK ký bằng khóa thử nghiệm của CI, nên cần gỡ bản cũ trước khi cài. **Gỡ app ghi chú sẽ xóa các bản ghi trong máy**, hãy lưu chúng ra ngoài trước.
- Kiểm các tệp tải về bằng `sha256sum -c SHA256SUMS`.

## [1.5.0-alpha.1]

Bản alpha biến app Ghi chú giọng nói thành máy ghi bài giảng, cuộc họp: ghi khi tắt màn hình, nghe lại từng câu, mở tệp có sẵn. SDK thêm hai API và không đổi API cũ. Model không đổi.

### Thêm mới

- App ghi chú ghi được khi tắt màn hình, giữ âm thanh với mốc giờ từng câu, nghe lại và sửa từng câu.
- App ghi chú mở được tệp âm thanh và video, tìm kiếm, và xuất TXT, SRT, WAV.
- App ghi chú viết số bằng chữ số: "hai mươi lăm phần trăm" thành "25%".
- SDK: `VadAudioListener` giao cho host đúng âm thanh mà model nhận; `PcmFrameAssembler` công khai để phân tích âm thanh không đến từ mic.

### Thay đổi

- App ghi chú giữ âm thanh trên máy theo mặc định, khoảng 29 MB mỗi giờ. Có thể tắt trong menu.

### Giới hạn

- Chữ ra chưa có dấu câu.
- Mới kiểm thử trên emulator Android 7 và 15. Chưa đo trên điện thoại thật: tốc độ viết chữ, pin, và việc hãng máy tự tắt app chạy nền.
- Nhạc to bằng giọng nói làm sai khoảng một phần ba số từ.

### Tải và cài

- App ghi chú: `voice-notes-1.5.0-alpha.1-arm64-v8a.apk`. App mẫu và màn hình Kiểm tra máy: `vad-sample-1.5.0-alpha.1-arm64-v8a.apk`. Máy 32-bit dùng bản `armeabi-v7a`.
- APK ký bằng khóa thử nghiệm của CI, nên cần gỡ bản cũ trước khi cài. **Gỡ app ghi chú sẽ xóa các bản ghi trong máy**, hãy lưu chúng ra ngoài trước.
- Kiểm các tệp tải về bằng `sha256sum -c SHA256SUMS`.

## [1.4.0-alpha.1]

Bản alpha thêm app **Ghi chú giọng nói**, dùng SDK để viết lại lời nói tiếng Việt thành chữ ngay trên máy. API và model của SDK không đổi so với 1.3.0-alpha.1.

### Thêm mới

- App ghi chú: nói là thành chữ, sửa và chia sẻ được. App không có quyền mạng và không lưu âm thanh.
- SDK cắt từng câu, bộ nhận dạng Zipformer tiếng Việt chạy bằng ONNX Runtime có sẵn trong SDK. Phần trích đặc trưng và giải mã viết bằng Kotlin, được so với bản Python trên CI.

### Giới hạn

- App ghi chú nặng khoảng 92 MB vì chứa sẵn model nhận dạng, và dùng thêm khoảng 260 đến 280 MB RAM khi ghi, đo trên emulator.
- Chữ ra chưa có dấu câu, chữ số được viết bằng lời.
- Chưa đo trên điện thoại thật.

### Tải và cài

- App ghi chú: `voice-notes-1.4.0-alpha.1-arm64-v8a.apk`. App mẫu và màn hình Kiểm tra máy: `vad-sample-1.4.0-alpha.1-arm64-v8a.apk`. Máy 32-bit dùng bản `armeabi-v7a`.
- APK ký bằng khóa thử nghiệm của CI, nên cần gỡ bản cũ trước khi cài. **Gỡ app ghi chú sẽ xóa các ghi chú trong máy**, hãy chia sẻ chúng ra ngoài trước.
- Kiểm các tệp tải về bằng `sha256sum -c SHA256SUMS`.

## [1.3.0-alpha.1]

Bản alpha thêm màn hình tự đo hiệu năng trên điện thoại và số liệu cho thấy VAD giúp gì cho nhận dạng tiếng Việt. API và model của SDK không đổi so với 1.2.0-alpha.1.

### Thêm mới

- App mẫu có màn hình **Kiểm tra máy**: đo độ trễ, CPU, RAM và độ khớp với bản tham chiếu trong khoảng 35 giây, không dùng mic, rồi cho chia sẻ báo cáo.

### Đánh giá

- Đo tác dụng với nhận dạng tiếng Việt trên bản chép của người. `SENSITIVE` là cấu hình nên dùng trước bộ nhận dạng: từ bị bịa khi có tiếng ồn giảm từ 4,46 xuống 0,15 mỗi phút, WER thấp hơn `DEFAULT` khi có nhạc. Khi nhạc to ngang giọng nói, mọi cấu hình VAD vẫn cho WER cao hơn không dùng VAD (31,5% so với 29,7%).
- Thêm phép đo tiếng Việt trong nền ồn và nhạc trên 80 video, giao thức khóa trước khi huấn luyện. Bản tinh chỉnh từ Silero giảm bỏ sót 24,0%, không đạt mức 30% đã đặt, nên model trong SDK và bản web không đổi.

### Sửa số liệu

- Loại video `vi_050` khỏi phép đo tiếng Việt vì 43 giây lời dẫn bị gán nhãn là không có tiếng nói. Báo nhầm của `DEFAULT` và `PRECISE` là 56,6% và 29,3%, thay cho 63,0% và 38,6% đã ghi ở bản 1.2.0-alpha.1.

### Sửa lỗi

- VAD Studio báo lỗi mic bằng tiếng Việt, tự tăng âm bản thu nhỏ, có thanh âm lượng nghe và giữ bản thu khi chuyển tab.

### Tải và cài

- Đa số điện thoại hiện nay dùng `vad-sample-1.3.0-alpha.1-arm64-v8a.apk`. Máy 32-bit dùng bản `armeabi-v7a`. APK ký bằng khóa thử nghiệm của CI, nên cần gỡ bản cũ trước khi cài.
- Mở app, bấm **Kiểm tra máy** rồi **Bắt đầu**. Báo cáo chỉ được gửi đi khi bạn bấm chia sẻ.
- Kiểm các tệp tải về bằng `sha256sum -c SHA256SUMS`.

## [1.2.0-alpha.1]

Bản alpha giúp ứng dụng nhận nguyên câu nói, giảm báo nhầm và cài SDK bằng một dòng Gradle.

### Thêm mới

- `VadUtteranceListener` và `UtteranceSegmenter` trả audio của từng lượt nói, có đệm trước và sau, biết khi nào người dùng nói xong. Thời gian im lặng, phần đệm và độ dài tối đa đều chỉnh được.
- `VadConfig` với ba cấu hình `DEFAULT`, `PRECISE`, `SENSITIVE`. Trên 20 video tiếng Việt của ViYT-Diar, `PRECISE` giảm báo nhầm từ 63,0% xuống 38,6%, bỏ sót tăng từ 1,6% lên 6,1%.
- Kho Maven công khai tại `https://pnthang04.github.io/VAD-ondevice/maven`.
- [So sánh với TEN VAD và WebRTC](https://github.com/pnthang04/VAD-ondevice/blob/v1.2.0-alpha.1/docs/benchmarks.md) trên dữ liệu công khai, chạy lại được trên CI.
- VAD Studio chỉnh được thời gian chờ im lặng và phần đệm, thêm cấu hình ít báo nhầm. App mẫu có thêm chế độ này.

### Thay đổi

- APK phát hành là bản đã tối ưu, tách riêng cho `arm64-v8a` và `armeabi-v7a`, thay cho bản debug 146 MB.
- Mặc định của `VadEventDetector` và `RealtimeVad` giữ nguyên, mã đang dùng 1.1.0-alpha.1 không cần sửa.

### Tải và cài

- Đa số điện thoại hiện nay dùng `vad-sample-1.2.0-alpha.1-arm64-v8a.apk`. Máy 32-bit dùng bản `armeabi-v7a`. APK ký bằng khóa thử nghiệm của CI, nên cần gỡ bản cũ trước khi cài.
- Cách thêm SDK nằm trong [hướng dẫn tích hợp](https://github.com/pnthang04/VAD-ondevice/blob/v1.2.0-alpha.1/docs/integration.md). Kiểm các tệp tải về bằng `sha256sum -c SHA256SUMS`.

### Giới hạn đã biết

- Chưa kiểm thử trên điện thoại thật, chưa có số đo độ trễ, CPU và pin của máy thật.
- Chưa có APK ký bằng khóa production. Bản iOS chưa được kiểm chứng.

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
