# Benchmark

So sánh trên 122,6 phút audio công khai có nhãn do người gán hoặc người kiểm. Lượt chạy: [Benchmark trên GitHub Actions](https://github.com/pnthang04/VAD-ondevice/actions/runs/51494245652), commit `10a5373`. Dữ liệu gốc của các bảng: [vad-comparison.json](benchmarks/vad-comparison.json).

## So với VAD khác

Chấm quyết định của từng frame, chưa làm mượt. Silero và TEN VAD dùng ngưỡng 0,5. **Báo nhầm** là tỷ lệ thời gian không có tiếng nói bị báo là có. **AUC** đo khả năng phân biệt mà không phụ thuộc ngưỡng, WebRTC chỉ trả có hoặc không nên không có AUC.

### ViYT-Diar, tiếng Việt (19 video)

| VAD | F1 [CI 95%] | Bỏ sót | Báo nhầm [CI 95%] | AUC |
|---|---:|---:|---:|---:|
| **Dự án này (Silero 16 kHz)** | 95,5% [94,9–96,0] | 4,4% | 20,7% [14,1–26,6] | 0,957 |
| TEN VAD | 94,4% [92,8–95,4] | 3,4% | 35,5% [26,9–45,5] | 0,951 |
| WebRTC, mức 0 | 91,0% [88,4–93,1] | 0,7% | 84,5% [78,7–89,4] | — |
| WebRTC, mức 1 | 91,2% [88,7–93,2] | 0,9% | 81,3% [75,4–86,2] | — |
| WebRTC, mức 2 | 91,4% [89,2–93,3] | 2,2% | 72,1% [65,0–78,0] | — |
| WebRTC, mức 3 | 91,7% [89,6–93,5] | 5,7% | 50,8% [42,4–58,2] | — |

Tập có 20 video nhưng `vi_050` bị loại vì sai nhãn: 43 giây đầu là lời dẫn rõ ràng mà nhãn gốc ghi là không có tiếng nói. Bộ nhận dạng giọng nói chép ra được nguyên văn đoạn này. Các bản trước của trang này tính cả video đó nên báo nhầm cao hơn thực tế, ví dụ Silero là 31,3%. Kết quả với nhãn gốc nằm ở mục `viyt-as-published` trong tệp JSON.

Phần báo nhầm còn lại chủ yếu là lệch mép nhãn: 86% nằm trong 200 ms quanh lời nói có nhãn, 97% nằm trong 500 ms.

### Indic DiarBench, 4 ngôn ngữ Ấn Độ (12 bản ghi)

| VAD | F1 [CI 95%] | Bỏ sót | Báo nhầm [CI 95%] | AUC |
|---|---:|---:|---:|---:|
| **Dự án này (Silero 16 kHz)** | 95,1% [94,1–96,2] | 9,1% | 4,5% [2,6–7,2] | 0,964 |
| TEN VAD | 95,3% [94,3–96,4] | 8,5% | 9,1% [6,1–12,5] | 0,962 |
| WebRTC, mức 0 | 96,8% [95,8–97,6] | 3,4% | 44,9% [28,2–61,3] | — |
| WebRTC, mức 1 | 96,7% [95,8–97,6] | 3,6% | 44,0% [27,6–59,8] | — |
| WebRTC, mức 2 | 96,2% [95,3–97,1] | 5,1% | 35,5% [19,0–51,8] | — |
| WebRTC, mức 3 | 93,7% [92,7–94,8] | 11,1% | 12,2% [5,4–18,7] | — |

### VoxConverse, video nhiều người nói (8 bản ghi)

| VAD | F1 [CI 95%] | Bỏ sót | Báo nhầm [CI 95%] | AUC |
|---|---:|---:|---:|---:|
| **Dự án này (Silero 16 kHz)** | 94,3% [91,9–96,0] | 8,6% | 15,2% [10,4–18,5] | 0,949 |
| TEN VAD | 94,1% [91,2–96,1] | 7,2% | 26,6% [17,8–31,3] | 0,942 |
| WebRTC, mức 0 | 92,6% [87,9–95,8] | 2,5% | 79,1% [70,2–83,8] | — |
| WebRTC, mức 1 | 92,5% [87,9–95,8] | 3,2% | 75,0% [65,2–80,2] | — |
| WebRTC, mức 2 | 92,0% [87,6–95,1] | 5,5% | 65,6% [51,8–71,5] | — |
| WebRTC, mức 3 | 88,1% [83,9–91,2] | 16,5% | 36,4% [25,3–42,0] | — |

### AMI, họp tiếng Anh (2 bản ghi)

| VAD | F1 [CI 95%] | Bỏ sót | Báo nhầm [CI 95%] | AUC |
|---|---:|---:|---:|---:|
| **Dự án này (Silero 16 kHz)** | 88,5% [85,9–91,7] | 20,3% | 1,9% [0,4–3,4] | 0,948 |
| TEN VAD | 90,7% [89,5–92,4] | 15,9% | 4,3% [3,1–5,7] | 0,959 |
| WebRTC, mức 0 | 90,0% [89,7–90,4] | 5,6% | 52,1% [43,8–60,0] | — |
| WebRTC, mức 1 | 90,0% [89,4–90,7] | 6,8% | 47,3% [37,1–57,0] | — |
| WebRTC, mức 2 | 88,9% [88,0–90,1] | 10,3% | 40,6% [27,8–52,8] | — |
| WebRTC, mức 3 | 82,6% [78,0–88,2] | 26,3% | 16,1% [15,1–17,0] | — |

Trên tiếng Việt, Silero có F1, báo nhầm và AUC tốt nhất, còn TEN VAD bỏ sót ít hơn. Khoảng tin cậy của hai bộ chồng nhau. Ở phòng họp AMI, TEN VAD có AUC cao hơn và bỏ sót ít hơn. AMI chỉ có hai bản ghi nên khoảng tin cậy của tập này ít ý nghĩa.

## Tiếng Việt trong nền ồn và nhạc

80 video ViYT-Diar chưa dùng trước đó, trộn với tiếng ồn và nhạc không lời. [Giao thức](protocol.md) được khóa trước khi huấn luyện và chỉ chấm một lần. **Bỏ sót khó** là trung bình ở 5 dB và 0 dB. Báo nhầm bỏ 200 ms ở mỗi bên mép nhãn nên không so trực tiếp được với các bảng trên.

| VAD | Bỏ sót khó | Bỏ sót, giọng sạch | Báo nhầm gộp | Báo nhầm mỗi giờ, tiếng ồn / nhạc |
|---|---:|---:|---:|---:|
| **Dự án này (Silero 16 kHz)** | 11,5% | 4,4% | 5,4% | 27,6 / 13,6 |
| Bản tinh chỉnh thử nghiệm, không phát hành | 8,7% | 4,4% | 5,0% | 17,3 / 3,5 |
| TEN VAD | 30,9% | 12,2% | 3,2% | 87,0 / 71,4 |
| FireRedVAD | 22,9% | 9,5% | 2,2% | 73,2 / 59,0 |
| WebRTC, mức 3 | 5,9% | 5,0% | 68,7% | 637,6 / 211,8 |

- Bản tinh chỉnh giảm bỏ sót khó 24,0%, dưới mức 30% đã đặt trước, nên **không thay Silero**. [Kết quả đầy đủ](protocol.md#kết-quả-trên-tập-test)
- Ngưỡng của TEN VAD và FireRedVAD được chọn trên tập phát triển để báo nhầm ngang Silero. Trên tập test, hai bộ này báo nhầm gộp ít hơn nhưng bỏ sót nhiều hơn, nên bảng không so ở cùng một mức báo nhầm.
- WebRTC bỏ sót ít vì coi phần lớn thời gian là có tiếng nói.

## Cấu hình ít báo nhầm

Cấu hình mặc định giữ trạng thái nói thêm 320 ms và dùng ngưỡng thấp, nên báo nhầm nhiều ở những khoảng nghỉ ngắn. `VadConfig.PRECISE` được chọn từ 70 tổ hợp ngưỡng và thời gian giữ, tối thiểu trung bình của bỏ sót và báo nhầm trên ba tập **không có tiếng Việt**. Kết quả: bắt đầu 0,80, kết thúc 0,65, giữ 128 ms.

| Tập | F1 | Bỏ sót | Báo nhầm |
|---|---:|---:|---:|
| Indic (dùng để chọn) | 97,5% → 95,3% | 3,3% → 8,6% | 25,2% → 4,5% |
| VoxConverse (dùng để chọn) | 95,8% → 94,5% | 2,4% → 8,5% | 37,9% → 12,4% |
| AMI (dùng để chọn) | 93,3% → 87,9% | 10,3% → 20,9% | 8,7% → 2,7% |
| **ViYT-Diar, tiếng Việt (chỉ để chấm)** | 93,3% → 93,7% | 1,6% → 6,1% | 56,6% → 29,3% |

Mức thay đổi trên ViYT-Diar, tính theo cặp từng video, đơn vị điểm phần trăm:

| Chỉ số | Thay đổi | CI 95% |
|---|---:|---:|
| Báo nhầm | −27,3 | −32,6 đến −22,1 |
| Bỏ sót | +4,5 | +3,5 đến +5,5 |
| F1 | +0,4 | −0,6 đến +1,5 |

Báo nhầm giảm rõ, bỏ sót tăng, F1 chưa khác biệt đáng kể. Kết quả của cấu hình mặc định trên ViYT-Diar đã được biết từ lượt đánh giá trước, còn việc chọn `PRECISE` không dùng tập này.

## Tác dụng với nhận dạng tiếng Việt

VAD đứng trước một bộ nhận dạng thì thay đổi được gì? 276 câu FLEURS tiếng Việt có bản chép của người được ghép thành 92 đoạn (74 phút, 8.458 từ) có khoảng nghỉ, trộn tiếng ồn hoặc nhạc, cắt câu như SDK rồi đưa vào một [Zipformer tiếng Việt](https://huggingface.co/zzasdf/viet_iter3_pseudo_label). Lượt chạy: [Recognition impact](https://github.com/pnthang04/VAD-ondevice/actions/runs/51572647828). [Số liệu gốc](benchmarks/asr-impact.json).

**Tỷ lệ sai từ (WER), càng thấp càng tốt:**

| Nền | Không VAD | `DEFAULT` | `SENSITIVE` | `PRECISE` | Bản tinh chỉnh* |
|---|---:|---:|---:|---:|---:|
| Giọng sạch | 8,0% | 6,9% | 6,8% | 7,0% | 6,9% |
| Tiếng ồn, 5 dB | 19,7% | 19,2% | 18,6% | 20,7% | 18,4% |
| Tiếng ồn, 0 dB | 24,2% | 24,1% | 23,1% | 25,2% | 23,0% |
| Nhạc, 5 dB | 22,4% | 25,5% | 23,5% | 27,8% | 24,8% |
| Nhạc, 0 dB | 29,7% | 33,2% | 31,5% | 36,1% | 31,9% |

\* Bản thử nghiệm không phát hành, chạy với ngưỡng của `DEFAULT`.

**Khi không ai nói** (52 phút tiếng ồn, 51 phút nhạc):

| Chỉ số | Không VAD | `DEFAULT` | `SENSITIVE` | `PRECISE` |
|---|---:|---:|---:|---:|
| Từ bị bịa mỗi phút, tiếng ồn | 4,46 | 0,04 | 0,15 | 0,06 |
| Từ bị bịa mỗi phút, nhạc | 1,78 | 0,00 | 0,00 | 0,00 |
| Audio phải nhận dạng, tiếng ồn | 100,0% | 0,8% | 2,1% | 0,4% |
| Audio phải nhận dạng, nhạc | 100,0% | 0,5% | 1,1% | 0,1% |

- **Lợi ích:** VAD bỏ gần hết từ bịa, và khi không ai nói thì gần như không phải chạy bộ nhận dạng.
- **Cái giá:** khi có nhạc, mọi cấu hình VAD đều có tỷ lệ sai từ cao hơn không dùng VAD, vì một phần lời nói bị cắt.
- **Nên dùng `SENSITIVE` khi ghép với nhận dạng giọng nói.** Khi nhạc to bằng giọng, WER thay đổi −1,7 điểm so với `DEFAULT` (CI 95% từ −2,8 đến −0,8). Đây là câu hỏi duy nhất đặt trước khi chấm, các so sánh khác chỉ mang tính mô tả.
- Phần lớn lỗi khi nền to là của chính bộ nhận dạng: không dùng VAD thì WER vẫn là 29,7%.

Giới hạn: câu đọc chứ không phải hội thoại, nền trộn bằng máy tính, chỉ một bộ nhận dạng, và "không VAD" là cắt đều mỗi 10 giây nên có thể cắt ngang từ. Câu có chữ số bị loại vì có nhiều cách đọc.

```sh
python reference/asr_impact.py --split test
```

### Có nên lọc ồn trước khi nhận dạng?

Không, với cách đã thử. Điều kiện đặt trước khi đo là số từ sai trong nền ồn giảm ít nhất 10% và giọng sạch không kém đi quá 0,5 điểm. Không cách nào đạt. Phép thử dùng GTCRN, một model lọc ồn 0,5 MB, trên 43 bản ghi dev (3.698 từ) với cấu hình `SENSITIVE`:

| Nền | Không lọc | Lọc cho nhận dạng | Lọc cho cả hai | Chỉ lọc cho VAD |
|---|---:|---:|---:|---:|
| Giọng sạch | 6,5% | 8,2% | 8,0% | 6,5% |
| Tiếng ồn, 5 dB | 25,7% | 29,7% | 29,0% | 25,4% |
| Tiếng ồn, 0 dB | 30,5% | 35,0% | 34,0% | 29,7% |
| Nhạc, 5 dB | 36,6% | 39,7% | 39,3% | 35,4% |
| Nhạc, 0 dB | 45,3% | 48,5% | 48,2% | 41,6% |

- **Lọc trước khi nhận dạng làm sai nhiều hơn ở mọi điều kiện**, vì bộ lọc làm méo cả giọng nói.
- **Chỉ lọc cho VAD có ích khi có nhạc**, nhưng mức giảm cao nhất là 8%, còn bộ lọc chiếm thêm khoảng 16% thời gian thực của một nhân CPU máy tính.

WER ở đây chỉ so được giữa các cột, vì tập dev khác tập test của bảng trên.

```sh
python reference/filter_trial.py
```

## Tiếng nói bị mất trong câu trả ra

`UtteranceSegmenter` thêm 256 ms trước và 192 ms sau câu, và chỉ kết thúc câu sau 1.280 ms im lặng. Bảng dưới là tỷ lệ tiếng nói có nhãn **không** nằm trong câu nào:

| Tập | `DEFAULT` | `PRECISE` |
|---|---:|---:|
| ViYT-Diar, tiếng Việt | 0,00% | 0,07% |
| Indic | 0,00% | 0,09% |
| VoxConverse | 0,41% | 0,66% |
| AMI | 3,49% | 4,53% |

Vì khoảng nghỉ trong câu được giữ lại, các câu này vẫn chứa phần lớn đoạn không có tiếng nói: trên ViYT-Diar là 73,1% với `DEFAULT` và 69,0% với `PRECISE`. Khi lấy nguyên câu, `PRECISE` vì vậy ít khác `DEFAULT`; lợi ích của nó nằm ở sự kiện bắt đầu và kết thúc. Tỷ lệ mất ở AMI cao hơn do mic đặt xa.

## Tốc độ

Hệ số thời gian thực trên runner x86_64 của GitHub, một luồng, gọi qua Python. Giá trị càng nhỏ càng nhanh, 0,002 nghĩa là xử lý một giây audio mất khoảng 2 ms.

| VAD | Hệ số |
|---|---:|
| **Dự án này (Silero 16 kHz)** | 0,00232 |
| TEN VAD | 0,00503 |
| WebRTC, mức 3 | 0,00016 |

WebRTC nhanh nhất vì không dùng mạng nơ-ron. Các số này gồm chi phí gọi từ Python và không đại diện cho điện thoại.

## Cách đo

- Mọi VAD nhận cùng audio PCM16 16 kHz. Kết quả được đưa về lưới 10 ms chung, nên frame 10, 16 hay 32 ms được đối xử như nhau.
- Đếm gộp trên toàn tập. Khoảng tin cậy 95% lấy mẫu lại theo từng bản ghi, 1000 lần, seed 20261224.
- Audio, nhãn và model được khóa bằng SHA-256. Bản so sánh: TEN VAD commit `d3bf5b1`, `webrtcvad-wheels` 2.0.14.post1. Hai bộ này chỉ dùng để đo, không nằm trong sản phẩm.
- Số trong [báo cáo đánh giá chi tiết](evaluation.md) tính theo frame 32 ms nên lệch nhẹ, và báo cáo đó còn tính cả `vi_050`.

Chạy lại:

```sh
python -m pip install -r reference/requirements.txt webrtcvad-wheels==2.0.14.post1
python reference/fetch_human_vad.py    # tải khoảng 250 MB
python reference/compare_vads.py
```

Thiếu gói nào thì script bỏ qua VAD đó. Cách cài TEN VAD nằm trong [workflow](../.github/workflows/benchmark.yml).

## Chưa đo

Chưa có bản thu từ điện thoại thật, chưa kiểm lại nhãn bằng tai (mới kiểm bằng bộ nhận dạng giọng nói), và chưa đo độ trễ từ lúc nói đến callback. Phần lớn audio tiếng Việt là video YouTube, nên kết quả có thể khác khi người dùng nói gần mic.
