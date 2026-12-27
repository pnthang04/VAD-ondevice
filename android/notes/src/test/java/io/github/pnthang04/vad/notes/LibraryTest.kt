package io.github.pnthang04.vad.notes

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

class LibraryTest {
    @get:Rule val temporary = TemporaryFolder()
    private val folder by lazy { File(temporary.root, "recordings") }
    private var now = 1_000L

    private fun open(failed: (IOException) -> Unit = { throw it }) = Library(folder, Executor { it.run() }, { now }, failed)

    @Test
    fun recordingsSurviveARestartNewestFirst() {
        val library = open()
        val first = library.create().id
        library.append(first, ByteArray(Adpcm.BYTES))
        library.addSentence(first, 100, 900)
        library.addSentence(first, 1_000, 2_000)
        library.addGap(first, 2_000, 65_000)
        library.write(first, 0, "Xin chào\tcác bạn\nhôm nay \\n")
        library.complete(first, 4_096)
        now = 2_000
        val second = library.create("Bài giảng").id

        val found = open().all()
        assertEquals(listOf(second, first), found.map { it.id })
        assertEquals("Bài giảng", found[0].title)
        assertFalse(found[0].complete)
        with(found[1]) {
            assertEquals("Xin chào các bạn\nhôm nay \\n", segments[0].text)
            assertEquals(listOf(1, 2), listOf(waiting, sentences))
            assertEquals(65_000L, segments[2].missingMs)
            assertEquals(4_096L, samples)
            assertTrue(complete && hasAudio && !partial)
        }
    }

    @Test
    fun correctionsOfTheUserAreToldApartFromRecognizedText() {
        val library = open()
        val id = library.create().id
        repeat(2) { library.addSentence(id, it * 512L, it * 512L + 512) }
        library.write(id, 0, "Có 25 người.", "có hai mươi lăm người")
        library.write(id, 1, "Sai rồi", "sai rồi")
        library.write(id, 1, "Đúng rồi")
        assertEquals(listOf("có hai mươi lăm người", null), open()[id]?.segments?.map { it.heard })
        assertEquals("Đúng rồi", open()[id]?.segments?.last()?.text)
    }

    @Test
    fun anEntryThatWasCutOffIsIgnored() {
        val library = open()
        val id = library.create().id
        library.addSentence(id, 0, 512)
        val journal = File(File(folder, "$id"), "journal.tsv")
        journal.appendText("sentence\t512\t10")
        assertEquals(listOf(Segment(0, 512)), open()[id]?.segments)
    }

    @Test
    fun aFileThatWasNotReadToItsEndIsMarked() {
        val library = open()
        val read = library.create("a", file = true).id
        library.copied(read)
        val cut = library.create("b", file = true).id
        val again = open()
        assertEquals(listOf(false, true), listOf(again[read]?.partial, again[cut]?.partial))
    }

    @Test
    fun aDeletedRecordingStaysDeletedWhenALateSentenceArrives() {
        val library = open()
        val id = library.create().id
        library.append(id, ByteArray(Adpcm.BYTES))
        library.delete(id)
        library.addSentence(id, 0, 512)
        library.write(id, 0, "Câu đến muộn")
        assertNull(library[id])
        assertEquals(emptyList<Recording>(), open().all())
    }

    @Test
    fun audioCanBeDeletedWhileTheTextStays() {
        val library = open()
        val id = library.create().id
        library.append(id, ByteArray(Adpcm.BYTES))
        library.addSentence(id, 0, 512)
        library.write(id, 0, "Còn chữ.")
        library.complete(id, 512)
        library.deleteAudio(id)
        assertFalse(library.sound(id).exists())
        assertEquals("Còn chữ", open()[id]?.takeIf { !it.hasAudio }?.title)
    }

    @Test
    fun recordingsCreatedTogetherOrAfterTheClockMovedBackDoNotCollide() {
        val library = open()
        val ids = listOf(library.create().id, library.create().id)
        now = 500
        assertEquals(3, (ids + library.create().id).distinct().size)
    }

    @Test
    fun notesOfTheFirstVersionAreTakenOverOnce() {
        val notes = File(temporary.root, "notes").apply { mkdirs() }
        File(notes, "700.txt").writeText("Mua sữa\n\nGọi cho mẹ")
        open().adopt(notes)
        assertEquals(emptyList<String>(), notes.list().orEmpty().toList())
        val library = open().apply { adopt(notes) }
        val note = library.all().single()
        assertEquals(700L, note.id)
        assertEquals("Mua sữa\nGọi cho mẹ", Transcript.text(note))
        assertTrue(note.complete && !note.hasAudio)
    }

    @Test
    fun failedWritesAreReported() {
        folder.writeText("A file where the folder should be")
        val errors = mutableListOf<IOException>()
        val library = open { errors += it }
        library.append(library.create().id, ByteArray(Adpcm.BYTES))
        assertEquals(2, errors.size)
    }

    @Test
    fun transcriptsCarryTimes() {
        val library = open()
        val id = library.create().id
        library.addSentence(id, 0, 24L * RATE)
        library.addSentence(id, 3_725L * RATE, 3_727L * RATE)
        library.addSentence(id, 3_730L * RATE, 3_731L * RATE)
        library.write(id, 0, (1..24).joinToString(" ") { "từ$it" })
        library.write(id, 1, "Câu cuối")
        library.write(id, 2, "")
        val recording = checkNotNull(library[id])
        assertEquals("[1:02:05] Câu cuối", Transcript.text(recording).lines().last())
        val captions = Transcript.captions(recording).split("\n\n")
        assertEquals("1\n00:00:00,000 --> 00:00:12,000\n" + (1..12).joinToString(" ") { "từ$it" }, captions[0])
        assertEquals("3\n01:02:05,000 --> 01:02:07,000\nCâu cuối", captions[2].trimEnd())
        assertEquals(3, captions.size)
        assertEquals("0:07", Transcript.time(7L * RATE))
    }
}
