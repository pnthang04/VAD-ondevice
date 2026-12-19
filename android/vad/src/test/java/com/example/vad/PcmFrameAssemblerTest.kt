package com.example.vad

import org.junit.Assert.*
import org.junit.Test

class PcmFrameAssemblerTest {
    @Test fun nativeRatePreservesPcmAndPartialReads() {
        val input = ShortArray(1025) { (it * 64 - 32768).toShort() }
        val output = collect(16000, input, 137)
        assertEquals(2, output.size)
        for (i in 0 until 1024) {
            assertEquals(input[i] / 32768f, output[i / 512][i % 512], 0f)
        }
    }

    @Test fun resamplesIntegerRatioByAveraging() {
        val input = ShortArray(512 * 3) { index ->
            when (index % 3) {
                0 -> -3000
                1 -> 0
                else -> 6000
            }
        }
        val output = collect(48000, input, 211)
        assertEquals(1, output.size)
        assertTrue(output.single().all { it == 1000 / 32768f })
    }

    @Test fun fractionalRatioDoesNotDriftOrDependOnReadSize() {
        val input = ShortArray(44100 * 4) { (it % 401 - 200).toShort() }
        val whole = collect(44100, input, input.size)
        val chunks = collect(44100, input, 317)
        assertEquals(125, whole.size)
        assertEquals(whole.size, chunks.size)
        for (i in whole.indices) assertArrayEquals(whole[i], chunks[i], 0f)

        val constant = collect(44100, ShortArray(44100) { Short.MIN_VALUE }, 37)
        assertEquals(31, constant.size)
        assertTrue(constant.all { frame -> frame.all { it == -1f } })
    }

    @Test fun finishPadsPartialFrameAndIsIdempotent() {
        val frames = mutableListOf<FloatArray>()
        val assembler = PcmFrameAssembler(16000) { frames.add(it.copyOf()) }
        assembler.accept(shortArrayOf(16384), 1)
        assembler.finish()
        assembler.finish()
        assertEquals(1, frames.size)
        assertEquals(0.5f, frames[0][0], 0f)
        assertTrue(frames[0].drop(1).all { it == 0f })
    }

    @Test fun finishDoesNotEmitEmptyFrame() {
        val frames = mutableListOf<FloatArray>()
        val assembler = PcmFrameAssembler(16000) { frames.add(it.copyOf()) }
        assembler.accept(ShortArray(512), 512)
        assembler.finish()
        assertEquals(1, frames.size)
    }

    @Test fun finishPadsFractionalSampleWithSilence() {
        val frames = mutableListOf<FloatArray>()
        val assembler = PcmFrameAssembler(44100) { frames.add(it.copyOf()) }
        assembler.accept(shortArrayOf(Short.MAX_VALUE), 1)
        assembler.finish()
        assertEquals(1, frames.size)
        assertEquals(Short.MAX_VALUE / 32768f * 16000f / 44100f, frames[0][0], 1e-7f)
        assertTrue(frames[0].drop(1).all { it == 0f })
    }

    private fun collect(rate: Int, input: ShortArray, chunkSize: Int): List<FloatArray> {
        val output = mutableListOf<FloatArray>()
        val assembler = PcmFrameAssembler(rate) { output.add(it.copyOf()) }
        for (offset in input.indices step chunkSize) {
            val chunk = input.copyOfRange(offset, minOf(offset + chunkSize, input.size))
            assembler.accept(chunk, chunk.size)
        }
        return output
    }
}
