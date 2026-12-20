package com.liquidglass.diag

import android.util.Log
import java.util.concurrent.atomic.AtomicInteger

/**
 * 统一日志出口。
 *
 * M0 阶段的原则：所有探针只读，任何异常都不得影响宿主进程。
 * 因此这里只做“写入 + 计数”，不做任何可能抛异常的格式化（避免 toString 抛出）。
 */
object Lg {

    const val TAG: String = "LiquidGlass"

    /** 各探针的命中计数，M0 结束时通过 [dump] 一次性输出。 */
    private val counters = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()

    fun d(msg: String) = safe { Log.d(TAG, msg) }

    fun i(msg: String) = safe { Log.i(TAG, msg) }

    fun w(msg: String, t: Throwable? = null) = safe { Log.w(TAG, msg, t) }

    fun e(msg: String, t: Throwable? = null) = safe { Log.e(TAG, msg, t) }

    /** 记录一次命中，返回当前累计次数（1 表示首次命中）。 */
    fun hit(key: String, msg: String? = null): Int {
        val n = counters.getOrPut(key) { AtomicInteger() }.incrementAndGet()
        if (n <= 5 || n == 10 || n % 50 == 0) {
            // 前几次全打，之后抽样，既不刷屏又能看出仍在工作
            d("[$key] #$n" + if (msg != null) " $msg" else "")
        }
        return n
    }

    fun hits(key: String): Int = counters[key]?.get() ?: 0

    fun resetCounters() = counters.clear()

    /** 一次性输出所有计数，用于宿主启动完成后核对探针是否真的被调用。 */
    fun dump(scene: String) {
        val nl = System.lineSeparator()
        if (counters.isEmpty()) {
            i("[$scene] probe counters: (empty — 目标签名可能未被触发)")
            return
        }
        val sb = StringBuilder("[$scene] probe counters:")
        for ((k, v) in counters) sb.append(nl).append("  ").append(k).append(" = ").append(v.get())
        i(sb.toString())
    }

    private inline fun safe(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
            // 日志失败绝对不能影响宿主
        }
    }
}
