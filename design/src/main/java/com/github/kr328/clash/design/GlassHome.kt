package com.github.kr328.clash.design

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.*
import android.widget.*
import kotlin.math.*

class GlassHome(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val density = resources.displayMetrics.density
    private fun dp(n:Int) = (density*n).roundToInt()
    private val ink = Color.rgb(40,39,67)
    private val blue = Color.rgb(40,75,122)
    private val muted = Color.rgb(81,72,97)
    private val panes = mutableListOf<View>()
    private var cache: Bitmap? = null
    private var geometry = emptyList<Rect>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val target = Rect()
    private fun LinearLayout.place(v:View,weight:Float=0f,gap:Int=0) {
        addView(v, LayoutParams(if(weight>0) 0 else if(orientation==VERTICAL) -1 else -2,-2,weight).apply {
            if(orientation==VERTICAL) topMargin=dp(gap) else marginStart=dp(gap)
        })
    }
    private fun row()=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL }
    private fun card(horizontal:Boolean=false)=row().also {
        if(!horizontal) it.orientation=VERTICAL
        it.setPadding(dp(13),dp(9),dp(13),dp(9))
        place(it,gap=10)
        panes.add(it)
    }
    private fun label(s:String,size:Int=12,bold:Boolean=false,color:Int=muted)=TextView(context).apply {
        text=s
        textSize=size.toFloat()
        setTextColor(color)
        if(bold) typeface=Typeface.DEFAULT_BOLD
        includeFontPadding=false
        gravity=Gravity.CENTER_VERTICAL
        minHeight=dp(size+6)
    }
    private fun title(s:String)=label(s,14,true,ink)
    private fun pill(s:String,size:Int=13)=label(s,size,false,blue).apply {
        gravity=Gravity.CENTER
        minHeight=dp(44)
        minWidth=dp(44)
        setPadding(dp(9),0,dp(9),0)
        panes.add(this)
    }
    val menu=label("⋯",24,true,ink)
    val status=label("",19,true,ink)
    val profile=label("")
    val power=pill("").apply {
        val icon = context.getDrawable(R.drawable.home_power)!!.mutate()
        icon.setTint(blue)
        icon.setBounds(0,0,dp(44),dp(44))
        setPadding(0,0,0,0)
        setCompoundDrawables(icon,null,null,null)
    }
    val node=label("",16,true,blue)
    val latency=pill("—",12).apply { minHeight=dp(26) }
    val route=label("")
    val modes=listOf("规则","全局","直连").map { pill(it) }
    val graph=SpeedGraph(context,null)
    val total=label("本次连接累计  —")
    val test=pill("全部测试")
    val path=label("")
    val results=List(8){label("—",11,false,blue)}
    val report=label("8 个网站 · 尚未测试")
    val exit=label("")
    val ipTitle=label("自动检测")
    val core=label("")
    val runtime=label("")
    val audit=label("排查连接  ›",13,false,blue)

    init {
        orientation=VERTICAL
        setWillNotDraw(false)
        (modes + listOf(power, menu, test)).forEach { PulseGlass.feedback(it, true) }
        listOf(node, audit, status, profile, exit, ipTitle).forEach { PulseGlass.feedback(it) }
        setPadding(dp(13),0,dp(13),0)
        place(row().apply {
            val mark=pill("∿",21).apply { minWidth=dp(34); minHeight=dp(34) }
            place(mark)
            place(label("Clash Pulse",19,true,ink),1f,10)
            menu.apply { minHeight=dp(48); minWidth=dp(48); gravity=Gravity.CENTER; contentDescription=context.getString(R.string.home_more) }
            place(menu)
        })
        card(true).apply {
            place(row().apply { orientation=VERTICAL; place(status); place(profile) },1f)
            power.contentDescription="切换连接"
            place(power,gap=8)
        }
        card().apply {
            place(row().apply { place(title("当前节点"),1f); place(latency) })
            node.minHeight=dp(42)
            place(node)
            place(route)
        }
        card(true).apply {
            place(title("代理模式"),1f)
            modes.forEach { place(it,gap=6) }
        }
        card().apply { place(graph); place(total) }
        card().apply {
            place(row().apply { place(title("网站测试"),1f); place(test) })
            place(path)
            val sites=listOf("Claude","ChatGPT","Gemini","GitHub","Google","YouTube","Cloudflare","哔哩哔哩")
            repeat(4){ i ->
                place(row().apply {
                    repeat(2){ j ->
                        val k=i*2+j
                        place(row().apply {
                            minimumHeight=dp(33)
                            place(label(sites[k],12,false,ink),1f)
                            results[k].maxWidth=dp(84)
                            place(results[k])
                        },1f,j*14)
                    }
                })
                place(View(context).apply { setBackgroundColor(0x2977617c); minimumHeight=1 })
            }
            place(report,gap=6)
        }
        card().apply {
            place(row().apply { place(title("IP 信息"),1f); place(ipTitle) })
            place(exit,gap=5)
        }
        card().apply {
            place(row().apply { place(title("Clash 信息"),1f); place(audit) })
            audit.minHeight=dp(36)
            place(core)
            place(runtime,gap=4)
        }
        place(View(context).apply { minimumHeight=dp(16) })
    }

    private var motion = PulseGlass.motionEnabled()

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && motion != PulseGlass.motionEnabled()) {
            motion = PulseGlass.motionEnabled()
            (modes + listOf(power, menu, test)).forEach { PulseGlass.press(it, true) }
            listOf(node, audit, status, profile, exit, ipTitle).forEach { PulseGlass.press(it) }
        }
    }

    fun select(index:Int) {
        modes.forEachIndexed { i,v ->
            v.isSelected=i==index
            v.text=(if(v.isSelected) "✓ " else "")+listOf("规则","全局","直连")[i]
            v.setTextColor(if(v.isSelected) blue else ink)
        }
        cache=null
        invalidate()
    }

    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        super.onLayout(changed,l,t,r,b)
        val rects=panes.map { v -> Rect(0,0,v.width,v.height).also { offsetDescendantRectToMyCoords(v,it) } }
        if(changed || rects!=geometry) {
            geometry=rects
            cache=null
            invalidate()
        }
    }

    override fun onDraw(canvas:Canvas) {
        if(width==0 || height==0 || geometry.isEmpty()) return
        val layer=cache ?: render().also { cache=it }
        target.set(0,0,width,height)
        canvas.drawBitmap(layer,null,target,paint)
    }

    // Cache the optical layer at a bounded resolution, independent of traffic updates.
    private fun render():Bitmap {
        val scale=min(1f,1.6f/density)
        val w=max(1,(width*scale).roundToInt())
        val h=max(1,(height*scale).roundToInt())
        val d=density*scale
        val bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val c=Canvas(bmp)
        val p=Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader=PulseGlass.ribbons(w,h)
        c.drawPaint(p)
        p.shader=PulseGlass.glow(w)
        c.drawPaint(p)
        val source=IntArray(w*h)
        bmp.getPixels(source,0,w,0,0,w,h)
        // Draw the large panes first, then the nested controls.
        for(i in panes.indices.sortedBy { if(panes[it] is TextView) 1 else 0 }) {
            val view=panes[i]
            val small=view is TextView
            val tint=view.isSelected || view===latency
            val box=RectF(geometry[i]).apply { left*=scale;right*=scale;top*=scale;bottom*=scale }
            val bw=box.width()
            val bh=box.height()
            if(bw<1 || bh<1)continue
            val radius=if(small) min(bw,bh)/2 else 20*d
            p.shader=null
            p.color=Color.WHITE
            p.setShadowLayer((if(small)4 else 7)*d,0f,3*d,0x46795991)
            c.drawRoundRect(box,radius,radius,p)
            p.clearShadowLayer()
            val nx=ceil(bw).toInt()
            val ny=ceil(bh).toInt()
            val pixels=IntArray(nx*ny)
            for(y in 0 until ny) for(x in 0 until nx) {
                val dx=x+.5f-bw/2
                val dy=y+.5f-bh/2
                val u=abs(dx)-bw/2+radius
                val v=abs(dy)-bh/2+radius
                val q=max(0f,u)
                val z=max(0f,v)
                val len=sqrt(q*q+z*z)
                val distance=radius-len-min(0f,max(u,v))
                val rim=(1-distance/((if(small)9 else 12)*d)).coerceIn(0f,1f)
                val normalX=sign(dx)*(if(len>0) q/len else if(u>v) 1f else 0f)
                val normalY=sign(dy)*(if(len>0) z/len else if(v>=u) 1f else 0f)
                val bend=rim*rim*(if(small)14 else 22)*d
                val sx=(box.left+x-.038f*dx-normalX*bend+6*d).toInt().coerceIn(0,w-1)
                val sy=(box.top+y-.06f*dy-normalY*bend+4*d).toInt().coerceIn(0,h-1)
                val rgb=source[sy*w+sx]
                val light=-.58f*normalX-.82f*normalY
                val shine=((if(small)9 else 2)+rim*rim*rim*(8+20*light)-12*rim*(1-rim)).toInt()
                pixels[y*nx+x]=Color.rgb((Color.red(rgb)+shine-if(tint)42 else 0).coerceIn(0,255),
                    (Color.green(rgb)+shine-if(tint)23 else 0).coerceIn(0,255),(Color.blue(rgb)+shine).coerceIn(0,255))
            }
            val surface=Bitmap.createBitmap(pixels,nx,ny,Bitmap.Config.ARGB_8888)
            p.shader=BitmapShader(surface,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setTranslate(box.left,box.top) })
            }
            c.drawRoundRect(box,radius,radius,p)
            p.shader=LinearGradient(box.left,box.top,box.right,box.bottom,
                intArrayOf(Color.WHITE,0x99ffffff.toInt(),0x00ffffff,0x69ffffff),floatArrayOf(0f,.22f,.62f,1f),Shader.TileMode.CLAMP)
            p.style=Paint.Style.STROKE
            p.strokeWidth=d
            c.drawRoundRect(box,radius,radius,p)
            p.style=Paint.Style.FILL
        }
        return bmp
    }
}
