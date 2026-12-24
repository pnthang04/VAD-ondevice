package io.github.pnthang04.vad

private const val FRAME_SAMPLES = 512
private const val SAMPLES_PER_MS = 16

/** Why an [Utterance] was completed. */
public enum class UtteranceEnd {
    /** The speaker was silent for the configured end-of-turn duration. */
    SILENCE,

    /** The maximum length was reached. Speech continues in the next utterance without a gap. */
    MAX_LENGTH,

    /** The stream finished while speech was still active. */
    STREAM_END,
}

/**
 * One spoken turn, ready for speech recognition.
 * @property samples Mono 16 kHz audio in [-1, 1], owned by the receiver.
 * @property startSample Position of the first sample since the stream started.
 * @property end Reason for completing the utterance.
 */
public class Utterance internal constructor(
    public val samples: FloatArray,
    public val startSample: Long,
    public val end: UtteranceEnd,
) {
    /** Position after the last sample since the stream started. */
    public val endSample: Long get() = startSample + samples.size
}

/**
 * Durations for [UtteranceSegmenter], rounded up to whole 32 ms frames.
 * @property preRollMs Audio kept before the first speech frame, so word onsets are not clipped.
 * @property postRollMs Audio kept after the last speech frame.
 * @property endSilenceMs Silence that completes a turn. Shorter pauses stay in the same utterance.
 * @property maxDurationMs Upper bound for one utterance, which also bounds memory use.
 * @throws IllegalArgumentException if a value is out of range.
 */
public class UtteranceConfig(
    public val preRollMs: Int = 256,
    public val postRollMs: Int = 192,
    public val endSilenceMs: Int = 1280,
    public val maxDurationMs: Int = 30_000,
) {
    init {
        require(preRollMs in 0..5_000 && postRollMs in 0..5_000) { "Padding must be in 0..5000 ms" }
        require(endSilenceMs in 32..10_000) { "End silence must be in 32..10000 ms" }
        require(maxDurationMs in 1_000..300_000) { "Maximum duration must be in 1000..300000 ms" }
    }
}

/**
 * Collects the audio of each spoken turn from frames and their speech probabilities.
 * Utterances are ordered, never overlap and are bounded in length. Calls are serialized internally.
 * @param vad Speech thresholds. [UtteranceConfig.endSilenceMs] replaces its silence duration.
 */
public class UtteranceSegmenter(
    private val vad: VadConfig = VadConfig.DEFAULT,
    config: UtteranceConfig = UtteranceConfig(),
) {
    private val preRoll = frames(config.preRollMs)
    private val postRoll = frames(config.postRollMs)
    private val maxFrames = frames(config.maxDurationMs)
    private val detector = VadEventDetector(
        vad.startThreshold, vad.endThreshold, vad.minSpeechFrames, frames(config.endSilenceMs),
    )

    // Contiguous audio that ends at the newest frame: history while idle, the turn while speaking.
    private val buffer = ArrayDeque<FloatArray>()
    private var position = 0L
    private var voicedFrames = 0
    private var active = false

    /** True from the confirmed start of a turn until its silence is confirmed. */
    public val speaking: Boolean
        @Synchronized get() = active

    /**
     * Adds the next frame in chronological order and returns an utterance when one completes.
     * After [UtteranceEnd.MAX_LENGTH] the turn stays active. A remainder without speech is dropped,
     * so use [speaking] to observe the end of such a turn.
     * @param frame 512 samples at 16 kHz. The audio is copied.
     * @param probability Speech probability of the frame, in 0..1.
     * @param validSamples Samples before zero padding, in 1..512. Only the last frame can be partial.
     */
    @Synchronized
    @JvmOverloads
    public fun feed(frame: FloatArray, probability: Float, validSamples: Int = FRAME_SAMPLES): Utterance? {
        require(frame.size == FRAME_SAMPLES) { "Expected $FRAME_SAMPLES samples" }
        require(validSamples in 1..FRAME_SAMPLES) { "Valid samples must be in 1..$FRAME_SAMPLES" }
        val event = detector.feed(probability)
        buffer.addLast(frame.copyOf(validSamples))
        position += validSamples
        when {
            event === VadEvent.SpeechStart -> {
                active = true
                voicedFrames = buffer.size
            }
            event === VadEvent.SpeechEnd -> {
                active = false
                return take(UtteranceEnd.SILENCE)
            }
            active -> if (probability >= vad.endThreshold) voicedFrames = buffer.size
            else -> trimHistory(preRoll + vad.minSpeechFrames - 1)
        }
        return if (active && buffer.size >= maxFrames) take(UtteranceEnd.MAX_LENGTH) else null
    }

    /** Completes the stream, returns an open utterance if there is one, and resets the segmenter. */
    @Synchronized
    public fun finish(): Utterance? {
        val utterance = if (active) take(UtteranceEnd.STREAM_END) else null
        reset()
        return utterance
    }

    /** Discards buffered audio and returns to the start of a new stream. */
    @Synchronized
    public fun reset() {
        detector.reset()
        buffer.clear()
        position = 0
        voicedFrames = 0
        active = false
    }

    private fun trimHistory(limit: Int) {
        while (buffer.size > limit) buffer.removeFirst()
    }

    private fun take(end: UtteranceEnd): Utterance? {
        val start = position - buffer.sumOf { it.size }
        val count = when {
            voicedFrames == 0 -> 0
            end == UtteranceEnd.MAX_LENGTH -> buffer.size
            else -> minOf(buffer.size, voicedFrames + postRoll)
        }
        val taken = List(count) { buffer.removeFirst() }
        voicedFrames = 0
        // Unused silence can still be the pre-roll of the next turn.
        trimHistory(preRoll + vad.minSpeechFrames - 1)
        if (count == 0) return null
        val samples = FloatArray(taken.sumOf { it.size })
        var offset = 0
        for (part in taken) {
            part.copyInto(samples, offset)
            offset += part.size
        }
        return Utterance(samples, start, end)
    }

    private fun frames(milliseconds: Int): Int =
        (milliseconds * SAMPLES_PER_MS + FRAME_SAMPLES - 1) / FRAME_SAMPLES
}
