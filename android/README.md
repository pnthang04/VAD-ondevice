# Android VAD

Requires JDK 17, Gradle 8.9 and Android SDK platform 35. From `android/`, run `gradle :sample:assembleDebug` and `gradle :vad:testDebugUnitTest`. No Gradle wrapper is included. Configure the SDK with `ANDROID_HOME` or `local.properties`.

The sample build copies `../models/silero_vad.onnx` into generated assets when present; the model is not stored in `android/`. The sample currently displays a placeholder and does not record audio. The library accepts a file path or `SileroVad.fromAsset(assets, "silero_vad.onnx")`; call `close()` after use. Input must be normalized mono 16 kHz audio in 512-sample frames. Reset the model and detector between streams.

The wrapper expects Silero v5 ONNX inputs `input`, `state`, `sr` and outputs probability and combined recurrent state. Model compatibility, numerical parity with reference vectors, device execution and performance remain unverified. No audio capture, resampling, padding or segment timestamps are implemented.
