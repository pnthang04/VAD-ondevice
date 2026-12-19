package com.example.vad

import org.junit.Assert.*
import org.junit.Test

class VadTest {
    @Test fun hysteresisAndBoundaries() {
        val d = VadEventDetector()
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
    @Test fun rejectsInvalidInput() {
        SileroVad.validateFrame(FloatArray(512))
        for (frame in listOf(FloatArray(511), FloatArray(513), FloatArray(512) { Float.NaN }, FloatArray(512) { 1.01f })) {
            try { SileroVad.validateFrame(frame); fail("Expected invalid frame") } catch (_: IllegalArgumentException) { }
        }
        try { VadEventDetector().feed(Float.NaN); fail("Expected invalid probability") } catch (_: IllegalArgumentException) { }
    }
}
