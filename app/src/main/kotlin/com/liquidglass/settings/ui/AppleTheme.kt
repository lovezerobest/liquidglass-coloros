package com.liquidglass.settings.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

object AppleColors {
    val BACKGROUND: Int = Color.rgb(242, 242, 247)
    val SURFACE: Int = Color.WHITE
    val SECONDARY_SURFACE: Int = Color.rgb(247, 247, 250)
    val LABEL: Int = Color.rgb(28, 28, 30)
    val SECONDARY: Int = Color.rgb(110, 110, 115)
    val TERTIARY: Int = Color.rgb(142, 142, 147)
    val SEPARATOR: Int = Color.rgb(229, 229, 234)
    val BLUE: Int = Color.rgb(0, 122, 255)
    val GREEN: Int = Color.rgb(52, 199, 89)
    val ORANGE: Int = Color.rgb(255, 149, 0)
    val RED: Int = Color.rgb(255, 59, 48)
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
fun Context.dpf(value: Float): Float = value * resources.displayMetrics.density

fun roundedBackground(color: Int, radius: Float, strokeColor: Int? = null, strokeWidth: Int = 1) =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeColor != null) setStroke(strokeWidth, strokeColor)
    }

fun textView(
    context: Context,
    text: CharSequence = "",
    size: Float = 16f,
    color: Int = AppleColors.LABEL,
    medium: Boolean = false,
): TextView = TextView(context).apply {
    this.text = text
    this.textSize = size
    setTextColor(color)
    typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    includeFontPadding = false
}

fun verticalLayout(context: Context): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
}

fun horizontalLayout(context: Context): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun LinearLayout.add(
    view: View,
    left: Int = 0,
    top: Int = 0,
    right: Int = 0,
    bottom: Int = 0,
    width: Int = ViewGroup.LayoutParams.MATCH_PARENT,
    height: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
    weight: Float = 0f,
): View {
    val params = LinearLayout.LayoutParams(width, height, weight).apply {
        setMargins(left, top, right, bottom)
    }
    addView(view, params)
    return view
}

fun groupCard(context: Context): LinearLayout = verticalLayout(context).apply {
    background = roundedBackground(AppleColors.SURFACE, context.dpf(20f))
    clipToOutline = true
}

fun sectionHeader(context: Context, text: String): TextView = textView(
    context, text, 13f, AppleColors.SECONDARY, medium = true,
).apply {
    setPadding(context.dp(12), 0, context.dp(12), context.dp(8))
}

fun footerText(context: Context, text: String): TextView = textView(
    context, text, 12f, AppleColors.SECONDARY,
).apply {
    setLineSpacing(context.dpf(3f), 1f)
    setPadding(context.dp(12), context.dp(8), context.dp(12), 0)
}

fun divider(context: Context, inset: Int = 16): View = View(context).apply {
    background = roundedBackground(AppleColors.SEPARATOR, 0f)
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1),
    ).apply { leftMargin = context.dp(inset) }
}
