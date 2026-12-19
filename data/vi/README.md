# Bộ dữ liệu đánh giá VAD tiếng Việt

**Tình trạng:** Chưa có dữ liệu thu âm thực tế và chưa đo các chỉ số VAD trên tiếng Việt.

## Thu âm bằng điện thoại

- Xin sự đồng ý của người nói trước khi thu, tránh thu giọng người qua đường hoặc khách khác khi chưa được đồng ý. Lưu file cục bộ và đặt tên bằng mã mẫu, không dùng tên thật. Thư mục `data/` đã có `.gitignore` cho cả audio, nhãn và dữ liệu liên quan.
- Thu ở ít nhất ba môi trường gồm phòng yên tĩnh, quán cà phê có tiếng nền và đường phố có tiếng xe cộ. Mỗi môi trường nên có cả đoạn nói và đoạn chỉ có tiếng nền.
- Mời người nói giọng Bắc, Trung, Nam, có độ tuổi và âm vực khác nhau. Thử nói nhỏ, nói bình thường, nói nhanh, ngập ngừng và ngắt câu tự nhiên.
- Đặt điện thoại ở khoảng cách sử dụng thực tế, thay đổi khoảng cách qua các mẫu. Ghi vài giây tiếng nền trước và sau khi nói. Giữ nguyên tiếng nền, tránh cắt khoảng lặng hoặc dùng bộ lọc khử nhiễu trong khâu chuẩn bị dữ liệu.
- Đọc câu có nhiều âm đầu vô thanh như **s, x, th, ph, kh**. Chẳng hạn “Sáng sớm, xe xanh chạy qua phố”, “Thảo pha trà, Khánh khẽ thở”. Đọc thêm câu kết thúc bằng âm cuối ngắn **p, t, c, ch**, chẳng hạn “Em đi học”, “Cất sách”, “Đẹp”, “Hết”. Các âm đầu nhẹ và âm cuối ngắn dễ bị cắt nên cần có cả mẫu nói tự nhiên và mẫu nói từng từ.
- Ghi thêm tiếng nền không có giọng nói để đo báo nhầm, ví dụ tiếng quạt, tiếng gõ bàn, tiếng ly chạm hoặc tiếng xe. Ghi chú môi trường và vùng giọng bằng mã mẫu để có thể đánh giá từng nhóm.

## Chuyển về WAV 16 kHz mono PCM16

Chép bản ghi từ điện thoại vào máy tính. Dùng FFmpeg cài trên máy và chạy lệnh sau từ thư mục gốc của repo.

```sh
ffmpeg -i "ban_thu.m4a" -vn -ac 1 -ar 16000 -c:a pcm_s16le "data/vi/vi_001.wav"
```

Trong Audacity cũng có thể nhập file, trộn các kênh stereo về mono, resample track về 16.000 Hz rồi xuất WAV (Microsoft) signed 16-bit PCM, mono, 16.000 Hz. Gán nhãn trên file WAV đã chuyển đổi để khớp dòng thời gian đầu vào VAD.

## Gán nhãn bằng Audacity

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

## Chạy đánh giá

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
