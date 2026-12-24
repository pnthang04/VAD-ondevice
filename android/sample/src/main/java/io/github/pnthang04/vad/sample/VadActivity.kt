package io.github.pnthang04.vad.sample

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.github.pnthang04.vad.VadEvent

abstract class VadActivity : Activity() {
    protected class Stream(sensitivity: Sensitivity) {
        internal val stats = SessionStats(sensitivity)

        fun frame(probability: Float, event: VadEvent?, nanos: Long, samples: Int = FRAME_SAMPLES) {
            stats.add(probability, event, nanos, samples)
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var screen: VadScreen
    private var stream: Stream? = null
    private var cancel: (() -> Unit)? = null
    private var visible = false
    private var stopping = false
    private var lastElapsed = -1L
    private var sensitivity = Sensitivity.DEFAULT
    protected open val replay = false

    private val refresh = object : Runnable {
        override fun run() {
            val current = stream ?: return
            if (!visible || stopping) return
            val snapshot = current.stats.snapshot()
            if (snapshot.elapsed != lastElapsed) {
                lastElapsed = snapshot.elapsed
                screen.show(snapshot, sensitivity)
            }
            ui.postDelayed(this, 40L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("vad", MODE_PRIVATE)
        val saved = preferences.getString("sensitivity", null)
        sensitivity = Sensitivity.entries.find { it.name == saved } ?: Sensitivity.DEFAULT
        screen = VadScreen(this, replay, sensitivity, {
            if (stream == null) onStartRequested() else stopStream()
        }, {
            if (stream == null) {
                val labels = Sensitivity.entries.map { getString(it.label) }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle(R.string.sensitivity)
                    .setSingleChoiceItems(labels, sensitivity.ordinal) { dialog, which ->
                        sensitivity = Sensitivity.entries[which]
                        preferences.edit().putString("sensitivity", sensitivity.name).apply()
                        screen.selectSensitivity(sensitivity)
                        dialog.dismiss()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }, if (replay) null else {
            { startActivity(Intent(this, DeviceCheckActivity::class.java)) }
        })
        setContentView(screen.root)
        screen.root.requestApplyInsets()
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        visible = false
        stopStream()
        super.onStop()
    }

    protected open fun onStartRequested() = startStream()

    protected abstract fun openStream(stream: Stream, sensitivity: Sensitivity): () -> Unit

    protected fun startStream() {
        if (!visible || stream != null) return
        val current = Stream(sensitivity)
        stream = current
        lastElapsed = 0L
        screen.begin(sensitivity)
        try {
            cancel = openStream(current, sensitivity)
            ui.postDelayed(refresh, 40L)
        } catch (error: Exception) {
            completeStream(current, startError(error))
        }
    }

    protected open fun startError(error: Exception): Int = R.string.error_stream

    protected fun showError(message: Int) {
        screen.status(message)
    }

    // Worker calls this only after releasing its resources.
    protected fun completeStream(current: Stream, error: Int? = null) {
        current.stats.finish()
        ui.post {
            if (isDestroyed || stream !== current) return@post
            ui.removeCallbacks(refresh)
            stream = null
            cancel = null
            val wasStopping = stopping
            stopping = false
            screen.finish(current.stats.snapshot(), sensitivity, error ?: if (replay && !wasStopping) {
                R.string.replay_finished
            } else {
                R.string.stopped
            })
        }
    }

    private fun stopStream() {
        if (stream == null || stopping) return
        stopping = true
        ui.removeCallbacks(refresh)
        screen.stopping()
        cancel?.invoke()
    }
}
