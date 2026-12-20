package com.liquidglass.settings.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.liquidglass.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class PageLayout(val view: ScrollView, val content: LinearLayout)

fun pageLayout(context: Context, title: String, subtitle: String): PageLayout {
    val content = verticalLayout(context).apply {
        setPadding(context.dp(20), context.dp(18), context.dp(20), context.dp(32))
    }
    content.add(textView(context, title, 34f, AppleColors.LABEL, medium = true).apply {
        letterSpacing = -0.025f
    })
    content.add(textView(context, subtitle, 15f, AppleColors.SECONDARY), top = context.dp(8), bottom = context.dp(24))
    val scroll = ScrollView(context).apply {
        isFillViewport = true
        clipToPadding = false
        isVerticalScrollBarEnabled = false
        addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    return PageLayout(scroll, content)
}

enum class Glyph { DROP, HOME, TUNE, SETTINGS, GRID, BELL, FOLDER, SHIELD, INFO, CHEVRON, SYNC, BOOK, RESET }

class GlyphView(context: Context, private val glyph: Glyph) : View(context) {
    var glyphColor: Int = AppleColors.BLUE
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = min(width, height) / 24f
        canvas.save()
        canvas.translate((width - 24f * scale) / 2f, (height - 24f * scale) / 2f)
        canvas.scale(scale, scale)
        paint.color = glyphColor
        paint.strokeWidth = 1.8f * scale / scale
        paint.style = Paint.Style.STROKE
        path.reset()
        when (glyph) {
            Glyph.DROP -> {
                path.moveTo(12f, 3f); path.cubicTo(12f, 3f, 5f, 10f, 5f, 15f)
                path.cubicTo(5f, 19f, 8f, 21f, 12f, 21f)
                path.cubicTo(16f, 21f, 19f, 19f, 19f, 15f)
                path.cubicTo(19f, 10f, 12f, 3f, 12f, 3f); path.close()
            }
            Glyph.HOME -> {
                path.moveTo(3f, 11f); path.lineTo(12f, 3f); path.lineTo(21f, 11f)
                path.moveTo(5.5f, 9.5f); path.lineTo(5.5f, 20f); path.lineTo(18.5f, 20f); path.lineTo(18.5f, 9.5f)
                path.moveTo(9.5f, 20f); path.lineTo(9.5f, 14f); path.lineTo(14.5f, 14f); path.lineTo(14.5f, 20f)
            }
            Glyph.TUNE -> {
                path.moveTo(4f, 6f); path.lineTo(20f, 6f); path.moveTo(4f, 12f); path.lineTo(20f, 12f); path.moveTo(4f, 18f); path.lineTo(20f, 18f)
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(9f, 6f, 2.2f, paint); canvas.drawCircle(15f, 12f, 2.2f, paint); canvas.drawCircle(8f, 18f, 2.2f, paint)
                path.reset()
            }
            Glyph.SETTINGS -> {
                rect.set(8f, 8f, 16f, 16f); canvas.drawArc(rect, 0f, 360f, false, paint)
                for (i in 0 until 8) {
                    val angle = Math.toRadians((i * 45).toDouble())
                    val x1 = 12f + cos(angle).toFloat() * 6f; val y1 = 12f + sin(angle).toFloat() * 6f
                    val x2 = 12f + cos(angle).toFloat() * 9f; val y2 = 12f + sin(angle).toFloat() * 9f
                    canvas.drawLine(x1, y1, x2, y2, paint)
                }
                rect.set(10.5f, 10.5f, 13.5f, 13.5f); canvas.drawArc(rect, 0f, 360f, false, paint)
            }
            Glyph.GRID -> {
                for (y in arrayOf(4f, 13f)) for (x in arrayOf(4f, 13f)) {
                    rect.set(x, y, x + 7f, y + 7f); canvas.drawRoundRect(rect, 2f, 2f, paint)
                }
            }
            Glyph.BELL -> {
                path.moveTo(6f, 17f); path.quadTo(8f, 15.5f, 8f, 11f)
                path.cubicTo(8f, 7f, 9.5f, 5f, 12f, 5f)
                path.cubicTo(14.5f, 5f, 16f, 7f, 16f, 11f)
                path.quadTo(16f, 15.5f, 18f, 17f); path.close()
                path.moveTo(10f, 20f); path.quadTo(12f, 21.5f, 14f, 20f)
            }
            Glyph.FOLDER -> {
                path.moveTo(3f, 7f); path.quadTo(3f, 5f, 5f, 5f); path.lineTo(9f, 5f); path.lineTo(11f, 8f)
                path.lineTo(19f, 8f); path.quadTo(21f, 8f, 21f, 10f); path.lineTo(21f, 18f)
                path.quadTo(21f, 20f, 19f, 20f); path.lineTo(5f, 20f); path.quadTo(3f, 20f, 3f, 18f); path.close()
            }
            Glyph.SHIELD -> {
                path.moveTo(12f, 3f); path.lineTo(20f, 6f); path.lineTo(19f, 13f)
                path.cubicTo(18f, 18f, 14f, 20f, 12f, 21f); path.cubicTo(10f, 20f, 6f, 18f, 5f, 13f)
                path.lineTo(4f, 6f); path.close(); path.moveTo(8.5f, 12f); path.lineTo(11f, 14.5f); path.lineTo(16f, 9f)
            }
            Glyph.INFO -> {
                rect.set(3f, 3f, 21f, 21f); canvas.drawArc(rect, 0f, 360f, false, paint)
                canvas.drawLine(12f, 10.5f, 12f, 17f, paint)
                paint.style = Paint.Style.FILL; canvas.drawCircle(12f, 7.5f, 1f, paint); path.reset()
            }
            Glyph.CHEVRON -> { path.moveTo(9f, 5f); path.lineTo(16f, 12f); path.lineTo(9f, 19f) }
            Glyph.SYNC, Glyph.RESET -> {
                rect.set(4f, 4f, 20f, 20f); canvas.drawArc(rect, 35f, 285f, false, paint)
                path.moveTo(18f, 3f); path.lineTo(20f, 7f); path.lineTo(16f, 8f)
            }
            Glyph.BOOK -> {
                path.moveTo(4f, 5f); path.quadTo(8f, 4f, 12f, 7f); path.quadTo(16f, 4f, 20f, 5f)
                path.lineTo(20f, 19f); path.quadTo(16f, 18f, 12f, 20f); path.quadTo(8f, 18f, 4f, 19f); path.close()
                path.moveTo(12f, 7f); path.lineTo(12f, 20f)
            }
        }
        if (!path.isEmpty) canvas.drawPath(path, paint)
        canvas.restore()
    }
}

class AppleSwitch(context: Context) : View(context) {
    var isChecked: Boolean = false
        private set
    private var fraction = 0f
    private var animator: ValueAnimator? = null
    private var listener: ((Boolean) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()

    init {
        isClickable = true
        isFocusable = true
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        contentDescription = context.getString(R.string.master_title)
    }

    fun setOnCheckedChangeListener(block: (Boolean) -> Unit) { listener = block }

    fun setChecked(checked: Boolean, animate: Boolean = false) {
        if (isChecked == checked && ((animate && fraction == if (checked) 1f else 0f) || !animate)) return
        isChecked = checked
        animator?.cancel()
        if (animate) {
            animator = ValueAnimator.ofFloat(fraction, if (checked) 1f else 0f).apply {
                duration = 180
                interpolator = DecelerateInterpolator()
                addUpdateListener { fraction = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            fraction = if (checked) 1f else 0f
            invalidate()
        }
    }

    override fun performClick(): Boolean {
        if (!isEnabled) return false
        super.performClick()
        setChecked(!isChecked, animate = true)
        listener?.invoke(isChecked)
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        track.set(0f, 0f, w, h)
        val off = Color.rgb(233, 233, 235); val on = AppleColors.GREEN
        paint.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        paint.color = blend(off, on, fraction)
        canvas.drawRoundRect(track, h / 2f, h / 2f, paint)
        val diameter = h - context.dpf(4f)
        val left = context.dpf(2f) + fraction * (w - diameter - context.dpf(4f))
        paint.color = Color.WHITE
        paint.setShadowLayer(context.dpf(2.5f), 0f, context.dpf(1f), 0x33000000)
        canvas.drawCircle(left + diameter / 2f, h / 2f, diameter / 2f, paint)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = isChecked
    }

    override fun onDetachedFromWindow() { animator?.cancel(); super.onDetachedFromWindow() }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )
}

class SettingSwitchRow(
    context: Context,
    title: String,
    subtitle: String,
    glyph: Glyph? = null,
) : LinearLayout(context) {
    val switch = AppleSwitch(context)
    private val titleView = textView(context, title, 16f, medium = true)
    private val subtitleView = textView(context, subtitle, 12f, AppleColors.SECONDARY)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(72)
        setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(10))
        if (glyph != null) add(iconTile(context, glyph), right = context.dp(12), width = context.dp(34), height = context.dp(34))
        val labels = verticalLayout(context)
        labels.add(titleView)
        labels.add(subtitleView, top = context.dp(5))
        add(labels, width = 0, weight = 1f)
        switch.contentDescription = title
        add(switch, left = context.dp(12), width = context.dp(52), height = context.dp(32))
        setOnClickListener { switch.performClick() }
        isFocusable = true
    }

    fun setChecked(checked: Boolean) { switch.setChecked(checked) }
    fun setOnCheckedChangeListener(block: (Boolean) -> Unit) = switch.setOnCheckedChangeListener(block)
    fun setSubtitle(text: String) { subtitleView.text = text }
    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        switch.isEnabled = enabled
        alpha = if (enabled) 1f else 0.45f
    }
}

class InfoRow(
    context: Context,
    title: String,
    subtitle: String = "",
    glyph: Glyph? = null,
    showChevron: Boolean = false,
) : LinearLayout(context) {
    private val titleView = textView(context, title, 16f)
    private val subtitleView = textView(context, subtitle, 12f, AppleColors.SECONDARY)
    private val valueView = textView(context, "", 14f, AppleColors.SECONDARY)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(if (subtitle.isEmpty()) 54 else 68)
        setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(10))
        if (glyph != null) add(iconTile(context, glyph), right = context.dp(12), width = context.dp(34), height = context.dp(34))
        val labels = verticalLayout(context)
        labels.add(titleView)
        subtitleView.visibility = if (subtitle.isEmpty()) View.GONE else View.VISIBLE
        labels.add(subtitleView, top = context.dp(5))
        add(labels, width = 0, weight = 1f)
        add(valueView, left = context.dp(8))
        if (showChevron) add(GlyphView(context, Glyph.CHEVRON).apply { glyphColor = AppleColors.TERTIARY }, left = context.dp(8), width = context.dp(16), height = context.dp(20))
        if (showChevron) {
            isClickable = true
            isFocusable = true
            foreground = roundedBackground(Color.TRANSPARENT, 0f)
        }
    }

    fun setValue(value: String, color: Int = AppleColors.SECONDARY) { valueView.text = value; valueView.setTextColor(color) }
    fun setSubtitle(value: String) {
        subtitleView.text = value
        subtitleView.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
        minimumHeight = context.dp(if (value.isEmpty()) 54 else 68)
        requestLayout()
    }
    fun setTitle(value: String) { titleView.text = value }
}

class SliderSettingRow(
    context: Context,
    title: String,
    private val minValue: Int,
    maxValue: Int,
    private val formatter: (Int) -> String,
) : LinearLayout(context) {
    private val valueView = textView(context, "", 14f, AppleColors.BLUE, medium = true)
    private val seekBar = SeekBar(context)
    private var listener: ((Int) -> Unit)? = null

    init {
        orientation = VERTICAL
        setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(8))
        val top = horizontalLayout(context)
        top.add(textView(context, title, 15f), width = 0, weight = 1f)
        top.add(valueView, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        add(top)
        seekBar.max = maxValue - minValue
        seekBar.progressTintList = android.content.res.ColorStateList.valueOf(AppleColors.GREEN)
        seekBar.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(AppleColors.SEPARATOR)
        seekBar.thumbTintList = android.content.res.ColorStateList.valueOf(AppleColors.GREEN)
        seekBar.splitTrack = false
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = minValue + progress
                valueView.text = formatter(value)
                if (fromUser) listener?.invoke(value)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        add(seekBar, top = context.dp(8))
    }

    fun setValue(value: Int) {
        val clamped = value.coerceIn(minValue, minValue + seekBar.max)
        if (seekBar.progress != clamped - minValue) seekBar.progress = clamped - minValue
        valueView.text = formatter(clamped)
    }
    fun setOnValueChanged(block: (Int) -> Unit) { listener = block }
}

class SegmentedControl(context: Context, items: List<String>) : LinearLayout(context) {
    private val buttons = mutableListOf<TextView>()
    private var selected = 0
    private var listener: ((Int) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        setPadding(context.dp(3), context.dp(3), context.dp(3), context.dp(3))
        background = roundedBackground(AppleColors.SEPARATOR, context.dpf(12f))
        items.forEachIndexed { index, item ->
            val button = textView(context, item, 13f, AppleColors.SECONDARY, medium = true).apply {
                gravity = Gravity.CENTER
                minHeight = context.dp(34)
                setOnClickListener { select(index, notify = true) }
            }
            buttons += button
            add(button, width = 0, height = context.dp(36), weight = 1f)
        }
        select(0, notify = false)
    }

    fun select(index: Int, notify: Boolean = false) {
        selected = index
        buttons.forEachIndexed { i, button ->
            button.background = if (i == selected) roundedBackground(Color.WHITE, context.dpf(9f)) else null
            button.setTextColor(if (i == selected) AppleColors.LABEL else AppleColors.SECONDARY)
        }
        if (notify) listener?.invoke(index)
    }
    fun setOnSelectionChanged(block: (Int) -> Unit) { listener = block }
}

class BottomTabBar(context: Context, private val onSelected: (Int) -> Unit) : LinearLayout(context) {
    private val icons = mutableListOf<GlyphView>()
    private val labels = mutableListOf<TextView>()
    private var selected = 0

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
        setBackgroundColor(AppleColors.SURFACE)
        val glyphs = listOf(Glyph.HOME, Glyph.TUNE, Glyph.SETTINGS)
        val names = listOf(R.string.tab_home, R.string.tab_material, R.string.tab_settings)
        repeat(3) { index ->
            val tab = verticalLayout(context).apply {
                gravity = Gravity.CENTER
                setOnClickListener { select(index, notify = true) }
                isClickable = true
                isFocusable = true
            }
            val icon = GlyphView(context, glyphs[index])
            val label = textView(context, context.getString(names[index]), 11f, AppleColors.TERTIARY, medium = true).apply { gravity = Gravity.CENTER }
            icons += icon; labels += label
            tab.add(icon, width = context.dp(26), height = context.dp(26))
            tab.add(label, top = context.dp(3))
            add(tab, width = 0, height = context.dp(54), weight = 1f)
        }
        select(0, notify = false)
    }

    fun select(index: Int, notify: Boolean) {
        selected = index
        icons.forEachIndexed { i, icon -> icon.glyphColor = if (i == selected) AppleColors.BLUE else AppleColors.TERTIARY }
        labels.forEachIndexed { i, label -> label.setTextColor(if (i == selected) AppleColors.BLUE else AppleColors.TERTIARY) }
        if (notify) onSelected(index)
    }
}

fun iconTile(context: Context, glyph: Glyph): FrameLayout = FrameLayout(context).apply {
    background = roundedBackground(Color.rgb(235, 244, 255), context.dpf(10f))
    val icon = GlyphView(context, glyph)
    addView(icon, FrameLayout.LayoutParams(context.dp(22), context.dp(22), Gravity.CENTER))
}
