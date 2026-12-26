package io.github.pnthang04.vad.notes

import io.github.pnthang04.vad.SileroVad
import io.github.pnthang04.vad.UtteranceSegmenter
import java.io.File
import java.util.concurrent.Executor

/**
 * Turns stored audio into text, one piece of work at a time and at the pace of the phone.
 * The library says what is left to do, so work that was cut short continues after a restart.
 * Every member is used on the [main] thread only.
 * @param worker Runs the work in order on one background thread.
 */
internal class Scribe(
    private val library: Library,
    private val worker: Executor,
    private val main: Executor,
    private val changed: () -> Unit,
    private val openVad: () -> SileroVad,
    private val openRecognizer: () -> SpeechRecognizer,
    private val openEditor: () -> Editor,
) {
    private class Copy(val id: Long, val run: (SoundWriter, () -> Boolean) -> Unit) {
        @Volatile var wanted = true
    }

    private var recognizer: SpeechRecognizer? = null // Both are only used by the worker.
    private var editor: Editor? = null
    private val copies = ArrayDeque<Copy>()
    private var copying: Copy? = null
    private val written = HashSet<Long>()

    /** True while a piece of work runs. */
    var busy = false
        private set

    /** The recording that is being worked on. */
    var current: Long? = null
        private set

    /** Set when a piece of work failed. The rest waits for [retry]. */
    var failed = false
        private set

    /** Keep the recognizer in memory, because more sentences are about to arrive. */
    var keepReady = false

    /** Whether audio is kept after everything in it has been written down. */
    var keepAudio = true

    /** The recording that the microphone still adds to. Its sentences arrive by themselves. */
    var live: Long? = null

    /** Queues a file whose audio [copy] stores. It must stop early when its second argument returns false. */
    fun add(id: Long, copy: (SoundWriter, () -> Boolean) -> Unit) {
        copies += Copy(id, copy)
        next()
    }

    /** Must be called when a recording is deleted. */
    fun forget(id: Long) {
        copies.removeAll { it.id == id }
        copying?.let { if (it.id == id) it.wanted = false }
    }

    fun retry() {
        failed = false
        next()
    }

    /** Continues with whatever is left to do. Safe to call at any time. */
    fun next() {
        if (busy) return
        for (id in written.toList()) {
            val recording = library[id]
            if (recording != null && (!recording.complete || recording.waiting > 0)) continue
            written -= id
            if (recording != null && !keepAudio) library.deleteAudio(id)
        }
        val work = copies.removeFirstOrNull()?.let(::store) ?: if (failed) null else cut() ?: transcribe()
        if (work == null) {
            val finished = current != null
            current = null
            if (!keepReady) worker.execute {
                recognizer?.close()
                recognizer = null
                editor?.close()
                editor = null
            }
            if (finished) changed()
            return
        }
        busy = true
        worker.execute {
            val result = work()
            main.execute {
                result()
                busy = false
                changed()
                next()
            }
        }
    }

    private fun store(work: Copy): () -> () -> Unit {
        current = work.id
        copying = work
        val file = library.sound(work.id)
        return {
            val read = runCatching {
                file.parentFile?.mkdirs()
                SoundWriter(file).use { sound -> work.run(sound) { work.wanted } }
            }
            val done: () -> Unit = {
                copying = null
                when {
                    library[work.id] == null -> file.parentFile?.deleteRecursively()
                    read.isFailure -> library.markPartial(work.id)
                    else -> library.copied(work.id)
                }
            }
            done
        }
    }

    /** Finds the sentences in audio that has none yet: an opened file, or a recording that ended without notice. */
    private fun cut(): (() -> () -> Unit)? {
        val open = library.all().firstOrNull { !it.complete && it.id != live } ?: return null
        val id = open.id
        val from = open.segments.maxOfOrNull { it.end } ?: 0
        val file = library.sound(id)
        current = id
        return {
            library.settle()
            val read = runCatching { if (file.isFile) SoundReader(file).use { sound ->
                val segmenter = UtteranceSegmenter(Recorder.DETECTION, Recorder.SENTENCES)
                val first = from / Adpcm.SAMPLES * Adpcm.SAMPLES
                openVad().use { vad ->
                    var at = first
                    while (at < sound.samples) {
                        val frame = sound.floats(at, Adpcm.SAMPLES)
                        segmenter.feed(frame, vad.process(frame))?.let { found(id, first + it.startSample, first + it.endSample) }
                        at += Adpcm.SAMPLES
                    }
                }
                segmenter.finish()?.let { found(id, first + it.startSample, first + it.endSample) }
                sound.samples
            } else 0L }
            val done: () -> Unit = {
                read.onSuccess { samples ->
                    // A recording that ended before the microphone delivered anything is not worth a line in the list.
                    if (samples == 0L && open.name == null && open.segments.isEmpty()) library.delete(id)
                    else library.complete(id, samples)
                }.onFailure { failed = library[id] != null }
            }
            done
        }
    }

    private fun found(id: Long, start: Long, end: Long) = main.execute {
        library.addSentence(id, start, end)
        changed()
    }

    private fun transcribe(): (() -> () -> Unit)? {
        val recording = library.all().firstOrNull { it.waiting > 0 && it.hasAudio } ?: return null
        val id = recording.id
        val index = recording.segments.indexOfFirst { it.text == null }
        val (start, end) = recording.segments[index]
        // The words before a sentence help to place marks, and those after it can still change its end.
        val earlier = (index - 1 downTo maxOf(index - CONTEXT, 0)).takeWhile { recording.segments[it].spoken }.reversed()
        val context = earlier.map { recording.segments[it].run { heard ?: text.orEmpty() } }
        val file = library.sound(id)
        current = id
        return {
            val result = runCatching { recognize(file, start, end) }.recoverCatching {
                // A fresh recognizer helps when memory was short for a moment.
                runCatching { recognizer?.close() }
                recognizer = null
                recognize(file, start, end)
            }.mapCatching { heard -> heard to (editor ?: openEditor().also { editor = it }).edit(context + heard) }
            val done: () -> Unit = {
                result.onSuccess { (heard, texts) ->
                    library.write(id, index, texts.last(), heard)
                    val before = library[id]?.segments?.getOrNull(index - 1)?.heard
                    if (before != null && texts.size > 1) library.write(id, index - 1, texts[texts.size - 2], before)
                    written += id
                }.onFailure { failed = library[id] != null }
            }
            done
        }
    }

    private fun recognize(file: File, start: Long, end: Long): String {
        library.settle()
        val audio = SoundReader(file).use { it.floats(start, (end - start).toInt()) }
        return (recognizer ?: openRecognizer().also { recognizer = it }).transcribe(audio)
    }

    private companion object {
        const val CONTEXT = 3
    }
}
