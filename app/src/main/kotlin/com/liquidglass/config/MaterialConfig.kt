package com.liquidglass.config

import org.json.JSONObject

/**
 * 可序列化的材质配置。字段均为可选增量，旧版宿主会安全忽略。
 * 所有 UI 与后续渲染器共用这一份模型，避免页面各自保存魔法参数。
 *
 * 参数语义（与上游 Backdrop `lens()` 对应）：
 * - `blurRadius`：模块材质层附加模糊半径（px，0..64），0 表示不加滤镜；
 * - `refractionWidth`：折射带宽度，按底板短边比例计算（上游 `refractionHeight` 是 px）；
 * - `refractionStrength`：折射位移强度，按折射带宽度比例计算（上游 `refractionAmount` 是 px）；
 * - `depthEffect`：是否叠加朝圆心的深度偏移（上游 `depthEffect`）；
 * - `tintOpacity`：色调层不透明度；
 * - `vibrancy`：饱和度/明度提升系数，1.0 表示不变；
 * - `highlight`：边缘光强度，0 表示关闭；
 * - `cornerRadius`：缺省圆角（px），宿主能给出真实圆角时以宿主为准。
 */
data class MaterialConfig(
    val presetId: String = PRESET_CLEAR,
    val blurRadius: Float = 10f,
    val refractionStrength: Float = 0.90f,
    val refractionWidth: Float = 0.10f,
    val tintOpacity: Float = 0.12f,
    val vibrancy: Float = 1.05f,
    val highlight: Float = 0.90f,
    val cornerRadius: Float = 28f,
    val depthEffect: Boolean = true,
    /** 边缘色散开关（0/1），对应上游 `lens(chromaticAberration)`。 */
    val dispersion: Float = 1f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("presetId", presetId)
        put("blurRadius", blurRadius.toDouble())
        put("refractionStrength", refractionStrength.toDouble())
        put("refractionWidth", refractionWidth.toDouble())
        put("tintOpacity", tintOpacity.toDouble())
        put("vibrancy", vibrancy.toDouble())
        put("highlight", highlight.toDouble())
        put("cornerRadius", cornerRadius.toDouble())
        put("depthEffect", depthEffect)
        put("dispersion", dispersion.toDouble())
    }

    companion object {
        const val PRESET_CLEAR = "clear"
        const val PRESET_CLASSIC = "classic"
        const val PRESET_SOFT = "soft"
        const val PRESET_CUSTOM = "custom"
        const val MAX_BLUR_RADIUS = 64f

        val DEFAULT = MaterialConfig()

        fun fromJson(json: JSONObject?): MaterialConfig {
            if (json == null) return DEFAULT
            fun number(key: String, fallback: Float): Float =
                if (json.has(key)) json.optDouble(key, fallback.toDouble()).toFloat() else fallback
            return MaterialConfig(
                presetId = json.optString("presetId", PRESET_CLEAR),
                blurRadius = number("blurRadius", 10f).coerceIn(0f, MAX_BLUR_RADIUS),
                refractionStrength = number("refractionStrength", 0.90f).coerceIn(0f, 1f),
                refractionWidth = number("refractionWidth", 0.10f).coerceIn(0.04f, 1f),
                tintOpacity = number("tintOpacity", 0.12f).coerceIn(0.05f, 0.6f),
                vibrancy = number("vibrancy", 1.05f).coerceIn(0.5f, 2f),
                highlight = number("highlight", 0.90f).coerceIn(0f, 1f),
                cornerRadius = number("cornerRadius", 28f).coerceIn(8f, 48f),
                depthEffect = json.optBoolean("depthEffect", true),
                dispersion = number("dispersion", 1f).coerceIn(0f, 1f),
            )
        }
    }
}
