package com.example.vad.sample

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.SystemClock
import com.example.vad.SileroVad
import com.example.vad.VadEvent
import com.example.vad.VadEventDetector
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * On Android 10+, monitor the exact recorder supplying the VAD. Android delivers
 * mono PCM16 at the requested client rate, converting the hardware format as needed.
 */
@TargetApi(29)
internal class MonitoredMicrophone(
    context: Context,
    private val sensitivity: Sensitivity,
    private val onFrame: (Float, VadEvent?, Long, Int) -> Unit,
    private val access: MicAccessTracker = MicAccessTracker(),
    private val onComplete: (Int?) -> Unit,
) {
    private val appContext = context.applicationContext
    private val stopping = AtomicBoolean(false)
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    fun start(): () -> Unit {
        Thread(::capture, "vad-monitored-mic").start()
        return { stopping.set(true) }
    }

    @SuppressLint("MissingPermission")
    private fun capture() {
        var stage = R.string.error_model
        var error: Int? = null
        try {
            if (stopping.get()) return
            SileroVad.fromAsset(appContext.assets, "silero_vad.onnx").use { model ->
                if (stopping.get()) return
                stage = R.string.error_mic
                val recorder = openRecorder()
                val callback = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                        // This callback is on AudioRecord, so the list describes
                        // this recorder only.
                        access.observe(configs.firstOrNull()?.isClientSilenced)
                    }
                }
                var registered = false
                try {
                    recorder.registerAudioRecordingCallback(Executor { it.run() }, callback)
                    registered = true
                    if (stopping.get()) return
                    recorder.startRecording()
                    check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    // Configuration publication may lag startRecording(). Do not
                    // publish inference until Android confirms unsilenced capture.
                    awaitAccess(recorder)
                    stage = R.string.error_stream
                    if (!stopping.get()) readFrames(recorder, model)
                } finally {
                    try {
                        if (registered) recorder.unregisterAudioRecordingCallback(callback)
                    } finally {
                        try {
                            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
                        } finally {
                            recorder.release()
                        }
                    }
                }
            }
        } catch (failure: MicFailure) {
            error = failure.messageId
        } catch (_: SecurityException) {
            error = R.string.mic_permission_needed
        } catch (_: Exception) {
            error = when (access.state) {
                MicAccess.SILENCED -> R.string.error_mic_silenced
                MicAccess.LOST -> R.string.error_mic_unverified
                else -> stage
            }
        } catch (_: LinkageError) {
            error = stage
        } finally {
            onComplete(error)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(): AudioRecord {
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        check(minBytes > 0)
        // Prefer the SDK's recognition source. Devices must support raw mono
        // 16 kHz capture, while the recognition source may have other rate limits.
        for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val recorder = try {
                AudioRecord(
                    source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minBytes, SAMPLE_RATE * 2 * 640 / 1_000),
                )
            } catch (_: IllegalArgumentException) {
                continue
            }
            if (recorder.state == AudioRecord.STATE_INITIALIZED && recorder.sampleRate == SAMPLE_RATE) {
                return recorder
            }
            recorder.release()
        }
        throw IllegalStateException("Could not initialize mono PCM16 recording at 16 kHz")
    }

    private fun awaitAccess(recorder: AudioRecord) {
        val deadline = SystemClock.elapsedRealtime() + 2_000L
        val pendingPcm = ShortArray(FRAME_SAMPLES)
        while (!stopping.get()) {
            checkAccess(recorder)
            if (access.state == MicAccess.AVAILABLE) return
            if (SystemClock.elapsedRealtime() >= deadline) throw MicFailure(R.string.error_mic_unverified)
            // Discard input before capture policy is verified, keeping the reader
            // current even if configuration publication takes several callbacks.
            check(recorder.read(pendingPcm, 0, pendingPcm.size, AudioRecord.READ_NON_BLOCKING) >= 0)
            Thread.sleep(10)
        }
    }

    private fun checkAccess(recorder: AudioRecord) {
        if (audioManager?.isMicrophoneMute == true) {
            access.observe(true)
        } else {
            access.observe(recorder.activeRecordingConfiguration?.isClientSilenced)
        }
        requireAccess()
    }

    private fun requireAccess() {
        when (access.state) {
            MicAccess.SILENCED -> throw MicFailure(R.string.error_mic_silenced)
            MicAccess.LOST -> throw MicFailure(R.string.error_mic_unverified)
            else -> Unit
        }
    }

    private fun readFrames(recorder: AudioRecord, model: SileroVad) {
        val detector = VadEventDetector(
            sensitivity.start, sensitivity.end, sensitivity.speechFrames, sensitivity.silenceFrames,
        )
        val pcm = ShortArray(FRAME_SAMPLES)
        val frame = FloatArray(FRAME_SAMPLES)
        var filled = 0
        var lastData = SystemClock.elapsedRealtime()
        var nextCheck = lastData
        var lastRead = lastData
        val bufferMillis = recorder.bufferSizeInFrames * 1_000L / SAMPLE_RATE

        fun emit(samples: Int) {
            // Check the current policy before each published frame, including
            // cases where the asynchronous system callback is delayed.
            checkAccess(recorder)
            nextCheck = SystemClock.elapsedRealtime() + 100L
            for (index in 0 until samples) frame[index] = pcm[index] / 32768f
            frame.fill(0f, fromIndex = samples)
            val started = System.nanoTime()
            val probability = model.process(frame)
            val event = detector.feed(probability)
            val nanos = System.nanoTime() - started
            if (!access.publishIfAvailable { onFrame(probability, event, nanos, samples) }) {
                requireAccess()
                throw MicFailure(R.string.error_mic_unverified)
            }
        }

        while (!stopping.get()) {
            requireAccess()
            val now = SystemClock.elapsedRealtime()
            if (now >= nextCheck) {
                checkAccess(recorder)
                nextCheck = now + 100L
            }
            check(now - lastRead < bufferMillis) { "Audio capture may have overrun its buffer" }
            lastRead = now
            val count = recorder.read(pcm, filled, pcm.size - filled, AudioRecord.READ_NON_BLOCKING)
            check(count >= 0)
            if (count == 0) {
                check(now - lastData < 2_000L) { "Microphone stopped delivering samples" }
                Thread.sleep(5)
                continue
            }
            lastData = now
            filled += count
            if (filled == pcm.size) {
                emit(filled)
                filled = 0
            }
        }
        // Flush only an uninterrupted stream, including the last partial frame.
        requireAccess()
        if (filled > 0) emit(filled)
    }

    private class MicFailure(val messageId: Int) : IllegalStateException()
}