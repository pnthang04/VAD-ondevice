package com.example.vad

/** Converts PCM16 to 16 kHz frames, preserving fractional sample periods across reads. */
internal class PcmFrameAssembler(
    private val sourceRate: Int,
    private val onFrame: (FloatArray) -> Unit,
) {
    init {
        require(sourceRate >= 16000)
    }

    private val frame = FloatArray(512)
    private var frameSize = 0
    private var remaining = sourceRate
    private var weightedSum = 0L

    fun accept(samples: ShortArray, count: Int) {
        require(count in 0..samples.size)
        for (i in 0 until count) {
            val sample = samples[i].toInt()
            // Average the input over each output sample period (box low-pass filter).
            // Integer time units avoid drift even at 44.1 kHz.
            val weight = minOf(16000, remaining)
            weightedSum += sample.toLong() * weight
            remaining -= weight
            if (remaining == 0) {
                val normalized = (weightedSum.toDouble() / sourceRate / 32768.0).toFloat()
                frame[frameSize++] = normalized
                if (frameSize == frame.size) {
                    frameSize = 0
                    onFrame(frame)
                }
                val carry = 16000 - weight
                weightedSum = sample.toLong() * carry
                remaining = sourceRate - carry
            }
        }
    }

    /** Pad a partially covered output sample with silence, then pad the final frame. */
    fun finish() {
        if (remaining != sourceRate) {
            frame[frameSize++] = (weightedSum.toDouble() / sourceRate / 32768.0).toFloat()
            remaining = sourceRate
            weightedSum = 0L
            if (frameSize == frame.size) {
                frameSize = 0
                onFrame(frame)
            }
        }
        if (frameSize > 0) {
            java.util.Arrays.fill(frame, frameSize, frame.size, 0f)
            frameSize = 0
            onFrame(frame)
        }
    }

}
