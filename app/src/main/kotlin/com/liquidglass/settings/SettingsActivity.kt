package com.liquidglass.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.liquidglass.App
import com.liquidglass.R
import com.liquidglass.config.LocalDraftStore
import com.liquidglass.config.Publisher
import com.liquidglass.config.Snapshot
import com.liquidglass.diag.Lg
import com.liquidglass.settings.ui.AppleColors
import com.liquidglass.settings.ui.BottomTabBar
import com.liquidglass.settings.ui.HomePage
import com.liquidglass.settings.ui.MaterialPage
import com.liquidglass.settings.ui.SettingsPage
import com.liquidglass.settings.ui.SettingsUiState
import com.liquidglass.settings.ui.SyncState
import com.liquidglass.settings.ui.SystemPage
import com.liquidglass.settings.ui.add
import com.liquidglass.settings.ui.dp
import com.liquidglass.settings.ui.textView
import com.liquidglass.settings.ui.verticalLayout
import io.github.libxposed.service.XposedService

/** 原生 View 版 Apple 风格设置页：页面、组件、配置模型彼此独立，便于增加场景。 */
class SettingsActivity : Activity() {
    private lateinit var drafts: LocalDraftStore
    private lateinit var pages: List<SettingsPage>
    private lateinit var tabs: BottomTabBar
    private val handler = Handler(Looper.getMainLooper())
    private var state = SettingsUiState()
    private var currentTab = 0

    private val publishRunnable = Runnable { publishNow() }
    private val serviceListener: (XposedService?) -> Unit = { onServiceStateChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AppleColors.BACKGROUND
        window.navigationBarColor = AppleColors.SURFACE
        drafts = LocalDraftStore(this)

        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        val pending = drafts.hasPendingChanges()
        val local = drafts.read()
        val service = App.service
        val initial = when {
            service != null && !pending -> Publisher.read(service)
            local != null -> local
            else -> Publisher.read(service)
        }
        state = SettingsUiState(
            snapshot = initial,
            serviceConnected = service != null,
            syncState = when {
                pending -> SyncState.PENDING
                service != null -> SyncState.SYNCED
                else -> SyncState.LOCAL
            },
            versionName = packageInfo.versionName ?: "0.0.0",
            versionCode = packageInfo.longVersionCode.toInt(),
        )
        readFrameworkMetadata()
        drafts.save(initial, pending)

        val root = verticalLayout(this).apply { setBackgroundColor(AppleColors.BACKGROUND) }
        val pageHost = FrameLayout(this)
        pages = listOf(
            HomePage(
                this,
                onMasterChanged = { value -> updateSnapshot { copy(masterEnabled = value) } },
                onQsChanged = { value -> updateSnapshot { copy(qsEnabled = value) } },
                onNotificationChanged = { value -> updateSnapshot { copy(notificationEnabled = value) } },
                onFolderChanged = { value -> updateSnapshot { copy(folderEnabled = value) } },
            ),
            MaterialPage(this) { material -> updateSnapshot { copy(material = material) } },
            SystemPage(
                this,
                onResync = { publishNow(manual = true) },
                onGuide = { showGuide() },
                onDiagnostics = { showDiagnostics() },
                onRestore = { confirmRestore() },
            ),
        )
        pages.forEachIndexed { index, page ->
            page.view.visibility = if (index == 0) View.VISIBLE else View.GONE
            pageHost.addView(page.view, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ))
        }
        root.add(pageHost, width = ViewGroup.LayoutParams.MATCH_PARENT, height = 0, weight = 1f)
        root.add(View(this).apply { setBackgroundColor(AppleColors.SEPARATOR) }, height = dp(1))
        tabs = BottomTabBar(this) { index -> selectTab(index) }
        root.add(tabs, height = dp(70))
        setContentView(root)
        render()
        App.addServiceListener(serviceListener)
    }

    override fun onResume() {
        super.onResume()
        onServiceStateChanged()
    }

    override fun onDestroy() {
        handler.removeCallbacks(publishRunnable)
        App.removeServiceListener(serviceListener)
        super.onDestroy()
    }

    private fun selectTab(index: Int) {
        currentTab = index
        pages.forEachIndexed { i, page -> page.view.visibility = if (i == index) View.VISIBLE else View.GONE }
    }

    private fun updateSnapshot(change: Snapshot.() -> Snapshot) {
        val updated = state.snapshot.change()
        state = state.copy(
            snapshot = updated,
            syncState = if (state.serviceConnected) SyncState.PUBLISHING else SyncState.PENDING,
        )
        drafts.save(updated, pending = true)
        render()
        schedulePublish()
    }

    private fun schedulePublish() {
        handler.removeCallbacks(publishRunnable)
        if (state.serviceConnected) handler.postDelayed(publishRunnable, 320)
    }

    private fun publishNow(manual: Boolean = false) {
        handler.removeCallbacks(publishRunnable)
        val service = App.service
        if (service == null) {
            state = state.copy(serviceConnected = false, syncState = SyncState.PENDING)
            drafts.save(state.snapshot, pending = true)
            render()
            if (manual) toast(getString(R.string.saved_offline))
            return
        }
        state = state.copy(serviceConnected = true, syncState = SyncState.PUBLISHING)
        render()
        val result = Publisher.publish(service, state.snapshot)
        if (result == null) {
            state = state.copy(syncState = SyncState.FAILED)
            drafts.save(state.snapshot, pending = true)
            if (manual) toast(getString(R.string.settings_publish_failed))
        } else {
            state = state.copy(snapshot = result, syncState = SyncState.SYNCED)
            drafts.save(result, pending = false)
            Lg.i("[settings] published revision=${result.revision}")
            if (manual) toast(getString(R.string.settings_publish_ok))
        }
        render()
    }

    private fun onServiceStateChanged() {
        val wasConnected = state.serviceConnected
        val connected = App.service != null
        state = state.copy(serviceConnected = connected)
        readFrameworkMetadata()
        if (connected) {
            if (drafts.hasPendingChanges()) {
                state = state.copy(syncState = SyncState.PENDING)
                render()
                publishNow()
            } else {
                if (!wasConnected) {
                    val remote = Publisher.read(App.service)
                    state = state.copy(snapshot = remote, syncState = SyncState.SYNCED)
                    drafts.save(remote, pending = false)
                } else if (state.syncState != SyncState.FAILED) {
                    state = state.copy(syncState = SyncState.SYNCED)
                }
                render()
            }
        } else {
            state = state.copy(
                syncState = if (drafts.hasPendingChanges()) SyncState.PENDING else SyncState.LOCAL,
            )
            render()
        }
    }

    private fun readFrameworkMetadata() {
        val service = App.service ?: return
        state = state.copy(
            frameworkName = runCatching { service.frameworkName }.getOrDefault(""),
            apiVersion = runCatching { service.apiVersion }.getOrDefault(0),
        )
    }

    private fun render() {
        if (::pages.isInitialized) pages.forEach { it.bind(state) }
    }

    private fun showGuide() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.guide))
            .setMessage(getString(R.string.guide_body))
            .setPositiveButton(getString(R.string.close), null)
            .show()
    }

    private fun showDiagnostics() {
        val service = App.service
        val scope = runCatching { service?.scope?.joinToString(", ") }.getOrNull().orEmpty()
        val report = buildString {
            append("Framework: ").append(if (state.serviceConnected) state.frameworkName else "Not connected").append('\n')
            append("API: ").append(state.apiVersion).append('\n')
            append("Scope: ").append(scope.ifBlank { "Unavailable" }).append('\n')
            append("Version: ").append(state.versionName).append(" (").append(state.versionCode).append(")\n")
            append("Revision: ").append(state.snapshot.revision).append('\n')
            append("Sync: ").append(state.syncState.name).append("\n\n")
            append(state.snapshot.raw ?: Publisher.encode(state.snapshot))
        }
        val text = TextView(this).apply {
            this.text = report
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        val scroll = ScrollView(this).apply { addView(text) }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.diagnostics))
            .setView(scroll)
            .setNeutralButton(getString(R.string.copy_config)) { _, _ -> copyConfig() }
            .setPositiveButton(getString(R.string.close), null)
            .show()
    }

    private fun copyConfig() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), Publisher.encode(state.snapshot)))
        toast(getString(R.string.copied))
    }

    private fun confirmRestore() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.restore_defaults))
            .setMessage(getString(R.string.restore_message))
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.confirm_restore)) { _, _ ->
                updateSnapshot { Snapshot.DEFAULT }
            }
            .show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
