package com.liquidglass.compat

import com.liquidglass.diag.Lg
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 校验宿主类的“静态签名”，并把结论按 ClassLoader 缓存。
 *
 * 设计文档要求：方法校验必须包含声明类、参数顺序、返回类型；同一进程内同一声明类只解析一次。
 * 这里只产出 [SceneSignature] 描述，不做任何绑定。
 */
data class SceneSignature(
    val scene: String,
    val targetClass: Class<*>? = null,
    val methods: List<Method> = emptyList(),
    val fields: List<Field> = emptyList(),
    val problems: List<String> = emptyList(),
) {
    val ok: Boolean get() = problems.isEmpty() && targetClass != null && methods.isNotEmpty()

    fun report(): String {
        val sb = StringBuilder()
        sb.append('[').append(scene).append("] ")
        sb.append(if (ok) "SIGNATURE OK" else "SIGNATURE INCOMPLETE")
        sb.append(" class=").append(targetClass?.name ?: "null")
        for (m in methods) sb.append(NL).append("  method ").append(Reflect.sig(m))
        for (f in fields) sb.append(NL).append("  field  ").append(Reflect.sig(f))
        for (p in problems) sb.append(NL).append("  ! ").append(p)
        return sb.toString()
    }

    private companion object {
        val NL: String = System.lineSeparator()
    }
}

object SignatureCache {

    private val cache = java.util.concurrent.ConcurrentHashMap<String, SceneSignature>()

    /** 场景一的签名核对：OplusQSIconView 的字段与方法。 */
    fun qsTile(loader: ClassLoader?): SceneSignature = cache.getOrPut("qs@${System.identityHashCode(loader)}") {
        val problems = mutableListOf<String>()
        val cls = Reflect.loadClass(HostTargets.Qs.CLASS_ICON_VIEW, loader)
        if (cls == null) problems += "class not found: ${HostTargets.Qs.CLASS_ICON_VIEW}"

        val onAttached = Reflect.declaredMethod(cls, HostTargets.Qs.METHOD_ON_ATTACHED)
        when {
            onAttached == null -> problems += "method missing: ${HostTargets.Qs.METHOD_ON_ATTACHED}()"
            onAttached.returnType != Void.TYPE ->
                problems += "onAttachedToWindow return = ${onAttached.returnType.name}, expected void"
        }

        // onLayout(boolean, int, int, int, int)：参数顺序与返回类型都要对上
        val onLayout = Reflect.declaredMethod(
            cls,
            HostTargets.Qs.METHOD_ON_LAYOUT,
            Boolean::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        )
        if (onLayout == null) problems += "method missing: ${HostTargets.Qs.METHOD_ON_LAYOUT}(boolean,int,int,int,int)"
        else if (onLayout.returnType != Void.TYPE) problems += "onLayout return type = ${onLayout.returnType.name}, expected void"

        val updateBg = Reflect.declaredMethod(cls, HostTargets.Qs.METHOD_UPDATE_ICON_BG)
        if (updateBg == null) problems += "method missing: ${HostTargets.Qs.METHOD_UPDATE_ICON_BG}()"
        else if (updateBg.returnType != Void.TYPE) problems += "updateIconBgDrawable return = ${updateBg.returnType.name}"

        val iconBgView = Reflect.field(cls, HostTargets.Qs.FIELD_ICON_BG_VIEW)
        if (iconBgView == null) problems += "field missing: ${HostTargets.Qs.FIELD_ICON_BG_VIEW}"

        SceneSignature(
            scene = "qs.tile",
            targetClass = cls,
            methods = listOfNotNull(onAttached, onLayout, updateBg),
            fields = listOfNotNull(iconBgView),
            problems = problems,
        )
    }

    /** 场景二的签名核对：FolderIcon / OplusPreviewBackground / FolderRoundImageView 三件套。 */
    fun folderIcon(loader: ClassLoader?): SceneSignature = cache.getOrPut("folder@${System.identityHashCode(loader)}") {
        val problems = mutableListOf<String>()

        val folderIcon = Reflect.loadClass(HostTargets.Folder.CLASS_FOLDER_ICON, loader)
        val previewBg = Reflect.loadClass(HostTargets.Folder.CLASS_PREVIEW_BACKGROUND, loader)
        val roundView = Reflect.loadClass(HostTargets.Folder.CLASS_ROUND_IMAGE_VIEW, loader)
        if (folderIcon == null) problems += "class not found: ${HostTargets.Folder.CLASS_FOLDER_ICON}"
        if (previewBg == null) problems += "class not found: ${HostTargets.Folder.CLASS_PREVIEW_BACKGROUND}"
        if (roundView == null) problems += "class not found: ${HostTargets.Folder.CLASS_ROUND_IMAGE_VIEW}"

        if (previewBg != null && roundView != null && !android.view.View::class.java.isAssignableFrom(roundView)) {
            problems += "FolderRoundImageView is not a View"
        }
        if (previewBg != null && roundView != null &&
            !android.widget.ImageView::class.java.isAssignableFrom(roundView)
        ) {
            problems += "FolderRoundImageView is not an ImageView"
        }
        if (folderIcon != null && !android.view.View::class.java.isAssignableFrom(folderIcon)) {
            problems += "FolderIcon is not a View"
        }

        val mBackground = Reflect.field(folderIcon, HostTargets.Folder.FIELD_M_BACKGROUND)
        when {
            mBackground == null -> problems += "field missing: ${HostTargets.Folder.FIELD_M_BACKGROUND}"
            previewBg != null && mBackground.type != previewBg ->
                problems += "mBackground type = ${mBackground.type.name}, expected ${HostTargets.Folder.CLASS_PREVIEW_BACKGROUND}"
        }

        val mBgView = Reflect.field(previewBg, HostTargets.Folder.FIELD_M_BG_VIEW)
        when {
            mBgView == null -> problems += "field missing: ${HostTargets.Folder.FIELD_M_BG_VIEW}"
            roundView != null && mBgView.type != roundView ->
                problems += "mBgView type = ${mBgView.type.name}, expected ${HostTargets.Folder.CLASS_ROUND_IMAGE_VIEW}"
        }

        val mBgDrawable = Reflect.field(previewBg, HostTargets.Folder.FIELD_M_BG_DRAWABLE)
        if (mBgDrawable == null) problems += "field missing: ${HostTargets.Folder.FIELD_M_BG_DRAWABLE}"

        val mRadius = Reflect.field(previewBg, HostTargets.Folder.FIELD_M_RADIUS)
        if (mRadius == null) problems += "field missing: ${HostTargets.Folder.FIELD_M_RADIUS}"

        val getMRadius = Reflect.method(roundView, HostTargets.Folder.METHOD_GET_M_RADIUS)
        when {
            getMRadius == null -> problems += "method missing: ${HostTargets.Folder.CLASS_ROUND_IMAGE_VIEW}#getMRadius()"
            getMRadius.returnType != Float::class.javaPrimitiveType ->
                problems += "getMRadius return = ${getMRadius.returnType.name}, expected float"
        }

        val onDraw = Reflect.method(roundView, HostTargets.Folder.METHOD_ON_DRAW, android.graphics.Canvas::class.java)
        if (onDraw == null) problems += "method missing: FolderRoundImageView#onDraw(Canvas)"

        // drawBackground 用“形状匹配”而不是硬编码重载（与 LauncherHook#mountPreviewBackground 一致）
        val drawBackgrounds = Reflect.methodsNamed(previewBg, HostTargets.Folder.METHOD_DRAW_BACKGROUND)
            .filter { it.parameterTypes.isNotEmpty() }
        if (drawBackgrounds.isEmpty()) problems += "method missing: OplusPreviewBackground#drawBackground(...)"

        SceneSignature(
            scene = "launcher.folder",
            targetClass = folderIcon,
            methods = listOfNotNull(onDraw, getMRadius) + drawBackgrounds,
            fields = listOfNotNull(mBackground, mBgView, mBgDrawable, mRadius),
            problems = problems,
        )
    }

    fun logAll(sig: SceneSignature) {
        if (sig.ok) Lg.i(sig.report()) else Lg.w(sig.report())
    }

    fun clear() = cache.clear()
}