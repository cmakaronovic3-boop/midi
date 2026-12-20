package com.mp3tomidi.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Транскрипция аудио в ноты: FFT + суммирование гармоник, до 3 голосов в кадре.
 */
object Transcriber {
    private const val N = 4096
    private const val HOP = 1024
    private const val LOW = 40   // E2
    private const val HIGH = 88  // E6
    private const val MAX_VOICES = 3
    private val HW = doubleArrayOf(1.0, 0.8, 0.6, 0.5, 0.4)

    fun transcribe(x: FloatArray, sr: Int, onProgress: (Int) -> Unit): List<Note> {
        if (x.size < N) return emptyList()
        val nFrames = (x.size - N) / HOP + 1
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2.0 * PI * it / (N - 1)) }
        val re = DoubleArray(N)
        val im = DoubleArray(N)
        val mag = DoubleArray(N / 2)
        val nNotes = HIGH - LOW + 1
        val freq = DoubleArray(nNotes) { 440.0 * 2.0.pow((LOW + it - 69) / 12.0) }
        val sal = DoubleArray(nNotes)

        val frameMidi = arrayOfNulls<IntArray>(nFrames)
        val frameSal = arrayOfNulls<DoubleArray>(nFrames)
        val rms = DoubleArray(nFrames)
        var maxRms = 0.0
        var lastP = -1

        for (f in 0 until nFrames) {
            val s = f * HOP
            var e = 0.0
            for (i in 0 until N) {
                val v = x[s + i].toDouble()
                e += v * v
                re[i] = v * win[i]
                im[i] = 0.0
            }
            rms[f] = sqrt(e / N)
            if (rms[f] > maxRms) maxRms = rms[f]

            if (rms[f] > 1e-4) {
                fft(re, im)
                for (k in 0 until N / 2) mag[k] = sqrt(sqrt(re[k] * re[k] + im[k] * im[k]))
                computeSal(mag, freq, sr, sal)

                val mids = ArrayList<Int>()
                val sals = ArrayList<Double>()
                var first = 0.0
                for (v in 0 until MAX_VOICES) {
                    var best = -1
                    var bs = 0.0
                    for (i in 0 until nNotes) {
                        if (sal[i] > bs && mids.none { abs(it - (LOW + i)) <= 1 }) {
                            bs = sal[i]; best = i
                        }
                    }
                    if (best < 0) break
                    if (v == 0) first = bs else if (bs < 0.4 * first) break
                    mids.add(LOW + best)
                    sals.add(bs)
                    suppress(mag, freq[best], sr)
                    computeSal(mag, freq, sr, sal)
                }
                if (mids.isNotEmpty()) {
                    frameMidi[f] = mids.toIntArray()
                    frameSal[f] = sals.toDoubleArray()
                }
            }
            val p = ((f + 1) * 100L / nFrames).toInt()
            if (p != lastP) { lastP = p; onProgress(p) }
        }

        val gate = 0.04 * maxRms
        var gmax = 0.0
        for (f in 0 until nFrames) {
            val ss = frameSal[f]
            if (ss != null && rms[f] >= gate && ss[0] > gmax) gmax = ss[0]
        }
        if (gmax <= 0.0) return emptyList()
        val minSal = 0.12 * gmax

        val notes = ArrayList<Note>()
        val start = IntArray(128) { -1 }
        val last = IntArray(128) { -1 }
        val peak = DoubleArray(128)

        fun close(m: Int) {
            val len = last[m] - start[m] + 1
            if (len >= 2) {
                val st = max(0.0, (start[m].toDouble() * HOP + N / 2 - HOP / 2) / sr)
                val en = (last[m].toDouble() * HOP + N / 2 + HOP / 2) / sr
                val vel = (35 + 85 * sqrt(minOf(1.0, peak[m] / gmax))).toInt().coerceIn(1, 127)
                notes.add(Note(m, st, en, vel))
            }
            start[m] = -1
            last[m] = -1
            peak[m] = 0.0
        }

        for (f in 0 until nFrames) {
            val ms = frameMidi[f]
            val ss = frameSal[f]
            if (ms != null && ss != null && rms[f] >= gate) {
                for (j in ms.indices) {
                    if (ss[j] < minSal) continue
                    val m = ms[j]
                    if (start[m] < 0) { start[m] = f; peak[m] = 0.0 }
                    last[m] = f
                    if (ss[j] > peak[m]) peak[m] = ss[j]
                }
            }
            for (m in LOW..HIGH) {
                if (start[m] >= 0 && f - last[m] > 1) close(m)
            }
        }
        for (m in LOW..HIGH) if (start[m] >= 0) close(m)

        notes.sortBy { it.startSec }
        return notes
    }

    private fun computeSal(mag: DoubleArray, freq: DoubleArray, sr: Int, out: DoubleArray) {
        for (i in out.indices) {
            var s = 0.0
            for (h in 1..HW.size) {
                val bin = freq[i] * h * N / sr
                val k = (bin + 0.5).toInt()
                if (k + 1 >= mag.size || k < 1) break
                s += HW[h - 1] * max(mag[k - 1], max(mag[k], mag[k + 1]))
            }
            out[i] = s
        }
    }

    private fun suppress(mag: DoubleArray, f0: Double, sr: Int) {
        for (h in 1..8) {
            val k = (f0 * h * N / sr + 0.5).toInt()
            for (d in -1..1) {
                val kk = k + d
                if (kk >= 0 && kk < mag.size) mag[kk] = 0.0
            }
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
