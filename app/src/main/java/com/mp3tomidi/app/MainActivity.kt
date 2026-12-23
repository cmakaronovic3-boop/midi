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
    private lateinit var header: TextView
    private lateinit var fullBtn: TextView
    private lateinit var scroll: ScrollView
    private lateinit var page: LinearLayout
    private lateinit var frame: android.widget.FrameLayout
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
        header.visibility = if (p != null) View.GONE else View.VISIBLE
        if (p == null) setFull(false)
        setText(status, Player.status)
        progress.visibility = if (Player.busy) View.VISIBLE else View.INVISIBLE
        progress.progress = Player.progress
        for (v in listOf(roll, fullBtn, seek, time, wavBtn, saveBtn)) v.visibility = if (p != null) View.VISIBLE else View.GONE
        if (shown !== Player.notes) { shown = Player.notes; roll.setNotes(Player.notes) }
        if (roll.player !== p) roll.player = p
        if (p != null) {
            seek.max = p.duration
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
            setPadding(0, dp(32), 0, dp(24))
        }
        fun add(v: View, height: Int, top: Int, side: Int = 24) =
            root.addView(v, LinearLayout.LayoutParams(-1, height).apply {
                topMargin = dp(top); leftMargin = dp(side); rightMargin = dp(side)
            })
        fun label(size: Float, color: Int) = TextView(this).apply {
            setTextColor(color)
            textSize = size
            typeface = Ui.dots(this@MainActivity)
            gravity = Gravity.CENTER
        }

        header = label(44f, Color.WHITE).apply { text = "MP3 → MIDI" }
        add(header, -2, 8)
        offline = label(19f, Color.parseColor("#FF6B6B")).apply { text = Net.OFFLINE_MSG; visibility = View.GONE }
        add(offline, -2, 12)

        roll = PianoRoll(this).apply { setOnClickListener { togglePlay() } }
        add(roll, -2, 72, 0)

        fullBtn = label(18f, Color.WHITE).apply {
            text = "[ ] На весь экран"
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#222222")); cornerRadius = dp(18).toFloat()
            }
            setOnClickListener { setFull(true) }
        }
        root.addView(fullBtn, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })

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
                    Player.media?.seekTo(s.progress)
                    roll.postDelayed({ roll.invalidate() }, 100)
                }
            })
        }
        add(seek, -2, 48, 8)
        time = label(18f, Color.WHITE)
        add(time, -2, 0)

        wavBtn = Ui.button(this, "Скачать звук (WAV)") { askSaveWav() }
        add(wavBtn, dp(56), 12)
        saveBtn = Ui.button(this, "Скачать MIDI") { askSave() }
        add(saveBtn, dp(56), 12)
        pickBtn = Ui.button(this, "Выбрать аудиофайл") { pickFile() }
        add(pickBtn, dp(56), 12)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#333333"))
        }
        add(progress, dp(8), 20)
        status = label(20f, Color.WHITE)
        add(status, -2, 12)

        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        page = root
        frame = android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(scroll)
        }
        setContentView(frame)
    }

    /** Пианино на весь экран, боком. Выход — «Назад». */
    @Suppress("DEPRECATION")
    private fun setFull(on: Boolean) {
        if (roll.full == on) return
        (roll.parent as android.view.ViewGroup).removeView(roll)
        roll.full = on
        if (on) {
            frame.addView(roll, android.widget.FrameLayout.LayoutParams(-1, -1))
        } else {
            page.addView(roll, page.indexOfChild(fullBtn), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(72) })
        }
        scroll.visibility = if (on) View.GONE else View.VISIBLE
        requestedOrientation = if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.decorView.systemUiVisibility = if (on) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else 0
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (roll.full) setFull(false) else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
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
        for (b in listOf<View>(saveBtn, wavBtn, roll)) {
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
