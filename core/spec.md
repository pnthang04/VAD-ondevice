# core/spec.md — hợp đồng kỹ thuật VAD

## Changelog
- v0.1 — bản nháp ban đầu (M0).
- v0.2 — thống nhất so sánh hysteresis ở float32 và quy định kết thúc stream để các nền tảng xử lý nhất quán tại ngưỡng và frame cuối.

## Audio đầu vào
- Mono, 16 kHz, PCM 16-bit signed little-endian hoặc float32 trong [-1, 1].
- Thiết bị có mic khác tần số (44.1/48 kHz) phải resample về 16 kHz trước khi đưa vào VAD (việc này nằm ngoài lõi VAD, ở lớp audio của từng nền tảng).

## Frame
- Silero VAD (v5) xử lý mỗi lần 512 mẫu = 32 ms ở 16 kHz.
- Cần giữ **state** (h, c của LSTM) và **context** (64 mẫu cuối của frame trước) giữa các lần gọi. Bỏ context làm kết quả sai lệch.
- Khi kết thúc stream bình thường, xử lý hết các mẫu đã nhận. Nếu còn frame thiếu mẫu ở 16 kHz, đệm zero cho đủ 512 mẫu; không sinh thêm frame rỗng khi số mẫu vừa đủ. Nếu audio bị gián đoạn hoặc mất mẫu, phải báo lỗi kết thúc stream hoặc reset state, context và hysteresis trước khi xử lý phần tiếp theo.

## Đầu ra
- Với mỗi frame: xác suất giọng nói p ∈ [0, 1].
- Lớp hysteresis trả về sự kiện: `SPEECH_START`, `SPEECH_END`, hoặc không có sự kiện.
- Tín hiệu kết thúc stream (EOF hoặc callback `onStopped()` ở realtime) đóng đoạn speech còn mở. Chỉ phát `SPEECH_END` khi xác suất thực sự thỏa quy tắc hysteresis trên frame được xử lý.

## Hysteresis (mặc định, chỉnh sau khi đo)
| Tham số | Giá trị mặc định |
|---|---|
| threshold bắt đầu | 0.5 |
| threshold kết thúc | 0.35 |
| min speech duration | 96 ms (3 frame) |
| min silence duration | 320 ms (10 frame) |
| padding trước/sau đoạn | 0 ms (để cấu hình) |

Quy tắc: chuyển sang SPEECH khi p ≥ threshold bắt đầu liên tục đủ min speech; chuyển sang SILENCE khi p < threshold kết thúc liên tục đủ min silence.

Xác suất và hai threshold được biểu diễn ở độ chính xác IEEE 754 float32 trước khi so sánh trên mọi nền tảng.

## API lõi (ngữ nghĩa, không phải chữ ký cụ thể)
- `init(modelPath, config)` — nạp model, tạo state.
- `process(frame) -> probability` — xử lý đúng một frame 512 mẫu, cập nhật state.
- `reset()` — xoá state và context về 0.
- `VadEventDetector.feed(probability) -> event?` — áp hysteresis.

Chữ ký cụ thể cho từng ngôn ngữ do task Android/iOS quyết định, nhưng ngữ nghĩa phải giống nhau.

## Test vector
- Thư mục `testvectors/`: file WAV 16 kHz mono + file JSON gồm xác suất từng frame và các sự kiện mong đợi.
- Sinh bởi `reference/` (Python). Mọi nền tảng phải pass.
