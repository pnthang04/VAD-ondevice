# Giai đoạn 1 — Tối ưu model VAD

**Kết luận — đạt khảo sát trên máy tính.** Đề xuất `models/optimized/silero_vad_16k.onnx` (FP32). Giảm 43,28% kích thước, xác suất và quyết định hysteresis khớp tuyệt đối trên tập đã đo. Chưa đổi model Android.

**Đã làm.** Thợ AI tạo bốn biến thể bằng `reference/optimize_model.py`, `reference/specialize_model.py`; thợ benchmark đo các cấu hình session. Sếp hoàn thiện harness `reference/benchmark_optimized.py`, thêm phép đo độc lập `reference/benchmark_timing.py` và ghi IOS-01 vào `team/BOARD.md` cho mốc P5.

**Phương pháp.** Windows 11 x64, AMD Ryzen 5 5600H (6 lõi/12 luồng), ORT 1.32.0 CPUExecutionProvider, intra/inter-op 1, sequential. ONNX 1.17.0, NumPy 1.26.4, ml_dtypes 0.5.4, psutil 7.2.2. Chỉ dùng thư viện sẵn có và `data/.venv`.
- Cùng 120 WAV từ tập test FLEURS tiếng Việt + ESC-10 (`data/public/eval/test`, sạch/20/10/5/0 dB, 153.960 frame), 16 kHz, 512 mẫu, context 64, state liên tục và reset mỗi WAV, đệm zero ở EOF. F1/Miss/FAR theo `evaluate.py`, nhãn tổng hợp RMS, mặc định 0,50/0,35 và 3/10 frame.
- Latency chỉ tính `session.run`, warmup 100 frame, 3 lượt streaming đầy đủ trên `clean/000.wav` và `0db/000.wav`, 13.344 lần gọi/cấu hình. Mỗi cấu hình một tiến trình mới; RSS là mức tăng Windows working set từ trước khi tạo session đến sau các lượt đo (MiB), gồm chi phí tiến trình/runtime.

| Model / cấu hình | Byte | p50 / p95 (ms) | RSS Δ (MiB) | F1 / Miss / FAR (%) | Max / mean \|Δp\| | Frame \|Δp\| ≥ 1e-3 |
|---|---:|---:|---:|---:|---:|---:|
| Gốc — ALL (baseline) | 2.204.103 | 0,242 / 0,319 | 13,93 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| Gốc — DISABLE | 2.204.103 | 0,276 / 0,424 | 13,83 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| Gốc — BASIC | 2.204.103 | 0,257 / 0,346 | 13,89 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| Gốc — EXTENDED | 2.204.103 | 0,245 / 0,365 | 13,79 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| Gốc — giống Android (ALL, spinning off) | 2.204.103 | 0,247 / 0,328 | 13,93 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| Gốc — ALL, arena off | 2.204.103 | 0,241 / 0,324 | 14,11 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| Gốc — ALL, memory pattern off | 2.204.103 | 0,278 / 0,356 | 14,02 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| ONNX offline EXTENDED | 2.196.266 | 0,246 / 0,328 | 13,16 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| ORT format EXTENDED | 2.236.544 | 0,247 / 0,330 | 10,40 | 84,58 / 26,60 / 1,45 | 0 / 0 | 0 |
| **16 kHz FP32** | **1.250.150** | **0,230 / 0,314** | **9,32** | **84,58 / 26,60 / 1,45** | **0 / 0** | **0** |
| 16 kHz INT8 động | 864.199 | 0,230 / 0,304 | 9,03 | 84,44 / 26,83 / 1,32 | 0,202394 / 0,004478 | 63.963 |

- Offline ONNX/ORT nạp với DISABLE, tránh layout tối ưu riêng x64 khi xuất EXTENDED. Hai bản 16 kHz chạy ALL, spinning off. Model gốc có `If` chọn `sr == 16000`, mỗi nhánh 80 node/15 initializer. FP32 giữ nhánh 16 kHz, bỏ `If` và input `sr`; wrapper hiện tại cần chỉnh cách gọi khi tích hợp. INT8 động lượng tử hóa hai Gemm thành MatMulInteger, sáu Conv vẫn FP32.
- **INT8 không tương đương**: 63.963/153.960 frame vượt hoặc bằng 1e-3, 405 quyết định hysteresis khác, F1 giảm 0,14 điểm phần trăm. Mọi bản FP32 có 0 quyết định khác. Hai vector WAV (126 frame) cũng khớp tuyệt đối với mọi cấu hình FP32; INT8 lệch đến 0,013136 dù sự kiện vector trùng.
- Đề xuất 16 kHz FP32: so baseline ALL, p50 giảm 4,90%, p95 giảm 1,62%, RSS Δ giảm 33,06%. So cấu hình hiện dùng Android trên PC, p50/p95 giảm 6,83%/4,26%. ORT format làm file lớn hơn 1,47% và offline ONNX chỉ giảm 0,36%.

**Đã kiểm chứng.** `data/.venv/Scripts/python.exe -B -m pytest reference -q --basetemp data/pytest-stage-1-verified` đạt 32 passed. ONNX checker đạt cho model gốc/16 kHz/INT8; các artifact tải và chạy thực. SHA-256 gốc `f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31` khớp trước/sau; hash mọi biến thể khớp các kết quả.
- Kết quả thô theo SNR, xác suất, vector và từng lượt latency/RSS ở [session/offline](stage-1-results.json), [16 kHz/INT8](stage-1-variants.json), [timing](stage-1-timing.json).
- Tái lập ở root repo với Python/venv đã có các phiên bản ở trên: `data/.venv/Scripts/python.exe reference/optimize_model.py`, `data/.venv/Scripts/python.exe reference/specialize_model.py`, `data/.venv/Scripts/python.exe reference/benchmark_optimized.py`, `data/.venv/Scripts/python.exe reference/benchmark_timing.py`.

**Tự phản biện.** Lượt đầu có timing dao động theo thứ tự chạy và đếm nhầm số frame có p ≥ 1e-3 thành số sai khác. Sếp sửa harness, xác nhận max sai khác bằng 0 ở các cấu hình cũ, tính lại count đúng, kiểm vector từng cấu hình và đo timing/RSS riêng với warmup. Chạy lại riêng 16 kHz bằng script timing đạt p50/p95 0,231/0,337 ms, cho thấy p95 dao động. Cài ONNX mới treo ở giải phụ thuộc, chuyển sang 1.17.0 và ml_dtypes 0.5.4 trong venv thành công.
**Chưa kiểm chứng.** Đây là số đo PC, chưa đo Android ARM64/iPhone, pin, PSS, APK/AAR hoặc nhãn thủ công. Chênh lệch latency nhỏ cần A/B trên điện thoại; nhãn RMS chỉ là proxy. Tính tương thích ORT/offline theo phiên bản runtime và thiết bị đích cần kiểm tra (tham khảo [graph optimization](https://onnxruntime.ai/docs/performance/model-optimizations/graph-optimizations.html), [ORT format](https://onnxruntime.ai/docs/performance/model-optimizations/ort-format-models.html)).

**Đề nghị commit sau khi duyệt.** `thang/dev/ml`: `perf(reference): specialize silero vad for 16 khz` (generator + model), `test(eval): benchmark optimized vad variants` (harness), `docs(eval): report model optimization results` (báo cáo + JSON). `main`: `docs(agents): schedule ios runtime migration` (BOARD). Chưa commit/push theo yêu cầu.
**Cần người dùng.** Khi đến mốc đo thiết bị, cung cấp Android thật để kiểm tra parity, latency, RAM và pin trước khi đổi model; hiện chưa cần đổi ứng dụng.
