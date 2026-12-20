package com.liquidglass.systemui

import android.view.View
import com.liquidglass.compat.Hooks
import com.liquidglass.compat.HostTargets
import com.liquidglass.compat.Reflect
import com.liquidglass.compat.SceneSignature
import com.liquidglass.compat.SignatureCache
import com.liquidglass.config.Scene
import com.liquidglass.diag.Lg
import com.liquidglass.diag.Snapshot
import com.liquidglass.material.GlassBinder
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field

/**
 * 场景一只读探针：ColorOS 控制中心磁贴 `OplusQSIconView`。
 *
 * M0 目标（设计文档验收项）：
 * - 运行时确实命中静态核对过的磁贴签名；
 * - 打印真实 View 树 / 尺寸 / Drawable 类型，用来判断“底板”到底是哪个对象；
 * - 全程只读：所有钩子都原样调用 chain.proceed()，不替换任何返回值。
 */
object QsTileProbe {

    private const val SCOPE = "systemui"
    private const val KEY = "qs"

    @Volatile
    private var installed = false

    fun isInstalled(): Boolean = installed

    /** 在候选加载器上尝试安装；成功返回 true（失败时由调用方继续重试）。 */
    fun tryInstall(api: XposedInterface, loaders: List<ClassLoader?>): Boolean {
        if (installed) return true
        val cls = Reflect.findClass(HostTargets.Qs.CLASS_ICON_VIEW, loaders)
        if (cls == null) return false

        synchronized(this) {
            if (installed) return true
            Lg.i("[$SCOPE] found ${HostTargets.Qs.CLASS_ICON_VIEW} via ${cls.classLoader}")
            val sig = SignatureCache.qsTile(cls.classLoader)
            SignatureCache.logAll(sig)
            val ok = installHooks(api, sig, cls.classLoader, loaders)
            installed = ok
            return ok
        }
    }

    private fun installHooks(
        api: XposedInterface,
        sig: SceneSignature,
        loader: ClassLoader?,
        loaders: List<ClassLoader?>,
    ): Boolean {
        if (sig.targetClass == null) return false
        val resizeable = Reflect.loadClass(HostTargets.Qs.CLASS_RESIZEABLE_TILE, loader)
        val highlight = Reflect.loadClass(HostTargets.Qs.CLASS_HIGHLIGHT_TILE, loader)
        val base = Reflect.loadClass(HostTargets.Qs.CLASS_BASE_TILE, loader)
        val tileClasses = listOfNotNull(resizeable, highlight, base)
        QsNativeBackdrop.install(api, loader, loaders)
        NotificationGlassController.install(api, loader, loaders)

        val fieldIconBg: Field? = sig.fields.firstOrNull { it.name == HostTargets.Qs.FIELD_ICON_BG_VIEW }
        // 避免同一实例被反复深挖：只记录前若干个不同的 view 实例
        val seenInstances = java.util.Collections.newSetFromMap(
            java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
        )

        var count = 0
        val initBg = Reflect.declaredMethod(resizeable, "initializeBgView")
        if (Hooks.installAfter(api, initBg, SCOPE) { _, result ->
                val bg = result as? View ?: return@installAfter
                if (isTileBackground(bg)) QsGlassController.trackBackground(bg)
            }) count++
        for (type in listOfNotNull(highlight, base)) {
            for (constructor in type.declaredConstructors) {
                if (Hooks.installAfter(api, constructor, SCOPE) { chain, _ ->
                        val tile = Hooks.thisOf(chain) as? View ?: return@installAfter
                        trackTileBackground(tile)
                    }) count++
            }
        }

        val onAttached = sig.methods.firstOrNull { it.name == HostTargets.Qs.METHOD_ON_ATTACHED }
        if (Hooks.installAfter(api, onAttached, SCOPE) { chain, _ ->
                val self = Hooks.thisOf(chain) as? View ?: return@installAfter
                Lg.hit("$KEY.attach")
                if (seenInstances.add(System.identityHashCode(self)) && seenInstances.size <= 3) {
                    deepDump(self, fieldIconBg, seenInstances.size)
                }
                trackOwningTile(self, tileClasses)
            }
        ) count++

        val onLayout = sig.methods.firstOrNull { it.name == HostTargets.Qs.METHOD_ON_LAYOUT }
        // onLayout 每帧都可能触发，尺寸采样只做前几个实例，避免日志噪音
        val seenLayouts = java.util.Collections.newSetFromMap(
            java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
        )
        if (Hooks.installAfter(api, onLayout, SCOPE) { chain, _ ->
                val self = Hooks.thisOf(chain) as? View ?: return@installAfter
                Lg.hit("$KEY.layout")
                val bg = Reflect.readField(fieldIconBg, self) as? View
                if (seenLayouts.add(System.identityHashCode(self)) && seenLayouts.size <= 3) {
                    Lg.i(
                        "[$SCOPE] layout self=${self.width}x${self.height} " +
                            "iconBgView=" + (bg?.let { "${it.left},${it.top},${it.right},${it.bottom} ${it.width}x${it.height}" }
                            ?: "null")
                    )
                }
                trackOwningTile(self, tileClasses)
            }
        ) count++

        val updateBg = sig.methods.firstOrNull { it.name == HostTargets.Qs.METHOD_UPDATE_ICON_BG }
        if (Hooks.install(api, updateBg, SCOPE) { chain ->
                val self = Hooks.thisOf(chain) as? View
                val bgView = self?.let { Reflect.readField(fieldIconBg, it) as? View }
                val before = bgView?.background
                val result = chain.proceed()
                val after = bgView?.background
                val n = Lg.hit("$KEY.updateBg")
                if (n <= 5 || before?.javaClass != after?.javaClass) {
                    Lg.i("[$SCOPE] updateIconBgDrawable: ${Snapshot.drawableDesc(before)} -> ${Snapshot.drawableDesc(after)}")
                }
                result
            }
        ) count++

        Lg.i("[$SCOPE] probe hooks installed: $count")
        if (count > 0) GlassBinder.markSceneInstalled(Scene.QS_TILE)
        return count > 0
    }

    private fun trackOwningTile(icon: View, tileClasses: List<Class<*>>) {
        var parent = icon.parent as? View
        while (parent != null) {
            val candidate = parent
            if (tileClasses.any { it.isInstance(candidate) } && trackTileBackground(candidate)) return
            parent = candidate.parent as? View
        }
    }

    private fun trackTileBackground(tile: View): Boolean {
        val bg = tile.findViewById<View>(HostTargets.Qs.ID_QS_TILE_BG) ?: return false
        if (bg === tile || !isTileBackground(bg)) return false
        QsGlassController.trackBackground(bg)
        return true
    }

    internal fun isTileBackground(view: View): Boolean =
        view.id == HostTargets.Qs.ID_QS_TILE_BG &&
            Snapshot.resolveIdName(view, view.id) == "com.android.systemui:id/qs_tile_bg"

    /** 第一次见到某个磁贴实例时，把层级与 Drawable 真身留进日志。 */
    private fun deepDump(self: View, fieldIconBg: Field?, index: Int) {
        Lg.i("[$SCOPE] tile #$index ${Snapshot.describe(self)}")
        val bgView = Reflect.readField(fieldIconBg, self)
        Lg.i(
            "[$SCOPE] iconBgView -> ${Reflect.typeOf(bgView)} " +
                ((bgView as? View)?.let { Snapshot.describe(it) } ?: "")
        )
        (bgView as? View)?.let { Snapshot.dumpTree(it, "qs.iconBgView") }
        Snapshot.dumpTree(self, "qs.tile")
        Lg.i(
            "[$SCOPE] R.drawable.qs_tile_bg(0x" + Integer.toHexString(HostTargets.Qs.ID_QS_TILE_BG) +
                ") = " + Snapshot.resolveIdName(self, HostTargets.Qs.ID_QS_TILE_BG)
        )
    }
}
