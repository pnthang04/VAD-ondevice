<div align="center">
<img src="web/src/icon.svg" width="72" alt="">

# VAD on-device

**Know when the user is speaking, right on the phone and in the browser.**<br>
Vietnamese first. Works offline, and audio never leaves the device.

[**Try it in the browser**](https://pnthang04.github.io/VAD-ondevice/) · [Download the APK](https://github.com/pnthang04/VAD-ondevice/releases) · [Benchmarks](docs/benchmarks.md) · [Tiếng Việt](README.md)

<a href="https://pnthang04.github.io/VAD-ondevice/"><img src="https://raw.githubusercontent.com/pnthang04/VAD-ondevice/ci/demo-assets/docs/images/web-demo.gif" width="760" alt="VAD Studio analysing speech in the browser"></a>
</div>

## What is included

- **Android SDK.** Kotlin, API 24+. Captures the microphone or accepts PCM, and returns probabilities, events and complete utterances ready for speech recognition.
- **Voice notes.** An Android app built on the SDK. It records lectures and meetings with the screen off, or opens existing files, and writes punctuated Vietnamese text on the phone. No network permission. [Details](android/notes)
- **Voice Notes.** An Android app built on the SDK. It writes down spoken Vietnamese on the phone, has no network permission and keeps no audio. [Details](android/notes)
- **VAD Studio.** An installable offline web app that trims silence and exports WAV, JSON and SRT.
- **Reproducible evaluation.** Scored on human labels against TEN VAD and WebRTC, and re-run in CI.
- **Automated releases.** Every tag is tested on Android 7, 10 and 15 before the AAR, APKs, checksums and Maven repository are published.

## Quick start

```kotlin
// settings.gradle.kts, inside dependencyResolutionManagement.repositories
maven("https://pnthang04.github.io/VAD-ondevice/maven")

// app/build.gradle.kts
implementation("io.github.pnthang04.vad:vad:1.6.0-alpha.1")
```

```kotlin
val vad = RealtimeVad(context, object : VadUtteranceListener {
    override fun onUtterance(utterance: Utterance) {
        recognizer.transcribe(utterance.samples) // mono, 16 kHz, padded on both sides
    }
    override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) = Unit
    override fun onError(error: Throwable) = Unit
    override fun onStopped() = Unit
}, VadConfig.SENSITIVE)

vad.start() // after RECORD_AUDIO is granted
```

Callbacks run on SDK worker threads and must return quickly, so hand recognition to another thread.

## Results

Vietnamese, 19 ViYT-Diar videos with human labels, threshold 0.5 without smoothing:

| Detector | F1 | False alarms | ROC AUC |
|---|---:|---:|---:|
| **This project (Silero, 16 kHz)** | **95.5%** | **20.7%** | **0.957** |
| TEN VAD | 94.4% | 35.5% | 0.951 |
| WebRTC, mode 3 | 91.7% | 50.8% | n/a |

One of the 20 videos is excluded because 43 seconds of clear narration are labelled as non-speech. F1 intervals overlap because the set is small. Most remaining false alarms are boundary differences within 200 ms of labelled speech. The `PRECISE` preset was selected without any Vietnamese data and lowers false alarms on this set from 56.6% to 29.3%, while misses rise from 1.6% to 6.1%. See [benchmarks](docs/benchmarks.md) for the method, intervals and other languages (in Vietnamese).

In front of a Vietnamese speech recognizer (74 minutes of read speech with human transcripts, 52 minutes of noise):

| | No VAD | `SENSITIVE` |
|---|---:|---:|
| Invented words per minute, noise only | 4.46 | **0.15** |
| Audio sent to the recognizer, noise only | 100% | **2.1%** |
| Word error rate, clean speech | 8.0% | **6.8%** |
| Word error rate, music as loud as the voice | **29.7%** | 31.5% |

In loud music the detector still cuts some speech. `SENSITIVE` cuts less than `DEFAULT`, so it is the recommended preset for recognition.

## Limitations

- Not measured on a physical phone yet. Android tests run on emulators, so there are no latency, battery or CPU figures for real devices. The sample app has a device check screen that measures latency, CPU and memory in about 35 seconds.
- The model is the pretrained Silero VAD, optimized and repackaged. A version fine-tuned for speech under noise missed 24.0% less speech than Silero on 80 unseen videos, short of the 30% target fixed before training, so it is **not shipped**. See the [protocol and full result](docs/protocol.md) (in Vietnamese).
- With music as loud as the voice, Silero misses 18.9% of Vietnamese speech, against 4.4% on clean speech.
- It cannot tell the user from another nearby speaker.
- The APK is signed with a test key. The iOS package is unverified.

## License

[MIT](LICENSE). Silero VAD and ONNX Runtime are MIT licensed by their authors. See the [third-party notices](docs/third-party-licenses.md).
