package com.vishu.jarvis2

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps JARVIS listening in the background (shows a small "JARVIS चालू है" notification).
 *
 * Start it from your screen AFTER the user has allowed the microphone:
 *     JarvisVoiceService.start(this)
 * Stop it with:
 *     JarvisVoiceService.stop(this)
 * Say "jarvis on" to wake JARVIS, "jarvis off" to put it to sleep.
 */
class JarvisVoiceService : Service() {

    companion object {
        private const val CHANNEL = "jarvis_voice"

        /** true while the listening service is alive. */
        @Volatile var running = false

        fun start(ctx: Context) {
            val i = Intent(ctx, JarvisVoiceService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, JarvisVoiceService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        goForeground()
        running = true
        UiBus.install()
        JarvisVoice.init(this)
        JarvisBubble.refresh(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext
        Jarvis.start(app) { reply -> JarvisVoice.speak(app, reply) }
        JarvisListener.start(app) { text -> JarvisVoice.hear(app, text) }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        JarvisBubble.refresh(this)
        JarvisListener.stop()
        JarvisVoice.stop()
        ProactiveWatcher.stop(this)
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun goForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder: Notification.Builder
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "JARVIS सुन रहा है", NotificationManager.IMPORTANCE_LOW)
            )
            builder = Notification.Builder(this, CHANNEL)
        } else {
            builder = Notification.Builder(this)
        }
        val n = builder
            .setContentTitle("JARVIS चालू है")
            .setContentText("जगाने के लिए बोलो: जार्विस ऑन")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, n)
        }
    }
}
