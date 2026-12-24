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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import com.yaoahos.myfilebox.core.FileEntry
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
    val recycleLevel = virtualLevelKeyOf(tabKeyOf(state.recycleContext), "recycle")
    val grid = effectiveViewMode(state.prefs, tabOf(state.recycleContext), recycleLevel) == "grid"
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
                        // 下限 44dp、不再钉死：与浏览页同一原因（19sp 标题 + 20dp 面包屑
                        // 实际渲染高度超过 44dp，写死会把面包屑第二行裁掉下半截）。
                        Modifier.fillMaxWidth().heightIn(min = 44.dp),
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
                            icon = if (selecting) Icons.Outlined.Close else Icons.AutoMirrored.Outlined.ArrowBack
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
                                        // 群晖的 recycleDir 形如 /共享/#recycle/A/B，要展开
                                        // #recycle 之后的每一段（A、B），不能只取最后一段
                                        // （用户 2026-12-17：进入 A/B 后只显示 B，没有 A）。
                                        val dir = state.recycleDir.trim('/')
                                        if (dir.isNotBlank()) {
                                            val afterBin = dir.substringAfter("/#recycle", "")
                                            val segments = afterBin.trim('/').split('/').filter { it.isNotBlank() }
                                            if (segments.isNotEmpty()) addAll(segments)
                                            else if (afterBin.isEmpty() && !dir.contains("/#recycle")) {
                                                add(dir.substringAfterLast('/'))
                                            }
                                        }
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
                                onClick = { vm.toggleRecycleView(state.recycleContext) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    if (grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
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
                        // 列数按屏宽自适应（手机 4 列、平板 5~7 列）。
                        columns = mediaGridColumns(),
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
                        gridItems(sortedItems, key = { it.trashPath }) { item ->
                            RecycleGridCard(
                                item = item,
                                selected = item.trashPath in state.recycleSelected,
                                selecting = selecting,
                                showFolderCount = state.recycleContext != FileContext.SYNO,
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
                    // 列表模式按屏宽自适应：手机单列、平板 2~3 列（见 [listColumns]）。
                    LazyVerticalGrid(
                        // 左右 16dp / 顶部 8dp：与浏览页、搜索页同一口径。
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, top = 8.dp,
                            bottom = if (selecting) bottomBarClearance() else 24.dp
                        ),
                        columns = listColumns(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        gridItems(sortedItems, key = { it.trashPath }) { item ->
                            Column(Modifier.animateItem(
                                            // 默认的 animateItem 是纯 spring：'新手' 一句话里
                                            // 会出现位移过冲，删除一条时相邻行来回弹一下。
                                            // 与全软件「只用时间型缓动」的口径冲突，这里显式给 tween。
                                            fadeInSpec = MotionTokens.FadeIn,
                                            placementSpec = tween(MotionTokens.STATE_ENTER_MS, easing = MotionTokens.Easing)
                                        )) {
                                RecycleRow(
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
                                    onLongClick = { vm.toggleRecycleSelected(item) },
                                    showRestore = state.recycleContext != FileContext.SYNO,
                                    showFolderCount = state.recycleContext != FileContext.SYNO,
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
            note = "名称与后缀同时生效，只筛回收站。",
            // 关闭只关对话框、不动筛选条件：返回键应当只退这一层（见 closeRecycleFilterDialog）。
            onDismiss = { vm.closeRecycleFilterDialog() },
            onApply = { n, e -> vm.setRecycleFilters(n, e); vm.closeRecycleFilterDialog() },
            onClear = { vm.clearRecycleFilters(); vm.closeRecycleFilterDialog() }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("彻底删除", fontWeight = FontWeight.Bold) },
            text = { Text("选中的 ${state.recycleSelected.size} 项将被彻底删除，无法恢复。") },
            confirmButton = {
                DialogTextButton(text = "删除", destructive = true, onClick = {
                    confirmDelete = false
                    vm.deleteRecycleItems(vm.recycleSelectedItems())
                })
            },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmDelete = false }) }
        )
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("清空回收站", fontWeight = FontWeight.Bold) },
            text = { Text("回收站中的 ${state.recycleItems.size} 项将被彻底删除，无法恢复。") },
            confirmButton = {
                DialogTextButton(text = "清空", destructive = true, onClick = {
                    confirmEmpty = false
                    vm.emptyRecycle()
                })
            },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmEmpty = false }) }
        )
    }

    detailItem?.let { item ->
        RecycleDetailDialog(
            item = item,
            showFolderCount = state.recycleContext != FileContext.SYNO,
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
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    /**
     * 行内是否给「还原」按钮。
     *
     * 群晖回收站一律不给：那里的内容是各共享 `#recycle` 并列出来的，
     * 行内再塞按钮既挤又容易误触，统一走「长按 → 底部操作栏」。
     */
    showRestore: Boolean = true,
    /**
     * 文件夹条目是否显示子项数量。
     *
     * 本地回收站文件夹显示「N 项」；群晖回收站不显示数量（用户 2026-12-17），
     * 第三段退回类型标签「文件夹」。
     */
    showFolderCount: Boolean = true
) {
    val primary = MaterialTheme.colorScheme.primary
    // 与文件列表行同一口径的按压亮片：此前只有 hapticCombinedClickable（无波纹），
    // 点下去没有视觉反馈（用户 2026-12-21）。默认 pressFill，圆角跟行形状 12dp。
    val rowInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) selectedRowBackground() else Color.Transparent)
            .then(
                if (selected) Modifier.border(
                    width = 1.5.dp,
                    color = selectedControlOutlineColor(),
                    shape = RoundedCornerShape(12.dp)
                ) else Modifier
            )
            .pressFeedback(rowInteraction, radius = 12.dp)
            .hapticCombinedClickable(
                interactionSource = rowInteraction,
                onClick = onClick, onLongClick = onLongClick
            )
            // 与列表行（FileRow / FolderListRow）同一套内边距：横向 14、纵向 9。
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 与列表行同口径：盒子比图标大一圈，图标统一 [LIST_ICON_DP]（42）。
        // 此前这里是 40 / 32（盒 40、图标 32），比列表行小，切到回收站会明显缩水；
        // 且文件夹与文件都取同一尺寸，不会再错位。
        Box(Modifier.size(LIST_ICON_DP.dp), contentAlignment = Alignment.Center) {
            if (item.isFolder) {
                // 与文件图标同一尺寸（[LIST_ICON_DP]），两者差 1~2dp 就会看出错位。
                FolderGlyph(LIST_ICON_DP)
            } else {
                // 传 file（指向 trashPath）才能出缩略图。回收站条目不是 FileEntry，
                // 用 [thumbEntryOf] 造一个只供解码用的最小条目——否则这里是纯类型图标，
                // 用户看到的就是「回收站里视频和图片没有缩略图」。
                IconTile(FileKinds.of(item.name), LIST_ICON_DP, file = thumbEntryOf(item))
            }
            if (selected) {
                SelectedCheck(modifier = Modifier.align(Alignment.TopEnd).size(17.dp))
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
            // 与列表行（FileRow / FolderListRow）同一套：12sp 单行、顶部 2dp、
            // 分隔符统一 META_SEP（用户 2026-12-17：「回收站保持样式一致」）。
            // 副标题只留「删除时间 · 大小/数量」，不再带原父目录名
            // （用户 2026-12-17：「回收站中列表副标题去除文件夹名称」）。
            val meta = buildList {
                add(LocalRepository.formatStamp(item.deletedAt))
                add(
                    if (item.isFolder) {
                        if (showFolderCount) "${item.childCount} 项" else "文件夹"
                    } else formatBytes(item.sizeBytes)
                )
            }.filter { it.isNotBlank() }.joinToString(META_SEP)
            Text(
                meta,
                fontSize = 12.sp,
                color = MutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (!selecting && showRestore) {
            // 本地回收站保留行内「还原」（条目就是删除单元，一键还原最省事）；
            // 群晖回收站不给——见 [showRestore]。
            // 紧凑 24dp 按钮（图标仍 18dp）：原先 34dp 盒子在 18dp 图标两侧各留 8dp
            // 空白，叠加页面/行的左右留白后右缘空出一大块、标题可用宽度被挤压
            // （用户 2026-12-17）。收窄后图标到屏幕右缘的距离与左侧图标留白对称。
            IconButton(onClick = onRestore, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Outlined.Restore, "还原", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * 把回收站条目转成「只供缩略图解码」的最小 [FileEntry]。
 *
 * 回收站的真实文件在 `trashPath`（`.trash/<随机 id>`），不在 `originalPath`——
 * 后者那份已经被搬走了。缩略图要读的是磁盘上**仍然存在**的那一份，
 * 所以 `path` 必须给 `trashPath`；名称仍用 `item.name`，
 * 因为 `FileThumb` 按扩展名决定解码方式。
 *
 * 只填解码必需的字段，其余留默认：这个条目不会被用于排序、比较或落盘，
 * 造全字段只会误导后续维护者以为它是个完整条目。
 */
private fun thumbEntryOf(item: RecycleItem): FileEntry? {
    if (item.isFolder || item.trashPath.isBlank()) return null
    return FileEntry(
        id = item.trashPath,
        name = item.name,
        kind = FileKinds.of(item.name),
        path = item.trashPath,
        sizeBytes = if (item.sizeBytes > 0) item.sizeBytes else 0L
    )
}


/** 回收条目宫格卡。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecycleGridCard(
    item: RecycleItem,
    selected: Boolean,
    selecting: Boolean,
    showFolderCount: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val primary = MaterialTheme.colorScheme.primary
    // 宫格同样补按压亮片：与文件宫格、网络宫格同口径，圆角跟卡片 10dp。
    val tileInteraction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .clip(shape)
            .background(if (selected) selectedRowBackground() else Color.Transparent)
            .then(
                if (selected) Modifier.border(1.5.dp, selectedControlOutlineColor(), shape) else Modifier
            )
            .pressFeedback(tileInteraction, radius = 10.dp)
            .hapticCombinedClickable(
                interactionSource = tileInteraction,
                onClick = onClick, onLongClick = onLongClick
            )
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 盒子 46dp 与文件格对齐，文件图标 36dp；文件夹图标 36 → 40（用户 2026-12-17：
        // 文件夹图标增大、缩小与标题的空隙，仍与文件格对齐）。
        // FileGrid 曾放大成 56/46/52 再还原，这里只把文件夹 glyph 微调一档。
        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            if (item.isFolder) {
                FolderGlyph(40)
            } else {
                IconTile(FileKinds.of(item.name), 36, file = thumbEntryOf(item))
            }
            if (selected) {
                SelectedCheck(modifier = Modifier.align(Alignment.TopEnd).size(17.dp))
            }
        }
        Text(
            item.name,
            // 按字符断行：宫格很窄，按词断行会出现「一行只有一个词、后面全空」。
            style = wrapAnywhereStyle(fontSize = 11.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Medium,
            // 与其它宫格一致：标题固定 1 行截断（用户 2026-12-17）。
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            // 宫格时间口径：当天只给 HH:mm:ss，更早只给 yyyy/MM/dd（用户 2026-12-17）。
            LocalRepository.formatGridStamp(item.deletedAt),
            fontSize = 9.sp,
            lineHeight = 12.sp,
            color = MutedText,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            if (item.isFolder) {
                // 本地回收站文件夹显示数量；群晖回收站不显示数量（用户 2026-12-17）。
                if (showFolderCount) "${item.childCount} 项" else "文件夹"
            } else formatBytes(item.sizeBytes),
            fontSize = 9.sp,
            lineHeight = 12.sp,
            color = MutedText,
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
    showFolderCount: Boolean = true,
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
                // 大小：文件给字节数；本地文件夹显示子项数量（原先「—」没有信息量）；
                // 群晖回收站文件夹不显示数量，整行隐藏（用户 2026-12-17）。
                if (!item.isFolder || showFolderCount) {
                    DetailLine("大小", if (item.isFolder) "${item.childCount} 项" else formatBytes(item.sizeBytes))
                }
                // 修改时间：文件 / 文件夹原本的 mtime（老条目没有记录时为 0 → 「—」）。
                DetailLine(
                    "修改时间",
                    if (item.modifiedAt > 0) LocalRepository.formatFull(item.modifiedAt) else "—"
                )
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
            // **统一走 DialogTextButton**（用户 2026-12-17 附图指出：回收详情的「还原」
            // 带一个图标、和「关闭」挤在一起，与其它弹窗的按钮完全不是一套）。
            //
            // 之前这里是裸 `TextButton` + 前置 `Icon`：
            //  · TextButton 的 contentPadding 是 24/8dp、最小高度 40dp，
            //    而 DialogTextButton 压到 10/2dp + 32dp —— 同一排按钮高度不一致；
            //  · 图标 + 文字在窄按钮里会撑宽，把两个按钮挤到没有任何间隔。
            // 弹窗里的动作按钮是**文字动作**，图标只会增加噪声，去掉。
            DialogTextButton(text = "还原", recommended = true, onClick = onRestore)
        },
        dismissButton = { DialogTextButton(text = "关闭", onClick = onDismiss) }
    )
}

@Composable
private fun DetailLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    val rowInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .pressFeedback(rowInteraction, radius = 8.dp)
                    .hapticClickable(interactionSource = rowInteraction, onClick = onClick)
                else Modifier
            )
    ) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(64.dp))
        Text(value, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatBytes(bytes: Long): String =
    com.yaoahos.myfilebox.core.FileSizeFormat.format(bytes)
