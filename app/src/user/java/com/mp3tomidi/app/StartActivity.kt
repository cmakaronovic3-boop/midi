package com.mp3tomidi.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Точка входа: сразу на экран входа (он сам пропустит, если вход уже выполнен). */
class StartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }
}
