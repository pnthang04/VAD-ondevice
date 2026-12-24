package io.github.pnthang04.vad.sample

import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator speed says nothing about phones, so these tests never judge the timings. */
@RunWith(AndroidJUnit4::class)
class DeviceCheckInstrumentedTest {
    @Test
    fun packagedModelMatchesTheBundledReference() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val result = deviceCheck(assets, burstFrames = 50, pacedFrames = 30).run()
        assertTrue("Difference ${result.maxDifference}", result.matchesReference)
        assertEquals(30, result.pacedFrames)
        assertTrue(result.loadNanos > 0 && result.paced.p50 > 0 && result.paced.max >= result.paced.p99)
    }

    @Test
    fun checkRunsToAReportThatSurvivesRecreation() {
        ActivityScenario.launch(DeviceCheckActivity::class.java).use { scenario ->
            click(scenario, R.string.start)
            await(scenario, R.string.device_check_finished, seconds = 120)
            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue(texts(activity).any { it.text.startsWith("KẾT QUẢ: ") && it.isShown })
                assertTrue(find(activity, R.string.share_report)!!.isEnabled)
            }
        }
    }

    @Test
    fun leavingTheScreenCancelsAndAllowsAnotherRun() {
        ActivityScenario.launch(DeviceCheckActivity::class.java).use { scenario ->
            click(scenario, R.string.start)
            await(scenario, R.string.device_check_running)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            await(scenario, R.string.device_check_cancelled)
            scenario.onActivity { assertTrue(!find(it, R.string.share_report)!!.isEnabled) }
            click(scenario, R.string.start)
            await(scenario, R.string.device_check_running)
            click(scenario, R.string.stop)
            await(scenario, R.string.device_check_cancelled)
        }
    }

    private fun texts(activity: DeviceCheckActivity): List<TextView> {
        val found = ArrayList<View>()
        // Every label on this screen contains a space, except the stop button.
        for (part in listOf(" ", activity.getString(R.string.stop))) {
            activity.window.decorView.findViewsWithText(found, part, View.FIND_VIEWS_WITH_TEXT)
        }
        return found.filterIsInstance<TextView>().distinct()
    }

    private fun find(activity: DeviceCheckActivity, message: Int): TextView? =
        texts(activity).firstOrNull { it.text.toString() == activity.getString(message) }

    private fun click(scenario: ActivityScenario<DeviceCheckActivity>, message: Int) {
        scenario.onActivity { activity ->
            val button = find(activity, message) as? Button
            assertTrue("Missing button ${activity.getString(message)}", button != null && button.performClick())
        }
    }

    private fun await(scenario: ActivityScenario<DeviceCheckActivity>, message: Int, seconds: Int = 30) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000L
        do {
            var shown = false
            scenario.onActivity { shown = find(it, message) != null }
            if (shown) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Timed out waiting for resource $message")
    }
}
