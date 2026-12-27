# Dữ liệu VAD tiếng Việt

## Dữ liệu có mốc thời gian được người gán hoặc kiểm tra (20/12/2026)

Đã tải 42 bản ghi công khai và nhãn tương ứng vào `data/human_vad/`, tổng **257.765.331 byte** (257,77 MB), trong giới hạn tải thêm 2 GB. Bốn nguồn dưới đây có giấy phép công bố, tải được không đăng nhập/token và không phải chấp nhận biểu mẫu truy cập. Audio có sẵn trên Hugging Face. Chỉ dùng cục bộ để đánh giá, không tải trực tiếp từ YouTube hay chạy mã của dataset.

| Bộ và thư mục | Phạm vi lấy | Giấy phép công bố và nguồn nhãn |
|---|---|---|
| ViYT-Diar — `viyt/` | 20/100 bản test tiếng Việt, hàng 0, 5, …, 95. 62.175.881 byte | Apache 2.0 theo card do tác giả phát hành. Bài báo MAPR 2025 mục III-B.2 và card xác nhận gán từ đầu bằng Label Studio, gộp khoảng lặng dưới 250 ms. Hội thoại, vlog, podcast và phỏng vấn được tác giả trích từ video công khai. Chưa xác minh quyền riêng của từng video gốc. [Card](https://huggingface.co/datasets/tuanduy1612/ViYT-Diar) · [Bài báo](https://nqkhanh2002.github.io/files/2025002426.pdf) |
| Indic DiarBench — `indic/` | 12 bản test, hàng 0, 5, 10 của Assamese, Bengali, Hindi, Tamil, đều near-field, 7 nguồn ghi khác nhau. 67.143.525 byte | CC BY 4.0. Bắt đầu bằng ASR, chuyên viên sửa văn bản, thời gian và người nói, kiểm tra lại bởi người kiểm chất lượng và chuyên gia bản ngữ. Mục 3.2 bài báo và card xác nhận các mốc có người kiểm. [Card](https://huggingface.co/datasets/sarvamai/indic-diarbench) · [Bài báo](https://arxiv.org/html/2607.23808v1) |
| VoxConverse v0.3 — `vox/` | 8 bản test (aepyx, bvqnu, crylr, dxokr, erslt, fxnwf, gukoa, iabca). 67.914.923 byte | CC BY 4.0, tác giả công bố cho nghiên cứu và ghi quyền video vẫn thuộc chủ gốc. Mục 4.2 bài báo mô tả nhãn tự động audio-visual được người xem và sửa, độ chính xác biên mục tiêu 100 ms, tách pause trên 250 ms, không gán tiếng cười. Oxford hiện ghi audio không còn trên web chính, dùng bản mirror WAV/RTTM v0.3. [Nguồn gốc](https://github.com/joonson/voxconverse) · [Bài báo](https://www.isca-archive.org/interspeech_2020/chung20_interspeech.pdf) · [Mirror](https://huggingface.co/datasets/ggfox00000/dia-voxconverse-test) |
| AMI — `ami/` | ES2004a, IS1009a, hai cuộc họp tiếng Anh, Mix-Headset và 4 file XML đoạn/người nói mỗi cuộc. 60.531.002 byte | CC BY 4.0 theo giấy phép chính thức cập nhật 2017. Nhãn NXT manual v1.6.2 dùng mốc transcriber_start/end do người kiểm và chỉnh từ phân đoạn tự động. Hướng dẫn mục b yêu cầu thêm đệm lặng khoảng 250–500 ms nếu có thể, có thể giữ pause nội câu trong đoạn và bỏ qua đối thoại trước lúc mở họp. Nhãn word-level forced alignment không dùng ở đây. URL WAV chính trả HTTP 503, mirror có WAV và XML gốc. [Giấy phép](https://groups.inf.ed.ac.uk/ami/corpus/license.shtml) · [Hướng dẫn](https://groups.inf.ed.ac.uk/ami/corpus/Guidelines/speech-transcription-manual.v1.1.pdf) · [Mirror](https://huggingface.co/datasets/ggfox00000/dia-AMICorpus-all) |

### Tải lại và kiểm tra

```powershell
data/.venv/Scripts/python.exe -B reference/fetch_human_vad.py
data/.venv/Scripts/python.exe -B reference/evaluate_human_vad.py
data/.venv/Scripts/python.exe -B -m pytest reference -q --basetemp data/pytest-human-vad-all
```

- Revision nguồn được khóa trong `reference/fetch_human_vad.py`, từng đường dẫn/hàng, kích thước và SHA-256 của audio/nhãn trong `reference/human_vad_manifest.json`. VoxConverse và AMI đối chiếu thêm SHA-256 LFS audio do Hugging Face công bố ngay khi tải lần đầu. ViYT-Diar/Indic sử dụng API Dataset Viewer lấy WAV và mốc thời gian từng hàng từ revision đã khóa, kiểm tra không có ô bị cắt, ID và hash đã ghi khi lấy dữ liệu lần đầu. Nếu viewer đổi revision/bytes thì script báo lỗi. Không cần đọc Parquet hay cài dependency.
- Nhãn JSON cục bộ chỉ lưu định danh và mốc thời gian. Indic bỏ các đoạn chỉ chứa thẻ noise, laughter, cry, vocalization (43 đoạn thực tế gồm 29 noise, 12 laughter, 2 vocalization), giữ unintelligible, background_speech và các đoạn có lời kèm tiếng động. Các bộ còn lại giữ nhãn vùng gốc. Đánh giá hợp nhất đoạn mọi người nói, vùng ngoài hợp là non-speech. Tất cả file native mono 16 kHz, PCM16 hoặc IEEE float32.
- `data/.gitignore` đã bỏ qua toàn bộ dữ liệu, nhãn và kết quả. Kết quả đọc tại [Đánh giá VAD](evaluation.md).

### Ứng viên đã kiểm tra thêm

| Nguồn | Loại nhãn và lý do chưa tải |
|---|---|
| [VietSpeech](https://huggingface.co/datasets/NhutP/VietSpeech), [vi-stt-mimi-vsv1100](https://huggingface.co/datasets/NobleX-AI/vi-stt-mimi-vsv1100) | VietSpeech gated. Bản STT phái sinh mô tả timestamp từ forced alignment ở cấp từ, chưa có xác nhận người kiểm biên. |
| [Vietnamese speech web crawl](https://huggingface.co/datasets/Leo-Nguyen/vi-speech-crawl) | Card ghi văn bản không có canh thời gian và chưa đối chiếu audio. |
| [500 giờ hội thoại điện thoại Nexdata](https://github.com/Nexdata-AI/500-Hours-Vietnamese-Conversational-Speech-Data-by-Mobile-Phone) | Có transcript thủ công, ID và giới tính người nói, nhưng chưa xác minh được nhãn biên speech/silence và chỉ giới thiệu giấy phép thương mại qua nhà cung cấp. |
| [guynich/multilingual_librispeech_test_vad](https://huggingface.co/datasets/guynich/multilingual_librispeech_test_vad) | CC BY 4.0, 7 ngôn ngữ châu Âu. Card xác nhận nhãn từ ngưỡng động, ước lượng tiếng nền và làm mượt. Nhãn máy. |
| [Akiki-AI/akiki-vad-silero623-v1-librispeech](https://huggingface.co/datasets/Akiki-AI/akiki-vad-silero623-v1-librispeech) | Xác suất soft label từ Silero, nhãn máy. |
| [AVA-Speech](https://sites.research.google/gr/ava/download/), [WhisperSeg repack](https://huggingface.co/datasets/nccratliri/vad-human-ava-speech) | [Bài báo AVA](https://arxiv.org/abs/1808.00606) mô tả nhãn hoạt động giọng nói do người gán. Google phát hành CSV CC BY 4.0. Bản đóng gói WAV/JSON của WhisperSeg tự khai Apache 2.0, chưa xác minh giấy phép audio phim gốc. |
| [ai-coustics/aic_test_calls_en](https://huggingface.co/datasets/ai-coustics/aic_test_calls_en) | Nhãn người gán 10 ms chỉ đánh dấu người nói chính và bỏ giọng nền. Không phù hợp hợp đồng VAD mọi người nói. |
| [DAI-ASR-I18N](https://huggingface.co/datasets/davidai-labs/DAI-ASR-I18N) | Transcript có người xác minh, yêu cầu đăng nhập và chấp nhận DUA. |
| [InaGVAD](https://aclanthology.org/2024.lrec-main.785.pdf) | Nhãn bán tự động dùng Whisper và chuyên viên kiểm. Audio Pháp yêu cầu điền đơn, chấp nhận điều kiện nghiên cứu. |
| [DIHARD](https://dihardchallenge.github.io/dihard1/data.html) | Một số nguồn có phân đoạn người kiểm, một số chuyển từ transcript. Audio phân phối qua LDC, chưa tìm được bộ WAV+nhãn tương ứng tải tự do. |
| [AISHELL-4](https://openslr.org/111/) | CC BY-SA 4.0, tiếng Quan thoại, có nhãn speech theo người nói. Archive test 5,2 GB vượt giới hạn, chưa xác minh được nguồn tải từng file kèm nhãn người kiểm. |
| [Multi-Talker-SD](https://huggingface.co/datasets/yihao005/Multi-Talker-SD), [multilingual-diarization-test](https://huggingface.co/datasets/misterkuka/multilingual-diarization-test) | Nhãn RTTM từ cách ghép hội thoại tổng hợp Anh/Quan thoại hoặc các ngôn ngữ châu Âu, chưa có biên được người nghe kiểm chứng. |

## Tiếng ồn, nhạc và tập test đã khóa (24/12/2026)

| Nguồn | Dùng để | Giấy phép | Cách tải |
|---|---|---|---|
| [MUSAN](https://www.openslr.org/17/), tiếng ồn và nhạc không lời | Trộn nền, đếm báo nhầm, huấn luyện | Theo từng tệp: phạm vi công cộng hoặc Creative Commons, ghi trong `LICENSE` của bộ dữ liệu | `reference/fetch_nonspeech.py` |
| 80 video còn lại của ViYT-Diar | Test, chỉ chạy một lần | Apache-2.0 theo trang dữ liệu | `reference/vi_test_manifest.json` |
| FLEURS `vi_vn`, phần train | Huấn luyện | CC BY 4.0 | `reference/finetune.py` |
| FLEURS `vi_vn`, phần dev và test | Đo tác dụng với nhận dạng, dùng bản chép của người. Một đoạn dev dùng để test app ghi chú | CC BY 4.0 | `reference/asr_impact.py`, `reference/notes_fixture.py` |
| [Zipformer tiếng Việt](https://huggingface.co/zzasdf/viet_iter3_pseudo_label) | Kiểm nhãn, đo tác dụng với nhận dạng, và nhận dạng trong app ghi chú | Apache-2.0 | `reference/audit_labels.py`, `android/notes/build.gradle.kts` |

- Mỗi bài nhạc chỉ giữ 60 giây ở giữa. Nhạc có lời bị loại vì hát không rõ là nói hay không nói.
- MUSAN chia thành `train`, `dev`, `test` theo nghệ sĩ hoặc cụm tệp ồn, nên một nguồn chỉ nằm trong một phần.
- **Lỗi nhãn đã phát hiện:** `vi_026`, `vi_050`, `vi_067` có 57,4, 43,1 và 28,4 giây đầu là lời dẫn nhưng không được gán nhãn. Khoảng bỏ qua nằm trong [vi_label_mask.json](../reference/vi_label_mask.json).

## Công cụ kiểm tra và sửa nhãn offline

Mở [reference/label_editor.html](../reference/label_editor.html) trực tiếp bằng trình duyệt. Công cụ dùng WAV mono 16 kHz PCM16 hoặc float32, xử lý dạng sóng và phát âm thanh bằng API trình duyệt, không tải thư viện hoặc gửi dữ liệu qua mạng.

1. Chọn WAV trong danh sách [20 file dev](evaluation.md#20-file-dev-để-gán-nhãn-tay) và TXT cùng tên ở `data/public/eval/dev/clean` hoặc `data/public/eval/dev/5db`.
2. Nghe cả file, chọn vùng trong bảng, phóng to và kéo cạnh xanh đến biên nghe được. Có thể nhập trực tiếp đầu/cuối theo giây, nghe khoảng đã nhập, thêm hoặc xóa vùng. Gán cả giọng nền nghe được. Ghi riêng trường hợp còn nghi ngờ để người thứ hai kiểm tra.
3. Xuất TXT UTF-8. Lưu vào `data/manual-dev/clean/` hoặc `data/manual-dev/5db/`, giữ nguyên tên của WAV. Giữ nhãn RMS gốc để đối chiếu. TXT rỗng hợp lệ với file chỉ có nền.
4. Chấm lại nhãn đã sửa bằng hai cấu hình cố định A/B đồng thời với lệnh dưới đây. Lệnh nhận WAV từ thư mục gốc và chỉ đánh giá file có TXT trong thư mục nhãn sửa.

```powershell
data/.venv/Scripts/python.exe -B reference/standard_eval.py --manual-labels data/manual-dev/clean --audio-directory data/public/eval/dev/clean --output data/manual-dev/clean-results.json
data/.venv/Scripts/python.exe -B reference/standard_eval.py --manual-labels data/manual-dev/5db --audio-directory data/public/eval/dev/5db --output data/manual-dev/5db-results.json
```

Có thể dùng `reference/evaluate.py` theo hướng dẫn bên dưới nếu đã đặt WAV PCM16 cạnh TXT. Đầu ra chuẩn của HTML gồm đầu, cuối và `speech` cách nhau bằng tab. Các vùng trùng được hợp nhất khi xuất.

Để nghe đoạn báo nhầm ViYT-Diar, mở WAV tương ứng trong `data/human_vad/viyt/`, nhãn JSON gốc cùng tên hoặc TXT trong `data/human_vad/review_labels/`, sau đó mở `data/human_vad/standard_results.json` tại ô danh sách báo nhầm. Công cụ hiện các khoảng của A/B thuộc WAV đang mở; nhấp một khoảng để nghe và thấy dải đỏ. Nếu sửa nhãn phục vụ kiểm tra sai biệt, xuất vào `data/manual-viyt/` và chấm cố định A/B bằng lệnh sau. Ghi nhận đây là nhãn được nghe lại sau khi đã xem kết quả model, vì có nguy cơ thiên lệch kiểm tra.

```powershell
data/.venv/Scripts/python.exe -B reference/standard_eval.py --manual-labels data/manual-viyt --audio-directory data/human_vad/viyt --output data/manual-viyt/review-results.json
```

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

## Dữ liệu đánh giá hết lượt nói tiếng Việt (v1.2)

- **Pipecat / Daily, Smart Turn Data v3.1 test**, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), [dataset test công khai](https://huggingface.co/datasets/pipecat-ai/smart-turn-data-v3.1-test/tree/22b4ec796d222da74beac14245603fba7653ac3f), revision `22b4ec796d222da74beac14245603fba7653ac3f`. Đây là bộ test được liên kết trên model card v3.x. Bộ dữ liệu v3.2 cũng được tác giả công bố sau đó ([bộ test v3.2](https://huggingface.co/datasets/pipecat-ai/smart-turn-data-v3.2-test)). Lượt đo này cố định revision v3.1; chưa đối chiếu trùng lặp với toàn bộ train v3.2.
- Tải qua API `https://datasets-server.huggingface.co/rows`, config `default`, split `train` (tên kỹ thuật của tập test), 60 trang × 100 dòng ở offset 0, 500, …, 29500. Chỉ tải audio FLAC của hàng `language=vie`, tối đa 1,9 MB/clip. API lọc `language` trả 503 khi khảo sát. Lấy được 191 clip, 101 complete và 90 incomplete, tổng 21.869.866 byte audio. Mỗi clip được lưu SHA-256 tại manifest theo trang, kiểm lại khi đo. API không cần đăng nhập, không chạy mã đi kèm dataset. Clip nằm trong `data/smart-turn/` đã được `.gitignore` loại khỏi Git.
- Toàn bộ 191 clip có `synthetic=true`, nguồn `chirp3_2` (Google Chirp3 TTS). Nhãn `endpoint_bool` do bộ sinh dữ liệu cung cấp theo kịch bản câu hoàn chỉnh/dở dang. Tác giả có hoạt động nghe kiểm chứng dữ liệu TTS, nhưng schema hiện tại thiếu thông tin xác nhận từng hàng đã qua người gán nhãn. Do đó coi là nhãn tổng hợp, mức rà soát thủ công chưa xác minh. Xem [mô tả TTS và nhãn tổng hợp của tác giả](https://www.daily.co/blog/smart-turn-v2-faster-inference-and-13-new-languages-for-voice-ai/) và [hướng dẫn gán nhãn](https://github.com/pipecat-ai/smart-turn/blob/main/docs/data_generation_contribution_guide.md). Chia dev/test theo SHA-256 ID (30%/70% kỳ vọng), các UUID không trùng, không có ID giọng TTS để kiểm tra độc lập theo giọng.
- **FLEURS `vi_vn`** (nguồn và giấy phép CC BY 4.0 đã ghi phía trên) sử dụng lại hai archive chính thức đã có tại `data/public/fleurs/`, không tải thêm. Lấy 30 câu dev và 60 câu test bằng seed cố định, theo phân hoạch người nói của FLEURS. Mỗi câu tạo 2 mẫu, toàn câu đọc (complete) và bản cắt tại vùng năng lượng thấp trong khoảng 35–65% câu (incomplete). Audio là giọng người thật đọc văn bản, nhãn EOT do quy tắc tạo mẫu tự động, không có người gán nhãn lượt hội thoại. Cặp cùng câu luôn ở cùng split và được bootstrap cùng nhóm. Dữ liệu này là phép thử chuyển miền giọng thật có kiểm soát, không phản ánh đối thoại tự nhiên.

Tái lập (Python hiện có NumPy, ONNX Runtime, requests, pytest, imageio-ffmpeg với binary FFmpeg đã cài trên máy, không cần cài gói):

```powershell
python reference/fetch_smart_turn.py
python -m pytest reference/test_smart_turn.py -q
python reference/evaluate_smart_turn.py
```

Các manifest, audio, model ONNX và `results.json` lưu tại `data/smart-turn/` (Git bỏ qua). Script tải model từ revision cố định và kiểm SHA-256 trước khi lưu, có thể chạy riêng với `--model-only`. Giấy phép và checksum model tại [models/smart-turn/README.md](../models/smart-turn/README.md). Mẫu FLEURS được đọc trực tiếp từ archive. Tổng tải mới audio khoảng 21,87 MB, cộng model 8,68 MB vẫn thấp hơn giới hạn 2 GB. Kết quả và quy tắc mô phỏng xem [đánh giá hết lượt nói](evaluation.md#đánh-giá-hết-lượt-nói-tiếng-việt-v12).

Manifest gộp 60 trang, sắp theo tên file rồi tuần tự hóa JSON với `sort_keys=True, separators=(',', ':')`, SHA-256 `4e40da4899fd294af001d02d064663753807084fbf688cf8599145542f1720b8`. Dev Pipecat gồm 30 complete/26 incomplete; test gồm 71 complete/64 incomplete. FLEURS dev 30+30, test 60+60.

Nguồn khảo sát cho đợt gán nhãn hội thoại (chưa tải): [DataHive Vietnamese Conversations](https://huggingface.co/datasets/datahiveai/vietnamese-conversations-sample), CC BY 4.0, 8 cuộc gọi tự nhiên 3 giờ 27 phút, hai kênh riêng theo người nói, metadata tự động ở mức cuộc gọi (không có transcript hay timestamp EOT từng lượt). Có thể dùng để lấy mẫu nghe-gán nhãn thủ công khi chuẩn bị test thật. [turn-detection-vietnamese](https://huggingface.co/datasets/phucpx247/turn-detection-vietnamese) MIT chỉ có văn bản; [vi-Sommelier](https://huggingface.co/datasets/tuanamz/vi-sommelier-v0) yêu cầu đăng nhập; cả hai không dùng cho phép đo audio hiện tại.

## Văn bản cho model dấu câu (27/12/2026)

| Nguồn | Dùng vào việc gì | Giấy phép |
|---|---|---|
| [FineWeb-2](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2), `vie_Latn` | Một tệp của phần `train` để huấn luyện, hai lượt 1.500 đoạn của phần `test` để chấm | ODC-By 1.0, kèm điều khoản sử dụng của Common Crawl |
| [FLORES-200](https://github.com/facebookresearch/flores/blob/main/flores200/README.md), `vie_Latn` | Chỉ để chấm: `devtest` ở vòng 1, `dev` ở vòng 2 | CC BY-SA 4.0 |

`reference/punctuation.py` tự tải dữ liệu lên máy huấn luyện. Repo không chứa văn bản nào của hai bộ này.
