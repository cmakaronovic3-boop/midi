package com.mp3tomidi.app

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

data class Note(val midi: Int, val startSec: Double, val endSec: Double, val velocity: Int)

object MidiWriter {
    private const val PPQ = 480
    private const val TICKS_PER_SEC = 960.0 // 120 BPM, PPQ 480

    private class Ev(val tick: Long, val on: Boolean, val midi: Int, val vel: Int)

    private const val MIN_VELOCITY = 45 // как на экране пианино
    private const val MAX_VOICES = 4
    private const val MERGE_GAP = 0.05  // разрыв в один кадр склеиваем
    private const val MIN_LENGTH = 0.06 // ноты в один кадр только нагружают плеер

    private class Held(val midi: Int, val start: Double, var end: Double, val velocity: Int)

    /** Облегчает MIDI, чтобы плееры не захлёбывались: склеивает дробные удары и ограничивает полифонию. */
    private fun lighten(notes: List<Note>): List<Held> {
        val merged = ArrayList<Held>()
        val last = arrayOfNulls<Held>(128)
        for (n in notes.sortedBy { it.startSec }) {
            if (n.velocity < MIN_VELOCITY) continue
            val p = last[n.midi]
            if (p != null && n.startSec - p.end < MERGE_GAP && n.velocity <= p.velocity * 1.5 && n.endSec - p.start <= 2.0) {
                p.end = n.endSec
                continue
            }
            val h = Held(n.midi, n.startSec, n.endSec, n.velocity)
            merged.add(h)
            last[n.midi] = h
        }
        val result = ArrayList<Held>()
        val active = ArrayList<Held>()
        for (h in merged.filter { it.end - it.start >= MIN_LENGTH }) {
            active.removeAll { it.end <= h.start }
            if (active.size >= MAX_VOICES) {
                val quiet = active.minByOrNull { it.velocity }!!
                if (h.velocity <= quiet.velocity) continue
                quiet.end = h.start
                active.remove(quiet)
            }
            result.add(h)
            active.add(h)
        }
        return result.filter { it.end - it.start >= MIN_LENGTH }
    }

    fun write(notes: List<Note>): ByteArray {
        val evs = ArrayList<Ev>()
        for (n in lighten(notes)) {
            val on = Math.round(n.start * TICKS_PER_SEC)
            var off = Math.round(n.end * TICKS_PER_SEC)
            if (off <= on) off = on + 1
            evs.add(Ev(on, true, n.midi, n.velocity))
            evs.add(Ev(off, false, n.midi, 0))
        }
        // сначала note off, потом note on на одном тике
        evs.sortWith(compareBy<Ev>({ it.tick }, { if (it.on) 1 else 0 }))

        val track = ByteArrayOutputStream()
        // tempo 500000 mcs/beat = 120 BPM
        track.write(byteArrayOf(0x00, 0xFF.toByte(), 0x51, 0x03, 0x07, 0xA1.toByte(), 0x20))
        // program change: Acoustic Grand Piano
        track.write(byteArrayOf(0x00, 0xC0.toByte(), 0x00))
        var prev = 0L
        for (e in evs) {
            vlq(track, e.tick - prev)
            prev = e.tick
            if (e.on) {
                track.write(0x90); track.write(e.midi); track.write(e.vel)
            } else {
                track.write(0x80); track.write(e.midi); track.write(0)
            }
        }
        vlq(track, 0)
        track.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
        val trackBytes = track.toByteArray()

        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.writeBytes("MThd")
        d.writeInt(6)
        d.writeShort(0)
        d.writeShort(1)
        d.writeShort(PPQ)
        d.writeBytes("MTrk")
        d.writeInt(trackBytes.size)
        d.write(trackBytes)
        d.flush()
        return out.toByteArray()
    }

    private fun vlq(o: ByteArrayOutputStream, value: Long) {
        val bytes = ArrayList<Int>()
        bytes.add((value and 0x7F).toInt())
        var x = value shr 7
        while (x > 0) {
            bytes.add(((x and 0x7F) or 0x80).toInt())
            x = x shr 7
        }
        for (i in bytes.indices.reversed()) o.write(bytes[i])
    }
}
