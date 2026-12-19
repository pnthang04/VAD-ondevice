package com.example.vad.sample

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.vad.RealtimeVad
import com.example.vad.RealtimeVadErrorCode
import com.example.vad.RealtimeVadException
import com.example.vad.VadEvent
import com.example.vad.VadListener
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : VadActivity() {
    private var requesting = false

    override fun onStartRequested() {
        if (requesting) return
        when {
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ->
                startStream()
            shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) ->
                showPermissionDialog(canRequest = true)
            else -> requestMicrophone()
        }
    }

    private fun requestMicrophone() {
        requesting = true
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE_REQUEST)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != MICROPHONE_REQUEST) return
        requesting = false
        when (grantResults.firstOrNull()) {
            PackageManager.PERMISSION_GRANTED -> startStream()
            PackageManager.PERMISSION_DENIED -> {
                showError(R.string.mic_permission_needed)
                if (!isFinishing && !isDestroyed) {
                    showPermissionDialog(shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
                }
            }
        }
    }

    private fun showPermissionDialog(canRequest: Boolean) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.mic_permission_needed)
            .setMessage(R.string.mic_permission_explanation)
            .setNegativeButton(R.string.cancel, null)
        if (canRequest) {
            dialog.setPositiveButton(R.string.allow_mic) { _, _ -> requestMicrophone() }
            dialog.setNeutralButton(R.string.open_settings) { _, _ -> openSettings() }
        } else {
            dialog.setPositiveButton(R.string.open_settings) { _, _ -> openSettings() }
        }
        dialog.show()
    }

    private fun openSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    override fun openStream(stream: Stream, sensitivity: Sensitivity): () -> Unit {
        if (!micInUse.compareAndSet(false, true)) throw MicClosingException()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return MonitoredMicrophone(applicationContext, sensitivity, stream::frame) { error ->
                    micInUse.set(false)
                    completeStream(stream, error)
                }.start()
            }
            // Before Android 10, competing captures fail to start. Also
            // recognize the system-wide microphone mute on those releases.
            val audioManager = applicationContext.getSystemService(AudioManager::class.java)
            lateinit var engine: RealtimeVad
            engine = RealtimeVad(
                context = applicationContext,
                listener = object : VadListener {
                    private var errorMessage: Int? = null
                    private var muted = false

                    override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
                        if (muted) return
                        if (audioManager?.isMicrophoneMute == true) {
                            muted = true
                            errorMessage = R.string.error_mic_silenced
                            engine.stop()
                            return
                        }
                        stream.frame(probability, event, processingTimeNanos)
                    }

                    override fun onError(error: Throwable) {
                        if (!muted) errorMessage = micError(error)
                    }

                    override fun onStopped() {
                        micInUse.set(false)
                        completeStream(stream, errorMessage)
                    }
                },
                startThreshold = sensitivity.start,
                endThreshold = sensitivity.end,
                minSpeechFrames = sensitivity.speechFrames,
                minSilenceFrames = sensitivity.silenceFrames,
            )
            engine.start()
            return engine::stop
        } catch (error: Throwable) {
            micInUse.set(false)
            throw error
        }
    }

    override fun startError(error: Exception): Int = micError(error)

    private fun micError(error: Throwable): Int = when {
        error is MicClosingException -> R.string.mic_closing
        error is SecurityException || checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED -> R.string.mic_permission_needed
        error is RealtimeVadException -> when (error.code) {
            RealtimeVadErrorCode.PERMISSION_DENIED -> R.string.mic_permission_needed
            RealtimeVadErrorCode.MIC_UNAVAILABLE -> R.string.error_mic
            RealtimeVadErrorCode.MIC_SILENCED -> R.string.error_mic_silenced
            RealtimeVadErrorCode.MODEL_FAILED -> R.string.error_model
            RealtimeVadErrorCode.ALREADY_RUNNING -> R.string.mic_closing
            else -> R.string.error_stream
        }
        error is com.example.vad.VadInferenceException -> R.string.error_model
        error.stackTrace.any { it.className == "com.example.vad.RealtimeVad" && it.methodName == "openRecorder" } ->
            R.string.error_mic
        else -> R.string.error_stream
    }

    private class MicClosingException : IllegalStateException()

    companion object {
        private const val MICROPHONE_REQUEST = 1
        private val micInUse = AtomicBoolean(false)
    }
}
