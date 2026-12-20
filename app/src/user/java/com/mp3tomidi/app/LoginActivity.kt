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
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider

class LoginActivity : Activity() {

    private val REQ_GOOGLE = 100

    private lateinit var auth: FirebaseAuth
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var status: TextView
    private val buttons = ArrayList<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        auth = FirebaseAuth.getInstance()

        val u = auth.currentUser
        if (u != null && u.isEmailVerified) {
            goMain()
            return
        }
        if (u != null) auth.signOut()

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
            text = "Войди, чтобы конвертировать"
            setTextColor(Color.parseColor("#B0B0B0"))
            textSize = 14f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }, lp(8))

        email = Ui.input(this, "Почта", false)
        root.addView(email, lp(32))
        password = Ui.input(this, "Пароль (от 6 символов)", true)
        root.addView(password, lp(12))

        val loginBtn = Ui.button(this, "Войти") { doLogin() }
        val regBtn = Ui.button(this, "Регистрация") { doRegister() }
        val googleBtn = Ui.button(this, "Войти через Google") { doGoogle() }
        val resetBtn = Ui.button(this, "Забыл пароль") { doReset() }
        buttons.addAll(listOf(loginBtn, regBtn, googleBtn, resetBtn))

        root.addView(loginBtn, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)).apply { topMargin = Ui.dp(this@LoginActivity, 20) })
        root.addView(regBtn, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)).apply { topMargin = Ui.dp(this@LoginActivity, 10) })
        root.addView(googleBtn, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)).apply { topMargin = Ui.dp(this@LoginActivity, 10) })
        root.addView(resetBtn, LinearLayout.LayoutParams(-1, Ui.dp(this, 52)).apply { topMargin = Ui.dp(this@LoginActivity, 10) })

        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        root.addView(status, lp(20))

        val sv = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            addView(root)
        }
        setContentView(sv)
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun setBusy(b: Boolean) {
        for (x in buttons) {
            x.isEnabled = !b
            x.alpha = if (b) 0.4f else 1f
        }
    }

    private fun offlineBlocked(): Boolean {
        if (Net.isOnline(this)) return false
        status.text = Net.OFFLINE_MSG
        return true
    }

    private fun friendly(e: Exception?): String {
        if (e is FirebaseNetworkException) return "Нет подключения к интернету"
        if (e is FirebaseAuthException) {
            return when (e.errorCode) {
                "ERROR_INVALID_EMAIL" -> "Неверный формат почты"
                "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL" -> "Неверная почта или пароль"
                "ERROR_EMAIL_ALREADY_IN_USE" -> "Эта почта уже зарегистрирована"
                "ERROR_WEAK_PASSWORD" -> "Слишком слабый пароль (минимум 6 символов)"
                "ERROR_USER_DISABLED" -> "Аккаунт отключён"
                "ERROR_TOO_MANY_REQUESTS" -> "Слишком много попыток, попробуй позже"
                else -> e.message ?: "Ошибка входа"
            }
        }
        return e?.message ?: "Ошибка"
    }

    private fun doLogin() {
        if (offlineBlocked()) return
        val e = email.text.toString().trim()
        val p = password.text.toString()
        if (e.isEmpty() || p.isEmpty()) {
            status.text = "Введи почту и пароль"
            return
        }
        setBusy(true)
        status.text = "Вход..."
        auth.signInWithEmailAndPassword(e, p).addOnCompleteListener { t ->
            if (t.isSuccessful) {
                val u = auth.currentUser
                if (u != null && u.isEmailVerified) {
                    goMain()
                } else if (u != null) {
                    u.sendEmailVerification().addOnCompleteListener {
                        auth.signOut()
                        setBusy(false)
                        status.text = "Почта не подтверждена. Письмо отправлено повторно на $e. Подтверди и войди снова."
                    }
                } else {
                    setBusy(false)
                    status.text = "Ошибка входа"
                }
            } else {
                setBusy(false)
                status.text = friendly(t.exception)
            }
        }
    }

    private fun doRegister() {
        if (offlineBlocked()) return
        val e = email.text.toString().trim()
        val p = password.text.toString()
        if (e.isEmpty() || p.isEmpty()) {
            status.text = "Введи почту и пароль"
            return
        }
        if (p.length < 6) {
            status.text = "Пароль минимум 6 символов"
            return
        }
        setBusy(true)
        status.text = "Регистрация..."
        auth.createUserWithEmailAndPassword(e, p).addOnCompleteListener { t ->
            if (t.isSuccessful) {
                val u = auth.currentUser
                if (u == null) {
                    setBusy(false)
                    status.text = "Ошибка регистрации"
                } else {
                    u.sendEmailVerification().addOnCompleteListener { v ->
                        auth.signOut()
                        setBusy(false)
                        status.text = if (v.isSuccessful) {
                            "Письмо отправлено на $e. Подтверди почту по ссылке в письме (проверь спам) и нажми «Войти»."
                        } else {
                            "Аккаунт создан, но письмо не отправилось. Нажми «Войти», мы отправим его снова."
                        }
                    }
                }
            } else {
                setBusy(false)
                status.text = friendly(t.exception)
            }
        }
    }

    private fun doReset() {
        if (offlineBlocked()) return
        val e = email.text.toString().trim()
        if (e.isEmpty()) {
            status.text = "Введи почту, на которую отправить ссылку для сброса"
            return
        }
        setBusy(true)
        auth.sendPasswordResetEmail(e).addOnCompleteListener { t ->
            setBusy(false)
            status.text = if (t.isSuccessful) "Письмо для сброса пароля отправлено на $e" else friendly(t.exception)
        }
    }

    private fun doGoogle() {
        if (offlineBlocked()) return
        val id = resources.getIdentifier("default_web_client_id", "string", packageName)
        if (id == 0) {
            status.text = "Google не настроен: включи Google в Firebase и скачай свежий google-services.json (см. SETUP.md)"
            return
        }
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(id))
            .requestEmail()
            .build()
        val client = GoogleSignIn.getClient(this, gso)
        client.signOut().addOnCompleteListener {
            startActivityForResult(client.signInIntent, REQ_GOOGLE)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_GOOGLE) return
        try {
            val acc = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
            val token = acc.idToken
            if (token == null) {
                status.text = "Google не вернул токен. Проверь google-services.json"
                return
            }
            setBusy(true)
            status.text = "Вход через Google..."
            auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).addOnCompleteListener { t ->
                if (t.isSuccessful) {
                    goMain()
                } else {
                    setBusy(false)
                    status.text = friendly(t.exception)
                }
            }
        } catch (e: ApiException) {
            status.text = if (e.statusCode == 12501) {
                "Вход отменён"
            } else {
                "Ошибка Google (код ${e.statusCode}). Проверь SHA-1 в Firebase и свежий google-services.json"
            }
        } catch (t: Throwable) {
            status.text = "Ошибка: " + (t.message ?: "")
        }
    }
}
