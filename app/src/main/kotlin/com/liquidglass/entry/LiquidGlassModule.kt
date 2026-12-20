package com.liquidglass.entry

import android.os.Handler
import android.os.Looper
import android.os.Process
import com.liquidglass.compat.Defer
import com.liquidglass.compat.HostTargets
import com.liquidglass.config.ConfigStore
import com.liquidglass.config.Scene
import com.liquidglass.diag.Lg
import com.liquidglass.launcher.FolderProbe
import com.liquidglass.launcher.FolderBackdrop
import com.liquidglass.material.GlassBinder
import com.liquidglass.systemui.NotificationGlassController
import com.liquidglass.systemui.QsTileProbe
import com.liquidglass.systemui.QsNativeBackdrop
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 模块入口（java_init.list 里登记的类）。
 *
 * M0 的职责非常窄：
 * 1. 只对 `com.android.systemui` / `com.android.launcher` 两个进程做事，其他一律直接返回；
 * 2. 按进程把只读探针装上去（SystemUI 的磁贴类是插件类，需要重试等待）；
 * 3. 绑定 Remote Preferences 并打印配置快照——只读，绝不写入；
 * 4. 任何一步失败都只记日志，不抛异常、不改宿主行为。
 *
 * 这里刻意不引入任何绘制代码：M0 结束时要求“可见行为零变化”。
 */
class LiquidGlassModule : XposedModule() {

    /** 本进程已处理过的 ClassLoader，保证每进程每加载器只装一次。 */
    private val handledLoaders: MutableSet<ClassLoader> =
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())

    @Volatile
    private var processName: String = "?"

    /** 配置订阅在本进程只装一次。 */
    private val configWatched = AtomicBoolean(false)

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        processName = try {
            param.processName ?: "?"
        } catch (_: Throwable) {
            "?"
        }
        val systemServer = try {
            param.isSystemServer
        } catch (_: Throwable) {
            false
        }
        Lg.i("module loaded: process=$processName pid=${Process.myPid()} systemServer=$systemServer")
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        val pkg = try {
            param.packageName
        } catch (t: Throwable) {
            Lg.w("PackageReadyParam.packageName unavailable", t)
            return
        }
        if (pkg != HostTargets.PKG_SYSTEMUI && pkg != HostTargets.PKG_LAUNCHER) return

        // 用宽类型接收：无论宿主 API 是否标注可空，这里都能编译且不会在 add 时炸
        val loader: ClassLoader? = try {
            param.classLoader
        } catch (t: Throwable) {
            Lg.w("[$pkg] PackageReadyParam.classLoader unavailable", t)
            return
        }
        if (loader == null) {
            Lg.w("[$pkg] PackageReadyParam.classLoader is null, skip")
            return
        }

        val first = try {
            param.isFirstPackage
        } catch (_: Throwable) {
            false
        }

        synchronized(handledLoaders) {
            if (!handledLoaders.add(loader)) {
                Lg.d("[$pkg] classloader already handled, skip")
                return
            }
        }

        Lg.i("package ready: $pkg process=$processName first=$first loader=$loader")
        bindConfig()
        watchConfig(pkg)
        dispatch(pkg, loader)
    }

    /**
     * 订阅配置修订：开关关闭时要立刻把已绑定的材质释放回原生。
     *
     * 回调可能在 Remote Preferences 的线程上触发，统一转主线程处理。
     */
    private fun watchConfig(pkg: String) {
        if (pkg != HostTargets.PKG_SYSTEMUI && pkg != HostTargets.PKG_LAUNCHER) return
        if (!configWatched.compareAndSet(false, true)) return
        ConfigStore.addListener { snapshot ->
            Lg.i(
                "[glass] pkg=$pkg revision=${snapshot.revision} " +
                    "qs=${snapshot.isSceneEnabled(Scene.QS_TILE)} " +
                    "notification=${snapshot.isSceneEnabled(Scene.NOTIFICATION)} " +
                    "folder=${snapshot.isSceneEnabled(Scene.FOLDER_ICON)}",
            )
            postToMain {
                try {
                    when (pkg) {
                        HostTargets.PKG_SYSTEMUI -> {
                            GlassBinder.onConfigChanged(Scene.QS_TILE)
                            QsNativeBackdrop.onConfigChanged()
                            NotificationGlassController.onConfigChanged()
                        }
                        HostTargets.PKG_LAUNCHER -> {
                            GlassBinder.onConfigChanged(Scene.FOLDER_ICON)
                            FolderBackdrop.onConfigChanged()
                        }
                    }
                } catch (t: Throwable) {
                    Lg.w("[glass] apply config change failed", t)
                }
            }
        }
    }

    private fun postToMain(block: () -> Unit) {
        try {
            Handler(Looper.getMainLooper()).post {
                try {
                    block()
                } catch (t: Throwable) {
                    Lg.w("main-thread task failed", t)
                }
            }
        } catch (t: Throwable) {
            Lg.w("post to main failed, run inline", t)
            try {
                block()
            } catch (t2: Throwable) {
                Lg.w("inline task failed", t2)
            }
        }
    }

    /** 宿主进程内的配置源：只订阅，不写。 */
    private fun bindConfig() {
        val prefs = try {
            getRemotePreferences(ConfigStore.PREFS_GROUP)
        } catch (t: Throwable) {
            Lg.w("getRemotePreferences(${ConfigStore.PREFS_GROUP}) failed", t)
            null
        }
        if (prefs == null) {
            Lg.w("remote preferences unavailable; using defaults (all scenes off)")
            return
        }
        ConfigStore.bind(prefs)
    }

    private fun dispatch(pkg: String, loader: ClassLoader) {
        val loaders = candidateLoaders(loader)
        when (pkg) {
            HostTargets.PKG_SYSTEMUI -> Defer.retry("systemui", attempts = 20, intervalMs = 500L) {
                QsTileProbe.tryInstall(this, loaders)
            }

            HostTargets.PKG_LAUNCHER -> Defer.retry("launcher", attempts = 6, intervalMs = 500L) {
                FolderProbe.tryInstall(this, loaders)
            }
        }
    }

    /**
     * 候选 ClassLoader：插件类可能挂在插件自己的加载器上，
     * 所以除了 onPackageReady 给的加载器，也把上下文/模块/系统加载器都试一遍。
     */
    private fun candidateLoaders(primary: ClassLoader): List<ClassLoader?> {
        val list = ArrayList<ClassLoader?>(4)
        list.add(primary)
        try {
            Thread.currentThread().contextClassLoader?.let { list.add(it) }
        } catch (_: Throwable) {
        }
        list.add(javaClass.classLoader)
        list.add(ClassLoader.getSystemClassLoader())
        return list.distinct()
    }

    /** 调试用：把本进程的探针计数打出来。 */
    fun dumpProbes() {
        Lg.dump(processName)
    }
}
