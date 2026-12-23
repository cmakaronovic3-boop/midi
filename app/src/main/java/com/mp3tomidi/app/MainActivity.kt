package com.mp3tomidi.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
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
    private lateinit var roll: PianoRoll
    private lateinit var playBtn: Button
    private lateinit var wavBtn: Button
    private lateinit var seek: SeekBar
    private lateinit var time: TextView
    private var stopWatch: (() -> Unit)? = null
    private var dragging = false
    private var visible = false
    private var shown: List<Note>? = null

    private val ticker = object : Runnable {
        override fun run() {
            val p = Player.media ?: return
            if (!dragging) {
                seek.progress = p.currentPosition
                setText(time, "${clock(p.currentPosition)} / ${clock(p.duration)}")
            }
            if (visible && p.isPlaying) seek.postDelayed(this, 50)
        }
    }

    /** Перерисовываем только когда текст изменился. */
    private fun setText(v: TextView, s: String) {
        if (v.text.toString() != s) v.text = s
    }

    private fun clock(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

    private fun dp(v: Int) = Ui.dp(this, v)

    /** Показывает то, что сейчас происходит в Player. */
    private fun render() {
        val p = Player.media
        setText(status, Player.status)
        progress.visibility = if (Player.busy) View.VISIBLE else View.INVISIBLE
        progress.progress = Player.progress
        for (v in listOf(roll, playBtn, seek, time, wavBtn, saveBtn)) v.visibility = if (p != null) View.VISIBLE else View.GONE
        if (shown !== Player.notes) { shown = Player.notes; roll.setNotes(Player.notes) }
        if (roll.player !== p) roll.player = p
        if (p != null) {
            seek.max = p.duration
            setText(playBtn, if (p.isPlaying) "|| Пауза" else "> Слушать")
            roll.invalidate()
            seek.removeCallbacks(ticker)
            ticker.run()
        }
        applyNet()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 9)
        }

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
                    Player.media?.seekTo(s.progress) // одна перемотка, когда палец отпущен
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
        visible = true
        Player.onChange = { render() }
        render()
        stopWatch = Net.watch(applicationContext) { runOnUiThread { applyNet() } }
    }

    // музыку не останавливаем: она играет и в фоне
    override fun onPause() {
        super.onPause()
        visible = false
        Player.onChange = null
        seek.removeCallbacks(ticker)
        stopWatch?.invoke()
        stopWatch = null
    }

    /** Без интернета все действия заблокированы. */
    private fun applyNet() {
        val online = Net.isOnline(this)
        offline.visibility = if (online) View.GONE else View.VISIBLE
        val canPick = online && !Player.busy
        pickBtn.isEnabled = canPick
        pickBtn.alpha = if (canPick) 1f else 0.4f
        for (b in listOf(saveBtn, wavBtn, playBtn)) {
            b.isEnabled = online
            b.alpha = if (online) 1f else 0.4f
        }
    }

    private fun open(action: String, mime: String, title: String?, code: Int) {
        val i = Intent(action).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            if (title != null) putExtra(Intent.EXTRA_TITLE, title)
        }
        startActivityForResult(i, code)
    }

    private fun pickFile() {
        if (!Player.busy) open(Intent.ACTION_OPEN_DOCUMENT, "audio/*", null, REQ_PICK)
    }

    private fun togglePlay() = Player.toggle(this)

    private fun askSave() = open(Intent.ACTION_CREATE_DOCUMENT, "audio/midi", Player.midiName, REQ_SAVE)

    private fun askSaveWav() =
        open(Intent.ACTION_CREATE_DOCUMENT, "audio/wav", Player.midiName.removeSuffix(".mid") + " (пианино).wav", REQ_SAVE_WAV)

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

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == REQ_PICK) {
            Player.convert(this, uri, displayName(uri))
            return
        }
        Player.status = try {
            val os = contentResolver.openOutputStream(uri) ?: throw IllegalStateException("не удалось открыть файл")
            os.use { o ->
                if (requestCode == REQ_SAVE_WAV) Player.wav(this).inputStream().use { it.copyTo(o) }
                else o.write(Player.midiBytes ?: throw IllegalStateException("сначала сконвертируй файл заново"))
            }
            "Сохранено"
        } catch (t: Throwable) {
            "Ошибка сохранения: " + (t.message ?: "")
        }
    }
}
