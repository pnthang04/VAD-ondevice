# Python reference

Requires Python 3.10+ and `models/silero_vad.onnx` (Silero v5).

```sh
python -m pip install -r reference/requirements.txt
python -m pytest reference -p no:cacheprovider
python reference/make_testvectors.py
```

The generated WAVs are synthetic: seeded noise plus a sine wave between silent intervals; they are not recordings of speech. WAV input is mono 16 kHz PCM16. Each file starts with reset model state; a partial final frame is zero-padded. Events are reported at the zero-based frame where the consecutive-frame condition is met. Padding is zero; the spec does not define nonzero padding semantics.

| Script | Purpose |
|---|---|
| `vad_reference.py` | Reference model wrapper and hysteresis detector |
| `utterances.py` | Reference utterance segmentation, writes `testvectors/utterances/segmenter.json` |
| `compare_vads.py` | Benchmark against TEN VAD and WebRTC, preset selection, see [benchmarks](../docs/benchmarks.md) |
| `plot_comparison.py` | Draws the README figure from the published benchmark JSON |

Xem [đánh giá VAD tiếng Việt trong điều kiện điện thoại mô phỏng](../docs/evaluation.md#đánh-giá-vad-tiếng-việt-trong-điều-kiện-điện-thoại-mô-phỏng) để biết kết quả và cách chạy `phone_eval.py`.
