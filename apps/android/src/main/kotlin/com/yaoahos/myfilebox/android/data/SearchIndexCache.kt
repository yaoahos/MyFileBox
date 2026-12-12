package com.yaoahos.myfilebox.android.data

import android.content.SharedPreferences
import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import com.yaoahos.myfilebox.core.FileKinds
import org.json.JSONArray
import org.json.JSONObject

/**
 * 远端搜索索引的本地快照（群晖 + 网络位置）。
 *
 * ## 为什么需要
 *
 * 旧实现的索引只活在内存（`searchIndexSyno` / `searchIndexNet`），后果有三层：
 * 1. 每次冷启动进搜索页都要重新遍历一遍共享 / 连接，走中继时是几十次 LIST 请求，
 *    用户看到的就是「每次搜索前都要先建一次索引」；
 * 2. 索引建到一半切走页面（`searchIndexJob` 被 cancel）就全丢，下次又要重来；
 * 3. 建索引期间的「正在建立索引…」把搜索变成了「先等索引」。
 *
 * 落到本地以后，冷启动第一帧就有可搜的条目，后台再补差异。
 *
 * ## 只存能搜的东西
 *
 * 搜索只按**名称 + 后缀 + 路径前缀**匹配，所以条目只保留 `name / path / kind /
 * sizeBytes / modified / folder`。缩略图、mime、子项数都不进快照——它们对搜索无用，
 * 却能让快照体积翻几倍。
 *
 * 快照绑定 `owner`（服务器|账号 / 连接 id 集合），换 NAS、改连接配置后旧索引立即失效，
 * 不会把上一台设备的目录搜出来。
 */
object SearchIndexCache {

    private const val KEY_SYNO = "search_index_syno"
    private const val KEY_SYNO_OWNER = "search_index_syno_owner"
    private const val KEY_NET = "search_index_net"
    private const val KEY_NET_OWNER = "search_index_net_owner"

    /** 群晖索引的归属键：与首页快照同一口径（登录时写入的 server|account）。 */
    fun synoOwner(server: String, account: String): String =
        if (server.isBlank()) "" else "$server|$account"

    /** 网络索引的归属键：连接 id + 根路径，任一变化都让旧索引失效。 */
    fun netOwner(connections: List<Pair<String, String>>): String =
        connections.joinToString("|") { "${it.first}@${it.second}" }

    fun loadSyno(prefs: SharedPreferences, owner: String): List<FileEntry>? {
        if (owner.isBlank()) return null
        if (prefs.getString(KEY_SYNO_OWNER, null) != owner) return null
        return decode(prefs.getString(KEY_SYNO, null))
    }

    fun loadNet(prefs: SharedPreferences, owner: String): Map<String, List<FileEntry>>? {
        if (owner.isBlank()) return null
        if (prefs.getString(KEY_NET_OWNER, null) != owner) return null
        val raw = prefs.getString(KEY_NET, null)?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val ids = root.keys()
            buildMap {
                while (ids.hasNext()) {
                    val id = ids.next()
                    put(id, decodeArray(root.optJSONArray(id) ?: JSONArray()))
                }
            }
        }.getOrNull()
    }

    fun saveSyno(prefs: SharedPreferences, owner: String, entries: List<FileEntry>) {
        if (owner.isBlank()) return
        prefs.edit()
            .putString(KEY_SYNO, encode(entries))
            .putString(KEY_SYNO_OWNER, owner)
            .apply()
    }

    fun saveNet(prefs: SharedPreferences, owner: String, index: Map<String, List<FileEntry>>) {
        if (owner.isBlank()) return
        val root = JSONObject()
        index.forEach { (id, entries) -> root.put(id, encodeArray(entries)) }
        prefs.edit()
            .putString(KEY_NET, root.toString())
            .putString(KEY_NET_OWNER, owner)
            .apply()
    }

    fun clearSyno(prefs: SharedPreferences) {
        prefs.edit().remove(KEY_SYNO).remove(KEY_SYNO_OWNER).apply()
    }

    fun clearNet(prefs: SharedPreferences) {
        prefs.edit().remove(KEY_NET).remove(KEY_NET_OWNER).apply()
    }

    // ------------------------------------------------------------ 编解码

    private fun encode(entries: List<FileEntry>): String = encodeArray(entries).toString()

    /** 编码为 JSON 数组，internal 以便单测直接验往返（不依赖 SharedPreferences）。 */
    internal fun encodeArray(entries: List<FileEntry>): JSONArray {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("n", e.name)
                    .put("p", e.path)
                    .put("k", e.kind.name)
                    .put("s", e.sizeBytes)
                    .put("m", e.modified)
                    .put("f", e.folder)
            )
        }
        return arr
    }

    /** 解不开就当作没有缓存：索引是加速手段，不能因为一份坏 JSON 让搜索直接报空。 */
    internal fun decode(raw: String?): List<FileEntry>? {
        val text = raw?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            decodeArray(JSONObject("{\"v\":$text}").optJSONArray("v") ?: JSONArray())
        }.getOrNull()
    }

    internal fun decodeArray(arr: JSONArray): List<FileEntry> {
        val out = ArrayList<FileEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("n")
            if (name.isBlank()) continue
            val kind = runCatching { FileKind.valueOf(o.optString("k", "FILE")) }
                .getOrDefault(FileKinds.of(name))
            out += FileEntry(
                id = o.optString("p").ifBlank { name },
                name = name,
                kind = kind,
                folder = o.optString("f"),
                path = o.optString("p"),
                sizeBytes = o.optLong("s", 0L),
                modified = o.optLong("m", 0L)
            )
        }
        return out
    }
}
