package io.github.pnthang04.vad.notes

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.pnthang04.vad.SileroVad
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotesInstrumentedTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as NotesApp

    @Before
    @After
    fun clean() = onMain { app.book.all().forEach { app.book.delete(it.id) } }

    @Test
    fun recordingIsWrittenDownOnTheDevice() {
        val assets = instrumentation.context.assets
        val fixture = Fixture(assets.open("expected.json").bufferedReader().use { it.readText() },
            assets.open("speech.wav").use { it.readBytes() })
        val before = Debug.getPss()
        val opening = SystemClock.elapsedRealtime()
        openRecognizer(app.assets).use { recognizer ->
            val opened = SystemClock.elapsedRealtime()
            // Quantized kernels differ between processors, so allow a word or so against the desktop result.
            val piece = wordErrorRate(words(fixture.pieceText), words(recognizer.transcribe(fixture.piece)))
            assertTrue("Differs from the reference: $piece", piece <= 0.08)
            val utterances = SileroVad.fromAsset(app.assets, "silero_vad.onnx").use(fixture::utterances)
            val start = SystemClock.elapsedRealtime()
            val sentences = utterances.map(recognizer::transcribe)
            val taken = SystemClock.elapsedRealtime() - start
            val rate = wordErrorRate(fixture.words, words(sentences.joinToString(" ")))
            Log.i("VoiceNotes", "NOTES_BENCHMARK wer=$rate loadMs=${opened - opening} recognizeMs=$taken " +
                "speechMs=${utterances.sumOf { it.size } / 16} pssKiB=$before->${Debug.getPss()} text=$sentences")
            assertTrue("Expected one text per spoken sentence: $sentences", sentences.size >= 3)
            assertTrue("Word error rate $rate", rate <= 0.2)
        }
    }

    @Test
    fun appCannotReachTheNetwork() {
        for (name in listOf(Manifest.permission.INTERNET, Manifest.permission.ACCESS_NETWORK_STATE)) {
            assertEquals(PackageManager.PERMISSION_DENIED, app.checkSelfPermission(name))
        }
        assertTrue("The ONNX Runtime telemetry provider must not start", app.packageManager
            .getPackageInfo(app.packageName, PackageManager.GET_PROVIDERS).providers.orEmpty()
            .none { it.name.contains("onnxruntime") })
    }

    @Test
    fun typedTextIsSavedListedAndDeletedWithTheNote() {
        val list = launch(NotesActivity::class.java)
        val id = onMain { app.book.create().id }
        val note = launch(NoteActivity::class.java, id)
        onMain { note.findViewById<EditText>(R.id.text).setText("Mua sữa") }
        close(note)
        waitFor("the note in the list") { onMain { list.findViewById<ListView>(R.id.list).count == 1 } }
        assertEquals("Mua sữa", onMain { app.book[id]?.text })
        close(list)
    }

    @Test
    fun recordingStartsStopsAndContinuesThroughRecreation() {
        val id = onMain { app.book.create().id }
        val note = launch(NoteActivity::class.java, id)
        onMain { note.findViewById<EditText>(R.id.text).setText("Đã gõ") }
        onMain { note.findViewById<Button>(R.id.record).performClick() }
        waitFor("the microphone") { onMain { app.dictation.state != Dictation.State.IDLE } }

        val monitor = instrumentation.addMonitor(NoteActivity::class.java.name, null, false)
        onMain { note.recreate() }
        // Some versions resume the old instance once more before they replace it.
        waitFor("the new screen") { monitor.lastActivity.let { it != null && it !== note } }
        val recreated = monitor.lastActivity
        instrumentation.waitForIdleSync()
        assertEquals(id, onMain { app.dictation.noteId })
        assertNull(onMain { app.dictation.error })
        assertTrue(onMain { recreated.findViewById<EditText>(R.id.text).text.startsWith("Đã gõ") })

        close(recreated)
        waitFor("the microphone to close") { onMain { app.dictation.state == Dictation.State.IDLE } }
    }

    @Test
    fun anEmptyNoteLeavesNothingBehind() {
        val id = onMain { app.book.create().id }
        close(launch(NoteActivity::class.java, id))
        waitFor("the empty note to go") { onMain { app.book[id] == null } }
    }

    /** CI keeps the pictures so that the layout can be reviewed. */
    @Test
    fun screensShowTheirContent() {
        onMain {
            for (text in listOf("Mua sữa và bánh mì", "Ý tưởng cho buổi thuyết trình\nMở đầu bằng một câu chuyện",
                "Họp nhóm lúc chín giờ sáng thứ hai\nNhớ mang theo bản kế hoạch\nHỏi lại chị Lan về ngân sách")) {
                app.book.edit(app.book.create().id, text)
            }
        }
        val list = launch(NotesActivity::class.java)
        picture("list")
        assertEquals(3, onMain { list.findViewById<ListView>(R.id.list).childCount })
        val note = launch(NoteActivity::class.java, onMain { app.book.all().first().id })
        picture("note")
        assertTrue(onMain { note.findViewById<Button>(R.id.record).let { it.isShown && it.isEnabled } })
        close(note)
        close(list)
    }

    private fun picture(name: String) {
        SystemClock.sleep(700) // Lets the transition finish.
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val folder = File(app.filesDir, "screens").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun <T : Activity> launch(type: Class<T>, id: Long? = null): T {
        val intent = Intent(app, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (id != null) intent.putExtra(NoteActivity.ID, id)
        return type.cast(instrumentation.startActivitySync(intent))!!.also { instrumentation.waitForIdleSync() }
    }

    private fun close(activity: Activity) {
        onMain { activity.finish() }
        waitFor("the screen to close") { activity.isDestroyed }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(20)
        }
    }

    private fun <T> onMain(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return result!!.getOrThrow()
    }

    private companion object {
        const val TIMEOUT = 15_000L
    }
}
