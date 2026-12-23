package com.mp3tomidi.app

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Рисует пианино по нотам и пишет WAV (моно, 16 бит). */
object Synth {
    /** Делает запись громкой: тихие места подтягивает, пики мягко ограничивает без треска. */
    private fun boost(buf: FloatArray, sr: Int) {
        val block = sr / 50 // 20 мс
        val rms = FloatArray(buf.size / block + 1)
        for (b in rms.indices) {
            var e = 0.0
            val from = b * block
            val to = min(buf.size, from + block)
            for (i in from until to) e += buf[i] * buf[i]
            rms[b] = sqrt(e / max(1, to - from)).toFloat()
        }
        var top = 1e-6f
        for (r in rms) top = max(top, r)
        var gain = 0.45f / top
        val gains = FloatArray(rms.size + 1)
        for (b in rms.indices) {
            // тишину усиливаем не больше чем в 6 раз сильнее самого громкого места, чтобы не поднять шум
            val want = 0.45f / max(rms[b], top / 6f)
            gain += (want - gain) * (if (want < gain) 0.6f else 0.08f)
            gains[b] = gain
        }
        gains[rms.size] = gain
        for (i in buf.indices) {
            val b = i / block
            val t = (i % block).toFloat() / block
            val g = gains[b] + (gains[b + 1] - gains[b]) * t
            buf[i] = tanh(buf[i] * g * 1.3f) * 0.98f
        }
    }

    fun writeWav(notes: List<Note>, sr: Int, out: OutputStream, onProgress: (Int) -> Unit) {
        val end = notes.maxOfOrNull { it.endSec } ?: 0.0
        val buf = FloatArray(((end + 0.3) * sr).toInt())
        // одинаковые нарастание и спад: повторные удары переходят друг в друга без треска
        val attack = (sr * 0.012).toInt()
        val release = attack
        var lastP = -1
        for ((idx, note) in notes.withIndex()) {
            val f0 = 440.0 * 2.0.pow((note.midi - 69) / 12.0)
            val v = (note.velocity / 127.0).pow(2)
            val from = (note.startSec * sr).toInt()
            val hold = ((note.endSec - note.startSec) * sr).toInt()
            val len = min(hold + release, buf.size - from)
            // тихие обертоны дают тембр пианино и почти не портят «слова»
            for ((h, gain) in doubleArrayOf(1.0, 0.12, 0.04).withIndex()) {
                val fr = f0 * (h + 1)
                if (fr >= sr / 2) break
                val w = 2 * PI * fr / sr
                val c = 2 * cos(w)
                // фаза привязана ко времени, поэтому повторные удары не щёлкают
                var y1 = sin(w * (from - 1))
                var y2 = sin(w * (from - 2))
                var env = v * gain
                val decay = exp(-(2.0 + h * 2.0) / sr)
                for (i in 0 until len) {
                    val y = c * y1 - y2
                    y2 = y1
                    y1 = y
                    var g = env
                    if (i < attack) g *= i.toDouble() / attack
                    if (i > hold) g *= 1.0 - (i - hold).toDouble() / release
                    buf[from + i] += (y * g).toFloat()
                    env *= decay
                }
            }
            val p = ((idx + 1) * 100L / notes.size).toInt()
            if (p != lastP) { lastP = p; onProgress(p) }
        }
        boost(buf, sr)
        val k = 32767f

        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        head.put("RIFF".toByteArray()).putInt(36 + buf.size * 2).put("WAVEfmt ".toByteArray())
        head.putInt(16).putShort(1).putShort(1).putInt(sr).putInt(sr * 2).putShort(2).putShort(16)
        head.put("data".toByteArray()).putInt(buf.size * 2)
        out.write(head.array())
        val chunk = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN)
        for (s in buf) {
            chunk.putShort((s * k).toInt().toShort())
            if (!chunk.hasRemaining()) { out.write(chunk.array()); chunk.clear() }
        }
        out.write(chunk.array(), 0, chunk.position())
    }
}
