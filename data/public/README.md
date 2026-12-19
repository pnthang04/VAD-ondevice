# Dữ liệu công khai dùng để đánh giá VAD tiếng Việt

Toàn bộ audio gốc, audio trộn, nhãn, manifest và kết quả thô lưu cục bộ trong thư mục này và được bỏ qua bởi `data/.gitignore`. Chỉ README được theo dõi trong Git.

## Nguồn tiếng nói

- **Google Research / FLEURS contributors, FLEURS, Vietnamese (Vietnam) (`vi_vn`)**, giấy phép [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Xem [dataset card](https://huggingface.co/datasets/google/fleurs) và [bài báo FLEURS](https://arxiv.org/abs/2205.12446).
- Hai tệp gốc được tải trực tiếp từ revision `70bb2e84b976b7e960aa89f1c648e09c59f894dd`, không cần tài khoản.
  - [dev.tar.gz](https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/vi_vn/audio/dev.tar.gz) (214.500.592 byte).
  - [test.tar.gz](https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/vi_vn/audio/test.tar.gz) (544.139.865 byte).
- Dùng phân hoạch chính thức dev/test, được bài báo mô tả là tách người nói. ID người nói cá nhân không có trong audio/tên tệp, vì vậy không thể kiểm tra độc lập danh tính hoặc số người nói trong mẫu rút ra.
- Trích ngẫu nhiên một số câu đọc, cắt khoảng lặng đầu/cuối theo RMS, chuẩn hóa RMS, ghép khoảng lặng và trộn nhiễu.

## Nguồn nhiễu

- **Karol J. Piczak, ESC: Dataset for Environmental Sound Classification (2015)**, chỉ dùng tập con ESC-10, giấy phép [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). Xem [repo chính thức](https://github.com/karolpiczak/ESC-50), [giấy phép và attribution từng clip](https://github.com/karolpiczak/ESC-50/blob/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/LICENSE), [bài báo](https://doi.org/10.1145/2733373.2806390).
- Revision `33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6`. Tải [metadata](https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/meta/esc50.csv), [LICENSE](https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/LICENSE) và 16 clip WAV từ URL `https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/audio/<filename>`.
- Chọn hai nguồn Freesound khác nhau cho mỗi nhóm mưa, sóng biển, trực thăng, lửa nổ lách tách trong mỗi fold. Dev dùng fold 1, test dùng fold 2. Các fold được ESC-50 thiết kế để tách nguồn âm thanh gốc, và chỉ chọn hàng có `esc10=True`. Attribution đầy đủ lưu trong `noise/LICENSE`.
- Resample về 16 kHz, chuẩn hóa RMS, nối ngẫu nhiên có crossfade và trộn với tiếng nói theo các mức SNR.

## Tải lại và tạo bộ đo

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

Xem [báo cáo đánh giá](../../docs/evaluation-vi.md) để biết cách gán nhãn tổng hợp, kết quả và hạn chế.
