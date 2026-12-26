package io.github.pnthang04.vad.notes

import android.content.res.AssetFileDescriptor
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import io.github.pnthang04.vad.PcmFrameAssembler
import java.io.IOException
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Turns interleaved PCM16 of any rate and channel count into the 16 kHz mono frames of a recording. */
internal class PcmInput(rate: Int, private val channels: Int, emit: (FloatArray) -> Unit) {
    // The converter reads 16 kHz and above. Telephone audio is first raised by a whole factor.
    private val factor = (RATE + rate - 1) / rate
    private val frames = PcmFrameAssembler(rate * factor) { frame, _ -> emit(frame) }
    private var last = 0

    init {
        require(rate > 0 && channels > 0) { "Unsupported audio format" }
    }

    fun accept(pcm: ShortArray) {
        val mono = ShortArray(pcm.size / channels * factor)
        for (i in 0 until pcm.size / channels) {
            var sum = 0
            for (channel in 0 until channels) sum += pcm[i * channels + channel]
            val value = sum / channels
            for (step in 1..factor) mono[i * factor + step - 1] = (last + (value - last) * step / factor).toShort()
            last = value
        }
        frames.accept(mono, mono.size)
    }

    fun finish() = frames.finish()
}

/** Reads the sound of an audio or video file with the decoders of the phone. */
internal object AudioFile {
    private const val WAIT_US = 10_000L

    /**
     * @param emit Receives 512 samples at a time. The array is reused.
     * @param wanted Checked between blocks. Reading stops when it returns false.
     * @throws IOException when the file has no sound that this phone can read.
     */
    fun read(file: AssetFileDescriptor, wanted: () -> Boolean, emit: (FloatArray) -> Unit) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: throw IOException("No audio track")
            extractor.selectTrack(track)
            decode(extractor, extractor.getTrackFormat(track), wanted, emit)
        } catch (error: IllegalArgumentException) {
            throw IOException("Unsupported audio", error)
        } catch (error: IllegalStateException) { // Includes MediaCodec.CodecException.
            throw IOException("Cannot decode audio", error)
        } finally {
            extractor.release()
        }
    }

    private fun decode(extractor: MediaExtractor, format: MediaFormat, wanted: () -> Boolean, emit: (FloatArray) -> Unit) {
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME).orEmpty())
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var input: PcmInput? = null
            var ended = false
            while (wanted()) {
                if (!ended) {
                    val index = codec.dequeueInputBuffer(WAIT_US)
                    if (index >= 0) {
                        val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(index)), 0)
                        ended = size < 0
                        codec.queueInputBuffer(index, 0, maxOf(size, 0), maxOf(extractor.sampleTime, 0),
                            if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        extractor.advance()
                    }
                }
                val index = codec.dequeueOutputBuffer(info, WAIT_US)
                if (index < 0) continue
                if (info.size > 0) {
                    // The format of the decoded audio can differ from the one that the file announces.
                    val output = codec.getOutputFormat(index)
                    val target = input ?: PcmInput(output.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                        output.getInteger(MediaFormat.KEY_CHANNEL_COUNT), emit).also { input = it }
                    val buffer = checkNotNull(codec.getOutputBuffer(index))
                    // Older versions only have these methods on the base class.
                    (buffer as Buffer).limit(info.offset + info.size)
                    (buffer as Buffer).position(info.offset)
                    target.accept(samples(buffer, output))
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            input?.finish()
        } finally {
            codec.release()
        }
    }

    private fun samples(buffer: ByteBuffer, format: MediaFormat): ShortArray {
        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else AudioFormat.ENCODING_PCM_16BIT
        val data = buffer.order(ByteOrder.nativeOrder())
        return when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> data.asShortBuffer().let { pcm -> ShortArray(pcm.remaining()).also { pcm.get(it) } }
            AudioFormat.ENCODING_PCM_FLOAT -> data.asFloatBuffer().let { pcm ->
                ShortArray(pcm.remaining()) { (pcm.get(it) * 32767).toInt().coerceIn(-32768, 32767).toShort() }
            }
            else -> throw IOException("Unsupported sample format $encoding")
        }
    }
}
