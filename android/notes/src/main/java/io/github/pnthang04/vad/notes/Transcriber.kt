package io.github.pnthang04.vad.notes

import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Transcribes utterances one at a time, in the order in which they were spoken.
 * Recording never waits for recognition, so the queue is bounded by the audio it holds.
 * @param load Opens the recognizer. Runs on the worker thread, on first use and again after [release].
 * @param deliver Runs every callback, normally on the main thread.
 */
internal class Transcriber(
    private val load: () -> SpeechRecognizer,
    private val deliver: Executor,
    private val maxPendingSamples: Long = MAX_PENDING_SAMPLES,
) {
    // The worker ends when it is idle for a minute. Tasks run one at a time, so a later one is safe.
    private val worker = ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        Thread(it, "Transcriber")
    }.apply { allowCoreThreadTimeOut(true) }
    @Volatile private var recognizer: SpeechRecognizer? = null // Only used by worker tasks.
    private var samples = 0L

    /** Utterances that were accepted and whose result has not been delivered yet. */
    var pending = 0
        @Synchronized get
        private set

    /** Loads the recognizer ahead of the first utterance. */
    fun prepare(done: (Boolean) -> Unit) = worker.execute {
        val ready = runCatching { ready() }.isSuccess
        deliver.execute { done(ready) }
    }

    /**
     * Queues an utterance. Returns false, without a callback, when too much audio is waiting already.
     * @param done Receives the text, or null when recognition failed.
     */
    fun submit(audio: FloatArray, done: (String?) -> Unit): Boolean {
        synchronized(this) {
            if (samples + audio.size > maxPendingSamples) return false
            samples += audio.size
            pending++
        }
        worker.execute {
            val text = runCatching { ready().transcribe(audio) }.getOrNull()
            deliver.execute {
                synchronized(this) {
                    samples -= audio.size
                    pending--
                }
                done(text)
            }
        }
        return true
    }

    /** Frees the memory of the recognizer after the queued work. The next use loads it again. */
    fun release() = worker.execute {
        recognizer?.close()
        recognizer = null
    }

    private fun ready() = recognizer ?: load().also { recognizer = it }

    companion object {
        /** Five minutes of speech, about 19 MB. */
        const val MAX_PENDING_SAMPLES = 5L * 60 * 16_000
    }
}
