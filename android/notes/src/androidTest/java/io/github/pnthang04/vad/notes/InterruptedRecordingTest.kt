package io.github.pnthang04.vad.notes

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Ends the app without warning in the middle of a recording. `ci/run-notes-tests.sh` runs [record], whose
 * process does not survive, and then [recover] in a new process. The argument `seconds` sets the length.
 */
@RunWith(AndroidJUnit4::class)
class InterruptedRecordingTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(*listOfNotNull(
        Manifest.permission.RECORD_AUDIO,
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null).toTypedArray())
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as NotesApp
    private val expected get() = File(app.filesDir, "interrupted.txt")

    @Test
    fun record() {
        val seconds = InstrumentationRegistry.getArguments().getString("seconds")?.toLong()
        assumeTrue("Only runs when asked for", seconds != null)
        onMain { app.library.all().forEach { app.delete(it.id) } }
        launch()
        val id = checkNotNull(onMain { app.record() })
        waitFor("the microphone") { onMain { app.recorder.milliseconds > 0 } }
        val start = SystemClock.elapsedRealtime()
        val before = onMain { app.recorder.milliseconds }
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        SystemClock.sleep(checkNotNull(seconds) * 1000)
        val recorded = onMain { app.recorder.milliseconds } - before
        val elapsed = SystemClock.elapsedRealtime() - start
        val gaps = onMain { app.library[id]!!.segments.count { !it.spoken } }
        expected.writeText("$id $recorded $elapsed $gaps")
        Process.killProcess(Process.myPid())
    }

    @Test
    fun recover() {
        assumeTrue("Only runs after record", expected.isFile)
        val (id, recorded, elapsed, gaps) = expected.readText().split(' ').map { it.toLong() }
        val activity = launch()
        waitFor("the recording to be completed") { onMain { app.library[id]!!.let { it.complete && it.waiting == 0 } } }
        val found = onMain { app.library[id]!! }.samples * 1000 / RATE
        Log.i("VoiceNotes", "NOTES_BENCHMARK interrupted elapsedMs=$elapsed recordedMs=$recorded recoveredMs=$found gaps=$gaps")
        assertEquals("The microphone was never lost", 0L, gaps)
        assertTrue("Recorded $recorded of $elapsed ms", recorded > elapsed - 1_000 - elapsed / 1000)
        assertTrue("Recovered $found of $recorded ms", found >= recorded - 100)
        expected.delete()
        onMain {
            app.delete(id)
            activity.finish()
        }
    }

    private fun launch(): Activity = instrumentation.startActivitySync(
        Intent(app, NotesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 120_000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(50)
        }
    }

    private fun <T> onMain(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return result!!.getOrThrow()
    }
}
