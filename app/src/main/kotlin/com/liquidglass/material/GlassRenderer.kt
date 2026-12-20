package com.liquidglass.material

import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.os.Build
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kyant.backdrop.asAndroidRuntimeShader
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.liquidglass.config.MaterialConfig
import com.liquidglass.diag.Lg
import kotlin.math.ceil

/** 通过 Backdrop 官方库生成 Android RenderEffect，并在宿主画布上合成高光。 */
object GlassRenderer {
    internal fun prepare(
        config: MaterialConfig,
        geometry: GlassGeometry,
        density: Float,
        source: UniRenderSource? = null,
        contentFallback: Boolean = true,
    ): Material? {
        if (!isSupported() || !geometry.isValid) return null
        if (source == null && !contentFallback) {
            Lg.hit("material.uniRenderUnavailable", "host backdrop bridge was not resolved")
            return null
        }
        val material = build(config, geometry, density, source)
        if (material?.effect != null || source == null) return material
        if (!contentFallback) {
            Lg.hit("material.uniRenderReject", "source=${source.describe()}; keeping host effect")
            return null
        }
        // 宿主背景位图没能接上（空图/字段变了）时退回 content 输入，至少保留模糊与染色。
        Lg.hit("material.uniRenderFallback", "source=${source.describe()} usable=${source.isUsable}")
        return build(config, geometry, density, null)
    }

    private fun build(
        config: MaterialConfig,
        geometry: GlassGeometry,
        density: Float,
        source: UniRenderSource?,
    ): Material? = try {
        val radii = GlassGeometry.clampRadii(geometry.cornerRadii(), geometry.width, geometry.height)
        val shape = AbsoluteRoundedCornerShape(
            topLeft = CornerSize(radii[0]),
            topRight = CornerSize(radii[1]),
            bottomRight = CornerSize(radii[2]),
            bottomLeft = CornerSize(radii[3]),
        )
        val bounds = RectF(0f, 0f, geometry.width, geometry.height)
        val outline = Path().apply {
            addRoundRect(bounds, FloatArray(8) { radii[it / 2] }, Path.Direction.CW)
        }
        var material: Material? = null
        CanvasDrawScope().draw(
            Density(density), LayoutDirection.Ltr, ComposeCanvas(Canvas()),
            Size(geometry.width, geometry.height),
        ) {
                val scope = AndroidBackdropScope.create(shape, this)
                val tint = config.tintOpacity
                scope.colorControls(
                    brightness = tint / 2f,
                    contrast = 1f - tint,
                    saturation = config.vibrancy,
                )
                scope.blur(config.blurRadius)
                // 宿主采样节点有固定尺寸，折射坐标以节点左上角对齐。
                scope.padding = 0f
                val band = geometry.refractionHeightPx(config, density)
                val amount = geometry.refractionAmountPx(config, density)
                scope.lens(
                    band, amount,
                    depthEffect = config.depthEffect,
                    chromaticAberration = config.dispersion > 0.5f,
                )
                val effect = scope.renderEffect?.asAndroidRenderEffect()
                val sourceNode = if (source != null && effect != null) {
                    RenderNode("LiquidGlass").apply {
                        setPosition(0, 0, ceil(geometry.width).toInt(), ceil(geometry.height).toInt())
                        setClipToBounds(true)
                        if (!setRenderEffect(effect)) {
                            throw IllegalStateException("RenderNode.setRenderEffect failed")
                        }
                    }
                } else null
                if (source == null || sourceNode != null) {
                    val highlight = if (config.highlight > 0f) {
                        val highlightStyle = Highlight.Default.style
                        val shader = with(highlightStyle) { createShader(shape, scope) }?.asAndroidRuntimeShader()
                        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.style = Paint.Style.STROKE
                            color = Color.WHITE
                            alpha = (highlightStyle.color.alpha * 255f).toInt()
                            strokeWidth = ceil(Highlight.Default.width.toPx().coerceAtMost(size.minDimension / 2f)) * 2f
                            maskFilter = BlurMaskFilter(Highlight.Default.blurRadius.toPx(), BlurMaskFilter.Blur.NORMAL)
                            this.shader = shader
                        }
                        HighlightLayer(bounds, outline, stroke, config.highlight)
                    } else null
                    material = Material(
                        effect, outline, highlight, sourceNode,
                        geometry.width, geometry.height, band, amount, config.blurRadius,
                    )
                    if (source != null) {
                        Lg.hit(
                            "material.uniRender",
                            "source=${source.describe()} blur=${config.blurRadius} chain=colorControls+blur+lens",
                        )
                    }
                }
        }
        material
    } catch (t: Throwable) {
        Lg.w("[material] Backdrop setup failed", t)
        null
    }

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    internal class Material(
        val effect: RenderEffect?,
        private val outline: Path,
        private val highlight: HighlightLayer?,
        private val sourceNode: RenderNode? = null,
        private val width: Float = 0f,
        private val height: Float = 0f,
        private val band: Float = 0f,
        private val amount: Float = 0f,
        private val blurRadius: Float = 0f,
    ) {

        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val canDrawSource: Boolean
            get() = sourceNode != null && width > 0f && height > 0f

        fun setGlassAlpha(alpha: Int) {
            sourceNode?.setAlpha(alpha.coerceIn(0, 255) / 255f)
        }

        fun clip(canvas: Canvas) {
            canvas.clipPath(outline)
        }

        /** 在画布上画一层玻璃；坐标用底板局部坐标（0..w, 0..h）。 */
        fun drawGlass(
            canvas: Canvas,
            source: UniRenderSource?,
            logKey: String = "folder.glass",
        ): Boolean {
            val node = sourceNode ?: return false
            if (!canvas.isHardwareAccelerated || source == null || !source.isUsable) return false
            val recording = try {
                node.beginRecording()
            } catch (t: Throwable) {
                Lg.w("[material] node record start failed", t)
                return false
            }
            var drawn = false
            try {
                drawn = source.drawBackground(recording, width, height, backgroundPaint)
            } catch (t: Throwable) {
                Lg.w("[material] background draw failed", t)
            } finally {
                try {
                    node.endRecording()
                } catch (t: Throwable) {
                    Lg.w("[material] node record end failed", t)
                    drawn = false
                }
            }
            if (!drawn) return false
            val save = canvas.save()
            val ok = try {
                canvas.clipPath(outline)
                canvas.drawRenderNode(node)
                true
            } catch (t: Throwable) {
                Lg.w("[material] node draw failed", t)
                false
            } finally {
                canvas.restoreToCount(save)
            }
            if (ok) {
                Lg.hit(
                    logKey,
                    "size=${width.toInt()}x${height.toInt()} band=${band.toInt()}px " +
                        "amount=${amount.toInt()}px blur=${blurRadius}",
                )
            }
            return ok
        }

        fun drawHighlight(canvas: Canvas, left: Float, top: Float, alpha: Float = 1f) {
            highlight?.draw(canvas, left, top, alpha)
        }
    }

    internal class HighlightLayer(
        private val bounds: RectF, private val path: Path, private val stroke: Paint, private val alpha: Float,
    ) {
        private val composite = Paint().apply { blendMode = BlendMode.PLUS }

        fun draw(canvas: Canvas, left: Float, top: Float, opacity: Float) {
            if (!canvas.isHardwareAccelerated || opacity <= 0f) return
            val save = canvas.save()
            try {
                canvas.translate(left, top)
                composite.alpha = (255f * alpha * opacity).toInt().coerceIn(0, 255)
                canvas.saveLayer(bounds, composite)
                canvas.clipPath(path)
                canvas.drawPath(path, stroke)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }
}
