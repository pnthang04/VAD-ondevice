package com.example.vad.sample

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import com.example.vad.SileroVad
import com.example.vad.VadEvent
import com.example.vad.VadEventDetector
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class ReplayActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var probability: TextView
    private lateinit var elapsed: TextView
    private val cancelled = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null
    @Volatile private var engine: SileroVad? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setPadding(pad, pad, pad, pad) }
        val notice = TextView(this).apply { text = "REPLAY TỪ FILE - KHÔNG PHẢI MIC"; textSize = 24f }
        status = TextView(this).apply { textSize = 32f }
        probability = TextView(this).apply { textSize = 22f }
        elapsed = TextView(this).apply { textSize = 22f }
        root.addView(notice); root.addView(status); root.addView(probability); root.addView(elapsed)
        setContentView(root)
        startReplay()
    }

    private fun startReplay() {
        worker = thread(name = "vad-wav-replay") {
            var vad: SileroVad? = null
            try {
                val file = File(getExternalFilesDir(null), "replay.wav")
                require(file.isFile) { "Không tìm thấy ${file.absolutePath}" }
                val wav = readWav(file)
                vad = SileroVad.fromAsset(assets, "silero_vad.onnx")
                engine = vad
                val detector = VadEventDetector()
                var speaking = false
                val samples = wav.second
                val started = System.nanoTime()
                var offset = 0
                while (offset < samples.size && !cancelled.get()) {
                    val frame = FloatArray(512)
                    val count = minOf(512, samples.size - offset)
                    for (i in 0 until count) frame[i] = samples[offset + i] / 32768f
                    val p = vad.process(frame)
                    when (detector.feed(p)) {
                        VadEvent.SpeechStart -> speaking = true
                        VadEvent.SpeechEnd -> speaking = false
                        null -> Unit
                    }
                    offset += count
                    val time = (offset.toDouble() / 16000.0)
                    runOnUiThread {
                        if (!isDestroyed) {
                            status.text = if (speaking) "ĐANG NÓI" else "IM LẶNG"
                            root.setBackgroundColor(if (speaking) Color.rgb(190, 245, 200) else Color.rgb(235, 235, 235))
                            probability.text = String.format(Locale.US, "Xác suất: %.3f", p)
                            elapsed.text = String.format(Locale.US, "Thời gian đã phát: %.2f s", time)
                        }
                    }
                    val target = started + offset.toLong() * 1_000_000_000L / 16000L
                    val wait = (target - System.nanoTime()) / 1_000_000L
                    if (wait > 0) Thread.sleep(wait)
                }
                if (!cancelled.get()) runOnUiThread { if (!isDestroyed) status.text = "XONG" }
            } catch (e: Exception) {
                runOnUiThread { if (!isDestroyed) status.text = "Lỗi: ${e.message}" }
            } finally {
                vad?.close()
                engine = null
            }
        }
    }

    private fun readWav(file: File): Pair<Int, ShortArray> {
        RandomAccessFile(file, "r").use { input ->
            require(input.length() >= 44) { "WAV không hợp lệ" }
            val header = ByteArray(44); input.readFully(header)
            fun u16(i: Int) = (header[i].toInt() and 255) or ((header[i + 1].toInt() and 255) shl 8)
            fun u32(i: Int) = u16(i).toLong() or (u16(i + 2).toLong() shl 16)
            require(String(header, 0, 4, Charsets.US_ASCII) == "RIFF" && String(header, 8, 4, Charsets.US_ASCII) == "WAVE") { "WAV không hợp lệ" }
            require(String(header, 12, 4, Charsets.US_ASCII) == "fmt " && u16(20) == 1 && u16(22) == 1 && u32(24) == 16000L && u16(34) == 16) { "Cần WAV PCM16 mono 16 kHz" }
            require(String(header, 36, 4, Charsets.US_ASCII) == "data") { "WAV cần data chunk chuẩn" }
            val bytes = minOf(u32(40), input.length() - 44).toInt()
            require(bytes >= 0 && bytes % 2 == 0) { "Dữ liệu WAV không hợp lệ" }
            val raw = ByteArray(bytes); input.readFully(raw)
            val data = ShortArray(bytes / 2)
            for (i in data.indices) data[i] = (((raw[i * 2 + 1].toInt() and 255) shl 8) or (raw[i * 2].toInt() and 255)).toShort()
            return 16000 to data
        }
    }

    override fun onDestroy() {
        cancelled.set(true)
        worker?.interrupt()
        engine?.close()
        super.onDestroy()
    }
}
