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

`AudioRecord` dùng buffer nội bộ tối thiểu `max(minBytes, rate * 2 / 10)` (ít nhất khoảng 100 ms PCM16). Chunk đọc 20 ms là `ShortArray(sampleRate / 50)`. Khung cuối được đệm 0 rồi xử lý khi dừng bình thường. `VadFrameListener` nhận thêm số mẫu hợp lệ trước khi đệm để tính thời lượng chính xác. App mẫu dùng `RealtimeVad` trên toàn bộ API 24+, chuyển cập nhật UI sang luồng chính và gọi `stop()` khi ra nền. Replay WAV tiếp tục dùng lõi xử lý frame trực tiếp.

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

Một lock bảo vệ chuyển trạng thái và ngăn start trùng. Mỗi stream sở hữu queue, recorder và model riêng. Luồng capture dừng lấy mẫu, hủy callback giám sát, giải phóng recorder rồi đợi inference kết thúc trước khi đóng model. Normal stop xử lý hết queue; lỗi gián đoạn dừng xử lý và bỏ phần chờ. Callback kết thúc đánh dấu thời điểm host có thể bắt đầu stream mới, callback giữa các stream được tuần tự hóa.

SDK giám sát trạng thái thu, quyền và mute hệ thống khoảng mỗi 100 ms; kiểm tra route theo vòng đọc. Android 10+ có thêm callback thu và xác minh trạng thái client silenced. Khi microphone bị chiếm, route đã nhận thay đổi, lỗi đọc hoặc timeout, SDK kết thúc stream bằng mã lỗi và host có thể thử lại. Audio focus phát âm thanh do host quản lý, host gọi `interruptForAudioFocusLoss()` nếu mất focus cần dừng thu. API 24–28 không có trạng thái client silenced riêng của Android 10. Xem [hợp đồng SDK](spec.md#sdk-android-api-24), [chia sẻ audio input](https://developer.android.com/media/platform/sharing-audio-input) và [audio focus](https://developer.android.com/media/optimize/audio-focus).

SDK bật Kotlin explicit API và đóng gói consumer R8/ProGuard rules bảo vệ JNI của ONNX Runtime. CI kiểm tra model và consumer rules trong AAR release. Test thiết bị kiểm tra vòng đời trên recorder thật và đưa trạng thái mic/route giả lập vào cùng đường xử lý của SDK để xác minh lỗi và giải phóng tài nguyên.

SDK chờ xác minh trước khi đưa PCM vào hàng đợi, báo `MIC_UNVERIFIED` nếu quá 2 giây hoặc mất cấu hình thu sau khi xác minh trên API 29+, và báo `MIC_SILENCED` khi bị chặn. Quan sát chính sách thu và phát callback frame được tuần tự hóa để ngăn phát thêm frame sau khi phát hiện lỗi chính sách.

### Kiểm tra hiệu năng CI

Instrumentation benchmark dùng model đóng gói và hysteresis, 64 frame warm-up và 512 frame đo trên tín hiệu tổng hợp cố định. Tính p50/p95 thời gian xử lý mỗi frame bằng đồng hồ monotonic, đơn vị microgiây; ghi process PSS, Java heap và native heap allocated theo KiB trước khi load, sau vòng đo khi model còn mở và sau close. Các số bộ nhớ là snapshot toàn tiến trình test, có thể chịu ảnh hưởng của GC/ORT cache. Workflow lấy logcat và in `::notice::Android API 35 x86_64 emulator: ...`. Chỉ số quan sát trên emulator, chưa gồm thu mic/resample/callback và chưa phải phép đo hiệu năng điện thoại thật.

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
