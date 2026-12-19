package com.example.vad.sample

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.vad.RealtimeVad
import com.example.vad.VadEvent
import com.example.vad.VadListener
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var probability: TextView
    private lateinit var latency: TextView
    private lateinit var toggle: Button
    private var vad: RealtimeVad? = null
    private var stopping = false
    private var visible = false
    private var sessionId = 0
    private var lastUiUpdateNanos = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val padding = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(
                    padding + insets.systemWindowInsetLeft,
                    padding + insets.systemWindowInsetTop,
                    padding + insets.systemWindowInsetRight,
                    padding + insets.systemWindowInsetBottom,
                )
                insets
            }
        }
        status = TextView(this).apply { text = "Chưa thu âm"; textSize = 24f }
        probability = TextView(this).apply { text = "Xác suất: —"; textSize = 18f }
        latency = TextView(this).apply { text = "Thời gian xử lý: —"; textSize = 18f }
        toggle = Button(this).apply {
            text = "Bắt đầu"
            setOnClickListener {
                if (vad != null) stopVad() else requestMicrophone()
            }
        }
        layout.addView(status)
        layout.addView(probability)
        layout.addView(latency)
        layout.addView(toggle)
        setContentView(layout)
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        visible = false
        stopVad()
        super.onStop()
    }

    private fun requestMicrophone() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVad()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MICROPHONE_REQUEST)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != MICROPHONE_REQUEST) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            if (visible) startVad()
        } else {
            status.text = "Cần quyền sử dụng mic"
        }
    }

    private fun startVad() {
        if (vad != null) return
        status.text = "Đang khởi động…"
        probability.text = "Xác suất: —"
        latency.text = "Thời gian xử lý: —"
        toggle.text = "Dừng"
        stopping = false

        val currentSession = ++sessionId
        val engine = RealtimeVad(this, object : VadListener {
            private var speech = false
            private var failed = false
            private var lastCallbackUiNanos = 0L

            override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
                when (event) {
                    VadEvent.SpeechStart -> speech = true
                    VadEvent.SpeechEnd -> speech = false
                    null -> Unit
                }
                val now = System.nanoTime()
                if (event == null && now - lastCallbackUiNanos < UI_UPDATE_INTERVAL_NANOS) return
                lastCallbackUiNanos = now
                val speaking = speech
                runOnUiThread {
                    if (sessionId == currentSession && vad != null &&
                        !stopping && visible && !isDestroyed
                    ) {
                        status.text = if (speaking) "Đang nói" else "Im lặng"
                        this@MainActivity.probability.text = String.format(
                            Locale.US, "Xác suất: %.3f", probability,
                        )
                        latency.text = String.format(
                            Locale.US, "Thời gian xử lý: %.2f ms", processingTimeNanos / 1_000_000.0,
                        )
                    }
                }
            }

            override fun onError(error: Throwable) {
                failed = true
                runOnUiThread {
                    if (sessionId == currentSession && vad != null && !isDestroyed) {
                        status.text = "Lỗi: ${error.message ?: error.javaClass.simpleName}"
                    }
                }
            }

            override fun onStopped() {
                val hadError = failed
                runOnUiThread {
                    if (sessionId != currentSession || vad == null) return@runOnUiThread
                    vad = null
                    stopping = false
                    if (!isDestroyed) {
                        toggle.isEnabled = true
                        toggle.text = "Bắt đầu"
                        if (!hadError) status.text = "Đã dừng"
                    }
                }
            }
        })
        vad = engine
        try {
            engine.start()
        } catch (error: Exception) {
            if (sessionId == currentSession) vad = null
            toggle.text = "Bắt đầu"
            status.text = "Lỗi: ${error.message}"
        }
    }

    private fun stopVad() {
        val engine = vad ?: return
        stopping = true
        toggle.isEnabled = false
        status.text = "Đang dừng…"
        engine.stop()
    }

    companion object {
        private const val MICROPHONE_REQUEST = 1
        private const val UI_UPDATE_INTERVAL_NANOS = 100_000_000L
    }
}
