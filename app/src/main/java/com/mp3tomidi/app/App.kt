package com.mp3tomidi.app

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.ctx = applicationContext
    }
}
