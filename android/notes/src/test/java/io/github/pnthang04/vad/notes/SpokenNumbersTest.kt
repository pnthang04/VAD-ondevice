package io.github.pnthang04.vad.notes

import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenNumbersTest {
    @Test
    fun examplesMatchThePythonReference() {
        val file = File(System.getProperty("notes.recognizer")).parentFile.parentFile.resolve("reference/spoken_numbers.json")
        val examples = JsonParser.parseString(file.readText()).asJsonObject.entrySet()
        assertTrue(examples.size > 30)
        for ((spoken, written) in examples) assertEquals(spoken, written.asString, SpokenNumbers.write(spoken))
    }
}
