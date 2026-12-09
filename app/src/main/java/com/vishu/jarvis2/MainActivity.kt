package com.vishu.jarvis2

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private val BG = 0xFF000000.toInt(); private val CY = 0xFF5EE7FF.toInt(); private val VI = 0xFFB07CFF.toInt()
    private val DIM = 0xFF7D879C.toInt(); private val LINE = 0xFF16233A.toInt(); private val CARD = 0xFF05080F.toInt()
    private var tab = 0
    private var content: FrameLayout? = null
    private var hState: TextView? = null; private var hSub: TextView? = null; private var hU: TextView? = null; private var hA: TextView? = null
    private var orbV: OrbView? = null; private var liveB: TextView? = null
    private val navs = ArrayList<TextView>()
    private var pendingLive = false

    private val ui: (String) -> Unit = { s ->
        hState?.text = if (s == "Standby" && Brain.on) "Listening" else s
        hSub?.text = if (Brain.on) "Live. Talk any time, in English, Hindi or Hinglish." else "Tap LIVE and just talk."
        orbV?.amp = when (s) { "Speaking" -> 0.12f; "Listening" -> 0.07f; "Thinking" -> 0.1f; else -> 0.04f }
        hU?.text = if (Brain.lastU.isEmpty()) "" else "You: " + Brain.lastU
        hA?.text = Brain.lastA
        liveB?.text = if (Brain.on) "STOP" else "LIVE"
    }

    // ---------- small UI helpers ----------
    private fun dp(i: Int) = (i * resources.displayMetrics.density).toInt()
    private fun shape(fill: Int, stroke: Int, r: Int) = GradientDrawable().apply { setColor(fill); cornerRadius = dp(r).toFloat(); setStroke(dp(1), stroke) }
    private fun tv(t: String, sz: Float, c: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = sz; setTextColor(c) }
    private fun lp(w: Int, h: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = LinearLayout.LayoutParams(w, h).apply { setMargins(dp(l), dp(t), dp(r), dp(b)) }
    private fun pill(t: String, filled: Boolean = false, f: () -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 14f; letterSpacing = 0.06f; gravity = Gravity.CENTER
        setTextColor(if (filled) BG else CY); setPadding(dp(26), dp(13), dp(26), dp(13))
        background = shape(if (filled) CY else BG, CY, 40)
        layoutParams = lp(-2, -2, 8, 12, 8, 12)
        setOnClickListener { f() }
    }
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = shape(CARD, LINE, 22)
        setPadding(dp(20), dp(18), dp(20), dp(18)); layoutParams = lp(-1, -2, 0, 14, 0, 14)
    }
    private fun field(hint: String) = EditText(this).apply {
        this.hint = hint; setHintTextColor(DIM); setTextColor(Color.WHITE); textSize = 14f
        inputType = InputType.TYPE_CLASS_TEXT; background = shape(BG, LINE, 16)
        setPadding(dp(16), dp(12), dp(16), dp(12)); layoutParams = lp(-1, -2, 0, 8, 0, 8)
    }
    private fun page(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(14), dp(22), dp(24)) }
    private fun scroll(v: View): View = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(v) }
    private fun title(t: String, sub: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(8))
        addView(tv(t, 26f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
        if (sub.isNotEmpty()) addView(tv(sub, 12f, DIM))
    }
    private fun open(i: Intent) { try { startActivity(i) } catch (e: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    private fun appInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    // ---------- lifecycle ----------
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Brain.init(this); Brain.unmuteBeeps()
        window.statusBarColor = BG; window.navigationBarColor = BG
        if (Brain.key().isEmpty()) onboarding() else shell()
    }
    override fun onResume() { super.onResume(); Brain.listeners.remove(ui); Brain.listeners.add(ui); if (content != null) show(tab) }
    override fun onPause() { super.onPause(); Brain.listeners.remove(ui) }

    // ---------- AI engine form (used on the first screen and in Settings) ----------
    private fun engineForm(c: LinearLayout, after: () -> Unit) {
        val cur = Llm.load()
        var pid = cur.prov.id
        val provB = pill("") {}
        val model = field("Model name"); val base = field("Base URL (only needed for Custom)")
        val key = field("API key").apply { isSingleLine = true }
        val msg = tv("", 13f, DIM)
        fun setProv(id: String, reset: Boolean) {
            pid = id; val p = Llm.byId(id); provB.text = p.name + "  ▾"
            if (reset) { model.setText(p.model); base.setText(p.base) }
        }
        model.setText(cur.model); base.setText(cur.base); key.setText(cur.key); setProv(pid, false)
        provB.setOnClickListener {
            AlertDialog.Builder(this).setTitle("AI provider").setItems(Llm.provs.map { it.name }.toTypedArray()) { _, w -> setProv(Llm.provs[w].id, true) }.show()
        }
        key.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) {}
            override fun afterTextChanged(s: Editable?) { val g = Llm.guess(s?.toString()?.trim() ?: ""); if (g.isNotEmpty() && g != pid) setProv(g, true) }
        })
        fun cfgNow(): Cfg { val p = Llm.byId(pid); return Cfg(p, key.text.toString().trim(), model.text.toString().trim().ifEmpty { p.model }, base.text.toString().trim().ifEmpty { p.base }) }
        fun save(cf: Cfg) {
            Brain.p().edit().putString("key", cf.key).putString("prov", cf.prov.id).putString("model", cf.model).putString("base", cf.base).apply()
            msg.text = "Saved"; after()
        }
        c.addView(provB); c.addView(model); c.addView(base); c.addView(key)
        c.addView(pill("Check and save", true) {
            val cf = cfgNow()
            if (cf.key.isEmpty()) { msg.text = "Enter the API key first." } else {
                msg.text = "Checking…"
                Thread {
                    try { Llm.ask(cf, listOf("user" to "hi"), null); runOnUiThread { save(cf) } }
                    catch (x: Exception) { runOnUiThread { msg.text = "Not working: " + x.message + "\nIf it only says busy, tap Save without checking." } }
                }.start()
            }
        })
        c.addView(pill("Save without checking") { val cf = cfgNow(); if (cf.key.isNotEmpty()) save(cf) else msg.text = "Enter the API key first." })
        c.addView(msg)
    }

    private fun onboarding() {
        content = null
        val c = page().apply { setBackgroundColor(BG); setPadding(dp(28), dp(40), dp(28), dp(40)) }
        c.addView(tv("J A R V I S", 15f, CY).apply { letterSpacing = 0.3f })
        c.addView(title("Choose your AI", "Paste any API key. Gemini, OpenAI, Claude, Groq, OpenRouter, DeepSeek, Mistral, xAI and more work. You can change it any time in Settings."))
        c.addView(pill("Get a free Gemini key") { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) })
        engineForm(c) { shell() }
        setContentView(scroll(c).apply { setBackgroundColor(BG) })
    }

    // ---------- shell: content + bottom bar with LIVE button ----------
    private fun shell() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG); setPadding(0, dp(26), 0, 0) }
        val fl = FrameLayout(this); content = fl
        root.addView(fl, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(12)); background = GradientDrawable().apply { setColor(BG) } }
        navs.clear()
        fun item(label: String, i: Int): TextView = tv(label, 11f, DIM).apply {
            letterSpacing = 0.14f; gravity = Gravity.CENTER; setPadding(0, dp(18), 0, dp(18)); setOnClickListener { show(i) }
        }
        val labels = listOf("HOME", "AUTO", "ACTIVITY", "SETTINGS")
        for (i in labels.indices) {
            val v = item(labels[i], i); navs.add(v)
            nav.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
            if (i == 1) {
                val live = tv("LIVE", 12f, BG).apply {
                    gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.1f
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(CY, VI)).apply { shape = GradientDrawable.OVAL }
                    setOnClickListener { toggleLive() }
                }
                liveB = live
                nav.addView(live, LinearLayout.LayoutParams(dp(68), dp(68)).apply { setMargins(dp(8), 0, dp(8), 0) })
            }
        }
        root.addView(nav); setContentView(root)
        if (!Brain.flag("setup", false)) { Brain.p().edit().putBoolean("setup", true).apply(); show(3) } else show(0)
    }

    private fun show(i: Int) {
        tab = i; hState = null; hSub = null; hU = null; hA = null; orbV = null
        for (k in navs.indices) navs[k].setTextColor(if (k == i) CY else DIM)
        content?.removeAllViews()
        content?.addView(when (i) { 0 -> home(); 1 -> autos(); 2 -> activityTab(); else -> settings() })
        ui(Brain.state)
    }

    // ---------- live voice ----------
    private fun toggleLive() {
        if (Brain.on) { stopVoice(); return }
        show(0); startVoice()
    }
    private fun startVoice() {
        val need = ArrayList<String>()
        if (!granted(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (need.isNotEmpty()) { pendingLive = true; requestPermissions(need.toTypedArray(), 1); return }
        startForegroundService(Intent(this, VoiceService::class.java))
    }
    private fun stopVoice() { stopService(Intent(this, VoiceService::class.java)); Brain.stop() }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        if (pendingLive) {
            pendingLive = false
            if (granted(Manifest.permission.RECORD_AUDIO)) startForegroundService(Intent(this, VoiceService::class.java))
        }
        if (content != null) show(tab)
    }

    // ---------- HOME ----------
    private fun home(): View {
        val c = page().apply { gravity = Gravity.CENTER_HORIZONTAL }
        c.addView(tv("J A R V I S", 15f, CY).apply { letterSpacing = 0.3f })
        val ov = OrbView(this); orbV = ov
        ov.setOnClickListener { if (Brain.speaking) Brain.interrupt() }
        c.addView(ov, LinearLayout.LayoutParams(-1, 0, 1f))
        val hs = tv("Standby", 30f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); gravity = Gravity.CENTER }
        hState = hs; c.addView(hs)
        val sub = tv("", 12f, DIM).apply { gravity = Gravity.CENTER }; hSub = sub; c.addView(sub)
        val chips = LinearLayout(this).apply { gravity = Gravity.CENTER }
        for (n in listOf("torch", "battery", "time")) chips.addView(pill(n.replaceFirstChar { it.uppercase() }) { Brain.submit(n) })
        c.addView(chips, lp(-1, -2, 0, 14, 0, 0))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val u1 = tv("", 13f, CY).apply { gravity = Gravity.CENTER }; val a1 = tv("", 14f).apply { gravity = Gravity.CENTER }
        hU = u1; hA = a1; box.addView(u1); box.addView(a1)
        c.addView(scroll(box), lp(-1, dp(120), 0, 8, 0, 0))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val et = field("Type to JARVIS…").apply { isSingleLine = true; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        row.addView(et)
        row.addView(pill("Send", true) { val t = et.text.toString().trim(); if (t.isNotEmpty()) { et.setText(""); Brain.submit(t) } })
        c.addView(row, lp(-1, -2, 0, 4, 0, 0))
        return c
    }

    // ---------- AUTOMATIONS ----------
    private fun section(c: LinearLayout, name: String, badge: String, desc: String): LinearLayout {
        val k = card()
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv(name, 18f), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(tv(badge, 11f, CY).apply { setPadding(dp(12), dp(5), dp(12), dp(5)); background = shape(BG, CY, 20) })
        k.addView(head); k.addView(tv(desc, 12f, DIM).apply { setPadding(0, dp(4), 0, dp(10)) })
        c.addView(k); return k
    }
    private fun entry(k: LinearLayout, name: String, ex: String) {
        k.addView(tv(name, 15f).apply { setPadding(0, dp(12), 0, 0) }); k.addView(tv(ex, 12f, DIM))
    }

    private fun autos(): View {
        val c = page()
        c.addView(title("Automations", "Say the command. English, Hindi and Hinglish."))
        val r = section(c, "Routines", "Yours", "Say a routine's name to run its steps. Make one by voice: \"make a routine called good night: alarm at 6:30, what's the time\".")
        val rs = Brain.routines()
        for (i in 0 until rs.length()) {
            val o = rs.getJSONObject(i)
            entry(r, o.optString("name"), o.optString("steps"))
            r.addView(pill("Delete") {
                val n = JSONArray(); for (j in 0 until rs.length()) if (j != i) n.put(rs.get(j))
                Brain.saveRoutines(n); show(1)
            })
        }
        val fn = field("Routine name (e.g. good night)"); val fs = field("Steps, separated by ;  (e.g. alarm 6:30 am; battery)")
        r.addView(fn); r.addView(fs)
        r.addView(pill("Add routine", true) {
            val a = fn.text.toString().trim(); val b = fs.text.toString().trim()
            if (a.isNotEmpty() && b.isNotEmpty()) { rs.put(JSONObject().put("name", a).put("steps", b)); Brain.saveRoutines(rs); show(1) }
        })
        val l = section(c, "On this phone", "Local", "Works without internet and doesn't use your Gemini key.")
        entry(l, "Volume", "\"Volume 30 percent kar do\" · \"volume badhao\" · \"phone mute karo\"")
        entry(l, "Music", "\"Music pause kar do\" · \"agla gaana\" · \"music resume\"")
        entry(l, "Flashlight", "\"Flashlight on karo\" · \"torch band karo\"")
        entry(l, "Open apps", "\"YouTube kholo\" · \"open Calendar\" · \"Camera chalu karo\"")
        entry(l, "Time, date, battery", "\"Kitne baje hai?\" · \"aaj ki date\" · \"kitni battery hai\"")
        entry(l, "Timers and alarms", "\"5 minute ka timer\" · \"subah 6:30 ka alarm\"")
        entry(l, "Stop", "\"Bas\" · \"stop\" · \"never mind\"")
        val t = section(c, "Tasks", "Auto", "Gemini plans them and JARVIS does them. Turn on Phone control for Send and Call. Contacts permission is needed.")
        entry(t, "WhatsApp message", "\"WhatsApp Rahul ko bolo hi\" · opens the chat, types it and presses Send")
        entry(t, "SMS", "\"Rahul ko SMS bhejo ki main late hoon\" · needs the SMS permission")
        entry(t, "Calls", "\"Call Mom\" · dials the number right away")
        entry(t, "Movie tickets", "\"Book tickets for Pushpa\" · opens a ticket app or a web search; you pick the seats and pay")
        val g = section(c, "With Gemini", "Gemini", "Needs internet and uses your Gemini key.")
        entry(g, "Songs", "\"Play Kesariya on YouTube Music\"")
        entry(g, "Your screen", "\"What's on my screen?\" · \"reply to this\" (needs Phone control)")
        entry(g, "Questions", "Weather, facts, explanations, anything else")
        entry(g, "Reminders", "\"Remind me to call the bank at 5\"")
        return scroll(c)
    }

    // ---------- ACTIVITY ----------
    private fun activityTab(): View {
        val c = page(); c.addView(title("Activity", "What you asked and what JARVIS did."))
        val a = Brain.arr("act")
        if (a.length() == 0) c.addView(tv("Nothing yet.", 13f, DIM))
        else c.addView(pill("Clear") { Brain.p().edit().remove("act").apply(); show(2) })
        for (i in a.length() - 1 downTo 0) {
            val o = a.getJSONObject(i); val k = card()
            k.addView(tv(o.optString("t"), 11f, DIM)); k.addView(tv("You: " + o.optString("u"), 14f, CY).apply { setPadding(0, dp(4), 0, dp(4)) }); k.addView(tv(o.optString("a"), 14f))
            c.addView(k)
        }
        return scroll(c)
    }

    // ---------- SETTINGS ----------
    private fun sec(c: LinearLayout, t: String): LinearLayout {
        c.addView(tv(t.uppercase(), 12f, CY).apply { letterSpacing = 0.2f; setPadding(dp(4), dp(22), 0, 0) })
        val k = card(); c.addView(k); return k
    }
    private fun item(k: LinearLayout, name: String, desc: String, right: View?) {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        l.addView(tv(name, 15f)); if (desc.isNotEmpty()) l.addView(tv(desc, 12f, DIM))
        r.addView(l, LinearLayout.LayoutParams(0, -2, 1f)); if (right != null) r.addView(right)
        k.addView(r)
    }
    private fun sw(k: LinearLayout, name: String, desc: String, key: String, d: Boolean, onChange: (Boolean) -> Unit = {}) {
        val s = Switch(this).apply {
            isChecked = Brain.flag(key, d)
            setOnCheckedChangeListener { _, v -> Brain.p().edit().putBoolean(key, v).apply(); onChange(v) }
        }
        item(k, name, desc, s)
    }
    private fun perm(k: LinearLayout, name: String, desc: String, ok: Boolean, grant: () -> Unit) {
        item(k, name, desc, pill(if (ok) "Allowed" else "Allow", !ok) { if (!ok) grant() })
    }
    private fun ask(p: String) { requestPermissions(arrayOf(p), 2) }

    private fun settings(): View {
        val c = page(); c.addView(title("Settings", ""))
        var k = sec(c, "AI engine")
        k.addView(tv("Works with Gemini, OpenAI, Claude, Groq, OpenRouter, DeepSeek, Mistral, xAI, Together, Perplexity, Cerebras, NVIDIA, Fireworks or any OpenAI-compatible URL. Change it here if one is busy.", 12f, DIM).apply { setPadding(0, 0, 0, dp(8)) })
        engineForm(k) { show(3) }
        k = sec(c, "Assistant")
        item(k, "Default assistant", "Choose the phone's assistant app in system settings.", pill("Open") { open(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) })

        k = sec(c, "Conversation")
        sw(k, "Friendly mode", "JARVIS talks like a close, cheerful friend.", "friendly", true)
        sw(k, "Talk over JARVIS", "Speak while it answers to cut it off. Turn off if it cuts itself off.", "talkover", false)
        sw(k, "Wave to interrupt", "Wave a hand over the top of the phone while JARVIS speaks to cut it off.", "wave", true)
        sw(k, "Wake word", "Only react after you say \"Jarvis\" or \"Hey Jarvis\".", "wake", false)
        sw(k, "Listen in Hindi", "On: Hindi and Hinglish. Off: English only.", "hindi", true)
        sw(k, "Smooth mic", "Keeps the mic open steadily so it never switches on and off. Works with Gemini, OpenAI and Groq. Applies on next Live.", "smooth", true)
        sw(k, "Quiet listening", "Only for the phone's own recognizer: mutes its beep while live.", "quiet", true)
        sw(k, "Send and call right away", "WhatsApp messages and calls go out without asking. Off: JARVIS asks first.", "autosend", true)

        k = sec(c, "Floating orb")
        sw(k, "Use JARVIS over any app", "A small orb floats over your apps. Tap it to cut in. Applies on next Live.", "orb", false) { v ->
            if (v && !Settings.canDrawOverlays(this)) open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        k = sec(c, "Permissions")
        item(k, "Allow all basics", "Microphone, contacts, calls, SMS and notifications in one go.", pill("Allow all", true) {
            val l = arrayListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS)
            if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(l.toTypedArray(), 3)
        })
        perm(k, "Microphone", "To hear you.", granted(Manifest.permission.RECORD_AUDIO)) { ask(Manifest.permission.RECORD_AUDIO) }
        perm(k, "Contacts", "To find names for calls and messages.", granted(Manifest.permission.READ_CONTACTS)) { ask(Manifest.permission.READ_CONTACTS) }
        perm(k, "Phone calls", "To place calls right away.", granted(Manifest.permission.CALL_PHONE)) { ask(Manifest.permission.CALL_PHONE) }
        perm(k, "Send SMS", "To send text messages.", granted(Manifest.permission.SEND_SMS)) { ask(Manifest.permission.SEND_SMS) }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        perm(k, "Notifications", "Shows that JARVIS is on.", nm.areNotificationsEnabled()) {
            if (Build.VERSION.SDK_INT >= 33) ask(Manifest.permission.POST_NOTIFICATIONS)
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        perm(k, "Display over other apps", "For the floating orb.", Settings.canDrawOverlays(this)) { open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        perm(k, "Phone control", "Read your screen, tap, type and scroll when you ask. Banking, UPI, password and Settings apps are never read.", JarvisService.i != null) { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        perm(k, "Do Not Disturb access", "Needed for \"phone mute karo\".", nm.isNotificationPolicyAccessGranted) { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        val pw = getSystemService(POWER_SERVICE) as PowerManager
        perm(k, "Background running", "Set battery to Unrestricted so JARVIS keeps listening.", pw.isIgnoringBatteryOptimizations(packageName)) { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        item(k, "Switch greyed out?", "Open App info, tap the ⋮ menu at the top right, choose Allow restricted settings, then try again. Also use App info if an Allow button does nothing.", pill("App info") { appInfo() })

        k = sec(c, "Privacy")
        val m = Brain.mem()
        item(k, "What it knows", if (m.isEmpty()) "Nothing yet." else m, pill("Forget") { Brain.p().edit().remove("mem").apply(); show(3) })
        item(k, "What leaves the phone", "Only what you ask goes to Gemini, plus screen text when Phone control is on. Nothing else.", null)
        item(k, "Standby", "While waiting, only Android's speech recognizer runs. Gemini is called only after you speak.", null)
        return scroll(c)
    }
}
