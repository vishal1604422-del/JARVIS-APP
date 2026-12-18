package com.vishu.jarvis2

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Small on-device memory: facts about the user + the last few chat turns.
 * Add JarvisMemory.promptContext(ctx) to every AI request so JARVIS remembers.
 */
object JarvisMemory {
    private const val PREF = "jarvis_memory"
    private const val FACTS = "facts"
    private const val TURNS = "turns"
    private const val MAX_TURNS = 12
    private const val MAX_FACTS = 60
    private const val ENABLED = "memory_enabled"

    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(ENABLED, true)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(ENABLED, enabled).apply()
    }

    fun factCount(ctx: Context): Int = readFacts(ctx).length()

    fun clearTurns(ctx: Context) {
        sp(ctx).edit().remove(TURNS).apply()
    }

    private fun readFacts(ctx: Context): JSONObject =
        try { JSONObject(sp(ctx).getString(FACTS, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    fun remember(ctx: Context, key: String, value: String) {
        if (key.isBlank() || value.isBlank()) return
        val o = readFacts(ctx)
        o.put(key.trim().take(40), value.trim().take(200))
        while (o.length() > MAX_FACTS) o.remove(o.keys().next())
        sp(ctx).edit().putString(FACTS, o.toString()).apply()
    }

    fun forget(ctx: Context, key: String) {
        val o = readFacts(ctx)
        o.remove(key.trim())
        sp(ctx).edit().putString(FACTS, o.toString()).apply()
    }

    fun clearAll(ctx: Context) {
        sp(ctx).edit().clear().apply()
    }

    fun facts(ctx: Context): Map<String, String> {
        val o = readFacts(ctx)
        val m = LinkedHashMap<String, String>()
        for (k in o.keys()) m[k] = o.optString(k)
        return m
    }

    fun addTurn(ctx: Context, user: String, ai: String) {
        val old = try { JSONArray(sp(ctx).getString(TURNS, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        val all = ArrayList<JSONObject>()
        for (i in 0 until old.length()) old.optJSONObject(i)?.let { all.add(it) }
        all.add(JSONObject().put("u", user.take(300)).put("a", ai.take(300)))
        val arr = JSONArray()
        all.takeLast(MAX_TURNS).forEach { arr.put(it) }
        sp(ctx).edit().putString(TURNS, arr.toString()).apply()
    }

    /** Text block to put at the start of every AI prompt. */
    fun promptContext(ctx: Context): String {
        val sb = StringBuilder()
        val f = facts(ctx)
        if (f.isNotEmpty()) {
            sb.append("Known about the user:\n")
            f.forEach { (k, v) -> sb.append("- ").append(k).append(": ").append(v).append('\n') }
        }
        val arr = try { JSONArray(sp(ctx).getString(TURNS, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        if (arr.length() > 0) {
            sb.append("Recent conversation:\n")
            for (i in maxOf(0, arr.length() - 6) until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                sb.append("User: ").append(t.optString("u")).append('\n')
                sb.append("Jarvis: ").append(t.optString("a")).append('\n')
            }
        }
        return sb.toString()
    }

    private val nameRe = Regex("(?i)(?:mera naam|mera nam|my name is|मेरा नाम)\\s+([\\p{L}\\p{M}]+)")
    private val noteRe = Regex("(?i)(?:yaad rakho|yaad rakhna|remember that|remember|याद रखो|याद रखना)\\s+(.+)")

    /** Picks up "mera naam X hai" and "yaad rakho ..." from what the user said. Returns true if saved. */
    fun learnFrom(ctx: Context, text: String): Boolean {
        var saved = false
        nameRe.find(text)?.let { remember(ctx, "user_name", it.groupValues[1]); saved = true }
        noteRe.find(text)?.let {
            remember(ctx, "note_" + (facts(ctx).size + 1), it.groupValues[1])
            saved = true
        }
        return saved
    }
}
