package com.vishu.jarvis2

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Gemini {
    const val MODEL = "gemini-3.5-flash-lite"
    private const val SYSTEM = """You are JARVIS, a voice assistant on the user's Android phone. Reply in the user's language (English, Hindi or Hinglish). Keep "say" short, natural, plain text for speech, no markdown.
Reply ONLY as JSON: {"say":"what to speak","actions":[{"type":"...","arg":"..."}]}.
Action types: open_app (arg=app name), open_url (arg=url; to search the web use https://www.google.com/search?q=...), tap (arg=visible text), type (arg=text), scroll, back, home, recents, remember (arg=a lasting fact about the user worth keeping).
Use actions only when the user asks for something on the phone. Before sending, calling, paying or deleting, ask the user to confirm first and do it only after they say yes.
You may get SCREEN text of the current app; use it to answer questions about the screen."""

    fun ask(key: String, hist: List<Pair<String, String>>, screen: String?, known: String = ""): String {
        val h = hist.takeLast(12)
        val contents = JSONArray()
        h.forEachIndexed { idx, (role, text) ->
            val t = if (idx == h.lastIndex && role == "user" && screen != null) "$text\n\nSCREEN:\n$screen" else text
            contents.put(JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", t))))
        }
        val sys = if (known.isBlank()) SYSTEM else SYSTEM + "\nKnown about the user: " + known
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
        if (!ok) throw Exception(JSONObject(txt).optJSONObject("error")?.optString("message") ?: "HTTP ${c.responseCode}")
        return JSONObject(txt).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            .getJSONArray("parts").getJSONObject(0).getString("text")
    }
}
