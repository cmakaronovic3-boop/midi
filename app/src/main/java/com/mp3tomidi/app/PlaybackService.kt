package com.mp3tomidi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Уведомление, благодаря которому Android не выключает приложение в фоне. */
class PlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        val n = build(this)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(ID, n)
        }
        when (intent?.action) {
            TOGGLE -> Player.toggle(this)
            STOP -> {
                Player.pause()
                running = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!Player.playing && !Player.busy) stopSelf()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "play"
        private const val TOGGLE = "toggle"
        private const val STOP = "stop"
        private var running = false

        fun start(c: Context) {
            if (running) { refresh(c); return }
            val i = Intent(c, PlaybackService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            } catch (_: Throwable) {}
        }

        fun refresh(c: Context) {
            if (running) (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID, build(c))
        }

        private fun action(c: Context, name: String, code: Int) = PendingIntent.getService(
            c, code, Intent(c, PlaybackService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE
        )

        @Suppress("DEPRECATION")
        private fun build(c: Context): Notification {
            val b = if (Build.VERSION.SDK_INT >= 26) {
                (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                    NotificationChannel(CHANNEL, "Воспроизведение", NotificationManager.IMPORTANCE_LOW)
                )
                Notification.Builder(c, CHANNEL)
            } else {
                Notification.Builder(c)
            }
            val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("MP3 → MIDI")
                .setContentText(Player.status)
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
            if (Player.media != null) {
                val label = if (Player.playing) "Пауза" else "Слушать"
                b.addAction(Notification.Action.Builder(0, label, action(c, TOGGLE, 1)).build())
            }
            b.addAction(Notification.Action.Builder(0, "Закрыть", action(c, STOP, 2)).build())
            return b.build()
        }
    }
}
