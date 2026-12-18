package com.yaoahos.myfilebox.android.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.Icons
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
import androidx.compose.material.icons.outlined.InsertDriveFile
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
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
import com.yaoahos.myfilebox.android.ui.theme.folderIconColor
import com.yaoahos.myfilebox.android.ui.theme.semanticColors

@Composable
fun StorageCard(
    used: String,
    total: String,
    percent: Int,
    chips: List<Pair<Color, String>>,
    onClean: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    listOf(primary.copy(alpha = 0.82f), primary, primary.copy(alpha = 0.72f))
                )
            )
            .padding(18.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Folder, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(17.dp))
                Text(
                    "内部存储",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 7.dp).weight(1f)
                )
                Surface(
                    onClick = onClean,
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White.copy(alpha = 0.18f)
                ) {
                    Text(
                        "清理",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(used, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
                Text(
                    " GB  /  $total",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 7.dp, start = 2.dp)
                )
            }
            Spacer(Modifier.height(11.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.weight(percent.coerceAtLeast(1).toFloat()).height(5.dp).clip(RoundedCornerShape(4.dp)).background(Color.White))
                Box(Modifier.weight(22f).height(5.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.55f)))
                Box(Modifier.weight(18f).height(5.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.25f)))
            }
            Spacer(Modifier.height(11.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { (dotColor, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(4.dp).clip(CircleShape).background(dotColor))
                        Text(
                            label,
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("可用 41.6 GB", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * 分类磁贴里的两行小字共用样式。
 *
 * **`includeFontPadding = false` 不能省。** 即使把 lineHeight 压到 15sp，
 * Android 字体仍会额外保留上下 font padding（12sp 字约多出 2~3dp，且**下方多于上方**），
 * 整列最底部就比顶部厚——用户反复反馈的「底部空隙更大」根子在这里。
 * 关掉后文字占位等于字形高度，上下留白完全由 padding 决定。
 *
 * 行高 15sp、图标→文字间距 [CategoryIconTextGap] 是首页分类磁贴与设置页
 * 分类排序网格的**唯一口径**，两处共用，避免同一套图标在两页读出不同的行距。
 */
internal val CategoryTextStyle = androidx.compose.ui.text.TextStyle(
    fontSize = 12.sp,
    lineHeight = 15.sp,
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
)

/** 分类图标底边到文字顶边的间距。首页磁贴与设置页排序网格共用。 */
internal val CategoryIconTextGap = 5.dp

/**
 * 分类磁贴「图标列」上下的留白。首页磁贴与设置页排序网格共用同一个值，
 * 否则两页的图标→文字→间距看起来是两套口径（用户明确要求统一行距）。
 */
internal val CategoryTilePaddingY = 5.dp

/**
 * 分类图标（彩色圆角块）与其中 vector 的尺寸。首页磁贴与设置页排序网格共用。
 *
 * 抽成常量是因为用户会拿两页对照看：它们画的是同一套分类，图标一大一小、
 * 圆角一粗一细时，读起来就是「设置页这一行跟首页的行距不一样」。
 */
internal val CategoryIconSize = 44.dp
internal val CategoryIconRadius = 14.dp
internal val CategoryIconGlyphSize = 21.dp

@Composable
fun CategoryTile(
    name: String,
    count: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit = {}
) {
    val interaction = remember { MutableInteractionSource() }
    // 「吃掉紧随长按的那一次 click」的标记。
    //
    // **必须自动过期，不能只靠 click 把它清掉。**
    // 真机上长按并不一定派发 click（Compose 只在长按被判成 click 时才派发），
    // 早先的写法只在 click 到来时清零 → 标记永久挂着，把下一次真正的点按吃掉，
    // 于是「长按之后第一次点按没反应、第二次才生效」（用户反馈）。
    // 现在由下面的 LaunchedEffect 在长按判定后按 LONG_PRESS_CLICK_GUARD_MS 自动清除：
    // 既拦住长按尾巴，又不影响之后任何一次点按。
    val swallowNextClick = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val longPressTick = remember { mutableIntStateOf(0) }
    LaunchedEffect(longPressTick.intValue) {
        if (longPressTick.intValue > 0) {
            delay(LONG_PRESS_CLICK_GUARD_MS)
            swallowNextClick.set(false)
        }
    }
    // 「长按成立、等松手再进入」的标记。
    // combinedClickable 没有抬手回调，所以在下面的 pointerInput 里等 finalUp。
    val pendingLongPressEnter = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    // **必须放在 clickable 之前，且显式指定 Initial pass。**
    //
    // 上一版只写了 pointerInput + waitForUpOrCancellation()，注释说「用 Initial pass」
    // 但实际没传 pass —— pointerInput 默认走 Main pass，而 Main pass 的顺序是
    // **从子到父**：内层的 combinedClickable 先收到并消费 up，`waitForUpOrCancellation`
    // 在这里看到的是已消费事件，直接返回 null。结果就是「长按松手不进分类」。
    //
    // 现在显式 awaitPointerEvent(PointerEventPass.Initial)：Initial pass 从父到子，
    // 外层先于 clickable 看到 down/up；只看不消费，点按/长按的既有判定完全不受影响。
    val longPressReleaseGuard = Modifier.pointerInput(onClick) {
        awaitEachGesture {
            // 逐帧等这次手势的抬手。Initial pass 从父到子，外层先于内层
            // combinedClickable 看到 up；此时 up 尚未被消费，changedToUp() 成立。
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.changedToUp() }) break
            }
            if (pendingLongPressEnter.getAndSet(false)) {
                // **在这里重新置拦截标记**：长按成立时置的那一次，
                // 会在 LONG_PRESS_CLICK_GUARD_MS（300ms）后自动过期；
                // 用户按住超过 300ms 再松手，标记已经没了，
                // 松手后 combinedClickable 仍可能再派发一次 click —— 那就进两次。
                // 进入动作发生的同时再置一次，保证抬起那次 click 被吃掉。
                swallowNextClick.set(true)
                longPressTick.intValue++
                onClick()
            }
        }
    }
    // **点击 / 按压反馈覆盖「图标 + 名称 + 数量」这一整列。**
    //
    // 早先只有 44dp 的图标色块可点，名称与数量只是标签：命中区太小，
    // 手指落在文字上就没反应，而文字恰是这类磁贴视觉上最大的一块。
    // 用户要求把范围扩到「图标、名称、数量」，并且宽度拉长到与下方文件夹项一致。
    //
    // 点按与长按**都进分类页**。
    //
    // 曾经长按被设成空操作（认为是「磁贴没有长按语义」），但用户反馈
    // 「长按松开没有反应」——这里没有多选/拖拽，长按就该等同点按。
    // 保留标记只为拦住长按尾巴可能再派发的那次 click，避免进两次。
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .then(longPressReleaseGuard)
            .clip(RoundedCornerShape(12.dp))
            // 按压淡片口径与 MyPurePlayer 的 GlassPress 一致（见 pressFill）：
            // 亮色主题主色 20%、深色白 12%，按**本磁贴自己的圆角**（12dp）铺，
            // 不再是一块矩形。这里显式给 radius 让它与上面的 clip 对齐。
            .pressFeedback(interaction, radius = 12.dp)
            .hapticCombinedClickable(
                interactionSource = interaction,
                onClick = {
                    // 长按尾巴的那一次 click 丢弃；否则正常进入。
                    //
                    // 标记由下面的 LaunchedEffect 自动过期（长按判定后 LONG_PRESS_CLICK_GUARD_MS），
                    // 所以它只会拦「紧随长按」的这一下，绝不会影响之后任何一次点按。
                    if (!swallowNextClick.getAndSet(false)) onClick()
                },
                onLongClick = {
                    // **长按要等到松手才进入分类，不是一按满阈值就跳走。**
                    //
                    // 上一版在 onLongClick 里直接 onClick()，长按判定成立（约 400ms）
                    // 的那一瞬间页面就切走了，手指还按着屏幕——手感是「被拽进去的」。
                    // 现在只在这里置一个「等松手」标记，由下面的检测在抬手时执行：
                    // 长按 → 继续按住（亮片一直亮）→ 松手 → 进入。
                    pendingLongPressEnter.set(true)
                    // 拦截紧随其后的那次 click：进入已经由松手逻辑完成，不拦会进两次。
                    swallowNextClick.set(true)
                    longPressTick.intValue++
                }
            )
            // 上下留白与设置页排序网格共用 [CategoryTilePaddingY]，两页行距必须一致。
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
        // **文字必须压掉自带行高，否则「底部空隙更大」永远修不掉。**
        //
        // 12sp 的 Text 用默认 lineHeight（约 1.4 倍字号 ≈ 16.8dp），而字形只占约 12dp，
        // 多出来的部分全部落在字形**下方**。叠加到整列最底部，读起来就是
        // 「图标上方留白正常、文字下方明显更宽」（用户反复反馈的就是这个不对称）。
        //
        // 把 lineHeight 压到接近字号（14/12），文本框高度≈字形高度，
        // 上下留白才由 padding 精确控制。
        // **includeFontPadding = false 是关键。**
        //
        // 即使把 lineHeight 压到 14sp，Android 字体仍会额外保留上下 font padding
        //（12sp 字约多出 2~3dp，且**下方多于上方**），整列最底部就比顶部厚。
        // 关掉它之后，文字占位等于字形高度，上下留白完全由 padding 决定。
        Text(
            name,
            style = CategoryTextStyle,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = CategoryIconTextGap)
        )
        Text(
            count,
            style = CategoryTextStyle,
            color = MutedText,
            // 标题→数量比「图标→标题」收一档，两段行距才有主次；两处共用同一样式。
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

/**
 * 文件夹图标。旧实现直接画固定的蓝色 PNG（ic_folder_blue），所以「主题与外观」
 * 换成红 / 绿之后，首页和列表里满屏仍是品牌蓝——改代码里的 tint 完全无效，
 * 颜色本来就烧在图片像素里。
 * 现在改矢量绘制：主体取 [folderIconColor]，顶部一条白色内页保留原图「文件夹里有纸」的层次。
 * 颜色口径（用户 2026-12-18 最终定稿）：图标色就是当前主题色本身，饱和度 / 亮度
 * 一律不压（含品牌蓝与极艳青柠 / 亮黄）；不锚定蓝灰，橙 / 黄主题就是橙 / 黄。
 * 若要改亮暗或浓淡，走外观页「主题色调节」开关，它对包括图标在内的主题色范围生效。
 */
@Composable
fun FolderGlyph(size: Int = 32) {
    val accent = folderIconColor()
    Box(Modifier.size(size.dp)) {
        // 整体放大 12%：Material 的 folder 图形在 24dp 画布里只占约 20×17，
        // 直接按 size 摆放会比同尺寸的其它图标小一圈。graphicsLayer 只改绘制、
        // 不改测量尺寸，所以放大后不会挤压右侧文字、也不会撑高列表行。
        Box(Modifier.matchParentSize().graphicsLayer { scaleX = 1.12f; scaleY = 1.12f }) {
            Icon(
                Icons.Filled.Folder,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.matchParentSize()
            )
            // 白色内页：照原 ic_folder_blue.png 量出来的比例 —— 宽 66%、高 4.4%、
            // 紧贴顶盖下沿（y≈0.29）。它本来是一条「盖子与主体的分界线」，
            // 之前做成短而粗的杠（0.58×0.085）才显得突兀。
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = (size * 0.29f).dp)
                    .fillMaxWidth(0.66f)
                    .height((size * 0.044f).dp)
                    .clip(RoundedCornerShape(percent = 50))
                    // 内页分界线跟随主题表面色（原来写死纯白，换了主题色后与卡片底色脱节）。
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            )
        }
    }
}

@Composable
fun FolderCard(item: FolderCard, onClick: () -> Unit) {
    Column(
        Modifier
            .width(132.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .pressClickable(onClick)
            .padding(13.dp)
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center
        ) {
            FolderGlyph(27)
        }
        Text(
            item.name,
            style = wrapAnywhereStyle(fontSize = 12.sp),
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp)
        )
        Text(item.meta, fontSize = 12.sp, color = MutedText, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/**
 * 列表行之间的分隔不再画线，改用「行内垂直留白 + 行间间距」区分。
 *
 * 去掉线的理由：卡片本身已经有圆角与选中底色，线在浅色主题下对比度只有
 * 10 级左右（看似断成几截），深色下又容易和卡片边框叠成双层。文件列表是
 * 密集滚动的长列表，线越少、留白越稳，扫读越快。行距由各行的 vertical
 * 内边距承担（见 [FileRow] / [FolderListRow]），这里只保留行间间距。
 */
const val FILE_ROW_GAP_DP = 2

@Composable
fun FileListDivider() {
    // 保留函数名以兼容既有调用点：视觉上改为留白，不再绘制任何内容。
    Spacer(Modifier.height(FILE_ROW_GAP_DP.dp))
}

@Composable
fun FolderList(
    items: List<FolderCard>,
    files: List<FileEntry> = emptyList(),
    onClick: (FolderCard) -> Unit,
    onMore: (FolderCard) -> Unit = {},
    onFileClick: (FileEntry) -> Unit = {},
    onFileMore: (FileEntry) -> Unit = {},
    showCount: Boolean = true,
    selectedIds: Set<String> = emptySet(),
    selecting: Boolean = false,
    onToggle: (String) -> Unit = {},
    onLongClick: (String) -> Unit = {},
    showMore: Boolean = false
) {
    // ## 平板分列 —— 与目录页、宫格用**同一套**列数口径
    //
    // 用户 2026-12-17：「三个底栏首页的列表展示没有做平板优化么，不要搞两套规则」。
    // 首页列表原先用 `Column` 手工铺排，无论多宽都是单列；而目录页列表已经按
    // `listColumns()` 分列了——同一类内容两套行为，所以这里补上。
    //
    // **不能用 `LazyVerticalGrid`**：`FolderList` 是嵌在外层 `LazyColumn` 的 item 里的，
    // Lazy 套 Lazy 会触发「无限高度测量」问题。这里改用 `BoxWithConstraints`
    // 按可用宽度算列数、再用 `Row + weight(1f)` 手工分列，与 `FolderGridRow` 同一手法。
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp)) {
        val columns = listColumnsForWidth(maxWidth.value)
        // 文件夹与文件是**同一份内容序列**：分列时不能让文件夹全排在文件前面占满整行，
        // 否则第一行全是文件夹、第二行才开始文件，视觉上像两张表。合并后按顺序流式排布。
        val cells: List<Any> = items + files
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cells.chunked(columns).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { cell ->
                        Box(Modifier.weight(1f)) {
                            when (cell) {
                                is FolderCard -> {
                                    val id = "home-folder:${cell.path}"
                                    FolderListRow(
                                        name = cell.name,
                                        date = cell.date,
                                        count = cell.count,
                                        fallbackMeta = cell.meta,
                                        showCount = showCount,
                                        selected = id in selectedIds,
                                        selecting = selecting,
                                        onLongClick = { onLongClick(id) },
                                        onClick = { if (selecting) onToggle(id) else onClick(cell) },
                                        onMore = { onMore(cell) },
                                        showMore = showMore
                                    )
                                }
                                is FileEntry -> {
                                    FileRow(
                                        file = cell,
                                        selected = cell.id in selectedIds,
                                        selecting = selecting,
                                        onLongClick = { onLongClick(cell.id) },
                                        onClick = {
                                            if (selecting) onToggle(cell.id) else onFileClick(cell)
                                        },
                                        onMore = { onFileMore(cell) },
                                        showMore = showMore
                                    )
                                }
                            }
                        }
                    }
                    // 末行不满时补空位，避免最后几个格子被 weight 拉宽。
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderListRow(
    name: String,
    date: String,
    count: Int,
    fallbackMeta: String = "",
    showCount: Boolean = true,
    selected: Boolean = false,
    selecting: Boolean = false,
    onLongClick: () -> Unit = {},
    onUnfavorite: (() -> Unit)? = null,
    /** 见 [FileRow.deferredClick]：默认立即跳转，与宫格同速。 */
    deferredClick: Boolean = false,
    onClick: () -> Unit,
    // 文件夹不再带三点按钮（清单 17）：默认无 onMore。
    onMore: (() -> Unit)? = null,
    showMore: Boolean = false
) {
    val shape = RoundedCornerShape(12.dp)
    val actualClick = if (deferredClick) rememberFlashClick(onClick) else onClick
    // 与 FileRow 同口径补按压亮片（列表行原本没有任何反馈）。
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .pressFeedback(interaction, radius = 12.dp)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else Color.Transparent)
            .then(
                if (selected || selecting) Modifier.border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = .5f),
                    shape = shape
                ) else Modifier
            )
            .hapticCombinedClickable(
                interactionSource = interaction,
                onClick = actualClick, onLongClick = onLongClick
            )
            // 用户 2026-12-17：「列表展示时，文件夹与文件不能左对齐」。
            //
            // 目录页列表里 `FolderListRow` 与 [FileRow] **混在同一个 gridItemsIndexed**
            // 里（文件夹走这里、文件走 FileRow），但两者水平 padding 原本不同：
            // 这里是 4dp、FileRow 是 14dp —— 差 10dp，同一条列表里图标明显错开。
            // 现在统一为 14dp（与 FileRow 一致），目录页两者左边缘对齐。
            //
            // 备注：首页 `FolderList` 外层另有 16dp padding，所以首页文件夹行
            // 会从 20dp 变成 30dp（右移 10dp）。首页整块只有文件夹、不涉及与文件
            // 对齐，且 10dp 在 16dp 外框里仍属正常留白。
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 与文件图标**同一尺寸**（[LIST_ICON_DP] = 42）。
        // 两者差 1~2dp 就会在同一条列表里看出错位（用户 2026-12-17 反了两轮）。
        FolderGlyph(LIST_ICON_DP)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = if (date.isNotBlank() || (showCount && count > 0)) {
                listOf(date, if (showCount) "$count 项" else "").filter { it.isNotBlank() }.joinToString(META_SEP)
            } else fallbackMeta
            // 没有元信息时不再渲染一行空 Text（群晖首页共享文件夹只有名称一行）：
            // 空行会把单行标题顶到行上半部、下方留一块空白（用户 2026-12-18：
            // 「标题没有垂直居中，只有一行还靠上方」）。Row 垂直居中后标题自然居中。
            if (meta.isNotBlank()) {
                Text(meta, fontSize = 12.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        when {
            selected -> SelectedCheck(modifier = Modifier.size(20.dp))
            onUnfavorite != null -> IconButton(onClick = onUnfavorite, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Filled.Star, "取消收藏", tint = semanticColors().star, modifier = Modifier.size(18.dp))
            }
            else -> if (showMore && onMore != null) Box(
                Modifier.size(30.dp).clip(CircleShape).pressClickable(onMore),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Outlined.MoreVert, "更多操作", tint = MutedText, modifier = Modifier.size(17.dp)) }
        }
    }
}

@Composable
fun FolderStrip(items: List<FolderCard>, onClick: (FolderCard) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        items.forEach { FolderCard(it) { onClick(it) } }
    }
}

@Composable
fun FolderGrid(
    items: List<FolderCard>,
    files: List<FileEntry> = emptyList(),
    onClick: (FolderCard) -> Unit,
    onMore: (FolderCard) -> Unit = {},
    onFileClick: (FileEntry) -> Unit = {},
    onFileMore: (FileEntry) -> Unit = {},
    showCount: Boolean = true,
    selectedIds: Set<String> = emptySet(),
    selecting: Boolean = false,
    onToggle: (String) -> Unit = {},
    onLongClick: (String) -> Unit = {},
    showMore: Boolean = false
) {
    if (items.isEmpty() && files.isEmpty()) return
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        // 列数按**实际可用宽**反推，而不是读屏宽：
        // `BoxWithConstraints` 给的 maxWidth 已扣掉父级 padding，比自己减常数更准。
        // 口径见 [gridColumnsForWidth]（与目录页宫格、首页分行同一套）。
        val columns = gridColumnsForWidth(maxWidth.value)
        val cells: List<Any> = items + files
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cells.chunked(columns).forEach { row ->
                FolderGridRow(
                    cells = row,
                    columns = columns,
                    onClick = onClick,
                    onMore = onMore,
                    onFileClick = onFileClick,
                    onFileMore = onFileMore,
                    showCount = showCount,
                    selectedIds = selectedIds,
                    selecting = selecting,
                    onToggle = onToggle,
                    onLongClick = onLongClick,
                    showMore = showMore
                )
            }
        }
    }
}

/**
 * 网格里的一行。
 *
 * 首页要把这行交给 `LazyColumn` 的 `item` 逐行组合：根目录动辄一两百个条目，
 * 整块塞进一个 `Column` 会在首帧把上百个卡片全部组合一遍（实测切到本地页
 * 单帧 1.2 秒）。按行进入懒加载后，只有可见的几行参与组合。
 */
@Composable
fun FolderGridRow(
    cells: List<Any>,
    columns: Int,
    onClick: (FolderCard) -> Unit,
    onMore: (FolderCard) -> Unit = {},
    onFileClick: (FileEntry) -> Unit = {},
    onFileMore: (FileEntry) -> Unit = {},
    showCount: Boolean = true,
    selectedIds: Set<String> = emptySet(),
    selecting: Boolean = false,
    onToggle: (String) -> Unit = {},
    onLongClick: (String) -> Unit = {},
    showMore: Boolean = false
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Top
    ) {
        cells.forEach { cell ->
            when (cell) {
                is FolderCard -> {
                    val id = "home-folder:${cell.path}"
                    FolderTile(
                        item = cell,
                        modifier = Modifier.weight(1f),
                        showCount = showCount,
                        selected = id in selectedIds,
                        selecting = selecting,
                        onClick = { if (selecting) onToggle(id) else onClick(cell) },
                        onLongClick = { onLongClick(id) },
                        onMore = { onMore(cell) },
                        showMore = showMore
                    )
                }
                is FileEntry -> {
                    val id = cell.id
                    HomeFileTile(
                        file = cell,
                        modifier = Modifier.weight(1f),
                        selected = id in selectedIds,
                        selecting = selecting,
                        onClick = { if (selecting) onToggle(id) else onFileClick(cell) },
                        onLongClick = { onLongClick(id) },
                        onMore = { onFileMore(cell) },
                        showMore = showMore
                    )
                }
            }
        }
        repeat(columns - cells.size) { Spacer(Modifier.weight(1f)) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeFileTile(
    file: FileEntry,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selecting: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onMore: () -> Unit = {},
    showMore: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    val primary = MaterialTheme.colorScheme.primary
    Column(
        modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent)
            .then(
                if (selected || selecting) Modifier.border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) primary else MaterialTheme.colorScheme.outline.copy(alpha = .5f),
                    shape = shape
                ) else Modifier
            )
            // 圆角与所在行的 shape 对齐（10dp）：淡片默认 14dp 会被外层 clip 裁成 10dp，
            // 显式给值后两者一致，不依赖裁剪。
            .pressFeedback(interaction, radius = 10.dp)
            .hapticCombinedClickable(
                interactionSource = interaction,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 用户 2026-12-17：「宫格展示时，标题与图标之间的空隙过大，
        // 这都是因为你放大了文件图标撑大导致的」。
        // 原版（v1.1.9）是 盒子 40dp + 图标 36dp；此前被放大成 盒子 56 + 图标 52，
        // 盒子高出 16dp，标题就被推远 16dp —— 空隙的来源就在这里。现还原。
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            IconTile(file.kind, 36, file = file)
            if (selected) SelectedCheck(
                modifier = Modifier.align(Alignment.TopEnd).size(17.dp)
            )
        }
        // 名称字号行高与文件夹统一（11sp / 14sp）。
        // 用户 2026-12-17：「把网格标题固定为 1 行截断，这样文件夹和文件样式一致，
        // 图标与标题、标题与副标题之间的行距也不用撑那么大」。不再预留第二行，
        // 标题区恒为一行（14sp 行高），截断走省略号。
        Text(
            text = file.name,
            style = wrapAnywhereStyle(fontSize = 11.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
        )
        FileMetaLine(file, Modifier.fillMaxWidth(), fontSize = 9.sp, grid = true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(
    item: FolderCard,
    modifier: Modifier = Modifier,
    showCount: Boolean = true,
    selected: Boolean = false,
    selecting: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onMore: () -> Unit = {},
    showMore: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    val primary = MaterialTheme.colorScheme.primary
    Column(
        modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent)
            .then(
                if (selected || selecting) Modifier.border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) primary else MaterialTheme.colorScheme.outline.copy(alpha = .5f),
                    shape = shape
                ) else Modifier
            )
            // 圆角与所在行的 shape 对齐（10dp）：淡片默认 14dp 会被外层 clip 裁成 10dp，
            // 显式给值后两者一致，不依赖裁剪。
            .pressFeedback(interaction, radius = 10.dp)
            .hapticCombinedClickable(
                interactionSource = interaction,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 同 HomeFileTile：盒子 40dp 不变（卡片与标题位置与文件格对齐）。
        // 文件夹图标 36 → 40（用户 2026-12-17：「文件夹图标适当再增大一点，使其与标题
        // 之间的空隙小一点，但与文件还是要对齐」）：FolderGlyph 的图形实占只有 size 的
        // 约 0.8 倍，36 在 40 盒里上下还空 4dp；放大到 40 后底部更贴近标题，盒子仍与
        // 文件格同为 40，标题基线不受影响。
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            FolderGlyph(40)
            if (selected) SelectedCheck(
                modifier = Modifier.align(Alignment.TopEnd).size(17.dp)
            )
        }
        // 与 HomeFileTile 同口径：标题固定 1 行截断（用户 2026-12-17）。
        Text(
            text = item.name,
            style = wrapAnywhereStyle(fontSize = 11.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
        )
        // 日期一行、数量一行（清单 15）；9sp 免得宫格里截断（清单 16）。
        // 宫格口径：今天给时间、更早给日期（与文件格一致）。
        // 清单 3（3.1.0）：群晖/网络不显示数量，showCount 控制。
        // 两项都没有时（群晖首页共享文件夹只有标题一行）不再画占位空行：
        // 占位会把单行标题上面挤住、看起来靠上方（用户 2026-12-18）。
        val dateText = LocalRepository.formatGridText(item.date)
        if (dateText.isNotBlank()) {
            Text(
                dateText,
                fontSize = 9.sp,
                lineHeight = 12.sp,
                color = MutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (showCount) {
            Text(
                "${item.count} 项",
                fontSize = 9.sp,
                lineHeight = 12.sp,
                color = MutedText,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserFolderTile(
    name: String,
    date: String,
    count: Int,
    selected: Boolean = false,
    selecting: Boolean = false,
    showCount: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onUnfavorite: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(10.dp)
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else Color.Transparent)
            .then(
                if (selected || selecting) Modifier.border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) primary else MaterialTheme.colorScheme.outline.copy(alpha = .5f),
                    shape = shape
                ) else Modifier
            )
            // 圆角与所在行的 shape 对齐（10dp）：淡片默认 14dp 会被外层 clip 裁成 10dp，
            // 显式给值后两者一致，不依赖裁剪。
            .pressFeedback(interaction, radius = 10.dp)
            .hapticCombinedClickable(
                interactionSource = interaction,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 必须与目录页文件格 FileGridCard 的盒子一致（46dp）：两者在同一个网格里混排，
        // 盒子差 6dp 会让图标中心差 3dp、标题第一行差 6dp（用户 2026-12-17）。
        // 原版 v1.1.9 这里就是 46dp（此前被误还原成首页的 40dp，首页两格都是 40 不受影响）。
        // 文件夹图标 36 → 44（用户 2026-12-17：文件夹图标增大、缩小与标题的空隙，同时
        // 保持与文件格对齐）。盒子仍为 46dp 与 FileGridCard 一致；文件缩略图 42dp，
        // FolderGlyph 图形实占约 0.9 倍，44 的视觉尺寸与文件缩略图对齐。
        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            FolderGlyph(44)
            when {
                selected -> SelectedCheck(
                    modifier = Modifier.align(Alignment.TopEnd).size(18.dp)
                )
                onUnfavorite != null -> IconButton(
                    onClick = onUnfavorite,
                    modifier = Modifier.align(Alignment.TopEnd).size(22.dp)
                ) {
                    Icon(Icons.Filled.Star, "取消收藏", tint = Color(0xFFF2A51A), modifier = Modifier.size(14.dp))
                }
            }
        }
        Text(
            text = name,
            style = wrapAnywhereStyle(fontSize = 11.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            // 与其他宫格磁贴一致：标题固定 1 行截断（用户 2026-12-17）。
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
        )
        // 日期一行、数量一行（清单 15）；字号 9sp 让宫格里不再截断（清单 16）。
        // 宫格口径：今天给时间、更早给日期（与文件格一致）。
        // 清单 3（3.1.0）：群晖/网络不显示数量。
        // 日期为空且不显示数量时不再画占位空行（同 FolderTile：单行标题不再靠上）。
        val dateText = LocalRepository.formatGridText(date)
        if (dateText.isNotBlank()) {
            Text(
                dateText,
                fontSize = 9.sp,
                lineHeight = 12.sp,
                color = MutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (showCount) {
            Text(
                "$count 项",
                fontSize = 9.sp,
                lineHeight = 12.sp,
                color = MutedText,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun SharesList(items: List<com.yaoahos.myfilebox.core.ShareFolder>, onClick: (com.yaoahos.myfilebox.core.ShareFolder) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { share ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .pressClickable { onClick(share) }
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) { FolderGlyph(26) }
                Column(Modifier.weight(1f).padding(start = 11.dp)) {
                    Text(share.title, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(share.subtitle, fontSize = 12.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = MutedText, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun SharesGrid(items: List<com.yaoahos.myfilebox.core.ShareFolder>, onClick: (com.yaoahos.myfilebox.core.ShareFolder) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        items.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                row.forEach { share ->
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(17.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .pressClickable { onClick(share) }
                            .padding(13.dp)
                    ) {
                        Box(
                            Modifier.size(33.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            FolderGlyph(26)
                        }
                        Text(share.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                        Text(share.subtitle, fontSize = 12.sp, color = MutedText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 统一的密码输入框：默认掩码，眼睛按钮在框内右侧（trailingIcon）。
 *
 * 眼睛放进 trailingIcon 而不是 Box 叠放：Material3 里这是唯一能保证图标与输入
 * 文字行垂直对齐的位置——叠放对齐的是整个组件几何中心，带浮动 label 的单行框
 * 文字行中心比组件中心低，图标会偏高。IconButton 自己消费点击，不会当成点输入框
 * 而抢焦点 / 拉起输入法（均已真机实测）。
 * 点眼睛只切掩码、不改行数与字号，输入框高度恒定，多个密码框始终等高。
 */
