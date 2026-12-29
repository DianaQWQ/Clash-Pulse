package com.github.kr328.clash

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import javax.net.ssl.HttpsURLConnection

@Suppress("DEPRECATION")
internal class PulseUpdates(private val host: BaseActivity<*>) {
    private val prefs=host.getSharedPreferences("updates",0)
    private val repo="https://github.com/DianaQWQ/Clash-Pulse/releases"
    private val pm=host.packageManager
    private val local=pm.getPackageInfo(host.packageName,PackageManager.GET_SIGNATURES)
    private val signer=local.signatures!!.single()
    private var job:Job?=null
    private fun visible()=host.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    private fun toast(s:String)=Toast.makeText(host,s,Toast.LENGTH_LONG).show()
    fun settings() {
        val auto=CheckBox(host).apply {
            text="启动时自动检查 · 成功后间隔一天，失败后重试"
            isChecked=prefs.getBoolean("auto",true)
            setOnCheckedChangeListener { _,on -> prefs.edit().putBoolean("auto",on).apply() }
        }
        AlertDialog.Builder(host).setTitle("Clash Pulse  "+local.versionName)
            .setMessage("稳定版 · GitHub Releases\n下载前询问，安装需系统确认。更新期间 VPN 可能断开。")
            .setView(auto).setPositiveButton("检查更新"){_,_->check(true)}
            .setNeutralButton("历史版本"){_,_->runCatching{host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(repo)))}.onFailure{toast("未找到浏览器")}}
            .setNegativeButton("关闭",null).show()
    }

    private fun connection(url:String):HttpsURLConnection {
        val c=URL(url).openConnection() as HttpsURLConnection
        c.connectTimeout=12000
        c.readTimeout=25000
        c.setRequestProperty("User-Agent","ClashPulse/"+local.versionName)
        c.setRequestProperty("Accept-Encoding","identity")
        return c
    }
    private fun manifest():JSONObject {
        val c=connection("$repo/latest/download/pulse.json")
        try {
            check(c.responseCode==200)
            val data=ByteArray(65536)
            var size=0
            c.inputStream.use { input ->
                while(size<data.size){
                    val n=input.read(data,size,data.size-size)
                    if(n<0) break
                    size+=n
                }
            }
            require(size<data.size)
            val json=JSONObject(String(data,0,size,Charsets.UTF_8))
            val body=Base64.decode(json.getString("payload"),Base64.DEFAULT)
            val cert=CertificateFactory.getInstance("X.509").generateCertificate(signer.toByteArray().inputStream())
            val verifier=Signature.getInstance("SHA256withRSA")
            verifier.initVerify(cert)
            verifier.update(body)
            require(verifier.verify(Base64.decode(json.getString("signature"),Base64.DEFAULT)))
            return JSONObject(String(body,Charsets.UTF_8)).also{
                require(it.getString("package")==host.packageName)
                require(it.getString("version").matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")))
            }
        }finally{ c.disconnect() }
    }

    fun check(manual:Boolean){
        if(job?.isActive==true) return
        val now=System.currentTimeMillis()
        if (!manual && (!prefs.getBoolean("auto", true) || !PulsePolicy.updateDue(
                now, prefs.getLong("lastSuccess", 0), prefs.getLong("lastAttempt", 0),
                prefs.getInt("failures", 0)))) return
        prefs.edit().putLong("lastAttempt", now).apply()
        fun success() {
            prefs.edit().putLong("lastSuccess", System.currentTimeMillis()).putInt("failures", 0).apply()
        }
        if(manual) toast("正在检查 GitHub Releases…")
        job=host.launch {
            try{
                val m=withContext(Dispatchers.IO){manifest()}
                if(!visible())return@launch
                val code=m.getInt("code")
                if(code<=local.versionCode){
                    success()
                    if(manual)toast("已是最新版本 "+local.versionName)
                    return@launch
                }
                if(!manual && code==prefs.getInt("skip",-1)) { success(); return@launch }
                val files=m.getJSONObject("files")
                val abi=Build.SUPPORTED_ABIS.firstOrNull { files.has(it) } ?: "universal"
                val file=files.getJSONObject(abi)
                val version=m.getString("version")
                val mb="%.1f".format(file.getLong("size")/1048576.0)
                AlertDialog.Builder(host).setTitle("发现新版  $version")
                    .setMessage(m.getString("notes")+"\n\n$abi · $mb MiB\n安装时 VPN 可能断开，请先保存工作。")
                    .setNegativeButton("稍后",null)
                    .setNeutralButton("跳过此版"){_,_->prefs.edit().putInt("skip",code).apply()}
                    .setPositiveButton("下载更新"){_,_-> download("$repo/download/v$version/Clash-Pulse-$version-$abi.apk",code,file)}
                    .show()
                success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (prefs.getLong("lastAttempt", 0) == now) {
                    prefs.edit().putInt("failures", (prefs.getInt("failures", 0) + 1).coerceAtMost(3)).apply()
                }
                if (manual && visible()) toast("无法获取或验证更新，请检查 GitHub 连接")
            }
        }
    }

    private fun download(url:String,code:Int,info:JSONObject){
        val bar = ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val dialog = AlertDialog.Builder(host)
            .setTitle("下载并验证安装包")
            .setView(bar)
            .setNegativeButton("取消") { _, _ -> job?.cancel() }
            .create()
        dialog.setOnCancelListener { job?.cancel() }
        dialog.show()
        job=host.launch {
            try{
                val apk=withContext(Dispatchers.IO){
                    val dir=File(host.cacheDir,"pulse-updates").apply{mkdirs()}
                    val dest=File.createTempFile("release-", ".apk",dir)
                    val digest=MessageDigest.getInstance("SHA-256")
                    val expected=info.getLong("size")
                    require(expected in 1L..400000000L)
                    try{
                        val c=connection(url)
                        try{
                            check(c.responseCode==200)
                            c.inputStream.use { input ->
                                dest.outputStream().buffered().use { out ->
                                    var count=0L
                                    var percent=0
                                    val bytes=ByteArray(65536)
                                    while(true){
                                        ensureActive()
                                        val n=input.read(bytes)
                                        if(n<0)break
                                        count+=n
                                        require(count<=expected)
                                        out.write(bytes,0,n)
                                        digest.update(bytes,0,n)
                                        val next=(count*100/expected).toInt()
                                        if(next!=percent){percent=next;withContext(Dispatchers.Main){bar.progress=next}}
                                    }
                                    require(count==expected)
                                }
                            }
                        }finally{c.disconnect()}
                        require(digest.digest().joinToString(""){"%02x".format(it)}==info.getString("sha256"))
                        val archive=requireNotNull(pm.getPackageArchiveInfo(dest.path,PackageManager.GET_SIGNATURES))
                        require(archive.packageName==host.packageName && archive.versionCode==code && code>local.versionCode)
                        require(archive.signatures?.singleOrNull()==signer)
                        dir.listFiles()?.filter{it!=dest && it.lastModified()<System.currentTimeMillis()-86400000L}?.forEach{it.delete()}
                        dest
                    }catch(e:Exception){dest.delete();throw e}
                }
                if(visible())install(apk)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(visible())toast("下载、校验或安装失败，未更新")}
            finally{dialog.dismiss()}
        }
    }
    private fun install(file:File){
        if(Build.VERSION.SDK_INT>=26 && !pm.canRequestPackageInstalls()){
            AlertDialog.Builder(host).setTitle("允许安装更新")
                .setMessage("允许 Clash Pulse 安装应用后，返回这里点击继续。")
                .setPositiveButton("前往设置"){_,_->
                    runCatching{
                        host.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+host.packageName)))
                        AlertDialog.Builder(host).setTitle("安装已验证的更新")
                            .setPositiveButton("继续"){_,_-> runCatching{install(file)}.onFailure{toast("无法启动安装器")} }
                            .setNegativeButton("取消",null).show()
                    }.onFailure{toast("请在系统设置中开启安装权限")}
                }.setNegativeButton("取消",null).show()
            return
        }
        val uri=FileProvider.getUriForFile(host,host.packageName+".pulse.updates",file)
        host.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
