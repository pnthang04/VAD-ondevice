# Đánh giá VAD

Báo cáo chi tiết theo frame 32 ms. So sánh với VAD khác và cấu hình ít báo nhầm nằm ở [benchmarks.md](benchmarks.md).

## Tổng kết đánh giá chuẩn (20/12/2026)

**Chưa đủ cơ sở xác nhận chất lượng VAD cho ứng dụng điện thoại tiếng Việt.** ViYT-Diar có nhãn tay là đối chứng tiếng Việt quan trọng nhất hiện có. FAR của A/B trên 4,44 phút non-speech là 63,12%/76,78%, trong khi FLEURS sạch có 1,53 phút non-speech và FAR 0,87%/2,41%. Hai phép đo được lặp lại và khớp kết quả trước đây. Khoảng lặng chèn trong FLEURS khiến phép đo FAR sạch dễ hơn nhiều. ViYT-Diar có cả báo nhầm do giữ trạng thái và xác suất cao kéo dài xa biên nhãn. Cần nghe các đoạn này để xác định nội dung âm thanh và kiểm tra nhãn nguồn.

A = mặc định 0,50/0,35, 320 ms giữ im lặng. B = 0,25/0,15, 480 ms đã chọn từ dev FLEURS ở lượt trước. Cả hai dùng min speech 96 ms. E = đối chứng RMS NumPy. Không chọn lại ngưỡng A/B hoặc điều chỉnh ngưỡng E bằng test.

### Phạm vi và độ tin cậy của nhãn

| Bộ test đã có | File / phút audio | Non-speech theo mốc nhãn (phút) | Người/máy gán nhãn và giới hạn |
|---|---:|---:|---|
| ViYT-Diar | 20 / 20,83 | 4,440 | Tác giả gán tay diarization, 20/100 video tiếng Việt. Mốc speaker được hợp nhất. Chưa nghe lại nhãn và chưa xác minh mic/vùng giọng; phù hợp đánh giá theo nhãn công bố, chưa đủ đại diện điện thoại. |
| Indic DiarBench | 12 / 34,96 | 2,183 | ASR rồi chuyên viên sửa biên/thời gian/người nói, kiểm tra chất lượng; 4 ngôn ngữ, 7 nguồn thu. Có phụ thuộc giữa các file cùng nguồn. |
| VoxConverse | 8 / 35,36 | 5,046 | Nhãn audio-visual tự động được người kiểm/sửa, độ chính xác biên mục tiêu 100 ms; video công khai, quy ước pause và tiếng cười riêng. |
| AMI | 2 / 31,47 | 7,196 | Người chỉnh vùng lời trên mix headset tiếng Anh; hướng dẫn có đệm lặng. Chỉ hai cuộc họp nên suy rộng rất yếu. |
| FLEURS + ESC-10 | 24 / 16,42 mỗi SNR | 1,526 mỗi SNR | Nhãn RMS máy, 72 câu đọc tiếng Việt ghép ba câu mỗi WAV, năm điều kiện dùng lại cùng câu; khoảng lặng ngoài câu ghép là mốc tổng hợp. Nhãn có thể gồm nền/âm nhẹ/ngừng nội câu. Chủ yếu đo độ nhạy theo điều kiện tạo mẫu. |

Nguồn, mốc revision, giấy phép, cách hợp speaker và loại thẻ tiếng động Indic được lưu ở [docs/data.md](data.md). Không tải thêm dữ liệu hoặc chạy lại quy trình tìm nguồn. Kết quả 42 file human của lượt trước lưu ở `data/human_vad/results.json`; để có xác suất từng frame phục vụ phân rã và phép đo đoạn, chạy inference lại trên chính WAV/nhãn đã khóa, đối chiếu TP/FP/FN/TN từng file với kết quả cũ. Tất cả 42/42 khớp ở A/B. F1, Miss, FAR của 10 tổ hợp FLEURS test (năm SNR × A/B) cũng khớp chính xác `data/public/eval/results.json`.

### Định nghĩa phép đo

- Frame 512 mẫu (32 ms), nhãn speech nếu trung điểm phần audio thực thuộc hợp vùng speech. Dự đoán là trạng thái sau frame. F1 = 2TP/(2TP+FP+FN), Miss = FN/(TP+FN), FAR = FP/(FP+TN); gộp số đếm micro. Cột phút non-speech của bảng FAR là `(FP+TN) × 0,032 / 60` (phút frame tương đương, gồm frame cuối ngắn); bảng phạm vi ở trên dùng thời lượng nhãn liên tục.
- Đoạn dự đoán là khoảng từ quyết định bắt đầu đến quyết định kết thúc tại cuối frame, đóng ở EOF. Một đoạn nhãn được phát hiện nếu giao với ít nhất một đoạn dự đoán có độ dài dương. Một dự đoán dài có thể phát hiện nhiều đoạn nhãn. Báo giả/phút = số đoạn dự đoán hoàn toàn ngoài mọi đoạn nhãn chia phút audio toàn file. FP nối với speech thật không tính là một báo giả riêng; FAR và danh sách FP liên tục vẫn ghi nhận chúng.
- Độ lệch đầu/cuối tính theo ms có dấu, bằng đầu đoạn dự đoán giao đầu tiên trừ đầu nhãn và cuối đoạn dự đoán giao cuối cùng trừ cuối nhãn. Âm là sớm, dương là muộn. Chỉ tính đoạn phát hiện; bỏ offset khi đầu ra kết thúc tại EOF (không xác định đuôi đầy đủ). Một dự đoán nối qua nhiều đoạn nhãn có thể làm độ lệch đầu âm nhiều giây, cuối dương nhiều giây. Trung vị và p95 là phân vị có dấu, không phải phân vị tuyệt đối.
- Phần đầu bị cắt là khoảng từ onset nhãn đến lần bật speech đầu tiên còn trong vùng, bằng 0 nếu speech đã bật tại onset. Đoạn bỏ sót hoàn toàn tính cả thời lượng vùng nhãn. Báo tỷ lệ vùng có phần đầu bị cắt, trung vị và p95 trên mọi vùng. Giả định không có pre-roll và lấy audio kể từ quyết định; đây là mất mốc nhãn, không đo mất âm vị hay độ trễ callback điện thoại.
- CI 95% percentile bootstrap 1.000 lần, RNG NumPy `default_rng(20261220)`, lấy lại nguyên file có hoàn lại, số file mỗi lần bằng số file của nhóm. Mỗi lần tính lại micro và phân vị vùng từ các file được rút. Bảng CI tính theo file audio; 12 file Indic gồm 7 nguồn thu, vì vậy CI có thể quá hẹp. Năm SNR của FLEURS báo riêng vì dùng lại bản gốc. CI chỉ phản ánh biến thiên giữa file trong mẫu, không bao phủ sai nhãn, lệch nguồn thu, sai lệch lựa chọn mẫu hay thiết bị. CI [100–100] cho recall khi không gặp vùng bỏ sót chỉ mô tả mẫu quan sát; AMI hai file không đủ ước lượng độ bất định ngoài mẫu. Các trường không xác định ghi `null` trong JSON, cùng số lượt bootstrap hợp lệ.

### Kết quả frame và khoảng tin cậy 95%

Mỗi ô là % [CI 95%]. E lấy RMS trong phần mẫu thực của frame, dBFS = 20 log10(RMS), sàn biểu diễn −120 dBFS; bật speech nếu mức ≥ ngưỡng. Không hysteresis trong E. Quét −80 đến −10 dBFS, bước 2 dB trên 80 WAV dev FLEURS (16 file × 5 SNR), tối đa F1 micro, hòa chọn ngưỡng thấp hơn. Ngưỡng đã chọn **−56 dBFS**, F1 dev 96,18%, khóa trước khi chấm tất cả test. Đối chứng này phụ thuộc trực tiếp nhãn xuất phát từ RMS trên dev, nên rất có lợi trên FLEURS sạch.

| Bộ | Cấu hình | Non-speech (phút frame) | F1 (%) | Miss (%) | FAR (%) |
|---|---|---:|---:|---:|---:|
| ViYT-Diar | A | 4,443 | 91,32 [86,62–94,62] | 1,60 [1,16–2,08] | 63,12 [48,41–76,58] |
| ViYT-Diar | B | 4,443 | 90,28 [85,25–93,72] | 0,60 [0,45–0,81] | 76,78 [64,40–87,49] |
| ViYT-Diar | E | 4,443 | 89,16 [83,90–92,80] | 0,57 [0,06–1,36] | 87,06 [75,66–94,57] |
| Indic | A | 2,175 | 97,51 [96,85–98,08] | 3,27 [2,44–4,17] | 25,18 [18,34–34,14] |
| Indic | B | 2,175 | 97,94 [97,25–98,48] | 1,29 [0,93–1,73] | 42,94 [36,15–52,57] |
| Indic | E | 2,175 | 94,79 [93,47–96,15] | 8,39 [5,92–10,96] | 25,26 [12,13–38,49] |
| VoxConverse | A | 5,045 | 95,74 [93,10–97,54] | 2,36 [1,24–3,83] | 38,01 [34,29–43,23] |
| VoxConverse | B | 5,045 | 94,57 [90,90–97,12] | 0,80 [0,26–1,54] | 63,73 [58,57–68,47] |
| VoxConverse | E | 5,045 | 91,67 [87,05–95,23] | 4,01 [2,30–7,09] | 80,70 [62,83–88,22] |
| AMI | A | 7,195 | 93,27 [92,06–94,78] | 10,34 [6,20–13,48] | 8,78 [5,40–12,33] |
| AMI | B | 7,195 | 94,82 [94,26–95,52] | 5,39 [2,37–7,68] | 16,70 [13,29–20,30] |
| AMI | E | 7,195 | 82,65 [79,65–85,68] | 16,48 [0,00–29,00] | 62,64 [27,20–100,00] |
| FLEURS sạch | A | 1,527 | 84,24 [82,53–85,82] | 27,16 [24,78–29,73] | 0,87 [0,00–2,03] |
| FLEURS sạch | B | 1,527 | 88,57 [87,20–89,91] | 20,32 [18,16–22,54] | 2,41 [0,85–4,22] |
| FLEURS sạch | E | 1,527 | 99,90 [99,86–99,93] | 0,08 [0,02–0,15] | 1,26 [1,01–1,52] |
| FLEURS +20 dB | A | 1,527 | 84,33 [82,64–85,88] | 27,01 [24,66–29,55] | 1,22 [0,25–2,42] |
| FLEURS +20 dB | B | 1,527 | 88,84 [87,53–90,11] | 19,81 [17,70–21,97] | 3,28 [1,53–5,32] |
| FLEURS +20 dB | E | 1,527 | 96,07 [95,42–96,62] | 0,04 [0,00–0,08] | 79,40 [73,28–85,80] |
| FLEURS +10 dB | A | 1,527 | 84,60 [82,91–86,16] | 26,63 [24,24–29,12] | 0,91 [0,00–2,08] |
| FLEURS +10 dB | B | 1,527 | 89,63 [88,49–90,72] | 18,01 [15,97–20,08] | 9,43 [4,87–14,91] |
| FLEURS +10 dB | E | 1,527 | 95,79 [95,08–96,41] | 0,28 [0,07–0,55] | 82,79 [76,56–88,89] |
| FLEURS +5 dB | A | 1,527 | 84,98 [83,27–86,50] | 25,98 [23,62–28,56] | 1,68 [0,53–2,95] |
| FLEURS +5 dB | B | 1,527 | 90,47 [89,26–91,65] | 16,15 [13,89–18,32] | 14,66 [9,38–21,04] |
| FLEURS +5 dB | E | 1,527 | 95,24 [94,47–95,92] | 1,38 [0,77–2,09] | 82,72 [76,49–88,79] |
| FLEURS 0 dB | A | 1,527 | 84,77 [82,55–86,62] | 26,25 [23,42–29,54] | 2,58 [1,08–4,41] |
| FLEURS 0 dB | B | 1,527 | 90,67 [89,45–91,78] | 15,26 [12,97–17,59] | 21,19 [14,62–27,97] |
| FLEURS 0 dB | E | 1,527 | 93,56 [92,82–94,30] | 4,66 [3,18–6,23] | 82,58 [76,34–88,67] |

Trên ViYT-Diar, A hơn E 2,16 điểm phần trăm F1 và giảm FAR 23,94 điểm, B hơn E 1,12 điểm F1 và giảm FAR 10,28 điểm; E có Miss thấp hơn A. Trên FLEURS sạch E đạt F1 99,90% so với A 84,24%, B 88,57% do cách nhãn RMS và im lặng chèn có lợi cho năng lượng. Trên FLEURS +5 dB E có FAR 82,72% trên 1,527 phút frame non-speech, trong khi A/B là 1,68%/14,66% trên cùng mẫu số. F1 của E vẫn cao do speech chiếm khoảng 91% frame. Số điểm hơn/kém là hiệu số điểm ước lượng; chưa có kiểm định chênh lệch ghép cặp. Không xem F1 sạch hoặc F1 micro trên bộ nhiều speech là bằng chứng model nhận đúng biên lời.

### Kết quả theo đoạn

Đơn vị lệch đầu/cuối và phần đầu cắt là ms, mỗi cặp là trung vị / p95. Cột phát hiện ghi số đoạn và tỷ lệ [CI], báo giả/phút kèm CI. Phần đầu cắt gồm cả vùng bỏ sót. CI riêng cho mọi phân vị thời gian, tỷ lệ cắt, số vùng dùng tính offset và số lượt bootstrap hợp lệ trong JSON kết quả.

| Bộ | Cấu hình | Phát hiện, % [CI] | Báo giả/phút [CI] | Lệch đầu | Lệch cuối | Đầu cắt (%) | Đầu cắt (ms) |
|---|---|---|---:|---:|---:|---:|---:|
| ViYT-Diar | A | 464/464, 100,0 [100,0–100,0] | 0,38 [0,05–0,92] | -2160 / 159 | 2284 / 28130 | 28,7 | 0 / 159 |
| ViYT-Diar | B | 464/464, 100,0 [100,0–100,0] | 0,19 [0,05–0,35] | -8955 / 121 | 7849 / 44249 | 12,7 | 0 / 121 |
| ViYT-Diar | E | 464/464, 100,0 [100,0–100,0] | 2,26 [0,93–3,83] | -7097 / 29 | 3286 / 49614 | 22,4 | 0 / 29 |
| Indic | A | 137/137, 100,0 [100,0–100,0] | 0,20 [0,09–0,32] | 92 / 156 | 258 / 10182 | 77,4 | 92 / 156 |
| Indic | B | 137/137, 100,0 [100,0–100,0] | 0,20 [0,05–0,39] | 60 / 126 | 481 / 20802 | 59,1 | 60 / 126 |
| Indic | E | 137/137, 100,0 [100,0–100,0] | 3,17 [1,52–5,53] | 28 / 62 | -60 / 3387 | 54,0 | 28 / 62 |
| VoxConverse | A | 284/286, 99,3 [98,5–100,0] | 0,40 [0,06–0,88] | -16 / 188 | 589 / 20394 | 48,6 | 0 / 209 |
| VoxConverse | B | 286/286, 100,0 [100,0–100,0] | 0,23 [0,00–0,54] | -5932 / 162 | 5210 / 79599 | 26,9 | 0 / 162 |
| VoxConverse | E | 286/286, 100,0 [100,0–100,0] | 1,64 [0,93–2,53] | -2385 / 55 | 2432 / 44444 | 13,3 | 0 / 55 |
| AMI | A | 141/153, 92,2 [87,2–98,5] | 0,25 [0,06–0,50] | 160 / 651 | 304 / 2364 | 84,3 | 160 / 904 |
| AMI | B | 146/153, 95,4 [91,9–100,0] | 0,35 [0,17–0,57] | 144 / 573 | 512 / 18585 | 68,0 | 144 / 635 |
| AMI | E | 151/153, 98,7 [97,7–100,0] | 7,66 [0,00–13,78] | -336 / 361 | -108 / 558 | 45,8 | 0 / 374 |
| FLEURS sạch | A | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 1180 / 2101 | -617 / -68 | 100,0 | 1180 / 2101 |
| FLEURS sạch | B | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 1137 / 2101 | -430 / 383 | 98,6 | 1137 / 2101 |
| FLEURS sạch | E | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 24 / 46 | 44 / 58 | 100,0 | 24 / 46 |
| FLEURS +20 dB | A | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 1176 / 2118 | -617 / 94 | 100,0 | 1176 / 2118 |
| FLEURS +20 dB | B | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 1164 / 2118 | -430 / 510 | 95,8 | 1164 / 2118 |
| FLEURS +20 dB | E | 72/72, 100,0 [100,0–100,0] | 1,16 [0,60–1,92] | -968 / 32 | 177 / 22918 | 16,7 | 0 / 32 |
| FLEURS +10 dB | A | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 1180 / 2136 | -609 / -52 | 100,0 | 1180 / 2136 |
| FLEURS +10 dB | B | 72/72, 100,0 [100,0–100,0] | 0,06 [0,00–0,19] | 1121 / 2118 | -325 / 538 | 93,1 | 1121 / 2118 |
| FLEURS +10 dB | E | 72/72, 100,0 [100,0–100,0] | 0,49 [0,23–0,79] | -968 / 27 | 329 / 22852 | 13,9 | 0 / 27 |
| FLEURS +5 dB | A | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 1176 / 2136 | -566 / 249 | 98,6 | 1176 / 2136 |
| FLEURS +5 dB | B | 72/72, 100,0 [100,0–100,0] | 0,06 [0,00–0,19] | 1062 / 2136 | -250 / 1161 | 88,9 | 1062 / 2136 |
| FLEURS +5 dB | E | 72/72, 100,0 [100,0–100,0] | 0,49 [0,23–0,79] | -968 / 39 | 427 / 22425 | 13,9 | 0 / 39 |
| FLEURS 0 dB | A | 72/72, 100,0 [100,0–100,0] | 0,00 [0,00–0,00] | 1218 / 2230 | -521 / 357 | 98,6 | 1218 / 2230 |
| FLEURS 0 dB | B | 72/72, 100,0 [100,0–100,0] | 0,12 [0,00–0,31] | 927 / 2222 | -172 / 1548 | 81,9 | 927 / 2222 |
| FLEURS 0 dB | E | 72/72, 100,0 [100,0–100,0] | 0,49 [0,23–0,79] | -968 / 215 | 555 / 18506 | 13,9 | 0 / 215 |

ViYT-Diar A/B phát hiện 464/464 vùng nhưng nhiều vùng nằm trong một dự đoán dài. Độ lệch đầu trung vị −2,16/−8,96 s và lệch cuối p95 28,13/44,25 s mô tả hiện tượng nối nhiều vùng, không phải độ trễ bắt đầu khi model đang im lặng. Phần đầu cắt p95 159/121 ms (CI A 121–183 ms, B 91–158 ms) trên nhãn công bố. Hai cấu hình có tỷ lệ vùng mất đầu lần lượt 28,7%/12,7%, với CI 22,7–36,4%/9,0–18,5%. FLEURS sạch cho p95 mất đầu 2.101 ms ở cả A/B trên mốc RMS, chưa thể xác nhận mức mất âm thực. Đếm báo giả độc lập thấp không loại trừ việc giữ speech qua nhiều khoảng non-speech.

## Chẩn đoán chênh lệch FAR ViYT-Diar và FLEURS sạch

### Độ dài khoảng non-speech, khoảng cách tới biên và xác suất

Mỗi frame non-speech thuộc khoảng giữa hai vùng đã hợp nhất (hoặc phần đầu/cuối file). Độ dài khoảng dùng mốc nhãn liên tục; khoảng cách từ trung điểm frame đến biên speech gần nhất, không tính đầu/cuối file là biên speech. Dùng ba nhóm độ dài `<320 ms`, `320 ms–1 s` và `>1 s`. Dùng năm nhóm khoảng cách `<96 ms`, `96–<250 ms`, `250–<500 ms`, `500–<1000 ms`, `≥1 s`. Cột FP/NS là số frame sai / số frame non-speech trong nhóm. Các cột p<end, end≤p<start, p≥start là phân hoạch của FP. Cột giảm giữ đếm FP biến mất trong phép chẩn đoán chạy lại hysteresis với cùng xác suất, hai ngưỡng và min speech, dùng min silence 1 frame (32 ms). Cột này có thể khác số p<end do thời gian tái xác nhận speech. Đây là phân rã cơ chế, không dùng cấu hình 32 ms làm ứng viên triển khai.

| Bộ | Cấu hình | Độ dài khoảng | FP/NS | p<end | end≤p<start | p≥start | FP biến mất khi giảm giữ |
|---|---|---|---:|---:|---:|---:|---:|
| ViYT-Diar | A | <320 ms | 1374/1433 | 644 | 89 | 641 | 711 |
| ViYT-Diar | A | 320 ms–1 s | 2093/2889 | 1359 | 145 | 589 | 1434 |
| ViYT-Diar | A | >1 s | 1791/4008 | 424 | 56 | 1311 | 488 |
| ViYT-Diar | B | <320 ms | 1383/1433 | 436 | 122 | 825 | 510 |
| ViYT-Diar | B | 320 ms–1 s | 2625/2889 | 1509 | 216 | 900 | 1657 |
| ViYT-Diar | B | >1 s | 2388/4008 | 666 | 179 | 1543 | 809 |
| FLEURS sạch | A | <320 ms | 0/71 | 0 | 0 | 0 | 0 |
| FLEURS sạch | A | 320 ms–1 s | 7/1192 | 7 | 0 | 0 | 7 |
| FLEURS sạch | A | >1 s | 18/1601 | 18 | 0 | 0 | 18 |
| FLEURS sạch | B | <320 ms | 1/71 | 1 | 0 | 0 | 1 |
| FLEURS sạch | B | 320 ms–1 s | 12/1192 | 12 | 0 | 0 | 12 |
| FLEURS sạch | B | >1 s | 56/1601 | 54 | 0 | 2 | 54 |

| Bộ | Cấu hình | Khoảng cách tới biên | FP/NS | p<end | end≤p<start | p≥start | FP biến mất khi giảm giữ |
|---|---|---|---:|---:|---:|---:|---:|
| ViYT-Diar | A | <96 ms | 2013/2388 | 850 | 157 | 1006 | 954 |
| ViYT-Diar | A | 96–<250 ms | 1484/1875 | 1156 | 81 | 247 | 1197 |
| ViYT-Diar | A | 250–<500 ms | 399/852 | 277 | 20 | 102 | 294 |
| ViYT-Diar | A | 500–<1000 ms | 85/551 | 36 | 11 | 38 | 46 |
| ViYT-Diar | A | ≥1 s | 1277/2664 | 108 | 21 | 1148 | 142 |
| ViYT-Diar | B | <96 ms | 2239/2388 | 737 | 179 | 1323 | 857 |
| ViYT-Diar | B | 96–<250 ms | 1713/1875 | 1105 | 161 | 447 | 1202 |
| ViYT-Diar | B | 250–<500 ms | 699/852 | 455 | 63 | 181 | 506 |
| ViYT-Diar | B | 500–<1000 ms | 219/551 | 95 | 34 | 90 | 117 |
| ViYT-Diar | B | ≥1 s | 1526/2664 | 219 | 80 | 1227 | 294 |
| FLEURS sạch | A | <96 ms | 9/431 | 9 | 0 | 0 | 9 |
| FLEURS sạch | A | 96–<250 ms | 13/602 | 13 | 0 | 0 | 13 |
| FLEURS sạch | A | 250–<500 ms | 3/775 | 3 | 0 | 0 | 3 |
| FLEURS sạch | A | 500–<1000 ms | 0/892 | 0 | 0 | 0 | 0 |
| FLEURS sạch | A | ≥1 s | 0/164 | 0 | 0 | 0 | 0 |
| FLEURS sạch | B | <96 ms | 23/431 | 21 | 0 | 2 | 21 |
| FLEURS sạch | B | 96–<250 ms | 24/602 | 24 | 0 | 0 | 24 |
| FLEURS sạch | B | 250–<500 ms | 22/775 | 22 | 0 | 0 | 22 |
| FLEURS sạch | B | 500–<1000 ms | 0/892 | 0 | 0 | 0 | 0 |
| FLEURS sạch | B | ≥1 s | 0/164 | 0 | 0 | 0 | 0 |

- A trên ViYT-Diar có 5.258 FP, trong đó 2.427 (46,16%) có p<end, 290 (5,52%) giữa hai ngưỡng và 2.541 (48,33%) đạt ngưỡng bắt đầu. B có 6.396 FP, tương ứng 2.611 (40,82%), 517 (8,08%) và 3.268 (51,09%). Giảm thời gian giữ trong phép chẩn đoán loại 2.633/2.976 FP, tức 50,08%/46,53%, vẫn còn FAR 31,51%/41,06% trên 4,443 phút non-speech. Trong các FP cách biên ít nhất 1 s, 1.148/1.277 (A) và 1.227/1.526 (B) có p đạt ngưỡng bắt đầu. Thời gian giữ chỉ giải thích một phần kết quả.
- FLEURS sạch A có 25 FP (tất cả dưới ngưỡng end), B có 69 FP (67 dưới end, 2 đạt start), không có FP cách biên ≥1 s. Khi giảm giữ, FAR còn 0,00%/0,07% trên 1,527 phút non-speech. Nhóm FP này gần như hoàn toàn có thể giải thích bằng hysteresis.
- JSON lưu thêm bảng chéo 3 × 5 theo cả độ dài khoảng và khoảng cách, từng hàng là `[gap_index, distance_index, NS, FP, low, middle, high, removed]` (chỉ số nhóm bắt đầu từ 0).

### Năng lượng trong non-speech

RMS trên các mẫu thực mỗi frame, dBFS, p10/trung vị/p90. Frame dưới −60 dBFS là chỉ dấu mức rất nhỏ theo scale số PCM. Mức năng lượng không phân loại được speech, nhạc, tiếng động hoặc nhiễu.

| Bộ | Nhóm frame | Số frame | p10 / trung vị / p90 (dBFS) | < −60 dBFS (%) |
|---|---|---:|---:|---:|
| ViYT-Diar | Speech | 30731 | -39,0 / -26,1 / -16,3 | 0,3 |
| ViYT-Diar | Non-speech | 8330 | -59,0 / -37,4 / -19,7 | 8,8 |
| ViYT-Diar | A fp | 5258 | -57,5 / -37,1 / -17,6 | 7,0 |
| ViYT-Diar | A tn | 3072 | -61,4 / -37,7 / -25,2 | 11,8 |
| ViYT-Diar | B fp | 6396 | -58,2 / -37,2 / -18,5 | 7,9 |
| ViYT-Diar | B tn | 1934 | -61,6 / -37,7 / -25,0 | 11,8 |
| FLEURS sạch | Speech | 27928 | -45,3 / -29,6 / -19,9 | 0,0 |
| FLEURS sạch | Non-speech | 2864 | -120,0 / -120,0 / -120,0 | 98,6 |
| FLEURS sạch | A fp | 25 | -120,0 / -120,0 / -120,0 | 100,0 |
| FLEURS sạch | A tn | 2839 | -120,0 / -120,0 / -120,0 | 98,6 |
| FLEURS sạch | B fp | 69 | -120,0 / -120,0 / -120,0 | 95,7 |
| FLEURS sạch | B tn | 2795 | -120,0 / -120,0 / -120,0 | 98,7 |

ViYT-Diar có trung vị non-speech −37,4 dBFS và chỉ 8,8% frame dưới −60 dBFS, trong khi FLEURS sạch có trung vị −120 dBFS (sàn số) và 98,6% frame dưới −60 dBFS. Chênh lệch năng lượng phù hợp với khác biệt giữa âm thanh tự nhiên ngoài vùng nhãn và khoảng lặng tổng hợp. Chưa có người nghe kiểm nội dung nên chưa thể quy FP ViYT-Diar thành tiếng nói bị bỏ nhãn, nhạc, tiếng động hay lỗi model cụ thể.

### Kiểm tra lỗi đọc, lấy mẫu và đồng bộ thời gian

- Kiểm SHA-256/kích thước theo manifest của từng WAV/nhãn, kiểm rate mono 16 kHz, đúng số mẫu và mốc nằm trong audio. Model SHA-256 `f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31`; ONNX Runtime 1.32.0 CPU một luồng, NumPy 1.26.4. Reset state/context mỗi file, PCM16 chia 32768, float32 giữ scale gốc, đệm zero frame cuối. Không có mẫu vượt miền [-1,1] trong 42 file ở lần kiểm trước. Với 20 ViYT-Diar, đối chiếu toàn bộ mẫu PCM bằng thư viện `wave` hoặc đọc chunk RIFF float32 độc lập; khớp tuyệt đối với bộ đọc hiện tại.
- Đọc nhãn ViYT-Diar theo các cặp start/end trong JSON với kiểm chiều dài mảng speaker. So khớp từng frame nhãn với cách tính trực tiếp OR của mọi khoảng gốc trên trung điểm. Khớp toàn bộ 39.061 frame, cho thấy không mất khoảng, không tự nối qua pause khi hợp nhãn. Hai nhãn VoxConverse vượt EOF 24/92 ms được cắt ở EOF theo quy tắc đã công bố; Indic bỏ thẻ tiếng động đứng riêng; AMI dùng mốc transcriber. Không phát hiện lỗi ở bộ đọc, scale, lấy mẫu hoặc phép hợp có thể giải thích chênh lệch trên ViYT-Diar.
- Phép kiểm nhạy dịch toàn bộ nhãn từng file ±0,25/0,5/1/2 s (cắt ở biên file), giữ nguyên dự đoán. Chỉ để kiểm khả năng lệch đồng hồ chung, không đổi nhãn hay chọn cấu hình. Bảng FAR (%) của ViYT-Diar có mẫu số phút frame tương ứng với nhãn dịch.

| Dịch nhãn (s) | NS (phút frame) | FAR A (%) | FAR B (%) | F1 A/B (%) |
|---:|---:|---:|---:|---:|
| -2 | 4,940 | 80,45 | 86,65 | 85,90 / 86,65 |
| -1 | 4,666 | 78,25 | 84,52 | 87,07 / 87,87 |
| -0.5 | 4,534 | 75,68 | 82,47 | 88,00 / 88,68 |
| -0.25 | 4,473 | 72,30 | 80,61 | 88,96 / 89,27 |
| 0 | 4,443 | 63,12 | 76,78 | 91,32 / 90,28 |
| 0.25 | 4,468 | 57,96 | 74,72 | 92,60 / 90,74 |
| 0.5 | 4,514 | 66,08 | 75,14 | 90,49 / 90,56 |
| 1 | 4,628 | 75,56 | 80,90 | 87,86 / 88,89 |
| 2 | 4,878 | 78,98 | 83,96 | 86,45 / 87,54 |

Dịch +250 ms làm FAR A giảm còn 57,96%, B còn 74,72%, phù hợp việc quyết định có độ trễ và giữ speech sau biên. Không phép dịch nào đã thử đưa FAR xuống gần FLEURS sạch. Kết quả loại trừ giải thích đơn giản bằng lệch đồng hồ chung trong các phép thử này. Độ khớp ngữ nghĩa/từng biên và lệch khác nhau giữa từng bản ghi vẫn cần người nghe xác minh cùng audio nguồn.

Đối chiếu collar của lượt trước, chỉ loại frame cách biên hợp speech ≤250 ms (ngoại trừ đầu/cuối file), giữ nguyên cấu hình. FAR vẫn cao ở ViYT-Diar. Các mẫu số sau collar giảm mạnh nên chỉ số chính lấy ở collar 0.

| Bộ | NS không collar (phút frame) | FAR A/B (%) | NS sau collar (phút frame) | FAR A/B (%) | F1 A/B sau collar (%) | Miss A/B sau collar (%) |
|---|---:|---:|---:|---:|---:|---:|
| ViYT-Diar | 4,443 | 63,12 / 76,78 | 2,169 | 43,30 / 60,09 | 96,39 / 95,13 | 0,1131 / 0,0042 |
| Indic | 2,175 | 25,18 / 42,94 | 1,296 | 8,48 / 27,16 | 98,35 / 98,93 | 2,9164 / 1,0322 |
| VoxConverse | 5,045 | 38,01 / 63,73 | 3,315 | 25,51 / 53,70 | 97,62 / 96,67 | 1,7599 / 0,4867 |
| AMI | 7,195 | 8,78 / 16,70 | 6,126 | 3,47 / 10,41 | 95,08 / 96,60 | 8,5434 / 3,9893 |

### Các đoạn báo nhầm cần nghe trước

Các khoảng dưới đây là chuỗi frame FP liên tiếp theo nhãn trung điểm và trạng thái cuối frame, thời gian từ đầu frame đầu tiên đến cuối frame cuối (không phải timestamp callback). Tập đầy đủ 20 khoảng dài nhất mỗi cấu hình và mỗi bộ sạch/ViYT-Diar nằm trong `data/human_vad/standard_results.json`. Không gán nội dung âm thanh cho các đoạn khi chưa nghe.

| Cấu hình | WAV trong `data/human_vad/viyt/` | Đầu (giây) | Dài (giây) |
|---|---|---:|---:|
| A | `vi_050.wav` | 22,560 | 14,624 |
| A | `vi_050.wav` | 7,872 | 8,192 |
| A | `vi_050.wav` | 0,480 | 7,072 |
| A | `vi_050.wav` | 16,416 | 5,888 |
| A | `vi_050.wav` | 39,072 | 4,064 |
| B | `vi_050.wav` | 0,480 | 42,656 |
| B | `vi_070.wav` | 1,792 | 2,368 |
| B | `vi_070.wav` | 5,824 | 2,048 |
| B | `vi_005.wav` | 49,280 | 1,888 |
| B | `vi_035.wav` | 26,848 | 1,760 |

**Cập nhật 24/12/2026:** đoạn 0–43 giây của `vi_050.wav` đã được xác nhận là sai nhãn. Các bảng trong báo cáo này giữ nguyên số cũ, còn [trang benchmark](benchmarks.md) đã loại video này.

`vi_050.wav` có nhãn speech đầu tiên ở 43,122 s. Cấu hình B có dãy frame FP liên tục từ 0,480 s đến 43,136 s, kéo dài sát mốc nhãn đầu. File này chiếm 26,61% FP của A và 23,31% FP của B. Kiểm tra độ nhạy bỏ riêng file này (không loại khỏi kết quả chính) cho FAR A/B 56,72%/72,09% trên 3,629 phút frame non-speech còn lại. Chênh lệch FAR không tập trung hoàn toàn vào một file. Mở file này và danh sách trên bằng [công cụ sửa nhãn offline](../reference/label_editor.html) để nghe xác minh từng khoảng. Xem [hướng dẫn](data.md#công-cụ-kiểm-tra-và-sửa-nhãn-offline).

## Kiểm tra chéo resampler hiện tại của app

Mô phỏng `PcmFrameAssembler.kt`/`PolyphaseFir` trên toàn bộ 20 WAV ViYT-Diar và 24 WAV FLEURS sạch. Tạo PCM16 44,1/48 kHz từ dữ liệu gốc 16 kHz bằng nội suy tuyến tính, rồi hạ mẫu dùng đúng FIR Blackman cutoff 7 kHz, 160 pha ở 44,1 kHz, một pha tại 48 kHz, độ trễ nhóm 67/72 mẫu nguồn (1,519/1,500 ms), lịch sử zero, giữ pha, hoàn thành chu kỳ EOF và đệm frame cuối theo spec. Không bù trễ nhóm trong phép chấm. Kiểm thử với cách viết streaming độc lập mô phỏng bộ đếm Kotlin, mẫu ngẫu nhiên có EOF lẻ sai khác ≤1e-7 (bao gồm trường hợp phải đọc mẫu zero ngoài EOF), kiểm passband 1 kHz và alias 12 kHz→4 kHz theo tiêu chí test Kotlin. Chạy ONNX gốc trên đầu ra NumPy. Tín hiệu tăng tần số tổng hợp không có nội dung tự nhiên trên 8 kHz và không phản ánh mic thật. Chưa chạy JVM/Android.

| Bộ | Rate đầu vào | Cấu hình | NS (phút frame) | F1 / Miss / FAR (%) | Frame đổi trạng thái | MAE xác suất |
|---|---|---|---:|---:|---:|---:|
| ViYT-Diar | 16000 | A | 4,443 | 91,32 / 1,60 / 63,12 | 0 | 0,00000 |
| ViYT-Diar | 16000 | B | 4,443 | 90,28 / 0,60 / 76,78 | 0 | 0,00000 |
| ViYT-Diar | 44100 | A | 4,443 | 91,23 / 1,76 / 63,16 | 147 | 0,01144 |
| ViYT-Diar | 44100 | B | 4,443 | 90,22 / 0,63 / 77,12 | 254 | 0,01144 |
| ViYT-Diar | 48000 | A | 4,443 | 91,25 / 1,75 / 63,07 | 147 | 0,01126 |
| ViYT-Diar | 48000 | B | 4,443 | 90,24 / 0,64 / 76,89 | 245 | 0,01126 |
| FLEURS sạch | 16000 | A | 1,527 | 84,24 / 27,16 / 0,87 | 0 | 0,00000 |
| FLEURS sạch | 16000 | B | 1,527 | 88,57 / 20,32 / 2,41 | 0 | 0,00000 |
| FLEURS sạch | 44100 | A | 1,527 | 84,29 / 27,09 / 0,84 | 116 | 0,00690 |
| FLEURS sạch | 44100 | B | 1,527 | 88,51 / 20,41 / 2,41 | 121 | 0,00690 |
| FLEURS sạch | 48000 | A | 1,527 | 84,29 / 27,10 / 0,84 | 113 | 0,00678 |
| FLEURS sạch | 48000 | B | 1,527 | 88,51 / 20,42 / 2,41 | 120 | 0,00678 |

Trên ViYT-Diar, chênh lệch FAR do replay 44,1/48 kHz so với native 16 kHz nằm trong −0,05 đến +0,34 điểm phần trăm ở A/B. FLEURS sạch chênh lệch không quá 0,04 điểm. Tỷ lệ phát hiện đoạn giữ nguyên (ViYT 464/464, FLEURS 72/72). Bảng replay dùng điểm ước lượng mô tả, chưa tính CI cho chênh lệch ghép cặp. Các biên cuối có thể thay đổi đáng kể khi một sự kiện nối/tách vùng dài: ViYT A p95 offset 28.130 ms native và 21.131 ms ở cả hai replay; B 44.249 ms native, 47.992/47.848 ms replay. Số đo frame cho thấy resampler hiện tại trong phép mô phỏng này không giải thích chênh lệch FAR hàng chục điểm giữa hai bộ. Chưa đo mic 44,1/48 kHz thực, độ trễ vật lý, CPU, pin hoặc Android parity.

### Tái lập và sửa nhãn

Chạy từ root repo với `data/.venv` có sẵn; dùng dữ liệu đã tải và kết quả đánh giá human trước đó. Không chạy lại bước tải hay chọn ngưỡng Silero.

```powershell
data/.venv/Scripts/python.exe -B reference/standard_eval.py
data/.venv/Scripts/python.exe -B -m pytest reference -q --basetemp data/pytest-standard-eval-final3
```

Kết quả thực **64 passed**, trong đó 17 test mới kiểm biên đoạn/EOF, mất phần đầu, FA, bootstrap, phân rã FP, định dạng nhãn, đối chiếu resampler và tone. HTML chạy kiểm tra cú pháp JavaScript và kiểm tra chức năng đọc WAV PCM16/float32, TXT/JSON, kéo biên, xuất định dạng bằng Node có sẵn. Chưa kiểm thao tác nghe trực tiếp trên trình duyệt. Đầu ra `data/human_vad/standard_results.json` chứa toàn bộ CI, số đo đoạn, lưới năng lượng dev, phân tích FP, các khoảng cần nghe và resampler; `data/human_vad/review_labels/` chứa 20 TXT ViYT-Diar chuyển từ nhãn công bố. Cả hai giữ cục bộ và đã được Git ignore.

Dùng [label_editor.html](../reference/label_editor.html) cho cả 20 file dev bên dưới và ViYT-Diar. Sau khi lưu TXT sửa riêng vào `data/manual-dev/clean` hoặc `data/manual-dev/5db`, chấm hai cấu hình cố định A/B cùng số đo đoạn và CI bằng lệnh sau (thay clean bằng 5db cho nhóm nhiễu).

```powershell
data/.venv/Scripts/python.exe -B reference/standard_eval.py --manual-labels data/manual-dev/clean --audio-directory data/public/eval/dev/clean --output data/manual-dev/clean-results.json
```

Cách mở WAV và nhãn, nghe khoảng FP và chấm nhãn đã nghe lại trên ViYT-Diar ghi trong [docs/data.md](data.md#công-cụ-kiểm-tra-và-sửa-nhãn-offline). Chưa có 20 nhãn dev được người nghe sửa hoặc nhãn kiểm lại các FP ViYT-Diar. Chưa thể dùng kết quả này xác nhận mục tiêu sản phẩm hoặc đổi mặc định. Các phép đo lịch sử dưới đây giữ lại để truy vết, sử dụng các định nghĩa cũ khi ghi rõ.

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
- Trong phép đo ban đầu này, nhiễu thuộc bốn nhóm âm thanh, chưa có hội thoại chồng lấn, môi trường quán cà phê, âm vang phòng, biến dạng mic hay bản ghi tự nhiên trên điện thoại. Trộn SNR theo vùng nhãn, vì vậy SNR tính riêng trên các âm tiết thật có thể khác. Các điều kiện bổ sung được khảo sát ở mục [điện thoại mô phỏng](#đánh-giá-vad-tiếng-việt-trong-điều-kiện-điện-thoại-mô-phỏng).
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

## Đánh giá VAD tiếng Việt trong điều kiện điện thoại mô phỏng

Giọng đọc FLEURS tiếng Việt đã được đánh giá bằng nhãn RMS và các điều kiện tổng hợp. Bộ thu hội thoại tiếng Việt bằng điện thoại có nhãn thời gian do người nghe gán vẫn còn thiếu.

### Nguồn và cách tái lập

Thông tin nguồn dữ liệu, giấy phép và URL tải cố định được ghi tại [Dữ liệu công khai](data.md#nguồn-bổ-sung-cho-điều-kiện-điện-thoại-mô-phỏng).

- Giọng nói dùng lại phân hoạch chính thức dev/test FLEURS tiếng Việt, CC BY 4.0, revision `70bb2e84b976b7e960aa89f1c648e09c59f894dd`. Bộ nền ESC-10 CC BY 3.0 giữ nguyên hai fold tách nguồn. Attribution từng clip nằm ở `data/public/noise/LICENSE`. [FLEURS](https://huggingface.co/datasets/google/fleurs) · [ESC-50](https://github.com/karolpiczak/ESC-50)
- DEMAND của Joachim Thiemann, Nobutaka Ito và Emmanuel Vincent, DOI `10.5281/zenodo.1227121`. Dùng ba ZIP 16 kHz `OOFFICE`, `STRAFFIC`, `PCAFETER`, tổng 314.999.376 byte, tải công khai từ record cố định. PDF gốc ghi CC BY-SA 3.0 cho audio, metadata Zenodo ghi CC BY 4.0. Ghi công và giữ điều kiện ShareAlike của tài liệu gốc nếu phân phối bản phái sinh. Đã đối chiếu MD5 do Zenodo công bố rồi ghi SHA-256 tại `phone_eval.py`. Dùng một kênh mỗi cảnh, giữ riêng trong test. [Record DEMAND](https://zenodo.org/records/1227121) · [PDF DEMAND](https://zenodo.org/records/1227121/files/DEMAND.pdf)
- RIR-Bench-Hard của Mandip Goswami, CC BY 4.0, không gated. Tải hai WAV tổng 95.224 byte theo revision `3475d43a384a4325309d701cc95743b81479de36` và SHA-256 LFS. Đây là RIR mô phỏng có đuôi vang dài. Hai file dùng riêng trong test, chuẩn hóa L2 về 0,5 trước khi chập. [Dataset card](https://huggingface.co/datasets/mandipgoswami/RIR-Bench-Hard/tree/3475d43a384a4325309d701cc95743b81479de36)

```powershell
data/.venv/Scripts/python.exe -B reference/phone_eval.py --demand-directory data/pytest-stage-1-verified --output data/pytest-stage-1-verified/phone-final.json
data/.venv/Scripts/python.exe -B -m pytest reference -q --basetemp data/pytest-stage-1-verified/phone-unit
```

`phone_eval.py` chạy Silero gốc trên CPU, một luồng, độ dài frame 512 mẫu. Seed mặc định `20261219`. Các biến đổi gồm giảm 20 dB, chập RIR ngẫu nhiên suy giảm dài 200 ms, FIR 300–3.400 Hz, và tăng gain ×12 rồi cắt cứng. Các nhiễu ghép ở 5 dB SNR theo RMS trong vùng lời nói. Mỗi stream reset state. Đo FAR theo frame và đếm cạnh lên hysteresis trên các clip âm tính đã kiểm soát. Căng tin, văn phòng và giao thông có thể chứa lời nói. Mật độ kích hoạt của chúng nằm riêng và các chỉ số hỗn hợp chỉ đo so với mốc của giọng mục tiêu.

Cấu hình mặc định là 0,50/0,35, giữ im lặng 320 ms. Lưới có sẵn chọn theo F1 micro trên dev gồm các điều kiện lời nói và âm tính, với cùng 96 ms xác nhận speech. Cấu hình chọn được 0,25/0,15 và 480 ms, sau đó áp dụng cố định cho test. Các biến thể dùng chung bản ghi gốc trong mỗi split. FLEURS test đã xuất hiện trong các benchmark trước của repo, nên đây là phép so sánh cấu hình trên phân hoạch cố định đã dùng trước đó. Chưa có metadata cho phép chấm riêng ba vùng giọng trên các bản đã lấy mẫu.

Nhãn gốc lấy từ ước lượng vùng câu bằng RMS trên giọng sạch. Hai biến thể 3% và 10% đỉnh RMS cục bộ dùng cửa sổ 10 ms và phần đệm 20 ms. Biến thể chỉ có thể co biên trong vùng gốc, vẫn tính cả khoảng lặng nội câu và có thể loại phụ âm nhỏ. Cùng xác suất VAD được chấm lại với từng nhãn. Chênh lệch giữa các nhãn đo độ nhạy của phép chấm. Sai số so với lời nói thực và phần vang cuối câu cần nhãn nghe độc lập để định lượng.

### Kết quả test

FLEURS có 16 bản ghép dev (10,667 phút) và 24 bản ghép test (16,416 phút), tương ứng 48 và 72 câu gốc. Mỗi hàng điều kiện có lời bên dưới tái sử dụng 24 bản test. Các cặp số theo thứ tự mặc định / cấu hình chọn trên dev. Các chỉ số F1, Miss và FAR tính theo phần trăm.

| Điều kiện | F1 | Miss | FAR |
|---|---:|---:|---:|
| Sạch | 84,24 / 88,57 | 27,16 / 20,32 | 0,87 / 2,41 |
| Gain −20 dB | 84,39 / 88,71 | 26,93 / 19,98 | 0,91 / 3,81 |
| Vang tổng hợp | 84,63 / 88,72 | 26,57 / 20,11 | 0,98 / 1,96 |
| Dải điện thoại | 83,99 / 89,27 | 27,55 / 19,06 | 0,84 / 3,77 |
| Clipping | 84,86 / 89,75 | 26,23 / 18,29 | 0,87 / 3,70 |
| Mưa +5 dB | 84,48 / 89,68 | 26,80 / 17,97 | 0,87 / 8,87 |
| Sóng +5 dB | 85,23 / 90,64 | 25,59 / 16,06 | 1,85 / 12,43 |
| Trực thăng +5 dB | 84,79 / 90,48 | 26,30 / 16,42 | 1,33 / 11,35 |
| Lửa +5 dB | 84,58 / 90,33 | 26,62 / 17,02 | 1,33 / 7,23 |
| Văn phòng DEMAND +5 dB | 84,43 / 88,94 | 26,88 / 19,69 | 0,87 / 2,72 |
| Giao thông DEMAND +5 dB | 84,32 / 89,32 | 27,04 / 19,07 | 0,84 / 2,62 |
| Căng tin DEMAND có babble +5 dB | 89,16 / 94,28 | 17,15 / 3,46 | 29,33 / 80,55 |
| RIR `long_t60_0000` | 85,77 / 89,97 | 24,80 / 17,91 | 1,54 / 3,84 |
| RIR `long_t60_0001` | 85,94 / 90,01 | 24,56 / 17,85 | 1,22 / 3,70 |

Hàng căng tin dùng mốc của giọng đọc mục tiêu. FAR 80,55% gồm cả những frame có thể chứa giọng nền thực. Chỉ số này phản ánh mức kích hoạt ngoài vùng giọng mục tiêu trong bản trộn.

| Chỉ có âm thanh DEMAND | Đoạn | Phút | Frame kích hoạt (%) | Lần kích hoạt/phút |
|---|---:|---:|---:|---:|
| Văn phòng | 21 | 5,000 | 0 / 0 | 0 / 0 |
| Giao thông | 21 | 5,000 | 0 / 0 | 0 / 0 |
| Căng tin có babble | 21 | 5,000 | 2,29 / 33,76 | 1,200 / 6,200 |

Mỗi cảnh DEMAND là một bản ghi gốc, chia cửa sổ 15 giây và giữ phần dư cuối tệp. Các đoạn không đại diện cho 21 địa điểm độc lập. Không có nhãn nghe cho DEMAND để phân loại từng kích hoạt theo đúng/sai.

| Âm tính | Clip | Phút | FAR (%) | Lần kích hoạt giả/phút |
|---|---:|---:|---:|---:|
| Xung | 8 | 2,000 | 0 / 0 | 0 / 0 |
| Mưa | 2 | 0,167 | 0 / 0 | 0 / 0 |
| Sóng | 2 | 0,167 | 0 / 0 | 0 / 0 |
| Trực thăng | 2 | 0,167 | 0 / 7,64 | 0 / 6,000 |
| Lửa | 2 | 0,167 | 0 / 0 | 0 / 0 |
| Gộp | 16 | 2,667 | 0 / 0,48 | 0 / 0,375 |

Một kích hoạt trên trực thăng giải thích toàn bộ FAR của cấu hình chỉnh trong tập âm tính. Mỗi loại ESC chỉ có 10 giây nên tỷ lệ kích hoạt/phút dao động mạnh. Kết quả 0 trên xung chỉ bao phủ 2 phút xung tổng hợp.

| Điều kiện | F1 nhãn gốc (%) | F1 RMS 3% (%) | F1 RMS 10% (%) |
|---|---:|---:|---:|
| Sạch | 84,24 / 88,57 | 84,89 / 89,12 | 88,26 / 91,58 |
| Gain −20 dB | 84,39 / 88,71 | 85,04 / 89,26 | 88,37 / 91,57 |
| Vang tổng hợp | 84,63 / 88,72 | 85,27 / 89,26 | 88,51 / 91,61 |
| Dải điện thoại | 83,99 / 89,27 | 84,64 / 89,73 | 87,97 / 91,94 |
| Clipping | 84,86 / 89,75 | 85,51 / 90,24 | 88,80 / 92,29 |

Trên bản sạch, thay nhãn gốc bằng RMS 10% làm F1 mặc định tăng 4,02 điểm phần trăm. Chênh lệch giữa hai cấu hình giảm từ 4,33 xuống 3,32 điểm. Số này cho thấy mức độ phụ thuộc vào cách đặt biên trên giọng đọc; cần đối chiếu nhãn nghe trước khi đổi mặc định.

### 20 file dev để gán nhãn tay

Đường dẫn tính từ `data/public/eval/dev/`. Bốn file `5db` ghép thêm nhiễu vào bốn bản sạch tương ứng. Danh sách có 20 WAV và 16 bản ghép lời gốc.

| | | | |
|---|---|---|---|
| `clean/000.wav` | `clean/001.wav` | `clean/002.wav` | `clean/003.wav` |
| `clean/004.wav` | `clean/005.wav` | `clean/006.wav` | `clean/007.wav` |
| `clean/008.wav` | `clean/009.wav` | `clean/010.wav` | `clean/011.wav` |
| `clean/012.wav` | `clean/013.wav` | `clean/014.wav` | `clean/015.wav` |
| `5db/000.wav` | `5db/005.wav` | `5db/010.wav` | `5db/015.wav` |

Mở từng WAV trong Audacity và tạo Label Track rỗng. Nghe cả đoạn rồi nghe lại ở biên. Đánh dấu từ âm đầu nghe được đến âm cuối, gồm phụ âm vô thanh. Tách khoảng ngừng rõ ràng, bỏ hơi thở, nhạc và tiếng động phi lời. Giữ giọng nền nghe được ở một track riêng để kiểm tra theo mục tiêu sản phẩm. Đánh dấu thời điểm còn nghi ngờ trong ghi chú riêng. Xuất nhãn thành TXT UTF-8 cột `start`, `end`, `speech`, phân cách tab, thời gian tính bằng giây. Lưu theo cùng tên gốc ở thư mục riêng trong `data/` để giữ nhãn RMS phục vụ đối chiếu. Chấm hai cấu hình đã khóa bằng `reference/evaluate.py` hoặc dùng nhãn dev để chọn vòng cấu hình kế tiếp.

Để chấm, đặt WAV cùng TXT nhãn `speech` trong `data/manual-dev/clean` và `data/manual-dev/5db` theo điều kiện. Chạy hai lệnh dưới đây cho từng thư mục.

```powershell
data/.venv/Scripts/python.exe -B reference/evaluate.py data/manual-dev/clean
data/.venv/Scripts/python.exe -B reference/evaluate.py data/manual-dev/clean --start-thresholds 0.25 --end-thresholds 0.15 --min-silence-ms 480
```

### Nguồn đã sàng lọc

- VietSpeech có thẻ Apache 2.0 và nội dung tiếng Việt thu từ nguồn xã hội. API báo gated `auto` ở revision `0f18688afa9b64ea515d3fdaad850999b86a0f52`. Muốn dùng cần đăng nhập và chấp nhận điều kiện truy cập. [VietSpeech](https://huggingface.co/datasets/NhutP/VietSpeech)
- DNU-ViSpeech dùng CC BY-NC 4.0 cho dữ liệu DNU và CC BY-NC-SA 4.0 cho phần VIVOS. Cần quyền thương mại riêng của chủ dữ liệu. [DNU-ViSpeech](https://huggingface.co/datasets/TrangLe2108/DNU-ViSpeech)
- LSVSC có đối chiếu Bắc/Trung/Nam trong bài báo và bản mirror không gated gắn CC BY 4.0. Shard test đầu 392.074.780 byte ở revision `269de0604fd94765648cbfcaed4341ef65a31e50`. Chưa xác minh được giấy phép thương mại của audio gốc từ tác giả, và venv hiện không có trình đọc Parquet. [Bài báo LSVSC](https://www.mdpi.com/2079-9292/13/5/977) · [Mirror](https://huggingface.co/datasets/doof-ferb/LSVSC)
- SpeechDataAI mô tả hội thoại tự phát, có vùng, thiết bị và transcript canh thời gian. Kho chỉ có card, cần liên hệ nhà cung cấp lấy mẫu và điều khoản sử dụng. [Vietnamese Conversational Speech](https://huggingface.co/datasets/SpeechDataAI/vietnamese-conversational-speech)
- AVA-Speech có nhãn hoạt động giọng nói dày do người gán. Nhãn Google là CC BY 4.0, còn video YouTube cần xác minh quyền từng bản. [AVA Speech](https://sites.research.google/gr/ava/download/)
- Wikimedia Commons có *Cafe ambiance* của Marble Toast (CC0), *Ventilador* của Armartinell (CC BY-SA 4.0), *Modelm* của Cpuwhiz13 (public domain), *Piano and beat* của Wiki Learning Tec de Monterrey (CC BY-SA 4.0). Tải trực tiếp trả HTTP 403 qua `urllib` sau hai lần thử mỗi file. Thử lại `Modelm` với User-Agent riêng nhận HTTP 429. Căng tin DEMAND thay thế cho cảnh có tiếng trò chuyện. [Cafe ambiance](https://commons.wikimedia.org/wiki/File:Cafe_ambiance.ogg) · [Ventilador](https://commons.wikimedia.org/wiki/File:Ventilador.ogg) · [Modelm](https://commons.wikimedia.org/wiki/File:Modelm.ogg) · [Piano and beat](https://commons.wikimedia.org/wiki/File:Piano_and_beat.ogg)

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
gradle :vad:testDebugUnitTest --tests io.github.pnthang04.vad.PcmFrameAssemblerTest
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

## Đánh giá hết lượt nói tiếng Việt (v1.2)

### Model và đặc trưng

- Smart Turn v3.2 (phát hành 07/01/2026), CPU ONNX INT8, 8.679.182 byte (~8,28 MiB), BSD-2-Clause. Backbone Whisper Tiny encoder, đầu phân loại tuyến tính, khoảng 8 triệu tham số. Hỗ trợ 23 ngôn ngữ, gồm tiếng Việt. [Thông báo v3.2](https://www.daily.co/blog/smart-turn-v3-2-handling-noisy-environments-and-short-responses/), [model card](https://huggingface.co/pipecat-ai/smart-turn-v3), [repo gốc](https://github.com/pipecat-ai/smart-turn).
- Revision weights `f766f81d3cfdf7737ac64aad813d91bbfd56bf93`; SHA-256 `2bb026316b14a660486a75b1733cd3fbab8c2fd0314dc9af7be49f8cca967e4f` khớp hash công bố. File đánh giá tại `data/smart-turn/smart-turn-v3.2-cpu.onnx` (Git bỏ qua), giấy phép và hướng dẫn tải tại `models/smart-turn/`. Graph ONNX có QuantizeLinear/DequantizeLinear, đầu vào `input_features` float32 `[batch,80,800]`, output `logits` float32 `[batch,1]` đã qua Sigmoid (xác suất hết lượt). [Tệp model và checksum](https://huggingface.co/pipecat-ai/smart-turn-v3/blob/f766f81d3cfdf7737ac64aad813d91bbfd56bf93/smart-turn-v3.2-cpu.onnx).
- PCM mono 16 kHz, float32 trong [-1,1]. Giữ 8 giây cuối (128.000 mẫu), đệm zero bên trái nếu ngắn, rồi chuẩn hóa `(x-mean)/sqrt(var+1e-7)` trên toàn cửa sổ. STFT FFT 400 (25 ms), hop 160 (10 ms), cửa sổ Hann tuần hoàn, đệm reflect 200 mẫu hai đầu, magnitude bình phương. 80 bộ lọc mel Slaney chuẩn hóa diện tích, dải 0–8 kHz. `log10(max(mel,1e-10))`, bỏ frame cuối, chặn dưới tại max−8, tiếp theo `(log_mel+4)/4`. Đầu ra C-contiguous float32 `[1,80,800]`. Ngưỡng mặc định upstream `p > 0,5`. [inference.py](https://github.com/pipecat-ai/smart-turn/blob/main/inference.py), [audio_utils.py](https://github.com/pipecat-ai/smart-turn/blob/main/audio_utils.py), [Whisper feature extractor](https://github.com/huggingface/transformers/blob/v4.57.3/src/transformers/models/whisper/feature_extraction_whisper.py).
- Parity: fixture `reference/smart_turn_whisper_parity.npz` tạo từ các hàm NumPy gốc của Transformers v4.57.3 (`mel_filter_bank`, `spectrogram`, `window_function`, `zero_mean_unit_var_norm`, `_np_extract_fbank_features` cùng hàm phụ quy đổi mel), trích từ mã nguồn và chạy cục bộ với NumPy có sẵn. SHA-256 mã gốc `audio_utils.py` = `c038450307a8dbc9a95eed8e413770f34814fa38058121ca9f2eee8dd0dfa958`, `feature_extraction_whisper.py` = `c209e669fae0ea5de92e1846d8790e3d6d66ce28f4cd4071789c2eec88c84a66`. Bốn input xác định (rỗng, hai tần số sin, nhiễu dài >8 giây và xung). Fixture chỉ chứa đặc trưng tín hiệu nhân tạo và xác suất. Bài `test_upstream_parity` luôn kiểm toàn tensor với atol 1e-5, rtol 0, shape, dtype và tính liên tục của bộ nhớ. Bài `test_model_probability_parity` kiểm SHA-256, xác suất trên cả tensor tham chiếu và audio qua wrapper, chỉ skip kèm hướng dẫn tải khi thiếu file ONNX.

### Rà lỗi parity đa nền tảng

- CI Linux commit `b692311` (run 50649473664) vượt qua kiểm log-mel của mẫu rỗng, nhưng xác suất INT8 là 0,9870367050170898 so với fixture Windows 0,9875311851501465, lệch tuyệt đối 0,0004944801330566406. [Annotation lỗi CI](https://github.com/pnthang04/VAD-ondevice/actions/runs/50649473664/job/156287533751).
- Tái hiện trên Windows với cùng tensor float32 tham chiếu, ONNX Runtime 1.32.0 CPU, một luồng. Khi dùng `ORT_DISABLE_ALL` hoặc `ORT_ENABLE_BASIC`, mẫu rỗng cho đúng giá trị CI. Sai khác tuyệt đối so với `ORT_ENABLE_ALL` lần lượt là 0,00049448 (rỗng), 0,02898437 (sin), 0,00547951 (nhiễu), 0,00117499 (xung). Các phép tối ưu graph và kernel INT8 có thể làm đổi kết quả lượng tử hóa dù tensor đầu vào giống hệt. Chưa có đủ log để xác nhận cấu hình kernel cụ thể trên Linux. Dung sai xác suất của bài kiểm tích hợp ngoại tuyến chọn 0,04 (4 điểm phần trăm), bao phủ mức lệch lớn nhất 0,02898437 đã đo và phần dư cho khác biệt kernel. Đây là dung sai kiểm thử trên bốn mẫu nhân tạo.
- Rà thêm quy tắc nâng kiểu scalar của NumPy 1.x/2.x. Trên NumPy 1.26.4, đổi sang chế độ promotion `weak` mô phỏng NumPy 2 làm mẫu nhiễu lệch tensor tối đa 3,5762787e-7 và xác suất 0,00249183. Đặt rõ kiểu float64 cho phép tính mẫu số chuẩn hóa, làm tròn về float32 trước khi chia audio. Sau sửa, cả chế độ `legacy` và `weak` cho sai khác tối đa 0 trên bốn tensor và xác suất Windows với ORT mặc định. Giữ dung sai đặc trưng 1e-5.
- Chạy lại toàn bộ `reference/` trên Windows, 68 passed khi có model, 67 passed và 1 skipped khi tạm chuyển file ONNX khỏi đường dẫn mặc định. Đã thử tải thật từ upstream, kiểm lại file đã tải và xác nhận download sai SHA-256 bị từ chối. Cần CI Linux chạy lại trên bản sửa để xác nhận.

### Phương pháp

- Nguồn và giấy phép tại [docs/data.md](data.md#dữ-liệu-đánh-giá-hết-lượt-nói-tiếng-việt-v12). Pipecat v3.1-test: 191 mẫu Việt TTS có nhãn `endpoint_bool`, chia SHA-256 UUID. FLEURS: 90 câu đọc người thật, tạo cặp nguyên câu/cắt giữa câu, nhãn tự động, dev/test chính thức tách người nói. Tập FLEURS là bài thử mô phỏng độc lập, với cặp cùng câu bootstrap cùng nhóm. Không có nhãn EOT thủ công tiếng Việt trong lượt này.
- Điểm phân loại clip trực tiếp: chạy Smart Turn một lần tại cuối audio gốc, complete là lớp dương. Đo accuracy, precision, recall, F1, tỷ lệ cắt lời dự kiến = FP/(FP+TN), bỏ sót = FN/(TP+FN). Ngưỡng upstream 0,5 và ngưỡng tối ưu dev Pipecat. Chỉ số này không có timestamp quyết định.
- Phép đo mô phỏng sau VAD: chạy Silero gốc 16 kHz tuần tự frame 32 ms, state/context đúng spec. Cần ít nhất 3 frame liên tiếp p≥0,50 để xác nhận từng clip có speech. Sau cuối clip (làm tròn lên biên frame, thêm tối đa 31,94 ms), nối zero 1.600 ms cho clip complete hoặc khoảng nghỉ giả định 320/480/640/800/960/1.280 ms cho clip incomplete (chọn theo hash ID, dừng ngay trước mốc giả định nói tiếp). Chỉ xét quyết định từ mốc cuối clip, giữ lịch sử Silero và toàn bộ audio đến thời điểm quyết định. Smart Turn được gọi khi có ít nhất 10 frame p<0,35 liên tiếp, gọi lại mỗi 160 ms trong khoảng lặng. Các baseline chỉ kiểm liên tục p<0,35 đủ 160/320/480/640/800/960/1.280 ms, cùng bộ đếm và quan sát. Không dùng fallback ngoài thời hạn 1.600 ms.
- TP nếu complete được kết thúc trong 1.600 ms, FP nếu incomplete bị kết thúc trước khi giả định nói tiếp, FN nếu complete chưa kết thúc khi hết thời hạn. Cắt lời sai = FP/(FP+TN); chờ quá lâu = tỷ lệ complete chưa có quyết định ở mốc 800 ms (kể cả FN). Delay p50/p95 chỉ tính trên TP, mốc từ cuối clip đã làm tròn frame (không phải mốc người nói nhường lượt gán nhãn thủ công), chưa cộng thời gian inference, capture hay callback. Các khoảng zero được thêm giống nhau giữa các phương pháp. Chưa đo khoảng nghỉ thực giữa clip incomplete và âm thanh tiếp theo, cũng chưa chấm quyết định sớm bên trong clip. Kết quả delay/cắt lời là proxy có kiểm soát, phụ thuộc phân phối khoảng nghỉ giả định.
- Chọn ngưỡng Smart Turn trên dev gộp hai nguồn theo F1 cao nhất trong 0,1–0,9 bước 0,1, hòa thì ưu tiên ít cắt lời sai và ngưỡng cao. Chọn ngưỡng phân loại clip trực tiếp trên dev Pipecat theo cùng quy tắc. Baseline chọn trên dev gộp theo F1 rồi ít cắt lời rồi thời lượng ngắn hơn; công bố toàn bộ lưới. Báo trên test riêng. Bootstrap percentile 95% với 2.000 lần, seed 20261220, cụm UUID Pipecat/câu gốc FLEURS, lấy mẫu lại có hoàn lại. Khoảng tin cậy phản ánh biến thiên giữa các clip/câu trong mẫu, chưa phản ánh biến thiên giữa giọng TTS hoặc người nói.

### Kết quả đo thực tế ngày 20/12/2026

Dev 116 mẫu (56 Pipecat, 60 FLEURS), test 255 mẫu (135 Pipecat, 120 FLEURS), tách theo phương pháp trên. Dev khóa Smart Turn sau VAD p>0,50 (F1 82,76%), phân loại trực tiếp p>0,40 (F1 dev Pipecat 77,19%), baseline chọn 1.280 ms (F1 dev gộp 93,75%). Bộ đếm Silero nhận ra speech ít nhất một lần trên toàn bộ 255 mẫu test. Các cấu hình 0,50 mặc định và các độ dài khoảng lặng đã định trước cũng được báo để đối chiếu.

**Phân loại clip tại EOF.** Mọi số trong bảng là % với CI bootstrap 95% trong ngoặc vuông. TTS có nhãn upstream, giọng đọc FLEURS có nhãn tạo tự động.

| Nguồn / ngưỡng | Accuracy | Precision | Recall | F1 | Cắt lời sai dự kiến |
|---|---:|---:|---:|---:|---:|
| Pipecat TTS 0,40 (dev) | 80,74 [74,07–86,67] | 81,69 [72,05–90,41] | 81,69 [72,00–90,14] | 81,69 [74,12–88,05] | 20,31 [11,11–30,67] |
| Pipecat TTS 0,50 (upstream) | 82,96 [76,30–88,89] | 87,50 [78,79–95,31] | 78,87 [69,01–88,00] | 82,96 [75,59–89,33] | 12,50 [5,08–21,43] |
| FLEURS 0,40 (dev) | 60,83 [54,17–66,67] | 56,57 [52,58–60,87] | 93,33 [86,67–98,33] | 70,44 [66,23–74,33] | 71,67 [60,00–83,33] |
| FLEURS 0,50 (upstream) | 58,33 [52,50–64,17] | 55,21 [51,49–59,34] | 88,33 [80,00–95,00] | 67,95 [63,51–71,95] | 71,67 [60,00–83,33] |

Tác giả báo accuracy 79,38%, F1 78,6% trên 1.004 mẫu Việt trong benchmark v3.2 CPU. Lượt này dùng mẫu con 135 clip test từ revision v3.1. Ngưỡng dev 0,40 đạt F1 81,69% với 13 FP/64 incomplete và 13 FN/71 complete. [Benchmark gốc](https://huggingface.co/pipecat-ai/smart-turn-v3/blob/main/benchmarks/smart-turn-v3.2-cpu.md).

**Mô phỏng sau Silero VAD, test gộp 255 mẫu.** Accuracy, precision, recall, F1, cắt lời và chờ >800 ms theo % [CI 95%], delay p50/p95 theo ms.

| Phương pháp | Accuracy | Precision | Recall | F1 | Cắt lời sai | Chờ >800 ms | Delay p50/p95 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Smart Turn 0,50 | 68,63 [64,17–73,18] | 62,32 [57,67–66,83] | 98,47 [96,12–100,00] | 76,33 [72,50–79,87] | 62,90 [54,40–71,20] | 3,82 [0,83–7,30] | 128/640 |
| VAD 160 ms | 51,37 [46,95–55,69] | 51,37 [46,95–55,69] | 100,00 [100,00–100,00] | 67,88 [63,90–71,54] | 100,00 [100,00–100,00] | 0,00 [0,00–0,00] | 0/128 |
| VAD 320 ms | 52,94 [48,41–57,36] | 52,19 [47,77–56,59] | 100,00 [100,00–100,00] | 68,59 [64,66–72,28] | 96,77 [93,33–99,24] | 0,00 [0,00–0,00] | 128/288 |
| VAD 480 ms | 60,00 [55,10–64,64] | 56,22 [51,29–60,78] | 100,00 [100,00–100,00] | 71,98 [67,81–75,60] | 82,26 [75,78–88,64] | 0,00 [0,00–0,00] | 288/448 |
| VAD 640 ms | 67,45 [62,40–72,18] | 61,21 [56,02–66,06] | 100,00 [100,00–100,00] | 75,94 [71,81–79,56] | 66,94 [58,77–75,00] | 0,00 [0,00–0,00] | 448/608 |
| VAD 800 ms | 74,51 [69,60–79,07] | 66,84 [61,34–72,06] | 100,00 [100,00–100,00] | 80,12 [76,04–83,76] | 52,42 [43,94–61,54] | 0,00 [0,00–0,00] | 608/768 |
| VAD 960 ms | 80,00 [75,28–84,55] | 71,98 [66,49–77,47] | 100,00 [100,00–100,00] | 83,71 [79,87–87,31] | 41,13 [32,31–50,00] | 32,82 [25,18–41,27] | 768/928 |
| VAD 1280 ms (dev) | 89,41 [85,61–92,77] | 82,91 [77,44–87,88] | 100,00 [100,00–100,00] | 90,66 [87,29–93,55] | 21,77 [14,96–29,37] | 59,54 [51,09–68,00] | 1088/1248 |

**Kết quả theo nguồn** với Smart Turn và hai baseline đối chiếu 800/1.280 ms. Đầy đủ mọi độ dài và CI theo từng nguồn, cả delay, TP/FP/FN/TN, điểm từng mẫu nằm trong `data/smart-turn/results.json`.

| Nguồn / phương pháp | Accuracy | Precision | Recall | F1 | Cắt lời sai | Chờ >800 ms | Delay p50/p95 |
|---|---:|---:|---:|---:|---:|---:|---:|
| Pipecat TTS Smart Turn | 80,74 [74,07–87,41] | 73,20 [64,04–81,72] | 100,00 [100,00–100,00] | 84,52 [78,08–89,94] | 40,62 [29,23–52,54] | 2,82 [0,00–7,15] | 192/768 |
| Pipecat TTS VAD 800 ms | 78,52 [71,85–85,19] | 71,00 [62,50–79,80] | 100,00 [100,00–100,00] | 83,04 [76,92–88,76] | 45,31 [32,76–56,92] | 0,00 [0,00–0,00] | 672/768 |
| Pipecat TTS VAD 1280 ms | 92,59 [88,15–96,30] | 87,65 [80,00–94,32] | 100,00 [100,00–100,00] | 93,42 [88,89–97,08] | 15,62 [7,27–24,62] | 100,00 [100,00–100,00] | 1152/1248 |
| FLEURS Smart Turn | 55,00 [50,00–60,00] | 52,73 [50,00–55,77] | 96,67 [91,67–100,00] | 68,24 [65,09–71,43] | 86,67 [76,67–95,00] | 5,00 [0,00–11,67] | 0/293 |
| FLEURS VAD 800 ms | 70,00 [64,17–76,67] | 62,50 [58,25–68,18] | 100,00 [100,00–100,00] | 76,92 [73,62–81,08] | 60,00 [46,67–71,67] | 0,00 [0,00–0,00] | 0/736 |
| FLEURS VAD 1280 ms | 85,83 [80,00–91,67] | 77,92 [71,43–85,71] | 100,00 [100,00–100,00] | 87,59 [83,33–92,31] | 28,33 [16,67–40,00] | 11,67 [3,33–20,00] | 256/1216 |

Smart Turn gộp TP/FP/FN/TN = 129/78/2/46. Baseline VAD 800 ms = 131/65/0/59, 1.280 ms = 131/27/0/97. Cả hai tập con có nhãn tổng hợp. CI bằng 0 hoặc 100% ở một số ô phản ánh kết quả bootstrap mẫu hiện tại. Delay bằng 0 xuất hiện khi Silero đã tích lũy đủ khoảng lặng trước mốc cuối clip (nhất là FLEURS). CI p95 theo từng nguồn và toàn tập xem JSON.

**Thời gian suy luận thực tế.** Windows x64, AMD Ryzen 5 5600H, Python 3.12.10, NumPy 1.26.4, ORT 1.32.0 CPUExecutionProvider, sequential, intra/inter-op 1, warmup một lần. 2.975 lần gọi gồm cả điểm clip gốc và các lần chấm khoảng lặng dev/test. Dùng `perf_counter` cho wall time và `process_time` cho CPU time (độ phân giải CPU time Windows khoảng 15,625 ms ở lượt đo này). Số đo Smart Turn gồm các bước trong bảng, loại thời gian giải mã audio, Silero và tải model.

| Thành phần | p50 (ms) | p95 (ms) |
|---|---:|---:|
| Tính log-mel (wall) | 12,02 | 14,10 |
| ONNX (wall) | 118,14 | 125,73 |
| Log-mel + ONNX (CPU) | 125,00 | 140,62 |
| ONNX (CPU) | 125,00 | 125,00 |

### Quyết định cho v1.2

**Chưa đưa Smart Turn v3.2 CPU vào sản phẩm v1.2 và chưa có cơ sở để fine-tune ngay.** Trên TTS, Smart Turn sau VAD đạt F1 84,52%, giảm median quyết định từ 672 xuống 192 ms so baseline 800 ms, nhưng vẫn cắt sai 40,62% clip incomplete. Trên giọng đọc thật FLEURS, F1 68,24% và cắt sai 86,67%, so VAD 800 ms F1 76,92% và cắt sai 60,00%. Gộp hai nguồn, Smart Turn đạt F1 76,33% (CI 72,50–79,87%), cắt sai 62,90% và chờ quá 800 ms 3,82%. Baseline 800 ms đạt F1 80,12%, cắt sai 52,42% và chờ quá 800 ms 0% trong mô phỏng. Khoảng tin cậy F1 có giao nhau, cần thêm bằng chứng trên hội thoại thật. VAD 1.280 ms giảm cắt sai xuống 21,77% với 59,54% lượt complete chờ >800 ms, chưa đạt mục tiêu độ trễ dù tối đa hóa F1 trên dev. Smart Turn thêm khoảng 125 ms CPU/lần gọi trên PC.

Giới hạn quyết định: 191 clip Pipecat là TTS với nhãn tổng hợp, 90 câu FLEURS là giọng đọc thật với nhãn hoàn chỉnh/cắt giữa câu được tạo tự động. Khoảng lặng là zero nối thêm, thời điểm giả định nói tiếp được chọn theo hash và chưa có âm thanh hội thoại tiếp nối. Các tỷ lệ cắt lời, chờ quá lâu và độ trễ chỉ có ý nghĩa trong mô phỏng này.

Ưu tiên lấy hội thoại tiếng Việt tự nhiên từ điện thoại (có thể dùng nguồn DataHive bổ sung) và gán nhãn thủ công mốc nhường lượt, ngập ngừng, khoảng nghỉ nội lượt, backchannel và lời nói tiếp. Tách người nói, chọn ngưỡng trên dev, chốt giới hạn cắt lời/chờ trước khi chấm test. Thử Smart Turn ngưỡng cao hơn hoặc có thời hạn fallback trên dev mới, đối chiếu baseline 800 ms và 1.280 ms. Nếu vẫn cắt lời nhiều trên tiếng Việt thật, đánh giá fine-tuning với dữ liệu nhãn thủ công đủ lớn. Chưa đo latency callback, CPU/RAM/pin trên thiết bị, chưa kiểm chứng ONNX Mobile và chưa có test hội thoại tiếng Việt thật gán nhãn độc lập.

Tái lập bằng `python reference/fetch_smart_turn.py`, `python -m pytest reference/test_smart_turn.py -q -rs`, `python reference/evaluate_smart_turn.py` từ root. Kết quả thô nằm tại `data/smart-turn/results.json` (Git bỏ qua). Model chỉ được tải vào `data/smart-turn/`. Thư mục `models/smart-turn/` chứa giấy phép và README. Có thể tải riêng model bằng `python reference/fetch_smart_turn.py --model-only`. Không cần cài package mới.
