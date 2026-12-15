package com.vishu.jarvis2

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The JARVIS face. Style 0 = glowing neural brain, style 1 = energy orb.
 * It reacts to the state (sleeping / listening / thinking / speaking) and to the microphone level.
 */
class AvatarView(ctx: Context) : View(ctx) {

    companion object {
        private const val NODES = 190
        private const val MAXP = 48
        private const val BARS = 72
    }

    var style = 0
        set(v) {
            field = v
            invalidate()
        }

    private val rnd = java.util.Random(11)
    private val nx = FloatArray(NODES)
    private val ny = FloatArray(NODES)
    private val ph = FloatArray(NODES)
    private var count = 0
    private var ea = IntArray(0)
    private var eb = IntArray(0)

    private var pts = FloatArray(NODES * 2)
    private var lines = FloatArray(0)
    private val bright = FloatArray(NODES * 2)

    private val pulseE = IntArray(MAXP)
    private val pulseT = FloatArray(MAXP)
    private val pulseS = FloatArray(MAXP)
    private var pulses = 0

    private val barLines = FloatArray(BARS * 4)

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var last = 0L
    private var time = 0f
    private var amp = 0f
    private var cx = 0f
    private var cy = 0f
    private var sc = 1f

    private var auraShader: Shader? = null
    private var auraKey = 0
    private var orbShader: Shader? = null
    private var orbKey = 0

    private val lobes = arrayOf(
        floatArrayOf(0.00f, -0.08f, 0.92f, 0.60f),
        floatArrayOf(0.60f, -0.12f, 0.42f, 0.46f),
        floatArrayOf(-0.62f, -0.05f, 0.38f, 0.44f),
        floatArrayOf(0.12f, 0.36f, 0.58f, 0.26f),
        floatArrayOf(-0.52f, 0.42f, 0.30f, 0.20f),
        floatArrayOf(0.02f, 0.62f, 0.09f, 0.18f)
    )

    private fun inside(x: Float, y: Float): Boolean {
        for (l in lobes) {
            val dx = (x - l[0]) / l[2]
            val dy = (y - l[1]) / l[3]
            if (dx * dx + dy * dy <= 1f) return true
        }
        return false
    }

    init {
        var tries = 0
        while (count < NODES && tries < 30000) {
            tries++
            val x = rnd.nextFloat() * 2.4f - 1.2f
            val y = rnd.nextFloat() * 1.7f - 0.85f
            if (!inside(x, y)) continue
            var ok = true
            for (i in 0 until count) {
                val dx = nx[i] - x
                val dy = ny[i] - y
                if (dx * dx + dy * dy < 0.0016f) { ok = false; break }
            }
            if (!ok) continue
            nx[count] = x
            ny[count] = y
            ph[count] = rnd.nextFloat() * 6.28f
            count++
        }
        val a0 = ArrayList<Int>()
        val b0 = ArrayList<Int>()
        val seen = HashSet<Int>()
        for (i in 0 until count) {
            val best = IntArray(3) { -1 }
            val bd = FloatArray(3) { 1f }
            for (j in 0 until count) {
                if (j == i) continue
                val dx = nx[i] - nx[j]
                val dy = ny[i] - ny[j]
                val d = dx * dx + dy * dy
                if (d > 0.06f || d >= bd[2]) continue
                bd[2] = d
                best[2] = j
                var k = 2
                while (k > 0 && bd[k] < bd[k - 1]) {
                    val td = bd[k]; bd[k] = bd[k - 1]; bd[k - 1] = td
                    val tj = best[k]; best[k] = best[k - 1]; best[k - 1] = tj
                    k--
                }
            }
            for (j in best) {
                if (j < 0) continue
                val a = minOf(i, j)
                val b = maxOf(i, j)
                if (seen.add(a * 1000 + b)) {
                    a0.add(a)
                    b0.add(b)
                }
            }
        }
        ea = a0.toIntArray()
        eb = b0.toIntArray()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        cx = w / 2f
        cy = h / 2f
        sc = min(w / 2.5f, h / 1.9f)
        pts = FloatArray(count * 2)
        for (i in 0 until count) {
            pts[i * 2] = cx + nx[i] * sc
            pts[i * 2 + 1] = cy + ny[i] * sc
        }
        lines = FloatArray(ea.size * 4)
        for (e in ea.indices) {
            lines[e * 4] = pts[ea[e] * 2]
            lines[e * 4 + 1] = pts[ea[e] * 2 + 1]
            lines[e * 4 + 2] = pts[eb[e] * 2]
            lines[e * 4 + 3] = pts[eb[e] * 2 + 1]
        }
        auraShader = null
        orbShader = null
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1.0e9f).coerceAtMost(0.05f)
        last = now
        time += dt

        val state = UiBus.state
        val target = when (state) {
            "sleeping" -> 0.10f
            "listening" -> 0.30f + JarvisVoice.level * 0.7f
            "thinking" -> 0.90f
            "speaking" -> 0.55f + 0.35f * abs(sin(time * 8f))
            else -> 0.05f
        }
        amp += (target - amp) * 0.12f
        val col = UiTheme.stateColor(state)

        if (style == 0) drawBrain(c, dt, col) else drawOrb(c, col)
        postInvalidateOnAnimation()
    }

    private fun aura(col: Int, radius: Float): Shader {
        val key = col xor (radius.toInt() * 31)
        val s = auraShader
        if (s != null && key == auraKey) return s
        val ns = RadialGradient(
            cx, cy, radius,
            intArrayOf(UiTheme.alpha(col or 0xFF000000.toInt(), 255), UiTheme.alpha(col or 0xFF000000.toInt(), 0)),
            null, Shader.TileMode.CLAMP
        )
        auraShader = ns
        auraKey = key
        return ns
    }

    private fun drawRings(c: Canvas, col: Int, base: Float) {
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = dp(1.4f)
        for (r in 0 until 3) {
            val rad = base * (1f + 0.16f * r)
            oval.set(cx - rad, cy - rad, cx + rad, cy + rad)
            val dir = if (r % 2 == 0) 1f else -1f
            val start = time * (18f + 9f * r) * dir
            p.color = UiTheme.alpha(col, 70 + (amp * 90f).toInt())
            for (k in 0 until 3) c.drawArc(oval, start + k * 120f, 52f, false, p)
        }
    }

    private fun drawBrain(c: Canvas, dt: Float, col: Int) {
        // soft glow behind the brain
        val radius = sc * 1.35f * (1f + 0.03f * sin(time * 1.6f) + 0.05f * amp)
        p.style = Paint.Style.FILL
        p.shader = aura(col, radius)
        p.alpha = (55 + amp * 110f).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, radius, p)
        p.shader = null

        drawRings(c, col, sc * 1.22f)

        // connections
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.BUTT
        p.strokeWidth = dp(0.9f)
        p.color = UiTheme.alpha(col, 70 + (amp * 70f).toInt())
        c.drawLines(lines, p)

        // nodes
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = dp(2.6f)
        p.color = UiTheme.alpha(col, 150)
        c.drawPoints(pts, p)

        // twinkling bright nodes
        var bn = 0
        val thr = 0.86f - amp * 0.35f
        for (i in 0 until count) {
            if (sin(time * 2.2f + ph[i]) > thr) {
                bright[bn * 2] = pts[i * 2]
                bright[bn * 2 + 1] = pts[i * 2 + 1]
                bn++
            }
        }
        if (bn > 0) {
            p.strokeWidth = dp(11f)
            p.color = UiTheme.alpha(col, 70)
            c.drawPoints(bright, 0, bn * 2, p)
            p.strokeWidth = dp(5f)
            p.color = UiTheme.alpha(Color.WHITE, 235)
            c.drawPoints(bright, 0, bn * 2, p)
        }

        // signals travelling along the connections
        if (ea.isNotEmpty()) {
            var spawn = (3f + amp * 45f) * dt
            while (spawn > 0f) {
                if (pulses < MAXP && rnd.nextFloat() < spawn) {
                    pulseE[pulses] = rnd.nextInt(ea.size)
                    pulseT[pulses] = 0f
                    pulseS[pulses] = 0.9f + rnd.nextFloat() * 1.3f
                    pulses++
                }
                spawn -= 1f
            }
        }
        p.style = Paint.Style.FILL
        var i = pulses - 1
        while (i >= 0) {
            pulseT[i] += pulseS[i] * dt
            if (pulseT[i] >= 1f) {
                pulseE[i] = pulseE[pulses - 1]
                pulseT[i] = pulseT[pulses - 1]
                pulseS[i] = pulseS[pulses - 1]
                pulses--
            } else {
                val e = pulseE[i]
                val t = pulseT[i]
                val x = lines[e * 4] + (lines[e * 4 + 2] - lines[e * 4]) * t
                val y = lines[e * 4 + 1] + (lines[e * 4 + 3] - lines[e * 4 + 1]) * t
                p.color = UiTheme.alpha(col, 110)
                c.drawCircle(x, y, dp(6f), p)
                p.color = UiTheme.alpha(Color.WHITE, 245)
                c.drawCircle(x, y, dp(2.2f), p)
            }
            i--
        }
    }

    private fun drawOrb(c: Canvas, col: Int) {
        val m = min(width, height).toFloat()
        val r0 = m * 0.22f
        val r = r0 * (1f + 0.04f * sin(time * 2f) + 0.10f * amp)

        val glow = r0 * 2.7f
        p.style = Paint.Style.FILL
        p.shader = aura(col, glow)
        p.alpha = (60 + amp * 120f).toInt().coerceIn(0, 255)
        c.drawCircle(cx, cy, glow, p)

        val key = col xor (m.toInt() * 17)
        var os = orbShader
        if (os == null || key != orbKey) {
            os = RadialGradient(
                cx - r0 * 0.25f, cy - r0 * 0.30f, r0 * 1.15f,
                intArrayOf(UiTheme.alpha(Color.WHITE, 245), UiTheme.alpha(col or 0xFF000000.toInt(), 235), UiTheme.alpha(col or 0xFF000000.toInt(), 70)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )
            orbShader = os
            orbKey = key
        }
        val k = r / r0
        c.save()
        c.scale(k, k, cx, cy)
        p.alpha = 255
        p.shader = os
        c.drawCircle(cx, cy, r0, p)
        c.restore()
        p.shader = null

        drawRings(c, col, r0 * 1.55f)

        // sound bars around the orb
        val inner = r * 1.18f
        for (i in 0 until BARS) {
            val a = (i / BARS.toFloat()) * 6.2832f + time * 0.25f
            val wave = 0.5f + 0.5f * sin(i * 0.7f + time * 6f + (i % 5) * 1.3f)
            val len = r0 * 0.07f + r0 * 0.42f * amp * wave
            barLines[i * 4] = cx + cos(a) * inner
            barLines[i * 4 + 1] = cy + sin(a) * inner
            barLines[i * 4 + 2] = cx + cos(a) * (inner + len)
            barLines[i * 4 + 3] = cy + sin(a) * (inner + len)
        }
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = dp(2.2f)
        p.color = UiTheme.alpha(col, 215)
        c.drawLines(barLines, p)

        // small power sign in the middle
        p.strokeWidth = dp(2.4f)
        p.color = UiTheme.alpha(Color.WHITE, 235)
        val g = r0 * 0.30f
        oval.set(cx - g, cy - g, cx + g, cy + g)
        c.drawArc(oval, -60f, 300f, false, p)
        c.drawLine(cx, cy - g * 1.15f, cx, cy - g * 0.1f, p)
    }
}

/** Moving sound-wave strip. Reacts to the microphone while listening and to a lively pattern while speaking. */
class WaveView(ctx: Context) : View(ctx) {
    private val n = 56
    private val hist = FloatArray(n)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var time = 0f
    private var last = 0L
    private var frame = 0

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1.0e9f).coerceAtMost(0.05f)
        last = now
        time += dt
        frame++

        if (frame % 2 == 0) {
            for (i in 0 until n - 1) hist[i] = hist[i + 1]
            val v = when (UiBus.state) {
                "speaking" -> 0.25f + 0.6f * abs(sin(time * 7.3f) * cos(time * 3.1f)) + 0.1f * abs(sin(time * 23f))
                "listening" -> 0.06f + JarvisVoice.level * 0.9f
                "thinking" -> 0.15f + 0.1f * sin(time * 5f)
                else -> 0.04f
            }
            hist[n - 1] = v.coerceIn(0.03f, 1f)
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val col = UiTheme.stateColor(UiBus.state)
        val step = w / n
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = step * 0.5f
        for (i in 0 until n) {
            val a = 70 + (i * 185 / n)
            p.color = UiTheme.alpha(col, a)
            val half = maxOf(hist[i] * h * 0.46f, 1.5f)
            val x = step * (i + 0.5f)
            c.drawLine(x, h / 2f - half, x, h / 2f + half, p)
        }
        postInvalidateOnAnimation()
    }
}

/** Dark sci-fi background: gradient, faint grid, corner brackets. Draws once, costs nothing. */
class HudBackground(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var grid = FloatArray(0)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val step = 32f * resources.displayMetrics.density
        val list = ArrayList<Float>()
        var x = 0f
        while (x <= w) { list.add(x); list.add(0f); list.add(x); list.add(h.toFloat()); x += step }
        var y = 0f
        while (y <= h) { list.add(0f); list.add(y); list.add(w.toFloat()); list.add(y); y += step }
        grid = list.toFloatArray()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF08051C.toInt(), 0xFF020108.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(
            w / 2f, h * 0.38f, h * 0.55f,
            UiTheme.alpha(UiTheme.accent, 46), UiTheme.alpha(UiTheme.accent, 0), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = UiTheme.alpha(UiTheme.accent, 14)
        c.drawLines(grid, p)

        p.strokeWidth = 2f * d
        p.color = UiTheme.alpha(UiTheme.accent, 150)
        val m = 8f * d
        val l = 18f * d
        c.drawLine(m, m, m + l, m, p); c.drawLine(m, m, m, m + l, p)
        c.drawLine(w - m, m, w - m - l, m, p); c.drawLine(w - m, m, w - m, m + l, p)
        c.drawLine(m, h - m, m + l, h - m, p); c.drawLine(m, h - m, m, h - m - l, p)
        c.drawLine(w - m, h - m, w - m - l, h - m, p); c.drawLine(w - m, h - m, w - m, h - m - l, p)
    }
}

/** Round icon buttons drawn in code: gear, close and send (send turns into a spinner while busy). */
class IconBtn(ctx: Context, private val kind: Int) : View(ctx) {
    companion object {
        const val GEAR = 0
        const val CLOSE = 1
        const val SEND = 2
    }

    var busy = false
        set(v) {
            field = v
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()

    init {
        isClickable = true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.9f).scaleY(0.9f).setDuration(70).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(110).start()
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val col = UiTheme.accent

        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.FILL
        p.color = UiTheme.alpha(col, 34)
        c.drawCircle(cx, cy, s / 2f - 1f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = maxOf(1f, s * 0.03f)
        p.color = UiTheme.alpha(col, 170)
        c.drawCircle(cx, cy, s / 2f - 1f, p)

        p.color = UiTheme.alpha(Color.WHITE, 235)
        p.strokeCap = Paint.Cap.ROUND
        when (kind) {
            GEAR -> {
                p.strokeWidth = s * 0.075f
                c.drawCircle(cx, cy, s * 0.15f, p)
                for (k in 0 until 8) {
                    val a = k * 0.7854f
                    c.drawLine(cx + cos(a) * s * 0.21f, cy + sin(a) * s * 0.21f, cx + cos(a) * s * 0.29f, cy + sin(a) * s * 0.29f, p)
                }
            }
            CLOSE -> {
                p.strokeWidth = s * 0.08f
                val d = s * 0.17f
                c.drawLine(cx - d, cy - d, cx + d, cy + d, p)
                c.drawLine(cx - d, cy + d, cx + d, cy - d, p)
            }
            else -> {
                if (busy) {
                    p.strokeWidth = s * 0.08f
                    val r = s * 0.2f
                    oval.set(cx - r, cy - r, cx + r, cy + r)
                    val a = (System.nanoTime() / 1_000_000L % 900L) / 900f * 360f
                    c.drawArc(oval, a, 250f, false, p)
                    postInvalidateOnAnimation()
                } else {
                    p.style = Paint.Style.FILL
                    path.reset()
                    path.moveTo(cx - s * 0.2f, cy - s * 0.2f)
                    path.lineTo(cx + s * 0.25f, cy)
                    path.lineTo(cx - s * 0.2f, cy + s * 0.2f)
                    path.lineTo(cx - s * 0.1f, cy)
                    path.close()
                    c.drawPath(path, p)
                }
            }
        }
    }
}

/** The big glowing button at the bottom: tap = wake / sleep, long press = stop listening. */
class MicOrb(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var time = 0f
    private var last = 0L

    init {
        isClickable = true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(110).start()
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1.0e9f).coerceAtMost(0.05f)
        last = now
        time += dt

        val w = width.toFloat()
        val h = height.toFloat()
        val s = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val state = UiBus.state
        val col = UiTheme.stateColor(state)
        val fast = state == "listening" || state == "speaking" || state == "thinking"
        val pulse = 0.5f + 0.5f * sin(time * (if (fast) 4.5f else 1.6f))

        p.reset()
        p.isAntiAlias = true
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx, cy, s * 0.5f,
            intArrayOf(UiTheme.alpha(col, 120 + (pulse * 90f).toInt()), UiTheme.alpha(col, 0)),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, s * 0.5f, p)

        p.shader = RadialGradient(
            cx - s * 0.08f, cy - s * 0.1f, s * 0.34f,
            intArrayOf(UiTheme.alpha(Color.WHITE, 235), UiTheme.alpha(col or 0xFF000000.toInt(), 235), UiTheme.alpha(col or 0xFF000000.toInt(), 120)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, s * 0.30f, p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.025f
        p.color = UiTheme.alpha(col, 200)
        oval.set(cx - s * 0.38f, cy - s * 0.38f, cx + s * 0.38f, cy + s * 0.38f)
        c.drawArc(oval, time * 60f, 90f, false, p)
        c.drawArc(oval, time * 60f + 180f, 90f, false, p)

        // microphone sign
        p.color = UiTheme.alpha(Color.WHITE, 240)
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = s * 0.04f
        oval.set(cx - s * 0.06f, cy - s * 0.17f, cx + s * 0.06f, cy + s * 0.03f)
        p.style = Paint.Style.FILL
        c.drawRoundRect(oval, s * 0.06f, s * 0.06f, p)
        p.style = Paint.Style.STROKE
        oval.set(cx - s * 0.12f, cy - s * 0.10f, cx + s * 0.12f, cy + s * 0.10f)
        c.drawArc(oval, 0f, 180f, false, p)
        c.drawLine(cx, cy + s * 0.10f, cx, cy + s * 0.17f, p)
        c.drawLine(cx - s * 0.06f, cy + s * 0.17f, cx + s * 0.06f, cy + s * 0.17f, p)

        postInvalidateOnAnimation()
    }
}
