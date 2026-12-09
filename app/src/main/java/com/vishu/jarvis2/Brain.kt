package com.vishu.jarvis2

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Brain {
    lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    val listeners = ArrayList<(String) -> Unit>()
    var state = "Standby"; var lastU = ""; var lastA = ""
    var on = false; var speaking = false
    private var awake = false; private var torch = false; private var wasFar = false
    private var tts: TextToSpeech? = null; private var ttsReady = false
    private var sr: SpeechRecognizer? = null
    private var sm: SensorManager? = null
    private val hist = ArrayList<Pair<String, String>>()
    private val watch = Runnable { finishSpeak() }
    private val prox = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val far = e.values[0] >= e.sensor.maximumRange
            if (far) wasFar = true else if (wasFar) interrupt()
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    fun p() = app.getSharedPreferences("j", 0)
    fun key() = p().getString("key", "") ?: ""
    fun flag(n: String, d: Boolean) = p().getBoolean(n, d)
    fun arr(n: String): JSONArray = try { JSONArray(p().getString(n, "[]")) } catch (e: Exception) { JSONArray() }
    fun mem(): String { val m = arr("mem"); return (0 until m.length()).joinToString("; ") { m.getString(it) } }

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        tts = TextToSpeech(app) { s ->
            ttsReady = s == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { main.post { finishSpeak() } }
                    override fun onError(id: String?) { main.post { finishSpeak() } }
                })
            }
        }
    }

    private fun notifyUi() { main.post { listeners.toList().forEach { it(state) } } }
    private fun changeState(s: String) { state = s; notifyUi() }

    fun start() { if (on) return; on = true; changeState("Listening"); listen() }
    fun stop() {
        on = false; speaking = false; main.removeCallbacks(watch); unreg(); tts?.stop()
        main.post { sr?.destroy(); sr = null }
        changeState("Standby")
    }
    fun interrupt() { main.post { tts?.stop(); finishSpeak() } }

    private fun listen() {
        main.post {
            if (!on || (speaking && !flag("talkover", false))) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(app)) {
                lastA = "Speech recognition is not available. Install or enable the Google app."; on = false; changeState("Standby"); return@post
            }
            sr?.destroy(); sr = SpeechRecognizer.createSpeechRecognizer(app)
            sr?.setRecognitionListener(object : RecognitionListener {
                override fun onResults(b: Bundle?) {
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (t.isNullOrBlank()) listen() else spoken(t)
                }
                override fun onError(e: Int) {
                    if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { lastA = "Microphone permission needed."; on = false; changeState("Standby") }
                    else main.postDelayed({ listen() }, 700)
                }
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(r: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            sr?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN"))
        }
    }

    private fun spoken(t0: String) {
        var t = t0
        if (flag("wake", false)) {
            val re = Regex("(hey |ok )?(jarvis|जारविस|जार्विस|जर्विस)", RegexOption.IGNORE_CASE)
            if (!awake) {
                if (!re.containsMatchIn(t)) { listen(); return }
                t = re.replace(t, "").trim { it == ' ' || it == ',' || it == '.' }
                if (t.isEmpty()) { awake = true; speak("Yes?"); return }
            }
            awake = false
        }
        submit(t)
    }

    fun submit(t: String) {
        if (speaking) interrupt()
        val q = quick(t)
        if (q != null) { done(t, q); return }
        val tl = t.lowercase(); val a = arr("auto"); var cmd = t
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (tl.contains(o.getString("trig").lowercase())) { cmd = o.getString("cmd"); break } }
        ask(t, cmd)
    }

    private fun quick(t: String): String? {
        val l = t.lowercase().trim(); if (l.length > 25) return null
        return when {
            Regex("torch|flashlight|टॉर्च").containsMatchIn(l) -> try {
                val cm = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                torch = if (Regex("off|band|बंद").containsMatchIn(l)) false else if (Regex("\\bon\\b|chalu|चालू").containsMatchIn(l)) true else !torch
                cm.setTorchMode(id, torch); if (torch) "Torch on" else "Torch off"
            } catch (e: Exception) { "Torch is not available on this phone" }
            Regex("battery|बैटरी").containsMatchIn(l) ->
                "Battery is " + (app.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " percent"
            Regex("^(what('s| is) the )?(time|समय|टाइम)").containsMatchIn(l) -> "It is " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
            Regex("^(pause|stop listening|रुको)").containsMatchIn(l) -> { on = false; "Paused" }
            else -> null
        }
    }

    private fun done(u: String, a: String) {
        lastU = u; lastA = a
        val l = arr("act")
        l.put(JSONObject().put("t", SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())).put("u", u).put("a", a))
        val n = JSONArray(); for (i in maxOf(0, l.length() - 50) until l.length()) n.put(l.get(i))
        p().edit().putString("act", n.toString()).apply()
        speak(a)
    }

    private fun ask(shown: String, prompt: String) {
        changeState("Thinking")
        Thread {
            try {
                hist.add("user" to prompt)
                val raw = Gemini.ask(key(), hist, JarvisService.i?.screenText(), mem())
                var say = raw; var acts: JSONArray? = null
                try {
                    val j = JSONObject(raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
                    say = j.optString("say", raw); acts = j.optJSONArray("actions")
                } catch (e: Exception) {}
                hist.add("model" to say)
                main.post { done(shown, say) }
                if (acts != null) for (i in 0 until acts.length()) {
                    Thread.sleep(1000); act(acts.getJSONObject(i).optString("type"), acts.getJSONObject(i).optString("arg"))
                }
            } catch (e: Exception) {
                if (hist.lastOrNull()?.first == "user") hist.removeAt(hist.lastIndex)
                main.post { done(shown, "Error: " + e.message) }
            }
        }.start()
    }

    private fun launch(i: Intent) = main.post {
        try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); (JarvisService.i ?: app).startActivity(i) } catch (e: Exception) {}
    }

    private fun act(type: String, arg: String) {
        when (type) {
            "open_app" -> {
                val pm = app.packageManager
                val r = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .firstOrNull { it.loadLabel(pm).toString().equals(arg, true) }
                val i = r?.let { pm.getLaunchIntentForPackage(it.activityInfo.packageName) }
                if (i != null) launch(i) else { lastA = "App '$arg' not found."; notifyUi() }
            }
            "open_url" -> launch(Intent(Intent.ACTION_VIEW, Uri.parse(arg)))
            "remember" -> { val m = arr("mem"); m.put(arg); p().edit().putString("mem", m.toString()).apply() }
            else -> {
                val s = JarvisService.i
                if (s == null) { lastA = "Turn on Phone control in Settings first."; notifyUi() }
                else when (type) { "tap" -> s.tap(arg); "type" -> s.type(arg); "scroll" -> s.scroll(); else -> s.global(type) }
            }
        }
    }

    fun speak(t: String) {
        main.post {
            speaking = true; changeState("Speaking")
            val e = tts
            if (!ttsReady || e == null) {
                lastA = t + "\n(Voice engine not ready. Install Google Speech Services.)"; finishSpeak(); return@post
            }
            val loc = if (Regex("[\\u0900-\\u097F]").containsMatchIn(t)) Locale("hi", "IN") else Locale("en", "IN")
            val r = e.setLanguage(loc)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) e.setLanguage(Locale.getDefault())
            if (flag("wave", true)) reg()
            main.removeCallbacks(watch); main.postDelayed(watch, 15000L + t.length * 90L)
            if (e.speak(t, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime()) != TextToSpeech.SUCCESS) finishSpeak()
            if (on && flag("talkover", false)) listen()
        }
    }

    private fun finishSpeak() {
        main.removeCallbacks(watch); speaking = false; unreg()
        if (on) { changeState("Listening"); listen() } else changeState("Standby")
    }

    private fun reg() {
        wasFar = false
        sm = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let { sm?.registerListener(prox, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }
    private fun unreg() { sm?.unregisterListener(prox) }
}
