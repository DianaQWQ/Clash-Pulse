package com.github.kr328.clash

import android.os.SystemClock
import androidx.appcompat.app.AlertDialog
import com.github.kr328.clash.core.bridge.Bridge
import com.github.kr328.clash.design.PulseHome
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

internal class HomeChecks(private val host: MainActivity, private val ui: PulseHome,
    private val interval: (Int) -> Long,
    private val onChanged: () -> Unit,
    private val onSample: (Int, String) -> Unit
) {
    private val prefs = host.getSharedPreferences("pulse", 0)
    private val cadence = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    fun reschedule() { cadence.trySend(Unit) }

    private var session: Job? = null
    private var batch: Job? = null
    private var lookup: Job? = null
    private var route = ""
    private var expected = ""
    private fun visible() = host.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    private val siteData = arrayOfNulls<JSONObject>(8)
    private val permits = kotlinx.coroutines.sync.Semaphore(4)

    private val connectivity = host.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
        as android.net.ConnectivityManager

    private suspend fun networkLabel(): String = withContext(Dispatchers.IO) {
        if (android.os.Build.VERSION.SDK_INT < 23) return@withContext "未知网络"
        try {
            val net = connectivity.activeNetwork ?: return@withContext "离线"
            val caps = connectivity.getNetworkCapabilities(net) ?: return@withContext "未知网络"
            val wifi = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            val cell = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
            when {
                wifi && cell -> "多网络"
                wifi -> "Wi-Fi"
                cell -> "移动网络"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "其他网络"
            }
        } catch (_: SecurityException) { "未知网络" }
    }

    private val enabled get() = prefs.getBoolean("autoExit", false)

    init {
        ui.core.text = "内核   " + Bridge.nativeCoreVersion().replace("_", "-")
        ui.results.forEachIndexed { i, view ->
            view.setOnClickListener {
                val data = siteData[i] ?: return@setOnClickListener
                val details = buildList {
                    if (data.has("status")) {
                        val code = data.getInt("status")
                        add("HTTP $code · " + PulsePolicy.status(code))
                    } else add(timing(data))
                    if (data.has("dialMs")) add("策略连接 " + data.getLong("dialMs") + " ms")
                    if (data.has("tlsMs")) add("TLS 握手 " + data.getLong("tlsMs") + " ms")
                    if (data.optInt("ms", -1) >= 0) add("收到响应头 " + data.getInt("ms") + " ms")
                    add("HEAD 请求未跟随重定向。策略连接可能包含远端解析，无法单独测量 DNS。")
                }
                AlertDialog.Builder(host).setTitle(ui.sites[i]).setMessage(details.joinToString("\n"))
                    .setPositiveButton(android.R.string.ok, null).show()
            }
        }
        ui.test.setOnClickListener { ui.showTests(); testAll() }
        ui.ipTitle.setOnClickListener { configure() }
        ui.exit.setOnClickListener { if (enabled) detect() else configure() }
    }

    fun stop() {
        session?.cancel()
        batch?.cancel()
        lookup?.cancel()
        route = ""
    }

    fun start(key: String, node: String) {
        stop()
        expected = node
        route = key
        val on = key.isNotEmpty()
        ui.path.text = if (on) "经 $key · HTTPS 测试" else "连接后可测试"
        ui.test.isEnabled = on
        ui.test.alpha = if (on) 1f else .56f
        ui.test.text = "全部测试"
        ui.report.text = "8 个网站 · 尚未测试"
        siteData.fill(null)
        ui.results.forEach { it.text = "—"; it.isEnabled = false }
        ui.metrics.forEach { it.text = "—" }
        detect()
        if (!on) return
        session = host.launch {
            var failures = 0
            while (isActive && visible()) {
                val start = SystemClock.elapsedRealtime()
                val before = networkLabel()
                val sample = request(key, 0)
                val after = networkLabel()
                ensureActive()
                val ms = sample.optInt("ms", -1)
                failures = if (ms < 0) (failures + 1).coerceAtMost(5) else 0
                if (before == after && visible()) onSample(ms, after)
                // Recompute the remaining delay on a dialog or frequency change.
                // A settings change never launches a second probe.
                val finished = SystemClock.elapsedRealtime()
                while (isActive) {
                    val next = maxOf(start + interval(failures), finished + 500L)
                    val remaining = next - SystemClock.elapsedRealtime()
                    if (remaining <= 0 || withTimeoutOrNull(remaining) { cadence.receive() } == null) break
                }
            }
        }
    }

    private suspend fun request(key: String, target: Int): JSONObject {
        if (!visible()) throw CancellationException("Home stopped")
        val data = try {
            withClash { JSONObject(probe(key, target)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            JSONObject()
        }
        currentCoroutineContext().ensureActive()
        if (!visible()) throw CancellationException("Home stopped")
        if (!PulsePolicy.accepts(expected, data.optString("node"), data.optBoolean("changed"))) {
            stop()
            onChanged()
            throw CancellationException("Route changed")
        }
        return data
    }

    private fun timing(data: JSONObject): String = when {
        data.optInt("ms", -1) < 0 -> when (data.optString("error")) {
            "group" -> "策略不存在"
            "dns" -> "DNS"
            "dial" -> "连接"
            "tls" -> "TLS"
            "http" -> "响应"
            else -> "请求"
        } + if (data.optBoolean("timeout")) "超时" else "失败"
        data.optInt("status") >= 300 -> PulsePolicy.status(data.optInt("status"))
        else -> data.optInt("ms").toString() + " ms"
    }

    private fun testAll() {
        val key = route
        if (key.isEmpty() || batch?.isActive == true) return
        ui.test.isEnabled = false
        ui.test.text = "测试中…"
        ui.report.text = "正在测试 8 个网站…"
        siteData.fill(null)
        ui.results.forEach { it.text = "…"; it.isEnabled = false }
        batch = host.launch {
            var responses = 0
            var normal = 0
            coroutineScope {
                ui.results.forEachIndexed { i, view ->
                    launch {
                        val data = permits.withPermit { request(key, i + 2) }
                        ensureActive()
                        siteData[i] = data
                        view.isEnabled = true
                        ui.updateText(view, timing(data), 100L)
                        if (data.has("status")) responses++
                        if (data.optInt("status") in 200..299) normal++
                    }
                }
            }
            ensureActive()
            ui.report.text = "8 个网站 · $responses 个响应 · $normal 个 HTTP 2xx · 点结果看详情"
            ui.test.isEnabled = true
            ui.test.text = "重新测试"
        }
    }

    private fun configure() {
        val next = !enabled
        AlertDialog.Builder(host)
            .setTitle(if (next) "开启自动出口检测？" else "关闭自动出口检测？")
            .setMessage("连接、返回首页或切换节点和模式后，经所示策略向 ipwho.is 查询公网 IP、地区和运营商。对方会看到该出口 IP。")
            .setNegativeButton("取消", null)
            .setPositiveButton(if (next) "开启" else "关闭") { _, _ ->
                prefs.edit().putBoolean("autoExit", next).apply()
                detect()
            }.show()
    }

    private fun detect() {
        lookup?.cancel()
        val key = route
        ui.ipTitle.text = if (enabled) "自动检测" else "开启自动检测 ›"
        ui.exit.text = when {
            !enabled -> "点此设置出口 IP 检测"
            key.isEmpty() -> "连接后自动检测"
            else -> "正在检测出口…"
        }
        if (key.isEmpty() || !enabled) return
        lookup = host.launch {
            val data = request(key, 1)
            ensureActive()
            ui.exit.text = if (!data.has("ip")) "查询失败 · 点此重试" else
                listOf("ip", "country", "region", "isp").map { data.optString(it) }
                    .filter { it.isNotBlank() }.distinct().joinToString(" · ")
        }
    }
}
