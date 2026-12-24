package io.github.pnthang04.vad.sample

import java.util.Locale
import java.util.concurrent.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

private const val FRAME_NANOS = FRAME_SAMPLES * 1_000_000_000L / SAMPLE_RATE

/** Clock and process counters, replaced in JVM tests. */
internal interface CheckPlatform {
    fun nanoTime(): Long
    fun sleep(nanos: Long)
    fun cpuMillis(): Long
    fun memoryKiB(): Long
}

internal interface CheckModel : AutoCloseable {
    fun process(frame: FloatArray): Float
    fun reset()
}

internal data class Timing(val p50: Long, val p95: Long, val p99: Long, val max: Long) {
    companion object {
        /** Nearest-rank percentiles. */
        fun of(nanos: LongArray): Timing {
            require(nanos.isNotEmpty())
            val sorted = nanos.sortedArray()
            fun rank(share: Double) = sorted[ceil(share * sorted.size).toInt() - 1]
            return Timing(rank(0.50), rank(0.95), rank(0.99), sorted.last())
        }
    }
}

internal data class DeviceCheckResult(
    val loadNanos: Long,
    val maxDifference: Float,
    val burst: Timing,
    val paced: Timing,
    val pacedFrames: Int,
    val lateFrames: Int,
    val cpuPercent: Double,
    val memoryGrowthKiB: Long,
) {
    // Limits proposed in docs/roadmap.md. CPU uses the limit for entry-level phones.
    val matchesReference get() = maxDifference < 1e-3f
    val fastEnough get() = paced.p95 < 5_000_000L
    val keepsUp get() = lateFrames == 0
    val lightOnCpu get() = cpuPercent <= 25.0
    val lightOnMemory get() = memoryGrowthKiB <= 100 * 1024L
    val passed get() = matchesReference && fastEnough && keepsUp && lightOnCpu && lightOnMemory
}

/**
 * Measures the model on this device without the microphone.
 *
 * The first pass compares every probability with the reference. The burst pass runs without pauses. The
 * paced pass delivers one frame every 32 ms like a microphone, because phones lower the CPU clock between
 * frames and the burst figures alone would look too good.
 */
internal class DeviceCheck(
    private val platform: CheckPlatform,
    private val frames: List<FloatArray>,
    private val expected: FloatArray,
    private val burstFrames: Int = 1000,
    private val pacedFrames: Int = 938, // 30 seconds
    private val openModel: () -> CheckModel,
) {
    @Volatile private var cancelled = false

    init {
        require(frames.isNotEmpty() && frames.size == expected.size)
        require(burstFrames > 0 && pacedFrames > 0)
    }

    fun cancel() {
        cancelled = true
    }

    /** Blocks for about [pacedFrames] frames. Throws [CancellationException] after [cancel]. */
    fun run(progress: (percent: Int) -> Unit = {}): DeviceCheckResult {
        val memoryBefore = platform.memoryKiB()
        val opening = platform.nanoTime()
        openModel().use { model ->
            val load = platform.nanoTime() - opening
            var difference = 0f
            frames.forEachIndexed { index, frame ->
                stopIfCancelled()
                difference = max(difference, abs(model.process(frame) - expected[index]))
            }
            progress(2)

            model.reset()
            val burst = LongArray(burstFrames) { index ->
                stopIfCancelled()
                timed(model, index)
            }
            progress(5)

            model.reset()
            var late = 0
            val started = platform.nanoTime()
            val cpuBefore = platform.cpuMillis()
            val paced = LongArray(pacedFrames) { index ->
                val due = started + index * FRAME_NANOS
                while (true) {
                    stopIfCancelled()
                    val remaining = due - platform.nanoTime()
                    if (remaining <= 0) break
                    platform.sleep(remaining)
                }
                val cost = timed(model, index)
                if (platform.nanoTime() > due + FRAME_NANOS) late++
                if (index % 31 == 0) progress(5 + 95 * index / pacedFrames)
                cost
            }
            // Include the idle remainder of the last frame, so that the share covers whole frames.
            val wall = max(platform.nanoTime() - started, pacedFrames * FRAME_NANOS)
            val cpu = platform.cpuMillis() - cpuBefore
            val memory = platform.memoryKiB() - memoryBefore
            progress(100)
            return DeviceCheckResult(
                load, difference, Timing.of(burst), Timing.of(paced), pacedFrames, late,
                100.0 * cpu * 1_000_000 / wall, memory,
            )
        }
    }

    private fun timed(model: CheckModel, index: Int): Long {
        val start = platform.nanoTime()
        model.process(frames[index % frames.size])
        return platform.nanoTime() - start
    }

    private fun stopIfCancelled() {
        if (cancelled) throw CancellationException()
    }
}

/** Splits a mono 16-bit WAV with a 44-byte header into frames, padding the last one with zeros. */
internal fun wavFrames(wav: ByteArray): List<FloatArray> {
    val header = 44
    require(wav.size > header && String(wav, 36, 4, Charsets.US_ASCII) == "data") { "Unexpected WAV layout" }
    val samples = (wav.size - header) / 2
    return List((samples + FRAME_SAMPLES - 1) / FRAME_SAMPLES) { frame ->
        FloatArray(FRAME_SAMPLES) { index ->
            val sample = frame * FRAME_SAMPLES + index
            val at = header + sample * 2
            if (sample < samples) ((wav[at + 1].toInt() shl 8) or (wav[at].toInt() and 0xff)) / 32768f else 0f
        }
    }
}

/** Facts that affect the figures. No identifier of the device or its owner is included. */
internal data class DeviceFacts(
    val phone: String,
    val chip: String?,
    val android: String,
    val abi: String,
    val cores: Int,
    val appVersion: String,
    val powerSaving: Boolean,
)

private val vietnamese = Locale.forLanguageTag("vi-VN")

/** Plain text that can be read on screen and pasted into an issue. */
internal fun deviceReport(facts: DeviceFacts, result: DeviceCheckResult): String {
    fun number(value: Double, digits: Int = 2) = String.format(vietnamese, "%.${digits}f", value)
    fun ms(nanos: Long) = number(nanos / 1e6)
    fun verdict(ok: Boolean) = if (ok) "Đạt" else "CHƯA ĐẠT"
    fun row(timing: Timing) =
        "p50 ${ms(timing.p50)} · p95 ${ms(timing.p95)} · p99 ${ms(timing.p99)} · tối đa ${ms(timing.max)} ms"
    return listOf(
        "KẾT QUẢ: ${verdict(result.passed)}",
        "",
        "Máy: ${facts.phone}",
        "Chip: ${facts.chip ?: "không rõ"} · ${facts.cores} nhân · ${facts.abi}",
        "Android: ${facts.android}",
        "Phiên bản app: ${facts.appVersion}",
        "Tiết kiệm pin: ${if (facts.powerSaving) "bật" else "tắt"}",
        "",
        "Khớp bản tham chiếu: ${verdict(result.matchesReference)}",
        "  lệch tối đa ${String.format(Locale.ROOT, "%.1e", result.maxDifference)}, cần dưới 1e-3",
        "Tốc độ đúng nhịp mic: ${verdict(result.fastEnough)}",
        "  ${row(result.paced)}, cần p95 dưới 5 ms",
        "Theo kịp thời gian thực: ${verdict(result.keepsUp)}",
        "  ${result.lateFrames} trên ${result.pacedFrames} frame bị trễ",
        "CPU: ${verdict(result.lightOnCpu)}",
        "  ${number(result.cpuPercent, 1)}% một nhân, cần tối đa 25%",
        "RAM tăng thêm: ${verdict(result.lightOnMemory)}",
        "  ${number(result.memoryGrowthKiB / 1024.0, 1)} MiB, cần tối đa 100 MiB",
        "",
        "Nạp model: ${ms(result.loadNanos)} ms",
        "Chạy liên tục: ${row(result.burst)}",
        "",
        "Chưa đo: thu mic, pin và nhiệt độ.",
    ).joinToString("\n")
}
