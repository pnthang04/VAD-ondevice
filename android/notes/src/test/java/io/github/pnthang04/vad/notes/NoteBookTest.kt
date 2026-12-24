package io.github.pnthang04.vad.notes

import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NoteBookTest {
    @get:Rule val temporary = TemporaryFolder()
    private val folder by lazy { File(temporary.root, "notes") }
    private val direct = Executor { it.run() }
    private var now = 1_000L

    private fun open(failed: (IOException) -> Unit = { throw it }) = NoteBook(folder, direct, { now }, failed)

    @Test
    fun notesSurviveARestartNewestFirst() {
        val book = open()
        val first = book.create().id
        book.append(first, "Mua sữa")
        book.append(first, "Gọi cho mẹ")
        now = 2_000
        val second = book.create().id
        book.edit(second, "\n  Họp lúc chín giờ\nPhòng hai")

        val notes = open().all()
        assertEquals(listOf(second, first), notes.map { it.id })
        assertEquals("Họp lúc chín giờ", notes[0].title)
        assertEquals("Mua sữa\nGọi cho mẹ", notes[1].text)
    }

    @Test
    fun aSentenceGoesOnItsOwnLineAfterTypedText() {
        val book = open()
        val id = book.create().id
        book.edit(id, "Gõ tay \n\n")
        book.append(id, "Nói thêm")
        assertEquals("Gõ tay\nNói thêm", book[id]?.text)
    }

    @Test
    fun aDeletedNoteStaysDeletedWhenALateSentenceArrives() {
        val book = open()
        val id = book.create().id
        book.edit(id, "Xóa đi")
        book.delete(id)
        book.append(id, "Câu đến muộn")
        assertNull(book[id])
        assertEquals(emptyList<Note>(), open().all())
    }

    @Test
    fun notesCreatedTogetherOrAfterTheClockMovedBackDoNotCollide() {
        val book = open()
        val ids = listOf(book.create().id, book.create().id)
        now = 500
        assertEquals(3, (ids + book.create().id).distinct().size)
    }

    @Test
    fun anUnfinishedWriteIsIgnored() {
        val book = open()
        book.edit(book.create().id, "Còn nguyên")
        File(folder, "1000.partial").writeText("Còn ng")
        assertEquals(listOf("Còn nguyên"), open().all().map { it.text })
        assertEquals(listOf("1000.txt"), folder.list()?.toList())
    }

    @Test
    fun aFailedWriteIsReportedAndKeepsTheTextInMemory() {
        folder.writeText("A file where the folder should be")
        val errors = mutableListOf<IOException>()
        val book = open { errors += it }
        val id = book.create().id
        book.edit(id, "Vẫn còn")
        assertEquals(1, errors.size)
        assertEquals("Vẫn còn", book[id]?.text)
    }
}
