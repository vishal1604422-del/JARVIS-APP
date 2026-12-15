package com.vishu.jarvis2

import android.Manifest
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * Round 3 of phone commands. Same rule as the others: run(ctx, text) returns the reply to speak,
 * or null when the text is not one of these commands.
 */
object PhoneExtra {

    fun run(ctx: Context, t: String): String? =
        tiles(ctx, t) ?: alarms(ctx, t) ?: camera(ctx, t) ?: contacts(ctx, t) ?: calendar(ctx, t)
            ?: scrolling(ctx, t) ?: notifs(ctx, t) ?: files(ctx, t) ?: streamVolume(ctx, t)
            ?: autoBrightness(ctx, t) ?: dates(t) ?: convert(t) ?: money(t) ?: mathMisc(t)

    // ---------------------------------------------------------------- helpers

    private fun has(t: String, vararg k: String) = k.any { t.contains(it) }

    private fun strip(t: String, words: Set<String>) =
        t.split(' ').filter { it.isNotEmpty() && it !in words }.joinToString(" ")

    private fun number(t: String): Int? = Regex("\\d+").find(t)?.value?.toIntOrNull()

    private fun numbers(t: String): List<Double> =
        Regex("\\d+(?:\\.\\d+)?").findAll(t).mapNotNull { it.value.toDoubleOrNull() }.toList()

    private fun fmt(x: Double): String =
        if (x % 1.0 == 0.0) x.toLong().toString() else String.format(Locale.US, "%.2f", x)

    private fun start(ctx: Context, i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    private fun needAccessibility(ctx: Context): String {
        start(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        return "पहले JARVIS का Accessibility चालू करो, सेटिंग खोल दी है"
    }

    private fun bodyOf(t: String, vararg triggers: String): String {
        var end = -1
        var first = Int.MAX_VALUE
        for (k in triggers) {
            val i = t.indexOf(k)
            if (i >= 0) {
                end = maxOf(end, i + k.length)
                first = minOf(first, i)
            }
        }
        if (end < 0) return ""
        val after = t.substring(end).trim()
        return if (after.isNotEmpty()) after else t.substring(0, first).trim()
    }

    // ---------------------------------------------------------------- 1. real on/off switches (quick settings)

    private class Tile(val keys: List<String>, val labels: List<String>, val say: String)

    private val tileList = listOf(
        Tile(listOf("wifi", "wi-fi", "वाईफाई", "वाई-फाई", "वाई फाई"), listOf("Wi-Fi", "Internet", "वाई-फ़ाई"), "WiFi"),
        Tile(listOf("bluetooth", "ब्लूटूथ"), listOf("Bluetooth", "ब्लूटूथ"), "ब्लूटूथ"),
        Tile(listOf("mobile data", "मोबाइल डेटा"), listOf("Mobile data", "Cellular data", "मोबाइल डेटा"), "मोबाइल डेटा"),
        Tile(listOf("hotspot", "हॉटस्पॉट"), listOf("Hotspot", "हॉटस्पॉट"), "हॉटस्पॉट"),
        Tile(listOf("airplane", "flight mode", "एयरप्लेन", "हवाई जहाज"), listOf("Airplane mode", "Flight mode", "Aeroplane mode", "एयरप्लेन मोड"), "एयरप्लेन मोड"),
        Tile(listOf("location", "gps", "लोकेशन"), listOf("Location", "लोकेशन"), "लोकेशन"),
        Tile(listOf("battery saver", "बैटरी सेवर", "power saving"), listOf("Battery Saver", "Power saving", "बैटरी सेवर"), "बैटरी सेवर"),
        Tile(listOf("nfc", "एनएफसी"), listOf("NFC", "एनएफसी"), "NFC"),
        Tile(listOf("dark mode", "dark theme", "डार्क मोड"), listOf("Dark theme", "Dark mode", "डार्क थीम"), "डार्क मोड"),
        Tile(listOf("screen record", "स्क्रीन रिकॉर्ड"), listOf("Screen record", "Screen recorder", "स्क्रीन रिकॉर्ड"), "स्क्रीन रिकॉर्ड"),
        Tile(listOf("night light", "नाइट लाइट", "eye comfort", "reading mode"), listOf("Night Light", "Eye comfort", "Reading mode", "नाइट लाइट"), "नाइट लाइट")
    )

    private val onWords = setOf("on", "ऑन", "chalu", "चालू", "start", "shuru", "शुरू")
    private val offWords = setOf("off", "ऑफ", "band", "बंद", "stop")

    /** "wifi on karo" really switches it, by pulling down Quick Settings and pressing the tile. Needs Accessibility. */
    private fun tiles(ctx: Context, t: String): String? {
        if (has(t, "settings", "सेटिंग", "panel", "पैनल", "kholo", "खोलो")) return null
        val words = t.split(' ')
        val off = words.any { it in offWords }
        val on = words.any { it in onWords }
        if (!on && !off) return null
        val tile = tileList.firstOrNull { tl -> tl.keys.any { t.contains(it) } } ?: return null
        val svc = JarvisService.i ?: return null   // no Accessibility: the settings-page version runs instead
        val wantOn = !off

        Thread {
            svc.global("quick")
            Thread.sleep(1000)
            val node = svc.findNode(tile.labels)
            if (node == null) {
                svc.global("back")
                PhoneCommands.onAsyncReply?.invoke("${tile.say} का बटन नहीं मिला, इसकी सेटिंग खुद खोल लो")
            } else {
                var x: AccessibilityNodeInfo? = node
                while (x != null && !x.isClickable) x = x.parent
                val checked: Boolean? = if (x != null && x.isCheckable) x.isChecked else null
                if (checked == null || checked != wantOn) svc.clickNode(node)
                Thread.sleep(700)
                svc.global("back")
            }
        }.start()
        return if (wantOn) "${tile.say} चालू कर रहा हूँ" else "${tile.say} बंद कर रहा हूँ"
    }

    // ---------------------------------------------------------------- 2. alarms and timers

    private fun alarms(ctx: Context, t: String): String? {
        if (has(t, "alarm cancel", "अलार्म रद्द", "alarm band karo", "अलार्म बंद")) {
            val i = Intent(AlarmClock.ACTION_DISMISS_ALARM)
                .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT)
            if (start(ctx, i)) return "अगला अलार्म बंद कर दिया"
            return if (start(ctx, Intent(AlarmClock.ACTION_SHOW_ALARMS))) "अलार्म की लिस्ट खोल दी" else "अलार्म नहीं मिला"
        }
        if (has(t, "snooze", "स्नूज")) {
            val mins = number(t) ?: 10
            val i = Intent(AlarmClock.ACTION_SNOOZE_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SNOOZE_DURATION, mins)
            return if (start(ctx, i)) "अलार्म $mins मिनट के लिए टाल दिया" else "स्नूज़ नहीं हो पाया"
        }
        if (has(t, "timers dikhao", "टाइमर दिखाओ", "show timers")) {
            return if (start(ctx, Intent(AlarmClock.ACTION_SHOW_TIMERS))) "टाइमर दिखा रहा हूँ" else "नहीं खुला"
        }
        if (has(t, "timer band karo", "timer cancel", "टाइमर रद्द", "टाइमर बंद")) {
            return if (start(ctx, Intent(AlarmClock.ACTION_DISMISS_TIMER))) "टाइमर बंद कर दिया" else "टाइमर बंद नहीं हो पाया"
        }
        return null
    }

    // ---------------------------------------------------------------- 3. camera

    private fun camera(ctx: Context, t: String): String? {
        if (has(t, "front camera", "फ्रंट कैमरा", "selfie", "सेल्फी")) {
            val i = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                .putExtra("android.intent.extras.CAMERA_FACING", 1)
                .putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            return if (start(ctx, i)) "फ्रंट कैमरा खोल दिया" else "कैमरा नहीं खुला"
        }
        return null
    }

    // ---------------------------------------------------------------- 4. contacts

    private val contactNoise = setOf(
        "ka", "ki", "ke", "number", "batao", "kya", "hai", "contact", "copy", "karo", "kar", "का", "की", "के",
        "नंबर", "बताओ", "क्या", "है", "कॉपी", "करो", "कर"
    )

    private fun contacts(ctx: Context, t: String): String? {
        if (has(t, "naya contact", "नया कॉन्टैक्ट", "new contact", "contact save karo", "कॉन्टैक्ट सेव करो")) {
            val digits = t.filter { it.isDigit() }
            val name = strip(
                t.filter { !it.isDigit() },
                setOf("naya", "नया", "new", "contact", "कॉन्टैक्ट", "save", "karo", "सेव", "करो", "banao", "बनाओ", "number", "नंबर", "ka", "का", "naam", "नाम")
            )
            val i = Intent(ContactsContract.Intents.Insert.ACTION)
                .setType(ContactsContract.RawContacts.CONTENT_TYPE)
                .putExtra(ContactsContract.Intents.Insert.NAME, name)
                .putExtra(ContactsContract.Intents.Insert.PHONE, digits)
            return if (start(ctx, i)) "नया contact भरकर खोल दिया, Save दबाओ" else "contact नहीं खुला"
        }
        if (has(t, "kitne contacts", "कितने कॉन्टैक्ट", "contacts count")) {
            if (!ContactResolver.hasPermission(ctx)) return "Contacts की permission दो"
            val n = ctx.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts._ID), null, null, null
            )?.use { it.count } ?: 0
            return "फोन में $n contacts हैं"
        }
        val wantsNumber = has(t, "ka number batao", "का नंबर बताओ", "number kya hai", "नंबर क्या है")
        val wantsCopy = has(t, "number copy karo", "नंबर कॉपी करो")
        if (wantsNumber || wantsCopy) {
            if (!ContactResolver.hasPermission(ctx)) return "Contacts की permission दो"
            val name = BrainCommands.relation(ctx, strip(t, contactNoise))
            if (name.isEmpty()) return "किसका नंबर?"
            val c = ContactResolver.find(ctx, name) ?: return "'$name' नाम का contact नहीं मिला"
            if (wantsCopy) {
                return try {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("number", c.number))
                    "${c.name} का नंबर क्लिपबोर्ड में रख दिया"
                } catch (e: Exception) {
                    "कॉपी नहीं हो पाया"
                }
            }
            return "${c.name} का नंबर " + c.number.filter { it.isDigit() }.toCharArray().joinToString(" ") + " है"
        }
        return null
    }

    // ---------------------------------------------------------------- 5. calendar (needs Calendar permission)

    private fun dayStart(offsetDays: Int): Long {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, offsetDays)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun readEvents(ctx: Context, from: Long, to: Long): List<Pair<Long, String>> {
        val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(b, from)
        ContentUris.appendId(b, to)
        val out = ArrayList<Pair<Long, String>>()
        val cur = ctx.contentResolver.query(
            b.build(),
            arrayOf(CalendarContract.Instances.BEGIN, CalendarContract.Instances.TITLE),
            null, null, CalendarContract.Instances.BEGIN + " ASC"
        ) ?: return out
        cur.use { while (it.moveToNext()) out.add(Pair(it.getLong(0), it.getString(1) ?: "")) }
        return out
    }

    private fun calendar(ctx: Context, t: String): String? {
        val today = has(t, "aaj ka schedule", "आज का शेड्यूल", "aaj ki meeting", "आज की मीटिंग", "today schedule")
        val tomorrow = has(t, "kal ka schedule", "कल का शेड्यूल", "kal ki meeting", "कल की मीटिंग")
        val next = has(t, "agli meeting", "अगली मीटिंग", "next meeting")
        if (!today && !tomorrow && !next) return null
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED)
            return "पहले Calendar की permission दो"
        val f = SimpleDateFormat("hh:mm a", Locale.getDefault())

        if (next) {
            val now = System.currentTimeMillis()
            val e = readEvents(ctx, now, now + 7L * 24 * 3600 * 1000).firstOrNull() ?: return "अगले 7 दिन में कोई मीटिंग नहीं है"
            return "अगली मीटिंग ${e.second} है, ${SimpleDateFormat("EEEE hh:mm a", Locale.getDefault()).format(Date(e.first))} पर"
        }
        val off = if (tomorrow) 1 else 0
        val list = readEvents(ctx, dayStart(off), dayStart(off + 1))
        val day = if (tomorrow) "कल" else "आज"
        if (list.isEmpty()) return "$day कोई कार्यक्रम नहीं है"
        return "$day ${list.size} कार्यक्रम हैं: " + list.take(5).joinToString(", ") { f.format(Date(it.first)) + " " + it.second }
    }

    // ---------------------------------------------------------------- 6. scrolling and swiping (Accessibility)

    private fun repeatSwipe(svc: JarvisService, dir: String, times: Int) {
        Thread {
            for (k in 1..times) {
                svc.swipe(dir)
                Thread.sleep(450)
            }
        }.start()
    }

    private fun scrolling(ctx: Context, t: String): String? {
        val top = has(t, "scroll to top", "upar tak scroll", "ऊपर तक स्क्रॉल", "top par jao", "टॉप पर जाओ")
        val bottom = has(t, "scroll to bottom", "neeche tak scroll", "नीचे तक स्क्रॉल", "bottom par jao", "बॉटम पर जाओ")
        val nextP = has(t, "agli photo", "अगली फोटो", "next photo", "next page", "अगला पेज")
        val prevP = has(t, "pichli photo", "पिछली फोटो", "previous photo", "previous page", "पिछला पेज")
        if (!top && !bottom && !nextP && !prevP) return null
        val svc = JarvisService.i ?: return needAccessibility(ctx)
        return when {
            top -> { repeatSwipe(svc, "down", 6); "सबसे ऊपर ले जा रहा हूँ" }
            bottom -> { repeatSwipe(svc, "up", 6); "सबसे नीचे ले जा रहा हूँ" }
            nextP -> if (svc.swipe("left")) "अगला" else "नहीं हो पाया"
            else -> if (svc.swipe("right")) "पिछला" else "नहीं हो पाया"
        }
    }

    // ---------------------------------------------------------------- 7. notifications

    private fun notifs(ctx: Context, t: String): String? {
        if (has(t, "clear notifications", "clear all notifications", "सारे नोटिफिकेशन", "सब नोटिफिकेशन", "sab notification")) {
            val n = JarvisNotifications.i
            if (n == null) {
                start(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                return "पहले Notification access चालू करो, सेटिंग खोल दी है"
            }
            n.cancelAllNotifications()
            return "सारे नोटिफिकेशन हटा दिए"
        }
        if (has(t, "kisne message bheja", "किसने मैसेज भेजा", "last notification kiska")) {
            if (JarvisNotifications.i == null) return "पहले Notification access चालू करो"
            return JarvisNotifications.summary(1)
        }
        if (has(t, "kitne notification", "कितने नोटिफिकेशन")) {
            val n = JarvisNotifications.i ?: return "पहले Notification access चालू करो"
            return "अभी ${n.activeNotifications?.size ?: 0} नोटिफिकेशन हैं"
        }
        return null
    }

    // ---------------------------------------------------------------- 8. files

    private fun files(ctx: Context, t: String): String? {
        if (has(t, "downloads kholo", "डाउनलोड खोलो", "downloads dikhao", "डाउनलोड दिखाओ")) {
            return if (start(ctx, Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))) "डाउनलोड खोल दिए" else "नहीं खुला"
        }
        return null
    }

    // ---------------------------------------------------------------- 9. other volumes and auto brightness

    private fun streamVolume(ctx: Context, t: String): String? {
        val pick: Pair<Int, String>? = when {
            has(t, "ring volume", "रिंग वॉल्यूम", "ringtone volume", "रिंगटोन वॉल्यूम") -> Pair(AudioManager.STREAM_RING, "रिंगटोन")
            has(t, "alarm volume", "अलार्म वॉल्यूम") -> Pair(AudioManager.STREAM_ALARM, "अलार्म")
            has(t, "call volume", "कॉल वॉल्यूम") -> Pair(AudioManager.STREAM_VOICE_CALL, "कॉल")
            else -> null
        }
        if (pick == null) return null
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val s = pick.first
        val max = am.getStreamMaxVolume(s)
        val n = number(t)
        return try {
            when {
                n != null -> am.setStreamVolume(s, max * n.coerceIn(0, 100) / 100, AudioManager.FLAG_SHOW_UI)
                has(t, "full", "max", "फुल", "poori", "पूरी") -> am.setStreamVolume(s, max, AudioManager.FLAG_SHOW_UI)
                has(t, "mute", "म्यूट", "band", "बंद") -> am.setStreamVolume(s, 0, AudioManager.FLAG_SHOW_UI)
                has(t, "kam", "कम", "ghata", "घटा") -> am.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                else -> am.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            }
            "${pick.second} की आवाज़ ठीक कर दी"
        } catch (e: SecurityException) {
            start(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            "पहले Do Not Disturb की permission दो, सेटिंग खोल दी है"
        }
    }

    private fun autoBrightness(ctx: Context, t: String): String? {
        if (!has(t, "auto brightness", "ऑटो ब्राइटनेस", "adaptive brightness")) return null
        if (!Settings.System.canWrite(ctx)) {
            start(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            return "पहले 'Modify system settings' की permission दो, सेटिंग खोल दी है"
        }
        val off = t.split(' ').any { it in offWords }
        Settings.System.putInt(
            ctx.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            if (off) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        )
        return if (off) "ऑटो ब्राइटनेस बंद" else "ऑटो ब्राइटनेस चालू"
    }

    // ---------------------------------------------------------------- 10. dates

    private fun dates(t: String): String? {
        val c = Calendar.getInstance()
        if (has(t, "mahine mein kitne din", "महीने में कितने दिन", "month mein kitne din", "mahina kitne din")) {
            val left = c.getActualMaximum(Calendar.DAY_OF_MONTH) - c.get(Calendar.DAY_OF_MONTH)
            return "इस महीने में $left दिन बचे हैं"
        }
        if (has(t, "saal ka kaun sa din", "साल का कौन सा दिन", "day of year")) {
            val total = c.getActualMaximum(Calendar.DAY_OF_YEAR)
            return "आज साल का ${c.get(Calendar.DAY_OF_YEAR)} वाँ दिन है, कुल $total दिन"
        }
        if (has(t, "janam", "जन्म", "born") && has(t, "umar", "उम्र", "age")) {
            val y = Regex("(19|20)\\d{2}").find(t)?.value?.toIntOrNull() ?: return null
            val age = c.get(Calendar.YEAR) - y
            if (age < 0 || age > 120) return "साल समझ नहीं आया, दोबारा बोलो"
            return "आपकी उम्र लगभग $age साल है"
        }
        return null
    }

    // ---------------------------------------------------------------- 11. unit converter

    private class Conv(
        val a: List<String>, val b: List<String>, val aName: String, val bName: String,
        val f: (Double) -> Double, val g: (Double) -> Double
    )

    private val convs = listOf(
        Conv(listOf("km", "kilometer", "किलोमीटर"), listOf("mile", "मील"), "किलोमीटर", "मील", { it * 0.621371 }, { it * 1.60934 }),
        Conv(listOf("kg", "kilo", "किलो"), listOf("pound", "lb", "पाउंड"), "किलो", "पाउंड", { it * 2.20462 }, { it / 2.20462 }),
        Conv(listOf("celsius", "सेल्सियस"), listOf("fahrenheit", "फारेनहाइट", "फेरनहाइट"), "डिग्री सेल्सियस", "डिग्री फारेनहाइट", { it * 9 / 5 + 32 }, { (it - 32) * 5 / 9 }),
        Conv(listOf("inch", "इंच"), listOf("cm", "centimeter", "सेंटीमीटर"), "इंच", "सेंटीमीटर", { it * 2.54 }, { it / 2.54 }),
        Conv(listOf("feet", "foot", "फीट"), listOf("meter", "metre", "मीटर"), "फीट", "मीटर", { it * 0.3048 }, { it / 0.3048 })
    )

    private fun convert(t: String): String? {
        if (!has(t, "kitne", "कितने", "kitna", "कितना", "convert", "mein badlo", "में बदलो", "mein", "में")) return null
        val num = Regex("-?\\d+(?:\\.\\d+)?").find(t)?.value?.toDoubleOrNull() ?: return null
        for (c in convs) {
            val ia = c.a.map { t.indexOf(it) }.filter { it >= 0 }.minOrNull()
            val ib = c.b.map { t.indexOf(it) }.filter { it >= 0 }.minOrNull()
            if (ia == null || ib == null) continue
            return if (ia < ib) "${fmt(num)} ${c.aName} = ${fmt(c.f(num))} ${c.bName}"
            else "${fmt(num)} ${c.bName} = ${fmt(c.g(num))} ${c.aName}"
        }
        return null
    }

    // ---------------------------------------------------------------- 12. money and health numbers

    private fun money(t: String): String? {
        val n = numbers(t)
        if (has(t, "gst", "जीएसटी") && n.isNotEmpty()) {
            val amount = n[0]
            val rate = n.getOrNull(1) ?: 18.0
            val gst = amount * rate / 100
            return "${fmt(rate)} प्रतिशत GST ${fmt(gst)} रुपये होता है, कुल ${fmt(amount + gst)} रुपये"
        }
        if (has(t, "emi", "ईएमआई") && n.size >= 3) {
            val p = n[0]
            val r = n[1] / 12 / 100
            val months = if (has(t, "mahine", "महीने", "month")) n[2] else n[2] * 12
            val emi = if (r == 0.0) p / months else {
                val pw = Math.pow(1 + r, months)
                p * r * pw / (pw - 1)
            }
            return "महीने की EMI लगभग ${fmt(Math.round(emi).toDouble())} रुपये बनेगी"
        }
        if (has(t, "bmi", "बीएमआई") && n.size >= 2) {
            val w = n[0]
            val h = if (n[1] < 3) n[1] * 100 else n[1]
            val m = h / 100
            if (m <= 0.0) return null
            val bmi = w / (m * m)
            val cat = when {
                bmi < 18.5 -> "कम वज़न की श्रेणी"
                bmi < 25 -> "सामान्य श्रेणी"
                bmi < 30 -> "ज़्यादा वज़न की श्रेणी"
                else -> "मोटापे की श्रेणी"
            }
            return "आपका BMI ${"%.1f".format(bmi)} है, यानी $cat। ये सिर्फ़ मोटा अंदाज़ा है, सही सलाह के लिए डॉक्टर से पूछो"
        }
        if (has(t, "bill split", "split bill", "बिल बाँटो", "बिल बांटो", "bill baanto") && n.size >= 2 && n[1] > 0) {
            return "हर आदमी को ${fmt(n[0] / n[1])} रुपये देने होंगे"
        }
        return null
    }

    // ---------------------------------------------------------------- 13. small maths

    private fun mathMisc(t: String): String? {
        if (has(t, "square root", "वर्गमूल", "root of", "root nikalo")) {
            val x = numbers(t).firstOrNull() ?: return null
            if (x < 0) return "माइनस नंबर का वर्गमूल नहीं होता"
            return "वर्गमूल ${fmt(Math.sqrt(x))} है"
        }
        val pw = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:ki power|की पावर|power of|to the power)\\s*(\\d+(?:\\.\\d+)?)").find(t)
        if (pw != null) {
            val a = pw.groupValues[1].toDouble()
            val b = pw.groupValues[2].toDouble()
            return "जवाब ${fmt(Math.pow(a, b))} है"
        }
        if (has(t, "average", "औसत")) {
            val n = numbers(t)
            if (n.size >= 2) return "औसत ${fmt(n.sum() / n.size)} है"
        }
        if (has(t, "chuno", "चुनो", "choose", "pick one")) {
            val body = bodyOf(t, "chuno", "चुनो", "choose", "pick one")
            val opts = body.split(Regex("\\s+(?:ya|या|or)\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (opts.size >= 2) return "मैं ${opts[Random.nextInt(opts.size)]} चुनूँगा"
        }
        return null
    }
}
