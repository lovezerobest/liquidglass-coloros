package com.liquidglass.systemui

import android.view.View
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import com.liquidglass.config.Scene
import com.liquidglass.config.MaterialConfig
import com.liquidglass.material.GlassBinder
import com.liquidglass.material.GlassGeometry
import kotlin.math.abs

/** 首版只处理完整磁贴底板；滑块和媒体卡不经过这里。 */
internal enum class QsSurfaceKind(val label: String) {
    TILE("tile"),
    CIRCLE("circle"),
    CAPSULE("capsule"),
}

internal data class QsSurface(
    val kind: QsSurfaceKind,
    val geometry: GlassGeometry,
)

/** 材质绑定到磁贴底板，图标和文字仍由宿主单独绘制。 */
object QsGlassController {

    fun trackBackground(background: View) {
        GlassBinder.track(background, Scene.QS_TILE, onDetach = QsNativeBackdrop::release) { view ->
            if (QsNativeBackdrop.usesNative(view)) null else geometry(view)
        }
    }

    /**
     * 磁贴使用清晰输入和窄边透镜；模糊由共享的官方 `blur` 链控制，
     * 半径与文件夹统一。色散在 186px 圆点上容易形成油膜彩边，首版关闭；
     * 覆盖度由适配层控制，避免盖住宿主状态色。
     */
    fun profile(config: MaterialConfig): MaterialConfig = config.copy(
        refractionWidth = minOf(config.refractionWidth, 0.12f),
        refractionStrength = minOf(config.refractionStrength, 0.70f),
        tintOpacity = minOf(config.tintOpacity, 0.10f),
        dispersion = 0f,
    )

    /**
     * 磁贴的形状由宿主决定，模块只负责读取，不能自己套比例。
     *
     * 依次尝试：`View.getOutline()` 的真实圆角 → 背景 `GradientDrawable` 的
     * `cornerRadius` → 兜底取圆形（半径 = 短边一半）。
     */
    internal fun geometry(view: View): GlassGeometry {
        return surface(view).geometry
    }

    internal fun surface(view: View, radiusOverride: Float? = null): QsSurface {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val radius = radiusOverride ?: hostRadius(view, w, h)
        return surfaceSize(w, h, radius)
    }

    internal fun surfaceSize(width: Float, height: Float, radius: Float): QsSurface {
        val w = width
        val h = height
        val shortSide = minOf(w, h)
        val radius = radius.coerceIn(0f, shortSide * 0.5f)
        val kind = when {
            w > 1f && h > 1f && abs(w - h) <= shortSide * 0.06f &&
                radius >= shortSide * 0.47f -> QsSurfaceKind.CIRCLE
            w > 1f && h > 1f && w >= h * 1.5f &&
                radius >= h * 0.42f -> QsSurfaceKind.CAPSULE
            else -> QsSurfaceKind.TILE
        }
        return QsSurface(kind, GlassGeometry.uniform(w, h, radius))
    }

    internal fun hostRadius(view: View, w: Float, h: Float): Float {
        try {
            // View.getOutline 是隐藏 API，走公开的 OutlineProvider。
            val provider = view.outlineProvider
            val outline = Outline()
            provider?.getOutline(view, outline)
            if (!outline.isEmpty && outline.radius > 0f) return outline.radius
        } catch (_: Throwable) {
        }
        val background = view.background
        if (background is GradientDrawable && background.cornerRadius > 0f) {
            return background.cornerRadius
        }
        return minOf(w, h) * 0.5f
    }
}
