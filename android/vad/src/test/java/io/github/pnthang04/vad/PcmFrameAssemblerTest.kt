package io.github.pnthang04.vad

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class PcmFrameAssemblerTest {
    @Test fun nativeRatePreservesPcmAndPartialReads() {
        val input = ShortArray(1025) { (it * 64 - 32768).toShort() }
        input[1] = Short.MAX_VALUE
        val output = collect(16000, input, 137)
        assertEquals(3, output.size)
        for (i in input.indices) {
            assertEquals(input[i] / 32768f, output[i / 512][i % 512], 0f)
        }
        assertTrue(output.last().drop(1).all { it == 0f })
    }

    @Test fun preservesPassbandAmplitude() {
        for (rate in intArrayOf(44100, 48000)) {
            val gain = toneGainDb(rate, 1000, 1000)
            assertTrue("$rate Hz, 1 kHz gain: $gain dB", abs(gain) < 0.5)
        }
    }

    @Test fun suppressesHighFrequencyAlias() {
        for (rate in intArrayOf(44100, 48000)) {
            val gain = toneGainDb(rate, 12000, 4000)
            assertTrue("$rate Hz, 12 kHz alias: $gain dB", gain <= -50.0)
        }
    }

    @Test fun preservesDcAfterFilterSettles() {
        for (rate in intArrayOf(44100, 48000)) {
            val output = collect(rate, ShortArray(rate) { Short.MIN_VALUE }, 37)
            assertEquals(32, output.size)
            assertEquals(-1f, output[0][128], 0f)
            assertTrue(output.subList(1, 31).all { frame -> frame.all { it == -1f } })
        }
    }

    @Test fun impulsePeakMatchesGroupDelayAt48kHz() {
        val input = ShortArray(1536)
        input[300] = 16384
        val frame = collect(48000, input, 211).single()
        assertEquals(100 + 24, frame.indices.maxByOrNull { abs(frame[it]) })
    }

    @Test fun doesNotDependOnReadSizeIncludingEof() {
        for (rate in intArrayOf(16000, 22050, 32000, 44100, 48000)) {
            val input = ShortArray(rate / 8 + 17) { (it * 17389).toShort() }
            val whole = collect(rate, input, input.size)
            val chunks = collect(rate, input, 1, 317, 2, 7, 2048, 3)
            val singles = collect(rate, input, 1)
            val sampleCount = (input.size.toLong() * 16000 + rate - 1) / rate
            assertEquals(((sampleCount + 511) / 512).toInt(), whole.size)
            assertFramesEqual(whole, chunks)
            assertFramesEqual(whole, singles)
        }
    }

    @Test fun fractionalRatioDoesNotDrift() {
        val input = ShortArray(44100 * 4) { (it % 401 - 200).toShort() }
        val frames = mutableListOf<FloatArray>()
        val assembler = PcmFrameAssembler(44100) { frame, _ -> frames.add(frame.copyOf()) }
        assembler.accept(input, input.size)
        assertEquals(125, frames.size)
        assembler.finish()
        assertEquals(125, frames.size)
    }

    @Test fun finishPadsPartialFrameAndIsIdempotent() {
        val frames = mutableListOf<FloatArray>()
        val assembler = PcmFrameAssembler(16000) { frame, _ -> frames.add(frame.copyOf()) }
        assembler.accept(shortArrayOf(16384), 1)
        assembler.finish()
        assembler.finish()
        assertEquals(1, frames.size)
        assertEquals(0.5f, frames[0][0], 0f)
        assertTrue(frames[0].drop(1).all { it == 0f })
    }

    @Test fun finishDoesNotEmitEmptyFrame() {
        for (rate in intArrayOf(16000, 44100, 48000)) {
            val frames = mutableListOf<FloatArray>()
            val assembler = PcmFrameAssembler(rate) { frame, _ -> frames.add(frame.copyOf()) }
            assembler.finish()
            assertTrue(frames.isEmpty())
            val samples = ShortArray(rate * 4)
            assembler.accept(samples, samples.size)
            assertEquals(125, frames.size)
            assembler.finish()
            assertEquals(125, frames.size)
        }
    }

    @Test fun finishCompletesFractionalPeriodAndPadsFrame() {
        for (rate in intArrayOf(44100, 48000)) {
            val frames = mutableListOf<FloatArray>()
            val assembler = PcmFrameAssembler(rate) { frame, _ -> frames.add(frame.copyOf()) }
            val input = ShortArray(512 * rate / 16000 + 1) { 16384 }
            assembler.accept(input, input.size)
            assertEquals(1, frames.size)
            assembler.finish()
            assembler.finish()
            assertEquals(2, frames.size)
            assertEquals(0.5f, frames[1][0], 1e-6f)
            assertTrue(frames[1].drop(1).all { it == 0f })

            // A new stream starts with a zeroed filter history and phase.
            frames.clear()
            assembler.accept(input, input.size)
            assembler.finish()
            assertFramesEqual(collect(rate, input, 17), frames)
        }
    }

    @Test fun reportsValidSampleCountsIncludingResampledEof() {
        for (rate in intArrayOf(16000, 44100, 48000)) {
            for (inputCount in intArrayOf(0, 1, rate * 32 / 1000, rate * 32 / 1000 + 1, rate)) {
                val counts = mutableListOf<Int>()
                val assembler = PcmFrameAssembler(rate) { frame, validSamples ->
                    assertEquals(512, frame.size)
                    assertTrue(validSamples in 1..512)
                    assertTrue(frame.drop(validSamples).all { it == 0f })
                    counts.add(validSamples)
                }
                assembler.accept(ShortArray(inputCount) { 16384 }, inputCount)
                assembler.finish()
                assembler.finish()
                val expected = (inputCount * 16000L + rate - 1) / rate
                assertEquals(expected, counts.sum().toLong())
                assertTrue(counts.dropLast(1).all { it == 512 })
                assertEquals((expected + 511) / 512, counts.size.toLong())
            }
        }
    }

    private fun toneGainDb(rate: Int, sourceFrequency: Int, outputFrequency: Int): Double {
        val input = ShortArray(rate * 2) {
            (16384 * sin(2 * PI * sourceFrequency * it / rate)).roundToInt().toShort()
        }
        val frames = collect(rate, input, 317)
        // Measure a full second after startup, excluding frame padding at EOF.
        val start = 512
        val count = 16000
        var real = 0.0
        var imaginary = 0.0
        for (i in start until start + count) {
            val sample = frames[i / 512][i % 512]
            val angle = 2 * PI * outputFrequency * i / 16000
            real += sample * cos(angle)
            imaginary += sample * sin(angle)
        }
        val amplitude = 2 * hypot(real, imaginary) / count
        return 20 * log10(amplitude / 0.5)
    }

    private fun assertFramesEqual(expected: List<FloatArray>, actual: List<FloatArray>) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) assertArrayEquals(expected[i], actual[i], 0f)
    }

    private fun collect(rate: Int, input: ShortArray, vararg chunkSizes: Int): List<FloatArray> {
        val output = mutableListOf<FloatArray>()
        val assembler = PcmFrameAssembler(rate) { frame, _ -> output.add(frame.copyOf()) }
        val buffer = ShortArray(chunkSizes.maxOrNull()!!)
        var offset = 0
        var chunkIndex = 0
        while (offset < input.size) {
            val size = minOf(chunkSizes[chunkIndex % chunkSizes.size], input.size - offset)
            input.copyInto(buffer, 0, offset, offset + size)
            assembler.accept(buffer, 0)
            assembler.accept(buffer, size)
            offset += size
            chunkIndex++
        }
        assembler.finish()
        return output
    }
}
