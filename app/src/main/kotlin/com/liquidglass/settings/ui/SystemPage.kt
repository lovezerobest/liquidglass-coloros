package com.liquidglass.settings.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import com.liquidglass.R

class SystemPage(
    context: Context,
    onResync: () -> Unit,
    onGuide: () -> Unit,
    onDiagnostics: () -> Unit,
    onRestore: () -> Unit,
) : SettingsPage {
    private val page = pageLayout(
        context,
        context.getString(R.string.settings_title),
        context.getString(R.string.settings_subtitle),
    )
    override val view: View get() = page.view

    private val serviceRow = InfoRow(context, context.getString(R.string.service_title), glyph = Glyph.SHIELD)
    private val syncRow = InfoRow(context, context.getString(R.string.sync_title), glyph = Glyph.SYNC)
    private val versionRow = InfoRow(context, context.getString(R.string.module_version), glyph = Glyph.INFO)

    init {
        page.content.add(sectionHeader(context, context.getString(R.string.section_module)))
        page.content.add(groupCard(context).apply {
            add(serviceRow); add(divider(context, 62)); add(syncRow); add(divider(context, 62)); add(versionRow)
        })

        page.content.add(sectionHeader(context, context.getString(R.string.section_compatibility)), top = context.dp(24))
        page.content.add(groupCard(context).apply {
            add(InfoRow(context, context.getString(R.string.module_stage)).also { it.setValue(context.getString(R.string.module_stage_value)) })
            add(divider(context))
            add(InfoRow(context, context.getString(R.string.system_ui)).also { it.setValue(context.getString(R.string.target_coloros)) })
            add(divider(context))
            add(InfoRow(context, context.getString(R.string.launcher)).also { it.setValue(context.getString(R.string.target_coloros)) })
        })

        page.content.add(sectionHeader(context, context.getString(R.string.section_maintenance)), top = context.dp(24))
        val resync = InfoRow(context, context.getString(R.string.resync), context.getString(R.string.resync_subtitle), Glyph.SYNC, true)
        val guide = InfoRow(context, context.getString(R.string.guide), context.getString(R.string.guide_subtitle), Glyph.BOOK, true)
        val diagnostics = InfoRow(context, context.getString(R.string.diagnostics), context.getString(R.string.diagnostics_subtitle), Glyph.INFO, true)
        val restore = InfoRow(context, context.getString(R.string.restore_defaults), context.getString(R.string.restore_subtitle), Glyph.RESET, true)
        resync.setOnClickListener { onResync() }
        guide.setOnClickListener { onGuide() }
        diagnostics.setOnClickListener { onDiagnostics() }
        restore.setOnClickListener { onRestore() }
        page.content.add(groupCard(context).apply {
            add(resync); add(divider(context, 62)); add(guide); add(divider(context, 62)); add(diagnostics); add(divider(context, 62)); add(restore)
        })

        page.content.add(sectionHeader(context, context.getString(R.string.section_about)), top = context.dp(24))
        page.content.add(groupCard(context).apply {
            setPadding(context.dp(20), context.dp(22), context.dp(20), context.dp(22))
            add(textView(context, context.getString(R.string.about_name), 20f, AppleColors.LABEL, medium = true))
            add(textView(context, context.getString(R.string.about_description), 14f, AppleColors.SECONDARY), top = context.dp(8))
        })
        page.content.add(textView(context, context.getString(R.string.copyright), 12f, AppleColors.TERTIARY).apply {
            gravity = Gravity.CENTER
        }, top = context.dp(22))
    }

    override fun bind(state: SettingsUiState) {
        if (state.serviceConnected) {
            serviceRow.setValue(view.context.getString(R.string.service_connected), AppleColors.GREEN)
            serviceRow.setSubtitle(view.context.getString(R.string.service_connected_detail))
        } else {
            serviceRow.setValue(view.context.getString(R.string.service_disconnected), AppleColors.ORANGE)
            serviceRow.setSubtitle(view.context.getString(R.string.service_disconnected_detail))
        }
        val (syncText, syncColor) = when (state.syncState) {
            SyncState.LOCAL -> view.context.getString(R.string.sync_local) to AppleColors.SECONDARY
            SyncState.PENDING -> view.context.getString(R.string.sync_pending) to AppleColors.ORANGE
            SyncState.PUBLISHING -> view.context.getString(R.string.sync_publishing) to AppleColors.BLUE
            SyncState.SYNCED -> view.context.getString(R.string.sync_done) to AppleColors.GREEN
            SyncState.FAILED -> view.context.getString(R.string.sync_failed) to AppleColors.RED
        }
        syncRow.setValue(syncText, syncColor)
        syncRow.setSubtitle(if (state.frameworkName.isBlank()) "r=${state.snapshot.revision}" else "${state.frameworkName} · r=${state.snapshot.revision}")
        versionRow.setValue(view.context.getString(R.string.version_value, state.versionName, state.versionCode))
    }
}
