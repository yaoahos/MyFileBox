package com.yaoahos.myfilebox.android.data

import android.content.SharedPreferences
import com.yaoahos.myfilebox.core.ShareFolder
import com.yaoahos.myfilebox.core.Volume
import org.json.JSONArray
import org.json.JSONObject

/** 群晖首页快照的一份内容。 */
class SynoSnapshot(val shares: List<ShareFolder>, val volumes: List<Volume>)

/**
 * 群晖首页（共享文件夹 + 存储空间）的本地快照。
 *
 * 冷启动要先静默换 SID，再拉共享与卷；QuickConnect 走中继时这一段要好几秒，期间首页
 * 只能是一片空白，用户看到的就是「每次打开都要从无到有刷新一会」。把上次的结果存下来，
 * 启动时先渲染，等网络回来再静默替换，首帧就有内容。
 *
 * 只存展示字段：共享的 `items` 是进入共享后按目录拉的内容，可能上万条，不缓存。
 * 快照绑定 `server|account`（登录时写入偏好），换服务器或换账号后不会把上一台 NAS
 * 的目录顶上来。
 */
object SynoSummaryCache {

    private const val KEY_PAYLOAD = "syno_summary_cache"
    private const val KEY_OWNER = "syno_summary_owner"

    fun load(prefs: SharedPreferences, owner: String): SynoSnapshot? {
        if (owner.isBlank()) return null
        if (prefs.getString(KEY_OWNER, null) != owner) return null
        val raw = prefs.getString(KEY_PAYLOAD, null)?.takeIf { it.isNotBlank() } ?: return null
        return SynoSummaryCodec.decode(raw)
    }

    fun save(
        prefs: SharedPreferences,
        owner: String,
        shares: List<ShareFolder>,
        volumes: List<Volume>
    ) {
        if (owner.isBlank()) return
        prefs.edit()
            .putString(KEY_PAYLOAD, SynoSummaryCodec.encode(shares, volumes))
            .putString(KEY_OWNER, owner)
            .apply()
    }

    /** 退出登录 / 删除连接时清掉，避免下次换账号先闪一眼上一台 NAS 的目录。 */
    fun clear(prefs: SharedPreferences) {
        prefs.edit().remove(KEY_PAYLOAD).remove(KEY_OWNER).apply()
    }
}

/**
 * 快照的编解码，与 Android 的 SharedPreferences 解耦，便于在 JVM 单测里直接验。
 *
 * 解码必须容错：快照是「锦上添花」的数据，任何字段缺失、类型不对都只能退回无缓存，
 * 不能让首页因为一份坏 JSON 崩溃或一直空着。
 */
internal object SynoSummaryCodec {

    fun encode(shares: List<ShareFolder>, volumes: List<Volume>): String {
        val json = JSONObject()
        json.put("shares", JSONArray().apply {
            shares.forEach { share ->
                put(JSONObject().apply {
                    put("key", share.key)
                    put("title", share.title)
                    put("subtitle", share.subtitle)
                    put("count", share.count)
                    put("path", share.path)
                })
            }
        })
        json.put("volumes", JSONArray().apply {
            volumes.forEach { volume ->
                put(JSONObject().apply {
                    put("id", volume.id)
                    put("name", volume.name)
                    put("usedTb", volume.usedTb)
                    put("totalTb", volume.totalTb)
                    put("percent", volume.percent)
                    put("type", volume.type)
                })
            }
        })
        return json.toString()
    }

    fun decode(raw: String): SynoSnapshot? = runCatching {
        val json = JSONObject(raw)
        val shares = readShares(json.optJSONArray("shares"))
        val volumes = readVolumes(json.optJSONArray("volumes"))
        if (shares.isEmpty() && volumes.isEmpty()) null else SynoSnapshot(shares, volumes)
    }.getOrNull()

    private fun readShares(array: JSONArray?): List<ShareFolder> {
        if (array == null) return emptyList()
        val out = ArrayList<ShareFolder>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val key = o.optString("key").orEmpty()
            // key 是进入共享的唯一入口，缺了这条就没法展开展示，直接丢掉。
            if (key.isBlank()) continue
            out += ShareFolder(
                key = key,
                title = o.optString("title").orEmpty(),
                subtitle = o.optString("subtitle").orEmpty(),
                count = o.optInt("count", 0),
                path = o.optString("path").orEmpty()
            )
        }
        return out
    }

    private fun readVolumes(array: JSONArray?): List<Volume> {
        if (array == null) return emptyList()
        val out = ArrayList<Volume>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id").orEmpty()
            if (id.isBlank()) continue
            out += Volume(
                id = id,
                name = o.optString("name").orEmpty(),
                usedTb = o.optDouble("usedTb", 0.0),
                totalTb = o.optDouble("totalTb", 0.0),
                percent = o.optInt("percent", 0),
                type = o.optString("type").orEmpty()
            )
        }
        return out
    }
}
