package io.github.pnthang04.vad.notes

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor

/** Plays stored audio from any sentence on. Used on the [main] thread. */
internal class Player(context: Context, private val main: Executor, private val changed: () -> Unit) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val focusListener = AudioManager.OnAudioFocusChangeListener { if (it < 0) stop() }
    private var focus: AudioFocusRequest? = null
    private var run: Run? = null

    /** The recording being played, or null. */
    val id: Long? get() = run?.recording

    /** The sample that is audible now. */
    val position: Long get() = run?.position ?: 0

    fun play(id: Long, sound: File, from: Long) {
        stop()
        if (!requestFocus()) return
        run = Run(id, sound, from).also { it.start() }
        changed()
    }

    fun stop() {
        val playing = run ?: return
        run = null
        playing.wanted = false
        abandonFocus()
        changed()
    }

    @Suppress("DEPRECATION") // The replacement needs API 26.
    private fun requestFocus(): Boolean = AudioManager.AUDIOFOCUS_REQUEST_GRANTED == if (Build.VERSION.SDK_INT >= 26) {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(ATTRIBUTES)
            .setOnAudioFocusChangeListener(focusListener).build()
        focus = request
        manager.requestAudioFocus(request)
    } else manager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)

    @Suppress("DEPRECATION")
    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= 26) focus?.let(manager::abandonAudioFocusRequest) else manager.abandonAudioFocus(focusListener)
        focus = null
    }

    private inner class Run(val recording: Long, private val sound: File, private val from: Long) : Thread("Player") {
        @Volatile var wanted = true
        @Volatile var position = from
            private set

        override fun run() {
            try {
                SoundReader(sound).use { play(it) }
            } catch (error: IOException) {
                Log.e("VoiceNotes", "Cannot read the audio", error)
            } catch (error: IllegalStateException) {
                Log.e("VoiceNotes", "Cannot play the audio", error)
            }
            main.execute { if (this@Player.run === this) stop() }
        }

        private fun play(reader: SoundReader) {
            val format = AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            val smallest = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack(ATTRIBUTES, format, maxOf(smallest, RATE / 2), AudioTrack.MODE_STREAM,
                AudioManager.AUDIO_SESSION_ID_GENERATE)
            try {
                track.play()
                var at = from
                while (wanted) {
                    val pcm = reader.pcm(at, RATE / 10)
                    if (pcm.isEmpty()) break
                    if (track.write(pcm, 0, pcm.size) < pcm.size) break
                    at += pcm.size
                    position = from + track.playbackHeadPosition
                }
                // Lets the last quarter of a second, which is still in the buffer, be heard.
                while (wanted && track.playbackHeadPosition < at - from) {
                    val before = track.playbackHeadPosition
                    sleep(60)
                    position = from + track.playbackHeadPosition
                    if (track.playbackHeadPosition == before) break
                }
                track.stop()
            } finally {
                track.release()
            }
        }
    }

    private companion object {
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}
