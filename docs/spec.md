# docs/spec.md — hợp đồng kỹ thuật VAD

## Changelog
- v0.1 — bản nháp ban đầu (M0).
- v0.2 — thống nhất so sánh hysteresis ở float32 và quy định kết thúc stream để các nền tảng xử lý nhất quán tại ngưỡng và frame cuối.
- v0.3 — Android thay lọc hộp bằng FIR low-pass polyphase để giảm alias khi hạ mẫu về 16 kHz, giữ số mẫu đầu ra và tính nhất quán khi chia chunk và ghi rõ độ trễ nhóm và xử lý EOF.
- v0.4 — Android đóng gói model FP32 chuyên biệt 16 kHz để giảm kích thước model 43,28%, giữ state/context và yêu cầu parity với model gốc trên test vector.
- v0.5 — Android chuẩn hóa vòng đời, lỗi có kiểu và xử lý gián đoạn microphone để tích hợp SDK ổn định.
- v0.6 — Android bổ sung số mẫu hợp lệ của frame realtime và mã lỗi không xác minh được mic để app mẫu dùng chung SDK, giữ thời lượng và thông báo lỗi.

## Audio đầu vào
- Mono, 16 kHz, PCM 16-bit signed little-endian hoặc float32 trong [-1, 1].
- Thiết bị có mic khác tần số (44.1/48 kHz) phải resample về 16 kHz trước khi đưa vào VAD (việc này nằm ngoài lõi VAD, ở lớp audio của từng nền tảng).
- Android dùng FIR sinc cửa sổ Blackman, cutoff 7 kHz, với độ trễ nhóm `D = ceil(0,0015 × Fs)` mẫu nguồn (67 mẫu, khoảng 1,519 ms ở 44,1 kHz và 72 mẫu, 1,500 ms ở 48 kHz). `Fs` là tần số nguồn theo Hz. PCM16 ở 16 kHz đi thẳng qua bước chuẩn hóa, độ trễ nhóm bằng 0. Pha và lịch sử lọc được giữ giữa các chunk. Kết quả được giới hạn trong [-1, 1].
- Với `N` mẫu nguồn, Android xuất `floor(N × 16000 / Fs)` mẫu trong khi nhận dữ liệu. Nếu còn chu kỳ đầu ra chưa đủ, đệm zero nguồn để hoàn thành một mẫu khi EOF. Tổng số mẫu trước khi đệm frame là `ceil(N × 16000 / Fs)`. Khởi tạo lịch sử FIR bằng zero, giữ độ trễ nhóm trong tín hiệu đầu ra và dừng ở thời lượng stream. Phần đuôi đáp ứng FIR ngoài thời lượng này không được phát. Thời gian gom frame 32 ms và chi phí xử lý được tính riêng với độ trễ nhóm.

## Model ONNX
- Thư viện Android đóng gói `models/optimized/silero_vad_16k.onnx` dưới asset `silero_vad.onnx`. Đây là model FP32 chuyên biệt 16 kHz, không có input `sr`. Wrapper truyền hai input `input` (float32 `[1, 576]`, ghép 64 mẫu context và 512 mẫu frame) và `state` (float32 `[2, 1, 128]`). Hai output là `output` (float32 `[1, 1]`) và `stateN` (float32 `[2, 1, 128]`).
- Model gốc vẫn được hỗ trợ. Khi dùng model gốc, wrapper cung cấp `sr = 16000` theo chữ ký model.
- Sai khác xác suất giữa model chuyên biệt và model gốc phải nhỏ hơn `1e-3` trên mọi frame của các WAV/JSON vector gốc. Các sự kiện phải khớp chính xác. Kiểm tra parity phải chạy trên JVM và emulator. Kết quả kiểm thử Android cần được xác nhận trên CI.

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

## SDK Android (API 24+)

- `SileroVad` sở hữu một stream. `process`, `reset` và `close` được tuần tự hóa nội bộ. Caller đưa frame đúng thứ tự thời gian và giữ nguyên mảng trong khi gọi. `close` đồng bộ, gọi lặp an toàn. Sau close, process/reset báo `IllegalStateException`. Frame sai báo `IllegalArgumentException`; lỗi tải/chạy/giải phóng model báo `VadInferenceException`. `VadEventDetector.feed/reset` cũng được tuần tự hóa.
- `RealtimeVad.start()` chạy bất đồng bộ. Sau khi chấp nhận start, mỗi stream có đúng một lần `onStopped()`, kể cả khi lỗi hoặc dừng trong lúc khởi tạo. Start trùng trong lúc chạy/đang dừng hoặc sau close báo lỗi đồng bộ. `stop()` gửi yêu cầu dừng và xử lý hết PCM đã nhận, đệm zero frame cuối theo spec. `close()` gửi yêu cầu dừng tương tự và khóa start vĩnh viễn. Stop/close khi idle hoặc gọi lặp không phát callback bổ sung.
- `onFrame` chạy trên luồng inference, `onError` và `onStopped` chạy trên luồng capture. Callback cần trả về nhanh, tự chuyển cập nhật UI vào main thread. Nếu stream lỗi, onError được gọi trước onStopped; khi onStopped bắt đầu, model và mic đã được giải phóng. Có thể start lại từ onStopped nếu chưa close; callback stream mới đợi callback kết thúc stream cũ trả về. Không chờ đồng bộ onStopped từ bên trong callback.
- Host cần thời lượng chính xác có thể triển khai `VadFrameListener` với `onFrame(probability, event, processingTimeNanos, validSamples)`. `validSamples` thuộc 1..512, tính theo mẫu 16 kHz trước khi đệm frame cuối (sau resample và hoàn thành chu kỳ đầu ra tại EOF). Xác suất và sự kiện vẫn dựa trên đủ 512 mẫu. `VadListener` với callback ba tham số tiếp tục được hỗ trợ.
- `RealtimeVadException.code` phân biệt `CLOSED`, `ALREADY_RUNNING`, `INVALID_CONFIGURATION`, `PERMISSION_DENIED` (có thể xảy ra đồng bộ khi start), `MIC_UNAVAILABLE` (không mở được, dừng thu hoặc quá 2 giây không có mẫu), `MIC_UNVERIFIED` (API 29+, không xác minh được trạng thái thu trong 2 giây hoặc mất cấu hình thu sau khi đã xác minh), `MIC_SILENCED`, `AUDIO_ROUTE_CHANGED`, `AUDIO_READ_FAILED`, `QUEUE_OVERFLOW`, `MODEL_FAILED`, `CALLBACK_FAILED`, `AUDIO_FOCUS_LOST`, `INTERNAL_ERROR`. Callback giữ chữ ký `onError(Throwable)` để tương thích.
- Host cấp quyền RECORD_AUDIO, quản lý foreground và tự sở hữu audio focus phát âm thanh. SDK chỉ thu mic nên không lấy playback focus. Khi chính sách của host yêu cầu dừng do mất focus, gọi `interruptForAudioFocusLoss()` để kết thúc bằng lỗi; host quyết định khi nào start lại.
- SDK theo dõi quyền mic, trạng thái recorder, route input và mute hệ thống. API 29+ theo dõi client silenced qua recording configuration/callback, chỉ đưa PCM vào VAD sau khi xác nhận được capture. API 24–28 dựa vào trạng thái mic, quyền, mute và lỗi/timeout đọc từ OS. Không suy luận mic bị chiếm chỉ từ PCM bằng 0. Khi phát hiện gián đoạn, báo lỗi, bỏ phần PCM đang chờ xử lý và không đệm frame cuối; lần start tiếp theo tạo state/context/hysteresis mới. Việc phát hiện phụ thuộc thông tin Android cung cấp.

## Test vector
- Thư mục `testvectors/`: file WAV 16 kHz mono + file JSON gồm xác suất từng frame và các sự kiện mong đợi.
- Sinh bởi `reference/` (Python). Mọi nền tảng phải pass.
