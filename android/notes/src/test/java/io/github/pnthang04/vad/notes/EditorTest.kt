package io.github.pnthang04.vad.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorTest {
    @Test
    fun sentencesAreRestoredTogetherAndDividedAgain() {
        var asked = emptyList<String>()
        val editor = Editor(object : TextRestorer {
            override fun restore(words: List<String>): List<String> {
                asked = words
                return words.map { if (it == "lăm") "lăm," else it }
            }
            override fun close() = Unit
        })
        assertEquals(listOf("lớp có 25, bạn", "", "rất vui"), editor.edit(listOf("lớp có hai mươi lăm bạn", "", "rất vui")))
        assertEquals("lớp có hai mươi lăm bạn rất vui", asked.joinToString(" "))
    }

    @Test
    fun numbersAreWrittenWithoutAModelToo() = assertEquals(listOf("50%"), Editor(null).edit(listOf("năm mươi phần trăm")))
}
