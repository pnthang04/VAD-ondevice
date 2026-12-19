# VAD on-device

Bộ phát hiện hoạt động giọng nói ưu tiên tiếng Việt, chạy offline với Silero VAD v5 và ONNX Runtime. Lõi nhận audio mono 16 kHz theo frame 512 mẫu (32 ms) và trả xác suất cùng sự kiện bắt đầu/kết thúc tiếng nói.

Android có thư viện Kotlin và app mẫu thu mic. iOS có gói Swift, còn chờ xác minh build và test trên macOS. Đánh giá tiếng Việt hiện dùng nhãn tổng hợp. Hiệu năng trên điện thoại thật và chất lượng theo nhãn thủ công chưa được đo.

## APK Android

Trong workflow Android, chọn lượt chạy thành công và tải artifact `vad-sample-debug`. [GitHub Actions](https://github.com/pnthang04/VAD-ondevice/actions/workflows/android.yml)

## Demo

Demo phát lại file giọng tiếng Việt từ bộ dữ liệu [FLEURS](https://huggingface.co/datasets/google/fleurs), giấy phép [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), trên máy ảo Android; đây không phải là bản thu từ mic.

![App ở trạng thái chờ](docs/images/app-idle.png)

![App đang nghe](docs/images/app-listening.png)

![Demo app](docs/images/app-demo.gif)

[Xem video demo](docs/images/app-demo.mp4) (video không có tiếng).

## Kiểm thử

Từ thư mục gốc, dùng Python 3.12 và cài thư viện trong `reference/requirements.txt`.

```sh
python -m pip install -r reference/requirements.txt
python -m pytest reference -q -p no:cacheprovider --basetemp data/pytest-reference
```

## Cấu trúc

- [Android](android/README.md), [iOS](ios/README.md) và [Python reference](reference/README.md).
- `models/` chứa model ONNX, `testvectors/` chứa vector đối chiếu và `data/` lưu dữ liệu cục bộ.
- [Hợp đồng kỹ thuật](docs/spec.md), [kiến trúc](docs/architecture.md), [lộ trình](docs/roadmap.md), [đánh giá](docs/evaluation.md), [dữ liệu](docs/data.md) và [phát hành](docs/releases.md).
