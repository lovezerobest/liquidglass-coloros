package com.liquidglass.settings.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.View
import com.liquidglass.R
import com.liquidglass.config.MaterialConfig
import com.liquidglass.material.GlassGeometry
import com.liquidglass.material.GlassRenderer
import kotlin.math.ceil
import kotlin.math.min

enum class PreviewScene { CONTROL_CENTER, NOTIFICATION, FOLDER }

/** 使用实际材质渲染示例壁纸。 */
class GlassPreviewView(context: Context) : View(context) {
    var material: MaterialConfig = MaterialConfig.DEFAULT
        set(value) {
            if (field == value) return
            field = value
            samples.clear()
            invalidate()
        }
    var scene: PreviewScene = PreviewScene.CONTROL_CENTER
        set(value) { field = value; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val path = Path()
    private data class Sample(val node: RenderNode, val glass: GlassRenderer.Material)

    private val samples = mutableMapOf<RectF, Sample?>()

    init {
        contentDescription = context.getString(R.string.live_preview)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        samples.clear()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        drawWallpaper(canvas)
        drawTime(canvas)
        when (scene) {
            PreviewScene.CONTROL_CENTER -> drawControlCenter(canvas)
            PreviewScene.NOTIFICATION -> drawNotification(canvas)
            PreviewScene.FOLDER -> drawFolder(canvas)
        }
    }

    private fun drawWallpaper(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(Color.rgb(100, 163, 219), Color.rgb(166, 147, 202), Color.rgb(238, 165, 157)),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        blob(canvas, width * .18f, height * .74f, width * .42f, Color.rgb(86, 195, 196), .74f)
        blob(canvas, width * .84f, height * .32f, width * .34f, Color.rgb(255, 211, 157), .65f)
        blob(canvas, width * .70f, height * .92f, width * .36f, Color.rgb(205, 109, 157), .46f)
    }

    private fun blob(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int, alpha: Float) {
        paint.shader = RadialGradient(
            x, y, radius,
            intArrayOf(withAlpha(color, alpha), withAlpha(color, 0f)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(x, y, radius, paint)
        paint.shader = null
    }

    private fun drawTime(canvas: Canvas) {
        text(canvas, context.getString(R.string.preview_time), dp(18), dp(18), 22f, Color.WHITE, bold = true)
        text(canvas, context.getString(R.string.preview_date), dp(19), dp(38), 9.5f, withAlpha(Color.WHITE, .82f))
        stroke.color = withAlpha(Color.WHITE, .85f)
        stroke.strokeWidth = dp(1.2f)
        stroke.strokeCap = Paint.Cap.ROUND
        val x = width - dp(55)
        val y = dp(24)
        for (i in 0 until 4) {
            val h = dp(3f + i * 1.3f)
            canvas.drawLine(x + dp(i * 3f), y + dp(7) - h, x + dp(i * 3f), y + dp(7), stroke)
        }
        rect.set(width - dp(35), y, width - dp(17), y + dp(9))
        stroke.style = Paint.Style.STROKE
        canvas.drawRoundRect(rect, dp(2), dp(2), stroke)
        paint.shader = null
        paint.color = withAlpha(Color.WHITE, .85f)
        canvas.drawRoundRect(RectF(rect.left + dp(1.5f), rect.top + dp(1.5f), rect.right - dp(4), rect.bottom - dp(1.5f)), dp(1), dp(1), paint)
        canvas.drawLine(rect.right + dp(1), rect.top + dp(3), rect.right + dp(1), rect.bottom - dp(3), stroke)
    }

    private fun drawControlCenter(canvas: Canvas) {
        val gap = dp(10)
        val available = width - dp(32)
        val tile = (available - gap * 3) / 4f
        val top = dp(61)
        for (i in 0 until 4) {
            val left = dp(16) + i * (tile + gap)
            rect.set(left, top, left + tile, top + tile)
            glass(canvas, rect, min(dp(material.cornerRadius), tile * .32f))
            when (i) {
                0 -> wifiGlyph(canvas, rect.centerX(), rect.centerY(), tile * .25f)
                1 -> bluetoothGlyph(canvas, rect.centerX(), rect.centerY(), tile * .27f)
                2 -> airplaneGlyph(canvas, rect.centerX(), rect.centerY(), tile * .28f)
                else -> flashlightGlyph(canvas, rect.centerX(), rect.centerY(), tile * .25f)
            }
        }

        val wideTop = top + tile + dp(12)
        val wideHeight = dp(42)
        rect.set(dp(16), wideTop, width - dp(16), wideTop + wideHeight)
        glass(canvas, rect, dp(21))
        text(canvas, context.getString(R.string.preview_brightness), rect.left + dp(16), rect.top + dp(15), 10f, withAlpha(Color.WHITE, .88f), bold = true)
        val lineY = rect.top + dp(28)
        stroke.strokeWidth = dp(3)
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = withAlpha(Color.WHITE, .32f)
        canvas.drawLine(rect.left + dp(54), lineY, rect.right - dp(16), lineY, stroke)
        stroke.color = withAlpha(Color.WHITE, .95f)
        canvas.drawLine(rect.left + dp(54), lineY, rect.left + dp(54) + (rect.width() - dp(70)) * .68f, lineY, stroke)
        paint.color = Color.WHITE
        canvas.drawCircle(rect.left + dp(54) + (rect.width() - dp(70)) * .68f, lineY, dp(4), paint)
    }

    private fun drawNotification(canvas: Canvas) {
        val left = dp(16)
        val right = width - dp(16)
        val top = dp(66)
        val cardHeight = dp(96)
        rect.set(left, top, right, top + cardHeight)
        glass(canvas, rect, dp(material.cornerRadius))

        val iconSize = dp(38)
        val iconLeft = left + dp(14)
        val iconTop = top + dp(16)
        val iconRect = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
        paint.color = Color.rgb(64, 132, 246)
        canvas.drawRoundRect(iconRect, dp(11), dp(11), paint)
        stroke.color = withAlpha(Color.WHITE, .95f)
        stroke.strokeWidth = dp(1.8f)
        stroke.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(iconRect.centerX(), iconRect.centerY(), iconSize * .18f, stroke)

        val textLeft = iconRect.right + dp(12)
        text(
            canvas,
            context.getString(R.string.preview_notification_title),
            textLeft,
            top + dp(32),
            12f,
            Color.WHITE,
            bold = true,
        )
        text(
            canvas,
            context.getString(R.string.preview_notification_body),
            textLeft,
            top + dp(51),
            9.5f,
            withAlpha(Color.WHITE, .82f),
        )
        val lineY = top + dp(68)
        stroke.color = withAlpha(Color.WHITE, .24f)
        stroke.strokeWidth = dp(1f)
        canvas.drawLine(left + dp(14), lineY, right - dp(14), lineY, stroke)
        text(
            canvas,
            context.getString(R.string.preview_notification_secondary),
            left + dp(14),
            top + dp(86),
            9f,
            withAlpha(Color.WHITE, .78f),
        )

        val secondTop = top + cardHeight + dp(12)
        val secondHeight = dp(48)
        rect.set(left + dp(24), secondTop, right, secondTop + secondHeight)
        glass(canvas, rect, dp(material.cornerRadius).coerceAtMost(dp(22)))
        val smallIcon = dp(24)
        val smallLeft = rect.left + dp(12)
        val smallTop = rect.centerY() - smallIcon / 2f
        paint.color = Color.rgb(76, 190, 122)
        canvas.drawRoundRect(
            RectF(smallLeft, smallTop, smallLeft + smallIcon, smallTop + smallIcon),
            dp(7),
            dp(7),
            paint,
        )
        text(
            canvas,
            context.getString(R.string.preview_notification_compact),
            smallLeft + smallIcon + dp(10),
            rect.centerY() + dp(3),
            9f,
            withAlpha(Color.WHITE, .86f),
        )
    }

    private fun drawFolder(canvas: Canvas) {
        val side = min(width * .54f, dp(142))
        val left = (width - side) / 2f
        val top = dp(57)
        rect.set(left, top, left + side, top + side)
        glass(canvas, rect, dp(material.cornerRadius))

        val inset = side * .15f
        val gridGap = side * .085f
        val icon = (side - inset * 2 - gridGap * 2) / 3f
        val colors = intArrayOf(
            Color.rgb(70, 154, 246), Color.rgb(83, 199, 114), Color.rgb(255, 190, 65),
            Color.rgb(239, 103, 112), Color.rgb(143, 115, 222), Color.rgb(72, 188, 198),
            Color.rgb(242, 143, 75), Color.rgb(100, 128, 218), Color.rgb(228, 112, 174),
        )
        for (i in 0 until 9) {
            val x = rect.left + inset + (i % 3) * (icon + gridGap)
            val y = rect.top + inset + (i / 3) * (icon + gridGap)
            val iconRect = RectF(x, y, x + icon, y + icon)
            paint.color = colors[i]
            canvas.drawRoundRect(iconRect, icon * .28f, icon * .28f, paint)
            drawAppGlyph(canvas, iconRect, i)
        }
        text(canvas, context.getString(R.string.preview_folder_name), 0f, rect.bottom + dp(18), 10f, withAlpha(Color.WHITE, .88f), center = true)
    }

    private fun glass(canvas: Canvas, bounds: RectF, radius: Float) {
        if (!canvas.isHardwareAccelerated || bounds.isEmpty) return
        val r = min(radius, min(bounds.width(), bounds.height()) * .42f)
        val key = RectF(bounds)
        if (key !in samples) samples[key] = recordSample(key, r)
        val sample = samples[key] ?: return
        val save = canvas.save()
        try {
            canvas.translate(bounds.left, bounds.top)
            sample.glass.clip(canvas)
            canvas.drawRenderNode(sample.node)
        } finally {
            canvas.restoreToCount(save)
        }
        sample.glass.drawHighlight(canvas, bounds.left, bounds.top)
    }

    private fun recordSample(bounds: RectF, radius: Float): Sample? {
        val geometry = GlassGeometry.uniform(bounds.width(), bounds.height(), radius)
        val glass = GlassRenderer.prepare(material, geometry, resources.displayMetrics.density) ?: return null
        val node = RenderNode("Glass preview").apply {
            setPosition(0, 0, ceil(geometry.width).toInt(), ceil(geometry.height).toInt())
            setRenderEffect(glass.effect)
        }
        val recording = node.beginRecording()
        try {
            recording.translate(-bounds.left, -bounds.top)
            drawWallpaper(recording)
        } finally {
            node.endRecording()
        }
        return Sample(node, glass)
    }

    private fun wifiGlyph(canvas: Canvas, x: Float, y: Float, size: Float) {
        stroke.color = withAlpha(Color.WHITE, .96f)
        stroke.strokeWidth = dp(1.8f)
        stroke.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 3) {
            val r = size * (.45f + i * .30f)
            rect.set(x - r, y - r * .30f, x + r, y + r * 1.25f)
            canvas.drawArc(rect, 220f, 100f, false, stroke)
        }
        paint.color = Color.WHITE
        canvas.drawCircle(x, y + size * .65f, dp(1.8f), paint)
    }

    private fun bluetoothGlyph(canvas: Canvas, x: Float, y: Float, size: Float) {
        stroke.color = withAlpha(Color.WHITE, .96f)
        stroke.strokeWidth = dp(1.8f)
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(x - size * .42f, y - size * .50f)
        path.lineTo(x + size * .42f, y + size * .42f)
        path.lineTo(x, y + size * .82f)
        path.lineTo(x, y - size * .82f)
        path.lineTo(x + size * .42f, y - size * .42f)
        path.lineTo(x - size * .42f, y + size * .50f)
        canvas.drawPath(path, stroke)
    }

    private fun airplaneGlyph(canvas: Canvas, x: Float, y: Float, size: Float) {
        paint.color = withAlpha(Color.WHITE, .96f)
        path.reset()
        path.moveTo(x, y - size)
        path.lineTo(x + size * .18f, y - size * .18f)
        path.lineTo(x + size, y + size * .28f)
        path.lineTo(x + size, y + size * .50f)
        path.lineTo(x + size * .16f, y + size * .20f)
        path.lineTo(x + size * .12f, y + size * .68f)
        path.lineTo(x + size * .38f, y + size * .90f)
        path.lineTo(x + size * .38f, y + size)
        path.lineTo(x, y + size * .82f)
        path.lineTo(x - size * .38f, y + size)
        path.lineTo(x - size * .38f, y + size * .90f)
        path.lineTo(x - size * .12f, y + size * .68f)
        path.lineTo(x - size * .16f, y + size * .20f)
        path.lineTo(x - size, y + size * .50f)
        path.lineTo(x - size, y + size * .28f)
        path.lineTo(x - size * .18f, y - size * .18f)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun flashlightGlyph(canvas: Canvas, x: Float, y: Float, size: Float) {
        paint.color = withAlpha(Color.WHITE, .96f)
        path.reset()
        path.moveTo(x - size * .50f, y - size * .72f)
        path.lineTo(x + size * .50f, y - size * .72f)
        path.lineTo(x + size * .28f, y - size * .12f)
        path.lineTo(x + size * .28f, y + size * .80f)
        path.lineTo(x - size * .28f, y + size * .80f)
        path.lineTo(x - size * .28f, y - size * .12f)
        path.close()
        canvas.drawPath(path, paint)
        paint.color = withAlpha(Color.rgb(112, 139, 175), .75f)
        canvas.drawCircle(x, y + size * .15f, size * .12f, paint)
    }

    private fun drawAppGlyph(canvas: Canvas, bounds: RectF, index: Int) {
        val x = bounds.centerX()
        val y = bounds.centerY()
        val s = bounds.width()
        stroke.color = withAlpha(Color.WHITE, .94f)
        stroke.strokeWidth = dp(1.2f)
        paint.color = withAlpha(Color.WHITE, .94f)
        when (index % 3) {
            0 -> canvas.drawCircle(x, y, s * .20f, stroke)
            1 -> canvas.drawRoundRect(RectF(x - s * .19f, y - s * .19f, x + s * .19f, y + s * .19f), s * .06f, s * .06f, stroke)
            else -> {
                path.reset()
                path.moveTo(x, y - s * .22f)
                path.lineTo(x + s * .21f, y + s * .18f)
                path.lineTo(x - s * .21f, y + s * .18f)
                path.close()
                canvas.drawPath(path, stroke)
            }
        }
    }

    private fun text(canvas: Canvas, value: String, x: Float, y: Float, sizeSp: Float, color: Int, bold: Boolean = false, center: Boolean = false) {
        paint.shader = null
        paint.color = color
        paint.textSize = sizeSp * resources.displayMetrics.scaledDensity
        paint.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        paint.typeface = android.graphics.Typeface.create("sans-serif${if (bold) "-medium" else ""}", android.graphics.Typeface.NORMAL)
        paint.isFakeBoldText = bold
        canvas.drawText(value, if (center) width / 2f else x, y, paint)
        paint.isFakeBoldText = false
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun dp(value: Int): Float = context.dpf(value.toFloat())
    private fun dp(value: Float): Float = context.dpf(value)
}
