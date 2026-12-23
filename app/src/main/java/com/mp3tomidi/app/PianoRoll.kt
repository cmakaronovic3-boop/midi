package com.mp3tomidi.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Экран как в видео: заголовок, падающие ноты и клавиатура. Пропорции сняты с записи. */
class PianoRoll(context: Context) : View(context) {
    var player: MediaPlayer? = null
        set(value) { field = value; clock = 0.0; invalidate() }
    var full = false
        set(value) { field = value; requestLayout(); invalidate() }

    private class Pill(val midi: Int, val start: Double, val end: Double)

    private var pills: List<Pill> = emptyList()
    private var clock = 0.0
    private var lastTick = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val black = BooleanArray(128) { (it % 12) in intArrayOf(1, 3, 6, 8, 10) }
    private val xs = FloatArray(128)
    private val ws = FloatArray(128)
    private val pressed = BooleanArray(128)
    private var white = 0f

    private fun c(hex: String) = Color.parseColor(hex)
    private val back = c("#2E2E2E")
    private val lineC = c("#505050")
    private val lineF = c("#3A3A3A")
    private val note = c("#A9F25E")
    private val noteEdge = c("#74BE35")
    private val noteDark = c("#5A9E1E")
    private val ivory = c("#FDFDF0")
    private val ebony = c("#151515")
    private val red = c("#6B1E28")

    fun setNotes(list: List<Note>) {
        // склеиваем дробные удары одной клавиши в «таблетки», как на видео
        val out = ArrayList<Pill>()
        val from = DoubleArray(128) { -1.0 }
        val to = DoubleArray(128)
        for (n in list) {
            if (n.velocity < 25) continue
            val m = n.midi
            if (from[m] >= 0 && n.startSec - to[m] < 0.01 && n.endSec - from[m] <= 0.25) {
                to[m] = n.endSec
            } else {
                if (from[m] >= 0) out.add(Pill(m, from[m], to[m]))
                from[m] = n.startSec
                to[m] = n.endSec
            }
        }
        for (m in 0 until 128) if (from[m] >= 0) out.add(Pill(m, from[m], to[m]))
        out.sortBy { it.start }
        pills = out
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (full) MeasureSpec.getSize(heightMeasureSpec) else (w * 0.6f).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val margin = w * 6f / 864f
        white = (w - margin * 2) / 52f
        var x = margin
        for (m in 21..108) {
            if (black[m]) {
                xs[m] = x - white * 0.32f
                ws[m] = white * 0.64f
            } else {
                xs[m] = x
                ws[m] = white
                x += white
            }
        }
    }

    /** Плавное время между редкими обновлениями позиции плеера. */
    private fun now(): Double {
        val p = player ?: return 0.0
        val real = p.currentPosition / 1000.0
        val tick = SystemClock.elapsedRealtime()
        if (p.isPlaying) {
            clock += (tick - lastTick) / 1000.0
            if (abs(clock - real) > 0.12) clock = real
        } else {
            clock = real
        }
        lastTick = tick
        return clock
    }

    private fun firstVisible(t: Double): Int {
        var lo = 0
        var hi = pills.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (pills[mid].start < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val titleH = if (full) 0f else w * 0.2035f
        val keyH = min(w * 105f / 864f, height * 0.3f)
        val bottom = height.toFloat()
        val keyTop = bottom - keyH
        val rollTop = titleH
        val margin = w * 6f / 864f
        val t = now()
        val ahead = 2.48 // секунд от верха до клавиш, как на записи
        val speed = (keyTop - rollTop) / ahead.toFloat()

        paint.typeface = Ui.dots(context)
        paint.textAlign = Paint.Align.CENTER
        if (!full) {
            paint.color = Color.WHITE
            paint.textSize = w * 0.085f
            canvas.drawText("Пианино могает", w / 2, w * 0.125f, paint)
        }

        paint.color = back
        canvas.drawRect(margin, rollTop, w - margin, keyTop, paint)
        for (m in 21..108) {
            if (m % 12 != 0 && m % 12 != 5) continue
            paint.color = if (m % 12 == 0) lineC else lineF
            canvas.drawRect(xs[m], rollTop, xs[m] + max(1f, w / 864f), keyTop, paint)
        }

        canvas.save()
        canvas.clipRect(margin, rollTop, w - margin, keyTop)
        pressed.fill(false)
        val minH = white * 0.75f
        val radius = white * 0.3f
        val start = firstVisible(t - 0.4)
        // сначала ноты чёрных клавиш: на видео они темнее и лежат снизу
        for (dark in booleanArrayOf(true, false)) {
            var i = start
            while (i < pills.size && pills[i].start < t + ahead) {
                val n = pills[i++]
                if (black[n.midi] != dark) continue
                val low = keyTop - (n.start - t).toFloat() * speed
                val high = min(keyTop - (n.end - t).toFloat() * speed, low - minH)
                if (high > keyTop) continue
                if (n.start <= t && n.end >= t - 0.03) pressed[n.midi] = true
                val l = xs[n.midi] + 0.5f
                val r = xs[n.midi] + ws[n.midi] - 0.5f
                paint.color = if (dark) noteDark else noteEdge
                canvas.drawRoundRect(l, high + 1, r, low - 1, radius, radius, paint)
                if (!dark) {
                    paint.color = note
                    canvas.drawRoundRect(l + 1, high + 2, r - 1, low - 2, radius, radius, paint)
                }
            }
        }
        canvas.restore()

        paint.color = c("#8A8A8A")
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = w * 0.03f
        canvas.drawText("C Major", margin + w * 0.008f, keyTop - w * 0.01f, paint)

        for (m in 21..108) {
            if (black[m]) continue
            paint.color = if (pressed[m]) note else ivory
            canvas.drawRect(xs[m], keyTop, xs[m] + ws[m] - max(1f, w / 864f), bottom, paint)
        }
        for (m in 21..108) {
            if (!black[m]) continue
            paint.color = if (pressed[m]) noteDark else ebony
            canvas.drawRoundRect(xs[m], keyTop - radius, xs[m] + ws[m], keyTop + keyH * 0.65f, radius / 2, radius / 2, paint)
        }
        paint.color = red
        canvas.drawRect(margin, keyTop - w * 0.003f, w - margin, keyTop + w * 0.002f, paint)
        paint.color = Color.argb(110, 255, 255, 255)
        for (m in 21..108) {
            if (pressed[m]) canvas.drawOval(xs[m], keyTop - radius, xs[m] + ws[m], keyTop + radius, paint)
        }

        val p = player ?: return
        if (p.isPlaying) {
            postInvalidateOnAnimation()
        } else { // значок «играть», как в ленте видео
            val cx = w / 2
            val cy = (rollTop + keyTop) / 2
            val s = w * 0.06f
            path.reset()
            path.moveTo(cx - s * 0.7f, cy - s)
            path.lineTo(cx + s, cy)
            path.lineTo(cx - s * 0.7f, cy + s)
            path.close()
            paint.color = Color.argb(170, 255, 255, 255)
            canvas.drawPath(path, paint)
        }
    }
}
