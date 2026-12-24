package io.github.pnthang04.vad.notes

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriberTest {
    private class Fake(private val gate: CountDownLatch? = null) : SpeechRecognizer {
        @Volatile var closed = false
        override fun transcribe(samples: FloatArray): String {
            gate?.await()
            check(!closed)
            if (samples[0] < 0) error("broken")
            return "câu ${samples[0].toInt()}"
        }
        override fun close() {
            closed = true
        }
    }

    private val direct = Executor { it.run() }

    @Test
    fun keepsTheOrderAndBoundsWaitingAudio() {
        val gate = CountDownLatch(1)
        val transcriber = Transcriber({ Fake(gate) }, direct, maxPendingSamples = 3)
        val texts = mutableListOf<String?>()
        val done = CountDownLatch(3)
        repeat(3) { index ->
            assertTrue(transcriber.submit(floatArrayOf(index.toFloat())) { texts += it; done.countDown() })
        }
        assertEquals(3, transcriber.pending)
        assertFalse("The queue is full", transcriber.submit(floatArrayOf(9f)) { error("Must not run") })
        gate.countDown()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("câu 0", "câu 1", "câu 2"), texts)
        assertEquals(0, transcriber.pending)
        assertEquals("câu 4", transcriber.await(4f))
    }

    @Test
    fun aFailureIsReportedAndLaterSentencesStillWork() {
        val transcriber = Transcriber({ Fake() }, direct)
        assertEquals(null, transcriber.await(-1f))
        assertEquals("câu 1", transcriber.await(1f))
    }

    @Test
    fun loadsOnceAndAgainAfterRelease() {
        val opened = mutableListOf<Fake>()
        val transcriber = Transcriber({ Fake().also { opened += it } }, direct)
        val ready = CountDownLatch(1)
        transcriber.prepare { if (it) ready.countDown() }
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        transcriber.await(1f)
        assertEquals(1, opened.size)
        transcriber.release()
        transcriber.await(2f)
        assertEquals(listOf(true, false), opened.map { it.closed })
    }

    @Test
    fun reportsARecognizerThatCannotLoad() {
        val transcriber = Transcriber({ throw OutOfMemoryError() }, direct)
        val answered = CountDownLatch(1)
        transcriber.prepare { if (!it) answered.countDown() }
        assertTrue(answered.await(5, TimeUnit.SECONDS))
        assertEquals(null, transcriber.await(1f))
    }

    private fun Transcriber.await(value: Float): String? {
        val done = CountDownLatch(1)
        var text: String? = null
        assertTrue(submit(floatArrayOf(value)) { text = it; done.countDown() })
        assertTrue(done.await(5, TimeUnit.SECONDS))
        return text
    }
}
