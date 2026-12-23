package com.mp3tomidi.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File

class MainActivity : Activity() {

    private val REQ_PICK = 1
    private val REQ_SAVE = 2
    private val REQ_SAVE_WAV = 3

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var pickBtn: Button
    private lateinit var saveBtn: Button

    private lateinit var offline: TextView
    private var stopWatch: (() -> Unit)? = null

    @Volatile private var busy = false
    private var midiBytes: ByteArray? = null
    private var midiName = "output.mid"

    private lateinit var roll: PianoRoll
    private lateinit var playBtn: Button
    private lateinit var wavBtn: Button
    private lateinit var seek: SeekBar
    private lateinit var time: TextView
    private var player: MediaPlayer? = null
    private val wav by lazy { File(cacheDir, "piano.wav") }
    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!dragging) {
                seek.progress = p.currentPosition
                setText(time, "${clock(p.currentPosition)} / ${clock(p.duration)}")
            }
            setText(playBtn, if (p.isPlaying) "|| Пауза" else "> Слушать")
            if (p.isPlaying) seek.postDelayed(this, 50) else restoreVolume()
        }
    }

    private var dragging = false
    private var enhancer: LoudnessEnhancer? = null
    private var oldVolume = -1
    private var raisedTo = -1

    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }

    private fun headphones() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    /** На динамике поднимаем громкость на время игры. В наушниках не трогаем, чтобы не ударить по ушам. */
    private fun raiseVolume() {
        if (headphones()) return
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val want = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 8 / 10
        if (now == 0 || now >= want) return // выключенный звук не включаем
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, want, 0)
            oldVolume = now
            raisedTo = want
        } catch (_: SecurityException) {}
    }

    /** Возвращаем как было, если пользователь сам не менял громкость. */
    private fun restoreVolume() {
        if (oldVolume >= 0 && audio.getStreamVolume(AudioManager.STREAM_MUSIC) == raisedTo) {
            try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, oldVolume, 0) } catch (_: SecurityException) {}
        }
        oldVolume = -1
    }

    /** Перерисовываем только когда текст изменился. */
    private fun setText(v: TextView, s: String) {
        if (v.text.toString() != s) v.text = s
    }

    private fun clock(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(24), dp(40), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "MP3 → MIDI"
            setTextColor(Color.WHITE)
            textSize = 44f
            typeface = Ui.dots(this@MainActivity)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))

        offline = TextView(this).apply {
            setTextColor(Color.parseColor("#FF6B6B"))
            textSize = 19f
            typeface = Ui.dots(this@MainActivity)
            gravity = Gravity.CENTER
            text = Net.OFFLINE_MSG
            visibility = View.GONE
        }
        root.addView(offline, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        pickBtn = Ui.button(this, "Выбрать аудиофайл") { pickFile() }
        root.addView(pickBtn, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(36) })

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.INVISIBLE
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#333333"))
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(24) })

        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Ui.dots(this@MainActivity)
            gravity = Gravity.CENTER
            text = "Выбери MP3 (до 10 минут)"
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        roll = PianoRoll(this)
        root.addView(roll, LinearLayout.LayoutParams(-1, dp(300)).apply { topMargin = dp(16) })

        playBtn = Ui.button(this, "> Слушать") { togglePlay() }
        root.addView(playBtn, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(24) })

        seek = SeekBar(this).apply {
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) {
                    if (fromUser) time.text = "${clock(v)} / ${clock(s.max)}"
                }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar) {
                    dragging = false
                    player?.seekTo(s.progress) // одна перемотка, когда палец отпущен
                    roll.postDelayed({ roll.invalidate() }, 100)
                }
            })
        }
        root.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        time = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Ui.dots(this@MainActivity)
            gravity = Gravity.CENTER
        }
        root.addView(time, LinearLayout.LayoutParams(-1, -2))

        wavBtn = Ui.button(this, "Скачать звук (WAV)") { askSaveWav() }
        root.addView(wavBtn, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(16) })

        saveBtn = Ui.button(this, "Скачать MIDI") { askSave() }
        root.addView(saveBtn, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(16) })
        showResult(false)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            addView(root)
        })
        applyNet()
    }

    override fun onResume() {
        super.onResume()
        applyNet()
        stopWatch = Net.watch(applicationContext) { runOnUiThread { applyNet() } }
    }

    override fun onPause() {
        super.onPause()
        stopWatch?.invoke()
        stopWatch = null
        player?.let { if (it.isPlaying) it.pause() }
        ticker.run()
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    private fun showResult(show: Boolean) {
        for (v in listOf(roll, playBtn, seek, time, wavBtn, saveBtn)) v.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun releasePlayer() {
        seek.removeCallbacks(ticker)
        roll.player = null
        restoreVolume()
        enhancer?.release()
        enhancer = null
        player?.release()
        player = null
    }

    private fun preparePlayer() {
        val p = MediaPlayer()
        p.setDataSource(wav.absolutePath)
        p.prepare()
        enhancer = try {
            LoudnessEnhancer(p.audioSessionId).apply { setTargetGain(600); enabled = true }
        } catch (_: Throwable) { null }
        p.setOnCompletionListener { seek.removeCallbacks(ticker); ticker.run() }
        player = p
        roll.player = p
        seek.max = p.duration
        ticker.run()
    }

    private fun togglePlay() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else {
            raiseVolume()
            p.start()
        }
        roll.invalidate()
        seek.removeCallbacks(ticker)
        ticker.run()
    }

    private fun askSaveWav() {
        if (player == null) return
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/wav"
            putExtra(Intent.EXTRA_TITLE, midiName.removeSuffix(".mid") + " (пианино).wav")
        }
        startActivityForResult(i, REQ_SAVE_WAV)
    }

    /** Без интернета все действия заблокированы. */
    private fun applyNet() {
        val online = Net.isOnline(this)
        offline.visibility = if (online) View.GONE else View.VISIBLE
        val canPick = online && !busy
        pickBtn.isEnabled = canPick
        pickBtn.alpha = if (canPick) 1f else 0.4f
        for (b in listOf(saveBtn, wavBtn, playBtn)) {
            b.isEnabled = online
            b.alpha = if (online) 1f else 0.4f
        }
    }

    private fun setRunning(running: Boolean) {
        busy = running
        progress.visibility = if (running) View.VISIBLE else View.INVISIBLE
        if (running) progress.progress = 0
        applyNet()
    }

    private fun pickFile() {
        if (busy) return
        if (!Net.isOnline(this)) { applyNet(); status.text = Net.OFFLINE_MSG; return }
        status.text = "Выбери MP3 (до 10 минут)"
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        startActivityForResult(i, REQ_PICK)
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n
                }
            }
        } catch (_: Throwable) {}
        return "audio"
    }

    private fun postProgress(p: Int) {
        runOnUiThread { progress.progress = p.coerceIn(0, 100) }
    }

    private fun startConversion(uri: Uri) {
        if (busy) return
        if (!Net.isOnline(this)) { applyNet(); status.text = Net.OFFLINE_MSG; return }
        setRunning(true)
        midiBytes = null
        releasePlayer()
        showResult(false)
        val name = displayName(uri)
        status.text = "Конвертирую: $name"

        Thread {
            try {
                val dec = AudioDecoder.decode(applicationContext, uri) { p -> postProgress(p * 30 / 100) }
                val notes = Transcriber.transcribe(dec.samples, dec.sampleRate) { p -> postProgress(30 + p * 40 / 100) }
                if (notes.isEmpty()) {
                    throw IllegalStateException("Ноты не найдены: в файле тишина или только шум")
                }
                val bytes = MidiWriter.write(notes)
                wav.outputStream().buffered().use { os ->
                    Synth.writeWav(notes, dec.sampleRate, os) { p -> postProgress(70 + p * 30 / 100) }
                }
                val base = name.substringBeforeLast('.', name)
                runOnUiThread {
                    setRunning(false)
                    midiBytes = bytes
                    midiName = "$base.mid"
                    status.text = "Готово: ${notes.size} нот"
                    roll.setNotes(notes)
                    showResult(true)
                    preparePlayer()
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    setRunning(false)
                    status.text = "Ошибка: " + (t.message ?: "не удалось конвертировать")
                }
            }
        }.start()
    }

    private fun askSave() {
        if (midiBytes == null) return
        if (!Net.isOnline(this)) { applyNet(); status.text = Net.OFFLINE_MSG; return }
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/midi"
            putExtra(Intent.EXTRA_TITLE, midiName)
        }
        startActivityForResult(i, REQ_SAVE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_PICK -> startConversion(uri)
            REQ_SAVE_WAV -> try {
                val os = contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("не удалось открыть файл")
                os.use { o -> wav.inputStream().use { it.copyTo(o) } }
                status.text = "Звук сохранён"
            } catch (t: Throwable) {
                status.text = "Ошибка сохранения: " + (t.message ?: "")
            }
            REQ_SAVE -> {
                val bytes = midiBytes ?: return
                try {
                    val os = contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("не удалось открыть файл")
                    os.use { it.write(bytes) }
                    status.text = "Сохранено: $midiName"
                } catch (t: Throwable) {
                    status.text = "Ошибка сохранения: " + (t.message ?: "")
                }
            }
        }
    }
}
