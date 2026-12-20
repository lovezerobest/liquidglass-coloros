package com.liquidglass.material

import android.graphics.Canvas
import android.graphics.Paint
import com.liquidglass.config.MaterialConfig
import com.liquidglass.diag.Lg

/** 检查 Backdrop 能否为三种底板尺寸生成材质，每个宿主进程执行一次。 */
object GlassSelfTest {
    private var reported = false

    private object FakeUniRenderSource : UniRenderSource {
        override val isUsable: Boolean = true

        override fun drawBackground(canvas: Canvas, width: Float, height: Float, paint: Paint): Boolean = true

        override fun describe(): String = "selftest"
    }

    @Synchronized
    fun run(config: MaterialConfig) {
        if (reported) return
        reported = true
        val geometries = listOf(
            GlassGeometry.uniform(200f, 200f, 60f),
            GlassGeometry.uniform(480f, 120f, 40f),
            GlassGeometry.uniform(120f, 300f, 60f),
        )
        val success = geometries.count { GlassRenderer.prepare(config, it, 1f) != null }
        val uniSuccess = geometries.count {
            GlassRenderer.prepare(
                config,
                it,
                1f,
                FakeUniRenderSource,
                contentFallback = false,
            )?.effect != null
        }
        Lg.i(
            "[selftest] Backdrop material setup ok=$success failed=${geometries.size - success} " +
                "uniRender=$uniSuccess/${geometries.size}",
        )
        val folder = GlassGeometry.uniform(438f, 438f, 60f)
        val band = folder.refractionHeightPx(config, 3f)
        val amount = folder.refractionAmountPx(config, 3f)
        val geometryOk = band in 36f..60f && amount > 0f && amount <= band
        Lg.i(
            "[selftest] geometry 438px band=${band.toInt()}px amount=${amount.toInt()}px " +
                "width=${config.refractionWidth} strength=${config.refractionStrength} ok=$geometryOk",
        )
    }
}
