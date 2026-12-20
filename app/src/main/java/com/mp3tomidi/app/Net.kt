package com.mp3tomidi.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/** Проверка интернета: без него приложение не работает. */
object Net {
    const val OFFLINE_MSG = "Нет интернета. Подключись к сети — без неё приложение не работает."

    fun isOnline(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Следит за сетью; onChange вызывается в любом потоке. Возвращает функцию остановки. */
    fun watch(ctx: Context, onChange: () -> Unit): () -> Unit {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onChange()
            override fun onLost(network: Network) = onChange()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = onChange()
        }
        var stop: () -> Unit = {}
        try {
            cm.registerDefaultNetworkCallback(cb)
            stop = { try { cm.unregisterNetworkCallback(cb) } catch (_: Throwable) {} }
        } catch (_: Throwable) {}
        return stop
    }
}
