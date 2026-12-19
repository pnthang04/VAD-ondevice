package com.example.vad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

class CoreSdkTest {
    @Test fun modelResetCloseAndInvalidFrame() {
        val path = File(System.getProperty("vad.repoRoot"), "models/optimized/silero_vad_16k.onnx")
        SileroVad(path.absolutePath).use { model ->
            val frame = FloatArray(512)
            val first = model.process(frame)
            assertThrows(IllegalArgumentException::class.java) { model.process(FloatArray(511)) }
            model.process(frame)
            model.reset()
            assertEquals(first, model.process(frame), 0f)
            model.close()
            model.close()
            assertThrows(IllegalStateException::class.java) { model.reset() }
            assertThrows(IllegalStateException::class.java) { model.process(frame) }
        }
        val missing = File(path.parentFile, "missing-sdk-test-model.onnx")
        assertThrows(VadInferenceException::class.java) { SileroVad(missing.absolutePath) }
    }

    @Test fun modelCloseSerializesWithInferenceAndReset() {
        val path = File(System.getProperty("vad.repoRoot"), "models/optimized/silero_vad_16k.onnx")
        val model = SileroVad(path.absolutePath)
        val executor = Executors.newFixedThreadPool(3)
        val start = CountDownLatch(1)
        try {
            val processing = executor.submit(Runnable {
                start.await()
                repeat(20) {
                    try {
                        assertTrue(model.process(FloatArray(512)) in 0f..1f)
                    } catch (_: IllegalStateException) {
                        return@Runnable
                    }
                }
            })
            val resetting = executor.submit(Runnable {
                start.await()
                repeat(20) {
                    try {
                        model.reset()
                    } catch (_: IllegalStateException) {
                        return@Runnable
                    }
                }
            })
            val closing = executor.submit(Runnable {
                start.await()
                model.close()
            })
            start.countDown()
            processing.get(30, TimeUnit.SECONDS)
            resetting.get(30, TimeUnit.SECONDS)
            closing.get(30, TimeUnit.SECONDS)
            assertThrows(IllegalStateException::class.java) { model.process(FloatArray(512)) }
        } finally {
            start.countDown()
            executor.shutdownNow()
            model.close()
        }
    }
}
