package com.vishu.jarvis2

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.SmsManager
import android.view.KeyEvent
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Tools {
    private val ui = Handler(Looper.getMainLooper())
    private var torch = false
    var note = ""

    private fun ctx(): Context = Brain.app
    private fun has(l: String, re: String) = Regex(re).containsMatchIn(l)
    fun granted(p: String) = ctx().checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun toast(t: String) { ui.post { Toast.makeText(ctx(), t, Toast.LENGTH_LONG).show() } }

    fun launch(i: Intent) {
        ui.post {
            try { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); (JarvisService.i ?: ctx()).startActivity(i) }
            catch (e: Exception) { toast("Could not open: " + e.message) }
        }
    }

    /** Returns null = not a local command, "" = handled silently, text = reply. */
    fun quick(t: String): String? {
        val l = t.lowercase().trim()
        val short = l.length <= 30
        if (short && has(l, "^(pause listening|stop listening|listening band|सुनना बंद)")) return Brain.pause()
        if (short && has(l, "^(bas|stop|never ?mind|ruk|ruko|chup|बस|रुको|रुक|चुप)(\\s|$)")) { Agent.stop(); return "" }
        if (has(l, "torch|flashlight|टॉर्च|फ्लैशलाइट|टार्च")) return torch(l)
        if (has(l, "volume|वॉल्यूम|आवाज|awaaz|mute|म्यूट|silent|साइलेंट")) volume(l)?.let { return it }
        if (has(l, "music|gaana|gana|song|गाना|गाने|म्यूजिक") && !has(l, "youtube|spotify|saavn|wynk") && has(l, "pause|resume|next|skip|agla|previous|pichla|रोक|अगला|पिछला|बंद|band|stop|^play (the )?(music|song|gaana)|(music|gaana|गाना) (play|chalu|चला)")) return music(l)
        if (has(l, "timer|टाइमर")) timerText(l)?.let { return it }
        if (has(l, "alarm|अलार्म")) alarmText(l)?.let { return it }
        if (short && has(l, "battery|बैटरी")) return battery()
        if (short && has(l, "kitne baje|कितने बजे|^time(\\s|\\?|$)|what time|what's the time|samay|समय|टाइम क्या|टाइम बताओ") && !has(l, "timer|alarm")) return "It's " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
        if (short && has(l, "\\bdate\\b|tarikh|तारीख|aaj ka din|which day|कौन सा दिन")) return "Today is " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())
        waCallLocal(l)?.let { return it }
        waLocal(l)?.let { return it }
        callLocal(l)?.let { return it }
        Skills.match(l)?.let { return it }
        val m = Regex("^(?:open|launch|start)\\s+(.+)$").find(l)
            ?: Regex("^(.+?)\\s+(?:kholo|khol do|khol de|chalu karo|chalu kar do|open karo|खोलो|खोल दो|चालू करो|चालू कर दो)$").find(l)
        if (m != null && m.groupValues[1].length < 30) { val n = m.groupValues[1]; if (openApp(n)) return "Opening $n" }
        return null
    }


    private val waRe = listOf(
        Regex("^(?:send )?(?:whatsapp|व्हाट्सएप|वाट्सएप|व्हाट्सऐप|वॉट्सऐप|वॉट्सएप)(?: message| msg)?(?: to)?\\s+(.+?)\\s+(?:ko|को)\\s+(?:bolo|bol do|bhejo|bhej do|likho|message|msg|बोलो|बोल दो|भेजो|भेज दो|लिखो|मैसेज)\\s+(.+)$"),
        Regex("^(?:whatsapp|व्हाट्सएप|वाट्सएप|व्हाट्सऐप|वॉट्सऐप|वॉट्सएप)\\s+(.+?)\\s+(?:ko|को)\\s+(.+?)\\s+(?:bolo|bol do|bhejo|bhej do|likho|बोलो|बोल दो|भेजो|भेज दो|लिखो)$"),
        Regex("^(?:send (?:a )?message to|message|msg|text) (.+?)(?: saying| that| on whatsapp)\\s+(.+)$")
    )
    private val callRe = listOf(
        Regex("^(?:call|phone|dial)\\s+(.+)$"),
        Regex("^(.+?)\\s+(?:ko|को)\\s+(?:call|phone|कॉल|फोन|फ़ोन)\\s*(?:karo|kar do|kardo|lagao|laga do|करो|कर दो|लगाओ|लगा दो)?$")
    )


    private val waCallRe = listOf(
        Regex("^(?:whatsapp|व्हाट्सएप|वाट्सएप|व्हाट्सऐप|वॉट्सऐप|वॉट्सएप)\\s+(video\\s+|वीडियो\\s+)?(?:call|कॉल)\\s+(.+)$"),
        Regex("^(?:call|कॉल)\\s+(.+?)\\s+(?:on|par|pe|पर|से)\\s+(?:whatsapp|व्हाट्सएप|वाट्सएप)$"),
        Regex("^(.+?)\\s+(?:ko|को)\\s+(?:whatsapp|व्हाट्सएप|वाट्सएप|व्हाट्सऐप)\\s*(?:par|pe|पर|से)?\\s+(video\\s+|वीडियो\\s+)?(?:call|कॉल)\\s*(?:karo|kar do|lagao|laga do|करो|कर दो|लगाओ|लगा दो)?$")
    )
    private fun waCallLocal(l: String): String? {
        for ((idx, re) in waCallRe.withIndex()) {
            val m = re.find(l) ?: continue
            val video: Boolean; val who: String
            if (idx == 0) { video = m.groupValues[1].isNotBlank(); who = m.groupValues[2].trim() }
            else if (idx == 1) { video = false; who = m.groupValues[1].trim() }
            else { who = m.groupValues[1].trim(); video = m.groupValues[2].isNotBlank() }
            if (who.isEmpty() || who.split(" ").size > 3 || Regex("[\\u0900-\\u097F]").containsMatchIn(who)) continue
            Thread { Brain.notice(whatsappCall(who, video)) }.start()
            return (if (video) "Video calling " else "Calling ") + who + " on WhatsApp"
        }
        return null
    }

    private fun waLocal(l: String): String? {
        for (re in waRe) {
            val m = re.find(l) ?: continue
            val who = m.groupValues[1].trim(); val msg = m.groupValues[2].trim()
            if (who.isEmpty() || msg.isEmpty() || who.split(" ").size > 3 || Regex("[\\u0900-\\u097F]").containsMatchIn(who)) continue
            Thread { Brain.notice(whatsapp(who, msg)) }.start()
            return "Okay, sending to $who"
        }
        return null
    }

    private fun callLocal(l: String): String? {
        for (re in callRe) {
            val m = re.find(l) ?: continue
            val who = m.groupValues[1].trim()
            if (who.isEmpty() || who.length > 25 || who.split(" ").size > 3 || Regex("[\\u0900-\\u097F]").containsMatchIn(who)) continue
            Thread { Brain.notice(call(who)) }.start()
            return "Calling $who"
        }
        return null
    }

    private fun torch(l: String): String = try {
        val cm = ctx().getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        torch = if (has(l, "off|band|बंद")) false else if (has(l, "\\bon\\b|chalu|चालू|जला")) true else !torch
        cm.setTorchMode(id, torch); if (torch) "Torch on" else "Torch off"
    } catch (e: Exception) { "Torch is not available on this phone" }

    private fun battery(): String {
        val bm = ctx().getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return "Battery is " + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " percent" + (if (bm.isCharging) " and charging" else "")
    }

    private fun volume(l: String): String? {
        val am = ctx().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (has(l, "unmute|अनम्यूट")) { return try { am.ringerMode = AudioManager.RINGER_MODE_NORMAL; "Phone unmuted" } catch (e: Exception) { "Allow Do Not Disturb access in Settings first" } }
        if (has(l, "mute|म्यूट|silent|साइलेंट")) { return try { am.ringerMode = AudioManager.RINGER_MODE_SILENT; "Phone muted" } catch (e: Exception) { "Allow Do Not Disturb access in Settings first" } }
        val num = Regex("(\\d{1,3})").find(l)
        if (num != null) { val pct = num.groupValues[1].toInt().coerceIn(0, 100); am.setStreamVolume(AudioManager.STREAM_MUSIC, max * pct / 100, AudioManager.FLAG_SHOW_UI); return "Volume $pct percent" }
        if (has(l, "full|max|पूरा")) { am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI); return "Volume full" }
        if (has(l, "badha|increase|up\\b|zyada|ज्यादा|बढ़ा|बढा")) { repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }; return "Volume up" }
        if (has(l, "kam|ghata|decrease|down\\b|कम|घटा|low")) { repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }; return "Volume down" }
        return null
    }

    private fun music(l: String): String {
        val code = when {
            has(l, "next|skip|agla|अगला") -> KeyEvent.KEYCODE_MEDIA_NEXT
            has(l, "previous|pichla|पिछला") -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            has(l, "pause|रोक|band|बंद|stop") -> KeyEvent.KEYCODE_MEDIA_PAUSE
            else -> KeyEvent.KEYCODE_MEDIA_PLAY
        }
        val am = ctx().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return "Okay"
    }

    private fun timerText(l: String): String? {
        val m = Regex("(\\d+)\\s*(second|sec|सेकंड|सेकेंड|minute|min|मिनट|hour|ghant|घंट)").find(l) ?: return null
        val n = m.groupValues[1].toInt(); val u = m.groupValues[2]
        val secs = if (u.startsWith("h") || u.startsWith("घंट") || u.startsWith("g")) n * 3600 else if (u.startsWith("m") || u.startsWith("मिन")) n * 60 else n
        setTimer(secs, ""); return "Timer set for " + m.groupValues[0]
    }

    private fun alarmText(l: String): String? {
        val m = Regex("(\\d{1,2})[:.](\\d{2})").find(l)
        var h: Int; var min = 0
        if (m != null) { h = m.groupValues[1].toInt(); min = m.groupValues[2].toInt() }
        else { val m2 = Regex("(\\d{1,2})\\s*(baje|बजे|am|pm)?").find(l) ?: return null; h = m2.groupValues[1].toInt() }
        val pm = has(l, "\\bpm\\b|p\\.m|shaam|sham|evening|raat|night|dopahar|शाम|रात|दोपहर")
        if (pm && h < 12) h += 12
        if (!pm && h == 12 && has(l, "subah|सुबह|morning|\\bam\\b")) h = 0
        if (h > 23 || min > 59) return null
        setAlarm(h, min, ""); return "Alarm set for " + h + ":" + String.format("%02d", min)
    }

    fun setTimer(secs: Int, label: String) {
        launch(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, secs).putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
    }
    fun setAlarm(h: Int, m: Int, label: String) {
        launch(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m).putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
    }
    fun alarmArg(arg: String): String {
        val p = arg.split("|"); val t = p[0].trim().split(":")
        val h = t.getOrNull(0)?.trim()?.toIntOrNull() ?: return "Could not understand the alarm time."
        setAlarm(h, t.getOrNull(1)?.trim()?.toIntOrNull() ?: 0, p.getOrElse(1) { "" }.trim()); return ""
    }
    fun timerArg(arg: String): String {
        val p = arg.split("|"); val s = p[0].trim().toIntOrNull() ?: return "Could not understand the timer."
        setTimer(s, p.getOrElse(1) { "" }.trim()); return ""
    }

    fun openApp(name: String): Boolean {
        val pm = ctx().packageManager
        val n = name.trim().removeSuffix(" app")
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val r = apps.firstOrNull { it.loadLabel(pm).toString().equals(n, true) } ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(n, true) }
        val i = r?.let { pm.getLaunchIntentForPackage(it.activityInfo.packageName) } ?: return false
        launch(i); return true
    }

    // ---------- contacts, calls, messages ----------
    fun resolve(name: String): String? {
        if (name.count { it.isDigit() } >= 7) return name
        if (!granted(Manifest.permission.READ_CONTACTS)) { note = "Allow Contacts permission in JARVIS Settings so I can find $name."; toast(note); return null }
        val seen = LinkedHashMap<String, String>()
        ctx().contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME), Phone.DISPLAY_NAME + " LIKE ?", arrayOf("%" + name.trim() + "%"), null)?.use { c ->
            while (c.moveToNext()) { val nm = c.getString(1) ?: continue; if (!seen.containsKey(nm)) seen[nm] = c.getString(0) ?: "" }
        }
        if (seen.isEmpty()) { note = "I couldn't find $name in your contacts."; toast(note); return null }
        val exact = seen.keys.firstOrNull { it.equals(name.trim(), true) }
        if (seen.size > 1 && exact == null) { note = "Several contacts match: " + seen.keys.take(4).joinToString(", ") + ". Say the full name."; toast(note); return null }
        return seen[exact ?: seen.keys.first()]
    }

    fun norm(num: String): String {
        var d = num.filter { it.isDigit() }
        if (d.startsWith("00")) d = d.drop(2)
        if (d.length == 11 && d.startsWith("0")) d = "91" + d.drop(1)
        if (d.length == 10) d = "91$d"
        return d
    }

    fun whatsapp(target: String, msg: String): String {
        val num = resolve(target) ?: return note
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + norm(num) + "?text=" + Uri.encode(msg)))
        val pm = ctx().packageManager
        val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { try { pm.getPackageInfo(it, 0); true } catch (e: Exception) { false } }
        if (pkg != null) i.setPackage(pkg)
        launch(i)
        if (!Brain.flag("autosend", true)) return ""
        val s = JarvisService.i ?: return "Message is typed. Turn on Phone control so I can press Send."
        Thread.sleep(3000)
        val seen = s.screenText() ?: ""
        if (!seen.contains(msg.take(12))) s.type(msg)
        repeat(6) { if (s.tapAny(listOf("Send", "भेजें"))) return ""; Thread.sleep(1200) }
        return "I typed the message but could not find the Send button."
    }

    fun call(target: String): String {
        val num = resolve(target) ?: return note
        val tel = Uri.parse("tel:" + num.filter { it.isDigit() || it == '+' })
        val auto = Brain.flag("autosend", true)
        if (auto && granted(Manifest.permission.CALL_PHONE)) { launch(Intent(Intent.ACTION_CALL, tel)); return "" }
        launch(Intent(Intent.ACTION_DIAL, tel))
        val s = JarvisService.i
        if (auto && s != null) repeat(4) { Thread.sleep(1500); if (s.tapAny(listOf("Call", "dial", "कॉल"))) return "" }
        return ""
    }


    fun whatsappCall(name: String, video: Boolean): String {
        if (!granted(Manifest.permission.READ_CONTACTS)) { note = "Allow Contacts permission in JARVIS Settings so I can find $name."; toast(note); return note }
        val mime = if (video) "vnd.android.cursor.item/vnd.com.whatsapp.video.call" else "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        var id = -1L
        ctx().contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DISPLAY_NAME),
            ContactsContract.Data.MIMETYPE + "=? AND " + ContactsContract.Data.DISPLAY_NAME + " LIKE ?", arrayOf(mime, "%" + name.trim() + "%"), null)?.use { c ->
            if (c.moveToFirst()) id = c.getLong(0)
        }
        val s = JarvisService.i
        if (id >= 0) {
            launch(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.contacts/data/$id"), mime).setPackage("com.whatsapp"))
        } else {
            val num = resolve(name) ?: return note
            launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + norm(num))).setPackage("com.whatsapp"))
            if (s == null) return "Chat opened. Turn on Phone control so I can press the call button."
            Thread.sleep(3000)
            val label = if (video) listOf("Video call", "वीडियो कॉल") else listOf("Voice call", "Audio call", "वॉइस कॉल")
            if (!s.tapAny(label)) return "I opened the chat but could not find the call button."
        }
        if (s != null && Brain.flag("autosend", true)) repeat(4) { Thread.sleep(1500); if (s.tapAny(listOf("Call", "CALL", "कॉल"))) return "" }
        return ""
    }

    fun sms(target: String, msg: String): String {
        val num = resolve(target) ?: return note
        if (!granted(Manifest.permission.SEND_SMS)) return "Allow the SMS permission in JARVIS Settings first."
        val sm: SmsManager = if (Build.VERSION.SDK_INT >= 31) ctx().getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        sm.sendMultipartTextMessage(num.filter { it.isDigit() || it == '+' }, null, sm.divideMessage(msg), null, null)
        return "Message sent."
    }
}
