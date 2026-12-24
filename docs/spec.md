# docs/spec.md — hợp đồng kỹ thuật VAD

## Changelog

- Web Studio giới hạn thời gian chờ khi mở mic và gọi Worker, cho phép hủy phân tích tệp. Khi không có đoạn nói, vẫn xuất được JSON với danh sách đoạn rỗng và SRT rỗng để các bước xử lý sau nhận đủ tệp đầu ra.
- Web Studio áp dụng cùng hợp đồng model 16 kHz, FIR, frame, hysteresis và EOF trên trình duyệt.
- Đổi package API Android thành `io.github.pnthang04.vad` trước bản phát hành công khai đầu tiên.
- v0.1 — bản nháp ban đầu (M0).
- v0.2 — thống nhất so sánh hysteresis ở float32 và quy định kết thúc stream để các nền tảng xử lý nhất quán tại ngưỡng và frame cuối.
- v0.3 — Android thay lọc hộp bằng FIR low-pass polyphase để giảm alias khi hạ mẫu về 16 kHz, giữ số mẫu đầu ra và tính nhất quán khi chia chunk và ghi rõ độ trễ nhóm và xử lý EOF.
- v0.4 — Android đóng gói model FP32 chuyên biệt 16 kHz để giảm kích thước model 43,28%, giữ state/context và yêu cầu parity với model gốc trên test vector.
- v0.5 — Android chuẩn hóa vòng đời, lỗi có kiểu và xử lý gián đoạn microphone để tích hợp SDK ổn định.
- v0.6 — Android bổ sung số mẫu hợp lệ của frame realtime và mã lỗi không xác minh được mic để app mẫu dùng chung SDK, giữ thời lượng và thông báo lỗi.

- v0.7 — Android kiểm tra SHA-256 model trước khi đóng gói, xác minh chữ ký tensor khi nạp và tuần tự hóa kiểm tra route/lỗi đọc với callback frame. Bổ sung cổng CI và kiểm tra bản release R8.
- v0.8 — Android giữ lỗi đọc microphone đã xảy ra khi stop/close đồng thời, tránh kết thúc nhầm thành EOF bình thường.
- v0.9 — Android tắt telemetry ONNX Runtime 1.32.0 trước khởi tạo model, loại provider telemetry và quyền mạng do ORT thêm khi merge manifest. App mẫu release nén thư viện native khi đóng gói APK, giữ cổng 20 MiB và kiểm tương thích ELF 16 KiB.
- v0.10 — Android giới hạn chỉ thị loại provider theo package ORT trong AAR, kiểm quyền/provider ở cả APK debug và từng ABI release. Hợp đồng audio, ngưỡng và API VAD giữ nguyên.

- v0.12 — Bổ sung cấu hình `PRECISE` để giảm báo nhầm và quy tắc gom câu để ứng dụng nhận audio hoàn chỉnh của từng lượt nói. Mặc định của hysteresis giữ nguyên.
- v0.11 — Android loại provider ORT theo tên lớp trong AAR để AGP dọn cả nút chỉ thị khỏi APK.

## Audio đầu vào
- Mono, 16 kHz, PCM 16-bit signed little-endian hoặc float32 trong [-1, 1].
- Thiết bị có mic khác tần số (44.1/48 kHz) phải resample về 16 kHz trước khi đưa vào VAD (việc này nằm ngoài lõi VAD, ở lớp audio của từng nền tảng).
- Android dùng FIR sinc cửa sổ Blackman, cutoff 7 kHz, với độ trễ nhóm `D = ceil(0,0015 × Fs)` mẫu nguồn (67 mẫu, khoảng 1,519 ms ở 44,1 kHz và 72 mẫu, 1,500 ms ở 48 kHz). `Fs` là tần số nguồn theo Hz. PCM16 ở 16 kHz đi thẳng qua bước chuẩn hóa, độ trễ nhóm bằng 0. Pha và lịch sử lọc được giữ giữa các chunk. Kết quả được giới hạn trong [-1, 1].
- Với `N` mẫu nguồn, Android xuất `floor(N × 16000 / Fs)` mẫu trong khi nhận dữ liệu. Nếu còn chu kỳ đầu ra chưa đủ, đệm zero nguồn để hoàn thành một mẫu khi EOF. Tổng số mẫu trước khi đệm frame là `ceil(N × 16000 / Fs)`. Khởi tạo lịch sử FIR bằng zero, giữ độ trễ nhóm trong tín hiệu đầu ra và dừng ở thời lượng stream. Phần đuôi đáp ứng FIR ngoài thời lượng này không được phát. Thời gian gom frame 32 ms và chi phí xử lý được tính riêng với độ trễ nhóm.

## Model ONNX
- Thư viện Android đóng gói `models/optimized/silero_vad_16k.onnx` dưới asset `silero_vad.onnx`. Đây là model FP32 chuyên biệt 16 kHz, không có input `sr`. Wrapper truyền hai input `input` (float32 `[1, 576]`, ghép 64 mẫu context và 512 mẫu frame) và `state` (float32 `[2, 1, 128]`). Hai output là `output` (float32 `[1, 1]`) và `stateN` (float32 `[2, 1, 128]`).
- SHA-256 model đóng gói: `4e3a3358bba74ff7cd2c9a34ad22104ffd74638d2e2d6802b5d8f38f3d88e39c`. SHA-256 model gốc: `f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31`. Gradle kiểm cả hai trước khi copy asset; CI kiểm nội dung AAR/APK và vector kiểm hash asset trên thiết bị.
- Model gốc vẫn được hỗ trợ. Khi dùng model gốc, wrapper cung cấp `sr = 16000` theo chữ ký model.
- Android dùng ONNX Runtime 1.32.0. SDK đặt `ORT_DISABLE_TELEMETRY=1` trước lần lấy `OrtEnvironment` đầu tiên trên Android, gọi `setTelemetry(false)` trước khi tạo session và loại provider tự khởi tạo telemetry bằng manifest AAR theo tên lớp `ai.onnxruntime.TelemetryInitializer`. Thiết lập áp dụng chung cho tiến trình. Host dùng ORT cho thành phần khác phải tắt telemetry trước mọi lần khởi tạo ORT. Xem [chính sách runtime 1.32.0](https://github.com/microsoft/onnxruntime/blob/v1.32.0/docs/Privacy.md).
- SDK xác minh tên input/output, kiểu tensor và số chiều khi khởi tạo. Các chiều động được chấp nhận nếu model chạy với shape theo hợp đồng. Model riêng do host cung cấp phải có nguồn tin cậy; hash ở trên chỉ áp dụng cho model trong repo.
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

Cấu hình có tên: `DEFAULT` (bảng trên), `PRECISE` (0,80 / 0,65, 3 frame, 4 frame), `SENSITIVE` (0,25 / 0,15, 3 frame, 15 frame). Cơ sở chọn `PRECISE` nằm ở [benchmarks.md](benchmarks.md).

Xác suất và hai threshold được biểu diễn ở độ chính xác IEEE 754 float32 trước khi so sánh trên mọi nền tảng.

## Gom câu

Mọi thời lượng làm tròn lên theo frame 32 ms. Mặc định: đệm trước 256 ms, đệm sau 192 ms, im lặng kết thúc 1.280 ms, dài tối đa 30.000 ms.

- Dùng ngưỡng và số frame bắt đầu của cấu hình VAD. Thời gian im lặng kết thúc thay cho min silence của cấu hình.
- Câu bắt đầu từ frame đầu của chuỗi đủ điều kiện, lùi thêm phần đệm trước nhưng không lấy lại audio đã thuộc câu trước.
- Khi im lặng được xác nhận, câu kết thúc sau frame cuối có p ≥ threshold kết thúc cộng phần đệm sau.
- Khi đạt độ dài tối đa, trả câu ngay và tiếp tục lượt nói ở frame kế. Phần còn lại không có tiếng nói thì bỏ.
- Khi stream kết thúc bình thường, trả câu đang mở. Khi stream lỗi, bỏ câu đang mở.
- Các câu không chồng nhau. Bản tham chiếu là `reference/utterances.py`, vector kiểm là `testvectors/utterances/segmenter.json`.

## API lõi (ngữ nghĩa, không phải chữ ký cụ thể)
- `init(modelPath, config)` — nạp model, tạo state.
- `process(frame) -> probability` — xử lý đúng một frame 512 mẫu, cập nhật state.
- `reset()` — xoá state và context về 0.
- `VadEventDetector.feed(probability) -> event?` — áp hysteresis.

Chữ ký cụ thể cho từng ngôn ngữ do task Android/iOS quyết định, nhưng ngữ nghĩa phải giống nhau.

## SDK Android (API 24+)

- Package API Android: `io.github.pnthang04.vad`.

- `SileroVad` sở hữu một stream. `process`, `reset` và `close` được tuần tự hóa nội bộ. Caller đưa frame đúng thứ tự thời gian và giữ nguyên mảng trong khi gọi. `close` đồng bộ, gọi lặp an toàn. Sau close, process/reset báo `IllegalStateException`. Frame sai báo `IllegalArgumentException`; lỗi tải/chạy/giải phóng model báo `VadInferenceException`. State/context chỉ được cập nhật khi inference thành công. `VadEventDetector.feed/reset` cũng được tuần tự hóa.
- `RealtimeVad.start()` chạy bất đồng bộ. Sau khi chấp nhận start, mỗi stream có đúng một lần `onStopped()`, kể cả khi lỗi hoặc dừng trong lúc khởi tạo. Start trùng trong lúc chạy/đang dừng hoặc sau close báo lỗi đồng bộ. `stop()` gửi yêu cầu dừng và xử lý hết PCM đã nhận, đệm zero frame cuối theo spec. `close()` gửi yêu cầu dừng tương tự và khóa start vĩnh viễn. Stop/close khi idle hoặc gọi lặp không phát callback bổ sung.
- `onFrame` chạy trên luồng inference, `onError` và `onStopped` chạy trên luồng capture. Callback cần trả về nhanh, tự chuyển cập nhật UI vào main thread. Nếu stream lỗi, onError được gọi trước onStopped; khi onStopped bắt đầu, model và mic đã được giải phóng. Có thể start lại từ onStopped nếu chưa close; callback stream mới đợi callback kết thúc stream cũ trả về. Không chờ đồng bộ onStopped từ bên trong callback.
- Host cần thời lượng chính xác có thể triển khai `VadFrameListener` với `onFrame(probability, event, processingTimeNanos, validSamples)`. `validSamples` thuộc 1..512, tính theo mẫu 16 kHz trước khi đệm frame cuối (sau resample và hoàn thành chu kỳ đầu ra tại EOF). Xác suất và sự kiện vẫn dựa trên đủ 512 mẫu. `VadListener` với callback ba tham số tiếp tục được hỗ trợ.
- `RealtimeVadException.code` phân biệt `CLOSED`, `ALREADY_RUNNING`, `INVALID_CONFIGURATION`, `PERMISSION_DENIED` (có thể xảy ra đồng bộ khi start), `MIC_UNAVAILABLE` (không mở được, dừng thu hoặc quá 2 giây không có mẫu), `MIC_UNVERIFIED` (API 29+, không xác minh được trạng thái thu trong 2 giây hoặc mất cấu hình thu sau khi đã xác minh), `MIC_SILENCED`, `AUDIO_ROUTE_CHANGED`, `AUDIO_READ_FAILED`, `QUEUE_OVERFLOW`, `MODEL_FAILED`, `CALLBACK_FAILED`, `AUDIO_FOCUS_LOST`, `INTERNAL_ERROR`. Callback giữ chữ ký `onError(Throwable)` để tương thích.
- Sau khi phát hiện thay đổi route hoặc lỗi đọc, SDK không phát thêm callback frame. Lỗi đọc đã xảy ra vẫn được báo nếu host đồng thời gọi stop/close, phần PCM đang chờ không được drain theo EOF bình thường. Một callback đã vào xử lý khi host yêu cầu ngắt focus hoặc queue bị tràn có thể hoàn tất trước onError; onStopped luôn theo sau việc kết thúc worker. Capture tiếp tục đọc trong lúc callback giữ khóa phát frame, kiểm tra lại policy ở vòng đọc kế tiếp và báo QUEUE_OVERFLOW nếu hàng đợi đầy. Host phải bảo đảm callback trả về để SDK giải phóng hoàn toàn model.
- Host cấp quyền RECORD_AUDIO, quản lý foreground và tự sở hữu audio focus phát âm thanh. SDK chỉ thu mic nên không lấy playback focus. Khi chính sách của host yêu cầu dừng do mất focus, gọi `interruptForAudioFocusLoss()` để kết thúc bằng lỗi; host quyết định khi nào start lại.
- SDK theo dõi quyền mic, trạng thái recorder, route input và mute hệ thống. API 29+ theo dõi client silenced qua recording configuration/callback, chỉ đưa PCM vào VAD sau khi xác nhận được capture. API 24–28 dựa vào trạng thái mic, quyền, mute và lỗi/timeout đọc từ OS. Không suy luận mic bị chiếm chỉ từ PCM bằng 0. Khi phát hiện gián đoạn, báo lỗi, bỏ phần PCM đang chờ xử lý và không đệm frame cuối; lần start tiếp theo tạo state/context/hysteresis mới. Việc phát hiện phụ thuộc thông tin Android cung cấp.

## Test vector
- Thư mục `testvectors/`: file WAV 16 kHz mono + file JSON gồm xác suất từng frame và các sự kiện mong đợi.
- Sinh bởi `reference/` (Python). Mọi nền tảng phải pass.

## Web Studio

- Web Worker dùng model 16 kHz đã kiểm SHA-256, giữ state và context riêng theo phiên. AudioWorklet lấy mẫu mic và trộn kênh về mono. Đầu vào FIR dùng PCM16 chuẩn hóa như Android.
- Khi ngừng thu bình thường, hoàn thành chu kỳ FIR và đệm frame cuối. Khi mất mic, chuyển tab xuống nền hoặc tràn hàng đợi, giải phóng mic, bỏ dữ liệu đang chờ và đặt lại trạng thái trước phiên sau.
- Có thể chỉnh thời gian giữ im lặng 32–1.920 ms và phần đệm hai đầu 0–480 ms. Các đoạn chồng nhau sau khi đệm được gộp lại.
- Khi đổi ngưỡng, tính lại đoạn từ xác suất đã lưu. Mốc đoạn lùi về đầu chuỗi frame đủ điều kiện. Mốc sự kiện là frame xác nhận. Khi EOF, đoạn đang mở kết thúc tại mẫu hợp lệ cuối cùng.

- Tệp WAV RIFF PCM 16-bit mono hoặc stereo, 16–192 kHz, tối đa 60 MiB và 15 phút. Kiểm trước khi đọc khối PCM. Phát bản gốc và xuất WAV cắt giữ nguyên số kênh và tần số lấy mẫu.
- Mở mic và chuẩn bị thu có thời hạn 20 giây. Worker có thời hạn lần lượt 15, 10 và 5 giây cho khởi tạo, xử lý khối và kết thúc. Hết hạn hoặc hủy phiên sẽ bỏ kết quả dở dang, giải phóng mic nếu đang thu và cho phép bắt đầu lại. JSON của phiên đã hoàn tất luôn xuất được, kể cả khi `segments` là mảng rỗng.
