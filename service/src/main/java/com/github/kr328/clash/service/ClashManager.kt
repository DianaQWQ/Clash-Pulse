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
    private val store = ServiceStore(context)
    private var logReceiver: ReceiveChannel<LogMessage>? = null

    override suspend fun diagnose(group: String, host: String) = withContext(Dispatchers.IO) {
        Clash.diagnose(group,host)
    }

    @Synchronized
    override fun audit(action: String, packages: String): String {
        val vpn=TunService.auditVpn
        val supported=Build.VERSION.SDK_INT>=29
        val allowed=supported && vpn!=null && !store.systemProxy
        val items=JSONObject()
        val ids=mutableSetOf<Int>()
        val targets=packages.split(',').filter { it.isNotBlank() }.distinct().take(8)
        for(pkg in targets){
            val uid=try { context.packageManager.getApplicationInfo(pkg,0).uid }
                catch (_:PackageManager.NameNotFoundException){ -1 }
            val included=when(store.accessControlMode){
                AccessControlMode.AcceptAll -> true
                AccessControlMode.AcceptSelected -> pkg in store.accessControlPackages
                AccessControlMode.DenySelected -> pkg !in store.accessControlPackages
            }
            val shared=uid>=0 && (context.packageManager.getPackagesForUid(uid)?.size ?: 0)>1
            if(uid>=0 && included && !shared && allowed) ids.add(uid)
            items.put(pkg,JSONObject().put("uid",uid).put("shared",shared).put("included",included))
        }
        val command=when{
            action=="clear" -> "clear"
            action=="stop" || !allowed -> "stop"
            action=="start" && ids.isNotEmpty() -> "start"
            else -> "read"
        }
        val results=JSONObject(Clash.audit(command,org.json.JSONArray(ids).toString()))
        for(pkg in targets){
            val item=items.getJSONObject(pkg)
            item.put("stats",results.optJSONObject(item.getInt("uid").toString()))
        }
        return JSONObject().apply {
            put("apps",items)
            put("started",command=="start")
            put("vpn",vpn!=null)
            put("supported",supported)
            put("systemProxy",store.systemProxy)
            put("allowBypass",store.allowBypass)
            if(Build.VERSION.SDK_INT>=29 && vpn!=null) put("lockdown",vpn.isLockdownEnabled)
        }.toString()
    }

    override fun queryTunnelState(): TunnelState {
        return Clash.queryTunnelState()
    }

    override suspend fun probe(group: String, target: Int): String = withContext(Dispatchers.IO) { Clash.probe(group, target) }

    override fun queryStartedAt(): Long = StatusProvider.startedAt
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
