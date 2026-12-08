package com.vishu.jarvis2

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.util.Locale

class MainActivity : Activity() {
    private val BG = 0xFF070B14.toInt(); private val CY = 0xFF5EE7FF.toInt()
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var orb: OrbView; private lateinit var state: TextView; private lateinit var log: LinearLayout; private lateinit var sv: ScrollView
    private var tts: TextToSpeech? = null; private var sr: SpeechRecognizer? = null
    private var on = false; private var speaking = false
    private val hist = ArrayList<Pair<String, String>>()
    private fun dp(i: Int) = (i * resources.displayMetrics.density).toInt()
    private fun key() = prefs.getString("key", "") ?: ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); prefs = getSharedPreferences("j", 0)
        if (key().isEmpty()) onboarding() else home()
    }

    private fun tv(t: String, sz: Float, col: Int = Color.WHITE) = TextView(this).apply { text = t; textSize = sz; setTextColor(col) }
    private fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; isAllCaps = false; setOnClickListener { f() } }
    private fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG); setPadding(dp(20), dp(40), dp(20), dp(20)) }

    private fun onboarding() {
        val c = col(); val e = EditText(this).apply { hint = "Gemini API key"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); isSingleLine = true }
        val msg = tv("", 13f, 0xFFFF8A8A.toInt())
        c.addView(tv("Your Gemini key", 26f)); c.addView(tv("JARVIS uses Google Gemini with your own key. Get one free at aistudio.google.com. The key stays on this phone.", 14f, Color.LTGRAY))
        c.addView(btn("Get a key at Google AI Studio") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) })
        c.addView(e)
        c.addView(btn("Check and save") {
            val k = e.text.toString().trim(); if (k.isEmpty()) return@btn
            msg.text = "Checking…"
            Thread {
                try { Gemini.ask(k, listOf("user" to "hi"), null); prefs.edit().putString("key", k).apply(); runOnUiThread { home() } }
                catch (x: Exception) { runOnUiThread { msg.text = "Key not accepted: ${x.message}" } }
            }.start()
        })
        c.addView(msg); setContentView(c)
    }

    private fun home() {
        val c = col(); orb = OrbView(this)
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv("JARVIS", 18f), LinearLayout.LayoutParams(0, -2, 1f)); head.addView(tv("● Gemini", 12f, CY))
        c.addView(head)
        c.addView(orb, LinearLayout.LayoutParams(-1, 0, 1f)); orb.setOnClickListener { if (speaking) { tts?.stop(); speaking = false; setState("Listening"); listen() } }
        state = tv("Standby", 30f); c.addView(state)
        log = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sv = ScrollView(this).apply { addView(log) }; c.addView(sv, LinearLayout.LayoutParams(-1, dp(170)))
        val row = LinearLayout(this)
        row.addView(btn("Start / Stop") { toggle() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("Phone control") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("Replace key") { prefs.edit().remove("key").apply(); on = false; onboarding() }, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(row); setContentView(c)
    }

    private fun setState(s: String) = runOnUiThread { state.text = s; orb.amp = when (s) { "Speaking" -> 0.12f; "Listening" -> 0.07f; "Thinking" -> 0.1f; else -> 0.04f } }
    private fun line(user: Boolean, t: String) = runOnUiThread {
        log.addView(tv(t, 14f, if (user) CY else Color.WHITE).apply { setPadding(0, dp(4), 0, dp(4)) }); sv.post { sv.fullScroll(View.FOCUS_DOWN) }
    }

    private fun toggle() {
        if (on) { on = false; sr?.destroy(); tts?.stop(); setState("Standby"); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return }
        on = true
        if (tts == null) tts = TextToSpeech(this) { tts?.language = Locale("en", "IN") }
        setState("Listening"); listen()
    }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) { if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED) toggle() }

    private fun listen(): Unit = runOnUiThread {
        if (!on || speaking) return@runOnUiThread
        sr?.destroy(); sr = SpeechRecognizer.createSpeechRecognizer(this)
        sr?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) { val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull(); if (t.isNullOrBlank()) listen() else handle(t) }
            override fun onError(e: Int) { orb.postDelayed({ listen() }, 700) }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(r: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        sr?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN"))
    }

    private fun handle(text: String) {
        line(true, text); setState("Thinking")
        Thread {
            try {
                hist.add("user" to text)
                val j = JSONObject(Gemini.ask(key(), hist, JarvisService.i?.screenText()))
                val say = j.optString("say"); hist.add("model" to say)
                line(false, say); speak(say)
                val acts = j.optJSONArray("actions")
                if (acts != null) for (i in 0 until acts.length()) { Thread.sleep(900); act(acts.getJSONObject(i).optString("type"), acts.getJSONObject(i).optString("arg")) }
            } catch (e: Exception) { if (hist.lastOrNull()?.first == "user") hist.removeAt(hist.lastIndex); line(false, "Error: ${e.message}"); speak("Sorry, something went wrong.") }
        }.start()
    }

    private fun act(type: String, arg: String) {
        val s = JarvisService.i
        when (type) {
            "open_app" -> { val pm = packageManager
                val app = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).firstOrNull { it.loadLabel(pm).toString().equals(arg, true) }
                val it2 = app?.let { pm.getLaunchIntentForPackage(it.activityInfo.packageName) }
                if (it2 == null) line(false, "App '$arg' not found.") else runOnUiThread { startActivity(it2) } }
            "open_url" -> runOnUiThread { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(arg))) }
            else -> if (s == null) { line(false, "Turn on Phone control first."); speak("Please turn on Phone control.") } else when (type) {
                "tap" -> s.tap(arg); "type" -> s.type(arg); "scroll" -> s.scroll(); else -> s.global(type)
            }
        }
    }

    private fun speak(t: String) {
        speaking = true; setState("Speaking")
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onError(id: String?) { done() }
            override fun onDone(id: String?) { done() }
            fun done() { speaking = false; setState("Listening"); listen() }
        })
        tts?.language = if (Regex("[\\u0900-\\u097F]").containsMatchIn(t)) Locale("hi", "IN") else Locale("en", "IN")
        tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "u")
    }
}
