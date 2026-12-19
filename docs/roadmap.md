# Roadmap sản phẩm VAD on-device

## 1. Định hướng

- **Giả định sản phẩm:** SDK VAD cho lập trình viên tích hợp vào ứng dụng ghi chú giọng nói, điều khiển bằng giọng nói hoặc hội thoại. App mẫu Android giúp thử trực tiếp và chẩn đoán chất lượng. SDK phát hiện mọi giọng nói nghe được, kể cả giọng nền. Phạm vi đầu tiên là tiếng Việt, chạy foreground, offline hoàn toàn.
- **Giả định nền tảng:** Android trước (API 24 hiện tại, ưu tiên máy arm64 phổ thông và tầm trung), cung cấp AAR và APK mẫu. iOS triển khai sau khi Android đạt chất lượng sản phẩm. Người dùng cần xác nhận phân khúc thiết bị, hình thức phân phối và trường hợp sử dụng chính.
- Giữ hợp đồng [docs/spec.md](spec.md): mono 16 kHz, frame 512 mẫu/32 ms, xác suất và sự kiện bắt đầu/kết thúc speech, state/context theo stream. Giữ mặc định 0,50/0,35, min speech 96 ms, min silence 320 ms cho đến khi có bằng chứng trên nhãn thủ công. Mọi thay đổi hợp đồng cần ghi Changelog và đồng bộ reference, Android, iOS cùng test vector liên quan.

### Hiện trạng

- [v1.0.0](releases.md#v100--proof-of-concept) là POC. Android hiện có mã thu mic, FIR resample, model 16 kHz chuyên biệt, API vòng đời và lỗi có kiểu, app mẫu, test JVM/instrumentation và workflow CI. Ứng viên [v1.1.0-alpha.1](releases.md) được cấu hình tại `com.example.vad:vad:1.1.0-alpha.1`; app mẫu dùng `versionName = 1.1.0-alpha.1`, `versionCode = 2`. Workflow khai báo artifact `vad-maven` và `vad-sample-debug`; chưa có bằng chứng ở tài liệu này rằng CI đã chạy đạt hoặc artifact đã được kiểm tra. Cần xác minh CI và thử trên thiết bị thật.
- [Đánh giá tiếng Việt](evaluation.md) ghi nhận 32 test Python đạt. F1 trên nhãn tổng hợp là 84,58% với mặc định và 89,65% với cấu hình 0,25/0,15/480 ms, kèm đánh đổi FAR tăng từ 1,45% lên 10,20%. Delay thay đổi nhiều theo cách chọn biên RMS. Chưa có nhãn nghe thủ công và chưa đo hiệu năng điện thoại.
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
| P1 — Android alpha (v1.1.0-alpha.1) | CI reference, JVM và instrumentation emulator xanh, có số test thực chạy, vector đạt, artifact AAR/metadata (`vad-maven`) và APK debug (`vad-sample-debug`) tải được từ cùng workflow run, nội dung AAR kiểm tra đạt. APK cài được trên ít nhất một máy thật; khởi động/thu/dừng mic và chạy offline thành công. Đã kiểm tra nguồn gốc model/dữ liệu; các lỗi nghiêm trọng từ review được xử lý. |
| P2 — Baseline tiếng Việt và điện thoại | Có quyết định U3 về mục tiêu nghiệm thu, bộ thu có nhãn thủ công đủ theo mục 2, dev/test tách người nói, khóa test. Có số đo mặc định trên dev, baseline đầy đủ CPU/pin/RAM/độ trễ/kích thước/ổn định trên ma trận máy và báo cáo sai lệch theo nhóm. Hoàn tất mô phỏng resampler trên dev. Có thể ghi nhận mục tiêu chưa đạt để giao việc P3. |
| P3 — Android beta đạt chất lượng | Chốt model/ngưỡng/resampler bằng dev, kiểm tra một lần trên test độc lập. Đạt toàn bộ tiêu chí mục 2 và CI xanh với cấu hình cuối. Nếu test thất bại, ghi kết quả, sửa trên dev và chuẩn bị tập test độc lập mới cho lần duyệt tiếp. |
| P4 — Android sẵn sàng sản phẩm | AAR phiên bản cố định tích hợp được từ Maven/AAR vào host sạch; API, tài liệu, quản lý lỗi, giấy phép và riêng tư đầy đủ. Lặp nghiệm thu mục 2 bằng bản release. Pilot với ≥ 10 người dùng mục tiêu/≥ 30 phiên dùng thực (mục tiêu đề xuất), không còn lỗi chặn sử dụng đã biết, 0 crash/ANR quan sát được. Người dùng duyệt bản phát hành và hình thức thương mại/phân phối. Ghi phiên bản, commit/model hash và kết quả; không yêu cầu Git tag hoặc GitHub Release. |
| P5 — iOS | Swift package, luồng mic và resample có parity vector; CI macOS/simulator/build device xanh, chạy thật trên iPhone. Nghiệm thu lại chất lượng tiếng Việt, độ trễ, pin, kích thước và ổn định theo mục tiêu đã duyệt cho iOS trước khi phân phối. |

## 4. Task triển khai

Mỗi dòng là một đầu việc nhỏ để giao `gpt-6-luna`. Các file mới dự kiến được đánh dấu `(mới)`. Ký hiệu đường dẫn: `K` = `android/vad/src/main/java/com/example/vad/`, `T` = `android/vad/src/test/java/com/example/vad/`, `I` = `android/vad/src/androidTest/java/com/example/vad/`, `S` = `android/sample/src/main/`, `ST` = `android/sample/src/androidTest/java/com/example/vad/sample/`. Phụ thuộc `U` xem mục 5.

Các task cùng nhóm **∥** được phép chạy song song khi đã đủ phụ thuộc và khác file. Ưu tiên hoàn thành mốc theo thứ tự, riêng chuẩn bị dữ liệu/thiết bị và rà giấy phép có thể làm ngay. Giao việc theo `docs/agents-board.md`, kiểm tra usage trước mỗi đợt, dùng đúng nhánh theo AGENTS.md. Khi cần sửa thêm file, sếp phân lại phạm vi trước khi giao. Build/test Android thực hiện trên CI; máy phát triển hiện thiếu RAM và ổ đĩa nên không cài thêm công cụ hoặc build Android cục bộ.

| ID / mốc | Vai | File được sửa (phạm vi dự kiến) | Tiêu chí đạt | Phụ thuộc / song song |
|---|---|---|---|---|
| A1 / P1 | be | `.github/workflows/android.yml`, `android/vad/build.gradle.kts` | Reference, JVM, emulator tests chạy thật và xanh, AAR release kèm metadata Maven và APK debug artifact có thể tải, nội dung AAR được kiểm tra. | — / ∥1 |
| A2 / P1 | tester | `I/RealtimeVadInstrumentedTest.kt`, `ST/RealtimeVadInstrumentedTest.kt` | Kiểm tra model thật, EOF, lỗi/stop, start lại và giải phóng mic; CI chạy test đã cập nhật. | — / ∥1 |
| A3 / P1 | ai | `docs/third-party-licenses.md`, `android/vad/src/main/assets/licenses/` | Kiểm kê SHA/revision, giấy phép và notice model/runtime/data, quyền phân phối chưa rõ phải có người xử lý. | — / ∥1 |
| A4 / P1 | release | `docs/releases.md` | Ghi liên kết CI/artifact, review độc lập và kết quả smoke test offline máy thật, đánh dấu đúng mục đã có bằng chứng. | A1, A2, A3, U1 |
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
| C6 / P3 | fe | `S/java/com/example/vad/sample/MainActivity.kt`, `S/AndroidManifest.xml` | UI tiếng Việt thể hiện mic/quyền, trạng thái, lỗi và dừng an toàn theo lifecycle; hiển thị thống kê độ trễ rõ nghĩa, dùng API SDK. | B3 / ∥4 |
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
- **U4 — Phát hành và giấy phép:** chọn giấy phép cho mã dự án và xác nhận quyền phân phối model/phụ thuộc theo [kiểm kê giấy phép](third-party-licenses.md), duyệt chính sách riêng tư, pháp nhân, tọa độ Maven và định danh app. Tuyển người pilot, cấp tài khoản phát hành phù hợp (Google Play/App Store hoặc registry), quản lý khóa ký. Duyệt bản phát hành và merge main. Không đưa secret vào repo.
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
