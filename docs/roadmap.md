# Roadmap sản phẩm VAD on-device

## Hiện trạng (24/12/2026)

| Đợt | Đã có | Còn thiếu |
|---|---|---|
| 1. Nền sản phẩm | SDK, app mẫu, web, CI/CD, v1.1.0-alpha.1 đã phát hành | Thử trên máy thật |
| 2. Hết lượt nói | Kết thúc câu theo thời gian im lặng, chỉnh được. Đã đo Smart Turn trên tiếng Việt và không tích hợp vì kém hơn cách này | Bản thu điện thoại có nhãn |
| 3. Giảm báo nhầm | Cấu hình `PRECISE`, báo nhầm trên ViYT-Diar từ 56,6% xuống 29,3% | Mục tiêu ≤ 15% trên tập điện thoại |
| 4. Phân phối | Kho Maven công khai, so sánh với TEN VAD và WebRTC | npm, trang model, bài kỹ thuật |

## Nghe tốt hơn trong nền ồn

Rà nhãn và đo lại ngày 24/12/2026 cho thấy Silero gần như không báo nhầm vì tiếng ồn hay nhạc, nhưng bỏ sót nhiều lời nói khi nền to bằng giọng. Vì vậy hướng chính chuyển từ giảm báo nhầm sang **giảm bỏ sót khi nền ồn**.

**Vòng 1, đã xong: không đạt.** [Tinh chỉnh Silero](../reference/finetune.py) theo cách model gốc nghe bản sạch để làm đáp án. Trên 80 video test, bỏ sót khó giảm 24,0% trong khi điều kiện khóa trước là 30%. [Kết quả](protocol.md#kết-quả-trên-tập-test). Sản phẩm giữ nguyên Silero.

**Lọc ồn, đã thử: không đạt.** [Kết quả](benchmarks.md#có-nên-lọc-ồn-trước-khi-nhận-dạng): lọc trước khi nhận dạng làm sai nhiều hơn, chỉ lọc cho VAD giảm được nhiều nhất 8% số từ sai so với điều kiện 10%.

**Tác dụng với nhận dạng tiếng Việt, đã đo.** [Kết quả](benchmarks.md#tác-dụng-với-nhận-dạng-tiếng-việt): cấu hình `SENSITIVE` có sẵn cho WER ngang bản tinh chỉnh khi có nhạc, và phần lớn lỗi khi nền to đến từ bộ nhận dạng. Vì vậy **không mở vòng 2 huấn luyện** cho đến khi dữ liệu điện thoại thật cho thấy cần.

Việc tiếp theo:

1. Đo trên điện thoại thật bằng màn hình **Kiểm tra máy** của app mẫu, ít nhất ba máy.
2. Cho người thật dùng [app ghi chú giọng nói](../android/notes/README.md), ghi lại lỗi và câu bị viết sai. App đã chạy được trên emulator.
3. Thu tập giọng nói bằng điện thoại. Đây cũng là tập test mới nếu sau này huấn luyện tiếp.

PyTorch và `onnx` chỉ dùng trên CI hoặc Colab để huấn luyện, không nằm trong SDK, app hay bản web.

## Kế hoạch bốn đợt

Các điều kiện dưới đây là tiêu chí nghiệm thu dự kiến. Đợt 1 phát hành bản thử nghiệm để lấy phản hồi tích hợp. Chất lượng phát hiện lượt nói và mức báo nhầm được nghiệm thu ở đợt 2–3 trước khi mở rộng phân phối ở đợt 4.

| Đợt | Phạm vi | Tiêu chí đạt |
|---|---|---|
| 1. Nền sản phẩm | Làm chắc SDK và app Android, làm bản web chạy VAD ngay trong trình duyệt, thiết lập CD và phát hành bản thử nghiệm có phiên bản. | CI xanh trên API 24/29/35, kiểm thử bản R8 và tích hợp AAR vào host sạch đạt. APK cài được và qua smoke thu/dừng mic, từ chối quyền và chạy offline trên ít nhất một máy thật. Bản web chạy một WAV mẫu với kết quả khớp vector theo dung sai của spec. CD thử trên `thang/dev/cd`, tạo GitHub Release kèm AAR/APK debug, metadata và checksum từ tag sau khi các cổng Android/reference đạt. Workflow Web triển khai Pages từ `main` sau khi kiểm thử đạt. Bản phát hành có hướng dẫn cài và giới hạn đã biết. |
| 2. Phát hiện hết lượt nói tiếng Việt | Định nghĩa mốc người dùng nhường lượt, thu mẫu điện thoại và gán nhãn khi có ngập ngừng, khoảng nghỉ nội lượt hoặc ngắt lời. | Có hướng dẫn gán nhãn và tập giữ riêng theo người nói. Đo từ mốc hết lượt đến callback trên máy thật, báo cáo p50/p95, tỷ lệ kết thúc sớm, tỷ lệ bỏ sót và số mẫu theo tình huống. Khóa tiêu chí trước khi chấm, dùng p95 ≤ 800 ms ở mục 2 làm mục tiêu đề xuất cho các lượt ghép đúng, đồng thời áp dụng ngưỡng kết thúc sớm và bỏ sót đã chốt trên dev. Công bố baseline và kết quả của cấu hình chọn. |
| 3. Giảm báo nhầm | Phân tích các đoạn false positive trên dev và chọn cấu hình xử lý. Giữ tập nghiệm thu riêng theo người nói và nguồn thu. | Công bố FAR, Miss, F1, báo giả/phút và độ trễ hết lượt trước/sau trên cùng tập chưa dùng để chỉnh. Báo số phút non-speech, số mẫu từng nhóm và độ bất định. FAR giảm so với baseline và đạt mục tiêu ≤ 15% trên tập điện thoại ở mục 2, đồng thời giữ Miss và độ trễ trong ngưỡng nghiệm thu đã khóa. |
| 4. Phân phối | Đưa SDK Android lên JitPack, gói web lên npm, so sánh với VAD khác, tạo trang model Hugging Face và viết bài kỹ thuật. | Hai dự án mẫu sạch cài được bản ghim phiên bản từ JitPack và npm. Có phép so sánh với ít nhất một VAD khác trên cùng tập test, quy tắc chấm và môi trường đo, ghi cấu hình từng hệ thống. Trang model ghi nguồn upstream, phiên bản, giấy phép, cách dùng và giới hạn. Bài viết công bố phương pháp, kết quả và cách tái lập. |

## 1. Định hướng

- **Giả định sản phẩm:** SDK VAD cho lập trình viên tích hợp vào ứng dụng ghi chú giọng nói, điều khiển bằng giọng nói hoặc hội thoại. App mẫu Android giúp thử trực tiếp và chẩn đoán chất lượng. SDK phát hiện mọi giọng nói nghe được, kể cả giọng nền. Phạm vi đầu tiên là tiếng Việt, chạy foreground, offline hoàn toàn.
- **Giả định nền tảng:** Android trước (API 24 hiện tại, ưu tiên máy arm64 phổ thông và tầm trung), cung cấp AAR và APK mẫu. iOS triển khai sau khi Android đạt chất lượng sản phẩm. Người dùng cần xác nhận phân khúc thiết bị, hình thức phân phối và trường hợp sử dụng chính.
- Giữ hợp đồng [docs/spec.md](spec.md): mono 16 kHz, frame 512 mẫu/32 ms, xác suất và sự kiện bắt đầu/kết thúc speech, state/context theo stream. Giữ mặc định 0,50/0,35, min speech 96 ms, min silence 320 ms cho đến khi có bằng chứng trên nhãn thủ công. Mọi thay đổi hợp đồng cần ghi Changelog và đồng bộ reference, Android, iOS cùng test vector liên quan.

### Hiện trạng

- [v1.0.0](releases.md#v100--proof-of-concept) là POC. Android hiện có mã thu mic, FIR resample, model 16 kHz chuyên biệt, API vòng đời và lỗi có kiểu, app mẫu, test JVM/instrumentation và workflow CI. Ứng viên [v1.1.0-alpha.1](releases.md) được cấu hình tại `io.github.pnthang04.vad:vad:1.1.0-alpha.1`; app mẫu dùng `versionName = 1.1.0-alpha.1`, `versionCode = 2`. Workflow Android tạo artifact `vad-maven`, `vad-sample-debug` và APK release theo ABI. CD cho bản alpha đã được cấu hình, chờ chạy thử và phát hành từ tag. Run 50596682710 đã qua API 29/35, cần CI mới xác minh API 24 và thử trên thiết bị thật.
- [Đánh giá tiếng Việt](evaluation.md) ghi nhận 32 test Python đạt. F1 trên nhãn tổng hợp là 84,58% với mặc định và 89,65% với cấu hình 0,25/0,15/480 ms, kèm đánh đổi FAR tăng từ 1,45% lên 10,20%. Delay thay đổi nhiều theo cách chọn biên RMS. Lượt đánh giá chuẩn ngày 20/12 có nhãn diarization do người gán trên ViYT-Diar. FAR mặc định 63,12%, cấu hình nhạy 76,78% trên khoảng 4,44 phút non-speech. Cần nghe lại nhãn và thu test đại diện điện thoại, chưa đo hiệu năng thiết bị.
- [Khảo sát resampler](evaluation.md#khảo-sát-resampler-android) cho thấy tín hiệu 12 kHz ở 48 kHz bị alias xuống 4 kHz với suy giảm −9,54 dB (box) và −71,41 dB (FIR đối chứng) trong mô phỏng Python. FIR streaming đã được triển khai trong Android, cần CI xác minh và đo chất lượng/chi phí trên thiết bị thật.

### Công nghệ

| Hạng mục | Chọn | Lý do |
|---|---|---|
| Model | Silero VAD (ONNX, MIT) | Nhỏ (~2 MB), chính xác, chạy tốt trên CPU di động |
| Runtime | ONNX Runtime Mobile | Có SDK cho cả Android và iOS |
| Android | Kotlin | Ngôn ngữ chính của Android |
| iOS | Swift | Ngôn ngữ chính của iOS |
| Chuẩn kiểm thử | Python reference + test vector | Đảm bảo Android/iOS cho kết quả khớp nhau |

Mục tiêu parity Android/iOS là sai khác xác suất dưới 1e-3 trên test vector.

## 2. Tiêu chí Android dùng được

Các con số dưới đây là **mục tiêu nghiệm thu đề xuất**, chờ người dùng xác nhận và hiệu chỉnh dựa trên baseline. Chưa có kết quả đo đủ để khẳng định bất kỳ mục tiêu sản phẩm nào đã đạt. Ngưỡng được khóa trước khi chấm tập test độc lập.

| Chỉ số | Mục tiêu đề xuất và phép đo |
|---|---|
| Dữ liệu | Tối thiểu 30 người nói (mỗi giọng Bắc/Trung/Nam ≥ 10), 180 phút bản thu điện thoại có nhãn thủ công, ≥ 25% thời lượng non-speech. Test giữ riêng ≥ 10 người và ≥ 60 phút, đủ ba vùng giọng, phòng yên, quán cà phê, đường phố, có bản chỉ chứa tiếng nền. |
| Độ chính xác | Trên test giữ riêng, F1 theo frame ≥ 0,85, Miss = FN/(TP+FN) ≤ 15%, FAR = FP/(FP+TN) ≤ 15%, phát hiện ≥ 95% vùng speech. Báo cáo cả micro toàn tập, theo vùng giọng, môi trường và số mẫu từng nhóm. Miss/FAR từng nhóm chính ≤ 25% (chỉ tính khi có mẫu số; thiếu mẫu phải thu bổ sung). |
| Độ trễ | Model + hysteresis p95 < 5 ms/frame trên máy tầm trung (mục tiêu trong docs/roadmap.md); tổng xử lý resample + inference + hysteresis p99 < 32 ms trên mọi máy mục tiêu, không tràn hàng đợi. Từ onset/offset nhãn thủ công đến callback thật, p95 bắt đầu ≤ 300 ms, kết thúc ≤ 800 ms, trong các vùng ghép đúng sự kiện và chưa kết thúc stream. Báo cáo thêm vùng bị bỏ sót, khởi phát sớm và báo nhầm; không bỏ các lỗi đó khỏi chỉ số chính xác. |
| CPU/RAM | Khi chạy liên tục 30 phút, CPU tiến trình trung bình ≤ 15% công suất một lõi trên máy tầm trung và ≤ 25% trên máy phổ thông. RAM PSS tăng ≤ 100 MiB so với tiến trình host khi tắt VAD, không tăng dần sau các chu kỳ start/stop. |
| Pin | Chạy A/B ít nhất 3 lần, mỗi lần 60 phút, cùng máy, mức sáng, mạng, nhiệt độ, âm thanh và cấu hình nguồn. Độ hao trung bình của mic + VAD tăng ≤ 3 điểm phần trăm dung lượng pin/giờ so với host idle tương ứng, báo cáo độ phân giải và phương sai phép đo. |
| Kích thước | Phần tăng kích thước tải xuống của bản release ARM64 (model + runtime + SDK) ≤ 20 MiB so với cùng host không VAD. Báo cáo riêng AAR, APK/AAB theo ABI và dung lượng cài đặt. |
| Ổn định | 0 crash/ANR, 0 lỗi stream ngoài kịch bản lỗi chủ động, 0 mất frame không báo lỗi trong 100 vòng start/stop và 2 giờ chạy liên tục trên mỗi máy mục tiêu. Test từ chối/thu hồi quyền mic, mic bận, đổi nguồn audio, đưa app ra nền, dừng giữa frame và giải phóng tài nguyên. |
| Tương thích và riêng tư | Mọi vector chung cho xác suất sai khác < 1e-3, sự kiện đúng frame, cùng input/reset cho output nhất quán; EOF và gián đoạn theo spec. Chạy được khi mất mạng/chế độ máy bay, không gửi audio, không ghi audio/nhãn vào log hay telemetry. |

Phương pháp đo chung cho từng bản ứng viên: lưu SHA commit/model, cấu hình ngưỡng, phiên bản runtime, ABI, máy/OS, mic/sample rate, số lần chạy, thời lượng, trạng thái nhiệt/pin và kết quả thô ở máy cục bộ. Chốt tối thiểu ba máy Android thật (ít nhất một phổ thông, một tầm trung và một đời OS khác; có máy ở API thấp nhất cam kết). Dùng timestamp audio và đồng hồ monotonic chung, tính cả thu mic, resample, xếp hàng và callback cho độ trễ đầu-cuối. Khi so với nhãn, tính trạng thái cuối mỗi frame 32 ms và dùng trung điểm phần audio thực theo hướng dẫn [docs/data.md](../docs/data.md). Mẫu thiếu, chỉ số không xác định hoặc phép đo chưa đủ độ phân giải cần được bổ sung trước khi duyệt mốc.

## 3. Milestone theo thứ tự

| Mốc | Điều kiện đạt |
|---|---|
| P1 — Android alpha (v1.1.0-alpha.1) | CI reference, JVM và instrumentation emulator xanh, có số test thực chạy, vector đạt, artifact AAR/metadata (`vad-maven`) và APK debug (`vad-sample-debug`) tải được từ cùng workflow run, nội dung AAR kiểm tra đạt. APK cài được trên ít nhất một máy thật; khởi động/thu/dừng mic và chạy offline thành công. Đã kiểm tra nguồn gốc model/dữ liệu; các lỗi nghiêm trọng từ review được xử lý. CD chạy thử thành công trên `thang/dev/cd`, phát hành GitHub prerelease từ tag đúng phiên bản kèm checksum, ghi chú và liên kết CI. |
| P2 — Baseline tiếng Việt và điện thoại | Có quyết định U3 về mục tiêu nghiệm thu, bộ thu có nhãn thủ công đủ theo mục 2, dev/test tách người nói, khóa test. Có số đo mặc định trên dev, baseline đầy đủ CPU/pin/RAM/độ trễ/kích thước/ổn định trên ma trận máy và báo cáo sai lệch theo nhóm. Hoàn tất mô phỏng resampler trên dev. Có thể ghi nhận mục tiêu chưa đạt để giao việc P3. |
| P3 — Android beta đạt chất lượng | Chốt model/ngưỡng/resampler bằng dev, kiểm tra một lần trên test độc lập. Đạt toàn bộ tiêu chí mục 2 và CI xanh với cấu hình cuối. Nếu test thất bại, ghi kết quả, sửa trên dev và chuẩn bị tập test độc lập mới cho lần duyệt tiếp. |
| P4 — Android sẵn sàng sản phẩm | AAR phiên bản cố định tích hợp được từ Maven/AAR vào host sạch; API, tài liệu, quản lý lỗi, giấy phép và riêng tư đầy đủ. Lặp nghiệm thu mục 2 bằng bản release. Pilot với ≥ 10 người dùng mục tiêu/≥ 30 phiên dùng thực (mục tiêu đề xuất), không còn lỗi chặn sử dụng đã biết, 0 crash/ANR quan sát được. Người dùng duyệt bản phát hành và hình thức thương mại/phân phối. Ghi phiên bản, commit/model hash và kết quả, áp dụng CD cho phiên bản ổn định trên GitHub. |
| P5 — iOS | Swift package, luồng mic và resample có parity vector; CI macOS/simulator/build device xanh, chạy thật trên iPhone. Nghiệm thu lại chất lượng tiếng Việt, độ trễ, pin, kích thước và ổn định theo mục tiêu đã duyệt cho iOS trước khi phân phối. |

## 4. Task triển khai

Mỗi dòng là một đầu việc nhỏ để giao `gpt-6-luna`. Các file mới dự kiến được đánh dấu `(mới)`. Ký hiệu đường dẫn: `K` = `android/vad/src/main/java/io/github/pnthang04/vad/`, `T` = `android/vad/src/test/java/io/github/pnthang04/vad/`, `I` = `android/vad/src/androidTest/java/io/github/pnthang04/vad/`, `S` = `android/sample/src/main/`, `ST` = `android/sample/src/androidTest/java/io/github/pnthang04/vad/sample/`. Phụ thuộc `U` xem mục 5.

Các task cùng nhóm **∥** được phép chạy song song khi đã đủ phụ thuộc và khác file. Ưu tiên hoàn thành mốc theo thứ tự, riêng chuẩn bị dữ liệu/thiết bị và rà giấy phép có thể làm ngay. Giao việc theo `docs/agents-board.md`, kiểm tra usage trước mỗi đợt, dùng đúng nhánh theo AGENTS.md. Khi cần sửa thêm file, sếp phân lại phạm vi trước khi giao. Build/test Android thực hiện trên CI; máy phát triển hiện thiếu RAM và ổ đĩa nên không cài thêm công cụ hoặc build Android cục bộ.

| ID / mốc | Vai | File được sửa (phạm vi dự kiến) | Tiêu chí đạt | Phụ thuộc / song song |
|---|---|---|---|---|
| A1 / P1 | be | `.github/workflows/android.yml`, `android/vad/build.gradle.kts` | Reference, JVM, emulator tests chạy thật và xanh, AAR release kèm metadata Maven và APK debug artifact có thể tải, nội dung AAR được kiểm tra. | — / ∥1 |
| A2 / P1 | tester | `I/RealtimeVadInstrumentedTest.kt`, `ST/RealtimeVadInstrumentedTest.kt` | Kiểm tra model thật, EOF, lỗi/stop, start lại và giải phóng mic; CI chạy test đã cập nhật. | — / ∥1 |
| A3 / P1 | ai | `docs/third-party-licenses.md`, `android/vad/src/main/assets/licenses/` | Kiểm kê SHA/revision, giấy phép và notice model/runtime/data, quyền phân phối chưa rõ phải có người xử lý. | — / ∥1 |
| A4 / P1 | release | `docs/releases.md`, `CHANGELOG.md`, `.github/workflows/release.yml` | Ghi liên kết CI/artifact, review độc lập và kết quả smoke test offline máy thật. Chạy thử CD, kiểm gói và checksum, phát hành prerelease từ tag đã duyệt, đánh dấu đúng mục đã có bằng chứng. | A1, A2, A3, U1 |
| B1 / P2 | ai | `docs/data.md`, `data/vi/.gitignore` (mới nếu cần) | Quy trình thu/gán nhãn, nhãn âm đầu/cuối, tiếng nền, quy tắc dev/test theo mã người nói, đồng ý thu và giữ cục bộ. | — / ∥1 |
| B2 / P2 | ai | `reference/evaluate.py`, `reference/test_evaluate.py` | Xuất F1/Miss/FAR, recall vùng, phân vị onset/offset và báo cáo theo nhóm từ kết quả Python hoặc Android (xác suất/sự kiện theo frame và timestamp); test biên nhãn và vùng không phát hiện. | B1 / ∥2 |
| B3 / P2 | be | `K/RealtimeVad.kt` | Đo timestamp capture → frame → callback, queue/frame drop, giữ API tương thích; timestamp và thống kê không chứa PCM. | P1 / ∥2 |
| B4 / P2 | tester | `I/VadBenchmarkTest.kt` (mới), `android/vad/src/androidTest/AndroidManifest.xml` nếu cần | Harness đo frame, CPU/RAM, vòng start/stop và lỗi, xuất số liệu cục bộ; chạy được trên thiết bị mục tiêu. | B3, U1 / ∥3 |
| B4a / P2 | tester | `I/VadReplayTest.kt` (mới) | Replay WAV 16/44,1/48 kHz qua assembler, model và detector thực trên Android; xuất frame, sự kiện, timestamp theo mẫu để B2 chấm nhãn đồng bộ. Audio đưa vào thiết bị cục bộ, không đưa vào artifact/CI. | B2, U1 / ∥3 |
| B5 / P2 | ai | `reference/diagnose_resampler.py`, `docs/evaluation.md` | Chọn ứng viên FIR/polyphase causal từ dev, báo cáo dải thông/chặn, độ trễ nhóm và chất lượng tiếng Việt có nhãn. | B2, U2 / ∥3 |
| B6 / P2 | release | `docs/releases.md` | Tổng hợp baseline trên dev và ma trận máy, CPU/pin/RAM, kích thước, crash/ANR, SHA và log đo, chỉ rõ mục tiêu hụt. | B4, B4a, B5, U1, U2, U3 |
| C1 / P3 | be | `K/PcmFrameAssembler.kt` | Hiện thực ứng viên streaming nếu có triển vọng; passthrough 16 kHz, giữ pha khi chia chunk, đúng số mẫu/EOF, không cấp phát thừa theo frame. | B5 / ∥4 |
| C2 / P3 | tester | `T/PcmFrameAssemblerTest.kt` | Đo Kotlin ở 44,1/48 kHz: suy hao ≤ 1 dB ở 1/6 kHz, alias 10/12 kHz ≤ −40 dB (mục tiêu ứng viên), chunk bất kỳ, reset, EOF, không drift. Chỉ chọn ứng viên nếu chất lượng và chi phí thiết bị đạt. | B5 / ∥4 (viết test, chạy sau C1) |
| C3 / P3 | ai | `reference/tune_eval.py`, `docs/evaluation.md` | Quét dev giữa mặc định và các ứng viên, bao gồm 0,25/0,15/480 ms; so Miss, FAR, độ trễ từng nhóm và chọn cấu hình có căn cứ. | P2, B2, C1–C2 nếu đổi resampler / ∥5 |
| C4 / P3 | tester | `I/VadBenchmarkTest.kt`, `T/VectorTest.kt` | So box và ứng viên trên máy thật bằng cùng audio/config; kiểm tra parity, pin/CPU/latency và ổn định theo mục 2. | C1, C2, U1 / ∥5 |
| C5 / P3 | be | `K/SileroVad.kt`, `K/RealtimeVad.kt`, `K/VadEventDetector.kt` (mỗi lỗi giao riêng) | Sửa nút thắt đo được, chốt resampler/config đã chọn; chạy lại test, không đổi hợp đồng tùy tiện. Nếu không có nút thắt thì bỏ task tương ứng. | C3, C4 |
| C6 / P3 | fe | `S/java/io/github/pnthang04/vad/sample/MainActivity.kt`, `S/AndroidManifest.xml` | UI tiếng Việt thể hiện mic/quyền, trạng thái, lỗi và dừng an toàn theo lifecycle; hiển thị thống kê độ trễ rõ nghĩa, dùng API SDK. | B3 / ∥4 |
| C7 / P3 | tester | `ST/RealtimeVadInstrumentedTest.kt`, `T/VadTest.kt` | Test lifecycle app, quyền bị từ chối, lỗi mic, EOF và hysteresis biên; CI xanh trên bản tích hợp cuối. | C5, C6 |
| C8 / P3 | ai | `docs/evaluation.md` | Khóa ứng viên, chấm test thủ công độc lập trên đúng pipeline Android bằng dữ liệu cục bộ, báo cáo đầy đủ mục 2 và sai số thời gian của nhãn. | C3–C7, U2 |
| D1 / P4 | be | `android/vad/build.gradle.kts`, `android/vad/src/main/assets/licenses/`, `docs/integration.md` | Đóng gói AAR/version, model, dependency, notice và API/hướng dẫn tích hợp có thể tái lập; host sạch tích hợp Maven và AAR, load offline thành công cả khi bật R8. | P3, A3, U3, U4 / ∥6 |
| D2 / P4 | fe | `android/sample/build.gradle.kts`, `S/AndroidManifest.xml`, `S/assets/licenses/` (nếu cần) | APK/AAB release có version/app ID được duyệt, cấu hình không chứa secret, notice và quyền mic đúng, không đóng gói dữ liệu đánh giá. | P3, A3, U3, U4 / ∥6 |
| D3 / P4 | tester | `I/VadBenchmarkTest.kt`, `ST/RealtimeVadInstrumentedTest.kt` | Bản release chạy host sạch, kiểm tra kích thước theo ABI, offline, toàn bộ ma trận thiết bị và nghiệm thu mục 2. | D1, D2, U1 |
| D4 / P4 | release | `docs/releases.md` | Bằng chứng test release, pilot, phiên bản/hash, giấy phép đóng gói, hướng dẫn hỗ trợ và rollback; phê duyệt trước phát hành. | D3, U3, U4 |
| E1 / P5 | be | `ios/Sources/VAD/PcmFrameAssembler.swift` (mới) | Resample streaming về 16 kHz, frame/EOF/reset đúng spec; đối chiếu kết quả với Android ở các sample rate cam kết. | P4 / ∥7 |
| E1a / P5 | be | `ios/Sources/VAD/RealtimeVad.swift` (mới), `ios/Package.swift`, `ios/README.md` | Luồng mic và vòng đời stream theo spec, đóng gói Swift package và hướng dẫn tích hợp. | E1, U5 |
| E2 / P5 | tester | `ios/Tests/VADTests/RealtimeVadTests.swift` (mới), `ios/Tests/VADTests/TestVectorsTests.swift` | Test parity và vòng đời từng luồng, đo trên iPhone thật với nhãn tiếng Việt. | P4 / ∥7 (viết test, chạy sau E1a) |
| E3 / P5 | be | `.github/workflows/ios.yml`, `ios/prepare-test-resources.sh` | CI macOS/simulator/build iOS device xanh, tài nguyên thực có mặt và test không bị bỏ qua. | E1a, E2, U5 |
| E4 / P5 | release | `docs/releases.md` | Ghi kết quả nghiệm thu trên iPhone và duyệt phân phối. | E3, U3, U4, U5 |

Nếu C3 đề xuất đổi mặc định, sau khi người dùng duyệt, sếp giao từng task cập nhật `docs/spec.md` (Changelog), `reference/hysteresis.py`, các test/vector (`testvectors/`), `K/VadEventDetector.kt` và `ios/Sources/VAD/VadEventDetector.swift` cùng test tương ứng. Hoàn thành trước C7/C8. Nếu giữ mặc định, không phát sinh các task đổi ngưỡng. Khi benchmark chỉ ra vấn đề khác, giao từng lỗi kèm file cụ thể, cách tái hiện và phép đo lại.

### Kiểm tra phần còn thiếu trước khi đưa ra thị trường

| Hạng mục | Điều kiện đóng |
|---|---|
| CI và SDK (P1, D1) | Có CI run thành công, tải artifact và thử tích hợp host sạch qua Maven/AAR; model, notice và dependency runtime đúng, parity đạt, APK cài được. |
| Chất lượng tiếng Việt (P2–P3) | Có đủ bản thu và nhãn nghe tay, tập test độc lập và báo cáo đạt tất cả chỉ số mục 2 với cấu hình khóa. |
| Thiết bị thật (P2–P4) | Có đủ ma trận Android, kết quả benchmark/pin/nhiệt/ổn định, xử lý mọi lỗi chặn sử dụng và nghiệm thu lại bản release. |
| Phân phối Android (P4) | Chốt danh tính package, tọa độ Maven và version, ký APK/AAB bằng khóa do người dùng quản lý, kiểm nghiệm cập nhật và rollback, có quy trình hỗ trợ/pilot. |
| Giấy phép và riêng tư (A3, P4) | Duyệt nguồn gốc model, kiểm kê phụ thuộc và notice đầy đủ theo artifact thực, giấy phép dự án do người dùng chọn; chính sách mic và lưu dữ liệu được duyệt. |
| iOS (P5) | Có SDK và luồng mic/resample Swift, kiểm tra phụ thuộc ONNX Runtime, CI macOS/simulator/device build, parity và nghiệm thu trên iPhone thật. |

## 5. Việc cần người dùng

- **U1 — Thiết bị thật:** xác nhận API thấp nhất, danh sách máy Android/iPhone, cung cấp quyền tiếp cận thiết bị, cho phép cài APK thử, thực hiện thử nghiệm mic/pin/nhiệt và gửi kết quả số hoặc log không chứa giọng nói. Agent chuẩn bị harness và hướng dẫn.
- **U2 — Thu và gán nhãn:** tuyển người nói tự nguyện, xin đồng ý theo mục đích sử dụng, thu trực tiếp trên điện thoại, nghe/gán nhãn và xác nhận biên khó (nhờ người thứ hai kiểm tra một phần). Tách người nói dev/test, giữ audio/nhãn trên máy, giữ cả tiếng nói nhỏ và khoảng lặng tự nhiên. Giữ bản gốc 44,1/48 kHz nếu có và đối chiếu dòng thời gian nhãn sau chuyển đổi để thử resampler thực.
- **U3 — Quyết định sản phẩm:** chốt SDK/app là sản phẩm chính, ưu tiên Miss hay FAR, ngưỡng nghiệm thu, ma trận máy, hình thức AAR/Swift package, phạm vi tiếng Việt và phương thức thương mại. Duyệt thay đổi spec/API và quyền sử dụng tài sản trước đóng gói.
- **U4 — Phát hành và giấy phép:** mã dự án dùng MIT, người dùng đã duyệt phát hành công khai alpha trên GitHub với APK debug. Cần xác nhận quyền phân phối model/phụ thuộc theo [kiểm kê giấy phép](third-party-licenses.md), duyệt chính sách riêng tư, pháp nhân, tọa độ Maven và định danh app. Tuyển người pilot, cấp tài khoản phù hợp (Google Play/App Store hoặc registry), quản lý khóa ký production. Duyệt bản phát hành sản phẩm và merge main. Không đưa secret vào repo.
- **U5 — iOS:** xác nhận thiết bị và phiên bản iOS tối thiểu; cung cấp quyền tiếp cận macOS/Xcode hoặc CI macOS và iPhone thật khi đến P5, phê duyệt tài khoản/ký app nếu phân phối. Agent chuẩn bị gói Swift, CI, hướng dẫn thu mic và kiểm thử parity.

## 6. Rủi ro lớn nhất

| Rủi ro | Cách giảm và điều kiện phát hành |
|---|---|
| Chất lượng tiếng Việt sai lệch do nhãn RMS, giọng vùng miền, phụ âm nhẹ, nền có giọng người. | Dữ liệu thu tự nhiên, nhãn độc lập, phân nhóm, thử cấu hình trên dev trước khi khóa test. Giữ đầu/cuối speech theo yêu cầu sản phẩm và đo cả bỏ sót/báo nhầm. |
| Alias của resampler, mic 44,1/48 kHz, tốc độ xử lý không đủ hoặc nhiệt/pin trên máy yếu. | C1–C5 và benchmark A/B trên thiết bị thật. Chọn phương án đạt cả chất lượng và tài nguyên, đo trễ nhóm; không suy ra hiệu năng từ mô phỏng. |
| Giấy phép model và runtime khi phân phối thương mại. | Silero upstream v5.1.2 có MIT, cho phép thương mại với điều kiện giữ thông báo bản quyền/giấy phép. Cần truy nguồn đúng binary `models/silero_vad.onnx` bằng revision/hash, xác minh quyền phân phối trọng số đó, kiểm kê ONNX Runtime và mọi phụ thuộc native, đóng gói notice và chốt giấy phép mã dự án. Thiếu bằng chứng quyền phân phối là điều kiện chặn thương mại. [Silero LICENSE](https://github.com/snakers4/silero-vad/blob/v5.1.2/LICENSE). |
| Giấy phép dữ liệu công khai và quyền riêng tư. | FLEURS công bố CC BY 4.0, ESC-10 CC BY 3.0 có nghĩa vụ ghi công theo giấy phép; ESC-50 đầy đủ dùng CC BY-NC 3.0. Chỉ dùng clip nguồn đã kiểm chứng, giữ attribution từng clip và lịch sử biến đổi, rà quyền riêng tư/quyền giọng nói cho mục đích thương mại và huấn luyện nếu có. Bản thu thật cần sự đồng ý phù hợp, lưu cục bộ, không commit/phân phối audio hoặc nhãn. [FLEURS](https://huggingface.co/datasets/google/fleurs), [ESC LICENSE](https://github.com/karolpiczak/ESC-50/blob/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/LICENSE), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). |
| Phát hành sớm khi mới pass unit test hoặc emulator. | Mỗi mốc đòi bằng chứng đúng bản build, thiết bị thật, review và kiểm tra offline. P4/P5 cần nghiệm thu bản release, giấy phép và người dùng duyệt; lùi mốc nếu thiếu bằng chứng. |

Nguồn nội bộ: [AGENTS.md](../AGENTS.md), [Lộ trình](roadmap.md), [Bảng công việc](agents-board.md), [spec](spec.md), [Android README](../android/README.md), [iOS README](../ios/README.md), [nguồn dữ liệu](data.md) và các báo cáo/mục phát hành đã dẫn ở trên.


## Rà soát Android hướng tới production (2026-12-20)

Mức độ đánh giá theo ảnh hưởng lên release và hành vi SDK. Những mục đã sửa cần xác nhận trên CI vì không build tại máy phát triển.

| Mức | Phát hiện | Xử lý / điều kiện đóng |
|---|---|---|
| Cao | CI trước đây chỉ chạy API 35, thiếu Lint và cổng coverage JVM. | Ma trận 24/35, Lint debug/release, JaCoCo 0.8.12 có XML/HTML và sàn coverage theo mã lõi. Test JVM/sample chuyển thành JUnit để báo cáo từng test. Đợi CI. |
| Cao | Consumer rules mới được kiểm tra bằng nội dung AAR, APK mẫu universal khoảng 63 MB chưa có số đo release. | Release R8 + shrink resources, APK theo ABI, kiểm native libs, hash, R8 mapping; chạy VAD ba lần trên release x86_64 ở cả hai API với AAR và metadata Maven thực. CI ghi kích thước debug universal, release universal và từng ABI, cap ARM64 sample 20 MiB. Chưa có số đo thực. |
| Cao | Kiểm tra route/lỗi đọc có thể đua với việc phát frame từ queue. | Tuần tự hóa kiểm tra gián đoạn với callback frame và bổ sung assertion sau đổi route. Capture dùng tryLock để đọc tiếp, báo tràn queue nếu listener chậm; thêm test hồi quy. Audio focus thuộc host. |
| Cao | Model sai kiểu/shape hoặc hỏng có thể gây lỗi muộn; kiểm asset chỉ ở test sau build. | Xác minh chữ ký tensor, đóng session khi init lỗi, chỉ commit state/context sau inference thành công, hash hai model trước khi đóng gói, test model hỏng và phiên hợp lệ kế tiếp. |
| Cao | Chưa có bằng chứng ổn định dài hạn. | Soak emulator: 100 vòng lifecycle sau warm-up (75 vòng close khi đang thu), 60 giây mic, 10 phút PCM tổng hợp, kiểm thread và mức tăng heap/PSS. Giữ yêu cầu 100 vòng và 2 giờ mic trên từng máy thật theo mục 2. |
| Trung bình | Dependency Gradle trực tiếp đã có version nhưng resolution có thể nhận dynamic/changing; action CI chỉ gắn major tag. | Chặn dynamic/changing, cố định JaCoCo, pin commit SHA của action. Cần bổ sung kiểm checksum dependency Maven/transitive và lockfile lấy từ môi trường CI đã xác thực trước phát hành công khai. |
| Trung bình | Activity chỉ stop SDK cho từng phiên dùng một lần; tài liệu chưa có hướng dẫn bản minify và các cổng mới. | Activity gọi close, cập nhật KDoc, spec, architecture và integration. |
| Cao (chờ máy thật) | Mic bị hệ thống thu hồi, route Bluetooth/USB, audio focus theo host, chạy nền/foreground và 16 KiB page size trên thiết bị ARM64 có hành vi theo OEM/OS. | Dùng thiết bị thật API 24 và 35+, xác nhận mã lỗi, thời gian phục hồi, không rò/ANR và không mất frame không báo lỗi. |
| Nghiêm trọng (chặn nghiệm thu chất lượng) | Đánh giá ViYT-Diar có FAR 63,12% với ngưỡng mặc định, vượt mục tiêu FAR 15% trong mục 2. Mẫu nhãn hiện có còn giới hạn đại diện cho mic điện thoại. | Giữ nguyên ngưỡng trong đợt sửa Android. Kiểm tra lại nhãn và thực hiện P2–P3 trên dữ liệu tiếng Việt đại diện trước khi duyệt chất lượng. |
| Cao (chờ nghiệm thu) | CPU/pin/nhiệt, latency đầu-cuối, kích thước tải xuống/cài đặt host, ký và pilot chưa có đủ phép đo production. | Thực hiện tiêu chí mục 2, P2–P4 trên đúng bản release, có dữ liệu gán nhãn và sự phê duyệt phát hành. |

JaCoCo là công cụ kiểm thử build-time, không thêm thư viện vào runtime release. Các mức coverage và bộ nhớ hiện là cổng ban đầu đặt theo các thành phần có thể kiểm bằng JVM và độ biến động emulator; cần giữ đầy đủ báo cáo để xử lý nếu CI phát hiện lỗi. Không đổi model, ngưỡng hay thuật toán hysteresis.


### Rà lại CI sau run 50586298958

Run [50586298958](https://github.com/pnthang04/VAD-ondevice/actions/runs/50586298958) ghi nhận reference thành công; cả job API 24 và API 35 lỗi ở `:sample:lintDebug`, các bước coverage, instrumentation và release bị bỏ qua. Annotation của run chỉ có thông báo tổng quát; việc tải log và artifact Lint yêu cầu xác thực GitHub. Chưa xác nhận được ID lỗi Lint cụ thể từ báo cáo gốc.

| Mức | Phát hiện qua rà mã nguồn | Xử lý / bằng chứng cần có |
|---|---|---|
| Cao | `SessionStats` gọi `removeFirst()` trên cấu trúc Kotlin thực thi giao diện List trong dự án compileSdk 35. API danh sách bổ sung cùng tên ở Android 15 có thể gây lỗi NewApi và cần rà cho API 24. | Dùng `removeAt(0)`; giữ kiểm thử JVM 20 đoạn và bổ sung instrumentation kiểm việc loại đoạn cũ trên API 24/35. Xem [hướng dẫn Android 15](https://developer.android.com/about/versions/15/behavior-changes-15). |
| Cao | Kiểm quyền khi start đồng bộ có khoảng trống trong thời gian load model; callback trạng thái thu dùng API 29. | Kiểm lại RECORD_AUDIO trước mỗi lần mở recorder, bỏ suppression MissingPermission và giữ xử lý SecurityException. Guard API 29 ngay trong callback; test thu hồi quyền giả lập sau start, trước khi mở mic. |
| Cao | CI dừng ngay lỗi Lint đầu tiên; bộ lọc log cũ bỏ sót `Error:` và không hiển thị ID/vị trí từ báo cáo. | Tách Lint và JVM, dùng `--continue` cho các task độc lập. Lint vẫn chặn job, xuất XML/text của cả hai module và hai variant; annotation lấy ID, message và vị trí từ XML. CI chạy coverage JVM khi build JVM đạt. |
| Cao | APK có native ONNX Runtime, chưa có cổng tĩnh kiểm tương thích 16 KiB page size. | CI kiểm PT_LOAD của mọi ELF arm64-v8a/x86_64 trong APK và ZIP alignment bằng Build Tools 35.0.0. Việc chạy VAD thật trên kernel 16 KiB vẫn cần nghiệm thu. Xem [hướng dẫn Android](https://developer.android.com/guide/practices/page-sizes). |

Đã xác minh SHA-256 hai model trong repo khớp spec, kiểm cú pháp workflow và chạy thử bộ đọc Lint XML với dữ liệu kiểm tra tạo riêng (báo cáo sạch, lỗi và thiếu báo cáo). Kiểm tra Android thực hiện qua CI; chưa có kết quả Lint, coverage, kích thước APK hay soak của mã sửa lần này. Cần xác nhận CI thành công trước khi đóng các phát hiện ở trên và thực hiện nghiệm thu thiết bị thật theo mục 2.

### Rà lại CI sau run 50587374340

Run [50587374340](https://github.com/pnthang04/VAD-ondevice/actions/runs/50587374340) báo bốn lỗi NewApi trong mỗi variant debug/release của sample. Lint xác định các getter safe inset của DisplayCutout yêu cầu API 28, trong khi minSdk là 24. Hai bước Lint và đọc báo cáo đều trả mã lỗi 1.

| Mức | Phát hiện | Xử lý / bằng chứng cần có |
|---|---|---|
| Cao (chặn CI) | Guard API 28 chỉ bao quanh thao tác lấy DisplayCutout. Các lời gọi safeInsetLeft/Top/Right/Bottom nằm ngoài guard. | Chuyển cả bốn getter vào nhánh API 28–29. API 24–27 dùng system window insets, API 30+ dùng WindowInsets.Type. Giữ Lint chặn lỗi NewApi. [DisplayCutout](https://developer.android.com/reference/android/view/DisplayCutout) |
| Cao | Ma trận 24/35 bỏ qua nhánh DisplayCutout API 28–29 và mốc bắt đầu dùng recording configuration/callback API 29 của SDK. | Thêm API 29 vào ma trận đầy đủ. Kiểm thử hồi quy dispatch insets thật trên View, gồm cutout lớn hơn system bars và dispatch lặp. Yêu cầu test xuất hiện trong XML ở cả ba API. |
| Cao | Lỗi read âm đã xảy ra có thể bị bỏ qua nếu host gọi stop/close trước khi capture lấy được khóa phát frame. | Giữ lỗi terminal khi xử lý lần read đó dù đã nhận yêu cầu dừng. Bổ sung unit test tái hiện thứ tự lỗi đọc và stop, kiểm mã AUDIO_READ_FAILED và chặn frame tiếp theo. |
| Cao | Cổng kết quả sample có điều kiện bỏ qua nếu không tìm thấy file test. Cổng lifecycle thiếu tên một số test thiết yếu. | Bắt buộc có XML sample và các regression test; bổ sung yêu cầu tên test model hỏng, queue overflow, mic chưa xác minh/mất trạng thái và restart từ callback. Xác minh API/ABI emulator trước cả debug instrumentation và release smoke. |

Đã rà lại các lời gọi API theo phiên bản trong sample và SDK, gồm insets API 26/28/30, callback và recording configuration API 29, thao tác List bổ sung ở API 35. SHA-256 hai model khớp spec. Cần CI chạy thành công để xác nhận Lint, coverage, soak và APK release; chưa có số byte APK sau tối ưu được đo trong lượt này. Các mục nghiệm thu thiết bị thật, chất lượng tiếng Việt và xác minh checksum dependency Maven/transitive ở bảng trên vẫn đang mở.

Kiểm tra tại máy trong lượt này đã đạt: đọc YAML workflow và kiểm cú pháp Python nội tuyến, kiểm cú pháp Bash hai script CI, thử cổng Lint với XML sạch/lỗi NewApi/thiếu báo cáo, thử cổng coverage và instrumentation với XML đầy đủ/thiếu bài hồi quy, xác minh UTF-8 và `git diff --check`. XML tổng hợp chỉ xác minh việc thực thi cổng chất lượng. Các bài Kotlin và APK thật do CI chạy.

### Rà lại CI sau run 50588592417

| Mức độ | Phát hiện | Xử lý |
|---|---|---|
| Cao (chặn CI) | API 29/35 lỗi bước build release nhưng annotation thiếu lỗi Gradle/R8. Chưa có log để xác nhận task và lớp cụ thể gây lỗi. | Bộ chạy `android/ci/run-checked.py` lưu stdout/stderr, phát các dòng lỗi cùng ngữ cảnh và đuôi log dưới dạng annotation, giữ nguyên exit code. Lint, JVM, device, release, kiểm tra đóng gói và reference trong workflow dùng cơ chế này. XML test lỗi có tên bài và stack trace. Logcat được thu trước khi emulator tắt. |
| Cao (chặn CI) | Test APK release cũ phụ thuộc trực tiếp vào variant app đã minify, kéo theo xử lý R8/test APK và ABI splits dù smoke test chỉ dùng UI. | Module `release-smoke` tạo APK instrumentation độc lập, không phụ thuộc SDK. App release vẫn dùng AAR Maven thực, bật R8/shrink và tách đủ ABI. CI cài APK x86_64 thực, kiểm target không debuggable và chạy ba lần. Giữ cổng mapping, signature, permission, ELF, zipalign và size. |
| Cao (chặn CI) | API 24 thiếu cả bốn số đo. Cơ chế thu cũ phụ thuộc tiến trình logcat nền, filter và định dạng log. Thiếu log gốc để xác nhận lỗi cụ thể. | Test ghi từng số đo qua UiAutomation vào file shell trên emulator, xác nhận lệnh ghi thành công. Host xóa evidence cũ, kéo file sau Gradle, giải mã và yêu cầu đúng một số đo cho từng nhãn. Logcat phục vụ chẩn đoán. Giữ số vòng, thời lượng soak và mọi giới hạn bộ nhớ/thread. |
| Trung bình | Một lỗi device có thể che khuất toàn bộ bước release ở cùng job. | Sau khi Maven artifact đã stage thành công, release build, size và signature có điều kiện chạy riêng. Job vẫn thất bại nếu bất kỳ cổng bắt buộc nào lỗi. |

Cách ghi benchmark dùng script shell do CI stage và đối số Base64 không chứa khoảng trắng vì `UiAutomation.executeShellCommand` trên API 24 chạy argv trực tiếp. [Mã nguồn Android 7](https://android.googlesource.com/platform/frameworks/base/+/android-7.0.0_r4/core/java/android/app/UiAutomationConnection.java).

Đã kiểm tra cú pháp YAML, Python và Bash. Kiểm tra bộ chạy lệnh với lỗi R8 mô phỏng, exit code khác 0 và annotation chứa nội dung lỗi. Cổng benchmark từ chối dữ liệu tổng hợp thiếu, trùng nhãn hoặc Base64 hỏng. SHA-256 hai model khớp spec.

CI còn cần chạy thật trên API 24/29/35. Chưa xác nhận được nguyên nhân chính xác của lỗi Gradle ở lượt cũ hoặc số byte APK release. Nghiệm thu trên máy thật còn các chỉ tiêu CPU/pin/nhiệt, độ trễ đầu-cuối, mic route và gián đoạn OS thực, soak 2 giờ, kernel 16 KiB, chất lượng tiếng Việt và kích thước tải/cài đặt thực tế theo mục 2.

### Rà soát lỗi CI đóng gói và telemetry (run 50590785800)

Bằng chứng từ log CI do người dùng cung cấp (cùng lượt build, byte file APK):

| APK | Byte | MiB |
|---|---:|---:|
| Debug universal | 152.962.566 | 145,88 |
| Release ARM64 | 37.658.192 | 35,91 |
| Release ARMv7 | 27.107.064 | 25,85 |
| Release x86 | 44.651.024 | 42,58 |
| Release x86_64 | 46.296.178 | 44,15 |
| Release universal | 152.104.522 | 145,06 |

| Mức độ | Nguyên nhân/phát hiện | Xử lý và bằng chứng cần có |
|---|---|---|
| Cao (chặn CI) | ARM64 35,91 MiB vượt sàn kích thước tối đa 20 MiB. APK đã tách ABI và R8 nhưng AGP mặc định lưu thư viện native không nén với minSdk ≥ 23. Log zipalign xác nhận `libonnxruntime.so` được căn trang. | Nén JNI ở variant release, giữ đủ bốn ABI, giữ cap 20 MiB, báo byte native gốc và byte ZIP cùng kích thước APK/AAR. CI kiểm tất cả ELF 64-bit, zipalign, chữ ký, R8 mapping, checksum model và license. Chưa có số đo sau sửa. Cần đo riêng dung lượng cài và thời gian cài/mở app do giải nén native khi cài. |
| Nghiêm trọng (riêng tư, chặn CI) | ORT 1.32.0 bản telemetry khai báo INTERNET, ACCESS_NETWORK_STATE và `ai.onnxruntime.TelemetryInitializer` trong [manifest upstream](https://github.com/microsoft/onnxruntime/blob/v1.32.0/java/src/main/android-telemetry/AndroidManifest.xml). Provider khởi tạo transport tại app startup, sớm hơn lúc nạp model. Manifest app từ trước chỉ khai báo mic nên dependency có thể tự bổ sung quyền mạng. | AAR loại provider và quyền của ORT bằng merge marker; app offline loại cả quyền mạng từ các dependency và provider. SDK đặt `ORT_DISABLE_TELEMETRY=1` trước khi nạp ORT, tắt telemetry qua API trước session. CI kiểm các marker trong AAR, quyền/provider trong mọi APK release và trong package debug/release đã cài, biến môi trường sau khi nạp model. Host cần kiểm manifest cuối khi dùng AGP khác. Cách khai báo chỉ thị trong app được rà lại ở run 50592574588 bên dưới. CI lưu log manifest merger. |
| Cao (kiểm chứng release) | Cả hai bước đóng gói fail khiến smoke release bị chặn, nên chưa chứng minh consumer rules R8 chạy được. Kiểm tra manifest cũ dừng ngay ở APK đầu tiên. | CI kiểm toàn bộ ABI, thu đầy đủ lỗi và smoke release vẫn chạy nếu build/chữ ký/alignment/quyền đạt dù size fail. Lỗi size vẫn làm job fail, không phát hành APK/AAR ở job lỗi. Smoke bắt buộc trên API 24/29/35. |
| Trung bình (chuỗi cung ứng) | Các version trực tiếp cố định, Gradle chặn dynamic/changing và model hash đã có. Chưa có dependency verification metadata/lockfile cố định checksum của toàn bộ đồ thị Maven. | Giữ cổng hiện có; cần trích đồ thị và checksum từ CI đáng tin cậy, xác minh trước phát hành công khai. Không đổi phiên bản ORT trong lượt sửa. |
| Cao (chất lượng chức năng) | Đánh giá tiếng Việt theo nhãn tay ghi FAR 63,12% ở cấu hình A và 76,78% ở B trên ViYT-Diar. | Giữ nguyên ngưỡng; nghiệm thu chất lượng cần tập mic điện thoại tiếng Việt theo roadmap và [evaluation](evaluation.md). |

Kiểm tra cục bộ dùng Python chuẩn, dữ liệu ZIP/ELF tổng hợp để thử cổng APK (5 bài, gồm nén, vượt cap, thiếu ABI và ELF misalignment), đọc YAML/XML, SHA-256 hai model khớp spec. Không build Android cục bộ. Cần CI mới để xác nhận Lint, coverage, instrumentation/soak, smoke minify và kích thước thực sau sửa. Thiết bị thật vẫn cần đo CPU/pin/nhiệt, độ trễ đầu-cuối, soak 2 giờ, mic route/gián đoạn OS, kernel 16 KiB và dung lượng cài đặt.


### Rà lại CI sau run 50592574588

Run [50592574588](https://github.com/pnthang04/VAD-ondevice/actions/runs/50592574588) do người dùng cung cấp báo Lint sample debug/release mỗi variant 1 lỗi MissingClass tại chỉ thị loại `ai.onnxruntime.TelemetryInitializer`; hai variant vad có 0 lỗi. JVM không tạo XML test vì Maven Central trả HTTP 429 khi tải JaCoCo 0.8.12. Các bước sau chưa có bằng chứng đạt.

| Mức độ | Phát hiện | Xử lý và bằng chứng cần có |
|---|---|---|
| Nghiêm trọng (riêng tư) | Manifest sample lặp chỉ thị loại provider đã có ở AAR. ORT là dependency implementation nội bộ của SDK, nên class provider có thể vắng trên compile classpath của sample. | Tập trung chỉ thị tại AAR, giới hạn theo package nguồn ORT. Giữ chỉ thị loại quyền mạng toàn app. Lint vẫn chặn MissingClass, CI kiểm marker trong AAR, dùng aapt kiểm APK debug và tất cả APK release, giữ kiểm provider/quyền trong instrumentation và smoke release. Cần CI xác minh cả hai đường project dependency và Maven. |
| Cao (chặn CI) | Maven Central rate limit khi tải JaCoCo. Ba job ma trận cùng tải dependency khi cache lạnh. | Giới hạn một job ma trận chạy đồng thời, lưu cache Gradle trên main và các nhánh thang/dev dài hạn, retry lệnh Gradle build/Lint tối đa hai lần sau 30/90 giây khi log xác nhận HTTP 429 từ Maven Central. Giữ version và sàn coverage, log mọi lần thử. Lỗi compile/Lint/test hoặc rate limit kéo dài vẫn làm job fail. Build trước APK instrumentation, chạy test thiết bị một lần để giữ evidence benchmark nhất quán. |
| Cao (nghiệm thu release) | Lint và JVM fail nên chưa xác nhận APK sau nén, R8 consumer rules, soak và parity. | Giữ đủ CI trên API 24/29/35, coverage, kiểm kích thước ARM64 tối đa 20 MiB, ELF/ZIP alignment, mapping và smoke minified từ Maven AAR. Bắt buộc tên test parity, benchmark và lifecycle còn thiếu trong cổng XML, bổ sung Lint cho đường tích hợp Maven release. Số đo lần trước 35,91 MiB ARM64 vẫn là số đo trước cấu hình nén, cần số byte mới từ CI. |
| Cao (ổn định) | Rà vòng đời, lock capture/inference, quyền, route, callback, close và SDK model. Các test đã có bao phủ lỗi model, stop đồng thời, queue overflow, mic mute/route, mất focus, 100 chu kỳ và PCM dài. | Cần kết quả instrumentation thực, benchmark bộ nhớ/thread và kiểm hành vi OS trên máy thật. API 24–28 dựa vào trạng thái mic mà hệ điều hành cung cấp. |
| Cao (chất lượng sản phẩm) | FAR mặc định 63,12% trên ViYT-Diar có nhãn tay, cao hơn mục tiêu 15%. | Giữ cấu hình VAD, nghiệm thu trên bộ tiếng Việt nhãn nghe tay và mic điện thoại theo mục 2. |
| Trung bình (chuỗi cung ứng) | Phiên bản trực tiếp cố định và Gradle chặn dynamic/changing. SHA-256 hai model khớp spec. Chưa có checksum/lockfile toàn bộ dependency Maven. | Cần xác minh graph và checksum artifact từ CI tin cậy trước phát hành. |
| Trung bình (thiết bị) | Cổng emulator chưa đo đầy đủ pin, nhiệt, CPU, độ trễ vật lý, dung lượng cài và route thực. | Nghiệm thu ARM64, kernel 16 KiB, ít nhất một máy API 24, soak 2 giờ, thao tác thu hồi mic và sự cố audio thực theo mục 2. |

Kiểm tra cục bộ không cần Android build: 14 bài Python của cổng APK/ELF, manifest, Lint và retry đã đạt, gồm từ chối retry lỗi Lint/test/compile đồng thời với 429, hết retry vẫn fail, và retry thành công khi lỗi mạng đã hết. Cú pháp YAML/Bash/Python, XML manifest, UTF-8 và git diff --check đạt. SHA-256 model gốc và model tối ưu khớp spec. CI cần chạy lại để xác nhận bản sửa. Chưa có số coverage, kích thước APK mới hoặc kết quả Android runtime của lượt này.


### Rà lại cổng Android sau run 50593602427

| Mức độ | Phát hiện | Xử lý |
|---|---|---|
| Nghiêm trọng | APK debug còn tên provider ORT. AAR chính thức xác nhận tên lớp và package. AGP có nhánh giữ nút remove khi có selector, nên selector không bảo đảm APK sạch. | Loại theo khóa tên lớp trong VAD AAR. Giới hạn ngoại lệ MissingClass vào đúng nút chỉ thị. Sample dùng quy tắc từ SDK để kiểm chứng cả đường project và Maven. |
| Cao | Cổng APK debug chặn cả kiểm AAR, instrumentation và smoke release. Một lỗi có thể che lỗi độc lập. | Chạy các bước theo kết quả build đầu vào. Các cổng lỗi vẫn làm job thất bại và chặn upload gói phân phối. |
| Cao | Chưa có bằng chứng nghiệm thu release từ run này. | CI cần xác nhận Lint, coverage, instrumentation API 24/29/35, soak, số byte từng APK, alignment và smoke R8 trên Maven AAR. |

Thiết bị thật vẫn cần đo CPU, pin, PSS dài hạn, thời gian cài và mở APK nén, tương thích kernel 16 KiB, chuyển route Bluetooth/USB và tranh chấp mic theo OEM. Chất lượng nhận giọng tiếng Việt cần tập có nhãn theo điều kiện thu mục tiêu.

### Rà lại CI API 24 (run 50596682710)

- **Cao, chặn instrumentation.** ddmlib lỗi `Failed to install-write all apks` khi truyền APK test của SDK và APK debug của sample vào phiên cài đặt qua stdin. CI API 24 cài trực tiếp các APK độc lập bằng `adb install --no-streaming` và gọi cùng AndroidJUnitRunner. Báo cáo JUnit chỉ được tạo khi từng test có start và pass tương ứng, tổng số test khớp dòng OK và runner trả mã hoàn tất. Các cổng tên bài test, không skip, soak và benchmark tiếp tục áp dụng. API 29/35 vẫn dùng Gradle connected tests.
- **Cao, chặn release smoke.** Bỏ hai lệnh điều khiển Wi-Fi và dữ liệu toàn hệ thống. Trên API 24, shell bị từ chối quyền CHANGE_WIFI_STATE trước khi cài APK. Bản minify vẫn phải chạy VAD và kiểm quyền mạng cùng provider trên package đã cài. Kiểm tra chế độ máy bay thực hiện trên máy thật.
- **Trung bình, độ tin cậy CI.** Đặt đối số xuất benchmark trong DSL. Kiểm Package Manager và ghi dung lượng /data trước khi cài, dành 2 GiB cho /data và lưu log Package Manager khi có lỗi. Cổng XML chạy sau bước thực thi thành công để tránh báo thiếu kết quả như một lỗi độc lập khi khâu cài đặt thất bại.

[Job API 35 của run 50596682710](https://github.com/pnthang04/VAD-ondevice/actions/runs/50596682710/job/156122228741) đã đo APK debug đủ ABI 145,88 MiB, release universal 57,38 MiB và release theo ABI 13,07–16,92 MiB (ARM64 14,29 MiB). Đây là số đo cùng run, với APK debug làm mốc. Run đó qua ở API 29/35. Bản sửa API 24 cần một run mới để xác nhận.

## Studio Web

- Runtime ONNX Runtime Web 1.22.0 (MIT), bản WASM một luồng chạy trong Worker. Chỉ lấy bản phát hành tại CI, kiểm SHA-512 trước khi giải nén. Kiểm SHA-256 của model 16 kHz trước khi chép và kèm giấy phép trong bản phát hành.
- Playwright Core 1.52.0 (Apache-2.0) ghim SHA-512, dùng Chromium do Playwright chỉ định trong CI. CI ghim eSpeak NG 1.51+dfsg-12build1 và FFmpeg 7:6.1.1-3ubuntu5 từ kho Noble có chữ ký và checksum APT để tạo mẫu và ảnh động. GitHub Actions ghim SHA commit đầy đủ, Node ghim 22.16.0. Trình duyệt chỉ dùng tài nguyên cùng nguồn.
- GitHub Pages triển khai từ push lên main sau khi kiểm thử đạt.

### Khảo sát model hết lượt nói (v1.2)

- Ứng viên Smart Turn v3.2 CPU ONNX INT8, BSD-2-Clause, 8.679.182 byte (~8,28 MiB), Whisper Tiny encoder + bộ phân loại nhị phân. File ONNX dùng để đánh giá được lưu tại `data/smart-turn/` (Git bỏ qua), tải bằng `python reference/fetch_smart_turn.py --model-only` với SHA-256 cố định. Giấy phép và nguồn tại `models/smart-turn/`. Model nhận log-mel 80 × 800 từ tối đa 8 giây PCM mono 16 kHz. [Nguồn model](https://huggingface.co/pipecat-ai/smart-turn-v3).
- Thử nghiệm Python dùng NumPy và ONNX Runtime CPU sẵn có. `requests` dùng tải dữ liệu, `imageio-ffmpeg` (FFmpeg đã có sẵn) chỉ giải mã FLAC ngoại tuyến khi đánh giá. Không thêm thư viện vào ứng dụng hay thay đổi hợp đồng VAD. Khi tích hợp cần kiểm tra các toán tử INT8 trên ORT Mobile, dung lượng tải xuống cộng dồn với Silero/runtime, thời gian xử lý, RAM và pin trên Android ARM64.
- Chưa đưa Smart Turn vào sản phẩm v1.2. Phép đo mô phỏng cho F1 gộp thấp hơn baseline VAD 800 ms và tỷ lệ cắt lời cao hơn. Thu thêm dữ liệu hội thoại tiếng Việt có nhãn thủ công và tách người nói theo kế hoạch đợt 2. Xem [đánh giá hết lượt nói tiếng Việt](evaluation.md#đánh-giá-hết-lượt-nói-tiếng-việt-v12).
