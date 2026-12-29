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
    private val modes = listOf(Mode.Rule, Mode.Global, Mode.Direct)
    private var mode: Mode? = null
    private var started = 0L
    private var switching: Job? = null
    private val key get() = PulsePolicy.route(mode == Mode.Direct, group)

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
    private val percentiles = TextView(host).apply { gravity = android.view.Gravity.CENTER }
    private val trend = TextView(host).apply { gravity = android.view.Gravity.CENTER }
    private val pace = Button(host)
    private val periods = listOf(10, 15, 30, 60)
    private var seconds = prefs.getInt("sampleSeconds", 10).takeIf { it in periods } ?: 10
    private fun foreground() = host.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    private val history = java.util.ArrayDeque<String>()
    private var transport = ""
    private val clock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)

    private fun record(text: String) {
        if (history.size >= 60) history.removeFirst()
        history.addLast(clock.format(java.util.Date()) + "  " + text)
    }

    private fun clearWindow() {
        quality.clear()
        percentiles.text = quality.window.percentiles
        trend.text = quality.window.trend
        home.metrics.forEach { it.text = "—" }
    }

    private val checks = HomeChecks(host, home, { failures ->
        PulsePolicy.interval(seconds, toolsDialog?.isShowing == true, failures)
    }, {
        val epoch = generation
        host.launch {
            if (epoch == generation && active && foreground()) refresh(true, currentProfile)
        }
    }) { ms, network ->
        if (network != transport) {
            if (transport.isNotEmpty()) {
                record("网络变化：$transport → $network")
                clearWindow()
            }
            transport = network
        }
        quality.add(ms)
        val label = if (ms < 0) "失败" else "$ms ms"
        record("$network · " + node.ifEmpty { key } + " · $label")
        percentiles.text = quality.window.percentiles
        trend.text = quality.window.trend
        quality.window.summary.forEachIndexed { i, value -> home.updateText(home.metrics[i], value) }
    }
    private var exitJob: Job?=null
    private var active=false
    private fun toast(s:String) = Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    init {
        home.quality.setOnClickListener { showNetworkTools() }
        home.modes.forEachIndexed { i, button -> button.setOnClickListener { changeMode(modes[i]) } }
        homeNode.setOnClickListener { chooseNode() }
        tools.addView(quality, -1, (230 * density).toInt())
        tools.addView(percentiles, -1, -2)
        tools.addView(trend, -1, -2)
        pace.text = "首页采样间隔 · $seconds 秒"
        pace.setOnClickListener {
            AlertDialog.Builder(host).setTitle("首页采样间隔")
                .setSingleChoiceItems(periods.map { "$it 秒" }.toTypedArray(), periods.indexOf(seconds)) { dialog, i ->
                    seconds = periods[i]
                    prefs.edit().putInt("sampleSeconds", seconds).apply()
                    pace.text = "首页采样间隔 · $seconds 秒"
                    checks.reschedule()
                    dialog.dismiss()
                }.show()
        }
        tools.addView(pace, -1, -2)
        tools.addView(Button(host).apply {
            text = "近期采样与网络变化"
            setOnClickListener {
                AlertDialog.Builder(host).setTitle("最近 60 条 · 仅本页内存")
                    .setMessage(history.toList().asReversed().joinToString("\n").ifEmpty { "暂无记录" })
                    .setNeutralButton("清空") { _, _ -> history.clear() }
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        })
        tools.addView(Button(host).apply { text = "检测出口"; setOnClickListener { exit() } })
        tools.addView(result, -1, -2)
    }

    fun showNetworkTools() {
        if (!active || toolsDialog != null || !foreground()) return
        val dialog = AlertDialog.Builder(host)
            .setTitle(key)
            .setView(ScrollView(host).apply { addView(tools, -1, -2) })
            .setPositiveButton(android.R.string.ok, null)
            .create()
        toolsDialog = dialog
        dialog.setOnDismissListener {
            stopExit()
            (tools.parent as? android.view.ViewGroup)?.removeView(tools)
            toolsDialog = null
            checks.reschedule()
        }
        dialog.show()
        checks.reschedule()
    }

    fun stop() {
        checks.stop()
        nextNodeRead = Long.MAX_VALUE
        generation++
        toolsDialog?.dismiss()
        stopExit()
        clearWindow()
    }

    private fun stopExit() {
        exitJob?.cancel()
        result.visibility = View.GONE
    }

    suspend fun refresh(enabled:Boolean, profile:String) {
        stop()
        val epoch = generation
        if (!enabled || profile != currentProfile) { history.clear(); transport = "" }
        currentProfile=profile
        active=enabled
        // Resolve the state into locals. No suspended, stale refresh can overwrite a newer one.
        val state = if (enabled) withClash {
            Triple(queryTunnelState().mode, queryProxyGroupNames(false), queryStartedAt())
        } else null
        if (epoch != generation) return
        val nextMode = state?.first
        val nextNames = state?.second.orEmpty()
        val saved = prefs.getString("group:$profile", null)
        val nextGroup = when {
            nextMode == Mode.Direct || nextNames.isEmpty() -> ""
            nextMode == Mode.Global && "GLOBAL" in nextNames -> "GLOBAL"
            saved != null && saved in nextNames -> saved
            else -> withClash { queryProxyGroupNames(true) }.firstOrNull { it in nextNames } ?: nextNames.first()
        }
        if (epoch != generation) return
        val selectedNode = if (nextGroup.isNotEmpty()) {
            withClash { JSONObject(probe(nextGroup, -1)).optString("node") }
        } else ""
        if (epoch != generation || (enabled && !foreground())) return
        mode = nextMode
        names = nextNames
        group = nextGroup
        node = selectedNode
        started = state?.third ?: 0L
        home.select(modes.indexOf(mode))
        home.modes.forEach { it.isEnabled = enabled; it.alpha = if (enabled) 1f else .55f }
        homeNode.isEnabled = enabled && group.isNotEmpty()
        updateTime()
        val prefix = if (UiStore(host).enableVpn) "VPN" else "代理"
        home.status.text = prefix + if (enabled) " 已连接" else " 未连接"
        nextNodeRead = android.os.SystemClock.elapsedRealtime() + 5000L
        home.updateText(homeNode, when {
            !enabled -> host.getString(R.string.home_node_stopped)
            state?.first == com.github.kr328.clash.core.model.TunnelState.Mode.Direct -> host.getString(R.string.home_direct)
            group.isEmpty() -> host.getString(R.string.home_no_group)
            node.isEmpty() -> group
            else -> "$node  ›"
        })
        home.route.text=if(enabled) "$key · HTTPS 延迟" else "连接后自动测量 HTTPS 延迟"
        checks.start(if (enabled) key else "", node)
    }

    suspend fun refreshAutomaticNode() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!active || mode == Mode.Direct || group.isEmpty() || now < nextNodeRead) return
        nextNodeRead = now + 5_000
        val key = group
        val snapshot = generation
        val current = try {
            withClash { JSONObject(probe(key, -1)).optString("node") }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (!foreground()) return
        if (snapshot == generation && current.isNotEmpty() && current != node) {
            generation++
            node = current
            home.updateText(homeNode, "$node  ›")
            clearWindow()
            stopExit()
            checks.start(key, node)
        }
    }

    fun chooseGroup() {
        if(mode == Mode.Direct) { toast("直连模式使用 DIRECT"); return }
        if(mode == Mode.Global) { toast("全局模式使用 GLOBAL 策略组"); return }
        if(names.isEmpty()) { toast(host.getString(R.string.home_no_group)); return }
        val epoch = generation
        AlertDialog.Builder(host).setTitle("选择要查看和检测的策略组")
            .setSingleChoiceItems(names.toTypedArray(),names.indexOf(group)){ d,i ->
                d.dismiss()
                if (epoch != generation || !foreground()) return@setSingleChoiceItems
                prefs.edit().putString("group:"+currentProfile,names[i]).apply()
                host.launch { refresh(active,currentProfile) }
            }.show()
    }
    private fun chooseNode() {
        if(!active || mode == Mode.Direct || group.isEmpty()) return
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
                        val request = generation
                        val ok=withClash { patchSelector(key,target) && queryProxyGroup(key,ProxySort.Default).now==target }
                        if (request != generation) return@launch
                        if(!ok) toast("切换失败，已重新读取内核选择")
                        refresh(active,currentProfile)
                    }
                }.show()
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
                    if(epoch!=generation || !foreground()) return@launch
                    if (data != null && !PulsePolicy.accepts(node, data.optString("node"), data.optBoolean("changed"))) {
                        result.text = "节点已变化，请重新检测"
                        return@launch
                    }
                    result.text=if(data==null || !data.has("ip")) "出口查询失败 · 请重新检测" else
                        data.getString("ip")+"  ·  "+data.optString("country")+" "+data.optString("region")+"\n"+
                        data.optString("isp")+"  ·  AS"+data.optInt("asn")
                }
            }.show()
    }
}

internal class Quality(host: MainActivity,private val blue:Int): View(host) {
    private val d=resources.displayMetrics.density
    private val sp=android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
        .coerceIn(d, 1.35f*d)
    private val ink=TextView(host).currentTextColor
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    val window = QualityWindow()
    private val points get() = window.points
    private var metric=0
    private val titles=listOf("HTTPS 延迟","平均抖动","失败率")
    init {
        contentDescription="切换延迟、抖动或失败率曲线"
        setOnClickListener {
            metric = (metric + 1) % 3
            updateDescription()
            invalidate()
        }
    }
    override fun onTouchEvent(event:android.view.MotionEvent):Boolean {
        if(event.actionMasked==android.view.MotionEvent.ACTION_UP && event.y<65*d) {
            metric=((event.x*3/width).toInt().coerceIn(0,2)+2)%3
        }
        return super.onTouchEvent(event)
    }
    fun clear() {
        window.clear()
        contentDescription = "等待网络质量样本"
        invalidate()
    }
    fun add(v: Int) {
        window.add(v)
        updateDescription()
        invalidate()
    }
    private fun updateDescription() {
        contentDescription = "当前曲线：" + titles[metric] + "。" + titles.zip(window.summary).joinToString("，") { it.first + it.second } +
            "。轻点切换曲线。"
    }
    override fun onDraw(c:Canvas) {
        fun label(s:String,x:Float,y:Float,color:Int=ink,size:Int=12) {
            p.color=color;p.textSize=size*sp;p.textAlign=Paint.Align.CENTER
            val limit = if (y <= 46f) width/3f - 6*d else width - 8*d
            val measured = p.measureText(s)
            if (measured > limit && limit > 0f) p.textSize *= limit / measured
            c.drawText(s,x,y*d,p)
        }
        val n=points.size
        val values = window.summary
        val series = window.series(metric)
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
        label("详情约 5 秒一次 · 连续失败后降频",width/2f,216f,blue)
    }
}
