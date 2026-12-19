# Đánh giá VAD tiếng Việt trong điều kiện điện thoại mô phỏng

Giọng đọc FLEURS tiếng Việt đã được đánh giá bằng nhãn RMS và các điều kiện tổng hợp. Bộ thu hội thoại tiếng Việt bằng điện thoại có nhãn thời gian do người nghe gán vẫn còn thiếu.

## Nguồn và cách tái lập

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

## Kết quả test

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

## 20 file dev để gán nhãn tay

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

## Nguồn đã sàng lọc

- VietSpeech có thẻ Apache 2.0 và nội dung tiếng Việt thu từ nguồn xã hội. API báo gated `auto` ở revision `0f18688afa9b64ea515d3fdaad850999b86a0f52`. Muốn dùng cần đăng nhập và chấp nhận điều kiện truy cập. [VietSpeech](https://huggingface.co/datasets/NhutP/VietSpeech)
- DNU-ViSpeech dùng CC BY-NC 4.0 cho dữ liệu DNU và CC BY-NC-SA 4.0 cho phần VIVOS. Cần quyền thương mại riêng của chủ dữ liệu. [DNU-ViSpeech](https://huggingface.co/datasets/TrangLe2108/DNU-ViSpeech)
- LSVSC có đối chiếu Bắc/Trung/Nam trong bài báo và bản mirror không gated gắn CC BY 4.0. Shard test đầu 392.074.780 byte ở revision `269de0604fd94765648cbfcaed4341ef65a31e50`. Chưa xác minh được giấy phép thương mại của audio gốc từ tác giả, và venv hiện không có trình đọc Parquet. [Bài báo LSVSC](https://www.mdpi.com/2079-9292/13/5/977) · [Mirror](https://huggingface.co/datasets/doof-ferb/LSVSC)
- SpeechDataAI mô tả hội thoại tự phát, có vùng, thiết bị và transcript canh thời gian. Kho chỉ có card, cần liên hệ nhà cung cấp lấy mẫu và điều khoản sử dụng. [Vietnamese Conversational Speech](https://huggingface.co/datasets/SpeechDataAI/vietnamese-conversational-speech)
- AVA-Speech có nhãn hoạt động giọng nói dày do người gán. Nhãn Google là CC BY 4.0, còn video YouTube cần xác minh quyền từng bản. [AVA Speech](https://sites.research.google/gr/ava/download/)
- Wikimedia Commons có *Cafe ambiance* của Marble Toast (CC0), *Ventilador* của Armartinell (CC BY-SA 4.0), *Modelm* của Cpuwhiz13 (public domain), *Piano and beat* của Wiki Learning Tec de Monterrey (CC BY-SA 4.0). Tải trực tiếp trả HTTP 403 qua `urllib` sau hai lần thử mỗi file. Thử lại `Modelm` với User-Agent riêng nhận HTTP 429. Căng tin DEMAND thay thế cho cảnh có tiếng trò chuyện. [Cafe ambiance](https://commons.wikimedia.org/wiki/File:Cafe_ambiance.ogg) · [Ventilador](https://commons.wikimedia.org/wiki/File:Ventilador.ogg) · [Modelm](https://commons.wikimedia.org/wiki/File:Modelm.ogg) · [Piano and beat](https://commons.wikimedia.org/wiki/File:Piano_and_beat.ogg)
