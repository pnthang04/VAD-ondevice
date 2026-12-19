# Python reference

Requires Python 3.10+ and `models/silero_vad.onnx` (Silero v5).

```sh
python -m pip install -r reference/requirements.txt
python -m pytest reference/test_reference.py
python reference/make_testvectors.py
```

The generated WAVs are synthetic: seeded noise plus a sine wave between silent intervals; they are not recordings of speech. WAV input is mono 16 kHz PCM16. Each file starts with reset model state; a partial final frame is zero-padded. Events are reported at the zero-based frame where the consecutive-frame condition is met. Padding is zero; the spec does not define nonzero padding semantics.
