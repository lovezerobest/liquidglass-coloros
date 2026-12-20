package com.liquidglass.settings.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.liquidglass.R

class HomePage(
    context: Context,
    onMasterChanged: (Boolean) -> Unit,
    onQsChanged: (Boolean) -> Unit,
    onNotificationChanged: (Boolean) -> Unit,
    onFolderChanged: (Boolean) -> Unit,
) : SettingsPage {
    private val page = pageLayout(
        context,
        context.getString(R.string.home_title),
        context.getString(R.string.home_subtitle),
    )
    override val view: View get() = page.view

    private val statusDot = View(context)
    private val statusText = textView(context, "", 13f, AppleColors.SECONDARY, medium = true)
    private val preview = GlassPreviewView(context)
    private val masterRow = SettingSwitchRow(
        context,
        context.getString(R.string.master_title),
        context.getString(R.string.master_subtitle),
        Glyph.DROP,
    )
    private val qsRow = SettingSwitchRow(
        context,
        context.getString(R.string.scene_qs_title),
        context.getString(R.string.scene_qs_subtitle),
        Glyph.GRID,
    )
    private val notificationRow = SettingSwitchRow(
        context,
        context.getString(R.string.scene_notification_title),
        context.getString(R.string.scene_notification_subtitle),
        Glyph.BELL,
    )
    private val folderRow = SettingSwitchRow(
        context,
        context.getString(R.string.scene_folder_title),
        context.getString(R.string.scene_folder_subtitle),
        Glyph.FOLDER,
    )

    init {
        val status = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(12), context.dp(9), context.dp(12), context.dp(9))
            background = roundedBackground(AppleColors.SURFACE, context.dpf(14f))
            statusDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AppleColors.GREEN)
            }
            add(statusDot, width = context.dp(8), height = context.dp(8))
            add(statusText, left = context.dp(8))
        }
        page.content.add(status, bottom = context.dp(16))
        page.content.add(preview, height = context.dp(238))
        page.content.add(
            textView(context, context.getString(R.string.preview_hint), 12f, AppleColors.SECONDARY).apply {
                gravity = Gravity.CENTER
            },
            top = context.dp(10),
        )

        page.content.add(sectionHeader(context, context.getString(R.string.section_general)), top = context.dp(24))
        page.content.add(groupCard(context).apply { add(masterRow) })

        page.content.add(sectionHeader(context, context.getString(R.string.section_scenes)), top = context.dp(24))
        page.content.add(groupCard(context).apply {
            add(qsRow)
            add(divider(context, inset = 62))
            add(notificationRow)
            add(divider(context, inset = 62))
            add(folderRow)
        })
        page.content.add(footerText(context, context.getString(R.string.scene_footer)), top = context.dp(2))

        masterRow.setOnCheckedChangeListener(onMasterChanged)
        qsRow.setOnCheckedChangeListener(onQsChanged)
        notificationRow.setOnCheckedChangeListener(onNotificationChanged)
        folderRow.setOnCheckedChangeListener(onFolderChanged)
    }

    override fun bind(state: SettingsUiState) {
        preview.material = state.snapshot.material
        masterRow.setChecked(state.snapshot.masterEnabled)
        qsRow.setChecked(state.snapshot.qsEnabled)
        notificationRow.setChecked(state.snapshot.notificationEnabled)
        folderRow.setChecked(state.snapshot.folderEnabled)
        qsRow.isEnabled = state.snapshot.masterEnabled
        notificationRow.isEnabled = state.snapshot.masterEnabled
        folderRow.isEnabled = state.snapshot.masterEnabled

        val (text, color) = when {
            !state.serviceConnected -> contextString(R.string.service_disconnected_detail) to AppleColors.ORANGE
            state.syncState == SyncState.SYNCED -> contextString(R.string.sync_done) to AppleColors.GREEN
            state.syncState == SyncState.FAILED -> contextString(R.string.sync_failed) to AppleColors.RED
            else -> contextString(R.string.sync_publishing) to AppleColors.BLUE
        }
        statusText.text = text
        (statusDot.background as GradientDrawable).setColor(color)
    }

    private fun contextString(id: Int): String = view.context.getString(id)
}
