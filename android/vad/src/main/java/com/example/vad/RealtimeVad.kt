package com.example.vad

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Frame callbacks run on the inference thread and should return promptly. */
interface VadListener {
    fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long)
    fun onError(error: Throwable)
    fun onStopped()
}

/**
 * Microphone VAD. Requires RECORD_AUDIO permission before start().
 * Each start creates an independent stream. stop() requests asynchronous shutdown;
 * onStopped() signals that the microphone and model have been released.
 */
class RealtimeVad(
    context: Context,
    private val listener: VadListener,
    private val modelAsset: String = "silero_vad.onnx",
    private val startThreshold: Float = 0.5f,
    private val endThreshold: Float = 0.35f,
    private val minSpeechFrames: Int = 3,
    private val minSilenceFrames: Int = 10,
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var worker: Thread? = null
    @Volatile private var stopping = false

    fun start() {
        VadEventDetector(startThreshold, endThreshold, minSpeechFrames, minSilenceFrames)
        synchronized(lock) {
            check(worker == null) { "VAD is already running or stopping" }
            check(appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                "RECORD_AUDIO permission is required"
            }
            stopping = false
            val thread = Thread(::capture, "RealtimeVad")
            worker = thread
            try {
                thread.start()
            } catch (error: Throwable) {
                worker = null
                throw error
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            if (worker != null) stopping = true
        }
    }

    private fun capture() {
        var failure: Throwable? = null
        try {
            if (!stopping) {
                SileroVad.fromAsset(appContext.assets, modelAsset).use { model ->
                    if (stopping) return
                    val record = openRecorder()
                    val sampleRate = record.sampleRate
                    val queue = ArrayBlockingQueue<ShortArray>(32)
                    val inferenceFailure = AtomicReference<Throwable?>(null)
                    val done = java.util.concurrent.atomic.AtomicBoolean(false)
                    var inference: Thread? = null
                    try {
                        inference = Thread({
                            try {
                                val detector = VadEventDetector(startThreshold, endThreshold, minSpeechFrames, minSilenceFrames)
                                val assembler = PcmFrameAssembler(sampleRate) { frame ->
                                    val start = System.nanoTime()
                                    val p = model.process(frame)
                                    val event = detector.feed(p)
                                    listener.onFrame(p, event, System.nanoTime() - start)
                                }
                                while (!done.get() || queue.isNotEmpty()) {
                                    val chunk = queue.poll(20, TimeUnit.MILLISECONDS) ?: continue
                                    assembler.accept(chunk, chunk.size)
                                }
                                if (inferenceFailure.get() == null) assembler.finish()
                            } catch (error: Throwable) {
                                inferenceFailure.compareAndSet(null, error)
                            }
                        }, "RealtimeVadInference")
                        inference.start()
                        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                        val samples = ShortArray(sampleRate / 50)
                        while (!stopping && inferenceFailure.get() == null) {
                            val count = record.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
                            check(count >= 0) { "AudioRecord.read failed: $count" }
                            if (count == 0) {
                                Thread.sleep(5)
                            } else if (!queue.offer(samples.copyOf(count))) {
                                throw IllegalStateException("Audio capture queue overflow; stream is discontinuous")
                            }
                        }
                    } catch (error: Throwable) {
                        inferenceFailure.compareAndSet(null, error)
                    } finally {
                        try {
                            try {
                                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
                            } finally {
                                record.release()
                            }
                        } catch (error: Throwable) {
                            inferenceFailure.compareAndSet(null, error)
                        } finally {
                            done.set(true)
                            inference?.join()
                        }
                        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
                    }
                    failure = inferenceFailure.get()
                }
            }
        } catch (error: Throwable) {
            failure = failure ?: error
        } finally {
            try {
                failure?.let { listener.onError(it) }
            } finally {
                synchronized(lock) { worker = null }
                listener.onStopped()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(): AudioRecord {
        var lastError: Exception? = null
        for (rate in intArrayOf(16000, 48000, 44100)) {
            val minBytes = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBytes <= 0) continue
            var candidate: AudioRecord? = null
            try {
                candidate = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBytes, rate * 2 / 10),
                )
                check(candidate.state == AudioRecord.STATE_INITIALIZED)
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
        throw IllegalStateException("Could not start mono PCM16 recording at 16, 48 or 44.1 kHz", lastError)
    }
}
