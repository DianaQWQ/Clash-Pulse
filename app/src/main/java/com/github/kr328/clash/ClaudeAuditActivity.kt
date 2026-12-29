package com.github.kr328.clash

import android.content.Intent
import android.graphics.Color
import com.github.kr328.clash.design.PulseMotion
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import com.github.kr328.clash.design.ClaudeAuditDesign
import com.github.kr328.clash.design.R as DR
import com.github.kr328.clash.design.util.resolveThemedColor
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.util.withProfile
import com.github.kr328.clash.core.model.ProxySort
import kotlinx.coroutines.*
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

class ClaudeAuditActivity : BaseActivity<ClaudeAuditDesign>() {
    private val prefs by lazy { getSharedPreferences("app-check",0) }
    private val known = linkedMapOf("com.anthropic.claude" to "Claude","com.openai.chatgpt" to "ChatGPT",
        "com.google.android.apps.bard" to "Gemini")
    private val targets = listOf("www.gstatic.com","claude.ai","chatgpt.com","gemini.google.com","github.com")
    private val apps=linkedMapOf<String,String>()
    private var selected=listOf<String>()
    private val dark by lazy { Color.red(resolveThemedColor(com.google.android.material.R.attr.colorSurface))<128 }
    private val ink by lazy { Color.parseColor(if(dark)"#EAF1FB" else "#152D47") }
    private val muted by lazy { Color.parseColor(if(dark)"#BACADB" else "#4E647A") }
    private val blue by lazy { Color.parseColor(if(dark)"#98C9FF" else "#1456AC") }
    private val warn by lazy { Color.parseColor(if(dark)"#FFBF85" else "#A34712") }
    private var snapshot=JSONObject()
    private lateinit var body:LinearLayout
    private lateinit var status:TextView
    private lateinit var start:TextView
    private lateinit var stop:TextView
    private lateinit var list:LinearLayout
    private lateinit var output:LinearLayout
    private var last=""
    private var operation:Job?=null
    private val lock=kotlinx.coroutines.sync.Mutex()
    private var group=""
    private var host=""
    private var groups=listOf<String>()
    private fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
    private fun LinearLayout.block(horizontal:Boolean=false, card:Boolean=false):LinearLayout =
        LinearLayout(this@ClaudeAuditActivity).also { box->
            box.orientation=if(horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if(card){
                box.setBackgroundResource(DR.drawable.pulse_surface)
                box.elevation=dp(2).toFloat()
                box.setPadding(dp(15),dp(10),dp(15),dp(10))
            }
            addView(box,LinearLayout.LayoutParams(-1,-2).apply{if(card)bottomMargin=dp(12)})
        }
    private fun LinearLayout.label(value:String,size:Int=14,color:Int=muted):TextView =
        TextView(this@ClaudeAuditActivity).also {
            it.text=value
            it.textSize=size.toFloat()
            it.setTextColor(color)
            it.setPadding(0,dp(4),0,dp(4))
            it.setLineSpacing(dp(2).toFloat(),1f)
            if(size>=16)it.typeface=android.graphics.Typeface.create("sans-serif-medium",0)
            addView(it,LinearLayout.LayoutParams(-1,-2))
        }
    private fun LinearLayout.button(value:String,primary:Boolean=false,click:()->Unit):TextView {
        val row=orientation==LinearLayout.HORIZONTAL
        return label(value,15,if(primary) Color.WHITE else blue).apply{
            minHeight=dp(46)
            gravity=Gravity.CENTER
            setBackgroundResource(if(primary) DR.drawable.pulse_primary else DR.drawable.pulse_row)
            PulseMotion.press(this)
            layoutParams=LinearLayout.LayoutParams(if(row)0 else -1,-2,if(row)1f else 0f).apply{topMargin=dp(6); if(row) { marginStart=dp(3); marginEnd=dp(3) }}
            isFocusable=true
            setOnClickListener{click()}
        }
    }
    private fun toast(text:String)=Toast.makeText(this,text,Toast.LENGTH_LONG).show()
    private fun open(i:Intent?) {
        if(i==null || runCatching { startActivity(i) }.isFailure)toast("当前用户下无法打开此应用")
    }
    private fun syncSelection(){
        selected=prefs.getString("chosen",null)?.split(',')?.filter{it.isNotEmpty()}?.take(8)
            ?: known.keys.filter{it in apps}
    }

    override suspend fun main(){
        title=getString(DR.string.claude_audit)
        val ui=ClaudeAuditDesign(this)
        setContentDesign(ui)
        body=ui.content
        val loading=body.label("正在读取本机应用…")
        val entries=withContext(Dispatchers.IO){
            val q=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            packageManager.queryIntentActivities(q,0).mapNotNull{
                val id=it.activityInfo.packageName
                if(id==packageName)null else id to it.loadLabel(packageManager).toString()
            }.distinctBy{it.first}.sortedBy{it.second.lowercase()}
        }
        apps.putAll(entries)
        syncSelection()
        body.removeView(loading)
        auditPage()
        refresh("read")
        val polling=launch {
            while(isActive){
                if(activityStarted && stop.visibility==View.VISIBLE)refresh("read")
                delay(1500)
            }
        }
        try{
            for(event in events){
                when(event){
                    Event.ActivityStart -> {
                        syncSelection()
                        refresh("read")
                        if (::diagnostics.isInitialized && diagnostics.visibility == View.VISIBLE) loadGroups()
                    }
                    Event.ProfileLoaded,Event.ClashStop,Event.ServiceRecreated,Event.ClashStart -> {
                        operation?.cancel()
                        refresh("clear")
                        if (::diagnostics.isInitialized && diagnostics.visibility == View.VISIBLE) {
                            output.removeAllViews()
                            loadGroups()
                        }
                    }
                    else -> Unit
                }
            }
        }finally{polling.cancel()}
    }

    private fun appName(id:String)=apps[id]?:known[id]?:id
    private fun pick(){
        val choices=selected.toMutableSet()
        val container=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),0,dp(18),0)}
        val search=EditText(this).apply{hint="搜索名称或包名";isSingleLine=true}
        container.addView(search)
        val items=ListView(this).apply{choiceMode=ListView.CHOICE_MODE_MULTIPLE}
        container.addView(items,LinearLayout.LayoutParams(-1,dp(300)))
        val all=(selected+known.keys+apps.keys).distinct()
        var shown=all
        fun filter(s:String){
            shown=all.filter{it.contains(s,true)||appName(it).contains(s,true)}
            items.adapter=ArrayAdapter(this,android.R.layout.simple_list_item_multiple_choice,shown.map{
                appName(it)+if(it in apps)"\n$it" else " · 未安装或不可启动"
            })
            shown.forEachIndexed{i,id->items.setItemChecked(i,id in choices)}
        }
        filter("")
        search.doAfterTextChanged{filter(it.toString().trim())}
        items.setOnItemClickListener{_,_,i,_->
            val id=shown[i]
            if(id in choices)choices.remove(id)
            else if(id in apps && choices.size<8)choices.add(id)
            else toast(if(id !in apps)"当前用户下未找到此应用" else "最多同时选择 8 个应用")
            items.setItemChecked(i,id in choices)
        }
        AlertDialog.Builder(this).setTitle("选择应用 · 最多 8 个").setView(container)
            .setNegativeButton("取消",null).setPositiveButton("确定"){_,_->
                if(selected.toSet()!=choices){
                    selected=choices.toList()
                    prefs.edit().putString("chosen",selected.joinToString(",")).apply()
                    last=""
                    launch{refresh("clear")}
                }
            }.show()
    }

    private fun auditPage(){
        val card=body.block(card=true)
        card.label("新连接监测  ·  90 秒",18,ink)
        status=card.label("")
        val actions=card.block(horizontal=true)
        actions.button("选择应用"){pick()}
        start=actions.button("开始检查",true){
            launch {
                if(refresh("start") && selected.size==1)open(packageManager.getLaunchIntentForPackage(selected.first()))
            }
        }
        val controls=card.block(horizontal=true)
        stop=controls.button("停止检查"){launch{refresh("stop")}}
        controls.button("清空记录"){launch{refresh("clear")}}
        list=body.block()
        diagnosticToggle = body.button("网络诊断  ▾") { toggleDiagnostics() }
        diagnostics = body.block().apply { visibility = View.GONE }
        body.block(horizontal=true).apply{
            button("网络设置"){open(Intent(this@ClaudeAuditActivity,NetworkSettingsActivity::class.java))}
            button("系统 VPN"){open(Intent(Settings.ACTION_VPN_SETTINGS))}
        }
        body.label("每轮 90 秒，仅记录 Clash 识别的所选应用新连接，每个应用保留最近 12 条详情。切换应用列表会清空本轮。旧连接、绕过 VPN 或无法归属 UID 的连接不计入。Gemini 的部分请求可能由 Google 应用发起。",13)
    }

    private fun issue(item:JSONObject):String?=when{
        item.optInt("uid",-1)<0 -> "未安装或当前用户不可见"
        item.optBoolean("shared") -> "多个应用共享 UID，无法单独归属"
        !item.optBoolean("included") -> "访问控制已排除此应用"
        else -> null
    }
    private fun prerequisite(r:JSONObject):String?=when{
        !r.optBoolean("supported")->"检查需要 Android 10 或以上版本"
        !r.optBoolean("vpn")->"请开启自动路由系统流量并启动 VPN"
        r.optBoolean("systemProxy")->"请先停止服务，在网络设置关闭系统代理后重新启动"
        else->null
    }
    private suspend fun refresh(action:String):Boolean{
        lock.lock()
        try{
            val selection=selected
            val r=JSONObject(withClash{audit(action,selection.joinToString(","))})
            if(selection!=selected)return false
            snapshot=r
            val states=r.getJSONObject("apps")
            val seconds=selected.maxOfOrNull{states.optJSONObject(it)?.optJSONObject("stats")?.optInt("seconds")?:0}?:0
            val valid=selected.count{issue(states.getJSONObject(it))==null}
            val problem=prerequisite(r)
            val can=valid>0 && problem==null
            start.isEnabled=can
            start.alpha=if(can)1f else .45f
            start.text=if(seconds>0)"重新检查" else "开始检查"
            stop.visibility=if(seconds>0)View.VISIBLE else View.GONE
            status.text=problem?:when{
                selected.isEmpty()->"请选择 Claude、ChatGPT、Gemini 或其他已安装应用。"
                valid==0->"所选应用均无法检查，请查看下方原因。"
                seconds>0->"剩余 $seconds 秒 · 请逐个打开应用并发起新请求"
                selected.any{states.optJSONObject(it)?.has("stats")==true}->"本轮检查已结束 · 可查看详情或重新检查"
                else->"可检查 $valid 个应用 · 单选时自动打开应用"
            } + if(r.optBoolean("allowBypass"))"\n已允许应用绕过 VPN，结果可能不完整。" else if(r.optBoolean("lockdown"))"\n系统已阻止绕过 VPN，DIRECT 仍可直连。" else ""
            val key=states.toString().replace(Regex("\"seconds\":[0-9]+"),"")+problem+(seconds>0)
            if(last!=key || action!="read"){
                last=key
                list.removeAllViews()
                selected.forEach{ id->
                    val item=states.getJSONObject(id)
                    val reason=issue(item)
                    val stats=item.optJSONObject("stats")
                    list.block(card=true).apply{
                        label(appName(id),17,ink)
                        label(id,12)
                        if(reason!=null)label(reason,14,warn)
                        else if(stats==null)label("尚未检查")
                        else {
                            label(summary(stats),15,if(stats.optInt("direct")+stats.optInt("failed")>0)warn else ink)
                            label(counts(stats),13)
                            val recent = stats.optJSONArray("routes")
                            val latest = recent?.optJSONObject(recent.length() - 1)
                            if (latest != null) {
                                val rule = latest.optString("rule").ifBlank { "本次连接未报告命中规则" }
                                label(rule, 14, ink).apply { maxLines = 2 }
                                label(latest.optString("target"), 12).apply { maxLines = 1
                                    ellipsize = android.text.TextUtils.TruncateAt.END }
                            }
                        }
                        block(horizontal=true).apply{
                            if(id in apps)button("打开应用"){open(packageManager.getLaunchIntentForPackage(id))}
                            if((stats?.optJSONArray("routes")?.length()?:0)>0)button("连接详情"){details(id)}
                        }
                    }
                }
            }
            return r.optBoolean("started")
        }catch(e:CancellationException){throw e}
        catch(e:Exception){status.text="暂时无法读取服务，请检查 VPN 状态";return false}
        finally{lock.unlock()}
    }

    private fun summary(s:JSONObject)=when{
        s.optInt("direct")>0 && s.optInt("proxy")>0->"同时发现代理和直连"
        s.optInt("direct")>0->"观察到直连"
        s.optInt("proxy")>0->"观察到代理"
        s.optInt("blocked")>0->"发现拦截"
        s.optInt("failed")>0->"连接失败"
        s.optInt("unknown")>0->"出口未知"
        s.optInt("seconds")>0->"等待新连接"
        else->"未捕获新连接"
    }
    private fun counts(s:JSONObject)="代理 ${s.optInt("proxy")} · 直连 ${s.optInt("direct")} · 拦截 ${s.optInt("blocked")} · 失败 ${s.optInt("failed")} · 未知 ${s.optInt("unknown")}"
    private fun details(id:String){
        val rows=snapshot.optJSONObject("apps")?.optJSONObject(id)?.optJSONObject("stats")?.optJSONArray("routes")?:return
        val fmt=SimpleDateFormat("HH:mm:ss",Locale.getDefault())
        val labels=mapOf("direct" to "直连","proxy" to "代理","blocked" to "拦截","failed" to "失败")
        val text=(rows.length()-1 downTo 0).joinToString("\n\n"){i->
            val r=rows.getJSONObject(i)
            listOf(fmt.format(Date(r.optLong("at")))+"  "+(labels[r.optString("kind")]?:"未知")+" · "+r.optString("network").uppercase(),
                r.optString("target"),r.optString("rule"),r.optString("chain"),r.optString("endpoint")).filter{it.isNotBlank()}.joinToString("\n")
        }
        AlertDialog.Builder(this).setTitle(appName(id)+" · 最近连接").setMessage(text).setPositiveButton("关闭",null).show()
    }


    private lateinit var diagnostics: LinearLayout
    private lateinit var diagnosticToggle: TextView
    private lateinit var doctorStatus: TextView
    private lateinit var doctorStart: TextView

    private fun toggleDiagnostics() {
        val expand = diagnostics.visibility != View.VISIBLE
        if(expand) PulseMotion.reveal(diagnostics)
        diagnostics.visibility = if (expand) View.VISIBLE else View.GONE
        diagnosticToggle.text = if (expand) "网络诊断  ▴" else "网络诊断  ▾"
        if (expand) {
            if (!::policy.isInitialized) doctorPage()
            launch { loadGroups() }
        } else {
            operation?.cancel()
        }
    }

    private lateinit var policy:TextView
    private lateinit var target:TextView
    private fun doctorPage(){
        host=targets.first()
        val card=diagnostics.block(card=true)
        card.label("选择探测路径",18,ink)
        policy=card.button("读取策略组…"){
            if(groups.isNotEmpty()) AlertDialog.Builder(this).setTitle("探测策略组")
                .setItems(groups.toTypedArray()){_,i->group=groups[i];changed()}.show()
        }
        target=card.button(""){
            AlertDialog.Builder(this).setTitle("选择目标服务")
                .setItems(targets.toTypedArray()){_,i->host=targets[i];changed()}.show()
        }
        doctorStatus=card.label("",13)
        doctorStart=card.button("开始诊断",true){runDoctor()}
        output=diagnostics.block()
        diagnostics.button("查看代理与节点  ›"){if(clashRunning)open(Intent(this,ProxyActivity::class.java))else toast("请先启动 Clash")}
        diagnostics.label("探测只检查网络层。即使网站返回成功，也不能证明登录、账号权限或模型调用正常。不会发送聊天内容或账号凭据。",13)
        changed()
    }
    private fun changed(){
        output.removeAllViews()
        policy.text=if(group.isBlank())"暂无可用策略组" else "策略组  ·  $group  ▾"
        target.text="目标  ·  $host  ▾"
        doctorStatus.text=if(!clashRunning)"请先启动 Clash。未运行时可检查本地状态。" else
            "点击后使用内核 DNS，并经所选策略请求目标站和 www.gstatic.com。站点可见该次出口 IP。"
    }
    private suspend fun loadGroups(){
        val profile=withProfile{queryActive()?.uuid}
        groups=if(clashRunning)withClash{queryProxyGroupNames(false)}.ifEmpty{listOf("DIRECT")} else emptyList()
        val home=getSharedPreferences("pulse",0).getString("group:"+profile,null)
        val next=group.takeIf{it in groups}?:home?.takeIf{it in groups}?:groups.firstOrNull().orEmpty()
        if(next!=group || target.text.isBlank()){group=next;changed()}
    }
    private fun result(title:String,detail:String,attention:Boolean=false){
        output.block(card=true).apply{
            label(title,16,if(attention)warn else ink)
            label(detail)
        }
    }
    private fun runDoctor(){
        if(operation?.isActive==true)return
        operation=launch{
            doctorStart.isEnabled=false
            doctorStart.text="诊断中…"
            policy.isEnabled=false
            target.isEnabled=false
            output.removeAllViews()
            try{
                val key=group
                val destination=host
                val r=JSONObject(withClash{audit("read",selected.joinToString(","))})
                val problem=prerequisite(r)
                if(!clashRunning || key.isEmpty()){
                    result("服务未运行","检查是否已选中配置，并返回首页启动 Clash。",true)
                    return@launch
                }
                val g=withClash{queryProxyGroup(key,ProxySort.Default)}
                val node=g.now.ifBlank{key}
                val mode=when(withClash{queryTunnelState().mode.name}){
                    "Rule" -> "规则模式"
                    "Direct" -> "直连模式"
                    "Global" -> "全局模式"
                    else -> "脚本模式"
                }
                result(if(problem==null)"VPN 运行中 · $mode" else "应用检查条件不满足",
                    listOfNotNull(problem,"探测路径  $key → $node").joinToString("\n"),problem!=null)
                val report=JSONObject(withClash{diagnose(key,destination)})
                if(report.has("error")){
                    result("策略不可用","配置可能已更新，请重新选择策略组。",true)
                    loadGroups()
                    return@launch
                }
                val dns=report.optBoolean("dns")
                val ref=report.getJSONObject("reference")
                val site=report.getJSONObject("target")
                val reference=ref.optInt("status")
                val code=site.optInt("status")
                val reachable=code in 100..599
                val info=JSONObject(withClash{audit("read",selected.joinToString(","))}).getJSONObject("apps")
                val blocked=selected.filter{(info.optJSONObject(it)?.optJSONObject("stats")?.optInt("blocked")?:0)>0}
                val advice=when{
                    node=="REJECT" || node=="REJECT-DROP" -> "当前选择了拦截节点，请换用可用节点后重试。"
                    !dns && !reachable -> "目标 DNS 异常。先检查 DNS 配置，再用另一策略组复测。"
                    !reachable && reference==204 -> "基准站正常，目标 HTTPS 未建立。检查目标域名、TLS 或更换节点复测。"
                    !reachable -> "所选路径未通过基准和目标测试。检查网络及节点，用其他策略组交叉验证。"
                    code==429 -> "目标站限流，请稍后重试。"
                    code==401 || code==403 -> "目标站已响应但拒绝匿名访问。检查服务访问要求，无法据此判断账号状态。"
                    code>=500 -> "目标站或上游网关返回服务器错误，请稍后重试。"
                    code>=400 -> "已连接目标站，但请求返回错误。检查目标服务状态。"
                    !dns -> "本地解析异常，但网站可达。部分代理使用远端 DNS，请核对本地 DNS。"
                    reference!=204 -> "目标站已响应，但基准站未返回 204。请检查基准站可达性。"
                    blocked.isNotEmpty() -> "探测路径可用，但最近记录中 "+blocked.joinToString("、"){appName(it)}+" 存在规则拦截。请核对下方的命中规则。"
                    else -> "探测路径可用。若应用仍有异常，检查下方规则记录，确认应用实际走的路径。"
                }
                result("诊断建议",advice,code !in 200..399 || !dns || reference!=204 || blocked.isNotEmpty())
                fun describe(data:JSONObject)=if(data.optInt("status")==0)"未获得 HTTPS 响应" else
                    "HTTP ${data.optInt("status")} · ${data.optLong("ms")} ms"
                result("DNS · "+if(dns)"解析成功" else "解析异常","内核解析 $destination，代理端可能另行解析。",!dns)
                result("节点基准 · "+describe(ref),"www.gstatic.com/generate_204",reference!=204)
                result("目标服务 · "+describe(site),destination,code !in 200..399)
                if(selected.isEmpty()) result("分流规则 · 暂无样本","在应用连接检查中选择应用，发起新请求后再诊断。")
                for(id in selected){
                    val item=info.getJSONObject(id)
                    val stats=item.optJSONObject("stats")
                    val rows=stats?.optJSONArray("routes")
                    val evidence=(0 until (rows?.length()?:0)).map{rows!!.getJSONObject(it)}
                    val rules=evidence.asReversed().mapNotNull{it.optString("rule").takeIf{v->v.isNotBlank()}}.distinct().take(3)
                    val explanation=issue(item)?:prerequisite(r)?:when{
                        stats==null || evidence.isEmpty()->"未捕获新连接，请先进行应用连接检查。"
                        stats.optInt("blocked")>0->"存在拦截，检查规则顺序及 REJECT。"
                        stats.optInt("direct")>0->"发现直连。若期望走代理，请核对应用规则及兜底策略。"
                        stats.optInt("failed")>0->"有连接失败，尝试切换节点后重新检查。"
                        stats.optInt("proxy")>0->"观察到代理连接，请核对是否为预期策略。"
                        else->"暂时无法判定应用路径。"
                    }
                    val stamp=evidence.lastOrNull()?.let{ SimpleDateFormat("MM-dd HH:mm:ss",Locale.getDefault()).format(Date(it.optLong("at"))) }
                    result("规则 · "+appName(id),listOfNotNull(stamp?.let{"最近记录 $it"},explanation,
                        rules.joinToString("\n").takeIf{it.isNotEmpty()}).joinToString("\n"),issue(item)!=null || (stats?.optInt("blocked")?:0)>0)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){result("诊断未完成","请检查服务状态或重新载入配置。",true)}
            finally{
                doctorStart.isEnabled=true
                doctorStart.text="重新诊断"
                target.isEnabled=true
                policy.isEnabled=true
            }
        }
    }
}

