package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.displayParent
import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yaoahos.myfilebox.android.BuildConfig
import com.yaoahos.myfilebox.android.TransferCancellation
import com.yaoahos.myfilebox.android.TransferNotifications
import com.yaoahos.myfilebox.android.TransferService
import com.yaoahos.myfilebox.android.data.BackupCrypto
import com.yaoahos.myfilebox.android.data.BackupCryptoException
import com.yaoahos.myfilebox.android.data.BackupError
import com.yaoahos.myfilebox.android.data.CloudConfigFile
import com.yaoahos.myfilebox.android.data.CloudRestoreMarks
import com.yaoahos.myfilebox.android.data.CloudRestoreWatch
import com.yaoahos.myfilebox.android.data.ConfigBackup
import com.yaoahos.myfilebox.android.data.ConfigCloudSync
import com.yaoahos.myfilebox.android.data.ConfigSyncScheduler
import com.yaoahos.myfilebox.android.data.ConfigSyncStore
import com.yaoahos.myfilebox.android.data.DeviceProfile
import com.yaoahos.myfilebox.android.data.PREFS_NAME
import com.yaoahos.myfilebox.android.data.SyncInterval
import com.yaoahos.myfilebox.android.data.SyncSettings
import com.yaoahos.myfilebox.android.data.DsmRepository
import com.yaoahos.myfilebox.android.data.nameMatchesFilter
import com.yaoahos.myfilebox.android.data.itemMatchesFilter
import com.yaoahos.myfilebox.android.data.filterVisible
import com.yaoahos.myfilebox.android.data.hostLooksPrivate
import com.yaoahos.myfilebox.android.data.needsChannelRepair
import com.yaoahos.myfilebox.android.data.LocalRepository
import com.yaoahos.myfilebox.android.data.sameNameAlreadyAt
import com.yaoahos.myfilebox.android.data.ExtractConflict
import com.yaoahos.myfilebox.android.data.ArchivePasswordRequired
import com.yaoahos.myfilebox.android.data.TransferAbortedException
import com.yaoahos.myfilebox.android.data.RecentPolicy
import com.yaoahos.myfilebox.android.data.NetworkRepository
import com.yaoahos.myfilebox.android.data.SecretVault
import com.yaoahos.myfilebox.android.data.SftpRepository
import com.yaoahos.myfilebox.android.data.StreamProxy
import com.yaoahos.myfilebox.android.data.SynoRecycleIndex
import com.yaoahos.myfilebox.android.data.ParsedServer
import com.yaoahos.myfilebox.android.data.QuickConnectEndpoint
import com.yaoahos.myfilebox.android.data.friendlyNetError
import com.yaoahos.myfilebox.android.data.DeviceNet
import com.yaoahos.myfilebox.android.data.NetStatus
import com.yaoahos.myfilebox.android.data.offlineNetworkMessage
import com.yaoahos.myfilebox.android.data.networkStatusNotice
import com.yaoahos.myfilebox.core.AppPrefs
import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import com.yaoahos.myfilebox.core.FileKinds
import com.yaoahos.myfilebox.core.FolderCard
import com.yaoahos.myfilebox.core.NetworkConnection
import com.yaoahos.myfilebox.core.RecycleItem
import com.yaoahos.myfilebox.core.Session
import com.yaoahos.myfilebox.core.ShareFolder
import com.yaoahos.myfilebox.core.TabKey
import com.yaoahos.myfilebox.core.ThemeMode
import com.yaoahos.myfilebox.core.ThemePrefs
import com.yaoahos.myfilebox.core.Volume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID


/**
 * 群晖回收站：把某一层的结果写进当前列表，同时更新分层缓存。
 *
 * 缓存只服务于「切换层级时的转场」：返回上一层如果还要等网络，滑进来的就是
 * 一张「正在加载回收站…」的空白页，和浏览页返回时直接显示已有列表的观感对不上。
 * 本地回收站没有层级，不写缓存。
 */
private fun AppViewModel.putRecycleLevel(dir: String, items: List<RecycleItem>, loading: Boolean = false) {
    state = state.copy(
        recycleItems = items,
        recycleLoading = loading,
        recycleLevels = if (state.recycleContext == FileContext.SYNO) {
            state.recycleLevels.trimmedLevel(dir, items)
        } else {
            state.recycleLevels
        }
    )
}


/** 条目内容变了（还原 / 彻底删除）：只更新当前这一层的缓存。 */
private fun MyFileBoxState.withRecycleItems(items: List<RecycleItem>): MyFileBoxState = copy(
    recycleItems = items,
    recycleLevels = if (recycleContext == FileContext.SYNO) recycleLevels.trimmedLevel(recycleDir, items) else recycleLevels
)


/** 分层缓存只留最近 12 层，长时间逐层浏览也不积压。 */
private fun Map<String, List<RecycleItem>>.trimmedLevel(dir: String, items: List<RecycleItem>): Map<String, List<RecycleItem>> {
    val next = this + (dir to items)
    if (next.size <= 12) return next
    return next.entries.drop(next.size - 12).associate { it.key to it.value }
}


internal fun AppViewModel.openRecycle(ctx: FileContext = FileContext.LOCAL) {
        if (ctx == FileContext.SYNO) {
            // 上一次看过的汇总层先顶上：转场滑进来时就有内容，随后静默刷新。
            val cached = if (state.recycleContext == FileContext.SYNO) state.recycleLevels[""] else null
            state = state.copy(
                recycleOpen = true,
                recycleSelected = emptySet(),
                recycleSelecting = false,
                // 每次进来都是全新的一次查看：上次的筛选不能让「回收站是空的」变成假象。
                recycleNameFilter = "",
                recycleExtFilter = "",
                recycleContext = FileContext.SYNO,
                recycleDir = "",
                recycleItems = cached ?: emptyList(),
                recycleLoading = cached == null
            )
            viewModelScope.launch {
                // 索引是本地 JSON 文件，读它和合并后的写回都不能留在 UI 线程。
                val items = withContext(Dispatchers.IO) { loadSynoRecycleSummary() }
                if (state.recycleContext == FileContext.SYNO && state.recycleDir.isBlank()) {
                    putRecycleLevel("", items)
                }
            }
        } else {
            // 同一次进入过的本地清单先顶上，避免多闪一帧空态；真列表在 IO 线程重读。
            val cached = if (state.recycleContext == FileContext.LOCAL) state.recycleItems else emptyList()
            state = state.copy(
                recycleOpen = true,
                recycleSelected = emptySet(),
                recycleSelecting = false,
                recycleNameFilter = "",
                recycleExtFilter = "",
                recycleContext = FileContext.LOCAL,
                recycleDir = "",
                recycleItems = cached,
                recycleLoading = true
            )
            viewModelScope.launch {
                val items = withContext(Dispatchers.IO) { readLocalRecycle() }
                if (state.recycleContext == FileContext.LOCAL) {
                    state = state.copy(recycleItems = items, recycleLoading = false)
                }
            }
        }
    }


/**
 * 读本地回收站清单（每个条目要读一次 .meta 并做两次 stat）。
 *
 * 条目多时是几百毫秒的活，只能在 IO 线程调用：放在 UI 线程会让进入回收站明显卡一下。
 */
private fun AppViewModel.readLocalRecycle(): List<RecycleItem> =
        runCatching { local.listRecycle() }.getOrDefault(emptyList())


internal fun AppViewModel.closeRecycle() {
        state = state.copy(
            recycleOpen = false,
            recycleSelected = emptySet(),
            recycleSelecting = false,
            // 下次进来从汇总视图开始，不能停在上次钻进去的子目录。
            recycleDir = ""
        )
    }


    /** 回收站下拉刷新：与其它文件列表页保持一致的手势。 */
/**
 * 群晖回收站：点进一个文件夹。
 *
 * DSM 的 #recycle 保留原路径，删 /photo/trip/a.jpg 后是 /photo/#recycle/trip/a.jpg。
 * 以前整棵树被 BFS 打平成一张清单，同名文件堆在一起看不出归属；现在文件夹点得进去，
 * 逐层展开。本地回收站不走这里——本地每个条目就是一个独立删除单元，夹内不是可浏览目录。
 */
internal fun AppViewModel.openRecycleFolder(item: RecycleItem) {
        if (state.recycleContext != FileContext.SYNO || !item.isFolder) return
        val dir = item.trashPath.trimEnd('/')
        // 之前进过这一层就直接用缓存顶上，转场期间就有内容，不等网络。
        val cached = state.recycleLevels[dir]
        state = state.copy(
            recycleDir = dir,
            recycleSelected = emptySet(),
            recycleSelecting = false,
            recycleItems = cached ?: emptyList(),
            recycleLoading = cached == null,
            // 换目录等于换内容，沿用筛选只会得到一屏空。
            recycleNameFilter = "",
            recycleExtFilter = ""
        )
        val session = state.session
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { loadSynoRecycleDir(session, dir) }
            if (state.recycleDir == dir) {
                putRecycleLevel(dir, items)
            }
        }
    }


    /**
     * 离开回收站页面时把「钻到第几层」重置掉。
     *
     * 只清 `recycleDir` 不够：列表里装的还是子目录内容，回来就会对不上。
     * 回收站仍开着（被设置 / 分享等页面盖住）时顺手重拉一次汇总视图，
     * 这样返回回收站看到的就是各共享 `#recycle` 的并列层，而不是上次那个子目录。
     */
internal fun AppViewModel.resetRecycleToSummary() {
        if (state.recycleDir.isBlank()) return
        val stillOpen = state.recycleOpen
        val cached = if (state.recycleContext == FileContext.SYNO) state.recycleLevels[""] else null
        state = state.copy(
            recycleDir = "",
            recycleItems = cached ?: emptyList(),
            recycleLoading = stillOpen && cached == null,
            recycleSelected = emptySet(),
            recycleSelecting = false
        )
        if (!stillOpen) return
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { loadSynoRecycleSummary() }
            if (state.recycleOpen && state.recycleDir.isBlank()) {
                putRecycleLevel("", items)
            }
        }
    }


    /** 群晖回收站返回上一层：子目录 → 上级目录；已在 #recycle 根 → 回汇总视图。 */
internal fun AppViewModel.backRecycleFolder() {
        val dir = state.recycleDir
        if (dir.isBlank()) return
        val parent = dir.trimEnd('/').substringBeforeLast('/', "")
        // 到 share/#recycle 这一层就没有「上一级目录」可看了：汇总视图本来就是
        // 各共享 #recycle 的一层内容。
        val toSummary = parent.isBlank() || parent.endsWith("/#recycle")
        val target = if (toSummary) "" else parent
        // 上一层刚才就在屏幕上，缓存一定有；直接顶上，滑进来就是完整列表。
        val cached = state.recycleLevels[target]
        state = state.copy(
            recycleDir = target,
            recycleSelected = emptySet(),
            recycleSelecting = false,
            recycleItems = cached ?: emptyList(),
            recycleLoading = cached == null
        )
        val session = state.session
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                if (toSummary) {
                    loadSynoRecycleSummary()
                } else {
                    loadSynoRecycleDir(session, parent)
                }
            }
            if (state.recycleDir == target) {
                putRecycleLevel(target, items)
            }
        }
    }


/**
 * 群晖回收站的汇总视图：各共享 `#recycle` 下的**一层**条目 + 记录在案的删除单元。
 *
 * 以前这里是 BFS 全量摊平（上限 500 条），深层文件全平铺在一屏里，同名文件
 * 根本看不出归属。现在只列一层，文件夹点得进去，逐层展开就是原目录结构。
 * 记在索引里的「删除单元」仍直接列出来——那是用户真正删掉的那个文件夹，
 * 不该被埋进中间层目录里。
 */
internal suspend fun AppViewModel.loadSynoRecycleSummary(): List<RecycleItem> {
        val session = state.session ?: return emptyList()
        val shares = state.shares.map { s -> s.path }
        // 用全量 tracked 验证（索引清理依赖它），展示时再隐藏深层的已删文件：
        // 深层记录越级出现在汇总页，看起来就是「只有文件、没有目录结构」。
        val all = synoRecycleIndex.all()
        val items = dsm.listRecycleBin(session, shares, topLevelOnly = true, tracked = all)
        pruneSynoRecycleIndex(items)
        return visibleSummary(items, all, shares)
    }


/**
 * 汇总页展示过滤：位于 #recovery 更深层的「本应用删除记录」不越级列出，
 * 用户逐层点进对应目录才看得到（那里由 loadSynoRecycleDir 直接列实况）。
 *
 * 第一层条目（含第一层的删除记录）正常显示；外部删除的条目本来就不在索引里，
 * 不受影响。只按展示过滤，索引的验证/清理仍走全量结果。
 */
internal fun visibleSummary(
    items: List<RecycleItem>,
    tracked: List<RecycleItem>,
    sharePaths: List<String>
): List<RecycleItem> {
    val roots = sharePaths.map { it.trimEnd('/') + "/#recycle" }
    val units = tracked.associateBy { it.trashPath.trimEnd('/') }
    return items.filter { item ->
        val unit = units[item.trashPath.trimEnd('/')] ?: return@filter true
        val path = item.trashPath.trimEnd('/')
        roots.any { root ->
            val rel = path.removePrefix("$root/").removePrefix(root).trimStart('/')
            // 索引记录恰好在第一层才留在汇总页；更深层的收进对应目录里。
            rel.isNotBlank() && !rel.contains('/')
        }
    }
}


/** 列 `#recycle` 的某一层；每个条目仍带「删除前在哪」，还原照旧按它走。 */
private suspend fun AppViewModel.loadSynoRecycleDir(session: Session?, dir: String): List<RecycleItem> {
        if (session == null) return emptyList()
        val listed = runCatching { dsm.list(session, dir) }.getOrDefault(emptyList())
        return listed.filter { it.name != "#recycle" }.map { entry ->
            RecycleItem(
                id = entry.path,
                name = entry.name,
                originalPath = originalPathOfTrash(entry.path),
                trashPath = entry.path,
                deletedAt = entry.modified,
                sizeBytes = entry.sizeBytes,
                isFolder = entry.isFolder,
                modifiedAt = entry.modified
            )
        }
    }


/**
 * 重新拉「当前这一屏」的回收列表。
 *
 * 钻在 `#recycle` 子目录里时只刷这一层——否则还原 / 删除一个条目之后，
 * 列表会突然被换回汇总视图，用户明明还停在文件夹里。
 */
internal suspend fun AppViewModel.recycleItemsNow(): List<RecycleItem> =
        if (state.recycleContext == FileContext.SYNO && state.recycleDir.isNotBlank()) {
            loadSynoRecycleDir(state.session, state.recycleDir)
        } else if (state.recycleContext == FileContext.SYNO) {
            loadSynoRecycleSummary()
        } else {
            readLocalRecycle()
        }


/**
 * `#recycle` 里的路径还原成删除前的原路径：
 * `/photo/#recycle/trip/a.jpg` → `/photo/trip/a.jpg`。
 */
internal fun originalPathOfTrash(trashPath: String): String {
        val marker = "/#recycle"
        val idx = trashPath.indexOf(marker)
        if (idx < 0) return trashPath
        val share = trashPath.substring(0, idx)
        val rel = trashPath.substring(idx + marker.length).trimStart('/')
        return if (rel.isBlank()) share else "$share/$rel"
    }


internal fun AppViewModel.refreshRecycle() {
        // 与其它页同一套下拉令牌：beginPull 开圈、endPull 收圈，endPull 会撑满
        // minPullVisibleMs 再落下「已刷新」，避免转圈还没转完提示就抢先出现。
        val token = beginPull()
        val ctx = state.recycleContext
        if (ctx == FileContext.SYNO) {
            val session = state.session ?: run { endPull(token); return }
            viewModelScope.launch {
                // 先清掉上一次操作残留的错误，本轮失败与否只看这一轮的 lastError。
                dsm.lastError = null
                val dir = state.recycleDir
                val atSummary = dir.isBlank()
                val items = withContext(Dispatchers.IO) {
                    if (atSummary) {
                        loadSynoRecycleSummary()
                    } else {
                        // 钻在子目录里刷新，刷的就该是这一层，别把用户从文件夹里弹出去。
                        loadSynoRecycleDir(session, dir)
                    }
                }
                // 索引保存的是「删除单元」（整只文件夹）。只有汇总层拿到的才是全量列表，
                // 子目录只是一层，拿它 retain 会把其它目录的删除单元记录全清掉。
                if (atSummary) withContext(Dispatchers.IO) { pruneSynoRecycleIndex(items) }
                // 刷新未回时可能已经返回到父目录：不能把子目录的结果写进父目录的列表和缓存。
                if (state.recycleDir == dir && state.recycleContext == FileContext.SYNO) {
                    // 列表数据先落（不等转圈），但 refreshing / message 交给 endPull 在转圈结束后统一收。
                    state = state.withRecycleItems(items)
                    val notice = dsm.lastError?.takeIf { it.isNotBlank() } ?: "已刷新"
                    endPull(token, notice)
                } else {
                    endPull(token)
                }
            }
        } else {
            // 本地同样不能在 UI 线程读清单：条目上千时读盘就是一次明显掉帧。
            viewModelScope.launch {
                val items = withContext(Dispatchers.IO) { readLocalRecycle() }
                if (state.recycleContext == FileContext.LOCAL) {
                    state = state.copy(recycleItems = items)
                    endPull(token, "已刷新")
                } else {
                    endPull(token)
                }
            }
        }
    }


internal fun AppViewModel.restoreRecycle(item: RecycleItem) {
        viewModelScope.launch {
            val isSyno = state.recycleContext == FileContext.SYNO
            val origin = item.originalPath
            val app = getApplication<Application>()
            // **恢复前先把这条从待观察里暂停**（2026-12-15，与 MyPurePlayer 同口径）。
            //
            // 否则恢复后紧接着的本地扫描会把**我们刚恢复出来的这份**误判成
            // 系统相册写回，重新打上标记——用户看到的就是「恢复完成后感叹号还在」。
            if (!isSyno && origin.isNotBlank()) {
                CloudRestoreWatch.suspendWatch(app, listOf(origin))
            }
            // **原路径上已经有同一份文件时，不再搬第二份、更不该改名。**
            //
            // 典型场景：云备份已经把文件写回了原位置（这正是一条带感叹号的恢复条目）。
            // 照常 restore 会搬出一份「xxx (1).jpg」——用户问的就是「只会得到一个重命名文件」，
            // 更糟的是原位置那份还带着感叹号，屏幕上就出现「两个一样的标记文件」。
            // MyPurePlayer 的做法是：库里这条直接彻底删掉、标记摘除，结果收敛成原位置那一份。
            //
            // 判定必须在**恢复动作之前**做（恢复后原路径上是新搬的那份，分不清谁是谁）。
            //
            // **判据这一版换成「存在性」，不再比大小。**
            //
            // 用户 2026-12-17：「视频和图片还原都会产生重复文件，不过图片会消除感叹号标记，
            // 视频不会」。两者都走了「实际搬运」分支 → 都搬出 `xxx (1).jpg` / `xxx (1).mp4`。
            //
            // 旧判据 `sameMediaFile` 要求**文件名完全一致**且不超过原大小 1.05 倍，它挡住了两类
            // 真实情况：视频被相册转码后体积变化大（按字节比必然失败）；回填时偶尔改名。
            // 现在只判断「原路径上是否已存在同名文件」——用户点还原的意图就是
            // 「让这个文件回到原位置」，而它已经在原位置，那就收敛成一份。
            // 这条判据对图片与视频完全一致，不会再出现「图片消标记、视频不消」的差异。
            //
            // 风险与兜底：若同名那份其实不是同一内容（用户另存了同名文件），
            // 会丢掉回收站里这一份。所以只在**同名**时收敛；不同名说明是另一个文件，
            // 仍照常搬出并改名（与旧行为一致）。
            val liveSameFile = !isSyno && withContext(Dispatchers.IO) {
                sameNameAlreadyAt(origin, item.name)
            }
            // 本地这条返回「恢复到哪个绝对路径」：认领回来的孤儿没有原路径，会被放到下载目录，
            // 提示里要显示真实落点，而不是拿空路径去猜。
            val restoredPath = if (liveSameFile) {
                // 已经是同一份：不再搬。返回原路径作为「落点」用于提示。
                withContext(Dispatchers.IO) { runCatching { local.deleteRecycleItems(listOf(item)) } }
                origin
            } else withContext(Dispatchers.IO) {
                when {
                    isSyno ->
                        if (state.session?.let { dsm.restoreRecycleItem(it, item) } == true) item.originalPath else null
                    else -> local.restoreRecycle(item)
                }
            }
            val ok = restoredPath != null
            if (!isSyno && origin.isNotBlank()) {
                // 成功（含「原位置已有同一份」这条收敛路径）：标记摘掉、待观察条目删掉；
                // 失败：文件没动、原路径仍为空，若系统相册随后真写回，那确实是新的一次恢复，
                // 所以把观察**放开**继续监测。
                if (ok) {
                    CloudRestoreMarks.clear(app, origin)
                    // **再按文件名兜一层。**
                    //
                    // 标记的键是「删除那一刻的绝对路径」，而还原可能落到另一个路径
                    // （同名 → `xxx (1).jpg`；孤儿 → 下载目录）。只按原路径摘，
                    // 用户看到的就是「还原完成了，感叹号还在」。
                    // 用户的心智是「我从回收站拿回来了，别再提示我」，
                    // 所以同名的标记一并摘掉。
                    CloudRestoreMarks.clearByName(app, item.name)
                    CloudRestoreWatch.completeWatch(app, listOf(origin))
                } else {
                    CloudRestoreWatch.resumeWatch(app, listOf(origin))
                }
            }
            val destParent = displayParent(restoredPath ?: item.originalPath, state.localRoot)
            state = state.copy(
                message = if (ok) "已还原「${item.name}」到 $destParent" else
                    if (state.recycleContext == FileContext.SYNO) dsm.lastError ?: "恢复失败" else "恢复失败"
            )
            if (state.recycleContext == FileContext.SYNO) {
                if (ok) withContext(Dispatchers.IO) { synoRecycleIndex.remove(listOf(item.trashPath)) }
                val items = withContext(Dispatchers.IO) { recycleItemsNow() }
                state = state.withRecycleItems(items)
                // 群晖恢复后要让原目录重新拉一次列表，否则回到原位置还是旧内容。
                if (ok) {
                    refreshSyno()
                    reloadBrowserItems()
                    return@launch
                }
            } else {
                // 还原后重读清单同样走 IO：这一步和进入页面时的读盘是同一种开销。
                val items = withContext(Dispatchers.IO) { readLocalRecycle() }
                state = state.copy(recycleItems = items)
                // ok 已经等价于 restoredPath != null；再判一次会被编译器标为恒真。
            if (ok) {
                    // 立即把还原项增量插回缓存：全盘扫描要几秒到几十秒，
                    // 只靠 refreshLocal 会让用户回到原位置时看不到刚恢复的文件。
                    // 用实际落点而不是原路径——重名时文件已经被改成「xxx (1)」，
                    // 孤儿则落在下载目录，两者都不是 originalPath。
                    applyLocalDelta(
                        addedFiles = listOfNotNull(localEntryOf(item, restoredPath)),
                        addedFolders = listOfNotNull(localFolderOf(item, restoredPath))
                    )
                } else {
                    refreshLocal()
                }
            }
            reloadBrowserItems()
        }
    }


    /**
     * 刚还原的本地文件 → 缓存条目（供 applyLocalDelta 立即插回原位置）。
     *
     * [path] 必须传**实际落点**：原位置已有同名文件时还原会改名成 `报告 (1).docx`，
     * 照 [RecycleItem.originalPath] 插回去的话，缓存里那条指向的文件根本不存在，
     * 用户点开就是「文件已被移动或删除」。
     */
internal fun AppViewModel.localEntryOf(item: RecycleItem, path: String = item.originalPath): FileEntry? {
        if (item.isFolder || path.isBlank()) return null
        // 还原不修改修改时间（用户 2026-12-17）：沿用条目记录的原始修改时间，
        // 不能用 System.currentTimeMillis()，否则缓存插回的条目时间显示为「现在」。
        val modified = item.modifiedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        val name = path.trimEnd('/').substringAfterLast('/')
        return FileEntry(
            id = path,
            name = name,
            kind = FileKinds.of(name),
            sizeLabel = LocalRepository.formatSize(item.sizeBytes),
            timeLabel = LocalRepository.formatStamp(modified),
            folder = displayParent(path, state.localRoot),
            path = path,
            sizeBytes = item.sizeBytes,
            modified = modified
        )
    }


    /** 刚还原的本地文件夹 → 缓存条目；[path] 同样是实际落点。 */
internal fun AppViewModel.localFolderOf(item: RecycleItem, path: String = item.originalPath): FolderCard? {
        if (!item.isFolder || path.isBlank()) return null
        // 同上：还原后文件夹的修改时间保持原值，不写成当前时间。
        val modified = item.modifiedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        return FolderCard(
            name = path.trimEnd('/').substringAfterLast('/'),
            meta = "",
            kind = FileKind.FOLDER,
            path = path,
            date = LocalRepository.formatStamp(modified),
            count = item.childCount
        )
    }


    /**
     * 回收站多选操作（清单 6）。
     *
     * 选择键用落盘全路径而不是 [RecycleItem.id]：列表现在会同时扫当前 `.trash`
     * 和没搬完的旧目录，两个目录里出现同名 id 时按 id 判断会「勾一个、删两个」。
     */
internal fun AppViewModel.toggleRecycleSelected(item: RecycleItem) {
        val key = item.trashPath
        val next = if (key in state.recycleSelected) state.recycleSelected - key
        else state.recycleSelected + key
        state = state.copy(recycleSelected = next, recycleSelecting = true)
    }


    /** 回收站在当前筛选条件下可见的条目：列表、计数、全选、空态全都读这一份。 */
internal fun AppViewModel.recycleVisibleItems(): List<RecycleItem> =
        filterVisible(
            state.recycleItems,
            state.recycleNameFilter.trim(),
            state.recycleExtFilter.trim(),
            { it.name },
            { it.isFolder }
        )


internal fun AppViewModel.setRecycleFilters(name: String, ext: String) {
        val n = name.trim()
        val e = ext.trim()
        if (n == state.recycleNameFilter && e == state.recycleExtFilter) return
        val visible = filterVisible(state.recycleItems, n, e, { it.name }, { it.isFolder })
            .map { it.trashPath }.toSet()
        state = state.copy(
            recycleNameFilter = n,
            recycleExtFilter = e,
            recycleSelected = state.recycleSelected.intersect(visible)
        )
    }


internal fun AppViewModel.clearRecycleFilters() {
        if (state.recycleNameFilter.isNotEmpty() || state.recycleExtFilter.isNotEmpty()) {
            state = state.copy(recycleNameFilter = "", recycleExtFilter = "")
        }
    }


    /** 打开 / 关闭回收站的筛选对话框（返回键按层级关掉它，见 state 字段注释）。 */
internal fun AppViewModel.openRecycleFilterDialog() {
        if (!state.recycleFilterDialogOpen) state = state.copy(recycleFilterDialogOpen = true)
    }


internal fun AppViewModel.closeRecycleFilterDialog() {
        if (state.recycleFilterDialogOpen) state = state.copy(recycleFilterDialogOpen = false)
    }


internal fun AppViewModel.toggleRecycleSelectAll() {
        // 与浏览页同一口径：全选只认筛出来的那些，否则筛选就形同虚设。
        val visible = recycleVisibleItems().map { it.trashPath }.toSet()
        val deselectAll = visible.isEmpty() || state.recycleSelected.containsAll(visible)
        // 取消全选只清勾选、保持选择态（与浏览页 / 首页 / 搜索 / 传输同一口径）。
        state = state.copy(
            recycleSelected = if (deselectAll) emptySet() else visible,
            recycleSelecting = true
        )
    }


    /** **退出回收站的选择态**（返回用）：勾选与选择态一起清。 */
internal fun AppViewModel.clearRecycleSelection() {
        state = state.copy(recycleSelected = emptySet(), recycleSelecting = false)
    }


internal fun AppViewModel.recycleSelectedItems(): List<RecycleItem> =
        state.recycleItems.filter { it.trashPath in state.recycleSelected }


internal fun AppViewModel.restoreRecycleMany(items: List<RecycleItem>) {
        if (items.isEmpty()) return
        val total = items.size
        viewModelScope.launch {
            state = state.copy(
                recycleSelected = emptySet(), recycleSelecting = false,
                localTaskLabel = "正在还原 $total 项…", localTaskRunning = true
            )
            val isSyno = state.recycleContext == FileContext.SYNO
            val app = getApplication<Application>()
            // **批量还原同样要先暂停观察、成功后摘标记。**
            //
            // 早先这里完全没有这段：单条 restoreRecycle 有、批量没有，
            // 于是多选还原后感叹号留在原地，随后本地扫描又把刚恢复出来的那份
            // 当成「系统相册写回」再标一次——用户看到的就是
            // 「还原时不但不消除标记，还出现两个一样的标记文件」。
            val origins = items.map { it.originalPath }.filter { it.isNotBlank() }
            if (!isSyno && origins.isNotEmpty()) {
                CloudRestoreWatch.suspendWatch(app, origins)
            }
            var ok = 0
            var failed = 0
            var done = 0
            val failedIds = mutableListOf<String>()
            val failedOrigins = mutableListOf<String>()
            // 每条实际落点：重名时会被改成「xxx (1)」，孤儿会落到下载目录，
            // 增量插回缓存必须用这个而不是 originalPath。
            val restoredPaths = HashMap<String, String>()
            withContext(Dispatchers.IO) {
                when (state.recycleContext) {
                    FileContext.SYNO -> {
                        val session = state.session
                        items.forEach {
                            if (session != null && dsm.restoreRecycleItem(session, it)) ok++ else {
                                failed++; failedIds += it.trashPath
                                failedOrigins += it.originalPath
                            }
                            publishLocalTaskProgress("正在还原", ++done, total)
                        }
                    }
                    else -> items.forEach {
                        // **与单条还原同一判据：原路径已有同名文件就不再搬第二份。**
                        //
                        // 批量这一路是「同类遗漏」的典型：单条还原早就做过收敛，
                        // 批量却直接 `local.restoreRecycle(it)`，于是每次都会搬出
                        // `xxx (1).jpg` / `xxx (1).mp4` —— 用户报的「还原产生重复文件」
                        // 在多选还原时 100% 复现。
                        val alreadyThere = sameNameAlreadyAt(it.originalPath, it.name)
                        val dest = if (alreadyThere) {
                            // 已经在原位置：删掉库里这条，落点按原路径报。
                            runCatching { local.deleteRecycleItems(listOf(it)) }
                            it.originalPath
                        } else {
                            local.restoreRecycle(it)
                        }
                        if (dest != null) {
                            ok++
                            restoredPaths[it.trashPath] = dest
                        } else {
                            failed++; failedIds += it.trashPath
                            failedOrigins += it.originalPath
                        }
                        publishLocalTaskProgress("正在还原", ++done, total)
                    }
                }
            }
            val restored = items.filter { it.trashPath !in failedIds }
            if (!isSyno && origins.isNotEmpty()) {
                // 成功的：摘标记 + 删待观察条目；失败的：放开观察（文件没动，
                // 系统相册随后真写回算新的一次）。
                val okOrigins = restored.map { it.originalPath }.filter { it.isNotBlank() }
                if (okOrigins.isNotEmpty()) {
                    okOrigins.forEach { CloudRestoreMarks.clear(app, it) }
                    // 同单条：按文件名兜底，覆盖「还原后落到改名路径 / 下载目录」的情况。
                    restored.forEach { CloudRestoreMarks.clearByName(app, it.name) }
                    CloudRestoreWatch.completeWatch(app, okOrigins)
                }
                val failOrigins = failedOrigins.filter { it.isNotBlank() }
                if (failOrigins.isNotEmpty()) CloudRestoreWatch.resumeWatch(app, failOrigins)
            }
            if (state.recycleContext == FileContext.SYNO && restored.isNotEmpty()) {
                withContext(Dispatchers.IO) { synoRecycleIndex.remove(restored.map { it.trashPath }) }
            }
            val fresh = withContext(Dispatchers.IO) {
                when (state.recycleContext) {
                    FileContext.SYNO -> recycleItemsNow()
                    else -> runCatching { local.listRecycle() }.getOrDefault(emptyList())
                }
            }
            state = state.copy(
                localTaskRunning = false,
                localTaskLabel = "",
                recycleItems = fresh,
                // 刚变过的是当前这一层，顺手更新缓存（群晖）。
                recycleLevels = if (state.recycleContext == FileContext.SYNO) {
                    state.recycleLevels + (state.recycleDir to fresh)
                } else {
                    state.recycleLevels
                },
                message = when {
                    failed == 0 -> "已还原 $ok 项"
                    ok == 0 -> "还原失败：${dsm.lastError ?: "请稍后重试"}"
                    else -> "已还原 $ok 项，$failed 项失败"
                }
            )
            if (state.recycleContext == FileContext.SYNO) {
                if (restored.isNotEmpty()) refreshSyno()
            } else if (restored.isNotEmpty()) {
                // 多选还原同样先增量插回缓存，原位置立刻可见。落到哪儿用 locator 给的实路径；
                // 群晖那条分支没有本地落点，退回 originalPath（原来是这个行为）。
                applyLocalDelta(
                    addedFiles = restored.mapNotNull { r ->
                        localEntryOf(r, restoredPaths[r.trashPath] ?: r.originalPath)
                    },
                    addedFolders = restored.mapNotNull { r ->
                        localFolderOf(r, restoredPaths[r.trashPath] ?: r.originalPath)
                    }
                )
            } else {
                refreshLocal()
            }
            reloadBrowserItems()
        }
    }


    /** 彻底删除选中的回收条目（清单 6）：本地删回收站文件，群晖删 #recycle 项。 */
internal fun AppViewModel.deleteRecycleItems(items: List<RecycleItem>) {
        if (items.isEmpty()) return
        val total = items.size
        viewModelScope.launch {
            state = state.copy(
                recycleSelected = emptySet(), recycleSelecting = false,
                localTaskLabel = "正在彻底删除 $total 项…", localTaskRunning = true
            )
            // 本地彻底删除必须走 LocalRepository.deleteRecycleItems：它把数据文件和
            // .meta 一起删、只统计真删掉的条目。这里以前自己 deleteRecursively，
            // meta 留着等下次列表兜底，删除失败也照样报「已彻底删除」。
            var removed = 0
            val ok = withContext(Dispatchers.IO) {
                when (state.recycleContext) {
                    FileContext.SYNO -> {
                        val session = state.session
                        val success = session != null && dsm.deleteRecycleItems(session, items.map { it.trashPath })
                        removed = if (success) items.size else 0
                        success
                    }
                    else -> {
                        val count = local.deleteRecycleItems(items) { done, total ->
                            publishLocalTaskProgress("正在彻底删除", done, total)
                        }
                        removed = count
                        count == items.size
                    }
                }
            }
            if (state.recycleContext == FileContext.SYNO && ok) {
                withContext(Dispatchers.IO) { synoRecycleIndex.remove(items.map { it.trashPath }) }
            }
            val fresh = withContext(Dispatchers.IO) {
                when (state.recycleContext) {
                    FileContext.SYNO -> recycleItemsNow()
                    else -> runCatching { local.listRecycle() }.getOrDefault(emptyList())
                }
            }
            state = state.copy(
                localTaskRunning = false,
                localTaskLabel = "",
                recycleItems = fresh,
                recycleLevels = if (state.recycleContext == FileContext.SYNO) {
                    state.recycleLevels + (state.recycleDir to fresh)
                } else {
                    state.recycleLevels
                },
                message = when {
                    ok -> "已彻底删除 ${items.size} 项"
                    // 本地失败时不能借群晖的 lastError——那里通常还是上一次请求的残留内容
                    state.recycleContext == FileContext.SYNO ->
                        "删除失败：${dsm.lastError ?: "请稍后重试"}"
                    else -> "已删除 $removed 项，${items.size - removed} 项被占用未能删除"
                }
            )
        }
    }


internal fun AppViewModel.emptyRecycle() {
        // 群晖子目录里只允许逐项删；清空作用于整个 bin，站在子层执行会只删一层、
        // 却把删除单元索引清光，留下再也还原不了的残留项。UI 已隐藏该入口，这里兜底。
        if (state.recycleContext == FileContext.SYNO && state.recycleDir.isNotBlank()) return
        viewModelScope.launch {
            // 清空回收站是同类静默操作：本地要递归删掉整棵回收站目录，群晖是一次
            // deleteRecycleItems 请求，文件一多就是几秒钟没有任何反馈。顶部任务条兜住。
            val pending = state.recycleItems.size
            state = state.copy(
                localTaskLabel = "正在清空回收站 · $pending 项…",
                localTaskRunning = true
            )
            try {
                if (state.recycleContext == FileContext.SYNO) {
                    val session = state.session
                    val paths = state.recycleItems.map { it.trashPath }
                    val ok = withContext(Dispatchers.IO) {
                        if (session != null && paths.isNotEmpty()) dsm.deleteRecycleItems(session, paths) else true
                    }
                    if (ok) withContext(Dispatchers.IO) { synoRecycleIndex.clear() }
                    val fresh = withContext(Dispatchers.IO) {
                        session?.let {
                            dsm.listRecycleBin(it, state.shares.map { s -> s.path }, tracked = synoRecycleIndex.all())
                        }.orEmpty()
                    }
                    state = state.copy(
                        // 清空是跨层的破坏性操作，缓存整块作废，下次进页面重新拉。
                        recycleLevels = emptyMap(),
                        recycleItems = fresh,
                        message = if (ok) "已清空回收站 · ${paths.size} 项" else dsm.lastError ?: "清空失败"
                    )
                } else {
                    val result = withContext(Dispatchers.IO) { local.emptyRecycle() }
                    // 删不掉的条目（被占用 / 只读）必须还留在列表里，否则「清空了」之后
                    // 下次进来又冒出来，用户只会觉得清空没生效。
                    val left = withContext(Dispatchers.IO) { runCatching { local.listRecycle() }.getOrDefault(emptyList()) }
                    state = state.copy(
                        recycleItems = left,
                        message = if (result.failed == 0) {
                            "已清空回收站 · ${result.removed} 项"
                        } else {
                            "已清空 ${result.removed} 项，${result.failed} 项被占用未能删除"
                        }
                    )
                }
            } finally {
                state = state.copy(localTaskRunning = false, localTaskLabel = "")
            }
        }
    }


internal fun AppViewModel.setRecycleDays(days: Int) {
        state = state.copy(prefs = state.prefs.copy(recycleDays = days))
        persist()
        // 0 = 永不，绝不触发清理；只有正数天数才按过期时间清理。
        // 不弹提示：选项本身就写着「永不自动清理」，再弹一条是重复。
        if (days > 0) launchCleanup(days)
    }


internal fun AppViewModel.launchCleanup(days: Int) {
        // 清理本身在 IO 线程做，但 state 更新必须回到主线程：
        // 在 IO 线程直接 state.copy(...) 会形成「读旧快照→写回」的竞态，
        // 曾把主线程刚恢复的网络连接列表整个覆盖掉（连接莫名消失的元凶）。
        viewModelScope.launch(Dispatchers.IO) {
            local.purgeRecycle(days)
            val items = local.listRecycle()
            withContext(Dispatchers.Main.immediate) {
                state = state.copy(recycleItems = items)
                // 自动清理删掉了过期文件，首页与当前目录要同步更新。
                refreshLocal()
            }
        }
    }
