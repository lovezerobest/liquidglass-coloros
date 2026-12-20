package com.liquidglass.config

import android.content.SharedPreferences
import com.liquidglass.diag.Lg
import org.json.JSONObject

/**
 * 配置快照（schemaVersion 1）。
 *
 * 设计文档约定：模块与设置页之间只通过 libxposed Remote Preferences 的单个 key
 * [KEY_SNAPSHOT] 传递一段 JSON；宿主侧只读订阅，不做写入。
 * M0 只负责“能读到 + 能解析 + 能算版本号”，不产生任何视觉效果。
 */
data class Snapshot(
    val schemaVersion: Int = SCHEMA_VERSION,
    val revision: Long = 0L,
    val masterEnabled: Boolean = false,
    val qsEnabled: Boolean = false,
    val notificationEnabled: Boolean = false,
    val folderEnabled: Boolean = false,
    val material: MaterialConfig = MaterialConfig.DEFAULT,
    val raw: String? = null,
) {

    /** 模块是否应在这个场景上工作。首次安装默认全关。 */
    fun isSceneEnabled(scene: Scene): Boolean =
        masterEnabled && when (scene) {
            Scene.QS_TILE -> qsEnabled
            Scene.NOTIFICATION -> notificationEnabled
            Scene.FOLDER_ICON -> folderEnabled
        }

    companion object {
        const val SCHEMA_VERSION = 1
        const val KEY_SNAPSHOT = "snapshot"

        val DEFAULT = Snapshot()

        fun parse(json: String?): Snapshot {
            if (json.isNullOrBlank()) return DEFAULT
            return try {
                val o = JSONObject(json)
                val qsEnabled = o.optBoolean("qsEnabled", false)
                val notificationEnabled =
                    if (o.has("notificationEnabled")) {
                        o.optBoolean("notificationEnabled", qsEnabled)
                    } else {
                        qsEnabled
                    }
                Snapshot(
                    schemaVersion = o.optInt("schemaVersion", SCHEMA_VERSION),
                    revision = o.optLong("revision", 0L),
                    masterEnabled = o.optBoolean("masterEnabled", false),
                    qsEnabled = qsEnabled,
                    notificationEnabled = notificationEnabled,
                    folderEnabled = o.optBoolean("folderEnabled", false),
                    material = MaterialConfig.fromJson(o.optJSONObject("material")),
                    raw = json,
                )
            } catch (t: Throwable) {
                Lg.w("snapshot parse failed, fallback to defaults", t)
                DEFAULT
            }
        }
    }
}

enum class Scene(val pkg: String) {
    QS_TILE("com.android.systemui"),
    NOTIFICATION("com.android.systemui"),
    FOLDER_ICON("com.android.launcher"),
}

/**
 * 宿主侧只读配置源。
 *
 * 通过 libxposed 的 Remote Preferences 订阅设置页发布的快照；
 * 拿不到服务或读不到值时保持 [current] 为默认值（全关），不影响宿主。
 */
object ConfigStore {

    const val PREFS_GROUP = "liquid_glass"

    @Volatile
    var current: Snapshot = Snapshot.DEFAULT
        private set

    private var prefs: SharedPreferences? = null
    private var lastLoggedRevision: Long = -1L

    /** 修订变化通知（宿主侧用来在主线程重新应用材质）。 */
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(Snapshot) -> Unit>()

    fun addListener(listener: (Snapshot) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: (Snapshot) -> Unit) {
        listeners.remove(listener)
    }

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == Snapshot.KEY_SNAPSHOT) reload()
    }

    /** 绑定一个 Remote Preferences 实例并立即读一次。 */
    fun bind(sharedPreferences: SharedPreferences) {
        try {
            prefs?.unregisterOnSharedPreferenceChangeListener(listener)
        } catch (_: Throwable) {
        }
        prefs = sharedPreferences
        try {
            sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
        } catch (t: Throwable) {
            Lg.w("register remote prefs listener failed", t)
        }
        reload()
    }

    fun unbind() {
        try {
            prefs?.unregisterOnSharedPreferenceChangeListener(listener)
        } catch (_: Throwable) {
        }
        prefs = null
    }

    fun reload() {
        val raw = try {
            prefs?.getString(Snapshot.KEY_SNAPSHOT, null)
        } catch (t: Throwable) {
            Lg.w("read snapshot failed", t)
            null
        }
        val next = Snapshot.parse(raw)
        current = next
        if (next.revision != lastLoggedRevision) {
            lastLoggedRevision = next.revision
            Lg.i(
                "config revision=${next.revision} schema=${next.schemaVersion} " +
                    "master=${next.masterEnabled} qs=${next.qsEnabled} " +
                    "notification=${next.notificationEnabled} folder=${next.folderEnabled}"
            )
        }
        // 无论修订是否变化都要通知一次：首次绑定后可能要按默认值绑定/解绑材质
        for (l in listeners) {
            try {
                l(next)
            } catch (t: Throwable) {
                Lg.w("config listener failed", t)
            }
        }
    }
}
