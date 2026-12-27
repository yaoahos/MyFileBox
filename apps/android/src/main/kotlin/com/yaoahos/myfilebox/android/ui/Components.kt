package com.yaoahos.myfilebox.android.ui

import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.yaoahos.myfilebox.core.FileEntry
import com.yaoahos.myfilebox.core.FileKind
import com.yaoahos.myfilebox.core.FolderCard
import com.yaoahos.myfilebox.core.TabKey
import com.yaoahos.myfilebox.android.R
import com.yaoahos.myfilebox.android.data.ExtractConflict
import com.yaoahos.myfilebox.android.data.LocalRepository
import kotlinx.coroutines.launch
import com.yaoahos.myfilebox.android.ui.theme.semanticColors
/** 选择态统一提示：此时轻点和长按都是勾选/取消，长按无额外效果，别再误导用户。 */
/**
 * 选择态不再有任何提示文案。
 *
 * 早先在标题下写「轻点勾选或取消 · 右上角可全选」，是给第一次多选的用户解释交互；
 * 但选择态本身已经把「已选择 N 项」放大到标题、右上角就是全选图标，这行字纯属噪声，
 * 还会把标题栏撑成两行、进入选择态时导致页面高度变化（用户反馈的「跳一下」）。
 * 统一删除。
 */
internal const val SELECTING_HINT = ""


val SoftBlue = Color(0xFFEAF1FF)
val BlueDeep = Color(0xFF1453D6)
val MutedText = Color(0xFF7B879C)
val CardShape = RoundedCornerShape(20.dp)

/**
 * 列表行的图标尺寸（**唯一来源**，文件与文件夹必须相同）。
 *
 * 用户 2026-12-17：「列表展示时文件夹与文件图标错开没对齐」+「两个都 42」。
 *
 * 之前的来回：
 *  · 原版 36 / 38（文件夹比文件大 2dp —— 就已经错开了，只是幅度小）；
 *  · 2026-12-15 用户要求「图标放大一点，有时候还没标题高」，改成 42 / 44，
 *    差距仍是 2dp，放大后反而更明显；
 *  · 今天先缩回 36 / 38，用户仍判「没对齐」。
 *
 * 结论：**两者尺寸必须完全相同**，1~2dp 的差异在同行并排时肉眼就能看出错位。
 * 取 42dp（保留 2026-12-15 的「放大」诉求，同时消掉差异）。
 * 回收站列表用同一常量，避免那里再出现第三种尺寸。
 */
internal const val LIST_ICON_DP = 42

/**
 * 列表 / 宫格 / 搜索 / 回收站元信息行的统一分隔符（2026-12-17 用户要求：全软件只留一套）。
 * 取间隔号「·」而不是竖线：小字号灰字的中间点更轻、更省横向空间（元信息行本身已经
 * 排了日期 + 时间 + 大小，竖线在窄屏上会先被截断），且搜索 / 回收站 / 传输早就用它。
 */
internal const val META_SEP = " · "

// 宫格的尺寸常量已删除：用户 2026-12-17 要求「宫格展示时标题与图标空隙过大」还原，
// 三处宫格（首页 HomeFileTile/FolderTile、目录页 BrowserScreen、回收站 RecycleScreen）
// 都改回了原版（v1.1.9）的写死值（40/36 与 46/42、46/36）。
// 保留这一行说明，避免以后有人再抽出「统一放大」的常量又造成空隙。

/**
 * 页面主标题。
 *
 * [compact] 为 true 时用二级页标题的字号（19sp）而不是 30sp。
 *
 * 首页在选择态会显示「已选择 N 项」——这是**状态提示**，不是页面标题。
 * 早先它沿用 30sp 的页面标题字号，而浏览页 / 回收站 / 搜索 / 传输的选择态
 * 都是 19sp，同一句文案在首页比别处大一圈。现在选择态传 compact=true，
 * 「已选择 N 项」在全应用统一到 19sp。
 */
@Composable
fun PageTitle(
    title: String,
    subtitle: String? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    compact: Boolean = false
) {
    val titleSize = if (compact) 19.sp else 30.sp
    val titleLineHeight = if (compact) 24.sp else 36.sp
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = titleSize,
                fontWeight = if (compact) FontWeight.Bold else FontWeight.ExtraBold,
                letterSpacing = if (compact) 0.sp else (-0.6).sp,
                // 行高必须写死，不能用默认值。
                //
                // 默认行高按「字体 + 字号」推出来，而中文字形（如「本地文件」）与
                // 含数字的字形（如「已选择 1 项」）实测上沿高度差 3~4px：
                // 真机录屏逐帧测，普通态标题中心在 118、选择态在 121.5。
                // 肉眼就是这个「标题没有水平对齐」。给死行高后，
                // 两种文案的文本框高度一致，垂直中心不再随内容变化。
                lineHeight = titleLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun SectionTitle(title: String, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun FileRow(
    file: FileEntry,
    selected: Boolean = false,
    selecting: Boolean = false,
    onLongClick: () -> Unit = {},
    onMore: (() -> Unit)? = null,
    onUnfavorite: (() -> Unit)? = null,
    subtitle: String? = null,
    /** 首页不挂每项的三点：长按即进入多选，操作都收在底栏。 */
    showMore: Boolean = false,
    /**
     * 是否加载图片 / 视频缩略图。
     *
     * **搜索结果必须传 false。** 一次搜索可能回来几百上千条，缩略图是「每行一次
     * 远端 HTTP 请求」：列表一边滚一边发请求，既拖慢首屏又把带宽（尤其走中继时）
     * 全吃掉——这是「群晖搜索比 DS file 慢得多」的一个直接原因，
     * DS file 的搜索结果本来也只用类型图标。
     */
    thumbs: Boolean = true,
    /**
     * 是否把点击延后 [PressFeedback.ACTION_DELAY_MS] 再执行。
     *
     * **默认 false。** 延后原本是为了「先闪后跳」：抬起与跳页落在同一帧时，
     * 承载淡片的组合当场销毁，淡片一次都画不出来。但那 120ms 会被读成「点了没反应」，
     * 而且宫格（`FileGridCard`）一直是立即跳转 —— 同一次点击，宫格飞快、列表慢半拍，
     * 用户的原话是「点击网格进入特别快，点击列表总感觉顿一下」。
     *
     * 现在统一为立即跳转：跳页 300ms 的转场本身就会把新页面淡入并盖住旧内容，
     * 淡片在抬起那一帧已经由 [collectPressedWithTap] 点亮，视觉上不缺那一下。
     * 保留开关是为了极少数确实需要「先亮再跳」的调用点仍能显式开启。
     */
    deferredClick: Boolean = false,
    /**
     * 行的裁剪形状。
     *
     * 默认 12dp 圆角，用于「每行独立成卡」的列表（文件夹页、回收站等）。
     * 传 [RectangleShape] 时行不再自带圆角——用于「多行拼成一整块卡片」的场景
     * （搜索结果、日期分组），否则每行的圆角之间会露出底色，看起来像分割线。
     */
    /**
     * 这条是否被系统相册云备份放回来过。
     *
     * 为 true 时图标右上角挂一个可点击的红色感叹号，点它解释来由；
     * **点行本体仍然是打开文件**——标记只做告知，不占用主操作。
     */
    restoredMark: Boolean = false,
    onRestoredMarkClick: (() -> Unit)? = null,
    rowShape: Shape = RoundedCornerShape(12.dp),
    /**
     * 选中态的圆角。
     *
     * 与 [rowShape] 分开：`rowShape` 决定「行与行之间有没有缝」（矩形拼接才无缝），
     * 而选中框/选中底色仍需要圆角，否则在整块卡片里选中一行会变成直角矩形，
     * 既与卡片圆角不搭、又会与相邻行的选中框叠在一起。
     */
    selectionShape: Shape = RoundedCornerShape(12.dp),
    onClick: () -> Unit
) {
    val shape = rowShape
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val selFill = MaterialTheme.colorScheme.primaryContainer
    val actualClick = if (deferredClick) rememberFlashClick(onClick) else onClick
    // 列表行的按压亮片：早先只有宫格磁贴有 pressFeedback，列表行只有
    // hapticCombinedClickable（indication=null），点下去既无系统波纹也无亮片——
    // 用户反馈「列表展示时点击没有反馈的亮片」。这里补上，圆角跟行形状一致。
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .pressFeedback(interaction, radius = 12.dp)
            // 选中态**用绘制而不是背景/边框修饰符**。
            //
            // 原因有两个，都是之前「选中框直角、还会重叠」的直接成因：
            // 1. `Modifier.border` 画在行的外边界上，两行都选中时两条边刚好贴在一起，
            //    视觉上就是一条粗线压着两个框；
            // 2. 搜索结果是矩形拼接（`rowShape = RectangleShape`），
            //    连带的选中框也成了直角，和卡片 20dp 圆角完全不搭。
            //
            // 现在把底色与描边**内缩 1.5dp** 画在行内部：圆角固定 10dp、与相邻行留出缝，
            // 并且是纯绘制——不新增 padding，行高不变，所以不会引起列表跳动。
            .drawBehind {
                if (!(selected || selecting)) return@drawBehind
                val inset = 1.5.dp.toPx()
                val radius = 10.dp.toPx()
                val tl = Offset(inset, inset)
                val sz = Size(size.width - inset * 2, size.height - inset * 2)
                if (selected) {
                    drawRoundRect(
                        color = selFill.copy(alpha = 0.5f),
                        topLeft = tl,
                        size = sz,
                        cornerRadius = CornerRadius(radius, radius)
                    )
                    drawRoundRect(
                        color = primary,
                        topLeft = tl,
                        size = sz,
                        cornerRadius = CornerRadius(radius, radius),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                } else {
                    drawRoundRect(
                        color = outline.copy(alpha = 0.5f),
                        topLeft = tl,
                        size = sz,
                        cornerRadius = CornerRadius(radius, radius),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
            }
            .hapticCombinedClickable(
                interactionSource = interaction,
                onClick = actualClick, onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 图标本体（图片/视频走缩略图，标记由 FileThumb 画在正中间）。
        // thumbs=false 时（搜索结果）不加载缩略图，标记也就不显示——搜索结果本来
        // 只用来定位，不承担「要不要去相册处理」的告知职责。
        IconTile(
            file.kind, LIST_ICON_DP,
            file = if (thumbs) file else null,
            restoredMark = restoredMark,
            onRestoredMarkClick = onRestoredMarkClick,
            // 长按感叹号区照样进操作栏：标记只是「点一下看解释」，
            // 不能让它在正中挖走一块长按热区。
            onRestoredMarkLongClick = onLongClick
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            // 与文件夹行（FolderListRow）完全同一套：13sp / Medium、左内边距 12dp、
            // 元信息 12sp 且顶部 2dp（用户 2026-12-17：「样式要跟文件夹一样」）。
            Text(file.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                // maxLines = 1 时必须给 overflow：默认是 Clip，超长会被**硬剪**，
                // 于是 `文件夹 · 时间 · 大小` 里的「大小」整段消失、只留下一个悬空的
                // 「 · 」结尾（真机截图就是这样）。给 Ellipsis 至少能看出「还有内容」。
                Text(subtitle, fontSize = 12.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            } else {
                FileMetaLine(file, Modifier.padding(top = 2.dp), fontSize = 12.sp)
            }
        }
        if (selected) {
            SelectedCheck(modifier = Modifier.size(19.dp))
        } else if (onUnfavorite != null) {
            IconButton(onClick = onUnfavorite, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Filled.Star,
                    "取消收藏",
                    tint = semanticColors().star,
                    modifier = Modifier.size(19.dp)
                )
            }
        } else if (onMore != null) {
            // 行级「更多」。选择态下不显示：那时点一行是继续勾选，
            // 多一个三点按钮只会让人误点到菜单。
            IconButton(onClick = onMore, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Outlined.MoreVert,
                    "更多",
                    tint = MutedText,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
fun IconTile(
    kind: FileKind,
    size: Int = 40,
    file: FileEntry? = null,
    useThumb: Boolean = true,
    /** 见 [FileThumb.restoredMark]：缩略图正中压感叹号（替换视频播放三角）。 */
    restoredMark: Boolean = false,
    onRestoredMarkClick: (() -> Unit)? = null,
    /** 见 [FileThumb.onRestoredMarkLongClick]：长按感叹号区转发到行的长按（操作栏）。 */
    onRestoredMarkLongClick: (() -> Unit)? = null
) {
    // 图片 / 视频且持有真实 FileEntry 时显示缩略图；FileThumb 的回退使用
    // useThumb = false，避免再次回到这里造成递归。
    if (useThumb && file != null && (kind == FileKind.IMAGE || kind == FileKind.VIDEO)) {
        FileThumb(
            file = file,
            size = size.dp,
            dark = isSystemInDarkTheme() || MaterialTheme.colorScheme.background.luminance() < 0.5f,
            restoredMark = restoredMark,
            onRestoredMarkClick = onRestoredMarkClick,
            onRestoredMarkLongClick = onRestoredMarkLongClick
        )
        return
    }
    val dark = isSystemInDarkTheme() || MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (lightBg, lightTint) = fileTint(kind)
    // 清单 2：深色模式同样用完整浅彩底板 + 彩色图标，不再降透明度变成灰白。
    val bg = lightBg
    val tint = lightTint
    val shape = RoundedCornerShape((size / 3.4).dp)
    Box(
        Modifier.size(size.dp).clip(shape),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.matchParentSize().background(bg, shape))
        if (kind == FileKind.FOLDER) {
            FolderGlyph((size * 0.68f).toInt())
        } else {
            Icon(fileIcon(kind), null, tint = tint, modifier = Modifier.size((size * 0.48f).dp))
        }
    }
}

/** 与 LocalRepository.extractArchive 支持的格式保持一致。 */
fun isArchiveName(name: String): Boolean {
    val lower = name.lowercase()
    return lower.endsWith(".zip") || lower.endsWith(".7z") || lower.endsWith(".tar") ||
        lower.endsWith(".tar.gz") || lower.endsWith(".tgz")
}

fun fileIcon(kind: FileKind): ImageVector = when (kind) {    FileKind.IMAGE -> Icons.Outlined.Image
    FileKind.VIDEO -> Icons.Outlined.VideoFile
    FileKind.DOCUMENT -> Icons.Outlined.Description
    FileKind.PDF -> Icons.Outlined.PictureAsPdf
    FileKind.SHEET -> Icons.Outlined.TableChart
    FileKind.AUDIO -> Icons.Outlined.Audiotrack
    FileKind.ARCHIVE -> Icons.Outlined.FolderZip
    FileKind.APK -> Icons.Outlined.Android
    FileKind.FOLDER -> Icons.Outlined.Folder
    FileKind.UNKNOWN -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

/**
 * 文件类型配色：底板是明确的浅彩、图标是饱和彩色。
 * 清单 2：禁止任何灰白 / 类白灰色文件图标——旧的 UNKNOWN 用 0xFF697891 灰蓝，
 * 看起来像没加载出来的占位图；底板也不能近白，否则整体观感偏「损坏」。
 *
 * 文件夹单独处理：它是出现频率最高的条目（首页文件夹区、目录列表、面包屑），
 * 必须跟随主题色，否则用户换了配色后满屏仍是品牌蓝。其余类型保留各自的
 * 专属色——它们承担的是「区分文件类型」的信息，跟着主题走会全部变成同一个色调。
 */
@Composable
fun fileTint(kind: FileKind): Pair<Color, Color> {
    if (kind == FileKind.FOLDER) {
        val primary = MaterialTheme.colorScheme.primary
        // 底板用主题色的极浅叠加，保证「浅彩底 + 饱和图标」的层次不被拉平。
        val plate = primary.copy(alpha = 0.14f).compositeOver(MaterialTheme.colorScheme.surface)
        return plate to primary
    }
    return fileTintByKind(kind)
}

private fun fileTintByKind(kind: FileKind): Pair<Color, Color> = when (kind) {
    FileKind.IMAGE -> Color(0xFFD6E4FF) to Color(0xFF2B6BEF)
    FileKind.VIDEO -> Color(0xFFE4DBFF) to Color(0xFF7146E0)
    FileKind.DOCUMENT -> Color(0xFFD2E9FF) to Color(0xFF1878C4)
    // 这里是配套的「浅底 + 饱和前景」装饰色对，跟随主题反而会破坏层次，保持固定值。
    FileKind.PDF -> Color(0xFFFFD9D9) to Color(0xFFD94848)
    FileKind.SHEET -> Color(0xFFD2F1DF) to Color(0xFF0E945E)
    FileKind.AUDIO -> Color(0xFFFFD9E8) to Color(0xFFD63468)
    FileKind.ARCHIVE -> Color(0xFFFFE7BF) to Color(0xFFD98C1F)
    FileKind.APK -> Color(0xFFD2EFDD) to Color(0xFF0E9668)
    // 兜底值：正常路径不会走到这里，[fileTint] 已经把 FOLDER 交给主题色。
    FileKind.FOLDER -> Color(0xFFD6E4FF) to Color(0xFF1F6BFF)
    FileKind.UNKNOWN -> Color(0xFFD9E6FA) to Color(0xFF2F6FE0)
}

/**
 * 把颜色按比例压暗。主题色需要一条「深 → 亮」的渐变时用它派生起笔色，
 * 不能把某个固定深蓝写死——否则换配色后渐变会从深蓝跳到用户选的颜色。
 */
fun Color.shade(amount: Float): Color = Color(
    red = (red * (1f - amount)).coerceIn(0f, 1f),
    green = (green * (1f - amount)).coerceIn(0f, 1f),
    blue = (blue * (1f - amount)).coerceIn(0f, 1f),
    alpha = alpha
)

/**
 * 悬浮底栏统一的表面色与描边（标签栏、选择操作栏共用一份）。
 *
 * 浅色用页面卡片同款白，深色比页面底色亮一档；两端都比纯色块更贴近页面本身。
 * 再压一圈极淡描边把轮廓收干净——只靠阴影的话，浅蓝底上会显成一团灰雾。
 */
@Composable
private fun barSurface(): Pair<Color, BorderStroke> {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val color = if (dark) cs.surfaceContainerHigh else cs.surface
    // 外框靠阴影 + 很淡的同族描边收边即可；旧版 0.8 alpha 的 outline
    // 在浅色底栏上是明显一圈硬线，与「按钮和选项框线突兀」是同一个问题。
    val border = BorderStroke(1.dp, softControlOutlineColor())
    return color to border
}

@Composable
fun FloatingTabBar(
    tabs: List<TabKey>,
    active: TabKey,
    onSelect: (TabKey) -> Unit,
    modifier: Modifier = Modifier
) {
    val labels = mapOf(TabKey.LOCAL to "本地", TabKey.SYNO to "群晖", TabKey.NET to "网络")
    val icons = mapOf(TabKey.LOCAL to Icons.Outlined.Folder, TabKey.SYNO to Icons.Outlined.Cloud, TabKey.NET to Icons.Outlined.Wifi)
    // 选中态跟随主题色：底栏是全局最显眼的一处品牌色，写死品牌蓝会让
    // 「主题与外观」里选的配色在切换标签后立刻破功。
    val selectedAccent = MaterialTheme.colorScheme.primary
    val colorScheme = MaterialTheme.colorScheme
    val (barColor, barBorder) = barSurface()
    // 选中态只靠图标/文字的颜色与字重区分：早先版本在选中项下垫了一层主题色
    // 胶囊，在底栏这种小面积上会显成一块「补丁」，与周围的图标文字不在同一层。
    // 悬浮胶囊：圆角 + 轻阴影与背景自然分离。
    //
    // **阴影不能用 Surface 的 `shadowElevation`。**
    // 在浅色主题下 Material3 的 tonal elevation 会往表面里掺白（surfaceTint），
    // 画出来的是一层比胶囊更亮的白边——真机上就是「底栏下方多出一条白色背景」。
    // 改成 Modifier.shadow 显式指定深色半透明，才是真正的投影而不是加白。
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(28.dp),
                ambientColor = Color.Black.copy(alpha = 0.16f),
                spotColor = Color.Black.copy(alpha = 0.20f)
            ),
        color = barColor,
        shape = RoundedCornerShape(28.dp),
        border = barBorder
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(BottomBarHeight),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = tab == active
                val interaction = remember { MutableInteractionSource() }
                val foreground by animateColorAsState(
                    targetValue = if (selected) selectedAccent
                    else colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    animationSpec = MotionTokens.ColorShift,
                    label = "tab-fg"
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp, vertical = 5.dp)
                        // 按压光感：与 MyPurePlayer 的口径一致——淡片为主、缩放为辅。
                        //
                        // 早先底栏只挂了 `pressScale`（纯缩放）：一栏 3 个 Tab、点击区
                        // 又占满半屏宽，0.96 的缩放只让图标挪不到 1dp，点下去几乎读不出反应
                        //（用户原话：底栏切换没有点按和长按的光感反馈）。现在换成淡片 +
                        // 缩放，淡片作用在整块 Tab 区域内，任何尺寸下都看得出亮了一下。
                        //
                        // 淡片颜色与其它触感亮片同口径（2026-12-18：「切换底栏的亮片
                        // 与其它触感亮片颜色保持一致」）：不传 overrideColor，直接走
                        // pressFill() —— 亮色主题主色 20%、深色主题白色 12%，与列表行、
                        // 宫格磁贴、设置行完全一致。底栏底色已主题化，白色淡片在此处
                        // 反而会和其它块压出两种颜色。
                        // 不再 clip：clip 会为这一栏建一个**边界为方**的离屏图层，
                        // 圆角外侧仍会透出一丝直角边（浅色主题下尤其明显）。
                        // 淡片本身按圆角路径绘制，形状已经正确，不需要再来一层裁剪。
                        .pressFeedback(
                            interaction,
                            radius = 18.dp,
                            pressedScale = 0.94f
                        )
                        .clickable(
                            interactionSource = interaction,
                            indication = null
                        ) { onSelect(tab) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            icons.getValue(tab),
                            null,
                            tint = foreground,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            labels.getValue(tab),
                            color = foreground,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

// 设置页分区卡片的圆角。**必须唯一定义**：卡片容器与行内（拖拽抬起底色、
// 按下高亮）都引用它，否则两处各写一个值就会出现「阴影/高亮范围比卡片小一圈」。
/** 卡片的圆角半径。**淡片必须用同一个值**，否则淡片四角会比卡片更"方"，读起来像两套形状。 */
val SETTINGS_CARD_RADIUS = 19.dp
val SETTINGS_CARD_SHAPE = RoundedCornerShape(SETTINGS_CARD_RADIUS)

/**
 * 设置类页面（设置 / 备份与同步 / 外观 / 关于）选项行的统一垂直内边距。
 *
 * 原来各页面各写一套：设置行与备份行 10dp、外观行 11dp、关于正文块 13dp，
 * 同属「设置里的选项」却高低不一，且整体偏松。统一收窄到 8dp。
 */
val SETTINGS_ROW_VERTICAL = 8.dp

/** 设置类页面说明文字块的统一垂直内边距（略大于选项行，用于成段说明）。 */
val SETTINGS_BLOCK_VERTICAL = 10.dp

/**
 * 多选勾标记：主题色**实心圆角方框 + 白色实心勾**。
 *
 * 用户 2026-12-27：「列表展示时选择框改为方框」。原先是实心圆（`CircleShape`），
 * 圆形在文件列表里容易被读成「单选 / 单选项」。改成圆角方框后与常见多选框一致。
 *
 * 用户 2026-12-18 曾指出「多选时的对勾底部有遮挡」：早年直接用 `Icons.Filled.CheckCircle`
 * 并 tint 成主题色——该图标的勾是**镂空**的，会透出下方与底色同色的图标。现在仍是
 * 两层：不透明 primary 底 + `Icons.Filled.Check` 实心勾，外圈表面色描边贴缩略图也分得清。
 */
@Composable
fun SelectedCheck(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    val primary = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val checkColor = if (primary.luminance() > 0.55f) Color(0xFF101828) else Color.White
    // 方框圆角取边长的 24%：20dp 约 4.8dp，既明显是方框又不过分生硬，与界面 8~12dp 圆角成族。
    val boxShape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier
            .size(size)
            .clip(boxShape)
            .background(primary)
            .border(1.5.dp, surface, boxShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Filled.Check, "已选择",
            tint = checkColor,
            modifier = Modifier.size(size * 0.66f)
        )
    }
}

/**
 * 设置卡片里的分段选项：对齐 MyPurePlayer「主题模式」的样式（2026-12-18 用户指定）。
 *
 * 三片各自是一张独立的圆角片，彼此留 8dp 空隙；外层给 12dp 水平内边距，保证首尾片
 * 不与大卡片边缘贴死、也不在大卡片里浮出一圈缝。每片都有一圈描边把边界画清楚——
 * 用户 2026-12-18：「未选中时边界看不清，选中后也不明显」。此前选中 / 未选中都只有
 * 一层接近白的淡底、谁都没有描边，两片挨着几乎连成一片。现在：
 *  · 未选中：淡中性描边 [softControlOutlineColor] + surfaceContainerLowest 底，边界清楚但不抢眼；
 *  · 选中：降透明度的主题色描边 [selectedControlOutlineColor] + primaryContainer 底，选中一眼可辨。
 * 描边按状态区分但都降了一档饱和度，浅色夜间都成立，也不会在小控件上形成硬边。
 */
@Composable
fun <T> SettingsSegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (T, String) -> Unit = { _, text ->
        Text(text, fontSize = 12.sp, maxLines = 1)
    }
) {
    if (options.isEmpty()) return
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (value, text) ->
            val active = value == selected
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .weight(1f)
                    .background(
                        if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape
                    )
                    // 选中：主题色降透明度；未选中：outlineVariant 降透明度。
                    // 仍然有边界（用户 2026-12-17 要求「未选中边界要看清」），
                    // 但不再是两种高饱和实线硬碰硬。
                    .border(
                        1.dp,
                        if (active) selectedControlOutlineColor() else softControlOutlineColor(),
                        shape
                    )
                    .pressFeedback(interaction, radius = 14.dp, useCardHighlight = false)
                    .hapticClickable(interactionSource = interaction, onClick = { onSelect(value) })
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                label(value, text)
            }
        }
    }
}

/**
 * 设置卡片内的按压高亮：**由卡片统一绘制**，而不是各行自己画。
 *
 * 为什么必须这样：行的绘制范围永远等于行自己的边界，它不可能超过自己贴到卡片
 * 左右边缘；多行卡片里最外两行的圆角也只能由「卡片 + 行位置」共同决定。
 * 行自己画时，两侧与圆角必然留一道缝——用户反馈的「两侧和圆角还是不贴合」就是它。
 *
 * 协议：行在被按下/被拖起时，把自己的矩形（相对卡片的坐标）写进这里；
 * 卡片读出来，按同一份矩形画一块带圆角的淡片。一行退出时清空。
 */
internal class SettingsCardPressState {
    /** 被按行的矩形（**相对卡片上沿**）。由行在布局后换算写入。 */
    var rowTop by mutableFloatStateOf(0f)
    var rowBottom by mutableFloatStateOf(0f)
    var level by mutableFloatStateOf(0f)
    var active by mutableStateOf(false)
    /** 开启高亮的那一行的身份标记，用于只让发起者关闭它。 */
    var holder: Any? = null
    /** 卡片内容区在窗口中的 y 坐标，供行换算相对位置。 */
    var cardTopInWindow by mutableFloatStateOf(0f)
}

internal val LocalSettingsCardPress = compositionLocalOf<SettingsCardPressState?> { null }

/**
 * 设置分组：一个标题 + 一张圆角卡片。
 *
 * **卡片不 clip，圆角只画在背景上。** 这是刻意的取舍：
 * `ReorderableRow` 被拖起时会 `translationY` 移出卡片范围，若卡片套了 clip，
 * 拖动中的行会被裁掉一半（排序功能直接不可用）。
 *
 * 因此**卡片不留纵向内边距**（早先有 `padding(vertical = 2.dp)`）：
 * 那 2dp 会让行比卡片内区小一圈，按住时淡片与卡片描边之间露出一条缝，
 * 用户明确要求「淡片要与描边重叠」。现在行直接铺到卡片边缘，
 * 淡片按 [SETTINGS_CARD_RADIUS] 画圆角，与卡片严格重合。
 */
@Composable
fun SettingsSection(title: String, content: @Composable () -> Unit) {
    val pressState = remember { SettingsCardPressState() }
    val density = LocalDensity.current
    val radiusPx = with(density) { SETTINGS_CARD_RADIUS.toPx() }
    val fill = pressFill()
    // 高亮色随主题变化，绘制回调必须读 State（同 PressFeedback 里那个 drawWithCache 的坑）。
    val fillState = rememberUpdatedState(fill)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 7.dp)) {
        Text(
            title.uppercase(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MutedText,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
        )
        Column(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, SETTINGS_CARD_SHAPE)
                // 底色回到接近纯白，靠与淡页面底的明度差分层，不再加描边
                // （用户 2026-12-18：「底色还原成之前版本的白色，不带框线」）。
                .onGloballyPositioned {
                    pressState.cardTopInWindow = it.positionInWindow().y
                }
                // **高亮在卡片这一层绘制**，这样它天然与卡片同宽、与卡片圆角一致；
                // 只有贴合上/下沿的行才画圆角（中间行直角），由实际几何位置判定。
                // **用 drawBehind 而不是 drawWithCache。**
                //
                // drawWithCache 会把「创建那一刻的行矩形」烘焙进绘制回调：
                // 行矩形是组合期才变化的普通值，缓存不会因它失效，
                // 结果是高亮永远停在第一次按下的那一行——这正是
                // PressFeedback 里 `level` 被捕获导致「淡片从不显示」的同一种坑。
                // drawBehind 每次重绘都重新读 State，行换了、画的位置就跟着换。
                .drawBehind {
                    val st = pressState
                    if (!st.active) return@drawBehind
                    val lv = st.level
                    if (lv <= 0.001f) return@drawBehind
                    // **四角统一用卡片圆角，一律不做直角。**
                    //
                    // 早先按「是否贴卡片上/下沿」决定哪两个角带圆角、中间行直角，
                    // 理由是「卡片内部不该画假圆角」。但实测读起来是一个条条块块的
                    // 高亮：中间行是方角、首末行是圆角，同一张卡片里出现两种形状。
                    // 用户要求「用区域形状一样的圆角」——高亮区域就是这一行，
                    // 它的形状就该是这一行的圆角矩形，与卡片圆角同值，视觉才成一族。
                    // 不再需要按几何位置判定：方形高亮块在圆角卡片里反而不成立。
                    val shape = RoundedCornerShape(radiusPx)
                    val hh = (st.rowBottom - st.rowTop).coerceAtLeast(0f)
                    if (hh <= 0f) return@drawBehind
                    val outline = shape.createOutline(Size(size.width, hh), layoutDirection, this)
                    val path = Path().apply {
                        addOutline(outline)
                        translate(Offset(0f, st.rowTop))
                    }
                    val c = fillState.value
                    drawPath(path, c.copy(alpha = c.alpha * lv))
                }
                // 行从这张卡片里读高亮状态，所以要在内容之上提供。
                .then(Modifier)
        ) {
            CompositionLocalProvider(LocalSettingsCardPress provides pressState) {
                content()
            }
        }
    }
}

@Composable
fun SmallCategoryIcon(kind: FileKind) {
    Icon(fileIcon(kind), null, tint = fileTint(kind).second, modifier = Modifier.size(18.dp))
}

/**
 * 一个「选择操作」条目。底部操作栏和「更多」面板共用同一种结构，
 * 这样首页根目录、内部文件夹、群晖、网络四个位置的操作才不会各写一套。
 * enabled=false 时整项变灰且不可点。
 */
data class SelectionAction(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val danger: Boolean = false,
    val onClick: () -> Unit
)

/** 底栏与选择栏的统一高度。两者都是「屏幕底部那条胶囊」，高度不一致会在
 *  长按进入多选时整条变矮/变高，视觉上就是页面跳了一下。 */
internal val BottomBarHeight = 62.dp

/**
 * 底部选择操作栏：复制 / 移动 / 删除 / 更多。
 *
 * **外边距全部由本组件自己负责**，调用方只需要把它放在页面根容器的最底部
 * （`Box` 里用 `align(BottomCenter)`，或直接作为 `Box` 的最后一个子元素）。
 *
 * 这一条是踩了三次坑之后定下来的：
 * 早先留白放在调用方，五个入口各写各的——
 * 浏览页只有 `align`、回收站 / 搜索 / 传输三页是「外层 Box + navigationBarsPadding +
 * 16dp + 12dp」、首页又靠 `FixedBottomBar` 外层的一份留白。
 * 结果同一颗胶囊在四个页面出现三种离底距离，用户看到的就是「每次样式都不统一」。
 *
 * 现在胶囊外边距只在这里定义一次，任何调用点都不可能漏加或重复加。
 * 视觉口径（与悬浮底栏 `FloatingTabBar` 完全一致）：
 *   系统导航栏 → 12dp → 62dp 胶囊，左右 16dp，最大宽度 520dp 居中。
 */
@Composable
fun SelectionActionBar(
    actions: List<SelectionAction>,
    modifier: Modifier = Modifier,
    // 是否由本组件自己给「贴底留白」（系统导航栏 + 12dp + 左右 16dp）。
    //
    // 默认 true：覆盖页（浏览 / 回收站 / 搜索 / 传输）把它当浮层直接摆到屏幕底部，
    // 留白必须由组件负责，否则每个调用点各写一份，离底距离就会各不相同。
    //
    // 首页要传 false：它挂在 FixedBottomBar 里，那一层已经做过
    // navigationBarsPadding + horizontal 16dp + bottom 12dp，
    // 组件再垫一次就是双重留白——胶囊会被顶高一截，
    // 正是截图里「首页操作栏与其它页不一致」的原因。
    ownInsets: Boolean = true
) {
    val (barColor, barBorder) = barSurface()
    Box(
        modifier
            .fillMaxWidth()
            // 留白口径只在这里定义一次（见 ownInsets 说明）。
            .then(
                if (ownInsets) {
                    Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .height(BottomBarHeight)
                // 与 FloatingTabBar 同款：不用 Surface 的 shadowElevation，
                // 那条路径在浅色主题下会掺白、在底栏下方画出一条白色亮边。
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(28.dp),
                    ambientColor = Color.Black.copy(alpha = 0.16f),
                    spotColor = Color.Black.copy(alpha = 0.20f)
                ),
            color = barColor,
            shape = RoundedCornerShape(28.dp),
            border = barBorder
        ) {
            Row(
                Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
            actions.forEach { action ->
                val tint = when {
                    !action.enabled -> MutedText.copy(alpha = 0.55f)
                    action.danger -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
                Column(
                    Modifier
                        .then(if (action.enabled) Modifier.pressClickable(onClick = action.onClick) else Modifier)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(action.icon, action.label, tint = tint, modifier = Modifier.size(21.dp))
                    Text(
                        action.label,
                        fontSize = 12.sp,
                        color = if (action.enabled) MaterialTheme.colorScheme.onSurface else MutedText.copy(alpha = 0.6f),
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
        }
    }
}

/**
 * 选择态右上角只需要一个「全选 / 取消全选」按钮。
 *
 * **尺寸必须与 [HeaderIcon] 一致（40dp）。**
 *
 * 早先这里用裸 `IconButton`，它带 Material 默认的 48dp 最小触控区；
 * 而普通态右上角是 40dp 的 HeaderIcon。两者差 8dp，标题栏的 Row 取最高子元素，
 * 于是进入选择态的瞬间整条标题栏变高 8dp，下面的分类卡片 / 列表 / 分组标题
 * 全都跟着下滑——用户看到的就是「长按选择，页面跳一下」。
 * 真机录屏逐帧测量：标题下移 5px、分类卡片 12px、列表首行 30px（1080p 屏）。
 */
@Composable
fun SelectionSelectAllButton(allSelected: Boolean, onClick: () -> Unit) {
    // 单层反馈：M3 IconButton 自带 ripple，再叠 pressFeedback 会亮两层（用户 2026-12-21）。
    RipplelessIconButton(onClick = onClick) {
        // **图标必须随状态变**，不能只改 contentDescription。
        //
        // 三种状态的语义：
        // - 未选（部分或全部未选）：`SelectAll`，方框 + 「全选」箭头；
        // - 已全选：`CheckBox`，实心方框里一个勾 —— 这是「都选上了」的最直接表达。
        //
        // 早先选中态用的是 `Deselect`（方框里一道斜杠）：虽然也能区分两态，但斜杠
        // 在 Material 语义里表示「禁用 / 移除」，与「已全部选中」正好相反，
        // 用户的直观读法是「点它会把选择取消掉」而不是「已经都选好了」
        //（原话：全部选中时全选按钮里面用 √ 不要用斜线）。
        // Material 图标库里没有「方框带勾」的 Outline 版本，`Icons.Filled.CheckBox`
        // 就是系统自带的那一个，直接用。
        Icon(
            if (allSelected) Icons.Filled.CheckBox else Icons.Outlined.SelectAll,
            if (allSelected) "取消全选" else "全选",
            tint = if (allSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** 「更多」面板：条目按端不同，禁用项仅变灰并不可点击。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionMoreSheet(actions: List<SelectionAction>, onDismiss: () -> Unit, title: String = "更多操作") {
    // 清单 6：Material3 默认停在「部分展开」半屏锚点，7 个动作会被截掉、要上滑才看得全。
    // 强制跳过部分展开，并给内容加滚动兜底，任何数量的动作都能一次看全。
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            actions.forEach { action ->
                val tint = when {
                    !action.enabled -> MutedText.copy(alpha = 0.55f)
                    action.danger -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
                // 整行可点：补按压亮片。此前只有 M3 默认矩形波纹，压在这块圆角区域上
                // 四角露出直角，且亮片颜色与主色 20% 的全局口径不一致
                //（用户 2026-12-21「点击没有触感，长按亮片颜色和形状也不一致」）。
                // 用 hapticClickable 去掉系统波纹，亮片交给 pressFeedback 按圆角自绘。
                val rowInteraction = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .pressFeedback(rowInteraction, radius = 10.dp, enabled = action.enabled)
                        .then(
                            if (action.enabled) Modifier.hapticClickable(
                                interactionSource = rowInteraction,
                                onClick = action.onClick
                            ) else Modifier
                        )
                        .padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(action.icon, null, tint = tint, modifier = Modifier.size(20.dp))
                    Text(
                        action.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (action.enabled) MaterialTheme.colorScheme.onSurface else MutedText.copy(alpha = 0.7f),
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }
        }
    }
}

/**
 * 输入框的统一配色（对话框、设置页、搜索框共用）。
 *
 * 浅色主题的 `outline` 是 #E2E9F5，几乎是白的；描边落在同样偏白的卡片上等于没有边，
 * 用户一眼分不清「标题文字」和「可以输入的框」。这里改用 onSurfaceVariant 的半透明色
 * 压出清晰但柔和的边界：没选中就能看见框，聚焦时再换成主色，形成两级对比。
 */
@Composable
fun dialogFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = Color.Transparent,
    focusedContainerColor = Color.Transparent,
    unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
    unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    cursorColor = MaterialTheme.colorScheme.primary
)

/**
 * 对话框内的行内提示。对话框是独立窗口，页面顶部浮层会被它遮住，
 * 所以同一套配色在这里以行内条的形式出现。
 */
@Composable
fun InlineNotice(text: String, accent: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Outlined.ErrorOutline,
            null,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text,
            fontSize = 12.sp,
            color = accent,
            lineHeight = 16.sp,
            modifier = Modifier.padding(start = 7.dp)
        )
    }
}

/**
 * 压缩对话框：名称默认为所选文件（夹）名，可改；格式 ZIP / 7Z。
 * 密码可留空（不加密），非空时 ZIP 用 AES-256、7Z 用原生加密。
 * 选中态与排序方向一致——无框，只用强调色文字 + 对勾。
 */


/**
 * 页面左上角的返回按钮。
 *
 * 之前是一块 `Surface(CircleShape, surface 色, 2dp 阴影)` 包着的 36dp 圆盘：
 * 在浅色页面里它是一块纯白圆片，四周还有投影，看起来像一个浮在标题旁边的
 * 独立控件——而它其实只是「返回」。同屏的标题、面包屑都没有任何底板，
 * 这个白圆成了最突兀的元素。
 *
 * 现在改为**无底板的纯图标**：40dp 触控区（保证可点范围不比原来小），
 * 图标 22dp，不带背景与阴影；按压反馈交给 `pressScale`（缩放而不是留一块色块）。
 * 布局上由调用方的 Row 用 `verticalAlignment = CenterVertically` 居中，
 * 高度与标题行对齐，不再靠自身 36dp 撑出一个偏上的位置。
 */
@Composable
fun CircleBackButton(
    onClick: () -> Unit,
    label: String = "返回",
    icon: ImageVector = Icons.AutoMirrored.Outlined.ArrowBack
) {
    // 单层反馈：返回按钮原先 Box 淡片叠 IconButton ripple 两层（用户 2026-12-21）。
    RipplelessIconButton(onClick = onClick, pressedScale = 0.92f) {
        Icon(
            icon,
            label,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * 面包屑：空间够就整串显示；不够就从最外层开始一段一段丢掉（前面补「…」）。
 * 每一段都保持完整的文件夹名，绝不截成半截；只有「丢到只剩最后一段仍放不下」时
 * 才由最后一段自己收省略号——那时已经没有可丢的了。
 *
 * 浏览页、搜索位置选择、文件夹选择器共用这一套取舍规则，避免出现「这里截一半、
 * 那里直接省略」的两种表现。
 */
@Composable
fun PathBreadcrumbs(
    labels: List<String>,
    modifier: Modifier = Modifier,
    /** true = 当前层主色加粗（选择器）；false = 上层主色、当前层灰字（浏览页）。 */
    emphasizeCurrent: Boolean = true,
    chevronSize: Dp = 13.dp,
    /** 下标小于它的段不可点（最外层的端名不对应任何页面）。 */
    clickableFrom: Int = 0,
    onCrumbClick: ((Int) -> Unit)? = null
) {
    if (labels.isEmpty()) return
    val measurer = rememberTextMeasurer()
    // 面包屑段落的文字样式。
    //
    // **lineHeight 必须与 fontSize 接近（14sp）**：12sp 中文在默认行高（约 1.33 倍 ≈ 16sp）
    // 里，字形底部还留着一截 descent 空间，墨迹整体偏下行框中心，而箭头是按几何中心
    // 对齐的——差值有 1~1.5dp，此前的 `offset(y = 1.dp)` 只是凭经验追，换个字体又会歪。
    // 现在把行框压到 14sp（汉字墨迹 12sp，上下各留 1sp）。
    val style = TextStyle(fontSize = 12.sp, lineHeight = 14.sp)
    val padX = if (onCrumbClick != null) 3.dp else 0.dp
    // 竖直内边距**不**参与：这一行必须是固定 20dp，否则面包屑的高度会随
    // 「有没有可点的段」而变（可点时 padY=2dp → 整行 22dp），进而把标题栏撑高。
    // 这正是「长按进入多选时页面跳一下」的成因之一：选择态下这一行换成空占位，
    // 两态高度差 2dp，整块内容就跟着挪。
    val padY = 0.dp
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val chevronPx = with(density) { chevronSize.toPx() }
        val padPx = with(density) { padX.toPx() } * 2
        val widthPx = with(density) { constraints.maxWidth.toFloat() }
        val morePx = measurer.measure(AnnotatedString("…"), style, maxLines = 1).size.width.toFloat()
        val labelPx = labels.map {
            measurer.measure(AnnotatedString(it), style, maxLines = 1).size.width.toFloat() + padPx
        }
        // 从最外层往里丢，第一个放得下的起点就是最终起点；都放不下就只留最后一段。
        val start = labels.indices.firstOrNull { candidate ->
            val body = (candidate..labels.lastIndex).sumOf { labelPx[it].toDouble() }.toFloat() +
                chevronPx * (labels.lastIndex - candidate)
            val head = if (candidate > 0) morePx + chevronPx else 0f
            head + body <= widthPx - 6f
        } ?: labels.lastIndex
        Row(
            Modifier.fillMaxWidth().height(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val chevronDy = crumbChevronOffset(14f, 12f)
            if (start > 0) {
                Text("…", fontSize = 12.sp, lineHeight = 14.sp, color = MutedText, maxLines = 1)
                ChevronMark(chevronSize, chevronDy)
            }
            for (i in start..labels.lastIndex) {
                val isLast = i == labels.lastIndex
                val primary = if (emphasizeCurrent) isLast else !isLast
                Text(
                    labels[i],
                    fontSize = 12.sp,
                    // 行高与测量口径的 style 一致（14sp），否则实际排版的墨迹位置
                    // 与测量时又不一致，箭头仍会偏。
                    lineHeight = 14.sp,
                    fontWeight = if (emphasizeCurrent && isLast) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (primary) MaterialTheme.colorScheme.primary else MutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        // 最后一段允许被压窄（自身收省略号），其余段按完整宽度摆放。
                        .then(if (isLast) Modifier.weight(1f, fill = false) else Modifier)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            enabled = !isLast && onCrumbClick != null && i >= clickableFrom
                        ) { onCrumbClick?.invoke(i) }
                        .padding(horizontal = padX, vertical = padY)
                )
                if (!isLast) ChevronMark(chevronSize, chevronDy)
            }
        }
    }
}

/**
 * 面包屑的分隔箭头。
 *
 * 单独抽出来是为了让「垂直对齐」只有一个定义点：此前这 13dp 的箭头在三处各写一遍
 * （「…」后面、段与段之间），每次调对齐都要改三处，改漏一处就会看到「有的箭头齐、
 * 有的不齐」。
 *
 * [dy] 由调用方按**实测**文字墨迹中心算好后传入（见 [crumbChevronOffset]），
 * 不再用写死的经验值——中文、纯数字、纯英文的墨迹中心本来就不一样，
 * 写死一个值必然有一部分段歪。
 */
@Composable
private fun ChevronMark(size: Dp, dy: Dp = 0.dp) {
    Icon(
        Icons.Outlined.ChevronRight, null,
        modifier = Modifier.size(size).offset(y = dy), tint = MutedText
    )
}

/**
 * 算出箭头相对行框中线应有的竖直补偿（**返回值已带符号，直接给 `offset(y=)`**）。
 *
 * ## 为什么这里是负值
 *
 * 上一版写成 `return extra.dp`（正值），注释却说「需要把箭头上移」——
 * 两者方向相反：Compose 的 `offset(y = 正)` 是**向下**。
 * 于是箭头被往下又推了 0.6dp，比文字墨迹中心低了约 0.84dp
 * （用户 2026-12-17：「检查下面包屑的箭头是不是与文字水平居中」）。
 *
 * ## 推导（当前实际参数：lineHeight 14sp / fontSize 12sp / 行框 20dp）
 *
 * ```
 * 文字：高 14dp，在 20dp 行框内居中 → 占 3..17
 *       半行距 = (14-12)/2 = 1dp  → em 框顶 = 4
 *       汉字墨迹中心 ≈ em框顶 + 0.48*fontSize = 4 + 5.76 = 9.76dp
 * 箭头：13dp 在 20dp 内居中 → 几何中心 = 10.00dp
 * 差值：10.00 - 9.76 = **+0.24dp**（箭头天然偏低）
 *       再叠加上一版的 +0.6dp 错误补偿 → 实际偏低 0.84dp
 * ```
 *
 * 因此正确补偿是「向上」，即负值。这里保留原来的比例式
 * `(lineHeight-fontSize)/2 * 0.6`（0.6 是实测校准系数），只把符号取负：
 *  · 当前参数 → **-0.6dp**，配合几何差 +0.24dp，箭头中心落在 9.4dp，
 *    与墨迹 9.76dp 相差 0.36dp（四舍五入到像素后基本重合）；
 *  · 若把行高压回默认 16sp → -1.2dp，仍与墨迹位置同步变化，不会突然不齐。
 */
// internal 而非 private：只为让单测能锁住「返回值必须是负」这个契约。
// 符号写反过一次（正值把箭头往下推 0.6dp），单测比注释更可靠。
internal fun crumbChevronOffset(lineHeightSp: Float, fontSizeSp: Float): Dp {
    // 系数 0.24：由几何反算得出（详见上面的推导块）。
    //   理想偏移 = 墨迹中心 - 箭头几何中心 = 9.76 - 10.00 = -0.24dp
    //   半行距 = (14-12)/2 = 1dp  →  系数 = 0.24/1 = 0.24
    // 上一版用的 0.6 是「凭肉眼追」的经验值，在当前参数下会把箭头推过头
    // （残差从 0 变成 0.36dp），而且符号还是反的。
    val extra = ((lineHeightSp - fontSizeSp) / 2f) * 0.24f
    // 负号：把箭头上移。正号会让它更偏下（上一版的 bug）。
    return (-extra).dp
}
