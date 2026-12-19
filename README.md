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

## Demo

![Minh họa xác suất VAD](docs/images/vad-demo.png)

Hình dùng một utterance tiếng Việt thật từ FLEURS `dev/10629394448273158255.wav`, giấy phép CC BY 4.0; các khoảng lặng được chèn thêm. Sóng âm, xác suất Silero và vùng phát hiện được tính từ model cùng hysteresis của reference (ngưỡng bật 0,50, tắt 0,35, im lặng tối thiểu 320 ms). Tạo lại bằng `python reference/make_demo_figure.py`.

Ảnh giao diện app sẽ được tạo bởi workflow demo; ảnh chụp trên máy ảo Android, không có tiếng nói đầu vào.

## Trạng thái

Android CI xanh và có APK debug từ workflow Android. iOS hiện chưa build được. Chưa có số đo hiệu năng trên thiết bị thật; mục tiêu dưới 5 ms/frame trong PLAN.md chưa được đo.
