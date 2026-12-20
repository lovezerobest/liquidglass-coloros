package com.liquidglass.compat

import android.os.Handler
import android.os.Looper
import com.liquidglass.diag.Lg

/**
 * 延迟/重试安装。
 *
 * SystemUI 的磁贴类属于插件 APK，进程起来之后才可用；桌面文件夹类则通常在
 * onPackageReady 时已经就绪。用一个统一的重试器把“等宿主就绪”这件事实体化，
 * 并且把每次尝试都留在日志里（M0 就是要看清到底等了几次、为什么等不到）。
 */
object Defer {

    /**
     * 在主线程上按固定间隔重试，直到 [task] 返回 true 或用完次数。
     * 任务本身必须足够便宜（只做反射查找），不要在这里做绘制相关工作。
     */
    fun retry(scope: String, attempts: Int, intervalMs: Long, task: () -> Boolean) {
        val looper = try {
            Looper.getMainLooper()
        } catch (_: Throwable) {
            null
        }
        if (looper == null) {
            // 极端情况（还没有主线程 Looper）：直接试一次，失败就放弃，绝不自建线程
            val ok = try {
                task()
            } catch (t: Throwable) {
                Lg.w("[$scope] deferred task threw (no looper)", t)
                false
            }
            Lg.i("[$scope] no main looper; single attempt ok=$ok")
            return
        }

        val handler = Handler(looper)
        var attempt = 0
        val runnable = object : Runnable {
            override fun run() {
                attempt++
                val ok = try {
                    task()
                } catch (t: Throwable) {
                    Lg.w("[$scope] deferred attempt $attempt threw", t)
                    false
                }
                if (ok) {
                    if (attempt > 1) Lg.i("[$scope] installed on attempt $attempt")
                    return
                }
                if (attempt >= attempts) {
                    Lg.w("[$scope] gave up after $attempt attempts")
                    return
                }
                if (attempt == 1 || attempt % 5 == 0) {
                    Lg.d("[$scope] waiting for host (attempt $attempt/$attempts)")
                }
                handler.postDelayed(this, intervalMs)
            }
        }
        handler.post(runnable)
    }
}