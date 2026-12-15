package com.vishu.jarvis2

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/** true while the JARVIS screen is on the display (the floating icon hides then). */
object AppState {
    @Volatile var visible = false
}

/** Colors and the look choices (avatar, accent color, floating icon). Saved on the phone. */
object UiTheme {
    val bg = 0xFF05030D.toInt()
    val text = 0xFFEAE4FF.toInt()
    val dim = 0xFF8E86B5.toInt()
    val amber = 0xFFFFB347.toInt()
    val cyan = 0xFF22D3EE.toInt()
    val accents = intArrayOf(0xFFB066FF.toInt(), 0xFF22D3EE.toInt(), 0xFF34D399.toInt(), 0xFFFB923C.toInt())
    val accentNames = listOf("बैंगनी", "नीला", "हरा", "नारंगी")
    val mono: Typeface = Typeface.MONOSPACE

    @Volatile var accentIndex = 0
    @Volatile var avatar = 0          // 0 = brain, 1 = orb
    @Volatile var bubbleOn = true     // small floating icon after the app is closed

    val accent: Int get() = accents[accentIndex.coerceIn(0, accents.size - 1)]

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("jarvis_ui", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = sp(ctx)
        accentIndex = p.getInt("accent", 0)
        avatar = p.getInt("avatar", 0)
        bubbleOn = p.getBoolean("bubble", true)
    }

    fun save(ctx: Context) {
        sp(ctx).edit().putInt("accent", accentIndex).putInt("avatar", avatar).putBoolean("bubble", bubbleOn).apply()
    }

    fun alpha(c: Int, a: Int): Int = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    /** Color that tells what JARVIS is doing right now. */
    fun stateColor(state: String): Int = when (state) {
        "listening" -> accent
        "thinking" -> amber
        "speaking" -> cyan
        "sleeping" -> alpha(accent, 120)
        else -> 0xFF6B6488.toInt()
    }

    fun box(ctx: Context, fillAlpha: Int = 26, strokeAlpha: Int = 150, radiusDp: Float = 8f, color: Int = accent): GradientDrawable {
        val density = ctx.resources.displayMetrics.density
        val d = GradientDrawable()
        d.setColor(alpha(color, fillAlpha))
        d.cornerRadius = radiusDp * density
        d.setStroke(maxOf(1, density.toInt()), alpha(color, strokeAlpha))
        return d
    }
}

/**
 * Hub between the voice engine and the screens (chat list, status, floating icon).
 * Everything here is delivered on the main thread.
 */
object UiBus {
    class Msg(val fromUser: Boolean, val text: String)

    private val main = Handler(Looper.getMainLooper())

    val messages = ArrayList<Msg>()
    val stateListeners = CopyOnWriteArrayList<(String) -> Unit>()
    val messageListeners = CopyOnWriteArrayList<() -> Unit>()
    val busyListeners = CopyOnWriteArrayList<() -> Unit>()
    val uiListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile var state = "stopped"
    @Volatile var busy = ""          // "", "sending", "thinking"

    fun install() {
        JarvisVoice.onState = { s -> main.post { changeState(s) } }
        JarvisVoice.onHeard = { t -> main.post { addUser(t) } }
        JarvisVoice.onSaid = { t -> main.post { addJarvis(t) } }
    }

    fun changeState(s: String) {
        state = s
        stateListeners.forEach { it(s) }
    }

    fun changeBusy(b: String) {
        busy = b
        busyListeners.forEach { it() }
    }

    fun addUser(t: String) {
        messages.add(Msg(true, t))
        trim()
        busy = "sending"
        busyListeners.forEach { it() }
        messageListeners.forEach { it() }
        main.postDelayed({ if (busy == "sending") changeBusy("thinking") }, 350)
    }

    fun addJarvis(t: String) {
        messages.add(Msg(false, t))
        trim()
        changeBusy("")
        messageListeners.forEach { it() }
    }

    /** A welcome line that does not touch the busy indicator. */
    fun addNote(t: String) {
        messages.add(Msg(false, t))
        trim()
        messageListeners.forEach { it() }
    }

    fun uiChanged() {
        main.post { uiListeners.forEach { it() } }
    }

    private fun trim() {
        while (messages.size > 60) messages.removeAt(0)
    }
}

/** Voice commands for the look of the app. */
object UiCommands {
    private fun has(t: String, vararg k: String) = k.any { t.contains(it) }

    fun run(ctx: Context, t: String): String? {
        val app = ctx.applicationContext
        UiTheme.load(app)

        if (has(t, "avatar badlo", "अवतार बदलो")) {
            UiTheme.avatar = if (UiTheme.avatar == 0) 1 else 0
            UiTheme.save(app); UiBus.uiChanged()
            return if (UiTheme.avatar == 0) "ब्रेन अवतार लगा दिया" else "ऑर्ब अवतार लगा दिया"
        }
        if (has(t, "brain avatar", "ब्रेन अवतार", "दिमाग वाला अवतार")) {
            UiTheme.avatar = 0; UiTheme.save(app); UiBus.uiChanged(); return "ब्रेन अवतार लगा दिया"
        }
        if (has(t, "orb avatar", "ऑर्ब अवतार", "गोले वाला अवतार")) {
            UiTheme.avatar = 1; UiTheme.save(app); UiBus.uiChanged(); return "ऑर्ब अवतार लगा दिया"
        }

        if (has(t, "theme", "थीम", "रंग", "color")) {
            val idx = when {
                has(t, "purple", "बैंगनी", "baingani") -> 0
                has(t, "blue", "cyan", "नीला", "नीली", "neela") -> 1
                has(t, "green", "हरा", "हरी", "hara") -> 2
                has(t, "orange", "नारंगी", "narangi") -> 3
                else -> -1
            }
            if (idx >= 0) {
                UiTheme.accentIndex = idx
                UiTheme.save(app); UiBus.uiChanged()
                return "ठीक है, अब ${UiTheme.accentNames[idx]} रंग की थीम है"
            }
        }

        if (has(t, "floating icon band", "फ्लोटिंग आइकन बंद", "छोटा आइकन बंद", "chhota icon band")) {
            UiTheme.bubbleOn = false; UiTheme.save(app); JarvisBubble.refresh(app)
            return "छोटा आइकन बंद कर दिया"
        }
        if (has(t, "floating icon chalu", "फ्लोटिंग आइकन चालू", "छोटा आइकन चालू", "chhota icon chalu")) {
            UiTheme.bubbleOn = true; UiTheme.save(app); JarvisBubble.refresh(app)
            return if (JarvisBubble.canOverlay(app)) "छोटा आइकन चालू कर दिया"
            else "चालू कर दिया, पर पहले सेटिंग में 'दूसरे ऐप के ऊपर दिखाना' की permission दो"
        }

        if (has(t, "apni settings kholo", "अपनी सेटिंग खोलो", "jarvis ki settings", "जार्विस की सेटिंग")) {
            val i = Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra("open_settings", true)
            return try {
                app.startActivity(i)
                "JARVIS की सेटिंग खोल रहा हूँ"
            } catch (e: Exception) {
                "सेटिंग नहीं खुल पाई"
            }
        }
        return null
    }
}
