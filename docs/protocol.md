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

## Giới hạn

- Tiếng ồn được trộn bằng máy tính, không phải thu trong phòng ồn. Người nói thật thường nói to hơn khi ồn.
- Tiếng nói là video YouTube, chưa phải mic điện thoại. Tập thu bằng điện thoại vẫn cần làm sau.
- Không rõ Silero và các VAD khác đã huấn luyện trên MUSAN hay chưa.

## Nhật ký

- 24/12/2026: bản đầu.
- 24/12/2026, trước khi chạy test: khóa ứng viên. Điều kiện 5 ghi lại theo số byte vì tệp Silero đang dùng nặng 1.250.150 byte, tức 1,25 MB khi làm tròn.
- 24/12/2026: lượt chạy test đầu tiên ([51522196629](https://github.com/pnthang04/VAD-ondevice/actions/runs/51522196629)) dừng ở bước tải video, trước mọi bước chấm điểm, nên chưa có kết quả nào. Thêm thử lại khi tải rồi chạy lại với đúng ứng viên và ngưỡng đã khóa.
