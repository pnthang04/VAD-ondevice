package io.github.pnthang04.vad

import org.junit.Assert.*
import org.junit.Test

class VadTest {
    @Test fun hysteresisAndBoundaries() {
        val d = VadEventDetector()
        repeat(2) { assertNull(d.feed(0.5f)) }
        assertNull(d.feed(0.49f))
        repeat(2) { assertNull(d.feed(0.5f)) }
        assertSame(VadEvent.SpeechStart, d.feed(0.5f))
        repeat(9) { assertNull(d.feed(0.34f)) }
        assertNull(d.feed(0.35f))
        repeat(9) { assertNull(d.feed(0.34f)) }
        assertSame(VadEvent.SpeechEnd, d.feed(0.34f))
        assertNull(d.feed(0.5f)); d.reset()
        repeat(2) { assertNull(d.feed(0.5f)) }
        assertSame(VadEvent.SpeechStart, d.feed(0.5f))
    }
    @Test fun customThresholdsAndResetDuringSpeech() {
        val d = VadEventDetector(0.7f, 0.2f, 1, 2)
        assertNull(d.feed(0.69f))
        assertSame(VadEvent.SpeechStart, d.feed(0.7f))
        assertNull(d.feed(0.19f))
        assertNull(d.feed(0.2f))
        assertNull(d.feed(0.19f))
        assertSame(VadEvent.SpeechEnd, d.feed(0.19f))
        assertSame(VadEvent.SpeechStart, d.feed(0.7f))
        d.reset()
        assertSame(VadEvent.SpeechStart, d.feed(0.7f))
    }

    @Test fun float32AdjacentThresholds() {
        val detector = VadEventDetector(0.5f, 0.35f, 1, 1)
        assertNull(detector.feed(Math.nextDown(0.5f)))
        assertSame(VadEvent.SpeechStart, detector.feed(0.5f))
        assertNull(detector.feed(Math.nextUp(0.35f)))
        assertNull(detector.feed(0.35f))
        assertSame(VadEvent.SpeechEnd, detector.feed(Math.nextDown(0.35f)))
        detector.reset()
        assertSame(VadEvent.SpeechStart, detector.feed(Math.nextUp(0.5f)))
    }

    @Test fun sharedFloat32BoundariesWhenAvailable() {
        val path = java.io.File(System.getProperty("vad.repoRoot"), "testvectors/hysteresis/float32_boundaries.json")
        if (!path.isFile) return
        val json = com.google.gson.JsonParser.parseString(path.readText()).asJsonObject
        val parameters = json.getAsJsonObject("parameters")
        val detector = VadEventDetector(
            parameters["start_threshold"].asFloat, parameters["end_threshold"].asFloat,
            parameters["min_speech_frames"].asInt, parameters["min_silence_frames"].asInt,
        )
        val actual = mutableListOf<Pair<Int, String>>()
        json.getAsJsonArray("probabilities").forEachIndexed { index, value ->
            when (detector.feed(value.asFloat)) {
                VadEvent.SpeechStart -> actual.add(index to "SPEECH_START")
                VadEvent.SpeechEnd -> actual.add(index to "SPEECH_END")
                null -> Unit
            }
        }
        val expected = json.getAsJsonArray("events").map {
            val event = it.asJsonObject
            event["frame"].asInt to event["event"].asString
        }
        assertEquals(expected, actual)
    }

    @Test fun rejectsInvalidInput() {
        SileroVad.validateFrame(FloatArray(512))
        for (frame in listOf(FloatArray(511), FloatArray(513), FloatArray(512) { Float.NaN }, FloatArray(512) { 1.01f })) {
            try { SileroVad.validateFrame(frame); fail("Expected invalid frame") } catch (_: IllegalArgumentException) { }
        }
        try { VadEventDetector().feed(Float.NaN); fail("Expected invalid probability") } catch (_: IllegalArgumentException) { }
    }
}
