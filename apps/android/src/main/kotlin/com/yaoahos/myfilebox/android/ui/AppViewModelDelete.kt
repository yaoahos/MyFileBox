package com.yaoahos.myfilebox.android.ui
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
import com.yaoahos.myfilebox.android.data.SearchIndexCache
import com.yaoahos.myfilebox.android.data.ConfigBackup
import com.yaoahos.myfilebox.android.data.ConfigCloudSync
import com.yaoahos.myfilebox.android.data.ConfigSyncScheduler
import com.yaoahos.myfilebox.android.data.ConfigSyncStore
import com.yaoahos.myfilebox.android.data.DeviceProfile
import com.yaoahos.myfilebox.android.data.MediaIndexCleaner
import com.yaoahos.myfilebox.android.data.PREFS_NAME
import com.yaoahos.myfilebox.android.data.SyncInterval
import com.yaoahos.myfilebox.android.data.SyncSettings
import com.yaoahos.myfilebox.android.data.DsmRepository
import com.yaoahos.myfilebox.android.data.nameMatchesFilter
import com.yaoahos.myfilebox.android.data.itemMatchesFilter
import com.yaoahos.myfilebox.android.data.filterVisible
import com.yaoahos.myfilebox.android.data.hostLooksPrivate
import com.yaoahos.myfilebox.android.data.needsChannelRepair
import com.yaoahos.myfilebox.android.data.CloudRestoreWatch
import com.yaoahos.myfilebox.android.data.LocalRepository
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
import com.yaoahos.myfilebox.core.MODULE_LABEL_LOCAL
import com.yaoahos.myfilebox.core.MODULE_LABEL_NET
import com.yaoahos.myfilebox.core.MODULE_LABEL_SYNO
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


    // ---------------------------------------------------------------- delete / share

internal fun AppViewModel.deleteFile(file: FileEntry) {
        state = state.copy(
            pendingDelete = listOf(file),
            pendingDeleteLabel = file.name
        )
    }


internal fun AppViewModel.deleteSelected() = deleteEntries(selectedItems())


    /**
     * 删除一组条目（浏览页 / 首页 / 搜索页共用）。先弹确认，不点一下就删。
     *
     * [fromSearch] 让确认后一并退出搜索页的独立勾选态。
     */
internal fun AppViewModel.deleteEntries(entries: List<FileEntry>, fromSearch: Boolean = false) {
        if (entries.isEmpty()) return
        state = state.copy(
            pendingDelete = entries,
            pendingDeleteLabel = if (entries.size == 1) entries.first().name else "${entries.size} 个项目",
            pendingDeleteSearch = fromSearch
        )
    }


internal fun AppViewModel.cancelDelete() {
        state = state.copy(
            pendingDelete = emptyList(),
            pendingDeleteLabel = "",
            pendingDeleteConnection = null,
            pendingDeleteHome = false,
            pendingDeleteSearch = false,
            pendingDeleteNet = null
        )
    }


internal fun AppViewModel.confirmDelete() {
        val items = state.pendingDelete
        if (items.isEmpty()) return
        val fromHome = state.pendingDeleteHome
        // 搜索页删除要按搜索的端走：此刻浏览页可能停在另一个端，甚至根本没有（browser == null）。
        val fromSearch = state.pendingDeleteSearch
        val searchCtx = state.search?.ctx
        val searchNet = state.pendingDeleteNet
        state = state.copy(
            pendingDelete = emptyList(),
            pendingDeleteLabel = "",
            pendingDeleteHome = false,
            pendingDeleteSearch = false,
            pendingDeleteNet = null,
            selected = emptySet(),
            selectionActive = false,
            homeSelected = if (fromHome) emptySet() else state.homeSelected,
            homeSelecting = if (fromHome) false else state.homeSelecting,
            searchSelected = if (fromSearch) emptySet() else state.searchSelected,
            searchSelecting = if (fromSearch) false else state.searchSelecting
        )
        deleteFiles(
            items,
            ctxOverride = if (fromSearch) searchCtx else null,
            netIdOverride = searchNet
        )
    }


    /**
     * 搜索结果的「删除」入口。
     *
     * 网络位置的搜索结果可能横跨多个连接，`deleteFiles` 一次只认一个连接：
     * 先把条目按所属连接分组，跨连接就明确告诉用户分开选，别静默只删掉一半。
     */
internal fun AppViewModel.deleteSearchEntries(entries: List<FileEntry>) {
        if (entries.isEmpty()) return
        val ctx = state.search?.ctx ?: return
        if (ctx != FileContext.NET) {
            deleteEntries(entries, fromSearch = true)
            return
        }
        val groups = entries.groupBy { netConnectionIdOf(it.path) }
        if (groups.keys.any { it == null } || groups.size != 1) {
            state = state.copy(message = "这些文件来自不同的网络位置，请分开选择后再删除")
            return
        }
        val connId = groups.keys.first()!!
        state = state.copy(
            pendingDelete = entries,
            pendingDeleteLabel = if (entries.size == 1) entries.first().name else "${entries.size} 个项目",
            pendingDeleteSearch = true,
            pendingDeleteNet = connId
        )
    }


    /** 某个远端路径属于哪个网络连接（搜索结果没有 netId，只能反查索引）。 */
internal fun AppViewModel.netConnectionIdOf(path: String): String? {
        state.searchIndexNet.forEach { (id, list) ->
            if (list.any { it.path == path }) return id
        }
        state.netFiles.forEach { (id, list) ->
            if (list.any { it.path == path }) return id
        }
        // 两处都没命中：按路径前缀匹配连接根目录。
        // 索引现在是持久化的，可能还没从快照加载、或还没建完就来了删除请求；
        // 那种情况下「路径在哪个连接的根下」是唯一可用的判据，
        // 否则删除会退化成「不知道该删哪一端」，只给一句失败提示。
        val byRoot = state.connections
            .map { it.id to network.rootPath(it) }
            .filter { (_, root) -> root.isNotBlank() && isUnderPath(path, root) }
            // 根路径长的优先：`/` 与 `/Backup` 都能匹配时，后者更具体。
            .maxByOrNull { it.second.length }
            ?.first
        return byRoot
    }


internal fun AppViewModel.requestDeleteConnection(connection: NetworkConnection) {
        state = state.copy(pendingDeleteConnection = connection.id)
    }


internal fun AppViewModel.confirmDeleteConnection() {
        val id = state.pendingDeleteConnection ?: return
        val conn = state.connections.firstOrNull { it.id == id } ?: return
        state = state.copy(
            pendingDeleteConnection = null,
            connections = state.connections.filterNot { it.id == id },
            netFiles = state.netFiles - id,
            message = "已删除连接「${conn.name}」"
        )
        // 删掉连接后它的搜索索引也要消失：索引已落盘，不清的话下次搜索
        // 会从快照里把已经不存在的连接的目录读回来，点开还会失败。
        state = state.copy(searchIndexNet = state.searchIndexNet - id)
        persist()
    }


internal fun AppViewModel.stageFolderClipboard(mode: TransferMode, folder: FolderCard) {
        val entry = FileEntry(
            id = "home-folder:${folder.path}",
            name = folder.name,
            kind = FileKind.FOLDER,
            sizeLabel = "文件夹",
            timeLabel = folder.date,
            folder = folder.meta,
            childCount = folder.count,
            path = folder.path
        )
        state = state.copy(
            clipboard = ClipboardState(mode, listOf(entry), FileContext.LOCAL, null, state.localRoot),
            selected = emptySet(),
            selectionActive = false,
            message = if (mode == TransferMode.COPY) "已复制，进入目标文件夹后点粘贴" else "已剪切，进入目标文件夹后点粘贴"
        )
    }


internal fun AppViewModel.startHomeFolderTransfer(mode: TransferMode, folder: FolderCard) {
        val entry = FileEntry(
            id = "home-folder:${folder.path}",
            name = folder.name,
            kind = FileKind.FOLDER,
            sizeLabel = "文件夹",
            timeLabel = folder.date,
            folder = folder.meta,
            childCount = folder.count,
            path = folder.path
        )
        val destinations = state.localFolders
            .filter { it.path != folder.path }
            .map { Destination(DestType.LOCAL, it.path, it.name, "$MODULE_LABEL_LOCAL / ${it.name}", it.path) }
            .ifEmpty {
                val downloads = local.downloadsDir().absolutePath
                listOf(Destination(DestType.LOCAL, downloads, "下载", "$MODULE_LABEL_LOCAL / 下载", downloads))
            }
        state = state.copy(
            transfer = TransferRequest(mode, listOf(entry), FileContext.LOCAL, null, destinations)
        )
    }


internal fun AppViewModel.deleteHomeFolder(folder: FolderCard) {
        val entry = FileEntry(
            id = "home-folder:${folder.path}",
            name = folder.name,
            kind = FileKind.FOLDER,
            path = folder.path
        )
        state = state.copy(pendingDelete = listOf(entry), pendingDeleteLabel = folder.name)
    }


    /**
     * 删除一组条目。
     *
     * [ctxOverride] / [netIdOverride] 给搜索页用：搜索页没有 `browser`，
     * 来源端与网络连接都得由调用方传进来，否则会按「当前浏览页」删错端。
     */
internal fun AppViewModel.deleteFiles(
        items: List<FileEntry>,
        ctxOverride: FileContext? = null,
        netIdOverride: String? = null
    ) {
        if (items.isEmpty()) return
        val ctx = ctxOverride ?: state.browser?.ctx ?: FileContext.LOCAL
        val total = items.size
        // 批量删除没有传输任务可看：不给进度条的话，文件一多就是「点了没反应」，
        // 用户只能干等着猜。本地删除逐项可报进度，远端删除是一次请求只能给不定进度。
        state = state.copy(
            localTaskLabel = "正在删除 $total 项…",
            localTaskRunning = true
        )
        viewModelScope.launch {
            // **按「实际删掉了哪几条」处理，不能只判断成功数 > 0。**
            //
            // 旧实现是 `local.recycle(items) > 0`：批量里只要有一条成功就当成整体成功，
            // 于是提示「已移至回收站 · N 项」、并把**全部**条目从列表移除。
            // 没删掉的那几条其实还躺在原处，用户刷新后看到「删除不生效、文件还在」，
            // 再删一次时又因为回收站里已有一份/权限状态变化报「没有权限」。
            //
            // 现在回收站删除返回「成功条目」，界面只移除成功的那些，
            // 失败的原样留着并给出明确提示——用户能直接再试，不会误以为删干净了。
            var removedLocal: List<FileEntry> = emptyList()
            // 图片宽高必须在删除**之前**采集：回收后原路径已空，晚了就只能拿到 0，
            // 降分辨率回填便无法识别（2026-12-18 用户反馈）。
            var restoreExpectations: List<CloudRestoreWatch.Expectation> = emptyList()
            val ok = withContext(Dispatchers.IO) {
                when (ctx) {
                    FileContext.LOCAL -> {
                        val media = items.filter {
                            !it.isFolder && it.path.isNotBlank() &&
                                (it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO)
                        }
                        val kinds = media.associate { it.path to it.kind }
                        restoreExpectations = CloudRestoreWatch.expectationsOf(
                            media.map { it.path to it.sizeBytes },
                            images = { path -> kinds[path] == FileKind.IMAGE }
                        )
                        val moved = local.recycleDetailed(items) { done, doneTotal ->
                            publishLocalTaskProgress("正在删除", done, doneTotal)
                        }
                        removedLocal = moved
                        moved.isNotEmpty()
                    }
                    FileContext.SYNO -> state.session?.let { dsm.delete(it, items.map { f -> f.path }) } ?: false
                    FileContext.NET -> {
                        val conn = state.connections.firstOrNull { it.id == (netIdOverride ?: state.browser?.netId) }
                        if (conn == null) false else network.delete(conn, items.map { it.path })
                    }
                }
            }
            // 本地且部分失败：只移除成功的，剩余条目留在列表里让用户再试。
            val stillThere = if (ctx == FileContext.LOCAL) items - removedLocal.toSet() else emptyList()
            state = state.copy(
                localTaskRunning = false,
                localTaskLabel = "",
                selected = emptySet(),
                selectionActive = false,
                fileSheet = null,
                message = when {
                    !ok -> "删除失败"
                    stillThere.isNotEmpty() ->
                        "已移至回收站 ${removedLocal.size} 项，${stillThere.size} 项未能删除（可能正被占用或权限不足）"
                    ctx == FileContext.LOCAL -> "已移至回收站 · ${items.size} 项"
                    else -> "已删除 ${items.size} 项"
                }
            )
            if (ok) {
                // 删掉的条目不能继续留在收藏里：收藏页是按 favorites 集合重算的快照，
                // 集合里留着 key，刷新/重进后已删条目又会被解析回来（群晖侧尤其明显）。
                val gonePaths = items.map { it.path.trimEnd('/') }.filter { it.isNotBlank() }.toSet()
                val gone = items.flatMap { favoriteKeysOf(it) }.toSet() + gonePaths
                if (gone.any { it in state.prefs.favorites } || gonePaths.any { it in state.synoFavoritePaths }) {
                    bumpSynoFavoriteMutation()
                    state = state.copy(
                        prefs = state.prefs.copy(favorites = state.prefs.favorites - gone),
                        synoFavorites = state.synoFavorites.filter { favoriteKey(it) !in gone },
                        synoFavoritePaths = state.synoFavoritePaths - gonePaths
                    )
                    persist()
                }
                if (ctx == FileContext.LOCAL) {
                    // 本地图片 / 视频删完要观察一段时间：厂商云相册不认「第三方删文件」，
                    // 会把本地副本消失当成「这台设备丢了」，从云端补回原路径。
                    // 发现回填就打持久标记，图片 / 视频分类里显示感叹号并置顶。
                    // 必须在移入回收站**之后**才有意义（文件已离开原路径）。
                    // 只登记**确实搬成功**的那几条：失败的原处还在，登记它会被误判成回填。
                    watchCloudRestore(removedLocal, restoreExpectations)
                    // **同时把这几条从系统媒体库索引里摘掉。**
                    //
                    // 回收站只是把文件 rename 到 .trash，MediaStore 那一行并不会
                    // 跟着消失（scanFile 对「路径已不存在」不清理索引）。不摘的话
                    // 系统相册里会留下一条看得到、点开却无法播放的僵尸条目——
                    // 用户原话「删除视频文件后，系统相册里还有残留显示但是无法播放」。
                    //
                    // 只处理图片与视频（相册的范围），只处理**真的搬成功**的条目
                    // （失败的那几条文件还在原路径，删索引会连带删掉文件）。
                    // 这一步在 IO 上、且全部静默失败，不影响删除结果。
                    val mediaPaths = removedLocal
                        .filter { !it.isFolder && MediaIndexCleaner.shouldClean(it.kind) }
                        .map { it.path }
                    if (mediaPaths.isNotEmpty()) {
                        MediaIndexCleaner.forgetPaths(getApplication(), mediaPaths)
                    }
                    // 增量更新瞬时生效（清单 14/20）；分类页由 applyLocalDelta→refreshLocal 重算，
                    // 不再闪现根目录（清单 1）。
                    // 同样只移除成功的那几条——失败的要留在列表里让用户重试。
                    applyLocalDelta(
                        removed = removedLocal.filter { !it.isFolder },
                        removedFolders = removedLocal.filter { it.isFolder }.map {
                            FolderCard(
                                name = it.name, meta = "", kind = FileKind.FOLDER,
                                path = it.path, date = it.timeLabel, count = it.childCount
                            )
                        }
                    )
                    // 分类页/真实目录再按磁盘实况校准一次，确保「提示成功」与「列表消失」同步。
                    reloadBrowserItems()
                } else {
                    if (ctx == FileContext.SYNO) {
                        // 记下本次删除单元：回收站按整只文件夹展示/还原（#recycle 目录树区分不出来）。
                        // 索引是本地 JSON，读写都要走 IO，别在 UI 线程上加一次文件读写。
                        withContext(Dispatchers.IO) {
                            synoRecycleIndex.add(items.mapNotNull { synoRecycleRecordOf(it) })
                        }
                        refreshSyno()
                    }
                    reloadBrowserItems()
                }
            }
        }
    }


/**
 * 逐项 / 逐文件的进度提示。
 *
 * 由 IO 线程上的回调调用，这里负责切回主线程写状态并做节流：几百个文件时
 * 不能每处理一个就重组一次界面，大约 20 次更新足够让人看出操作在推进。
 *
 * [itemDone]/[itemTotal] 用于目录内部进度：粘贴一个大文件夹时外层只有 1 项，
 * 只按项计数会一直停在「1/1」，用户依然觉得卡住。
 */
internal fun AppViewModel.publishLocalTaskProgress(
        prefix: String,
        done: Int,
        total: Int,
        itemDone: Int = 0,
        itemTotal: Int = 0
    ) {
        val inner = itemTotal > 1
        if (total <= 1 && !inner) return
        val unit = if (inner) itemTotal else total
        val at = if (inner) itemDone else done
        val step = (unit / 20).coerceAtLeast(1)
        if (at != unit && at % step != 0) return
        val label = when {
            total > 1 && inner -> "$prefix $done/$total 项 · 当前 $itemDone/$itemTotal 个文件…"
            total > 1 -> "$prefix $done/$total 项…"
            else -> "$prefix $itemDone/$itemTotal 个文件…"
        }
        viewModelScope.launch {
            // 操作可能已经结束（收尾已清空），别把标签又写回去。
            if (state.localTaskRunning) {
                state = state.copy(localTaskLabel = label)
            }
        }
    }


internal suspend fun AppViewModel.reloadBrowserItems() {
        val browser = state.browser ?: return
        // 收藏页不是真实目录：它的内容是 favorites 集合算出来的快照。
        // 以前这里走 local.list(root)，刷新后要么把根目录灌进收藏、要么纹丝不动，
        // 于是取消收藏的条目要退出重进才消失。现在一律按集合重算。
        if (browser.favorites) {
            val fresh = sortFiles(favoriteFiles(browser.ctx), tabKey = sortTabKeyOf(browser.ctx))
            val current = state.browser
            if (current != null && current.favorites && current.ctx == browser.ctx) {
                state = state.copy(browser = current.copy(items = fresh))
            }
            return
        }
        // 分类页（localCategory）没有真实目录路径：早期版本误走 local.list(root)
        // 会把根目录文件夹灌进分类列表（删除后「闪一下根目录」再变空的根因）。
        // 分类页必须按分类规则从快照重算。
        val category = browser.localCategory
        if (browser.ctx == FileContext.LOCAL && category != null) {
            val fresh = filesForLocalCategory(category, localSnapshotOf()) ?: return
            val ordered = if (category == "最近") fresh else sortFiles(fresh, tabKey = "local")
            val current = state.browser
            if (current != null && current.localCategory == category) {
                state = state.copy(browser = current.copy(items = ordered))
            }
            return
        }
        val items = withContext(Dispatchers.IO) {
            runCatching {
                when (browser.ctx) {
                    FileContext.LOCAL -> local.list(browser.location.ifBlank { state.localRoot }, state.prefs.showHiddenFiles)
                    FileContext.SYNO -> state.session?.let { dsm.list(it, browser.location) }.orEmpty()
                    FileContext.NET -> {
                        val connection = state.connections.firstOrNull { it.id == browser.netId }
                        if (connection == null) emptyList()
                        else network.list(connection, browser.location.ifBlank { connection.path })
                    }
                }
            }.getOrDefault(emptyList())
        }
        val current = state.browser
        if (current != null && current.ctx == browser.ctx && current.location == browser.location) {
            // 按这一页所在端取排序：三个端各自独立，不能落到 local。
            state = state.copy(browser = current.copy(items = sortFiles(items, tabKey = sortTabKeyOf(browser.ctx))))
        }
    }


    /** 由当前 state 的本地缓存拼出分类页所需快照（分类页重算用，避免误走目录列表）。 */
internal fun AppViewModel.localSnapshotOf(): com.yaoahos.myfilebox.android.data.LocalSnapshot =
        com.yaoahos.myfilebox.android.data.LocalSnapshot(
            files = state.localFiles,
            photos = state.photos,
            folders = state.localFolders,
            counts = state.categoryCounts,
            usedGb = state.localUsedGb,
            freeGb = state.localFreeGb,
            totalGb = state.localTotalGb,
            hasAccess = state.localAccess,
            rootPath = state.localRoot
        )


    /**
     * 本地增删的增量更新（清单 14/20）：创建/删除后先把内存缓存改对，UI 瞬时刷新；
     * 全量扫描移到后台静默校准，不再让每次操作都等整盘遍历。
     */
internal fun AppViewModel.applyLocalDelta(
        removed: List<FileEntry> = emptyList(),
        removedFolders: List<FolderCard> = emptyList(),
        addedFiles: List<FileEntry> = emptyList(),
        addedFolders: List<FolderCard> = emptyList()
    ) {
        val removedPaths = removed.map { it.path.trimEnd('/') }.toSet() +
            removedFolders.map { it.path.trimEnd('/') }.toSet()
        // 文件夹删除后，它内部的文件条目也已经不在磁盘上：只按「路径完全相等」剔除会让
        // 子文件继续留在 photos / recentFiles 等派生列表里，点开就是假权限错误。
        val goneFolders = removedFolders.map { it.path.trimEnd('/') }.filter { it.isNotBlank() }
        fun gone(raw: String): Boolean =
            isRemovedLocalPath(raw, removedPaths, goneFolders)
        val files = state.localFiles.filterNot { gone(it.path) } + addedFiles
        val folders = state.localFolders.filterNot { gone(it.path) } + addedFolders
        // 首页「图片」分类和「最近」不读 localFiles，各自读 photos / recentFiles / recentFast：
        // 只清 localFiles 会让已移入回收站的照片继续挂在首页分类里，点开时文件已不在原路径
        // （会走远端缓存失败分支，报「请确认…有读权限」的假权限错误）。
        // 这里把所有同源派生列表一起就地剔除，不等全盘扫描。
        val photos = state.photos.filterNot { gone(it.path) } +
            addedFiles.filter { it.kind == FileKind.IMAGE }
        if (removedPaths.isNotEmpty()) {
            recentFast = recentFast.filterNot { gone(it.path) }
        }
        val recentFiles = state.recentFiles.filterNot { gone(it.path) } +
            addedFiles.filter { !it.isFolder && it.modified > 0L && it.sizeBytes > 0L }
        val localFavorites = state.localFavorites.filterNot {
            gone(it.path) || gone(it.id)
        }
        // 每批本地增删推进一次代次：在途的全盘扫描若在删除前就开始，回来的是旧快照，
        // 必须作废重扫，否则会把已删照片又写回 photos / recentFiles（列表有、点开报错）。
        localMutationSeq++
        // 分类计数同步增减，首页分类卡数字立即正确。
        val counts = state.categoryCounts.toMutableMap()
        removed.forEach { e -> counts[e.kind] = ((counts[e.kind] ?: 0) - 1).coerceAtLeast(0) }
        addedFiles.forEach { e -> counts[e.kind] = (counts[e.kind] ?: 0) + 1 }
        // 当前浏览页若是本地真实目录，条目同步增删；若是分类页（图片/安装包/最近…），
        // 没有真实目录路径，必须按分类规则从刚更新的缓存立即重算——否则「删除成功但仍显示」
        // 要等全盘扫描结束甚至手动刷新才消失。
        val browser = state.browser
        val category = browser?.takeIf { it.ctx == FileContext.LOCAL }?.localCategory
        val snapshot = localSnapshotOf().copy(
            files = files, photos = photos, folders = folders, counts = counts
        )
        // 分类页重算：图片走 photos，最近走刚删过的 recentFiles，其余走 files。
        fun categoryItems(categoryName: String, page: BrowserState): List<FileEntry> {
            val fresh = when (categoryName) {
                "最近" -> recentFiles
                "图片" -> photos
                else -> filesForLocalCategory(categoryName, snapshot)
            } ?: return page.items
            return sortFiles(fresh, tabKey = "local")
        }
        val browserItems = if (browser != null && browser.ctx == FileContext.LOCAL && category == null) {
            browser.items.filterNot { gone(it.path) || gone(it.id) } + addedFiles.filter {
                it.path.trimEnd('/').substringBeforeLast('/') == browser.location.trimEnd('/')
            }
        } else if (browser != null && category != null) {
            categoryItems(category, browser)
        } else browser?.items
        // 返回栈里的每一页也是打开时的快照：删掉文件后按返回，旧页还会把已删条目带回来，
        // 点开同样打不开。这里与当前页同一口径就地剔除，不依赖刷新是否完成。
        val stack = state.browserStack.map { stackPage ->
            val stackItems = if (stackPage.ctx == FileContext.LOCAL) {
                when {
                    stackPage.localCategory != null -> categoryItems(stackPage.localCategory, stackPage)
                    stackPage.favorites -> mergeLocalFavorites(
                        // 收藏页按集合重算：集合里已删的 key 前面已经清掉。
                        folders.map { folderEntry(it) },
                        files,
                        localFavorites,
                        state.prefs.favorites
                    )
                    else -> stackPage.items.filterNot { gone(it.path) || gone(it.id) } + addedFiles.filter {
                        it.path.trimEnd('/').substringBeforeLast('/') == stackPage.location.trimEnd('/')
                    }
                }
            } else {
                stackPage.items
            }
            stackPage.copy(items = stackItems)
        }
        state = state.copy(
            localFiles = files,
            photos = photos,
            localFolders = folders,
            recentFiles = recentFiles,
            localFavorites = localFavorites,
            categoryCounts = counts,
            browser = browser?.copy(items = browserItems ?: browser.items),
            browserStack = stack,
            // 本地文件增删后，搜索结果不能再留着旧条目：`localSearchResults` 是
            // 一次遍历的快照，删除 / 新建 / 还原后不会自动更新，用户会看到
            // 「刚删掉的文件还在搜索结果里」。这里按同一批增删就地修一遍，
            // 省掉一次全盘重扫（重扫要几百毫秒到几秒，而且会把滚动位置顶掉）。
            localSearchResults = state.localSearchResults
                .filterNot { gone(it.path) }
                .plus(addedFiles)
        )
        // 后台校准全量数据（不阻塞 UI）。
        refreshLocal()
    }


/**
 * 删除后判断路径是否已不属于本地：精确命中删除项，或位于被删文件夹之下。
 *
 * 单独抽成纯函数便于单测：删文件夹时其内部文件也必须算「已不在」，否则
 * photos / recentFiles 会继续保留子文件，点开时报出与事实不符的权限提示。
 */
internal fun isRemovedLocalPath(raw: String, removedPaths: Set<String>, goneFolders: List<String>): Boolean {
    val p = raw.trimEnd('/')
    if (p.isEmpty()) return false
    if (p in removedPaths) return true
    return goneFolders.any { folder -> p == folder || p.startsWith("$folder/") }
}


/**
 * 点开本地条目时发现文件已不在原路径：就地把它（以及同一次打开涉及的缺失项）
 * 从所有本地派生缓存里摘掉，避免列表一直留着点开报错的「幽灵条目」。
 *
 * 这是 [applyLocalDelta] 的精简版：不触发重扫、不加计数，只做剔除与代次推进。
 */
internal fun AppViewModel.pruneMissingLocalEntries(missing: List<FileEntry>) {
        if (missing.isEmpty()) return
        val gonePaths = missing.map { it.path.trimEnd('/') }.filter { it.isNotBlank() }.toSet()
        if (gonePaths.isEmpty()) return
        fun FileEntry.missingGone(): Boolean = path.trimEnd('/') in gonePaths || id.trimEnd('/') in gonePaths
        localMutationSeq++
        val browser = state.browser
        val filteredBrowser = browser?.let { page ->
            if (page.ctx == FileContext.LOCAL && page.localCategory == null) {
                page.copy(items = page.items.filterNot { it.missingGone() })
            } else page
        }
        state = state.copy(
            localFiles = state.localFiles.filterNot { it.missingGone() },
            photos = state.photos.filterNot { it.missingGone() },
            recentFiles = state.recentFiles.filterNot { it.missingGone() },
            localFavorites = state.localFavorites.filterNot { it.missingGone() },
            localSearchResults = state.localSearchResults.filterNot { it.missingGone() },
            browser = filteredBrowser,
            browserStack = state.browserStack.map { page ->
                if (page.ctx == FileContext.LOCAL && page.localCategory == null) {
                    page.copy(items = page.items.filterNot { it.missingGone() })
                } else page
            }
        )
        // recentFast 是普通字段（非 Compose State），修改后不影响重组，直接写回即可。
        recentFast = recentFast.filterNot { it.missingGone() }
        val subject = missing.first()
        state = state.copy(
            message = "「${subject.name}」已不在原位置（可能已被删除或移入回收站）"
        )
    }


/**
 * 本地删除成功后，把图片 / 视频登记进「云备份回填」的持久待观察清单。
 *
 * 只有图片与视频需要登记：文档、压缩包不在相册的同步范围里。
 * 登记是**落盘**的（保留 7 天），之后每次本地扫描由 [CloudRestoreWatch.checkPending]
 * 复核——这样几小时后、甚至重启之后才回填的也能被发现，不再受固定观察窗口限制。
 *
 * 图片额外采集宽高：云相册回填常是降分辨率版本，按字节数会比不出来。
 */
internal fun AppViewModel.watchCloudRestore(
    items: List<FileEntry>,
    expectations: List<CloudRestoreWatch.Expectation>
) {
        if (expectations.isEmpty()) return
        val movedPaths = items.map { it.path.trimEnd('/') }.toSet()
        val targets = expectations.filter { it.path in movedPaths }
        if (targets.isEmpty()) return
        val app = getApplication<Application>()
        // 宽高已在删除前采好；这里只做锁 + 落盘，避免二次读盘读到空路径。
        viewModelScope.launch(Dispatchers.IO) {
            CloudRestoreWatch.watchAfterDelete(app, targets)
        }
    }
