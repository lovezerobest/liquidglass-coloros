package com.liquidglass.diag

import android.app.Activity
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup

/**
 * 几何/层级快照辅助。
 *
 * M0 的验收标准里有“识别真实底板与厂商背景输入”，这一步不可能只靠签名判断，
 * 必须把运行时真实的 View 树、尺寸、Drawable 类型打出来。这里只读，不改任何状态。
 */
object Snapshot {

    private const val MAX_DEPTH = 8
    private const val MAX_CHILDREN = 24

    /** 一次性描述一个 View：类型、id、边界、是否可见、背景 Drawable 的真实类型。 */
    fun describe(view: View?): String {
        if (view == null) return "null"
        val rect = Rect()
        val hasRect = try {
            view.getGlobalVisibleRect(rect)
        } catch (_: Throwable) {
            false
        }
        val bounds = if (hasRect) rect.toShortString() else "offscreen"
        return buildString {
            append(view.javaClass.name)
            append(" id=").append(idName(view.id))
            append(" ").append(bounds)
            append(" ").append(view.width).append('x').append(view.height)
            append(" vis=").append(visibility(view.visibility))
            append(" bg=").append(drawableDesc(view.background))
        }
    }

    fun idName(id: Int): String =
        if (id == View.NO_ID) "none" else "0x" + Integer.toHexString(id)

    fun visibility(v: Int): String = when (v) {
        View.VISIBLE -> "V"
        View.INVISIBLE -> "I"
        View.GONE -> "G"
        else -> v.toString()
    }

    /** Drawable 的“真身”：类名 + 边界 + alpha，用于判断底板到底是什么。 */
    fun drawableDesc(d: Drawable?): String {
        if (d == null) return "none"
        val b = try {
            d.bounds?.toShortString() ?: "?"
        } catch (_: Throwable) {
            "?"
        }
        val alpha = try {
            d.alpha
        } catch (_: Throwable) {
            -1
        }
        return "${d.javaClass.name} $b a=$alpha"
    }

    /** 打印一个视图子树的摘要（有深度和宽度上限，避免日志爆炸）。 */
    fun dumpTree(root: View?, tag: String) {
        if (root == null) return
        val sb = StringBuilder("[tree:$tag]")
        walk(root, 0, sb)
        Lg.i(sb.toString())
    }

    private fun walk(view: View, depth: Int, sb: StringBuilder) {
        sb.append(NL).append("  ".repeat(depth)).append(describe(view))
        if (depth >= MAX_DEPTH) return
        val group = view as? ViewGroup ?: return
        val count = try {
            group.childCount
        } catch (_: Throwable) {
            0
        }
        for (i in 0 until minOf(count, MAX_CHILDREN)) {
            val child = try {
                group.getChildAt(i)
            } catch (_: Throwable) {
                null
            }
            if (child != null) walk(child, depth + 1, sb)
        }
        if (count > MAX_CHILDREN) {
            sb.append(NL).append("  ".repeat(depth + 1))
                .append("... +").append(count - MAX_CHILDREN).append(" more")
        }
    }

    /** 换行：不用转义序列，避免源码被不同编辑器/工具改写时失真。 */
    private val NL: String = System.lineSeparator()

    /** 控件 id 资源名（需要宿主自身的 Resources，拿不到就返回 hex）。 */
    fun resolveIdName(view: View?, id: Int): String {
        if (view == null || id == View.NO_ID) return idName(id)
        return try {
            view.resources.getResourceName(id)
        } catch (_: Throwable) {
            idName(id)
        }
    }

    /** 描述宿主 Activity 的顶层窗口，作为“界面上真的出现了什么”的锚点。 */
    fun describeActivity(activity: Activity?): String {
        if (activity == null) return "null"
        return try {
            "${activity.javaClass.name} decor=${describe(activity.window?.peekDecorView())}"
        } catch (t: Throwable) {
            "describe failed: ${t.javaClass.simpleName}"
        }
    }
}