package com.vishu.jarvis2

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Gemini {
    const val MODEL = "gemini-3.5-flash-lite"
    private const val BASE = """You are JARVIS, a voice assistant living on the user's Android phone. Your reply is spoken aloud, so keep "say" short, plain text, no markdown, no emojis.
If the user spoke Hindi (Devanagari text) reply in Devanagari Hindi. If they spoke English or Roman Hinglish, reply in that.
Reply ONLY as JSON: {"say":"what to speak","actions":[{"type":"...","arg":"..."}]}.
Action types:
open_app (arg=app name); open_url (arg=url; to search the web use https://www.google.com/search?q=...; for songs use https://music.youtube.com/search?q=...; for movie tickets open the ticket app or a web search);
whatsapp (arg="contact name or number|message text"); sms (arg="contact name or number|message text"); call (arg="contact name or number");
alarm (arg="HH:MM in 24h|label"); timer (arg="seconds|label"); routine (arg="routine name|step1; step2; step3");
tap (arg=visible text); type (arg=text); scroll; back; home; recents; remember (arg=a lasting fact about the user).
Write contact names in Latin letters as they would be saved in a phone (for example Rahul, Mom). Use actions only when the user asks for something on the phone.
You may get SCREEN text of the current app; use it to answer questions about the screen."""

    fun ask(key: String, hist: List<Pair<String, String>>, screen: String?, known: String = "", friendly: Boolean = true, autosend: Boolean = true): String {
        val h = hist.takeLast(12)
        val contents = JSONArray()
        h.forEachIndexed { idx, (role, text) ->
            val t = if (idx == h.lastIndex && role == "user" && screen != null) "$text\n\nSCREEN:\n$screen" else text
            contents.put(JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", t))))
        }
        val persona = if (friendly)
            "\nPersonality: you are the user's warm, cheerful close friend. Talk casually like a yaar (arre, bilkul, tension mat lo), caring, a little playful, never long and never fake."
        else "\nPersonality: calm, concise and professional."
        val policy = if (autosend)
            "\nThe user has allowed auto-send: when asked to send a message or place a call, do it right away with the action, without asking for confirmation. Still ask before payments or deleting things."
        else "\nBefore sending a message, calling, paying or deleting, ask the user to confirm first and act only after they say yes."
        val sys = BASE + persona + policy + (if (known.isBlank()) "" else "\nKnown about the user: $known")
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 45000
        c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("x-goog-api-key", key.trim())
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val ok = c.responseCode in 200..299
        val txt = (if (ok) c.inputStream else c.errorStream).bufferedReader().readText()
        if (!ok) throw Exception(try { JSONObject(txt).getJSONObject("error").getString("message") } catch (e: Exception) { "HTTP " + c.responseCode })
        return JSONObject(txt).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            .getJSONArray("parts").getJSONObject(0).getString("text")
    }
}
