# Tích hợp SDK Android

Thư viện VAD chạy tại chỗ trên thiết bị, yêu cầu Android API 24 trở lên. API công khai nằm trong package `com.example.vad`. Đầu vào lõi là audio mono 16 kHz. Realtime tự thu PCM16 mono, ưu tiên 16 kHz rồi thử 48 kHz và 44,1 kHz, có FIR resample nội bộ. SDK ưu tiên nguồn `VOICE_RECOGNITION` ở cả ba tần số, sau đó thử lại với nguồn `MIC`. Cấu hình Android hiện tại dùng compileSdk 35, Kotlin 2.1.21 và JVM 17.

## Lấy artifact

Mở GitHub Actions, chọn workflow **Android and reference tests** và chọn lượt chạy thành công ứng với commit cần tích hợp. CI được cấu hình để tạo hai artifact (cần xác nhận trên CI):

- `vad-maven` chứa `com/example/vad/vad/1.1.0-alpha.1/` với ba file `vad-1.1.0-alpha.1.aar`, `vad-1.1.0-alpha.1.pom` và `vad-1.1.0-alpha.1.module`.
- `vad-sample-debug` chứa `sample-debug.apk`, bản app mẫu ký debug để cài thử.

### Tích hợp Maven từ artifact CI

Giải nén `vad-maven` vào thư mục `vad-maven/` cạnh file `settings.gradle.kts` của dự án host, giữ nguyên cấu trúc `com/example/vad/...`. Thêm repository cục bộ vào khối `dependencyResolutionManagement` hiện có của host:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri(rootDir.resolve("vad-maven"))
            content { includeGroup("com.example.vad") }
        }
    }
}
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("com.example.vad:vad:1.1.0-alpha.1")
}
```

Metadata Maven khai báo ONNX Runtime Android để Gradle tự resolve dependency. Tọa độ trên là tọa độ tạm cho ứng viên alpha. Artifact được cung cấp dưới dạng repository file để tích hợp cục bộ; chưa có Maven registry công khai.

### Tích hợp trực tiếp AAR

Nếu host dùng file dependency, chép AAR từ artifact `vad-maven` vào `app/libs/`. Host cần tự khai báo ONNX Runtime cùng phiên bản và có `mavenCentral()` để resolve runtime. Ví dụ cho host Kotlin:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(files("libs/vad-1.1.0-alpha.1.aar"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
}
```

Nếu host Java dùng AAR trực tiếp, khai báo thêm `org.jetbrains.kotlin:kotlin-stdlib:2.1.21`. Đường dẫn AAR phải khớp tên file thực tế.

## Đóng gói model

Model Silero FP32 chuyên biệt 16 kHz đã được đóng gói trong AAR tại `assets/silero_vad.onnx` và được merge vào assets của ứng dụng khi build. `RealtimeVad` mặc định dùng asset này. Có thể dùng model tương thích riêng bằng tham số `modelAsset` của `RealtimeVad` hoặc `SileroVad.fromAsset(assets, name)`. Constructor `SileroVad(modelPath)` nhận đường dẫn file cục bộ. Giữ các notice trong `assets/licenses/` khi phân phối và xem [giấy phép bên thứ ba](third-party-licenses.md).

## Xử lý frame trực tiếp

Mỗi frame là đúng 512 mẫu float32 mono ở 16 kHz, hữu hạn và trong `[-1, 1]`, tương đương 32 ms. Caller phải resample dữ liệu nguồn trước, giữ nguyên thứ tự thời gian và không sửa mảng trong lúc gọi. Với PCM16 signed little-endian, chuẩn hóa mỗi mẫu bằng `sample / 32768f`. Không đưa byte PCM thô trực tiếp vào API.

```kotlin
import android.content.Context
import com.example.vad.SileroVad
import com.example.vad.VadEvent
import com.example.vad.VadEventDetector

// Run on a worker thread. Each item is a complete 512-sample frame.
fun processStream(context: Context, frames: Iterable<FloatArray>, onEvent: (VadEvent) -> Unit) {
    SileroVad.fromAsset(context.assets, "silero_vad.onnx").use { vad ->
        val detector = VadEventDetector()
        for (frame in frames) {
            val probability = vad.process(frame)
            detector.feed(probability)?.let(onEvent)
        }
    }
}
```

`VadEventDetector` mặc định có `startThreshold = 0.5f`, `endThreshold = 0.35f`, `minSpeechFrames = 3` (96 ms), `minSilenceFrames = 10` (320 ms). Có thể truyền các tham số cùng tên vào constructor. Khi kết thúc luồng bình thường, caller xử lý các mẫu còn lại bằng cách đệm zero frame cuối chưa đủ mẫu trước khi kết thúc vòng lặp; số mẫu vừa đủ frame thì dừng ngay. EOF báo kết thúc mọi đoạn speech đang mở ở host, không sinh `VadEvent.SpeechEnd` giả. Nếu mất mẫu/gián đoạn, bỏ dữ liệu đệm và gọi `reset()` trên cả model và detector trước khi tiếp tục. Mỗi stream sử dụng model và detector riêng.

Frame sai định dạng gây `IllegalArgumentException`; gọi `process`/`reset` sau `close` gây `IllegalStateException`; lỗi nạp/chạy/giải phóng model được bọc trong `VadInferenceException`. Đóng đồng bộ, lặp lại an toàn. Các lời gọi model được tuần tự hóa nội bộ, nhưng caller vẫn phải cung cấp frame theo thứ tự.

## Thu microphone realtime

Manifest của AAR có quyền `RECORD_AUDIO`, được merge vào manifest host. Host cần kiểm tra quyền này và xin quyền runtime trước khi gọi `start()` (ví dụ qua `ActivityResultContracts.RequestPermission()`):

```xml
<uses-permission android:name="android.permission.RECORD_AUDIO" />
```

```kotlin
import com.example.vad.RealtimeVad
import com.example.vad.RealtimeVadException
import com.example.vad.VadEvent
import com.example.vad.VadFrameListener

// Create once for the host lifecycle.
val realtime = RealtimeVad(context, object : VadFrameListener {
    override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long, validSamples: Int) {
        // Chuyển cập nhật giao diện sang main thread.
    }
    override fun onError(error: Throwable) {
        val code = (error as? RealtimeVadException)?.code
        // Report the error to the host.
    }
    override fun onStopped() {
        // Complete any open speech segment and notify the host.
    }
})

// After permission is granted, when the user presses Start:
try {
    realtime.start()
} catch (error: RealtimeVadException) {
    // Handle error.code (the start was rejected).
}
```

Khi người dùng bấm Dừng hoặc ứng dụng ra nền, gọi `realtime.stop()`. Khi host không còn sử dụng đối tượng, gọi `realtime.close()`. Các tham số cấu hình hysteresis của `RealtimeVad` có cùng tên và mặc định như `VadEventDetector`.

`start()` bất đồng bộ, và mỗi lần start được chấp nhận có đúng một `onStopped()`, kể cả lỗi trong lúc khởi tạo. `stop()` yêu cầu dừng bình thường, xử lý hết PCM đã nhận và đệm frame cuối theo hợp đồng. `close()` cũng dừng bất đồng bộ và cấm start về sau. Chờ `onStopped()` trước khi mở recorder khác cần độc quyền microphone. Start khi đang chạy/đang dừng, hoặc sau close, ném `RealtimeVadException` đồng bộ. Có thể start phiên mới từ `onStopped()`; phiên mới đợi callback phiên trước hoàn tất. Không chờ đồng bộ callback từ bên trong callback.

`VadFrameListener` bổ sung `validSamples` (1..512), số mẫu 16 kHz trước khi đệm zero cho frame cuối. Tính thời lượng bằng cách cộng số mẫu này rồi chia 16000. Sau resample, tổng số mẫu là `ceil(N × 16000 / Fs)` khi dừng bình thường. Xác suất và sự kiện vẫn được tính trên đủ 512 mẫu của model. Host chỉ cần xác suất, sự kiện và thời gian xử lý có thể tiếp tục dùng `VadListener.onFrame(probability, event, processingTimeNanos)`. SDK gọi một callback cho mỗi frame.

`onFrame` chạy trên worker inference; `onError` và `onStopped` chạy trên worker capture. `processingTimeNanos` đo inference model và hysteresis, chưa gồm thời gian thu mic, resample, chờ queue và xử lý callback. Callback cần trả về nhanh và chuyển cập nhật UI sang main thread. SDK chỉ thu microphone, không lấy playback audio focus. Host tự quản lý foreground/lifecycle và audio focus. Nếu chính sách host cần ngắt do mất focus, gọi `interruptForAudioFocusLoss()`; đây là kết thúc lỗi, host quyết định có start lại.

Lỗi realtime có `RealtimeVadException.code`: `CLOSED`, `ALREADY_RUNNING`, `INVALID_CONFIGURATION`, `PERMISSION_DENIED`, `MIC_UNAVAILABLE`, `MIC_UNVERIFIED`, `MIC_SILENCED`, `AUDIO_ROUTE_CHANGED`, `AUDIO_READ_FAILED`, `QUEUE_OVERFLOW`, `MODEL_FAILED`, `CALLBACK_FAILED`, `AUDIO_FOCUS_LOST`, `INTERNAL_ERROR`. Lỗi khi start, gồm thiếu quyền, có thể ném đồng bộ; lỗi trong phiên gọi `onError` trước `onStopped`. Host chịu trách nhiệm xin `RECORD_AUDIO` và xử lý từ chối/thu hồi quyền. Phát hiện mic bị ngắt phụ thuộc khả năng quan sát của Android; SDK không suy luận mic bị chiếm chỉ từ PCM toàn số 0.

`MIC_UNVERIFIED` phân biệt trường hợp Android 10+ chưa xác minh được capture sau 2 giây hoặc mất cấu hình thu giữa phiên với `MIC_UNAVAILABLE` khi mic không mở được, dừng thu hoặc không có mẫu. Host dùng `MIC_SILENCED` khi Android báo mic bị chặn hoặc mute hệ thống.

## Kiểm tra tích hợp

- Cài APK mẫu từ CI trên thiết bị Android mục tiêu, cấp quyền mic, bật chế độ máy bay và thử nói/im lặng, dừng, bắt đầu lại và đưa app ra nền.
- Build host sử dụng một trong hai cách tích hợp ở trên trên môi trường build đã chuẩn bị. Kiểm tra phiên bản runtime và ABI phù hợp thiết bị. Thử cả bản release với R8 nếu host bật minify (AAR kèm consumer rules bảo vệ ONNX Runtime JNI).
- Kiểm tra xử lý frame, mic bị từ chối/gián đoạn, giải phóng tài nguyên và hoạt động offline trong host thật. SDK trả xác suất/sự kiện VAD; host quản lý dữ liệu audio và yêu cầu riêng tư của ứng dụng.

Các bước trên cần được xác nhận trên CI và thiết bị thật cho phiên bản alpha này. Xem [roadmap](roadmap.md) và [ghi chú phát hành](releases.md) để theo dõi nghiệm thu.
