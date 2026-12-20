package com.liquidglass.launcher

import android.widget.ImageView
import com.liquidglass.compat.Reflect
import com.liquidglass.config.Scene
import com.liquidglass.material.GlassBinder
import com.liquidglass.material.GlassGeometry
import java.lang.reflect.Method

/** 跟踪真正绘制文件夹底板的 ImageView，并读取该实例的圆角。 */
object LauncherGlassController {

    fun trackBackground(background: ImageView, getRadius: Method?) {
        GlassBinder.track(background, Scene.FOLDER_ICON) { view ->
            val drawable = (view as ImageView).drawable
            if (drawable == null || FolderBackdrop.handles(drawable)) return@track null
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            val radius = (Reflect.invoke(getRadius, view) as? Number)?.toFloat() ?: 0f
            GlassGeometry.uniform(w, h, if (radius > 0f) radius else minOf(w, h) * 0.5f)
        }
    }
}
