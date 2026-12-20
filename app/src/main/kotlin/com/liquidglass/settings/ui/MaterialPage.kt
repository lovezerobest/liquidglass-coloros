package com.liquidglass.settings.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.liquidglass.R
import com.liquidglass.config.MaterialConfig

class MaterialPage(
    context: Context,
    private val onMaterialChanged: (MaterialConfig) -> Unit,
) : SettingsPage {
    private val page = pageLayout(
        context,
        context.getString(R.string.material_title),
        context.getString(R.string.material_subtitle),
    )
    override val view: View get() = page.view
    private val preview = GlassPreviewView(context)
    private val segmented = SegmentedControl(context, listOf(
        context.getString(R.string.preview_control_center),
        context.getString(R.string.preview_notification),
        context.getString(R.string.preview_folder),
    ))
    private val presetButtons = mutableListOf<TextView>()
    private val blur: SliderSettingRow
    private val strength: SliderSettingRow
    private val widthRow: SliderSettingRow
    private val opacity: SliderSettingRow
    private val vibrancy: SliderSettingRow
    private val highlight: SliderSettingRow
    private val corner: SliderSettingRow
    private val dispersion: SettingSwitchRow
    private val depth: SettingSwitchRow

    private val presets = listOf(
        MaterialConfig.DEFAULT,
        MaterialConfig(
            presetId = MaterialConfig.PRESET_CLASSIC,
            blurRadius = 13f,
            refractionStrength = 0.52f,
            refractionWidth = 0.5f,
            tintOpacity = 0.26f,
            vibrancy = 1.3f,
            highlight = 0.56f,
            cornerRadius = 28f,
        ),
        MaterialConfig(
            presetId = MaterialConfig.PRESET_SOFT,
            blurRadius = 24f,
            refractionStrength = 0.18f,
            refractionWidth = 0.65f,
            tintOpacity = 0.38f,
            vibrancy = 0.9f,
            highlight = 0.35f,
            cornerRadius = 32f,
        ),
    )

    init {
        page.content.add(segmented, bottom = context.dp(12))
        page.content.add(preview, height = context.dp(260))
        page.content.add(buildPresetBar(context), top = context.dp(16))

        blur = slider(context, R.string.param_blur, 0, MaterialConfig.MAX_BLUR_RADIUS.toInt()) { value ->
            context.getString(R.string.unit_px, value)
        }
        strength = slider(context, R.string.param_refraction_strength, 0, 100) { value -> context.getString(R.string.unit_percent, value) }
        widthRow = slider(context, R.string.param_refraction_width, 10, 100) { value -> context.getString(R.string.unit_percent, value) }
        opacity = slider(context, R.string.param_tint_opacity, 5, 60) { value -> context.getString(R.string.unit_percent, value) }
        vibrancy = slider(context, R.string.param_vibrancy, 50, 200) { value -> context.getString(R.string.unit_multiplier, value / 100f) }
        highlight = slider(context, R.string.param_highlight, 0, 100) { value -> context.getString(R.string.unit_percent, value) }
        corner = slider(context, R.string.param_corner, 8, 48) { value -> context.getString(R.string.unit_dp, value) }
        dispersion = SettingSwitchRow(
            context,
            context.getString(R.string.param_dispersion),
            context.getString(R.string.param_dispersion_desc),
        )
        depth = SettingSwitchRow(
            context,
            context.getString(R.string.param_depth),
            context.getString(R.string.param_depth_desc),
        )

        page.content.add(sectionHeader(context, context.getString(R.string.section_optics)), top = context.dp(24))
        page.content.add(groupCard(context).apply {
            add(blur)
            add(divider(context))
            add(strength)
            add(divider(context))
            add(widthRow)
            add(divider(context))
            add(dispersion)
            add(divider(context))
            add(depth)
        })
        page.content.add(sectionHeader(context, context.getString(R.string.section_appearance)), top = context.dp(24))
        page.content.add(groupCard(context).apply {
            add(opacity)
            add(divider(context))
            add(vibrancy)
            add(divider(context))
            add(highlight)
            add(divider(context))
            add(corner)
        })

        segmented.setOnSelectionChanged { index ->
            preview.scene = when (index) {
                0 -> PreviewScene.CONTROL_CENTER
                1 -> PreviewScene.NOTIFICATION
                else -> PreviewScene.FOLDER
            }
        }
        blur.setOnValueChanged { value -> update { copy(blurRadius = value.toFloat()) } }
        strength.setOnValueChanged { value -> update { copy(refractionStrength = value / 100f) } }
        widthRow.setOnValueChanged { value -> update { copy(refractionWidth = value / 100f) } }
        opacity.setOnValueChanged { value -> update { copy(tintOpacity = value / 100f) } }
        vibrancy.setOnValueChanged { value -> update { copy(vibrancy = value / 100f) } }
        highlight.setOnValueChanged { value -> update { copy(highlight = value / 100f) } }
        corner.setOnValueChanged { value -> update { copy(cornerRadius = value.toFloat()) } }
        dispersion.setOnCheckedChangeListener { checked -> update { copy(dispersion = if (checked) 1f else 0f) } }
        depth.setOnCheckedChangeListener { checked -> update { copy(depthEffect = checked) } }
    }

    private var currentMaterial = MaterialConfig.DEFAULT

    private fun update(change: MaterialConfig.() -> MaterialConfig) {
        onMaterialChanged(currentMaterial.change().copy(presetId = MaterialConfig.PRESET_CUSTOM))
    }

    override fun bind(state: SettingsUiState) {
        currentMaterial = state.snapshot.material
        preview.material = currentMaterial
        blur.setValue(currentMaterial.blurRadius.toInt())
        strength.setValue((currentMaterial.refractionStrength * 100).toInt())
        widthRow.setValue((currentMaterial.refractionWidth * 100).toInt())
        opacity.setValue((currentMaterial.tintOpacity * 100).toInt())
        vibrancy.setValue((currentMaterial.vibrancy * 100).toInt())
        highlight.setValue((currentMaterial.highlight * 100).toInt())
        corner.setValue(currentMaterial.cornerRadius.toInt())
        dispersion.setChecked(currentMaterial.dispersion > 0.5f)
        depth.setChecked(currentMaterial.depthEffect)
        val selected = when (currentMaterial.presetId) {
            MaterialConfig.PRESET_CLEAR -> 0
            MaterialConfig.PRESET_CLASSIC -> 1
            MaterialConfig.PRESET_SOFT -> 2
            else -> 3
        }
        presetButtons.forEachIndexed { index, button ->
            button.background = if (index == selected) roundedBackground(Color.WHITE, view.context.dpf(10f)) else null
            button.setTextColor(if (index == selected) AppleColors.BLUE else AppleColors.SECONDARY)
        }
    }

    private fun buildPresetBar(context: Context): View {
        val bar = horizontalLayout(context).apply {
            background = roundedBackground(AppleColors.SEPARATOR, context.dpf(13f))
            setPadding(context.dp(3), context.dp(3), context.dp(3), context.dp(3))
        }
        val names = listOf(R.string.preset_clear, R.string.preset_classic, R.string.preset_soft, R.string.preset_custom)
        names.forEachIndexed { index, name ->
            val button = textView(context, context.getString(name), 13f, AppleColors.SECONDARY, medium = true).apply {
                gravity = Gravity.CENTER
                if (index < presets.size) setOnClickListener { onMaterialChanged(presets[index]) }
            }
            presetButtons += button
            bar.add(button, width = 0, height = context.dp(38), weight = 1f)
        }
        return bar
    }

    private fun slider(context: Context, title: Int, min: Int, max: Int, formatter: (Int) -> String) =
        SliderSettingRow(context, context.getString(title), min, max, formatter)
}
