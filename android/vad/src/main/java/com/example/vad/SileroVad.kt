package com.example.vad

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** One instance per audio stream. Not thread-safe. */
class SileroVad private constructor(private val env: OrtEnvironment, private val session: OrtSession) : AutoCloseable {
    private var state = FloatArray(256)
    private var context = FloatArray(64)

    constructor(modelPath: String) : this(OrtEnvironment.getEnvironment(), modelPath)
    private constructor(env: OrtEnvironment, path: String) : this(env, OrtSession.SessionOptions().use { env.createSession(path, it) })

    fun process(frame: FloatArray): Float {
        validateFrame(frame)
        val input = context + frame
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 576)).use { audio ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(state), longArrayOf(2, 1, 128)).use { memory ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(16000)), longArrayOf()).use { rate ->
                    session.run(mapOf("input" to audio, "state" to memory, "sr" to rate)).use { result ->
                        val probability = (result[0].value as Array<FloatArray>)[0][0]
                        val next = result[1].value as Array<Array<FloatArray>>
                        val nextState = next.flatMap { layer -> layer.flatMap { it.asIterable() } }.toFloatArray()
                        check(probability.isFinite() && probability in 0f..1f && nextState.size == 256)
                        state = nextState
                        context = frame.copyOfRange(448, 512)
                        return probability
                    }
                }
            }
        }
    }
    fun reset() { state.fill(0f); context.fill(0f) }
    override fun close() { session.close() }

    companion object {
        fun fromAsset(assets: AssetManager, name: String): SileroVad {
            val bytes = assets.open(name).use { it.readBytes() }
            val env = OrtEnvironment.getEnvironment()
            val session = OrtSession.SessionOptions().use { env.createSession(bytes, it) }
            return SileroVad(env, session)
        }
        internal fun validateFrame(frame: FloatArray) {
            require(frame.size == 512) { "Expected 512 samples" }
            require(frame.all { it.isFinite() && it in -1f..1f }) { "Samples must be finite and in [-1, 1]" }
        }
    }
}
