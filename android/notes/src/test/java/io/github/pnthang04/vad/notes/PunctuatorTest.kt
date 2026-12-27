package io.github.pnthang04.vad.notes

import ai.onnxruntime.OrtEnvironment
import com.google.gson.JsonParser
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PunctuatorTest {
    private val root = File(System.getProperty("notes.recognizer")).parentFile.parentFile

    @Test
    fun textMatchesThePythonReference() = open().use { punctuator ->
        val examples = JsonParser.parseString(root.resolve("reference/punctuation.json").readText()).asJsonObject.entrySet()
        assertTrue("One example must not fit in a single window", examples.any { it.key.split(' ').size > 128 })
        for ((spoken, written) in examples) {
            assertEquals(written.asString, punctuator.restore(spoken.split(' ')).joinToString(" "))
        }
    }

    @Test
    fun everyWordComesBackOnceForAnyLength() = open().use { punctuator ->
        for (count in listOf(0, 1, 2, 125, 126, 127, 128, 129, 222, 223, 400)) {
            val words = List(count) { if (it % 2 == 0) "một" else "hai" }
            assertEquals(words, punctuator.restore(words).map { it.lowercase().trimEnd(',', '.', '?') })
        }
    }

    @Test
    fun numbersAreWrittenAfterTheMarks() = Editor(open()).use { editor ->
        val text = editor.edit(listOf("lớp em có hai mươi lăm bạn", "bạn nào cũng thích học toán")).joinToString(" ")
        assertTrue(text, text.startsWith("Lớp em có 25 bạn"))
        assertTrue(text, text.endsWith("học toán."))
    }

    @Test
    fun toneMarksHaveOneSpelling() {
        assertEquals("khoẻ", Punctuator.key("Khỏe"))
        assertEquals("khoẻ", Punctuator.key("khoẻ"))
        assertEquals("tuỳ", Punctuator.key("TÙY"))
        assertEquals("toán", Punctuator.key("toán"))
    }

    private fun open(): Punctuator {
        val folder = root.resolve("models/punctuation")
        val model = RandomAccessFile(folder.resolve("punctuation.onnx"), "r").use {
            it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())
        }
        return Punctuator(OrtEnvironment.getEnvironment(), folder.resolve("vocabulary.txt").readLines(), 1, model)
    }
}
