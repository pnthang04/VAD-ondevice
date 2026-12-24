package io.github.pnthang04.vad.sample

import io.github.pnthang04.vad.VadConfig
import io.github.pnthang04.vad.VadEvent

internal const val FRAME_SAMPLES = 512
internal const val SAMPLE_RATE = 16_000
internal const val HISTORY_SECONDS = 10
private const val HISTORY_SAMPLES = SAMPLE_RATE * HISTORY_SECONDS
private const val HISTORY_FRAMES = HISTORY_SAMPLES / FRAME_SAMPLES + 1
private const val RECENT_SEGMENTS = 8

enum class Sensitivity(val config: VadConfig, val label: Int) {
    DEFAULT(VadConfig.DEFAULT, R.string.default_mode),
    SENSITIVE(VadConfig.SENSITIVE, R.string.sensitive_mode),
    PRECISE(VadConfig.PRECISE, R.string.precise_mode);

    val start: Float get() = config.startThreshold
    val end: Float get() = config.endThreshold
    val speechFrames: Int get() = config.minSpeechFrames
    val silenceFrames: Int get() = config.minSilenceFrames
}

internal data class SpeechSegment(val start: Long, val end: Long) {
    val duration: Long get() = end - start
}

internal data class SessionSnapshot(
    val elapsed: Long,
    val speaking: Boolean,
    val processingNanos: Long,
    val totalSpeech: Long,
    val segments: List<SpeechSegment>,
    val timestamps: LongArray,
    val probabilities: FloatArray,
)

// One writer per stream. Readers take a consistent snapshot without holding the lock while drawing.
internal class SessionStats(private val sensitivity: Sensitivity) {
    private val timestamps = LongArray(HISTORY_FRAMES)
    private val probabilities = FloatArray(HISTORY_FRAMES)
    private val segments = ArrayDeque<SpeechSegment>(RECENT_SEGMENTS)
    private var head = 0
    private var size = 0
    private var elapsed = 0L
    private var processingNanos = 0L
    private var speechStart: Long? = null
    private var silenceStart: Long? = null
    private var closedSpeech = 0L
    private var finished = false

    @Synchronized
    fun add(probability: Float, event: VadEvent?, nanos: Long, samples: Int = FRAME_SAMPLES) {
        if (finished) return
        val frameStart = elapsed
        elapsed += samples
        processingNanos = nanos
        timestamps[head] = elapsed
        probabilities[head] = probability
        head = (head + 1) % HISTORY_FRAMES
        size = minOf(size + 1, HISTORY_FRAMES)

        // Hold possible trailing silence out of the live total until the
        // detector confirms the end or the probability recovers.
        if (speechStart != null) {
            silenceStart = if (probability < sensitivity.end) silenceStart ?: frameStart else null
        }

        // The event confirms a run of qualifying frames. Use the beginning of that run.
        when (event) {
            VadEvent.SpeechStart -> speechStart =
                (frameStart - (sensitivity.speechFrames - 1) * FRAME_SAMPLES).coerceAtLeast(0L)
            VadEvent.SpeechEnd -> closeSegment(silenceStart ?: frameStart)
            null -> Unit
        }
    }

    @Synchronized
    fun finish() {
        closeSegment(elapsed)
        finished = true
    }

    @Synchronized
    fun snapshot(): SessionSnapshot {
        val oldest = (head - size + HISTORY_FRAMES) % HISTORY_FRAMES
        val start = speechStart
        return SessionSnapshot(
            elapsed, start != null, processingNanos,
            closedSpeech + (start?.let { (silenceStart ?: elapsed) - it } ?: 0L),
            segments.toList().asReversed(),
            LongArray(size) { timestamps[(oldest + it) % HISTORY_FRAMES] },
            FloatArray(size) { probabilities[(oldest + it) % HISTORY_FRAMES] },
        )
    }

    private fun closeSegment(end: Long) {
        val start = speechStart ?: return
        val segment = SpeechSegment(start, end.coerceAtLeast(start))
        if (segments.size == RECENT_SEGMENTS) segments.removeAt(0)
        segments.addLast(segment)
        closedSpeech += segment.duration
        speechStart = null
        silenceStart = null
    }
}
