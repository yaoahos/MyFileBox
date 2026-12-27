package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.MODULE_LABEL_LOCAL
import com.yaoahos.myfilebox.core.MODULE_LABEL_NET
import com.yaoahos.myfilebox.core.MODULE_LABEL_SYNO
import com.yaoahos.myfilebox.core.STORAGE_ROOT_LABEL
import com.yaoahos.myfilebox.core.ancestorLevels
import com.yaoahos.myfilebox.core.compareNatural
import com.yaoahos.myfilebox.core.displayLeaf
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
     * 全盘扫描并写回本地列表。
     *
     * @param pullToken 由下拉刷新传进来（[beginPull] 的令牌）：扫描结束、或发现已经在扫时，
     *   只收掉这一轮自己的转圈。不传的触发（删除、还原、权限变更、回前台）完全不碰转圈，
     *   结果从页面上的进度提示看。
     */
internal fun AppViewModel.refreshLocal(pullToken: Int? = null) {
        // 操作完成、切回前台、权限变更都会触发；全盘遍历不轻，并发跑没有意义。
        // 但绝不能静默丢弃：旧实现的 early return 会把「压缩/删除后的那次刷新」吞掉，
        // 界面因此一直显示旧数据，用户只能手动刷新。
        if (localScanInFlight) {
            if (pullToken != null) {
                // 已经在扫：这轮下拉直接收圈，扫描完成时列表自然会更新，不用再排一遍。
                // 只收自己这一轮——旧实现在这里把全局 refreshing 置 false，
                // 会把别处正在转的圈一起收掉。
                endPull(pullToken, "已刷新")
            } else {
                localScanPending = true
            }
            return
        }
        localScanInFlight = true
        viewModelScope.launch {
            try {
                // 本轮扫描的代次基准：扫描期间若发生本地增删（删除 / 还原 / 新建），
                // 拿回来的就是删除前的旧快照，写回会把已删条目又塞回列表，必须作废重扫。
                val scanSeq = localMutationSeq
                // 先把根目录一层铺上，深扫描完成后再整体替换：
                // 否则文件多的设备上首页会空白几秒，看起来像「必须手动刷新」。
                if (state.localFiles.isEmpty() && state.localFolders.isEmpty()) {
                    val quick = withContext(Dispatchers.IO) { local.quickSnapshot(showHidden = state.prefs.showHiddenFiles) }
                    if (state.localFiles.isEmpty() && state.localFolders.isEmpty() &&
                        localMutationSeq == scanSeq
                    ) {
                        state = state.copy(
                            localFiles = quick.files,
                            localFolders = quick.folders,
                            localUsedGb = quick.usedGb,
                            localFreeGb = quick.freeGb,
                            localTotalGb = quick.totalGb,
                            localAccess = quick.hasAccess,
                            localRoot = quick.rootPath
                        )
                    }
                }
                val snapshot = withContext(Dispatchers.IO) { local.snapshot(showHidden = state.prefs.showHiddenFiles) }
                // 扫描期间发生过本地增删：这份快照已过期，整份丢弃并排队重扫一次
                // （finally 会看到 localScanPending 后补跑 refreshLocal）。
                if (localMutationSeq != scanSeq) {
                    localScanPending = true
                    return@launch
                }
                // 「最近」要在全盘结果上做时间窗、噪音名、缓存目录、备份副本判定
                // （每项多次 lowercase + split + 正则）再排序。以前这段跑在主线程，
                // 冷启动首帧会被它拖出上百毫秒——和扫描本身一样重，必须在 IO 里做完。
                val recentFastNow = recentFast
                val hideBackups = state.hideRecentBackups
                val hideCache = state.hideRecentCache
                val recent = withContext(Dispatchers.IO) {
                    RecentPolicy.merge(
                        fast = recentFastNow,
                        slow = snapshot.files,
                        now = System.currentTimeMillis(),
                        hideBackups = hideBackups,
                        hideCache = hideCache
                    )
                }
                // 首次启动时「所有文件访问权限」还没授予，downloadsDir() 会回退到
                // 应用私有目录（/Android/data/<pkg>/files/Download）并把它持久化。
                // 用户之后授予权限，下载仍会写进私有目录——文件管理器里根本看不到。
                // 一旦拿到真实存储权限，就把这类失效/私有的默认目录纠正回公共下载目录。
                val saved = state.prefs.downloadFolder
                val privateRoot = runCatching { getApplication<Application>().getExternalFilesDir(null)?.absolutePath }.getOrNull()
                val savedIsPrivate = saved.isNotBlank() && privateRoot != null && saved.startsWith(privateRoot)
                val needFix = saved.isBlank() ||
                    (snapshot.hasAccess && (savedIsPrivate || !File(saved).exists()))
                val download = if (needFix) local.downloadsDir().absolutePath else saved
                state = state.copy(
                    localFiles = snapshot.files,
                    photos = snapshot.photos,
                    localFolders = snapshot.folders,
                    categoryCounts = snapshot.counts,
                    recentFiles = recent,
                    localUsedGb = snapshot.usedGb,
                    localFreeGb = snapshot.freeGb,
                    localTotalGb = snapshot.totalGb,
                    localAccess = snapshot.hasAccess,
                    localRoot = snapshot.rootPath,
                    prefs = if (needFix) state.prefs.copy(downloadFolder = download) else state.prefs
                )
                if (needFix) persist()
                saveCounts(snapshot.counts)
                lastScanAt = System.currentTimeMillis()
                // 每次本地扫描后复核「云备份回填」待观察清单：几小时后（甚至重启后）
                // 才被系统相册补回原路径的文件，在这一轮里补打标记。
                // 已在 IO 上（外层就是 withContext(Dispatchers.IO) 的后续逻辑），
                // 内部只做 File 元数据查询与图片头读取。
                val restored: List<String> = runCatching {
                    CloudRestoreWatch.checkPending(getApplication()).map { it.first }
                }.getOrDefault(emptyList())
                if (restored.isNotEmpty()) {
                    // 优化过的小图/视频也会命中，给用户一句明确提示，
                    // 否则只有列表里一个感叹号，用户仍以为「没识别出来」。
                    state = state.copy(
                        message = "检测到 ${restored.size} 个文件被系统相册恢复，已加感叹号标记"
                    )
                }

                // 分类页的列表是从旧快照复制出来的，刷新后要按分类重算，
                // 否则停在「图片」页时新下载的图片不会出现。
                val browser = state.browser
                val category = browser?.localCategory
                // 收藏页不是真实目录：它的 location 为空，若落到下面的本地目录分支会被
                // 当成「读存储根」，`local.list(root)` 把根目录所有文件夹替换进收藏列表——
                // 用户看到的就是「收藏一个文件夹后，过一会全盘扫描结束，所有文件夹都像
                // 被收藏了」。必须与 reloadBrowserItems / refreshBrowser 同一口径，按收藏集重算。
                if (browser != null && browser.favorites && browser.ctx == FileContext.LOCAL) {
                    val fresh = sortFiles(
                        favoriteFiles(FileContext.LOCAL), tabKey = "local",
                        levelKey = virtualLevelKeyOf("local", "favorites")
                    )
                    val current = state.browser
                    if (current != null && current.favorites && current.ctx == FileContext.LOCAL) {
                        state = state.copy(browser = current.copy(items = fresh))
                    }
                } else if (browser != null && category != null) {
                    val fresh = filesForLocalCategory(category, snapshot)
                    if (fresh != null) {
                        val ordered = if (category == "最近") fresh else sortFiles(
                            fresh, tabKey = "local",
                            levelKey = virtualLevelKeyOf("local", "category:$category")
                        )
                        state = state.copy(browser = browser.copy(items = ordered))
                    }
                } else if (browser != null && browser.ctx == FileContext.LOCAL) {
                    // 真实目录也要按磁盘重列：回收站还原、别的应用写入之后，
                    // 只更新内存缓存不会让「正停在这个目录」的列表发生变化，
                    // 表现就是「恢复了但原位置没刷新」。
                    val location = browser.location.ifBlank { snapshot.rootPath }
                    val fresh = withContext(Dispatchers.IO) {
                        runCatching { local.list(location, state.prefs.showHiddenFiles) }.getOrDefault(emptyList())
                    }
                    val current = state.browser
                    if (current != null && current.ctx == FileContext.LOCAL &&
                        current.location == browser.location
                    ) {
                        state = state.copy(
                            browser = current.copy(
                                items = sortFiles(
                                    fresh, tabKey = "local",
                                    levelKey = levelKeyOf(FileContext.LOCAL, current.location)
                                )
                            )
                        )
                    }
                }
            } finally {
                localScanInFlight = false
                // 下拉触发的那次扫描结束时收圈：转圈跟真实扫描同步，不额外等固定时长。
                if (pullToken != null) endPull(pullToken, "已刷新")
                // 忙时排队的刷新请求在这里补跑，保证最后一次操作一定被校准。
                if (localScanPending) {
                    localScanPending = false
                    refreshLocal()
                }
            }
        }
    }


    /**
     * 本地首页展示所需的派生数据：根目录直属文件、按偏好排序并筛选后的文件夹与文件、
     * 全盘按类型分组、本地收藏。
     *
     * 结果缓存在 ViewModel（见 [HomeDerivedCache]），扫描结果与排序 / 筛选偏好没变时
     * 切多少次底栏都是零计算；只有真正扫描完或改了排序 / 筛选才重算一次。
     */
internal fun AppViewModel.homeDerived(): HomeDerived {
        val s = state
        val rootPath = s.localRoot.trimEnd('/')
        return homeDerivedCache.getOrCompute(
            files = s.localFiles,
            folders = s.localFolders,
            // 深层收藏的反查结果也参与缓存键：解析完成后收藏计数要跟着变。
            favorites = s.localFavorites,
            prefs = s.prefs,
            rootPath = rootPath,
            nameFilter = s.homeNameFilter,
            extensionFilter = s.homeExtensionFilter
        ) {
            // 根目录直属文件：只比一次父路径，比按名称匹配便宜得多。
            val rootFiles = s.localFiles.filter {
                it.path.trimEnd('/').substringBeforeLast('/') == rootPath
            }
            HomeDerived(
                rootFiles = rootFiles,
                folders = sortedFolders(s.localFolders).filter {
                    itemMatchesFilter(it.name, true, s.homeNameFilter, s.homeExtensionFilter)
                },
                rootItems = sortFiles(
                    rootFiles, tabKey = "local",
                    levelKey = virtualLevelKeyOf("local", "home")
                ).filter {
                    itemMatchesFilter(it.name, it.kind == FileKind.FOLDER, s.homeNameFilter, s.homeExtensionFilter)
                },
                byKind = s.localFiles.groupBy { it.kind },
                favorites = favoriteFiles(FileContext.LOCAL)
            )
        }
    }


    /**
     * 「最近」的媒体库查询：索引命中，与文件总量无关。
     * 查不到（未授权 / ROM 未索引）时保留已有列表，不清空。
     */
internal fun AppViewModel.refreshRecent() {
        viewModelScope.launch {
            val since = System.currentTimeMillis() - RecentPolicy.WINDOW_MS
            val fast = withContext(Dispatchers.IO) {
                runCatching { local.recentFromMediaStore(since, showHidden = state.prefs.showHiddenFiles) }.getOrDefault(emptyList())
            }
            if (fast.isEmpty() && recentFast.isEmpty()) return@launch
            recentFast = fast
            // 与 refreshLocal 同理：合并规则要遍历全盘结果，必须离开主线程。
            val files = state.localFiles
            val hideBackups = state.hideRecentBackups
            val hideCache = state.hideRecentCache
            val merged = withContext(Dispatchers.IO) {
                RecentPolicy.merge(fast, files, System.currentTimeMillis(), hideBackups, hideCache)
            }
            state = state.copy(recentFiles = merged)
        }
    }


    /** 设置项：「最近」里隐藏备份副本。 */
internal fun AppViewModel.setHideRecentBackups(on: Boolean) {
        if (state.hideRecentBackups == on) return
        state = state.copy(hideRecentBackups = on)
        prefsStore.edit().putBoolean("recent_hide_backups", on).apply()
        recomputeRecentAsync()
    }


    /** 设置项：「最近」里隐藏应用缓存目录。 */
internal fun AppViewModel.setHideRecentCache(on: Boolean) {
        if (state.hideRecentCache == on) return
        state = state.copy(hideRecentCache = on)
        prefsStore.edit().putBoolean("recent_hide_cache", on).apply()
        recomputeRecentAsync()
    }


    /**
     * 设置项：显示隐藏文件 / 文件夹（`.` 开头的项）。
     *
     * 必须**重扫**而不是就地过滤：隐藏项要么在遍历层就被跳过、要么压根没 stat 过，
     * 只在前端补一层过滤改不了「列表里根本没有」这件事。这里清掉现有快照再扫一次，
     * 让首页分类、文件夹卡、最近、搜索结果都换到新口径上。
     *
     * 顺带清空搜索结果：结果里是否含隐藏项取决于开关，留着旧结果会自相矛盾。
     */
internal fun AppViewModel.setShowHiddenFiles(on: Boolean) {
        if (state.prefs.showHiddenFiles == on) return
        state = state.copy(
            prefs = state.prefs.copy(showHiddenFiles = on),
            localFiles = emptyList(),
            localFolders = emptyList(),
            recentFiles = emptyList(),
            categoryCounts = emptyMap(),
            // 搜索结果与隐藏开关同源，一起失效。
            localSearchResults = emptyList(),
            localSearchCoverage = null
            // 不弹「已显示/已隐藏隐藏文件」的顶部提示：
            // 开关本体就在眼前、状态一眼可见，提示纯属噪声；其它设置项（隐藏备份副本、
            // 隐藏应用缓存）也都不弹提示，这里必须一致。
        )
        persist()
        // 重新预热「最近」的 MediaStore 快路径：它自己也按隐藏段过滤，必须跟着开关变。
        recentFast = emptyList()
        viewModelScope.launch {
            val since = System.currentTimeMillis() - RecentPolicy.WINDOW_MS
            recentFast = withContext(Dispatchers.IO) {
                local.recentFromMediaStore(since, showHidden = on)
            }
        }
        // 深扫走 refreshLocal（它会先铺一层快速快照，避免首页空白几秒）。
        refreshLocal()
        if (state.search?.ctx == FileContext.LOCAL) runLocalSearch()
    }


    /** 按当前两个开关重算「最近」；合并规则遍历全盘，一律在 IO 线程完成。 */
internal fun AppViewModel.recomputeRecentAsync() {
        viewModelScope.launch {
            val files = state.localFiles
            val hideBackups = state.hideRecentBackups
            val hideCache = state.hideRecentCache
            val showHidden = state.prefs.showHiddenFiles
            val fast = recentFast
            val merged = withContext(Dispatchers.IO) {
                RecentPolicy.merge(
                    fast, files, System.currentTimeMillis(),
                    hideBackups, hideCache, showHidden
                )
            }
            state = state.copy(recentFiles = merged)
        }
    }


    /** 按分类名从最新快照重算列表；「收藏」有独立来源，不走这里。 */
internal fun AppViewModel.filesForLocalCategory(category: String, snapshot: com.yaoahos.myfilebox.android.data.LocalSnapshot): List<FileEntry>? =
        when (category) {
            // 「最近」以合并结果为准；合并结果还没出来（冷启动第一帧）时按同一套规则现算。
            "最近" -> state.recentFiles.ifEmpty {
                RecentPolicy.filter(
                    snapshot.files, System.currentTimeMillis(),
                    state.hideRecentBackups, state.hideRecentCache
                )
            }
            else -> FileKind.entries
                .firstOrNull { fileKindLabel(it) == category }
                ?.let { kind -> snapshot.files.filter { it.kind == kind } }
        }


internal fun AppViewModel.openLocalCategory(title: String, items: List<FileEntry>, groupByDate: Boolean = false) {
        // 「最近」是时间流：一律按修改时间倒序，不受其它分类的排序偏好影响。
        // 之前按 sortFiles() 走，列表头会显示「名称 · 升序」，日期分组里的顺序也就乱了。
        val sorted = if (title == "最近") items.sortedByDescending { it.modified } else sortFiles(
            items, tabKey = "local",
            levelKey = virtualLevelKeyOf("local", "category:$title")
        )
        state = state.copy(
            browser = BrowserState(
                title, "$MODULE_LABEL_LOCAL / $title", FileContext.LOCAL, sorted,
                groupByDate = groupByDate, localCategory = title
            ),
            browserStack = emptyList(),
            selected = emptySet(), selectionActive = false,
            // 分类页绕过 pushBrowser，筛选词要在这里手工清：否则从目录带着「jpg」进「图片」
            // 分类，会看到一屏空（分类页的 items 已经是筛过一遍的结果，再筛一次多半为空）。
            // 分类页绕过 pushBrowser，必须显式标为「进入」，否则动画方向沿用上一次返回。
            navDir = 1
        )
    }


internal fun AppViewModel.openLocalFolder(name: String) {
        val folder = state.localFolders.firstOrNull { it.name == name }
        if (folder == null) {
            state = state.copy(message = "文件夹不存在")
            return
        }
        openLocalFolderPath(folder.path, folder.name)
    }


internal fun AppViewModel.openStorage(path: String, title: String) {
        if (path.isBlank()) {
            state = state.copy(message = "存储位置不可用")
            return
        }
        state = state.copy(tab = TabKey.LOCAL)
        openLocalFolderPath(path, title)
    }


/**
 * 本地路径的「所在位置」名：存储根目录统一叫「内部存储」，其余取上一层目录名。
 *
 * 根目录是 /storage/emulated/0，末段是「0」——直接取末段会让根下的文件在详情里
 * 显示成「所在位置 0」。名字统一走 [STORAGE_ROOT_LABEL]，不要再写字面量。
 */
internal fun AppViewModel.localFolderLabel(path: String): String {
        val parent = path.substringBeforeLast('/', "")
        if (parent.isBlank()) return ""
        return if (parent.trimEnd('/') == state.localRoot.trimEnd('/')) STORAGE_ROOT_LABEL
        else parent.substringAfterLast('/')
    }


internal fun AppViewModel.openLocalFolderPath(path: String, title: String) {
        // 存储根目录（/storage/emulated/0）的末段是「0」，直接拿来当标题会显示成
        // 「内部存储 / 0」。根目录就按用户能读懂的叫法显示，路径层级也一并归一。
        val rootPath = state.localRoot.trimEnd('/').ifBlank {
            Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        }
        val atRoot = path.trimEnd('/') == rootPath
        val pageTitle = if (atRoot) STORAGE_ROOT_LABEL else title
        // 从收藏点进目录：返回栈按真实路径补上层页，面包屑才会显示「DCIM › Camera」，
        // 而不是把目录挂在「收藏」下面。path 也换成真实层级——页面 key 由它构成，
        // 同名收藏（两个「Temp」）靠它区分，否则会被当成同一个页面。
        val origin = state.browser
        val fromVirtual = origin != null && origin.isVirtualPage()
        val next = BrowserState(
            title = pageTitle,
            // 面包屑第一层是模块名，这里同步用它，避免 path 与面包屑两套叫法。
            path = if (fromVirtual) {
                jumpCrumbText(FileContext.LOCAL, null, path, pageTitle)
            } else {
                "$MODULE_LABEL_LOCAL / $pageTitle"
            },
            ctx = FileContext.LOCAL,
            items = emptyList(),
            location = path
        )
        // fromVirtual 为 true 时 origin 必然非空（见上面的定义），不必再判一次；
        // 用 let 拿非空引用，既去掉恒真判断也不引入 !!。
        pushBrowser(next, if (fromVirtual) origin?.let { stackForJumpFromVirtual(it, next) } else null)
        state = state.copy(loading = true)
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { local.list(path, state.prefs.showHiddenFiles) }
            if (state.browser?.location == path) {
                state = state.copy(
                    loading = false,
                    // 本地目录显式传 "local"：不要靠 currentSortTab() 推断。
                    browser = state.browser?.copy(items = sortFiles(items, tabKey = "local"))
                )
            }
        }
    }
    /** 启动时把每个网络位置探一次，卡片直接显示在离线状态，不用一个个手动测。 */
internal fun AppViewModel.warmConnections() {
        val list = state.connections
        if (list.isEmpty()) return
        viewModelScope.launch {
            // 并发探测：连接数多时串行会等满一个个超时，非常慢。
            val results = withContext(Dispatchers.IO) {
                kotlinx.coroutines.coroutineScope {
                    list.map { connection ->
                        async {
                            val started = System.currentTimeMillis()
                            val ok = runCatching { network.test(connection) }.getOrDefault(false)
                            Triple(connection.id, ok, if (ok) (System.currentTimeMillis() - started).toInt() else 0)
                        }
                    }.awaitAll()
                }
            }
            val byId = results.associateBy { it.first }
            state = state.copy(
                connections = state.connections.map { connection ->
                    val hit = byId[connection.id] ?: return@map connection
                    if (hit.second) connection.copy(online = true, latency = hit.third)
                    else if (connection.online) connection  // 探测失败不降级已在线连接
                    else connection.copy(online = false, latency = 0)
                }
            )
            persist()
        }
    }


    /** 刷新群晖共享文件夹 / 卷；首页进入时若为空也会调用，避免冷启动要手动刷新。 */
    /**
     * 拉取群晖共享列表。
     *
     * [skipRecovery] 只在「自动恢复成功后重刷」时传 true，避免「刷新失败 → 触发恢复 →
     * 恢复成功又刷新失败」这种自我递归。
     */
internal fun AppViewModel.refreshSyno(skipRecovery: Boolean = false, retried: Boolean = false) {
        val session = state.session ?: return
        if (session.sid.isBlank()) return
        // 共享列表即将被替换，旧搜索索引不再可靠 —— 但**不要直接扔掉**。
        // 索引已落盘（SearchIndexCache），扔掉之后要等用户再进一次搜索页才重建，
        // 期间搜索是空的。这里改为：清内存，下次进搜索页时由快照立刻顶上并后台重建，
        // 用户几乎感知不到。代价只是「可能多一次后台遍历」，换来「刷新不影响搜索」。
        if (state.searchIndexSyno.isNotEmpty()) state = state.copy(searchIndexSyno = emptyList())
        viewModelScope.launch {
            state = state.copy(loading = true)
            // 三个请求并发（清单 10）：串行时每个都要等上一个往返，整体接近 3 倍时延。
            // 旧实现把异常整个吞成空列表，于是「切网后连不上」在界面上表现为
            // 「群晖上暂无共享文件夹」——既没有错误提示，也不会触发任何重连。
            val sharesDeferred = async { runCatching { dsm.shares(session) } }
            val volumesDeferred = async { runCatching { dsm.volumes(session) } }
            val favoriteDeferred = async { runCatching { dsm.supportsFavorite(session) } }
            val sharesResult = sharesDeferred.await()
            val volumes = volumesDeferred.await().getOrDefault(emptyList())
            val favoriteSupported = favoriteDeferred.await().getOrDefault(false)
            val shares = sharesResult.getOrDefault(emptyList())
            val failure = sharesResult.exceptionOrNull()
            if (failure != null && shares.isEmpty()) {
                state = state.copy(loading = false)
                android.util.Log.w(
                    "MFB-DSM",
                    "refreshSyno failed: ${failure.javaClass.simpleName}"
                )
                // 恢复流程可能刚好在我们请求在途时换了 SID（DSM 同一 session 名重新登录后，
                // 旧 SID 立即失效 → 119）。这不是故障，用新会话再拉一次即可。
                val latest = state.session
                if (!retried && latest != null && latest.sid.isNotBlank() && latest.sid != session.sid) {
                    android.util.Log.w("MFB-DSM", "refreshSyno retry with renewed sid")
                    refreshSyno(skipRecovery = true, retried = true)
                    return@launch
                }
                if (!skipRecovery) {
                    // 网络/通道问题的典型信号：连不上、超时、socket 被重置。
                    // 会话类错误码在 dsm 内部已各自处理，这里统一交给自愈流程。
                    requestSynoRecovery("刷新群晖失败：${failure.javaClass.simpleName}")
                }
                // 读取失败统一说「连接超时」，不去解释是不是切网造成的；
                // 页面上同时挂着可点的「重试」，用户不用理解原因也能继续。
                val switched = recentNetworkChange()
                state = state.copy(
                    message = if (switched) "网络已变化，请刷新后重试" else "群晖连接失败：${friendlyNetError(failure)}",
                    connectHint = switched || state.connectHint
                )
                return@launch
            }
            state = state.copy(
                shares = shares,
                volumes = if (volumes.isNotEmpty()) volumes else state.volumes,
                synoFavoriteSupported = favoriteSupported,
                loading = false,
                // 列表回来了说明通道已经可用，切网提示不再需要。
                connectHint = false,
                // 不再用「未读取到」这种像连接失败的措辞（清单 2 精神）。
                // 保留已有提示：还原/上传等操作的成功提示常常和这次刷新同时到，
                // 以前这里一律写 null，会把「已还原…」瞬间抹掉，看起来像没提示（3.9.17）。
                message = if (shares.isEmpty()) "群晖上暂无共享文件夹" else state.message
            )
            // 与下拉刷新共用同一份快照：登录后这一次拿到的结果，就是下次冷启动的首帧。
            saveSynoSnapshot(
                shares,
                if (volumes.isNotEmpty()) volumes else state.volumes
            )
        }
    }


internal fun AppViewModel.openShare(share: ShareFolder) {
        viewModelScope.launch {
            // 没网/飞行模式时别去撞通道与 12 秒超时：结论在点下去那一刻就确定了，
            // 再让用户对着首页等十几秒，最后收到的还是同一句「连接不上」。
            val offline = offlineNotice()
            if (offline != null) {
                state = state.copy(loading = false, connectHint = false, message = offline)
                return@launch
            }
            state = state.copy(loading = true, connectHint = false)
            // 切网后进共享文件夹要重新解析通道再登录，实测 7~8 秒；这段时间首页
            // 不会有任何变化，用户只能反复点。1 秒还没结果就把「正在连接」摆出来。
            armNetTimeoutHint(share.path)
            detectNetworkSwitchNow()
            // 切网后先修通道，别拿失效的端点去撞 12 秒连接超时。
            if (!repairChannelIfNeeded()) {
                state = state.copy(
                    loading = false,
                    message = synoUnreachableMessage(),
                    connectHint = true
                )
                return@launch
            }
            val session = state.session
            if (session == null || session.sid.isBlank()) {
                state = state.copy(loading = false, message = "群晖登录状态已失效，请重新登录")
                return@launch
            }
            val path = share.path.ifBlank { "/${share.key}" }
            val result = runCatching { synoListSafe(session, path, quick = recentNetworkChange()) }
            val failure = result.exceptionOrNull()
            if (failure is kotlinx.coroutines.CancellationException) return@launch
            if (failure != null) {
                // 切网后点共享文件夹同样会卡在旧 socket 上：说清原因并触发自愈。
                val switched = recentNetworkChange()
                state = state.copy(
                    loading = false,
                    message = switchFailureMessage(switched, failure.message ?: "读取共享文件夹失败"),
                    connectHint = switched || state.connectHint
                )
                if (switched) requestSynoRecovery("读取共享失败（网络已切换）")
                return@launch
            }
            val items = result.getOrDefault(emptyList())
            state = state.copy(loading = false, connectHint = false)
            pushBrowser(
                BrowserState(
                    title = share.title,
                    path = "$MODULE_LABEL_SYNO / ${share.title}",
                    ctx = FileContext.SYNO,
                    // 此刻 state.browser 还是首页，currentSortTab() 会算成 local。
                    // 显式指定 syno，根目录才用群晖自己的排序偏好（见 sortFiles 的 tabKey 注释）。
                    items = sortFiles(
                        items, tabKey = "syno",
                        levelKey = levelKeyOf(FileContext.SYNO, path, server = state.session?.server.orEmpty())
                    ),
                    location = path
                )
            )
        }
    }


internal fun AppViewModel.openConnection(connection: NetworkConnection) {
        viewModelScope.launch {
            // 没网时不要先进「正在连接…」再等 4 秒——卡片上那行转圈会给用户
            // 「它正在努力」的错觉，而真正需要他做的是去打开 WiFi。
            val offline = offlineNotice()
            if (offline != null) {
                state = state.copy(connectHint = false, message = offline)
                return@launch
            }
            // 卡片上的「● 在线 · N ms」是上一次探测的结论，进目录不改写它：列目录只是
            // 读一次，通常几十毫秒，把状态翻成「正在连接…」既一闪而过，又让人以为掉线了。
            // message 清空：上一次「保存后测连」的失败提示可能还挂在屏幕上，
            // 用户刚点进来就看到「连接超时」，会以为这次点击已经失败了。
            state = state.copy(loading = true, connectHint = false, message = null)
            // 进入网络位置也按 1 秒给反馈：连不上时不该让用户对着转圈等 socket 超时。
            armNetTimeoutHint(connection.path)
            val started = System.currentTimeMillis()
            val result = runCatching { network.list(connection, connection.path) }
            val failure = result.exceptionOrNull()
            if (failure is kotlinx.coroutines.CancellationException) return@launch
            if (failure != null) {
                onNetFailure(connection, failure)
                return@launch
            }
            val items = result.getOrDefault(emptyList())
            state = state.copy(loading = false, connectHint = false)
            val cost = (System.currentTimeMillis() - started).toInt()
            state = state.copy(
                connections = state.connections.map {
                    if (it.id == connection.id) it.copy(online = true, latency = cost) else it
                }
            )
            pushBrowser(
                BrowserState(
                    title = connection.name,
                    // 不带协议名：协议是连接属性，不是一层目录，放进面包屑只会占位。
                    path = "$MODULE_LABEL_NET / ${connection.name}",
                    ctx = FileContext.NET,
                    // 同群晖根目录：此刻 state.browser 还是首页，显式指定 net 否则用 local 排序。
                    items = sortFiles(
                        items, tabKey = "net",
                        levelKey = levelKeyOf(FileContext.NET, connection.path, netId = connection.id)
                    ),
                    netId = connection.id,
                    location = connection.path
                )
            )
        }
    }


internal fun AppViewModel.testConnection(connection: NetworkConnection) {
        viewModelScope.launch {
            // 手机没网时直接给结论：不发请求、不等 socket 超时。
            // 这里的等待（4 秒）对用户毫无信息量——结论早就定了，只差没说出来。
            val offline = offlineNotice()
            if (offline != null) {
                state = state.copy(
                    loading = false,
                    connections = state.connections.map {
                        if (it.id == connection.id) it.copy(online = false, latency = 0) else it
                    },
                    message = offline
                )
                persist()
                return@launch
            }
            state = state.copy(loading = true)
            val started = System.currentTimeMillis()
            // 测试失败要给出具体原因（解析失败 / 端口拒绝 / 认证失败 / 超时），
            // 只说「连接失败」等于让用户自己猜，等于什么都没说。
            var errorMsg = ""
            val ok = withContext(Dispatchers.IO) {
                runCatching { network.test(connection) }.getOrElse {
                    // 带上 host：同样是超时，「内网地址 + 移动数据」与「公网地址不通」
                    // 要给的下一步完全不同（前者是连回 Wi-Fi，后者才是查服务器）。
                    errorMsg = friendlyNetError(it, "无法连接该服务器", host = connection.host)
                    false
                }
            }
            val cost = (System.currentTimeMillis() - started).toInt()
            state = state.copy(
                loading = false,
                connections = state.connections.map {
                    if (it.id == connection.id) it.copy(online = ok, latency = if (ok) cost else 0) else it
                },
                message = if (ok) "连接可用 · $cost ms"
                else errorMsg.ifBlank { "连接超时" }
            )
            persist()
        }
    }


    /**
     * 用对话框里「正在编辑」的参数测连，不写回配置。
     *
     * 之前只能测试已保存的连接：改完地址点测试，用的还是旧配置，
     * 必须先保存修改才能验证新参数。
     */
internal fun AppViewModel.testConnectionDraft(
        protocol: String,
        host: String,
        port: String,
        path: String,
        username: String,
        password: String,
        secure: Boolean,
        onResult: (Boolean, String) -> Unit
    ) {
        // 用户可能把完整 URL 粘进「服务器地址」（https://dav.xx.com/dav）。
        // 直接拿它当 host 会变成 https://https://…，报错是「Unable to resolve host "https"」，
        // 看起来像服务器挂了，其实只是输入没解析。这里和保存时走同一套拆分逻辑。
        val (parsedHost, parsedPort, parsedPath) = parseServerInput(host)
        val effectivePort = parsedPort.ifBlank { port }.toIntOrNull()
        val effectivePath = parsedPath.ifBlank { path }
        if (parsedHost.isBlank() || effectivePort == null || effectivePort !in 1..65535) {
            onResult(false, "请先填写有效的服务器地址和端口")
            return
        }
        val draft = NetworkConnection(
            id = "draft",
            name = "草稿连接",
            protocol = protocol,
            host = parsedHost.trim(),
            port = effectivePort,
            path = effectivePath.ifBlank { if (protocol == "SMB") "" else "/" },
            online = false,
            latency = 0,
            username = username,
            password = password,
            // URL 里写了 https:// 时按安全连接处理，和保存逻辑保持一致。
            secure = secure || parsedPort == "443" || host.trim().startsWith("https://", true)
        )
        // 没网时不必真的去握手：结论在点「测试」那一刻就确定了，直接回给对话框。
        val offline = offlineNetworkMessage()
        if (offline != null) {
            onResult(false, offline)
            return
        }
        viewModelScope.launch {
            val started = System.currentTimeMillis()
            var errorMsg = ""
            val ok = withContext(Dispatchers.IO) {
                runCatching { network.test(draft) }.getOrElse {
                    // 具体原因（DNS / 端口 / 认证 / 超时）由 friendlyNetError 翻成人话，
                    // 不再回落到「请检查地址 / 端口 / 路径」——那句话用户没法执行。
                    errorMsg = friendlyNetError(it, "无法连接该服务器", host = parsedHost)
                    false
                }
            }
            val cost = (System.currentTimeMillis() - started).toInt()
            onResult(
                ok,
                if (ok) "连接可用 · $cost ms"
                else errorMsg.ifBlank { "连接超时" }
            )
        }
    }


internal fun AppViewModel.openFolder(entry: FileEntry) {
        val browser = state.browser ?: return
        when (browser.ctx) {
            FileContext.LOCAL -> openLocalFolderPath(entry.path, entry.name)
            FileContext.SYNO -> {
                val previous = state.browser
                val previousStack = state.browserStack
                // 进的是真实目录：必须摘掉 favorites 标记。收藏页是「集合快照」，
                // 带着它进子目录会出两处错：删除/刷新走 reloadBrowserItems 的收藏分支，
                // 把列表换回收藏首页内容（看起来像多出同名文件夹、又像退出当前路径）；
                // browserIsVirtual() 也会把子目录当虚拟页，粘贴与新建被禁用。
                //
                // 从收藏进来时返回栈按真实路径补上层页：面包屑要显示文件真正在哪，
                // 不能显示成「收藏 › 目录名」。
                val nextSyno = browser.copy(
                    title = entry.name,
                    // 从收藏进来要按真实层级写 path：面包屑与页面 key 都取自它。
                    path = if (browser.isVirtualPage()) {
                        jumpCrumbText(FileContext.SYNO, browser.netId, entry.path, entry.name)
                    } else {
                        "${browser.path} / ${entry.name}"
                    },
                    items = emptyList(),
                    location = entry.path,
                    favorites = false
                )
                pushBrowser(nextSyno, stackForJumpFromVirtual(browser, nextSyno))
                // 点目录这一刻先查一次网络：系统回调常常迟到，不该让用户先对着空白页等。
                detectNetworkSwitchNow()
                // 端点还指着刚离开的局域网时，接下来必然要先重建通道（命中中继缓存 1~2 秒，
                // 冷启动更久）。判断是同步的，所以能在发请求之前就把原因挂到页面上：
                // 用户看到的是「网络已切换，正在重建连接」，而不是一个不明所以的空白转圈。
                // 只认「真要修」这一种（走中继时不需要修，别虚报一次重建）；
                // 但刚切过网的 20 秒窗口内整段等待都要算进来——这时重建那一步往往只是
                // join 已经在跑的自愈任务（几十毫秒返回），真正让用户干等的是随后那次
                // 短超时（4 秒）的目录请求。从用户视角看，两者都是「切网后正在重建连接」。
                val rebuilding = willRepairChannel() || recentNetworkChange()
                state = state.copy(loading = true, connectHint = false, repairingChannel = rebuilding)
                browserLoadJob?.cancel()
                browserLoadJob = viewModelScope.launch {
                    // 刚切过网时端点可能还指着已经离开的局域网：先修通道再发请求。
                    // 不修就直接 list，这条请求会卡满连接/读超时才失败，用户看到的就是
                    // 「点目录没反应」。修不好也不必再撞超时，直接给可执行的提示。
                    if (!repairChannelIfNeeded()) {
                        state = state.copy(
                            loading = false,
                            repairingChannel = false,
                            browser = if (previous?.items.isNullOrEmpty() && previous?.location == entry.path) null else previous,
                            browserStack = previousStack,
                            message = synoUnreachableMessage(),
                            connectHint = true
                        )
                        return@launch
                    }
                    // 提示不在这里撤：重建只是等待的一部分，随后那次目录请求同样要等
                    // （切网窗口内是 4 秒短超时）。等列表真正落地、或确定失败时一起收。
                    // 自愈可能刚换掉 SID，必须用最新会话（旧 SID 只会再换回一个 119）。
                    val session = state.session
                    if (session == null || session.sid.isBlank()) {
                        state = state.copy(
                            loading = false,
                            repairingChannel = false,
                            browser = if (previous?.items.isNullOrEmpty() && previous?.location == entry.path) null else previous,
                            browserStack = previousStack,
                            message = "群晖登录状态已失效，请重新登录"
                        )
                        return@launch
                    }
                    // 切网窗口内用短超时客户端：宁可 4 秒失败给提示，也不干等读超时。
                    val result = runCatching {
                        synoListSafe(session, entry.path, quick = recentNetworkChange())
                    }
                    val failure = result.exceptionOrNull()
                    // 切网时我们在途取消：取消不是「读取失败」，状态复位与提示交给 notifyNetworkChanged。
                    if (failure is kotlinx.coroutines.CancellationException) return@launch
                    if (failure != null) {
                        // 切网后的失败几乎都是旧 socket 失效：先把原因说清楚，
                        // 同时触发一次自愈，用户点「刷新」就能恢复正常。
                        val switched = recentNetworkChange()
                        state = state.copy(
                            loading = false,
                            repairingChannel = false,
                            browser = if (previous?.items.isNullOrEmpty() && previous?.location == entry.path) null else previous,
                            browserStack = previousStack,
                            message = switchFailureMessage(switched, "读取目录失败：${failure.message ?: "请检查登录状态"}"),
                            connectHint = switched || state.connectHint
                        )
                        if (switched) requestSynoRecovery("读取目录失败（网络已切换）")
                        return@launch
                    }
                    val items = result.getOrDefault(emptyList())
                    lastLoadedLocation = entry.path
                    if (state.browser?.location == entry.path) {
                        state = state.copy(
                            loading = false,
                            repairingChannel = false,
                            // **群晖子目录必须显式传 "syno"**：读取回来的这一刻
                            // browser.ctx 已变成 SYNO，但刷新/竞态下仍可能落回 local。
                            browser = state.browser?.copy(items = sortFiles(items, tabKey = "syno")),
                            connectHint = false
                        )
                    }
                }
            }
            FileContext.NET -> {
                val connection = state.connections.firstOrNull { it.id == browser.netId } ?: return
                val previous = state.browser
                val previousStack = state.browserStack
                // 同群晖：真实目录不能继承收藏页的虚拟标记，返回栈按真实路径补层级。
                val nextNet = browser.copy(
                    title = entry.name,
                    path = if (browser.isVirtualPage()) {
                        jumpCrumbText(FileContext.NET, browser.netId, entry.path, entry.name)
                    } else {
                        "${browser.path} / ${entry.name}"
                    },
                    items = emptyList(),
                    location = entry.path,
                    favorites = false
                )
                pushBrowser(nextNet, stackForJumpFromVirtual(browser, nextNet))
                state = state.copy(loading = true, connectHint = false)
                detectNetworkSwitchNow()
                armNetTimeoutHint(entry.path)
                browserLoadJob?.cancel()
                browserLoadJob = viewModelScope.launch {
                    val result = runCatching { network.list(connection, entry.path) }
                    val failure = result.exceptionOrNull()
                    if (failure is kotlinx.coroutines.CancellationException) return@launch
                    if (failure != null) {
                        state = state.copy(
                            browser = if (previous?.items.isNullOrEmpty() && previous?.location == entry.path) null else previous,
                            browserStack = previousStack
                        )
                        onNetFailure(connection, failure)
                        return@launch
                    }
                    val items = result.getOrDefault(emptyList())
                    markConnectionOnline(connection.id)
                    if (state.browser?.location == entry.path) {
                        state = state.copy(
                            loading = false,
                            browser = state.browser?.copy(items = sortFiles(items, tabKey = "net")),
                            connectHint = false
                        )
                    }
                }
            }
        }
    }


internal fun AppViewModel.pushBrowser(next: BrowserState, stackOverride: List<BrowserState>? = null) {
        val current = state.browser
        val tab = when (next.ctx) {
            FileContext.LOCAL -> TabKey.LOCAL
            FileContext.SYNO -> TabKey.SYNO
            FileContext.NET -> TabKey.NET
        }
        // 同一个页面在历史里只留一份：反复「目录 → 收藏 → 目录」时，旧的那一层
        // 不能和新的一起摞着——否则返回要按十几次才回得到首页。
        //
        // **但「从搜索结果钻进来的临时来源页」绝不能入栈**：它不在真实路径上，
        // 压进去以后按返回会落到它（表现为退到一个不相干的上级目录），
        // 而不是回到搜索结果页。跳过它，栈从空开始，返回直接回搜索页。
        val base = stackOverride
            ?: when {
                current == null -> state.browserStack
                current.fromSearchResult -> state.browserStack
                else -> state.browserStack + current
            }
        val stack = parentStackFor(base, next)
        // 跳进一串补出来的层级时，把整条 pageKey 链交给转场宿主重建页面栈。
        // 少了这一步，返回父级时那个 key 从没进过栈，会被判成「前进」——画面从右边进，
        // 而用户是按了返回，方向就反了。平时单页入栈仍交给宿主自己判断。
        val chain = if (stackOverride != null) jumpPageChain(tab, stack, next) else null
        // 进目录是用户导航：进行中的「定位目标文件夹」要作废。
        state = state.copy(
            // **新进入的这一页筛选为空。** 上一处的筛选存在它自己的
            // BrowserState 里（栈里那份），不会被这里覆盖；回到那一页时
            // 字段自然跟着页面回来。所以这里只需保证「新页干净」，
            // 不必再去清全局字段——那正是把首页筛选一起清掉的旧做法。
            browser = next.copy(
                grid = viewModeForBrowser(next, tab) == "grid",
                nameFilter = "",
                extensionFilter = ""
            ),
            browserStack = stack,
            selected = emptySet(), selectionActive = false,
            navDir = 1,
            // 链只在本次跳转用一次，宿主消费后清空；普通入栈顺手把残留清掉。
            pendingPageChain = chain.orEmpty()
        )
    }


/**
 * 一次入栈后的返回栈：同一个页面在历史里只留一份。
 *
 * 「目录 → 收藏 → 目录 → 收藏」这样来回点时，同一个目录会被再次进入。旧的那份
 * 若留在栈里，返回就要多按几次才出得去，点得越多按得越多。这里把与目标同 key
 * 的旧记录摘掉，栈深就不会随点击次数增长。
 */
internal fun parentStackFor(pages: List<BrowserState>, target: BrowserState): List<BrowserState> {
    val key = browserKeyOf(target)
    return pages.filterNot { browserKeyOf(it) == key }
}


/**
 * 从虚拟页（收藏 / 图片 / 视频 / 最近）跳进真实目录时的返回栈。
 *
 * 返回链 = 入口的虚拟页 + 目标目录的真实上层（最外层在前）：
 *   · 虚拟页留在栈底，进入后一路返回最终能回到收藏 / 分类页（用户 2026-12-18：
 *     「收藏文件夹进入后不能按路径返回」——此前虚拟页被丢弃，返回只能回到首页）；
 *   · 中间按目标目录的真实路径补出上层页（items 留空，回到那一层时再加载），
 *     面包屑的边界仍把虚拟页挡在外面，只显示真实层级。
 *
 * 收藏之前的目录历史同样不带进来：虚拟页是顶层入口，每进一次相当于换了一个起点，
 * 否则反复「目录 → 收藏 → 目录」会把上一轮的目录再摞一遍。
 *
 * 不是虚拟页时返回 null，走默认的「当前页入栈」。
 */
private fun AppViewModel.stackForJumpFromVirtual(origin: BrowserState, target: BrowserState): List<BrowserState>? {
    if (!origin.isVirtualPage()) return null
    return listOf(origin) + pathAncestorPages(target.ctx, target.netId, target.location)
}

/** 这一端的根：本地是存储根，群晖从共享名算起，网络位置是连接里填的起始路径。 */
private fun AppViewModel.jumpBase(ctx: FileContext, netId: String?): String = when (ctx) {
    FileContext.LOCAL -> state.localRoot
    FileContext.SYNO -> ""
    FileContext.NET -> state.connections.firstOrNull { it.id == netId }?.path.orEmpty()
}

/**
 * 一次跳转的完整 pageKey 链：底栏首页 → 逐级页面 → 目标页。
 *
 * [stack] 是跳转后的返回栈（最外层在前），最后一个元素必须是 [target] 本身之外的父级。
 * 转场宿主拿它重建页面栈（[PageStack.replaceChain]），于是「进去」是前进、
 * 逐级「返回」都命中栈里的 key 判成返回——方向才不会反。
 */
internal fun jumpPageChain(tab: TabKey, stack: List<BrowserState>, target: BrowserState): List<String> =
    buildList {
        add("$PAGE_HOME${tab.name}")
        stack.forEach { add(browserKeyOf(it)) }
        add(browserKeyOf(target))
    }

private fun moduleLabelOf(ctx: FileContext): String = when (ctx) {
    FileContext.LOCAL -> MODULE_LABEL_LOCAL
    FileContext.SYNO -> MODULE_LABEL_SYNO
    FileContext.NET -> MODULE_LABEL_NET
}

/**
 * 目标目录的真实上层页（最外层在前）。
 *
 * 每一页都只填 title / path / location：列表等回到那一层再加载，
 * 和传输记录跳转（[enterTransferFolder]）同一套做法。
 */
internal fun AppViewModel.pathAncestorPages(ctx: FileContext, netId: String?, location: String): List<BrowserState> {
    val levels = ancestorLevels(location, jumpBase(ctx, netId))
    if (levels.isEmpty()) return emptyList()
    val tab = when (ctx) {
        FileContext.LOCAL -> TabKey.LOCAL
        FileContext.SYNO -> TabKey.SYNO
        FileContext.NET -> TabKey.NET
    }
    val moduleLabel = moduleLabelOf(ctx)
    return levels.mapIndexed { index, level ->
        val candidate = BrowserState(
            title = level.name,
            path = (listOf(moduleLabel) + levels.take(index + 1).map { it.name }).joinToString(" / "),
            ctx = ctx,
            items = emptyList(),
            netId = netId,
            location = level.path
        )
        candidate.copy(grid = viewModeForBrowser(candidate, tab) == "grid")
    }
}

/**
 * 从虚拟页跳进目录时，目标页的 path：模块名 + 真实逐级目录 + 自身。
 *
 * path 参与页面 key（[browserKeyOf]），按真实层级写才不会让两个同名收藏
 * （分别在不同目录下的「Temp」）算成同一个页面——那样返回会被判成「回到自己」。
 */
internal fun AppViewModel.jumpCrumbText(
    ctx: FileContext,
    netId: String?,
    location: String,
    fallbackLeaf: String
): String {
    val levels = ancestorLevels(location, jumpBase(ctx, netId))
    val leaf = location.trim().trimEnd('/').substringAfterLast('/').ifBlank { fallbackLeaf }
    return (listOf(moduleLabelOf(ctx)) + levels.map { it.name } + leaf).joinToString(" / ")
}


internal fun AppViewModel.backFromBrowser() {
        if (state.browserStack.isNotEmpty()) {
            val previous = state.browserStack.last()
            val tab = when (previous.ctx) {
                FileContext.LOCAL -> TabKey.LOCAL
                FileContext.SYNO -> TabKey.SYNO
                FileContext.NET -> TabKey.NET
            }
            state = state.copy(
                browser = previous.copy(grid = viewModeForBrowser(previous, tab) == "grid"),
                browserStack = state.browserStack.dropLast(1),
                selected = emptySet(), selectionActive = false,
                // 回到上一页 = 换了一个位置，上一页的筛选词不能跟过来。
                // 不清理的话返回后列表还是被筛过的，用户会以为文件丢了。
                navDir = -1
            )
            // 传输记录跳转时上层目录是按路径摊出来的（items 为空）：回到这一层补一次加载，
            // 否则会停在一屏空白上，看着像空文件夹。真·空目录重列一次也无害。
            if (previous.items.isEmpty() && !previous.favorites && previous.localCategory == null) {
                state = state.copy(loading = true)
                browserLoadJob?.cancel()
                browserLoadJob = viewModelScope.launch {
                    reloadBrowserItems()
                    if (state.browser?.location == previous.location) state = state.copy(loading = false)
                }
            }
        } else {
            // **栈退空了：把「正在钻搜索结果的目录」这个开关关掉。**
            //
            // 关掉之后 `pageKeyOf` 才会回落到搜索页（search 还留着，关键词与
            // 位置 / 后缀筛选原样在），用户按一次返回就回到刚才那份结果列表。
            // 不清这个标记的话，browser 已经为 null 但页面仍被当成目录页，
            // 会退到一个空白页上。
            state = state.copy(
                browser = null, selected = emptySet(), selectionActive = false,
                search = state.search?.copy(searchDrillPath = ""),
                navDir = -1
            )
        }
    }


    // ---------------------------------------------------------------- browser sort / views

internal fun AppViewModel.jumpToCrumb(index: Int) {
        val trail = state.browserStack + listOfNotNull(state.browser)
        if (index !in trail.indices) return
        val target = trail[index]
        val tab = when (target.ctx) {
            FileContext.LOCAL -> TabKey.LOCAL
            FileContext.SYNO -> TabKey.SYNO
            FileContext.NET -> TabKey.NET
        }
        state = state.copy(
            browser = target.copy(grid = viewModeForBrowser(target, tab) == "grid"),
            browserStack = trail.take(index),
            selected = emptySet(), selectionActive = false,
            // 面包屑跳层同样是换位置，筛选条件不能跨层沿用。
            // 面包屑往根走 = 返回动画，往深走 = 前进动画。
            navDir = if (index >= trail.size - 1) 1 else -1
        )
        // 收藏页跳进目录时按真实路径补出来的上层是「空页」（items 留空），
        // 跳到这一层要补一次加载，否则停在一屏空白上看着像空目录。
        if (target.items.isEmpty() && !target.isVirtualPage()) {
            state = state.copy(loading = true)
            browserLoadJob?.cancel()
            browserLoadJob = viewModelScope.launch {
                reloadBrowserItems()
                if (state.browser?.location == target.location) state = state.copy(loading = false)
            }
        }
    }


    /** 新建文件夹；parentOverride 为空时用当前浏览目录（或本地根）。 */
internal fun AppViewModel.createFolder(name: String, parentOverride: String? = null) {
        val browser = state.browser
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val parent = parentOverride ?: browser?.location?.ifBlank { state.localRoot } ?: state.localRoot
        val ctx = browser?.ctx ?: FileContext.LOCAL
        viewModelScope.launch {
            state = state.copy(loading = true)
            val ok = withContext(Dispatchers.IO) {
                when (ctx) {
                    FileContext.LOCAL -> local.createFolder(parent, trimmed)
                    FileContext.SYNO -> state.session?.let { dsm.createFolder(it, parent, trimmed) } ?: false
                    FileContext.NET -> {
                        val connection = state.connections.firstOrNull { it.id == browser?.netId }
                        if (connection == null) false else network.createFolder(connection, parent, trimmed)
                    }
                }
            }
            state = state.copy(
                loading = false,
                message = if (ok) "已创建文件夹「$trimmed」" else
                    "新建文件夹失败" + if (ctx == FileContext.NET) "：${network.lastError ?: "请检查权限"}" else ""
            )
            if (ok) {
                when (ctx) {
                    FileContext.LOCAL -> {
                        val target = parent.trimEnd('/') + "/" + trimmed
                        applyLocalDelta(
                            addedFolders = listOf(
                                FolderCard(trimmed, "", FileKind.FOLDER, target, LocalRepository.formatStamp(System.currentTimeMillis()), 0)
                            )
                        )
                    }
                    FileContext.SYNO -> { refreshSyno(); reloadBrowserItems() }
                    FileContext.NET -> reloadBrowserItems()
                }
            }
        }
    }


    /** 新建空文件：本地直接创建，群晖/网络走上传通道（空文件）。 */
internal fun AppViewModel.createFile(name: String, parentOverride: String? = null) {
        val browser = state.browser
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val parent = parentOverride ?: browser?.location?.ifBlank { state.localRoot } ?: state.localRoot
        val ctx = browser?.ctx ?: FileContext.LOCAL
        viewModelScope.launch {
            state = state.copy(loading = true)
            when (ctx) {
                FileContext.LOCAL -> {
                    val created = withContext(Dispatchers.IO) { local.createFile(parent, trimmed) }
                    state = state.copy(
                        loading = false,
                        message = if (created != null) "已新建文件「${created.name}」" else "新建文件失败：请检查名称与权限"
                    )
                    if (created != null) {
                        applyLocalDelta(
                            addedFiles = listOf(
                                FileEntry(
                                    id = created.absolutePath,
                                    name = created.name,
                                    kind = FileKinds.of(created.name),
                                    sizeLabel = "0 B",
                                    timeLabel = LocalRepository.formatStamp(created.lastModified()),
                                    folder = localFolderLabel(created.absolutePath),
                                    path = created.absolutePath,
                                    sizeBytes = 0L,
                                    modified = created.lastModified()
                                )
                            )
                        )
                    }
                }
                FileContext.SYNO, FileContext.NET -> {
                    val staged = java.io.File(
                        getApplication<Application>().cacheDir,
                        "newfile-${System.currentTimeMillis()}-$trimmed"
                    )
                    val ok = try {
                        val stagedOk = withContext(Dispatchers.IO) {
                            if (!staged.createNewFile()) return@withContext false
                            // DSM 的上传接口对 0 字节文件可能拒绝，写入一个字节保证载荷非空。
                            staged.writeBytes(byteArrayOf(0x20))
                            true
                        }
                        if (!stagedOk) false else {
                            // 必须显式传 name：upload 默认用本地文件名，
                            // 否则远端会得到 "newfile-<时间戳>-<名字>" 这种临时名。
                            when (ctx) {
                                FileContext.SYNO -> uploadSynoWithRetry(staged, parent, trimmed)
                                else -> state.connections.firstOrNull { it.id == browser?.netId }
                                    ?.let { network.upload(it, staged, parent, trimmed) } ?: false
                            }
                        }
                    } finally {
                        runCatching { staged.delete() }
                    }
                    state = state.copy(
                        loading = false,
                        message = if (ok) "已新建文件「$trimmed」" else
                            "新建文件失败" + when (ctx) {
                                FileContext.NET -> "：${network.lastError ?: "请检查权限"}"
                                FileContext.SYNO -> "：${dsm.lastError ?: "请检查权限"}"
                                else -> ""
                            }
                    )
                    if (ok) {
                        if (ctx == FileContext.SYNO) refreshSyno()
                        reloadBrowserItems()
                    }
                }
            }
        }
    }


    /**
     * 解压压缩包。
     *
     * 先在 IO 线程扫一遍目标目录的同名冲突，再决定直接解还是先弹窗问用户。
     * 冲突扫描独立于解压循环：跑到一半再问，用户犹豫期间已经写进去半个文件，
     * 而且 IO 线程和主线程来回切换只会让取消变得更难处理。
     */
internal fun AppViewModel.extractArchive(file: FileEntry, destinationPath: String? = null) {
        val lowerName = file.name.lowercase()
        val supported = lowerName.endsWith(".zip") || lowerName.endsWith(".7z") ||
            lowerName.endsWith(".tar") || lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz")
        if (file.kind != FileKind.ARCHIVE || !supported) {
            state = state.copy(message = "支持解压 zip / 7z / tar / tar.gz 格式")
            return
        }
        val source = File(file.path)
        if (!source.exists()) {
            state = state.copy(message = "压缩包不存在")
            return
        }
        val destination = destinationPath?.let { File(it) } ?: source.parentFile ?: File(state.localRoot)
        closeFileSheet()
        pendingExtractPassword = null
        state = state.copy(selected = emptySet(), selectionActive = false, extractPassword = null)
        if (lowerName.endsWith(".7z") || lowerName.endsWith(".zip")) {
            // 加密包不解密就读不出条目名，先问密码，再扫同名冲突。
            viewModelScope.launch {
                val needsPassword = withContext(Dispatchers.IO) {
                    local.archiveNeedsPassword(source.absolutePath)
                }
                if (needsPassword) {
                    state = state.copy(
                        extractPassword = ExtractPasswordPrompt(
                            file.name, source.absolutePath, destination.absolutePath
                        )
                    )
                } else {
                    scanExtractConflicts(file.name, source, destination)
                }
            }
            return
        }
        scanExtractConflicts(file.name, source, destination)
    }


    /** 扫同名冲突后决定直接解压还是先弹窗。 */
internal fun AppViewModel.scanExtractConflicts(archiveName: String, source: File, destination: File) {
        viewModelScope.launch {
            val scan = withContext(Dispatchers.IO) {
                runCatching {
                    // 必须在问「同名怎么处理」之前验证口令：加密条目列名字不解密，
                    // 若用户选跳过，正式解压可能一次流都不开，错密码永远不会提示。
                    val pwd = pendingExtractPassword
                    if (pwd != null && (source.name.endsWith(".zip", true) || source.name.endsWith(".7z", true))) {
                        if (!local.verifyArchivePassword(source.absolutePath, pwd)) {
                            throw ArchivePasswordRequired("密码错误，请重新输入")
                        }
                    }
                    local.archiveConflictNames(
                        source.absolutePath, destination, password = pwd
                    )
                }
            }
            if (scan.isFailure) {
                val e = scan.exceptionOrNull()
                pendingExtractPassword = null
                if (e is ArchivePasswordRequired) {
                    // 错误只在密码弹窗内提示；顶部那条会被弹窗窗口挡住，看不见。
                    // 不把 extractPassword 置空——弹窗留在原处，只换 message/revision，
                    // 否则会出现「密码框闪一下又重新弹出」。
                    val prev = state.extractPassword
                    state = state.copy(
                        extractPassword = ExtractPasswordPrompt(
                            archiveName, source.absolutePath, destination.absolutePath,
                            e.message ?: "密码错误，请重新输入",
                            (prev?.revision ?: 0) + 1
                        )
                    )
                } else {
                    // 非密码错误：关掉密码弹窗再给顶部提示，否则同样被挡住。
                    state = state.copy(
                        extractPassword = null,
                        message = "解压失败：${e?.message ?: "未知错误"}"
                    )
                }
                return@launch
            }
            val conflicts = scan.getOrNull().orEmpty()
            if (conflicts.isEmpty()) {
                startExtract(archiveName, source.absolutePath, destination, ExtractConflict.OVERWRITE)
            } else {
                state = state.copy(
                    // 密码已验过，收起密码弹窗再让用户选同名处理方式。
                    extractPassword = null,
                    extractConflict = ExtractConflictPrompt(
                        archiveName = archiveName,
                        sourcePath = source.absolutePath,
                        destinationPath = destination.absolutePath,
                        destinationName = destination.name,
                        conflicts = conflicts
                    )
                )
            }
        }
    }


    /** 用户在冲突弹窗里选定处理方式后继续解压。 */
internal fun AppViewModel.confirmExtractConflict(conflict: ExtractConflict) {
        val prompt = state.extractConflict ?: return
        startExtract(prompt.archiveName, prompt.sourcePath, File(prompt.destinationPath), conflict)
    }


    /** 关掉冲突弹窗，不解压。 */
internal fun AppViewModel.cancelExtractConflict() {
        if (state.extractConflict != null) {
            pendingExtractPassword = null
            state = state.copy(extractConflict = null)
        }
    }


    /** 加密压缩包：确认密码后重新扫冲突并解压。密码不写进 State。 */
internal fun AppViewModel.confirmExtractPassword(password: String) {
        val prompt = state.extractPassword ?: return
        if (password.isEmpty()) {
            state = state.copy(
                extractPassword = prompt.copy(message = "请输入密码", revision = prompt.revision + 1)
            )
            return
        }
        pendingExtractPassword = password.toCharArray()
        // 弹窗保持挂载：先验密码再决定是否收起，错了就留在原弹窗里改，不会闪一下又弹出。
        scanExtractConflicts(prompt.archiveName, File(prompt.sourcePath), File(prompt.destinationPath))
    }


    /** 放弃输入密码。 */
internal fun AppViewModel.cancelExtractPassword() {
        pendingExtractPassword = null
        state = state.copy(extractPassword = null)
    }


    /**
     * 真正开解。
     *
     * `abort` 传的是「这个协程还活着吗」：解压是整段阻塞 IO，`job.cancel()` 没有挂起点
     * 可以生效，取消只能靠每读一块查一次旗标（[copyWithAbort] 内部实现）。
     */
internal fun AppViewModel.startExtract(
        archiveName: String,
        sourcePath: String,
        destination: File,
        conflict: ExtractConflict
    ) {
        state = state.copy(
            selected = emptySet(),
            selectionActive = false,
            extractConflict = null,
            extractPassword = null,
            localTaskLabel = "正在解压 $archiveName…",
            localTaskRunning = true
        )
        localTaskJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val ctx = currentCoroutineContext()
                runCatching {
                    local.extractArchive(
                        sourcePath, destination, { !ctx.isActive }, conflict, pendingExtractPassword,
                        // 密码在冲突扫描阶段已经验过；再验一遍等于把整包条目读两遍，
                        // 几百上千个文件的包光这一遍就要好几秒。
                        passwordVerified = pendingExtractPassword != null
                    )
                }
            }
            result.onSuccess {
                pendingExtractPassword = null
                reloadBrowserItems()
                refreshLocal()
                state = state.copy(localTaskLabel = "", localTaskRunning = false, message = "已解压到「${displayLeaf(destination.absolutePath, state.localRoot)}」")
            }.onFailure {
                pendingExtractPassword = null
                if (it is ArchivePasswordRequired) {
                    // 只放进弹窗；顶部提示会被密码弹窗盖住，不必重复。
                    state = state.copy(
                        localTaskLabel = "", localTaskRunning = false,
                        extractPassword = ExtractPasswordPrompt(
                            archiveName, sourcePath, destination.absolutePath,
                            it.message ?: "密码错误，请重新输入",
                            (state.extractPassword?.revision ?: 0) + 1
                        )
                    )
                } else if (it is kotlinx.coroutines.CancellationException || it is TransferAbortedException) {
                    state = state.copy(localTaskLabel = "", localTaskRunning = false, message = "已取消解压")
                } else {
                    state = state.copy(localTaskLabel = "", localTaskRunning = false, message = "解压失败：${it.message ?: "未知错误"}")
                }
            }
        }
    }


    /** 取消当前压缩/解压任务。 */
internal fun AppViewModel.cancelLocalTask() {
        localTaskJob?.cancel()
        localTaskJob = null
        pendingExtractPassword = null
        state = state.copy(localTaskLabel = "", localTaskRunning = false, message = "已取消操作")
    }


    /**
     * 当前底部任务条能不能取消。
     *
     * 只有压缩/解压挂了自己的 Job 才能中断；批量删除是一次性调用，没有取消语义，
     * 此时任务条不该出现取消按钮——点了也停不下来，只会误报「已取消」。
     */
internal fun AppViewModel.isLocalTaskCancellable(): Boolean = localTaskJob != null


    /**
     * 每个底栏独立排序：传入 tabKey 后**只改该 Tab 的排序，绝不碰其它 Tab**。
     *
     * ## 为什么不再写全局 sortKey / sortDir
     *
     * 旧实现同时把 `sortKey` / `sortDir` 一起写了，于是「在群晖改一次排序」
     * 会把全局值也改掉；而群晖 / 网络某些路径排序时没显式传 tabKey，
     * 就回退到全局值 —— 结果就是用户反复遇到的
     * **「群晖排序老跟着本地走，自己设的不生效」**。
     * 反过来，在本地改排序也会污染群晖：三端互相串。
     *
     * 现在 `tabSorts` 是三端唯一的排序来源，全局 `sortKey` / `sortDir`
     * 只作为历史数据的兜底（老版本只有全局值时仍能读出一次），
     * 任何时候都不再被写入。
     */
    /**
 * 把页面上下文映射成排序用的 tabKey。
 *
 * 三端排序必须用**这一页自己的**偏好。散在各处写 `when (ctx) { ... }` 时，
 * 漏掉一处的后果就是那一处回退到 `currentSortTab()` → 常被算成 "local"，
 * 于是又出现「群晖排序跟着本地走」。这里收敛成一个函数，调用点只传 ctx。
 */
internal fun sortTabKeyOf(ctx: FileContext?): String = when (ctx) {
    FileContext.SYNO -> "syno"
    FileContext.NET -> "net"
    else -> "local"
}


/**
 * 记录某栏的排序选择，**只动 `tabSorts`，不碰全局 `sortKey`/`sortDir`**。
 *
 * 抽成纯函数是为了能被单测锁住：这条契约一旦破了（像早先那样顺手把全局值
 * 也写一遍），就会立刻出现「在群晖改排序 → 本地跟着变；本地改 → 群晖跟着变」。
 * 这个 bug 在本项目已经复发过多次，必须用测试钉住，而不是靠读代码保证。
 */
internal fun tabSortsAfterPick(
    current: Map<String, String>,
    key: String,
    dir: String,
    tabKey: String
): Map<String, String> = current + ("${tabKey}_key" to key) + ("${tabKey}_dir" to dir)


/** 当前 Tab 的排序 key / dir：逐层模式下优先取本层覆盖，否则取 tabSorts / 全局兜底。 */
internal fun AppViewModel.sortKeyFor(tabKey: String): String =
    sortKeyOfState(state, tabKey, state.browser)

internal fun AppViewModel.sortDirFor(tabKey: String): String =
    sortDirOfState(state, tabKey, state.browser)

/**
 * 按底栏取排序偏好：该栏设过就用它自己的，没设过才回退全局。
 *
 * 抽成纯函数是为了单测固定「各栏排序互相独立」这条契约——
 * 群晖根目录用错 local 排序就是这条链上出的错（见 [AppViewModel.sortFiles] 的 tabKey 注释）。
 */
internal fun sortKeyForTab(tabSorts: Map<String, String>, globalKey: String, tabKey: String): String =
    tabSorts["${tabKey}_key"] ?: globalKey

internal fun sortDirForTab(tabSorts: Map<String, String>, globalDir: String, tabKey: String): String =
    tabSorts["${tabKey}_dir"] ?: globalDir


// ---------------------------------------------------------------- 逐层排列与排序

/**
 * 生成一个目录的层级键。
 *
 * 群晖键带服务器地址、网络键带 netId，避免换了 NAS / 连接后命中旧目录的设置；
 * 三端一律取 [location]（真实绝对位置），**不能用 `BrowserState.path`**——后者是
 * 面包屑显示文本（如「内部存储 / DCIM」），普通进入与从收藏跳转算出的文本并不相同。
 * 路径统一去掉末尾斜杠，根目录用 "/"，保证「进入目录」与「返回后重进」算出的键一致。
 */
internal fun levelKeyOf(
    ctx: FileContext,
    location: String,
    netId: String? = null,
    server: String = ""
): String? {
    val loc = location.trimEnd('/')
    return when (ctx) {
        FileContext.LOCAL -> if (loc.isBlank()) null else "local:$loc"
        FileContext.SYNO -> "syno:${server.trimEnd('/')}:${loc.ifBlank { "/" }}"
        FileContext.NET -> "net:${netId.orEmpty()}:${loc.ifBlank { "/" }}"
    }
}

/** 当前页面是否是一个「真实目录层级」（收藏 / 分类 / 最近 / 搜索结果不是）。 */
internal fun BrowserState.isRealDirectoryLevel(): Boolean =
    !favorites && localCategory == null && !groupByDate && !fromSearchResult

/** 页面切换时该用哪个底栏取排序/排列偏好。 */
internal fun tabKeyOf(ctx: FileContext): String = when (ctx) {
    FileContext.LOCAL -> "local"
    FileContext.SYNO -> "syno"
    FileContext.NET -> "net"
}

internal fun tabOf(ctx: FileContext): TabKey = when (ctx) {
    FileContext.LOCAL -> TabKey.LOCAL
    FileContext.SYNO -> TabKey.SYNO
    FileContext.NET -> TabKey.NET
}

/** 冻结基准键：关闭逐层时把三端当时偏好固化在这里，避免后续首页/分类改动波及目录。 */
internal fun baseLevelKeyOf(tabKey: String): String = "base:$tabKey"

/** 首页 / 分类 / 收藏 / 最近 / 回收站等虚拟页的键；前缀 virtual: 与真实目录键隔离。 */
internal fun virtualLevelKeyOf(tabKey: String, page: String): String = "virtual:$tabKey:$page"

internal fun tabKeyOfState(s: MyFileBoxState): String = s.tab.name.lowercase()

/**
 * 由一份状态快照算层级键。
 *
 * 页面转场时退出页拿到的是进入时的状态快照，而 [AppViewModel] 的 state 已经是新页。
 * 排序/排列若走 `vm.*` 读取实时 state，退出页会在转场帧里被新目录的逐层偏好重排
 * （列表跳顶、宫格↔列表突变），表现为「关闭逐层后页面转场有问题」。
 * 因此 UI 只读偏好一律走下面三个 `*OfState` 纯函数，以本页快照为准。
 *
 * 关闭「应用到所有层级」后，**首页与分类/收藏/最近等虚拟页也各有独立层级键**：
 * 它们改动时只写自己的键，不再写进三端共享的 tabSorts/tabViews，因此不会串到目录。
 */
internal fun levelKeyOfState(s: MyFileBoxState, browser: BrowserState?): String {
    if (browser == null) return virtualLevelKeyOf(tabKeyOfState(s), "home")
    val tabKey = tabKeyOf(browser.ctx)
    if (browser.isRealDirectoryLevel()) {
        return levelKeyOf(
            ctx = browser.ctx,
            location = browser.location,
            netId = browser.netId,
            server = s.session?.server.orEmpty()
        ) ?: virtualLevelKeyOf(tabKey, "home")
    }
    val page = when {
        browser.favorites -> "favorites"
        browser.localCategory != null -> "category:${browser.localCategory}"
        browser.groupByDate -> "recent"
        browser.fromSearchResult -> "search"
        else -> "home"
    }
    return virtualLevelKeyOf(tabKey, page)
}

internal fun sortKeyOfState(s: MyFileBoxState, tabKey: String, browser: BrowserState?): String =
    effectiveSortKey(s.prefs, tabKey, levelKeyOfState(s, browser))

internal fun sortDirOfState(s: MyFileBoxState, tabKey: String, browser: BrowserState?): String =
    effectiveSortDir(s.prefs, tabKey, levelKeyOfState(s, browser))

internal fun viewModeOfState(s: MyFileBoxState, tab: TabKey, browser: BrowserState?): String =
    effectiveViewMode(s.prefs, tab, levelKeyOfState(s, browser))

/** 当前浏览页对应的层级键（首页与虚拟页亦各有独立键）。 */
internal fun AppViewModel.currentLevelKey(): String = levelKeyOfState(state, state.browser)

/** 目标浏览页对应的层级键（pushBrowser 之前 state.browser 仍是上一页时用）。 */
internal fun AppViewModel.levelKeyFor(browser: BrowserState): String = levelKeyOfState(state, browser)

/**
 * 逐层生效的排序 / 排列。
 *
 * [layoutAllLevels] 开启时（默认）完全忽略 [levelLayouts]，行为与原版一致；
 * 关闭时回退顺序为「本层覆盖 → 关闭瞬间的冻结基准 base:* → 三端偏好」，
 * 冻结基准保证之后首页/分类的改动不会沿着回退链渗进未单独改过的目录。
 */
internal fun effectiveSortKey(
    prefs: com.yaoahos.myfilebox.core.AppPrefs,
    tabKey: String,
    levelKey: String
): String = if (!prefs.layoutAllLevels)
    prefs.levelLayouts[levelKey]?.sortKey
        ?: prefs.levelLayouts[baseLevelKeyOf(tabKey)]?.sortKey
        ?: sortKeyForTab(prefs.tabSorts, prefs.sortKey, tabKey)
else sortKeyForTab(prefs.tabSorts, prefs.sortKey, tabKey)

internal fun effectiveSortDir(
    prefs: com.yaoahos.myfilebox.core.AppPrefs,
    tabKey: String,
    levelKey: String
): String = if (!prefs.layoutAllLevels)
    prefs.levelLayouts[levelKey]?.sortDir
        ?: prefs.levelLayouts[baseLevelKeyOf(tabKey)]?.sortDir
        ?: sortDirForTab(prefs.tabSorts, prefs.sortDir, tabKey)
else sortDirForTab(prefs.tabSorts, prefs.sortDir, tabKey)

internal fun effectiveViewMode(
    prefs: com.yaoahos.myfilebox.core.AppPrefs,
    tab: TabKey,
    levelKey: String
): String = if (!prefs.layoutAllLevels)
    prefs.levelLayouts[levelKey]?.viewMode
        ?: prefs.levelLayouts[baseLevelKeyOf(tab.name.lowercase())]?.viewMode
        ?: (prefs.tabViews[tab.name.lowercase()] ?: "grid")
else (prefs.tabViews[tab.name.lowercase()] ?: "grid")

internal fun AppViewModel.viewMode(tab: TabKey): String =
    viewModeOfState(state, tab, state.browser)

/** 按指定浏览页计算排列（返回弹栈、跳转等尚未把该页设为 state.browser 时使用）。 */
internal fun AppViewModel.viewModeForBrowser(browser: BrowserState, tab: TabKey): String =
    viewModeOfState(state, tab, browser)


internal fun AppViewModel.viewModeFor(ctx: FileContext): String = viewMode(tabOf(ctx))

/** 逐层模式下把改动只写进当前页的层级键；全局模式下维持原 tabSorts 行为。 */
internal fun AppViewModel.setSort(key: String, dir: String, tabKey: String = "local") {
    val level = currentLevelKey()
    val next = if (!state.prefs.layoutAllLevels) {
        val prev = state.prefs.levelLayouts[level] ?: com.yaoahos.myfilebox.core.LevelLayout()
        state.prefs.copy(levelLayouts = state.prefs.levelLayouts + (
            level to prev.copy(sortKey = key, sortDir = dir)
        ))
    } else {
        state.prefs.copy(tabSorts = tabSortsAfterPick(state.prefs.tabSorts, key, dir, tabKey))
    }
    // 重排当前页时用显式 key/dir，不依赖推断；否则首页 / 根目录那一刻 browser
    // 可能还是上一个端（见 sortFiles 的 tabKey 注释）。
    val browser = state.browser
    state = state.copy(
        prefs = next,
        browser = browser?.copy(items = sortFiles(browser.items, key, dir))
    )
    persist()
}

/**
 * 切换「排列与排序应用到所有层级」。
 *
 * 关闭时把此刻三端偏好冻结成 `base:*` 基准，清空旧覆盖以外的部分不动；此后首页、
 * 分类、收藏与各目录都只写自己的层级键，未改过的页面回退冻结基准，互不串味。
 * 重新开启时把各端首页在关闭期间的偏好回写为端级偏好，再清空逐层覆盖，
 * 使「开启后对所有层级生效」以首页此刻的样子为准。
 */
/** 「排列与排序应用到所有层级」开关的偏好变换（纯函数，供单测锁定契约）。 */
internal fun layoutAllLevelsPrefsAfterToggle(prefs: AppPrefs, on: Boolean): AppPrefs = if (on) {
    val tabSorts = buildMap<String, String> {
        putAll(prefs.tabSorts)
        TabKey.entries.forEach { tab ->
            val k = tab.name.lowercase()
            val home = prefs.levelLayouts[virtualLevelKeyOf(k, "home")] ?: return@forEach
            home.sortKey?.let { put("${k}_key", it) }
            home.sortDir?.let { put("${k}_dir", it) }
        }
    }
    val tabViews = buildMap<String, String> {
        putAll(prefs.tabViews)
        TabKey.entries.forEach { tab ->
            val k = tab.name.lowercase()
            prefs.levelLayouts[virtualLevelKeyOf(k, "home")]?.viewMode?.let { put(k, it) }
        }
    }
    prefs.copy(
        layoutAllLevels = true, levelLayouts = emptyMap(),
        tabSorts = tabSorts, tabViews = tabViews
    )
} else {
    val frozen = TabKey.entries.associate { tab ->
        val k = tab.name.lowercase()
        baseLevelKeyOf(k) to com.yaoahos.myfilebox.core.LevelLayout(
            viewMode = prefs.tabViews[k],
            sortKey = prefs.tabSorts["${k}_key"] ?: prefs.sortKey,
            sortDir = prefs.tabSorts["${k}_dir"] ?: prefs.sortDir
        )
    }
    prefs.copy(layoutAllLevels = false, levelLayouts = frozen + prefs.levelLayouts)
}

internal fun AppViewModel.setLayoutAllLevels(on: Boolean) {
    // 先落 prefs，再按新口径重排当前可见页（「最近」固定时间倒序，不走排序偏好）。
    val next = layoutAllLevelsPrefsAfterToggle(state.prefs, on)
    state = state.copy(prefs = next)
    val browser = state.browser
    if (browser != null && !browser.groupByDate) {
        state = state.copy(
            browser = browser.copy(
                grid = effectiveViewMode(next, tabOf(browser.ctx), levelKeyOfState(state, browser)) == "grid",
                items = sortFiles(browser.items, tabKey = tabKeyOf(browser.ctx))
            )
        )
    }
    persist()
}


internal fun AppViewModel.toggleViewFor(ctx: FileContext) {
        toggleView(tabOf(ctx))
    }

/**
 * 回收站是独立页面，不借用背后目录的层级键。
 *
 * 打开回收站时 `state.browser` 仍留着来源目录，若沿用 `toggleView`，切排列会改掉
 * 那个不可见目录的逐层偏好，而回收站自己又读不到这次改动。
 */
internal fun AppViewModel.toggleRecycleView(ctx: FileContext) {
    val tab = tabOf(ctx)
    val tabKey = tabKeyOf(ctx)
    val level = virtualLevelKeyOf(tabKey, "recycle")
    val next = if (effectiveViewMode(state.prefs, tab, level) == "grid") "list" else "grid"
    state = state.copy(
        prefs = if (!state.prefs.layoutAllLevels) {
            val prev = state.prefs.levelLayouts[level] ?: com.yaoahos.myfilebox.core.LevelLayout()
            state.prefs.copy(levelLayouts = state.prefs.levelLayouts + (
                level to prev.copy(viewMode = next)
            ))
        } else {
            state.prefs.copy(
                viewMode = next,
                tabViews = state.prefs.tabViews + (tabKey to next)
            )
        }
    )
    persist()
}


internal fun AppViewModel.toggleView(tab: TabKey) {
        val level = currentLevelKey()
        val next = if (effectiveViewMode(state.prefs, tab, level) == "grid") "list" else "grid"
        val browserTab = state.browser?.ctx?.let(::tabOf)
        if (!state.prefs.layoutAllLevels) {
            val prev = state.prefs.levelLayouts[level] ?: com.yaoahos.myfilebox.core.LevelLayout()
            state = state.copy(
                prefs = state.prefs.copy(levelLayouts = state.prefs.levelLayouts + (
                    level to prev.copy(viewMode = next)
                )),
                browser = if (browserTab == tab) state.browser?.copy(grid = next == "grid") else state.browser
            )
            persist()
            return
        }
        val map = state.prefs.tabViews.toMutableMap()
        map[tab.name.lowercase()] = next
        state = state.copy(
            prefs = state.prefs.copy(viewMode = next, tabViews = map),
            browser = if (browserTab == tab) state.browser?.copy(grid = next == "grid") else state.browser
        )
        persist()
    }


internal fun AppViewModel.toggleViewMode() {
        val current = state.browser?.ctx?.let {
            when (it) {
                FileContext.LOCAL -> TabKey.LOCAL
                FileContext.SYNO -> TabKey.SYNO
                FileContext.NET -> TabKey.NET
            }
        } ?: state.tab
        toggleView(current)
    }


internal fun AppViewModel.toggleSectionView(key: String) {
        val tab = when {
            key.startsWith("local") -> TabKey.LOCAL
            key.startsWith("syno") -> TabKey.SYNO
            else -> TabKey.NET
        }
        toggleView(tab)
    }


internal fun AppViewModel.setGrid(grid: Boolean) {
        val tab = state.browser?.ctx?.let {
            when (it) {
                FileContext.LOCAL -> TabKey.LOCAL
                FileContext.SYNO -> TabKey.SYNO
                FileContext.NET -> TabKey.NET
            }
        } ?: state.tab
        setViewMode(tab, if (grid) "grid" else "list")
    }


internal fun AppViewModel.setViewMode(tab: TabKey, mode: String) {
        val level = currentLevelKey()
        if (!state.prefs.layoutAllLevels) {
            val prev = state.prefs.levelLayouts[level] ?: com.yaoahos.myfilebox.core.LevelLayout()
            state = state.copy(
                prefs = state.prefs.copy(levelLayouts = state.prefs.levelLayouts + (
                    level to prev.copy(viewMode = mode)
                )),
                browser = state.browser?.copy(grid = mode == "grid")
            )
            persist()
            return
        }
        val map = state.prefs.tabViews.toMutableMap()
        map[tab.name.lowercase()] = mode
        state = state.copy(
            prefs = state.prefs.copy(viewMode = mode, tabViews = map),
            browser = state.browser?.copy(grid = mode == "grid")
        )
        persist()
    }


internal fun favoriteKeyOf(file: FileEntry): String = if (file.path.isNotBlank()) file.path else file.id

internal fun AppViewModel.favoriteKey(file: FileEntry): String = favoriteKeyOf(file)

/**
 * 收藏页最终可见条目：必须用「当前」收藏集合过滤解析结果。
 *
 * 解析过程要跑多次网络请求，期间用户可能已经取消收藏；把解析快照直接塞回页面
 * 会把刚取消的条目写回来。抽成纯函数便于单测固定这条契约。
 */
internal fun visibleSynoFavorites(
    resolved: List<FileEntry>,
    allowedKeys: Set<String>
): List<FileEntry> = resolved.filter { favoriteKeyOf(it) in allowedKeys }


/**
 * 一个条目在收藏集合里可能占用的全部 key。
 *
 * 本地文件夹历史上存在两种写法：从「更多 → 收藏」写的是裸路径，首页文件夹卡片用的是
 * `folder:` 前缀。写入只认一种、删除却要两种都清，否则「取消收藏」只删掉其中一条，
 * 另一条还留着 → 收藏页刷新后又冒出来。
 */
/**
 * 从收藏 key 里挑出「本地、位于存储根之下」的路径，供按路径反查条目。
 *
 * 首页快照只收录存储根一层的文件夹，深层文件夹收藏后 key 记着、条目却筛不出来，
 * 收藏页里就永远看不到它。反查只需要这些路径，不需要扫目录。
 *
 * 只认 [localRoot] 下面的路径：
 * · 群晖收藏是 `/photo/2026` 这种服务器路径，与本机文件系统无关；
 * · 网络位置的 key 带 `net:` 或协议前缀；
 * · `folder:` 是首页文件夹卡片的写法，去掉前缀即为路径。
 */
internal fun favoritePathsToResolve(favorites: Set<String>, localRoot: String): List<String> {
    val root = localRoot.trimEnd('/')
    if (root.isBlank()) return emptyList()
    return favorites.mapNotNull { key ->
        val path = when {
            key.startsWith("folder:") -> key.removePrefix("folder:")
            key.startsWith("net:") -> return@mapNotNull null
            else -> key
        }
        path.trimEnd('/').takeIf { it.startsWith("$root/") }
    }.distinct()
}


/**
 * 合并本地收藏的三个来源：
 * ① 首页文件夹卡片（调用方已按 key 筛好）；
 * ② 全盘快照里的文件；
 * ③ 深层路径的反查结果（[resolveLocalFavorites]）。
 *
 * 一个条目在收藏里可能有两种 key 写法（裸路径 / `folder:` 前缀），两种都认，
 * 否则从「更多 → 收藏」加进来的文件夹会看不到。反查结果与快照必然重叠
 * （深层文件本来就在全盘快照里），同一路径只留一条——收藏页用
 * `LazyColumn(key = id)` 渲染，重复 id 会直接崩。
 */
internal fun mergeLocalFavorites(
    folders: List<FileEntry>,
    files: List<FileEntry>,
    resolved: List<FileEntry>,
    favoriteKeys: Set<String>
): List<FileEntry> {
    fun FileEntry.isFavorited(): Boolean {
        val clean = path.trimEnd('/')
        return if (clean.isBlank()) id in favoriteKeys
        else clean in favoriteKeys || "folder:$clean" in favoriteKeys
    }
    return (folders + files.filter { it.isFavorited() } + resolved.filter { it.isFavorited() })
        .distinctBy { it.path.trimEnd('/').ifBlank { it.id } }
}


/** 收藏变更时调用：让在途的 [resolveSynoFavorites] 结果作废，避免旧结果覆盖新列表。 */
internal fun AppViewModel.bumpSynoFavoriteMutation() {
    synoFavoriteMutationSeq++
}


internal fun AppViewModel.favoriteKeysOf(file: FileEntry): Set<String> = setOf(
    file.id,
    favoriteKey(file),
    "folder:${file.path.trimEnd('/')}"
)


/**
 * 这个条目属于群晖还是本地。
 *
 * **不能用 `browser.ctx` 判断。** 收藏页是本地与群晖混合的列表（两个来源合并显示），
 * 同一页里 `browser.ctx` 只能代表其中一个：从群晖 tab 进收藏页、再看本地条目，
 * 或者反过来，都会判错。判错的后果是「收藏星标时有时无」——本地条目按群晖口径
 * 去查服务器收藏列表（永远查不到），群晖条目按本地口径去查本地 key（同样查不到）。
 *
 * 路径归属是稳定判据：本地条目的绝对路径一定在 `localRoot` 之下；
 * 群晖条目以共享名开头（`/photo/...`）。网络位置不提供收藏，收藏页里不会出现。
 */
internal fun AppViewModel.isSynoEntry(file: FileEntry): Boolean {
        val path = file.path.trimEnd('/')
        if (path.isBlank()) return state.browser?.ctx == FileContext.SYNO
        val localRoot = state.localRoot.trimEnd('/')
        if (localRoot.isNotBlank() && path.startsWith(localRoot)) return false
        return true
    }


internal fun AppViewModel.isFavorite(file: FileEntry): Boolean {
        val key = favoriteKey(file)
        if (key in state.prefs.favorites) return true
        // 归属按路径判断，不按当前页面：收藏页里两种来源混排（见 isSynoEntry 说明）。
        val synoCtx = if (file.path.isBlank()) {
            state.browser?.ctx == FileContext.SYNO || (state.browser == null && state.tab == TabKey.SYNO)
        } else {
            isSynoEntry(file)
        }
        // 本地文件夹还有 `folder:` 前缀这条写法（首页文件夹卡片用的），两套都要认，
        // 否则同一只文件夹在这里显示「已收藏」、在首页卡片上还算「未收藏」。
        if (!synoCtx && file.isFolder && "folder:${file.path.trimEnd('/')}" in state.prefs.favorites) {
            return true
        }
        // 群晖一侧还要认服务器自己的收藏列表：在 DSM 网页或另一台设备收藏过的文件夹，
        // 本机没有记录，只看本地就会当成「未收藏」，再点收藏必然撞 800。
        return synoCtx && key in state.synoFavoritePaths
    }


internal fun AppViewModel.toggleFavorite(file: FileEntry) {
        bumpSynoFavoriteMutation()
        val key = favoriteKey(file)
        val nowFav = !isFavorite(file)
        val next = if (nowFav) state.prefs.favorites + key else state.prefs.favorites - favoriteKeysOf(file)
        state = state.copy(
            prefs = state.prefs.copy(favorites = next),
            message = if (nowFav) "已收藏「${file.name}」" else "已取消收藏「${file.name}」"
        )
        persist()
        // 收藏的可能是首页快照覆盖不到的深层文件夹，先反查好条目，
        // 否则收藏页里看不到它（只是「已收藏」状态生效）。
        refreshLocalFavorites()
        viewModelScope.launch { reloadBrowserItems() }
    }


internal fun AppViewModel.favoriteFolderKey(folder: FolderCard): String =
        "folder:${folder.path.ifBlank { folder.name }}"


internal fun AppViewModel.isFavoriteFolder(folder: FolderCard): Boolean =
        favoriteFolderKey(folder) in state.prefs.favorites


internal fun AppViewModel.toggleFavoriteFolder(folder: FolderCard) {
        bumpSynoFavoriteMutation()
        val key = favoriteFolderKey(folder)
        val nowFav = key !in state.prefs.favorites
        val next = if (nowFav) state.prefs.favorites + key else state.prefs.favorites - key
        state = state.copy(
            prefs = state.prefs.copy(favorites = next),
            message = if (nowFav) "已收藏「${folder.name}」" else "已取消收藏「${folder.name}」"
        )
        persist()
        refreshLocalFavorites()
        viewModelScope.launch { reloadBrowserItems() }
    }


internal fun AppViewModel.folderEntry(folder: FolderCard): FileEntry = FileEntry(
        id = "folder:${folder.path.ifBlank { folder.name }}",
        name = folder.name,
        kind = FileKind.FOLDER,
        sizeLabel = "",
        timeLabel = folder.date,
        folder = "",
        childCount = folder.count,
        path = folder.path
    )


internal fun AppViewModel.favoriteFiles(ctx: FileContext = FileContext.LOCAL): List<FileEntry> {
        val keys = state.prefs.favorites
        return when (ctx) {
            // 本地收藏只包含本地文件（清单 5）。
            FileContext.LOCAL -> {
                val folders = state.localFolders
                    // 文件夹有两套 key 写法（裸路径 / folder: 前缀），两套都认，否则
                    // 从「更多 → 收藏」加进来的文件夹在收藏页看不到（首页计数也跟着少）。
                    .filter { folder ->
                        val entry = folderEntry(folder)
                        favoriteFolderKey(folder) in keys ||
                            favoriteKey(entry) in keys ||
                            entry.path.trimEnd('/') in keys
                    }
                    .map { folderEntry(it) }
                // 深层目录里的文件夹不在首页快照里（快照只到存储根一层），
                // 靠 resolveLocalFavorites() 按 key 反查出条目后放在这里。
                mergeLocalFavorites(folders, state.localFiles, state.localFavorites, keys)
            }
            // 群晖收藏展示已收藏的群晖文件与文件夹（清单 5）：由 refreshSynoFavorites 解析。
            // 解析结果要按当前 favorites 集合再过一遍 —— 取消收藏后 synoFavorites 里
            // 还留着旧条目，不筛就会「取消了还在」（退出重进才重新解析，3.9.17 修）。
            FileContext.SYNO -> {
                val all = keys + state.synoFavoritePaths
                val resolved = state.synoFavorites.filter { favoriteKey(it) in all }
                if (resolved.isNotEmpty()) resolved
                else state.shares.flatMap { it.items }.filter { favoriteKey(it) in all }
            }
            FileContext.NET -> emptyList()
        }
    }


    /**
     * 本地收藏里需要按路径反查的那些 key。
     *
     * 只认存储根底下的路径（本地收藏是本机路径），群晖与网络位置的 key 一律不碰；
     * `folder:` 前缀是首页文件夹卡片的另一种写法，去掉前缀就是路径。
     */
internal fun AppViewModel.localFavoritePathsToResolve(): List<String> =
        favoritePathsToResolve(state.prefs.favorites, state.localRoot)


    /**
     * 解析本地收藏：把首页快照覆盖不到的深层条目按路径反查出来。
     *
     * 首页快照的文件夹只到存储根一层（`folderCards(root)`），所以
     * 「在 DCIM/Camera 里点收藏」记下的 key 永远筛不出条目——
     * 收藏页看不到、首页收藏计数也少一个。这里只 stat 收藏里确实记着的路径
     * （通常个位数），不扫目录，开销可以忽略。
     *
     * 文件其实早就在全盘快照的 `localFiles` 里，这一层主要是给文件夹兜底，
     * 同时覆盖「刚收藏、快照还没刷新」和「快照未收录的受限目录」两种情况。
     */
internal fun AppViewModel.refreshLocalFavorites() {
        viewModelScope.launch { resolveLocalFavorites() }
    }


internal suspend fun AppViewModel.resolveLocalFavorites() {
        val paths = localFavoritePathsToResolve()
        val entries = withContext(Dispatchers.IO) {
            paths.mapNotNull { runCatching { local.stat(it) }.getOrNull() }
        }
        state = state.copy(localFavorites = entries)
        // 收藏页是打开时的快照：解析完成后同步刷新，否则新收藏还是看不到。
        val browser = state.browser
        if (browser?.favorites == true && browser.ctx == FileContext.LOCAL) {
            state = state.copy(browser = browser.copy(items = favoriteFiles(FileContext.LOCAL)))
        }
    }


    /**
     * 解析群晖收藏：逐个 key 反查它的父目录拿到 FileEntry，
     * 这样深层路径和文件都能显示（shares.items 只覆盖已加载的浅层项）。
     */
internal fun AppViewModel.refreshSynoFavorites() {
        viewModelScope.launch { resolveSynoFavorites() }
    }


    /**
     * [refreshSynoFavorites] 的可等待版本：下拉刷新要等解析完再收圈，
     * 否则「已刷新」会先于列表更新出现。
     */
internal suspend fun AppViewModel.resolveSynoFavorites() {
        val session = state.session ?: return
        // 解析中途用户点了取消收藏时，这一轮结果必须整体作废。
        // 旧实现把 resolved 原样塞回 browser.items，过期的网络结果会把刚删掉的
        // 条目又写回列表——正是「提示已取消但列表还在，刷新也还在」
        // 的其中一条成因（用户 2026-12-18）。
        val seq = synoFavoriteMutationSeq
        val root = state.localRoot.trimEnd('/')
        val keys = state.prefs.favorites.filter {
            !it.startsWith("folder:") && !it.startsWith("net:") &&
                (root.isBlank() || !it.startsWith(root))
        }
        // 先拿服务器上的真实收藏：本机记录之外的收藏也能列出来，
        // 同时让「已收藏」的判断与服务端一致（不再出现点收藏回 800 的情况）。
        val serverPaths = withContext(Dispatchers.IO) { dsm.listFavoritePaths(session) }
        if (seq != synoFavoriteMutationSeq) return
        // 本机收藏与服务器收藏会有重叠（本应用加的文件夹两边都记着），
        // 列表直接相加会让同一文件夹出现两次、还多一次 dsm.list 请求。
        val all = (keys.toSet() + (serverPaths ?: state.synoFavoritePaths)).toList()
        val resolved = withContext(Dispatchers.IO) {
            all.mapNotNull { path ->
                val parent = path.substringBeforeLast('/', "")
                val name = path.substringAfterLast('/')
                if (parent.isBlank() || name.isBlank()) return@mapNotNull null
                runCatching { dsm.list(session, parent) }.getOrDefault(emptyList())
                    .firstOrNull { it.name == name }
            }.distinctBy { favoriteKey(it) }
            // distinctBy 兜底：收藏列表页用 LazyColumn(key = id)，同一条目出现两次会
            // 抛「Key was already used」直接闪退。本机与服务器收藏重叠时尤其容易触发。
        }
        if (seq != synoFavoriteMutationSeq) return
        // 本机记着、服务器上没有的文件夹收藏，补传上去。
        //
        // 官方收藏只收文件夹（文件只能留在本机），所以这里只补文件夹；
        // 不做这一步的话，早先版本加过的收藏永远只存在这台设备上，
        // 另一台平板登录同一个账号自然看不到。补传是幂等的：服务器已经有了会回 800，
        // setFavorite 内部按「已收藏」处理，不会报错。
        if (seq != synoFavoriteMutationSeq) return
        val server = serverPaths ?: state.synoFavoritePaths
        val missing = resolved
            .filter { it.isFolder && it.path.isNotBlank() }
            .filter { it.path.trimEnd('/') !in server }
            .map { it.path.trimEnd('/') }
            .take(40)
        val pushed = if (serverPaths != null && missing.isNotEmpty()) {
            val ok = withContext(Dispatchers.IO) { dsm.setFavorite(session, missing, true) }
            if (ok) missing else emptyList()
        } else emptyList()
        if (seq != synoFavoriteMutationSeq) return

        val paths = server + pushed
        // 不能把 resolved 原样写进页面：serverPaths 是「请求发出那一刻」的快照，
        // 期间服务端收藏可能已被别的设备删掉。按最终集合再过一遍，
        // 保证「取消收藏」与「列表内容」是同一次状态提交的结果。
        val allowed = state.prefs.favorites + paths
        val visible = visibleSynoFavorites(resolved, allowed)
        state = state.copy(
            synoFavorites = resolved,
            synoFavoritePaths = paths,
            // 收藏页是打开时的快照：解析完成后同步刷新，否则新收藏看不到。
            browser = if (state.browser?.favorites == true) {
                state.browser?.copy(items = visible)
            } else state.browser
        )
    }


internal fun AppViewModel.openFavorites(ctx: FileContext = FileContext.LOCAL) {
        if (ctx == FileContext.SYNO) refreshSynoFavorites()
        // 本地同理：深层文件夹要按路径反查才能进列表，反查完会就地刷新这一页。
        if (ctx == FileContext.LOCAL) refreshLocalFavorites()
        val files = favoriteFiles(ctx)
        val path = when (ctx) {
            FileContext.LOCAL -> state.localRoot
            FileContext.SYNO -> "收藏"
            FileContext.NET -> "收藏"
        }
        // 从设置等二级页面进入收藏时保留来源页，返回仍回到原处。
        val origin = state.screen
        state = state.copy(
            screen = Screen.MAIN,
            screenStack = if (origin == Screen.MAIN) state.screenStack else state.screenStack + origin
        )
        // 已经站在同一栏的收藏页：就地刷新，不再叠一层。
        // 叠了的话栈里会出现两个一模一样的页面，返回要按两次才动，方向也会错乱。
        val current = state.browser
        if (current?.favorites == true && current.ctx == ctx) {
            state = state.copy(browser = current.copy(items = files))
            return
        }
        pushBrowser(
            BrowserState(
                title = "收藏",
                path = path,
                ctx = ctx,
                items = files,
                grid = state.prefs.tabViews[ctx.name.lowercase()] == "grid",
                favorites = true
            )
        )
    }


    /** 当前浏览器上下文对应的排序 tabKey。 */
internal fun AppViewModel.currentSortTab(): String = when (state.browser?.ctx) {
        FileContext.SYNO -> "syno"
        FileContext.NET -> "net"
        else -> "local"
    }


/**
 * 目录排序。
 *
 * 名称一律走 [compareNatural]：纯字典序会把 "10" 排在 "2" 前面，截图/编号一多就乱。
 * 自然比较在内部逐字符扫描，不产生临时字符串，也就不需要像以前那样预先把名字
 * lowercase 成数组——1752 张图片的分类页这点开销可以忽略。
 *
 * 默认「文件夹恒在文件前面」，`dir` 只翻转同一类内部的值顺序。
 *
 * [foldersFirst] 设为 false 时目录与文件**平等排序**，这是搜索结果的专用口径：
 * 搜索要的是「找到的内容」，目录前置会把真正的命中压到列表下半屏。
 * 更麻烦的是服务端搜索是**分批到达**的：目录往往先被 NAS 扫到、文件后被扫到，
 * 若目录恒前置，每追加一批文件都只能排到所有目录之后——用户看到的就是
 * 「先出来文件夹，后面十秒才出来文件」（原话）。平等排序后，文件一到达就插进
 * 它该在的位置（默认按修改时间倒序，最近的文件就在前面）。
 */
internal fun AppViewModel.sortFiles(
    items: List<FileEntry>,
    key: String? = null,
    dir: String? = null,
    foldersFirst: Boolean = true,
    /**
     * 用哪个底栏的排序偏好。null = 用当前浏览器页的 ctx（[currentSortTab]）。
     *
     * **进入群晖 / 网络根目录时必须显式传值**：那一刻 `state.browser` 还是首页
     * （null 或上一个 Tab 的页），`currentSortTab()` 会算成 "local"，于是根目录
     * 用本地排序；点进子目录后 browser.ctx 变成 SYNO 又改用 syno 排序——
     * 用户看到的就是「群晖排序不生效、跟着本地走，点进去那一刻排序还会跳一下」。
     *
     * 也**不要**用 `sortKeyFor(ctx)` 各处零散拼 when 表达式：漏一处就是一处跟着本地走。
     * 统一走 [sortTabKeyOf]。
     */
    tabKey: String? = null,
    /** 进入新目录时 state.browser 还是上一页，显式传目标页的层级键。 */
    levelKey: String? = null
): List<FileEntry> {
    // 只在「没显式给 key/dir」时才需要推断端：给了明确偏好就不可能串端。
    // 抽成局部变量是为了让推断逻辑只有一处，避免两处各算一次而出现不一致
    // （`tabKey ?: currentSortTab()` 写两遍就有这个隐患）。
    val explicit = key != null && dir != null
    val resolvedTab = if (explicit) null else (tabKey ?: currentSortTab())
    val tab = resolvedTab ?: currentSortTab()
    // explicit 时 key/dir 都已给定，resolvedLevel 只用于满足非空类型（不会参与取值）。
    val resolvedLevel = if (explicit) virtualLevelKeyOf(tab, "home") else (levelKey ?: currentLevelKey())
    return sortEntryList(
        items,
        key ?: effectiveSortKey(state.prefs, tab, resolvedLevel),
        dir ?: effectiveSortDir(state.prefs, tab, resolvedLevel),
        foldersFirst
    )
}


/**
 * [sortFiles] 的纯函数主体。
 *
 * 抽出来是为了能直接单测「目录是否前置」这条口径——它是搜索结果分批到达时
 * 「先出文件夹、后出文件」的直接成因，必须被测试锁住，而不是靠读代码保证。
 */
internal fun sortEntryList(
    items: List<FileEntry>,
    key: String,
    dir: String,
    foldersFirst: Boolean = true
): List<FileEntry> {
        if (items.size < 2) return items
        val asc = dir == "asc"
        val order = items.indices.sortedWith { a, b ->
            if (foldersFirst) {
                val folderA = items[a].isFolder
                val folderB = items[b].isFolder
                if (folderA != folderB) return@sortedWith if (folderA) -1 else 1
            }
            val cmp = when (key) {
                "name" -> compareNatural(items[a].name, items[b].name)
                "size" -> items[a].sizeBytes.compareTo(items[b].sizeBytes)
                else -> items[a].modified.compareTo(items[b].modified)
            }
            if (asc) cmp else -cmp
        }
        return order.map { items[it] }
    }


    /**
     * 首页文件夹卡按当前 Tab 的排序偏好排。
     *
     * 与 [sortFiles] 同一套口径：名称走自然排序，"第2章" 不会排到 "第10章" 后面。
     */
internal fun AppViewModel.sortedFolders(items: List<FolderCard>, tabKey: String = currentSortTab()): List<FolderCard> {
        if (items.size < 2) return items
        val key = sortKeyFor(tabKey)
        val asc = sortDirFor(tabKey) == "asc"
        val order = items.indices.sortedWith { a, b ->
            val cmp = when (key) {
                "name" -> compareNatural(items[a].name, items[b].name)
                "size" -> items[a].count.compareTo(items[b].count)
                else -> items[a].date.compareTo(items[b].date)
            }
            if (asc) cmp else -cmp
        }
        return order.map { items[it] }
    }


    /** 网络连接卡按名称排序（大小 / 时间无意义时退化为名称）。 */
internal fun AppViewModel.sortedConnections(items: List<NetworkConnection>, tabKey: String = "net"): List<NetworkConnection> {
        val comparator: Comparator<NetworkConnection> = when (sortKeyFor(tabKey)) {
            "size" -> Comparator { x, y -> compareNatural(x.host, y.host) }
            "time" -> Comparator { x, y -> compareNatural(x.protocol, y.protocol) }
            else -> Comparator { x, y -> compareNatural(x.name, y.name) }
        }
        return if (sortDirFor(tabKey) == "asc") items.sortedWith(comparator) else items.sortedWith(comparator.reversed())
    }
