package com.liquidglass.config

import android.content.Context

/** 离线草稿：服务未连接时仍可完整预览，待连接后由设置页自动同步。 */
class LocalDraftStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(): Snapshot? {
        val raw = prefs.getString(KEY_DRAFT, null) ?: return null
        return Snapshot.parse(raw)
    }

    fun hasPendingChanges(): Boolean = prefs.getBoolean(KEY_PENDING, false)

    fun save(snapshot: Snapshot, pending: Boolean) {
        prefs.edit()
            .putString(KEY_DRAFT, Publisher.encode(snapshot))
            .putBoolean(KEY_PENDING, pending)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "settings_draft"
        const val KEY_DRAFT = "snapshot"
        const val KEY_PENDING = "pending"
    }
}
