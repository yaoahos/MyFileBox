package com.yaoahos.myfilebox.android.ui

import com.yaoahos.myfilebox.core.MODULE_LABEL_LOCAL
import com.yaoahos.myfilebox.core.MODULE_LABEL_NET
import com.yaoahos.myfilebox.core.MODULE_LABEL_SYNO

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.activity.compose.BackHandler
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 目录选择里的 produceState 首帧就是 `value = null` 后返回，lint 判成「从不赋值」。
@Suppress("ProduceStateDoesNotAssignValue")
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(state: MyFileBoxState, vm: AppViewModel) {
    val search = state.search ?: return
    var folderDialog by remember { mutableStateOf(false) }
    var extDialog by remember { mutableStateOf(false) }
    var extText by remember(search.ext) { mutableStateOf(search.ext) }
    // 位置选择器：从第一层开始逐级进入，直到任意深层文件夹。
    var pickerCurrent by remember { mutableStateOf<Destination?>(null) }
    var pickerStack by remember { mutableStateOf<List<Destination>>(emptyList()) }
    // 统一文件树的「先选中、后确认」交互：圆圈只标记，底部「选择」才写入。
    var pendingFolder by remember { mutableStateOf("") }
    var pendingLabel by remember { mutableStateOf("") }

    // key 必须与 searchResults 实际读取的字段一一对应：
    //   submittedQuery / localSearchResults / searchIndexSyno / searchIndexNet / connections。
    // 以前这里挂的是 localFiles（首页全盘快照）与 netFiles，而过滤读的是别的字段，
    // 结果异步回来时 key 不变，列表就一直不刷新，得再敲一个字才出来。
    //
    // 现在挂 `submittedQuery`（已提交的关键词）而不是输入框的草稿：
    // 打字期间 key 不变 → 结果表不重算 → 不会出现「没点搜索结果却变了」。
    val results = remember(
        search.submittedQuery,
        search.folder,
        search.ext,
        search.ctx,
        state.localSearchResults,
        state.shares,
        state.searchIndexSyno,
        state.searchIndexNet,
        state.connections
    ) {
        vm.searchResults(search)
    }
    // busy 只看**真实在跑的任务**：
    // - localSearchRunning：本地磁盘遍历；
    // - searchIndexing：群晖服务端搜索 / 网络索引（同一个标记）。
    //
    // 不再把「输入与 debounce 后的值不同」算作搜索中：现在搜索由按钮显式发起，
    // 用户打字期间什么都没在跑——旧判定会让界面在每次击键后转圈 160ms，
    // 又和「建立索引」的文案叠在一起，看起来像「同时在做两件事」。
    val busy = state.localSearchRunning || state.searchIndexing
    val folderLabel = search.folderLabel.ifBlank { "所有位置" }
    // 搜索结果排序：默认按修改时间倒序（最近动过的先看到），可切名称 / 大小。
    var sortKey by remember { mutableStateOf("time") }
    var sortDir by remember { mutableStateOf("desc") }
    // **搜索结果不把目录前置**（foldersFirst = false）：目录平等到文件里按字段排。
    //
    // 服务端搜索是分批到达的，NAS 往往先扫到目录、后扫到文件；目录恒前置的话，
    // 每一批文件都只能追加在所有目录之后，看起来就是「先出文件夹，
    // 十秒后才出文件」。平等排序后文件一到就落到它该在的位置。
    val ordered = remember(results, sortKey, sortDir) {
        vm.sortFiles(results, sortKey, sortDir, foldersFirst = false)
    }
    // 多选：结果不在 browser.items 里，勾选单独存在 state.searchSelected（键 = 路径 + 名称）。
    val selecting = state.searchSelecting
    val allSelected = ordered.isNotEmpty() &&
        state.searchSelected.containsAll(ordered.map { vm.searchKeyOf(it) })
    var showMore by remember { mutableStateOf(false) }
    // **页面本体不注册 BackHandler**：系统返回与左边缘侧滑统一走 AppRoot 的 performBack，
    // 层级只在那一处定义（选择态 → 筛选 → 关页面）。见 BrowserScreen 同类注释。
    // 唯一的例外是下面「选择搜索位置」对话框内部的层级返回——它属于对话框自己的作用域。
    val searchFilterOn = search.folder != "all" || search.ext.isNotBlank()
    // 回车提交后收键盘（见下面 keyboardActions 的注释）。
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    // 与其它文件列表页统一：整页下拉刷新。
    // 搜索页的下拉语义不是「重拉当前目录」，而是「重算搜索结果」：本地重新遍历一遍，
    // 远端强制重建索引——这正是用户遇到「新增的文件搜不到」时该有的动作。
    // 旧实现挂的是 vm::refresh（重拉首页数据），对搜索结果没有任何影响。
    AppPullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = vm::rebuildSearchIndex,
        modifier = Modifier.fillMaxSize()
    ) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // 稳定的状态栏高度：点文件启动外部应用时 insets 会抖小，整页会跳一下。
            .padding(top = rememberStableStatusBarTop())
            .imePadding()
            .pullRefreshArea()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleBackButton(
                onClick = { if (selecting) vm.clearSearchSelection() else vm.closeSearch() },
                label = if (selecting) "退出选择" else "返回",
                icon = if (selecting) Icons.Outlined.Close else Icons.Outlined.ArrowBack
            )
            // **输入框在选择态也保留**（只读），不再被「已选择 N 项」替换。
            //
            // 替换的代价有三样：这一行高度在 56 / 40 之间跳、下面的位置与后缀筛选
            // 整行消失、用户刚看的位置信息被抹掉。用户明确要求「选择时能不消失就不消失」，
            // 所以选择态只把输入框设为不可编辑，其余保持原样。
            //
            // 右侧的「搜索」文字按钮已移除，输入框直接撑满到右上角操作区之前：
            // 一个 12sp 的文字按钮固定占掉约 56dp 宽度，而回车（ImeAction.Search）
            // 已经能提交，多这个按钮只是把输入区挤窄（用户原话：取消搜索框右侧的
            // 搜索按钮，空出来的位置拉长搜索框填补，改为回车搜索）。
            OutlinedTextField(
                value = search.query,
                onValueChange = vm::updateSearchQuery,
                enabled = !selecting,
                modifier = Modifier.weight(1f).padding(start = 8.dp).imePadding(),
                placeholder = {
                    Text(
                        when (search.ctx) {
                            FileContext.LOCAL -> "搜索本地文件"
                            FileContext.SYNO -> "搜索群晖文件"
                            FileContext.NET -> "搜索网络文件"
                        },
                        fontSize = 12.sp
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = dialogFieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = androidx.compose.ui.text.input.ImeAction.Search
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                    onSearch = {
                        // 回车是唯一的手动提交入口，键盘要一起收掉：
                        // 不收的话结果列表被键盘压掉半屏，用户会以为「回车没搜」。
                        vm.submitSearch()
                        keyboard?.hide()
                    }
                ),
                leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(17.dp)) },
                trailingIcon = {
                    if (search.query.isNotEmpty() && !selecting) {
                        IconButton(onClick = { vm.updateSearchQuery("") }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Outlined.Close, "清除", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            )
            // 选择态下这里换成「全选」，替换掉「更多」——与浏览页 / 回收站 / 传输页
            // 的右上角行为一致：普通态是页面级操作（更多），选择态只留全选一个入口。
            //
            // 早先全选占的是「搜索」按钮的位置、而「更多」仍然并排在右侧：
            // 于是搜索页在选择态有**两个**右上角图标，其它页只有一个，风格不统一。
            // 现在两个分支都只占一个 40dp 位置，切换时这一行逐像素不动。
            if (selecting) {
                SelectionSelectAllButton(
                    allSelected = allSelected,
                    onClick = {
                        vm.setSearchSelection(ordered.map { vm.searchKeyOf(it) }.toSet())
                    }
                )
            } else {
                HeaderOverflow(vm, search.ctx)
            }
        }

        // 位置 / 后缀**两态都显示**，选择态只置灰不可点。
        //
        // 之前选择态整行隐藏：它会清空勾选没错，但代价是页面上少一整行，
        // 进入/退出选择时下面的结果列表跟着上下跳。现在改成禁用，
        // 既不会误改筛选，也不会有任何位移。
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            FilterChip(
                selected = search.folder != "all",
                enabled = !selecting,
                onClick = {
                    pickerCurrent = null
                    pickerStack = emptyList()
                    pendingFolder = search.folder
                    pendingLabel = folderLabel
                    folderDialog = true
                },
                label = { Text(folderLabel, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Outlined.Folder, null, modifier = Modifier.size(14.dp)) }
            )
            FilterChip(
                selected = search.ext.isNotBlank(),
                enabled = !selecting,
                onClick = { extText = search.ext; extDialog = true },
                label = {
                    val extChips = search.ext.split(',', '，', ' ')
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .joinToString(" / ") { "." + it.removePrefix(".") }
                    Text(
                        if (search.ext.isBlank()) "后缀" else "后缀 $extChips",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
            Spacer(Modifier.weight(1f))
            // 排序放在这一行：顶栏已经有搜索框 + 取消 + 更多，再塞一个图标会把输入框挤没。
            SortMenuButton(
                sortKey = sortKey,
                sortDir = sortDir,
                onPick = { k, d ->
                    // 换字段时用该字段自然的初始方向：名称从小到大、时间 / 大小从新（大）到旧（小）。
                    // 直接沿用上一个字段的方向，会出现「按名称」却是从 Z 到 A 的反直觉结果。
                    if (k == sortKey) {
                        sortDir = d
                    } else {
                        sortKey = k
                        sortDir = if (k == "name") "asc" else "desc"
                    }
                },
                showSize = true,
                // 选择态下不换排序：勾到一半重排会让勾选位置跳走。
                enabled = !selecting
            )
        }

        // 结果计数：一句话，不再附「位置 / 后缀 / 已扫多少项」这些覆盖范围说明。
        // 位置与后缀本来就以筛选 chip 的形式摆在上面，再复述一遍只是噪音
        //（用户原话：去掉搜索页的各种操作提示）。诊断块同样去掉——
        // 那是排查期的手段，参数问题修完后只剩噪音。
        when {
            // 选择态在这一行报选中数：替换的是一行 12sp 纯文字，高度不变，
            // 所以「已选择 N 项」有地方显示，又不占用顶栏、不引起跳动。
            selecting -> Text(
                "已选择 ${state.searchSelected.size} 项",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)
            )
            // 有结果、但服务端还在搜：进度与结果**同时**说明。
            //
            // 只报「正在由群晖搜索…」会把已经能看到的结果否掉；只报「找到 N 个」
            // 又等于宣布搜索完成，而后面还会有批次追加进来——这正是用户说的
            // 「显示搜索完成，过一会又刷新出几条」。
            busy && results.isNotEmpty() -> Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(
                    "已找到 ${results.size} 个，仍在搜索…",
                    fontSize = 12.sp,
                    color = MutedText,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            busy -> Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    if (search.ctx == FileContext.SYNO) "正在由群晖搜索…" else "正在搜索…",
                    fontSize = 12.sp,
                    color = MutedText,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            // 还没提交过搜索时什么都不显示：不给「点搜索开始」这类操作提示。
            !search.hasSubmitted -> Spacer(Modifier.height(0.dp))
            else -> Text(
                "找到 ${results.size} 个项目",
                fontSize = 12.sp,
                color = MutedText,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)
            )
        }

        if (results.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(top = 60.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(38.dp))
                Text(
                    when {
                        busy -> "搜索中…"
                        // 还没提交过：不可能是「没找到」，只是还没开始。
                        !search.hasSubmitted -> "还没有搜索"
                        search.submittedQuery.isBlank() && search.ext.isBlank() ->
                            "输入关键词或选择后缀开始搜索"
                        // 只有这条是「功能不可用」的原因说明，保留：它不是操作引导，
                        // 而是解释「为什么搜不到」，用户按它去授权才能真正解决。
                        search.ctx == FileContext.LOCAL && !state.localAccess ->
                            "需要「所有文件访问」权限才能搜到全部文件"
                        else -> "没有找到匹配的文件或文件夹"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 4.dp,
                    // 选择态的操作栏是浮层，列表底部要留出它的高度，否则最后一行被压住；
                    // 非选择态这一页没有底栏，只要 24dp 常规收尾。
                    bottom = if (selecting) bottomBarClearance() else 24.dp
                )
            ) {
                itemsIndexed(
                    ordered,
                    key = { _, file -> vm.searchKeyOf(file) }
                ) { index, file ->
                    // 搜索结果不再是「每行一张独立圆角卡片」。
                    //
                    // 之前每行各自 `background(surface, 圆角)`，相邻两行的圆角之间会露出
                    // 页面底色，形成一串细缝——用户看到的就是「搜索列表还有分割线」。
                    // 现在整块结果是**一张连续卡片**：只有首尾两端有圆角，中间矩形相接，
                    // 视觉上是一条干净的列表，靠行内留白分组（与其它页口径一致）。
                    val shape = when {
                        ordered.size == 1 -> RoundedCornerShape(20.dp)
                        index == 0 -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                        index == ordered.lastIndex -> RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                        else -> RectangleShape
                    }
                    Column(
                        // 先 clip 再 background：整块结果卡是圆角的，而行内的按压高亮
                        // 是一整块矩形（行本身用 RectangleShape，行与行之间不该有缝）。
                        // 不加 clip 时，按下首行 / 末行会让高亮盖住卡片的圆角、
                        // 在四角露出直角（与设置页分区卡是同一个问题）。
                        Modifier.fillMaxWidth()
                            .clip(shape)
                            .background(MaterialTheme.colorScheme.surface, shape)
                    ) {
                        FileRow(
                            file,
                            selected = vm.searchKeyOf(file) in state.searchSelected,
                            selecting = selecting,
                            // 不加载缩略图：一次搜索可能几百上千条，每行一次远端请求
                            // 会把首屏和带宽全拖垮（DS file 的搜索结果同样只用类型图标）。
                            thumbs = false,
                            onLongClick = { vm.toggleSearchSelected(file) },
                            // 副标题：**文件**给「修改时间 · 大小」，不再显示所在文件夹名
                            //（原先那一段长目录名会把时间和大小全挤出去，还要额外做截断）。
                            // **文件夹**的大小本就是空串，于是这里自然只剩时间——保持原样不动。
                            subtitle = listOf(file.timeLabel, file.sizeLabel)
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            // 主标题保持原样：用户要截的是副标题里的小字文件夹名，不是文件名。
                            // 文件夹点它就是进目录，不需要「更多」入口；
                            // 文件的操作收在选择态底栏的「更多」里（见下方 SelectionMoreSheet）。
                            onMore = null,
                            // 关掉行自身的 12dp 圆角裁剪：搜索结果是「一整块连续卡片」，
                            // 每行再各自圆角就会在行与行之间露出底色，看着像一条条分割线。
                            // 圆角交给外层容器（首行上两角、末行下两角）。
                            rowShape = RectangleShape,
                        ) {
                            // 选择态下点一行 = 继续勾选；否则才是打开。
                            if (selecting) vm.toggleSearchSelected(file) else vm.openSearchResult(file)
                        }
                    }
                }
            }
        }
    }
    }

    if (selecting) {
        val chosen = ordered.filter { vm.searchKeyOf(it) in state.searchSelected }
        val hasChosen = chosen.isNotEmpty()
        // 选择栏必须放在一个有 BoxScope 的容器里才能 `align(BottomCenter)`：
        // 这三个页面（回收站 / 搜索 / 传输）的根容器是 Column 或 pullRefresh 的
        // BoxScope，但在 `if (selecting)` 分支里已经出了那个作用域，`align` 无处可依。
        // 这里补一个定位层，结构与浏览页（基准）等价：都是 Box + align(BottomCenter)。
        // 不再多套一层全屏 Box：那层节点每次切换选择态都参与测量，
        // 是页面「跳一下」的来源之一。直接调用，组件内部自己贴底 + 给留白。
                // 定位层：这一栏是覆盖页的浮层，必须自己钉在屏幕底部。
        // 直接调用时它是宿主 Box 的第一个子元素，会默认落在左上角——
        // 真机上「选择后操作栏跑到顶部」就是这么来的。
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            SelectionActionBar(
                actions = buildList {
                    // 搜索结果的「复制 / 移动」走暂存剪贴板：用户接着退出去选目标文件夹粘贴。
                    add(SelectionAction(Icons.Outlined.ContentCopy, "复制", enabled = hasChosen) {
                        vm.stageClipboard(TransferMode.COPY, chosen, search.ctx)
                    })
                    add(SelectionAction(Icons.Outlined.DriveFileMove, "移动", enabled = hasChosen) {
                        vm.stageClipboard(TransferMode.MOVE, chosen, search.ctx)
                    })
                    add(SelectionAction(Icons.Outlined.Delete, "删除", enabled = hasChosen, danger = true) {
                        vm.deleteSearchEntries(chosen)
                    })
                    add(SelectionAction(Icons.Outlined.MoreHoriz, "更多", enabled = hasChosen) { showMore = true })
                },
                // 外层 Box 已用 contentAlignment 压到底，内层不再需要 align；
                // 外边距由调用方给（组件本身不含留白，见 SelectionActionBar 注释）。
            )
        }
    }

    if (showMore) {
        val chosen = ordered.filter { vm.searchKeyOf(it) in state.searchSelected }
        val actions = buildList {
            when (search.ctx) {
                FileContext.LOCAL -> {
                    add(SelectionAction(Icons.Outlined.Upload, "上传", enabled = vm.hasRemoteTarget()) {
                        showMore = false
                        vm.startTransfer(TransferMode.UPLOAD, chosen, FileContext.LOCAL)
                    })
                    add(SelectionAction(Icons.Outlined.Share, "分享", enabled = chosen.any { !it.isFolder }) {
                        showMore = false
                        vm.shareFiles(chosen)
                    })
                    add(SelectionAction(Icons.Outlined.StarBorder, "收藏") {
                        showMore = false
                        vm.favoriteEntries(chosen, fromSearch = true)
                    })
                }
                FileContext.SYNO -> {
                    add(SelectionAction(Icons.Outlined.Download, "下载") {
                        showMore = false
                        vm.startTransfer(TransferMode.DOWNLOAD, chosen, FileContext.SYNO)
                    })
                    add(SelectionAction(Icons.Outlined.StarBorder, "收藏") {
                        showMore = false
                        vm.favoriteEntries(chosen, fromSearch = true)
                    })
                }
                // 网络位置的搜索结果横跨多个连接，下载要先知道具体连哪个，
                // 这里不提供（否则只会得到一句「下载失败」）；删除走 deleteSearchEntries 自己判连接。
                FileContext.NET -> Unit
            }
            add(SelectionAction(Icons.Outlined.Info, "查看详情", enabled = chosen.size == 1) {
                showMore = false
                chosen.singleOrNull()?.let(vm::showDetail)
            })
            // 「在文件夹中显示」：选中单个文件时，进到它所在的目录看看同目录还有什么。
            // 只对单个文件开放——多选时没有唯一的「那个文件夹」，文件夹本身点一下就能进。
            val singleFile = chosen.singleOrNull()?.takeIf { !it.isFolder }
            add(SelectionAction(Icons.Outlined.FolderOpen, "在文件夹中显示", enabled = singleFile != null) {
                showMore = false
                singleFile?.let { vm.openSearchResultFolder(it) }
            })
        }
        SelectionMoreSheet(actions = actions, onDismiss = { showMore = false })
    }

    if (folderDialog) {
        val current = pickerCurrent
        val children by produceState<List<Destination>?>(initialValue = null, current) {
            value = null
            value = current?.let { vm.childDirectories(it) }
        }
        val atTop = pickerStack.isEmpty()
        AlertDialog(
            onDismissRequest = { folderDialog = false },
            // **选择器内部的「退一层」由它自己负责。**
            //
            // 这不算违反「页面返回只有一个决策点」：对话框是一个独立的返回作用域，
            // 页面层的 performBack 看不到它内部的栈。钻进了子目录再按返回，
            // 用户期望的是回到上一级目录，而不是整个选择器消失
            //（原话：进入筛选和搜索内容后，退出时也应该按顺序退出）。
            //
            // 注册位置必须在对话框内容的 @Composable 作用域里（AlertDialog 的参数位
            // 不是 composable 作用域，写在那里会编译失败）。对话框自身会先消费返回
            // 事件，所以这条只在「还能再退一层」时启用：栈非空退一层，栈空交给 Dialog 关闭。
            title = { Text("选择搜索位置", fontWeight = FontWeight.Bold) },
            text = {
                BackHandler(enabled = !atTop) {
                    pickerCurrent = pickerStack.last()
                    pickerStack = pickerStack.dropLast(1)
                }
                Column(Modifier.fillMaxWidth()) {
                    // 面包屑（清单 12/19）：点哪层回哪层；无「上一级」。
                    val crumbs = buildList {
                        // 第一层是**当前搜索端**的模块名，不能写死「本地文件」：
                        // 在群晖 / 网络搜索页里写死本地，面包屑会把用户选的位置标成
                        // 另一端的名字，看起来像「怎么都选不到群晖的目录」。
                        add(
                            null to when (search.ctx) {
                                FileContext.LOCAL -> MODULE_LABEL_LOCAL
                                FileContext.SYNO -> MODULE_LABEL_SYNO
                                FileContext.NET -> MODULE_LABEL_NET
                            }
                        )
                        pickerStack.forEach { add(it to it.label) }
                        current?.let { add(it to it.label) }
                    }
                    PathBreadcrumbs(
                        labels = crumbs.map { it.second },
                        modifier = Modifier.padding(bottom = 6.dp),
                        onCrumbClick = { index ->
                            pickerStack = if (index == 0) emptyList() else pickerStack.take(index - 1)
                            pickerCurrent = crumbs[index].first
                        }
                    )
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        if (current == null && search.ctx != FileContext.NET) {
                            // 「所有位置」只在第一层出现，且**网络端不提供**：
                            // SMB / FTP / WebDAV 没有服务端搜索，多连接并搜要同时遍历
                            // 好几台设备，耗时成倍、还可能因为其中一台超时把整次搜索拖死。
                            // 网络端固定只搜一个连接，由下面的候选列表直接选。
                            // 本地 / 群晖保留「所有位置」：本地是一次磁盘遍历，群晖由 NAS
                            // 自己搜，跨多个根的成本都可以接受。
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { pendingFolder = "all"; pendingLabel = "所有位置" }
                                    .padding(vertical = 6.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Text("所有位置", fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
                                RadioButton(
                                    selected = pendingFolder == "all",
                                    onClick = { pendingFolder = "all"; pendingLabel = "所有位置" },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        // 根目录候选要真去列一次 /sdcard：放在组合里会被每次重组（改选中项、
                        // 滚动、主题变化）重复触发，等于反复读盘。按输入记住结果即可。
                        val rows = if (current == null) {
                            remember(search.ctx, state.localRoot, state.shares, state.connections) {
                                vm.searchRootDestinations(search.ctx)
                            }
                        } else (children ?: emptyList())
                        if (children == null && current != null) {
                            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            }
                        } else if (rows.isEmpty()) {
                            Text(
                                // 进入某个文件夹后没子文件夹就是空目录（清单 2），
                                // 不能提示「未读取到共享文件夹」，那会被误以为连接失败。
                                when {
                                    current != null -> "这个文件夹里没有子文件夹"
                                    search.ctx == FileContext.SYNO -> "尚未读取到群晖共享文件夹，请先登录 NAS 或下拉刷新后再试。"
                                    search.ctx == FileContext.NET -> "还没有添加网络位置，请先在「网络文件」里添加连接。"
                                    else -> "这个文件夹里没有子文件夹"
                                },
                                fontSize = 12.sp,
                                color = MutedText,
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp)
                            )
                        } else {
                            rows.forEach { dest ->
                                val value = vm.searchFolderValueOf(dest, atTop)
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            pickerStack = pickerStack + listOfNotNull(current)
                                            pickerCurrent = dest
                                            // 进入目录时自动勾选该目录，未手动勾选时默认就是当前目录。
                                            pendingFolder = value
                                            pendingLabel = dest.label
                                        }
                                        .padding(vertical = 6.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.Folder, null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                        Text(dest.label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(dest.meta, fontSize = 12.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    RadioButton(
                                        selected = pendingFolder == value,
                                        onClick = { pendingFolder = value; pendingLabel = dest.label },
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "点文件夹进入下一层，点圆圈选中后点「选择」确认",
                        fontSize = 12.sp,
                        color = MutedText,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        // 没勾选任何行时，默认选面包屑中的当前目录。
                        val pick = pendingFolder.ifBlank { pickerCurrent?.let { vm.searchFolderValueOf(it, pickerStack.isEmpty()) } ?: "all" }
                        val pickLabel = pendingLabel.ifBlank { pickerCurrent?.label ?: "所有位置" }
                        vm.setSearchFolder(pick, pickLabel)
                        folderDialog = false
                    }
                ) { Text("选择") }
            },
            dismissButton = { TextButton(onClick = { folderDialog = false }) { Text("取消") } }
        )
    }

    if (extDialog) {
        FormDialog(
            title = "按后缀筛选",
            onDismiss = { extDialog = false },
            spacing = 6.dp,
            confirmButton = {
                Button(
                    onClick = { vm.setSearchExt(extText); extDialog = false },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("应用后缀") }
            },
            dismissButton = {
                TextButton(onClick = { vm.setSearchExt(""); extDialog = false }) { Text("清除") }
            }
        ) {
            Text("输入文件后缀，例如 jpg, png 或 .pdf。", fontSize = 12.sp, color = MutedText)
            OutlinedTextField(
                value = extText,
                onValueChange = { extText = it },
                label = { Text("文件后缀") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = dialogFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            Text("支持逗号或空格分隔多个后缀；留空表示不限。", fontSize = 12.sp, color = MutedText)
        }
    }
}
