package com.mp3tomidi.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

class MainActivity : Activity() {

    private val REQ_PICK = 1
    private val REQ_SAVE = 2

    private lateinit var uid: String
    private lateinit var userEmail: String
    private lateinit var counter: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var pickBtn: Button
    private lateinit var saveBtn: Button

    private lateinit var offline: TextView
    private lateinit var logoutBtn: Button
    private var wasOnline = true
    private var stopWatch: (() -> Unit)? = null

    @Volatile private var busy = false
    private var midiBytes: ByteArray? = null
    private var midiName = "output.mid"

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val u = Access.uid()
        if (u == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        uid = u
        userEmail = Access.email()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(24), dp(40), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "MP3 → MIDI"
            setTextColor(Color.WHITE)
            textSize = 30f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))

        root.addView(TextView(this).apply {
            text = userEmail
            setTextColor(Color.parseColor("#B0B0B0"))
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        counter = TextView(this).apply {
            setTextColor(Color.parseColor("#B0B0B0"))
            textSize = 15f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            text = if (Access.isAdmin) "Без лимита" else "Осталось сегодня: …"
        }
        root.addView(counter, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        offline = TextView(this).apply {
            setTextColor(Color.parseColor("#FF6B6B"))
            textSize = 14f
            typeface = Typeface.MONOSPACE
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
            textSize = 15f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            text = "Выбери MP3 (до 10 минут)"
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        saveBtn = Ui.button(this, "Сохранить MIDI") { askSave() }
        saveBtn.visibility = View.GONE
        root.addView(saveBtn, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(24) })

        logoutBtn = Ui.button(this, "Выйти из аккаунта") { logout() }
        logoutBtn.visibility = if (Access.isAdmin) View.GONE else View.VISIBLE
        root.addView(logoutBtn, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(32) })

        setContentView(root)
        applyNet()
        refreshCounter()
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
    }

    /** Без интернета все действия заблокированы. */
    private fun applyNet() {
        val online = Net.isOnline(this)
        offline.visibility = if (online) View.GONE else View.VISIBLE
        val canPick = online && !busy
        pickBtn.isEnabled = canPick
        pickBtn.alpha = if (canPick) 1f else 0.4f
        saveBtn.isEnabled = online
        saveBtn.alpha = if (online) 1f else 0.4f
        if (online && !wasOnline) refreshCounter()
        wasOnline = online
    }

    private fun logout() {
        if (busy) return
        Access.signOut(this)
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    private fun refreshCounter() {
        LimitStore.remaining(uid) { left, _ -> counter.text = LimitStore.label(left) }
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
        setRunning(true)
        status.text = "Проверяю лимит..."
        LimitStore.remaining(uid) { left, err ->
            setRunning(false)
            if (left == null) {
                status.text = "Нужен интернет: ${err ?: ""}"
            } else {
                counter.text = LimitStore.label(left)
                if (left <= 0) {
                    status.text = LimitStore.LIMIT_MSG
                } else {
                    status.text = "Выбери MP3 (до 10 минут)"
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "audio/*"
                    }
                    startActivityForResult(i, REQ_PICK)
                }
            }
        }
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
        saveBtn.visibility = View.GONE
        val name = displayName(uri)
        status.text = "Конвертирую: $name"

        Thread {
            try {
                val dec = AudioDecoder.decode(applicationContext, uri) { p -> postProgress(p * 40 / 100) }
                val notes = Transcriber.transcribe(dec.samples, dec.sampleRate) { p -> postProgress(40 + p * 60 / 100) }
                if (notes.isEmpty()) {
                    throw IllegalStateException("Ноты не найдены: в файле тишина или только шум")
                }
                val bytes = MidiWriter.write(notes)
                val base = name.substringBeforeLast('.', name)
                runOnUiThread {
                    status.text = "Списываю конвертацию..."
                    LimitStore.consume(uid, userEmail) { left, err ->
                        setRunning(false)
                        if (left == null) {
                            status.text = "Ошибка: ${err ?: ""}"
                            refreshCounter()
                        } else {
                            counter.text = LimitStore.label(left)
                            midiBytes = bytes
                            midiName = "$base.mid"
                            status.text = "Готово: ${notes.size} нот"
                            saveBtn.visibility = View.VISIBLE
                            askSave()
                        }
                    }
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
