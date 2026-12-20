package com.liquidglass.material

import android.graphics.Canvas
import android.view.View
import com.liquidglass.config.ConfigStore
import com.liquidglass.config.MaterialConfig
import com.liquidglass.config.Scene
import com.liquidglass.config.Snapshot
import com.liquidglass.diag.Lg
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * 每个可见底板实例一份材质状态。
 *
 * 职责（设计文档“绑定”与“按需刷新”条款）：
 * - 按底板实例去重，同一个 View 不会重复绑定；
 * - 缓存已生成的 RenderEffect，几何/配置没变就不重建；
 * - 记录“找到目标 / 绑定底板 / 完成首次绘制 / 回退原因”四类诊断；
 * - 关停或签名失配时能一次性把宿主恢复成原生（[unbind]）。
 */
object GlassBinder {

    private const val TAG = "binder"

    /** 同一宿主进程内已绑定的底板实例。 */
    private val bound: MutableMap<View, Binding> = Collections.synchronizedMap(WeakHashMap())
    private val targets = WeakHashMap<View, Target>()

    private val installedScenes: MutableSet<Scene> = Collections.synchronizedSet(mutableSetOf())

    fun markSceneInstalled(scene: Scene) {
        installedScenes.add(scene)
        Lg.i("[$TAG] scene installed: $scene")
    }

    fun isSceneInstalled(scene: Scene): Boolean = installedScenes.contains(scene)

    /** 在宿主 UI 线程登记底板，首次刷新延到布局或当前绘制回调之后。 */
    fun track(
        view: View,
        scene: Scene,
        onDetach: (View) -> Unit = {},
        geometry: (View) -> GlassGeometry?,
    ) {
        if (targets.containsKey(view)) return
        val target = Target(scene, onDetach, geometry)
        targets[view] = target
        view.addOnAttachStateChangeListener(target)
        view.addOnLayoutChangeListener(target)
        if (view.isAttachedToWindow) view.post { target.refresh(view) }
    }

    fun refresh(view: View) {
        targets[view]?.refresh(view)
    }

    internal fun drawHighlight(view: View, canvas: Canvas) {
        bound[view]?.drawHighlight(canvas)
    }

    private class Target(
        val scene: Scene,
        private val onDetach: (View) -> Unit,
        private val geometry: (View) -> GlassGeometry?,
    ) : View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        fun refresh(view: View) {
            if (!view.isAttachedToWindow || !view.isHardwareAccelerated) return
            val shape = geometry(view)
            if (shape != null && shape.isValid && ConfigStore.current.isSceneEnabled(scene)) {
                bind(view, scene, shape)
            } else {
                unbind(view)
            }
        }

        override fun onViewAttachedToWindow(v: View) {
            v.post { refresh(v) }
        }

        override fun onViewDetachedFromWindow(v: View) {
            unbind(v)
            onDetach(v)
        }

        override fun onLayoutChange(
            v: View, left: Int, top: Int, right: Int, bottom: Int,
            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
        ) = refresh(v)
    }

    /** 配置或全局开关变化后调用：关闭的场景要立刻解绑并还原。 */
    fun onConfigChanged(scene: Scene) {
        val snapshot = ConfigStore.current
        val shouldRun = snapshot.isSceneEnabled(scene)
        if (!shouldRun) {
            val n = unbindAll(scene)
            if (n > 0) Lg.i("[$TAG] scene off, released $n binding(s) for $scene")
        } else {
            val attached = targets.entries.filter { it.value.scene == scene }
                .map { it.key to it.value }
            attached.forEach { (view, target) -> target.refresh(view) }
            Lg.i("[$TAG] scene on, revision=${snapshot.revision} for $scene")
        }
    }

    /**
     * 尝试为一底板绑定材质。
     *
     * @return 已生效的 [Binding]；当前不应渲染（开关关闭、平台不支持、几何无效）时返回 null，
     *         调用方必须原样走宿主原生绘制。
     */
    /** Shader 自检每进程只跑一次，且只在真正要出材质时才跑（避免空壳阶段做无用功）。 */
    @Volatile
    private var selfTestDone: Boolean = false

    fun bind(view: View, scene: Scene, geometry: GlassGeometry): Binding? {
        val snapshot: Snapshot = ConfigStore.current
        if (!snapshot.isSceneEnabled(scene)) return null
        if (!selfTestDone) {
            selfTestDone = true
            GlassSelfTest.run(snapshot.material)
        }
        if (!GlassRenderer.isSupported()) {
            Lg.w("[$TAG] runtime shader unsupported on sdk=${android.os.Build.VERSION.SDK_INT}, native path")
            return null
        }
        if (!geometry.isValid) return null

        bound[view]?.let { existing ->
            existing.update(geometry, snapshot.material)
            if (existing.isApplied) return existing
            bound.remove(view)
            return null
        }

        val binding = Binding(view, scene, geometry, snapshot.material)
        if (!binding.apply()) {
            Lg.i("[$TAG] bind failed on ${view.javaClass.name}, native path kept")
            return null
        }
        bound[view] = binding
        Lg.i("[$TAG] bound ${view.javaClass.simpleName}@${System.identityHashCode(view)} scene=$scene")
        return binding
    }

    fun unbind(view: View) {
        val binding = synchronized(bound) { bound.remove(view) } ?: return
        binding.release("unbind")
    }

    fun unbindAll(scene: Scene): Int {
        val targets = synchronized(bound) {
            bound.entries.filter { it.value.scene == scene }.map { it.key }.toList()
        }
        targets.forEach { unbind(it) }
        return targets.size
    }

    fun unbindEverything() {
        val targets = synchronized(bound) { bound.keys.toList() }
        targets.forEach { unbind(it) }
    }

    /** 一个底板实例上的材质状态。 */
    class Binding(
        view: View,
        val scene: Scene,
        geometry: GlassGeometry,
        config: MaterialConfig,
    ) {
        private val view = WeakReference(view)

        private var currentGeometry: GlassGeometry = geometry
        private var currentConfig: MaterialConfig = config
        private var effectHash: Int = 0
        private var applied: Boolean = false
        private var material: GlassRenderer.Material? = null
        private var firstDrawLogged: Boolean = false
        private var failureCount: Int = 0

        val isApplied: Boolean get() = applied

        fun update(geometry: GlassGeometry, config: MaterialConfig) {
            if (geometry == currentGeometry && config == currentConfig) return
            currentGeometry = geometry
            currentConfig = config
            apply()
        }

        /** 生成并挂到 View 上；失败时把 View 还原成原生绘制并返回 false。 */
        fun apply(): Boolean {
            val view = view.get() ?: return false
            if (!currentGeometry.isValid) {
                release("invalid geometry")
                return false
            }
            val hash = currentConfig.hashCode() * 31 + currentGeometry.hashCode()
            if (applied && hash == effectHash) return true

            return try {
                val composed = GlassRenderer.prepare(
                    currentConfig, currentGeometry, view.resources.displayMetrics.density,
                )
                if (composed == null) {
                    release("effect chain empty")
                    return false
                }
                view.setRenderEffect(composed.effect)
                material = composed
                effectHash = hash
                applied = true
                failureCount = 0
                if (!firstDrawLogged) {
                    firstDrawLogged = true
                    Lg.i(
                        "[$TAG] effect applied scene=$scene view=${view.javaClass.simpleName} id=${view.id} " +
                            "size=${currentGeometry.width.toInt()}x${currentGeometry.height.toInt()} " +
                            "refraction=${currentGeometry.refractionHeightPx(currentConfig).toInt()}px " +
                            "amount=${currentGeometry.refractionAmountPx(currentConfig).toInt()}px"
                    )
                }
                true
            } catch (t: Throwable) {
                failureCount++
                Lg.w("[$TAG] apply failed ($failureCount) scene=$scene, fallback to native", t)
                release("apply threw")
                false
            }
        }

        internal fun drawHighlight(canvas: Canvas) {
            material?.drawHighlight(canvas, 0f, 0f)
        }

        /** 把宿主还原成原生绘制。只清理自己挂上去的东西。 */
        fun release(reason: String) {
            if (applied) {
                try {
                    view.get()?.setRenderEffect(null)
                } catch (t: Throwable) {
                    Lg.w("[$TAG] clear render effect failed", t)
                }
                applied = false
                Lg.i("[$TAG] released scene=$scene reason=$reason")
            }
            effectHash = 0
            material = null
        }

    }
}
