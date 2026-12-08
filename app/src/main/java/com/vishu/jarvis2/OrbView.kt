package com.vishu.jarvis2

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

class OrbView(c: Context) : View(c) {
    var amp = 0.04f
    private var ph = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    init {
        ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
            duration = 3500; repeatCount = ValueAnimator.INFINITE; interpolator = null
            addUpdateListener { ph = it.animatedValue as Float; invalidate() }
        }.start()
    }
    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) * 0.30f
        p.shader = RadialGradient(cx, cy, r * 1.9f, 0x445EE7FF, 0x00000000, Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r * 1.9f, p)
        path.reset()
        for (d in 0..360 step 5) {
            val a = Math.toRadians(d.toDouble()).toFloat()
            val rr = r * (1 + amp * sin(3 * a + ph) + amp * 0.6f * cos(2 * a - ph * 1.3f))
            val x = cx + rr * cos(a); val y = cy + rr * sin(a)
            if (d == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        p.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, intArrayOf(0xFF5EE7FF.toInt(), 0xFFB07CFF.toInt(), 0xFFFF6FB5.toInt()), null, Shader.TileMode.CLAMP)
        cv.drawPath(path, p)
    }
}
