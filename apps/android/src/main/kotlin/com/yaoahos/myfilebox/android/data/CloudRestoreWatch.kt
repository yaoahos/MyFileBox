package com.yaoahos.myfilebox.android.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 「删掉的图片 / 视频又被系统相册云备份放回原处」的检测与上报。
 *
 * 口径完全跟进 MyPurePlayer 的 2026-12-15 收敛版。
 *
 * ## 为什么删干净了还是会被送回来
 *
 * 本应用的删除链路是标准做法：文件 rename 进 `Android/media/<包名>/.trash`
 * （已离开媒体目录），随后把 MediaStore 那一行删掉。但**厂商云相册不认这套**：
 * 小米只认「在相册里删并勾选同时删云端」，云相册看到本地副本消失会当成
 * 「这台设备丢了」而补回来；华为在关闭图库同步期间用第三方删本地，
 * 重开同步后也会把云端数据再同步一遍。
 *
 * 这属于云服务策略，App 层没有强制手段——能做的只有「发现并把处理路径指给用户」。
 *
 * ## 机制：持久待观察清单（已取消固定观察窗口）
 *
 *  · 删除时把 `{原路径, 大小, 来源, 时间}` 落盘到
 *    `files/cloud_restore_pending.json`，保留 [PENDING_TTL_MS]（7 天）；
 *  · 每次本地扫描后 [checkPending] 复核清单，命中就打标记并从清单移除；
 *  · 恢复/还原流程 [suspendWatch] 先把条目置 paused（防止扫描把用户自己
 *    恢复出来的文件误标），成功后 [completeWatch] 删除条目，失败则 [resumeWatch]。
 *
 * 早先那版在内存里跑 90 秒、6 次采样，两个硬伤：**只覆盖 90 秒**（云备份
 * 几小时后才回填就永远发现不了）、**进程一退就丢**。持久清单把两条都解决。
 *
 * ## 图片不能照搬「按字节数比对」
 *
 * MyPurePlayer 只处理视频，回填的是同一份文件，按 ±4KB 比对即可。图片不同：
 * 云相册回填常是**降分辨率后的版本**（「优化存储」后本地只留缩略版），
 * 字节数可能只有原来的几十分之一，按字节数会漏报。所以图片额外记录宽高，
 * 按「宽高比一致 + 宽高不得大于原图」判定（见 [isRestoredCopy]）。
 */
object CloudRestoreWatch {

    private const val TAG = "CloudRestore"

    /** 查媒体库 URI 的次数与间隔：scan 发出到索引可见有延迟。 */
    private const val LOOKUP_RETRIES = 3
    private const val LOOKUP_RETRY_DELAY_MS = 200L

    /** 待复核的一条登记。 */
    private data class Pending(
        val size: Long,
        val origin: CloudRestoreMarks.Origin,
        val at: Long,
        val paused: Boolean,
        /** 图片才有：删除前的宽高，用于「是否只是降分辨率」的判定。0 表示未知。 */
        val width: Int,
        val height: Int
    )

    private const val PENDING_FILE = "cloud_restore_pending.json"
    private const val PENDING_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private val pendingMutex = Mutex()

    private fun pendingFile(context: Context): File =
        File(context.applicationContext.filesDir, PENDING_FILE)

    private data class PendingRead(
        val map: LinkedHashMap<String, Pending>,
        /** 解析时丢弃了过期/无效条目或文件损坏，需要回写清理 */
        val dirty: Boolean
    )

    private fun readPendingLocked(context: Context): PendingRead {
        val out = LinkedHashMap<String, Pending>()
        val file = pendingFile(context)
        if (!file.exists()) return PendingRead(out, dirty = false)
        var dirty = false
        val now = System.currentTimeMillis()
        runCatching {
            val arr = org.json.JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                if (o == null) {
                    dirty = true
                    continue
                }
                val path = o.optString("path")
                val at = o.optLong("at")
                if (path.isBlank() || at <= 0L || now - at > PENDING_TTL_MS) {
                    dirty = true
                    continue
                }
                val origin = runCatching {
                    CloudRestoreMarks.Origin.valueOf(
                        o.optString("origin", CloudRestoreMarks.Origin.TRASH.name)
                    )
                }.getOrDefault(CloudRestoreMarks.Origin.TRASH)
                out[path] = Pending(
                    size = o.optLong("size", 0L),
                    origin = origin,
                    at = at,
                    paused = o.optBoolean("paused", false),
                    width = o.optInt("w", 0),
                    height = o.optInt("h", 0)
                )
            }
        }.onFailure {
            dirty = true
            android.util.Log.w(TAG, "读取待观察清单失败：${it.javaClass.simpleName}")
        }
        return PendingRead(out, dirty)
    }

    private fun writePendingLocked(context: Context, map: Map<String, Pending>) {
        val file = pendingFile(context)
        if (map.isEmpty()) {
            // 清空/过期后直接删文件：下次扫描只做一次 File.exists() 就返回。
            runCatching { file.delete() }
            return
        }
        runCatching {
            val arr = org.json.JSONArray()
            map.forEach { (path, p) ->
                arr.put(
                    org.json.JSONObject()
                        .put("path", path)
                        .put("size", p.size)
                        .put("origin", p.origin.name)
                        .put("at", p.at)
                        .put("paused", p.paused)
                        .put("w", p.width)
                        .put("h", p.height)
                )
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file)) tmp.delete()
        }.onFailure {
            android.util.Log.w(TAG, "写入待观察清单失败：${it.javaClass.simpleName}")
        }
    }

    private suspend fun updatePending(
        context: Context,
        block: (MutableMap<String, Pending>) -> Boolean
    ) = withContext(Dispatchers.IO) {
        pendingMutex.withLock {
            val read = readPendingLocked(context)
            val changed = block(read.map)
            if (changed || read.dirty) writePendingLocked(context, read.map)
        }
    }

    /**
     * 删除前的媒体身份快照。
     *
     * **必须在删除前、在 IO 线程上采集**（那时文件还在，宽高与大小都读得到）。
     */
    data class Expectation(
        val path: String,
        /** 是否图片：图片按宽高比判定（允许降分辨率），视频按字节数判定。 */
        val image: Boolean,
        val sizeBytes: Long,
        val width: Int = 0,
        val height: Int = 0
    )

    /**
     * 删除成功后登记到持久清单。
     *
     * 挂起直到写完：调用方随后会立刻触发本地扫描，同步登记可避免
     * 「扫描先于清单写入」导致漏检。
     */
    suspend fun watchAfterDelete(context: Context, expectations: List<Expectation>) {
        val targets = expectations.filter { it.path.isNotBlank() }.distinctBy { it.path }
        if (targets.isEmpty()) return
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        updatePending(app) { map ->
            targets.forEach { e ->
                map[e.path] = Pending(
                    size = e.sizeBytes,
                    origin = CloudRestoreMarks.Origin.TRASH,
                    at = now,
                    // **新一轮删除要清掉上一轮留下的 paused**：那是针对某一次
                    // 恢复动作的，不是永久免疫；不清的话该路径会永远留在 paused，
                    // 之后系统相册真的写回也不会被标记。
                    paused = false,
                    // 非图片不记宽高：视频按字节数比对，抽帧取宽高很贵且没必要。
                    width = if (e.image) e.width else 0,
                    height = if (e.image) e.height else 0
                )
            }
            true
        }
    }

    /**
     * 本地扫描后复核持久清单：几小时后（或重启后）才被云同步放回的文件在这里补打标记。
     *
     * 读取时顺带清理过期/损坏条目，全部清空则删除清单文件。
     * 由本地刷新在后台协程里调用，不阻塞列表发布。
     */
    suspend fun checkPending(context: Context): List<Pair<String, CloudRestoreMarks.Origin>> =
        withContext(Dispatchers.IO) {
        val app = context.applicationContext
        if (!pendingFile(app).exists()) return@withContext emptyList()
        val matched = pendingMutex.withLock {
            val read = readPendingLocked(app)
            val map = read.map
            val found = mutableListOf<Pair<String, CloudRestoreMarks.Origin>>()
            val it = map.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                val p = e.value
                if (p.paused) continue
                if (!isRestoredCopy(e.key, p)) continue
                found += e.key to p.origin
                it.remove()
            }
            if (found.isNotEmpty() || read.dirty) writePendingLocked(app, map)
            found
        }
        if (matched.isEmpty()) return@withContext emptyList()
        CloudRestoreMarks.load(app)
        matched.forEach { (path, p) ->
            android.util.Log.w(TAG, "系统相册把已删除的文件放回原处（延迟检测）")
            CloudRestoreMarks.mark(app, path, p)
        }
        matched
    }

    /**
     * 原路径上现在的这份，是否就是「被回填的那一份」。
     *
     * 2026-12-18 修正：此前图片宽高是在**删完之后按原路径读**的，而那时文件已经
     * 搬进回收站，必然读到 0，于是降分辨率回填只能按 ±4KB 字节数比对，用户反馈
     * 「相册恢复的是优化过的小图，软件识别不出」。现在删除前就采集宽高（见
     * `AppViewModelDelete`），并放宽到以下口径：
     *  · 同路径重新出现、且没有明显变得更大（> 原大小 5% + 4KB）就算回填；
     *  · 有原始宽高时，等比缩小或 EXIF 旋转 90° 都算；
     *  · 没有宽高（旧清单 / 读图失败）时，只要不大于原图就算，避免继续漏报。
     *
     * 用户主动「还原」会先 suspend/complete 观察条目，不会被这里误标。
     */
    private fun isRestoredCopy(path: String, p: Pending): Boolean {
        val f = File(path)
        if (!f.isFile) return false
        val bounds = if (p.width > 0 && p.height > 0) readImageBounds(f) else null
        return restoredCopyMatches(
            currentSize = f.length(),
            originalSize = p.size,
            currentWidth = bounds?.first ?: 0,
            currentHeight = bounds?.second ?: 0,
            originalWidth = p.width,
            originalHeight = p.height
        )
    }

    /**
     * 纯计算的回填判定，供单测覆盖。
     *
     * 判据有意宽松：能观察的条目已经是「删掉的文件原路径上又冒出了文件」，
     * 而用户主动还原会暂停/删除观察条目。与其为了排除极小概率的同名新建文件
     * 而漏掉云相册的优化小图，不如标出来让用户自己决定「忽略」。
     */
    internal fun restoredCopyMatches(
        currentSize: Long,
        originalSize: Long,
        currentWidth: Int,
        currentHeight: Int,
        originalWidth: Int,
        originalHeight: Int
    ): Boolean {
        if (currentSize <= 0L) return false
        if (originalSize > 0L && currentSize > originalSize * 1.05f + 4096L) return false
        if (originalWidth <= 0 || originalHeight <= 0) return true
        if (currentWidth <= 0 || currentHeight <= 0) return true
        val expected = originalWidth.toFloat() / originalHeight.toFloat()
        val actual = currentWidth.toFloat() / currentHeight.toFloat()
        val sameRatio = kotlin.math.abs(actual - expected) / expected <= 0.10f &&
            currentWidth <= originalWidth * 1.02f &&
            currentHeight <= originalHeight * 1.02f
        // 云相册有时会按 EXIF 把图片旋转 90° 后回写，宽高互换也算同一张。
        val rotated = expected != 0f &&
            kotlin.math.abs(actual - 1f / expected) / (1f / expected) <= 0.10f &&
            currentWidth <= originalHeight * 1.02f &&
            currentHeight <= originalWidth * 1.02f
        return sameRatio || rotated
    }

    /** 只读图片头取宽高（`inJustDecodeBounds`），不解码像素。 */
    private fun readImageBounds(file: File): Pair<Int, Int>? = runCatching {
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
        opts.outWidth to opts.outHeight
    }.getOrNull()

    // 注：旧实现里还有一个 `sameMediaFile(live, expectedName, expectedSize)`
    // （判据是「文件名一致 + 不超过原大小 1.05 倍），已在 2026-12-17 移除。
    //
    // 它导致了用户报的「视频和图片还原都会产生重复文件，不过图片会消除感叹号标记，
    // 视频不会」：视频被相册转码后体积变化大，按字节比必然失败 → 判成「不是同一份」
    // → 照常搬出 `xxx (1).mp4`。现在还原流程改判「原路径是否已存在同名文件」
    // （见 `AppViewModel.restoreRecycle`），对图片与视频完全一致，无需这个函数。
    // 删掉而不是留着，是因为留着就会有下一个调用点复用它，把这个问题带回来。

    /**
     * 采集删除前的媒体身份快照（含图片宽高）。
     *
     * **必须在后台调用**：读图片头是磁盘 IO。
     */
    fun expectationsOf(entries: List<Pair<String, Long>>, images: (String) -> Boolean): List<Expectation> =
        entries.map { (path, size) ->
            val image = images(path)
            val bounds = if (image && size > 0L) readImageBounds(File(path)) else null
            Expectation(
                path = path,
                image = image,
                sizeBytes = size,
                width = bounds?.first ?: 0,
                height = bounds?.second ?: 0
            )
        }

    /**
     * 暂停观察这些路径：用户已经开始「恢复」它们，之后出现在原路径上的文件
     * 是恢复出来的，不是系统相册写回的，不能再打标记。
     *
     * 把持久清单里的对应条目置为 paused（落盘），这样恢复过程中触发的本地扫描
     * 以及进程重启后的延迟复核都不会把用户自己还原出来的文件误标。
     */
    suspend fun suspendWatch(context: Context, paths: Collection<String>) {
        val clean = paths.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        val app = context.applicationContext
        updatePending(app) { map ->
            var changed = false
            clean.forEach { path ->
                val cur = map[path] ?: return@forEach
                if (!cur.paused) {
                    map[path] = cur.copy(paused = true)
                    changed = true
                }
            }
            changed
        }
    }

    /** 恢复流程结束后重新允许观察（只用于**失败**路径：文件没动，系统相册仍可能写回）。 */
    suspend fun resumeWatch(context: Context, paths: Collection<String>) {
        val clean = paths.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        val app = context.applicationContext
        updatePending(app) { map ->
            var changed = false
            clean.forEach { path ->
                val cur = map[path] ?: return@forEach
                if (cur.paused) {
                    map[path] = cur.copy(paused = false)
                    changed = true
                }
            }
            changed
        }
    }

    /**
     * 恢复成功后直接删除这些路径的待观察条目。
     *
     * 用户已经主动把库里那份搬回原路径，这次删除的恢复问题已经处理完；
     * 之后若再删除，[watchAfterDelete] 会登记新条目。直接删除可避免清单
     * 随恢复操作不断积累无效条目。
     */
    suspend fun completeWatch(context: Context, paths: Collection<String>) {
        val clean = paths.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        val app = context.applicationContext
        updatePending(app) { map ->
            var changed = false
            clean.forEach { path -> if (map.remove(path) != null) changed = true }
            changed
        }
    }

    /**
     * 查这个文件在媒体库里的 `content://media/...` URI。
     *
     * 云同步刚写回时 **MediaStore 还没收录它**，一次查不到很正常——那会让
     * 跳相册退化成「只打开相册首页」（「第一次只打开了所在目录」就是这个）。
     * 所以先扫一次建立索引，再最多查 [LOOKUP_RETRIES] 次。
     *
     * **这是 ContentResolver 查询，必须在后台调用**（调用方在 IO 上取）。
     */
    suspend fun mediaUriFor(context: Context, path: String): String? =
        withContext(Dispatchers.IO) {
            if (path.isBlank()) return@withContext null
            runCatching {
                android.media.MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
            }
            repeat(LOOKUP_RETRIES) { attempt ->
                lookupMediaUri(context, path)?.let { return@withContext it }
                if (attempt < LOOKUP_RETRIES - 1) delay(LOOKUP_RETRY_DELAY_MS)
            }
            null
        }

    /** 在 `Files` 表里按 `_DATA` 找这一行，再用它的 id 拼出图片 / 视频两种 URI。 */
    private fun lookupMediaUri(context: Context, path: String): String? {
        val dataCol = android.provider.MediaStore.MediaColumns.DATA
        val filesUri = android.provider.MediaStore.Files.getContentUri("external")
        val found = runCatching {
            context.contentResolver.query(
                filesUri,
                arrayOf(
                    android.provider.MediaStore.MediaColumns._ID,
                    // MEDIA_TYPE 在 MediaColumns 上没有同名常量，用 Files.FileColumns 的
                    // （两者是同一个列名，Files 表就是它定义的）。
                    android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE
                ),
                "$dataCol=?",
                arrayOf(path),
                null
            )?.use { c ->
                if (!c.moveToFirst()) null else c.getLong(0) to c.getInt(1)
            }
        }.getOrNull() ?: return null
        val (id, mediaType) = found
        // MEDIA_TYPE：1=图片 2=视频 3=音频。用对应的表拼 URI——相册只认自己那类表的地址。
        val base = when (mediaType) {
            android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE ->
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO ->
                android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> filesUri
        }
        return "$base/$id"
    }
}
