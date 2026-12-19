package com.example.vad

import com.google.gson.JsonParser
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class VectorTest {
    @Test fun matchesReferenceAndResets() {
        val root = File(checkNotNull(System.getProperty("vad.repoRoot")))
        val vectors = File(root, "testvectors").listFiles { file -> file.extension == "wav" }
            ?.sortedBy { it.name }.orEmpty()
        assertTrue("No test vectors found", vectors.isNotEmpty())

        SileroVad(File(root, "models/silero_vad.onnx").absolutePath).use { model ->
            for (wav in vectors) {
                val json = JsonParser.parseString(wav.resolveSibling("${wav.nameWithoutExtension}.json").readText())
                    .asJsonObject
                assertEquals(16000, json["sample_rate"].asInt)
                assertEquals(512, json["frame_size"].asInt)
                val expected = json["probabilities"].asJsonArray
                val events = json["events"].asJsonArray.map {
                    val event = it.asJsonObject
                    event["frame"].asInt to event["event"].asString
                }
                val params = json["parameters"].asJsonObject
                val samples = readPcm16(wav)
                val frames = (samples.size + 511) / 512
                assertEquals(wav.name, expected.size(), frames)

                // Replaying the same audio exercises reset of both state and context.
                repeat(2) {
                    model.reset()
                    val detector = VadEventDetector(
                        params["start_threshold"].asFloat,
                        params["end_threshold"].asFloat,
                        params["min_speech_frames"].asInt,
                        params["min_silence_frames"].asInt,
                    )
                    val actualEvents = mutableListOf<Pair<Int, String>>()
                    val frame = FloatArray(512)
                    for (index in 0 until frames) {
                        for (i in frame.indices) {
                            frame[i] = samples.getOrElse(index * 512 + i) { 0 }.toFloat() / 32768f
                        }
                        val p = model.process(frame)
                        val delta = abs(p.toDouble() - expected[index].asDouble)
                        assertTrue("${wav.name}, frame $index: probability error $delta", delta < 1e-3)
                        val event = when (detector.feed(p)) {
                            VadEvent.SpeechStart -> "SPEECH_START"
                            VadEvent.SpeechEnd -> "SPEECH_END"
                            null -> null
                        }
                        if (event != null) actualEvents.add(index to event)
                    }
                    assertEquals(wav.name, events, actualEvents)
                }
            }
        }
    }

    private fun readPcm16(file: File): ShortArray {
        val buffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(): String {
            val bytes = ByteArray(4)
            buffer.get(bytes)
            return String(bytes, Charsets.US_ASCII)
        }
        assertEquals("RIFF", tag())
        buffer.getInt()
        assertEquals("WAVE", tag())
        var validFormat = false
        var samples: ShortArray? = null
        while (buffer.remaining() >= 8) {
            val name = tag()
            val size = buffer.getInt()
            require(size >= 0 && size <= buffer.remaining())
            val end = buffer.position() + size
            when (name) {
                "fmt " -> {
                    require(size >= 16)
                    assertEquals(1, buffer.getShort().toInt())
                    assertEquals(1, buffer.getShort().toInt())
                    assertEquals(16000, buffer.getInt())
                    assertEquals(32000, buffer.getInt())
                    assertEquals(2, buffer.getShort().toInt())
                    assertEquals(16, buffer.getShort().toInt())
                    validFormat = true
                }
                "data" -> {
                    require(size % 2 == 0)
                    samples = ShortArray(size / 2) { buffer.getShort() }
                }
            }
            buffer.position(end + (size % 2))
        }
        assertTrue("Missing PCM16 format: ${file.name}", validFormat)
        return checkNotNull(samples) { "Missing data chunk: ${file.name}" }
    }
}
