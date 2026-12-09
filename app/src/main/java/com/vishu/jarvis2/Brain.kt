package com.vishu.jarvis2

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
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
    private var awake = false; private var wasFar = false; private var errs = 0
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

    fun routines(): JSONArray {
        if (!p().contains("routines")) saveRoutines(JSONArray().put(JSONObject().put("name", "good morning").put("steps", "time; date; battery")))
        return arr("routines")
    }
    fun saveRoutines(a: JSONArray) { p().edit().putString("routines", a.toString()).apply() }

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
    fun notice(s: String) { if (s.isNotEmpty()) { lastA = lastA + "\n" + s; notifyUi(); Tools.toast(s) } }

    private fun beeps(mute: Boolean) {
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val f = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
            am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, f, 0)
            am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, f, 0)
        } catch (e: Exception) {}
    }
    fun unmuteBeeps() { if (::app.isInitialized && !on) beeps(false) }

    fun start() {
        if (on) return
        on = true; errs = 0
        if (flag("quiet", true)) beeps(true)
        changeState("Listening"); listen()
    }
    fun stop() {
        on = false; speaking = false; main.removeCallbacks(watch); unreg(); tts?.stop(); beeps(false)
        main.post { sr?.destroy(); sr = null }
        changeState("Standby")
    }
    fun pause(): String { on = false; beeps(false); main.post { sr?.cancel() }; return "Paused" }
    fun interrupt() { main.post { tts?.stop(); finishSpeak() } }

    private fun newSr() {
        sr?.destroy()
        sr = SpeechRecognizer.createSpeechRecognizer(app)
        sr?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (t.isNullOrBlank()) main.postDelayed({ listen() }, 250) else { errs = 0; spoken(t) }
            }
            override fun onError(e: Int) {
                when (e) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { lastA = "Microphone permission needed."; on = false; changeState("Standby") }
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> main.postDelayed({ listen() }, 250)
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> { sr?.cancel(); main.postDelayed({ listen() }, 700) }
                    else -> {
                        errs++
                        if (errs > 6) { lastA = "Speech recognition keeps failing. Check internet and the Google app."; on = false; beeps(false); changeState("Standby") }
                        else { newSr(); main.postDelayed({ listen() }, 900) }
                    }
                }
            }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(r: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
        })
    }

    private fun listen() {
        main.post {
            if (!on || (speaking && !flag("talkover", false))) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(app)) {
                lastA = "Speech recognition is not available. Install or enable the Google app."; on = false; changeState("Standby"); return@post
            }
            if (sr == null) newSr()
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (flag("hindi", true)) "hi-IN" else "en-IN")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            try { sr?.startListening(i) } catch (e: Exception) { newSr(); main.postDelayed({ listen() }, 900) }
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
        val was = speaking
        if (was) interrupt()
        val q = Tools.quick(t)
        if (q != null) { if (q.isEmpty()) { if (!was) listen() } else done(t, q); return }
        val tl = t.lowercase(); val rs = routines()
        for (i in 0 until rs.length()) {
            val o = rs.getJSONObject(i); val n = o.getString("name").lowercase()
            if (n.isNotEmpty() && tl.contains(n) && tl.length < n.length + 22) { runRoutine(t, o.getString("steps")); return }
        }
        ask(t, t)
    }

    private fun runRoutine(shown: String, steps: String) {
        Thread {
            val facts = ArrayList<String>(); val rest = ArrayList<String>()
            for (s in steps.split(';').map { it.trim() }.filter { it.isNotEmpty() }) {
                val r = Tools.quick(s)
                if (r == null) rest.add(s) else if (r.isNotEmpty()) facts.add(r)
            }
            if (rest.isEmpty()) main.post { done(shown, facts.joinToString(". ")) }
            else ask(shown, "Tell the user these facts: " + facts.joinToString(". ") + ". Then do: " + rest.joinToString("; "))
        }.start()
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
                val raw = Gemini.ask(key(), hist, JarvisService.i?.screenText(), mem(), flag("friendly", true), flag("autosend", true))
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
                val m = e.message ?: "unknown"
                val bad = m.contains("API key", true)
                if (bad) p().edit().remove("key").apply()
                main.post { done(shown, if (bad) "Your Gemini key was rejected. Close and reopen the app to enter a new one." else "Error: $m") }
            }
        }.start()
    }

    private fun split2(arg: String): Pair<String, String> {
        val i = arg.indexOf('|')
        return if (i < 0) arg.trim() to "" else arg.substring(0, i).trim() to arg.substring(i + 1).trim()
    }

    private fun act(type: String, arg: String) {
        when (type) {
            "open_app" -> if (!Tools.openApp(arg)) notice("App '$arg' not found.")
            "open_url" -> Tools.launch(Intent(Intent.ACTION_VIEW, Uri.parse(arg)))
            "whatsapp" -> { val (a, b) = split2(arg); notice(Tools.whatsapp(a, b)) }
            "sms" -> { val (a, b) = split2(arg); notice(Tools.sms(a, b)) }
            "call" -> notice(Tools.call(arg))
            "alarm" -> notice(Tools.alarmArg(arg))
            "timer" -> notice(Tools.timerArg(arg))
            "routine" -> {
                val (n, s) = split2(arg)
                if (n.isNotEmpty() && s.isNotEmpty()) { val rs = routines(); rs.put(JSONObject().put("name", n).put("steps", s)); saveRoutines(rs); notice("Routine saved: $n") }
            }
            "remember" -> { val m = arr("mem"); m.put(arg); p().edit().putString("mem", m.toString()).apply() }
            else -> {
                val s = JarvisService.i
                if (s == null) notice("Turn on Phone control in Settings first.")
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
