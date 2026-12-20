package com.liquidglass.material

/**
 * 一块玻璃的几何描述：轮廓尺寸、四角半径、边距与光方向。
 *
 * 四角顺序与上游 `Lens.kt` 一致：左上 → 右上 → 右下 → 左下（px）。
 */
data class GlassGeometry(
    val width: Float,
    val height: Float,
    val topLeft: Float,
    val topRight: Float,
    val bottomRight: Float,
    val bottomLeft: Float,
) {

    val isValid: Boolean
        get() = width > 1f && height > 1f

    /** uniform `cornerRadii` 的数组形式。 */
    fun cornerRadii(): FloatArray = floatArrayOf(topLeft, topRight, bottomRight, bottomLeft)

    /** 短边，折射带宽度按它取比例。 */
    val shortSide: Float
        get() = minOf(width, height).coerceAtLeast(0f)

    /**
     * uniform `refractionHeight`（px）。
     *
     * 上游直接给 px；这里用“短边 × refractionWidth”换算，并夹在
     * `[0.5px, 短边/2]` 内，避免折射带超过半边导致内缘断裂。
     */
    fun refractionHeightPx(
        config: com.liquidglass.config.MaterialConfig,
        density: Float = 3f,
    ): Float {
        val max = shortSide * 0.35f
        if (max <= 0f) return 0f
        val min = (12f * density).coerceAtMost(max)
        return (shortSide * config.refractionWidth).coerceIn(min, max)
    }

    /**
     * uniform `refractionAmount`（px，取正；调用方按上游约定传负值）。
     *
     * 上游是 px 位移；这里按“折射带宽度 × refractionStrength”换算，
     * 上限取折射带宽度，避免位移把采样点推到输入之外。
     */
    fun refractionAmountPx(
        config: com.liquidglass.config.MaterialConfig,
        density: Float = 3f,
    ): Float {
        val height = refractionHeightPx(config, density)
        if (height <= 0f) return 0f
        return (height * config.refractionStrength).coerceIn(0f, height)
    }

    companion object {

        fun uniform(width: Float, height: Float, radius: Float): GlassGeometry {
            val r = radius.coerceAtLeast(0f)
            return GlassGeometry(width, height, r, r, r, r)
        }

        /** 圆角不能超过短边的一半，与上游 `fastCoerceAtMost(maxRadius)` 一致。 */
        fun clampRadii(radii: FloatArray, width: Float, height: Float): FloatArray {
            val max = minOf(width.coerceAtLeast(0f), height.coerceAtLeast(0f)) * 0.5f
            return FloatArray(radii.size) { radii[it].coerceIn(0f, max) }
        }
    }
}
