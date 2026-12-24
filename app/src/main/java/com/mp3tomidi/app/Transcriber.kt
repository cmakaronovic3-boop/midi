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
    private const val MAX_KEYS = 14  // клавиш одновременно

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

        // всё, что не зависит от кадра, считаем один раз
        val stage = IntArray(keys)
        val lows = IntArray(keys)
        val highs = IntArray(keys)
        val boost = DoubleArray(keys)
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
            stage[k] = s
            lows[k] = max(1, lo)
            highs[k] = min(n / 2 - 1, hi)
            // частоты согласных и формант усиливаем, чтобы слова читались отчётливо
            boost[k] = 4.0 / n * (f0 / 1000.0).coerceIn(0.25, 4.0).pow(0.6)
        }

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
                val re = res[stage[k]]
                val im = ims[stage[k]]
                var best = 0.0
                // сравниваем квадраты, корень берём один раз — это быстрее hypot
                for (b in lows[k]..highs[k]) best = max(best, re[b] * re[b] + im[b] * im[b])
                a[k] = (sqrt(best) * boost[k]).toFloat()
                if (a[k] > gmax) gmax = a[k]
            }
            val p = ((f + 1) * 100L / nFrames).toInt()
            if (p != lastP) { lastP = p; onProgress(p) }
        }
        if (gmax < 1e-3f) return emptyList()
        denoise(amp, gmax)
        // паузы и тихое шипение между звуками не превращаем в ноты
        val level = FloatArray(nFrames) { f ->
            var e = 0.0
            val end = min(x.size, (f + 1) * hop)
            for (i in f * hop until end) e += x[i] * x[i]
            sqrt(e / max(1, end - f * hop)).toFloat()
        }
        val loud = level.sortedArray()[(nFrames * 95L / 100).toInt().coerceAtMost(nFrames - 1)]
        for (f in 0 until nFrames) if (level[f] < loud * 0.02f) amp[f].fill(0f)
        gmax = amp.maxOf { a -> a.max() }
        if (gmax <= 0f) return emptyList()

        val floor = gmax * 0.04f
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
            val order = (0 until keys).filter { k ->
                a[k] > floor &&
                    // соседние клавиши — «протечка» спектра, берём только вершину
                    (k == 0 || a[k] >= a[k - 1]) && (k == keys - 1 || a[k] >= a[k + 1])
            }.sortedByDescending { a[it] }.take(MAX_KEYS)
            on.fill(false)
            for (k in order) on[k] = true
            for (k in 0 until keys) {
                if (startF[k] >= 0) {
                    // клавиша ударяется заново, если звук стал громче или заметно изменился
                    val again = on[k] && (a[k] > prev[k] * 1.2f || a[k] < prev[k] * 0.6f || f - startF[k] >= 6)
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
            n.velocity < 38 || n.endSec - n.startSec <= 0.05 && n.velocity < 70 &&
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
            val gate = max(top * 0.08f, gmax * 0.008f)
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
