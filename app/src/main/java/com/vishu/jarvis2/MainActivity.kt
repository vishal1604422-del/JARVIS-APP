package com.vishu.jarvis2

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private val BG = 0xFF070B14.toInt(); private val CY = 0xFF5EE7FF.toInt(); private val GR = 0xFF9AA4C7.toInt()
    private var tab = 0
    private var content: FrameLayout? = null
    private var hState: TextView? = null; private var hU: TextView? = null; private var hA: TextView? = null
    private var orbV: OrbView? = null; private var startB: Button? = null
    private val ui: (String) -> Unit = { s ->
        hState?.text = s
        orbV?.amp = when (s) { "Speaking" -> 0.12f; "Listening" -> 0.07f; "Thinking" -> 0.1f; else -> 0.04f }
        hU?.text = if (Brain.lastU.isEmpty()) "" else "You: " + Brain.lastU
        hA?.text = Brain.lastA
        startB?.text = if (Brain.on) "Stop" else "Start"
    }

    private fun dp(i: Int) = (i * resources.displayMetrics.density).toInt()
    private fun tv(t: String, sz: Float, c: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = sz; setTextColor(c) }
    private fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } }
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
    private fun open(i: Intent) { try { startActivity(i) } catch (e: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    private val pkgUri get() = Uri.parse("package:$packageName")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Brain.init(this)
        if (Brain.key().isEmpty()) onboarding() else shell()
    }
    override fun onResume() { super.onResume(); Brain.listeners.remove(ui); Brain.listeners.add(ui); if (content != null) show(tab) }
    override fun onPause() { super.onPause(); Brain.listeners.remove(ui) }

    private fun onboarding() {
        content = null
        val c = col().apply { setBackgroundColor(BG); setPadding(dp(20), dp(50), dp(20), dp(20)) }
        val e = EditText(this).apply { hint = "Gemini API key"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); isSingleLine = true }
        val msg = tv("", 13f, 0xFFFF8A8A.toInt())
        c.addView(tv("Your Gemini key", 26f)); c.addView(tv("JARVIS uses Google Gemini with your own key. It stays on this phone.", 14f, GR))
        c.addView(btn("Get a key at Google AI Studio") { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) })
        c.addView(e)
        c.addView(btn("Check and save") {
            val k = e.text.toString().trim(); if (k.isEmpty()) return@btn
            msg.text = "Checking…"
            Thread {
                try { Gemini.ask(k, listOf("user" to "hi"), null); Brain.p().edit().putString("key", k).apply(); runOnUiThread { shell() } }
                catch (x: Exception) { runOnUiThread { msg.text = "Key not accepted: " + x.message } }
            }.start()
        })
        c.addView(msg); setContentView(c)
    }

    private fun shell() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG); setPadding(0, dp(28), 0, 0) }
        val fl = FrameLayout(this); content = fl
        root.addView(fl, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this)
        listOf("Home", "Automations", "Activity", "Settings").forEachIndexed { i, n -> nav.addView(btn(n) { show(i) }, LinearLayout.LayoutParams(0, -2, 1f)) }
        root.addView(nav); setContentView(root); show(0)
    }

    private fun show(i: Int) {
        tab = i; hState = null; hU = null; hA = null; orbV = null; startB = null
        content?.removeAllViews()
        content?.addView(when (i) { 0 -> home(); 1 -> autos(); 2 -> activityTab(); else -> settings() })
        ui(Brain.state)
    }

    private fun scroll(v: View) = ScrollView(this).apply { addView(v) }

    private fun home(): View {
        val c = col()
        val head = LinearLayout(this)
        head.addView(tv("JARVIS", 18f), LinearLayout.LayoutParams(0, -2, 1f)); head.addView(tv("● Gemini", 12f, CY))
        c.addView(head)
        val ov = OrbView(this); orbV = ov; c.addView(ov, LinearLayout.LayoutParams(-1, 0, 1f))
        orbV?.setOnClickListener { if (Brain.speaking) Brain.interrupt() }
        val hs = tv("Standby", 28f); hState = hs; c.addView(hs)
        c.addView(tv("Talk any time, in English, Hindi or Hinglish.", 12f, GR))
        val chips = LinearLayout(this)
        listOf("torch", "battery", "time", "pause").forEach { n -> chips.addView(btn(n.replaceFirstChar { it.uppercase() }) { Brain.submit(n) }, LinearLayout.LayoutParams(0, -2, 1f)) }
        c.addView(chips)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val u1 = tv("", 13f, CY); val a1 = tv("", 14f); hU = u1; hA = a1; box.addView(u1); box.addView(a1)
        c.addView(scroll(box), LinearLayout.LayoutParams(-1, dp(120)))
        val row = LinearLayout(this)
        val et = EditText(this).apply { hint = "Type to JARVIS…"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        row.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("Send") { val t = et.text.toString().trim(); if (t.isNotEmpty()) { et.setText(""); Brain.submit(t) } })
        c.addView(row)
        val sb = btn("Start") { if (Brain.on) stopVoice() else startVoice() }
        startB = sb; c.addView(sb)
        return c
    }

    private fun startVoice() {
        val need = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (need.isNotEmpty()) { requestPermissions(need.toTypedArray(), 1); return }
        startForegroundService(Intent(this, VoiceService::class.java))
    }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startForegroundService(Intent(this, VoiceService::class.java))
    }
    private fun stopVoice() { stopService(Intent(this, VoiceService::class.java)); Brain.stop() }

    private fun activityTab(): View {
        val c = col(); c.addView(tv("Activity", 22f))
        c.addView(btn("Clear") { Brain.p().edit().remove("act").apply(); show(2) })
        val a = Brain.arr("act")
        if (a.length() == 0) c.addView(tv("Nothing yet. What you ask shows up here.", 13f, GR))
        for (i in a.length() - 1 downTo 0) {
            val o = a.getJSONObject(i)
            c.addView(tv(o.optString("t"), 11f, GR)); c.addView(tv("You: " + o.optString("u"), 14f, CY)); c.addView(tv(o.optString("a"), 14f).apply { setPadding(0, 0, 0, dp(10)) })
        }
        return scroll(c)
    }

    private fun autos(): View {
        val c = col(); c.addView(tv("Automations", 22f))
        c.addView(tv("When you say a phrase, JARVIS runs the command you set.", 12f, GR))
        val a = Brain.arr("auto")
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            c.addView(tv("When I say \"" + o.optString("trig") + "\"\n→ " + o.optString("cmd"), 14f).apply { setPadding(0, dp(10), 0, 0) })
            c.addView(btn("Delete") {
                val n = JSONArray(); for (j in 0 until a.length()) if (j != i) n.put(a.get(j))
                Brain.p().edit().putString("auto", n.toString()).apply(); show(1)
            })
        }
        val t = EditText(this).apply { hint = "When I say… (e.g. good morning)"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        val m = EditText(this).apply { hint = "Do this… (e.g. tell me time and battery)"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        c.addView(t); c.addView(m)
        c.addView(btn("Add") {
            val a1 = t.text.toString().trim(); val b1 = m.text.toString().trim()
            if (a1.isNotEmpty() && b1.isNotEmpty()) { a.put(JSONObject().put("trig", a1).put("cmd", b1)); Brain.p().edit().putString("auto", a.toString()).apply(); show(1) }
        })
        return scroll(c)
    }

    private fun sec(t: String) = tv(t.uppercase(), 12f, CY).apply { setPadding(0, dp(18), 0, dp(4)) }
    private fun item(title: String, desc: String, right: View?): View {
        val r = LinearLayout(this).apply { setPadding(0, dp(8), 0, dp(8)) }
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        l.addView(tv(title, 15f)); if (desc.isNotEmpty()) l.addView(tv(desc, 12f, GR))
        r.addView(l, LinearLayout.LayoutParams(0, -2, 1f)); if (right != null) r.addView(right)
        return r
    }
    private fun sw(title: String, desc: String, k: String, d: Boolean, onChange: (Boolean) -> Unit = {}): View {
        val s = Switch(this).apply {
            isChecked = Brain.flag(k, d)
            setOnCheckedChangeListener { _, v -> Brain.p().edit().putBoolean(k, v).apply(); onChange(v) }
        }
        return item(title, desc, s)
    }

    private fun settings(): View {
        val c = col(); c.addView(tv("Settings", 22f))
        c.addView(sec("Gemini"))
        c.addView(item("API key", "Your own key, kept only on this phone.", btn("Replace") {
            Brain.p().edit().remove("key").apply(); stopVoice(); onboarding()
        }))
        c.addView(item("Default assistant", "Choose the phone's assistant app in system settings.", btn("Open") { open(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }))
        c.addView(sec("Conversation"))
        c.addView(sw("Talk over JARVIS", "Speak while it answers to cut it off. Turn off if it cuts itself off.", "talkover", false))
        c.addView(sw("Wave to interrupt", "Wave a hand over the top of the phone while JARVIS speaks to cut it off.", "wave", true))
        c.addView(sw("Wake word", "Only react after you say \"Jarvis\" or \"Hey Jarvis\".", "wake", false))
        c.addView(sec("Floating orb"))
        c.addView(sw("Use JARVIS over any app", "A small orb floats over your apps. Tap to cut in. Applies on next Start.", "orb", false) { v ->
            if (v && !Settings.canDrawOverlays(this)) open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri))
        })
        c.addView(sec("Permissions"))
        val on = JarvisService.i != null
        c.addView(item("Phone control " + if (on) "(on)" else "(off)", "Lets JARVIS read your screen, tap, type and scroll when you ask. Banking, UPI, password and Settings apps are never read.",
            btn(if (on) "Manage" else "Turn on") { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }))
        c.addView(item("Switch greyed out?", "App info → ⋮ (top right) → Allow restricted settings, then try again.", btn("App info") { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)) }))
        c.addView(item("Background running", "Set battery to Unrestricted so JARVIS keeps listening.", btn("Open") { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }))
        c.addView(item("Notifications", "", btn("Open") { open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }))
        c.addView(sec("Privacy"))
        val m = Brain.mem()
        c.addView(item("What it knows", if (m.isEmpty()) "Nothing yet." else m, btn("Forget") { Brain.p().edit().remove("mem").apply(); show(3) }))
        c.addView(item("What leaves the phone", "Only what you ask goes to Gemini, plus screen text when Phone control is on. Nothing else.", null))
        c.addView(item("Standby", "While waiting, only Android's speech recognizer runs. Gemini is called only after you speak or type.", null))
        return scroll(c)
    }
}
