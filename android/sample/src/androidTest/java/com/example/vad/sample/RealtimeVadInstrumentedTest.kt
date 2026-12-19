package com.example.vad.sample

import android.Manifest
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
            override fun onError(errorValue: Throwable) { error.compareAndSet(null, errorValue) }
            override fun onStopped() { stoppedCount.incrementAndGet(); stopped.get()?.countDown() }
        })

        try {
            repeat(3) { iteration ->
                val gotFrame = CountDownLatch(1)
                val didStop = CountDownLatch(1)
                frame.set(gotFrame)
                stopped.set(didStop)
                val before = frameCount.get()
                val stoppedBefore = stoppedCount.get()
                engine.start()
                assertTrue("no microphone inference frame on cycle $iteration", gotFrame.await(15, TimeUnit.SECONDS))
                engine.stop()
                assertTrue("stop callback timed out on cycle $iteration", didStop.await(10, TimeUnit.SECONDS))
                assertTrue("frame callback count did not advance on cycle $iteration", frameCount.get() > before)
                assertTrue("onStopped callback count incorrect on cycle $iteration", stoppedCount.get() == stoppedBefore + 1)
                error.get()?.let { throw AssertionError("capture failed on cycle $iteration", it) }
            }
        } finally {
            engine.stop()
            stopped.get()?.let { assertTrue("cleanup timed out", it.await(10, TimeUnit.SECONDS)) }
        }
    }
}

