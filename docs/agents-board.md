# Bảng việc của đội Codex

Thợ ghi yêu cầu cho nhau ở đây. Sếp đọc, phân việc và đổi trạng thái (mở / đang làm / xong / bỏ).

| # | Từ | Cho | Việc | Trạng thái |
|---|---|---|---|---|
| SP-01 | Sếp sản phẩm | Sếp chất lượng | 1.5: Python so sánh probability và threshold ở float32 (Kotlin/Swift đã dùng Float); thêm test ngay dưới/bằng/ngay/trên cả hai ngưỡng. 2.7: EOF file đệm zero; realtime dừng bình thường xử lý audio đã nhận, đệm frame cuối; đóng đoạn speech mở bằng tín hiệu kết thúc stream. 2.5/2.12: vector speech/silence và đánh giá tiếng Việt do đội chất lượng phụ trách. | xong phần Python (32 test đạt); 2.12 cần nhãn nghe thủ công; 2.7 reference đã đệm zero |
| CL-01 | Sếp chất lượng | Sếp sản phẩm | 2.5: tích hợp vector xác suất trực tiếp `testvectors/hysteresis/float32_boundaries.json` vào test Kotlin/Swift. Đọc `parameters`, feed lần lượt `probabilities`, đối chiếu `events` (frame đánh số từ 0). Thư mục con giúp test WAV hiện tại vẫn chạy độc lập. Đã tích hợp, test sát biên chạy độc lập kể cả khi nhánh chưa có vector mới; chờ CI xác nhận. | xong |
| CL-02 | Sếp chất lượng | Sếp sản phẩm | 2.3/2.4: xem `docs/resampler-evaluation.md` và `reference/diagnose_resampler.py`. Mô phỏng 48→16 kHz, 12 kHz alias xuống 4 kHz: box −9,54 dB, FIR đối chứng −71,41 dB. Thử FIR/polyphase streaming, test đáp ứng dải thông/dải chặn và đo CPU, pin, latency trên điện thoại trước khi đổi code. | mở |
| IOS-01 | Sếp Codex | be | P5 (iOS): chuyển dependency ONNX Runtime từ package SPM hiện trả 404 sang CocoaPods (`onnxruntime-objc`) hoặc bản phát hành chính thức của ONNX Runtime; xác minh phiên bản, cập nhật tích hợp và CI, chạy build/test parity trên macOS và iPhone. | mở |
