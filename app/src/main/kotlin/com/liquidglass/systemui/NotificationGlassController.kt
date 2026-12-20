package com.liquidglass.systemui

import android.graphics.Canvas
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
import com.liquidglass.material.GlassGeometry
import com.liquidglass.material.GlassRenderer
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 通知栏普通通知卡片的玻璃底板。
 *
 * 目标机真实绘制链为：
 * NotificationBackgroundView.onDraw
 *   -> NotificationBackgroundViewExtImp.draw(Canvas, Drawable)
 *
 * ColorOS 固定走 mExt.draw，不调用 NotificationBackgroundView.draw。钩子从
 * ExtImp 取回 getBgView()，在原生背景 draw 返回后叠加模块材质；前景文字和图标
 * 由宿主继续绘制，不进入模块画布。
 */
internal object NotificationGlassController {
    private const val TAG = "notif"
    private const val GLASS_ALPHA = 144

    private val installed = AtomicBoolean(false)
    private val receiverLogged = AtomicBoolean(false)
    private val bindings = WeakHashMap<View, EffectState>()
    private val tracked = WeakHashMap<View, AttachCleanup>()
    private val headUpMethods = java.util.concurrent.ConcurrentHashMap<Class<*>, Method>()

    private var cornerRadiiField: Field? = null
    private var expandAnimationRunningField: Field? = null
    private var getBgViewMethod: Method? = null
    private var getActualWidthMethod: Method? = null
    private var getActualHeightMethod: Method? = null
    private var isAlignedToRightMethod: Method? = null
    private var rowType: Class<*>? = null
    private var rowExField: Field? = null
    private var summaryField: Field? = null
    private var parentRowField: Field? = null

    private class EffectState(
        val config: MaterialConfig,
        val geometry: GlassGeometry,
        val material: GlassRenderer.Material,
        val source: QsScreenSource,
    )

    private class AttachCleanup : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) {
            bindings.remove(v)
            tracked.remove(v)
            v.removeOnAttachStateChangeListener(this)
        }
    }

    fun install(
        api: XposedInterface,
        loader: ClassLoader?,
        suppliedLoaders: List<ClassLoader?> = listOf(loader),
    ): Boolean {
        if (installed.get()) return true
        val loaders = buildList {
            add(loader)
            addAll(suppliedLoaders)
            try {
                add(Thread.currentThread().contextClassLoader)
            } catch (_: Throwable) {
            }
            add(NotificationGlassController::class.java.classLoader)
            add(ClassLoader.getSystemClassLoader())
        }.filterNotNull().distinct()

        val background = Reflect.findClass(HostTargets.Notification.CLASS_BACKGROUND, loaders)
        val ext = Reflect.findClass(HostTargets.Notification.CLASS_EXT, loaders)
        val row = Reflect.findClass(HostTargets.Notification.CLASS_ROW, loaders)
        val drawMethod = Reflect.declaredMethod(
            ext,
            HostTargets.Notification.METHOD_DRAW,
            Canvas::class.java,
            Drawable::class.java,
        )
        val getBgView = Reflect.method(ext, HostTargets.Notification.METHOD_GET_BG_VIEW)
        val actualWidth = Reflect.method(
            background,
            HostTargets.Notification.METHOD_GET_ACTUAL_WIDTH,
        )
        val actualHeight = Reflect.method(
            background,
            HostTargets.Notification.METHOD_GET_ACTUAL_HEIGHT,
        )
        val alignedToRight = Reflect.method(
            background,
            HostTargets.Notification.METHOD_IS_ALIGNED_TO_RIGHT,
        )
        val radii = Reflect.declaredField(background, HostTargets.Notification.FIELD_CORNER_RADII)
        val expandAnimation = Reflect.declaredField(
            background,
            HostTargets.Notification.FIELD_EXPAND_ANIMATION_RUNNING,
        )
        val rowEx = Reflect.declaredField(row, HostTargets.Notification.FIELD_ROW_EX)
        val summary = Reflect.declaredField(row, HostTargets.Notification.FIELD_IS_SUMMARY)
        val parentRow = Reflect.declaredField(row, HostTargets.Notification.FIELD_PARENT_ROW)

        if (drawMethod == null || getBgView == null || actualWidth == null || actualHeight == null ||
            alignedToRight == null || radii == null ||
            expandAnimation == null || rowEx == null || summary == null || parentRow == null
        ) {
            Lg.w(
                "[$TAG] signature unavailable draw=$drawMethod radii=$radii " +
                    "getBg=$getBgView actualWidth=$actualWidth " +
                    "actualHeight=$actualHeight alignedRight=$alignedToRight " +
                    "expand=$expandAnimation rowEx=$rowEx summary=$summary parent=$parentRow",
            )
            return false
        }

        synchronized(this) {
            if (installed.get()) return true
            cornerRadiiField = radii
            expandAnimationRunningField = expandAnimation
            getBgViewMethod = getBgView
            getActualWidthMethod = actualWidth
            getActualHeightMethod = actualHeight
            isAlignedToRightMethod = alignedToRight
            rowType = row
            rowExField = rowEx
            summaryField = summary
            parentRowField = parentRow
            val ok = Hooks.install(api, drawMethod, TAG) { chain ->
                val result = chain.proceed()
                try {
                    val target = Hooks.thisOf(chain)
                    val canvas = Hooks.argOf(chain, 0) as? Canvas
                    val drawable = Hooks.argOf(chain, 1) as? Drawable
                    // Some ColorOS builds dispatch this slot on NotificationBackgroundView
                    // itself; others land on ExtImp. Accept both without forcing a cast.
                    val view = target as? View
                        ?: Reflect.invoke(getBgViewMethod, target) as? View
                    if (view != null && canvas != null && drawable != null) {
                        if (receiverLogged.compareAndSet(false, true)) {
                            Lg.i(
                                "[$TAG] receiver=${target?.javaClass?.name} " +
                                    "view=${view.javaClass.name}",
                            )
                        }
                        draw(view, canvas)
                    }
                } catch (t: Throwable) {
                    Lg.w("[$TAG] draw failed; native background retained", t)
                }
                result
            }
            installed.set(ok)
            if (ok) {
                Lg.i(
                    "[$TAG] signature resolved ${HostTargets.Notification.CLASS_EXT}" +
                        "#draw(Canvas, Drawable) via getBgView()",
                )
                Lg.i("[$TAG] hook target ${Reflect.sig(drawMethod)}")
                GlassBinder.markSceneInstalled(Scene.NOTIFICATION)
            }
            return ok
        }
    }

    fun onConfigChanged() {
        val enabled = ConfigStore.current.isSceneEnabled(Scene.NOTIFICATION)
        if (!enabled) bindings.clear()
        tracked.keys.toList().forEach { view ->
            try {
                view.invalidate()
            } catch (_: Throwable) {
            }
        }
    }

    private fun draw(view: View, canvas: Canvas) {
        if (!ConfigStore.current.isSceneEnabled(Scene.NOTIFICATION) ||
            !canvas.isHardwareAccelerated ||
            !view.isAttachedToWindow ||
            !view.isShown
        ) return

        val row = findRow(view) ?: run {
            Lg.hit("$TAG.skip", "reason=row")
            return
        }
        if (Reflect.readField(summaryField, row) as? Boolean == true ||
            Reflect.readField(parentRowField, row) != null
        ) {
            Lg.hit("$TAG.skip", "reason=group")
            return
        }
        if (isHeadsUp(row)) {
            Lg.hit("$TAG.skip", "reason=heads-up")
            return
        }

        val bounds = visibleBounds(view) ?: run {
            Lg.hit("$TAG.skip", "reason=bounds")
            return
        }

        val geometry = geometry(view, bounds) ?: run {
            Lg.hit("$TAG.skip", "reason=geometry")
            return
        }
        val config = QsGlassController.profile(ConfigStore.current.material)
        val source = QsScreenSource.from(view.context)
        source.refresh(view)
        source.updateOrigin(bounds, view)

        val previous = bindings[view]
        val state = if (previous != null &&
            previous.config == config &&
            previous.geometry == geometry
        ) {
            previous
        } else {
            val material = GlassRenderer.prepare(
                config,
                geometry,
                view.resources.displayMetrics.density,
                source,
                contentFallback = false,
            ) ?: return
            if (!material.canDrawSource) return
            material.setGlassAlpha(GLASS_ALPHA)
            EffectState(config, geometry, material, source).also {
                bindings[view] = it
                track(view)
                Lg.hit(
                    "$TAG.backdrop",
                    "owner=${view.javaClass.simpleName} size=${bounds.width()}x${bounds.height()} " +
                        "bounds=${bounds.toShortString()} radius=${geometry.topLeft.toInt()} " +
                        "blur=${config.blurRadius}",
                )
            }
        }

        val save = canvas.save()
        try {
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            if (state.material.drawGlass(canvas, state.source, "$TAG.glass")) {
                state.material.drawHighlight(canvas, 0f, 0f, view.alpha)
                Lg.hit(
                    "$TAG.glass",
                    "size=${bounds.width()}x${bounds.height()} generation=${state.source.generation} " +
                        "radius=${geometry.topLeft.toInt()}",
                )
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    private fun visibleBounds(view: View): Rect? {
        val width = (Reflect.invoke(getActualWidthMethod, view) as? Number)?.toInt() ?: view.width
        val height = (Reflect.invoke(getActualHeightMethod, view) as? Number)?.toInt() ?: view.height
        if (width <= 24 || height <= 24) return null
        val hostWidth = view.width.coerceAtLeast(width)
        val expanding = Reflect.readField(expandAnimationRunningField, view) as? Boolean ?: false
        val alignedRight = Reflect.invoke(isAlignedToRightMethod, view) as? Boolean ?: false
        val left = when {
            expanding -> ((hostWidth - width) / 2f).toInt()
            alignedRight -> hostWidth - width
            else -> 0
        }
        return Rect(left, 0, left + width, height)
    }

    private fun geometry(view: View, bounds: Rect): GlassGeometry? {
        val radii = cornerRadiiField?.let { Reflect.readField(it, view) as? FloatArray }
        if (radii == null || radii.size < 8) return null
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        if (width <= 1f || height <= 1f) return null
        fun safe(index: Int): Float {
            val value = radii[index]
            return if (value.isFinite() && value > 0f) value else 0f
        }
        return GlassGeometry(
            width = width,
            height = height,
            topLeft = safe(0),
            topRight = safe(2),
            bottomRight = safe(4),
            bottomLeft = safe(6),
        )
    }

    private fun findRow(view: View): View? {
        var current = view.parent as? View
        val type = rowType ?: return null
        repeat(8) {
            val candidate = current ?: return null
            if (type.isInstance(candidate)) return candidate
            current = candidate.parent as? View
        }
        return null
    }

    private fun isHeadsUp(row: View): Boolean {
        val rowEx = Reflect.readField(rowExField, row) ?: return true
        val type = rowEx.javaClass
        val method = headUpMethods[type] ?: Reflect.declaredMethod(
            type,
            HostTargets.Notification.METHOD_IS_HEADS_UP,
        )?.also { headUpMethods[type] = it } ?: return true
        return Reflect.invoke(method, rowEx) as? Boolean ?: true
    }

    private fun track(view: View) {
        if (tracked.containsKey(view)) return
        val cleanup = AttachCleanup()
        tracked[view] = cleanup
        view.addOnAttachStateChangeListener(cleanup)
    }
}
