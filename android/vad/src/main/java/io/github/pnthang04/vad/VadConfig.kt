package io.github.pnthang04.vad

/**
 * Hysteresis settings for 32 ms frames.
 * @property startThreshold Inclusive speech threshold, in 0..1.
 * @property endThreshold Exclusive silence threshold, in 0..startThreshold.
 * @property minSpeechFrames Positive number of consecutive speech frames that starts speech.
 * @property minSilenceFrames Positive number of consecutive silence frames that ends speech.
 * @throws IllegalArgumentException if a value is out of range.
 */
public class VadConfig(
    public val startThreshold: Float = 0.5f,
    public val endThreshold: Float = 0.35f,
    public val minSpeechFrames: Int = 3,
    public val minSilenceFrames: Int = 10,
) {
    init {
        require(startThreshold in 0f..1f && endThreshold in 0f..startThreshold) { "Invalid hysteresis thresholds" }
        require(minSpeechFrames > 0 && minSilenceFrames > 0) { "Frame counts must be positive" }
    }

    public companion object {
        /** Balanced settings that keep speech active for 320 ms after the last speech frame. */
        @JvmField public val DEFAULT: VadConfig = VadConfig()

        /**
         * Fewer false alarms and a faster end, at the cost of missing more quiet speech.
         * Pair with the pre-roll of [UtteranceSegmenter] to keep the beginning of words.
         */
        @JvmField public val PRECISE: VadConfig = VadConfig(0.8f, 0.65f, 3, 4)

        /** Misses the least speech and accepts more false alarms. */
        @JvmField public val SENSITIVE: VadConfig = VadConfig(0.25f, 0.15f, 3, 15)
    }
}
