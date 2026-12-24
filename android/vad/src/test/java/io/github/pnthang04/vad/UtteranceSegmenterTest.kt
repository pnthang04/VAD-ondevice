package io.github.pnthang04.vad

import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UtteranceSegmenterTest {
    // Each frame carries its own index so extracted audio can be traced to its position.
    private fun frame(index: Int) = FloatArray(512) { index / 2048f }

    @Test fun matchesReferenceSpansAndAudio() {
        val file = File(System.getProperty("vad.repoRoot"), "testvectors/utterances/segmenter.json")
        val cases = JsonParser.parseString(file.readText()).asJsonArray
        assertEquals(5, cases.size())
        for (value in cases) {
            val case = value.asJsonObject
            val vad = case.getAsJsonArray("vad")
            val segmenter = UtteranceSegmenter(
                VadConfig(vad[0].asFloat, vad[1].asFloat, vad[2].asInt),
                UtteranceConfig(
                    case["pre_roll_ms"].asInt, case["post_roll_ms"].asInt,
                    case["end_silence_ms"].asInt, case["max_duration_ms"].asInt,
                ),
            )
            val probabilities = case.getAsJsonArray("probabilities").map { it.asFloat }
            val expected = case.getAsJsonArray("utterances").map {
                Triple(it.asJsonArray[0].asLong * 512, it.asJsonArray[1].asLong * 512, it.asJsonArray[2].asString)
            }
            // A second pass verifies that finish returns the segmenter to a clean stream.
            repeat(2) {
                val utterances = probabilities.mapIndexedNotNull { index, p -> segmenter.feed(frame(index), p) } +
                    listOfNotNull(segmenter.finish())
                assertEquals(expected, utterances.map { Triple(it.startSample, it.endSample, it.end.name) })
                for (utterance in utterances) {
                    utterance.samples.forEachIndexed { offset, sample ->
                        assertEquals((utterance.startSample + offset) / 512 / 2048f, sample, 0f)
                    }
                }
            }
        }
    }

    @Test fun reportsSpeakingAndIgnoresPaddingOfPartialFrame() {
        val segmenter = UtteranceSegmenter(VadConfig.DEFAULT, UtteranceConfig(preRollMs = 0))
        val input = frame(1)
        repeat(2) { assertNull(segmenter.feed(input, 1f)) }
        assertFalse(segmenter.speaking)
        assertNull(segmenter.feed(input, 1f))
        assertTrue(segmenter.speaking)
        input.fill(0f) // Callers may reuse the array.
        assertNull(segmenter.feed(frame(1), 1f, 100))
        val utterance = segmenter.finish()
        assertNotNull(utterance)
        assertEquals(3 * 512 + 100, utterance!!.samples.size)
        assertTrue(utterance.samples.all { it == 1 / 2048f })
        assertEquals(UtteranceEnd.STREAM_END, utterance.end)
        assertFalse(segmenter.speaking)
        assertNull(segmenter.finish())
    }

    @Test fun resetDiscardsOpenSpeech() {
        val segmenter = UtteranceSegmenter()
        repeat(5) { segmenter.feed(frame(it), 1f) }
        segmenter.reset()
        assertFalse(segmenter.speaking)
        assertNull(segmenter.finish())
    }

    @Test fun validatesConfigurationAndFrames() {
        for (invalid in listOf<() -> Any?>(
            { VadConfig(0.4f, 0.5f) }, { VadConfig(minSpeechFrames = 0) }, { VadConfig(Float.NaN) },
            { UtteranceConfig(preRollMs = -1) }, { UtteranceConfig(endSilenceMs = 0) },
            { UtteranceConfig(maxDurationMs = 10) },
            { UtteranceSegmenter().feed(FloatArray(511), 0f) },
            { UtteranceSegmenter().feed(FloatArray(512), 0f, 0) },
            { UtteranceSegmenter().feed(FloatArray(512), 2f) },
        )) assertThrows(IllegalArgumentException::class.java) { invalid() }
    }

    @Test fun presetsConfigureTheDetector() {
        val detector = VadEventDetector(VadConfig.PRECISE)
        repeat(3) { assertNull(detector.feed(0.79f)) }
        repeat(2) { assertNull(detector.feed(0.8f)) }
        assertEquals(VadEvent.SpeechStart, detector.feed(0.8f))
        repeat(3) { assertNull(detector.feed(0.64f)) }
        assertEquals(VadEvent.SpeechEnd, detector.feed(0.64f))
    }
}
