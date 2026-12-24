package io.github.pnthang04.vad.notes

import com.google.gson.Gson
import io.github.pnthang04.vad.SileroVad
import io.github.pnthang04.vad.UtteranceSegmenter
import io.github.pnthang04.vad.VadConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale

/** Recordings and Python results written by `reference/notes_fixture.py`. */
internal class Fixture(json: String, wav: ByteArray) {
    private class Expected(
        val piece_samples: Int,
        val piece_text: String,
        val feature_frames: Int,
        val features: Map<String, List<Float>>,
        val words: List<String>,
    )

    private val expected = Gson().fromJson(json, Expected::class.java)
    val audio: FloatArray = ByteBuffer.wrap(wav, HEADER, wav.size - HEADER).order(ByteOrder.LITTLE_ENDIAN)
        .asShortBuffer().let { pcm -> FloatArray(pcm.remaining()) { pcm.get(it) / 32768f } }
    val piece: FloatArray = audio.copyOf(expected.piece_samples)
    val pieceText: String = expected.piece_text
    val featureFrames: Int = expected.feature_frames
    val features: Map<Int, List<Float>> = expected.features.mapKeys { it.key.toInt() }
    val words: List<String> = expected.words

    /** Cuts the recording into sentences exactly as the app does while recording. */
    fun utterances(vad: SileroVad): List<FloatArray> {
        val segmenter = UtteranceSegmenter(VadConfig.SENSITIVE, Dictation.UTTERANCES)
        val found = (0 until audio.size / FRAME).mapNotNull { index ->
            val frame = audio.copyOfRange(index * FRAME, (index + 1) * FRAME)
            segmenter.feed(frame, vad.process(frame))
        }
        return (found + listOfNotNull(segmenter.finish())).map { it.samples }
    }

    private companion object {
        const val HEADER = 44
        const val FRAME = 512
    }
}

private val movedTone = Regex("([ou])([\u0300\u0301\u0303\u0309\u0323])([aey])(?!\\p{L})")

/** Lower-case words with one spelling for the tone marks of final oa, oe and uy. */
internal fun words(text: String): List<String> {
    val spread = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(movedTone, "$1$3$2")
    return Regex("[\\p{L}\\p{N}]+").findAll(Normalizer.normalize(spread, Normalizer.Form.NFC)).map { it.value }.toList()
}

/** Word error rate: the fewest substitutions, deletions and insertions per spoken word. */
internal fun wordErrorRate(spoken: List<String>, written: List<String>): Double {
    var row = IntArray(written.size + 1) { it }
    for ((i, word) in spoken.withIndex()) {
        val next = IntArray(row.size)
        next[0] = i + 1
        for (j in written.indices) {
            next[j + 1] = minOf(row[j] + if (word == written[j]) 0 else 1, row[j + 1] + 1, next[j] + 1)
        }
        row = next
    }
    return row.last().toDouble() / spoken.size
}
