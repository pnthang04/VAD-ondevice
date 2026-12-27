package io.github.pnthang04.vad.notes

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor

internal const val RATE = 16_000

/**
 * One spoken sentence, or a pause during which the microphone was not available.
 * @property start First sample in the audio. Text that never had audio has [start] equal to [end].
 * @property text Null until the sentence has been recognized.
 * @property heard The words of the recognizer behind [text], or null when the user typed the text.
 * @property missingMs Length of the interruption, or 0 for a sentence.
 */
internal data class Segment(val start: Long, val end: Long, val text: String? = null, val missingMs: Long = 0,
    val heard: String? = null) {
    val spoken: Boolean get() = missingMs == 0L
}

/**
 * @property id Creation time in milliseconds.
 * @property complete False while audio is arriving, and after the app ended in the middle of a recording.
 * @property partial True when an opened file could not be read to its end.
 */
internal data class Recording(
    val id: Long,
    val name: String? = null,
    val segments: List<Segment> = emptyList(),
    val samples: Long = 0,
    val complete: Boolean = false,
    val partial: Boolean = false,
    val hasAudio: Boolean = true,
) {
    val title: String get() = name ?: segments.firstOrNull { !it.text.isNullOrEmpty() }?.text.orEmpty().trimEnd('.', ',')
    val waiting: Int get() = segments.count { it.text == null }
    val sentences: Int get() = segments.count { it.spoken }
}

/**
 * Recordings in private app storage. Each one is a folder with its audio and a journal that only grows,
 * so whatever was written before the app ended is still there afterwards.
 * Everything except [append] and [settle] is used on the main thread.
 * @param writer Runs file work in order, away from the caller.
 * @param failed Reports file work that did not succeed. Runs on the writer.
 */
internal class Library(
    private val folder: File,
    private val writer: Executor,
    private val clock: () -> Long = System::currentTimeMillis,
    private val failed: (IOException) -> Unit = {},
) {
    private val recordings = TreeMap<Long, Recording>(reverseOrder())
    private val sounds = HashMap<Long, SoundWriter>() // Only used by the writer.

    init {
        folder.listFiles().orEmpty().forEach { entry ->
            val id = entry.name.toLongOrNull() ?: return@forEach
            val journal = File(entry, JOURNAL)
            if (journal.isFile) recordings[id] = read(id, journal.readText(), sound(id).isFile)
            else entry.deleteRecursively() // Ended before the first entry was written.
        }
    }

    /** Newest first. */
    fun all(): List<Recording> = recordings.values.toList()

    operator fun get(id: Long): Recording? = recordings[id]

    fun sound(id: Long) = File(File(folder, id.toString()), SOUND)

    /** @param file True when the audio is copied from a file, which cannot be resumed after a restart. */
    fun create(name: String? = null, file: Boolean = false): Recording {
        val now = clock()
        // Two recordings in the same millisecond, or a clock that moved back, must not share a folder.
        val id = if (recordings.containsKey(now)) recordings.firstKey() + 1 else now
        recordings[id] = Recording(id)
        log(id, if (file) "file" else "live")
        if (name != null) rename(id, name)
        return recordings.getValue(id)
    }

    /** Adds one encoded block of audio. Can be called on any thread. */
    fun append(id: Long, block: ByteArray) = writer.execute {
        guard { sounds.getOrPut(id) { SoundWriter(sound(id)) }.write(block) }
    }

    /** Waits until everything that was handed over before is on disk. For background threads. */
    fun settle() = CountDownLatch(1).let { done ->
        writer.execute(done::countDown)
        done.await()
    }

    fun addSentence(id: Long, start: Long, end: Long) =
        change(id, "sentence\t$start\t$end") { it.copy(segments = it.segments + Segment(start, end)) }

    fun addGap(id: Long, at: Long, missingMs: Long) = change(id, "gap\t$at\t$missingMs") {
        it.copy(segments = it.segments + Segment(at, at, "", missingMs))
    }

    /** @param heard What the recognizer heard, or null when the user typed the text. */
    fun write(id: Long, index: Int, text: String, heard: String? = null) {
        val segment = recordings[id]?.segments?.getOrNull(index)
        if (segment == null || segment.text == text && (heard == null || heard == segment.heard)) return
        change(id, "text\t$index\t${escape(text)}" + if (heard == null) "" else "\t${escape(heard)}") {
            it.copy(segments = it.segments.toMutableList().also { all -> all[index] = segment.copy(text = text, heard = heard) })
        }
    }

    fun rename(id: Long, name: String) = change(id, "name\t${escape(name)}") { it.copy(name = name.ifBlank { null }) }

    /** The audio of an opened file was read to its end. */
    fun copied(id: Long) = change(id, "copied") { it }

    fun markPartial(id: Long) = change(id, "partial") { it.copy(partial = true) }

    /** No audio and no sentences will be added any more. */
    fun complete(id: Long, samples: Long) {
        change(id, "complete\t$samples") { it.copy(samples = samples, complete = true) }
        writer.execute { guard { sounds.remove(id)?.close() } }
    }

    fun deleteAudio(id: Long) {
        val recording = recordings[id] ?: return
        recordings[id] = recording.copy(hasAudio = false)
        writer.execute {
            guard {
                sounds.remove(id)?.close()
                if (sound(id).exists() && !sound(id).delete()) throw IOException("Cannot delete the audio of $id")
            }
        }
    }

    fun delete(id: Long) {
        if (recordings.remove(id) == null) return
        writer.execute {
            guard {
                sounds.remove(id)?.close()
                val place = File(folder, id.toString())
                if (place.exists() && !place.deleteRecursively()) throw IOException("Cannot delete recording $id")
            }
        }
    }

    /** Takes over the plain text notes of version 1.4, one line per sentence and without audio. */
    fun adopt(notes: File) {
        notes.listFiles().orEmpty().sortedBy { it.name }.forEach { file ->
            val id = file.name.removeSuffix(".txt").toLongOrNull() ?: return@forEach
            if (recordings.containsKey(id)) return@forEach
            recordings[id] = Recording(id, hasAudio = false)
            log(id, "live")
            file.readText().lines().filter { it.isNotBlank() }.forEachIndexed { index, line ->
                addSentence(id, 0, 0)
                write(id, index, line.trim())
            }
            complete(id, 0)
            writer.execute { guard { if (File(File(folder, "$id"), JOURNAL).isFile) file.delete() } }
        }
    }

    private fun change(id: Long, entry: String, update: (Recording) -> Recording) {
        val recording = recordings[id] ?: return
        recordings[id] = update(recording)
        log(id, entry)
    }

    private fun log(id: Long, entry: String) = writer.execute {
        guard {
            val place = File(folder, id.toString())
            if (!place.isDirectory && !place.mkdirs()) throw IOException("Cannot create $place")
            FileOutputStream(File(place, JOURNAL), true).use { it.write("$entry\n".toByteArray()) }
        }
    }

    private fun guard(work: () -> Unit) {
        try {
            work()
        } catch (error: IOException) {
            failed(error)
        }
    }

    private companion object {
        const val JOURNAL = "journal.tsv"
        const val SOUND = "sound.ima"

        fun escape(text: String) = text.replace("\\", "\\\\").replace("\t", " ").replace("\r", "").replace("\n", "\\n")

        fun unescape(text: String) = Regex("\\\\(.)").replace(text) { if (it.groupValues[1] == "n") "\n" else it.groupValues[1] }

        fun read(id: Long, journal: String, hasAudio: Boolean): Recording {
            var name: String? = null
            val segments = ArrayList<Segment>()
            var samples = 0L
            var complete = false
            var unread = false
            var partial = false
            // Without its line break, the last entry was not written completely.
            for (line in journal.substringBeforeLast('\n', "").lineSequence()) {
                val part = line.split('\t')
                when (part[0]) {
                    "file" -> unread = true
                    "copied" -> unread = false
                    "partial" -> partial = true
                    "name" -> name = unescape(part[1]).ifBlank { null }
                    "sentence" -> segments += Segment(part[1].toLong(), part[2].toLong())
                    "gap" -> segments += Segment(part[1].toLong(), part[1].toLong(), "", part[2].toLong())
                    "text" -> part[1].toInt().let { segments[it] = segments[it].copy(text = unescape(part[2]), heard = part.getOrNull(3)?.let(::unescape)) }
                    "complete" -> {
                        samples = part[1].toLong()
                        complete = true
                    }
                }
            }
            return Recording(id, name, segments, samples, complete, partial || unread, hasAudio)
        }
    }
}
