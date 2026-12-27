package io.github.pnthang04.vad.notes

import ai.onnxruntime.OrtEnvironment
import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.system.Os
import android.util.Log
import io.github.pnthang04.vad.RealtimeVad
import io.github.pnthang04.vad.SileroVad
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Holds what outlives a screen: the recordings, the microphone and the work of writing them down. */
class NotesApp : Application() {
    internal fun interface Screen {
        fun changed()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val main = Executor { handler.post(it) }
    private val background = Executors.newCachedThreadPool()
    private val screens = LinkedHashSet<Screen>()
    private val settings by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }
    internal var service: WorkService? = null

    internal val library by lazy {
        Library(File(filesDir, "recordings"), Executors.newSingleThreadExecutor(), failed = { error ->
            Log.e(TAG, "Cannot store a recording", error)
            main.execute { recorder.storageFailed(error) }
        }).also { it.adopt(File(filesDir, "notes")) }
    }
    internal val recorder: Recorder by lazy {
        Recorder(library, main, { wait, action -> handler.postDelayed(action, wait) },
            SystemClock::elapsedRealtime, ::changed) { listener ->
            val vad = RealtimeVad(this, listener, Recorder.DETECTION)
            object : Microphone {
                override fun start() = vad.start()
                override fun close() = vad.close()
            }
        }
    }
    internal val scribe: Scribe by lazy {
        Scribe(library, Executors.newSingleThreadExecutor { Thread(it, "Scribe") }, main, ::changed,
            { SileroVad.fromAsset(assets, "silero_vad.onnx") }, { openRecognizer(assets) },
            { openEditor(assets) },
        ).also { it.keepAudio = keepAudio }
    }
    internal val player by lazy { Player(this, main, ::changed) }

    internal var keepAudio: Boolean
        get() = settings.getBoolean("keepAudio", true)
        set(value) {
            settings.edit().putBoolean("keepAudio", value).apply()
            scribe.keepAudio = value
        }

    /** A screen is notified from now on. Work that an earlier process left behind continues. */
    internal fun show(screen: Screen) {
        screens += screen
        changed()
    }

    /** The system stops a hidden app soon, unless a service shows that it is still working. */
    internal fun hide(screen: Screen) {
        screens -= screen
        if (screens.isEmpty() && (recorder.active || scribe.busy)) keepRunning()
    }

    internal fun record(): Long? {
        player.stop()
        return recorder.start()?.also { keepRunning() }
    }

    internal fun delete(id: Long) {
        if (player.id == id) player.stop()
        if (recorder.id == id) recorder.stop()
        scribe.forget(id)
        library.delete(id)
        changed()
    }

    /**
     * Adds a recording made from an audio or video file. The permission to read it can end with the
     * screen that received it, so the file is opened at once. [done] receives null when that fails.
     */
    internal fun open(uri: Uri, done: (Long?) -> Unit) = background.execute {
        val file = try {
            contentResolver.openAssetFileDescriptor(uri, "r")
        } catch (error: IOException) {
            null
        } catch (error: SecurityException) {
            null
        }
        val name = file?.let { runCatching { displayName(uri) }.getOrNull() }
        main.execute {
            if (file == null) return@execute done(null)
            val id = library.create(name ?: getString(R.string.opened_file), file = true).id
            scribe.add(id) { sound, wanted ->
                file.use {
                    val encoder = Adpcm.Encoder()
                    AudioFile.read(it, wanted) { frame -> sound.write(encoder.encode(frame)) }
                }
            }
            done(id)
            changed()
        }
    }

    /** Writes a copy of a recording to a place that the user chose. */
    internal fun save(id: Long, format: Format, target: Uri, done: (Boolean) -> Unit) {
        val recording = library[id] ?: return done(false)
        background.execute {
            val saved = runCatching {
                checkNotNull(contentResolver.openOutputStream(target, "wt")).buffered().use { output ->
                    when (format) {
                        Format.TEXT -> output.write(Transcript.text(recording).toByteArray())
                        Format.CAPTIONS -> output.write(Transcript.captions(recording).toByteArray())
                        Format.SOUND -> SoundReader(library.sound(id)).use { Transcript.wav(it, output) }
                    }
                }
            }.onFailure { Log.e(TAG, "Cannot save a copy", it) }
            main.execute { done(saved.isSuccess) }
        }
    }

    internal enum class Format(val extension: String, val type: String) {
        TEXT("txt", "text/plain"), CAPTIONS("srt", "application/x-subrip"), SOUND("wav", "audio/x-wav")
    }

    private fun changed() {
        scribe.live = recorder.id
        scribe.keepReady = recorder.active
        scribe.next()
        service?.refresh()
        screens.toList().forEach { it.changed() }
    }

    private fun keepRunning() {
        val intent = Intent(this, WorkService::class.java)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        } catch (error: IllegalStateException) {
            // The app was already hidden. Everything is on disk, and work continues when it is opened again.
            Log.w(TAG, "Cannot keep running in the background", error)
        }
    }

    private fun displayName(uri: Uri): String? {
        val provided = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        // A plain file has no provider that could tell its name.
        val name = provided ?: uri.lastPathSegment?.takeIf { uri.scheme == ContentResolver.SCHEME_FILE }
        return name?.substringBeforeLast('.')?.trim()?.ifEmpty { null }
    }

    private companion object {
        const val TAG = "VoiceNotes"
    }
}

internal fun openEditor(assets: AssetManager): Editor {
    val vocabulary = assets.open("punctuation/vocabulary.txt").bufferedReader().use { it.readLines() }
    return Editor(Punctuator(environment(), vocabulary, 1, map(assets, "punctuation/punctuation.onnx")))
}

/** Maps the model straight from the APK, where it is stored without compression. */
internal fun openRecognizer(assets: AssetManager): ZipformerRecognizer {
    val tokens = assets.open("recognizer/tokens.txt").bufferedReader().use { it.readText() }
    val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    return ZipformerRecognizer(environment(), ZipformerRecognizer.tokens(tokens), threads) { map(assets, "recognizer/$it") }
}

private fun environment(): OrtEnvironment {
    // Must be set before ONNX Runtime creates its environment. The app has no network permission either.
    Os.setenv("ORT_DISABLE_TELEMETRY", "1", true)
    return OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
}

private fun map(assets: AssetManager, name: String): ByteBuffer = assets.openFd(name).use { asset ->
    FileInputStream(asset.fileDescriptor).use {
        it.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
    }
}
