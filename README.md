# VAD on-device

SDK Android phát hiện khi nào có tiếng nói, ưu tiên tiếng Việt. Silero VAD chạy ngay trên CPU thiết bị để trả xác suất theo từng frame và sự kiện bắt đầu hoặc kết thúc tiếng nói. Audio được xử lý cục bộ, kể cả khi mất mạng.

[![CI Android và Python](https://github.com/pnthang04/VAD-ondevice/actions/workflows/android.yml/badge.svg)](https://github.com/pnthang04/VAD-ondevice/actions/workflows/android.yml)
[![Giấy phép MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**Điểm chính**

- **SDK Kotlin cho Android API 24+.** Có API thu mic và API nhận PCM từ ứng dụng, kèm app mẫu hiển thị xác suất, trạng thái và thời gian xử lý.
- **Có đường kiểm chứng từ Python đến Android.** Workflow chạy kiểm thử Python, JVM và instrumentation trên emulator API 24/29/35, đối chiếu test vector và kiểm tra bản đóng gói R8.
- **Đã đo trên tiếng Việt.** Cấu hình mặc định đạt F1 91,32% trên ViYT-Diar nhưng báo speech ở 63,12% số frame được gán nhãn non-speech. Chưa thử nghiệm trên điện thoại thật. [Báo cáo đánh giá](docs/evaluation.md)

## Demo

![App Android hiển thị trạng thái và xác suất khi phát lại giọng tiếng Việt](docs/images/app-demo.gif)

Demo phát lại audio FLEURS tiếng Việt trên emulator. [Video không tiếng](docs/images/app-demo.mp4) · [Nguồn và giấy phép dữ liệu](docs/data.md)

## Bắt đầu nhanh

**Thử APK.** Xem [GitHub Releases](https://github.com/pnthang04/VAD-ondevice/releases) để tải bản alpha khi phát hành. Trong workflow **Android and reference tests**, cũng có thể mở lượt chạy có artifact `vad-sample-debug`, giải nén và cài `sample-debug.apk`. APK alpha là bản debug để thử nghiệm. Mở app, cấp quyền mic rồi bấm **Bắt đầu**. [GitHub Actions](https://github.com/pnthang04/VAD-ondevice/actions/workflows/android.yml)

**Build từ mã nguồn.** Clone repo rồi chạy lệnh dưới đây trong môi trường đã có JDK 17, Gradle 8.9, Android SDK platform 35 và Build Tools 34.0.0. [Hướng dẫn Android](android/README.md)

```sh
git clone https://github.com/pnthang04/VAD-ondevice.git
cd VAD-ondevice/android
gradle :sample:assembleDebug
```

APK nằm tại `sample/build/outputs/apk/debug/sample-debug.apk`.

**Tích hợp Kotlin.** Sau khi thêm SDK từ artifact `vad-maven`, dùng đoạn dưới đây nếu ứng dụng đã có audio mono 16 kHz. Mỗi phần tử của `frames` là một `FloatArray` gồm đúng 512 mẫu liên tiếp trong khoảng [-1, 1]. Tạo một detector và một phiên model cho mỗi stream. [Cấu hình Gradle và API thu mic](docs/integration.md)

```kotlin
import android.content.Context
import io.github.pnthang04.vad.SileroVad
import io.github.pnthang04.vad.VadEvent
import io.github.pnthang04.vad.VadEventDetector

fun detectSpeech(context: Context, frames: Sequence<FloatArray>) {
    val detector = VadEventDetector()
    SileroVad.fromAsset(context.assets, "silero_vad.onnx").use { vad ->
        for (frame in frames) {
            val probability = vad.process(frame)
            when (detector.feed(probability)) {
                VadEvent.SpeechStart -> println("Speech started")
                VadEvent.SpeechEnd -> println("Speech ended")
                null -> Unit
            }
        }
    }
}
```

## Kiến trúc

```mermaid
flowchart LR
    Mic["Mic · AudioRecord PCM16 mono"] --> Queue["Hàng đợi PCM có giới hạn"]
    Queue --> FIR["FIR khi đổi tần số · 16 kHz"]
    FIR --> Frame["Frame 512 mẫu · 32 ms"]
    Frame --> Model["Silero VAD FP32 · ONNX Runtime CPU"]
    Model --> Hys["Hysteresis"]
    Model --> Output["Callback · xác suất và sự kiện"]
    Hys --> Output
```

- **Model FP32 chuyên biệt 16 kHz.** Bản Android giữ nhánh 16 kHz của Silero, giữ state và 64 mẫu context giữa các frame. File model giảm từ 2.204.103 xuống 1.250.150 byte. Xác suất và sự kiện khớp với model gốc trên 153.960 frame FLEURS + ESC-10 đã đo trên PC. [Khảo sát model](docs/evaluation.md)
- **FIR polyphase streaming.** Lọc thông thấp trước khi hạ mẫu từ 44,1/48 kHz để hạn chế alias, duy trì pha và lịch sử giữa các chunk. PCM 16 kHz đi thẳng qua bước chuẩn hóa. [Hợp đồng audio](docs/spec.md)
- **Hysteresis theo thời gian.** Bắt đầu khi xác suất ≥ 0,50 trong 3 frame (96 ms), kết thúc khi xác suất < 0,35 trong 10 frame (320 ms). Đây là thời gian xác nhận của detector. Độ trễ từ mic đến callback còn gồm thu âm, gom frame và xử lý. [Luồng Android và vòng đời SDK](docs/architecture.md)
- **Đánh giá theo frame và theo đoạn.** Báo cáo giữ riêng cấu hình mặc định và cấu hình nhạy đã chọn trên dev, kèm đối chứng RMS, khoảng tin cậy theo file và độ lệch biên đầu/cuối. [Phương pháp đánh giá](docs/evaluation.md)

## Kết quả và giới hạn

Kết quả dưới đây lấy từ lượt đánh giá chuẩn 20/12/2026 với cấu hình mặc định. Chất lượng được chấm offline bằng Python trên WAV. Báo cáo lượt này ghi lệnh chạy trong venv Windows và chưa ghi cấu hình phần cứng. Phép đo độ trễ model bên dưới có máy đo riêng.

| Bộ dữ liệu | Nguồn nhãn | Audio / non-speech | F1 | Miss | FAR |
|---|---|---:|---:|---:|---:|
| ViYT-Diar tiếng Việt, 20 video | Tác giả gán tay theo người nói, sau đó hợp nhất các vùng speech | 20,83 / 4,44 phút | 91,32% | 1,60% | **63,12%** |
| FLEURS tiếng Việt sạch, 24 WAV | Mốc tự động từ RMS và khoảng lặng chèn khi ghép câu | 16,42 / 1,53 phút | 84,24% | 27,16% | 0,87% |

FAR là tỷ lệ frame non-speech bị báo là speech. Trên ViYT-Diar, FAR tăng lên **76,78%** với cấu hình nhạy. Tập này chỉ có khoảng 4,44 phút non-speech và các mốc nhãn công bố chưa được nghe kiểm lại. Khoảng lặng chèn trong FLEURS tạo điều kiện đo dễ hơn. [Số liệu đầy đủ và khoảng tin cậy](docs/evaluation.md)

Trên PC Windows 11 x64, Ryzen 5 5600H, ONNX Runtime CPU một luồng, model 16 kHz FP32 có p95 **0,314 ms/lần suy luận**, chỉ tính `session.run`. **Chưa thử trên điện thoại thật**, nên chưa có số đo độ trễ đầu-cuối, CPU, RAM hoặc pin trên thiết bị mục tiêu. [Thiết lập benchmark](docs/evaluation.md)

CI emulator API 35 đã đo APK debug universal **145,88 MiB**, APK release universal 57,38 MiB và APK release theo ABI 13,07–16,92 MiB (ARM64 14,29 MiB). Bản alpha dự kiến cung cấp APK debug universal. Đây là kích thước tệp APK của một lượt CI trước, kích thước cài đặt thực tế còn chờ đo. [Kết quả CI](docs/roadmap.md#rà-lại-ci-api-24-run-50596682710)

## Cấu trúc repo

| Đường dẫn | Nội dung |
|---|---|
| [android/vad](android/vad) · [android/sample](android/sample) | SDK Kotlin và app mẫu |
| [reference](reference) · [testvectors](testvectors) | Pipeline Python, công cụ đánh giá và vector đối chiếu |
| [models](models) | Model ONNX gốc và bản FP32 chuyên biệt 16 kHz |
| [ios](ios) | Gói Swift, chờ xác minh build và kiểm thử trên macOS |
| [docs](docs) · [.github/workflows](.github/workflows) | Đặc tả, hướng dẫn tích hợp, báo cáo và CI |

## Tái lập

Từ thư mục gốc, dùng Python 3.12 trong môi trường ảo để chạy kiểm thử tham chiếu. Hai lệnh đầu dùng model và fixture trong repo. Lệnh cuối cần chuẩn bị WAV, nhãn và kết quả đầu vào theo tài liệu dữ liệu và báo cáo đánh giá.

```sh
python -m pip install -r reference/requirements.txt
python -m pytest reference -q -p no:cacheprovider --basetemp data/pytest-reference
python -B reference/standard_eval.py
```

Báo cáo chuẩn được ghi vào `data/human_vad/standard_results.json` trên máy chạy. Với Android, xem kết quả JVM, emulator và kiểm tra đóng gói của commit tương ứng trong CI. [Chuẩn bị dữ liệu](docs/data.md) · [Tái lập đánh giá](docs/evaluation.md) · [Workflow](.github/workflows/android.yml)

## Lộ trình

1. Ổn định SDK Android, thử trên máy thật, làm bản web và thiết lập CD cho bản phát hành.
2. Đo khả năng phát hiện hết lượt nói tiếng Việt trên bản thu điện thoại có nhãn.
3. Giảm báo nhầm và công bố số trước/sau trên tập giữ riêng.
4. Phân phối qua JitPack và npm, so sánh với VAD khác, viết trang model và bài kỹ thuật.

[Tiêu chí đạt từng đợt](docs/roadmap.md#kế-hoạch-bốn-đợt)

## Giấy phép và ghi công

Mã nguồn dự án theo MIT. Model Silero VAD của Silero Team và ONNX Runtime của Microsoft có giấy phép MIT riêng. Demo dùng giọng tiếng Việt từ FLEURS (CC BY 4.0). [Giấy phép dự án](LICENSE) · [Thông báo bên thứ ba](docs/third-party-licenses.md) · [Ghi công dữ liệu](docs/data.md)
