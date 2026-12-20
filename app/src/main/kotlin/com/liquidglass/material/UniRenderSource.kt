package com.liquidglass.material

import android.graphics.Canvas
import android.graphics.Paint

/**
 * 背景输入源。
 *
 * 两条宿主链都不再向 RuntimeShader 绑定自定义输入；[GlassRenderer] 会把
 * [drawBackground] 录制进离屏 RenderNode，再让 Backdrop 官方
 * `colorControls -> blur -> lens` 链处理该节点内容。
 */
interface UniRenderSource {

    /** 当前这一帧是否有一张可采样的背景位图。 */
    val isUsable: Boolean

    /**
     * 把当前背景的底板区域画到局部 `(0..width, 0..height)`。
     * 实现方负责按自己的 origin/scale 映射并裁到 bitmap 边界；
     * 返回 false 表示本帧没有可用背景。
     */
    fun drawBackground(canvas: Canvas, width: Float, height: Float, paint: Paint): Boolean

    fun describe(): String
}
