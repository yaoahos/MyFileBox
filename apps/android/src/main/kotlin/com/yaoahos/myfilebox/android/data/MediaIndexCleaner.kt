package com.yaoahos.myfilebox.android.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yaoahos.myfilebox.core.FileKind
import java.io.File

/**
 * 本地删除后把文件从**系统媒体库索引**里摘掉。
 *
 * ## 实测结论（2026-12-17，K20Pro / HyperOS，adb 受控实验）
 *
 * 这一节记录**被实测推翻的旧假设**，避免后人再照着错的推断改一遍。
 *
 * 旧假设：文件 rename 走后「MediaStore 里那一行还在」，所以要显式删行。
 *
 * 实测（造 200KB 测试视频 → 扫描入库 `_id=3115` → `mv` 到别的路径）：
 *
 * ```
 * content query --uri content://media/external/video/media --where "_data LIKE '%mfb_v2%'"
 *   → No result found.
 * content query --uri .../video/media/3115          // 按 _id 直查，绕过 DATA
 *   → No result found.
 * ```
 *
 * **文件一离开原路径，MediaProvider 立即把那一行移除**（连 `_id` 都查不到）。
 * 也就是说：MediaStore 索引**不需要我们手动清理**，系统自己会清。
 *
 * 那么「删了视频，相册里还有、点开播不了」的残留**不在 MediaStore**，
 * 而在**相册应用自己的一套缓存/数据库**（小米相册：`Android/data/com.miui.gallery/`
 * 下的缓存，以及它自己的 `media.db`）。第三方应用无权读写那套数据。
 *
 * 因此本类的定位调整为：**兜底 + 通知刷新**，而不是「主力清理」。
 *  · 兜底：个别 ROM（或 MediaStore 尚未反应过来时）仍可能有残留行，按 URI 删一次；
 *  · 通知刷新：删完后主动触发一次媒体变更通知，让相册自己重新拉取索引。
 *
 * ## 为什么保留三表删除而不是删掉这个类
 *
 * 不同 ROM 行为不一致：实测机（HyperOS）会自动清，但没有证据表明所有 ROM 都这样
 * （Android 10 早期版本的 `files` 表就长期留着僵尸行）。保留一条幂等的兜底路径，
 * 代价是每次删除多几次 query，收益是覆盖未知 ROM。
 *
 * ## 静默保证
 *
 * 调用方一定是在**已经成功删除文件之后**才来这里，所以任何失败都只影响索引整洁度，
 * 绝不能让删除主流程报错或回滚——全部吞掉异常，最多退回原来的「相册里留一条僵尸」。
 */
internal object MediaIndexCleaner {

    /**
     * 外部存储的卷名。
     *
     * `MediaStore.VOLUME_EXTERNAL` 是 API 29 才引入的常量，而本项目 minSdk 是 26；
     * 直接引用会在旧机上被判为「需要更高 API」。它的值就是 `"external"`，
     * 用字面量既等价又全版本可用（lint 的 InlinedApi 告警也因此消失）。
     */
    private const val EXTERNAL_VOLUME = "external"

    /** 相册关心的是图片与视频；文档、压缩包不在系统相册的范围里，删索引无意义。 */
    fun shouldClean(kind: FileKind): Boolean = kind == FileKind.IMAGE || kind == FileKind.VIDEO

    /**
     * 把这些路径从媒体库摘掉（**不删物理文件**，文件必须已经被搬走）。
     *
     * @param paths 已离开原位置的绝对路径
     */
    fun forgetPaths(context: Context, paths: Collection<String>) {
        if (paths.isEmpty()) return
        if (!hasAllFilesAccess(context)) return
        val resolver: ContentResolver = context.contentResolver
        paths.forEach { path ->
            if (path.isBlank()) return@forEach
            // 文件还在原路径时**不能删行**：按 DATA 删会连带删掉物理文件。
            // 调用方本应在搬走之后才调，这里再兜一层，避免误删用户还在的文件。
            if (File(path).exists()) return@forEach
            forgetOne(resolver, path)
        }
        // **兜底清理之后，通知相册自己刷新一次。**
        //
        // 实测（见类注释）表明 HyperOS 的 MediaProvider 在文件离开原路径时就已自动移除
        // 那一行，相册里看到的残留来自**相册自己的缓存**。第三方应用无法清理那套缓存，
        // 但可以发一次「媒体库有变化」的广播，促使相册重新拉取索引 ——
        // 这是目前唯一在权限范围内能做的主动动作。
        //
        // 用 MediaScannerConnection 对原路径扫一次：路径已不存在，扫描器不会新增任何行，
        // 但会驱动 MediaProvider 发变更通知；某些 ROM 上这能让相册立刻丢掉那条预览。
        notifyMediaChanged(context, paths)
    }

    /**
     * 通知系统「这些路径的媒体内容没了」。
     *
     * 只发通知、不保证相册一定刷新：相册的缓存策略由厂商自己决定，
     * 有的 ROM 会监听变更、有的要等下次冷启动。这里做的是「尽力而为」。
     */
    private fun notifyMediaChanged(context: Context, paths: Collection<String>) {
        val valid = paths.filter { it.isNotBlank() }
        if (valid.isEmpty()) return
        runCatching {
            android.media.MediaScannerConnection.scanFile(
                context,
                valid.toTypedArray(),
                null,
                null
            )
        }
    }

    /**
     * 摘掉**单个路径**的媒体库索引。
     *
     * ## 为什么必须「先查 URI、再按 URI 删」
     *
     * 这是本项目在这个问题上反复没改好的**真正原因**（用户 2026-12-17：
     * 「视频删除系统相册还有不能播放的记录，这个问题很多遍了一直没改好，你看看
     * mypureplayer 怎么做的」）。
     *
     * 之前一直走「按 `DATA` 列删行」。这条路在旧版本可用，但 Android 11+ 起
     * MediaProvider 对 `DATA` 列选择性支持：**对应用自己没创建的媒体文件**，
     * 按 DATA 删经常返回 0 行（静默失败）或直接抛异常。相册读的 `images`/`video`
     * 那两行于是原封不动 —— 表现就是「删了视频，相册里还有、点开播不了」。
     *
     * MyPurePlayer 的 `FileOps.forgetInMediaStore` 是**首选 `content://` URI 精确删**
     * （`resolver.delete(uri, null, null)`，不依赖 DATA 列），DATA 只作兜底。
     * 这里改为同一口径，并按三张表各查一次 URI：
     *  · `Images` / `Video` 是相册真正读的表，必须优先；
     *  · `Files` 兜底（音频/下载类条目只在这张表里）。
     *
     * ## 为什么不能只删 `Files`
     *
     * Android 10+ 里 `files` 与 `images`/`video` 是各自的表：扫描器写 `files`，
     * 相册读 `images`/`video`。只删 `files` 那一行，相册查询完全不受影响。
     */
    private fun forgetOne(resolver: ContentResolver, path: String) {
        // 顺序有意义：先 Image/Video（相册直接读），再 Files（其余类型兜底）。
        val tables = listOf(
            MediaStore.Images.Media.getContentUri(EXTERNAL_VOLUME),
            MediaStore.Video.Media.getContentUri(EXTERNAL_VOLUME),
            MediaStore.Files.getContentUri(EXTERNAL_VOLUME)
        )
        tables.forEach { tableUri ->
            // ① 按路径查出这一行的 _ID，拼成 content://<table>/<id> 后按 URI 精确删。
            val rowId = runCatching {
                resolver.query(
                    tableUri,
                    arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(path),
                    null
                )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            }.getOrNull()

            if (rowId != null) {
                val itemUri = android.content.ContentUris.withAppendedId(tableUri, rowId)
                // ② 首选按 URI 删（不依赖 DATA 列；API 30+ 也可用）。
                val removedByUri = runCatching {
                    resolver.delete(itemUri, null, null)
                }.getOrDefault(0)
                if (removedByUri > 0) return@forEach
            }
            // ③ 兜底：按 DATA 删。
            //
            // **查不到 _ID 时也要走这里**，不能 `return@forEach`：
            // 查不到只说明「按 DATA 定位不到那一行」（某些 ROM 在删除后会把 DATA
            // 清空或换名），但那一行可能仍在表里；按 DATA 删仍有机会命中。
            // 早先写成查到才删 → 定位失败就整个跳过，等于什么都不做。
            runCatching {
                resolver.delete(tableUri, "${MediaStore.MediaColumns.DATA} = ?", arrayOf(path))
            }
        }
    }

    /** 是否有「所有文件访问」（MANAGE_EXTERNAL_STORAGE）。 */
    fun hasAllFilesAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        return runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    }

    /**
     * 探一下这个路径在**三张表**里还有没有行 —— 用于验证清理是否真的生效。
     *
     * 返回仍然残留的表名列表；空列表 = 索引已干净。
     *
     * **必须查三张表**：早先只查 `Files`，而相册读的是 `Images`/`Video`，
     * 于是「Files 干净了」被误判为「索引干净了」，实际相册里那条还在。
     * 排障时用错表就会得出相反结论，这正是一再复发的原因之一。
     */
    fun remainingTables(context: Context, path: String): List<String> = runCatching {
        val resolver = context.contentResolver
        listOf(
            "images" to MediaStore.Images.Media.getContentUri(EXTERNAL_VOLUME),
            "video" to MediaStore.Video.Media.getContentUri(EXTERNAL_VOLUME),
            "files" to MediaStore.Files.getContentUri(EXTERNAL_VOLUME)
        ).filter { (_, tableUri) ->
            resolver.query(
                tableUri,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DATA} = ?",
                arrayOf(path),
                null
            )?.use { it.moveToFirst() } == true
        }.map { it.first }
    }.getOrDefault(emptyList())

    /** 单表探测（保留旧入口，语义与 [remainingTables] 中的 files 项一致）。 */
    fun indexUriOf(context: Context, path: String): Uri? = runCatching {
        val filesUri = MediaStore.Files.getContentUri(EXTERNAL_VOLUME)
        context.contentResolver.query(
            filesUri,
            arrayOf(MediaStore.Files.FileColumns._ID),
            "${MediaStore.Files.FileColumns.DATA} = ?",
            arrayOf(path),
            null
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }.getOrNull()?.let { "${MediaStore.Files.getContentUri(EXTERNAL_VOLUME)}/$it".let(Uri::parse) }
}
