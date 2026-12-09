package com.vishu.jarvis2

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import android.util.Base64

class Prov(val id: String, val name: String, val base: String, val model: String, val fallback: String, val kind: String, val stt: String = "")
class Cfg(val prov: Prov, val key: String, val model: String, val base: String)
class HttpErr(val code: Int, msg: String) : Exception(msg)

object Llm {
    val provs = listOf(
        Prov("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-3.5-flash-lite", "gemini-flash-latest", "gemini"),
        Prov("openai", "OpenAI (GPT)", "https://api.openai.com/v1", "gpt-4o-mini", "gpt-4.1-mini", "openai", "whisper-1"),
        Prov("anthropic", "Anthropic Claude", "https://api.anthropic.com/v1", "claude-haiku-5-5", "claude-sonnet-5-5", "anthropic"),
        Prov("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "llama-3.1-8b-instant", "openai", "whisper-large-v3-turbo"),
        Prov("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto", "", "openai"),
        Prov("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", "", "openai"),
        Prov("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest", "", "openai"),
        Prov("xai", "xAI Grok", "https://api.x.ai/v1", "grok-3-mini", "", "openai"),
        Prov("together", "Together AI", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo", "", "openai"),
        Prov("perplexity", "Perplexity", "https://api.perplexity.ai", "sonar", "", "openai"),
        Prov("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b", "", "openai"),
        Prov("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct", "", "openai"),
        Prov("fireworks", "Fireworks", "https://api.fireworks.ai/inference/v1", "accounts/fireworks/models/llama-v3p3-70b-instruct", "", "openai"),
        Prov("custom", "Custom (OpenAI-compatible)", "", "", "", "openai")
    )
    fun byId(id: String): Prov = provs.firstOrNull { it.id == id } ?: provs[0]
    fun guess(k: String): String = when {
        k.startsWith("AIza") -> "gemini"; k.startsWith("sk-ant-") -> "anthropic"; k.startsWith("sk-or-") -> "openrouter"
        k.startsWith("gsk_") -> "groq"; k.startsWith("xai-") -> "xai"; k.startsWith("pplx-") -> "perplexity"
        k.startsWith("csk-") -> "cerebras"; k.startsWith("nvapi-") -> "nvidia"; k.startsWith("fw_") -> "fireworks"
        k.startsWith("sk-") -> "openai"; else -> ""
    }
    fun load(): Cfg {
        val p = Brain.p(); val k = p.getString("key", "") ?: ""
        val id = (p.getString("prov", "") ?: "").ifEmpty { guess(k).ifEmpty { "gemini" } }
        val pr = byId(id)
        val m = p.getString("model", "") ?: ""; val b = p.getString("base", "") ?: ""
        return Cfg(pr, k, if (m.isEmpty()) pr.model else m, if (b.isEmpty()) pr.base else b)
    }
    /** "gemini" (audio sent to Gemini), "whisper" (OpenAI/Groq transcription) or "android" (phone recognizer). */
    fun sttMode(): String {
        if (!Brain.flag("smooth", true)) return "android"
        val c = load()
        return if (c.prov.kind == "gemini") "gemini" else if (c.prov.stt.isNotEmpty()) "whisper" else "android"
    }

    private const val BASE = """You are JARVIS, a voice assistant living on the user's Android phone. Your reply is spoken aloud, so keep "say" short, plain text, no markdown, no emojis.
If the user spoke Hindi (Devanagari text) reply in Devanagari Hindi. If they spoke English or Roman Hinglish, reply in that.
Reply ONLY with one JSON object: {"heard":"","say":"what to speak","actions":[{"type":"...","arg":"..."}]}. No text outside the JSON.
When the user's message is an audio clip, put the exact words you heard in "heard". If the clip is silence, noise or not meant for you, return {"heard":"","say":"","actions":[]}.
Action types:
open_app (arg=app name); open_url (arg=url; to search the web use https://www.google.com/search?q=...; for songs use https://music.youtube.com/search?q=...; for movie tickets open the ticket app or a web search);
whatsapp (arg="contact name or number|message text"); sms (arg="contact name or number|message text"); call (arg="contact name or number");
alarm (arg="HH:MM in 24h|label"); timer (arg="seconds|label"); routine (arg="routine name|step1; step2; step3");
tap (arg=visible text); type (arg=text); scroll; back; home; recents; remember (arg=a lasting fact about the user).
Write contact names in Latin letters as they would be saved in a phone (for example Rahul, Mom). Use actions only when the user asks for something on the phone.
You may get SCREEN text of the current app; use it to answer questions about the screen."""

    private fun system(known: String, friendly: Boolean, autosend: Boolean): String {
        val persona = if (friendly)
            "\nPersonality: you are the user's warm, cheerful close friend. Talk casually like a yaar (arre, bilkul, tension mat lo), caring, a little playful, never long and never fake."
        else "\nPersonality: calm, concise and professional."
        val policy = if (autosend)
            "\nThe user has allowed auto-send: when asked to send a message or place a call, do it right away with the action, without asking for confirmation. Still ask before payments or deleting things."
        else "\nBefore sending a message, calling, paying or deleting, ask the user to confirm first and act only after they say yes."
        return BASE + persona + policy + (if (known.isBlank()) "" else "\nKnown about the user: $known")
    }

    /** Merges consecutive turns of the same role (some APIs require strict alternation) and maps roles. */
    private fun turns(hist: List<Pair<String, String>>, screen: String?, ai: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val h = hist.takeLast(12)
        h.forEachIndexed { idx, (role, text) ->
            val t = if (idx == h.lastIndex && role == "user" && screen != null) "$text\n\nSCREEN:\n$screen" else text
            val r = if (role == "user") "user" else ai
            if (out.isNotEmpty() && out.last().first == r) out[out.lastIndex] = r to (out.last().second + "\n" + t) else out.add(r to t)
        }
        if (out.isNotEmpty() && out.first().first != "user") out.removeAt(0)
        return out
    }

    private fun post(url: String, headers: Map<String, String>, body: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 60000
        c.setRequestProperty("Content-Type", "application/json")
        for ((k, v) in headers) c.setRequestProperty(k, v)
        c.outputStream.use { it.write(body.toByteArray()) }
        val ok = c.responseCode in 200..299
        val txt = (if (ok) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        if (!ok) {
            val msg = try { JSONObject(txt).getJSONObject("error").getString("message") } catch (e: Exception) { try { JSONObject(txt).getString("message") } catch (e2: Exception) { "HTTP " + c.responseCode } }
            throw HttpErr(c.responseCode, msg)
        }
        return txt
    }

    fun ask(c: Cfg, hist: List<Pair<String, String>>, screen: String?, known: String = "", friendly: Boolean = true, autosend: Boolean = true, wav: ByteArray? = null): String {
        var model = c.model; var last: Exception? = null
        for (attempt in 0 until 4) {
            try { return call(c, model, hist, screen, known, friendly, autosend, wav) }
            catch (e: HttpErr) {
                last = e
                if (model != c.model && e.code in listOf(400, 404)) { model = c.model; Thread.sleep(1200L * (attempt + 1)) }
                else if (e.code in listOf(429, 500, 502, 503, 504)) {
                    if (attempt == 1 && c.prov.fallback.isNotEmpty() && model != c.prov.fallback) model = c.prov.fallback
                    Thread.sleep(1200L * (attempt + 1))
                } else throw e
            }
        }
        throw last ?: Exception("The AI is busy")
    }

    private fun call(c: Cfg, model: String, hist: List<Pair<String, String>>, screen: String?, known: String, friendly: Boolean, autosend: Boolean, wav: ByteArray?): String {
        val sys = system(known, friendly, autosend)
        when (c.prov.kind) {
            "gemini" -> {
                val t = turns(hist, screen, "model"); val contents = JSONArray()
                t.forEachIndexed { i, (role, text) ->
                    val parts = JSONArray()
                    if (wav != null && i == t.lastIndex) parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", Base64.encodeToString(wav, Base64.NO_WRAP))))
                    parts.put(JSONObject().put("text", if (wav != null && i == t.lastIndex) "(The user's voice message is the audio clip.)" else text))
                    contents.put(JSONObject().put("role", role).put("parts", parts))
                }
                if (wav != null && t.isEmpty()) contents.put(JSONObject().put("role", "user").put("parts", JSONArray()
                    .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", Base64.encodeToString(wav, Base64.NO_WRAP))))))
                val body = JSONObject().put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                    .put("contents", contents).put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
                val r = post(c.base.trimEnd('/') + "/models/" + model + ":generateContent", mapOf("x-goog-api-key" to c.key.trim()), body.toString())
                return JSONObject(r).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            }
            "anthropic" -> {
                if (wav != null) throw Exception("This provider cannot hear audio")
                val msgs = JSONArray(); for ((r, t) in turns(hist, screen, "assistant")) msgs.put(JSONObject().put("role", r).put("content", t))
                val body = JSONObject().put("model", model).put("max_tokens", 1024).put("system", sys).put("messages", msgs)
                val r = post(c.base.trimEnd('/') + "/messages", mapOf("x-api-key" to c.key.trim(), "anthropic-version" to "2023-06-01"), body.toString())
                val arr = JSONObject(r).getJSONArray("content"); val sb = StringBuilder()
                for (i in 0 until arr.length()) if (arr.getJSONObject(i).optString("type") == "text") sb.append(arr.getJSONObject(i).getString("text"))
                return sb.toString()
            }
            else -> {
                if (wav != null) throw Exception("This provider cannot hear audio")
                if (c.base.isEmpty()) throw Exception("Enter the Base URL for this provider in Settings")
                val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", sys))
                for ((r, t) in turns(hist, screen, "assistant")) msgs.put(JSONObject().put("role", r).put("content", t))
                val body = JSONObject().put("model", model).put("messages", msgs)
                val r = post(c.base.trimEnd('/') + "/chat/completions", mapOf("Authorization" to "Bearer " + c.key.trim()), body.toString())
                return JSONObject(r).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            }
        }
    }

    /** Speech to text for OpenAI-compatible providers that offer Whisper (OpenAI, Groq). */
    fun transcribe(c: Cfg, wav: ByteArray): String {
        val b = "----jarvis" + System.nanoTime()
        val out = ByteArrayOutputStream()
        fun field(n: String, v: String) { out.write(("--$b\r\nContent-Disposition: form-data; name=\"$n\"\r\n\r\n$v\r\n").toByteArray()) }
        field("model", c.prov.stt); field("response_format", "json")
        out.write(("--$b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.wav\"\r\nContent-Type: audio/wav\r\n\r\n").toByteArray())
        out.write(wav); out.write(("\r\n--$b--\r\n").toByteArray())
        val u = URL(c.base.trimEnd('/') + "/audio/transcriptions").openConnection() as HttpURLConnection
        u.requestMethod = "POST"; u.doOutput = true; u.connectTimeout = 15000; u.readTimeout = 60000
        u.setRequestProperty("Authorization", "Bearer " + c.key.trim()); u.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
        u.outputStream.use { it.write(out.toByteArray()) }
        val ok = u.responseCode in 200..299
        val txt = (if (ok) u.inputStream else u.errorStream)?.bufferedReader()?.readText() ?: ""
        if (!ok) throw HttpErr(u.responseCode, try { JSONObject(txt).getJSONObject("error").getString("message") } catch (e: Exception) { "HTTP " + u.responseCode })
        return JSONObject(txt).optString("text", "")
    }

    /** Pulls the JSON object out of a model reply even if it is wrapped in text or code fences. */
    fun parse(raw: String): JSONObject? {
        val a = raw.indexOf('{'); val z = raw.lastIndexOf('}')
        if (a < 0 || z <= a) return null
        return try { JSONObject(raw.substring(a, z + 1)) } catch (e: Exception) { null }
    }
}
