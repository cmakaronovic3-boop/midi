package com.mp3tomidi.app

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

data class Note(val midi: Int, val startSec: Double, val endSec: Double, val velocity: Int)

object MidiWriter {
    private const val PPQ = 480
    private const val TICKS_PER_SEC = 960.0 // 120 BPM, PPQ 480

    private class Ev(val tick: Long, val on: Boolean, val midi: Int, val vel: Int)

    fun write(notes: List<Note>): ByteArray {
        val evs = ArrayList<Ev>()
        for (n in notes) {
            val on = Math.round(n.startSec * TICKS_PER_SEC)
            var off = Math.round(n.endSec * TICKS_PER_SEC)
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
