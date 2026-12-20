package com.liquidglass.compat

import com.liquidglass.diag.Lg
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method

/**
 * 钩子安装的统一入口。
 *
 * M0 的所有钩子都必须满足两条硬约束：
 * 1. 不改变宿主行为 —— [installReadOnly] 的返回值永远原样来自 chain.proceed()；
 * 2. 探针自身出错时吞掉异常并记录，不能冒泡进宿主调用栈。
 *
 * 安装方式与逆向样本一致：hook(m).setExceptionMode(PROTECTIVE).intercept(Hooker)。
 * 需要“调用前后对比”的探针用 [install]，由 handler 自己调用 proceed 并原样返回。
 */
object Hooks {

    /**
     * 安装钩子，handler 负责调用 chain.proceed() 并返回其结果。
     * 只允许在 M0 的诊断里读取状态，不得替换返回值。
     */
    fun install(
        api: XposedInterface,
        method: Method?,
        scope: String,
        handler: (XposedInterface.Chain) -> Any?,
    ): Boolean {
        if (method == null) return false
        return intercept(api, method, scope, handler)
    }

    /** 执行原方法一次，成功后读取已更新的宿主状态。 */
    fun installAfter(
        api: XposedInterface,
        executable: Executable?,
        scope: String,
        observe: (XposedInterface.Chain, Any?) -> Unit,
    ): Boolean {
        if (executable == null) return false
        return intercept(api, executable, scope) { chain ->
            val result = chain.proceed()
            try {
                observe(chain, result)
            } catch (t: Throwable) {
                Lg.w("[$scope] observer failed on ${executable.name}", t)
            }
            result
        }
    }

    private fun intercept(
        api: XposedInterface,
        executable: Executable,
        scope: String,
        handler: (XposedInterface.Chain) -> Any?,
    ): Boolean {
        val label = if (executable is Method) Reflect.sig(executable) else executable.toString()
        return try {
            api.hook(executable)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? = handler(chain)
                })
            Lg.i("[$scope] hooked $label")
            true
        } catch (t: Throwable) {
            Lg.e("[$scope] hook failed on $label", t)
            false
        }
    }

    /** 只读探针：观察之后原样调用 chain.proceed()。 */
    fun installReadOnly(
        api: XposedInterface,
        method: Method?,
        scope: String,
        observe: (XposedInterface.Chain) -> Unit,
    ): Boolean = install(api, method, scope) { chain ->
        try {
            observe(chain)
        } catch (t: Throwable) {
            Lg.w("[$scope] observer failed on ${method?.name}", t)
        }
        chain.proceed()
    }

    /** 读取 chain 的 this 对象，失败返回 null。 */
    fun thisOf(chain: XposedInterface.Chain): Any? = try {
        chain.thisObject
    } catch (_: Throwable) {
        null
    }

    /** 读取第 index 个参数，失败返回 null。 */
    fun argOf(chain: XposedInterface.Chain, index: Int): Any? = try {
        chain.getArg(index)
    } catch (_: Throwable) {
        null
    }
}
