package com.mp3tomidi.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class LoginActivity : Activity() {

    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Access.uid() != null) {
            goMain()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            setPadding(Ui.dp(this@LoginActivity, 24), Ui.dp(this@LoginActivity, 48), Ui.dp(this@LoginActivity, 24), Ui.dp(this@LoginActivity, 24))
        }
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@LoginActivity, top) }

        root.addView(TextView(this).apply {
            text = "MP3 → MIDI"
            setTextColor(Color.WHITE)
            textSize = 30f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }, lp(0))

        root.addView(TextView(this).apply {
            text = "Войди или зарегистрируйся"
            setTextColor(Color.parseColor("#B0B0B0"))
            textSize = 14f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }, lp(8))

        email = Ui.input(this, "Почта", false)
        root.addView(email, lp(32))
        password = Ui.input(this, "Пароль (от 6 символов)", true)
        root.addView(password, lp(12))

        val loginBtn: Button = Ui.button(this, "Войти") { doLogin() }
        val regBtn: Button = Ui.button(this, "Регистрация") { doRegister() }
        root.addView(loginBtn, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)).apply { topMargin = Ui.dp(this@LoginActivity, 20) })
        root.addView(regBtn, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)).apply { topMargin = Ui.dp(this@LoginActivity, 10) })

        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        root.addView(status, lp(20))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            addView(root)
        })
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun offlineBlocked(): Boolean {
        if (Net.isOnline(this)) return false
        status.text = Net.OFFLINE_MSG
        return true
    }

    private fun doLogin() {
        if (offlineBlocked()) return
        val e = email.text.toString()
        val p = password.text.toString()
        if (e.isBlank() || p.isEmpty()) {
            status.text = "Введи почту и пароль"
            return
        }
        val err = Access.login(e, p)
        if (err == null) goMain() else status.text = err
    }

    private fun doRegister() {
        if (offlineBlocked()) return
        val e = email.text.toString()
        val p = password.text.toString()
        if (e.isBlank() || p.isEmpty()) {
            status.text = "Введи почту и пароль"
            return
        }
        val err = Access.register(e, p)
        if (err == null) goMain() else status.text = err
    }
}
