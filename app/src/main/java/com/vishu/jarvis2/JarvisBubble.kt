package com.vishu.jarvis2

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.sin

/**
 * A tiny glowing icon that floats on the screen while JARVIS is listening but the app is closed.
 * Drag it anywhere, tap it to open JARVIS. Its color shows what JARVIS is doing.
 * Needs the "display over other apps" permission (Settings screen has a button for it).
 */
object JarvisBubble {
    private val main = Handler(Looper.getMainLooper())
    private var view: BubbleView? = null

    fun canOverlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    /** Shows or hides the icon depending on: listening service alive, app closed, switch on, permission given. */
    fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        main.post {
            UiTheme.load(app)
            val want = JarvisVoiceService.running && !AppState.visible && UiTheme.bubbleOn && canOverlay(app)
            if (want) show(app) else hide(app)
        }
    }

    @Suppress("DEPRECATION")
    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

    private fun show(app: Context) {
        if (view != null) return
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = app.resources.displayMetrics.density
        val size = (46 * d).toInt()
        val sp = app.getSharedPreferences("jarvis_ui", Context.MODE_PRIVATE)
        val lp = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = sp.getInt("bx", 0)
        lp.y = sp.getInt("by", (220 * d).toInt())
        val v = BubbleView(app, wm, lp)
        try {
            wm.addView(v, lp)
            view = v
        } catch (e: Exception) {
            view = null
        }
    }

    private fun hide(app: Context) {
        val v = view ?: return
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            wm.removeView(v)
        } catch (e: Exception) {
            // already gone
        }
        view = null
    }
}

private class BubbleView(
    ctx: Context,
    private val wm: WindowManager,
    private val lp: WindowManager.LayoutParams
) : View(ctx) {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var time = 0f
    private var last = 0L
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1.0e9f).coerceAtMost(0.05f)
        last = now
        time += dt

        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val state = UiBus.state
        val col = UiTheme.stateColor(state)
        val busy = state == "listening" || state == "thinking" || state == "speaking"
        val pulse = 0.5f + 0.5f * sin(time * (if (busy) 4f else 1.5f))

        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx, cy, s * 0.5f,
            intArrayOf(UiTheme.alpha(col, 110 + (pulse * 100f).toInt()), UiTheme.alpha(col, 0)),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, s * 0.5f, p)

        p.shader = RadialGradient(
            cx - s * 0.06f, cy - s * 0.08f, s * 0.28f,
            intArrayOf(UiTheme.alpha(Color.WHITE, 235), UiTheme.alpha(col or 0xFF000000.toInt(), 240), UiTheme.alpha(col or 0xFF000000.toInt(), 150)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, s * 0.26f, p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.05f
        p.strokeCap = Paint.Cap.ROUND
        p.color = UiTheme.alpha(col, 220)
        oval.set(cx - s * 0.36f, cy - s * 0.36f, cx + s * 0.36f, cy + s * 0.36f)
        c.drawArc(oval, time * (if (busy) 200f else 50f), 110f, false, p)

        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                startX = lp.x
                startY = lp.y
                moved = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX
                val dy = e.rawY - downY
                if (abs(dx) > 8f || abs(dy) > 8f) moved = true
                if (moved) {
                    lp.x = (startX + dx).toInt()
                    lp.y = (startY + dy).toInt()
                    try {
                        wm.updateViewLayout(this, lp)
                    } catch (ex: Exception) {
                        // window already removed
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    performClick()
                    val i = Intent(context, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    try {
                        context.startActivity(i)
                    } catch (ex: Exception) {
                        // cannot open from here
                    }
                } else {
                    context.getSharedPreferences("jarvis_ui", Context.MODE_PRIVATE)
                        .edit().putInt("bx", lp.x).putInt("by", lp.y).apply()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
