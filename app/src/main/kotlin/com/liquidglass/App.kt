package com.liquidglass

import android.app.Application
import android.content.SharedPreferences
import com.liquidglass.config.ConfigStore
import com.liquidglass.diag.Lg
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/**
 * 模块自身 App 进程（只服务于设置页 / 诊断信息）。
 *
 * 注意：被 hook 的宿主进程不会构造这个类，宿主侧的一切都由 [com.liquidglass.entry.LiquidGlassModule] 完成。
 * 这里只做两件事：
 * 1. 注册 libxposed service 监听，拿到框架服务后再读 Remote Preferences（读取只发生在设置页）；
 * 2. 服务断开时明确记录，UI 据此显示“框架未连接”，而不是显示一份过期的假状态。
 */
class App : Application(), XposedServiceHelper.OnServiceListener {

    companion object {
        private const val TAG_PREFIX = "[app]"

        @Volatile
        var service: XposedService? = null
            private set

        @Volatile
        var serviceAlive: Boolean = false
            private set

        private val listeners =
            java.util.concurrent.CopyOnWriteArraySet<(XposedService?) -> Unit>()

        fun addServiceListener(listener: (XposedService?) -> Unit) {
            listeners.add(listener)
            if (serviceAlive) listener(service)
        }

        fun removeServiceListener(listener: (XposedService?) -> Unit) {
            listeners.remove(listener)
        }

        /** 框架服务可用时返回 Remote Preferences，否则 null。 */
        fun remotePrefs(group: String): SharedPreferences? = try {
            service?.getRemotePreferences(group)
        } catch (t: Throwable) {
            Lg.w("$TAG_PREFIX getRemotePreferences($group) failed", t)
            null
        }
    }

    override fun onCreate() {
        super.onCreate()
        Lg.i("$TAG_PREFIX onCreate (settings process)")
        try {
            XposedServiceHelper.registerListener(this)
        } catch (t: Throwable) {
            Lg.w("$TAG_PREFIX registerListener failed", t)
        }
    }

    override fun onServiceBind(service: XposedService) {
        Lg.i(
            "$TAG_PREFIX framework service bound: " +
                "${runCatching { service.frameworkName }.getOrNull()} v" +
                "${runCatching { service.frameworkVersion }.getOrNull()} api=" +
                "${runCatching { service.apiVersion }.getOrNull()}"
        )
        App.service = service
        serviceAlive = true
        remotePrefs(ConfigStore.PREFS_GROUP)?.let { ConfigStore.bind(it) }
            ?: Lg.w("$TAG_PREFIX remote preferences unavailable")
        listeners.forEach { it(service) }
    }

    override fun onServiceDied(service: XposedService) {
        Lg.w("$TAG_PREFIX framework service died")
        App.service = null
        serviceAlive = false
        ConfigStore.unbind()
        listeners.forEach { it(null) }
    }
}