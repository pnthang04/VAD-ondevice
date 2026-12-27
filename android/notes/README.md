# Ghi chú giọng nói

App Android ghi bài giảng, cuộc họp rồi viết lại thành chữ tiếng Việt, chạy hoàn toàn trên máy. App cho thấy SDK làm được gì trong một sản phẩm thật: VAD tìm từng câu, nên bộ nhận dạng không phải chạy qua những khoảng lặng.

- **Ghi được khi tắt màn hình.** Trong lúc ghi có thông báo với nút Dừng. Khi cuộc gọi hoặc app khác chiếm mic, phần đã ghi được giữ, app tự ghi tiếp và đánh dấu đoạn bị thiếu.
- **Nghe lại từng câu.** Mỗi câu có mốc giờ. Chạm để nghe, giữ lâu để sửa.
- **Mở tệp có sẵn.** Nhận âm thanh hoặc video mà điện thoại giải mã được (M4A, MP3, WAV, MP4…), từ nút Mở tệp hoặc từ nút Chia sẻ của app khác.
- **Lấy ra được.** Chia sẻ chữ, hoặc lưu thành TXT, phụ đề SRT và âm thanh WAV.
- **Không có quyền mạng.** Hệ điều hành chặn app gửi dữ liệu ra ngoài. Bản ghi chỉ rời máy khi bạn chia sẻ hoặc lưu ra chỗ khác.
- **Bạn chọn có giữ âm thanh hay không.** Mặc định là giữ, khoảng 29 MB mỗi giờ. Tắt "Giữ âm thanh sau khi viết xong" thì app chỉ giữ chữ của các bản ghi sau đó.

<img src="../../docs/images/voice-notes.webp" width="480" alt="Danh sách ghi chú và một ghi chú đang mở">

## Cách hoạt động

```mermaid
flowchart LR
    Mic["Mic"] --> SDK["SDK VAD<br/>cấu hình SENSITIVE"]
    SDK -->|mọi frame| Disk["Âm thanh trên máy<br/>ADPCM 4 bit"]
    SDK -->|mốc từng câu| Log["Nhật ký bản ghi"]
    File["Tệp có sẵn"] --> Disk
    Disk --> Scribe["Zipformer tiếng Việt<br/>theo tốc độ của máy"]
    Log --> Scribe
    Scribe -->|chữ| Log
```

| Phần | Vai trò |
|---|---|
| `Recorder` | Ghi mọi frame xuống máy và đánh dấu từng câu. Tự nối lại khi mic bị chiếm |
| `Library`, `Adpcm` | Mỗi bản ghi một thư mục: âm thanh và một nhật ký chỉ ghi thêm |
| `Scribe` | Viết chữ lần lượt từng câu từ âm thanh đã lưu, làm tiếp việc dở khi app mở lại |
| `AudioFile` | Giải mã tệp bằng codec của điện thoại, đổi về 16 kHz bằng bộ lọc của SDK |
| `Punctuator` | Thêm dấu câu và viết hoa bằng model 9,4 MB của dự án. Câu trước được sửa lại khi câu sau cho biết thêm ngữ cảnh. [Cách đánh giá](../../docs/protocol.md#model-dấu-câu-và-viết-hoa) |
| `SpokenNumbers` | Đổi "hai mươi lăm phần trăm" thành "25%", cùng quy tắc với bản Python trong `reference/` |
| `WorkService` | Giữ app chạy khi tắt màn hình, trong lúc ghi và lúc viết nốt |
| `ZipformerRecognizer`, `FilterBank` | Trích đặc trưng và giải mã bằng Kotlin, không cần thêm thư viện native |

- **Ghi và viết chữ tách rời nhau.** Máy chậm thì chữ ra muộn hơn, nhưng âm thanh không mất và RAM không tăng theo độ dài bản ghi.
- **App bị tắt giữa chừng vẫn giữ được phần đã ghi.** Khối âm thanh được giao cho hệ điều hành ngay sau mỗi 32 ms. Lần mở sau, app tìm nốt các câu chưa đánh dấu rồi viết tiếp.
- **Nén âm thanh không làm nhận dạng kém đi.** Trên 43 bản ghi dev (3.698 từ), tỷ lệ sai từ là 6,5% với âm thanh đã nén và 6,6% với bản gốc.
- Câu kết thúc sau 1,28 giây im lặng, dài tối đa 15 giây. Trên 36 bản ghi dev, chờ 0,8 giây làm tỷ lệ sai từ tăng từ 6,1% lên 6,6%.
- Model nằm trong APK không nén và được ánh xạ thẳng vào bộ nhớ. App nhả model khi không còn việc.

## Số đo trên emulator

CI đọc một đoạn ghi 48 giây gồm ba câu FLEURS qua đúng đường xử lý của app:

| | Android 7 và 15, x86_64 |
|---|---:|
| Tỷ lệ sai từ | 5,3% trên 94 từ |
| Nạp model | 0,6 đến 0,8 giây |
| Nhận dạng 32,5 giây lời nói | 1,3 đến 1,6 giây |
| RAM tăng thêm khi model đã nạp | 230 đến 280 MB |
| Mở tệp M4A 48 giây, từ lúc chọn đến khi viết xong | 3,0 đến 4,3 giây |
| Ghi 20 giây khi app đã ẩn rồi tắt ngang app | Lấy lại đủ 20 giây, không thiếu đoạn nào |

Ba câu là quá ít để kết luận về độ chính xác. Con số đáng tin hơn là [phép đo trên 92 bản ghi](../../docs/benchmarks.md#tác-dụng-với-nhận-dạng-tiếng-việt). Emulator chạy trên máy chủ nên nhanh hơn điện thoại.

## Build

Cần JDK 17, Gradle 8.9 và Android SDK 35. Lần đầu Gradle tải model 77 MB về `data/asr` và kiểm SHA-256.

```sh
python reference/notes_fixture.py   # dữ liệu test, tải 215 MB ở lần đầu
cd android
gradle :notes:testDebugUnitTest :notes:assembleDebug
```

Test so đặc trưng và chữ của bản Kotlin với bản Python, giả lập mic bị ngắt, app bị tắt và bộ nhớ thiếu. Trên emulator Android 7 và 15, test mở một tệp M4A, viết chữ, nghe lại, xuất phụ đề, và ghi tiếp khi app đã ẩn.

## Giới hạn

- Dấu câu và chữ hoa do model đoán, nên vẫn có chỗ sai, nhất là khi nhận dạng sai chữ hoặc người nói ngắt giữa câu. Số từ 10 trở lên được viết bằng chữ số. Số một chữ số thường giữ nguyên, vì "năm" và "không" còn nghĩa khác.
- Một số hãng điện thoại tự tắt app chạy nền dù có thông báo. Khi đó bản ghi dừng ở lúc bị tắt.
- Nhạc to bằng giọng nói làm sai khoảng một phần ba số từ. [Số liệu](../../docs/benchmarks.md#tác-dụng-với-nhận-dạng-tiếng-việt)
- Chưa đo trên điện thoại thật.
