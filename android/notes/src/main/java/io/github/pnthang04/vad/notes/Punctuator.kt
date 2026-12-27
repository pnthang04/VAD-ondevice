package io.github.pnthang04.vad.notes

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.LongBuffer
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32

/**
 * Small transformer that labels every syllable with the mark after it and its case.
 * `reference/punctuation.py` trains it and reads text in the same way.
 * @param vocabulary Frequent syllables in the order of their numbers.
 */
internal class Punctuator(
    private val environment: OrtEnvironment,
    vocabulary: List<String>,
    threads: Int,
    model: ByteBuffer,
) : TextRestorer {
    private val known = vocabulary.withIndex().associate { (index, word) -> word to index + 1L }
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        environment.createSession(model, options)
    }

    override fun restore(words: List<String>): List<String> {
        if (words.isEmpty()) return words
        // The first and the last number are EDGE: they tell the model where the text begins and ends.
        val ids = LongArray(words.size + 2)
        for (i in words.indices) ids[i + 1] = number(key(words[i]))
        val result = arrayOfNulls<String>(words.size)
        var begin = 0
        while (begin < ids.size) {
            val end = minOf(begin + LENGTH, ids.size)
            val skip = if (begin > 0) OVERLAP / 2 else 0
            OnnxTensor.createTensor(environment, LongBuffer.wrap(ids, begin, end - begin).slice(),
                longArrayOf(1, (end - begin).toLong())).use { input ->
                session.run(mapOf("ids" to input)).use { output ->
                    val marks = (output[0] as OnnxTensor).floatBuffer
                    val cases = (output[1] as OnnxTensor).floatBuffer
                    for (i in skip until end - begin) {
                        val at = begin + i - 1
                        if (at !in words.indices) continue
                        val word = words[at].lowercase(Locale.ROOT)
                        val written = when ((0 until CASES).maxByOrNull { cases.get(i * CASES + it) }) {
                            1 -> word.replaceFirstChar { it.titlecase(Locale.ROOT) }
                            2 -> word.uppercase(Locale.ROOT)
                            else -> word
                        }
                        result[at] = written + MARKS[(MARKS.indices).maxByOrNull { marks.get(i * MARKS.size + it) } ?: 0]
                    }
                }
            }
            if (end == ids.size) break
            begin = end - OVERLAP
        }
        return result.map(::checkNotNull)
    }

    private fun number(key: String): Long =
        known[key] ?: (1 + known.size + CRC32().apply { update(key.toByteArray()) }.value % BUCKETS)

    override fun close() = session.close()

    companion object {
        private const val LENGTH = 128
        private const val OVERLAP = 32
        private const val BUCKETS = 1024
        private const val CASES = 3
        private val MARKS = listOf("", ",", ".", "?")
        private val TONE = Regex("([ou])([\u0300\u0301\u0303\u0309\u0323])([aey])(?![\\p{L}\\p{N}_])")

        /** Lower case with one spelling for the tone mark of final oa, oe and uy. */
        fun key(word: String): String = Normalizer.normalize(
            Normalizer.normalize(word.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(TONE, "$1$3$2"), Normalizer.Form.NFC)
    }
}
