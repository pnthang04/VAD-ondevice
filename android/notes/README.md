# Ghi chú giọng nói

App Android viết lại lời nói tiếng Việt thành chữ, chạy hoàn toàn trên máy. App cho thấy SDK làm được gì trong một sản phẩm thật: VAD cắt lời nói thành từng câu, bộ nhận dạng chỉ chạy khi có người nói.

- **Không có quyền mạng.** Hệ điều hành chặn app gửi dữ liệu ra ngoài. Ghi chú chỉ rời máy khi bạn bấm Chia sẻ.
- **Không lưu âm thanh.** Âm thanh nằm trong bộ nhớ cho đến khi câu được viết xong.
- **Sửa được ngay.** Ghi chú là văn bản thường, có thể gõ thêm trong lúc đang ghi.

<img src="../../docs/images/voice-notes.webp" width="480" alt="Danh sách ghi chú và một ghi chú đang mở">

## Cách hoạt động

```mermaid
flowchart LR
    Mic["Mic"] --> SDK["SDK VAD<br/>cấu hình SENSITIVE"]
    SDK -->|từng câu| Queue["Hàng đợi<br/>tối đa 5 phút lời nói"]
    Queue --> ASR["Zipformer tiếng Việt<br/>ONNX Runtime"]
    ASR --> Note["Ghi chú .txt"]
```

| Phần | Vai trò |
|---|---|
| `Dictation` | Nối mic, bộ nhận dạng và ghi chú. Sống cùng ứng dụng nên xoay màn hình không làm ngắt |
| `Transcriber` | Nhận dạng lần lượt từng câu trên một luồng riêng. Mic không bao giờ phải chờ |
| `ZipformerRecognizer`, `FilterBank` | Trích đặc trưng và giải mã bằng Kotlin, không cần thêm thư viện native |
| `NoteBook` | Mỗi ghi chú một tệp văn bản, ghi xong mới thay tệp cũ |

- Model nằm trong APK không nén và được ánh xạ thẳng vào bộ nhớ, nên app không chép thêm bản thứ hai ra máy.
- App nhả model khi ra nền và đã viết xong mọi câu.
- Câu kết thúc sau 1,28 giây im lặng, dài tối đa 15 giây. Trên 36 bản ghi dev, chờ 0,8 giây làm tỷ lệ sai từ tăng từ 6,1% lên 6,6%.

## Số đo trên emulator

CI đọc một đoạn ghi 48 giây gồm ba câu FLEURS qua đúng đường xử lý của app:

| | Android 7 và 15, x86_64 |
|---|---:|
| Tỷ lệ sai từ | 5,3% trên 94 từ |
| Nạp model | 0,6 đến 0,8 giây |
| Nhận dạng 32,5 giây lời nói | 1,3 đến 1,6 giây |
| RAM tăng thêm khi model đã nạp | 260 đến 280 MB |

Ba câu là quá ít để kết luận về độ chính xác. Con số đáng tin hơn là [phép đo trên 92 bản ghi](../../docs/benchmarks.md#tác-dụng-với-nhận-dạng-tiếng-việt). Emulator chạy trên máy chủ nên nhanh hơn điện thoại.

## Build

Cần JDK 17, Gradle 8.9 và Android SDK 35. Lần đầu Gradle tải model 77 MB về `data/asr` và kiểm SHA-256.

```sh
python reference/notes_fixture.py   # dữ liệu test, tải 215 MB ở lần đầu
cd android
gradle :notes:testDebugUnitTest :notes:assembleDebug
```

Test so đặc trưng và chữ của bản Kotlin với bản Python, chạy cả đoạn ghi qua VAD rồi nhận dạng, và lặp lại trên emulator Android 7 và 15.

## Giới hạn

- Chữ ra không có dấu câu, chữ số được viết bằng lời.
- App chỉ ghi khi đang mở trên màn hình.
- Nhạc to bằng giọng nói làm sai khoảng một phần ba số từ. [Số liệu](../../docs/benchmarks.md#tác-dụng-với-nhận-dạng-tiếng-việt)
- Chưa đo trên điện thoại thật.
