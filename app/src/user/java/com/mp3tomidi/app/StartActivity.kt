package com.mp3tomidi.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import com.google.firebase.FirebaseApp

/** Точка входа: если Firebase не настроен (нет google-services.json) — объясняем, а не падаем. */
class StartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ok = try { FirebaseApp.getApps(this).isNotEmpty() } catch (_: Throwable) { false }
        if (ok) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        setContentView(TextView(this).apply {
            text = "Firebase не настроен.\n\nДобавь app/google-services.json в репозиторий (см. SETUP.md) и пересобери приложение."
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.BLACK)
            typeface = Typeface.MONOSPACE
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        })
    }
}
