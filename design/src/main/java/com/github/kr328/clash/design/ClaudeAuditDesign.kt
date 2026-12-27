package com.github.kr328.clash.design

import android.content.Context
import android.view.View
import com.github.kr328.clash.design.databinding.DesignClaudeAuditBinding
import com.github.kr328.clash.design.util.applyFrom
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.root
import org.json.JSONObject

class ClaudeAuditDesign(context: Context) : Design<ClaudeAuditDesign.Request>(context) {
    enum class Request { Start, VpnSettings }

    private val binding = DesignClaudeAuditBinding.inflate(context.layoutInflater, context.root, false)
    private var lastReport: String? = null

    override val root: View
        get() = binding.root

    init {
        binding.surface = surface
        binding.activityBar.applyFrom(context)
        binding.startCheck.setOnClickListener { requests.trySend(Request.Start) }
        binding.vpnSettings.setOnClickListener { requests.trySend(Request.VpnSettings) }
    }

    fun render(report: JSONObject) {
        val snapshot = report.toString()
        if (snapshot == lastReport) return
        lastReport = snapshot

        val vpn = report.optBoolean("vpn")
        val installed = report.optBoolean("installed")
        val supported = report.optBoolean("supported")
        val included = report.optBoolean("included")
        val systemProxy = report.optBoolean("systemProxy")
        val seconds = report.optInt("seconds")
        val started = report.optBoolean("started")
        binding.startCheck.isEnabled = installed && supported && included && vpn && !systemProxy
        binding.auditStatus.text = context.getString(when {
            !installed -> R.string.claude_audit_uninstalled
            !supported -> R.string.claude_audit_android_version
            !vpn -> R.string.claude_audit_no_vpn
            !included -> R.string.claude_audit_excluded
            systemProxy -> R.string.claude_audit_system_proxy
            seconds > 0 -> R.string.claude_audit_running
            started -> R.string.claude_audit_finished
            else -> R.string.claude_audit_ready
        }, seconds)

        binding.auditProtection.setText(when {
            !vpn || !supported -> R.string.claude_audit_lockdown_unknown
            report.optBoolean("alwaysOn") && report.optBoolean("lockdown") ->
                R.string.claude_audit_lockdown_on
            report.optBoolean("allowBypass") -> R.string.claude_audit_bypass_on
            else -> R.string.claude_audit_lockdown_off
        })

        binding.auditSummary.visibility = if (started) View.VISIBLE else View.GONE
        val proxied = report.optInt("proxy")
        val direct = report.optInt("direct")
        val blocked = report.optInt("blocked")
        val failed = report.optInt("failed")
        val unknown = report.optInt("unknown")
        val summary = context.getString(when {
            direct > 0 -> R.string.claude_audit_detected_direct
            proxied > 0 -> R.string.claude_audit_detected_proxy
            blocked + failed + unknown > 0 -> R.string.claude_audit_unresolved
            seconds > 0 -> R.string.claude_audit_waiting
            else -> R.string.claude_audit_no_traffic
        })
        if (binding.auditSummary.text.toString() != summary) binding.auditSummary.text = summary
        binding.auditCounts.visibility = binding.auditSummary.visibility
        binding.auditCounts.text = context.getString(
            R.string.claude_audit_counts, proxied, direct, blocked, failed, unknown,
        )

        val routes = report.optJSONArray("routes")
        val routeCount = routes?.length() ?: 0
        binding.auditRoutes.visibility = if (routeCount > 0) View.VISIBLE else View.GONE
        binding.auditRoutes.text = (routeCount - 1 downTo 0).mapNotNull { index ->
            routes?.optJSONObject(index)?.let(::describe)
        }.joinToString("\n\n")
    }

    fun renderUnavailable() {
        render(JSONObject())
        lastReport = null
        binding.auditStatus.setText(R.string.claude_audit_unavailable)
    }

    private fun describe(route: JSONObject): String {
        val network = route.optString("network").uppercase()
        val target = route.optString("target")
        val label = context.getString(when (route.optString("kind")) {
            "direct" -> R.string.claude_audit_direct
            "proxy" -> R.string.claude_audit_proxy
            "blocked" -> R.string.claude_audit_blocked
            "failed" -> R.string.claude_audit_failed
            else -> R.string.claude_audit_unknown
        })
        return listOf(label, "$network $target", route.optString("chain"), route.optString("endpoint"))
            .filter(String::isNotEmpty)
            .joinToString(" · ")
    }
}
