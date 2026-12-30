package com.github.kr328.clash.design

import android.content.Context
import android.view.View
import androidx.appcompat.app.AlertDialog
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.core.util.trafficDownload
import com.github.kr328.clash.core.util.trafficUpload
import com.github.kr328.clash.design.databinding.DesignAboutBinding
import com.github.kr328.clash.design.databinding.DesignMainBinding
import com.github.kr328.clash.design.util.layoutInflater
import android.widget.PopupMenu
import com.github.kr328.clash.design.util.root
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainDesign(context: Context) : Design<MainDesign.Request>(context) {
    enum class Request {
        ToggleStatus,
        OpenProxy,
        OpenProfiles,
        OpenProviders,
        OpenClaudeAudit,
        OpenDoctor,
        OpenLogs,
        OpenSettings,
        OpenHelp,
        OpenAbout,
    }

    private val binding = DesignMainBinding
        .inflate(context.layoutInflater, context.root, false)

    override val root: View
        get() = binding.root

    val home get() = binding.home
    private var running = false
    private var providers = false

    suspend fun setProfileName(name: String?) {
        withContext(Dispatchers.Main) {
            home.profile.text = (name ?: context.getString(R.string.not_selected)) + "  ›"
        }
    }

    suspend fun setClashRunning(running: Boolean) {
        withContext(Dispatchers.Main) {
            this@MainDesign.running = running
            home.setConnected(running)
            if(!running) home.graph.clear()
        }
    }

    suspend fun pauseGraph() = withContext(Dispatchers.Main) { home.graph.clear() }

    suspend fun setForwarded(value: Long, now: Long) {
        withContext(Dispatchers.Main) {
            val down = "累计下载 " + value.trafficDownload()
            val up = "累计上传 " + value.trafficUpload()
            if (home.downloaded.text != down) home.downloaded.text = down
            if (home.uploaded.text != up) home.uploaded.text = up
            home.graph.add(now)
        }
    }

    suspend fun setMode(mode: TunnelState.Mode) {
        withContext(Dispatchers.Main) {
            home.mode.text = when (mode) {
                TunnelState.Mode.Direct -> context.getString(R.string.direct_mode)
                TunnelState.Mode.Global -> context.getString(R.string.global_mode)
                TunnelState.Mode.Rule -> context.getString(R.string.rule_mode)
                else -> context.getString(R.string.rule_mode)
            }
        }
    }

    suspend fun setHasProviders(has: Boolean) {
        withContext(Dispatchers.Main) {
            providers = has
        }
    }

    suspend fun showAbout(versionName: String) {
        withContext(Dispatchers.Main) {
            val binding = DesignAboutBinding.inflate(context.layoutInflater).apply {
                this.versionName = versionName
            }

            AlertDialog.Builder(context)
                .setView(binding.root)
                .show()
        }
    }

    init {
        binding.self = this

        home.power.setOnClickListener { request(Request.ToggleStatus) }
        home.status.setOnClickListener { request(Request.ToggleStatus) }
        home.profile.setOnClickListener { request(Request.OpenProfiles) }
        home.doctor.setOnClickListener { request(Request.OpenDoctor) }
        home.audit.setOnClickListener { request(Request.OpenClaudeAudit) }
        home.menu.setOnClickListener { anchor ->
            val popup = PopupMenu(context, anchor)
            fun item(label: Int, action: Request) {
                popup.menu.add(label).setOnMenuItemClickListener { request(action); true }
            }
            if (running) item(R.string.proxy, Request.OpenProxy)
            if (running && providers) item(R.string.providers, Request.OpenProviders)
            item(R.string.settings, Request.OpenSettings)
            item(R.string.logs, Request.OpenLogs)
            item(R.string.help, Request.OpenHelp)
            item(R.string.about, Request.OpenAbout)
            popup.show()
        }
    }

    fun request(request: Request) {
        requests.trySend(request)
    }
}
