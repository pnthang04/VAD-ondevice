package com.example.vad

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class RealtimeVadInstrumentedTest {
    @Test fun modelAndMicrophoneLifecycle() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.context
        instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} ${Manifest.permission.RECORD_AUDIO}"
        ).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText() }
        SileroVad.fromAsset(context.assets, "silero_vad.onnx").use {
            assertTrue(it.process(FloatArray(512)).isFinite())
        }
        repeat(2) {
            val frame = CountDownLatch(1)
            val stopped = CountDownLatch(1)
            val error = AtomicReference<Throwable?>(null)
            val vad = RealtimeVad(context, object : VadListener {
                override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
                    if (!probability.isFinite() || probability !in 0f..1f) {
                        error.set(AssertionError("Invalid probability: $probability"))
                    }
                    frame.countDown()
                }
                override fun onError(cause: Throwable) { error.set(cause) }
                override fun onStopped() { stopped.countDown() }
            })
            vad.start()
            try {
                assertTrue("No microphone frame", frame.await(30, TimeUnit.SECONDS))
            } finally {
                vad.stop()
                assertTrue("Stop timed out", stopped.await(30, TimeUnit.SECONDS))
            }
            assertNull(error.get()?.toString(), error.get())
        }
    }
}
