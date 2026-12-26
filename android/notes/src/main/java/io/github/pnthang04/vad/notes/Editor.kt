package io.github.pnthang04.vad.notes

/** Turns what the recognizer heard into text that is pleasant to read. Used from a single thread. */
internal class Editor(private val restorer: TextRestorer?) : AutoCloseable {
    /** Edits consecutive sentences together, because each one tells something about the others. */
    fun edit(sentences: List<String>): List<String> {
        val words = sentences.map { sentence -> sentence.split(' ').filter { it.isNotEmpty() } }
        val written = if (restorer == null) words.flatten() else restorer.restore(words.flatten())
        var from = 0
        return words.map { sentence ->
            val part = written.subList(from, from + sentence.size)
            from += sentence.size
            SpokenNumbers.write(part.joinToString(" "))
        }
    }

    override fun close() {
        restorer?.close()
    }
}

/** Adds marks and capitals to the words of a text. Used from a single thread. */
internal interface TextRestorer : AutoCloseable {
    /** Returns one written word for every spoken word. */
    fun restore(words: List<String>): List<String>
}
