package io.github.pnthang04.vad.notes

import ai.onnxruntime.OrtEnvironment
import io.github.pnthang04.vad.SileroVad
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognizerTest {
    private val folder = File(System.getProperty("notes.recognizer"))
    private val fixture = File(System.getProperty("notes.fixture")).let {
        Fixture(it.resolve("expected.json").readText(), it.resolve("speech.wav").readBytes())
    }

    @Test
    fun featuresMatchThePythonReference() {
        val features = FilterBank().compute(fixture.piece)
        assertEquals(fixture.featureFrames, features.size / FilterBank.BANDS)
        for ((frame, expected) in fixture.features) {
            for ((band, value) in expected.withIndex()) {
                assertEquals("frame $frame band $band", value, features[frame * FilterBank.BANDS + band], 1e-3f)
            }
        }
    }

    @Test
    fun textMatchesThePythonReference() = open().use { recognizer ->
        assertEquals(fixture.pieceText, recognizer.transcribe(fixture.piece).lowercase())
        // The decoder starts from a clean state for every utterance.
        assertEquals(fixture.pieceText, recognizer.transcribe(fixture.piece).lowercase())
    }

    @Test
    fun silenceAndVeryShortAudioGiveNoText() = open().use { recognizer ->
        assertEquals("", recognizer.transcribe(FloatArray(100)))
        assertEquals("", recognizer.transcribe(FloatArray(16_000)))
    }

    @Test
    fun recordingBecomesSentencesCloseToWhatWasRead() = open().use { recognizer ->
        val model = File(folder.parentFile.parentFile, "models/optimized/silero_vad_16k.onnx")
        val sentences = SileroVad(model.path).use(fixture::utterances).map(recognizer::transcribe)
        val rate = wordErrorRate(fixture.words, words(sentences.joinToString(" ")))
        println("NOTES sentences=$sentences wer=$rate")
        assertTrue("Expected one text per spoken sentence: $sentences", sentences.size >= 3)
        assertTrue("Word error rate $rate", rate <= 0.2)
    }

    @Test
    fun wordPiecesBecomeASentence() {
        assertEquals("Hôm nay trời đẹp", ZipformerRecognizer.sentence("\u2581HÔM\u2581NAY\u2581TRỜI\u2581ĐẸP"))
        assertEquals("", ZipformerRecognizer.sentence(""))
    }

    @Test
    fun vocabularyMustBeInOrder() {
        assertEquals(listOf("<blk>", "\u2581MỘT"), ZipformerRecognizer.tokens("<blk> 0\n\u2581MỘT 1\n"))
        assertThrows(IllegalArgumentException::class.java) { ZipformerRecognizer.tokens("<blk> 0\nB 2\n") }
    }

    private fun open(): ZipformerRecognizer {
        val tokens = ZipformerRecognizer.tokens(folder.resolve("tokens.txt").readText())
        return ZipformerRecognizer(OrtEnvironment.getEnvironment(), tokens, 2) { name ->
            val file = folder.listFiles().orEmpty().single {
                it.name.startsWith(name.removeSuffix(".onnx")) && it.name.endsWith(".onnx")
            }
            RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
        }
    }
}
