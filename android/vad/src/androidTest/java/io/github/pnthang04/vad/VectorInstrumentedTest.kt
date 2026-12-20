package io.github.pnthang04.vad

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VectorInstrumentedTest {
    @Test fun packagedModelMatchesReferenceAndResets() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        // Pin the optimized FP32 artifact so a fallback to the upstream graph cannot pass parity.
        val digest = assets.open("silero_vad.onnx").use { input ->
            MessageDigest.getInstance("SHA-256").digest(input.readBytes())
        }.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("Unexpected packaged model", "4e3a3358bba74ff7cd2c9a34ad22104ffd74638d2e2d6802b5d8f38f3d88e39c", digest)

        val names = assets.list("testvectors").orEmpty().toList()
        SileroVad.fromAsset(assets, "silero_vad.onnx").use { model ->
            VectorAssertions.verify(model, names) { name ->
                assets.open("testvectors/$name").use { it.readBytes() }
            }
        }
    }
}
