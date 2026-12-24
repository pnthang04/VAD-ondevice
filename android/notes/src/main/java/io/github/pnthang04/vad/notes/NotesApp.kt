package io.github.pnthang04.vad.notes

import ai.onnxruntime.OrtEnvironment
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.AssetManager
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.util.Log
import io.github.pnthang04.vad.RealtimeVad
import io.github.pnthang04.vad.VadConfig
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Holds what outlives a screen: the notes, the recognizer and a running dictation. */
class NotesApp : Application() {
    private val main = Handler(Looper.getMainLooper()).let { handler -> Executor { handler.post(it) } }

    internal val book by lazy {
        NoteBook(File(filesDir, "notes"), Executors.newSingleThreadExecutor()) { Log.e(TAG, "Cannot save a note", it) }
    }
    private val transcriber by lazy { Transcriber({ openRecognizer(assets) }, main) }
    internal val dictation by lazy {
        Dictation(book, transcriber, main) { listener ->
            val vad = RealtimeVad(this, listener, VadConfig.SENSITIVE)
            object : Microphone {
                override fun start() = vad.start()
                override fun close() = vad.close()
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The recognizer is by far the largest allocation, and it reloads quickly.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) dictation.releaseWhenIdle()
    }

    private companion object {
        const val TAG = "VoiceNotes"
    }
}

/** Maps the model straight from the APK, where it is stored without compression. */
internal fun openRecognizer(assets: AssetManager): ZipformerRecognizer {
    // Must be set before ONNX Runtime creates its environment. The app has no network permission either.
    Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
    val environment = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
    val tokens = assets.open("recognizer/tokens.txt").bufferedReader().use { it.readText() }
    val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    return ZipformerRecognizer(environment, ZipformerRecognizer.tokens(tokens), threads) { map(assets, "recognizer/$it") }
}

private fun map(assets: AssetManager, name: String): ByteBuffer = assets.openFd(name).use { asset ->
    FileInputStream(asset.fileDescriptor).use {
        it.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
    }
}
