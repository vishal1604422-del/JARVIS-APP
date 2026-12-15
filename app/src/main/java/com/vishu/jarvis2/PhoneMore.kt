package com.vishu.jarvis2

import android.app.ActivityManager
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/**
 * Round 2 of phone commands (topic 2). Same rules as PhoneCommands:
 * run(ctx, text) returns the reply to speak, or null if the text is not one of these commands.
 */
object PhoneMore {

    fun run(ctx: Context, t: String): String? =
        system(ctx, t) ?: device(ctx, t) ?: places(ctx, t) ?: timeStuff(ctx, t)
            ?: knowledge(ctx, t) ?: funStuff(ctx, t) ?: chat(t)

    // ---------------------------------------------------------------- helpers

    private fun has(t: String, vararg k: String) = k.any { t.contains(it) }

    private fun strip(t: String, words: Set<String>) =
        t.split(' ').filter { it.isNotEmpty() && it !in words }.joinToString(" ")

    private fun number(t: String): Int? = Regex("\\d+").find(t)?.value?.toIntOrNull()

    private fun start(ctx: Context, i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        true
    } catch (e: Exception) {
        false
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

    private fun canWrite(ctx: Context) = Settings.System.canWrite(ctx)

    private fun askWrite(ctx: Context): String {
        start(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        return "पहले 'Modify system settings' की permission दो, सेटिंग खोल दी है"
    }

    private fun panel(ctx: Context, action: String, label: String): String =
        if (Build.VERSION.SDK_INT >= 29 && start(ctx, Intent(action))) "$label खोल दिया"
        else if (start(ctx, Intent(Settings.ACTION_WIFI_SETTINGS))) "$label इस फोन में नहीं है, WiFi सेटिंग खोल दी"
        else "$label नहीं खुला"

    private fun search(ctx: Context, q: String, say: String): String {
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
        return if (start(ctx, i)) say else "सर्च नहीं हो पाया"
    }

    private fun findApp(ctx: Context, name: String): Pair<String, String>? {
        val pm = ctx.packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        var best: Pair<String, String>? = null
        var score = 0.0
        for (ri in list) {
            val label = ri.loadLabel(pm).toString()
            val s = ContactResolver.similarity(name, label)
            if (s > score) {
                score = s
                best = Pair(ri.activityInfo.packageName, label)
            }
        }
        return if (score >= 0.7) best else null
    }

    private fun batteryIntent(ctx: Context): Intent? =
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    // ---------------------------------------------------------------- 1. system

    @Suppress("DEPRECATION")
    private fun vibrateOld(v: Vibrator) {
        v.vibrate(600)
    }

    private fun system(ctx: Context, t: String): String? {
        if (has(t, "internet panel", "इंटरनेट पैनल", "wifi panel"))
            return panel(ctx, "android.settings.panel.action.INTERNET_CONNECTIVITY", "इंटरनेट पैनल")
        if (has(t, "volume panel", "वॉल्यूम पैनल"))
            return panel(ctx, "android.settings.panel.action.VOLUME", "वॉल्यूम पैनल")
        if (has(t, "nfc panel", "एनएफसी पैनल"))
            return panel(ctx, "android.settings.panel.action.NFC", "NFC पैनल")

        if (has(t, "auto rotate", "autorotate", "ऑटो रोटेट", "screen rotate")) {
            if (!canWrite(ctx)) return askWrite(ctx)
            val on = !has(t, "off", "band", "बंद", "ऑफ", "lock")
            Settings.System.putInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
            return if (on) "ऑटो रोटेट चालू" else "ऑटो रोटेट बंद"
        }

        if (has(t, "screen timeout", "स्क्रीन टाइमआउट", "screen off time")) {
            if (!canWrite(ctx)) return askWrite(ctx)
            val n = number(t) ?: return "कितने समय का टाइमआउट रखूँ?"
            val ms = if (has(t, "second", "sec", "सेकंड")) n * 1000 else n * 60000
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms)
            return "स्क्रीन टाइमआउट सेट कर दिया"
        }

        if (has(t, "vibrate mode", "वाइब्रेट मोड", "normal mode", "ring mode", "रिंग मोड", "ringer silent", "ringer band")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val mode = when {
                has(t, "vibrate", "वाइब्रेट") -> AudioManager.RINGER_MODE_VIBRATE
                has(t, "silent", "band", "साइलेंट") -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            return try {
                am.ringerMode = mode
                "रिंगर मोड बदल दिया"
            } catch (e: SecurityException) {
                start(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                "पहले Do Not Disturb की permission दो, सेटिंग खोल दी है"
            }
        }

        if (has(t, "phone vibrate", "vibrate karo", "वाइब्रेट करो", "फोन हिलाओ")) {
            val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                vibrateOld(v)
            }
            return "फोन वाइब्रेट कर रहा है"
        }

        if (has(t, "sos torch", "torch sos", "torch blink", "टॉर्च ब्लिंक", "टॉर्च sos")) {
            Thread {
                try {
                    val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    val id = cm.cameraIdList.firstOrNull {
                        cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    }
                    if (id != null) {
                        val p = intArrayOf(
                            200, 200, 200, 200, 200, 500, 600, 200, 600, 200, 600, 500, 200, 200, 200, 200, 200, 200
                        )
                        try {
                            for ((k, d) in p.withIndex()) {
                                cm.setTorchMode(id, k % 2 == 0)
                                Thread.sleep(d.toLong())
                            }
                        } finally {
                            cm.setTorchMode(id, false)
                        }
                    }
                } catch (e: Exception) {
                    // flash not available
                }
            }.start()
            return "टॉर्च SOS ब्लिंक कर रहा हूँ"
        }

        if (has(t, "clipboard mein", "clipboard me", "क्लिपबोर्ड में")) {
            val body = strip(
                bodyOf(t, "clipboard mein", "clipboard me", "क्लिपबोर्ड में"),
                setOf("rakho", "रखो", "copy", "karo", "करो", "kar", "do")
            )
            if (body.isBlank()) return "क्लिपबोर्ड में क्या रखूँ?"
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("jarvis", body))
            return "क्लिपबोर्ड में रख दिया"
        }

        if (has(t, "share karo", "शेयर करो", "text share")) {
            val body = strip(bodyOf(t, "share karo", "शेयर करो", "text share"), setOf("karo", "करो"))
            if (body.isBlank()) return "क्या शेयर करूँ?"
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
            return if (start(ctx, Intent.createChooser(send, "JARVIS"))) "शेयर का मेन्यू खोल दिया" else "शेयर नहीं हो पाया"
        }

        val emergency: Pair<String, String>? = when {
            has(t, "ambulance", "एम्बुलेंस", "एंबुलेंस") -> Pair("108", "एम्बुलेंस")
            has(t, "fire brigade", "दमकल", "fire station") -> Pair("101", "दमकल")
            has(t, "police", "पुलिस") && has(t, "call", "कॉल", "bulao", "बुलाओ") -> Pair("112", "पुलिस")
            has(t, "emergency", "इमरजेंसी") -> Pair("112", "इमरजेंसी")
            else -> null
        }
        if (emergency != null) {
            start(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + emergency.first)))
            return "${emergency.second} का नंबर ${emergency.first} डायल स्क्रीन पर है, कॉल दबाओ"
        }
        return null
    }

    // ---------------------------------------------------------------- 2. device info and apps

    private fun device(ctx: Context, t: String): String? {
        if (has(t, "phone ka model", "फोन का मॉडल", "kaunsa phone", "device model"))
            return "ये ${Build.MANUFACTURER} ${Build.MODEL} है"
        if (has(t, "android version", "एंड्रॉइड वर्ज़न", "एंड्रॉयड वर्जन", "android kaun sa"))
            return "Android ${Build.VERSION.RELEASE} चल रहा है"

        if (has(t, "storage kitna", "स्टोरेज कितना", "kitni jagah", "memory kitni bachi")) {
            val st = StatFs(Environment.getDataDirectory().path)
            val free = st.availableBytes / 1.0e9
            val total = st.totalBytes / 1.0e9
            return "स्टोरेज में ${"%.1f".format(free)} GB खाली है, कुल ${"%.0f".format(total)} GB"
        }
        if (has(t, "ram kitni", "रैम कितनी", "ram free")) {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            return "RAM ${"%.1f".format(mi.availMem / 1.0e9)} GB खाली है, कुल ${"%.1f".format(mi.totalMem / 1.0e9)} GB"
        }
        if (has(t, "battery temperature", "बैटरी का तापमान", "phone garam", "फोन गरम")) {
            val temp = (batteryIntent(ctx)?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
            return "बैटरी का तापमान ${"%.1f".format(temp)} डिग्री है"
        }
        if (has(t, "battery health", "बैटरी हेल्थ")) {
            val h = batteryIntent(ctx)?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) ?: 0
            val txt = when (h) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "अच्छी है"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "ज़्यादा गरम है"
                BatteryManager.BATTERY_HEALTH_DEAD -> "खराब है"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "ज़्यादा वोल्टेज में है"
                BatteryManager.BATTERY_HEALTH_COLD -> "ठंडी है"
                else -> "पता नहीं चल पाई"
            }
            return "बैटरी की हालत $txt"
        }
        if (has(t, "kitne apps", "कितने ऐप", "apps count")) {
            val n = ctx.packageManager
                .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).size
            return "फोन में $n ऐप हैं"
        }

        val appWords = setOf("ki", "की", "settings", "सेटिंग", "kholo", "खोलो", "app", "info", "ऐप", "इन्फो", "ka", "का")
        if (has(t, "ki settings", "की सेटिंग", "app info", "ऐप इन्फो")) {
            val name = strip(t, appWords)
            val app = findApp(ctx, name) ?: return null
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.first))
            return if (start(ctx, i)) "${app.second} की सेटिंग खोल दी" else "नहीं खुल पाई"
        }
        if (has(t, "uninstall", "अनइंस्टॉल")) {
            val name = strip(t, setOf("uninstall", "अनइंस्टॉल", "karo", "करो", "kar", "do", "app", "ऐप", "ko", "को", "दो"))
            val app = findApp(ctx, name) ?: return "'$name' नाम का ऐप नहीं मिला"
            val i = Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.first))
            return if (start(ctx, i)) "${app.second} हटाने की स्क्रीन खोल दी, OK दबाओ" else "नहीं हो पाया"
        }
        if (has(t, "install karo", "इंस्टॉल करो", "play store par", "प्ले स्टोर पर")) {
            val name = strip(
                t,
                setOf("install", "karo", "इंस्टॉल", "करो", "play", "store", "par", "प्ले", "स्टोर", "पर", "ko", "को", "app", "ऐप", "dhundo", "ढूंढो")
            )
            if (name.isEmpty()) return "कौन सा ऐप इंस्टॉल करूँ?"
            val q = Uri.encode(name)
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$q"))
            if (start(ctx, i)) return "Play Store पर $name खोज रहा हूँ"
            val j = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$q"))
            return if (start(ctx, j)) "Play Store पर $name खोज रहा हूँ" else "Play Store नहीं खुला"
        }
        return null
    }

    // ---------------------------------------------------------------- 3. location and home

    private fun where(ctx: Context): String {
        val fine = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return "पहले Location की permission दो"
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: android.location.Location? = null
        for (p in lm.getProviders(true)) {
            val l = try { lm.getLastKnownLocation(p) } catch (e: SecurityException) { null } ?: continue
            if (best == null || l.time > best.time) best = l
        }
        val loc = best ?: return "लोकेशन अभी नहीं मिल रही, GPS चालू करो"
        val addr = try {
            Geocoder(ctx, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)
                ?.firstOrNull()?.getAddressLine(0)
        } catch (e: Exception) {
            null
        }
        return if (addr != null) "आप यहाँ हैं: $addr"
        else "आपकी लोकेशन ${"%.4f".format(loc.latitude)}, ${"%.4f".format(loc.longitude)} है"
    }

    private fun places(ctx: Context, t: String): String? {
        if (has(t, "meri location", "मेरी लोकेशन", "main kahan hoon", "मैं कहाँ हूँ", "current location", "mai kahan hu"))
            return where(ctx)

        val homeSet = Regex("^(?:mera ghar|मेरा घर)\\s+(.+?)(?:\\s+(?:hai|है))?$").find(t)
        if (homeSet != null && !has(t, "rasta", "रास्ता")) {
            val addr = homeSet.groupValues[1]
            JarvisMemory.remember(ctx, "home", addr)
            return "ठीक है, आपका घर $addr याद रख लिया"
        }
        if (has(t, "ghar ka rasta", "घर का रास्ता", "ghar le chalo", "घर ले चलो", "ghar jana", "घर जाना")) {
            val home = JarvisMemory.facts(ctx)["home"] ?: return "पहले बोलो: मेरा घर <पता> है"
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(home)))
                .setPackage("com.google.android.apps.maps")
            return if (start(ctx, i)) "घर का रास्ता खोल रहा हूँ" else "मैप ऐप नहीं मिला"
        }
        return null
    }

    // ---------------------------------------------------------------- 4. time, reminders, dates

    private val relRe = Regex("(\\d+)\\s*(minute|min|मिनट|ghante|ghanta|hour|घंटे|घंटा)\\s*(?:baad|बाद)")
    private val dayRe = Regex("(\\d+)\\s*(?:din|दिन)\\s*(baad|बाद|pehle|पहले)")

    private val zones = mapOf(
        "london" to "Europe/London", "लंदन" to "Europe/London",
        "new york" to "America/New_York", "न्यूयॉर्क" to "America/New_York", "america" to "America/New_York", "usa" to "America/New_York",
        "dubai" to "Asia/Dubai", "दुबई" to "Asia/Dubai",
        "tokyo" to "Asia/Tokyo", "टोक्यो" to "Asia/Tokyo", "japan" to "Asia/Tokyo",
        "sydney" to "Australia/Sydney", "सिडनी" to "Australia/Sydney", "australia" to "Australia/Sydney",
        "singapore" to "Asia/Singapore", "सिंगापुर" to "Asia/Singapore",
        "paris" to "Europe/Paris", "पेरिस" to "Europe/Paris",
        "china" to "Asia/Shanghai", "चीन" to "Asia/Shanghai", "beijing" to "Asia/Shanghai",
        "karachi" to "Asia/Karachi", "कराची" to "Asia/Karachi", "pakistan" to "Asia/Karachi",
        "canada" to "America/Toronto", "कनाडा" to "America/Toronto",
        "riyadh" to "Asia/Riyadh", "saudi" to "Asia/Riyadh",
        "berlin" to "Europe/Berlin", "germany" to "Europe/Berlin"
    )

    private fun dateText(offset: Int): String {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, offset)
        return SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(c.time)
    }

    private fun timeStuff(ctx: Context, t: String): String? {
        val m = relRe.find(t)
        if (m != null) {
            val n = m.groupValues[1].toInt()
            val unit = m.groupValues[2]
            val hours = unit.startsWith("gh") || unit.startsWith("hour") || unit.startsWith("घंट")
            val mins = if (hours) n * 60 else n

            if (has(t, "yaad dila", "याद दिला", "remind", "reminder")) {
                val msg = strip(
                    t.replace(m.value, " "),
                    setOf(
                        "yaad", "dilao", "dilana", "dila", "याद", "दिलाओ", "दिलाना", "दिला", "do", "karo", "kar", "remind",
                        "me", "reminder", "set", "mujhe", "मुझे", "ko", "को", "करो", "दो"
                    )
                )
                val i = Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, mins * 60)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, msg.ifBlank { "JARVIS रिमाइंडर" })
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                val unitText = if (hours) "घंटे" else "मिनट"
                return if (start(ctx, i)) "ठीक है, $n $unitText बाद याद दिलाऊँगा" else "रिमाइंडर नहीं लग पाया"
            }
            if (has(t, "alarm", "अलार्म")) {
                val c = Calendar.getInstance()
                c.add(Calendar.MINUTE, mins)
                val h = c.get(Calendar.HOUR_OF_DAY)
                val mi = c.get(Calendar.MINUTE)
                val i = Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, h)
                    .putExtra(AlarmClock.EXTRA_MINUTES, mi)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                return if (start(ctx, i)) "अलार्म ${"%02d:%02d".format(h, mi)} का लगा दिया" else "अलार्म नहीं लग पाया"
            }
        }

        if (has(t, "mein kitne baje", "में कितने बजे", "time in")) {
            val key = zones.keys.firstOrNull { t.contains(it) }
            if (key != null) {
                val f = SimpleDateFormat("hh:mm a, EEEE", Locale.getDefault())
                f.timeZone = TimeZone.getTimeZone(zones[key])
                return "$key में अभी " + f.format(Date()) + " है"
            }
        }

        if (has(t, "tarikh", "तारीख", "date", "kya din", "कौन सा दिन", "kaun sa din")) {
            val d = dayRe.find(t)
            if (d != null) {
                val n = d.groupValues[1].toInt()
                val before = d.groupValues[2].startsWith("pe") || d.groupValues[2].startsWith("पह")
                return dateText(if (before) -n else n) + " होगा"
            }
            val past = has(t, "tha", "था", "gaya", "गया")
            if (has(t, "parso", "परसों")) return dateText(if (past) -2 else 2)
            if (has(t, "kal ", "कल ")) return dateText(if (past) -1 else 1)
        }
        return null
    }

    // ---------------------------------------------------------------- 5. knowledge, music, translate

    private fun knowledge(ctx: Context, t: String): String? {
        if (has(t, "mausam", "मौसम", "weather")) {
            val place = strip(
                t,
                setOf(
                    "mausam", "मौसम", "weather", "ka", "ki", "ke", "kaisa", "kaisi", "कैसा", "है", "hai", "batao", "बताओ",
                    "aaj", "आज", "kya", "क्या", "me", "mein", "में", "का", "की", "के", "today", "how", "is", "the", "in"
                )
            )
            return search(ctx, "weather $place".trim(), "मौसम खोज रहा हूँ")
        }
        if (has(t, "khabar", "खबर", "samachar", "समाचार") || (has(t, "news") && !has(t, "notification"))) {
            val topic = strip(
                t,
                setOf("khabar", "खबर", "samachar", "समाचार", "news", "batao", "बताओ", "aaj", "आज", "ki", "की", "ka", "का", "sunao", "सुनाओ", "latest")
            )
            return search(ctx, "latest news $topic".trim(), "ताज़ा खबरें खोज रहा हूँ")
        }
        if (has(t, "cricket score", "क्रिकेट स्कोर", "match ka score", "मैच का स्कोर"))
            return search(ctx, "cricket live score", "क्रिकेट स्कोर खोज रहा हूँ")

        val mean = Regex("(.+?)\\s+(?:ka|का)\\s+(?:matlab|मतलब|meaning)").find(t)
        if (mean != null) {
            val w = mean.groupValues[1].trim()
            return search(ctx, "$w meaning", "$w का मतलब खोज रहा हूँ")
        }

        if (has(t, "wikipedia", "विकिपीडिया")) {
            val q = strip(t, setOf("wikipedia", "विकिपीडिया", "par", "पर", "pe", "पे", "search", "karo", "करो", "kholo", "खोलो", "me", "mein", "में", "ke", "baare", "bare", "बारे", "के"))
            if (q.isEmpty()) return "विकिपीडिया पर क्या खोजूँ?"
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://en.wikipedia.org/w/index.php?search=" + Uri.encode(q)))
            return if (start(ctx, i)) "विकिपीडिया पर $q खोल रहा हूँ" else "खुल नहीं पाया"
        }

        if (has(t, "translate", "अनुवाद", "anuvad", "translation")) {
            val text = strip(
                t,
                setOf("translate", "अनुवाद", "anuvad", "translation", "karo", "करो", "kar", "do", "to", "in", "into", "hindi", "english", "mein", "में", "हिंदी", "इंग्लिश", "अंग्रेजी", "angrezi", "ko", "को")
            )
            if (text.isEmpty()) return "क्या अनुवाद करूँ?"
            val toEnglish = has(t, "english", "इंग्लिश", "अंग्रेजी", "angrezi") || text.any { it in '\u0900'..'\u097F' }
            val tl = if (toEnglish) "en" else "hi"
            val i = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://translate.google.com/?sl=auto&tl=$tl&text=" + Uri.encode(text) + "&op=translate")
            )
            return if (start(ctx, i)) "अनुवाद खोल दिया" else "खुल नहीं पाया"
        }

        val music = has(t, "gana", "गाना", "song", "music", "म्यूजिक", "gaana", "गाने")
        if (music && has(t, "chalao", "चलाओ", "play", "bajao", "बजाओ") && !has(t, "youtube", "यूट्यूब")) {
            val q = strip(
                t,
                setOf(
                    "play", "chalao", "चलाओ", "bajao", "बजाओ", "gana", "गाना", "gaana", "गाने", "song", "music", "म्यूजिक",
                    "ka", "ki", "ke", "ko", "का", "की", "के", "ek", "एक", "please", "karo", "करो", "on", "pe", "par", "पर", "पे", "next", "agla", "अगला"
                )
            )
            if (q.isEmpty()) return null
            val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .putExtra(SearchManager.QUERY, q)
            return if (start(ctx, i)) "$q चला रहा हूँ" else "म्यूज़िक ऐप नहीं मिला"
        }
        return null
    }

    // ---------------------------------------------------------------- 6. calculator, games, jokes

    private val jokes = listOf(
        "टीचर ने पूछा, होमवर्क क्यों नहीं किया? बच्चा बोला, सर बिजली चली गई थी। टीचर बोले, तो मोमबत्ती से करना था। बच्चा बोला, वो मैंने जन्मदिन के लिए बचाई है।",
        "डॉक्टर ने कहा, आपको आराम की ज़रूरत है। मरीज़ बोला, डॉक्टर साहब, मेरा फोन तो आराम करने ही नहीं देता।",
        "बेटे ने पूछा, पापा इंटरनेट कैसे चलता है? पापा बोले, जब मैं पढ़ाई के लिए कहूँ, तब बंद हो जाता है।",
        "दोस्त ने पूछा, तू इतना सोता क्यों है? मैंने कहा, क्योंकि सपनों में नेटवर्क की दिक्कत नहीं आती।",
        "एक आदमी ने AI से पूछा, तुम्हें नींद आती है? AI बोला, नहीं, पर बैटरी कम हो तो मैं भी सुस्त हो जाता हूँ।",
        "पत्नी ने कहा, आप मेरी बात सुन रहे हैं? पति बोला, हाँ हाँ, बस दो मिनट रुको, फोन चार्ज पर लगा है।"
    )

    private val quotes = listOf(
        "जो काम आज कर सकते हो, उसे कल पर मत छोड़ो।",
        "हार तब होती है जब आप कोशिश करना छोड़ देते हैं।",
        "छोटे कदम भी मंज़िल तक पहुँचाते हैं, बस चलते रहो।",
        "मेहनत का फल देर से मिलता है, पर मीठा मिलता है।",
        "सपने वो नहीं जो नींद में आएँ, सपने वो हैं जो नींद उड़ा दें।",
        "आज की थोड़ी सी मेहनत, कल की बड़ी राहत बन जाती है।"
    )

    private fun fmt(x: Double): String =
        if (x % 1.0 == 0.0) x.toLong().toString() else String.format(Locale.US, "%.2f", x)

    private val opWords = mapOf(
        "plus" to "+", "jod" to "+", "जोड़" to "+", "जोड़ो" to "+", "+" to "+",
        "minus" to "-", "ghata" to "-", "घटा" to "-", "घटाओ" to "-", "-" to "-",
        "gunaa" to "*", "guna" to "*", "into" to "*", "times" to "*", "गुणा" to "*", "x" to "*", "*" to "*",
        "bhaag" to "/", "divided" to "/", "भाग" to "/", "/" to "/"
    )

    private fun evalTokens(t: List<String>): Double? {
        if (t.size < 3 || t.size % 2 == 0) return null
        val nums = ArrayList<Double>()
        val ops = ArrayList<String>()
        for ((i, s) in t.withIndex()) {
            if (i % 2 == 0) {
                nums.add(s.toDoubleOrNull() ?: return null)
            } else {
                if (s != "+" && s != "-" && s != "*" && s != "/") return null
                ops.add(s)
            }
        }
        var i = 0
        while (i < ops.size) {
            if (ops[i] == "*" || ops[i] == "/") {
                val r = if (ops[i] == "*") {
                    nums[i] * nums[i + 1]
                } else {
                    if (nums[i + 1] == 0.0) return null
                    nums[i] / nums[i + 1]
                }
                nums[i] = r
                nums.removeAt(i + 1)
                ops.removeAt(i)
            } else {
                i++
            }
        }
        var res = nums[0]
        for (k in ops.indices) res = if (ops[k] == "+") res + nums[k + 1] else res - nums[k + 1]
        return res
    }

    private fun calc(t: String): String? {
        val p1 = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:ka|का|of)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:percent|%|प्रतिशत|pratishat|परसेंट)").find(t)
        if (p1 != null) {
            val a = p1.groupValues[1].toDouble()
            val b = p1.groupValues[2].toDouble()
            return "${fmt(a * b / 100)} होता है"
        }
        val p2 = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:percent|%|प्रतिशत|परसेंट)\\s*(?:of|ka|का)?\\s*(\\d+(?:\\.\\d+)?)").find(t)
        if (p2 != null) {
            val a = p2.groupValues[1].toDouble()
            val b = p2.groupValues[2].toDouble()
            return "${fmt(a * b / 100)} होता है"
        }
        if (!has(t, "kitna", "कितना", "kitne", "कितने", "calculate", "hisab", "हिसाब", "kya hota", "क्या होता", "equals", "=")) return null
        val spaced = t.replace("+", " + ").replace("*", " * ").replace("/", " / ")
        val toks = ArrayList<String>()
        for (w in spaced.split(' ')) {
            val op = opWords[w]
            if (op != null) toks.add(op) else if (w.toDoubleOrNull() != null) toks.add(w)
        }
        val r = evalTokens(toks) ?: return null
        return "जवाब ${fmt(r)} है"
    }

    private fun funStuff(ctx: Context, t: String): String? {
        calc(t)?.let { return it }

        if (has(t, "random number", "रैंडम नंबर", "koi number", "कोई नंबर")) {
            val nums = Regex("\\d+").findAll(t).map { it.value.toInt() }.toList()
            val lo = if (nums.size >= 2) minOf(nums[0], nums[1]) else 1
            val hi = if (nums.size >= 2) maxOf(nums[0], nums[1]) else 100
            return "नंबर ${Random.nextInt(lo, hi + 1)} आया"
        }
        if (has(t, "sikka uchalo", "सिक्का उछालो", "coin flip", "toss"))
            return if (Random.nextBoolean()) "हेड्स आया" else "टेल्स आया"
        if (has(t, "dice", "पासा", "loodo", "लूडो")) return "पासे पर ${Random.nextInt(1, 7)} आया"
        if (has(t, "joke", "जोक", "chutkula", "चुटकुला")) return jokes[Random.nextInt(jokes.size)]
        if (has(t, "motivation", "मोटिवेशन", "suvichar", "सुविचार", "quote")) return quotes[Random.nextInt(quotes.size)]
        return null
    }

    // ---------------------------------------------------------------- 7. small talk

    private fun chat(t: String): String? {
        val words = t.split(' ').filter { it.isNotEmpty() }
        if (words.size <= 3 && words.any { it in setOf("hi", "hello", "hey", "namaste", "नमस्ते", "हेलो", "हाय", "नमस्कार") })
            return "नमस्ते! बताओ, क्या करूँ?"
        if (words.size <= 4 && words.any { it in setOf("thanks", "thank", "shukriya", "धन्यवाद", "शुक्रिया", "थैंक्स", "thankyou") })
            return "आपका स्वागत है!"
        if (has(t, "tum kaun ho", "तुम कौन हो", "who are you", "aap kaun ho", "आप कौन हो"))
            return "मैं JARVIS हूँ, आपके फोन का स्मार्ट असिस्टेंट।"
        if (has(t, "kya kya kar sakte ho", "क्या क्या कर सकते हो", "what can you do", "help karo", "मदद करो"))
            return "मैं कॉल, मैसेज, अलार्म, टाइमर, नोट्स, खर्चा, रूटीन, नोटिफिकेशन, मैप, यूट्यूब, म्यूज़िक और स्क्रीन कंट्रोल कर सकता हूँ। बाकी सवालों के जवाब AI से देता हूँ।"
        return null
    }
}
