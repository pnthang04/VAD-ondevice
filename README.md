# VAD on-device

Dự án xây dựng bộ phát hiện hoạt động giọng nói chạy trực tiếp trên Android và iOS, ưu tiên tiếng Việt. Lõi dùng Silero VAD v5 qua ONNX Runtime; đầu vào là mono 16 kHz, xử lý frame 512 mẫu (32 ms) và trả xác suất cùng sự kiện bắt đầu/kết thúc tiếng nói. Audio không cần gửi lên máy chủ.

## Cấu trúc

- `core/spec.md`: hợp đồng audio, frame, ngưỡng và API.
- `models/`: model Silero ONNX.
- `reference/`: Python reference và công cụ tạo test vector.
- `testvectors/`: WAV và kết quả JSON dùng đối chiếu.
- `android/`: thư viện Kotlin và ứng dụng mẫu.
- `ios/`: gói Swift.
- `data/`, `docs/`: dữ liệu và tài liệu dự án.

## Nhánh phát triển

- `thang/dev/adr`: thư viện Android và CI Android.
- `thang/dev/fe`: ứng dụng mẫu Android, dựa trên `thang/dev/adr`.
- `thang/dev/ios`: iOS và CI iOS.
- `thang/dev/ml`: reference, dữ liệu và tài liệu.

## Python

Cần Python 3.10 trở lên và `models/silero_vad.onnx`. Từ thư mục gốc:

```sh
python -m pip install -r reference/requirements.txt
python -m pytest reference/test_reference.py
```

Tạo lại test vector bằng `python reference/make_testvectors.py`. Các WAV được tạo tổng hợp, không phải bản thu giọng nói.

## APK từ GitHub Actions

Mở workflow Android trong tab **Actions** của GitHub, chọn lần chạy thành công và tải artifact `vad-sample-debug`. Workflow cũng chạy pytest cho reference.

## Trạng thái

Reference Python có lệnh test và test vector tổng hợp. Android có workflow build/test được cấu hình; cần xem kết quả Actions để xác nhận lần chạy cụ thể. README Android yêu cầu xác nhận CI và cần thiết bị thật để đo độ trễ, CPU, pin, thử thu âm và đánh giá resample trên tiếng Việt. iOS workflow chạy build/test thủ công trên macOS; hiện chưa có xác nhận build, kết quả suy luận, độ khớp test vector hoặc chạy trên thiết bị iOS. Chưa có số đo hiệu năng thiết bị được ghi nhận; mục tiêu dưới 5 ms/frame trong PLAN.md vẫn là tiêu chí dự kiến, chưa đo.
