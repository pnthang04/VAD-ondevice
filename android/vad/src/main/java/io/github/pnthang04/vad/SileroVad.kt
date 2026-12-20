package io.github.pnthang04.vad

import ai.onnxruntime.NodeInfo
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.res.AssetManager
import android.system.Os
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Failure while loading the model or running inference. */
public class VadInferenceException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Stateful Silero VAD for one mono 16 kHz stream. Calls are serialized internally.
 * The caller must submit frames in chronological order and not mutate them during [process].
 * Use [reset] at stream boundaries and [close] when finished.
 * On Android the SDK disables ONNX Runtime telemetry for the process before its
 * first model session. Hosts sharing ORT must keep telemetry disabled.
 */
public class SileroVad private constructor(private val model: ModelSession) : AutoCloseable {
    private val session = model.session
    private val audio: FloatBuffer
    private val state: FloatBuffer
    private val nextState: FloatBuffer
    private val probability: FloatBuffer
    private val tensors = mutableListOf<OnnxTensor>()
    private val inputs: Map<String, OnnxTensor>
    private val outputs: Map<String, OnnxTensor>
    private var closed = false

    init {
        try {
            audio = floatBuffer(576)
            state = floatBuffer(256)
            nextState = floatBuffer(256)
            probability = floatBuffer(1)
            val env = model.env
            val inputNames = session.inputNames
            require(inputNames == setOf("input", "state") || inputNames == setOf("input", "state", "sr")) {
                "Unsupported Silero model inputs: $inputNames"
            }
            require(session.outputNames.containsAll(setOf("output", "stateN"))) {
                "Unsupported Silero model outputs: ${session.outputNames}"
            }
            val inputInfo = session.inputInfo
            val outputInfo = session.outputInfo
            checkTensor(inputInfo.getValue("input"), OnnxJavaType.FLOAT, 1, 576)
            checkTensor(inputInfo.getValue("state"), OnnxJavaType.FLOAT, 2, 1, 128)
            if ("sr" in inputNames) checkTensor(inputInfo.getValue("sr"), OnnxJavaType.INT64)
            checkTensor(outputInfo.getValue("output"), OnnxJavaType.FLOAT, 1, 1)
            checkTensor(outputInfo.getValue("stateN"), OnnxJavaType.FLOAT, 2, 1, 128)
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
            try {
                close()
            } catch (cleanup: Throwable) {
                failure.addSuppressed(cleanup)
            }
            throw VadInferenceException("Cannot initialize Silero model", failure)
        }
    }

    /**
     * Loads a compatible ONNX model from a local file.
     * @throws VadInferenceException if the file cannot be loaded or the model is incompatible.
     */
    public constructor(modelPath: String) : this(openSession { env, options ->
        env.createSession(modelPath, options)
    })

    /**
     * Processes exactly 512 finite samples in -1..1 and returns speech probability.
     * @throws IllegalArgumentException if the frame is invalid.
     * @throws IllegalStateException if closed.
     * @throws VadInferenceException if inference fails. Recurrent state and context
     * are advanced only after a successful inference.
     */
    @Synchronized
    public fun process(frame: FloatArray): Float {
        check(!closed)
        validateFrame(frame)
        for (i in frame.indices) {
            audio.put(64 + i, frame[i])
        }

        // Pinned outputs write directly into reusable buffers.
        try {
            val p = session.run(inputs, outputs).use {
                val value = probability.get(0)
                check(value.isFinite() && value >= 0f && value <= 1f) { "Model returned invalid probability" }
                check((0 until 256).all { nextState.get(it).isFinite() }) { "Model returned invalid state" }
                value
            }
            // Commit recurrent state only after inference and Result cleanup succeed.
            for (i in 0 until 256) state.put(i, nextState.get(i))
            for (i in 0 until 64) audio.put(i, frame[448 + i])
            return p
        } catch (failure: VadInferenceException) {
            throw failure
        } catch (failure: Exception) {
            throw VadInferenceException("Silero inference failed", failure)
        } catch (failure: LinkageError) {
            throw VadInferenceException("ONNX Runtime linkage failed", failure)
        }
    }

    /** Clears recurrent state and context. Throws IllegalStateException after close. */
    @Synchronized
    public fun reset(): Unit {
        check(!closed)
        for (i in 0 until 256) state.put(i, 0f)
        for (i in 0 until 64) audio.put(i, 0f)
    }

    /** Releases native resources. Safe to call repeatedly or concurrently with processing. */
    @Synchronized
    public override fun close(): Unit {
        if (closed) return
        closed = true
        var failure: Throwable? = null
        fun release(resource: AutoCloseable) {
            try {
                resource.close()
            } catch (error: Throwable) {
                val first = failure
                if (first == null) failure = error else first.addSuppressed(error)
            }
        }
        for (tensor in tensors.asReversed()) release(tensor)
        release(session)
        release(model.options)
        failure?.let { throw VadInferenceException("Cannot release Silero resources", it) }
    }

    private fun checkTensor(node: NodeInfo, type: OnnxJavaType, vararg expected: Long) {
        val info = node.info as? TensorInfo
            ?: throw IllegalArgumentException("Expected tensor: ${node.name}")
        val shape = info.shape
        require(info.type == type && shape.size == expected.size &&
            shape.indices.all { shape[it] < 0 || shape[it] == expected[it] }) {
            "Incompatible tensor ${node.name}: $info"
        }
    }

    private class ModelSession(
        val env: OrtEnvironment,
        val options: OrtSession.SessionOptions,
        val session: OrtSession,
    )

    public companion object {
        private val environment: OrtEnvironment by lazy {
            // Set the native environment before ORT can initialize its telemetry
            // backend. JVM tests use the desktop runtime and set this in CI.
            if (System.getProperty("java.vendor") == "The Android Project") {
                Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
            }
            OrtEnvironment.getEnvironment()
        }

        private fun floatBuffer(size: Int): FloatBuffer =
            ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        private fun openSession(
            create: (OrtEnvironment, OrtSession.SessionOptions) -> OrtSession,
        ): ModelSession {
            val env = try {
                // ORT shares its environment across the process. Disable telemetry
                // before creating a session, including in hosts with Internet permission.
                environment.also { it.setTelemetry(false) }
            } catch (failure: Throwable) {
                throw VadInferenceException("Cannot initialize ONNX Runtime", failure)
            }
            val options = try {
                OrtSession.SessionOptions()
            } catch (failure: Throwable) {
                throw VadInferenceException("Cannot initialize session options", failure)
            }
            try {
                options.setIntraOpNumThreads(1)
                options.setInterOpNumThreads(1)
                options.addConfigEntry("session.intra_op.allow_spinning", "0")
                return ModelSession(env, options, create(env, options))
            } catch (failure: Throwable) {
                try {
                    options.close()
                } catch (cleanup: Throwable) {
                    failure.addSuppressed(cleanup)
                }
                throw VadInferenceException("Cannot load Silero model", failure)
            }
        }

        /** Loads a compatible model asset. Throws [VadInferenceException] on failure. */
        public fun fromAsset(assets: AssetManager, name: String): SileroVad {
            val bytes = try {
                assets.open(name).use { it.readBytes() }
            } catch (failure: Exception) {
                throw VadInferenceException("Cannot read Silero model asset", failure)
            }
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
