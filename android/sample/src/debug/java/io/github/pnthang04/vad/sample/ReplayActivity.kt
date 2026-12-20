package io.github.pnthang04.vad.sample

import android.os.Bundle
import io.github.pnthang04.vad.SileroVad
import io.github.pnthang04.vad.VadEventDetector
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

class ReplayActivity : VadActivity() {
    override val replay = true
    private var autoStart = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoStart = savedInstanceState == null
    }

    override fun onStart() {
        super.onStart()
        if (autoStart) {
            autoStart = false
            startStream()
        }
    }

    override fun openStream(stream: Stream, sensitivity: Sensitivity): () -> Unit {
        val worker = Thread({ play(stream, sensitivity) }, "vad-wav-replay")
        worker.start()
        return worker::interrupt
    }

    private fun play(stream: Stream, sensitivity: Sensitivity) {
        var error: Int? = null
        try {
            val folder = getExternalFilesDir(null) ?: throw IOException("Replay storage unavailable")
            RandomAccessFile(File(folder, "replay.wav"), "r").use { input ->
                var remaining = seekToPcm(input)
                if (Thread.currentThread().isInterrupted) return
                error = R.string.error_model
                SileroVad.fromAsset(assets, "silero_vad.onnx").use { model ->
                    error = R.string.error_stream
                    val detector = VadEventDetector(
                        sensitivity.start, sensitivity.end, sensitivity.speechFrames, sensitivity.silenceFrames,
                    )
                    val bytes = ByteArray(FRAME_SAMPLES * 2)
                    val frame = FloatArray(FRAME_SAMPLES)
                    val started = System.nanoTime()
                    var played = 0L
                    while (remaining > 0 && !Thread.currentThread().isInterrupted) {
                        val size = minOf(bytes.size.toLong(), remaining).toInt()
                        input.readFully(bytes, 0, size)
                        val samples = size / 2
                        for (i in 0 until samples) {
                            val sample = (bytes[2 * i].toInt() and 255) or (bytes[2 * i + 1].toInt() shl 8)
                            frame[i] = sample / 32768f
                        }
                        frame.fill(0f, fromIndex = samples)
                        remaining -= size
                        played += samples
                        val target = started + played * 1_000_000_000L / SAMPLE_RATE
                        val wait = target - System.nanoTime()
                        if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait)
                        if (Thread.currentThread().isInterrupted) break
                        val start = System.nanoTime()
                        val probability = model.process(frame)
                        val event = detector.feed(probability)
                        stream.frame(probability, event, System.nanoTime() - start, samples)
                    }
                }
                error = null
            }
        } catch (_: InterruptedException) {
            error = null
        } catch (_: Exception) {
            error = error ?: R.string.error_replay
        } catch (_: LinkageError) {
            error = error ?: R.string.error_model
        } finally {
            completeStream(stream, error)
        }
    }

    private fun seekToPcm(input: RandomAccessFile): Long {
        require(input.readInt() == 0x52494646) // RIFF
        val limit = input.readU32() + 8
        require(limit in 12..input.length())
        require(input.readInt() == 0x57415645) // WAVE
        var hasFormat = false
        while (input.filePointer + 8 <= limit) {
            val id = input.readInt()
            val size = input.readU32()
            val start = input.filePointer
            val next = start + size + (size and 1)
            require(next <= limit)
            when (id) {
                0x666d7420 -> { // fmt
                    require(size >= 16)
                    require(input.readU16() == 1 && input.readU16() == 1)
                    require(input.readU32() == SAMPLE_RATE.toLong())
                    require(input.readU32() == SAMPLE_RATE * 2L)
                    require(input.readU16() == 2 && input.readU16() == 16)
                    hasFormat = true
                }
                0x64617461 -> { // data
                    require(hasFormat && size > 0 && size % 2 == 0L)
                    return size
                }
            }
            input.seek(next)
        }
        throw IOException("WAV has no PCM data")
    }

    private fun RandomAccessFile.readU16() = readUnsignedByte() or (readUnsignedByte() shl 8)
    private fun RandomAccessFile.readU32() = readU16().toLong() or (readU16().toLong() shl 16)
}
