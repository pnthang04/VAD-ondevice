package io.github.pnthang04.vad.sample

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.system.Os
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Black-box test of the actual minified release application and its JNI runtime. */
@RunWith(AndroidJUnit4::class)
class ReleaseSmokeTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @Suppress("DEPRECATION")
    @Test(timeout = 120_000)
    fun releaseRunsVadAndRestarts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertEquals("io.github.pnthang04.vad.sample", context.packageName)
        assertEquals("Release target must not be debuggable", 0,
            context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
        val permissions = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS,
        ).requestedPermissions.orEmpty()
        assertTrue("Release target lacks microphone permission", Manifest.permission.RECORD_AUDIO in permissions)
        assertFalse("Release target requests Internet permission", Manifest.permission.INTERNET in permissions)
        assertFalse("Release target requests network state permission", Manifest.permission.ACCESS_NETWORK_STATE in permissions)
        val providers = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PROVIDERS,
        ).providers.orEmpty()
        assertFalse("Release target initializes ORT telemetry",
            providers.any { it.name == "ai.onnxruntime.TelemetryInitializer" })
        val intent = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            repeat(3) {
                click(activity, "Bắt đầu")
                awaitText(activity, "Đang nhận diện")
                // The listening state is only shown after receiving a model frame.
                awaitText(activity, Regex("Xác suất [0-9]+ %"))
                assertEquals("ORT telemetry must be disabled", "1", Os.getenv("ORT_DISABLE_TELEMETRY"))
                click(activity, "Dừng")
                awaitText(activity, "Đã dừng")
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
        }
    }

    private fun click(activity: Activity, text: String) {
        var clicked = false
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val button = views(activity.window.decorView).filterIsInstance<Button>()
                .firstOrNull { it.isEnabled && it.text.toString() == text }
            clicked = button?.performClick() == true
        }
        assertTrue("Missing or unclickable enabled button: $text", clicked)
    }

    private fun awaitText(activity: Activity, text: String) = awaitText(activity, Regex(Regex.escape(text)))

    private fun awaitText(activity: Activity, pattern: Regex) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = SystemClock.elapsedRealtime() + 30_000
        var displayed: List<String> = emptyList()
        do {
            instrumentation.runOnMainSync {
                displayed = views(activity.window.decorView).filterIsInstance<TextView>()
                    .map { it.text.toString() }.toList()
            }
            if (displayed.any { pattern.matches(it) }) return
            SystemClock.sleep(40)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail("Release did not display $pattern. Displayed: $displayed")
    }
}
