package io.github.pnthang04.vad

import java.io.File
import org.junit.Test

class VectorTest {
    @Test fun optimizedModelMatchesReferenceAndResets() {
        verify("models/optimized/silero_vad_16k.onnx")
    }

    @Test fun originalModelMatchesReferenceAndResets() {
        verify("models/silero_vad.onnx")
    }

    private fun verify(modelPath: String) {
        val root = File(checkNotNull(System.getProperty("vad.repoRoot")))
        val directory = File(root, "testvectors")
        val names = directory.listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty()
        SileroVad(File(root, modelPath).absolutePath).use { model ->
            VectorAssertions.verify(model, names) { File(directory, it).readBytes() }
        }
    }
}
