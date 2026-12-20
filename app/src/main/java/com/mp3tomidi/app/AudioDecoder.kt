package com.mp3tomidi.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.max

class Decoded(val samples: FloatArray, val sampleRate: Int)

private class FloatList(cap: Int) {
    var data = FloatArray(max(cap, 1024))
    var size = 0
    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }
}

object AudioDecoder {
    private const val TARGET_RATE = 22050f
    private const val MAX_SAMPLES = 15_000_000 // ~10 минут
    private const val MAX_DURATION_US = 10L * 60L * 1_000_000L

    /** Декодирует любой аудиофайл в моно float [-1..1] с частотой ~22 кГц. */
    fun decode(ctx: Context, uri: Uri, onProgress: (Int) -> Unit): Decoded {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) { track = i; fmt = f; break }
            }
            if (track < 0 || fmt == null) throw IllegalStateException("В файле нет аудиодорожки")
            ex.selectTrack(track)

            val durationUs =
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            if (durationUs > MAX_DURATION_US) {
                throw IllegalStateException("Файл длиннее 10 минут")
            }

            var sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            var factor = max(1, Math.round(sr / TARGET_RATE))

            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            val expected = if (durationUs > 0) ((durationUs / 1_000_000.0) * sr / factor).toInt() + 4096 else 1 shl 20
            val out = FloatList(expected)
            var acc = 0f
            var cnt = 0

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastP = -1

            while (!outputDone) {
                if (!inputDone) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi >= 0) {
                    if (info.size > 0) {
                        val ob = c.getOutputBuffer(oi)!!
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val frames = sb.remaining() / ch
                        var idx = 0
                        for (fr in 0 until frames) {
                            var s = 0f
                            for (k in 0 until ch) s += sb.get(idx++).toFloat()
                            acc += s / ch / 32768f
                            cnt++
                            if (cnt >= factor) {
                                out.add(acc / cnt)
                                acc = 0f
                                cnt = 0
                            }
                        }
                        if (out.size > MAX_SAMPLES) throw IllegalStateException("Файл длиннее 10 минут")
                        if (durationUs > 0) {
                            val p = ((info.presentationTimeUs * 100L) / durationUs).toInt().coerceIn(0, 100)
                            if (p != lastP) { lastP = p; onProgress(p) }
                        }
                    }
                    c.releaseOutputBuffer(oi, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val nf = c.outputFormat
                    if (nf.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (nf.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    factor = max(1, Math.round(sr / TARGET_RATE))
                    acc = 0f
                    cnt = 0
                }
            }
            onProgress(100)
            if (out.size == 0) throw IllegalStateException("Не удалось декодировать аудио")
            return Decoded(out.data.copyOf(out.size), sr / factor)
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { ex.release() } catch (_: Throwable) {}
        }
    }
}
