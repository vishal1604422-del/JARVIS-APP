package com.vishu.jarvis2

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/** The face of JARVIS: a glowing orb with orbiting rings, or your own photo inside the same glow. */
class OrbView(c: Context) : View(c) {
    var amp = 0.04f
    var photo: Bitmap? = null
    private var ph = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path(); private val clip = Path(); private val box = RectF()
    private val d = c.resources.displayMetrics.density
    init {
        ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
            duration = 6000; repeatCount = ValueAnimator.INFINITE; interpolator = null
            addUpdateListener { ph = it.animatedValue as Float; invalidate() }
        }.start()
    }
    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) * 0.27f
        val a = amp * 8f
        p.shader = RadialGradient(cx, cy, r * 2.3f, intArrayOf(0x555EE7FF, 0x22B07CFF, 0x00000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r * 2.3f, p)
        ring.strokeWidth = 2f * d
        for (k in 0 until 3) {
            val rr = r * (1.35f + k * 0.2f) * (1 + a * 0.05f)
            box.set(cx - rr, cy - rr, cx + rr, cy + rr)
            ring.color = if (k == 1) 0x99B07CFF.toInt() else 0x995EE7FF.toInt()
            val dir = if (k == 1) -1f else 1f
            cv.drawArc(box, Math.toDegrees((ph * dir * (1 + k * 0.5f)).toDouble()).toFloat(), 55f + k * 25f + a * 20f, false, ring)
            cv.drawArc(box, Math.toDegrees((ph * dir * (1 + k * 0.5f)).toDouble()).toFloat() + 180f, 30f + a * 15f, false, ring)
        }
        p.shader = null; p.color = 0xCC5EE7FF.toInt()
        for (i in 0 until 10) {
            val ang = ph * (0.6f + (i % 3) * 0.25f) + i * 0.628f; val rr = r * (1.9f + (i % 4) * 0.12f)
            cv.drawCircle(cx + rr * cos(ang), cy + rr * sin(ang), (1.2f + (i % 3)) * d, p)
        }
        val pb = photo
        if (pb != null) {
            val rr = r * (1f + amp * 0.9f * sin(ph * 6f))
            clip.reset(); clip.addCircle(cx, cy, rr, Path.Direction.CW)
            cv.save(); cv.clipPath(clip)
            val s = min(pb.width, pb.height)
            cv.drawBitmap(pb, Rect((pb.width - s) / 2, (pb.height - s) / 2, (pb.width + s) / 2, (pb.height + s) / 2), RectF(cx - rr, cy - rr, cx + rr, cy + rr), p)
            cv.restore()
            ring.strokeWidth = 3f * d; ring.color = 0xFF5EE7FF.toInt(); cv.drawCircle(cx, cy, rr, ring)
        } else {
            path.reset()
            for (deg in 0..360 step 5) {
                val t = Math.toRadians(deg.toDouble()).toFloat()
                val rr = r * (1 + amp * sin(3 * t + ph * 2) + amp * 0.6f * cos(2 * t - ph * 2.6f))
                val x = cx + rr * cos(t); val y = cy + rr * sin(t)
                if (deg == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            p.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, intArrayOf(0xFF5EE7FF.toInt(), 0xFFB07CFF.toInt(), 0xFFFF6FB5.toInt()), null, Shader.TileMode.CLAMP)
            cv.drawPath(path, p); p.shader = null
        }
    }
}
