package com.github.kr328.clash.design

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.graphics.*
import android.os.SystemClock
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.core.util.scaleTraffic
import java.util.ArrayDeque

class SpeedGraph(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private data class Point(val time: Long, val rx: Float, val tx: Float)
    private val points = ArrayDeque<Point>()
    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity.coerceIn(dp,1.25f*dp)
    private val dark = Color.red(context.resolveThemedColor(com.google.android.material.R.attr.colorSurface)) < 128
    private val blue = Color.parseColor(if(dark) "#85BEFF" else "#155FCC")
    private val mint = Color.parseColor(if(dark) "#47D9BA" else "#007961")
    private val ink = Color.parseColor(if(dark) "#F4F6FF" else "#162942")
    private val muted = Color.parseColor(if(dark) "#B5C1D4" else "#576A80")
    private val zh = resources.configuration.locale.language == "zh"
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val title = if(zh) "实时网速" else "Live traffic"
    private val download = if(zh) "↓ 下载" else "↓ Download"
    private val upload = if(zh) "↑ 上传" else "↑ Upload"
    private val wait = if(zh) "等待流量数据" else "Waiting for data"

    init { clear() }
    fun clear() {
        points.clear()
        contentDescription = "$title · $wait"
        invalidate()
    }

    // Native bridge encodes raw bytes for unit zero, hundredths for larger units.
    private fun bytes(v: Long) = if(v < (1L shl 30)) v.toFloat() else scaleTraffic(v)/100f
    fun add(now: Long) {
        val t = SystemClock.elapsedRealtime()
        while(points.isNotEmpty() && t-points.first.time > 60000L) points.removeFirst()
        val p = Point(t, bytes(now and 0xffffffffL), bytes(now ushr 32))
        points.addLast(p)
        contentDescription = "$title · $download ${rate(p.rx)} · $upload ${rate(p.tx)}"
        invalidate()
    }

    private fun rate(v: Float) = when {
        v >= 1048576f -> "%.1f MiB/s".format(v/1048576)
        v >= 1024f -> "%.1f KiB/s".format(v/1024)
        else -> "${v.toInt()} B/s"
    }
    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (136*dp+104*sp).toInt())
    }

    override fun onDraw(c: Canvas) {
        val l = 18*dp
        val r = width-l
        val top = 109*sp
        val bottom = height-30*dp
        fun text(s:String,x:Float,y:Float,size:Int,color:Int,align:Paint.Align=Paint.Align.LEFT) {
            paint.reset()
            paint.isAntiAlias = true
            paint.color=color
            paint.textSize=size*sp
            paint.textAlign=align
            paint.isFakeBoldText=size>=16
            c.drawText(s,x,y,paint)
        }
        text(title,l,29*sp,17,ink)
        text(if(zh) "最近 60 秒" else "Last 60 s",r,29*sp,12,muted,Paint.Align.RIGHT)
        val last=points.peekLast()
        val mid=width/2f
        val size=if(width/sp<310) 14 else 17
        text(download,l,54*sp,13,blue)
        text(upload,mid,54*sp,13,mint)
        text(last?.let{ rate(it.rx) } ?: "—",l,77*sp,size,blue)
        text(last?.let{ rate(it.tx) } ?: "—",mid,77*sp,size,mint)
        val max=maxOf(1024f,points.maxOfOrNull{ maxOf(it.rx,it.tx) } ?: 0f)
        text(rate(max),l,top-5*dp,11,muted)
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
        for(rx in listOf(true,false)) {
            paint.style=Paint.Style.STROKE
            paint.color=if(rx) blue else mint
            paint.strokeWidth=2.2f*dp
            paint.strokeJoin=Paint.Join.ROUND
            path.reset()
            var previous=0L
            var y=bottom
            for(p in points) {
                val x=r-(last.time-p.time)*(r-l)/60000f
                y=bottom-(bottom-top)*(if(rx) p.rx else p.tx)/max
                if(previous==0L || p.time-previous>2500) path.moveTo(x,y) else path.lineTo(x,y)
                previous=p.time
            }
            c.drawPath(path,paint)
            paint.style=Paint.Style.FILL
            c.drawCircle(r,y,3.2f*dp,paint)
        }
    }
}
