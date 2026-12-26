package io.github.pnthang04.vad

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Machine-readable reason why a realtime stream could not start or was interrupted. */
public enum class RealtimeVadErrorCode {
    CLOSED, ALREADY_RUNNING, INVALID_CONFIGURATION, PERMISSION_DENIED, MIC_UNAVAILABLE, MIC_SILENCED,
    AUDIO_ROUTE_CHANGED, AUDIO_READ_FAILED, QUEUE_OVERFLOW, MODEL_FAILED,
    CALLBACK_FAILED, AUDIO_FOCUS_LOST, INTERNAL_ERROR,
    /** Android did not confirm capture within two seconds, or withdrew its recording configuration. */
    MIC_UNVERIFIED,
}

/** Realtime failure with a stable [code] and an optional underlying platform cause. */
public class RealtimeVadException(
    public val code: RealtimeVadErrorCode,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

/** Callbacks run on SDK worker threads. Implementations must return promptly. */
public interface VadListener {
    /** On the inference thread: probability, optional transition, and inference + detector nanoseconds. */
    public fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long): Unit

    /** Terminal [RealtimeVadException] on the capture thread before [onStopped]. */
    public fun onError(error: Throwable): Unit

    /**
     * Microphone and model cleanup has completed. The stream can be restarted unless closed.
     * The next stream waits for this callback to return. Never wait for its callbacks here.
     */
    public fun onStopped(): Unit
}

/** Optional listener for hosts that need the actual audio duration of each frame. */
public interface VadFrameListener : VadListener {
    /**
     * On the inference thread, with the number of valid 16 kHz samples (1..512).
     * Only the final frame of a normal stop can have fewer than 512 samples.
     * Probability and event still describe the entire zero-padded model frame.
     */
    public fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long, validSamples: Int): Unit

    public override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long): Unit =
        onFrame(probability, event, processingTimeNanos, 512)
}

/**
 * Optional listener for hosts that need the audio of each spoken turn, for example to transcribe it.
 * Can be combined with [VadFrameListener].
 */
public interface VadUtteranceListener : VadListener {
    /** Read once when a stream starts. */
    public val utteranceConfig: UtteranceConfig get() = UtteranceConfig()

    /**
     * On the inference thread, after [onFrame] for the frame that completed the utterance.
     * A normal stop completes an open utterance. An interrupted stream discards it.
     */
    public fun onUtterance(utterance: Utterance): Unit
}

/** Optional listener for hosts that keep the recording. Can be combined with the other listeners. */
public interface VadAudioListener : VadListener {
    /**
     * On the inference thread, before [onFrame] for the same frame.
     * @param frame 512 mono 16 kHz samples in [-1, 1]. The array is reused, so copy what you keep.
     * @param validSamples Samples before zero padding, in 1..512. Only the last frame can be partial.
     */
    public fun onAudio(frame: FloatArray, validSamples: Int): Unit
}

/**
 * Foreground microphone VAD. The host grants RECORD_AUDIO and manages its own lifecycle
 * and playback audio focus. To capture with the screen off, run it from a microphone foreground service.
 * Each successful [start] creates an independent stream.
 * Lifecycle methods are thread-safe and can be called from callbacks.
 */
public class RealtimeVad private constructor(
    context: Context,
    private val listener: VadListener,
    private val modelAsset: String,
    private val startThreshold: Float,
    private val endThreshold: Float,
    private val minSpeechFrames: Int,
    private val minSilenceFrames: Int,
    private val captureStatus: CaptureStatus,
) : AutoCloseable {
    /**
     * Creates an idle foreground microphone detector using a model asset in the host app.
     * Thresholds and consecutive frame counts configure hysteresis for 32 ms frames.
     * @param context Application or activity context; the application context is retained.
     * @param listener Receives callbacks on SDK workers and must return promptly.
     * @param modelAsset Asset path for the bundled or a compatible custom ONNX model.
     * @param startThreshold Inclusive speech threshold, in 0..1.
     * @param endThreshold Exclusive silence threshold, in 0..startThreshold.
     * @param minSpeechFrames Positive number of consecutive speech frames.
     * @param minSilenceFrames Positive number of consecutive silence frames.
     * Invalid threshold or frame-count configuration is rejected by [start].
     */
    public constructor(
        context: Context,
        listener: VadListener,
        modelAsset: String = "silero_vad.onnx",
        startThreshold: Float = 0.5f,
        endThreshold: Float = 0.35f,
        minSpeechFrames: Int = 3,
        minSilenceFrames: Int = 10,
    ) : this(context, listener, modelAsset, startThreshold, endThreshold, minSpeechFrames,
        minSilenceFrames, PlatformCaptureStatus)

    /** Creates an idle detector from a [VadConfig], such as [VadConfig.PRECISE]. */
    public constructor(
        context: Context,
        listener: VadListener,
        config: VadConfig,
        modelAsset: String = "silero_vad.onnx",
    ) : this(context, listener, modelAsset, config.startThreshold, config.endThreshold, config.minSpeechFrames,
        config.minSilenceFrames, PlatformCaptureStatus)

    internal constructor(context: Context, listener: VadListener, captureStatus: CaptureStatus) :
        this(context, listener, "silero_vad.onnx", 0.5f, 0.35f, 3, 10, captureStatus)

    private val appContext = context.applicationContext ?: context
    private val lock = Any()
    private var active: CaptureRun? = null
    private var closed = false
    private var previousCompletion = CountDownLatch(0)

    /**
     * Starts asynchronously. Every accepted start ends with [VadListener.onStopped].
     * A rejected start produces no callbacks. A startup failure after acceptance invokes
     * [VadListener.onError] followed by [VadListener.onStopped].
     * @throws RealtimeVadException when the configuration, lifecycle or permission is invalid.
     */
    public fun start(): Unit {
        synchronized(lock) {
            if (closed) throw RealtimeVadException(RealtimeVadErrorCode.CLOSED, "VAD is closed")
            if (active != null) {
                throw RealtimeVadException(RealtimeVadErrorCode.ALREADY_RUNNING, "VAD is running or stopping")
            }
            try {
                VadEventDetector(startThreshold, endThreshold, minSpeechFrames, minSilenceFrames)
            } catch (error: IllegalArgumentException) {
                throw RealtimeVadException(RealtimeVadErrorCode.INVALID_CONFIGURATION, "Invalid VAD configuration", error)
            }
            if (!hasPermission()) {
                throw RealtimeVadException(RealtimeVadErrorCode.PERMISSION_DENIED, "RECORD_AUDIO permission is required")
            }
            val run = CaptureRun()
            val preceding = previousCompletion
            val thread = Thread({ capture(run, preceding) }, "RealtimeVad")
            active = run
            try {
                thread.start()
            } catch (error: Throwable) {
                active = null
                throw RealtimeVadException(RealtimeVadErrorCode.INTERNAL_ERROR, "Cannot start capture thread", error)
            }
        }
    }

    /** Requests normal asynchronous stop, draining accepted PCM and padding the final frame.
     * Calling repeatedly or while idle is safe.
     */
    public fun stop(): Unit {
        synchronized(lock) { active?.stopping?.set(true) }
    }

    /**
     * Requests terminal interruption when the host's audio focus policy requires capture to stop.
     * The SDK does not request playback audio focus for microphone-only capture.
     * A callback already in progress may finish before the terminal error is delivered.
     */
    public fun interruptForAudioFocusLoss(): Unit {
        synchronized(lock) {
            active?.let {
                if (!it.finishing) it.fail(RealtimeVadException(RealtimeVadErrorCode.AUDIO_FOCUS_LOST, "Host reported audio focus loss"))
            }
        }
    }

    /**
     * Permanently closes this instance, idempotently. Active capture stops asynchronously,
     * as with [stop]; wait for [VadListener.onStopped] outside SDK callbacks before starting
     * another recorder that needs exclusive microphone access.
     */
    public override fun close(): Unit {
        synchronized(lock) {
            closed = true
            active?.stopping?.set(true)
        }
    }

    internal class CaptureRun {
        var finishing = false // Guarded by the lifecycle lock.
        val completion = CountDownLatch(1)
        val stopping = AtomicBoolean(false)
        val failure = AtomicReference<RealtimeVadException?>(null)
        private val publicationLock = ReentrantLock()

        fun fail(error: RealtimeVadException) {
            failure.compareAndSet(null, error)
            stopping.set(true)
        }

        // Serialize policy observations and publication so no later callback can
        // publish a frame after a terminal capture status has been observed.
        fun checkCapture(checkWhileStopping: Boolean = false, check: () -> Boolean): Boolean = publicationLock.withLock {
            if (!checkWhileStopping && stopping.get()) return@withLock false
            try {
                check()
            } catch (error: RealtimeVadException) {
                fail(error)
                false
            }
        }

        // Capture must continue reading when a host callback is slow. Retry
        // policy polling on the next read; a full queue terminates the stream.
        fun tryCheckCapture(check: () -> Boolean): Boolean {
            if (!publicationLock.tryLock()) return !stopping.get()
            return try {
                checkCapture(check = check)
            } finally {
                publicationLock.unlock()
            }
        }

        fun publishFrame(publish: () -> Unit) {
            publicationLock.withLock {
                if (failure.get() == null) publish()
            }
        }
    }

    private fun hasPermission(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun capture(run: CaptureRun, preceding: CountDownLatch) {
        try {
            preceding.await()
            if (!run.stopping.get()) {
                val model = try {
                    SileroVad.fromAsset(appContext.assets, modelAsset)
                } catch (error: Throwable) {
                    throw RealtimeVadException(RealtimeVadErrorCode.MODEL_FAILED, "Cannot load VAD model", error)
                }
                model.use {
                    if (!run.stopping.get()) captureAudio(run, model)
                }
            }
        } catch (error: Throwable) {
            run.fail(classify(error))
        } finally {
            val failure = synchronized(lock) {
                // Prevent a late interruption from changing an already completed stream.
                run.finishing = true
                run.failure.get()
            }
            if (failure != null) {
                Log.e("RealtimeVad", "Capture failed: ${failure.code}", failure)
                try {
                    listener.onError(failure)
                } catch (error: Throwable) {
                    Log.e("RealtimeVad", "Listener onError failed", error)
                }
            }
            synchronized(lock) {
                active = null
                previousCompletion = run.completion
            }
            try {
                listener.onStopped()
            } catch (error: Throwable) {
                Log.e("RealtimeVad", "Listener onStopped failed", error)
            } finally {
                run.completion.countDown()
            }
        }
    }

    private fun classify(error: Throwable): RealtimeVadException = when (error) {
        is RealtimeVadException -> error
        is VadInferenceException -> RealtimeVadException(RealtimeVadErrorCode.MODEL_FAILED, "Model operation failed", error)
        is SecurityException -> RealtimeVadException(RealtimeVadErrorCode.PERMISSION_DENIED, "Microphone permission denied", error)
        else -> RealtimeVadException(RealtimeVadErrorCode.INTERNAL_ERROR, "Realtime VAD failed", error)
    }

    private fun captureAudio(run: CaptureRun, model: SileroVad) {
        val queue = ArrayBlockingQueue<ShortArray>(32)
        val done = AtomicBoolean(false)
        val record = openRecorder(run) ?: return
        var inference: Thread? = null
        var recordingCallback: AudioManager.AudioRecordingCallback? = null
        val health = CaptureHealth(SystemClock.elapsedRealtime())
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val callback = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                        if (Build.VERSION.SDK_INT < 29) return
                        run.checkCapture {
                            // Confirmation comes from polling the active recorder;
                            // callbacks also catch transient silencing or loss.
                            when {
                                configs.any { it.isClientSilenced } -> health.checkSilenced(true, SystemClock.elapsedRealtime())
                                configs.isEmpty() -> health.checkSilenced(null, SystemClock.elapsedRealtime())
                                else -> true
                            }
                        }
                    }
                }
                record.registerAudioRecordingCallback(Executor { it.run() }, callback)
                recordingCallback = callback
            }
            val sampleRate = record.sampleRate
            inference = Thread({
                try {
                    val detector = VadEventDetector(startThreshold, endThreshold, minSpeechFrames, minSilenceFrames)
                    val utterances = (listener as? VadUtteranceListener)?.let {
                        UtteranceSegmenter(
                            VadConfig(startThreshold, endThreshold, minSpeechFrames, minSilenceFrames),
                            hostCallback { it.utteranceConfig },
                        )
                    }
                    val assembler = PcmFrameAssembler(sampleRate) { frame, validSamples ->
                        if (run.failure.get() == null) {
                            val start = System.nanoTime()
                            val probability = try {
                                model.process(frame)
                            } catch (error: Throwable) {
                                throw RealtimeVadException(RealtimeVadErrorCode.MODEL_FAILED, "Inference failed", error)
                            }
                            val event = detector.feed(probability)
                            val elapsed = System.nanoTime() - start
                            val utterance = utterances?.feed(frame, probability, validSamples)
                            run.publishFrame {
                                hostCallback {
                                    if (listener is VadAudioListener) listener.onAudio(frame, validSamples)
                                    if (listener is VadFrameListener) {
                                        listener.onFrame(probability, event, elapsed, validSamples)
                                    } else {
                                        listener.onFrame(probability, event, elapsed)
                                    }
                                    publish(utterance)
                                }
                            }
                        }
                    }
                    while (run.failure.get() == null && (!done.get() || queue.isNotEmpty())) {
                        val chunk = queue.poll(20, TimeUnit.MILLISECONDS) ?: continue
                        if (run.failure.get() == null) assembler.accept(chunk, chunk.size)
                    }
                    if (run.failure.get() == null) assembler.finish()
                    if (run.failure.get() == null) {
                        val utterance = utterances?.finish()
                        run.publishFrame { hostCallback { publish(utterance) } }
                    }
                } catch (error: Throwable) {
                    run.fail(classify(error))
                }
            }, "RealtimeVadInference")
            inference.start()
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val samples = ShortArray(sampleRate / 50)
            val audioManager = appContext.getSystemService(AudioManager::class.java)
            var nextCheck = 0L
            var verified = false
            while (!run.stopping.get()) {
                val now = SystemClock.elapsedRealtime()
                // Serialize route and recording observations with frame publication,
                // without letting a slow application callback block audio reads.
                if (!run.tryCheckCapture {
                    health.checkRoute(captureStatus.routeId(record))
                    if (now >= nextCheck) {
                        val silenced = captureStatus.silenced(record)
                        verified = health.checkRecording(
                            permission = hasPermission(),
                            recording = record.recordingState == AudioRecord.RECORDSTATE_RECORDING,
                            silenced = if (audioManager?.isMicrophoneMute == true) true else silenced,
                            nowMs = now,
                        )
                        nextCheck = now + 100
                    }
                    true
                }) break
                if (run.stopping.get()) break
                val count = record.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
                if (count < 0) {
                    // The failed read has already happened. A concurrent stop
                    // must not hide it or drain queued PCM as a normal EOF.
                    run.checkCapture(checkWhileStopping = true) {
                        health.checkRead(count, SystemClock.elapsedRealtime(), ::hasPermission)
                        true
                    }
                    if (run.stopping.get()) break
                } else if (count == 0) {
                    run.tryCheckCapture {
                        health.checkRead(count, SystemClock.elapsedRealtime(), ::hasPermission)
                        true
                    }
                    if (run.stopping.get()) break
                } else {
                    health.checkRead(count, SystemClock.elapsedRealtime(), ::hasPermission)
                }
                if (count == 0) {
                    Thread.sleep(5)
                } else if (verified && run.failure.get() == null && !queue.offer(samples.copyOf(count))) {
                    throw RealtimeVadException(RealtimeVadErrorCode.QUEUE_OVERFLOW, "Audio capture queue overflow")
                }
            }
        } catch (error: Throwable) {
            run.fail(classify(error))
        } finally {
            try {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        recordingCallback?.let { record.unregisterAudioRecordingCallback(it) }
                    }
                } finally {
                    try {
                        if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
                    } finally {
                        record.release()
                    }
                }
            } catch (error: Throwable) {
                run.fail(classify(error))
            } finally {
                done.set(true)
                // Never release native model resources while inference could still be using them.
                var interrupted = false
                inference?.let { worker ->
                    while (worker.isAlive) {
                        try {
                            worker.join()
                        } catch (_: InterruptedException) {
                            interrupted = true
                        }
                    }
                }
                if (interrupted) Thread.currentThread().interrupt()
            }
        }
    }

    private fun publish(utterance: Utterance?) {
        if (utterance != null) (listener as VadUtteranceListener).onUtterance(utterance)
    }

    private inline fun <T> hostCallback(call: () -> T): T = try {
        call()
    } catch (error: Throwable) {
        throw RealtimeVadException(RealtimeVadErrorCode.CALLBACK_FAILED, "Listener callback failed", error)
    }

    private fun openRecorder(run: CaptureRun): AudioRecord? {
        var lastError: Exception? = null
        // Keep the recognition source preferred at every supported rate. Some
        // devices only expose mono PCM through the general microphone source.
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            for (rate in intArrayOf(16000, 48000, 44100)) {
                if (run.stopping.get()) return null
                if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    throw RealtimeVadException(RealtimeVadErrorCode.PERMISSION_DENIED, "Microphone permission denied")
                }
                val minBytes = AudioRecord.getMinBufferSize(
                    rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBytes <= 0) continue
                var candidate: AudioRecord? = null
                try {
                    candidate = AudioRecord(
                        source,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        maxOf(minBytes, rate * 2 / 10),
                    )
                    check(candidate.state == AudioRecord.STATE_INITIALIZED)
                    if (run.stopping.get()) {
                        candidate.release()
                        return null
                    }
                    candidate.startRecording()
                    check(candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    return candidate
                } catch (error: SecurityException) {
                    candidate?.release()
                    throw error
                } catch (error: Exception) {
                    candidate?.release()
                    lastError = error
                }
            }
        }
        if (run.stopping.get()) return null
        if (!hasPermission()) {
            throw RealtimeVadException(RealtimeVadErrorCode.PERMISSION_DENIED, "Microphone permission denied", lastError)
        }
        throw RealtimeVadException(RealtimeVadErrorCode.MIC_UNAVAILABLE, "Cannot start mono PCM16 microphone", lastError)
    }
}

/** Platform observations used by the capture health policy. */
internal interface CaptureStatus {
    fun routeId(record: AudioRecord): Int?
    fun silenced(record: AudioRecord): Boolean?
}

private object PlatformCaptureStatus : CaptureStatus {
    override fun routeId(record: AudioRecord): Int? = record.routedDevice?.id

    override fun silenced(record: AudioRecord): Boolean? = if (Build.VERSION.SDK_INT >= 29) {
        record.activeRecordingConfiguration?.isClientSilenced
    } else false
}

/** Capture health policy, independent of Android services and usable from JVM tests. */
internal class CaptureHealth(private val startMs: Long) {
    private var lastReadMs = startMs
    private var route: Int? = null
    private var recordingVerified = false

    fun checkRoute(id: Int?) {
        val previous = route
        if (previous != null && previous != id) {
            throw RealtimeVadException(RealtimeVadErrorCode.AUDIO_ROUTE_CHANGED, "Microphone route changed")
        }
        route = id
    }

    fun checkRecording(permission: Boolean, recording: Boolean, silenced: Boolean?, nowMs: Long): Boolean {
        if (!permission) throw RealtimeVadException(RealtimeVadErrorCode.PERMISSION_DENIED, "Microphone permission revoked")
        if (!recording) throw RealtimeVadException(RealtimeVadErrorCode.MIC_UNAVAILABLE, "Microphone stopped recording")
        return checkSilenced(silenced, nowMs)
    }

    fun checkSilenced(silenced: Boolean?, nowMs: Long): Boolean {
        if (silenced == true) throw RealtimeVadException(RealtimeVadErrorCode.MIC_SILENCED, "Android silenced microphone capture")
        if (silenced == null) {
            if (recordingVerified || nowMs - startMs >= 2000) {
                throw RealtimeVadException(RealtimeVadErrorCode.MIC_UNVERIFIED, "Cannot verify microphone capture")
            }
            return false
        }
        recordingVerified = true
        return true
    }

    fun checkRead(count: Int, nowMs: Long, hasPermission: () -> Boolean) {
        if (count < 0) {
            val code = if (hasPermission()) RealtimeVadErrorCode.AUDIO_READ_FAILED else RealtimeVadErrorCode.PERMISSION_DENIED
            throw RealtimeVadException(code, "AudioRecord.read failed: $count")
        }
        if (count > 0) lastReadMs = nowMs
        else if (nowMs - lastReadMs >= 2000) {
            val code = if (hasPermission()) RealtimeVadErrorCode.MIC_UNAVAILABLE else RealtimeVadErrorCode.PERMISSION_DENIED
            throw RealtimeVadException(code, "No microphone samples for two seconds")
        }
    }
}
