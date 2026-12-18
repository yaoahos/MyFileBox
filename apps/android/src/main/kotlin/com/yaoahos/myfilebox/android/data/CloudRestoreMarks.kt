package com.yaoahos.myfilebox.android.data

import android.content.Context
import com.yaoahos.myfilebox.core.RecycleItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 「这份图片 / 视频被系统相册云备份放回了原处」的持久标记，**永不自动消除**。
 *
 * 口径完全取自 MyPurePlayer 的 `CloudRestoreMarks`（2026-12-14 方案定稿）：
 *
 *  · **两份就两份**。回收站里那份照常保留；原位置被云备份补回来的这份也照常展示。
 *  · 被补回来的那份打感叹号，说明「这是被恢复的，要根治得去相册里删 / 关掉同步」。
 *  · 感叹号不自动消除：去相册删掉、或把本地这份再删一次，云端那份都还在。
 *  · 用户可「忽略」（二次确认后摘除标记）；之后云备份再补一次，是新的一次，重新标记。
 *  · 唯一自动清除：用户在回收站里点「恢复」——那份搬回原位置，重复消失。
 *
 * 存储 `files/cloud_restored.json`：只存原路径、标记时间与来源，不缓存文件信息。
 */
object CloudRestoreMarks {

    private const val TAG = "CloudRestoreMarks"
    private const val FILE_NAME = "cloud_restored.json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 标记来源：只用于文案措辞（回收站里还有一份），不改变处置方式。 */
    enum class Origin { TRASH }

    data class Mark(val at: Long, val origin: Origin)

    private val _marks = MutableStateFlow<Map<String, Mark>>(emptyMap())
    val marks: StateFlow<Map<String, Mark>> = _marks.asStateFlow()

    private var loaded = false

    private fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        if (loaded) return@withContext
        loaded = true
        val f = file(context)
        if (!f.exists()) return@withContext
        runCatching {
            val arr = JSONArray(f.readText())
            val map = buildMap {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.optString("path")
                    val at = o.optLong("at")
                    val origin = runCatching {
                        Origin.valueOf(o.optString("origin", Origin.TRASH.name))
                    }.getOrDefault(Origin.TRASH)
                    if (path.isNotBlank() && at > 0L) put(path, Mark(at, origin))
                }
            }
            _marks.value = map
        }.onFailure {
            android.util.Log.w(TAG, "读取恢复标记失败：${it.javaClass.simpleName}")
        }
    }

    private fun persist(context: Context) {
        val snapshot = _marks.value
        scope.launch {
            runCatching {
                val arr = JSONArray()
                snapshot.forEach { (path, mark) ->
                    arr.put(
                        JSONObject()
                            .put("path", path)
                            .put("at", mark.at)
                            .put("origin", mark.origin.name)
                    )
                }
                val f = file(context)
                val tmp = File(f.parentFile, "${f.name}.tmp")
                tmp.writeText(arr.toString())
                if (!tmp.renameTo(f)) tmp.delete()
            }.onFailure {
                android.util.Log.w(TAG, "写入恢复标记失败：${it.javaClass.simpleName}")
            }
        }
    }

    fun mark(context: Context, path: String, origin: Origin = Origin.TRASH) {
        if (path.isBlank()) return
        _marks.value = _marks.value + (path to Mark(System.currentTimeMillis(), origin))
        persist(context)
    }

    fun isMarked(path: String?): Boolean =
        !path.isNullOrBlank() && _marks.value.containsKey(path)

    fun markOf(path: String?): Mark? =
        if (path.isNullOrBlank()) null else _marks.value[path]

    /** 摘掉标记：回收站恢复，或用户执行「忽略」并确认。 */
    fun clear(context: Context, path: String) {
        if (path.isBlank() || !_marks.value.containsKey(path)) return
        _marks.value = _marks.value - path
        persist(context)
    }

    /**
     * 按**文件名兜底**摘除标记（配合 [clear] 使用）。
     *
     * ## 为什么需要这一层
     *
     * 用户在应用内还原一条带感叹号的图片 / 视频时，标记必须消失。但标记的键
     * 是「删除那一刻的绝对路径」，而还原可能落到**另一个路径**：
     *  · 原位置已有同名文件 → `restoreRecycle` 会改名成 `xxx (1).jpg`；
     *  · 认领回来的孤儿条目 → 落到下载目录。
     *
     * 这两条路径都与标记键不同，只按 [clear] 会出现「还原完成了，原位置那份
     * 感叹号还在」——用户 2026-12-15 的原话。
     *
     * 更关键的是：**用户的心智模型是「我把它从回收站拿回来了，就别再提示」**，
     * 而不是「这条绝对路径的提示要消失」。所以按文件名把同名的标记一并摘掉，
     * 才符合这个模型。
     *
     * 只按文件名、不跨目录范围限制：同名但确实是另一张照片的情况极少，
     * 而漏清的代价（用户反复看到已经处理过的提示）明显更大。
     */
    fun clearByName(context: Context, name: String) {
        if (name.isBlank()) return
        val hit = _marks.value.keys.filter { File(it).name == name }
        if (hit.isEmpty()) return
        _marks.value = _marks.value - hit.toSet()
        persist(context)
    }

    /**
     * 原位置被相册还原后，这份文件当前实际还剩几份。
     *
     * 原位置那份一定存在（用户就是点它的感叹号），回收站里若还留着当时删掉的
     * 同名同路径条目才是 2 份；清空回收站 / 自动清理 / 手动彻底删除后只剩 1 份，
     * 不能继续显示固定的「2 份」。
     */
    fun copyCountAfterRestore(path: String, recycle: List<RecycleItem>): Int {
        val clean = path.trimEnd('/')
        if (clean.isBlank()) return 1
        val leftInTrash = recycle.count {
            !it.isFolder && it.originalPath.trimEnd('/') == clean
        }
        return 1 + leftInTrash
    }

    fun clearAll(context: Context) {
        if (_marks.value.isEmpty()) return
        _marks.value = emptyMap()
        persist(context)
    }
}
