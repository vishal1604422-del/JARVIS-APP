package com.vishu.jarvis2

import android.content.Context
import org.json.package com.vishu.jarvis2

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Routines / macros: a name + a list of voice commands.
 * Say the name (e.g. "good morning") and all commands run one after another.
 * Create one by voice: "routine banao subah jisme time batao phir torch on karo"
 */
object JarvisRoutines {

    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("jarvis_routines", Context.MODE_PRIVATE)

    private fun save(ctx: Context, o: JSONObject) {
        sp(ctx).edit().putString("r", o.toString()).apply()
    }

    private fun all(ctx: Context): JSONObject {
        val s = sp(ctx).getString("r", null)
        if (s != null) {
            try { return JSONObject(s) } catch (e: Exception) { }
        }
        val d = JSONObject()
        d.put("good morning", JSONArray(listOf("टाइम बताओ", "तारीख बताओ", "battery kitni hai", "notification padho")))
        d.put("good night", JSONArray(listOf("volume 20", "do not disturb on")))
        save(ctx, d)
        return d
    }

    fun names(ctx: Context): List<String> = all(ctx).keys().asSequence().toList()

    fun describe(ctx: Context): String {
        val n = names(ctx)
        return if (n.isEmpty()) "कोई रूटीन नहीं है" else "आपके रूटीन: " + n.joinToString(", ")
    }

    /** Handles "routine banao ..." and "routine hatao ...". Returns a reply, or null if not about routines. */
    fun parseCreate(ctx: Context, t: String): String? {
        val rm = Regex("^(?:routine|रूटीन|macro|मैक्रो)\\s+(?:hatao|delete|remove|हटाओ)\\s+(.+)$").find(t)
        if (rm != null) {
            val o = all(ctx)
            val n = rm.groupValues[1].trim()
            return if (o.has(n)) {
                o.remove(n)
                save(ctx, o)
                "रूटीन '$n' हटा दिया"
            } else {
                "'$n' नाम का रूटीन नहीं मिला"
            }
        }

        val m = Regex(
            "^(?:routine|रूटीन|macro|मैक्रो)\\s+(?:banao|bana|add|save|बनाओ|बना)\\s+(.+?)\\s+(?:jisme|jismein|जिसमें|that|which)\\s+(.+)$"
        ).find(t) ?: return null

        val name = m.groupValues[1].trim()
        val cmds = m.groupValues[2]
            .split(Regex("\\s+(?:phir|fir|फिर|then|aur|और)\\s+|\\s*,\\s*"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (name.isEmpty() || cmds.isEmpty()) return "रूटीन में कौन से काम डालूँ?"

        val o = all(ctx)
        o.put(name, JSONArray(cmds))
        save(ctx, o)
        return "रूटीन '$name' बन गया, इसमें ${cmds.size} काम हैं"
    }

    /** If the spoken text contains a routine name, returns that name. */
    fun findByText(ctx: Context, t: String): String? {
        if (Regex("(?:banao|bana|add|save|hatao|delete|remove|बनाओ|हटाओ)").containsMatchIn(t)) return null
        return names(ctx).firstOrNull { it.length >= 3 && t.contains(it.lowercase()) }
    }

    /** Starts the routine in the background. The final result goes to PhoneCommands.onAsyncReply. */
    fun run(ctx: Context, name: String): String {
        val app = ctx.applicationContext
        val cmds: List<String> = try {
            val a = all(app).getJSONArray(name)
            (0 until a.length()).map { a.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
        if (cmds.isEmpty()) return "रूटीन '$name' खाली है"

        Thread {
            val out = ArrayList<String>()
            for (c in cmds) {
                if (c.lowercase().contains(name.lowercase())) continue   // never call itself
                val r = try { PhoneCommands.run(app, c) } catch (e: Exception) { null }
                if (!r.isNullOrBlank()) out.add(r)
                Thread.sleep(1200)
            }
            if (out.isNotEmpty()) PhoneCommands.onAsyncReply?.invoke(out.joinToString(". "))
        }.start()
        return "रूटीन '$name' शुरू कर रहा हूँ"
    }
}JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * Voice-triggered routines for JARVIS.
 *
 * Public API intentionally matches PhoneCommands.kt:
 *   parseCreate(ctx, spokenText): String?
 *   describe(ctx): String
 *   findByText(ctx, spokenText): Routine?
 *   run(ctx, routine): String
 *
 * A routine stores a trigger phrase and a normal PhoneCommands command. It runs locally;
 * it does not create background schedules or silently perform an action at a later time.
 */
object JarvisRoutines {
    private const val PREFS_NAME = "jarvis_routines_store_v1"
    private const val KEY_ROUTINES = "routines_json"
    private const val MAX_ROUTINES = 50
    private const val MAX_NAME = 40
    private const val MAX_TRIGGER = 90
    private const val MAX_ACTION = 180

    private val lock = Any()
    private val activeRoutineIds = ThreadLocal.withInitial { mutableSetOf<String>() }

    data class Routine(
        val id: String,
        val name: String,
        val trigger: String,
        val action: String,
        val createdAt: Long
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[.,?!:;।]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun clean(value: String, maxLength: Int): String =
        value.replace(Regex("\\s+"), " ").trim().take(maxLength)

    private fun readAll(context: Context): List<Routine> {
        val raw = prefs(context).getString(KEY_ROUTINES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val routines = mutableListOf<Routine>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id", "").trim()
                val name = clean(item.optString("name", ""), MAX_NAME)
                val trigger = clean(item.optString("trigger", ""), MAX_TRIGGER)
                val action = clean(item.optString("action", ""), MAX_ACTION)
                val createdAt = item.optLong("createdAt", 0L)
                if (id.isBlank() || name.isBlank() || trigger.isBlank() || action.isBlank()) continue
                routines.add(Routine(id, name, trigger, action, createdAt))
            }
            routines.takeLast(MAX_ROUTINES)
        } catch (_: Exception) {
            // A damaged saved list should not crash normal phone commands.
            emptyList()
        }
    }

    private fun saveAll(context: Context, routines: List<Routine>) {
        val array = JSONArray()
        routines.takeLast(MAX_ROUTINES).forEach { routine ->
            array.put(
                JSONObject()
                    .put("id", routine.id)
                    .put("name", routine.name)
                    .put("trigger", routine.trigger)
                    .put("action", routine.action)
                    .put("createdAt", routine.createdAt)
            )
        }
        prefs(context).edit().putString(KEY_ROUTINES, array.toString()).apply()
    }

    /**
     * Creates or removes a routine when a recognized routine-management phrase is spoken.
     * Returns null for ordinary speech so PhoneCommands can continue to other handlers.
     */
    fun parseCreate(context: Context, spokenText: String): String? {
        val text = normalize(spokenText)
        if (text.isBlank()) return null

        val deletePrefixes = listOf(
            "delete routine ", "remove routine ", "routine delete ", "routine hatao ",
            "routine hata do ", "रूटीन हटाओ ", "रूटीन मिटाओ "
        )
        val deletePrefix = deletePrefixes.firstOrNull { text.startsWith(it) }
        if (deletePrefix != null) {
            val name = clean(text.removePrefix(deletePrefix), MAX_NAME)
            if (name.isBlank()) return "कौन सा रूटीन हटाऊँ?"
            return deleteByName(context, name)
        }

        val createPrefixes = listOf(
            "naya routine banao ", "new routine banao ", "नया रूटीन बनाओ ",
            "routine banao ", "रूटीन बनाओ ", "create routine ", "make routine ", "add routine "
        )
        val prefix = createPrefixes.firstOrNull { text.startsWith(it) } ?: return null
        val details = text.removePrefix(prefix).trim()
        if (details.isBlank()) return createHelp()

        val parsed = parseRoutineDetails(details) ?: return createHelp()
        val name = clean(parsed.first, MAX_NAME)
            .removePrefix("named ")
            .removePrefix("name ")
            .trim()
        val trigger = clean(parsed.second, MAX_TRIGGER)
        val action = clean(parsed.third, MAX_ACTION)

        if (name.length < 2 || trigger.length < 2 || action.length < 2) return createHelp()
        if (normalize(trigger) == normalize(action)) {
            return "ट्रिगर और उसका command अलग रखो, ताकि रूटीन बार-बार खुद न चले।"
        }

        synchronized(lock) {
            val current = readAll(context).toMutableList()
            val duplicateIndex = current.indexOfFirst {
                it.name.equals(name, ignoreCase = true) || normalize(it.trigger) == normalize(trigger)
            }
            val routine = Routine(
                id = if (duplicateIndex >= 0) current[duplicateIndex].id else UUID.randomUUID().toString(),
                name = name,
                trigger = trigger,
                action = action,
                createdAt = System.currentTimeMillis()
            )
            if (duplicateIndex >= 0) {
                current[duplicateIndex] = routine
                saveAll(context, current)
                return "रूटीन '$name' अपडेट कर दिया। इसे चलाने के लिए '$trigger' बोलो।"
            }
            if (current.size >= MAX_ROUTINES) {
                return "अभी अधिकतम $MAX_ROUTINES रूटीन सेव हो सकते हैं। पहले कोई पुराना रूटीन हटाओ।"
            }
            current.add(routine)
            saveAll(context, current)
        }
        return "रूटीन '$name' सेव कर दिया। इसे चलाने के लिए '$trigger' बोलो।"
    }

    /** Lists saved routines in a concise form suitable for text-to-speech. */
    fun describe(context: Context): String {
        val list = synchronized(lock) { readAll(context) }
        if (list.isEmpty()) return "अभी कोई रूटीन सेव नहीं है।"
        return buildString {
            append("आपके ")
            append(list.size)
            append(" रूटीन हैं: ")
            append(
                list.mapIndexed { index, routine ->
                    "${index + 1}. ${routine.name}; बोलो '${routine.trigger}'"
                }.joinToString("। ")
            )
        }
    }

    /** Finds the strongest trigger match. Short accidental partial matches are rejected. */
    fun findByText(context: Context, spokenText: String): Routine? {
        val query = normalize(spokenText)
        if (query.length < 3) return null

        val list = synchronized(lock) { readAll(context) }
        var best: Routine? = null
        var bestScore = 0
        for (routine in list) {
            val trigger = normalize(routine.trigger)
            if (trigger.isBlank()) continue

            val score = when {
                query == trigger -> 1000 + trigger.length
                query.contains(trigger) -> 900 + trigger.length
                trigger.contains(query) && query.length >= 6 -> 500 + query.length
                else -> tokenOverlapScore(query, trigger)
            }
            if (score > bestScore) {
                bestScore = score
                best = routine
            }
        }

        // Token overlap is only a fallback for slightly different speech recognition output.
        return if (bestScore >= 500) best else null
    }

    /** Executes the stored command through the same dispatcher used by normal phone commands. */
    fun run(context: Context, routine: Routine): String {
        val stack = activeRoutineIds.get()
        if (!stack.add(routine.id)) {
            return "इस रूटीन में loop बन रहा है, इसलिए इसे चलने से रोक दिया।"
        }

        return try {
            val response = PhoneCommands.run(context.applicationContext, routine.action)
            if (response.isNullOrBlank()) {
                "रूटीन '${routine.name}' मिला, लेकिन इसका command समझ नहीं आया।"
            } else {
                "${routine.name}: $response"
            }
        } catch (_: Exception) {
            "रूटीन '${routine.name}' चलाते समय समस्या आई।"
        } finally {
            stack.remove(routine.id)
            if (stack.isEmpty()) activeRoutineIds.remove()
        }
    }

    /** Optional helper for a future 'all routines clear' command. */
    fun clearAll(context: Context) {
        synchronized(lock) {
            prefs(context).edit().remove(KEY_ROUTINES).apply()
        }
    }

    private fun deleteByName(context: Context, name: String): String {
        synchronized(lock) {
            val current = readAll(context).toMutableList()
            val index = current.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            if (index < 0) return "'$name' नाम का रूटीन नहीं मिला।"
            current.removeAt(index)
            saveAll(context, current)
        }
        return "रूटीन '$name' हटा दिया।"
    }

    private fun parseRoutineDetails(details: String): Triple<String, String, String>? {
        // Hindi/Roman Hindi: morning jab main good morning bolu to YouTube kholo
        val hindiStyle = Regex(
            "^(.+?)\\s+jab\\s+(?:main\\s+|mai\\s+)?(.+?)\\s+(?:bolu|boloon|bolun|kahun|kahoon)\\s+to\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(details)
        if (hindiStyle != null) {
            return Triple(hindiStyle.groupValues[1], hindiStyle.groupValues[2], hindiStyle.groupValues[3])
        }

        val devanagariStyle = Regex(
            "^(.+?)\\s+जब\\s+(?:मैं\\s+)?(.+?)\\s+(?:बोलूँ|बोलूं|बोलु|कहूँ|कहूं)\\s+तो\\s+(.+)$"
        ).find(details)
        if (devanagariStyle != null) {
            return Triple(devanagariStyle.groupValues[1], devanagariStyle.groupValues[2], devanagariStyle.groupValues[3])
        }

        // English: study when I say start study then open YouTube
        val englishStyle = Regex(
            "^(.+?)\\s+when\\s+(?:i\\s+)?say\\s+(.+?)\\s+then\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(details)
        if (englishStyle != null) {
            return Triple(englishStyle.groupValues[1], englishStyle.groupValues[2], englishStyle.groupValues[3])
        }
        return null
    }

    private fun tokenOverlapScore(first: String, second: String): Int {
        val a = first.split(' ').filter { it.length >= 3 }.toSet()
        val b = second.split(' ').filter { it.length >= 3 }.toSet()
        if (a.isEmpty() || b.isEmpty()) return 0
        val common = a.intersect(b).size
        if (common < 2) return 0
        val ratio = common.toDouble() / maxOf(a.size, b.size).toDouble()
        return if (ratio >= 0.75) 500 + common * 10 else 0
    }

    private fun createHelp(): String =
        "रूटीन ऐसे बनाओ: 'रूटीन बनाओ सुबह जब मैं गुड मॉर्निंग बोलूँ तो YouTube खोलो'।"
}

