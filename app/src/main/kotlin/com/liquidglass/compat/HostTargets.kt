package com.liquidglass.compat

/**
 * 宿主侧目标常量（ColorOS 17 / SystemUI 17.99.02 / Launcher 17.5.4）。
 *
 * 全部来自逆向分析得到的静态签名，M0 只做“能否找到 + 形状是否匹配”的核对，
 * 不在这里做任何绘制替换。
 */
object HostTargets {

    const val PKG_SYSTEMUI = "com.android.systemui"
    const val PKG_LAUNCHER = "com.android.launcher"

    /** 场景一：控制中心磁贴。 */
    object Qs {
        const val CLASS_ICON_VIEW = "com.oplus.systemui.plugins.qs.customize.view.tile.OplusQSIconView"
        const val CLASS_RESIZEABLE_TILE = "com.oplus.systemui.plugins.qs.customize.view.tile.OplusQSResizeableTileView"
        const val CLASS_HIGHLIGHT_TILE = "com.oplus.systemui.qs.base.tile.OplusQSHighlightTileView"
        const val CLASS_BASE_TILE = "com.oplus.systemui.qs.tileimpl.OplusQSTileBaseViewImpl"
        const val FIELD_ICON_BG_VIEW = "iconBgView"
        const val METHOD_ON_ATTACHED = "onAttachedToWindow"
        const val METHOD_ON_LAYOUT = "onLayout"
        const val METHOD_UPDATE_ICON_BG = "updateIconBgDrawable"

        /** R.id.qs_tile_bg 标记整块磁贴的背景子 View。 */
        const val ID_QS_TILE_BG = 0x7f0a0bcb

        /** 视图层级里用于定位“真实底板”的相关 id（可缺省，仅用于诊断输出）。 */
        const val VIEW_CLASS_HINT = "android.view.View"
    }

    /** 场景二：通知栏普通通知卡片。 */
    object Notification {
        const val CLASS_BACKGROUND =
            "com.android.systemui.statusbar.notification.row.NotificationBackgroundView"
        const val CLASS_EXT =
            "com.oplus.systemui.statusbar.notification.row.NotificationBackgroundViewExtImp"
        const val CLASS_ROW =
            "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow"
        const val METHOD_DRAW = "draw"
        const val METHOD_GET_BG_VIEW = "getBgView"
        const val METHOD_GET_ACTUAL_WIDTH = "getActualWidth"
        const val METHOD_GET_ACTUAL_HEIGHT = "getActualHeight"
        const val METHOD_IS_ALIGNED_TO_RIGHT = "isAlignedToRight"
        const val METHOD_IS_HEADS_UP = "isHeadsUpView"

        const val FIELD_ON_KEYGUARD = "mOnKeyguard"
        const val FIELD_CORNER_RADII = "mCornerRadii"
        const val FIELD_EXPAND_ANIMATION_RUNNING = "mExpandAnimationRunning"
        const val FIELD_ROW_EX = "mRowEx"
        const val FIELD_IS_SUMMARY = "mIsSummaryWithChildren"
        const val FIELD_PARENT_ROW = "mNotificationParent"
    }

    /** 场景二：桌面关闭态文件夹图标。 */
    object Folder {
        const val CLASS_FOLDER_ICON = "com.android.launcher3.folder.FolderIcon"
        const val CLASS_PREVIEW_BACKGROUND = "com.android.launcher3.folder.OplusPreviewBackground"
        const val CLASS_ROUND_IMAGE_VIEW = "com.android.launcher3.folder.FolderRoundImageView"
        const val CLASS_FLEXIBLE_FOLDER_ICON = "com.android.launcher3.folder.FlexibleFolderIcon"

        const val FIELD_M_BACKGROUND = "mBackground"
        const val FIELD_M_BG_VIEW = "mBgView"
        const val FIELD_M_BG_DRAWABLE = "mBgDrawable"
        const val FIELD_M_RADIUS = "mRadius"

        const val METHOD_DRAW_BACKGROUND = "drawBackground"
        const val METHOD_ON_DRAW = "onDraw"
        const val METHOD_GET_M_RADIUS = "getMRadius"
        const val METHOD_IS_BIG_FOLDER_ICON = "isBigFolderIcon"
    }
}
