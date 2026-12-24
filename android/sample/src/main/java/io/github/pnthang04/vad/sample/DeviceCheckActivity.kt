package io.github.pnthang04.vad.sample

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import io.github.pnthang04.vad.SileroVad
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import org.json.JSONObject

/** Runs [DeviceCheck] on a worker thread and lets the user share the report. */
class DeviceCheckActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var screen: DeviceCheckScreen
    private var check: DeviceCheck? = null
    private var report: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report = savedInstanceState?.getString(REPORT)
        screen = DeviceCheckScreen(this, { if (check == null) start() else cancel() }, ::share)
        setContentView(screen.root)
        screen.root.requestApplyInsets()
        screen.idle(report, R.string.device_check_ready)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(REPORT, report)
    }

    // Timings of a background process would not describe normal use.
    override fun onStop() {
        cancel()
        super.onStop()
    }

    private fun start() {
        val current = try {
            deviceCheck(applicationContext.assets)
        } catch (error: Exception) {
            screen.idle(null, R.string.device_check_failed)
            return
        }
        check = current
        report = null
        screen.running()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread({
            val outcome = runCatching {
                val result = current.run { percent -> ui.post { if (check === current) screen.progress(percent) } }
                deviceReport(facts(), result)
            }
            ui.post { finish(current, outcome) }
        }, "DeviceCheck").start()
    }

    private fun cancel() {
        val current = check ?: return
        current.cancel()
        finish(current, Result.failure(CancellationException()))
    }

    private fun finish(current: DeviceCheck, outcome: Result<String>) {
        if (check !== current) return
        check = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        report = outcome.getOrNull()
        screen.idle(report, when {
            outcome.isSuccess -> R.string.device_check_finished
            outcome.exceptionOrNull() is CancellationException -> R.string.device_check_cancelled
            else -> R.string.device_check_failed
        })
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report ?: return)
        startActivity(Intent.createChooser(send, getString(R.string.share_report)))
    }

    private fun facts() = DeviceFacts(
        phone = "${Build.MANUFACTURER} ${Build.MODEL}",
        chip = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE,
        android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        abi = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS.first() else Build.SUPPORTED_32_BIT_ABIS.first(),
        cores = Runtime.getRuntime().availableProcessors(),
        appVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: "?",
        powerSaving = (getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode,
    )

    private companion object {
        const val REPORT = "report"
    }
}

internal object AndroidPlatform : CheckPlatform {
    override fun nanoTime() = System.nanoTime()
    override fun sleep(nanos: Long) = LockSupport.parkNanos(nanos.coerceAtMost(TimeUnit.MILLISECONDS.toNanos(100)))
    override fun cpuMillis() = Process.getElapsedCpuTime()
    override fun memoryKiB() = Debug.getPss()
}

/** Loads the shared test vector, whose probabilities come from the Python reference. */
internal fun deviceCheck(assets: AssetManager, burstFrames: Int = 1000, pacedFrames: Int = 938): DeviceCheck {
    val probabilities = assets.open("device_check/vector.json").bufferedReader().use { it.readText() }
        .let { JSONObject(it).getJSONArray("probabilities") }
    val pcm = assets.open("device_check/vector.wav").use { it.readBytes() }
    val frames = wavFrames(pcm)
    val expected = FloatArray(probabilities.length()) { probabilities.getDouble(it).toFloat() }
    return DeviceCheck(AndroidPlatform, frames, expected, burstFrames, pacedFrames) {
        val model = SileroVad.fromAsset(assets, "silero_vad.onnx")
        object : CheckModel {
            override fun process(frame: FloatArray) = model.process(frame)
            override fun reset() = model.reset()
            override fun close() = model.close()
        }
    }
}

internal class DeviceCheckScreen(activity: Activity, onToggle: () -> Unit, onShare: () -> Unit) : ViewKit(activity) {
    val root = column().apply { setBackgroundColor(page) }
    private val status = label(14f, muted).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    private val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val result = label(14f, ink).apply { setTextIsSelectable(true) }
    private val resultCard = card().apply { addView(result) }
    private val toggle = button(accent, onAccent, onToggle)
    private val share = button(tint, ink, onShare).apply { setText(R.string.share_report) }

    init {
        applyInsets(root)
        root.addView(label(20f, ink, bold = true).apply {
            setText(R.string.device_check)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        })
        root.addView(ScrollView(activity).apply {
            addView(column().apply {
                setPadding(dp(12), 0, dp(12), dp(8))
                addBlock(card().apply {
                    addView(label(14f, ink).apply { setText(R.string.device_check_explanation) })
                })
                addBlock(resultCard, gap = 8)
            })
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(column().apply {
            setPadding(dp(12), dp(4), dp(12), dp(8))
            addBlock(status)
            addBlock(bar, gap = 4)
            addBlock(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(share, LinearLayout.LayoutParams(0, -2, 1f))
                addView(toggle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            }, gap = 5)
        })
    }

    fun running() {
        progress(0)
        bar.visibility = View.VISIBLE
        resultCard.visibility = View.GONE
        toggle.setText(R.string.stop)
        enableShare(false)
    }

    fun progress(percent: Int) {
        bar.progress = percent
        if (percent == 0) status.setText(R.string.device_check_running)
    }

    fun idle(report: String?, message: Int) {
        status.setText(message)
        bar.visibility = View.INVISIBLE
        result.text = report.orEmpty()
        resultCard.visibility = if (report == null) View.GONE else View.VISIBLE
        toggle.setText(R.string.start)
        enableShare(report != null)
    }

    private fun enableShare(enabled: Boolean) {
        share.isEnabled = enabled
        share.alpha = if (enabled) 1f else 0.64f
    }
}
