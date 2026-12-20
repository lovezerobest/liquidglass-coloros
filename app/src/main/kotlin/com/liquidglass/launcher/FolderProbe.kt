package com.liquidglass.launcher

import android.graphics.Canvas
import android.view.View
import android.widget.ImageView
import com.liquidglass.compat.Hooks
import com.liquidglass.compat.HostTargets
import com.liquidglass.compat.Reflect
import com.liquidglass.compat.SceneSignature
import com.liquidglass.compat.SignatureCache
import com.liquidglass.config.Scene
import com.liquidglass.diag.Lg
import com.liquidglass.diag.Snapshot
import com.liquidglass.material.GlassBinder
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 场景二只读探针：桌面关闭态文件夹图标（FolderIcon / OplusPreviewBackground / FolderRoundImageView）。
 *
 * M0 目标：
 * - 运行时命中静态核对过的 `drawBackground(...)` 与 `onDraw(Canvas)`；
 * - 打印 `mBgView` / `mBgDrawable` / `mRadius` 的真实值与类型，判断真正的底板；
 * - 只读：调用前后不修改任何字段，返回值原样透传。
 */
object FolderProbe {

    private const val SCOPE = "launcher"
    private const val KEY = "folder"

    @Volatile
    private var installed = false

    fun isInstalled(): Boolean = installed

    fun tryInstall(api: XposedInterface, loaders: List<ClassLoader?>): Boolean {
        if (installed) return true
        val anchor = Reflect.findClass(HostTargets.Folder.CLASS_PREVIEW_BACKGROUND, loaders) ?: return false

        synchronized(this) {
            if (installed) return true
            Lg.i("[$SCOPE] found ${HostTargets.Folder.CLASS_PREVIEW_BACKGROUND} via ${anchor.classLoader}")
            val sig = SignatureCache.folderIcon(anchor.classLoader)
            SignatureCache.logAll(sig)
            val ok = installHooks(api, sig)
            installed = ok
            return ok
        }
    }

    private fun installHooks(api: XposedInterface, sig: SceneSignature): Boolean {
        if (sig.targetClass == null) return false
        FolderBackdrop.install(api, sig.targetClass.classLoader)

        val mBgView = sig.fields.firstOrNull { it.name == HostTargets.Folder.FIELD_M_BG_VIEW }
        val mBgDrawable = sig.fields.firstOrNull { it.name == HostTargets.Folder.FIELD_M_BG_DRAWABLE }
        val mRadius = sig.fields.firstOrNull { it.name == HostTargets.Folder.FIELD_M_RADIUS }

        var count = 0

        // 1) OplusPreviewBackground#drawBackground(...) —— 所有带参重载都挂，形状不同也能看出调的是哪个
        val onDraw = sig.methods.firstOrNull {
            it.name == HostTargets.Folder.METHOD_ON_DRAW && it.parameterCount == 1
        }
        val getMRadius = sig.methods.firstOrNull { it.name == HostTargets.Folder.METHOD_GET_M_RADIUS }
        for (method in sig.methods.filter { it.name == HostTargets.Folder.METHOD_DRAW_BACKGROUND }) {
            val key = "$KEY.drawBg/${method.parameterCount}"
            if (Hooks.install(api, method, SCOPE) { chain ->
                    val self = Hooks.thisOf(chain)
                    val n = Lg.hit(key)
                    if (n <= 3) {
                        Lg.i("[$SCOPE] drawBackground/${method.parameterCount} ${describeArgs(chain, method)}")
                    }
                    if (n == 1) dumpState(self, mBgView, mBgDrawable, mRadius)
                    val radius = (Reflect.readField(mRadius, self) as? Number)?.toFloat() ?: 0f
                    FolderBackdrop.draw(chain, Hooks.argOf(chain, 0) as? Canvas, radius, Hooks.argOf(chain, 1) as? View)
                }
            ) count++
        }

        // 2) FolderRoundImageView#onDraw(Canvas) —— 真正落笔的位置
        if (Hooks.install(api, onDraw, SCOPE) { chain ->
                val self = Hooks.thisOf(chain) as? ImageView ?: return@install chain.proceed()
                val drawable = self.drawable
                val usesNativeBackdrop = drawable?.let(FolderBackdrop::handles) == true
                if (usesNativeBackdrop) {
                    GlassBinder.unbind(self)
                } else if (drawable != null) {
                    LauncherGlassController.trackBackground(self, getMRadius)
                }
                val n = Lg.hit("$KEY.onDraw")
                val radius = if (n <= 3 || usesNativeBackdrop) {
                    (Reflect.invoke(getMRadius, self) as? Number)?.toFloat() ?: 0f
                } else 0f
                if (n <= 3) {
                    Lg.i(
                        "[$SCOPE] onDraw self=${Reflect.typeOf(self)} " +
                            "view=${Snapshot.describe(self)} drawable=${Reflect.typeOf(self.drawable)} " +
                            "getMRadius()=$radius"
                    )
                }
                val canvas = Hooks.argOf(chain, 0) as? Canvas
                val result = FolderBackdrop.draw(chain, canvas, radius, self)
                if (canvas != null && drawable != null && !usesNativeBackdrop) {
                    GlassBinder.drawHighlight(self, canvas)
                }
                result
            }
        ) count++

        Lg.i("[$SCOPE] probe hooks installed: $count")
        if (count > 0) GlassBinder.markSceneInstalled(Scene.FOLDER_ICON)
        return count > 0
    }

    private fun describeArgs(chain: XposedInterface.Chain, method: Method): String = buildString {
        for (i in method.parameterTypes.indices) {
            if (i > 0) append(", ")
            val value = Hooks.argOf(chain, i)
            append(method.parameterTypes[i].simpleName).append('=')
            append(
                when (value) {
                    is View -> Snapshot.describe(value)
                    is Canvas -> "clip=${value.clipBounds?.toShortString()}"
                    else -> Reflect.typeOf(value)
                }
            )
        }
    }

    /** 打印一次 OplusPreviewBackground 内部状态：这三者决定了“底板”到底是什么。 */
    private fun dumpState(self: Any?, mBgView: Field?, mBgDrawable: Field?, mRadius: Field?) {
        if (self == null) return
        val bgView = Reflect.readField(mBgView, self)
        val bgDrawable = Reflect.readField(mBgDrawable, self)
        val radius = Reflect.readField(mRadius, self)
        Lg.i(
            "[$SCOPE] state this=${Reflect.typeOf(self)} mBgView=${Reflect.typeOf(bgView)} " +
                "mBgDrawable=${Snapshot.drawableDesc(bgDrawable as? android.graphics.drawable.Drawable)} " +
                "mRadius=$radius"
        )
        (bgView as? View)?.let { Snapshot.dumpTree(it, "folder.bgView") }
    }
}
