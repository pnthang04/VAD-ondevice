package io.github.pnthang04.vad.notes

import io.github.pnthang04.vad.RealtimeVadErrorCode
import io.github.pnthang04.vad.RealtimeVadException
import io.github.pnthang04.vad.Utterance
import io.github.pnthang04.vad.UtteranceConfig
import io.github.pnthang04.vad.VadEvent
import io.github.pnthang04.vad.VadListener
import io.github.pnthang04.vad.VadUtteranceListener
import java.util.concurrent.Executor

/** The part of the SDK stream that dictation needs. */
internal interface Microphone {
    /** Starts asynchronously and later calls [VadListener.onStopped], or throws without any callback. */
    fun start()

    /** Finishes the open utterance and releases the microphone asynchronously. */
    fun close()
}

/**
 * Writes what is spoken into a note. It belongs to the application, so rotating the screen does not
 * interrupt it. Every member is used on the [main] thread only.
 */
internal class Dictation(
    private val book: NoteBook,
    private val transcriber: Transcriber,
    private val main: Executor,
    private val microphone: (VadUtteranceListener) -> Microphone,
) {
    enum class State { IDLE, LISTENING, SPEAKING, STOPPING }

    interface Screen {
        /** Text typed by the user must reach the book before a sentence is added to it. */
        fun saveEdits()
        fun changed()
    }

    var screen: Screen? = null
    var state = State.IDLE
        private set

    /** The note being dictated, or null while the microphone is free. */
    var noteId: Long? = null
        private set
    var error: Problem? = null
        private set
    private var open: Microphone? = null

    val pending: Int get() = transcriber.pending

    /** Requires the microphone permission. Does nothing while the microphone is in use. */
    fun start(id: Long) {
        if (state != State.IDLE || book[id] == null) return
        error = null
        try {
            open = microphone(Listener(id)).also { it.start() }
            noteId = id
            state = State.LISTENING
            transcriber.prepare { ready -> if (!ready) fail(Problem.RECOGNIZER) }
        } catch (failure: IllegalStateException) {
            open = null
            error = Problem.of(failure)
        }
        screen?.changed()
    }

    fun stop() {
        if (state == State.IDLE || state == State.STOPPING) return
        state = State.STOPPING
        open?.close()
        screen?.changed()
    }

    /** Removes a note that ended up empty, once nothing can add text to it any more. */
    fun discardIfEmpty(id: Long) {
        if (noteId != id && pending == 0 && book[id]?.text?.isBlank() == true) book.delete(id)
    }

    /** Frees the recognizer when no screen shows and everything spoken has been written. */
    fun releaseWhenIdle() {
        if (screen == null && state == State.IDLE && pending == 0) transcriber.release()
    }

    private fun fail(problem: Problem) {
        error = problem
        stop()
        screen?.changed()
    }

    private fun recognized(id: Long, text: String?) {
        if (text == null) {
            fail(Problem.RECOGNIZER)
        } else if (text.isNotEmpty()) {
            screen?.saveEdits()
            book.append(id, text)
        }
        screen?.changed()
        releaseWhenIdle()
    }

    /** Runs on SDK threads and only hands results over. */
    private inner class Listener(private val id: Long) : VadUtteranceListener {
        override val utteranceConfig = UTTERANCES

        override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
            if (event == null) return
            main.execute {
                if (state == State.LISTENING || state == State.SPEAKING) {
                    state = if (event === VadEvent.SpeechStart) State.SPEAKING else State.LISTENING
                    screen?.changed()
                }
            }
        }

        override fun onUtterance(utterance: Utterance) {
            val accepted = transcriber.submit(utterance.samples) { recognized(id, it) }
            main.execute { if (accepted) screen?.changed() else fail(Problem.TOO_SLOW) }
        }

        override fun onError(error: Throwable) = main.execute { this@Dictation.error = Problem.of(error) }

        override fun onStopped() = main.execute {
            state = State.IDLE
            noteId = null
            open = null
            screen?.changed()
            releaseWhenIdle()
        }
    }

    enum class Problem(val message: Int) {
        PERMISSION(R.string.mic_permission_needed),
        MICROPHONE(R.string.error_mic),
        SILENCED(R.string.error_mic_silenced),
        INTERRUPTED(R.string.error_interrupted),
        RECOGNIZER(R.string.error_recognizer),
        TOO_SLOW(R.string.error_too_slow);

        companion object {
            fun of(error: Throwable): Problem = when ((error as? RealtimeVadException)?.code) {
                RealtimeVadErrorCode.PERMISSION_DENIED -> PERMISSION
                RealtimeVadErrorCode.MIC_UNAVAILABLE, RealtimeVadErrorCode.MIC_UNVERIFIED -> MICROPHONE
                RealtimeVadErrorCode.MIC_SILENCED -> SILENCED
                else -> INTERRUPTED
            }
        }
    }

    companion object {
        /**
         * On development recordings, ending a sentence after 0.8 s instead of 1.28 s of silence raised the
         * word error rate from 6.1% to 6.6%. Fifteen seconds bound the wait for text and the memory.
         */
        val UTTERANCES = UtteranceConfig(maxDurationMs = 15_000)
    }
}
