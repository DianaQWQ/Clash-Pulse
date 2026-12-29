package com.github.kr328.clash.design

import android.content.Context
import android.view.View
import androidx.appcompat.app.AlertDialog
import com.github.kr328.clash.design.databinding.DesignAboutBinding
import com.github.kr328.clash.design.databinding.DesignMainBinding
import com.github.kr328.clash.design.util.layoutInflater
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

    suspend fun setProfileName(name: String?) {
        withContext(Dispatchers.Main) {
            home.profile.text = (name ?: context.getString(R.string.not_selected)) + "  ›"
        }
    }

    suspend fun setClashRunning(running: Boolean) {
        withContext(Dispatchers.Main) {
            home.status.text = if(running) "已连接" else "未连接"
            home.power.alpha = if(running) 1f else .64f
            if(!running) home.total.text="本次连接累计  —"
            if(!running) home.graph.clear()
        }
    }

    suspend fun pauseGraph() = withContext(Dispatchers.Main) { home.graph.clear() }

    suspend fun setTraffic(now: Long) = withContext(Dispatchers.Main) { home.graph.add(now) }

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

        home.profile.setOnClickListener { request(Request.OpenProfiles) }
        home.status.setOnClickListener { request(Request.ToggleStatus) }
        home.power.setOnClickListener { request(Request.ToggleStatus) }
        home.audit.setOnClickListener { request(Request.OpenClaudeAudit) }
    }

    fun request(request: Request) {
        requests.trySend(request)
    }
}
