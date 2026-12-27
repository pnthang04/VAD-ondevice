# Thông báo giấy phép bên thứ ba

Tài liệu này ghi nhận giấy phép của các thành phần bên thứ ba được xác định trong phạm vi Android VAD. Mã nguồn của dự án theo [MIT](../LICENSE). TEN VAD và WebRTC VAD chỉ được cài tạm trên CI để [so sánh](benchmarks.md), không nằm trong gói phân phối.

## Silero VAD

- Thành phần: model ONNX 16 kHz được đóng gói với Android; Gradle sao chép `models/optimized/silero_vad_16k.onnx` thành asset `silero_vad.onnx`.
- Giấy phép upstream: MIT, Silero Team. Văn bản được lưu nguyên văn tại `android/vad/src/main/assets/licenses/Silero-VAD-LICENSE.txt`.
- Nguồn: [Silero VAD v5.1.2 LICENSE](https://github.com/snakers4/silero-vad/blob/v5.1.2/LICENSE).
- Model chuyên biệt được tạo theo quy trình trong [`reference/specialize_model.py`](../reference/specialize_model.py), xem kết quả đánh giá tại [evaluation.md](evaluation.md). SHA-256 của các file hiện có trong repo (đo bằng `Get-FileHash -Algorithm SHA256`):
  - `models/silero_vad.onnx`: `f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31`.
  - `models/optimized/silero_vad_16k.onnx`: `4e3a3358bba74ff7cd2c9a34ad22104ffd74638d2e2d6802b5d8f38f3d88e39c`.
- Cần xác minh revision nguồn của model gốc, đối chiếu hash nguồn upstream và ghi nhận quá trình biến đổi để xác nhận quyền phân phối binary đã tối ưu.

## ONNX Runtime Android

- Thành phần: `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` (phiên bản khai báo trong `android/vad/build.gradle.kts`).
- Giấy phép upstream: MIT, Microsoft Corporation. Văn bản được lưu nguyên văn tại `android/vad/src/main/assets/licenses/ONNX-Runtime-LICENSE.txt`.
- Nguồn: [ONNX Runtime v1.32.0 LICENSE](https://github.com/microsoft/onnxruntime/blob/v1.32.0/LICENSE).
- Gói runtime có mã native và có thể chứa các thành phần phụ thuộc có giấy phép riêng. Nguồn rà soát là [ONNX Runtime v1.32.0 ThirdPartyNotices.txt](https://github.com/microsoft/onnxruntime/blob/v1.32.0/ThirdPartyNotices.txt) và các notice đi kèm artifact runtime thực tế. Cần kiểm kê SBOM và notice ứng với artifact cuối trước phát hành; hiện chưa kiểm kê các thành phần đó.

## Model nhận dạng tiếng Việt

- Thành phần: Zipformer transducer trong app ghi chú `android/notes`. SDK và app mẫu không dùng model này.
- Giấy phép: Apache-2.0 theo trang model [zzasdf/viet_iter3_pseudo_label](https://huggingface.co/zzasdf/viet_iter3_pseudo_label). Bản ONNX int8 lấy từ [csukuangfj/sherpa-onnx-zipformer-vi-int8-2025-04-20](https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-vi-int8-2025-04-20), trang này dẫn về model trên và không ghi giấy phép riêng.
- Gradle tải theo commit cố định và kiểm SHA-256. Văn bản giấy phép nằm tại `android/notes/src/main/assets/licenses/Zipformer-Vietnamese-LICENSE.txt` và xem được trong app.

## Model dấu câu tiếng Việt

- Thành phần: `models/punctuation/punctuation.onnx` trong app ghi chú `android/notes`. SDK và app mẫu không dùng model này.
- Model do dự án huấn luyện từ đầu, theo giấy phép MIT của dự án. Dữ liệu là phần tiếng Việt của [FineWeb-2](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2), giấy phép ODC-By 1.0, kèm điều khoản sử dụng của Common Crawl.
- Thông báo ghi công nằm tại `android/notes/src/main/assets/licenses/Punctuation-LICENSE.txt` và xem được trong app.

## Đóng gói thông báo

MIT yêu cầu giữ thông báo bản quyền và văn bản cấp phép khi phân phối các bản sao hoặc phần đáng kể của thành phần được cấp phép. Hai file MIT trong `src/main/assets/licenses/` được Gradle đóng gói vào AAR và merge vào APK của host theo cơ chế assets Android. CI kiểm tra cả hai file trong AAR release. Cần xác nhận artifact thực tế và bổ sung notice còn thiếu trước khi phân phối sản phẩm.

