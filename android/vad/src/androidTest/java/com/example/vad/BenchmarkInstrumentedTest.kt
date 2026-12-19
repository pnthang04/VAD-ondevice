package com.example.vad

import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.ceil
import kotlin.math.sin

/** Observational benchmark: no device-independent latency or memory threshold. */
@RunWith(AndroidJUnit4::class)
class BenchmarkInstrumentedTest {
    @Test fun modelAndDetectorFrameCost() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val frames = Array(16) { index ->
            FloatArray(512) { sample ->
                if (index % 4 == 0) 0f else (0.2 * sin(2.0 * Math.PI * 220 *
                    (index * 512 + sample) / 16000)).toFloat()
            }
        }
        val detector = VadEventDetector()
        val elapsed = LongArray(512)
        val before = memory()
        val loaded = SileroVad.fromAsset(assets, "silero_vad.onnx").use { model ->
            repeat(64) { detector.feed(model.process(frames[it % frames.size])) }
            for (index in elapsed.indices) {
                val frame = frames[index % frames.size]
                val start = System.nanoTime()
                val probability = model.process(frame)
                detector.feed(probability)
                elapsed[index] = System.nanoTime() - start
                assertTrue(probability.isFinite() && probability in 0f..1f)
            }
            memory()
        }
        val after = memory()
        elapsed.sort()
        val p50 = percentile(elapsed, 0.50)
        val p95 = percentile(elapsed, 0.95)
        Log.i("VadSdkBenchmark", "VAD_BENCHMARK model+detector frames=${elapsed.size} " +
            "warmup=64 p50_us=${p50 / 1000.0} p95_us=${p95 / 1000.0} " +
            "process_pss_kib_before=${before.pssKiB} process_pss_kib_loaded=${loaded.pssKiB} process_pss_kib_after_close=${after.pssKiB} " +
            "java_heap_kib_before=${before.javaHeapKiB} java_heap_kib_loaded=${loaded.javaHeapKiB} java_heap_kib_after_close=${after.javaHeapKiB} " +
            "native_heap_kib_before=${before.nativeHeapKiB} native_heap_kib_loaded=${loaded.nativeHeapKiB} native_heap_kib_after_close=${after.nativeHeapKiB}")
    }

    private fun percentile(sorted: LongArray, fraction: Double): Long =
        sorted[ceil(sorted.size * fraction).toInt() - 1]

    private data class Memory(val pssKiB: Int, val javaHeapKiB: Long, val nativeHeapKiB: Long)

    private fun memory(): Memory {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val runtime = Runtime.getRuntime()
        return Memory(info.totalPss, (runtime.totalMemory() - runtime.freeMemory()) / 1024,
            Debug.getNativeHeapAllocatedSize() / 1024)
    }
}
