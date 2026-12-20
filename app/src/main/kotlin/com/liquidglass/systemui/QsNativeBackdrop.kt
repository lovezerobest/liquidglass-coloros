package com.liquidglass.systemui

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RenderNode
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import com.liquidglass.compat.Hooks
import com.liquidglass.compat.HostTargets
import com.liquidglass.compat.Reflect
import com.liquidglass.config.ConfigStore
import com.liquidglass.config.MaterialConfig
import com.liquidglass.config.Scene
import com.liquidglass.diag.Lg
import com.liquidglass.material.GlassBinder
import com.liquidglass.material.GlassRenderer
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 控制中心磁贴的完整表面合成。
 *
 * 宿主 PlatformBlurDrawable 继续使用自己的实时模糊底图；模块只读取它的
 * RenderNode 作为表面身份和边界依据，不再向 RenderNode 追加无效的
 * RenderEffect。清晰背景画入离屏 RenderNode，走 Backdrop 官方
 * `colorControls -> blur -> lens` 链，在原生绘制之后按磁贴路径叠加透镜与高光。
 */
internal object QsNativeBackdrop {
    private const val TILE = "com.oplus.systemui.qs.base.res.drawable.TileTransitionDrawable"
    private const val PLATFORM = "com.oplusos.systemui.common.blurability.platformblur.PlatformBlurDrawable"
    private const val BASE = "com.oplus.posteffect.drawable.BaseDrawable"
    private const val MEDIA_BACKGROUND =
        "com.oplus.systemui.qs.media.multilight.OplusQsMediaBackgroundDrawable"
    private const val MEDIA_PANEL = "com.oplus.systemui.qs.media.OplusQsBaseMediaPanelView"
    private const val SEEK_BAR = "com.oplus.systemui.qs.base.seek.OplusQsVerticalSeekBar"
    private const val ICON_BG_VIEW_ID = 0x7f0a0a39
    private val drawing = ThreadLocal<Draw>()
    private val bindings = WeakHashMap<View, MutableMap<RenderNode, EffectState>>()
    private val viewBindings = WeakHashMap<View, EffectState>()
    private val tracked = WeakHashMap<View, Boolean>()
    private val mediaOwners = WeakHashMap<Drawable, WeakReference<View>>()
    private val suppressedIcons = WeakHashMap<View, Drawable>()

    private class Draw(val view: View, val canvas: Canvas) {
        val nodes = mutableSetOf<RenderNode>()
    }

    private class EffectState(
        val config: MaterialConfig,
        val surface: QsSurface,
        val material: GlassRenderer.Material,
        val source: QsScreenSource,
    )

    fun install(
        api: XposedInterface,
        loader: ClassLoader?,
        suppliedLoaders: List<ClassLoader?> = listOf(loader),
    ) {
        val loaders = buildList {
            add(loader)
            addAll(suppliedLoaders)
            try {
                add(Thread.currentThread().contextClassLoader)
            } catch (_: Throwable) {
            }
            add(QsNativeBackdrop::class.java.classLoader)
            add(ClassLoader.getSystemClassLoader())
        }.filterNotNull().distinct()
        val tile = Reflect.findClass(TILE, loaders) ?: return
        val platform = Reflect.findClass(PLATFORM, loaders) ?: return
        val platformDraw = Reflect.declaredMethod(platform, "draw", Canvas::class.java) ?: return
        val blurDrawable = Reflect.declaredField(platform, "blurDrawable") ?: return
        val base = Reflect.findClass(BASE, loaders) ?: return
        val renderNode = Reflect.declaredField(base, "renderNode") ?: return
        val tileDraw = Reflect.declaredMethod(tile, "draw", Canvas::class.java) ?: return

        if (!Hooks.install(api, platformDraw, "systemui") { chain ->
                val draw = drawing.get()
                val platformDrawable = Hooks.thisOf(chain) as? Drawable ?: return@install chain.proceed()
                val canvas = Hooks.argOf(chain, 0) as? Canvas ?: return@install chain.proceed()
                if (draw != null && draw.canvas !== canvas) return@install chain.proceed()
                val source = Reflect.readField(blurDrawable, platformDrawable) ?: return@install chain.proceed()
                val node = Reflect.readField(renderNode, source) as? RenderNode ?: return@install chain.proceed()
                val bounds = platformDrawable.bounds
                val owner = draw?.view ?: resolveOwner(platformDrawable) ?: return@install chain.proceed()
                if (isInsideMediaPanel(owner)) {
                    // 媒体卡的完整轮廓由 OplusQsMediaBackgroundDrawable.draw
                    // 显式合成；其内部 PlatformBlurDrawable 不能再作为独立
                    // 表面叠一层，否则普通 View 会兜底成短边一半的圆形。
                    return@install chain.proceed()
                }
                if (isIconBackgroundOwner(owner)) {
                    syncNestedIconFromOwner(owner)
                    return@install chain.proceed()
                }
                if (draw == null && (!eligibleSurface(owner, bounds) || !canvas.isHardwareAccelerated ||
                        !ConfigStore.current.isSceneEnabled(Scene.QS_TILE))
                ) return@install chain.proceed()
                if (!isWholeSurface(owner, bounds)) {
                    Lg.hit(
                        "qs.node.skip",
                        "view=${owner.width}x${owner.height} node=${bounds.width()}x${bounds.height()}",
                    )
                    return@install chain.proceed()
                }

                if (draw == null && tracked.put(owner, true) == null) {
                    QsGlassController.trackBackground(owner)
                }
                val surface = QsGlassController.surface(owner)
                val state = apply(owner, node, surface, bounds)
                if (state != null) draw?.nodes?.add(node)
                Lg.hit(
                    "qs.shape",
                    "kind=${surface.kind.label} owner=${owner.javaClass.simpleName} " +
                        "view=${owner.width}x${owner.height} " +
                        "radius=${surface.geometry.topLeft.toInt()} node=${bounds.width()}x${bounds.height()} " +
                        "nodeId=${System.identityHashCode(node)}",
                )

                val target = canvas
                val save = target.save()
                val result = try {
                    target.clipPath(roundRectPath(bounds, surface.geometry.topLeft))
                    chain.proceed()
                } finally {
                    target.restoreToCount(save)
                }

                if (state != null) {
                    state.source.refresh(owner)
                    state.source.updateOrigin(platformDrawable, owner)
                    if (state.material.drawGlass(canvas, state.source, "qs.glass")) {
                        Lg.hit(
                            "qs.glass",
                            "kind=${surface.kind.label} size=${surface.geometry.width.toInt()}x" +
                                "${surface.geometry.height.toInt()} generation=${state.source.generation}",
                        )
                    }
                    state.material.drawHighlight(
                        canvas,
                        bounds.left.toFloat(),
                        bounds.top.toFloat(),
                        node.alpha,
                    )
                }
                result
            }) return

        Hooks.install(api, tileDraw, "systemui") { chain ->
            val drawable = Hooks.thisOf(chain) as? Drawable ?: return@install chain.proceed()
            val view = drawable.callback as? View ?: return@install chain.proceed()
            val canvas = Hooks.argOf(chain, 0) as? Canvas ?: return@install chain.proceed()
            if (!ConfigStore.current.isSceneEnabled(Scene.QS_TILE) || !canvas.isHardwareAccelerated) {
                return@install chain.proceed()
            }
            if (!QsTileProbe.isTileBackground(view)) return@install chain.proceed()
            syncNestedIconFromOuter(view)

            val previouslyActive = usesNative(view)
            val draw = Draw(view, canvas)
            val previous = drawing.get()
            drawing.set(draw)
            val result = try {
                chain.proceed()
            } finally {
                if (previous == null) drawing.remove() else drawing.set(previous)
            }
            bindings[view]?.let { effects ->
                for (node in effects.keys.filterNot { it in draw.nodes }) {
                    effects.remove(node)
                }
                if (effects.isEmpty()) bindings.remove(view)
            }
            if (previouslyActive != draw.nodes.isNotEmpty()) requestRefresh(view)
            if (draw.nodes.isEmpty()) GlassBinder.drawHighlight(view, canvas)
            result
        }

        val mediaClass = Reflect.findClass(MEDIA_BACKGROUND, loaders)
        val mediaDraw = Reflect.declaredMethod(mediaClass, "draw", Canvas::class.java)
        val mediaRadius = Reflect.declaredField(mediaClass, "cornerRadius")
        val mediaWeight = Reflect.declaredField(mediaClass, "cornerWeight")
        if (mediaDraw == null) {
            Lg.w("[systemui] media background signature unavailable")
        } else {
            Lg.i("[systemui] media background signature resolved")
        }
        Hooks.install(api, mediaDraw, "systemui-media") { chain ->
            val result = chain.proceed()
            try {
                val drawable = Hooks.thisOf(chain) as? Drawable
                val canvas = Hooks.argOf(chain, 0) as? Canvas
                val view = drawable?.let {
                    (it.callback as? View) ?: resolveOwner(it) ?: mediaOwners[it]?.get()
                }
                if (drawable != null) {
                    Lg.hit(
                        "qs.media.hit",
                        "drawable=${drawable.javaClass.simpleName} owner=${view?.javaClass?.simpleName ?: "null"} " +
                            "bounds=${drawable.bounds.toShortString()}",
                    )
                }
                val hostRadius = (Reflect.readField(mediaRadius, drawable) as? Number)?.toFloat()
                val weight = (Reflect.readField(mediaWeight, drawable) as? Number)?.toFloat() ?: 1f
                // 宿主媒体卡使用 addSmoothRoundRect(radius=117, weight=3) 的连续圆角；
                // GlassGeometry 是普通圆弧，直接传 117 会视觉上过圆。117 的平滑角在
                // 45°处约等价于普通 r≈84，保持同一条可见外轮廓。
                val radius = hostRadius?.let {
                    if (weight > 1f) it * MEDIA_SMOOTH_ARC_RATIO else it
                }
                if (view != null && canvas != null) {
                    drawViewSurface(view, canvas, radius, drawable?.bounds)
                }
            } catch (t: Throwable) {
                Lg.w("[systemui] media glass failed", t)
            }
            result
        }

        val mediaPanel = Reflect.findClass(MEDIA_PANEL, loaders)
        val transitionGetter = Reflect.declaredMethod(mediaPanel, "getTransitionDrawable")
        mediaPanel?.declaredConstructors?.forEach { constructor ->
            Hooks.installAfter(api, constructor, "systemui-media") { chain, _ ->
                val panel = Hooks.thisOf(chain) as? View ?: return@installAfter
                val drawable = Reflect.invoke(transitionGetter, panel) as? Drawable ?: return@installAfter
                mediaOwners[drawable] = WeakReference(panel)
            }
        }

        val seekBar = Reflect.findClass(SEEK_BAR, loaders)
        val seekOnDraw = Reflect.declaredMethod(seekBar, "onDraw", Canvas::class.java)
        if (seekOnDraw == null) {
            Lg.w("[systemui] vertical seekbar signature unavailable")
        } else {
            Lg.i("[systemui] vertical seekbar signature resolved")
        }
        Hooks.install(api, seekOnDraw, "systemui-seekbar") { chain ->
            val result = chain.proceed()
            try {
                val view = Hooks.thisOf(chain) as? View
                val canvas = Hooks.argOf(chain, 0) as? Canvas
                if (view != null) {
                    Lg.hit(
                        "qs.seek.hit",
                        "view=${view.javaClass.simpleName} size=${view.width}x${view.height} " +
                            "shown=${view.isShown}",
                    )
                }
                if (view != null && canvas != null) drawViewSurface(view, canvas)
            } catch (t: Throwable) {
                Lg.w("[systemui] seekbar glass failed", t)
            }
            result
        }
    }

    fun usesNative(view: View): Boolean =
        viewBindings.containsKey(view) || bindings[view]?.isNotEmpty() == true

    fun release(view: View) {
        bindings.remove(view)
        viewBindings.remove(view)
        restoreIconBackground(view)
    }

    private fun isIconBackgroundOwner(view: View): Boolean {
        val parent = view.parent as? View ?: return false
        return parent.javaClass.name.contains("OplusQSIconView")
    }

    /**
     * 内部 iconBgView 永不接模块材质。所属外层为圆形时清掉宿主小圆背景；
     * 宽胶囊恢复宿主背景，保留左侧图标圆底。
     */
    private fun syncNestedIconFromOwner(iconBackgroundView: View) {
        if (!ConfigStore.current.isSceneEnabled(Scene.QS_TILE)) {
            restoreIconBackground(iconBackgroundView)
            return
        }
        val tile = findOwningTile(iconBackgroundView) ?: return
        val outer = tile.findViewById<View>(HostTargets.Qs.ID_QS_TILE_BG) ?: return
        if (outer === iconBackgroundView) return
        if (QsGlassController.surface(outer).kind != QsSurfaceKind.CIRCLE) {
            restoreIconBackground(iconBackgroundView)
            return
        }
        val drawable = iconBackgroundView.background ?: return
        suppressedIcons[iconBackgroundView] = drawable
        iconBackgroundView.background = null
        Lg.hit(
            "qs.icon.clear",
            "outer=${outer.width}x${outer.height} inner=${iconBackgroundView.width}x${iconBackgroundView.height}",
        )
    }

    private fun syncNestedIconFromOuter(outer: View) {
        val kind = QsGlassController.surface(outer).kind
        val tile = findOwningTile(outer) ?: return
        val inner = tile.findViewById<View>(ICON_BG_VIEW_ID) ?: return
        if (inner === outer) return
        if (!ConfigStore.current.isSceneEnabled(Scene.QS_TILE) || kind != QsSurfaceKind.CIRCLE) {
            restoreIconBackground(inner)
            return
        }
        val drawable = inner.background ?: return
        suppressedIcons[inner] = drawable
        inner.background = null
        Lg.hit(
            "qs.icon.clear",
            "outer=${outer.width}x${outer.height} inner=${inner.width}x${inner.height}",
        )
    }

    /**
     * 只接受磁贴整块底板对应的节点。内部图标、进度层等较小节点继续保持
     * 宿主原生绘制，避免同一个磁贴上出现两套轮廓或两圈高光。
     */
    private fun isWholeSurface(view: View, bounds: Rect): Boolean {
        if (view.width <= 1 || view.height <= 1) return false
        return kotlin.math.abs(bounds.width() - view.width) <= 2 &&
            kotlin.math.abs(bounds.height() - view.height) <= 2
    }

    /**
     * Drawable 回调链通常为 BlurDrawable → PlatformBlurDrawable → 宿主包装
     * Drawable → View。只在链完整且 View 位于 QS 容器内时接管。
     */
    private fun resolveOwner(drawable: Drawable): View? {
        var current: Any? = drawable.callback
        repeat(10) {
            when (current) {
                is View -> return current
                is Drawable -> current = current.callback
                else -> return null
            }
        }
        return null
    }

    private fun eligibleSurface(view: View, bounds: Rect): Boolean {
        if (bounds.width() <= 24 || bounds.height() <= 24) return false
        // 面板背景、整体遮罩和整窗不进入磁贴材质。
        if (bounds.width() > 720 || bounds.height() > 720) return false
        var current: View? = view
        repeat(14) {
            val candidate = current ?: return false
            val name = candidate.javaClass.name
            if (name.contains(".qs.") || name.contains(".qsbase.") ||
                name.contains("QuickSettings") || name.contains("QSTile")
            ) return true
            if (name.contains("RootView") || name.contains("Shade") ||
                name.contains("Scrim") || name.contains("Notification")
            ) return false
            current = candidate.parent as? View
        }
        return false
    }

    private fun isInsideMediaPanel(view: View): Boolean {
        var current: View? = view
        repeat(14) {
            val candidate = current ?: return false
            val name = candidate.javaClass.name
            if (name.contains(".qs.media.") || name.contains("MediaPanel") ||
                name.contains("MediaCarousel")
            ) return true
            current = candidate.parent as? View
        }
        return false
    }

    private fun roundRectPath(bounds: Rect, radius: Float): Path {
        val path = Path()
        path.addRoundRect(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right.toFloat(),
            bounds.bottom.toFloat(),
            radius,
            radius,
            Path.Direction.CW,
        )
        return path
    }

    fun onConfigChanged() {
        val enabled = ConfigStore.current.isSceneEnabled(Scene.QS_TILE)
        if (!enabled) {
            suppressedIcons.keys.toList().forEach(::restoreIconBackground)
        }
        for (view in (bindings.keys + viewBindings.keys).toList()) {
            if (!enabled) release(view)
            view.invalidate()
        }
    }

    private fun restoreIconBackground(view: View) {
        val drawable = suppressedIcons.remove(view) ?: return
        try {
            if (view.background == null) view.background = drawable
        } catch (t: Throwable) {
            Lg.w("[systemui] restore icon background failed", t)
        }
    }

    private fun findOwningTile(view: View): View? {
        var cursor = view.parent as? View
        repeat(10) {
            val candidate = cursor ?: return null
            val name = candidate.javaClass.name
            if (name.contains("TileView") || name.contains("TileBaseView") ||
                name.contains("ResizeableTile")
            ) return candidate
            cursor = candidate.parent as? View
        }
        return null
    }

    private fun apply(
        view: View,
        node: RenderNode,
        surface: QsSurface,
        bounds: Rect,
    ): EffectState? {
        if (!surface.geometry.isValid) return null
        val config = QsGlassController.profile(ConfigStore.current.material)
        val screen = QsScreenSource.from(view.context)
        screen.refresh(view)
        val previous = bindings[view]?.get(node)
        if (previous != null && previous.config == config && previous.surface == surface) return previous

        val material = GlassRenderer.prepare(
            config,
            surface.geometry,
            view.resources.displayMetrics.density,
            screen,
            contentFallback = false,
        ) ?: return null
        if (!material.canDrawSource) return null
        // 原生磁贴仍在下面绘制；半透明叠加保留宿主状态色，让清晰输入只承担
        // 折射、局部亮度与高光，不把整个控制中心换成一张不透明壁纸。
        material.setGlassAlpha(GLASS_ALPHA)
        val state = EffectState(config, surface, material, screen)
        bindings.getOrPut(view) { WeakHashMap() }[node] = state
        Lg.hit(
            "qs.backdrop",
            "kind=${surface.kind.label} size=${surface.geometry.width.toInt()}x" +
                "${surface.geometry.height.toInt()} bounds=${bounds.toShortString()} " +
                "nodeId=${System.identityHashCode(node)} blur=${config.blurRadius}",
        )
        return state
    }

    /**
     * 媒体背景与竖向滑块不经过 PlatformBlurDrawable 的完整节点链，直接在
     * 宿主 onDraw / media drawable.draw 之后，按 View 轮廓合成同一材质。
     */
    private fun drawViewSurface(
        view: View,
        canvas: Canvas,
        radiusOverride: Float? = null,
        boundsOverride: Rect? = null,
    ) {
        val bounds = boundsOverride ?: Rect(0, 0, view.width, view.height)
        if (!canvas.isHardwareAccelerated ||
            !ConfigStore.current.isSceneEnabled(Scene.QS_TILE) ||
            !eligibleSurface(view, bounds)
        ) return
        val radius = radiusOverride ?: QsGlassController.hostRadius(
            view,
            bounds.width().toFloat(),
            bounds.height().toFloat(),
        )
        val surface = QsGlassController.surfaceSize(
            bounds.width().toFloat(),
            bounds.height().toFloat(),
            radius,
        )
        val state = applyView(view, surface) ?: return
        if (!tracked.containsKey(view)) {
            tracked[view] = true
            QsGlassController.trackBackground(view)
        }
        state.source.refresh(view)
        state.source.updateOrigin(bounds, view)
        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        val drawn = state.material.drawGlass(canvas, state.source, "qs.glass")
        if (drawn) {
            state.material.drawHighlight(canvas, 0f, 0f)
            Lg.hit(
                "qs.view",
                "owner=${view.javaClass.simpleName} kind=${surface.kind.label} " +
                    "size=${bounds.width()}x${bounds.height()} bounds=${bounds.toShortString()} " +
                    "radius=${surface.geometry.topLeft.toInt()} " +
                    "generation=${state.source.generation}",
            )
        }
        canvas.restoreToCount(save)
    }

    private fun applyView(view: View, surface: QsSurface): EffectState? {
        if (!surface.geometry.isValid) return null
        val config = QsGlassController.profile(ConfigStore.current.material)
        val screen = QsScreenSource.from(view.context)
        screen.refresh(view)
        viewBindings[view]?.let { previous ->
            if (previous.config == config && previous.surface == surface) return previous
        }
        val material = GlassRenderer.prepare(
            config,
            surface.geometry,
            view.resources.displayMetrics.density,
            screen,
            contentFallback = false,
        ) ?: return null
        if (!material.canDrawSource) return null
        material.setGlassAlpha(GLASS_ALPHA)
        return EffectState(config, surface, material, screen).also {
            viewBindings[view] = it
            Lg.hit(
                "qs.backdrop",
                "kind=${surface.kind.label} owner=${view.javaClass.simpleName} " +
                    "size=${view.width}x${view.height} blur=${config.blurRadius}",
            )
        }
    }

    private fun requestRefresh(view: View) {
        view.post {
            GlassBinder.refresh(view)
            view.invalidate()
        }
    }

    private const val GLASS_ALPHA = 144
    private const val MEDIA_SMOOTH_ARC_RATIO = 0.72f
}
