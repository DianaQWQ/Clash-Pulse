package com.github.kr328.clash

import android.os.SystemClock
import androidx.appcompat.app.AlertDialog
import com.github.kr328.clash.core.bridge.Bridge
import com.github.kr328.clash.design.GlassHome
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.*
import org.json.JSONObject

internal class HomeChecks(private val host: MainActivity, private val ui: GlassHome) {
    private val prefs = host.getSharedPreferences("pulse", 0)
    private var session: Job? = null
    private var batch: Job? = null
    private var lookup: Job? = null
    private var route = ""
    private val enabled get() = prefs.getBoolean("autoExit", false)

    init {
        ui.core.text = "内核   " + Bridge.nativeCoreVersion().replace("_", "-")
        ui.test.setOnClickListener { testAll() }
        ui.ipTitle.setOnClickListener { configure() }
        ui.exit.setOnClickListener { if (enabled) detect() else configure() }
    }

    fun stop() {
        session?.cancel()
        batch?.cancel()
        lookup?.cancel()
        route = ""
    }

    fun start(key: String) {
        stop()
        route = key
        val on = key.isNotEmpty()
        ui.path.text = if (on) "经 $key · HTTPS 测试" else "连接后可测试"
        ui.test.isEnabled = on
        ui.test.alpha = if (on) 1f else .56f
        ui.test.text = "全部测试"
        ui.report.text = "8 个网站 · 尚未测试"
        ui.results.forEach { it.text = "—" }
        ui.latency.text = if (on) "检测中" else "—"
        detect()
        if (!on) return
        session = host.launch {
            while (isActive) {
                val start = SystemClock.elapsedRealtime()
                val sample = request(key, 0)
                ensureActive()
                ui.latency.text = timing(sample)
                delay((10000L + start - SystemClock.elapsedRealtime()).coerceAtLeast(500L))
            }
        }
    }

    private suspend fun request(key: String, target: Int): JSONObject {
        return try {
            withClash { JSONObject(probe(key, target)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun timing(data: JSONObject): String = when {
        data.optBoolean("timeout") -> "超时"
        data.optInt("ms", -1) < 0 -> "失败"
        data.optInt("status") >= 400 -> "HTTP " + data.optInt("status")
        else -> data.optInt("ms").toString() + " ms"
    }

    private fun testAll() {
        val key = route
        if (key.isEmpty() || batch?.isActive == true) return
        ui.test.isEnabled = false
        ui.test.text = "测试中…"
        ui.report.text = "正在测试 8 个网站…"
        ui.results.forEach { it.text = "…" }
        batch = host.launch {
            var responses = 0
            var normal = 0
            coroutineScope {
                ui.results.forEachIndexed { i, view ->
                    launch {
                        val data = request(key, i + 2)
                        ensureActive()
                        view.text = timing(data)
                        if (data.has("status")) responses++
                        if (data.optInt("status") in 200..399) normal++
                    }
                }
            }
            ensureActive()
            ui.report.text = "8 个网站 · $responses 个响应 · $normal 个 HTTP 2xx/3xx"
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
