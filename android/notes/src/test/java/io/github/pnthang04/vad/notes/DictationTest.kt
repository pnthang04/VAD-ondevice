package io.github.pnthang04.vad.notes

import io.github.pnthang04.vad.RealtimeVadErrorCode
import io.github.pnthang04.vad.RealtimeVadException
import io.github.pnthang04.vad.Utterance
import io.github.pnthang04.vad.UtteranceSegmenter
import io.github.pnthang04.vad.VadEvent
import io.github.pnthang04.vad.VadUtteranceListener
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DictationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val main = LinkedBlockingQueue<Runnable>()
    private val book by lazy { NoteBook(temporary.root, { it.run() }, { 1_000L }) }
    private var answer: String? = "Xin chào"
    @Volatile private var released = 0
    private var capacity = Long.MAX_VALUE
    private var refusal: RuntimeException? = null
    private lateinit var listener: VadUtteranceListener
    private val microphone = object : Microphone {
        var closed = 0
        override fun start() = refusal?.let { throw it } ?: Unit
        override fun close() {
            closed++
        }
    }
    private val dictation by lazy {
        val recognizer = object : SpeechRecognizer {
            override fun transcribe(samples: FloatArray) = checkNotNull(answer)
            override fun close() {
                released++
            }
        }
        Dictation(book, Transcriber({ recognizer }, { main.add(it) }, capacity), { main.add(it) }) {
            listener = it
            microphone
        }
    }

    private class Screen(private val save: () -> Unit = {}) : Dictation.Screen {
        override fun saveEdits() = save()
        override fun changed() = Unit
    }

    @Test
    fun spokenSentencesFollowTheTextTypedMeanwhile() {
        val id = book.create().id
        dictation.screen = Screen { book.edit(id, "Gõ tay") }
        dictation.start(id)
        assertEquals(Dictation.State.LISTENING, dictation.state)
        assertEquals(id, dictation.noteId)
        listener.onFrame(0.9f, VadEvent.SpeechStart, 0)
        runMain { dictation.state == Dictation.State.SPEAKING }
        listener.onUtterance(utterance())
        listener.onFrame(0.1f, VadEvent.SpeechEnd, 0)
        runMain { dictation.pending == 0 && dictation.state == Dictation.State.LISTENING }
        assertEquals("Gõ tay\nXin chào", book[id]?.text)
    }

    @Test
    fun theLastSentenceIsKeptAfterLeavingAndThenMemoryIsFreed() {
        val id = book.create().id
        dictation.start(id)
        dictation.stop()
        dictation.discardIfEmpty(id)
        assertEquals(Dictation.State.STOPPING, dictation.state)
        assertEquals(1, microphone.closed)
        listener.onUtterance(utterance())
        listener.onStopped()
        runMain { dictation.state == Dictation.State.IDLE && dictation.pending == 0 }
        assertEquals("Xin chào", book[id]?.text)
        assertNull(dictation.noteId)
        waitFor { released == 1 }
    }

    @Test
    fun anEmptyNoteIsDiscardedOnlyWhenNothingCanArrive() {
        answer = ""
        val id = book.create().id
        dictation.start(id)
        listener.onUtterance(utterance())
        dictation.discardIfEmpty(id)
        assertNotNull(book[id])
        dictation.stop()
        listener.onStopped()
        runMain { dictation.state == Dictation.State.IDLE && dictation.pending == 0 }
        dictation.discardIfEmpty(id)
        assertNull(book[id])
    }

    @Test
    fun recordingStopsWhenRecognitionFailsOrCannotKeepUp() {
        val id = book.create().id
        answer = null
        dictation.start(id)
        listener.onUtterance(utterance())
        runMain { dictation.state == Dictation.State.STOPPING }
        assertEquals(Dictation.Problem.RECOGNIZER, dictation.error)
    }

    @Test
    fun aFullQueueStopsRecording() {
        capacity = 10
        dictation.start(book.create().id)
        listener.onUtterance(utterance())
        runMain { dictation.state == Dictation.State.STOPPING }
        assertEquals(Dictation.Problem.TOO_SLOW, dictation.error)
    }

    @Test
    fun microphoneProblemsAreExplainedAndCanBeRetried() {
        val id = book.create().id
        refusal = RealtimeVadException(RealtimeVadErrorCode.PERMISSION_DENIED, "denied")
        dictation.start(id)
        assertEquals(Dictation.Problem.PERMISSION, dictation.error)
        assertEquals(Dictation.State.IDLE, dictation.state)

        refusal = null
        dictation.start(id)
        assertNull(dictation.error)
        listener.onError(RealtimeVadException(RealtimeVadErrorCode.MIC_SILENCED, "silenced"))
        listener.onStopped()
        runMain { dictation.state == Dictation.State.IDLE }
        assertEquals(Dictation.Problem.SILENCED, dictation.error)
    }

    /** Runs what was posted to the main thread until the condition holds. */
    private fun runMain(until: () -> Boolean) {
        while (true) {
            while (true) (main.poll() ?: break).run()
            if (until()) return
            checkNotNull(main.poll(5, TimeUnit.SECONDS)) { "Nothing arrived on the main thread" }.run()
        }
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Condition was not met" }
            Thread.sleep(5)
        }
    }

    private fun utterance(): Utterance {
        val segmenter = UtteranceSegmenter()
        repeat(5) { segmenter.feed(FloatArray(512), 1f) }
        return checkNotNull(segmenter.finish())
    }
}
