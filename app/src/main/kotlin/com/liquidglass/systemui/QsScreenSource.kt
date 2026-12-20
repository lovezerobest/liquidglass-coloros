package com.liquidglass.systemui

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.SurfaceControl
import android.view.View
import com.liquidglass.diag.Lg
import com.liquidglass.material.UniRenderSource
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * 控制中心背后的实时硬件画面。
 *
 * ScreenCapture 输出 0.5× HardwareBuffer，再零拷贝包装成 HardwareBitmap。
 * 工作线程以 30Hz 更新，绘制线程只消费最新一帧；绘制时把当前帧的底板区域
 * 画进 RenderNode，由 Backdrop 官方 `colorControls -> blur -> lens` 链完成
 * 模糊和折射。不做整屏软件复制，也不在主线程做 CPU 模糊。
 */
internal class QsScreenSource private constructor(
    private val context: Context,
    private val screenWidth: Int,
    private val screenHeight: Int,
) : UniRenderSource {
    private class Frame(
        val bitmap: Bitmap,
        val buffer: HardwareBuffer,
        val createdAt: Long,
    ) {
        fun close() {
            try {
                if (!bitmap.isRecycled) bitmap.recycle()
            } catch (_: Throwable) {
            }
            try {
                buffer.close()
            } catch (_: Throwable) {
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "LiquidGlass-QsCapture").apply { isDaemon = true }
    }
    private val owners = java.util.WeakHashMap<View, Boolean>()
    private val ownerLock = Any()
    private val latest = AtomicReference<Frame?>()
    private val retired = ArrayDeque<Frame>()
    private val running = AtomicBoolean(false)

    @Volatile
    private var current: Frame? = null

    @Volatile
    private var excludedSurface: SurfaceControl? = null

    @Volatile
    private var lastDemand = 0L

    @Volatile
    private var originX = 0f

    @Volatile
    private var originY = 0f

    @Volatile
    private var scaleX = CAPTURE_SCALE

    @Volatile
    private var scaleY = CAPTURE_SCALE

    @Volatile
    var generation = 0
        private set

    override val isUsable: Boolean
        get() = current?.bitmap?.isRecycled == false

    /** 每次绘制登记需求、启动或续租捕获线程，并消费最新已完成帧。 */
    fun refresh(view: View) {
        if (!view.isAttachedToWindow || !view.isShown) return
        val now = SystemClock.uptimeMillis()
        lastDemand = now
        synchronized(ownerLock) { owners[view] = true }
        if (excludedSurface == null) {
            excludedSurface = rootSurface(view)
            if (excludedSurface == null) {
                Lg.hit("qs.capture.fail")
                return
            }
        }
        applyLatest(now)
        startWorkerIfNeeded()
    }

    fun updateOrigin(drawable: android.graphics.drawable.Drawable?, owner: View?) {
        updateOrigin(drawable?.bounds, owner ?: (drawable?.callback as? View))
    }

    fun updateOrigin(bounds: Rect?, owner: View?) {
        val anchor = owner ?: return
        try {
            val matrix = Matrix()
            anchor.transformMatrixToGlobal(matrix)
            val mv = FloatArray(9)
            matrix.getValues(mv)
            originX = (mv[0] * (bounds?.left ?: 0) + mv[2]) * CAPTURE_SCALE
            originY = (mv[4] * (bounds?.top ?: 0) + mv[5]) * CAPTURE_SCALE
            scaleX = CAPTURE_SCALE
            scaleY = CAPTURE_SCALE
        } catch (t: Throwable) {
            Lg.w("[systemui] screen source anchor read failed", t)
        }
    }

    override fun drawBackground(
        canvas: Canvas,
        width: Float,
        height: Float,
        paint: Paint,
    ): Boolean {
        val frame = current ?: return false
        val bitmap = frame.bitmap
        if (bitmap.isRecycled) return false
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
            Lg.w("[systemui] screen source draw failed", t)
            false
        }
    }

    override fun describe(): String =
        "hardware=${(screenWidth * CAPTURE_SCALE).roundToInt()}x" +
            "${(screenHeight * CAPTURE_SCALE).roundToInt()} scale=$CAPTURE_SCALE " +
            "rate=${1000 / FRAME_MS}Hz"

    private fun startWorkerIfNeeded() {
        if (running.compareAndSet(false, true)) {
            try {
                executor.execute(::captureLoop)
            } catch (t: Throwable) {
                running.set(false)
                Lg.w("[systemui] screen capture worker start failed", t)
            }
        }
    }

    private fun captureLoop() {
        try {
            val token = displayToken() ?: return
            val family = screenCaptureFamily() ?: return
            val width = (screenWidth * CAPTURE_SCALE).roundToInt().coerceAtLeast(1)
            val height = (screenHeight * CAPTURE_SCALE).roundToInt().coerceAtLeast(1)
            var failures = 0
            while (!Thread.currentThread().isInterrupted) {
                val started = SystemClock.uptimeMillis()
                if (started - lastDemand > IDLE_MS) break
                val excluded = excludedSurface
                if (excluded != null && excluded.isValid) {
                    val frame = capture(token, family, excluded, width, height)
                    if (frame != null) {
                        failures = 0
                        publish(frame)
                        mainHandler.post {
                            synchronized(ownerLock) {
                                owners.keys.toList().forEach { view ->
                                    if (view.isAttachedToWindow && view.isShown) view.invalidate()
                                }
                            }
                        }
                    } else {
                        failures++
                        Lg.hit("qs.capture.fail")
                        if (failures <= 3) Thread.sleep(RETRY_MS)
                    }
                }
                val elapsed = SystemClock.uptimeMillis() - started
                val sleep = FRAME_MS - elapsed
                if (sleep > 0) Thread.sleep(sleep)
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            Lg.w("[systemui] screen capture worker stopped", t)
        } finally {
            running.set(false)
            if (SystemClock.uptimeMillis() - lastDemand <= IDLE_MS) startWorkerIfNeeded()
            mainHandler.post { closeRetired(SystemClock.uptimeMillis()) }
        }
    }

    private fun publish(frame: Frame) {
        val replaced = latest.getAndSet(frame)
        replaced?.close()
    }

    /** 只在绘制线程调用：换绑最新帧；旧帧延后回收，避开 RenderThread 排队。 */
    private fun applyLatest(now: Long) {
        val next = latest.getAndSet(null)
        if (next != null) {
            current = next
            retired.addLast(next)
            generation++
            Lg.hit(
                "qs.capture",
                "image=${next.bitmap.width}x${next.bitmap.height} generation=$generation " +
                    "hardware=${next.bitmap.config == Bitmap.Config.HARDWARE}",
            )
        }
        closeRetired(now)
    }

    private fun closeRetired(now: Long) {
        // 队尾是当前帧正在引用的帧，绝不提前 recycle；只有已有更新帧
        // 且旧帧过了 RenderThread 安全窗口后才关闭。
        while (retired.size > 1) {
            val head = retired.peekFirst() ?: break
            if (now - head.createdAt < RETIRE_MS) break
            retired.removeFirst().close()
        }
    }

    private fun capture(
        token: IBinder,
        family: Family,
        excluded: SurfaceControl,
        width: Int,
        height: Int,
    ): Frame? {
        return try {
            val builder = family.displayArgsBuilder
                .getConstructor(IBinder::class.java)
                .newInstance(token)
            family.captureArgsSetCrop.invoke(builder, Rect(0, 0, screenWidth, screenHeight))
            family.captureArgsSetExclude.invoke(builder, arrayOf(excluded))
            family.displayArgsSetSize.invoke(builder, width, height)
            val args = family.displayArgsBuilder.getMethod("build").invoke(builder)
            val handle = family.screenCapture
                .getMethod("captureDisplay", family.displayArgs)
                .invoke(null, args) ?: return null
            val buffer = handle.javaClass.getMethod("getHardwareBuffer").invoke(handle) as? HardwareBuffer
                ?: return null
            val colorSpace = try {
                handle.javaClass.getMethod("getColorSpace").invoke(handle) as? ColorSpace
            } catch (_: Throwable) {
                null
            }
            val bitmap = try {
                Bitmap.wrapHardwareBuffer(buffer, colorSpace)
            } catch (_: Throwable) {
                null
            }
            if (bitmap == null) {
                buffer.close()
                return null
            }
            Frame(bitmap, buffer, SystemClock.uptimeMillis())
        } catch (t: Throwable) {
            Lg.w("[systemui] hardware capture failed", t)
            null
        }
    }

    private fun displayToken(): IBinder? {
        cachedToken?.let { return it }
        return try {
            val displays = context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            val display = displays?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
            val address = display.javaClass.getMethod("getAddress").invoke(display)
            val physicalId = address.javaClass.getMethod("getPhysicalDisplayId").invoke(address) as Long
            val manager = Class.forName(CLASS_OPLUS_DISPLAY_MANAGER)
            val instance = manager.getMethod("getInstance").invoke(null)
            val token = manager.getMethod("getPhysicalDisplayToken", java.lang.Long.TYPE)
                .invoke(instance, physicalId) as? IBinder
            token?.also { cachedToken = it }
        } catch (t: Throwable) {
            Lg.w("[systemui] display token unavailable", t)
            null
        }
    }

    private fun screenCaptureFamily(): Family? {
        family?.let { return it }
        for (name in listOf("android.window.ScreenCaptureInternal", "android.window.ScreenCapture")) {
            try {
                val base = Class.forName(name, false, context.classLoader)
                val displayArgs = Class.forName("$name\$DisplayCaptureArgs", false, context.classLoader)
                val builder = Class.forName("$name\$DisplayCaptureArgs\$Builder", false, context.classLoader)
                val argsBuilder = Class.forName("$name\$CaptureArgs\$Builder", false, context.classLoader)
                val result = Family(
                    screenCapture = base,
                    displayArgs = displayArgs,
                    displayArgsBuilder = builder,
                    captureArgsSetCrop = argsBuilder.getMethod("setSourceCrop", Rect::class.java),
                    captureArgsSetExclude = argsBuilder.getMethod(
                        "setExcludeLayers",
                        arrayOf<SurfaceControl>().javaClass,
                    ),
                    displayArgsSetSize = builder.getMethod(
                        "setSize",
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                    ),
                )
                family = result
                return result
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun rootSurface(view: View): SurfaceControl? {
        return try {
            val root = View::class.java.getMethod("getViewRootImpl").invoke(view) ?: return null
            val surface = root.javaClass.getMethod("getSurfaceControl").invoke(root) as? SurfaceControl
            surface?.takeIf { it.isValid }
        } catch (_: Throwable) {
            null
        }
    }

    private data class Family(
        val screenCapture: Class<*>,
        val displayArgs: Class<*>,
        val displayArgsBuilder: Class<*>,
        val captureArgsSetCrop: java.lang.reflect.Method,
        val captureArgsSetExclude: java.lang.reflect.Method,
        val displayArgsSetSize: java.lang.reflect.Method,
    )

    companion object {
        private const val CLASS_OPLUS_DISPLAY_MANAGER = "android.hardware.display.OplusDisplayManager"
        private const val CAPTURE_SCALE = 0.5f
        private const val FRAME_MS = 33L
        private const val IDLE_MS = 300L
        private const val RETRY_MS = 80L
        private const val RETIRE_MS = 220L

        @Volatile
        private var cachedToken: IBinder? = null

        @Volatile
        private var instance: QsScreenSource? = null

        @Volatile
        private var family: Family? = null

        fun from(context: Context): QsScreenSource {
            instance?.let { return it }
            val metrics = Resources.getSystem().displayMetrics
            return QsScreenSource(context.applicationContext, metrics.widthPixels, metrics.heightPixels)
                .also { instance = it }
        }
    }
}
