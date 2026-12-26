package io.github.pnthang04.vad

import kotlin.math.abs

private const val OUTPUT_RATE = 16000

/**
 * Converts mono PCM16 of any rate from 16 kHz up to the 16 kHz frames that [SileroVad] reads,
 * preserving sample timing across calls. Use it to analyze audio that does not come from [RealtimeVad].
 * Instances are stream-confined; call accept/finish serially from one thread.
 * @param sourceRate Sample rate of the input, at least 16000.
 * @param onFrame Receives 512 samples in [-1, 1] and how many of them come before zero padding.
 * The array is reused, so copy what you keep.
 */
public class PcmFrameAssembler(
    private val sourceRate: Int,
    private val onFrame: (FloatArray, Int) -> Unit,
) {
    init {
        require(sourceRate >= OUTPUT_RATE) { "Source rate must be at least $OUTPUT_RATE" }
    }

    private val frame = FloatArray(512)
    private var frameSize = 0
    private var remaining = sourceRate
    private val fir = if (sourceRate == OUTPUT_RATE) null else PolyphaseFir(sourceRate)

    /** Adds the first [count] samples and emits every frame that they complete. */
    public fun accept(samples: ShortArray, count: Int): Unit {
        require(count in 0..samples.size)
        val filter = fir
        if (filter == null) {
            for (i in 0 until count) emit(samples[i] / 32768f)
        } else {
            for (i in 0 until count) acceptFiltered(filter, samples[i])
        }
    }

    private fun acceptFiltered(filter: PolyphaseFir, sample: Short) {
        filter.append(sample)
        remaining -= OUTPUT_RATE
        if (remaining <= 0) {
            val carry = -remaining
            // Emit after a complete output period, at its start time. The
            // newest input sample is this far past the output time, in units
            // of 1/OUTPUT_RATE of a source sample.
            val lag = sourceRate - OUTPUT_RATE + carry
            remaining = sourceRate - carry
            emit(filter.sample(lag))
        }
    }

    private fun emit(sample: Float) {
        frame[frameSize++] = sample
        if (frameSize == frame.size) {
            frameSize = 0
            onFrame(frame, frame.size)
        }
    }

    /** Completes a partial output period with zeros, then pads the final frame. The instance can then be reused. */
    public fun finish(): Unit {
        val filter = fir
        if (filter != null) {
            if (remaining != sourceRate) {
                while (remaining > OUTPUT_RATE) acceptFiltered(filter, 0)
                acceptFiltered(filter, 0)
            }
            // Keep the stream duration (ceil(input samples * 16 kHz / sourceRate));
            // do not emit the delayed FIR tail beyond EOF.
            remaining = sourceRate
            filter.reset()
        }
        if (frameSize > 0) {
            java.util.Arrays.fill(frame, frameSize, frame.size, 0f)
            val validSamples = frameSize
            frameSize = 0
            onFrame(frame, validSamples)
        }
    }
}

/** Causal windowed-sinc FIR. Group delay is ceil(1.5 ms * sourceRate) source samples. */
private class PolyphaseFir(sourceRate: Int) {
    private val halfLength = ((sourceRate.toLong() * 3 + 1999) / 2000).toInt()
    private val tapCount = 2 * halfLength + 2
    // All 44.1 kHz phases lie on the 1/160 grid; integer ratios only use phase zero.
    // Interpolate adjacent phases for other rates to bound the coefficient memory.
    private val phaseCount = if (sourceRate % OUTPUT_RATE == 0) 1 else 160
    private val coefficients = Array(phaseCount + 1) { phase ->
        val fraction = phase.toDouble() / phaseCount
        val cutoff = 7000.0 / sourceRate
        val taps = DoubleArray(tapCount) { tap ->
            val x = tap - halfLength - fraction
            if (abs(x) > halfLength) {
                0.0
            } else {
                val angle = Math.PI * x / halfLength
                val window = 0.42 + 0.5 * StrictMath.cos(angle) + 0.08 * StrictMath.cos(2 * angle)
                val sinc = if (x == 0.0) 2 * cutoff else
                    StrictMath.sin(2 * Math.PI * cutoff * x) / (Math.PI * x)
                window * sinc
            }
        }
        val sum = taps.sum()
        for (i in taps.indices) taps[i] /= sum
        taps
    }

    // Mirrored circular buffer: each convolution reads a contiguous history,
    // including the extra source samples read while completing an output period.
    private val historySize = tapCount + sourceRate / OUTPUT_RATE
    private val history = ShortArray(2 * historySize)
    private var head = 0

    fun append(sample: Short) {
        if (head == 0) head = historySize
        head--
        history[head] = sample
        history[head + historySize] = sample
    }

    fun sample(lag: Int): Float {
        val start = head + lag / OUTPUT_RATE
        val scaledPhase = (lag % OUTPUT_RATE) * phaseCount
        val phase = scaledPhase / OUTPUT_RATE
        val remainder = scaledPhase % OUTPUT_RATE
        val first = convolve(coefficients[phase], start)
        val value = if (remainder == 0) first else {
            val next = convolve(coefficients[phase + 1], start)
            first + (next - first) * (remainder.toDouble() / OUTPUT_RATE)
        }
        return (value / 32768.0).coerceIn(-1.0, 1.0).toFloat()
    }

    private fun convolve(taps: DoubleArray, start: Int): Double {
        var sum = 0.0
        for (i in taps.indices) sum += taps[i] * history[start + i]
        return sum
    }

    fun reset() {
        history.fill(0)
        head = 0
    }
}
