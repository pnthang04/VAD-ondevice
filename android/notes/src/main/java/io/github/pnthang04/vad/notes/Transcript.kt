package io.github.pnthang04.vad.notes

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/** Files that a recording can be saved as. */
internal object Transcript {
    private const val WORDS_PER_CAPTION = 12

    /** 1:02:03 or 2:03. */
    fun time(samples: Long): String {
        val seconds = samples / RATE
        val rest = String.format(Locale.ROOT, "%02d:%02d", seconds / 60 % 60, seconds % 60)
        return if (seconds >= 3600) "${seconds / 3600}:$rest" else rest.removePrefix("0")
    }

    fun text(recording: Recording): String = recording.segments.filter { !it.text.isNullOrBlank() }.joinToString("\n") {
        // Text that was typed or adopted from an older version has no place in any audio.
        if (it.end > it.start) "[${time(it.start)}] ${it.text}" else it.text.orEmpty()
    }

    /** SubRip captions. Long sentences are divided, with time in proportion to the number of words. */
    fun captions(recording: Recording): String {
        val captions = recording.segments.filter { !it.text.isNullOrBlank() && it.end > it.start }.flatMap { segment ->
            val words = segment.text.orEmpty().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val parts = words.chunked(WORDS_PER_CAPTION)
            val length = segment.end - segment.start
            var before = 0
            parts.map { part ->
                val from = segment.start + length * before / words.size
                before += part.size
                Triple(from, segment.start + length * before / words.size, part.joinToString(" "))
            }
        }
        return captions.withIndex().joinToString("\n") { (index, caption) ->
            "${index + 1}\n${stamp(caption.first)} --> ${stamp(caption.second)}\n${caption.third}\n"
        }
    }

    private fun stamp(samples: Long): String {
        val ms = samples * 1000 / RATE
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
    }

    /** Writes mono 16-bit PCM, which every player opens. */
    fun wav(sound: SoundReader, output: OutputStream) {
        val samples = sound.samples
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt((36 + samples * 2).toInt()).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt((samples * 2).toInt())
        output.write(header.array())
        var at = 0L
        while (at < samples) {
            val pcm = sound.pcm(at, RATE)
            val bytes = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            bytes.asShortBuffer().put(pcm)
            output.write(bytes.array())
            at += pcm.size
        }
    }
}
