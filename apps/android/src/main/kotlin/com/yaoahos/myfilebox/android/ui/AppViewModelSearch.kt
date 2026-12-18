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
import com.yaoahos.myfilebox.android.data.CloudConfigFile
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
import com.yaoahos.myfilebox.android.data.ExtractConflict
import com.yaoahos.myfilebox.android.data.ArchivePasswordRequired
import com.yaoahos.myfilebox.android.data.TransferAbortedException
import com.yaoahos.myfilebox.android.data.RecentPolicy
import com.yaoahos.myfilebox.android.data.NetworkRepository
import com.yaoahos.myfilebox.android.data.SecretVault
import com.yaoahos.myfilebox.android.data.SftpRepository
import com.yaoahos.myfilebox.android.data.StreamProxy
import com.yaoahos.myfilebox.android.data.SearchIndexCache
import com.yaoahos.myfilebox.android.data.ParsedServer
import com.yaoahos.myfilebox.android.data.QuickConnectEndpoint
import com.yaoahos.myfilebox.android.data.friendlyNetError
import com.yaoahos.myfilebox.android.data.DeviceNet
import com.yaoahos.myfilebox.android.data.NetStatus
import com.yaoahos.myfilebox.android.data.offlineNetworkMessage
import com.yaoahos.myfilebox.android.data.networkStatusNotice
import com.yaoahos.myfilebox.core.displayLeaf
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import com.yaoahos.myfilebox.core.compareNatural


    // ---------------------------------------------------------------- search

internal fun AppViewModel.openSearch(ctx: FileContext = contextOf(state.tab)) {
        // 网络端**不给「所有位置」**，默认锁定第一个连接。
        //
        // SMB / FTP / WebDAV 没有服务端搜索：同时搜多个连接意味着同时遍历多台设备，
        // 耗时成倍；更糟的是其中一台离线时，整次搜索会被它的超时拖住，
        // 用户看到的就是「搜索一直转圈、别的连接明明在线也搜不出来」。
        // 固定单连接后，界面上「位置」永远是一个具体的连接名，不会再出现「所有位置」。
        val defaultNet = if (ctx == FileContext.NET) state.connections.firstOrNull() else null
        state = state.copy(
            search = SearchState(
                ctx = ctx,
                folder = defaultNet?.id ?: "all",
                folderLabel = defaultNet?.name ?: "所有位置"
            ),
            selected = emptySet(),
            selectionActive = false,
            searchSelected = emptySet(),
            searchSelecting = false,
            searchIndexing = ctx != FileContext.LOCAL,
            // 上一轮的结果不能带过来：换了端（本地↔群晖↔网络）后旧条目根本没有意义。
            localSearchResults = emptyList(),
            localSearchRunning = false,
            localSearchCoverage = null
        )
        ensureSearchIndex()
    }


internal fun AppViewModel.closeSearch() {
        searchIndexJob?.cancel()
        searchJob?.cancel()
        state = state.copy(
            search = null,
            searchIndexing = false,
            localSearchRunning = false,
            searchSelected = emptySet(),
            searchSelecting = false
        )
    }


/**
 * 输入框文字变化：**只更新草稿，不触发任何搜索**。
 *
 * 为什么改掉「边输入边搜」：
 * - 本地遍历虽然便宜，但整盘遍历一次要扫几十万个目录项，逐字触发会把磁盘 IO 打满
 *   （用户反馈「容易造成 IO 资源浪费」）；
 * - 远端搜索每敲一个字就是一次 `start` 请求，DSM 建任务要几百毫秒，前一个还没回
 *   后一个已经发出，最后既慢又出不来结果。
 *
 * 现在搜索只在两种时机发生：点搜索键（[submitSearch]）、换位置 / 后缀筛选
 * （那两个是离散选择，选定即生效更自然）。
 */
internal fun AppViewModel.updateSearchQuery(query: String) {
        val search = state.search ?: return
        if (search.query == query) return
        // 输入变 = 上一批结果已过期。这里**不**清空结果表，也不置任何「搜索中」标记：
        // 结果表由 submittedQuery 决定，草稿变了它自然不变；
        // 界面靠 hasSubmitted 判断该不该显示「没有找到」。
        state = state.copy(search = search.copy(query = query))
    }


/**
 * 点「搜索」才真正触发一次搜索。
 *
 * 会顺带清空勾选：换了关键词，上一批勾选的条目已经看不见了，
 * 留着会让「删除 5 项」把屏幕外的文件一起删掉。
 */
internal fun AppViewModel.submitSearch() {
        val search = state.search ?: return
        if (search.query.isBlank() && search.ext.isBlank()) return
        // 提交：把草稿写进 submittedQuery 并标记「已提交过」。
        // 之后过滤只认 submittedQuery；界面靠 hasSubmitted 决定要不要显示「没有找到」。
        state = state.copy(
            search = search.copy(submittedQuery = search.query, hasSubmitted = true),
            searchSelected = emptySet(),
            searchSelecting = false
        )
        when (search.ctx) {
            FileContext.LOCAL -> runLocalSearch()
            FileContext.SYNO -> runSynoServerSearch()
            FileContext.NET -> ensureSearchIndex()
        }
    }


    /**
     * 本地搜索：在 IO 线程实时遍历，结果写回 [MyFileBoxState.localSearchResults]。
     *
     * 触发点只有「关键词 / 后缀 / 位置变化」，由调用方负责防抖（界面已有 160ms
     * debounce）。这里再做一层「同一时刻只跑一次」：新请求进来先取消上一轮，
     * 否则快速输入时会同时跑好几趟全盘遍历，互相拖慢又互相覆盖结果。
     *
     * 遍历范围按位置收窄：用户选了具体目录就只扫那一支，不整盘扫。
     */
internal fun AppViewModel.runLocalSearch() {
        val search = state.search ?: return
        if (search.ctx != FileContext.LOCAL) return
        val query = search.submittedQuery.trim()
        val suffixes = suffixTokensOf(search.ext)
        // 关键词与后缀都空：不清结果，也不遍历——「什么都没输」不搜索。
        if (query.isEmpty() && suffixes.isEmpty()) {
            searchJob?.cancel()
            state = state.copy(localSearchResults = emptyList(), localSearchRunning = false, localSearchCoverage = null)
            return
        }
        // 位置选了具体目录就用它当根；「所有位置」才扫整个存储根。
        val roots = when {
            search.folder == "all" -> listOf(state.localRoot.ifBlank {
                Environment.getExternalStorageDirectory().absolutePath
            })
            search.folder.isNotBlank() -> listOf(search.folder)
            else -> listOf(state.localRoot)
        }
        searchJob?.cancel()
        state = state.copy(localSearchRunning = true)
        searchJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                local.searchFiles(
                    roots = roots,
                    nameQuery = query,
                    extTokens = suffixes,
                    wantFolders = true,
                    // 搜索与列表同一口径：开关关闭时隐藏项不参与搜索，
                    // 打开时连 `.` 开头的目录也一起遍历。
                    showHidden = state.prefs.showHiddenFiles
                )
            }
            // 结果回来时条件可能已经变了（用户又点了搜索 / 改了后缀）：用最新条件比对，
            // 不一致就丢弃这一批，交给下一轮——否则列表会闪回旧关键词的结果。
            //
            // 比对的是 **submittedQuery**，不是输入框草稿：草稿在用户继续打字时必然变化，
            // 若拿草稿比对，这一批结果会被误判为过期而丢弃——用户看到的就是
            // 「点了搜索，转一圈，什么都没搜到」，其实结果已经回来了。
            val now = state.search ?: return@launch
            if (now.ctx != FileContext.LOCAL) return@launch
            if (now.submittedQuery.trim() != query || suffixTokensOf(now.ext) != suffixes) return@launch
            if (currentCoroutineContext().isActive.not()) return@launch
            state = state.copy(
                localSearchResults = result.items,
                localSearchRunning = false,
                localSearchCoverage = LocalSearchCoverage(
                    roots = result.roots,
                    scannedDirs = result.scannedDirs,
                    scannedEntries = result.scannedEntries,
                    truncated = result.truncated
                )
            )
        }
    }


internal fun AppViewModel.setSearchFolder(folder: String, label: String = "") {
        val search = state.search ?: return
        state = state.copy(
            search = search.copy(
                folder = folder,
                folderLabel = when {
                    folder == "all" -> "所有位置"
                    label.isNotBlank() -> label
                    else -> search.folderLabel.ifBlank { "所有位置" }
                }
            ),
            // 换搜索位置 = 换结果集，旧勾选不再可见，一并清掉。
            searchSelected = emptySet(),
            searchSelecting = false
        )
        // **换位置不发起搜索，只改条件。**
        //
        // 位置与后缀都是搜索条件，只有点搜索键（或回车）才算用户决定要搜这一批。
        // 早先这里同步提交草稿并立刻重发请求：用户只是挑了个共享，界面就自己搜起来，
        // 一次远端搜索几百毫秒到几秒，还会把当前结果整片换掉。
        //
        // 不重搜也不损失什么：searchResults 会按 search.folder 再收窄一遍
        //（见 matchesFolder），现有结果立即按新位置生效。
    }


internal fun AppViewModel.setSearchExt(ext: String) {
        val search = state.search ?: return
        state = state.copy(
            // 后缀同位置一样只改条件，不提交、不搜索。
            search = search.copy(ext = ext),
            searchSelected = emptySet(),
            searchSelecting = false
        )
        // searchResults 会按 ext 再筛一遍，选完后缀现有结果立即按新口径收窄。
    }


    /**
     * 一次性清掉搜索页的两个筛选（位置 + 后缀），供返回键使用。
     *
     * 与 [clearNameFilter] 同一角色：返回键在搜索页上的第二层动作（第一层退选择态）。
     * 不能连着调 setSearchFolder + setSearchExt——那会触发两遍重搜（本地遍历两遍、
     * 群晖发两次请求），用户看到进度条闪两下。合并成一次只重搜一遍。
     */
internal fun AppViewModel.clearSearchFilters() {
        val search = state.search ?: return
        if (search.folder == "all" && search.ext.isBlank()) return
        state = state.copy(
            search = search.copy(
                folder = "all",
                folderLabel = "所有位置",
                ext = "",
                // 只改筛选条件、不改关键词：草稿与已提交词保持原样，
                // 清完筛选看到的是「同一个关键词、更大范围」的结果。
                submittedQuery = search.query,
                hasSubmitted = true
            ),
            // **不动选择态。**
            //
            // 早先这里把 searchSelected / searchSelecting 一起清了：返回时若用户正处在
            // 多选里，一次返回会「清筛选 + 退选择」两件事一起发生——用户看到的又是
            // 「一步到位」。选择态与筛选是两层，各自由 performBack 的对应分支处理：
            // 先由 clearSearchSelection 退选择，下一次返回才轮到清筛选。
        )
        when (search.ctx) {
            FileContext.LOCAL -> runLocalSearch()
            FileContext.SYNO -> runSynoServerSearch()
            else -> ensureSearchIndex()
        }
    }


    /**
     * 搜索位置选择器的第一层：本地直接列出存储根目录下的文件夹（不再提供
     * 与「所有位置」语义冲突的「内部存储」条目），群晖列共享文件夹，网络列连接。
     */
internal fun AppViewModel.searchRootDestinations(ctx: FileContext): List<Destination> = when (ctx) {
        FileContext.LOCAL -> runCatching {
            File(state.localRoot.ifBlank { Environment.getExternalStorageDirectory().absolutePath })
                .listFiles().orEmpty()
                .filter { it.isDirectory && !it.name.startsWith('.') && it.canRead() }
                .sortedWith(Comparator { a, b -> compareNatural(a.name, b.name) })
                .map { Destination(DestType.LOCAL, it.absolutePath, it.name, "$MODULE_LABEL_LOCAL / ${it.name}", it.absolutePath) }
        }.getOrDefault(emptyList())
        FileContext.SYNO -> state.shares.map {
            Destination(DestType.SYNO, it.path, it.title, "$MODULE_LABEL_SYNO / ${it.title}", it.path)
        }
        FileContext.NET -> state.connections.map {
            Destination(DestType.NET, it.id, it.name, "${it.protocol} / ${it.host}", network.rootPath(it))
        }
    }


    /** 搜索位置选择器的唯一键：网络端要带上连接 id，否则不同连接的同一路径会串。 */
internal fun AppViewModel.searchFolderKey(dest: Destination): String =
        if (dest.type == DestType.NET) "net:${dest.key}|${dest.path}" else dest.path


internal fun AppViewModel.searchFolderValueOf(dest: Destination, isRoot: Boolean): String = when (dest.type) {
        DestType.NET -> if (isRoot) dest.key else "net:${dest.key}|${dest.path}"
        else -> dest.path
    }


    /**
     * 群晖 / 网络的远端搜索索引：**先读本地快照，再后台补差异**。
     *
     * 旧实现把索引只放在内存里，冷启动每次进搜索页都要重新遍历共享与连接
     * （走中继时是几十次 LIST 请求），用户感受就是「每次冷启动都要新建索引」。
     * 现在：
     * 1. 打开搜索页时立刻加载上次的索引（本地 JSON 快照，毫秒级），马上可搜；
     * 2. 同时在后台按需重建一份完整的，回来后替换并覆盖快照；
     * 3. 已有索引但用户明确要刷新时，走 [rebuildSearchIndex] 强制重建。
     *
     * 深度与条数：旧值（群晖 4 层 / 1200 条、网络 3 层 / 900 条）太浅，真实共享里
     * `备份/年/月/项目/导出` 这类结构一深就搜不到。这里按「目录数上限」收敛而不是
     * 固定层数，既保证深度，又挡住异常宽的树。
     */
internal fun AppViewModel.ensureSearchIndex() {
        val search = state.search ?: return
        if (search.ctx == FileContext.LOCAL) {
            // 本地不再依赖「索引」：搜索时实时遍历（见 [runLocalSearch]）。
            if (state.searchIndexing) state = state.copy(searchIndexing = false)
            return
        }
        if (searchIndexJob?.isActive == true) return
        if (search.ctx == FileContext.SYNO) {
            // 群晖走**服务端实时搜索**（SYNO.FileStation.Search）：由 NAS 自己遍历，
            // 客户端只收结果——原版 DS file 就是这条路，一次就能覆盖全盘。
            // 所以这里**不需要**建索引，真正的工作在 [runSynoServerSearch]。
            if (state.searchIndexing) state = state.copy(searchIndexing = false)
            return
        } else if (search.ctx == FileContext.NET) {
            if (state.searchIndexNet.isNotEmpty()) {
                if (state.searchIndexing) state = state.copy(searchIndexing = false)
                return
            }
            val owner = netIndexOwner()
            val cached = if (owner.isNotBlank()) SearchIndexCache.loadNet(prefsStore, owner) else null
            if (cached != null && cached.isNotEmpty()) {
                state = state.copy(searchIndexNet = cached, searchIndexing = true)
            } else {
                state = state.copy(searchIndexing = true)
            }
            val connections = state.connections
            if (connections.isEmpty()) {
                state = state.copy(searchIndexing = false)
                return
            }
            searchIndexJob = viewModelScope.launch {
                val loaded = withContext(Dispatchers.IO) { crawlNetIndex(connections) }
                state = state.copy(searchIndexNet = loaded, searchIndexing = false)
                if (loaded.isNotEmpty() && owner.isNotBlank()) {
                    withContext(Dispatchers.IO) { SearchIndexCache.saveNet(prefsStore, owner, loaded) }
                }
            }
        }
    }


    /**
     * 群晖服务端实时搜索：关键词变化时调用，由 NAS 自己遍历。
     *
     * 与本地搜索同为「实时」，但执行位置在 NAS 上：客户端发一次 `start`，随后轮询
     * `list` 拿增量结果。所以：
     * - 不再需要索引，也不再需要 [crawlSynoIndex] 那条 BFS；
     * - 结果永远是最新的（NAS 上的文件刚改名也能立刻搜到）；
     * - 覆盖全盘，不受客户端「请求次数上限」限制。
     *
     * 老固件没有这个接口时静默回退到索引路径（[ensureSearchIndex]），
     * 不弹错误——用户不需要知道用的是哪条实现。
     */
internal fun AppViewModel.runSynoServerSearch() {
        val search = state.search ?: return
        if (search.ctx != FileContext.SYNO) return
        val session = state.session ?: return
        if (session.sid.isBlank()) return
        val query = search.submittedQuery.trim()
        val ext = suffixTokensOf(search.ext)
        if (query.isEmpty() && ext.isEmpty()) {
            // 关键词被清空：停掉在跑的搜索，同时清空结果。
            // 注意不能用 `localSearchRunning`——那是本地遍历的标记，群晖这条不走本地。
            searchJob?.cancel()
            state = state.copy(searchIndexSyno = emptyList(), searchIndexing = false)
            return
        }
        // 位置选了具体共享就只在那一个下搜；「所有位置」用所有共享。
        val roots = when {
            search.folder == "all" -> state.shares.map { it.path }
            search.folder.isNotBlank() -> listOf(search.folder)
            else -> state.shares.map { it.path }
        }.filter { it.isNotBlank() }
        // 共享列表还没加载出来时不发请求。
        //
        // 旧实现这里会让 roots 退化成 `listOf("/")`，而 DSM 的 Search.start 不接受
        // 根路径作为 folder_path（返回错误或空结果）——用户看到的就是「搜什么都搜不到」。
        //
        // **但直接报「共享未加载」也是错的**：全新安装后第一次进搜索页时，
        // `state.shares` 一定是空的（它只在进入群晖页触发 refreshSyno 时才填充），
        // 于是首次搜索必然扑空、用户被告知「先回去刷新一下」；等他刷完再搜第二次
        // 就正常了——这正是「安装后第一次群晖搜索搜不到结果、第二次就正常」的真因。
        // 现在：shares 为空时**就地补一次加载**，拿到共享再继续这次搜索，
        // 用户不需要先跑去群晖页点刷新。
        // roots 为空时**在下面的 searchJob 里先补加载共享**（不在这里阻塞主线程）。
        // 补加载成功就以它为搜索范围；失败才提示。
        searchJob?.cancel()
        val cancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        // **本次搜索的序号**：回调里必须校验它仍是当前那次，才允许写回状态。
        //
        // `searchJob?.cancel()` 并不能立刻让旧 job 停下：它内部的 OkHttp `execute()`
        // 是阻塞调用，取消信号要等这一轮请求返回后才被观察到。期间旧 job 的
        // `onBatch` / 收尾仍会把旧结果写进 `state`——新搜索已经清空了列表，
        // 于是界面出现「已找到 2 个，仍在搜索…」却永远不结束（`searchIndexing`
        // 被旧 job 的收尾逻辑反复覆盖）。真机复现过多次。
        // 用递增序号做「这一批还属不属于当前搜索」的唯一判据。
        val searchSeq = ++synoSearchSeq
        // 判据走 [isCurrentSearchState]（单测锁住语义，见 SynoSearchSeqTest）。
        fun stillCurrent() = isCurrentSearchState(searchSeq, synoSearchSeq, cancelFlag.get())
        // 收集诊断：把 start/轮询的原始响应拼起来，搜不到时直接展示给用户看。
        // 这是排查「群晖搜不到」唯一可靠的手段——不靠猜参数，看服务端到底怎么回的。
        val diag = StringBuilder()
        // 渐进渲染用的累积表：DSM 是按批返回的，而旧实现要等**全部批次**收齐才写一次
        // 状态——用户盯着转圈十几秒才看到结果，体感就是「比 DS file 慢得多」。
        // 现在每来一批就追加显示，第一批通常几百毫秒内就到。
        val live = java.util.concurrent.CopyOnWriteArrayList<FileEntry>()
        // 界面刷新节流：同一时间窗内的多批合并成一次 state 提交。
        //
        // 每批都 `state.copy` 会让整份列表状态对象重建一次，而 Compose 侧要重新计算
        // 排序、重新组合 LazyColumn；结果上千条时，一批 200 条 × 十来批的重组开销
        // 比 NAS 那边的搜索时间还显眼。100ms 合并是「看得见的即时」与「不做无用功」
        // 之间的分界（一帧 16.6ms，100ms 约 6 帧，肉眼看不出延迟）。
        val lastUiAt = java.util.concurrent.atomic.AtomicLong(0L)
        state = state.copy(searchIndexing = true, searchIndexSyno = emptyList())
        searchJob = viewModelScope.launch {
            // **首次搜索补加载共享列表。**
            //
            // 全新安装后第一次进搜索页时 `state.shares` 必然是空的（它只在进入群晖页
            // 触发 refreshSyno 时才填充），旧实现直接报「共享未加载、请先回去刷新」，
            // 于是「第一次搜不到、手动刷新后第二次才正常」。这里就地补一次，
            // 拿到共享再继续本次搜索；顺带预建了连接（首次 TLS 握手提前完成），
            // 后续那次 search 也不会再吃一遍建连开销。
            var foldersToSearch = roots
            if (foldersToSearch.isEmpty()) {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching { dsm.shares(session) }.getOrNull()
                }.orEmpty()
                if (!stillCurrent()) return@launch
                if (loaded.isNotEmpty()) {
                    state = state.copy(shares = loaded)
                    val searchNow = state.search
                    foldersToSearch = when {
                        searchNow != null && searchNow.folder.isNotBlank() && searchNow.folder != "all" ->
                            listOf(searchNow.folder)
                        else -> loaded.map { it.path }
                    }.filter { it.isNotBlank() }
                }
            }
            if (foldersToSearch.isEmpty()) {
                state = state.copy(
                    searchIndexSyno = emptyList(),
                    searchIndexing = false,
                    message = "群晖共享文件夹尚未加载，请检查群晖连接后重试"
                )
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // **一次任务搜索全部共享**（不做按共享并发）。
                    //
                    // 曾试过每个共享各建一个任务并发下发：理论上首屏能更快，但实测发现
                    // `searchFiles` 内部是 OkHttp 阻塞调用，协程超时**无法中断**正在
                    // blocked 的 execute()。只要有一个共享卡住，`awaitAll` 就永远等不到，
                    // 界面永久停在「已找到 N 个，仍在搜索…」——比串行更糟。
                    // 实测单任务搜 6 个共享只用 730ms，并发拿不到有意义的收益，
                    // 因此回到单任务。
                    dsm.searchFiles(
                        session = session,
                        folders = foldersToSearch,
                        keyword = query,
                        extensions = ext,
                        onDiag = { line ->
                            synchronized(diag) { diag.append(line).append('\n') }
                        },
                        onBatch = { batch ->
                            if (batch.isNotEmpty() && stillCurrent()) {
                                live.addAll(batch)
                                val now = System.currentTimeMillis()
                                val prev = lastUiAt.get()
                                // 时间窗内的批次只累积不提交；最后一次由收尾写回。
                                if (now - prev >= 100L && lastUiAt.compareAndSet(prev, now)) {
                                    val snapshot = live.toList()
                                    viewModelScope.launch {
                                        // 用 stillCurrent() 而不是 isActive：旧 job 的批次
                                        // 也要拦掉（见 searchSeq 的注释）。
                                        if (stillCurrent()) {
                                            // **`searchIndexing` 一直保持 true 直到服务端 finished。**
                                            //
                                            // 早先首批到达就把它置 false：结果列表一边在增长，
                                            // 顶上却已经写着「完成」——用户看到的就是
                                            // 「显示搜索完成，过一会又刷新出几条新内容」。
                                            // 「有结果」和「搜完了」是两件事，状态必须如实反映后者。
                                            state = state.copy(searchIndexSyno = snapshot)
                                        }
                                    }
                                }
                            }
                        },
                        isCancelled = { !stillCurrent() }
                    )
                }
            }
            // 不是当前这一次的搜索：整段结果作废，绝不写回状态。
            if (!stillCurrent()) return@launch
            result.onSuccess { hits ->
                // **以服务端完整结果为准，`live` 只做兜底。**
                //
                // 早先写的是「取 live/hits 中更大的一方」，理由是「怕节流窗口漏提交」。
                // 这个理由是错的，而且会放大错误：`live` 是**这个协程内部**的累积表，
                // 一旦本次服务端实际返回 0 条（比如切换筛选后旧任务先返回），
                // `live` 里可能还留着上一轮的条目——于是界面显示 889 条，
                // 而日志里 `collected=0 elapsed=36ms`（真机实测抓到过）。
                // 现在：hits 非空就用 hits；只有 hits 为空而 live 非空时才用 live，
                // 那才是「服务端有结果但一批都没提交上」的极窄场景。
                val finalList = if (hits.isNotEmpty()) hits else live.toList()
                state = state.copy(
                    searchIndexSyno = finalList,
                    searchIndexing = false,
                    // **0 条不再把原始 JSON 弹给用户。**
                    //
                    // 早先这里直接拼上 `_sid` / `taskid` / `has_not_index_share` 的原始响应，
                    // 界面上是一段以「群晖返回 0 条。诊断：」开头的技术字样——用户以为
                    // 软件报错了（截图反馈过）。搜不到本身是正常结果之一，只需要一句人话；
                    // 真需要排查时看 logcat（下面已经把完整诊断打进 MyFileBoxSearch）。
                    message = if (finalList.isEmpty()) "没有找到匹配的文件或文件夹" else null
                )
            }.onFailure {
                // **不再回退到 crawl 建索引**。
                //
                // 旧实现在失败时调 crawlSynoIndex（几百次 LIST 请求），于是界面上
                // 同时出现「正在建立索引」和「搜索中」，而且用户要等好几分钟。
                // 服务端搜索失败（固件不支持 / 参数被拒 / 网络抖动）就该直接如实报错，
                // 让用户知道「这个 NAS 搜不了」，而不是假装在干活。
                //
                // 旧 job 的失败同样不能写回（会把新搜索的状态改成「失败」）：
                // 这里再校验一次序号。
                if (!stillCurrent()) return@onFailure
                state = state.copy(
                    searchIndexSyno = emptyList(),
                    searchIndexing = false,
                    message = "群晖搜索失败：${it.message ?: "未知原因"}"
                )
            }
        }
        // 页面关闭 / 换词时中断这次搜索：置位让 withContext 里的循环尽早退出，
        // 协程取消时会走进 finally 去 stop NAS 上的任务。
        searchJob?.invokeOnCompletion { cancelFlag.set(true) }
    }


    /** 网络索引的归属键：连接 id + 根路径，改连接即失效。 */
private fun AppViewModel.netIndexOwner(): String =
        SearchIndexCache.netOwner(state.connections.map { it.id to network.rootPath(it) })


    /**
     * 广度优先遍历群晖全部共享，收集可用于搜索的条目。
     *
     * 上限按「请求次数」而不是「条目数」收敛：一次 LIST 最多回 1000 条，
     * 用条目数做上限会让「一个超大目录」直接吃掉全部额度，后面的共享永远搜不到。
     * 这里限制 LIST 请求次数（[SYNO_INDEX_MAX_REQUESTS]），每个共享都分到名额。
     */
private suspend fun AppViewModel.crawlSynoIndex(session: Session): List<FileEntry> {
        val all = mutableListOf<FileEntry>()
        val shares = state.shares
        if (shares.isEmpty()) return all
        // 每个共享至少能分到 12 次请求，共享特别多时按比例压缩。
        val perShare = maxOf(12, SYNO_INDEX_MAX_REQUESTS / shares.size.coerceAtLeast(1))
        shares.forEach { share ->
            var requests = 0
            val queue = ArrayDeque<String>()
            queue.add(share.path)
            while (queue.isNotEmpty() && requests < perShare && all.size < SYNO_INDEX_MAX_ENTRIES) {
                val path = queue.removeFirst()
                val items = runCatching { dsm.list(session, path) }.getOrDefault(emptyList())
                requests++
                all += items
                items.filter { it.isFolder }.forEach { queue.add(it.path) }
            }
        }
        return all
    }


    /** 遍历所有网络连接，收集可用于搜索的条目（上限按请求次数收敛，理由同群晖）。 */
private suspend fun AppViewModel.crawlNetIndex(connections: List<NetworkConnection>): Map<String, List<FileEntry>> =
        connections.associate { conn ->
            val all = mutableListOf<FileEntry>()
            var requests = 0
            val queue = ArrayDeque<String>()
            queue.add(network.rootPath(conn))
            while (queue.isNotEmpty() && requests < NET_INDEX_MAX_REQUESTS && all.size < NET_INDEX_MAX_ENTRIES) {
                val path = queue.removeFirst()
                val items = runCatching { network.list(conn, path) }.getOrDefault(emptyList())
                requests++
                all += items
                items.filter { it.isFolder }.forEach { queue.add(it.path) }
            }
            conn.id to all
        }


    /**
     * 用户明确要求重建索引（下拉刷新搜索页 / 切换位置后重建）。
     *
     * 与 [ensureSearchIndex] 的区别：那个有缓存就直接用，这个一定要重新遍历一遍，
     * 用于「确实新增了文件但索引里没有」的场景。
     */
internal fun AppViewModel.rebuildSearchIndex() {
        val search = state.search ?: return
        searchIndexJob?.cancel()
        when (search.ctx) {
            FileContext.LOCAL -> {
                state = state.copy(localSearchResults = emptyList(), localSearchCoverage = null)
                runLocalSearch()
            }
            FileContext.SYNO -> {
                // 群晖没有「索引」可重建：重新发一次服务端搜索即可。
                // 旧实现把 searchIndexSyno 清空后调 ensureSearchIndex，而后者在群晖
                // 分支直接 return——于是下拉刷新什么都没发生（用户看到的是转一下圈
                // 就停，结果还是旧的）。
                state = state.copy(searchIndexSyno = emptyList(), searchIndexing = true)
                runSynoServerSearch()
            }
            FileContext.NET -> {
                if (state.connections.isEmpty()) return
                state = state.copy(searchIndexNet = emptyMap(), searchIndexing = true)
                ensureSearchIndex()
            }
        }
    }


/**
 * 远端搜索的防抖窗口。
 *
 * 400ms 的依据：DSM 建一次搜索任务平均 200~600ms（中继连接更久），中文输入法
 * 平均击键间隔 150~250ms。窗口太短（<150ms）等于没防抖，太长（>800ms）会让人觉得
 * 「打完字没反应」。400ms 刚好落在「停手就打」的区间。
 */
private const val REMOTE_SEARCH_DEBOUNCE_MS = 400L


private const val SYNO_INDEX_MAX_REQUESTS = 380
private const val SYNO_INDEX_MAX_ENTRIES = 20000
private const val NET_INDEX_MAX_REQUESTS = 300
private const val NET_INDEX_MAX_ENTRIES = 12000


    /**
     * 位置筛选项是固定的目录集合，绝不能被搜索关键词过滤。
     * 返回 Pair(用于过滤的值, 用户看到的友好名)。
     */
internal fun AppViewModel.searchFolders(search: SearchState): List<Pair<String, String>> {
        val raw = when (search.ctx) {
            FileContext.LOCAL -> buildList {
                val root = state.localRoot.trimEnd('/').ifBlank {
                    Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
                }
                // 不再提供「内部存储」这一项：它的语义和「所有位置」重复，
                // 而且和系统根目录同名，用户分不清选的是哪一个。
                state.localFolders.forEach { add(it.path.trimEnd('/') to it.name) }
                // 实际扫描到的文件所在目录也应可选。
                state.localFiles.mapNotNull { it.path.substringBeforeLast('/', "").ifBlank { null } }
                    .distinct()
                    .forEach { dir -> add(dir to File(dir).name.ifBlank { dir }) }
                // 系统常用目录即使暂时没扫描到文件也列为候选。
                listOf(
                    "Download" to "下载", "DCIM" to "相机", "Pictures" to "图片",
                    "Movies" to "视频", "Music" to "音乐", "Documents" to "文档"
                ).forEach { (dir, label) -> add("$root/$dir" to label) }
            }
            FileContext.SYNO -> state.shares.map { it.path.trimEnd('/') to it.title }
            FileContext.NET -> state.connections.map { it.id to it.name }
        }
        return raw.filter { it.first.isNotBlank() }.distinctBy { it.first }
    }


internal fun AppViewModel.matchesFolder(file: FileEntry, value: String, ctx: FileContext): Boolean {
        if (value == "all") return true
        if (ctx == FileContext.NET) {
            // 连接级过滤（纯 id）时结果池已按连接收敛；深一层用 net:id|path。
            if (!value.startsWith("net:")) return true
            val path = value.substringAfter('|', "").trimEnd('/')
            if (path.isBlank()) return true
            return isUnderPath(file.path, path)
        }
        val normalized = value.trimEnd('/')
        if (normalized.isBlank()) return true
        // 只按**完整路径前缀**判断，不再用 `file.folder == 目录名` 这种宽松兜底。
        //
        // 旧实现末尾那条 `file.folder == File(normalized).name` 是「结果不对」的主因：
        // `folder` 只是父目录的末段名，`DCIM` 与 `备份/DCIM` 会同时命中，
        // 于是选了「相机」却把别处的同名目录也搜出来。深层目录本来就带着完整
        // 绝对路径，前缀判断已经足够，不需要按名字兜底。
        return file.path == normalized || isUnderPath(file.path, normalized)
    }


    /** 路径前缀匹配：`/a/b` 命中 `/a/b` 与 `/a/b/c`，但不会命中 `/a/bc`。 */
internal fun isUnderPath(path: String, dir: String): Boolean {
        val p = path.trimEnd('/')
        val d = dir.trimEnd('/')
        if (d.isBlank()) return true
        if (p == d) return true
        return p.startsWith("$d/")
    }


    /**
     * 搜索结果（组合阶段使用，纯函数、不做 IO）。
     *
     * - 本地：读 [MyFileBoxState.localSearchResults]（由 [runLocalSearch] 实时遍历产出），
     *   这里只做后缀过滤与位置过滤，保证输入框每敲一个字都能立刻重排；
     * - 群晖 / 网络：读索引字段，同样在这里过滤。
     *
     * **只允许填了关键词或后缀其中之一才出结果**：两者都空时返回空表，
     * 否则「打开搜索页什么都没输」会列出全部文件。
     *
     * 注意：这里**不能**再调 `sortFiles` 用默认参数——那个默认值取的是
     * 「当前 Tab 的排序偏好」，搜索页有自己的排序状态，两边混用会出现
     * 「切了排序又跳回去」。排序交给界面按 `sortKey/sortDir` 显式做。
     */
internal fun AppViewModel.searchResults(search: SearchState): List<FileEntry> {
        // 只认**已提交**的关键词，不认输入框里的草稿。
        //
        // 这是「没点搜索也出结果」的根因：结果池已经由上一次搜索填满，
        // 若这里读 `search.query`（逐字变化），用户继续打字时池子会被新词重新过滤，
        // 屏幕上就出现了「还没点搜索、结果却变了」。读 submittedQuery 后，
        // 输入阶段结果表完全不动，直到点搜索按钮才换一批。
        val query = search.submittedQuery.trim()
        val suffixes = suffixTokensOf(search.ext)
        if (query.isEmpty() && suffixes.isEmpty()) return emptyList()
        val pool = when (search.ctx) {
            FileContext.LOCAL -> state.localSearchResults
            // 群晖：结果**只**来自服务端搜索（或老固件的 crawl 兜底）。
            //
            // 旧实现把全部共享文件夹也拼进池子，于是每次搜索都会先列出所有共享——
            // 哪怕关键词完全不匹配，结果列表顶上也是一排共享名。用户看到的
            // 「搜索结果有问题」就是这些不该出现的条目；而且它们会占满位置筛选的
            // 判定、干扰排序。共享本身在「位置」里已经可选，不需要再作为搜索结果出现。
            FileContext.SYNO -> state.searchIndexSyno
            FileContext.NET -> {
                val scoped = when {
                    // 网络端不提供「所有位置」：即使状态里残留 all（旧记录 / 导入配置），
                    // 也只搜第一个连接，绝不同时遍历多台设备。
                    search.folder == "all" -> state.connections.take(1)
                    search.folder.startsWith("net:") -> state.connections.filter {
                        it.id == search.folder.removePrefix("net:").substringBefore('|')
                    }
                    else -> state.connections.filter { it.id == search.folder }
                }
                scoped.map { conn ->
                    FileEntry(
                        id = "search-net:${conn.id}",
                        name = conn.name,
                        kind = FileKind.FOLDER,
                        folder = conn.name,
                        path = conn.id
                    )
                } + scoped.flatMap { state.searchIndexNet[it.id].orEmpty() }
            }
        }
        // 本地结果已经在遍历时按「名称 + 后缀 + 位置」筛过一轮（那是为了能在
        // 命中上限时提前停止）；这里再筛一遍是幂等的，但**位置**必须重筛：
        // 用户改了位置不会重新遍历（遍历一次要几秒），只应在这里收窄。
        //
        // 群晖一侧不再逐条 `distinctBy { searchKeyOf(it) }`：
        // 服务端回来的条目在解析阶段就已经按路径去过重（parseSearchBatch 的 seen 集合），
        // 结果池本身是干净的。`.distinctBy` 每条都要拼一个 "path|name" 字符串，
        // 结果上千条、搜索期间每 100ms 又重算一次，这一项会白白吃掉可观的时间。
        val needDedup = search.ctx != FileContext.SYNO
        return pool.asSequence()
            .filter { file ->
                (query.isEmpty() || file.name.contains(query, true)) &&
                    matchesFolder(file, search.folder, search.ctx) &&
                    (suffixes.isEmpty() || suffixTokensOfFile(file.name).any { it in suffixes })
            }
            .let { if (needDedup) it.distinctBy { searchKeyOf(it) } else it }
            .toList()
    }


    /** 后缀输入 → 小写 token 集合（`jpg, .png` / `jpg png` / `;` 分隔都等价）。 */
internal fun suffixTokensOf(ext: String): Set<String> =
        ext.split(',', '，', ' ', ';', '；')
            .map { it.trim().trimStart('.').lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()


    /** 单个文件名的后缀 token（无后缀返回空集合）。 */
private fun suffixTokensOfFile(name: String): Set<String> {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return emptySet()
        return setOf(name.substring(dot + 1).lowercase())
    }


internal fun AppViewModel.openSearchResult(file: FileEntry) {
        val ctx = state.search?.ctx ?: contextOf(state.tab)
        val netId = state.browser?.netId ?: state.connections.firstOrNull { conn ->
            val root = network.rootPath(conn)
            file.path.startsWith(root) || (conn.host.isNotBlank() && file.path.contains(conn.host))
        }?.id
        if (file.isFolder) {
            // **进文件夹时不清搜索态：它是返回链上的一站，必须留着。**
            //
            // 早先这里先 `state = state.copy(search = null)` 再打开目录，于是
            // 用户从搜索结果点进一个文件夹、再按返回时，搜索页连同关键词和筛选条件
            // （位置 / 后缀）一起没了——只能从头再搜一次。用户原话：
            // 「点击进入结果，会清除筛选，导致返回时丢失筛选结果」。
            //
            // 现在搜索态原样保留。`pageKeyOf` 里 `search != null` 排在
            // `browser != null` 之前，但这个前缀只决定**当前显示哪一页**；
            // 进入文件夹后 browser 成为栈顶、`pageKeyOf` 会走到 browser 分支，
            // 页面正常切到目录页；返回时 browser 栈退空，search 还在，
            // 页面自动回到搜索页且筛选条件完好——不需要额外的「返回目标」字段。
            //
            // openFolder 需要一个 browser 作为来源上下文。这里先放一个临时来源页，
            // 并打上 [BrowserState.fromSearchResult]：`pushBrowser` 见到它会跳过，
            // 不把它压进返回栈。**这一步是关键**——早先只把 browserStack 换回栈顶，
            // 临时页仍然被压进去了，返回时就退到它（真机表现为退到某个上级目录，
            // 而搜索页和筛选条件都不见了）。
            state = state.copy(
                browser = BrowserState(
                    title = file.name,
                    path = file.name,
                    ctx = ctx,
                    items = emptyList(),
                    grid = state.prefs.tabViews[ctx.name.lowercase()] == "grid",
                    netId = netId,
                    location = file.path,
                    fromSearchResult = true
                ),
                browserStack = emptyList()
            )
            openFolder(file)
            // **清掉临时标记、标记「正在钻这个目录」。**
            // fromSearchResult 只是为了让 openFolder 别把临时页压栈；
            // 之后 browser 是真正的目标目录页，进它的子目录必须正常入栈。
            // searchDrillPath 告诉 pageKeyOf「现在该显示浏览页了」——
            // 返回栈是空的，靠栈判不出这一点（见 SearchState.searchDrillPath）。
            state = state.copy(
                browser = state.browser?.copy(fromSearchResult = false),
                search = state.search?.copy(searchDrillPath = state.browser?.location.orEmpty()),
                // 钻进结果目录是一次「进入」：把「底栏首页 → 搜索页 → 目标目录」整条
                // 页面链交给转场宿主重建页面栈。少了这一步，目标目录若在本轮里访问过
                // （例如从目录搜东西再点「在文件夹中显示」回到同一目录），会被判成
                // 返回、从左边滑进来；返回时搜索页的 key 又不在栈里，被误判成前进。
                pendingPageChain = buildList {
                    add("home/${tabKeyOfCtx(ctx).name}")
                    add("search/${ctx.name}")
                    state.browser?.let { add(browserKeyOf(it)) }
                }
            )
        } else {
            // 打开文件不切页面（requestOpen 只是发起「用某应用打开」），
            // 所以这里也不该关掉搜索页——用户关掉文件回来看见的应该还是原来的结果列表。
            requestOpen(file)
        }
    }


/**
 * 「在文件夹中显示」：进入这个文件所在的目录，并把它选中 / 高亮。
 *
 * 搜索结果里文件夹能直接点进去，文件却只能打开——用户想「看看这个文件在哪个目录、
 * 同目录还有什么」时无处可去（用户原话：「搜到文件时不能进入文件所在文件夹」）。
 *
 * 实现与 [openSearchResult] 进目录走同一套机制（临时来源页 + searchDrillPath），
 * 区别只在目标目录是**父目录**而不是条目自身：
 * - 保留搜索态，返回时回到搜索结果、关键词与筛选都还在；
 * - 目录页用父目录的路径打开，条目标题取末段。
 */
internal fun AppViewModel.openSearchResultFolder(file: FileEntry) {
    val ctx = state.search?.ctx ?: contextOf(state.tab)
    // 文件所在目录：优先用 path 的父目录；path 为空时退回 folder 字段。
    val parentPath = file.path.substringBeforeLast('/', "")
        .ifBlank { file.folder }
    if (parentPath.isBlank()) {
        state = state.copy(message = "找不到这个文件所在的文件夹")
        return
    }
    val netId = state.browser?.netId ?: state.connections.firstOrNull { conn ->
        val root = network.rootPath(conn)
        parentPath.startsWith(root) || (conn.host.isNotBlank() && parentPath.contains(conn.host))
    }?.id
    val parentName = parentPath.substringAfterLast('/').ifBlank { parentPath }
    state = state.copy(
        browser = BrowserState(
            title = parentName,
            path = parentName,
            ctx = ctx,
            items = emptyList(),
            grid = state.prefs.tabViews[ctx.name.lowercase()] == "grid",
            netId = netId,
            location = parentPath,
            fromSearchResult = true
        ),
        browserStack = emptyList()
    )
    // 用一个只带 location 的条目交给 openFolder：它按 location 列出目录内容。
    openFolder(
        file.copy(
            name = parentName,
            path = parentPath,
            kind = FileKind.FOLDER,
            folder = parentPath.substringBeforeLast('/')
                .substringAfterLast('/')
        )
    )
    state = state.copy(
        browser = state.browser?.copy(fromSearchResult = false),
        search = state.search?.copy(searchDrillPath = state.browser?.location.orEmpty()),
        // 同 openSearchResult：建立「首页 → 搜索 → 目标目录」页面链，方向才稳定。
        pendingPageChain = buildList {
            add("home/${tabKeyOfCtx(ctx).name}")
            add("search/${ctx.name}")
            state.browser?.let { add(browserKeyOf(it)) }
        }
    )
}

/** FileContext 对应的底栏页 key 名（用于页面链）。 */
private fun tabKeyOfCtx(ctx: FileContext): TabKey = when (ctx) {
    FileContext.LOCAL -> TabKey.LOCAL
    FileContext.SYNO -> TabKey.SYNO
    FileContext.NET -> TabKey.NET
}


/**
 * 搜索结果的「更多」菜单项。
 *
 * 文件夹没有额外操作（点它本身就是进目录）；文件需要「在文件夹中显示」，
 * 让用户能进到它所在的目录。返回 null 表示这一行不挂「更多」入口。
 */
internal fun searchResultMenuAction(file: FileEntry): String? = if (file.isFolder) null else "在文件夹中显示"
