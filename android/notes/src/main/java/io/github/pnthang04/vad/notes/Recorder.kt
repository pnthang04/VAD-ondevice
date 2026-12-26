package io.github.pnthang04.vad.notes

import io.github.pnthang04.vad.RealtimeVadErrorCode
import io.github.pnthang04.vad.RealtimeVadException
import io.github.pnthang04.vad.UtteranceConfig
import io.github.pnthang04.vad.UtteranceSegmenter
import io.github.pnthang04.vad.VadAudioListener
import io.github.pnthang04.vad.VadConfig
import io.github.pnthang04.vad.VadEvent
import java.io.IOException
import java.util.concurrent.Executor

/** The part of the SDK stream that recording needs. */
internal interface Microphone {
    /** Starts asynchronously and later calls `onStopped`, or throws without any callback. */
    fun start()

    /** Finishes the stream and releases the microphone asynchronously. */
    fun close()
}

/**
 * Stores everything that the microphone hears and where the sentences are. A phone call or another app can take
 * the microphone away: what was said before is kept, and recording resumes when the microphone is free again.
 * Every member is used on the [main] thread only.
 * @param later Runs an action on the main thread after a number of milliseconds.
 */
internal class Recorder(
    private val library: Library,
    private val main: Executor,
    private val later: (Long, () -> Unit) -> Unit,
    private val clock: () -> Long,
    private val changed: () -> Unit,
    private val microphone: (VadAudioListener) -> Microphone,
) {
    enum class State { IDLE, STARTING, LISTENING, SPEAKING, INTERRUPTED, STOPPING }

    var state = State.IDLE
        private set

    /** The recording in progress, or null while the microphone is free. */
    var id: Long? = null
        private set
    var problem: Problem? = null
        private set

    @Volatile private var samples = 0L
    private var encoder = Adpcm.Encoder()
    private var stream: Stream? = null
    private var lostAt: Long? = null
    private var attempts = 0

    /** Length of the recorded audio. */
    val milliseconds: Long get() = samples * 1000 / RATE
    val active: Boolean get() = state != State.IDLE

    /** Requires the microphone permission. Returns the new recording, or null with a [problem]. */
    fun start(): Long? {
        if (active) return null
        problem = null
        samples = 0
        encoder = Adpcm.Encoder()
        lostAt = null
        attempts = 0
        val created = library.create().id
        id = created
        state = State.STARTING
        try {
            stream = Stream(created).also { it.open() }
        } catch (error: IllegalStateException) {
            problem = Problem.of(error)
            finish()
            return null
        }
        changed()
        return created
    }

    fun stop() {
        when (state) {
            State.IDLE, State.STOPPING -> return
            State.INTERRUPTED -> finish()
            else -> {
                state = State.STOPPING
                stream?.close()
            }
        }
        changed()
    }

    /** Stops because the audio cannot be stored any more. */
    fun storageFailed(error: IOException) {
        if (!active) return
        problem = Problem.of(error)
        stop()
    }

    private fun finish() {
        val finished = checkNotNull(id)
        stream = null
        id = null
        state = State.IDLE
        // Less than half a second is an accidental tap or a microphone that never opened.
        if (samples < RATE / 2) library.delete(finished) else library.complete(finished, samples)
        changed()
    }

    private fun stopped(recording: Long, error: Throwable?) {
        stream = null
        val lost = error as? RealtimeVadException
        when {
            id != recording -> return
            state == State.STOPPING || lost == null -> finish()
            // Nothing was heard yet, so the user is still looking at the screen and can act on the message.
            samples == 0L || lost.code !in TEMPORARY -> {
                problem = Problem.of(lost)
                finish()
            }
            else -> {
                if (lostAt == null) lostAt = clock()
                state = State.INTERRUPTED
                retry(recording)
                changed()
            }
        }
    }

    private fun retry(recording: Long) = later(minOf(1_000L shl minOf(attempts++, 3), MAX_WAIT)) {
        if (id == recording && state == State.INTERRUPTED) {
            try {
                stream = Stream(recording).also { it.open() }
            } catch (error: IllegalStateException) {
                stopped(recording, error)
            }
        }
    }

    /** One uninterrupted microphone stream. The callbacks run on SDK threads. */
    private inner class Stream(private val recording: Long) : VadAudioListener {
        private val input = microphone(this)
        private val segmenter = UtteranceSegmenter(DETECTION, SENTENCES)
        private val offset = samples
        private var frame = FloatArray(0)
        private var error: Throwable? = null
        private var heard = false

        fun open() = input.start()
        fun close() = input.close()

        override fun onAudio(frame: FloatArray, validSamples: Int) {
            this.frame = frame
            library.append(recording, encoder.encode(frame))
            samples += frame.size
        }

        override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
            // The recording stores whole frames, so the positions of the sentences count whole frames too.
            segmenter.feed(frame, probability)?.let { sentence(it.startSample, it.endSample) }
            if (!heard) main.execute { resumed() }
            heard = true
            if (event != null) main.execute {
                if (state == State.LISTENING || state == State.SPEAKING) {
                    state = if (event === VadEvent.SpeechStart) State.SPEAKING else State.LISTENING
                    changed()
                }
            }
        }

        override fun onError(error: Throwable) {
            this.error = error
        }

        override fun onStopped() {
            segmenter.finish()?.let { sentence(it.startSample, it.endSample) }
            main.execute { stopped(recording, error) }
        }

        private fun resumed() {
            if (state != State.STARTING && state != State.INTERRUPTED) return
            lostAt?.let { library.addGap(recording, offset, clock() - it) }
            lostAt = null
            attempts = 0
            state = State.LISTENING
            changed()
        }

        private fun sentence(start: Long, end: Long) = main.execute {
            library.addSentence(recording, offset + start, offset + end)
            changed()
        }
    }

    enum class Problem(val message: Int) {
        PERMISSION(R.string.mic_permission_needed),
        MICROPHONE(R.string.error_mic),
        SILENCED(R.string.error_mic_silenced),
        STORAGE(R.string.error_storage),
        INTERRUPTED(R.string.error_interrupted);

        companion object {
            fun of(error: Throwable): Problem = if (error is IOException) STORAGE else when (
                (error as? RealtimeVadException)?.code) {
                RealtimeVadErrorCode.PERMISSION_DENIED -> PERMISSION
                RealtimeVadErrorCode.MIC_UNAVAILABLE, RealtimeVadErrorCode.MIC_UNVERIFIED -> MICROPHONE
                RealtimeVadErrorCode.MIC_SILENCED -> SILENCED
                else -> INTERRUPTED
            }
        }
    }

    companion object {
        val DETECTION = VadConfig.SENSITIVE

        /**
         * On development recordings, ending a sentence after 0.8 s instead of 1.28 s of silence raised the
         * word error rate from 6.1% to 6.6%. Fifteen seconds bound the wait for text and the memory.
         */
        val SENTENCES = UtteranceConfig(maxDurationMs = 15_000)
        private const val MAX_WAIT = 8_000L

        /** Interruptions that end by themselves: a call, another recorder, a headset that was plugged in. */
        private val TEMPORARY = setOf(
            RealtimeVadErrorCode.MIC_SILENCED, RealtimeVadErrorCode.MIC_UNAVAILABLE, RealtimeVadErrorCode.MIC_UNVERIFIED,
            RealtimeVadErrorCode.AUDIO_ROUTE_CHANGED, RealtimeVadErrorCode.AUDIO_READ_FAILED,
            RealtimeVadErrorCode.QUEUE_OVERFLOW, RealtimeVadErrorCode.INTERNAL_ERROR,
        )
    }
}
