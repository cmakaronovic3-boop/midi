package com.mp3tomidi.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.View
import kotlin.math.abs

/** Падающие ноты и клавиатура, как в роликах про «говорящее пианино». */
class PianoRoll(context: Context) : View(context) {
    var player: MediaPlayer? = null
        set(value) { field = value; clock = 0.0; invalidate() }
    private var notes: List<Note> = emptyList()
    private var longest = 0.0
    private var clock = 0.0
    private var lastTick = 0L
    private val paint = Paint()
    private val black = BooleanArray(128) { (it % 12) in intArrayOf(1, 3, 6, 8, 10) }
    private val xs = FloatArray(128)
    private val ws = FloatArray(128)
    private val pressed = BooleanArray(128)
    private val green = Color.parseColor("#9BE35A")
    private val darkGreen = Color.parseColor("#5FA832")
    private val back = Color.parseColor("#2B2B2B")

    fun setNotes(list: List<Note>) {
        notes = list
        longest = list.maxOfOrNull { it.endSec - it.startSec } ?: 0.0
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val white = w / 52f // на 88 клавишах 52 белые
        var x = 0f
        for (m in 21..108) {
            if (black[m]) {
                xs[m] = x - white * 0.3f
                ws[m] = white * 0.6f
            } else {
                xs[m] = x
                ws[m] = white
                x += white
            }
        }
    }

    /** Плавное время: позиция плеера обновляется рывками, поэтому считаем между обновлениями сами. */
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
        var hi = notes.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (notes[mid].startSec < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val keyTop = height * 0.8f
        val t = now()
        val ahead = 2.0 // секунд видно над клавишами
        val speed = keyTop / ahead.toFloat()
        paint.color = back
        canvas.drawRect(0f, 0f, w, keyTop, paint)
        pressed.fill(false)
        paint.color = green
        var i = firstVisible(t - longest)
        while (i < notes.size && notes[i].startSec < t + ahead) {
            val n = notes[i++]
            if (n.endSec < t) continue
            if (n.startSec <= t) pressed[n.midi] = true
            val bottom = minOf(keyTop, keyTop - (n.startSec - t).toFloat() * speed)
            val top = maxOf(0f, keyTop - (n.endSec - t).toFloat() * speed)
            canvas.drawRect(xs[n.midi], top, xs[n.midi] + ws[n.midi] - 1f, bottom - 1f, paint)
        }
        for (m in 21..108) {
            if (black[m]) continue
            paint.color = if (pressed[m]) green else Color.WHITE
            canvas.drawRect(xs[m], keyTop, xs[m] + ws[m] - 1f, height.toFloat(), paint)
        }
        for (m in 21..108) {
            if (!black[m]) continue
            paint.color = if (pressed[m]) darkGreen else Color.BLACK
            canvas.drawRect(xs[m], keyTop, xs[m] + ws[m], keyTop + (height - keyTop) * 0.62f, paint)
        }
        if (player?.isPlaying == true) postInvalidateOnAnimation()
    }
}
