package io.github.pnthang04.vad

import android.Manifest
import android.os.Debug
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SoakInstrumentedTest {
    @Test(timeout = 600_000)
    fun repeatedCaptureAndModelSessionsReleaseResources() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.context
        instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} ${Manifest.permission.RECORD_AUDIO}"
        ).use { ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText() }

        val stopped = AtomicReference(CountDownLatch(1))
        val frame = AtomicReference(CountDownLatch(1))
        val failure = AtomicReference<Throwable?>()
        val stops = AtomicInteger()
        val listener = object : VadListener {
            override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long) {
                check(probability.isFinite() && probability in 0f..1f)
                frame.get().countDown()
            }
            override fun onError(error: Throwable) { failure.set(error) }
            override fun onStopped() {
                stops.incrementAndGet()
                stopped.get().countDown()
            }
        }

        fun cycle(vad: RealtimeVad, close: Boolean = false) {
            frame.set(CountDownLatch(1))
            stopped.set(CountDownLatch(1))
            vad.start()
            try {
                assertTrue("No mic frame", frame.get().await(30, TimeUnit.SECONDS))
            } finally {
                if (close) vad.close() else vad.stop()
                assertTrue("Capture did not stop", stopped.get().await(30, TimeUnit.SECONDS))
            }
            assertNull(failure.get()?.toString(), failure.get())
        }

        // Warm up the Android/ORT process before measuring retained resources.
        RealtimeVad(context, listener).use { vad -> repeat(5) { cycle(vad) } }
        awaitNoSdkWorkers()
        val before = memory()
        RealtimeVad(context, listener).use { vad -> repeat(25) { cycle(vad) } }
        repeat(75) {
            RealtimeVad(context, listener).use { vad ->
                cycle(vad, close = true)
                vad.close()
                assertEquals(RealtimeVadErrorCode.CLOSED,
                    assertThrows(RealtimeVadException::class.java) { vad.start() }.code)
            }
        }
        awaitNoSdkWorkers()
        assertEquals(105, stops.get())
        assertGrowth("capture_cycles", before, memory())
    }

    @Test(timeout = 180_000)
    fun sustainedRealtimeMicrophoneCapture() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.context
        instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} ${Manifest.permission.RECORD_AUDIO}"
        ).use { ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText() }
        val stopped = CountDownLatch(1)
        val warmed = CountDownLatch(1)
        val complete = CountDownLatch(1)
        val samples = AtomicLong()
        val failure = AtomicReference<Throwable?>()
        RealtimeVad(context, object : VadFrameListener {
            override fun onFrame(probability: Float, event: VadEvent?, processingTimeNanos: Long, validSamples: Int) {
                check(probability.isFinite() && probability in 0f..1f)
                val total = samples.addAndGet(validSamples.toLong())
                if (total >= 160_000) warmed.countDown()
                if (total >= 960_000) complete.countDown()
            }
            override fun onError(error: Throwable) { failure.set(error) }
            override fun onStopped() {
                warmed.countDown()
                complete.countDown()
                stopped.countDown()
            }
        }).use { vad ->
            vad.start()
            try {
                assertTrue("Mic warmup timed out", warmed.await(40, TimeUnit.SECONDS))
                assertNull(failure.get())
                val before = memory()
                assertTrue("60 seconds of mic audio timed out", complete.await(100, TimeUnit.SECONDS))
                assertNull(failure.get())
                assertTrue(samples.get() >= 960_000)
                assertGrowth("realtime_pcm", before, memory())
            } finally {
                vad.stop()
                assertTrue("Mic stop timed out", stopped.await(30, TimeUnit.SECONDS))
            }
        }
        assertNull(failure.get())
        awaitNoSdkWorkers()
    }

    @Test(timeout = 600_000)
    fun longPcmStreamAndRepeatedInferenceDoNotGrowUnbounded() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val detector = VadEventDetector()
        val chunk = ShortArray(960) { index -> ((index % 127) * 200 - 12_600).toShort() }
        SileroVad.fromAsset(assets, "silero_vad.onnx").use { model ->
            var frames = 0
            var samples = 0L
            val assembler = PcmFrameAssembler(48000) { frame, validSamples ->
                val probability = model.process(frame)
                assertTrue(probability.isFinite() && probability in 0f..1f)
                detector.feed(probability)
                frames++
                samples += validSamples
            }
            repeat(1000) { assembler.accept(chunk, chunk.size) }
            val before = memory()
            // Ten minutes of deterministic 48 kHz PCM, processed without wall-clock sleeps.
            repeat(30_000) { assembler.accept(chunk, chunk.size) }
            assembler.finish()
            assertEquals(9_920_000L, samples)
            assertEquals(19_375, frames)
            assertGrowth("long_pcm", before, memory())
        }
        awaitNoSdkWorkers()
    }

    private fun awaitNoSdkWorkers() {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (sdkWorkers() == 0) return
            SystemClock.sleep(20)
        }
        assertEquals("Lingering SDK worker threads", 0, sdkWorkers())
    }

    private fun sdkWorkers(): Int = Thread.getAllStackTraces().keys.count {
        it.isAlive && (it.name == "RealtimeVad" || it.name == "RealtimeVadInference")
    }

    private data class Memory(val javaKiB: Long, val nativeKiB: Long, val pssKiB: Int, val threads: Int)

    private fun memory(): Memory {
        Runtime.getRuntime().gc()
        SystemClock.sleep(200)
        val runtime = Runtime.getRuntime()
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val threads = requireNotNull(File("/proc/self/task").list()).size
        return Memory((runtime.totalMemory() - runtime.freeMemory()) / 1024,
            Debug.getNativeHeapAllocatedSize() / 1024, info.totalPss, threads)
    }

    private fun assertGrowth(label: String, before: Memory, after: Memory) {
        recordBenchmark("VAD_BENCHMARK soak=$label before=$before after=$after")
        // Broad emulator guards catch sustained leaks, allowing runtime caches and GC variation.
        assertTrue("$label Java heap grew: $before -> $after", after.javaKiB - before.javaKiB <= 16 * 1024)
        assertTrue("$label native heap grew: $before -> $after", after.nativeKiB - before.nativeKiB <= 32 * 1024)
        assertTrue("$label PSS grew: $before -> $after", after.pssKiB - before.pssKiB <= 64 * 1024)
        assertTrue("$label thread count grew: $before -> $after", after.threads - before.threads <= 8)
    }
}
