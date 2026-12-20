package io.github.pnthang04.vad

import android.os.ParcelFileDescriptor
import android.util.Base64
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry

/** Persist CI measurements outside the test APK, which AGP uninstalls after testing. */
internal fun recordBenchmark(message: String) {
    Log.i("VadSdkBenchmark", message)
    if (InstrumentationRegistry.getArguments().getString("vadBenchmarkEvidence") != "true") return
    // The file belongs to the adb shell user. UiAutomation works on API 24+
    // without granting storage permissions to the SDK or its test package.
    // UiAutomation executes argv directly (including on API 24). Use one
    // whitespace-free argument and a shell script staged by the CI host.
    val encoded = Base64.encodeToString(message.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    val command = "sh /data/local/tmp/vad-benchmark-write.sh $encoded"
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val output = automation.executeShellCommand(command).use {
        ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText()
    }
    check(output.trim() == "VAD_WRITE_OK") { "Cannot persist benchmark: $output" }
}
