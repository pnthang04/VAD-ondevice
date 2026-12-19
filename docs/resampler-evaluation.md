# Khảo sát resampler Android

Đo mô phỏng lại thuật toán tích phân hộp trong `PcmFrameAssembler.kt` tại nhánh `thang/dev/adr`, so sánh FIR sinc 257 tap, cửa sổ Hamming, cutoff 7,2 kHz, lấy mẫu bằng nội suy tuyến tính. Chưa chạy Kotlin hay đo thiết bị. Sin đầu vào PCM16 biên độ 0,5; đo biên độ tần số đích so với đầu vào, bỏ 200 mẫu ở mỗi đầu. Số âm là suy giảm (dB).

| Input | Tần số nguồn → đầu ra | Box | FIR |
|---|---|---:|---:|
| 44,1 kHz | 1 kHz → 1 kHz | −0,06 | −0,01 |
| 44,1 kHz | 6 kHz → 6 kHz | −2,38 | −0,52 |
| 44,1 kHz | 10 kHz → 6 kHz alias | −7,30 | −75,87 |
| 44,1 kHz | 12 kHz → 4 kHz alias | −11,54 | −76,28 |
| 48 kHz | 1 kHz → 1 kHz | −0,05 | −0,001 |
| 48 kHz | 6 kHz → 6 kHz | −1,89 | −0,002 |
| 48 kHz | 10 kHz → 6 kHz alias | −5,92 | −63,95 |
| 48 kHz | 12 kHz → 4 kHz alias | −9,54 | −71,41 |

Lọc hộp làm suy giảm vùng 6 kHz và triệt alias kém trên các tần số đã thử. FIR đối chứng không phải đề xuất cấu hình đã tối ưu: bộ lọc đối xứng phi nhân quả trong phép đo có độ trễ nhóm khi hiện thực causal là 128 mẫu nguồn, tức 2,90 ms ở 44,1 kHz và 2,67 ms ở 48 kHz. Đề xuất thử FIR/polyphase và đo CPU, pin, RAM, độ trễ thật cùng chất lượng VAD trước khi đổi code Android; không có số đo chi phí thực ở đây.

Với 10 giây đầu `test/clean/000.wav`, tạo tín hiệu 44,1/48 kHz bằng nội suy tuyến tính từ 16 kHz rồi hạ mẫu; SNR so tín hiệu 16 kHz gốc lần lượt box 21,52/21,46 dB và FIR 28,26/29,10 dB. Ở 16 kHz cả hai cho đúng mẫu gốc. Đây là tín hiệu tăng tần số tổng hợp, không có nội dung tự nhiên trên 8 kHz và không đại diện cho mic 44,1/48 kHz.

VAD trên 10 giây đầu của ba bản sạch test, so xác suất frame 16 kHz gốc. MAE là trung bình MAE từng bản; max là lớn nhất trên toàn bộ frame của ba bản. Thêm tone 12 kHz biên độ 0,05 vào tín hiệu sau tăng tần số, lượng tử PCM16 và kẹp về miền hợp lệ; đây là kích thích tổng hợp, không đại diện mọi nhiễu thực tế. Đếm bản có danh sách sự kiện hoặc chỉ số frame khác bản gốc:

| Rate | Tín hiệu | Bộ lọc | MAE | Max | Bản có sự kiện khác |
|---|---|---|---:|---:|---:|
| 44,1 kHz | Sạch | Box | 0,00299 | 0,12388 | 0/3 |
| 44,1 kHz | Sạch | FIR | 0,00337 | 0,18099 | 0/3 |
| 44,1 kHz | Tone 12 kHz | Box | 0,01881 | 0,45273 | 2/3 |
| 44,1 kHz | Tone 12 kHz | FIR | 0,00582 | 0,18662 | 0/3 |
| 48 kHz | Sạch | Box | 0,00283 | 0,11368 | 0/3 |
| 48 kHz | Sạch | FIR | 0,00344 | 0,17890 | 1/3 |
| 48 kHz | Tone 12 kHz | Box | 0,01939 | 0,53667 | 2/3 |
| 48 kHz | Tone 12 kHz | FIR | 0,00636 | 0,17581 | 1/3 |

Trong mẫu nhỏ này, mỗi sự kiện khác đều lệch một frame 32 ms; không có sự kiện bị thêm hoặc mất. Kết quả không chứng minh FIR luôn cho VAD tốt hơn, nhất là với tín hiệu sạch. FIR offline được căn thời gian với input để so chất lượng; khi triển khai streaming phải tính trễ nhóm.

Tái lập tại root với dữ liệu cục bộ và các thư viện sẵn có:

```powershell
python reference/diagnose_resampler.py
```

Sai khác xác suất và danh sách sự kiện từng bản lưu trong `data/public/eval/resampler_diagnostic.json` (chỉ lưu cục bộ). Không có audio nào được gửi ra ngoài máy.
