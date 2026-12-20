package com.liquidglass.launcher

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.drawable.Drawable
import android.view.View
import com.liquidglass.compat.Hooks
import com.liquidglass.compat.Reflect
import com.liquidglass.config.ConfigStore
import com.liquidglass.config.Scene
import com.liquidglass.diag.Lg
import com.liquidglass.material.GlassGeometry
import com.liquidglass.material.GlassRenderer
import com.liquidglass.material.UniRenderSource
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/** 在文件夹绘制期间把材质接到 Launcher 原本的背景采样节点。 */
internal object FolderBackdrop {
    private const val TYPE = "com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectDrawable"
    private const val FOLDER_ELEMENT = "com.android.launcher3.drawable.FolderGlassDrawableElement"
    private const val GLASS_DRAWABLE = "com.android.launcher3.drawable.GlassDrawable"
    private val drawing = ThreadLocal<FolderDraw>()
    private val targets = WeakHashMap<Drawable, Target>()
    private var access: Access? = null
    private var glassBackground: Field? = null

    private class FolderDraw(val canvas: Canvas, val radius: Float, val owner: View?, val clipped: Boolean) {
        var backdrop: Drawable? = null
    }
    private data class Access(val setter: Method, val effect: Field, val mode: Field)
    private class Target {
        var owner: WeakReference<View>? = null
        var anchor: WeakReference<View>? = null
        var applied: Applied? = null
    }
    private data class Applied(
        val original: RenderEffect,
        val composed: RenderEffect,
        val mode: Int,
        val revision: Long,
        val shape: GlassGeometry,
        val material: GlassRenderer.Material,
        val source: UniRenderSource?,
        val sourceKey: String,
    )

    fun install(api: XposedInterface, loader: ClassLoader?): Boolean {
        val type = Reflect.loadClass(TYPE, loader) ?: return false
        val drawMethod = Reflect.declaredMethod(type, "draw", Canvas::class.java) ?: return false
        val setter = Reflect.declaredMethod(type, "setBackdropRenderEffect",
            RenderEffect::class.java, Int::class.javaPrimitiveType!!) ?: return false
        val effectField = Reflect.declaredField(type, "mRenderEffect") ?: return false
        val modeField = Reflect.declaredField(type, "mBackdropMode") ?: return false
        val originBounds = Reflect.declaredField(type, "mOriginBounds")
        val manager = Reflect.loadClass(TYPE.substringBeforeLast('.') + ".RenderEffectManager\$Companion", loader)
        val uniRenderOpen = Reflect.declaredMethod(manager, "isUniRenderOpen")

        val installed = Hooks.install(api, drawMethod, "launcher") { chain ->
            val drawable = Hooks.thisOf(chain) as? Drawable ?: return@install chain.proceed()
            val scope = drawing.get() ?: return@install chain.proceed()
            if (scope.canvas !== Hooks.argOf(chain, 0)) return@install chain.proceed()
            if (uniRenderOpen != null && uniRenderOpen.invoke(null) != true) {
                Lg.hit("folder.backdropUnavailable", "Launcher UniRender is off")
                return@install chain.proceed()
            }
            val target = targets.getOrPut(drawable) { Target() }
            val owner = scope.owner
            if (owner != null && target.owner?.get() !== owner) target.owner = WeakReference(owner)
            val callbackView = drawable.callback as? View
            if (callbackView != null && target.anchor?.get() !== callbackView) {
                target.anchor = WeakReference(callbackView)
            }
            val previous = scope.backdrop
            scope.backdrop = drawable
            try {
                try {
                    val current = effectField.get(drawable) as? RenderEffect
                    if (current != null) {
                        val mode = modeField.getInt(drawable)
                        val effect = prepare(backdropBounds(drawable, originBounds), scope, target, current, mode)
                        if (effect == null) {
                            val applied = target.applied
                            if (applied != null && current === applied.composed) {
                                setter.invoke(drawable, applied.original, mode)
                            }
                            target.applied = null
                        } else if (target.applied !== effect) {
                            // 宿主 effect 不变时也要提交状态：否则 target.applied 永远为空，
                            // drawGlass 与高光都会被跳过（R7 真机实测的"玻璃不出现"）。
                            apply(drawable, target, effect) {
                                if (current !== effect.composed) {
                                    setter.invoke(drawable, effect.composed, mode)
                                } else {
                                    null
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Lg.w("[launcher] could not apply Backdrop to folder", t)
                }
                val initial = target.applied
                val clip = !scope.clipped && initial != null &&
                    Reflect.readField(effectField, drawable) === initial.composed
                val save = if (clip) scope.canvas.save() else null
                val result = try {
                    if (clip && initial != null) {
                        val bounds = backdropBounds(drawable, originBounds)
                        val left = bounds.left.toFloat()
                        val top = bounds.top.toFloat()
                        scope.canvas.translate(left, top)
                        initial.material.clip(scope.canvas)
                        scope.canvas.translate(-left, -top)
                    }
                    // 文件夹被拖动/翻页时画布矩阵会变，必须逐帧把最新映射刷进我们的 shader。
                    if (initial != null) {
                        val source = initial.source
                        if (source is WallpaperSource) {
                            source.maybeRefresh(scope.owner?.context)
                            source.updateOrigin(drawable, scope.owner)
                            source.healIfAnimating()
                        }
                    }
                    chain.proceed()
                } finally {
                    if (save != null) scope.canvas.restoreToCount(save)
                }
                // R7：宿主 backdrop 通道承载不了我们自己的输入位图，改为直接在本画布
                // 合成玻璃（位于宿主背景之上、文件夹图标之下）。
                if (initial != null) {
                    initial.material.drawGlass(scope.canvas, initial.source, "folder.glass")
                }
                if (initial != null) {
                    // clipped=true 时宿主已把画布裁到圆角路径，原点即底板左上角；
                    // clipped=false 时按 bounds 平移。R7 起两种模式都画高光。
                    val bounds = backdropBounds(drawable, originBounds)
                    val left = if (scope.clipped) 0f else bounds.left.toFloat()
                    val top = if (scope.clipped) 0f else bounds.top.toFloat()
                    val saveH = scope.canvas.save()
                    try {
                        initial.material.drawHighlight(scope.canvas, left, top)
                        Lg.hit("folder.highlight")
                    } finally {
                        scope.canvas.restoreToCount(saveH)
                    }
                }
                result
            } finally {
                scope.backdrop = previous
            }
        }
        if (!installed) return false

        // 首次绘制会在 draw() 内刷新并设置原生 effect。此处接住新输入，保证当帧生效。
        val setterInstalled = Hooks.install(api, setter, "launcher") { chain ->
            val scope = drawing.get() ?: return@install chain.proceed()
            val drawable = Hooks.thisOf(chain) as? Drawable ?: return@install chain.proceed()
            if (scope.backdrop !== drawable) return@install chain.proceed()
            val target = targets[drawable] ?: return@install chain.proceed()
            val original = Hooks.argOf(chain, 0) as? RenderEffect ?: return@install chain.proceed()
            val mode = Hooks.argOf(chain, 1) as? Int ?: return@install chain.proceed()
            val effect = prepare(backdropBounds(drawable, originBounds), scope, target, original, mode)
            if (effect == null || effect.composed === original) {
                chain.proceed()
            } else {
                apply(drawable, target, effect) {
                    chain.proceed(arrayOf<Any?>(effect.composed, mode))
                }
            }
        }
        access = Access(setter, effectField, modeField)
        installFolderElement(api, loader)
        installScrollInvalidate(api, loader)
        installResumeInvalidate(api, loader)
        if (!setterInstalled) Lg.w("[launcher] backdrop setter hook unavailable")
        return true
    }

    private fun installFolderElement(api: XposedInterface, loader: ClassLoader?) {
        val glass = Reflect.loadClass(GLASS_DRAWABLE, loader)
        glassBackground = Reflect.declaredField(glass, "backgroundDrawable")
        val element = Reflect.loadClass(FOLDER_ELEMENT, loader) ?: return
        val drawMethod = Reflect.declaredMethod(
            element, "drawBackground", Canvas::class.java, Drawable::class.java,
            Rect::class.java, Float::class.javaPrimitiveType!!,
        )
        Hooks.install(api, drawMethod, "launcher") { chain ->
            val radius = (Hooks.argOf(chain, 3) as? Float) ?: 0f
            draw(chain, Hooks.argOf(chain, 0) as? Canvas, radius, drawing.get()?.owner, clipped = true)
        }
    }

    /**
     * 翻页时宿主只平移页面、不重录显示列表，玻璃里的背景会被"焊"在文件夹上
     * （真机拖到一半时玻璃显示的仍是原位置的画面）。每次滚动回调把文件夹锚点
     * 标脏，强制下一帧重录，玻璃就能逐帧跟着背景走。
     */
    private fun installScrollInvalidate(api: XposedInterface, loader: ClassLoader?) {
        val paged = Reflect.loadClass("com.android.launcher3.PagedView", loader) ?: return
        val intType = Int::class.javaPrimitiveType!!
        val method = Reflect.declaredMethod(
            paged, "onScrollChanged", intType, intType, intType, intType,
        ) ?: return
        Hooks.install(api, method, "launcher") { chain ->
            val result = chain.proceed()
            try {
                var hits = 0
                for (entry in targets.entries.toList()) {
                    val view = entry.value.anchor?.get() ?: continue
                    view.invalidate()
                    hits++
                }
                if (hits > 0) Lg.hit("folder.scrollInvalidate")
            } catch (t: Throwable) {
                Lg.w("[launcher] scroll invalidate failed", t)
            }
            result
        }
    }

    private fun backdropBounds(drawable: Drawable, originBounds: Field?): Rect {
        val origin = Reflect.readField(originBounds, drawable) as? Rect
        return if (origin != null && !origin.isEmpty) origin else drawable.bounds
    }

    private fun prepare(
        bounds: Rect, scope: FolderDraw, target: Target, current: RenderEffect, mode: Int,
    ): Applied? {
        val snapshot = ConfigStore.current
        if (!snapshot.isSceneEnabled(Scene.FOLDER_ICON)) return null
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val shape = GlassGeometry.uniform(w, h, scope.radius.takeIf { it > 0f } ?: minOf(w, h) * 0.5f)
        if (!shape.isValid) return null
        val previous = target.applied
        val native = if (previous != null && current === previous.composed) previous.original else current
        // 只用自己的清晰壁纸位图；拿不到就回原生，不留半透明空洞。
        val wallpaper = WallpaperSource.from(scope.owner?.context) ?: return null
        val source: UniRenderSource = wallpaper
        val sourceKey = "wallpaper"
        if (previous != null && native === previous.original && mode == previous.mode &&
            previous.revision == snapshot.revision && previous.shape == shape &&
            previous.sourceKey == sourceKey
        ) return previous
        val density = scope.owner?.resources?.displayMetrics?.density
            ?: android.content.res.Resources.getSystem().displayMetrics.density
        val material = GlassRenderer.prepare(
            snapshot.material,
            shape,
            density,
            source,
            contentFallback = false,
        ) ?: return null
        // 不再替换宿主的 RenderEffect：保留原生效果做兜底，玻璃由 drawGlass 合成。
        if (!material.canDrawSource) return null
        return Applied(native, current, mode, snapshot.revision, shape, material, source, sourceKey)
    }

    private inline fun apply(
        drawable: Drawable, target: Target, effect: Applied, assign: () -> Any?,
    ): Any? {
        val previous = target.applied
        target.applied = effect
        val result = try {
            assign()
        } catch (t: Throwable) {
            target.applied = previous
            throw t
        }
        if (previous == null) {
            Lg.hit(
                "folder.backdrop",
                "source=wallpaper bounds=${drawable.bounds.toShortString()} mode=${effect.mode}",
            )
        }
        return result
    }

    fun onConfigChanged() {
        val backend = access ?: return
        val enabled = ConfigStore.current.isSceneEnabled(Scene.FOLDER_ICON)
        for ((drawable, target) in targets.entries.map { it.key to it.value }) {
            try {
                val state = target.applied
                if (!enabled && state != null) {
                    if (backend.effect.get(drawable) === state.composed && backend.mode.getInt(drawable) == state.mode) {
                        backend.setter.invoke(drawable, state.original, state.mode)
                    }
                    target.applied = null
                }
                drawable.invalidateSelf()
                target.owner?.get()?.invalidate()
            } catch (t: Throwable) {
                Lg.w("[launcher] could not restore folder backdrop", t)
            }
        }
    }

    fun draw(
        chain: XposedInterface.Chain, canvas: Canvas?, radius: Float, owner: View?, clipped: Boolean = false,
    ): Any? {
        if (canvas == null || !canvas.isHardwareAccelerated || access == null ||
            !ConfigStore.current.isSceneEnabled(Scene.FOLDER_ICON)
        ) return chain.proceed()
        val previous = drawing.get()
        drawing.set(FolderDraw(canvas, radius, owner, clipped))
        return try {
            chain.proceed()
        } finally {
            if (previous == null) drawing.remove() else drawing.set(previous)
        }
    }

    fun handles(drawable: Drawable): Boolean {
        if (access == null) return false
        if (drawable.javaClass.name == TYPE) return true
        return drawable.javaClass.name == GLASS_DRAWABLE &&
            (Reflect.readField(glassBackground, drawable) as? Drawable)?.javaClass?.name == TYPE
    }
    /**
     * 退出应用回到桌面时，桌面不会重录文件夹的显示列表，玻璃会停在动画中途的
     * 位置/缩放下（偶发）。在 onResume 与窗口重新拿到焦点时把锚点全部标脏，
     * 借一次重录把 uniform 刷成当前正确值。
     */
    private fun installResumeInvalidate(api: XposedInterface, loader: ClassLoader?) {
        for (name in listOf("com.android.launcher.Launcher", "com.android.launcher3.Launcher")) {
            val cls = Reflect.loadClass(name, loader) ?: continue
            val resume = Reflect.declaredMethod(cls, "onResume")
            Hooks.install(api, resume, "launcher") { chain ->
                val result = chain.proceed()
                invalidateAnchors("folder.resumeInvalidate")
                result
            }
            val focus = Reflect.declaredMethod(
                cls, "onWindowFocusChanged", Boolean::class.javaPrimitiveType!!,
            )
            Hooks.install(api, focus, "launcher") { chain ->
                val result = chain.proceed()
                if (Hooks.argOf(chain, 0) == true) invalidateAnchors("folder.focusInvalidate")
                result
            }
        }
    }

    private fun invalidateAnchors(key: String) {
        try {
            var n = 0
            for (entry in targets.entries.toList()) {
                val view = entry.value.anchor?.get() ?: continue
                view.invalidate()
                n++
            }
            if (n > 0) Lg.hit(key)
        } catch (t: Throwable) {
            Lg.w("[launcher] invalidate anchors failed", t)
        }
    }
}
