package com.vishu.jarvis2

import android.content.Context
import android.graphics.*
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Animated, portrait-first holographic JARVIS command deck. */
class HudDashboardView(context: Context) : View(context) {
    var stateLabel = "STANDBY"
        set(v) { field = v.uppercase(); invalidate() }
    var batteryLabel = "--%"
        set(v) { field = v; invalidate() }
    var networkLabel = "DEVICE LINK"
        set(v) { field = v.uppercase(); invalidate() }
    var onAction: ((String) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val tone = ToneGenerator(AudioManager.STREAM_SYSTEM, 38)
    private var phase = 0f
    private var last = 0L
    private var pressed = false
    private val camera3d = Camera()
    private val cyan = Color.rgb(91,225,255)
    private val violet = Color.rgb(190,112,255)
    private val pink = Color.rgb(255,83,202)
    private val muted = Color.rgb(119,139,169)
    private val nodes = (0 until 28).map { i ->
        val a = i * (Math.PI * 2.0 / 28.0)
        val r = .62f + (i % 5) * .075f
        PointF((cos(a)*r).toFloat(),(sin(a)*r).toFloat())
    }
    init { isClickable = true; isFocusable = true }

    private fun a(c:Int,n:Int)=(n.coerceIn(0,255) shl 24) or (c and 0xFFFFFF)
    override fun onDraw(c:Canvas) {
        super.onDraw(c)
        c.save()
        c.scale(width/360f,height/420f)
        if (pressed) c.translate(0f, 2.5f)
        val now=System.nanoTime()
        phase += if(last==0L) .016f else ((now-last)/1e9f).coerceIn(0f,.05f)
        last=now

        p.style=Paint.Style.FILL
        p.shader=LinearGradient(0f,0f,360f,420f,intArrayOf(Color.rgb(4,8,19),Color.rgb(15,7,29),Color.rgb(3,10,20)),null,Shader.TileMode.CLAMP)
        c.drawRect(0f,0f,360f,420f,p); p.shader=null
        p.style=Paint.Style.STROKE; p.strokeWidth=.5f; p.color=a(cyan,22)
        for(x in 12..348 step 18)c.drawLine(x.toFloat(),8f,x.toFloat(),412f,p)
        for(y in 8..412 step 18)c.drawLine(8f,y.toFloat(),352f,y.toFloat(),p)
        p.color=a(violet,110);p.strokeWidth=1.2f
        for((x,y) in arrayOf(12f to 12f,348f to 12f,12f to 408f,348f to 408f)){
            val dx=if(x<180)16f else -16f;val dy=if(y<210)16f else -16f
            c.drawLine(x,y,x+dx,y,p);c.drawLine(x,y,x,y+dy,p)
        }

        panel(c,12f,12f,176f,82f,cyan)
        txt(c,"J.A.R.V.I.S  /  CORE",21f,29f,10f,cyan,true)
        txt(c,"SYSTEM ONLINE",21f,46f,9f,Color.WHITE,true)
        txt(c,"SECURE DEVICE LINK",21f,61f,7f,muted,false)
        txt(c,"BATTERY  "+batteryLabel,21f,74f,7f,violet,true)
        for(i in 0..3){p.style=Paint.Style.FILL;p.color=cyan;c.drawRoundRect(145f+i*5f,25f+(3-i)*3f,148f+i*5f,38f,1f,1f,p)}

        panel(c,188f,12f,348f,82f,violet)
        txt(c,"VOICE INTERFACE",198f,29f,9f,violet,true)
        txt(c,stateLabel,198f,47f,11f,Color.WHITE,true)
        txt(c,"TAP CORE TO CONTROL",198f,62f,7f,muted,false)
        wave(c,198f,73f,140f,6f,violet,phase,stateLabel.contains("SPEAK"))

        panel(c,12f,96f,116f,194f,violet)
        txt(c,"CORE STATUS",21f,113f,7f,violet,true)
        txt(c,"READY",21f,132f,10f,Color.WHITE,true)
        txt(c,"VOICE LINK",21f,151f,7f,muted,false)
        meter(c,21f,160f,86f,.86f,violet)
        txt(c,"SCREEN SHARE",21f,180f,7f,muted,false)
        txt(c,"USER CONTROL",21f,190f,6f,cyan,false)

        panel(c,244f,96f,348f,194f,cyan)
        txt(c,"DEVICE",253f,113f,7f,cyan,true)
        txt(c,"BATTERY",253f,132f,8f,Color.WHITE,true)
        txt(c,batteryLabel,253f,151f,13f,cyan,true)
        val level=(batteryLabel.filter{it.isDigit()}.toIntOrNull()?:50)/100f
        meter(c,253f,162f,84f,level,cyan)
        txt(c,"NETWORK",253f,181f,7f,muted,false)
        txt(c,networkLabel.take(14),253f,191f,6f,Color.WHITE,false)

        val cx=180f;val cy=236f;val r=73f
        // Perspective tilt gives the holographic core layered 3D depth.
        c.save()
        camera3d.save()
        camera3d.rotateX(18f + 2.5f * sin(phase * .7f))
        camera3d.rotateY(11f * sin(phase * .45f))
        val matrix3d = Matrix()
        camera3d.getMatrix(matrix3d)
        camera3d.restore()
        matrix3d.preTranslate(-cx, -cy)
        matrix3d.postTranslate(cx, cy)
        c.concat(matrix3d)
        p.style=Paint.Style.FILL
        p.shader=RadialGradient(cx,cy,r*1.8f,intArrayOf(a(violet,78),a(pink,25),Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r*1.8f,p);p.shader=null
        p.style=Paint.Style.STROKE
        for(k in 0..3){
            val rr=r*(1.12f+k*.18f)
            rect.set(cx-rr,cy-rr*.72f,cx+rr,cy+rr*.72f)
            p.color=a(if(k%2==0)cyan else violet,if(k==0)160 else 90);p.strokeWidth=if(k==0)1.5f else .8f
            c.save();c.rotate(phase*12f*(if(k%2==0)1 else -1)+k*23f,cx,cy)
            c.drawArc(rect,18f,112f+k*12f,false,p);c.drawArc(rect,198f,92f+k*8f,false,p);c.restore()
        }
        p.strokeWidth=.8f
        for(i in nodes.indices){
            val n=nodes[i];val next=nodes[(i+1)%nodes.size]
            val x=cx+n.x*r*.72f;val y=cy+n.y*r*.62f
            p.color=a(if(i%3==0)pink else violet,80+(35*(.5f+.5f*sin(phase*2+i))).toInt())
            c.drawLine(x,y,cx+next.x*r*.72f,cy+next.y*r*.62f,p)
            if(i%2==0)c.drawLine(x,y,cx,cy,p)
        }
        p.style=Paint.Style.FILL
        for(i in nodes.indices){val n=nodes[i];p.color=a(if(i%4==0)cyan else pink,150);c.drawCircle(cx+n.x*r*.72f,cy+n.y*r*.62f,1.8f+(i%3)*.4f,p)}
        p.shader=RadialGradient(cx-r*.2f,cy-r*.25f,r*.9f,intArrayOf(Color.rgb(250,225,255),a(violet,215),a(pink,110),Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
        c.drawCircle(cx,cy,r*.56f,p);p.shader=null
        p.style=Paint.Style.STROKE;p.strokeWidth=1.4f;p.color=a(Color.WHITE,160);c.drawCircle(cx,cy,r*.56f,p)
        p.style=Paint.Style.FILL
        txt(c,"NEURAL CORE",180f,329f,8f,cyan,true,Paint.Align.CENTER)
        txt(c,"TAP  •  VOICE CONTROL",180f,342f,7f,muted,false,Paint.Align.CENTER)
        c.restore()

        panel(c,12f,358f,228f,406f,pink)
        txt(c,"AUDIO RESPONSE",21f,374f,7f,pink,true)
        wave(c,21f,390f,198f,10f,pink,phase*1.4f,stateLabel.contains("SPEAK"))
        panel(c,240f,358f,348f,406f,violet)
        txt(c,"QUICK ACTION",249f,374f,7f,violet,true)
        txt(c,"MIC  •  CHAT  •  TOOLS",249f,390f,6f,Color.WHITE,false)
        c.restore()
        // Full-rate redraw is only useful while voice is active; idle HUD uses a light refresh.
        postInvalidateDelayed(if (Brain.on || stateLabel != "STANDBY") 33L else 120L)
    }
    private fun panel(c:Canvas,l:Float,t:Float,r:Float,b:Float,col:Int){
        p.style=Paint.Style.FILL;p.shader=LinearGradient(l,t,r,b,intArrayOf(0xCC10172B.toInt(),0xAA090D1B.toInt()),null,Shader.TileMode.CLAMP)
        rect.set(l,t,r,b);c.drawRoundRect(rect,7f,7f,p);p.shader=null
        p.style=Paint.Style.STROKE;p.strokeWidth=.8f;p.color=a(col,110);c.drawRoundRect(rect,7f,7f,p)
        p.style=Paint.Style.FILL;p.color=a(col,150);c.drawRect(l+7,t+5,l+25,t+6,p)
    }
    private fun txt(c:Canvas,s:String,x:Float,y:Float,size:Float,col:Int,bold:Boolean,align:Paint.Align=Paint.Align.LEFT){
        p.style=Paint.Style.FILL;p.color=col;p.textSize=size;p.typeface=Typeface.create("monospace",if(bold)Typeface.BOLD else Typeface.NORMAL);p.textAlign=align
        p.setShadowLayer(5f,0f,0f,a(col,110));c.drawText(s,x,y,p);p.clearShadowLayer()
    }
    private fun meter(c:Canvas,x:Float,y:Float,w:Float,v:Float,col:Int){
        p.style=Paint.Style.FILL;p.color=a(col,35);c.drawRoundRect(x,y,x+w,y+3f,2f,2f,p)
        p.shader=LinearGradient(x,y,x+w*v.coerceIn(0f,1f),y,col,a(col,100),Shader.TileMode.CLAMP)
        c.drawRoundRect(x,y,x+w*v.coerceIn(0f,1f),y+3f,2f,2f,p);p.shader=null
    }
    private fun wave(c:Canvas,x:Float,y:Float,w:Float,h:Float,col:Int,t:Float,active:Boolean){
        p.style=Paint.Style.STROKE;p.strokeWidth=1.15f;p.color=a(col,190)
        for(i in 0 until 52){
            val xx=x+w*i/52f
            // Idle stays nearly flat; animated peaks only appear while JARVIS speaks.
            val v=if(active) .18f+.82f*abs(sin(i*.57f+t))*abs(cos(i*.19f-t*.4f)) else .035f
            c.drawLine(xx,y-h*v,xx,y+h*v,p)
        }
        p.style=Paint.Style.FILL
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.action){
            MotionEvent.ACTION_DOWN -> { pressed = true; invalidate(); return true }
            MotionEvent.ACTION_CANCEL -> { pressed = false; invalidate(); return true }
            MotionEvent.ACTION_UP -> {
                pressed = false; invalidate()
                val x=e.x/width.coerceAtLeast(1)*360f;val y=e.y/height.coerceAtLeast(1)*420f
                tone.startTone(ToneGenerator.TONE_PROP_BEEP2,65)
                onAction?.invoke(when{y in 195f..350f&&x in 125f..235f->"core";x<125f&&y in 90f..205f->"voice";x>235f&&y in 90f..205f->"device";y>350f->"quick";else->"status"})
                performClick()
                return true
            }
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDetachedFromWindow(){super.onDetachedFromWindow();tone.release()}
}