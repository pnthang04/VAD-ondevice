# Đánh giá VAD

## Đánh giá Silero VAD trên tiếng Việt

Ngày đo 19/12/2026. Silero VAD v5 trong repo chạy thật bằng Python 3.12.10, NumPy 1.26.4 và ONNX Runtime 1.32.0 (CPU).

### Nguồn và phân hoạch

- FLEURS `vi_vn` của Google Research, CC BY 4.0, sử dụng archive dev và test chính thức. Bài báo mô tả ba tập train/dev/test có người nói riêng biệt. Thiếu ID người nói công khai trong tên tệp WAV nên số người nói trong mẫu rút ra chưa xác định được. [Dataset](https://huggingface.co/datasets/google/fleurs), [bài báo](https://arxiv.org/abs/2205.12446).
- ESC-10 (tập con ESC-50), CC BY 3.0, chọn 8 clip nhiễu cho dev ở fold 1 và 8 clip cho test ở fold 2, với các nguồn âm thanh gốc khác nhau. Gồm mưa, sóng biển, trực thăng và lửa nổ lách tách. [Dataset và attribution](https://github.com/karolpiczak/ESC-50).
- Lấy mẫu câu không hoàn lại bằng NumPy RNG seed `20261219` cho dev và `20261220` cho test. Không chuyển câu hoặc clip nhiễu giữa hai tập.
- Tổng tải thực tế **766.075.426 byte** (766,08 MB theo hệ thập phân), trong giới hạn 1 GB. URL cố định, giấy phép và nguồn gốc xem [Dữ liệu công khai](data.md#dữ-liệu-công-khai-dùng-để-đánh-giá-vad-tiếng-việt).

| Tập | Câu gốc | Bản ghi mỗi SNR | Thời lượng mỗi SNR | Vùng speech mỗi SNR | Tổng frame (5 điều kiện) |
|---|---:|---:|---:|---:|---:|
| Dev | 48 | 16 | 640,026 s | 576,420 s | 100.045 |
| Test | 72 | 24 | 984,936 s | 893,350 s | 153.960 |

Tổng 200 WAV/TXT, khoảng 135,4 phút audio trộn trên cả năm điều kiện. Cùng một bản ghi sạch được dùng lại tại các SNR khác nhau để so sánh trực tiếp.

### Tạo nhãn và trộn nhiễu

1. Đọc WAV float32 16 kHz của FLEURS và WAV PCM16 44,1 kHz của ESC-10. Lọc thông thấp FIR windowed-sinc rồi nội suy về 16 kHz cho nhiễu.
2. Tách biên câu bằng RMS khối 10 ms trên tín hiệu gốc. Khối hoạt động khi RMS đạt ít nhất 1% RMS khối lớn nhất của câu và ít nhất 0,0001. Lấy từ khối hoạt động đầu đến cuối, thêm đệm tối đa 20 ms hai đầu. Chuẩn hóa mỗi câu về RMS 0,06.
3. Ghép ba câu cho mỗi bản ghi, thêm 1 s im lặng đầu, 1,2 s cuối và khoảng lặng ngẫu nhiên 200–1.500 ms giữa các câu. Vùng nhãn lấy theo vị trí mẫu của từng câu đã cắt trên bản sạch. Các khoảng lặng được chèn là nhãn non-speech chắc chắn.
4. Tạo track nhiễu bằng cách chọn ngẫu nhiên clip của cùng tập, chuẩn hóa RMS từng clip và nối bằng crossfade 20 ms. Giữ track nhiễu giống nhau giữa các điều kiện của một bản ghi.
5. Trộn theo `gain_noise = RMS(speech) / (RMS(noise) * 10^(SNR_dB/20))`, trong đó RMS của cả hai tín hiệu được tính trên các vùng speech đã gán nhãn. Xuất sạch, 20, 10, 5 và 0 dB. Nếu cần, giảm gain chung để đỉnh tín hiệu không vượt 0,99 trước khi lượng tử hóa PCM16. Nhãn giữ nguyên ở mọi SNR.

### Quét tham số

Dùng chính `reference/vad_reference.py` và `reference/evaluate.py`. Reset state/context mỗi WAV, chạy ONNX một lần mỗi WAV, tái sử dụng xác suất khi quét hysteresis. Model SHA-256 `f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31`.

Lưới dev gồm 52 tổ hợp hợp lệ (`end <= start`).

- Start 0,25 / 0,35 / 0,50 / 0,65.
- End 0,15 / 0,25 / 0,35 / 0,45.
- Min silence 96 / 160 / 320 / 480 ms (3/5/10/15 frame).
- Min speech giữ 96 ms (3 frame), padding giữ 0 ms theo spec.

Tiêu chí chọn trước khi chấm test là F1 micro lớn nhất trên tất cả frame dev của năm điều kiện. Nếu hòa F1, ưu tiên Miss thấp rồi FAR thấp. Cấu hình có F1 cao nhất được khóa trước khi chạy test. Mặc định (M) là 0,50/0,35/320 ms. Cấu hình được chọn (C) là 0,25/0,15/480 ms.

#### Kết quả dev

Năm cấu hình đứng đầu theo F1 và baseline. Các tỷ lệ là phần trăm, độ trễ tính bằng ms.

| Start | End | Silence (ms) | F1 (%) | FAR (%) | Miss (%) | Delay (ms) |
|---:|---:|---:|---:|---:|---:|---:|
| 0,25 | 0,15 | 480 | 89,71 | 8,58 | 17,88 | 1118,5 |
| 0,35 | 0,15 | 480 | 89,55 | 7,56 | 18,25 | 1154,2 |
| 0,50 | 0,15 | 480 | 89,45 | 6,93 | 18,47 | 1176,3 |
| 0,65 | 0,15 | 480 | 89,38 | 6,18 | 18,65 | 1184,6 |
| 0,25 | 0,25 | 480 | 88,89 | 6,82 | 19,40 | 1135,0 |
| 0,50 | 0,35 | 320 | 85,08 | 2,76 | 25,74 | 1188,0 |

#### Kết quả test độc lập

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

Khi giảm cả hai ngưỡng và kéo dài min silence, hệ thống bỏ sót ít frame trong vùng câu hơn, nhưng giữ SPEECH lâu hơn vào khoảng lặng. Tại 0 dB, FAR của C là 21,19%, cao hơn nhiều so với 2,58% của M. Miss gộp giảm 8,69 điểm phần trăm, FAR gộp tăng 8,75 điểm phần trăm và F1 gộp cải thiện 5,07 điểm phần trăm và độ trễ so với biên nhãn giảm khoảng 120 ms. Có thể thử C trong ứng dụng cần giữ lời nói, với đánh đổi trên. Cần xác nhận lại trước khi đổi mặc định trong [hợp đồng kỹ thuật](spec.md).

### Hạn chế

- FLEURS là tập đọc câu cho ASR. Nhãn lấy từ RMS và vùng câu tổng hợp. Nhiễu thu gốc, hơi thở, khoảng ngừng nội câu và âm đầu/cuối nhỏ có thể bị gán nhãn sai. Đặc biệt các câu có tiếng nền ở đầu có thể được gán nhãn speech sớm hơn thời điểm nói thật. Điều này làm độ trễ trên nhãn tổng hợp lớn (hơn 1 s) và không thể diễn giải đó là độ trễ thực của thiết bị.
- Speech chiếm khoảng 90% thời lượng của bộ tạo, vì câu đọc dài so với khoảng lặng chèn. F1 micro vì vậy ưu tiên recall. Nhiễu và việc giữ SPEECH qua khoảng ngừng nội câu có thể làm F1 tăng khi SNR giảm, như bảng test. Không thể kết luận nhiễu giúp model tốt hơn từ hiện tượng đó.
- Mỗi điều kiện lặp lại cùng câu/vùng nhãn. 360 vùng test tương ứng 72 câu riêng biệt. Chưa đo độ bất định thống kê hoặc chất lượng theo vùng giọng và giới tính.
- Nhiễu thuộc bốn nhóm âm thanh, chưa có hội thoại chồng lấn, môi trường quán cà phê, âm vang phòng, biến dạng mic hay bản ghi tự nhiên trên điện thoại. Trộn SNR theo vùng nhãn, vì vậy SNR tính riêng trên các âm tiết thật có thể khác.
- Chưa kiểm tra reference trên Android/iOS, thời gian inference trên điện thoại, CPU, pin hay RAM. Cần đo bằng bản ghi tiếng Việt thực với nhãn nghe thủ công theo hướng dẫn [Hướng dẫn thu âm](data.md).

### Tái lập

Chạy tại root repo với các thư viện trong `reference/requirements.txt` đã cài sẵn. Không cần thêm thư viện cho pipeline này.

```powershell
python reference/fetch_data.py
python reference/build_eval_set.py
python reference/tune_eval.py
python -m pytest reference -q --basetemp data/pytest-vi-evaluation
```

Pytest đã chạy thật, **29 passed** tại lần đo ban đầu; sau bổ sung kiểm thử, lệnh `python -m pytest reference -q --basetemp data/pytest-diag-final` đạt **32 passed**. Các test bao gồm WAV, khoảng lặng, RMS/SNR, deterministic seed, lựa chọn nguồn và tham số, tải có giới hạn. Lệnh ban đầu dùng thư mục Temp mặc định gặp lỗi quyền ghi của Windows, chạy lại với `--basetemp` trong data đã thành công. Chạy lại toàn bộ bước tạo bộ đo cho kết quả byte giống nhau (SHA-256 gộp tên và nội dung 200 WAV, 200 TXT và manifest là `301936e0fa45438736d5e5e7db5317822edefa9a82902c32bbb7ff530be73e44` ở cả hai lần).

Kết quả chi tiết đủ 52 tổ hợp dev, hai cấu hình trên từng SNR dev/test lưu tại `data/public/eval/results.json`. Manifest của audio nằm cạnh đó. Dữ liệu và kết quả thô đều được Git ignore, lưu cục bộ.

### Kiểm tra độ nhạy biên nhãn và gain (19/12/2026)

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

## Khảo sát resampler Android

Khảo sát ban đầu mô phỏng thuật toán tích phân hộp trong `PcmFrameAssembler.kt` tại nhánh `thang/dev/adr`, so sánh FIR sinc 257 tap, cửa sổ Hamming, cutoff 7,2 kHz, lấy mẫu bằng nội suy tuyến tính. Chưa chạy Kotlin hay đo thiết bị. Sin đầu vào PCM16 biên độ 0,5; đo biên độ tần số đích so với đầu vào, bỏ 200 mẫu ở mỗi đầu. Số âm là suy giảm (dB).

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

Lọc hộp làm suy giảm vùng 6 kHz và triệt alias kém trên các tần số đã thử. FIR đối chứng không phải đề xuất cấu hình đã tối ưu: bộ lọc đối xứng phi nhân quả trong phép đo có độ trễ nhóm khi hiện thực causal là 128 mẫu nguồn, tức 2,90 ms ở 44,1 kHz và 2,67 ms ở 48 kHz. Khảo sát ban đầu đề xuất thử FIR/polyphase và đo CPU, pin, RAM, độ trễ thật cùng chất lượng VAD. Chưa có số đo chi phí thiết bị ở đây.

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

### FIR polyphase streaming trong Android

Đã thay lọc hộp trong `PcmFrameAssembler.kt` bằng FIR sinc nhân quả cửa sổ Blackman, cutoff 7 kHz. Đặt `D = ceil(0,0015 × Fs)` mẫu nguồn và dùng `2D + 2` hệ số mỗi pha, kể cả phần zero ở biên. Với pha phân số `p`, hệ số tại tap `k` có `x = k - D - p`, là tích của sinc low-pass tại `x` với cửa sổ `0,42 + 0,5 cos(πx/D) + 0,08 cos(2πx/D)` khi `|x| ≤ D`, bằng zero ngoài khoảng đó. Chuẩn hóa mỗi pha để tổng hệ số bằng 1. Bảng pha có bước 1/160, đủ biểu diễn chính xác các pha ở 44,1 kHz. 48 kHz chỉ sử dụng pha 0. Các tỷ lệ khác được nội suy giữa hai pha lân cận nếu cần. Bảng hệ số và bộ đệm vòng được cấp phát một lần mỗi stream.

| Input | Hệ số mỗi pha | Độ trễ nhóm |
|---|---:|---:|
| 16 kHz | Đi thẳng | 0 ms |
| 44,1 kHz | 136 | 67 mẫu nguồn / 1,519 ms |
| 48 kHz | 146 | 72 mẫu nguồn / 1,500 ms |

Mẫu đầu ra thứ `m` tương ứng với thời điểm `m / 16000` giây, giữ độ trễ FIR nêu trên trong tín hiệu. Chỉ phát mẫu khi đã nhận đủ chu kỳ đầu ra, giữ pha bằng số nguyên để tránh drift. Lịch sử bắt đầu bằng zero. Tại EOF, đệm phần chu kỳ dở dang rồi đệm frame 512 mẫu, giữ đúng số mẫu trước đệm frame là `ceil(N × 16000 / Fs)`. Phần đuôi FIR sau thời lượng stream không được phát. Độ trễ nhóm không bao gồm thời gian gom frame và inference.

**Mô phỏng Python 3.12 / NumPy 1.26.4.** Tái tạo công thức hệ số, lịch lấy mẫu, bộ đệm vòng, tích lũy pha và đệm EOF của Kotlin, với hệ số và tích lũy double, đầu ra float32. Tín hiệu sin PCM16 dài 2 giây, biên độ 0,5. Đo biên độ bằng phép chiếu sin/cos trên 16.000 mẫu đầu ra, bắt đầu từ mẫu số 512 (chỉ số từ 0) sau quá độ khởi tạo. Số âm biểu thị suy giảm.

| Input | Tần số nguồn → đầu ra | Gain mô phỏng (dB) |
|---|---|---:|
| 44,1 kHz | 1 kHz → 1 kHz | +0,000087 |
| 44,1 kHz | 6 kHz → 6 kHz | −0,000996 |
| 44,1 kHz | 10 kHz → 6 kHz alias | −93,29 |
| 44,1 kHz | 12 kHz → 4 kHz alias | −107,11 |
| 48 kHz | 1 kHz → 1 kHz | +0,000090 |
| 48 kHz | 6 kHz → 6 kHz | −0,001114 |
| 48 kHz | 10 kHz → 6 kHz alias | −101,15 |
| 48 kHz | 12 kHz → 4 kHz alias | −105,69 |

Mô phỏng đạt tiêu chí suy giảm 12 kHz ít nhất 50 dB và sai lệch biên độ 1 kHz dưới 0,5 dB. Kiểm tra trực tiếp đáp ứng tần số của hệ số ở 48 kHz cho kết quả −105,69 dB tại 12 kHz và +0,000072 dB tại 1 kHz. Mô phỏng cũng cho kết quả float32 giống hệt giữa cả khối, chunk thay đổi kích thước và chunk một mẫu ở 16/22,05/32/44,1/48 kHz. Đã kiểm số mẫu, DC ở trạng thái xác lập, đỉnh đáp ứng xung ở 48 kHz và EOF dở dang.

**Kiểm thử Kotlin.** Đã bổ sung unit test biên độ 1 kHz, alias 12 kHz, độ trễ nhóm, DC, passthrough, chia chunk, drift và EOF. Chưa build/chạy unit test Kotlin do không tìm thấy Gradle và Java trên PATH, đồng thời repo chưa có Gradle wrapper. Khi có môi trường build, chạy từ thư mục `android`:

```powershell
gradle :vad:testDebugUnitTest --tests com.example.vad.PcmFrameAssemblerTest
```

Chưa đo CPU, pin, bộ nhớ, độ trễ đầu-cuối và chất lượng VAD tiếng Việt của FIR mới trên điện thoại.

## Giai đoạn 1 — Tối ưu model VAD

**Kết luận — đạt khảo sát trên máy tính.** Đề xuất `models/optimized/silero_vad_16k.onnx` (FP32). Giảm 43,28% kích thước, xác suất và quyết định hysteresis khớp tuyệt đối trên tập đã đo. Chưa đổi model Android.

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
- Benchmark ghi JSON vào `data/results/`. Dùng `--output data/results/stage-1-variants.json` để lưu riêng lượt đo biến thể.
- Tái lập ở root repo với Python/venv đã có các phiên bản ở trên: `data/.venv/Scripts/python.exe reference/optimize_model.py`, `data/.venv/Scripts/python.exe reference/specialize_model.py`, `data/.venv/Scripts/python.exe reference/benchmark_optimized.py`, `data/.venv/Scripts/python.exe reference/benchmark_timing.py`.

**Tự phản biện.** Lượt đầu có timing dao động theo thứ tự chạy và đếm nhầm số frame có p ≥ 1e-3 thành số sai khác. Sếp sửa harness, xác nhận max sai khác bằng 0 ở các cấu hình cũ, tính lại count đúng, kiểm vector từng cấu hình và đo timing/RSS riêng với warmup. Chạy lại riêng 16 kHz bằng script timing đạt p50/p95 0,231/0,337 ms, cho thấy p95 dao động. Cài ONNX mới treo ở giải phụ thuộc, chuyển sang 1.17.0 và ml_dtypes 0.5.4 trong venv thành công.
**Chưa kiểm chứng.** Đây là số đo PC, chưa đo Android ARM64/iPhone, pin, PSS, APK/AAR hoặc nhãn thủ công. Chênh lệch latency nhỏ cần A/B trên điện thoại; nhãn RMS chỉ là proxy. Tính tương thích ORT/offline theo phiên bản runtime và thiết bị đích cần kiểm tra (tham khảo [graph optimization](https://onnxruntime.ai/docs/performance/model-optimizations/graph-optimizations.html), [ORT format](https://onnxruntime.ai/docs/performance/model-optimizations/ort-format-models.html)).
