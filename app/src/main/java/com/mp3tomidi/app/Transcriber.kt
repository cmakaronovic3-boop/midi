package com.mp3tomidi.app

import kotlin.math.*

/**
 * «Говорящее пианино»: каждые 1/24 с (как сетка нот в эталонном видео) спектр раскладывается по всем 88 клавишам,
 * громкость клавиши повторяет громкость этой частоты. Поэтому слышны и мелодия, и голос.
 */
object Transcriber {
    private const val N = 4096
    private const val LOW = 21       // A0
    private const val HIGH = 108     // C8
    private const val MAX_KEYS = 6  // клавиш одновременно

    private val OVERTONES = intArrayOf(12, 19, 24, 28, 31, 34, 36) // гармоники 2..8 в полутонах

    /** Громкость клавиши без подъёма высоких частот. */
    private fun raw(a: FloatArray, k: Int): Float {
        val f0 = 440.0 * 2.0.pow((LOW + k - 69) / 12.0)
        return (a[k] / (f0 / 1000.0).coerceIn(0.25, 4.0).pow(0.6)).toFloat()
    }

    fun transcribe(x: FloatArray, sr: Int, onProgress: (Int) -> Unit): List<Note> {
        if (x.isEmpty()) return emptyList()
        val hop = (sr / 24.0).roundToInt()
        val nFrames = (x.size + hop - 1) / hop
        val keys = HIGH - LOW + 1
        // низким нотам нужно длинное окно, высоким — короткое, иначе слова смазываются
        val sizes = intArrayOf(N / 2, N / 4, N / 8)
        val wins = sizes.map { n -> DoubleArray(n) { 0.5 - 0.5 * cos(2.0 * PI * it / n) } }
        val res = sizes.map { DoubleArray(it) }
        val ims = sizes.map { DoubleArray(it) }
        val amp = Array(nFrames) { FloatArray(keys) }
        var gmax = 0f
        var lastP = -1

        for (f in 0 until nFrames) {
            val center = f * hop + hop / 2
            for (s in sizes.indices) {
                val n = sizes[s]
                val re = res[s]
                val im = ims[s]
                for (i in 0 until n) {
                    val p = center - n / 2 + i
                    re[i] = if (p >= 0 && p < x.size) x[p] * wins[s][i] else 0.0
                    im[i] = 0.0
                }
                fft(re, im)
            }
            val a = amp[f]
            for (k in 0 until keys) {
                val m = LOW + k
                val s = if (m < 55) 0 else if (m < 79) 1 else 2
                val n = sizes[s]
                val f0 = 440.0 * 2.0.pow((m - 69) / 12.0)
                val from = f0 * 2.0.pow(-1.0 / 24) * n / sr
                val to = f0 * 2.0.pow(1.0 / 24) * n / sr
                var lo = ceil(from).toInt()
                var hi = floor(to).toInt()
                if (hi < lo) { lo = from.roundToInt(); hi = lo }
                var best = 0.0
                for (b in max(1, lo)..min(n / 2 - 1, hi)) {
                    best = max(best, hypot(res[s][b], ims[s][b]))
                }
                // частоты согласных и формант усиливаем, чтобы слова читались отчётливо
                a[k] = (best * 4.0 / n * (f0 / 1000.0).coerceIn(0.25, 4.0).pow(0.6)).toFloat()
                if (a[k] > gmax) gmax = a[k]
            }
            val p = ((f + 1) * 100L / nFrames).toInt()
            if (p != lastP) { lastP = p; onProgress(p) }
        }
        if (gmax < 1e-3f) return emptyList()
        denoise(amp, gmax)
        gmax = amp.maxOf { a -> a.max() }
        if (gmax <= 0f) return emptyList()

        val floor = gmax * 0.14f
        val notes = ArrayList<Note>()
        val startF = IntArray(keys) { -1 }
        val peak = FloatArray(keys)
        val prev = FloatArray(keys)
        val on = BooleanArray(keys)

        fun close(k: Int, end: Int) {
            val vel = (127 * sqrt(min(1f, peak[k] / gmax))).roundToInt().coerceIn(1, 127)
            notes.add(Note(LOW + k, startF[k] * hop.toDouble() / sr, end * hop.toDouble() / sr, vel))
            startF[k] = -1
        }

        for (f in 0 until nFrames) {
            val a = amp[f]
            val peaks = (0 until keys).filter { k ->
                a[k] > floor &&
                    // соседние клавиши — «протечка» спектра, берём только вершину
                    (k == 0 || a[k] >= a[k - 1]) && (k == keys - 1 || a[k] >= a[k + 1])
            }
            on.fill(false)
            var count = 0
            for (k in peaks.sortedByDescending { a[it] }) {
                if (count >= MAX_KEYS) break
                // обертон более сильной нижней ноты отдельной клавишей не играем: синтезатор добавляет его сам
                val overtone = OVERTONES.any { d -> k - d in peaks && raw(a, k - d) >= raw(a, k) * 0.6f }
                if (!overtone) { on[k] = true; count++ }
            }
            for (k in 0 until keys) {
                if (startF[k] >= 0) {
                    // клавиша ударяется заново, если звук стал громче или заметно изменился
                    val again = on[k] && (a[k] > prev[k] * 1.8f || f - startF[k] >= 12)
                    if (!on[k] || again) close(k, f)
                }
                if (on[k] && startF[k] < 0) { startF[k] = f; peak[k] = a[k] }
                prev[k] = a[k]
            }
        }
        for (k in 0 until keys) if (startF[k] >= 0) close(k, nFrames)
        // одиночные тихие «чирики» — это помехи, а не музыка
        val byKey = notes.groupBy { it.midi }
        notes.removeAll { n ->
            n.endSec - n.startSec <= 0.05 && n.velocity < 80 &&
                byKey.getValue(n.midi).none { o ->
                    o !== n && (abs(o.startSec - n.endSec) < 0.05 || abs(n.startSec - o.endSec) < 0.05)
                }
        }
        notes.sortBy { it.startSec }
        return notes
    }

    /** Убирает постоянный шум (шипение, гул) и слабый мусор в каждом кадре. */
    private fun denoise(amp: Array<FloatArray>, gmax: Float) {
        val keys = amp[0].size
        val column = FloatArray(amp.size)
        for (k in 0 until keys) {
            for (f in amp.indices) column[f] = amp[f][k]
            column.sort()
            // уровень шума клавиши — то, что звучит даже в самые тихие моменты
            val noise = min(column[column.size / 10] * 3f, gmax * 0.1f)
            for (f in amp.indices) amp[f][k] = max(0f, amp[f][k] - noise)
        }
        for (a in amp) {
            var top = 0f
            for (v in a) top = max(top, v)
            val gate = max(top * 0.2f, gmax * 0.008f)
            for (k in a.indices) if (a[k] < gate) a[k] = 0f
        }
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang)
            val wi = sin(ang)
            val half = len / 2
            var i = 0
            while (i < n) {
                var cr = 1.0
                var ci = 0.0
                for (k in 0 until half) {
                    val a = i + k
                    val b = a + half
                    val vr = re[b] * cr - im[b] * ci
                    val vi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - vr
                    im[b] = im[a] - vi
                    re[a] += vr
                    im[a] += vi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
