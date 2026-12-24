package io.github.pnthang04.vad.notes

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Log mel features that the recognizer was trained with: 25 ms windows every 10 ms, 80 bands, 16 kHz.
 * The definition follows Kaldi. `reference/firered.py` holds the Python version used to check it.
 */
internal class FilterBank {
    private val window = DoubleArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / (WINDOW - 1))).pow(0.85) }
    private val cosine = DoubleArray(FFT / 2) { cos(2 * PI * it / FFT) }
    private val sine = DoubleArray(FFT / 2) { -sin(2 * PI * it / FFT) }
    private val firstBin = IntArray(BANDS)
    private val weights: Array<DoubleArray>

    init {
        val low = mel(LOW_HZ)
        val step = (mel(HIGH_HZ) - low) / (BANDS + 1)
        val points = DoubleArray(FFT / 2) { mel(it * RATE.toDouble() / FFT) }
        weights = Array(BANDS) { band ->
            val left = low + band * step
            val all = DoubleArray(points.size) {
                max(0.0, min((points[it] - left) / step, (left + 2 * step - points[it]) / step))
            }
            val from = all.indexOfFirst { it > 0 }
            firstBin[band] = from
            all.copyOfRange(from, all.indexOfLast { it > 0 } + 1)
        }
    }

    /** Returns [frames] rows of [BANDS] values. Windows are centred on 10 ms steps by mirroring both ends. */
    fun compute(audio: FloatArray): FloatArray {
        require(audio.size >= AFTER) { "Audio is shorter than ${AFTER / 16} ms" }
        val count = frames(audio.size)
        val output = FloatArray(count * BANDS)
        val real = DoubleArray(FFT)
        val imaginary = DoubleArray(FFT)
        val power = DoubleArray(FFT / 2)
        for (frame in 0 until count) {
            val start = frame * HOP - BEFORE
            var mean = 0.0
            for (i in 0 until WINDOW) {
                real[i] = mirrored(audio, start + i)
                mean += real[i]
            }
            mean /= WINDOW
            for (i in WINDOW - 1 downTo 1) real[i] = (real[i] - mean - PRE_EMPHASIS * (real[i - 1] - mean)) * window[i]
            real[0] = (real[0] - mean) * (1 - PRE_EMPHASIS) * window[0]
            real.fill(0.0, WINDOW)
            imaginary.fill(0.0)
            transform(real, imaginary)
            for (i in power.indices) power[i] = real[i] * real[i] + imaginary[i] * imaginary[i]
            for (band in 0 until BANDS) {
                var energy = 0.0
                val weight = weights[band]
                for (i in weight.indices) energy += weight[i] * power[firstBin[band] + i]
                output[frame * BANDS + band] = ln(max(energy, FLOOR)).toFloat()
            }
        }
        return output
    }

    private fun mirrored(audio: FloatArray, index: Int): Double = when {
        index < 0 -> audio[-1 - index]
        index >= audio.size -> audio[2 * audio.size - 1 - index]
        else -> audio[index]
    }.toDouble()

    /** In-place radix-2 Fourier transform. */
    private fun transform(real: DoubleArray, imaginary: DoubleArray) {
        var target = 0
        for (i in 1 until FFT) {
            var bit = FFT shr 1
            while (target and bit != 0) {
                target = target xor bit
                bit = bit shr 1
            }
            target = target xor bit
            if (i < target) {
                real[i] = real[target].also { real[target] = real[i] }
                imaginary[i] = imaginary[target].also { imaginary[target] = imaginary[i] }
            }
        }
        var size = 2
        while (size <= FFT) {
            val half = size / 2
            val stride = FFT / size
            for (block in 0 until FFT step size) {
                for (k in 0 until half) {
                    val a = block + k
                    val b = a + half
                    val c = cosine[k * stride]
                    val s = sine[k * stride]
                    val x = real[b] * c - imaginary[b] * s
                    val y = real[b] * s + imaginary[b] * c
                    real[b] = real[a] - x
                    imaginary[b] = imaginary[a] - y
                    real[a] += x
                    imaginary[a] += y
                }
            }
            size *= 2
        }
    }

    companion object {
        const val BANDS = 80
        private const val RATE = 16_000
        private const val WINDOW = 400
        private const val HOP = 160
        private const val FFT = 512
        private const val BEFORE = 120
        private const val AFTER = 280
        private const val PRE_EMPHASIS = 0.97
        private const val LOW_HZ = 20.0
        private const val HIGH_HZ = 7600.0
        private const val FLOOR = 1.1920928955078125e-7

        fun frames(samples: Int): Int = samples / HOP + 1

        private fun mel(frequency: Double) = 1127 * ln(1 + frequency / 700)
    }
}
