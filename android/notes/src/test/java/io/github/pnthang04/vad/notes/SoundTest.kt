package io.github.pnthang04.vad.notes

import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SoundTest {
    @get:Rule val temporary = TemporaryFolder()
    private val file by lazy { temporary.root.resolve("sound.ima") }
    private val tone = FloatArray(40 * Adpcm.SAMPLES) { (0.4 * sin(2 * PI * 440 * it / RATE)).toFloat() }

    private fun write(audio: FloatArray) = SoundWriter(file).use { writer ->
        val encoder = Adpcm.Encoder()
        for (at in audio.indices step Adpcm.SAMPLES) writer.write(encoder.encode(audio.copyOfRange(at, at + Adpcm.SAMPLES)))
    }

    @Test
    fun aToneSurvivesCompression() {
        write(tone)
        val heard = SoundReader(file).use { it.floats(0, tone.size) }
        assertEquals(tone.size, heard.size)
        val noise = tone.indices.sumOf { ((heard[it] - tone[it]) * (heard[it] - tone[it])).toDouble() }
        val ratio = 10 * log10(tone.sumOf { (it * it).toDouble() } / noise)
        assertTrue("Signal to noise ratio $ratio dB", ratio > 25)
    }

    @Test
    fun extremesDoNotWrapAround() {
        write(FloatArray(4 * Adpcm.SAMPLES) { if (it / 700 % 2 == 0) 1f else -1f })
        val heard = SoundReader(file).use { it.floats(0, 4 * Adpcm.SAMPLES) }
        assertTrue("Settles near full scale: ${heard[600]}", heard[600] > 0.9f)
        assertTrue("Settles near full scale: ${heard[1300]}", heard[1300] < -0.9f)
    }

    @Test
    fun readingCanBeginAnywhereAndStopsAtTheEnd() {
        write(tone)
        SoundReader(file).use { sound ->
            val all = sound.pcm(0, tone.size)
            assertArrayEquals(all.copyOfRange(700, 3000), sound.pcm(700, 2300))
            assertArrayEquals(all.copyOfRange(tone.size - 100, tone.size), sound.pcm(tone.size - 100L, 1000))
            assertEquals(0, sound.pcm(tone.size.toLong(), 10).size)
        }
    }

    @Test
    fun aBlockThatWasCutOffIsIgnored() {
        write(tone)
        RandomAccessFile(file, "rw").use { it.setLength(it.length() - 7) }
        SoundReader(file).use { assertEquals(39L * Adpcm.SAMPLES, it.samples) }
    }

    @Test
    fun filesOfAnyRateAndChannelCountKeepTheirLengthAndPitch() {
        for ((rate, channels) in listOf(8_000 to 1, 11_025 to 1, 16_000 to 2, 44_100 to 2, 48_000 to 1, 48_000 to 6)) {
            val pcm = ShortArray(rate * channels) { (12_000 * sin(2 * PI * 500 * (it / channels) / rate)).toInt().toShort() }
            val heard = ArrayList<Float>()
            PcmInput(rate, channels) { frame -> heard += frame.toList() }.run {
                // Decoders deliver chunks of any size.
                for (at in pcm.indices step 1_000 * channels) accept(pcm.copyOfRange(at, minOf(at + 1_000 * channels, pcm.size)))
                finish()
            }
            assertTrue("$rate Hz gives ${heard.size} samples", heard.size in RATE..RATE + 2 * Adpcm.SAMPLES)
            // The filter ripples around zero before the tone reaches its middle, so look at a later part.
            val crossings = (1_600 until 14_400).count { heard[it - 1] < 0 && heard[it] >= 0 }
            assertTrue("$rate Hz, $channels channels: $crossings periods", abs(crossings - 400) <= 1)
            val peak = heard.subList(2_000, 14_000).max()
            assertTrue("$rate Hz, $channels channels: peak $peak", peak in 0.3f..0.4f)
        }
    }

    @Test
    fun savedAudioHasAValidHeader() {
        write(tone)
        val output = ByteArrayOutputStream()
        SoundReader(file).use { Transcript.wav(it, output) }
        val bytes = output.toByteArray()
        assertEquals(44 + tone.size * 2, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals("WAVEfmt ", String(bytes, 8, 8))
        assertEquals("data", String(bytes, 36, 4))
    }
}
