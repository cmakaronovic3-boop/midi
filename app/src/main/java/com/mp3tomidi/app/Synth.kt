package com.mp3tomidi.app

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.*

/** Рисует пианино по нотам и пишет WAV (моно, 16 бит). */
object Synth {
    // Тембр подобран по звуку эталонного видео (запись экрана 2026-12-23, 19 с):
    // амплитуды 16 гармоник для пяти регистров. Это приближение, не сэмплы того пианино.
    private val REGISTER_TOP = intArrayOf(48, 60, 72, 84)
    private val REGISTER_GAIN = doubleArrayOf(1.36, 1.34, 1.0, 0.68, 0.38)
    private val TIMBRE = arrayOf(
        doubleArrayOf(0.251, 0.486, 0.257, 0.238, 0.219, 0.323, 0.182, 0.092, 0.170, 0.289, 0.314, 0.037, 0.280, 0.279, 0.125, 0.0),
        doubleArrayOf(0.656, 0.679, 0.152, 0.114, 0.103, 0.023, 0.177, 0.020, 0.099, 0.089, 0.076, 0.005, 0.058, 0.039, 0.039, 0.007),
        doubleArrayOf(0.622, 0.716, 0.216, 0.119, 0.130, 0.073, 0.122, 0.010, 0.042, 0.030, 0.022, 0.005, 0.011, 0.006, 0.002, 0.0),
        doubleArrayOf(0.965, 0.233, 0.117, 0.033, 0.020, 0.008, 0.005, 0.0, 0.003, 0.001, 0.001, 0.0, 0.001),
        doubleArrayOf(0.998, 0.055, 0.006, 0.0, 0.0, 0.0, 0.001)
    )
    private const val ATTACK_SEC = 0.006
    private const val RELEASE_TAU_SEC = 0.25 // затухание после отпускания клавиши
    private const val TAIL_SEC = 1.3
    private const val SILENCE = 1e-3 // тише этого хвост ноты не слышно, не считаем

    /** Добавляет кусок клавиши в общий буфер: потоки не мешают друг другу. */
    private fun mix(out: FloatArray, block: FloatArray, base: Int) {
        synchronized(out) {
            for (k in 0 until min(block.size, out.size - base)) out[base + k] += block[k]
        }
        block.fill(0f)
    }

    /** Все удары одной клавиши: огибающие складываются, гармоники идут с общей фазой. */
    private fun renderKey(midi: Int, notes: List<Note>, sr: Int, buf: FloatArray) {
        var reg = 0
        while (reg < REGISTER_TOP.size && midi >= REGISTER_TOP[reg]) reg++
        val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
        val table = TIMBRE[reg]
        val hs = table.indices.filter { table[it] >= 0.01 && f0 * (it + 1) < sr / 2 }.toIntArray()
        val n = hs.size
        if (n == 0) return
        val w = DoubleArray(n) { 2 * PI * f0 * (hs[it] + 1) / sr }
        val c = DoubleArray(n) { 2 * cos(w[it]) }
        val gain = DoubleArray(n) { table[hs[it]] * REGISTER_GAIN[reg] }
        val y1 = DoubleArray(n)
        val y2 = DoubleArray(n)
        val attack = max(1, (sr * ATTACK_SEC).toInt())
        val fall = exp(-1.0 / (RELEASE_TAU_SEC * sr))
        var next = 0
        var held = -1 // номер звучащей ноты
        var from = 0
        var to = 0
        var v = 0.0
        var tail = 0.0
        var i = 0
        var running = false
        val block = FloatArray(4096)
        var base = 0
        while (i < buf.size) {
            if (held >= 0 && i >= to) {
                tail += v * min(1.0, (to - from).toDouble() / attack)
                held = -1
            }
            if (held < 0 && next < notes.size && i >= (notes[next].startSec * sr).toInt()) {
                val note = notes[next]
                held = next++
                from = i
                to = max(i + 1, (note.endSec * sr).toInt())
                v = (note.velocity / 127.0).pow(2)
            }
            if (held < 0 && tail < SILENCE) {
                tail = 0.0
                running = false
                if (next >= notes.size) break
                i = max(i + 1, (notes[next].startSec * sr).toInt())
                continue
            }
            if (!running) {
                for (j in 0 until n) {
                    val phase = 0.7 * hs[j] * hs[j]
                    y1[j] = sin(w[j] * (i - 1) + phase)
                    y2[j] = sin(w[j] * (i - 2) + phase)
                }
                running = true
            }
            var env = tail
            if (held >= 0) env += v * min(1.0, (i - from).toDouble() / attack)
            var sum = 0.0
            for (j in 0 until n) {
                val y = c[j] * y1[j] - y2[j]
                y2[j] = y1[j]
                y1[j] = y
                sum += y * gain[j]
            }
            if (i - base >= block.size) { mix(buf, block, base); base = i }
            block[i - base] += (sum * env).toFloat()
            tail *= fall
            i++
        }
        mix(buf, block, base)
    }

    /** Только громкость: общее усиление и мягкий лимитер пиков. Тембр не меняется. */
    private fun loudness(buf: FloatArray, sr: Int) {
        val block = max(1, sr / 200) // 5 мс
        val count = (buf.size + block - 1) / block
        val peak = FloatArray(count)
        val rms = FloatArray(count)
        for (b in 0 until count) {
            val start = b * block
            val end = min(buf.size, start + block)
            var e = 0.0
            for (i in start until end) {
                peak[b] = max(peak[b], abs(buf[i]))
                e += buf[i] * buf[i]
            }
            rms[b] = sqrt(e / (end - start)).toFloat()
        }
        rms.sort()
        val loud = rms[(count * 95L / 100).toInt().coerceAtMost(count - 1)]
        if (loud <= 0f) return
        val base = 0.3f / loud
        val safe = FloatArray(count) { if (peak[it] > 0f) min(base, 0.97f / peak[it]) else base }
        // усиление на границах блоков не выше безопасного для обоих соседей
        val g = FloatArray(count + 1) { min(safe[max(0, it - 1)], safe[min(count - 1, it)]) }
        val up = 1.03f
        for (b in 1..count) g[b] = min(g[b], g[b - 1] * up)
        for (b in count - 1 downTo 0) g[b] = min(g[b], g[b + 1] * 1.15f)
        for (i in buf.indices) {
            val b = i / block
            val t = (i % block).toFloat() / block
            buf[i] *= g[b] + (g[b + 1] - g[b]) * t
        }
    }

    fun writeWav(notes: List<Note>, sr: Int, out: OutputStream, onProgress: (Int) -> Unit) {
        val end = notes.maxOfOrNull { it.endSec } ?: 0.0
        val buf = FloatArray(((end + TAIL_SEC) * sr).toInt())
        val keys = notes.groupBy { it.midi }
        // клавиши считаем параллельно, пару ядер оставляем экрану
        val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val jobs = keys.map { (midi, list) ->
                pool.submit(Callable { renderKey(midi, list.sortedBy { it.startSec }, sr, buf) })
            }
            jobs.forEachIndexed { i, job ->
                job.get()
                onProgress((i + 1) * 100 / jobs.size)
            }
        } finally {
            pool.shutdownNow()
        }
        loudness(buf, sr)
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
