# Đánh giá Silero VAD trên tiếng Việt

Ngày đo 19/12/2026. Silero VAD v5 trong repo chạy thật bằng Python 3.12.10, NumPy 1.26.4 và ONNX Runtime 1.32.0 (CPU).

**Kết quả kiểm tra bổ sung:** Độ trễ gộp khoảng 1,2 s trong bảng cũ được tính theo nhãn năng lượng 1%. Với proxy biên 10% trên cùng tín hiệu, test gộp có delay 491,8 ms, Miss 18,92% và FAR 9,23%; các tỷ lệ dựa trên nhãn khác nhau. Chưa có nhãn nghe thủ công để xác định độ trễ thực; giữ mặc định hiện tại.

**Kết luận.** Với bộ nhãn tổng hợp này, bộ tham số ưu tiên phát hiện giọng nói `start=0.25`, `end=0.15`, min speech 96 ms, min silence 480 ms đạt F1 test 0,897 so với 0,846 của mặc định. Tỷ lệ bỏ sót giảm 8,69 điểm phần trăm, còn tỷ lệ báo nhầm tăng 8,75 điểm phần trăm. Nên thử cấu hình này khi ưu tiên giữ lời nói và chấp nhận giữ trạng thái SPEECH lâu hơn. Đề nghị giữ cấu hình mặc định hiện tại cho đến khi kiểm tra trên bản thu điện thoại có nhãn thủ công, đặc biệt với tiếng nền kéo dài.

## Nguồn và phân hoạch

- FLEURS `vi_vn` của Google Research, CC BY 4.0, sử dụng archive dev và test chính thức. Bài báo mô tả ba tập train/dev/test có người nói riêng biệt. Thiếu ID người nói công khai trong tên tệp WAV nên số người nói trong mẫu rút ra chưa xác định được. [Dataset](https://huggingface.co/datasets/google/fleurs), [bài báo](https://arxiv.org/abs/2205.12446).
- ESC-10 (tập con ESC-50), CC BY 3.0, chọn 8 clip nhiễu cho dev ở fold 1 và 8 clip cho test ở fold 2, với các nguồn âm thanh gốc khác nhau. Gồm mưa, sóng biển, trực thăng và lửa nổ lách tách. [Dataset và attribution](https://github.com/karolpiczak/ESC-50).
- Lấy mẫu câu không hoàn lại bằng NumPy RNG seed `20261219` cho dev và `20261220` cho test. Không chuyển câu hoặc clip nhiễu giữa hai tập.
- Tổng tải thực tế **766.075.426 byte** (766,08 MB theo hệ thập phân), trong giới hạn 1 GB. URL cố định, giấy phép và nguồn gốc xem [data/public/README.md](../data/public/README.md).

| Tập | Câu gốc | Bản ghi mỗi SNR | Thời lượng mỗi SNR | Vùng speech mỗi SNR | Tổng frame (5 điều kiện) |
|---|---:|---:|---:|---:|---:|
| Dev | 48 | 16 | 640,026 s | 576,420 s | 100.045 |
| Test | 72 | 24 | 984,936 s | 893,350 s | 153.960 |

Tổng 200 WAV/TXT, khoảng 135,4 phút audio trộn trên cả năm điều kiện. Cùng một bản ghi sạch được dùng lại tại các SNR khác nhau để so sánh trực tiếp.

## Tạo nhãn và trộn nhiễu

1. Đọc WAV float32 16 kHz của FLEURS và WAV PCM16 44,1 kHz của ESC-10. Lọc thông thấp FIR windowed-sinc rồi nội suy về 16 kHz cho nhiễu.
2. Tách biên câu bằng RMS khối 10 ms trên tín hiệu gốc. Khối hoạt động khi RMS đạt ít nhất 1% RMS khối lớn nhất của câu và ít nhất 0,0001. Lấy từ khối hoạt động đầu đến cuối, thêm đệm tối đa 20 ms hai đầu. Chuẩn hóa mỗi câu về RMS 0,06.
3. Ghép ba câu cho mỗi bản ghi, thêm 1 s im lặng đầu, 1,2 s cuối và khoảng lặng ngẫu nhiên 200–1.500 ms giữa các câu. Vùng nhãn lấy theo vị trí mẫu của từng câu đã cắt trên bản sạch. Các khoảng lặng được chèn là nhãn non-speech chắc chắn.
4. Tạo track nhiễu bằng cách chọn ngẫu nhiên clip của cùng tập, chuẩn hóa RMS từng clip và nối bằng crossfade 20 ms. Giữ track nhiễu giống nhau giữa các điều kiện của một bản ghi.
5. Trộn theo `gain_noise = RMS(speech) / (RMS(noise) * 10^(SNR_dB/20))`, trong đó RMS của cả hai tín hiệu được tính trên các vùng speech đã gán nhãn. Xuất sạch, 20, 10, 5 và 0 dB. Nếu cần, giảm gain chung để đỉnh tín hiệu không vượt 0,99 trước khi lượng tử hóa PCM16. Nhãn giữ nguyên ở mọi SNR.

## Quét tham số

Dùng chính `reference/vad_reference.py` và `reference/evaluate.py`. Reset state/context mỗi WAV, chạy ONNX một lần mỗi WAV, tái sử dụng xác suất khi quét hysteresis. Model SHA-256 `f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31`.

Lưới dev gồm 52 tổ hợp hợp lệ (`end <= start`).

- Start 0,25 / 0,35 / 0,50 / 0,65.
- End 0,15 / 0,25 / 0,35 / 0,45.
- Min silence 96 / 160 / 320 / 480 ms (3/5/10/15 frame).
- Min speech giữ 96 ms (3 frame), padding giữ 0 ms theo spec.

Tiêu chí chọn trước khi chấm test là F1 micro lớn nhất trên tất cả frame dev của năm điều kiện. Nếu hòa F1, ưu tiên Miss thấp rồi FAR thấp. Cấu hình có F1 cao nhất được khóa trước khi chạy test. Mặc định (M) là 0,50/0,35/320 ms. Cấu hình được chọn (C) là 0,25/0,15/480 ms.

### Kết quả dev

Năm cấu hình đứng đầu theo F1 và baseline. Các tỷ lệ là phần trăm, độ trễ tính bằng ms.

| Start | End | Silence (ms) | F1 (%) | FAR (%) | Miss (%) | Delay (ms) |
|---:|---:|---:|---:|---:|---:|---:|
| 0,25 | 0,15 | 480 | 89,71 | 8,58 | 17,88 | 1118,5 |
| 0,35 | 0,15 | 480 | 89,55 | 7,56 | 18,25 | 1154,2 |
| 0,50 | 0,15 | 480 | 89,45 | 6,93 | 18,47 | 1176,3 |
| 0,65 | 0,15 | 480 | 89,38 | 6,18 | 18,65 | 1184,6 |
| 0,25 | 0,25 | 480 | 88,89 | 6,82 | 19,40 | 1135,0 |
| 0,50 | 0,35 | 320 | 85,08 | 2,76 | 25,74 | 1188,0 |

### Kết quả test độc lập

Precision (P), recall (R), F1, tỷ lệ báo nhầm (FAR) và tỷ lệ bỏ sót (Miss) tính theo phần trăm trên từng frame. Nhãn dự đoán lấy từ trạng thái hysteresis sau khi xử lý frame 32 ms. Frame có trung điểm trong vùng nhãn là speech. Delay là thời gian từ đầu vùng nhãn tới quyết định speech đầu tiên còn trong vùng, lấy trung bình trên vùng phát hiện được, đơn vị ms. Cả hai cấu hình phát hiện được đủ 72/72 vùng mỗi điều kiện (360/360 vùng khi gộp).

| SNR | Cấu hình | P (%) | R (%) | F1 (%) | FAR (%) | Miss (%) | Delay (ms) |
|---|---|---:|---:|---:|---:|---:|---:|
| Sạch | M | 99,88 | 72,84 | 84,24 | 0,87 | 27,16 | 1208,0 |
| Sạch | C | 99,69 | 79,68 | 88,57 | 2,41 | 20,32 | 1153,2 |
| 20 dB | M | 99,83 | 72,99 | 84,33 | 1,22 | 27,01 | 1190,6 |
| 20 dB | C | 99,58 | 80,19 | 88,84 | 3,28 | 19,81 | 1137,3 |
| 10 dB | M | 99,87 | 73,37 | 84,60 | 0,91 | 26,63 | 1211,5 |
| 10 dB | C | 98,83 | 81,99 | 89,63 | 9,43 | 18,01 | 1114,2 |
| 5 dB | M | 99,77 | 74,02 | 84,98 | 1,68 | 25,98 | 1194,5 |
| 5 dB | C | 98,24 | 83,85 | 90,47 | 14,66 | 16,15 | 1064,1 |
| 0 dB | M | 99,64 | 73,75 | 84,77 | 2,58 | 26,25 | 1266,5 |
| 0 dB | C | 97,50 | 84,74 | 90,67 | 21,19 | 15,26 | 1004,6 |
| Gộp | M | 99,80 | 73,40 | 84,58 | 1,45 | 26,60 | 1214,2 |
| Gộp | C | 98,74 | 82,09 | 89,65 | 10,20 | 17,91 | 1094,6 |

Khi giảm cả hai ngưỡng và kéo dài min silence, hệ thống bỏ sót ít frame trong vùng câu hơn, nhưng giữ SPEECH lâu hơn vào khoảng lặng. Tại 0 dB, FAR của C là 21,19%, cao hơn nhiều so với 2,58% của M. F1 gộp cải thiện 5,07 điểm phần trăm và độ trễ so với biên nhãn giảm khoảng 120 ms. Có thể thử C trong ứng dụng cần giữ lời nói, với đánh đổi trên. Cần xác nhận lại trước khi đổi mặc định trong `core/spec.md`.

## Hạn chế

- FLEURS là tập đọc câu cho ASR. Nhãn lấy từ RMS và vùng câu tổng hợp. Nhiễu thu gốc, hơi thở, khoảng ngừng nội câu và âm đầu/cuối nhỏ có thể bị gán nhãn sai. Đặc biệt các câu có tiếng nền ở đầu có thể được gán nhãn speech sớm hơn thời điểm nói thật. Điều này làm độ trễ trên nhãn tổng hợp lớn (hơn 1 s) và không thể diễn giải đó là độ trễ thực của thiết bị.
- Speech chiếm khoảng 90% thời lượng của bộ tạo, vì câu đọc dài so với khoảng lặng chèn. F1 micro vì vậy ưu tiên recall. Nhiễu và việc giữ SPEECH qua khoảng ngừng nội câu có thể làm F1 tăng khi SNR giảm, như bảng test. Không thể kết luận nhiễu giúp model tốt hơn từ hiện tượng đó.
- Mỗi điều kiện lặp lại cùng câu/vùng nhãn. 360 vùng test tương ứng 72 câu riêng biệt. Chưa đo độ bất định thống kê hoặc chất lượng theo vùng giọng và giới tính.
- Nhiễu thuộc bốn nhóm âm thanh, chưa có hội thoại chồng lấn, môi trường quán cà phê, âm vang phòng, biến dạng mic hay bản ghi tự nhiên trên điện thoại. Trộn SNR theo vùng nhãn, vì vậy SNR tính riêng trên các âm tiết thật có thể khác.
- Chưa kiểm tra reference trên Android/iOS, thời gian inference trên điện thoại, CPU, pin hay RAM. Cần đo bằng bản ghi tiếng Việt thực với nhãn nghe thủ công theo hướng dẫn [data/vi/README.md](../data/vi/README.md).

## Tái lập

Chạy tại root repo với các thư viện trong `reference/requirements.txt` đã cài sẵn. Không cần thêm thư viện cho pipeline này.

```powershell
python reference/fetch_data.py
python reference/build_eval_set.py
python reference/tune_eval.py
python -m pytest reference -q --basetemp data/pytest-vi-evaluation
```

Pytest đã chạy thật, **29 passed** tại lần đo ban đầu; sau bổ sung kiểm thử, lệnh `python -m pytest reference -q --basetemp data/pytest-diag-final` đạt **32 passed**. Các test bao gồm WAV, khoảng lặng, RMS/SNR, deterministic seed, lựa chọn nguồn và tham số, tải có giới hạn. Lệnh ban đầu dùng thư mục Temp mặc định gặp lỗi quyền ghi của Windows, chạy lại với `--basetemp` trong data đã thành công. Chạy lại toàn bộ bước tạo bộ đo cho kết quả byte giống nhau (SHA-256 gộp tên và nội dung 200 WAV, 200 TXT và manifest là `301936e0fa45438736d5e5e7db5317822edefa9a82902c32bbb7ff530be73e44` ở cả hai lần).

Kết quả chi tiết đủ 52 tổ hợp dev, hai cấu hình trên từng SNR dev/test lưu tại `data/public/eval/results.json`. Manifest của audio nằm cạnh đó. Dữ liệu và kết quả thô đều được Git ignore, lưu cục bộ.

## Kiểm tra độ nhạy biên nhãn và gain (19/12/2026)

Các con số ở trên giữ nguyên làm đối chứng. Một phép kiểm tra bổ sung dùng lại WAV sạch và nhiễu đã tạo, không thay model hay ngưỡng mặc định. Ngưỡng 1% cũ dễ giữ tiếng nền ở đầu câu: thử xác định lại biên từng câu trên **WAV sạch** bằng RMS 10 ms, ngưỡng lần lượt 5% và 10% RMS cực đại, có ngưỡng sàn 0,0001 và đệm 20 ms; biên mới giới hạn bên trong vùng câu cũ. Nhãn sạch được dùng cho cả năm SNR. Thử nghiệm 10% là phương án khảo sát đề xuất theo độ nhạy trên dev; 5% là phép đối chiếu, không chọn tham số dựa vào F1 test. Không có nhãn nghe thủ công để xác định biên nào đúng. RMS có thể cắt phụ âm hoặc âm tiết nhỏ và bỏ qua khoảng lặng nội câu; đây là proxy, không phải ground truth. Tăng ngưỡng khiến nhiều frame chuyển từ speech sang non-speech, vì vậy Miss và FAR không thể so sánh như thể nhãn không đổi.

Trên dev sạch, biên đầu 5% và 10% dịch trung bình lần lượt 399,0 và 703,1 ms; trên test sạch là 371,9 và 722,5 ms. Trên test sạch, delay theo proxy cũ/5%/10% là 1208,0/836,0/485,5 ms, Miss là 27,16%/23,13%/19,38%. Đây là khoảng cách tới onset proxy, không phải độ trễ vật lý của thiết bị. Gain test sạch 0,25×/1×/2× cho delay theo nhãn cũ 1211,1/1208,0/1203,5 ms và Miss 27,12%/27,16%/27,01%; tại 2×, 0,0074% mẫu bị cắt đỉnh. Trên dev delay tương ứng 1175,5/1172,1/1169,5 ms. Mức gain khảo sát ít ảnh hưởng hơn lựa chọn biên trên tập này, không suy rộng sang mọi micro.

Đối chiếu [upstream Silero v5.1.2](https://github.com/snakers4/silero-vad/blob/v5.1.2/src/silero_vad/utils_vad.py): 512 mẫu, context 64 mẫu, state `(2, 1, 128)` và `sr` int64 trùng cách gọi ONNX. Bản tái hiện bằng NumPy của cách gọi đó so với reference trên `test/clean/000.wav`, 2.224 frame, cho sai khác lớn nhất bằng 0 ở xác suất và state. Đây không phải chạy trực tiếp mã upstream (máy không có PyTorch); cả hai dùng model repo có SHA-256 ghi ở trên. Phép kiểm tra công thức delay: thời điểm kết thúc frame quyết định bắt đầu trừ onset nhãn; nếu trạng thái speech đã bật trước onset thì tính 0. Không phát hiện sai đơn vị trong phép tính.

Tái lập (dữ liệu đã có tại `data/public/eval`, ONNX Runtime dùng một luồng):

```powershell
python reference/compare_upstream_call.py
python reference/diagnose_boundaries.py
python reference/diagnose_all_conditions.py
```

Hai lệnh chẩn đoán ghi JSON riêng vào thư mục dữ liệu cục bộ, không ghi đè `results.json` hoặc WAV/TXT gốc. Cần nhãn thủ công độc lập trên tiếng Việt trước khi kết luận độ trễ thực hoặc thay mặc định.

Bảng đầy đủ của cấu hình mặc định trên cả năm điều kiện. Mỗi ô là `delay theo proxy (ms) / Miss (%) / FAR (%)`; 1% là nhãn cũ, 5% và 10% là các proxy thử nghiệm:

| Tập | SNR | 1% cũ | 5% | 10% |
|---|---|---|---|---|
| Dev | Sạch | 1172,1 / 25,69 / 2,01 | 773,2 / 21,91 / 6,58 | 480,4 / 18,43 / 8,31 |
| Dev | 20 dB | 1186,1 / 25,56 / 2,56 | 787,2 / 21,78 / 6,94 | 483,0 / 18,24 / 8,34 |
| Dev | 10 dB | 1190,8 / 25,41 / 2,21 | 791,9 / 21,63 / 6,74 | 487,7 / 18,14 / 8,44 |
| Dev | 5 dB | 1196,1 / 25,40 / 2,76 | 797,2 / 21,59 / 7,00 | 493,0 / 18,07 / 8,54 |
| Dev | 0 dB | 1194,8 / 26,64 / 4,27 | 809,4 / 23,00 / 8,50 | 505,2 / 19,57 / 9,75 |
| Dev | Gộp | 1188,0 / 25,74 / 2,76 | 791,8 / 21,98 / 7,15 | 489,9 / 18,49 / 8,67 |
| Test | Sạch | 1208,0 / 27,16 / 0,87 | 836,0 / 23,13 / 5,45 | 485,5 / 19,38 / 8,26 |
| Test | 20 dB | 1190,6 / 27,01 / 1,22 | 818,7 / 22,96 / 5,64 | 468,1 / 19,20 / 8,41 |
| Test | 10 dB | 1211,5 / 26,63 / 0,91 | 839,6 / 22,62 / 5,80 | 489,0 / 18,90 / 8,78 |
| Test | 5 dB | 1194,5 / 25,98 / 1,68 | 822,5 / 22,01 / 6,70 | 472,1 / 18,27 / 9,55 |
| Test | 0 dB | 1266,5 / 26,25 / 2,58 | 894,5 / 22,45 / 8,17 | 544,1 / 18,86 / 11,14 |
| Test | Gộp | 1214,2 / 26,60 / 1,45 | 842,3 / 22,63 / 6,35 | 491,8 / 18,92 / 9,23 |
