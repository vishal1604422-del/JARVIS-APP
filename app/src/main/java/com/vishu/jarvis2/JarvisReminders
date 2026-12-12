package com.vishu.jarvis2

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Understands spoken times: "kal subah 8 baje", "10 minute baad", "roz raat 9 baje", "har somvar", "har 2 ghante". */
object TimeParser {
    /** repeat: "none", "daily", "weekly", "yearly" or "interval:<minutes>" */
    class Result(val atMillis: Long, val repeat: String, val rest: String)

    private val weekdays = mapOf(
        "somvar" to 2, "सोमवार" to 2, "monday" to 2, "mangalvar" to 3, "मंगलवार" to 3, "tuesday" to 3,
        "budhvar" to 4, "बुधवार" to 4, "wednesday" to 4, "guruvar" to 5, "veervar" to 5, "गुरुवार" to 5,
        "वीरवार" to 5, "thursday" to 5, "shukravar" to 6, "शुक्रवार" to 6, "friday" to 6,
        "shanivar" to 7, "शनिवार" to 7, "saturday" to 7, "ravivar" to 1, "itwar" to 1, "रविवार" to 1, "sunday" to 1
    )

    val months = mapOf(
        "january" to 1, "jan" to 1, "जनवरी" to 1, "february" to 2, "feb" to 2, "फरवरी" to 2,
        "march" to 3, "mar" to 3, "मार्च" to 3, "april" to 4, "apr" to 4, "अप्रैल" to 4,
        "may" to 5, "मई" to 5, "june" to 6, "jun" to 6, "जून" to 6, "july" to 7, "jul" to 7, "जुलाई" to 7,
        "august" to 8, "aug" to 8, "अगस्त" to 8, "september" to 9, "sept" to 9, "sep" to 9, "सितंबर" to 9,
        "october" to 10, "oct" to 10, "अक्टूबर" to 10, "november" to 11, "nov" to 11, "नवंबर" to 11,
        "december" to 12, "dec" to 12, "दिसंबर" to 12
    )

    /** Regex piece that matches any month word (longest words first). */
    val monthRe: String = months.keys.sortedByDescending { it.length }.joinToString("|")

    private val weekdayRe = weekdays.keys.sortedByDescending { it.length }.joinToString("|")

    private val noise = setOf(
        "mujhe", "ko", "ka", "ki", "ke", "kal", "aaj", "parso", "subah", "shaam", "sham", "raat", "dopahar", "roz",
        "rozana", "har", "din", "yaad", "dilao", "dilana", "dila", "do", "remind", "me", "reminder", "set", "karo",
        "kar", "lagao", "laga", "baje", "baad", "bata", "dena", "dijiye", "at", "on", "to", "please", "jaldi",
        "सुबह", "शाम", "रात", "दोपहर", "कल", "आज", "परसों", "रोज", "रोजाना", "हर", "दिन", "याद", "दिलाओ",
        "दिलाना", "दिला", "दो", "मुझे", "को", "करो", "कर", "बजे", "बाद", "का", "की", "के", "लगाओ", "रिमाइंडर",
        "ek", "एक", "ye", "ये", "ki", "daily", "every"
    ) + weekdays.keys

    private fun clean(s: String): String =
        s.split(' ').filter { it.isNotEmpty() && it !in noise }.joinToString(" ").trim()

    private fun isHour(u: String) = u.startsWith("gh") || u.startsWith("hour") || u.startsWith("घंट")

    fun parse(input: String, now: Long = System.currentTimeMillis()): Result? {
        val t = input.replace("\u093C", "").replace(Regex("\\s+"), " ").trim()

        // 1. every N minutes / hours
        val iv = Regex("(?:^|\\s)(?:har|every|हर)\\s*(\\d+)?\\s*(minute|min|मिनट|ghante|ghanta|hour|घंटे|घंटा)").find(t)
        if (iv != null) {
            val n = iv.groupValues[1].toIntOrNull() ?: 1
            val mins = if (isHour(iv.groupValues[2])) n * 60 else n
            if (mins < 1) return null
            return Result(now + mins * 60000L, "interval:$mins", clean(t.replace(iv.value, " ")))
        }

        // 2. after N minutes / hours / days
        val rel = Regex("(\\d+(?:\\.\\d+)?|aadha|आधा|dedh|डेढ|dhai|ढाई)\\s*(minute|min|मिनट|ghante|ghanta|hour|घंटे|घंटा|din|दिन)\\s*(?:baad|बाद)").find(t)
        if (rel != null) {
            val w = rel.groupValues[1]
            val n = when (w) {
                "aadha", "आधा" -> 0.5
                "dedh", "डेढ" -> 1.5
                "dhai", "ढाई" -> 2.5
                else -> w.toDoubleOrNull() ?: return null
            }
            val u = rel.groupValues[2]
            val unit = if (isHour(u)) 60.0 else if (u == "din" || u == "दिन") 1440.0 else 1.0
            val ms = (n * unit * 60000.0).toLong()
            if (ms < 30000L) return null
            return Result(now + ms, "none", clean(t.replace(rel.value, " ")))
        }

        // 3. a clock time on some day
        var repeat = "none"
        var dayOffset = -1
        var weekday = -1
        var rest = " $t "

        if (Regex("(?:^|\\s)(?:roz|rozana|daily|every day|har din|हर दिन|रोज|रोजाना)(?:\\s|$)").containsMatchIn(t)) repeat = "daily"

        val wk = Regex("(?:^|\\s)(har|हर)?\\s*($weekdayRe)").find(t)
        if (wk != null) {
            weekday = weekdays[wk.groupValues[2]] ?: -1
            if (wk.groupValues[1].isNotEmpty()) repeat = "weekly"
            rest = rest.replace(wk.value, " ")
        }
        val words = t.split(' ')
        if (weekday < 0) {
            if (words.any { it == "parso" || it == "परसों" }) dayOffset = 2
            else if (words.any { it == "kal" || it == "कल" }) dayOffset = 1
            else if (words.any { it == "aaj" || it == "आज" }) dayOffset = 0
        }

        var hour = -1
        var minute = 0
        var ampm = ""
        val m1 = Regex("(\\d{1,2}):(\\d{2})\\s*(am|pm)?").find(t)
        val m2 = Regex("(\\d{1,2})\\s*(baje|बजे|am|pm)").find(t)
        if (m1 != null) {
            hour = m1.groupValues[1].toInt()
            minute = m1.groupValues[2].toInt()
            ampm = m1.groupValues[3]
            rest = rest.replace(m1.value, " ")
        } else if (m2 != null) {
            hour = m2.groupValues[1].toInt()
            val u = m2.groupValues[2]
            if (u == "am" || u == "pm") ampm = u
            rest = rest.replace(m2.value, " ")
        }
        if (hour > 23 || minute > 59) return null

        val morning = words.any { it == "subah" || it == "सुबह" }
        val noon = words.any { it == "dopahar" || it == "दोपहर" }
        val evening = words.any { it == "shaam" || it == "sham" || it == "शाम" }
        val night = words.any { it == "raat" || it == "रात" }
        val hasPart = morning || noon || evening || night

        if (hour < 0) {
            if (hasPart) {
                hour = if (morning) 8 else if (noon) 13 else if (evening) 18 else 21
            } else if (dayOffset >= 0 || weekday >= 0 || repeat != "none") {
                hour = 9
            } else {
                return null
            }
        } else {
            val pm = ampm == "pm" || evening || (noon && hour in 1..6) || (night && hour in 6..11)
            val am = ampm == "am" || morning
            if (pm && hour < 12) hour += 12
            if (am && hour == 12) hour = 0
            if (night && hour == 12) hour = 0
        }

        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, hour)
        c.set(Calendar.MINUTE, minute)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (weekday > 0) {
            c.add(Calendar.DAY_OF_YEAR, (weekday - c.get(Calendar.DAY_OF_WEEK) + 7) % 7)
            if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 7)
        } else if (dayOffset >= 0) {
            c.add(Calendar.DAY_OF_YEAR, dayOffset)
        } else if (c.timeInMillis <= now) {
            c.add(Calendar.DAY_OF_YEAR, 1)
        }
        return Result(c.timeInMillis, repeat, clean(rest))
    }

    /** Next 9:00 AM that falls on day/month (used for birthdays). */
    fun nextYearly(day: Int, month: Int, hour: Int = 9, now: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.MONTH, month - 1)
        c.set(Calendar.DAY_OF_MONTH, day)
        c.set(Calendar.HOUR_OF_DAY, hour)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now) c.add(Calendar.YEAR, 1)
        return c.timeInMillis
    }
}

/**
 * Real reminders. They ring even if the app is closed, speak aloud, and come back after a restart.
 * kind: "text", "routine", "briefing", "todos", "spend", "birthday"
 */
object JarvisReminders {
    const val ACTION_FIRE = "com.vishu.jarvis2.REMINDER_FIRE"
    const val ACTION_SNOOZE = "com.vishu.jarvis2.REMINDER_SNOOZE"
    const val ACTION_DONE = "com.vishu.jarvis2.REMINDER_DONE"
    private const val CHANNEL = "jarvis_reminders"
    private const val NOTE_ID = 4242

    class Item(
        val id: Long,
        val text: String,
        val at: Long,
        val repeat: String,
        val kind: String,
        val arg: String
    )

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("jarvis_reminders", Context.MODE_PRIVATE)

    private fun read(ctx: Context): JSONArray =
        try { JSONArray(sp(ctx).getString("items", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }

    private fun write(ctx: Context, items: List<Item>) {
        val a = JSONArray()
        for (it in items) {
            a.put(
                JSONObject().put("id", it.id).put("text", it.text).put("at", it.at)
                    .put("repeat", it.repeat).put("kind", it.kind).put("arg", it.arg)
            )
        }
        sp(ctx).edit().putString("items", a.toString()).apply()
    }

    fun all(ctx: Context): List<Item> {
        val a = read(ctx)
        val out = ArrayList<Item>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            out.add(
                Item(
                    o.optLong("id"), o.optString("text"), o.optLong("at"),
                    o.optString("repeat", "none"), o.optString("kind", "text"), o.optString("arg", "")
                )
            )
        }
        return out.sortedBy { it.at }
    }

    fun add(ctx: Context, text: String, at: Long, repeat: String, kind: String = "text", arg: String = ""): Item {
        val app = ctx.applicationContext
        val id = System.currentTimeMillis() * 10 + (all(app).size % 10)
        val item = Item(id, text, at, repeat, kind, arg)
        write(app, all(app) + item)
        schedule(app, item)
        return item
    }

    fun remove(ctx: Context, id: Long): Boolean {
        val app = ctx.applicationContext
        val list = all(app)
        val target = list.firstOrNull { it.id == id } ?: return false
        cancel(app, target)
        write(app, list.filter { it.id != id })
        return true
    }

    fun removeKind(ctx: Context, kind: String): Int {
        val app = ctx.applicationContext
        val list = all(app)
        val gone = list.filter { it.kind == kind }
        gone.forEach { cancel(app, it) }
        write(app, list.filter { it.kind != kind })
        return gone.size
    }

    fun clear(ctx: Context): Int {
        val app = ctx.applicationContext
        val list = all(app)
        list.forEach { cancel(app, it) }
        write(app, emptyList())
        return list.size
    }

    // ---------------------------------------------------------------- alarms

    private fun pending(ctx: Context, id: Long): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE).putExtra("id", id)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(ctx, (id % 1000000007L).toInt(), i, flags)
    }

    fun canExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun schedule(ctx: Context, item: Item) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(ctx, item.id)
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, item.at, pi)
            }
        } catch (e: Exception) {
            try { am.set(AlarmManager.RTC_WAKEUP, item.at, pi) } catch (e2: Exception) { }
        }
    }

    private fun cancel(ctx: Context, item: Item) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(ctx, item.id))
    }

    /** After a restart or an app update every alarm is gone, so they are set again. */
    fun rescheduleAll(ctx: Context) {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        val list = all(app).map { advanceIfPast(it, now) }
        write(app, list.filterNotNull())
        list.filterNotNull().forEach { schedule(app, it) }
    }

    private fun advanceIfPast(it: Item, now: Long): Item? {
        if (it.at > now) return it
        if (it.repeat == "none") return if (now - it.at < 3600000L) Item(it.id, it.text, now + 5000L, "none", it.kind, it.arg) else null
        val next = nextTime(it.at, it.repeat, now)
        return Item(it.id, it.text, next, it.repeat, it.kind, it.arg)
    }

    private fun nextTime(at: Long, repeat: String, now: Long): Long {
        var t = at
        if (repeat.startsWith("interval:")) {
            val ms = (repeat.removePrefix("interval:").toLongOrNull() ?: 60L) * 60000L
            while (t <= now) t += ms
            return t
        }
        val c = Calendar.getInstance()
        c.timeInMillis = t
        var guard = 0
        while (c.timeInMillis <= now && guard < 4000) {
            when (repeat) {
                "daily" -> c.add(Calendar.DAY_OF_YEAR, 1)
                "weekly" -> c.add(Calendar.DAY_OF_YEAR, 7)
                "yearly" -> c.add(Calendar.YEAR, 1)
                else -> return now + 60000L
            }
            guard++
        }
        return c.timeInMillis
    }

    // ---------------------------------------------------------------- when a reminder rings

    fun fire(ctx: Context, id: Long) {
        val app = ctx.applicationContext
        val list = all(app)
        val item = list.firstOrNull { it.id == id } ?: return
        val now = System.currentTimeMillis()

        // next time, or remove
        if (item.repeat == "none") {
            write(app, list.filter { it.id != id })
        } else {
            val next = Item(item.id, item.text, nextTime(item.at, item.repeat, now), item.repeat, item.kind, item.arg)
            write(app, list.map { if (it.id == id) next else it })
            schedule(app, next)
        }
        sp(app).edit().putString("last_text", item.text).putString("last_kind", item.kind).putString("last_arg", item.arg).apply()

        val say: String = try {
            when (item.kind) {
                "routine" -> {
                    JarvisRoutines.run(app, item.arg)
                    "रूटीन ${item.arg} चला रहा हूँ"
                }
                "briefing" -> DailyCommands.briefing(app)
                "todos" -> DailyCommands.todoSummary(app)
                "spend" -> DailyCommands.spendSummary(app)
                else -> "याद दिला रहा हूँ: " + item.text
            }
        } catch (e: Exception) {
            "याद दिला रहा हूँ: " + item.text
        }
        notify(app, say, id)
        if (JarvisVoiceService.running || JarvisVoice.replyOn) {
            try { JarvisVoice.speak(app, say) } catch (e: Exception) { }
        }
    }

    /** Puts the last reminder that rang back after [minutes]. */
    fun snoozeLast(ctx: Context, minutes: Int): String {
        val app = ctx.applicationContext
        val s = sp(app)
        val text = s.getString("last_text", null) ?: return "अभी कोई रिमाइंडर बजा ही नहीं"
        val kind = s.getString("last_kind", "text") ?: "text"
        val arg = s.getString("last_arg", "") ?: ""
        add(app, text, System.currentTimeMillis() + minutes * 60000L, "none", if (kind == "text" || kind == "birthday") "text" else kind, arg)
        return "ठीक है, $minutes मिनट बाद फिर याद दिलाऊँगा"
    }

    @Suppress("DEPRECATION")
    private fun notify(ctx: Context, text: String, id: Long) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val b: Notification.Builder
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "JARVIS रिमाइंडर", NotificationManager.IMPORTANCE_HIGH))
            b = Notification.Builder(ctx, CHANNEL)
        } else {
            b = Notification.Builder(ctx)
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), flags)
        val snooze = PendingIntent.getBroadcast(
            ctx, 2, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_SNOOZE).putExtra("id", id), flags
        )
        val done = PendingIntent.getBroadcast(
            ctx, 3, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_DONE).putExtra("id", id), flags
        )
        val n = b.setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("JARVIS")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_recent_history, "10 मिनट बाद", snooze)
            .addAction(android.R.drawable.checkbox_on_background, "हो गया", done)
            .build()
        try { nm.notify(NOTE_ID, n) } catch (e: Exception) { }
    }

    fun cancelNotification(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTE_ID)
    }

    // ---------------------------------------------------------------- showing times in words

    fun describe(at: Long, repeat: String): String {
        val now = Calendar.getInstance()
        val t = Calendar.getInstance()
        t.timeInMillis = at
        val time = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(at))
        val sameDay = now.get(Calendar.YEAR) == t.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)
        now.add(Calendar.DAY_OF_YEAR, 1)
        val tomorrow = now.get(Calendar.YEAR) == t.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)
        val day = when {
            sameDay -> "आज"
            tomorrow -> "कल"
            else -> SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(Date(at))
        }
        val rep = when {
            repeat == "daily" -> " (रोज़)"
            repeat == "weekly" -> " (हर हफ़्ते)"
            repeat == "yearly" -> " (हर साल)"
            repeat.startsWith("interval:") -> " (हर ${repeat.removePrefix("interval:")} मिनट)"
            else -> ""
        }
        return "$day $time$rep"
    }
}

/** Receives alarms and the two buttons on the reminder notification. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val id = intent.getLongExtra("id", -1L)
        when (intent.action) {
            JarvisReminders.ACTION_FIRE -> JarvisReminders.fire(app, id)
            JarvisReminders.ACTION_SNOOZE -> {
                JarvisReminders.snoozeLast(app, 10)
                JarvisReminders.cancelNotification(app)
            }
            JarvisReminders.ACTION_DONE -> JarvisReminders.cancelNotification(app)
        }
    }
}

/** Sets all reminders again after the phone restarts or the app is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action
        if (a == Intent.ACTION_BOOT_COMPLETED || a == Intent.ACTION_MY_PACKAGE_REPLACED) {
            JarvisReminders.rescheduleAll(context.applicationContext)
        }
    }
}
