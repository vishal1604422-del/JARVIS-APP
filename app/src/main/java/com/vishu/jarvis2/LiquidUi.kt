package com.vishu.jarvis2

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Helpers for soft, wobbling "liquid" shapes. */
object Liquid {
    /** Builds a smooth closed blob around (cx, cy). [wob] holds one wobble phase per point. */
    fun blob(path: Path, cx: Float, cy: Float, r: Float, wob: FloatArray, time: Float, amp: Float, speed: Float) {
        val n = wob.size
        val px = FloatArray(n)
        val py = FloatArray(n)
        for (i in 0 until n) {
            val a = (i / n.toFloat()) * 6.2831855f
            val rr = r * (1f + amp * sin(time * speed + wob[i]))
            px[i] = cx + cos(a) * rr
            py[i] = cy + sin(a) * rr
        }
        path.reset()
        path.moveTo((px[n - 1] + px[0]) / 2f, (py[n - 1] + py[0]) / 2f)
        for (i in 0 until n) {
            val j = (i + 1) % n
            path.quadTo(px[i], py[i], (px[i] + px[j]) / 2f, (py[i] + py[j]) / 2f)
        }
        path.close()
    }

    fun phases(n: Int, seed: Long): FloatArray {
        val r = java.util.Random(seed)
        return FloatArray(n) { r.nextFloat() * 6.2832f }
    }
}

/**
 * A see-through "liquid glass" button. The edge wobbles like water, it squishes when pressed,
 * sends a ripple from the finger, and glows in the color of what JARVIS is doing.
 */
class LiquidButton(ctx: Context, private val kind: Int) : View(ctx) {
    companion object {
        const val MIC = 0
        const val SEND = 1
        const val LIVE = 2
        const val END = 3
        const val MUTE = 4
    }

    var busy = false
        set(v) {
            field = v
            invalidate()
        }

    var muted = false
        set(v) {
            field = v
            invalidate()
        }

    var tint: Int? = null

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()
    private val wob = Liquid.phases(9, kind * 7L + 3L)
    private var time = 0f
    private var last = 0L
    private var press = 0f
    private var target = 0f
    private var kick = 0f
    private var rx = 0f
    private var ry = 0f
    private var ripple = -1f

    init {
        isClickable = true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                target = 1f
                rx = e.x
                ry = e.y
                ripple = 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                target = 0f
                kick = 1f
            }
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1.0e9f).coerceAtMost(0.05f)
        last = now
        time += dt
        press += (target - press) * min(1f, dt * 18f)
        kick = max(0f, kick - dt * 2.2f)
        if (ripple >= 0f) {
            ripple += dt * 2.2f
            if (ripple > 1f) ripple = -1f
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val state = UiBus.state
        val base = tint ?: if (kind == MIC) UiTheme.stateColor(state) else UiTheme.accent
        val lvl = if (kind == MIC && state == "listening") JarvisVoice.level else 0f
        val amp = 0.022f + 0.05f * press + 0.05f * kick * abs(sin(time * 22f)) + 0.05f * lvl
        val r = s * 0.5f * 0.86f * (1f - 0.07f * press)

        // soft glow around the glass
        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, s * 0.62f, UiTheme.alpha(base, 80), UiTheme.alpha(base, 0), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, s * 0.62f, p)

        // the glass body
        Liquid.blob(path, cx, cy, r, wob, time, amp, 2.2f)
        p.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(UiTheme.alpha(Color.WHITE, 66), UiTheme.alpha(base, 44), UiTheme.alpha(Color.WHITE, 16)),
            null, Shader.TileMode.CLAMP
        )
        c.drawPath(path, p)

        c.save()
        c.clipPath(path)
        p.shader = RadialGradient(cx, cy + r * 0.75f, r * 1.2f, UiTheme.alpha(base, 100), UiTheme.alpha(base, 0), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.3f, p)
        if (ripple >= 0f) {
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = s * 0.04f
            p.color = UiTheme.alpha(Color.WHITE, (130 * (1f - ripple)).toInt())
            c.drawCircle(rx, ry, ripple * s * 0.8f, p)
        }
        c.restore()

        // glass edge
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1f, s * 0.026f)
        p.color = UiTheme.alpha(Color.WHITE, 125)
        c.drawPath(path, p)
        p.strokeWidth = max(1f, s * 0.016f)
        p.color = UiTheme.alpha(base, 150)
        c.save()
        c.translate(0f, s * 0.012f)
        c.drawPath(path, p)
        c.restore()

        // shiny reflection on the top-left
        oval.set(cx - r * 0.62f, cy - r * 0.82f, cx + r * 0.18f, cy - r * 0.32f)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, oval.top, 0f, oval.bottom, UiTheme.alpha(Color.WHITE, 140), UiTheme.alpha(Color.WHITE, 0), Shader.TileMode.CLAMP)
        c.drawOval(oval, p)
        p.shader = null

        drawIcon(c, cx, cy, s)
        postInvalidateOnAnimation()
    }

    private fun drawIcon(c: Canvas, cx: Float, cy: Float, s: Float) {
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = s * 0.055f
        p.color = UiTheme.alpha(Color.WHITE, 245)
        when (kind) {
            MIC, MUTE -> {
                oval.set(cx - s * 0.075f, cy - s * 0.22f, cx + s * 0.075f, cy + s * 0.04f)
                p.style = Paint.Style.FILL
                c.drawRoundRect(oval, s * 0.075f, s * 0.075f, p)
                p.style = Paint.Style.STROKE
                oval.set(cx - s * 0.15f, cy - s * 0.13f, cx + s * 0.15f, cy + s * 0.13f)
                c.drawArc(oval, 0f, 180f, false, p)
                c.drawLine(cx, cy + s * 0.13f, cx, cy + s * 0.21f, p)
                c.drawLine(cx - s * 0.07f, cy + s * 0.21f, cx + s * 0.07f, cy + s * 0.21f, p)
                if (kind == MUTE && muted) {
                    p.color = 0xFFFB7185.toInt()
                    c.drawLine(cx - s * 0.2f, cy - s * 0.2f, cx + s * 0.2f, cy + s * 0.2f, p)
                }
            }
            SEND -> {
                if (busy) {
                    val rr = s * 0.2f
                    oval.set(cx - rr, cy - rr, cx + rr, cy + rr)
                    val a = (System.nanoTime() / 1_000_000L % 900L) / 900f * 360f
                    c.drawArc(oval, a, 250f, false, p)
                } else {
                    val pl = Path()
                    pl.moveTo(cx - s * 0.18f, cy - s * 0.18f)
                    pl.lineTo(cx + s * 0.24f, cy)
                    pl.lineTo(cx - s * 0.18f, cy + s * 0.18f)
                    pl.lineTo(cx - s * 0.08f, cy)
                    pl.close()
                    p.style = Paint.Style.FILL
                    c.drawPath(pl, p)
                }
            }
            LIVE -> {
                p.strokeWidth = s * 0.07f
                for (i in -2..2) {
                    val hgt = s * (0.07f + 0.1f * abs(sin(time * 3f + i * 0.9f))) * (1f - abs(i) * 0.18f)
                    val x = cx + i * s * 0.12f
                    c.drawLine(x, cy - hgt, x, cy + hgt, p)
                }
            }
            else -> {
                p.strokeWidth = s * 0.07f
                p.color = 0xFFFFB4B4.toInt()
                val d = s * 0.16f
                c.drawLine(cx - d, cy - d, cx + d, cy + d, p)
                c.drawLine(cx - d, cy + d, cx + d, cy - d, p)
            }
        }
    }
}

/** The big breathing liquid blob of the Live screen. It moves with your voice and with JARVIS's voice. */
class LiquidBlob(ctx: Context) : View(ctx) {
    private val wobs = arrayOf(Liquid.phases(11, 5L), Liquid.phases(11, 9L), Liquid.phases(11, 13L))
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()
    private var time = 0f
    private var last = 0L
    private var amp = 0f

    init {
        isClickable = true
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1.0e9f).coerceAtMost(0.05f)
        last = now
        time += dt

        val state = UiBus.state
        val target = when (state) {
            "listening" -> 0.25f + JarvisVoice.level * 0.9f
            "thinking" -> 0.55f + 0.2f * sin(time * 5f)
            "speaking" -> 0.5f + 0.4f * abs(sin(time * 7.3f) * cos(time * 2.9f)) + 0.1f * abs(sin(time * 19f))
            "sleeping" -> 0.08f
            else -> 0.05f
        }
        amp += (target - amp) * 0.14f
        val col = UiTheme.stateColor(state)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r0 = min(w, h) * 0.27f

        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r0 * 2.3f, UiTheme.alpha(col, 70 + (amp * 80f).toInt()), UiTheme.alpha(col, 0), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r0 * 2.3f, p)

        if (state == "speaking") {
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = r0 * 0.03f
            for (k in 0 until 3) {
                val f = ((time * 0.7f + k / 3f) % 1f)
                p.color = UiTheme.alpha(col, (110 * (1f - f)).toInt())
                c.drawCircle(cx, cy, r0 * (1.1f + f * 0.9f), p)
            }
            p.style = Paint.Style.FILL
        }

        for (k in 0 until 3) {
            val r = r0 * (1f - 0.1f * k) * (1f + 0.04f * sin(time * 1.3f + k))
            Liquid.blob(path, cx, cy, r, wobs[k], time, 0.05f + amp * 0.17f * (1f - 0.2f * k), 1.5f + k * 0.7f)
            p.shader = RadialGradient(
                cx - r * 0.3f, cy - r * 0.35f, r * 1.35f,
                intArrayOf(UiTheme.alpha(Color.WHITE, 92 - 20 * k), UiTheme.alpha(col, 125 - 25 * k), UiTheme.alpha(col, 18)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            c.drawPath(path, p)
            if (k == 0) {
                p.shader = null
                p.style = Paint.Style.STROKE
                p.strokeWidth = r0 * 0.02f
                p.color = UiTheme.alpha(Color.WHITE, 110)
                c.drawPath(path, p)
                p.style = Paint.Style.FILL
            }
        }

        oval.set(cx - r0 * 0.62f, cy - r0 * 0.85f, cx + r0 * 0.1f, cy - r0 * 0.35f)
        p.shader = LinearGradient(0f, oval.top, 0f, oval.bottom, UiTheme.alpha(Color.WHITE, 130), UiTheme.alpha(Color.WHITE, 0), Shader.TileMode.CLAMP)
        c.drawOval(oval, p)
        p.shader = null
        postInvalidateOnAnimation()
    }
}

/** Full-screen live voice conversation. Just talk; JARVIS listens, thinks and answers by voice. */
class LiveView(private val act: Activity, private val onClose: () -> Unit) : FrameLayout(act) {
    private val tState = TextView(act)
    private val tYou = TextView(act)
    private val tJarvis = TextView(act)
    private val muteBtn = LiquidButton(act, LiquidButton.MUTE)
    private val stateL: (String) -> Unit = { refresh() }
    private val msgL: () -> Unit = { refresh() }

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(0xF5040210.toInt())
        visibility = View.GONE
        isClickable = true

        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.fitsSystemWindows = true
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(20), dp(12), dp(20), dp(16))

        tState.textSize = 15f
        tState.letterSpacing = 0.12f
        tState.typeface = Typeface.create(UiTheme.mono, Typeface.BOLD)
        tState.gravity = Gravity.CENTER
        col.addView(tState, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val blob = LiquidBlob(act)
        blob.setOnClickListener { JarvisVoice.stop() }
        col.addView(blob, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        tYou.textSize = 14f
        tYou.setTextColor(UiTheme.dim)
        tYou.typeface = UiTheme.mono
        tYou.gravity = Gravity.CENTER
        tJarvis.textSize = 17f
        tJarvis.setTextColor(UiTheme.text)
        tJarvis.gravity = Gravity.CENTER
        tJarvis.setPadding(0, dp(6), 0, dp(10))
        col.addView(tYou, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(tJarvis, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(act)
        row.gravity = Gravity.CENTER
        muteBtn.setOnClickListener {
            JarvisVoice.liveMuted = !JarvisVoice.liveMuted
            muteBtn.muted = JarvisVoice.liveMuted
            refresh()
        }
        val lp1 = LinearLayout.LayoutParams(dp(64), dp(64))
        lp1.rightMargin = dp(26)
        row.addView(muteBtn, lp1)
        val end = LiquidButton(act, LiquidButton.END)
        end.setOnClickListener { onClose() }
        row.addView(end, LinearLayout.LayoutParams(dp(78), dp(78)))
        col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        addView(col, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun open() {
        UiBus.stateListeners.add(stateL)
        UiBus.messageListeners.add(msgL)
        muteBtn.muted = JarvisVoice.liveMuted
        refresh()
        alpha = 0f
        visibility = View.VISIBLE
        animate().alpha(1f).setDuration(220).start()
    }

    fun close() {
        UiBus.stateListeners.remove(stateL)
        UiBus.messageListeners.remove(msgL)
        animate().alpha(0f).setDuration(180).withEndAction { visibility = View.GONE }.start()
    }

    val isOpen: Boolean get() = visibility == View.VISIBLE

    private fun refresh() {
        val st = UiBus.state
        tState.text = if (JarvisVoice.liveMuted) "म्यूट है" else when (st) {
            "listening" -> "सुन रहा हूँ…"
            "thinking" -> "सोच रहा हूँ…"
            "speaking" -> "बोल रहा हूँ…"
            "sleeping" -> "सो रहा हूँ, बोलो: ${JarvisVoice.wakeWord} on"
            else -> "शुरू हो रहा है…"
        }
        tState.setTextColor(UiTheme.stateColor(st).let { if (st == "sleeping" || st == "stopped") UiTheme.dim else it })
        val you = UiBus.messages.lastOrNull { it.fromUser }?.text ?: ""
        val jar = UiBus.messages.lastOrNull { !it.fromUser }?.text ?: ""
        tYou.text = if (you.isEmpty()) "" else "आप: " + you.take(90)
        tJarvis.text = jar.take(160)
    }
}
