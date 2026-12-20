package com.liquidglass.compat

import com.liquidglass.diag.Lg
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 反射工具：所有 API 都不抛异常，找不到就返回 null，并把失败原因记进诊断日志。
 *
 * M0 的探针完全依赖这些函数，因此这里不做缓存以外的任何副作用。
 */
object Reflect {

    /** 按名字加载类，失败返回 null。 */
    fun loadClass(name: String, loader: ClassLoader?): Class<*>? = try {
        Class.forName(name, false, loader ?: Reflect::class.java.classLoader)
    } catch (t: Throwable) {
        Lg.w("class not found: $name (${t.javaClass.simpleName}: ${t.message})")
        null
    }

    /** 在多个候选加载器上静默寻找类，找到即返回。用于 SystemUI 插件这类“加载器先于类”的场景。 */
    fun findClass(name: String, loaders: Collection<ClassLoader?>): Class<*>? {
        for (loader in loaders) {
            try {
                return Class.forName(name, false, loader)
            } catch (_: Throwable) {
                // 试下一个加载器
            }
        }
        return null
    }

    /** 在类自身声明的字段里找，找不到返回 null。 */
    fun declaredField(cls: Class<*>?, name: String): Field? {
        if (cls == null) return null
        return try {
            cls.getDeclaredField(name).also { it.isAccessible = true }
        } catch (t: Throwable) {
            null
        }
    }

    /** 沿父类链找字段（launcher 里字段常落在父类）。 */
    fun field(cls: Class<*>?, name: String): Field? {
        var c = cls
        while (c != null) {
            declaredField(c, name)?.let { return it }
            c = c.superclass
        }
        return null
    }

    /** 按名字 + 精确参数类型找方法，找不到返回 null。 */
    fun declaredMethod(cls: Class<*>?, name: String, vararg params: Class<*>): Method? {
        if (cls == null) return null
        return try {
            cls.getDeclaredMethod(name, *params).also { it.isAccessible = true }
        } catch (t: Throwable) {
            null
        }
    }

    /** 沿父类链找方法。 */
    fun method(cls: Class<*>?, name: String, vararg params: Class<*>): Method? {
        var c = cls
        while (c != null) {
            declaredMethod(c, name, *params)?.let { return it }
            c = c.superclass
        }
        return null
    }

    /** 找出所有同名方法（签名探测用，用于“形状匹配”而不是硬编码重载）。 */
    fun methodsNamed(cls: Class<*>?, name: String): List<Method> {
        if (cls == null) return emptyList()
        return try {
            cls.declaredMethods.filter { it.name == name }.onEach { it.isAccessible = true }
        } catch (t: Throwable) {
            Lg.w("declaredMethods failed on ${cls.name}: ${t.message}")
            emptyList()
        }
    }

    fun readField(field: Field?, target: Any?): Any? {
        if (field == null || target == null) return null
        return try {
            field.get(target)
        } catch (t: Throwable) {
            null
        }
    }

    fun invoke(method: Method?, target: Any?, vararg args: Any?): Any? {
        if (method == null || target == null) return null
        return try {
            method.invoke(target, *args)
        } catch (t: Throwable) {
            null
        }
    }

    /** 人类可读的方法签名，直接进诊断日志。 */
    fun sig(method: Method): String = buildString {
        append(method.declaringClass.name).append('#').append(method.name).append('(')
        method.parameterTypes.forEachIndexed { i, p ->
            if (i > 0) append(", ")
            append(p.name)
        }
        append(") -> ").append(method.returnType.name)
    }

    /** 人类可读的字段签名。 */
    fun sig(field: Field): String =
        "${field.declaringClass.name}#${field.name}: ${field.type.name}"

    /** 描述一个运行时对象的真实类型（用于核对“运行时到底是谁”）。 */
    fun typeOf(value: Any?): String = value?.javaClass?.name ?: "null"
}