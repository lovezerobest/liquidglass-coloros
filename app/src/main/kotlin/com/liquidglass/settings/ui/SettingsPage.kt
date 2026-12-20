package com.liquidglass.settings.ui

import android.view.View
import com.liquidglass.config.Snapshot

enum class SyncState { LOCAL, PENDING, PUBLISHING, SYNCED, FAILED }

data class SettingsUiState(
    val snapshot: Snapshot = Snapshot.DEFAULT,
    val serviceConnected: Boolean = false,
    val frameworkName: String = "",
    val apiVersion: Int = 0,
    val syncState: SyncState = SyncState.LOCAL,
    val versionName: String = "",
    val versionCode: Int = 0,
)

interface SettingsPage {
    val view: View
    fun bind(state: SettingsUiState)
}
