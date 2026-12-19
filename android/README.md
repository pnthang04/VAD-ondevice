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

onError() v? onStopped() ch?y tr?n lu?ng ?i?u ph?i sau khi lu?ng suy lu?n d?ng. Callback frame chạy trên luồng suy luận; chuyển cập nhật UI sang main thread. stop() yêu cầu dừng bất đồng bộ. onStopped() đóng đoạn speech còn mở; không phát SpeechEnd giả. Dữ liệu đã thu được xử lý hết, frame cuối và chu kỳ resample còn thiếu được bổ sung im lặng. Hàng đợi đầy sẽ dừng stream và báo lỗi. Có thể cấu hình ngưỡng và số frame hysteresis qua constructor.

AudioRecord ưu tiên PCM16 mono 16 kHz, sau đó thử 48 kHz và 44.1 kHz. Phép resample lấy trung bình theo khoảng thời gian mẫu, giữ phần dư nguyên qua các lần đọc để tránh trôi đồng hồ. Buffer thu âm, frame và tensor được tái sử dụng; ONNX Runtime vẫn có cấp phát nội bộ.

## Xử lý frame trực tiếp

Dùng SileroVad(modelPath) hoặc SileroVad.fromAsset(assets, "silero_vad.onnx"). Hàm process(frame) nhận FloatArray đúng 512 mẫu mono 16 kHz đã chuẩn hóa trong [-1, 1]. Mỗi stream dùng một instance trên một thread. Gọi reset() khi bắt đầu stream mới và close() khi kết thúc. VadEventDetector cung cấp hysteresis theo ngưỡng trong docs/spec.md, có thể truyền tham số khi khởi tạo.

Cần CI xác nhận build, test JVM và instrumentation test (`gradle :vad:connectedDebugAndroidTest`). Cần thiết bị thật để đo độ trễ, CPU, pin, thử thu âm và đánh giá chất lượng resample trên tiếng Việt.
