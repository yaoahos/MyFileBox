package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yaoahos.myfilebox.android.data.LocalRepository
import com.yaoahos.myfilebox.android.TransferNotifications
import com.yaoahos.myfilebox.core.MODULE_LABEL_LOCAL
import com.yaoahos.myfilebox.core.MODULE_LABEL_NET
import com.yaoahos.myfilebox.core.MODULE_LABEL_SYNO
import com.yaoahos.myfilebox.android.ui.theme.semanticColors

private fun transferIcon(mode: TransferMode): ImageVector = when (mode) {
    TransferMode.DOWNLOAD -> Icons.Outlined.Download
    TransferMode.UPLOAD -> Icons.Outlined.Upload
    TransferMode.COPY -> Icons.Outlined.ContentCopy
    TransferMode.MOVE -> Icons.AutoMirrored.Outlined.DriveFileMove
}

private fun transferModeLabel(mode: TransferMode): String = when (mode) {
    TransferMode.DOWNLOAD -> "下载"
    TransferMode.UPLOAD -> "上传"
    TransferMode.COPY -> "复制"
    TransferMode.MOVE -> "移动"
}

/** 操作动词：暂停/恢复按钮按操作类型叫「暂停上传」「恢复下载」等。 */private fun transferVerb(mode: TransferMode): String = when (mode) {
    TransferMode.DOWNLOAD -> "下载"
    TransferMode.UPLOAD -> "上传"
    TransferMode.COPY -> "复制"
    TransferMode.MOVE -> "移动"
}

private fun transferTime(epoch: Long): String =
    if (epoch <= 0L) "刚刚" else LocalRepository.formatWith("MM-dd HH:mm", epoch)

/** 详情里的时间：卡片上的 `MM-dd HH:mm` 会被截断，这里给完整年月日。 */
private fun fullTime(epoch: Long): String =
    if (epoch <= 0L) "—" else LocalRepository.formatWith("yyyy-MM-dd HH:mm", epoch)

/**
 * 长路径 / 长文件名在窄屏上要能完整换行：路径本身没有空格，Compose 默认不会断行。
 * 在分隔符后和长连续段中间插入零宽空格，只影响排版，复制出来的仍是原字符串。
 */
/**
 * 文件明细的显示名：只去掉最外层父文件夹，保留其余层级。
 * child.name 在文件夹下载里是「文件夹名/相对路径」：第一层与卡片标题重复，显示出来
 * 会让用户以为有两层同名文件夹；但更深的子目录是有意义的信息，不能一起截掉。
 * 例：下载 a 文件夹时，a/1.txt → 1.txt，a/b/1.txt → b/1.txt（用户 2026-12-21）。
 * 单文件名（无 /）原样返回，避免把文件名本身当成父目录吞掉。
 */
internal fun childDisplayName(name: String): String {
    val trimmed = name.trimEnd('/')
    val slash = trimmed.indexOf('/')
    return if (slash >= 0) trimmed.substring(slash + 1).ifBlank { trimmed } else trimmed
}


private fun wrapLongPath(value: String): String {
    if (value.length <= 18) return value
    val out = StringBuilder(value.length + 16)
    var run = 0
    value.forEach { ch ->
        out.append(ch)
        run++
        if (ch == '/' || ch == '\\' || run >= 18) {
            out.append('\u200B')
            run = 0
        }
    }
    return out.toString()
}

/**
 * 传输中心：全屏页面（与设置页同款样式），左上角返回箭头，无右上角 X。
 * 进行中 / 记录 两栏样式一致，有内容时列表顶部对齐。
 */
@Composable
fun TransferCenter(state: MyFileBoxState, vm: AppViewModel) {
    var confirmClear by remember { mutableStateOf(false) }
    val visible = vm.transfers.filterNot { it.quiet }
    // 排队中的也算「进行中」：多选传输按条目拆成多条记录，还没轮到的显示「等待中」。
    // 不再分「进行中 / 记录」两栏：用户 2026-12-20 要求全部放在同一列表，
    // 按进行中状态排序区分。transfers 本身新任务在前，stable sort 保留组内顺序。
    fun isActive(s: TransferStatus) = s == TransferStatus.RUNNING || s == TransferStatus.QUEUED ||
        s == TransferStatus.PAUSED
    val running = visible.filter { isActive(it.status) }
    val history = visible.filterNot { isActive(it.status) }
    val shown = visible.sortedByDescending { isActive(it.status) }
    // 多选是传输中心全局的，不按状态分开：跨状态选中的底栏批量操作一起处理。
    val selecting = state.transferSelecting
    val selectedIds = state.transferSelected
    var menuTask by remember { mutableStateOf<TransferTask?>(null) }
    var detailTask by remember { mutableStateOf<TransferTask?>(null) }
    // 目标文件丢失的通知从 VM 来（异步探测结果）：统一弹详情弹窗。
    val detailRequest = state.transferDetailRequest
    LaunchedEffect(detailRequest) {
        if (detailRequest != null) {
            detailTask = vm.transfers.firstOrNull { it.id == detailRequest }
            vm.clearTransferDetailRequest()
        }
    }
    var confirmDeleteFiles by remember { mutableStateOf(false) }
    // 文件夹 / 多选任务单击展开的 id 集合：展开后 inline 显示每个子文件的进度与操作。
    // 展开是纯 UI 瞬时状态，不跨进程重建，用 remember 即可（Set 无 rememberSaveable Saver）。
    var expandedTasks by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 返回由 PageHost 的 BackHandler 统一处理（closeTransferCenter 在 performBack 中）。

    // 全屏页面：与设置页同款（不透明底色 + SubPageHeader 返回箭头）。
    //
    // 顶部间距用稳定的状态栏高度，而不是 statusBarsPadding()：点记录里的文件会启动外部
    // 应用，MIUI 在 Activity 失焦那一瞬把 statusBars insets 算小，直接读 insets 会让整页
    // 上移约 40px、约 0.35 秒后再跳回来——真机录屏实测到的「打开文件界面往上跳」。
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = rememberStableStatusBarTop())
            .imePadding()
    ) {
        val allIds = (running + history).map { it.id }.toSet()
        val allChosen = allIds.isNotEmpty() && selectedIds.containsAll(allIds)
        val selectAllTrailing: (@Composable () -> Unit)? = if (selecting) {
            {
                SelectionSelectAllButton(
                    allSelected = allChosen,
                    onClick = {
                        // 取消全选只清勾选、保持选择态（用户原话：取消全选是清空选择，
                        // 不是退出选择状态）。
                        if (allChosen) vm.deselectAllTransfers()
                        // 已选了几条但没全选时，这一下点的是「全选」，不是清空。
                        else vm.selectAllTransfers(allIds)
                    }
                )
            }
        } else null
        SubPageHeader(
            if (selecting) "已选择 ${selectedIds.size} 项" else "传输",
            // 选择态下返回箭头先退出选择态：这时用户想退的是「选错的那几条」，
            // 不是整个传输页。与文件列表的选择态行为一致。
            if (selecting) vm::clearTransferSelection else vm::closeTransferCenter,
            // 右上角只放一个图标：选择态是全选，普通态是「清空记录」。
            //
            // 「清空记录」原来是「记录」Tab 下方右对齐的文字按钮，占掉一整行高度：
            // 有历史时才出现、清空后又消失，列表就跟着上下跳一次；
            // 而且它是页面级动作，位置该在顶栏而不是列表里。
            // 两者都是 40dp 的 HeaderIcon，切换时行高不变。
            trailing = selectAllTrailing ?: if (history.isNotEmpty()) {
                {
                    HeaderIcon(Icons.Outlined.DeleteSweep, "清空记录") { confirmClear = true }
                }
            } else {
                null
            }
        )

        // 标题下方不再挂说明行。
        //
        // 用户 2026-12-20 要求去除「进行中 / 记录」分栏：全部任务放在同一列表，
        // 按进行中状态排序区分（进行中的排前面，其余按时间倒序），不再需要角标说明。
        if (shown.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight().padding(vertical = 58.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Outlined.CloudUpload,
                    null,
                    tint = MutedText.copy(alpha = 0.55f),
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    "还没有传输任务",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        } else {
            // 有内容时列表靠顶部显示，不垂直居中；行距紧凑。
            LazyColumn(
                Modifier.fillMaxWidth().fillMaxHeight(),
                // 底部必须留出悬浮操作栏的高度：选择态会画一条 62dp 胶囊
                // （外加系统导航栏与 12dp 底距），列表滚到底时最后一张卡片
                // 否则会被它压住一半。这个值是动态的——三键导航比手势导航更高。
                contentPadding = PaddingValues(
                    start = 20.dp, end = 20.dp, top = 6.dp,
                    bottom = if (selecting) 6.dp + bottomBarClearance() else 6.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(shown, key = { _, it -> it.id }) { index, task ->
                    val expandable = task.children.isNotEmpty()
                    TransferTaskCard(
                        task = task,
                        selected = task.id in selectedIds,
                        selecting = selecting,
                        expanded = expandable && task.id in expandedTasks,
                        onClick = {
                            // 选择态：点一下切换勾选，不再打开记录；否则会边选边跳页。
                            if (selecting) {
                                vm.toggleTransferSelected(task.id)
                            } else if (expandable) {
                                // 文件夹 / 多选任务：单击展开或收起，直接看每个子文件的下载情况。
                                expandedTasks = if (task.id in expandedTasks) expandedTasks - task.id
                                else expandedTasks + task.id
                            } else if (task.status == TransferStatus.SUCCESS) {
                                // 单文件完成记录：直接打开产物。
                                vm.openTransferTask(task)
                            } else {
                                // 单文件未完成 / 失败 / 丢失：进详情看状态与失败原因。
                                detailTask = task
                            }
                        },
                        onLongPress = {
                            // 长按进入选择态；已选择时再长按不做任何事，避免重复动作。
                            if (!selecting) vm.toggleTransferSelected(task.id)
                        },
                        onInfo = {
                            // 选择态下「详情」按钮改为打开这条的单条菜单：批量操作覆盖不到
                            // 的项（重新下载 / 单项暂停 / 只看这一条的详情）都在那里，
                            // 否则进入选择态后用户就没有入口做单条操作了。
                            if (selecting) menuTask = task else detailTask = task
                        },
                        onRetryChild = { child -> vm.retryTransferChild(task, child) },
                        onPauseChild = { child -> vm.pauseTransferChild(task, child) },
                        onResumeChild = { child -> vm.resumeTransferChild(task, child) },
                        onPromoteChild = { child -> vm.promoteTransferChild(task, child) }
                    )
                    // 记录之间留出间距：只靠卡片自身的圆角和边框，相邻两张看着仍然黏在一起。
                    if (index != shown.lastIndex) Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    // 选择态的底栏：与文件列表同一套 SelectionActionBar，交互一致。
    //
    // 四个动作按「最常用 → 最危险」从左到右排，删除放最右并标红：
    // 暂停/恢复是最常做的一次性操作，重试只对失败项有意义，删记录清壳，
    // 删文件不可逆。批量不做「打开」，因为每条记录打开的位置各不相同。
    if (selecting) {
        val chosen = visible.filter { it.id in selectedIds }
        val hasChosen = chosen.isNotEmpty()
        val canPause = chosen.any {
            it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED
        }
        val canResume = chosen.any {
            it.status == TransferStatus.PAUSED || it.status == TransferStatus.FAILED
        }
        // 重新下载 / 重新上传：只对终态（完成 / 失败 / 取消 / 丢失）有意义。
        // 正在跑或暂停中的应该走「恢复」，重来一遍等于白费已传的字节。
        val canRestart = chosen.any {
            it.status == TransferStatus.SUCCESS || it.status == TransferStatus.FAILED ||
                it.status == TransferStatus.CANCELLED || it.status == TransferStatus.MISSING
        }
        // 方向决定图标：「重新下载」用刷新箭头、全是上传时用云上传。
        // 标签统一叫「重传」——底栏 5 项等分，每项只有约 60dp 宽，
        // 「重新下载」「重新上传」都会被 `maxLines = 1` 截成省略号，读不出是哪个动作。
        // 图标 + contentDescription 已经能区分方向。
        val allDownload = hasChosen && chosen.all { it.mode == TransferMode.DOWNLOAD }
        val allUpload = hasChosen && chosen.all { it.mode == TransferMode.UPLOAD }
        val restartIcon = if (allUpload) Icons.Outlined.CloudUpload else Icons.Outlined.Refresh
        val restartDesc = when {
            !hasChosen -> "重传"
            allDownload -> "重新下载"
            allUpload -> "重新上传"
            else -> "重新传输"
        }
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
                    add(SelectionAction(Icons.Outlined.Pause, "暂停", enabled = hasChosen && canPause) {
                        vm.pauseSelectedTransfers()
                    })
                    add(SelectionAction(Icons.Outlined.PlayArrow, "恢复", enabled = hasChosen && canResume) {
                        vm.resumeSelectedTransfers()
                    })
                    // 放在恢复之后、删除之前：它是「再传一遍」的正向动作，
                    // 与两个删除动作拉开距离，避免误触。
                    add(SelectionAction(restartIcon, restartDesc, enabled = hasChosen && canRestart) {
                        vm.restartSelectedTransfers()
                    })
                    add(SelectionAction(Icons.Outlined.DeleteSweep, "删记录", enabled = hasChosen) {
                        vm.deleteSelectedTransferRecords()
                    })
                    add(SelectionAction(Icons.Outlined.Delete, "删文件", enabled = hasChosen, danger = true) {
                        confirmDeleteFiles = true
                    })
                },
                // 外层 Box 已用 contentAlignment 压到底，内层不再需要 align；
                // 外边距由调用方给（组件本身不含留白，见 SelectionActionBar 注释）。
            )
        }
        // 返回不在这里处理：系统返回与左边缘侧滑统一走 AppRoot 的 performBack
        //（选择态 → 关页面），页面内不再注册 BackHandler，避免两套层级交替生效。
    }

    if (confirmDeleteFiles) {
        val chosen = visible.filter { it.id in selectedIds }
        AlertDialog(
            onDismissRequest = { confirmDeleteFiles = false },
            title = { Text("删除记录与文件", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "将删除 ${chosen.size} 条记录，并删除它们的产物：" +
                        "下载任务会删掉本机上的文件，上传任务会删掉远端的文件。" +
                        "此操作不可恢复。"
                )
            },
            confirmButton = {
                DialogTextButton(text = "删除", destructive = true, onClick = {
                    confirmDeleteFiles = false
                    vm.deleteSelectedTransferFiles()
                })
            },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmDeleteFiles = false }) }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空传输记录", fontWeight = FontWeight.Bold) },
            text = { Text("确定清空所有传输记录吗？正在进行的传输不会被清除。") },
            confirmButton = { DialogTextButton(text = "清空", onClick = { confirmClear = false; vm.clearTransferHistory() }) },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmClear = false }) }
        )
    }
    val menu = menuTask
    if (menu != null) {
        TransferActionMenu(
            task = menu,
            onDismiss = { menuTask = null },
            onPause = {
                // 不可恢复操作也要确认——但暂停是可逆的，直接执行。
                vm.pauseTransfer(menu.id); menuTask = null
            },
            onDeleteAll = {
                vm.deleteTransferFile(menu); menuTask = null
            },
            onDeleteRecord = { vm.deleteTransferRecord(menu.id); menuTask = null },
            onResume = { vm.resumeTransfer(menu); menuTask = null },
            onRedownload = { vm.redownloadTransfer(menu); menuTask = null },
            onRetry = { vm.retryTransfer(menu); menuTask = null }
        )
    }
    // 详情弹窗必须读实时任务：子项暂停/恢复/提前后按钮与状态要立刻刷新，
    // 不能用打开那一刻的快照（否则点了「暂停」弹窗里还是显示旧状态）。
    val detailLive = detailTask?.let { snap -> vm.transfers.firstOrNull { it.id == snap.id } }
    detailLive?.let { detail ->
        // 端名统一从记录的 sourceCtx / targetCtx 推：群晖的 Backup 与 SMB 里的 Backup 同名，
        // 详情里不带端名就分不清这条记录的两端各是哪一端。
        // 端名与面包屑第一层同一口径（本地文件 / 群晖文件 / 网络文件），
        // 后面接的连接名与路径才是这条记录真正的位置。
        fun endpointOf(ctx: String, net: String): String = when (ctx) {
            FileContext.SYNO.name -> MODULE_LABEL_SYNO
            FileContext.NET.name -> vm.state.connections.firstOrNull { it.id == net }
                ?.let { "$MODULE_LABEL_NET · ${it.name}" } ?: MODULE_LABEL_NET
            FileContext.LOCAL.name -> MODULE_LABEL_LOCAL
            else -> ""
        }
        TransferDetailDialog(
            task = detail,
            endpoint = endpointOf(detail.targetCtx, detail.targetNet),
            sourceEndpoint = endpointOf(detail.sourceCtx, detail.sourceNet),
            // 复制反馈在传输详情弹窗内部显示（顶部提示会被 AlertDialog 挡住）。
            onDismiss = { detailTask = null },
            onRetryAll = { vm.retryTransfer(detail); detailTask = null },
            onReveal = { vm.revealTransferTarget(detail); detailTask = null }
        )
    }
}

/**
 * 传输详情：完整展示来源 / 目标路径（可复制）、状态、失败原因，以及每个子文件的状态。
 * 解决「从哪到哪显示不全、失败原因看不到、无法针对性重试」的问题。
 */
@Composable
private fun TransferDetailDialog(
    task: TransferTask,
    /** 目标所属的端：群晖 NAS / SMB · 服务器地址。列表卡片上不显示了，详情里必须保留。 */
    endpoint: String = "",
    /** 来源所属的端，口径同上。 */
    sourceEndpoint: String = "",
    /** 点「来源 / 目标」整块复制之后的回调（弹窗内部用于显示「已复制」，默认空）。 */
    onCopied: () -> Unit = {},
    onDismiss: () -> Unit,
    onRetryAll: () -> Unit,
    /** 文件跳到目标所在目录、文件夹进入目标文件夹本身（详情里的「显示」按钮）。 */
    onReveal: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    // 复制反馈留在弹窗内：AlertDialog 独立窗口，页面顶部提示条会被挡在弹窗下方。
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    val statusText = when (task.status) {
        TransferStatus.QUEUED -> "等待中"
        TransferStatus.RUNNING -> "传输中"
        TransferStatus.PAUSED -> "已暂停"
        TransferStatus.SUCCESS -> "已完成"
        TransferStatus.FAILED -> "失败"
        TransferStatus.CANCELLED -> "已取消"
        TransferStatus.MISSING -> "文件丢失"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("传输详情", fontWeight = FontWeight.Bold, fontSize = 17.sp)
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
            // 限高 + 可滚动：文件再多也不会把弹窗撑满屏幕，全部内容都能翻到。
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // 标题不截断：名字再长也能在弹窗里滚动看完。
                Text(
                    wrapLongPath(task.title),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                )
                Text(
                    "${transferModeLabel(task.mode)} · $statusText · ${task.completed}/${task.total} 项 · " +
                        "${TransferNotifications.formatBytes(task.completedBytes)} / ${TransferNotifications.formatBytes(task.totalBytes)}",
                    fontSize = 12.sp,
                    // 文件丢失 / 失败：整段状态行也染红，与列表卡片的状态色一致，
                    // 用户点开详情同样能一眼看出这条记录的产物已经不在了。
                    color = if (task.status == TransferStatus.MISSING || task.status == TransferStatus.FAILED)
                        MaterialTheme.colorScheme.error else MutedText,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
                // 时间在详情里必须给全（yyyy-MM-dd HH:mm）：列表卡片上的时间一行放不下
                // 会被截断，这里要能看到完整时间。
                Text(
                    if (task.status == TransferStatus.RUNNING) "开始于 ${fullTime(task.startedAt)}"
                    else "完成于 ${fullTime(task.finishedAt ?: task.startedAt)}",
                    fontSize = 12.sp,
                    color = MutedText,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                // 来源 / 目标用带底色与图标的标签，和路径正文分离，避免「从/到」被读进路径。
                // 老记录或远端根目录可能没存到路径，退回用源路径 / 落地路径兜底，
                // 免得详情里只剩一个「—」，看不出这次传的到底是什么、传到哪。
                EndpointChip(
                    icon = Icons.Outlined.Download,
                    label = "来源",
                    tint = MaterialTheme.colorScheme.primary,
                    // 与「目标」同一套规则：单条目给完整路径（含文件名 / 文件夹名），
                    // 多选逐条列出（文件按文件、文件夹按文件夹，各带名字）。
                    value = transferSourcePathsOf(task).let { paths ->
                        if (paths.isEmpty()) task.from.ifBlank { "—" }
                        else listOfNotNull(sourceEndpoint.takeIf { it.isNotBlank() }, paths.joinToString("\n"))
                            .joinToString(META_SEP)
                    },
                    clipboard = clipboard,
                    onCopied = { copied = true; onCopied() }
                )
                EndpointChip(
                    icon = Icons.Outlined.Upload,
                    label = "目标",
                    tint = semanticColors().success,
                    // 路径规则与「来源」一致（见 transferTargetPathsOf）：
                    // 单文件 / 单文件夹给产物本身的完整路径，多选逐条给各自的落地路径。
                    value = transferTargetPathsOf(task).let { paths ->
                        if (paths.isEmpty()) "—"
                        else listOfNotNull(endpoint.takeIf { it.isNotBlank() }, paths.joinToString("\n"))
                            .joinToString(META_SEP)
                    },
                    clipboard = clipboard,
                    onCopied = { copied = true; onCopied() }
                )

                if (!task.error.isNullOrBlank()) {
                    Text(
                        task.error,
                        fontSize = 12.sp,
                        color = if (task.status == TransferStatus.FAILED) MaterialTheme.colorScheme.error else MutedText,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }

                // 文件明细不再放进详情弹窗：卡片单击展开后已在列表里逐条显示进度与操作，
                // 弹窗里再放一份既重复又要在小窗口里滚动，两处还容易状态不同步
                // （用户 2026-12-21）。
            }
        },
        confirmButton = {
            // 三个动作都收进这一槽：M3 的 confirmButton 支持任意内容，
            // 但每个按钮必须与 dismissButton 同高，否则一排按钮高低参差
            // （用户 2026-12-17 说的「软件内应该统一样式」）。
            // 同一槽里 pack 多个按钮时 M3 不会自动加间距，多个按钮会紧挨成一块
            // （用户 2026-12-20 指出的「打开 / 关闭 挨得很近」）——这里显式给 8dp。
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ((task.status == TransferStatus.FAILED || task.status == TransferStatus.PAUSED) &&
                    task.children.isEmpty()
                ) {
                    DialogTextButton(text = "重试全部", onClick = onRetryAll)
                }
                // 「显示」按钮统一口径（用户 2026-12-21）：
                // - 文件：单击列表记录就会打开产物，详情里不再给「打开」，只保留跳到所在目录
                //   的「显示」（完成 / 丢失时才给，丢失置灰）。
                // - 文件夹：只要开始下载（非 QUEUED）就给「显示」进入文件夹看已下载的文件，
                //   不必等全部完成；丢失时同样置灰，保留按钮让「为什么不能进」一眼可见。
                val lost = task.status == TransferStatus.MISSING
                if (transferIsFolderTask(task)) {
                    if (task.status != TransferStatus.QUEUED) {
                        DialogTextButton(text = "显示", enabled = !lost, onClick = onReveal)
                    }
                } else if (task.status == TransferStatus.SUCCESS || lost) {
                    DialogTextButton(text = "显示", enabled = !lost, onClick = onReveal)
                }
                DialogTextButton(text = "关闭", onClick = onDismiss)
            }
        }
    )
}

/**
 * 带图标与底色的「来源 / 目标」标签行，整块可点即复制。
 *
 * 不再在标题旁挂「复制路径」字样：整行本来就是热区，多一个提示反而显得要用户
 * 去点某个小图标。点完由调用方在顶部给「已复制」。
 */
@Composable
private fun EndpointChip(
    icon: ImageVector,
    label: String,
    tint: Color,
    value: String,
    clipboard: androidx.compose.ui.platform.ClipboardManager,
    onCopied: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable {
                clipboard.setText(AnnotatedString(value))
                onCopied()
            }
            .background(tint.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tint, modifier = Modifier.padding(start = 5.dp))
        }
        Text(
            // 多条路径用换行分开（多选时来源 / 目标各条各占一行），逐行做长路径断行。
            value.split("\n").joinToString("\n") { wrapLongPath(it) },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth().padding(top = 3.dp)
        )
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun TransferChildRow(
    child: TransferChild,
    taskStatus: TransferStatus,
    onRetry: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onPromote: () -> Unit
) {
    // 任务整体已暂停时，任何 RUNNING / QUEUED 的残留状态都按「已暂停」显示。
    // 暂停会取消 worker，但状态落库与列表重组之间存在时序窗口；只靠写入侧守卫
    // 仍可能在界面上闪出「等待中」。这里在读取侧再兜一层，保证「卡片显示已暂停」
    // 与「明细显示已暂停」始终一致（用户 2026-12-21）。
    val shownStatus = childStatusAfterReport(taskStatus, child.status, child.status)
    val (label, color, icon) = when (shownStatus) {
        TransferChildStatus.SUCCESS -> Triple("完成", semanticColors().success, Icons.Outlined.CheckCircle)
        TransferChildStatus.FAILED -> Triple("失败", MaterialTheme.colorScheme.error, Icons.Outlined.ErrorOutline)
        TransferChildStatus.RUNNING -> Triple("传输中", MaterialTheme.colorScheme.primary, Icons.Outlined.Schedule)
        TransferChildStatus.PAUSED -> Triple("已暂停", semanticColors().warning, Icons.Outlined.Pause)
        TransferChildStatus.QUEUED -> Triple("等待中", MutedText, Icons.Outlined.Schedule)
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            // 明细名只显示文件名本身：child.name 是「文件夹名/文件名」的相对路径，
            // 卡片标题已经是那个文件夹，再显示第一层会让用户以为有两层同名文件夹
            // （用户 2026-12-21）。重名文件带父目录前缀时保留，避免同名分不清。
            Text(wrapLongPath(childDisplayName(child.name)), fontSize = 12.sp, lineHeight = 16.sp)
            val detail = buildString {
                append(label)
                if (child.sizeBytes > 0L) append(" · ${TransferNotifications.formatBytes(child.completedBytes)}/${TransferNotifications.formatBytes(child.sizeBytes)}")
                if (!child.error.isNullOrBlank()) append(" · ${child.error}")
            }
            Text(
                wrapLongPath(detail),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = if (shownStatus == TransferChildStatus.FAILED) MaterialTheme.colorScheme.error else MutedText
            )
            // 子项进度条：每个文件的传输进度单独可见（参考用户给的示例图）。
            // 只在传输中 / 已暂停且有已知大小时画，完成项留白，避免一整片进度条噪声。
            if (child.sizeBytes > 0L &&
                (shownStatus == TransferChildStatus.RUNNING || shownStatus == TransferChildStatus.PAUSED)
            ) {
                LinearProgressIndicator(
                    progress = { (child.completedBytes.toFloat() / child.sizeBytes).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp).height(2.dp),
                    color = color,
                    trackColor = color.copy(alpha = 0.15f)
                )
            }
        }
        // 单文件操作：任务在运行或整体暂停时都要能操作明细。
        // 此前只在 RUNNING 显示，暂停文件夹后右侧一片空白，必须先整体恢复才能动单个文件
        // （用户 2026-12-21）——这与「逐文件控制」的初衷相悖。整体暂停时控制器已清理，
        // 恢复会走单项重试的回退路径，仍然是有效的「恢复」。
        if (taskStatus == TransferStatus.RUNNING || taskStatus == TransferStatus.PAUSED) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (shownStatus) {
                    TransferChildStatus.FAILED -> ChildActionButton("重试", MaterialTheme.colorScheme.error, onRetry)
                    // 整体暂停时不再给「暂停 / 开始」（任务已停，这两个动作无意义），只留恢复。
                    TransferChildStatus.RUNNING -> if (taskStatus == TransferStatus.RUNNING) {
                        ChildActionButton("暂停", MaterialTheme.colorScheme.primary, onPause)
                    } else Unit
                    TransferChildStatus.QUEUED -> if (taskStatus == TransferStatus.RUNNING) {
                        ChildActionButton("暂停", MaterialTheme.colorScheme.primary, onPause)
                        ChildActionButton("开始", semanticColors().success, onPromote)
                    } else {
                        ChildActionButton("恢复", semanticColors().success, onResume)
                    }
                    TransferChildStatus.PAUSED -> ChildActionButton("恢复", semanticColors().success, onResume)
                    else -> Unit
                }
            }
        }
    }
}

/** 子项操作按钮：统一高度与最小宽度，浅色底 + 语义色文字，避免多个 TextButton 挤成一片。 */
@Composable
private fun ChildActionButton(label: String, tint: Color, onClick: () -> Unit) {
    // 自带淡色底板的小按钮：亮片盖在内容之上（pressOverlay），去系统矩形波纹。
    val buttonInteraction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(tint.copy(alpha = 0.12f))
            .pressOverlay(buttonInteraction, radius = 9.dp)
            .hapticClickable(interactionSource = buttonInteraction, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = tint)
    }
}

/**
 * 长按传输任务弹出的操作菜单。
 * 进行中：暂停 / 删除任务（删记录+文件）。
 * 暂停：恢复 / 删除记录（保留文件）/ 取消传输（删记录+文件，含半成品与空目录）。
 * 记录：删除记录 / 删除文件 / 重新下载（仅文件丢失）/ 重试（失败或暂停）。
 * 所有不可恢复操作（删除记录、删除文件、取消传输）均弹窗确认。
 */
@Composable
private fun TransferActionMenu(
    task: TransferTask,
    onDismiss: () -> Unit,
    onPause: () -> Unit,
    onDeleteAll: () -> Unit,
    onDeleteRecord: () -> Unit,
    onResume: () -> Unit,
    onRedownload: () -> Unit,
    onRetry: () -> Unit
) {
    // 确认弹窗：删除文件（不可恢复）
    var confirmDeleteFile by remember { mutableStateOf(false) }
    // 确认弹窗：删除记录（不可恢复）
    var confirmDeleteRecord by remember { mutableStateOf(false) }
    // 确认弹窗：删除进行中任务（含取消+删文件）
    var confirmDeleteRunning by remember { mutableStateOf(false) }

    if (confirmDeleteFile) {
        AlertDialog(
            onDismissRequest = { confirmDeleteFile = false },
            title = { Text("删除文件", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    when (task.mode) {
                        TransferMode.UPLOAD ->
                            "确定删除「${task.title}」的传输记录和远端已上传文件吗？本机源文件不会被删除。"
                        TransferMode.DOWNLOAD ->
                            "确定删除「${task.title}」的已下载文件和传输记录吗？此操作不可撤销。"
                        else ->
                            "确定删除「${task.title}」的传输记录吗？此操作不可撤销。"
                    }
                )
            },
            confirmButton = { DialogTextButton(text = "删除", onClick = { confirmDeleteFile = false; onDeleteAll() }, destructive = true) },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmDeleteFile = false }) }
        )
        return
    }
    if (confirmDeleteRecord) {
        AlertDialog(
            onDismissRequest = { confirmDeleteRecord = false },
            title = { Text("删除记录", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (task.status == TransferStatus.PAUSED) {
                        if (task.mode == TransferMode.UPLOAD) {
                            "确定删除「${task.title}」的传输记录吗？远端已上传的文件会保留，此操作不可撤销。"
                        } else {
                            "确定删除「${task.title}」的传输记录吗？已下载的文件会保留在目标位置，此操作不可撤销。"
                        }
                    } else {
                        "确定删除「${task.title}」的传输记录吗？此操作不可撤销。"
                    }
                )
            },
            confirmButton = { DialogTextButton(text = "删除", onClick = { confirmDeleteRecord = false; onDeleteRecord() }, destructive = true) },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmDeleteRecord = false }) }
        )
        return
    }
    if (confirmDeleteRunning) {
        // 暂停任务走「取消传输」语义：删除记录并清理已下载的文件（含 .part 与空目录）。
        val cancelling = task.status == TransferStatus.PAUSED
        AlertDialog(
            onDismissRequest = { confirmDeleteRunning = false },
            title = { Text(if (cancelling) "取消传输" else "删除任务", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (cancelling) {
                        "确定取消「${task.title}」吗？传输记录和已下载（含未完成）的文件都会被删除，此操作不可撤销。"
                    } else {
                        "确定删除「${task.title}」的传输任务吗？已传文件和记录都会被删除，此操作不可撤销。"
                    }
                )
            },
            confirmButton = { DialogTextButton(text = "删除", onClick = { confirmDeleteRunning = false; onDeleteAll() }, destructive = true) },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmDeleteRunning = false }) }
        )
        return
    }

    val verb = transferVerb(task.mode)
    // 只有群晖下载能真正断点续传（进度留在 .part 里）。FTP / SFTP / SMB / WebDAV
    // 暂停会当场清掉半截文件，恢复是从这个文件的开头重来；上传则一律整文件重传。
    // 文案必须跟着实际行为走，否则用户会以为「保留进度」而实际上从 0 开始。
    val resumable = task.mode == TransferMode.DOWNLOAD && task.sourceCtx == FileContext.SYNO.name
    // 「暂停 / 重新下载」这类次要操作用主题色；删除、恢复继续用语义色（红 / 绿），
    // 它们表达的是危险与成功，不该跟着主题改变含义。
    val accent = MaterialTheme.colorScheme.primary
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        title = {
            Column {
                Text("传输操作", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(task.title, fontSize = 13.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (task.status == TransferStatus.QUEUED) {
                    ActionItem(
                        Icons.Outlined.Delete, "从队列移除",
                        "这条还没开始，移除后不再传输", MaterialTheme.colorScheme.error
                    ) { confirmDeleteRecord = true }
                } else if (task.status == TransferStatus.RUNNING) {
                    ActionItem(
                        Icons.Outlined.Pause, "暂停$verb",
                        if (resumable) "保留进度，可随时恢复"
                        else "已传完的部分保留，未传完的文件从头开始",
                        accent, onPause
                    )
                    ActionItem(
                        Icons.Outlined.Delete, "删除任务",
                        if (task.mode == TransferMode.UPLOAD) "停止上传并删除记录和远端文件" else "取消${verb}并删除记录和文件",
                        MaterialTheme.colorScheme.error
                    ) { confirmDeleteRunning = true }
                } else if (task.status == TransferStatus.PAUSED) {
                    ActionItem(
                        Icons.Outlined.PlayArrow, "恢复${verb}",
                        if (resumable) "从暂停处继续" else "未完成的文件从头开始",
                        semanticColors().success, onResume
                    )
                    ActionItem(
                        Icons.Outlined.DeleteOutline, "删除记录",
                        if (task.mode == TransferMode.UPLOAD) "保留远端已上传文件，仅从列表移除"
                        else "保留已下载文件，仅从列表移除",
                        semanticColors().warning
                    ) { confirmDeleteRecord = true }
                    ActionItem(
                        Icons.Outlined.Delete, "取消传输",
                        if (task.mode == TransferMode.UPLOAD) "停止上传并删除记录和远端已上传文件"
                        else "删除记录和已下载文件（含未完成部分）",
                        MaterialTheme.colorScheme.error
                    ) { confirmDeleteRunning = true }
                } else {
                    if (task.status == TransferStatus.MISSING) {
                        ActionItem(Icons.Outlined.Refresh, "重新下载", "从原位置重新下载文件", accent, onRedownload)
                    }
                    if (task.status == TransferStatus.FAILED) {
                        ActionItem(
                            Icons.Outlined.Refresh, "重试${verb}",
                            "重新发起这次${verb}，可只重试失败的子文件", accent, onRetry
                        )
                    }
                    ActionItem(
                        Icons.Outlined.DeleteOutline, "删除记录",
                        if (task.mode == TransferMode.UPLOAD) "仅从列表移除，保留远端已上传文件"
                        else "仅从列表移除，保留已下载文件",
                        semanticColors().warning
                    ) { confirmDeleteRecord = true }
                    // 下载删本机文件，上传删远端文件——两种都需要「记录 + 文件」一起清掉，
                    // 否则远端会留下用户以为已经删掉的文件。
                    if (task.mode == TransferMode.DOWNLOAD || task.mode == TransferMode.UPLOAD) {
                        ActionItem(
                            Icons.Outlined.Delete, "删除文件",
                            if (task.mode == TransferMode.UPLOAD) "同时删除记录和远端已上传文件" else "同时删除记录和已下载文件",
                            MaterialTheme.colorScheme.error
                        ) { confirmDeleteFile = true }
                    }
                }
            }
        },
        confirmButton = { DialogTextButton(text = "关闭", onClick = onDismiss) }
    )
}

@Composable
private fun ActionItem(icon: ImageVector, label: String, desc: String, tint: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    // 与「更多操作」面板条目同一口径：去系统矩形波纹，亮片按圆角自绘。
    val actionInteraction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .pressFeedback(actionInteraction, radius = 12.dp)
            .hapticClickable(interactionSource = actionInteraction, onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, fontSize = 12.sp, color = MutedText)
        }
    }
}

/**
 * 一条传输记录 / 进行中的任务。
 * 所有任务使用同一张卡片样式；暂停状态用橙色区分（非灰色取消色）。
 * 有子项的任务（文件夹 / 多选）单击展开，inline 显示每个文件的进度与操作。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TransferTaskCard(
    task: TransferTask,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onInfo: () -> Unit,
    selected: Boolean = false,
    selecting: Boolean = false,
    expanded: Boolean = false,
    onRetryChild: (TransferChild) -> Unit = {},
    onPauseChild: (TransferChild) -> Unit = {},
    onResumeChild: (TransferChild) -> Unit = {},
    onPromoteChild: (TransferChild) -> Unit = {}
) {
    val statusColor = when (task.status) {
        TransferStatus.QUEUED -> MutedText
        TransferStatus.RUNNING -> MaterialTheme.colorScheme.primary
        // 暂停用橙色，不以取消的灰色显示。
        TransferStatus.PAUSED -> semanticColors().warning
        TransferStatus.SUCCESS -> semanticColors().success
        TransferStatus.FAILED -> MaterialTheme.colorScheme.error
        TransferStatus.CANCELLED -> MutedText
        // 文件丢失 / 目标被删是失败状态，必须是红色而非橙色警告，
        // 用户点开记录才能一眼看出这条的产物已经不在了。
        TransferStatus.MISSING -> MaterialTheme.colorScheme.error
    }
    // 按压亮片：此前卡片只有 hapticCombinedClickable（indication=null），点下去完全没有
    // 视觉反馈（用户 2026-12-21「点击没有触感」）。与文件行、宫格、网络卡片同一口径：
    // 默认 pressFill（亮色主色 20% / 深色白 12%），形状跟随卡片圆角 16dp。
    val cardInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(16.dp),
        // 选中态用主色浅底 + 主色描边，未选中保持原中性底色：
        // 传输卡片本身已经有状态色（绿 / 橙 / 红），选中不能再用状态色，否则两种语义打架。
        color = if (selected)
            selectedRowBackground()
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
        border = if (selected)
            BorderStroke(1.5.dp, selectedControlOutlineColor())
        else BorderStroke(1.dp, MutedText.copy(alpha = 0.18f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .pressFeedback(cardInteraction, radius = 14.dp)
            .hapticCombinedClickable(
                interactionSource = cardInteraction,
                onClick = onClick, onLongClick = onLongPress
            )
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            // 列表卡片只留「多大、什么时候」，操作类型与来源 / 目标目录全部收进详情：
            // 一行里塞「上传 → SMB · 服务器地址 · /共享目录/文件」必然被截断。
            // 文件夹 / 多选不显示总体积：几千个文件的合计数对「认出这条记录」没有帮助，
            // 详情里「已传 / 总量」是准确数字；单文件的大小本身就是这条的关键信息，保留。
            val isFolderish = task.folderTask || task.children.isNotEmpty() || task.total > 1
            val meta = buildString {
                if (task.totalBytes > 0L && !isFolderish) {
                    append(TransferNotifications.formatBytes(task.totalBytes))
                }
                if (task.total > 1) {
                    if (isNotEmpty()) append(META_SEP)
                    append("${task.total} 项")
                }
                if (isNotEmpty()) append(META_SEP)
                append(transferTime(task.finishedAt ?: task.startedAt))
            }
            // 图标（左）、标题 + 信息（中）、状态与详情（右）共用同一行居中。
            // 标题与信息行是同一个 Column 里紧贴的两行：不再各占一行加外边距，
            // 两者间距只由 Text 自身行高决定。
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 外层 Box 只负责定位、不裁剪：选中对钩叠在右上角，若和状态图标一起
                // 塞进 clip(CircleShape) 的圆里，圆的右下 1/4 会把对钩切掉一截
                //（用户 2026-12-21「选择的圆形对钩图标显示不全」）。
                // 与文件列表宫格同一套：内层圆只画状态图标，对钩独立叠在最外层。
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .clip(CircleShape)
                            .background(statusColor.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(transferIcon(task.mode), null, tint = statusColor, modifier = Modifier.size(16.dp))
                    }
                    // 选择态一律显示空心圈（已选则实心勾），让「哪些能选」和「选了哪些」
                    // 在同一位置表达；不选时什么都不画，避免多一个视觉元素。
                    if (selecting) {
                        Box(Modifier.matchParentSize(), contentAlignment = Alignment.TopEnd) {
                            if (selected) {
                                SelectedCheck(modifier = Modifier.size(16.dp))
                            } else {
                                Icon(
                                    Icons.Outlined.Circle, "未选择",
                                    tint = MutedText.copy(alpha = 0.45f),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        wrapLongPath(task.title),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 16.sp,
                        // 标题只占一行：两行会把卡片撑高、把「大小 · 时间」挤到视线之外，
                        // 完整名字进详情看。
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        meta,
                        fontSize = 12.sp,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // 文件夹 / 多选有子项时给展开箭头，提示「单击可展开看逐文件进度」。
                if (task.children.isNotEmpty()) {
                    Icon(
                        if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if (expanded) "收起" else "展开",
                        tint = MutedText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    when (task.status) {
                        TransferStatus.QUEUED -> "等待中"
                        TransferStatus.RUNNING -> "传输中"
                        TransferStatus.PAUSED -> "已暂停"
                        TransferStatus.SUCCESS -> "已完成"
                        TransferStatus.FAILED -> "失败"
                        TransferStatus.CANCELLED -> "已取消"
                        TransferStatus.MISSING -> "文件丢失"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
                // 来源、目标、文件数量和逐文件状态统一放进详情，列表只留一眼要看的内容。
                // 触控区放大到 48dp（图标本身仍是 18dp），与关闭按钮口径一致。
                IconButton(onClick = onInfo, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Outlined.Info, "查看详情",
                        tint = MutedText, modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (task.status == TransferStatus.RUNNING || task.status == TransferStatus.PAUSED) {
                if (task.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { task.progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp),
                        color = statusColor,
                        trackColor = statusColor.copy(alpha = 0.12f)
                    )
                    Text(
                        "${TransferNotifications.formatBytes(task.completedBytes)} / " +
                            TransferNotifications.formatBytes(task.totalBytes),
                        fontSize = 12.sp,
                        color = MutedText,
                        modifier = Modifier.padding(start = 42.dp, top = 3.dp)
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp),
                        color = statusColor,
                        trackColor = statusColor.copy(alpha = 0.12f)
                    )
                    Text(
                        task.detail.ifBlank { "正在传输" },
                        fontSize = 12.sp,
                        color = MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 42.dp, top = 3.dp)
                    )
                }
            } else if ((task.status == TransferStatus.FAILED || task.status == TransferStatus.CANCELLED) && task.error != null) {
                Text(
                    task.error,
                    fontSize = 12.sp,
                    color = if (task.status == TransferStatus.FAILED) MaterialTheme.colorScheme.error else MutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 42.dp, top = 2.dp)
                )
            }

            // 展开的子项列表：单击卡片展开后 inline 显示每个文件的下载情况。
            // 内层定高 + 滚动：子项动辄几百上千，不能一次铺满把整页撑爆；
            // 详情弹窗里已是同一套 TransferChildRow，两处进度与操作口径一致。
            if (expanded && task.children.isNotEmpty()) {
                val childrenOk = task.children.count { it.status == TransferChildStatus.SUCCESS }
                val childrenFailed = task.children.count { it.status == TransferChildStatus.FAILED }
                Text(
                    buildString {
                        append("文件明细（").append(childrenOk).append('/').append(task.children.size).append(" 完成")
                        if (childrenFailed > 0) append(META_SEP).append(childrenFailed).append(" 失败")
                        append("）")
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MutedText,
                    modifier = Modifier.padding(start = 42.dp, top = 8.dp, bottom = 2.dp)
                )
                // 用 Column + verticalScroll，不再嵌 LazyColumn：这里是外层 LazyColumn 的
                // item（高度约束无界），内层 LazyColumn 在 heightIn(max=...) 下实测不展开
                // ——用户 2026-12-21「传输页面也不能展开了」。普通 Column 在有界 max 高度下
                // 测量正常，超出就在这块区域里滚动，与详情弹窗同一套口径。
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    task.children.forEach { child ->
                        TransferChildRow(
                            child, task.status,
                            onRetry = { onRetryChild(child) },
                            onPause = { onPauseChild(child) },
                            onResume = { onResumeChild(child) },
                            onPromote = { onPromoteChild(child) }
                        )
                    }
                }
            }
        }
    }
}
