package com.mp3tomidi.app

import android.content.Context
import android.content.SharedPreferences

/** Общий доступ к контексту приложения (для локального хранилища). */
object Store {
    lateinit var ctx: Context
    fun prefs(name: String): SharedPreferences = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
}
