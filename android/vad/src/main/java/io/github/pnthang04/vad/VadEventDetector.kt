package io.github.pnthang04.vad

/** Event emitted when speech state changes. */
public sealed class VadEvent {
    /** Minimum consecutive speech frames reached. */
    public data object SpeechStart : VadEvent()
    /** Minimum consecutive silence frames reached. */
    public data object SpeechEnd : VadEvent()
}

/**
 * Deterministic hysteresis detector consuming one probability per 32 ms frame.
 * Thresholds must be finite, between 0 and 1, with end <= start; frame counts must be positive.
 * Calls are serialized internally; feed probabilities in chronological order.
 */
public class VadEventDetector(
    private val startThreshold: Float = 0.5f,
    private val endThreshold: Float = 0.35f,
    private val minSpeechFrames: Int = 3,
    private val minSilenceFrames: Int = 10,
) {
    init {
        require(startThreshold in 0f..1f && endThreshold in 0f..startThreshold) { "Invalid hysteresis thresholds" }
        require(minSpeechFrames > 0 && minSilenceFrames > 0) { "Frame counts must be positive" }
    }
    /** Uses the thresholds and frame counts of [config]. */
    public constructor(config: VadConfig) :
        this(config.startThreshold, config.endThreshold, config.minSpeechFrames, config.minSilenceFrames)

    private var speech = false
    private var count = 0

    /**
     * Consumes a finite probability in 0..1 and returns a transition or null.
     * @throws IllegalArgumentException if the probability is non-finite or out of range.
     */
    @Synchronized
    public fun feed(probability: Float): VadEvent? {
        require(probability.isFinite() && probability in 0f..1f) { "Probability must be finite and in 0..1" }
        val qualifies = if (speech) probability < endThreshold else probability >= startThreshold
        count = if (qualifies) count + 1 else 0
        val limit = if (speech) minSilenceFrames else minSpeechFrames
        if (count < limit) return null
        count = 0
        speech = !speech
        return if (speech) VadEvent.SpeechStart else VadEvent.SpeechEnd
    }
    /** Returns the detector to initial silence state. */
    @Synchronized
    public fun reset(): Unit {
        speech = false
        count = 0
    }
}
