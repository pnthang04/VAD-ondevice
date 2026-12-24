package io.github.pnthang04.vad.sample

import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MILLI = 1_000_000L

class DeviceCheckTest {
    /** Time moves only when the model runs or the check sleeps. */
    private class FakePlatform(var pss: Long = 1000) : CheckPlatform {
        var now = 0L
        var cpu = 0L
        override fun nanoTime() = now
        override fun sleep(nanos: Long) { now += nanos }
        override fun cpuMillis() = cpu / MILLI
        override fun memoryKiB() = pss
    }

    private class FakeModel(
        private val platform: FakePlatform,
        private val cost: (call: Int) -> Long,
        private val output: Float = 0.5f,
    ) : CheckModel {
        var calls = 0
        var resets = 0
        var closed = false
        override fun process(frame: FloatArray): Float {
            val nanos = cost(calls++)
            platform.now += nanos
            platform.cpu += nanos
            return output
        }
        override fun reset() { resets++ }
        override fun close() { closed = true }
    }

    private val frames = List(2) { FloatArray(FRAME_SAMPLES) }
    private val facts = DeviceFacts("Hãng Máy", null, "15 (API 35)", "arm64-v8a", 8, "1.0", powerSaving = true)

    @Test
    fun percentilesUseNearestRank() {
        val timing = Timing.of(LongArray(100) { 100L - it })
        assertEquals(Timing(50, 95, 99, 100), timing)
        assertEquals(Timing(7, 7, 7, 7), Timing.of(longArrayOf(7)))
    }

    @Test
    fun steadyModelPassesAndIsPacedLikeAMicrophone() {
        val platform = FakePlatform()
        val model = FakeModel(platform, { MILLI })
        val seen = mutableListOf<Int>()
        val check = DeviceCheck(platform, frames, floatArrayOf(0.5f, 0.5f), 10, 100) { platform.pss += 2048; model }
        val result = check.run(seen::add)

        assertTrue(result.passed)
        assertEquals(MILLI, result.paced.p95)
        assertEquals(0, result.lateFrames)
        assertEquals(100.0 / 32, result.cpuPercent, 0.01)
        assertEquals(2048L, result.memoryGrowthKiB)
        assertEquals(2 + 10 + 100, model.calls)
        assertEquals("State must not leak between passes", 2, model.resets)
        assertTrue(model.closed)
        assertEquals(seen.sorted(), seen)
        assertEquals(100, seen.last())
    }

    @Test
    fun slowModelIsReportedAsLate() {
        val platform = FakePlatform()
        val check = DeviceCheck(platform, frames, floatArrayOf(0.5f, 0.5f), 5, 20) { FakeModel(platform, { 40 * MILLI }) }
        val result = check.run()
        assertEquals(20, result.lateFrames)
        assertFalse(result.keepsUp)
        assertFalse(result.fastEnough)
        assertFalse(result.lightOnCpu)
        assertFalse(result.passed)
        assertTrue("CHƯA ĐẠT" in deviceReport(facts, result))
    }

    @Test
    fun differentProbabilitiesFailTheCheck() {
        val platform = FakePlatform()
        val check = DeviceCheck(platform, frames, floatArrayOf(0.5f, 0.52f), 5, 5) { FakeModel(platform, { MILLI }) }
        val result = check.run()
        assertEquals(0.02f, result.maxDifference, 1e-6f)
        assertFalse(result.matchesReference)
        assertFalse(result.passed)
    }

    @Test
    fun cancellationStopsAndReleasesTheModel() {
        val platform = FakePlatform()
        lateinit var check: DeviceCheck
        val model = FakeModel(platform, { call -> if (call == 8) check.cancel(); MILLI })
        check = DeviceCheck(platform, frames, floatArrayOf(0.5f, 0.5f), 5, 1000) { model }
        assertThrows(CancellationException::class.java) { check.run() }
        assertEquals(9, model.calls)
        assertTrue(model.closed)
    }

    @Test
    fun reportListsFiguresAndConditions() {
        val timing = Timing(500_000, 1_250_000, 2 * MILLI, 3 * MILLI)
        val report = deviceReport(facts, DeviceCheckResult(90 * MILLI, 1e-7f, timing, timing, 938, 0, 4.25, 20_480))
        assertTrue(report.startsWith("KẾT QUẢ: Đạt"))
        for (part in listOf("Hãng Máy", "không rõ", "arm64-v8a", "Tiết kiệm pin: bật", "p95 1,25", "0 trên 938", "20,0 MiB", "1.0e-07")) {
            assertTrue("Missing $part in:\n$report", part in report)
        }
    }

    @Test
    fun wavIsSplitIntoPaddedFrames() {
        val samples = shortArrayOf(0, 16384, -32768, -1)
        val wav = ByteArray(44 + 2 * (FRAME_SAMPLES + 4))
        "data".toByteArray(Charsets.US_ASCII).copyInto(wav, 36)
        samples.forEachIndexed { index, value ->
            wav[44 + 2 * (FRAME_SAMPLES + index)] = value.toInt().toByte()
            wav[45 + 2 * (FRAME_SAMPLES + index)] = (value.toInt() shr 8).toByte()
        }
        val split = wavFrames(wav)
        assertEquals(2, split.size)
        assertArrayEquals(floatArrayOf(0f, 0.5f, -1f, -1 / 32768f, 0f), split[1].copyOf(5), 0f)
        assertThrows(IllegalArgumentException::class.java) { wavFrames(ByteArray(100)) }
    }
}
