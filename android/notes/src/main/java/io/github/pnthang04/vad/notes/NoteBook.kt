package io.github.pnthang04.vad.notes

import java.io.File
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.Executor

/** A note is plain text. Its [id] is the creation time in milliseconds. */
internal data class Note(val id: Long, val text: String) {
    val title: String get() = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}

/**
 * Notes in private app storage, one text file each. Use from a single thread, normally the main thread.
 * @param writer Runs file writes in order, away from the caller.
 * @param failed Reports a write that did not succeed. The text is still held in memory.
 */
internal class NoteBook(
    private val folder: File,
    private val writer: Executor,
    private val clock: () -> Long = System::currentTimeMillis,
    private val failed: (IOException) -> Unit = {},
) {
    private val notes = TreeMap<Long, Note>(reverseOrder())

    init {
        // A file without a number is an unfinished write, which rename never published.
        folder.listFiles().orEmpty().forEach { file ->
            val id = file.name.removeSuffix(SUFFIX).toLongOrNull()
            if (id != null) notes[id] = Note(id, file.readText()) else file.delete()
        }
    }

    /** Newest first. */
    fun all(): List<Note> = notes.values.toList()

    operator fun get(id: Long): Note? = notes[id]

    fun create(): Note {
        val now = clock()
        // Two notes in the same millisecond, or a clock that moved back, must not share a file.
        val id = if (notes.containsKey(now)) notes.firstKey() + 1 else now
        return Note(id, "").also { notes[id] = it }
    }

    /** Replaces the text. Does nothing when the note was deleted. */
    fun edit(id: Long, text: String) {
        val note = notes[id] ?: return
        if (note.text == text) return
        notes[id] = note.copy(text = text)
        writer.execute {
            guard {
                if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create the notes folder")
                val partial = File(folder, "$id.partial")
                partial.writeText(text)
                if (!partial.renameTo(file(id))) throw IOException("Cannot replace note $id")
            }
        }
    }

    /** Adds a recognized sentence on its own line. */
    fun append(id: Long, sentence: String) {
        val text = notes[id]?.text ?: return
        edit(id, if (text.isBlank()) sentence else text.trimEnd() + "\n" + sentence)
    }

    fun delete(id: Long) {
        if (notes.remove(id) == null) return
        writer.execute {
            guard { if (file(id).exists() && !file(id).delete()) throw IOException("Cannot delete note $id") }
        }
    }

    private fun guard(write: () -> Unit) {
        try {
            write()
        } catch (error: IOException) {
            failed(error)
        }
    }

    private fun file(id: Long) = File(folder, "$id$SUFFIX")

    private companion object {
        const val SUFFIX = ".txt"
    }
}
