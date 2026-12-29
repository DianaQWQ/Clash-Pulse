package com.github.kr328.clash

import android.graphics.*
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.TunnelState.Mode
import com.github.kr328.clash.design.store.UiStore
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.design.MainDesign
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.*
import org.json.JSONObject

internal class PulsePanel(private val host: MainActivity, design: MainDesign) {
    private val home = design.home
    private val homeNode = home.node
    private val checks = HomeChecks(host, home)
    private val modes = listOf(Mode.Rule, Mode.Global, Mode.Direct)
    private var mode: Mode? = null
    private var started = 0L
    private var switching: Job? = null
    private val key get() = if(mode == Mode.Direct || group.isEmpty()) "DIRECT" else group

    fun updateTime() {
        val seconds = (android.os.SystemClock.elapsedRealtime()-started).coerceAtLeast(0)/1000
        val time = if(!active || started == 0L) "本次运行   —" else
            "本次运行   %02d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)
        if (home.runtime.text != time) home.runtime.text = time
    }

    private fun changeMode(next: Mode) {
        if(!active || mode == next || switching?.isActive == true) return
        switching = host.launch {
            stop()
            val epoch = generation
            home.modes.forEach { it.isEnabled = false }
            val changed = runCatching {
                withClash {
                    val slot = Clash.OverrideSlot.Session
                    val settings = queryOverride(slot)
                    settings.mode = next
                    patchOverride(slot, settings)
                }
                withTimeoutOrNull(5000) {
                    while(withClash { queryTunnelState().mode } != next) delay(150)
                    true
                } == true
            }.getOrDefault(false)
            ensureActive()
            if(epoch == generation) {
                refresh(active,currentProfile)
                if(!changed && mode != next) toast("切换未生效，已重新读取代理模式")
            }
        }
    }

    private val prefs = host.getSharedPreferences("pulse", 0)
    private val density = host.resources.displayMetrics.density
    private val dark = Color.red(host.resolveThemedColor(com.google.android.material.R.attr.colorSurface)) < 128
    private val blue = Color.parseColor(if (dark) "#8FC4FF" else "#1759B2")
    private val tools = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private val quality = Quality(host, blue)
    private val result = TextView(host).apply {
        gravity = android.view.Gravity.CENTER
        setPadding(16, 8, 16, 16)
        visibility = View.GONE
    }
    private var toolsDialog: AlertDialog? = null

    private var names=listOf<String>()
    private var group=""
    private var node=""
    private var nextNodeRead = 0L
    private var currentProfile=""
    private var generation=0
    private var sampleJob: Job?=null
    private var exitJob: Job?=null
    private var active=false
    private fun toast(s:String) = Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    init {
        home.modes.forEachIndexed { i, button -> button.setOnClickListener { changeMode(modes[i]) } }
        homeNode.setOnClickListener { chooseNode() }
        tools.addView(quality, -1, (230 * density).toInt())
        tools.addView(Button(host).apply { text = "检测出口"; setOnClickListener { exit() } })
        tools.addView(result, -1, -2)
    }

    fun showNetworkTools() {
        if (!active || toolsDialog?.isShowing == true) return
        val dialog = AlertDialog.Builder(host)
            .setTitle(group.ifEmpty { "DIRECT" })
            .setView(tools)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        toolsDialog = dialog
        dialog.setOnDismissListener {
            stopSamples()
            (tools.parent as? android.view.ViewGroup)?.removeView(tools)
            toolsDialog = null
        }
        dialog.show()
        monitor()
    }

    fun stop() {
        checks.stop()
        generation++
        toolsDialog?.dismiss()
        stopSamples()
    }

    private fun stopSamples() {
        sampleJob?.cancel()
        exitJob?.cancel()
        result.visibility = View.GONE
        quality.clear()
    }

    suspend fun refresh(enabled:Boolean, profile:String) {
        stop()
        currentProfile=profile
        active=enabled
        val state = if (enabled) withClash {
            queryTunnelState().mode to queryProxyGroupNames(false)
        } else null
        mode=state?.first
        home.select(modes.indexOf(mode))
        home.modes.forEach { it.isEnabled=enabled; it.alpha=if(enabled) 1f else .55f }
        started=if(enabled) withClash { queryStartedAt() } else 0L
        updateTime()
        val prefix=if(UiStore(host).enableVpn) "VPN" else "代理"
        home.status.text=prefix + if(enabled) " 已连接" else " 未连接"
        names = state?.second.orEmpty()
        group = if(mode == Mode.Global && "GLOBAL" in names) "GLOBAL" else prefs.getString("group:$profile", null)?.takeIf { it in names }
            ?: defaultGroup()
        homeNode.isEnabled = enabled && group.isNotEmpty()
        val selectedGroup = group.takeIf { it.isNotEmpty() }?.let { name ->
            withClash { queryProxyGroup(name, ProxySort.Default) }
        }
        node = selectedGroup?.now.orEmpty()
        nextNodeRead = 0L
        homeNode.text = when {
            !enabled -> host.getString(R.string.home_node_stopped)
            state?.first == com.github.kr328.clash.core.model.TunnelState.Mode.Direct -> host.getString(R.string.home_direct)
            group.isEmpty() -> host.getString(R.string.home_no_group)
            node.isEmpty() -> group
            else -> "$node  ›"
        }
        home.route.text=if(enabled) "$key · HTTPS 延迟 · 每 10 秒更新" else "连接后自动测量 HTTPS 延迟"
        checks.start(if(enabled) key else "")
    }

    private suspend fun defaultGroup(): String {
        if (names.isEmpty()) return ""
        return withClash { queryProxyGroupNames(true) }.firstOrNull { it in names } ?: names.first()
    }

    suspend fun refreshAutomaticNode() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!active || group.isEmpty() || now < nextNodeRead) return
        nextNodeRead = now + 5_000
        val key = group
        val snapshot = generation
        val current = withClash { queryProxyGroup(key, ProxySort.Default).now }
        if (snapshot == generation && current.isNotEmpty() && current != node) {
            node = current
            homeNode.text = "$node  ›"
            checks.start(key)
        }
    }

    fun chooseGroup() {
        if(mode == Mode.Global) { toast("全局模式使用 GLOBAL 策略组"); return }
        if(names.isEmpty()) { toast(host.getString(R.string.home_no_group)); return }
        AlertDialog.Builder(host).setTitle("选择要查看和检测的策略组")
            .setSingleChoiceItems(names.toTypedArray(),names.indexOf(group)){ d,i ->
                d.dismiss()
                prefs.edit().putString("group:"+currentProfile,names[i]).apply()
                host.launch { refresh(active,currentProfile) }
            }.show()
    }
    private fun chooseNode() {
        if(!active || group.isEmpty()) return
        host.launch {
            val key=group
            val epoch=generation
            val g=withClash { queryProxyGroup(key,ProxySort.Default) }
            if(epoch!=generation) return@launch
            if(g.type!="Selector") {
                AlertDialog.Builder(host).setTitle(key).setMessage("此策略组自动选节点。")
                    .setNeutralButton("选择首页策略组") { _, _ -> chooseGroup() }
                    .setPositiveButton(android.R.string.ok, null).show()
                return@launch
            }
            val choices=g.proxies.map { it.name + if(it.delay in 1..65534) " · ${it.delay} ms" else "" }
            AlertDialog.Builder(host).setTitle(key)
                .setSingleChoiceItems(choices.toTypedArray(),g.proxies.indexOfFirst{it.name==g.now}){ d,i ->
                    d.dismiss()
                    val target=g.proxies[i].name
                    if(epoch==generation && target!=g.now) host.launch {
                        if(epoch!=generation) return@launch
                        stop()
                        val ok=withClash { patchSelector(key,target) && queryProxyGroup(key,ProxySort.Default).now==target }
                        if(!ok) toast("切换失败，已重新读取内核选择")
                        refresh(active,currentProfile)
                    }
                }.show()
        }
    }
    private fun monitor() {
        sampleJob?.cancel()
        if (!active) return
        val epoch=generation
        val key=this.key
        sampleJob=host.launch {
            while(isActive && generation==epoch) {
                val start=android.os.SystemClock.elapsedRealtime()
                val ms=runCatching { withClash { JSONObject(probe(key,0)).getInt("ms") } }.getOrDefault(-1)
                ensureActive()
                if(epoch!=generation) break
                if(group.isNotEmpty()){
                    val actual=withClash {queryProxyGroup(key,ProxySort.Default).now}
                    if(epoch!=generation) break
                    if(actual!=node){
                        node=actual
                        result.visibility=View.GONE
                        quality.clear()
                        homeNode.text = "$node  ›"
            checks.start(key)
                    }
                }
                quality.add(ms)
                delay(maxOf(500L,5000L+start-android.os.SystemClock.elapsedRealtime()))
            }
        }
    }
    private fun exit() {
        if(exitJob?.isActive==true) return
        val key=this.key
        val requested=generation
        AlertDialog.Builder(host).setTitle("检测 $key 的公网出口")
            .setMessage("通过此策略向 ipwho.is 发起一次 HTTPS 查询。对方会看到出口 IP，结果仅代表本次请求。")
            .setNegativeButton("取消",null).setPositiveButton("检测"){_,_->
                if(requested!=generation)return@setPositiveButton
                val epoch=generation
                exitJob=host.launch {
                    result.visibility=View.VISIBLE
                    result.text="正在查询…"
                    val data=runCatching { withClash { JSONObject(probe(key,1)) } }.getOrNull()
                    ensureActive()
                    if(epoch!=generation) return@launch
                    result.text=if(data==null || !data.has("ip")) "出口查询失败 · 点击重试" else
                        data.getString("ip")+"  ·  "+data.optString("country")+" "+data.optString("region")+"\n"+
                        data.optString("isp")+"  ·  AS"+data.optInt("asn")
                }
            }.show()
    }
}

internal class Quality(host: MainActivity,private val blue:Int): View(host) {
    private val d=resources.displayMetrics.density
    private val ink=TextView(host).currentTextColor
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val points=mutableListOf<Int>()
    private var metric=0
    private val titles=listOf("HTTPS 延迟","平均抖动","失败率")
    init {
        contentDescription="切换延迟、抖动或失败率曲线"
        setOnClickListener { metric=(metric+1)%3; invalidate() }
    }
    override fun onTouchEvent(event:android.view.MotionEvent):Boolean {
        if(event.actionMasked==android.view.MotionEvent.ACTION_UP && event.y<65*d) {
            metric=((event.x*3/width).toInt().coerceIn(0,2)+2)%3
        }
        return super.onTouchEvent(event)
    }
    fun clear(){ points.clear();invalidate() }
    fun add(v:Int){
        points.add(v)
        if(points.size>12)points.removeAt(0)
        invalidate()
    }
    override fun onDraw(c:Canvas) {
        fun label(s:String,x:Float,y:Float,color:Int=ink,size:Int=12) {
            p.color=color;p.textSize=size*d;p.textAlign=Paint.Align.CENTER
            c.drawText(s,x,y*d,p)
        }
        val n=points.size
        val diffs=points.zipWithNext().filter{it.first>=0 && it.second>=0}.map{kotlin.math.abs(it.second-it.first)}
        val last=points.lastOrNull()
        val values=listOf(when {last==null->"…";last<0->"失败";else->"$last ms"},
            if(diffs.isEmpty()) "—" else "${diffs.average().toInt()} ms",if(n==0)"—" else "${100*points.count{it<0}/n}%")
        val series=points.indices.map { i ->
            when(metric){
                1 -> if(i==0 || points[i]<0 || points[i-1]<0) -1 else kotlin.math.abs(points[i]-points[i-1])
                2 -> points.take(i+1).count{it<0}*100/(i+1)
                else -> points[i]
            }
        }
        val unit=if(metric==2) "%" else " ms"
        for(i in 0..2){
            val x=width*(i+.5f)/3
            label(titles[i],x,22f,if(i==metric)blue else ink)
            if(i==metric){
                p.strokeWidth=2*d
                c.drawLine(x-21*d,54*d,x+21*d,54*d,p)
            }
            label(values[i],x,46f,blue,15)
        }
        val max=if(metric==2)100 else maxOf(50,series.maxOrNull()?:0)
        val left=16*d
        val step=(width-2*left)/11
        p.strokeWidth=d
        for(i in 0..3){
            p.color=ink;p.alpha=38
            c.drawLine(left,(78+32*i)*d,width-left,(78+32*i)*d,p)
        }
        label("$max$unit",left+26*d,72f,ink,10)
        fun y(v:Int)=(174f-96f*v/max)*d
        for(i in points.indices) {
            val x=width-left-(n-1-i)*step
            val v=series[i]
            p.strokeWidth=2*d
            p.color=blue
            if(v<0){
                if(points[i]>=0)continue
                p.color=0xffe26a40.toInt()
                c.drawLine(x-3*d,170*d,x+3*d,176*d,p)
                c.drawLine(x-3*d,176*d,x+3*d,170*d,p)
            }else{
                if(i>0 && series[i-1]>=0)c.drawLine(x-step,y(series[i-1]),x,y(v),p)
                c.drawCircle(x,y(v),3*d,p)
            }
        }
        val caption=listOf("延迟 · × 请求失败","相邻成功请求的延迟差","窗口内累计失败率")[metric]
        label("$n / 12 次  ·  $caption",width/2f,196f)
        label("www.gstatic.com  ·  约 5 秒一次",width/2f,216f,blue)
    }
}
