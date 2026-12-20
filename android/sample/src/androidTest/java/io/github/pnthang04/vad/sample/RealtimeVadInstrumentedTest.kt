package io.github.pnthang04.vad.sample

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.system.Os
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.pnthang04.vad.RealtimeVad
import io.github.pnthang04.vad.SileroVad
import io.github.pnthang04.vad.VadEvent
import io.github.pnthang04.vad.VadListener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RealtimeVadInstrumentedTest {
    @get:Rule
    val microphonePermission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @Suppress("DEPRECATION")
    @Test
    fun debugAppDoesNotInheritOrtTelemetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS,
        )
        val permissions = info.requestedPermissions.orEmpty()
        assertTrue(Manifest.permission.RECORD_AUDIO in permissions)
        assertFalse(Manifest.permission.INTERNET in permissions)
        assertFalse(Manifest.permission.ACCESS_NETWORK_STATE in permissions)
        assertFalse(info.providers.orEmpty().any { it.name == "ai.onnxruntime.TelemetryInitializer" })
        SileroVad.fromAsset(context.assets, "silero_vad.onnx").use { vad ->
            assertEquals("1", Os.getenv("ORT_DISABLE_TELEMETRY"))
            assertTrue(vad.process(FloatArray(512)).isFinite())
        }
    }

    @Test
    fun modelAssetLoadsAndProcessesFrame() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        SileroVad.fromAsset(context.assets, "silero_vad.onnx").use { vad ->
            val probability = vad.process(FloatArray(512))
            assertTrue("probability must be finite and normalized", probability.isFinite() && probability in 0f..1f)
        }
    }

    @Test
    fun microphoneCanStartAndStopRepeatedly() {
        // Keep the target in the foreground while using its microphone.
        ActivityScenario.launch(MainActivity::class.java).use {
            checkMicrophoneCycles()
        }
    }

    @Test
    fun liveScreenReleasesMicrophoneWhenBackgroundedAndCanRestart() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            clickButton(scenario, R.string.start)
            awaitText(scenario, R.string.listening)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            awaitText(scenario, R.string.start, button = true)
            clickButton(scenario, R.string.start)
            awaitText(scenario, R.string.listening)
            clickButton(scenario, R.string.stop)
            awaitText(scenario, R.string.start, button = true)
        }
    }

    private fun findText(activity: MainActivity, message: Int, button: Boolean): TextView? {
        val text = activity.getString(message)
        val matches = ArrayList<View>()
        activity.window.decorView.findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT)
        return matches.filterIsInstance<TextView>().firstOrNull {
            it.text.toString() == text && (!button || it is Button && it.isEnabled)
        }
    }

    private fun clickButton(scenario: ActivityScenario<MainActivity>, message: Int) {
        scenario.onActivity { activity ->
            val button = findText(activity, message, button = true)
                ?: throw AssertionError("Missing enabled button: ${activity.getString(message)}")
            assertTrue(button.performClick())
        }
    }

    private fun awaitText(scenario: ActivityScenario<MainActivity>, message: Int, button: Boolean = false) {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        do {
            var found = false
            scenario.onActivity { activity -> found = findText(activity, message, button) != null }
            if (found) return
            SystemClock.sleep(40)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Timed out waiting for resource $message")
    }

    private fun checkMicrophoneCycles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val error = AtomicReference<Throwable?>(null)
        val frameCount = AtomicInteger()
        val stoppedCount = AtomicInteger()
        val frame = AtomicReference<CountDownLatch>()
        val stopped = AtomicReference<CountDownLatch>()
        val engine = RealtimeVad(context, object : VadListener {
            override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
                frameCount.incrementAndGet()
                frame.get()?.countDown()
            }
            override fun onError(errorValue: Throwable) {
                error.compareAndSet(null, errorValue)
                frame.get()?.countDown()
            }
            override fun onStopped() { stoppedCount.incrementAndGet(); stopped.get()?.countDown() }
        })

        var pendingStop: CountDownLatch? = null
        try {
            repeat(3) { iteration ->
                val gotFrame = CountDownLatch(1)
                val didStop = CountDownLatch(1)
                frame.set(gotFrame)
                stopped.set(didStop)
                val before = frameCount.get()
                val stoppedBefore = stoppedCount.get()
                engine.start()
                pendingStop = didStop
                assertTrue("no microphone inference frame on cycle $iteration", gotFrame.await(30, TimeUnit.SECONDS))
                error.get()?.let { throw AssertionError("capture failed on cycle $iteration", it) }
                engine.stop()
                assertTrue("stop callback timed out on cycle $iteration", didStop.await(30, TimeUnit.SECONDS))
                pendingStop = null
                assertTrue("frame callback count did not advance on cycle $iteration", frameCount.get() > before)
                assertTrue("onStopped callback count incorrect on cycle $iteration", stoppedCount.get() == stoppedBefore + 1)
                error.get()?.let { throw AssertionError("capture failed on cycle $iteration", it) }
            }
        } finally {
            engine.stop()
            pendingStop?.let { assertTrue("cleanup timed out", it.await(30, TimeUnit.SECONDS)) }
        }
    }
}

