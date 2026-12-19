package com.example.vad

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.AudioRecord
import java.util.concurrent.atomic.AtomicBoolean
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class RealtimeVadInstrumentedTest {
    private class Listener : VadListener {
        val frames = AtomicInteger()
        val stops = AtomicInteger()
        val stopped = AtomicReference(CountDownLatch(1))
        val error = AtomicReference<Throwable?>()
        @Volatile var frameAction: () -> Unit = {}

        override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
            check(probability.isFinite() && probability in 0f..1f)
            check(processingTimeNanos >= 0)
            frames.incrementAndGet()
            frameAction()
        }

        override fun onError(error: Throwable) { this.error.set(error) }
        override fun onStopped() {
            stops.incrementAndGet()
            stopped.get().countDown()
        }
    }

    private fun contextWithPermission(): Context {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.context
        instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} ${Manifest.permission.RECORD_AUDIO}"
        ).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText() }
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        return context
    }

    private fun assertCode(expected: RealtimeVadErrorCode, action: () -> Unit) {
        val error = assertThrows(RealtimeVadException::class.java) { action() }
        assertEquals(expected, error.code)
    }

    private fun awaitStopped(listener: Listener) {
        assertTrue("Stop timed out", listener.stopped.get().await(30, TimeUnit.SECONDS))
    }

    @Test fun rejectsInvalidConfigurationAndClosedInstance() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val listener = Listener()
        val invalid = RealtimeVad(context, listener, startThreshold = Float.NaN)
        assertCode(RealtimeVadErrorCode.INVALID_CONFIGURATION) { invalid.start() }
        invalid.close()
        val vad = RealtimeVad(context, listener)
        vad.stop()
        vad.close()
        vad.close()
        assertCode(RealtimeVadErrorCode.CLOSED) { vad.start() }
        assertEquals(0, listener.stops.get())
    }

    @Test fun deniedPermissionIsSynchronous() {
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().context) {
            override fun getApplicationContext(): Context = this
            override fun checkSelfPermission(permission: String): Int = PackageManager.PERMISSION_DENIED
        }
        val listener = Listener()
        RealtimeVad(context, listener).use { vad ->
            assertCode(RealtimeVadErrorCode.PERMISSION_DENIED) { vad.start() }
            assertEquals(0, listener.stops.get())
        }
    }

    @Test fun modelAndMicrophoneLifecycle() {
        val context = contextWithPermission()
        SileroVad.fromAsset(context.assets, "silero_vad.onnx").use {
            assertTrue(it.process(FloatArray(512)).isFinite())
        }
        val listener = Listener()
        val vad = RealtimeVad(context, listener)
        try {
            repeat(2) { cycle ->
                listener.stopped.set(CountDownLatch(1))
                val frame = CountDownLatch(1)
                listener.frameAction = { frame.countDown() }
                vad.start()
                assertCode(RealtimeVadErrorCode.ALREADY_RUNNING) { vad.start() }
                try {
                    assertTrue("No microphone frame", frame.await(30, TimeUnit.SECONDS))
                } finally {
                    vad.stop()
                    vad.stop()
                    awaitStopped(listener)
                }
                assertNull(listener.error.get()?.toString(), listener.error.get())
                assertEquals(cycle + 1, listener.stops.get())
            }
            listener.stopped.set(CountDownLatch(1))
            vad.start()
            vad.close()
            vad.close()
            awaitStopped(listener)
            assertEquals(3, listener.stops.get())
            assertCode(RealtimeVadErrorCode.CLOSED) { vad.start() }
        } finally {
            vad.close()
        }
    }

    @Test fun focusLossTerminatesAndCanRestart() {
        val listener = Listener()
        val vad = RealtimeVad(contextWithPermission(), listener)
        try {
            listener.frameAction = { vad.interruptForAudioFocusLoss() }
            vad.start()
            awaitStopped(listener)
            assertEquals(RealtimeVadErrorCode.AUDIO_FOCUS_LOST, (listener.error.get() as RealtimeVadException).code)
            assertEquals(1, listener.stops.get())

            listener.error.set(null)
            listener.stopped.set(CountDownLatch(1))
            listener.frameAction = { vad.stop() }
            vad.start()
            awaitStopped(listener)
            assertNull(listener.error.get())
            assertEquals(2, listener.stops.get())
        } finally {
            vad.close()
        }
    }

    @Test fun missingModelAndThrowingFrameListenerAreTyped() {
        val context = contextWithPermission()
        val missing = Listener()
        RealtimeVad(context, missing, modelAsset = "missing.onnx").use { vad ->
            vad.start()
            awaitStopped(missing)
            assertEquals(RealtimeVadErrorCode.MODEL_FAILED, (missing.error.get() as RealtimeVadException).code)
            assertEquals(0, missing.frames.get())
            assertEquals(1, missing.stops.get())
        }
        val listener = Listener()
        listener.frameAction = { throw IllegalStateException("test listener") }
        RealtimeVad(context, listener).use { vad ->
            vad.start()
            awaitStopped(listener)
            val error = listener.error.get() as RealtimeVadException
            assertEquals(RealtimeVadErrorCode.CALLBACK_FAILED, error.code)
            assertEquals("test listener", error.cause?.message)
            assertEquals(1, listener.frames.get())
            assertEquals(1, listener.stops.get())
        }
    }
    @Test fun concurrentStartsAllowOnlyOneStream() {
        val listener = Listener()
        val vad = RealtimeVad(contextWithPermission(), listener)
        val start = CountDownLatch(1)
        val attempts = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val futures = List(2) {
                attempts.submit<RealtimeVadErrorCode?> {
                    start.await()
                    try {
                        vad.start()
                        null
                    } catch (error: RealtimeVadException) {
                        error.code
                    }
                }
            }
            start.countDown()
            val results = futures.map { it.get(10, TimeUnit.SECONDS) }
            assertEquals(1, results.count { it == null })
            assertEquals(1, results.count { it == RealtimeVadErrorCode.ALREADY_RUNNING })
        } finally {
            start.countDown()
            vad.close()
            attempts.shutdownNow()
        }
        awaitStopped(listener)
        assertEquals(1, listener.stops.get())
    }
    @Test fun observedMicrophoneSilencingAndRouteChangeTerminateCapture() {
        val context = contextWithPermission()
        for (expected in listOf(RealtimeVadErrorCode.MIC_SILENCED, RealtimeVadErrorCode.AUDIO_ROUTE_CHANGED)) {
            val interrupted = AtomicBoolean(false)
            val listener = Listener()
            // Exercise the real capture, inference and shutdown paths with deterministic
            // Android status observations; the emulator cannot reliably hotplug a mic.
            val status = object : CaptureStatus {
                override fun routeId(record: AudioRecord): Int =
                    if (interrupted.get() && expected == RealtimeVadErrorCode.AUDIO_ROUTE_CHANGED) 2 else 1

                override fun silenced(record: AudioRecord): Boolean =
                    interrupted.get() && expected == RealtimeVadErrorCode.MIC_SILENCED
            }
            listener.frameAction = { interrupted.set(true) }
            RealtimeVad(context, listener, status).use { vad ->
                vad.start()
                awaitStopped(listener)
                assertEquals(expected, (listener.error.get() as RealtimeVadException).code)
                assertTrue(listener.frames.get() > 0)
                assertEquals(1, listener.stops.get())
            }
        }
    }
    @Test fun restartFromOnStoppedSerializesCallbacks() {
        val context = contextWithPermission()
        val frames = AtomicInteger()
        val stops = AtomicInteger()
        val finished = CountDownLatch(1)
        val inStopped = AtomicBoolean(false)
        val overlap = AtomicBoolean(false)
        val failure = AtomicReference<Throwable?>()
        lateinit var vad: RealtimeVad
        vad = RealtimeVad(context, object : VadListener {
            override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
                if (inStopped.get()) overlap.set(true)
                frames.incrementAndGet()
                vad.stop()
            }

            override fun onError(error: Throwable) { failure.set(error) }

            override fun onStopped() {
                if (stops.incrementAndGet() == 1) {
                    inStopped.set(true)
                    try {
                        vad.start()
                    } catch (error: Throwable) {
                        failure.set(error)
                        finished.countDown()
                    } finally {
                        inStopped.set(false)
                    }
                } else {
                    finished.countDown()
                }
            }
        })
        try {
            vad.start()
            assertTrue(finished.await(60, TimeUnit.SECONDS))
            assertNull(failure.get())
            assertFalse(overlap.get())
            assertEquals(2, stops.get())
            assertTrue(frames.get() >= 2)
        } finally {
            vad.close()
        }
    }
}
