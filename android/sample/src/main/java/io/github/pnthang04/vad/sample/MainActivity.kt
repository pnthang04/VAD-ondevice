package io.github.pnthang04.vad.sample

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import io.github.pnthang04.vad.RealtimeVad
import io.github.pnthang04.vad.RealtimeVadErrorCode
import io.github.pnthang04.vad.RealtimeVadException
import io.github.pnthang04.vad.VadEvent
import io.github.pnthang04.vad.VadFrameListener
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
            val engine = RealtimeVad(
                context = applicationContext,
                listener = object : VadFrameListener {
                    private var errorMessage: Int? = null

                    override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long, validSamples: Int) {
                        stream.frame(probability, event, processingTimeNanos, validSamples)
                    }

                    override fun onError(error: Throwable) {
                        errorMessage = micError(error)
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
            return engine::close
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
            RealtimeVadErrorCode.MIC_UNVERIFIED -> R.string.error_mic_unverified
            RealtimeVadErrorCode.MODEL_FAILED -> R.string.error_model
            RealtimeVadErrorCode.ALREADY_RUNNING -> R.string.mic_closing
            else -> R.string.error_stream
        }
        else -> R.string.error_stream
    }

    private class MicClosingException : IllegalStateException()

    companion object {
        private const val MICROPHONE_REQUEST = 1
        private val micInUse = AtomicBoolean(false)
    }
}
