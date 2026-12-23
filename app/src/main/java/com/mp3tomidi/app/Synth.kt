package com.mp3tomidi.app

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Рисует пианино по нотам и пишет WAV (моно, 16 бит). */
object Synth {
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
        var peak = 1e-6f
        for (s in buf) peak = max(peak, abs(s))
        val k = 0.95f * 32767f / peak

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
