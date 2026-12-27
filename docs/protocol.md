# Giao thức đánh giá VAD tiếng Việt trong nền ồn

Tài liệu này được khóa trước khi huấn luyện model nào. Muốn đổi sau khi đã chạy tập test thì phải ghi vào [Nhật ký](#nhật-ký) và công bố cả kết quả theo bản cũ.

## Câu hỏi

Có thể làm Silero VAD bớt **bỏ sót tiếng nói khi nền ồn hoặc có nhạc** mà không báo nhầm nhiều hơn không?

Dự án từng định giảm báo nhầm. Kết quả trên tập phát triển cho thấy mục tiêu đó không còn nhiều chỗ để cải thiện:

| Quan sát trên tập phát triển | Silero, ngưỡng 0,5 |
|---|---:|
| Báo nhầm nằm trong 200 ms quanh lời nói có nhãn | 86% |
| Thời lượng tiếng ồn bị coi là tiếng nói | 0,4% |
| Bỏ sót, tiếng nói sạch | 3,8% |
| Bỏ sót, nhạc to bằng tiếng nói (0 dB) | 25,4% |
| **Bỏ sót khó** (định nghĩa ở phần Cách chấm) | **14,3%** |

## Dữ liệu

| Phần | Phát triển | Test đã khóa |
|---|---|---|
| Tiếng nói | 20 video ViYT-Diar, chỉ số dòng chia hết cho 5 | 80 video còn lại, không trùng mã video |
| Tiếng ồn, nhạc không lời | MUSAN, phần `dev` | MUSAN, phần `test` |

- MUSAN được chia theo nghệ sĩ hoặc theo cụm mười tệp ồn liền nhau, bằng hàm băm cố định. Phần `train` chỉ dùng để huấn luyện. Nhạc có lời và tệp có thể lẫn giọng người bị loại.
- Danh sách tệp và SHA-256: [tiếng nói phát triển](../reference/human_vad_manifest.json), [tiếng nói test](../reference/vi_test_manifest.json), [tiếng ồn và nhạc](../reference/nonspeech_manifest.json).
- **Kiểm nhãn.** Khoảng trống từ 2 giây mà bộ nhận dạng tiếng Việt nghe ra từ 1,5 token mỗi giây trở lên được coi là sai nhãn và không chấm. Ngưỡng này chọn trên tập phát triển, không dùng VAD nào. Kết quả: ba video có 128,9 giây sai nhãn, gồm `vi_050` (phát triển), `vi_026` và `vi_067` (test).

## Cách chấm

- Trộn từng video với tiếng ồn và nhạc ở 10, 5 và 0 dB, cộng bản sạch, thành bảy điều kiện. Mức dB tính trên đoạn có tiếng nói. Hạt giống ngẫu nhiên cố định.
- Lưới 10 ms, bỏ 200 ms ở mỗi bên của mép nhãn.
- **Bỏ sót khó:** trung bình tỷ lệ bỏ sót của bốn điều kiện 5 dB và 0 dB. Đây là chỉ số chính.
- Mỗi VAD có ngưỡng riêng, chọn trên tập phát triển sao cho báo nhầm gộp bảy điều kiện không vượt Silero ở ngưỡng 0,5. Tập test dùng nguyên ngưỡng đó. WebRTC chỉ trả có hoặc không nên giữ nguyên.
- Khoảng tin cậy 95% lấy mẫu lại theo video, 1000 lần, so theo cặp với Silero.
- Báo nhầm khi không ai nói đo bằng số lần mỗi giờ trên tiếng ồn và nhạc không trộn lời.

## Điều kiện đạt

Model mới chỉ thay Silero khi đạt **tất cả** trên tập test:

1. Bỏ sót khó giảm ít nhất 30% so với Silero, và khoảng tin cậy của mức giảm không chứa 0.
2. Bỏ sót trên tiếng nói sạch tăng không quá 0,5 điểm phần trăm.
3. Báo nhầm gộp tăng không quá 1 điểm phần trăm.
4. Số lần báo nhầm mỗi giờ trên tiếng ồn và trên nhạc không quá 1,25 lần Silero.
5. Tệp không lớn hơn model đang dùng (1.250.150 byte), cùng cấu trúc tính toán nên tốc độ không đổi.

Không đạt thì giữ Silero và công bố kết quả âm.

Tập test chỉ chạy **một lần** cho một ứng viên đã chốt cả trọng số lẫn ngưỡng. Các VAD khác chạy cùng lượt đó.

## Ứng viên đã khóa

Khóa ngày 24/12/2026, trước khi chạy tập test.

| Mục | Giá trị |
|---|---|
| Tệp | [`models/vad_noise_robust_16k.onnx`](../models/vad_noise_robust_16k.onnx) |
| SHA-256 | `a0a9d788eb1704ab6c35c5f449b0d41551598f3ae1c0a68461c5efc66b2e2d2e` |
| Ngưỡng | 0,5 |
| Cách tạo | Tinh chỉnh mọi lớp học được trên FLEURS tiếng Việt trộn MUSAN `train`, 6.000 bước, mỗi bước 64 đoạn 16 giây. Lấy 40% trọng số mới và 60% trọng số Silero gốc, rồi dịch đầu ra để điểm vận hành nằm ở 0,5 |

Kết quả trên tập phát triển, cũng là tập dùng để chọn ứng viên nên **không phải bằng chứng cuối**:

| Chỉ số | Silero | Ứng viên |
|---|---:|---:|
| Bỏ sót khó | 14,3% | 9,2% |
| Bỏ sót, tiếng nói sạch | 3,8% | 4,0% |
| Báo nhầm gộp | 6,1% | 6,1% |
| Báo nhầm mỗi giờ, tiếng ồn / nhạc | 21,9 / 21,6 | 14,6 / 7,2 |

Đã thử và không chọn: bản train 1.500 bước (bỏ sót khó 10,1% khi pha 50%), bản thêm sách nói và buổi họp tiếng Anh (9,7% đến 9,8%), và mọi bản không pha với trọng số gốc vì bỏ sót giọng sạch tăng tới 5,6–6,4%.

## Kết quả trên tập test

**Không đạt.** Ứng viên bỏ sót ít hơn Silero 24,0%, dưới mức 30% của điều kiện 1. Vì vậy SDK, app mẫu và bản web giữ nguyên Silero. Chạy một lần ngày 24/12/2026 trên 80 video, [lượt chạy](https://github.com/pnthang04/VAD-ondevice/actions/runs/51530856766), [số liệu gốc](benchmarks/noise-test.json).

| Điều kiện | Silero | Ứng viên | Thay đổi, CI 95% | Đạt |
|---|---:|---:|---|---|
| 1. Bỏ sót khó, giảm ít nhất 30% | 11,5% | 8,7% | giảm 24,0%; từ −3,80 đến −1,86 điểm | **Không** |
| 2. Bỏ sót, giọng sạch | 4,4% | 4,4% | từ −0,18 đến 0,15 điểm | Có |
| 3. Báo nhầm gộp | 5,4% | 5,0% | từ −0,88 đến −0,09 điểm | Có |
| 4. Báo nhầm mỗi giờ, tiếng ồn / nhạc | 27,6 / 13,6 | 17,3 / 3,5 | không tính | Có |
| 5. Kích thước tệp | 1.250.150 byte | như Silero | cùng cấu trúc | Có |

Bỏ sót theo từng điều kiện:

| Nền | Silero | Ứng viên |
|---|---:|---:|
| Giọng sạch | 4,4% | 4,4% |
| Tiếng ồn, 10 dB | 5,5% | 5,4% |
| Tiếng ồn, 5 dB | 6,5% | 6,1% |
| Tiếng ồn, 0 dB | 11,3% | 7,6% |
| Nhạc, 10 dB | 6,2% | 6,2% |
| Nhạc, 5 dB | 9,1% | 7,9% |
| Nhạc, 0 dB | 18,9% | 13,2% |

Cách đọc kết quả:

- Mức cải thiện là có thật theo khoảng tin cậy, nhưng nhỏ hơn mức đã đặt ra. Nó tập trung ở nền to nhất (0 dB). Ở 10 dB và giọng sạch, hai model gần như nhau.
- Trên tập phát triển, mức giảm là 35,6%. Ứng viên được chọn trên chính tập đó nên con số ấy lạc quan hơn, và đây là lý do cần tập test riêng.
- Tập test này đã dùng xong. Ứng viên khác phải được chấm trên dữ liệu mới, chưa model nào của dự án chạy qua.

## Giới hạn

- Tiếng ồn được trộn bằng máy tính, không phải thu trong phòng ồn. Người nói thật thường nói to hơn khi ồn.
- Tiếng nói là video YouTube, chưa phải mic điện thoại. Tập thu bằng điện thoại vẫn cần làm sau.
- Không rõ Silero và các VAD khác đã huấn luyện trên MUSAN hay chưa.

## Nhật ký

- 24/12/2026: bản đầu.
- 24/12/2026, trước khi chạy test: khóa ứng viên. Điều kiện 5 ghi lại theo số byte vì tệp Silero đang dùng nặng 1.250.150 byte, tức 1,25 MB khi làm tròn.
- 24/12/2026: lượt chạy test đầu tiên ([51522196629](https://github.com/pnthang04/VAD-ondevice/actions/runs/51522196629)) dừng ở bước tải video, trước mọi bước chấm điểm, nên chưa có kết quả nào. Thêm thử lại khi tải rồi chạy lại với đúng ứng viên và ngưỡng đã khóa.
- 24/12/2026: chạy tập test một lần, ứng viên không đạt điều kiện 1. Giữ Silero. Workflow chấm điểm chuyển sang chỉ chạy bằng tay.

## Model dấu câu và viết hoa

Khóa ngày 27/12/2026, trước khi huấn luyện. Model đọc chữ thường không dấu câu và gán cho mỗi tiếng một dấu (không, phẩy, chấm, hỏi) và một kiểu chữ (thường, hoa đầu, hoa hết). Mã: [`reference/punctuation.py`](../reference/punctuation.py).

- **Mốc so sánh:** [`multilingual-punctuation-truecase-small`](https://huggingface.co/Horizon-Labs/multilingual-punctuation-truecase-small), 140 triệu tham số, 268 MB. Nó đọc đúng những tiếng như model của dự án.
- **Dữ liệu huấn luyện:** FineWeb-2 tiếng Việt, phần `train`. Chọn cấu hình chỉ dựa trên 2 triệu tiếng cuối phần này.
- **Dữ liệu test, chấm một lần:** 1.500 đoạn từ phần `test` của FineWeb-2, và các bài FLORES-200 `devtest` tiếng Việt.
- **Cách chấm:** micro-F1 trên phẩy, chấm, hỏi; micro-F1 trên chữ hoa. `!` và `…` tính là chấm. Vị trí có `:`, `;` hoặc gạch ngang không tính cho cả hai model.

Đạt khi có đủ:

1. Trên từng tập test, F1 dấu câu và F1 chữ hoa đều không kém mốc quá **0,05**.
2. File ONNX dưới **20 MB**.
3. Xử lý 128 tiếng dưới **50 ms** trên một luồng CPU máy tính.

Không đạt thì app giữ chữ không dấu câu, và kết quả vẫn được ghi lại.

### Kết quả vòng 1: không đạt

Chấm một lần ngày 27/12/2026. Model 9,4 MB, 128 tiếng mất 11,7 ms trên một luồng CPU. Số đầy đủ: [`punctuation.json`](benchmarks/punctuation.json).

| Tập test | Model nhỏ: dấu câu / chữ hoa | Mốc: dấu câu / chữ hoa | Chênh |
|---|---:|---:|---:|
| FineWeb-2 | 0,548 / 0,753 | 0,716 / 0,822 | −0,168 / −0,069 |
| FLORES-200 | 0,631 / 0,804 | 0,757 / 0,857 | −0,127 / −0,052 |

Điều kiện 2 và 3 đạt, điều kiện 1 trượt ở cả bốn điểm. Model này không được đưa vào app.

**Nguyên nhân**, tìm trên 1.500 đoạn của phần `train` chưa dùng để huấn luyện: model chỉ thấy 17% dấu chấm cuối đoạn, mốc thấy 90%. Bỏ tiếng cuối mỗi đoạn, F1 dấu câu là 0,669 so với 0,694. Khi huấn luyện, chữ được cắt ở vị trí bất kỳ, nên model chưa từng gặp chỗ bắt đầu và kết thúc của một đoạn.

### Vòng 2

Khóa ngày 27/12/2026, trước khi huấn luyện tiếp. Thay đổi duy nhất về phương pháp: dữ liệu có dấu hiệu bắt đầu và kết thúc đoạn, và model học tiếp từ vòng 1.

- **Mốc so sánh, cách chấm và ba điều kiện đạt:** giữ nguyên.
- **Dữ liệu test mới, chấm một lần:** 1.500 đoạn khác của phần `test` FineWeb-2, và phần `dev` của FLORES-200. Cả hai chưa được model nào của dự án đọc.
- Nếu trượt thì dừng hướng này, không có vòng 3 trên cùng loại dữ liệu.

### Kết quả vòng 2: đạt

Chấm một lần ngày 27/12/2026. Model 9,4 MB, 128 tiếng mất 14,9 ms trên một luồng CPU. Các đoạn test không trùng đoạn nào của vòng 1.

| Tập test | Model nhỏ: dấu câu / chữ hoa | Mốc: dấu câu / chữ hoa | Chênh |
|---|---:|---:|---:|
| FineWeb-2 | 0,763 / 0,857 | 0,717 / 0,815 | +0,045 / +0,042 |
| FLORES-200 | 0,762 / 0,869 | 0,782 / 0,876 | −0,020 / −0,007 |

Cả ba điều kiện đều đạt, nên model được đưa vào app ghi chú: [`models/punctuation`](../models/punctuation).

**Đọc kết quả này cho đúng:**

- Model nhỏ hơn mốc trên FineWeb-2 một phần vì nó học từ chính nguồn đó. FLORES-200 là phép so công bằng hơn, và ở đó nó kém mốc một chút.
- Đây là vòng thứ hai, vòng 1 đã trượt. Hai vòng dùng dữ liệu test khác nhau.
- Tập test là chữ viết đúng. Trên chữ do bộ nhận dạng nghe từ 38 bản ghi giọng đọc của tập phát triển, F1 dấu câu là 0,73 và F1 chữ hoa là 0,78. Số này chỉ để tham khảo.
