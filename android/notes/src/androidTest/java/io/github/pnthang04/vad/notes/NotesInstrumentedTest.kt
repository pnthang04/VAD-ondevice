package io.github.pnthang04.vad.notes

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.ListView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.pnthang04.vad.SileroVad
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotesInstrumentedTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(*listOfNotNull(
        Manifest.permission.RECORD_AUDIO,
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null).toTypedArray())
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as NotesApp

    @Before
    @After
    fun clean() = onMain { app.library.all().forEach { app.delete(it.id) } }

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
    fun aCompressedFileIsOpenedWrittenDownPlayedAndSaved() {
        val assets = instrumentation.context.assets
        val fixture = Fixture(assets.open("expected.json").bufferedReader().use { it.readText() },
            assets.open("speech.wav").use { it.readBytes() })
        val file = File(app.cacheDir, "Bài giảng.m4a")
        encode(fixture.audio, file)
        val list = launch(NotesActivity::class.java)
        val start = SystemClock.elapsedRealtime()
        var opened: Long? = null
        onMain { app.open(Uri.fromFile(file)) { opened = it } }
        waitFor("the file to open") { onMain { opened != null } }
        val id = checkNotNull(opened)
        waitFor("the text", 180_000) { onMain { app.library[id]!!.let { it.complete && it.waiting == 0 } } }
        val taken = SystemClock.elapsedRealtime() - start
        val recording = onMain { app.library[id]!! }
        assertEquals("Bài giảng", recording.title)
        assertFalse(recording.partial)
        assertTrue("Length ${recording.samples} of ${fixture.audio.size}",
            abs(recording.samples - fixture.audio.size) < RATE / 4)
        val rate = wordErrorRate(fixture.words, words(recording.segments.joinToString(" ") { it.heard.orEmpty() }))
        Log.i("VoiceNotes", "NOTES_BENCHMARK file wer=$rate totalMs=$taken audioMs=${recording.samples / 16} " +
            "text=${recording.segments.map { it.text }}")
        assertTrue("Word error rate $rate", rate <= 0.2)
        val text = recording.segments.joinToString(" ") { it.text.orEmpty() }
        assertTrue("Marks and capitals in $text", text.first().isUpperCase() && text.contains('.') && text.contains(','))

        val saved = File(app.cacheDir, "saved.srt")
        var done: Boolean? = null
        onMain { app.save(id, NotesApp.Format.CAPTIONS, Uri.fromFile(saved)) { done = it } }
        waitFor("the captions") { onMain { done != null } }
        assertEquals(true, done)
        assertTrue(saved.readText().startsWith("1\n00:00:"))

        val from = recording.segments[1].start
        onMain { app.player.play(id, app.library.sound(id), from) }
        waitFor("the audio to play") { onMain { app.player.position > from + RATE / 4 } }
        onMain { app.player.stop() }
        close(list)
    }

    @Test
    fun recordingContinuesWhileTheAppIsHidden() {
        val list = launch(NotesActivity::class.java)
        onMain { list.findViewById<View>(R.id.record).performClick() }
        waitFor("the microphone") {
            assertNull(onMain { app.recorder.problem })
            onMain { app.recorder.state == Recorder.State.LISTENING || app.recorder.state == Recorder.State.SPEAKING }
        }
        val id = checkNotNull(onMain { app.recorder.id })
        waitFor("the service") { onMain { app.service != null } }
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        SystemClock.sleep(2_000)
        val before = onMain { app.recorder.milliseconds }
        SystemClock.sleep(3_000)
        val after = onMain { app.recorder.milliseconds }
        assertTrue("Recorded $before ms, then $after ms", after - before > 2_000)

        onMain { app.recorder.stop() }
        waitFor("the recording to end") { onMain { !app.recorder.active && app.library[id]?.waiting == 0 } }
        assertTrue(onMain { app.library[id]!!.samples } >= after * RATE / 1000)
        waitFor("the service to end") { onMain { app.service == null } }
    }

    /** CI keeps the pictures so that the layout can be reviewed. */
    @Test
    fun screensShowTheirContent() {
        val id = onMain {
            write("Mua sữa và bánh mì")
            write("Ý tưởng cho buổi thuyết trình", "Mở đầu bằng một câu chuyện")
            write("Họp nhóm lúc chín giờ sáng thứ Hai.", "Nhớ mang theo bản kế hoạch và danh sách những việc " +
                "còn lại của tháng này.", "Hỏi lại chị Lan về ngân sách nhé.")
        }
        val list = launch(NotesActivity::class.java)
        picture("list")
        assertEquals(3, onMain { list.findViewById<ListView>(R.id.list).childCount })
        val note = launch(NoteActivity::class.java, id)
        picture("note")
        val sentences = onMain { note.findViewById<ListView>(R.id.list) }
        assertEquals(3, onMain { sentences.childCount })
        assertTrue(onMain { note.findViewById<View>(R.id.action).let { it.isShown && it.isEnabled } })

        onMain { app.delete(id) }
        waitFor("the screen of a deleted recording to close") { note.isDestroyed }
        waitFor("the list to change") { onMain { list.findViewById<ListView>(R.id.list).count == 2 } }
        close(list)
    }

    /** A finished recording of silence with these sentences. */
    private fun write(vararg sentences: String): Long {
        val id = app.library.create().id
        val encoder = Adpcm.Encoder()
        repeat(sentences.size * 125) { app.library.append(id, encoder.encode(FloatArray(Adpcm.SAMPLES))) }
        sentences.forEachIndexed { index, text ->
            app.library.addSentence(id, index * 4L * RATE, index * 4L * RATE + 3 * RATE)
            app.library.write(id, index, text)
        }
        app.library.complete(id, sentences.size * 4L * RATE)
        return id
    }

    /** Writes AAC audio in an MP4 file, the format of most phone recorders. */
    private fun encode(audio: FloatArray, file: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val info = MediaCodec.BufferInfo()
        var at = 0
        var track = -1
        while (true) {
            val input = if (at <= audio.size) codec.dequeueInputBuffer(10_000) else -1
            if (input >= 0) {
                val buffer = codec.getInputBuffer(input)!!.order(ByteOrder.nativeOrder())
                val count = minOf(buffer.remaining() / 2, audio.size - at)
                for (i in 0 until count) buffer.putShort((audio[at + i] * 32767).toInt().toShort())
                codec.queueInputBuffer(input, 0, count * 2, at * 1_000_000L / RATE,
                    if (count == 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                at += if (count == 0) 1 else count
            }
            val output = codec.dequeueOutputBuffer(info, 10_000)
            if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            }
            if (output < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                muxer.writeSampleData(track, codec.getOutputBuffer(output)!!, info)
            }
            codec.releaseOutputBuffer(output, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        muxer.stop()
        muxer.release()
        codec.release()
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

    private fun waitFor(what: String, timeout: Long = TIMEOUT, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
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
