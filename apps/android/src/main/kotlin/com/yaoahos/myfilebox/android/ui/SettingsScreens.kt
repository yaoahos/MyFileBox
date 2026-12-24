package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawBehind
import com.yaoahos.myfilebox.core.ReorderMath
import com.yaoahos.myfilebox.core.displayLeaf

import com.yaoahos.myfilebox.android.BuildConfig

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image as ImageIcon
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.Dialog
import com.yaoahos.myfilebox.android.update.GitHubUpdater
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.yaoahos.myfilebox.core.Session
import com.yaoahos.myfilebox.core.TabKey
import com.yaoahos.myfilebox.core.ThemeMode

@Composable
fun SettingsScreen(
    state: MyFileBoxState,
    vm: AppViewModel,
    // 滚动状态由页面宿主常驻持有：进「关于」再返回不会跳回顶部；
    // 而「退出设置再进来要回到顶部」由宿主在切换到设置页时统一重置。
    listState: LazyListState = rememberLazyListState()
) {
    var chooseDownload by remember { mutableStateOf(false) }
    var downloadPickerPath by remember { mutableStateOf("") }
    var showCacheDays by remember { mutableStateOf(false) }
    var showRecycleDays by remember { mutableStateOf(false) }
    var showConcurrency by remember { mutableStateOf(false) }
    var confirmCleanCache by remember { mutableStateOf(false) }
    var openDefaultsExpanded by remember { mutableStateOf(false) }

    Column(
        // 设置页自带不透明底色：转场时不会透出上一页内容（残影）。
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // 返回箭头固定不随列表滚走（3.9.16）；设置页右上角不放三点按钮（清单 13）。
        SubPageHeader("设置", vm::closeScreen)
        LazyColumn(
            Modifier.weight(1f),
            state = listState,
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
        item {
            // 外观相关的东西（模式 + 配色 + 动态取色）收进二级页，设置首页只留一行入口：
            // 一屏里既摆分段控件、又往下滚别的设置，眼睛没落点。
            SettingsSection("主题与外观") {
                SettingRow(
                    Icons.Outlined.Palette,
                    "主题与外观",
                    "${themeSubtitle(state.prefs.theme.mode)} · ${if (state.prefs.theme.dynamic) "动态取色" else "自定义配色"}",
                    onClick = vm::openAppearance
                )
            }
        }
        item {
            SettingsSection("默认启动页") {
                DefaultTabRow(state.prefs.defaultTab, vm::setDefaultTab)
            }
        }
        item {
            SettingsSection("底栏") {
                val tabs = (state.prefs.tabOrder + listOf(TabKey.LOCAL, TabKey.SYNO, TabKey.NET)).distinct()
                ReorderGroup(count = tabs.size, keyOf = { tabs[it] }) { index ->
                    TabSettingRow(
                        tab = tabs[index],
                        state = state,
                        onToggle = { vm.toggleTab(tabs[index]) },
                        onMove = { vm.moveTab(tabs[index], it) }
                    )
                }
            }
        }
        item {
            SettingsSection("本地文件") {
                ModuleSettings(state, vm)
            }
        }
        item {
            // 「显示隐藏文件」与「最近」的两项过滤合并成一个「文件显示」分组：
            // 三者都是「列表里显示什么」这一件事，分开摆会让用户以为开关作用范围不同。
            // 实际作用范围确有差别（隐藏文件作用于整个本地端，后两项只作用于「最近」），
            // 所以说明文案要写清范围，而不是拆成两个分组。
            SettingsSection("文件显示") {
                SettingRow(
                    Icons.Outlined.VisibilityOff,
                    "显示隐藏文件",
                    "包括以「.」开头的文件和文件夹",
                    onClick = { vm.setShowHiddenFiles(!state.prefs.showHiddenFiles) },
                    trailing = {
                        Switch(
                            checked = state.prefs.showHiddenFiles,
                            onCheckedChange = vm::setShowHiddenFiles
                        )
                    }
                )
                SettingRow(
                    Icons.Outlined.History,
                    "隐藏备份副本",
                    "「最近」不显示 .bak 等副本",
                    onClick = { vm.setHideRecentBackups(!state.hideRecentBackups) },
                    trailing = {
                        Switch(
                            checked = state.hideRecentBackups,
                            onCheckedChange = vm::setHideRecentBackups
                        )
                    }
                )
                SettingRow(
                    Icons.Outlined.CleaningServices,
                    "隐藏应用缓存",
                    "「最近」不显示微信、QQ 缓存",
                    onClick = { vm.setHideRecentCache(!state.hideRecentCache) },
                    trailing = {
                        Switch(
                            checked = state.hideRecentCache,
                            onCheckedChange = vm::setHideRecentCache
                        )
                    }
                )
                SettingRow(
                    Icons.Outlined.Apps,
                    "排列与排序应用到所有层级",
                    "关闭后每个文件夹单独生效，开启后对所有层级生效",
                    onClick = { vm.setLayoutAllLevels(!state.prefs.layoutAllLevels) },
                    trailing = {
                        Switch(
                            checked = state.prefs.layoutAllLevels,
                            onCheckedChange = vm::setLayoutAllLevels
                        )
                    }
                )
            }
        }
        item {
            // 文件分类排序：直接摆成和首页一致的 4×2 网格，拖一行看到的就是成品。
            SettingsSection("文件分类排序") {
                val baseOrder = listOf("图片", "视频", "文档", "音频", "安装包", "压缩包", "最近", "收藏")
                val stored = state.prefs.categoryOrder
                // 空 order = 默认顺序；非空时补上缺失项（勿把 baseOrder 拼两遍）。
                val order = if (stored.isEmpty()) baseOrder
                else stored.filter { it in baseOrder } + baseOrder.filterNot { it in stored }
                CategoryOrderGrid(
                    order = order,
                    onMove = { from, to -> vm.moveCategory(order[from], to - from) }
                )
            }
        }
        item {
            SettingsSection("下载") {
                SettingRow(
                    Icons.Outlined.Download,
                    "默认下载位置",
                    displayLeaf(state.prefs.downloadFolder, state.localRoot, "未设置"),
                    onClick = {
                        downloadPickerPath = state.prefs.downloadFolder.ifBlank { state.localRoot }
                        chooseDownload = true
                    }
                )
                SettingRow(
                    Icons.Outlined.SwapHoriz,
                    "下载并发数",
                    "${state.prefs.downloadConcurrency} 个文件同时下载",
                    onClick = { showConcurrency = true }
                )
            }
        }
        item {
            SettingsSection("打开方式") {
                val defaults = vm.openDefaultEntries()
                if (defaults.isEmpty()) {
                    SettingRow(
                        Icons.Outlined.Apps,
                        "默认打开方式",
                        "未设置 · 每次都会询问用哪个应用"
                    )
                } else {
                    // 默认打开方式可能积累几十条，默认只列前 3 条，避免把设置页拉得过长。
                    val shown = if (openDefaultsExpanded) defaults else defaults.take(3)
                    if (defaults.size > 3) {
                        SettingRow(
                            Icons.Outlined.Apps,
                            "默认打开方式",
                            "已记住 ${defaults.size} 项${if (openDefaultsExpanded) "" else " · 仅显示前 3 项"}",
                            onClick = { openDefaultsExpanded = !openDefaultsExpanded },
                            trailing = {
                                TextButton(onClick = { openDefaultsExpanded = !openDefaultsExpanded }) {
                                    Text(if (openDefaultsExpanded) "收起" else "展开", fontSize = 12.sp)
                                }
                            }
                        )
                    } else {
                        SettingRow(Icons.Outlined.Apps, "默认打开方式", "已记住 ${defaults.size} 项")
                    }
                    shown.forEach { (key, label) ->
                        SettingRow(
                            // 图标跟着类型走：压缩包 / 图片 / 安装包各用自己的图标，
                            // 全是「文档」图标时用户得逐行读文字才分得清。
                            openTypeIcon(key),
                            vm.openTypeLabel(key),
                            "始终用「$label」打开",
                            onClick = { vm.clearOpenDefault(key) },
                            trailing = {
                                TextButton(onClick = { vm.clearOpenDefault(key) }) {
                                    Text("改回询问", fontSize = 12.sp)
                                }
                            }
                        )
                    }
                    if (defaults.size > 3) {
                        TextButton(
                            onClick = { vm.clearAllOpenDefaults() },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Text(
                                "清空全部默认打开方式（${defaults.size} 项）",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
        item {
            SettingsSection("存储与缓存") {
                LaunchedEffect(Unit) { vm.refreshCacheSize() }
                // 回收站自动清理放在自动清理缓存上方（用户 2026-12-17 指定顺序）。
                // 回收站的保留周期从回收站页搬到这里：它是一条**配置**，
                // 不该和「看哪些文件」这种浏览操作混在同一屏（用户明确要求移到
                // 存储与缓存，参照缓存自动清理那一项）。
                SettingRow(
                    Icons.Outlined.DeleteOutline,
                    "回收站自动清理",
                    if (state.prefs.recycleDays <= 0) "永不自动清理"
                    else "超过 ${state.prefs.recycleDays} 天自动彻底删除",
                    onClick = { showRecycleDays = true }
                )
                // 清单 9：在线打开 / 预览产生的缓存既能定时清，也能一键手动清。
                SettingRow(
                    Icons.Outlined.CleaningServices,
                    "自动清理缓存",
                    if (state.prefs.cacheKeepDays <= 0) "永不自动清理"
                    else "超过 ${state.prefs.cacheKeepDays} 天自动清理",
                    onClick = { showCacheDays = true }
                )
                SettingRow(
                    Icons.Outlined.DeleteSweep,
                    "立即清理缓存",
                    "当前占用 ${com.yaoahos.myfilebox.android.data.LocalRepository.formatSize(state.cacheBytes)}",
                    onClick = { confirmCleanCache = true }
                )
            }
        }
        item {
            // 备份与同步：备份（存本机加密文件）在上，同步（WebDAV 跨设备）在下，
            // 入口单独成段，放在「存储与缓存」之后——它属于数据安全，不属于日常开关。
            SettingsSection("备份与同步") {
                SettingRow(
                    Icons.Outlined.Backup,
                    "备份与同步",
                    if (state.sync.autoSyncOn) "云同步 · 自动同步${state.sync.interval.label}" else "加密备份配置 · 支持 WebDAV 同步",
                    onClick = vm::openBackupSync
                )
            }
        }
        item {
            // 「关于」从右上角更多菜单移到这里（清单 10）：不常用，放设置最底部。
            SettingsSection("其它") {
                SettingRow(
                    Icons.Outlined.Info,
                    "关于",
                    "版本、开源许可与更新",
                    onClick = vm::openAbout
                )
            }
        }
        }
    }

    if (confirmCleanCache) {
        AlertDialog(
            onDismissRequest = { confirmCleanCache = false },
            title = { Text("清理缓存", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "确定清理所有缓存吗？当前占用 ${com.yaoahos.myfilebox.android.data.LocalRepository.formatSize(state.cacheBytes)}。" +
                        "缓存只包含在线打开、图片预览和缩略图，清理后下次使用会重新下载。"
                )
            },
            confirmButton = { DialogTextButton(text = "清理", onClick = { confirmCleanCache = false; vm.cleanCacheNow() }) },
            dismissButton = { DialogTextButton(text = "取消", onClick = { confirmCleanCache = false }) }
        )
    }
    if (showCacheDays) {
        // 保留周期：0 = 永不自动清理，其余按天数在冷启动 / 回前台时清理。
        AlertDialog(
            onDismissRequest = { showCacheDays = false },
            title = { Text("自动清理缓存", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    listOf(
                        0 to "永不自动清理",
                        1 to "1 天后清理",
                        7 to "7 天后清理",
                        30 to "30 天后清理"
                    ).forEach { (days, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    showCacheDays = false
                                    vm.setCacheKeepDays(days)
                                }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.prefs.cacheKeepDays == days,
                                onClick = {
                                    showCacheDays = false
                                    vm.setCacheKeepDays(days)
                                }
                            )
                            Text(label, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            },
            confirmButton = { DialogTextButton(text = "取消", onClick = { showCacheDays = false }) }
        )
    }
    if (showRecycleDays) {
        // 回收站保留周期：0 = 永不自动清理，其余按天数彻底删除。
        AlertDialog(
            onDismissRequest = { showRecycleDays = false },
            title = { Text("回收站自动清理", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "超过所选天数的项目会被彻底删除，无法还原。",
                        fontSize = 12.sp,
                        color = MutedText,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    listOf(
                        0 to "永不自动清理",
                        7 to "7 天后清理",
                        30 to "30 天后清理",
                        90 to "90 天后清理"
                    ).forEach { (days, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    showRecycleDays = false
                                    vm.setRecycleDays(days)
                                }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.prefs.recycleDays == days,
                                onClick = {
                                    showRecycleDays = false
                                    vm.setRecycleDays(days)
                                }
                            )
                            Text(label, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            },
            confirmButton = { DialogTextButton(text = "取消", onClick = { showRecycleDays = false }) }
        )
    }
    if (showConcurrency) {
        // 下载并发数：1 最省资源、6 最快（弱网/机械盘 NAS 建议 2~3）。
        AlertDialog(
            onDismissRequest = { showConcurrency = false },
            title = { Text("下载并发数", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "并发越大速度越快，对 NAS 与弱网压力越大；弱网或机械硬盘 NAS 建议 2~3。",
                        fontSize = 12.sp,
                        color = MutedText,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    (1..6).forEach { n ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    showConcurrency = false
                                    vm.setDownloadConcurrency(n)
                                }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.prefs.downloadConcurrency == n,
                                onClick = {
                                    showConcurrency = false
                                    vm.setDownloadConcurrency(n)
                                }
                            )
                            Text(
                                "$n 个文件同时下载" + when (n) {
                                    1 -> "（最稳，速度最慢）"
                                    6 -> "（最快，对 NAS 压力最大）"
                                    else -> ""
                                },
                                fontSize = 13.sp,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { DialogTextButton(text = "取消", onClick = { showConcurrency = false }) }
        )
    }
    if (chooseDownload) {
        // 与「上传文件夹」完全同一套文件树（清单 12 / 13）：
        // 点行进入下一层、右侧圆圈单选、底部「选择」才确认。
        LocalTreePickerDialog(
            title = "默认下载位置",
            rootPath = state.localRoot,
            mode = TreePickerMode.FOLDER,
            initialPath = downloadPickerPath.ifBlank { state.localRoot },
            hint = "下载会保存到选中的文件夹；点行进入下一层，勾选后点「选择」",
            onDismiss = { chooseDownload = false },
            onConfirm = { paths ->
                chooseDownload = false
                paths.firstOrNull()?.let(vm::setDownloadFolder)
            }
        )
    }
}

@Composable
private fun ModuleSettings(state: MyFileBoxState, vm: AppViewModel) {
    val labels = mapOf(
        "local:categories" to ("文件分类" to "图片、视频、文档等快捷入口"),
        "local:folders" to ("内部存储" to "内部存储中的文件与文件夹")
    )
    // 分组标题已由外层 SettingsSection("本地文件") 提供，这里不再重复一行「本地文件」。
    listOf("local").forEach { group ->
        val keys = state.prefs.moduleOrder.filter { it.startsWith("$group:") && labels.containsKey(it) }
        ReorderGroup(count = keys.size, keyOf = { keys[it] }) { index ->
            val moduleKey = keys[index]
            val (name, subtitle) = labels[moduleKey] ?: (moduleKey to "")
            ReorderableRow({ vm.moveModule(moduleKey, it) }, onClick = { vm.toggleModule(moduleKey) }) { handleModifier ->
                ReorderHandle(handleModifier)
                Icon(
                    if (group == "syno") Icons.Outlined.Cloud else Icons.Outlined.Folder,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(name, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(subtitle, fontSize = 12.sp, color = MutedText, maxLines = 1)
                }
                Switch(checked = vm.moduleVisible(moduleKey), onCheckedChange = { vm.toggleModule(moduleKey) })
            }
        }
    }
}

@Composable
private fun ReorderHandle(modifier: Modifier = Modifier) {
    // 6 点「拖拽指示」比两条横线更像把手，也更容易和「菜单」图标区分开；
    // 外面套一层 28dp 的方形触摸区，长按落点不必精确压在 18dp 的图标上。
    Box(
        modifier.size(28.dp).clip(RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Outlined.DragIndicator,
            contentDescription = "长按拖动排序",
            tint = MutedText.copy(alpha = 0.62f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * 一次拖拽的共享状态：记录被拖行的原始位置、手指累计位移与净跨行数。
 * 拖拽过程中只改这里，不碰 ViewModel；松手时把净跨行数一次性提交。
 */
private class ReorderDragState(
    /**
     * 兜底行高：只在还没测到任何一行真实高度时用（例如刚进入页面、尚未布局）。
     * **不再当作唯一真值** —— 各组行高并不相同（底栏行有 34dp 图标 + 开关，
     * 文件分类行只有 19dp 图标，主题入口行又是另一套），用一个写死的值必然错位。
     */
    private val fallbackRowHeightPx: Float,
    count: Int
) {
    var activeIndex by mutableIntStateOf(-1)
    var dragOffsetPx by mutableFloatStateOf(0f)
    var netSteps by mutableIntStateOf(0)

    /**
     * 每一行的**实测高度**（由 [ReorderableRow] 在布局后上报）。
     *
     * 为什么必须实测：拖动限位、跨行步数、让位位移三处都依赖行高，
     * 早先统一用「54dp」这个写死的值。实际行高随内容变化（有没有副标题、
     * 图标 34 还是 19、有没有开关），于是：
     * - 跨行步数按 54dp 算 → 手指刚过一半就跳一行，或要拖很远才跳，
     *   松手落位与视觉位置对不上；
     * - 让位位移固定 -54dp → 被让位的行不会停在原位，视觉上「错开一格」。
     */
    private val measuredHeights = mutableMapOf<Int, Float>()

    /** 行数。随 [ReorderGroup] 的调用方传进来，行数变化时由 remember 重建整个 state。 */
    private var totalCount: Int = count

    fun setCount(value: Int) { if (value != totalCount) totalCount = value }

    /** 某一行布局完成后上报它的高度。 */
    fun reportRowHeight(index: Int, heightPx: Float) {
        if (heightPx > 0f && measuredHeights[index] != heightPx) {
            measuredHeights[index] = heightPx
        }
    }

    /** 有效行高：优先用被拖那一行的实测值，没有就退回兜底值。 */
    private fun rowHeightOf(index: Int): Float =
        measuredHeights[index]?.takeIf { it > 0f } ?: fallbackRowHeightPx

    fun start(index: Int) {
        activeIndex = index
        dragOffsetPx = 0f
        netSteps = 0
    }

    /** 被拖那一行的实际高度（拖动全程不变，缓存一次即可）。 */
    private fun activeHeight(): Float = rowHeightOf(activeIndex)

    fun dragBy(dy: Float) {
        val from = activeIndex
        if (from < 0) return
        val rowH = activeHeight()
        if (rowH <= 0f) return
        // 算式全部走 core/ReorderMath（有单测），这里只负责把结果写进状态。
        val next = ReorderMath.clampOffset(dragOffsetPx + dy, from, totalCount, rowH)
        dragOffsetPx = next
        netSteps = ReorderMath.netSteps(next, rowH)
    }

    /**
     * 让位目标：被拖行跨过的行整体向反方向平移。
     *
     * **位移量用「被让位那行自己的高度」**，不是被拖行的高度、更不是写死的常量。
     * 相邻行高度不同时（比如底栏行带开关更矮、主题入口行更高），
     * 用同一位移会让被让位行与目标格的真实位置差一截，松手瞬间看得到跳动。
     * 用各自高度平移，正好让出「被拖行占位所需的空间」。
     */
    fun shiftTargetFor(index: Int): Float =
        ReorderMath.shiftFor(activeIndex, netSteps, index, rowHeightOf(index))

    /** 结束拖拽并返回净跨行数，供被拖行一次性提交顺序。 */
    fun finish(): Int {
        val steps = if (activeIndex >= 0) netSteps else 0
        activeIndex = -1
        dragOffsetPx = 0f
        netSteps = 0
        return steps
    }
}

private val LocalReorderDrag = compositionLocalOf<ReorderDragState?> { null }
private val LocalReorderIndex = compositionLocalOf { 0 }

/** 包裹一组可排序行，统一协调让位动画与松手提交。 */
@Composable
private fun ReorderGroup(
    count: Int,
    keyOf: (Int) -> Any,
    content: @Composable (index: Int) -> Unit
) {
    val density = LocalDensity.current
    // **count 作为 remember 的 key**：行数变化（底栏项增减、分类项增减）时
    // 必须重建状态，否则 totalCount 停在旧值，拖动限位与跨行步数都会算错。
    // 兜底行高 54dp 只在「还没测到任何一行」的极短窗口里用到。
    val state = remember(count) { ReorderDragState(with(density) { 54.dp.toPx() }, count) }
    Column(Modifier.fillMaxWidth()) {
        for (index in 0 until count) {
            key(keyOf(index)) {
                CompositionLocalProvider(
                    LocalReorderDrag provides state,
                    LocalReorderIndex provides index
                ) {
                    content(index)
                }
            }
        }
    }
}

@Composable
private fun ReorderableRow(
    onMove: (Int) -> Unit,
    /**
     * 整行点击。给了它，除了拖动把手之外的整行区域都可以点——设置页里
     * 带开关的行必须「点行就能切换」，否则同一个页面里有的行整行可点、
     * 有的只能戳那个小开关，手感不统一（用户明确要求过）。
     *
     * 注意把手区域**不会**被它吃掉：把手自己挂了 pointerInput，
     * 长按拖动优先，点击落不到行上。
     */
    onClick: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.RowScope.(Modifier) -> Unit
) {
    val density = LocalDensity.current
    val shadowPx = with(density) { 12.dp.toPx() }
    val shared = LocalReorderDrag.current
    val index = LocalReorderIndex.current
    val currentOnMove = rememberUpdatedState(onMove)

    val isActive = shared != null && shared.activeIndex == index
    val dragging = shared != null && shared.activeIndex >= 0
    val shiftTarget = if (isActive) 0f else (shared?.shiftTargetFor(index) ?: 0f)
    val shift by animateFloatAsState(
        targetValue = shiftTarget,
        animationSpec = MotionTokens.SettleSpring,
        label = "reorder-shift-$index"
    )

    // 手势只挂在拖动把手上，而且要长按才生效：普通上下滑动列表不会误触发排序，
    // 想直接把列表当点击区扫过去也不会把行拖走（之前按下即拖，一碰就乱）。
    //
    // 这里**不做触觉反馈**：项目口径是「全软件不震动」（参照 MyPurePlayer），
    // 拖动开始由把手变宽 + 行抬起阴影表达，视觉已经足够明确。
    val handleModifier = Modifier.pointerInput(shared, index) {
        // **先等长按，超时之前不消费任何事件。**
        //
        // 为什么不用 detectDragGesturesAfterLongPress：它从 down 事件起就占住手势，
        // 在等待长按的那几百毫秒里把事件都消费掉，父级的 clickable 永远收不到 →
        // 真机上「点行没反应、只能点开关」。改成 awaitEachGesture 自己等：
        // 长按超时之后才开始消费并进入拖拽；超时之前一个事件都不吃，点击照常上报。
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // **用官方的 awaitLongPressOrCancellation 等长按。**
            //
            // 它有明确的语义：等到长按成立返回那个 change，抬手/移动超阈值则返回 null。
            // 关键是整个等待期间**不消费事件**，所以父级的整行点击照常能收到 up。
            // 这正是 detectDragGesturesAfterLongPress 做不到的——那个从 down 起就占住手势，
            // 导致真机上行内文字区点不动、只能戳开关。
            val longPress = awaitLongPressOrCancellation(down.id)
            if (longPress == null) return@awaitEachGesture
            shared?.start(index)
            longPress.consume()
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.changedToUpIgnoreConsumed()) break
                    val dy = change.positionChange().y
                    change.consume()
                    if (dy != 0f) shared?.dragBy(dy)
                }
            } finally {
                // 无论正常抬手、取消、还是异常，都把拖拽状态收干净：
                // 只提交一次换位，且 activeIndex 一定归零，避免下一次触摸还带着残留偏移。
                val steps = shared?.finish() ?: 0
                if (steps != 0) currentOnMove.value(steps)
            }
        }
    }
    val rowInteraction = remember { MutableInteractionSource() }
    // 可点就有按压反馈；**被拖起时也算**——否则拖动中的行只有阴影、没有淡片，
    // 与「按住」的视觉割裂。
    val enabledForPress = onClick != null || isActive
    // 布局完成后把自己的真实高度报给共享状态：拖动的限位、跨行步数、让位位移
    // 全部依赖它（见 ReorderDragState 的注释）。
    val reportHeight = Modifier.onGloballyPositioned { coords ->
        shared?.reportRowHeight(index, coords.size.height.toFloat())
    }
    Box(
        Modifier
            .then(reportHeight)
            .fillMaxWidth()
            // 整行点击**挂在最外层的 Box 上，紧跟 fillMaxWidth**：
            // 这里是整行命中区最大的位置，不受行内 padding 与子项（尤其 Switch）影响。
            // 早先挂在内部 Row 上，真机实测点文字区没有反应。
            .then(
                if (onClick != null) {
                    Modifier.hapticClickable(
                        interactionSource = rowInteraction,
                        onClick = onClick
                    )
                } else Modifier
            )
            .zIndex(if (isActive) 4f else 0f)
            .graphicsLayer {
                // 松手后立即归零：让位动画只在拖拽过程中生效。
                // 否则提交新顺序的那一帧，被让位的行会从 -1 行的偏移回弹到 0，
                // 看起来就是「被替换位置的那一栏弹跳一下」。
                translationY = when {
                    isActive -> shared?.dragOffsetPx ?: 0f
                    dragging -> shift
                    else -> 0f
                }
                shadowElevation = if (isActive) shadowPx else 0f
                // **阴影必须按圆角形状投射。**
                //
                // graphicsLayer 默认 shape = RectangleShape：不给它指定形状时，
                // 投影会是一条矩形轮廓，压在这行的 19dp 圆角底色上就是
                // 「阴影比内容多出四个直角」。用户反馈的「阴影范围比实际形状小 / 形状不对」
                // 有一部分就是它。指定成同一份圆角，阴影才会贴着行本身。
                shape = SETTINGS_CARD_SHAPE
                clip = false
            }
            // 拖拽抬起时的底色。圆角跟卡片一致（19dp）：这一行被提起后脱离卡片，
            // 需要自己就是圆角才像「一张被拿起来的卡」。
            .background(
                if (isActive) MaterialTheme.colorScheme.surface else Color.Transparent,
                SETTINGS_CARD_SHAPE
            )
            // 按压淡片：挂在 Box 上，覆盖整行视觉（与点击区同一节点范围）。
            // 只在有 onClick 时显示——不可点的行不该有「按下去」的反馈。
            //
            // **半径必须用卡片值（19dp），不是默认的 14dp。**
            // 卡片内部已经不再留纵向内边距，行节点与卡片内区一样大；
            // 淡片再按 14dp 画，四角就比卡片的 19dp 更"方"，
            // 视觉上会从圆角外侧透出一圈更方的边——用户看到的就是
            // 「文件分类的淡片与其它淡片不一样」。
            // 高亮由卡片绘制（见 SettingsSection）：行自己的绘制范围永远等于自己，
            // 贴不到卡片两侧，也决定不了最外层圆角。pressFeedback 内部完成测量与提交。
            .pressFeedback(
                rowInteraction,
                enabled = enabledForPress,
                // 被拖起的那一行在整个拖动过程中保持高亮（见 forceLit 的注释）。
                forceLit = isActive,
                // **被拖起时亮片必须由本行自己画，不能交给外层卡片。**
                //
                // 卡片层的高亮位置来自行的 `onGloballyPositioned`（布局坐标，
                // 相对卡片上沿）。而被拖起的行是靠 `graphicsLayer.translationY`
                // 移动的——那是绘制层位移，**不改变布局坐标**。于是卡片按旧坐标
                // 画亮片：行已经跟手滑走了，亮片却留在下层原位不动，
                // 正是用户说的「拖拽时的亮片到下层固定了」。
                // 拖起时改由本行绘制，亮片在 graphicsLayer 内部，自然跟着 translationY 走。
                useCardHighlight = !isActive,
                radius = SETTINGS_CARD_RADIUS,
                // **可拖拽行全程不缩放，淡片宽度恒定。**
                //
                // 缩放来自 graphicsLayer.scaleX/scaleY，会把这一节点上的淡片一起缩小。
                // 拖拽时序是「按下 →（等长按 ~400ms）→ 拖拽成立」：长按成立前 forceLit
                // 仍为 false、scaled=true，行先缩到 0.985（亮片左右收缩）；长按成立后
                // forceLit=true、scaled=false，又弹回 1f。录屏里看到的「亮片先收缩再
                // 恢复」就是这两个状态之间的来回。这类行已经靠 translationY + 阴影
                // 表达「拿起来了」，不需要缩放；把 pressedScale 固定为 1f，从按下的
                // 第一帧起就不缩，整个拖拽过程亮片宽度不变。
                pressedScale = 1f
            )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            content(handleModifier)
        }
    }
}

@Composable
private fun TabSettingRow(tab: TabKey, state: MyFileBoxState, onToggle: () -> Unit, onMove: (Int) -> Unit) {
    val visible = when (tab) {
        TabKey.LOCAL -> state.prefs.showLocal
        TabKey.SYNO -> state.prefs.showSyno
        TabKey.NET -> state.prefs.showNet
    }
    val label = when (tab) {
        TabKey.LOCAL -> "本地文件"
        TabKey.SYNO -> "群晖文件"
        TabKey.NET -> "网络文件"
    }
    val icon = when (tab) {
        TabKey.LOCAL -> Icons.Outlined.Folder
        TabKey.SYNO -> Icons.Outlined.Cloud
        TabKey.NET -> Icons.Outlined.Wifi
    }
    ReorderableRow(onMove, onClick = onToggle) { handleModifier ->
        // 把手放行首：与右侧开关拉开距离，长按拖拽时不会顺手把开关拨掉。
        // **整行可点**（onClick = onToggle）：点行上任何位置都能切换显示状态，
        // 不必精确戳那个小开关——设置页里带开关的行统一按这个口径。
        ReorderHandle(handleModifier)
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(if (visible) "显示在底栏" else "已隐藏", fontSize = 12.sp, color = MutedText)
        }
        // 开关自身仍可点，但不再吃掉整行的点击：
        // Switch 会消费掉落在它身上的点击，这是系统控件的既定行为，
        // 两处都指向同一个 onToggle，所以点哪儿结果一致。
        Switch(checked = visible, onCheckedChange = { onToggle() }, modifier = Modifier.padding(start = 2.dp))
    }
}

/**
 * 分类排序网格（4 列 × 2 行）。
 * 格子照首页分类卡的比例画（彩色圆角块 + 名称），拖动时其它格子实时让位，
 * 松手就落定 —— 这里看到的就是首页成品，不必来回切页确认顺序。
 */
@Composable
private fun CategoryOrderGrid(order: List<String>, onMove: (from: Int, to: Int) -> Unit) {
    val density = LocalDensity.current
    val columns = 4
    // 行距收紧：格内上下留白与首页共用 CategoryTilePaddingY（5dp），
    // 格子间只留 4dp，于是两行文字与图标之间的视觉空隙 = 5+4+5 = 14dp。
    // 之前 82dp 格高 + 8dp 内边距 + 8dp 格间距，实际空隙有 30dp 以上（截图红框），
    // 且 Center 还会把 82dp 的余量再均分到上下，越撑越松。
    val gap = 4.dp
    // 内容 = 44 图标 + 5 间距 + 15 名称行 = 64dp；加上下各 5dp 留白恰好 74dp，
    // 不靠居中分配余量，上下严格对称。
    val cellHeight = 74.dp

    var from by remember { mutableIntStateOf(-1) }
    var to by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

    // 让位规则：落在 from 与 to 之间的格子整体后退一格，和松手后的最终顺序一致。
    fun slotOf(index: Int): Int {
        if (from < 0 || index == from) return index
        return when {
            from < to && index in (from + 1)..to -> index - 1
            to < from && index in to until from -> index + 1
            else -> index
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
        val cellWidth = (maxWidth - gap * (columns - 1)) / columns
        val rows = (order.size + columns - 1) / columns
        val stepX = with(density) { (cellWidth + gap).toPx() }
        val stepY = with(density) { (cellHeight + gap).toPx() }
        val cellW = with(density) { cellWidth.toPx() }
        val cellH = with(density) { cellHeight.toPx() }

        Box(Modifier.fillMaxWidth().height(cellHeight * rows + gap * (rows - 1))) {
            // 槽位 → 像素坐标。位置只有这一个来源，松手前后不会各算一套。
            val pitchX = with(density) { (cellWidth + gap).toPx() }
            val pitchY = with(density) { (cellHeight + gap).toPx() }
            fun cellPos(slotIndex: Int) =
                Offset(pitchX * (slotIndex % columns), pitchY * (slotIndex / columns))

            order.forEachIndexed { index, name ->
                key(name) {
                    val slot = slotOf(index)
                    val dragging = from == index
                    // 拖拽中位置直接跟手（snap 不插值），松手后 spring 收到槽位中心：
                    // 动画的起点就是手指最后的落点，只需走半格以内的吸附距离，
                    // 不会像以前那样从原槽位整个滑向新位置（那正是「松手回弹一下」的原因）。
                    val target = if (dragging) cellPos(index) + dragOffset else cellPos(slot)
                    val pos by animateOffsetAsState(
                        targetValue = target,
                        animationSpec = if (dragging) {
                            snap()
                        } else {
                            MotionTokens.SnapSpring
                        },
                        label = "cat-pos-$name"
                    )
                    CategoryGridTile(
                        name = name,
                        width = cellWidth,
                        height = cellHeight,
                        dragging = dragging,
                        modifier = Modifier
                            // offset 必须在 pointerInput 之前：手势的命中区要跟着格子一起位移，
                            // 反过来会把所有格子的点击区叠在网格左上角（抓到最后一个格子）。
                            .offset { IntOffset(pos.x.roundToInt(), pos.y.roundToInt()) }
                            .zIndex(if (dragging) 2f else 1f)
                            .pointerInput(name, index) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        from = index
                                        to = index
                                        dragOffset = Offset.Zero
                                    },
                                    onDragEnd = {
                                        val f = from
                                        val t = to
                                        from = -1
                                        to = -1
                                        dragOffset = Offset.Zero
                                        if (f >= 0 && t >= 0 && f != t) onMove(f, t)
                                    },
                                    onDragCancel = {
                                        from = -1
                                        to = -1
                                        dragOffset = Offset.Zero
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount
                                        val start = from
                                        if (start >= 0) {
                                            // 用被拖格中心点落在哪个槽位判定目标，手指偏一点也不跳。
                                            val cx = (start % columns) * stepX + cellW / 2 + dragOffset.x
                                            val cy = (start / columns) * stepY + cellH / 2 + dragOffset.y
                                            val col = (cx / stepX).toInt().coerceIn(0, columns - 1)
                                            val row = (cy / stepY).toInt().coerceIn(0, rows - 1)
                                            to = (row * columns + col).coerceIn(0, order.lastIndex)
                                        }
                                    }
                                )
                            }
                    )
                }
            }
        }
    }
}

/** 网格里的单个分类：彩色圆角块 + 名称，比例与首页分类卡一致。 */
@Composable
private fun CategoryGridTile(
    name: String,
    width: Dp,
    height: Dp,
    dragging: Boolean,
    modifier: Modifier = Modifier
) {
    val visual = categories.firstOrNull { it.name == name }
    val icon = visual?.icon ?: Icons.Outlined.Folder
    val tint = visual?.tint ?: MaterialTheme.colorScheme.primary
    // **上下留白只由一个显式 padding 提供，必然相等。**
    //
    // 之前是「固定 82dp 高 + Column 居中」：留白 = (格子高 − 内容高)/2，
    // 而内容高受字体行高与抗锯齿影响并不稳定，居中算出来的两侧就不严格相等
    //（用户连续两轮反馈「底部更大」）。
    // 现在格子高度仍固定（保证网格对齐），但内容改为**铺满可用高度**，
    // 上下各给 8dp 显式内边距 —— 上下留白不再依赖任何测量差值。
    Box(
        modifier
            .size(width, height)
            .graphicsLayer {
                val s = if (dragging) 1.07f else 1f
                scaleX = s
                scaleY = s
            }
            .then(
                if (dragging) {
                    // **拖动高亮与按压高亮必须是同一个颜色。**
                    //
                    // 早先这里用 surfaceVariant 55%，而手指按住时用的是 pressFill()
                    // （亮色主色 20% / 深色白 12%）——同一块磁贴"按着"和"拖着"是两种色，
                    // 用户反馈的「分类图标拖动时亮片颜色不对」就是它。
                    // 现在两者统一走 pressFill()。
                    //
                    // 不用 clip + background：clip 会为这个格子建一个边界为方的离屏图层，
                    // 浅色主题下圆角外侧会透出直角边（正是 GlassPress 注释里记过的坑）。
                    // 改成按圆角路径直接填色。
                    val dragFill = pressFill()
                    val dragShape = RoundedCornerShape(16.dp)
                    Modifier.drawBehind {
                        val outline = dragShape.createOutline(size, layoutDirection, this)
                        drawPath(
                            Path().apply { addOutline(outline) },
                            dragFill
                        )
                    }
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        // 内容与首页磁贴完全同构，上下留白共用 CategoryTilePaddingY：
        // 64dp 内容 + 5+5dp padding = 74dp，正好等于 cellHeight，不残留任何余量，
        // 因此上下空隙严格相等，也不会出现「底部更松」。
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxHeight()
                .padding(vertical = CategoryTilePaddingY)
        ) {
            Box(
                Modifier
                    .size(CategoryIconSize)
                    .clip(RoundedCornerShape(CategoryIconRadius))
                    .background(tint),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(CategoryIconGlyphSize))
            }
            // 与首页磁贴共用同一样式：压掉行高 + 关掉字体自带的上下留白。
            // 否则即使上下 padding 相等，字形下方的那段 font padding 仍会让底部更厚。
            Text(
                name,
                style = CategoryTextStyle,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // 与首页磁贴同一个口径（CategoryIconTextGap = 5dp），两页行距一致。
                modifier = Modifier.padding(top = CategoryIconTextGap)
            )
        }
    }
}

@Composable
private fun DefaultTabRow(current: TabKey, onSelect: (TabKey) -> Unit) {
    // 用户 2026-12-18：「去除默认启动页的标题，把上方启动换成默认启动页」。
    // 分区标题已由 SettingsSection("启动") 改为 SettingsSection("默认启动页")，
    // 这里原先那行同名小标题去掉，避免同一分区里「默认启动页」出现两次。
    SettingsSegmentedRow(
        options = listOf(TabKey.LOCAL to "本地", TabKey.SYNO to "群晖", TabKey.NET to "网络"),
        selected = current,
        onSelect = onSelect
    ) { value, label ->
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (value == current) FontWeight.Bold else FontWeight.Normal,
            color = if (value == current) MaterialTheme.colorScheme.primary else MutedText
        )
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String, onClick: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        // 高亮由卡片统一绘制（同 ReorderableRow）。
                        .pressFeedback(interaction)
                        .hapticClickable(
                            interactionSource = interaction,
                                        onClick = onClick
                        )
                } else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) }
        Column(Modifier.weight(1f).padding(start = 11.dp)) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, fontSize = 12.sp, color = MutedText, modifier = Modifier.padding(top = 1.dp))
        }
        trailing?.invoke()
    }
}

@Composable
fun SubPageHeader(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        // 行高钉死 40dp：普通态右侧可能是 48dp 的菜单按钮，选择态是 40dp 的全选，
        // 不固定会让顶栏在两态间差 8dp，页面内容跟着上下动。
        Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 14.dp),
        // 返回图标、标题、右侧操作三者垂直居中对齐；
        // 返回按钮改成了无底板纯图标，若不对齐会明显偏上。
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleBackButton(onClick = onBack)
        Text(
            title,
            // 19sp：与浏览页（基准）一致。24sp 只在「传输」这种二级页标题上显得过大，
            // 且与选择态的「已选择 N 项」字号不一致，跨页对照就是没对齐。
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 24.sp,
            maxLines = 1,
            // 间隔 11dp：与 BrowseScreen 的标题起始位置（14 + 40 + 11 = 65dp）一致。
            // 所有二级页、传输页、浏览页由此共用同一条标题竖线；
            // 选择态的「已选择 N 项」也在这一条线上，切换时不会左右挪。
            modifier = Modifier.weight(1f).padding(start = 11.dp)
        )
        trailing?.invoke()
    }
}

private fun themeSubtitle(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "跟随系统"
    ThemeMode.LIGHT -> "日间"
    ThemeMode.DARK -> "夜间"
}

@Composable
fun AboutScreen(vm: AppViewModel) {
    var showLicenses by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // 返回箭头固定（3.9.16），不随内容滚走。
        SubPageHeader("关于", { vm.closeScreen() }) { HeaderOverflow(vm, hideNavigation = true, showSettings = false) }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 30.dp)
        ) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                // 点顶部图标或 MyFileBox 标题跳开源仓库（1.0.0）。
                val uriHandler = LocalUriHandler.current
                val openRepo: () -> Unit = {
                    runCatching { uriHandler.openUri(GitHubUpdater.REPO_PAGE) }
                }
                AppBrandIcon(
                    modifier = Modifier.size(78.dp).clickable(onClick = openRepo),
                    shape = RoundedCornerShape(23.dp),
                    contentDescription = "MyFileBox 开源仓库"
                )
                Text(
                    "MyFileBox",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(top = 10.dp).clickable(onClick = openRepo)
                )
                Text("群晖 NAS 文件管理客户端", fontSize = 12.sp, color = MutedText, modifier = Modifier.padding(top = 2.dp))
                Text(
                    "直连 NAS · 本地优先",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Text("版本 ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = MutedText, modifier = Modifier.padding(top = 5.dp, bottom = 12.dp))
            }
        }
        item { AboutSection("功能范围", "本地文件、群晖 NAS 与 WebDAV / SMB / FTP / SFTP 网络位置统一管理。支持跨端下载与上传，同端复制与移动。") }
        item { AboutSection("技术栈", "Kotlin + Jetpack Compose + Material 3，模块化 core / apps:android。") }
        item { AboutSection("安全与隐私", "账号与连接信息加密保存在本机；文件直连 NAS / WebDAV / SMB / FTP，不上传第三方服务器。") }
        item { AboutSection("声明", "MyFileBox 为独立开发的第三方客户端，与相关品牌厂商均无关联。") }
        item {
            SettingsSection("开源许可") {
                Text(
                    "MyFileBox 以 MIT 协议开源。使用、修改与分发须保留版权及许可声明；软件按「原样」提供，不作担保。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
        item {
            SettingsSection("第三方组件") {
                Text(
                    "AndroidX / Compose、Kotlin、OkHttp、SMBJ、Apache Commons、zip4j 采用 Apache-2.0；" +
                        "JSch 采用 BSD 3-Clause；SLF4J、MBassador、Bouncy Castle 采用 MIT 式许可。详情查看完整许可。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .hapticClickable { showLicenses = true }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("查看完整许可", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        item {
            SettingsSection("更新") {
                // **整行可点**：开关行给了 onClick，点行任意位置都能切换。
                // 早先只绑在 trailing 的 Switch 上，用户只能精确戳那个小开关，
                // 与设置页其它开关行的手感不一致（用户反馈「点击范围不一致」）。
                SettingRow(
                    Icons.Outlined.SystemUpdate,
                    "启动时检查更新",
                    "每次冷启动自动检查一次",
                    onClick = { vm.setUpdateCheckStartup(!vm.updateCheckOnStartup()) },
                    trailing = {
                        Switch(
                            checked = vm.updateCheckOnStartup(),
                            onCheckedChange = { vm.setUpdateCheckStartup(it) }
                        )
                    }
                )
                SettingRow(
                    Icons.Outlined.Refresh,
                    "检查更新",
                    "当前版本 ${BuildConfig.VERSION_NAME}",
                    onClick = { vm.checkForUpdate(manual = true) }
                )
                SettingRow(
                    Icons.Outlined.History,
                    "更新日志",
                    "查看历史版本的更新内容",
                    onClick = { vm.loadUpdateLog() }
                )
            }
        }
        }
    }
    if (showLicenses) {
        LicenseDialog(onDismiss = { showLicenses = false })
    }
}

/**
 * 开源许可全文弹窗。
 *
 * 许可文本放在 assets/licenses 下随安装包分发，这里只是读出来给用户看 ——
 * 分发合规靠的是「包里确实带着这几份文本」，而不是页面上写一句组件名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LicenseDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val docs = remember {
        listOf(
            "组件声明" to "licenses/THIRD-PARTY.txt",
            "Apache-2.0" to "licenses/Apache-2.0.txt",
            "MIT" to "licenses/MIT.txt",
            "BSD 3-Clause" to "licenses/JSch-BSD.txt",
            "Bouncy Castle" to "licenses/BouncyCastle.txt"
        )
    }
    var texts by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(context) {
        texts = withContext(Dispatchers.IO) {
            docs.map { (_, path) ->
                runCatching {
                    context.assets.open(path).bufferedReader().use { it.readText() }
                }.getOrDefault("许可文本读取失败，请从项目仓库查看。")
            }
        }
    }
    // 参考 MySafePass：正文用 HorizontalPager 跟手左右翻页，标签只负责跳页。
    // 自定义外壳替掉 M3 AlertDialog：后者标题/正文/按钮各有约 24dp 内边距，
    // 许可弹窗只有标题 + 标签 + 正文 + 关闭，套上来上下空白过大。这里复用
    // 全应用统一的弹窗底色与描边（dialogContainerColor / cardOutlineColor），留白自定。
    val pagerState = rememberPagerState(pageCount = { docs.size })
    // 标签行要跟着当前页自动滚动：否则右滑到被隐藏的标签时，标签仍停在左侧，
    // 用户看不到自己已经切到哪一项（用户 2026-12-21：隐藏的标签不会滑出来）。
    val tabScroll = rememberScrollState()
    val tabBounds = remember { mutableMapOf<Int, Pair<Int, Int>>() }
    LaunchedEffect(pagerState.currentPage) {
        val (start, width) = tabBounds[pagerState.currentPage] ?: return@LaunchedEffect
        val viewport = tabScroll.viewportSize
        val target = when {
            start < tabScroll.value -> start
            start + width > tabScroll.value + viewport -> start + width - viewport
            else -> null
        }
        if (target != null) tabScroll.animateScrollTo(target.coerceAtLeast(0))
    }
    // 点标签才淡入一次；拖拽翻页不改 fadeTick，避免快速滑动时正文反复空白。
    var fadeTick by remember { mutableIntStateOf(0) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(fadeTick) {
        if (fadeTick > 0) {
            fade.snapTo(0f)
            fade.animateTo(1f, MotionTokens.FadeIn)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .background(dialogContainerColor(), RoundedCornerShape(20.dp))
                .border(1.dp, cardOutlineColor(), RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text("开源许可", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            // 标签行可横向滚动：字号放大后 5 个标签仍不会被裁掉。
            Row(
                Modifier.fillMaxWidth().horizontalScroll(tabScroll).padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                docs.forEachIndexed { i, (label, _) ->
                    val on = i == pagerState.currentPage
                    Text(
                        label,
                        fontSize = 12.sp,
                        maxLines = 1,
                        color = if (on) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .background(
                                if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .hapticClickable {
                                scope.launch { pagerState.scrollToPage(i) }
                                fadeTick++
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .onGloballyPositioned { coords ->
                                tabBounds[i] = coords.positionInParent().x.toInt() to coords.size.width
                            }
                    )
                }
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .alpha(fade.value)
            ) { page ->
                Text(
                    texts.getOrElse(page) { "正在读取…" },
                    fontSize = 11.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogTextButton(text = "关闭", onClick = onDismiss)
            }
        }
    }
}

/**
 * 关于页里的一段说明：小标题在块外，正文放进圆角区域块。
 *
 * 与设置页的 [SettingsSection] 同一套写法，靠块与块之间的留白区分段落，
 * 不在块内画分隔线——标题和正文本来就是一段话，中间横一条线只会显得断。
 */
@Composable
private fun AboutSection(title: String, body: String) {
    SettingsSection(title) {
        Text(
            body,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp)
        )
    }
}

/**
 * 「打开方式」里某一类文件的图标。
 *
 * key 可能是大类（audio / video / image），也可能是具体 MIME，所以按前缀和关键字判断；
 * 全部落到同一个「文档」图标时，用户只能逐行读文字才分得清是压缩包还是安装包。
 */
private fun openTypeIcon(key: String): ImageVector = when {
    key == "audio" -> Icons.Outlined.LibraryMusic
    key == "video" -> Icons.Outlined.Videocam
    key == "image" || key.startsWith("image/") -> Icons.Outlined.ImageIcon
    key.contains("zip") || key.contains("rar") || key.contains("7z") ||
        key.contains("tar") || key.contains("gzip") -> Icons.Outlined.FolderZip
    key.contains("pdf") -> Icons.Outlined.PictureAsPdf
    key.contains("android.package") -> Icons.Outlined.Android
    else -> Icons.Outlined.Description
}


