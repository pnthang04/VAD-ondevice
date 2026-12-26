package io.github.pnthang04.vad.notes

import io.github.pnthang04.vad.SileroVad
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScribeTest {
    @get:Rule val temporary = TemporaryFolder()
    private val direct = Executor { it.run() }
    private val background = ArrayDeque<Runnable>()
    private var now = 1_000L
    private val library by lazy { Library(temporary.root, direct, { now++ }, { throw it }) }
    private val heard = mutableListOf<Int>()
    private var failures = 0
    private var opened = 0
    private var closed = 0
    private val scribe by lazy { scribe(library) }

    private fun scribe(library: Library) = Scribe(library, Executor { background.add(it) }, direct, {}, {
        SileroVad(File(System.getProperty("notes.recognizer")).parentFile.parentFile
            .resolve("models/optimized/silero_vad_16k.onnx").path)
    }, {
        opened++
        object : SpeechRecognizer {
            override fun transcribe(samples: FloatArray): String {
                if (failures > 0) {
                    failures--
                    throw IllegalStateException("Out of memory")
                }
                heard += samples.size
                return "Câu ${heard.size}"
            }
            override fun close() {
                closed++
            }
        }
    }, { Editor(null) })

    private fun work() {
        scribe.next()
        while (background.isNotEmpty()) background.removeFirst().run()
    }

    /** A finished recording of silence with sentences at the given frames. */
    private fun recording(vararg sentences: IntRange): Long {
        val id = library.create().id
        val encoder = Adpcm.Encoder()
        repeat(FRAMES) { library.append(id, encoder.encode(FloatArray(Adpcm.SAMPLES))) }
        for (it in sentences) library.addSentence(id, it.first * 512L, it.last * 512L)
        library.complete(id, FRAMES * 512L)
        return id
    }

    @Test
    fun sentencesAreWrittenInOrderNewestRecordingFirst() {
        val old = recording(0..3)
        val new = recording(1..3, 4..9)
        work()
        assertEquals(listOf(2, 5, 3).map { it * 512 }, heard)
        assertEquals(listOf("Câu 1", "Câu 2"), library[new]?.segments?.map { it.text })
        assertEquals("Câu 3", library[old]?.title)
        assertEquals("One recognizer, released at the end", listOf(1, 1), listOf(opened, closed))
        assertFalse(scribe.busy)
        assertNull(scribe.current)
    }

    @Test
    fun oneFailureIsRepeatedWithAFreshRecognizer() {
        val id = recording(0..3)
        failures = 1
        work()
        assertEquals("Câu 1", library[id]?.title)
        assertEquals(2, opened)
        assertFalse(scribe.failed)
    }

    @Test
    fun repeatedFailuresStopTheWorkUntilTheUserRetries() {
        val id = recording(0..3)
        failures = 2
        work()
        assertTrue(scribe.failed && !scribe.busy)
        work()
        assertEquals("Nothing is tried again by itself", 1, library[id]?.waiting)
        scribe.retry()
        work()
        assertEquals(0, library[id]?.waiting)
    }

    @Test
    fun audioIsDeletedOnlyWhenTheUserWantsItAndEverythingIsWritten() {
        val kept = recording(0..3)
        work()
        scribe.keepAudio = false
        val removed = library.create().id
        library.append(removed, Adpcm.Encoder().encode(FloatArray(Adpcm.SAMPLES)))
        library.addSentence(removed, 0, 512)
        scribe.live = removed
        work()
        assertEquals("Still recording", true, library[removed]?.hasAudio)
        scribe.live = null
        library.complete(removed, 512)
        work()
        assertEquals(false, library[removed]?.hasAudio)
        assertEquals("Older recordings stay as they are", true, library[kept]?.hasAudio)
    }

    @Test
    fun aRecordingThatEndedWithTheAppIsCompleted() {
        val fixture = File(System.getProperty("notes.fixture")).let {
            Fixture(it.resolve("expected.json").readText(), it.resolve("speech.wav").readBytes())
        }
        val id = library.create().id
        val encoder = Adpcm.Encoder()
        val frames = fixture.audio.size / 512
        for (i in 0 until frames) library.append(id, encoder.encode(fixture.audio.copyOfRange(i * 512, i * 512 + 512)))

        // A new process finds the audio without its sentences.
        val found = Library(temporary.root, direct, { now }, { throw it })
        val next = scribe(found)
        next.next()
        while (background.isNotEmpty()) background.removeFirst().run()
        val recording = checkNotNull(found[id])
        assertTrue(recording.complete)
        assertEquals(frames * 512L, recording.samples)
        assertTrue("Sentences: ${recording.segments}", recording.sentences >= 3 && recording.waiting == 0)
        assertTrue(recording.segments.zipWithNext().all { (a, b) -> a.start < b.start && a.end <= b.end })
    }

    @Test
    fun anUnfinishedRecordingWithoutAudioDisappears() {
        library.create()
        work()
        assertEquals(0, library.all().size)
    }

    @Test
    fun filesAreCopiedAndBrokenOnesAreMarked() {
        val good = library.create("Bài giảng", file = true).id
        scribe.add(good) { sound, _ -> repeat(FRAMES) { sound.write(Adpcm.Encoder().encode(FloatArray(512))) } }
        val broken = library.create("Hỏng", file = true).id
        scribe.add(broken) { _, _ -> throw IOException("Unknown format") }
        work()
        assertEquals(FRAMES * 512L, library[good]?.samples)
        assertEquals(listOf(true, false), listOf(library[good]?.complete, library[good]?.partial))
        assertEquals(listOf(true, true), listOf(library[broken]?.complete, library[broken]?.partial))
    }

    @Test
    fun deletingARecordingStopsItsCopy() {
        val id = library.create("Dài", file = true).id
        var blocks = 0
        scribe.add(id) { sound, wanted ->
            while (wanted()) {
                sound.write(Adpcm.Encoder().encode(FloatArray(512)))
                if (++blocks == 3) {
                    scribe.forget(id)
                    library.delete(id)
                }
            }
        }
        work()
        assertEquals(3, blocks)
        assertFalse("No file is left behind", File(temporary.root, "$id").exists())
    }

    private companion object {
        const val FRAMES = 12
    }
}
