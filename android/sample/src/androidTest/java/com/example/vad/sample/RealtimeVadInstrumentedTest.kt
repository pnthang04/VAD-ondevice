package com.example.vad.sample

import android.Manifest
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.example.vad.RealtimeVad
import com.example.vad.SileroVad
import com.example.vad.VadEvent
import com.example.vad.VadListener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RealtimeVadInstrumentedTest {
    @get:Rule
    val microphonePermission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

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
    fun monitoredMicrophoneCanStartAndStopRepeatedly() {
        if (Build.VERSION.SDK_INT < 29) return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch(MainActivity::class.java).use {
            repeat(3) { cycle ->
                val frame = CountDownLatch(1)
                val done = CountDownLatch(1)
                val frames = AtomicInteger()
                val error = AtomicReference<Int?>(null)
                val engine = MonitoredMicrophone(context, Sensitivity.DEFAULT, { p, _, nanos, samples ->
                    if (p.isFinite() && p in 0f..1f && nanos >= 0 && samples in 1..FRAME_SAMPLES) {
                        frames.incrementAndGet()
                        frame.countDown()
                    }
                }) { message ->
                    error.set(message)
                    frame.countDown()
                    done.countDown()
                }
                val stop = engine.start()
                try {
                    assertTrue("no monitored microphone callback on cycle $cycle", frame.await(30, TimeUnit.SECONDS))
                    assertTrue("monitored microphone error: ${error.get()}", error.get() == null)
                    assertTrue("no valid monitored frame", frames.get() > 0)
                } finally {
                    stop()
                    assertTrue("monitored microphone cleanup timed out", done.await(30, TimeUnit.SECONDS))
                }
                assertTrue("monitored microphone ended with error: ${error.get()}", error.get() == null)
            }
        }
    }

    @Test
    fun monitoredMicrophoneStopsWhenPolicySilencesAnActiveStream() {
        if (Build.VERSION.SDK_INT < 29) return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch(MainActivity::class.java).use {
            val access = MicAccessTracker()
            val frame = CountDownLatch(1)
            val done = CountDownLatch(1)
            val frames = AtomicInteger()
            val error = AtomicReference<Int?>(null)
            val engine = MonitoredMicrophone(context, Sensitivity.DEFAULT, { _, _, _, _ ->
                frames.incrementAndGet()
                frame.countDown()
            }, access) { message ->
                error.set(message)
                frame.countDown()
                done.countDown()
            }
            val stop = engine.start()
            try {
                assertTrue("no initial microphone frame", frame.await(30, TimeUnit.SECONDS))
                assertTrue("microphone did not become active", frames.get() > 0)
                // Inject the same transition as the recorder's system callback.
                access.observe(true)
                val count = frames.get()
                assertTrue("capture did not stop after being silenced", done.await(30, TimeUnit.SECONDS))
                assertTrue("incorrect policy error: ${error.get()}", error.get() == R.string.error_mic_silenced)
                assertTrue("frame published after policy interruption", frames.get() == count)
            } finally {
                stop()
                assertTrue("monitored microphone cleanup timed out", done.await(30, TimeUnit.SECONDS))
            }
        }
    }

    @Test
    fun monitoredMicrophoneRejectsSilencedStartup() {
        if (Build.VERSION.SDK_INT < 29) return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch(MainActivity::class.java).use {
            val access = MicAccessTracker().apply { observe(true) }
            val done = CountDownLatch(1)
            val frames = AtomicInteger()
            val error = AtomicReference<Int?>(null)
            val engine = MonitoredMicrophone(context, Sensitivity.DEFAULT, { _, _, _, _ ->
                frames.incrementAndGet()
            }, access) { message ->
                error.set(message)
                done.countDown()
            }
            val stop = engine.start()
            try {
                assertTrue("silenced startup did not terminate", done.await(30, TimeUnit.SECONDS))
                assertTrue("incorrect startup error: ${error.get()}", error.get() == R.string.error_mic_silenced)
                assertTrue("silenced startup published a frame", frames.get() == 0)
            } finally {
                stop()
                assertTrue("monitored microphone cleanup timed out", done.await(30, TimeUnit.SECONDS))
            }
        }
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

