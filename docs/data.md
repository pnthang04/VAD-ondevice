# Dữ liệu VAD tiếng Việt

## Bộ dữ liệu đánh giá VAD tiếng Việt

**Tình trạng:** Đã đo các chỉ số VAD trên giọng đọc tiếng Việt từ FLEURS với nhãn RMS tổng hợp, nhiễu ESC-10 và các điều kiện điện thoại mô phỏng bổ sung DEMAND, RIR-Bench-Hard. Chưa có bộ thu hội thoại tiếng Việt bằng điện thoại với nhãn nghe thủ công, chưa đánh giá riêng ba vùng giọng và chưa đo hiệu năng trên thiết bị thật. Xem [kết quả đánh giá](evaluation.md).

### Thu âm bằng điện thoại

- Xin sự đồng ý của người nói trước khi thu, tránh thu giọng người qua đường hoặc khách khác khi chưa được đồng ý. Lưu file cục bộ và đặt tên bằng mã mẫu, không dùng tên thật. Thư mục `data/` đã có `.gitignore` cho cả audio, nhãn và dữ liệu liên quan.
- Thu ở ít nhất ba môi trường gồm phòng yên tĩnh, quán cà phê có tiếng nền và đường phố có tiếng xe cộ. Mỗi môi trường nên có cả đoạn nói và đoạn chỉ có tiếng nền.
- Mời người nói giọng Bắc, Trung, Nam, có độ tuổi và âm vực khác nhau. Thử nói nhỏ, nói bình thường, nói nhanh, ngập ngừng và ngắt câu tự nhiên.
- Đặt điện thoại ở khoảng cách sử dụng thực tế, thay đổi khoảng cách qua các mẫu. Ghi vài giây tiếng nền trước và sau khi nói. Giữ nguyên tiếng nền, tránh cắt khoảng lặng hoặc dùng bộ lọc khử nhiễu trong khâu chuẩn bị dữ liệu.
- Đọc câu có nhiều âm đầu vô thanh như **s, x, th, ph, kh**. Chẳng hạn “Sáng sớm, xe xanh chạy qua phố”, “Thảo pha trà, Khánh khẽ thở”. Đọc thêm câu kết thúc bằng âm cuối ngắn **p, t, c, ch**, chẳng hạn “Em đi học”, “Cất sách”, “Đẹp”, “Hết”. Các âm đầu nhẹ và âm cuối ngắn dễ bị cắt nên cần có cả mẫu nói tự nhiên và mẫu nói từng từ.
- Ghi thêm tiếng nền không có giọng nói để đo báo nhầm, ví dụ tiếng quạt, tiếng gõ bàn, tiếng ly chạm hoặc tiếng xe. Ghi chú môi trường và vùng giọng bằng mã mẫu để có thể đánh giá từng nhóm.

### Chuyển về WAV 16 kHz mono PCM16

Chép bản ghi từ điện thoại vào máy tính. Dùng FFmpeg cài trên máy và chạy lệnh sau từ thư mục gốc của repo.

```sh
ffmpeg -i "ban_thu.m4a" -vn -ac 1 -ar 16000 -c:a pcm_s16le "data/vi/vi_001.wav"
```

Trong Audacity cũng có thể nhập file, trộn các kênh stereo về mono, resample track về 16.000 Hz rồi xuất WAV (Microsoft) signed 16-bit PCM, mono, 16.000 Hz. Gán nhãn trên file WAV đã chuyển đổi để khớp dòng thời gian đầu vào VAD.

### Gán nhãn bằng Audacity

1. Mở WAV, nghe và quan sát dạng sóng hoặc spectrogram, phóng to các điểm bắt đầu và kết thúc câu.
2. Chọn vùng có giọng nói, bao gồm cả phụ âm đầu nhẹ và âm cuối ngắn. Dùng `Ctrl+B` (Windows) để tạo nhãn vùng. Gán nhãn riêng cho các đoạn nói có khoảng lặng rõ ràng ở giữa.
3. Chỉ đánh dấu vùng có giọng người nghe được, kể cả giọng nền nghe rõ vì VAD phát hiện hoạt động giọng nói nói chung. Tiếng xe, tiếng nhạc không có lời và tiếng động phi giọng nói được tính là nền. Với bản ghi chỉ có nền, tạo file TXT rỗng.
4. Xuất nhãn qua chức năng Export Labels của Audacity, đặt tên cùng phần tên với WAV. Mỗi dòng có thời gian bắt đầu và kết thúc tính bằng giây, cách nhau bằng ký tự tab; có thể giữ cột nhãn thứ ba của Audacity (công cụ bỏ qua nội dung cột này).

Ví dụ định dạng nhãn minh họa (thời gian giả định):

```text
0.550	1.800
2.300	3.125
```

Lưu cặp `vi_001.wav` và `vi_001.txt` trong cùng thư mục `data/vi/`. Kiểm tra bằng cách nghe lại từng vùng, tránh nhãn trùng hay vượt quá thời lượng file. Nếu có nhãn chồng lấn hoặc liền nhau, công cụ hợp nhất thành một vùng. Nên có người thứ hai kiểm tra lại một phần mẫu khó.

### Chạy đánh giá

Từ thư mục gốc repo, với Python và các thư viện trong `reference/requirements.txt` đã cài đặt:

```sh
python reference/evaluate.py data/vi
python reference/evaluate.py data/vi --start-thresholds 0.4 0.5 0.6 --end-thresholds 0.25 0.35 0.45 --min-silence-ms 160 320 480
```

Công cụ chạy Silero một lần trên mỗi file, đặt lại state/context và dùng lại các xác suất khi quét tổ hợp ngưỡng hợp lệ (`end <= start`). Min speech giữ ở 3 frame (96 ms), min silence làm tròn lên số frame nguyên 32 ms và bảng in thời lượng thực tế. Frame cuối thiếu mẫu được đệm 0 theo Python reference.

Các chỉ số được gộp trên tất cả frame của các file. Frame được gán nhãn speech nếu trung điểm của phần audio thực của frame nằm trong vùng nhãn. Dự đoán của frame là trạng thái hysteresis ngay sau khi xử lý frame đó.

- Precision = TP/(TP+FP), recall = TP/(TP+FN), F1 = 2TP/(2TP+FP+FN).
- Tỉ lệ báo nhầm (FAR) = FP/(FP+TN), tỉ lệ bỏ sót (Miss) = FN/(FN+TP). Các tỉ lệ trong bảng nằm trong khoảng 0–1; `N/A` nghĩa là mẫu số bằng 0.
- Delay(ms) là độ trễ trung bình tính từ thời điểm bắt đầu vùng nhãn đến quyết định speech đầu tiên có hiệu lực trong vùng. Quyết định có hiệu lực cuối frame, kể cả frame cuối được đệm tại EOF; nếu đã ở trạng thái speech tại đầu vùng, độ trễ bằng 0. Vùng không được phát hiện trước lúc kết thúc không góp vào trung bình. Cột Detected/All cho biết số vùng phát hiện được trên tổng số vùng, để dễ nhận biết cấu hình bỏ sót nhiều vùng.
- Khi tinh chỉnh ngưỡng, nên dành riêng người nói và bản ghi để kiểm tra cuối cùng, tránh dùng cùng dữ liệu để chọn ngưỡng và báo cáo chất lượng.

## Dữ liệu công khai dùng để đánh giá VAD tiếng Việt

Audio, nhãn và manifest lưu cục bộ trong `data/public/`, được Git bỏ qua.

### Nguồn tiếng nói

- **Google Research / FLEURS contributors, FLEURS, Vietnamese (Vietnam) (`vi_vn`)**, giấy phép [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Xem [dataset card](https://huggingface.co/datasets/google/fleurs) và [bài báo FLEURS](https://arxiv.org/abs/2205.12446).
- Hai tệp gốc được tải trực tiếp từ revision `70bb2e84b976b7e960aa89f1c648e09c59f894dd`, không cần tài khoản.
  - [dev.tar.gz](https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/vi_vn/audio/dev.tar.gz) (214.500.592 byte).
  - [test.tar.gz](https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/vi_vn/audio/test.tar.gz) (544.139.865 byte).
- Dùng phân hoạch chính thức dev/test, được bài báo mô tả là tách người nói. ID người nói cá nhân không có trong audio/tên tệp, vì vậy không thể kiểm tra độc lập danh tính hoặc số người nói trong mẫu rút ra.
- Trích ngẫu nhiên một số câu đọc, cắt khoảng lặng đầu/cuối theo RMS, chuẩn hóa RMS, ghép khoảng lặng và trộn nhiễu.

### Nguồn nhiễu

- **Karol J. Piczak, ESC: Dataset for Environmental Sound Classification (2015)**, chỉ dùng tập con ESC-10, giấy phép [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). Xem [repo chính thức](https://github.com/karolpiczak/ESC-50), [giấy phép và attribution từng clip](https://github.com/karolpiczak/ESC-50/blob/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/LICENSE), [bài báo](https://doi.org/10.1145/2733373.2806390).
- Revision `33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6`. Tải [metadata](https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/meta/esc50.csv), [LICENSE](https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/LICENSE) và 16 clip WAV từ URL `https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/audio/<filename>`.
- Chọn hai nguồn Freesound khác nhau cho mỗi nhóm mưa, sóng biển, trực thăng, lửa nổ lách tách trong mỗi fold. Dev dùng fold 1, test dùng fold 2. Các fold được ESC-50 thiết kế để tách nguồn âm thanh gốc, và chỉ chọn hàng có `esc10=True`. Attribution đầy đủ lưu trong `noise/LICENSE`.
- Resample về 16 kHz, chuẩn hóa RMS, nối ngẫu nhiên có crossfade và trộn với tiếng nói theo các mức SNR.

### Nguồn bổ sung cho điều kiện điện thoại mô phỏng

- **Joachim Thiemann, Nobutaka Ito và Emmanuel Vincent, DEMAND**, DOI `10.5281/zenodo.1227121`. PDF gốc ghi giấy phép [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) cho audio, metadata Zenodo ghi [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Ghi công các tác giả và giữ điều kiện ShareAlike của tài liệu gốc nếu phân phối bản phái sinh. Xem [record cố định](https://zenodo.org/records/1227121) và [PDF DEMAND](https://zenodo.org/records/1227121/files/DEMAND.pdf).
  - Tải công khai ba ZIP 16 kHz gồm [OOFFICE](https://zenodo.org/records/1227121/files/OOFFICE_16k.zip), [STRAFFIC](https://zenodo.org/records/1227121/files/STRAFFIC_16k.zip) và [PCAFETER](https://zenodo.org/records/1227121/files/PCAFETER_16k.zip), tổng 314.999.376 byte. Đã đối chiếu MD5 do Zenodo công bố rồi ghi SHA-256 tại `reference/phone_eval.py`.
  - Chỉ dùng `ch01.wav` của mỗi cảnh trong test, chia cửa sổ 15 giây hoặc trộn với giọng đọc ở 5 dB SNR. Cả ba cảnh có thể chứa giọng người, đặc biệt căng tin có tiếng trò chuyện. Chưa có nhãn nghe để phân loại đúng/sai từng lần VAD kích hoạt.
- **Mandip Goswami, RIR-Bench-Hard**, giấy phép [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), truy cập công khai. Xem [dataset card tại revision cố định](https://huggingface.co/datasets/mandipgoswami/RIR-Bench-Hard/tree/3475d43a384a4325309d701cc95743b81479de36).
  - Tải hai WAV mô phỏng có đuôi vang dài tại revision `3475d43a384a4325309d701cc95743b81479de36`, gồm [long_t60_0000.wav](https://huggingface.co/datasets/mandipgoswami/RIR-Bench-Hard/resolve/3475d43a384a4325309d701cc95743b81479de36/data/rirs/long_t60/long_t60_0000.wav) và [long_t60_0001.wav](https://huggingface.co/datasets/mandipgoswami/RIR-Bench-Hard/resolve/3475d43a384a4325309d701cc95743b81479de36/data/rirs/long_t60/long_t60_0001.wav), tổng 95.224 byte. Script kiểm tra SHA-256 LFS, resample về 16 kHz và chuẩn hóa L2 về 0,5 trước khi chập. Hai RIR chỉ dùng trong test.

`reference/phone_eval.py` tải các tệp trên từ URL cố định, kiểm tra kích thước và SHA-256, đọc kênh DEMAND trực tiếp trong ZIP. Cách tái lập, kết quả, danh sách 20 WAV dev để gán nhãn thủ công và các nguồn đã sàng lọc xem trong [đánh giá điều kiện điện thoại mô phỏng](evaluation.md#đánh-giá-vad-tiếng-việt-trong-điều-kiện-điện-thoại-mô-phỏng).

### Tải lại và tạo bộ đo

Chạy ở thư mục gốc repo với Python 3.12 và các thư viện có sẵn trong `reference/requirements.txt`. Nếu cần cài thư viện, dùng môi trường ảo cục bộ.

```powershell
python -m venv data/.venv
data/.venv/Scripts/python.exe -m pip install -r reference/requirements.txt
data/.venv/Scripts/python.exe reference/fetch_data.py
data/.venv/Scripts/python.exe reference/build_eval_set.py
data/.venv/Scripts/python.exe reference/tune_eval.py
```

Nếu đã có các thư viện cần thiết, có thể chạy ba script trực tiếp với `python`. Script tải file cố định theo revision, kiểm tra SHA-256 của hai archive FLEURS, giới hạn kích thước từng file (tổng tối đa theo danh sách khoảng 777 MB), dùng HTTP công khai và không chạy mã của dataset. Script xử lý WAV trong archive tại chỗ, không bung toàn bộ archive ra đĩa.

- `fleurs/`: archive tiếng nói gốc.
- `noise/`: metadata, giấy phép và các clip nhiễu của từng split.
- `eval/<dev|test>/<clean|20db|10db|5db|0db>/`: WAV PCM16 mono 16 kHz và nhãn Audacity TXT.
- `eval/manifest.json`: seed, tên câu gốc, clip nhiễu, số mẫu và vùng nhãn.
- `eval/results.json`: lưới tham số dev và kết quả đánh giá.

Xem [báo cáo đánh giá](evaluation.md) để biết cách gán nhãn tổng hợp, kết quả và hạn chế.
