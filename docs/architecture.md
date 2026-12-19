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
  D -->|SpeechStart / SpeechEnd| L[VadListener.onFrame]
  L -->|callback trên RealtimeVadInference| U[MainActivity<br/>chuyển cập nhật UI sang luồng chính]
  S -.-> N[Không có lọc nhiễu hiện tại]
```

`AudioRecord` dùng buffer nội bộ tối thiểu `max(minBytes, rate * 2 / 10)` (ít nhất khoảng 100 ms PCM16). Chunk đọc 20 ms là `ShortArray(sampleRate / 50)`. Khung cuối được đệm 0 rồi xử lý khi dừng bình thường. Không gọi callback UI trực tiếp từ luồng chính.

Lọc nhiễu chỉ là **thử nghiệm dự kiến**. Trước khi thêm cần đo F1 và CPU trên tập tiếng Việt/thiết bị mục tiêu, rồi đánh giá lợi ích và chi phí.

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
