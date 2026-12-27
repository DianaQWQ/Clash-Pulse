package com.github.kr328.clash

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.common.util.ticker
import com.github.kr328.clash.design.ClaudeAuditDesign
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.ui.ToastDuration
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.selects.select
import org.json.JSONObject

class ClaudeAuditActivity : BaseActivity<ClaudeAuditDesign>() {
    override suspend fun main() {
        val design = ClaudeAuditDesign(this)
        setContentDesign(design)
        val ticker = ticker(2_000)
        while (isActive) {
            select<Unit> {
                events.onReceive { event ->
                    when (event) {
                        Event.ActivityStart, Event.ClashStart, Event.ClashStop,
                        Event.ServiceRecreated, Event.ProfileLoaded -> refresh(design)
                        else -> Unit
                    }
                }
                design.requests.onReceive { request ->
                    when (request) {
                        ClaudeAuditDesign.Request.Start -> {
                            val launchClaude = packageManager.getLaunchIntentForPackage("com.anthropic.claude")
                            if (launchClaude == null) {
                                design.showToast(R.string.claude_audit_uninstalled, ToastDuration.Short)
                            } else {
                                val report = refresh(design, start = true)
                                if (report?.optBoolean("checkStarted") == true) open(launchClaude, design)
                            }
                        }
                        ClaudeAuditDesign.Request.VpnSettings ->
                            open(Intent(Settings.ACTION_VPN_SETTINGS), design)
                    }
                }
                if (activityStarted) ticker.onReceive { refresh(design) }
            }
        }
    }

    private suspend fun refresh(design: ClaudeAuditDesign, start: Boolean = false): JSONObject? {
        return try {
            JSONObject(withClash { readClaudeAudit(start) }).also { design.render(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("Could not read Claude route check", error)
            design.renderUnavailable()
            null
        }
    }

    private suspend fun open(intent: Intent, design: ClaudeAuditDesign) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            design.showToast(R.string.claude_audit_cannot_open, ToastDuration.Short)
        }
    }
}
