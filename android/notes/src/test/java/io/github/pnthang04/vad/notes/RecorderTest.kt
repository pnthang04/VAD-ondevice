package io.github.pnthang04.vad.notes

import io.github.pnthang04.vad.RealtimeVadErrorCode
import io.github.pnthang04.vad.RealtimeVadException
import io.github.pnthang04.vad.VadAudioListener
import io.github.pnthang04.vad.VadEvent
import java.io.IOException
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecorderTest {
    @get:Rule val temporary = TemporaryFolder()
    private val direct = Executor { it.run() }
    private val library by lazy { Library(temporary.root, direct, { 1_000L }, { throw it }) }
    private val waiting = ArrayDeque<Pair<Long, () -> Unit>>()
    private var now = 0L
    private var refusal: RuntimeException? = null
    private var opened = 0
    private var closed = 0
    private lateinit var listener: VadAudioListener
    private val recorder by lazy {
        Recorder(library, direct, { wait, action -> waiting.add(wait to action) }, { now }, {}) {
            listener = it
            object : Microphone {
                override fun start() {
                    refusal?.let { error -> throw error }
                    opened++
                }
                override fun close() {
                    closed++
                }
            }
        }
    }

    private fun hear(frames: Int, probability: Float) = repeat(frames) {
        listener.onAudio(FloatArray(Adpcm.SAMPLES), Adpcm.SAMPLES)
        listener.onFrame(probability, null, 0)
    }

    private fun lose(code: RealtimeVadErrorCode) {
        listener.onError(RealtimeVadException(code, "lost"))
        listener.onStopped()
    }

    @Test
    fun audioAndSentencesAreStoredWhileRecording() {
        val id = checkNotNull(recorder.start())
        assertEquals(Recorder.State.STARTING, recorder.state)
        hear(20, 0f)
        assertEquals(Recorder.State.LISTENING, recorder.state)
        listener.onFrame(1f, VadEvent.SpeechStart, 0)
        assertEquals(Recorder.State.SPEAKING, recorder.state)
        hear(30, 1f)
        hear(60, 0f)
        assertEquals(1, library[id]?.segments?.size)
        hear(10, 1f)
        recorder.stop()
        assertEquals(1, closed)
        assertEquals(Recorder.State.STOPPING, recorder.state)
        listener.onStopped()

        val recording = checkNotNull(library[id])
        assertTrue(recording.complete)
        assertEquals("An open sentence is kept", 2, recording.waiting)
        assertEquals(120L * Adpcm.SAMPLES, recording.samples)
        SoundReader(library.sound(id)).use { assertEquals(recording.samples, it.samples) }
        assertFalse(recorder.active)
    }

    @Test
    fun recordingResumesAfterAnInterruption() {
        val id = checkNotNull(recorder.start())
        hear(40, 1f)
        now = 10_000
        lose(RealtimeVadErrorCode.MIC_SILENCED)
        assertEquals(Recorder.State.INTERRUPTED, recorder.state)
        assertEquals("What was said before is kept", listOf(Segment(0, 40L * Adpcm.SAMPLES)), library[id]?.segments)

        // Still busy at the first attempt.
        refusal = RealtimeVadException(RealtimeVadErrorCode.MIC_UNAVAILABLE, "busy")
        waiting.removeFirst().let { (wait, retry) -> assertEquals(1_000L, wait); retry() }
        assertEquals(Recorder.State.INTERRUPTED, recorder.state)
        refusal = null
        waiting.removeFirst().let { (wait, retry) -> assertEquals(2_000L, wait); retry() }
        assertEquals(2, opened)
        now = 75_000
        hear(40, 1f)
        assertEquals(Recorder.State.LISTENING, recorder.state)
        recorder.stop()
        listener.onStopped()

        val segments = checkNotNull(library[id]).segments
        assertEquals(listOf(0L, 65_000L, 0L), segments.map { it.missingMs })
        assertEquals("Positions continue", 80L * Adpcm.SAMPLES, segments.last().end)
        assertTrue(segments.last().start >= 40L * Adpcm.SAMPLES)
    }

    @Test
    fun stoppingDuringAnInterruptionEndsTheRecording() {
        val id = checkNotNull(recorder.start())
        hear(40, 1f)
        lose(RealtimeVadErrorCode.AUDIO_ROUTE_CHANGED)
        recorder.stop()
        assertFalse(recorder.active)
        assertEquals(true, library[id]?.complete)
        waiting.removeFirst().second()
        assertEquals("A late retry must not open the microphone", 1, opened)
    }

    @Test
    fun aMicrophoneThatNeverOpensLeavesNothingBehind() {
        val id = checkNotNull(recorder.start())
        lose(RealtimeVadErrorCode.MIC_UNAVAILABLE)
        assertEquals(Recorder.Problem.MICROPHONE, recorder.problem)
        assertNull(library[id])
        assertTrue(waiting.isEmpty())

        refusal = RealtimeVadException(RealtimeVadErrorCode.PERMISSION_DENIED, "denied")
        assertNull(recorder.start())
        assertEquals(Recorder.Problem.PERMISSION, recorder.problem)
        assertEquals(0, library.all().size)

        refusal = null
        assertNotNull(recorder.start())
        assertNull(recorder.problem)
    }

    @Test
    fun withdrawnPermissionOrFullStorageEndsTheRecordingAndKeepsIt() {
        val first = checkNotNull(recorder.start())
        hear(40, 1f)
        lose(RealtimeVadErrorCode.PERMISSION_DENIED)
        assertEquals(Recorder.Problem.PERMISSION, recorder.problem)
        assertEquals(true, library[first]?.complete)

        val second = checkNotNull(recorder.start())
        hear(40, 1f)
        recorder.storageFailed(IOException("No space left"))
        listener.onStopped()
        assertEquals(Recorder.Problem.STORAGE, recorder.problem)
        assertEquals(1, library[second]?.waiting)
    }
}
