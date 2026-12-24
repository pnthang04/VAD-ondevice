package io.github.pnthang04.vad.notes

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Locale

/** Turns the audio of one utterance into text. Used from a single thread. */
internal interface SpeechRecognizer : AutoCloseable {
    /** Accepts mono 16 kHz samples in [-1, 1]. Returns an empty string when nothing was recognized. */
    fun transcribe(samples: FloatArray): String
}

/**
 * Vietnamese zipformer transducer with greedy search, on the ONNX Runtime that the VAD already ships.
 * @param model Opens a model file by name. The buffers must be direct and stay valid until this returns.
 */
internal class ZipformerRecognizer(
    private val environment: OrtEnvironment,
    private val tokens: List<String>,
    threads: Int,
    model: (String) -> ByteBuffer,
) : SpeechRecognizer {
    private val filterBank = FilterBank()
    private val resources = ArrayDeque<AutoCloseable>()
    private val encoder: OrtSession
    private val decoder: OrtSession
    private val joiner: OrtSession
    private val frameBuffer = floats(STATE)
    private val stateBuffer = floats(STATE)
    private val historyBuffer: LongBuffer =
        ByteBuffer.allocateDirect(CONTEXT * Long.SIZE_BYTES).order(ByteOrder.nativeOrder()).asLongBuffer()
    private val joinerInputs: Map<String, OnnxTensor>
    private val decoderInputs: Map<String, OnnxTensor>

    init {
        try {
            encoder = open(model(ENCODER), threads)
            decoder = open(model(DECODER), 1)
            joiner = open(model(JOINER), 1)
            joinerInputs = mapOf(
                "encoder_out" to keep(OnnxTensor.createTensor(environment, frameBuffer, longArrayOf(1, STATE.toLong()))),
                "decoder_out" to keep(OnnxTensor.createTensor(environment, stateBuffer, longArrayOf(1, STATE.toLong()))),
            )
            decoderInputs = mapOf(
                "y" to keep(OnnxTensor.createTensor(environment, historyBuffer, longArrayOf(1, CONTEXT.toLong()))),
            )
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    override fun transcribe(samples: FloatArray): String {
        if (samples.size < MIN_SAMPLES) return ""
        val encoded = encode(samples)
        val pieces = StringBuilder()
        var previous = BLANK
        var last = BLANK
        predict(previous, last)
        for (step in 0 until encoded.remaining() / STATE) {
            for (i in 0 until STATE) frameBuffer.put(i, encoded.get(step * STATE + i))
            val best = joiner.run(joinerInputs).use { argmax((it[0] as OnnxTensor).floatBuffer) }
            if (best == BLANK || tokens[best] == UNKNOWN) continue
            pieces.append(tokens[best])
            previous = last
            last = best
            predict(previous, last)
        }
        return sentence(pieces)
    }

    private fun encode(samples: FloatArray): FloatBuffer {
        val features = filterBank.compute(samples)
        val frames = features.size / FilterBank.BANDS
        val input = floats(features.size).also { it.duplicate().put(features) }
        OnnxTensor.createTensor(environment, input, longArrayOf(1, frames.toLong(), FilterBank.BANDS.toLong())).use { x ->
            OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(frames.toLong())), longArrayOf(1)).use { length ->
                // floatBuffer copies the values, so they outlive the result.
                return encoder.run(mapOf("x" to x, "x_lens" to length), setOf("encoder_out"))
                    .use { (it[0] as OnnxTensor).floatBuffer }
            }
        }
    }

    private fun predict(previous: Int, last: Int) {
        historyBuffer.put(0, previous.toLong()).put(1, last.toLong())
        decoder.run(decoderInputs).use {
            val state = (it[0] as OnnxTensor).floatBuffer
            for (i in 0 until STATE) stateBuffer.put(i, state.get(i))
        }
    }

    private fun argmax(values: FloatBuffer): Int {
        var best = 0
        for (i in 1 until values.remaining()) if (values.get(i) > values.get(best)) best = i
        return best
    }

    private fun open(model: ByteBuffer, threads: Int): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        options.setInterOpNumThreads(1)
        // Spinning threads would drain the battery between sentences.
        options.addConfigEntry("session.intra_op.allow_spinning", "0")
        keep(environment.createSession(model, options))
    }

    private fun <T : AutoCloseable> keep(resource: T): T = resource.also { resources.addFirst(it) }

    override fun close() {
        while (resources.isNotEmpty()) resources.removeFirst().close()
    }

    companion object {
        const val ENCODER = "encoder.onnx"
        const val DECODER = "decoder.onnx"
        const val JOINER = "joiner.onnx"
        private const val STATE = 512
        private const val CONTEXT = 2
        private const val BLANK = 0
        private const val UNKNOWN = "<unk>"
        private const val MIN_SAMPLES = 3_200

        /** Reads the vocabulary: one token and its number per line, ordered by number. */
        fun tokens(text: String): List<String> = text.lineSequence().filter { it.isNotBlank() }
            .mapIndexed { index, line ->
                require(line.substringAfterLast(' ').toInt() == index) { "Unexpected token order at $index" }
                line.substringBeforeLast(' ')
            }.toList()

        /** The model writes upper-case word pieces that mark the start of each word. */
        internal fun sentence(pieces: CharSequence): String =
            pieces.toString().replace('\u2581', ' ').trim().lowercase(Locale.ROOT)
                .replaceFirstChar { it.titlecase(Locale.ROOT) }

        private fun floats(size: Int): FloatBuffer =
            ByteBuffer.allocateDirect(size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
    }
}
