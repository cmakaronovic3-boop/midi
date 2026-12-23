package com.mp3tomidi.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import java.io.File

/** Живёт вне экрана: конвертация и музыка продолжаются, когда приложение свёрнуто. */
object Player {
    var media: MediaPlayer? = null
        private set
    var notes: List<Note> = emptyList()
    var midiBytes: ByteArray? = null
    var midiName = "output.mid"
    var status = "Выбери MP3 (до 10 минут)"
    var busy = false
    var progress = 0
    var onChange: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var enhancer: LoudnessEnhancer? = null
    private var app: Context? = null
    private var oldVolume = -1
    private var raisedTo = -1

    fun wav(ctx: Context) = File(ctx.cacheDir, "piano.wav")

    val playing: Boolean get() = media?.isPlaying == true

    private fun audio() = app!!.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val focus = AudioManager.OnAudioFocusChangeListener { if (it < 0) pause() }

    // выдернули наушники — пауза, чтобы не заорало из динамика
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = pause()
    }

    fun convert(ctx: Context, uri: Uri, name: String) {
        if (busy) return
        val c = ctx.applicationContext
        app = c
        release()
        busy = true
        progress = 0
        midiBytes = null
        notes = emptyList()
        status = "Конвертирую: $name"
        onChange?.invoke()
        PlaybackService.start(c)
        val lock = (c.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mp3tomidi:convert")
        lock.acquire(30 * 60_000L)

        fun report(p: Int) {
            main.post { if (p != progress) { progress = p; onChange?.invoke() } }
        }

        Thread {
            try {
                val dec = AudioDecoder.decode(c, uri) { p -> report(p * 30 / 100) }
                val found = Transcriber.transcribe(dec.samples, dec.sampleRate) { p -> report(30 + p * 40 / 100) }
                if (found.isEmpty()) throw IllegalStateException("Ноты не найдены: в файле тишина или только шум")
                val bytes = MidiWriter.write(found)
                wav(c).outputStream().buffered().use { os ->
                    Synth.writeWav(found, dec.sampleRate, os) { p -> report(70 + p * 30 / 100) }
                }
                main.post {
                    notes = found
                    midiBytes = bytes
                    midiName = name.substringBeforeLast('.', name) + ".mid"
                    status = "Готово: ${found.size} нот"
                    prepare(c)
                    finish()
                }
            } catch (t: Throwable) {
                main.post {
                    status = "Ошибка: " + (t.message ?: "не удалось конвертировать")
                    finish()
                }
            } finally {
                if (lock.isHeld) lock.release()
            }
        }.start()
    }

    private fun finish() {
        busy = false
        onChange?.invoke()
        app?.let { PlaybackService.refresh(it) }
    }

    private fun prepare(c: Context) {
        val p = MediaPlayer()
        p.setWakeMode(c, PowerManager.PARTIAL_WAKE_LOCK)
        p.setDataSource(wav(c).absolutePath)
        p.prepare()
        p.setOnCompletionListener { stopped() }
        enhancer = try {
            LoudnessEnhancer(p.audioSessionId).apply { setTargetGain(600); enabled = true }
        } catch (_: Throwable) { null }
        media = p
    }

    fun toggle(ctx: Context) {
        val p = media ?: return
        app = ctx.applicationContext
        if (p.isPlaying) { pause(); return }
        if (!Net.isOnline(ctx)) return
        @Suppress("DEPRECATION")
        audio().requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        raiseVolume()
        app!!.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        p.start()
        PlaybackService.start(app!!)
        onChange?.invoke()
    }

    fun pause() {
        val p = media ?: return
        if (p.isPlaying) p.pause()
        stopped()
    }

    private fun stopped() {
        val c = app ?: return
        try { c.unregisterReceiver(noisy) } catch (_: IllegalArgumentException) {}
        @Suppress("DEPRECATION")
        audio().abandonAudioFocus(focus)
        restoreVolume()
        onChange?.invoke()
        PlaybackService.refresh(c)
    }

    private fun release() {
        if (media == null) return
        pause()
        enhancer?.release()
        enhancer = null
        media?.release()
        media = null
    }

    private fun headphones() = audio().getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    /** На динамике поднимаем громкость на время игры. В наушниках не трогаем, чтобы не ударить по ушам. */
    private fun raiseVolume() {
        if (headphones()) return
        val now = audio().getStreamVolume(AudioManager.STREAM_MUSIC)
        val want = audio().getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 8 / 10
        if (now == 0 || now >= want) return // выключенный звук не включаем
        try {
            audio().setStreamVolume(AudioManager.STREAM_MUSIC, want, 0)
            oldVolume = now
            raisedTo = want
        } catch (_: SecurityException) {}
    }

    /** Возвращаем как было, если пользователь сам не менял громкость. */
    private fun restoreVolume() {
        if (oldVolume >= 0 && audio().getStreamVolume(AudioManager.STREAM_MUSIC) == raisedTo) {
            try { audio().setStreamVolume(AudioManager.STREAM_MUSIC, oldVolume, 0) } catch (_: SecurityException) {}
        }
        oldVolume = -1
    }
}
