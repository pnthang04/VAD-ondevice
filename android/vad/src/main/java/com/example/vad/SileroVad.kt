package com.example.vad

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** One instance per audio stream. Calls must be serialized by the caller. */
class SileroVad private constructor(private val model: ModelSession) : AutoCloseable {
    private val session = model.session
    private val audio = floatBuffer(576)
    private val state = floatBuffer(256)
    private val nextState = floatBuffer(256)
    private val probability = floatBuffer(1)
    private val tensors = mutableListOf<OnnxTensor>()
    private val inputs: Map<String, OnnxTensor>
    private val outputs: Map<String, OnnxTensor>
    private var closed = false

    init {
        try {
            val env = model.env
            val inputNames = session.inputNames
            require(inputNames == setOf("input", "state") || inputNames == setOf("input", "state", "sr")) {
                "Unsupported Silero model inputs: $inputNames"
            }
            val modelInputs = mutableMapOf(
                "input" to OnnxTensor.createTensor(env, audio, longArrayOf(1, 576)).also { tensors.add(it) },
                "state" to OnnxTensor.createTensor(env, state, longArrayOf(2, 1, 128)).also { tensors.add(it) },
            )
            // The bundled 16 kHz graph has no sample-rate input. Keep support for the upstream graph.
            if ("sr" in inputNames) {
                val rate = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asLongBuffer()
                rate.put(0, 16000L)
                modelInputs["sr"] = OnnxTensor.createTensor(env, rate, longArrayOf()).also { tensors.add(it) }
            }
            inputs = modelInputs
            outputs = mapOf(
                "output" to OnnxTensor.createTensor(env, probability, longArrayOf(1, 1)).also { tensors.add(it) },
                "stateN" to OnnxTensor.createTensor(env, nextState, longArrayOf(2, 1, 128)).also { tensors.add(it) },
            )
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    constructor(modelPath: String) : this(openSession { env, options ->
        env.createSession(modelPath, options)
    })

    fun process(frame: FloatArray): Float {
        check(!closed)
        validateFrame(frame)
        for (i in frame.indices) {
            audio.put(64 + i, frame[i])
        }

        // Pinned outputs write directly into reusable buffers.
        session.run(inputs, outputs).use {
            val p = probability.get(0)
            check(p.isFinite() && p >= 0f && p <= 1f)
            check((0 until 256).all { nextState.get(it).isFinite() }) { "Invalid model state" }
            for (i in 0 until 256) {
                state.put(i, nextState.get(i))
            }
            for (i in 0 until 64) {
                audio.put(i, frame[448 + i])
            }
            return p
        }
    }

    fun reset() {
        check(!closed)
        for (i in 0 until 256) state.put(i, 0f)
        for (i in 0 until 64) audio.put(i, 0f)
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            for (tensor in tensors.asReversed()) tensor.close()
        } finally {
            try {
                session.close()
            } finally {
                model.options.close()
            }
        }
    }

    private class ModelSession(
        val env: OrtEnvironment,
        val options: OrtSession.SessionOptions,
        val session: OrtSession,
    )

    companion object {
        private fun floatBuffer(size: Int): FloatBuffer =
            ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        private fun openSession(
            create: (OrtEnvironment, OrtSession.SessionOptions) -> OrtSession,
        ): ModelSession {
            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions()
            try {
                options.setIntraOpNumThreads(1)
                options.setInterOpNumThreads(1)
                options.addConfigEntry("session.intra_op.allow_spinning", "0")
                return ModelSession(env, options, create(env, options))
            } catch (failure: Throwable) {
                options.close()
                throw failure
            }
        }

        fun fromAsset(assets: AssetManager, name: String): SileroVad {
            val bytes = assets.open(name).use { it.readBytes() }
            return SileroVad(openSession { env, options -> env.createSession(bytes, options) })
        }

        internal fun validateFrame(frame: FloatArray) {
            require(frame.size == 512) { "Expected 512 samples" }
            require(frame.all { it.isFinite() && it >= -1f && it <= 1f }) {
                "Samples must be finite and in [-1, 1]"
            }
        }
    }
}
