# Android VAD

Thư viện Kotlin chạy Silero VAD bằng ONNX Runtime 1.32.0 trên CPU. Android tối thiểu API 24 (Android 7.0), compile/target SDK 35.

## Build và kiểm thử

Yêu cầu JDK 17, Gradle 8.9, Android SDK platform 35 và Build Tools 34.0.0. Cấu hình SDK bằng biến môi trường ANDROID_HOME hoặc local.properties.

Từ thư mục android/ chạy:

```sh
gradle :sample:assembleDebug :vad:testDebugUnitTest
```

APK nằm tại sample/build/outputs/apk/debug/sample-debug.apk. Thư viện tự đóng gói model FP32 chuyên biệt 16 kHz từ `../models/optimized/silero_vad_16k.onnx` vào asset `silero_vad.onnx`. GitHub Actions chạy cùng lệnh, tải APK debug lên artifact vad-sample-debug và chạy pytest cho reference/.

Test JVM dùng ONNX Runtime desktop để kiểm tra cả model gốc và model chuyên biệt với mọi cặp WAV/JSON trong `../testvectors/`. Instrumentation test kiểm tra asset của thư viện trên emulator. Cả hai yêu cầu độ sai khác xác suất nhỏ hơn 1e-3, sự kiện đúng theo frame và reset state/context. Test đơn vị còn kiểm tra hysteresis, dữ liệu không hợp lệ và resample ở 16/44.1/48 kHz. Các vector hiện có là tín hiệu tổng hợp.

## Thu âm trực tiếp

Ứng dụng mẫu xin quyền RECORD_AUDIO, hiển thị nói/im lặng, xác suất và thời gian xử lý model + hysteresis mỗi frame. Bấm Bắt đầu để thu âm, Dừng để giải phóng mic và model. App tự dừng khi chuyển ra nền.

Khi tích hợp thư viện, asset `silero_vad.onnx` đã có sẵn trong AAR. Xin quyền mic trước khi gọi `start()`.

```kotlin
val vad = RealtimeVad(context, object : VadListener {
    override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
        // Handle probability and optional SpeechStart/SpeechEnd.
    }

    override fun onError(error: Throwable) {
        // Handle microphone or inference errors.
    }

    override fun onStopped() {
        // Resources are released.
    }
})
vad.start()
// When recording is no longer needed:
vad.stop()
```

`onError()` và `onStopped()` chạy trên luồng capture sau khi luồng suy luận dừng. Callback frame chạy trên luồng suy luận, host cần chuyển cập nhật UI sang main thread. `stop()` và `close()` yêu cầu dừng bất đồng bộ. `close()` khóa start vĩnh viễn. Khi dừng bình thường, SDK xử lý hết PCM đã nhận và đệm zero frame cuối. Khi gián đoạn hoặc tràn hàng đợi, SDK báo lỗi và bỏ PCM đang chờ. Host đóng đoạn speech còn mở tại `onStopped()`. Có thể cấu hình ngưỡng và số frame hysteresis qua constructor. Host cần quản lý foreground, quyền mic và chính sách audio focus, gọi `interruptForAudioFocusLoss()` khi cần dừng do mất focus.

AudioRecord ưu tiên nguồn `VOICE_RECOGNITION`, thử PCM16 mono 16 kHz, 48 kHz và 44,1 kHz rồi thử nguồn `MIC` ở các tần số đó. FIR polyphase hạ mẫu về 16 kHz, giữ pha và lịch sử lọc giữa các lần đọc. Buffer thu âm, frame và tensor được tái sử dụng. Hàng đợi PCM chứa các bản sao chunk, ONNX Runtime vẫn có cấp phát nội bộ.

## Xử lý frame trực tiếp

Dùng `SileroVad(modelPath)` hoặc `SileroVad.fromAsset(assets, "silero_vad.onnx")`. Hàm `process(frame)` nhận `FloatArray` đúng 512 mẫu mono 16 kHz đã chuẩn hóa trong [-1, 1]. Mỗi instance sở hữu một stream. `process()`, `reset()` và `close()` được tuần tự hóa nội bộ. Caller cung cấp frame theo thứ tự thời gian và giữ nguyên mảng trong lúc gọi. Gọi `reset()` khi bắt đầu stream mới và `close()` khi kết thúc. `VadEventDetector` cung cấp hysteresis theo ngưỡng trong [spec](../docs/spec.md), có thể truyền tham số khi khởi tạo.

Để nhận nguyên câu nói, dùng `VadUtteranceListener` hoặc `UtteranceSegmenter`. `VadConfig` có ba cấu hình sẵn. Xem [hướng dẫn tích hợp](../docs/integration.md#nhận-nguyên-câu-nói).

CI chạy build, test JVM và instrumentation test (`gradle :vad:connectedDebugAndroidTest`) trên emulator. Vẫn cần thiết bị thật để đo độ trễ, CPU, pin, thử thu âm và đánh giá chất lượng resample trên tiếng Việt.


## Cổng kiểm thử release trên CI

Workflow Android chạy Lint, unit test có coverage, instrumentation và soak trên emulator API 24/29/35. CI tạo APK release bật R8 và shrink resources, đo kích thước universal và từng ABI, chạy smoke test VAD trên APK x86_64 đã minify. Với điện thoại ARM64, lấy APK `sample-arm64-v8a-release.apk` từ artifact `vad-sample-release-by-abi`. Bản này được ký bằng debug key của CI để thử nghiệm. Xem [hướng dẫn tích hợp](../docs/integration.md) và [điều kiện nghiệm thu](../docs/roadmap.md).
