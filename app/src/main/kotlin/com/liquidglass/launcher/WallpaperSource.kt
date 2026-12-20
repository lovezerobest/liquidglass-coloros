package com.liquidglass.launcher

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import com.liquidglass.diag.Lg
import com.liquidglass.material.UniRenderSource
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * 以系统壁纸位图为输入源：保留清晰位图，模糊交给 GlassRenderer 的官方链。
 *
 * 宿主注入的 `uniBDFBitmap` 在进入 shader 前已被系统预模糊（实测 σ≈21px），
 * 折射没有细节可弯，表现为“没有液态玻璃”。壁纸位图实测与屏幕逐点一致
 * （干净区 MAD 0.29/255），因此改为自备清晰输入；绘制时把当前区域画进
 * RenderNode，再由 Backdrop 官方 `colorControls -> blur -> lens` 链处理。
 *
 * 坐标映射：节点局部坐标 → 屏幕坐标（宿主 View 的屏幕位置）→ 位图像素坐标
 * （位图尺寸/屏幕尺寸 缩放）。
 */
internal class WallpaperSource private constructor(
    @Volatile private var sharp: Bitmap,
    private val screenWidth: Int,
    private val screenHeight: Int,
    private var wallpaperId: Int,
) : UniRenderSource {

    /** 每次壁纸真的换了就 +1，供日志和诊断使用。 */
    @Volatile
    var generation = 0
        private set

    @Volatile
    private var lastCheck = 0L

    @Volatile
    private var originX = 0f

    @Volatile
    private var originY = 0f

    @Volatile
    private var scaleX = 1f

    @Volatile
    private var scaleY = 1f

    private var loggedAnchor = false

    private var settledFrames = 0

    @Volatile
    private var healAnchor: View? = null

    @Volatile
    private var transformActive = false

    @Volatile
    private var healStreak = 0

    override val isUsable: Boolean
        get() = !sharp.isRecycled && sharp.width > 0 && sharp.height > 0

    /**
     * 每帧刷新「节点局部 (0,0) 在屏幕上的位置」与缩放。
     *
     * HWUI 下 `canvas.matrix` 是单位阵（位移记在 RenderNode 上），位置只能从宿主
     * 的 View 取：`Drawable.getCallback()` 就是承载它的 FolderRoundImageView。
     */
    fun updateOrigin(drawable: Drawable?, owner: View?) {
        val anchor = (drawable?.callback as? View) ?: owner ?: return
        healAnchor = anchor
        try {
            val loc = IntArray(2)
            anchor.getLocationOnScreen(loc)
            val bounds = drawable?.bounds
            val kx = sharp.width.toFloat() / screenWidth.toFloat()
            val ky = sharp.height.toFloat() / screenHeight.toFloat()
            val matrix = Matrix()
            anchor.transformMatrixToGlobal(matrix)
            val mv = FloatArray(9)
            matrix.getValues(mv)
            val chainScaleX = mv[0]
            val chainScaleY = mv[4]
            // uOrigin 用链的平移项跟随过渡中的真实位移（实测约 10px）。
            originX = (mv[0] * (bounds?.left ?: 0) + mv[2]) * kx
            originY = (mv[4] * (bounds?.top ?: 0) + mv[5]) * ky
            // uScale 固定 1:1：链缩放 0.92 实测与画面不符（过渡帧图标仅放大 ~3%），
            // 拿它换算采样坐标会把玻璃放大错位。
            scaleX = kx
            scaleY = ky
            val transformed = abs(chainScaleX - 1f) > SCALE_EPS ||
                abs(chainScaleY - 1f) > SCALE_EPS
            if (transformed) {
                transformActive = true
                settledFrames = 0
            } else if (transformActive) {
                transformActive = false
                // 动画刚收敛：延后 80ms 再补一次重录，确保最后一帧用的是稳定态映射。
                try {
                    healAnchor?.postDelayed({ healAnchor?.invalidate() }, SETTLE_MS)
                } catch (_: Throwable) {
                }
                settledFrames = 0
            }
            if (!loggedAnchor) {
                loggedAnchor = true
                Lg.i(
                    "[$SCOPE] anchor=${anchor.javaClass.simpleName} screen=(${loc[0]},${loc[1]}) " +
                        "origin=($originX,$originY) scale=($scaleX,$scaleY)"
                )
            }
        } catch (t: Throwable) {
            Lg.w("[$SCOPE] anchor read failed", t)
        }
    }

    override fun drawBackground(
        canvas: Canvas,
        width: Float,
        height: Float,
        paint: Paint,
    ): Boolean {
        val bitmap = sharp
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return false
        val left = originX
        val top = originY
        val right = left + width * scaleX
        val bottom = top + height * scaleY
        if (right <= 0f || bottom <= 0f || left >= bitmap.width || top >= bitmap.height) return false
        return try {
            val matrix = Matrix()
            matrix.setScale(1f / scaleX, 1f / scaleY)
            matrix.postTranslate(-left / scaleX, -top / scaleY)
            canvas.drawBitmap(bitmap, matrix, paint)
            true
        } catch (t: Throwable) {
            Lg.w("[$SCOPE] draw failed", t)
            false
        }
    }

    override fun describe(): String =
        "wallpaper=${sharp.width}x${sharp.height} screen=${screenWidth}x$screenHeight"

    /** 动画期间每帧驱动重录；收敛后自然停止（最多 180 帧，防止空转）。 */
    fun healIfAnimating() {
        if (!transformActive) {
            healStreak = 0
            return
        }
        if (healStreak >= MAX_HEAL_FRAMES) return
        healStreak++
        try {
            healAnchor?.postInvalidateOnAnimation()
            Lg.hit("folder.heal", "streak=$healStreak")
        } catch (_: Throwable) {
        }
    }

    /**
     * 换壁纸检测（节流到 2s，一次 binder 取值）。
     *
     * 命中变化时替换清晰壁纸位图并让 [generation] 自增；材质每帧重新录制
     * RenderNode，不需要重建。滚动/图标这类变化它管不了，那需要截取 workspace 图层。
     */
    // 该代码运行在已加载模块的 Launcher 宿主进程中，使用宿主自身的壁纸读取权限。
    @SuppressLint("MissingPermission")
    fun maybeRefresh(context: Context?) {
        val ctx = context ?: return
        val now = System.currentTimeMillis()
        if (now - lastCheck < CHECK_MS) return
        lastCheck = now
        val id = try {
            WallpaperManager.getInstance(ctx)
                .getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        } catch (_: Throwable) {
            return
        }
        if (id == wallpaperId) return
        try {
            val bitmap = (WallpaperManager.getInstance(ctx).drawable as? BitmapDrawable)?.bitmap
                ?: return
            sharp = bitmap
            wallpaperId = id
            generation++
            Lg.i("[$SCOPE] wallpaper changed id=$id generation=$generation")
        } catch (t: Throwable) {
            Lg.w("[$SCOPE] wallpaper refresh failed", t)
        }
    }

    companion object {
        private const val SCOPE = "wallpaperSource"
        private const val RETRY_MS = 5_000L
        private const val CHECK_MS = 2_000L
        private const val SCALE_EPS = 0.002f
        private const val SETTLE_MS = 80L
        private const val MAX_HEAL_FRAMES = 180

        @Volatile
        private var cached: WallpaperSource? = null

        @Volatile
        private var lastAttempt = 0L

        private val loggedFailure = AtomicBoolean(false)

        /** 取一张壁纸位图并缓存；不可用时返回 null，调用方回落到宿主原生绘制。 */
        @SuppressLint("MissingPermission")
        fun from(context: Context?): WallpaperSource? {
            val ctx = context ?: return null
            cached?.let { return it }
            val now = System.currentTimeMillis()
            if (now - lastAttempt < RETRY_MS) return null
            lastAttempt = now
            return try {
                val manager = WallpaperManager.getInstance(ctx)
                val bitmap = (manager.drawable as? BitmapDrawable)?.bitmap ?: return null
                val metrics = ctx.resources.displayMetrics
                val id = try {
                    manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
                } catch (_: Throwable) {
                    -1
                }
                WallpaperSource(
                    bitmap, metrics.widthPixels, metrics.heightPixels, id,
                ).also {
                    cached = it
                    Lg.i("[$SCOPE] attached ${it.describe()}")
                }
            } catch (t: Throwable) {
                if (loggedFailure.compareAndSet(false, true)) {
                    Lg.w("[$SCOPE] unavailable", t)
                }
                null
            }
        }
    }
}
