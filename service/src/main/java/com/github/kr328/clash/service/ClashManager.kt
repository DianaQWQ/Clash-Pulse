package com.github.kr328.clash.service

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.*
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.model.AccessControlMode
import com.github.kr328.clash.service.remote.IClashManager
import com.github.kr328.clash.service.remote.ILogObserver
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.sendOverrideChanged
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ReceiveChannel
import org.json.JSONObject

class ClashManager(private val context: Context) : IClashManager,
    CoroutineScope by CoroutineScope(Dispatchers.IO) {
    private companion object {
        const val CLAUDE_PACKAGE = "com.anthropic.claude"
    }

    private val store = ServiceStore(context)
    private var logReceiver: ReceiveChannel<LogMessage>? = null

    override fun readClaudeAudit(start: Boolean): String {
        val vpn = TunService.auditVpn
        val uid = try {
            context.packageManager.getApplicationInfo(CLAUDE_PACKAGE, 0).uid
        } catch (_: PackageManager.NameNotFoundException) {
            -1
        }
        val included = when (store.accessControlMode) {
            AccessControlMode.AcceptAll -> true
            AccessControlMode.AcceptSelected -> CLAUDE_PACKAGE in store.accessControlPackages
            AccessControlMode.DenySelected -> CLAUDE_PACKAGE !in store.accessControlPackages
        }
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val systemProxy = store.systemProxy
        val startUid = if (start && vpn != null && included && supported && !systemProxy) uid else -1
        return JSONObject(Clash.readClaudeAudit(startUid)).apply {
            put("checkStarted", startUid >= 0)
            put("vpn", vpn != null)
            put("installed", uid >= 0)
            put("included", included)
            put("supported", supported)
            put("systemProxy", systemProxy)
            put("allowBypass", store.allowBypass)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && vpn != null) {
                put("alwaysOn", vpn.isAlwaysOn)
                put("lockdown", vpn.isLockdownEnabled)
            }
        }.toString()
    }

    override fun queryTunnelState(): TunnelState {
        return Clash.queryTunnelState()
    }

    override suspend fun probe(group: String, exitIp: Boolean): String = withContext(Dispatchers.IO) { Clash.probe(group, exitIp) }

    override fun queryTrafficNow(): Long = Clash.queryTrafficNow()

    override fun queryTrafficTotal(): Long {
        return Clash.queryTrafficTotal()
    }

    override fun queryProxyGroupNames(excludeNotSelectable: Boolean): List<String> {
        return Clash.queryGroupNames(excludeNotSelectable)
    }

    override fun queryProxyGroup(name: String, proxySort: ProxySort): ProxyGroup {
        return Clash.queryGroup(name, proxySort)
    }

    override fun queryConfiguration(): UiConfiguration {
        return Clash.queryConfiguration()
    }

    override fun queryProviders(): ProviderList {
        return ProviderList(Clash.queryProviders())
    }

    override fun queryOverride(slot: Clash.OverrideSlot): ConfigurationOverride {
        return Clash.queryOverride(slot)
    }

    @Synchronized
    override fun patchSelector(group: String, name: String): Boolean {
        return Clash.patchSelector(group, name).also {
            val current = store.activeProfile ?: return@also

            if (it) {
                SelectionDao().setSelected(Selection(current, group, name))

            }
        }
    }

    override fun patchOverride(slot: Clash.OverrideSlot, configuration: ConfigurationOverride) {
        Clash.patchOverride(slot, configuration)

        context.sendOverrideChanged()
    }

    override fun clearOverride(slot: Clash.OverrideSlot) {
        Clash.clearOverride(slot)
    }

    override suspend fun healthCheck(group: String) {
        return Clash.healthCheck(group).await()
    }

    override suspend fun updateProvider(type: Provider.Type, name: String) {
        return Clash.updateProvider(type, name).await()
    }

    override fun setLogObserver(observer: ILogObserver?) {
        synchronized(this) {
            logReceiver?.apply {
                cancel()

                Clash.forceGc()
            }

            if (observer != null) {
                logReceiver = Clash.subscribeLogcat().also { c ->
                    launch {
                        try {
                            while (isActive) {
                                observer.newItem(c.receive())
                            }
                        } catch (e: CancellationException) {
                            // intended behavior
                            // ignore
                        } catch (e: Exception) {
                            Log.w("UI crashed", e)
                        } finally {
                            withContext(NonCancellable) {
                                c.cancel()

                                Clash.forceGc()
                            }
                        }
                    }
                }
            }
        }
    }
}
