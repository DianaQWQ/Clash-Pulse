package com.github.kr328.clash.design

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.graphics.*
import android.os.SystemClock
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.core.util.scaleTraffic
import java.util.ArrayDeque

class SpeedGraph(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private data class Point(val time: Long, val rx: Float, val tx: Float)
    private val points = ArrayDeque<Point>()
    private val dp = resources.displayMetrics.density
    private val sp = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics).coerceIn(dp, 1.25f * dp)
    private val dark = Color.red(context.resolveThemedColor(R.attr.pulseBar)) < 128
    private val blue = Color.parseColor(if(dark) "#409CFF" else "#007AFF")
    private val mint = Color.parseColor(if(dark) "#47D9BA" else "#008B62")
    private val ink = Color.parseColor(if(dark) "#F4F6FF" else "#162942")
    private val muted = Color.parseColor(if(dark) "#B5C1D4" else "#576A80")
    @Suppress("DEPRECATION")
    private val zh = resources.configuration.let {
        if (android.os.Build.VERSION.SDK_INT >= 24) it.locales[0].language == "zh"
        else it.locale.language == "zh"
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val visibleBounds = Rect()
    private val title = if(zh) "实时流量" else "Live traffic"
    private val download = if(zh) "↓ 下载" else "↓ Download"
    private val upload = if(zh) "↑ 上传" else "↑ Upload"
    private val wait = if(zh) "等待流量数据" else "Waiting for data"

    private var rxText = "—"
    private var txText = "—"
    private var ceiling = 1024f
    private var ceilingText = rate(ceiling)
    private var offsetMs = 0f
    private val slide = ValueAnimator.ofFloat(1f, 0f).apply {
        duration = 300
        addUpdateListener {
            offsetMs = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        slide.cancel()
        offsetMs = 0f
        super.onDetachedFromWindow()
    }

    init { clear() }
    fun clear() {
        slide.cancel()
        offsetMs = 0f
        points.clear()
        rxText = "—"
        txText = "—"
        ceiling = 1024f
        ceilingText = rate(ceiling)
        contentDescription = "$title · $wait"
        invalidate()
    }

    // Native bridge encodes raw bytes for unit zero, hundredths for larger units.
    private fun bytes(v: Long) = if(v < (1L shl 30)) v.toFloat() else scaleTraffic(v)/100f
    fun add(now: Long) {
        val t = SystemClock.elapsedRealtime()
        while(points.isNotEmpty() && t-points.first.time > 60000L) points.removeFirst()
        val p = Point(t, bytes(now and 0xffffffffL), bytes(now ushr 32))
        val previous = points.peekLast()
        points.addLast(p)
        rxText = rate(p.rx)
        txText = rate(p.tx)
        ceiling = maxOf(1024f, points.maxOf { maxOf(it.rx, it.tx) })
        ceilingText = rate(ceiling)
        slide.cancel()
        offsetMs = 0f
        if (previous != null && t - previous.time in 1L..2500L && isShown &&
            getGlobalVisibleRect(visibleBounds) && PulseMotion.motionEnabled() && (previous.rx != p.rx || previous.tx != p.tx || p.rx > 0f || p.tx > 0f)) {
            slide.setFloatValues((t - previous.time).toFloat(), 0f)
            slide.start()
        }
        val description = "$title · $download $rxText · $upload $txText"
        if(description != contentDescription) contentDescription = description
        invalidate()
    }

    private fun rate(v: Float) = when {
        v >= 1048576f -> "%.1f MiB/s".format(v/1048576)
        v >= 1024f -> "%.1f KiB/s".format(v/1024)
        else -> "${v.toInt()} B/s"
    }
    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (112*dp+54*sp).toInt())
    }

    override fun onDraw(c: Canvas) {
        val l = 1*dp
        val r = width-l
        val top = 54*sp
        val bottom = height-24*dp
        fun text(s:String,x:Float,y:Float,size:Int,color:Int,align:Paint.Align=Paint.Align.LEFT) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color=color
            paint.textSize=size*sp
            paint.textAlign=align
            paint.isFakeBoldText=size>=16
            c.drawText(s,x,y,paint)
        }
        val last = points.peekLast()
        val mid = width / 2f
        val size = if (width / sp < 310) 14 else 17
        fun speed(arrow: String, value: String, x: Float, color: Int) {
            text(arrow, x, 25*sp, 20, color)
            paint.textSize = size * sp
            val available = (mid - 24*dp).coerceAtLeast(1f)
            val fit = (size * available / paint.measureText(value).coerceAtLeast(1f)).toInt()
            text(value, x + 20*dp, 24*sp, fit.coerceIn(9, size), ink)
        }
        speed("↓", rxText, l, blue)
        speed("↑", txText, mid, mint)
        val max = ceiling
        text(ceilingText,l,top-5*dp,11,muted)
        for(i in 0..3) {
            paint.color=muted
            paint.alpha=45
            paint.strokeWidth=dp
            val y=top+(bottom-top)*i/3
            c.drawLine(l,y,r,y,paint)
        }
        text("−60 s",l,height-10*dp,11,muted)
        text("−30 s",mid,height-10*dp,11,muted,Paint.Align.CENTER)
        text(if(zh) "现在" else "Now",r,height-10*dp,11,muted,Paint.Align.RIGHT)
        if(last==null) {
            text(wait,mid,(top+bottom)/2+4*dp,13,muted,Paint.Align.CENTER)
            return
        }
        c.save()
        c.clipRect(0f, top - 4*dp, width.toFloat(), bottom + 4*dp)
        for (series in 0..1) {
            val rx = series == 0
            paint.style=Paint.Style.STROKE
            paint.color=if(rx) blue else mint
            paint.strokeWidth=2.2f*dp
            paint.strokeJoin=Paint.Join.ROUND
            path.reset()
            var previous=0L
            var y=bottom
            for(p in points) {
                val x = r - ((last.time - p.time).toFloat() - offsetMs) * (r-l) / 60000f
                y=bottom-(bottom-top)*(if(rx) p.rx else p.tx)/max
                if(previous==0L || p.time-previous>2500) path.moveTo(x,y) else path.lineTo(x,y)
                previous=p.time
            }
            c.drawPath(path,paint)
            paint.style=Paint.Style.FILL
            if (offsetMs == 0f) c.drawCircle(r,y,3.2f*dp,paint)
        }
        c.restore()
    }
}
