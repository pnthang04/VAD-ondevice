package io.github.pnthang04.vad.notes

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * IMA ADPCM at 16 kHz: 29 MB per hour. On development recordings the recognizer made as many errors on
 * decoded audio (6.5%) as on the original (6.6%). Every block starts with the state of the decoder, so
 * reading can begin at any block and a file that ends early stays readable.
 */
internal object Adpcm {
    const val SAMPLES = 512
    const val BYTES = 4 + SAMPLES / 2

    private val STEPS = intArrayOf(7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55,
        60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494,
        544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024,
        3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289,
        16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767)
    private val MOVES = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

    private class State(var value: Int = 0, var index: Int = 0) {
        fun step() = STEPS[index]

        fun apply(code: Int): Int {
            val change = ((2 * (code and 7) + 1) * step()) shr 3
            value = (if (code and 8 != 0) value - change else value + change).coerceIn(-32768, 32767)
            index = (index + MOVES[code and 7]).coerceIn(0, STEPS.lastIndex)
            return value
        }
    }

    /** Encodes consecutive blocks of one recording. */
    class Encoder {
        private val state = State()

        /** @param frame 512 samples in [-1, 1]. */
        fun encode(frame: FloatArray): ByteArray {
            require(frame.size == SAMPLES)
            val block = ByteArray(BYTES)
            ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).putShort(state.value.toShort()).put(state.index.toByte())
            for (i in frame.indices) {
                val difference = Math.round(frame[i] * 32768f).coerceIn(-32768, 32767) - state.value
                val size = minOf(Math.abs(difference) * 4 / state.step(), 7)
                val code = if (difference < 0) size or 8 else size
                state.apply(code)
                val at = 4 + i / 2
                block[at] = (block[at].toInt() or (code shl (i % 2 * 4))).toByte()
            }
            return block
        }
    }

    /** Decodes one block to PCM16. */
    fun decode(block: ByteArray, output: ShortArray, offset: Int) {
        val state = State(ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).short.toInt(),
            block[2].toInt().coerceIn(0, STEPS.lastIndex))
        for (i in 0 until SAMPLES) {
            output[offset + i] = state.apply(block[4 + i / 2].toInt() shr (i % 2 * 4) and 15).toShort()
        }
    }
}

/** Appends encoded blocks. Each write reaches the system at once, so ending the process loses nothing. */
internal class SoundWriter(file: File) : Closeable {
    private val output = FileOutputStream(file, true)
    fun write(block: ByteArray) = output.write(block)
    override fun close() = output.close()
}

/** Random access to the audio of a recording, also while it is still being written. */
internal class SoundReader(file: File) : Closeable {
    private val input = RandomAccessFile(file, "r")
    private val block = ByteArray(Adpcm.BYTES)
    val samples: Long get() = input.length() / Adpcm.BYTES * Adpcm.SAMPLES

    /** Reads PCM16 from [start]. The result is shorter at the end of the audio. */
    fun pcm(start: Long, count: Int): ShortArray {
        val first = start / Adpcm.SAMPLES
        val end = minOf(start + count, samples)
        if (end <= start) return ShortArray(0)
        val blocks = ((end - 1) / Adpcm.SAMPLES - first + 1).toInt()
        val decoded = ShortArray(blocks * Adpcm.SAMPLES)
        input.seek(first * Adpcm.BYTES)
        for (i in 0 until blocks) {
            input.readFully(block)
            Adpcm.decode(block, decoded, i * Adpcm.SAMPLES)
        }
        val skipped = (start - first * Adpcm.SAMPLES).toInt()
        return decoded.copyOfRange(skipped, skipped + (end - start).toInt())
    }

    /** The same audio in [-1, 1], as the models read it. */
    fun floats(start: Long, count: Int): FloatArray = pcm(start, count).let { pcm -> FloatArray(pcm.size) { pcm[it] / 32768f } }

    override fun close() = input.close()
}
