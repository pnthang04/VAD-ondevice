# Kiến trúc VAD

## Luồng trên điện thoại

**ĐÃ CÓ**. Mic được thu trực tiếp trên thiết bị; không có bước lọc nhiễu. Lõi không gửi audio ra mạng.

```mermaid
flowchart LR
  M[Mic] --> AR[AudioRecord mono PCM16<br/>16 kHz, 48 kHz hoặc 44,1 kHz]
  AR -->|RealtimeVad thread: capture<br/>đọc chunk sampleRate / 50 = 20 ms| Q[ArrayBlockingQueue<br/>tối đa 32 chunk]
  Q -->|RealtimeVadInference thread| A[PcmFrameAssembler<br/>chuyển về 16 kHz, frame 512 mẫu = 32 ms]
  A --> S[SileroVad.process<br/>ONNX Silero v5, input 576<br/>512 mẫu + context 64]
  S -->|xác suất mỗi frame| D[VadEventDetector<br/>ngưỡng 0,5 / 0,35<br/>3 frame bắt đầu, 10 frame kết thúc]
  D -->|xác suất, SpeechStart / SpeechEnd| L[VadListener / VadFrameListener]
  L -->|callback trên RealtimeVadInference| U[MainActivity<br/>chuyển cập nhật UI sang luồng chính]
  S -.-> N[Không có lọc nhiễu hiện tại]
```

`AudioRecord` dùng buffer nội bộ tối thiểu `max(minBytes, rate * 2 / 10)` (ít nhất khoảng 100 ms PCM16). Chunk đọc 20 ms là `ShortArray(sampleRate / 50)`. Khung cuối được đệm 0 rồi xử lý khi dừng bình thường. `VadFrameListener` nhận thêm số mẫu hợp lệ trước khi đệm để tính thời lượng chính xác. App mẫu dùng `RealtimeVad` trên toàn bộ API 24+, chuyển cập nhật UI sang luồng chính và gọi `close()` trên SDK của phiên hiện tại khi dừng hoặc ra nền. Replay WAV tiếp tục dùng lõi xử lý frame trực tiếp.

Lọc nhiễu chỉ là **thử nghiệm dự kiến**. Trước khi thêm cần đo F1 và CPU trên tập tiếng Việt/thiết bị mục tiêu, rồi đánh giá lợi ích và chi phí.

## Vòng đời và gián đoạn SDK Android

```mermaid
stateDiagram-v2
  [*] --> Idle
  Idle --> Running: start()
  Running --> Stopping: stop() / lỗi capture
  Stopping --> Idle: giải phóng tài nguyên, onStopped()
  Idle --> Closed: close()
  Running --> Closing: close()
  Stopping --> Closing: close()
  Closing --> Closed: giải phóng tài nguyên, onStopped()
```

Một lock bảo vệ chuyển trạng thái và ngăn start trùng. Mỗi stream sở hữu queue, recorder và model riêng. Luồng capture dừng lấy mẫu, hủy callback giám sát, giải phóng recorder rồi đợi inference kết thúc trước khi đóng model. Normal stop xử lý hết queue; lỗi gián đoạn dừng xử lý và bỏ phần chờ. Một lỗi đọc đã xảy ra vẫn được báo khi stop/close đến đồng thời. Callback kết thúc đánh dấu thời điểm host có thể bắt đầu stream mới, callback giữa các stream được tuần tự hóa.

Các kiểm tra route, trạng thái thu và lỗi đọc được đồng bộ với việc gọi callback frame. Capture dùng tryLock để đọc tiếp trong khi listener đang chạy, thử kiểm tra policy ở lần đọc tiếp theo và báo QUEUE_OVERFLOW khi queue đầy. Listener phải trả về nhanh, host chuyển xử lý nặng sang worker riêng; SDK chờ callback đang chạy kết thúc trước khi đóng model. Callback kết thúc báo cho host khi worker đã dừng và tài nguyên đã được xử lý giải phóng.

SDK giám sát trạng thái thu, quyền và mute hệ thống khoảng mỗi 100 ms; kiểm tra route theo vòng đọc. Android 10+ có thêm callback thu và xác minh trạng thái client silenced. Khi microphone bị chiếm, route đã nhận thay đổi, lỗi đọc hoặc timeout, SDK kết thúc stream bằng mã lỗi và host có thể thử lại. Audio focus phát âm thanh do host quản lý, host gọi `interruptForAudioFocusLoss()` nếu mất focus cần dừng thu. API 24–28 không có trạng thái client silenced riêng của Android 10. Xem [hợp đồng SDK](spec.md#sdk-android-api-24), [chia sẻ audio input](https://developer.android.com/media/platform/sharing-audio-input) và [audio focus](https://developer.android.com/media/optimize/audio-focus).

SDK bật Kotlin explicit API và đóng gói consumer R8/ProGuard rules bảo vệ JNI của ONNX Runtime. CI kiểm tra model và consumer rules trong AAR release. Test thiết bị kiểm tra vòng đời trên recorder thật và đưa trạng thái mic/route giả lập vào cùng đường xử lý của SDK để xác minh lỗi và giải phóng tài nguyên.

SDK chờ xác minh trước khi đưa PCM vào hàng đợi, báo `MIC_UNVERIFIED` nếu quá 2 giây hoặc mất cấu hình thu sau khi xác minh trên API 29+, và báo `MIC_SILENCED` khi bị chặn. Quan sát chính sách thu và phát callback frame được tuần tự hóa để ngăn phát thêm frame sau khi phát hiện lỗi chính sách.

### Kiểm tra hiệu năng CI

Instrumentation benchmark dùng model đóng gói và hysteresis, 64 frame warm-up và 512 frame đo trên tín hiệu tổng hợp cố định. Tính p50/p95 thời gian xử lý mỗi frame bằng đồng hồ monotonic, đơn vị microgiây; ghi process PSS, Java heap và native heap allocated theo KiB trước khi load, sau vòng đo khi model còn mở và sau close. Các số bộ nhớ là snapshot toàn tiến trình test, có thể chịu ảnh hưởng của GC/ORT cache. Test ghi số đo bằng UiAutomation qua script shell do CI stage. Host kéo và kiểm tra đủ bốn số đo rồi in `::notice::Android API <24, 29 hoặc 35> x86_64 emulator: ...`. CI thu logcat để chẩn đoán lỗi. Chỉ số model+detector trên emulator chưa gồm thu mic/resample/callback và chưa phải phép đo hiệu năng điện thoại thật.

CI còn chạy soak trên API 24, 29 và 35: 5 vòng warm-up + 100 vòng thu/dừng (25 lần dùng lại SDK, 75 lần tạo và close khi đang thu), 60 giây audio mic theo số mẫu và 10 phút PCM 48 kHz tổng hợp qua FIR + model + detector sau warm-up. Log trước/sau gồm Java heap, native heap, PSS và số thread OS. Sau khi dừng, kiểm tra không còn worker realtime; trong CI giới hạn tăng Java heap 16 MiB, native heap 32 MiB, PSS 64 MiB và thread OS +8 nhằm phát hiện rò rõ rệt. Ngưỡng là mức canh ban đầu cho emulator, cần đánh giá lại bằng bằng chứng lần chạy đầu tiên. Các bài kiểm thử sẵn có về quyền, mic, route, mất focus, lỗi callback và start đồng thời vẫn bắt buộc.

Instrumentation kiểm padding của app với system bars và display cutout trên API 24 (system window insets), 29 (DisplayCutout) và 35 (WindowInsets.Type). Hai script emulator xác minh API và ABI trước khi chạy.

Cổng JVM báo coverage toàn bộ mã Kotlin, đặt sàn line coverage cho SileroVad 65%, VadEventDetector, PcmFrameAssembler, CaptureHealth và SessionStats 80%. Các đường phụ thuộc hệ thống của SDK/app được kiểm bằng instrumentation. Lint debug/release của hai module chặn theo severity error, không có baseline bỏ qua lỗi. CI chạy tuần tự các job API 24/29/35 để giảm tải Maven Central đồng thời, cho phép lưu cache Gradle trên main và các nhánh thang/dev dài hạn. Các lệnh Gradle build/Lint có tối đa hai lần retry sau 30 và 90 giây khi Maven Central trả HTTP 429, giữ log mọi lần thử và kết quả lỗi cuối. Lỗi Lint, test hoặc compile được báo ngay, kể cả khi đồng thời có HTTP 429. CI build trước APK instrumentation để tải dependency trước khi chạy emulator. CI chạy các task Lint với `--continue`, lưu XML/text và đưa ID, vị trí, nội dung lỗi vào annotation. Bước build JVM vẫn chạy nếu riêng Lint thất bại để thu kết quả độc lập, job vẫn thất bại và không phát hành artifact release.

Release sample bật R8, resource shrink và nén thư viện JNI trong APK release. Debug universal giữ cấu hình đóng gói mặc định. CI tạo APK universal và APK theo ABI, đo byte APK thực tế, tổng byte native gốc và byte native trong ZIP để xác nhận tác động của nén và tách ABI. Android giải nén thư viện khi cài, vì vậy cần đo riêng dung lượng cài và thời gian cài/mở app trên máy thật. Smoke test black-box cài chính APK release x86_64 đã ký bằng debug key CI rồi khởi động, nhận frame và dừng ba lần. App mẫu release của CI dùng AAR và metadata thực từ repository Maven vừa stage, chạy Lint release và kiểm consumer rules thông qua dependency đã xuất bản. APK instrumentation được build độc lập tại module `release-smoke`, dùng cùng chứng thư debug CI và chỉ sử dụng UI công khai. CI xác minh chữ ký, quyền RECORD_AUDIO, không có INTERNET/ACCESS_NETWORK_STATE hoặc `TelemetryInitializer`, APK release không debuggable và tắt Wi-Fi/mobile data của emulator trước khi smoke test. Smoke test kiểm lại quyền, provider của package đã cài và biến môi trường tắt telemetry sau khi nhận frame. Instrumentation debug có bài kiểm tra tương ứng với đường tích hợp project dependency. CI kiểm alignment PT_LOAD 16 KiB cho mọi thư viện native 64-bit sau khi đọc nội dung ZIP, cùng zipalign cho các entry không nén. Báo cáo manifest merger được lưu để truy nguồn permission từ dependency. AAR mang chỉ thị loại quyền mạng theo package nguồn ORT và loại provider telemetry theo tên lớp, không dùng selector cho provider. CI kiểm tra quyền và provider bằng aapt ở APK debug và từng APK release, sau đó xác minh lại ở package đã cài. SDK tắt 1DS trước khi nạp runtime. Host sở hữu các quyền mạng của chính mình. Bằng chứng runtime trên kernel 16 KiB vẫn cần thiết bị tương ứng.

## Luồng phát triển

```mermaid
flowchart LR
  MD[Model Silero ONNX] --> PY[reference Python<br/>suy luận, hysteresis, đánh giá]
  PY --> TV[test vector WAV + JSON<br/>xác suất và sự kiện kỳ vọng]
  TV --> AND[Android<br/>SileroVad + realtime + sample]
  TV -.-> IOS[iOS<br/>dự kiến: Swift package, parity vector]
  AND --> CI[CI Android<br/>reference / JVM / emulator]
  IOS -.-> CIOS[CI iOS<br/>dự kiến: macOS / simulator / device build]
  TV -.-> DATA[Dữ liệu tiếng Việt có nhãn<br/>đang xây dựng theo roadmap]
```

**ĐÃ CÓ:** mã reference Python, công cụ tạo vector, lõi và app mẫu Android; CI Android được định hướng trong quy trình dự án. **DỰ KIẾN (nét đứt):** triển khai iOS và CI iOS theo roadmap; xây dựng bộ dữ liệu tiếng Việt có nhãn để đánh giá.

## Web Studio

`getUserMedia` cấp mẫu cho AudioWorklet. Web Worker chuẩn hóa PCM16, hạ mẫu bằng FIR, gom frame và chạy ONNX Runtime Web WASM. Luồng giao diện xử lý hysteresis, vẽ đồ thị và xuất tệp. Studio kiểm cấu trúc và thời lượng WAV trước khi phân tích, đọc từng khối PCM và trộn mono riêng cho Worker. Bản gốc phát từ Blob nguồn. Bản cắt ghép các lát PCM theo mốc đoạn và giữ kênh nguồn.

Service worker lưu tài nguyên cùng nguồn theo hash nội dung, gồm model, WASM, icon, mẫu và giấy phép. URL tài nguyên thực thi chứa hash bản build. Service worker kiểm toàn vẹn từng tài nguyên khi lưu. Bản cập nhật chờ mọi tab do bản cũ điều khiển đóng rồi mới kích hoạt và dọn cache cũ. GitHub Pages phân phối bản tĩnh sau khi kiểm thử trên main. CI Web kiểm tra parity với vector tham chiếu, mic giả, từ chối quyền và chế độ offline trong Chromium, đồng thời tạo ảnh và video từ giọng tổng hợp.
