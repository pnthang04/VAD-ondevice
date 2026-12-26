# Tích hợp SDK Android

Thư viện VAD chạy tại chỗ trên thiết bị, yêu cầu Android API 24 trở lên. API công khai nằm trong package `io.github.pnthang04.vad`. Đầu vào lõi là audio mono 16 kHz. Realtime tự thu PCM16 mono, ưu tiên 16 kHz rồi thử 48 kHz và 44,1 kHz, có FIR resample nội bộ. SDK ưu tiên nguồn `VOICE_RECOGNITION` ở cả ba tần số, sau đó thử lại với nguồn `MIC`. Cấu hình Android hiện tại dùng compileSdk 35, Kotlin 2.1.21 và JVM 17.

## Cài SDK

Kho Maven công khai nằm trên GitHub Pages, không cần tài khoản hay token. Mỗi phiên bản lấy từ [GitHub Releases](https://github.com/pnthang04/VAD-ondevice/releases) và được đối chiếu SHA-256 khi dựng kho.

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://pnthang04.github.io/VAD-ondevice/maven")
            content { includeGroup("io.github.pnthang04.vad") }
        }
    }
}
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("io.github.pnthang04.vad:vad:1.4.0-alpha.1")
}
```

Metadata Maven khai báo ONNX Runtime Android để Gradle tự tải. Muốn dùng bản chưa phát hành, tải artifact `vad-maven` của một lượt **Android and reference tests** thành công, giải nén cạnh `settings.gradle.kts` rồi đổi `url` thành `uri(rootDir.resolve("vad-maven"))`.

## Nhận nguyên câu nói

`VadUtteranceListener` trả audio của từng lượt nói, phù hợp để đưa vào nhận dạng giọng nói:

```kotlin
val vad = RealtimeVad(context, object : VadUtteranceListener {
    override val utteranceConfig = UtteranceConfig(
        preRollMs = 256,        // giữ lại trước tiếng nói đầu tiên, tránh cụt âm đầu
        postRollMs = 192,       // giữ lại sau tiếng nói cuối
        endSilenceMs = 1280,    // im lặng bao lâu thì coi là nói xong
        maxDurationMs = 30_000, // trần độ dài một câu
    )
    override fun onUtterance(utterance: Utterance) {
        // utterance.samples: FloatArray mono 16 kHz trong [-1, 1], thuộc về bạn.
    }
    override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) = Unit
    override fun onError(error: Throwable) = Unit
    override fun onStopped() = Unit
}, VadConfig.DEFAULT)
```

- `onUtterance` chạy trên luồng inference. Trả về nhanh và chuyển việc nhận dạng sang luồng khác, nếu không hàng đợi mic sẽ tràn.
- `utterance.end` cho biết lý do kết thúc: `SILENCE`, `MAX_LENGTH` (phần nói tiếp theo nằm ở câu kế, không mất mẫu) hoặc `STREAM_END` khi gọi `stop()`. Nếu mic bị gián đoạn, câu đang dở bị bỏ.
- `endSilenceMs` ngắn thì phản hồi nhanh nhưng dễ ngắt lời. Trên 255 mẫu tiếng Việt với khoảng nghỉ mô phỏng, 800 ms cắt ngang 52% số lượt còn nói dở, 1.280 ms cắt ngang 22%. [Chi tiết](evaluation.md)
- Có sẵn audio thì dùng `UtteranceSegmenter` trực tiếp: gọi `feed(frame, probability)` cho từng frame và `finish()` khi hết luồng.
- Một listener có thể triển khai cả `VadFrameListener` và `VadUtteranceListener`.

## Chọn cấu hình

| Cấu hình | Ngưỡng | Giữ im lặng | Khi nào dùng |
|---|---|---:|---|
| `VadConfig.DEFAULT` | 0,50 / 0,35 | 320 ms | Cân bằng, bỏ sót ít |
| `VadConfig.PRECISE` | 0,80 / 0,65 | 128 ms | Báo nhầm gây phiền, ví dụ bật máy theo giọng nói |
| `VadConfig.SENSITIVE` | 0,25 / 0,15 | 480 ms | **Đứng trước nhận dạng giọng nói**, hoặc khi không được bỏ sót tiếng nói nhỏ |

`UtteranceConfig.endSilenceMs` thay cho thời gian giữ im lặng khi gom câu. Số đo của từng cấu hình nằm ở [benchmarks.md](benchmarks.md).

Với nhận dạng tiếng Việt, `SENSITIVE` có tỷ lệ sai từ thấp hơn `DEFAULT` khi có nhạc, và vẫn chặn gần hết từ bị bịa lúc không ai nói. [Kết quả đo](benchmarks.md#tác-dụng-với-nhận-dạng-tiếng-việt)

### Tích hợp trực tiếp AAR

Nếu host dùng file dependency, tải AAR từ GitHub Releases vào `app/libs/`. Host cần tự khai báo ONNX Runtime cùng phiên bản và có `mavenCentral()` để resolve runtime. Ví dụ cho host Kotlin:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(files("libs/vad-1.4.0-alpha.1.aar"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
}
```

Nếu host Java dùng AAR trực tiếp, khai báo thêm `org.jetbrains.kotlin:kotlin-stdlib:2.1.21`. Đường dẫn AAR phải khớp tên file thực tế.

## Quyền mạng và telemetry

AAR chính thức `onnxruntime-android:1.32.0` khai báo hai quyền mạng và provider nội bộ `ai.onnxruntime.TelemetryInitializer` với `android:exported="false"`. Khi Android gọi `onCreate()`, provider nạp thư viện native `onnxruntime` và tạo `HttpClient` với application context để hỗ trợ 1DS. Phương thức này không trực tiếp gửi yêu cầu HTTP. Theo Microsoft, 1DS bật mặc định trong bản chính thức và có thể gửi sự kiện chẩn đoán qua HTTPS đến Microsoft. Tài liệu xác nhận metadata tùy chỉnh của model ONNX không được tải lên qua 1DS. Các mô tả này không phải kết quả đo lưu lượng của app mẫu. [Mã provider](https://github.com/microsoft/onnxruntime/blob/v1.32.0/java/src/main/android-telemetry/java/ai/onnxruntime/TelemetryInitializer.java), [chính sách ORT 1.32.0](https://github.com/microsoft/onnxruntime/blob/v1.32.0/docs/Privacy.md).

Manifest của VAD AAR mang chỉ thị `tools:node="remove"` theo đúng tên lớp provider. Chỉ thị này không có `tools:selector` vì bước dọn manifest cuối của AGP có thể giữ lại nút remove có selector. `tools:ignore="MissingClass"` chỉ áp dụng cho nút chỉ thị, vốn không khai báo component để chạy. CI kiểm tra chỉ thị trong AAR và kiểm tra provider vắng mặt trong APK debug dùng project dependency lẫn APK release dùng Maven AAR. [Quy tắc hợp nhất manifest](https://developer.android.com/build/manage-manifests), [mã dọn chỉ thị của AGP](https://android.googlesource.com/platform/tools/base/+/studio-main/build-system/manifest-merger/src/main/java/com/android/manifmerger/ToolsInstructionsCleaner.java).

SDK đặt `ORT_DISABLE_TELEMETRY=1` trước khi khởi tạo ORT trên Android và gọi `setTelemetry(false)` trước mỗi session. Theo Microsoft, biến môi trường đặt trước khởi tạo ngăn tạo uploader, sự kiện và mã thiết bị lưu lâu dài của 1DS trong tiến trình. Lời gọi API chỉ tắt sự kiện không thiết yếu. Nếu host gọi ORT trực tiếp, host phải đặt `android.system.Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)` trước mọi lần khởi tạo ORT và duy trì telemetry tắt. [Cách tắt telemetry của ORT](https://github.com/microsoft/onnxruntime/blob/v1.32.0/docs/Privacy.md#disabling-telemetry).

Với host chạy offline hoàn toàn, thêm chỉ thị loại quyền mạng trong manifest app để bao phủ mọi dependency, kể cả `uses-permission-sdk-23`. Kiểm tra manifest hợp nhất bằng Android Lint và APK cuối bằng aapt.

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
    <uses-permission-sdk-23 android:name="android.permission.INTERNET" tools:node="remove" />
    <uses-permission-sdk-23 android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
</manifest>
```

Host có chức năng cần kết nối mạng tự khai báo và quản lý quyền tương ứng. Xem [chính sách telemetry ORT 1.32.0](https://github.com/microsoft/onnxruntime/blob/v1.32.0/docs/Privacy.md) và [quy tắc hợp nhất manifest](https://developer.android.com/build/manage-manifests).

## Đóng gói model

Gradle kiểm SHA-256 hai file model theo [spec](spec.md#model-onnx) trước khi build. Tên, kiểu và shape tensor của model riêng được kiểm khi nạp; host cần tự xác minh hash của model tùy chỉnh trước khi cung cấp cho SDK.

Model Silero FP32 chuyên biệt 16 kHz đã được đóng gói trong AAR tại `assets/silero_vad.onnx` và được merge vào assets của ứng dụng khi build. `RealtimeVad` mặc định dùng asset này. Có thể dùng model tương thích riêng bằng tham số `modelAsset` của `RealtimeVad` hoặc `SileroVad.fromAsset(assets, name)`. Constructor `SileroVad(modelPath)` nhận đường dẫn file cục bộ. Giữ các notice trong `assets/licenses/` khi phân phối và xem [giấy phép bên thứ ba](third-party-licenses.md).

## Xử lý frame trực tiếp

Mỗi frame là đúng 512 mẫu float32 mono ở 16 kHz, hữu hạn và trong `[-1, 1]`, tương đương 32 ms. Caller phải resample dữ liệu nguồn trước, giữ nguyên thứ tự thời gian và không sửa mảng trong lúc gọi. Với PCM16 signed little-endian, chuẩn hóa mỗi mẫu bằng `sample / 32768f`. Không đưa byte PCM thô trực tiếp vào API.

```kotlin
import android.content.Context
import io.github.pnthang04.vad.SileroVad
import io.github.pnthang04.vad.VadEvent
import io.github.pnthang04.vad.VadEventDetector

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
import io.github.pnthang04.vad.RealtimeVad
import io.github.pnthang04.vad.RealtimeVadException
import io.github.pnthang04.vad.VadEvent
import io.github.pnthang04.vad.VadFrameListener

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

`start()` bất đồng bộ, và mỗi lần start được chấp nhận có đúng một `onStopped()`, kể cả lỗi trong lúc khởi tạo. `stop()` yêu cầu dừng bình thường, xử lý hết PCM đã nhận và đệm frame cuối theo hợp đồng. `close()` cũng dừng bất đồng bộ và cấm start về sau. Nếu lỗi đọc microphone đã xảy ra và host gọi stop/close đồng thời, SDK vẫn gọi `onError()` trước `onStopped()`. Chờ `onStopped()` trước khi mở recorder khác cần độc quyền microphone. Start khi đang chạy/đang dừng, hoặc sau close, ném `RealtimeVadException` đồng bộ. Có thể start phiên mới từ `onStopped()`; phiên mới đợi callback phiên trước hoàn tất. Không chờ đồng bộ callback từ bên trong callback.

`VadFrameListener` bổ sung `validSamples` (1..512), số mẫu 16 kHz trước khi đệm zero cho frame cuối. Tính thời lượng bằng cách cộng số mẫu này rồi chia 16000. Sau resample, tổng số mẫu là `ceil(N × 16000 / Fs)` khi dừng bình thường. Xác suất và sự kiện vẫn được tính trên đủ 512 mẫu của model. Host chỉ cần xác suất, sự kiện và thời gian xử lý có thể tiếp tục dùng `VadListener.onFrame(probability, event, processingTimeNanos)`. SDK gọi một callback cho mỗi frame.

Host cần lưu bản ghi thì triển khai thêm `VadAudioListener.onAudio(frame, validSamples)`. SDK gọi hàm này trước `onFrame` của cùng frame, với đúng 512 mẫu 16 kHz mà model nhận. Mảng được dùng lại, nên hãy chép phần cần giữ. Để thu khi tắt màn hình, chạy `RealtimeVad` trong foreground service loại `microphone`; Android sẽ tắt tiếng mic của ứng dụng nền không có service này.

Để phân tích âm thanh không đến từ mic, chẳng hạn một tệp đã giải mã, dùng `PcmFrameAssembler(sourceRate) { frame, validSamples -> … }`. Lớp này nhận PCM16 mono từ 16 kHz trở lên và phát ra các frame cho `SileroVad.process`, qua cùng bộ lọc mà `RealtimeVad` dùng.

`onFrame` chạy trên worker inference; `onError` và `onStopped` chạy trên worker capture. `processingTimeNanos` đo inference model và hysteresis, chưa gồm thời gian thu mic, resample, chờ queue và xử lý callback. Callback cần trả về nhanh và chuyển cập nhật UI sang main thread. SDK chỉ thu microphone, không lấy playback audio focus. Callback đang thực thi khi host yêu cầu ngắt focus hoặc queue tràn được phép hoàn tất trước onError. Callback chậm có thể gây lỗi QUEUE_OVERFLOW; host cần trả về nhanh để SDK giải phóng tài nguyên. Host tự quản lý foreground/lifecycle và audio focus. Nếu chính sách host cần ngắt do mất focus, gọi `interruptForAudioFocusLoss()`; đây là kết thúc lỗi, host quyết định có start lại.

Lỗi realtime có `RealtimeVadException.code`: `CLOSED`, `ALREADY_RUNNING`, `INVALID_CONFIGURATION`, `PERMISSION_DENIED`, `MIC_UNAVAILABLE`, `MIC_UNVERIFIED`, `MIC_SILENCED`, `AUDIO_ROUTE_CHANGED`, `AUDIO_READ_FAILED`, `QUEUE_OVERFLOW`, `MODEL_FAILED`, `CALLBACK_FAILED`, `AUDIO_FOCUS_LOST`, `INTERNAL_ERROR`. Lỗi khi start, gồm thiếu quyền, có thể ném đồng bộ; lỗi trong phiên gọi `onError` trước `onStopped`. Host chịu trách nhiệm xin `RECORD_AUDIO` và xử lý từ chối/thu hồi quyền. Phát hiện mic bị ngắt phụ thuộc khả năng quan sát của Android; SDK không suy luận mic bị chiếm chỉ từ PCM toàn số 0.

`MIC_UNVERIFIED` phân biệt trường hợp Android 10+ chưa xác minh được capture sau 2 giây hoặc mất cấu hình thu giữa phiên với `MIC_UNAVAILABLE` khi mic không mở được, dừng thu hoặc không có mẫu. Host dùng `MIC_SILENCED` khi Android báo mic bị chặn hoặc mute hệ thống.

## Host Java

Java truyền đầy đủ tham số constructor vì các giá trị mặc định thuộc API Kotlin. Ví dụ `new RealtimeVad(context, listener, "silero_vad.onnx", 0.5f, 0.35f, 3, 10)`. Để nạp asset cho API frame, dùng `SileroVad.Companion.fromAsset(context.getAssets(), "silero_vad.onnx")`. Java triển khai listener như interface thông thường. Với `VadFrameListener`, triển khai cả overload ba và bốn tham số nếu compiler yêu cầu; SDK gọi overload bốn tham số cho mỗi frame.

## Kiểm tra tích hợp

- Cài APK mẫu từ CI trên thiết bị Android mục tiêu, cấp quyền mic, bật chế độ máy bay và thử nói/im lặng, dừng, bắt đầu lại và đưa app ra nền.
- Build host sử dụng một trong hai cách tích hợp ở trên trên môi trường build đã chuẩn bị. Kiểm tra phiên bản runtime và ABI phù hợp thiết bị. Thử cả bản release với R8 nếu host bật minify (AAR kèm consumer rules bảo vệ ONNX Runtime JNI).
- Kiểm tra xử lý frame, mic bị từ chối/gián đoạn, giải phóng tài nguyên và hoạt động offline trong host thật. SDK trả xác suất/sự kiện VAD; host quản lý dữ liệu audio và yêu cầu riêng tư của ứng dụng.

Các bước trên cần được xác nhận trên CI và thiết bị thật cho phiên bản alpha này. Xem [roadmap](roadmap.md) và [ghi chú phát hành](releases.md) để theo dõi nghiệm thu.
