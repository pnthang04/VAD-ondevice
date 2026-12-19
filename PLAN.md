# PLAN — VAD on-device cho mobile

## Mục tiêu
Phát hiện giọng nói (speech / non-speech) theo thời gian thực, chạy hoàn toàn trên thiết bị (không gửi audio lên server), trên Android và iOS.

## Lựa chọn kỹ thuật (mặc định, có thể đổi sau)
| Hạng mục | Chọn | Lý do |
|---|---|---|
| Model | Silero VAD (ONNX, MIT) | Nhỏ (~2 MB), chính xác, chạy tốt trên CPU di động |
| Runtime | ONNX Runtime Mobile | Có SDK cho cả Android và iOS |
| Android | Kotlin | Ngôn ngữ chính của Android |
| iOS | Swift | Ngôn ngữ chính của iOS |
| Chuẩn kiểm thử | Python reference + test vector | Đảm bảo Android/iOS cho kết quả khớp nhau |

## Cấu trúc repo
```
AGENTS.md            quy ước cho agent
PLAN.md              file này
core/spec.md         hợp đồng kỹ thuật (format audio, frame, ngưỡng, API)
models/              model ONNX
reference/           Python: chạy model gốc, sinh test vector
testvectors/         audio mẫu + kết quả mong đợi (dùng chung)
android/             module Android (Kotlin)
ios/                 module iOS (Swift)
```

## Milestone
- **M0 — Nền tảng:** khung repo, spec, tải model. (đang làm)
- **M1 — Reference Python:** chạy Silero qua ONNX Runtime, áp hysteresis, sinh test vector.
- **M2 — Android:** wrapper Kotlin + ONNX Runtime, pass test vector, đo độ trễ và CPU.
- **M3 — iOS:** wrapper Swift, pass cùng test vector.
- **M4 — Tối ưu & đóng gói:** giảm độ trễ, kiểm tra pin, API public ổn định, ví dụ sử dụng.

## Tiêu chí chấp nhận (sẽ tinh chỉnh sau khi có số đo)
- Kết quả trên Android/iOS khớp Python reference (sai khác xác suất < 1e-3 trên test vector).
- Độ trễ xử lý một frame 32 ms: dưới 5 ms trên thiết bị tầm trung (đo, chưa chốt).
- Không gửi audio ra ngoài thiết bị.

## Việc chưa quyết (cần bạn xác nhận)
- Thiết bị mục tiêu tối thiểu (Android API level, iOS version).
- Có cần hỗ trợ đa ngôn ngữ/đa giọng không (ảnh hưởng đến ngưỡng và test set).
- Đóng gói: thư viện (AAR, XCFramework) hay chỉ mã nguồn mẫu.
