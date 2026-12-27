<div align="center">
<img src="web/src/icon.svg" width="72" alt="">

# VAD on-device

**Biết khi nào người dùng đang nói, ngay trên điện thoại và trình duyệt.**<br>
Ưu tiên tiếng Việt. Không cần mạng, không gửi âm thanh đi đâu.

[![Android](https://github.com/pnthang04/VAD-ondevice/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/pnthang04/VAD-ondevice/actions/workflows/android.yml)
[![Web](https://github.com/pnthang04/VAD-ondevice/actions/workflows/web.yml/badge.svg?branch=main)](https://github.com/pnthang04/VAD-ondevice/actions/workflows/web.yml)
[![Phiên bản](https://img.shields.io/github/v/release/pnthang04/VAD-ondevice?include_prereleases&label=release)](https://github.com/pnthang04/VAD-ondevice/releases)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3ddc84)
[![Giấy phép MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

[**Dùng thử trên web**](https://pnthang04.github.io/VAD-ondevice/) · [Tải APK](https://github.com/pnthang04/VAD-ondevice/releases) · [Tích hợp SDK](docs/integration.md) · [Benchmark](docs/benchmarks.md) · [English](README.en.md)

<a href="https://pnthang04.github.io/VAD-ondevice/"><img src="https://raw.githubusercontent.com/pnthang04/VAD-ondevice/ci/demo-assets/docs/images/web-demo.gif" width="760" alt="VAD Studio phân tích giọng nói và cắt khoảng lặng trên trình duyệt"></a>
</div>

## Có gì trong dự án

| | |
|---|---|
| **SDK Android** | Kotlin, API 24+. Thu mic hoặc nhận PCM, trả xác suất, sự kiện và **nguyên câu nói đã cắt sẵn** để đưa vào nhận dạng giọng nói. |
| **Ghi chú giọng nói** | App Android dùng chính SDK này: ghi bài giảng, cuộc họp cả khi tắt màn hình hoặc mở tệp có sẵn, rồi viết thành chữ tiếng Việt có dấu câu ngay trên máy. Chạm một câu để nghe lại. Không xin quyền mạng. [Chi tiết](android/notes) |
| **VAD Studio** | Web app cài được, chạy ngoại tuyến. Cắt khoảng lặng, xuất WAV, JSON, SRT. |
| **Đánh giá** | Đo trên nhãn người gán, so với TEN VAD và WebRTC, chạy lại được trên CI. |
| **Phát hành** | Mỗi tag tự kiểm thử trên Android 7, 10 và 15, rồi đăng AAR, APK, checksum và kho Maven. |

## Tích hợp trong hai phút

```kotlin
// settings.gradle.kts, trong dependencyResolutionManagement.repositories
maven("https://pnthang04.github.io/VAD-ondevice/maven")

// app/build.gradle.kts
implementation("io.github.pnthang04.vad:vad:1.6.0-alpha.1")
```

```kotlin
val vad = RealtimeVad(context, object : VadUtteranceListener {
    override fun onUtterance(utterance: Utterance) {
        // Mono 16 kHz, có đệm trước và sau câu. Đưa thẳng vào bộ nhận dạng giọng nói.
        recognizer.transcribe(utterance.samples)
    }
    override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) = Unit
    override fun onError(error: Throwable) = Unit
    override fun onStopped() = Unit
}, VadConfig.SENSITIVE)

vad.start() // sau khi có quyền RECORD_AUDIO
```

Callback chạy trên luồng nền của SDK và cần trả về nhanh, nên chuyển việc nhận dạng sang luồng khác. `VadConfig.PRECISE` giảm báo nhầm, `VadConfig.SENSITIVE` giảm bỏ sót. Thời gian im lặng để kết thúc câu mặc định là 1,28 giây và chỉnh được. [Hướng dẫn đầy đủ](docs/integration.md)

## Kết quả

![So sánh F1 và tỷ lệ báo nhầm trên 19 video tiếng Việt](docs/images/vad-comparison.svg)

Trên 19 video tiếng Việt có nhãn người gán, model đạt F1 cao nhất và báo nhầm thấp nhất trong ba bộ đã thử. Tập này nhỏ và khoảng tin cậy của F1 còn chồng nhau. Ở bản ghi phòng họp tiếng Anh, TEN VAD tốt hơn. Phần báo nhầm còn lại hầu hết là lệch mép nhãn, nằm trong 200 ms quanh lời nói.

**Chọn mức báo nhầm.** Cấu hình `PRECISE` được chọn trên các tập không có tiếng Việt, rồi mới chấm trên tập tiếng Việt:

| Cấu hình | F1 | Bỏ sót | Báo nhầm |
|---|---:|---:|---:|
| `DEFAULT` | 93,3% | **1,6%** | 56,6% |
| `PRECISE` | **93,7%** | 6,1% | **29,3%** |

Báo nhầm ở đây gồm cả 320 ms mà `DEFAULT` cố ý giữ sau mỗi câu. `PRECISE` hợp khi cần biết chính xác lúc bắt đầu và kết thúc. Nếu lấy nguyên câu, hai cấu hình gần như nhau: cả hai đều giữ ít nhất 99,9% tiếng nói có nhãn.

**Khi ghép với nhận dạng giọng nói tiếng Việt**, đo trên 74 phút lời nói và 103 phút không có lời nói:

| | Không VAD | `SENSITIVE` |
|---|---:|---:|
| Từ bị bịa mỗi phút khi chỉ có tiếng ồn | 4,46 | **0,15** |
| Audio phải nhận dạng khi chỉ có tiếng ồn | 100% | **2,1%** |
| Tỷ lệ sai từ, giọng sạch | 8,0% | **6,8%** |
| Tỷ lệ sai từ, nhạc to bằng giọng | **29,7%** | 31,5% |

Đổi lại, khi nhạc to thì VAD cắt mất một phần lời nói. Nên dùng `SENSITIVE` cho nhận dạng vì nó cắt ít hơn `DEFAULT`.

**Dấu câu và chữ hoa** trong app ghi chú do một model 9,4 MB của dự án thêm vào. So với một model đa ngữ 268 MB, trên văn bản chưa dùng để huấn luyện:

| F1, dấu câu / chữ hoa | Model của dự án | Model 268 MB |
|---|---:|---:|
| Văn bản web (FineWeb-2) | **0,763 / 0,857** | 0,717 / 0,815 |
| Tin tức và du lịch (FLORES-200) | 0,762 / 0,869 | **0,782 / 0,876** |

Model học từ FineWeb-2 nên có lợi thế ở dòng đầu. Lần huấn luyện đầu tiên không đạt điều kiện đặt trước, [xem cả hai vòng](docs/protocol.md#model-dấu-câu-và-viết-hoa).

[Số liệu, cách đo và lệnh chạy lại](docs/benchmarks.md)

## Cách hoạt động

```mermaid
flowchart LR
    Mic["Mic"] --> FIR["Lọc và đưa về 16 kHz"]
    FIR --> Model["Silero VAD<br/>32 ms mỗi frame"]
    Model --> Hys["Ngưỡng bắt đầu, kết thúc"]
    Hys --> Seg["Gom câu, thêm đệm"]
    Hys --> Events["Xác suất, sự kiện"]
    Seg --> Utt["Câu nói hoàn chỉnh"]
```

- **Model nhỏ hơn 43%.** Giữ riêng nhánh 16 kHz của Silero VAD v5, còn 1,25 MB, kết quả khớp model gốc trên 153.960 frame đã đo.
- **Cùng kết quả trên mọi nền tảng.** Python, Kotlin và JavaScript kiểm theo cùng bộ test vector.
- **Bền khi mic gặp sự cố.** Mất quyền, đổi tai nghe, ứng dụng khác chiếm mic đều có mã lỗi riêng và giải phóng tài nguyên.
- **Bộ nhớ có giới hạn.** Hàng đợi, lịch sử và độ dài câu đều có trần. CI chạy thử 100 vòng thu và dừng để phát hiện rò rỉ.

[Kiến trúc](docs/architecture.md) · [Đặc tả](docs/spec.md)

## Giới hạn

- **Chưa đo trên điện thoại thật.** Kiểm thử Android chạy trên emulator, nên chưa có số về độ trễ, pin và CPU của máy thật. App mẫu có màn hình **Kiểm tra máy** để tự đo độ trễ, CPU và RAM trong khoảng 35 giây.
- Model là Silero VAD đã huấn luyện sẵn, được tối ưu và đóng gói lại. Dự án đã thử tinh chỉnh để nghe tốt hơn trong nền ồn. Trên 80 video chưa dùng, bản này bỏ sót ít hơn 24,0%, dưới mức 30% đặt ra trước khi huấn luyện, nên **không được đưa vào sản phẩm**. [Kết quả đầy đủ](docs/protocol.md#kết-quả-trên-tập-test)
- Khi nhạc to bằng giọng nói, Silero bỏ sót 18,9% lời nói tiếng Việt, so với 4,4% khi giọng sạch.
- VAD không phân biệt người dùng với người nói bên cạnh.
- APK ký bằng khóa thử nghiệm. Bản iOS chưa được kiểm chứng.

## Phát triển

```sh
python -m pip install -r reference/requirements.txt
python -m pytest reference -p no:cacheprovider   # model và thuật toán tham chiếu
node --test web/test/*.test.mjs                  # web
cd android && gradle :vad:testDebugUnitTest      # SDK, cần JDK 17 và Android SDK 35
```

| Thư mục | Nội dung |
|---|---|
| [`android/`](android) | SDK, app mẫu, app ghi chú và kiểm thử trên thiết bị |
| [`web/`](web) | VAD Studio |
| [`reference/`](reference) | Thuật toán tham chiếu, đánh giá và benchmark |
| [`testvectors/`](testvectors) | Dữ liệu kiểm chung cho các nền tảng |
| [`docs/`](docs) | Tích hợp, kiến trúc, đặc tả, đánh giá, [lộ trình](docs/roadmap.md) |

Muốn góp sức, xem [CONTRIBUTING.md](CONTRIBUTING.md).

## Giấy phép

Mã nguồn theo [MIT](LICENSE). Silero VAD và ONNX Runtime có giấy phép MIT riêng, model nhận dạng trong app ghi chú theo Apache-2.0. [Thông báo bên thứ ba](docs/third-party-licenses.md) · [Nguồn dữ liệu](docs/data.md)
