package com.yaoahos.myfilebox.android.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yaoahos.myfilebox.android.data.LocalRepository
import com.yaoahos.myfilebox.core.displayParent
import com.yaoahos.myfilebox.core.FileKinds
import com.yaoahos.myfilebox.core.RecycleItem
import kotlinx.coroutines.delay
import com.yaoahos.myfilebox.core.MODULE_LABEL_LOCAL
import com.yaoahos.myfilebox.core.MODULE_LABEL_NET
import com.yaoahos.myfilebox.core.MODULE_LABEL_SYNO
import com.yaoahos.myfilebox.core.compareNatural

/**
 * 回收站（清单 6）：本地 / 群晖统一风格。
 * - 按钮全图标；支持长按多选 + 全选；
 * - 选择态提供 还原 / 彻底删除 / 查看详情；
 * - 不再提供一键恢复。
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun RecycleScreen(state: MyFileBoxState, vm: AppViewModel) {
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var detailItem by remember { mutableStateOf<RecycleItem?>(null) }
    var sortKey by remember { mutableStateOf("time") }
    var sortDir by remember { mutableStateOf("desc") }
    // 清单 14（3.2.0）：回收站视图与外部浏览同步（外面宫格→回收站宫格）。
    val grid = vm.viewModeFor(state.recycleContext) == "grid"
    val selecting = state.recycleSelecting
    // 只有群晖回收站里的文件夹能进：`#recycle` 保留原路径，文件夹是真实可浏览的目录；
    // 本地回收站的文件夹是一个独立删除单元，内部没有可列的目录结构。
    val canEnter: (RecycleItem) -> Boolean = { item ->
        state.recycleContext == FileContext.SYNO && item.isFolder
    }
    // 回收站有自己的筛选条件（不复用浏览页那份）：这两个字段只在本页生效。
    val filterOn = state.recycleNameFilter.isNotBlank() || state.recycleExtFilter.isNotBlank()
    val visibleItems = remember(state.recycleItems, state.recycleNameFilter, state.recycleExtFilter) {
        vm.recycleVisibleItems()
    }
    val sortedItems = remember(visibleItems, sortKey, sortDir) {
        val sorted = when (sortKey) {
            "name" -> visibleItems.sortedWith(Comparator { a, b -> compareNatural(a.name, b.name) })
            "size" -> visibleItems.sortedBy { it.sizeBytes }
            else -> visibleItems.sortedBy { it.deletedAt }
        }
        if (sortDir == "desc") sorted.reversed() else sorted
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        // 标题、自动清理筛选和列表放进同一个滚动容器：
        // 整页（包括标题区）都能下拉刷新，不再只有下半屏列表能拉。
        AppPullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { vm.refreshRecycle() },
            modifier = Modifier.fillMaxSize()
        ) {
            val header: @Composable () -> Unit = {
                // 稳定状态栏高度：避免启动外部应用时 insets 抖动导致整页跳一下。
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = rememberStableStatusBarTop())
                        .padding(horizontal = 14.dp)
                ) {
                    Row(
                        // 与浏览页**完全同一套标题栏结构**：返回按钮 + 一个 weight(1f) 的
                        // Column（标题 24dp + 面包屑 20dp = 44dp）。
                        //
                        // 早先这里是 48dp 单行标题，面包屑另起一行挂在下面——
                        // 全应用只有回收站是「标题 / 面包屑两行分离」，面包屑因此比
                        // 浏览页低一整行（用户原话：面包屑太靠下，要与标题在同一栏）。
                        // 现在行高、内边距、字号、面包屑行高、标题离箭头的间距五项与浏览页对齐，
                        // 从浏览页进回收站时标题与面包屑逐像素不动。
                        //
                        // **不能在这里再写 `.padding(top = 8.dp)`**：Modifier 顺序是
                        // 「先 height 再 padding」时，44dp 里还要再扣掉 8dp，
                        // 内容只剩 36dp < 标题 24 + 面包屑 20，第二行会被裁掉半截。
                        // 浏览页同样没有这层顶部内边距，去掉才是真的对齐。
                        Modifier.fillMaxWidth().height(44.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircleBackButton(
                            onClick = {
                                when {
                                    // 选择态先退出选择，不关页面。
                                    selecting -> vm.clearRecycleSelection()
                                    // 钻在 #recycle 子目录里时，返回先回上一层，而不是直接关掉回收站。
                                    state.recycleDir.isNotBlank() -> vm.backRecycleFolder()
                                    else -> vm.closeRecycle()
                                }
                            },
                            label = if (selecting) "退出选择" else "返回",
                            icon = if (selecting) Icons.Outlined.Close else Icons.Outlined.ArrowBack
                        )
                        // 与浏览页一致：标题离箭头 11dp（14+40+11=65dp 同一条竖线）。
                        Column(Modifier.weight(1f).padding(start = 11.dp)) {
                            Text(
                                if (selecting) "已选择 ${state.recycleSelected.size} 项" else "回收",
                                // 19sp + 24sp 行高：与浏览页 / 搜索页 / 传输页的选择态标题
                                // 同一口径。中文与含数字字形的默认行高不同，不写死会差 2~4px。
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 24.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            // 面包屑与浏览页**同一行高（固定 20dp）、同一组件、同一字号**，
                            // 就放在标题下面第二行——现在全应用所有列表页都是这一套。
                            // 第二段写「回收」而不是「回收站」：标题已经是「回收」，
                            // 面包屑再重复两个字，窄屏上会白白挤掉后面那层目录名。
                            run {
                                val moduleLabel = when (state.recycleContext) {
                                    FileContext.LOCAL -> MODULE_LABEL_LOCAL
                                    FileContext.SYNO -> MODULE_LABEL_SYNO
                                    FileContext.NET -> MODULE_LABEL_NET
                                }
                                PathBreadcrumbs(
                                    labels = buildList {
                                        add(moduleLabel)
                                        add("回收")
                                        // 钻进子目录时把层级铺开，否则面包屑对当前所在层没有说明。
                                        val dir = state.recycleDir.trim('/')
                                        if (dir.isNotBlank()) add(dir.substringAfterLast('/'))
                                    },
                                    emphasizeCurrent = false,
                                    chevronSize = 11.dp
                                )
                            }
                        }
                        if (selecting) {
                            SelectionSelectAllButton(
                                // 全选只认筛出来的条目，否则筛选在回收站里等于没用。
                                allSelected = visibleItems.isNotEmpty() &&
                                    state.recycleSelected.containsAll(visibleItems.map { it.trashPath }),
                                onClick = vm::toggleRecycleSelectAll
                            )
                        } else {
                            SortMenuButton(
                                sortKey = sortKey,
                                sortDir = sortDir,
                                onPick = { k, d -> sortKey = k; sortDir = d },
                                showSize = true,
                                enabled = !selecting
                            )
                            // 尺寸必须 40dp：与浏览页 / 搜索页 / 传输页的视图切换按钮同一口径。
                            // 裸 IconButton 带 Material 默认 48dp 最小触控区，会把标题栏的行高
                            // 撑到 48dp，而选择态只有 40dp 的全选按钮——一进选择整条栏矮 8dp，
                            // 列表跟着上移（也就是用户说的「选择时页面跳」）。
                            IconButton(
                                onClick = { vm.toggleViewFor(state.recycleContext) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    if (grid) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                    if (grid) "切换为列表" else "切换为宫格",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            // 筛选 / 传输 / 设置 / 首页 / 清空统一收进「更多」：
                            // 标题行只留排序 + 视图 + 更多，副标题「删除的本地文件会先放到这里」
                            // 才不会被四个图标挤到省略号。
                            HeaderOverflow(
                                vm,
                                favoritesContext = state.recycleContext,
                                hideNavigation = true,
                                showFilter = true,
                                onFilter = { vm.openRecycleFilterDialog() },
                                filterPair = state.recycleNameFilter to state.recycleExtFilter,
                                // 清空是「整个回收站」的破坏性操作：群晖钻进 #recycle 子目录后，
                                // 这一屏只是某一层，清空它既删不干净、又会误清删除单元索引。
                                // 只在汇总层（dir 为空）提供，子目录里靠长按逐项删。
                                clearAction = if (state.recycleItems.isNotEmpty() &&
                                    !(state.recycleContext == FileContext.SYNO && state.recycleDir.isNotBlank())
                                ) ({ confirmEmpty = true }) else null
                            )
                        }
                    }
                    // 标题下方**不再**挂说明行。
                    //
                    // 原先这一行写的是「本地删除的文件 / 群晖删除的文件 / 原位置 · …」，
                    // 前两者是同义反复（页面本身就叫回收站），后者虽有用但只在钻进
                    // #recycle 子目录时才有意义，为它常驻一行不值得——用户明确要求
                    // 「去除回收页顶部标题下方的说明」。需要看原路径时，条目自己的
                    // 副标题里就有（`RecycleItem.originalPath`）。
                    //
                    // 项目数量 + 排序方式：与浏览页同一口径，**两态都显示**。
                    //
                    // 早先这一行在选择态被换成「已选择 N 项」、排序方式整条消失：
                    // 标题已经是「已选择 N 项」，这里再写一遍就是重复；而排序方式一消失，
                    // 整行只剩一段文字、右侧空出半行，退出选择又冒回来——正是用户说的
                    // 「选择时不要隐藏项目数量和排序方式」。现在这一行恒定不变。
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${sortedItems.size} 个项目",
                            fontSize = 12.sp,
                            color = MutedText,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            sortLabel(sortKey, sortDir),
                            fontSize = 12.sp,
                            color = MutedText
                        )
                    }
                    if (filterOn) {
                        ActiveFilterBar(
                            summary = com.yaoahos.myfilebox.android.data.filterSummary(
                                state.recycleNameFilter, state.recycleExtFilter
                            ),
                            onClear = vm::clearRecycleFilters
                        )
                    }
                }
            }
            // 标题区固定（3.9.16）：回收站文件多、已经滑到底部时也能直接返回或改排序。
            Column(Modifier.fillMaxSize()) {
            header()
            Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                sortedItems.isEmpty() && state.recycleLoading -> {
                    // 清单 8（3.2.0）：群晖回收站加载时不再先闪「空」状态。
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                Text(
                                    "正在加载回收站…",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 10.dp)
                                )
                            }
                        }
                }
                sortedItems.isEmpty() -> {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Column(
                                Modifier
                                    .fillParentMaxHeight(0.7f)
                                    .fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    if (filterOn) Icons.Outlined.FilterList else Icons.Outlined.DeleteOutline, null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    // 有东西但被筛没了，不能写「回收站是空的」——那会让用户以为文件被彻底删了。
                                    // 钻在子目录里时同理：空的是这一层，不是整个回收站。
                                    when {
                                        filterOn -> "没有匹配的项目"
                                        state.recycleDir.isNotBlank() -> "这个文件夹是空的"
                                        else -> "回收站是空的"
                                    },
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(top = 10.dp)
                                )
                                // 不再挂第二行解释：标题已经说清状态了。
                                // （「删除的文件会先放到这里」「点左上角返回上一层」都是可推断的操作提示。）
                                if (filterOn) {
                                    TextButton(onClick = vm::clearRecycleFilters) {
                                        Text("清除筛选", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                grid -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        // 左右 16dp / 顶部 8dp：与浏览页、搜索页同一口径。
                        // 之前这里只有 bottom，内容直接贴边，比其它页明显更宽。
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 8.dp,
                            bottom = if (selecting) bottomBarClearance() else 24.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(sortedItems, key = { it.trashPath }) { item ->
                            RecycleGridCard(
                                item = item,
                                selected = item.trashPath in state.recycleSelected,
                                selecting = selecting,
                                onClick = {
                                    when {
                                        selecting -> vm.toggleRecycleSelected(item)
                                        canEnter(item) -> vm.openRecycleFolder(item)
                                        else -> detailItem = item
                                    }
                                },
                                onLongClick = { vm.toggleRecycleSelected(item) }
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        // 左右 16dp / 顶部 8dp：与浏览页、搜索页同一口径。
                        // 之前这里只有 bottom，内容直接贴边，比其它页明显更宽。
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 8.dp,
                            bottom = if (selecting) bottomBarClearance() else 24.dp
                        ),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(sortedItems, key = { it.trashPath }) { item ->
                            Column(Modifier.animateItem(
                                            // 默认的 animateItem 是纯 spring：'新手' 一句话里
                                            // 会出现位移过冲，删除一条时相邻行来回弹一下。
                                            // 与全软件「只用时间型缓动」的口径冲突，这里显式给 tween。
                                            fadeInSpec = MotionTokens.FadeIn,
                                            placementSpec = tween(MotionTokens.STATE_ENTER_MS, easing = MotionTokens.Easing)
                                        )) {
                                RecycleRow(
                                    item = item,
                                    localRoot = state.localRoot,
                                    selected = item.trashPath in state.recycleSelected,
                                    selecting = selecting,
                                    onClick = {
                                        when {
                                            selecting -> vm.toggleRecycleSelected(item)
                                            canEnter(item) -> vm.openRecycleFolder(item)
                                            else -> detailItem = item
                                        }
                                    },
                                    onLongClick = { vm.toggleRecycleSelected(item) },
                                    showRestore = state.recycleContext != FileContext.SYNO,
                                    showFolderHint = state.recycleDir.isBlank(),
                                    onRestore = { vm.restoreRecycle(item) },
                                    onDelete = {
                                        detailItem = null
                                        vm.deleteRecycleItems(listOf(item))
                                    }
                                )
                                // 不再画分割线：与全项目一致，列表靠行内留白分组。
                                // 这一处是从旧版移植时漏改的，用户在回收站里仍会看到线。
                                FileListDivider()
                            }
                        }
                    }
                }
            }
            }
            }
        }
    }

    if (selecting) {
        val chosen = vm.recycleSelectedItems()
        // 取消全选后选择态还在，没有选中项时这一栏无处可用：整栏置灰，只留「查看详情」按单选判定。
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
                actions = listOf(
                    SelectionAction(Icons.Outlined.Restore, "还原", enabled = chosen.isNotEmpty()) {
                        vm.restoreRecycleMany(chosen)
                    },
                    SelectionAction(Icons.Outlined.Delete, "彻底删除", enabled = chosen.isNotEmpty(), danger = true) {
                        confirmDelete = true
                    },
                    SelectionAction(Icons.Outlined.Info, "查看详情", enabled = chosen.size == 1) {
                        detailItem = chosen.singleOrNull()
                    }
                ),
                // 与首页底栏 / 群晖内部文件夹完全同一套外边距：
                // 组件本身不再带留白（见 SelectionActionBar 注释），由调用方给。
                // 外层 Box 已经用 contentAlignment 到底，这里不再需要 align。
            )
        }
    }

    if (state.recycleFilterDialogOpen) {
        FilterDialog(
            initialName = state.recycleNameFilter,
            initialExt = state.recycleExtFilter,
            note = "两个条件同时生效，只筛回收站这一页；不区分大小写。只填后缀时只列文件、" +
                "文件夹会一并隐藏，想看文件夹先点「清除」。退出回收站后自动清除。",
            // 关闭只关对话框、不动筛选条件：返回键应当只退这一层（见 closeRecycleFilterDialog）。
            onDismiss = { vm.closeRecycleFilterDialog() },
            onApply = { n, e -> vm.setRecycleFilters(n, e); vm.closeRecycleFilterDialog() },
            onClear = { vm.clearRecycleFilters(); vm.closeRecycleFilterDialog() }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("彻底删除") },
            text = { Text("选中的 ${state.recycleSelected.size} 项将被彻底删除，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteRecycleItems(vm.recycleSelectedItems())
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("清空回收站") },
            text = { Text("回收站中的 ${state.recycleItems.size} 项将被彻底删除，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmpty = false
                    vm.emptyRecycle()
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("取消") } }
        )
    }

    detailItem?.let { item ->
        RecycleDetailDialog(
            item = item,
            // 原路径整行点一下即复制；「已复制」在弹窗内部显示（顶部提示会被弹窗挡住）。
            onCopyPath = { vm.copyToClipboard(item.originalPath, "路径") },
            onRestore = {
                detailItem = null
                vm.restoreRecycle(item)
            },
            onDismiss = { detailItem = null }
        )
    }
}

/** 回收条目列表行：图标 + 名称/日期/大小 + 还原/删除图标按钮。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecycleRow(
    item: RecycleItem,
    localRoot: String,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    /**
     * 折叠后的副标题是否带「父目录 · 时间」。
     *
     * 顶层要带：同名文件散在不同原目录里，只能靠这一行区分归属。
     * 钻进 `#recycle` 子目录后就不用带了——这一层是哪个目录，标题下面已经写明，
     * 每行再重复一遍当前目录名只是噪声。
     */
    showFolderHint: Boolean = true,
    /**
     * 行内是否给「还原」按钮。
     *
     * 群晖回收站一律不给：那里的内容是各共享 `#recycle` 并列出来的，
     * 行内再塞按钮既挤又容易误触，统一走「长按 → 底部操作栏」。
     */
    showRestore: Boolean = true
) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else Color.Transparent)
            .then(
                if (selected) Modifier.border(
                    width = 2.dp,
                    color = primary,
                    shape = RoundedCornerShape(12.dp)
                ) else Modifier
            )
            .hapticCombinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (item.isFolder) {
                FolderGlyph(32)
            } else {
                IconTile(FileKinds.of(item.name), 32)
            }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle, "已选择",
                    tint = primary,
                    modifier = Modifier.align(Alignment.TopEnd).size(16.dp)
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                item.name,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                // 同名文件只看名字分不清，补一行原位置（回收站里最常被问的就是「这是从哪删的」）。
                // 认领回来的孤儿没有原路径，不能拿 root 去猜，直接说明不知道。
                if (showFolderHint) {
                    (if (item.originalPath.isBlank()) "原位置未知" else displayParent(item.originalPath, localRoot)) +
                        " · " + LocalRepository.formatStamp(item.deletedAt)
                } else {
                    LocalRepository.formatStamp(item.deletedAt)
                },
                fontSize = 10.sp,
                lineHeight = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (item.isFolder) {
                    if (item.childCount > 0) "${item.childCount} 项" else "文件夹"
                } else formatBytes(item.sizeBytes),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!selecting && showRestore) {
            // 本地回收站保留行内「还原」（条目就是删除单元，一键还原最省事）；
            // 群晖回收站不给——见 [showRestore]。
            IconButton(onClick = onRestore, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Outlined.Restore, "还原", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 回收条目宫格卡。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecycleGridCard(
    item: RecycleItem,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else Color.Transparent)
            .then(
                if (selected) Modifier.border(2.dp, primary, shape) else Modifier
            )
            .hapticCombinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            if (item.isFolder) {
                FolderGlyph(36)
            } else {
                IconTile(FileKinds.of(item.name), 36)
            }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle, "已选择", tint = primary,
                    modifier = Modifier.align(Alignment.TopEnd).size(16.dp)
                )
            }
        }
        Text(
            item.name,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp)
        )
        Text(
            LocalRepository.formatStamp(item.deletedAt),
            fontSize = 9.sp,
            lineHeight = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            if (item.isFolder) {
                // 清单 14a：本地回收站文件夹显示数量，群晖不显示。
                if (item.childCount > 0) "${item.childCount} 项" else "文件夹"
            } else formatBytes(item.sizeBytes),
            fontSize = 9.sp,
            lineHeight = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 回收条目详情（清单 6：查看详情）：信息 + 还原按钮。 */
@Composable
private fun RecycleDetailDialog(
    item: RecycleItem,
    onCopyPath: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    // 复制反馈留在弹窗内：AlertDialog 是独立窗口，页面顶部提示条会在弹窗下方看不见。
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("回收详情", fontWeight = FontWeight.Bold)
                if (copied) {
                    Text(
                        "已复制",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailLine("名称", item.name)
                DetailLine("类型", if (item.isFolder) "文件夹" else "文件")
                DetailLine("大小", if (item.isFolder) "—" else formatBytes(item.sizeBytes))
                DetailLine("删除时间", LocalRepository.formatFull(item.deletedAt))
                // 认领回来的孤儿没有原路径：还原会放到下载目录，这里如实说明，
                // 别显示一个空行让人以为信息丢了。
                if (item.originalPath.isBlank()) {
                    DetailLine("原位置", "未知（还原时放到下载目录）")
                } else {
                    DetailLine("原位置", item.originalPath, onClick = {
                        onCopyPath()
                        copied = true
                    })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRestore) {
                Icon(Icons.Outlined.Restore, null, modifier = Modifier.size(16.dp))
                Text("还原", modifier = Modifier.padding(start = 4.dp))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun DetailLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick) else Modifier)
    ) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(64.dp))
        Text(value, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatBytes(bytes: Long): String =
    com.yaoahos.myfilebox.core.FileSizeFormat.format(bytes)
