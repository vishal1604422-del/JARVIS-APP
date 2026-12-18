package com.vishu.jarvis2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/**
 * JARVIS suggests things on its own. Now: warns when battery is 15% or lower and offers Battery Saver.
 * After the warning, saying "haan" opens Battery Saver (handled by SafetyGuard + PhoneCommands).
 */
object ProactiveWatcher {
    private var receiver: BroadcastReceiver? = null
    private var warned = false

    fun start(ctx: Context, onSuggest: (String) -> Unit) {
        if (receiver != null) return
        val app = ctx.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent == null) return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val pct = if (scale > 0) level * 100 / scale else level
                if (pct in 0..15 && !charging && !warned) {
                    warned = true
                    SafetyGuard.pending = "battery saver"
                    onSuggest("बैटरी $pct% बची है। बैटरी सेवर खोलूँ? हाँ या ना बोलो")
                } else if (pct > 20 || charging) {
                    warned = false
                }
            }
        }
        app.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        receiver = r
    }

    fun stop(ctx: Context) {
        val r = receiver ?: return
        try { ctx.applicationContext.unregisterReceiver(r) } catch (e: Exception) { }
        receiver = null
    }
}
