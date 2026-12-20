package com.liquidglass.config

import com.liquidglass.diag.Lg
import io.github.libxposed.service.XposedService
import org.json.JSONObject

/**
 * 设置页 → 宿主的唯一写入口。
 *
 * 只写一个 key：`liquid_glass/snapshot`，内容是一段自校验的 JSON 快照。
 * 每次写入都会把 revision 推成当前时间戳，宿主侧据此判断是否需要重新应用。
 */
object Publisher {

    private const val TAG = "[publish]"

    fun encode(snapshot: Snapshot): String = JSONObject().apply {
        put("schemaVersion", snapshot.schemaVersion)
        put("revision", snapshot.revision)
        put("masterEnabled", snapshot.masterEnabled)
        put("qsEnabled", snapshot.qsEnabled)
        put("notificationEnabled", snapshot.notificationEnabled)
        put("folderEnabled", snapshot.folderEnabled)
        put("material", snapshot.material.toJson())
    }.toString()

    /** 读取宿主当前发布的快照（没有则返回默认值）。 */
    fun read(service: XposedService?): Snapshot {
        val prefs = try {
            service?.getRemotePreferences(ConfigStore.PREFS_GROUP)
        } catch (t: Throwable) {
            Lg.w("$TAG getRemotePreferences failed", t)
            null
        } ?: return Snapshot.DEFAULT
        val raw = try {
            prefs.getString(Snapshot.KEY_SNAPSHOT, null)
        } catch (t: Throwable) {
            Lg.w("$TAG read snapshot failed", t)
            null
        }
        return Snapshot.parse(raw)
    }

    /**
     * 写入快照，并用读回校验确认宿主侧真的看到了新 revision。
     * @return 校验通过的快照；失败返回 null
     */
    fun publish(service: XposedService?, snapshot: Snapshot): Snapshot? {
        if (service == null) {
            Lg.w("$TAG framework service not bound, refuse to publish")
            return null
        }
        val next = snapshot.copy(revision = System.currentTimeMillis())
        val json = encode(next)
        val ok = try {
            service.getRemotePreferences(ConfigStore.PREFS_GROUP)
                .edit()
                .putString(Snapshot.KEY_SNAPSHOT, json)
                .commit()
        } catch (t: Throwable) {
            Lg.w("$TAG write failed", t)
            false
        }
        if (!ok) {
            Lg.w("$TAG commit returned false")
            return null
        }
        val readBack = read(service)
        return if (readBack.revision == next.revision) {
            Lg.i("$TAG published revision=${next.revision} $json")
            readBack
        } else {
            Lg.w("$TAG read-back mismatch: wrote ${next.revision}, got ${readBack.revision}")
            null
        }
    }
}
