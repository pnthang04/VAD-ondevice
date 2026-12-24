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
5. Kích thước không quá 1,25 MB, cùng cấu trúc tính toán nên tốc độ không đổi.

Không đạt thì giữ Silero và công bố kết quả âm.

Tập test chỉ chạy **một lần** cho một ứng viên đã chốt cả trọng số lẫn ngưỡng. Các VAD khác chạy cùng lượt đó.

## Giới hạn

- Tiếng ồn được trộn bằng máy tính, không phải thu trong phòng ồn. Người nói thật thường nói to hơn khi ồn.
- Tiếng nói là video YouTube, chưa phải mic điện thoại. Tập thu bằng điện thoại vẫn cần làm sau.
- Không rõ Silero và các VAD khác đã huấn luyện trên MUSAN hay chưa.

## Nhật ký

- 24/12/2026: bản đầu.
